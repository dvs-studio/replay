package com.dvstudio.replay.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Centered-by-default ImageView supporting smooth pinch-to-zoom, pan, double-tap zoom, and 90° rotation.
 */
class ZoomableImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatImageView(context, attrs, defStyleAttr) {

    private val drawMatrix = Matrix()
    private val matrixValues = FloatArray(9)

    private var baseScale = 1f
    private var currentZoom = 1f
    private val minZoom = 1f
    private val maxZoom = 8f
    private var rotationDegrees = 0f

    private var sourceWidth = 0
    private var sourceHeight = 0

    var onZoomChanged: ((Float) -> Unit)? = null
    var onSingleTap: (() -> Unit)? = null

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val factor = detector.scaleFactor
                if (factor.isNaN() || factor <= 0f) return false
                val targetZoom = (currentZoom * factor).coerceIn(minZoom, maxZoom)
                val delta = targetZoom / currentZoom
                currentZoom = targetZoom
                drawMatrix.postScale(delta, delta, detector.focusX, detector.focusY)
                constrainTranslation()
                imageMatrix = drawMatrix
                onZoomChanged?.invoke(currentZoom)
                return true
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onSingleTap?.invoke()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (currentZoom > 1.25f) {
                    resetFit()
                } else {
                    val target = 2.75f
                    val delta = target / currentZoom
                    currentZoom = target
                    drawMatrix.postScale(delta, delta, e.x, e.y)
                    constrainTranslation()
                    imageMatrix = drawMatrix
                    onZoomChanged?.invoke(currentZoom)
                }
                return true
            }

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float
            ): Boolean {
                if (currentZoom <= 1.02f) return false
                drawMatrix.postTranslate(-distanceX, -distanceY)
                constrainTranslation()
                imageMatrix = drawMatrix
                return true
            }
        }
    )

    init {
        scaleType = ScaleType.MATRIX
        isClickable = true
    }

    fun setImageBitmapCentered(bitmap: Bitmap?) {
        super.setImageBitmap(bitmap)
        if (bitmap != null) {
            sourceWidth = bitmap.width
            sourceHeight = bitmap.height
            rotationDegrees = 0f
            post { resetFit() }
        } else {
            sourceWidth = 0
            sourceHeight = 0
            drawMatrix.reset()
            imageMatrix = drawMatrix
        }
    }

    fun rotate90Clockwise() {
        rotationDegrees = (rotationDegrees + 90f) % 360f
        resetFit()
    }

    fun currentZoomPercent(): Int = (currentZoom * 100f).toInt()

    fun resetFit() {
        val vw = width.toFloat()
        val vh = height.toFloat()
        val bw = sourceWidth.toFloat()
        val bh = sourceHeight.toFloat()
        if (vw <= 0f || vh <= 0f || bw <= 0f || bh <= 0f) return

        val rotated = (rotationDegrees.toInt() % 180) != 0
        val effW = if (rotated) bh else bw
        val effH = if (rotated) bw else bh

        baseScale = min(vw / effW, vh / effH)
        currentZoom = 1f

        drawMatrix.reset()
        drawMatrix.postTranslate(-bw / 2f, -bh / 2f)
        if (rotationDegrees != 0f) {
            drawMatrix.postRotate(rotationDegrees)
        }
        drawMatrix.postScale(baseScale, baseScale)
        drawMatrix.postTranslate(vw / 2f, vh / 2f)
        imageMatrix = drawMatrix
        onZoomChanged?.invoke(currentZoom)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (sourceWidth > 0 && sourceHeight > 0) {
            resetFit()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val handledScale = scaleDetector.onTouchEvent(event)
        val handledGesture = gestureDetector.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            constrainTranslation()
            imageMatrix = drawMatrix
        }
        return handledScale || handledGesture || super.onTouchEvent(event)
    }

    private fun constrainTranslation() {
        val vw = width.toFloat()
        val vh = height.toFloat()
        if (vw <= 0f || vh <= 0f || sourceWidth <= 0 || sourceHeight <= 0) return

        val rotated = (rotationDegrees.toInt() % 180) != 0
        val effW = (if (rotated) sourceHeight else sourceWidth) * baseScale * currentZoom
        val effH = (if (rotated) sourceWidth else sourceHeight) * baseScale * currentZoom

        drawMatrix.getValues(matrixValues)
        val curBounds = android.graphics.RectF(0f, 0f, sourceWidth.toFloat(), sourceHeight.toFloat())
        drawMatrix.mapRect(curBounds)

        var dx = 0f
        var dy = 0f
        if (effW <= vw) {
            dx = vw / 2f - curBounds.centerX()
        } else {
            if (curBounds.left > 0f) dx = -curBounds.left
            else if (curBounds.right < vw) dx = vw - curBounds.right
        }
        if (effH <= vh) {
            dy = vh / 2f - curBounds.centerY()
        } else {
            if (curBounds.top > 0f) dy = -curBounds.top
            else if (curBounds.bottom < vh) dy = vh - curBounds.bottom
        }
        if (abs(dx) > 0.5f || abs(dy) > 0.5f) {
            drawMatrix.postTranslate(max(-vw * 2f, min(vw * 2f, dx)), max(-vh * 2f, min(vh * 2f, dy)))
        }
    }
}
