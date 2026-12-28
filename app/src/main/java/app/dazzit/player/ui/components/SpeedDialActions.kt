package app.dazzit.player.ui.components

import android.content.Context
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.PushPin
import app.dazzit.player.data.PinKind
import app.dazzit.player.data.SpeedDial
import app.dazzit.player.data.SpeedDialPin

private fun full(context: Context) {
    Toast.makeText(context, "Speed dial is full. Unpin something first.", Toast.LENGTH_SHORT).show()
}

/**
 * Long-press actions that pin an item to Home. [quickAddPlaylistId] is set for the user's own
 * playlists, which can also be the target of the "add to playlist" shortcut.
 */
internal fun speedDialActions(
    context: Context,
    pin: SpeedDialPin,
    quickAddPlaylistId: String? = null,
    onPinned: () -> Unit = {},
): List<SpotlightMenuAction> {
    val state = SpeedDial.load(context)
    val pinned = SpeedDial.isPinned(pin.kind, pin.id)
    return buildList {
        add(
            SpotlightMenuAction(
                "speed_dial_pin", if (pinned) "Unpin from Home" else "Pin to Home", Icons.Outlined.PushPin,
            ) {
                if (pinned) SpeedDial.unpin(context, pin.kind, pin.id)
                else if (SpeedDial.pin(context, pin)) onPinned()
                else full(context)
            },
        )
        if (pin.kind == PinKind.PLAYLIST && quickAddPlaylistId != null) {
            val chosen = state.quickAddId == quickAddPlaylistId
            add(
                SpotlightMenuAction(
                    "speed_dial_quick_add", if (chosen) "Stop quick add" else "Use for quick add",
                    Icons.AutoMirrored.Outlined.PlaylistAdd,
                ) {
                    if (chosen) SpeedDial.clearQuickAdd(context)
                    else if (!SpeedDial.setQuickAdd(context, quickAddPlaylistId, pin.title)) full(context)
                },
            )
        }
    }
}
