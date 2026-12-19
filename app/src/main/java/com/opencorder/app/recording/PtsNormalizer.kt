package com.opencorder.app.recording

/**
 * Pure timestamp mapping for the video track.
 *
 * Surface-input encoders on API 26+ stamp frames with an absolute monotonic clock
 * (System.nanoTime-derived, microseconds). MediaMuxer rebases tracks relative to the
 * first sample it receives, but the engine must not rely on that: raw clock values are
 * not a recording duration, and audio timestamps start at zero, so writing raw video
 * stamps next to audio would make the two tracks disagree by the device uptime.
 *
 * This class converts raw video timestamps to a zero-based recording timeline and
 * subtracts time spent paused. Frames already in flight when pause ends (raw timestamp
 * older than the resume boundary) are left unshifted.
 */
class PtsNormalizer {

    private var baseRawUs = Long.MIN_VALUE
    private var totalPausedUs = 0L
    private var shiftUs = 0L
    private var shiftBoundaryRawUs = Long.MAX_VALUE

    /** Maps a raw video frame timestamp to the recording timeline. */
    @Synchronized
    fun mapVideo(rawPtsUs: Long): Long {
        if (baseRawUs == Long.MIN_VALUE) baseRawUs = rawPtsUs
        var pts = (rawPtsUs - baseRawUs).coerceAtLeast(0L)
        if (rawPtsUs >= shiftBoundaryRawUs) {
            pts = (pts - shiftUs).coerceAtLeast(0L)
        }
        return pts
    }

    /**
     * Records the end of a pause.
     *
     * @param pausedDurationUs how long the recording was paused
     * @param rawResumeUs raw monotonic clock value at resume, in microseconds
     */
    @Synchronized
    fun onResumed(pausedDurationUs: Long, rawResumeUs: Long) {
        totalPausedUs += pausedDurationUs.coerceAtLeast(0L)
        shiftUs = totalPausedUs
        shiftBoundaryRawUs = rawResumeUs - BOUNDARY_MARGIN_US
    }

    @Synchronized
    fun reset() {
        baseRawUs = Long.MIN_VALUE
        totalPausedUs = 0L
        shiftUs = 0L
        shiftBoundaryRawUs = Long.MAX_VALUE
    }

    private companion object {
        /** Frames slightly older than the resume instant may still be in flight from before the pause. */
        const val BOUNDARY_MARGIN_US = 10_000L
    }
}
