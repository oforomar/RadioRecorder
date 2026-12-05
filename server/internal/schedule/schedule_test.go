package schedule

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"sync/atomic"
	"testing"
	"time"

	"github.com/oforomar/radiorecorder/server/internal/store"
)

func TestParseAPIFeedAndRollover(t *testing.T) {
	raw := []byte(`{
		"isSuccess": true,
		"data": [
			{"day": "2026-12-05T00:00:00", "title": "فقرات اليوم", "fromTime": "12:00 AM", "toTime": "12:15 AM"},
			{"day": "2026-12-05T00:00:00", "title": "المصحف المرتل", "fromTime": "01:00 AM", "toTime": "01:30 AM", "radioProgrammeId": "uuid-murattal"},
			{"day": "2026-12-05T00:00:00", "title": "  القرآن   المجود ", "fromTime": "06:00 AM", "toTime": "06:45 AM", "radioProgrammeId": "null"},
			{"day": "2026-12-05T00:00:00", "title": "القرآن المجود", "fromTime": "08:30 PM", "toTime": "09:15 PM", "radioProgrammeId": null},
			{"day": "2026-12-05T00:00:00", "title": "ابتهال", "fromTime": "11:50 PM", "toTime": "12:10 AM"},
			{"day": "2026-12-05T00:00:00", "title": "ربط", "fromTime": "12:58 AM", "toTime": "12:59 AM"},
			{"day": "2026-12-05T00:00:00", "title": "وقت غير صالح", "fromTime": "25:99 PM", "toTime": "11:00 PM"}
		]
	}`)

	loc := CairoLocation()
	now := time.Date(2026, 12, 5, 0, 0, 0, 0, loc)
	date, items, err := ParseAPIFeed(raw, loc, now, now)
	if err != nil {
		t.Fatalf("ParseAPIFeed: %v", err)
	}
	if date != "2026-12-05" {
		t.Fatalf("date = %q, want 2026-12-05", date)
	}
	if len(items) != 5 {
		t.Fatalf("len(items) = %d, want 5", len(items))
	}

	// Items are sorted by startMinutes, so 00:58 ("ربط") is first.
	rabt := items[0]
	if rabt.Title != "ربط" || rabt.Hour != 0 || rabt.Minute != 58 {
		t.Fatalf("unexpected first item: %+v", rabt)
	}
	// Because "ربط" appeared after 11:50 PM in the API array, its real start is 2026-12-06 00:58 Cairo.
	wantRabtStart := time.Date(2026, 12, 6, 0, 58, 0, 0, loc).UnixMilli()
	if rabt.StartEpochMs != wantRabtStart {
		t.Fatalf("rabt startEpochMs = %d (%v), want %d (%v)",
			rabt.StartEpochMs, time.UnixMilli(rabt.StartEpochMs).In(loc),
			wantRabtStart, time.UnixMilli(wantRabtStart).In(loc))
	}

	// Check radioProgrammeId extraction & "null" sanitization.
	for _, it := range items {
		switch it.Title {
		case "المصحف المرتل":
			if it.RadioProgrammeID != "uuid-murattal" {
				t.Fatalf("expected uuid-murattal, got %q", it.RadioProgrammeID)
			}
		case "القرآن المجود":
			if it.RadioProgrammeID != "" {
				t.Fatalf("expected empty sanitized radioProgrammeId, got %q", it.RadioProgrammeID)
			}
		case "ابتهال":
			if it.DurationMin != 20 {
				t.Fatalf("ibtihal duration = %d, want 20", it.DurationMin)
			}
		}
	}
}

func TestCircularMinuteDiffAndWeekdayBit(t *testing.T) {
	if got := CircularMinuteDiff(1430, 10); got != 20 {
		t.Fatalf("got %d, want 20", got)
	}
	if got := CircularMinuteDiff(360, 420); got != 60 {
		t.Fatalf("got %d, want 60", got)
	}

	cases := map[time.Weekday]int{
		time.Monday:    1,
		time.Tuesday:   2,
		time.Wednesday: 4,
		time.Thursday:  8,
		time.Friday:    16,
		time.Saturday:  32,
		time.Sunday:    64,
	}
	all := 0
	for day, want := range cases {
		got := WeekdayBit(day)
		if got != want {
			t.Fatalf("WeekdayBit(%v) = %d, want %d", day, got, want)
		}
		all |= got
	}
	if all != AllDaysMask {
		t.Fatalf("combined mask = %d, want %d", all, AllDaysMask)
	}
}

