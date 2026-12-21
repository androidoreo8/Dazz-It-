package app.dazzit.player.core

import android.content.Context
import app.dazzit.player.data.AddonSourceEntry
import app.dazzit.player.data.AddonSourcesConfig
import app.dazzit.player.ui.LibraryTrack
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Unified quality ladder shared across both local files and priority-ranked addon streams.
 * Higher integer rank = strictly higher audio quality.
 */
enum class AudioQualityTier(val rank: Int, val label: String) {
    LOSSY_LOW(1, "Lossy"),
    LOSSY_HIGH(2, "High Lossy / Opus"),
    CD_LOSSLESS(3, "Lossless"),
    HI_RES_LOSSLESS(4, "Hi-Res"),
    DSD_DXD(5, "DSD / DXD"),
}

/**
 * Candidate higher-quality copy discovered for an active track.
 */
data class QualityUpgradeCandidate(
    val candidateId: String,
    val sourceLabel: String,
    val isLocal: Boolean,
    val track: LibraryTrack?,
    val addonEntry: AddonSourceEntry? = null,
    val streamUrl: String? = null,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val isrc: String? = null,
    val tier: AudioQualityTier,
    val sampleRateHz: Int,
    val bitDepth: Int,
    val addonPriorityIndex: Int = Int.MAX_VALUE,
)

/**
 * Strict Stage-1 identity check outcome (before Stage-2 acoustic waveform alignment).
 */
data class MetadataMatchVerdict(
    val accepted: Boolean,
    val confidence: Float,
    val reason: String,
)

/**
 * Mirror of `rust-core/src/quality_upgrade.rs` `AlignmentVerification` so Android builds
 * without the native `.so` still perform real normalized cross-correlation and loudness matching.
 */
data class WaveformAlignmentResult(
    val verified: Boolean,
    val sampleOffset: Long,
    val offsetMs: Double,
    val confidence: Float,
    val peakMargin: Float,
    val loudnessGainDb: Float,
    val reason: String,
)

@Serializable
data class CachedQualityUpgradeMatch(
    val sourceKey: String,
    val targetId: String,
    val sourceLabel: String,
    val isLocal: Boolean,
    val tierName: String,
    val sampleOffset: Long,
    val loudnessGainDb: Float,
    val cachedAtMs: Long,
    val missed: Boolean = false,
)

/**
 * Persistent match/offset/negative cache so late-arriving upgrades resolve instantaneously
 * on the next play (and unavailable songs aren't spammed).
 */
class QualityUpgradeCacheStore(context: Context) {
    private val file = File(context.filesDir, "quality_upgrade_cache.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val entries = LinkedHashMap<String, CachedQualityUpgradeMatch>()

    init {
        load()
    }

    private fun load() {
        runCatching {
            if (!file.exists()) return
            val decoded = json.decodeFromString<List<CachedQualityUpgradeMatch>>(file.readText())
            entries.clear()
            decoded.forEach { entries[it.sourceKey] = it }
        }
    }

    private fun save() {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(json.encodeToString(entries.values.toList().takeLast(600)))
        }
    }

    @Synchronized
    fun getValid(sourceKey: String, nowMs: Long = System.currentTimeMillis()): CachedQualityUpgradeMatch? {
        val hit = entries[sourceKey] ?: return null
        val ttlMs = if (hit.missed) MISS_TTL_MS else MATCH_TTL_MS
        if (nowMs - hit.cachedAtMs > ttlMs) {
            entries.remove(sourceKey)
            return null
        }
        return hit
    }

    @Synchronized
    fun putMatch(
        sourceKey: String,
        targetId: String,
        sourceLabel: String,
        isLocal: Boolean,
        tier: AudioQualityTier,
        sampleOffset: Long,
        loudnessGainDb: Float,
    ) {
        entries[sourceKey] = CachedQualityUpgradeMatch(
            sourceKey = sourceKey,
            targetId = targetId,
            sourceLabel = sourceLabel,
            isLocal = isLocal,
            tierName = tier.name,
            sampleOffset = sampleOffset,
            loudnessGainDb = loudnessGainDb,
            cachedAtMs = System.currentTimeMillis(),
            missed = false,
        )
        save()
    }

    @Synchronized
    fun putMiss(sourceKey: String) {
        entries[sourceKey] = CachedQualityUpgradeMatch(
            sourceKey = sourceKey,
            targetId = "",
            sourceLabel = "",
            isLocal = false,
            tierName = "",
            sampleOffset = 0L,
            loudnessGainDb = 0f,
            cachedAtMs = System.currentTimeMillis(),
            missed = true,
        )
        save()
    }

