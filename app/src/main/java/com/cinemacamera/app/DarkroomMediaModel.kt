package com.cinemacamera.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import com.cinemacamera.domain.FilmStock
import com.cinemacamera.domain.GalleryItem
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import org.json.JSONObject

enum class DarkroomMediaKind {
    PHOTO,
    VIDEO_MP4,
    VIDEO_CDNG,
}

data class DarkroomTelemetry(
    val iso: Int? = null,
    val shutterSeconds: Double? = null,
    val fps: Int? = null,
    val apertureF: Double? = null,
    val focalLengthMm: Double? = null,
    val imuSamples: Long = 0L,
    val frameCount: Int = 0,
)

data class DarkroomMediaItem(
    val id: String,
    val kind: DarkroomMediaKind,
    val timestampMs: Long,
    val stockName: String,
    val stockKey: String,
    val displayName: String,
    val width: Int,
    val height: Int,
    val formatLabel: String,
    val expandedFormatLabel: String = formatLabel,
    val durationMs: Long = 0L,
    val isDeveloped: Boolean = true,
    val rollNumber: Int? = null,
    val frameNumber: Int? = null,
    val photoItem: GalleryItem? = null,
    val videoFile: File? = null,
    val dngDir: File? = null,
    val previewDngFile: File? = null,
    val initialTelemetry: DarkroomTelemetry = DarkroomTelemetry(),
) {
    val isVideo: Boolean get() = kind != DarkroomMediaKind.PHOTO
    val resolutionLabel: String get() = DarkroomFormatters.formatResolution(width, height)
    val durationLabel: String? get() = if (isVideo) DarkroomFormatters.formatDurationShort(durationMs) else null
    val dateLabel: String get() = DarkroomFormatters.formatCaptureDate(timestampMs)
}

data class VideoSidecarMeta(
    val stockKey: String? = null,
    val stockName: String? = null,
    val bakeFilmInVideo: Boolean? = null,
    val logProfile: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Int? = null,
    val durationMs: Long = 0L,
    val frameCount: Int = 0,
    val imuSamples: Long = 0L,
    val createdAtMs: Long? = null,
    val iso: Int? = null,
    val shutterSeconds: Double? = null,
    val focalLengthMm: Double? = null,
)

/**
 * Pure JVM formatters and sidecar parsers for the unified Darkroom Gallery.
 */
object DarkroomFormatters {

    private val dateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MMM dd · HH:mm", Locale.US)

    fun formatCaptureDate(
        timestampMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val safeMs = if (timestampMs > 0L) timestampMs else System.currentTimeMillis()
        return Instant.ofEpochMilli(safeMs)
            .atZone(zoneId)
            .format(dateFormatter)
            .uppercase(Locale.US)
    }

