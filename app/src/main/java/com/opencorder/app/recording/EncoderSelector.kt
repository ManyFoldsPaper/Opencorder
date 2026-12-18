package com.opencorder.app.recording

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import com.opencorder.app.core.OrientationMode
import kotlin.math.min

/**
 * Chooses a (preferably hardware) H.264 encoder and a frame size that the encoder
 * actually reports as supported. Never guesses: if no encoder supports a size, the
 * next smaller size in the ladder is tried; if nothing is supported an error is thrown
 * and the UI reports it instead of crashing.
 */
object EncoderSelector {

    const val MIME_H264 = MediaFormat.MIMETYPE_VIDEO_AVC

    data class Selection(
        val codecName: String,
        val width: Int,
        val height: Int,
        val fps: Int,
        val bitrate: Int,
        val hardware: Boolean
    )

    fun selectVideoEncoder(
        displayWidth: Int,
        displayHeight: Int,
        orientation: OrientationMode,
        requestedShortEdge: Int,
        requestedFps: Int,
        requestedBitrate: Int,
        mime: String = MIME_H264
    ): Selection {
        val infos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { it.isEncoder && it.supportedTypes.any { t -> t.equals(mime, ignoreCase = true) } }
            .sortedBy { if (isHardware(it)) 0 else 1 }

        if (infos.isEmpty()) {
            throw IllegalStateException("This device has no H.264 video encoder")
        }

        val displayShort = min(displayWidth, displayHeight)
        val ladder = VideoConfigCalculator.shortEdgeLadder(requestedShortEdge, displayShort)

        for (codec in infos) {
            val caps: MediaCodecInfo.CodecCapabilities = try {
                codec.getCapabilitiesForType(mime)
            } catch (_: Throwable) {
                continue
            }
            val videoCaps = caps.videoCapabilities ?: continue
            // First pass: honour both size and frame rate. Second pass: size only, and
            // clamp the frame rate to what the encoder reports. Some older encoders
            // under-report frame-rate ranges, so the size-only pass is a safe fallback.
            for (strictFps in listOf(true, false)) {
                for (shortEdge in ladder) {
                    val size = VideoConfigCalculator.computeSize(displayWidth, displayHeight, orientation, shortEdge)
                    val sizeOk = try {
                        videoCaps.isSizeSupported(size.width, size.height)
                    } catch (_: Throwable) {
                        false
                    }
                    if (!sizeOk) continue
                    val fpsOk = if (strictFps) {
                        try {
                            videoCaps.areSizeAndRateSupported(size.width, size.height, requestedFps.toDouble())
                        } catch (_: Throwable) {
                            false
                        }
                    } else {
                        true
                    }
                    if (!fpsOk) continue
                    val fpsRange = try {
                        videoCaps.getSupportedFrameRatesFor(size.width, size.height)
                    } catch (_: Throwable) {
                        null
                    }
                    val maxFps = fpsRange?.upper?.toInt() ?: requestedFps
                    val fps = if (strictFps) requestedFps else requestedFps.coerceAtMost(maxFps.coerceAtLeast(15))
                    val bitrateRange = videoCaps.bitrateRange
                    val bitrate = requestedBitrate.coerceIn(bitrateRange.lower, bitrateRange.upper)
                    return Selection(
                        codecName = codec.name,
                        width = size.width,
                        height = size.height,
                        fps = fps,
                        bitrate = bitrate,
                        hardware = isHardware(codec)
                    )
                }
            }
        }
        throw IllegalStateException(
            "No H.264 encoder on this device supports a ${requestedShortEdge}p recording. Try a lower resolution."
        )
    }

    fun isHardware(codec: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return codec.isHardwareAccelerated
        }
        return isLikelyHardwareName(codec.name)
    }

    /** Heuristic used before API 29 where MediaCodecInfo.isHardwareAccelerated is unavailable. */
    fun isLikelyHardwareName(name: String): Boolean {
        val n = name.lowercase()
        return !(n.startsWith("omx.google") || n.startsWith("c2.android") || n.contains(".sw.") || n.endsWith(".sw"))
    }
}
