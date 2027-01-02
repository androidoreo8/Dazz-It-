package app.dazzit.player.share

import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.SeekbarStyle

/** Public preferences only. A dash means the sender left this field out. */
internal data class LayoutOffer(
    val player: PlayerUiStyle?,
    val library: LibraryTheme?,
    val seekbar: SeekbarStyle?,
    val waveform: Boolean? = null,
    val captions: Boolean? = null,
    val fadeSeekbar: Boolean? = null,
    val wheel: Boolean = false,
) {
    val empty get() = player == null && library == null && seekbar == null && !hasOptions
    private val hasOptions get() = waveform != null || captions != null || fadeSeekbar != null

    fun encode(): String {
        require(!empty)
        val libraryName = if (library == LibraryTheme.DEFAULT && wheel) "WHEEL" else library?.name
        val styles = listOf(player?.name, libraryName, seekbar?.name).joinToString("/") { it ?: "-" }
        if (!hasOptions) return PREFIX + styles
        val flags = listOf(waveform, captions, fadeSeekbar).joinToString("") {
            when (it) { true -> "1"; false -> "0"; null -> "-" }
        }
        return "$DISPLAY$styles/$flags"
    }

    companion object {
        const val PREFIX = "dazzit-music://share/v1/layout/"

        private const val DISPLAY = "dazzit-music://share/v1/display/"

        fun parse(raw: String): LayoutOffer? {
            if (raw.length > 192) return null
            val extended = raw.startsWith(DISPLAY)
            if (!extended && !raw.startsWith(PREFIX)) return null
            // Older senders can still name Wheel, which is part of Default now.
            val fields = raw.removePrefix(if (extended) DISPLAY else PREFIX).split('/')
            if (fields.size != (if (extended) 4 else 3)) return null
            val flags = fields.getOrNull(3) ?: "---"
            if (flags.length != 3) return null
            fun option(i: Int) = when (flags[i]) { '1' -> true; '0' -> false; else -> null }
            val result = LayoutOffer(
                PlayerUiStyle.entries.find { it.name == fields[0] },
                if (fields[1] == "WHEEL") LibraryTheme.DEFAULT else LibraryTheme.entries.find { it.name == fields[1] },
                SeekbarStyle.entries.find { it.name == fields[2] },
                option(0), option(1), option(2),
                wheel = fields[1] == "WHEEL",
            )
            if (result.empty || result.encode() != raw) return null
            // A retired Player UI from an older sender is dropped; library and seek bar still apply.
            return result.copy(player = result.player?.takeUnless { it.isRetired }).takeIf { !it.empty }
        }
    }
}
