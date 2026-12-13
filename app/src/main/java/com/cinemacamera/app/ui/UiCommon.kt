package com.cinemacamera.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Shared Tokyo Optical Spec Grid UI primitives.
 * All interactive elements uphold 48dp minimum touch targets and crisp 1dp rules.
 */

enum class ActivePanel { NONE, LENS, MOVE, CLIPS }

@Composable
fun OverlayText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = TextPrimary,
    size: Int = 12,
    weight: FontWeight = FontWeight.Medium,
) {
    LabelText(text = text, modifier = modifier, color = color, size = size, weight = weight)
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp)) {
        MonoText(
            text = text.uppercase(),
            color = TextFaint,
            size = 10,
            weight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(HairlineRule))
    }
}

@Composable
fun Chip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = FilmAmber,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(SpecPillRadius)
    val fill = when {
        !enabled -> CardSurface.copy(alpha = 0.45f)
        selected -> ElevatedSurface
        else -> CardSurface
    }
    val borderColor = when {
        !enabled -> HairlineRule.copy(alpha = 0.5f)
        selected -> accent.copy(alpha = 0.85f)
        else -> HairlineRule
    }
    val textColor = when {
        !enabled -> TextFaint.copy(alpha = 0.6f)
        selected -> TextPrimary
        else -> TextDim
    }
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(shape)
            .background(fill)
            .border(1.dp, borderColor, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        LabelText(
            text = text,
            color = textColor,
            size = 12,
            weight = if (selected && enabled) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
fun ChipRow(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    disabledIndices: Set<Int> = emptySet(),
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { i, label ->
            val itemEnabled = i !in disabledIndices
            Chip(
                text = label,
                selected = i == selectedIndex,
                onClick = { if (itemEnabled) onSelect(i) },
                enabled = itemEnabled,
            )
        }
    }
}

@Composable
fun SwitchRow(
    label: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    subtitle: String? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            LabelText(
                text = label,
                color = when {
                    !enabled -> TextFaint.copy(alpha = 0.65f)
                    checked -> TextPrimary
                    else -> TextDim
                },
                size = 13,
                weight = FontWeight.Medium,
            )
            if (!subtitle.isNullOrBlank()) {
                LabelText(
                    text = subtitle,
                    color = TextFaint,
                    size = 11,
                )
            }
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Viewfinder,
                checkedTrackColor = FilmAmber,
                checkedBorderColor = FilmAmber,
                uncheckedThumbColor = TextDim,
                uncheckedTrackColor = CardSurface,
                uncheckedBorderColor = HairlineRule,
                disabledCheckedThumbColor = TextFaint,
                disabledCheckedTrackColor = CardSurface.copy(alpha = 0.45f),
                disabledCheckedBorderColor = HairlineRule.copy(alpha = 0.45f),
                disabledUncheckedThumbColor = TextFaint.copy(alpha = 0.6f),
                disabledUncheckedTrackColor = CardSurface.copy(alpha = 0.45f),
                disabledUncheckedBorderColor = HairlineRule.copy(alpha = 0.45f),
            ),
        )
    }
}

