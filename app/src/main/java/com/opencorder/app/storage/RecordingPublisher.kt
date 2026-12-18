package com.opencorder.app.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.opencorder.app.core.StorageKind
import com.opencorder.app.settings.AppSettings
import java.io.File

/**
 * Publishes a finished staging file to the user-selected destination.
 *
 * Recording always happens in app-private staging storage first. Publishing is a
 * separate step so that a removed SD card, a revoked URI permission or a MediaStore
 * failure can never corrupt the recording: in every failure case the file is moved to
 * the app library instead and the caller is told that a fallback happened.
 */
object RecordingPublisher {

    data class PublishResult(
        val uri: String,
        val isFile: Boolean,
        val displayName: String,
        val locationKind: StorageKind,
        val locationLabel: String,
        val fallbackUsed: Boolean,
        val warning: String?
    )

    fun publish(
        context: Context,
        stagingFile: File,
        settings: AppSettings,
        preferredName: String
    ): PublishResult {
        val name = ensureMp4(preferredName)
        if (!stagingFile.exists() || stagingFile.length() == 0L) {
            throw IllegalStateException("Recording file is missing or empty")
        }
        return when (settings.storageKind) {
            StorageKind.APP_LIBRARY -> publishAppLibrary(context, stagingFile, name, fallback = false, warning = null)
            StorageKind.SHARED_MOVIES -> {
                try {
                    publishSharedMovies(context, stagingFile, name)
                } catch (t: Throwable) {
                    publishAppLibrary(
                        context, stagingFile, name, fallback = true,
                        warning = "Could not save to Shared Movies (${t.message ?: "storage error"}). Saved in the app library instead."
                    )
                }
            }
            StorageKind.SD_TREE -> {
                val tree = settings.sdTreeUri
                if (tree.isNullOrBlank()) {
                    publishAppLibrary(
                        context, stagingFile, name, fallback = true,
                        warning = "No SD card folder selected. Saved in the app library instead."
                    )
                } else {
                    try {
                        publishToTree(context, stagingFile, Uri.parse(tree), name)
                    } catch (t: Throwable) {
                        publishAppLibrary(
                            context, stagingFile, name, fallback = true,
                            warning = "Could not save to the SD card folder (${t.message ?: "SD card unavailable"}). Saved in the app library instead."
                        )
                    }
                }
            }
        }
    }

    private fun publishAppLibrary(
        context: Context,
        stagingFile: File,
        preferredName: String,
        fallback: Boolean,
        warning: String?
    ): PublishResult {
        val dir = StorageLocations.appLibraryDir(context)
        val name = uniqueFileName(dir, preferredName)
        val target = File(dir, name)
        if (!moveFile(stagingFile, target)) {
            throw IllegalStateException("Could not move the recording into the app library")
        }
        return PublishResult(
            uri = target.absolutePath,
            isFile = true,
            displayName = name,
            locationKind = StorageKind.APP_LIBRARY,
            locationLabel = "App library",
            fallbackUsed = fallback,
            warning = warning
        )
    }

    private fun publishSharedMovies(context: Context, stagingFile: File, preferredName: String): PublishResult {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, preferredName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Opencorder")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: throw IllegalStateException("MediaStore insert failed")
            try {
                resolver.openOutputStream(uri, "w")?.use { out ->
                    stagingFile.inputStream().use { input -> input.copyTo(out, BUFFER_SIZE) }
                } ?: throw IllegalStateException("Cannot open MediaStore output")
                val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            } catch (t: Throwable) {
                try { resolver.delete(uri, null, null) } catch (_: Throwable) {}
                throw t
            }
            val actualName = queryDisplayName(context, uri) ?: preferredName
            stagingFile.delete()
            return PublishResult(
                uri = uri.toString(),
                isFile = false,
                displayName = actualName,
                locationKind = StorageKind.SHARED_MOVIES,
                locationLabel = "Movies/Opencorder",
                fallbackUsed = false,
                warning = null
            )
        }

