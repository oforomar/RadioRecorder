package store

import (
	"context"
	"path/filepath"
	"testing"
	"time"
)

func TestStoreScheduleAndGaps(t *testing.T) {
	ctx := context.Background()
	st, err := Open(filepath.Join(t.TempDir(), "radio.db"))
	if err != nil {
		t.Fatalf("Open: %v", err)
	}
	defer st.Close()

	base := time.Date(2026, 12, 5, 6, 0, 0, 0, time.UTC).UnixMilli()
	items := []ScheduleItem{
		{
			EpisodeID:    "2026-12-05_prog_1111111111_0600",
			AirDate:      "2026-12-05",
			ScheduleID:   "prog_1111111111",
			Title:        "القرآن المجود",
			Hour:         6,
			Minute:       0,
			StartMinutes: 360,
			DurationMin:  45,
			StartEpochMs: base,
			EndEpochMs:   base + 45*60_000,
			UpdatedAt:    "2026-12-05T00:00:00Z",
		},
		{
			EpisodeID:    "2026-12-05_prog_1111111111_2030",
			AirDate:      "2026-12-05",
			ScheduleID:   "prog_1111111111",
			Title:        "القرآن المجود",
			Hour:         20,
			Minute:       30,
			StartMinutes: 1230,
			DurationMin:  45,
			StartEpochMs: base + 14*3600_000 + 30*60_000,
			EndEpochMs:   base + 15*3600_000 + 15*60_000,
			UpdatedAt:    "2026-12-05T00:00:00Z",
		},
	}
	if err := st.ReplaceDaySchedule(ctx, "2026-12-05", items); err != nil {
		t.Fatalf("ReplaceDaySchedule: %v", err)
	}

	got, err := st.ScheduleByDate(ctx, "2026-12-05")
	if err != nil || len(got) != 2 {
		t.Fatalf("ScheduleByDate got %d, err=%v", len(got), err)
	}

	dates, err := st.AvailableDates(ctx, 10)
	if err != nil || len(dates) != 1 || dates[0] != "2026-12-05" {
		t.Fatalf("AvailableDates = %v, err=%v", dates, err)
	}

	// Overlapping gaps should merge cleanly without double-counting.
	_ = st.AddGap(ctx, base+60_000, base+90_000, "net")
	_ = st.AddGap(ctx, base+80_000, base+110_000, "net")
	gapSec, err := st.OverlapGapSeconds(ctx, base, base+45*60_000)
	if err != nil {
		t.Fatalf("OverlapGapSeconds: %v", err)
	}
	if gapSec != 50 {
		t.Fatalf("expected merged gap 50s, got %d", gapSec)
	}
}
