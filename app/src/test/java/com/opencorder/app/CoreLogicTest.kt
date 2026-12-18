package com.opencorder.app

import com.opencorder.app.core.AudioSource
import com.opencorder.app.core.ConfigOptions
import com.opencorder.app.core.OrientationMode
import com.opencorder.app.core.QualityPreset
import com.opencorder.app.core.RecordingConfig
import com.opencorder.app.core.StorageKind
import com.opencorder.app.recording.EncoderSelector
import com.opencorder.app.recording.RecordingPhase
import com.opencorder.app.recording.RecordingUiState
import com.opencorder.app.settings.AppSettings
import com.opencorder.app.storage.RecordingPublisher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CoreLogicTest {

    // ---------------------------------------------------------------- presets / config

    @Test
    fun `presets resolve to their documented effective values`() {
        val low = RecordingConfig(preset = QualityPreset.LOW)
        assertEquals(480, low.effectiveShortEdge())
        assertEquals(24, low.effectiveFps())
        assertEquals(2_000_000, low.effectiveVideoBitrate())
        assertEquals(96_000, low.effectiveAudioBitrate())

        val balanced = RecordingConfig(preset = QualityPreset.BALANCED)
        assertEquals(720, balanced.effectiveShortEdge())
        assertEquals(30, balanced.effectiveFps())
        assertEquals(4_000_000, balanced.effectiveVideoBitrate())

        val high = RecordingConfig(preset = QualityPreset.HIGH)
        assertEquals(1080, high.effectiveShortEdge())
        assertEquals(30, high.effectiveFps())
        assertEquals(8_000_000, high.effectiveVideoBitrate())
    }

    @Test
    fun `custom config clamps out-of-range values`() {
        val custom = RecordingConfig(preset = QualityPreset.CUSTOM, shortEdge = 99999, fps = 500, videoBitrate = 1, audioBitrate = 1)
        assertEquals(2160, custom.effectiveShortEdge())
        assertEquals(60, custom.effectiveFps())
        assertEquals(500_000, custom.effectiveVideoBitrate())
        assertEquals(64_000, custom.effectiveAudioBitrate())

        val tiny = RecordingConfig(preset = QualityPreset.CUSTOM, shortEdge = 1, fps = 1, videoBitrate = 999_999_999, audioBitrate = 999_999_999)
        assertEquals(240, tiny.effectiveShortEdge())
        assertEquals(15, tiny.effectiveFps())
        assertEquals(50_000_000, tiny.effectiveVideoBitrate())
        assertEquals(320_000, tiny.effectiveAudioBitrate())
    }

    @Test
    fun `customized keeps the effective values of the current preset`() {
        val fromHigh = RecordingConfig(preset = QualityPreset.HIGH).customized()
        assertEquals(QualityPreset.CUSTOM, fromHigh.preset)
        assertEquals(1080, fromHigh.shortEdge)
        assertEquals(30, fromHigh.fps)
        assertEquals(8_000_000, fromHigh.videoBitrate)
        assertEquals(128_000, fromHigh.audioBitrate)
        // Effective values stay identical after switching to custom.
        assertEquals(1080, fromHigh.effectiveShortEdge())
        assertEquals(8_000_000, fromHigh.effectiveVideoBitrate())
    }

    @Test
    fun `enum parsing falls back safely on unknown values`() {
        assertEquals(QualityPreset.BALANCED, QualityPreset.fromKey(null))
        assertEquals(QualityPreset.BALANCED, QualityPreset.fromKey("nonsense"))
        assertEquals(QualityPreset.HIGH, QualityPreset.fromKey("high"))
        assertEquals(AudioSource.NONE, AudioSource.fromKey("bogus"))
        assertEquals(AudioSource.MICROPHONE, AudioSource.fromKey("mic"))
        assertEquals(OrientationMode.AUTO, OrientationMode.fromKey(null))
        assertEquals(StorageKind.APP_LIBRARY, StorageKind.fromKey("unknown"))
        assertEquals(StorageKind.SD_TREE, StorageKind.fromKey("sd_tree"))
    }

    @Test
    fun `bitrate labels are human readable`() {
        assertEquals("2 Mbps", ConfigOptions.bitrateLabel(2_000_000))
        assertEquals("4 Mbps", ConfigOptions.bitrateLabel(4_000_000))
        assertEquals("128 kbps", ConfigOptions.bitrateLabel(128_000))
        assertEquals("96 kbps", ConfigOptions.bitrateLabel(96_000))
    }

    // ---------------------------------------------------------------- storage estimate

    @Test
    fun `estimated bytes per minute includes audio only when enabled`() {
        val silent = AppSettings(config = RecordingConfig(preset = QualityPreset.BALANCED, audioSource = AudioSource.NONE))
        assertEquals(30_000_000L, silent.estimatedBytesPerMinute())

        val withMic = AppSettings(config = RecordingConfig(preset = QualityPreset.BALANCED, audioSource = AudioSource.MICROPHONE))
        // (4,000,000 + 128,000) / 8 * 60
        assertEquals(30_960_000L, withMic.estimatedBytesPerMinute())
    }

    @Test
    fun `location labels describe the destination`() {
        assertEquals("App library (Movies/Opencorder)", AppSettings(storageKind = StorageKind.APP_LIBRARY).locationLabel())
        assertEquals("Shared Movies/Opencorder", AppSettings(storageKind = StorageKind.SHARED_MOVIES).locationLabel())
        assertEquals("SD card: Videos", AppSettings(storageKind = StorageKind.SD_TREE, sdTreeLabel = "Videos").locationLabel())
        assertEquals("SD card folder", AppSettings(storageKind = StorageKind.SD_TREE, sdTreeLabel = null).locationLabel())
    }

    // ---------------------------------------------------------------- encoder heuristics

    @Test
    fun `software codec names are not classified as hardware`() {
        assertFalse(EncoderSelector.isLikelyHardwareName("OMX.google.h264.encoder"))
        assertFalse(EncoderSelector.isLikelyHardwareName("c2.android.avc.encoder"))
        assertFalse(EncoderSelector.isLikelyHardwareName("OMX.sec.avc.sw.encoder"))
        assertFalse(EncoderSelector.isLikelyHardwareName("OMX.Soft.avc.sw"))
    }

    @Test
    fun `vendor codec names are classified as hardware`() {
        assertTrue(EncoderSelector.isLikelyHardwareName("OMX.qcom.video.encoder.avc"))
        assertTrue(EncoderSelector.isLikelyHardwareName("OMX.MTK.VIDEO.ENCODER.AVC"))
        assertTrue(EncoderSelector.isLikelyHardwareName("c2.qti.avc.encoder"))
        assertTrue(EncoderSelector.isLikelyHardwareName("c2.exynos.h264.encoder"))
    }

    // ---------------------------------------------------------------- recording state

    @Test
    fun `elapsed time only advances while recording`() {
        val recording = RecordingUiState(phase = RecordingPhase.RECORDING, startedAtRealtimeMs = 1000, elapsedBeforePauseMs = 5000)
        assertEquals(9000L, recording.elapsedMs(nowRealtimeMs = 5000))
        val paused = recording.copy(phase = RecordingPhase.PAUSED, elapsedBeforePauseMs = 9000, startedAtRealtimeMs = 0)
        assertEquals(9000L, paused.elapsedMs(nowRealtimeMs = 50_000))
        val idle = RecordingUiState()
        assertEquals(0L, idle.elapsedMs(nowRealtimeMs = 50_000))
    }

    @Test
    fun `active phases are reported correctly`() {
        assertTrue(RecordingUiState(phase = RecordingPhase.PREPARING).isActive)
        assertTrue(RecordingUiState(phase = RecordingPhase.RECORDING).isActive)
        assertTrue(RecordingUiState(phase = RecordingPhase.PAUSED).isActive)
        assertTrue(RecordingUiState(phase = RecordingPhase.FINALIZING).isActive)
        assertFalse(RecordingUiState(phase = RecordingPhase.IDLE).isActive)
        assertFalse(RecordingUiState(phase = RecordingPhase.ERROR).isActive)
        assertTrue(RecordingUiState(phase = RecordingPhase.PAUSED).isRecordingOrPaused)
        assertFalse(RecordingUiState(phase = RecordingPhase.FINALIZING).isRecordingOrPaused)
    }

    // ---------------------------------------------------------------- file naming

    @Test
    fun `file names are sanitised and get an mp4 extension`() {
        assertEquals("holiday.mp4", RecordingPublisher.ensureMp4("holiday"))
        assertEquals("holiday.mp4", RecordingPublisher.ensureMp4("holiday.mp4"))
        assertEquals("a_b_c.mp4", RecordingPublisher.ensureMp4("a/b:c"))
        assertEquals("trailing.mp4", RecordingPublisher.ensureMp4("trailing..."))
        assertEquals("Opencorder_recording.mp4", RecordingPublisher.ensureMp4("   "))
        assertEquals("___.mp4", RecordingPublisher.ensureMp4("///"))
        assertFalse(RecordingPublisher.ensureMp4("a:b").contains(':'))
    }

    @Test
    fun `unique file names avoid overwriting existing files`() {
        val dir: File = Files.createTempDirectory("opencorder-test").toFile()
        try {
            val first = File(dir, "rec.mp4").apply { writeText("a") }
            assertNotNull(first)
            assertEquals("fresh.mp4", RecordingPublisher.uniqueFileName(dir, "fresh.mp4"))
            assertEquals("rec_2.mp4", RecordingPublisher.uniqueFileName(dir, "rec.mp4"))
            File(dir, "rec_2.mp4").writeText("b")
            assertEquals("rec_3.mp4", RecordingPublisher.uniqueFileName(dir, "rec.mp4"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `multiplication of source audio bitrate uses effective values for custom configs`() {
        val cfg = RecordingConfig(
            preset = QualityPreset.CUSTOM, shortEdge = 720, fps = 30, videoBitrate = 6_000_000,
            audioSource = AudioSource.MICROPHONE, audioBitrate = 192_000
        )
        val settings = AppSettings(config = cfg)
        assertEquals((6_000_000L + 192_000L) / 8L * 60L, settings.estimatedBytesPerMinute())
    }
}
