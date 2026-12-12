package store

import (
	"cmp"
	"context"
	"database/sql"
	"fmt"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"time"

	"github.com/oforomar/radiorecorder/server/internal/arabic"
	_ "modernc.org/sqlite"
)

// ScheduleItem represents one normalized broadcast airing stored in SQLite.
type ScheduleItem struct {
	EpisodeID        string `json:"episodeId"`
	AirDate          string `json:"airDate"`      // YYYY-MM-DD (Cairo)
	ScheduleID       string `json:"id"`           // prog_<10hex>
	RadioProgrammeID string `json:"radioProgrammeId"`
	Title            string `json:"title"`
	NormTitle        string `json:"-"`
	Hour             int    `json:"hour"`         // 0..23 Cairo wall-clock
	Minute           int    `json:"minute"`       // 0..59
	StartMinutes     int    `json:"startMinutes"` // hour*60 + minute
	DurationMin      int    `json:"durationMin"`
	StartEpochMs     int64  `json:"startEpochMs"`
	EndEpochMs       int64  `json:"endEpochMs"`
	UpdatedAt        string `json:"updatedAt"`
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
	episode_id         TEXT PRIMARY KEY,
	air_date           TEXT NOT NULL,
	schedule_id        TEXT NOT NULL,
	radio_programme_id TEXT NOT NULL DEFAULT '',
	title              TEXT NOT NULL,
	norm_title         TEXT NOT NULL DEFAULT '',
	hour               INTEGER NOT NULL,
	minute             INTEGER NOT NULL,
	start_minutes      INTEGER NOT NULL,
	duration_min       INTEGER NOT NULL,
	start_epoch_ms     INTEGER NOT NULL,
	end_epoch_ms       INTEGER NOT NULL,
	updated_at         TEXT NOT NULL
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
	if _, err := s.db.Exec(ddl); err != nil {
		return err
	}

	cols, err := s.scheduleColumns()
	if err != nil {
		return err
	}
	if !cols["radio_programme_id"] {
		if _, err := s.db.Exec(`ALTER TABLE schedule_items ADD COLUMN radio_programme_id TEXT NOT NULL DEFAULT ''`); err != nil {
			return err
		}
	}
	if !cols["norm_title"] {
		if _, err := s.db.Exec(`ALTER TABLE schedule_items ADD COLUMN norm_title TEXT NOT NULL DEFAULT ''`); err != nil {
			return err
		}
	}

	const indexDDL = `
CREATE INDEX IF NOT EXISTS idx_schedule_radio_id_date ON schedule_items (radio_programme_id, air_date);
CREATE INDEX IF NOT EXISTS idx_schedule_norm_title_date ON schedule_items (norm_title, air_date);
`
	if _, err := s.db.Exec(indexDDL); err != nil {
		return err
	}

	return s.backfillNormTitles()
}

