package app.dazzit.player.core

/**
 * Hardware renegotiation state machine (BRIEF.md section 4).
 *
 * Pure function: given current state and an event, returns next state
 * plus ordered side effects the audio engine must execute.
 */
object RenegotiationStateMachine {

    const val RENEGOTIATION_TIMEOUT_MS: Long = 2000L

    sealed interface Event {
        data class FormatChange(val target: AudioFormat) : Event
        data object HardwareLocked : Event
        data class HardwareFailed(val fallbackAvailable: Boolean) : Event
        data object StopOrDisconnect : Event
    }

    sealed interface Effect {
        data object PauseBufferDrain : Effect
        data object TearDownOutput : Effect
        data class RequestFormat(val format: AudioFormat) : Effect
        data object ReevaluateFidelity : Effect
        data object ResumeBufferDrain : Effect
        data object UseFallbackOutput : Effect
        data class EmitError(val message: String) : Effect
        data object SetStatusIdle : Effect
    }

    data class Transition(
        val next: PlaybackState,
        val effects: List<Effect>,
    )

    fun transition(state: PlaybackState, event: Event): Transition = when {
        state is PlaybackState.Playing && event is Event.FormatChange -> Transition(
            next = PlaybackState.RenegotiatingHardware(targetFormat = event.target),
            effects = listOf(
                Effect.PauseBufferDrain,
                Effect.TearDownOutput,
                Effect.RequestFormat(event.target),
            ),
        )

        state is PlaybackState.RenegotiatingHardware && event is Event.HardwareLocked -> Transition(
            next = PlaybackState.Playing(positionMs = 0L, durationMs = 0L),
            effects = listOf(
                Effect.ReevaluateFidelity,
                Effect.ResumeBufferDrain,
            ),
        )

        state is PlaybackState.RenegotiatingHardware &&
            event is Event.HardwareFailed &&
            event.fallbackAvailable -> Transition(
            next = PlaybackState.Playing(positionMs = 0L, durationMs = 0L),
            effects = listOf(
                Effect.UseFallbackOutput,
                Effect.ReevaluateFidelity,
                Effect.ResumeBufferDrain,
            ),
        )

        state is PlaybackState.RenegotiatingHardware &&
            event is Event.HardwareFailed &&
            !event.fallbackAvailable -> Transition(
            next = PlaybackState.Stopped,
            effects = listOf(
                Effect.EmitError("output failed during renegotiation"),
                Effect.SetStatusIdle,
            ),
        )

        state is PlaybackState.RenegotiatingHardware && event is Event.StopOrDisconnect -> Transition(
            next = PlaybackState.Stopped,
            effects = listOf(Effect.SetStatusIdle),
        )

        else -> Transition(next = state, effects = emptyList())
    }
}
