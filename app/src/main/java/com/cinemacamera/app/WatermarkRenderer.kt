package com.cinemacamera.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.ExifInterface
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.cinemacamera.R
import com.cinemacamera.domain.FilmStock
import com.cinemacamera.domain.GalleryItem
import com.cinemacamera.domain.WatermarkSettings
import com.cinemacamera.domain.WatermarkTheme
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** EXIF & film stock metadata shown in the bottom watermark strip. */
data class WatermarkPhotoMetadata(
    val iso: Int? = null,
    val apertureF: Float? = null,
    val exposureTimeSec: Double? = null,
    val focalLengthMm: Float? = null,
    val stockKey: String = "portra400",
    val stockName: String = "Portra 400",
    val stock: FilmStock? = null,
)

/**
 * Pure-JVM formatting and layout helpers for photo telemetry and film canister labels
 * so unit tests can verify EXIF parsing and text formatting without Robolectric.
 */
object WatermarkFormatter {

    fun parseRationalOrDouble(raw: String?): Double? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim().substringBefore(',').trim()
        val slash = trimmed.indexOf('/')
        return if (slash > 0) {
            val num = trimmed.substring(0, slash).trim().toDoubleOrNull() ?: return null
            val den = trimmed.substring(slash + 1).trim().toDoubleOrNull() ?: return null
            if (den == 0.0) null else num / den
        } else {
            trimmed.toDoubleOrNull()
        }
    }

    fun formatIso(iso: Int?): String? =
        if (iso != null && iso > 0) "ISO $iso" else null

    fun formatAperture(apertureF: Float?): String? =
        if (apertureF != null && apertureF > 0f) {
            String.format(Locale.US, "f/%.1f", apertureF)
        } else {
            null
        }

    fun formatShutter(exposureTimeSec: Double?): String? {
        if (exposureTimeSec == null || exposureTimeSec <= 0.0 || !exposureTimeSec.isFinite()) return null
        return when {
            exposureTimeSec < 0.45 -> {
                val denom = (1.0 / exposureTimeSec).roundToInt().coerceAtLeast(2)
                "1/${denom}s"
            }
            exposureTimeSec < 10.0 -> {
                val formatted = String.format(Locale.US, "%.1f", exposureTimeSec).removeSuffix(".0")
                "${formatted}s"
            }
            else -> "${exposureTimeSec.roundToInt()}s"
        }
    }

    fun formatTelemetryLine(meta: WatermarkPhotoMetadata): String {
        val parts = buildList {
            formatIso(meta.iso)?.let(::add)
            formatAperture(meta.apertureF)?.let(::add)
            formatShutter(meta.exposureTimeSec)?.let(::add)
        }
        return parts.joinToString(" · ")
    }

    fun formatFilmDisplayName(stock: FilmStock?, fallbackName: String): String {
        val full = stock?.fullName?.takeIf { it.isNotBlank() }
        if (full != null) return full.uppercase(Locale.US)
        val brand = stock?.brand?.takeIf { it.isNotBlank() }
        val name = stock?.name?.takeIf { it.isNotBlank() } ?: fallbackName.ifBlank { "HALIDE FILM" }
        return if (brand != null && !name.startsWith(brand, ignoreCase = true)) {
            "$brand $name".uppercase(Locale.US)
        } else {
            name.uppercase(Locale.US)
        }
    }

    fun formatFilmSubline(stock: FilmStock?): String {
        if (stock == null) return "35MM FILM"
        val parts = buildList {
            if (stock.process.isNotBlank()) add(stock.process.uppercase(Locale.US))
            if (stock.boxIso > 0) add("ISO ${stock.boxIso}")
            add("35MM")
        }
        return parts.joinToString(" · ")
    }

    fun formatCanisterDrumLabels(stock: FilmStock?, fallbackName: String): Triple<String, String, String> {
        val brand = (stock?.brand?.takeIf { it.isNotBlank() } ?: "HALIDE")
            .uppercase(Locale.US)
            .take(7)
        val rawName = (stock?.name?.takeIf { it.isNotBlank() } ?: fallbackName.ifBlank { "FILM" })
            .uppercase(Locale.US)
            .replace("CINESTILL ", "")
            .replace("FUJICHROME ", "")
            .replace("FUJICOLOR ", "")
            .replace("KODAK ", "")
            .replace("ILFORD ", "")
            .replace("AEROCHROME III", "AERO III")
            .trim()
        val shortName = rawName.take(12)
        val isoLabel = stock?.badge?.numText?.takeIf { it.isNotBlank() }
            ?: stock?.boxIso?.takeIf { it > 0 }?.toString()
            ?: "400"
        return Triple(brand, shortName, isoLabel)
    }

    /** Compute a sleek, proportional bottom strip height for any photo aspect ratio. */
    fun computeStripHeight(photoWidth: Int, photoHeight: Int): Int {
        val w = photoWidth.coerceAtLeast(1)
        val h = photoHeight.coerceAtLeast(1)
        val shortSide = minOf(w, h)
        val ideal = (shortSide * 0.112f).roundToInt()
        val maxH = (h * 0.18f).roundToInt().coerceAtLeast(64)
        return ideal.coerceIn(64, maxH)
    }

    /** Pure-JVM RGB palette descriptor for Light (Archival Paper) vs Dark (Obsidian) watermarks. */
    data class StripPalette(
        val bgR: Int, val bgG: Int, val bgB: Int,
        val dividerR: Int, val dividerG: Int, val dividerB: Int,
        val inkPrimaryR: Int, val inkPrimaryG: Int, val inkPrimaryB: Int,
        val inkSecondaryR: Int, val inkSecondaryG: Int, val inkSecondaryB: Int,
        val accentR: Int, val accentG: Int, val accentB: Int,
        val isDark: Boolean,
    )

    fun paletteFor(theme: WatermarkTheme): StripPalette = when (theme) {
        WatermarkTheme.LIGHT -> StripPalette(
            bgR = 250, bgG = 249, bgB = 246,         // #FAF9F6 archival warm paper
            dividerR = 225, dividerG = 222, dividerB = 215,
            inkPrimaryR = 20, inkPrimaryG = 22, inkPrimaryB = 26,
            inkSecondaryR = 92, inkSecondaryG = 96, inkSecondaryB = 106,
            accentR = 212, accentG = 134, accentB = 34,
            isDark = false,
        )
        WatermarkTheme.DARK -> StripPalette(
            bgR = 18, bgG = 20, bgB = 24,            // #121418 matte obsidian
            dividerR = 44, dividerG = 48, dividerB = 56,
            inkPrimaryR = 234, inkPrimaryG = 230, inkPrimaryB = 223, // #EAE6DF engraved white
            inkSecondaryR = 158, inkSecondaryG = 154, inkSecondaryB = 147, // #9E9A93 muted ink
            accentR = 255, accentG = 176, accentB = 0, // #FFB000 warm amber
            isDark = true,
        )
    }
}

