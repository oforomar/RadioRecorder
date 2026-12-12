package api

import (
	"context"
	"crypto/subtle"
	"encoding/json"
	"fmt"
	"net/http"
	"os"
	"slices"
	"strconv"
	"strings"
	"time"

	"github.com/oforomar/radiorecorder/server/internal/audio"
	"github.com/oforomar/radiorecorder/server/internal/recorder"
	"github.com/oforomar/radiorecorder/server/internal/schedule"
	"github.com/oforomar/radiorecorder/server/internal/slicer"
	"github.com/oforomar/radiorecorder/server/internal/store"
)

const (
	maxClipDurationMs = 12 * 60 * 60 * 1000
	finishGraceMs     = 60 * 1000 // wait 1 min past end+trail before marking finished
)

type Server struct {
	Store     *store.Store
	Recorder  *recorder.Recorder
	SegDir    string
	APIToken  string
	Now       func() time.Time
	CairoLoc  *time.Location
}

func New(st *store.Store, rec *recorder.Recorder, segDir, apiToken string) *Server {
	return &Server{
		Store:    st,
		Recorder: rec,
		SegDir:   segDir,
		APIToken: strings.TrimSpace(apiToken),
		Now:      time.Now,
		CairoLoc: schedule.CairoLocation(),
	}
}

func (s *Server) Handler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /healthz", s.handleHealthz)
	mux.Handle("GET /api/status", s.requireAuth(http.HandlerFunc(s.handleStatus)))
	mux.Handle("GET /api/schedule", s.requireAuth(http.HandlerFunc(s.handleSchedule)))
	mux.Handle("GET /api/episodes", s.requireAuth(http.HandlerFunc(s.handleEpisodes)))
	mux.Handle("GET /api/episodes/{file}", s.requireAuth(http.HandlerFunc(s.handleEpisodeDownload)))
	mux.Handle("GET /api/clip/status", s.requireAuth(http.HandlerFunc(s.handleClipStatus)))
	mux.Handle("GET /api/clip", s.requireAuth(http.HandlerFunc(s.handleClipDownload)))
	return mux
}

func (s *Server) requireAuth(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if s.APIToken == "" {
			next.ServeHTTP(w, r)
			return
		}
		auth := r.Header.Get("Authorization")
		const prefix = "Bearer "
		if !strings.HasPrefix(auth, prefix) {
			writeError(w, http.StatusUnauthorized, "unauthorized")
			return
		}
		got := strings.TrimSpace(auth[len(prefix):])
		if subtle.ConstantTimeCompare([]byte(got), []byte(s.APIToken)) != 1 {
			writeError(w, http.StatusUnauthorized, "unauthorized")
			return
		}
		next.ServeHTTP(w, r)
	})
}

func (s *Server) handleHealthz(w http.ResponseWriter, r *http.Request) {
	connected := false
	if s.Recorder != nil {
		connected = s.Recorder.Status().Connected
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"ok":        true,
		"connected": connected,
	})
}

func (s *Server) handleStatus(w http.ResponseWriter, r *http.Request) {
	var recStatus recorder.Status
	if s.Recorder != nil {
		recStatus = s.Recorder.Status()
	}
	dates, _ := s.Store.AvailableDates(r.Context(), 60)
	if dates == nil {
		dates = []string{}
	}
	archiveDays := countArchiveDays(s.SegDir)
	freeBytes := freeDiskBytes(s.SegDir)

	writeJSON(w, http.StatusOK, map[string]any{
		"connected":      recStatus.Connected,
		"startedAt":      recStatus.StartedAt,
		"lastByteAt":     recStatus.LastByteAt,
		"totalBytes":     recStatus.TotalBytes,
		"reconnects":     recStatus.Reconnects,
		"lastError":      recStatus.LastError,
		"retentionDays":  recStatus.RetentionDay,
		"availableDates": dates,
		"archiveDays":    archiveDays,
		"freeDiskBytes":  freeBytes,
		"serverTimeMs":   s.Now().UnixMilli(),
	})
}

