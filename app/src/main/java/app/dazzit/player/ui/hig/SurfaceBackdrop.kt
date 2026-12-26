package app.dazzit.player.ui.hig

import androidx.compose.runtime.Composable

@Composable
internal fun useFrostedBackdrop(): Boolean = !rememberHigSurfacePolicy().skipBlur
