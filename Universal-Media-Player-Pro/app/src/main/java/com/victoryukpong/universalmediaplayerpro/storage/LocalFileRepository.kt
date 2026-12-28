package com.victoryukpong.universalmediaplayerpro.storage

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.webkit.MimeTypeMap
import com.victoryukpong.universalmediaplayerpro.media.DecoderRegistry
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.model.SourceType
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes

/**
 * Direct file-system access used once the user has granted "All files access".
 * Android still protects system partitions and other apps' private data on unrooted devices.
 */
class LocalFileRepository(private val context: Context) {
    class Volume(val label: String, val directory: File)

    fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    /** Settings page for Android 11+. Older versions use a normal runtime permission instead. */
    fun allFilesSettingsIntent(): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val perApp = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        return if (perApp.resolveActivity(context.packageManager) != null) perApp
        else Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
    }

    fun volumes(): List<Volume> {
        @Suppress("DEPRECATION")
        val internal = Environment.getExternalStorageDirectory()
        // Removable cards show up as <card>/Android/data/<package>/files.
        val cards = context.getExternalFilesDirs(null).filterNotNull()
            .mapNotNull { dir -> dir.absolutePath.substringBefore("/Android/", "").takeIf { it.isNotEmpty() } }
            .map(::File)
            .filter { it != internal }
        return buildList {
            add(Volume("Internal storage", internal))
            cards.forEachIndexed { index, dir ->
                add(Volume(if (cards.size == 1) "SD card / USB" else "Card ${index + 1}", dir))
            }
            add(Volume("System root", File("/")))
        }
    }

    /** Null means Android does not let this app read the folder. */
    fun list(directory: File, showHidden: Boolean): List<FileEntry>? =
        directory.listFiles()
            ?.filter { showHidden || !it.name.startsWith(".") }
            ?.map(::entryFor)

    /** Many Android file systems do not keep a creation time and report the modified time. */
    private fun createdTime(file: File): Long = runCatching {
        Files.readAttributes(file.toPath(), BasicFileAttributes::class.java).creationTime().toMillis()
    }.getOrDefault(0L)

    fun entryFor(file: File): FileEntry {
        val isDirectory = file.isDirectory
        val extension = file.name.substringAfterLast('.', "").lowercase()
        val mime = if (isDirectory) "inode/directory"
        else MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
        val writable = file.canWrite()
        return FileEntry(
            uri = Uri.fromFile(file),
            parentUri = file.parentFile?.let { Uri.fromFile(it) },
            documentId = file.absolutePath,
            displayName = file.name,
            mimeType = mime,
            sizeBytes = if (isDirectory) -1L else file.length(),
            lastModifiedMs = file.lastModified(),
            kind = DecoderRegistry.classify(file.name, mime, isDirectory),
            isDirectory = isDirectory,
            sourceType = SourceType.FILE,
            supportsRename = writable,
            supportsDelete = writable,
            supportsMove = writable,
            supportsCopy = file.canRead(),
            supportsWrite = writable,
            createdMs = createdTime(file)
        )
    }
}
