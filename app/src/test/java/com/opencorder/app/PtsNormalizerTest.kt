package com.opencorder.app

import com.opencorder.app.recording.PtsNormalizer
import org.junit.Assert.assertEquals
import org.junit.Test

class PtsNormalizerTest {

    @Test
    fun `raw uptime timestamps are rebased to zero`() {
        val n = PtsNormalizer()
        // Simulates a device that has been up for three minutes when recording starts.
        assertEquals(0L, n.mapVideo(180_000_000L))
        assertEquals(500_000L, n.mapVideo(180_500_000L))
        assertEquals(30_226_778L, n.mapVideo(210_226_778L))
    }

    @Test
    fun `frames after a pause do not include the paused duration`() {
        val n = PtsNormalizer()
        assertEquals(0L, n.mapVideo(1_000_000L))
        assertEquals(600_000L, n.mapVideo(1_600_000L))
        // Paused from raw 1.6s until raw 2.0s (400 ms).
        n.onResumed(pausedDurationUs = 400_000L, rawResumeUs = 2_000_000L)
        // First frame after resume: wall-clock gap 500 ms, recorded gap should be 100 ms.
        assertEquals(700_000L, n.mapVideo(2_100_000L))
        assertEquals(1_000_000L, n.mapVideo(2_400_000L))
    }

    @Test
    fun `frames already in flight from before the pause are not shifted`() {
        val n = PtsNormalizer()
        assertEquals(0L, n.mapVideo(1_000_000L))
        n.onResumed(pausedDurationUs = 400_000L, rawResumeUs = 2_000_000L)
        // Raw 1.7s is older than the resume boundary (2.0s - 10ms margin).
        assertEquals(700_000L, n.mapVideo(1_700_000L))
    }

    @Test
    fun `a long pause does not create a jump in the recording timeline`() {
        val n = PtsNormalizer()
        assertEquals(0L, n.mapVideo(1_000_000L))
        assertEquals(500_000L, n.mapVideo(1_500_000L))
        // Paused for one minute.
        n.onResumed(pausedDurationUs = 60_000_000L, rawResumeUs = 61_600_000L)
        assertEquals(650_000L, n.mapVideo(61_650_000L))
    }

    @Test
    fun `multiple pauses accumulate`() {
        val n = PtsNormalizer()
        assertEquals(0L, n.mapVideo(1_000_000L))
        n.onResumed(pausedDurationUs = 1_000_000L, rawResumeUs = 3_000_000L)
        assertEquals(1_500_000L, n.mapVideo(3_500_000L))
        n.onResumed(pausedDurationUs = 2_000_000L, rawResumeUs = 6_000_000L)
        assertEquals(2_500_000L, n.mapVideo(6_500_000L))
    }

    @Test
    fun `reset starts a fresh timeline`() {
        val n = PtsNormalizer()
        n.mapVideo(5_000_000L)
        n.onResumed(1_000_000L, 7_000_000L)
        n.reset()
        assertEquals(0L, n.mapVideo(20_000_000L))
        assertEquals(250_000L, n.mapVideo(20_250_000L))
    }
}
