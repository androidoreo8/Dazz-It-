package app.dazzit.player.core

import app.dazzit.player.core.dsp.FrPoint
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.SquigAutoEq
import app.dazzit.player.core.dsp.SquigAutoEqParams
import app.dazzit.player.core.dsp.SquigFrCurve
import app.dazzit.player.core.dsp.SquigLinkCrawler
import app.dazzit.player.core.dsp.SquigPhoneEntry
import app.dazzit.player.core.dsp.SquigReviewerSite
import java.util.Locale
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln

/**
 * State for Earmagination ("make your IEM/headphone sound like another").
 *
 * Architectural invariant: [requiresBitPerfectWarning] only signals that DSP will alter audio;
 * `rust-core/src/fidelity.rs` remains the sole authority for `OutputStatus`.
 */
data class EarmaginationState(
    val enabled: Boolean = false,
    val sourceModel: SquigPhoneEntry? = null,
    val targetModel: SquigPhoneEntry? = null,
    val reviewerDatabase: SquigReviewerSite? = null,
    val preampDb: Float = 0f,
    val bands: List<PeqBand> = emptyList(),
    val requiresBitPerfectWarning: Boolean = false,
    val deltaCurve: List<FrPoint> = emptyList(),
) {
    fun toPeqPreset(): PeqPreset {
        val label = if (sourceModel != null && targetModel != null) {
            "Earmagination: ${sourceModel.displayLabel} → ${targetModel.displayLabel}"
        } else {
            "Earmagination"
        }
        return PeqPreset(name = label, preampDb = preampDb, bands = bands)
    }
}

/**
 * Reuses [SquigLinkCrawler], [SquigAutoEq], and [PeqEngine] to compare two IEMs/headphones
 * strictly within the same reviewer database, compute the delta curve (Target minus Source),
 * solve Auto-PEQ bands, and derive clipping-safe negative preamp headroom.
 */
object EarmaginationEngine {
    const val DEFAULT_SAMPLE_RATE: Int = 48_000
    const val DEFAULT_DELTA_MIN_FREQ_HZ: Float = 20f
    const val DEFAULT_DELTA_MAX_FREQ_HZ: Float = 20_000f
    const val DEFAULT_DELTA_STEPS: Int = 96

    fun databaseKey(site: SquigReviewerSite): String {
        val base = site.baseUrl.trim().trimEnd('/').lowercase(Locale.US)
        val path = site.dataPath.trim().trim('/').lowercase(Locale.US)
        return "$base/$path"
    }

    fun isSameDatabase(first: SquigReviewerSite, second: SquigReviewerSite): Boolean =
        databaseKey(first) == databaseKey(second)

    fun isCompatiblePair(sourceModel: SquigPhoneEntry, targetModel: SquigPhoneEntry): Boolean =
        isSameDatabase(sourceModel.site, targetModel.site)

    fun sortReviewersAlphabetically(sites: List<SquigReviewerSite>): List<SquigReviewerSite> =
        sites
            .distinctBy(::databaseKey)
            .sortedWith(
                compareBy(
                    { it.displayName.lowercase(Locale.US) },
                    { it.subdomain.lowercase(Locale.US) },
                    { databaseKey(it) },
                ),
            )

    fun filterModelsForDatabase(
        reviewerDatabase: SquigReviewerSite,
        entries: List<SquigPhoneEntry>,
        query: String = "",
    ): List<SquigPhoneEntry> {
        val tokens = query.lowercase(Locale.US)
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        return entries
            .asSequence()
            .filter { isSameDatabase(it.site, reviewerDatabase) }
            .filter { entry ->
                tokens.isEmpty() || entry.displayLabel.lowercase(Locale.US).let { label ->
                    tokens.all { it in label }
                }
            }
            .sortedWith(
                compareBy(
                    { it.displayLabel.lowercase(Locale.US) },
                    { it.uniqueId },
                ),
            )
            .toList()
    }

    fun validatePair(
        sourceModel: SquigPhoneEntry,
        targetModel: SquigPhoneEntry,
        expectedDatabase: SquigReviewerSite? = null,
    ) {
        require(isCompatiblePair(sourceModel, targetModel)) {
            "Source (${sourceModel.site.displayName}) and target (${targetModel.site.displayName}) must come from the same reviewer database."
        }
        if (expectedDatabase != null) {
            require(isSameDatabase(sourceModel.site, expectedDatabase)) {
                "Selected models must match the locked reviewer database (${expectedDatabase.displayName})."
            }
        }
    }

    fun selectDatabase(
        state: EarmaginationState,
        reviewerDatabase: SquigReviewerSite,
    ): EarmaginationState {
        if (state.reviewerDatabase != null && isSameDatabase(state.reviewerDatabase, reviewerDatabase)) {
            return state
        }
        return state.copy(
            sourceModel = null,
            targetModel = null,
            reviewerDatabase = reviewerDatabase,
            preampDb = 0f,
            bands = emptyList(),
            requiresBitPerfectWarning = false,
            deltaCurve = emptyList(),
        )
    }

