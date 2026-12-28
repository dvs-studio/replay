package com.victoryukpong.universalmediaplayerpro.ui.screens

import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import com.victoryukpong.universalmediaplayerpro.ui.components.ClipSettings
import kotlin.math.roundToInt
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.victoryukpong.universalmediaplayerpro.BuildConfig
import com.victoryukpong.universalmediaplayerpro.app.UmpPreferences
import com.victoryukpong.universalmediaplayerpro.media.CodecCapability
import com.victoryukpong.universalmediaplayerpro.media.CodecCapabilityProbe
import com.victoryukpong.universalmediaplayerpro.media.ThumbnailScheduler
import com.victoryukpong.universalmediaplayerpro.media.TranscodeMode
import com.victoryukpong.universalmediaplayerpro.media.TranscodePipeline
import com.victoryukpong.universalmediaplayerpro.media.WaveformExtractor
import com.victoryukpong.universalmediaplayerpro.model.FeatureStatus
import com.victoryukpong.universalmediaplayerpro.server.ApacheHttpdController
import com.victoryukpong.universalmediaplayerpro.storage.DocumentTreeRepository
import com.victoryukpong.universalmediaplayerpro.storage.FileManagerHelpers
import com.victoryukpong.universalmediaplayerpro.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun ToolsScreen(documents: DocumentTreeRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pipeline = remember(context) { TranscodePipeline(context) }
    val apacheController = remember(context) { ApacheHttpdController(context) }

    var codecs by remember { mutableStateOf<List<CodecCapability>>(emptyList()) }
    var showEncodersOnly by remember { mutableStateOf(true) }
    var codecScanned by remember { mutableStateOf(false) }

    var txSourceUri by remember { mutableStateOf<Uri?>(null) }
    var txSourceLabel by remember { mutableStateOf("No source file selected") }
    var txMode by remember { mutableStateOf(TranscodeMode.EXTRACT_AUDIO_M4A) }
    var txRunning by remember { mutableStateOf(false) }
    var txProgress by remember { mutableFloatStateOf(0f) }
    var txStatus by remember { mutableStateOf("Idle — select a source video/audio file to start.") }
    val txCancel = remember { AtomicBoolean(false) }

    var apacheTreeUri by remember { mutableStateOf("") }
    var apacheHtmlEntry by remember { mutableStateOf("") }
    var apacheStatus by remember {
        mutableStateOf("Disabled (Apache httpd Android NDK binary is a gated M6 milestone; no substitute server is started).")
    }

    val pickTxSource = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            txSourceUri = uri
            txSourceLabel = documents.displayName(uri) ?: uri.lastPathSegment ?: "Selected media"
            txStatus = "Ready. Tap Choose output & Run."
        }
    }

    val createTxOutput = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(txMode.outputMime)
    ) { destUri ->
        val src = txSourceUri ?: return@rememberLauncherForActivityResult
        if (destUri == null) return@rememberLauncherForActivityResult
        txCancel.set(false)
        txRunning = true
        txProgress = 0f
        txStatus = "Starting ${txMode.label}…"
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        scope.launch {
            val report = withContext(Dispatchers.IO) {
                pipeline.execute(src, destUri, txMode, cancelled = txCancel) { p, msg ->
                    mainHandler.post {
                        txProgress = p
                        txStatus = msg
                    }
                }
            }
            txRunning = false
            txProgress = if (report.ok) 1f else 0f
            txStatus = report.message
        }
    }

    val pickApacheFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            apacheTreeUri = uri.toString()
            apacheStatus = apacheController.startSelectedProject(apacheTreeUri, apacheHtmlEntry).message
        }
    }

    val pickApacheHtml = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            apacheHtmlEntry = documents.displayName(uri) ?: "index.html"
            apacheStatus = apacheController.startSelectedProject(apacheTreeUri, apacheHtmlEntry).message
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Tools & Utilities", style = MaterialTheme.typography.headlineSmall)

        // Native Transcode Pipeline card (M5)
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Transform, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Native Transcoder & Remuxer", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    "Status: ${FeatureStatus.PARTIAL.label} · Uses Android MediaExtractor, MediaCodec and MediaMuxer with output verification.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("Source: $txSourceLabel", style = MaterialTheme.typography.bodySmall)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TranscodeMode.entries.forEach { m ->
                        FilterChip(selected = txMode == m, onClick = { txMode = m }, label = { Text(m.label) })
                    }
                }
                if (txRunning) {
                    LinearProgressIndicator(progress = { txProgress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                }
                Text(txStatus, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = !txRunning, onClick = { pickTxSource.launch(arrayOf("video/*", "audio/*")) }) {
                        Text("Pick source")
                    }
                    if (txRunning) {
                        Button(onClick = { txCancel.set(true) }) { Text("Cancel") }
                    } else {
                        Button(
                            enabled = txSourceUri != null,
                            onClick = {
                                val base = txSourceLabel.substringBeforeLast('.').ifBlank { "output" }
                                createTxOutput.launch("${base}_ump.${txMode.suggestedExt}")
                            }
                        ) { Text("Run & Save") }
                    }
                }
            }
        }

        // Codec Capability Probe card
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                    Text("Device MediaCodec Capabilities", style = MaterialTheme.typography.titleMedium)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = {
                        scope.launch {
                            codecs = withContext(Dispatchers.IO) { CodecCapabilityProbe.scan() }
                            codecScanned = true
                        }
                    }) { Text(if (codecScanned) "Rescan codecs" else "Scan device codecs") }
                    FilterChip(
                        selected = showEncodersOnly,
                        onClick = { showEncodersOnly = !showEncodersOnly },
                        label = { Text(if (showEncodersOnly) "Encoders" else "All codecs") }
                    )
                }
                if (codecScanned) {
                    val shown = codecs.filter { !showEncodersOnly || it.encoder }.take(30)
                    Text(
                        "Showing ${shown.size} of ${codecs.count { !showEncodersOnly || it.encoder }} codec entries:",
                        style = MaterialTheme.typography.labelSmall
                    )
                    shown.forEach { c ->
                        Text(
                            "${if (c.encoder) "ENC" else "DEC"} · ${c.mime} · ${c.name}${if (c.hardwareAccelerated) " [HW]" else ""}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Local Apache HTTP Server card (M6 fail-closed)
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Public, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                    Text("Local Apache HTTP Server (HTML Handoff)", style = MaterialTheme.typography.titleMedium)
                }
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small) {
                    Text(
                        "Status: ${FeatureStatus.PLANNED.label}. Fails closed until real Apache httpd + APR + APR-util are compiled for Android NDK. No substitute server is masqueraded as Apache.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickApacheFolder.launch(null) }) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Site folder")
                    }
                    OutlinedButton(onClick = { pickApacheHtml.launch(arrayOf("text/html")) }) {
                        Text("Entry HTML")
                    }
                }
                Text(apacheStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun SettingsScreen(
    prefs: UmpPreferences,
    documents: DocumentTreeRepository,
    thumbnails: ThumbnailScheduler,
    themeMode: ThemeMode,
    dynamicColor: Boolean,
    animatedThumbnails: Boolean,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onAnimatedThumbnailsChange: (Boolean) -> Unit,
    clip: ClipSettings,
    onClipChange: (ClipSettings) -> Unit
) {
    val context = LocalContext.current
    var cacheBytes by remember { mutableStateOf(thumbnails.diskCacheSizeBytes()) }
    var grants by remember { mutableStateOf(documents.savedTreeGrants()) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Settings & About", style = MaterialTheme.typography.headlineSmall)

        // Appearance
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Appearance", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            label = { Text(mode.label) }
                        )
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Dynamic Material You colors", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = dynamicColor, onCheckedChange = onDynamicColorChange)
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text("Animated thumbnails", style = MaterialTheme.typography.bodyMedium)
                        Text("GIF, animated WebP & short video previews (pauses off-screen / thermal pressure)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = animatedThumbnails, onCheckedChange = onAnimatedThumbnailsChange)
                }
                if (animatedThumbnails) {
                    Text("Video preview length: ${clip.seconds} s", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = clip.seconds.toFloat(), valueRange = 1f..6f, steps = 4,
                        onValueChange = { onClipChange(clip.copy(seconds = it.roundToInt())) }
                    )
                    Text("Smoothness: ${clip.fps} frames a second", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = clip.fps.toFloat(), valueRange = 4f..12f, steps = 7,
                        onValueChange = { onClipChange(clip.copy(fps = it.roundToInt())) }
                    )
                    Text(
                        "Longer and smoother previews take more time to prepare the first time.",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Cache management
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Cache", style = MaterialTheme.typography.titleMedium)
                Text("Thumbnail disk cache: ${FileManagerHelpers.formatBytes(cacheBytes)}", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = {
                    thumbnails.clearCache()
                    WaveformExtractor(context).clearCache()
                    cacheBytes = thumbnails.diskCacheSizeBytes()
                }) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Clear thumbnail & waveform cache")
                }
            }
        }

        // Saved SAF grants
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Saved SAF folder grants", style = MaterialTheme.typography.titleMedium)
                if (grants.isEmpty()) {
                    Text("No SAF folders granted yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    grants.forEach { grant ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(grant.label, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    if (grant.isRevoked) "Revoked — re-select in Files" else "Read=${grant.canRead} · Write=${grant.canWrite}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (grant.isRevoked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = {
                                documents.removeTree(grant.uri)
                                grants = documents.savedTreeGrants()
                            }) { Text("Remove") }
                        }
                    }
                }
            }
        }

        // Honest development status & About
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Universal Media Player Pro", style = MaterialTheme.typography.titleMedium)
                }
                Text("Developer: Victory Ukpong", style = MaterialTheme.typography.bodyMedium)
                Text("Version: ${BuildConfig.VERSION_NAME} · Native Kotlin/Compose + C++20/NDK GLES", style = MaterialTheme.typography.bodySmall)
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text("Honest Milestone Status", style = MaterialTheme.typography.titleSmall)
                Text("• M0 Native Compose Shell & Preview: Partial / experimental (awaiting emulator/device test)", style = MaterialTheme.typography.bodySmall)
                Text("• M1 SAF + MediaStore Browser: Partial / experimental", style = MaterialTheme.typography.bodySmall)
                Text("• M2 Images, GIF/WebP & APNG sniff: Partial (APNG multi-frame, SVG, ICO, TIFF pending)", style = MaterialTheme.typography.bodySmall)
                Text("• M3 Media3 Playback & Streaming Waveform: Partial / experimental", style = MaterialTheme.typography.bodySmall)
                Text("• M4 C++20 OpenGL ES 3D Engine (STL/OBJ/PLY/GLB/BVH): Host-tested parsers; GLES awaiting device test (Assimp/FBX/USD/3DM pending)", style = MaterialTheme.typography.bodySmall)
                Text("• M5 MediaCodec Remux/Audio Transcoder: Partial / experimental", style = MaterialTheme.typography.bodySmall)
                Text("• M6 Local Apache httpd Android Port: Planned / not implemented (fails closed)", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