/**
 * Renders the Halide archival bottom watermark strip onto photos (for both Darkroom
 * live share previews and full-resolution JPEG export) and reads photo EXIF telemetry.
 */
object WatermarkRenderer {

    private const val SHARE_CACHE_DIR = "shared_watermarked"
    private const val MAX_CACHED_EXPORTS = 6

    private val EXIF_COPY_TAGS = arrayOf(
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_SOFTWARE,
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_IMAGE_DESCRIPTION,
        ExifInterface.TAG_USER_COMMENT,
        ExifInterface.TAG_ISO_SPEED_RATINGS,
        ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_FOCAL_LENGTH,
        ExifInterface.TAG_F_NUMBER,
    )

    fun readPhotoMetadata(
        context: Context,
        item: GalleryItem,
        stock: FilmStock?,
    ): WatermarkPhotoMetadata {
        val exif = openExif(context, item)
        val isoRaw = exif?.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)
            ?: exif?.getAttribute("PhotographicSensitivity")
        val iso = WatermarkFormatter.parseRationalOrDouble(isoRaw)?.roundToInt()?.takeIf { it > 0 }

        val fNumber = WatermarkFormatter.parseRationalOrDouble(
            exif?.getAttribute(ExifInterface.TAG_F_NUMBER),
        )?.toFloat()?.takeIf { it > 0f }

        val exposureSec = WatermarkFormatter.parseRationalOrDouble(
            exif?.getAttribute(ExifInterface.TAG_EXPOSURE_TIME),
        )?.takeIf { it > 0.0 }

        val focalMm = WatermarkFormatter.parseRationalOrDouble(
            exif?.getAttribute(ExifInterface.TAG_FOCAL_LENGTH),
        )?.toFloat()?.takeIf { it > 0f }

