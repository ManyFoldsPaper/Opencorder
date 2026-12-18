package com.opencorder.app

import com.opencorder.app.core.OrientationMode
import com.opencorder.app.recording.VideoConfigCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoConfigCalculatorTest {

    @Test
    fun `portrait phone 1080x2400 at 720p keeps aspect ratio`() {
        val size = VideoConfigCalculator.computeSize(1080, 2400, OrientationMode.AUTO, 720)
        assertEquals(720, size.width)
        assertEquals(1600, size.height)
        assertEquals(720, size.shortEdge)
        assertEquals(1600, size.longEdge)
    }

    @Test
    fun `landscape phone 2400x1080 at 720p records landscape`() {
        val size = VideoConfigCalculator.computeSize(2400, 1080, OrientationMode.AUTO, 720)
        assertEquals(1600, size.width)
        assertEquals(720, size.height)
    }

    @Test
    fun `forced portrait on a landscape display swaps dimensions`() {
        val size = VideoConfigCalculator.computeSize(2400, 1080, OrientationMode.PORTRAIT, 720)
        assertEquals(720, size.width)
        assertEquals(1600, size.height)
    }

    @Test
    fun `forced landscape on a portrait display produces landscape size`() {
        val size = VideoConfigCalculator.computeSize(1080, 2400, OrientationMode.LANDSCAPE, 720)
        assertEquals(1600, size.width)
        assertEquals(720, size.height)
    }

    @Test
    fun `requested short edge larger than the display is capped at native short edge`() {
        val size = VideoConfigCalculator.computeSize(720, 1280, OrientationMode.AUTO, 1080)
        assertTrue(size.width <= 720)
        assertEquals(720, size.shortEdge)
        // 16-pixel alignment must not stretch beyond the display dimensions.
        assertTrue(size.height <= 1280 + 16)
    }

    @Test
    fun `both dimensions are aligned to 16 pixels on odd aspect ratios`() {
        val size = VideoConfigCalculator.computeSize(1080, 2340, OrientationMode.AUTO, 720)
        assertEquals(0, size.width % 16)
        assertEquals(0, size.height % 16)
        assertEquals(720, size.width)
        // 720/1080 * 2340 = 1560 -> nearest multiple of 16 is 1552 or 1568.
        assertTrue(size.height in 1552..1568)
    }

    @Test
    fun `align16 rounds to nearest multiple of 16 and never returns zero`() {
        assertEquals(16, VideoConfigCalculator.align16(0))
        assertEquals(16, VideoConfigCalculator.align16(7))
        assertEquals(16, VideoConfigCalculator.align16(8))
        assertEquals(32, VideoConfigCalculator.align16(24))
        assertEquals(720, VideoConfigCalculator.align16(720))
        assertEquals(1600, VideoConfigCalculator.align16(1596))
    }

    @Test
    fun `short edge ladder is descending, distinct, and never above the request`() {
        val ladder = VideoConfigCalculator.shortEdgeLadder(1080, 1440)
        assertEquals(listOf(1080, 720, 480, 360, 240), ladder)
        assertEquals(ladder.distinct(), ladder)
        assertEquals(ladder.sortedDescending(), ladder)
        assertTrue(ladder.all { it <= 1080 })
    }

    @Test
    fun `short edge ladder capped by a low resolution display`() {
        val ladder = VideoConfigCalculator.shortEdgeLadder(1080, 480)
        assertEquals(listOf(480, 360, 240), ladder)
    }

    @Test
    fun `ladder for low request never exceeds the request`() {
        assertEquals(listOf(360, 240), VideoConfigCalculator.shortEdgeLadder(360, 1080))
        assertEquals(listOf(480, 360, 240), VideoConfigCalculator.shortEdgeLadder(480, 1080))
    }

    @Test
    fun `computeSize requires positive display dimensions`() {
        var threw = false
        try {
            VideoConfigCalculator.computeSize(0, 1080, OrientationMode.AUTO, 720)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun `portrait and landscape sizes are transposes of each other`() {
        val portrait = VideoConfigCalculator.computeSize(1080, 2340, OrientationMode.PORTRAIT, 480)
        val landscape = VideoConfigCalculator.computeSize(1080, 2340, OrientationMode.LANDSCAPE, 480)
        assertEquals(portrait.width, landscape.height)
        assertEquals(portrait.height, landscape.width)
        assertNotEquals(portrait.width, portrait.height)
    }
}
