package com.qbit.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qbit.app.MainActivity
import com.qbit.app.ui.theme.QbitTheme

enum class Screen { Downloads, Settings }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(vm: DownloadsViewModel = viewModel()) {
    val settings by vm.settings.collectAsState()
    val dark = when (settings.theme) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    QbitTheme(darkTheme = dark) {
        var screen by remember { mutableStateOf(Screen.Downloads) }
        var showAdd by remember { mutableStateOf(false) }
        var showGrabUrl by remember { mutableStateOf(false) }
        var grabPageUrl by remember { mutableStateOf<String?>(null) }
        var sortMenu by remember { mutableStateOf(false) }
        val pendingLink by MainActivity.pendingLink
        val pendingName by MainActivity.pendingName

        LaunchedEffect(pendingLink) {
            if (pendingLink != null) showAdd = true
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(if (screen == Screen.Settings) "Settings" else "Qbit") },
                    navigationIcon = {
                        if (screen == Screen.Settings) {
                            IconButton(onClick = { screen = Screen.Downloads }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        }
                    },
                    actions = {
                        if (screen == Screen.Downloads) {
                            IconButton(onClick = { sortMenu = true }) {
                                Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort")
                            }
                            DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                SortMode.entries.forEach { mode ->
                                    DropdownMenuItem(
                                        text = { Text(mode.label()) },
                                        onClick = { vm.setSort(mode); sortMenu = false }
                                    )
                                }
                            }
                            IconButton(onClick = { showGrabUrl = true }) {
                                Icon(Icons.Filled.Link, contentDescription = "Grab links from page")
                            }
                            IconButton(onClick = { screen = Screen.Settings }) {
                                Icon(Icons.Filled.Settings, contentDescription = "Settings")
                            }
                        }
                    }
                )
            },
            floatingActionButton = {
                if (screen == Screen.Downloads) {
                    FloatingActionButton(onClick = { showAdd = true }) {
                        Icon(Icons.Filled.Add, contentDescription = "Add download")
                    }
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when (screen) {
                    Screen.Downloads -> DownloadsScreen(vm)
                    Screen.Settings -> SettingsScreen(vm)
                }
            }
        }

        if (showAdd) {
            AddDownloadDialog(
                initialUrl = pendingLink,
                initialName = pendingName,
                onAdd = { items ->
                    vm.addAll(items)
                    MainActivity.pendingLink.value = null
                    MainActivity.pendingName.value = null
                    showAdd = false
                },
                onDismiss = {
                    MainActivity.pendingLink.value = null
                    MainActivity.pendingName.value = null
                    showAdd = false
                }
            )
        }

        if (showGrabUrl) {
            GrabUrlDialog(
                onGrab = { url ->
                    showGrabUrl = false
                    grabPageUrl = url
                },
                onDismiss = { showGrabUrl = false }
            )
        }

        grabPageUrl?.let { page ->
            LinkGrabberDialog(
                pageUrl = page,
                vm = vm,
                onDismiss = { grabPageUrl = null }
            )
        }
    }
}

@Composable
private fun GrabUrlDialog(onGrab: (String) -> Unit, onDismiss: () -> Unit) {
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Grab links") },
        text = {
            Column {
                Text("Enter a page URL to extract its links.")
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Page URL") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onGrab(url.trim()) }, enabled = url.isNotBlank()) { Text("Grab") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun SortMode.label(): String = when (this) {
    SortMode.NEWEST -> "Newest first"
    SortMode.OLDEST -> "Oldest first"
    SortMode.NAME -> "Name"
    SortMode.SIZE -> "Size"
    SortMode.STATUS -> "Status"
}
