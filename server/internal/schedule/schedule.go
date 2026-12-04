package schedule

import (
	"bytes"
	"context"
	"crypto/sha1"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net/http"
	"regexp"
	"sort"
	"strconv"
	"strings"
	"time"
	_ "time/tzdata"

	"github.com/oforomar/radiorecorder/server/internal/store"
)

const (
	DefaultAPIURL    = "https://api.misrquran.gov.eg/api/RadioProgrammeSchedule/GetByDay"
	MaxSlotDriftMin  = 90
	CairoTimezone    = "Africa/Cairo"
)

var (
	apiTimeRe    = regexp.MustCompile(`(?i)^(\d{1,2}):(\d{2})\s*(AM|PM)$`)
	whitespaceRe = regexp.MustCompile(`\s+`)
	ignoredTitle = map[string]bool{
		"فقرات اليوم":    true,
		"جدول الترددات":  true,
		"يعرض الآن":      true,
		"كل الحلقات":     true,
	}
)

func CairoLocation() *time.Location {
	loc, err := time.LoadLocation(CairoTimezone)
	if err != nil {
		return time.FixedZone("EET", 2*3600)
	}
	return loc
}

// MakeProgramID mirrors ScheduleSync.makeProgramId in Android: "prog_" + first 5 bytes of SHA-1 hex.
func MakeProgramID(normalizedTitle string) string {
	sum := sha1.Sum([]byte(normalizedTitle))
	return "prog_" + hex.EncodeToString(sum[:5])
}

// CircularMinuteDiff returns shortest distance in minutes on a 24-hour clock.
func CircularMinuteDiff(a, b int) int {
	d := a - b
	if d < 0 {
		d = -d
	}
	if 1440-d < d {
		return 1440 - d
	}
	return d
}

// ParseAPITimeMinutes parses "hh:mm AM|PM" into minutes since midnight [0..1439].
func ParseAPITimeMinutes(v string) (int, bool) {
	m := apiTimeRe.FindStringSubmatch(strings.TrimSpace(v))
	if m == nil {
		return 0, false
	}
	h, err1 := strconv.Atoi(m[1])
	min, err2 := strconv.Atoi(m[2])
	if err1 != nil || err2 != nil || h < 1 || h > 12 || min < 0 || min > 59 {
		return 0, false
	}
	isPM := strings.EqualFold(m[3], "PM")
	var h24 int
	if isPM {
		if h == 12 {
			h24 = 12
		} else {
			h24 = h + 12
		}
	} else {
		if h == 12 {
			h24 = 0
		} else {
			h24 = h
		}
	}
	return h24*60 + min, true
}

type apiResponse struct {
	IsSuccess bool           `json:"isSuccess"`
	Data      []apiEntry     `json:"data"`
}

type apiEntry struct {
	Day      string `json:"day"`
	Title    string `json:"title"`
	FromTime string `json:"fromTime"`
	ToTime   string `json:"toTime"`
}

// ParseAPIFeed normalizes the raw JSON from misrquran.gov.eg into ScheduleItems
// with exact UTC start/end timestamps computed in Africa/Cairo timezone.
func ParseAPIFeed(raw []byte, loc *time.Location, fallbackDate time.Time, now time.Time) (string, []store.ScheduleItem, error) {
	var resp apiResponse
	if err := json.Unmarshal(raw, &resp); err != nil {
		return "", nil, fmt.Errorf("decode api json: %w", err)
	}
	if !resp.IsSuccess {
		return "", nil, fmt.Errorf("api reported isSuccess=false")
	}
	if resp.Data == nil {
		return "", nil, fmt.Errorf("missing schedule data array")
	}

	var apiDateStr string
	for _, e := range resp.Data {
		d := strings.TrimSpace(e.Day)
		if len(d) >= 10 && d[4] == '-' && d[7] == '-' {
			apiDateStr = d[:10]
			break
		}
	}
	if apiDateStr == "" {
		apiDateStr = fallbackDate.In(loc).Format("2006-01-02")
	}
	baseDate, err := time.ParseInLocation("2006-01-02", apiDateStr, loc)
	if err != nil {
		return "", nil, fmt.Errorf("parse date %q: %w", apiDateStr, err)
	}

	updatedAt := now.UTC().Format(time.RFC3339)
	seen := make(map[string]bool)
	seenLateEvening := false
	items := make([]store.ScheduleItem, 0, len(resp.Data))

	for _, e := range resp.Data {
		title := whitespaceRe.ReplaceAllString(strings.TrimSpace(e.Title), " ")
		if title == "" || ignoredTitle[title] {
			continue
		}
		startMin, ok1 := ParseAPITimeMinutes(e.FromTime)
		endMin, ok2 := ParseAPITimeMinutes(e.ToTime)
		if !ok1 || !ok2 {
			continue
		}
		dur := (endMin - startMin + 1440) % 1440
		if dur <= 0 {
			dur = 1
		}

		hour := startMin / 60
		minute := startMin % 60
		if hour >= 18 {
			seenLateEvening = true
		}

		schedID := MakeProgramID(title)
		dedupKey := fmt.Sprintf("%s_%d", schedID, startMin)
		if seen[dedupKey] {
			continue
		}
		seen[dedupKey] = true

		// Cairo broadcast day runs 01:00..23:59 then rolls over to 00:00..00:59 of the next calendar day.
		itemDate := baseDate
		if seenLateEvening && hour < 2 {
			itemDate = baseDate.AddDate(0, 0, 1)
		}
		startWall := time.Date(itemDate.Year(), itemDate.Month(), itemDate.Day(), hour, minute, 0, 0, loc)
		endWall := startWall.Add(time.Duration(dur) * time.Minute)

		episodeID := fmt.Sprintf("%s_%s_%02d%02d", apiDateStr, schedID, hour, minute)
		items = append(items, store.ScheduleItem{
			EpisodeID:    episodeID,
			AirDate:      apiDateStr,
			ScheduleID:   schedID,
			Title:        title,
			Hour:         hour,
			Minute:       minute,
			StartMinutes: startMin,
			DurationMin:  dur,
			StartEpochMs: startWall.UnixMilli(),
			EndEpochMs:   endWall.UnixMilli(),
			UpdatedAt:    updatedAt,
		})
	}

	if len(items) == 0 {
		return "", nil, fmt.Errorf("empty schedule after parsing")
	}

	sort.Slice(items, func(i, j int) bool {
		return items[i].StartMinutes < items[j].StartMinutes
	})
	return apiDateStr, items, nil
}

