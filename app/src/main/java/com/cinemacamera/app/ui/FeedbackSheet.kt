package com.cinemacamera.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cinemacamera.app.MainViewModel
import com.cinemacamera.app.diagnostics.AppUpdateChecker
import com.cinemacamera.app.diagnostics.FeedbackCategory
import com.cinemacamera.app.diagnostics.FeedbackDraft
import com.cinemacamera.app.diagnostics.FeedbackEmailBuilder
import com.cinemacamera.app.diagnostics.IssueKind

/**
 * Full-screen brand-neutral composer for:
 * - **Report Bug**: Captures live sanitized Camera2 diagnostics (with live app version) and opens a structured GitHub Issue.
 * - **Send Feedback**: Composes a direct prefilled email draft to `sunjoyxinide@gmail.com` with clipboard copy fallback.
 */
@Composable
fun FeedbackSheet(
    draft: FeedbackDraft,
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var showDiagnosticsPreview by remember(draft.kind, draft.fromCrashReport) {
        mutableStateOf(draft.fromCrashReport || draft.kind == IssueKind.BUG_REPORT)
    }
    val versionBadge = remember(viewModel.appVersionName, viewModel.appVersionCode) {
        "${AppUpdateChecker.formatDisplayTag(viewModel.appVersionName)} (${viewModel.appVersionCode})"
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(K1000Obsidian)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        DarkroomTopBar(
            onBack = onDismiss,
            backContentDescription = "Back",
            trailingContent = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(end = 10.dp),
                ) {
                    MonoText(
                        text = if (draft.kind == IssueKind.BUG_REPORT) "REPORT BUG" else "SEND FEEDBACK",
                        color = K1000EngravedWhite,
                        size = 12,
                        weight = FontWeight.Bold,
                    )
                    MonoText(
                        text = versionBadge,
                        color = K1000WarmAmber,
                        size = 10,
                        weight = FontWeight.SemiBold,
                    )
                }
            },
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MicroTab(
                    icon = MFilmIcons.AlertTriangle,
                    label = "REPORT BUG",
                    selected = draft.kind == IssueKind.BUG_REPORT,
                    accent = K1000SafelightRed,
                    onClick = { viewModel.updateFeedbackDraft { it.copy(kind = IssueKind.BUG_REPORT) } },
                    modifier = Modifier.weight(1f),
                )
                MicroTab(
                    icon = MFilmIcons.Mail,
                    label = "SEND FEEDBACK",
                    selected = draft.kind == IssueKind.FEEDBACK,
                    accent = K1000WarmAmber,
                    onClick = { viewModel.updateFeedbackDraft { it.copy(kind = IssueKind.FEEDBACK) } },
                    modifier = Modifier.weight(1f),
                )
            }

            if (draft.kind == IssueKind.FEEDBACK) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFF1A1D22))
                        .border(1.dp, Color(0xFF2E333C), RoundedCornerShape(4.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = MFilmIcons.Mail,
                        contentDescription = null,
                        tint = K1000WarmAmber,
                        modifier = Modifier.size(16.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        MonoText(
                            text = "DIRECT EMAIL RECIPIENT",
                            color = TextFaint,
                            size = 9,
                            weight = FontWeight.Bold,
                        )
                        MonoText(
                            text = FeedbackEmailBuilder.FEEDBACK_RECIPIENT,
                            color = K1000EngravedWhite,
                            size = 11,
                            weight = FontWeight.SemiBold,
                            uppercase = false,
                        )
                    }
                }

                SectionLabel("Topic")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FeedbackCategory.entries.forEach { cat ->
                        Chip(
                            text = cat.label,
                            selected = draft.category == cat,
                            onClick = { viewModel.updateFeedbackDraft { it.copy(category = cat) } },
                        )
                    }
                }
            }

            SectionLabel("Title")
            GlassField(
                value = draft.title,
                onValueChange = { txt -> viewModel.updateFeedbackDraft { it.copy(title = txt) } },
                placeholder = if (draft.kind == IssueKind.BUG_REPORT) {
                    "e.g. Camera error 3 after switching apps"
                } else {
                    "e.g. Request Kodak Vision3 50D profile"
                },
            )

            SectionLabel(if (draft.kind == IssueKind.BUG_REPORT) "What Happened?" else "Feedback Details")
            GlassField(
                value = draft.summaryOrNotes,
                onValueChange = { txt -> viewModel.updateFeedbackDraft { it.copy(summaryOrNotes = txt) } },
                placeholder = if (draft.kind == IssueKind.BUG_REPORT) {
                    "Describe what occurred, active mode, and lens..."
                } else {
                    "Share UX notes, requested film stocks, or feature ideas..."
                },
                singleLine = false,
                maxLines = 6,
                modifier = Modifier.defaultMinSize(minHeight = 96.dp),
            )

            if (draft.kind == IssueKind.BUG_REPORT) {
                SectionLabel("Steps to Reproduce (Optional)")
                GlassField(
                    value = draft.stepsToReproduce,
                    onValueChange = { txt -> viewModel.updateFeedbackDraft { it.copy(stepsToReproduce = txt) } },
                    placeholder = "1. Open mode... 2. Switch app / tap...",
                    singleLine = false,
                    maxLines = 4,
                    modifier = Modifier.defaultMinSize(minHeight = 76.dp),
                )
            }

            SectionLabel("Diagnostics (Zero PII)")
            SwitchRow(
                label = "Include sanitized device & Camera2 diagnostics",
                checked = draft.includeDiagnostics,
                onCheckedChange = { on -> viewModel.updateFeedbackDraft { it.copy(includeDiagnostics = on) } },
            )
            if (draft.includeDiagnostics && draft.diagnosticsMarkdown.isNotBlank()) {
                MonoText(
                    text = if (showDiagnosticsPreview) "HIDE DIAGNOSTICS PREVIEW" else "INSPECT DIAGNOSTICS PAYLOAD",
                    color = K1000WarmAmber,
                    size = 10,
                    weight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { showDiagnosticsPreview = !showDiagnosticsPreview }
                        .padding(vertical = 4.dp),
                )
                if (showDiagnosticsPreview) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF0E1013))
                            .border(1.dp, Color(0xFF2E333C), RoundedCornerShape(4.dp))
                            .padding(12.dp),
                    ) {
                        MonoText(
                            text = draft.diagnosticsMarkdown,
                            color = TextDim,
                            size = 10,
                            uppercase = false,
                            maxLines = 80,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }

        // Thumb-reachable bottom action bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF121417)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color(0xFF2B3038)),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Chip(
                    text = "COPY NOTES",
                    selected = false,
                    onClick = { viewModel.copyIssueMarkdown(draft) },
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .weight(1.5f)
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(K1000WarmAmber)
                        .clickable(role = Role.Button) {
                            if (draft.kind == IssueKind.FEEDBACK) {
                                val payload = viewModel.buildFeedbackEmailAndCopy(draft)
                                runCatching {
                                    val emailIntent = Intent(Intent.ACTION_SENDTO).apply {
                                        data = Uri.parse(payload.mailtoUri)
                                        putExtra(Intent.EXTRA_EMAIL, arrayOf(payload.recipient))
                                        putExtra(Intent.EXTRA_SUBJECT, payload.subject)
                                        putExtra(Intent.EXTRA_TEXT, payload.body)
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(emailIntent)
                                }.onFailure {
                                    viewModel.uiMessage.value = "No email app found — feedback copied for ${payload.recipient}"
                                }
                            } else {
                                val url = viewModel.buildFeedbackIssueUrlAndCopy(draft)
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        },
                                    )
                                }.onFailure {
                                    viewModel.uiMessage.value = "Copied bug report notes to clipboard"
                                }
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    MonoText(
                        text = if (draft.kind == IssueKind.FEEDBACK) "OPEN EMAIL DRAFT" else "OPEN GITHUB ISSUE",
                        color = Color.Black,
                        size = 11,
                        weight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
