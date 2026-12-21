package com.dvstudio.replay.storage

import com.dvstudio.replay.model.FileEntry
import com.dvstudio.replay.model.OperationResult
import com.dvstudio.replay.model.StorageBackendType
import java.io.InputStream

/**
 * Contract for Replay storage backends.
 *
 * Product policy: Standalone file/folder deletion is permanently disabled (`DELETE_UI_ENABLED = false`).
 * There is intentionally NO `delete(...)` operation exposed on this interface or to the UI/WebView bridge.
 * Only explicit `move(...)` may unlink a verified source copy when an atomic OS move cannot span volumes.
 */
interface StorageBackend {
    companion object {
        const val DELETE_UI_ENABLED: Boolean = false
    }

    val type: StorageBackendType

    suspend fun list(relativePath: String, volumeId: String = "primary"): OperationResult<List<FileEntry>>

    suspend fun resolve(relativePath: String, volumeId: String = "primary"): OperationResult<FileEntry>

    suspend fun openInputStream(entry: FileEntry): InputStream?

    suspend fun rename(entry: FileEntry, newName: String): OperationResult<FileEntry>

    suspend fun copy(
        entry: FileEntry,
        destinationRelativeDir: String,
        destinationVolumeId: String = entry.volumeId,
        newName: String? = null
    ): OperationResult<FileEntry>

    suspend fun move(
        entry: FileEntry,
        destinationRelativeDir: String,
        destinationVolumeId: String = entry.volumeId
    ): OperationResult<FileEntry>
}
