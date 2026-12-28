package com.victoryukpong.universalmediaplayerpro

import android.content.ComponentCallbacks2
import android.os.Bundle
import com.victoryukpong.universalmediaplayerpro.ui.screens.ArchiveScreen
import com.victoryukpong.universalmediaplayerpro.ui.components.LocalClipSettings
import com.victoryukpong.universalmediaplayerpro.ui.components.ClipSettings
import com.victoryukpong.universalmediaplayerpro.external.IncomingFile
import com.victoryukpong.universalmediaplayerpro.external.Incoming
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.victoryukpong.universalmediaplayerpro.app.UmpPreferences
import com.victoryukpong.universalmediaplayerpro.external.ExternalOpenRouter
import com.victoryukpong.universalmediaplayerpro.graphics.Native3DViewerScreen
import com.victoryukpong.universalmediaplayerpro.media.DecoderRegistry
import com.victoryukpong.universalmediaplayerpro.media.NativeAudioPlayerScreen
import com.victoryukpong.universalmediaplayerpro.media.NativeImageViewerScreen
import com.victoryukpong.universalmediaplayerpro.media.NativeTextViewerScreen
import com.victoryukpong.universalmediaplayerpro.media.NativeVideoPlayerScreen
import com.victoryukpong.universalmediaplayerpro.media.ThumbnailScheduler
import com.victoryukpong.universalmediaplayerpro.model.DecoderRoute
import com.victoryukpong.universalmediaplayerpro.model.Destination
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.storage.DocumentTreeRepository
import com.victoryukpong.universalmediaplayerpro.storage.MediaCollection
import com.victoryukpong.universalmediaplayerpro.storage.MediaStoreRepository
import com.victoryukpong.universalmediaplayerpro.ui.screens.FilesHubScreen
import com.victoryukpong.universalmediaplayerpro.ui.screens.MediaCollectionScreen
import com.victoryukpong.universalmediaplayerpro.ui.screens.SettingsScreen
import com.victoryukpong.universalmediaplayerpro.ui.screens.ToolsScreen
import com.victoryukpong.universalmediaplayerpro.ui.theme.UmpProTheme
import com.victoryukpong.universalmediaplayerpro.ui.theme.rememberIsExpandedWidth

class MainActivity : ComponentActivity(), ComponentCallbacks2 {
    private lateinit var documents: DocumentTreeRepository
    private lateinit var mediaStore: MediaStoreRepository
    private lateinit var prefs: UmpPreferences
    private lateinit var thumbnails: ThumbnailScheduler

