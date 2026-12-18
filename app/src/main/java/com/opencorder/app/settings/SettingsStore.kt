package com.opencorder.app.settings

import android.content.Context
import android.content.SharedPreferences
import com.opencorder.app.core.AudioSource
import com.opencorder.app.core.OrientationMode
import com.opencorder.app.core.QualityPreset
import com.opencorder.app.core.RecordingConfig
import com.opencorder.app.core.StorageKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSettings(
    val config: RecordingConfig = RecordingConfig(),
    val rootModeEnabled: Boolean = false,
    val storageKind: StorageKind = StorageKind.APP_LIBRARY,
    val sdTreeUri: String? = null,
    val sdTreeLabel: String? = null,
    val onboardingDone: Boolean = false
) {
    fun locationLabel(): String = when (storageKind) {
        StorageKind.APP_LIBRARY -> "App library (Movies/Opencorder)"
        StorageKind.SHARED_MOVIES -> "Shared Movies/Opencorder"
        StorageKind.SD_TREE -> sdTreeLabel?.let { "SD card: $it" } ?: "SD card folder"
    }

    /** Rough storage needed for one minute of recording, including a small container overhead. */
    fun estimatedBytesPerMinute(): Long {
        val video = config.effectiveVideoBitrate().toLong()
        val audio = if (config.audioSource == AudioSource.NONE) 0L else config.effectiveAudioBitrate().toLong()
        return (video + audio) / 8L * 60L
    }
}

/**
 * Lightweight settings store backed by SharedPreferences (no DataStore/Room dependency).
 * Updates are written synchronously on the calling thread and published through [settings].
 */
class SettingsStore private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun read(): AppSettings {
        val preset = QualityPreset.fromKey(prefs.getString(KEY_PRESET, null))
        val config = RecordingConfig(
            preset = preset,
            shortEdge = prefs.getInt(KEY_SHORT_EDGE, 720),
            fps = prefs.getInt(KEY_FPS, 30),
            videoBitrate = prefs.getInt(KEY_VIDEO_BITRATE, 4_000_000),
            audioSource = AudioSource.fromKey(prefs.getString(KEY_AUDIO_SOURCE, null)),
            audioBitrate = prefs.getInt(KEY_AUDIO_BITRATE, 128_000),
            orientation = OrientationMode.fromKey(prefs.getString(KEY_ORIENTATION, null))
        )
        return AppSettings(
            config = config,
            rootModeEnabled = prefs.getBoolean(KEY_ROOT_MODE, false),
            storageKind = StorageKind.fromKey(prefs.getString(KEY_STORAGE_KIND, null)),
            sdTreeUri = prefs.getString(KEY_SD_TREE_URI, null),
            sdTreeLabel = prefs.getString(KEY_SD_TREE_LABEL, null),
            onboardingDone = prefs.getBoolean(KEY_ONBOARDING_DONE, false)
        )
    }

    @Synchronized
    private fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        if (next == _settings.value) return
        write(next)
        _settings.value = next
    }

    private fun write(s: AppSettings) {
        prefs.edit().apply {
            putString(KEY_PRESET, s.config.preset.key)
            putInt(KEY_SHORT_EDGE, s.config.shortEdge)
            putInt(KEY_FPS, s.config.fps)
            putInt(KEY_VIDEO_BITRATE, s.config.videoBitrate)
            putString(KEY_AUDIO_SOURCE, s.config.audioSource.key)
            putInt(KEY_AUDIO_BITRATE, s.config.audioBitrate)
            putString(KEY_ORIENTATION, s.config.orientation.key)
            putBoolean(KEY_ROOT_MODE, s.rootModeEnabled)
            putString(KEY_STORAGE_KIND, s.storageKind.key)
            putString(KEY_SD_TREE_URI, s.sdTreeUri)
            putString(KEY_SD_TREE_LABEL, s.sdTreeLabel)
            putBoolean(KEY_ONBOARDING_DONE, s.onboardingDone)
        }.apply()
    }

    fun setConfig(config: RecordingConfig) = update { it.copy(config = config) }
    fun setPreset(preset: QualityPreset) = update {
        if (preset == QualityPreset.CUSTOM) it.copy(config = it.config.customized()) else it.copy(config = it.config.copy(preset = preset))
    }
    fun setRootModeEnabled(enabled: Boolean) = update { it.copy(rootModeEnabled = enabled) }
    fun setStorageKind(kind: StorageKind) = update { it.copy(storageKind = kind) }
    fun setSdTree(uri: String?, label: String?) = update { it.copy(sdTreeUri = uri, sdTreeLabel = label) }
    fun setOnboardingDone(done: Boolean) = update { it.copy(onboardingDone = done) }

    companion object {
        private const val PREFS_NAME = "opencorder_settings"
        private const val KEY_PRESET = "preset"
        private const val KEY_SHORT_EDGE = "short_edge"
        private const val KEY_FPS = "fps"
        private const val KEY_VIDEO_BITRATE = "video_bitrate"
        private const val KEY_AUDIO_SOURCE = "audio_source"
        private const val KEY_AUDIO_BITRATE = "audio_bitrate"
        private const val KEY_ORIENTATION = "orientation"
        private const val KEY_ROOT_MODE = "root_mode"
        private const val KEY_STORAGE_KIND = "storage_kind"
        private const val KEY_SD_TREE_URI = "sd_tree_uri"
        private const val KEY_SD_TREE_LABEL = "sd_tree_label"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"

        @Volatile
        private var instance: SettingsStore? = null

        fun get(context: Context): SettingsStore {
            return instance ?: synchronized(this) {
                instance ?: SettingsStore(context.applicationContext).also { instance = it }
            }
        }

        /** Test-only reset hook. */
        fun resetForTests() {
            synchronized(this) { instance = null }
        }
    }
}
