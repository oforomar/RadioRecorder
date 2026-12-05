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

func TestAPICatalogAndSmartEpisodeMatching(t *testing.T) {
	dir := t.TempDir()
	segDir := filepath.Join(dir, "segments")
	st, err := store.Open(filepath.Join(dir, "radio.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer st.Close()

	loc := schedule.CairoLocation()
	iqraID := schedule.MakeProgramID("اقرأوا القرآن")
	iqraDay1 := time.Date(2026, 12, 3, 17, 15, 0, 0, loc) // Thursday (bit 3 = 8)
	iqraDay2 := time.Date(2026, 12, 5, 19, 30, 0, 0, loc) // Saturday (bit 5 = 32), >90m shift!
	qmID := schedule.MakeProgramID("القرآن المجود")
	qmMorning := time.Date(2026, 12, 5, 6, 0, 0, 0, loc)
	qmEvening := time.Date(2026, 12, 5, 20, 30, 0, 0, loc)

	if err := st.ReplaceDaySchedule(context.Background(), "2026-12-03", []store.ScheduleItem{
		{
			EpisodeID: "2026-12-03_" + iqraID + "_1715", AirDate: "2026-12-03",
			ScheduleID: iqraID, RadioProgrammeID: "uuid-iqra", Title: "اقْرَأُوا القُرْآن",
			Hour: 17, Minute: 15, StartMinutes: 17*60 + 15, DurationMin: 2,
			StartEpochMs: iqraDay1.UnixMilli(), EndEpochMs: iqraDay1.Add(2 * time.Minute).UnixMilli(),
			UpdatedAt: "2026-12-03T01:00:00Z",
		},
	}); err != nil {
		t.Fatal(err)
	}
	if err := st.ReplaceDaySchedule(context.Background(), "2026-12-05", []store.ScheduleItem{
		{
			EpisodeID: "2026-12-05_" + iqraID + "_1930", AirDate: "2026-12-05",
			ScheduleID: iqraID, RadioProgrammeID: "uuid-iqra", Title: "اقرأوا القرآن",
			Hour: 19, Minute: 30, StartMinutes: 19*60 + 30, DurationMin: 2,
			StartEpochMs: iqraDay2.UnixMilli(), EndEpochMs: iqraDay2.Add(2 * time.Minute).UnixMilli(),
			UpdatedAt: "2026-12-05T01:00:00Z",
		},
		{
			EpisodeID: "2026-12-05_" + qmID + "_0600", AirDate: "2026-12-05",
			ScheduleID: qmID, RadioProgrammeID: "uuid-qm", Title: "القرآن المجود",
			Hour: 6, Minute: 0, StartMinutes: 360, DurationMin: 2,
			StartEpochMs: qmMorning.UnixMilli(), EndEpochMs: qmMorning.Add(2 * time.Minute).UnixMilli(),
			UpdatedAt: "2026-12-05T01:00:00Z",
		},
		{
			EpisodeID: "2026-12-05_" + qmID + "_2030", AirDate: "2026-12-05",
			ScheduleID: qmID, RadioProgrammeID: "uuid-qm", Title: "القرآن المجود",
			Hour: 20, Minute: 30, StartMinutes: 1230, DurationMin: 2,
			StartEpochMs: qmEvening.UnixMilli(), EndEpochMs: qmEvening.Add(2 * time.Minute).UnixMilli(),
			UpdatedAt: "2026-12-05T01:00:00Z",
		},
	}); err != nil {
		t.Fatal(err)
	}

	// Write segments for iqraDay1 & iqraDay2 & qmMorning & qmEvening.
	for _, base := range []time.Time{iqraDay1, iqraDay2, qmMorning, qmEvening} {
		for m := -1; m <= 3; m++ {
			p := recorder.SegmentPath(segDir, base.Add(time.Duration(m)*time.Minute))
			_ = os.MkdirAll(filepath.Dir(p), 0o755)
			_ = os.WriteFile(p, bytes.Repeat([]byte{0xFF, 0xFB, 0x60, 0x64}, 5*1024), 0o644)
		}
	}

	srv := New(st, nil, segDir, "tok")
	srv.Now = func() time.Time { return qmEvening.Add(15 * time.Minute) }
	ts := httptest.NewServer(srv.Handler())
	defer ts.Close()

	// 1. GET /api/schedule?date=all returns 3 deduplicated slots with observedDays and latest available episode.
	req, _ := http.NewRequest("GET", ts.URL+"/api/schedule?date=all", nil)
	req.Header.Set("Authorization", "Bearer tok")
	resp, err := http.DefaultClient.Do(req)
	if err != nil || resp.StatusCode != 200 {
		t.Fatalf("/api/schedule?date=all failed: err=%v status=%v", err, resp)
	}
	var schedResp struct {
		Date      string                `json:"date"`
		HasToday  bool                  `json:"hasToday"`
		TodayDate string                `json:"todayDate"`
		Programs  []scheduleProgramResp `json:"programs"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&schedResp); err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()

	if schedResp.Date != "all" || !schedResp.HasToday || schedResp.TodayDate != "2026-12-05" {
		t.Fatalf("unexpected catalog meta: %+v", schedResp)
	}
	if len(schedResp.Programs) != 3 {
		t.Fatalf("expected 3 deduplicated slots, got %d: %+v", len(schedResp.Programs), schedResp.Programs)
	}
	iqraSlot := schedResp.Programs[1] // 19:30 between 06:00 and 20:30
	wantMask := schedule.WeekdayBit(time.Thursday) | schedule.WeekdayBit(time.Saturday)
	if !iqraSlot.SingleDailySlot || iqraSlot.ObservedDays != wantMask || !iqraSlot.Available || iqraSlot.RadioProgrammeID != "uuid-iqra" {
		t.Fatalf("unexpected iqra catalog slot: %+v", iqraSlot)
	}

	// 2. GET /api/schedule?date=2026-12-03 enriches single-day row with observedDays & singleDailySlot.
	req, _ = http.NewRequest("GET", ts.URL+"/api/schedule?date=2026-12-03", nil)
	req.Header.Set("Authorization", "Bearer tok")
	resp, _ = http.DefaultClient.Do(req)
	var dayResp struct {
		Programs []scheduleProgramResp `json:"programs"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&dayResp)
	resp.Body.Close()
	if len(dayResp.Programs) != 1 || dayResp.Programs[0].ObservedDays != wantMask || !dayResp.Programs[0].SingleDailySlot {
		t.Fatalf("expected enriched single-day row, got %+v", dayResp.Programs)
	}

	// 3. GET /api/episodes with singleDailySlot=true & slotMinutes=1035 (17:15) catches >90m shifted 19:30 airing via normalized Arabic title / UUID.
	req, _ = http.NewRequest("GET", ts.URL+"/api/episodes?radioProgrammeId=uuid-iqra&title=%D8%A7%D9%82%D8%B1%D8%A7%D9%88%D8%A7%20%D8%A7%D9%84%D9%82%D8%B1%D8%A7%D9%86&slotMinutes=1035&singleDailySlot=true", nil)
	req.Header.Set("Authorization", "Bearer tok")
	resp, _ = http.DefaultClient.Do(req)
	var epResp struct {
		Episodes []scheduleProgramResp `json:"episodes"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&epResp)
	resp.Body.Close()
	if len(epResp.Episodes) != 2 {
		t.Fatalf("expected both shifted iqra episodes, got %d: %+v", len(epResp.Episodes), epResp.Episodes)
	}

	// 4. GET /api/episodes with singleDailySlot=false keeps morning/evening isolation even with UUID.
	req, _ = http.NewRequest("GET", ts.URL+"/api/episodes?radioProgrammeId=uuid-qm&slotMinutes=360&singleDailySlot=false", nil)
	req.Header.Set("Authorization", "Bearer tok")
	resp, _ = http.DefaultClient.Do(req)
	epResp.Episodes = nil
	_ = json.NewDecoder(resp.Body).Decode(&epResp)
	resp.Body.Close()
	if len(epResp.Episodes) != 1 || epResp.Episodes[0].Hour != 6 {
		t.Fatalf("expected only morning القرآن المجود, got %+v", epResp.Episodes)
	}

	// 5. GET /api/episodes with slotMinutes=-1 (awaitingSchedule discovery) returns normalized Arabic matches.
	req, _ = http.NewRequest("GET", ts.URL+"/api/episodes?title=%D8%A7%D9%82%D8%B1%D8%A7%D9%88%D8%A7+%D8%A7%D9%84%D9%82%D8%B1%D8%A7%D9%86&slotMinutes=-1", nil)
	req.Header.Set("Authorization", "Bearer tok")
	resp, _ = http.DefaultClient.Do(req)
	epResp.Episodes = nil
	_ = json.NewDecoder(resp.Body).Decode(&epResp)
	resp.Body.Close()
	if len(epResp.Episodes) != 2 {
		t.Fatalf("expected 2 discovered episodes for awaiting program, got %d", len(epResp.Episodes))
	}
}

