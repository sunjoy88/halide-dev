package com.cinemacamera.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class CoachMarkTarget {
    TOP_BAR,
    FILM_CANISTER,
    MODE_ROW,
    ZOOM_SHUTTER,
}

private data class CoachMarkStep(
    val target: CoachMarkTarget,
    val title: String,
    val description: String,
    val anchorTop: Boolean,
    val cornerRadiusDp: Float,
)

private val COACH_MARK_STEPS = listOf(
    CoachMarkStep(
        target = CoachMarkTarget.TOP_BAR,
        title = "Top Control Bar",
        description = "Quickly adjust Aspect Ratio, Flash, White Balance, Film Grain, Halation, Noise Reduction, and Settings from the top edge.",
        anchorTop = true,
        cornerRadiusDp = 12f,
    ),
    CoachMarkStep(
        target = CoachMarkTarget.FILM_CANISTER,
        title = "Film Stock Explorer",
        description = "Tap the 35mm film canister at the bottom left to browse the full catalog of film emulsions, video LUTs, and custom .cube LUTs.",
        anchorTop = false,
        cornerRadiusDp = 18f,
    ),
    CoachMarkStep(
        target = CoachMarkTarget.MODE_ROW,
        title = "Format, Zoom & Camera",
        description = "Switch JPG/RAW (or MP4/DNG in Video), slide smoothly across optical focal stops, and flip between selfie and rear cameras on one row.",
        anchorTop = false,
        cornerRadiusDp = 18f,
    ),
    CoachMarkStep(
        target = CoachMarkTarget.ZOOM_SHUTTER,
        title = "Mode Toggle & Shutter",
        description = "Toggle PHOTO or VIDEO right above the shutter release. In Video mode, use the Dolly button to run smooth focus-locked zooms.",
        anchorTop = false,
        cornerRadiusDp = 24f,
    ),
)

/**
 * First-launch 4-step coach marks overlay with live measured spotlight cutouts
 * around the exact UI controls being introduced, plus Skip on every step.
 * Can be replayed anytime from Settings -> General -> Replay Camera Guide.
 */
@Composable
fun CameraCoachMarksOverlay(
    targetBounds: Map<CoachMarkTarget, Rect>,
    onComplete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var stepIndex by remember { mutableIntStateOf(0) }
    val step = COACH_MARK_STEPS[stepIndex]
    val isLast = stepIndex == COACH_MARK_STEPS.lastIndex
    val activeRect = targetBounds[step.target]

    Box(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = {},
            ),
    ) {
        // Spotlight dimmed scrim using offscreen compositing + BlendMode.Clear cutout
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
        ) {
            drawRect(color = Color(0xBD000000))
            if (activeRect != null && activeRect.width > 0f && activeRect.height > 0f) {
                val pad = 8.dp.toPx()
                val left = (activeRect.left - pad).coerceAtLeast(2.dp.toPx())
                val top = (activeRect.top - pad).coerceAtLeast(2.dp.toPx())
                val right = (activeRect.right + pad).coerceAtMost(size.width - 2.dp.toPx())
                val bottom = (activeRect.bottom + pad).coerceAtMost(size.height - 2.dp.toPx())
                val radius = CornerRadius(step.cornerRadiusDp.dp.toPx(), step.cornerRadiusDp.dp.toPx())

                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = Offset(left, top),
                    size = Size((right - left).coerceAtLeast(1f), (bottom - top).coerceAtLeast(1f)),
                    cornerRadius = radius,
                    blendMode = BlendMode.Clear,
                )
                drawRoundRect(
                    color = K1000WarmAmber,
                    topLeft = Offset(left, top),
                    size = Size((right - left).coerceAtLeast(1f), (bottom - top).coerceAtLeast(1f)),
                    cornerRadius = radius,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }

        // Card positioned opposite the spotlight so the highlighted control stays fully visible
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Horizontal),
                )
                .padding(horizontal = 20.dp),
        ) {
            AnimatedContent(
                targetState = stepIndex,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                label = "coachMarkStep",
                modifier = Modifier
                    .align(if (step.anchorTop) Alignment.TopCenter else Alignment.BottomCenter)
                    .padding(
                        top = if (step.anchorTop) 92.dp else 0.dp,
                        bottom = if (step.anchorTop) 0.dp else 258.dp,
                    )
                    .fillMaxWidth(),
            ) { idx ->
                val current = COACH_MARK_STEPS[idx]
                val cardShape = RoundedCornerShape(14.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(Color(0xF514161A))
                        .border(1.dp, K1000WarmAmber.copy(alpha = 0.72f), cardShape)
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "QUICK GUIDE · ${idx + 1}/${COACH_MARK_STEPS.size}",
                            color = K1000WarmAmber,
                            fontSize = 10.sp,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                        )
                        Text(
                            text = "SKIP",
                            color = K1000MutedInk,
                            fontSize = 10.sp,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(role = Role.Button, onClick = onComplete)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }

                    Text(
                        text = current.title,
                        color = K1000EngravedWhite,
                        fontSize = 20.sp,
                        fontFamily = Manrope,
                        fontWeight = FontWeight.Bold,
                    )

                    Text(
                        text = current.description,
                        color = Color(0xFFD2D7DE),
                        fontSize = 13.5.sp,
                        fontFamily = Manrope,
                        lineHeight = 19.sp,
                    )

                    Spacer(modifier = Modifier.height(2.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            COACH_MARK_STEPS.indices.forEach { dotIdx ->
                                Box(
                                    modifier = Modifier
                                        .size(width = if (dotIdx == idx) 18.dp else 6.dp, height = 6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (dotIdx == idx) K1000WarmAmber else Color(0xFF3E434B),
                                        ),
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(K1000WarmAmber)
                                .clickable(role = Role.Button) {
                                    if (isLast) onComplete() else stepIndex += 1
                                }
                                .padding(horizontal = 20.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (isLast) "DONE" else "NEXT",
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
    }
}
