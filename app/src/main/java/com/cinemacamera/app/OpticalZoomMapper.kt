package com.cinemacamera.app

import com.cinemacamera.domain.SensorInfo
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Normalizes multi-sensor RAW characteristics into a continuous photographic
 * Ultrawide -> Main -> Telephoto zoom scale and resolves slider positions back
 * to `(sensorId, digitalZoom)` pairs.
 */
object OpticalZoomMapper {

    private const val FULL_FRAME_DIAGONAL_MM = 43.266615f // sqrt(36^2 + 24^2)
    private const val SAME_FOCAL_RATIO_TOLERANCE = 0.14f
    private const val SWITCH_EPSILON = 0.02f

    data class OpticalStop(
        val sensorId: String,
        val opticalZoom: Float,
        val equivFocalMm: Int,
        val roleTag: String,
        /** Native zoom ratio to send to [sensorId] at this stop (1.0f for physical sensors; <1.0f for logical-camera UW). */
        val baseSensorZoom: Float = 1f,
    ) {
        val zoomLabel: String get() = formatZoomShort(opticalZoom)
    }

    data class ZoomTopology(
        val stops: List<OpticalStop>,
        val minZoom: Float,
        val maxZoom: Float,
        val mainZoom: Float = 1.0f,
        val defaultEquivFocalMm: Int = 24,
        val quickMarks: List<Float>,
    )

    data class ResolvedZoom(
        val targetSensorId: String,
        val sensorDigitalZoom: Float,
        val displayZoom: Float,
        val equivFocalMm: Int,
    )

    fun equiv35mmFocalMm(sensor: SensorInfo): Float {
        if (sensor.focalLengthMm <= 0f) return 0f
        if (sensor.sensorWidthMm > 0f && sensor.sensorHeightMm > 0f) {
            val diag = hypot(sensor.sensorWidthMm.toDouble(), sensor.sensorHeightMm.toDouble()).toFloat()
            if (diag > 0.1f) return sensor.focalLengthMm * (FULL_FRAME_DIAGONAL_MM / diag)
        }
        return sensor.focalLengthMm * 4.0f // conservative compact-sensor fallback if size missing
    }

