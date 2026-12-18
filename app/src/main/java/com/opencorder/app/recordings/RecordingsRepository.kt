package com.opencorder.app.recordings

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.opencorder.app.core.StorageKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class RecordingEntry(
    val id: String,
    val name: String,
    /** Absolute file path when [isFile] is true, otherwise a content:// URI string. */
    val uri: String,
    val isFile: Boolean,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val createdAtMs: Long,
    val locationKind: StorageKind,
    val audioLabel: String
)

/**
 * Persistent recordings library. The index lives in a small JSON file inside the app's
 * private files directory; the recordings themselves stay wherever the user chose.
 * All methods perform disk/ContentResolver I/O, so call them off the main thread.
 */
object RecordingsRepository {

    private val lock = Any()
    private val _entries = MutableStateFlow<List<RecordingEntry>>(emptyList())
    val entries: StateFlow<List<RecordingEntry>> = _entries.asStateFlow()

    private fun indexFile(context: Context): File = File(context.filesDir, "library.json")

    fun load(context: Context) {
        synchronized(lock) {
            val loaded = readIndex(context)
            val existing = loaded.filter { exists(context, it) }
            _entries.value = existing.sortedByDescending { it.createdAtMs }
            if (existing.size != loaded.size) persist(context, existing)
            cleanupStaging(context)
        }
    }

    /** Deletes leftovers from interrupted recordings (they are incomplete by definition). */
    private fun cleanupStaging(context: Context) {
        try {
            val dir = com.opencorder.app.storage.StorageLocations.stagingDir(context)
            dir.listFiles()?.forEach { f -> if (f.isFile) f.delete() }
        } catch (_: Throwable) {
        }
    }

    fun add(context: Context, entry: RecordingEntry) {
        synchronized(lock) {
            val next = listOf(entry) + _entries.value.filter { it.id != entry.id }
            _entries.value = next.sortedByDescending { it.createdAtMs }
            persist(context, _entries.value)
        }
    }

    fun delete(context: Context, entry: RecordingEntry): Boolean {
        val deleted = try {
            if (entry.isFile) {
                val f = File(entry.uri)
                !f.exists() || f.delete()
            } else {
                val uri = Uri.parse(entry.uri)
                var ok = try { context.contentResolver.delete(uri, null, null) > 0 } catch (_: Throwable) { false }
                if (!ok) {
                    ok = try { DocumentsContract.deleteDocument(context.contentResolver, uri) } catch (_: Throwable) { false }
                }
                if (!ok) {
                    // MediaStore rows are sometimes already gone; treat a missing file as deleted.
                    ok = !exists(context, entry)
                }
                ok
            }
        } catch (_: Throwable) {
            false
        }
        if (!deleted) return false
        synchronized(lock) {
            _entries.value = _entries.value.filter { it.id != entry.id }
            persist(context, _entries.value)
        }
        return true
    }

    /**
     * Renames a recording. [rawName] may or may not end in .mp4; the extension is enforced.
     * Returns the updated entry, or null (with [errorOut]) when the rename failed.
     */
    fun rename(context: Context, entry: RecordingEntry, rawName: String): RecordingEntry? {
        val newName = com.opencorder.app.storage.RecordingPublisher.ensureMp4(rawName)
        if (newName == entry.name) return entry
        var updated: RecordingEntry? = null
        try {
            if (entry.isFile) {
                val source = File(entry.uri)
                val target = File(source.parentFile, newName)
                if (target.exists()) return null
                if (source.renameTo(target)) updated = entry.copy(name = newName, uri = target.absolutePath)
            } else {
                val uri = Uri.parse(entry.uri)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, newName) }
                    val rows = try { context.contentResolver.update(uri, values, null, null) } catch (_: Throwable) { 0 }
                    if (rows > 0) updated = entry.copy(name = newName)
                }
                if (updated == null) {
                    val renamedUri = try { DocumentsContract.renameDocument(context.contentResolver, uri, newName) } catch (_: Throwable) { null }
                    if (renamedUri != null) updated = entry.copy(name = newName, uri = renamedUri.toString())
                }
            }
        } catch (_: Throwable) {
            updated = null
        }
        val result = updated ?: return null
        synchronized(lock) {
            _entries.value = _entries.value.map { if (it.id == entry.id) result else it }
            persist(context, _entries.value)
        }
        return result
    }

    /** Resolves an entry to a URI that can be granted to other apps for playback or sharing. */
    fun shareableUri(context: Context, entry: RecordingEntry): Uri {
        if (!entry.isFile) return Uri.parse(entry.uri)
        val file = File(entry.uri)
        return try {
            FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        } catch (_: Throwable) {
            Uri.fromFile(file)
        }
    }

    private fun exists(context: Context, entry: RecordingEntry): Boolean {
        return try {
            if (entry.isFile) {
                val f = File(entry.uri)
                f.exists() && f.length() > 0
            } else {
                val uri = Uri.parse(entry.uri)
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun readIndex(context: Context): List<RecordingEntry> {
        val file = indexFile(context)
        if (!file.exists()) return emptyList()
        return try {
            val array = JSONArray(file.readText())
            val out = ArrayList<RecordingEntry>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                out.add(
                    RecordingEntry(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        uri = o.optString("uri"),
                        isFile = o.optBoolean("isFile", false),
                        sizeBytes = o.optLong("sizeBytes"),
                        durationMs = o.optLong("durationMs"),
                        width = o.optInt("width"),
                        height = o.optInt("height"),
                        createdAtMs = o.optLong("createdAtMs"),
                        locationKind = StorageKind.fromKey(o.optString("locationKind")),
                        audioLabel = o.optString("audioLabel")
                    )
                )
            }
            out.filter { it.id.isNotEmpty() && it.uri.isNotEmpty() }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun persist(context: Context, entries: List<RecordingEntry>) {
        try {
            val array = JSONArray()
            for (e in entries) {
                array.put(
                    JSONObject().apply {
                        put("id", e.id)
                        put("name", e.name)
                        put("uri", e.uri)
                        put("isFile", e.isFile)
                        put("sizeBytes", e.sizeBytes)
                        put("durationMs", e.durationMs)
                        put("width", e.width)
                        put("height", e.height)
                        put("createdAtMs", e.createdAtMs)
                        put("locationKind", e.locationKind.key)
                        put("audioLabel", e.audioLabel)
                    }
                )
            }
            val file = indexFile(context)
            val tmp = File(file.parentFile, "library.json.tmp")
            tmp.writeText(array.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(array.toString())
                tmp.delete()
            }
        } catch (_: Throwable) {
        }
    }
}
