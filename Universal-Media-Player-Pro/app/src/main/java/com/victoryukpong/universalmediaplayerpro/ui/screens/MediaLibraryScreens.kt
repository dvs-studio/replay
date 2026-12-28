package com.victoryukpong.universalmediaplayerpro.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.victoryukpong.universalmediaplayerpro.media.ThumbnailScheduler
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.storage.MediaAccessLevel
import com.victoryukpong.universalmediaplayerpro.storage.MediaCollection
import com.victoryukpong.universalmediaplayerpro.storage.MediaStoreRepository
import com.victoryukpong.universalmediaplayerpro.ui.components.MediaGridTile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun MediaCollectionScreen(
    collection: MediaCollection,
    title: String,
    mediaStore: MediaStoreRepository,
    thumbnails: ThumbnailScheduler,
    animatedEnabled: Boolean,
    onOpenFile: (FileEntry) -> Unit,
    onOpenFilesTab: () -> Unit,
    tileSize: Int = 138
) {
    var accessLevel by remember(collection) { mutableStateOf(mediaStore.accessLevel(collection)) }
    var items by remember(collection) { mutableStateOf<List<FileEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableIntStateOf(0) }

    val requestPerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        accessLevel = mediaStore.accessLevel(collection)
        refreshKey++
    }

    LaunchedEffect(collection, accessLevel, refreshKey) {
        if (accessLevel == MediaAccessLevel.DENIED) {
            items = emptyList()
            return@LaunchedEffect
        }
        loading = true
        items = withContext(Dispatchers.IO) {
            runCatching { mediaStore.queryCollection(collection, offset = 0, limit = 250) }
                .getOrDefault(emptyList())
        }
        loading = false
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text(
                    when (accessLevel) {
                        MediaAccessLevel.FULL -> "${items.size} indexed item(s)"
                        MediaAccessLevel.PARTIAL_USER_SELECTED -> "Partial access (${items.size} user-selected item(s))"
                        MediaAccessLevel.DENIED -> "Permission not granted — SAF stays available"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (accessLevel != MediaAccessLevel.DENIED) {
                IconButton(onClick = { refreshKey++ }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                }
            }
        }

        if (accessLevel == MediaAccessLevel.PARTIAL_USER_SELECTED) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Android 14+ partial media access is active.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = { requestPerm.launch(mediaStore.requiredPermissions(collection)) }) {
                        Text("Manage")
                    }
                }
            }
        }

        if (accessLevel == MediaAccessLevel.DENIED) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ElevatedCard(Modifier.padding(20.dp)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Optional $title access", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Grant contextual MediaStore permission only if you want indexed $title browsing here. You can also browse any folder directly using SAF in the Files tab.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { requestPerm.launch(mediaStore.requiredPermissions(collection)) }) {
                                Text("Grant access")
                            }
                            OutlinedButton(onClick = onOpenFilesTab) {
                                Icon(Icons.Default.FolderOpen, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Use SAF")
                            }
                        }
                    }
                }
            }
            return@Column
        }

        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())

        if (items.isEmpty() && !loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No $title found in MediaStore.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(tileSize.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(items, key = { it.uri.toString() }) { entry ->
                    MediaGridTile(
                        entry = entry,
                        selected = false,
                        animatedEnabled = animatedEnabled,
                        thumbnails = thumbnails,
                        onClick = { onOpenFile(entry) },
                        onLongClick = {}
                    )
                }
            }
        }
    }
}
