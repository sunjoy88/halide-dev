package com.cinemacamera.app.ui

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * Mechanical 7-blade titanium iris splash overlay that settles on the HALIDE lockup,
 * then scales outward while twisting open its shutter leaves directly into the live camera UI.
 */
@Composable
fun ShutterSplashOverlay(
    visible: Boolean,
    onFinished: () -> Unit,
) {
    if (!visible) return

    val context = LocalContext.current
    val animScale = remember {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        }.getOrDefault(1f)
    }
    val reducedMotion = animScale <= 0.01f
    val introAlpha = remember { Animatable(0f) }
    val progress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        if (reducedMotion) {
            introAlpha.snapTo(1f)
            delay(200L)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 180),
            )
        } else {
            introAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 180, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)),
            )
            delay(320L)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 940,
                    easing = CubicBezierEasing(0.30f, 0f, 0.14f, 1f),
                ),
            )
        }
        onFinished()
    }

    val p = progress.value
    // Wordmark & ruler dissolve right as the titanium barrel begins swelling past the lower edge
    val lockupAlpha = (introAlpha.value * (1f - (p / 0.13f).coerceIn(0f, 1f))).coerceIn(0f, 1f)
    val lockupSlideDp = (1f - introAlpha.value) * 6f
    val shroudAlpha = if (reducedMotion) {
        (1f - p).coerceIn(0f, 1f)
    } else {
        (1f - ((p - 0.88f) / 0.12f).coerceIn(0f, 1f)).coerceIn(0f, 1f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .alpha(shroudAlpha)
            .pointerInput(Unit) { }
            .semantics { contentDescription = "Halide shutter opening" },
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
        ) {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val cy = h * 0.5f
            val baseBarrelR = 82.dp.toPx()
            val maxViewportR = hypot(cx, cy) * 1.52f

            val expandFraction = if (reducedMotion) 0f else p
            // Stage 1 swells the titanium barrel large before the 7 leaves fully retract past screen edges
            val radiusCurve = expandFraction * expandFraction * 0.58f + expandFraction * 0.42f
            val barrelR = baseBarrelR + (maxViewportR - baseBarrelR) * radiusCurve

            // Blades begin opening after the barrel starts swelling and stop at 0.71*barrelR inside the chamber
            val irisOpenFrac = ((expandFraction - 0.08f) / 0.80f).coerceIn(0f, 1f)
            val irisCurve = irisOpenFrac * (1f - 0.15f * (1f - irisOpenFrac))
            val bladeRotDeg = -38f * irisCurve
            val innerHoleR = barrelR * (0.26f + 0.455f * irisCurve)
            val portalRevealFrac = ((expandFraction - 0.04f) / 0.22f).coerceIn(0f, 1f)

            // 1. Matte brushed obsidian backdrop shroud matched to windowSplashScreenBackground (#0F1012)
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF15171B), Color(0xFF0F1012), Color(0xFF0A0B0D)),
                    center = Offset(cx, cy),
                    radius = hypot(w, h) * 0.65f,
                ),
            )

            // 2. Machined titanium & obsidian multi-stepped lens housing barrel
            drawShutterHousingBarrel(cx = cx, cy = cy, barrelR = barrelR)

            // 3. Articulated 7 brushed-steel mechanical iris blades twisting outward
            drawOpeningIrisBlades(
                cx = cx,
                cy = cy,
                barrelR = barrelR,
                innerHoleR = innerHoleR,
                bladeRotDeg = bladeRotDeg,
            )

            // 4. Cut out expanding live viewfinder portal inside the opening iris blades
            if (portalRevealFrac > 0.01f) {
                val revealR = innerHoleR * portalRevealFrac
                if (revealR > 1f) {
                    drawCircle(
                        color = Color.Transparent,
                        radius = revealR,
                        center = Offset(cx, cy),
                        blendMode = BlendMode.Clear,
                    )
                }
            }

            // 5. Crisp brushed-silver bevel rim framing the opening iris pupil
            drawCircle(
                color = Color(0xFFE1E5EB),
                radius = innerHoleR,
                center = Offset(cx, cy),
                style = Stroke(width = (1.6.dp.toPx() * (1f + expandFraction * 0.9f))),
            )
            drawCircle(
                color = BrassHighlight.copy(alpha = 0.25f),
                radius = innerHoleR + 1.8.dp.toPx(),
                center = Offset(cx, cy),
                style = Stroke(width = 0.9.dp.toPx()),
            )
        }

        // Centered HALIDE wordmark + optical calibration ruler below barrel (matches brand lockup)
        if (lockupAlpha > 0.01f) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset { IntOffset(0, (124.dp.toPx() + lockupSlideDp.dp.toPx()).roundToInt()) }
                    .alpha(lockupAlpha)
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "HALIDE",
                    color = InkEngraved,
                    fontSize = 32.sp,
                    fontFamily = BarlowCondensed,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 9.sp,
                    maxLines = 1,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Canvas(
                    modifier = Modifier
                        .width(176.dp)
                        .height(14.dp),
                ) {
                    val midY = size.height * 0.5f
                    val dotR = 1.6.dp.toPx()
                    drawCircle(color = InkMuted.copy(alpha = 0.7f), radius = dotR, center = Offset(dotR, midY))
                    drawCircle(color = InkMuted.copy(alpha = 0.7f), radius = dotR, center = Offset(size.width - dotR, midY))
                    drawLine(InkMuted.copy(alpha = 0.55f), Offset(8.dp.toPx(), midY), Offset(22.dp.toPx(), midY), strokeWidth = 1.dp.toPx())
                    drawLine(InkMuted.copy(alpha = 0.55f), Offset(size.width - 22.dp.toPx(), midY), Offset(size.width - 8.dp.toPx(), midY), strokeWidth = 1.dp.toPx())

                    val rulerStart = 28.dp.toPx()
                    val rulerEnd = size.width - 28.dp.toPx()
                    val tickCount = 24
                    for (i in 0..tickCount) {
                        val frac = i.toFloat() / tickCount
                        val tx = rulerStart + frac * (rulerEnd - rulerStart)
                        val isCenter = i == tickCount / 2
                        val isMajor = i % 4 == 0
                        val tickH = when {
                            isCenter -> 10.dp.toPx()
                            isMajor -> 7.dp.toPx()
                            else -> 4.dp.toPx()
                        }
                        drawLine(
                            color = if (isCenter) InkEngraved else InkMuted.copy(alpha = if (isMajor) 0.85f else 0.45f),
                            start = Offset(tx, midY - tickH * 0.5f),
                            end = Offset(tx, midY + tickH * 0.5f),
                            strokeWidth = if (isCenter) 1.5.dp.toPx() else 1.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                    // Subtle warm center witness tick matching rangefinder dial
                    drawCircle(color = BrassHighlight, radius = 1.2.dp.toPx(), center = Offset(size.width * 0.5f, size.height - 1.dp.toPx()))
                }
            }
        }
    }
}

