package com.victoryukpong.universalmediaplayerpro.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.victoryukpong.universalmediaplayerpro.media.AnimatedImagePreview
import com.victoryukpong.universalmediaplayerpro.media.AudioArtworkTile
import com.victoryukpong.universalmediaplayerpro.media.ThumbnailScheduler
import com.victoryukpong.universalmediaplayerpro.media.WaveformExtractor
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.model.MediaKind
import com.victoryukpong.universalmediaplayerpro.storage.FileManagerHelpers
import kotlinx.coroutines.delay

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaGridTile(
    entry: FileEntry,
    selected: Boolean,
    animatedEnabled: Boolean,
    thumbnails: ThumbnailScheduler,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMenuClick: (() -> Unit)? = null
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                MediaThumbnailContent(
                    entry = entry,
                    animatedEnabled = animatedEnabled,
                    thumbnails = thumbnails,
                    modifier = Modifier.fillMaxSize()
                )
                if (entry.kind != MediaKind.FOLDER) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.62f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                    ) {
                        Text(
                            text = entry.extension.uppercase().ifBlank { entry.kind.label },
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
                if (selected) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.30f))
                    )
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.displayName,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (entry.isDirectory) "Folder" else FileManagerHelpers.formatBytes(entry.sizeBytes),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                if (onMenuClick != null) {
                    IconButton(onClick = onMenuClick, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Options", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaListRow(
    entry: FileEntry,
    selected: Boolean,
    animatedEnabled: Boolean,
    thumbnails: ThumbnailScheduler,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMenuClick: (() -> Unit)? = null
) {
    Surface(
        tonalElevation = if (selected) 4.dp else 1.dp,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                MediaThumbnailContent(
                    entry = entry,
                    animatedEnabled = animatedEnabled && false,
                    thumbnails = thumbnails,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    entry.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (entry.isDirectory) "Folder"
                    else "${entry.extension.uppercase().ifBlank { entry.kind.label }} · ${FileManagerHelpers.formatBytes(entry.sizeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            if (selected) {
                Icon(Icons.Default.CheckCircle, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
            } else if (onMenuClick != null) {
                IconButton(onClick = onMenuClick) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Options")
                }
            }
        }
    }
}

@Composable
private fun MediaThumbnailContent(
    entry: FileEntry,
    animatedEnabled: Boolean,
    thumbnails: ThumbnailScheduler,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val ext = entry.extension

    when (entry.kind) {
        MediaKind.ANIMATED_IMAGE -> {
            if (animatedEnabled && (ext == "gif" || ext == "webp")) {
                AnimatedImagePreview(source = entry.uri, isActive = true, modifier = modifier)
            } else {
                StaticBitmapThumb(entry, thumbnails, Icons.Default.Image, modifier)
            }
        }
        MediaKind.IMAGE -> {
            if (animatedEnabled && ext == "webp") {
                AnimatedImagePreview(source = entry.uri, isActive = true, modifier = modifier)
            } else {
                StaticBitmapThumb(entry, thumbnails, Icons.Default.Image, modifier)
            }
        }
        MediaKind.VIDEO -> {
            if (animatedEnabled) {
                VideoAnimatedThumb(entry, thumbnails, modifier)
            } else {
                StaticBitmapThumb(entry, thumbnails, Icons.Default.PlayCircle, modifier)
            }
        }
        MediaKind.AUDIO -> {
            var art by remember(entry.uri) { mutableStateOf<Bitmap?>(null) }
            val cachedPeaks = remember(entry.uri) {
                WaveformExtractor(context).readCached(entry, bucketCount = 96)?.peaks.orEmpty()
            }
            DisposableEffect(entry.uri) {
                val cancel = thumbnails.loadAudioArt(entry, targetPx = 220) { art = it }
                onDispose { cancel() }
            }
            AudioArtworkTile(albumArtBitmap = art, peaks = cachedPeaks, modifier = modifier)
        }
        MediaKind.FOLDER -> Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
        MediaKind.MODEL_3D -> Icon(Icons.Default.ViewInAr, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(34.dp))
        MediaKind.HTML -> Icon(Icons.Default.Language, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(34.dp))
        MediaKind.TEXT, MediaKind.MATERIAL_SIDECAR -> Icon(Icons.Default.Description, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
        MediaKind.OTHER -> Icon(Icons.Default.InsertDriveFile, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
    }
}

@Composable
private fun StaticBitmapThumb(
    entry: FileEntry,
    thumbnails: ThumbnailScheduler,
    fallbackIcon: ImageVector,
    modifier: Modifier = Modifier
) {
    var bmp by remember(entry.uri) { mutableStateOf<Bitmap?>(null) }
    DisposableEffect(entry.uri) {
        val cancel = thumbnails.loadThumbnail(entry, targetPx = 220) { bmp = it }
        onDispose { cancel() }
    }
    if (bmp != null) {
        Image(
            bitmap = bmp!!.asImageBitmap(),
            contentDescription = entry.displayName,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Icon(fallbackIcon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(30.dp))
    }
}

@Composable
private fun VideoAnimatedThumb(
    entry: FileEntry,
    thumbnails: ThumbnailScheduler,
    modifier: Modifier = Modifier
) {
    var frames by remember(entry.uri) { mutableStateOf<List<Bitmap>>(emptyList()) }
    var frameIndex by remember(entry.uri) { mutableIntStateOf(0) }

    DisposableEffect(entry.uri) {
        val cancel = thumbnails.loadVideoPreviewFrames(entry, targetPx = 192, frameCount = 4) { frames = it }
        onDispose { cancel() }
    }

    LaunchedEffect(frames.size) {
        if (frames.size > 1) {
            while (true) {
                delay(700L)
                frameIndex = (frameIndex + 1) % frames.size
            }
        }
    }

    if (frames.isNotEmpty()) {
        val current = frames[frameIndex.coerceIn(0, frames.lastIndex)]
        Image(
            bitmap = current.asImageBitmap(),
            contentDescription = entry.displayName,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Icon(Icons.Default.PlayCircle, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
    }
}
