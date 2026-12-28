package com.z3rotheone.avt.media

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.edit
import com.z3rotheone.avt.video.SizeCap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

data class SavedFile(
    val name: String,
    val uri: Uri,
    val seconds: Double,
    val bytes: Long,
    val mime: String
)

/** Where finished files go, and the list of what was saved lately. */
class Storage(private val context: Context) {
    private val prefs = context.getSharedPreferences("avt", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver

    var folder: Uri?
        get() = prefs.getString("folder", null)?.let(Uri::parse)
        private set(value) = prefs.edit { putString("folder", value?.toString()) }

    fun chooseFolder(uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        resolver.takePersistableUriPermission(uri, flags)
        val old = folder
        folder = uri
        if (old != null && old != uri) runCatching { resolver.releasePersistableUriPermission(old, flags) }
    }

    fun useDefaultFolder() {
        folder = null
    }

    /** Readable name for the save folder, such as "Music/AVT". */
    fun folderLabel(video: Boolean = false): String {
        val uri = folder ?: return if (video) DEFAULT_VIDEO_LABEL else DEFAULT_LABEL
        val id = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return "Chosen folder"
        val path = id.substringAfter(':', "")
        val volume = id.substringBefore(':')
        return when {
            volume == "primary" && path.isEmpty() -> "Phone storage"
            volume == "primary" -> path
            path.isEmpty() -> "SD card"
            path.startsWith("/") -> path.substringAfterLast('/')
            uri.authority == "com.android.externalstorage.documents" -> "SD card/$path"
            else -> path.substringAfterLast('/')
        }
    }

    class Saved(val file: SavedFile, val usedFallback: Boolean)

    /** Copies [src] to the save folder. If that folder is gone, uses the default one instead. */
    fun save(src: File, name: String, mime: String, seconds: Double): Saved {
        val tree = folder
        if (tree != null) {
            val uri = runCatching { saveToTree(src, tree, name, mime) }.getOrNull()
            if (uri != null) return Saved(remember(src, uri, name, mime, seconds), false)
        }
        val uri = saveToLibrary(src, name, mime)
        return Saved(remember(src, uri, name, mime, seconds), tree != null)
    }

    private fun saveToTree(src: File, tree: Uri, name: String, mime: String): Uri? {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val doc = DocumentsContract.createDocument(resolver, parent, mime, name) ?: return null
        try {
            copy(src, doc)
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, doc) }
            throw e
        }
        return doc
    }

    private fun saveToLibrary(src: File, name: String, mime: String): Uri {
        val video = mime.startsWith("video/")
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, if (video) DEFAULT_VIDEO_LABEL else DEFAULT_LABEL)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val volume = MediaStore.VOLUME_EXTERNAL_PRIMARY
        val table = if (video) MediaStore.Video.Media.getContentUri(volume)
        else MediaStore.Audio.Media.getContentUri(volume)
        val uri = resolver.insert(table, values)
            ?: throw IOException("Couldn't create the file. Pick a different save folder and try again.")
        try {
            copy(src, uri)
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return uri
    }

    private fun copy(src: File, dst: Uri) {
        val out = resolver.openOutputStream(dst, "w") ?: throw IOException("Couldn't write to the save folder.")
        out.use { o -> src.inputStream().use { it.copyTo(o, 1 shl 16) } }
    }

    /** The name the file really got: Android adds "(1)" when the name is taken. */
    fun displayName(uri: Uri): String? = runCatching {
        if (uri.scheme == "file") return@runCatching uri.lastPathSegment
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    fun exists(uri: Uri): Boolean =
        runCatching { resolver.openFileDescriptor(uri, "r")?.use { true } ?: false }.getOrDefault(false)

    private fun remember(src: File, uri: Uri, name: String, mime: String, seconds: Double): SavedFile {
        val f = SavedFile(displayName(uri) ?: name, uri, seconds, src.length(), mime)
        writeRecent((listOf(f) + recent().filter { it.uri != uri }).take(MAX_RECENT))
        return f
    }

    fun forget(uri: Uri) = writeRecent(recent().filter { it.uri != uri })

    fun recent(): List<SavedFile> = runCatching {
        val a = JSONArray(prefs.getString("recent", "[]"))
        List(a.length()) {
            val o = a.getJSONObject(it)
            SavedFile(
                o.getString("name"), Uri.parse(o.getString("uri")),
                o.getDouble("seconds"), o.getLong("bytes"), o.getString("mime")
            )
        }
    }.getOrDefault(emptyList())

    private fun writeRecent(list: List<SavedFile>) {
        val a = JSONArray()
        list.forEach {
            a.put(
                JSONObject().put("name", it.name).put("uri", it.uri.toString())
                    .put("seconds", it.seconds).put("bytes", it.bytes).put("mime", it.mime)
            )
        }
        prefs.edit { putString("recent", a.toString()) }
    }

    var format: OutFormat
        get() = prefs.getString("format", null)?.let { n -> OutFormat.entries.find { it.name == n } } ?: OutFormat.MP3
        set(v) = prefs.edit { putString("format", v.name) }

    var quality: Quality
        get() = prefs.getString("quality", null)?.let { n -> Quality.entries.find { it.name == n } } ?: Quality.BEST
        set(v) = prefs.edit { putString("quality", v.name) }

    /** The size button used last time, so the next save starts there. */
    var videoCap: SizeCap
        get() = prefs.getString("video_cap", null)?.let { n -> SizeCap.entries.find { it.name == n } } ?: SizeCap.NONE
        set(v) = prefs.edit { putString("video_cap", v.name) }

    companion object {
        // Android keeps these two apart: it won't take a video in Music or a song in Movies.
        const val DEFAULT_LABEL = "Music/AVT"
        const val DEFAULT_VIDEO_LABEL = "Movies/AVT"
        private const val MAX_RECENT = 30

        /** Strips characters Android won't allow in file names. */
        fun cleanName(raw: String): String =
            raw.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ")
                .trim().trim('.').take(120).trim().ifEmpty { "audio" }
    }
}
