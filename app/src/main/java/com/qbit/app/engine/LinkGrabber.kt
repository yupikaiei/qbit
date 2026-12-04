package com.qbit.app.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Fetches a page and extracts its <a href> links, resolved against the page URL.
 * Used by the link-grabber to batch-queue every downloadable link on a page.
 */
object LinkGrabber {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    data class ExtractedLink(val url: String, val text: String)

    suspend fun grab(pageUrl: String): List<ExtractedLink> = withContext(Dispatchers.IO) {
        val html = try {
            client.newCall(
                Request.Builder().url(pageUrl)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Qbit/0.1")
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                resp.body?.string() ?: return@withContext emptyList()
            }
        } catch (_: Exception) {
            return@withContext emptyList()
        }

        val base = URI(pageUrl)
        val links = LinkedHashMap<String, String>()
        val pattern = Regex(
            """<a\b[^>]*\bhref\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        for (m in pattern.findAll(html)) {
            val href = m.groupValues[1].trim()
            val text = stripTags(m.groupValues[2])
            val resolved = try {
                base.resolve(href).toString()
            } catch (_: Exception) {
                null
            } ?: continue
            if ((resolved.startsWith("http://") || resolved.startsWith("https://")) && !links.containsKey(resolved)) {
                links[resolved] = text.ifEmpty { resolved }
            }
        }
        links.map { (u, t) -> ExtractedLink(u, t) }
    }

    private fun stripTags(s: String): String =
        s.replace(Regex("<[^>]+>"), "").replace(Regex("\\s+"), " ").trim()
}
