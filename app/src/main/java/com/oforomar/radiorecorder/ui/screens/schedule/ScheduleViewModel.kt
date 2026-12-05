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
import com.oforomar.radiorecorder.model.ScheduleFeed
import com.oforomar.radiorecorder.model.ScheduleItem
import com.oforomar.radiorecorder.record.Folders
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
import java.time.ZoneId
import java.time.ZonedDateTime

sealed interface ScheduleEvent {
    data class Toast(val message: String) : ScheduleEvent
    data object SavedAndDone : ScheduleEvent
}

/**
 * Owns 30-day archive schedule loading, filtering, SAF folder checks,
 * one-tap subscriptions, and immediate episode downloads.
 */
class ScheduleViewModel(application: Application) : AndroidViewModel(application) {

    private val selectedDate = MutableStateFlow("")
    private val activeFeed = MutableStateFlow<ScheduleFeed?>(null)
    private val query = MutableStateFlow("")
    private val loading = MutableStateFlow(false)
    private val error = MutableStateFlow<String?>(null)

    private val pendingItemKey = MutableStateFlow<String?>(null)
    private val pendingFolderUri = MutableStateFlow("")
    private val pendingFolderOk = MutableStateFlow(true)
    private val pendingShowOptions = MutableStateFlow(false)
    private val downloadingNow = MutableStateFlow(false)

    private val _events = MutableSharedFlow<ScheduleEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<ScheduleEvent> = _events.asSharedFlow()

    private val sheetInputs = combine(
        pendingItemKey,
        pendingFolderUri,
        pendingFolderOk,
        pendingShowOptions,
        downloadingNow,
    ) { key, uri, ok, showOpts, downloading ->
        SheetInput(key, uri, ok, showOpts, downloading)
    }

    private val feedInputs = combine(
        ScheduleSync.feed,
        activeFeed,
        selectedDate,
        loading,
        error,
    ) { cached, active, date, isLoading, err ->
        FeedInput(active ?: cached, date, isLoading, err)
    }

    val uiState: StateFlow<ScheduleUiState> = combine(
        feedInputs,
        Repo.programs,
        query,
        sheetInputs,
    ) { feedIn, savedPrograms, q, sheetIn ->
        val feed = feedIn.feed
        val nowCairo = ZonedDateTime.now(ZoneId.of("Africa/Cairo"))
        val todayCairo = nowCairo.toLocalDate()
        val nowMinutesCairo = nowCairo.hour * 60 + nowCairo.minute

        val effectiveDate = feedIn.selectedDate.ifBlank { feed?.date.orEmpty() }
        val viewingToday = effectiveDate == todayCairo.toString() ||
            (effectiveDate.isBlank() && feed?.date == todayCairo.toString())

        val rawList = feed?.programs.orEmpty()
        val normalizedQuery = normalizeArabicSearch(q)
        val filtered = if (normalizedQuery.isEmpty()) {
            rawList
        } else {
            rawList.filter { normalizeArabicSearch(it.title).contains(normalizedQuery) }
        }

        val rows = filtered.map { item ->
            ScheduleRowItem(
                key = itemKey(item),
                item = item,
                added = ScheduleSync.findMatchingProgram(savedPrograms, item) != null,
                onAirNow = isItemOnAirNow(item, nowMinutesCairo, viewingToday),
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

        val dateOptions = feed?.availableDates.orEmpty().map { iso ->
            ArchiveDateOption(
                isoDate = iso,
                label = formatArchiveDateChip(iso, todayCairo),
                selected = iso == effectiveDate,
            )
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
            )
        }

        ScheduleUiState(
            isLoading = feedIn.loading && feed == null,
            isRefreshing = feedIn.loading && feed != null,
            hasFeed = feed != null,
            dateLabel = feed?.date?.takeIf { it.isNotBlank() }?.let { formatArchiveDateChip(it, todayCairo) }.orEmpty(),
            query = q,
            dateOptions = dateOptions,
            flatItems = rows,
            periodGroups = groups,
            totalFilteredCount = rows.size,
            errorMessage = feedIn.error,
            sheet = sheet,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ScheduleUiState(isLoading = true),
    )

    private var initialized = false

    fun onOpen() {
        if (initialized) return
        initialized = true
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ScheduleSync.loadCached(getApplication()) }
            loadDate(selectedDate.value.takeIf { it.isNotBlank() })
        }
    }

    fun onQueryChange(value: String) {
        query.value = value
    }

    fun onSelectDate(isoDate: String) {
        selectedDate.value = isoDate
        loadDate(isoDate)
    }

    fun onRefresh() {
        loadDate(selectedDate.value.takeIf { it.isNotBlank() })
    }

    fun onSelectItem(item: ScheduleItem) {
        val existing = ScheduleSync.findMatchingProgram(Repo.programs.value, item)
        pendingItemKey.value = itemKey(item)
        val uri = existing?.folderUri.orEmpty()
        pendingFolderUri.value = uri
        pendingShowOptions.value = uri.isNotEmpty()
        checkFolderAvailability(uri)
    }

    fun onToggleFolderOptions() {
        pendingShowOptions.value = !pendingShowOptions.value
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
        Folders.releaseUnusedAsync(getApplication())
    }

    fun onSaveSubscription() {
        val sheet = uiState.value.sheet ?: return
        if (sheet.downloadingNow) return
        val msg = ProgramActions.saveFromSchedule(
            ctx = getApplication(),
            item = sheet.item,
            existing = sheet.existing,
            folderUri = sheet.folderUri,
        )
        pendingItemKey.value = null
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

    private fun loadDate(date: String?) {
        viewModelScope.launch {
            loading.value = true
            error.value = null
            val res = ScheduleSync.refresh(getApplication(), date = date?.takeIf { it.isNotBlank() })
            loading.value = false
            res.fold(
                onSuccess = { loaded ->
                    activeFeed.value = loaded
                    if (selectedDate.value.isBlank()) selectedDate.value = loaded.date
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

    private fun itemKey(item: ScheduleItem): String = "${item.id}_${item.startMinutes}"

    private data class FeedInput(
        val feed: ScheduleFeed?,
        val selectedDate: String,
        val loading: Boolean,
        val error: String?,
    )

    private data class SheetInput(
        val itemKey: String?,
        val folderUri: String,
        val folderOk: Boolean,
        val showOptions: Boolean,
        val downloadingNow: Boolean,
    )
}
