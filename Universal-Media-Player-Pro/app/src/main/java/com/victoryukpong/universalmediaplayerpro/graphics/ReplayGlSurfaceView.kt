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
        setBackgroundColor(android.graphics.Color.BLACK)
        holder.setFormat(android.graphics.PixelFormat.OPAQUE)
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 0, 16, 0)
        setRenderer(this)
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                multiTouch = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multiTouch = true
                lastX = event.x
                lastY = event.y
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastX
                val dy = event.y - lastY
                lastX = event.x
                lastY = event.y
                if (nativeReady.get() && !scaleDetector.isInProgress) {
                    if (multiTouch || event.pointerCount >= 2) {
                        queueEvent { NativeRenderer.nativePan(dx, dy) }
                    } else {
                        queueEvent { NativeRenderer.nativeOrbit(dx * 0.008f, dy * 0.008f) }
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                multiTouch = false
            }
        }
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
