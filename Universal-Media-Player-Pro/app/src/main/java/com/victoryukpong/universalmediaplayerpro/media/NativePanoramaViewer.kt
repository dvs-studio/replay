package com.victoryukpong.universalmediaplayerpro.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max

/**
 * Native equirectangular 360° image viewer.
 * Uses a GLES2 full-screen ray shader and a unit quaternion camera; it is deliberately
 * independent of the native 3D model/HDRI renderer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NativePanoramaViewerScreen(entry: FileEntry, onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var status by remember(entry.uri) { mutableStateOf("Loading panorama…") }
    var surface by remember(entry.uri) { mutableStateOf<PanoramaGlSurfaceView?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    androidx.compose.foundation.layout.Column {
                        Text(entry.displayName, maxLines = 1)
                        Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back to image") }
                },
                actions = {
                    IconButton(onClick = { surface?.resetView() }) {
                        Icon(Icons.Default.CenterFocusStrong, contentDescription = "Reset panorama view")
                    }
                    IconButton(onClick = { surface?.zoomBy(0.82f) }) {
                        Icon(Icons.Default.ZoomIn, contentDescription = "Zoom in")
                    }
                    IconButton(onClick = { surface?.zoomBy(1.22f) }) {
                        Icon(Icons.Default.ZoomOut, contentDescription = "Zoom out")
                    }
                }
            )
        }
    ) { padding ->
        AndroidView(
            modifier = Modifier.fillMaxSize().padding(padding),
            factory = { viewContext ->
                PanoramaGlSurfaceView(viewContext).apply {
                    onStatus = { status = it }
                    setSource(entry.uri)
                    surface = this
                }
            },
            update = { view ->
                surface = view
                view.setSource(entry.uri)
            },
            onRelease = { view ->
                view.onPause()
                if (surface === view) surface = null
            }
        )
    }

    DisposableEffect(surface, lifecycleOwner) {
        val view = surface
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> view?.onResume()
                Lifecycle.Event.ON_PAUSE -> view?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            view?.onPause()
        }
    }
}

private class PanoramaGlSurfaceView(context: Context) : GLSurfaceView(context) {
    private val appContext = context.applicationContext
    private val worker = Executors.newSingleThreadExecutor()
    private val generation = AtomicInteger(0)
    private var currentUri: Uri? = null
    private val panoramaRenderer = PanoramaRenderer { requestDecode() }
    var onStatus: ((String) -> Unit)? = null

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val factor = detector.scaleFactor
            queueEvent { panoramaRenderer.zoomBy(1f / factor) }
            return true
        }
    })
    private var lastX = 0f
    private var lastY = 0f
    private var activePointers = 0

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 0, 16, 0)
        setRenderer(panoramaRenderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
    }

    fun setSource(uri: Uri) {
        if (currentUri == uri) return
        currentUri = uri
        generation.incrementAndGet()
        requestDecode()
    }

    private fun requestDecode() {
        val uri = currentUri ?: return
        val token = generation.get()
        worker.execute {
            val bitmap = runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                appContext.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalArgumentException("Image dimensions are unavailable.")
                var sample = 1
                while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_TEXTURE_EDGE) sample *= 2
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                    ?: throw IllegalStateException("The selected panorama could not be decoded.")
            }.getOrNull()
            if (token != generation.get()) {
                bitmap?.recycle()
                return@execute
            }
            if (bitmap == null) {
                post { onStatus?.invoke("Could not decode this image as a panorama.") }
                return@execute
            }
            queueEvent {
                if (token == generation.get()) {
                    panoramaRenderer.upload(bitmap)
                    post { onStatus?.invoke("360° · drag to look · pinch to zoom") }
                } else bitmap.recycle()
            }
        }
    }

    fun resetView() = queueEvent { panoramaRenderer.reset() }
    fun zoomBy(factor: Float) = queueEvent { panoramaRenderer.zoomBy(factor) }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                activePointers = 1
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                activePointers = event.pointerCount
                lastX = event.x
                lastY = event.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (!scaleDetector.isInProgress && event.pointerCount == 1) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    queueEvent { panoramaRenderer.drag(dx, dy) }
                }
                lastX = event.x
                lastY = event.y
                activePointers = event.pointerCount
            }
            MotionEvent.ACTION_POINTER_UP -> {
                activePointers = event.pointerCount - 1
                val idx = if (event.actionIndex == 0 && event.pointerCount > 1) 1 else 0
                lastX = event.getX(idx)
                lastY = event.getY(idx)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> activePointers = 0
        }
        return true
    }

    override fun onDetachedFromWindow() {
        generation.incrementAndGet()
        worker.shutdownNow()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val MAX_TEXTURE_EDGE = 4096
    }
}

private class PanoramaRenderer(private val onContextReady: () -> Unit) : GLSurfaceView.Renderer {
    private var program = 0
    private var texture = 0
    private var positionLocation = 0
    private var uvLocation = 0
    private var aspectLocation = 0
    private var tanFovLocation = 0
    private var orientationLocation = 0
    private var textureLocation = 0
    private var width = 1
    private var height = 1
    private var fov = 75f

    // Unit quaternion (x,y,z,w). No Euler pitch/yaw state and no polar singularity.
    private var qx = 0f
    private var qy = -0.70710677f
    private var qz = 0f
    private var qw = 0.70710677f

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

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        program = linkProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        positionLocation = GLES20.glGetAttribLocation(program, "aPosition")
        uvLocation = GLES20.glGetAttribLocation(program, "aUv")
        aspectLocation = GLES20.glGetUniformLocation(program, "uAspect")
        tanFovLocation = GLES20.glGetUniformLocation(program, "uTanHalfFov")
        orientationLocation = GLES20.glGetUniformLocation(program, "uOrientation")
        textureLocation = GLES20.glGetUniformLocation(program, "uPanorama")
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        texture = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        onContextReady()
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = w.coerceAtLeast(1)
        height = h.coerceAtLeast(1)
        GLES20.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (program == 0 || texture == 0) return
        GLES20.glUseProgram(program)
        vertexBuffer.position(0)
        GLES20.glEnableVertexAttribArray(positionLocation)
        GLES20.glVertexAttribPointer(positionLocation, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)
        vertexBuffer.position(2)
        GLES20.glEnableVertexAttribArray(uvLocation)
        GLES20.glVertexAttribPointer(uvLocation, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)
        GLES20.glUniform1f(aspectLocation, width.toFloat() / height.toFloat())
        GLES20.glUniform1f(tanFovLocation, kotlin.math.tan(Math.toRadians(fov.toDouble() / 2.0)).toFloat())
        GLES20.glUniform4f(orientationLocation, qx, qy, qz, qw)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glUniform1i(textureLocation, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
        GLES20.glDisableVertexAttribArray(positionLocation)
        GLES20.glDisableVertexAttribArray(uvLocation)
    }

    fun upload(bitmap: Bitmap) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        bitmap.recycle()
    }

    fun drag(dx: Float, dy: Float) {
        val yaw = axisAngle(0f, 1f, 0f, -dx * 0.004f)
        val pitch = axisAngle(1f, 0f, 0f, -dy * 0.004f)
        val next = multiply(yaw, multiply(floatArrayOf(qx, qy, qz, qw), pitch))
        val norm = kotlin.math.sqrt(next.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(1e-6f)
        qx = next[0] / norm; qy = next[1] / norm; qz = next[2] / norm; qw = next[3] / norm
    }

    fun zoomBy(factor: Float) {
        if (factor.isFinite() && factor > 0f) fov = (fov * factor).coerceIn(28f, 110f)
    }

    fun reset() {
        qx = 0f; qy = -0.70710677f; qz = 0f; qw = 0.70710677f
        fov = 75f
    }

    private fun axisAngle(x: Float, y: Float, z: Float, angle: Float): FloatArray {
        val half = angle * 0.5f
        val sin = kotlin.math.sin(half)
        return floatArrayOf(x * sin, y * sin, z * sin, kotlin.math.cos(half))
    }

    private fun multiply(a: FloatArray, b: FloatArray): FloatArray = floatArrayOf(
        a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
        a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
        a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
        a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]
    )

    private fun linkProgram(vertex: String, fragment: String): Int {
        fun compile(type: Int, source: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) {
                val log = GLES20.glGetShaderInfoLog(shader)
                GLES20.glDeleteShader(shader)
                throw IllegalStateException("Panorama shader compile failed: $log")
            }
            return shader
        }
        val vs = compile(GLES20.GL_VERTEX_SHADER, vertex)
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, fragment)
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs); GLES20.glAttachShader(p, fs)
        GLES20.glLinkProgram(p)
        GLES20.glDeleteShader(vs); GLES20.glDeleteShader(fs)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(p)
            GLES20.glDeleteProgram(p)
            throw IllegalStateException("Panorama program link failed: $log")
        }
        return p
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec2 aPosition;
            attribute vec2 aUv;
            varying vec2 vUv;
            void main() {
                vUv = aUv;
                gl_Position = vec4(aPosition, 0.0, 1.0);
            }
        """
        private const val FRAGMENT_SHADER = """
            precision highp float;
            varying vec2 vUv;
            uniform sampler2D uPanorama;
            uniform float uAspect;
            uniform float uTanHalfFov;
            uniform vec4 uOrientation;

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
                vec2 uv = vec2(
                    atan(d.z, d.x) / 6.28318530718 + 0.5,
                    0.5 - asin(clamp(d.y, -1.0, 1.0)) / 3.14159265359
                );
                gl_FragColor = texture2D(uPanorama, uv);
            }
        """
    }
}
