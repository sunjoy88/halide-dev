package com.cinemacamera.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CaptureGeometryTest {

    @Test
    fun `back camera output rotation matches physical orientation in all four directions`() {
        // Typical back camera SENSOR_ORIENTATION = 90
        assertEquals(90, CaptureGeometry.computeOutputRotationDegrees(90, false, 0, 0))     // Portrait upright
        assertEquals(0, CaptureGeometry.computeOutputRotationDegrees(90, false, 270, 90))   // Normal landscape (top left)
        assertEquals(180, CaptureGeometry.computeOutputRotationDegrees(90, false, 90, 270)) // Reverse landscape (top right)
        assertEquals(270, CaptureGeometry.computeOutputRotationDegrees(90, false, 180, 180)) // Upside-down portrait
    }

    @Test
    fun `back camera preserves physical landscape orientation even when auto-rotate is off`() {
        // Display stays ROTATION_0 (portrait lock), phone physically rotated left to landscape (270)
        assertEquals(0, CaptureGeometry.computeOutputRotationDegrees(90, false, 270, 0))
        // Display stays ROTATION_0, phone physically rotated right to reverse landscape (90)
        assertEquals(180, CaptureGeometry.computeOutputRotationDegrees(90, false, 90, 0))
    }

    @Test
    fun `output rotation falls back to display rotation before first accelerometer event`() {
        assertEquals(90, CaptureGeometry.computeOutputRotationDegrees(90, false, null, 0))    // Portrait
        assertEquals(0, CaptureGeometry.computeOutputRotationDegrees(90, false, null, 90))    // Normal landscape
        assertEquals(180, CaptureGeometry.computeOutputRotationDegrees(90, false, null, 270)) // Reverse landscape
        assertEquals(270, CaptureGeometry.computeOutputRotationDegrees(90, false, null, 180)) // Upside-down portrait
    }

    @Test
    fun `front camera output rotation handles portrait and landscape`() {
        // Typical front camera SENSOR_ORIENTATION = 270
        assertEquals(270, CaptureGeometry.computeOutputRotationDegrees(270, true, 0, 0))     // Portrait upright
        assertEquals(0, CaptureGeometry.computeOutputRotationDegrees(270, true, 270, 90))    // Normal landscape
        assertEquals(180, CaptureGeometry.computeOutputRotationDegrees(270, true, 90, 270))  // Reverse landscape
        assertEquals(90, CaptureGeometry.computeOutputRotationDegrees(270, true, 180, 180))  // Upside-down portrait
        assertEquals(270, CaptureGeometry.computeOutputRotationDegrees(270, true, null, 0))  // Fallback portrait
    }

    @Test
    fun `rotation degrees map to standard TIFF Orientation tag values`() {
        assertEquals(1, CaptureGeometry.rotationDegreesToTiffOrientation(0))
        assertEquals(6, CaptureGeometry.rotationDegreesToTiffOrientation(90))
        assertEquals(3, CaptureGeometry.rotationDegreesToTiffOrientation(180))
        assertEquals(8, CaptureGeometry.rotationDegreesToTiffOrientation(270))
    }

    @Test
    fun `cropped video encoder dimensions match selected aspect ratios with 16px alignment`() {
        // Full 4096x3072 sensor (4:3)
        val full = CaptureGeometry.computeCroppedDimensions(4096, 3072, 0f, align = 16)
        assertEquals(CaptureGeometry.Dimensions(4096, 3072), full)

        val r16x9 = CaptureGeometry.computeCroppedDimensions(4096, 3072, 16f / 9f, align = 16)
        assertEquals(CaptureGeometry.Dimensions(4096, 2304), r16x9)
        assertEquals(0, r16x9.width % 16)
        assertEquals(0, r16x9.height % 16)

        val half16x9 = CaptureGeometry.computeCroppedDimensions(2048, 1536, 16f / 9f, align = 16)
        assertEquals(CaptureGeometry.Dimensions(2048, 1152), half16x9)

        val sq = CaptureGeometry.computeCroppedDimensions(4096, 3072, 1f, align = 16)
        assertEquals(CaptureGeometry.Dimensions(3072, 3072), sq)

        val scope = CaptureGeometry.computeCroppedDimensions(4096, 3072, 2.39f, align = 16)
        assertEquals(4096, scope.width)
        assertEquals(0, scope.height % 16)
        assertTrue(abs(scope.width.toFloat() / scope.height - 2.39f) < 0.03f)

        val xpan = CaptureGeometry.computeCroppedDimensions(4096, 3072, 65f / 24f, align = 16)
        assertEquals(4096, xpan.width)
        assertEquals(0, xpan.height % 16)
        assertTrue(abs(xpan.width.toFloat() / xpan.height - (65f / 24f)) < 0.03f)
    }

    @Test
    fun `preview frame aspect respects portrait and landscape orientation`() {
        // Portrait (previewRotDeg = 90) on 4096x3072 sensor
        assertEquals(3f / 4f, CaptureGeometry.computePreviewFrameAspect(4096, 3072, 0f, 90), 0.005f)
        assertEquals(9f / 16f, CaptureGeometry.computePreviewFrameAspect(4096, 3072, 16f / 9f, 90), 0.005f)
        assertEquals(1f, CaptureGeometry.computePreviewFrameAspect(4096, 3072, 1f, 90), 0.005f)
        assertEquals(2f / 3f, CaptureGeometry.computePreviewFrameAspect(4096, 3072, 3f / 2f, 90), 0.005f)

        // Landscape (previewRotDeg = 0) on 4096x3072 sensor
        assertEquals(4f / 3f, CaptureGeometry.computePreviewFrameAspect(4096, 3072, 0f, 0), 0.005f)
        assertEquals(16f / 9f, CaptureGeometry.computePreviewFrameAspect(4096, 3072, 16f / 9f, 0), 0.005f)
        assertEquals(1f, CaptureGeometry.computePreviewFrameAspect(4096, 3072, 1f, 0), 0.005f)
        assertEquals(2.39f, CaptureGeometry.computePreviewFrameAspect(4096, 3072, 2.39f, 0), 0.01f)
    }

    @Test
    fun `tap focus maps center and edges accurately on cropped portrait viewfinder`() {
        // 16:9 crop in portrait on 4096x3072 -> sensor crop y in [0.125, 0.875], x in [0, 1]
        val center = TapFocusMapper.surfaceTapToSensorNormalized(
            tapNormX = 0.5f,
            tapNormY = 0.5f,
            surfaceW = 1080,
            surfaceH = 1920,
            rawW = 4096,
            rawH = 3072,
            previewRotDeg = 90,
            digitalZoomRatio = 1f,
            cropAspect = 16f / 9f,
        )
        assertEquals(0.5f, center.u, 0.01f)
        assertEquals(0.5f, center.v, 0.01f)

        // Left edge of 9:16 portrait preview (ux = 0) maps to sensor y = 1 - 0.125 = 0.875
        val leftEdge = TapFocusMapper.surfaceTapToSensorNormalized(
            tapNormX = 0f,
            tapNormY = 0.5f,
            surfaceW = 1080,
            surfaceH = 1920,
            rawW = 4096,
            rawH = 3072,
            previewRotDeg = 90,
            digitalZoomRatio = 1f,
            cropAspect = 16f / 9f,
        )
        assertEquals(0.5f, leftEdge.u, 0.01f)
        assertEquals(0.875f, leftEdge.v, 0.01f)
    }
}