    fun formatDurationShort(durationMs: Long): String {
        val totalSec = (durationMs.coerceAtLeast(0L) / 1000L)
        val hours = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%d:%02d", mins, secs)
        }
    }

    fun formatResolution(width: Int, height: Int): String =
        if (width > 0 && height > 0) "${width}×${height}" else "—"

    fun formatFrameCounter(indexZeroBased: Int, total: Int): String {
        val safeTotal = total.coerceAtLeast(1)
        val current = (indexZeroBased + 1).coerceIn(1, safeTotal)
        val digits = if (safeTotal >= 100) 3 else 2
        return String.format(Locale.US, "FRAME %0${digits}d / %0${digits}d", current, safeTotal)
    }

    fun formatShutter(shutterSeconds: Double?): String? {
        if (shutterSeconds == null || shutterSeconds <= 0.0 || !shutterSeconds.isFinite()) return null
        return if (shutterSeconds >= 0.5) {
            val rounded = (shutterSeconds * 10.0).roundToInt() / 10.0
            if (rounded == rounded.toInt().toDouble()) "${rounded.toInt()}s" else "${rounded}s"
        } else {
            val denom = (1.0 / shutterSeconds).roundToInt().coerceAtLeast(1)
            "1/${denom}s"
        }
    }

    fun formatTelemetryLine(
        dateLabel: String,
        telemetry: DarkroomTelemetry,
        isVideo: Boolean,
    ): String {
        val parts = ArrayList<String>(5)
        parts.add(dateLabel)
        if (isVideo && telemetry.fps != null && telemetry.fps > 0) {
            parts.add("${telemetry.fps} FPS")
        }
        if (telemetry.iso != null && telemetry.iso > 0) {
            parts.add("ISO ${telemetry.iso}")
        }
        formatShutter(telemetry.shutterSeconds)?.let { parts.add(it) }
        if (!isVideo && telemetry.apertureF != null && telemetry.apertureF > 0.0) {
            parts.add(String.format(Locale.US, "f/%.1f", telemetry.apertureF))
        }
        return parts.joinToString("  ·  ")
    }

    fun formatLogProfileFallback(logProfile: String?, isCinemaDng: Boolean): String {
        val cleaned = logProfile?.trim()?.uppercase(Locale.US).orEmpty()
        return when {
            cleaned.isEmpty() -> if (isCinemaDng) "CINEMADNG" else "LOG VIDEO"
            cleaned == "REC709" || cleaned == "REC_709" -> "REC.709"
            cleaned == "ACES_CCT" || cleaned == "ACESCCT" -> "ACES CCT"
            cleaned == "CINE_FLAT" -> "CINE FLAT"
            cleaned == "APPLE_LOG" -> "APPLE LOG"
            else -> cleaned.replace('_', ' ')
        }
    }

    fun formatVideoFormatLabel(
        kind: DarkroomMediaKind,
        logProfile: String?,
        bakeFilmInVideo: Boolean?,
    ): String {
        if (kind == DarkroomMediaKind.VIDEO_CDNG) return "CDNG"
        val profile = logProfile?.trim()?.uppercase(Locale.US).orEmpty()
        val isLog = bakeFilmInVideo == false ||
            (profile.isNotEmpty() && profile != "REC709" && profile != "REC_709" && profile != "STANDARD")
        return if (isLog) "LOG MP4" else "MP4"
    }

    fun parseResolutionPair(raw: String?): Pair<Int, Int> {
        if (raw.isNullOrBlank()) return 0 to 0
        val parts = raw.lowercase(Locale.US).split('x', '×')
        if (parts.size != 2) return 0 to 0
        val w = parts[0].trim().toIntOrNull() ?: 0
        val h = parts[1].trim().toIntOrNull() ?: 0
        return w to h
    }

    fun parseVideoSidecar(jsonText: String): VideoSidecarMeta = runCatching {
        val obj = JSONObject(jsonText)
        val (w, h) = parseResolutionPair(obj.optString("resolution", ""))
        val cam = obj.optJSONObject("camera")
        val createdAtMs = obj.optString("createdAt", "").takeIf { it.isNotBlank() }?.let { raw ->
            runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
        }
        val frameCount = when {
            obj.has("frameCount") -> obj.optInt("frameCount", 0)
            obj.has("frames") -> obj.optInt("frames", 0)
            else -> 0
        }
        val isoVal = cam?.optInt("iso", 0)?.takeIf { it > 0 }
        val shutterVal = cam?.optDouble("shutterS", Double.NaN)?.takeIf { it.isFinite() && it > 0.0 }
        val focalVal = cam?.optDouble("focalLengthMm", Double.NaN)?.takeIf { it.isFinite() && it > 0.0 }
        VideoSidecarMeta(
            stockKey = obj.optString("stockKey", "").takeIf { it.isNotBlank() },
            stockName = obj.optString("stockName", "").takeIf { it.isNotBlank() },
            bakeFilmInVideo = if (obj.has("bakeFilmInVideo")) obj.optBoolean("bakeFilmInVideo") else null,
            logProfile = obj.optString("logProfile", "").takeIf { it.isNotBlank() },
            width = w,
            height = h,
            fps = obj.optInt("fps", 0).takeIf { it > 0 },
            durationMs = obj.optLong("durationMs", 0L).coerceAtLeast(0L),
            frameCount = frameCount.coerceAtLeast(0),
            imuSamples = obj.optLong("imuSampleCount", 0L).coerceAtLeast(0L),
            createdAtMs = createdAtMs,
            iso = isoVal,
            shutterSeconds = shutterVal,
            focalLengthMm = focalVal,
        )
    }.getOrDefault(VideoSidecarMeta())

    fun mergeAndSortMedia(
        photos: List<DarkroomMediaItem>,
        videos: List<DarkroomMediaItem>,
        dngTakes: List<DarkroomMediaItem>,
    ): List<DarkroomMediaItem> =
        (photos + videos + dngTakes).sortedWith(
            compareByDescending<DarkroomMediaItem> { it.timestampMs }
                .thenByDescending { it.id },
        )
}

