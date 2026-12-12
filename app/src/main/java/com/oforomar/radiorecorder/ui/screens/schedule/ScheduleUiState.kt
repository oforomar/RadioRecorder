package com.oforomar.radiorecorder.ui.screens.schedule

import androidx.compose.runtime.Immutable
import com.oforomar.radiorecorder.model.ALL_DAYS
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.util.Ar
import java.time.LocalDate

const val ALL_PROGRAMS_KEY = "all"

enum class BroadcastPeriod(val title: String) {
    FAJR_MORNING("الفجر والصباح"),
    NOON_ASR("الظهر والعصر"),
    MAGHRIB_ISHA("المغرب والعشاء"),
    NIGHT("الليل والسحر"),
}

internal fun periodForHour(hour: Int): BroadcastPeriod = when (hour) {
    in 4..11 -> BroadcastPeriod.FAJR_MORNING
    in 12..16 -> BroadcastPeriod.NOON_ASR
    in 17..21 -> BroadcastPeriod.MAGHRIB_ISHA
    else -> BroadcastPeriod.NIGHT
}

internal fun groupItemsByPeriod(
    items: List<ScheduleItem>,
): List<Pair<BroadcastPeriod, List<ScheduleItem>>> {
    val buckets = linkedMapOf<BroadcastPeriod, MutableList<ScheduleItem>>()
    BroadcastPeriod.entries.forEach { buckets[it] = mutableListOf() }
    items.forEach { item ->
        buckets.getValue(periodForHour(item.hour)).add(item)
    }
    return buckets.entries.filter { it.value.isNotEmpty() }.map { it.key to it.value }
}

internal fun isItemOnAirNow(
    item: ScheduleItem,
    nowMinutesCairo: Int,
    isToday: Boolean,
): Boolean {
    if (!isToday || item.durationMin <= 0) return false
    val start = item.startMinutes
    val end = start + item.durationMin
    return if (end <= 24 * 60) {
        nowMinutesCairo in start until end
    } else {
        nowMinutesCairo >= start || nowMinutesCairo < (end - 24 * 60)
    }
}

internal fun formatArchiveDateChip(isoDate: String, todayCairo: LocalDate): String {
    if (isoDate == ALL_PROGRAMS_KEY) return "كل البرامج"
    val parsed = runCatching { LocalDate.parse(isoDate) }.getOrNull() ?: return Ar.digits(isoDate)
    return when (parsed) {
        todayCairo -> "اليوم"
        todayCairo.minusDays(1) -> "أمس"
        else -> Ar.shortDate(parsed)
    }
}

internal fun formatItemTimeAndDuration(item: ScheduleItem, isCatalogMode: Boolean): String {
    val timeText = if (isCatalogMode && item.distinctTimes.size > 1) {
        if (item.distinctTimes.size <= 3) {
            item.distinctTimes.joinToString(" / ") { (h, m) -> Ar.time(h, m) }
        } else {
            "${Ar.time(item.hour, item.minute)} (مواعيد متعددة)"
        }
    } else {
        Ar.time(item.hour, item.minute)
    }
    return "$timeText · ${Ar.duration(item.durationMin)}"
}

internal fun formatItemDaysLine(
    item: ScheduleItem,
    isCatalogMode: Boolean,
    hasToday: Boolean,
): String? {
    if (item.observedDays == 0) return null
    return if (isCatalogMode) {
        buildString {
            append(Ar.days(item.observedDays))
            if (!item.airsToday && hasToday) append(" · لا يُذاع اليوم")
        }
    } else if ((item.observedDays and ALL_DAYS) != ALL_DAYS) {
        Ar.days(item.observedDays)
    } else {
        null
    }
}

/** Normalizes Arabic text for forgiving search via [Ar.normalizeSearch]. */
internal fun normalizeArabicSearch(input: String): String = Ar.normalizeSearch(input)

@Immutable
data class ArchiveDateOption(
    val isoDate: String,
    val label: String,
    val selected: Boolean,
)

@Immutable
data class ScheduleRowItem(
    val key: String,
    val item: ScheduleItem,
    val added: Boolean,
    val onAirNow: Boolean,
    val subtitle: String = "${Ar.time(item.hour, item.minute)} · ${Ar.duration(item.durationMin)}",
    val daysLine: String? = null,
)

@Immutable
data class SchedulePeriodGroup(
    val period: BroadcastPeriod,
    val items: List<ScheduleRowItem>,
)

@Immutable
data class ScheduleSheetState(
    val item: ScheduleItem,
    val existing: Program?,
    val folderUri: String,
    val folderLabel: String,
    val folderOk: Boolean,
    val showFolderOptions: Boolean,
    val downloadingNow: Boolean,
    val downloadProgress: Float? = null,
    val isCatalogMode: Boolean = false,
    val canLockToObservedDays: Boolean = item.observedDays != 0 && (item.observedDays and ALL_DAYS) != ALL_DAYS,
    val lockToObservedDays: Boolean = false,
)

@Immutable
data class ScheduleWatchSheetState(
    val name: String,
    val folderUri: String,
    val folderLabel: String,
    val folderOk: Boolean,
    val showFolderOptions: Boolean,
)

@Immutable
data class ScheduleUiState(
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val hasFeed: Boolean = false,
    val isCatalogMode: Boolean = false,
    val dateLabel: String = "",
    val query: String = "",
    val dateOptions: List<ArchiveDateOption> = emptyList(),
    val flatItems: List<ScheduleRowItem> = emptyList(),
    val periodGroups: List<SchedulePeriodGroup> = emptyList(),
    val totalFilteredCount: Int = 0,
    val canWatchByName: Boolean = false,
    val canSearchAllPrograms: Boolean = false,
    val showCairoTzHint: Boolean = false,
    val errorMessage: String? = null,
    val sheet: ScheduleSheetState? = null,
    val watchSheet: ScheduleWatchSheetState? = null,
) {
    val isSearching: Boolean get() = query.trim().isNotEmpty()
    val isEmpty: Boolean get() = !isLoading && hasFeed && totalFilteredCount == 0
    val isFullError: Boolean get() = !isLoading && !hasFeed && !errorMessage.isNullOrBlank()
}
