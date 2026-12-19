package app.dazzit.player.stream

import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.AddonSourceEntry
import app.dazzit.player.data.ModuleSecurityRepository
import app.dazzit.player.sandbox.ModuleNetworkInterceptor
import app.dazzit.player.ui.LibraryTrack
import okhttp3.Request
import uniffi.dazzit_core.parseSourceCatalog
import java.io.File
import java.util.UUID

/** Legacy static catalogs share the current module policy, audit trail and read-ahead cache. */
internal class CatalogAudio(
    private val security: ModuleSecurityRepository,
    private val cache: File,
    private val permitted: (AddonSourceEntry) -> Boolean,
) {
    private data class Item(val source: AddonSourceEntry, val url: String)
    private val items = java.util.concurrent.ConcurrentHashMap<String, Item>()

    fun forget(sourceId: String) {
        items.forEach { (key, value) -> if (value.source.id == sourceId) items.remove(key, value) }
    }

    private fun client(source: AddonSourceEntry) = ModuleNetworkInterceptor.buildSandboxedClient(
        policyProvider = { security.policyFor(source.id, source.url, source.declaredDomains) },
        auditRecorder = security,
        modulesEnabledProvider = { permitted(source) },
    )

    fun load(source: AddonSourceEntry): List<LibraryTrack> {
        check(permitted(source))
        require(source.url.startsWith("https://"))
        val request = Request.Builder().url(source.url).build()
        val catalog = client(source).newCall(request).execute().use { response ->
            check(response.code == 200) { "Catalog HTTP ${response.code}" }
            val body = checkNotNull(response.body).source()
            require(!body.request(1048577L)) { "Catalog exceeds 1 MiB" }
            parseSourceCatalog(body.readByteArray().decodeToString(throwOnInvalidSequence = true))
        }
        val pending = mutableMapOf<String, Item>()
        val tracks = catalog.tracks.map { entry ->
            val id = "byos:${source.id}:" + UUID.nameUUIDFromBytes(entry.url.toByteArray())
            pending[id] = Item(source, entry.url)
            // Never put query strings, credentials or expiring URLs in the library.
            LibraryTrack(id, entry.title, entry.artist, entry.album.ifBlank { catalog.name },
                LocalCodec.MP3, AudioFormat(0, 0, 0), 0L, 0, Uri.parse(id))
        }
        check(permitted(source))
        forget(source.id)
        items.putAll(pending)
        return tracks.distinctBy { it.id }
    }

    fun prepare(track: LibraryTrack): Pair<LibraryTrack, ReadAhead> {
        val item = checkNotNull(items[track.id]) { "Refresh the catalog before playing" }
        check(permitted(item.source))
        val client = client(item.source)
        var total = 0L
        var validator: String? = null
        fun fetch(start: Long, count: Int): ByteArray {
            check(permitted(item.source))
            val end = start + count - 1
            val builder = Request.Builder().url(item.url).header("Range", "bytes=$start-$end")
                .header("Accept-Encoding", "identity")
            validator?.let { builder.header("If-Range", it) }
            return client.newCall(builder.build()).execute().use { r ->
                check(r.code == 206) { "Source must support byte ranges" }
                val length = checkedLength(r.header("Content-Range"), start, end)
                val tag = r.header("ETag") ?: r.header("Last-Modified")
                if (total == 0L) { total = length; validator = tag }
                check(total == length && tag == validator) { "Source changed during playback" }
                val size = minOf(count.toLong(), total - start)
                val body = checkNotNull(r.body).source()
                check(!body.request(size + 1)) { "Oversized range" }
                body.readByteArray(size)
            }
        }
        val first = fetch(0, BLOCK)
        val file = File.createTempFile("catalog-", ".part", cache)
        val reader = ReadAhead(file, total, BufferWindow(CacheMode.AHEAD, 320, 15), first, ::fetch) { file.delete() }
        try {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(RangeSource(reader, false))
                val fmt = (0 until extractor.trackCount).map(extractor::getTrackFormat)
                    .first { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                val mime = fmt.getString(MediaFormat.KEY_MIME)
                val codec = LocalCodec.fromMimeOrExtension(mime, null)
                require(!codec.isDsd())
                val format = AudioFormat(fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                    if (fmt.containsKey("bits-per-sample")) fmt.getInteger("bits-per-sample") else 0,
                    fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                val duration = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) / 1000 else 0L
                return track.copy(codec = codec, format = format, durationMs = duration) to reader
            } finally { extractor.release() }
        } catch (failure: Throwable) {
            reader.close()
            throw failure
        }
    }

    companion object {
        fun checkedLength(header: String?, start: Long, end: Long): Long {
            val range = requireNotNull(header).removePrefix("bytes ")
            val total = range.substringAfter('/').toLong()
            require(total in 1L..Int.MAX_VALUE.toLong() && start in 0 until total && end >= start)
            require(header == "bytes $start-${minOf(end, total - 1)}/$total")
            return total
        }
    }
}
