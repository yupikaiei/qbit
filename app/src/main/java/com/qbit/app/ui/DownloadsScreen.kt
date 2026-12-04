package com.qbit.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qbit.app.data.db.DownloadEntity
import com.qbit.app.util.FormatUtil
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private sealed interface Row {
    data class Header(val text: String) : Row
    data class Item(val d: DownloadEntity) : Row
}

@Composable
fun DownloadsScreen(vm: DownloadsViewModel) {
    val display by vm.display.collectAsState()
    val sort by vm.sort.collectAsState()
    val filter by vm.filter.collectAsState()
    val query by vm.query.collectAsState()
    val speed by vm.speed.collectAsState()

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { vm.setQuery(it) },
            label = { Text("Search") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterMode.entries.forEach { mode ->
                FilterChip(
                    selected = filter == mode,
                    onClick = { vm.setFilter(mode) },
                    label = { Text(mode.label()) }
                )
            }
        }

        if (display.isEmpty()) {
            EmptyState()
        } else {
            val rows = buildRows(display, sort)
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rows.forEach { row ->
                    when (row) {
                        is Row.Header -> item(key = "h-${row.text}") { HeaderRow(row.text) }
                        is Row.Item -> item(key = row.d.id) {
                            DownloadItem(row.d, speed[row.d.id] ?: 0L, vm)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderRow(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp)
    )
}

private fun buildRows(list: List<DownloadEntity>, sort: SortMode): List<Row> {
    val groupByDate = sort == SortMode.NEWEST || sort == SortMode.OLDEST
    if (!groupByDate) return list.map { Row.Item(it) }
    val rows = mutableListOf<Row>()
    var lastBucket: String? = null
    for (d in list) {
        val bucket = dateBucket(d.createdAt)
        if (bucket != lastBucket) {
            rows.add(Row.Header(bucket))
            lastBucket = bucket
        }
        rows.add(Row.Item(d))
    }
    return rows
}

private fun dateBucket(ts: Long): String {
    val day = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate()
    val today = LocalDate.now()
    return when (day) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> "Earlier"
    }
}

@Composable
private fun EmptyState() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("No downloads yet", style = MaterialTheme.typography.titleMedium)
            Text(
                "Tap + to add a URL, or share a link to Qbit",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DownloadItem(d: DownloadEntity, speed: Long, vm: DownloadsViewModel) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    d.fileName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                when (d.status) {
                    "DOWNLOADING", "QUEUED" -> IconButton(
                        onClick = { vm.pause(d.id) }, modifier = Modifier.size(32.dp)
                    ) { Icon(Icons.Filled.Pause, contentDescription = "Pause") }
                    "PAUSED" -> IconButton(
                        onClick = { vm.resume(d.id) }, modifier = Modifier.size(32.dp)
                    ) { Icon(Icons.Filled.PlayArrow, contentDescription = "Resume") }
                    "FAILED" -> IconButton(
                        onClick = { vm.retry(d.id) }, modifier = Modifier.size(32.dp)
                    ) { Icon(Icons.Filled.Refresh, contentDescription = "Retry") }
                }
                if (d.status == "COMPLETED") {
                    IconButton(
                        onClick = { openSaved(context, d) }, modifier = Modifier.size(32.dp)
                    ) { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open") }
                }
                IconButton(onClick = { vm.remove(d.id) }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Remove")
                }
            }

            Text(
                d.url,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(8.dp))

            val progress = if (d.totalBytes > 0) d.downloadedBytes.toFloat() / d.totalBytes else 0f
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(4.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    detailLine(d, speed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(statusLabel(d.status), style = MaterialTheme.typography.labelMedium)
            }

            if (d.status == "FAILED" && !d.error.isNullOrBlank()) {
                Text(
                    d.error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun detailLine(d: DownloadEntity, speed: Long): String = when (d.status) {
    "DOWNLOADING" -> "${FormatUtil.bytes(d.downloadedBytes)} / " +
        (if (d.totalBytes > 0) FormatUtil.bytes(d.totalBytes) else "?") +
        "  ·  ${FormatUtil.speed(speed)}"
    "COMPLETED" -> FormatUtil.bytes(d.downloadedBytes)
    "PAUSED", "FAILED", "CANCELED" -> "${FormatUtil.bytes(d.downloadedBytes)} / " +
        (if (d.totalBytes > 0) FormatUtil.bytes(d.totalBytes) else "?")
    else -> "Waiting…"
}

private fun statusLabel(s: String): String = when (s) {
    "QUEUED" -> "Queued"
    "DOWNLOADING" -> "Downloading"
    "PAUSED" -> "Paused"
    "COMPLETED" -> "Completed"
    "FAILED" -> "Failed"
    "CANCELED" -> "Canceled"
    else -> s
}

private fun FilterMode.label(): String = when (this) {
    FilterMode.ALL -> "All"
    FilterMode.ACTIVE -> "Active"
    FilterMode.COMPLETED -> "Done"
    FilterMode.FAILED -> "Failed"
    FilterMode.PAUSED -> "Paused"
}

private fun openSaved(context: Context, d: DownloadEntity) {
    val uri = d.savedUri ?: return
    try {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(uri), d.mimeType ?: "application/octet-stream")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
    }
}
