package com.opencorder.app

import android.app.Application
import com.opencorder.app.recordings.RecordingsRepository

class OpencorderApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Load the recordings index and remove leftovers from interrupted sessions off the main thread.
        Thread({
            try {
                RecordingsRepository.load(this)
            } catch (_: Throwable) {
            }
        }, "opencorder-library-load").apply { isDaemon = true }.start()
    }
}
