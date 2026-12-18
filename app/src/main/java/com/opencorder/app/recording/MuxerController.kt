package com.opencorder.app.recording

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.SparseIntArray
import android.util.SparseLongArray
import java.nio.ByteBuffer

/**
 * Serialises access to [MediaMuxer] from the video and audio drain threads.
 *
 * MediaMuxer only accepts samples after start(), and start() requires that every track
 * has been added. The video encoder usually emits its output format first, so samples
 * that arrive before the audio track format is known are kept in a small pending queue
 * and written once the muxer has started. Pending samples are bounded; timestamps per
 * track are forced to be strictly increasing so that a misbehaving encoder can never
 * make MediaMuxer throw and corrupt the file.
 */
class MuxerController(
    private val muxer: MediaMuxer,
    private val expectedTrackCount: Int
) {
    private data class PendingSample(
        val codecTrackIndex: Int,
        val data: ByteArray,
        val ptsUs: Long,
        val flags: Int
    )

    private val lock = Any()
    private val codecToMuxer = SparseIntArray()
    private val lastPtsUs = SparseLongArray()
    private val pending = ArrayList<PendingSample>()
    private var started = false
    private var released = false

    @Volatile
    var lastError: String? = null
        private set

    /** Registers a codec track; returns the muxer track index, or -1 on failure. */
    fun addTrack(codecTrackIndex: Int, format: MediaFormat): Int = synchronized(lock) {
        if (released) return -1
        val existing = codecToMuxer.get(codecTrackIndex, -1)
        if (existing >= 0) return existing
        if (started) {
            lastError = "Encoder produced a track format after the muxer had already started"
            return -1
        }
        return try {
            val muxIndex = muxer.addTrack(format)
            codecToMuxer.put(codecTrackIndex, muxIndex)
            lastPtsUs.put(codecTrackIndex, Long.MIN_VALUE)
            if (codecToMuxer.size() >= expectedTrackCount) {
                muxer.start()
                started = true
                for (p in pending) {
                    writeLocked(p.codecTrackIndex, ByteBuffer.wrap(p.data), 0, p.data.size, p.ptsUs, p.flags)
                }
                pending.clear()
            }
            muxIndex
        } catch (t: Throwable) {
            lastError = "Could not add track to muxer: ${t.message ?: t.javaClass.simpleName}"
            -1
        }
    }

    /**
     * Writes one encoded sample. [buffer] must have at least [offset] + [size] bytes
     * remaining from position 0.
     */
    fun write(codecTrackIndex: Int, buffer: ByteBuffer, offset: Int, size: Int, ptsUs: Long, flags: Int) {
        if (size <= 0) return
        synchronized(lock) {
            if (released) return
            if (!started) {
                if (pending.size >= MAX_PENDING_SAMPLES) {
                    lastError = "Muxer did not start: an expected track never produced data"
                    return
                }
                val copy = ByteArray(size)
                val dup = buffer.duplicate()
                dup.position(offset)
                dup.limit(offset + size)
                dup.get(copy)
                pending.add(PendingSample(codecTrackIndex, copy, ptsUs, flags))
                return
            }
            writeLocked(codecTrackIndex, buffer, offset, size, ptsUs, flags)
        }
    }

    private fun writeLocked(codecTrackIndex: Int, buffer: ByteBuffer, offset: Int, size: Int, ptsUs: Long, flags: Int) {
        val muxIndex = codecToMuxer.get(codecTrackIndex, -1)
        if (muxIndex < 0) {
            lastError = "Sample for unknown track"
            return
        }
        // Guarantee strictly monotonic timestamps per track.
        val last = lastPtsUs.get(codecTrackIndex, Long.MIN_VALUE)
        var pts = ptsUs
        if (last != Long.MIN_VALUE && pts <= last) pts = last + 1
        if (pts < 0) pts = 0
        lastPtsUs.put(codecTrackIndex, pts)

        val info = MediaCodec.BufferInfo().apply {
            set(0, size, pts, flags)
        }
        try {
            val dup = buffer.duplicate()
            dup.position(offset)
            dup.limit(offset + size)
            muxer.writeSampleData(muxIndex, dup, info)
        } catch (t: Throwable) {
            lastError = "Muxer write failed: ${t.message ?: t.javaClass.simpleName}"
        }
    }

    /** Stops the muxer if it was started. The caller remains responsible for releasing it. */
    fun finish() {
        synchronized(lock) {
            if (released) return
            released = true
            pending.clear()
            if (started) {
                try {
                    muxer.stop()
                } catch (t: Throwable) {
                    if (lastError == null) lastError = "Muxer stop failed: ${t.message ?: t.javaClass.simpleName}"
                }
                started = false
            }
        }
    }

    companion object {
        private const val MAX_PENDING_SAMPLES = 512
    }
}
