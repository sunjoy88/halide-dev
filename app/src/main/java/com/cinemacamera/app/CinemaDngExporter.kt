package com.cinemacamera.app

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DngExportProgress(
    val copiedFiles: Int,
    val totalFiles: Int,
)

data class DngExportResult(
    val copiedFiles: Int,
    val destinationLabel: String,
)

/**
 * Exports a CinemaDNG take folder (`.dng` frames + `.gcsv` + `.json`) into a dedicated
 * `CinemaDNG/<take>` folder via Storage Access Framework (`DocumentsContract`).
 *
 * Scoped Storage on Android 10+ rejects writing arbitrary `.dng`/`.gcsv`/`.json` sequences
 * through `MediaStore.Files`, so we persist a one-time folder grant (hinting `DCIM` or a
 * user-chosen `CinemaDNG` folder) and stream-copy the sequence cleanly.
 */
object CinemaDngExporter {

    /** Initial picker location hinting Android's Files UI to open `DCIM/`. */
    fun initialCinemaDngUri(): Uri =
        Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADCIM")

    /** Backwards-compatible alias pointing to the updated initial picker URI. */
    fun initialMoviesUri(): Uri = initialCinemaDngUri()

    const val CINEMA_DNG_FOLDER_NAME = "CinemaDNG"
    private const val COPY_BUFFER_BYTES = 256 * 1024

    /** Returns true if we still hold persisted read+write access and the tree root is readable. */
    fun hasValidTreePermission(context: Context, treeUri: Uri?): Boolean {
        if (treeUri == null) return false
        val resolver = context.contentResolver
        val granted = resolver.persistedUriPermissions.any { perm ->
            perm.uri == treeUri && perm.isReadPermission && perm.isWritePermission
        }
        if (!granted) return false
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            resolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null,
            )?.use { it.moveToFirst() } == true
        }.getOrDefault(false)
    }

    /** Persists read+write permission for a user-selected tree URI. */
    fun persistTreePermission(context: Context, treeUri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(treeUri, flags)
    }

    /** Collects all exportable files in a CinemaDNG take directory in deterministic order. */
    fun collectSequenceFiles(takeDir: File): List<File> {
        if (!takeDir.exists() || !takeDir.isDirectory) return emptyList()
        val files = takeDir.listFiles { f ->
            f.isFile && (
                f.extension.equals("dng", ignoreCase = true) ||
                    f.extension.equals("gcsv", ignoreCase = true) ||
                    f.extension.equals("json", ignoreCase = true)
                )
        } ?: return emptyList()
        return files.sortedWith(
            compareBy<File>(
                {
                    when (it.extension.lowercase(Locale.US)) {
                        "dng" -> 0
                        "gcsv" -> 1
                        "json" -> 2
                        else -> 3
                    }
                },
                { it.name },
            )
        )
    }

    fun mimeTypeForFile(file: File): String = when (file.extension.lowercase(Locale.US)) {
        "dng" -> "image/x-adobe-dng"
        "gcsv" -> "text/csv"
        "json" -> "application/json"
        else -> "application/octet-stream"
    }

    /**
     * Avoid double-nesting `CinemaDNG/CinemaDNG/<take>` if the user selected
     * `CinemaDNG` (or `DCIM/CinemaDNG` / `DCIM/Halide/CinemaDNG`) directly.
     */
    fun shouldNestUnderCinemaDng(treeDocId: String): Boolean {
        val normalized = treeDocId.trimEnd('/', '\\')
        val lastSegment = normalized.substringAfterLast('/').substringAfterLast(':')
        return !lastSegment.equals(CINEMA_DNG_FOLDER_NAME, ignoreCase = true)
    }

    /** Formats a human-readable relative destination path for toast/status display. */
    fun formatDestinationLabel(treeDocId: String, takeFolderName: String): String {
        val cleaned = treeDocId.substringAfter(':', treeDocId).trim('/')
        val base = when {
            cleaned.isEmpty() -> CINEMA_DNG_FOLDER_NAME
            shouldNestUnderCinemaDng(treeDocId) -> "$cleaned/$CINEMA_DNG_FOLDER_NAME"
            else -> cleaned
        }
        return "$base/$takeFolderName"
    }

    /**
     * Copies every `.dng`, `.gcsv`, and `.json` file from [takeDir] into
     * `<treeUri>/CinemaDNG/<takeName>/` (or `<treeUri>/<takeName>/` when [treeUri]
     * already points to `CinemaDNG`). Runs synchronously — call on `Dispatchers.IO`.
     */
    fun exportTake(
        context: Context,
        takeDir: File,
        treeUri: Uri,
        onProgress: (DngExportProgress) -> Unit = {},
    ): DngExportResult {
        val files = collectSequenceFiles(takeDir)
        require(files.isNotEmpty()) { "No CinemaDNG files found in ${takeDir.name}" }

        val resolver = context.contentResolver
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val cinemaDngDocId = if (shouldNestUnderCinemaDng(rootDocId)) {
            findOrCreateDirectory(resolver, treeUri, rootDocId, CINEMA_DNG_FOLDER_NAME)
        } else {
            rootDocId
        }

        val desiredTakeName = takeDir.name
        val existingTake = findChildDirectory(resolver, treeUri, cinemaDngDocId, desiredTakeName)
        val finalTakeName = if (existingTake == null) {
            desiredTakeName
        } else {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            "${desiredTakeName}_$stamp"
        }
        val takeDocId = createDirectory(resolver, treeUri, cinemaDngDocId, finalTakeName)
        val takeDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, takeDocId)

        val buffer = ByteArray(COPY_BUFFER_BYTES)
        var copied = 0
        onProgress(DngExportProgress(0, files.size))

        for (src in files) {
            val mime = mimeTypeForFile(src)
            val destUri = DocumentsContract.createDocument(resolver, takeDocUri, mime, src.name)
                ?: error("Failed to create ${src.name} in destination folder")
            try {
                resolver.openOutputStream(destUri, "w")?.use { out ->
                    src.inputStream().use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                        }
                        out.flush()
                    }
                } ?: error("Could not open output stream for ${src.name}")
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(resolver, destUri) }
                throw e
            }
            copied++
            onProgress(DngExportProgress(copied, files.size))
        }

        return DngExportResult(
            copiedFiles = copied,
            destinationLabel = formatDestinationLabel(rootDocId, finalTakeName),
        )
    }

    private fun findOrCreateDirectory(
        resolver: ContentResolver,
        treeUri: Uri,
        parentDocId: String,
        name: String,
    ): String = findChildDirectory(resolver, treeUri, parentDocId, name)
        ?: createDirectory(resolver, treeUri, parentDocId, name)

    private fun createDirectory(
        resolver: ContentResolver,
        treeUri: Uri,
        parentDocId: String,
        name: String,
    ): String {
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
        val created = DocumentsContract.createDocument(
            resolver,
            parentUri,
            DocumentsContract.Document.MIME_TYPE_DIR,
            name,
        ) ?: error("Failed to create directory \"$name\"")
        return DocumentsContract.getDocumentId(created)
    }

    private fun findChildDirectory(
        resolver: ContentResolver,
        treeUri: Uri,
        parentDocId: String,
        displayName: String,
    ): String? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR &&
                    name.equals(displayName, ignoreCase = true) &&
                    idIdx >= 0
                ) {
                    return cursor.getString(idIdx)
                }
            }
        }
        return null
    }
}
