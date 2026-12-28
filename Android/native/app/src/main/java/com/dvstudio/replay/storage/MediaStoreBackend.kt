package com.dvstudio.replay.storage

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.dvstudio.replay.model.FileCapabilities
import com.dvstudio.replay.model.FileEntry
import com.dvstudio.replay.model.OperationResult
import com.dvstudio.replay.model.StorageBackendType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream

class MediaStoreBackend(private val context: Context) : StorageBackend {

    override val type: StorageBackendType = StorageBackendType.MEDIA_STORE

    override suspend fun list(relativePath: String, volumeId: String): OperationResult<List<FileEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val baseUri = MediaStore.Files.getContentUri("external")
                val hasRelPath = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                val projection = buildList {
                    add(MediaStore.MediaColumns._ID)
                    add(MediaStore.MediaColumns.DISPLAY_NAME)
                    add(MediaStore.MediaColumns.MIME_TYPE)
                    add(MediaStore.MediaColumns.SIZE)
                    add(MediaStore.Files.FileColumns.MEDIA_TYPE)
                    add(MediaStore.MediaColumns.DATE_MODIFIED)
                    if (hasRelPath) add(MediaStore.MediaColumns.RELATIVE_PATH)
                }.toTypedArray()

                val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?, ?)"
                val args = arrayOf(
                    MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
                    MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString(),
                    MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO.toString()
                )
                val items = mutableListOf<FileEntry>()
                context.contentResolver.query(
                    baseUri,
                    projection,
                    selection,
                    args,
                    "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                    val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val typeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
                    val dateCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                    val relCol = if (hasRelPath) cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH) else -1

                    var count = 0
                    while (cursor.moveToNext() && count < 3000) {
                        val id = cursor.getLong(idCol)
                        val name = cursor.getString(nameCol) ?: continue
                        val rawMime = if (mimeCol >= 0) cursor.getString(mimeCol) else null
                        val mime = MimeSupport.resolveMime(name, rawMime)
                        val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                        val mediaType = cursor.getInt(typeCol)
                        val modSec = if (dateCol >= 0) cursor.getLong(dateCol) else 0L
                        val relPrefix = if (relCol >= 0) cursor.getString(relCol).orEmpty().trimStart('/') else ""
                        val itemPath = relPrefix + name
                        val contentUri = ContentUris.withAppendedId(baseUri, id).toString()

                        items += FileEntry(
                            id = "media:$id",
                            backend = StorageBackendType.MEDIA_STORE,
                            relativePath = itemPath,
                            absolutePathOrUri = contentUri,
                            name = name,
                            extension = MimeSupport.extensionOf(name),
                            mimeType = mime,
                            isDirectory = false,
                            sizeBytes = size,
                            lastModifiedMillis = modSec * 1000L,
                            category = MimeSupport.classify(name, false, mime),
                            capabilities = FileCapabilities(
                                canRead = true,
                                canRename = false,
                                canCopy = true,
                                canMove = false,
                                deletePermitted = false
                            ),
                            mediaType = mediaType,
                            volumeId = "media"
                        )
                        count++
                    }
                } ?: return@withContext OperationResult.failure("MEDIA_SCAN_FAILED", "Could not query device media library.")
                OperationResult.success(items.toList())
            }.getOrElse {
                OperationResult.failure("MEDIA_SCAN_FAILED", it.message ?: "Media library query failed.")
            }
        }

    fun findByRelativePath(path: String): Pair<Uri, String>? {
        val clean = MimeSupport.sanitizeRelativePath(path) ?: return null
        if (clean.isEmpty()) return null
        val split = clean.lastIndexOf('/')
        val name = if (split >= 0) clean.substring(split + 1) else clean
        val rel = if (split >= 0) clean.substring(0, split + 1) else ""
        val base = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.MIME_TYPE)
        val (selection, args) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?" to
                arrayOf(rel, name)
        } else {
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ?" to arrayOf(name)
        }
        return context.contentResolver.query(base, projection, selection, args, null)?.use { cursor ->
            if (!cursor.moveToFirst()) null else {
                val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                val mime = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE))
                    ?: MimeSupport.resolveMime(name)
                ContentUris.withAppendedId(base, id) to mime
            }
        }
    }

    override suspend fun resolve(relativePath: String, volumeId: String): OperationResult<FileEntry> =
        withContext(Dispatchers.IO) {
            val found = findByRelativePath(relativePath)
                ?: return@withContext OperationResult.failure("NOT_FOUND", "Media item not found.")
            val name = relativePath.substringAfterLast('/')
            OperationResult.success(
                FileEntry(
                    id = found.first.toString(),
                    backend = StorageBackendType.MEDIA_STORE,
                    relativePath = relativePath,
                    absolutePathOrUri = found.first.toString(),
                    name = name,
                    extension = MimeSupport.extensionOf(name),
                    mimeType = found.second,
                    isDirectory = false,
                    sizeBytes = 0L,
                    lastModifiedMillis = 0L,
                    category = MimeSupport.classify(name, false, found.second),
                    capabilities = FileCapabilities(
                        canRead = true,
                        canRename = false,
                        canCopy = true,
                        canMove = false,
                        deletePermitted = false
                    ),
                    volumeId = "media"
                )
            )
        }

    override suspend fun openInputStream(entry: FileEntry): InputStream? = withContext(Dispatchers.IO) {
        val uri = runCatching { Uri.parse(entry.absolutePathOrUri) }.getOrNull() ?: return@withContext null
        runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
    }

    override suspend fun rename(entry: FileEntry, newName: String): OperationResult<FileEntry> =
        OperationResult.failure(
            "UNSUPPORTED",
            "MediaStore items cannot be renamed directly here. Switch to Device Storage (All Files) or copy to a writable folder."
        )

    override suspend fun copy(
        entry: FileEntry,
        destinationRelativeDir: String,
        destinationVolumeId: String,
        newName: String?
    ): OperationResult<FileEntry> =
        OperationResult.failure(
            "USE_REPOSITORY",
            "Cross-backend MediaStore copy runs via StorageRepository."
        )

    override suspend fun move(
        entry: FileEntry,
        destinationRelativeDir: String,
        destinationVolumeId: String
    ): OperationResult<FileEntry> =
        OperationResult.failure(
            "UNSUPPORTED",
            "Moving items directly from MediaStore is disabled; use Device Storage (All Files) with All Files Access."
        )
}
