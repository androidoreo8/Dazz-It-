package app.dazzit.player

import app.dazzit.player.core.*
import app.dazzit.player.core.dsp.*
import app.dazzit.player.dap.Action
import app.dazzit.player.dap.SliderAdjustment
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Test

class SoundDialTest {
    @Test fun responseAndConversions() {
        var worst = 0f
        var peak = 0f
        for (rate in listOf(8000, 16000, 32000, 44100, 48000, 96000, 192000, 768000)) {
            for (intent in SoundIntent.entries) for (strength in listOf(0, 35, 100)) {
                val profile = EasyEqRouteProfile(intent = intent, strength = strength)
                val source = SoundDial.source(profile, rate)
                check(source.isFlat() == (strength == 0))
                source.bands.forEach {
                    check(it.freqHz < rate * .5f)
                    val delta = PeqEngine.responseDb(source, rate, it.freqHz) - source.preampDb
                    val expected = intent.db * strength / 100f * if (it.kind == FilterKind.PEAKING) 1f else .5f
                    check(abs(delta - expected) < .01f)
                }
                for (graphic in listOf(false, true)) {
                    val result = SoundDial.convert(profile, rate, graphic)
                    val copy = result.copy
                    check(copy.valid())
                    val applied = SoundDial.source(profile.copy(converted = copy, useCopy = true), rate)
                    check(applied.bands == copy.bands(rate))
                    check(applied.preampDb <= PeqEngine.recommendedPreampDb(applied, rate) + .001f)
                    if (!graphic) {
                        check(source.bands == applied.bands && source.preampDb == applied.preampDb)
                        val imported = PeqEngine.parseText("Copy", copy.exportText())
                        if (strength == 0) check(imported.isFlat()) else check(imported.bands == source.bands)
                        check(imported.preampDb == source.preampDb)
                    } else {
                        check(copy.graphic.size == 10)
                        worst = maxOf(worst, result.rmsDb)
                        peak = maxOf(peak, result.peakDb)
                        check(result.rmsDb < 1f && result.peakDb <= 4.01f) { "$rate $intent $result" }
                        val a = PeqEngine.Response(source, rate)
                        val b = PeqEngine.Response(applied, rate)
                        val errors = (0..160).map { index ->
                            val hz = 20f * (minOf(20000f, rate * .48f) / 20f).pow(index / 160f)
                            abs(a.responseDbForChannel(0, hz) - b.responseDbForChannel(0, hz))
                        }
                        check(abs(errors.max() - result.peakDb) < .001f)
                        check(abs(sqrt(errors.map { it * it }.average()) - result.rmsDb) < .001)
                        if (intent == SoundIntent.SOFTER && strength > 0) {
                            check(copy.graphic.any { it < 0f } && applied.preampDb == 0f)
                        }
                    }
                }
            }
        }
        println("Worst GEQ RMS dB = $worst, peak dB = $peak")
    }

    @Test fun headroomAndBypass() {
        val boost = PeqBand(true, FilterKind.PEAKING, 145f, 6f, 2f)
        val base = PeqPreset("Manual", -2f, emptyList(), true, listOf(boost, boost), rightTrimDb = 2f)
        val profile = EasyEqRouteProfile(intent = SoundIntent.PUNCHIER, strength = 100)
        check(SoundDial.apply(base, profile.copy(strength = 0), 48000) === base)
        val wet = SoundDial.apply(base, profile, 48000)!!
        val dry = SoundDial.apply(base, profile.copy(baseline = true), 48000)!!
        check(dry.preampDb == wet.preampDb && dry.rightBands == base.rightBands)
        check(wet.preampDb <= -18f && wet.rightBands.size == 3)
        repeat(101) {
            val preset = SoundDial.apply(base, profile.copy(strength = it), 48000)!!
            val impulse = FloatArray(1024).apply { this[0] = .1f; this[1] = .1f }
            PeqProcessor(preset, 48000, 2).processInterleaved(impulse)
            check(impulse.all { sample -> sample.isFinite() })
        }
    }

    @Test fun routeCopiesSurviveRestore() {
        val old = Json.decodeFromString<EasyEqRouteProfile>("""{"enabled":true,"bassDepth":0.6}""")
        check(old.strength == 0 && old.bassDepth == .6f)
        val profile = old.copy(strength = 75, intent = SoundIntent.VOCAL)
        val copy = SoundDial.convert(profile, 44100, false).copy
        val applied = profile.copy(useCopy = true, converted = copy)
        val state = EasyEqState(profiles = EasyEqState().profiles + (EasyEqOutputRoute.WIRED to applied))
        val saved = Json.decodeFromString<EasyEqState>(Json.encodeToString(state))
        check(saved.copy(activeRoute = EasyEqOutputRoute.SPEAKER).activeProfile.strength == 0)
        val loaded = saved.copy(activeRoute = EasyEqOutputRoute.WIRED).activeProfile
        check(loaded == applied)
        check(SoundDial.source(loaded, 44100).bands == SoundDial.source(profile, 44100).bands)
        check(loaded.copy(useCopy = false).converted == copy)
    }

