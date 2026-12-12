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

    @Test
    fun `live film EV offset preserves calibrated stock base EV and applies new user push`() {
        // Stock base EV = +0.30, initial FilmLookParams built with pushEv = +0.50 -> evOffset = +0.80
        // Live drag updates user pushEv to -1.25 -> effective EV must be +0.30 - 1.25 = -0.95
        val updated = ExposureCompensationMapper.effectiveFilmEvOffset(
            paramsEvOffset = 0.80f,
            paramsAppliedPushEv = 0.50f,
            livePushEv = -1.25f,
        )
        assertEquals(-0.95f, updated, 0.001f)

        // Clamps extreme pushEv requests inside [-2.0..+2.0] while keeping stock base EV intact
        val clampedHigh = ExposureCompensationMapper.effectiveFilmEvOffset(
            paramsEvOffset = -0.20f,
            paramsAppliedPushEv = 0.0f,
            livePushEv = 4.0f,
        )
        assertEquals(1.80f, clampedHigh, 0.001f)
    }

    @Test
    fun `auto key runs only when both film auto key and Camera2 auto exposure are enabled`() {
        assertTrue(ExposureCompensationMapper.effectiveAutoKeyEnabled(lookAutoKeyEnabled = true, autoExposure = true))
        assertEquals(false, ExposureCompensationMapper.effectiveAutoKeyEnabled(lookAutoKeyEnabled = true, autoExposure = false))
        assertEquals(false, ExposureCompensationMapper.effectiveAutoKeyEnabled(lookAutoKeyEnabled = false, autoExposure = true))
    }

    @Test
    fun `noise reduction levels are monotonic from zero to full strength`() {
        val levels = com.cinemacamera.domain.NoiseReductionLevel.entries
        assertEquals(0f, com.cinemacamera.domain.NoiseReductionLevel.OFF.strength, 0.0001f)
        assertEquals(1f, com.cinemacamera.domain.NoiseReductionLevel.HIGH.strength, 0.0001f)
        for (i in 1 until levels.size) {
            assertTrue(levels[i].strength > levels[i - 1].strength)
        }
    }
}
