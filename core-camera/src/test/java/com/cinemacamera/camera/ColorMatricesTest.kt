package com.cinemacamera.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorMatricesTest {

    // Representative D65 smartphone XYZ -> Camera RGB matrix (normalized around D65)
    private val sampleXyzToCamD65 = floatArrayOf(
        1.10f, -0.35f, -0.10f,
        -0.30f, 1.35f, 0.05f,
        0.02f, -0.18f, 1.12f,
    )

    @Test
    fun buildSrgbIdtMatrix_preservesNeutralWhitePoint() {
        val m = ColorMatrices.buildSrgbIdtMatrix(sampleXyzToCamD65, null)
        assertEquals(9, m.size)
        // Row sums equal 1.0 -> camera neutral (1,1,1) maps cleanly to D65 linear sRGB (1,1,1)
        val out = ColorMatrices.multiply3x3Vec(m, floatArrayOf(1f, 1f, 1f))
        assertEquals(1f, out[0], 1e-4f)
        assertEquals(1f, out[1], 1e-4f)
        assertEquals(1f, out[2], 1e-4f)
    }

    @Test
    fun buildIdtMatrix_acesAp1_preservesNeutralWhitePoint() {
        val m = ColorMatrices.buildIdtMatrix(sampleXyzToCamD65, 21) // D65 illuminant code
        val out = ColorMatrices.multiply3x3Vec(m, floatArrayOf(1f, 1f, 1f))
        assertEquals(1f, out[0], 1e-4f)
        assertEquals(1f, out[1], 1e-4f)
        assertEquals(1f, out[2], 1e-4f)
    }

    @Test
    fun buildSrgbIdtMatrix_producesFinitePositiveDiagonal() {
        val m = ColorMatrices.buildSrgbIdtMatrix(sampleXyzToCamD65, 17) // Standard illuminant A
        assertTrue(m.all { it.isFinite() })
        // Diagonal entries should remain strongly positive
        assertTrue(m[0] > 0.5f)
        assertTrue(m[4] > 0.5f)
        assertTrue(m[8] > 0.5f)
    }

    @Test
    fun warmthGainBias_neutralAndClamped() {
        val neutral = ColorMatrices.warmthGainBias(0f)
        assertEquals(1f, neutral[0], 1e-5f)
        assertEquals(1f, neutral[1], 1e-5f)
        assertEquals(1f, neutral[2], 1e-5f)

        val warm = ColorMatrices.warmthGainBias(0.5f)
        assertTrue(warm[0] > 1f)
        assertEquals(1f, warm[1], 1e-5f)
        assertTrue(warm[2] < 1f)

        val cool = ColorMatrices.warmthGainBias(-0.5f)
        assertTrue(cool[0] < 1f)
        assertEquals(1f, cool[1], 1e-5f)
        assertTrue(cool[2] > 1f)
    }

    @Test
    fun reconstructHighlights_eliminatesDaylightGreenClipPurpleCast() {
        val idt = ColorMatrices.buildSrgbIdtMatrix(sampleXyzToCamD65, 21)
        val daylightWb = floatArrayOf(2.1f, 1.0f, 1.8f)

        // +1.5 EV overexposed neutral sky (green clips first while R/B remain unclipped)
        val rawPartial = floatArrayOf(1.45f / 2.1f, 1.0f, 1.45f / 1.8f)
        val recPartial = ColorMatrices.multiply3x3Vec(idt, ColorMatrices.reconstructHighlights(rawPartial, daylightWb))
        assertEquals(recPartial[0], recPartial[1], 1e-3f)
        assertEquals(recPartial[2], recPartial[1], 1e-3f)

        // +3.0 EV heavily clipped neutral sky (all 3 channels hit sensor rail)
        val rawFull = floatArrayOf(1.0f, 1.0f, 1.0f)
        val recFull = ColorMatrices.multiply3x3Vec(idt, ColorMatrices.reconstructHighlights(rawFull, daylightWb))
        assertEquals(recFull[0], recFull[1], 1e-3f)
        assertEquals(recFull[2], recFull[1], 1e-3f)
    }

    @Test
    fun reconstructHighlights_eliminatesTungstenAndShadingCornerPurpleCast() {
        val idt = ColorMatrices.buildSrgbIdtMatrix(sampleXyzToCamD65, 21)

        // Tungsten lighting: both R & G clip before B
        val tungstenWb = floatArrayOf(1.25f, 1.0f, 2.65f)
        val rawTwoClip = floatArrayOf(1.0f, 1.0f, 1.60f / 2.65f)
        val recTwoClip = ColorMatrices.multiply3x3Vec(idt, ColorMatrices.reconstructHighlights(rawTwoClip, tungstenWb))
        assertEquals(recTwoClip[0], recTwoClip[1], 1e-3f)
        assertEquals(recTwoClip[2], recTwoClip[1], 1e-3f)

        // Lens shading corner amplification combined with sensor clipping
        val cornerEffGain = floatArrayOf(2.1f * 1.7f, 1.0f * 1.4f, 1.8f * 1.8f)
        val recCorner = ColorMatrices.multiply3x3Vec(
            idt,
            ColorMatrices.reconstructHighlights(floatArrayOf(1.0f, 1.0f, 1.0f), cornerEffGain),
        )
        assertEquals(recCorner[0], recCorner[1], 1e-3f)
        assertEquals(recCorner[2], recCorner[1], 1e-3f)
    }

    @Test
    fun reconstructHighlights_preservesMidtonesAndSaturatedColors() {
        val wb = floatArrayOf(2.1f, 1.0f, 1.8f)

        // Well-exposed skin tone (unclipped) must be completely untouched
        val skinRaw = floatArrayOf(0.45f / 2.1f, 0.30f, 0.22f / 1.8f)
        val skinOut = ColorMatrices.reconstructHighlights(skinRaw, wb)
        assertEquals(0.45f, skinOut[0], 1e-5f)
        assertEquals(0.30f, skinOut[1], 1e-5f)
        assertEquals(0.22f, skinOut[2], 1e-5f)

        // Bright red neon (only R clipped, G/B low) must keep saturated red
        val redOut = ColorMatrices.reconstructHighlights(floatArrayOf(1.0f, 0.20f, 0.15f / 1.8f), wb)
        assertEquals(2.1f, redOut[0], 1e-5f)
        assertEquals(0.20f, redOut[1], 1e-5f)
        assertEquals(0.15f, redOut[2], 1e-5f)

        // True magenta neon with unclipped green must remain magenta
        val magOut = ColorMatrices.reconstructHighlights(floatArrayOf(0.90f, 0.50f, 0.90f), wb)
        assertEquals(0.90f * 2.1f, magOut[0], 1e-5f)
        assertEquals(0.50f, magOut[1], 1e-5f)
        assertEquals(0.90f * 1.8f, magOut[2], 1e-5f)
    }

    @Test
    fun reconstructHighlights_isMonotonicAndNeutralAcrossOverexposureRamp() {
        val wb = floatArrayOf(2.2f, 1.0f, 1.9f)
        var prevLuma = -1f
        for (step in 0..80) {
            val l = step * 0.05f // 0.0 .. 4.0 linear exposure
            val raw = floatArrayOf(
                (l / wb[0]).coerceAtMost(1f),
                (l / wb[1]).coerceAtMost(1f),
                (l / wb[2]).coerceAtMost(1f),
            )
            val rec = ColorMatrices.reconstructHighlights(raw, wb)
            val magentaBias = 0.5f * (rec[0] + rec[2]) - rec[1]
            assertTrue("Expected zero magenta spike at l=$l, got $magentaBias", kotlin.math.abs(magentaBias) < 0.05f)
            val luma = 0.2126f * rec[0] + 0.7152f * rec[1] + 0.0722f * rec[2]
            assertTrue("Expected monotonic luminance at l=$l ($luma < $prevLuma)", luma + 1e-4f >= prevLuma)
            prevLuma = luma
        }
    }
}
