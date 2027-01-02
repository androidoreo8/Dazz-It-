package app.dazzit.player.hardware

import android.content.Context
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import uniffi.dazzit_core.UsbDecodeFeed

/** Whether Rust may decode straight into the USB stream. Anything doubtful keeps the Android decoder. */
internal fun canFeedUsbFromRust(
    codec: LocalCodec,
    scheme: String?,
    streamed: Boolean,
    remote: Boolean,
    processing: Boolean,
    source: AudioFormat,
    clockHz: Int,
    altChannels: Int,
    altBits: Int,
): Boolean =
    (codec == LocalCodec.FLAC || codec == LocalCodec.WAV || codec == LocalCodec.ALAC) &&
        (scheme == "content" || scheme == "file" || scheme == "android.resource") &&
        !streamed && !remote && !processing &&
        source.bitDepth in 16..24 && altBits >= source.bitDepth &&
        source.sampleRate == clockHz && source.channels == altChannels

/** Null unless Rust opens the file and reads exactly the format the DAC was opened for. */
internal fun openUsbFeed(
    context: Context,
    uri: android.net.Uri,
    startMs: Long,
    endMs: Long,
    dacBits: Int,
    expected: AudioFormat,
): UsbDecodeFeed? = runCatching {
    val feed = context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
        pfd.transferToRust {
            UsbDecodeFeed.openFd(
                it, startMs.coerceAtLeast(0L).toULong(), endMs.coerceAtLeast(0L).toULong(), dacBits.toUByte(),
            )
        }
    } ?: return@runCatching null
    val found = feed.format()
    val same = found.sampleRate.toInt() == expected.sampleRate && found.channels.toInt() == expected.channels &&
        found.bitDepth.toInt() == expected.bitDepth
    if (!same) feed.close()
    feed.takeIf { same }
}.getOrNull()

/** A song that would need processing is refused, as is one Rust can't read exactly. */
internal fun queueUsbFeed(context: Context, feed: UsbDecodeFeed, next: GaplessTrackCandidate): Boolean =
    next.replayGainDb == null && runCatching {
        context.contentResolver.openFileDescriptor(next.uri, "r")?.use { pfd ->
            pfd.transferToRust {
                feed.queueNextFd(
                    it, next.cueStartMs.coerceAtLeast(0L).toULong(), next.cueEndMs.coerceAtLeast(0L).toULong(),
                )
            }
        }
    }.getOrNull() == true
