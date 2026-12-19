package com.cinemacamera.app.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cinemacamera.domain.FilmStock
import com.cinemacamera.domain.LogProfile
import java.net.URLEncoder
import java.util.Locale

/**
 * Unique, transparent-background 3D cylindrical 35mm film canister renderer.
 * Generates bespoke livery for every one of the 70 film stocks using its exact
 * catalog palette, brand geometry, crimped metal spool caps, velvet light trap,
 * emerging perforated film leader, and optional 3dp golden-yellow luminous glow.
 */
@Composable
fun FilmCanisterArtwork(
    stock: FilmStock,
    modifier: Modifier = Modifier,
    selectedGlow: Boolean = false,
    showLeader: Boolean = true,
    compact: Boolean = false,
) {
    val bgColor = remember(stock.badge.bgHex) { parseHexColor(stock.badge.bgHex, Color(0xFF282B30)) }
    val bandColor = remember(stock.badge.bandHex) { parseHexColor(stock.badge.bandHex, K1000GoldenYellow) }
    val accentColor = remember(stock.badge.accentHex) { parseHexColor(stock.badge.accentHex, K1000GoldenYellow) }
    val numBg = remember(stock.badge.numHex) { parseHexColor(stock.badge.numHex, Color(0xFF141517)) }
    val labelInk = remember(bgColor, stock.badge.textHex) {
        val candidate = parseHexColor(stock.badge.textHex, contrastForegroundFor(bgColor))
        if (kotlin.math.abs(candidate.luminance() - bgColor.luminance()) < 0.28f) {
            contrastForegroundFor(bgColor)
        } else {
            candidate
        }
    }
    val numInk = remember(numBg) { contrastForegroundFor(numBg) }
    val shortTitle = remember(stock.key, stock.name) { canisterDisplayTitle(stock) }
    val isoText = remember(stock.badge.numText, stock.boxIso) {
        stock.badge.numText.ifBlank { stock.boxIso.toString() }
    }
    val brandKey = remember(stock.brand) { stock.brand.uppercase(Locale.US) }

    Canvas(
        modifier = modifier.semantics {
            contentDescription = "${stock.fullName} 35mm film canister"
        },
    ) {
        val w = size.width
        val h = size.height
        val cx = if (showLeader && !compact) w * 0.56f else w * 0.5f

        val bodyW = (w * if (showLeader && !compact) 0.52f else 0.72f).coerceAtLeast(10f)
        val bodyH = h * 0.76f
        val bodyTop = h * 0.14f
        val bodyLeft = cx - bodyW * 0.5f
        val capH = (bodyH * 0.115f).coerceAtLeast(3f)
        val spindleW = bodyW * 0.36f
        val spindleH = h * 0.085f
        val spindleTop = bodyTop - spindleH * 0.85f
        val leaderW = bodyW * 0.36f
        val leaderLeft = bodyLeft - leaderW * 0.86f
        val leaderTop = bodyTop + capH * 1.15f
        val leaderBottom = bodyTop + bodyH - capH * 1.25f

        // 3dp golden-yellow luminous shadow tightly hugging the canister silhouette
        if (selectedGlow) {
            val glowColor = K1000GoldenYellow
            val spread3 = 3.dp.toPx()
            val outerBloom = 10.dp.toPx()

            // Soft radial ambient aura behind canister
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(
                        glowColor.copy(alpha = 0.42f),
                        glowColor.copy(alpha = 0.16f),
                        Color.Transparent,
                    ),
                    center = Offset(cx, bodyTop + bodyH * 0.5f),
                    radius = maxOf(bodyW, bodyH) * 0.78f,
                ),
                topLeft = Offset(cx - bodyW * 0.88f, bodyTop - outerBloom),
                size = Size(bodyW * 1.76f, bodyH + outerBloom * 2f),
            )

            // Crisp layered 3dp gold shadow directly behind body + spindle + leader
            listOf(
                outerBloom * 0.72f to 0.18f,
                spread3 * 1.65f to 0.34f,
                spread3 to 0.72f,
            ).forEach { (pad, alpha) ->
                if (showLeader && !compact) {
                    drawRoundRect(
                        color = glowColor.copy(alpha = alpha * 0.6f),
                        topLeft = Offset(leaderLeft - pad * 0.6f, leaderTop - pad * 0.5f),
                        size = Size(leaderW + pad * 1.2f, (leaderBottom - leaderTop) + pad),
                        cornerRadius = CornerRadius(4.dp.toPx() + pad, 4.dp.toPx() + pad),
                    )
                }
                drawRoundRect(
                    color = glowColor.copy(alpha = alpha),
                    topLeft = Offset(bodyLeft - pad, bodyTop - pad),
                    size = Size(bodyW + pad * 2f, bodyH + pad * 2f),
                    cornerRadius = CornerRadius(5.dp.toPx() + pad * 0.5f, 5.dp.toPx() + pad * 0.5f),
                )
                drawRoundRect(
                    color = glowColor.copy(alpha = alpha * 0.85f),
                    topLeft = Offset(cx - spindleW * 0.5f - pad * 0.5f, spindleTop - pad * 0.5f),
                    size = Size(spindleW + pad, spindleH + pad),
                    cornerRadius = CornerRadius(2.dp.toPx() + pad * 0.5f, 2.dp.toPx() + pad * 0.5f),
                )
            }
        }

        // Emerging 35mm perforated film leader tongue on the left side
        if (showLeader && !compact) {
            drawFilmLeaderTongue(
                leaderLeft = leaderLeft,
                leaderTop = leaderTop,
                leaderRight = bodyLeft + 2.dp.toPx(),
                leaderBottom = leaderBottom,
                mono = stock.mono,
                accentColor = accentColor,
            )
        }

        // Subtle dark velvet light-trap exit lip along left edge
        if (!compact) {
            val lipW = (bodyW * 0.08f).coerceAtLeast(2.dp.toPx())
            drawRoundRect(
                color = Color(0xFF0A0B0D),
                topLeft = Offset(bodyLeft - lipW * 0.55f, bodyTop + capH * 0.9f),
                size = Size(lipW, bodyH - capH * 1.8f),
                cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
            )
        }

        // Top rotating spool spindle knob
        val spindleRectLeft = cx - spindleW * 0.5f
        drawRoundRect(
            brush = Brush.horizontalGradient(
                0f to Color(0xFF141518),
                0.28f to Color(0xFF474A52),
                0.48f to Color(0xFF282A2F),
                0.85f to Color(0xFF111214),
                1f to Color(0xFF1E2024),
                startX = spindleRectLeft,
                endX = spindleRectLeft + spindleW,
            ),
            topLeft = Offset(spindleRectLeft, spindleTop),
            size = Size(spindleW, spindleH + 2.dp.toPx()),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
        )
        // Subtle knurl collar ring on spindle
        drawLine(
            color = Color(0x66FFFFFF),
            start = Offset(spindleRectLeft + 1.5.dp.toPx(), spindleTop + 1.2.dp.toPx()),
            end = Offset(spindleRectLeft + spindleW - 1.5.dp.toPx(), spindleTop + 1.2.dp.toPx()),
            strokeWidth = 0.8.dp.toPx(),
        )

        // Main cylindrical canister label body
        val labelTop = bodyTop + capH * 0.85f
        val labelH = bodyH - capH * 1.7f
        val bodyRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        drawRoundRect(
            color = bgColor,
            topLeft = Offset(bodyLeft, labelTop),
            size = Size(bodyW, labelH),
            cornerRadius = bodyRadius,
        )

        // Unique brand-specific geometric livery pattern
        drawBrandLivery(
            stock = stock,
            brandKey = brandKey,
            bodyLeft = bodyLeft,
            labelTop = labelTop,
            bodyW = bodyW,
            labelH = labelH,
            bandColor = bandColor,
            accentColor = accentColor,
            numBg = numBg,
        )

        // Cylindrical 3D specular highlight & core shadow wrap
        drawRect(
            brush = Brush.horizontalGradient(
                0.0f to Color(0x70000000),
                0.14f to Color(0x28000000),
                0.28f to Color(0x38FFFFFF),
                0.39f to Color(0x14FFFFFF),
                0.56f to Color.Transparent,
                0.78f to Color(0x32000000),
                0.93f to Color(0x7A000000),
                1.0f to Color(0x45FFFFFF),
                startX = bodyLeft,
                endX = bodyLeft + bodyW,
            ),
            topLeft = Offset(bodyLeft, labelTop),
            size = Size(bodyW, labelH),
        )

        // Crisp stock branding text (brand, name, ISO, process) for standard & mini canisters
        if (!compact) {
            drawCanisterTypography(
                brand = stock.brand,
                title = shortTitle,
                iso = isoText,
                process = stock.process,
                bodyLeft = bodyLeft,
                labelTop = labelTop,
                bodyW = bodyW,
                labelH = labelH,
                ink = labelInk,
                numBg = numBg,
                numInk = numInk,
                accentColor = accentColor,
            )
        } else {
            drawMiniCanisterMark(
                iso = isoText,
                bodyLeft = bodyLeft,
                labelTop = labelTop,
                bodyW = bodyW,
                labelH = labelH,
                numBg = numBg,
                numInk = numInk,
                labelInk = labelInk,
            )
        }

        // Top crimped metallic spool cap
        drawMetalCap(
            left = bodyLeft - 1.dp.toPx(),
            top = bodyTop,
            width = bodyW + 2.dp.toPx(),
            height = capH,
            isTop = true,
        )

        // Bottom crimped metallic spool cap
        drawMetalCap(
            left = bodyLeft - 1.dp.toPx(),
            top = bodyTop + bodyH - capH,
            width = bodyW + 2.dp.toPx(),
            height = capH,
            isTop = false,
        )
    }
}

