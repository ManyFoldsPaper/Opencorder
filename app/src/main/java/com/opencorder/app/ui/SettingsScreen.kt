package com.opencorder.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.opencorder.app.BuildConfig
import com.opencorder.app.audio.AudioCapture
import com.opencorder.app.core.AudioSource
import com.opencorder.app.core.ConfigOptions
import com.opencorder.app.core.OrientationMode
import com.opencorder.app.core.QualityPreset
import com.opencorder.app.core.RecordingConfig
import com.opencorder.app.core.StorageKind
import com.opencorder.app.settings.AppSettings
import com.opencorder.app.storage.StorageLocations

data class RootUiStatus(
    val checked: Boolean = false,
    val rootAvailable: Boolean = false,
    val rootDetail: String = "",
    val moduleInstalled: Boolean = false,
    val privilegedActive: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null
)

@Composable
fun SettingsScreen(
    settings: AppSettings,
    rootStatus: RootUiStatus,
    onConfigChange: (RecordingConfig) -> Unit,
    onRootModeChange: (Boolean) -> Unit,
    onStorageKindChange: (StorageKind) -> Unit,
    onSdTreePicked: (String, String) -> Unit,
    onSdTreeCleared: () -> Unit,
    onRootRefresh: () -> Unit,
    onRootInstall: () -> Unit,
    onRootRemove: () -> Unit,
    onResetStorage: () -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val config = settings.config
    val legacyPlatform = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
    val removables = remember { StorageLocations.removableVolumes(context) }
    val freeBytes = remember { StorageLocations.availableBytes(StorageLocations.stagingDir(context)) }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                onSdTreePicked(uri.toString(), treeLabel(context, uri))
            } catch (t: Throwable) {
                onMessage("Could not keep access to that folder: ${t.message ?: "permission denied"}")
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)
    ) {
        // ------------------------------------------------------------------ Recording
        item(key = "recording_header") { SectionTitle("Recording") }
        item(key = "recording_quality") {
            SettingsCard {
                val presetOptions = QualityPreset.entries.map { p ->
                    DropdownOption(
                        label = p.label,
                        note = when (p) {
                            QualityPreset.LOW -> "480p class · 24 fps · 2 Mbps"
                            QualityPreset.BALANCED -> "720p class · 30 fps · 4 Mbps"
                            QualityPreset.HIGH -> "1080p class · 30 fps · 8 Mbps"
                            QualityPreset.CUSTOM -> "Choose resolution, frame rate and bitrate below"
                        }
                    )
                }
                DropdownSetting(
                    label = "Quality preset",
                    selected = config.preset.label,
                    options = presetOptions,
                    onSelect = { index ->
                        val p = QualityPreset.entries[index]
                        onConfigChange(if (p == QualityPreset.CUSTOM) config.customized() else config.copy(preset = p))
                    }
                )
                if (config.preset == QualityPreset.CUSTOM) {
                    DropdownSetting(
                        label = "Resolution (short edge of the recorded frame)",
                        selected = "${config.effectiveShortEdge()}p class",
                        options = ConfigOptions.shortEdges.map { DropdownOption("${it}p class") },
                        onSelect = { index -> onConfigChange(config.copy(shortEdge = ConfigOptions.shortEdges[index])) }
                    )
                    DropdownSetting(
                        label = "Frame rate",
                        selected = "${config.effectiveFps()} fps",
                        options = ConfigOptions.fpsChoices.map { DropdownOption("$it fps") },
                        onSelect = { index -> onConfigChange(config.copy(fps = ConfigOptions.fpsChoices[index])) }
                    )
                    DropdownSetting(
                        label = "Video bitrate",
                        selected = ConfigOptions.bitrateLabel(config.effectiveVideoBitrate()),
                        options = ConfigOptions.videoBitrates.map { DropdownOption(ConfigOptions.bitrateLabel(it)) },
                        onSelect = { index -> onConfigChange(config.copy(videoBitrate = ConfigOptions.videoBitrates[index])) }
                    )
                } else {
                    val edge = if (config.preset == QualityPreset.LOW) 480 else if (config.preset == QualityPreset.HIGH) 1080 else 720
                    val fps = if (config.preset == QualityPreset.LOW) 24 else 30
                    val bitrate = when (config.preset) {
                        QualityPreset.LOW -> 2_000_000
                        QualityPreset.HIGH -> 8_000_000
                        else -> 4_000_000
                    }
                    val abitrate = if (config.preset == QualityPreset.LOW) 96_000 else 128_000
                    Text(
                        text = "Effective: ${edge}p class · $fps fps · ${ConfigOptions.bitrateLabel(bitrate)} video" +
                            (if (config.audioSource == AudioSource.NONE) "" else " · ${ConfigOptions.bitrateLabel(abitrate)} audio"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownSetting(
                    label = "Orientation",
                    selected = config.orientation.label,
                    options = OrientationMode.entries.map { DropdownOption(it.label) },
                    onSelect = { index -> onConfigChange(config.copy(orientation = OrientationMode.entries[index])) },
                    supporting = "The frame orientation is fixed when recording starts. Start a new recording after rotating the device."
                )
                Text(
                    text = "Video is encoded as H.264 in MP4 using a hardware encoder when one supports the chosen size; otherwise the next smaller supported size is used automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ------------------------------------------------------------------ Audio
        item(key = "audio_header") { SectionTitle("Audio") }
        item(key = "audio_card") {
            SettingsCard {
                val audioSources = buildList {
                    add(AudioSource.NONE to DropdownOption("No audio"))
                    add(AudioSource.MICROPHONE to DropdownOption("Microphone", note = "Needs microphone permission"))
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        add(AudioSource.INTERNAL to DropdownOption("Device audio (playback)", note = "Captures media/game audio that allows playback capture"))
                    } else {
                        add(AudioSource.INTERNAL to DropdownOption("Device audio (playback)", enabled = false, note = "Requires Android 10+ without root"))
                        add(
                            AudioSource.INTERNAL_ROOT to DropdownOption(
                                "Device audio via root helper (Android 8–9)",
                                enabled = settings.rootModeEnabled && rootStatus.privilegedActive,
                                note = if (rootStatus.privilegedActive) "Experimental — requires the active root helper" else "Enable root mode and activate the helper below first"
                            )
                        )
                    }
                }
                val selectedAudio = audioSources.firstOrNull { it.first == config.audioSource }?.second?.label ?: "Not available"
                DropdownSetting(
                    label = "Audio source",
                    selected = selectedAudio,
                    options = audioSources.map { it.second },
                    onSelect = { index -> onConfigChange(config.copy(audioSource = audioSources[index].first)) },
                    supporting = AudioCapture.describeAvailability(context, config.audioSource, settings.rootModeEnabled)
                )
                val currentAudioBitrate = config.effectiveAudioBitrate()
                DropdownSetting(
                    label = "Audio bitrate (AAC-LC, 44.1 kHz mono)",
                    selected = ConfigOptions.bitrateLabel(currentAudioBitrate),
                    options = ConfigOptions.audioBitrates.map { DropdownOption(ConfigOptions.bitrateLabel(it)) },
                    onSelect = { index ->
                        val chosen = ConfigOptions.audioBitrates[index]
                        if (config.preset == QualityPreset.CUSTOM) {
                            onConfigChange(config.copy(audioBitrate = chosen))
                        } else {
                            onConfigChange(config.customized().copy(audioBitrate = chosen))
                        }
                    },
                    supporting = "Changing the audio bitrate switches the quality preset to Custom."
                )
                Text(
                    text = "Device audio captures playback from apps that allow capture. Apps can opt out, and DRM-protected audio is never captured — the track is silent in that case. Microphone and device audio are separate sources; they are not mixed together.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ------------------------------------------------------------------ Storage
        item(key = "storage_header") { SectionTitle("Storage") }
        item(key = "storage_card") {
            SettingsCard {
                Text(
                    text = "Save recordings to",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium
                )
                StorageOptionRow(
                    title = "App library",
                    description = "Private to Opencorder in app storage (Movies/Opencorder). No storage permission required.",
                    selected = settings.storageKind == StorageKind.APP_LIBRARY,
                    enabled = true,
                    onSelect = { onStorageKindChange(StorageKind.APP_LIBRARY) }
                )
                StorageOptionRow(
                    title = "Shared Movies / gallery",
                    description = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        "Movies/Opencorder through MediaStore. Visible to gallery apps."
                    } else {
                        "Movies/Opencorder in shared storage. Android 8–9 asks for storage permission once."
                    },
                    selected = settings.storageKind == StorageKind.SHARED_MOVIES,
                    enabled = true,
                    onSelect = { onStorageKindChange(StorageKind.SHARED_MOVIES) }
                )
                StorageOptionRow(
                    title = "SD card folder",
                    description = if (settings.sdTreeUri == null) {
                        "Choose a folder on the removable SD card first."
                    } else {
                        "Saving to: ${settings.locationLabel()}"
                    },
                    selected = settings.storageKind == StorageKind.SD_TREE,
                    enabled = settings.sdTreeUri != null,
                    onSelect = { onStorageKindChange(StorageKind.SD_TREE) }
                )
                Text(
                    text = if (removables.isEmpty()) {
                        "No removable SD card detected."
                    } else {
                        "Removable storage detected: " + removables.joinToString { v ->
                            "${v.label}${if (v.mounted) "" else " (not mounted)"}"
                        } + ". Choose a folder on the card to use it."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickFolder.launch(null) }) {
                        Text(if (settings.sdTreeUri == null) "Choose SD card folder…" else "Change folder…")
                    }
                    if (settings.sdTreeUri != null) {
                        TextButton(onClick = onSdTreeCleared) { Text("Forget folder") }
                    }
                }
                KeyValueRow(label = "Free space for recording", value = StorageLocations.formatBytes(freeBytes))
                TextButton(onClick = onResetStorage) { Text("Reset storage to App library") }
                Text(
                    text = "Recordings are written to fast app-private storage while recording and moved to the selected destination when you stop. If the SD card is removed or its permission is revoked, the finished recording is kept safely in the app library and you are told about it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ------------------------------------------------------------------ Root mode
        item(key = "root_header") { SectionTitle("Root mode") }
        item(key = "root_card") {
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Enable root mode (optional)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                        Text(
                            text = "Normal recording never uses root. Root mode only unlocks the Android 8–9 device-audio helper.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = settings.rootModeEnabled, onCheckedChange = onRootModeChange)
                }
                if (settings.rootModeEnabled) {
                    if (!rootStatus.checked) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Checking root access…", style = MaterialTheme.typography.bodySmall)
                        }
                    } else {
                        KeyValueRow(label = "Root shell", value = if (rootStatus.rootAvailable) "Available" else "Not granted")
                        if (rootStatus.rootDetail.isNotBlank()) {
                            Text(rootStatus.rootDetail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        KeyValueRow(label = "Helper module", value = if (rootStatus.moduleInstalled) "Installed" else "Not installed")
                        KeyValueRow(label = "Running as system app", value = if (rootStatus.privilegedActive) "Yes" else "No")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = onRootRefresh, enabled = !rootStatus.busy) { Text("Re-check") }
                        if (legacyPlatform) {
                            Button(
                                onClick = onRootInstall,
                                enabled = !rootStatus.busy && rootStatus.checked && rootStatus.rootAvailable && !rootStatus.moduleInstalled
                            ) { Text("Install helper") }
                            if (rootStatus.moduleInstalled) {
                                OutlinedButton(onClick = onRootRemove, enabled = !rootStatus.busy) { Text("Remove helper") }
                            }
                        }
                    }
                    if (rootStatus.busy) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Working…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (!rootStatus.message.isNullOrBlank()) {
                        Text(rootStatus.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(
                        text = if (legacyPlatform) {
                            "The optional helper is a systemless Magisk/KernelSU module that places a copy of this app in /system/priv-app with a privapp-permissions allowlist entry for CAPTURE_AUDIO_OUTPUT (needed for device audio capture via REMOTE_SUBMIX on Android 8–9). It is experimental and must be verified on your device. Nothing in /system, the boot image or SELinux is modified; removing the module and rebooting restores the original state. After installing, reboot, then select the root audio source above."
                        } else {
                            "Android 10+ captures device audio natively with AudioPlaybackCapture, so the privileged helper is not needed on this device. Root mode does not add anything else on this version."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "Protected content policy: Opencorder respects Android's secure-window protections. DRM video, banking screens and other intentionally protected surfaces stay black or silent. Root mode is not a DRM bypass.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ------------------------------------------------------------------ Quick Settings
        item(key = "qs_header") { SectionTitle("Quick Settings tile") }
        item(key = "qs_card") {
            SettingsCard {
                Text(
                    text = "Opencorder adds a Quick Settings tile. Add it once from the Quick Settings edit screen: open Quick Settings, tap the edit (pencil) button, and drag “Opencorder” into the active tiles.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "When idle, tapping the tile opens Opencorder so Android can show its required screen-capture consent dialog. When a recording is running, tapping the tile stops it immediately. Android does not allow silent background capture, and Opencorder does not try to bypass that.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = {
                    // Some OEMs hide the Quick Settings panel intent; fall back to system Settings.
                    try {
                        context.startActivity(Intent("android.settings.QUICK_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Throwable) {
                        try {
                            context.startActivity(Intent(AndroidSettings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            onMessage("Open Quick Settings and tap Edit to add the Opencorder tile")
                        } catch (_: Throwable) {
                            onMessage("Could not open Quick Settings on this device")
                        }
                    }
                }) { Text("Open Quick Settings") }
            }
        }

        // ------------------------------------------------------------------ About
        item(key = "about_header") { SectionTitle("About Opencorder") }
        item(key = "about_card") {
            SettingsCard {
                KeyValueRow(label = "Version", value = "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")
                KeyValueRow(label = "License", value = "Apache License 2.0")
                KeyValueRow(label = "Audio / video", value = "AAC-LC + H.264 in MP4")
                Text(
                    text = "Opencorder is open source, has no internet permission, no advertisements, no analytics and no trackers. Recordings stay on this device unless you choose to share them.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Recording uses Android's MediaProjection API. A small recording indicator stays in the status bar while recording. Screen content from apps that set FLAG_SECURE is hidden by Android.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun StorageOptionRow(
    title: String,
    description: String,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onSelect, enabled = enabled)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun treeLabel(context: Context, uri: Uri): String {
    return try {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        val name = context.contentResolver.query(
            docUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        name?.takeIf { it.isNotBlank() } ?: DocumentsContract.getTreeDocumentId(uri).substringAfter(':', "SD card folder").ifEmpty { "SD card folder" }
    } catch (_: Throwable) {
        DocumentsContract.getTreeDocumentId(uri).substringAfter(':', "SD card folder").ifEmpty { "SD card folder" }
    }
}
