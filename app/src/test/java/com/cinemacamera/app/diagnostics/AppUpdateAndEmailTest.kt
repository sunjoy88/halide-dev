package com.cinemacamera.app.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateAndEmailTest {

    @Test
    fun `update checker targets halide-dev GitHub Pages URL and manifest`() {
        assertEquals("https://sunjoy88.github.io/halide-dev", AppUpdateChecker.GITHUB_PAGES_URL)
        assertEquals(
            "https://sunjoy88.github.io/halide-dev/assets/releases.json",
            AppUpdateChecker.RELEASES_MANIFEST_URL,
        )
    }

    @Test
    fun `semver comparison handles v prefixes and multi-digit minor and patch versions`() {
        assertTrue(AppUpdateChecker.compareSemVer("0.2.6", "v0.2.7") < 0)
        assertTrue(AppUpdateChecker.compareSemVer("v0.2.9", "v0.2.10") < 0)
        assertTrue(AppUpdateChecker.compareSemVer("0.9.9", "1.0.0") < 0)
        assertEquals(0, AppUpdateChecker.compareSemVer("0.2.6", "v0.2.6"))
        assertTrue(AppUpdateChecker.compareSemVer("0.2.6", "v0.1.8") > 0)
        assertNull(AppUpdateChecker.parseSemVer("invalid"))
    }

    @Test
    fun `manifest parser extracts title, stripped release notes, and APK download url`() {
        val manifestJson = """
            {
              "repository": "sunjoy88/halide",
              "latestTag": "v0.2.7",
              "downloadUrl": "https://github.com/sunjoy88/halide/releases/download/v0.2.7/Halide-v0.2.7.apk",
              "releaseUrl": "https://github.com/sunjoy88/halide/releases/tag/v0.2.7",
              "releases": [
                {
                  "tag": "v0.2.7",
                  "title": "Settings Overhaul & Update Checker",
                  "summary": "Fallback summary",
                  "items": [
                    { "text": "**Full-Screen Settings**: Added ergonomic `bottom` thumb bar.", "subitems": [] },
                    { "text": "**Direct Email Feedback**: Sends drafts directly.", "subitems": [] }
                  ]
                }
              ]
            }
        """.trimIndent()

        val parsed = AppUpdateChecker.parseManifest(manifestJson)
        assertNotNull(parsed)
        assertEquals("v0.2.7", parsed!!.latestTag)
        assertEquals("Settings Overhaul & Update Checker", parsed.title)
        assertEquals(2, parsed.notes.size)
        assertEquals("Full-Screen Settings: Added ergonomic bottom thumb bar.", parsed.notes[0])
        assertEquals("https://github.com/sunjoy88/halide/releases/download/v0.2.7/Halide-v0.2.7.apk", parsed.downloadUrl)

        val avail = AppUpdateChecker.evaluateUpdate("0.2.6", parsed)
        assertTrue(avail is UpdateCheckState.UpdateAvailable)
        val update = avail as UpdateCheckState.UpdateAvailable
        assertEquals("v0.2.6", update.currentVersion)
        assertEquals("v0.2.7", update.latestVersion)
        assertEquals(AppUpdateChecker.GITHUB_PAGES_URL, update.pagesUrl)

        val current = AppUpdateChecker.evaluateUpdate("0.2.7", parsed)
        assertTrue(current is UpdateCheckState.UpToDate)
    }

    @Test
    fun `feedback email builder constructs mailto payload for sunjoyxinide@gmail_com`() {
        val draft = FeedbackDraft(
            kind = IssueKind.FEEDBACK,
            category = FeedbackCategory.UX_CONTROLS,
            title = "Bottom thumb bar feels great",
            summaryOrNotes = "One-handed settings switching works smoothly.",
            includeDiagnostics = true,
            diagnosticsMarkdown = "- **App:** Halide 0.2.6 (206)",
        )

        val payload = FeedbackEmailBuilder.buildEmailPayload(draft)
        assertEquals("sunjoyxinide@gmail.com", payload.recipient)
        assertEquals("[Feedback · UX / Controls] Bottom thumb bar feels great", payload.subject)
        assertTrue(payload.body.contains("One-handed settings switching works smoothly."))
        assertTrue(payload.body.contains("Halide 0.2.6 (206)"))
        assertFalse(payload.body.contains("**"))
        assertTrue(payload.mailtoUri.startsWith("mailto:sunjoyxinide@gmail.com?subject="))
        assertFalse(payload.mailtoUri.contains("+"))

        val noDiag = FeedbackEmailBuilder.buildEmailPayload(draft.copy(includeDiagnostics = false, title = ""))
        assertEquals("[Feedback · UX / Controls] Manual Camera Feedback", noDiag.subject)
        assertFalse(noDiag.body.contains("Sanitized Device Diagnostics"))
    }
}