private fun DrawScope.drawFilmLeaderTongue(
    leaderLeft: Float,
    leaderTop: Float,
    leaderRight: Float,
    leaderBottom: Float,
    mono: Boolean,
    accentColor: Color,
) {
    val lw = leaderRight - leaderLeft
    val lh = leaderBottom - leaderTop
    val path = Path().apply {
        moveTo(leaderRight, leaderTop)
        lineTo(leaderLeft + lw * 0.25f, leaderTop + lh * 0.04f)
        quadraticTo(leaderLeft - lw * 0.1f, leaderTop + lh * 0.22f, leaderLeft + lw * 0.04f, leaderTop + lh * 0.56f)
        quadraticTo(leaderLeft + lw * 0.08f, leaderBottom - lh * 0.08f, leaderLeft + lw * 0.42f, leaderBottom)
        lineTo(leaderRight, leaderBottom)
        close()
    }
    drawPath(
        path = path,
        brush = Brush.horizontalGradient(
            0f to if (mono) Color(0xFF3E3B39) else Color(0xFF5A3D28),
            0.55f to if (mono) Color(0xFF282728) else Color(0xFF3B2418),
            1f to Color(0xFF141112),
            startX = leaderLeft,
            endX = leaderRight,
        ),
    )
    drawPath(
        path = path,
        color = Color(0x38FFFFFF),
        style = Stroke(width = 0.7.dp.toPx()),
    )
    // Perforated sprocket holes along the tongue edge
    val holeCount = 6
    val holeW = (lw * 0.24f).coerceAtLeast(2.dp.toPx())
    val holeH = (lh / (holeCount * 2.1f)).coerceAtLeast(2.dp.toPx())
    for (i in 0 until holeCount) {
        val y = leaderTop + lh * 0.12f + i * (lh * 0.74f / holeCount)
        drawRoundRect(
            color = Color(0xAA08090B),
            topLeft = Offset(leaderLeft + lw * 0.26f, y),
            size = Size(holeW, holeH),
            cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
        )
    }
    // Subtle sheen streak hinting at emulsion tint
    drawLine(
        color = accentColor.copy(alpha = 0.25f),
        start = Offset(leaderLeft + lw * 0.62f, leaderTop + lh * 0.1f),
        end = Offset(leaderLeft + lw * 0.62f, leaderBottom - lh * 0.1f),
        strokeWidth = 1.dp.toPx(),
    )
}

