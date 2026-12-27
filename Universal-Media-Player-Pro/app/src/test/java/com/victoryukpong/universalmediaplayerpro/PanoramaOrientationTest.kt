package com.victoryukpong.universalmediaplayerpro

import com.victoryukpong.universalmediaplayerpro.media.PanoramaOrientation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class PanoramaOrientationTest {
    @Test
    fun pitchStaysShortOfThePolesAndQuaternionStaysUnit() {
        val view = PanoramaOrientation()
        repeat(5000) { view.drag(37f, 500f, 1000) }
        assertTrue(abs(view.pitch) <= PanoramaOrientation.PITCH_LIMIT)
        val q = view.quaternion()
        assertEquals(1f, sqrt(q.map { it * it }.sum()), 1e-4f)
        // No roll: the camera's right axis stays horizontal (y of rotated +X).
        assertEquals(0f, 2f * (q[0] * q[1] + q[3] * q[2]), 1e-4f)
    }

    @Test
    fun zoomIsBoundedAndResetRestores() {
        val view = PanoramaOrientation()
        view.zoomBy(100f)
        assertEquals(110f, view.fovDegrees, 0f)
        view.zoomBy(0.001f)
        assertEquals(28f, view.fovDegrees, 0f)
        view.reset()
        assertEquals(PanoramaOrientation.START_FOV, view.fovDegrees, 0f)
        assertEquals(PanoramaOrientation.START_YAW, view.yaw, 0f)
    }
}