        // Android 8–9 (legacy external storage): requires WRITE_EXTERNAL_STORAGE, checked by the UI.
        @Suppress("DEPRECATION")
        val publicDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Opencorder")
        if (!publicDir.exists() && !publicDir.mkdirs()) {
            throw IllegalStateException("Cannot create Movies/Opencorder")
        }
        val name = uniqueFileName(publicDir, preferredName)
        val target = File(publicDir, name)
        if (!moveFile(stagingFile, target)) {
            throw IllegalStateException("Cannot write to public Movies directory")
        }
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DATA, target.absolutePath)
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.TITLE, name.removeSuffix(".mp4"))
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.DATE_ADDED, System.currentTimeMillis() / 1000)
        }
        val uri = try {
            resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        } catch (_: Throwable) {
            null
        }
        if (uri == null) {
            // The file is safely in the public folder; remove it and let the caller fall back.
            target.delete()
            throw IllegalStateException("MediaStore is unavailable")
        }
        return PublishResult(
            uri = uri.toString(),
            isFile = false,
            displayName = name,
            locationKind = StorageKind.SHARED_MOVIES,
            locationLabel = "Movies/Opencorder",
            fallbackUsed = false,
            warning = null
        )
    }

    private fun publishToTree(context: Context, stagingFile: File, treeUri: Uri, preferredName: String): PublishResult {
        val resolver = context.contentResolver
        val hasPermission = resolver.persistedUriPermissions.any {
            it.uri == treeUri && it.isWritePermission
        }
        if (!hasPermission) throw SecurityException("Write permission for the selected folder was revoked")
        val parentDoc = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        val created = DocumentsContract.createDocument(resolver, parentDoc, "video/mp4", preferredName)
            ?: throw IllegalStateException("The SD card rejected the new file")
        try {
            resolver.openOutputStream(created, "w")?.use { out ->
                stagingFile.inputStream().use { input -> input.copyTo(out, BUFFER_SIZE) }
            } ?: throw IllegalStateException("Cannot open SD card output")
        } catch (t: Throwable) {
            try { DocumentsContract.deleteDocument(resolver, created) } catch (_: Throwable) {}
            throw t
        }
        stagingFile.delete()
        val actualName = queryDisplayName(context, created) ?: preferredName
        return PublishResult(
            uri = created.toString(),
            isFile = false,
            displayName = actualName,
            locationKind = StorageKind.SD_TREE,
            locationLabel = "SD card folder",
            fallbackUsed = false,
            warning = null
        )
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun moveFile(source: File, target: File): Boolean {
        if (source.renameTo(target)) return true
        return try {
            source.inputStream().use { input ->
                target.outputStream().use { out -> input.copyTo(out, BUFFER_SIZE) }
            }
            source.delete()
            true
        } catch (_: Throwable) {
            try { target.delete() } catch (_: Throwable) {}
            false
        }
    }

    fun uniqueFileName(dir: File, name: String): String {
        if (!File(dir, name).exists()) return name
        val base = name.removeSuffix(".mp4")
        var i = 2
        while (i < 10_000) {
            val candidate = "${base}_$i.mp4"
            if (!File(dir, candidate).exists()) return candidate
            i++
        }
        return "${base}_${System.currentTimeMillis()}.mp4"
    }

    fun ensureMp4(name: String): String {
        val cleaned = sanitizeFileName(name).removeSuffix(".mp4")
        return "$cleaned.mp4"
    }

    /** Strips path separators and characters that are invalid in common filesystems. */
    fun sanitizeFileName(raw: String): String {
        var s = raw.trim().replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_")
        s = s.trim('.')
        if (s.isEmpty()) s = "Opencorder_recording"
        if (s.length > 120) s = s.take(120)
        return s
    }

    private const val BUFFER_SIZE = 128 * 1024
}
