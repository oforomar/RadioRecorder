package schedule

import (
	"fmt"
	"sort"
	"time"

	"github.com/oforomar/radiorecorder/server/internal/arabic"
	"github.com/oforomar/radiorecorder/server/internal/store"
)

const (
	DefaultDistinctTimeJitterMin = 10
	AllDaysMask                  = 0b1111111
)

// WeekdayBit matches Android's DayOfWeek.bit() bitmask convention:
// Monday = bit 0 (1) ... Saturday = bit 5 (32), Sunday = bit 6 (64).
func WeekdayBit(w time.Weekday) int {
	if w == time.Sunday {
		return 1 << 6
	}
	return 1 << (int(w) - 1)
}

// CatalogSlot represents a deduplicated program time-slot across the server's schedule archive.
type CatalogSlot struct {
	Rep              store.ScheduleItem
	ScheduleID       string
	RadioProgrammeID string
	Title            string
	Hour             int
	Minute           int
	StartMinutes     int
	DurationMin      int
	ObservedDays     int
	SingleDailySlot  bool
	DistinctTimes    []string
	AirsToday        bool
	Entries          []store.ScheduleItem // Ordered AirDate DESC, StartMinutes DESC
}

// ClusterDistinctTimes collapses airing times within maxJitterMin (circular), keeping the
// first-seen representative (seeded with the slot's primary time) and returning sorted "HH:MM" strings.
func ClusterDistinctTimes(ordered [][2]int, maxJitterMin int) []string {
	var clusters [][2]int
	for _, t := range ordered {
		candMin := t[0]*60 + t[1]
		merged := false
		for _, c := range clusters {
			if CircularMinuteDiff(c[0]*60+c[1], candMin) <= maxJitterMin {
				merged = true
				break
			}
		}
		if !merged {
			clusters = append(clusters, t)
		}
	}
	sort.Slice(clusters, func(i, j int) bool {
		return clusters[i][0]*60+clusters[i][1] < clusters[j][0]*60+clusters[j][1]
	})
	out := make([]string, len(clusters))
	for i, c := range clusters {
		out[i] = fmt.Sprintf("%02d:%02d", c[0], c[1])
	}
	return out
}

type slotCluster struct {
	anchorMinutes int
	entries       []store.ScheduleItem
	dates         map[string]bool
}

// AggregateCatalogSlots deduplicates multi-day ScheduleItems into CatalogSlot records:
// - Once-per-day shows collapse into a single slot (SingleDailySlot = true).
// - Repeated-per-day titles (e.g. القرآن المجود, ابتهال) cluster within ±90m across days
//   without ever merging two airings from the same AirDate (SingleDailySlot = false).
func AggregateCatalogSlots(items []store.ScheduleItem, todayDate string) []CatalogSlot {
	if len(items) == 0 {
		return nil
	}

	// Ensure NormTitle is populated even if caller built ScheduleItem directly in tests.
	normalized := make([]store.ScheduleItem, len(items))
	var newestOverall string
	radioIDsByNorm := make(map[string]map[string]bool)

	for i, it := range items {
		if it.NormTitle == "" {
			it.NormTitle = arabic.Normalize(it.Title)
		}
		normalized[i] = it
		if it.AirDate > newestOverall {
			newestOverall = it.AirDate
		}
		if it.RadioProgrammeID != "" && it.NormTitle != "" {
			set := radioIDsByNorm[it.NormTitle]
			if set == nil {
				set = make(map[string]bool)
				radioIDsByNorm[it.NormTitle] = set
			}
			set[it.RadioProgrammeID] = true
		}
	}

	var observedCutoff string
	if t, err := time.Parse("2006-01-02", newestOverall); err == nil {
		observedCutoff = t.AddDate(0, 0, -13).Format("2006-01-02")
	}

	uniqueRadioByNorm := make(map[string]string)
	for norm, ids := range radioIDsByNorm {
		if len(ids) == 1 {
			for id := range ids {
				uniqueRadioByNorm[norm] = id
			}
		}
	}

	grouped := make(map[string][]store.ScheduleItem)
	var groupKeys []string
	for _, it := range normalized {
		var key string
		switch {
		case it.RadioProgrammeID != "":
			key = "rp:" + it.RadioProgrammeID
		case it.NormTitle != "" && uniqueRadioByNorm[it.NormTitle] != "":
			key = "rp:" + uniqueRadioByNorm[it.NormTitle]
		case it.NormTitle != "":
			key = "t:" + it.NormTitle
		default:
			key = "id:" + it.ScheduleID
		}
		if _, exists := grouped[key]; !exists {
			groupKeys = append(groupKeys, key)
		}
		grouped[key] = append(grouped[key], it)
	}

	slots := make([]CatalogSlot, 0, len(groupKeys))
	for _, key := range groupKeys {
		groupEntries := grouped[key]
		perDay := make(map[string]int)
		maxPerDay := 0
		for _, e := range groupEntries {
			perDay[e.AirDate]++
			if perDay[e.AirDate] > maxPerDay {
				maxPerDay = perDay[e.AirDate]
			}
		}

		if maxPerDay <= 1 {
			slots = append(slots, buildCatalogSlot(groupEntries, todayDate, observedCutoff, true))
			continue
		}

		byDay := make(map[string][]store.ScheduleItem)
		var days []string
		for _, e := range groupEntries {
			if _, exists := byDay[e.AirDate]; !exists {
				days = append(days, e.AirDate)
			}
			byDay[e.AirDate] = append(byDay[e.AirDate], e)
		}
		sort.Sort(sort.Reverse(sort.StringSlice(days)))

		var clusters []*slotCluster
		type pair struct {
			itemIdx    int
			clusterIdx int
			diff       int
		}

		for _, day := range days {
			dayItems := byDay[day]
			sort.Slice(dayItems, func(i, j int) bool {
				return dayItems[i].StartMinutes < dayItems[j].StartMinutes
			})

			var pairs []pair
			for i, it := range dayItems {
				for c, cl := range clusters {
					if cl.dates[day] {
						continue
					}
					diff := CircularMinuteDiff(cl.anchorMinutes, it.StartMinutes)
					if diff <= MaxSlotDriftMin {
						pairs = append(pairs, pair{itemIdx: i, clusterIdx: c, diff: diff})
					}
				}
			}
			sort.Slice(pairs, func(i, j int) bool {
				if pairs[i].diff != pairs[j].diff {
					return pairs[i].diff < pairs[j].diff
				}
				if pairs[i].itemIdx != pairs[j].itemIdx {
					return pairs[i].itemIdx < pairs[j].itemIdx
				}
				return pairs[i].clusterIdx < pairs[j].clusterIdx
			})

			usedItems := make(map[int]bool)
			usedClusters := make(map[int]bool)
			for _, p := range pairs {
				if usedItems[p.itemIdx] || usedClusters[p.clusterIdx] {
					continue
				}
				usedItems[p.itemIdx] = true
				usedClusters[p.clusterIdx] = true
				clusters[p.clusterIdx].entries = append(clusters[p.clusterIdx].entries, dayItems[p.itemIdx])
				clusters[p.clusterIdx].dates[day] = true
			}
			for i, it := range dayItems {
				if usedItems[i] {
					continue
				}
				clusters = append(clusters, &slotCluster{
					anchorMinutes: it.StartMinutes,
					entries:       []store.ScheduleItem{it},
					dates:         map[string]bool{day: true},
				})
			}
		}

		for _, cl := range clusters {
			slots = append(slots, buildCatalogSlot(cl.entries, todayDate, observedCutoff, false))
		}
	}

	sort.Slice(slots, func(i, j int) bool {
		if slots[i].StartMinutes != slots[j].StartMinutes {
			return slots[i].StartMinutes < slots[j].StartMinutes
		}
		return slots[i].Title < slots[j].Title
	})
	return slots
}

