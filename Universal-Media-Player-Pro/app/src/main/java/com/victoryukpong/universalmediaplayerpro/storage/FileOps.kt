package com.victoryukpong.universalmediaplayerpro.storage

import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * Recursive copy/move/delete on plain files for the all-files browser. Pure JVM code so it is
 * unit-testable. Nothing is ever overwritten, and symbolic links are never followed.
 */
object FileOps {
    fun isLink(file: File): Boolean = Files.isSymbolicLink(file.toPath())

    /** "photo.jpg" -> "photo (2).jpg" when the name is already taken. */
    fun freeName(directory: File, name: String): File {
        var candidate = File(directory, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val suffix = if (dot > 0) name.substring(dot) else ""
        var index = 2
        while (candidate.exists()) {
            candidate = File(directory, "$stem ($index)$suffix")
            index++
        }
        return candidate
    }

    fun isInside(directory: File, possibleParent: File): Boolean {
        val child = directory.canonicalFile.toPath()
        return child.startsWith(possibleParent.canonicalFile.toPath())
    }

    fun createFolder(parent: File, name: String): File {
        require(FileManagerHelpers.isSafeFileName(name)) { "Invalid folder name." }
        val folder = File(parent, name.trim())
        if (folder.exists()) throw IOException("“${folder.name}” already exists.")
        if (!folder.mkdir()) throw IOException("Android refused to create a folder here.")
        return folder
    }

    fun rename(source: File, name: String): File {
        require(FileManagerHelpers.isSafeFileName(name)) { "Invalid file name." }
        val target = File(source.parentFile, name.trim())
        // Case-only renames are allowed; anything else that exists is protected.
        if (target.exists() && !target.name.equals(source.name, ignoreCase = true)) {
            throw IOException("“${target.name}” already exists.")
        }
        if (!source.renameTo(target)) throw IOException("Android refused to rename “${source.name}”.")
        return target
    }

    fun delete(source: File, isCancelled: () -> Boolean = { false }) {
        if (isCancelled()) throw InterruptedException("Delete cancelled.")
        if (source.isDirectory && !isLink(source)) {
            val children = source.listFiles() ?: throw IOException("Cannot read “${source.name}”.")
            children.forEach { delete(it, isCancelled) }
        }
        if (!source.delete()) throw IOException("Could not delete “${source.name}”.")
    }

    fun copy(source: File, targetDirectory: File, isCancelled: () -> Boolean = { false }): File {
        require(targetDirectory.isDirectory) { "The destination is not a folder." }
        if (source.isDirectory && isInside(targetDirectory, source)) {
            throw IOException("A folder cannot be copied into itself.")
        }
        val target = freeName(targetDirectory, source.name)
        try {
            copyInto(source, target, isCancelled)
        } catch (error: Throwable) {
            // Remove only what this operation created.
            runCatching { delete(target) }
            throw error
        }
        return target
    }

    private fun copyInto(source: File, target: File, isCancelled: () -> Boolean) {
        if (isCancelled()) throw InterruptedException("Copy cancelled.")
        if (isLink(source)) throw IOException("Links are not copied: “${source.name}”.")
        if (source.isDirectory) {
            if (!target.mkdir()) throw IOException("Could not create “${target.name}”.")
            val children = source.listFiles() ?: throw IOException("Cannot read “${source.name}”.")
            children.forEach { copyInto(it, File(target, it.name), isCancelled) }
        } else {
            source.inputStream().use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (isCancelled()) throw InterruptedException("Copy cancelled.")
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                }
            }
            if (target.length() != source.length()) throw IOException("Copy of “${source.name}” is incomplete.")
            target.setLastModified(source.lastModified())
        }
    }

    fun move(source: File, targetDirectory: File, isCancelled: () -> Boolean = { false }): File {
        if (source.parentFile?.canonicalFile == targetDirectory.canonicalFile) return source
        if (source.isDirectory && isInside(targetDirectory, source)) {
            throw IOException("A folder cannot be moved into itself.")
        }
        val target = freeName(targetDirectory, source.name)
        if (source.renameTo(target)) return target // same volume
        val copied = copy(source, targetDirectory, isCancelled)
        delete(source) // only after the copy is complete and verified
        return copied
    }
}
