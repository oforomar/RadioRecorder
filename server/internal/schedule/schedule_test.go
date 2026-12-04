package schedule

import (
	"testing"
	"time"
)

func TestParseAPIFeedAndRollover(t *testing.T) {
	raw := []byte(`{
		"isSuccess": true,
		"data": [
			{"day": "2026-12-05T00:00:00", "title": "فقرات اليوم", "fromTime": "12:00 AM", "toTime": "12:15 AM"},
			{"day": "2026-12-05T00:00:00", "title": "المصحف المرتل", "fromTime": "01:00 AM", "toTime": "01:30 AM"},
			{"day": "2026-12-05T00:00:00", "title": "  القرآن   المجود ", "fromTime": "06:00 AM", "toTime": "06:45 AM"},
			{"day": "2026-12-05T00:00:00", "title": "القرآن المجود", "fromTime": "08:30 PM", "toTime": "09:15 PM"},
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

	// Check 11:50 PM -> 12:10 AM crosses midnight cleanly (20 minutes).
	var ibtihalFound bool
	for _, it := range items {
		if it.Title == "ابتهال" {
			ibtihalFound = true
			if it.DurationMin != 20 {
				t.Fatalf("ibtihal duration = %d, want 20", it.DurationMin)
			}
		}
	}
	if !ibtihalFound {
		t.Fatalf("missing ابتهال")
	}
}

func TestCircularMinuteDiff(t *testing.T) {
	if got := CircularMinuteDiff(1430, 10); got != 20 {
		t.Fatalf("got %d, want 20", got)
	}
	if got := CircularMinuteDiff(360, 420); got != 60 {
		t.Fatalf("got %d, want 60", got)
	}
}
