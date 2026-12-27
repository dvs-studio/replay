package com.victoryukpong.universalmediaplayerpro.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.victoryukpong.universalmediaplayerpro.app.UmpPreferences
import com.victoryukpong.universalmediaplayerpro.media.ThumbnailScheduler
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.storage.DocumentTreeRepository

/** The Files tab: the full device browser, plus the permission-free SAF folder browser. */
@Composable
fun FilesHubScreen(
    documents: DocumentTreeRepository,
    prefs: UmpPreferences,
    thumbnails: ThumbnailScheduler,
    animatedEnabled: Boolean,
    onOpenFile: (FileEntry) -> Unit,
    onOpenPanorama: (FileEntry) -> Unit
) {
    val device = BrowserMemory.deviceTab
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = device, onClick = { BrowserMemory.deviceTab = true }, label = { Text("This device") })
            FilterChip(selected = !device, onClick = { BrowserMemory.deviceTab = false }, label = { Text("Shared folders") })
        }
        if (device) {
            DeviceFilesScreen(prefs, thumbnails, animatedEnabled, onOpenFile, onOpenPanorama)
        } else {
            FilesScreen(documents, prefs, thumbnails, animatedEnabled, onOpenFile)
        }
    }
}
