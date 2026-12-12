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

func TestStoreV1MigrationBackfillAndCandidateEpisodes(t *testing.T) {
	ctx := context.Background()
	dbPath := filepath.Join(t.TempDir(), "v1.db")

	// Create a v1 database using the original 11-column schema without radio_programme_id or norm_title.
	st1, err := Open(dbPath)
	if err != nil {
		t.Fatalf("Open initial: %v", err)
	}
	if _, err := st1.db.Exec(`DROP TABLE schedule_items`); err != nil {
		t.Fatal(err)
	}
	const v1DDL = `
	CREATE TABLE schedule_items (
		episode_id     TEXT PRIMARY KEY,
		air_date       TEXT NOT NULL,
		schedule_id    TEXT NOT NULL,
		title          TEXT NOT NULL,
		hour           INTEGER NOT NULL,
		minute         INTEGER NOT NULL,
		start_minutes  INTEGER NOT NULL,
		duration_min   INTEGER NOT NULL,
		start_epoch_ms INTEGER NOT NULL,
		end_epoch_ms   INTEGER NOT NULL,
		updated_at     TEXT NOT NULL
	);`
	if _, err := st1.db.Exec(v1DDL); err != nil {
		t.Fatal(err)
	}
	base := time.Date(2026, 12, 1, 17, 15, 0, 0, time.UTC).UnixMilli()
	if _, err := st1.db.Exec(`
		INSERT INTO schedule_items (
			episode_id, air_date, schedule_id, title, hour, minute,
			start_minutes, duration_min, start_epoch_ms, end_epoch_ms, updated_at
		) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
	`, "2026-12-01_prog_old_1715", "2026-12-01", "prog_old", "اقْرَؤُا القُرْآن", 17, 15, 1035, 30, base, base+30*60_000, "2026-12-01T00:00:00Z"); err != nil {
		t.Fatal(err)
	}
	if err := st1.Close(); err != nil {
		t.Fatal(err)
	}

	// Re-open with current Store.migrate(): should add columns and backfill norm_title.
	st, err := Open(dbPath)
	if err != nil {
		t.Fatalf("Re-open migrated v1 db: %v", err)
	}
	defer st.Close()

	// Insert newer days with radio_programme_id and variant spelling.
	day2 := base + 24*3600_000
	if err := st.ReplaceDaySchedule(ctx, "2026-12-02", []ScheduleItem{
		{
			EpisodeID:        "2026-12-02_prog_new_1715",
			AirDate:          "2026-12-02",
			ScheduleID:       "prog_new",
			RadioProgrammeID: "uuid-iqra",
			Title:            "اقرؤا القرآن",
			Hour:             17,
			Minute:           15,
			StartMinutes:     1035,
			DurationMin:      30,
			StartEpochMs:     day2,
			EndEpochMs:       day2 + 30*60_000,
			UpdatedAt:        "2026-12-02T00:00:00Z",
		},
		{
			EpisodeID:        "2026-12-02_prog_other_1800",
			AirDate:          "2026-12-02",
			ScheduleID:       "prog_other",
			RadioProgrammeID: "uuid-other",
			Title:            "برنامج آخر",
			Hour:             18,
			Minute:           0,
			StartMinutes:     1080,
			DurationMin:      30,
			StartEpochMs:     day2 + 45*60_000,
			EndEpochMs:       day2 + 75*60_000,
			UpdatedAt:        "2026-12-02T00:00:00Z",
		},
	}); err != nil {
		t.Fatal(err)
	}

	all, err := st.AllScheduleItems(ctx, 10)
	if err != nil || len(all) != 3 {
		t.Fatalf("AllScheduleItems got %d, err=%v", len(all), err)
	}
	if all[0].AirDate != "2026-12-02" {
		t.Fatalf("expected newest air_date first, got %s", all[0].AirDate)
	}

	// CandidateEpisodes should match both the UUID row and the backfilled v1 row lacking UUID,
	// even when queried with a slightly different Arabic spelling.
	cands, err := st.CandidateEpisodes(ctx, "uuid-iqra", "prog_new", "إقرؤا القران", base-1000)
	if err != nil {
		t.Fatalf("CandidateEpisodes: %v", err)
	}
	if len(cands) != 2 {
		t.Fatalf("expected 2 candidates (UUID + legacy norm_title fallback), got %d: %+v", len(cands), cands)
	}

	// Unrelated row with a DIFFERENT radioProgrammeId must not match even if schedule_id collided.
	if err := st.ReplaceDaySchedule(ctx, "2026-12-03", []ScheduleItem{
		{
			EpisodeID:        "2026-12-03_prog_new_1900",
			AirDate:          "2026-12-03",
			ScheduleID:       "prog_new",
			RadioProgrammeID: "uuid-different",
			Title:            "اقرؤا القرآن",
			Hour:             19,
			Minute:           0,
			StartMinutes:     1140,
			DurationMin:      30,
			StartEpochMs:     day2 + 24*3600_000,
			EndEpochMs:       day2 + 24*3600_000 + 30*60_000,
			UpdatedAt:        "2026-12-03T00:00:00Z",
		},
	}); err != nil {
		t.Fatal(err)
	}
	filtered, err := st.CandidateEpisodes(ctx, "uuid-iqra", "prog_new", "اقرؤا القرآن", base-1000)
	if err != nil {
		t.Fatal(err)
	}
	if len(filtered) != 2 {
		t.Fatalf("expected uuid-different row excluded, got %d: %+v", len(filtered), filtered)
	}
}

func TestGapsInRangeAndOverlapFromSlice(t *testing.T) {
	ctx := context.Background()
	st, err := Open(filepath.Join(t.TempDir(), "gaps.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer st.Close()

	base := time.Date(2026, 12, 6, 12, 0, 0, 0, time.UTC).UnixMilli()
	// Gap 1: [-10s .. +20s] overlaps start boundary
	_ = st.AddGap(ctx, base-10_000, base+20_000, "g1")
	// Gap 2: [+15s .. +45s] overlaps Gap 1
	_ = st.AddGap(ctx, base+15_000, base+45_000, "g2")
	// Gap 3: [+70s .. +110s] overlaps end boundary (+90s)
	_ = st.AddGap(ctx, base+70_000, base+110_000, "g3")
	// Gap 4: outside window completely
	_ = st.AddGap(ctx, base+200_000, base+230_000, "g4")

	winStart := base
	winEnd := base + 90_000

	gaps, err := st.GapsInRange(ctx, winStart, winEnd)
	if err != nil {
		t.Fatalf("GapsInRange: %v", err)
	}
	if len(gaps) != 3 {
		t.Fatalf("expected 3 overlapping gaps, got %d", len(gaps))
	}

	gotSlice := OverlapGapSecondsFromSlice(gaps, winStart, winEnd)
	gotDB, err := st.OverlapGapSeconds(ctx, winStart, winEnd)
	if err != nil {
		t.Fatalf("OverlapGapSeconds: %v", err)
	}
	// [0..45s] = 45s, [70..90s] = 20s => 65s
	if gotSlice != 65 || gotDB != 65 {
		t.Fatalf("mismatch: slice=%d db=%d want=65", gotSlice, gotDB)
	}

	// Unsorted slice with out-of-range gaps still yields exact same result.
	unsorted := []Gap{
		{StartEpochMs: base + 200_000, EndEpochMs: base + 230_000},
		gaps[2],
		gaps[0],
		gaps[1],
	}
	if got := OverlapGapSecondsFromSlice(unsorted, winStart, winEnd); got != 65 {
		t.Fatalf("unsorted slice = %d, want 65", got)
	}
}

