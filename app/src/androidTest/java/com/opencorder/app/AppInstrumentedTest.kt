package com.opencorder.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.opencorder.app.core.QualityPreset
import com.opencorder.app.core.StorageKind
import com.opencorder.app.recording.RecordingPhase
import com.opencorder.app.recording.RecordingStateHolder
import com.opencorder.app.recording.RecordingUiState
import com.opencorder.app.settings.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented checks that run on a device or emulator (`./gradlew connectedDebugAndroidTest`).
 * The recording pipeline itself (MediaProjection consent, encoders, SD card, root) must be
 * verified manually on hardware; see TESTING.md for the device test checklist.
 */
@RunWith(AndroidJUnit4::class)
class AppInstrumentedTest {

    @Test
    fun settingsStorePersistsValues() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore.get(context)
        val original = store.settings.value
        try {
            store.setPreset(QualityPreset.HIGH)
            assertEquals(QualityPreset.HIGH, store.settings.value.config.preset)

            store.setRootModeEnabled(true)
            assertTrue(store.settings.value.rootModeEnabled)

            store.setSdTree("content://example/tree/sd", "Videos")
            assertEquals("content://example/tree/sd", store.settings.value.sdTreeUri)
            assertEquals("Videos", store.settings.value.sdTreeLabel)

            store.setStorageKind(StorageKind.SD_TREE)
            assertEquals(StorageKind.SD_TREE, store.settings.value.storageKind)
        } finally {
            store.setConfig(original.config)
            store.setRootModeEnabled(original.rootModeEnabled)
            store.setStorageKind(original.storageKind)
            store.setSdTree(original.sdTreeUri, original.sdTreeLabel)
        }
    }

    @Test
    fun manifestRequestsOnlyRecordingPermissions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        val permissions = info.requestedPermissions?.toList() ?: emptyList()
        assertFalse("Opencorder must not request INTERNET", permissions.contains(Manifest.permission.INTERNET))
        assertFalse(permissions.contains(Manifest.permission.ACCESS_NETWORK_STATE))
        assertFalse(permissions.contains(Manifest.permission.READ_EXTERNAL_STORAGE))
        assertTrue(permissions.contains(Manifest.permission.RECORD_AUDIO))
        assertTrue(permissions.contains(Manifest.permission.FOREGROUND_SERVICE))
        assertTrue(permissions.contains(Manifest.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION))
    }

    @Test
    fun recordingStateTracksActivePhases() {
        try {
            RecordingStateHolder.set(RecordingUiState(phase = RecordingPhase.RECORDING, startedAtRealtimeMs = 0, elapsedBeforePauseMs = 1000))
            val state = RecordingStateHolder.state.value
            assertTrue(state.isActive)
            assertTrue(state.isRecordingOrPaused)
            RecordingStateHolder.set(RecordingUiState(phase = RecordingPhase.IDLE))
            assertFalse(RecordingStateHolder.state.value.isActive)
        } finally {
            RecordingStateHolder.reset()
        }
    }
}