private fun DrawScope.drawShutterHousingBarrel(
    cx: Float,
    cy: Float,
    barrelR: Float,
) {
    // Outer brushed titanium ring
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(Color(0xFF7D838E), Color(0xFF282B31), Color(0xFF606670)),
            start = Offset(cx - barrelR, cy - barrelR),
            end = Offset(cx + barrelR, cy + barrelR),
        ),
        radius = barrelR,
        center = Offset(cx, cy),
    )
    drawCircle(
        color = Color(0xFFD2D7DF),
        radius = barrelR - 1.dp.toPx(),
        center = Offset(cx, cy),
        style = Stroke(width = 1.6.dp.toPx()),
    )

    // Stepped dark anodized optical trench
    drawCircle(color = Color(0xFF17191D), radius = barrelR * 0.92f, center = Offset(cx, cy))
    drawCircle(
        color = Color(0xFF838994),
        radius = barrelR * 0.88f,
        center = Offset(cx, cy),
        style = Stroke(width = 1.3.dp.toPx()),
    )

    // Fine machined silver micro-knurled bezel ring
    val knurlCount = 108
    val rKIn = barrelR * 0.785f
    val rKOut = barrelR * 0.84f
    val toothStroke = (1.05.dp.toPx() * (barrelR / 82.dp.toPx()).coerceIn(1f, 3.2f))
    for (i in 0 until knurlCount) {
        val rad = i * 2.0 * PI / knurlCount
        val x1 = cx + (rKIn * cos(rad)).toFloat()
        val y1 = cy + (rKIn * sin(rad)).toFloat()
        val x2 = cx + (rKOut * cos(rad)).toFloat()
        val y2 = cy + (rKOut * sin(rad)).toFloat()
        drawLine(
            color = if (i % 2 == 0) Color(0xFFE3E7ED) else Color(0xFF6E747E),
            start = Offset(x1, y1),
            end = Offset(x2, y2),
            strokeWidth = toothStroke,
            cap = StrokeCap.Round,
        )
    }

    drawCircle(color = Color(0xFF0A0B0D), radius = barrelR * 0.76f, center = Offset(cx, cy))
    drawCircle(
        color = Color(0xFFC5CBD4),
        radius = barrelR * 0.765f,
        center = Offset(cx, cy),
        style = Stroke(width = 1.6.dp.toPx()),
    )
}

