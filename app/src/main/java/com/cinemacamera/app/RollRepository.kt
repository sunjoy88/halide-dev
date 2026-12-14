package com.cinemacamera.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.cinemacamera.domain.GalleryItem
import com.cinemacamera.domain.RollState
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Manages optional M-Film Roll Mode (12/24/36 exposures, optional shoot-blind/develop later)
 * and the in-app gallery index for developed photos (published to MediaStore DCIM/Halide)
 * alongside optional paired DNG stills.
 */
@Singleton
class RollRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val rollFile = File(context.filesDir, "roll_state.json")
    private val indexFile = File(context.filesDir, "gallery_index.json")

    private val _rollState = MutableStateFlow(loadRollState())
    val rollState: StateFlow<RollState> = _rollState.asStateFlow()

    private val _galleryItems = MutableStateFlow(loadGalleryItems())
    val galleryItems: StateFlow<List<GalleryItem>> = _galleryItems.asStateFlow()

    fun pendingDir(rollNumber: Int): File =
        File(context.filesDir, "pending_rolls/roll_%03d".format(rollNumber)).apply { mkdirs() }

    fun dngStillsDir(): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DCIM) ?: context.filesDir
        return File(base, "Halide-RAW").apply { mkdirs() }
    }

    fun tempWorkDir(): File = File(context.cacheDir, "still_work").apply { mkdirs() }

    fun setRollEnabled(enabled: Boolean) {
        updateRoll { copy(enabled = enabled) }
    }

    fun setRollCapacity(capacity: Int) {
        updateRoll { copy(capacity = capacity.coerceIn(12, 36)) }
    }

    fun setBlindDevelopMode(blind: Boolean) {
        updateRoll { copy(blindDevelopMode = blind) }
    }

    fun startFreshRoll() {
        updateRoll {
            copy(
                rollNumber = if (frameCount > 0) rollNumber + 1 else rollNumber,
                frameCount = 0,
            )
        }
    }

    /**
     * Save a freshly captured JPEG (and optional DNG path).
     * When Roll Mode + Blind Shooting is enabled, holds the frame inside private darkroom storage
     * until [developPendingFrames] is triggered; otherwise publishes straight to MediaStore.
     */
    fun recordCapturedPhoto(
        tempJpegFile: File,
        dngFile: File?,
        stockKey: String,
        stockName: String,
        width: Int,
        height: Int,
        timestampMs: Long,
    ): GalleryItem? {
        val roll = _rollState.value
        val nextFrame = if (roll.enabled) roll.frameCount + 1 else null
        val displayName = buildString {
            append("MFILM_")
            if (roll.enabled) {
                append("R%03d_%02d_".format(roll.rollNumber, nextFrame))
            }
            append(stockKey.uppercase())
            append("_")
            append(timestampMs)
            append(".jpg")
        }

        val item: GalleryItem
        if (roll.enabled && roll.blindDevelopMode) {
            val dest = File(pendingDir(roll.rollNumber), displayName)
            tempJpegFile.copyTo(dest, overwrite = true)
            tempJpegFile.delete()
            item = GalleryItem(
                id = "pending_${timestampMs}",
                uri = Uri.fromFile(dest).toString(),
                filePath = dest.absolutePath,
                dngPath = dngFile?.takeIf { it.exists() }?.absolutePath,
                displayName = displayName,
                stockKey = stockKey,
                stockName = stockName,
                width = width,
                height = height,
                timestampMs = timestampMs,
                rollNumber = roll.rollNumber,
                frameNumber = nextFrame,
                isVideo = false,
                isDeveloped = false,
            )
        } else {
            val uri = publishJpegToMediaStore(tempJpegFile, displayName)
            val fallbackFile = if (uri == null) {
                File(dngStillsDir(), displayName).also { tempJpegFile.copyTo(it, overwrite = true) }
            } else null
            tempJpegFile.delete()
            item = GalleryItem(
                id = "photo_${timestampMs}",
                uri = uri?.toString() ?: fallbackFile?.let { Uri.fromFile(it).toString() } ?: "",
                filePath = fallbackFile?.absolutePath,
                dngPath = dngFile?.takeIf { it.exists() }?.absolutePath,
                displayName = displayName,
                stockKey = stockKey,
                stockName = stockName,
                width = width,
                height = height,
                timestampMs = timestampMs,
                rollNumber = if (roll.enabled) roll.rollNumber else null,
                frameNumber = nextFrame,
                isVideo = false,
                isDeveloped = true,
            )
        }

        val newList = listOf(item) + _galleryItems.value
        _galleryItems.value = newList
        saveGalleryItems(newList)

        if (roll.enabled) {
            updateRoll { copy(frameCount = (frameCount + 1).coerceAtMost(capacity)) }
        }
        return item
    }

    /** Develop all blind pending frames: publishes to MediaStore DCIM/Halide & advances roll. */
    fun developPendingFrames(): Int {
        val current = _galleryItems.value
        var developed = 0
        val updated = current.map { item ->
            val path = item.filePath
            if (!item.isDeveloped && !path.isNullOrBlank()) {
                val f = File(path)
                if (f.exists()) {
                    val uri = publishJpegToMediaStore(f, item.displayName)
                    if (uri != null) {
                        f.delete()
                        developed++
                        item.copy(
                            uri = uri.toString(),
                            filePath = null,
                            isDeveloped = true,
                        )
                    } else {
                        developed++
                        item.copy(isDeveloped = true)
                    }
                } else {
                    item
                }
            } else {
                item
            }
        }
        _galleryItems.value = updated
        saveGalleryItems(updated)
        if (_rollState.value.enabled && (_rollState.value.frameCount > 0 || developed > 0)) {
            updateRoll {
                copy(
                    rollNumber = rollNumber + 1,
                    frameCount = 0,
                    developedRollsCount = developedRollsCount + 1,
                )
            }
        }
        return developed
    }

    fun deleteItem(item: GalleryItem) {
        runCatching {
            if (item.uri.startsWith("content://")) {
                context.contentResolver.delete(Uri.parse(item.uri), null, null)
            }
        }
        item.filePath?.let { runCatching { File(it).delete() } }
        item.dngPath?.let { runCatching { File(it).delete() } }
        val filtered = _galleryItems.value.filterNot { it.id == item.id }
        _galleryItems.value = filtered
        saveGalleryItems(filtered)
    }

    fun pendingCount(): Int = _galleryItems.value.count { !it.isDeveloped }

    /**
     * Exports a developed still's companion RAW `.dng` (when present) or ensures the JPEG is
     * published to `DCIM/Halide` in MediaStore. Returns a user-facing status label on success.
     */
    fun exportStillToDcimHalide(item: GalleryItem): String? {
        if (!item.isDeveloped) return null
        val dngFile = item.dngPath?.let(::File)?.takeIf { it.exists() }
        if (dngFile != null) {
            val dngUri = publishFileToMediaStore(
                sourceFile = dngFile,
                displayName = dngFile.name,
                mimeType = "image/x-adobe-dng",
            )
            if (dngUri != null) {
                return "Exported ${dngFile.name} to DCIM/Halide"
            }
        }
        val uriExists = item.uri.startsWith("content://") && runCatching {
            context.contentResolver.openFileDescriptor(Uri.parse(item.uri), "r")?.use { true } == true
        }.getOrDefault(false)
        if (uriExists) {
            return "${item.displayName} is already in DCIM/Halide"
        }
        val localFile = item.filePath?.let(::File)?.takeIf { it.exists() } ?: return null
        val published = publishJpegToMediaStore(localFile, item.displayName) ?: return null
        val updated = _galleryItems.value.map {
            if (it.id == item.id) it.copy(uri = published.toString()) else it
        }
        _galleryItems.value = updated
        saveGalleryItems(updated)
        return "Exported ${item.displayName} to DCIM/Halide"
    }

    private fun publishJpegToMediaStore(sourceFile: File, displayName: String): Uri? =
        publishFileToMediaStore(sourceFile, displayName, "image/jpeg")

    private fun publishFileToMediaStore(
        sourceFile: File,
        displayName: String,
        mimeType: String,
    ): Uri? {
        return runCatching {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/Halide")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching null
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: error("openOutputStream returned null")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            uri
        }.getOrNull()
    }

    private fun updateRoll(transform: RollState.() -> RollState) {
        val updated = _rollState.value.transform()
        _rollState.value = updated
        saveRollState(updated)
    }

    private fun loadRollState(): RollState {
        if (!rollFile.exists()) return RollState()
        return runCatching {
            val o = JSONObject(rollFile.readText())
            RollState(
                enabled = o.optBoolean("enabled", false),
                rollNumber = o.optInt("rollNumber", 1),
                capacity = o.optInt("capacity", 36),
                frameCount = o.optInt("frameCount", 0),
                blindDevelopMode = o.optBoolean("blindDevelopMode", false),
                developedRollsCount = o.optInt("developedRollsCount", 0),
            )
        }.getOrDefault(RollState())
    }

    private fun saveRollState(r: RollState) {
        runCatching {
            val o = JSONObject().apply {
                put("enabled", r.enabled)
                put("rollNumber", r.rollNumber)
                put("capacity", r.capacity)
                put("frameCount", r.frameCount)
                put("blindDevelopMode", r.blindDevelopMode)
                put("developedRollsCount", r.developedRollsCount)
            }
            rollFile.writeText(o.toString(2))
        }
    }

    private fun loadGalleryItems(): List<GalleryItem> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(indexFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        GalleryItem(
                            id = o.getString("id"),
                            uri = o.optString("uri", ""),
                            filePath = o.optString("filePath").ifBlank { null },
                            dngPath = o.optString("dngPath").ifBlank { null },
                            displayName = o.optString("displayName", ""),
                            stockKey = o.optString("stockKey", "portra400"),
                            stockName = o.optString("stockName", "Portra 400"),
                            width = o.optInt("width", 0),
                            height = o.optInt("height", 0),
                            timestampMs = o.optLong("timestampMs", 0L),
                            rollNumber = if (o.isNull("rollNumber")) null else o.optInt("rollNumber"),
                            frameNumber = if (o.isNull("frameNumber")) null else o.optInt("frameNumber"),
                            isVideo = o.optBoolean("isVideo", false),
                            isDeveloped = o.optBoolean("isDeveloped", true),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveGalleryItems(items: List<GalleryItem>) {
        runCatching {
            val arr = JSONArray()
            items.take(300).forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("uri", item.uri)
                        put("filePath", item.filePath ?: JSONObject.NULL)
                        put("dngPath", item.dngPath ?: JSONObject.NULL)
                        put("displayName", item.displayName)
                        put("stockKey", item.stockKey)
                        put("stockName", item.stockName)
                        put("width", item.width)
                        put("height", item.height)
                        put("timestampMs", item.timestampMs)
                        put("rollNumber", item.rollNumber ?: JSONObject.NULL)
                        put("frameNumber", item.frameNumber ?: JSONObject.NULL)
                        put("isVideo", item.isVideo)
                        put("isDeveloped", item.isDeveloped)
                    }
                )
            }
            indexFile.writeText(arr.toString(2))
        }
    }
}
