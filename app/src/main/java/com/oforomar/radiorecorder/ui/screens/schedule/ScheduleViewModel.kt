package com.oforomar.radiorecorder.ui.screens.schedule

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.oforomar.radiorecorder.data.EpisodeSync
import com.oforomar.radiorecorder.data.ProgramActions
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.data.ScheduleSync
import com.oforomar.radiorecorder.data.ServerClient
import com.oforomar.radiorecorder.model.ALL_DAYS
import com.oforomar.radiorecorder.model.ScheduleFeed
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.record.Folders
import com.oforomar.radiorecorder.util.Ar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

sealed interface ScheduleEvent {
    data class Toast(val message: String) : ScheduleEvent
    data object SavedAndDone : ScheduleEvent
}

/**
 * Owns the deduplicated server catalog ("كل البرامج") + 30-day archive schedule loading,
 * filtering, SAF folder checks, one-tap subscriptions, watch-by-name, and immediate downloads.
 */
class ScheduleViewModel(application: Application) : AndroidViewModel(application) {

    private val selectedDate = MutableStateFlow(ALL_PROGRAMS_KEY)
    private val activeDayFeed = MutableStateFlow<Pair<String, ScheduleFeed>?>(null)
    private val query = MutableStateFlow("")
    private val loading = MutableStateFlow(false)
    private val error = MutableStateFlow<String?>(null)

    private val pendingItemKey = MutableStateFlow<String?>(null)
    private val pendingWatchName = MutableStateFlow<String?>(null)
    private val pendingFolderUri = MutableStateFlow("")
    private val pendingFolderOk = MutableStateFlow(true)
    private val pendingShowOptions = MutableStateFlow(false)
    private val pendingLockDays = MutableStateFlow(false)
    private val downloadingNow = MutableStateFlow(false)

    private val _events = MutableSharedFlow<ScheduleEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<ScheduleEvent> = _events.asSharedFlow()

    private val sheetTargets = combine(
        pendingItemKey,
        pendingWatchName,
        pendingFolderUri,
        pendingFolderOk,
    ) { key, watchName, uri, ok ->
        SheetTarget(key, watchName, uri, ok)
    }

    private val sheetInputs = combine(
        sheetTargets,
        pendingShowOptions,
        pendingLockDays,
        downloadingNow,
        EpisodeSync.activeDownloads,
    ) { target, showOpts, lockDays, downloading, activeMap ->
        SheetInput(
            itemKey = target.itemKey,
            watchName = target.watchName,
            folderUri = target.folderUri,
            folderOk = target.folderOk,
            showOptions = showOpts,
            lockDays = lockDays,
            downloadingNow = downloading,
            activeDownloads = activeMap,
        )
    }

    private val statusInputs = combine(
        selectedDate,
        loading,
        error,
    ) { date, isLoading, err ->
        Triple(date, isLoading, err)
    }

    private val feedInputs = combine(
        ScheduleSync.catalog,
        ScheduleSync.feed,
        activeDayFeed,
        statusInputs,
    ) { catalog, cachedToday, activeDay, status ->
        FeedInput(
            catalog = catalog,
            cachedToday = cachedToday,
            activeDay = activeDay,
            selectedDate = status.first,
            loading = status.second,
            error = status.third,
        )
    }

