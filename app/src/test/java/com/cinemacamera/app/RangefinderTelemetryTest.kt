package com.cinemacamera.app

import com.cinemacamera.app.ui.formatShutterSpeed
import com.cinemacamera.domain.LiveExposureReadout
import com.cinemacamera.domain.RawSize
import com.cinemacamera.domain.ScopeConfig
import com.cinemacamera.domain.SensorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RangefinderTelemetryTest {

    @Test
    fun `formatShutterSpeed formats sub-second fractions and long exposures cleanly`() {
        assertEquals("", formatShutterSpeed(0L))
        assertEquals("1/250s", formatShutterSpeed(4_000_000L))
        assertEquals("1/48s", formatShutterSpeed(20_833_333L))
        assertEquals("0.50s", formatShutterSpeed(500_000_000L))
        assertEquals("1.2\"", formatShutterSpeed(1_200_000_000L))
    }

    @Test
    fun `still scope defaults keep WFM hidden cleanly unless toggled`() {
        val defaultScopes = ScopeConfig()
        assertFalse(defaultScopes.waveform)
    }

    @Test
    fun `sensor info and live exposure retain hardware defaults safely`() {
        val sensor = SensorInfo(
            id = "2",
            hidden = true,
            facing = "BACK",
            rawSizes = listOf(RawSize(4096, 3072)),
            fpsOptions = listOf(24, 30),
            isoMin = 50,
            isoMax = 3200,
            exposureMinNs = 100_000L,
            exposureMaxNs = 1_000_000_000L,
            minFocusDiopters = 10f,
            hasManualSensor = true,
            cfaPattern = 0,
            whiteLevel = 1023,
            blackLevel = 64,
            aperture = 1.8f,
        )
        assertEquals(1.8f, sensor.aperture, 1e-4f)
        val live = LiveExposureReadout(shutterNs = 4_000_000L, iso = 200)
        assertEquals(4_000_000L, live.shutterNs)
        assertEquals(200, live.iso)
    }
}
