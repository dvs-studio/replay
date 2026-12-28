package com.victoryukpong.universalmediaplayerpro.graphics

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Texture
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.storage.DocumentTreeRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import kotlin.math.max

@Composable
fun Native3DPreview(
    modifier: Modifier = Modifier,
    onGpuStatus: (String) -> Unit = {},
    onViewReady: (ReplayGlSurfaceView) -> Unit = {}
) {
    var view by remember { mutableStateOf<ReplayGlSurfaceView?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, view) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> view?.onResume()
                Lifecycle.Event.ON_PAUSE -> view?.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            ReplayGlSurfaceView(context).apply {
                onStatusChanged = onGpuStatus
                view = this
                onViewReady(this)
            }
        }
    )
}

/**
 * Full native OpenGL ES 3.0 3D model viewer screen.
 * - Pure opaque black (#000000) backdrop with zero transparency.
 * - Direct C++20 / NDK EGL/GLES rendering (zero WebView / zero Three.js).
 * - Two-stage loading: opens Fast Geometry first for instant inspection,
 *   then dedicated Full Load / Reload hydrates materials, normals, UVs, skeleton & animations.
 * - Supports STL, OBJ+MTL, PLY, GLB/glTF 2.0, BVH, DAE, FBX (bin/ASCII), X (txt/bin), 3DS, LWO (LWO2/LWOB).
 * - Independent Texture picker and optional Studio HDRI / custom .hdr environment loader.
 * - Toggleable depth-aware DOF post-process pass for all 3D models.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Native3DViewerScreen(
    entry: FileEntry? = null,
    documents: DocumentTreeRepository,
    onBack: (() -> Unit)? = null,
    onOpenExternal: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var gpuStatus by remember { mutableStateOf(NativeRenderer.loadError ?: "Initializing OpenGL ES 3.0…") }
    var activeUri by remember(entry?.uri) { mutableStateOf(entry?.uri) }
    var activeName by remember(entry?.uri) { mutableStateOf(entry?.displayName) }
    var activeExt by remember(entry?.uri) { mutableStateOf(entry?.extension.orEmpty()) }
    var currentLoadMode by remember(entry?.uri) { mutableIntStateOf(NativeRenderer.LOAD_MODE_FAST_GEOMETRY) }

    var modelSummary by remember(entry?.uri) {
        mutableStateOf(
            if (entry != null) "Fast-loading ${entry.displayName}…"
            else "Studio octahedron · open GLB/OBJ/STL/PLY/BVH/DAE/FBX/X/3DS/LWO"
        )
    }
    var missingTexturesCsv by remember(entry?.uri) { mutableStateOf("") }
    var animCount by remember(entry?.uri) { mutableIntStateOf(0) }
    var animPlaying by remember(entry?.uri) { mutableStateOf(false) }

    var shadingMode by remember { mutableIntStateOf(0) } // 0=PBR, 1=Clay, 2=Normals, 3=Wireframe
    var gridVisible by remember { mutableStateOf(true) }
    var turntable by remember { mutableStateOf(entry == null) }
    var dofEnabled by remember { mutableStateOf(false) }
    var hdriPresetIdx by remember { mutableIntStateOf(0) }
    var customHdriLabel by remember { mutableStateOf<String?>(null) }

    var showInfo by remember { mutableStateOf(false) }
    var fullPreview by remember(entry?.uri) { mutableStateOf(false) }
    var glView by remember { mutableStateOf<ReplayGlSurfaceView?>(null) }
    var contextGeneration by remember { mutableIntStateOf(0) }
    var loadSerial by remember(entry?.uri) { mutableIntStateOf(0) }
    // Every GL call and camera change must run on the render thread.
    val gl: (() -> Unit) -> Unit = { block ->
        if (NativeRenderer.loadError == null) glView?.queueEvent { block() }
    }
    var activeMtlText by remember(entry?.uri) { mutableStateOf<String?>(null) }
    var activeMtlLabel by remember(entry?.uri) { mutableStateOf<String?>(null) }
    var activeTextureLabel by remember(entry?.uri) { mutableStateOf<String?>(null) }

    val loadModelUri: (Uri, String, String, String?, Int) -> Unit = { targetUri, name, ext, mtl, mode ->
        scope.launch {
            val modeLabel = if (mode == NativeRenderer.LOAD_MODE_FAST_GEOMETRY) "Fast-loading" else "Full reloading"
            modelSummary = "$modeLabel $name off GL thread…"
            val result = withContext(Dispatchers.IO) {
                if (NativeRenderer.loadError != null) {
                    return@withContext Triple("ERR: ${NativeRenderer.loadError}", "", 0)
                }
                runCatching {
                    var bytes = documents.readBytesBounded(targetUri)
                    var material = mtl
                    val sidecars = entry?.takeIf { it.uri == targetUri }?.let { ModelSidecars(documents, it) }
                    if (sidecars != null) {
                        if (ext == "gltf") bytes = sidecars.inlineGltfBuffers(bytes)
                        if (ext == "obj" && material == null && mode == NativeRenderer.LOAD_MODE_FULL) {
                            material = sidecars.findMtlText(name, bytes)
                        }
                    }
                    val summary = NativeRenderer.nativeLoadModel(ext, bytes, material, mode)
                    val missing = if (!summary.startsWith("ERR:")) NativeRenderer.nativeGetMissingTextures() else ""
                    val anims = if (!summary.startsWith("ERR:")) NativeRenderer.nativeGetAnimationCount() else 0
                    Triple(summary, missing, anims)
                }.getOrElse { Triple("ERR: ${it.message ?: "Failed to read 3D file."}", "", 0) }
            }
            modelSummary = result.first.removePrefix("ERR: ")
            if (!result.first.startsWith("ERR:")) {
                currentLoadMode = mode
                missingTexturesCsv = result.second
                animCount = result.third
                if (animCount == 0) animPlaying = false
                // A newly opened model is re-framed; a Full reload keeps the current view.
                if (mode == NativeRenderer.LOAD_MODE_FAST_GEOMETRY) {
                    activeTextureLabel = null
                    gl {
                        NativeRenderer.nativeClearTexture()
                        NativeRenderer.nativeResetCamera()
                    }
                }
                loadSerial++
            }
        }
    }

    // Restore view settings and material textures after each load and each new GL context.
    LaunchedEffect(loadSerial, contextGeneration) {
        val view = glView ?: return@LaunchedEffect
        if (NativeRenderer.loadError != null) return@LaunchedEffect
        view.queueEvent {
            NativeRenderer.nativeSetShadingMode(shadingMode)
            NativeRenderer.nativeSetGridVisible(gridVisible)
            NativeRenderer.nativeSetTurntable(turntable, 0.35f)
            NativeRenderer.nativeSetDofEnabled(dofEnabled)
        }
        val source = entry?.takeIf { it.uri == activeUri }
        if (loadSerial == 0 || currentLoadMode != NativeRenderer.LOAD_MODE_FULL) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val sidecars = source?.let { ModelSidecars(documents, it) }
            for (index in 0 until NativeRenderer.nativeGetMaterialCount()) {
                ensureActive()
                runCatching {
                    val encoded = NativeRenderer.nativeGetEmbeddedImage(index)
                        ?: NativeRenderer.nativeGetMaterialTextureRef(index)
                            .takeIf { it.isNotEmpty() }
                            ?.let { sidecars?.find(it) }
                            ?.let { documents.readBytesBounded(it, 64 * 1024 * 1024) }
                        ?: return@runCatching
                    val bmp = decodeTextureBytes(encoded, 2048) ?: return@runCatching
                    val rgba = bitmapToRgbaBytes(bmp)
                    val width = bmp.width
                    val height = bmp.height
                    bmp.recycle()
                    view.queueEvent { NativeRenderer.nativeSetMaterialTexture(index, rgba, width, height) }
                }
            }
        }
    }

    DisposableEffect(entry?.uri) {
        onDispose { if (NativeRenderer.loadError == null) NativeRenderer.nativeUnloadScene() }
    }

    // Mesh-first default: always open in Fast Geometry mode before requesting textures/reloads.
    LaunchedEffect(entry?.uri) {
        if (entry != null) {
            turntable = false
            activeUri = entry.uri
            activeName = entry.displayName
            activeExt = entry.extension
            loadModelUri(entry.uri, entry.displayName, entry.extension, null, NativeRenderer.LOAD_MODE_FAST_GEOMETRY)
        }
    }

    // Independent MTL file picker (never forces a texture picker).
    val pickMtl = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val modelUri = activeUri
        if (uri != null && modelUri != null) {
            scope.launch {
                val mtl = withContext(Dispatchers.IO) {
                    runCatching { documents.readTextPreview(uri, maxChars = 1024 * 1024).first }.getOrNull()
                }
                if (mtl != null) {
                    activeMtlText = mtl
                    activeMtlLabel = documents.displayName(uri) ?: "material.mtl"
                    loadModelUri(modelUri, activeName ?: "model", activeExt, mtl, NativeRenderer.LOAD_MODE_FULL)
                }
            }
        }
    }

    // Independent texture image picker.
    val pickTexture = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val uploaded = withContext(Dispatchers.IO) {
                    runCatching {
                        val bmp = decodeBitmapRgba(context, uri, 2048) ?: return@runCatching false
                        val arr = bitmapToRgbaBytes(bmp)
                        NativeRenderer.nativeUploadTexture(arr, bmp.width, bmp.height)
                        bmp.recycle()
                        true
                    }.getOrDefault(false)
                }
                if (uploaded) {
                    activeTextureLabel = documents.displayName(uri) ?: "texture"
                }
            }
        }
    }

    // Optional custom HDRI environment loader (.hdr Radiance OR panoramic image).
    val pickHdri = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val name = documents.displayName(uri) ?: "environment.hdr"
            val ext = name.substringAfterLast('.', "").lowercase()
            scope.launch {
                val statusMsg = withContext(Dispatchers.IO) {
                    runCatching {
                        if (ext == "hdr" || ext == "rgbe") {
                            val bytes = documents.readBytesBounded(uri)
                            NativeRenderer.nativeUploadHdriBytes(bytes)
                        } else {
                            val bmp = decodeBitmapRgba(context, uri, 1024) ?: return@runCatching "ERR: Could not decode image HDRI."
                            val arr = bitmapToRgbaBytes(bmp)
                            NativeRenderer.nativeUploadHdriRgba(arr, bmp.width, bmp.height)
                            bmp.recycle()
                            "Custom Env loaded: $name"
                        }
                    }.getOrElse { "ERR: ${it.message ?: "Failed to load HDRI."}" }
                }
                if (statusMsg.startsWith("ERR:")) {
                    modelSummary = statusMsg.removePrefix("ERR: ")
                } else {
                    customHdriLabel = name
                }
            }
        }
    }

    // Quick standalone model picker when opening the 3D tab directly.
    val pickModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val name = documents.displayName(uri) ?: uri.lastPathSegment ?: "model"
            val ext = name.substringAfterLast('.', "").lowercase()
            activeUri = uri
            activeName = name
            activeExt = ext
            turntable = false
            activeMtlText = null
            activeMtlLabel = null
            loadModelUri(uri, name, ext, null, NativeRenderer.LOAD_MODE_FAST_GEOMETRY)
        }
    }

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            if (onBack != null) {
                TopAppBar(
                    title = {
                        Column {
                            Text(activeName ?: "Native 3D Viewer", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "OpenGL ES 3.0 · " + (if (currentLoadMode == NativeRenderer.LOAD_MODE_FULL) "Full Load" else "Fast Geometry"),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                    },
                    actions = {
                        IconButton(onClick = { showInfo = true }) { Icon(Icons.Default.Info, contentDescription = "Model & GPU info") }
                        if (onOpenExternal != null) {
                            IconButton(onClick = onOpenExternal) { Icon(Icons.Default.OpenInNew, contentDescription = "Open external") }
                        }
                    }
                )
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).background(Color.Black)) {
            Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
                Native3DPreview(
                    modifier = Modifier.fillMaxSize(),
                    onGpuStatus = {
                        gpuStatus = it
                        contextGeneration++
                    },
                    onViewReady = { glView = it }
                )
            }
            Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        modelSummary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("PBR", "Clay", "Normals", "Wireframe").forEachIndexed { idx, label ->
                            FilterChip(
                                selected = shadingMode == idx,
                                onClick = {
                                    shadingMode = idx
                                    gl { NativeRenderer.nativeSetShadingMode(idx) }
                                },
                                label = { Text(label) }
                            )
                        }
                        FilterChip(
                            selected = dofEnabled,
                            onClick = {
                                dofEnabled = !dofEnabled
                                val on = dofEnabled
                                gl { NativeRenderer.nativeSetDofEnabled(on) }
                            },
                            leadingIcon = { Icon(Icons.Default.BlurOn, contentDescription = null) },
                            label = { Text("DOF") }
                        )
                        FilterChip(
                            selected = customHdriLabel != null || hdriPresetIdx >= 0,
                            onClick = {
                                if (customHdriLabel != null) {
                                    customHdriLabel = null
                                    if (NativeRenderer.loadError == null) NativeRenderer.nativeClearHdri()
                                } else {
                                    hdriPresetIdx = (hdriPresetIdx + 1) % NativeRenderer.STUDIO_HDRI_PRESETS.size
                                    if (NativeRenderer.loadError == null) NativeRenderer.nativeSetHdriPreset(hdriPresetIdx)
                                }
                            },
                            leadingIcon = { Icon(Icons.Default.WbSunny, contentDescription = null) },
                            label = {
                                Text(
                                    if (customHdriLabel != null) "HDRI: Custom"
                                    else "HDRI: ${NativeRenderer.STUDIO_HDRI_PRESETS[hdriPresetIdx]}"
                                )
                            }
                        )
                        FilterChip(
                            selected = gridVisible,
                            onClick = {
                                gridVisible = !gridVisible
                                val on = gridVisible
                                gl { NativeRenderer.nativeSetGridVisible(on) }
                            },
                            leadingIcon = { Icon(Icons.Default.GridOn, contentDescription = null) },
                            label = { Text("Grid") }
                        )
                        FilterChip(
                            selected = turntable,
                            onClick = {
                                turntable = !turntable
                                val on = turntable
                                gl { NativeRenderer.nativeSetTurntable(on, 0.35f) }
                            },
                            leadingIcon = { Icon(Icons.Default.RotateRight, contentDescription = null) },
                            label = { Text("Spin") }
                        )
                        if (animCount > 0) {
                            FilterChip(
                                selected = animPlaying,
                                onClick = {
                                    animPlaying = !animPlaying
                                    val on = animPlaying
                                    gl { NativeRenderer.nativeSetAnimPlaying(on) }
                                },
                                leadingIcon = {
                                    Icon(
                                        if (animPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = null
                                    )
                                },
                                label = { Text(if (animPlaying) "Pause Anim" else "Play Anim") }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (activeUri != null) {
                            if (activeExt.lowercase() in FULL_PREVIEW_EXTENSIONS) {
                                FilledTonalButton(onClick = {
                                    glView?.onPause()
                                    fullPreview = true
                                }) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Full preview")
                                }
                            }
                            FilledTonalButton(
                                onClick = {
                                    val uri = activeUri ?: return@FilledTonalButton
                                    loadModelUri(uri, activeName ?: "model", activeExt, activeMtlText, NativeRenderer.LOAD_MODE_FULL)
                                },
                                colors = ButtonDefaults.filledTonalButtonColors()
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(if (currentLoadMode == NativeRenderer.LOAD_MODE_FULL) "Reload native" else "Native textures")
                            }
                        }
                        OutlinedButton(onClick = { gl { NativeRenderer.nativeFitCamera() } }) {
                            Text("Fit")
                        }
                        OutlinedButton(onClick = { gl { NativeRenderer.nativeResetCamera() } }) {
                            Icon(Icons.Default.CenterFocusStrong, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Reset")
                        }
                        if (entry == null) {
                            OutlinedButton(onClick = { pickModel.launch(arrayOf("*/*")) }) {
                                Text("Open 3D file")
                            }
                        }
                        if (activeExt == "obj") {
                            OutlinedButton(onClick = { pickMtl.launch(arrayOf("*/*")) }) {
                                Icon(Icons.Default.Style, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(activeMtlLabel ?: "Pick MTL")
                            }
                        }
                        OutlinedButton(onClick = { pickTexture.launch(arrayOf("image/*")) }) {
                            Icon(Icons.Default.Texture, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                activeTextureLabel
                                    ?: if (missingTexturesCsv.isNotEmpty()) "Pick missing tex" else "Pick texture"
                            )
                        }
                        OutlinedButton(onClick = { pickHdri.launch(arrayOf("*/*")) }) {
                            Icon(Icons.Default.WbSunny, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Load HDRI")
                        }
                        OutlinedButton(onClick = { showInfo = true }) {
                            Icon(Icons.Default.Info, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("GPU / Info")
                        }
                    }
                }
            }
        }
    }

    if (showInfo) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text("3D Engine & Model Info") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(gpuStatus, style = MaterialTheme.typography.bodySmall)
                    Text(modelSummary, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Stage: ${if (currentLoadMode == NativeRenderer.LOAD_MODE_FULL) "Full Load (materials, UVs, normals, bones & anim)" else "Fast Geometry (tap Full Load to reload full detail)"}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "Lighting: ${customHdriLabel ?: NativeRenderer.STUDIO_HDRI_PRESETS[hdriPresetIdx]} HDRI · DOF: ${if (dofEnabled) "On" else "Off"} · Backdrop: Opaque Black (#000000)",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (missingTexturesCsv.isNotEmpty()) {
                        Text("External texture refs: $missingTexturesCsv", style = MaterialTheme.typography.bodySmall)
                    }
                    activeMtlLabel?.let { Text("MTL sidecar: $it", style = MaterialTheme.typography.bodySmall) }
                    activeTextureLabel?.let { Text("Texture override: $it", style = MaterialTheme.typography.bodySmall) }
                    Text(
                        "Gestures: 1-finger orbit · 2-finger pan/pinch zoom · double-tap reset.",
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(
                        "Native C++20 parsers active: STL (bin/ASCII), OBJ+MTL, PLY (ASCII/binary, Gaussian splats as points), GLB/glTF 2.0, BVH, DAE (Collada), FBX (bin w/ zlib + ASCII), X (txt/bin), 3DS, LWO (LWO2/LWOB). USD/USDZ/3DM/AMF remain external fallback.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showInfo = false }) { Text("Close") }
            },
            dismissButton = if (activeTextureLabel != null || customHdriLabel != null) {
                {
                    TextButton(onClick = {
                        if (activeTextureLabel != null) {
                            activeTextureLabel = null
                            gl { NativeRenderer.nativeClearTexture() }
                        }
                        if (customHdriLabel != null) {
                            customHdriLabel = null
                            if (NativeRenderer.loadError == null) NativeRenderer.nativeClearHdri()
                        }
                    }) { Text("Reset overrides") }
                }
            } else null
        )
    }

    val previewUri = activeUri
    if (fullPreview && previewUri != null) {
        FullModelPreview(
            uri = previewUri,
            name = activeName ?: "model.$activeExt",
            extension = activeExt.lowercase(),
            entry = entry?.takeIf { it.uri == previewUri },
            documents = documents,
            onClose = {
                fullPreview = false
                glView?.onResume()
            }
        )
    }
    }
}

private fun decodeBitmapRgba(context: android.content.Context, uri: Uri, maxEdge: Int): Bitmap? {
    val decoded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val src = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            val maxDim = max(info.size.width, info.size.height)
            if (maxDim > maxEdge) {
                val scale = maxEdge.toFloat() / maxDim.toFloat()
                decoder.setTargetSize(
                    (info.size.width * scale).toInt().coerceAtLeast(1),
                    (info.size.height * scale).toInt().coerceAtLeast(1)
                )
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
    } ?: return null

    return if (decoded.config == Bitmap.Config.ARGB_8888) {
        decoded
    } else {
        val argb = decoded.copy(Bitmap.Config.ARGB_8888, false)
        decoded.recycle()
        argb
    }
}

private fun decodeTextureBytes(bytes: ByteArray, maxEdge: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > maxEdge) sample *= 2
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
        inPremultiplied = false // the shader blends with straight alpha
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

private fun bitmapToRgbaBytes(bmp: Bitmap): ByteArray {
    val buf = ByteBuffer.allocateDirect(bmp.byteCount)
    bmp.copyPixelsToBuffer(buf)
    val arr = ByteArray(bmp.byteCount)
    buf.rewind()
    buf.get(arr)
    return arr
}
