package store

import (
	"context"
	"database/sql"
	"fmt"
	"os"
	"path/filepath"
	"time"

	_ "modernc.org/sqlite"
)

// ScheduleItem represents one normalized broadcast airing stored in SQLite.
type ScheduleItem struct {
	EpisodeID    string `json:"episodeId"`
	AirDate      string `json:"airDate"`      // YYYY-MM-DD (Cairo)
	ScheduleID   string `json:"id"`           // prog_<10hex>
	Title        string `json:"title"`
	Hour         int    `json:"hour"`         // 0..23 Cairo wall-clock
	Minute       int    `json:"minute"`       // 0..59
	StartMinutes int    `json:"startMinutes"` // hour*60 + minute
	DurationMin  int    `json:"durationMin"`
	StartEpochMs int64  `json:"startEpochMs"`
	EndEpochMs   int64  `json:"endEpochMs"`
	UpdatedAt    string `json:"updatedAt"`
}

// Gap represents a stream outage window recorded by the ingester.
type Gap struct {
	StartEpochMs int64
	EndEpochMs   int64
	Reason       string
}

type Store struct {
	db *sql.DB
}

func Open(dbPath string) (*Store, error) {
	if err := os.MkdirAll(filepath.Dir(dbPath), 0o755); err != nil {
		return nil, err
	}
	dsn := fmt.Sprintf("file:%s?_pragma=journal_mode(WAL)&_pragma=busy_timeout(5000)&_pragma=synchronous(NORMAL)", dbPath)
	db, err := sql.Open("sqlite", dsn)
	if err != nil {
		return nil, err
	}
	db.SetMaxOpenConns(1) // SQLite single-writer safety
	s := &Store{db: db}
	if err := s.migrate(); err != nil {
		_ = db.Close()
		return nil, err
	}
	return s, nil
}

func (s *Store) Close() error {
	return s.db.Close()
}

func (s *Store) migrate() error {
	const ddl = `
CREATE TABLE IF NOT EXISTS schedule_items (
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
);
CREATE INDEX IF NOT EXISTS idx_schedule_date ON schedule_items (air_date, start_minutes);
CREATE INDEX IF NOT EXISTS idx_schedule_id_date ON schedule_items (schedule_id, air_date);
CREATE INDEX IF NOT EXISTS idx_schedule_end ON schedule_items (end_epoch_ms);

CREATE TABLE IF NOT EXISTS stream_gaps (
	id             INTEGER PRIMARY KEY AUTOINCREMENT,
	start_epoch_ms INTEGER NOT NULL,
	end_epoch_ms   INTEGER NOT NULL,
	reason         TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_gaps_range ON stream_gaps (start_epoch_ms, end_epoch_ms);
`
	_, err := s.db.Exec(ddl)
	return err
}

// ReplaceDaySchedule atomically replaces schedule rows for a given Cairo air date
// (and any rollover items for that broadcast date) without disturbing other dates.
func (s *Store) ReplaceDaySchedule(ctx context.Context, airDate string, items []ScheduleItem) error {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer func() { _ = tx.Rollback() }()

	if _, err := tx.ExecContext(ctx, `DELETE FROM schedule_items WHERE air_date = ?`, airDate); err != nil {
		return err
	}

	stmt, err := tx.PrepareContext(ctx, `
		INSERT OR REPLACE INTO schedule_items (
			episode_id, air_date, schedule_id, title, hour, minute,
			start_minutes, duration_min, start_epoch_ms, end_epoch_ms, updated_at
		) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
	`)
	if err != nil {
		return err
	}
	defer stmt.Close()

	for _, it := range items {
		if _, err := stmt.ExecContext(ctx,
			it.EpisodeID, it.AirDate, it.ScheduleID, it.Title, it.Hour, it.Minute,
			it.StartMinutes, it.DurationMin, it.StartEpochMs, it.EndEpochMs, it.UpdatedAt,
		); err != nil {
			return err
		}
	}
	return tx.Commit()
}

func (s *Store) ScheduleByDate(ctx context.Context, airDate string) ([]ScheduleItem, error) {
	rows, err := s.db.QueryContext(ctx, `
		SELECT episode_id, air_date, schedule_id, title, hour, minute,
		       start_minutes, duration_min, start_epoch_ms, end_epoch_ms, updated_at
		FROM schedule_items
		WHERE air_date = ?
		ORDER BY start_minutes ASC
	`, airDate)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	return scanScheduleItems(rows)
}

