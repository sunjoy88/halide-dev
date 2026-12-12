package com.cinemacamera.app

import com.cinemacamera.domain.FilmBadge
import com.cinemacamera.domain.FilmStock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FilmPreviewRendererTest {

    private fun testStock(
        mono: Boolean = false,
        monoR: Float = 0f,
        monoG: Float = 0f,
        monoB: Float = 0f,
    ) = FilmStock(
        index = 0,
        key = "teststock",
        brand = "Halide",
        name = "Test",
        fullName = "Halide Test",
        process = "C-41",
        kind = "Color",
        group = if (mono) "B&W" else "COLOUR",
        desc = "Test",
        boxIso = 400,
        balanceKelvin = 5500,
        slide = false,
        ev = 0f,
        halation = 0f,
        halThr = 0.97f,
        halTintR = 1f,
        halTintG = 0.28f,
        halTintB = 0.06f,
        grain = 0f,
        grainSize = 1f,
        mono = mono,
        monoMixR = monoR,
        monoMixG = monoG,
        monoMixB = monoB,
        source = "test",
        state = "ok",
        lookHash = 0L,
        lutFile = "luts/LOOK00.LUT",
        badge = FilmBadge("#111111", "#222222", "#333333", "#FFFFFF", "#333333", "400"),
    )

    @Test
    fun `lut processor applies channel transform accurately to sample pixels`() {
        val n = FilmCatalogParser.LUT_GRID_SIZE
        val lut = ByteArray(n * n * n * 3)
        // Build a warm-tinted / red-boosted, blue-attenuated 3D LUT indexed by ((b*N+g)*N+r)*3
        for (b in 0 until n) {
            for (g in 0 until n) {
                for (r in 0 until n) {
                    val idx = ((b * n + g) * n + r) * 3
                    lut[idx] = ((r * 255) / (n - 1)).coerceIn(0, 255).toByte()
                    lut[idx + 1] = ((g * 210) / (n - 1)).coerceIn(0, 255).toByte()
                    lut[idx + 2] = ((b * 120) / (n - 1)).coerceIn(0, 255).toByte()
                }
            }
        }
        val neutralGray = (0xFF shl 24) or (180 shl 16) or (180 shl 8) or 180
        val out = FilmLutCpuProcessor.applyFilmLook(intArrayOf(neutralGray), lut, testStock())
        val rOut = (out[0] ushr 16) and 0xFF
        val gOut = (out[0] ushr 8) and 0xFF
        val bOut = out[0] and 0xFF
        assertTrue("Expected warm red > green ($rOut > $gOut)", rOut > gOut)
        assertTrue("Expected green > blue ($gOut > $bOut)", gOut > bOut)
    }

    @Test
    fun `monochrome mix produces equalized RGB channels without color cast`() {
        val redPixel = (0xFF shl 24) or (220 shl 16) or (40 shl 8) or 40
        val monoStock = testStock(mono = true, monoR = 0.299f, monoG = 0.587f, monoB = 0.114f)
        val out = FilmLutCpuProcessor.applyFilmLook(intArrayOf(redPixel), null, monoStock)
        val rOut = (out[0] ushr 16) and 0xFF
        val gOut = (out[0] ushr 8) and 0xFF
        val bOut = out[0] and 0xFF
        assertEquals(rOut, gOut)
        assertEquals(gOut, bOut)
    }
}