type scheduleProgramResp struct {
	EpisodeID        string   `json:"episodeId"`
	ID               string   `json:"id"`
	RadioProgrammeID string   `json:"radioProgrammeId,omitempty"`
	Title            string   `json:"title"`
	AirDate          string   `json:"airDate"`
	Hour             int      `json:"hour"`
	Minute           int      `json:"minute"`
	DurationMin      int      `json:"durationMin"`
	StartEpochMs     int64    `json:"startEpochMs"`
	EndEpochMs       int64    `json:"endEpochMs"`
	Available        bool     `json:"available"`
	Status           string   `json:"status"`
	Bytes            int64    `json:"bytes"`
	GapSec           int      `json:"gapSec"`
	ObservedDays     int      `json:"observedDays"`
	SingleDailySlot  bool     `json:"singleDailySlot"`
	DistinctTimes    []string `json:"distinctTimes,omitempty"`
	AirsToday        bool     `json:"airsToday"`
}

func (s *Server) handleSchedule(w http.ResponseWriter, r *http.Request) {
	ctx := r.Context()
	dates, err := s.Store.AvailableDates(ctx, 60)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "db error")
		return
	}
	if dates == nil {
		dates = []string{}
	}

	now := s.Now()
	nowMs := now.UnixMilli()
	today := now.In(s.CairoLoc).Format("2006-01-02")
	hasToday := slices.Contains(dates, today)

	allItems, err := s.Store.AllScheduleItems(ctx, 60)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "db error")
		return
	}
	slots := schedule.AggregateCatalogSlots(allItems, today)

	reqDate := strings.TrimSpace(r.URL.Query().Get("date"))
	if strings.EqualFold(reqDate, "all") {
		latestUpdatedAt := ""
		for _, it := range allItems {
			if it.UpdatedAt > latestUpdatedAt {
				latestUpdatedAt = it.UpdatedAt
			}
		}

		var minFrom, maxTo int64
		for _, slot := range slots {
			for _, entry := range slot.Entries {
				if nowMs < entry.EndEpochMs+finishGraceMs {
					continue
				}
				if minFrom == 0 || entry.StartEpochMs < minFrom {
					minFrom = entry.StartEpochMs
				}
				if entry.EndEpochMs > maxTo {
					maxTo = entry.EndEpochMs
				}
			}
		}
		insp, inspErr := slicer.NewInspector(ctx, s.SegDir, s.Store, minFrom, maxTo)
		if inspErr != nil {
			writeError(w, http.StatusInternalServerError, "inspect error")
			return
		}

		out := make([]scheduleProgramResp, 0, len(slots))
		for _, slot := range slots {
			episodeItem := slot.Rep
			var latestClip slicer.ClipInfo
			for _, entry := range slot.Entries {
				if nowMs < entry.EndEpochMs+finishGraceMs {
					continue
				}
				clip := insp.Inspect(ctx, entry.StartEpochMs, entry.EndEpochMs)
				if clip.Available {
					latestClip = clip
					episodeItem = entry
					break
				}
			}
			out = append(out, scheduleProgramResp{
				EpisodeID:        episodeItem.EpisodeID,
				ID:               slot.ScheduleID,
				RadioProgrammeID: slot.RadioProgrammeID,
				Title:            slot.Title,
				AirDate:          episodeItem.AirDate,
				Hour:             slot.Hour,
				Minute:           slot.Minute,
				DurationMin:      slot.DurationMin,
				StartEpochMs:     episodeItem.StartEpochMs,
				EndEpochMs:       episodeItem.EndEpochMs,
				Available:        latestClip.Available,
				Status:           latestClip.Status,
				Bytes:            latestClip.Bytes,
				GapSec:           latestClip.GapSec,
				ObservedDays:     slot.ObservedDays,
				SingleDailySlot:  slot.SingleDailySlot,
				DistinctTimes:    slot.DistinctTimes,
				AirsToday:        slot.AirsToday,
			})
		}

		writeJSON(w, http.StatusOK, map[string]any{
			"date":           "all",
			"todayDate":      today,
			"hasToday":       hasToday,
			"updatedAt":      latestUpdatedAt,
			"availableDates": dates,
			"programs":       out,
		})
		return
	}

	slotByEpisodeID := make(map[string]schedule.CatalogSlot, len(allItems))
	for _, sl := range slots {
		for _, e := range sl.Entries {
			slotByEpisodeID[e.EpisodeID] = sl
		}
	}

	if reqDate == "" {
		reqDate = today
		items, err := s.Store.ScheduleByDate(ctx, reqDate)
		if err == nil && len(items) == 0 && len(dates) > 0 {
			reqDate = dates[0]
		}
	}

	items, err := s.Store.ScheduleByDate(ctx, reqDate)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "db error")
		return
	}

	var minFrom, maxTo int64
	for _, it := range items {
		if nowMs < it.EndEpochMs+finishGraceMs {
			continue
		}
		if minFrom == 0 || it.StartEpochMs < minFrom {
			minFrom = it.StartEpochMs
		}
		if it.EndEpochMs > maxTo {
			maxTo = it.EndEpochMs
		}
	}
	insp, inspErr := slicer.NewInspector(ctx, s.SegDir, s.Store, minFrom, maxTo)
	if inspErr != nil {
		writeError(w, http.StatusInternalServerError, "inspect error")
		return
	}

	updatedAt := ""
	out := make([]scheduleProgramResp, 0, len(items))
	for _, it := range items {
		if updatedAt == "" {
			updatedAt = it.UpdatedAt
		}
		var clip slicer.ClipInfo
		if nowMs >= it.EndEpochMs+finishGraceMs {
			clip = insp.Inspect(ctx, it.StartEpochMs, it.EndEpochMs)
		}

		radioID := it.RadioProgrammeID
		observedDays := 0
		singleDaily := false
		var distinctTimes []string
		airsToday := it.AirDate == today
		if sl, ok := slotByEpisodeID[it.EpisodeID]; ok {
			if radioID == "" {
				radioID = sl.RadioProgrammeID
			}
			observedDays = sl.ObservedDays
			singleDaily = sl.SingleDailySlot
			distinctTimes = sl.DistinctTimes
			airsToday = sl.AirsToday
		}

		out = append(out, scheduleProgramResp{
			EpisodeID:        it.EpisodeID,
			ID:               it.ScheduleID,
			RadioProgrammeID: radioID,
			Title:            it.Title,
			AirDate:          it.AirDate,
			Hour:             it.Hour,
			Minute:           it.Minute,
			DurationMin:      it.DurationMin,
			StartEpochMs:     it.StartEpochMs,
			EndEpochMs:       it.EndEpochMs,
			Available:        clip.Available,
			Status:           clip.Status,
			Bytes:            clip.Bytes,
			GapSec:           clip.GapSec,
			ObservedDays:     observedDays,
			SingleDailySlot:  singleDaily,
			DistinctTimes:    distinctTimes,
			AirsToday:        airsToday,
		})
	}

	writeJSON(w, http.StatusOK, map[string]any{
		"date":           reqDate,
		"todayDate":      today,
		"hasToday":       hasToday,
		"updatedAt":      updatedAt,
		"availableDates": dates,
		"programs":       out,
	})
}

