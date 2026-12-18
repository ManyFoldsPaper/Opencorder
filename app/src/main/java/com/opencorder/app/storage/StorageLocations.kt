package com.opencorder.app.storage

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import java.io.File

data class RemovableVolume(
    val id: String,
    val label: String,
    val path: String?,
    val mounted: Boolean
)

/** Filesystem helpers shared by the service, publisher and UI. */
object StorageLocations {

    /** App-private library directory. No storage permission is required on any supported version. */
    fun appLibraryDir(context: Context): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: File(context.filesDir, "recordings")
        val dir = File(base, "Opencorder")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /** Temporary location where the engine writes while recording. Same volume as the app library. */
    fun stagingDir(context: Context): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
        val dir = File(base, ".staging")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /** Removable (non-primary) volumes known to the StorageManager. */
    fun removableVolumes(context: Context): List<RemovableVolume> {
        val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager ?: return emptyList()
        return try {
            sm.storageVolumes.mapNotNull { v: StorageVolume ->
                if (!v.isRemovable) return@mapNotNull null
                val path = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    try {
                        v.directory?.absolutePath
                    } catch (_: Throwable) {
                        null
                    }
                } else {
                    null
                }
                RemovableVolume(
                    id = v.uuid ?: v.getDescription(context),
                    label = v.getDescription(context) ?: "SD card",
                    path = path,
                    mounted = v.state == Environment.MEDIA_MOUNTED
                )
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun availableBytes(dir: File): Long = try {
        val target = if (dir.exists()) dir else generateSequence(dir) { it.parentFile }.firstOrNull { it.exists() } ?: dir
        StatFs(target.absolutePath).availableBytes
    } catch (_: Throwable) {
        -1L
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "unknown"
        val kb = 1024.0
        return when {
            bytes >= kb * kb * kb -> String.format(java.util.Locale.US, "%.2f GB", bytes / (kb * kb * kb))
            bytes >= kb * kb -> String.format(java.util.Locale.US, "%.1f MB", bytes / (kb * kb))
            bytes >= kb -> String.format(java.util.Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }
}
