package com.opencorder.app.core

/**
 * Quality presets. The resolution is expressed as the target short edge in pixels; the
 * long edge follows the device aspect ratio (for example 720p on a 20:9 phone is 720x1600).
 * Bitrates are video bitrates in bits per second.
 */
enum class QualityPreset(
    val key: String,
    val label: String,
    val shortEdge: Int,
    val fps: Int,
    val videoBitrate: Int,
    val audioBitrate: Int
) {
    LOW("low", "Low", 480, 24, 2_000_000, 96_000),
    BALANCED("balanced", "Balanced", 720, 30, 4_000_000, 128_000),
    HIGH("high", "High", 1080, 30, 8_000_000, 128_000),
    CUSTOM("custom", "Custom", 720, 30, 4_000_000, 128_000);

    companion object {
        fun fromKey(key: String?): QualityPreset = entries.firstOrNull { it.key == key } ?: BALANCED
    }
}

enum class AudioSource(val key: String, val label: String, val shortLabel: String) {
    NONE("none", "No audio", "No audio"),
    MICROPHONE("mic", "Microphone", "Microphone"),
    INTERNAL("internal", "Device audio (Android 10+)", "Device audio"),
    INTERNAL_ROOT("internal_root", "Device audio (root helper, Android 8–9)", "Device audio (root)");

    companion object {
        fun fromKey(key: String?): AudioSource = entries.firstOrNull { it.key == key } ?: NONE
    }
}

enum class OrientationMode(val key: String, val label: String) {
    AUTO("auto", "Auto (orientation at start)"),
    PORTRAIT("portrait", "Portrait"),
    LANDSCAPE("landscape", "Landscape");

    companion object {
        fun fromKey(key: String?): OrientationMode = entries.firstOrNull { it.key == key } ?: AUTO
    }
}

enum class StorageKind(val key: String, val label: String) {
    APP_LIBRARY("app_library", "App library"),
    SHARED_MOVIES("shared_movies", "Shared Movies / gallery"),
    SD_TREE("sd_tree", "SD card folder");

    companion object {
        fun fromKey(key: String?): StorageKind = entries.firstOrNull { it.key == key } ?: APP_LIBRARY
    }
}

/** User-configurable recording configuration persisted in settings. */
data class RecordingConfig(
    val preset: QualityPreset = QualityPreset.BALANCED,
    val shortEdge: Int = 720,
    val fps: Int = 30,
    val videoBitrate: Int = 4_000_000,
    val audioSource: AudioSource = AudioSource.NONE,
    val audioBitrate: Int = 128_000,
    val orientation: OrientationMode = OrientationMode.AUTO
) {
    /**
     * Effective values: presets override the numeric fields; CUSTOM uses the stored
     * custom values clamped to supported ranges.
     */
    fun effectiveShortEdge(): Int = if (preset == QualityPreset.CUSTOM) shortEdge.coerceIn(240, 2160) else preset.shortEdge
    fun effectiveFps(): Int = if (preset == QualityPreset.CUSTOM) fps.coerceIn(15, 60) else preset.fps
    fun effectiveVideoBitrate(): Int =
        if (preset == QualityPreset.CUSTOM) videoBitrate.coerceIn(500_000, 50_000_000) else preset.videoBitrate
    fun effectiveAudioBitrate(): Int =
        if (preset == QualityPreset.CUSTOM) audioBitrate.coerceIn(64_000, 320_000) else preset.audioBitrate

    /** Returns a copy switched to CUSTOM that starts from the current effective values. */
    fun customized(): RecordingConfig = copy(
        preset = QualityPreset.CUSTOM,
        shortEdge = effectiveShortEdge(),
        fps = effectiveFps(),
        videoBitrate = effectiveVideoBitrate(),
        audioBitrate = effectiveAudioBitrate()
    )
}

/** Fully resolved values that are handed to the recording engine. */
data class ResolvedRecordingConfig(
    val width: Int,
    val height: Int,
    val fps: Int,
    val videoBitrate: Int,
    val audioSource: AudioSource,
    val audioBitrate: Int
)

object ConfigOptions {
    val shortEdges = listOf(480, 720, 1080, 1440)
    val fpsChoices = listOf(24, 30, 60)
    val videoBitrates = listOf(
        2_000_000, 4_000_000, 6_000_000, 8_000_000, 12_000_000, 16_000_000, 24_000_000
    )
    val audioBitrates = listOf(96_000, 128_000, 192_000, 256_000)

    fun bitrateLabel(bps: Int): String =
        if (bps >= 1_000_000) {
            val mbps = bps / 1_000_000.0
            if (mbps == mbps.toInt().toDouble()) "${mbps.toInt()} Mbps" else String.format(java.util.Locale.US, "%.1f Mbps", mbps)
        } else {
            "${bps / 1000} kbps"
        }

    fun resolutionLabel(shortEdge: Int, fullLabel: Boolean = false): String =
        if (fullLabel) "${shortEdge}p class" else "${shortEdge}p"
}