private fun DrawScope.drawBrandLivery(
    stock: FilmStock,
    brandKey: String,
    bodyLeft: Float,
    labelTop: Float,
    bodyW: Float,
    labelH: Float,
    bandColor: Color,
    accentColor: Color,
    numBg: Color,
) {
    when {
        brandKey.contains("KODAK") -> {
            // Bold vertical/side stripe + top & bottom signature film bands
            drawRect(
                color = bandColor,
                topLeft = Offset(bodyLeft, labelTop),
                size = Size(bodyW, labelH * 0.18f),
            )
            drawRect(
                color = accentColor,
                topLeft = Offset(bodyLeft + bodyW * 0.78f, labelTop),
                size = Size(bodyW * 0.14f, labelH),
            )
            drawRect(
                color = bandColor.copy(alpha = 0.92f),
                topLeft = Offset(bodyLeft, labelTop + labelH * 0.84f),
                size = Size(bodyW, labelH * 0.16f),
            )
        }
        brandKey.contains("FUJI") -> {
            // Classic diagonal sweeping chevron ribbon across lower half
            drawRect(
                color = bandColor,
                topLeft = Offset(bodyLeft, labelTop + labelH * 0.64f),
                size = Size(bodyW, labelH * 0.36f),
            )
            val stripe = Path().apply {
                moveTo(bodyLeft, labelTop + labelH * 0.2f)
                lineTo(bodyLeft + bodyW, labelTop + labelH * 0.1f)
                lineTo(bodyLeft + bodyW, labelTop + labelH * 0.16f)
                lineTo(bodyLeft, labelTop + labelH * 0.26f)
                close()
            }
            drawPath(stripe, accentColor)
        }
        brandKey.contains("CINESTILL") -> {
            // Matte dark cinema body with crimson halation double-stripe & right bar
            drawRect(
                color = accentColor,
                topLeft = Offset(bodyLeft, labelTop + labelH * 0.11f),
                size = Size(bodyW, labelH * 0.08f),
            )
            drawRect(
                color = accentColor.copy(alpha = 0.85f),
                topLeft = Offset(bodyLeft, labelTop + labelH * 0.8f),
                size = Size(bodyW, labelH * 0.06f),
            )
            drawRect(
                color = Color(0xFF28282B),
                topLeft = Offset(bodyLeft + bodyW * 0.75f, labelTop + labelH * 0.22f),
                size = Size(bodyW * 0.2f, labelH * 0.54f),
            )
        }
        brandKey.contains("ILFORD") -> {
            // Architectural two-tone split with crisp vertical color-code stripe
            drawRect(
                color = bandColor,
                topLeft = Offset(bodyLeft, labelTop),
                size = Size(bodyW, labelH * 0.22f),
            )
            drawRect(
                color = accentColor,
                topLeft = Offset(bodyLeft + bodyW * 0.08f, labelTop + labelH * 0.22f),
                size = Size(bodyW * 0.12f, labelH * 0.78f),
            )
            drawRect(
                color = Color(0x22000000),
                topLeft = Offset(bodyLeft + bodyW * 0.2f, labelTop + labelH * 0.78f),
                size = Size(bodyW * 0.8f, labelH * 0.03f),
            )
        }
        brandKey.contains("AGFA") -> {
            // Signature diamond/diagonal red-orange band
            val ribbon = Path().apply {
                moveTo(bodyLeft, labelTop + labelH * 0.08f)
                lineTo(bodyLeft + bodyW, labelTop + labelH * 0.22f)
                lineTo(bodyLeft + bodyW, labelTop + labelH * 0.34f)
                lineTo(bodyLeft, labelTop + labelH * 0.2f)
                close()
            }
            drawPath(ribbon, accentColor)
            drawRect(
                color = bandColor,
                topLeft = Offset(bodyLeft, labelTop + labelH * 0.82f),
                size = Size(bodyW, labelH * 0.18f),
            )
        }
        else -> {
            // Rollei / Lomography / Specialty: bold geometric bands seeded by lookHash
            val topBandRatio = 0.14f + (kotlin.math.abs(stock.index) % 3) * 0.04f
            drawRect(
                color = bandColor,
                topLeft = Offset(bodyLeft, labelTop),
                size = Size(bodyW, labelH * topBandRatio),
            )
            drawRect(
                color = accentColor,
                topLeft = Offset(bodyLeft, labelTop + labelH * 0.74f),
                size = Size(bodyW, labelH * 0.11f),
            )
            drawRect(
                color = numBg.copy(alpha = 0.22f),
                topLeft = Offset(bodyLeft + bodyW * 0.7f, labelTop + labelH * topBandRatio),
                size = Size(bodyW * 0.3f, labelH * (0.74f - topBandRatio)),
            )
        }
    }
}

