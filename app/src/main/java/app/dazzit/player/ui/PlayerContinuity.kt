package app.dazzit.player.ui

import app.dazzit.player.data.PlayerUiStyle

/** A mounted deck can stay composed after Android stops delivering frames. */
internal fun waitForDeck(
    style: PlayerUiStyle,
    bypass: Boolean,
    referenceTone: Boolean,
    interactive: Boolean,
    appVisible: Boolean,
    lockPlayerVisible: Boolean,
) = style.isMechanicalGateStyle && !bypass && !referenceTone &&
    interactive && (appVisible || lockPlayerVisible)

/** A single pulse, with room for its tail to leave before the next cycle. */
internal fun pipelinePulseY(phase: Float, distance: Float, radius: Float): Float =
    phase.coerceIn(0f, 1f) * (distance + 2f * radius) - radius

internal fun dockHandoff(progress: Float): Float {
    val t = ((progress - 0.32f) / 0.48f).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
