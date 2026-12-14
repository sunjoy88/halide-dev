package com.cinemacamera.app

import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DarkroomMediaModelTest {

    @Test
    fun `formats capture dates in uppercase darkroom monospace style`() {
        val ts = Instant.parse("2026-12-13T11:14:00Z").toEpochMilli()
        assertEquals("DEC 13 · 11:14", DarkroomFormatters.formatCaptureDate(ts, ZoneOffset.UTC))
    }

    @Test
    fun `formats short and long video durations cleanly`() {
        assertEquals("0:00", DarkroomFormatters.formatDurationShort(0L))
        assertEquals("0:09", DarkroomFormatters.formatDurationShort(9_400L))
        assertEquals("0:14", DarkroomFormatters.formatDurationShort(14_000L))
        assertEquals("1:05", DarkroomFormatters.formatDurationShort(65_000L))
        assertEquals("1:02:03", DarkroomFormatters.formatDurationShort(3_723_000L))
    }

    @Test
    fun `formats frame counter and resolution accurately`() {
        assertEquals("FRAME 01 / 09", DarkroomFormatters.formatFrameCounter(0, 9))
        assertEquals("FRAME 03 / 09", DarkroomFormatters.formatFrameCounter(2, 9))
        assertEquals("FRAME 005 / 120", DarkroomFormatters.formatFrameCounter(4, 120))
        assertEquals("4096×3072", DarkroomFormatters.formatResolution(4096, 3072))
        assertEquals("—", DarkroomFormatters.formatResolution(0, 0))
    }

    @Test
    fun `formats shutter speeds and translucent overlay telemetry lines`() {
        assertEquals("1/250s", DarkroomFormatters.formatShutter(1.0 / 250.0))
        assertEquals("1/48s", DarkroomFormatters.formatShutter(1.0 / 48.0))
        assertEquals("0.5s", DarkroomFormatters.formatShutter(0.5))
        assertEquals("2s", DarkroomFormatters.formatShutter(2.0))
        assertNull(DarkroomFormatters.formatShutter(0.0))

        val stillLine = DarkroomFormatters.formatTelemetryLine(
            dateLabel = "DEC 13 · 11:14",
            telemetry = DarkroomTelemetry(iso = 400, shutterSeconds = 1.0 / 250.0, apertureF = 1.8),
            isVideo = false,
        )
        assertEquals("DEC 13 · 11:14  ·  ISO 400  ·  1/250s  ·  f/1.8", stillLine)

        val videoLine = DarkroomFormatters.formatTelemetryLine(
            dateLabel = "DEC 13 · 10:42",
            telemetry = DarkroomTelemetry(iso = 800, shutterSeconds = 1.0 / 48.0, fps = 24),
            isVideo = true,
        )
        assertEquals("DEC 13 · 10:42  ·  24 FPS  ·  ISO 800  ·  1/48s", videoLine)
    }

    @Test
    fun `parses enriched and legacy video sidecars accurately`() {
        val enrichedJson = """
            {
              "roll": "A001",
              "scene": "01",
              "take": 2,
              "createdAt": "2026-12-13T10:42:00Z",
              "fps": 24,
              "resolution": "3840x2160",
              "logProfile": "CINE_FLAT",
              "stockKey": "cinestill_800t",
              "stockName": "CineStill 800T",
              "bakeFilmInVideo": true,
              "durationMs": 14200,
              "frameCount": 340,
              "imuSampleCount": 4800,
              "camera": {
                "focalLengthMm": 24.0,
                "iso": 800,
                "shutterS": 0.0208333
              }
            }
        """.trimIndent()

        val meta = DarkroomFormatters.parseVideoSidecar(enrichedJson)
        assertEquals("cinestill_800t", meta.stockKey)
        assertEquals("CineStill 800T", meta.stockName)
        assertEquals(true, meta.bakeFilmInVideo)
        assertEquals(3840, meta.width)
        assertEquals(2160, meta.height)
        assertEquals(24, meta.fps)
        assertEquals(14200L, meta.durationMs)
        assertEquals(340, meta.frameCount)
        assertEquals(4800L, meta.imuSamples)
        assertEquals(800, meta.iso)
        assertEquals("1/48s", DarkroomFormatters.formatShutter(meta.shutterSeconds))
        assertEquals("LOG MP4", DarkroomFormatters.formatVideoFormatLabel(DarkroomMediaKind.VIDEO_MP4, meta.logProfile, meta.bakeFilmInVideo))

        // Legacy sidecar without stock fields falls back cleanly to log profile label
        val legacy = DarkroomFormatters.parseVideoSidecar("""{"logProfile":"ACES_CCT","frames":120}""")
        assertNull(legacy.stockName)
        assertEquals(120, legacy.frameCount)
        assertEquals("ACES CCT", DarkroomFormatters.formatLogProfileFallback(legacy.logProfile, isCinemaDng = true))
        assertEquals("CDNG", DarkroomFormatters.formatVideoFormatLabel(DarkroomMediaKind.VIDEO_CDNG, legacy.logProfile, null))
    }

    @Test
    fun `merges photos, mp4 clips, and cinemadng takes newest first`() {
        val photo = DarkroomMediaItem(
            id = "photo_1",
            kind = DarkroomMediaKind.PHOTO,
            timestampMs = 1_000L,
            stockName = "Kodak Portra 400",
            stockKey = "portra_400",
            displayName = "p1.jpg",
            width = 4096,
            height = 3072,
            formatLabel = "DNG",
        )
        val mp4 = DarkroomMediaItem(
            id = "mp4_1",
            kind = DarkroomMediaKind.VIDEO_MP4,
            timestampMs = 3_000L,
            stockName = "CineStill 800T",
            stockKey = "cinestill_800t",
            displayName = "v1.mp4",
            width = 3840,
            height = 2160,
            formatLabel = "LOG MP4",
            durationMs = 14_000L,
        )
        val cdng = DarkroomMediaItem(
            id = "cdng_1",
            kind = DarkroomMediaKind.VIDEO_CDNG,
            timestampMs = 2_000L,
            stockName = "ACES CCT",
            stockKey = "",
            displayName = "A001_S01_T01",
            width = 4032,
            height = 2268,
            formatLabel = "CDNG",
            durationMs = 8_000L,
        )

        val merged = DarkroomFormatters.mergeAndSortMedia(listOf(photo), listOf(mp4), listOf(cdng))
        assertEquals(listOf("mp4_1", "cdng_1", "photo_1"), merged.map { it.id })
    }
}
