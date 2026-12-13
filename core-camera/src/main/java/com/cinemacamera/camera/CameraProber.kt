package com.cinemacamera.camera

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.util.Log
import com.cinemacamera.domain.ProbeReport

/**
 * Interrogates the camera HAL dynamically from [CameraManager.getCameraIdList]
 * (never hardcoding camera ID "0" and never brute-forcing unreachable numeric IDs
 * `0..63`, which can stall or poison `cameraserver` on Android 17 / vivo HALs).
 *
 * Ranks public RAW-capable sensors first, followed by public Standard YUV
 * (`YUV_420_888`) sensors so non-RAW devices and non-RAW auxiliary lenses
 * (ultrawide, telephoto, front) work seamlessly in STD mode.
 */
class CameraProber(private val manager: CameraManager) {

    data class Selection(
        val report: ProbeReport,
        val characteristics: CameraCharacteristics?,
        /** Every usable camera id in ranked order (public RAW first, then physical RAW and YUV lenses). */
        val rawCandidates: Map<String, CameraCharacteristics> = emptyMap(),
        val hidden: Set<String> = emptySet(),
        /** Subset of [rawCandidates] keys that genuinely support Camera2 RAW_SENSOR. */
        val rawIds: Set<String> = emptySet(),
        /** Maps advertised physical sub-camera IDs to their public logical parent camera ID. */
        val physicalParentById: Map<String, String> = emptyMap(),
    )

    fun probe(includeAdvertisedPhysical: Boolean = true): Selection {
        val notes = mutableListOf<String>()
        val logicalIds = try {
            manager.cameraIdList.toList()
        } catch (e: Exception) {
            notes += "getCameraIdList failed: $e"
            emptyList()
        }

        val physicalIds = mutableMapOf<String, List<String>>()
        val physicalParentById = mutableMapOf<String, String>()
        val allChars = mutableMapOf<String, CameraCharacteristics>()
        for (id in logicalIds) {
            runCatching {
                val ch = manager.getCameraCharacteristics(id)
                allChars[id] = ch
                val phys = ch.physicalCameraIds.toList()
                if (phys.isNotEmpty()) {
                    physicalIds[id] = phys
                    phys.forEach { pId ->
                        if (pId !in logicalIds && pId !in physicalParentById) {
                            physicalParentById[pId] = id
                        }
                    }
                }
            }.onFailure { notes += "characteristics($id) failed: $it" }
        }

        // Inspect ONLY explicitly advertised physical sub-cameras (ch.physicalCameraIds);
        // never blindly probe arbitrary numeric IDs 0..63 on startup because Android 17 / vivo
        // CameraService rejects unknown IDs and can transiently drop logical IDs.
        val hiddenIds = mutableListOf<String>()
        if (includeAdvertisedPhysical) {
            val advertised = physicalIds.values.flatten().distinct().filter { it !in logicalIds }
            for (id in advertised) {
                runCatching {
                    val ch = manager.getCameraCharacteristics(id)
                    hiddenIds += id
                    allChars[id] = ch
                }.onFailure { notes += "physical characteristics($id) unavailable: $it" }
            }
            if (hiddenIds.isNotEmpty()) notes += "Advertised physical ids reachable: $hiddenIds"
        }

        fun caps(ch: CameraCharacteristics): IntArray =
            ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)

