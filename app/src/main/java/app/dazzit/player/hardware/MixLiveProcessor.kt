package app.dazzit.player.hardware

import app.dazzit.player.core.AutomixDeckFilter
import app.dazzit.player.core.AutomixEchoTail
import app.dazzit.player.core.AutomixStatus
import app.dazzit.player.core.AutomixVocalDucker
import app.dazzit.player.core.VocalStemPreRenderer.CachedOutroStem
import app.dazzit.player.core.TrackMixProfile
import app.dazzit.player.core.allowsGradualIntro
import app.dazzit.player.core.matchingBpm
import app.dazzit.player.core.resolveAutomixPhaseLabel
import app.dazzit.player.data.DixxitMixConfig
import app.dazzit.player.data.DixxitPreset
import app.dazzit.player.data.DixxitTempoMode
import uniffi.dazzit_core.MixEnvelope
import kotlin.math.abs

/** Immutable snapshot for one queue pair. No queue or storage access in the render path. */
data class MixPlan(
    val config: DixxitMixConfig,
    val keyFrom: String?,
    val keyTo: String?,
    val loudnessGain: Float,
    val light: Boolean,
    val verifiedEnd: Boolean,
)

internal fun planTransition(
    idA: String, idB: String, lengthA: Long, lengthB: Long, a: TrackMixProfile?, b: TrackMixProfile?,
    style: DixxitPreset, saved: DixxitMixConfig?, light: Boolean, auto: Boolean, skipSilence: Boolean,
): DixxitMixConfig {
    val bpmA = a?.bpm ?: saved?.song1Bpm ?: 120f
    val bpmB = b?.bpm ?: saved?.song2Bpm ?: 120f
    val duration = lengthA.coerceAtLeast(1000L)
    val original = DixxitTempoMode.ORIGINAL
    if (saved?.preset == DixxitPreset.CUSTOM) {
        return saved.copy(song1DurationMs = duration, song2DurationMs = lengthB, song1Bpm = bpmA,
            song2Bpm = bpmB, tempoMode = if (light) original else saved.tempoMode).sanitized()
    }
    val end = saved?.mixEndMs ?: a?.trimEndMs?.takeIf { skipSilence && it in 5000L..duration } ?: duration
    val window = when (style) {
        DixxitPreset.CLEAN_HANDOFF -> 300L
        DixxitPreset.ENERGY_LIFT -> 1800L
        DixxitPreset.VOCAL_POCKET, DixxitPreset.ECHO_DROP -> 4200L
        DixxitPreset.TAIL_GLIDE -> 5500L
        DixxitPreset.HARMONIC_BLEND -> 12000L
        else -> 8500L
    }
    val raw = end - minOf(window, end / 4)
    val gradual = b.allowsGradualIntro() && style in gradualStyles
    val matched = matchingBpm(bpmA, bpmB)
    val close = gradual && a != null && b != null && minOf(a.bpmConfidence, b.bpmConfidence) >= 0.25f &&
        abs(bpmA / matched - 1f) <= 0.09f
    val start = saved?.mixStartMs ?: if (close && end >= 5000L) {
        try {
            uniffi.dazzit_core.automixSnapToPhraseMs(raw.toULong(), end.toULong(), bpmA,
                checkNotNull(a).firstBeatOffsetMs.toULong(), if (bpmA >= 160f) 8u else 4u)
                .toLong()
        } catch (_: LinkageError) {
            raw
        }.coerceIn(0L, end - 1200L)
    } else raw
    val mode = when {
        light || !gradual -> original
        saved != null -> saved.tempoMode
        close -> DixxitTempoMode.LOCK_SONG_1
        else -> original
    }
    val offset = when {
        saved?.gradualIntro == true -> saved.clampedEntryOffsetMs
        close -> beatEntryDelayMs(
            if (mode == original) matched else bpmA, matched, b.firstBeatOffsetMs,
            if (skipSilence) b.trimStartMs else 0L,
        )
        else -> 0L
    }
    return (saved ?: DixxitMixConfig(idA, idB)).copy(
        song1DurationMs = duration, song2DurationMs = lengthB, song1Bpm = bpmA, song2Bpm = bpmB,
        mixStartMs = start, mixEndMs = end, song2EntryOffsetMs = offset,
        tempoMode = mode, autoPicked = auto, matchHalfTime = close,
    ).withPreset(style, gradual).sanitized()
}