private fun DrawScope.drawMetalCap(
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    isTop: Boolean,
) {
    val rad = CornerRadius(1.8.dp.toPx(), 1.8.dp.toPx())
    drawRoundRect(
        brush = Brush.horizontalGradient(
            0.0f to Color(0xFF0E0F12),
            0.2f to Color(0xFF23252A),
            0.34f to Color(0xFF565A63),
            0.46f to Color(0xFF2A2C32),
            0.78f to Color(0xFF101114),
            0.94f to Color(0xFF34373D),
            1.0f to Color(0xFF141618),
            startX = left,
            endX = left + width,
        ),
        topLeft = Offset(left, top),
        size = Size(width, height),
        cornerRadius = rad,
    )
    // Metallic crimp bevel highlight
    val ridgeY = if (isTop) top + height - 1.5.dp.toPx() else top + 1.5.dp.toPx()
    drawLine(
        color = Color(0x66FFFFFF),
        start = Offset(left + 2.dp.toPx(), ridgeY),
        end = Offset(left + width - 2.dp.toPx(), ridgeY),
        strokeWidth = 0.8.dp.toPx(),
        cap = StrokeCap.Round,
    )
}

private fun DrawScope.drawCanisterTypography(
    brand: String,
    title: String,
    iso: String,
    process: String,
    bodyLeft: Float,
    labelTop: Float,
    bodyW: Float,
    labelH: Float,
    ink: Color,
    numBg: Color,
    numInk: Color,
    accentColor: Color,
) {
    val canvas = drawContext.canvas.nativeCanvas
    val centerTextX = bodyLeft + bodyW * 0.45f
    val maxTextW = bodyW * 0.72f

    // Brand caption near top
    val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink.copy(alpha = 0.9f).toArgb()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textSize = (bodyW * 0.14f).coerceIn(6f, 22f)
        letterSpacing = 0.08f
    }
    canvas.drawText(
        brand.uppercase(Locale.US).take(9),
        centerTextX,
        labelTop + labelH * 0.34f,
        brandPaint,
    )

    // Stock name centered cleanly across label
    var nameSize = (bodyW * 0.21f).coerceIn(8f, 34f)
    val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink.toArgb()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textSize = nameSize
    }
    while (namePaint.measureText(title) > maxTextW && nameSize > 6f) {
        nameSize -= 0.8f
        namePaint.textSize = nameSize
    }
    canvas.drawText(
        title,
        centerTextX,
        labelTop + labelH * 0.54f,
        namePaint,
    )

    // ISO badge chip inside lower label
    val badgeW = (bodyW * 0.48f).coerceAtLeast(14f)
    val badgeH = (labelH * 0.16f).coerceAtLeast(8f)
    val badgeLeft = centerTextX - badgeW * 0.5f
    val badgeTop = labelTop + labelH * 0.62f
    drawRoundRect(
        color = numBg,
        topLeft = Offset(badgeLeft, badgeTop),
        size = Size(badgeW, badgeH),
        cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
    )
    drawRoundRect(
        color = accentColor.copy(alpha = 0.65f),
        topLeft = Offset(badgeLeft, badgeTop),
        size = Size(badgeW, badgeH),
        cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
        style = Stroke(width = 0.6.dp.toPx()),
    )
    val isoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = numInk.toArgb()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textSize = (badgeH * 0.66f).coerceIn(5.5f, 20f)
    }
    canvas.drawText(
        iso.take(5),
        centerTextX,
        badgeTop + badgeH * 0.74f,
        isoPaint,
    )

    // Tiny technical footer (`36 EXP · C-41`)
    val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink.copy(alpha = 0.72f).toArgb()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        textSize = (bodyW * 0.095f).coerceIn(4.5f, 15f)
    }
    canvas.drawText(
        "36 EXP · ${process.uppercase(Locale.US)}",
        centerTextX,
        labelTop + labelH * 0.92f,
        subPaint,
    )
}

