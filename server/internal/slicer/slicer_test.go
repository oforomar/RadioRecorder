package slicer

import (
	"bytes"
	"context"
	"io"
	"os"
	"path/filepath"
	"testing"
	"time"

	"github.com/oforomar/radiorecorder/server/internal/recorder"
	"github.com/oforomar/radiorecorder/server/internal/store"
)

func TestInspectAndMultiSegmentReader(t *testing.T) {
	segDir := filepath.Join(t.TempDir(), "segments")
	start := time.Date(2026, 12, 5, 6, 0, 0, 0, time.UTC)

	seg1 := bytes.Repeat([]byte("A"), 20*1024)
	seg2 := bytes.Repeat([]byte("B"), 20*1024)

	for i, data := range [][]byte{seg1, seg2} {
		p := recorder.SegmentPath(segDir, start.Add(time.Duration(i)*time.Minute))
		if err := os.MkdirAll(filepath.Dir(p), 0o755); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(p, data, 0o644); err != nil {
			t.Fatal(err)
		}
	}

	info, err := Inspect(context.Background(), segDir, nil, start.UnixMilli(), start.Add(2*time.Minute).UnixMilli())
	if err != nil {
		t.Fatalf("Inspect: %v", err)
	}
	if !info.Available || info.Status != "OK" || info.Bytes != 40*1024 {
		t.Fatalf("unexpected info: %+v", info)
	}

	header := []byte("ID3HEADER")
	r := NewMultiSegmentReader(header, info.SegmentPaths, info.SegmentSizes)
	defer r.Close()

	all, err := io.ReadAll(r)
	if err != nil {
		t.Fatalf("ReadAll: %v", err)
	}
	expected := append(append(append([]byte{}, header...), seg1...), seg2...)
	if !bytes.Equal(all, expected) {
		t.Fatalf("concatenated bytes mismatch: got %d want %d", len(all), len(expected))
	}

	// Verify Seek across header -> seg1 -> seg2 boundary (HTTP Range support).
	seekPos := int64(len(header) + len(seg1) - 4)
	if _, err := r.Seek(seekPos, io.SeekStart); err != nil {
		t.Fatalf("Seek: %v", err)
	}
	buf := make([]byte, 8)
	if _, err := io.ReadFull(r, buf); err != nil {
		t.Fatalf("ReadFull: %v", err)
	}
	if string(buf) != "AAAABBBB" {
		t.Fatalf("boundary read = %q, want AAAABBBB", string(buf))
	}
}

func TestInspectorParityAndThreeSegmentReader(t *testing.T) {
	ctx := context.Background()
	tmp := t.TempDir()
	segDir := filepath.Join(tmp, "segments")
	st, err := store.Open(filepath.Join(tmp, "radio.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer st.Close()

	day1 := time.Date(2026, 12, 5, 6, 0, 0, 0, time.UTC)
	day2 := time.Date(2026, 12, 6, 6, 0, 0, 0, time.UTC)
	missingDay := time.Date(2026, 12, 4, 6, 0, 0, 0, time.UTC)

	segA := bytes.Repeat([]byte("A"), 20*1024)
	segB := bytes.Repeat([]byte("B"), 20*1024)
	segC := bytes.Repeat([]byte("C"), 20*1024)
	for i, data := range [][]byte{segA, segB, segC} {
		p := recorder.SegmentPath(segDir, day1.Add(time.Duration(i)*time.Minute))
		if err := os.MkdirAll(filepath.Dir(p), 0o755); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(p, data, 0o644); err != nil {
			t.Fatal(err)
		}
	}

	// Partial window on day2: 20s outage logged in DB.
	for i, data := range [][]byte{segA, segB} {
		p := recorder.SegmentPath(segDir, day2.Add(time.Duration(i)*time.Minute))
		if err := os.MkdirAll(filepath.Dir(p), 0o755); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(p, data, 0o644); err != nil {
			t.Fatal(err)
		}
	}
	_ = st.AddGap(ctx, day2.Add(10*time.Second).UnixMilli(), day2.Add(30*time.Second).UnixMilli(), "drop")

	insp, err := NewInspector(ctx, segDir, st, missingDay.UnixMilli(), day2.Add(2*time.Minute).UnixMilli())
	if err != nil {
		t.Fatalf("NewInspector: %v", err)
	}

	windows := [][2]int64{
		{day1.UnixMilli(), day1.Add(3 * time.Minute).UnixMilli()},
		{day2.UnixMilli(), day2.Add(2 * time.Minute).UnixMilli()},
		{missingDay.UnixMilli(), missingDay.Add(2 * time.Minute).UnixMilli()},
	}
	for idx, w := range windows {
		want, err := Inspect(ctx, segDir, st, w[0], w[1])
		if err != nil {
			t.Fatalf("Inspect[%d]: %v", idx, err)
		}
		got := insp.Inspect(ctx, w[0], w[1])
		if got.Available != want.Available || got.Status != want.Status || got.Bytes != want.Bytes || got.GapSec != want.GapSec || len(got.SegmentPaths) != len(want.SegmentPaths) {
			t.Fatalf("window[%d] mismatch: got=%+v want=%+v", idx, got, want)
		}
	}

	// Inspect day1 again (cached path) and read all 3 segments + seek across boundaries.
	info := insp.Inspect(ctx, windows[0][0], windows[0][1])
	header := []byte("ID3TAG")
	r := NewMultiSegmentReader(header, info.SegmentPaths, info.SegmentSizes)
	defer r.Close()

	// Sequential read in small chunks across all 3 segments.
	var out bytes.Buffer
	chunk := make([]byte, 4096)
	for {
		n, rErr := r.Read(chunk)
		if n > 0 {
			out.Write(chunk[:n])
		}
		if rErr == io.EOF {
			break
		}
		if rErr != nil {
			t.Fatalf("Read: %v", rErr)
		}
	}
	wantBytes := append(append(append(append([]byte{}, header...), segA...), segB...), segC...)
	if !bytes.Equal(out.Bytes(), wantBytes) {
		t.Fatalf("3-segment sequential read mismatch: got=%d want=%d", out.Len(), len(wantBytes))
	}

	// Random seek onto segB -> segC boundary.
	pos := int64(len(header) + len(segA) + len(segB) - 3)
	if _, err := r.Seek(pos, io.SeekStart); err != nil {
		t.Fatal(err)
	}
	b := make([]byte, 6)
	if _, err := io.ReadFull(r, b); err != nil {
		t.Fatal(err)
	}
	if string(b) != "BBBCCC" {
		t.Fatalf("segB->segC boundary = %q, want BBBCCC", string(b))
	}
}
