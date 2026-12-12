package com.cinemacamera.camera

import kotlin.math.max
import kotlin.math.min

/**
 * Exact screen-tap -> GL preview -> sensor active-array coordinate mapper.
 * Matches `GlDebayer::drawPreview` letterboxing and vertex shader `uRotDeg` /
 * `uTexRange` transform 1:1 so tap-to-focus lands accurately on portrait,
 * landscape, rotated, or digitally zoomed previews.
 */
object TapFocusMapper {

    data class ViewportRect(val x: Float, val y: Float, val width: Float, val height: Float)
    data class NormalizedPoint(val u: Float, val v: Float)
    data class IntRect(val left: Int, val top: Int, val right: Int, val bottom: Int)

    fun computePreviewViewport(
        surfaceW: Int,
        surfaceH: Int,
        rawW: Int,
        rawH: Int,
        previewRotDeg: Int,
    ): ViewportRect {
        if (surfaceW <= 0 || surfaceH <= 0 || rawW <= 0 || rawH <= 0) {
            return ViewportRect(0f, 0f, max(surfaceW, 1).toFloat(), max(surfaceH, 1).toFloat())
        }
        val rot = ((previewRotDeg % 360) + 360) % 360
        val effW = if (rot == 90 || rot == 270) rawH.toFloat() else rawW.toFloat()
        val effH = if (rot == 90 || rot == 270) rawW.toFloat() else rawH.toFloat()
        val frameAspect = effW / max(effH, 1f)
        val surfAspect = surfaceW.toFloat() / surfaceH.toFloat()

        var vw = surfaceW.toFloat()
        var vh = surfaceH.toFloat()
        var vx = 0f
        var vy = 0f
        if (surfAspect > frameAspect) {
            vw = surfaceH * frameAspect
            vx = (surfaceW - vw) * 0.5f
        } else {
            vh = surfaceW / frameAspect
            vy = (surfaceH - vh) * 0.5f
        }
        return ViewportRect(vx, vy, max(vw, 1f), max(vh, 1f))
    }

    fun surfaceTapToSensorNormalized(
        tapNormX: Float,
        tapNormY: Float,
        surfaceW: Int,
        surfaceH: Int,
        rawW: Int,
        rawH: Int,
        previewRotDeg: Int,
        digitalZoomRatio: Float,
    ): NormalizedPoint {
        val vp = computePreviewViewport(surfaceW, surfaceH, rawW, rawH, previewRotDeg)
        val px = tapNormX.coerceIn(0f, 1f) * max(surfaceW, 1)
        val py = tapNormY.coerceIn(0f, 1f) * max(surfaceH, 1)
        val ux = ((px - vp.x) / vp.width).coerceIn(0f, 1f)
        val uy = ((py - vp.y) / vp.height).coerceIn(0f, 1f)

        val z = digitalZoomRatio.coerceAtLeast(1f)
        val halfSpan = 0.5f / z
        val xMin = 0.5f - halfSpan
        val yMin = 0.5f - halfSpan
        val zU = (xMin + ux / z).coerceIn(0f, 1f)
        val zV = (yMin + uy / z).coerceIn(0f, 1f)

        val rot = ((previewRotDeg % 360) + 360) % 360
        return when (rot) {
            90 -> NormalizedPoint(zV, 1f - zU)
            180 -> NormalizedPoint(1f - zU, 1f - zV)
            270 -> NormalizedPoint(1f - zV, zU)
            else -> NormalizedPoint(zU, zV)
        }
    }

    fun sensorNormalizedToMeteringBox(
        sensorNorm: NormalizedPoint,
        activeLeft: Int,
        activeTop: Int,
        activeRight: Int,
        activeBottom: Int,
        boxFraction: Float = 0.12f,
    ): IntRect {
        val w = max(activeRight - activeLeft, 64)
        val h = max(activeBottom - activeTop, 64)
        val halfBox = max(32, (min(w, h) * boxFraction * 0.5f).toInt())
        val cx = activeLeft + (sensorNorm.u.coerceIn(0f, 1f) * w).toInt()
        val cy = activeTop + (sensorNorm.v.coerceIn(0f, 1f) * h).toInt()

        val clampedLeft = (cx - halfBox).coerceIn(activeLeft, max(activeLeft, activeRight - halfBox * 2))
        val clampedTop = (cy - halfBox).coerceIn(activeTop, max(activeTop, activeBottom - halfBox * 2))
        val clampedRight = min(activeRight, clampedLeft + halfBox * 2)
        val clampedBottom = min(activeBottom, clampedTop + halfBox * 2)
        return IntRect(clampedLeft, clampedTop, clampedRight, clampedBottom)
    }
}
