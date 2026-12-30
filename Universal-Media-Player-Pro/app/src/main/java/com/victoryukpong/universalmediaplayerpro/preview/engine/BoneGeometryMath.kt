package com.victoryukpong.universalmediaplayerpro.preview.engine

import kotlin.math.hypot

/** Projected 2D screen point with normalized depth for visibility checks. */
data class ScreenPoint(val x: Float, val y: Float, val zNdc: Float, val visible: Boolean)

/** Minimalist joint marker for thin-line or bendy bone overlays. */
data class BoneJoint2D(val x: Float, val y: Float, val radiusPx: Float)

/** A single smooth rounded-square section along a curved bendy bone span. */
data class BendyBoneSection2D(
    val cx: Float,
    val cy: Float,
    val angleDeg: Float,
    val widthPx: Float,
    val heightPx: Float,
    val cornerRadiusPx: Float,
    val depthShade: Float
)

/** Projected bone span between parent and child joint, with optional curve hint neighbors. */
data class BoneSpan2D(
    val parent: ScreenPoint,
    val child: ScreenPoint,
    val hintBefore: ScreenPoint? = null,
    val hintAfter: ScreenPoint? = null
)

/**
 * Pure math helpers for sleek bone presentation:
 * 1. Thin hairline borderline bones (NOT bulky/square octahedral shapes).
 * 2. Smooth rounded-square sectioned bendy bones curving smoothly across joint hints.
 */
object BoneGeometryMath {
    /**
     * Projects a world-space point (x, y, z) through column-major 4x4 [view] and [proj] matrices.
     * Supports both OpenGL (-1..1) and Filament clip spaces safely.
     */
    fun projectWorldPoint(
        wx: Double,
        wy: Double,
        wz: Double,
        view: DoubleArray,
        proj: DoubleArray,
        viewportWidth: Float,
        viewportHeight: Float
    ): ScreenPoint {
        if (view.size < 16 || proj.size < 16 || viewportWidth <= 0f || viewportHeight <= 0f) {
            return ScreenPoint(0f, 0f, 2f, false)
        }
        val vx = view[0] * wx + view[4] * wy + view[8] * wz + view[12]
        val vy = view[1] * wx + view[5] * wy + view[9] * wz + view[13]
        val vz = view[2] * wx + view[6] * wy + view[10] * wz + view[14]
        val vw = view[3] * wx + view[7] * wy + view[11] * wz + view[15]

        val cx = proj[0] * vx + proj[4] * vy + proj[8] * vz + proj[12] * vw
        val cy = proj[1] * vx + proj[5] * vy + proj[9] * vz + proj[13] * vw
        val cz = proj[2] * vx + proj[6] * vy + proj[10] * vz + proj[14] * vw
        val cw = proj[3] * vx + proj[7] * vy + proj[11] * vz + proj[15] * vw

        if (cw <= 1e-6) return ScreenPoint(0f, 0f, 2f, false)
        val nx = (cx / cw).toFloat()
        val ny = (cy / cw).toFloat()
        val nz = (cz / cw).toFloat()
        val sx = (nx * 0.5f + 0.5f) * viewportWidth
        val sy = (0.5f - ny * 0.5f) * viewportHeight
        val visible = nz >= -1.0f && nz <= 1.0f &&
            sx >= -viewportWidth && sx <= viewportWidth * 2f &&
            sy >= -viewportHeight && sy <= viewportHeight * 2f
        return ScreenPoint(sx, sy, nz, visible)
    }

    /** Evaluates a uniform Catmull-Rom spline in 2D for smooth bone curvature across joint hints. */
    fun catmullRom2D(
        p0x: Float, p0y: Float,
        p1x: Float, p1y: Float,
        p2x: Float, p2y: Float,
        p3x: Float, p3y: Float,
        t: Float
    ): Pair<Float, Float> {
        val t2 = t * t
        val t3 = t2 * t
        val x = 0.5f * (
            (2f * p1x) +
                (-p0x + p2x) * t +
                (2f * p0x - 5f * p1x + 4f * p2x - p3x) * t2 +
                (-p0x + 3f * p1x - 3f * p2x + p3x) * t3
            )
        val y = 0.5f * (
            (2f * p1y) +
                (-p0y + p2y) * t +
                (2f * p0y - 5f * p1y + 4f * p2y - p3y) * t2 +
                (-p0y + 3f * p1y - 3f * p2y + p3y) * t3
            )
        return x to y
    }

    /**
     * Builds smooth rounded-square bendy bone sections along a Catmull-Rom curve from [span].parent
     * to [span].child, bending smoothly toward [span].hintBefore and [span].hintAfter.
     */
    fun buildBendySections(
        span: BoneSpan2D,
        segmentCount: Int = 6,
        thicknessScale: Float = 0.085f,
        maxThicknessPx: Float = 13f,
        minThicknessPx: Float = 3.2f
    ): List<BendyBoneSection2D> {
        val p1 = span.parent
        val p2 = span.child
        if (!p1.visible || !p2.visible) return emptyList()
        val totalLen = hypot(p2.x - p1.x, p2.y - p1.y)
        if (totalLen < 2.0f) return emptyList()

        val p0x = span.hintBefore?.takeIf { it.visible }?.x ?: (p1.x - (p2.x - p1.x))
        val p0y = span.hintBefore?.takeIf { it.visible }?.y ?: (p1.y - (p2.y - p1.y))
        val p3x = span.hintAfter?.takeIf { it.visible }?.x ?: (p2.x + (p2.x - p1.x))
        val p3y = span.hintAfter?.takeIf { it.visible }?.y ?: (p2.y + (p2.y - p1.y))

        val n = segmentCount.coerceIn(2, 16)
        val baseThick = (totalLen * thicknessScale).coerceIn(minThicknessPx, maxThicknessPx)
        val out = ArrayList<BendyBoneSection2D>(n)
        for (i in 0 until n) {
            val t0 = i.toFloat() / n.toFloat()
            val t1 = (i + 1).toFloat() / n.toFloat()
            val tm = (t0 + t1) * 0.5f
            val (ax, ay) = catmullRom2D(p0x, p0y, p1.x, p1.y, p2.x, p2.y, p3x, p3y, t0)
            val (bx, by) = catmullRom2D(p0x, p0y, p1.x, p1.y, p2.x, p2.y, p3x, p3y, t1)
            val (mx, my) = catmullRom2D(p0x, p0y, p1.x, p1.y, p2.x, p2.y, p3x, p3y, tm)
            val dx = bx - ax
            val dy = by - ay
            val segLen = hypot(dx, dy).coerceAtLeast(1.0f)
            val angleDeg = Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())).toFloat()
            // Subtle organic taper: slightly fuller near the middle of each bendy bone span.
            val taper = 0.72f + 0.36f * kotlin.math.sin(tm * Math.PI).toFloat()
            val heightPx = (baseThick * taper).coerceAtLeast(minThicknessPx * 0.8f)
            val widthPx = (segLen * 1.04f).coerceAtLeast(heightPx * 0.85f)
            val corner = (heightPx * 0.34f).coerceAtLeast(1.2f)
            val shade = 0.75f + 0.25f * (1f - kotlin.math.abs(tm - 0.5f) * 1.4f).coerceIn(0f, 1f)
            out.add(
                BendyBoneSection2D(
                    cx = mx,
                    cy = my,
                    angleDeg = angleDeg,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    cornerRadiusPx = corner,
                    depthShade = shade
                )
            )
        }
        return out
    }
}