func buildCatalogSlot(
	entries []store.ScheduleItem,
	todayDate string,
	observedCutoff string,
	singleDailySlot bool,
) CatalogSlot {
	sorted := make([]store.ScheduleItem, len(entries))
	copy(sorted, entries)
	sort.Slice(sorted, func(i, j int) bool {
		if sorted[i].AirDate != sorted[j].AirDate {
			return sorted[i].AirDate > sorted[j].AirDate
		}
		return sorted[i].StartMinutes > sorted[j].StartMinutes
	})

	rep := sorted[0]
	airsToday := false
	for _, e := range sorted {
		if e.AirDate == todayDate {
			rep = e
			airsToday = true
			break
		}
	}

	observedWindow := 0
	observedAll := 0
	for _, e := range sorted {
		d, err := time.Parse("2006-01-02", e.AirDate)
		if err != nil {
			continue
		}
		bit := WeekdayBit(d.Weekday())
		observedAll |= bit
		if observedCutoff == "" || e.AirDate >= observedCutoff {
			observedWindow |= bit
		}
	}
	observedDays := observedWindow
	if observedDays == 0 {
		observedDays = observedAll
	}

	radioID := rep.RadioProgrammeID
	if radioID == "" {
		for _, e := range sorted {
			if e.RadioProgrammeID != "" {
				radioID = e.RadioProgrammeID
				break
			}
		}
	}

	orderedTimes := make([][2]int, 0, len(sorted)+1)
	orderedTimes = append(orderedTimes, [2]int{rep.Hour, rep.Minute})
	for _, e := range sorted {
		orderedTimes = append(orderedTimes, [2]int{e.Hour, e.Minute})
	}
	distinctTimes := ClusterDistinctTimes(orderedTimes, DefaultDistinctTimeJitterMin)

	return CatalogSlot{
		Rep:              rep,
		ScheduleID:       rep.ScheduleID,
		RadioProgrammeID: radioID,
		Title:            rep.Title,
		Hour:             rep.Hour,
		Minute:           rep.Minute,
		StartMinutes:     rep.StartMinutes,
		DurationMin:      rep.DurationMin,
		ObservedDays:     observedDays,
		SingleDailySlot:  singleDailySlot,
		DistinctTimes:    distinctTimes,
		AirsToday:        airsToday,
		Entries:          sorted,
	}
}
