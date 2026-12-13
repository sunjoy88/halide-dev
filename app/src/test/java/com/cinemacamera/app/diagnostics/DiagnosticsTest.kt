package com.cinemacamera.app.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsTest {

    @Test
    fun `sanitizer strips private IPs, pairing pins, user storage paths, and emails`() {
        val raw = "Failed connecting http://192.168.1.42:8080 pin=948201 user=test@example.com file=/storage/emulated/0/DCIM/Halide-RAW/IMG_1.dng"
        val clean = DiagnosticsSanitizer.sanitizeText(raw)
        assertFalse(clean.contains("192.168.1.42"))
        assertFalse(clean.contains("948201"))
        assertFalse(clean.contains("test@example.com"))
        assertFalse(clean.contains("/storage/emulated/0"))
        assertTrue(clean.contains("<ip-redacted>"))
        assertTrue(clean.contains("<redacted>"))
        assertTrue(clean.contains("<storage-path>"))
        assertTrue(clean.contains("<email-redacted>"))
    }

    @Test
    fun `markdown formatter caps long crash traces inside safe diagnostic limit`() {
        val hugeTrace = "java.lang.IllegalStateException: Boom\n" + "\tat com.cinemacamera.Camera2Engine.open(Unknown:1)\n".repeat(120)
        val snap = DiagnosticsSnapshot(
            appVersion = "0.1.2",
            appVersionCode = 3,
            androidRelease = "15",
            apiLevel = 35,
            manufacturer = "vivo",
            model = "V2309",
            abis = "arm64-v8a",
            cameraId = "2",
            selectedIsPhysical = true,
            hardwareLevel = "LEVEL_3",
            rawSize = "4096x3072",
            captureMode = "PHOTO",
            pipelineMode = "FILM",
            filmStockKey = "portra400",
            logProfile = "CINE_FLAT",
            fps = 30,
            codec = "HEVC_10BIT",
            enginePhase = "ERROR",
            errorSummary = "Camera paused (error 3)",
            crashTrace = hugeTrace,
        )
        val md = DiagnosticsSanitizer.formatMarkdown(snap)
        assertTrue(md.length <= DiagnosticsSanitizer.MAX_DIAGNOSTICS_CHARS)
        assertTrue(md.contains("Halide 0.1.2"))
        assertTrue(md.contains("format=RAW16"))
        assertTrue(md.contains("Camera paused (error 3)"))

        val stdMd = DiagnosticsSanitizer.formatMarkdown(snap.copy(isRawActive = false, crashTrace = null))
        assertTrue(stdMd.contains("format=STD_YUV"))
    }

    @Test
    fun `issue url builder populates bug and feedback query parameters within URL length budget`() {
        val bugDraft = FeedbackDraft(
            kind = IssueKind.BUG_REPORT,
            title = "Camera error 3 after switching apps",
            summaryOrNotes = "Screen turns black returning from Messages",
            stepsToReproduce = "1. Open Halide\n2. Switch app\n3. Return",
            includeDiagnostics = true,
            diagnosticsMarkdown = "x".repeat(6000),
        )
        val bugUrl = GitHubIssueUrlBuilder.buildIssueUrl(bugDraft)
        assertTrue(bugUrl.startsWith("${GitHubIssueUrlBuilder.REPO_ISSUES_NEW_URL}?"))
        assertTrue(bugUrl.contains("template=bug_report.yml"))
        assertTrue(bugUrl.contains("summary="))
        assertTrue(bugUrl.length <= GitHubIssueUrlBuilder.MAX_URL_LENGTH)

        val feedbackDraft = FeedbackDraft(
            kind = IssueKind.FEEDBACK,
            category = FeedbackCategory.FILM_STOCK,
            title = "Add Kodak Ektachrome E100VS",
            summaryOrNotes = "Would love a high-saturation slide stock option",
            includeDiagnostics = false,
        )
        val fbUrl = GitHubIssueUrlBuilder.buildIssueUrl(feedbackDraft)
        assertTrue(fbUrl.contains("template=feedback.yml"))
        assertTrue(fbUrl.contains("category=Film%20Stock%20Request"))
        assertTrue(fbUrl.contains("notes="))
        assertFalse(fbUrl.contains("device_diagnostics="))
    }
}