func (s *Store) scheduleColumns() (map[string]bool, error) {
	rows, err := s.db.Query(`PRAGMA table_info(schedule_items)`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	cols := make(map[string]bool)
	for rows.Next() {
		var (
			cid        int
			name       string
			colType    string
			notNull    int
			defaultVal sql.NullString
			pk         int
		)
		if err := rows.Scan(&cid, &name, &colType, &notNull, &defaultVal, &pk); err != nil {
			return nil, err
		}
		cols[name] = true
	}
	return cols, rows.Err()
}

func (s *Store) backfillNormTitles() error {
	rows, err := s.db.Query(`SELECT episode_id, title FROM schedule_items WHERE norm_title = '' AND title != ''`)
	if err != nil {
		return err
	}
	type pendingRow struct {
		episodeID string
		normTitle string
	}
	var updates []pendingRow
	for rows.Next() {
		var epID, title string
		if err := rows.Scan(&epID, &title); err != nil {
			rows.Close()
			return err
		}
		if norm := arabic.Normalize(title); norm != "" {
			updates = append(updates, pendingRow{episodeID: epID, normTitle: norm})
		}
	}
	if err := rows.Err(); err != nil {
		rows.Close()
		return err
	}
	rows.Close()

	if len(updates) == 0 {
		return nil
	}

	tx, err := s.db.Begin()
	if err != nil {
		return err
	}
	defer func() { _ = tx.Rollback() }()

	stmt, err := tx.Prepare(`UPDATE schedule_items SET norm_title = ? WHERE episode_id = ?`)
	if err != nil {
		return err
	}
	defer stmt.Close()

	for _, u := range updates {
		if _, err := stmt.Exec(u.normTitle, u.episodeID); err != nil {
			return err
		}
	}
	return tx.Commit()
}

// ReplaceDaySchedule atomically replaces schedule rows for a given Cairo air date
// without disturbing other dates.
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
			episode_id, air_date, schedule_id, radio_programme_id, title, norm_title,
			hour, minute, start_minutes, duration_min, start_epoch_ms, end_epoch_ms, updated_at
		) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
	`)
	if err != nil {
		return err
	}
	defer stmt.Close()

	for _, it := range items {
		norm := it.NormTitle
		if norm == "" {
			norm = arabic.Normalize(it.Title)
		}
		if _, err := stmt.ExecContext(ctx,
			it.EpisodeID, it.AirDate, it.ScheduleID, it.RadioProgrammeID, it.Title, norm,
			it.Hour, it.Minute, it.StartMinutes, it.DurationMin, it.StartEpochMs, it.EndEpochMs, it.UpdatedAt,
		); err != nil {
			return err
		}
	}
	return tx.Commit()
}

func (s *Store) ScheduleByDate(ctx context.Context, airDate string) ([]ScheduleItem, error) {
	rows, err := s.db.QueryContext(ctx, `
		SELECT episode_id, air_date, schedule_id, radio_programme_id, title, norm_title,
		       hour, minute, start_minutes, duration_min, start_epoch_ms, end_epoch_ms, updated_at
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

// AllScheduleItems returns schedule rows for the latest limitDays distinct air_date values,
// ordered newest date first and chronologically within each day.
func (s *Store) AllScheduleItems(ctx context.Context, limitDays int) ([]ScheduleItem, error) {
	if limitDays <= 0 {
		limitDays = 60
	}
	rows, err := s.db.QueryContext(ctx, `
		SELECT episode_id, air_date, schedule_id, radio_programme_id, title, norm_title,
		       hour, minute, start_minutes, duration_min, start_epoch_ms, end_epoch_ms, updated_at
		FROM schedule_items
		WHERE air_date IN (
			SELECT DISTINCT air_date FROM schedule_items ORDER BY air_date DESC LIMIT ?
		)
		ORDER BY air_date DESC, start_minutes ASC
	`, limitDays)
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
		SELECT episode_id, air_date, schedule_id, radio_programme_id, title, norm_title,
		       hour, minute, start_minutes, duration_min, start_epoch_ms, end_epoch_ms, updated_at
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
	return s.CandidateEpisodes(ctx, "", scheduleID, title, sinceMs)
}

