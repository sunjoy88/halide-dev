package com.cinemacamera.app

import com.cinemacamera.domain.RawSize
import com.cinemacamera.domain.SensorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpticalZoomMapperTest {

    private fun makeSensor(
        id: String,
        hidden: Boolean = false,
        focalMm: Float,
        sensorW: Float,
        sensorH: Float,
        maxDigitalZoom: Float = 4f,
        rawW: Int = 4096,
        rawH: Int = 3072,
        supportsRaw: Boolean = true,
    ) = SensorInfo(
        id = id,
        hidden = hidden,
        facing = "BACK",
        supportsRaw = supportsRaw,
        rawSizes = listOf(RawSize(rawW, rawH)),
        fpsOptions = listOf(30),
        isoMin = 100,
        isoMax = 3200,
        exposureMinNs = 100_000L,
        exposureMaxNs = 100_000_000L,
        minFocusDiopters = 10f,
        hasManualSensor = true,
        cfaPattern = 0,
        whiteLevel = 1023,
        blackLevel = 64,
        focalLengthMm = focalMm,
        sensorWidthMm = sensorW,
        sensorHeightMm = sensorH,
        minZoomRatio = 1f,
        maxDigitalZoom = maxDigitalZoom,
    )

    @Test
    fun `builds multi-lens topology with UW Main Tele and deduplicates logical parent`() {
        // Logical 0 (~24mm eq), physical Main 2 (~24mm eq), UW 3 (~14mm eq), Tele 4 (~72mm eq)
        val sensors = listOf(
            makeSensor("2", hidden = true, focalMm = 6.4f, sensorW = 9.6f, sensorH = 7.2f),
            makeSensor("0", hidden = false, focalMm = 6.4f, sensorW = 9.6f, sensorH = 7.2f),
            makeSensor("3", hidden = true, focalMm = 2.1f, sensorW = 5.12f, sensorH = 3.84f),
            makeSensor("4", hidden = true, focalMm = 14.2f, sensorW = 6.4f, sensorH = 4.8f),
        )

        val topo = OpticalZoomMapper.buildTopology(sensors, activeSensorId = "2")
        assertEquals(3, topo.stops.size)
        assertEquals("3", topo.stops[0].sensorId)
        assertEquals(0.6f, topo.stops[0].opticalZoom, 0.05f)
        assertEquals("2", topo.stops[1].sensorId)
        assertEquals(1.0f, topo.stops[1].opticalZoom, 0.05f)
        assertEquals("4", topo.stops[2].sensorId)
        assertTrue(topo.stops[2].opticalZoom >= 2.8f)

        // Resolving 0.8x selects UW with > 1.0 digital zoom
        val midUw = OpticalZoomMapper.resolveZoom(topo, 0.8f)
        assertEquals("3", midUw.targetSensorId)
        assertTrue(midUw.sensorDigitalZoom > 1.2f)

        // Resolving 1.5x selects Main with 1.5x digital zoom
        val midMain = OpticalZoomMapper.resolveZoom(topo, 1.5f)
        assertEquals("2", midMain.targetSensorId)
        assertEquals(1.5f, midMain.sensorDigitalZoom, 0.05f)

        // Resolving 4.5x selects Tele with residual digital zoom
        val farTele = OpticalZoomMapper.resolveZoom(topo, 4.5f)
        assertEquals("4", farTele.targetSensorId)
        assertTrue(farTele.sensorDigitalZoom > 1.2f)
    }

    @Test
    fun `locked sensor keeps current lens during recording and applies digital zoom`() {
        val sensors = listOf(
            makeSensor("2", focalMm = 6.4f, sensorW = 9.6f, sensorH = 7.2f),
            makeSensor("3", focalMm = 2.1f, sensorW = 5.12f, sensorH = 3.84f),
            makeSensor("4", focalMm = 14.2f, sensorW = 6.4f, sensorH = 4.8f),
        )
        val topo = OpticalZoomMapper.buildTopology(sensors, activeSensorId = "2")

        val resolved = OpticalZoomMapper.resolveZoom(topo, targetUiZoom = 3.5f, lockedSensorId = "2")
        assertEquals("2", resolved.targetSensorId)
        assertEquals(3.5f, resolved.sensorDigitalZoom, 0.01f)
    }

    @Test
    fun `logarithmic slider roundtrip preserves zoom endpoints and midpoint`() {
        val minZ = 0.6f
        val maxZ = 6.0f
        assertEquals(0f, OpticalZoomMapper.zoomToFraction(minZ, minZ, maxZ), 1e-4f)
        assertEquals(1f, OpticalZoomMapper.zoomToFraction(maxZ, minZ, maxZ), 1e-4f)
        val f = OpticalZoomMapper.zoomToFraction(2.0f, minZ, maxZ)
        val back = OpticalZoomMapper.fractionToZoom(f, minZ, maxZ)
        assertEquals(2.0f, back, 0.01f)
    }

    @Test
    fun `prefers RAW sensor over YUV duplicate at matching focal length while keeping non-RAW UW and Tele stops`() {
        val sensors = listOf(
            makeSensor("0", hidden = false, focalMm = 6.4f, sensorW = 9.6f, sensorH = 7.2f, supportsRaw = false),
            makeSensor("2", hidden = true, focalMm = 6.4f, sensorW = 9.6f, sensorH = 7.2f, supportsRaw = true),
            makeSensor("3", hidden = false, focalMm = 2.1f, sensorW = 5.12f, sensorH = 3.84f, supportsRaw = false),
            makeSensor("4", hidden = false, focalMm = 14.2f, sensorW = 6.4f, sensorH = 4.8f, supportsRaw = false),
        )

        val topo = OpticalZoomMapper.buildTopology(sensors, activeSensorId = "2")
        assertEquals(3, topo.stops.size)
        // UW (YUV) preserved
        assertEquals("3", topo.stops[0].sensorId)
        // Main deduplicated in favor of RAW physical "2" over YUV logical "0"
        assertEquals("2", topo.stops[1].sensorId)
        // Tele (YUV) preserved
        assertEquals("4", topo.stops[2].sensorId)
    }

    @Test
    fun `single rear sensor caps synthetic quick presets at 2x and never synthesizes 5x digital crop`() {
        val singleMain = listOf(
            makeSensor("0", hidden = false, focalMm = 6.2f, sensorW = 9.3f, sensorH = 7.0f, maxDigitalZoom = 10f),
        )
        val topo = OpticalZoomMapper.buildTopology(singleMain, activeSensorId = "0")
        assertEquals(listOf(1f, 2f), topo.quickMarks)
    }

    @Test
    fun `vivo triple-lens physical setup produces 15mm, 23mm, 46mm, and 100mm native optical presets`() {
        // Simulates Vivo 300FE: logical main "0" (~23mm), physical UW "2" (~15mm), physical Tele "3" (~100mm)
        val sensors = listOf(
            makeSensor("0", hidden = false, focalMm = 6.2f, sensorW = 9.3f, sensorH = 7.0f, supportsRaw = true),
            makeSensor("2", hidden = true, focalMm = 2.2f, sensorW = 5.12f, sensorH = 3.84f, supportsRaw = false),
            makeSensor("3", hidden = true, focalMm = 18.5f, sensorW = 6.4f, sensorH = 4.8f, supportsRaw = false),
        )
        val topo = OpticalZoomMapper.buildTopology(sensors, activeSensorId = "0")
        assertEquals(3, topo.stops.size)
        assertEquals(4, topo.quickMarks.size)
        assertEquals("2", topo.stops[0].sensorId)
        assertEquals("0", topo.stops[1].sensorId)
        assertEquals("3", topo.stops[2].sensorId)

        // Selecting UW (15mm) or Tele (100mm) uses 1.0x native optical resolution with zero digital crop.
        val uw = OpticalZoomMapper.resolveZoom(topo, topo.stops[0].opticalZoom)
        assertEquals("2", uw.targetSensorId)
        assertEquals(1.0f, uw.sensorDigitalZoom, 1e-3f)

        val tele = OpticalZoomMapper.resolveZoom(topo, topo.stops[2].opticalZoom)
        assertEquals("3", tele.targetSensorId)
        assertEquals(1.0f, tele.sensorDigitalZoom, 1e-3f)
    }

    @Test
    fun `logical YUV camera with sub-1x zoom range exposes hardware optical ultrawide stop`() {
        val logicalYuv = listOf(
            makeSensor("0", hidden = false, focalMm = 6.2f, sensorW = 9.3f, sensorH = 7.0f, supportsRaw = false)
                .copy(minZoomRatio = 0.6f),
        )
        val topo = OpticalZoomMapper.buildTopology(logicalYuv, activeSensorId = "0")
        assertEquals(2, topo.stops.size)
        assertEquals(0.6f, topo.stops[0].opticalZoom, 0.05f)
        val uwResolved = OpticalZoomMapper.resolveZoom(topo, 0.6f)
        assertEquals("0", uwResolved.targetSensorId)
        assertEquals(0.6f, uwResolved.sensorDigitalZoom, 0.02f)
    }
}
