package com.cinemacamera.app.diagnostics

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Pure-JVM GitHub Issue deep-link URL builder matching `.github/ISSUE_TEMPLATE/`
 * field IDs while keeping total encoded URL length inside browser limits.
 */
object GitHubIssueUrlBuilder {

    const val REPO_ISSUES_NEW_URL = "https://github.com/sunjoy88/halide/issues/new"
    const val MAX_URL_LENGTH = 4500

    fun buildIssueUrl(draft: FeedbackDraft): String {
        val rawTitle = draft.title.trim()
        val prefixedTitle = when {
            rawTitle.isEmpty() -> draft.kind.titlePrefix.trimEnd()
            rawTitle.startsWith(draft.kind.titlePrefix, ignoreCase = true) -> rawTitle
            else -> draft.kind.titlePrefix + rawTitle
        }.take(120)

        var diagnostics = if (draft.includeDiagnostics) draft.diagnosticsMarkdown.trim() else ""
        val url = encodeWith(draft, prefixedTitle, diagnostics)
        if (url.length <= MAX_URL_LENGTH || diagnostics.isEmpty()) {
            return url
        }

        // Trim diagnostics cleanly so user summary/notes and title stay intact inside browser URL budget.
        val overflow = url.length - MAX_URL_LENGTH
        val noteSuffix = "\n... (full diagnostics copied to clipboard)"
        val keepRaw = (diagnostics.length - (overflow / 2) - noteSuffix.length).coerceAtLeast(0)
        diagnostics = if (keepRaw > 60) {
            diagnostics.take(keepRaw).trimEnd() + noteSuffix
        } else {
            "(diagnostics omitted from URL — pasted from clipboard)"
        }
        val trimmedUrl = encodeWith(draft, prefixedTitle, diagnostics)
        return if (trimmedUrl.length <= MAX_URL_LENGTH) {
            trimmedUrl
        } else {
            encodeWith(draft, prefixedTitle, "")
        }
    }

    private fun encodeWith(draft: FeedbackDraft, title: String, diagnostics: String): String {
        val params = LinkedHashMap<String, String>()
        params["template"] = draft.kind.templateFile
        params["title"] = title
        when (draft.kind) {
            IssueKind.BUG_REPORT -> {
                if (draft.summaryOrNotes.isNotBlank()) params["summary"] = draft.summaryOrNotes.trim()
                if (draft.stepsToReproduce.isNotBlank()) params["steps"] = draft.stepsToReproduce.trim()
            }
            IssueKind.FEEDBACK -> {
                params["category"] = draft.category.label
                if (draft.summaryOrNotes.isNotBlank()) params["notes"] = draft.summaryOrNotes.trim()
            }
        }
        if (diagnostics.isNotBlank()) {
            params["device_diagnostics"] = diagnostics
        }

        val query = params.entries.joinToString("&") { (k, v) ->
            "${enc(k)}=${enc(v)}"
        }
        return "$REPO_ISSUES_NEW_URL?$query"
    }

    private fun enc(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
}
