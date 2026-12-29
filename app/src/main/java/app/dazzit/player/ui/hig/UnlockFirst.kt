package app.dazzit.player.ui.hig

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Set only while the player is shown over a locked phone. Sheets, dialogs and menus can edit
 * the library or open files, so there they ask for the unlock instead of opening.
 */
val LocalUnlockFirst = staticCompositionLocalOf<(() -> Unit)?> { null }

/** True when the caller must not draw: the phone is locked and the unlock has been asked for. */
@Composable
internal fun blockedByLock(onDismissRequest: () -> Unit): Boolean {
    val unlock = LocalUnlockFirst.current ?: return false
    LaunchedEffect(Unit) {
        onDismissRequest()
        unlock()
    }
    return true
}