private fun DrawScope.drawMiniCanisterMark(
    iso: String,
    bodyLeft: Float,
    labelTop: Float,
    bodyW: Float,
    labelH: Float,
    numBg: Color,
    numInk: Color,
    labelInk: Color,
) {
    val badgeW = bodyW * 0.74f
    val badgeH = labelH * 0.34f
    val left = bodyLeft + (bodyW - badgeW) * 0.5f
    val top = labelTop + (labelH - badgeH) * 0.5f
    drawRoundRect(
        color = numBg,
        topLeft = Offset(left, top),
        size = Size(badgeW, badgeH),
        cornerRadius = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx()),
    )
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = numInk.toArgb()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textSize = (badgeH * 0.72f).coerceIn(6f, 16f)
    }
    drawContext.canvas.nativeCanvas.drawText(
        iso.take(4),
        bodyLeft + bodyW * 0.5f,
        top + badgeH * 0.76f,
        paint,
    )
    // Tiny top mark
    drawLine(
        color = labelInk.copy(alpha = 0.65f),
        start = Offset(bodyLeft + bodyW * 0.22f, labelTop + labelH * 0.22f),
        end = Offset(bodyLeft + bodyW * 0.78f, labelTop + labelH * 0.22f),
        strokeWidth = 0.9.dp.toPx(),
    )
}

private fun canisterDisplayTitle(stock: FilmStock): String = stock.name.uppercase(Locale.US)
    .replace("CINESTILL ", "")
    .replace("FUJICHROME ", "")
    .replace("FUJIFILM ", "")
    .replace("FUJICOLOR ", "")
    .replace("KODAK ", "")
    .replace("ILFORD ", "")
    .replace("LOMOGRAPHY ", "")
    .replace("AEROCHROME III", "AERO III")
    .replace("X-PRO SLIDE 200", "X-PRO")
    .replace("HP5 PLUS", "HP5+")
    .replace("FP4 PLUS", "FP4+")
    .replace("PAN F PLUS", "PAN F")
    .replace("RETRO 100 TONAL", "RETRO 100")
    .replace("ELITE COLOR ", "ELITE ")
    .replace("ELITE CHROME ", "E-CHROME ")
    .trim()
    .take(10)

/**
 * Clean line-icon representation of a 35mm film canister for generic/stock/custom LUTs
 * and Video LUT log profiles, with optional 3dp golden-yellow luminous shadow when selected.
 */
@Composable
fun StockFilmCanisterIcon(
    modifier: Modifier = Modifier,
    selectedGlow: Boolean = false,
    tint: Color = if (selectedGlow) K1000GoldenYellow else Color(0xFFCFD4DC),
    iconSize: Dp = 44.dp,
) {
    Box(
        modifier = modifier.semantics { contentDescription = "Stock film canister" },
        contentAlignment = Alignment.Center,
    ) {
        if (selectedGlow) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val spread = 3.dp.toPx()
                val cw = size.width * 0.46f
                val ch = size.height * 0.70f
                val left = (size.width - cw) * 0.5f
                val top = (size.height - ch) * 0.5f
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            K1000GoldenYellow.copy(alpha = 0.40f),
                            K1000GoldenYellow.copy(alpha = 0.14f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.5f),
                        radius = maxOf(cw, ch) * 0.85f,
                    ),
                )
                drawRoundRect(
                    color = K1000GoldenYellow.copy(alpha = 0.42f),
                    topLeft = Offset(left - spread, top - spread),
                    size = Size(cw + spread * 2f, ch + spread * 2f),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                )
            }
        }
        Icon(
            imageVector = MFilmIcons.FilmCanisterOutline,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .size(iconSize)
                .padding(2.dp),
        )
    }
}