    fun selectSourceModel(
        state: EarmaginationState,
        sourceModel: SquigPhoneEntry,
    ): EarmaginationState {
        val lockedDb = state.reviewerDatabase
        if (lockedDb != null) {
            require(isSameDatabase(lockedDb, sourceModel.site)) {
                "Source model (${sourceModel.site.displayName}) does not match locked database (${lockedDb.displayName})."
            }
        }
        state.targetModel?.let { validatePair(sourceModel, it, lockedDb) }
        val changed = state.sourceModel?.uniqueId != sourceModel.uniqueId
        val nextBands = if (changed) emptyList() else state.bands
        val nextDelta = if (changed) emptyList() else state.deltaCurve
        val nextPreamp = if (changed) 0f else state.preampDb
        return state.copy(
            sourceModel = sourceModel,
            reviewerDatabase = lockedDb ?: sourceModel.site,
            preampDb = nextPreamp,
            bands = nextBands,
            deltaCurve = nextDelta,
            requiresBitPerfectWarning = requiresBitPerfectWarning(state.enabled, nextPreamp, nextBands),
        )
    }

    fun selectTargetModel(
        state: EarmaginationState,
        targetModel: SquigPhoneEntry,
    ): EarmaginationState {
        val lockedDb = state.reviewerDatabase
        if (lockedDb != null) {
            require(isSameDatabase(lockedDb, targetModel.site)) {
                "Target model (${targetModel.site.displayName}) does not match locked database (${lockedDb.displayName})."
            }
        }
        state.sourceModel?.let { validatePair(it, targetModel, lockedDb) }
        val changed = state.targetModel?.uniqueId != targetModel.uniqueId
        val nextBands = if (changed) emptyList() else state.bands
        val nextDelta = if (changed) emptyList() else state.deltaCurve
        val nextPreamp = if (changed) 0f else state.preampDb
        return state.copy(
            targetModel = targetModel,
            reviewerDatabase = lockedDb ?: targetModel.site,
            preampDb = nextPreamp,
            bands = nextBands,
            deltaCurve = nextDelta,
            requiresBitPerfectWarning = requiresBitPerfectWarning(state.enabled, nextPreamp, nextBands),
        )
    }

    fun setEnabled(state: EarmaginationState, enabled: Boolean): EarmaginationState =
        state.copy(
            enabled = enabled,
            requiresBitPerfectWarning = requiresBitPerfectWarning(enabled, state.preampDb, state.bands),
        )

    fun withPreamp(state: EarmaginationState, preampDb: Float): EarmaginationState {
        val clamped = clampManualPreamp(preampDb)
        return state.copy(
            preampDb = clamped,
            requiresBitPerfectWarning = requiresBitPerfectWarning(state.enabled, clamped, state.bands),
        )
    }

    fun resetAutoPreamp(
        state: EarmaginationState,
        sampleRate: Int = DEFAULT_SAMPLE_RATE,
    ): EarmaginationState = withPreamp(state, computeAutoPreampDb(state.bands, sampleRate))

    fun requiresBitPerfectWarning(
        enabled: Boolean,
        preampDb: Float,
        bands: List<PeqBand>,
    ): Boolean = enabled && PeqEngine.changesAudio(PeqPreset("Earmagination", preampDb, bands))

    /**
     * Evaluates `target(f) - source(f)` across a logarithmic frequency grid using [SquigAutoEq.interpolateDb].
     */
    fun computeDeltaCurve(
        sourceCurve: SquigFrCurve,
        targetCurve: SquigFrCurve,
        minFreqHz: Float = DEFAULT_DELTA_MIN_FREQ_HZ,
        maxFreqHz: Float = DEFAULT_DELTA_MAX_FREQ_HZ,
        steps: Int = DEFAULT_DELTA_STEPS,
    ): List<FrPoint> {
        require(steps >= 1) { "steps must be at least 1" }
        require(minFreqHz.isFinite() && maxFreqHz.isFinite() && minFreqHz > 0f && maxFreqHz > minFreqHz) {
            "Invalid frequency range: $minFreqHz..$maxFreqHz"
        }
        if (sourceCurve.points.isEmpty() || targetCurve.points.isEmpty()) return emptyList()
        val lo = ln(minFreqHz.toDouble())
        val hi = ln(maxFreqHz.toDouble())
        return (0..steps).map { idx ->
            val t = idx.toDouble() / steps.toDouble()
            val freq = exp(lo + (hi - lo) * t).toFloat()
            val targetDb = SquigAutoEq.interpolateDb(targetCurve.points, freq)
            val sourceDb = SquigAutoEq.interpolateDb(sourceCurve.points, freq)
            FrPoint(freqHz = freq, db = targetDb - sourceDb)
        }
    }

