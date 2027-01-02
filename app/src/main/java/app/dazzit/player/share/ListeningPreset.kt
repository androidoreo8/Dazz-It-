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

/** Speaker placement only; personal ear fit never leaves this device in presets or codes. */
internal data class RoomPreset(
    val enabled: Boolean = false,
    val angle: Float = 30f,
    val distance: Float = 1.5f,
    val room: Float = 0.35f,
) {
    fun clamped() = RoomPreset(
        enabled = enabled,
        angle = if (angle.isFinite()) angle.coerceIn(15f, 45f) else 30f,
        distance = if (distance.isFinite()) distance.coerceIn(0.6f, 3f) else 1.5f,
        room = if (room.isFinite()) room.coerceIn(0f, 1f) else 0.35f,
    )

    companion object {
        fun from(value: Dazzmosphere): RoomPreset =
            RoomPreset(value.enabled, value.angle, value.distance, value.room).clamped()
    }
}

internal data class RoomPresetApplyResult(
    val rooms: HeadphoneRooms,
    val changed: Boolean,
    val notice: String? = null,
)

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
    val dazzmosphere: RoomPreset? = null,
    val dazzhhh: Dazzhhh? = null,
) {
    private fun baseFields(): String = listOf(
        layout.encode().removePrefix(DISPLAY), libraryStyle.name, tray, shell.name, theme.name,
        gradient.name, accent, requireNotNull(EqShare.fileFilters(eq)), eqOn, graphicOn,
        gains.joinToString(","), tone, bass, treble, crossfeed.name,
        tube.enabled, tube.topology.name, tube.drive, tube.biasAsymmetry, tube.transformerWarmth, tube.wetMix,
        ladder.enabled, ladder.topology.name, ladder.ladderTexture, ladder.nosRolloff, ladder.analogWarmth, ladder.wetMix,
        tuning.enabled, tuning.speedChangeEnabled, tuning.referenceHz, tuning.tempo, pure,
    ).joinToString("/")

    fun encode(): String {
        val base = baseFields()
        val extras = buildList {
            dazzmosphere?.clamped()?.let {
                add("r=${if (it.enabled) 1 else 0},${it.angle},${it.distance},${it.room}")
            }
            dazzhhh?.clamped()?.let {
                add("h=${if (it.enabled) 1 else 0},${it.strength}")
            }
        }
        return if (extras.isEmpty()) PREFIX_V1 + base else PREFIX_V2 + base + "?" + extras.joinToString("&")
    }

    companion object {
        const val PREFS_NAME = "listening_presets"
        private const val PREFIX_V1 = "dazzit-music://share/v1/settings/"
        private const val PREFIX_V2 = "dazzit-music://share/v2/settings/"
        private const val DISPLAY = "dazzit-music://share/v1/display/"
        private const val MAX_BYTES = 4096

        fun validPresetName(raw: String): String? =
            raw.trim().takeIf { it.isNotEmpty() && it.length <= 40 && it.none(Char::isISOControl) }

        fun exportSavedPresets(entries: Map<String, *>): Map<String, String> = buildMap {
            for ((rawName, rawValue) in entries) {
                val name = validPresetName(rawName) ?: continue
                val code = (rawValue as? String)?.let(::parse)?.encode() ?: continue
                put(name, code)
            }
        }

        fun importSavedPresets(entries: Map<String, String>): Map<String, String> = buildMap {
            for ((rawName, rawCode) in entries) {
                val name = validPresetName(rawName) ?: continue
                val code = parse(rawCode)?.encode() ?: continue
                put(name, code)
            }
        }

        /** Never starts the microphone or requests permission; preserves local ear fit. */
        fun applyRoomPreset(
            current: HeadphoneRooms,
            roomKey: String,
            isHeadphone: Boolean,
            hasMicPermission: Boolean,
            allowMic: Boolean,
            presetRoom: RoomPreset?,
            presetDazzhhh: Dazzhhh?,
        ): RoomPresetApplyResult {
            if (presetRoom == null && presetDazzhhh == null) {
                return RoomPresetApplyResult(current, changed = false)
            }
            val needsHeadphones = presetRoom?.enabled == true || presetDazzhhh?.enabled == true
            if (!isHeadphone) {
                val notice = if (needsHeadphones) "Dazzmosphere and Dazzhhh need headphones." else null
                return RoomPresetApplyResult(current, changed = false, notice = notice)
            }
            val existing = current[roomKey]
            val nextRoom = if (presetRoom != null) {
                val clean = presetRoom.clamped()
                existing.copy(
                    enabled = clean.enabled,
                    angle = clean.angle,
                    distance = clean.distance,
                    room = clean.room,
                )
            } else existing
            var notice: String? = null
            val nextCompensation = if (presetDazzhhh != null) {
                val clean = presetDazzhhh.clamped()
                val enable = clean.enabled && hasMicPermission && allowMic
                if (clean.enabled && !hasMicPermission) {
                    notice = "Dazzhhh stayed off without microphone permission."
                } else if (clean.enabled && !allowMic) {
                    notice = "Dazzhhh stayed off."
                }
                Dazzhhh(enabled = enable, strength = clean.strength)
            } else nextRoom.compensation
            val updated = nextRoom.copy(compensation = nextCompensation).clamped()
            val changed = updated != existing
            return RoomPresetApplyResult(
                rooms = if (changed) current.withRoom(roomKey, updated) else current,
                changed = changed,
                notice = notice,
            )
        }

        fun capture(
            s: UserSettings,
            enabled: Boolean,
            preset: PeqPreset,
            dazzmosphere: RoomPreset? = null,
            dazzhhh: Dazzhhh? = null,
        ): ListeningPreset? = runCatching {
            val layout = LayoutOffer(s.playerUiStyle, s.libraryTheme, s.seekbarStyle,
                s.showArtworkWaveOverlay, s.showBottomLyricsCaption, s.fadeSeekbar,
                s.libraryTheme == LibraryTheme.DEFAULT && s.defaultLibraryStyle == DefaultLibraryStyle.WHEEL)
            val snapshot = ListeningPreset(
                layout, s.defaultLibraryStyle, s.cdPlayerConfig.tray, s.appUiShell, s.xmbColorTheme,
                s.xmbGradientVariant, if (s.customAccent == 0L) 0L else 0xff000000L or (s.customAccent and 0xffffffL),
                preset, enabled, s.graphicEqEnabled, s.graphicEqBandsDb, s.toneEnabled, s.bassDb,
                s.trebleDb, s.crossfeed, s.tubeAmp, s.r2rDac, s.tuning432, s.pureMode,
                dazzmosphere?.clamped(), dazzhhh?.clamped(),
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
            if (raw.length > MAX_BYTES || raw.toByteArray(Charsets.UTF_8).size > MAX_BYTES) return null
            val v2 = raw.startsWith(PREFIX_V2)
            if (!v2 && !raw.startsWith(PREFIX_V1)) return null
            val remainder = raw.removePrefix(if (v2) PREFIX_V2 else PREFIX_V1)
            val qIndex = remainder.indexOf('?')
            if (!v2 && qIndex >= 0) return null
            val body = if (qIndex >= 0) remainder.substring(0, qIndex) else remainder
            val query = if (qIndex >= 0) remainder.substring(qIndex + 1) else null
            return runCatching {
                val fields = body.split('/', limit = 37)
                val layout = requireNotNull(LayoutOffer.parse(DISPLAY + fields.take(4).joinToString("/")))
                require(layout.player != null && layout.library != null && layout.seekbar != null)
                require(layout.waveform != null && layout.captions != null && layout.fadeSeekbar != null)
                val input = fields.drop(4).iterator()
                fun next() = input.next()
                fun flag() = next().toBooleanStrict()
                fun level() = next().toFloat().also { require(it in 0f..1f) }
                fun tone() = next().toFloat().also { require(it in -12f..12f) }
                var room: RoomPreset? = null
                var noise: Dazzhhh? = null
                if (!query.isNullOrEmpty()) {
                    val seen = mutableSetOf<String>()
                    for (pair in query.split('&')) {
                        val eq = pair.indexOf('=')
                        if (eq <= 0) continue
                        val key = pair.substring(0, eq)
                        val value = pair.substring(eq + 1)
                        when (key) {
                            "r" -> {
                                require(seen.add(key))
                                val parts = value.split(',', limit = 5)
                                require(parts.size == 4)
                                room = RoomPreset(
                                    enabled = parseBit(parts[0]),
                                    angle = parseBounded(parts[1], 15f, 45f),
                                    distance = parseBounded(parts[2], 0.6f, 3f),
                                    room = parseBounded(parts[3], 0f, 1f),
                                )
                            }
                            "h" -> {
                                require(seen.add(key))
                                val parts = value.split(',', limit = 3)
                                require(parts.size == 2)
                                noise = Dazzhhh(parseBit(parts[0]), parseBounded(parts[1], 0f, 1f))
                            }
                            else -> Unit // Unknown newer fields are ignored.
                        }
                    }
                }
                val result = ListeningPreset(
                    layout, DefaultLibraryStyle.valueOf(next()), flag(), AppUiShell.valueOf(next()),
                    XmbColorTheme.valueOf(next()), XmbGradientVariant.valueOf(next()), next().toLong(),
                    requireNotNull(EqShare.parseFileFilters(next())), flag(), flag(),
                    next().split(',', limit = 65).map { it.toFloat() }, flag(), tone(), tone(),
                    CrossfeedLevel.valueOf(next()),
                    TubeAmpSettings(flag(), TubeTopology.valueOf(next()), level(), level(), level(), level()),
                    R2rDacSettings(flag(), R2rTopology.valueOf(next()), level(), level(), level(), level()),
                    Tuning432Settings(flag(), flag(), next().toDouble(), next().toFloat()), flag(),
                    room, noise,
                )
                with(result) {
                    require(shell.isAvailable && (accent == 0L || accent in 0xff000000L..0xffffffffL))
                    require(layout.wheel == (layout.library == LibraryTheme.DEFAULT && libraryStyle == DefaultLibraryStyle.WHEEL))
                    require(!eqOn || !graphicOn)
                    require(gains == DspToneAndGraphicState.sanitize(gains))
                    require(tuning == tuning.clamped())
                    require(!input.hasNext() && baseFields() == body)
                }
                result
            }.getOrNull()
        }

        private fun parseBit(raw: String): Boolean = when (raw) {
            "1" -> true
            "0" -> false
            else -> throw IllegalArgumentException()
        }

        private fun parseBounded(raw: String, min: Float, max: Float): Float =
            raw.toFloat().also { require(it.isFinite() && it in min..max) }
    }
}
