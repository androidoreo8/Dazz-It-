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
    val uiSize: Float = 0.75f,
    val uiScale: Float = 1.0f,
    val ambientBackdropAlpha: Float = 0.72f,
    val showArtworkWaveOverlay: Boolean = true,
    val showArtworkBleed: Boolean = true,
    val showBackgroundArcGuide: Boolean = false,
    val showCodecBadge: Boolean = true,
    val uiSoundsEnabled: Boolean = true,
    /** Covers sit on a rolling drum instead of a single picture. */
    val coverDrum: Boolean = false,
) {
    fun clamped(): DefaultPlayerConfig = copy(
        artworkCornerDp = artworkCornerDp.coerceIn(0f, 44f),
        artworkScale = artworkScale.coerceIn(0.65f, 1.25f),
        uiSize = uiSize.coerceIn(0.50f, 1.0f),
        uiScale = uiScale.coerceIn(0.70f, 1.15f),
        ambientBackdropAlpha = ambientBackdropAlpha.coerceIn(0f, 1.0f),
    )
}

@Serializable
data class CoverFlowPlayerConfig(
    val coverSizeDp: Float = 304f,
    val uiSize: Float = 0.75f,
    val uiScale: Float = 1.0f,
    val sideTiltDeg: Float = 54f,
    val reflectionAlpha: Float = 0.34f,
    val showReflection: Boolean = true,
    val ambientBackdropAlpha: Float = 0.72f,
    val uiSoundsEnabled: Boolean = true,
) {
    fun clamped(): CoverFlowPlayerConfig = copy(
        coverSizeDp = coverSizeDp.coerceIn(160f, 360f),
        uiSize = uiSize.coerceIn(0.50f, 1.0f),
        uiScale = uiScale.coerceIn(0.70f, 1.15f),
        sideTiltDeg = sideTiltDeg.coerceIn(24f, 74f),
        reflectionAlpha = reflectionAlpha.coerceIn(0f, 0.70f),
        ambientBackdropAlpha = ambientBackdropAlpha.coerceIn(0f, 1.0f),
    )
}

enum class MiniplayerTransitionStyle(
    val title: String,
    val subtitle: String,
) {
    PAINT_DROPLET(
        title = "Paint Droplet",
        subtitle = "Visible swirling paint droplet with motion trail across all players",
    ),
    REFINED_Z_INDEX(
        title = "Refined Z-Index",
        subtitle = "Direct artwork glide kept behind hardware overlays",
    );

    companion object {
        fun fromStoredName(raw: String?): MiniplayerTransitionStyle =
            entries.firstOrNull { it.name == raw } ?: PAINT_DROPLET
    }
}

enum class TapeReelFinish(val title: String) {
    BRUSHED_ALUMINUM("Brushed aluminum"),
    BLACK_ANODIZED("Black anodized"),
    CHAMPAGNE_GOLD("Champagne gold"),
    POLISHED_CHROME("Polished chrome"),
    SMOKED_CLEAR("Smoked clear"),
    COPPER_BRONZE("Copper bronze"),
    TITANIUM_MATTE("Titanium matte"),
}

enum class TapeAlbumCoverMode(val title: String) {
    CENTER("Center"),
    WHOLE_REEL("Whole reel"),
    FULL_COVER("Full cover"),
}

enum class TapeReelColorMode(val title: String) {
    NATURAL("Natural"),
    MATCH_ALBUM_ART("Match album art"),
    CUSTOM("Custom"),
}

enum class TapeMagneticColor(val title: String) {
    CLASSIC_BROWN("Classic brown"),
    JET_BLACK("Jet black"),
    CHROME_COBALT("Chrome cobalt"),
    METAL_SILVER("Metal silver"),
}

enum class CassetteShellStyle(val title: String) {
    SMOKED_ACRYLIC("Smoked"),
    CRYSTAL_CLEAR("Crystal clear"),
    VINTAGE_CREAM("Vintage cream"),
    STUDIO_MATTE("Studio matte"),
}

