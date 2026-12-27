package com.victoryukpong.universalmediaplayerpro.media

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.net.Uri
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface as Panel
import androidx.compose.material3.Text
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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.model.MediaKind
import com.victoryukpong.universalmediaplayerpro.storage.FileManagerHelpers
import kotlinx.coroutines.delay
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.tan

private enum class StereoLayout(val label: String, val scaleX: Float, val scaleY: Float) {
    MONO("Mono", 1f, 1f),
    TOP_BOTTOM("Top/Bottom 3D", 1f, 0.5f),
    SIDE_BY_SIDE("Side-by-side 3D", 0.5f, 1f)
}

/**
 * Native equirectangular 360°/180° viewer for photos and videos. It is opened only on request
 * (ordinary pictures and videos keep their normal viewers) and is independent of the 3D engine.
 * Stereo files show the first eye.
 */
@Composable
fun NativePanoramaViewerScreen(entry: FileEntry, onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isVideo = entry.kind == MediaKind.VIDEO

    var status by remember(entry.uri) { mutableStateOf("Loading 360° view…") }
    var view by remember(entry.uri) { mutableStateOf<PanoramaGlSurfaceView?>(null) }
    var layout by remember(entry.uri) { mutableStateOf(StereoLayout.MONO) }
    var half by remember(entry.uri) { mutableStateOf(false) }
    var fullscreen by remember(entry.uri) { mutableStateOf(false) }

    val player = remember(entry.uri) {
        if (!isVideo) null else ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(entry.uri))
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
            playWhenReady = true
        }
    }
    var playing by remember(entry.uri) { mutableStateOf(isVideo) }
    var positionMs by remember(entry.uri) { mutableFloatStateOf(0f) }
    var durationMs by remember(entry.uri) { mutableFloatStateOf(0f) }
    var seeking by remember(entry.uri) { mutableIntStateOf(0) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlayerError(error: PlaybackException) {
                status = "This video cannot be decoded here: ${error.errorCodeName}"
            }
        }
        player?.addListener(listener)
        onDispose {
            player?.removeListener(listener)
            player?.clearVideoSurface()
            player?.release()
        }
    }
    LaunchedEffect(player) {
        while (player != null) {
            if (seeking == 0) positionMs = player.currentPosition.toFloat()
            durationMs = player.duration.coerceAtLeast(0L).toFloat()
            delay(250L)
        }
    }

    // Hide the system bars in fullscreen and always restore them on the way out.
    DisposableEffect(fullscreen) {
        val window = context.findActivity()?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (fullscreen) {
            bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    BackHandler(enabled = fullscreen) { fullscreen = false }

    DisposableEffect(view, lifecycleOwner) {
        val current = view
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> current?.onResume()
                Lifecycle.Event.ON_PAUSE -> {
                    current?.onPause()
                    player?.pause()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                PanoramaGlSurfaceView(viewContext, entry.uri, player).apply {
                    onStatus = { status = it }
                    onTap = { fullscreen = !fullscreen }
                    view = this
                }
            }
        )
        if (!fullscreen) {
            Panel(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                    Column(Modifier.weight(1f)) {
                        Text(entry.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(status, style = MaterialTheme.typography.labelSmall, maxLines = 2)
                    }
                    IconButton(onClick = { view?.resetView() }) {
                        Icon(Icons.Default.CenterFocusStrong, contentDescription = "Reset view")
                    }
                    IconButton(onClick = { view?.zoomBy(0.82f) }) {
                        Icon(Icons.Default.ZoomIn, contentDescription = "Zoom in")
                    }
                    IconButton(onClick = { view?.zoomBy(1.22f) }) {
                        Icon(Icons.Default.ZoomOut, contentDescription = "Zoom out")
                    }
                    IconButton(onClick = { fullscreen = true }) {
                        Icon(Icons.Default.Fullscreen, contentDescription = "Fullscreen")
                    }
                }
            }
            Panel(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter)) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    // ASSET-UMP-03 (icons): the 180° and stereo layout chips below may take leadingIcon drawables.
                    if (player != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { if (player.isPlaying) player.pause() else player.play() }) {
                                Icon(
                                    if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (playing) "Pause" else "Play"
                                )
                            }
                            Slider(
                                value = positionMs.coerceIn(0f, max(1f, durationMs)),
                                onValueChange = { seeking = 1; positionMs = it },
                                onValueChangeFinished = { player.seekTo(positionMs.toLong()); seeking = 0 },
                                valueRange = 0f..max(1f, durationMs),
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "${FileManagerHelpers.formatDuration(positionMs.toLong())} / " +
                                    FileManagerHelpers.formatDuration(durationMs.toLong()),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StereoLayout.entries.forEach { option ->
                            FilterChip(
                                selected = layout == option,
                                onClick = { layout = option; view?.setProjection(option.scaleX, option.scaleY, half) },
                                label = { Text(option.label) }
                            )
                        }
                        FilterChip(
                            selected = half,
                            onClick = { half = !half; view?.setProjection(layout.scaleX, layout.scaleY, half) },
                            label = { Text("180°") }
                        )
                    }
                }
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private class PanoramaGlSurfaceView(
    context: Context,
    private val source: Uri,
    private val player: ExoPlayer?
) : GLSurfaceView(context) {
    private val appContext = context.applicationContext
    private val worker = Executors.newSingleThreadExecutor()
    private val panoramaRenderer = PanoramaRenderer(video = player != null) { onContextReady(it) }
    var onStatus: ((String) -> Unit)? = null
    var onTap: (() -> Unit)? = null

    private var lastX = 0f
    private var lastY = 0f
    private var multiTouch = false

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val factor = detector.scaleFactor
            queueEvent { panoramaRenderer.orientation.zoomBy(1f / factor) }
            return true
        }
    })
    private val tapDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean { onTap?.invoke(); return true }
        override fun onDoubleTap(e: MotionEvent): Boolean { resetView(); return true }
    })

    init {
        // ES 3.0 allows horizontal wrapping of non-power-of-two panoramas (black on ES 2.0).
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 0, 16, 0)
        setRenderer(panoramaRenderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
    }

    /** Called on the GL thread once the textures exist. */
    private fun onContextReady(videoSurface: Surface?) {
        post {
            if (player != null) {
                player.setVideoSurface(videoSurface)
                onStatus?.invoke("360° video · drag to look · pinch to zoom · tap for fullscreen")
            } else {
                decodeImage()
            }
        }
    }

    private fun decodeImage() {
        if (worker.isShutdown) return
        worker.execute {
            val bitmap = runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                appContext.contentResolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Image dimensions are unavailable." }
                var sample = 1
                while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_TEXTURE_EDGE) sample *= 2
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                appContext.contentResolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, options) }
                    ?: error("The selected panorama could not be decoded.")
            }.getOrNull()
            if (bitmap == null) {
                post { onStatus?.invoke("Could not decode this image as a panorama.") }
                return@execute
            }
            queueEvent { panoramaRenderer.upload(bitmap) }
            post { onStatus?.invoke("360° · drag to look · pinch to zoom · tap for fullscreen") }
        }
    }

    fun resetView() = queueEvent { panoramaRenderer.orientation.reset() }
    fun zoomBy(factor: Float) = queueEvent { panoramaRenderer.orientation.zoomBy(factor) }
    fun setProjection(scaleX: Float, scaleY: Float, halfSphere: Boolean) =
        queueEvent { panoramaRenderer.setProjection(scaleX, scaleY, halfSphere) }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        tapDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> multiTouch = false
            MotionEvent.ACTION_POINTER_DOWN -> multiTouch = true
            MotionEvent.ACTION_MOVE -> if (!multiTouch) {
                val dx = event.x - lastX
                val dy = event.y - lastY
                val viewHeight = height
                queueEvent { panoramaRenderer.orientation.drag(dx, dy, viewHeight) }
            }
        }
        lastX = event.x
        lastY = event.y
        return true
    }

    override fun onDetachedFromWindow() {
        worker.shutdownNow()
        queueEvent { panoramaRenderer.releaseVideoSurface() }
        super.onDetachedFromWindow()
    }

    companion object {
        private const val MAX_TEXTURE_EDGE = 4096
    }
}