func (s *Server) handleEpisodes(w http.ResponseWriter, r *http.Request) {
	ctx := r.Context()
	q := r.URL.Query()
	radioProgrammeID := strings.TrimSpace(q.Get("radioProgrammeId"))
	scheduleID := strings.TrimSpace(q.Get("scheduleId"))
	title := strings.TrimSpace(q.Get("title"))
	slotMin := parseIntParam(q.Get("slotMinutes"), -1, -1, 1439)
	singleDailyParam := strings.TrimSpace(q.Get("singleDailySlot"))
	singleDailySlot := singleDailyParam == "true" || singleDailyParam == "1"
	days := parseIntParam(q.Get("days"), 30, 1, 60)
	leadMin := parseIntParam(q.Get("leadMin"), 1, 0, 15)
	trailMin := parseIntParam(q.Get("trailMin"), 2, 0, 30)

	now := s.Now()
	nowMs := now.UnixMilli()
	today := now.In(s.CairoLoc).Format("2006-01-02")
	sinceMs := now.AddDate(0, 0, -days).UnixMilli()

	items, err := s.Store.CandidateEpisodes(ctx, radioProgrammeID, scheduleID, title, sinceMs)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "db error")
		return
	}

	countByDate := make(map[string]int, len(items))
	maxCountPerDate := 0
	for _, it := range items {
		countByDate[it.AirDate]++
		if countByDate[it.AirDate] > maxCountPerDate {
			maxCountPerDate = countByDate[it.AirDate]
		}
	}
	inferredSingleDaily := maxCountPerDate <= 1

	type candidateWindow struct {
		item   store.ScheduleItem
		fromMs int64
		toMs   int64
	}
	windows := make([]candidateWindow, 0, len(items))
	var minFrom, maxTo int64
	for _, it := range items {
		if slotMin >= 0 {
			withinDrift := schedule.CircularMinuteDiff(slotMin, it.StartMinutes) <= schedule.MaxSlotDriftMin
			allowSingleDailyShift := singleDailySlot && countByDate[it.AirDate] == 1
			if !withinDrift && !allowSingleDailyShift {
				continue
			}
		}
		fromMs := it.StartEpochMs - int64(leadMin)*60_000
		toMs := it.EndEpochMs + int64(trailMin)*60_000
		if nowMs < toMs+finishGraceMs {
			continue
		}
		if minFrom == 0 || fromMs < minFrom {
			minFrom = fromMs
		}
		if toMs > maxTo {
			maxTo = toMs
		}
		windows = append(windows, candidateWindow{item: it, fromMs: fromMs, toMs: toMs})
	}

	insp, inspErr := slicer.NewInspector(ctx, s.SegDir, s.Store, minFrom, maxTo)
	if inspErr != nil {
		writeError(w, http.StatusInternalServerError, "inspect error")
		return
	}

	out := make([]scheduleProgramResp, 0, len(windows))
	for _, wnd := range windows {
		clip := insp.Inspect(ctx, wnd.fromMs, wnd.toMs)
		if !clip.Available {
			continue
		}
		it := wnd.item
		out = append(out, scheduleProgramResp{
			EpisodeID:        it.EpisodeID,
			ID:               it.ScheduleID,
			RadioProgrammeID: it.RadioProgrammeID,
			Title:            it.Title,
			AirDate:          it.AirDate,
			Hour:             it.Hour,
			Minute:           it.Minute,
			DurationMin:      it.DurationMin,
			StartEpochMs:     wnd.fromMs,
			EndEpochMs:       wnd.toMs,
			Available:        true,
			Status:           clip.Status,
			Bytes:            clip.Bytes,
			GapSec:           clip.GapSec,
			SingleDailySlot:  inferredSingleDaily,
			AirsToday:        it.AirDate == today,
		})
	}

	writeJSON(w, http.StatusOK, map[string]any{
		"episodes": out,
	})
}

