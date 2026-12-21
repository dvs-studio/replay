package com.dvstudio.replay.storage

import android.content.Context
import android.os.Build
import android.os.Environment
import com.dvstudio.replay.model.FileCapabilities
import com.dvstudio.replay.model.FileEntry
import com.dvstudio.replay.model.OperationResult
import com.dvstudio.replay.model.StorageBackendType
import com.dvstudio.replay.model.StorageVolumeRoot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class AllFilesStorageBackend(private val context: Context) : StorageBackend {

    override val type: StorageBackendType = StorageBackendType.ALL_FILES

    fun availableRoots(): List<StorageVolumeRoot> {
        val roots = mutableListOf<StorageVolumeRoot>()
        val primary = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        if (primary != null && primary.exists()) {
            roots += StorageVolumeRoot(
                id = "primary",
                label = "Internal Storage",
                rootPath = primary.absolutePath,
                isPrimary = true
            )
        }
        val primaryCanonical = runCatching { primary?.canonicalPath }.getOrNull()
        val extDirs = runCatching { context.getExternalFilesDirs(null) }.getOrDefault(emptyArray())
        extDirs.filterNotNull().forEachIndexed { idx, appDir ->
            val path = appDir.absolutePath
            val androidIdx = path.indexOf("/Android/data")
            if (androidIdx > 0) {
                val volRoot = File(path.substring(0, androidIdx))
                val volCanonical = runCatching { volRoot.canonicalPath }.getOrNull()
                if (volRoot.exists() && volRoot.canRead() && volCanonical != primaryCanonical) {
                    val volId = volRoot.name.ifBlank { "sd_$idx" }
                    roots += StorageVolumeRoot(
                        id = volId,
                        label = "SD / Volume ($volId)",
                        rootPath = volRoot.absolutePath,
                        isPrimary = false
                    )
                }
            }
        }
        return roots
    }

    fun rootFileFor(volumeId: String): File? {
        val match = availableRoots().firstOrNull { it.id == volumeId }
            ?: availableRoots().firstOrNull()
        return match?.let { File(it.rootPath) }
    }

    fun resolveFile(relativePath: String, volumeId: String = "primary"): File? {
        val safeRel = MimeSupport.sanitizeRelativePath(relativePath) ?: return null
        val root = rootFileFor(volumeId) ?: return null
        val target = if (safeRel.isEmpty()) root else File(root, safeRel)
        val rootCanon = runCatching { root.canonicalPath }.getOrNull() ?: return null
        val targetCanon = runCatching { target.canonicalPath }.getOrNull() ?: return null
        if (targetCanon != rootCanon && !targetCanon.startsWith(rootCanon + File.separator)) {
            return null
        }
        return target
    }

    private fun toEntry(file: File, root: File, volumeId: String): FileEntry {
        val rootPath = root.absolutePath.trimEnd('/')
        val abs = file.absolutePath
        val rel = if (abs == rootPath) "" else abs.removePrefix("$rootPath/").trim('/')
        val name = if (rel.isEmpty()) root.name else file.name
        val ext = if (file.isDirectory) "" else MimeSupport.extensionOf(name)
        val mime = if (file.isDirectory) "inode/directory" else MimeSupport.resolveMime(name)
        val restricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            MimeSupport.isRestrictedScopedAndroidFolder(rel)
        val parentWritable = file.parentFile?.canWrite() == true && !restricted
        val canRead = file.canRead() && !restricted
        return FileEntry(
            id = "${volumeId}:$rel",
            backend = StorageBackendType.ALL_FILES,
            relativePath = rel,
            absolutePathOrUri = abs,
            name = name,
            extension = ext,
            mimeType = mime,
            isDirectory = file.isDirectory,
            sizeBytes = if (file.isDirectory) 0L else file.length(),
            lastModifiedMillis = file.lastModified(),
            category = MimeSupport.classify(name, file.isDirectory, mime),
            capabilities = FileCapabilities(
                canRead = canRead,
                canRename = rel.isNotEmpty() && parentWritable && !restricted,
                canCopy = rel.isNotEmpty() && canRead,
                canMove = rel.isNotEmpty() && canRead && parentWritable && !restricted,
                deletePermitted = false
            ),
            volumeId = volumeId
        )
    }

    override suspend fun list(relativePath: String, volumeId: String): OperationResult<List<FileEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeRel = MimeSupport.sanitizeRelativePath(relativePath)
                    ?: return@withContext OperationResult.failure("INVALID_PATH", "Invalid folder path.")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                    MimeSupport.isRestrictedScopedAndroidFolder(safeRel)
                ) {
                    return@withContext OperationResult.failure(
                        "RESTRICTED_PATH",
                        "Android restricts direct browsing inside Android/data and Android/obb without SAF folder access."
                    )
                }
                val root = rootFileFor(volumeId)
                    ?: return@withContext OperationResult.failure("ROOT_UNAVAILABLE", "Shared storage is not mounted.")
                val dir = resolveFile(safeRel, volumeId)
                    ?: return@withContext OperationResult.failure("NOT_FOUND", "The selected folder could not be resolved.")
                if (!dir.exists() || !dir.isDirectory) {
                    return@withContext OperationResult.failure("NOT_DIRECTORY", "The selected path is not a folder.")
                }
                if (!dir.canRead()) {
                    return@withContext OperationResult.failure(
                        "PERMISSION_DENIED",
                        "All Files Access permission is required to read this directory."
                    )
                }
                val children = dir.listFiles()
                    ?: return@withContext OperationResult.failure("LIST_FAILED", "Android denied directory listing.")
                val items = children.map { toEntry(it, root, volumeId) }
                OperationResult.success(items)
            }.getOrElse {
                OperationResult.failure("LIST_FAILED", it.message ?: "Failed to read directory.")
            }
        }

    override suspend fun resolve(relativePath: String, volumeId: String): OperationResult<FileEntry> =
        withContext(Dispatchers.IO) {
            val root = rootFileFor(volumeId)
                ?: return@withContext OperationResult.failure("ROOT_UNAVAILABLE", "Shared storage is not available.")
            val target = resolveFile(relativePath, volumeId)
                ?: return@withContext OperationResult.failure("INVALID_PATH", "Invalid file path.")
            if (!target.exists()) {
                return@withContext OperationResult.failure("NOT_FOUND", "Item no longer exists.")
            }
            OperationResult.success(toEntry(target, root, volumeId))
        }

    override suspend fun openInputStream(entry: FileEntry): InputStream? = withContext(Dispatchers.IO) {
        val file = File(entry.absolutePathOrUri)
        if (!file.exists() || !file.isFile || !file.canRead()) null else runCatching { FileInputStream(file) }.getOrNull()
    }

    override suspend fun rename(entry: FileEntry, newName: String): OperationResult<FileEntry> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!MimeSupport.validDisplayName(newName)) {
                    return@withContext OperationResult.failure("INVALID_NAME", "Enter a valid file or folder name.")
                }
                if (entry.relativePath.isBlank()) {
                    return@withContext OperationResult.failure("ROOT_PROTECTED", "The storage root cannot be renamed.")
                }
                val root = rootFileFor(entry.volumeId)
                    ?: return@withContext OperationResult.failure("ROOT_UNAVAILABLE", "Storage root unavailable.")
                val source = resolveFile(entry.relativePath, entry.volumeId)
                    ?: return@withContext OperationResult.failure("NOT_FOUND", "Original item not found.")
                if (!source.exists()) {
                    return@withContext OperationResult.failure("NOT_FOUND", "Original item no longer exists.")
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                    MimeSupport.isRestrictedScopedAndroidFolder(entry.relativePath)
                ) {
                    return@withContext OperationResult.failure("RESTRICTED_PATH", "Protected Android app folder cannot be renamed.")
                }
                val parent = source.parentFile
                    ?: return@withContext OperationResult.failure("INVALID_PARENT", "No parent folder available.")
                if (!parent.canWrite()) {
                    return@withContext OperationResult.failure(
                        "PERMISSION_DENIED",
                        "Write access is missing. Grant All Files Access to rename in this directory."
                    )
                }
                val target = File(parent, newName)
                if (target.exists()) {
                    return@withContext OperationResult.failure("NAME_EXISTS", "An item named \"$newName\" already exists.")
                }
                val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    runCatching {
                        Files.move(source.toPath(), target.toPath())
                        true
                    }.getOrElse { source.renameTo(target) }
                } else {
                    source.renameTo(target)
                }
                if (!ok || !target.exists()) {
                    return@withContext OperationResult.failure("RENAME_FAILED", "Android rejected renaming \"${entry.name}\".")
                }
                OperationResult.success(toEntry(target, root, entry.volumeId), "Renamed to $newName")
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
            val destRoot = rootFileFor(destinationVolumeId)
                ?: return@withContext OperationResult.failure("ROOT_UNAVAILABLE", "Destination storage unavailable.")
            val destDir = resolveFile(destinationRelativeDir, destinationVolumeId)
                ?: return@withContext OperationResult.failure("DESTINATION_NOT_FOUND", "Destination folder not found.")
            if (!destDir.exists() || !destDir.isDirectory || !destDir.canWrite()) {
                return@withContext OperationResult.failure("NOT_WRITABLE", "Destination folder is not writable.")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                MimeSupport.isRestrictedScopedAndroidFolder(destinationRelativeDir)
            ) {
                return@withContext OperationResult.failure("RESTRICTED_PATH", "Cannot write inside Android/data or Android/obb.")
            }
            val source = resolveFile(entry.relativePath, entry.volumeId)
                ?: return@withContext OperationResult.failure("NOT_FOUND", "Source item not found.")
            if (!source.exists() || !source.canRead()) {
                return@withContext OperationResult.failure("NOT_READABLE", "Source item is unreadable.")
            }
            val finalName = newName?.takeIf { it.isNotBlank() } ?: source.name
            if (!MimeSupport.validDisplayName(finalName)) {
                return@withContext OperationResult.failure("INVALID_NAME", "Destination name is invalid.")
            }
            val target = File(destDir, finalName)
            if (target.exists()) {
                return@withContext OperationResult.failure("NAME_EXISTS", "An item named \"$finalName\" already exists here.")
            }
            if (source.isDirectory) {
                val srcCanon = source.canonicalPath
                val targetCanon = target.canonicalPath
                if (targetCanon == srcCanon || targetCanon.startsWith(srcCanon + File.separator)) {
                    return@withContext OperationResult.failure(
                        "INVALID_DESTINATION",
                        "A folder cannot be copied inside itself."
                    )
                }
            }
            val copied = copyRecursiveWithVerification(source, target, 0, intArrayOf(0))
            if (!copied) {
                return@withContext OperationResult.failure("COPY_FAILED", "Failed to copy \"${source.name}\".")
            }
            OperationResult.success(toEntry(target, destRoot, destinationVolumeId), "Copied to $finalName")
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
            val destRoot = rootFileFor(destinationVolumeId)
                ?: return@withContext OperationResult.failure("ROOT_UNAVAILABLE", "Destination volume unavailable.")
            val destDir = resolveFile(destinationRelativeDir, destinationVolumeId)
                ?: return@withContext OperationResult.failure("DESTINATION_NOT_FOUND", "Destination folder not found.")
            if (!destDir.exists() || !destDir.isDirectory || !destDir.canWrite()) {
                return@withContext OperationResult.failure("NOT_WRITABLE", "Destination folder is not writable.")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                (MimeSupport.isRestrictedScopedAndroidFolder(destinationRelativeDir) ||
                    MimeSupport.isRestrictedScopedAndroidFolder(entry.relativePath))
            ) {
                return@withContext OperationResult.failure("RESTRICTED_PATH", "Protected Android folders cannot be modified here.")
            }
            val source = resolveFile(entry.relativePath, entry.volumeId)
                ?: return@withContext OperationResult.failure("NOT_FOUND", "Source item not found.")
            if (!source.exists()) {
                return@withContext OperationResult.failure("NOT_FOUND", "Source item no longer exists.")
            }
            val target = File(destDir, source.name)
            if (target.exists()) {
                return@withContext OperationResult.failure("NAME_EXISTS", "An item named \"${source.name}\" already exists in destination.")
            }
            val srcCanon = source.canonicalPath
            val targetCanon = target.canonicalPath
            if (srcCanon == targetCanon) {
                return@withContext OperationResult.failure("SAME_LOCATION", "Item is already in this folder.")
            }
            if (source.isDirectory && targetCanon.startsWith(srcCanon + File.separator)) {
                return@withContext OperationResult.failure("INVALID_DESTINATION", "Cannot move a folder inside itself.")
            }
            val sourceParentWritable = source.parentFile?.canWrite() == true
            if (!sourceParentWritable) {
                return@withContext OperationResult.failure("NOT_WRITABLE", "Source folder is read-only; try Copy instead.")
            }

            // 1. Try fast atomic move first when staying on same filesystem/volume.
            if (entry.volumeId == destinationVolumeId) {
                val atomicOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    runCatching {
                        Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
                        true
                    }.getOrElse { source.renameTo(target) }
                } else {
                    source.renameTo(target)
                }
                if (atomicOk && target.exists() && !source.exists()) {
                    return@withContext OperationResult.success(
                        toEntry(target, destRoot, destinationVolumeId),
                        "Moved ${source.name}"
                    )
                }
            }

            // 2. Fallback across filesystems: copy with size verification before unlinking move source.
            val copyOk = copyRecursiveWithVerification(source, target, 0, intArrayOf(0))
            if (!copyOk || !verifyTreeEqual(source, target)) {
                rollbackIncompleteTarget(target)
                return@withContext OperationResult.failure(
                    "MOVE_FAILED",
                    "Cross-volume move failed verification; original file left untouched."
                )
            }
            val sourceCleaned = unlinkMovedSourceOnly(source)
            if (!sourceCleaned) {
                return@withContext OperationResult.failure(
                    "MOVE_PARTIAL",
                    "Copied to destination, but Android prevented unlinking the original source."
                )
            }
            OperationResult.success(toEntry(target, destRoot, destinationVolumeId), "Moved ${target.name}")
        }.getOrElse {
            OperationResult.failure("MOVE_FAILED", it.message ?: "Move failed.")
        }
    }

    private fun copyRecursiveWithVerification(source: File, target: File, depth: Int, counter: IntArray): Boolean {
        if (depth > 48 || ++counter[0] > 12000) return false
        if (source.isDirectory) {
            if (!target.mkdir()) return false
            val children = source.listFiles() ?: return true
            for (child in children) {
                if (!copyRecursiveWithVerification(child, File(target, child.name), depth + 1, counter)) {
                    rollbackIncompleteTarget(target)
                    return false
                }
            }
            return true
        }
        return runCatching {
            FileInputStream(source).use { input ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                    output.fd.sync()
                }
            }
            target.exists() && target.length() == source.length()
        }.getOrElse {
            runCatching { target.delete() }
            false
        }
    }

    private fun verifyTreeEqual(source: File, target: File): Boolean {
        if (!target.exists()) return false
        if (source.isFile) return target.isFile && source.length() == target.length()
        if (source.isDirectory) {
            if (!target.isDirectory) return false
            val kids = source.listFiles().orEmpty()
            return kids.all { kid -> verifyTreeEqual(kid, File(target, kid.name)) }
        }
        return false
    }

    // Internal helper invoked strictly for failed partial copy rollbacks.
    private fun rollbackIncompleteTarget(target: File) {
        if (target.isDirectory) {
            target.listFiles()?.forEach { rollbackIncompleteTarget(it) }
        }
        runCatching { target.delete() }
    }

    // Internal helper invoked ONLY after verified destination copy during an explicit Move.
    private fun unlinkMovedSourceOnly(source: File): Boolean {
        if (source.isDirectory) {
            val kids = source.listFiles().orEmpty()
            for (kid in kids) {
                if (!unlinkMovedSourceOnly(kid)) return false
            }
        }
        return runCatching { source.delete() }.getOrDefault(false)
    }
}
