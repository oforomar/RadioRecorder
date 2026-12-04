package recorder

import (
	"context"
	"fmt"
	"io"
	"log"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"github.com/oforomar/radiorecorder/server/internal/store"
)

const (
	DefaultStreamURL     = "https://stream.radiojar.com/8s5u5tpdtwzuv"
	DefaultRetentionDays = 30
	readIdleTimeout      = 25 * time.Second
)

var defaultBackoff = []time.Duration{
	1 * time.Second,
	2 * time.Second,
	5 * time.Second,
	10 * time.Second,
}

// SegmentPath returns the deterministic UTC minute-bucketed path for a timestamp.
func SegmentPath(segDir string, t time.Time) string {
	u := t.UTC()
	return filepath.Join(segDir, u.Format("2006-01-02"), u.Format("15-04")+".mp3")
}

// Status holds live telemetry exposed by /healthz and /api/status.
type Status struct {
	Connected    bool   `json:"connected"`
	StartedAt    string `json:"startedAt"`
	LastByteAt   string `json:"lastByteAt,omitempty"`
	TotalBytes   int64  `json:"totalBytes"`
	Reconnects   int64  `json:"reconnects"`
	LastError    string `json:"lastError,omitempty"`
	StreamURL    string `json:"streamUrl"`
	RetentionDay int    `json:"retentionDays"`
}

// Recorder captures the live MP3 stream 24/7 into 1-minute UTC segment files.
type Recorder struct {
	StreamURL     string
	SegDir        string
	Store         *store.Store
	RetentionDays int
	Client        *http.Client
	Now           func() time.Time
	Backoff       []time.Duration

	mu         sync.RWMutex
	connected  bool
	startedAt  time.Time
	lastByteAt time.Time
	totalBytes int64
	reconnects int64
	lastError  string
}

func New(streamURL, segDir string, st *store.Store, retentionDays int) *Recorder {
	if streamURL == "" {
		streamURL = DefaultStreamURL
	}
	if retentionDays <= 0 {
		retentionDays = DefaultRetentionDays
	}
	return &Recorder{
		StreamURL:     streamURL,
		SegDir:        segDir,
		Store:         st,
		RetentionDays: retentionDays,
		Client:        newStreamingHTTPClient(readIdleTimeout),
		Now:           time.Now,
		Backoff:       defaultBackoff,
		startedAt:     time.Now().UTC(),
	}
}

func (r *Recorder) Status() Status {
	r.mu.RLock()
	defer r.mu.RUnlock()
	s := Status{
		Connected:    r.connected,
		StartedAt:    r.startedAt.UTC().Format(time.RFC3339),
		TotalBytes:   r.totalBytes,
		Reconnects:   r.reconnects,
		LastError:    r.lastError,
		StreamURL:    r.StreamURL,
		RetentionDay: r.RetentionDays,
	}
	if !r.lastByteAt.IsZero() {
		s.LastByteAt = r.lastByteAt.UTC().Format(time.RFC3339)
	}
	return s
}

// Run captures the stream continuously until ctx is cancelled.
func (r *Recorder) Run(ctx context.Context) {
	_ = os.MkdirAll(r.SegDir, 0o755)
	go r.retentionLoop(ctx)

	var (
		attempt        int
		disconnectedAt time.Time
	)

	for ctx.Err() == nil {
		attemptStart := r.Now().UTC()
		gotData, err := r.captureOnce(ctx, func(firstByteAt time.Time) {
			attempt = 0
			if !disconnectedAt.IsZero() && r.Store != nil {
				if firstByteAt.Sub(disconnectedAt) >= 2*time.Second {
					r.mu.RLock()
					reason := r.lastError
					r.mu.RUnlock()
					_ = r.Store.AddGap(ctx, disconnectedAt.UnixMilli(), firstByteAt.UnixMilli(), reason)
				}
				disconnectedAt = time.Time{}
			}
		})

		r.mu.Lock()
		r.connected = false
		if err != nil && ctx.Err() == nil {
			r.lastError = err.Error()
			r.reconnects++
			log.Printf("stream disconnected (%v); reconnecting", err)
		}
		r.mu.Unlock()

		if ctx.Err() != nil {
			break
		}
		if disconnectedAt.IsZero() {
			if gotData {
				disconnectedAt = r.Now().UTC()
			} else {
				disconnectedAt = attemptStart
			}
		}

		idx := attempt
		if idx >= len(r.Backoff) {
			idx = len(r.Backoff) - 1
		}
		wait := r.Backoff[idx]
		attempt++

		timer := time.NewTimer(wait)
		select {
		case <-ctx.Done():
			timer.Stop()
			return
		case <-timer.C:
		}
	}
}

