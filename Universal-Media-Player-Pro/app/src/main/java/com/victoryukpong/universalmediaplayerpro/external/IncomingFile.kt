package com.victoryukpong.universalmediaplayerpro.external

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.victoryukpong.universalmediaplayerpro.media.DecoderRegistry
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.model.SourceType
import com.victoryukpong.universalmediaplayerpro.storage.LocalFileRepository
import java.io.File

/** A file another app asked us to open or sent through Share. */
class Incoming(val entry: FileEntry, val hint: String?)

object IncomingFile {
    fun from(context: Context, intent: Intent?): Incoming? = runCatching {
        val uri = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> @Suppress("DEPRECATION") (intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE ->
                @Suppress("DEPRECATION") intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.firstOrNull()
            else -> null
        } ?: return null
        if (uri.scheme != "content" && uri.scheme != "file") return null
        // Never show our own private files because another app pointed at them.
        if (uri.authority?.startsWith(context.packageName) == true) return null

        var name: String? = null
        var size = -1L
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val n = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val s = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (n >= 0) name = cursor.getString(n)
                    if (s >= 0 && !cursor.isNull(s)) size = cursor.getLong(s)
                }
            }
        }

        // With the real file we can also reach the pictures, scripts and textures beside it.
        realFile(context, uri)?.takeIf { file ->
            file.isFile && file.canRead() && (size < 0 || file.length() == size) && (name == null || file.name == name)
        }?.let { return Incoming(LocalFileRepository(context).entryFor(it), null) }
        if (uri.scheme == "file") return null

        val mime = intent?.type ?: context.contentResolver.getType(uri) ?: "application/octet-stream"
        var display = name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Shared file"
        if ('.' !in display) extensionFor(mime)?.let { display = "$display.$it" }
        val entry = FileEntry(
            uri = uri, displayName = display, mimeType = mime, sizeBytes = size, lastModifiedMs = 0,
            kind = DecoderRegistry.classify(display, mime, false), isDirectory = false, sourceType = SourceType.SAF
        )
        val needsNeighbours = entry.extension in setOf("html", "htm", "xhtml", "gltf", "obj", "fbx", "dae")
        Incoming(
            entry,
            if (needsNeighbours) "Only this one file was shared, so files beside it may be missing. " +
                "Allow “All files access” on the Files tab, or open it from there." else null
        )
    }.getOrNull()

    private fun extensionFor(mime: String): String? = when (mime) {
        "multipart/related", "message/rfc822", "application/x-mimearchive", "application/x-mht" -> "mhtml"
        "model/gltf-binary" -> "glb"
        "model/gltf+json" -> "gltf"
        else -> MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
    }

    /** The file behind [uri] on shared storage, when we are allowed to read it directly. */
    private fun realFile(context: Context, uri: Uri): File? = runCatching {
        if (uri.scheme != "file" && !LocalFileRepository(context).hasAllFilesAccess()) return null
        val path: String? = when {
            uri.scheme == "file" -> uri.path
            uri.authority == "com.android.externalstorage.documents" -> {
                val id = DocumentsContract.getDocumentId(uri)
                val volume = id.substringBefore(':')
                val relative = id.substringAfter(':', "")
                @Suppress("DEPRECATION")
                val root = if (volume == "primary") Environment.getExternalStorageDirectory().path else "/storage/$volume"
                "$root/$relative"
            }
            else -> dataColumn(context, uri) ?: uri.path?.let { p ->
                // Many file managers put the whole path inside their address.
                p.indexOf("/storage/").takeIf { it >= 0 }?.let { p.substring(it) }
            }
        }
        val file = File(path ?: return null).canonicalFile
        // Only shared storage: no app private folders, ours or anyone's.
        val inShared = file.path.startsWith("/storage/") || file.path.startsWith("/sdcard/")
        file.takeIf { inShared && "/Android/data/" !in it.path }
    }.getOrNull()

    private fun dataColumn(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf("_data"), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()
}
