package app.dazzit.player.share

import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsp.*
import app.dazzit.player.data.DefaultLibraryStyle
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.UserSettings
import app.dazzit.player.ui.components.AppUiShell
import app.dazzit.player.ui.theme.XmbColorTheme
import app.dazzit.player.ui.theme.XmbGradientVariant
import java.io.InputStream

/** No free text crosses devices, including local names, pack contents or output bindings. */
internal data class ListeningPreset(
    val layout: LayoutOffer,
    val libraryStyle: DefaultLibraryStyle,
    val tray: Boolean,
    val shell: AppUiShell,
    val theme: XmbColorTheme,
    val gradient: XmbGradientVariant,
    val accent: Long,
    val eq: PeqPreset,
    val eqOn: Boolean,
    val graphicOn: Boolean,
    val gains: List<Float>,
    val tone: Boolean,
    val bass: Float,
    val treble: Float,
    val crossfeed: CrossfeedLevel,
    val tube: TubeAmpSettings,
    val ladder: R2rDacSettings,
    val tuning: Tuning432Settings,
    val pure: Boolean,
) {
    fun encode(): String = PREFIX + listOf(
        layout.encode().removePrefix(DISPLAY), libraryStyle.name, tray, shell.name, theme.name,
        gradient.name, accent, requireNotNull(EqShare.fileFilters(eq)), eqOn, graphicOn,
        gains.joinToString(","), tone, bass, treble, crossfeed.name,
        tube.enabled, tube.topology.name, tube.drive, tube.biasAsymmetry, tube.transformerWarmth, tube.wetMix,
        ladder.enabled, ladder.topology.name, ladder.ladderTexture, ladder.nosRolloff, ladder.analogWarmth, ladder.wetMix,
        tuning.enabled, tuning.speedChangeEnabled, tuning.referenceHz, tuning.tempo, pure,
    ).joinToString("/")

    companion object {
        private const val PREFIX = "dazzit-music://share/v1/settings/"
        private const val DISPLAY = "dazzit-music://share/v1/display/"
        private const val MAX_BYTES = 4096

        fun capture(s: UserSettings, enabled: Boolean, preset: PeqPreset): ListeningPreset? = runCatching {
            val layout = LayoutOffer(s.playerUiStyle, s.libraryTheme, s.seekbarStyle,
                s.showArtworkWaveOverlay, s.showBottomLyricsCaption, s.fadeSeekbar,
                s.libraryTheme == LibraryTheme.DEFAULT && s.defaultLibraryStyle == DefaultLibraryStyle.WHEEL)
            val snapshot = ListeningPreset(
                layout, s.defaultLibraryStyle, s.cdPlayerConfig.tray, s.appUiShell, s.xmbColorTheme,
                s.xmbGradientVariant, if (s.customAccent == 0L) 0L else 0xff000000L or (s.customAccent and 0xffffffL),
                preset, enabled, s.graphicEqEnabled, s.graphicEqBandsDb, s.toneEnabled, s.bassDb,
                s.trebleDb, s.crossfeed, s.tubeAmp, s.r2rDac, s.tuning432, s.pureMode,
            )
            parse(snapshot.encode())
        }.getOrNull()

        fun read(stream: InputStream): ListeningPreset? {
            val bytes = ByteArray(MAX_BYTES + 1)
            var length = 0
            while (length < bytes.size) {
                val count = stream.read(bytes, length, bytes.size - length)
                if (count < 0) break
                if (count == 0) return null
                length += count
            }
            return if (length > MAX_BYTES) null else parse(bytes.decodeToString(endIndex = length))
        }

        fun parse(raw: String): ListeningPreset? {
            if (raw.length > MAX_BYTES || !raw.startsWith(PREFIX)) return null
            return runCatching {
                val fields = raw.removePrefix(PREFIX).split('/', limit = 37)
                val layout = requireNotNull(LayoutOffer.parse(DISPLAY + fields.take(4).joinToString("/")))
                require(layout.player != null && layout.library != null && layout.seekbar != null)
                require(layout.waveform != null && layout.captions != null && layout.fadeSeekbar != null)
                val input = fields.drop(4).iterator()
                fun next() = input.next()
                fun flag() = next().toBooleanStrict()
                fun level() = next().toFloat().also { require(it in 0f..1f) }
                fun tone() = next().toFloat().also { require(it in -12f..12f) }
                val result = ListeningPreset(
                    layout, DefaultLibraryStyle.valueOf(next()), flag(), AppUiShell.valueOf(next()),
                    XmbColorTheme.valueOf(next()), XmbGradientVariant.valueOf(next()), next().toLong(),
                    requireNotNull(EqShare.parseFileFilters(next())), flag(), flag(),
                    next().split(',', limit = 65).map { it.toFloat() }, flag(), tone(), tone(),
                    CrossfeedLevel.valueOf(next()),
                    TubeAmpSettings(flag(), TubeTopology.valueOf(next()), level(), level(), level(), level()),
                    R2rDacSettings(flag(), R2rTopology.valueOf(next()), level(), level(), level(), level()),
                    Tuning432Settings(flag(), flag(), next().toDouble(), next().toFloat()), flag(),
                )
                with(result) {
                    require(shell.isAvailable && (accent == 0L || accent in 0xff000000L..0xffffffffL))
                    require(layout.wheel == (layout.library == LibraryTheme.DEFAULT && libraryStyle == DefaultLibraryStyle.WHEEL))
                    require(!eqOn || !graphicOn)
                    require(gains == DspToneAndGraphicState.sanitize(gains))
                    require(tuning == tuning.clamped())
                    require(!input.hasNext() && encode() == raw)
                }
                result
            }.getOrNull()
        }
    }
}
