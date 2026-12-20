package com.cinemacamera.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class CoachMarkStep(
    val title: String,
    val description: String,
    val anchorTop: Boolean,
)

private val COACH_MARK_STEPS = listOf(
    CoachMarkStep(
        title = "Top Control Bar",
        description = "Quickly adjust Aspect Ratio, Flash, White Balance, Film Grain, Halation, Noise Reduction, and Settings from the top edge.",
        anchorTop = true,
    ),
    CoachMarkStep(
        title = "Film Stock Explorer",
        description = "Tap the 35mm film canister at the bottom left to browse the full catalog of film emulsions, video LUTs, and custom .cube LUTs.",
        anchorTop = false,
    ),
    CoachMarkStep(
        title = "Format, Mode & Camera",
        description = "Switch between JPG, RAW, or RAW+JPG on the left, toggle PHOTO or VIDEO in the center, and tap the camera icon on the right for selfie or rear lenses.",
        anchorTop = false,
    ),
    CoachMarkStep(
        title = "Zoom & Shutter",
        description = "Tap any focal stop or slide smoothly across the zoom bar, then press the shutter release. In Video mode, use the Dolly button to run camera moves.",
        anchorTop = false,
    ),
)

/**
 * First-launch 4-step coach marks overlay with a Skip button on every step.
 * Can be replayed anytime from Settings -> General -> Replay Camera Guide.
 */
@Composable
fun CameraCoachMarksOverlay(
    onComplete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var stepIndex by remember { mutableIntStateOf(0) }
    val step = COACH_MARK_STEPS[stepIndex]
    val isLast = stepIndex == COACH_MARK_STEPS.lastIndex

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xA6000000))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = {},
            )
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
                    top = if (step.anchorTop) 72.dp else 0.dp,
                    bottom = if (!step.anchorTop) 186.dp else 0.dp,
                ),
        ) { idx ->
            val current = COACH_MARK_STEPS[idx]
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xF015181C))
                    .border(1.dp, K1000WarmAmber.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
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
                        letterSpacing = 0.7.sp,
                    )
                    Text(
                        text = "SKIP",
                        color = K1000MutedInk,
                        fontSize = 10.sp,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable(role = Role.Button, onClick = onComplete)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                Text(
                    text = current.title,
                    color = K1000EngravedWhite,
                    fontSize = 16.sp,
                    fontFamily = Manrope,
                    fontWeight = FontWeight.SemiBold,
                )

                Text(
                    text = current.description,
                    color = Color(0xFFC5CBD4),
                    fontSize = 12.5.sp,
                    fontFamily = Manrope,
                    lineHeight = 18.sp,
                )

                Spacer(modifier = Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        COACH_MARK_STEPS.indices.forEach { dotIdx ->
                            val active = dotIdx == idx
                            Box(
                                modifier = Modifier
                                    .then(
                                        if (active) Modifier.width(16.dp).height(5.dp)
                                        else Modifier.size(5.dp),
                                    )
                                    .clip(CircleShape)
                                    .background(if (active) K1000WarmAmber else Color(0xFF424852)),
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(K1000WarmAmber)
                            .clickable(role = Role.Button) {
                                if (isLast) onComplete() else stepIndex += 1
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (isLast) "DONE" else "NEXT",
                            color = K1000OnWarmAmber,
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp,
                        )
                    }
                }
            }
        }
    }
}
