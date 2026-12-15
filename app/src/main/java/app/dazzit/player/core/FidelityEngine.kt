package app.dazzit.player.core

/**
 * Strictly conservative Kotlin fallback classifier used ONLY when the native
 * Rust engine (`rust-core/src/fidelity.rs`) is unavailable.
 *
 * Architectural invariant: only `rust-core/src/fidelity.rs` may emit
 * [OutputStatus.BIT_PERFECT]. Kotlin can never raise a label to Bit-Perfect.
 */
object FidelityEngine {

    /**
     * Conservative classification when native Rust authority is unavailable:
     * - No source -> [OutputStatus.IDLE]
     * - YouTube Music or lossy local codec -> [OutputStatus.LOSSY]
     * - Any lossless local file or peer stream -> [OutputStatus.PROCESSING]
     *
     * Never returns [OutputStatus.BIT_PERFECT].
     */
    fun computeConservativeFallback(source: TrackSource?): OutputStatus {
        if (source == null) return OutputStatus.IDLE
        return when (source) {
            is TrackSource.YouTubeMusic -> OutputStatus.LOSSY
            is TrackSource.LocalFile ->
                if (source.codec.isLossless()) OutputStatus.PROCESSING else OutputStatus.LOSSY
            is TrackSource.PeerStream -> OutputStatus.PROCESSING
        }
    }

    @Deprecated(
        message = "Only rust-core/src/fidelity.rs may grant BIT_PERFECT. Use DazzitCorePlayer backed by RustFidelityBridge.",
        replaceWith = ReplaceWith("computeConservativeFallback(source)"),
    )
    fun compute(
        source: TrackSource?,
        @Suppress("UNUSED_PARAMETER") sourceFormat: AudioFormat?,
        @Suppress("UNUSED_PARAMETER") facts: OutputFacts?,
        @Suppress("UNUSED_PARAMETER") softwareDsp: Boolean,
    ): OutputStatus = computeConservativeFallback(source)
}