    private var incoming by mutableStateOf<Incoming?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        IncomingFile.from(this, intent)?.let { incoming = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        documents = DocumentTreeRepository(this)
        mediaStore = MediaStoreRepository(this)
        prefs = UmpPreferences(this)
        thumbnails = ThumbnailScheduler(this)
        // A recreated activity has already handled its launch intent.
        if (savedInstanceState == null) incoming = IncomingFile.from(this, intent)

        setContent {
            var themeMode by remember { mutableStateOf(prefs.themeMode) }
            var dynamicColor by remember { mutableStateOf(prefs.dynamicColor) }
            var animatedThumbnails by remember { mutableStateOf(prefs.animatedThumbnails) }

            var clip by remember { mutableStateOf(ClipSettings(prefs.previewSeconds, prefs.previewFps)) }

            UmpProTheme(themeMode = themeMode, dynamicColor = dynamicColor) {
              CompositionLocalProvider(LocalClipSettings provides clip) {
                UmpProApp(
                    incoming = incoming,
                    clip = clip,
                    onClipChange = { clip = it; prefs.previewSeconds = it.seconds; prefs.previewFps = it.fps },
                    documents = documents,
                    mediaStore = mediaStore,
                    prefs = prefs,
                    thumbnails = thumbnails,
                    themeMode = themeMode,
                    dynamicColor = dynamicColor,
                    animatedThumbnails = animatedThumbnails,
                    onThemeModeChange = { themeMode = it; prefs.themeMode = it },
                    onDynamicColorChange = { dynamicColor = it; prefs.dynamicColor = it },
                    onAnimatedThumbnailsChange = { animatedThumbnails = it; prefs.animatedThumbnails = it }
                )
              }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::thumbnails.isInitialized) thumbnails.onTrimMemory(level)
    }

    override fun onDestroy() {
        if (::thumbnails.isInitialized) thumbnails.shutdown()
        super.onDestroy()
    }
}

private fun iconFor(dest: Destination) = when (dest) {
    Destination.FILES -> Icons.Default.Folder
    Destination.IMAGES -> Icons.Default.Image
    Destination.VIDEO -> Icons.Default.PlayCircle
    Destination.AUDIO -> Icons.Default.MusicNote
    Destination.THREE_D -> Icons.Default.ViewInAr
    Destination.TOOLS -> Icons.Default.Build
    Destination.SETTINGS -> Icons.Default.Settings
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UmpProApp(
    incoming: Incoming?,
    clip: ClipSettings,
    onClipChange: (ClipSettings) -> Unit,
    documents: DocumentTreeRepository,
    mediaStore: MediaStoreRepository,
    prefs: UmpPreferences,
    thumbnails: ThumbnailScheduler,
    themeMode: com.victoryukpong.universalmediaplayerpro.ui.theme.ThemeMode,
    dynamicColor: Boolean,
    animatedThumbnails: Boolean,
    onThemeModeChange: (com.victoryukpong.universalmediaplayerpro.ui.theme.ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onAnimatedThumbnailsChange: (Boolean) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val isExpanded = rememberIsExpandedWidth()

    var destination by remember { mutableStateOf(Destination.FILES) }
    var activeEntry by remember { mutableStateOf<FileEntry?>(null) }
    var panoramaEntry by remember { mutableStateOf<FileEntry?>(null) }
    var fallbackMessage by remember { mutableStateOf<String?>(null) }
    var browsing by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }

    val openEntry: (FileEntry) -> Unit = { entry ->
        val route = DecoderRegistry.routeFor(entry.displayName, entry.mimeType, entry.kind)
        when (route) {
            DecoderRoute.NATIVE_IMAGE,
            DecoderRoute.NATIVE_ANIMATED_IMAGE,
            DecoderRoute.MEDIA3_VIDEO,
            DecoderRoute.MEDIA3_AUDIO,
            DecoderRoute.NATIVE_3D_GLES,
            DecoderRoute.NATIVE_TEXT,
            DecoderRoute.NATIVE_WEB,
            DecoderRoute.ARCHIVE -> activeEntry = entry
            DecoderRoute.EXTERNAL_FALLBACK -> {
                ExternalOpenRouter.open(context, entry.uri, entry.mimeType)
                    .onFailure { fallbackMessage = it.message }
            }
        }
    }

    // A file from "Open with" or Share replaces whatever is on screen.
    LaunchedEffect(incoming) {
        incoming?.let {
            browsing = false
            panoramaEntry = null
            activeEntry = null
            hint = it.hint
            openEntry(it.entry)
        }
    }

    if (browsing) {
        com.victoryukpong.universalmediaplayerpro.media.WebViewerScreen(entry = null, documents = documents, onBack = { browsing = false })
        return
    }

    // Dedicated spherical panorama viewer; independent of the model/HDRI pipeline.
    panoramaEntry?.let { entry ->
        // Return to the normal viewer this was opened from, or to the browser.
        BackHandler { panoramaEntry = null }
        com.victoryukpong.universalmediaplayerpro.media.NativePanoramaViewerScreen(
            entry = entry,
            onBack = { panoramaEntry = null }
        )
        return
    }

    // Active full-screen native viewer overlay
    activeEntry?.let { entry ->
        BackHandler { activeEntry = null }
        val route = DecoderRegistry.routeFor(entry.displayName, entry.mimeType, entry.kind)
        val openExt = {
            ExternalOpenRouter.open(context, entry.uri, entry.mimeType)
                .onFailure { fallbackMessage = it.message }
            Unit
        }
        key(entry.uri) { when (route) {
            DecoderRoute.NATIVE_IMAGE, DecoderRoute.NATIVE_ANIMATED_IMAGE -> {
                NativeImageViewerScreen(entry = entry, onBack = { activeEntry = null }, onOpenExternal = openExt, onOpenPanorama = { panoramaEntry = entry })
            }
            DecoderRoute.MEDIA3_VIDEO -> {
                NativeVideoPlayerScreen(entry = entry, onBack = { activeEntry = null }, onOpenExternal = openExt, onOpenPanorama = { panoramaEntry = entry })
            }
            DecoderRoute.MEDIA3_AUDIO -> {
                NativeAudioPlayerScreen(entry = entry, thumbnails = thumbnails, onBack = { activeEntry = null }, onOpenExternal = openExt)
            }
            DecoderRoute.NATIVE_3D_GLES -> {
                Native3DViewerScreen(entry = entry, documents = documents, onBack = { activeEntry = null }, onOpenExternal = openExt)
            }
            DecoderRoute.NATIVE_TEXT -> {
                NativeTextViewerScreen(entry = entry, documents = documents, onBack = { activeEntry = null }, onOpenExternal = openExt)
            }
            DecoderRoute.NATIVE_WEB -> {
                com.victoryukpong.universalmediaplayerpro.media.WebViewerScreen(entry = entry, documents = documents, onBack = { activeEntry = null }, hint = hint.takeIf { incoming?.entry?.uri == entry.uri })
            }
            DecoderRoute.ARCHIVE -> {
                ArchiveScreen(entry = entry, onBack = { activeEntry = null }, onOpenExternal = openExt)
            }
            else -> activeEntry = null
        } }
        if (route != DecoderRoute.EXTERNAL_FALLBACK) return
    }

    val primaryTabs = listOf(
        Destination.FILES,
        Destination.IMAGES,
        Destination.VIDEO,
        Destination.AUDIO,
        Destination.THREE_D
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    androidx.compose.foundation.layout.Column {
                        Text("Universal Media Player Pro", style = MaterialTheme.typography.titleMedium)
                        Text(
                            fallbackMessage ?: "Victory Ukpong · Native Android",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    androidx.compose.material3.TextButton(onClick = { browsing = true }) { Text("Web") }
                    IconButton(onClick = { destination = Destination.TOOLS }) {
                        Icon(Icons.Default.Build, contentDescription = "Tools")
                    }
                    IconButton(onClick = { destination = Destination.SETTINGS }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        },
        bottomBar = {
            if (!isExpanded) {
                NavigationBar {
                    primaryTabs.forEach { dest ->
                        NavigationBarItem(
                            selected = destination == dest,
                            onClick = { destination = dest; fallbackMessage = null },
                            icon = { Icon(iconFor(dest), contentDescription = dest.label) },
                            label = { Text(dest.label) }
                        )
                    }
                }
            }
        }
    ) { padding ->
        Row(Modifier.fillMaxSize().padding(padding)) {
            if (isExpanded) {
                NavigationRail {
                    Destination.entries.forEach { dest ->
                        NavigationRailItem(
                            selected = destination == dest,
                            onClick = { destination = dest; fallbackMessage = null },
                            icon = { Icon(iconFor(dest), contentDescription = dest.label) },
                            label = { Text(dest.label) }
                        )
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxSize()) {
                when (destination) {
                    Destination.FILES -> FilesHubScreen(
                        documents = documents,
                        prefs = prefs,
                        thumbnails = thumbnails,
                        animatedEnabled = animatedThumbnails,
                        onOpenFile = openEntry,
                        onOpenPanorama = { panoramaEntry = it }
                    )
                    Destination.IMAGES -> MediaCollectionScreen(
                        collection = MediaCollection.IMAGES,
                        title = "Images",
                        mediaStore = mediaStore,
                        thumbnails = thumbnails,
                        animatedEnabled = animatedThumbnails,
                        onOpenFile = openEntry,
                        onOpenFilesTab = { destination = Destination.FILES },
                        tileSize = prefs.tileSize
                    )
                    Destination.VIDEO -> MediaCollectionScreen(
                        collection = MediaCollection.VIDEO,
                        title = "Video",
                        mediaStore = mediaStore,
                        thumbnails = thumbnails,
                        animatedEnabled = animatedThumbnails,
                        onOpenFile = openEntry,
                        onOpenFilesTab = { destination = Destination.FILES },
                        tileSize = prefs.tileSize
                    )
                    Destination.AUDIO -> MediaCollectionScreen(
                        collection = MediaCollection.AUDIO,
                        title = "Audio",
                        mediaStore = mediaStore,
                        thumbnails = thumbnails,
                        animatedEnabled = animatedThumbnails,
                        onOpenFile = openEntry,
                        onOpenFilesTab = { destination = Destination.FILES },
                        tileSize = prefs.tileSize
                    )
                    Destination.THREE_D -> Native3DViewerScreen(documents = documents)
                    Destination.TOOLS -> ToolsScreen(documents = documents)
                    Destination.SETTINGS -> SettingsScreen(
                        prefs = prefs,
                        documents = documents,
                        thumbnails = thumbnails,
                        themeMode = themeMode,
                        dynamicColor = dynamicColor,
                        animatedThumbnails = animatedThumbnails,
                        onThemeModeChange = onThemeModeChange,
                        onDynamicColorChange = onDynamicColorChange,
                        onAnimatedThumbnailsChange = onAnimatedThumbnailsChange,
                        clip = clip,
                        onClipChange = onClipChange
                    )
                }
            }
        }
    }
}
