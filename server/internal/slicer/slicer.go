package slicer

import (
	"context"
	"errors"
	"io"
	"os"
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
	Available   bool   `json:"available"`
	Status      string `json:"status"` // "OK", "PARTIAL", or "UNAVAILABLE"
	Bytes       int64  `json:"bytes"`
	GapSec      int    `json:"gapSec"`
	SegmentPaths []string `json:"-"`
	SegmentSizes []int64  `json:"-"`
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
	header []byte
	paths  []string
	sizes  []int64
	total  int64

	pos     int64
	openIdx int
	openF   *os.File
}

func NewMultiSegmentReader(header []byte, paths []string, sizes []int64) *MultiSegmentReader {
	var total int64 = int64(len(header))
	for _, s := range sizes {
		total += s
	}
	return &MultiSegmentReader{
		header:  header,
		paths:   paths,
		sizes:   sizes,
		total:   total,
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
	var acc int64
	for i, sz := range m.sizes {
		if rel < acc+sz {
			segOff := rel - acc
			segRem := sz - segOff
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
		acc += sz
	}
	return 0, io.EOF
}
