package com.cinemacamera.camera

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure geometry and orientation math shared across the live GL viewfinder,
 * tap-to-focus coordinate mapper, JPEG still capture, MP4 video encoder, and
 * DNG TIFF orientation headers.
 */
object CaptureGeometry {

    data class CropRect(
        val xMin: Float,
        val xMax: Float,
        val yMin: Float,
        val yMax: Float,
    ) {
        val widthFraction: Float get() = (xMax - xMin).coerceIn(0f, 1f)
        val heightFraction: Float get() = (yMax - yMin).coerceIn(0f, 1f)
    }

    data class Dimensions(val width: Int, val height: Int)

    /** Normalizes any angle in degrees to the nearest clockwise quarter-turn: 0, 90, 180, or 270. */
    fun normalizeQuarterTurn(degrees: Int): Int {
        val norm = ((degrees % 360) + 360) % 360
        return (((norm + 45) / 90) % 4) * 90
    }

    /**
     * Converts Android Display rotation (`Surface.ROTATION_*` in degrees CCW from natural
     * orientation: 0, 90, 180, 270) into the equivalent `OrientationEventListener` physical
     * clockwise rotation angle (`0, 270, 180, 90`).
     */
    fun displayRotationToDeviceOrientation(displayRotationDeg: Int): Int {
        val d = normalizeQuarterTurn(displayRotationDeg)
        return (360 - d) % 360
    }

    /**
     * Computes clockwise rotation (0, 90, 180, 270) to display raw sensor frames upright on a
     * SurfaceView whose current display rotation is [displayRotationDeg] (0, 90, 180, 270).
     */
    fun computePreviewRotationDegrees(
        sensorOrientation: Int,
        isFrontFacing: Boolean,
        displayRotationDeg: Int,
    ): Int {
        val sensor = normalizeQuarterTurn(sensorOrientation)
        val display = normalizeQuarterTurn(displayRotationDeg)
        return if (isFrontFacing) {
            (sensor + display) % 360
        } else {
            (sensor - display + 360) % 360
        }
    }

    /**
     * Computes clockwise rotation (0, 90, 180, 270) required to orient a raw sensor buffer
     * upright for saved outputs (JPEG Bitmap rotation, MP4 MediaMuxer orientation hint, and
     * DNG TIFF Orientation tag).
     *
     * Prefers the hardware accelerometer angle [deviceOrientationDeg] (0/90/180/270 CW from
     * natural portrait, matching `OrientationEventListener`) so outputs still respect physical
     * device orientation even when Android Auto-Rotate is disabled. Falls back to
     * [displayRotationDeg] when no accelerometer orientation has been observed yet (e.g. phone
     * resting flat on a surface at launch).
     */
    fun computeOutputRotationDegrees(
        sensorOrientation: Int,
        isFrontFacing: Boolean,
        deviceOrientationDeg: Int?,
        displayRotationDeg: Int,
    ): Int {
        val sensor = normalizeQuarterTurn(sensorOrientation)
        val dev = if (deviceOrientationDeg != null) {
            normalizeQuarterTurn(deviceOrientationDeg)
        } else {
            displayRotationToDeviceOrientation(displayRotationDeg)
        }
        return if (isFrontFacing) {
            (sensor - dev + 360) % 360
        } else {
            (sensor + dev) % 360
        }
    }

    /**
     * Maps a clockwise upright rotation angle (0, 90, 180, 270) to the matching
     * TIFF/EXIF Orientation tag (tag 274) value.
     */
    fun rotationDegreesToTiffOrientation(rotDeg: Int): Int = when (normalizeQuarterTurn(rotDeg)) {
        90 -> 6   // Rotate 90 CW
        180 -> 3  // Rotate 180
        270 -> 8  // Rotate 270 CW (90 CCW)
        else -> 1 // Normal (0)
    }

    /**
     * Computes the normalized center-crop rectangle in raw sensor UV coordinates `[0..1]x[0..1]`
     * matching [cropAspect] (`<= 0.05f` = full open-gate sensor, no crop).
     *
     * Aspect ratios like `16:9` or `4:3` are expressed along the sensor's long edge so that
     * rotating 90/270 degrees into portrait naturally yields `9:16` or `3:4`, and landscape
     * yields `16:9` or `4:3`.
     */
    fun computeSensorCropRect(rawW: Int, rawH: Int, cropAspect: Float): CropRect {
        if (cropAspect <= 0.05f || rawW <= 0 || rawH <= 0) {
            return CropRect(0f, 1f, 0f, 1f)
        }
        val sensorAspect = rawW.toFloat() / rawH.toFloat()
        val target = if (rawW >= rawH) {
            if (cropAspect >= 1f) cropAspect else 1f / cropAspect
        } else {
            if (cropAspect <= 1f) cropAspect else 1f / cropAspect
        }
        if (abs(target - sensorAspect) <= 0.005f) {
            return CropRect(0f, 1f, 0f, 1f)
        }
        return if (target > sensorAspect) {
            val hFrac = (sensorAspect / target).coerceIn(0.05f, 1f)
            val yMin = 0.5f * (1f - hFrac)
            CropRect(0f, 1f, yMin, 1f - yMin)
        } else {
            val wFrac = (target / sensorAspect).coerceIn(0.05f, 1f)
            val xMin = 0.5f * (1f - wFrac)
            CropRect(xMin, 1f - xMin, 0f, 1f)
        }
    }

    /**
     * Computes sensor-space cropped pixel dimensions for video encoding (typically [align] = 16
     * for hardware HEVC/AVC codecs) or still capture ([align] = 2).
     */
    fun computeCroppedDimensions(
        baseW: Int,
        baseH: Int,
        cropAspect: Float,
        align: Int = 16,
    ): Dimensions {
        val safeAlign = max(align, 2)
        val maxW = max(safeAlign, (baseW / safeAlign) * safeAlign)
        val maxH = max(safeAlign, (baseH / safeAlign) * safeAlign)
        if (baseW <= 0 || baseH <= 0) return Dimensions(maxW, maxH)
        val crop = computeSensorCropRect(baseW, baseH, cropAspect)
        val targetW = (baseW * crop.widthFraction).roundToInt()
        val targetH = (baseH * crop.heightFraction).roundToInt()
        val alignedW = (((targetW + safeAlign / 2) / safeAlign) * safeAlign)
            .coerceIn(min(64, maxW).coerceAtLeast(safeAlign), maxW)
        val alignedH = (((targetH + safeAlign / 2) / safeAlign) * safeAlign)
            .coerceIn(min(64, maxH).coerceAtLeast(safeAlign), maxH)
        return Dimensions(alignedW, alignedH)
    }

    /**
     * Computes the display aspect ratio (`width / height`) of the live viewfinder image after
     * applying [cropAspect] in sensor space and rotating by [previewRotDeg].
     */
    fun computePreviewFrameAspect(
        rawW: Int,
        rawH: Int,
        cropAspect: Float,
        previewRotDeg: Int,
    ): Float {
        if (rawW <= 0 || rawH <= 0) return 1f
        val crop = computeSensorCropRect(rawW, rawH, cropAspect)
        val croppedW = rawW * crop.widthFraction
        val croppedH = rawH * crop.heightFraction
        val rot = normalizeQuarterTurn(previewRotDeg)
        val effW = if (rot == 90 || rot == 270) croppedH else croppedW
        val effH = if (rot == 90 || rot == 270) croppedW else croppedH
        return effW / max(effH, 1f)
    }
}
