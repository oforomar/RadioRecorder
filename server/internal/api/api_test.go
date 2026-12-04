package api

import (
	"bytes"
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"
	"time"

	"github.com/oforomar/radiorecorder/server/internal/recorder"
	"github.com/oforomar/radiorecorder/server/internal/schedule"
	"github.com/oforomar/radiorecorder/server/internal/store"
)

func TestAPIAuthScheduleEpisodesAndDownload(t *testing.T) {
	dir := t.TempDir()
	segDir := filepath.Join(dir, "segments")
	st, err := store.Open(filepath.Join(dir, "radio.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer st.Close()

	loc := schedule.CairoLocation()
	// 06:00 -> 06:02 Cairo (2 minutes) + 20:30 -> 20:32 Cairo (repeated title).
	startMorning := time.Date(2026, 12, 5, 6, 0, 0, 0, loc)
	startEvening := time.Date(2026, 12, 5, 20, 30, 0, 0, loc)
	schedID := schedule.MakeProgramID("القرآن المجود")

	items := []store.ScheduleItem{
		{
			EpisodeID:    "2026-12-05_" + schedID + "_0600",
			AirDate:      "2026-12-05",
			ScheduleID:   schedID,
			Title:        "القرآن المجود",
			Hour:         6,
			Minute:       0,
			StartMinutes: 360,
			DurationMin:  2,
			StartEpochMs: startMorning.UnixMilli(),
			EndEpochMs:   startMorning.Add(2 * time.Minute).UnixMilli(),
			UpdatedAt:    "2026-12-05T00:00:00Z",
		},
		{
			EpisodeID:    "2026-12-05_" + schedID + "_2030",
			AirDate:      "2026-12-05",
			ScheduleID:   schedID,
			Title:        "القرآن المجود",
			Hour:         20,
			Minute:       30,
			StartMinutes: 1230,
			DurationMin:  2,
			StartEpochMs: startEvening.UnixMilli(),
			EndEpochMs:   startEvening.Add(2 * time.Minute).UnixMilli(),
			UpdatedAt:    "2026-12-05T00:00:00Z",
		},
	}
	if err := st.ReplaceDaySchedule(context.Background(), "2026-12-05", items); err != nil {
		t.Fatal(err)
	}

	// Write segments for morning slot [05:59..06:04] and evening slot [20:29..20:34].
	for _, base := range []time.Time{startMorning, startEvening} {
		for m := -1; m <= 3; m++ {
			p := recorder.SegmentPath(segDir, base.Add(time.Duration(m)*time.Minute))
			_ = os.MkdirAll(filepath.Dir(p), 0o755)
			_ = os.WriteFile(p, bytes.Repeat([]byte{0xFF, 0xFB, 0x60, 0x64}, 5*1024), 0o644)
		}
	}

	srv := New(st, nil, segDir, "secret-token")
	srv.Now = func() time.Time { return startEvening.Add(10 * time.Minute) }
	ts := httptest.NewServer(srv.Handler())
	defer ts.Close()

	// 1. /healthz works without auth.
	resp, err := http.Get(ts.URL + "/healthz")
	if err != nil || resp.StatusCode != 200 {
		t.Fatalf("/healthz failed: err=%v status=%v", err, resp)
	}
	resp.Body.Close()

	// 2. /api/schedule rejects missing/wrong token.
	resp, _ = http.Get(ts.URL + "/api/schedule")
	if resp.StatusCode != http.StatusUnauthorized {
		t.Fatalf("expected 401 without token, got %d", resp.StatusCode)
	}
	resp.Body.Close()

	// 3. /api/episodes filters repeated title to morning slot only.
	req, _ := http.NewRequest("GET", ts.URL+"/api/episodes?scheduleId="+schedID+"&slotMinutes=360&leadMin=1&trailMin=2", nil)
	req.Header.Set("Authorization", "Bearer secret-token")
	resp, err = http.DefaultClient.Do(req)
	if err != nil || resp.StatusCode != 200 {
		t.Fatalf("/api/episodes failed: err=%v status=%v", err, resp.StatusCode)
	}
	var epBody struct {
		Episodes []scheduleProgramResp `json:"episodes"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&epBody); err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if len(epBody.Episodes) != 1 || epBody.Episodes[0].Hour != 6 {
		t.Fatalf("expected only morning slot episode, got %+v", epBody.Episodes)
	}

	// 4. Download episode MP3 and verify ID3v2.3 header + headers.
	epID := epBody.Episodes[0].EpisodeID
	req, _ = http.NewRequest("GET", ts.URL+"/api/episodes/"+epID+".mp3?leadMin=1&trailMin=2", nil)
	req.Header.Set("Authorization", "Bearer secret-token")
	resp, err = http.DefaultClient.Do(req)
	if err != nil || resp.StatusCode != 200 {
		t.Fatalf("download failed: err=%v status=%v", err, resp.StatusCode)
	}
	defer resp.Body.Close()
	if resp.Header.Get("Content-Type") != "audio/mpeg" {
		t.Fatalf("content-type = %q", resp.Header.Get("Content-Type"))
	}
	if resp.Header.Get("X-Recording-Status") != "OK" {
		t.Fatalf("status header = %q", resp.Header.Get("X-Recording-Status"))
	}
	var buf bytes.Buffer
	_, _ = buf.ReadFrom(resp.Body)
	if !bytes.HasPrefix(buf.Bytes(), []byte("ID3")) {
		t.Fatalf("expected ID3 header prefix")
	}
	if buf.Len() < 100*1024 {
		t.Fatalf("unexpected small mp3 size: %d", buf.Len())
	}
}
