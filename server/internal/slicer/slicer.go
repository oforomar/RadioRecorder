package slicer

import (
	"context"
	"errors"
	"io"
	"os"
	"sort"
	"time"

	"github.com/oforomar/radiorecorder/server/internal/recorder"
	"github.com/oforomar/radiorecorder/server/internal/store"
)

const (
	MinAvailableBytes = 32 * 1024
	PartialGapSec     = 15
)

// ClipInfo summarizes availability, size, and quality of a time window in the archive.
type ClipInfo struct {
	Available    bool     `json:"available"`
	Status       string   `json:"status"` // "OK", "PARTIAL", or "UNAVAILABLE"
	Bytes        int64    `json:"bytes"`
	GapSec       int      `json:"gapSec"`
	SegmentPaths []string `json:"-"`
	SegmentSizes []int64  `json:"-"`
}

// Inspector caches segment directory existence, per-minute stat sizes, and stream_gaps
// for a single API request so batch schedule/episode responses avoid repeated DB and stat calls.
type Inspector struct {
	segDir       string
	dayExists    map[string]bool
	segSizeCache map[int64]int64
	gaps         []store.Gap
}

// NewInspector loads available segment date directories and stream_gaps overlapping [minFromMs, maxToMs) once.
func NewInspector(ctx context.Context, segDir string, st *store.Store, minFromMs, maxToMs int64) (*Inspector, error) {
	dayExists := make(map[string]bool)
	entries, err := os.ReadDir(segDir)
	if err == nil {
		for _, e := range entries {
			if e.IsDir() {
				dayExists[e.Name()] = true
			}
		}
	}
	var gaps []store.Gap
	if st != nil && maxToMs > minFromMs {
		g, err := st.GapsInRange(ctx, minFromMs, maxToMs)
		if err != nil {
			return nil, err
		}
		gaps = g
	}
	return &Inspector{
		segDir:       segDir,
		dayExists:    dayExists,
		segSizeCache: make(map[int64]int64),
		gaps:         gaps,
	}, nil
}

// Inspect evaluates segment coverage and logged stream gaps over [fromMs, toMs) using cached state.
func (in *Inspector) Inspect(ctx context.Context, fromMs, toMs int64) ClipInfo {
	if toMs <= fromMs || ctx.Err() != nil {
		return ClipInfo{Available: false, Status: "UNAVAILABLE"}
	}
	startMin := fromMs / 60_000
	endMin := (toMs - 1) / 60_000
	if endMin < startMin {
		endMin = startMin
	}

	var (
		paths      []string
		sizes      []int64
		totalBytes int64
		missingMin int
	)

	for m := startMin; m <= endMin; m++ {
		if sz, cached := in.segSizeCache[m]; cached {
			if sz <= 0 {
				missingMin++
				continue
			}
			paths = append(paths, recorder.SegmentPath(in.segDir, time.Unix(m*60, 0).UTC()))
			sizes = append(sizes, sz)
			totalBytes += sz
			continue
		}

		ts := time.Unix(m*60, 0).UTC()
		if !in.dayExists[ts.Format("2006-01-02")] {
			in.segSizeCache[m] = -1
			missingMin++
			continue
		}
		p := recorder.SegmentPath(in.segDir, ts)
		fi, err := os.Stat(p)
		if err != nil || fi.Size() <= 0 {
			in.segSizeCache[m] = -1
			missingMin++
			continue
		}
		sz := fi.Size()
		in.segSizeCache[m] = sz
		paths = append(paths, p)
		sizes = append(sizes, sz)
		totalBytes += sz
	}

	loggedGapSec := store.OverlapGapSecondsFromSlice(in.gaps, fromMs, toMs)
	missingSec := missingMin * 60
	gapSec := loggedGapSec
	if missingSec > gapSec {
		gapSec = missingSec
	}

	if totalBytes < MinAvailableBytes {
		return ClipInfo{
			Available: false,
			Status:    "UNAVAILABLE",
			Bytes:     totalBytes,
			GapSec:    gapSec,
		}
	}

	status := "OK"
	if gapSec > PartialGapSec {
		status = "PARTIAL"
	}
	return ClipInfo{
		Available:    true,
		Status:       status,
		Bytes:        totalBytes,
		GapSec:       gapSec,
		SegmentPaths: paths,
		SegmentSizes: sizes,
	}
}