/**
 * In-memory bitmap LRU cache and telemetry cache for silky-smooth Contact Sheet & Filmstrip scrolling.
 */
object DarkroomMediaCache {
    private val maxKb: Int = ((Runtime.getRuntime().maxMemory() / 1024L) / 8L)
        .coerceIn(12_288L, 49_152L)
        .toInt()

    private val thumbCache = object : LruCache<String, Bitmap>(maxKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    private val telemetryCache = ConcurrentHashMap<String, DarkroomTelemetry>()

    fun getBitmap(key: String): Bitmap? = thumbCache.get(key)

    fun putBitmap(key: String, bitmap: Bitmap) {
        if (!bitmap.isRecycled) {
            thumbCache.put(key, bitmap)
        }
    }

    fun getTelemetry(id: String): DarkroomTelemetry? = telemetryCache[id]

    fun putTelemetry(id: String, telemetry: DarkroomTelemetry) {
        telemetryCache[id] = telemetry
    }

    fun evict(id: String) {
        telemetryCache.remove(id)
        val keys = thumbCache.snapshot().keys.filter { it.startsWith("${id}_") }
        keys.forEach { thumbCache.remove(it) }
    }
}

/**
 * Loads unified photos + MP4 videos + CinemaDNG sequences and decodes thumbnails / EXIF telemetry off the main thread.
 */
object DarkroomMediaLoader {

    fun loadUnifiedFeed(
        photoItems: List<GalleryItem>,
        clipsDir: File,
    ): List<DarkroomMediaItem> {
        val photos = photoItems
            .filter { !it.isVideo }
            .map { item ->
                val hasDng = !item.dngPath.isNullOrBlank() && File(item.dngPath!!).exists()
                DarkroomMediaItem(
                    id = "photo_${item.id}",
                    kind = DarkroomMediaKind.PHOTO,
                    timestampMs = item.timestampMs,
                    stockName = item.stockName.ifBlank { item.stockKey.ifBlank { "HALIDE" } },
                    stockKey = item.stockKey,
                    displayName = item.displayName,
                    width = item.width,
                    height = item.height,
                    formatLabel = if (hasDng) "DNG" else "JPG",
                    expandedFormatLabel = if (hasDng) "DNG+JPG" else "JPG",
                    isDeveloped = item.isDeveloped,
                    rollNumber = item.rollNumber,
                    frameNumber = item.frameNumber,
                    photoItem = item,
                )
            }

        val mp4Videos = loadMp4Items(clipsDir)
        val dngTakes = loadCinemaDngItems(clipsDir)
        return DarkroomFormatters.mergeAndSortMedia(photos, mp4Videos, dngTakes)
    }

