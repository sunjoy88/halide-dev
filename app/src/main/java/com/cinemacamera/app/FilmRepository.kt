package com.cinemacamera.app

import android.content.Context
import android.util.LruCache
import com.cinemacamera.domain.CaptureSettings
import com.cinemacamera.domain.ColorPipelineMode
import com.cinemacamera.domain.FilmBadge
import com.cinemacamera.domain.FilmCategory
import com.cinemacamera.domain.FilmLookParams
import com.cinemacamera.domain.FilmStock
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Pure JVM parser for assets/films/catalog.json so both app & unit tests share one schema. */
object FilmCatalogParser {
    const val LUT_GRID_SIZE = 33
    const val FOL1_HEADER_BYTES = 8
    const val LUT_PAYLOAD_BYTES = LUT_GRID_SIZE * LUT_GRID_SIZE * LUT_GRID_SIZE * 3 // 107,811 bytes
    const val EXPECTED_LUT_FILE_BYTES = FOL1_HEADER_BYTES + LUT_PAYLOAD_BYTES      // 107,819 bytes

    fun parseCatalogJson(jsonText: String): List<FilmStock> {
        val root = JSONObject(jsonText)
        val arr = root.getJSONArray("stocks")
        val out = ArrayList<FilmStock>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val halTintArr = o.optJSONArray("halTint")
            val monoMixArr = o.optJSONArray("monoMix")
            val badgeObj = o.optJSONObject("badge")
            out += FilmStock(
                index = o.getInt("index"),
                key = o.getString("key"),
                brand = o.optString("brand", ""),
                name = o.optString("name", ""),
                fullName = o.optString("fullName", ""),
                process = o.optString("process", ""),
                kind = o.optString("kind", ""),
                group = o.optString("group", "COLOUR"),
                desc = o.optString("desc", ""),
                boxIso = o.optInt("boxIso", 400),
                balanceKelvin = o.optInt("balanceKelvin", 5500),
                slide = o.optBoolean("slide", false),
                ev = o.optDouble("ev", 0.0).toFloat(),
                halation = o.optDouble("halation", 0.0).toFloat(),
                halThr = o.optDouble("halThr", 0.97).toFloat(),
                halTintR = halTintArr?.optDouble(0, 1.0)?.toFloat() ?: 1.0f,
                halTintG = halTintArr?.optDouble(1, 0.28)?.toFloat() ?: 0.28f,
                halTintB = halTintArr?.optDouble(2, 0.06)?.toFloat() ?: 0.06f,
                grain = o.optDouble("grain", 0.0).toFloat(),
                grainSize = o.optDouble("grainSize", 0.95).toFloat(),
                mono = o.optBoolean("mono", false),
                monoMixR = monoMixArr?.optDouble(0, 0.0)?.toFloat() ?: 0f,
                monoMixG = monoMixArr?.optDouble(1, 0.0)?.toFloat() ?: 0f,
                monoMixB = monoMixArr?.optDouble(2, 0.0)?.toFloat() ?: 0f,
                source = o.optString("source", ""),
                state = o.optString("state", ""),
                lookHash = o.optLong("lookHash", 0L),
                lutFile = o.getString("lutFile"),
                badge = FilmBadge(
                    bgHex = badgeObj?.optString("bg", "#1C1B19") ?: "#1C1B19",
                    bandHex = badgeObj?.optString("band", "#ECA834") ?: "#ECA834",
                    accentHex = badgeObj?.optString("accent", "#E0442F") ?: "#E0442F",
                    textHex = badgeObj?.optString("text", "#ECE8E1") ?: "#ECE8E1",
                    numHex = badgeObj?.optString("num", "#ECE8E1") ?: "#ECE8E1",
                    numText = badgeObj?.optString("numText", "400") ?: "400",
                ),
            )
        }
        return out
    }

    /** Extract 33^3 RGB8 bytes after verifying the 8-byte 'FOL1' + uint32 look_hash header. */
    fun extractLutPayload(fileBytes: ByteArray, expectedHash: Long? = null): ByteArray? {
        if (fileBytes.size < EXPECTED_LUT_FILE_BYTES) return null
        if (fileBytes[0] != 'F'.code.toByte() ||
            fileBytes[1] != 'O'.code.toByte() ||
            fileBytes[2] != 'L'.code.toByte() ||
            fileBytes[3] != '1'.code.toByte()
        ) {
            return null
        }
        if (expectedHash != null && expectedHash != 0L) {
            val hash = (fileBytes[4].toLong() and 0xFFL) or
                ((fileBytes[5].toLong() and 0xFFL) shl 8) or
                ((fileBytes[6].toLong() and 0xFFL) shl 16) or
                ((fileBytes[7].toLong() and 0xFFL) shl 24)
            if (hash != (expectedHash and 0xFFFFFFFFL)) return null
        }
        return fileBytes.copyOfRange(FOL1_HEADER_BYTES, FOL1_HEADER_BYTES + LUT_PAYLOAD_BYTES)
    }
}

