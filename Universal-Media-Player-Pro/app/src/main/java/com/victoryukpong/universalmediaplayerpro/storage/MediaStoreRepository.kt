package com.victoryukpong.universalmediaplayerpro.storage

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.victoryukpong.universalmediaplayerpro.media.DecoderRegistry
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.model.SourceType

enum class MediaCollection {
    IMAGES,
    VIDEO,
    AUDIO
}

enum class MediaAccessLevel {
    FULL,
    PARTIAL_USER_SELECTED,
    DENIED
}

/**
 * Contextual MediaStore repository obeying Android 13+/14+ granular permissions.
 * Never requests MANAGE_EXTERNAL_STORAGE.
 */
class MediaStoreRepository(private val context: Context) {

    fun requiredPermissions(collection: MediaCollection): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> when (collection) {
            MediaCollection.IMAGES -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )
            MediaCollection.VIDEO -> arrayOf(
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )
            MediaCollection.AUDIO -> arrayOf(Manifest.permission.READ_MEDIA_AUDIO)
        }
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> when (collection) {
            MediaCollection.IMAGES -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
            MediaCollection.VIDEO -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
            MediaCollection.AUDIO -> arrayOf(Manifest.permission.READ_MEDIA_AUDIO)
        }
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun accessLevel(collection: MediaCollection): MediaAccessLevel {
        val granted: (String) -> Boolean = { perm ->
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        }
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                val mainPerm = when (collection) {
                    MediaCollection.IMAGES -> Manifest.permission.READ_MEDIA_IMAGES
                    MediaCollection.VIDEO -> Manifest.permission.READ_MEDIA_VIDEO
                    MediaCollection.AUDIO -> Manifest.permission.READ_MEDIA_AUDIO
                }
                when {
                    granted(mainPerm) -> MediaAccessLevel.FULL
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                        collection != MediaCollection.AUDIO &&
                        granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) ->
                        MediaAccessLevel.PARTIAL_USER_SELECTED
                    else -> MediaAccessLevel.DENIED
                }
            }
            else -> if (granted(Manifest.permission.READ_EXTERNAL_STORAGE)) MediaAccessLevel.FULL else MediaAccessLevel.DENIED
        }
    }

    fun queryCollection(
        collection: MediaCollection,
        offset: Int = 0,
        limit: Int = 200
    ): List<FileEntry> {
        if (accessLevel(collection) == MediaAccessLevel.DENIED) return emptyList()
        val contentUri: Uri = when (collection) {
            MediaCollection.IMAGES -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            MediaCollection.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            MediaCollection.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED
        )
        val sortCol = MediaStore.MediaColumns.DATE_MODIFIED
        val results = ArrayList<FileEntry>()
        val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val args = Bundle().apply {
                putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(sortCol))
                putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
                putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
                putInt(ContentResolver.QUERY_ARG_OFFSET, offset)
            }
            context.contentResolver.query(contentUri, projection, args, null)
        } else {
            context.contentResolver.query(contentUri, projection, null, null, "$sortCol DESC")
        }
        cursor?.use { c ->
            val idIdx = c.getColumnIndex(MediaStore.MediaColumns._ID)
            val nameIdx = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
            val mimeIdx = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
            val sizeIdx = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
            val modIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)

            while (c.moveToNext() && results.size < limit) {
                val id = if (idIdx >= 0) c.getLong(idIdx) else continue
                val name = if (nameIdx >= 0) c.getString(nameIdx) ?: "media_$id" else "media_$id"
                val mime = if (mimeIdx >= 0) c.getString(mimeIdx) ?: "*/*" else "*/*"
                val size = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx) else -1L
                val modifiedMs = if (modIdx >= 0 && !c.isNull(modIdx)) c.getLong(modIdx) * 1000L else 0L
                val itemUri = ContentUris.withAppendedId(contentUri, id)
                val kind = DecoderRegistry.classify(name, mime, false)
                results.add(
                    FileEntry(
                        uri = itemUri,
                        displayName = name,
                        mimeType = mime,
                        sizeBytes = size,
                        lastModifiedMs = modifiedMs,
                        kind = kind,
                        isDirectory = false,
                        sourceType = SourceType.MEDIASTORE,
                        supportsRename = false,
                        supportsDelete = false,
                        supportsMove = false,
                        supportsCopy = false,
                        supportsWrite = false,
                        supportsThumbnail = true
                    )
                )
            }
        }
        return results
    }
}
