package com.victoryukpong.universalmediaplayerpro.graphics

import android.net.Uri
import android.util.Base64
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.storage.DocumentTreeRepository
import com.victoryukpong.universalmediaplayerpro.storage.FileManagerHelpers
import org.json.JSONObject
import java.io.File

/**
 * Finds the files a model refers to (MTL, textures, glTF buffers) next to the model,
 * for both plain files (all-files browser) and Storage Access Framework folders.
 * Performs I/O: call from a background dispatcher.
 */
class ModelSidecars(
    private val documents: DocumentTreeRepository,
    private val model: FileEntry
) {
    private class Item(val name: String, val uri: Uri, val isDirectory: Boolean)

    private val listings = HashMap<String, List<Item>>()

    private fun list(dir: Uri): List<Item> = listings.getOrPut(dir.toString()) {
        runCatching {
            if (dir.scheme == "file") {
                File(requireNotNull(dir.path)).listFiles().orEmpty()
                    .map { Item(it.name, Uri.fromFile(it), it.isDirectory) }
            } else {
                documents.listChildrenPaged(dir, dir)
                    .map { Item(it.displayName, it.uri, it.isDirectory) }
            }
        }.getOrDefault(emptyList())
    }

    private fun parentDir(): Uri? =
        if (model.uri.scheme == "file") {
            model.uri.path?.let { File(it).parentFile }?.let { Uri.fromFile(it) }
        } else {
            model.parentUri
        }

    fun find(reference: String): Uri? {
        val root = parentDir() ?: return null
        val parts = Uri.decode(reference).replace('\\', '/').split('/')
            .filter { it.isNotEmpty() && it != "." }
        val fileName = parts.lastOrNull() ?: return null

        var dir: Uri? = root
        for (segment in parts.dropLast(1)) {
            dir = dir?.let { current ->
                list(current).firstOrNull { it.isDirectory && it.name.equals(segment, ignoreCase = true) }?.uri
            }
        }
        val folders = listOfNotNull(dir, root) + list(root)
            .filter { it.isDirectory && it.name.lowercase() in TEXTURE_FOLDERS }
            .map { it.uri }
        for (folder in folders) {
            val files = list(folder).filter { !it.isDirectory }
            val match = FileManagerHelpers.matchSidecarName(fileName, files.map { it.name })
            val name = match.exactMatches.singleOrNull() ?: match.baseMatches.singleOrNull { isImage(it) }
            if (name != null) return files.first { it.name == name }.uri
        }
        return null
    }

    fun findMtlText(modelName: String, objBytes: ByteArray): String? {
        val head = String(objBytes, 0, minOf(objBytes.size, 64 * 1024), Charsets.UTF_8)
        val declared = head.lineSequence().map { it.trim() }
            .firstOrNull { it.startsWith("mtllib ") }?.removePrefix("mtllib ")?.trim()
        val uri = declared?.let { find(it) }
            ?: find(modelName.substringBeforeLast('.') + ".mtl")
            ?: return null
        return runCatching { documents.readTextPreview(uri, maxChars = 1024 * 1024).first }.getOrNull()
    }

    /** Replaces external buffer URIs with data URIs so the native parser gets one self-contained file. */
    fun inlineGltfBuffers(bytes: ByteArray): ByteArray {
        val root = JSONObject(String(bytes, Charsets.UTF_8))
        val buffers = root.optJSONArray("buffers") ?: return bytes
        var changed = false
        for (i in 0 until buffers.length()) {
            val buffer = buffers.getJSONObject(i)
            val uri = buffer.optString("uri")
            if (uri.isEmpty() || uri.startsWith("data:")) continue
            val source = find(uri) ?: throw IllegalStateException("Missing glTF buffer file: $uri")
            val data = documents.readBytesBounded(source, MAX_BUFFER_BYTES)
            buffer.put("uri", "data:application/octet-stream;base64," + Base64.encodeToString(data, Base64.NO_WRAP))
            changed = true
        }
        return if (changed) root.toString().toByteArray(Charsets.UTF_8) else bytes
    }

    private fun isImage(name: String) = name.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS

    private companion object {
        const val MAX_BUFFER_BYTES = 128 * 1024 * 1024
        val TEXTURE_FOLDERS = setOf("textures", "texture", "tex", "maps", "images")
        val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "bmp")
    }
}
