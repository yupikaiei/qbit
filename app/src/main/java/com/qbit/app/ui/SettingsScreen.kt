package com.qbit.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import java.util.concurrent.TimeUnit

@Composable
fun SettingsScreen(vm: DownloadsViewModel) {
    val settings by vm.settings.collectAsState()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)
    ) {
        Text("Network", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))

        IntSlider(
            label = "Simultaneous downloads",
            value = settings.maxConcurrent,
            range = 1f..5f,
            steps = 3
        ) { vm.setMaxConcurrent(it) }

        IntSlider(
            label = "Segments per file",
            value = settings.maxSegments,
            range = 1f..16f,
            steps = 14
        ) { vm.setMaxSegments(it) }

        SpeedSlider(settings.speedLimitKib) { vm.setSpeedLimit(it) }

        SwitchRow(
            title = "Wi-Fi only",
            subtitle = "Pause downloads on mobile data",
            checked = settings.wifiOnly
        ) { vm.setWifiOnly(it) }

        SwitchRow(
            title = "Only while charging",
            subtitle = "Pause downloads when unplugged",
            checked = settings.onlyOnCharging
        ) { vm.setOnlyOnCharging(it) }

        Spacer(Modifier.height(16.dp))
        Text("Scheduling", style = MaterialTheme.typography.titleMedium)
        ScheduleRow(settings.startAfterMillis) { vm.setStartAfterMillis(it) }

        Spacer(Modifier.height(16.dp))
        Text("Save location", style = MaterialTheme.typography.titleMedium)
        SaveLocationRow(settings.saveDirUri) { vm.setSaveDirUri(it) }

        Spacer(Modifier.height(16.dp))
        Text("Downloads", style = MaterialTheme.typography.titleMedium)
        SwitchRow(
            title = "Clipboard monitor",
            subtitle = "Detect a copied link while the app is open",
            checked = settings.clipboardMonitor
        ) { vm.setClipboardMonitor(it) }

        SwitchRow(
            title = "Auto-retry",
            subtitle = "Retry failed downloads with backoff",
            checked = settings.autoRetry
        ) { vm.setAutoRetry(it) }

        IntSlider(
            label = "Max retries",
            value = settings.maxRetries,
            range = 1f..5f,
            steps = 3
        ) { vm.setMaxRetries(it) }

        Spacer(Modifier.height(16.dp))
        Text("Appearance", style = MaterialTheme.typography.titleMedium)
        ThemeSelector(settings.theme) { vm.setTheme(it) }

        Spacer(Modifier.height(24.dp))
        val activity = LocalContext.current.findActivity()
        Button(
            onClick = {
                vm.exit()
                activity?.finishAndRemoveTask()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Exit")
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ScheduleRow(startAfterMillis: Long, onSet: (Long) -> Unit) {
    val now = System.currentTimeMillis()
    val remaining = startAfterMillis - now
    Column(Modifier.padding(top = 8.dp)) {
        Text(
            if (remaining > 0) "Starts in ${formatDuration(remaining)}"
            else "No schedule — start immediately",
            style = MaterialTheme.typography.bodyLarge
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("+1h" to 1L, "+3h" to 3L, "+8h" to 8L, "+24h" to 24L).forEach { (label, hours) ->
                FilterChip(
                    selected = remaining in ((hours * HOUR_MS - 5 * MIN_MS))..((hours * HOUR_MS + 5 * MIN_MS)),
                    onClick = { onSet(now + hours * HOUR_MS) },
                    label = { Text(label) }
                )
            }
            if (remaining > 0) {
                TextButton(onClick = { onSet(0L) }) { Text("Clear") }
            }
        }
    }
}

@Composable
private fun SaveLocationRow(saveDirUri: String?, onSet: (String?) -> Unit) {
    val context = LocalContext.current
    val label = remember(saveDirUri) {
        if (saveDirUri == null) "Downloads"
        else {
            try {
                DocumentFile.fromTreeUri(context, android.net.Uri.parse(saveDirUri))?.name ?: "Custom folder"
            } catch (_: Exception) {
                "Custom folder"
            }
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            onSet(uri.toString())
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Icon(Icons.Filled.Folder, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("Save to: $label", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = { launcher.launch(null) }) { Text("Choose") }
        if (saveDirUri != null) {
            TextButton(onClick = { onSet(null) }) { Text("Reset") }
        }
    }
}

private fun formatDuration(ms: Long): String {
    val minutes = TimeUnit.MILLISECONDS.toMinutes(ms)
    val hours = minutes / 60
    val mins = minutes % 60
    return when {
        hours > 0 && mins > 0 -> "${hours}h ${mins}m"
        hours > 0 -> "${hours}h"
        else -> "${mins}m"
    }
}

@Composable
private fun IntSlider(
    label: String,
    value: Int,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onDone: (Int) -> Unit,
) {
    var v by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column(Modifier.padding(top = 12.dp)) {
        Text("$label: ${v.toInt()}", style = MaterialTheme.typography.bodyLarge)
        Slider(
            value = v,
            onValueChange = { v = it },
            onValueChangeFinished = { onDone(v.toInt()) },
            valueRange = range,
            steps = steps
        )
    }
}

@Composable
private fun SpeedSlider(value: Long, onDone: (Long) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column(Modifier.padding(top = 12.dp)) {
        Text(
            "Speed limit: ${if (v.toInt() == 0) "Unlimited" else "${v.toInt()} KiB/s"}",
            style = MaterialTheme.typography.bodyLarge
        )
        Slider(
            value = v,
            onValueChange = { v = it },
            onValueChangeFinished = { onDone(v.toLong()) },
            valueRange = 0f..10000f,
            steps = 99
        )
    }
}

@Composable
private fun ThemeSelector(current: String, onSelect: (String) -> Unit) {
    val options = listOf("system" to "System", "light" to "Light", "dark" to "Dark")
    Row {
        options.forEach { (value, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = current == value, onClick = { onSelect(value) })
                Text(label, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private const val HOUR_MS = 3_600_000L
private const val MIN_MS = 60_000L