func (s *Server) handleEpisodeDownload(w http.ResponseWriter, r *http.Request) {
	ctx := r.Context()
	rawFile := r.PathValue("file")
	episodeID := strings.TrimSuffix(rawFile, ".mp3")
	if episodeID == "" {
		writeError(w, http.StatusBadRequest, "missing episode id")
		return
	}

	item, err := s.Store.EpisodeByID(ctx, episodeID)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "db error")
		return
	}
	if item == nil {
		writeError(w, http.StatusNotFound, "episode not found")
		return
	}

	q := r.URL.Query()
	leadMin := parseIntParam(q.Get("leadMin"), 1, 0, 15)
	trailMin := parseIntParam(q.Get("trailMin"), 2, 0, 30)

	fromMs := item.StartEpochMs - int64(leadMin)*60_000
	toMs := item.EndEpochMs + int64(trailMin)*60_000
	s.serveWindow(ctx, w, r, fromMs, toMs, item.Title, item.AirDate)
}

func (s *Server) handleClipStatus(w http.ResponseWriter, r *http.Request) {
	fromMs, toMs, ok := parseClipRange(r, s.Now().UnixMilli())
	if !ok {
		writeError(w, http.StatusBadRequest, "invalid from/to range")
		return
	}
	info, err := slicer.Inspect(r.Context(), s.SegDir, s.Store, fromMs, toMs)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "inspect error")
		return
	}
	writeJSON(w, http.StatusOK, info)
}

