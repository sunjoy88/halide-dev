package com.cinemacamera.app

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.cinemacamera.domain.CaptureSettings
import com.cinemacamera.domain.SlateInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class PreferencesBackupSnapshot(
    val schemaVersion: Int,
    val appVersion: String,
    val updatedAtEpochMs: Long,
    val captureSettings: CaptureSettings?,
    val slate: SlateInfo?,
    val favoriteFilmKeys: Set<String>,
    val recentFilmKeys: List<String>,
    val source: String,
)

sealed interface PreferencesBackupStatus {
    data object Idle : PreferencesBackupStatus
    data object Saving : PreferencesBackupStatus
    data object Restoring : PreferencesBackupStatus
    data class Saved(val updatedAtMs: Long, val favoriteCount: Int) : PreferencesBackupStatus
    data class Restored(val updatedAtMs: Long, val favoriteCount: Int, val source: String) : PreferencesBackupStatus
    data class NeedsPermission(val message: String) : PreferencesBackupStatus
    data class NotFound(val message: String) : PreferencesBackupStatus
    data class Error(val message: String) : PreferencesBackupStatus
}

sealed interface BackupReadResult {
    data class Found(val snapshot: PreferencesBackupSnapshot) : BackupReadResult
    data class NeedsPermission(val message: String) : BackupReadResult
    data class NotFound(val message: String) : BackupReadResult
    data class Error(val message: String) : BackupReadResult
}

/**
 * Mirrors user preferences, slate info, and favorite/recent film stocks to
 * `Documents/Halide/Preferences/halide_preferences.json` so user setups survive
 * app upgrades and reinstalls.
 *
 * Android 11+ Scoped Storage blocks non-media MIME types (`application/json`)
 * inside `DCIM/`, whereas `Documents/` permits JSON read/write through
 * `MediaStore.Files` without extra permissions. Keeps a legacy `DCIM` read
 * fallback and explicit SAF document-picker retry for cross-install recovery.
 */