/** Rich technical & historical metadata rendered in the Film Details bottom sheet. */
data class FilmEmulsionMetadata(
    val title: String,
    val subtitle: String,
    val manufacturer: String,
    val colorProfile: String,
    val grain: String,
    val halation: String,
    val contrast: String,
    val chemicalProcess: String,
    val yearOfRelease: String,
    val countryOfOrigin: String,
    val bestLighting: String,
    val emulsionNotes: String,
    val readMoreUrl: String,
)

fun resolveFilmMetadata(stock: FilmStock): FilmEmulsionMetadata {
    val k = stock.key.lowercase(Locale.US)
    val brandUpper = stock.brand.uppercase(Locale.US)

    val manufacturer = when {
        brandUpper.contains("KODAK") -> "EASTMAN KODAK"
        brandUpper.contains("FUJI") -> "FUJIFILM CORP."
        brandUpper.contains("ILFORD") -> "HARMAN / ILFORD"
        brandUpper.contains("CINESTILL") -> "CINESTILL FILM"
        brandUpper.contains("AGFA") -> "AGFAPHOTO"
        brandUpper.contains("ROLLEI") -> "ROLLEI / MACO"
        brandUpper.contains("LOMO") -> "LOMOGRAPHY"
        else -> brandUpper
    }

    val country = when {
        brandUpper.contains("KODAK") || brandUpper.contains("CINESTILL") -> "UNITED STATES"
        brandUpper.contains("FUJI") -> "JAPAN"
        brandUpper.contains("ILFORD") -> "UNITED KINGDOM"
        brandUpper.contains("AGFA") || brandUpper.contains("ROLLEI") -> "GERMANY"
        brandUpper.contains("LOMO") -> "AUSTRIA"
        else -> "INTERNATIONAL"
    }

    val grainLabel = when {
        stock.grain < 0.14f -> "ULTRA-FINE"
        stock.grain < 0.28f -> "FINE"
        stock.grain < 0.48f -> "MEDIUM"
        else -> "PRONOUNCED"
    }

    val halationLabel = when {
        stock.halation < 0.08f -> "NONE"
        stock.halation < 0.24f -> "MINIMAL"
        stock.halation < 0.45f -> "MODERATE"
        else -> "STRONG RED GLOW"
    }

    val chemProcess = when (stock.process.uppercase(Locale.US)) {
        "C-41" -> if (stock.mono) "C-41 CHROMOGENIC" else "C-41 COLOR NEG"
        "E-6" -> "E-6 SLIDE POS"
        "K-14" -> "K-14 KODACHROME"
        "X-PRO" -> "CROSS-PROCESS"
        "B&W" -> "B&W NEGATIVE"
        else -> stock.process.uppercase(Locale.US)
    }

    val colorProfile = when {
        k.contains("portra") -> "WARM NATURAL"
        k.contains("gold") -> "GOLDEN WARM"
        k.contains("ektar") -> "VIVID SATURATED"
        k.contains("cinestill") || k.contains("800t") || k.contains("400t") -> "TUNGSTEN COOL"
        k.contains("velvia") -> "ULTRA-VIVID"
        k.contains("provia") -> "NEUTRAL CRISP"
        k.contains("astia") -> "SOFT PASTEL"
        k.contains("kodachrome") -> "RICH ARCHIVAL"
        k.contains("aerochrome") -> "IR FALSE-COLOR"
        k.contains("redscale") -> "AMBER-CRIMSON"
        k.contains("superia") || k.contains("pro400h") || k.contains("pro160") -> "COOL EMERALD"
        k.contains("xpro") -> "SHIFTED CYAN"
        stock.mono -> "MONOCHROME TONE"
        stock.slide -> "RICH REVERSAL"
        else -> "CLASSIC BALANCED"
    }

    val contrast = when {
        k.contains("portra") || k.contains("astia") -> "MEDIUM-SOFT"
        k.contains("velvia") || k.contains("trix") || k.contains("ortho") || k.contains("aerochrome") -> "HIGH"
        k.contains("ektar") || k.contains("kodachrome") || k.contains("cinestill") -> "MEDIUM-HIGH"
        stock.slide -> "MEDIUM-HIGH"
        stock.mono && stock.boxIso <= 100 -> "HIGH"
        else -> "MEDIUM"
    }

    val year = KNOWN_RELEASE_YEARS[k] ?: when {
        k.contains("portra") -> "1998"
        k.contains("superia") -> "1998"
        k.contains("provia") -> "1994"
        k.contains("velvia") -> "1990"
        k.contains("kodachrome") -> "1974"
        k.contains("ektachrome") || k.contains("e100") -> "1999"
        k.contains("cinestill") -> "2013"
        k.contains("delta") -> "1990"
        k.contains("tmax") -> "1986"
        k.contains("retro") -> "2008"
        stock.brand.uppercase(Locale.US).contains("LOMO") -> "2010"
        else -> "1995"
    }

    val bestLighting = when {
        k.contains("portra") -> "Daylight, golden hour, and open shade portraits with wide dynamic range."
        k.contains("cinestill") || k.contains("800t") || k.contains("400t") -> "Night streets, neon signage, tungsten interiors, and moody cinematic scenes."
        k.contains("velvia") -> "Sunrise landscapes, lush foliage, and tripod-mounted scenes with rich light."
        k.contains("ektar") -> "Bright noon travel, bold architecture, deserts, and vivid coastal light."
        k.contains("gold") -> "Warm afternoon sunlight, everyday documentary, and nostalgic street scenes."
        k.contains("hp5") || k.contains("trix") -> "High-contrast street photography, overcast reportage, and push-processed nights."
        k.contains("aerochrome") -> "Sunlit green canopies, parks, and bright daylight landscapes for crimson foliage."
        k.contains("kodachrome") -> "Crisp sunny daylight, Americana architecture, and warm afternoon light."
        stock.balanceKelvin <= 3600 -> "Artificial tungsten lighting, blue hour cityscapes, and indoor cinema setups."
        stock.mono -> "Directional side-light, dramatic shadows, textured architecture, and candid portraits."
        stock.slide -> "Evenly metered daylight with subtle highlights and crisp color separation."
        else -> "Balanced daylight, golden hour exteriors, and versatile everyday documentary shooting."
    }

    val emulsionNotes = stock.desc.takeIf { it.length > 28 } ?: when {
        k.contains("portra") -> "Renowned for faithful skin tones, smooth highlight roll-off, and remarkable overexposure latitude."
        k.contains("cinestill") -> "Remjet-free motion picture emulsion tuned for tungsten balance with signature red halation around bright lights."
        k.contains("velvia") -> "Legendary daylight reversal film prized for razor-sharp grain, deep blacks, and saturated hues."
        k.contains("hp5") -> "Flexible cubic-grain monochrome staple offering broad tonal range and forgiving push-processing latitude."
        k.contains("trix") -> "Iconic classic grain black-and-white emulsion with punchy midtones and unmistakable documentary grit."
        k.contains("ektar") -> "Ultra-fine grain color negative emulsion delivering high micro-contrast and vibrant primary colors."
        stock.desc.isNotBlank() -> "${stock.desc}. Tuned to emulate ${stock.fullName}'s signature tonal curve and ${stock.process} response."
        else -> "Emulates ${stock.fullName} with authentic grain structure, spectral balance, and ${stock.process} density curve."
    }

    val encoded = URLEncoder.encode("${stock.fullName} film stock", "UTF-8")
    return FilmEmulsionMetadata(
        title = stock.fullName.uppercase(Locale.US),
        subtitle = "ISO ${stock.boxIso} · ${stock.process.uppercase(Locale.US)}",
        manufacturer = manufacturer,
        colorProfile = colorProfile,
        grain = grainLabel,
        halation = halationLabel,
        contrast = contrast,
        chemicalProcess = chemProcess,
        yearOfRelease = year,
        countryOfOrigin = country,
        bestLighting = bestLighting,
        emulsionNotes = emulsionNotes,
        readMoreUrl = "https://en.wikipedia.org/w/index.php?search=$encoded",
    )
}