    @Test fun copiesDoNotStackOrLoseBaseline() {
        val source = EasyEqRouteProfile(enabled = true, bassDepth = .4f, clarityAir = .3f, strength = 60)
        for (baseline in listOf(false, true)) {
            val profile = source.copy(baseline = baseline)
            for (graphic in listOf(false, true)) {
                val copy = SoundDial.convert(profile, 48000, graphic).copy
                val applied = profile.copy(useCopy = true, converted = copy)
                check(applied.sourceBands(48000).isEmpty())
                val result = SoundDial.source(applied, 48000)
                check(result.bands == copy.bands(48000) && result.preampDb == copy.preamp)
                check(result.bands.size == if (graphic) copy.bands(48000).size else if (baseline) 3 else 4)
                check(SoundDial.source(applied.copy(useCopy = false), 48000) == SoundDial.source(profile, 48000))
            }
        }
    }

    @Test fun neutralAndActiveRouting() {
        val neutral = EasyEqRouteProfile()
        check(!neutral.dialActive)
        check(neutral.copy(enabled = true, roomWidth = .2f).dialActive)
        for (intent in SoundIntent.entries) {
            val profile = neutral.copy(intent = intent, strength = 5)
            check(profile.dialActive)
            for (graphic in listOf(false, true)) {
                val flat = SoundDial.convert(neutral, 48000, graphic).copy
                check(!profile.copy(converted = flat, useCopy = true).dialActive)
                check(profile.copy(converted = flat, useCopy = false).dialActive)
            }
        }
        check(SoundDial.rate(0) == 48000 && SoundDial.rate(null) == 48000)
        check(!SoundCopy(48000, 0f, graphic = List(10) { Float.NaN }).valid())
    }

    @Test fun wheelCommitAndCancel() {
        val adjustment = SliderAdjustment()
        var saved = 30
        var draft = saved
        fun press(action: Action) = adjustment.handle(action, { draft += it * 5 }, { saved = draft }, { draft = saved })
        check(!press(Action.LATER))
        press(Action.SELECT); press(Action.EARLIER); press(Action.BACK)
        check(saved == 30 && draft == 30)
        press(Action.SELECT); press(Action.EARLIER); press(Action.SELECT)
        check(saved == 35 && !adjustment.active)
    }

    @Test fun outputChangesRespectManualSelection() {
        val state = EasyEqState(activeRoute = EasyEqOutputRoute.BLUETOOTH)
        for (output in OutputDeviceType.entries) {
            check(state.copy(autoSwitchByDevice = false).routeFor(output) == state.activeRoute)
        }
        check(state.routeFor(OutputDeviceType.USB_DAC) == EasyEqOutputRoute.WIRED)
        check(state.routeFor(OutputDeviceType.HEADSET) == EasyEqOutputRoute.WIRED)
        check(state.routeFor(OutputDeviceType.SPEAKER) == EasyEqOutputRoute.SPEAKER)
        check(state.routeFor(OutputDeviceType.OTHER) == state.activeRoute)
        check(EasyEqState().routeFor(OutputDeviceType.BLUETOOTH) == state.activeRoute)
    }

    @Test fun nativeSharedTailIsAppliedOnce() {
        val manual = PeqBand(true, FilterKind.PEAKING, 145f, 2f, 1.1f)
        val base = PeqPreset("Dual", 0f, listOf(manual), true, listOf(manual))
        val profile = EasyEqRouteProfile(enabled = true, bassDepth = .3f, intent = SoundIntent.PUNCHIER, strength = 50)
        for (graphic in listOf(null, true, false)) {
            val copy = graphic?.let { SoundDial.convert(profile, 48000, it).copy }
            val selected = profile.copy(converted = copy, useCopy = copy != null)
            val output = app.dazzit.player.ui.composeOutputEq(base, selected, SpeakerEqProfileState(), 48000)!!
            val shared = SoundDial.source(selected, 48000).bands
            check(output.nativeBands() == listOf(manual, manual) + shared)
            check(output.bands == listOf(manual) + shared && output.rightBands == output.bands)
            val mono = PeqPreset("Native", output.preampDb, output.nativeBands())
            check(mono.preampDb <= PeqEngine.recommendedPreampDb(mono, 48000))
        }
    }

    @Test fun legacyOnlyPreviewIncludesAppliedHeadroom() {
        val old = EasyEqRouteProfile(enabled = true, bassDepth = 1f, loudnessComfort = 1f)
        val source = SoundDial.source(old, 48000)
        val preview = SoundDial.convert(old, 48000, false)
        val applied = SoundDial.source(old.copy(converted = preview.copy, useCopy = true), 48000)
        check(source.bands == applied.bands && preview.copy.preamp == applied.preampDb)
        check(preview.peakDb > 0f && preview.peakDb == source.preampDb - applied.preampDb)
    }
}
