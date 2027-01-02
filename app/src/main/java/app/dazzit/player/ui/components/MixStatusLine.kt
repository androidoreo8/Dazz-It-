package app.dazzit.player.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.core.AutomixStatus
import app.dazzit.player.core.dsp.PureModeGate
import app.dazzit.player.data.DixxitPreset
import app.dazzit.player.ui.hig.GlassTextShadow
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higSmoothSpring
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal val AutomixStatus.showTransition: Boolean
    get() = enabled && inMix && !handedOver

private val AutomixStatus.mixName: String
    get() = when (preset) {
        DixxitPreset.FILTER_RIDE -> "filter mix"
        DixxitPreset.CLUB_BASS_SWAP -> "bass trade"
        DixxitPreset.SMOOTH_BLEND -> "mixing"
        DixxitPreset.CUSTOM -> "custom mix"
        DixxitPreset.ECHO_DROP, DixxitPreset.CLEAN_HANDOFF, DixxitPreset.TAIL_GLIDE,
        DixxitPreset.HARMONIC_BLEND, DixxitPreset.ENERGY_LIFT, DixxitPreset.VOCAL_POCKET ->
            preset.label.lowercase(Locale.ROOT)
    }

/** What the mixer is doing now, in one short line. Null when there is nothing true to say. */
internal fun AutomixStatus.mixNotice(positionMs: Long = 0L, pureMode: Boolean = PureModeGate.active): String? {
    if (!enabled || handedOver || (pureMode && !inMix)) return null
    val from = bpmFrom?.roundToInt()
    val to = bpmTo?.roundToInt()
    val untilMs = outroCueMs?.minus(positionMs)
    val detail = when {
        inMix -> {
            val left = mixLengthMs?.let { ((it * (1f - progress.coerceIn(0f, 1f))) / 1000f).roundToInt() }
            val phase = phaseLabel.ifBlank { if (preset == DixxitPreset.SMOOTH_BLEND) "crossfading" else mixName }
            if (left != null && left > 0) "$phase, $left s left" else phase
        }
        phaseLabel == "Mix Skipped (Native Rate)" -> "skipped, keeps native rate"
        nextAnalyzing -> listOfNotNull(from?.let { "$it BPM" }, "analyzing next…").joinToString(", ")
        untilMs != null && untilMs > 0L -> {
            val seconds = (untilMs + 999L) / 1000L
            val speed = nextSpeed?.takeIf { abs(it - 1f) >= 0.005f }
            val bars = mixLengthMs?.let { length -> bpmFrom?.let { (length * it / 240_000f).roundToInt() } }?.takeIf { it > 0 }
            val extra = when {
                buffering -> "loading next…"
                seconds <= 12L && from != null && to != null -> "$from → $to BPM"
                speed != null -> String.format(Locale.US, "next at %.3f×", speed)
                bars != null -> if (bars == 1) "1 bar" else "$bars bars"
                else -> null
            }
            listOfNotNull("$mixName in $seconds s", extra).joinToString(", ")
        }
        buffering -> "loading next…"
        from != null && to != null -> "ready, $from → $to BPM"
        from != null -> "$from BPM, waiting for next"
        else -> return null
    }
    return "MixxIt! $detail"
}

/** Plain small text, so it can stay on screen without covering the artwork. */
@Composable
fun MixStatusLine(status: AutomixStatus, positionMs: Long, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    val pureMode by PureModeGate.activeFlow.collectAsStateWithLifecycle()
    val notice = status.mixNotice(positionMs, pureMode) ?: return
    // Only a change of state fades. A countdown just ticks.
    val state = notice.filterNot(Char::isDigit)
    Crossfade(targetState = state, modifier = modifier.testTag("mix_status_line"), animationSpec = higSmoothSpring(), label = "mixStatus") { shown ->
        Text(
            text = if (shown == state) notice else shown,
            style = HigType.caption2.copy(shadow = if (color.luminanceIsLight()) GlassTextShadow else null),
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

private fun Color.luminanceIsLight(): Boolean = 0.299f * red + 0.587f * green + 0.114f * blue > 0.5f
