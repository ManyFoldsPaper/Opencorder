package com.opencorder.app.recording

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class RecordingPhase {
    IDLE, PREPARING, RECORDING, PAUSED, FINALIZING, ERROR
}

data class RecordingUiState(
    val phase: RecordingPhase = RecordingPhase.IDLE,
    /** SystemClock.elapsedRealtime() when the current active segment started. */
    val startedAtRealtimeMs: Long = 0L,
    /** Elapsed recording time accumulated before the current segment. */
    val elapsedBeforePauseMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Int = 0,
    val videoBitrate: Int = 0,
    val audioLabel: String = "",
    val fileName: String = "",
    val message: String? = null,
    val savedEntryId: String? = null
) {
    /** True while a session owns the recorder (including preparing and saving). */
    val isActive: Boolean
        get() = phase == RecordingPhase.PREPARING || phase == RecordingPhase.RECORDING ||
            phase == RecordingPhase.PAUSED || phase == RecordingPhase.FINALIZING

    val isRecordingOrPaused: Boolean
        get() = phase == RecordingPhase.RECORDING || phase == RecordingPhase.PAUSED

    fun elapsedMs(nowRealtimeMs: Long = SystemClock.elapsedRealtime()): Long {
        return elapsedBeforePauseMs + if (phase == RecordingPhase.RECORDING) {
            (nowRealtimeMs - startedAtRealtimeMs).coerceAtLeast(0L)
        } else {
            0L
        }
    }
}

/** Process-wide recorder state observed by the UI, the Quick Settings tile and the service. */
object RecordingStateHolder {
    private val _state = MutableStateFlow(RecordingUiState())
    val state: StateFlow<RecordingUiState> = _state.asStateFlow()

    fun set(value: RecordingUiState) {
        _state.value = value
    }

    /** Test hook. */
    fun reset() {
        _state.value = RecordingUiState()
    }
}
