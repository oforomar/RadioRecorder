package com.oforomar.radiorecorder.ui.screens.schedule

import androidx.compose.runtime.Immutable
import com.oforomar.radiorecorder.model.Program
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.util.Ar
import java.time.LocalDate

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
    val parsed = runCatching { LocalDate.parse(isoDate) }.getOrNull() ?: return Ar.digits(isoDate)
    return when (parsed) {
        todayCairo -> "اليوم"
        todayCairo.minusDays(1) -> "أمس"
        else -> Ar.shortDate(parsed)
    }
}

/** Normalizes Arabic text for forgiving search (strips diacritics/tatweel, unifies hamza/alef/taa-marbuta/yaa). */
internal fun normalizeArabicSearch(input: String): String {
    val sb = StringBuilder(input.length)
    for (ch in input.trim().lowercase()) {
        when (ch) {
            '\u0640', in '\u064B'..'\u065F', '\u0670' -> continue // tatweel & harakat
            'أ', 'إ', 'آ', 'ٱ' -> sb.append('ا')
            'ة' -> sb.append('ه')
            'ى', 'ئ' -> sb.append('ي')
            'ؤ' -> sb.append('و')
            else -> sb.append(ch)
        }
    }
    return sb.toString()
}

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
)

@Immutable
data class ScheduleUiState(
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val hasFeed: Boolean = false,
    val dateLabel: String = "",
    val query: String = "",
    val dateOptions: List<ArchiveDateOption> = emptyList(),
    val flatItems: List<ScheduleRowItem> = emptyList(),
    val periodGroups: List<SchedulePeriodGroup> = emptyList(),
    val totalFilteredCount: Int = 0,
    val errorMessage: String? = null,
    val sheet: ScheduleSheetState? = null,
) {
    val isSearching: Boolean get() = query.trim().isNotEmpty()
    val isEmpty: Boolean get() = !isLoading && hasFeed && totalFilteredCount == 0
    val isFullError: Boolean get() = !isLoading && !hasFeed && !errorMessage.isNullOrBlank()
}
