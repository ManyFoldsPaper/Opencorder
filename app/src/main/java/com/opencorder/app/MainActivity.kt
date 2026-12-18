package com.opencorder.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import com.opencorder.app.core.AudioSource
import com.opencorder.app.core.StorageKind
import com.opencorder.app.recording.RecordingService
import com.opencorder.app.recording.RecordingStateHolder
import com.opencorder.app.settings.SettingsStore
import com.opencorder.app.storage.StorageLocations
import com.opencorder.app.ui.OpencorderRoot
import com.opencorder.app.ui.OpencorderTheme
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * Single activity. Owns the permission request and MediaProjection consent flows because
 * both require a visible activity; the actual recording runs in [RecordingService].
 */
class MainActivity : ComponentActivity() {

    private val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private var pendingAutoStart = false
    private var pendingAfterPermissions = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        if (!pendingAfterPermissions) return@registerForActivityResult
        pendingAfterPermissions = false
        val settings = SettingsStore.get(this).settings.value
        val missing = ArrayList<String>()
        if (settings.config.audioSource != AudioSource.NONE &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            missing += "microphone"
        }
        if (settings.storageKind == StorageKind.SHARED_MOVIES && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            missing += "storage"
        }
        if (missing.isNotEmpty()) {
            emit(
                "Permission needed for ${missing.joinToString(" and ")}. Grant it in system settings or choose a different audio source or storage location in Settings."
            )
        } else {
            launchConsent()
        }
    }

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            if (RecordingStateHolder.state.value.isActive) {
                emit("A recording is already in progress.")
                return@registerForActivityResult
            }
            try {
                RecordingService.start(applicationContext, result.resultCode, data)
            } catch (t: Throwable) {
                emit("Could not start the recorder service: ${t.message ?: "unknown error"}")
            }
        } else {
            emit("Screen capture permission was not granted.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        setContent {
            OpencorderTheme {
                OpencorderRoot(
                    externalMessages = messages,
                    onStartRecording = { initiateRecording() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) maybeAutoStart()
    }

    override fun onResume() {
        super.onResume()
        maybeAutoStart()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == ACTION_START_RECORDING) {
            pendingAutoStart = true
        }
    }

    private fun maybeAutoStart() {
        if (!pendingAutoStart) return
        pendingAutoStart = false
        if (RecordingStateHolder.state.value.isActive) {
            emit("A recording is already in progress.")
        } else {
            initiateRecording()
        }
    }

    /** Entry point for the record button and for the tile's launch request. */
    private fun initiateRecording() {
        if (RecordingStateHolder.state.value.isActive) return
        val settings = SettingsStore.get(this).settings.value

        // Refuse to start when the recording volume cannot hold at least one minute plus headroom.
        val free = StorageLocations.availableBytes(StorageLocations.stagingDir(this))
        val required = maxOf(MIN_FREE_BYTES, settings.estimatedBytesPerMinute())
        if (free in 0 until required) {
            emit(
                "Not enough free storage to record safely: ${StorageLocations.formatBytes(free)} available, " +
                    "at least ${StorageLocations.formatBytes(required)} needed. Free up space and try again."
            )
            return
        }

        val needed = ArrayList<String>()
        if (settings.config.audioSource != AudioSource.NONE &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.RECORD_AUDIO
        }
        if (settings.storageKind == StorageKind.SHARED_MOVIES && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.WRITE_EXTERNAL_STORAGE
        }
        // Optional: asked together with other permissions, but denial does not block recording.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }
        if (needed.isNotEmpty()) {
            pendingAfterPermissions = true
            permissionLauncher.launch(needed.toTypedArray())
            return
        }
        launchConsent()
    }

    private fun launchConsent() {
        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            if (manager == null) {
                emit("Screen capture is not available on this device.")
                return
            }
            projectionLauncher.launch(manager.createScreenCaptureIntent())
        } catch (t: Throwable) {
            emit("Could not open the screen capture dialog: ${t.message ?: "unknown error"}")
        }
    }

    private fun emit(message: String) {
        messages.tryEmit(message)
    }

    companion object {
        const val ACTION_START_RECORDING = "com.opencorder.app.action.QUICK_START"
        private const val MIN_FREE_BYTES = 150L * 1024 * 1024
    }
}
