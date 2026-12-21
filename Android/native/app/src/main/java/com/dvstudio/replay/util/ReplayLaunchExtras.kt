package com.dvstudio.replay.util

import android.content.Intent
import com.dvstudio.replay.model.FileEntry
import com.dvstudio.replay.model.StorageBackendType

object ReplayLaunchExtras {
    const val EXTRA_BACKEND = "replay_backend"
    const val EXTRA_RELATIVE_PATH = "replay_relative_path"
    const val EXTRA_VOLUME_ID = "replay_volume_id"
    const val EXTRA_ABS_OR_URI = "replay_abs_or_uri"
    const val EXTRA_NAME = "replay_name"
    const val EXTRA_MIME = "replay_mime"
    const val EXTRA_SIZE = "replay_size"
    const val EXTRA_MODIFIED = "replay_modified"
    const val EXTRA_MODE = "replay_web_mode"
    const val EXTRA_PANO_DEFAULT = "replay_pano_default"

    const val WEB_MODE_MODEL = "model"
    const val WEB_MODE_PANO_IMAGE = "pano_image"
    const val WEB_MODE_PANO_VIDEO = "pano_video"
    const val WEB_MODE_HTML = "html"
    const val WEB_MODE_WORKSPACE = "workspace"

    fun putEntry(intent: Intent, entry: FileEntry): Intent = intent.apply {
        putExtra(EXTRA_BACKEND, entry.backend.wireName)
        putExtra(EXTRA_RELATIVE_PATH, entry.relativePath)
        putExtra(EXTRA_VOLUME_ID, entry.volumeId)
        putExtra(EXTRA_ABS_OR_URI, entry.absolutePathOrUri)
        putExtra(EXTRA_NAME, entry.name)
        putExtra(EXTRA_MIME, entry.mimeType)
        putExtra(EXTRA_SIZE, entry.sizeBytes)
        putExtra(EXTRA_MODIFIED, entry.lastModifiedMillis)
    }

    fun backendFromIntent(intent: Intent): StorageBackendType {
        val wire = intent.getStringExtra(EXTRA_BACKEND)
        return StorageBackendType.entries.firstOrNull { it.wireName == wire } ?: StorageBackendType.ALL_FILES
    }
}