fun resolveVideoLutMetadata(profile: LogProfile): FilmEmulsionMetadata = when (profile) {
    LogProfile.CINE_FLAT -> FilmEmulsionMetadata(
        title = "CINE FLAT LOG",
        subtitle = "VIDEO LUT · LOG",
        manufacturer = "HALIDE PIPELINE",
        colorProfile = "LOW-CONTRAST LOG",
        grain = "NONE",
        halation = "NONE",
        contrast = "FLAT / WIDE DR",
        chemicalProcess = "DIGITAL LOG CURVE",
        yearOfRelease = "2024",
        countryOfOrigin = "PIPELINE",
        bestLighting = "High-contrast outdoor cinema scenes where maximum shadow and highlight retention matters.",
        emulsionNotes = "Neutral flattened gamma preserving highlight roll-off for flexible downstream color grading in post.",
        readMoreUrl = "https://en.wikipedia.org/wiki/Log_profile",
    )
    LogProfile.CINE_STD -> FilmEmulsionMetadata(
        title = "CINE STANDARD",
        subtitle = "VIDEO LUT · REC",
        manufacturer = "HALIDE PIPELINE",
        colorProfile = "CINEMATIC NEUTRAL",
        grain = "NONE",
        halation = "NONE",
        contrast = "BALANCED",
        chemicalProcess = "DIGITAL GAMMA",
        yearOfRelease = "2024",
        countryOfOrigin = "PIPELINE",
        bestLighting = "Run-and-gun interviews, mixed daylight interiors, and fast turnaround video delivery.",
        emulsionNotes = "Balanced filmic toe and shoulder tuned for pleasing contrast straight out of camera with minimal grading.",
        readMoreUrl = "https://en.wikipedia.org/wiki/Color_grading",
    )
    LogProfile.REC709 -> FilmEmulsionMetadata(
        title = "REC.709 BROADCAST",
        subtitle = "VIDEO LUT · 709",
        manufacturer = "ITU-R BT.709",
        colorProfile = "STANDARD GAMUT",
        grain = "NONE",
        halation = "NONE",
        contrast = "STANDARD",
        chemicalProcess = "BT.709 TRANSFORM",
        yearOfRelease = "1990",
        countryOfOrigin = "INTERNATIONAL",
        bestLighting = "Well-lit studio setups, web publishing, and direct display-ready playback.",
        emulsionNotes = "Industry-standard broadcast color space mapping sensor data directly for accurate SDR monitors and mobile screens.",
        readMoreUrl = "https://en.wikipedia.org/wiki/Rec._709",
    )
    LogProfile.ACES_CCT -> FilmEmulsionMetadata(
        title = "ACES CCT",
        subtitle = "VIDEO LUT · ACES",
        manufacturer = "ACADEMY ACES",
        colorProfile = "WIDE GAMUT AP1",
        grain = "NONE",
        halation = "NONE",
        contrast = "LOGARITHMIC",
        chemicalProcess = "ACES 1.3 AP1",
        yearOfRelease = "2014",
        countryOfOrigin = "UNITED STATES",
        bestLighting = "Multi-camera narrative shoots and HDR mastering workflows requiring strict color matching.",
        emulsionNotes = "Quasi-logarithmic encoding tailored for colorists working with lift/gamma/gain wheels inside ACES pipelines.",
        readMoreUrl = "https://en.wikipedia.org/wiki/Academy_Color_Encoding_System",
    )
}

