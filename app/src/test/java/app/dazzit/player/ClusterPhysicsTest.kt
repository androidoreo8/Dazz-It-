package app.dazzit.player

import app.dazzit.player.ui.screens.ClusterCascadeField
import app.dazzit.player.ui.screens.clusterFisheyeScale
import app.dazzit.player.ui.screens.clusterMagneticPull
import app.dazzit.player.ui.screens.clusterPeripheralBlur
import app.dazzit.player.ui.screens.clusterSampleVisual
import app.dazzit.player.ui.screens.clusterSmoothstep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class ClusterPhysicsTest {
    @Test fun fisheyeScaleIsSmoothMonotonicAndPreservesEndpoints() {
        assertEquals(1.13f, clusterFisheyeScale(0f, 1.0f), 0.001f)
        assertEquals(0.35f, clusterFisheyeScale(1f, 1.0f), 0.001f)
        assertEquals(1.02f, clusterFisheyeScale(0f, 0f), 0.001f)
        assertEquals(0.71f, clusterFisheyeScale(1f, 0f), 0.001f)

        for (fish in listOf(0f, 0.5f, 1.0f, 1.8f)) {
            var prev = clusterFisheyeScale(0f, fish)
            for (step in 1..100) {
                val edge = step / 100f
                val curr = clusterFisheyeScale(edge, fish)
                assertTrue("non-increasing at fish=$fish edge=$edge", curr <= prev + 0.0001f)
                assertTrue(curr in 0.32f..1.24f)
                prev = curr
            }
        }
    }

    @Test fun radialNeighborSpacingIsMonotonicWithoutOverlapAcrossZoomsAndStrengths() {
        val hexR = 80f
        for (fish in listOf(0f, 0.5f, 1.0f, 1.8f)) {
            for (zoom in listOf(0.55f, 1.0f, 1.85f)) {
                var prevR = -1f
                for (step in 0..80) {
                    val raw = step * 8f
                    val s = clusterSampleVisual(
                        rawDx = raw,
                        rawDy = 0f,
                        hexRadiusPx = hexR,
                        halfWidth = 200f,
                        halfHeight = 400f,
                        zoom = zoom,
                        fisheyeStrength = fish,
                    )
                    assertTrue("folding at fish=$fish zoom=$zoom raw=$raw: ${s.dx} < $prevR", s.dx >= prevR)
                    prevR = s.dx
                }
            }
        }

        // Exact flat honeycomb when fisheye = 0.
        val flat = clusterSampleVisual(120f, -60f, hexR, 200f, 400f, 1f, 0f)
        assertEquals(120f, flat.dx, 0.001f)
        assertEquals(-60f, flat.dy, 0.001f)
        assertEquals(0f, flat.blur, 0f)
    }

    @Test fun neighborBreathingPartsAroundFocalCover() {
        val hexR = 80f
        val withoutFocus = clusterSampleVisual(138f, 0f, hexR, 200f, 400f, 1f, 1f)
        val withFocus = clusterSampleVisual(
            rawDx = 138f,
            rawDy = 0f,
            hexRadiusPx = hexR,
            halfWidth = 200f,
            halfHeight = 400f,
            zoom = 1f,
            fisheyeStrength = 1f,
            hasFocusAnchor = true,
            focusDx = 0f,
            focusDy = 0f,
            focusExtraScale = 0.13f,
        )
        assertTrue(withFocus.dx > withoutFocus.dx)

        // Focus cover itself stays unshifted.
        val center = clusterSampleVisual(0f, 0f, hexR, 200f, 400f, 1f, 1f, true, 0f, 0f, 0.13f)
        assertEquals(0f, center.dx, 0f)
        assertEquals(0f, center.dy, 0f)
    }

    @Test fun peripheralBlurKeepsCenterSharpAndScalesWithFisheye() {
        assertEquals(0f, clusterPeripheralBlur(0f, 1f), 0f)
        assertEquals(0f, clusterPeripheralBlur(0.42f, 1.8f), 0f)
        assertEquals(0f, clusterPeripheralBlur(1f, 0f), 0f)
        assertTrue(clusterPeripheralBlur(0.8f, 1f) > clusterPeripheralBlur(0.6f, 1f))
        assertTrue(clusterPeripheralBlur(1f, 1.8f) > clusterPeripheralBlur(1f, 1f))
        assertEquals(1f, clusterPeripheralBlur(1f, 1.8f), 0.001f)
        assertEquals(0f, clusterSmoothstep(-0.5f), 0f)
        assertEquals(1f, clusterSmoothstep(1.5f), 0f)
    }

    @Test fun magneticPullIsZeroAtBoundariesAndFadesWithSpeed() {
        val hexR = 80f
        assertEquals(0f to 0f, clusterMagneticPull(0f, 0f, 0f, 0f, hexR))
        assertEquals(0f to 0f, clusterMagneticPull(200f, 0f, 0f, 0f, hexR))

        val slow = clusterMagneticPull(-22f, 0f, 0f, 0f, hexR, fingerSpeedPxPerSec = 0f)
        val fast = clusterMagneticPull(-22f, 0f, 0f, 0f, hexR, fingerSpeedPxPerSec = 1800f)
        assertTrue(slow.first > 0f)
        assertEquals(0f, slow.second, 0f)
        assertTrue(fast.first > 0f && fast.first < slow.first * 0.3f)
    }

    @Test fun cascadeFieldStaysAnchoredAtCenterAndTrailsOutwardThenSettles() {
        val field = ClusterCascadeField(0f, 0f)
        assertFalse(field.needsFrame(0f, 0f))

        field.pulseFocus(1f)
        assertTrue(field.needsFrame(200f, 0f))

        // First frame after step: center has 0 lag; outer rings trail progressively further behind.
        val moving = field.step(200f, 0f, 0.016f, speedScale = 1f)
        assertTrue(moving)
        assertEquals(0f, field.lagOffsetX(0f, 200f, 240f), 0f)
        val ring1 = field.lagOffsetX(1f, 200f, 240f)
        val ring2 = field.lagOffsetX(2f, 200f, 240f)
        val ring3 = field.lagOffsetX(3f, 200f, 240f)
        assertTrue("expected negative trailing lag: $ring1, $ring2, $ring3", ring1 < 0f && ring2 < ring1 && ring3 < ring2)
        // Clamping still caps extreme instantaneous jumps cleanly.
        assertEquals(-120f, field.lagOffsetX(3f, 200f, 120f), 0.001f)
        assertTrue(field.ringCatchupScale(3f, 200f, 0f, 80f) < 1f)
        assertTrue(field.focusBloomScale() > 0f)

        // Frame drops remain stable (sub-stepped) and converge cleanly to zero.
        repeat(120) { field.step(200f, 0f, 0.05f, speedScale = 1f) }
        assertFalse(field.needsFrame(200f, 0f))
        assertEquals(0f, field.lagOffsetX(3f, 200f, 120f), 0f)
        assertEquals(1f, field.ringCatchupScale(3f, 200f, 0f, 80f), 0f)
        assertEquals(0f, field.focusBloomScale(), 0f)

        // Interrupting mid-flight reverses smoothly with zero jump.
        field.step(0f, 0f, 0.016f)
        val lagAfterReverse = field.lagOffsetX(2f, 0f, 120f)
        assertTrue("expected positive lag trailing old pos: $lagAfterReverse", lagAfterReverse > 0f)
        assertTrue(hypot(lagAfterReverse, field.lagOffsetY(2f, 0f, 120f)) < 200f)
    }
}
