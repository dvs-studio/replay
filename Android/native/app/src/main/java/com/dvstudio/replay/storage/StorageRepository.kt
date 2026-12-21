package com.dvstudio.replay.storage

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.dvstudio.replay.model.FileEntry
import com.dvstudio.replay.model.OperationResult
import com.dvstudio.replay.model.PermissionSnapshot
import com.dvstudio.replay.model.SortOrder
import com.dvstudio.replay.model.StorageBackendType
import com.dvstudio.replay.model.StorageVolumeRoot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

class StorageRepository(private val context: Context) {

    val allFiles = AllFilesStorageBackend(context)
    val saf = SafStorageBackend(context)
    val mediaStore = MediaStoreBackend(context)

    fun backendFor(type: StorageBackendType): StorageBackend = when (type) {
        StorageBackendType.ALL_FILES -> allFiles
        StorageBackendType.SAF_TREE -> saf
        StorageBackendType.MEDIA_STORE -> mediaStore
    }

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_EXTERNAL_STORAGE
                ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun requiredMediaPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        )
        Build.VERSION.SDK_INT >= 33 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO
        )
        else -> arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        )
    }

    fun hasMediaPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= 34) {
            return listOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            ).any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            return listOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            ).any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        }
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasPartialVisualMediaOnly(): Boolean {
        if (Build.VERSION.SDK_INT < 34) return false
        val partial = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        ) == PackageManager.PERMISSION_GRANTED
        val fullImages = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_IMAGES
        ) == PackageManager.PERMISSION_GRANTED
        return partial && !fullImages
    }

    fun permissionSnapshot(): PermissionSnapshot = PermissionSnapshot(
        allFilesGranted = hasAllFilesAccess(),
        allFilesNeedsSpecialSettings = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,
        safTreeGranted = saf.isGranted(),
        safTreeLabel = saf.treeLabel(),
        safWritable = saf.isWritable(),
        mediaStoreGranted = hasMediaPermission() || hasAllFilesAccess(),
        mediaPartialVisual = hasPartialVisualMediaOnly()
    )

    fun availableRoots(): List<StorageVolumeRoot> = allFiles.availableRoots()

    fun quickBookmarks(): List<Pair<String, String>> = listOf(
        "Root" to "",
        "Download" to "Download",
        "Documents" to "Documents",
        "DCIM" to "DCIM",
        "Pictures" to "Pictures",
        "Movies" to "Movies",
        "Music" to "Music"
    )

    suspend fun list(
        backend: StorageBackendType,
        relativePath: String,
        volumeId: String = "primary",
        sortOrder: SortOrder = SortOrder.NAME_ASC,
        query: String = ""
    ): OperationResult<List<FileEntry>> {
        val raw = backendFor(backend).list(relativePath, volumeId)
        if (!raw.ok) return raw
        val q = query.trim().lowercase(Locale.ROOT)
        val filtered = raw.data.orEmpty().filter { entry ->
            q.isEmpty() || entry.name.lowercase(Locale.ROOT).contains(q)
        }
        val sorted = sortEntries(filtered, sortOrder)
        return OperationResult.success(sorted)
    }

    fun sortEntries(entries: List<FileEntry>, sortOrder: SortOrder): List<FileEntry> {
        val comparator = when (sortOrder) {
            SortOrder.NAME_ASC -> compareBy<FileEntry>({ !it.isDirectory }, { it.name.lowercase(Locale.ROOT) })
            SortOrder.NAME_DESC -> compareBy<FileEntry>({ !it.isDirectory })
                .thenByDescending { it.name.lowercase(Locale.ROOT) }
            SortOrder.MODIFIED_DESC -> compareBy<FileEntry>({ !it.isDirectory })
                .thenByDescending { it.lastModifiedMillis }
                .thenBy { it.name.lowercase(Locale.ROOT) }
            SortOrder.SIZE_DESC -> compareBy<FileEntry>({ !it.isDirectory })
                .thenByDescending { it.sizeBytes }
                .thenBy { it.name.lowercase(Locale.ROOT) }
            SortOrder.TYPE -> compareBy<FileEntry>({ !it.isDirectory }, { it.extension.lowercase(Locale.ROOT) }, { it.name.lowercase(Locale.ROOT) })
        }
        return entries.sortedWith(comparator)
    }

    suspend fun rename(entry: FileEntry, newName: String): OperationResult<FileEntry> =
        backendFor(entry.backend).rename(entry, newName)

    suspend fun copy(
        entry: FileEntry,
        destinationBackend: StorageBackendType,
        destinationRelativeDir: String,
        destinationVolumeId: String = "primary"
    ): OperationResult<FileEntry> {
        if (entry.backend == destinationBackend) {
            return backendFor(entry.backend).copy(entry, destinationRelativeDir, destinationVolumeId, null)
        }
        if (destinationBackend == StorageBackendType.ALL_FILES && !entry.isDirectory) {
            return copyStreamToAllFiles(entry, destinationRelativeDir, destinationVolumeId)
        }
        if (destinationBackend == StorageBackendType.SAF_TREE && !entry.isDirectory) {
            return copyStreamToSaf(entry, destinationRelativeDir)
        }
        return OperationResult.failure(
            "CROSS_BACKEND_UNSUPPORTED",
            "Copy across different storage modes is supported for files; switch both source and target to Device Storage for folder copies."
        )
    }

    suspend fun move(
        entry: FileEntry,
        destinationBackend: StorageBackendType,
        destinationRelativeDir: String,
        destinationVolumeId: String = "primary"
    ): OperationResult<FileEntry> {
        if (entry.backend != destinationBackend) {
            return OperationResult.failure(
                "CROSS_BACKEND_MOVE",
                "Move requires source and destination to belong to the same storage backend."
            )
        }
        return backendFor(entry.backend).move(entry, destinationRelativeDir, destinationVolumeId)
    }

    private suspend fun copyStreamToAllFiles(
        entry: FileEntry,
        destinationRelativeDir: String,
        destinationVolumeId: String
    ): OperationResult<FileEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = allFiles.resolveFile(destinationRelativeDir, destinationVolumeId)
                ?: return@withContext OperationResult.failure("DESTINATION_NOT_FOUND", "Destination folder not found.")
            if (!dir.exists() || !dir.isDirectory || !dir.canWrite()) {
                return@withContext OperationResult.failure("NOT_WRITABLE", "Destination folder is not writable.")
            }
            val target = File(dir, entry.name)
            if (target.exists()) {
                return@withContext OperationResult.failure("NAME_EXISTS", "An item named \"${entry.name}\" already exists.")
            }
            val input = backendFor(entry.backend).openInputStream(entry)
                ?: return@withContext OperationResult.failure("OPEN_FAILED", "Could not read source item.")
            input.use { from ->
                FileOutputStream(target).use { to ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        val count = from.read(buf)
                        if (count < 0) break
                        to.write(buf, 0, count)
                    }
                    to.fd.sync()
                }
            }
            val rel = listOf(destinationRelativeDir.trim('/'), target.name).filter { it.isNotEmpty() }.joinToString("/")
            allFiles.resolve(rel, destinationVolumeId)
        }.getOrElse {
            OperationResult.failure("COPY_FAILED", it.message ?: "Copy failed.")
        }
    }

    private suspend fun copyStreamToSaf(
        entry: FileEntry,
        destinationRelativeDir: String
    ): OperationResult<FileEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val dest = saf.resolveDocument(destinationRelativeDir)
                ?: return@withContext OperationResult.failure("DESTINATION_NOT_FOUND", "Selected SAF destination missing.")
            if (!dest.isDirectory || !dest.canWrite()) {
                return@withContext OperationResult.failure("NOT_WRITABLE", "Selected SAF folder is read-only.")
            }
            if (dest.findFile(entry.name) != null) {
                return@withContext OperationResult.failure("NAME_EXISTS", "An item named \"${entry.name}\" already exists.")
            }
            val created = dest.createFile(entry.mimeType, entry.name)
                ?: return@withContext OperationResult.failure("COPY_FAILED", "Could not create file in SAF folder.")
            val input = backendFor(entry.backend).openInputStream(entry)
                ?: return@withContext OperationResult.failure("OPEN_FAILED", "Could not read source item.")
            input.use { from ->
                val out = context.contentResolver.openOutputStream(created.uri, "w")
                    ?: return@withContext OperationResult.failure("OPEN_FAILED", "Could not write to SAF file.")
                out.use { to -> from.copyTo(to, 128 * 1024) }
            }
            val rel = listOf(destinationRelativeDir.trim('/'), created.name ?: entry.name).filter { it.isNotEmpty() }.joinToString("/")
            saf.resolve(rel, "saf")
        }.getOrElse {
            OperationResult.failure("COPY_FAILED", it.message ?: "Copy failed.")
        }
    }

    fun shareableUriFor(entry: FileEntry): Uri? {
        return when (entry.backend) {
            StorageBackendType.ALL_FILES -> {
                val file = File(entry.absolutePathOrUri)
                if (!file.exists()) null
                else runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                }.getOrNull()
            }
            StorageBackendType.SAF_TREE, StorageBackendType.MEDIA_STORE -> {
                runCatching { Uri.parse(entry.absolutePathOrUri) }.getOrNull()
            }
        }
    }

    fun buildExternalIntent(entry: FileEntry, share: Boolean): Intent? {
        if (entry.isDirectory) return null
        val uri = shareableUriFor(entry) ?: return null
        val intentMime = if (entry.mimeType == "application/octet-stream" || entry.mimeType.isBlank()) "*/*" else entry.mimeType
        val intent = if (share) {
            Intent(Intent.ACTION_SEND).apply {
                type = intentMime
                putExtra(Intent.EXTRA_STREAM, uri)
            }
        } else {
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, intentMime)
            }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return intent
    }

    fun virtualOriginUrlFor(entry: FileEntry, previewOrigin: String = "https://replay-files.invalid"): String {
        val safeSegs = entry.relativePath.trim('/').split('/').filter { it.isNotEmpty() }.joinToString("/") { Uri.encode(it) }
        return when (entry.backend) {
            StorageBackendType.ALL_FILES -> "$previewOrigin/root/${Uri.encode(entry.volumeId)}/$safeSegs"
            StorageBackendType.SAF_TREE -> "$previewOrigin/files/$safeSegs"
            StorageBackendType.MEDIA_STORE -> "$previewOrigin/media/$safeSegs"
        }
    }
}
