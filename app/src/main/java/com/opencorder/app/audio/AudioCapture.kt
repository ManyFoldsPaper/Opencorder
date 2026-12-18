package com.opencorder.app.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import com.opencorder.app.core.AudioSource
import com.opencorder.app.root.RootManager

class AudioCaptureException(message: String) : Exception(message)

/**
 * Creates the AudioRecord used for each supported audio source. All sources deliver
 * 44.1 kHz mono 16-bit PCM which is then encoded to AAC-LC by the recording engine.
 *
 * Supported sources:
 *  - MICROPHONE: microphone (all versions, needs RECORD_AUDIO).
 *  - INTERNAL: device playback via AudioPlaybackCapture (Android 10+, needs RECORD_AUDIO).
 *    Apps can opt out of playback capture and DRM-protected audio stays silent; this is
 *    Android's security model and Opencorder does not try to circumvent it.
 *  - INTERNAL_ROOT: device playback via AudioRecord source REMOTE_SUBMIX on Android 8–9,
 *    only when the optional privileged helper module is active. Experimental.
 */
object AudioCapture {

    const val SAMPLE_RATE = 44_100
    const val CHANNEL_COUNT = 1
    const val BYTES_PER_SAMPLE = 2

    fun isSourceAvailable(source: AudioSource): Boolean = when (source) {
        AudioSource.NONE, AudioSource.MICROPHONE -> true
        AudioSource.INTERNAL -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        AudioSource.INTERNAL_ROOT -> Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
    }

    fun unavailableReason(source: AudioSource): String? = when (source) {
        AudioSource.INTERNAL -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) null
        else "Device audio capture requires Android 10 or newer. Use the microphone, or on rooted Android 8–9 enable the root helper in Settings."
        AudioSource.INTERNAL_ROOT -> if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) null
        else "Android 10+ captures device audio natively; the root helper is not needed."
        else -> null
    }

    /**
     * @param projection required for [AudioSource.INTERNAL]; ignored for other sources.
     */
    // REMOTE_SUBMIX is a hidden-but-stable platform constant (value 8) that is only honoured
    // for apps holding CAPTURE_AUDIO_OUTPUT (our optional privileged helper on Android 8-9).
    @SuppressLint("MissingPermission", "WrongConstant")
    fun createRecord(context: Context, projection: MediaProjection?, source: AudioSource): AudioRecord {
        if (source == AudioSource.NONE) throw AudioCaptureException("No audio source selected")
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) throw AudioCaptureException("The device does not support 44.1 kHz PCM capture")
        val bufferBytes = maxOf(minBuffer * 2, 8192)
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val builder = AudioRecord.Builder()
            .setAudioFormat(format)
            .setBufferSizeInBytes(bufferBytes)

        when (source) {
            AudioSource.MICROPHONE -> builder.setAudioSource(MediaRecorder.AudioSource.MIC)
            AudioSource.INTERNAL -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    throw AudioCaptureException("Device audio capture requires Android 10 or newer")
                }
                if (projection == null) throw AudioCaptureException("Screen capture consent is required for device audio")
                val config = AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()
                builder.setAudioPlaybackCaptureConfig(config)
            }
            AudioSource.INTERNAL_ROOT -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    throw AudioCaptureException("Android 10+ captures device audio natively")
                }
                builder.setAudioSource(MediaRecorder.AudioSource.REMOTE_SUBMIX)
            }
            AudioSource.NONE -> throw AudioCaptureException("No audio source selected")
        }

        val record = try {
            builder.build()
        } catch (t: Throwable) {
            throw AudioCaptureException("Audio capture could not be initialised: ${t.message ?: t.javaClass.simpleName}")
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            try { record.release() } catch (_: Throwable) {}
            val hint = when (source) {
                AudioSource.INTERNAL -> "Device audio capture was refused by the system. Check that audio permission was granted."
                AudioSource.INTERNAL_ROOT ->
                    "REMOTE_SUBMIX is not permitted. Install the root helper module in Settings, reboot, and grant root access."
                else -> "The microphone is unavailable or permission was denied."
            }
            throw AudioCaptureException(hint)
        }
        return record
    }

    /** UI-facing availability check that also considers root helper state. */
    fun describeAvailability(context: Context, source: AudioSource, rootModeEnabled: Boolean): String? {
        when (source) {
            AudioSource.NONE, AudioSource.MICROPHONE -> return null
            AudioSource.INTERNAL -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return null
                return if (rootModeEnabled) {
                    "Not available on Android 8–9 without the root helper. Native device audio capture needs Android 10+."
                } else {
                    "Device audio capture needs Android 10+ (or the root helper on rooted Android 8–9). Use the microphone instead."
                }
            }
            AudioSource.INTERNAL_ROOT -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return "Not needed on Android 10+ — use 'Device audio'."
                if (!rootModeEnabled) return "Enable Root mode below to use the device-audio root helper."
                if (!RootManager.isRunningAsSystemApp(context)) {
                    return "Root helper not active yet. Install it below and reboot; if you just rebooted, reinstall the helper from Settings."
                }
                return null
            }
        }
    }
}
