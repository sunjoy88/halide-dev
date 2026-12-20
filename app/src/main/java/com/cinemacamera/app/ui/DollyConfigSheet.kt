package com.cinemacamera.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinemacamera.app.DollyConfig
import com.cinemacamera.app.DollyEase
import java.util.Locale

/**
 * In-viewfinder Dolly Zoom configuration bottom sheet (opened from the Video Mode Dolly gear icon).
 * Persists Start Zoom, End Zoom, Duration, and Ease Curve (defaulting to 1.0x -> 3.0x over 6.0s).
 */
@Composable
fun DollyConfigSheet(
    initialConfig: DollyConfig,
    onSave: (DollyConfig) -> Unit,
    onSaveAndRun: (DollyConfig) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    var fromZoom by remember(initialConfig) { mutableFloatStateOf(initialConfig.fromZoom) }
    var toZoom by remember(initialConfig) { mutableFloatStateOf(initialConfig.toZoom) }
    var durationS by remember(initialConfig) { mutableFloatStateOf(initialConfig.durationS) }
    var ease by remember(initialConfig) { mutableStateOf(initialConfig.ease) }

    val draft = DollyConfig(
        fromZoom = fromZoom,
        toZoom = toZoom,
        durationS = durationS,
        ease = ease,
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val sheetShape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(sheetShape)
                .background(Color(0xF8121418))
                .border(1.dp, Color(0xFF2B3038), sheetShape)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = {},
                )
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Handle + Header
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFF3A3F47)),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "DOLLY ZOOM",
                        color = K1000WarmAmber,
                        fontSize = 11.sp,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                    )
                    Text(
                        text = String.format(Locale.US, "%.1fx → %.1fx · %.1fs", fromZoom, toZoom, durationS),
                        color = K1000EngravedWhite,
                        fontSize = 18.sp,
                        fontFamily = BarlowCondensed,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFF1E2228))
                        .clickable(role = Role.Button) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            fromZoom = 1.0f
                            toZoom = 3.0f
                            durationS = 6.0f
                            ease = DollyEase.EASE_IN_OUT
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = "DEFAULT",
                        color = K1000MutedInk,
                        fontSize = 9.5.sp,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            // Start Zoom
            DollySliderRow(
                label = "START ZOOM",
                valueText = String.format(Locale.US, "%.1fx", fromZoom),
                value = fromZoom,
                range = 0.5f..6.0f,
                onValueChange = { fromZoom = it },
            )

            // End Zoom
            DollySliderRow(
                label = "END ZOOM",
                valueText = String.format(Locale.US, "%.1fx", toZoom),
                value = toZoom,
                range = 0.5f..6.0f,
                onValueChange = { toZoom = it },
            )

            // Duration
            DollySliderRow(
                label = "DURATION",
                valueText = String.format(Locale.US, "%.1fs", durationS),
                value = durationS,
                range = 1.0f..15.0f,
                onValueChange = { durationS = it },
            )

            // Ease curve selector
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "EASE CURVE",
                    color = K1000MutedInk,
                    fontSize = 10.sp,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Bold,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DollyEase.entries.forEach { option ->
                        val selected = ease == option
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (selected) K1000WarmAmber else Color(0xFF1A1D22))
                                .border(
                                    1.dp,
                                    if (selected) K1000WarmAmber else Color(0xFF2E333B),
                                    RoundedCornerShape(999.dp),
                                )
                                .clickable(role = Role.Button) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    ease = option
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = option.label,
                                color = if (selected) K1000OnWarmAmber else K1000EngravedWhite,
                                fontSize = 9.5.sp,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            // Save & Run actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 46.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFF1A1D22))
                        .border(1.dp, K1000GoldenYellow, RoundedCornerShape(999.dp))
                        .clickable(role = Role.Button) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSave(draft)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "SAVE",
                        color = K1000GoldenYellow,
                        fontSize = 11.sp,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1.3f)
                        .defaultMinSize(minHeight = 46.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(K1000WarmAmber)
                        .clickable(role = Role.Button) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onSaveAndRun(draft)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "SAVE & RUN",
                        color = K1000OnWarmAmber,
                        fontSize = 11.sp,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun DollySliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                color = K1000MutedInk,
                fontSize = 10.sp,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = valueText,
                color = K1000EngravedWhite,
                fontSize = 11.sp,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Bold,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = K1000WarmAmber,
                activeTrackColor = K1000WarmAmber,
                inactiveTrackColor = Color(0xFF2B3038),
            ),
            modifier = Modifier.fillMaxWidth().height(28.dp),
        )
    }
}

/**
 * Prompt shown when the user starts Dolly Zoom without an active double-tap AF lock.
 */
@Composable
fun DollyAfLockPromptOverlay(
    onLockFirst: () -> Unit,
    onRunAnyway: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onLockFirst,
            )
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        val cardShape = RoundedCornerShape(14.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(Color(0xF814161A))
                .border(1.dp, K1000WarmAmber.copy(alpha = 0.78f), cardShape)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = {},
                )
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = MFilmIcons.Lock,
                    contentDescription = null,
                    tint = K1000WarmAmber,
                )
                Text(
                    text = "LOCK FOCUS FOR DOLLY ZOOM",
                    color = K1000WarmAmber,
                    fontSize = 11.sp,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                )
            }
            Text(
                text = "Double-tap your subject to lock AF before zooming. Halide will keep focus locked and transition smoothly across optical lenses to maintain sharpness.",
                color = Color(0xFFD6DBE2),
                fontSize = 13.5.sp,
                fontFamily = Manrope,
                lineHeight = 19.sp,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 42.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFF1F2329))
                        .border(1.dp, Color(0xFF3E444E), RoundedCornerShape(999.dp))
                        .clickable(role = Role.Button, onClick = onRunAnyway),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "RUN ANYWAY",
                        color = K1000EngravedWhite,
                        fontSize = 10.sp,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1.2f)
                        .defaultMinSize(minHeight = 42.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(K1000WarmAmber)
                        .clickable(role = Role.Button, onClick = onLockFirst),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "DOUBLE-TAP TO LOCK",
                        color = K1000OnWarmAmber,
                        fontSize = 10.sp,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