func (s *Server) handleClipDownload(w http.ResponseWriter, r *http.Request) {
	fromMs, toMs, ok := parseClipRange(r, s.Now().UnixMilli())
	if !ok {
		writeError(w, http.StatusBadRequest, "invalid from/to range")
		return
	}
	q := r.URL.Query()
	title := strings.TrimSpace(q.Get("title"))
	if title == "" {
		title = "تسجيل إذاعة القرآن"
	}
	airDate := strings.TrimSpace(q.Get("airDate"))
	if len(airDate) != 10 {
		airDate = time.UnixMilli(fromMs).In(s.CairoLoc).Format("2006-01-02")
	}
	s.serveWindow(r.Context(), w, r, fromMs, toMs, title, airDate)
}

func (s *Server) serveWindow(ctx context.Context, w http.ResponseWriter, r *http.Request, fromMs, toMs int64, title, airDate string) {
	info, err := slicer.Inspect(ctx, s.SegDir, s.Store, fromMs, toMs)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "slice inspect error")
		return
	}
	if !info.Available {
		writeError(w, http.StatusNotFound, "recording not available in archive")
		return
	}

	year := airDate
	if len(year) >= 4 {
		year = year[:4]
	}
	tag := audio.ID3v23Tag(fmt.Sprintf("%s %s", title, airDate), title, audio.DefaultArtist, year)
	reader := slicer.NewMultiSegmentReader(tag, info.SegmentPaths, info.SegmentSizes)
	defer reader.Close()

	w.Header().Set("Content-Type", "audio/mpeg")
	w.Header().Set("Cache-Control", "no-transform")
	w.Header().Set("X-Recording-Status", info.Status)
	w.Header().Set("X-Recording-Gap-Sec", strconv.Itoa(info.GapSec))
	modTime := time.UnixMilli(toMs).UTC()
	http.ServeContent(w, r, "recording.mp3", modTime, reader)
}

func parseClipRange(r *http.Request, nowMs int64) (int64, int64, bool) {
	q := r.URL.Query()
	fromMs, err1 := strconv.ParseInt(q.Get("from"), 10, 64)
	toMs, err2 := strconv.ParseInt(q.Get("to"), 10, 64)
	if err1 != nil || err2 != nil || fromMs <= 0 || toMs <= fromMs {
		return 0, 0, false
	}
	if toMs-fromMs > maxClipDurationMs {
		return 0, 0, false
	}
	if toMs > nowMs+60_000 {
		return 0, 0, false
	}
	return fromMs, toMs, true
}

func parseIntParam(raw string, def, minVal, maxVal int) int {
	if raw == "" {
		return def
	}
	v, err := strconv.Atoi(raw)
	if err != nil {
		return def
	}
	if v < minVal {
		return minVal
	}
	if v > maxVal {
		return maxVal
	}
	return v
}

func countArchiveDays(segDir string) int {
	entries, err := os.ReadDir(segDir)
	if err != nil {
		return 0
	}
	n := 0
	for _, e := range entries {
		if e.IsDir() && len(e.Name()) == 10 {
			n++
		}
	}
	return n
}

func writeJSON(w http.ResponseWriter, status int, payload any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(payload)
}

func writeError(w http.ResponseWriter, status int, msg string) {
	writeJSON(w, status, map[string]string{"error": msg})
}
