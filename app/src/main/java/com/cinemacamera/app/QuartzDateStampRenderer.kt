package com.cinemacamera.app

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.cinemacamera.domain.DateStampFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-JVM date-stamp formatting helper so unit tests can verify all five
 * quartz date-back formats deterministically without Android framework classes.
 */
object DateStampFormatter {

    fun format(
        timestampMs: Long,
        format: DateStampFormat,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val sdf = SimpleDateFormat(format.pattern, Locale.US).apply {
            this.timeZone = timeZone
        }
        val raw = sdf.format(Date(timestampMs))
        return if (format == DateStampFormat.DD_MONTH_YYYY) {
            raw.uppercase(Locale.US)
        } else {
            raw
        }
    }

    /** Parses EXIF `DateTimeOriginal` (`yyyy:MM:dd HH:mm:ss`) into epoch millis if valid. */
    fun parseExifTimestampMs(
        exifDateTime: String?,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Long? {
        if (exifDateTime.isNullOrBlank()) return null
        return runCatching {
            val sdf = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).apply {
                this.timeZone = timeZone
                isLenient = false
            }
            sdf.parse(exifDateTime.trim())?.time
        }.getOrNull()
    }
}

/**
 * Authentic 1990s quartz LED date-back renderer.
 *
 * Draws chamfered 7-segment numerals (0-9) and matching 14-segment uppercase letters
 * (for `dd-month-yyyy`), plus `/` and `-` separators, using a 3-layer photographic
 * orange-red emulsion halation stack (wide crimson outer bloom, fiery LED orange halo,
 * and incandescent amber-orange core).
 */
object QuartzDateStampRenderer {

    // Segment bit masks for 14-segment + 7-segment LED cell:
    //  ---A---
    // |\  |  /|
    // F H I J B
    // |  \|/  |
    //  -G1-G2-
    // |  /|\  |
    // E K L M C
    // |/  |  \|
    //  ---D---
    private const val SEG_A = 1 shl 0
    private const val SEG_B = 1 shl 1
    private const val SEG_C = 1 shl 2
    private const val SEG_D = 1 shl 3
    private const val SEG_E = 1 shl 4
    private const val SEG_F = 1 shl 5
    private const val SEG_G1 = 1 shl 6
    private const val SEG_G2 = 1 shl 7
    private const val SEG_G = SEG_G1 or SEG_G2
    private const val SEG_H = 1 shl 8   // top-left diagonal
    private const val SEG_I = 1 shl 9   // top-center vertical
    private const val SEG_J = 1 shl 10  // top-right diagonal
    private const val SEG_K = 1 shl 11  // bottom-left diagonal
    private const val SEG_L = 1 shl 12  // bottom-center vertical
    private const val SEG_M = 1 shl 13  // bottom-right diagonal

    private val GLYPH_MASKS: Map<Char, Int> = mapOf(
        // Classic 7-segment quartz numerals
        '0' to (SEG_A or SEG_B or SEG_C or SEG_D or SEG_E or SEG_F),
        '1' to (SEG_B or SEG_C),
        '2' to (SEG_A or SEG_B or SEG_G or SEG_E or SEG_D),
        '3' to (SEG_A or SEG_B or SEG_G or SEG_C or SEG_D),
        '4' to (SEG_F or SEG_G or SEG_B or SEG_C),
        '5' to (SEG_A or SEG_F or SEG_G or SEG_C or SEG_D),
        '6' to (SEG_A or SEG_F or SEG_G or SEG_E or SEG_C or SEG_D),
        '7' to (SEG_A or SEG_B or SEG_C),
        '8' to (SEG_A or SEG_B or SEG_C or SEG_D or SEG_E or SEG_F or SEG_G),
        '9' to (SEG_A or SEG_B or SEG_C or SEG_D or SEG_F or SEG_G),

        // 14-segment uppercase letters (covers all month abbreviations & general labels)
        'A' to (SEG_A or SEG_B or SEG_C or SEG_E or SEG_F or SEG_G),
        'B' to (SEG_A or SEG_B or SEG_C or SEG_D or SEG_I or SEG_L or SEG_G2),
        'C' to (SEG_A or SEG_D or SEG_E or SEG_F),
        'D' to (SEG_A or SEG_B or SEG_C or SEG_D or SEG_I or SEG_L),
        'E' to (SEG_A or SEG_D or SEG_E or SEG_F or SEG_G1),
        'F' to (SEG_A or SEG_E or SEG_F or SEG_G1),
        'G' to (SEG_A or SEG_C or SEG_D or SEG_E or SEG_F or SEG_G2),
        'H' to (SEG_B or SEG_C or SEG_E or SEG_F or SEG_G),
        'I' to (SEG_A or SEG_D or SEG_I or SEG_L),
        'J' to (SEG_B or SEG_C or SEG_D or SEG_E),
        'K' to (SEG_E or SEG_F or SEG_G1 or SEG_J or SEG_M),
        'L' to (SEG_D or SEG_E or SEG_F),
        'M' to (SEG_B or SEG_C or SEG_E or SEG_F or SEG_H or SEG_J),
        'N' to (SEG_B or SEG_C or SEG_E or SEG_F or SEG_H or SEG_M),
        'O' to (SEG_A or SEG_B or SEG_C or SEG_D or SEG_E or SEG_F),
        'P' to (SEG_A or SEG_B or SEG_E or SEG_F or SEG_G),
        'Q' to (SEG_A or SEG_B or SEG_C or SEG_D or SEG_E or SEG_F or SEG_M),
        'R' to (SEG_A or SEG_B or SEG_E or SEG_F or SEG_G or SEG_M),
        'S' to (SEG_A or SEG_F or SEG_G or SEG_C or SEG_D),
        'T' to (SEG_A or SEG_I or SEG_L),
        'U' to (SEG_B or SEG_C or SEG_D or SEG_E or SEG_F),
        'V' to (SEG_E or SEG_F or SEG_J or SEG_K),
        'W' to (SEG_B or SEG_C or SEG_E or SEG_F or SEG_K or SEG_M),
        'X' to (SEG_H or SEG_J or SEG_K or SEG_M),
        'Y' to (SEG_H or SEG_J or SEG_L),
        'Z' to (SEG_A or SEG_D or SEG_J or SEG_K),

        // Separators
        '-' to SEG_G,
        '/' to (SEG_J or SEG_K),
    )

