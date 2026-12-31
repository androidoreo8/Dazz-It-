package app.dazzit.player.share

import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.SeekbarStyle

/** Public preferences only. A dash means the sender left this field out. */
internal data class LayoutOffer(
    val player: PlayerUiStyle?,
    val library: LibraryTheme?,
    val seekbar: SeekbarStyle?,
) {
    val empty get() = player == null && library == null && seekbar == null

    fun encode(): String {
        require(!empty)
        return PREFIX + listOf(player, library, seekbar).joinToString("/") { it?.name ?: "-" }
    }

    companion object {
        const val PREFIX = "dazzit-music://share/v1/layout/"

        fun parse(raw: String): LayoutOffer? {
            if (raw.length > 192 || !raw.startsWith(PREFIX)) return null
            val fields = raw.removePrefix(PREFIX).split('/')
            if (fields.size != 3) return null
            val result = LayoutOffer(
                PlayerUiStyle.entries.find { it.name == fields[0] },
                LibraryTheme.entries.find { it.name == fields[1] },
                SeekbarStyle.entries.find { it.name == fields[2] },
            )
            if (result.empty || result.encode() != raw) return null
            // A retired Player UI from an older sender is dropped; library and seek bar still apply.
            return result.copy(player = result.player?.takeUnless { it.isRetired }).takeIf { !it.empty }
        }
    }
}