    fun buildTopology(
        sensors: List<SensorInfo>,
        activeSensorId: String? = null,
    ): ZoomTopology {
        val active = sensors.firstOrNull { it.id == activeSensorId } ?: sensors.firstOrNull()
        val activeFacing = active?.facing ?: "BACK"

        // If user explicitly chose a front sensor, keep controls scoped to that sensor.
        val scoped = if (activeFacing == "FRONT") {
            listOfNotNull(active)
        } else {
            sensors.filter { it.facing == "BACK" }.ifEmpty { listOfNotNull(active) }
        }

        if (scoped.isEmpty()) {
            return ZoomTopology(
                stops = emptyList(),
                minZoom = 1f,
                maxZoom = 4f,
                defaultEquivFocalMm = 24,
                quickMarks = listOf(1f, 2f),
            )
        }

        val withFocal = scoped.map { s ->
            val eq = equiv35mmFocalMm(s)
            s to if (eq > 0f) eq else 24f
        }

        // Identify the 1.0x Main reference focal length:
        // Pick the lens closest to 24..28mm equivalent (or active sensor if single).
        val mainEntry = withFocal.minByOrNull { (s, eq) ->
            val dist = abs(eq - 25f)
            val activeBias = if (s.id == activeSensorId) -0.5f else 0f
            dist + activeBias
        } ?: withFocal.first()
        val mainEq = mainEntry.second.coerceAtLeast(1f)

        // Group/deduplicate sensors sharing roughly the same optical focal length
        // (e.g. logical "0" vs physical main "2").
        val buckets = mutableListOf<Pair<SensorInfo, Float>>()
        for ((sensor, eq) in withFocal.sortedBy { it.second }) {
            val matchIdx = buckets.indexOfFirst { (_, bEq) ->
                abs(eq - bEq) / minOf(eq, bEq).coerceAtLeast(1f) < SAME_FOCAL_RATIO_TOLERANCE
            }
            if (matchIdx < 0) {
                buckets += sensor to eq
            } else {
                val (existing, _) = buckets[matchIdx]
                if (preferSensor(candidate = sensor, existing = existing, activeSensorId = activeSensorId)) {
                    buckets[matchIdx] = sensor to eq
                }
            }
        }

        val baseStops = buckets.map { (sensor, eq) ->
            val ratio = eq / mainEq
            val snappedZoom = snapOpticalZoom(ratio)
            val role = when {
                snappedZoom < 0.85f -> "UW"
                snappedZoom > 1.35f -> "TELE"
                else -> "MAIN"
            }
            OpticalStop(
                sensorId = sensor.id,
                opticalZoom = snappedZoom,
                equivFocalMm = eq.roundToInt().coerceIn(8, 600),
                roleTag = role,
                baseSensorZoom = 1f,
            )
        }.toMutableList()

        // If no separate physical UW lens was exposed, but a non-RAW logical main camera
        // natively advertises optical ultrawide via CONTROL_ZOOM_RATIO_RANGE (< 0.85x),
        // expose that hardware optical ultrawide stop directly.
        if (baseStops.none { it.opticalZoom < 0.85f }) {
            val logicalUwHost = scoped.firstOrNull { !it.supportsRaw && it.minZoomRatio in 0.45f..0.84f }
            if (logicalUwHost != null) {
                val uwZoom = snapOpticalZoom(logicalUwHost.minZoomRatio)
                baseStops += OpticalStop(
                    sensorId = logicalUwHost.id,
                    opticalZoom = uwZoom,
                    equivFocalMm = (mainEq * logicalUwHost.minZoomRatio).roundToInt().coerceIn(8, 22),
                    roleTag = "UW",
                    baseSensorZoom = logicalUwHost.minZoomRatio,
                )
            }
        }

        val rawStops = baseStops.sortedBy { it.opticalZoom }

        val minZoom = rawStops.minOfOrNull { it.opticalZoom } ?: 1f
        val maxOptical = rawStops.maxOfOrNull { it.opticalZoom } ?: 1f
        val topSensorMaxDigital = rawStops.lastOrNull()?.sensorId?.let { id ->
            scoped.firstOrNull { it.id == id }?.maxDigitalZoom ?: 4f
        } ?: 4f
        val computedMax = maxOf(
            maxOptical * minOf(topSensorMaxDigital.coerceAtLeast(2f), 4f),
            if (maxOptical > 1.5f) maxOptical * 2.5f else 4f,
        ).coerceIn(2f, 12f)

        // Build clean, honest quick-lens presets:
        // - Every real optical lens (e.g. 15mm UW, 23mm Main, 100mm Tele)
        // - One crisp 2x (46mm) mid-stop when not already an optical lens
        // - Never synthesize a heavy 5x (115mm) digital crop pill when no optical telephoto exists.
        val quickMarks = buildList {
            rawStops.forEach { add(it.opticalZoom) }
            if (none { abs(it - 1f) < 0.08f }) add(1f)
            if (none { abs(it - 2f) < 0.15f } && computedMax >= 2f) add(2f)
            if (maxOptical in 2.5f..3.9f && computedMax >= 5f && none { abs(it - 5f) < 0.4f }) {
                add(5f)
            }
        }.distinct().sorted()

        return ZoomTopology(
            stops = rawStops,
            minZoom = minZoom,
            maxZoom = computedMax,
            mainZoom = 1f,
            defaultEquivFocalMm = mainEq.roundToInt(),
            quickMarks = quickMarks,
        )
    }

