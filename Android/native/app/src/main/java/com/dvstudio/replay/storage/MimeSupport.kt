package com.dvstudio.replay.storage

import android.webkit.MimeTypeMap
import com.dvstudio.replay.model.FileCategory
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object MimeSupport {
    private val imageExts = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif", "svg", "ico", "tif", "tiff"
    )
    private val videoExts = setOf(
        "mp4", "m4v", "webm", "mkv", "mov", "avi", "3gp", "ts", "mts", "m2ts", "ogv"
    )
    private val audioExts = setOf(
        "mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac", "weba", "mid", "midi"
    )
    private val model3dExts = setOf(
        "glb", "gltf", "fbx", "bvh", "obj", "stl", "ply", "3ds", "lwo", "lwo2"
    )
    private val htmlExts = setOf("html", "htm", "xhtml")

    fun extensionOf(name: String): String {
        val idx = name.lastIndexOf('.')
        return if (idx > 0 && idx < name.length - 1) {
            name.substring(idx + 1).lowercase(Locale.ROOT)
        } else {
            ""
        }
    }

    fun explicitMime(extension: String): String? = when (extension.lowercase(Locale.ROOT)) {
        "html", "htm" -> "text/html"
        "xhtml" -> "application/xhtml+xml"
        "css" -> "text/css"
        "js", "mjs", "cjs" -> "text/javascript"
        "json", "map" -> "application/json"
        "wasm" -> "application/wasm"
        "xml" -> "application/xml"
        "svg" -> "image/svg+xml"
        "txt", "md", "csv" -> "text/plain"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "glb" -> "model/gltf-binary"
        "gltf" -> "model/gltf+json"
        "ktx2" -> "image/ktx2"
        "bin" -> "application/octet-stream"
        "obj", "mtl", "stl", "ply", "fbx", "bvh", "3ds", "lwo", "lwo2" -> "application/octet-stream"
        "webp" -> "image/webp"
        "avif" -> "image/avif"
        "heic", "heif" -> "image/heic"
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "ogg", "oga", "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        else -> null
    }

    fun resolveMime(name: String, providerMime: String? = null): String {
        if (!providerMime.isNullOrBlank() && providerMime != "application/octet-stream") {
            return providerMime
        }
        val ext = extensionOf(name)
        return explicitMime(ext)
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }

    fun classify(name: String, isDirectory: Boolean, mimeType: String? = null): FileCategory {
        if (isDirectory) return FileCategory.FOLDER
        val ext = extensionOf(name)
        if (ext in model3dExts) return FileCategory.MODEL_3D
        if (ext in htmlExts) return FileCategory.HTML
        if (ext in imageExts) return FileCategory.IMAGE
        if (ext in videoExts) return FileCategory.VIDEO
        if (ext in audioExts) return FileCategory.AUDIO
        val mime = (mimeType ?: "").lowercase(Locale.ROOT)
        return when {
            mime == "text/html" || mime == "application/xhtml+xml" -> FileCategory.HTML
            mime.startsWith("image/") -> FileCategory.IMAGE
            mime.startsWith("video/") -> FileCategory.VIDEO
            mime.startsWith("audio/") -> FileCategory.AUDIO
            mime.startsWith("model/") -> FileCategory.MODEL_3D
            else -> FileCategory.OTHER
        }
    }

    fun isTextMime(mime: String): Boolean {
        val m = mime.lowercase(Locale.ROOT)
        return m.startsWith("text/") || m in setOf(
            "application/xhtml+xml",
            "application/javascript",
            "text/javascript",
            "application/json",
            "application/xml",
            "image/svg+xml"
        )
    }

    fun validDisplayName(name: String): Boolean {
        return name.isNotBlank() &&
            name.length <= 240 &&
            name != "." &&
            name != ".." &&
            !name.contains('/') &&
            !name.contains('\\') &&
            !name.contains('\u0000')
    }

    fun sanitizeRelativePath(raw: String): String? {
        val normalized = raw.trim('/')
        if (normalized.contains('\\') || normalized.contains('\u0000')) return null
        if (normalized.isEmpty()) return ""
        val parts = normalized.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
        return parts.joinToString("/")
    }

    fun isRestrictedScopedAndroidFolder(relativePath: String): Boolean {
        val clean = relativePath.trim('/').lowercase(Locale.ROOT)
        return clean == "android/data" ||
            clean.startsWith("android/data/") ||
            clean == "android/obb" ||
            clean.startsWith("android/obb/")
    }

    fun formatSize(bytes: Long): String {
        if (bytes < 0) return "--"
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatDate(millis: Long): String {
        if (millis <= 0L) return ""
        return SimpleDateFormat("MMM d, yyyy HH:mm", Locale.getDefault()).format(Date(millis))
    }
}
