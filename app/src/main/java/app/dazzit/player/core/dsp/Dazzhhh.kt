package app.dazzit.player.core.dsp

import kotlinx.serialization.Serializable
import uniffi.dazzit_core.DazzhhhSession

/** Stored in the same anonymous per-output record and equalizer backup as the ear fit. */
@Serializable
data class Dazzhhh(val enabled: Boolean = false, val strength: Float = 0.6f) {
    fun clamped() = copy(strength = if (strength.isFinite()) strength.coerceIn(0f, 1f) else 0.6f)
}

@Serializable
enum class TipSeal(val label: String, val isolationDb: Float) {
    VENTED("Vented", 6f),
    SILICONE("Silicone", 16f),
    FOAM("Foam", 24f),
}

/** An old output snapshot can race teardown. Never pass a closed handle to UniFFI. */
class DazzhhhLive internal constructor(
    val key: String,
    private var handle: DazzhhhSession?,
) : AutoCloseable {
    @Synchronized
    internal fun attach(set: (DazzhhhSession?) -> Unit) = set(handle)

    @Synchronized
    override fun close() {
        handle?.let { session ->
            handle = null
            try {
                session.stop()
            } finally {
                session.close()
            }
        }
    }
}