private class PanoramaRenderer(
    private val video: Boolean,
    private val onContextReady: (Surface?) -> Unit
) : GLSurfaceView.Renderer {
    val orientation = PanoramaOrientation()

    private var program = 0
    private var texture = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var surface: Surface? = null
    private val frameAvailable = AtomicBoolean(false)
    private val textureMatrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private var hasContent = false
    private var width = 1
    private var height = 1
    private var cropX = 1f
    private var cropY = 1f
    private var halfSphere = false

    private val vertices = floatArrayOf(
        -1f, -1f, 0f, 1f,
         1f, -1f, 1f, 1f,
        -1f,  1f, 0f, 0f,
        -1f,  1f, 0f, 0f,
         1f, -1f, 1f, 1f,
         1f,  1f, 1f, 0f
    )
    private val vertexBuffer = ByteBuffer.allocateDirect(vertices.size * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(vertices); position(0) }

    private val target get() = if (video) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GLES20.GL_TEXTURE_2D

    fun setProjection(scaleX: Float, scaleY: Float, half: Boolean) {
        cropX = scaleX
        cropY = scaleY
        halfSphere = half
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        program = linkProgram(VERTEX_SHADER, fragmentShader())
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        texture = ids[0]
        hasContent = false
        GLES20.glBindTexture(target, texture)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        // External video textures only support edge clamping.
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, if (video) GLES20.GL_CLAMP_TO_EDGE else GLES20.GL_REPEAT)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        releaseVideoSurface()
        if (video) {
            surfaceTexture = SurfaceTexture(texture).apply {
                setOnFrameAvailableListener { frameAvailable.set(true) }
            }
            surface = Surface(surfaceTexture)
        }
        onContextReady(surface)
    }

    fun releaseVideoSurface() {
        surface?.release()
        surface = null
        surfaceTexture?.release()
        surfaceTexture = null
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = w.coerceAtLeast(1)
        height = h.coerceAtLeast(1)
        GLES20.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (video && frameAvailable.getAndSet(false)) {
            surfaceTexture?.let {
                it.updateTexImage()
                it.getTransformMatrix(textureMatrix)
                hasContent = true
            }
        }
        if (program == 0 || !hasContent) return
        GLES20.glUseProgram(program)
        val position = GLES20.glGetAttribLocation(program, "aPosition")
        val uv = GLES20.glGetAttribLocation(program, "aUv")
        vertexBuffer.position(0)
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)
        vertexBuffer.position(2)
        GLES20.glEnableVertexAttribArray(uv)
        GLES20.glVertexAttribPointer(uv, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)
        val q = orientation.quaternion()
        GLES20.glUniform1f(uniform("uAspect"), width.toFloat() / height.toFloat())
        GLES20.glUniform1f(uniform("uTanHalfFov"), tan(Math.toRadians(orientation.fovDegrees / 2.0)).toFloat())
        GLES20.glUniform4f(uniform("uOrientation"), q[0], q[1], q[2], q[3])
        GLES20.glUniform2f(uniform("uCrop"), cropX, cropY)
        GLES20.glUniform1f(uniform("uHalf"), if (halfSphere) 1f else 0f)
        if (video) GLES20.glUniformMatrix4fv(uniform("uTexMatrix"), 1, false, textureMatrix, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(target, texture)
        GLES20.glUniform1i(uniform("uPanorama"), 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
        GLES20.glDisableVertexAttribArray(position)
        GLES20.glDisableVertexAttribArray(uv)
    }

    private fun uniform(name: String) = GLES20.glGetUniformLocation(program, name)

    fun upload(bitmap: Bitmap) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        bitmap.recycle()
        hasContent = true
    }

    private fun linkProgram(vertex: String, fragment: String): Int {
        fun compile(type: Int, source: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) {
                android.util.Log.e("UmpPanorama", GLES20.glGetShaderInfoLog(shader))
                GLES20.glDeleteShader(shader)
                return 0
            }
            return shader
        }
        val vs = compile(GLES20.GL_VERTEX_SHADER, vertex)
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, fragment)
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        GLES20.glLinkProgram(p)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            android.util.Log.e("UmpPanorama", GLES20.glGetProgramInfoLog(p))
            GLES20.glDeleteProgram(p)
            return 0
        }
        return p
    }

    private fun fragmentShader(): String {
        val header = if (video) "#extension GL_OES_EGL_image_external : require\n" else ""
        val sampler = if (video) "samplerExternalOES" else "sampler2D"
        val extra = if (video) "uniform mat4 uTexMatrix;" else ""
        // Bitmaps are stored top row first; SurfaceTexture coordinates start at the bottom.
        val lookup = if (video) "(uTexMatrix * vec4(uv.x, 1.0 - uv.y, 0.0, 1.0)).xy" else "uv"
        return header + """
            precision highp float;
            varying vec2 vUv;
            uniform $sampler uPanorama;
            uniform float uAspect;
            uniform float uTanHalfFov;
            uniform vec4 uOrientation;
            uniform vec2 uCrop;
            uniform float uHalf;
            $extra

            vec3 rotateByQuaternion(vec4 q, vec3 v) {
                return v + 2.0 * cross(q.xyz, cross(q.xyz, v) + q.w * v);
            }

            void main() {
                vec3 ray = normalize(vec3(
                    (vUv.x * 2.0 - 1.0) * uAspect * uTanHalfFov,
                    (1.0 - vUv.y * 2.0) * uTanHalfFov,
                    -1.0
                ));
                vec3 d = normalize(rotateByQuaternion(uOrientation, ray));
                float longitude = atan(d.z, d.x) / 6.28318530718;
                float u = longitude * (1.0 + uHalf) + 0.5;
                if (u < 0.0 || u > 1.0) {
                    gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
                    return;
                }
                vec2 uv = vec2(u, 0.5 - asin(clamp(d.y, -1.0, 1.0)) / 3.14159265359) * uCrop;
                gl_FragColor = texture2D(uPanorama, $lookup);
            }
        """
    }

    private companion object {
        const val VERTEX_SHADER = """
            attribute vec2 aPosition;
            attribute vec2 aUv;
            varying vec2 vUv;
            void main() {
                vUv = aUv;
                gl_Position = vec4(aPosition, 0.0, 1.0);
            }
        """
    }
}
