package com.cinemacamera.app

import com.cinemacamera.domain.FilmBadge
import com.cinemacamera.domain.FilmStock
import com.cinemacamera.domain.WatermarkSettings
import com.cinemacamera.domain.WatermarkTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatermarkFormatterTest {

    private fun sampleStock(): FilmStock = FilmStock(
        index = 0,
        key = "portra400",
        brand = "Kodak",
        name = "Portra 400",
        fullName = "Kodak Portra 400",
        process = "C-41",
        kind = "Color Negative",
        group = "COLOUR",
        desc = "Balanced daylight portrait negative",
        boxIso = 400,
        balanceKelvin = 5500,
        slide = false,
        ev = 0.2f,
        halation = 0.25f,
        halThr = 0.97f,
        halTintR = 1f,
        halTintG = 0.28f,
        halTintB = 0.06f,
        grain = 0.014f,
        grainSize = 0.95f,
        mono = false,
        monoMixR = 0f,
        monoMixG = 0f,
        monoMixB = 0f,
        source = "builtin",
        state = "ready",
        lookHash = 0L,
        lutFile = "luts/LOOK00.LUT",
        badge = FilmBadge(
            bgHex = "#E9B44C",
            bandHex = "#1A1B1E",
            accentHex = "#D64933",
            textHex = "#1A1B1E",
            numHex = "#FFFFFF",
            numText = "400",
        ),
    )

    @Test
    fun defaultWatermarkSettingsEnableFilmStockAndTelemetry() {
        val defaults = WatermarkSettings()
        assertFalse(defaults.enabled)
        assertTrue(defaults.showFilmStock)
        assertTrue(defaults.showTelemetry)
        assertFalse(defaults.showCustomSignature)
        assertEquals("", defaults.customSignature)
        assertEquals(WatermarkTheme.LIGHT, defaults.theme)
    }

    @Test
    fun lightAndDarkWatermarkPalettesHaveHighContrast() {
        val light = WatermarkFormatter.paletteFor(WatermarkTheme.LIGHT)
        val dark = WatermarkFormatter.paletteFor(WatermarkTheme.DARK)

        assertFalse(light.isDark)
        assertTrue(light.bgR > 235 && light.bgG > 235 && light.bgB > 235)
        assertTrue(light.inkPrimaryR < 40 && light.inkPrimaryG < 40 && light.inkPrimaryB < 40)

        assertTrue(dark.isDark)
        assertTrue(dark.bgR < 30 && dark.bgG < 30 && dark.bgB < 35)
        assertTrue(dark.inkPrimaryR > 210 && dark.inkPrimaryG > 210 && dark.inkPrimaryB > 200)
        assertTrue(dark.accentR > 220 && dark.accentG > 140)
    }

    @Test
    fun parsesExifRationalsAndDecimals() {
        assertEquals(6.86, WatermarkFormatter.parseRationalOrDouble("686/100")!!, 1e-4)
        assertEquals(1.8, WatermarkFormatter.parseRationalOrDouble("1.8")!!, 1e-4)
        assertEquals(400.0, WatermarkFormatter.parseRationalOrDouble("400, 400")!!, 1e-4)
        assertNull(WatermarkFormatter.parseRationalOrDouble("100/0"))
        assertNull(WatermarkFormatter.parseRationalOrDouble(" "))
        assertNull(WatermarkFormatter.parseRationalOrDouble(null))
    }

    @Test
    fun formatsShutterSpeedsCleanly() {
        assertEquals("1/125s", WatermarkFormatter.formatShutter(1.0 / 125.0))
        assertEquals("1/2000s", WatermarkFormatter.formatShutter(0.0005))
        assertEquals("0.5s", WatermarkFormatter.formatShutter(0.5))
        assertEquals("2s", WatermarkFormatter.formatShutter(2.0))
        assertEquals("1.5s", WatermarkFormatter.formatShutter(1.5))
        assertEquals("15s", WatermarkFormatter.formatShutter(15.0))
        assertNull(WatermarkFormatter.formatShutter(0.0))
        assertNull(WatermarkFormatter.formatShutter(-0.01))
    }

    @Test
    fun formatsFullAndPartialTelemetryLines() {
        val full = WatermarkPhotoMetadata(
            iso = 400,
            apertureF = 1.8f,
            exposureTimeSec = 1.0 / 250.0,
            stockKey = "portra400",
            stockName = "Kodak Portra 400",
            stock = sampleStock(),
        )
        assertEquals("ISO 400 · f/1.8 · 1/250s", WatermarkFormatter.formatTelemetryLine(full))

        val partial = WatermarkPhotoMetadata(
            iso = 800,
            apertureF = null,
            exposureTimeSec = 1.0 / 60.0,
        )
        assertEquals("ISO 800 · 1/60s", WatermarkFormatter.formatTelemetryLine(partial))

        val empty = WatermarkPhotoMetadata(iso = 0, apertureF = 0f, exposureTimeSec = 0.0)
        assertEquals("", WatermarkFormatter.formatTelemetryLine(empty))
    }

    @Test
    fun formatsFilmLabelsAndCanisterDrum() {
        val stock = sampleStock()
        assertEquals("KODAK PORTRA 400", WatermarkFormatter.formatFilmDisplayName(stock, "Portra"))
        assertEquals("C-41 · ISO 400 · 35MM", WatermarkFormatter.formatFilmSubline(stock))
        val (brand, shortName, iso) = WatermarkFormatter.formatCanisterDrumLabels(stock, "Portra")
        assertEquals("KODAK", brand)
        assertEquals("PORTRA 400", shortName)
        assertEquals("400", iso)
    }

    @Test
    fun stripHeightStaysCompactAcrossAspectRatios() {
        val landscape = WatermarkFormatter.computeStripHeight(4000, 3000)
        val portrait = WatermarkFormatter.computeStripHeight(3000, 4000)
        val xpan = WatermarkFormatter.computeStripHeight(4000, 1477)
        val small = WatermarkFormatter.computeStripHeight(400, 300)

        assertTrue(landscape in 300..360)
        assertTrue(portrait in 300..360)
        assertTrue(xpan in 140..200)
        assertTrue(small >= 64)
    }
}