        fun hasRaw(ch: CameraCharacteristics): Boolean =
            caps(ch).contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW) &&
                rawSizes(ch).isNotEmpty()

        fun hasYuv(ch: CameraCharacteristics): Boolean =
            yuvSizes(ch).isNotEmpty()

        // Rank public logical RAW-capable sensors strictly ahead of advertised physical RAW IDs:
        // public logical first, back-facing first, then largest RAW sensor area.
        val rawRanked = allChars.entries
            .filter { hasRaw(it.value) }
            .sortedWith(
                compareByDescending<Map.Entry<String, CameraCharacteristics>> { it.key in logicalIds }
                    .thenByDescending {
                        it.value.get(CameraCharacteristics.LENS_FACING) == CameraMetadata.LENS_FACING_BACK
                    }.thenByDescending {
                        rawSizes(it.value).maxOfOrNull { s -> s.width.toLong() * s.height } ?: 0L
                    },
            )

        val rawIdSet = rawRanked.mapTo(LinkedHashSet()) { it.key }

        // Include BOTH public logical YUV cameras AND advertised physical YUV sub-cameras
        // (covers non-RAW phones as well as non-RAW physical ultrawide/telephoto lenses like 15mm / 100mm).
        val yuvOnlyRanked = allChars.entries
            .filter { it.key !in rawIdSet && hasYuv(it.value) }
            .sortedWith(
                compareByDescending<Map.Entry<String, CameraCharacteristics>> { it.key in logicalIds }
                    .thenByDescending {
                        it.value.get(CameraCharacteristics.LENS_FACING) == CameraMetadata.LENS_FACING_BACK
                    }.thenByDescending {
                        yuvSizes(it.value).maxOfOrNull { s -> s.width.toLong() * s.height } ?: 0L
                    },
            )

        val ranked = rawRanked + yuvOnlyRanked

        if (rawRanked.isEmpty()) {
            if (yuvOnlyRanked.isNotEmpty()) {
                notes += "No RAW_SENSOR camera available — using Standard YUV fallback (${yuvOnlyRanked.map { it.key }})"
            } else {
                notes += "NO usable RAW or YUV camera visible to this app (cameraIdList=$logicalIds). Capabilities per id: " +
                    allChars.entries.joinToString { "${it.key}=${caps(it.value).joinToString("/")}" }
            }
        } else if (yuvOnlyRanked.isNotEmpty()) {
            notes += "Additional non-RAW (STD YUV) lenses available: ${yuvOnlyRanked.map { it.key }}"
        }

        val selectedId = ranked.firstOrNull()?.key ?: logicalIds.firstOrNull().orEmpty()
        val selected = allChars[selectedId]
        val selectedSupportsRaw = selectedId in rawIdSet

        val vendorTags = selected?.let { ch ->
            (ch.keys.map { it.name } +
                (runCatching { ch.availableCaptureRequestKeys.map { it.name } }.getOrNull() ?: emptyList()) +
                (runCatching { ch.availableCaptureResultKeys.map { it.name } }.getOrNull() ?: emptyList()))
                .filter { !it.startsWith("android.") }
                .distinct()
                .sorted()
        } ?: emptyList()
        if (vendorTags.isNotEmpty()) notes += "Vendor tags on $selectedId: ${vendorTags.size}"

        val level = selected?.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)?.let {
            when (it) {
                CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
                else -> it.toString()
            }
        } ?: "?"

        val tsSource = selected?.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE)?.let {
            if (it == CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME) "REALTIME" else "UNKNOWN_CLOCK"
        } ?: "?"
        if (tsSource != "REALTIME") {
            notes += "Timestamp source is not REALTIME — gcsv/IMU sync will need an offset calibration."
        }

        val selectedSizes = selected?.let { ch ->
            val list = if (selectedSupportsRaw) rawSizes(ch) else yuvSizes(ch)
            list.map { s -> "${s.width}x${s.height}" }
        } ?: emptyList()

        val report = ProbeReport(
            logicalIds = logicalIds,
            physicalIds = physicalIds,
            hiddenIds = hiddenIds,
            selectedCameraId = selectedId,
            selectedIsPhysical = selectedId !in logicalIds,
            selectedSupportsRaw = selectedSupportsRaw,
            hardwareLevel = level,
            capabilities = selected?.let { caps(it).map(::capName) } ?: emptyList(),
            rawSizes = selectedSizes,
            fpsRanges = selected?.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                ?.map { it.toString() } ?: emptyList(),
            timestampSource = tsSource,
            vendorTags = vendorTags,
            notes = notes,
        )
        Log.i(TAG, "Probe: $report")
        val allCandidates = LinkedHashMap<String, CameraCharacteristics>()
        ranked.forEach { allCandidates[it.key] = it.value }
        return Selection(report, selected, allCandidates, hiddenIds.toSet(), rawIdSet, physicalParentById)
    }

    fun rawSizes(ch: CameraCharacteristics) =
        ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputSizes(ImageFormat.RAW_SENSOR)?.toList() ?: emptyList()

    fun yuvSizes(ch: CameraCharacteristics) =
        ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputSizes(ImageFormat.YUV_420_888)?.toList() ?: emptyList()

    private fun capName(c: Int): String = when (c) {
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW -> "RAW"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR -> "MANUAL_SENSOR"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING -> "MANUAL_POST"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE -> "BACKWARD_COMPAT"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA -> "LOGICAL_MULTI"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR -> "ULTRA_HIGH_RES"
        else -> c.toString()
    }

    private companion object { const val TAG = "CameraProber" }
}