func (s *Store) AvailableDates(ctx context.Context, limit int) ([]string, error) {
	if limit <= 0 {
		limit = 60
	}
	rows, err := s.db.QueryContext(ctx, `
		SELECT DISTINCT air_date
		FROM schedule_items
		ORDER BY air_date DESC
		LIMIT ?
	`, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	var dates []string
	for rows.Next() {
		var d string
		if err := rows.Scan(&d); err != nil {
			return nil, err
		}
		dates = append(dates, d)
	}
	return dates, rows.Err()
}

func (s *Store) EpisodeByID(ctx context.Context, episodeID string) (*ScheduleItem, error) {
	rows, err := s.db.QueryContext(ctx, `
		SELECT episode_id, air_date, schedule_id, title, hour, minute,
		       start_minutes, duration_min, start_epoch_ms, end_epoch_ms, updated_at
		FROM schedule_items
		WHERE episode_id = ?
		LIMIT 1
	`, episodeID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	items, err := scanScheduleItems(rows)
	if err != nil {
		return nil, err
	}
	if len(items) == 0 {
		return nil, nil
	}
	return &items[0], nil
}

// RecentItemsByScheduleOrTitle returns schedule items matching scheduleID or title since cutoffMs.
func (s *Store) RecentItemsByScheduleOrTitle(ctx context.Context, scheduleID, title string, sinceMs int64) ([]ScheduleItem, error) {
	var (
		rows *sql.Rows
		err  error
	)
	switch {
	case scheduleID != "" && title != "":
		rows, err = s.db.QueryContext(ctx, `
			SELECT episode_id, air_date, schedule_id, title, hour, minute,
			       start_minutes, duration_min, start_epoch_ms, end_epoch_ms, updated_at
			FROM schedule_items
			WHERE (schedule_id = ? OR title = ?) AND end_epoch_ms >= ?
			ORDER BY start_epoch_ms DESC
		`, scheduleID, title, sinceMs)
	case scheduleID != "":
		rows, err = s.db.QueryContext(ctx, `
			SELECT episode_id, air_date, schedule_id, title, hour, minute,
			       start_minutes, duration_min, start_epoch_ms, end_epoch_ms, updated_at
			FROM schedule_items
			WHERE schedule_id = ? AND end_epoch_ms >= ?
			ORDER BY start_epoch_ms DESC
		`, scheduleID, sinceMs)
	case title != "":
		rows, err = s.db.QueryContext(ctx, `
			SELECT episode_id, air_date, schedule_id, title, hour, minute,
			       start_minutes, duration_min, start_epoch_ms, end_epoch_ms, updated_at
			FROM schedule_items
			WHERE title = ? AND end_epoch_ms >= ?
			ORDER BY start_epoch_ms DESC
		`, title, sinceMs)
	default:
		rows, err = s.db.QueryContext(ctx, `
			SELECT episode_id, air_date, schedule_id, title, hour, minute,
			       start_minutes, duration_min, start_epoch_ms, end_epoch_ms, updated_at
			FROM schedule_items
			WHERE end_epoch_ms >= ?
			ORDER BY start_epoch_ms DESC
		`, sinceMs)
	}
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	return scanScheduleItems(rows)
}

func (s *Store) AddGap(ctx context.Context, startMs, endMs int64, reason string) error {
	if endMs <= startMs {
		return nil
	}
	_, err := s.db.ExecContext(ctx, `
		INSERT INTO stream_gaps (start_epoch_ms, end_epoch_ms, reason)
		VALUES (?, ?, ?)
	`, startMs, endMs, reason)
	return err
}

// OverlapGapSeconds returns total outage seconds logged in stream_gaps overlapping [fromMs, toMs].
func (s *Store) OverlapGapSeconds(ctx context.Context, fromMs, toMs int64) (int, error) {
	if toMs <= fromMs {
		return 0, nil
	}
	rows, err := s.db.QueryContext(ctx, `
		SELECT start_epoch_ms, end_epoch_ms
		FROM stream_gaps
		WHERE end_epoch_ms > ? AND start_epoch_ms < ?
		ORDER BY start_epoch_ms ASC
	`, fromMs, toMs)
	if err != nil {
		return 0, err
	}
	defer rows.Close()

	var totalMs int64
	var curStart, curEnd int64
	have := false
	for rows.Next() {
		var gs, ge int64
		if err := rows.Scan(&gs, &ge); err != nil {
			return 0, err
		}
		if gs < fromMs {
			gs = fromMs
		}
		if ge > toMs {
			ge = toMs
		}
		if ge <= gs {
			continue
		}
		if !have {
			curStart, curEnd, have = gs, ge, true
		} else if gs <= curEnd {
			if ge > curEnd {
				curEnd = ge
			}
		} else {
			totalMs += curEnd - curStart
			curStart, curEnd = gs, ge
		}
	}
	if have {
		totalMs += curEnd - curStart
	}
	return int(totalMs / 1000), rows.Err()
}

// PruneOlderThan removes schedule items and gaps older than cutoff.
func (s *Store) PruneOlderThan(ctx context.Context, cutoff time.Time) error {
	cutoffMs := cutoff.UnixMilli()
	if _, err := s.db.ExecContext(ctx, `DELETE FROM schedule_items WHERE end_epoch_ms < ?`, cutoffMs); err != nil {
		return err
	}
	if _, err := s.db.ExecContext(ctx, `DELETE FROM stream_gaps WHERE end_epoch_ms < ?`, cutoffMs); err != nil {
		return err
	}
	return nil
}

func scanScheduleItems(rows *sql.Rows) ([]ScheduleItem, error) {
	var out []ScheduleItem
	for rows.Next() {
		var it ScheduleItem
		if err := rows.Scan(
			&it.EpisodeID, &it.AirDate, &it.ScheduleID, &it.Title,
			&it.Hour, &it.Minute, &it.StartMinutes, &it.DurationMin,
			&it.StartEpochMs, &it.EndEpochMs, &it.UpdatedAt,
		); err != nil {
			return nil, err
		}
		out = append(out, it)
	}
	return out, rows.Err()
}
