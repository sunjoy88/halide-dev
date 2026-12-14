package com.cinemacamera.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.cinemacamera.domain.GalleryItem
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
 * Manages the in-app gallery index for captured photos (published directly to MediaStore
 * `DCIM/Halide`) alongside optional paired DNG stills.
 */
@Singleton
class RollRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val indexFile = File(context.filesDir, "gallery_index.json")

    private val _galleryItems = MutableStateFlow(loadGalleryItems())
    val galleryItems: StateFlow<List<GalleryItem>> = _galleryItems.asStateFlow()

    fun dngStillsDir(): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DCIM) ?: context.filesDir
        return File(base, "Halide-RAW").apply { mkdirs() }
    }

    fun tempWorkDir(): File = File(context.cacheDir, "still_work").apply { mkdirs() }

    /**
     * Save a freshly captured JPEG (and optional DNG path), publishing straight to MediaStore
     * `DCIM/Halide`.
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
        val displayName = "MFILM_${stockKey.uppercase()}_${timestampMs}.jpg"

        val uri = publishJpegToMediaStore(tempJpegFile, displayName)
        val fallbackFile = if (uri == null) {
            File(dngStillsDir(), displayName).also { tempJpegFile.copyTo(it, overwrite = true) }
        } else {
            null
        }
        tempJpegFile.delete()

        val item = GalleryItem(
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
            isVideo = false,
        )

        val newList = listOf(item) + _galleryItems.value
        _galleryItems.value = newList
        saveGalleryItems(newList)
        return item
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

    /**
     * Exports a captured still's companion RAW `.dng` (when present) or ensures the JPEG is
     * published to `DCIM/Halide` in MediaStore. Returns a user-facing status label on success.
     */
    fun exportStillToDcimHalide(item: GalleryItem): String? {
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
                            isVideo = o.optBoolean("isVideo", false),
                        ),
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
                        put("isVideo", item.isVideo)
                    },
                )
            }
            indexFile.writeText(arr.toString(2))
        }
    }
}
