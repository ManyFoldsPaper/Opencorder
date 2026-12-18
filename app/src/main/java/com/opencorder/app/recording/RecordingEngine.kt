package com.opencorder.app.recording

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import com.opencorder.app.audio.AudioCapture
import com.opencorder.app.core.AudioSource
import com.opencorder.app.core.ResolvedRecordingConfig
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The recording engine: MediaProjection -> VirtualDisplay -> MediaCodec (H.264 surface
 * input) -> MediaMuxer, optionally with AudioRecord -> MediaCodec (AAC-LC) -> MediaMuxer.
 *
 * Threading model:
 *  - The caller creates the engine and invokes [start] on a background thread. The
 *    encoder surface is the only path frames take, so no frame data is ever copied
 *    through the app's heap.
 *  - One drain thread reads H.264 output buffers, one audio thread reads PCM, feeds the
 *    AAC encoder and drains it. Both hand samples to [MuxerController], which serialises
 *    writes and starts the muxer once all expected tracks are registered.
 *  - [stop] is blocking and must be called from a background thread. It signals end of
 *    stream to the encoders, waits for the drain threads, and releases everything.
 */
class RecordingEngine(
    private val context: Context,
    private val projection: MediaProjection,
    private val selection: EncoderSelector.Selection,
    private val resolved: ResolvedRecordingConfig,
    private val outputFile: File,
    private val listener: Listener
) {
    interface Listener {
        fun onEngineStarted(info: StartedInfo)
        fun onEngineWarning(message: String)
        fun onEngineFailed(message: String)
        fun onEngineStoppedBySystem()
    }

    data class StartedInfo(
        val width: Int,
        val height: Int,
        val fps: Int,
        val bitrate: Int,
        val encoderName: String,
        val hardware: Boolean,
        val audioActive: Boolean,
        val audioNote: String?
    )

    data class Result(
        val success: Boolean,
        val error: String?,
        val framesWritten: Long,
        val durationMs: Long,
        val sizeBytes: Long,
        val width: Int,
        val height: Int,
        val audioActive: Boolean
    )

    @Volatile
    private var running = false

    @Volatile
    private var stopRequested = false

    @Volatile
    private var paused = false

    @Volatile
    private var pauseStartNs = 0L

    @Volatile
    private var audioActive = false

    private val ptsLock = Any()
    private var totalPausedUs = 0L
    private var shiftUs = 0L
    private var shiftBoundaryUs = Long.MAX_VALUE

    private var videoCodec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var virtualDisplay: android.hardware.display.VirtualDisplay? = null
    private var muxer: MediaMuxer? = null
    private var muxerController: MuxerController? = null

    private var audioRecord: AudioRecord? = null
    private var audioCodec: MediaCodec? = null

    private var videoThread: Thread? = null
    private var audioThread: Thread? = null

    @Volatile
    private var videoDone = false

    @Volatile
    private var fatalError: String? = null
    private val failureReported = AtomicBoolean(false)

    @Volatile
    private var audioTrackIndex = -1

    @Volatile
    private var lastPtsUs = 0L
    private var framesWritten = 0L
    private var bytesEncoded = 0L

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            if (running && !stopRequested) {
                try { listener.onEngineStoppedBySystem() } catch (_: Throwable) {}
            }
        }
    }

    fun start() {
        try {
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            // ---- Optional audio track (set up first so the expected track count is known) ----
            var audioNote: String? = null
            if (resolved.audioSource != AudioSource.NONE) {
                try {
                    setupAudio(resolved.audioSource)
                    audioActive = true
                } catch (t: Throwable) {
                    audioNote = "Audio unavailable: ${t.message ?: t.javaClass.simpleName} Recording continued without audio."
                    try { cleanupAudio() } catch (_: Throwable) {}
                    audioActive = false
                }
            }

            muxerController = MuxerController(muxer!!, 1 + if (audioActive) 1 else 0)

            setupVideo()

            projection.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))
            virtualDisplay = projection.createVirtualDisplay(
                "Opencorder",
                selection.width,
                selection.height,
                context.resources.displayMetrics.densityDpi,
                android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                inputSurface,
                null,
                null
            ) ?: throw IllegalStateException("The system refused to create the screen capture display")

            running = true
            videoThread = Thread({ videoDrainLoop() }, "opencorder-video").also { it.start() }
            if (audioActive) {
                audioThread = Thread({ audioLoop() }, "opencorder-audio").also { it.start() }
            }
            listener.onEngineStarted(
                StartedInfo(
                    width = selection.width,
                    height = selection.height,
                    fps = selection.fps,
                    bitrate = selection.bitrate,
                    encoderName = selection.codecName,
                    hardware = selection.hardware,
                    audioActive = audioActive,
                    audioNote = audioNote
                )
            )
        } catch (t: Throwable) {
            running = false
            stopRequested = true
            releaseEverythingQuietly()
            throw t
        }
    }

    // ---------------------------------------------------------------------------------
    // Setup
    // ---------------------------------------------------------------------------------

    private fun setupVideo() {
        val format = MediaFormat.createVideoFormat(EncoderSelector.MIME_H264, selection.width, selection.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, selection.bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, selection.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createByCodecName(selection.codecName)
        try {
            // Prefer VBR when the encoder advertises support; otherwise leave the default mode.
            val encCaps = try { codec.codecInfo.getCapabilitiesForType(EncoderSelector.MIME_H264).encoderCapabilities } catch (_: Throwable) { null }
            if (encCaps != null) {
                val mode = when {
                    encCaps.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR) ->
                        MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
                    encCaps.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR) ->
                        MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR
                    else -> null
                }
                if (mode != null) format.setInteger(MediaFormat.KEY_BITRATE_MODE, mode)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            codec.start()
            videoCodec = codec
            inputSurface = surface
        } catch (t: Throwable) {
            try { codec.release() } catch (_: Throwable) {}
            throw IllegalStateException("Video encoder '${selection.codecName}' could not be started: ${t.message ?: t.javaClass.simpleName}", t)
        }
    }

    private fun setupAudio(source: AudioSource) {
        val record = AudioCapture.createRecord(context, projection, source)
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, AudioCapture.SAMPLE_RATE, AudioCapture.CHANNEL_COUNT).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, resolved.audioBitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, AUDIO_CHUNK_BYTES)
        }
        val codec = try {
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        } catch (t: Throwable) {
            try { record.release() } catch (_: Throwable) {}
            throw IllegalStateException("No AAC audio encoder is available", t)
        }
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
        } catch (t: Throwable) {
            try { codec.release() } catch (_: Throwable) {}
            try { record.release() } catch (_: Throwable) {}
            throw IllegalStateException("Audio encoder could not be started: ${t.message ?: t.javaClass.simpleName}", t)
        }
        audioRecord = record
        audioCodec = codec
    }

    // ---------------------------------------------------------------------------------
    // Video drain
    // ---------------------------------------------------------------------------------

    private fun videoDrainLoop() {
        val codec = videoCodec ?: return
        val mc = muxerController
        val info = MediaCodec.BufferInfo()
        var trackIndex = -1
        try {
            while (true) {
                val index = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        // Keep looping until the EOS buffer arrives; stop() signals it.
                    }
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        trackIndex = mc?.addTrack(TRACK_VIDEO, codec.outputFormat) ?: -1
                        if (trackIndex < 0) {
                            reportFailure("Video format was rejected by the muxer")
                        }
                    }
                    index >= 0 -> {
                        val buf = codec.getOutputBuffer(index)
                        if (buf != null && info.size > 0) {
                            val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                            if (!isConfig && info.presentationTimeUs >= 0 && trackIndex >= 0) {
                                val adjusted = applyPauseShift(info.presentationTimeUs)
                                mc?.write(TRACK_VIDEO, buf, info.offset, info.size, adjusted, info.flags)
                                framesWritten++
                                bytesEncoded += info.size
                                if (adjusted > lastPtsUs) lastPtsUs = adjusted
                            }
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                    else -> Unit // INFO_OUTPUT_BUFFERS_CHANGED (legacy, ignored)
                }
            }
        } catch (t: Throwable) {
            if (!stopRequested) reportFailure("Video encoder error: ${t.message ?: t.javaClass.simpleName}")
        } finally {
            videoDone = true
        }
    }

    private fun applyPauseShift(ptsUs: Long): Long = synchronized(ptsLock) {
        if (ptsUs >= shiftBoundaryUs) maxOf(0L, ptsUs - shiftUs) else ptsUs
    }

    // ---------------------------------------------------------------------------------
    // Audio capture + AAC encoding
    // ---------------------------------------------------------------------------------

    private fun audioLoop() {
        val record = audioRecord ?: run { audioActive = false; return }
        val codec = audioCodec ?: run { audioActive = false; return }
        val info = MediaCodec.BufferInfo()
        val pcm = ByteArray(AUDIO_CHUNK_BYTES)
        var totalFrames = 0L
        var recording = false
        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("AudioRecord did not start")
            }
            recording = true
            while (true) {
                if (paused) {
                    if (recording) {
                        try { record.stop() } catch (_: Throwable) {}
                        recording = false
                    }
                    if (stopRequested) break
                    Thread.sleep(10)
                    continue
                }
                if (!recording) {
                    record.startRecording()
                    recording = true
                }
                val read = record.read(pcm, 0, pcm.size)
                if (read > 0) {
                    var offset = 0
                    while (offset < read) {
                        val inIndex = codec.dequeueInputBuffer(20_000)
                        if (inIndex < 0) break // encoder busy: drop the remainder of this chunk
                        val input = codec.getInputBuffer(inIndex) ?: break
                        input.clear()
                        val n = minOf(input.remaining(), read - offset)
                        input.put(pcm, offset, n)
                        val ptsUs = totalFrames * 1_000_000L / AudioCapture.SAMPLE_RATE
                        codec.queueInputBuffer(inIndex, 0, n, ptsUs, 0)
                        totalFrames += (n / (AudioCapture.BYTES_PER_SAMPLE * AudioCapture.CHANNEL_COUNT)).toLong()
                        offset += n
                    }
                    drainAudio(codec, info, waitForEos = false)
                } else if (read < 0) {
                    throw IllegalStateException("AudioRecord read failed ($read)")
                }
                if (stopRequested) break
            }
            signalAudioEos(codec, totalFrames)
            drainAudio(codec, info, waitForEos = true)
        } catch (t: Throwable) {
            if (!stopRequested) reportFailure("Audio error: ${t.message ?: t.javaClass.simpleName}")
        } finally {
            try { if (recording) record.stop() } catch (_: Throwable) {}
        }
    }

    private fun drainAudio(codec: MediaCodec, info: MediaCodec.BufferInfo, waitForEos: Boolean) {
        val mc = muxerController
        val deadline = SystemClock.elapsedRealtime() + 3_000
        while (true) {
            val outIndex = codec.dequeueOutputBuffer(info, if (waitForEos) 10_000 else 0)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!waitForEos || SystemClock.elapsedRealtime() > deadline) return
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (audioTrackIndex < 0) {
                        audioTrackIndex = mc?.addTrack(TRACK_AUDIO, codec.outputFormat) ?: -1
                        if (audioTrackIndex < 0) reportFailure("Audio format was rejected by the muxer")
                    }
                }
                outIndex >= 0 -> {
                    val buf = codec.getOutputBuffer(outIndex)
                    if (buf != null && info.size > 0) {
                        val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (!isConfig && info.presentationTimeUs >= 0 && audioTrackIndex >= 0) {
                            mc?.write(TRACK_AUDIO, buf, info.offset, info.size, info.presentationTimeUs, info.flags)
                            bytesEncoded += info.size
                            if (info.presentationTimeUs > lastPtsUs) lastPtsUs = info.presentationTimeUs
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    private fun signalAudioEos(codec: MediaCodec, totalFrames: Long) {
        val deadline = SystemClock.elapsedRealtime() + 1_500
        while (SystemClock.elapsedRealtime() < deadline) {
            try {
                val inIndex = codec.dequeueInputBuffer(10_000)
                if (inIndex >= 0) {
                    codec.queueInputBuffer(inIndex, 0, 0, totalFrames * 1_000_000L / AudioCapture.SAMPLE_RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    return
                }
            } catch (_: Throwable) {
                return
            }
        }
    }

    // ---------------------------------------------------------------------------------
    // Controls
    // ---------------------------------------------------------------------------------

    fun pause() {
        if (!running || paused || stopRequested) return
        paused = true
        pauseStartNs = System.nanoTime()
        try { virtualDisplay?.setSurface(null) } catch (_: Throwable) {}
    }

    fun resume() {
        if (!running || !paused || stopRequested) return
        val now = System.nanoTime()
        val resumeUs = now / 1000
        synchronized(ptsLock) {
            totalPausedUs += (now - pauseStartNs) / 1000
            shiftUs = totalPausedUs
            // Frames captured after resuming have timestamps at/after resumeUs; frames
            // still in flight from before the pause have older timestamps.
            shiftBoundaryUs = resumeUs - 10_000
        }
        paused = false
        try { virtualDisplay?.setSurface(inputSurface) } catch (_: Throwable) {}
    }

    private fun reportFailure(message: String) {
        if (fatalError == null) fatalError = message
        if (failureReported.compareAndSet(false, true)) {
            try { listener.onEngineFailed(message) } catch (_: Throwable) {}
        }
    }

    /** Blocking finalisation. Must be called on a background thread. */
    fun stop(): Result {
        stopRequested = true
        val wasRunning = running
        running = false

        // Stop frame production and ask the video encoder to flush and emit EOS.
        try { virtualDisplay?.setSurface(null) } catch (_: Throwable) {}
        try { virtualDisplay?.release() } catch (_: Throwable) {}
        virtualDisplay = null

        if (wasRunning) {
            try {
                videoCodec?.signalEndOfInputStream()
            } catch (_: Throwable) {
                // Encoder already in an error state; stopping it below unblocks the drain thread.
            }
        }

        var joinError: String? = null
        videoThread?.let { t ->
            joinQuietly(t, 6_000)
            if (t.isAlive) {
                joinError = "Video encoder did not shut down in time"
                try { videoCodec?.stop() } catch (_: Throwable) {}
                joinQuietly(t, 1_000)
            }
        }
        audioThread?.let { t ->
            joinQuietly(t, 5_000)
            if (t.isAlive) {
                if (joinError == null) joinError = "Audio encoder did not shut down in time"
                try { audioCodec?.stop() } catch (_: Throwable) {}
                joinQuietly(t, 1_000)
            }
        }

        // Release encoders and capture objects.
        safeStopRelease(videoCodec)
        videoCodec = null
        safeStopRelease(audioCodec)
        audioCodec = null
        try { audioRecord?.release() } catch (_: Throwable) {}
        audioRecord = null
        try { inputSurface?.release() } catch (_: Throwable) {}
        inputSurface = null
        try { projection.unregisterCallback(projectionCallback) } catch (_: Throwable) {}

        // Finalise the muxer last, after both drain threads have stopped writing.
        val mc = muxerController
        var muxError: String? = null
        try { mc?.finish() } catch (_: Throwable) {}
        mc?.lastError?.let { if (muxError == null) muxError = it }
        try { muxer?.release() } catch (_: Throwable) {}
        muxerController = null
        muxer = null

        val error = fatalError ?: muxError ?: joinError
        val size = if (outputFile.exists()) outputFile.length() else 0L
        val success = error == null && framesWritten > 0 && size > 0
        val finalError = error ?: if (framesWritten <= 0) "No video frames were encoded" else null
        return Result(
            success = success,
            error = finalError,
            framesWritten = framesWritten,
            durationMs = lastPtsUs / 1000,
            sizeBytes = size,
            width = selection.width,
            height = selection.height,
            audioActive = audioActive
        )
    }

    private fun cleanupAudio() {
        try { audioRecord?.release() } catch (_: Throwable) {}
        audioRecord = null
        safeStopRelease(audioCodec)
        audioCodec = null
    }

    private fun safeStopRelease(codec: MediaCodec?) {
        if (codec == null) return
        try { codec.stop() } catch (_: Throwable) {}
        try { codec.release() } catch (_: Throwable) {}
    }

    private fun joinQuietly(t: Thread, timeoutMs: Long) {
        try { t.join(timeoutMs) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
    }

    private fun releaseEverythingQuietly() {
        try { virtualDisplay?.release() } catch (_: Throwable) {}
        virtualDisplay = null
        safeStopRelease(videoCodec); videoCodec = null
        safeStopRelease(audioCodec); audioCodec = null
        try { audioRecord?.release() } catch (_: Throwable) {}
        audioRecord = null
        try { inputSurface?.release() } catch (_: Throwable) {}
        inputSurface = null
        try { projection.unregisterCallback(projectionCallback) } catch (_: Throwable) {}
        try { muxerController?.finish() } catch (_: Throwable) {}
        try { muxer?.release() } catch (_: Throwable) {}
        muxerController = null
        muxer = null
    }

    companion object {
        private const val TRACK_VIDEO = 0
        private const val TRACK_AUDIO = 1
        private const val AUDIO_CHUNK_BYTES = 4096
    }
}