    private fun loadMp4Items(clipsDir: File): List<DarkroomMediaItem> {
        val files = clipsDir.listFiles { f -> f.isFile && f.extension.equals("mp4", ignoreCase = true) }
            ?.filter { it.length() > 0L }
            ?: return emptyList()

        return files.map { mp4 ->
            val stem = mp4.nameWithoutExtension
            val jsonFile = File(mp4.parentFile, "$stem.json")
            val sidecar = if (jsonFile.exists()) {
                DarkroomFormatters.parseVideoSidecar(runCatching { jsonFile.readText() }.getOrDefault(""))
            } else {
                VideoSidecarMeta()
            }

            var durationMs = sidecar.durationMs
            var width = sidecar.width
            var height = sidecar.height
            var rotation = 0

            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(mp4.absolutePath)
                if (durationMs <= 0L) {
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 0L
                }
                if (width <= 0 || height <= 0) {
                    width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                        ?.toIntOrNull() ?: 0
                    height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                        ?.toIntOrNull() ?: 0
                }
                rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    ?.toIntOrNull() ?: 0
            } catch (_: Throwable) {
                // Keep sidecar fallback values if container metadata is incomplete.
            } finally {
                runCatching { retriever.release() }
            }

            if ((rotation == 90 || rotation == 270) && width > height) {
                val tmp = width
                width = height
                height = tmp
            }

            val stockName = sidecar.stockName
                ?: DarkroomFormatters.formatLogProfileFallback(sidecar.logProfile, isCinemaDng = false)
            val formatLabel = DarkroomFormatters.formatVideoFormatLabel(
                kind = DarkroomMediaKind.VIDEO_MP4,
                logProfile = sidecar.logProfile,
                bakeFilmInVideo = sidecar.bakeFilmInVideo,
            )
            val imuSamples = if (sidecar.imuSamples > 0L) {
                sidecar.imuSamples
            } else {
                countGcsvSamples(File(mp4.parentFile, "$stem.gcsv"))
            }

            DarkroomMediaItem(
                id = "mp4_${mp4.name}",
                kind = DarkroomMediaKind.VIDEO_MP4,
                timestampMs = sidecar.createdAtMs ?: mp4.lastModified(),
                stockName = stockName,
                stockKey = sidecar.stockKey ?: "",
                displayName = mp4.name,
                width = width,
                height = height,
                formatLabel = formatLabel,
                expandedFormatLabel = formatLabel,
                durationMs = durationMs,
                videoFile = mp4,
                initialTelemetry = DarkroomTelemetry(
                    iso = sidecar.iso,
                    shutterSeconds = sidecar.shutterSeconds,
                    fps = sidecar.fps,
                    focalLengthMm = sidecar.focalLengthMm,
                    imuSamples = imuSamples,
                    frameCount = sidecar.frameCount,
                ),
            )
        }
    }

