package com.cinemacamera.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TapFocusMapperTest {

    @Test
    fun `portrait 90deg rotation maps top-center screen tap to sensor left edge center`() {
        // Portrait SurfaceView 1080x2400 with 4096x3072 RAW buffer rotated 90deg -> effective 3072x4096 (3:4)
        // Frame height = 1080 / 0.75 = 1440 centered vertically: y in [480..1920]
        val vp = TapFocusMapper.computePreviewViewport(1080, 2400, 4096, 3072, 90)
        assertEquals(0f, vp.x, 0.5f)
        assertEquals(480f, vp.y, 1.0f)
        assertEquals(1080f, vp.width, 0.5f)
        assertEquals(1440f, vp.height, 1.0f)

        // Tap at top of preview frame (y = 480 / 2400 = 0.2f), x center (0.5f)
        val p = TapFocusMapper.surfaceTapToSensorNormalized(
            tapNormX = 0.5f,
            tapNormY = 0.2f,
            surfaceW = 1080,
            surfaceH = 2400,
            rawW = 4096,
            rawH = 3072,
            previewRotDeg = 90,
            digitalZoomRatio = 1f,
        )
        assertEquals(0f, p.u, 0.01f)
        assertEquals(0.5f, p.v, 0.01f)
    }

    @Test
    fun `digital zoom narrows mapped sensor region toward center`() {
        val p1 = TapFocusMapper.surfaceTapToSensorNormalized(
            tapNormX = 0f,
            tapNormY = 0.5f,
            surfaceW = 1600,
            surfaceH = 1200,
            rawW = 4096,
            rawH = 3072,
            previewRotDeg = 0,
            digitalZoomRatio = 2f,
        )
        // At 2x digital zoom, extreme left screen edge maps to u = 0.25 of full sensor
        assertEquals(0.25f, p1.u, 0.01f)
        assertEquals(0.5f, p1.v, 0.01f)
    }

    @Test
    fun `metering box clamps cleanly within sensor active array bounds`() {
        val corner = TapFocusMapper.sensorNormalizedToMeteringBox(
            sensorNorm = TapFocusMapper.NormalizedPoint(0.99f, 0.01f),
            activeLeft = 0,
            activeTop = 0,
            activeRight = 4096,
            activeBottom = 3072,
        )
        assertTrue(corner.left >= 0)
        assertTrue(corner.top >= 0)
        assertTrue(corner.right <= 4096)
        assertTrue(corner.bottom <= 3072)
        assertTrue(corner.right > corner.left)
        assertTrue(corner.bottom > corner.top)
    }
}