fun resolveCustomLutMetadata(lutName: String): FilmEmulsionMetadata {
    val cleanName = lutName.substringBeforeLast('.').ifBlank { lutName }
    val encoded = URLEncoder.encode("3D LUT color grading", "UTF-8")
    return FilmEmulsionMetadata(
        title = cleanName.uppercase(Locale.US),
        subtitle = "CUSTOM LUT · .CUBE",
        manufacturer = "USER IMPORTED",
        colorProfile = "3D COLOR TABLE",
        grain = "NONE",
        halation = "NONE",
        contrast = "CUSTOM CURVE",
        chemicalProcess = "3D .CUBE LUT",
        yearOfRelease = "CUSTOM",
        countryOfOrigin = "LOCAL FILE",
        bestLighting = "Match exposure and white balance to the camera profile your custom .cube LUT was authored for.",
        emulsionNotes = "User-imported 3D lookup table stored locally on device. Select from Custom or import another .cube file anytime.",
        readMoreUrl = "https://en.wikipedia.org/w/index.php?search=$encoded",
    )
}

private val KNOWN_RELEASE_YEARS = mapOf(
    "portra400" to "1998",
    "portra160" to "1998",
    "portra800" to "1998",
    "portra160nc" to "1998",
    "portra160vc" to "1998",
    "portra400nc" to "1998",
    "portra400vc" to "1998",
    "portra400uc" to "2002",
    "ektar100" to "2008",
    "gold200" to "1988",
    "superia400" to "1998",
    "superia100" to "1998",
    "superia200" to "1998",
    "superia800" to "1999",
    "superia1600" to "1998",
    "velvia50" to "1990",
    "velvia100" to "2003",
    "provia100f" to "1999",
    "provia400f" to "2001",
    "provia400x" to "2006",
    "astia100f" to "2003",
    "sensia100" to "1997",
    "hp5" to "1989",
    "fp4" to "1990",
    "panf50" to "1992",
    "xp2" to "1998",
    "trix400" to "1954",
    "tmax100" to "1986",
    "tmax400" to "1986",
    "tmax3200" to "1988",
    "bw400cn" to "2004",
    "hie" to "1968",
    "cinestill800t" to "2013",
    "cinestill400t" to "2022",
    "kodachrome25" to "1974",
    "kodachrome64" to "1974",
    "kodachrome200" to "1986",
    "pro400h" to "2004",
    "pro160c" to "2004",
    "pro800z" to "2004",
    "reala100" to "1989",
    "acros100" to "2000",
    "neopan1600" to "1987",
    "delta100" to "1992",
    "delta400" to "1990",
    "delta3200" to "1998",
    "apx25" to "1989",
    "apx100" to "1989",
    "vista200" to "2001",
    "precisa100" to "2000",
    "aerochrome" to "1963",
    "redscale100" to "2007",
    "lomochrome92" to "2023",
    "xproslide200" to "2009",
    "ir400" to "2006",
    "retro80s" to "2008",
    "ortho25" to "2006",
)