// CandidateEpisodes returns schedule items matching radioProgrammeID, scheduleID, or normalized Arabic title
// since sinceMs, giving priority to radioProgrammeID when present while still capturing days missing an upstream UUID.
func (s *Store) CandidateEpisodes(ctx context.Context, radioProgrammeID, scheduleID, title string, sinceMs int64) ([]ScheduleItem, error) {
	radioProgrammeID = strings.TrimSpace(radioProgrammeID)
	scheduleID = strings.TrimSpace(scheduleID)
	title = strings.TrimSpace(title)
	normTitle := arabic.Normalize(title)

	var (
		clauses []string
		args    []any
	)
	if radioProgrammeID != "" {
		clauses = append(clauses, `radio_programme_id = ?`)
		args = append(args, radioProgrammeID)
	}
	if scheduleID != "" {
		clauses = append(clauses, `schedule_id = ?`)
		args = append(args, scheduleID)
	}
	if normTitle != "" {
		clauses = append(clauses, `norm_title = ?`)
		args = append(args, normTitle)
	} else if title != "" {
		clauses = append(clauses, `title = ?`)
		args = append(args, title)
	}

	var query string
	if len(clauses) == 0 {
		query = `
			SELECT episode_id, air_date, schedule_id, radio_programme_id, title, norm_title,
			       hour, minute, start_minutes, duration_min, start_epoch_ms, end_epoch_ms, updated_at
			FROM schedule_items
			WHERE end_epoch_ms >= ?
			ORDER BY start_epoch_ms DESC
		`
		args = []any{sinceMs}
	} else {
		query = fmt.Sprintf(`
			SELECT episode_id, air_date, schedule_id, radio_programme_id, title, norm_title,
			       hour, minute, start_minutes, duration_min, start_epoch_ms, end_epoch_ms, updated_at
			FROM schedule_items
			WHERE (%s) AND end_epoch_ms >= ?
			ORDER BY start_epoch_ms DESC
		`, strings.Join(clauses, " OR "))
		args = append(args, sinceMs)
	}

	rows, err := s.db.QueryContext(ctx, query, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items, err := scanScheduleItems(rows)
	if err != nil {
		return nil, err
	}

	if radioProgrammeID != "" {
		hasExactRadioID := false
		for _, it := range items {
			if it.RadioProgrammeID == radioProgrammeID {
				hasExactRadioID = true
				break
			}
		}
		if hasExactRadioID {
			filtered := make([]ScheduleItem, 0, len(items))
			for _, it := range items {
				if it.RadioProgrammeID == radioProgrammeID || (it.RadioProgrammeID == "" && normTitle != "" && it.NormTitle == normTitle) {
					filtered = append(filtered, it)
				}
			}
			return filtered, nil
		}
	}

	return items, nil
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

// GapsInRange returns all logged stream_gaps overlapping [fromMs, toMs), ordered by start_epoch_ms ASC.
func (s *Store) GapsInRange(ctx context.Context, fromMs, toMs int64) ([]Gap, error) {
	if toMs <= fromMs {
		return nil, nil
	}
	rows, err := s.db.QueryContext(ctx, `
		SELECT start_epoch_ms, end_epoch_ms, reason
		FROM stream_gaps
		WHERE end_epoch_ms > ? AND start_epoch_ms < ?
		ORDER BY start_epoch_ms ASC
	`, fromMs, toMs)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	var gaps []Gap
	for rows.Next() {
		var g Gap
		if err := rows.Scan(&g.StartEpochMs, &g.EndEpochMs, &g.Reason); err != nil {
			return nil, err
		}
		gaps = append(gaps, g)
	}
	return gaps, rows.Err()
}

// OverlapGapSecondsFromSlice merges overlapping gaps clipped to [fromMs, toMs) in memory.
func OverlapGapSecondsFromSlice(gaps []Gap, fromMs, toMs int64) int {
	if toMs <= fromMs || len(gaps) == 0 {
		return 0
	}
	type interval struct {
		s, e int64
	}
	var clipped []interval
	for _, g := range gaps {
		if g.EndEpochMs <= fromMs || g.StartEpochMs >= toMs {
			continue
		}
		gs := g.StartEpochMs
		ge := g.EndEpochMs
		if gs < fromMs {
			gs = fromMs
		}
		if ge > toMs {
			ge = toMs
		}
		if ge > gs {
			clipped = append(clipped, interval{s: gs, e: ge})
		}
	}
	if len(clipped) == 0 {
		return 0
	}
	slices.SortFunc(clipped, func(a, b interval) int {
		if a.s != b.s {
			return cmp.Compare(a.s, b.s)
		}
		return cmp.Compare(a.e, b.e)
	})
	var totalMs int64
	curStart, curEnd := clipped[0].s, clipped[0].e
	for _, c := range clipped[1:] {
		if c.s <= curEnd {
			if c.e > curEnd {
				curEnd = c.e
			}
		} else {
			totalMs += curEnd - curStart
			curStart, curEnd = c.s, c.e
		}
	}
	totalMs += curEnd - curStart
	return int(totalMs / 1000)
}

// OverlapGapSeconds returns total outage seconds logged in stream_gaps overlapping [fromMs, toMs].
func (s *Store) OverlapGapSeconds(ctx context.Context, fromMs, toMs int64) (int, error) {
	gaps, err := s.GapsInRange(ctx, fromMs, toMs)
	if err != nil {
		return 0, err
	}
	return OverlapGapSecondsFromSlice(gaps, fromMs, toMs), nil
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
			&it.EpisodeID, &it.AirDate, &it.ScheduleID, &it.RadioProgrammeID,
			&it.Title, &it.NormTitle, &it.Hour, &it.Minute, &it.StartMinutes,
			&it.DurationMin, &it.StartEpochMs, &it.EndEpochMs, &it.UpdatedAt,
		); err != nil {
			return nil, err
		}
		out = append(out, it)
	}
	return out, rows.Err()
}
