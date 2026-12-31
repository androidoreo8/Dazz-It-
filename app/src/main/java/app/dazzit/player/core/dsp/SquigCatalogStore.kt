package app.dazzit.player.core.dsp

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Blocking, disposable phone books. Only a selected graph needs its measurement files. */
internal class SquigCatalogStore(private val directory: File) {
    fun read(): List<SquigPhoneEntry> = buildList {
        val files = directory.listFiles { _, name -> name.endsWith(EXTENSION) } ?: return@buildList
        var remaining = MAX_CATALOG_CHARS
        for (file in files.sortedBy { it.name }.take(512)) {
            try {
                val allowance = minOf(remaining, MAX_BOOK_CHARS)
                var budget = allowance
                val entries = file.readSquigData(MAX_BYTES) { input ->
                    val site = input.readSquigSite()
                    require(file == fileFor(site))
                    val count = input.readInt()
                    require(count in 1..MAX_ROWS && count <= MAX_TOTAL_ROWS - size)
                    List(count) {
                        val row = input.readSquigEntry(site)
                        budget -= row.checkedSquigSize()
                        require(budget >= 0)
                        row
                    }
                }
                remaining -= allowance - budget
                addAll(entries)
            } catch (_: Exception) {
                // Corrupt or evicted books can be repopulated independently on refresh.
            }
        }
    }

    fun save(site: SquigReviewerSite, entries: List<SquigPhoneEntry>) {
        if (!site.validSquigSite() || entries.size !in 1..MAX_ROWS) return
        try {
            fileFor(site).writeSquigData(MAX_BYTES) { output ->
                output.writeSquigSite(site)
                output.writeInt(entries.size)
                var budget = MAX_BOOK_CHARS
                for (entry in entries) {
                    budget -= entry.checkedSquigSize()
                    require(entry.site == site && budget >= 0)
                    output.writeSquigEntry(entry)
                }
            }
        } catch (_: Exception) {
            // An invalid refresh or a full cache must leave the previous snapshot available.
        }
    }

    private fun fileFor(site: SquigReviewerSite) =
        File(directory, squigStorageKey("${site.baseUrl}/${site.dataPath}") + EXTENSION)

    private companion object {
        const val EXTENSION = ".squig-v1.gz"
        const val MAX_ROWS = 20_000
        const val MAX_TOTAL_ROWS = 200_000
        const val MAX_BYTES = 4_194_304L
        const val MAX_BOOK_CHARS = 2_000_000
        const val MAX_CATALOG_CHARS = 12_000_000
    }
}

// Phone books and individually saved curves share the same validated reviewer and row format.
private val SUBDOMAIN = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
private val BASE = Regex("https://(?:${SUBDOMAIN.pattern}\\.)?squig\\.link(?:/[A-Za-z0-9_-]+)*")
private val PATH = Regex("[A-Za-z0-9_-]+(?:/[A-Za-z0-9_-]+)*")

internal fun SquigReviewerSite.validSquigSite() =
    SUBDOMAIN.matches(subdomain) && displayName.length <= 512 &&
        baseUrl.length <= 512 && BASE.matches(baseUrl) && dataPath.length <= 256 && PATH.matches(dataPath)

internal fun SquigPhoneEntry.checkedSquigSize(): Int {
    require(model.isNotBlank() && fileKey.isNotBlank())
    require(brand.length <= 512 && model.length <= 512 && suffix.length <= 512 && fileKey.length <= 512)
    return brand.length + model.length + fileKey.length + suffix.length
}

internal fun DataInputStream.readSquigSite() = SquigReviewerSite(
    readUTF(), readUTF(), readUTF(), readUTF(), SquigSiteOrigin.valueOf(readUTF()),
).also { require(it.validSquigSite()) }

internal fun DataOutputStream.writeSquigSite(site: SquigReviewerSite) {
    writeUTF(site.subdomain)
    writeUTF(site.displayName)
    writeUTF(site.baseUrl)
    writeUTF(site.dataPath)
    writeUTF(site.origin.name)
}

internal fun DataInputStream.readSquigEntry(site: SquigReviewerSite) =
    SquigPhoneEntry(site, readUTF(), readUTF(), readUTF(), readUTF())

internal fun DataOutputStream.writeSquigEntry(entry: SquigPhoneEntry) {
    writeUTF(entry.brand)
    writeUTF(entry.model)
    writeUTF(entry.fileKey)
    writeUTF(entry.suffix)
}

internal fun squigStorageKey(key: String): String =
    MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }

internal fun <T> File.readSquigData(maxBytes: Long, read: (DataInputStream) -> T): T {
    require(Files.isRegularFile(toPath(), NOFOLLOW_LINKS) && length() in 1L..maxBytes)
    return inputStream().buffered().use { stream ->
        DataInputStream(GZIPInputStream(stream).buffered()).use { input ->
            val value = read(input)
            // Read through the gzip trailer so a damaged file cannot contribute partial results.
            require(input.read() == -1)
            value
        }
    }
}

internal fun File.writeSquigData(maxBytes: Long, write: (DataOutputStream) -> Unit) {
    val directory = requireNotNull(absoluteFile.parentFile)
    directory.mkdirs()
    val tmp = File.createTempFile("squig", ".tmp", directory)
    try {
        tmp.outputStream().buffered().use { stream ->
            DataOutputStream(GZIPOutputStream(stream).buffered()).use(write)
        }
        require(tmp.length() in 1L..maxBytes)
        Files.move(tmp.toPath(), toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    } finally {
        tmp.delete()
    }
}
