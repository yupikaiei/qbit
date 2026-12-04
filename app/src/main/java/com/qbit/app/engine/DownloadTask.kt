package com.qbit.app.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.qbit.app.data.SettingsRepository
import com.qbit.app.data.db.DownloadEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

/**
 * A single download. Splits the file into byte-range segments downloaded in
 * parallel via OkHttp, writing each to its offset in a temp file. Progress is
 * tracked as completed byte ranges so downloads can be resumed exactly where
 * they left off, including across app restarts.
 */
class DownloadTask(
    private val context: Context,
    val entity: DownloadEntity,
    private val client: OkHttpClient,
    private val limiter: RateLimiter,
    private val settings: SettingsRepository,
    private val onUpdate: (DownloadEntity) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var runJob: Job? = null

    // Short read timeout for HEAD/range probes only; the download client itself
    // keeps readTimeout(0) so large files aren't killed mid-stream.
    private val probeClient = client.newBuilder()
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    @Volatile var status: DownloadStatus = DownloadStatus.PAUSED
    @Volatile var totalBytes: Long = entity.totalBytes

    // Durable checkpoint; folded forward as segments make progress.
    private var completedRanges: List<LongRange> = RangeCodec.parse(entity.completedRanges)

    private class Segment(val start: Long, val end: Long, @Volatile var pos: Long)

    private val segments = mutableListOf<Segment>()
    private val segmentsLock = Any()

    val tempFile: File get() = File(context.cacheDir, "downloads/${entity.id}.part")

    fun start() {
        if (runJob?.isActive == true) return
        status = DownloadStatus.DOWNLOADING
        runJob = scope.launch { run() }
    }

    fun pause() {
        if (status != DownloadStatus.DOWNLOADING) return
        status = DownloadStatus.PAUSED
        runJob?.cancel()
    }

    fun cancel() {
        if (status == DownloadStatus.COMPLETED) return
        status = DownloadStatus.CANCELED
        runJob?.cancel()
    }

    private suspend fun run() {
        try {
            onUpdate(entity.copy(status = DownloadStatus.DOWNLOADING.name, error = null, updatedAt = now()))

            val (size, rangeable) = probe()
            totalBytes = size
            tempFile.parentFile?.mkdirs()

            val totalForMissing = if (size > 0) size else tempFile.length()
            val missing = RangeCodec.missing(totalForMissing, completedRanges)
            val missingBytes = missing.sumOf { it.last - it.first + 1 }

            when {
                size > 0 && missing.isEmpty() -> finalize()
                size > 0 && rangeable && missingBytes >= MIN_SEGMENT_SIZE -> downloadSegmented(size, missing)
                else -> downloadSingle(size, rangeable, missing)
            }

            if (status == DownloadStatus.DOWNLOADING) finalize()
        } catch (e: CancellationException) {
            when (status) {
                DownloadStatus.PAUSED -> persistNow()
                DownloadStatus.CANCELED -> {
                    tempFile.delete()
                    onUpdate(
                        entity.copy(
                            status = DownloadStatus.CANCELED.name,
                            downloadedBytes = 0,
                            completedRanges = "",
                            totalBytes = -1,
                            error = null,
                            updatedAt = now(),
                        )
                    )
                }
                else -> {}
            }
        } catch (e: Exception) {
            if (status == DownloadStatus.DOWNLOADING) {
                status = DownloadStatus.FAILED
                onUpdate(
                    currentSnapshot(
                        DownloadStatus.FAILED,
                        e.message ?: e.javaClass.simpleName,
                        canRetry = isRetryable(e),
                    )
                )
            }
        } finally {
            runJob = null
        }
    }

    private suspend fun probe(): Pair<Long, Boolean> {
        return withContext(Dispatchers.IO) {
            var size = -1L
            var rangeable = false
            try {
                val head = baseRequest().head().build()
                probeClient.newCall(head).execute().use { resp ->
                    if (resp.isSuccessful) {
                        size = resp.header("Content-Length")?.toLongOrNull() ?: -1
                        rangeable = resp.header("Accept-Ranges") != null
                    }
                }
            } catch (_: Exception) {
            }
            if (size <= 0 || !rangeable) {
                try {
                    val req = baseRequest().header("Range", "bytes=0-0").build()
                    probeClient.newCall(req).execute().use { resp ->
                        if (resp.code == 206) {
                            rangeable = true
                            resp.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
                                ?.let { size = it }
                        } else if (resp.isSuccessful) {
                            size = resp.header("Content-Length")?.toLongOrNull() ?: -1
                        }
                    }
                } catch (_: Exception) {
                }
            }
            if (size <= 0) size = entity.totalBytes
            size to rangeable
        }
    }

    private suspend fun downloadSegmented(size: Long, missing: List<LongRange>) {
        RandomAccessFile(tempFile, "rw").use { it.setLength(size) }
        val segs = buildSegments(missing, entity.segments)
        synchronized(segmentsLock) {
            segments.clear()
            segments.addAll(segs)
        }
        val checkpoint = scope.launch { checkpointLoop() }
        try {
            coroutineScope {
                segs.forEach { seg -> launch { downloadSegment(seg) } }
            }
        } finally {
            checkpoint.cancel()
        }
    }

    private suspend fun downloadSingle(size: Long, rangeable: Boolean, missing: List<LongRange>) {
        val startPos = if (rangeable && missing.isNotEmpty()) missing.first().first else 0L
        val seg = Segment(startPos, if (size > 0) size - 1 else Long.MAX_VALUE - 2, startPos)
        synchronized(segmentsLock) {
            segments.clear()
            segments.add(seg)
        }
        val checkpoint = scope.launch { checkpointLoop() }
        try {
            coroutineScope {
                launch { downloadSingleStream(seg, rangeable) }
            }
        } finally {
            checkpoint.cancel()
        }
    }

    private suspend fun downloadSegment(seg: Segment) {
        RandomAccessFile(tempFile, "rw").use { raf ->
            raf.seek(seg.pos)
            val req = baseRequest().header("Range", "bytes=${seg.pos}-${seg.end}").build()
            client.newCall(req).execute().use { resp ->
                if (resp.code != 206 && resp.code != 200) throw IOException("HTTP ${resp.code}")
                val body = resp.body ?: throw IOException("Empty body")
                body.byteStream().use { input ->
                    val buf = ByteArray(BUFFER_SIZE)
                    while (true) {
                        if (!coroutineContext.isActive) throw CancellationException()
                        val n = input.read(buf)
                        if (n < 0) break
                        limiter.acquire(n.toLong())
                        raf.write(buf, 0, n)
                        seg.pos += n
                    }
                }
            }
        }
    }

    private suspend fun downloadSingleStream(seg: Segment, rangeable: Boolean) {
        if (!rangeable) {
            completedRanges = emptyList()
            seg.pos = 0L
            if (tempFile.exists()) tempFile.delete()
        }
        RandomAccessFile(tempFile, "rw").use { raf ->
            var offset = seg.pos
            raf.seek(offset)
            var done = false
            while (!done) {
                val rb = baseRequest()
                if (offset > 0) rb.header("Range", "bytes=$offset-")
                client.newCall(rb.build()).execute().use { resp ->
                    when (resp.code) {
                        200 -> {
                            if (offset > 0) {
                                // Server ignored Range: restart from scratch.
                                raf.setLength(0)
                                raf.seek(0)
                                completedRanges = emptyList()
                                seg.pos = 0L
                                offset = 0
                                return@use
                            }
                            resp.header("Content-Length")?.toLongOrNull()
                                ?.let { if (totalBytes <= 0) totalBytes = it }
                            streamTo(raf, seg, resp)
                            done = true
                        }
                        206 -> {
                            resp.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
                                ?.let { if (totalBytes <= 0) totalBytes = it }
                            streamTo(raf, seg, resp)
                            done = true
                        }
                        else -> throw IOException("HTTP ${resp.code}")
                    }
                }
            }
        }
    }

    private suspend fun streamTo(raf: RandomAccessFile, seg: Segment, resp: Response) {
        val body = resp.body ?: throw IOException("Empty body")
        body.byteStream().use { input ->
            val buf = ByteArray(BUFFER_SIZE)
            while (true) {
                if (!coroutineContext.isActive) throw CancellationException()
                val n = input.read(buf)
                if (n < 0) break
                limiter.acquire(n.toLong())
                raf.write(buf, 0, n)
                seg.pos += n
            }
        }
    }

    private suspend fun checkpointLoop() {
        while (coroutineContext.isActive) {
            delay(CHECKPOINT_MS)
            if (status == DownloadStatus.DOWNLOADING) persistNow()
        }
    }

    private suspend fun finalize() {
        val finalSize = tempFile.length()
        if (totalBytes > 0 && finalSize != totalBytes) {
            status = DownloadStatus.FAILED
            onUpdate(currentSnapshot(DownloadStatus.FAILED, "Incomplete: $finalSize/$totalBytes bytes", canRetry = false))
            return
        }
        val uri = moveToOutput()
        onUpdate(
            entity.copy(
                totalBytes = if (totalBytes > 0) totalBytes else finalSize,
                downloadedBytes = finalSize,
                completedRanges = "",
                status = DownloadStatus.COMPLETED.name,
                error = null,
                savedUri = uri,
                updatedAt = now(),
            )
        )
    }

    /** Writes the finished file to the per-download folder, the global folder, or MediaStore Downloads. */
    private suspend fun moveToOutput(): String {
        val target = entity.targetDirUri ?: settings.settings.first().saveDirUri
        return if (target != null) moveToTree(target) else moveToDownloads()
    }

    private fun moveToTree(treeUriStr: String): String {
        val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUriStr))
            ?: throw IOException("Folder no longer accessible")
        if (!tree.canWrite()) throw IOException("Folder is not writable")
        val name = uniqueName(tree, entity.fileName)
        val mime = entity.mimeType ?: "application/octet-stream"
        val file = tree.findFile(name) ?: tree.createFile(mime, name)
            ?: throw IOException("Could not create file in selected folder")
        val out = context.contentResolver.openOutputStream(file.uri)
            ?: throw IOException("openOutputStream returned null")
        out.use { o -> tempFile.inputStream().use { i -> i.copyTo(o) } }
        tempFile.delete()
        return file.uri.toString()
    }

    private fun uniqueName(tree: DocumentFile, base: String): String {
        val dot = base.lastIndexOf('.')
        val stem = if (dot > 0) base.substring(0, dot) else base
        val ext = if (dot > 0) base.substring(dot) else ""
        var name = base
        var i = 1
        while (tree.findFile(name) != null) { name = "$stem ($i)$ext"; i++ }
        return name
    }

    private fun moveToDownloads(): String {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, entity.fileName)
            put(MediaStore.Downloads.MIME_TYPE, entity.mimeType ?: "application/octet-stream")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("MediaStore insert failed")
        resolver.openOutputStream(uri).use { out ->
            if (out == null) throw IOException("openOutputStream returned null")
            tempFile.inputStream().use { input -> input.copyTo(out) }
        }
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        tempFile.delete()
        return uri.toString()
    }

    /** Applies the per-download user-agent and any custom headers to a request. */
    private fun baseRequest(): Request.Builder {
        val builder = Request.Builder().url(entity.url)
        builder.header("User-Agent", entity.userAgent ?: USER_AGENT)
        entity.headers?.lines()?.forEach { line ->
            val i = line.indexOf(':')
            if (i > 0) {
                val name = line.substring(0, i).trim()
                val value = line.substring(i + 1).trim()
                if (name.isNotEmpty() && value.isNotEmpty()) {
                    try {
                        builder.header(name, value)
                    } catch (_: Exception) {
                        // OkHttp rejects restricted headers (Host, Content-Length, …); skip them.
                    }
                }
            }
        }
        return builder
    }

    private fun buildSegments(missing: List<LongRange>, n: Int): List<Segment> {
        val total = missing.sumOf { it.last - it.first + 1 }
        val per = maxOf(1L, total / n.coerceAtLeast(1))
        val out = mutableListOf<Segment>()
        for (r in missing) {
            var cur = r.first
            while (cur <= r.last) {
                val end = minOf(cur + per - 1, r.last)
                out.add(Segment(cur, end, cur))
                cur = end + 1
            }
        }
        return out
    }

    private fun currentRanges(): List<LongRange> {
        val segRanges = synchronized(segmentsLock) {
            segments.mapNotNull { if (it.pos > it.start) it.start until it.pos else null }
        }
        return RangeCodec.merge(completedRanges + segRanges)
    }

    private fun currentSnapshot(st: DownloadStatus, error: String? = null, canRetry: Boolean = true): DownloadEntity {
        val ranges = currentRanges()
        val downloaded = ranges.sumOf { it.last - it.first + 1 }
        return entity.copy(
            totalBytes = totalBytes,
            downloadedBytes = downloaded,
            completedRanges = RangeCodec.encode(ranges),
            status = st.name,
            error = error,
            canRetry = canRetry,
            updatedAt = now(),
        )
    }

    private fun isRetryable(e: Exception): Boolean {
        val code = Regex("HTTP (\\d{3})").find(e.message ?: "")?.groupValues?.get(1)?.toIntOrNull()
        // 4xx (except 429) are client errors and won't succeed on retry.
        return !(code != null && code in 400..499 && code != 429)
    }

    private fun persistNow() {
        completedRanges = currentRanges()
        onUpdate(currentSnapshot(status))
    }

    private fun now(): Long = System.currentTimeMillis()

    companion object {
        private const val BUFFER_SIZE = 64 * 1024
        private const val MIN_SEGMENT_SIZE = 512L * 1024
        private const val CHECKPOINT_MS = 700L
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Qbit/0.1"
    }
}