@Singleton
class FilmRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefsFile = File(context.filesDir, "film_prefs.json")
    private val lutCache = LruCache<String, ByteArray>(8)

    val stocks: List<FilmStock> by lazy { loadCatalog() }

    private val _favorites = MutableStateFlow(loadFavorites())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    private val _recentKeys = MutableStateFlow(loadRecentKeys())
    val recentKeys: StateFlow<List<String>> = _recentKeys.asStateFlow()

    private fun loadCatalog(): List<FilmStock> = runCatching {
        context.assets.open("films/catalog.json").bufferedReader().use {
            FilmCatalogParser.parseCatalogJson(it.readText())
        }
    }.getOrDefault(emptyList())

    fun findStock(key: String?): FilmStock? {
        if (stocks.isEmpty()) return null
        return stocks.firstOrNull { it.key == key } ?: stocks.firstOrNull()
    }

    fun filterStocks(category: FilmCategory, query: String): List<FilmStock> {
        val favs = _favorites.value
        val byCat = when (category) {
            FilmCategory.ALL -> stocks
            FilmCategory.FAVORITES -> stocks.filter { it.key in favs }
            FilmCategory.COLOUR, FilmCategory.CINE, FilmCategory.SLIDE, FilmCategory.BW, FilmCategory.SPEC ->
                stocks.filter { it.group.equals(category.id, ignoreCase = true) }
            FilmCategory.VIDEO_LUT -> emptyList()
        }
        val q = query.trim()
        if (q.isEmpty()) return byCat
        return byCat.filter {
            it.fullName.contains(q, ignoreCase = true) ||
                it.brand.contains(q, ignoreCase = true) ||
                it.name.contains(q, ignoreCase = true) ||
                it.desc.contains(q, ignoreCase = true) ||
                it.process.contains(q, ignoreCase = true)
        }
    }

    fun loadLutRgbBytes(stock: FilmStock): ByteArray? {
        lutCache.get(stock.key)?.let { return it }
        val payload = runCatching {
            context.assets.open("films/${stock.lutFile}").use { stream ->
                FilmCatalogParser.extractLutPayload(stream.readBytes(), stock.lookHash)
            }
        }.getOrNull() ?: return null
        lutCache.put(stock.key, payload)
        return payload
    }

    fun buildLookParams(
        stock: FilmStock,
        settings: CaptureSettings,
        dateStampText: String = "",
    ): FilmLookParams {
        val filmOn = settings.colorPipelineMode == ColorPipelineMode.FILM_STOCK
        return FilmLookParams(
            enabled = filmOn,
            isCineonFilmPipeline = true,
            stockIndex = stock.index,
            stockKey = stock.key,
            stockName = stock.fullName,
            lutAssetPath = stock.lutFile,
            expectedLookHash = stock.lookHash,
            evOffset = stock.ev + settings.filmPushEv,
            pushEv = settings.filmPushEv,
            autoKeyTarget = 0.11f,
            autoKeyEnabled = true,
            vignetteStrength = 0.06f,
            halationStrength = stock.halation * settings.halationLevel.scale,
            halationThreshold = stock.halThr,
            halationTintR = stock.halTintR,
            halationTintG = stock.halTintG,
            halationTintB = stock.halTintB,
            grainStrength = stock.grain * settings.grainLevel.scale,
            grainSize = stock.grainSize,
            monochrome = stock.mono,
            monoMixR = stock.monoMixR,
            monoMixG = stock.monoMixG,
            monoMixB = stock.monoMixB,
            lutStrength = 1.0f,
            cropAspect = settings.guideAspect,
            dateStampText = dateStampText,
            warmBias = settings.wbWarmthOffset,
        )
    }

    fun toggleFavorite(key: String) {
        val updated = _favorites.value.toMutableSet()
        if (!updated.add(key)) updated.remove(key)
        _favorites.value = updated
        persistPrefs()
    }

    fun recordRecent(key: String) {
        val updated = (listOf(key) + _recentKeys.value.filter { it != key }).take(8)
        _recentKeys.value = updated
        persistPrefs()
    }

    /** True when local film_prefs.json exists on disk (false on fresh install or after clearing app data). */
    fun hasSavedPrefs(): Boolean = prefsFile.exists()

    /** Restores favorite and recent film stock keys from an external preferences backup. */
    fun restoreFromBackup(favorites: Set<String>, recentKeys: List<String>) {
        val validKeys = stocks.mapTo(HashSet()) { it.key }
        val filteredFavs = if (validKeys.isEmpty()) favorites else favorites.filterTo(LinkedHashSet()) { it in validKeys }
        val filteredRecent = if (validKeys.isEmpty()) recentKeys else recentKeys.filter { it in validKeys }
        _favorites.value = filteredFavs
        if (filteredRecent.isNotEmpty()) {
            _recentKeys.value = filteredRecent.distinct().take(8)
        }
        persistPrefs()
    }

    fun loadThirdPartyNotices(): String = buildString {
        listOf(
            "THIRD_PARTY.md",
            "BARLOW_OFL.txt",
            "SPEKTRAFILM_CHANGELOG.txt",
            "SPEKTRAFILM_LICENSE.txt",
        ).forEach { name ->
            runCatching {
                context.assets.open("films/$name").bufferedReader().use { it.readText() }
            }.getOrNull()?.let { text ->
                if (isNotEmpty()) append("\n\n────────────────────────────────────────\n\n")
                append(text.trim())
            }
        }
    }

    private fun defaultFavorites(): Set<String> = setOf(
        "portra400",
        "cinestill800t",
        "kodakgold200",
        "ilfordhp5",
        "fujivelvia50",
        "kodak250d",
    )

    private fun loadFavorites(): Set<String> {
        if (!prefsFile.exists()) return defaultFavorites()
        return runCatching {
            val o = JSONObject(prefsFile.readText())
            val arr = o.optJSONArray("favorites") ?: return defaultFavorites()
            buildSet {
                for (i in 0 until arr.length()) add(arr.getString(i))
            }
        }.getOrDefault(defaultFavorites())
    }

    private fun loadRecentKeys(): List<String> {
        if (!prefsFile.exists()) return listOf("portra400", "cinestill800t", "kodakgold200")
        return runCatching {
            val o = JSONObject(prefsFile.readText())
            val arr = o.optJSONArray("recent") ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) add(arr.getString(i))
            }
        }.getOrDefault(emptyList())
    }

    private fun persistPrefs() {
        runCatching {
            val o = JSONObject().apply {
                put("favorites", JSONArray(_favorites.value.toList()))
                put("recent", JSONArray(_recentKeys.value))
            }
            prefsFile.writeText(o.toString(2))
        }
    }
}
