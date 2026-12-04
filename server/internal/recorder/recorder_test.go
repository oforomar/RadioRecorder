package recorder

import (
	"context"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"sync/atomic"
	"testing"
	"time"

	"github.com/oforomar/radiorecorder/server/internal/store"
)

func TestRecorderWritesMinuteSegmentsAndPrunes(t *testing.T) {
	var hits atomic.Int32
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		n := hits.Add(1)
		w.Header().Set("Content-Type", "audio/mpeg")
		_, _ = w.Write([]byte("MP3DATA-CHUNK-"))
		if n == 1 {
			// Close first connection to verify reconnect + append.
			return
		}
		_, _ = w.Write([]byte("SECOND"))
		if f, ok := w.(http.Flusher); ok {
			f.Flush()
		}
		<-r.Context().Done()
	}))
	defer srv.Close()

	dir := t.TempDir()
	st, err := store.Open(filepath.Join(dir, "radio.db"))
	if err != nil {
		t.Fatalf("store.Open: %v", err)
	}
	defer st.Close()

	fixedNow := time.Date(2026, 12, 5, 10, 15, 30, 0, time.UTC)
	segDir := filepath.Join(dir, "segments")

	// Seed an old directory that must be pruned.
	oldDir := filepath.Join(segDir, "2026-10-01")
	_ = os.MkdirAll(oldDir, 0o755)
	_ = os.WriteFile(filepath.Join(oldDir, "00-00.mp3"), []byte("old"), 0o644)

	rec := New(srv.URL, segDir, st, 30)
	rec.Now = func() time.Time { return fixedNow }
	rec.Backoff = []time.Duration{20 * time.Millisecond}

	ctx, cancel := context.WithCancel(context.Background())
	done := make(chan struct{})
	go func() {
		rec.Run(ctx)
		close(done)
	}()

	deadline := time.Now().Add(3 * time.Second)
	for time.Now().Before(deadline) {
		if rec.Status().TotalBytes >= int64(len("MP3DATA-CHUNK-MP3DATA-CHUNK-SECOND")) {
			break
		}
		time.Sleep(25 * time.Millisecond)
	}
	cancel()
	<-done

	segPath := SegmentPath(segDir, fixedNow)
	data, err := os.ReadFile(segPath)
	if err != nil {
		t.Fatalf("expected segment %s: %v", segPath, err)
	}
	want := "MP3DATA-CHUNK-MP3DATA-CHUNK-SECOND"
	if string(data) != want {
		t.Fatalf("segment content = %q, want %q", string(data), want)
	}
	if _, err := os.Stat(oldDir); !os.IsNotExist(err) {
		t.Fatalf("expected old segment dir %s to be pruned", oldDir)
	}
}
