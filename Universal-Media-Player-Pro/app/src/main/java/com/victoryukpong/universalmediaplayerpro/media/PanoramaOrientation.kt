package com.victoryukpong.universalmediaplayerpro.media

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * 360° view direction. Yaw turns about the world up axis, pitch about the camera's right axis,
 * and pitch stops short of the poles, so the view can never roll, flip or gimbal-lock.
 */
class PanoramaOrientation {
    var yaw = START_YAW
        private set
    var pitch = 0f
        private set
    var fovDegrees = START_FOV
        private set

    /** The picture follows the finger; speed matches the current zoom level. */
    fun drag(dx: Float, dy: Float, viewHeight: Int) {
        val radiansPerPixel = 2f * tan(Math.toRadians(fovDegrees / 2.0)).toFloat() / viewHeight.coerceAtLeast(1)
        yaw = (yaw + dx * radiansPerPixel) % (2f * PI.toFloat())
        pitch = (pitch + dy * radiansPerPixel).coerceIn(-PITCH_LIMIT, PITCH_LIMIT)
    }

    fun zoomBy(factor: Float) {
        if (factor.isFinite() && factor > 0f) fovDegrees = (fovDegrees * factor).coerceIn(28f, 110f)
    }

    fun reset() {
        yaw = START_YAW
        pitch = 0f
        fovDegrees = START_FOV
    }

    /** Unit quaternion (x, y, z, w) = yaw * pitch. */
    fun quaternion(): FloatArray {
        val sy = sin(yaw / 2f)
        val cy = cos(yaw / 2f)
        val sp = sin(pitch / 2f)
        val cp = cos(pitch / 2f)
        return floatArrayOf(cy * sp, sy * cp, -sy * sp, cy * cp)
    }

    companion object {
        const val PITCH_LIMIT = 1.54f
        const val START_FOV = 75f
        val START_YAW = (-PI / 2.0).toFloat() // faces the centre of the picture
    }
}
