package com.dvstudio.replay.model

import org.json.JSONArray
import org.json.JSONObject

enum class StorageBackendType(val wireName: String, val displayLabel: String) {
    ALL_FILES("all_files", "Device Storage"),
    SAF_TREE("saf", "Selected Folder"),
    MEDIA_STORE("media", "Media Library")
}

enum class FileCategory {
    FOLDER,
    IMAGE,
    VIDEO,
    AUDIO,
    MODEL_3D,
    HTML,
    OTHER
}

enum class SortOrder(val label: String) {
    NAME_ASC("Name (A-Z)"),
    NAME_DESC("Name (Z-A)"),
    MODIFIED_DESC("Newest first"),
    SIZE_DESC("Largest first"),
    TYPE("Type")
}

data class FileCapabilities(
    val canRead: Boolean,
    val canRename: Boolean,
    val canCopy: Boolean,
    val canMove: Boolean,
    // Delete is permanently disabled by product policy across the Android app.
    val deletePermitted: Boolean = false
)

data class StorageVolumeRoot(
    val id: String,
    val label: String,
    val rootPath: String,
    val isPrimary: Boolean
)

data class FileEntry(
    val id: String,
    val backend: StorageBackendType,
    val relativePath: String,
    val absolutePathOrUri: String,
    val name: String,
    val extension: String,
    val mimeType: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val category: FileCategory,
    val capabilities: FileCapabilities,
    val mediaType: Int = 0,
    val volumeId: String = "primary"
)

data class PermissionSnapshot(
    val allFilesGranted: Boolean,
    val allFilesNeedsSpecialSettings: Boolean,
    val safTreeGranted: Boolean,
    val safTreeLabel: String,
    val safWritable: Boolean,
    val mediaStoreGranted: Boolean,
    val mediaPartialVisual: Boolean
)

enum class TransferMode {
    COPY,
    MOVE
}

data class PendingTransfer(
    val mode: TransferMode,
    val entries: List<FileEntry>,
    val sourceBackend: StorageBackendType,
    val sourceVolumeId: String
)

data class OperationResult<T>(
    val ok: Boolean,
    val data: T? = null,
    val errorCode: String = "",
    val message: String = ""
) {
    companion object {
        fun <T> success(data: T, message: String = ""): OperationResult<T> =
            OperationResult(ok = true, data = data, message = message)

        fun <T> failure(code: String, message: String): OperationResult<T> =
            OperationResult(ok = false, errorCode = code, message = message)
    }
}

data class HtmlAssetGraph(
    val entryPath: String,
    val rootDirectoryPath: String,
    val backend: StorageBackendType,
    val volumeId: String,
    val pages: List<String>,
    val scripts: List<String>,
    val modules: List<String>,
    val styles: List<String>,
    val media: List<String>,
    val wasmAndData: List<String>,
    val missingRefs: List<String>,
    val externalRefs: List<String>,
    val warnings: List<String>,
    val scannedAtMillis: Long = System.currentTimeMillis()
) {
    val totalLocalAssets: Int
        get() = pages.size + scripts.size + modules.size + styles.size + media.size + wasmAndData.size

    fun allResolvedPaths(): Set<String> = linkedSetOf<String>().apply {
        addAll(pages)
        addAll(scripts)
        addAll(modules)
        addAll(styles)
        addAll(media)
        addAll(wasmAndData)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("entryPath", entryPath)
        put("rootDirectoryPath", rootDirectoryPath)
        put("backend", backend.wireName)
        put("volumeId", volumeId)
        put("totalLocalAssets", totalLocalAssets)
        put("pages", JSONArray(pages))
        put("scripts", JSONArray(scripts))
        put("modules", JSONArray(modules))
        put("styles", JSONArray(styles))
        put("media", JSONArray(media))
        put("wasmAndData", JSONArray(wasmAndData))
        put("missingRefs", JSONArray(missingRefs))
        put("externalRefs", JSONArray(externalRefs))
        put("warnings", JSONArray(warnings))
        put("scannedAtMillis", scannedAtMillis)
    }
}