private val gradualStyles = setOf(
    DixxitPreset.SMOOTH_BLEND, DixxitPreset.CLUB_BASS_SWAP, DixxitPreset.HARMONIC_BLEND, DixxitPreset.FILTER_RIDE,
)

internal fun bassTrade(progress: Float): Float {
    val t = ((progress - 0.28f) / 0.44f).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal fun managedBufferBytes(rate: Int, channels: Int, width: Int, minimum: Int): Int {
    val stride = channels * width
    val frames = minOf(rate * 190L / 1000, 512L * 1024 / stride)
    return maxOf(minimum * 2, (frames * stride).toInt())
}

/** One instance per prepared transition. Deck B isn't consumed during A's lead-out. */
internal class MixLiveProcessor(val plan: MixPlan, private val commitIncoming: () -> Boolean = { true }) {
    private val a = AutomixDeckFilter()
    private val b = AutomixDeckFilter()
    private val vocal = AutomixVocalDucker()
    private val echo = AutomixEchoTail()
    private val envelope = MixEnvelope(0f, 0f, 1f, 0f, 1f, 0f, false, 1f)
    private var stem: CachedOutroStem? = null
    private var baseline = -1
    private var light = plan.light
    private var lastReport = Long.MIN_VALUE
    private var starved = false
    var started = false
        private set
    var consumed = false
        private set

    fun speed(config: DixxitMixConfig) = if (light) 1f else config.nextStartSpeed

    private fun shed() {
        if (light) return
        light = true
        stem = null
        MixTransitionLog.record(MixTransitionLog.Event.UNDERRUN)
    }

    fun process(
        samples: FloatArray, deck: MixInput, config: DixxitMixConfig, now: Long,
        underruns: Int, bridge: AutomixBridge, stemMix: Boolean = false,
    ): Boolean {
        val channels = deck.outputChannels
        val rate = deck.outputRate
        val frames = samples.size / channels
        if (frames == 0) return false
        if (!started) {
            if (deck.queuedFrames == 0) return false
            started = true
            baseline = underruns
            if (!light && config.preset != DixxitPreset.CUSTOM) stem = bridge.readyStem(config.song1Id)
        }
        if (underruns > baseline) shed()
        val end = now + (frames * 1000L + rate - 1) / rate
        val first = ((config.entryMs - now).coerceAtLeast(0L) * rate / 1000L).coerceAtMost(frames.toLong()).toInt()
        val at = maxOf(config.entryMs, now)
        val tempo = if (light) 1f else config.incomingTempo(config.progressAt(at))
        val incoming = if (first < frames) deck.incoming(frames - first, tempo) else null
        if (incoming == null && first < frames) {
            if (!starved) {
                MixTransitionLog.record(MixTransitionLog.Event.HANDOFF_DELAYED)
                starved = true
                shed()
            }
            return consumed && now >= config.mixEndMs
        }
        // Commit before changing either deck's samples, only once B has actual input.
        if (incoming != null && !consumed && !commitIncoming()) return false
        starved = false
        val p = config.progressAt(end)
        outgoing(samples, config, channels, rate, now, p, stemMix)
        // Split a straddling codec block at the entry frame. Never advance B under a zero envelope.
        if (first > 0) {
            val from = config.outgoingGain(now)
            val to = config.outgoingGain(minOf(end, config.entryMs))
            for (i in 0 until first * channels) {
                samples[i] *= from + (to - from) * ((i / channels + 1f) / first)
            }
        }
        if (incoming != null) {
            if (!consumed) {
                consumed = true
                MixTransitionLog.record(MixTransitionLog.Event.FIRST_MIXED_FRAME)
                if (config.autoPicked) bridge.onStylePlayed(config.preset)
            }
            incomingFilter(incoming, config, channels, rate, p)
            envelope.progress = config.progressAt(at)
            envelope.endProgress = p
            envelope.gainA = config.outgoingGain(at)
            envelope.gainB = config.incomingGain(at)
            envelope.endGainA = config.outgoingGain(end)
            envelope.endGainB = config.incomingGain(end)
            envelope.equalPower = config.gradualIntro && config.clampedEntryOffsetMs == 0L &&
                (config.preset == DixxitPreset.SMOOTH_BLEND || config.preset == DixxitPreset.HARMONIC_BLEND)
            envelope.matchGain = if (config.protectedIntro) 1f else plan.loudnessGain
            deck.blend(samples, first * channels, incoming, envelope)
        }
        if (lastReport == Long.MIN_VALUE || now - lastReport >= 120L) {
            lastReport = now
            bridge.onStatus(AutomixStatus(
                enabled = true, inMix = true, phaseLabel = resolveAutomixPhaseLabel(config.preset, p),
                bpmFrom = config.song1Bpm, bpmTo = config.song2Bpm, keyFrom = plan.keyFrom, keyTo = plan.keyTo,
                progress = p, preset = config.preset, outroCueMs = config.mixStartMs,
                nextSpeed = speed(config), mixLengthMs = config.mixDurationMs,
            ))
        }
        return consumed && end >= config.mixEndMs
    }

    private fun outgoing(
        samples: FloatArray, cfg: DixxitMixConfig, channels: Int, rate: Int, now: Long, p: Float,
        stemMix: Boolean,
    ) {
        val style = cfg.preset
        val wash = style == DixxitPreset.FILTER_RIDE
        val drop = style == DixxitPreset.ECHO_DROP
        val harmonic = style == DixxitPreset.HARMONIC_BLEND
        val pocket = style == DixxitPreset.VOCAL_POCKET
        val curve = 4f * p * (1f - p)
        // A pre-rendered outro would reintroduce parts muted by the listener.
        if (!stemMix && (pocket || harmonic || style == DixxitPreset.SMOOTH_BLEND || style == DixxitPreset.CLUB_BASS_SWAP)) {
            val amount = curve * if (pocket) 0.68f else 0.26f
            val ready = stem
            val start = if (ready == null) 0L else cfg.song1DurationMs - ready.frames * 1000L / ready.sampleRate
            val offset = (now - start) * rate / 1000L
            if (ready != null && channels == 2 && rate == ready.sampleRate &&
                offset >= 0 && offset + samples.size / 2 <= ready.frames
            ) {
                val base = offset.toInt() * 2
                for (i in samples.indices) samples[i] += (ready.samples[base + i] - samples[i]) * amount
            } else {
                vocal.process(samples, samples.size, channels, rate, amount)
            }
        }
        val lows = when {
            style == DixxitPreset.CLUB_BASS_SWAP -> -12f * bassTrade(p)
            harmonic -> -3f * p
            else -> 0f
        }
        val highs = when {
            style == DixxitPreset.ENERGY_LIFT -> -4f * p
            harmonic -> -2f * curve
            drop && light -> 2f * curve
            else -> 0f
        }
        val hp = when {
            wash -> 700f * p * p
            drop && light -> 1400f * p * p
            else -> 0f
        }
        if (lows != 0f || highs != 0f || wash || drop || harmonic || cfg.song1Mutes.anyMuted()) {
            a.process(samples, samples.size, channels, rate, cfg.song1Mutes,
                lpCutoffHz = if (wash) 18000f - p * 15500f else 20000f,
                lowShelfDb = lows, highShelfDb = highs, hpCutoffHz = hp,
                midDb = if (harmonic) -2f * curve else 0f)
        }
        if (drop && !light) echo.process(samples, samples.size, channels, rate, cfg.song1Bpm, 0.58f * curve)
    }

    private fun incomingFilter(samples: FloatArray, cfg: DixxitMixConfig, channels: Int, rate: Int, p: Float) {
        val trade = cfg.gradualIntro && cfg.preset == DixxitPreset.CLUB_BASS_SWAP
        val harmonic = cfg.gradualIntro && cfg.preset == DixxitPreset.HARMONIC_BLEND
        val wash = cfg.gradualIntro && cfg.preset == DixxitPreset.FILTER_RIDE
        if (!trade && !harmonic && !wash && !cfg.song2Mutes.anyMuted()) return
        b.process(samples, samples.size, channels, rate, cfg.song2Mutes,
            lpCutoffHz = if (wash) 9500f + 10500f * p else 20000f,
            lowShelfDb = if (trade) -12f * (1f - bassTrade(p)) else 0f,
            highShelfDb = if (harmonic) 1.5f * (1f - p) else 0f,
            midDb = if (harmonic) -1.5f * (1f - p) else 0f,
            wet = ((1f - p) * 10f).coerceIn(0f, 1f))
    }
}