enum class CassetteDeckLayout(val title: String, val subtitle: String) {
    CLASSIC_DECK("Classic Deck", "Vertical portable cassette deck with hinged door"),
    PORTABLE_WALKMAN("Portable Deck", "Two-tone brushed chassis with horizontal slider & tactile keys"),
    OPEN_REEL("Open Reel", "Clear spinning flanged reels with interactive mounting & tape threading"),
}

@Serializable
data class CassettePlayerConfig(
    val uiSize: Float = 0.75f,
    val uiScale: Float = 1.0f,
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
    val reelFinish: TapeReelFinish = TapeReelFinish.BRUSHED_ALUMINUM,
    val albumCoverMode: TapeAlbumCoverMode = TapeAlbumCoverMode.CENTER,
    val reelColorMode: TapeReelColorMode = TapeReelColorMode.NATURAL,
    val customReelColorArgb: Long = 0xFF7FD1E8L,
    val tapeColor: TapeMagneticColor = TapeMagneticColor.CLASSIC_BROWN,
    val shellStyle: CassetteShellStyle = CassetteShellStyle.SMOKED_ACRYLIC,
    val deckLayout: CassetteDeckLayout = CassetteDeckLayout.CLASSIC_DECK,
) {
    fun clamped(): CassettePlayerConfig = copy(
        uiSize = uiSize.coerceIn(0.50f, 1.0f),
        uiScale = uiScale.coerceIn(0.70f, 1.15f),
        windowArtOpacity = windowArtOpacity.coerceIn(0.10f, 1.0f),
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

enum class VinylEdgeDiscMaterial(val title: String) {
    FROSTED_CLEAR("Frosted Clear"),
    GLOSS_BLACK("Gloss Black"),
}

enum class VinylColorMode(val title: String) {
    BLACK("Black"),
    MATCH_ALBUM_ART("Match album art"),
    CUSTOM("Custom"),
}

enum class VinylRecordFinish(val title: String) {
    PLAIN("Plain"),
    TRANSLUCENT("Translucent"),
    SMOKED("Smoked"),
    MARBLED("Marbled"),
    SWIRL("Swirl"),
    GALAXY("Galaxy"),
    SPLATTER("Splatter"),
    SPLIT("Split"),
    COLOR_IN_COLOR("Color in color"),
    SHIMMER("Shimmer"),
    METALLIC("Metallic"),
    GLITTER("Glitter"),
    PICTURE_DISC("Picture disc"),
    PINWHEEL("Pinwheel"),
    TRI_COLOR("Tri-Color"),
    GOLD_RECORD("Gold Record"),
    PLATINUM_RECORD("Platinum"),
    HOLOGRAPHIC("Holographic"),
    NEON_GLOW("Neon Glow"),
    FROSTED_CLEAR("Frosted Clear"),
    GLOSS_BLACK("Gloss Black"),
}

enum class VinylTonearmFinish(val title: String) {
    BRUSHED_SILVER("Silver"),
    MATTE_BLACK("Matte Black"),
    CHAMPAGNE_GOLD("Gold"),
}

enum class VinylTonearmStyle(val title: String) {
    STYLE_1_FULL_PLATTER("Style 1 — S-Curve"),
    STYLE_2_EDGE_STRAIGHT("Style 2 — Straight"),
}

enum class VinylDeckVariation(val title: String, val subtitle: String) {
    STANDARD("Full Platter", "Centered turntable deck with full record silhouette"),
    EDGE_ZOOMED("Edge Deck", "Zoomed left-cropped platter with tonearm along the right side"),
}

enum class PlayerElementColorStyle(val title: String, val subtitle: String) {
    DEFAULT("Default", "Theme neutral controls & surfaces"),
    SHADED("Shaded", "Deep tonal tint sampled from album art"),
    COLORED("Colored", "Vibrant artwork accent across buttons & progress"),
    GRADIENT("Gradient", "Smooth artwork palette sweep on active controls"),
    ;

    companion object {
        fun fromStoredName(raw: String?): PlayerElementColorStyle =
            entries.firstOrNull { it.name == raw } ?: DEFAULT
    }
}

enum class PlayerBackgroundStyle(val title: String, val subtitle: String) {
    DEFAULT("Default", "Standard player surface backdrop"),
    SHADED("Shaded", "Dark muted vignette derived from artwork"),
    COLORED("Colored", "Rich dominant artwork wash"),
    GRADIENT("Gradient", "Multi-stop radial & vertical palette blend"),
    APPLE_BLURRED("Dazzle Blurred", "Soft luminous ambient artwork mesh"),
    ;

    companion object {
        fun fromStoredName(raw: String?): PlayerBackgroundStyle =
            entries.firstOrNull { it.name == raw } ?: DEFAULT
    }
}

enum class PlayerBackdropStyle(val title: String, val subtitle: String) {
    CIDER("Fluid", "Reactive fluid artwork mesh"),
    DIFFUSE("Diffuse", "Calm blurred album bloom"),
    ;

    companion object {
        fun fromStoredName(raw: String?): PlayerBackdropStyle =
            entries.firstOrNull { it.name == raw } ?: CIDER
    }
}

enum class DisplayRefreshRateTarget(
    val title: String,
    val targetHz: Int,
) {
    AUTO("Auto", 0),
    HZ_30("30 Hz", 30),
    HZ_60("60 Hz", 60),
    HZ_90("90 Hz", 90),
    HZ_120("120 Hz", 120),
    HZ_144("144 Hz", 144),
    HZ_165("165 Hz", 165),
    HZ_185("185 Hz", 185),
    ;

    companion object {
        fun fromStoredName(raw: String?): DisplayRefreshRateTarget =
            entries.firstOrNull { it.name == raw } ?: AUTO
    }
}

/** How Dazzle shows its cover: a card of its own, or melting into the background. */
enum class DazzleArtworkStyle(val title: String) {
    SQUARE("Square"),
    FLOW("Flow"),
}

@Serializable
data class AppleMusicPlayerConfig(
    val artworkStyle: DazzleArtworkStyle = DazzleArtworkStyle.SQUARE,
    val blurDissolveHeightFraction: Float = 0.28f,
    val ambientWashIntensity: Float = 0.85f,
    val showLosslessBadge: Boolean = true,
    val showQuickVolumeSlider: Boolean = true,
    val artworkTopFraction: Float = 0.56f,
    val uiSoundsEnabled: Boolean = true,
) {
    fun clamped(): AppleMusicPlayerConfig = copy(
        blurDissolveHeightFraction = blurDissolveHeightFraction.coerceIn(0.14f, 0.45f),
        ambientWashIntensity = ambientWashIntensity.coerceIn(0.25f, 1.0f),
        artworkTopFraction = artworkTopFraction.coerceIn(0.42f, 0.68f),
    )
}

@Serializable
data class VinylPlayerConfig(
    val uiSize: Float = 0.75f,
    val uiScale: Float = 1.0f,
    val artworkOpacity: Float = 1.0f,
    val fullDiscArtwork: Boolean = false,
    val disableTonearmSeekbar: Boolean = false,
    val showStrobeTicks: Boolean = false,
    val platterRpm: Float = 33.3f,
    val grooveSheenIntensity: Float = 1.0f,
    val enableMotorBacklash: Boolean = true,
    val uiSoundsEnabled: Boolean = true,
    val deckVariation: VinylDeckVariation = VinylDeckVariation.STANDARD,
    val edgeDiscMaterial: VinylEdgeDiscMaterial = VinylEdgeDiscMaterial.FROSTED_CLEAR,
    val colorMode: VinylColorMode = VinylColorMode.BLACK,
    val customVinylColorArgb: Long = 0xFFE05A6DL,
    val recordFinish: VinylRecordFinish = VinylRecordFinish.PLAIN,
    val translucentMatchesArtwork: Boolean = true,
    val tonearmFinish: VinylTonearmFinish = VinylTonearmFinish.BRUSHED_SILVER,
    val tonearmStyle: VinylTonearmStyle = VinylTonearmStyle.STYLE_1_FULL_PLATTER,
) {
    fun clamped(): VinylPlayerConfig = copy(
        uiSize = uiSize.coerceIn(0.50f, 1.0f),
        uiScale = uiScale.coerceIn(0.70f, 1.15f),
        artworkOpacity = artworkOpacity.coerceIn(0.10f, 1.0f),
        platterRpm = platterRpm.coerceIn(33.3f, 45.0f),
        grooveSheenIntensity = grooveSheenIntensity.coerceIn(0f, 1.6f),
    )
}

enum class VisualizerBlurEffect(val title: String) {
    GAUSSIAN("Soft Gaussian"),
    DARK_VIGNETTE("Cinema Vignette"),
    RADIAL_FOCUS("Radial Spotlight"),
    NEON_TINT("Neon Wash"),
    FROSTED_GLASS("Frosted Glass"),
}

@Serializable
enum class DazuDifficultyTier(
    val title: String,
    val ar: Float,
    val cs: Float,
    val od: Float,
    val hp: Float,
    val densityScale: Float,
    val maxSubdivision: Int,
    val burstCap: Int,
    val sliderBias: Float,
) {
    EASY("Easy", ar = 4.0f, cs = 3.0f, od = 3.0f, hp = 2.0f, densityScale = 0.55f, maxSubdivision = 1, burstCap = 0, sliderBias = 0.70f),
    NORMAL("Normal", ar = 5.8f, cs = 3.6f, od = 4.5f, hp = 3.0f, densityScale = 0.75f, maxSubdivision = 2, burstCap = 0, sliderBias = 0.52f),
    HARD("Hard", ar = 7.6f, cs = 4.0f, od = 6.5f, hp = 4.0f, densityScale = 0.95f, maxSubdivision = 4, burstCap = 3, sliderBias = 0.36f),
    INSANE("Insane", ar = 9.0f, cs = 4.1f, od = 8.0f, hp = 5.0f, densityScale = 1.20f, maxSubdivision = 4, burstCap = 7, sliderBias = 0.24f),
    EXPERT("Expert", ar = 9.6f, cs = 4.4f, od = 9.0f, hp = 6.0f, densityScale = 1.48f, maxSubdivision = 6, burstCap = 16, sliderBias = 0.15f),
    EXPERT_PLUS("Expert+", ar = 10.6f, cs = 4.6f, od = 9.8f, hp = 7.0f, densityScale = 1.85f, maxSubdivision = 6, burstCap = 999, sliderBias = 0.08f);

    fun next(): DazuDifficultyTier {
        val list = entries
        return list[(ordinal + 1) % list.size]
    }
}

@Serializable
enum class DazuProficiencyPreset(
    val title: String,
    val shortLabel: String,
    val sigmaAimR: Float,
    val maxOffsetR: Float,
    val overshootProb: Float,
    val overshootMagR: Float,
    val driftAmpPx: Float,
    val tremorAmpPx: Float,
    val spinnerRpm: Float,
    val spinnerRadiusPx: Float,
    val spinnerEccentricity: Float,
    val undershootProb: Float = 0f,
    val missProb: Float = 0f,
    val lateTimingBiasMs: Float = 0f,
) {
    BEGINNER(
        title = "Beginner",
        shortLabel = "Beginner",
        sigmaAimR = 0.72f,
        maxOffsetR = 1.65f,
        overshootProb = 0.42f,
        overshootMagR = 0.92f,
        driftAmpPx = 8.0f,
        tremorAmpPx = 3.2f,
        spinnerRpm = 225f,
        spinnerRadiusPx = 68f,
        spinnerEccentricity = 0.36f,
        undershootProb = 0.34f,
        missProb = 0.22f,
        lateTimingBiasMs = 52f,
    ),
    AVERAGE(
        title = "Average",
        shortLabel = "Average",
        sigmaAimR = 0.42f,
        maxOffsetR = 1.25f,
        overshootProb = 0.28f,
        overshootMagR = 0.54f,
        driftAmpPx = 3.6f,
        tremorAmpPx = 1.6f,
        spinnerRpm = 315f,
        spinnerRadiusPx = 48f,
        spinnerEccentricity = 0.20f,
        undershootProb = 0.24f,
        missProb = 0.08f,
        lateTimingBiasMs = 28f,
    ),
    PRO(
        title = "Advanced",
        shortLabel = "Advanced",
        sigmaAimR = 0.11f,
        maxOffsetR = 0.55f,
        overshootProb = 0.08f,
        overshootMagR = 0.18f,
        driftAmpPx = 0.9f,
        tremorAmpPx = 0.42f,
        spinnerRpm = 425f,
        spinnerRadiusPx = 32f,
        spinnerEccentricity = 0.08f,
        undershootProb = 0.07f,
        missProb = 0.02f,
        lateTimingBiasMs = 14f,
    ),
    PERFECT_SS_HUMAN(
        title = "Pro",
        shortLabel = "Pro",
        sigmaAimR = 0.07f,
        maxOffsetR = 0.42f,
        overshootProb = 0.03f,
        overshootMagR = 0.09f,
        driftAmpPx = 0.55f,
        tremorAmpPx = 0.22f,
        spinnerRpm = 445f,
        spinnerRadiusPx = 28f,
        spinnerEccentricity = 0.04f,
        undershootProb = 0.02f,
        missProb = 0f,
        lateTimingBiasMs = 9f,
    ),
    PERFECT_SS_DANSER(
        title = "Danser",
        shortLabel = "Danser",
        sigmaAimR = 0f,
        maxOffsetR = 0f,
        overshootProb = 0f,
        overshootMagR = 0f,
        driftAmpPx = 0f,
        tremorAmpPx = 0f,
        spinnerRpm = 477f,
        spinnerRadiusPx = 44f,
        spinnerEccentricity = 0f,
    ),
    PERFECT_SS_DACKER(
        title = "Dacker",
        shortLabel = "Dacker",
        sigmaAimR = 0f,
        maxOffsetR = 0f,
        overshootProb = 0f,
        overshootMagR = 0f,
        driftAmpPx = 0f,
        tremorAmpPx = 0f,
        spinnerRpm = 477f,
        spinnerRadiusPx = 36f,
        spinnerEccentricity = 0f,
    );

    fun next(): DazuProficiencyPreset {
        val list = entries
        return list[(ordinal + 1) % list.size]
    }
}

@Serializable
enum class DazuSkin(val title: String) {
    DEFAULT("Default"),
    LUMINOUS("Luminous"),
}

@Serializable
enum class DazuFeedbackSoundMode(val label: String) {
    OFF("Off"),
    BOTH("Both"),
    HIT_ONLY("Hit"),
    MISS_ONLY("Miss"),
}

@Serializable
data class DazuVisualizerConfig(
    val autoBlurOnSongStart: Boolean = true,
    val blurStrengthDp: Float = 16f,
    val blurEffect: VisualizerBlurEffect = VisualizerBlurEffect.DARK_VIGNETTE,
    val backgroundDimAlpha: Float = 0.42f,
    val interactiveMode: Boolean = false,
    val fullscreenPlayable: Boolean = false,
    val hpDrainEnabled: Boolean = false,
    val failEnabled: Boolean = false,
    val hitSoundsEnabled: Boolean = false,
    val hitSoundVolume: Float = 0.35f,
    val soundMode: DazuFeedbackSoundMode = if (hitSoundsEnabled) DazuFeedbackSoundMode.BOTH else DazuFeedbackSoundMode.OFF,
    val skin: DazuSkin = DazuSkin.DEFAULT,
    val difficultyTier: DazuDifficultyTier = DazuDifficultyTier.HARD,
    val proficiencyPreset: DazuProficiencyPreset = DazuProficiencyPreset.PERFECT_SS_HUMAN,
    val approachSpeed: Float = 1.0f,
    val beatDensity: Float = 0.85f,
    val circleScale: Float = 1.0f,
    val showCursorTrail: Boolean = true,
    val showComboHud: Boolean = true,
    val uiSoundsEnabled: Boolean = false,
    val visualOffsetMs: Int = 0,
) {
    fun clamped(): DazuVisualizerConfig = copy(
        blurStrengthDp = blurStrengthDp.coerceIn(0f, 32f),
        backgroundDimAlpha = backgroundDimAlpha.coerceIn(0.05f, 0.85f),
        approachSpeed = approachSpeed.coerceIn(0.6f, 1.6f),
        beatDensity = beatDensity.coerceIn(0.4f, 1.5f),
        circleScale = circleScale.coerceIn(0.70f, 1.35f),
        visualOffsetMs = visualOffsetMs.coerceIn(-150, 150),
        hitSoundVolume = hitSoundVolume.coerceIn(0f, 1f),
    )
}

@Serializable
data class DazhuVisualizerConfig(
    val autoBlurOnSongStart: Boolean = true,
    val blurStrengthDp: Float = 14f,
    val blurEffect: VisualizerBlurEffect = VisualizerBlurEffect.NEON_TINT,
    val backgroundDimAlpha: Float = 0.40f,
    val interactiveMode: Boolean = false,
    val scrollSpeed: Float = 1.0f,
    val obstacleDensity: Float = 0.85f,
    val showGroundPulse: Boolean = true,
    val enableModePortals: Boolean = true,
    val showProgressBar: Boolean = true,
    val neonGlowIntensity: Float = 1.0f,
    val uiSoundsEnabled: Boolean = false,
) {
    fun clamped(): DazhuVisualizerConfig = copy(
        blurStrengthDp = blurStrengthDp.coerceIn(0f, 32f),
        backgroundDimAlpha = backgroundDimAlpha.coerceIn(0.05f, 0.85f),
        scrollSpeed = scrollSpeed.coerceIn(0.65f, 1.65f),
        obstacleDensity = obstacleDensity.coerceIn(0.4f, 1.5f),
        neonGlowIntensity = neonGlowIntensity.coerceIn(0.25f, 1.60f),
    )
}

@Serializable
data class CdPlayerConfig(
    val uiSize: Float = 0.75f,
    val uiScale: Float = 1.0f,
    val artworkOpacity: Float = 1.0f,
    val fullDiscArtwork: Boolean = false,
    val showLaserBeam: Boolean = true,
    val rainbowSheenIntensity: Float = 1.0f,
    val showDiscmanKeys: Boolean = true,
    val lidTintAlpha: Float = 0.22f,
    /** The deck CD Player returns to after another player. */
    val tray: Boolean = false,
    val enableMotorBacklash: Boolean = true,
    val uiSoundsEnabled: Boolean = true,
) {
    fun clamped(): CdPlayerConfig = copy(
        uiSize = uiSize.coerceIn(0.50f, 1.0f),
        uiScale = uiScale.coerceIn(0.70f, 1.15f),
        artworkOpacity = artworkOpacity.coerceIn(0.10f, 1.0f),
        rainbowSheenIntensity = rainbowSheenIntensity.coerceIn(0f, 1.6f),
        lidTintAlpha = lidTintAlpha.coerceIn(0.06f, 0.55f),
    )
}

@Serializable
data class CdTrayPlayerConfig(
    val uiSize: Float = 0.75f,
    val uiScale: Float = 1.0f,
    val artworkOpacity: Float = 1.0f,
    val fullDiscArtwork: Boolean = false,
    val showLaserBeam: Boolean = true,
    val rainbowSheenIntensity: Float = 1.0f,
    val autoPanOnTrayOpen: Boolean = true,
    val showDeckKeys: Boolean = true,
    val glassTintAlpha: Float = 0.18f,
    val uiSoundsEnabled: Boolean = true,
) {
    fun clamped(): CdTrayPlayerConfig = copy(
        uiSize = uiSize.coerceIn(0.50f, 1.0f),
        uiScale = uiScale.coerceIn(0.70f, 1.15f),
        artworkOpacity = artworkOpacity.coerceIn(0.10f, 1.0f),
        rainbowSheenIntensity = rainbowSheenIntensity.coerceIn(0f, 1.6f),
        glassTintAlpha = glassTintAlpha.coerceIn(0.06f, 0.50f),
    )
}

/**
 * All available actions that can be placed in the Player UI swipeable dock (XmbSwipingDock).
 * Any action NOT placed in the active dock automatically appears in the long-press Title/Artist "More" menu.
 */
enum class PlayerDockAction(
    val id: String,
    val label: String,
) {
    INFO("info", "Info"),
    PIPELINE("pipeline", "Pipeline"),
    OUTPUT("output", "Output"),
    LYRICS("lyrics", "Lyrics"),
    EQUALIZER("equalizer", "Equalizer"),
    QUEUE("queue", "Queue"),
    LIKE("like", "Like"),
    ADD_TO_PLAYLIST("add_to_playlist", "Playlist"),
    SHARE("share", "Share"),
    START_RADIO("start_radio", "Radio"),
    GO_TO_ARTIST("go_to_artist", "Artist"),
    GO_TO_ALBUM("go_to_album", "Album"),
    PLAY_NEXT_QUEUE("play_next_queue", "Up Next"),
    OPEN_FILE("open_file", "Open File"),
    SLEEP_TIMER("sleep_timer", "Sleep"),
    PLAYBACK_MODE("playback_mode", "Mode"),
    SMART_DJ("smart_dj", "Smart DJ"),
    DAC_PROBE("dac_probe", "DAC Probe"),
    MIXXIT("mixxit", "MixxIt!"),
    SOUND_PROFILE("sound_profile", "Sound Profile"),
    LYRICS_STYLE("lyrics_style", "Lyrics Style"),
    QUICK_ADD("quick_add", "Quick Add"),
    METADATA_EDITOR("metadata_editor", "Metadata Editor"),
    DAC_IT("dac_it", "Dac It"),
    TRIP_PLAYLIST("trip_playlist", "Rive"),
    AB_COMPARE("ab_compare", "A/B"),
    PREDAZZ("predazz", "PreDazz"),
    SPEED_PITCH("speed_pitch", "Speed & Pitch"),
    SETTINGS("settings", "Settings"),
    VIDEO("video", "Video"),
    ;

    companion object {
        val DEFAULT_IDS: List<String> = listOf(
            LYRICS.id, QUEUE.id, LIKE.id, ADD_TO_PLAYLIST.id,
            EQUALIZER.id, OUTPUT.id, PIPELINE.id, INFO.id,
        )

        fun byId(id: String): PlayerDockAction? = entries.firstOrNull { it.id == id }

        fun normalizeDockIds(raw: List<String>): List<String> {
            val valid = raw.mapNotNull { byId(it)?.id }.distinct()
            return valid.ifEmpty { DEFAULT_IDS }
        }

        fun complementaryMoreActions(activeDockIds: List<String>): List<PlayerDockAction> {
            val active = normalizeDockIds(activeDockIds).toSet()
            return entries.filter { it.id !in active }
        }
    }
}