func TestNextCairoDailySyncIs0005(t *testing.T) {
	loc := CairoLocation()
	before := time.Date(2026, 12, 5, 0, 2, 0, 0, loc)
	gotBefore := nextCairoDailySync(before)
	if gotBefore.Day() != 5 || gotBefore.Hour() != 0 || gotBefore.Minute() != 5 {
		t.Fatalf("before 00:05 got %v", gotBefore)
	}

	after := time.Date(2026, 12, 5, 0, 5, 0, 0, loc)
	gotAfter := nextCairoDailySync(after)
	if gotAfter.Day() != 6 || gotAfter.Hour() != 0 || gotAfter.Minute() != 5 {
		t.Fatalf("at 00:05 got %v", gotAfter)
	}
}

func TestSyncDateExplicitPayloadMismatchAndBackfill(t *testing.T) {
	ctx := context.Background()
	st, err := store.Open(filepath.Join(t.TempDir(), "sync.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer st.Close()

	var requested []string
	var callCount atomic.Int32
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		body, _ := io.ReadAll(r.Body)
		var req struct {
			Date string `json:"date"`
		}
		_ = json.Unmarshal(body, &req)
		requested = append(requested, req.Date)
		callCount.Add(1)

		switch req.Date {
		case "2026-12-05":
			// First call returns yesterday's stale day to verify ErrDateMismatch rejection.
			if callCount.Load() == 1 {
				_, _ = w.Write([]byte(`{"isSuccess":true,"data":[{"day":"2026-12-04T00:00:00","title":"برنامج","fromTime":"06:00 AM","toTime":"06:30 AM"}]}`))
				return
			}
			_, _ = w.Write([]byte(`{"isSuccess":true,"data":[{"day":"2026-12-05T00:00:00","title":"برنامج اليوم","fromTime":"06:00 AM","toTime":"06:30 AM"}]}`))
		case "2026-12-04":
			_, _ = w.Write([]byte(`{"isSuccess":true,"data":[]}`))
		default:
			_, _ = w.Write([]byte(`{"isSuccess":true,"data":[{"day":"` + req.Date + `T00:00:00","title":"برنامج قديم","fromTime":"08:00 AM","toTime":"08:30 AM"}]}`))
		}
	}))
	defer srv.Close()

	loc := CairoLocation()
	syncer := NewSyncer(st, srv.URL)
	syncer.Now = func() time.Time { return time.Date(2026, 12, 5, 0, 10, 0, 0, loc) }
	syncer.BackfillDays = 3
	syncer.BackfillPace = 0

	// 1. Stale response for 2026-12-05 must fail with ErrDateMismatch and NOT overwrite DB.
	_, _, err = syncer.SyncOnce(ctx)
	if !errors.Is(err, ErrDateMismatch) {
		t.Fatalf("expected ErrDateMismatch, got %v", err)
	}
	if len(requested) != 1 || requested[0] != "2026-12-05" {
		t.Fatalf("expected explicit date POST 2026-12-05, got %v", requested)
	}

	// 2. BackfillMissing over 3 days: 12-05 succeeds, 12-04 returns empty (cached), 12-03 succeeds.
	synced := syncer.BackfillMissing(ctx)
	if synced != 2 {
		t.Fatalf("expected 2 backfilled days, got %d", synced)
	}

	// Second BackfillMissing call skips 12-05, 12-03 (in DB) and 12-04 (recent ErrEmptySchedule cache).
	beforeCalls := callCount.Load()
	syncedAgain := syncer.BackfillMissing(ctx)
	if syncedAgain != 0 || callCount.Load() != beforeCalls {
		t.Fatalf("expected cached empty skip and 0 requests, got synced=%d callsDelta=%d", syncedAgain, callCount.Load()-beforeCalls)
	}
}