    /**
     * Imprints the retro glowing quartz LED date stamp in the bottom-right corner
     * of [photoBounds] on [canvas].
     */
    fun drawOnPhoto(
        canvas: Canvas,
        photoBounds: RectF,
        dateText: String,
    ) {
        val text = dateText.trim().uppercase(Locale.US)
        if (text.isEmpty() || photoBounds.width() <= 0f || photoBounds.height() <= 0f) return

        val shortSide = min(photoBounds.width(), photoBounds.height())
        val marginRight = shortSide * 0.052f
        val marginBottom = shortSide * 0.050f

        var charH = (shortSide * 0.044f).coerceAtLeast(16f)
        val maxSpanWidth = photoBounds.width() * 0.48f
        val rawWidth = measureTextWidth(text, charH)
        if (rawWidth > maxSpanWidth && rawWidth > 0f) {
            charH *= (maxSpanWidth / rawWidth)
        }

        val totalW = measureTextWidth(text, charH)
        val startX = (photoBounds.right - marginRight - totalW).coerceAtLeast(photoBounds.left + marginRight * 0.5f)
        val topY = (photoBounds.bottom - marginBottom - charH).coerceAtLeast(photoBounds.top + marginBottom * 0.5f)

        drawQuartzString(canvas, text, startX, topY, charH)
    }

    /**
     * Renders a standalone dark-backdrop preview of the quartz LED date stamp for Settings.
     */
    fun renderPreviewBitmap(
        width: Int,
        height: Int,
        dateText: String,
    ): Bitmap {
        val safeW = width.coerceAtLeast(320)
        val safeH = height.coerceAtLeast(72)
        val out = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        // Deep darkroom film-edge backdrop with subtle warm radial ambient lift behind LEDs
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(9, 10, 12)
        }
        canvas.drawRect(0f, 0f, safeW.toFloat(), safeH.toFloat(), bgPaint)

        val text = dateText.trim().uppercase(Locale.US)
        if (text.isEmpty()) return out

        val padX = safeW * 0.07f
        var charH = safeH * 0.44f
        val maxW = safeW - padX * 2f
        val measured = measureTextWidth(text, charH)
        if (measured > maxW && measured > 0f) {
            charH *= (maxW / measured)
        }
        val finalW = measureTextWidth(text, charH)
        val startX = (safeW - finalW) * 0.5f
        val topY = (safeH - charH) * 0.5f

