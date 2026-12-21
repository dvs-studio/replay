package com.victoryukpong.universalmediaplayerpro.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.victoryukpong.universalmediaplayerpro.media.DecoderRegistry
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.model.SavedTreeGrant
import com.victoryukpong.universalmediaplayerpro.model.SourceType
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Storage Access Framework repository backed by DocumentsContract cursors and streaming I/O.
 * Avoids broad storage permissions and never calls DocumentFile.listFiles() recursively.
 */
class DocumentTreeRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences("ump_pro_storage", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver

    fun saveTree(uri: Uri, takeWriteIfAvailable: Boolean = true) {
        val desiredFlags = if (takeWriteIfAvailable) {
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        } else {
            Intent.FLAG_GRANT_READ_URI_PERMISSION
        }
        try {
            resolver.takePersistableUriPermission(uri, desiredFlags)
        } catch (_: SecurityException) {
            try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
                // Provider may not offer persistable grants; session-level access may still work.
            }
        }
        val list = savedTreeUris().toMutableList()
        val key = uri.toString()
        list.remove(key)
        list.add(0, key)
        prefs.edit()
            .putString(KEY_ACTIVE_TREE, key)
            .putStringSet(KEY_TREE_SET, list.toSet())
            .apply()
    }

    fun removeTree(uri: Uri) {
        val key = uri.toString()
        val nextSet = savedTreeUris().filterNot { it == key }.toSet()
        val nextActive = if (prefs.getString(KEY_ACTIVE_TREE, null) == key) nextSet.firstOrNull() else prefs.getString(KEY_ACTIVE_TREE, null)
        runCatching {
            resolver.releasePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        prefs.edit()
            .putString(KEY_ACTIVE_TREE, nextActive)
            .putStringSet(KEY_TREE_SET, nextSet)
            .apply()
    }

    fun savedTreeUri(): Uri? = prefs.getString(KEY_ACTIVE_TREE, null)?.let(Uri::parse)

    fun savedTreeLabel(): String? = savedTreeUri()?.let(::displayName)

    fun savedTreeUris(): List<String> {
        val set = prefs.getStringSet(KEY_TREE_SET, emptySet()).orEmpty().toMutableList()
        val active = prefs.getString(KEY_ACTIVE_TREE, null)
        if (!active.isNullOrBlank() && active !in set) {
            set.add(0, active)
        }
        return set
    }

    fun savedTreeGrants(): List<SavedTreeGrant> {
        val persisted = resolver.persistedUriPermissions.associateBy { it.uri.toString() }
        return savedTreeUris().map { uriString ->
            val perm = persisted[uriString]
            val uri = Uri.parse(uriString)
            val label = runCatching { displayName(uri) }.getOrNull() ?: uri.lastPathSegment ?: "Selected folder"
            val canRead = perm?.isReadPermission == true
            val canWrite = perm?.isWritePermission == true
            val revoked = perm == null || !canRead
            SavedTreeGrant(
                uriString = uriString,
                label = label,
                canRead = canRead,
                canWrite = canWrite,
                isRevoked = revoked
            )
        }
    }

    fun displayName(uri: Uri): String? = runCatching {
        if (DocumentsContract.isDocumentUri(context, uri)) {
            resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return@runCatching c.getString(0)
            }
        }
        DocumentFile.fromTreeUri(context, uri)?.name ?: DocumentFile.fromSingleUri(context, uri)?.name
    }.getOrNull()

    fun rootDocumentUri(treeUri: Uri): Uri {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        return DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
    }

    fun root(): DocumentFile? = savedTreeUri()?.let { DocumentFile.fromTreeUri(context, it) }

    /**
     * Cursor-based DocumentsContract child enumeration for large directories.
     * Supports bounded paging without materializing an entire subtree into memory.
     */
    fun listChildrenPaged(
        treeUri: Uri,
        parentDocUri: Uri = rootDocumentUri(treeUri),
        offset: Int = 0,
        limit: Int = Int.MAX_VALUE
    ): List<FileEntry> {
        val parentDocId = runCatching {
            DocumentsContract.getDocumentId(parentDocUri)
        }.getOrElse {
            DocumentsContract.getTreeDocumentId(treeUri)
        }
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS
        )
        val results = ArrayList<FileEntry>()
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            val flagsIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)

            if (offset > 0 && !cursor.moveToPosition(offset - 1)) {
                return emptyList()
            }
            while (cursor.moveToNext() && results.size < limit) {
                val docId = if (idIdx >= 0) cursor.getString(idIdx) ?: continue else continue
                val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: docId else docId
                val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "application/octet-stream" else "application/octet-stream"
                val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else -1L
                val modified = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                val flags = if (flagsIdx >= 0 && !cursor.isNull(flagsIdx)) cursor.getInt(flagsIdx) else 0
                val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                val kind = DecoderRegistry.classify(name, mime, isDir)

                results.add(
                    FileEntry(
                        uri = docUri,
                        parentUri = parentDocUri,
                        documentId = docId,
                        displayName = name,
                        mimeType = mime,
                        sizeBytes = size,
                        lastModifiedMs = modified,
                        kind = kind,
                        isDirectory = isDir,
                        sourceType = SourceType.SAF,
                        supportsRename = (flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME) != 0,
                        supportsDelete = (flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0,
                        supportsMove = (flags and DocumentsContract.Document.FLAG_SUPPORTS_MOVE) != 0,
                        supportsCopy = (flags and DocumentsContract.Document.FLAG_SUPPORTS_COPY) != 0,
                        supportsWrite = (flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0,
                        supportsThumbnail = (flags and DocumentsContract.Document.FLAG_SUPPORTS_THUMBNAIL) != 0,
                        providerFlags = flags
                    )
                )
            }
        }
        return results
    }

    fun createFolder(parentDocUri: Uri, folderName: String): Result<Uri> = runCatching {
        require(FileManagerHelpers.isSafeFileName(folderName)) { "Invalid folder name." }
        DocumentsContract.createDocument(
            resolver,
            parentDocUri,
            DocumentsContract.Document.MIME_TYPE_DIR,
            folderName.trim()
        ) ?: throw IllegalStateException("This storage provider could not create the folder.")
    }

    fun renameDocument(documentUri: Uri, newName: String): Result<Uri> = runCatching {
        require(FileManagerHelpers.isSafeFileName(newName)) { "Invalid file name." }
        DocumentsContract.renameDocument(resolver, documentUri, newName.trim())
            ?: throw IllegalStateException("This storage provider refused the rename operation.")
    }

    fun deleteDocument(documentUri: Uri): Result<Boolean> = runCatching {
        DocumentsContract.deleteDocument(resolver, documentUri)
    }

    /**
     * Streaming copy using fixed 64 KB buffers. Uses same-provider copyDocument when supported.
     */
    fun copyDocumentStreaming(
        source: FileEntry,
        targetParentDocUri: Uri,
        onProgress: (copiedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
        cancelled: AtomicBoolean = AtomicBoolean(false)
    ): Result<Uri> = runCatching {
        require(!source.isDirectory) { "Recursive directory copy requires explicit folder creation." }
        if (source.supportsCopy && source.uri.authority == targetParentDocUri.authority) {
            val providerCopy = runCatching {
                DocumentsContract.copyDocument(resolver, source.uri, targetParentDocUri)
            }.getOrNull()
            if (providerCopy != null) {
                onProgress(source.sizeBytes.coerceAtLeast(0L), source.sizeBytes.coerceAtLeast(0L))
                return@runCatching providerCopy
            }
        }
        val created = DocumentsContract.createDocument(
            resolver,
            targetParentDocUri,
            source.mimeType.ifBlank { "application/octet-stream" },
            source.displayName
        ) ?: throw IllegalStateException("Destination provider could not create “${source.displayName}”.")

        var copied = 0L
        try {
            resolver.openInputStream(source.uri)?.use { input ->
                resolver.openOutputStream(created)?.use { output ->
                    val buffer = ByteArray(STREAM_BUFFER_BYTES)
                    while (true) {
                        if (cancelled.get()) throw InterruptedException("Copy cancelled.")
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        onProgress(copied, source.sizeBytes)
                    }
                    output.flush()
                } ?: throw IllegalStateException("Could not open destination stream.")
            } ?: throw IllegalStateException("Could not open source stream.")
            created
        } catch (error: Throwable) {
            // Clean up partial destination file on failure or cancel.
            runCatching { DocumentsContract.deleteDocument(resolver, created) }
            throw error
        }
    }

    /**
     * Moves a document: uses DocumentsContract.moveDocument when same-provider supports it,
     * otherwise copies via stream, verifies byte count when known, and only then removes source.
     */
    fun moveDocument(
        source: FileEntry,
        sourceParentDocUri: Uri?,
        targetParentDocUri: Uri,
        onProgress: (copiedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
        cancelled: AtomicBoolean = AtomicBoolean(false)
    ): Result<Uri> = runCatching {
        if (source.supportsMove && sourceParentDocUri != null && source.uri.authority == targetParentDocUri.authority) {
            val moved = runCatching {
                DocumentsContract.moveDocument(resolver, source.uri, sourceParentDocUri, targetParentDocUri)
            }.getOrNull()
            if (moved != null) {
                onProgress(source.sizeBytes.coerceAtLeast(0L), source.sizeBytes.coerceAtLeast(0L))
                return@runCatching moved
            }
        }
        val copiedUri = copyDocumentStreaming(source, targetParentDocUri, onProgress, cancelled).getOrThrow()
        if (source.sizeBytes >= 0L) {
            val destSize = querySize(copiedUri)
            if (destSize != null && destSize >= 0L && destSize != source.sizeBytes) {
                runCatching { DocumentsContract.deleteDocument(resolver, copiedUri) }
                throw IllegalStateException("Move verification failed: destination size mismatch.")
            }
        }
        if (source.supportsDelete) {
            val deleted = runCatching { DocumentsContract.deleteDocument(resolver, source.uri) }.getOrDefault(false)
            if (!deleted) {
                throw IllegalStateException("Copied to destination, but the source provider did not allow removing the original file.")
            }
        }
        copiedUri
    }

    fun querySize(uri: Uri): Long? = runCatching {
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
    }.getOrNull()

    fun openRead(uri: Uri): InputStream = resolver.openInputStream(uri)
        ?: throw IllegalStateException("The selected document provider could not open this file.")

    fun openFileDescriptor(uri: Uri, mode: String = "r"): ParcelFileDescriptor =
        resolver.openFileDescriptor(uri, mode)
            ?: throw IllegalStateException("The selected document provider could not open a file descriptor.")

    fun readBytesBounded(uri: Uri, maxBytes: Int = DEFAULT_MODEL_READ_CAP_NOTE): ByteArray {
        openRead(uri).use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(STREAM_BUFFER_BYTES)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (maxBytes > 0 && total > maxBytes) {
                    throw OutOfMemoryError("File exceeds available buffer budget for in-memory parse.")
                }
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }

    fun readTextPreview(uri: Uri, maxChars: Int = 256 * 1024): Pair<String, Boolean> {
        openRead(uri).bufferedReader(Charsets.UTF_8).use { reader ->
            val buf = CharArray(8192)
            val sb = StringBuilder()
            var truncated = false
            while (sb.length < maxChars) {
                val toRead = minOf(buf.size, maxChars - sb.length)
                val n = reader.read(buf, 0, toRead)
                if (n <= 0) break
                sb.append(buf, 0, n)
            }
            if (reader.read() != -1) truncated = true
            return sb.toString() to truncated
        }
    }

    companion object {
        private const val KEY_ACTIVE_TREE = "tree_uri"
        private const val KEY_TREE_SET = "tree_uri_set"
        private const val STREAM_BUFFER_BYTES = 64 * 1024
        // 0 means no arbitrary fixed cap; device memory failures are caught gracefully.
        private const val DEFAULT_MODEL_READ_CAP_NOTE = 0
    }
}