func (r *Recorder) captureOnce(ctx context.Context, onFirstByte func(time.Time)) (bool, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, r.StreamURL, nil)
	if err != nil {
		return false, err
	}
	req.Header.Set("User-Agent", "RadioRecorder/2.0 (Linux)")

	resp, err := r.Client.Do(req)
	if err != nil {
		return false, err
	}
	defer resp.Body.Close()

	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return false, fmt.Errorf("HTTP %d", resp.StatusCode)
	}
	ct := strings.ToLower(resp.Header.Get("Content-Type"))
	if strings.HasPrefix(ct, "text/") || strings.Contains(ct, "mpegurl") {
		return false, fmt.Errorf("unsupported content-type %q", ct)
	}

	var (
		gotData    bool
		curMinute  int64 = -1
		curFile    *os.File
		buf        = make([]byte, 16*1024)
	)
	defer func() {
		if curFile != nil {
			_ = curFile.Close()
		}
	}()

	for {
		n, readErr := resp.Body.Read(buf)
		if n > 0 {
			now := r.Now().UTC()
			if !gotData {
				gotData = true
				r.mu.Lock()
				r.connected = true
				r.lastError = ""
				r.mu.Unlock()
				if onFirstByte != nil {
					onFirstByte(now)
				}
			}

			minBucket := now.Unix() / 60
			if minBucket != curMinute || curFile == nil {
				if curFile != nil {
					_ = curFile.Close()
					curFile = nil
				}
				p := SegmentPath(r.SegDir, now)
				if mkErr := os.MkdirAll(filepath.Dir(p), 0o755); mkErr != nil {
					return gotData, mkErr
				}
				f, openErr := os.OpenFile(p, os.O_CREATE|os.O_WRONLY|os.O_APPEND, 0o644)
				if openErr != nil {
					return gotData, openErr
				}
				curFile = f
				curMinute = minBucket
			}

			if _, wErr := curFile.Write(buf[:n]); wErr != nil {
				return gotData, wErr
			}
			r.mu.Lock()
			r.lastByteAt = now
			r.totalBytes += int64(n)
			r.mu.Unlock()
		}
		if readErr != nil {
			if readErr == io.EOF {
				return gotData, fmt.Errorf("stream EOF")
			}
			return gotData, readErr
		}
	}
}

func (r *Recorder) retentionLoop(ctx context.Context) {
	r.PruneNow(ctx)
	ticker := time.NewTicker(1 * time.Hour)
	defer ticker.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
			r.PruneNow(ctx)
		}
	}
}

// PruneNow deletes UTC date directories and DB records older than RetentionDays.
func (r *Recorder) PruneNow(ctx context.Context) {
	cutoff := r.Now().UTC().AddDate(0, 0, -r.RetentionDays)
	cutoffDay := cutoff.Format("2006-01-02")

	entries, err := os.ReadDir(r.SegDir)
	if err == nil {
		for _, e := range entries {
			if !e.IsDir() {
				continue
			}
			name := e.Name()
			if len(name) == 10 && name[4] == '-' && name[7] == '-' && name < cutoffDay {
				_ = os.RemoveAll(filepath.Join(r.SegDir, name))
			}
		}
	}
	if r.Store != nil {
		_ = r.Store.PruneOlderThan(ctx, cutoff)
	}
}

// deadlineConn refreshes read deadlines on every Read so stalled live streams time out cleanly.
type deadlineConn struct {
	net.Conn
	timeout time.Duration
}

func (c *deadlineConn) Read(p []byte) (int, error) {
	_ = c.Conn.SetReadDeadline(time.Now().Add(c.timeout))
	return c.Conn.Read(p)
}

func newStreamingHTTPClient(idleTimeout time.Duration) *http.Client {
	dialer := &net.Dialer{
		Timeout:   15 * time.Second,
		KeepAlive: 30 * time.Second,
	}
	transport := &http.Transport{
		DialContext: func(ctx context.Context, network, addr string) (net.Conn, error) {
			conn, err := dialer.DialContext(ctx, network, addr)
			if err != nil {
				return nil, err
			}
			return &deadlineConn{Conn: conn, timeout: idleTimeout}, nil
		},
		ResponseHeaderTimeout: 15 * time.Second,
		IdleConnTimeout:       60 * time.Second,
	}
	return &http.Client{Transport: transport}
}
