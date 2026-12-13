package app.dazzit.player.core

/**
 * Pure policy deciding whether two consecutive tracks can share an already open
 * audio output stream gaplessly or must pass through [RenegotiationStateMachine]
 * (BRIEF.md section 4: true gapless only when sample rate, bit depth, and channels match).
 */
enum class TrackTransitionPlan {
    GAPLESS_SAME_FORMAT,
    RENEGOTIATE_FORMAT,
    STOP,
}

object GaplessPolicy {
    fun planTransition(
        currentFormat: AudioFormat?,
        nextFormat: AudioFormat?,
    ): TrackTransitionPlan {
        if (nextFormat == null) return TrackTransitionPlan.STOP
        if (currentFormat == null) return TrackTransitionPlan.RENEGOTIATE_FORMAT
        return if (canStreamGaplessly(currentFormat, nextFormat)) {
            TrackTransitionPlan.GAPLESS_SAME_FORMAT
        } else {
            TrackTransitionPlan.RENEGOTIATE_FORMAT
        }
    }

    fun canStreamGaplessly(
        currentFormat: AudioFormat?,
        nextFormat: AudioFormat?,
    ): Boolean {
        if (currentFormat == null || nextFormat == null) return false
        return currentFormat.sampleRate == nextFormat.sampleRate &&
            currentFormat.bitDepth == nextFormat.bitDepth &&
            currentFormat.channels == nextFormat.channels
    }
}
