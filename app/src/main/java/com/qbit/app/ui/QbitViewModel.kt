package com.qbit.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qbit.app.QbitApp
import com.qbit.app.data.AppSettings
import com.qbit.app.data.db.DownloadEntity
import com.qbit.app.engine.LinkGrabber
import com.qbit.app.engine.NewDownload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class SortMode { NEWEST, OLDEST, NAME, SIZE, STATUS }

enum class FilterMode { ALL, ACTIVE, COMPLETED, FAILED, PAUSED }

class DownloadsViewModel(app: Application) : AndroidViewModel(app) {
    private val qbit = app as QbitApp
    private val engine = qbit.engine
    private val dao = qbit.database.downloadDao()
    private val settingsRepo = qbit.settings

    val settings: StateFlow<AppSettings> =
        settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private var lastBytes = emptyMap<Long, Pair<Long, Long>>()
    private val _speed = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val speed: StateFlow<Map<Long, Long>> = _speed.asStateFlow()

    val downloads: StateFlow<List<DownloadEntity>> = dao.observeAll()
        .onEach { updateSpeed(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _sort = MutableStateFlow(SortMode.NEWEST)
    val sort: StateFlow<SortMode> = _sort.asStateFlow()

    private val _filter = MutableStateFlow(FilterMode.ALL)
    val filter: StateFlow<FilterMode> = _filter.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /** Filtered + searched + sorted view of the download list. */
    val display: StateFlow<List<DownloadEntity>> =
        combine(downloads, _sort, _filter, _query) { list, sort, filter, query ->
            applyQuery(applyFilter(list, filter), query).sortedWith(comparator(sort))
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private fun updateSpeed(list: List<DownloadEntity>) {
        val now = System.currentTimeMillis()
        val new = mutableMapOf<Long, Long>()
        for (d in list) {
            if (d.status == "DOWNLOADING") {
                val prev = lastBytes[d.id]
                if (prev != null && now > prev.second) {
                    val dt = (now - prev.second) / 1000.0
                    if (dt > 0) new[d.id] = ((d.downloadedBytes - prev.first) / dt).toLong().coerceAtLeast(0)
                }
            }
        }
        lastBytes = list.associate { it.id to (it.downloadedBytes to now) }
        _speed.value = new
    }

    private fun applyFilter(list: List<DownloadEntity>, f: FilterMode): List<DownloadEntity> = when (f) {
        FilterMode.ALL -> list
        FilterMode.ACTIVE -> list.filter { it.status == "DOWNLOADING" || it.status == "QUEUED" || it.status == "PAUSED" }
        FilterMode.COMPLETED -> list.filter { it.status == "COMPLETED" }
        FilterMode.FAILED -> list.filter { it.status == "FAILED" || it.status == "CANCELED" }
        FilterMode.PAUSED -> list.filter { it.status == "PAUSED" }
    }

    private fun applyQuery(list: List<DownloadEntity>, q: String): List<DownloadEntity> =
        if (q.isBlank()) list
        else list.filter { it.fileName.contains(q, ignoreCase = true) || it.url.contains(q, ignoreCase = true) }

    private fun comparator(s: SortMode): Comparator<DownloadEntity> = when (s) {
        SortMode.NEWEST -> compareByDescending { it.createdAt }
        SortMode.OLDEST -> compareBy { it.createdAt }
        SortMode.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.fileName }
        SortMode.SIZE -> compareByDescending { if (it.totalBytes > 0) it.totalBytes else it.downloadedBytes }
        SortMode.STATUS -> compareBy { statusRank(it.status) }
    }

    private fun statusRank(s: String): Int = when (s) {
        "DOWNLOADING" -> 0
        "QUEUED" -> 1
        "PAUSED" -> 2
        "FAILED" -> 3
        "CANCELED" -> 4
        "COMPLETED" -> 5
        else -> 6
    }

    fun setSort(s: SortMode) { _sort.value = s }
    fun setFilter(f: FilterMode) { _filter.value = f }
    fun setQuery(q: String) { _query.value = q }

    fun add(d: NewDownload) = viewModelScope.launch { engine.addDownload(d) }
    fun addAll(list: List<NewDownload>) = viewModelScope.launch { engine.addDownloads(list) }
    suspend fun grabLinks(pageUrl: String): List<LinkGrabber.ExtractedLink> = LinkGrabber.grab(pageUrl)

    fun pause(id: Long) = engine.pause(id)
    fun resume(id: Long) = engine.resume(id)
    fun cancel(id: Long) = engine.cancel(id)
    fun retry(id: Long) = engine.retry(id)
    fun exit() = engine.exit()

    fun remove(id: Long) = viewModelScope.launch {
        engine.cancel(id)
        dao.getById(id)?.let { dao.delete(it) }
    }

    fun setMaxConcurrent(v: Int) = viewModelScope.launch { settingsRepo.setMaxConcurrent(v) }
    fun setMaxSegments(v: Int) = viewModelScope.launch { settingsRepo.setMaxSegments(v) }
    fun setSpeedLimit(v: Long) = viewModelScope.launch { settingsRepo.setSpeedLimit(v) }
    fun setWifiOnly(v: Boolean) = viewModelScope.launch { settingsRepo.setWifiOnly(v) }
    fun setTheme(v: String) = viewModelScope.launch { settingsRepo.setTheme(v) }
    fun setClipboardMonitor(v: Boolean) = viewModelScope.launch { settingsRepo.setClipboardMonitor(v) }
    fun setSaveDirUri(v: String?) = viewModelScope.launch { settingsRepo.setSaveDirUri(v) }
    fun setAutoRetry(v: Boolean) = viewModelScope.launch { settingsRepo.setAutoRetry(v) }
    fun setMaxRetries(v: Int) = viewModelScope.launch { settingsRepo.setMaxRetries(v) }
    fun setOnlyOnCharging(v: Boolean) = viewModelScope.launch { settingsRepo.setOnlyOnCharging(v) }
    fun setStartAfterMillis(v: Long) = viewModelScope.launch { settingsRepo.setStartAfterMillis(v) }
}