    /**
     * Computes a clipping-safe negative preamp rounded down to 0.1 dB (never positive).
     */
    fun computeAutoPreampDb(
        bands: List<PeqBand>,
        sampleRate: Int = DEFAULT_SAMPLE_RATE,
    ): Float {
        if (bands.isEmpty()) return 0f
        val raw = PeqEngine.recommendedPreampDb(PeqPreset("Earmagination", 0f, bands), sampleRate)
        if (!raw.isFinite()) return 0f
        val clamped = raw.coerceIn(-PeqEngine.MAX_UI_GAIN_DB, 0f).toDouble()
        val floored = (floor((clamped + 1e-6) * 10.0) / 10.0).toFloat()
        return if (floored == 0f) 0f else floored
    }

    /**
     * Computes delta response, Auto-PEQ bands, safe auto-preamp headroom, and bit-perfect warning
     * from two curves guaranteed to share the same reviewer database.
     */
    fun computeFromCurves(
        sourceModel: SquigPhoneEntry,
        targetModel: SquigPhoneEntry,
        sourceCurve: SquigFrCurve,
        targetCurve: SquigFrCurve,
        params: SquigAutoEqParams = SquigAutoEqParams.squigDefaults(),
        sampleRate: Int = DEFAULT_SAMPLE_RATE,
        enabled: Boolean = true,
        preampOverrideDb: Float? = null,
        deltaSteps: Int = DEFAULT_DELTA_STEPS,
    ): EarmaginationState {
        validatePair(sourceModel, targetModel)
        val deltaCurve = computeDeltaCurve(sourceCurve, targetCurve, steps = deltaSteps)
        val preset = SquigAutoEq.solveAutoEq(
            measurement = sourceCurve,
            target = targetCurve,
            params = params,
            sampleRate = sampleRate,
        )
        val preampDb = when {
            preampOverrideDb != null -> clampManualPreamp(preampOverrideDb)
            params.autoNegativePreamp -> computeAutoPreampDb(preset.bands, sampleRate)
            else -> 0f
        }
        return EarmaginationState(
            enabled = enabled,
            sourceModel = sourceModel,
            targetModel = targetModel,
            reviewerDatabase = sourceModel.site,
            preampDb = preampDb,
            bands = preset.bands,
            requiresBitPerfectWarning = requiresBitPerfectWarning(enabled, preampDb, preset.bands),
            deltaCurve = deltaCurve,
        )
    }

    suspend fun loadSortedReviewers(
        customSubdomains: List<String> = emptyList(),
        forceRefresh: Boolean = false,
    ): List<SquigReviewerSite> =
        sortReviewersAlphabetically(
            SquigLinkCrawler.discoverAllSites(
                customSubdomains = customSubdomains,
                forceRefresh = forceRefresh,
            ),
        )

    suspend fun loadModelsForDatabase(
        reviewerDatabase: SquigReviewerSite,
        forceRefresh: Boolean = false,
    ): List<SquigPhoneEntry> =
        filterModelsForDatabase(
            reviewerDatabase = reviewerDatabase,
            entries = SquigLinkCrawler.fetchSitePhoneBook(
                site = reviewerDatabase,
                forceRefresh = forceRefresh,
            ),
        )

    suspend fun computeFromEntries(
        sourceModel: SquigPhoneEntry,
        targetModel: SquigPhoneEntry,
        params: SquigAutoEqParams = SquigAutoEqParams.squigDefaults(),
        sampleRate: Int = DEFAULT_SAMPLE_RATE,
        enabled: Boolean = true,
        fetchCurve: suspend (SquigPhoneEntry) -> SquigFrCurve? = SquigLinkCrawler::fetchMeasurementCurve,
    ): EarmaginationState {
        validatePair(sourceModel, targetModel)
        val sourceCurve = fetchCurve(sourceModel)
            ?: error("Could not load measurement curve for ${sourceModel.displayLabel}.")
        val targetCurve = fetchCurve(targetModel)
            ?: error("Could not load measurement curve for ${targetModel.displayLabel}.")
        return computeFromCurves(
            sourceModel = sourceModel,
            targetModel = targetModel,
            sourceCurve = sourceCurve,
            targetCurve = targetCurve,
            params = params,
            sampleRate = sampleRate,
            enabled = enabled,
        )
    }

    private fun clampManualPreamp(preampDb: Float): Float {
        if (!preampDb.isFinite()) return 0f
        val clamped = preampDb.coerceIn(-PeqEngine.MAX_UI_GAIN_DB, PeqEngine.MAX_UI_GAIN_DB)
        return if (clamped == 0f) 0f else clamped
    }
}