        // Subtle red-orange emulsion bounce on the darkroom backdrop
        val glowCenterX = safeW * 0.5f
        val glowCenterY = safeH * 0.5f
        val ambientPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                glowCenterX,
                glowCenterY,
                max(finalW * 0.65f, charH * 1.4f),
                intArrayOf(Color.argb(46, 255, 68, 12), Color.argb(0, 255, 48, 8)),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, safeW.toFloat(), safeH.toFloat(), ambientPaint)

        drawQuartzString(canvas, text, startX, topY, charH)
        return out
    }

    private fun charAdvanceWidth(ch: Char, charH: Float): Float = when (ch) {
        ' ' -> charH * 0.34f
        '\'' -> charH * 0.24f
        '-' -> charH * 0.46f
        '/' -> charH * 0.50f
        else -> charH * 0.56f
    }

    private fun charSpacing(charH: Float): Float = charH * 0.20f

    private fun measureTextWidth(text: String, charH: Float): Float {
        if (text.isEmpty()) return 0f
        val gap = charSpacing(charH)
        var total = 0f
        for (i in text.indices) {
            total += charAdvanceWidth(text[i], charH)
            if (i < text.lastIndex) total += gap
        }
        return total
    }

    private fun drawQuartzString(
        canvas: Canvas,
        text: String,
        startX: Float,
        topY: Float,
        charH: Float,
    ) {
        val thickness = (charH * 0.135f).coerceAtLeast(1.8f)
        val gap = charSpacing(charH)
        val combinedPath = Path()

        var cursorX = startX
        for (ch in text) {
            val cellW = charAdvanceWidth(ch, charH)
            appendGlyphToPath(combinedPath, ch, cursorX, topY, cellW, charH, thickness)
            cursorX += cellW + gap
        }

        // Subtle slight italic slant (~4 degrees) matching real quartz LED date backs
        canvas.save()
        canvas.skew(-0.045f, 0f)
        val skewCompX = topY * 0.045f
        canvas.translate(skewCompX, 0f)

        // Pass 1: Wide crimson-orange photographic halation bloom into the film emulsion
        val outerGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 224, 38, 6)
            style = Paint.Style.FILL_AND_STROKE
            strokeWidth = thickness * 0.72f
            strokeJoin = Paint.Join.ROUND
            maskFilter = BlurMaskFilter((thickness * 2.5f).coerceAtLeast(2f), BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawPath(combinedPath, outerGlowPaint)

        // Pass 2: Tight fiery orange LED halo
        val midGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(235, 255, 76, 12)
            style = Paint.Style.FILL_AND_STROKE
            strokeWidth = thickness * 0.26f
            strokeJoin = Paint.Join.ROUND
            maskFilter = BlurMaskFilter((thickness * 0.95f).coerceAtLeast(1.2f), BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawPath(combinedPath, midGlowPaint)

        // Pass 3: Crisp incandescent orange-amber LED segment core
        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 138, 36)
            style = Paint.Style.FILL
        }
        canvas.drawPath(combinedPath, corePaint)

        // Pass 4: Subtle hot filament highlight along center of each segment
        val hotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(135, 255, 206, 112)
            style = Paint.Style.FILL
            maskFilter = BlurMaskFilter((thickness * 0.35f).coerceAtLeast(0.6f), BlurMaskFilter.Blur.INNER)
        }
        canvas.drawPath(combinedPath, hotPaint)

        canvas.restore()
    }

    private fun appendGlyphToPath(
        out: Path,
        ch: Char,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        t: Float,
    ) {
        if (ch == ' ') return
        if (ch == '\'') {
            // Classic quartz apostrophe (upper bar segment like in `'98`)
            val ax = x + w * 0.36f
            addVSegment(out, ax, y + h * 0.02f, y + h * 0.30f, t * 0.92f)
            return
        }
        if (ch == '/') {
            // Clean sharp diagonal slash spanning full LED height
            addDiagonalSegment(
                out,
                x1 = x + w * 0.86f,
                y1 = y + t * 0.45f,
                x2 = x + w * 0.14f,
                y2 = y + h - t * 0.45f,
                t = t * 0.90f,
            )
            return
        }
        if (ch == '-') {
            val midY = y + h * 0.5f
            addHSegment(out, x + w * 0.10f, x + w * 0.90f, midY, t * 0.96f)
            return
        }

        val mask = GLYPH_MASKS[ch] ?: return
        val inset = t * 0.52f
        val segGap = t * 0.34f

        val leftX = x + inset
        val rightX = x + w - inset
        val midX = x + w * 0.5f

        val topY = y + inset
        val midY = y + h * 0.5f
        val botY = y + h - inset

        // Outer 7-segment bars (chamfered hexagonal LED bars)
        if ((mask and SEG_A) != 0) addHSegment(out, leftX + segGap, rightX - segGap, topY, t)
        if ((mask and SEG_D) != 0) addHSegment(out, leftX + segGap, rightX - segGap, botY, t)
        if ((mask and SEG_F) != 0) addVSegment(out, leftX, topY + segGap, midY - segGap, t)
        if ((mask and SEG_B) != 0) addVSegment(out, rightX, topY + segGap, midY - segGap, t)
        if ((mask and SEG_E) != 0) addVSegment(out, leftX, midY + segGap, botY - segGap, t)
        if ((mask and SEG_C) != 0) addVSegment(out, rightX, midY + segGap, botY - segGap, t)

        // Middle horizontal bar: either full bar (G1 + G2) or half-bar for B/E/F/G/K
        val hasG1 = (mask and SEG_G1) != 0
        val hasG2 = (mask and SEG_G2) != 0
        if (hasG1 && hasG2) {
            addHSegment(out, leftX + segGap, rightX - segGap, midY, t)
        } else if (hasG1) {
            addHSegment(out, leftX + segGap, midX - segGap * 0.3f, midY, t)
        } else if (hasG2) {
            addHSegment(out, midX + segGap * 0.3f, rightX - segGap, midY, t)
        }

        // Inner vertical center bars (I, L) for B, D, I, T
        val innerT = t * 0.88f
        if ((mask and SEG_I) != 0) addVSegment(out, midX, topY + t * 0.72f, midY - segGap, innerT)
        if ((mask and SEG_L) != 0) addVSegment(out, midX, midY + segGap, botY - t * 0.72f, innerT)

        // Inner diagonals (H, J, K, M) for K, M, N, Q, R, V, W, X, Y, Z
        val diagPadX = t * 0.85f
        val diagPadY = t * 0.85f
        val diagT = t * 0.82f
        if ((mask and SEG_H) != 0) {
            addDiagonalSegment(out, leftX + diagPadX, topY + diagPadY, midX - segGap * 0.3f, midY - segGap * 0.7f, diagT)
        }
        if ((mask and SEG_J) != 0) {
            addDiagonalSegment(out, rightX - diagPadX, topY + diagPadY, midX + segGap * 0.3f, midY - segGap * 0.7f, diagT)
        }
        if ((mask and SEG_K) != 0) {
            addDiagonalSegment(out, midX - segGap * 0.3f, midY + segGap * 0.7f, leftX + diagPadX, botY - diagPadY, diagT)
        }
        if ((mask and SEG_M) != 0) {
            addDiagonalSegment(out, midX + segGap * 0.3f, midY + segGap * 0.7f, rightX - diagPadX, botY - diagPadY, diagT)
        }
    }

    /** Chamfered horizontal hexagonal LED bar centered at [cy] from [x1] to [x2]. */
    private fun addHSegment(out: Path, x1: Float, x2: Float, cy: Float, t: Float) {
        if (x2 <= x1) return
        val half = t * 0.5f
        val bevel = min(half, (x2 - x1) * 0.32f)
        out.moveTo(x1, cy)
        out.lineTo(x1 + bevel, cy - half)
        out.lineTo(x2 - bevel, cy - half)
        out.lineTo(x2, cy)
        out.lineTo(x2 - bevel, cy + half)
        out.lineTo(x1 + bevel, cy + half)
        out.close()
    }

    /** Chamfered vertical hexagonal LED bar centered at [cx] from [y1] to [y2]. */
    private fun addVSegment(out: Path, cx: Float, y1: Float, y2: Float, t: Float) {
        if (y2 <= y1) return
        val half = t * 0.5f
        val bevel = min(half, (y2 - y1) * 0.32f)
        out.moveTo(cx, y1)
        out.lineTo(cx + half, y1 + bevel)
        out.lineTo(cx + half, y2 - bevel)
        out.lineTo(cx, y2)
        out.lineTo(cx - half, y2 - bevel)
        out.lineTo(cx - half, y1 + bevel)
        out.close()
    }

    /** Clean parallel-sided diagonal LED stroke with tapered ends. */
    private fun addDiagonalSegment(out: Path, x1: Float, y1: Float, x2: Float, y2: Float, t: Float) {
        val dx = x2 - x1
        val dy = y2 - y1
        val len = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (len < 0.5f) return
        val nx = -dy / len * (t * 0.46f)
        val ny = dx / len * (t * 0.46f)
        val ux = dx / len * (t * 0.25f)
        val uy = dy / len * (t * 0.25f)
        out.moveTo(x1, y1)
        out.lineTo(x1 + ux + nx, y1 + uy + ny)
        out.lineTo(x2 - ux + nx, y2 - uy + ny)
        out.lineTo(x2, y2)
        out.lineTo(x2 - ux - nx, y2 - uy - ny)
        out.lineTo(x1 + ux - nx, y1 + uy - ny)
        out.close()
    }
}
