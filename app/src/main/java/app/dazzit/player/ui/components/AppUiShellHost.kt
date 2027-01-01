package app.dazzit.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned

internal val LocalRailBackdrop = compositionLocalOf<dev.chrisbanes.haze.HazeState?> { null }

/**
 * Modular top-level App UI Shell registry.
 * Keeps Daxx as the active flagship shell while providing a clean, decoupled
 * shell-routing boundary ready for an alternative full-app UI to be plugged in alongside XMB.
 */
enum class AppUiShell(
    val title: String,
    val subtitle: String,
    val isAvailable: Boolean,
) {
    XROSS_MEDIA_BAR(
        title = "Daxx",
        subtitle = "Classic silk-wave horizontal cross-bar",
        isAvailable = true,
    ),
    OBBY(
        title = "Obby",
        subtitle = "Minimal obsidian frosted-glass shell with icon-only capsule navigation",
        isAvailable = true,
    ),
    PIXEL("Pixel", "Stacked desktop windows and a retro control strip", true),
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
 * Both [AppUiShell.XROSS_MEDIA_BAR] ("Daxx") and [AppUiShell.OBBY] ("Obby") share the exact
 * same ViewModel, playback engine, audio pipeline, and navigation state.
 */
@Composable
fun AppUiShellHost(
    activeShell: AppUiShell,
    modifier: Modifier = Modifier,
    alternativeContent: (@Composable () -> Unit)? = null,
    xmbContent: @Composable () -> Unit,
) {
    val resolvedShell = if (activeShell.isAvailable) activeShell else AppUiShell.XROSS_MEDIA_BAR
    val railSource = if (app.dazzit.player.ui.theme.LocalDazzitAdaptive.current.useNavigationRail) rememberDockBackdrop() else null
    CompositionLocalProvider(LocalAppUiShell provides resolvedShell, LocalRailBackdrop provides railSource) {
        val backdrop = if (resolvedShell == AppUiShell.OBBY) {
            Modifier.background(app.dazzit.player.ui.hig.rememberHigColors().groupedBackground)
        } else Modifier
        val ratings = LocalRatingWindow.current
        Box(modifier = modifier.fillMaxSize().then(backdrop).onGloballyPositioned { ratings?.root?.coords = it }) {
            when (resolvedShell) {
                AppUiShell.XROSS_MEDIA_BAR,
                AppUiShell.PIXEL,
                AppUiShell.OBBY,
                -> xmbContent()
                AppUiShell.ALTERNATIVE_PREVIEW -> (alternativeContent ?: xmbContent)()
            }
            if (ratings != null) RatingOverlay(ratings)
        }
    }
}
