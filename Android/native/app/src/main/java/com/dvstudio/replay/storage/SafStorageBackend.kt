package com.dvstudio.replay.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.dvstudio.replay.model.FileCapabilities
import com.dvstudio.replay.model.FileEntry
import com.dvstudio.replay.model.OperationResult
import com.dvstudio.replay.model.StorageBackendType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream

class SafStorageBackend(private val context: Context) : StorageBackend {

    companion object {
        private const val PREF_NAME = "replay-directory"
        private const val KEY_TREE_URI = "tree_uri"
        private const val KEY_TREE_FLAGS = "tree_flags"
    }

    override val type: StorageBackendType = StorageBackendType.SAF_TREE

    private val prefs by lazy { context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE) }

    fun storedTreeUri(): Uri? {
        val raw = prefs.getString(KEY_TREE_URI, null) ?: return null
        return runCatching { Uri.parse(raw) }.getOrNull()
    }

    fun storedTreeFlags(): Int {
        val uri = storedTreeUri() ?: return 0
        val saved = prefs.getInt(KEY_TREE_FLAGS, -1)
        if (saved >= 0) return saved
        val persisted = context.contentResolver.persistedUriPermissions.firstOrNull { it.uri == uri } ?: return 0
        var flags = 0
        if (persisted.isReadPermission) flags = flags or Intent.FLAG_GRANT_READ_URI_PERMISSION
        if (persisted.isWritePermission) flags = flags or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        prefs.edit().putInt(KEY_TREE_FLAGS, flags).apply()
        return flags
    }

    fun saveTreeGrant(uri: Uri?, resultFlags: Int): Boolean {
        val readGranted = resultFlags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0
        val grantFlags = resultFlags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        if (uri != null && readGranted) {
            return runCatching {
                context.contentResolver.takePersistableUriPermission(uri, grantFlags)
                prefs.edit().putString(KEY_TREE_URI, uri.toString()).putInt(KEY_TREE_FLAGS, grantFlags).apply()
                true
            }.getOrElse {
                prefs.edit().remove(KEY_TREE_URI).remove(KEY_TREE_FLAGS).apply()
                false
            }
        }
        prefs.edit().remove(KEY_TREE_URI).remove(KEY_TREE_FLAGS).apply()
        return false
    }

    fun releaseTree() {
        val uri = storedTreeUri()
        if (uri != null) {
            val flags = storedTreeFlags().takeIf { it != 0 } ?: Intent.FLAG_GRANT_READ_URI_PERMISSION
            runCatching { context.contentResolver.releasePersistableUriPermission(uri, flags) }
        }
        prefs.edit().remove(KEY_TREE_URI).remove(KEY_TREE_FLAGS).apply()
    }

    fun rootDocument(): DocumentFile? {
        val uri = storedTreeUri() ?: return null
        return DocumentFile.fromTreeUri(context, uri)
    }

    fun isGranted(): Boolean {
        val root = rootDocument() ?: return false
        val flags = storedTreeFlags()
        return root.canRead() && (flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    fun isWritable(): Boolean {
        val root = rootDocument() ?: return false
        val flags = storedTreeFlags()
        return isGranted() && root.canWrite() && (flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
    }

    fun treeLabel(): String = rootDocument()?.name ?: storedTreeUri()?.lastPathSegment.orEmpty()

    fun resolveDocument(relativePath: String): DocumentFile? {
        val safe = MimeSupport.sanitizeRelativePath(relativePath) ?: return null
        var current = rootDocument()?.takeIf { it.canRead() } ?: return null
        if (safe.isEmpty()) return current
        for (segment in safe.split('/')) {
            current = current.findFile(segment) ?: return null
        }
        return current
    }

    private fun documentFlags(uri: Uri): Int {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else 0
            } ?: 0
        }.getOrDefault(0)
    }

    private fun toEntry(doc: DocumentFile, relativePath: String): FileEntry {
        val name = doc.name ?: relativePath.substringAfterLast('/', "item")
        val isDir = doc.isDirectory
        val ext = if (isDir) "" else MimeSupport.extensionOf(name)
        val mime = if (isDir) "inode/directory" else MimeSupport.resolveMime(name, doc.type)
        val flags = documentFlags(doc.uri)
        val canWriteTree = isWritable()
        val canRename = relativePath.isNotEmpty() && canWriteTree &&
            ((flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME != 0) || doc.canWrite())
        val canCopy = relativePath.isNotEmpty() && doc.canRead() && canWriteTree
        val canMove = relativePath.isNotEmpty() && canWriteTree &&
            ((flags and DocumentsContract.Document.FLAG_SUPPORTS_MOVE != 0) ||
                (flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE != 0))
        return FileEntry(
            id = doc.uri.toString(),
            backend = StorageBackendType.SAF_TREE,
            relativePath = relativePath,
            absolutePathOrUri = doc.uri.toString(),
            name = name,
            extension = ext,
            mimeType = mime,
            isDirectory = isDir,
            sizeBytes = if (isDir) 0L else doc.length(),
            lastModifiedMillis = doc.lastModified(),
            category = MimeSupport.classify(name, isDir, mime),
            capabilities = FileCapabilities(
                canRead = doc.canRead(),
                canRename = canRename,
                canCopy = canCopy,
                canMove = canMove,
                deletePermitted = false
            ),
            volumeId = "saf"
        )
    }

    override suspend fun list(relativePath: String, volumeId: String): OperationResult<List<FileEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safe = MimeSupport.sanitizeRelativePath(relativePath)
                    ?: return@withContext OperationResult.failure("INVALID_PATH", "Invalid folder path.")
                val dir = resolveDocument(safe)
                    ?: return@withContext OperationResult.failure("NOT_FOUND", "Choose an Android folder via SAF first.")
                if (!dir.isDirectory) {
                    return@withContext OperationResult.failure("NOT_DIRECTORY", "Selected SAF item is not a folder.")
                }
                val children = dir.listFiles().take(2500).mapNotNull { doc ->
                    val name = doc.name ?: return@mapNotNull null
                    val childRel = listOf(safe, name).filter { it.isNotEmpty() }.joinToString("/")
                    toEntry(doc, childRel)
                }
                OperationResult.success(children)
            }.getOrElse {
                OperationResult.failure("LIST_FAILED", it.message ?: "SAF folder listing failed.")
            }
        }

    override suspend fun resolve(relativePath: String, volumeId: String): OperationResult<FileEntry> =
        withContext(Dispatchers.IO) {
            val safe = MimeSupport.sanitizeRelativePath(relativePath)
                ?: return@withContext OperationResult.failure("INVALID_PATH", "Invalid SAF path.")
            val doc = resolveDocument(safe)
                ?: return@withContext OperationResult.failure("NOT_FOUND", "Item not found in selected folder.")
            OperationResult.success(toEntry(doc, safe))
        }

    override suspend fun openInputStream(entry: FileEntry): InputStream? = withContext(Dispatchers.IO) {
        val doc = resolveDocument(entry.relativePath) ?: DocumentFile.fromSingleUri(context, Uri.parse(entry.absolutePathOrUri))
        if (doc == null || !doc.canRead()) null
        else runCatching { context.contentResolver.openInputStream(doc.uri) }.getOrNull()
    }

    override suspend fun rename(entry: FileEntry, newName: String): OperationResult<FileEntry> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!MimeSupport.validDisplayName(newName)) {
                    return@withContext OperationResult.failure("INVALID_NAME", "Enter a valid file or folder name.")
                }
                val parts = splitParentAndName(entry.relativePath)
                    ?: return@withContext OperationResult.failure("INVALID_PATH", "Root folder cannot be renamed.")
                val parent = resolveDocument(parts.first)
                    ?: return@withContext OperationResult.failure("NOT_FOUND", "Parent folder missing.")
                if (!parent.canWrite()) {
                    return@withContext OperationResult.failure("NOT_WRITABLE", "Selected SAF folder is read-only.")
                }
                if (parent.findFile(newName) != null) {
                    return@withContext OperationResult.failure("NAME_EXISTS", "An item named \"$newName\" already exists.")
                }
                val source = parent.findFile(parts.second)
                    ?: return@withContext OperationResult.failure("NOT_FOUND", "Original item missing.")
                val renamedUri = DocumentsContract.renameDocument(context.contentResolver, source.uri, newName)
                    ?: return@withContext OperationResult.failure("RENAME_FAILED", "SAF provider declined rename.")
                val nextRel = listOf(parts.first, newName).filter { it.isNotEmpty() }.joinToString("/")
                val nextDoc = DocumentFile.fromSingleUri(context, renamedUri) ?: parent.findFile(newName)
                    ?: return@withContext OperationResult.failure("RENAME_FAILED", "Could not locate renamed item.")
                OperationResult.success(toEntry(nextDoc, nextRel), "Renamed to $newName")
            }.getOrElse {
                OperationResult.failure("RENAME_FAILED", it.message ?: "Rename failed.")
            }
        }

    override suspend fun copy(
        entry: FileEntry,
        destinationRelativeDir: String,
        destinationVolumeId: String,
        newName: String?
    ): OperationResult<FileEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val source = resolveDocument(entry.relativePath)
                ?: return@withContext OperationResult.failure("NOT_FOUND", "Source item not found.")
            val targetRel = MimeSupport.sanitizeRelativePath(destinationRelativeDir)
                ?: return@withContext OperationResult.failure("INVALID_PATH", "Invalid destination path.")
            val destination = resolveDocument(targetRel)
                ?: return@withContext OperationResult.failure("DESTINATION_NOT_FOUND", "Destination folder missing.")
            if (!destination.isDirectory || !destination.canWrite()) {
                return@withContext OperationResult.failure("NOT_WRITABLE", "Destination folder is read-only.")
            }
            val srcNorm = entry.relativePath.trim('/')
            if (source.isDirectory && (targetRel == srcNorm || targetRel.startsWith("$srcNorm/"))) {
                return@withContext OperationResult.failure("INVALID_DESTINATION", "Cannot copy a folder into itself.")
            }
            val finalName = newName?.takeIf { it.isNotBlank() } ?: (source.name ?: entry.name)
            if (!MimeSupport.validDisplayName(finalName)) {
                return@withContext OperationResult.failure("INVALID_NAME", "Invalid destination name.")
            }
            if (destination.findFile(finalName) != null) {
                return@withContext OperationResult.failure("NAME_EXISTS", "An item named \"$finalName\" already exists here.")
            }
            val flags = documentFlags(source.uri)
            val copiedUri = if (flags and DocumentsContract.Document.FLAG_SUPPORTS_COPY != 0 &&
                source.uri.authority == destination.uri.authority && newName == null
            ) {
                runCatching { DocumentsContract.copyDocument(context.contentResolver, source.uri, destination.uri) }.getOrNull()
            } else null
            val copiedDoc = copiedUri?.let { DocumentFile.fromSingleUri(context, it) }
                ?: copyDocumentRecursive(source, destination, finalName, 0, intArrayOf(0))
                ?: return@withContext OperationResult.failure("COPY_FAILED", "SAF provider could not copy this item.")
            val resRel = listOf(targetRel, copiedDoc.name ?: finalName).filter { it.isNotEmpty() }.joinToString("/")
            OperationResult.success(toEntry(copiedDoc, resRel), "Copied ${copiedDoc.name ?: finalName}")
        }.getOrElse {
            OperationResult.failure("COPY_FAILED", it.message ?: "Copy failed.")
        }
    }

    override suspend fun move(
        entry: FileEntry,
        destinationRelativeDir: String,
        destinationVolumeId: String
    ): OperationResult<FileEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val parts = splitParentAndName(entry.relativePath)
                ?: return@withContext OperationResult.failure("INVALID_PATH", "Cannot move root.")
            val sourceParent = resolveDocument(parts.first)
                ?: return@withContext OperationResult.failure("NOT_FOUND", "Source parent missing.")
            val source = sourceParent.findFile(parts.second)
                ?: return@withContext OperationResult.failure("NOT_FOUND", "Source item missing.")
            val targetRel = MimeSupport.sanitizeRelativePath(destinationRelativeDir)
                ?: return@withContext OperationResult.failure("INVALID_PATH", "Invalid destination.")
            val destination = resolveDocument(targetRel)
                ?: return@withContext OperationResult.failure("DESTINATION_NOT_FOUND", "Destination missing.")
            if (!destination.isDirectory || !destination.canWrite()) {
                return@withContext OperationResult.failure("NOT_WRITABLE", "Destination folder is read-only.")
            }
            val srcNorm = entry.relativePath.trim('/')
            if (source.isDirectory && (targetRel == srcNorm || targetRel.startsWith("$srcNorm/"))) {
                return@withContext OperationResult.failure("INVALID_DESTINATION", "Cannot move folder into itself.")
            }
            if (destination.uri == source.uri) {
                return@withContext OperationResult.failure("SAME_LOCATION", "Item is already in this folder.")
            }
            val name = source.name ?: parts.second
            if (destination.findFile(name) != null) {
                return@withContext OperationResult.failure("NAME_EXISTS", "An item named \"$name\" already exists here.")
            }
            val flags = documentFlags(source.uri)
            val movedUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                flags and DocumentsContract.Document.FLAG_SUPPORTS_MOVE != 0 &&
                source.uri.authority == destination.uri.authority
            ) {
                runCatching {
                    DocumentsContract.moveDocument(context.contentResolver, source.uri, sourceParent.uri, destination.uri)
                }.getOrNull()
            } else null
            val resultDoc = if (movedUri != null) {
                DocumentFile.fromSingleUri(context, movedUri) ?: destination.findFile(name)
            } else {
                val canUnlinkMovedSource = flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE != 0
                val copied = if (canUnlinkMovedSource) copyDocumentRecursive(source, destination, name, 0, intArrayOf(0)) else null
                if (copied == null) {
                    return@withContext OperationResult.failure("UNSUPPORTED", "Provider does not support moving this item.")
                }
                val unlinked = runCatching { DocumentsContract.deleteDocument(context.contentResolver, source.uri) }.getOrDefault(false)
                if (!unlinked) {
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, copied.uri) }
                    return@withContext OperationResult.failure("MOVE_PARTIAL", "Could not remove original after copy; rolled back.")
                }
                copied
            } ?: return@withContext OperationResult.failure("MOVE_FAILED", "Move failed.")
            val resRel = listOf(targetRel, resultDoc.name ?: name).filter { it.isNotEmpty() }.joinToString("/")
            OperationResult.success(toEntry(resultDoc, resRel), "Moved ${resultDoc.name ?: name}")
        }.getOrElse {
            OperationResult.failure("MOVE_FAILED", it.message ?: "Move failed.")
        }
    }

    private fun copyDocumentRecursive(
        source: DocumentFile,
        targetParent: DocumentFile,
        name: String,
        depth: Int,
        counter: IntArray
    ): DocumentFile? {
        if (depth > 48 || ++counter[0] > 10000 || !targetParent.canWrite() || targetParent.findFile(name) != null) return null
        if (source.isDirectory) {
            val destDir = targetParent.createDirectory(name) ?: return null
            for (child in source.listFiles()) {
                val childName = child.name ?: continue
                if (copyDocumentRecursive(child, destDir, childName, depth + 1, counter) == null) {
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, destDir.uri) }
                    return null
                }
            }
            return destDir
        }
        if (!source.isFile || !source.canRead()) return null
        val destFile = targetParent.createFile(MimeSupport.resolveMime(name, source.type), name) ?: return null
        return try {
            val input = context.contentResolver.openInputStream(source.uri)
                ?: throw IllegalStateException("Could not open source stream.")
            input.use { from ->
                val output = context.contentResolver.openOutputStream(destFile.uri, "w")
                    ?: throw IllegalStateException("Could not open destination stream.")
                output.use { to -> from.copyTo(to, 128 * 1024) }
            }
            destFile
        } catch (_: Exception) {
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, destFile.uri) }
            null
        }
    }

    private fun splitParentAndName(relativePath: String): Pair<String, String>? {
        val safe = MimeSupport.sanitizeRelativePath(relativePath) ?: return null
        if (safe.isEmpty()) return null
        val idx = safe.lastIndexOf('/')
        return if (idx < 0) "" to safe else safe.substring(0, idx) to safe.substring(idx + 1)
    }
}