    companion object {
        private const val MISS_TTL_MS = 6L * 60L * 60L * 1000L // 6 hours
        private const val MATCH_TTL_MS = 30L * 24L * 60L * 60L * 1000L // 30 days
    }
}

/**
 * Unified discovery, strict identity gating, and waveform alignment coordinator for
 * **Seamless Quality Upgrade** and manual **`Pidazz It!`** across BOTH:
 * - YouTube Music Opus streams
 * - Local lossy or lower-resolution files (MP3, AAC, OGG, Opus, or lower-res lossless)
 *
 * Searches strictly higher-quality **local** copies (`FLAC`, `WAV`, `ALAC`, `DSD`, or higher
 * sample-rate/bit-depth files, excluding the active track itself) **plus** enabled
 * priority-ranked addon streams regardless of crossfade settings.
 *
 * Note: Never emits fidelity status labels — callers must always refresh `OutputFacts`
 * through `rust-core/src/fidelity.rs` after an atomic handover.
 */
object QualityUpgradeCoordinator {
    const val DURATION_TOLERANCE_MS = 2_500L
    const val MIN_WAVEFORM_CONFIDENCE = 0.72f
    private const val MIN_PEAK_MARGIN = 0.08f
    private const val MAX_GAIN_DB = 12f

    private val VERSION_VETO_KEYWORDS = listOf(
        "live",
        "remix",
        "acoustic",
        "instrumental",
        "karaoke",
        "cover",
        "sped up",
        "speed up",
        "slowed",
        "reverb",
        "radio edit",
        "demo",
        "remaster",
        "remastered",
        "vip",
        "tv size",
        "short ver",
        "short version",
    )

    fun classifyQualityTier(track: LibraryTrack): AudioQualityTier {
        val codecLower = track.codec.name.lowercase(Locale.US)
        val isDsd = codecLower.contains("dsf") || codecLower.contains("dff") ||
            codecLower.contains("dsd") || track.format.sampleRate >= 2_822_400
        if (isDsd) return AudioQualityTier.DSD_DXD

        val isLossless = codecLower.contains("flac") || codecLower.contains("wav") ||
            codecLower.contains("alac") || codecLower.contains("aiff") ||
            codecLower.contains("pcm") || codecLower.contains("wv")
        if (isLossless) {
            return if (track.format.bitDepth > 16 || track.format.sampleRate > 48_000) {
                AudioQualityTier.HI_RES_LOSSLESS
            } else {
                AudioQualityTier.CD_LOSSLESS
            }
        }
        return if (track.bitrateKbps >= 128 || codecLower.contains("opus")) {
            AudioQualityTier.LOSSY_HIGH
        } else {
            AudioQualityTier.LOSSY_LOW
        }
    }

    /**
     * Returns true if [candidate] is strictly higher quality than [active] (higher tier,
     * OR same lossless tier with strictly higher bit depth or sample rate).
     */
    fun isStrictlyHigherQuality(active: LibraryTrack, candidateTier: AudioQualityTier, candSr: Int, candBits: Int): Boolean {
        val activeTier = classifyQualityTier(active)
        if (candidateTier.rank > activeTier.rank) return true
        if (candidateTier.rank < activeTier.rank) return false
        if (candidateTier.rank >= AudioQualityTier.CD_LOSSLESS.rank) {
            if (candBits > active.format.bitDepth) return true
            if (candBits == active.format.bitDepth && candSr > active.format.sampleRate) return true
        }
        return false
    }