    val uiState: StateFlow<ScheduleUiState> = combine(
        feedInputs,
        Repo.programs,
        query,
        sheetInputs,
    ) { feedIn, savedPrograms, q, sheetIn ->
        val nowCairo = ZonedDateTime.now(ZoneId.of("Africa/Cairo"))
        val todayCairo = nowCairo.toLocalDate()
        val nowMinutesCairo = nowCairo.hour * 60 + nowCairo.minute

        val isCatalogMode = feedIn.selectedDate == ALL_PROGRAMS_KEY
        val feed = if (isCatalogMode) {
            feedIn.catalog
        } else {
            feedIn.activeDay?.takeIf { it.first == feedIn.selectedDate }?.second
                ?: feedIn.cachedToday?.takeIf { it.date == feedIn.selectedDate }
        }

        val hasToday = feed?.hasToday
            ?: feedIn.catalog?.hasToday
            ?: (feedIn.cachedToday?.date == todayCairo.toString())
        val effectiveDate = feedIn.selectedDate
        val viewingToday = !isCatalogMode && effectiveDate == todayCairo.toString()

        val rawList = feed?.programs.orEmpty()
        val normalizedQuery = normalizeArabicSearch(q)
        val filtered = if (normalizedQuery.isEmpty()) {
            rawList
        } else {
            rawList.filter { normalizeArabicSearch(it.title).contains(normalizedQuery) }
        }

        val rows = filtered.map { item ->
            val onAirNow = if (isCatalogMode) {
                isItemOnAirNow(item, nowMinutesCairo, hasToday && item.airsToday)
            } else {
                isItemOnAirNow(item, nowMinutesCairo, viewingToday)
            }
            ScheduleRowItem(
                key = itemKey(item),
                item = item,
                added = ScheduleSync.findMatchingProgram(savedPrograms, item) != null,
                onAirNow = onAirNow,
                subtitle = formatItemTimeAndDuration(item, isCatalogMode),
                daysLine = formatItemDaysLine(item, isCatalogMode, hasToday),
            )
        }

        val groups = if (normalizedQuery.isNotEmpty()) {
            emptyList()
        } else {
            val rowByKey = rows.associateBy { it.key }
            groupItemsByPeriod(filtered).map { (period, periodItems) ->
                SchedulePeriodGroup(
                    period = period,
                    items = periodItems.mapNotNull { rowByKey[itemKey(it)] },
                )
            }
        }

        val availableDates = (feed?.availableDates?.takeIf { it.isNotEmpty() }
            ?: feedIn.catalog?.availableDates?.takeIf { it.isNotEmpty() }
            ?: feedIn.cachedToday?.availableDates)
            .orEmpty()
        val dateOptions = if (availableDates.isNotEmpty()) {
            buildList {
                add(
                    ArchiveDateOption(
                        isoDate = ALL_PROGRAMS_KEY,
                        label = "كل البرامج",
                        selected = isCatalogMode,
                    ),
                )
                availableDates.forEach { iso ->
                    add(
                        ArchiveDateOption(
                            isoDate = iso,
                            label = formatArchiveDateChip(iso, todayCairo),
                            selected = iso == effectiveDate,
                        ),
                    )
                }
            }
        } else {
            emptyList()
        }

        val pendingItem = sheetIn.itemKey?.let { key ->
            rawList.firstOrNull { itemKey(it) == key }
        }
        val sheet = pendingItem?.let { item ->
            val existing = ScheduleSync.findMatchingProgram(savedPrograms, item)
            ScheduleSheetState(
                item = item,
                existing = existing,
                folderUri = sheetIn.folderUri,
                folderLabel = Folders.labelFor(item.title, sheetIn.folderUri),
                folderOk = sheetIn.folderOk,
                showFolderOptions = sheetIn.showOptions,
                downloadingNow = sheetIn.downloadingNow,
                downloadProgress = sheetIn.activeDownloads[item.episodeId]?.fraction,
                isCatalogMode = isCatalogMode,
                canLockToObservedDays = item.observedDays != 0 && (item.observedDays and ALL_DAYS) != ALL_DAYS,
                lockToObservedDays = sheetIn.lockDays,
            )
        }
        val watchSheet = if (sheet == null && !sheetIn.watchName.isNullOrBlank()) {
            val name = sheetIn.watchName
            ScheduleWatchSheetState(
                name = name,
                folderUri = sheetIn.folderUri,
                folderLabel = Folders.labelFor(name, sheetIn.folderUri),
                folderOk = sheetIn.folderOk,
                showFolderOptions = sheetIn.showOptions,
            )
        } else {
            null
        }

        val canWatchByName = normalizedQuery.isNotEmpty() &&
            savedPrograms.none { Ar.normalizeSearch(it.name) == normalizedQuery } &&
            rows.none { Ar.normalizeSearch(it.item.title) == normalizedQuery }

        ScheduleUiState(
            isLoading = feedIn.loading && feed == null,
            isRefreshing = feedIn.loading && feed != null,
            hasFeed = feed != null,
            isCatalogMode = isCatalogMode,
            dateLabel = if (isCatalogMode) {
                "كل البرامج"
            } else {
                feed?.date?.takeIf { it.isNotBlank() }?.let { formatArchiveDateChip(it, todayCairo) }.orEmpty()
            },
            query = q,
            dateOptions = dateOptions,
            flatItems = rows,
            periodGroups = groups,
            totalFilteredCount = rows.size,
            canWatchByName = canWatchByName,
            canSearchAllPrograms = !isCatalogMode && normalizedQuery.isNotEmpty(),
            showCairoTzHint = ProgramActions.isDifferentTimezoneFromCairo(),
            errorMessage = feedIn.error,
            sheet = sheet,
            watchSheet = watchSheet,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ScheduleUiState(isLoading = true, isCatalogMode = true),
    )

    private var initialized = false

    fun onOpen() {
        if (initialized) return
        initialized = true
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ScheduleSync.loadCachedCatalog(getApplication())
                ScheduleSync.loadCached(getApplication())
            }
            loadSelection(selectedDate.value)
        }
    }

    fun onQueryChange(value: String) {
        query.value = value
    }

    fun onSelectDate(isoDate: String) {
        selectedDate.value = isoDate
        loadSelection(isoDate)
    }

    fun onSwitchToAllPrograms() {
        if (selectedDate.value == ALL_PROGRAMS_KEY) return
        selectedDate.value = ALL_PROGRAMS_KEY
        loadSelection(ALL_PROGRAMS_KEY)
    }

    fun onRefresh() {
        loadSelection(selectedDate.value)
    }

    fun onSelectItem(item: ScheduleItem) {
        val existing = ScheduleSync.findMatchingProgram(Repo.programs.value, item)
        pendingWatchName.value = null
        pendingItemKey.value = itemKey(item)
        val uri = existing?.folderUri.orEmpty()
        val lockDays = existing != null && existing.days != ALL_DAYS
        pendingFolderUri.value = uri
        pendingLockDays.value = lockDays
        pendingShowOptions.value = uri.isNotEmpty() || lockDays
        checkFolderAvailability(uri)
    }

    fun onOpenWatchByName() {
        val trimmed = query.value.trim()
        if (trimmed.isEmpty()) return
        pendingItemKey.value = null
        pendingWatchName.value = trimmed
        pendingFolderUri.value = ""
        pendingFolderOk.value = true
        pendingLockDays.value = false
        pendingShowOptions.value = false
    }

    fun onToggleFolderOptions() {
        pendingShowOptions.value = !pendingShowOptions.value
    }

    fun onToggleLockDays() {
        pendingLockDays.value = !pendingLockDays.value
    }

    fun onFolderPicked(tree: Uri?) {
        if (tree == null) return
        val ctx = getApplication<Application>()
        when {
            !Folders.isSupported(tree) ->
                _events.tryEmit(ScheduleEvent.Toast("اختر مجلداً على الهاتف أو بطاقة الذاكرة"))
            !Folders.takePermission(ctx, tree) ->
                _events.tryEmit(ScheduleEvent.Toast("تعذّر الحصول على إذن الكتابة في هذا المجلد"))
            else -> {
                pendingFolderUri.value = tree.toString()
                pendingFolderOk.value = true
            }
        }
    }

    fun onResetFolder() {
        pendingFolderUri.value = ""
        pendingFolderOk.value = true
    }

    fun onDismissSheet() {
        if (downloadingNow.value) return
        pendingItemKey.value = null
        pendingWatchName.value = null
        Folders.releaseUnusedAsync(getApplication())
    }

    fun onSaveSubscription() {
        val state = uiState.value
        val sheet = state.sheet ?: return
        if (sheet.downloadingNow) return
        val todayCairo = LocalDate.now(ProgramActions.CAIRO_ZONE)
        val hasToday = ScheduleSync.catalog.value?.hasToday
            ?: ScheduleSync.feed.value?.let { it.date == todayCairo.toString() }
            ?: true
        val msg = ProgramActions.saveFromSchedule(
            ctx = getApplication(),
            item = sheet.item,
            existing = sheet.existing,
            folderUri = sheet.folderUri,
            lockToObservedDays = sheet.canLockToObservedDays && sheet.lockToObservedDays,
            todayCairo = todayCairo,
            hasTodayFeed = hasToday,
        )
        pendingItemKey.value = null
        _events.tryEmit(ScheduleEvent.Toast(msg))
        _events.tryEmit(ScheduleEvent.SavedAndDone)
    }

    fun onSaveWatchByName() {
        val watch = uiState.value.watchSheet ?: return
        val msg = ProgramActions.saveAwaitingProgram(
            ctx = getApplication(),
            name = watch.name,
            folderUri = watch.folderUri,
        )
        pendingWatchName.value = null
        _events.tryEmit(ScheduleEvent.Toast(msg))
        _events.tryEmit(ScheduleEvent.SavedAndDone)
    }

    fun onDownloadEpisodeNow() {
        val sheet = uiState.value.sheet ?: return
        if (downloadingNow.value) return
        viewModelScope.launch {
            downloadingNow.value = true
            val res = EpisodeSync.downloadScheduleItem(
                ctx = getApplication(),
                item = sheet.item,
                programId = sheet.existing?.id ?: 0L,
                folderUri = sheet.folderUri,
            )
            downloadingNow.value = false
            res.fold(
                onSuccess = {
                    pendingItemKey.value = null
                    _events.tryEmit(ScheduleEvent.Toast("تم تحميل الحلقة وحفظها ✓"))
                },
                onFailure = { e ->
                    _events.tryEmit(ScheduleEvent.Toast(ServerClient.describeError(e)))
                },
            )
        }
    }

    private fun loadSelection(selection: String) {
        viewModelScope.launch {
            loading.value = true
            error.value = null
            val res = if (selection == ALL_PROGRAMS_KEY) {
                ScheduleSync.refreshCatalog(getApplication())
            } else {
                ScheduleSync.refresh(getApplication(), date = selection)
            }
            loading.value = false
            res.fold(
                onSuccess = { loaded ->
                    if (selection != ALL_PROGRAMS_KEY) {
                        activeDayFeed.value = selection to loaded
                    }
                },
                onFailure = { e ->
                    error.value = ServerClient.describeError(e)
                },
            )
        }
    }

    private fun checkFolderAvailability(uri: String) {
        if (uri.isEmpty()) {
            pendingFolderOk.value = true
            return
        }
        viewModelScope.launch {
            pendingFolderOk.value = withContext(Dispatchers.IO) {
                Folders.isAvailable(getApplication(), uri)
            }
        }
    }

    private fun itemKey(item: ScheduleItem): String =
        "${item.id}_${item.radioProgrammeId}_${item.startMinutes}_${if (item.singleDailySlot) "s" else "m"}"

    private data class FeedInput(
        val catalog: ScheduleFeed?,
        val cachedToday: ScheduleFeed?,
        val activeDay: Pair<String, ScheduleFeed>?,
        val selectedDate: String,
        val loading: Boolean,
        val error: String?,
    )

    private data class SheetTarget(
        val itemKey: String?,
        val watchName: String?,
        val folderUri: String,
        val folderOk: Boolean,
    )

    private data class SheetInput(
        val itemKey: String?,
        val watchName: String?,
        val folderUri: String,
        val folderOk: Boolean,
        val showOptions: Boolean,
        val lockDays: Boolean,
        val downloadingNow: Boolean,
        val activeDownloads: Map<String, EpisodeSync.DownloadProgress> = emptyMap(),
    )
}
