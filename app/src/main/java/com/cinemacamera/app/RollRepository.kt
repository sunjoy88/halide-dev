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
     * Save a freshly captured still frame, honoring JPEG / RAW / RAW+JPG output selection.
     * Always indexes the photo locally and publishes requested assets to MediaStore `DCIM/Halide`.
     */
    fun recordCapturedPhoto(
        tempJpegFile: File,
        dngFile: File?,
        stockKey: String,
        stockName: String,
        width: Int,
        height: Int,
        timestampMs: Long,
        publishJpeg: Boolean = true,
        publishDng: Boolean = false,
    ): GalleryItem? {
        val displayName = if (publishJpeg) {
            "MFILM_${stockKey.uppercase()}_${timestampMs}.jpg"
        } else {
            dngFile?.name ?: "MFILM_${stockKey.uppercase()}_${timestampMs}.dng"
        }

        val jpegUri = if (publishJpeg) publishJpegToMediaStore(tempJpegFile, displayName) else null
        val dngExists = dngFile?.takeIf { it.exists() }
        val dngUri = if (publishDng && dngExists != null) {
            publishFileToMediaStore(
                sourceFile = dngExists,
                displayName = dngExists.name,
                mimeType = "image/x-adobe-dng",
            )
        } else {
            null
        }

        val fallbackFile = if (!publishJpeg || jpegUri == null) {
            val previewName = if (publishJpeg) displayName else "MFILM_${stockKey.uppercase()}_${timestampMs}_preview.jpg"
            File(dngStillsDir(), previewName).also { tempJpegFile.copyTo(it, overwrite = true) }
        } else {
            null
        }
        tempJpegFile.delete()

        val primaryUri = when {
            jpegUri != null -> jpegUri.toString()
            dngUri != null -> dngUri.toString()
            fallbackFile != null -> Uri.fromFile(fallbackFile).toString()
            else -> ""
        }

        val item = GalleryItem(
            id = "photo_${timestampMs}",
            uri = primaryUri,
            filePath = fallbackFile?.absolutePath,
            dngPath = dngExists?.absolutePath,
            displayName = displayName,
            stockKey = stockKey,
            stockName = stockName,
            width = width,
            height = height,
            timestampMs = timestampMs,
            isVideo = false,
        )

        val newList = (listOf(item) + _galleryItems.value.filterNot { it.id == item.id })
            .sortedByDescending { it.timestampMs }
        _galleryItems.value = newList
        saveGalleryItems(newList)
        return item
    }

    /**
     * Scans only `DCIM/Halide` in MediaStore.Images.Media and merges any photos captured by
     * older or reinstalled versions of the app into the in-app gallery feed without duplicating
     * locally indexed items or losing their film-stock metadata.
     */
    fun syncFromMediaStore() {
        val current = _galleryItems.value
        val byUri = current.filter { it.uri.isNotBlank() }.associateBy { it.uri }.toMutableMap()
        val byName = current.filter { it.displayName.isNotBlank() }.associateBy { it.displayName.lowercase() }.toMutableMap()
        val byDngName = current.mapNotNull { item ->
            item.dngPath?.let { File(it).name.lowercase() }?.let { it to item }
        }.toMap().toMutableMap()

        val recovered = mutableListOf<GalleryItem>()
        runCatching {
            val resolver = context.contentResolver
            val projection = buildList {
                add(MediaStore.Images.Media._ID)
                add(MediaStore.Images.Media.DISPLAY_NAME)
                add(MediaStore.Images.Media.MIME_TYPE)
                add(MediaStore.Images.Media.WIDTH)
                add(MediaStore.Images.Media.HEIGHT)
                add(MediaStore.Images.Media.DATE_TAKEN)
                add(MediaStore.Images.Media.DATE_ADDED)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    add(MediaStore.Images.Media.RELATIVE_PATH)
                } else {
                    add(MediaStore.Images.Media.DATA)
                }
            }.toTypedArray()

            val selection: String
            val selectionArgs: Array<String>
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                selection = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
                selectionArgs = arrayOf("${Environment.DIRECTORY_DCIM}/Halide%")
            } else {
                selection = "${MediaStore.Images.Media.DATA} LIKE ?"
                selectionArgs = arrayOf("%/${Environment.DIRECTORY_DCIM}/Halide/%")
            }

            val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"
            resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(MediaStore.Images.Media.MIME_TYPE)
                val wCol = cursor.getColumnIndex(MediaStore.Images.Media.WIDTH)
                val hCol = cursor.getColumnIndex(MediaStore.Images.Media.HEIGHT)
                val takenCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
                val addedCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)

                val knownStockNames = current.associate { it.stockKey.lowercase() to it.stockName }

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val displayName = cursor.getString(nameCol) ?: continue
                    val mime = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else ""
                    val lower = displayName.lowercase()
                    val isDng = lower.endsWith(".dng") || mime.contains("dng", ignoreCase = true)
                    val contentUri = android.content.ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        id,
                    ).toString()

                    if (contentUri in byUri || lower in byName) continue
                    if (isDng && lower in byDngName) continue

                    // Skip standalone DNG if a matching timestamp JPEG already represents the shot
                    val parsedMeta = parseMediaStoreFilename(displayName, knownStockNames)
                    val dateTaken = if (takenCol >= 0 && !cursor.isNull(takenCol)) cursor.getLong(takenCol) else 0L
                    val dateAddedMs = if (addedCol >= 0 && !cursor.isNull(addedCol)) cursor.getLong(addedCol) * 1000L else 0L
                    val ts = parsedMeta.timestampMs ?: dateTaken.takeIf { it > 0L } ?: dateAddedMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                    val width = if (wCol >= 0 && !cursor.isNull(wCol)) cursor.getInt(wCol) else 0
                    val height = if (hCol >= 0 && !cursor.isNull(hCol)) cursor.getInt(hCol) else 0

                    val item = GalleryItem(
                        id = "ms_${id}",
                        uri = contentUri,
                        filePath = null,
                        dngPath = null,
                        displayName = displayName,
                        stockKey = parsedMeta.stockKey,
                        stockName = parsedMeta.stockName,
                        width = width,
                        height = height,
                        timestampMs = ts,
                        isVideo = false,
                    )
                    byUri[contentUri] = item
                    byName[lower] = item
                    recovered.add(item)
                }
            }
        }

        if (recovered.isNotEmpty()) {
            // If a recovered JPG and a recovered DNG share the same capture timestamp, keep the JPG as primary
            val jpgTimestamps = recovered.filterNot { it.displayName.lowercase().endsWith(".dng") }
                .map { it.timestampMs }
                .toSet()
            val dedupedRecovered = recovered.filterNot { item ->
                item.displayName.lowercase().endsWith(".dng") && item.timestampMs in jpgTimestamps
            }
            val existingIds = current.map { it.id }.toSet()
            val merged = (current + dedupedRecovered.filterNot { it.id in existingIds })
                .sortedByDescending { it.timestampMs }
            _galleryItems.value = merged
            saveGalleryItems(merged)
        }
    }

    private data class ParsedFilenameMeta(
        val stockKey: String,
        val stockName: String,
        val timestampMs: Long?,
    )

    private fun parseMediaStoreFilename(
        displayName: String,
        knownStockNames: Map<String, String>,
    ): ParsedFilenameMeta {
        val stem = displayName.substringBeforeLast('.')
        // Format: MFILM_<STOCK>_<TIMESTAMP> or MFILM_<TIMESTAMP>_<STOCK>
        if (stem.startsWith("MFILM_", ignoreCase = true)) {
            val parts = stem.substring(6).split('_').filter { it.isNotBlank() }
            val tsToken = parts.firstOrNull { it.length >= 12 && it.all(Char::isDigit) }?.toLongOrNull()
            val stockToken = parts.firstOrNull { it.any(Char::isLetter) }?.lowercase() ?: "portra400"
            val readableName = knownStockNames[stockToken]
                ?: stockToken.replace('-', ' ').replaceFirstChar { it.uppercase() }
            return ParsedFilenameMeta(
                stockKey = stockToken,
                stockName = readableName,
                timestampMs = tsToken,
            )
        }
        return ParsedFilenameMeta(
            stockKey = "halide",
            stockName = "Halide Archive",
            timestampMs = null,
        )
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