@Singleton
class PreferencesBackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsStore: SettingsStore,
) {
    private val _status = MutableStateFlow<PreferencesBackupStatus>(PreferencesBackupStatus.Idle)
    val status: StateFlow<PreferencesBackupStatus> = _status.asStateFlow()

    fun setStatus(next: PreferencesBackupStatus) {
        _status.value = next
    }

    fun saveBackup(
        appVersion: String,
        settings: CaptureSettings,
        slate: SlateInfo,
        favoriteKeys: Set<String>,
        recentKeys: List<String>,
    ): PreferencesBackupStatus {
        _status.value = PreferencesBackupStatus.Saving
        val nowMs = System.currentTimeMillis()
        val payload = buildJson(
            appVersion = appVersion,
            updatedAtMs = nowMs,
            settings = settings,
            slate = slate,
            favoriteKeys = favoriteKeys,
            recentKeys = recentKeys,
        ).toString(2)

        val bytes = payload.toByteArray(Charsets.UTF_8)
        val savedViaMediaStore = writeViaMediaStore(bytes)
        val saved = if (savedViaMediaStore) true else writeViaDirectFile(bytes)
        val next = if (saved) {
            PreferencesBackupStatus.Saved(updatedAtMs = nowMs, favoriteCount = favoriteKeys.size)
        } else {
            PreferencesBackupStatus.Error("Unable to write config under $RELATIVE_PATH_LABEL")
        }
        _status.value = next
        return next
    }

    fun readBackup(): BackupReadResult {
        _status.value = PreferencesBackupStatus.Restoring
        val result = when (val ms = readViaMediaStore(RELATIVE_PATH)) {
            is BackupReadResult.Found -> ms
            is BackupReadResult.NeedsPermission -> {
                when (val direct = readViaDirectFile(directBackupFile())) {
                    is BackupReadResult.Found -> direct
                    else -> ms
                }
            }
            is BackupReadResult.NotFound, is BackupReadResult.Error -> {
                when (val direct = readViaDirectFile(directBackupFile())) {
                    is BackupReadResult.Found -> direct
                    is BackupReadResult.NeedsPermission -> direct
                    else -> when (val legacyMs = readViaMediaStore(LEGACY_RELATIVE_PATH)) {
                        is BackupReadResult.Found -> legacyMs
                        else -> when (val legacyDirect = readViaDirectFile(legacyBackupFile())) {
                            is BackupReadResult.Found -> legacyDirect
                            else -> ms
                        }
                    }
                }
            }
        }
        when (result) {
            is BackupReadResult.Found -> _status.value = PreferencesBackupStatus.Restored(
                updatedAtMs = result.snapshot.updatedAtEpochMs,
                favoriteCount = result.snapshot.favoriteFilmKeys.size,
                source = result.snapshot.source,
            )
            is BackupReadResult.NeedsPermission -> _status.value = PreferencesBackupStatus.NeedsPermission(result.message)
            is BackupReadResult.NotFound -> _status.value = PreferencesBackupStatus.NotFound(result.message)
            is BackupReadResult.Error -> _status.value = PreferencesBackupStatus.Error(result.message)
        }
        return result
    }

    fun readFromUri(uri: Uri): BackupReadResult {
        _status.value = PreferencesBackupStatus.Restoring
        val result = try {
            val text = context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(Charsets.UTF_8).readText()
            } ?: return BackupReadResult.Error("Could not open selected config file.").also {
                _status.value = PreferencesBackupStatus.Error(it.message)
            }
            val parsed = parseBackupJson(text, source = "Selected file")
                ?: return BackupReadResult.Error("Invalid Halide preferences JSON file.").also {
                    _status.value = PreferencesBackupStatus.Error(it.message)
                }
            BackupReadResult.Found(parsed)
        } catch (se: SecurityException) {
            BackupReadResult.NeedsPermission("Storage permission denied for the selected config file.")
        } catch (t: Throwable) {
            BackupReadResult.Error("Restore failed: ${t.message ?: "unknown error"}")
        }
        when (result) {
            is BackupReadResult.Found -> _status.value = PreferencesBackupStatus.Restored(
                updatedAtMs = result.snapshot.updatedAtEpochMs,
                favoriteCount = result.snapshot.favoriteFilmKeys.size,
                source = result.snapshot.source,
            )
            is BackupReadResult.NeedsPermission -> _status.value = PreferencesBackupStatus.NeedsPermission(result.message)
            is BackupReadResult.NotFound -> _status.value = PreferencesBackupStatus.NotFound(result.message)
            is BackupReadResult.Error -> _status.value = PreferencesBackupStatus.Error(result.message)
        }
        return result
    }

    private fun buildJson(
        appVersion: String,
        updatedAtMs: Long,
        settings: CaptureSettings,
        slate: SlateInfo,
        favoriteKeys: Set<String>,
        recentKeys: List<String>,
    ): JSONObject = JSONObject().apply {
        put("schemaVersion", SCHEMA_VERSION)
        put("appVersion", appVersion)
        put("updatedAtEpochMs", updatedAtMs)
        put("captureSettings", settingsStore.exportSettingsJson(settings))
        put("slate", JSONObject().apply {
            put("roll", slate.roll)
            put("scene", slate.scene)
            put("take", slate.take)
        })
        put("favoriteFilmKeys", JSONArray(favoriteKeys.toList()))
        put("recentFilmKeys", JSONArray(recentKeys))
    }

    private fun parseBackupJson(rawText: String, source: String): PreferencesBackupSnapshot? = runCatching {
        val root = JSONObject(rawText)
        val settingsObj = root.optJSONObject("captureSettings")
        val slateObj = root.optJSONObject("slate")
        val defaults = SlateInfo()
        val parsedSettings = settingsObj?.let { settingsStore.parseSettingsJson(it) }
        val parsedSlate = slateObj?.let {
            SlateInfo(
                roll = it.optString("roll", defaults.roll).ifBlank { defaults.roll },
                scene = it.optString("scene", defaults.scene).ifBlank { defaults.scene },
                take = it.optInt("take", defaults.take),
            )
        }
        val favArr = root.optJSONArray("favoriteFilmKeys")
        val favs = buildSet {
            if (favArr != null) {
                for (i in 0 until favArr.length()) {
                    val key = favArr.optString(i).trim()
                    if (key.isNotEmpty()) add(key)
                }
            }
        }
        val recArr = root.optJSONArray("recentFilmKeys")
        val recents = buildList {
            if (recArr != null) {
                for (i in 0 until recArr.length()) {
                    val key = recArr.optString(i).trim()
                    if (key.isNotEmpty()) add(key)
                }
            }
        }
        PreferencesBackupSnapshot(
            schemaVersion = root.optInt("schemaVersion", SCHEMA_VERSION),
            appVersion = root.optString("appVersion", "unknown"),
            updatedAtEpochMs = root.optLong("updatedAtEpochMs", System.currentTimeMillis()),
            captureSettings = parsedSettings,
            slate = parsedSlate,
            favoriteFilmKeys = favs,
            recentFilmKeys = recents,
            source = source,
        )
    }.getOrNull()

    private fun writeViaMediaStore(bytes: ByteArray): Boolean = runCatching {
        val resolver = context.contentResolver
        val collection = MediaStore.Files.getContentUri("external")
        val existingUri = findMediaStoreUri(RELATIVE_PATH)
        val targetUri = if (existingUri != null) {
            existingUri
        } else {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, BACKUP_FILE_NAME)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_PATH)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            resolver.insert(collection, values) ?: return false
        }
        resolver.openOutputStream(targetUri, "wt")?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: return false
        if (existingUri == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(targetUri, done, null, null)
        }
        true
    }.getOrDefault(false)

    private fun findMediaStoreUri(relativePath: String): Uri? = runCatching {
        val resolver = context.contentResolver
        val collection = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.DATE_MODIFIED,
        )
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
        } else {
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
        }
        val args = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(BACKUP_FILE_NAME, "$relativePath%")
        } else {
            arrayOf(BACKUP_FILE_NAME)
        }
        resolver.query(
            collection,
            projection,
            selection,
            args,
            "${MediaStore.MediaColumns.DATE_MODIFIED} DESC",
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                ContentUris.withAppendedId(collection, id)
            } else {
                null
            }
        }
    }.getOrNull()

    private fun readViaMediaStore(relativePath: String): BackupReadResult = try {
        val label = "$relativePath$BACKUP_FILE_NAME"
        val uri = findMediaStoreUri(relativePath)
            ?: return BackupReadResult.NotFound("No config found in $label")
        val text = context.contentResolver.openInputStream(uri)?.use { stream ->
            stream.bufferedReader(Charsets.UTF_8).readText()
        } ?: return BackupReadResult.NeedsPermission(
            "Android scoped storage requires selecting $BACKUP_FILE_NAME after reinstall.",
        )
        val parsed = parseBackupJson(text, source = label)
            ?: return BackupReadResult.Error("Backup file in $label could not be parsed.")
        BackupReadResult.Found(parsed)
    } catch (_: SecurityException) {
        BackupReadResult.NeedsPermission(
            "Android scoped storage blocked automatic read. Tap Restore / Retry to select $BACKUP_FILE_NAME.",
        )
    } catch (t: Throwable) {
        BackupReadResult.Error("Could not read $relativePath$BACKUP_FILE_NAME: ${t.message ?: "unknown error"}")
    }

    private fun directBackupFile(): File {
        val docs = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        val dir = File(docs, "Halide/Preferences")
        return File(dir, BACKUP_FILE_NAME)
    }

    private fun legacyBackupFile(): File {
        val dcim = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM)
        val dir = File(dcim, "Halide/Preferences")
        return File(dir, BACKUP_FILE_NAME)
    }

    private fun writeViaDirectFile(bytes: ByteArray): Boolean = runCatching {
        val file = directBackupFile()
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
        true
    }.getOrDefault(false)

    private fun readViaDirectFile(file: File): BackupReadResult = try {
        if (!file.exists()) {
            BackupReadResult.NotFound("No config found in $RELATIVE_PATH_LABEL")
        } else if (!file.canRead()) {
            BackupReadResult.NeedsPermission(
                "Permission needed to read ${file.path}. Tap Restore / Retry to select the file.",
            )
        } else {
            val parsed = parseBackupJson(file.readText(Charsets.UTF_8), source = RELATIVE_PATH_LABEL)
                ?: return BackupReadResult.Error("Backup file could not be parsed.")
            BackupReadResult.Found(parsed)
        }
    } catch (_: SecurityException) {
        BackupReadResult.NeedsPermission(
            "Permission needed to read $RELATIVE_PATH_LABEL. Tap Restore / Retry to select the file.",
        )
    } catch (t: Throwable) {
        BackupReadResult.Error("Could not read $RELATIVE_PATH_LABEL: ${t.message ?: "unknown error"}")
    }

    companion object {
        const val SCHEMA_VERSION = 1
        const val BACKUP_FILE_NAME = "halide_preferences.json"
        const val RELATIVE_PATH = "Documents/Halide/Preferences/"
        const val RELATIVE_PATH_LABEL = "Documents/Halide/Preferences/$BACKUP_FILE_NAME"
        private const val LEGACY_RELATIVE_PATH = "DCIM/Halide/Preferences/"

        fun formatTimestamp(epochMs: Long): String {
            if (epochMs <= 0L) return ""
            return runCatching {
                SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(epochMs))
            }.getOrDefault("")
        }
    }
}
