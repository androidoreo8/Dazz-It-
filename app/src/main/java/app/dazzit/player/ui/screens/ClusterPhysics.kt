package app.dazzit.player.ui.screens

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sqrt

internal const val CLUSTER_SQRT3 = 1.7320508f
internal const val CLUSTER_BLUR_STEPS = 16
internal const val CLUSTER_MAX_BLUR_DP = 8.5f
internal const val CLUSTER_CASCADE_BANDS = 3

internal data class ClusterWindowKey(
    val gx: Int,
    val gy: Int,
    val hw: Int,
    val hh: Int,
)

internal data class ClusterVisualSample(
    val dx: Float,
    val dy: Float,
    val scale: Float,
    val alpha: Float,
    val blur: Float,
    val ringDist: Float,
)

/**
 * C1 smoothstep curve matching HigDepth.focusCurve without pulling Android/Compose into JVM tests.
 */
internal fun clusterSmoothstep(progress: Float): Float {
    val t = progress.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * Smooth continuous fisheye scale: rounded optical dome at center tapering seamlessly to edges.
 * Preserves endpoints (fish=1: 1.13 at center, 0.35 at edge; fish=0: 1.02 at center, 0.71 at edge).
 */
internal fun clusterFisheyeScale(edgeNorm: Float, fisheyeStrength: Float): Float {
    val clampedEdge = edgeNorm.coerceIn(0f, 1f)
    val fish = fisheyeStrength.coerceIn(0f, 1.8f)
    val edge = clusterSmoothstep(clampedEdge)
    val centerBell = exp(-2.4f * clampedEdge * clampedEdge)
    val floor = 0.71f - 0.36f * fish
    val span = 0.31f + 0.47f * fish
    return (floor + span * (1f - edge) * (0.65f + 0.35f * centerBell)).coerceIn(0.32f, 1.24f)
}

/**
 * Progressive peripheral blur fraction in [0, 1] scaled against [CLUSTER_MAX_BLUR_DP].
 * Inner focal ring (edgeNorm <= 0.42) stays razor-sharp; fish = 0 disables blur completely.
 */
internal fun clusterPeripheralBlur(edgeNorm: Float, fisheyeStrength: Float): Float {
    val fish = fisheyeStrength.coerceIn(0f, 1.8f)
    if (fish <= 0.001f) return 0f
    val clampedEdge = edgeNorm.coerceIn(0f, 1f)
    if (clampedEdge <= 0.42f) return 0f
    val ramp = clusterSmoothstep((clampedEdge - 0.42f) / 0.58f)
    val intensity = (fish / 1.35f).coerceIn(0f, 1f)
    return (ramp * intensity).coerceIn(0f, 1f)
}

/**
 * O(1) optical fisheye transform with organic dynamic neighbor breathing and optional
 * single-anchor focal cover parting (no O(N^2) neighbor loops).
 */
internal fun clusterSampleVisual(
    rawDx: Float,
    rawDy: Float,
    hexRadiusPx: Float,
    halfWidth: Float,
    halfHeight: Float,
    zoom: Float,
    fisheyeStrength: Float,
    hasFocusAnchor: Boolean = false,
    focusDx: Float = 0f,
    focusDy: Float = 0f,
    focusExtraScale: Float = 0f,
): ClusterVisualSample {
    val fish = fisheyeStrength.coerceIn(0f, 1.8f)
    val safeHexR = hexRadiusPx.coerceAtLeast(1f)
    val rawDist = hypot(rawDx, rawDy)
    val edgeNorm = clusterEdge(rawDx, rawDy, halfWidth, halfHeight, zoom)
    val edge = clusterSmoothstep(edgeNorm)
    val rHex = rawDist / safeHexR

    // Analytical radial breathing parts ring-1 neighbors cleanly around the magnified focal cover.
    val breath = fish * 0.17f * safeHexR * (rHex / (1f + 0.35f * rHex * rHex))
    val warp = 1f - 0.14f * fish * edgeNorm * edgeNorm
    val displacedDist = (rawDist * warp + breath).coerceAtLeast(0f)
    val posScale = if (rawDist > 0.001f) displacedDist / rawDist else 0f

    var dx = rawDx * posScale
    var dy = rawDy * posScale

    if (hasFocusAnchor && fish > 0.001f && focusExtraScale > 0.001f) {
        val fdx = rawDx - focusDx
        val fdy = rawDy - focusDy
        val fDist = hypot(fdx, fdy)
        if (fDist > 0.001f) {
            val fHex = fDist / safeHexR
            val part = fish * focusExtraScale * safeHexR * 0.52f * fHex * exp(-0.42f * fHex * fHex)
            val inv = part / fDist
            dx += fdx * inv
            dy += fdy * inv
        }
    }

    val ringDist = rawDist / (safeHexR * CLUSTER_SQRT3)
    val scale = clusterFisheyeScale(edgeNorm, fish)
    val alpha = 1f - 0.26f * edge
    val blur = clusterPeripheralBlur(edgeNorm, fish)
    return ClusterVisualSample(
        dx = dx,
        dy = dy,
        scale = scale,
        alpha = alpha,
        blur = blur,
        ringDist = ringDist,
    )
}

/**
 * Soft C1 magnetic detent tug pulling pan smoothly toward the nearest hex cell center.
 * Vanishes at exact center (zero jitter) and at well boundary (zero cliff), fading out on fast drags.
 */
internal fun clusterMagneticPull(
    panX: Float,
    panY: Float,
    cellX: Float,
    cellY: Float,
    hexRadiusPx: Float,
    fingerSpeedPxPerSec: Float = 0f,
    strength: Float = 1f,
): Pair<Float, Float> {
    val safeHexR = hexRadiusPx.coerceAtLeast(1f)
    val wellRadius = safeHexR * CLUSTER_SQRT3 * 0.48f
    val dx = -cellX - panX
    val dy = -cellY - panY
    val dist = hypot(dx, dy)
    if (dist <= 0.001f || dist >= wellRadius || wellRadius <= 1f) return 0f to 0f
    val t = dist / wellRadius
    val oneMinusT = 1f - t
    val speedRatio = fingerSpeedPxPerSec / 900f
    val speedFade = 1f / (1f + speedRatio * speedRatio)
    val gain = (strength.coerceIn(0f, 1.5f) * speedFade * 2.0f * t * oneMinusT * oneMinusT)
        .coerceIn(0f, 0.45f)
    return (dx * gain) to (dy * gain)
}

/**
 * Allocation-free 3-band cascading spring field + magnetic focus bloom pulse.
 * Ring 0 tracks pan 1:1; outer rings trail smoothly across interpolated spring bands so
 * every cover exhibits unique phase/lag without per-item coroutines or recompositions.
 */
internal class ClusterCascadeField(
    initialPanX: Float = 0f,
    initialPanY: Float = 0f,
) {
    private val bandX = FloatArray(CLUSTER_CASCADE_BANDS) { initialPanX }
    private val bandY = FloatArray(CLUSTER_CASCADE_BANDS) { initialPanY }
    private val velX = FloatArray(CLUSTER_CASCADE_BANDS)
    private val velY = FloatArray(CLUSTER_CASCADE_BANDS)

    // Progressive response from ring 1 (tight) to ring 3+ (liquid trailing).
    private val baseStiffness = floatArrayOf(620f, 380f, 220f)
    private val dampingRatios = floatArrayOf(0.84f, 0.80f, 0.78f)

    private var focusBloom = 0f
    private var focusBloomVel = 0f

    fun snapTo(targetX: Float, targetY: Float) {
        for (i in 0 until CLUSTER_CASCADE_BANDS) {
            bandX[i] = targetX
            bandY[i] = targetY
            velX[i] = 0f
            velY[i] = 0f
        }
        focusBloom = 0f
        focusBloomVel = 0f
    }

    fun pulseFocus(strength: Float = 1f) {
        val kick = (strength.coerceIn(0.2f, 1.4f)) * 1.45f
        focusBloomVel = (focusBloomVel + kick).coerceAtMost(2.1f)
    }

    fun needsFrame(targetX: Float, targetY: Float): Boolean {
        for (i in 0 until CLUSTER_CASCADE_BANDS) {
            if (abs(bandX[i] - targetX) > 0.15f || abs(bandY[i] - targetY) > 0.15f) return true
            if (abs(velX[i]) > 2.0f || abs(velY[i]) > 2.0f) return true
        }
        return abs(focusBloom) > 0.001f || abs(focusBloomVel) > 0.01f
    }

    /**
     * Sub-stepped semi-implicit Euler integration; returns true while still moving.
     */
    fun step(
        targetX: Float,
        targetY: Float,
        dtSeconds: Float,
        speedScale: Float = 1f,
    ): Boolean {
        val clampedDt = dtSeconds.coerceIn(0.001f, 0.05f)
        val clampedSpeed = speedScale.coerceIn(0.4f, 2.0f)
        val kScale = clampedSpeed * clampedSpeed
        val subSteps = ceil(clampedDt / 0.008f).toInt().coerceIn(1, 6)
        val h = clampedDt / subSteps

        for (stepIdx in 0 until subSteps) {
            for (i in 0 until CLUSTER_CASCADE_BANDS) {
                val k = baseStiffness[i] * kScale
                val c = 2f * dampingRatios[i] * sqrt(k)
                val ax = (targetX - bandX[i]) * k - velX[i] * c
                val ay = (targetY - bandY[i]) * k - velY[i] * c
                velX[i] += ax * h
                velY[i] += ay * h
                bandX[i] += velX[i] * h
                bandY[i] += velY[i] * h
            }
            val fk = 520f * kScale
            val fc = 2f * 0.76f * sqrt(fk)
            val fa = -focusBloom * fk - focusBloomVel * fc
            focusBloomVel += fa * h
            focusBloom += focusBloomVel * h
        }

        val active = needsFrame(targetX, targetY)
        if (!active) {
            snapTo(targetX, targetY)
        }
        return active
    }

    fun lagOffsetX(ringDist: Float, targetX: Float, maxLagPx: Float): Float {
        return interpolateLag(bandX, ringDist, targetX, maxLagPx)
    }

    fun lagOffsetY(ringDist: Float, targetY: Float, maxLagPx: Float): Float {
        return interpolateLag(bandY, ringDist, targetY, maxLagPx)
    }

    /**
     * Subtle scale dip when a trailing cover lags behind target, blooming back to 1.0 on settle.
     */
    fun ringCatchupScale(ringDist: Float, targetX: Float, targetY: Float, hexRadiusPx: Float): Float {
        val safeHexR = hexRadiusPx.coerceAtLeast(1f)
        val lx = lagOffsetX(ringDist, targetX, safeHexR * 1.1f)
        val ly = lagOffsetY(ringDist, targetY, safeHexR * 1.1f)
        val lagNorm = (hypot(lx, ly) / safeHexR).coerceIn(0f, 1.2f)
        return (1f - 0.055f * lagNorm).coerceIn(0.92f, 1f)
    }

    fun focusBloomScale(): Float = focusBloom.coerceIn(-0.03f, 0.08f)

    private fun interpolateLag(
        bandPos: FloatArray,
        ringDist: Float,
        target: Float,
        maxLagPx: Float,
    ): Float {
        if (ringDist <= 0.001f) return 0f
        val d0 = bandPos[0] - target
        val d1 = bandPos[1] - target
        val d2 = bandPos[2] - target
        val raw = when {
            ringDist <= 1f -> d0 * ringDist
            ringDist <= 2f -> d0 + (d1 - d0) * (ringDist - 1f)
            ringDist <= 3f -> d1 + (d2 - d1) * (ringDist - 2f)
            else -> d2
        }
        val cap = maxLagPx.coerceAtLeast(1f)
        return raw.coerceIn(-cap, cap)
    }
}
