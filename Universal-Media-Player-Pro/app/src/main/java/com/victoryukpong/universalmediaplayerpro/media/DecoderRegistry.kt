package com.victoryukpong.universalmediaplayerpro.media

import com.victoryukpong.universalmediaplayerpro.model.DecoderRoute
import com.victoryukpong.universalmediaplayerpro.model.MediaKind
import java.io.InputStream

/**
 * Single decoder registry keyed by MIME type, extension and optional header sniff.
 * Keeps Replay's format matrix inventory centralized without claiming unbuilt decoders work.
 */
object DecoderRegistry {
    val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "jfif", "png", "gif", "webp", "avif", "bmp", "svg", "ico", "tiff", "tif", "apng")
    val ANIMATED_IMAGE_EXTENSIONS = setOf("gif", "apng")
    val VIDEO_EXTENSIONS = setOf("mp4", "m4v", "webm", "ogg", "ogv", "mov", "avi", "mkv", "wmv", "mpg", "mpeg", "3gp", "weba")
    val AUDIO_EXTENSIONS = setOf("mp3", "wav", "oga", "aac", "m4a", "flac", "opus", "mid", "midi")
    val MODEL_3D_EXTENSIONS = setOf("glb", "gltf", "obj", "stl", "ply", "fbx", "bvh", "3ds", "lwo", "lws", "usdz", "usd", "dae", "x", "amf", "3dm")
    val MATERIAL_SIDECAR_EXTENSIONS = setOf("mtl")
    val HTML_EXTENSIONS = setOf("html", "htm", "xhtml", "mht", "mhtml")
    val TEXT_EXTENSIONS = setOf("txt", "md", "json", "xml", "csv", "log", "ini", "conf", "yaml", "yml")

    // Formats currently implemented in the native C++20 MeshParsers + LegacyMeshParsers modules.
    val NATIVE_CPP_MODEL_EXTENSIONS = setOf("glb", "gltf", "obj", "stl", "ply", "bvh", "dae", "fbx", "x", "3ds", "lwo")

    // Image formats with direct platform decode paths in ImageDecoder / BitmapFactory.
    val PLATFORM_IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "jfif", "png", "gif", "webp", "bmp", "avif")

    fun extensionOf(displayName: String): String =
        displayName.substringAfterLast('.', "").lowercase()

    fun classify(displayName: String, mimeType: String?, isDirectory: Boolean): MediaKind {
        if (isDirectory) return MediaKind.FOLDER
        val ext = extensionOf(displayName)
        val mime = mimeType.orEmpty().lowercase()

        // MTL is strictly a material sidecar dependency, never a gallery image.
        if (ext in MATERIAL_SIDECAR_EXTENSIONS) return MediaKind.MATERIAL_SIDECAR
        if (ext in MODEL_3D_EXTENSIONS || mime == "model/gltf-binary" || mime == "model/gltf+json") return MediaKind.MODEL_3D
        if (ext in HTML_EXTENSIONS || mime == "text/html" || mime == "application/xhtml+xml") return MediaKind.HTML
        if (ext in ANIMATED_IMAGE_EXTENSIONS || mime == "image/gif" || mime == "image/apng") return MediaKind.ANIMATED_IMAGE
        if (ext in IMAGE_EXTENSIONS || mime.startsWith("image/")) return MediaKind.IMAGE
        if (ext == "weba") return if (mime.startsWith("audio/")) MediaKind.AUDIO else MediaKind.VIDEO
        if (ext == "ogg") return if (mime.startsWith("video/")) MediaKind.VIDEO else MediaKind.AUDIO
        if (ext in AUDIO_EXTENSIONS || mime.startsWith("audio/")) return MediaKind.AUDIO
        if (ext in VIDEO_EXTENSIONS || mime.startsWith("video/")) return MediaKind.VIDEO
        if (ext in TEXT_EXTENSIONS || mime.startsWith("text/")) return MediaKind.TEXT
        return MediaKind.OTHER
    }

    fun routeFor(displayName: String, mimeType: String?, kind: MediaKind): DecoderRoute {
        val ext = extensionOf(displayName)
        if (ext == "zip" && kind != MediaKind.FOLDER) return DecoderRoute.ARCHIVE
        return when (kind) {
            MediaKind.FOLDER -> DecoderRoute.EXTERNAL_FALLBACK
            MediaKind.MATERIAL_SIDECAR -> DecoderRoute.NATIVE_TEXT
            MediaKind.ANIMATED_IMAGE -> if (ext == "gif" || ext == "webp") {
                DecoderRoute.NATIVE_ANIMATED_IMAGE
            } else {
                // APNG detection is implemented; full compositor fallback keeps honesty.
                DecoderRoute.NATIVE_IMAGE
            }
            MediaKind.IMAGE -> when {
                ext in PLATFORM_IMAGE_EXTENSIONS -> DecoderRoute.NATIVE_IMAGE
                // SVG, ICO, TIFF dedicated adapters are planned milestones.
                else -> DecoderRoute.EXTERNAL_FALLBACK
            }
            MediaKind.VIDEO -> DecoderRoute.MEDIA3_VIDEO
            MediaKind.AUDIO -> DecoderRoute.MEDIA3_AUDIO
            MediaKind.MODEL_3D -> if (ext in NATIVE_CPP_MODEL_EXTENSIONS) {
                DecoderRoute.NATIVE_3D_GLES
            } else {
                DecoderRoute.EXTERNAL_FALLBACK
            }
            MediaKind.HTML -> DecoderRoute.NATIVE_WEB
            MediaKind.TEXT -> DecoderRoute.NATIVE_TEXT
            MediaKind.OTHER -> DecoderRoute.EXTERNAL_FALLBACK
        }
    }

    fun isGalleryPreviewable(kind: MediaKind): Boolean =
        kind != MediaKind.MATERIAL_SIDECAR

    fun nativeSupportNote(displayName: String, kind: MediaKind): String {
        val ext = extensionOf(displayName)
        return when (kind) {
            MediaKind.MODEL_3D -> when (ext) {
                "glb", "gltf" -> "Native C++ glTF 2.0 / GLB parser (PBR base properties; Draco/KTX2/meshopt warnings shown honestly)"
                "obj" -> "Native C++ OBJ parser (neutral fallback material; pick MTL & textures independently)"
                "stl" -> "Native C++ STL parser (binary & ASCII via auto-sniff)"
                "ply" -> "Native C++ PLY parser (ASCII vertices, normals, colors)"
                "bvh" -> "Native C++ BVH hierarchy skeleton parser"
                "dae" -> "Native C++ Collada XML parser (Fast Geometry → Full Load materials, textures, joints & animations)"
                "fbx" -> "Native C++ FBX parser (Binary v7100+ w/ zlib inflate & ASCII via auto-sniff; Fast Geometry → Full Load)"
                "x" -> "Native C++ DirectX .x parser (Text & Binary via auto-sniff; warns honestly on MSZip tzip/bzip)"
                "3ds" -> "Native C++ 3DS binary chunk parser (Z-up normalized, materials, UVs, texture refs & hierarchy pivots)"
                "lwo" -> "Native C++ LightWave IFF parser (LWO2 & legacy LWOB auto-sniff; surfaces, UVs & texture refs)"
                else -> "Importer adapter planned in M4; use Open with for external apps"
            }
            MediaKind.IMAGE -> when (ext) {
                "svg", "ico", "tiff", "tif" -> "Dedicated native adapter planned in M2; use Open with for external apps"
                "avif" -> "Uses platform ImageDecoder where supported by this Android version/device"
                else -> "Native ImageDecoder / BitmapFactory decode"
            }
            MediaKind.ANIMATED_IMAGE -> when (ext) {
                "apng" -> "APNG header detection supported; dedicated multi-frame compositor pending M2"
                else -> "Native AnimatedImageDrawable (API 28+)"
            }
            MediaKind.HTML -> "Built-in HTML / MHTML previewer (folder-limited local origin)"
            MediaKind.MATERIAL_SIDECAR -> "Dependency file for OBJ models (excluded from gallery media)"
            MediaKind.VIDEO, MediaKind.AUDIO -> "Media3 ExoPlayer with device MediaCodec probing"
            MediaKind.TEXT -> "Native bounded text viewer"
            MediaKind.FOLDER -> "Directory"
            MediaKind.OTHER -> "External ACTION_VIEW fallback"
        }
    }

    /**
     * Scans only PNG chunk headers (fixed tiny buffer, no image decode) to detect APNG (`acTL`).
     */
    fun sniffIsApng(stream: InputStream): Boolean {
        return try {
            val sig = ByteArray(8)
            if (readFully(stream, sig) != 8) return false
            val pngSig = byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
            )
            if (!sig.contentEquals(pngSig)) return false
            val header = ByteArray(8)
            var chunksRead = 0
            while (chunksRead < 64) {
                if (readFully(stream, header) != 8) break
                val length = ((header[0].toInt() and 0xFF) shl 24) or
                    ((header[1].toInt() and 0xFF) shl 16) or
                    ((header[2].toInt() and 0xFF) shl 8) or
                    (header[3].toInt() and 0xFF)
                val type = String(header, 4, 4, Charsets.US_ASCII)
                if (type == "acTL") return true
                if (type == "IDAT" || type == "IEND") return false
                if (length < 0) return false
                skipFully(stream, length.toLong() + 4L)
                chunksRead++
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Scans only the RIFF/WEBP header (fixed tiny buffer, no image decode) to detect
     * animated WebP files (`VP8X` animation bit or `ANIM` chunk).
     */
    fun sniffIsAnimatedWebp(stream: InputStream): Boolean {
        return try {
            val riff = ByteArray(12)
            if (readFully(stream, riff) != 12) return false
            if (String(riff, 0, 4, Charsets.US_ASCII) != "RIFF" ||
                String(riff, 8, 4, Charsets.US_ASCII) != "WEBP"
            ) return false

            val chunkHeader = ByteArray(8)
            var chunksRead = 0
            while (chunksRead < 16) {
                if (readFully(stream, chunkHeader) != 8) break
                val tag = String(chunkHeader, 0, 4, Charsets.US_ASCII)
                val chunkSize = (chunkHeader[4].toInt() and 0xFF) or
                    ((chunkHeader[5].toInt() and 0xFF) shl 8) or
                    ((chunkHeader[6].toInt() and 0xFF) shl 16) or
                    ((chunkHeader[7].toInt() and 0xFF) shl 24)
                if (chunkSize < 0) return false
                if (tag == "ANIM") return true
                if (tag == "VP8X" && chunkSize >= 1) {
                    val flags = stream.read()
                    if (flags < 0) return false
                    if ((flags and 0x02) != 0) return true
                    val remaining = chunkSize.toLong() - 1L + (chunkSize and 1).toLong()
                    if (remaining > 0L) skipFully(stream, remaining)
                } else {
                    if (tag == "VP8 " || tag == "VP8L") return false
                    skipFully(stream, chunkSize.toLong() + (chunkSize and 1).toLong())
                }
                chunksRead++
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun readFully(stream: InputStream, buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val n = stream.read(buf, total, buf.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun skipFully(stream: InputStream, bytes: Long) {
        var remaining = bytes
        val scratch = ByteArray(1024)
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val n = stream.read(scratch, 0, minOf(remaining, scratch.size.toLong()).toInt())
                if (n <= 0) break
                remaining -= n
            }
        }
    }
}
