package com.victoryukpong.universalmediaplayerpro.storage

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** All presets write standard .zip files that any unzip tool opens. */
enum class ZipPreset(val label: String, val note: String?) {
    DEFAULT("Default", null),
    STORE("Store only", "Fastest. Files are packed together without shrinking, so the ZIP is about as big as the originals."),
    FAST("Fast", "Quicker than Default. The ZIP is usually a little bigger."),
    MAXIMUM("Maximum", "Slower than Default, for a slightly smaller ZIP."),
    SMART("Smart media", "Packs photos, video, music and archives as they are (they are already compressed) and squeezes everything else hardest. Saves time on media folders."),
    SMALLEST("Smallest (try all)", "Tries several methods on every file and keeps the smallest. Much slower, and often only slightly smaller than Maximum. Media files will barely shrink with any method.")
}

data class ZipReport(val files: Int, val inputBytes: Long, val outputBytes: Long)

data class ZipItem(val path: String, val isDirectory: Boolean, val size: Long)

object ZipTools {
    private val ALREADY_COMPRESSED = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "avif", "heic", "mp4", "m4v", "mov", "mkv", "webm", "avi",
        "mp3", "aac", "m4a", "ogg", "opus", "flac", "zip", "7z", "rar", "gz", "xz", "bz2", "apk",
        "jar", "docx", "xlsx", "pptx", "odt", "pdf", "usdz"
    )

    private class Method(val level: Int, val strategy: Int, val stored: Boolean = false)

    private class TunedZip(out: OutputStream) : ZipOutputStream(out) {
        fun use(method: Method) {
            def.setStrategy(method.strategy)
            def.setLevel(method.level)
        }
    }

    /**
     * Compresses [sources] into [target], which must not exist. The output is written to a
     * temporary file and renamed at the end, so a failure or cancel leaves nothing behind.
     * [progress] receives 0..1.
     */
    fun compress(
        sources: List<File>,
        target: File,
        preset: ZipPreset,
        progress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): ZipReport {
        if (target.exists()) throw IOException("“${target.name}” already exists.")
        val entries = ArrayList<Pair<File, String>>()
        fun walk(file: File, path: String) {
            if (FileOps.isLink(file)) return
            if (file.isDirectory) {
                val children = file.listFiles() ?: throw IOException("Cannot read “${file.name}”.")
                entries.add(file to "$path/")
                children.sortedBy { it.name }.forEach { walk(it, "$path/${it.name}") }
            } else {
                entries.add(file to path)
            }
        }
        sources.forEach { walk(it, it.name) }
        val inputBytes = entries.sumOf { if (it.first.isFile) it.first.length() else 0L }
        // Trial passes read each file again; count them so the bar moves steadily.
        val passes = when (preset) { ZipPreset.SMALLEST -> 4; ZipPreset.STORE -> 2; else -> 1 }
        val total = (inputBytes * passes).coerceAtLeast(1)
        var readSoFar = 0L
        val buffer = ByteArray(64 * 1024)
        fun read(file: File, block: (Int) -> Unit) {
            file.inputStream().use { input ->
                while (true) {
                    if (isCancelled()) throw InterruptedException("Compression cancelled.")
                    val n = input.read(buffer)
                    if (n < 0) break
                    block(n)
                    readSoFar += n
                    progress((readSoFar.toFloat() / total).coerceAtMost(1f))
                }
            }
        }

        fun trial(file: File, method: Method): Long {
            val deflater = Deflater(method.level, true)
            deflater.setStrategy(method.strategy)
            val out = ByteArray(64 * 1024)
            var size = 0L
            try {
                read(file) { n ->
                    deflater.setInput(buffer, 0, n)
                    while (!deflater.needsInput()) size += deflater.deflate(out)
                }
                deflater.finish()
                while (!deflater.finished()) size += deflater.deflate(out)
            } finally {
                deflater.end()
            }
            return size
        }

        val normal = Method(Deflater.DEFAULT_COMPRESSION, Deflater.DEFAULT_STRATEGY)
        val best = Method(Deflater.BEST_COMPRESSION, Deflater.DEFAULT_STRATEGY)
        val none = Method(Deflater.NO_COMPRESSION, Deflater.DEFAULT_STRATEGY, stored = true)
        fun methodFor(file: File): Method = when (preset) {
            ZipPreset.DEFAULT -> normal
            ZipPreset.STORE -> none
            ZipPreset.FAST -> Method(Deflater.BEST_SPEED, Deflater.DEFAULT_STRATEGY)
            ZipPreset.MAXIMUM -> best
            ZipPreset.SMART -> if (file.extension.lowercase() in ALREADY_COMPRESSED) none else best
            ZipPreset.SMALLEST -> listOf(best, Method(Deflater.BEST_COMPRESSION, Deflater.FILTERED),
                Method(Deflater.BEST_COMPRESSION, Deflater.HUFFMAN_ONLY))
                .map { it to trial(file, it) }
                .minBy { it.second }
                .let { if (it.second >= file.length()) none else it.first }
        }

        val part = File(target.parentFile, ".${target.name}.part")
        try {
            TunedZip(BufferedOutputStream(FileOutputStream(part))).use { zip ->
                entries.forEach { (file, path) ->
                    val entry = ZipEntry(path)
                    entry.time = file.lastModified()
                    if (file.isDirectory) {
                        entry.method = ZipEntry.STORED
                        entry.size = 0; entry.compressedSize = 0; entry.crc = 0
                        zip.putNextEntry(entry)
                    } else {
                        val method = methodFor(file)
                        if (method.stored) {
                            // Stored entries need their size and checksum before the data.
                            val crc = CRC32()
                            var size = 0L
                            if (preset == ZipPreset.STORE) read(file) { n -> crc.update(buffer, 0, n); size += n }
                            else file.inputStream().use { input ->
                                while (true) { val n = input.read(buffer); if (n < 0) break; crc.update(buffer, 0, n); size += n }
                            }
                            entry.method = ZipEntry.STORED
                            entry.size = size; entry.compressedSize = size; entry.crc = crc.value
                        } else {
                            zip.use(method)
                        }
                        zip.putNextEntry(entry)
                        read(file) { n -> zip.write(buffer, 0, n) }
                    }
                    zip.closeEntry()
                }
            }
            if (target.exists() || !part.renameTo(target)) throw IOException("Could not finish “${target.name}”.")
        } catch (error: Throwable) {
            part.delete()
            throw error
        }
        progress(1f)
        return ZipReport(entries.count { it.first.isFile }, inputBytes, target.length())
    }

    /** The folders and files directly inside [folder] ("" for the top, otherwise ending in "/"). */
    fun childrenOf(entries: List<ZipItem>, folder: String): List<ZipItem> {
        val result = LinkedHashMap<String, ZipItem>()
        entries.forEach { item ->
            if (!item.path.startsWith(folder) || item.path == folder) return@forEach
            val rest = item.path.substring(folder.length)
            val slash = rest.indexOf('/')
            if (slash < 0) {
                result[rest] = item
            } else {
                val name = folder + rest.substring(0, slash + 1)
                result.getOrPut(name) { ZipItem(name, true, 0) }
            }
        }
        return result.values.sortedWith(compareBy<ZipItem> { !it.isDirectory }.thenBy { it.path.lowercase() })
    }
}