// Inspect checks segment coverage and logged stream gaps over [fromMs, toMs).
func Inspect(ctx context.Context, segDir string, st *store.Store, fromMs, toMs int64) (ClipInfo, error) {
	if toMs <= fromMs {
		return ClipInfo{Available: false, Status: "UNAVAILABLE"}, nil
	}
	startMin := fromMs / 60_000
	endMin := (toMs - 1) / 60_000
	if endMin < startMin {
		endMin = startMin
	}

	var (
		paths      []string
		sizes      []int64
		totalBytes int64
		missingMin int
	)

	for m := startMin; m <= endMin; m++ {
		p := recorder.SegmentPath(segDir, time.Unix(m*60, 0).UTC())
		fi, err := os.Stat(p)
		if err != nil || fi.Size() == 0 {
			missingMin++
			continue
		}
		paths = append(paths, p)
		sizes = append(sizes, fi.Size())
		totalBytes += fi.Size()
	}

	loggedGapSec := 0
	if st != nil {
		g, err := st.OverlapGapSeconds(ctx, fromMs, toMs)
		if err != nil {
			return ClipInfo{}, err
		}
		loggedGapSec = g
	}

	missingSec := missingMin * 60
	gapSec := loggedGapSec
	if missingSec > gapSec {
		gapSec = missingSec
	}

	if totalBytes < MinAvailableBytes {
		return ClipInfo{
			Available: false,
			Status:    "UNAVAILABLE",
			Bytes:     totalBytes,
			GapSec:    gapSec,
		}, nil
	}

	status := "OK"
	if gapSec > PartialGapSec {
		status = "PARTIAL"
	}
	return ClipInfo{
		Available:    true,
		Status:       status,
		Bytes:        totalBytes,
		GapSec:       gapSec,
		SegmentPaths: paths,
		SegmentSizes: sizes,
	}, nil
}

// MultiSegmentReader implements io.ReadSeeker over an in-memory ID3 header followed by
// a sequence of MP3 segment files on disk, enabling zero-copy http.ServeContent with Range support.
type MultiSegmentReader struct {
	header  []byte
	paths   []string
	sizes   []int64
	offsets []int64
	total   int64

	pos     int64
	curIdx  int
	openIdx int
	openF   *os.File
}

func NewMultiSegmentReader(header []byte, paths []string, sizes []int64) *MultiSegmentReader {
	offsets := make([]int64, len(sizes))
	var rel int64
	for i, s := range sizes {
		offsets[i] = rel
		rel += s
	}
	total := int64(len(header)) + rel
	return &MultiSegmentReader{
		header:  header,
		paths:   paths,
		sizes:   sizes,
		offsets: offsets,
		total:   total,
		curIdx:  -1,
		openIdx: -1,
	}
}

func (m *MultiSegmentReader) Size() int64 { return m.total }

func (m *MultiSegmentReader) Close() error {
	if m.openF != nil {
		err := m.openF.Close()
		m.openF = nil
		m.openIdx = -1
		return err
	}
	return nil
}

func (m *MultiSegmentReader) Seek(offset int64, whence int) (int64, error) {
	var target int64
	switch whence {
	case io.SeekStart:
		target = offset
	case io.SeekCurrent:
		target = m.pos + offset
	case io.SeekEnd:
		target = m.total + offset
	default:
		return 0, errors.New("invalid whence")
	}
	if target < 0 {
		return 0, errors.New("negative seek position")
	}
	m.pos = target
	return m.pos, nil
}

func (m *MultiSegmentReader) segmentForOffset(rel int64) int {
	n := len(m.sizes)
	if n == 0 {
		return -1
	}
	if m.curIdx >= 0 && m.curIdx < n {
		if rel >= m.offsets[m.curIdx] && rel < m.offsets[m.curIdx]+m.sizes[m.curIdx] {
			return m.curIdx
		}
		next := m.curIdx + 1
		if next < n && rel >= m.offsets[next] && rel < m.offsets[next]+m.sizes[next] {
			m.curIdx = next
			return next
		}
	}
	idx := sort.Search(n, func(j int) bool {
		return m.offsets[j]+m.sizes[j] > rel
	})
	if idx >= n {
		return -1
	}
	m.curIdx = idx
	return idx
}

func (m *MultiSegmentReader) Read(p []byte) (int, error) {
	if len(p) == 0 {
		return 0, nil
	}
	if m.pos >= m.total {
		return 0, io.EOF
	}

	headerLen := int64(len(m.header))
	if m.pos < headerLen {
		n := copy(p, m.header[m.pos:])
		m.pos += int64(n)
		return n, nil
	}

	rel := m.pos - headerLen
	i := m.segmentForOffset(rel)
	if i < 0 {
		return 0, io.EOF
	}

	segOff := rel - m.offsets[i]
	segRem := m.sizes[i] - segOff
	if m.openIdx != i {
		if m.openF != nil {
			_ = m.openF.Close()
			m.openF = nil
			m.openIdx = -1
		}
		f, err := os.Open(m.paths[i])
		if err != nil {
			return 0, err
		}
		m.openF = f
		m.openIdx = i
	}
	toRead := int64(len(p))
	if toRead > segRem {
		toRead = segRem
	}
	n, err := m.openF.ReadAt(p[:toRead], segOff)
	m.pos += int64(n)
	if err == io.EOF && n > 0 {
		return n, nil
	}
	return n, err
}
