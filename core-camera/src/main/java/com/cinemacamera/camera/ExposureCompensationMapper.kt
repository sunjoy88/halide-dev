package com.cinemacamera.camera

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure math helpers converting continuous EV bias (`-2.0..+2.0`) to Camera2
 * hardware `CONTROL_AE_EXPOSURE_COMPENSATION` step indices and converting
 * viewfinder vertical swipe gestures into smooth EV deltas.
 */
object ExposureCompensationMapper {

    const val MIN_EV = -2.0f
    const val MAX_EV = 2.0f

    fun evToAeIndex(
        ev: Float,
        stepNumerator: Int,
        stepDenominator: Int,
        minIndex: Int,
        maxIndex: Int,
    ): Int {
        if (stepNumerator <= 0 || stepDenominator <= 0 || maxIndex <= minIndex) return 0
        val evPerStep = stepNumerator.toFloat() / stepDenominator.toFloat()
        if (evPerStep <= 0f) return 0
        return (ev.coerceIn(MIN_EV, MAX_EV) / evPerStep)
            .roundToInt()
            .coerceIn(minIndex, maxIndex)
    }

    fun applyVerticalDragEv(
        currentEv: Float,
        dragDeltaY: Float,
        dragSpanPx: Float,
        minEv: Float = MIN_EV,
        maxEv: Float = MAX_EV,
    ): Float {
        val span = max(dragSpanPx, 48f)
        // Dragging finger upward (negative Y delta) increases exposure (+EV).
        val deltaEv = (-dragDeltaY / span) * (maxEv - minEv)
        return (currentEv + deltaEv).coerceIn(minEv, maxEv)
    }

    /**
     * Recomputes the live film shader EV offset when user exposure compensation changes
     * without waiting for a full [FilmLookParams] rebuild, preserving the active stock's
     * calibrated base EV (`params.evOffset - params.pushEv`).
     */
    fun effectiveFilmEvOffset(
        paramsEvOffset: Float,
        paramsAppliedPushEv: Float,
        livePushEv: Float,
    ): Float {
        val baseStockEv = paramsEvOffset - paramsAppliedPushEv
        return baseStockEv + livePushEv.coerceIn(MIN_EV, MAX_EV)
    }

    /**
     * Auto-Key scanner metering should only run while Camera2 auto-exposure is active;
     * in Manual Exposure mode it must disengage so ISO/shutter & EV push are never fought.
     */
    fun effectiveAutoKeyEnabled(
        lookAutoKeyEnabled: Boolean,
        autoExposure: Boolean,
    ): Boolean = lookAutoKeyEnabled && autoExposure
}
