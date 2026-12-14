package com.cinemacamera.app.diagnostics

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class FeedbackEmailPayload(
    val recipient: String,
    val subject: String,
    val body: String,
    val mailtoUri: String,
)

/**
 * Pure-JVM direct email builder for Send Feedback drafts addressed to `sunjoyxinide@gmail.com`.
 */
object FeedbackEmailBuilder {

    const val FEEDBACK_RECIPIENT = "sunjoyxinide@gmail.com"

    fun buildEmailPayload(draft: FeedbackDraft): FeedbackEmailPayload {
        val cleanTitle = draft.title.trim()
        val subject = buildString {
            append("[Feedback · ")
            append(draft.category.label)
            append("] ")
            append(if (cleanTitle.isNotEmpty()) cleanTitle else "Manual Camera Feedback")
        }.take(140)

        val body = buildString {
            appendLine("Topic: ${draft.category.label}")
            if (cleanTitle.isNotEmpty()) {
                appendLine("Title: $cleanTitle")
            }
            appendLine()
            val notes = draft.summaryOrNotes.trim()
            if (notes.isNotEmpty()) {
                appendLine(notes)
            } else {
                appendLine("(Add your feedback here)")
            }
            if (draft.includeDiagnostics && draft.diagnosticsMarkdown.isNotBlank()) {
                appendLine()
                appendLine("--- Sanitized Device Diagnostics ---")
                appendLine(draft.diagnosticsMarkdown.replace("**", "").trim())
            }
        }.trim()

        val mailtoUri = "mailto:$FEEDBACK_RECIPIENT?subject=${encodeMailtoParam(subject)}&body=${encodeMailtoParam(body)}"
        return FeedbackEmailPayload(
            recipient = FEEDBACK_RECIPIENT,
            subject = subject,
            body = body,
            mailtoUri = mailtoUri,
        )
    }

    private fun encodeMailtoParam(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
}