    fun canonicalize(raw: String): String {
        return raw.lowercase(Locale.US)
            .replace(Regex("\\[[^\\]]*]"), " ")
            .replace(Regex("\\((?:feat\\.?|ft\\.?)[^)]*\\)"), " ")
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun primaryArtist(raw: String): String {
        val split = raw.split(Regex(",|&|\\bfeat\\.?\\b|\\bft\\.?\\b|\\bx\\b", RegexOption.IGNORE_CASE))
        return canonicalize(split.firstOrNull().orEmpty())
    }

    private fun extractVersionFlags(title: String): Set<String> {
        val lower = title.lowercase(Locale.US)
        return VERSION_VETO_KEYWORDS.filter { lower.contains(it) }.toSet()
    }

    /**
     * Stage-1 strict metadata gate preventing wrong-version swaps.
     * Exact ISRC match wins immediately; otherwise requires canonical title match,
     * primary artist match, identical version-veto tags, and `±2.5 s` duration gate.
     */
    fun verifyMetadataIdentity(
        activeTitle: String,
        activeArtist: String,
        activeDurationMs: Long,
        activeIsrc: String? = null,
        candidateTitle: String,
        candidateArtist: String,
        candidateDurationMs: Long,
        candidateIsrc: String? = null,
    ): MetadataMatchVerdict {
        val cleanActiveIsrc = activeIsrc?.trim()?.uppercase(Locale.US).orEmpty()
        val cleanCandIsrc = candidateIsrc?.trim()?.uppercase(Locale.US).orEmpty()
        if (cleanActiveIsrc.length >= 10 && cleanActiveIsrc == cleanCandIsrc) {
            return MetadataMatchVerdict(true, 1.0f, "Exact ISRC match ($cleanActiveIsrc)")
        }

        val activeFlags = extractVersionFlags(activeTitle)
        val candFlags = extractVersionFlags(candidateTitle)
        if (activeFlags != candFlags) {
            val diff = (activeFlags union candFlags) subtract (activeFlags intersect candFlags)
            return MetadataMatchVerdict(
                accepted = false,
                confidence = 0f,
                reason = "Version mismatch veto (${diff.joinToString()})",
            )
        }

        if (activeDurationMs > 0L && candidateDurationMs > 0L) {
            val delta = abs(activeDurationMs - candidateDurationMs)
            if (delta > DURATION_TOLERANCE_MS) {
                return MetadataMatchVerdict(
                    accepted = false,
                    confidence = 0f,
                    reason = "Duration delta ${delta}ms exceeds ±${DURATION_TOLERANCE_MS}ms gate",
                )
            }
        }

        val tA = canonicalize(activeTitle)
        val tB = canonicalize(candidateTitle)
        if (tA.isEmpty() || tA != tB) {
            return MetadataMatchVerdict(false, 0f, "Canonical title mismatch")
        }

        val aA = primaryArtist(activeArtist)
        val aB = primaryArtist(candidateArtist)
        if (aA.isEmpty() || aB.isEmpty() || aA != aB) {
            return MetadataMatchVerdict(false, 0f, "Primary artist mismatch")
        }

        return MetadataMatchVerdict(true, 0.94f, "Strict title, artist, version & duration match")
    }

    /**
     * Find strictly higher-quality verified LOCAL candidates for ANY active track
     * (whether YouTube Music Opus OR a local lossy/lower-resolution file), excluding
     * the active track itself.
     */
    fun findHigherQualityLocalCandidates(
        activeTrack: LibraryTrack,
        libraryTracks: List<LibraryTrack>,
        activeIsrc: String? = null,
    ): List<QualityUpgradeCandidate> {
        return libraryTracks.mapNotNull { candidate ->
            if (candidate.id == activeTrack.id) return@mapNotNull null
            if (candidate.uri != null && activeTrack.uri != null && candidate.uri == activeTrack.uri) {
                return@mapNotNull null
            }
            val tier = classifyQualityTier(candidate)
            if (!isStrictlyHigherQuality(activeTrack, tier, candidate.format.sampleRate, candidate.format.bitDepth)) {
                return@mapNotNull null
            }
            val verdict = verifyMetadataIdentity(
                activeTitle = activeTrack.title,
                activeArtist = activeTrack.artist,
                activeDurationMs = activeTrack.durationMs,
                activeIsrc = activeIsrc,
                candidateTitle = candidate.title,
                candidateArtist = candidate.artist,
                candidateDurationMs = candidate.durationMs,
            )
            if (!verdict.accepted) return@mapNotNull null
            QualityUpgradeCandidate(
                candidateId = candidate.id,
                sourceLabel = "Local ${tier.label}",
                isLocal = true,
                track = candidate,
                title = candidate.title,
                artist = candidate.artist,
                durationMs = candidate.durationMs,
                tier = tier,
                sampleRateHz = candidate.format.sampleRate,
                bitDepth = candidate.format.bitDepth,
                addonPriorityIndex = -1,
            )
        }.sortedWith(
            compareByDescending<QualityUpgradeCandidate> { it.tier.rank }
                .thenByDescending { it.bitDepth }
                .thenByDescending { it.sampleRateHz },
        )
    }

    /**
     * Ordered list of priority-ranked addons eligible for lossless/Hi-Res upgrading.
     */
    fun eligibleAddonsInPriorityOrder(config: AddonSourcesConfig): List<AddonSourceEntry> {
        return config.enabledSourcesInPriorityOrder().filter {
            it.id != AddonSourcesConfig.ID_MUZO_DATA
        }
    }

    /**
     * Stage-2 normalized cross-correlation waveform alignment & loudness matching
     * (pure-Kotlin mirror of `rust-core/src/quality_upgrade.rs`).
     */
    fun verifyAndAlignWaveforms(
        referenceMono: FloatArray,
        candidateMono: FloatArray,
        sampleRate: Int,
        maxLagSamples: Int,
        minConfidence: Float = MIN_WAVEFORM_CONFIDENCE,
    ): WaveformAlignmentResult {
        val sr = sampleRate.coerceAtLeast(1).toDouble()
        val refRms = computeRms(referenceMono)
        val candRms = computeRms(candidateMono)
        if (referenceMono.size < 64 || candidateMono.size < 64 || refRms < 1e-4f || candRms < 1e-4f) {
            return WaveformAlignmentResult(
                verified = false,
                sampleOffset = 0L,
                offsetMs = 0.0,
                confidence = 0f,
                peakMargin = 0f,
                loudnessGainDb = 0f,
                reason = "Insufficient or near-silent audio window.",
            )
        }
        val maxLag = maxLagSamples.coerceAtMost(candidateMono.size / 2)
        val stride = if (maxLag > 2048) (maxLag / 512).coerceAtLeast(1) else 1
        val minOverlap = (referenceMono.size / 2).coerceAtLeast(32)

        fun corrAt(lag: Int): Float {
            val refStart = if (lag < 0) -lag else 0
            val candStart = if (lag > 0) lag else 0
            if (refStart >= referenceMono.size || candStart >= candidateMono.size) return 0f
            val overlap = minOf(referenceMono.size - refStart, candidateMono.size - candStart)
            if (overlap < minOverlap) return 0f
            val step = (overlap / 2048).coerceAtLeast(1)
            var dot = 0.0
            var eRef = 0.0
            var eCand = 0.0
            var i = 0
            while (i < overlap) {
                val r = referenceMono[refStart + i].toDouble()
                val c = candidateMono[candStart + i].toDouble()
                dot += r * c
                eRef += r * r
                eCand += c * c
                i += step
            }
            val denom = sqrt(eRef * eCand)
            return if (denom <= 1e-12) 0f else abs(dot / denom).toFloat()
        }

        var bestLag = 0
        var bestCorr = -1f
        var lag = -maxLag
        while (lag <= maxLag) {
            val c = corrAt(lag)
            if (c > bestCorr) {
                bestCorr = c
                bestLag = lag
            }
            lag += stride
        }
        if (stride > 1) {
            val lo = (bestLag - stride).coerceAtLeast(-maxLag)
            val hi = (bestLag + stride).coerceAtMost(maxLag)
            for (fineLag in lo..hi) {
                val c = corrAt(fineLag)
                if (c > bestCorr) {
                    bestCorr = c
                    bestLag = fineLag
                }
            }
        }

        val guardZone = (sampleRate / 40).coerceAtLeast(16)
        var secondCorr = 0f
        var probe = -maxLag
        while (probe <= maxLag) {
            if (abs(probe - bestLag) > guardZone) {
                val c = corrAt(probe)
                if (c > secondCorr) secondCorr = c
            }
            probe += stride
        }

        val confidence = bestCorr.coerceIn(0f, 1f)
        val peakMargin = (confidence - secondCorr).coerceAtLeast(0f)
        val refStart = if (bestLag < 0) -bestLag else 0
        val candStart = if (bestLag > 0) bestLag else 0
        val overlap = minOf(referenceMono.size - refStart, candidateMono.size - candStart)
        val alignedRefRms = if (overlap >= 32) computeRms(referenceMono, refStart, overlap) else refRms
        val alignedCandRms = if (overlap >= 32) computeRms(candidateMono, candStart, overlap) else candRms
        val gainDb = (toDbfs(alignedRefRms) - toDbfs(alignedCandRms)).coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB)
        val marginOk = peakMargin >= MIN_PEAK_MARGIN || confidence >= 0.92f
        val verified = confidence >= minConfidence && marginOk
        val offsetMs = (bestLag.toDouble() * 1000.0) / sr

        return WaveformAlignmentResult(
            verified = verified,
            sampleOffset = bestLag.toLong(),
            offsetMs = offsetMs,
            confidence = confidence,
            peakMargin = peakMargin,
            loudnessGainDb = gainDb,
            reason = if (verified) {
                String.format(Locale.US, "Verified (%.2f corr, %+.1f dB gain, %.1f ms offset)", confidence, gainDb, offsetMs)
            } else {
                String.format(Locale.US, "Unverified (%.2f corr, %.2f margin)", confidence, peakMargin)
            },
        )
    }

    private fun computeRms(buf: FloatArray, offset: Int = 0, len: Int = buf.size): Float {
        if (len <= 0) return 0f
        var sum = 0.0
        for (i in offset until (offset + len).coerceAtMost(buf.size)) {
            val v = buf[i].toDouble()
            sum += v * v
        }
        return sqrt(sum / len.toDouble()).toFloat()
    }

    private fun toDbfs(amp: Float): Float =
        if (amp <= 1e-6f) -120f else (20.0 * log10(amp.toDouble())).toFloat().coerceAtLeast(-120f)
}