// Syncer periodically pulls the Cairo radio schedule and saves it to SQLite.
type Syncer struct {
	Client *http.Client
	URL    string
	Store  *store.Store
	Loc    *time.Location
}

func NewSyncer(st *store.Store, apiURL string) *Syncer {
	if apiURL == "" {
		apiURL = DefaultAPIURL
	}
	return &Syncer{
		Client: &http.Client{Timeout: 20 * time.Second},
		URL:    apiURL,
		Store:  st,
		Loc:    CairoLocation(),
	}
}

func (s *Syncer) SyncOnce(ctx context.Context) (string, int, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, s.URL, bytes.NewReader([]byte("{}")))
	if err != nil {
		return "", 0, err
	}
	req.Header.Set("Content-Type", "application/json; charset=utf-8")
	req.Header.Set("Accept", "application/json")
	req.Header.Set("Origin", "https://misrquran.gov.eg")
	req.Header.Set("Referer", "https://misrquran.gov.eg/")
	req.Header.Set("User-Agent", "Mozilla/5.0 (compatible; RadioRecorder/2.0)")

	resp, err := s.Client.Do(req)
	if err != nil {
		return "", 0, err
	}
	defer resp.Body.Close()
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return "", 0, fmt.Errorf("schedule api HTTP %d", resp.StatusCode)
	}
	body, err := io.ReadAll(io.LimitReader(resp.Body, 4<<20))
	if err != nil {
		return "", 0, err
	}
	now := time.Now()
	airDate, items, err := ParseAPIFeed(body, s.Loc, now, now)
	if err != nil {
		return "", 0, err
	}
	if err := s.Store.ReplaceDaySchedule(ctx, airDate, items); err != nil {
		return "", 0, err
	}
	return airDate, len(items), nil
}

// RunLoop syncs immediately, then every 3 hours and around 01:30 Cairo time.
func (s *Syncer) RunLoop(ctx context.Context) {
	if d, n, err := s.SyncOnce(ctx); err != nil {
		log.Printf("schedule initial sync failed: %v", err)
	} else {
		log.Printf("schedule synced: date=%s items=%d", d, n)
	}

	ticker := time.NewTicker(3 * time.Hour)
	defer ticker.Stop()

	for {
		nextDaily := nextCairoDailySync(time.Now().In(s.Loc))
		dailyTimer := time.NewTimer(time.Until(nextDaily))
		select {
		case <-ctx.Done():
			dailyTimer.Stop()
			return
		case <-ticker.C:
			dailyTimer.Stop()
			if d, n, err := s.SyncOnce(ctx); err != nil {
				log.Printf("schedule periodic sync failed: %v", err)
			} else {
				log.Printf("schedule synced: date=%s items=%d", d, n)
			}
		case <-dailyTimer.C:
			if d, n, err := s.SyncOnce(ctx); err != nil {
				log.Printf("schedule daily 01:30 sync failed: %v", err)
			} else {
				log.Printf("schedule daily 01:30 synced: date=%s items=%d", d, n)
			}
		}
	}
}

func nextCairoDailySync(nowCairo time.Time) time.Time {
	target := time.Date(nowCairo.Year(), nowCairo.Month(), nowCairo.Day(), 1, 30, 0, 0, nowCairo.Location())
	if !target.After(nowCairo) {
		target = target.AddDate(0, 0, 1)
	}
	return target
}
