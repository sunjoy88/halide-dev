package com.cinemacamera.app

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaDngExporterTest {

    @Test
    fun `nests under CinemaDNG unless tree already targets CinemaDNG`() {
        assertTrue(CinemaDngExporter.shouldNestUnderCinemaDng("primary:DCIM"))
        assertTrue(CinemaDngExporter.shouldNestUnderCinemaDng("primary:DCIM/Halide"))
        assertTrue(CinemaDngExporter.shouldNestUnderCinemaDng("primary:DCIM/Halide/"))
        assertTrue(CinemaDngExporter.shouldNestUnderCinemaDng("primary:Movies"))
        assertFalse(CinemaDngExporter.shouldNestUnderCinemaDng("primary:CinemaDNG"))
        assertFalse(CinemaDngExporter.shouldNestUnderCinemaDng("primary:DCIM/CinemaDNG"))
        assertFalse(CinemaDngExporter.shouldNestUnderCinemaDng("primary:DCIM/Halide/CinemaDNG"))
        assertFalse(CinemaDngExporter.shouldNestUnderCinemaDng("primary:DCIM/cinemadng/"))
    }

    @Test
    fun `formats destination path cleanly for DCIM, Halide, and CinemaDNG trees`() {
        assertEquals(
            "DCIM/CinemaDNG/A001_S01_T01",
            CinemaDngExporter.formatDestinationLabel("primary:DCIM", "A001_S01_T01"),
        )
        assertEquals(
            "DCIM/Halide/CinemaDNG/A001_S01_T01",
            CinemaDngExporter.formatDestinationLabel("primary:DCIM/Halide", "A001_S01_T01"),
        )
        assertEquals(
            "DCIM/Halide/CinemaDNG/A001_S01_T01",
            CinemaDngExporter.formatDestinationLabel("primary:DCIM/Halide/CinemaDNG", "A001_S01_T01"),
        )
        assertEquals(
            "CinemaDNG/A001_S01_T01",
            CinemaDngExporter.formatDestinationLabel("primary:CinemaDNG", "A001_S01_T01"),
        )
    }

    @Test
    fun `maps CinemaDNG and sidecar extensions to expected MIME types`() {
        assertEquals("image/x-adobe-dng", CinemaDngExporter.mimeTypeForFile(File("frame_000001.dng")))
        assertEquals("image/x-adobe-dng", CinemaDngExporter.mimeTypeForFile(File("frame_000001.DNG")))
        assertEquals("text/csv", CinemaDngExporter.mimeTypeForFile(File("A001_S01_T01.gcsv")))
        assertEquals("application/json", CinemaDngExporter.mimeTypeForFile(File("A001_S01_T01.json")))
        assertEquals("application/octet-stream", CinemaDngExporter.mimeTypeForFile(File("notes.bin")))
    }

    @Test
    fun `collects DNG frames sorted first followed by gcsv and json sidecars`() {
        val dir = Files.createTempDirectory("dng_export_test").toFile()
        try {
            File(dir, "A001_000002.dng").writeBytes(byteArrayOf(1))
            File(dir, "A001_000001.dng").writeBytes(byteArrayOf(2))
            File(dir, "A001.json").writeText("{}")
            File(dir, "A001.gcsv").writeText("GYROFLOW")
            File(dir, "ignore.tmp").writeText("tmp")

            val names = CinemaDngExporter.collectSequenceFiles(dir).map { it.name }
            assertEquals(
                listOf("A001_000001.dng", "A001_000002.dng", "A001.gcsv", "A001.json"),
                names,
            )
        } finally {
            dir.deleteRecursively()
        }
    }
}