    fun resolveZoom(
        topology: ZoomTopology,
        targetUiZoom: Float,
        lockedSensorId: String? = null,
    ): ResolvedZoom {
        val stops = topology.stops
        if (stops.isEmpty()) {
            val z = targetUiZoom.coerceIn(1f, 4f)
            return ResolvedZoom(
                targetSensorId = lockedSensorId ?: "0",
                sensorDigitalZoom = z,
                displayZoom = z,
                equivFocalMm = (24f * z).roundToInt(),
            )
        }

        if (lockedSensorId != null) {
            val lockedStop = stops.firstOrNull { it.sensorId == lockedSensorId && abs(it.baseSensorZoom - 1f) < 0.05f }
                ?: stops.firstOrNull { it.sensorId == lockedSensorId }
                ?: stops.minByOrNull { abs(it.opticalZoom - 1f) }
                ?: stops.first()
            val minLockedUi = stops.filter { it.sensorId == lockedStop.sensorId }.minOfOrNull { it.opticalZoom }
                ?: lockedStop.opticalZoom
            val maxLockedUi = (lockedStop.opticalZoom * 6f).coerceAtMost(topology.maxZoom * 1.5f)
            val clampedUi = targetUiZoom.coerceIn(minLockedUi, maxOf(minLockedUi, maxLockedUi))
            val digital = ((clampedUi / lockedStop.opticalZoom) * lockedStop.baseSensorZoom)
                .coerceAtLeast(minOf(1f, lockedStop.baseSensorZoom))
            return ResolvedZoom(
                targetSensorId = lockedStop.sensorId,
                sensorDigitalZoom = digital,
                displayZoom = clampedUi,
                equivFocalMm = (topology.defaultEquivFocalMm * clampedUi).roundToInt(),
            )
        }

        val clampedUi = targetUiZoom.coerceIn(topology.minZoom, topology.maxZoom)
        val chosen = stops.lastOrNull { it.opticalZoom <= clampedUi + SWITCH_EPSILON } ?: stops.first()
        val digital = ((clampedUi / chosen.opticalZoom) * chosen.baseSensorZoom)
            .coerceAtLeast(minOf(1f, chosen.baseSensorZoom))
        return ResolvedZoom(
            targetSensorId = chosen.sensorId,
            sensorDigitalZoom = digital,
            displayZoom = clampedUi,
            equivFocalMm = (topology.defaultEquivFocalMm * clampedUi).roundToInt(),
        )
    }

    fun zoomToFraction(zoom: Float, minZoom: Float, maxZoom: Float): Float {
        if (maxZoom <= minZoom + 1e-4f) return 0f
        val z = zoom.coerceIn(minZoom, maxZoom)
        return (ln(z / minZoom) / ln(maxZoom / minZoom)).coerceIn(0f, 1f)
    }

    fun fractionToZoom(fraction: Float, minZoom: Float, maxZoom: Float): Float {
        if (maxZoom <= minZoom + 1e-4f) return minZoom
        val f = fraction.coerceIn(0f, 1f)
        return minZoom * (maxZoom / minZoom).pow(f)
    }

    fun formatZoomShort(zoom: Float): String {
        return when {
            zoom < 0.99f -> String.format(Locale.US, "%.1fx", zoom)
            abs(zoom - zoom.roundToInt()) < 0.08f -> "${zoom.roundToInt()}x"
            else -> String.format(Locale.US, "%.1fx", zoom)
        }
    }

    private fun snapOpticalZoom(ratio: Float): Float = when {
        abs(ratio - 1f) < 0.10f -> 1f
        ratio in 0.45f..0.68f -> ((ratio * 10f).roundToInt() / 10f).coerceIn(0.5f, 0.7f)
        ratio >= 1.85f && abs(ratio - ratio.roundToInt()) < 0.14f -> ratio.roundToInt().toFloat()
        else -> (ratio * 10f).roundToInt() / 10f
    }

    private fun preferSensor(
        candidate: SensorInfo,
        existing: SensorInfo,
        activeSensorId: String?,
    ): Boolean {
        if (candidate.id == activeSensorId) return true
        if (existing.id == activeSensorId) return false
        if (candidate.supportsRaw != existing.supportsRaw) return candidate.supportsRaw
        val candMaxPx = candidate.rawSizes.maxOfOrNull { it.width.toLong() * it.height } ?: 0L
        val existMaxPx = existing.rawSizes.maxOfOrNull { it.width.toLong() * it.height } ?: 0L
        if (candMaxPx != existMaxPx) return candMaxPx > existMaxPx
        return !candidate.hidden && existing.hidden
    }
}
