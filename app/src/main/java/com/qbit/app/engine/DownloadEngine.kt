package com.qbit.app.engine

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.BatteryManager
import com.qbit.app.data.AppSettings
import com.qbit.app.data.SettingsRepository
import com.qbit.app.data.db.DownloadDao
import com.qbit.app.data.db.DownloadEntity
import com.qbit.app.service.DownloadService
import com.qbit.app.service.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** A download the user wants to start, with optional per-download overrides. */
data class NewDownload(
    val url: String,
    val fileName: String? = null,
    val headers: String? = null,
    val userAgent: String? = null,
    val targetDirUri: String? = null,
)

class DownloadEngine(
    private val context: Context,
    private val dao: DownloadDao,
    private val settings: SettingsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    val limiter = RateLimiter()
    private val tasks = ConcurrentHashMap<Long, DownloadTask>()
    private val queue = ArrayDeque<Long>()
    private val queueLock = Any()
    private val drainMutex = Mutex()

    init {
        scope.launch {
            settings.settings.collect { s ->
                limiter.limitBytesPerSec = s.speedLimitKib * 1024
                drainQueue()
            }
        }
        // Periodically re-evaluate conditions (charging state, scheduled start time).
        scope.launch {
            while (true) {
                delay(CONDITION_RECHECK_MS)
                drainQueue()
            }
        }
        registerNetworkCallback()
    }

    fun onAppStart() {
        scope.launch {
            dao.getResumable().forEach { enqueue(it.id) }
        }
    }

    suspend fun addDownload(d: NewDownload): Long {
        val name = resolveFileName(d)
        val entity = DownloadEntity(
            url = d.url.trim(),
            fileName = name,
            segments = settings.settings.first().maxSegments,
            headers = d.headers,
            userAgent = d.userAgent,
            targetDirUri = d.targetDirUri,
        )
        val id = dao.insert(entity)
        enqueue(id)
        return id
    }

    /**
     * Uses the caller-provided name when present; if it has no extension but the
     * URL does (e.g. a Stremio media title like "Movie Name (2020)" over a
     * "..../file.mkv" link), borrow the URL's extension so the file plays correctly.
     */
    private fun resolveFileName(d: NewDownload): String {
        val provided = d.fileName?.trim()?.takeIf { it.isNotEmpty() } ?: return deriveFileName(d.url)
        val ext = extensionOf(d.url) ?: return provided
        return if (provided.endsWith(".$ext", ignoreCase = true)) provided else "$provided.$ext"
    }

    private fun extensionOf(url: String): String? {
        val path = url.substringBefore('?').substringBefore('#')
        val name = path.substringAfterLast('/')
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return null
        val ext = name.substring(dot + 1)
        return ext.takeIf { it.length in 1..5 && it.all { c -> c.isLetterOrDigit() } }
    }

    suspend fun addDownloads(list: List<NewDownload>): List<Long> {
        return list.mapNotNull { d ->
            try {
                addDownload(d)
            } catch (_: Exception) {
                null
            }
        }
    }

    fun pause(id: Long) {
        val t = tasks[id]
        if (t != null) {
            t.pause()
            return
        }
        // Queued but not yet running: pull it out of the queue and mark paused.
        synchronized(queueLock) { queue.remove(id) }
        scope.launch {
            dao.getById(id)?.takeIf { it.status == DownloadStatus.QUEUED.name }?.let { e ->
                dao.update(e.copy(status = DownloadStatus.PAUSED.name, updatedAt = System.currentTimeMillis()))
            }
        }
    }

    fun resume(id: Long) {
        val t = tasks[id]
        if (t != null) {
            t.start()
            return
        }
        scope.launch {
            val e = dao.getById(id) ?: return@launch
            if (e.status == DownloadStatus.PAUSED.name) {
                dao.update(e.copy(status = DownloadStatus.QUEUED.name, updatedAt = System.currentTimeMillis()))
            }
            enqueue(id)
        }
    }

    fun cancel(id: Long) = tasks[id]?.cancel()

    /** Pauses every active task and any queued (not-yet-started) items, persisting their state. */
    fun pauseAll() {
        tasks.values.forEach { it.pause() }
        val queued = synchronized(queueLock) { queue.toList().also { queue.clear() } }
        if (queued.isNotEmpty()) {
            scope.launch {
                for (id in queued) {
                    dao.getById(id)?.takeIf { it.status == DownloadStatus.QUEUED.name }?.let { e ->
                        dao.update(e.copy(status = DownloadStatus.PAUSED.name, updatedAt = System.currentTimeMillis()))
                    }
                }
            }
        }
    }

    /**
     * Stops all download work and lets the foreground service shut itself down
     * (its observer sees no active downloads once the pauses flush to the DB).
     * The app activity is finished separately by the caller.
     */
    fun exit() {
        pauseAll()
    }

    fun retry(id: Long) {
        scope.launch {
            val e = dao.getById(id) ?: return@launch
            dao.update(
                e.copy(
                    status = DownloadStatus.QUEUED.name,
                    downloadedBytes = 0,
                    completedRanges = "",
                    totalBytes = -1,
                    error = null,
                    savedUri = null,
                    retryCount = 0,
                    canRetry = true,
                    updatedAt = System.currentTimeMillis(),
                )
            )
            enqueue(id)
        }
    }

    private fun enqueue(id: Long) {
        synchronized(queueLock) { if (queue.none { it == id }) queue.addLast(id) }
        drainQueue()
    }

    private fun drainQueue() {
        scope.launch {
            drainMutex.withLock { drainLocked() }
        }
    }

    private suspend fun drainLocked() {
        val s = settings.settings.first()
        val running = tasks.values.count { it.status == DownloadStatus.DOWNLOADING }
        var slots = (s.maxConcurrent - running).coerceAtLeast(0)
        while (slots > 0) {
            val id = synchronized(queueLock) {
                if (queue.isEmpty()) null else queue.removeFirst()
            } ?: break
            val e = dao.getById(id)
            if (e == null || e.status != DownloadStatus.QUEUED.name) continue
            if (blockedByConditions(s)) {
                synchronized(queueLock) { queue.addFirst(id) }
                break
            }
            startTask(e)
            slots--
        }
    }

    private fun blockedByConditions(s: AppSettings): Boolean {
        if (s.wifiOnly && !NetworkUtil.isWifi(context)) return true
        if (s.onlyOnCharging && !isCharging()) return true
        if (s.startAfterMillis > 0 && System.currentTimeMillis() < s.startAfterMillis) return true
        return false
    }

    private fun isCharging(): Boolean {
        val bm = context.getSystemService(BatteryManager::class.java) ?: return true
        return bm.isCharging
    }

    private fun startTask(e: DownloadEntity) {
        val task = DownloadTask(context, e, client, limiter, settings) { updated -> handleUpdate(updated) }
        tasks[e.id] = task
        task.start()
        startService()
    }

    private fun handleUpdate(updated: DownloadEntity) {
        scope.launch {
            dao.update(updated)
            if (updated.status in TERMINAL) tasks.remove(updated.id)
            when (updated.status) {
                DownloadStatus.COMPLETED.name -> Notifier.notifyCompleted(context, updated)
                DownloadStatus.FAILED.name -> scheduleRetry(updated)
            }
            drainQueue()
        }
    }

    private suspend fun scheduleRetry(e: DownloadEntity) {
        val s = settings.settings.first()
        if (!s.autoRetry || !e.canRetry || e.retryCount >= s.maxRetries) return
        // 2s, 4s, 8s, 16s, 32s (capped)
        val backoffMs = RETRY_BASE_MS shl e.retryCount.coerceAtMost(4)
        delay(backoffMs)
        val current = dao.getById(e.id) ?: return
        if (current.status != DownloadStatus.FAILED.name) return // user changed state meanwhile
        dao.update(
            current.copy(
                status = DownloadStatus.QUEUED.name,
                retryCount = current.retryCount + 1,
                error = null,
                updatedAt = System.currentTimeMillis(),
            )
        )
        enqueue(e.id)
    }

    private fun startService() {
        try {
            context.startForegroundService(Intent(context, DownloadService::class.java))
        } catch (_: Exception) {
        }
    }

    private fun registerNetworkCallback() {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        try {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) = drainQueue()
            })
        } catch (_: Exception) {
        }
    }

    private fun deriveFileName(url: String): String {
        val path = url.substringBefore('?').substringBefore('#')
        val name = path.substringAfterLast('/').takeIf { it.isNotEmpty() }
        if (name != null && name.contains('.')) {
            return try {
                URLDecoder.decode(name, "UTF-8")
            } catch (_: Exception) {
                name
            }
        }
        return "download_${System.currentTimeMillis()}"
    }

    companion object {
        private const val RETRY_BASE_MS = 2_000L
        private const val CONDITION_RECHECK_MS = 30_000L
        private val TERMINAL = setOf(DownloadStatus.COMPLETED.name, DownloadStatus.FAILED.name, DownloadStatus.CANCELED.name)
    }
}
