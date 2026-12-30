package com.victoryukpong.universalmediaplayerpro.preview.engine

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.view.Choreographer
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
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
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.filament.EntityManager
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Skybox
import com.google.android.filament.View as FilamentView
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.utils.ModelViewer
import com.google.android.filament.utils.Utils
import com.victoryukpong.universalmediaplayerpro.graphics.ModelSidecars
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.storage.DocumentTreeRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.util.Locale

private object FilamentInit {
    @Volatile
    private var initialized = false

    fun ensureInitialized() {
        if (!initialized) {
            synchronized(this) {
                if (!initialized) {
                    Utils.init()
                    initialized = true
                }
            }
        }
    }
}

/**
 * Lightweight hardware-accelerated overlay rendering skeletal bone guides aligned with Filament's
 * live animated world transforms:
 * - [BoneStyle.THIN_LINE]: ultra-thin hairline borderline (NOT square/chunky bones).
 * - [BoneStyle.BENDY_SMOOTH_SQUARE]: smooth rounded-square sections curving along joint hints.
 */
private class FilamentBoneOverlayView(context: Context) : View(context) {
    var boneStyle: BoneStyle = BoneStyle.OFF
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val density = context.resources.displayMetrics.density
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (0.95f * density).coerceAtLeast(1.0f)
        strokeCap = Paint.Cap.ROUND
        color = AndroidColor.argb(225, 110, 231, 220)
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (0.85f * density).coerceAtLeast(0.85f)
        color = AndroidColor.argb(235, 165, 243, 252)
    }
    private val jointDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = AndroidColor.argb(245, 251, 191, 102)
    }
    private val bendyFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val rect = RectF()

    private val viewMatrix = DoubleArray(16)
    private val projMatrix = DoubleArray(16)
    private val worldMatrix = FloatArray(16)
    private val spans = ArrayList<BoneSpan2D>(128)
    private val joints = ArrayList<BoneJoint2D>(128)

    fun syncFromModelViewer(viewer: ModelViewer?) {
        if (boneStyle == BoneStyle.OFF || viewer == null || width <= 0 || height <= 0) {
            if (spans.isNotEmpty() || joints.isNotEmpty()) {
                spans.clear()
                joints.clear()
                invalidate()
            }
            return
        }
        val asset: FilamentAsset = viewer.asset ?: return
        val tm = viewer.engine.transformManager
        val camera = viewer.camera
        camera.getViewMatrix(viewMatrix)
        camera.getProjectionMatrix(projMatrix)

        val entities = asset.entities
        val entitySet = HashSet<Int>(entities.size * 2)
        for (e in entities) entitySet.add(e)

        val projected = HashMap<Int, ScreenPoint>(entities.size)
        val parentMap = HashMap<Int, Int>(entities.size)
        val childMap = HashMap<Int, Int>(entities.size)

        val vw = width.toFloat()
        val vh = height.toFloat()
        for (entity in entities) {
            val ti = tm.getInstance(entity)
            if (ti == 0) continue
            tm.getWorldTransform(ti, worldMatrix)
            val sp = BoneGeometryMath.projectWorldPoint(
                worldMatrix[12].toDouble(),
                worldMatrix[13].toDouble(),
                worldMatrix[14].toDouble(),
                viewMatrix,
                projMatrix,
                vw,
                vh
            )
            projected[entity] = sp
            val parentEntity = tm.getParent(ti)
            if (parentEntity != 0 && parentEntity in entitySet) {
                parentMap[entity] = parentEntity
                if (!childMap.containsKey(parentEntity)) {
                    childMap[parentEntity] = entity
                }
            }
        }

        spans.clear()
        joints.clear()
        val pinRadius = (1.6f * density).coerceAtLeast(1.5f)
        for ((child, parent) in parentMap) {
            val pSp = projected[parent] ?: continue
            val cSp = projected[child] ?: continue
            if (!pSp.visible || !cSp.visible) continue
            val dx = cSp.x - pSp.x
            val dy = cSp.y - pSp.y
            if (dx * dx + dy * dy < 1.5f) continue
            val grandParent = parentMap[parent]?.let { projected[it] }
            val grandChild = childMap[child]?.let { projected[it] }
            spans.add(BoneSpan2D(pSp, cSp, grandParent, grandChild))
            joints.add(BoneJoint2D(pSp.x, pSp.y, pinRadius))
            joints.add(BoneJoint2D(cSp.x, cSp.y, pinRadius))
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (boneStyle == BoneStyle.OFF || spans.isEmpty()) return

        if (boneStyle == BoneStyle.THIN_LINE) {
            // Very tiny thin hairline borderline bones (no square shapes).
            for (span in spans) {
                canvas.drawLine(span.parent.x, span.parent.y, span.child.x, span.child.y, linePaint)
            }
            for (j in joints) {
                canvas.drawCircle(j.x, j.y, j.radiusPx, jointDotPaint)
            }
        } else {
            // Bendy bones: smooth rounded-square sections curving gracefully across joint hints.
            for (span in spans) {
                val sections = BoneGeometryMath.buildBendySections(
                    span = span,
                    segmentCount = 6,
                    thicknessScale = 0.08f,
                    maxThicknessPx = 12f * density,
                    minThicknessPx = 3.0f * density
                )
                for (sec in sections) {
                    val alpha = (135 + (sec.depthShade * 65f).toInt()).coerceIn(0, 220)
                    val g = (195 + (sec.depthShade * 38f).toInt()).coerceIn(0, 255)
                    bendyFillPaint.color = AndroidColor.argb(alpha, 56, g, 212)
                    val hw = sec.widthPx * 0.5f
                    val hh = sec.heightPx * 0.5f
                    rect.set(-hw, -hh, hw, hh)
                    canvas.save()
                    canvas.translate(sec.cx, sec.cy)
                    canvas.rotate(sec.angleDeg)
                    canvas.drawRoundRect(rect, sec.cornerRadiusPx, sec.cornerRadiusPx, bendyFillPaint)
                    canvas.drawRoundRect(rect, sec.cornerRadiusPx, sec.cornerRadiusPx, borderPaint)
                    canvas.restore()
                }
            }
            for (j in joints) {
                canvas.drawCircle(j.x, j.y, j.radiusPx * 0.9f, jointDotPaint)
            }
        }
    }
}

