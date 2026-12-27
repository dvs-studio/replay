package com.victoryukpong.universalmediaplayerpro.graphics

import android.content.Context
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class ReplayGlSurfaceView(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs), GLSurfaceView.Renderer {
    private val nativeReady = AtomicBoolean(false)
    var onStatusChanged: ((String) -> Unit)? = null

    @Volatile
    var rendererStatus: String = NativeRenderer.loadError ?: "Waiting for OpenGL ES context"
        private set

    private var lastX = 0f
    private var lastY = 0f
    private var multiTouch = false

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            if (nativeReady.get()) {
                val factor = detector.scaleFactor
                queueEvent { NativeRenderer.nativeZoom(factor) }
            }
            return true
        }
    })

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (nativeReady.get()) {
                queueEvent { NativeRenderer.nativeResetCamera() }
            }
            return true
        }
    })

    init {
        // No View background here: it would be painted over the GL surface and hide the model.
        holder.setFormat(android.graphics.PixelFormat.OPAQUE)
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 0, 16, 0)
        setRenderer(this)
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = false
    }

    // One finger orbits; two or more fingers pan by their centroid while the pinch zooms.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        val skip = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) event.actionIndex else -1
        var x = 0f
        var y = 0f
        var count = 0
        for (i in 0 until event.pointerCount) {
            if (i == skip) continue
            x += event.getX(i)
            y += event.getY(i)
            count++
        }
        if (count == 0) return true
        x /= count
        y /= count
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                multiTouch = false
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_POINTER_DOWN -> multiTouch = true
            MotionEvent.ACTION_MOVE -> {
                val dx = x - lastX
                val dy = y - lastY
                if (nativeReady.get()) {
                    if (count >= 2) {
                        queueEvent { NativeRenderer.nativePan(dx, dy) }
                    } else if (!multiTouch) {
                        queueEvent { NativeRenderer.nativeOrbit(dx * 0.008f, dy * 0.008f) }
                    }
                }
            }
        }
        lastX = x
        lastY = y
        return true
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        if (NativeRenderer.loadError != null) {
            updateStatus("Native renderer unavailable: ${NativeRenderer.loadError}")
            nativeReady.set(false)
            return
        }
        try {
            val status = NativeRenderer.nativeCreate()
            nativeReady.set(true)
            updateStatus(status)
        } catch (error: Throwable) {
            updateStatus("OpenGL ES initialization failed: ${error.message ?: "unknown error"}")
            nativeReady.set(false)
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        if (nativeReady.get()) NativeRenderer.nativeResize(width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (nativeReady.get()) NativeRenderer.nativeRender()
    }

    override fun onDetachedFromWindow() {
        if (nativeReady.get()) {
            queueEvent {
                if (nativeReady.getAndSet(false)) NativeRenderer.nativeDestroy()
            }
        }
        super.onDetachedFromWindow()
    }

    private fun updateStatus(message: String) {
        rendererStatus = message
        post { onStatusChanged?.invoke(message) }
    }
}
