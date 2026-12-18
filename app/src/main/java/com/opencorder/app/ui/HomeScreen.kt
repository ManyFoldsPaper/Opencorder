package com.opencorder.app.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.opencorder.app.core.ConfigOptions
import com.opencorder.app.core.RecordingConfig
import com.opencorder.app.audio.AudioCapture
import com.opencorder.app.recordings.RecordingEntry
import com.opencorder.app.recording.RecordingPhase
import com.opencorder.app.recording.RecordingUiState
import com.opencorder.app.settings.AppSettings
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    state: RecordingUiState,
    settings: AppSettings,
    latest: RecordingEntry?,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResumeRecording: () -> Unit,
    onStop: () -> Unit,
    onOpenLibrary: () -> Unit,
    onPlayEntry: (RecordingEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    var nowMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(state.phase, state.startedAtRealtimeMs) {
        nowMs = SystemClock.elapsedRealtime()
        while (state.phase == RecordingPhase.RECORDING) {
            delay(250)
            nowMs = SystemClock.elapsedRealtime()
        }
    }
    val elapsedMs = state.elapsedMs(nowMs)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        StatusCard(state = state, settings = settings, elapsedMs = elapsedMs)

        Spacer(Modifier.height(24.dp))

        when (state.phase) {
            RecordingPhase.PREPARING, RecordingPhase.FINALIZING -> {
                CircularProgressIndicator(modifier = Modifier.size(56.dp), strokeWidth = 4.dp)
                Spacer(Modifier.height(12.dp))
                Text(
                    text = if (state.phase == RecordingPhase.PREPARING) "Starting recorder…" else "Saving recording…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            RecordingPhase.RECORDING, RecordingPhase.PAUSED -> {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedIconButton(
                        onClick = { if (state.phase == RecordingPhase.PAUSED) onResumeRecording() else onPause() },
                        modifier = Modifier.size(72.dp),
                        shape = CircleShape
                    ) {
                        Icon(
                            imageVector = if (state.phase == RecordingPhase.PAUSED) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = if (state.phase == RecordingPhase.PAUSED) "Resume recording" else "Pause recording",
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    FilledIconButton(
                        onClick = onStop,
                        modifier = Modifier.size(92.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = "Stop recording",
                            modifier = Modifier.size(40.dp)
                        )
                    }
                }
            }
            else -> {
                FilledIconButton(
                    onClick = onStart,
                    modifier = Modifier.size(104.dp),
                    shape = CircleShape
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Videocam,
                        contentDescription = "Start recording",
                        modifier = Modifier.size(46.dp)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Tap to record. Android asks for screen capture permission each time.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }

        Spacer(Modifier.height(28.dp))

        if (latest != null) {
            Text(
                text = "Latest recording",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, bottom = 8.dp)
            )
            ElevatedCard(
                onClick = { onPlayEntry(latest) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VideoThumbnail(entry = latest, modifier = Modifier.size(width = 104.dp, height = 60.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = latest.name,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${formatDuration(latest.durationMs)} · ${latest.width}×${latest.height} · ${com.opencorder.app.storage.StorageLocations.formatBytes(latest.sizeBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onOpenLibrary, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Open recordings library")
            }
        } else {
            Text(
                text = "No recordings yet. Finished recordings appear here and in the library.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }
    }
}

@Composable
private fun StatusCard(state: RecordingUiState, settings: AppSettings, elapsedMs: Long) {
    val config = settings.config
    val title = when (state.phase) {
        RecordingPhase.IDLE -> "Ready to record"
        RecordingPhase.PREPARING -> "Preparing"
        RecordingPhase.RECORDING -> "Recording"
        RecordingPhase.PAUSED -> "Paused"
        RecordingPhase.FINALIZING -> "Saving"
        RecordingPhase.ERROR -> "Recording error"
    }
    val active = state.isActive
    val spec = if (active && state.width > 0) {
        "${state.width}×${state.height} · ${state.fps} fps · ${ConfigOptions.bitrateLabel(state.videoBitrate)}"
    } else {
        "${config.preset.label} preset · ${config.effectiveShortEdge()}p class · ${config.effectiveFps()} fps · ${ConfigOptions.bitrateLabel(config.effectiveVideoBitrate())}"
    }
    val audioText = when {
        active -> state.audioLabel
        config.audioSource == com.opencorder.app.core.AudioSource.NONE -> "No audio"
        else -> {
            val unavailable = AudioCapture.describeAvailability(
                androidx.compose.ui.platform.LocalContext.current, config.audioSource, settings.rootModeEnabled
            )
            if (unavailable == null) config.audioSource.label else "No audio (selected source unavailable)"
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = if (state.phase == RecordingPhase.RECORDING) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = formatDuration(elapsedMs),
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.Bold,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = spec,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Audio: $audioText",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Save to: ${settings.locationLabel()}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (!state.message.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (state.phase == RecordingPhase.ERROR) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.phase == RecordingPhase.ERROR) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}
