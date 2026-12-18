package com.opencorder.app.ui

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.opencorder.app.core.StorageKind
import com.opencorder.app.recordings.RecordingEntry
import com.opencorder.app.recordings.RecordingsRepository
import com.opencorder.app.recording.RecordingService
import com.opencorder.app.recording.RecordingStateHolder
import com.opencorder.app.root.RootManager
import com.opencorder.app.settings.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpencorderRoot(
    externalMessages: Flow<String>,
    onStartRecording: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { SettingsStore.get(context) }
    val settings by store.settings.collectAsStateWithLifecycle()
    val recordingState by RecordingStateHolder.state.collectAsStateWithLifecycle()
    val library by RecordingsRepository.entries.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }
    var deleteTarget by remember { mutableStateOf<RecordingEntry?>(null) }
    var renameTarget by remember { mutableStateOf<RecordingEntry?>(null) }

    val showMessage: (String) -> Unit = { message ->
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(Unit) {
        externalMessages.collect { msg -> showMessage(msg) }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            try { RecordingsRepository.load(context) } catch (_: Throwable) {}
        }
    }

    // ---- Root diagnostics (only probed when root mode is enabled) ----
    var rootStatus by remember { mutableStateOf(RootUiStatus()) }
    var rootRefreshKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(settings.rootModeEnabled, rootRefreshKey) {
        if (!settings.rootModeEnabled) {
            rootStatus = RootUiStatus(checked = true)
            return@LaunchedEffect
        }
        val previousMessage = rootStatus.message
        rootStatus = rootStatus.copy(checked = false, busy = true)
        rootStatus = withContext(Dispatchers.IO) { inspectRoot(context, previousMessage) }
    }

    suspend fun runRootAction(busyMessage: String, action: () -> RootManager.ShellResult) {
        rootStatus = rootStatus.copy(busy = true, message = busyMessage)
        val next = withContext(Dispatchers.IO) {
            val result = action()
            val text = result.output.trim().ifEmpty { "exit code ${result.exitCode}" }
            inspectRoot(context, text).copy(busy = false)
        }
        rootStatus = next
    }

    // ---- Library actions ----
    val onPlay: (RecordingEntry) -> Unit = { entry ->
        try {
            val uri = RecordingsRepository.shareableUri(context, entry)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "video/mp4")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Throwable) {
            showMessage("No app on this device can play this video")
        }
    }
    val onShare: (RecordingEntry) -> Unit = { entry ->
        try {
            val uri = RecordingsRepository.shareableUri(context, entry)
            val send = Intent(Intent.ACTION_SEND)
                .setType("video/mp4")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(send, "Share ${entry.name}"))
        } catch (_: Throwable) {
            showMessage("Could not open the share sheet")
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = when (tab) {
                            0 -> "Opencorder"
                            1 -> "Recordings"
                            else -> "Settings"
                        }
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.Rounded.Home, contentDescription = null) },
                    label = { Text("Record") }
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Icon(Icons.Rounded.VideoLibrary, contentDescription = null) },
                    label = { Text("Library") }
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                    label = { Text("Settings") }
                )
            }
        }
    ) { innerPadding ->
        when (tab) {
            0 -> HomeScreen(
                state = recordingState,
                settings = settings,
                latest = library.firstOrNull(),
                onStart = onStartRecording,
                onPause = { RecordingService.pause(context) },
                onResumeRecording = { RecordingService.resume(context) },
                onStop = { RecordingService.stop(context) },
                onOpenLibrary = { tab = 1 },
                onPlayEntry = onPlay,
                modifier = Modifier.padding(innerPadding)
            )
            1 -> LibraryScreen(
                entries = library,
                onPlay = onPlay,
                onShare = onShare,
                onRename = { renameTarget = it },
                onDelete = { deleteTarget = it },
                onRefresh = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            try { RecordingsRepository.load(context) } catch (_: Throwable) {}
                        }
                        showMessage("Library refreshed")
                    }
                },
                modifier = Modifier.padding(innerPadding)
            )
            else -> SettingsScreen(
                settings = settings,
                rootStatus = rootStatus,
                onConfigChange = { store.setConfig(it) },
                onRootModeChange = { enabled ->
                    store.setRootModeEnabled(enabled)
                    if (!enabled && store.settings.value.config.audioSource == com.opencorder.app.core.AudioSource.INTERNAL_ROOT) {
                        store.setConfig(store.settings.value.config.copy(audioSource = com.opencorder.app.core.AudioSource.NONE))
                    }
                },
                onStorageKindChange = { kind ->
                    if (kind == StorageKind.SD_TREE && store.settings.value.sdTreeUri == null) {
                        showMessage("Choose an SD card folder first")
                    } else {
                        store.setStorageKind(kind)
                    }
                },
                onSdTreePicked = { uri, label ->
                    store.setSdTree(uri, label)
                    store.setStorageKind(StorageKind.SD_TREE)
                    showMessage("SD card folder selected")
                },
                onSdTreeCleared = {
                    store.setSdTree(null, null)
                    if (store.settings.value.storageKind == StorageKind.SD_TREE) store.setStorageKind(StorageKind.APP_LIBRARY)
                    showMessage("SD card folder forgotten")
                },
                onRootRefresh = { rootRefreshKey++ },
                onRootInstall = {
                    scope.launch {
                        runRootAction("Installing helper module…") { RootManager.installPrivilegedAudioModule(context) }
                    }
                },
                onRootRemove = {
                    scope.launch {
                        runRootAction("Removing helper module…") { RootManager.removePrivilegedAudioModule() }
                    }
                },
                onResetStorage = {
                    store.setStorageKind(StorageKind.APP_LIBRARY)
                    store.setSdTree(null, null)
                    showMessage("Storage reset to App library")
                },
                onMessage = showMessage,
                modifier = Modifier.padding(innerPadding)
            )
        }
    }

    // ---- Rename dialog ----
    val renameEntry = renameTarget
    if (renameEntry != null) {
        var nameInput by remember(renameEntry.id) { mutableStateOf(renameEntry.name.removeSuffix(".mp4")) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename recording") },
            text = {
                Column {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        singleLine = true,
                        label = { Text("File name") },
                        supportingText = { Text(".mp4 is added automatically") }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = renameEntry
                        val newName = nameInput
                        renameTarget = null
                        if (newName.isBlank()) {
                            showMessage("Name cannot be empty")
                        } else {
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    RecordingsRepository.rename(context, target, newName)
                                }
                                showMessage(if (result != null) "Renamed to ${result.name}" else "Could not rename this recording")
                            }
                        }
                    }
                ) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }

    // ---- Delete confirmation dialog ----
    val deleteEntry = deleteTarget
    if (deleteEntry != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete recording?") },
            text = { Text("“${deleteEntry.name}” will be permanently deleted from ${deleteEntry.locationKind.label}. This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = deleteEntry
                        deleteTarget = null
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { RecordingsRepository.delete(context, target) }
                            showMessage(if (ok) "Recording deleted" else "Could not delete the recording file")
                        }
                    }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}

private fun inspectRoot(context: android.content.Context, message: String?): RootUiStatus {
    val root = RootManager.checkRoot()
    val module = if (root.available) RootManager.isModuleInstalled(true) else false
    return RootUiStatus(
        checked = true,
        rootAvailable = root.available,
        rootDetail = root.detail,
        moduleInstalled = module,
        privilegedActive = RootManager.isRunningAsSystemApp(context),
        busy = false,
        message = message
    )
}
