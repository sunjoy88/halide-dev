package com.cinemacamera.domain

/** Top-level camera capture mode. */
enum class CaptureMode(val label: String) {
    PHOTO("PHOTO"),
    VIDEO("VIDEO"),
}

/**
 * Color processing pipeline selector.
 * - [FILM_STOCK]: M-Film authentic 33^3 Cineon film LUT + auto-key scanner exposure +
 *   non-self-blooming highlight halation + correlated film grain on linear D65 sRGB.
 * - [PRO_LOG]: OpenCamera native log curves (CineFlat / ACEScct) + optional AP1 IDT
 *   and CinemaDNG raw sequence capture.
 */
enum class ColorPipelineMode(val label: String) {
    FILM_STOCK("FILM"),
    PRO_LOG("LOG"),
}

/** Camera flash / continuous torch mode exposed in the K1000 top bezel strip. */
enum class FlashMode(val label: String) {
    AUTO("AUTO"),
    ON("ON"),
    ALWAYS_ON("ALWAYS ON"),
    OFF("OFF"),
}

/** Viewfinder / crop aspect ratio presets. */
enum class AspectGuide(val ratio: Float, val label: String) {
    FULL(0f, "FULL"),
    RATIO_4_3(4f / 3f, "4:3"),
    RATIO_3_2(1.5f, "3:2"),
    RATIO_16_9(16f / 9f, "16:9"),
    RATIO_1_1(1f, "1:1"),
    XPAN_65_24(65f / 24f, "65:24"),
    CINEMA_239(2.39f, "2.39:1");

    companion object {
        fun fromRatio(ratio: Float): AspectGuide =
            entries.minByOrNull { kotlin.math.abs(it.ratio - ratio) }
                ?.takeIf { kotlin.math.abs(it.ratio - ratio) < 0.03f }
                ?: FULL
    }
}

/** Film catalog filter groups matching catalog.json + Favorites/All tabs. */
enum class FilmCategory(val id: String, val label: String) {
    ALL("ALL", "All"),
    FAVORITES("FAV", "Saved"),
    COLOUR("COLOUR", "Color"),
    CINE("CINE", "Cine"),
    SLIDE("SLIDE", "Slide"),
    BW("B&W", "B&W"),
    SPEC("SPEC", "Special"),
}

/** Aesthetic canister color palette derived from M-Film fos_gfx / catalog.json. */
data class FilmBadge(
    val bgHex: String,
    val bandHex: String,
    val accentHex: String,
    val textHex: String,
    val numHex: String,
    val numText: String,
)

/** Metadata and optical look parameters for one of the 69 film stocks. */
data class FilmStock(
    val index: Int,
    val key: String,
    val brand: String,
    val name: String,
    val fullName: String,
    val process: String,
    val kind: String,
    val group: String,
    val desc: String,
    val boxIso: Int,
    val balanceKelvin: Int,
    val slide: Boolean,
    val ev: Float,
    val halation: Float,
    val halThr: Float,
    val halTintR: Float,
    val halTintG: Float,
    val halTintB: Float,
    val grain: Float,
    val grainSize: Float,
    val mono: Boolean,
    val monoMixR: Float,
    val monoMixG: Float,
    val monoMixB: Float,
    val source: String,
    val state: String,
    val lookHash: Long,
    val lutFile: String,
    val badge: FilmBadge,
)

/** Subtle user scaling over the stock's calibrated grain strength. */
enum class GrainLevel(val scale: Float, val label: String) {
    OFF(0f, "Off"),
    FINE(0.6f, "Fine"),
    STOCK(1.0f, "Stock"),
    STRONG(1.45f, "Heavy"),
}

/** Subtle user scaling over the stock's calibrated halation strength. */
enum class HalationLevel(val scale: Float, val label: String) {
    OFF(0f, "Off"),
    SUBTLE(0.55f, "Subtle"),
    STOCK(1.0f, "Stock"),
    STRONG(1.5f, "Strong"),
}

/** Multi-level edge-preserving noise reduction strength for RAW preview, stills, and video. */
enum class NoiseReductionLevel(val strength: Float, val label: String) {
    OFF(0f, "OFF"),
    LOW(0.35f, "LOW"),
    MEDIUM(0.68f, "MED"),
    HIGH(1.0f, "HIGH"),
}

/**
 * Runtime optical parameters pushed to the native GPU shader pipeline.
 */
data class FilmLookParams(
    val enabled: Boolean = false,
    val isCineonFilmPipeline: Boolean = true,
    val stockIndex: Int = 0,
    val stockKey: String = "portra400",
    val stockName: String = "Portra 400",
    val lutAssetPath: String = "luts/LOOK00.LUT",
    val expectedLookHash: Long = 0L,
    val evOffset: Float = 0.3f,
    /** Portion of [evOffset] contributed by user exposure compensation (`filmPushEv`). */
    val pushEv: Float = 0f,
    val autoKeyTarget: Float = 0.11f,
    val autoKeyEnabled: Boolean = true,
    val vignetteStrength: Float = 0.06f,
    val halationStrength: Float = 0.4f,
    val halationThreshold: Float = 0.97f,
    val halationTintR: Float = 1.0f,
    val halationTintG: Float = 0.28f,
    val halationTintB: Float = 0.06f,
    val grainStrength: Float = 0.014f,
    val grainSize: Float = 0.95f,
    val monochrome: Boolean = false,
    val monoMixR: Float = 0f,
    val monoMixG: Float = 0f,
    val monoMixB: Float = 0f,
    val lutStrength: Float = 1.0f,
    val cropAspect: Float = 0f,
    val dateStampText: String = "",
    val warmBias: Float = 0f,
)

/** Optional M-Film Roll Mode state (off = instant camera preview & immediate gallery). */
data class RollState(
    val enabled: Boolean = false,
    val rollNumber: Int = 1,
    val capacity: Int = 36,
    val frameCount: Int = 0,
    val blindDevelopMode: Boolean = false,
    val developedRollsCount: Int = 0,
) {
    val isFull: Boolean get() = enabled && frameCount >= capacity
    val remaining: Int get() = (capacity - frameCount).coerceAtLeast(0)
}

/** Film recipe & exposure data recorded into photo EXIF / gallery metadata. */
data class ShotMetadata(
    val stockKey: String,
    val stockName: String,
    val brand: String,
    val process: String,
    val boxIso: Int,
    val actualIso: Int,
    val shutterNs: Long,
    val focalLengthMm: Float,
    val apertureF: Float,
    val evOffset: Float,
    val grainLabel: String,
    val halationLabel: String,
    val rollNumber: Int? = null,
    val frameNumber: Int? = null,
    val blindPendingDevelop: Boolean = false,
)

/** Output from a single still capture. */
data class PhotoResult(
    val jpegPath: String,
    val mediaUri: String? = null,
    val dngPath: String? = null,
    val width: Int,
    val height: Int,
    val stockKey: String,
    val stockName: String,
    val timestampMs: Long,
    val blindPendingDevelop: Boolean = false,
)

/** Developed or pending-development frame shown in the darkroom gallery. */
data class GalleryItem(
    val id: String,
    val uri: String,
    val filePath: String? = null,
    val dngPath: String? = null,
    val displayName: String,
    val stockKey: String,
    val stockName: String,
    val width: Int,
    val height: Int,
    val timestampMs: Long,
    val rollNumber: Int? = null,
    val frameNumber: Int? = null,
    val isVideo: Boolean = false,
    val isDeveloped: Boolean = true,
)
