package com.opencorder.app.recording

import com.opencorder.app.core.OrientationMode
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure, unit-testable math for choosing the recorded frame size.
 *
 * The requested "short edge" (480/720/1080/1440) is applied to the shorter side of the
 * recorded frame; the longer side follows the display aspect ratio so that tall phones
 * record without letterboxing. Both dimensions are aligned to 16 pixels, which is the
 * safest alignment across MediaTek/Qualcomm/Exynos hardware encoders.
 */
object VideoConfigCalculator {

    data class Size(val width: Int, val height: Int) {
        val shortEdge: Int get() = min(width, height)
        val longEdge: Int get() = max(width, height)
    }

    fun align16(value: Int): Int = max(16, ((value + 8) / 16) * 16)

    /**
     * @param displayWidth current display width in pixels (already rotated)
     * @param displayHeight current display height in pixels (already rotated)
     * @param orientation requested orientation policy
     * @param requestedShortEdge target short edge in pixels
     */
    fun computeSize(
        displayWidth: Int,
        displayHeight: Int,
        orientation: OrientationMode,
        requestedShortEdge: Int
    ): Size {
        require(displayWidth > 0 && displayHeight > 0) { "Invalid display size" }
        val shortSide = min(displayWidth, displayHeight)
        val longSide = max(displayWidth, displayHeight)
        val portraitBaseW: Int
        val portraitBaseH: Int
        var outPortrait = when (orientation) {
            OrientationMode.PORTRAIT -> true
            OrientationMode.LANDSCAPE -> false
            OrientationMode.AUTO -> displayHeight >= displayWidth
        }
        portraitBaseW = shortSide
        portraitBaseH = longSide

        val targetShort = min(requestedShortEdge, shortSide).coerceAtLeast(64)
        val scale = targetShort.toDouble() / shortSide.toDouble()
        return if (outPortrait) {
            val w = align16((portraitBaseW * scale).roundToInt())
            val h = align16((portraitBaseH * scale).roundToInt())
            Size(w, h)
        } else {
            val w = align16((portraitBaseH * scale).roundToInt())
            val h = align16((portraitBaseW * scale).roundToInt())
            Size(w, h)
        }
    }

    /** Short-edge candidates tried in order when an encoder rejects the preferred size. */
    fun shortEdgeLadder(requestedShortEdge: Int, displayShortEdge: Int = requestedShortEdge): List<Int> {
        val cap = min(requestedShortEdge, displayShortEdge)
        return listOf(requestedShortEdge, 1080, 720, 480, 360, 240)
            .map { min(it, cap) }
            .filter { it >= 64 }
            .distinct()
    }
}
