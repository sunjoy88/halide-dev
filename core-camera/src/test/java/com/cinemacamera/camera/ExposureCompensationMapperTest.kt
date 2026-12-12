package com.cinemacamera.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExposureCompensationMapperTest {

    @Test
    fun `converts continuous EV to hardware Camera2 compensation step index`() {
        // Common Android 1/6 EV step with range [-12..+12]
        assertEquals(-6, ExposureCompensationMapper.evToAeIndex(-1.0f, 1, 6, -12, 12))
        assertEquals(0, ExposureCompensationMapper.evToAeIndex(0.0f, 1, 6, -12, 12))
        assertEquals(9, ExposureCompensationMapper.evToAeIndex(1.5f, 1, 6, -12, 12))
        // Clamped when requested EV exceeds device HAL range [-6..+6] at 1/3 EV step
        assertEquals(-6, ExposureCompensationMapper.evToAeIndex(-3.0f, 1, 3, -6, 6))
        assertEquals(0, ExposureCompensationMapper.evToAeIndex(1.0f, 0, 1, -6, 6))
    }

    @Test
    fun `vertical upward drag increases EV and clamps inside range`() {
        val up = ExposureCompensationMapper.applyVerticalDragEv(
            currentEv = 0f,
            dragDeltaY = -120f,
            dragSpanPx = 480f,
        )
        assertEquals(1.0f, up, 0.01f)

        val down = ExposureCompensationMapper.applyVerticalDragEv(
            currentEv = up,
            dragDeltaY = 240f,
            dragSpanPx = 480f,
        )
        assertEquals(-1.0f, down, 0.01f)

        val maxed = ExposureCompensationMapper.applyVerticalDragEv(
            currentEv = 1.8f,
            dragDeltaY = -500f,
            dragSpanPx = 480f,
        )
        assertTrue(maxed <= ExposureCompensationMapper.MAX_EV)
    }
}
