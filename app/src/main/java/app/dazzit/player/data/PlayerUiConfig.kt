package app.dazzit.player.data

import kotlinx.serialization.Serializable

/**
 * Per-Player UI customization configs persisted independently in SettingsRepository.
 * Every Player UI exposes its own visual/mechanical controls and independent UI sound toggle.
 */
@Serializable
data class DefaultPlayerConfig(
    val artworkCornerDp: Float = 24f,
    val artworkScale: Float = 1.0f,
    val ambientBackdropAlpha: Float = 0.72f,
    val showArtworkWaveOverlay: Boolean = true,
    val showCodecBadge: Boolean = true,
    val uiSoundsEnabled: Boolean = true,
) {
    fun clamped(): DefaultPlayerConfig = copy(
        artworkCornerDp = artworkCornerDp.coerceIn(0f, 44f),
        artworkScale = artworkScale.coerceIn(0.82f, 1.12f),
        ambientBackdropAlpha = ambientBackdropAlpha.coerceIn(0f, 1.0f),
    )
}

@Serializable
data class CoverFlowPlayerConfig(
    val coverSizeDp: Float = 244f,
    val sideTiltDeg: Float = 54f,
    val reflectionAlpha: Float = 0.34f,
    val showReflection: Boolean = true,
    val ambientBackdropAlpha: Float = 0.72f,
    val uiSoundsEnabled: Boolean = true,
) {
    fun clamped(): CoverFlowPlayerConfig = copy(
        coverSizeDp = coverSizeDp.coerceIn(160f, 320f),
        sideTiltDeg = sideTiltDeg.coerceIn(24f, 74f),
        reflectionAlpha = reflectionAlpha.coerceIn(0f, 0.70f),
        ambientBackdropAlpha = ambientBackdropAlpha.coerceIn(0f, 1.0f),
    )
}

@Serializable
data class CassettePlayerConfig(
    val windowArtOpacity: Float = 0.15f,
    val showMicroScrews: Boolean = true,
    val showWalkmanKeys: Boolean = true,
    val showVuMeter: Boolean = false,
    val reelSpinSpeed: Float = 1.0f,
    val enableMotorBacklash: Boolean = true,
    val simulationModeEnabled: Boolean = false,
    val simulationHistoryLimit: Int = 15,
    val simulationAutoRewind: Boolean = true,
    val simulationAutoPlayAfterRewind: Boolean = true,
    val uiSoundsEnabled: Boolean = true,
) {
    fun clamped(): CassettePlayerConfig = copy(
        windowArtOpacity = windowArtOpacity.coerceIn(0f, 0.65f),
        reelSpinSpeed = reelSpinSpeed.coerceIn(0.55f, 1.75f),
        simulationHistoryLimit = simulationHistoryLimit.coerceIn(1, 50),
    )
}

/**
 * Updates an ordered, bounded map of remembered cassette tape stopped positions (trackId -> positionMs).
 * Retains up to [maxEntries] (clamped to 1..50) most recently stopped tracks whose position exceeds 1.5s.
 * Passing [positionMs] <= 1500ms clears the entry (tape is already at 0:00).
 */
fun updateCassetteSimulationHistory(
    existing: Map<String, Long>,
    trackId: String,
    positionMs: Long,
    maxEntries: Int,
): Map<String, Long> {
    if (trackId.isBlank()) return existing
    val limit = maxEntries.coerceIn(1, 50)
    val next = LinkedHashMap<String, Long>(existing)
    next.remove(trackId)
    if (positionMs > 1_500L) {
        next[trackId] = positionMs
        while (next.size > limit) {
            val oldest = next.keys.firstOrNull() ?: break
            next.remove(oldest)
        }
    }
    return next
}

@Serializable
data class VinylPlayerConfig(
    val fullDiscArtwork: Boolean = false,
    val disableTonearmSeekbar: Boolean = false,
    val showStrobeTicks: Boolean = false,
    val platterRpm: Float = 33.3f,
    val grooveSheenIntensity: Float = 1.0f,
    val enableMotorBacklash: Boolean = true,
    val uiSoundsEnabled: Boolean = true,
) {
    fun clamped(): VinylPlayerConfig = copy(
        platterRpm = platterRpm.coerceIn(33.3f, 45.0f),
        grooveSheenIntensity = grooveSheenIntensity.coerceIn(0f, 1.6f),
    )
}

@Serializable
data class CdPlayerConfig(
    val fullDiscArtwork: Boolean = false,
    val showLaserBeam: Boolean = true,
    val rainbowSheenIntensity: Float = 1.0f,
    val showDiscmanKeys: Boolean = true,
    val lidTintAlpha: Float = 0.22f,
    val enableMotorBacklash: Boolean = true,
    val uiSoundsEnabled: Boolean = true,
) {
    fun clamped(): CdPlayerConfig = copy(
        rainbowSheenIntensity = rainbowSheenIntensity.coerceIn(0f, 1.6f),
        lidTintAlpha = lidTintAlpha.coerceIn(0.06f, 0.55f),
    )
}

@Serializable
data class CdTrayPlayerConfig(
    val fullDiscArtwork: Boolean = false,
    val showLaserBeam: Boolean = true,
    val rainbowSheenIntensity: Float = 1.0f,
    val autoPanOnTrayOpen: Boolean = true,
    val showDeckKeys: Boolean = true,
    val glassTintAlpha: Float = 0.18f,
    val uiSoundsEnabled: Boolean = true,
) {
    fun clamped(): CdTrayPlayerConfig = copy(
        rainbowSheenIntensity = rainbowSheenIntensity.coerceIn(0f, 1.6f),
        glassTintAlpha = glassTintAlpha.coerceIn(0.06f, 0.50f),
    )
}
