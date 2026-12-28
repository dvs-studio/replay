package com.victoryukpong.universalmediaplayerpro.model

import android.net.Uri

enum class Destination(val label: String) {
    FILES("Files"),
    IMAGES("Images"),
    VIDEO("Video"),
    AUDIO("Audio"),
    THREE_D("3D"),
    TOOLS("Tools"),
    SETTINGS("Settings")
}

enum class MediaKind(val label: String) {
    FOLDER("Folder"),
    IMAGE("Image"),
    ANIMATED_IMAGE("Animated"),
    VIDEO("Video"),
    AUDIO("Audio"),
    MODEL_3D("3D Model"),
    MATERIAL_SIDECAR("Material"),
    HTML("HTML"),
    TEXT("Text"),
    OTHER("File")
}

enum class DecoderRoute(val label: String) {
    NATIVE_IMAGE("Native ImageDecoder / Bitmap"),
    NATIVE_ANIMATED_IMAGE("Native AnimatedImageDrawable"),
    MEDIA3_VIDEO("Media3 ExoPlayer (Video)"),
    MEDIA3_AUDIO("Media3 ExoPlayer (Audio)"),
    NATIVE_3D_GLES("Native OpenGL ES (C++/NDK)"),
    NATIVE_TEXT("Native Text Viewer"),
    NATIVE_WEB("Built-in web previewer"),
    ARCHIVE("ZIP preview"),
    EXTERNAL_FALLBACK("External App (ACTION_VIEW)")
}

enum class SourceType {
    SAF,
    MEDIASTORE,
    FILE
}

enum class SortField(val label: String) {
    NAME("Name"),
    DATE("Date modified"),
    SIZE("Size"),
    TYPE("Type"),
    CREATED("Date created")
}

enum class SortOrder(val label: String) {
    ASC("Ascending"),
    DESC("Descending")
}

enum class ViewMode {
    GRID,
    LIST
}

enum class BrowserFilter(val label: String) {
    ALL("All"),
    IMAGES("Images"),
    VIDEO("Video"),
    AUDIO("Audio"),
    MODELS("3D"),
    DOCUMENTS("Docs / Web")
}

enum class FeatureStatus(val label: String) {
    PLANNED("Planned / not implemented"),
    PARTIAL("Partial / experimental"),
    IMPLEMENTED_AUTO_TESTED("Implemented + automated tested"),
    EXTERNAL_FALLBACK("Unsupported / external fallback")
}

data class FileEntry(
    val uri: Uri,
    val parentUri: Uri? = null,
    val documentId: String? = null,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val kind: MediaKind,
    val isDirectory: Boolean,
    val sourceType: SourceType,
    val supportsRename: Boolean = false,
    val supportsDelete: Boolean = false,
    val supportsMove: Boolean = false,
    val supportsCopy: Boolean = false,
    val supportsWrite: Boolean = false,
    val supportsThumbnail: Boolean = false,
    val providerFlags: Int = 0,
    /** Best known creation time; 0 when the source does not report one. */
    val createdMs: Long = 0
) {
    val extension: String
        get() = displayName.substringAfterLast('.', "").lowercase()
}

data class SavedTreeGrant(
    val uriString: String,
    val label: String,
    val canRead: Boolean,
    val canWrite: Boolean,
    val isRevoked: Boolean = false
) {
    val uri: Uri get() = Uri.parse(uriString)
}

data class BreadcrumbItem(
    val uri: Uri,
    val label: String
)

data class SidecarMatchResult(
    val matchedUri: Uri? = null,
    val matchedName: String? = null,
    val matchReason: String = "",
    val ambiguousCandidates: List<FileEntry> = emptyList()
)

data class WaveformEnvelope(
    val peaks: List<Float>,
    val rms: List<Float>,
    val durationMs: Long,
    val sampleRate: Int,
    val channels: Int,
    val isComplete: Boolean
)