        return WatermarkPhotoMetadata(
            iso = iso,
            apertureF = fNumber,
            exposureTimeSec = exposureSec,
            focalLengthMm = focalMm,
            stockKey = item.stockKey,
            stockName = item.stockName,
            stock = stock,
        )
    }

    /**
     * Resolves the original capture timestamp of [item] from EXIF `DateTimeOriginal`,
     * falling back to [GalleryItem.timestampMs].
     */
    fun readCaptureTimestampMs(context: Context, item: GalleryItem): Long {
        val exif = openExif(context, item)
        val parsed = DateStampFormatter.parseExifTimestampMs(
            exif?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
        )
        return parsed ?: item.timestampMs.takeIf { it > 0L } ?: System.currentTimeMillis()
    }

    /**
     * Composites optional quartz LED date stamp onto the photo frame and/or appends
     * a sleek Light or Dark archival watermark strip underneath [source] without cropping.
     * Caller owns the returned [Bitmap] and should recycle it when no longer needed.
     */
    fun renderWatermarkedBitmap(
        context: Context,
        source: Bitmap,
        metadata: WatermarkPhotoMetadata,
        settings: WatermarkSettings,
        dateStampText: String? = null,
    ): Bitmap {
        val stripHeight = if (settings.enabled) {
            WatermarkFormatter.computeStripHeight(source.width, source.height)
        } else {
            0
        }
        val out = Bitmap.createBitmap(
            source.width,
            source.height + stripHeight,
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(out)
        canvas.drawBitmap(source, 0f, 0f, null)

        if (!dateStampText.isNullOrBlank()) {
            QuartzDateStampRenderer.drawOnPhoto(
                canvas = canvas,
                photoBounds = RectF(0f, 0f, source.width.toFloat(), source.height.toFloat()),
                dateText = dateStampText,
            )
        }

        if (settings.enabled && stripHeight > 0) {
            drawWatermarkStrip(
                context = context,
                canvas = canvas,
                top = source.height.toFloat(),
                width = source.width.toFloat(),
                height = stripHeight.toFloat(),
                metadata = metadata,
                settings = settings,
            )
        }
        return out
    }

    /**
     * Renders just the watermark strip as a standalone bitmap (used for the live preview in Settings).
     */
    fun renderStripPreviewBitmap(
        context: Context,
        width: Int,
        height: Int,
        metadata: WatermarkPhotoMetadata,
        settings: WatermarkSettings,
    ): Bitmap {
        val safeW = width.coerceAtLeast(320)
        val safeH = height.coerceAtLeast(72)
        val out = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        drawWatermarkStrip(
            context = context,
            canvas = canvas,
            top = 0f,
            width = safeW.toFloat(),
            height = safeH.toFloat(),
            metadata = metadata,
            settings = settings,
        )
        return out
    }

    /**
     * Exports a full-resolution JPEG with optional quartz LED date stamp and/or Light/Dark
     * watermark strip into app cache and returns a FileProvider URI ready for `Intent.ACTION_SEND`.
     */
    fun exportWatermarkedJpeg(
        context: Context,
        item: GalleryItem,
        stock: FilmStock?,
        settings: WatermarkSettings,
        dateStampText: String? = null,
    ): Uri? {
        val metadata = readPhotoMetadata(context, item, stock)
        val srcExif = openExif(context, item)
        val fullBitmap = decodeFullBitmap(context, item) ?: return null
        val watermarked = try {
            renderWatermarkedBitmap(
                context = context,
                source = fullBitmap,
                metadata = metadata,
                settings = settings,
                dateStampText = dateStampText,
            )
        } finally {
            fullBitmap.recycle()
        }

        val shareDir = File(context.cacheDir, SHARE_CACHE_DIR).apply { mkdirs() }
        pruneOldExports(shareDir)
        val safeStem = item.displayName
            .substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "halide_frame" }
        val outFile = File(shareDir, "${safeStem}_wm_${System.currentTimeMillis()}.jpg")

        return try {
            FileOutputStream(outFile).use { fos ->
                watermarked.compress(Bitmap.CompressFormat.JPEG, 96, fos)
            }
            copyExifTags(srcExif, outFile)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        } catch (_: Throwable) {
            runCatching { outFile.delete() }
            null
        } finally {
            watermarked.recycle()
        }
    }

    private fun drawWatermarkStrip(
        context: Context,
        canvas: Canvas,
        top: Float,
        width: Float,
        height: Float,
        metadata: WatermarkPhotoMetadata,
        settings: WatermarkSettings,
    ) {
        val palette = WatermarkFormatter.paletteFor(settings.theme)
        val stripBg = Color.rgb(palette.bgR, palette.bgG, palette.bgB)
        val dividerColor = Color.rgb(palette.dividerR, palette.dividerG, palette.dividerB)
        val inkPrimary = Color.rgb(palette.inkPrimaryR, palette.inkPrimaryG, palette.inkPrimaryB)
        val inkSecondary = Color.rgb(palette.inkSecondaryR, palette.inkSecondaryG, palette.inkSecondaryB)
        val accentAmber = Color.rgb(palette.accentR, palette.accentG, palette.accentB)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stripBg
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, top, width, top + height, bgPaint)

        // Subtle 1px archival seam between frame and strip
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = dividerColor
            strokeWidth = (height * 0.012f).coerceAtLeast(1f)
        }
        canvas.drawLine(0f, top + rulePaint.strokeWidth * 0.5f, width, top + rulePaint.strokeWidth * 0.5f, rulePaint)

        val padX = (width * 0.036f).coerceIn(height * 0.28f, height * 0.65f)
        val centerY = top + height * 0.5f

        val boldFont = loadFont(context, R.font.barlow_bold, Typeface.DEFAULT_BOLD)
        val semiBoldFont = loadFont(context, R.font.barlow_semibold, Typeface.DEFAULT_BOLD)
        val mediumFont = loadFont(context, R.font.barlow_medium, Typeface.SANS_SERIF)
        val monoFont = loadFont(context, R.font.jetbrains_mono_variable, Typeface.MONOSPACE)

        // ── LEFT SIDE: Halide Logo + App Name (+ optional Custom Signature) ──
        val logoSize = height * 0.56f
        val logoLeft = padX
        val logoTop = centerY - logoSize * 0.5f
        drawAppLogo(
            context = context,
            canvas = canvas,
            dst = RectF(logoLeft, logoTop, logoLeft + logoSize, logoTop + logoSize),
            isDark = palette.isDark,
            inkPrimary = inkPrimary,
        )

        val textLeft = logoLeft + logoSize + height * 0.16f
        val hasSignature = settings.showCustomSignature && settings.customSignature.trim().isNotEmpty()
        val signatureText = settings.customSignature.trim()

        val appNamePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkPrimary
            typeface = boldFont
            textSize = height * (if (hasSignature) 0.255f else 0.285f)
            letterSpacing = 0.13f
        }
        val sigPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkSecondary
            typeface = mediumFont
            textSize = height * 0.155f
            letterSpacing = 0.03f
        }

        // ── RIGHT SIDE: Film Stock Illustration + Film Name + Telemetry ──
        val showFilm = settings.showFilmStock
        val telemetryLine = if (settings.showTelemetry) WatermarkFormatter.formatTelemetryLine(metadata) else ""
        val showTelemetry = settings.showTelemetry && telemetryLine.isNotBlank()
        val filmDisplayName = WatermarkFormatter.formatFilmDisplayName(metadata.stock, metadata.stockName)
        val filmSubline = WatermarkFormatter.formatFilmSubline(metadata.stock)

        // Reserve film canister box on far right when film stock info is enabled
        val canisterH = height * 0.68f
        val canisterW = canisterH * 0.86f
        val canisterRight = width - padX
        val canisterLeft = canisterRight - canisterW
        val canisterGap = height * 0.16f

        val rightTextAnchorX = if (showFilm) canisterLeft - canisterGap else width - padX

        // Measure left minimum and right available width to prevent any overlap on narrow strips
        val appNameWidth = appNamePaint.measureText("HALIDE")
        val minLeftReserve = (textLeft + appNameWidth + height * 0.22f)
        val maxRightTextWidth = (rightTextAnchorX - minLeftReserve).coerceAtLeast(width * 0.22f)

        val filmTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkPrimary
            typeface = semiBoldFont
            textSize = height * 0.21f
            letterSpacing = 0.06f
            textAlign = Paint.Align.RIGHT
        }
        val telemetryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkSecondary
            typeface = monoFont
            textSize = height * 0.155f
            letterSpacing = 0.02f
            textAlign = Paint.Align.RIGHT
        }

        // Scale down right-side text smoothly if needed to fit comfortably without touching HALIDE
        val rightTopText = when {
            showFilm -> filmDisplayName
            showTelemetry -> telemetryLine
            else -> ""
        }
        val rightBottomText = when {
            showFilm && showTelemetry -> telemetryLine
            showFilm && !showTelemetry -> filmSubline
            else -> ""
        }

        if (rightTopText.isNotEmpty()) {
            val topPaint = if (showFilm) filmTitlePaint else telemetryPaint
            val measured = topPaint.measureText(rightTopText)
            if (measured > maxRightTextWidth && maxRightTextWidth > 0f) {
                val scale = (maxRightTextWidth / measured).coerceIn(0.68f, 1f)
                topPaint.textSize *= scale
            }
        }
        if (rightBottomText.isNotEmpty()) {
            val measured = telemetryPaint.measureText(rightBottomText)
            if (measured > maxRightTextWidth && maxRightTextWidth > 0f) {
                val scale = (maxRightTextWidth / measured).coerceIn(0.68f, 1f)
                telemetryPaint.textSize *= scale
            }
        }

        // Compute how far left the right-side block actually extends so custom signature truncates cleanly
        val actualRightTextWidth = maxOf(
            if (rightTopText.isNotEmpty()) (if (showFilm) filmTitlePaint else telemetryPaint).measureText(rightTopText) else 0f,
            if (rightBottomText.isNotEmpty()) telemetryPaint.measureText(rightBottomText) else 0f,
        )
        val rightBlockLeftEdge = if (showFilm || showTelemetry) {
            (rightTextAnchorX - actualRightTextWidth - height * 0.24f)
        } else {
            width - padX
        }
        val maxSignatureWidth = (rightBlockLeftEdge - textLeft).coerceAtLeast(appNameWidth)

        // Draw left typography
        if (hasSignature) {
            val nameFm = appNamePaint.fontMetrics
            val sigFm = sigPaint.fontMetrics
            val nameH = nameFm.descent - nameFm.ascent
            val sigH = sigFm.descent - sigFm.ascent
            val gap = height * 0.03f
            val totalH = nameH + gap + sigH
            val startY = centerY - totalH * 0.5f

            canvas.drawText("HALIDE", textLeft, startY - nameFm.ascent, appNamePaint)
            val ellipsizedSig = TextUtils.ellipsize(
                signatureText,
                sigPaint,
                maxSignatureWidth,
                TextUtils.TruncateAt.END,
            ).toString()
            canvas.drawText(ellipsizedSig, textLeft, startY + nameH + gap - sigFm.ascent, sigPaint)
        } else {
            val fm = appNamePaint.fontMetrics
            val baseline = centerY - (fm.ascent + fm.descent) * 0.5f
            canvas.drawText("HALIDE", textLeft, baseline, appNamePaint)
        }

        // Draw right-side typography & canister
        if (showFilm) {
            // Subtle vertical divider between text stack and canister illustration
            val divX = canisterLeft - canisterGap * 0.45f
            val divHalf = height * 0.24f
            canvas.drawLine(divX, centerY - divHalf, divX, centerY + divHalf, rulePaint)

            // Draw miniature 35mm film canister illustration on far right
            drawFilmCanisterIllustration(
                canvas = canvas,
                bounds = RectF(
                    canisterLeft,
                    centerY - canisterH * 0.5f,
                    canisterRight,
                    centerY + canisterH * 0.5f,
                ),
                stock = metadata.stock,
                fallbackName = metadata.stockName,
                boldFont = boldFont,
                monoFont = monoFont,
                stripBgColor = stripBg,
                isDarkStrip = palette.isDark,
            )

            // Draw right-aligned Film Name + Telemetry (or Film Process/ISO)
            val titleFm = filmTitlePaint.fontMetrics
            val subFm = telemetryPaint.fontMetrics
            val titleH = titleFm.descent - titleFm.ascent
            val subH = subFm.descent - subFm.ascent
            val gap = height * 0.045f
            val totalH = titleH + gap + subH
            val startY = centerY - totalH * 0.5f

            val fittedTitle = TextUtils.ellipsize(
                rightTopText,
                filmTitlePaint,
                maxRightTextWidth,
                TextUtils.TruncateAt.END,
            ).toString()
            canvas.drawText(fittedTitle, rightTextAnchorX, startY - titleFm.ascent, filmTitlePaint)

            if (rightBottomText.isNotEmpty()) {
                val fittedSub = TextUtils.ellipsize(
                    rightBottomText,
                    telemetryPaint,
                    maxRightTextWidth,
                    TextUtils.TruncateAt.END,
                ).toString()
                canvas.drawText(fittedSub, rightTextAnchorX, startY + titleH + gap - subFm.ascent, telemetryPaint)
            }
        } else if (showTelemetry) {
            val fm = telemetryPaint.fontMetrics
            val baseline = centerY - (fm.ascent + fm.descent) * 0.5f
            val fittedTel = TextUtils.ellipsize(
                telemetryLine,
                telemetryPaint,
                maxRightTextWidth,
                TextUtils.TruncateAt.END,
            ).toString()
            canvas.drawText(fittedTel, rightTextAnchorX, baseline, telemetryPaint)

            // Subtle amber indicator dot before telemetry when canister is hidden
            val dotRadius = height * 0.038f
            val dotX = rightTextAnchorX - telemetryPaint.measureText(fittedTel) - height * 0.12f
            if (dotX > textLeft + appNameWidth + height * 0.15f) {
                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentAmber }
                canvas.drawCircle(dotX, centerY, dotRadius, dotPaint)
            }
        }
    }

    private fun drawAppLogo(
        context: Context,
        canvas: Canvas,
        dst: RectF,
        isDark: Boolean,
        inkPrimary: Int,
    ) {
        val rawLogo = runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.ic_launcher_foreground)
        }.getOrNull()

        if (rawLogo != null) {
            try {
                // Trim the adaptive-icon outer transparent padding (~14% each side) so the circular iris fills cleanly
                val insetX = (rawLogo.width * 0.145f).roundToInt()
                val insetY = (rawLogo.height * 0.145f).roundToInt()
                val src = Rect(insetX, insetY, rawLogo.width - insetX, rawLogo.height - insetY)
                val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(rawLogo, src, dst, bmpPaint)
                if (isDark) {
                    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(65, 234, 230, 223)
                        style = Paint.Style.STROKE
                        strokeWidth = (minOf(dst.width(), dst.height()) * 0.032f).coerceAtLeast(1f)
                    }
                    canvas.drawCircle(dst.centerX(), dst.centerY(), minOf(dst.width(), dst.height()) * 0.47f, ringPaint)
                }
                return
            } finally {
                rawLogo.recycle()
            }
        }

        // Vector fallback: crisp 7-blade mechanical iris mark
        val cx = dst.centerX()
        val cy = dst.centerY()
        val r = minOf(dst.width(), dst.height()) * 0.48f
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkPrimary
            style = Paint.Style.STROKE
            strokeWidth = r * 0.16f
        }
        canvas.drawCircle(cx, cy, r * 0.9f, ringPaint)

        val bladePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkPrimary
            alpha = 215
            style = Paint.Style.STROKE
            strokeWidth = r * 0.11f
            strokeCap = Paint.Cap.ROUND
        }
        val innerR = r * 0.34f
        val outerR = r * 0.78f
        for (i in 0 until 7) {
            val a1 = (i * 2.0 * PI / 7.0)
            val a2 = a1 + 0.72
            canvas.drawLine(
                cx + (cos(a1) * innerR).toFloat(),
                cy + (sin(a1) * innerR).toFloat(),
                cx + (cos(a2) * outerR).toFloat(),
                cy + (sin(a2) * outerR).toFloat(),
                bladePaint,
            )
        }
    }

    /**
     * Draws an authentic miniature 35mm film cartridge illustration styled with the active
     * stock's emulsion palette (bgHex, bandHex, accentHex), sprocketed leader tongue,
     * metallic end caps, and crisp stock label right on the canister body.
     */
    private fun drawFilmCanisterIllustration(
        canvas: Canvas,
        bounds: RectF,
        stock: FilmStock?,
        fallbackName: String,
        boldFont: Typeface,
        monoFont: Typeface,
        stripBgColor: Int,
        isDarkStrip: Boolean,
    ) {
        val bgCol = parseColorOrDefault(stock?.badge?.bgHex, Color.rgb(236, 168, 52))
        val bandCol = parseColorOrDefault(stock?.badge?.bandHex, Color.rgb(26, 28, 32))
        val accentCol = parseColorOrDefault(stock?.badge?.accentHex, Color.rgb(224, 68, 47))
        val fgCol = contrastInkFor(bgCol)
        val bandFgCol = contrastInkFor(bandCol)
        val (brandShort, nameShort, isoLabel) = WatermarkFormatter.formatCanisterDrumLabels(stock, fallbackName)

        val w = bounds.width()
        val h = bounds.height()
        val left = bounds.left
        val top = bounds.top

        // 1. Sprocketed 35mm film leader tongue peeking out on the left side
        val leaderW = w * 0.24f
        val leaderH = h * 0.56f
        val leaderTop = top + h * 0.25f
        val leaderRect = RectF(left, leaderTop, left + leaderW + w * 0.06f, leaderTop + leaderH)
        val leaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkStrip) Color.rgb(94, 68, 48) else Color.rgb(66, 46, 33)
        }
        val cornerR = (h * 0.04f).coerceAtLeast(1.5f)
        canvas.drawRoundRect(leaderRect, cornerR, cornerR, leaderPaint)

        // Sprocket holes along top and bottom edge of leader (matching strip background)
        val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = stripBgColor }
        val holeSize = (leaderW * 0.24f).coerceAtLeast(1.5f)
        val holeYTop = leaderTop + leaderH * 0.11f
        val holeYBot = leaderTop + leaderH * 0.89f - holeSize
        for (col in 0..1) {
            val hx = left + leaderW * (0.18f + col * 0.42f)
            canvas.drawRoundRect(
                RectF(hx, holeYTop, hx + holeSize, holeYTop + holeSize),
                holeSize * 0.2f,
                holeSize * 0.2f,
                holePaint,
            )
            canvas.drawRoundRect(
                RectF(hx, holeYBot, hx + holeSize, holeYBot + holeSize),
                holeSize * 0.2f,
                holeSize * 0.2f,
                holePaint,
            )
        }

        // 2. Main cylindrical cartridge geometry
        val drumLeft = left + leaderW
        val drumRight = bounds.right
        val drumW = drumRight - drumLeft

        val spindleH = h * 0.11f
        val capH = h * 0.085f
        val bodyTop = top + spindleH + capH
        val bodyBottom = bounds.bottom - capH
        val bodyH = (bodyBottom - bodyTop).coerceAtLeast(1f)

        // Metallic spool spindle at top center
        val spindleW = drumW * 0.36f
        val spindleLeft = drumLeft + (drumW - spindleW) * 0.5f
        val metalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                drumLeft,
                0f,
                drumRight,
                0f,
                intArrayOf(Color.rgb(34, 37, 43), Color.rgb(112, 118, 128), Color.rgb(26, 28, 33)),
                floatArrayOf(0f, 0.38f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(
            RectF(spindleLeft, top, spindleLeft + spindleW, top + spindleH + cornerR),
            cornerR,
            cornerR,
            metalPaint,
        )

        // Top & bottom crimped black metal caps
        val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                drumLeft,
                0f,
                drumRight,
                0f,
                intArrayOf(Color.rgb(20, 22, 26), Color.rgb(74, 80, 90), Color.rgb(16, 18, 22)),
                floatArrayOf(0f, 0.36f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        val capOverhang = drumW * 0.03f
        canvas.drawRoundRect(
            RectF(drumLeft - capOverhang, top + spindleH, drumRight + capOverhang, bodyTop + cornerR * 0.4f),
            cornerR,
            cornerR,
            capPaint,
        )
        canvas.drawRoundRect(
            RectF(drumLeft - capOverhang, bodyBottom - cornerR * 0.4f, drumRight + capOverhang, bounds.bottom),
            cornerR,
            cornerR,
            capPaint,
        )

        // 3. Wrapped emulsion cylinder body
        val bodyRect = RectF(drumLeft, bodyTop, drumRight, bodyBottom)
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgCol }
        canvas.drawRect(bodyRect, bodyPaint)

        // Accent band across lower third + thin color stripe
        val bandTop = bodyTop + bodyH * 0.62f
        val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bandCol }
        canvas.drawRect(drumLeft, bandTop, drumRight, bodyBottom, bandPaint)

        val stripeH = (bodyH * 0.075f).coerceAtLeast(1.5f)
        val stripePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentCol }
        canvas.drawRect(drumLeft, bandTop - stripeH, drumRight, bandTop, stripePaint)

        // Subtle cylindrical specular + edge shadow overlay for realistic 3D depth
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                drumLeft,
                0f,
                drumRight,
                0f,
                intArrayOf(
                    Color.argb(65, 0, 0, 0),
                    Color.argb(42, 255, 255, 255),
                    Color.argb(0, 255, 255, 255),
                    Color.argb(72, 0, 0, 0),
                ),
                floatArrayOf(0f, 0.28f, 0.58f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(bodyRect, sheenPaint)

        // 4. Crisp miniature canister label typography (Brand + Stock Name + ISO)
        val drumCx = (drumLeft + drumRight) * 0.5f
        val innerPad = drumW * 0.08f
        val maxDrumTextW = (drumW - innerPad * 2f).coerceAtLeast(4f)

        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fgCol
            typeface = boldFont
            textSize = (bodyH * 0.165f).coerceAtLeast(4f)
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.04f
        }
        fitTextWidth(brandPaint, brandShort, maxDrumTextW)
        canvas.drawText(brandShort, drumCx, bodyTop + bodyH * 0.24f, brandPaint)

        val stockPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fgCol
            typeface = boldFont
            textSize = (bodyH * 0.21f).coerceAtLeast(4.5f)
            textAlign = Paint.Align.CENTER
        }
        fitTextWidth(stockPaint, nameShort, maxDrumTextW)
        canvas.drawText(nameShort, drumCx, bodyTop + bodyH * 0.48f, stockPaint)

        val isoPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bandFgCol
            typeface = monoFont
            textSize = (bodyH * 0.23f).coerceAtLeast(4.5f)
            textAlign = Paint.Align.CENTER
        }
        val isoText = isoLabel.take(5)
        fitTextWidth(isoPaint, isoText, maxDrumTextW)
        val isoFm = isoPaint.fontMetrics
        val isoCenterY = bandTop + (bodyBottom - bandTop) * 0.5f
        canvas.drawText(isoText, drumCx, isoCenterY - (isoFm.ascent + isoFm.descent) * 0.5f, isoPaint)

        // Fine hairline outline around cylinder for crisp separation on both Light & Dark strips
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkStrip) Color.argb(92, 234, 230, 223) else Color.argb(46, 16, 18, 22)
            style = Paint.Style.STROKE
            strokeWidth = (h * 0.016f).coerceAtLeast(0.9f)
        }
        canvas.drawRect(bodyRect, borderPaint)
    }

    private fun fitTextWidth(paint: TextPaint, text: String, maxWidth: Float) {
        val measured = paint.measureText(text)
        if (measured > maxWidth && measured > 0f) {
            paint.textSize *= (maxWidth / measured)
        }
    }

    private fun loadFont(context: Context, resId: Int, fallback: Typeface): Typeface =
        runCatching { ResourcesCompat.getFont(context, resId) }.getOrNull() ?: fallback

    private fun parseColorOrDefault(hex: String?, fallback: Int): Int {
        if (hex.isNullOrBlank()) return fallback
        return runCatching { Color.parseColor(hex) }.getOrDefault(fallback)
    }

    private fun contrastInkFor(bgColor: Int): Int {
        val r = Color.red(bgColor) / 255.0
        val g = Color.green(bgColor) / 255.0
        val b = Color.blue(bgColor) / 255.0
        val lum = 0.2126 * r + 0.7152 * g + 0.0722 * b
        return if (lum > 0.52) Color.rgb(18, 20, 24) else Color.rgb(246, 244, 240)
    }

    private fun openExif(context: Context, item: GalleryItem): ExifInterface? = runCatching {
        val path = item.filePath
        if (!path.isNullOrBlank() && File(path).exists()) {
            ExifInterface(path)
        } else if (item.uri.isNotBlank()) {
            context.contentResolver.openInputStream(Uri.parse(item.uri))?.use { ExifInterface(it) }
        } else {
            null
        }
    }.getOrNull()

    private fun decodeFullBitmap(context: Context, item: GalleryItem): Bitmap? = runCatching {
        val path = item.filePath
        if (!path.isNullOrBlank() && File(path).exists()) {
            BitmapFactory.decodeFile(path)
        } else if (item.uri.isNotBlank()) {
            context.contentResolver.openInputStream(Uri.parse(item.uri))?.use {
                BitmapFactory.decodeStream(it)
            }
        } else {
            null
        }
    }.getOrNull()

    private fun copyExifTags(srcExif: ExifInterface?, dstFile: File) {
        if (srcExif == null) return
        runCatching {
            val dstExif = ExifInterface(dstFile.absolutePath)
            for (tag in EXIF_COPY_TAGS) {
                val value = srcExif.getAttribute(tag)
                if (!value.isNullOrBlank()) {
                    dstExif.setAttribute(tag, value)
                }
            }
            dstExif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            dstExif.saveAttributes()
        }
    }

    private fun pruneOldExports(dir: File) {
        runCatching {
            val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
            if (files.size >= MAX_CACHED_EXPORTS) {
                files.drop(MAX_CACHED_EXPORTS - 1).forEach { it.delete() }
            }
        }
    }
}