func TestAggregateCatalogSlotsAndDistinctTimes(t *testing.T) {
	items := []store.ScheduleItem{
		// Single-daily shifted show: prayer-linked, 2h shift (>90m), plus one day missing radioProgrammeId.
		{
			EpisodeID: "2026-12-05_iqra_1715", AirDate: "2026-12-05", ScheduleID: "prog_iqra",
			RadioProgrammeID: "uuid-iqra", Title: "اقْرَأُوا القُرْآن", Hour: 17, Minute: 15, StartMinutes: 17*60 + 15, DurationMin: 30,
		},
		{
			EpisodeID: "2026-12-04_iqra_1720", AirDate: "2026-12-04", ScheduleID: "prog_iqra",
			RadioProgrammeID: "uuid-iqra", Title: "اقرأوا القرآن", Hour: 17, Minute: 20, StartMinutes: 17*60 + 20, DurationMin: 30,
		},
		{
			EpisodeID: "2026-12-02_iqra_1930", AirDate: "2026-12-02", ScheduleID: "prog_iqra_alt",
			RadioProgrammeID: "", Title: "اقراوا القران", Hour: 19, Minute: 30, StartMinutes: 19*60 + 30, DurationMin: 30,
		},
		// Repeated-per-day title: morning (06:00 & 06:04 jitter) vs evening (20:30).
		{
			EpisodeID: "2026-12-05_qm_0600", AirDate: "2026-12-05", ScheduleID: "prog_qm",
			RadioProgrammeID: "uuid-qm", Title: "القرآن المجود", Hour: 6, Minute: 0, StartMinutes: 360, DurationMin: 45,
		},
		{
			EpisodeID: "2026-12-05_qm_2030", AirDate: "2026-12-05", ScheduleID: "prog_qm",
			RadioProgrammeID: "uuid-qm", Title: "القرآن المجود", Hour: 20, Minute: 30, StartMinutes: 1230, DurationMin: 45,
		},
		{
			EpisodeID: "2026-12-04_qm_0604", AirDate: "2026-12-04", ScheduleID: "prog_qm",
			RadioProgrammeID: "uuid-qm", Title: "القرآن المجود", Hour: 6, Minute: 4, StartMinutes: 364, DurationMin: 45,
		},
		{
			EpisodeID: "2026-12-04_qm_2030", AirDate: "2026-12-04", ScheduleID: "prog_qm",
			RadioProgrammeID: "uuid-qm", Title: "القرآن المجود", Hour: 20, Minute: 30, StartMinutes: 1230, DurationMin: 45,
		},
		// Non-today show (Sunday 2026-11-29).
		{
			EpisodeID: "2026-11-29_sun_1100", AirDate: "2026-11-29", ScheduleID: "prog_sun",
			RadioProgrammeID: "uuid-sun", Title: "ندوة الأحد", Hour: 11, Minute: 0, StartMinutes: 660, DurationMin: 40,
		},
	}

	slots := AggregateCatalogSlots(items, "2026-12-05")
	if len(slots) != 4 {
		t.Fatalf("expected 4 catalog slots (2x القرآن المجود + iqra + sun), got %d: %+v", len(slots), slots)
	}

	// Morning القرآن المجود collapsed 06:00 and 06:04 jitter into ["06:00"].
	morning := slots[0]
	if morning.Title != "القرآن المجود" || morning.Hour != 6 || morning.SingleDailySlot || !morning.AirsToday {
		t.Fatalf("unexpected morning slot: %+v", morning)
	}
	if len(morning.DistinctTimes) != 1 || morning.DistinctTimes[0] != "06:00" {
		t.Fatalf("expected collapsed jitter distinctTimes=[06:00], got %v", morning.DistinctTimes)
	}

	// Sunday show does not air today, observedDays = Sunday(64).
	sun := slots[1]
	if sun.AirsToday || sun.ObservedDays != WeekdayBit(time.Sunday) || !sun.SingleDailySlot {
		t.Fatalf("unexpected sunday slot: %+v", sun)
	}

	// Single-daily shifted show merged all 3 airings (Sat + Fri + Wed), distinctTimes=["17:15", "19:30"].
	iqra := slots[2]
	if !iqra.SingleDailySlot || len(iqra.Entries) != 3 || !iqra.AirsToday {
		t.Fatalf("unexpected iqra slot: %+v", iqra)
	}
	wantDays := WeekdayBit(time.Saturday) | WeekdayBit(time.Friday) | WeekdayBit(time.Wednesday)
	if iqra.ObservedDays != wantDays {
		t.Fatalf("iqra observedDays = %d, want %d", iqra.ObservedDays, wantDays)
	}
	if len(iqra.DistinctTimes) != 2 || iqra.DistinctTimes[0] != "17:15" || iqra.DistinctTimes[1] != "19:30" {
		t.Fatalf("iqra distinctTimes = %v, want [17:15 19:30]", iqra.DistinctTimes)
	}
}

