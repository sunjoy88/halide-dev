package com.cinemacamera.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilmCatalogTest {

    private fun resolveAssetsFilmsDir(): File {
        val candidates = listOf(
            File("src/main/assets/films"),
            File("app/src/main/assets/films"),
        )
        return candidates.firstOrNull { File(it, "catalog.json").exists() }
            ?: error("Could not locate assets/films/catalog.json from ${File(".").absolutePath}")
    }

    @Test
    fun catalogHas70VerifiedStocksAndValidFol1Luts() {
        val filmsDir = resolveAssetsFilmsDir()
        val catalogFile = File(filmsDir, "catalog.json")
        val stocks = FilmCatalogParser.parseCatalogJson(catalogFile.readText())

        assertEquals(70, stocks.size)
        assertEquals(70, stocks.map { it.key }.toSet().size)
        assertEquals((0..69).toList(), stocks.map { it.index })

        for (stock in stocks) {
            val lutFile = File(filmsDir, stock.lutFile)
            assertTrue("Missing LUT ${lutFile.path}", lutFile.exists())
            val bytes = lutFile.readBytes()
            assertEquals(FilmCatalogParser.EXPECTED_LUT_FILE_BYTES, bytes.size)

            val payload = FilmCatalogParser.extractLutPayload(bytes, stock.lookHash)
            assertNotNull("Invalid FOL1 header/hash for ${stock.key}", payload)
            assertEquals(FilmCatalogParser.LUT_PAYLOAD_BYTES, payload!!.size)
        }
    }

    @Test
    fun aerochromeLutShiftsFoliageToCrimsonAndPreservesNeutrals() {
        val filmsDir = resolveAssetsFilmsDir()
        val stocks = FilmCatalogParser.parseCatalogJson(File(filmsDir, "catalog.json").readText())
        val aero = stocks.firstOrNull { it.key == "aerochrome" }
        assertNotNull("Missing aerochrome stock in catalog.json", aero)
        assertEquals("SLIDE", aero!!.group)
        assertEquals("E-6", aero.process)
        assertEquals(400, aero.boxIso)

        val payload = FilmCatalogParser.extractLutPayload(
            File(filmsDir, aero.lutFile).readBytes(),
            aero.lookHash,
        )!!

        fun cineon(x: Double): Double =
            ((685.0 + 300.0 * kotlin.math.log10(0.9892 * x.coerceAtLeast(0.0) + 0.0108)) / 1023.0)
                .coerceIn(0.0, 1.0)

        fun sampleNearest(lr: Double, lg: Double, lb: Double): Triple<Int, Int, Int> {
            val ri = (cineon(lr) * 32.0 + 0.5).toInt().coerceIn(0, 32)
            val gi = (cineon(lg) * 32.0 + 0.5).toInt().coerceIn(0, 32)
            val bi = (cineon(lb) * 32.0 + 0.5).toInt().coerceIn(0, 32)
            val idx = ((bi * 33 + gi) * 33 + ri) * 3
            return Triple(
                payload[idx].toInt() and 0xFF,
                payload[idx + 1].toInt() and 0xFF,
                payload[idx + 2].toInt() and 0xFF,
            )
        }

        // Healthy green foliage -> luminous infrared crimson (R dominates G and B)
        val (fr, fg, fb) = sampleNearest(0.06, 0.28, 0.05)
        assertTrue("Expected green foliage to shift crimson, got ($fr, $fg, $fb)", fr > fg + 70 && fr > fb + 50)

        // Saturated red -> golden amber / yellow-ochre (Red -> Green dye layer shift)
        val (rr, rg, rb) = sampleNearest(0.45, 0.04, 0.04)
        assertTrue("Expected red to shift golden-amber, got ($rr, $rg, $rb)", rr > 140 && rg > 90 && rg > rb + 50)

        // Mid-grey neutral -> remains clean neutral (channels within narrow E-6 cast tolerance)
        val (nr, ng, nb) = sampleNearest(0.18, 0.18, 0.18)
        val spread = maxOf(nr, ng, nb) - minOf(nr, ng, nb)
        assertTrue("Expected neutral mid-grey to remain balanced, got ($nr, $ng, $nb)", spread <= 12)
    }

    @Test
    fun lomochrome92LutHasWarmOliveShadowsCoolDaylightHighlightsAndLowLightVibrance() {
        val filmsDir = resolveAssetsFilmsDir()
        val stocks = FilmCatalogParser.parseCatalogJson(File(filmsDir, "catalog.json").readText())
        val lomo = stocks.firstOrNull { it.key == "lomochrome92" }
        assertNotNull("Missing lomochrome92 stock in catalog.json", lomo)
        assertEquals("COLOUR", lomo!!.group)
        assertEquals("C-41", lomo.process)
        assertEquals(400, lomo.boxIso)
        assertTrue("Expected noticeable 400-ISO grain for Color '92", lomo.grain >= 0.024f)

        val payload = FilmCatalogParser.extractLutPayload(
            File(filmsDir, lomo.lutFile).readBytes(),
            lomo.lookHash,
        )!!

        fun cineon(x: Double): Double =
            ((685.0 + 300.0 * kotlin.math.log10(0.9892 * x.coerceAtLeast(0.0) + 0.0108)) / 1023.0)
                .coerceIn(0.0, 1.0)

        fun sampleNearest(lr: Double, lg: Double, lb: Double): Triple<Int, Int, Int> {
            val ri = (cineon(lr) * 32.0 + 0.5).toInt().coerceIn(0, 32)
            val gi = (cineon(lg) * 32.0 + 0.5).toInt().coerceIn(0, 32)
            val bi = (cineon(lb) * 32.0 + 0.5).toInt().coerceIn(0, 32)
            val idx = ((bi * 33 + gi) * 33 + ri) * 3
            return Triple(
                payload[idx].toInt() and 0xFF,
                payload[idx + 1].toInt() and 0xFF,
                payload[idx + 2].toInt() and 0xFF,
            )
        }

        // Deep shadows -> warm olive-yellow crossover (blue channel suppressed vs R and G)
        val (sr, sg, sb) = sampleNearest(0.04, 0.04, 0.04)
        assertTrue("Expected warm olive shadows (R,G > B), got ($sr, $sg, $sb)", sr > sb + 5 && sg > sb + 8)

        // Bright daylight neutrals -> cool slate-blue / cyan undertone (B > G > R)
        val (hr, hg, hb) = sampleNearest(0.50, 0.50, 0.50)
        assertTrue("Expected cool daylight highlights (B > G > R), got ($hr, $hg, $hb)", hb > hg && hg > hr)

        // Low-light warm red/orange -> retains vibrant color separation
        val (dr, dg, db) = sampleNearest(0.16, 0.04, 0.02)
        assertTrue("Expected rich low-light red/orange vibrance, got ($dr, $dg, $db)", dr > dg + 60 && dr > db + 90)
    }

    @Test
    fun extractLutPayload_rejectsCorruptMagicOrMismatchedHash() {
        val dummy = ByteArray(FilmCatalogParser.EXPECTED_LUT_FILE_BYTES)
        dummy[0] = 'X'.code.toByte()
        assertNull(FilmCatalogParser.extractLutPayload(dummy, null))

        dummy[0] = 'F'.code.toByte()
        dummy[1] = 'O'.code.toByte()
        dummy[2] = 'L'.code.toByte()
        dummy[3] = '1'.code.toByte()
        // Hash bytes are 0, so passing non-zero expected hash rejects cleanly
        assertNull(FilmCatalogParser.extractLutPayload(dummy, 0x12345678L))
    }

    @Test
    fun thirdPartyLicenseFilesExistAlongsideAssets() {
        val filmsDir = resolveAssetsFilmsDir()
        listOf(
            "THIRD_PARTY.md",
            "SPEKTRAFILM_LICENSE.txt",
            "SPEKTRAFILM_CHANGELOG.txt",
            "BARLOW_OFL.txt",
        ).forEach { name ->
            val f = File(filmsDir, name)
            assertTrue("Missing attribution/license file ${f.path}", f.exists() && f.length() > 100)
        }
    }
}
