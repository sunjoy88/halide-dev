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

    private fun runHighlightPipeline(
        idt: FloatArray,
        rawRgb: FloatArray,
        effGain: FloatArray,
        clipNorm: FloatArray = floatArrayOf(1f, 1f, 1f),
    ): FloatArray {
        val rec = ColorMatrices.reconstructHighlights(rawRgb, effGain, clipNorm)
        val mapped = ColorMatrices.multiply3x3Vec(idt, rec).map { it.coerceAtLeast(0f) }.toFloatArray()
        return ColorMatrices.suppressHighlightMagenta(mapped, rawRgb, effGain, clipNorm)
    }

    @Test
    fun reconstructHighlights_eliminatesDaylightGreenClipPurpleCast() {
        val idt = ColorMatrices.buildSrgbIdtMatrix(sampleXyzToCamD65, 21)
        val daylightWb = floatArrayOf(2.1f, 1.0f, 1.8f)

        // +1.5 EV overexposed neutral sky (green clips first while R/B remain unclipped)
        val rawPartial = floatArrayOf(1.45f / 2.1f, 1.0f, 1.45f / 1.8f)
        val recPartial = runHighlightPipeline(idt, rawPartial, daylightWb)
        assertEquals(recPartial[0], recPartial[1], 0.02f)
        assertEquals(recPartial[2], recPartial[1], 0.02f)

        // +3.0 EV heavily clipped neutral sky (all 3 channels hit sensor rail)
        val rawFull = floatArrayOf(1.0f, 1.0f, 1.0f)
        val recFull = runHighlightPipeline(idt, rawFull, daylightWb)
        assertEquals(recFull[0], recFull[1], 1e-3f)
        assertEquals(recFull[2], recFull[1], 1e-3f)
    }

    @Test
    fun reconstructHighlights_eliminatesLowerHardwareClipCeilingAndCmosSoftKnee() {
        val idt = ColorMatrices.buildSrgbIdtMatrix(sampleXyzToCamD65, 21)
        val daylightWb = floatArrayOf(2.1f, 1.0f, 1.8f)

        // Detected lower hardware clip ceilings (0.88, 0.75, and 10-bit-in-12-bit 0.25)
        for (ceil in floatArrayOf(0.88f, 0.75f, 0.25f)) {
            val raw = floatArrayOf(ceil, ceil, ceil)
            val clipNorm = floatArrayOf(ceil, ceil, ceil)
            val out = runHighlightPipeline(idt, raw, daylightWb, clipNorm)
            assertEquals("Expected neutral R=G at detected ceil=$ceil", out[0], out[1], 1e-3f)
            assertEquals("Expected neutral B=G at detected ceil=$ceil", out[2], out[1], 1e-3f)
        }

        // Undetected lower clip ceiling at 0.78 (clipNorm still 1.0): Layer 2 suppresses magenta
        val undetectedRaw = floatArrayOf(0.78f, 0.78f, 0.78f)
        val undetectedOut = runHighlightPipeline(idt, undetectedRaw, daylightWb)
        val undetectedMag = (minOf(undetectedOut[0], undetectedOut[2]) - undetectedOut[1]) /
            maxOf(undetectedOut[0], undetectedOut[1], undetectedOut[2], 1e-4f)
        assertTrue("Expected near-zero magenta on undetected 0.78 clip, got $undetectedMag", undetectedMag < 0.02f)

        // CMOS analog soft knee where green bends smoothly to 0.78 while R/B keep rising
        val softKneeRaw = floatArrayOf(1.25f / 2.1f, 0.78f, 1.25f / 1.8f)
        val softKneeOut = runHighlightPipeline(idt, softKneeRaw, daylightWb)
        val softKneeMag = (minOf(softKneeOut[0], softKneeOut[2]) - softKneeOut[1]) /
            maxOf(softKneeOut[0], softKneeOut[1], softKneeOut[2], 1e-4f)
        assertTrue("Expected near-zero magenta on CMOS soft knee, got $softKneeMag", softKneeMag < 0.03f)
    }

    @Test
    fun reconstructHighlights_eliminatesTungstenAndShadingCornerPurpleCast() {
        val idt = ColorMatrices.buildSrgbIdtMatrix(sampleXyzToCamD65, 21)

        // Tungsten lighting: both R & G clip before B
        val tungstenWb = floatArrayOf(1.25f, 1.0f, 3.10f)
        val rawTwoClip = floatArrayOf(1.0f, 1.0f, 1.60f / 3.10f)
        val recTwoClip = runHighlightPipeline(idt, rawTwoClip, tungstenWb)
        assertEquals(recTwoClip[0], recTwoClip[1], 0.02f)
        assertEquals(recTwoClip[2], recTwoClip[1], 0.02f)

        // Lens shading corner amplification combined with sensor clipping
        val cornerEffGain = floatArrayOf(2.1f * 1.7f, 1.0f * 1.4f, 1.8f * 1.8f)
        val recCorner = runHighlightPipeline(idt, floatArrayOf(1.0f, 1.0f, 1.0f), cornerEffGain)
        assertEquals(recCorner[0], recCorner[1], 1e-3f)
        assertEquals(recCorner[2], recCorner[1], 1e-3f)
    }

    @Test
    fun reconstructHighlights_keepsOverexposedWarmLampsAndBlueSkiesFreeOfPurple() {
        val idt = ColorMatrices.buildSrgbIdtMatrix(sampleXyzToCamD65, 21)
        val wb = floatArrayOf(2.1f, 1.0f, 1.8f)

        // Overexposed warm sunset lamp (R & G clipped, B lower -> should stay warm/white, never pink)
        val lampOut = runHighlightPipeline(idt, floatArrayOf(1.0f, 1.0f, 0.55f), wb)
        assertTrue("Warm lamp should stay warm (R >= B)", lampOut[0] >= lampOut[2] - 0.01f)
        assertTrue("Warm lamp should not turn magenta (G >= min(R,B))", lampOut[1] >= minOf(lampOut[0], lampOut[2]) - 0.02f)

        // Overexposed bright blue sky (G & B clipped, R lower -> should stay cool blue/white, never violet)
        val skyOut = runHighlightPipeline(idt, floatArrayOf(0.55f, 1.0f, 1.0f), wb)
        assertTrue("Blue sky should stay blue (B >= R)", skyOut[2] >= skyOut[0] - 0.01f)
        assertTrue("Blue sky should not turn violet (G >= min(R,B))", skyOut[1] >= minOf(skyOut[0], skyOut[2]) - 0.02f)
    }

    @Test
    fun reconstructHighlights_preservesMidtonesAndSaturatedColors() {
        val idt = ColorMatrices.buildSrgbIdtMatrix(sampleXyzToCamD65, 21)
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

        // True magenta neon with unclipped green (relG = 0.50 <= 0.55) must remain strongly magenta
        val neonRaw = floatArrayOf(0.90f, 0.50f, 0.90f)
        val neonOut = runHighlightPipeline(idt, neonRaw, wb)
        assertTrue("True magenta neon should keep R > G", neonOut[0] > neonOut[1] * 2.0f)
        assertTrue("True magenta neon should keep B > G", neonOut[2] > neonOut[1] * 1.8f)

        // Vivid magenta flower in sunlight must remain untouched by both layers
        val flowerRaw = floatArrayOf(0.55f, 0.15f, 0.50f)
        val flowerOut = runHighlightPipeline(idt, flowerRaw, wb)
        val flowerDirect = ColorMatrices.multiply3x3Vec(
            idt,
            floatArrayOf(flowerRaw[0] * wb[0], flowerRaw[1] * wb[1], flowerRaw[2] * wb[2]),
        ).map { it.coerceAtLeast(0f) }.toFloatArray()
        assertEquals(flowerDirect[0], flowerOut[0], 1e-5f)
        assertEquals(flowerDirect[1], flowerOut[1], 1e-5f)
        assertEquals(flowerDirect[2], flowerOut[2], 1e-5f)
    }

    @Test
    fun reconstructHighlights_isMonotonicAndNeutralAcrossOverexposureRamp() {
        val idt = ColorMatrices.buildSrgbIdtMatrix(sampleXyzToCamD65, 21)
        val wb = floatArrayOf(2.2f, 1.0f, 1.9f)
        var prevLuma = -1f
        for (step in 0..80) {
            val l = step * 0.05f // 0.0 .. 4.0 linear exposure
            val raw = floatArrayOf(
                (l / wb[0]).coerceAtMost(1f),
                (l / wb[1]).coerceAtMost(1f),
                (l / wb[2]).coerceAtMost(1f),
            )
            val rec = runHighlightPipeline(idt, raw, wb)
            val magentaBias = minOf(rec[0], rec[2]) - rec[1]
            assertTrue("Expected zero magenta spike at l=$l, got $magentaBias", magentaBias < 0.03f)
            val luma = 0.2126f * rec[0] + 0.7152f * rec[1] + 0.0722f * rec[2]
            assertTrue("Expected monotonic luminance at l=$l ($luma < $prevLuma)", luma + 1e-3f >= prevLuma)
            prevLuma = luma
        }
    }
}
