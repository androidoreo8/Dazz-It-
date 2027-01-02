package app.dazzit.player.hardware

import android.content.Context
import android.net.Uri
import app.dazzit.player.core.stems.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.*
import uniffi.dazzit_core.StemPlayback

/** Each decoder owns its own timeline, including the incoming MixxIt! decoder.
 * Verification and disk reads never hold up a handoff. Missing data means dry PCM. */
internal class StemDecks private constructor(private val context: Context, private val model: StemModel) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var current: Slot? = null
    fun hasSlot(key: String) = current?.key == key
    @Volatile private var incoming: Slot? = null
    private var block: StemLevels? = null
    var originalQuiet: Boolean? = null
        private set
    var mixed = false
        private set

    companion object {
        fun open(context: Context, remote: Boolean): StemDecks? {
            val model = StemPacks.state.value.model ?: return null
            return if (remote) null else StemDecks(context.applicationContext, model)
        }
    }

    private inner class Slot(val song: StemSong, val key: String) {
        @Volatile private var reader: StemPlayback? = null
        private val task = scope.launch {
            try {
                if (song.key(context, model) != key) return@launch
                StemPlayback(stemRoot(context).absolutePath, key).use { playback ->
                    try {
                        playback.prefetch()
                        reader = playback
                        while (isActive) {
                            delay(80)
                            playback.prefetch()
                        }
                    } finally {
                        reader = null
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // File changed, removed, or cache evicted. Keep the original.
            } catch (_: LinkageError) {
                // Native module unavailable.
            }
        }

        fun close() = task.cancel()

        fun apply(samples: FloatArray, ptsUs: Long, rate: Int, channels: Int, mix: StemLevels?): Boolean {
            val playback = reader ?: return false
            if (mix == null) return false
            val bytes = ByteBuffer.allocate(samples.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            bytes.asFloatBuffer().put(samples)
            val output = runCatching {
                playback.mix(bytes.array(), ptsUs, rate.toUInt(), channels.toUByte(), mix.gains)
            }.getOrNull() ?: return false
            if (output.size != bytes.capacity()) return false
            ByteBuffer.wrap(output).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(samples)
            return true
        }
    }

    private fun slot(song: StemSong): Slot? {
        if (!stemLocal(song.id, song.uri)) return null
        val key = StemLibrary.lookup(context, song.id) ?: return null
        return Slot(song, key)
    }

    fun start(id: String, uri: Uri, start: Long, end: Long) {
        current?.close()
        current = slot(StemSong(id, uri, start, end, 0L))
    }

    private fun GaplessTrackCandidate.song() = StemSong(trackId, uri, cueStartMs, cueEndMs, durationMs)

    fun prepare(next: GaplessTrackCandidate) {
        if (incoming?.song == next.song()) return
        incoming?.close()
        incoming = if (next.streamed) null else slot(next.song())
    }

    fun promote(next: GaplessTrackCandidate) {
        prepare(next)
        current?.close()
        current = incoming
        incoming = null
        StemLibrary.hearingMix = null
    }

    private fun active(key: String) =
        if (StemPacks.state.value.model == model) StemLibrary.active(key) else null

    fun requiresPcm(id: String) = StemLibrary.lookup(context, id)?.let(::active) != null

    fun beginBlock(): Boolean {
        block = current?.let { active(it.key) }
        originalQuiet = null
        mixed = false
        return block != null
    }

    val afterMix get() = block != null || incoming?.let { active(it.key) } != null

    fun process(samples: FloatArray, ptsUs: Long, rate: Int, channels: Int, automix: Boolean) {
        val slot = current ?: return
        if (block != null && automix) originalQuiet = isQuietTail(samples)
        mixed = slot.apply(samples, ptsUs, rate, channels, block)
        StemLibrary.hearingMix = if (mixed) slot.key else null
    }

    fun second(next: GaplessTrackCandidate, pcm: FloatArray, ptsUs: Long, rate: Int, channels: Int) {
        val slot = incoming?.takeIf { it.song.id == next.trackId } ?: return
        slot.apply(pcm, ptsUs, rate, channels, active(slot.key))
    }

    fun close() {
        scope.cancel()
        StemLibrary.hearingMix = null
    }
}
