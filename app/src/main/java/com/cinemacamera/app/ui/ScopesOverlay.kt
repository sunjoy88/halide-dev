package com.cinemacamera.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cinemacamera.domain.WaveformData

/**
 * Architectural framing reticle & letterbox guides overlaid on the live viewfinder.
 */
@Composable
fun FramingGuideOverlay(
    guideAspect: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val viewAspect = w / h.coerceAtLeast(1f)
        val mask = K1000Obsidian.copy(alpha = 0.95f)

        val rectLeft: Float
        val rectTop: Float
        val rectRight: Float
        val rectBottom: Float

        if (guideAspect > 0f && kotlin.math.abs(viewAspect - guideAspect) > 0.02f) {
            if (viewAspect > guideAspect) {
                val frameW = h * guideAspect
                val bar = (w - frameW) / 2f
                rectLeft = bar
                rectTop = 0f
                rectRight = w - bar
                rectBottom = h
                drawRect(mask, Offset.Zero, Size(bar, h))
                drawRect(mask, Offset(w - bar, 0f), Size(bar, h))
            } else {
                val frameH = w / guideAspect
                val bar = (h - frameH) / 2f
                rectLeft = 0f
                rectTop = bar
                rectRight = w
                rectBottom = h - bar
                drawRect(mask, Offset.Zero, Size(w, bar))
                drawRect(mask, Offset(0f, h - bar), Size(w, bar))
            }
            // Precision hairline active frame
            drawRect(
                color = K1000EngravedWhite.copy(alpha = 0.28f),
                topLeft = Offset(rectLeft, rectTop),
                size = Size(rectRight - rectLeft, rectBottom - rectTop),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
            )
        } else {
            rectLeft = 0f
            rectTop = 0f
            rectRight = w
            rectBottom = h
        }

        // Ultra-thin Hairline Rule-of-Thirds Grid (border-engraved-white/20)
        val fw = rectRight - rectLeft
        val fh = rectBottom - rectTop
        val sw = 0.85.dp.toPx()
        val ruleColor = K1000EngravedWhite.copy(alpha = 0.20f)
        drawLine(ruleColor, Offset(rectLeft + fw / 3f, rectTop), Offset(rectLeft + fw / 3f, rectBottom), strokeWidth = sw)
        drawLine(ruleColor, Offset(rectLeft + 2f * fw / 3f, rectTop), Offset(rectLeft + 2f * fw / 3f, rectBottom), strokeWidth = sw)
        drawLine(ruleColor, Offset(rectLeft, rectTop + fh / 3f), Offset(rectRight, rectTop + fh / 3f), strokeWidth = sw)
        drawLine(ruleColor, Offset(rectLeft, rectTop + 2f * fh / 3f), Offset(rectRight, rectTop + 2f * fh / 3f), strokeWidth = sw)
    }
}

/**
 * Live luminance waveform monitor (IRE 0..100).
 * Uses `compact = true` for the subtle corner HUD in STILL mode,
 * or `compact = false` for CINE's full-telemetry scope dock.
 */
@Composable
fun WaveformOverlay(
    data: WaveformData?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(SpecCellRadius)
    val boxSizeMod = if (compact) {
        Modifier.size(width = 96.dp, height = 44.dp)
    } else {
        Modifier.size(width = 160.dp, height = 74.dp)
    }
    Column(
        modifier = modifier
            .then(boxSizeMod)
            .clip(shape)
            .background(if (compact) ScrimHud else Color(0xD8060606))
            .border(1.dp, if (compact) HairlineScrim else HairlineRule, shape)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .semantics { contentDescription = "Live Luminance Waveform Monitor" }
            .padding(horizontal = 6.dp, vertical = 3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MonoText(
                text = "WFM",
                color = LiveGreen,
                size = if (compact) 8 else 9,
                weight = FontWeight.Bold,
            )
            MonoText(
                text = if (compact) "IRE" else "0–100 IRE",
                color = TextFaint,
                size = if (compact) 8 else 9,
            )
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                // 0 / 50 / 100 IRE graticule lines
                val gratColor = HairlineSubtle
                listOf(0.05f, 0.5f, 0.95f).forEach { frac ->
                    val y = h * frac
                    drawLine(
                        color = gratColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 0.75.dp.toPx(),
                    )
                }

                if (data != null && data.cols > 0 && data.rows > 0) {
                    val cols = data.cols
                    val rows = data.rows
                    val bins = data.bins
                    val cellW = w / cols
                    val cellH = h / rows
                    for (c in 0 until cols) {
                        val x = c * cellW
                        for (r in 0 until rows) {
                            val raw = bins[r * cols + c].toInt() and 0xFF
                            if (raw == 0) continue
                            val y = (rows - 1 - r) * cellH
                            val alpha = (raw / 255f).coerceIn(0.22f, 1f)
                            val dotColor = if (r >= (rows * 0.9f).toInt()) {
                                FilmVermilion.copy(alpha = alpha)
                            } else {
                                LiveGreen.copy(alpha = alpha)
                            }
                            drawRect(
                                color = dotColor,
                                topLeft = Offset(x, y),
                                size = Size(cellW.coerceAtLeast(1.2f), cellH.coerceAtLeast(1.2f)),
                            )
                        }
                    }
                } else {
                    // Clean waiting sweep baseline when no RAW frame has arrived yet
                    drawLine(
                        color = LiveGreen.copy(alpha = 0.35f),
                        start = Offset(0f, h * 0.75f),
                        end = Offset(w, h * 0.75f),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
            }
        }
    }
}