/**
 * Native Google Filament (Apache 2.0) PBR viewer for GLB / glTF 2.0 models.
 * Supports PBR metallic-roughness, unlit, spec-gloss, KTX2/BasisU, WebP, Draco, meshopt,
 * clearcoat, sheen, transmission, specular, IOR, emissive strength, texture transform,
 * lights punctual, OPAQUE/MASK (alpha-tested foliage/leaf cards)/BLEND, doubleSided,
 * skinned/morph/node animations (play/pause/seek/speed/clip list), dynamic resolution,
 * optional shadows (off by default), and explicit reporting for unsupported extensions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilamentGlbViewerScreen(
    uri: Uri,
    displayName: String,
    extension: String,
    entry: FileEntry?,
    documents: DocumentTreeRepository,
    onBack: (() -> Unit)? = null,
    onOpenExternal: (() -> Unit)? = null,
    onSwitchToNativeGles: () -> Unit,
    onSwitchToWebPreview: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isGlb = extension.equals("glb", ignoreCase = true)

    var status by remember(uri) { mutableStateOf("Loading $displayName with Filament PBR…") }
    var loading by remember(uri) { mutableStateOf(true) }
    var errorMessage by remember(uri) { mutableStateOf<String?>(null) }
    var warnings by remember(uri) { mutableStateOf<List<String>>(emptyList()) }
    var inspection by remember(uri) { mutableStateOf<GlbInspection?>(null) }
    var loadedBytes by remember(uri) { mutableStateOf<ByteArray?>(null) }

    var clips by remember(uri) { mutableStateOf<List<AnimationClipInfo>>(emptyList()) }
    var selectedClipIndex by remember(uri) { mutableIntStateOf(0) }
    var playing by remember(uri) { mutableStateOf(true) }
    var speed by remember(uri) { mutableFloatStateOf(1f) }
    var animTimeSec by remember(uri) { mutableFloatStateOf(0f) }

    var shadowsEnabled by remember { mutableStateOf(false) }
    var boneStyle by remember { mutableStateOf(BoneStyle.OFF) }
    var showInfo by remember { mutableStateOf(false) }

    var modelViewerRef by remember(uri) { mutableStateOf<ModelViewer?>(null) }
    var boneOverlayRef by remember(uri) { mutableStateOf<FilamentBoneOverlayView?>(null) }
    var keyLightEntity by remember(uri) { mutableIntStateOf(0) }

    // Keep latest mutable state accessible from the Choreographer render callback without re-registering.
    val playingState = remember { mutableStateOf(playing) }
    val speedState = remember { mutableFloatStateOf(speed) }
    val clipIndexState = remember { mutableIntStateOf(selectedClipIndex) }
    val animTimeState = remember { mutableFloatStateOf(animTimeSec) }
    val seekingRef = remember { mutableStateOf(false) }
    playingState.value = playing
    speedState.floatValue = speed
    clipIndexState.intValue = selectedClipIndex
    animTimeState.floatValue = animTimeSec

    // Read file & inspect extensions off the main thread.
    LaunchedEffect(uri) {
        loading = true
        errorMessage = null
        val result = withContext(Dispatchers.IO) {
            runCatching {
                var bytes = documents.readBytesBounded(uri, MAX_GLB_BYTES)
                if (!isGlb && entry != null) {
                    val sidecars = ModelSidecars(documents, entry)
                    bytes = sidecars.inlineGltfBuffers(bytes)
                }
                val info = GlbExtensionInspector.inspect(bytes, isGlb)
                bytes to info
            }
        }
        result.onSuccess { (bytes, info) ->
            inspection = info
            val foundWarnings = ArrayList<String>()
            if (info.unsupportedRequired.isNotEmpty()) {
                foundWarnings.add(
                    "Unsupported required glTF extension(s): ${info.unsupportedRequired.joinToString(", ")}"
                )
            }
            if (info.extensionsUsed.isNotEmpty()) {
                val extra = info.extensionsUsed.filterNot { it in GlbExtensionInspector.FILAMENT_SUPPORTED_EXTENSIONS }
                if (extra.isNotEmpty()) {
                    foundWarnings.add("Optional unsupported extension(s) ignored: ${extra.joinToString(", ")}")
                }
            }
            warnings = foundWarnings
            loadedBytes = bytes
        }.onFailure { err ->
            loading = false
            errorMessage = err.message ?: "Failed to read 3D model file."
            status = errorMessage!!
        }
    }

    // Bind model bytes to Filament once both bytes and ModelViewer exist.
    LaunchedEffect(loadedBytes, modelViewerRef) {
        val bytes = loadedBytes ?: return@LaunchedEffect
        val viewer = modelViewerRef ?: return@LaunchedEffect
        runCatching {
            val direct = ByteBuffer.allocateDirect(bytes.size)
            direct.put(bytes)
            direct.rewind()
            val sidecars = if (!isGlb && entry != null) ModelSidecars(documents, entry) else null
            if (isGlb) {
                viewer.loadModelGlb(direct)
            } else {
                viewer.loadModelGltf(direct) { resourceUri ->
                    val resolved = sidecars?.find(resourceUri) ?: return@loadModelGltf null
                    runCatching {
                        val extBytes = documents.readBytesBounded(resolved, MAX_SIDECAR_BYTES)
                        val buf = ByteBuffer.allocateDirect(extBytes.size)
                        buf.put(extBytes)
                        buf.rewind()
                        buf
                    }.getOrNull()
                }
            }
            viewer.transformToUnitCube()
            viewer.view.isShadowingEnabled = shadowsEnabled

            val discoveredClips = ArrayList<AnimationClipInfo>()
            val animator = viewer.animator
            if (animator != null) {
                for (i in 0 until animator.animationCount) {
                    val name = animator.getAnimationName(i).orEmpty().ifBlank { "Clip ${i + 1}" }
                    val dur = animator.getAnimationDuration(i).coerceAtLeast(0f)
                    discoveredClips.add(AnimationClipInfo(i, name, dur))
                }
            }
            clips = discoveredClips
            selectedClipIndex = 0
            animTimeSec = 0f
            playing = discoveredClips.isNotEmpty()
            loading = false

            val info = inspection
            val bits = buildList {
                add("Filament PBR")
                if (info != null && info.materialCount > 0) add("${info.materialCount} mat")
                if (discoveredClips.isNotEmpty()) add("${discoveredClips.size} anim")
                if (info != null && info.skinCount > 0) add("${info.skinCount} skin")
                if (info != null && info.morphTargetCount > 0) add("${info.morphTargetCount} morph")
                if (info != null && info.hasAlphaMask) add("alpha-mask")
            }
            status = bits.joinToString(" · ")
        }.onFailure { err ->
            loading = false
            errorMessage = "Filament could not load $displayName: ${err.message ?: err.javaClass.simpleName}"
            status = errorMessage!!
        }
    }

    LaunchedEffect(shadowsEnabled, modelViewerRef, keyLightEntity) {
        val viewer = modelViewerRef ?: return@LaunchedEffect
        viewer.view.isShadowingEnabled = shadowsEnabled
        if (keyLightEntity != 0) {
            val li = viewer.engine.lightManager.getInstance(keyLightEntity)
            if (li != 0) viewer.engine.lightManager.setShadowCaster(li, shadowsEnabled)
        }
    }
    LaunchedEffect(boneStyle, boneOverlayRef) {
        boneOverlayRef?.boneStyle = boneStyle
        boneOverlayRef?.syncFromModelViewer(modelViewerRef)
    }

    // Lifecycle-safe Choreographer render & animation loop.
    DisposableEffect(lifecycleOwner, modelViewerRef) {
        val viewer = modelViewerRef
        val choreographer = Choreographer.getInstance()
        var lastFrameNs = 0L
        var uiSyncAccum = 0f
        var active = true

        val frameCallback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (!active || viewer == null) return
                choreographer.postFrameCallback(this)

                val dtSec = if (lastFrameNs == 0L) 0f
                else ((frameTimeNanos - lastFrameNs) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.1f)
                lastFrameNs = frameTimeNanos

                val animator = viewer.animator
                if (animator != null && animator.animationCount > 0) {
                    val idx = clipIndexState.intValue.coerceIn(0, animator.animationCount - 1)
                    val duration = animator.getAnimationDuration(idx)
                    var t = animTimeState.floatValue
                    if (playingState.value && !seekingRef.value && duration > 0f) {
                        t = (t + dtSec * speedState.floatValue) % duration
                        if (t < 0f) t += duration
                        animTimeState.floatValue = t
                    }
                    animator.applyAnimation(idx, t)
                    animator.updateBoneMatrices()
                    uiSyncAccum += dtSec
                    if (uiSyncAccum >= 0.08f) {
                        uiSyncAccum = 0f
                        animTimeSec = t
                    }
                }

                viewer.render(frameTimeNanos)
                boneOverlayRef?.syncFromModelViewer(viewer)
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    active = true
                    lastFrameNs = 0L
                    if (viewer != null) choreographer.postFrameCallback(frameCallback)
                }
                Lifecycle.Event.ON_PAUSE -> {
                    active = false
                    choreographer.removeFrameCallback(frameCallback)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (viewer != null) choreographer.postFrameCallback(frameCallback)

        onDispose {
            active = false
            choreographer.removeFrameCallback(frameCallback)
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val activeClip = clips.getOrNull(selectedClipIndex)

    Scaffold(
        topBar = {
            if (onBack != null) {
                TopAppBar(
                    title = {
                        Column {
                            Text(displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(status, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                    },
                    actions = {
                        IconButton(onClick = { showInfo = true }) { Icon(Icons.Default.Info, contentDescription = "Model info") }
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
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        FilamentInit.ensureInitialized()
                        val container = FrameLayout(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                        val surfaceView = SurfaceView(ctx).apply {
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                        val initialBoneStyle = boneStyle
                        val boneOverlay = FilamentBoneOverlayView(ctx).apply {
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            this.boneStyle = initialBoneStyle
                        }
                        var createdKeyLight = 0
                        val viewer = ModelViewer(surfaceView).apply {
                            // Opaque black studio backdrop matching UMP Pro.
                            scene.skybox = Skybox.Builder().color(0f, 0f, 0f, 1f).build(engine)
                            // Offline studio IBL irradiance (zero external KTX asset required).
                            scene.indirectLight = IndirectLight.Builder()
                                .irradiance(1, floatArrayOf(0.88f, 0.90f, 0.95f))
                                .intensity(26_000f)
                                .build(engine)
                            // Optional shadows off by default for mobile speed.
                            view.isShadowingEnabled = false
                            view.dynamicResolutionOptions = FilamentView.DynamicResolutionOptions().apply {
                                enabled = true
                                minScale = 0.65f
                                maxScale = 1.0f
                                quality = FilamentView.QualityLevel.MEDIUM
                            }
                            createdKeyLight = addStudioLight(engine, scene, floatArrayOf(-0.55f, -0.75f, -0.50f), 95_000f, 1.0f, 0.98f, 0.95f)
                            addStudioLight(engine, scene, floatArrayOf(0.75f, -0.25f, -0.35f), 28_000f, 0.85f, 0.92f, 1.0f)
                            addStudioLight(engine, scene, floatArrayOf(0.15f, -0.45f, 0.88f), 42_000f, 0.90f, 0.95f, 1.0f)
                        }

                        var lastTapTime = 0L
                        surfaceView.setOnTouchListener { view, event ->
                            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                                val now = event.eventTime
                                if (now - lastTapTime < 280L) {
                                    viewer.transformToUnitCube()
                                    view.performClick()
                                }
                                lastTapTime = now
                            }
                            viewer.onTouchEvent(event)
                            true
                        }

                        container.addView(surfaceView)
                        container.addView(boneOverlay)
                        keyLightEntity = createdKeyLight
                        modelViewerRef = viewer
                        boneOverlayRef = boneOverlay
                        container
                    },
                    onRelease = {
                        modelViewerRef?.destroyModel()
                        modelViewerRef = null
                        boneOverlayRef = null
                    }
                )

                if (loading) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                }
                if (errorMessage != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.align(Alignment.Center).padding(20.dp)
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Preview error", style = MaterialTheme.typography.titleMedium)
                            Text(errorMessage!!, style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = onSwitchToNativeGles) { Text("Try Fast GLES") }
                                OutlinedButton(onClick = onSwitchToWebPreview) { Text("Try Web Preview") }
                            }
                        }
                    }
                }
            }

            Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (warnings.isNotEmpty()) {
                        Text(
                            warnings.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Full animation controls (preserved & upgraded): play/pause, seek, speed, clip list.
                    if (activeClip != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(onClick = { playing = !playing }) {
                                Icon(
                                    if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (playing) "Pause animation" else "Play animation"
                                )
                            }
                            Slider(
                                value = animTimeSec.coerceIn(0f, activeClip.durationSeconds.coerceAtLeast(0.01f)),
                                onValueChange = {
                                    seekingRef.value = true
                                    playing = false
                                    animTimeSec = it
                                    animTimeState.floatValue = it
                                },
                                onValueChangeFinished = { seekingRef.value = false },
                                valueRange = 0f..activeClip.durationSeconds.coerceAtLeast(0.01f),
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                String.format(Locale.US, "%.1f/%.1fs", animTimeSec, activeClip.durationSeconds),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf(0.25f, 0.5f, 1f, 2f).forEach { rate ->
                                FilterChip(
                                    selected = speed == rate,
                                    onClick = { speed = rate },
                                    label = { Text("${rate}×") }
                                )
                            }
                            clips.forEach { clip ->
                                FilterChip(
                                    selected = selectedClipIndex == clip.index,
                                    onClick = {
                                        selectedClipIndex = clip.index
                                        animTimeSec = 0f
                                        animTimeState.floatValue = 0f
                                        playing = true
                                    },
                                    label = { Text(clip.name, maxLines = 1) }
                                )
                            }
                        }
                    }

                    // View, bone style, shadows, and backend switch controls.
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BoneStyle.entries.forEach { style ->
                            FilterChip(
                                selected = boneStyle == style,
                                onClick = { boneStyle = style },
                                label = { Text(style.label) }
                            )
                        }
                        FilterChip(
                            selected = shadowsEnabled,
                            onClick = { shadowsEnabled = !shadowsEnabled },
                            label = { Text("Shadows") }
                        )
                        OutlinedButton(onClick = { modelViewerRef?.transformToUnitCube() }) {
                            Icon(Icons.Default.CenterFocusStrong, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Reset")
                        }
                        OutlinedButton(onClick = onSwitchToNativeGles) { Text("Fast GLES") }
                        OutlinedButton(onClick = onSwitchToWebPreview) { Text("Web") }
                    }
                }
            }
        }
    }

    if (showInfo) {
        val info = inspection
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text("Filament PBR Engine Info") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("File: $displayName", style = MaterialTheme.typography.bodySmall)
                    Text("Engine: Google Filament 1.82.0 gltfio (Apache 2.0, zero WebView)", style = MaterialTheme.typography.bodySmall)
                    if (info != null) {
                        Text(
                            "Materials: ${info.materialCount} · Skins: ${info.skinCount} · Animations: ${info.animationCount} · Morph targets: ${info.morphTargetCount}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (info.extensionsUsed.isNotEmpty()) {
                            Text("Extensions used: ${info.extensionsUsed.joinToString(", ")}", style = MaterialTheme.typography.labelSmall)
                        }
                        if (info.unsupportedRequired.isNotEmpty()) {
                            Text(
                                "Unsupported required: ${info.unsupportedRequired.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    Text(
                        "Bone styles: Thin Line (ultra-thin hairline borderline) · Bendy (smooth rounded-square sections curved across joint hints).",
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(
                        "Gestures: 1-finger orbit · 2-finger pan/pinch zoom · double-tap reset/auto-frame.",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showInfo = false }) { Text("Close") } }
        )
    }
}

private fun addStudioLight(
    engine: com.google.android.filament.Engine,
    scene: com.google.android.filament.Scene,
    direction: FloatArray,
    intensity: Float,
    r: Float,
    g: Float,
    b: Float
): Int {
    val light = EntityManager.get().create()
    LightManager.Builder(LightManager.Type.DIRECTIONAL)
        .color(r, g, b)
        .intensity(intensity)
        .direction(direction[0], direction[1], direction[2])
        .castShadows(false)
        .build(engine, light)
    scene.addEntity(light)
    return light
}

private const val MAX_GLB_BYTES = 128L * 1024L * 1024L
private const val MAX_SIDECAR_BYTES = 64L * 1024L * 1024L
