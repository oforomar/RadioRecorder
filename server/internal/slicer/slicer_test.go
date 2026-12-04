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
