package com.victoryukpong.universalmediaplayerpro.graphics

import android.content.Context
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class ReplayGlSurfaceView(context: Context, attrs: AttributeSet? = null) : GLSurfaceView(context, attrs), GLSurfaceView.Renderer {
    private val nativeReady = AtomicBoolean(false)
    @Volatile var rendererStatus: String = NativeRenderer.loadError ?: "Waiting for OpenGL context"
        private set

    init {
        setEGLContextClientVersion(3)
        setRenderer(this)
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = false
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        if (NativeRenderer.loadError != null) {
            rendererStatus = "Native renderer unavailable: " + NativeRenderer.loadError
            nativeReady.set(false)
            return
        }
        try {
            rendererStatus = NativeRenderer.nativeCreate()
            nativeReady.set(true)
        } catch (error: Throwable) {
            rendererStatus = "OpenGL initialization failed: " + (error.message ?: "unknown error")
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
}
