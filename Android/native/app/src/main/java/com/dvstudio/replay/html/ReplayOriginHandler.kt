package com.dvstudio.replay.html

import android.net.Uri
import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader
import com.dvstudio.replay.model.StorageBackendType
import com.dvstudio.replay.storage.MimeSupport
import com.dvstudio.replay.storage.StorageRepository
import java.io.ByteArrayInputStream
import java.io.FileInputStream
import java.io.InputStream
import java.util.Locale

/**
 * Serverless virtual-origin PathHandlers under `https://replay-files.invalid`:
 * - `/root/<volumeId>/<relativePath>` -> AllFilesStorageBackend (full project-relative offline resolution)
 * - `/files/<relativePath>`           -> SafStorageBackend
 * - `/media/<relativePath>`           -> MediaStoreBackend
 */
class ReplayOriginHandler(
    private val repository: StorageRepository
) {
    @Volatile
    var activeProjectRootRelativeDir: String = ""

    @Volatile
    var activeProjectBackend: StorageBackendType = StorageBackendType.ALL_FILES

    @Volatile
    var activeProjectVolumeId: String = "primary"

    fun buildPreviewLoader(previewHost: String = "replay-files.invalid"): WebViewAssetLoader {
        return WebViewAssetLoader.Builder()
            .setDomain(previewHost)
            .addPathHandler("/root/", AllFilesPathHandler())
            .addPathHandler("/files/", SafPathHandler())
            .addPathHandler("/media/", MediaStorePathHandler())
            .build()
    }

    private inner class AllFilesPathHandler : WebViewAssetLoader.PathHandler {
        override fun handle(path: String): WebResourceResponse {
            val decoded = Uri.decode(path)
            if (decoded.contains('\\') || decoded.contains('\u0000')) {
                return errorResponse(400, "Bad Request", "Invalid local path.")
            }
            val segments = decoded.split('/').filter { it.isNotEmpty() }
            if (segments.size < 2 || segments.any { it == "." || it == ".." }) {
                return errorResponse(404, "Not Found", "Local path requires storage volume and file name.")
            }
            val volumeId = segments.first()
            val relPath = segments.drop(1).joinToString("/")
            val direct = repository.allFiles.resolveFile(relPath, volumeId)
            val resolvedFile = if (direct != null && direct.exists() && direct.isFile && direct.canRead()) {
                direct
            } else {
                // Fallback for root-leading HTML references resolved inside active HTML project folder
                val projRoot = activeProjectRootRelativeDir.trim('/')
                if (projRoot.isNotEmpty() && activeProjectBackend == StorageBackendType.ALL_FILES && activeProjectVolumeId == volumeId) {
                    val candidate = repository.allFiles.resolveFile("$projRoot/$relPath", volumeId)
                    if (candidate != null && candidate.exists() && candidate.isFile && candidate.canRead()) candidate else null
                } else null
            } ?: return errorResponse(404, "Not Found", "The selected local file was not found.")

            val name = resolvedFile.name
            val mime = MimeSupport.resolveMime(name)
            val stream = runCatching { FileInputStream(resolvedFile) }.getOrNull()
                ?: return errorResponse(403, "Forbidden", "Android could not read this local file.")
            return okStreamResponse(name, mime, stream)
        }
    }

    private inner class SafPathHandler : WebViewAssetLoader.PathHandler {
        override fun handle(path: String): WebResourceResponse {
            val decoded = Uri.decode(path)
            if (decoded.contains('\\') || decoded.contains('\u0000')) {
                return errorResponse(400, "Bad Request", "Invalid local path.")
            }
            val segments = decoded.split('/').filter { it.isNotEmpty() }
            if (segments.isEmpty() || segments.any { it == "." || it == ".." }) {
                return errorResponse(400, "Bad Request", "Invalid local path.")
            }
            val relPath = segments.joinToString("/")
            val doc = repository.saf.resolveDocument(relPath)
                ?: return errorResponse(404, "Not Found", "The selected SAF file was not found.")
            if (!doc.isFile || !doc.canRead()) {
                return errorResponse(403, "Forbidden", "This SAF item is not readable.")
            }
            val name = doc.name ?: segments.last()
            val mime = MimeSupport.resolveMime(name, doc.type)
            return openSafStreamResponse(relPath, name, mime)
        }
    }

    private fun openSafStreamResponse(relPath: String, name: String, mime: String): WebResourceResponse {
        val doc = repository.saf.resolveDocument(relPath)
            ?: return errorResponse(404, "Not Found", "The selected SAF file was not found.")
        val stream = safContentResolverStream(doc.uri)
            ?: return errorResponse(404, "Not Found", "Android could not read this SAF file.")
        return okStreamResponse(name, mime, stream)
    }

    private inner class MediaStorePathHandler : WebViewAssetLoader.PathHandler {
        override fun handle(path: String): WebResourceResponse {
            val decoded = Uri.decode(path)
            val found = runCatching { repository.mediaStore.findByRelativePath(decoded) }.getOrNull()
                ?: return errorResponse(404, "Not Found", "The indexed media item was not found.")
            val stream = mediaContentResolverStream(found.first)
                ?: return errorResponse(404, "Not Found", "Android could not read this media item.")
            return okStreamResponse(decoded.substringAfterLast('/'), found.second, stream)
        }
    }

    var resolverProvider: ((Uri) -> InputStream?)? = null

    private fun safContentResolverStream(uri: Uri): InputStream? = resolverProvider?.invoke(uri)
    private fun mediaContentResolverStream(uri: Uri): InputStream? = resolverProvider?.invoke(uri)

    private fun okStreamResponse(name: String, mime: String, stream: InputStream): WebResourceResponse {
        val extension = MimeSupport.extensionOf(name).lowercase(Locale.ROOT)
        val textMime = MimeSupport.isTextMime(mime)
        val headers = linkedMapOf(
            "Cache-Control" to "no-store",
            "X-Content-Type-Options" to "nosniff",
            "Access-Control-Allow-Origin" to "https://appassets.androidplatform.net"
        )
        if (extension in setOf("html", "htm", "xhtml")) {
            headers["Content-Security-Policy"] =
                "default-src 'self' data: blob:; img-src 'self' data: blob:; media-src 'self' data: blob:; " +
                "style-src 'self' 'unsafe-inline' data: blob:; script-src 'self' 'unsafe-inline' blob: 'wasm-unsafe-eval'; " +
                "font-src 'self' data: blob:; connect-src 'self' data: blob:; worker-src 'self' blob:; frame-src 'self'; " +
                "object-src 'none'; base-uri 'self'; form-action 'none'"
            headers["Referrer-Policy"] = "no-referrer"
        }
        return WebResourceResponse(mime, if (textMime) "UTF-8" else null, 200, "OK", headers, stream)
    }

    fun errorResponse(status: Int, reason: String, message: String): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "UTF-8",
            status,
            reason,
            mapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff"),
            ByteArrayInputStream(message.toByteArray(Charsets.UTF_8))
        )
    }
}
