package com.victoryukpong.universalmediaplayerpro

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.victoryukpong.universalmediaplayerpro.storage.DocumentTreeRepository
import com.victoryukpong.universalmediaplayerpro.graphics.Native3DPreview

private data class Destination(val title: String, val detail: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

class MainActivity : ComponentActivity() {
    private lateinit var documents: DocumentTreeRepository
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        documents = DocumentTreeRepository(this)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { UmpProHome() } }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun UmpProHome() {
        var selected by remember { mutableStateOf("Files") }
        var folderLabel by remember { mutableStateOf(documents.savedTreeLabel() ?: "No folder selected") }
        var status by remember { mutableStateOf("Native preview shell · media/3D features are being implemented") }
        val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
            if (uri != null) {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                try { contentResolver.takePersistableUriPermission(uri, flags) }
                catch (_: SecurityException) {
                    try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                    catch (_: SecurityException) { }
                }
                documents.saveTree(uri)
                folderLabel = documents.displayName(uri) ?: uri.lastPathSegment ?: "Selected folder"
                status = "Folder permission saved. Provider operations will be checked individually."
            }
        }
        val destinations = listOf(
            Destination("Files", "Browse SAF folders and shared media", Icons.Default.Folder),
            Destination("Images", "Still and animated image viewer", Icons.Default.Image),
            Destination("Video", "Native playback and animated previews", Icons.Default.PlayCircle),
            Destination("Audio", "Album art and waveform player", Icons.Default.MusicNote),
            Destination("3D", "Direct OpenGL ES model viewer", Icons.Default.ViewInAr),
            Destination("Tools", "Transcode jobs and local Apache server", Icons.Default.Build)
        )
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Column { Text("Universal Media Player Pro"); Text("Victory Ukpong", style = MaterialTheme.typography.labelSmall) } },
                    actions = { IconButton(onClick = { selected = "Settings" }) { Icon(Icons.Default.Settings, contentDescription = "Settings") } }
                )
            },
            bottomBar = {
                NavigationBar {
                    destinations.take(5).forEach { item ->
                        NavigationBarItem(selected = selected == item.title, onClick = { selected = item.title },
                            icon = { Icon(item.icon, contentDescription = item.title) }, label = { Text(item.title) })
                    }
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (selected == "3D") {
                    Text("Native OpenGL ES preview", style = MaterialTheme.typography.titleMedium)
                    Native3DPreview(Modifier.fillMaxWidth().weight(1f))
                } else {
                    Text(when(selected) {
                        "Files" -> "Your media library"
                        "Images" -> "Image viewer"
                        "Video" -> "Video library"
                        "Audio" -> "Audio library"
                        "Tools" -> "Utilities"
                        else -> selected
                    }, style = MaterialTheme.typography.headlineSmall)
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Folder access", style = MaterialTheme.typography.titleMedium)
                            Text(folderLabel, style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = { pickFolder.launch(null) }) {
                                Icon(Icons.Default.FolderOpen, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Choose a folder")
                            }
                        }
                    }
                    LazyVerticalGrid(columns = GridCells.Adaptive(150.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(destinations) { item ->
                            ElevatedCard(onClick = { selected = item.title }) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Icon(item.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(item.title, style = MaterialTheme.typography.titleMedium)
                                    Text(item.detail, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
                Text(status, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