    private fun loadCinemaDngItems(clipsDir: File): List<DarkroomMediaItem> {
        val dirs = clipsDir.listFiles { f -> f.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { dir ->
            val dngs = dir.listFiles { f -> f.isFile && f.extension.equals("dng", ignoreCase = true) }
                ?.sortedBy { it.name }
                ?: return@mapNotNull null
            if (dngs.isEmpty()) return@mapNotNull null

            val jsonFile = File(dir, "${dir.name}.json")
            val sidecar = if (jsonFile.exists()) {
                DarkroomFormatters.parseVideoSidecar(runCatching { jsonFile.readText() }.getOrDefault(""))
            } else {
                VideoSidecarMeta()
            }

            val fps = sidecar.fps ?: 24
            val frameCount = if (sidecar.frameCount > 0) sidecar.frameCount else dngs.size
            val durationMs = if (sidecar.durationMs > 0L) {
                sidecar.durationMs
            } else if (fps > 0) {
                ((frameCount.toDouble() / fps.toDouble()) * 1000.0).roundToLong()
            } else {
                0L
            }
            val imuSamples = if (sidecar.imuSamples > 0L) {
                sidecar.imuSamples
            } else {
                countGcsvSamples(File(dir, "${dir.name}.gcsv"))
            }
            val stockName = sidecar.stockName
                ?: DarkroomFormatters.formatLogProfileFallback(sidecar.logProfile, isCinemaDng = true)

            DarkroomMediaItem(
                id = "cdng_${dir.name}",
                kind = DarkroomMediaKind.VIDEO_CDNG,
                timestampMs = sidecar.createdAtMs ?: dir.lastModified(),
                stockName = stockName,
                stockKey = sidecar.stockKey ?: "",
                displayName = dir.name,
                width = sidecar.width,
                height = sidecar.height,
                formatLabel = "CDNG",
                expandedFormatLabel = "CINEMADNG",
                durationMs = durationMs,
                dngDir = dir,
                previewDngFile = dngs.firstOrNull(),
                initialTelemetry = DarkroomTelemetry(
                    iso = sidecar.iso,
                    shutterSeconds = sidecar.shutterSeconds,
                    fps = fps,
                    focalLengthMm = sidecar.focalLengthMm,
                    imuSamples = imuSamples,
                    frameCount = frameCount,
                ),
            )
        }
    }

    private fun countGcsvSamples(gcsv: File): Long {
        if (!gcsv.exists()) return 0L
        return runCatching {
            var count = 0L
            gcsv.forEachLine { line ->
                if (line.isNotEmpty() && (line[0].isDigit() || line[0] == '-')) count++
            }
            count
        }.getOrDefault(0L)
    }

    fun loadBitmap(
        context: Context,
        item: DarkroomMediaItem,
        maxDim: Int,
        useCache: Boolean = true,
    ): Bitmap? {
        if (!item.isDeveloped) return null
        val cacheKey = "${item.id}_$maxDim"
        if (useCache) {
            DarkroomMediaCache.getBitmap(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }
        }
        val decoded = when (item.kind) {
            DarkroomMediaKind.PHOTO -> item.photoItem?.let { decodeSampledPhoto(context, it, maxDim) }
            DarkroomMediaKind.VIDEO_MP4 -> item.videoFile?.let { decodeVideoThumbnail(it, maxDim) }
            DarkroomMediaKind.VIDEO_CDNG -> item.previewDngFile?.let { decodeDngPreview(it, maxDim) }
        }
        if (decoded != null && useCache) {
            DarkroomMediaCache.putBitmap(cacheKey, decoded)
        }
        return decoded
    }

    fun loadTelemetry(
        context: Context,
        item: DarkroomMediaItem,
        stock: FilmStock?,
    ): DarkroomTelemetry {
        if (item.kind != DarkroomMediaKind.PHOTO) {
            return item.initialTelemetry
        }
        DarkroomMediaCache.getTelemetry(item.id)?.let { return it }
        val photo = item.photoItem ?: return item.initialTelemetry
        val meta = WatermarkRenderer.readPhotoMetadata(context, photo, stock)
        val telemetry = DarkroomTelemetry(
            iso = meta.iso,
            shutterSeconds = meta.exposureTimeSec,
            apertureF = meta.apertureF?.toDouble(),
            focalLengthMm = meta.focalLengthMm?.toDouble(),
        )
        DarkroomMediaCache.putTelemetry(item.id, telemetry)
        return telemetry
    }

    private fun decodeVideoThumbnail(videoFile: File, maxDim: Int): Bitmap? {
        if (!videoFile.exists()) return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(videoFile.absolutePath)
            retriever.getScaledFrameAtTime(
                0L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                maxDim,
                maxDim,
            ) ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun decodeDngPreview(dngFile: File, maxDim: Int): Bitmap? = runCatching {
        if (!dngFile.exists()) return@runCatching null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(dngFile.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / maxDim)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(dngFile.absolutePath, opts)
    }.getOrNull()

    fun decodeSampledPhoto(context: Context, item: GalleryItem, maxDim: Int): Bitmap? = runCatching {
        val optsBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openPhotoStream(context, item)?.use { BitmapFactory.decodeStream(it, null, optsBounds) }
        if (optsBounds.outWidth <= 0 || optsBounds.outHeight <= 0) return@runCatching null
        val scale = maxOf(1, maxOf(optsBounds.outWidth, optsBounds.outHeight) / maxDim)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = scale }
        val rawBmp = openPhotoStream(context, item)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return@runCatching null
        val orientation = readExifOrientation(context, item)
        applyExifOrientation(rawBmp, orientation)
    }.getOrNull()

    private fun openPhotoStream(context: Context, item: GalleryItem) = runCatching {
        val path = item.filePath
        if (path != null && File(path).exists()) {
            File(path).inputStream()
        } else if (item.uri.isNotBlank()) {
            context.contentResolver.openInputStream(Uri.parse(item.uri))
        } else {
            null
        }
    }.getOrNull()

    private fun readExifOrientation(context: Context, item: GalleryItem): Int = runCatching {
        openPhotoStream(context, item)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }
        return runCatching {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) bitmap.recycle()
            rotated
        }.getOrDefault(bitmap)
    }
}