@Composable
fun IconSquareButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    accent: Color = FilmAmber,
    tint: Color = TextPrimary,
    containerColor: Color = CardSurface,
    size: Dp = 48.dp,
    width: Dp = size,
    height: Dp = size,
    iconSize: Dp = 20.dp,
) {
    val shape = RoundedCornerShape(SpecPillRadius)
    val bg = if (selected) ElevatedSurface else containerColor
    val border = if (selected) accent.copy(alpha = 0.85f) else HairlineRule
    val resolvedTint = if (selected) accent else tint
    Box(
        modifier = modifier
            .size(width = width, height = height)
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = resolvedTint,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
fun MicroTab(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = FilmAmber,
) {
    val shape = RoundedCornerShape(SpecCellRadius)
    val bg = if (selected) ElevatedSurface else CardSurface
    val border = if (selected) accent.copy(alpha = 0.85f) else HairlineRule
    val fg = if (selected) accent else TextDim
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        LabelText(
            text = label,
            color = if (selected) TextPrimary else TextDim,
            size = 11,
            weight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
fun RuledTelemetryCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = TextPrimary,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(SpecCellRadius)
    val border = if (selected) SelectedBorder else HairlineRule
    val bg = if (selected) ElevatedSurface else CardSurface
    val base = modifier
        .clip(shape)
        .background(bg)
        .border(1.dp, border, shape)
        .let { if (onClick != null) it.defaultMinSize(minHeight = 48.dp).clickable(onClick = onClick) else it }
        .padding(horizontal = 8.dp, vertical = 5.dp)

    Column(
        modifier = base,
        verticalArrangement = Arrangement.Center,
    ) {
        MonoText(text = label, color = TextFaint, size = 9, weight = FontWeight.Medium)
        Spacer(modifier = Modifier.height(1.dp))
        MonoText(text = value, color = valueColor, size = 12, weight = FontWeight.Bold)
    }
}

/**
 * Legacy-signature compatible precision ruler slider used across both existing panels
 * and the new optical settings sheets.
 */
@Composable
fun LabeledSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    TactileRulerSlider(
        label = label,
        valueText = "",
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
        steps = steps,
        onValueChangeFinished = onValueChangeFinished,
        modifier = modifier,
    )
}

@Composable
fun TactileRulerSlider(
    label: String,
    valueText: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    accent: Color = FilmAmber,
) {
    val haptics = LocalHapticFeedback.current
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-5f)
    val clamped = value.coerceIn(valueRange.start, valueRange.endInclusive)
    val norm = ((clamped - valueRange.start) / span).coerceIn(0f, 1f)
    var widthPx by remember { mutableStateOf(1f) }
    var lastDetentBucket by remember { mutableStateOf((norm * 10f).roundToInt()) }

    fun mapOffsetToValue(xPx: Float): Float {
        val f = (xPx / widthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val raw = valueRange.start + f * span
        val stepped = if (steps > 0) {
            val stepSize = span / (steps + 1)
            val idx = ((raw - valueRange.start) / stepSize).roundToInt()
            (valueRange.start + idx * stepSize).coerceIn(valueRange.start, valueRange.endInclusive)
        } else raw
        val bucket = (f * 12f).roundToInt()
        if (bucket != lastDetentBucket) {
            lastDetentBucket = bucket
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        return stepped
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LabelText(text = label, color = TextDim, size = 12, weight = FontWeight.Medium)
            if (valueText.isNotBlank()) {
                MonoText(text = valueText, color = TextPrimary, size = 12, weight = FontWeight.Bold)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(valueRange, steps) {
                    detectTapGestures { offset ->
                        onValueChange(mapOffsetToValue(offset.x))
                        onValueChangeFinished?.invoke()
                    }
                }
                .pointerInput(valueRange, steps) {
                    detectDragGestures(
                        onDragStart = { offset -> onValueChange(mapOffsetToValue(offset.x)) },
                        onDrag = { change, _ ->
                            change.consume()
                            onValueChange(mapOffsetToValue(change.position.x))
                        },
                        onDragEnd = { onValueChangeFinished?.invoke() },
                        onDragCancel = { onValueChangeFinished?.invoke() },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(26.dp)) {
                val w = size.width
                val midY = size.height * 0.52f
                val ticks = 28
                for (i in 0..ticks) {
                    val tx = (i.toFloat() / ticks) * w
                    val isMajor = i % 7 == 0
                    val tickH = if (isMajor) 10.dp.toPx() else 5.dp.toPx()
                    val isBeforeThumb = (i.toFloat() / ticks) <= norm + 0.01f
                    drawLine(
                        color = if (isBeforeThumb) accent.copy(alpha = 0.72f) else HairlineRule,
                        start = Offset(tx, midY - tickH * 0.5f),
                        end = Offset(tx, midY + tickH * 0.5f),
                        strokeWidth = if (isMajor) 1.5.dp.toPx() else 1.dp.toPx(),
                    )
                }
                // Baseline + active bar
                drawLine(
                    color = HairlineRule,
                    start = Offset(0f, midY),
                    end = Offset(w, midY),
                    strokeWidth = 1.5.dp.toPx(),
                )
                val thumbX = (norm * w).coerceIn(0f, w)
                drawLine(
                    color = accent,
                    start = Offset(0f, midY),
                    end = Offset(thumbX, midY),
                    strokeWidth = 2.5.dp.toPx(),
                )
                // Machined needle thumb
                drawLine(
                    color = TextPrimary,
                    start = Offset(thumbX, midY - 10.dp.toPx()),
                    end = Offset(thumbX, midY + 10.dp.toPx()),
                    strokeWidth = 2.5.dp.toPx(),
                )
                drawCircle(
                    color = accent,
                    radius = 4.dp.toPx(),
                    center = Offset(thumbX, midY),
                )
            }
        }
    }
}

@Composable
fun LabeledTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    numeric: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        OverlayText(label, color = TextDim)
        Spacer(modifier = Modifier.height(6.dp))
        GlassField(value = value, onValueChange = onValueChange, numeric = numeric)
    }
}

/** Hairline obsidian text field used across panels and Search inputs. */
@Composable
fun GlassField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    numeric: Boolean = false,
    placeholder: String = "",
    leadingIcon: ImageVector? = null,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 6,
) {
    val shape = RoundedCornerShape(SpecPillRadius)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(shape)
            .background(CardSurface)
            .border(1.dp, HairlineRule, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = TextDim,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Box(modifier = Modifier.weight(1f), contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart) {
            if (value.isEmpty() && placeholder.isNotEmpty()) {
                LabelText(text = placeholder, color = TextFaint, size = 13)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                maxLines = maxLines,
                cursorBrush = SolidColor(FilmAmber),
                keyboardOptions = if (numeric) {
                    KeyboardOptions(keyboardType = KeyboardType.Number)
                } else {
                    KeyboardOptions.Default
                },
                textStyle = TextStyle(
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontFamily = BarlowCondensed,
                    letterSpacing = 0.7.sp,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Compact stereo L/R audio peak/RMS bar meter for CINE dock & translucent corner HUD. */
@Composable
fun VuMeter(
    levels: FloatArray,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val left = levels.getOrNull(0)?.coerceIn(0f, 1f) ?: 0f
    val right = levels.getOrNull(1)?.coerceIn(0f, 1f) ?: 0f
    Column(
        modifier = modifier
            .specCell(
                bg = if (compact) ScrimHud else CardSurface,
                border = if (compact) HairlineScrim else HairlineRule,
            )
            .padding(horizontal = if (compact) 6.dp else 8.dp, vertical = if (compact) 4.dp else 6.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MonoText(
                text = if (compact) "48K" else "AUDIO 48K",
                color = TextFaint,
                size = if (compact) 8 else 9,
                weight = FontWeight.Bold,
            )
            MonoText(
                text = "L/R",
                color = LiveGreen,
                size = if (compact) 8 else 9,
                weight = FontWeight.Medium,
            )
        }
        VuBar(tag = "L", level = left, compact = compact)
        VuBar(tag = "R", level = right, compact = compact)
    }
}

@Composable
private fun VuBar(tag: String, level: Float, compact: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        if (!compact) {
            MonoText(tag, color = TextFaint, size = 9)
            Spacer(modifier = Modifier.width(6.dp))
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .height(if (compact) 3.5.dp else 4.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(HairlineRule),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(level.coerceAtLeast(0.03f))
                    .height(if (compact) 3.5.dp else 4.dp)
                    .background(AudioLevelBrush),
            )
        }
    }
}
