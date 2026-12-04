package com.qbit.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.qbit.app.engine.LinkGrabber
import com.qbit.app.engine.NewDownload

@Composable
fun LinkGrabberDialog(pageUrl: String, vm: DownloadsViewModel, onDismiss: () -> Unit) {
    var loading by remember { mutableStateOf(true) }
    var links by remember { mutableStateOf<List<LinkGrabber.ExtractedLink>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(pageUrl) {
        loading = true
        val result = vm.grabLinks(pageUrl)
        links = result
        selected = result.map { it.url }.toSet()
        loading = false
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.large,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("Links on this page", style = MaterialTheme.typography.titleMedium)
                Text(
                    pageUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))

                when {
                    loading -> Text("Fetching links…")
                    links.isEmpty() -> Text("No links found.")
                    else -> {
                        Row {
                            TextButton(onClick = { selected = links.map { it.url }.toSet() }) { Text("Select all") }
                            TextButton(onClick = { selected = emptySet() }) { Text("None") }
                        }
                        LazyColumn(Modifier.heightIn(max = 360.dp)) {
                            items(links) { link ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        checked = link.url in selected,
                                        onCheckedChange = { on ->
                                            selected = if (on) selected + link.url else selected - link.url
                                        }
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(link.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            link.url,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = {
                            vm.addAll(selected.map { NewDownload(url = it) })
                            onDismiss()
                        },
                        enabled = selected.isNotEmpty()
                    ) { Text("Add ${selected.size}") }
                }
            }
        }
    }
}