private fun DrawScope.drawOpeningIrisBlades(
    cx: Float,
    cy: Float,
    barrelR: Float,
    innerHoleR: Float,
    bladeRotDeg: Float,
) {
    val bladeChamberR = barrelR * 0.755f
    val chamberClip = Path().apply {
        addOval(
            androidx.compose.ui.geometry.Rect(
                left = cx - bladeChamberR,
                top = cy - bladeChamberR,
                right = cx + bladeChamberR,
                bottom = cy + bladeChamberR,
            ),
        )
    }
    clipPath(chamberClip) {
        val degToRad = (PI / 180.0)
        val rOut = barrelR * 1.12f
        val leafCount = 7
        for (k in 0 until leafCount) {
            val baseAngle = k * (360f / leafCount) + bladeRotDeg
            rotate(degrees = baseAngle, pivot = Offset(cx, cy)) {
                fun pt(deg: Float, radius: Float): Offset {
                    val rad = deg * degToRad
                    return Offset(
                        cx + (radius * sin(rad)).toFloat(),
                        cy - (radius * cos(rad)).toFloat(),
                    )
                }

                val pA = pt(-6f, innerHoleR)
                val pB = pt(56f, innerHoleR)
                val pABCtrl = pt(25f, innerHoleR * 1.03f)
                val pC = pt(102f, rOut)
                val pBCCtrl = pt(76f, innerHoleR * 0.36f + rOut * 0.64f)
                val pD = pt(34f, rOut)
                val pDACtrl = pt(16f, innerHoleR * 0.56f + rOut * 0.44f)

                val leafPath = Path().apply {
                    moveTo(pA.x, pA.y)
                    quadraticTo(pABCtrl.x, pABCtrl.y, pB.x, pB.y)
                    quadraticTo(pBCCtrl.x, pBCCtrl.y, pC.x, pC.y)
                    lineTo(pD.x, pD.y)
                    quadraticTo(pDACtrl.x, pDACtrl.y, pA.x, pA.y)
                    close()
                }

                // Brushed titanium blade face gradient
                drawPath(
                    path = leafPath,
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFF7B828D), Color(0xFF2B2F36), Color(0xFF5C626C)),
                        start = pA,
                        end = pC,
                    ),
                )
                // Shadow undercut + metallic edge highlight seam between overlapping leaves
                drawPath(
                    path = leafPath,
                    color = Color(0xFF0A0B0D),
                    style = Stroke(width = 2.6.dp.toPx()),
                )
                drawPath(
                    path = leafPath,
                    color = Color(0xFFD0D6DF).copy(alpha = 0.8f),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
        }
    }
}
