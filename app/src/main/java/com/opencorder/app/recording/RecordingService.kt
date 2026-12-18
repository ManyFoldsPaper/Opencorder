package com.opencorder.app.recording

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Rect
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.opencorder.app.MainActivity
import com.opencorder.app.R
import com.opencorder.app.core.AudioSource
import com.opencorder.app.core.ResolvedRecordingConfig
import com.opencorder.app.recordings.RecordingEntry
import com.opencorder.app.recordings.RecordingsRepository
import com.opencorder.app.settings.AppSettings
import com.opencorder.app.settings.SettingsStore
import com.opencorder.app.storage.RecordingPublisher
import com.opencorder.app.storage.StorageLocations
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Foreground service that owns a recording session.
 *
 * Responsibilities: start the foreground notification before touching MediaProjection,
 * resolve encoder configuration, run [RecordingEngine], respond to pause/resume/stop
 * commands and system-initiated projection stops, monitor free storage, publish the
 * finished file to the selected destination, and update the library + shared UI state.
 */
class RecordingService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "opencorder-service").apply { isDaemon = true }
    }

    private var engine: RecordingEngine? = null
    private var projection: MediaProjection? = null

    @Volatile
    private var stopping = false

    @Volatile
    private var useMicType = false

    private var sessionSettings: AppSettings? = null
    private var stagingFile: File? = null
    private var displayName: String = ""

    private val storageHandler = Handler(Looper.getMainLooper())
    private val storageCheck = object : Runnable {
        override fun run() {
            if (stopping) return
            val phase = RecordingStateHolder.state.value.phase
            if (phase != RecordingPhase.RECORDING && phase != RecordingPhase.PAUSED) return
            val free = StorageLocations.availableBytes(StorageLocations.stagingDir(applicationContext))
            if (free in 0 until LOW_STORAGE_THRESHOLD_BYTES) {
                Toast.makeText(applicationContext, "Storage almost full — stopping and saving", Toast.LENGTH_LONG).show()
                markFinalizing("Storage almost full — saving recording")
            } else {
                storageHandler.postDelayed(this, STORAGE_CHECK_INTERVAL_MS)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> handleStart(intent)
            ACTION_STOP -> {
                if (RecordingStateHolder.state.value.isActive) markFinalizing(null) else stopSelf()
            }
            ACTION_PAUSE -> handlePause()
            ACTION_RESUME -> handleResume()
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopStorageMonitor()
        val e = engine
        if (e != null) {
            engine = null
            // Unexpected destruction while a session is active: finalise off the main thread.
            Thread({
                try { e.stop() } catch (_: Throwable) {}
                try { stagingFile?.delete() } catch (_: Throwable) {}
            }, "opencorder-cleanup").apply { isDaemon = true }.start()
        }
        try { executor.shutdown() } catch (_: Throwable) {}
        super.onDestroy()
    }

    // ---------------------------------------------------------------------------------
    // Command handling (main thread)
    // ---------------------------------------------------------------------------------

    private fun handleStart(intent: Intent) {
        if (RecordingStateHolder.state.value.isActive) {
            // Already preparing/recording/saving: refresh the notification and ignore the duplicate.
            refreshNotificationForCurrentState()
            return
        }
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val data = IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent::class.java)
        val settings = SettingsStore.get(this).settings.value
        sessionSettings = settings
        useMicType = settings.config.audioSource == AudioSource.MICROPHONE
        stopping = false

        if (resultCode != Activity.RESULT_OK || data == null) {
            RecordingStateHolder.set(RecordingUiState(phase = RecordingPhase.ERROR, message = "Screen capture was not authorised."))
            stopSelf()
            return
        }

        displayName = defaultFileName()
        stagingFile = File(StorageLocations.stagingDir(applicationContext), "rec_${System.currentTimeMillis()}.mp4")
        RecordingStateHolder.set(RecordingUiState(phase = RecordingPhase.PREPARING, message = "Preparing recorder…", fileName = displayName))

        // The foreground service MUST be active before getMediaProjection on Android 10+,
        // and before the projection is used to create a VirtualDisplay on Android 14+.
        try {
            ensureForeground(buildNotification("Preparing recording…", null, paused = false, chronometer = false, elapsedMs = 0))
        } catch (t: Throwable) {
            failStart("Could not start the foreground recorder: ${t.message ?: t.javaClass.simpleName}")
            return
        }

        val manager = getSystemService(MediaProjectionManager::class.java)
        val mp = try {
            manager?.getMediaProjection(resultCode, data)
        } catch (t: Throwable) {
            null
        }
        if (mp == null) {
            failStart("Screen capture consent expired. Tap record and approve the system dialog again.")
            return
        }
        projection = mp
        executor.execute { startEngine(mp, settings) }
    }

    private fun handlePause() {
        val cur = RecordingStateHolder.state.value
        if (cur.phase != RecordingPhase.RECORDING) return
        val eng = engine ?: return
        eng.pause()
        val now = SystemClock.elapsedRealtime()
        val elapsed = cur.elapsedBeforePauseMs + (now - cur.startedAtRealtimeMs).coerceAtLeast(0L)
        RecordingStateHolder.set(
            cur.copy(phase = RecordingPhase.PAUSED, elapsedBeforePauseMs = elapsed, startedAtRealtimeMs = 0L, message = null)
        )
        ensureForeground(buildNotification("Recording paused", null, paused = true, chronometer = false, elapsedMs = elapsed))
    }

    private fun handleResume() {
        val cur = RecordingStateHolder.state.value
        if (cur.phase != RecordingPhase.PAUSED) return
        val eng = engine ?: return
        eng.resume()
        val now = SystemClock.elapsedRealtime()
        RecordingStateHolder.set(
            cur.copy(phase = RecordingPhase.RECORDING, startedAtRealtimeMs = now, message = null)
        )
        ensureForeground(
            buildNotification(
                "Recording screen", null, paused = false, chronometer = true,
                elapsedMs = cur.elapsedBeforePauseMs
            )
        )
    }

    private fun failStart(message: String) {
        try { stagingFile?.delete() } catch (_: Throwable) {}
        stagingFile = null
        RecordingStateHolder.set(RecordingUiState(phase = RecordingPhase.ERROR, message = message))
        try { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) } catch (_: Throwable) {}
        stopSelf()
    }

    /** Moves the session into FINALIZING and schedules [finalizeRecording] on the worker. */
    private fun markFinalizing(message: String?) {
        if (stopping) return
        stopping = true
        stopStorageMonitor()
        val cur = RecordingStateHolder.state.value
        val now = SystemClock.elapsedRealtime()
        val elapsed = cur.elapsedBeforePauseMs + if (cur.phase == RecordingPhase.RECORDING) {
            (now - cur.startedAtRealtimeMs).coerceAtLeast(0L)
        } else 0L
        RecordingStateHolder.set(
            cur.copy(
                phase = RecordingPhase.FINALIZING,
                elapsedBeforePauseMs = elapsed,
                startedAtRealtimeMs = 0L,
                message = message ?: "Saving recording…"
            )
        )
        try {
            ensureForeground(buildNotification("Saving recording…", null, paused = false, chronometer = false, elapsedMs = elapsed))
        } catch (_: Throwable) {
        }
        executor.execute { finalizeRecording() }
    }

    // ---------------------------------------------------------------------------------
    // Worker thread
    // ---------------------------------------------------------------------------------

    private fun startEngine(mp: MediaProjection, settings: AppSettings) {
        try {
            val (dw, dh) = currentDisplaySize()
            val config = settings.config
            val selection = EncoderSelector.selectVideoEncoder(
                displayWidth = dw,
                displayHeight = dh,
                orientation = config.orientation,
                requestedShortEdge = config.effectiveShortEdge(),
                requestedFps = config.effectiveFps(),
                requestedBitrate = config.effectiveVideoBitrate()
            )
            val resolved = ResolvedRecordingConfig(
                width = selection.width,
                height = selection.height,
                fps = selection.fps,
                videoBitrate = selection.bitrate,
                audioSource = config.audioSource,
                audioBitrate = config.effectiveAudioBitrate()
            )
            val file = stagingFile ?: throw IllegalStateException("No staging file")
            val eng = RecordingEngine(
                context = applicationContext,
                projection = mp,
                selection = selection,
                resolved = resolved,
                outputFile = file,
                listener = engineListener
            )
            engine = eng
            eng.start()
        } catch (t: Throwable) {
            if (!stopping) {
                val msg = t.message ?: t.javaClass.simpleName
                mainHandler.post {
                    if (!stopping) {
                        try { stagingFile?.delete() } catch (_: Throwable) {}
                        RecordingStateHolder.set(RecordingUiState(phase = RecordingPhase.ERROR, message = "Could not start recording: $msg"))
                        try { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) } catch (_: Throwable) {}
                        stopSelf()
                    }
                }
            }
        }
    }

    private val engineListener = object : RecordingEngine.Listener {
        override fun onEngineStarted(info: RecordingEngine.StartedInfo) {
            mainHandler.post {
                if (stopping) return@post
                val settings = sessionSettings
                val audioLabel = audioLabelFor(settings?.config?.audioSource ?: AudioSource.NONE, info.audioActive)
                RecordingStateHolder.set(
                    RecordingUiState(
                        phase = RecordingPhase.RECORDING,
                        startedAtRealtimeMs = SystemClock.elapsedRealtime(),
                        elapsedBeforePauseMs = 0L,
                        width = info.width,
                        height = info.height,
                        fps = info.fps,
                        videoBitrate = info.bitrate,
                        audioLabel = audioLabel,
                        fileName = displayName,
                        message = info.audioNote,
                        savedEntryId = null
                    )
                )
                ensureForeground(
                    buildNotification(
                        "Recording screen",
                        "${info.width}×${info.height} · ${info.fps} fps · $audioLabel",
                        paused = false, chronometer = true, elapsedMs = 0
                    )
                )
                startStorageMonitor()
                if (info.audioNote != null) {
                    Toast.makeText(applicationContext, info.audioNote, Toast.LENGTH_LONG).show()
                }
            }
        }

        override fun onEngineWarning(message: String) {
            mainHandler.post { Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show() }
        }

        override fun onEngineFailed(message: String) {
            mainHandler.post {
                if (stopping) return@post
                Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
                markFinalizing(message)
            }
        }

        override fun onEngineStoppedBySystem() {
            mainHandler.post {
                if (stopping) return@post
                markFinalizing("Screen capture was stopped by the system")
            }
        }
    }

    private fun finalizeRecording() {
        val eng = engine
        engine = null
        val file = stagingFile
        val settings = sessionSettings
        var result: RecordingEngine.Result? = null
        var stopError: String? = null
        if (eng != null) {
            try {
                result = eng.stop()
            } catch (t: Throwable) {
                stopError = t.message ?: t.javaClass.simpleName
            }
        }
        try { projection?.stop() } catch (_: Throwable) {}
        projection = null

        if (result != null && result.success && file != null && settings != null) {
            try {
                val published = RecordingPublisher.publish(applicationContext, file, settings, displayName)
                val entry = RecordingEntry(
                    id = UUID.randomUUID().toString(),
                    name = published.displayName,
                    uri = published.uri,
                    isFile = published.isFile,
                    sizeBytes = result.sizeBytes,
                    durationMs = result.durationMs,
                    width = result.width,
                    height = result.height,
                    createdAtMs = System.currentTimeMillis(),
                    locationKind = published.locationKind,
                    audioLabel = audioLabelFor(settings.config.audioSource, result.audioActive)
                )
                RecordingsRepository.add(applicationContext, entry)
                val note = published.warning
                    ?: if (!result.audioActive && settings.config.audioSource != AudioSource.NONE) {
                        "Audio was unavailable, so the recording was saved without sound."
                    } else null
                completeFinished(RecordingPhase.IDLE, note ?: "Saved: ${published.displayName}", entry.id, "Saved: ${published.displayName}")
            } catch (t: Throwable) {
                try { file.delete() } catch (_: Throwable) {}
                completeFinished(RecordingPhase.ERROR, "Could not save the recording: ${t.message ?: "storage error"}", null, null)
            }
        } else {
            try { file?.delete() } catch (_: Throwable) {}
            completeFinished(RecordingPhase.ERROR, stopError ?: result?.error ?: "Recording failed", null, null)
        }
    }

    private fun completeFinished(phase: RecordingPhase, message: String?, savedEntryId: String?, toast: String?) {
        mainHandler.post {
            displayName = ""
            sessionSettings = null
            stagingFile = null
            RecordingStateHolder.set(RecordingUiState(phase = phase, message = message, savedEntryId = savedEntryId))
            try { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) } catch (_: Throwable) {}
            if (toast != null) Toast.makeText(applicationContext, toast, Toast.LENGTH_SHORT).show()
            stopSelf()
        }
    }

    private fun currentDisplaySize(): Pair<Int, Int> {
        return try {
            val wm = getSystemService(WindowManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val b: Rect = wm.currentWindowMetrics.bounds
                if (b.width() > 0 && b.height() > 0) b.width() to b.height() else fallbackSize()
            } else {
                val dm = DisplayMetrics()
                @Suppress("DEPRECATION")
                wm.defaultDisplay.getRealMetrics(dm)
                if (dm.widthPixels > 0 && dm.heightPixels > 0) dm.widthPixels to dm.heightPixels else fallbackSize()
            }
        } catch (_: Throwable) {
            fallbackSize()
        }
    }

    private fun fallbackSize(): Pair<Int, Int> {
        val dm = resources.displayMetrics
        return dm.widthPixels to dm.heightPixels
    }

    // ---------------------------------------------------------------------------------
    // Notifications
    // ---------------------------------------------------------------------------------

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(CHANNEL_ID, "Recording", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shows recording status with pause and stop controls"
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(channel)
    }

    private fun ensureForeground(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var t = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            // The microphone foreground-service type is only applied on API 30+; on API 29 the
            // mediaProjection type is sufficient and microphone capture still works with RECORD_AUDIO.
            if (useMicType && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            t
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun refreshNotificationForCurrentState() {
        val cur = RecordingStateHolder.state.value
        val elapsed = cur.elapsedMs()
        val n = when (cur.phase) {
            RecordingPhase.PAUSED -> buildNotification("Recording paused", null, paused = true, chronometer = false, elapsedMs = elapsed)
            RecordingPhase.RECORDING -> buildNotification(
                "Recording screen", "${cur.width}×${cur.height} · ${cur.fps} fps · ${cur.audioLabel}",
                paused = false, chronometer = true, elapsedMs = elapsed
            )
            RecordingPhase.PREPARING -> buildNotification("Preparing recording…", null, paused = false, chronometer = false, elapsedMs = 0)
            else -> buildNotification("Saving recording…", null, paused = false, chronometer = false, elapsedMs = elapsed)
        }
        try { ensureForeground(n) } catch (_: Throwable) {}
    }

    private fun buildNotification(
        title: String,
        text: String?,
        paused: Boolean,
        chronometer: Boolean,
        elapsedMs: Long
    ): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, RecordingService::class.java).setAction(ACTION_STOP), flags
        )
        val toggleIntent = PendingIntent.getService(
            this, 2,
            Intent(this, RecordingService::class.java).setAction(if (paused) ACTION_RESUME else ACTION_PAUSE), flags
        )
        val contentIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            flags
        )
        val totalElapsed = elapsedMs
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_record)
            .setContentTitle(title)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(0, if (paused) "Resume" else "Pause", toggleIntent)
            .addAction(0, "Stop", stopIntent)
        if (!text.isNullOrEmpty()) builder.setContentText(text)
        if (chronometer) {
            builder.setWhen(System.currentTimeMillis() - totalElapsed).setUsesChronometer(true).setShowWhen(true)
        } else {
            builder.setShowWhen(false)
        }
        return builder.build()
    }

    // ---------------------------------------------------------------------------------
    // Storage monitoring
    // ---------------------------------------------------------------------------------

    private fun startStorageMonitor() {
        storageHandler.removeCallbacks(storageCheck)
        storageHandler.postDelayed(storageCheck, STORAGE_CHECK_INTERVAL_MS)
    }

    private fun stopStorageMonitor() {
        storageHandler.removeCallbacks(storageCheck)
    }

    private fun defaultFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return "Opencorder_$stamp.mp4"
    }

    private fun audioLabelFor(source: AudioSource, active: Boolean): String {
        if (source == AudioSource.NONE) return "No audio"
        return if (active) source.shortLabel else "No audio"
    }

    companion object {
        const val ACTION_START = "com.opencorder.app.action.START_RECORDING"
        const val ACTION_STOP = "com.opencorder.app.action.STOP_RECORDING"
        const val ACTION_PAUSE = "com.opencorder.app.action.PAUSE_RECORDING"
        const val ACTION_RESUME = "com.opencorder.app.action.RESUME_RECORDING"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        const val NOTIFICATION_ID = 4201
        const val CHANNEL_ID = "opencorder_recording"

        /** Stop gracefully when less than this remains on the recording volume. */
        const val LOW_STORAGE_THRESHOLD_BYTES = 50L * 1024 * 1024
        private const val STORAGE_CHECK_INTERVAL_MS = 5_000L

        /** Requires a MediaProjection consent result; must be called while the app is visible. */
        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, RecordingService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_RESULT_DATA, data)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) = sendControl(context, ACTION_STOP)
        fun pause(context: Context) = sendControl(context, ACTION_PAUSE)
        fun resume(context: Context) = sendControl(context, ACTION_RESUME)

        private fun sendControl(context: Context, action: String) {
            val intent = Intent(context, RecordingService::class.java).setAction(action)
            try {
                context.startService(intent)
            } catch (_: IllegalStateException) {
                ContextCompat.startForegroundService(context, intent)
            }
        }
    }
}
