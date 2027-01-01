package app.dazzit.player.ui.components

import android.net.Uri
import androidx.compose.animation.Animatable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import app.dazzit.player.ui.hig.CoverTint
import app.dazzit.player.ui.hig.CoverTintStates
import app.dazzit.player.ui.hig.coverTint
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.cachedArtworkColor
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch

/** How long the last cover's tint stays while the next cover is still arriving. */
private const val COVER_WAIT_MS = 900L

/**
 * The current song's cover colour, ready for the bars. It only reads colours that artwork
 * loading has already cached, and never starts a load of its own.
 */
@Composable
internal fun rememberCoverTint(uri: Uri?, coverUrl: String?, trackId: String?, enabled: Boolean): CoverTintStates {
    val motion = LocalDazzitMotion.current
    val surface = MaterialTheme.colorScheme.surface
    val text = MaterialTheme.colorScheme.onSurface
    val wash = remember { Animatable(Color.Transparent) }
    val pill = remember { Animatable(Color.Transparent) }

    LaunchedEffect(uri, coverUrl, trackId, enabled, surface, text, motion) {
        suspend fun show(tint: CoverTint) = coroutineScope {
            // Fading out keeps the hue, so the blend never dips through black.
            val nextWash = if (tint.wash.alpha > 0f) tint.wash else wash.value.copy(alpha = 0f)
            val nextPill = if (tint.pill.alpha > 0f) tint.pill else pill.value.copy(alpha = 0f)
            if (motion.enabled) {
                launch { wash.animateTo(nextWash, motion.smoothSpringSpec()) }
                launch { pill.animateTo(nextPill, motion.smoothSpringSpec()) }
            } else {
                wash.snapTo(nextWash)
                pill.snapTo(nextPill)
            }
        }
        if (!enabled) {
            wash.snapTo(Color.Transparent)
            pill.snapTo(Color.Transparent)
            return@LaunchedEffect
        }
        val giveUp: Job = launch {
            delay(COVER_WAIT_MS)
            show(CoverTint.None)
        }
        coverColorRevision
            .mapNotNull { uri?.let(EmbeddedArtCache::getAccentColor) ?: cachedArtworkColor(uri, coverUrl, trackId) }
            .distinctUntilChanged()
            .collectLatest { cover ->
                giveUp.cancel()
                show(coverTint(cover, surface, text))
            }
    }
    return remember { CoverTintStates(wash.asState(), pill.asState()) }
}
