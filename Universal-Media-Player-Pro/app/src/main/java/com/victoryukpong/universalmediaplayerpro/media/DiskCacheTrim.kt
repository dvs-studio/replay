package com.victoryukpong.universalmediaplayerpro.media

import java.io.File

/** Deletes the least recently used cache files until the folder fits in [maxBytes]. */
fun trimCacheDirectory(directory: File, maxBytes: Long) {
    val files = directory.listFiles()?.filter { it.isFile } ?: return
    var total = files.sumOf { it.length() }
    if (total <= maxBytes) return
    for (file in files.sortedBy { it.lastModified() }) {
        val length = file.length()
        if (file.delete()) total -= length
        if (total <= maxBytes * 3 / 4) return
    }
}
