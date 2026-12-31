package app.dazzit.player.core.dsp

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/** User-selected graphs survive catalog refreshes and keep the crawler's normalized samples. */
internal class SquigDownloads(private val directory: File, private val targets: Boolean) {
    private val extension = if (targets) ".target-v1.gz" else ".model-v1.gz"

    private fun fileFor(entry: SquigPhoneEntry) =
        File(directory, squigStorageKey(entry.uniqueId) + extension)

    fun entries(): List<SquigPhoneEntry> =
        directory.listFiles { _, name -> name.endsWith(extension) }.orEmpty()
            .mapNotNull { read(it, null) }

    fun save(entry: SquigPhoneEntry, curve: SquigFrCurve) {
        require(entry.site.validSquigSite())
        entry.checkedSquigSize()
        require(curve.id == entry.uniqueId && curve.points.size in 2..MAX_POINTS)
        fileFor(entry).writeSquigData(MAX_BYTES) { output ->
            output.writeBoolean(targets)
            output.writeSquigSite(entry.site)
            output.writeSquigEntry(entry)
            output.writeInt(curve.points.size)
            var last = 0f
            for (point in curve.points) {
                validate(last, point.freqHz, point.db)
                output.writeFloat(point.freqHz)
                output.writeFloat(point.db)
                last = point.freqHz
            }
        }
    }

    fun load(entry: SquigPhoneEntry): SquigFrCurve? {
        val points = mutableListOf<FrPoint>()
        val saved = read(fileFor(entry), points) ?: return null
        if (saved.uniqueId != entry.uniqueId) return null
        return SquigFrCurve(
            saved.uniqueId, if (targets) saved.model else saved.displayLabel, saved.site.host, points, targets,
        )
    }

    fun remove(entry: SquigPhoneEntry): Boolean {
        val file = fileFor(entry)
        return Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && file.delete()
    }

    // Listing also validates each graph, without retaining every point in memory.
    private fun read(file: File, points: MutableList<FrPoint>?): SquigPhoneEntry? = try {
        file.readSquigData(MAX_BYTES) { input ->
            require(input.readBoolean() == targets)
            val entry = input.readSquigEntry(input.readSquigSite())
            entry.checkedSquigSize()
            require(file == fileFor(entry))
            val count = input.readInt()
            require(count in 2..MAX_POINTS)
            var last = 0f
            repeat(count) {
                val hz = input.readFloat()
                val db = input.readFloat()
                validate(last, hz, db)
                points?.add(FrPoint(hz, db))
                last = hz
            }
            entry
        }
    } catch (_: Exception) {
        null
    }

    private fun validate(last: Float, hz: Float, db: Float) {
        // Input range is -120 to +160 dB before subtraction of the reference at 1 kHz.
        require(hz in 1f..40_000f && hz > last && db in -280f..280f)
    }

    private companion object {
        const val MAX_POINTS = 50_000
        const val MAX_BYTES = 512L * 1024L
    }
}
