package com.opencorder.app.quicksettings

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.opencorder.app.MainActivity
import com.opencorder.app.recording.RecordingPhase
import com.opencorder.app.recording.RecordingService
import com.opencorder.app.recording.RecordingStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Quick Settings tile.
 *
 * Android requires per-session user consent for MediaProjection on Android 14+, and the
 * foreground recording service can only be started while the app is visible on Android
 * 15+. Therefore starting a recording from the tile opens Opencorder, which then shows
 * the system consent dialog and starts the service. If a recording is already running,
 * tapping the tile stops it directly. The tile never claims to be able to start a
 * recording silently.
 */
class OpencorderTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var listening = false
    private var stateJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        listening = true
        updateTile()
        stateJob?.cancel()
        stateJob = scope.launch {
            RecordingStateHolder.state.collect { updateTile() }
        }
    }

    override fun onStopListening() {
        listening = false
        stateJob?.cancel()
        stateJob = null
        super.onStopListening()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        val state = RecordingStateHolder.state.value
        when {
            state.phase == RecordingPhase.RECORDING || state.phase == RecordingPhase.PAUSED -> {
                RecordingService.stop(this)
                updateTile()
            }
            state.phase == RecordingPhase.PREPARING || state.phase == RecordingPhase.FINALIZING -> {
                // A session is already starting or saving; ignore the tap.
                updateTile()
            }
            else -> launchStartFlow()
        }
    }

    // The Intent overload is the only option before API 34; on API 34+ the PendingIntent overload is used.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun launchStartFlow() {
        val intent = Intent(this, MainActivity::class.java)
            .setAction(MainActivity.ACTION_START_RECORDING)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this, REQUEST_CODE, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun updateTile() {
        if (!listening) return
        val tile: Tile = qsTile ?: return
        val state = RecordingStateHolder.state.value
        val label: String
        val subtitle: String
        when (state.phase) {
            RecordingPhase.RECORDING -> {
                tile.state = Tile.STATE_ACTIVE
                label = "Opencorder recording"
                subtitle = "Tap to stop"
            }
            RecordingPhase.PAUSED -> {
                tile.state = Tile.STATE_ACTIVE
                label = "Opencorder paused"
                subtitle = "Tap to stop"
            }
            RecordingPhase.PREPARING -> {
                tile.state = Tile.STATE_UNAVAILABLE
                label = "Opencorder"
                subtitle = "Starting…"
            }
            RecordingPhase.FINALIZING -> {
                tile.state = Tile.STATE_UNAVAILABLE
                label = "Opencorder"
                subtitle = "Saving…"
            }
            else -> {
                tile.state = Tile.STATE_INACTIVE
                label = "Opencorder"
                subtitle = "Tap to start recording"
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.label = label
            tile.subtitle = subtitle
        }
        tile.contentDescription = "$label — $subtitle"
        @Suppress("DEPRECATION")
        tile.updateTile()
    }

    companion object {
        private const val REQUEST_CODE = 10
    }
}
