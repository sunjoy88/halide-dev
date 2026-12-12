package com.cinemacamera.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.cinemacamera.domain.FilmStock
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.log10
import kotlin.math.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Pure JVM Cineon + 33^3 RGB8 3D LUT pixel grader matching `kCompositeFs` in
 * `film_renderer.cpp` so both cached UI thumbnails and JVM unit tests share
 * identical color rendition logic.
 */
object FilmLutCpuProcessor {

    private const val LUT_SIZE = FilmCatalogParser.LUT_GRID_SIZE
    private const val INV_255 = 1f / 255f

    /**
     * Render [srcArgb] pixels through [lutRgb8] and [stock] parameters into a new
     * packed ARGB8888 [IntArray].
     */
    fun applyFilmLook(
        srcArgb: IntArray,
        lutRgb8: ByteArray?,
        stock: FilmStock,
    ): IntArray {
        val out = IntArray(srcArgb.size)
        val monoMixSum = stock.monoMixR + stock.monoMixG + stock.monoMixB
        val evScale = 2.0f.pow(stock.ev)
        // Neutral daylight sRGB sample mean linear reflectance (~0.18) scaled toward C++ 0.11 auto-key.
        val keyScale = 0.62f * evScale

        val useLut = lutRgb8 != null && lutRgb8.size >= LUT_SIZE * LUT_SIZE * LUT_SIZE * 3
        val gridMax = (LUT_SIZE - 1).toFloat()

        for (i in srcArgb.indices) {
            val px = srcArgb[i]
            val sr = ((px ushr 16) and 0xFF) * INV_255
            val sg = ((px ushr 8) and 0xFF) * INV_255
            val sb = (px and 0xFF) * INV_255

            var lr = sr.pow(2.2f)
            var lg = sg.pow(2.2f)
            var lb = sb.pow(2.2f)

            if (stock.mono && monoMixSum > 0.001f) {
                val m = lr * stock.monoMixR + lg * stock.monoMixG + lb * stock.monoMixB
                lr = m
                lg = m
                lb = m
            }

            lr = (lr * keyScale).coerceAtLeast(0f)
            lg = (lg * keyScale).coerceAtLeast(0f)
            lb = (lb * keyScale).coerceAtLeast(0f)

            if (stock.halation > 0.02f) {
                val luma = 0.2126f * lr + 0.7152f * lg + 0.0722f * lb
                if (luma > stock.halThr * 0.72f) {
                    val halo = (luma - stock.halThr * 0.72f) * stock.halation * 0.42f
                    lr += stock.halTintR * halo
                    lg += stock.halTintG * halo
                    lb += stock.halTintB * halo
                }
            }

            if (useLut) {
                val cr = ((685f + 300f * log10((0.9892f * lr + 0.0108f).coerceAtLeast(1e-6f))) / 1023f).coerceIn(0f, 1f)
                val cg = ((685f + 300f * log10((0.9892f * lg + 0.0108f).coerceAtLeast(1e-6f))) / 1023f).coerceIn(0f, 1f)
                val cb = ((685f + 300f * log10((0.9892f * lb + 0.0108f).coerceAtLeast(1e-6f))) / 1023f).coerceIn(0f, 1f)

                val outRgb = sampleTrilinearLutRgb8(lutRgb8!!, cr * gridMax, cg * gridMax, cb * gridMax)
                val rByte = (outRgb[0].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                val gByte = (outRgb[1].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                val bByte = (outRgb[2].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                out[i] = (0xFF shl 24) or (rByte shl 16) or (gByte shl 8) or bByte
            } else {
                val dr = (lr / (lr + 0.35f)).coerceIn(0f, 1f).pow(1f / 2.2f)
                val dg = (lg / (lg + 0.35f)).coerceIn(0f, 1f).pow(1f / 2.2f)
                val db = (lb / (lb + 0.35f)).coerceIn(0f, 1f).pow(1f / 2.2f)
                val rByte = (dr * 255f + 0.5f).toInt()
                val gByte = (dg * 255f + 0.5f).toInt()
                val bByte = (db * 255f + 0.5f).toInt()
                out[i] = (0xFF shl 24) or (rByte shl 16) or (gByte shl 8) or bByte
            }
        }
        return out
    }

    private fun sampleTrilinearLutRgb8(lut: ByteArray, rf: Float, gf: Float, bf: Float): FloatArray {
        val r0 = rf.toInt().coerceIn(0, LUT_SIZE - 2)
        val g0 = gf.toInt().coerceIn(0, LUT_SIZE - 2)
        val b0 = bf.toInt().coerceIn(0, LUT_SIZE - 2)
        val r1 = r0 + 1
        val g1 = g0 + 1
        val b1 = b0 + 1
        val fr = (rf - r0).coerceIn(0f, 1f)
        val fg = (gf - g0).coerceIn(0f, 1f)
        val fb = (bf - b0).coerceIn(0f, 1f)

        fun lutIdx(r: Int, g: Int, b: Int) = ((b * LUT_SIZE + g) * LUT_SIZE + r) * 3
        fun lutVal(idx: Int) = (lut[idx].toInt() and 0xFF) * INV_255

        val i000 = lutIdx(r0, g0, b0); val i100 = lutIdx(r1, g0, b0)
        val i010 = lutIdx(r0, g1, b0); val i110 = lutIdx(r1, g1, b0)
        val i001 = lutIdx(r0, g0, b1); val i101 = lutIdx(r1, g0, b1)
        val i011 = lutIdx(r0, g1, b1); val i111 = lutIdx(r1, g1, b1)

        val out = FloatArray(3)
        for (c in 0..2) {
            val c00 = lutVal(i000 + c) * (1f - fr) + lutVal(i100 + c) * fr
            val c10 = lutVal(i010 + c) * (1f - fr) + lutVal(i110 + c) * fr
            val c01 = lutVal(i001 + c) * (1f - fr) + lutVal(i101 + c) * fr
            val c11 = lutVal(i011 + c) * (1f - fr) + lutVal(i111 + c) * fr
            val c0 = c00 * (1f - fg) + c10 * fg
            val c1 = c01 * (1f - fg) + c11 * fg
            out[c] = c0 * (1f - fb) + c1 * fb
        }
        return out
    }
}

/**
 * Generates and caches miniature 128x72 film stock preview Bitmaps in memory
 * by applying each stock's bundled `LOOKxx.LUT` to a shared neutral daylight
 * photographic reference plate (`assets/films/preview_sample.jpg`).
 */
@Singleton
class FilmPreviewRenderer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val filmRepo: FilmRepository,
) {
    private val cache = LruCache<String, Bitmap>(72)
    private val lock = Mutex()

    private var samplePixels: IntArray? = null
    private var sampleW: Int = 128
    private var sampleH: Int = 72

    private fun ensureSampleLoaded() {
        if (samplePixels != null) return
        val rawBmp = runCatching {
            context.assets.open("films/preview_sample.jpg").use { BitmapFactory.decodeStream(it) }
        }.getOrNull() ?: return
        val scaled = if (rawBmp.width != sampleW || rawBmp.height != sampleH) {
            Bitmap.createScaledBitmap(rawBmp, sampleW, sampleH, true).also {
                if (it !== rawBmp) rawBmp.recycle()
            }
        } else {
            rawBmp
        }
        val pixels = IntArray(sampleW * sampleH)
        scaled.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
        scaled.recycle()
        samplePixels = pixels
    }

    suspend fun getPreviewBitmap(stock: FilmStock): Bitmap? {
        cache.get(stock.key)?.let { return it }
        return withContext(Dispatchers.Default) {
            cache.get(stock.key)?.let { return@withContext it }
            lock.withLock {
                ensureSampleLoaded()
            }
            val src = samplePixels ?: return@withContext null
            val lutBytes = filmRepo.loadLutRgbBytes(stock)
            val graded = FilmLutCpuProcessor.applyFilmLook(src, lutBytes, stock)
            val bmp = Bitmap.createBitmap(sampleW, sampleH, Bitmap.Config.ARGB_8888)
            bmp.setPixels(graded, 0, sampleW, 0, 0, sampleW, sampleH)
            cache.put(stock.key, bmp)
            bmp
        }
    }
}
