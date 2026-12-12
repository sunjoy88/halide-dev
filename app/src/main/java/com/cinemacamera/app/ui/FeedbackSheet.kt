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
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import com.cinemacamera.app.diagnostics.FeedbackCategory
import com.cinemacamera.app.diagnostics.FeedbackDraft
import com.cinemacamera.app.diagnostics.IssueKind

/**
 * In-app Error Reporter & User Feedback deck building sanitized diagnostics and
 * launching structured GitHub Issues on `sunjoy88/halide`.
 */
@Composable
fun FeedbackSheet(
    draft: FeedbackDraft,
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isLandscape: Boolean = false,
) {
    val context = LocalContext.current
    var showDiagnosticsPreview by remember { mutableStateOf(draft.fromCrashReport || draft.kind == IssueKind.BUG_REPORT) }

    val shape = if (isLandscape) {
        RoundedCornerShape(topStart = SheetTopRadius, bottomStart = SheetTopRadius)
    } else {
        RoundedCornerShape(topStart = SheetTopRadius, topEnd = SheetTopRadius)
    }
    val insetSides = if (isLandscape) {
        WindowInsetsSides.Top + WindowInsetsSides.End + WindowInsetsSides.Bottom
    } else {
        WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(DeckFill)
            .border(1.dp, DeckBorder, shape)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(insetSides))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MonoText(
                text = "GITHUB ISSUES · FEEDBACK & DIAGNOSTICS",
                color = BrassHighlight,
                size = 11,
                weight = FontWeight.Bold,
            )
            IconSquareButton(
                icon = MFilmIcons.Close,
                contentDescription = "Close Feedback Sheet",
                onClick = onDismiss,
                size = 48.dp,
            )
        }

        MachinedSeamDivider(modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MicroTab(
                icon = MFilmIcons.Refresh,
                label = "BUG REPORT",
                selected = draft.kind == IssueKind.BUG_REPORT,
                accent = FilmVermilion,
                onClick = { viewModel.updateFeedbackDraft { it.copy(kind = IssueKind.BUG_REPORT) } },
                modifier = Modifier.weight(1f),
            )
            MicroTab(
                icon = MFilmIcons.FilmRoll,
                label = "FEEDBACK",
                selected = draft.kind == IssueKind.FEEDBACK,
                accent = FilmAmber,
                onClick = { viewModel.updateFeedbackDraft { it.copy(kind = IssueKind.FEEDBACK) } },
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (draft.kind == IssueKind.FEEDBACK) {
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
                    "Share UX notes, requested film stocks, or lens details..."
                },
                singleLine = false,
                maxLines = 5,
                modifier = Modifier.defaultMinSize(minHeight = 76.dp),
            )

            if (draft.kind == IssueKind.BUG_REPORT) {
                SectionLabel("Steps to Reproduce (Optional)")
                GlassField(
                    value = draft.stepsToReproduce,
                    onValueChange = { txt -> viewModel.updateFeedbackDraft { it.copy(stepsToReproduce = txt) } },
                    placeholder = "1. Open mode... 2. Switch app / tap...",
                    singleLine = false,
                    maxLines = 4,
                    modifier = Modifier.defaultMinSize(minHeight = 68.dp),
                )
            }

            SectionLabel("Telemetry (Zero PII)")
            SwitchRow(
                label = "Include sanitized device & Camera2 diagnostics",
                checked = draft.includeDiagnostics,
                onCheckedChange = { on -> viewModel.updateFeedbackDraft { it.copy(includeDiagnostics = on) } },
            )
            if (draft.includeDiagnostics && draft.diagnosticsMarkdown.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MonoText(
                        text = if (showDiagnosticsPreview) "HIDE DIAGNOSTICS PREVIEW" else "INSPECT DIAGNOSTICS PAYLOAD",
                        color = FilmAmber,
                        size = 10,
                        weight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { showDiagnosticsPreview = !showDiagnosticsPreview }
                            .padding(vertical = 4.dp),
                    )
                }
                if (showDiagnosticsPreview) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(SpecCellRadius))
                            .background(Color(0xAA0A0B0D))
                            .border(1.dp, HairlineRule, RoundedCornerShape(SpecCellRadius))
                            .padding(10.dp),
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
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Chip(
                text = "COPY NOTES",
                selected = false,
                onClick = { viewModel.copyIssueMarkdown(draft) },
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .weight(1.4f)
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(SpecPillRadius))
                    .background(FilmAmber)
                    .clickable(role = Role.Button) {
                        val url = viewModel.buildFeedbackIssueUrlAndCopy(draft)
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                },
                            )
                        }.onFailure {
                            viewModel.uiMessage.value = "Copied issue notes — open github.com/sunjoy88/halide/issues"
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                MonoText("OPEN GITHUB ISSUE", color = Color.Black, size = 11, weight = FontWeight.Bold)
            }
        }
    }
}
