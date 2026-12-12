package com.cinemacamera.camera

import com.cinemacamera.domain.AutoTrack
import com.cinemacamera.domain.AutoTrackKind
import com.cinemacamera.domain.Easing
import com.cinemacamera.domain.Keyframe
import com.cinemacamera.domain.Sequence
import org.junit.Assert.assertEquals
import org.junit.Test

class AutomationEngineTest {

    @Test
    fun evaluateTrack_usesGeometricInterpolationForIsoAndShutter() {
        val isoTrack = AutoTrack(
            kind = AutoTrackKind.ISO,
            keyframes = listOf(
                Keyframe(timeMs = 0L, value = 100.0, easing = Easing.LINEAR),
                Keyframe(timeMs = 1000L, value = 400.0, easing = Easing.LINEAR),
            ),
        )
        // Midpoint geometrically between 100 and 400 is 200 (one stop up), not linear 250.
        assertEquals(200.0, AutomationEngine.evaluateTrack(isoTrack, 500L), 1e-4)
        assertEquals(100.0, AutomationEngine.evaluateTrack(isoTrack, -50L), 1e-4)
        assertEquals(400.0, AutomationEngine.evaluateTrack(isoTrack, 2000L), 1e-4)
    }

    @Test
    fun evaluateTrack_usesLinearInterpolationForFocusAndZoom() {
        val zoomTrack = AutoTrack(
            kind = AutoTrackKind.ZOOM,
            keyframes = listOf(
                Keyframe(timeMs = 0L, value = 1.0, easing = Easing.LINEAR),
                Keyframe(timeMs = 1000L, value = 3.0, easing = Easing.LINEAR),
            ),
        )
        assertEquals(2.0, AutomationEngine.evaluateTrack(zoomTrack, 500L), 1e-4)
    }

    @Test
    fun evaluateSequence_returnsAllTrackValues() {
        val seq = Sequence(
            name = "PushPull",
            durationMs = 1000L,
            tracks = listOf(
                AutoTrack(
                    kind = AutoTrackKind.FOCUS,
                    keyframes = listOf(
                        Keyframe(0L, 1.0, Easing.SMOOTH),
                        Keyframe(1000L, 5.0, Easing.SMOOTH),
                    ),
                ),
                AutoTrack(
                    kind = AutoTrackKind.ISO,
                    keyframes = listOf(
                        Keyframe(0L, 200.0, Easing.LINEAR),
                        Keyframe(1000L, 800.0, Easing.LINEAR),
                    ),
                ),
            ),
        )
        val mid = AutomationEngine.evaluate(seq, 500L)
        assertEquals(3.0, mid[AutoTrackKind.FOCUS]!!, 1e-4)
        assertEquals(400.0, mid[AutoTrackKind.ISO]!!, 1e-4)
    }
}
