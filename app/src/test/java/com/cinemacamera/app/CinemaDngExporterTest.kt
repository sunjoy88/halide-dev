package com.cinemacamera.app

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaDngExporterTest {

    @Test
    fun `nests under Halide unless tree already targets Halide`() {
        assertTrue(CinemaDngExporter.shouldNestUnderHalide("primary:Movies"))
        assertTrue(CinemaDngExporter.shouldNestUnderHalide("primary:Movies/"))
        assertTrue(CinemaDngExporter.shouldNestUnderHalide("primary:DCIM"))
        assertFalse(CinemaDngExporter.shouldNestUnderHalide("primary:Movies/Halide"))
        assertFalse(CinemaDngExporter.shouldNestUnderHalide("primary:Movies/halide/"))
        assertFalse(CinemaDngExporter.shouldNestUnderHalide("primary:Halide"))
    }

    @Test
    fun `formats destination path cleanly for Movies and Movies_Halide`() {
        assertEquals(
            "Movies/Halide/A001_S01_T01",
            CinemaDngExporter.formatDestinationLabel("primary:Movies", "A001_S01_T01"),
        )
        assertEquals(
            "Movies/Halide/A001_S01_T01",
            CinemaDngExporter.formatDestinationLabel("primary:Movies/Halide", "A001_S01_T01"),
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
