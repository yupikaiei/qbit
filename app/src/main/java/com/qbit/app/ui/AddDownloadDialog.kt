package com.qbit.app.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.qbit.app.engine.NewDownload

@Composable
fun AddDownloadDialog(
    initialUrl: String?,
    initialName: String? = null,
    onAdd: (List<NewDownload>) -> Unit,
    onDismiss: () -> Unit,
) {
    var batch by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf(initialUrl ?: "") }
    var name by remember { mutableStateOf(initialName ?: "") }
    var urlsText by remember { mutableStateOf("") }
    var showAdvanced by remember { mutableStateOf(false) }
    var headers by remember { mutableStateOf("") }
    var userAgent by remember { mutableStateOf("") }
    var targetDirUri by remember { mutableStateOf<String?>(null) }
    var folderLabel by remember { mutableStateOf("Downloads") }
    val context = LocalContext.current

    val treeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            targetDirUri = uri.toString()
            folderLabel = DocumentFile.fromTreeUri(context, uri)?.name ?: "Selected folder"
        }
    }

    // Clipboard capture (single mode): prefill a copied link.
    LaunchedEffect(Unit) {
        if (!batch && url.isBlank()) {
            clipboardUrl(context)?.let { url = it }
        }
    }

    fun build(): List<NewDownload> {
        val headersStr = headers.trim().ifEmpty { null }
        val ua = userAgent.trim().ifEmpty { null }
        val dir = targetDirUri
        return if (batch) {
            urlsText.lines().map { it.trim() }.filter { isHttp(it) }
                .map { NewDownload(url = it, headers = headersStr, userAgent = ua, targetDirUri = dir) }
        } else {
            val u = url.trim()
            if (!isHttp(u)) emptyList()
            else listOf(
                NewDownload(
                    url = u,
                    fileName = name.trim().ifEmpty { null },
                    headers = headersStr,
                    userAgent = ua,
                    targetDirUri = dir,
                )
            )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New download") },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !batch, onClick = { batch = false }, label = { Text("Single") })
                    FilterChip(selected = batch, onClick = { batch = true }, label = { Text("Batch") })
                }
                Spacer(Modifier.height(8.dp))
                if (batch) {
                    OutlinedTextField(
                        value = urlsText,
                        onValueChange = { urlsText = it },
                        label = { Text("URLs (one per line)") },
                        minLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("URL") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("File name (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Folder, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Save to: $folderLabel",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { treeLauncher.launch(null) }) { Text("Choose") }
                }

                TextButton(onClick = { showAdvanced = !showAdvanced }) {
                    Text(if (showAdvanced) "Hide advanced" else "Advanced")
                }
                if (showAdvanced) {
                    OutlinedTextField(
                        value = headers,
                        onValueChange = { headers = it },
                        label = { Text("Headers (Name: value per line)") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = userAgent,
                        onValueChange = { userAgent = it },
                        label = { Text("User-Agent (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            val items = build()
            TextButton(
                onClick = { onAdd(items) },
                enabled = items.isNotEmpty()
            ) { Text(if (batch) "Add ${items.size}" else "Add") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun isHttp(s: String): Boolean =
    s.startsWith("http://", ignoreCase = true) || s.startsWith("https://", ignoreCase = true)

private fun clipboardUrl(context: Context): String? {
    val text = try {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
    } catch (_: Exception) {
        null
    }
    return text?.trim()?.takeIf { isHttp(it) }
}
