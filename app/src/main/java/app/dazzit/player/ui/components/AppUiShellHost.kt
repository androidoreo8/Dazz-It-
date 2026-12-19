package app.dazzit.player.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier

/**
 * Modular top-level App UI Shell registry.
 * Keeps Sony XrossMediaBar as the active flagship shell while providing a clean, decoupled
 * shell-routing boundary ready for an alternative full-app UI to be plugged in alongside XMB.
 */
enum class AppUiShell(
    val title: String,
    val subtitle: String,
    val isAvailable: Boolean,
) {
    XROSS_MEDIA_BAR(
        title = "XrossMediaBar (XMB)",
        subtitle = "Classic Sony PS3 / PSP Go silk-wave horizontal cross-bar",
        isAvailable = true,
    ),
    ALTERNATIVE_PREVIEW(
        title = "Alternative Shell (Ready)",
        subtitle = "Modular slot prepared for upcoming alternate full-app UI",
        isAvailable = false,
    ),
    ;

    companion object {
        fun fromStoredName(raw: String?): AppUiShell {
            val parsed = entries.firstOrNull { it.name == raw } ?: XROSS_MEDIA_BAR
            return if (parsed.isAvailable) parsed else XROSS_MEDIA_BAR
        }
    }
}

val LocalAppUiShell = compositionLocalOf { AppUiShell.XROSS_MEDIA_BAR }

/**
 * Modular shell switcher host wrapping Dazzit's primary workspace.
 * Future full-app UIs can register their own renderer branch inside [AppUiShellHost] without
 * duplicating ViewModel, playback engine, audio pipeline, or navigation state.
 */
@Composable
fun AppUiShellHost(
    activeShell: AppUiShell,
    modifier: Modifier = Modifier,
    alternativeContent: (@Composable () -> Unit)? = null,
    xmbContent: @Composable () -> Unit,
) {
    val resolvedShell = if (activeShell.isAvailable) activeShell else AppUiShell.XROSS_MEDIA_BAR
    CompositionLocalProvider(LocalAppUiShell provides resolvedShell) {
        Box(modifier = modifier.fillMaxSize()) {
            when (resolvedShell) {
                AppUiShell.XROSS_MEDIA_BAR -> xmbContent()
                AppUiShell.ALTERNATIVE_PREVIEW -> (alternativeContent ?: xmbContent)()
            }
        }
    }
}
