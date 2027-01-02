package app.dazzit.player.hardware

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile

/**
 * Rewrites the tag list of MP4-family audio (M4A, M4B, ALAC). Layout follows ISO/IEC 14496-12.
 * Tags live inside `moov`; when that changes size, the audio positions stored after it move with it.
 */
internal object Mp4TagPatcher {
    private const val MAX_MOOV_BYTES = 64L * 1024 * 1024
    private const val TEXT = 1
    private const val COMMENT = "\u00A9cmt"
    private const val JPEG = 13
    private const val PNG = 14

    private class TopBox(val type: String, val start: Long, val headerSize: Int, val end: Long)
    private class Box(val type: String, val start: Int, val body: Int, val end: Int)

    /** Skip media data, even when moov is at the end of the file. */
    fun readComment(input: InputStream): String {
        repeat(65_536) {
            val head = input.tagBytes(8)
            val type = String(head, 4, 4, Charsets.ISO_8859_1)
            var size = readInt32Be(head, 0).toLong() and 0xFFFFFFFFL
            var header = 8
            if (size == 1L) {
                size = readInt64(input.tagBytes(8), 0)
                header = 16
            }
            if (size < header || type == "moof" || type == "meta") unsafeTags("Unsupported MP4 layout")
            if (type != "moov") {
                input.skipTagBytes(size - header)
            } else {
                if (size - header > MAX_MOOV_BYTES) unsafeTags("Tags in this file are too large")
                val data = input.tagBytes((size - header).toInt())
                fun List<Box>.child(name: String): Box? {
                    val found = filter { it.type == name }
                    if (found.size > 1) unsafeTags("Unusual MP4 layout")
                    return found.singleOrNull()
                }
                val udta = boxes(data, 0, data.size).child("udta") ?: return ""
                val meta = boxes(data, udta.body, udta.end).child("meta") ?: return ""
                val items = metaChildren(data, meta.body, meta.end).second.child("ilst") ?: return ""
                return userComment(data, boxes(data, items.body, items.end))
            }
        }
        unsafeTags("Unusual MP4 layout")
    }

    private fun userComment(data: ByteArray, items: List<Box>): String {
        val comments = items.filter { it.type == COMMENT }
        if (comments.isEmpty()) return ""
        val item = comments.singleOrNull() ?: unsafeTags("This song has several comments")
        val value = boxes(data, item.body, item.end).singleOrNull()
        if (value == null || value.type != "data" || value.end - value.body < 8 || value.end != item.end) {
            unsafeTags("Can't read this comment")
        }
        val charset = when (readInt32Be(data, value.body)) {
            TEXT -> Charsets.UTF_8
            2 -> Charsets.UTF_16
            else -> unsafeTags("Can't read this comment")
        }
        return decodeTagString(data, value.body + 8, value.end - value.body - 8, charset).trimEnd('\u0000')
    }

    fun patch(source: File, dest: File, edit: TagEdit) {
        RandomAccessFile(source, "r").use { input ->
            val top = topBoxes(input)
            if (top.any { it.type == "moof" || it.type == "meta" }) unsafeTags("Streaming-style MP4 files can't be edited")
            val moov = top.singleOrNull { it.type == "moov" } ?: unsafeTags("This MP4 file has no track information")
            val bodySize = moov.end - moov.start - moov.headerSize
            if (bodySize > MAX_MOOV_BYTES) unsafeTags("Tags in this file are too large")
            val oldBody = ByteArray(bodySize.toInt())
            input.seek(moov.start + moov.headerSize)
            input.readFully(oldBody)

            val newBody = rebuildMoov(oldBody, edit)
            val shift = 8L + newBody.size - (moov.end - moov.start)
            val moved = moveAudioPositions(newBody, moov.end, shift)

            dest.outputStream().buffered(64 * 1024).use { out ->
                copyRange(input, out, 0, moov.start)
                out.write(int32Be(8 + newBody.size))
                out.write("moov".toByteArray(Charsets.ISO_8859_1))
                out.write(newBody)
                copyRange(input, out, moov.end, input.length())
            }
            verify(input, dest, moved)
        }
    }

    private fun topBoxes(input: RandomAccessFile): List<TopBox> {
        val length = input.length()
        val boxes = mutableListOf<TopBox>()
        var pos = 0L
        while (pos < length) {
            if (length - pos < 8) unsafeTags("This MP4 file is damaged")
            input.seek(pos)
            var size = input.readInt().toLong() and 0xFFFFFFFFL
            val type = ByteArray(4).also(input::readFully).toString(Charsets.ISO_8859_1)
            var header = 8
            if (size == 1L) {
                if (length - pos < 16) unsafeTags("This MP4 file is damaged")
                size = input.readLong()
                header = 16
            } else if (size == 0L) {
                size = length - pos
            }
            if (size < header || size > length - pos) unsafeTags("This MP4 file is damaged or cut short")
            boxes += TopBox(type, pos, header, pos + size)
            pos += size
        }
        return boxes
    }

    /** Child boxes in [from] until [to]. Stops early at a QuickTime zero terminator, which callers keep as is. */
    private fun boxes(data: ByteArray, from: Int, to: Int): List<Box> {
        val out = mutableListOf<Box>()
        var pos = from
        while (to - pos >= 8) {
            var size = readInt32Be(data, pos).toLong() and 0xFFFFFFFFL
            if (size == 0L) break
            var body = pos + 8
            if (size == 1L) {
                if (to - pos < 16) unsafeTags("This MP4 file is damaged")
                size = readInt64(data, pos + 8)
                body = pos + 16
            }
            if (size < body - pos || size > to - pos) unsafeTags("This MP4 file is damaged")
            out += Box(String(data, pos + 4, 4, Charsets.ISO_8859_1), pos, body, pos + size.toInt())
            pos += size.toInt()
        }
        return out
    }

    private fun rebuildMoov(data: ByteArray, edit: TagEdit): ByteArray {
        val children = boxes(data, 0, data.size)
        if (children.any { it.type == "mvex" || it.type == "cmov" }) unsafeTags("Streaming-style MP4 files can't be edited")
        return replaceChild(data, 0, data.size, children, "udta") { box ->
            if (box == null) rebuildUdta(ByteArray(0), 0, 0, edit) else rebuildUdta(data, box.body, box.end, edit)
        }
    }

    private fun rebuildUdta(data: ByteArray, from: Int, to: Int, edit: TagEdit): ByteArray =
        replaceChild(data, from, to, boxes(data, from, to), "meta") { box ->
            if (box == null) newMeta(edit) else rebuildMeta(data, box.body, box.end, edit)
        }

    /** Copies every child as is, apart from the one [type] box, which is rebuilt in place or added at the end. */
    private fun replaceChild(
        data: ByteArray,
        from: Int,
        to: Int,
        children: List<Box>,
        type: String,
        rebuild: (Box?) -> ByteArray,
    ): ByteArray {
        if (children.count { it.type == type } > 1) unsafeTags("This MP4 file has an unusual layout")
        val out = ByteArrayOutputStream(to - from + 1024)
        children.forEach { child ->
            if (child.type == type) out.write(box(type, rebuild(child)))
            else out.write(data, child.start, child.end - child.start)
        }
        if (children.none { it.type == type }) out.write(box(type, rebuild(null)))
        val tail = children.lastOrNull()?.end ?: from
        out.write(data, tail, to - tail)
        return out.toByteArray()
    }

    private fun newMeta(edit: TagEdit): ByteArray {
        val handler = ByteArray(8) + "mdirappl".toByteArray(Charsets.ISO_8859_1) + ByteArray(9)
        return ByteArray(4) + box("hdlr", handler) + box("ilst", rebuildItems(ByteArray(0), 0, 0, edit))
    }

    private fun metaChildren(data: ByteArray, from: Int, to: Int): Pair<Int, List<Box>> {
        fun typeAt(offset: Int) =
            if (offset + 4 <= to) String(data, offset, 4, Charsets.ISO_8859_1) else ""
        // MP4 puts 4 version bytes before the first child; older QuickTime files don't.
        val prefix = when ("hdlr") {
            typeAt(from + 8) -> 4
            typeAt(from + 4) -> 0
            else -> unsafeTags("Tags in this MP4 file use an unknown layout")
        }
        val children = boxes(data, from + prefix, to).filterNot { it.type == "free" }
        val handler = children.singleOrNull { it.type == "hdlr" } ?: unsafeTags("Unknown MP4 layout")
        if (children.count { it.type == "ilst" } > 1) unsafeTags("Unusual MP4 layout")
        if (typeAt(handler.body + 8) != "mdir" || children.any { it.type == "iloc" }) {
            unsafeTags("Tags in this MP4 file use an unknown layout")
        }
        return prefix to children
    }

    private fun rebuildMeta(data: ByteArray, from: Int, to: Int, edit: TagEdit): ByteArray {
        val (prefix, children) = metaChildren(data, from, to)
        val out = ByteArrayOutputStream()
        out.write(data, from, prefix)
        children.filterNot { it.type == "ilst" }.forEach { out.write(data, it.start, it.end - it.start) }
        val items = children.firstOrNull { it.type == "ilst" }
        out.write(box("ilst", rebuildItems(data, items?.body ?: 0, items?.end ?: 0, edit)))
        return out.toByteArray()
    }

    private fun rebuildItems(data: ByteArray, from: Int, to: Int, edit: TagEdit): ByteArray {
        val items = boxes(data, from, to)
        val replaced = mutableSetOf<String>()
        val added = ByteArrayOutputStream()
        fun text(type: String, value: String?, vararg aliases: String) {
            if (value == null) return
            replaced += type
            replaced += aliases
            if (value.isNotBlank()) added.write(item(type, TEXT, value.toByteArray(Charsets.UTF_8)))
        }
        fun numbering(type: String, size: Int, number: Int?, total: Int?) {
            if (number == null && total == null) return
            val old = items.firstOrNull { it.type == type }?.let { itemValue(data, it) }
            fun half(at: Int) = if (old == null || old.size < at + 2) 0
            else ((old[at].toInt() and 0xFF) shl 8) or (old[at + 1].toInt() and 0xFF)
            val n = (number ?: half(2)).coerceIn(0, 0xFFFF)
            val t = (total ?: half(4)).coerceIn(0, 0xFFFF)
            replaced += type
            if (n == 0 && t == 0) return
            val value = ByteArray(size)
            value[2] = (n shr 8).toByte()
            value[3] = n.toByte()
            value[4] = (t shr 8).toByte()
            value[5] = t.toByte()
            added.write(item(type, 0, value))
        }
        text("\u00A9nam", edit.title)
        text("\u00A9ART", edit.artist)
        text("\u00A9alb", edit.album)
        text("aART", edit.albumArtist)
        text("\u00A9gen", edit.genre, "gnre")
        text("\u00A9day", edit.year)
        if (edit.comment != null) userComment(data, items)
        text(COMMENT, edit.comment)
        edit.lyrics?.let { lyrics ->
            val type = "\u00A9lyr"
            replaced += type
            var found = false
            val replacement = if (lyrics.isBlank()) ByteArray(0)
                else box("data", int32Be(TEXT) + ByteArray(4) + lyrics.toByteArray())
            for (entry in items.filter { it.type == type }) {
                val kept = ByteArrayOutputStream()
                val parts = boxes(data, entry.body, entry.end)
                if (parts.lastOrNull()?.end != entry.end) unsafeTags("Can't safely copy these lyrics")
                for (part in parts) {
                    // Replace only the default locale. Other languages may share the same item.
                    if (part.type == "data" && part.end - part.body >= 8 && readInt32Be(data, part.body + 4) == 0) {
                        if (!edit.replaceLyrics) throw ExistingLyricsException()
                        if (found || readInt32Be(data, part.body) !in 1..2) unsafeTags("Can't safely replace these lyrics")
                        found = true
                        kept.write(replacement)
                    } else kept.write(data, part.start, part.end - part.start)
                }
                if (kept.size() > 0) added.write(box(type, kept.toByteArray()))
            }
            if (!found && replacement.isNotEmpty()) added.write(box(type, replacement))
        }
        numbering("trkn", 8, edit.track, edit.trackTotal)
        numbering("disk", 6, edit.disc, edit.discTotal)
        edit.cover?.let {
            replaced += "covr"
            added.write(item("covr", if (imageMime(it) == "image/png") PNG else JPEG, it))
        }
        val out = ByteArrayOutputStream()
        items.filterNot { it.type in replaced }.forEach { out.write(data, it.start, it.end - it.start) }
        added.writeTo(out)
        return out.toByteArray()
    }

    private fun itemValue(data: ByteArray, item: Box): ByteArray? =
        boxes(data, item.body, item.end).firstOrNull { it.type == "data" && it.end - it.body >= 8 }
            ?.let { data.copyOfRange(it.body + 8, it.end) }

    private fun item(type: String, valueType: Int, value: ByteArray): ByteArray =
        box(type, box("data", int32Be(valueType) + ByteArray(4) + value))

    private fun box(type: String, body: ByteArray): ByteArray =
        int32Be(8 + body.size) + type.toByteArray(Charsets.ISO_8859_1) + body

    /** Updates every chunk position past [boundary] in place. Returns old and new positions for checking. */
    private fun moveAudioPositions(moov: ByteArray, boundary: Long, shift: Long): List<Pair<Long, Long>> {
        val moved = mutableListOf<Pair<Long, Long>>()
        fun inside(parents: List<Box>, type: String) =
            parents.flatMap { boxes(moov, it.body, it.end) }.filter { it.type == type }
        val tracks = boxes(moov, 0, moov.size).filter { it.type == "trak" }
        val tables = listOf("mdia", "minf", "stbl").fold(tracks, ::inside)
            .flatMap { boxes(moov, it.body, it.end) }
        if (tables.any { it.type == "saio" }) unsafeTags("Protected files can't be edited")
        tables.filter { it.type == "stco" || it.type == "co64" }.forEach { table ->
            val width = if (table.type == "co64") 8 else 4
            if (table.end - table.body < 8) unsafeTags("This MP4 file is damaged")
            val count = readInt32Be(moov, table.body + 4)
            if (count < 0 || count.toLong() * width > table.end - table.body - 8) unsafeTags("This MP4 file is damaged")
            repeat(count) { i ->
                val at = table.body + 8 + i * width
                val old = if (width == 8) readInt64(moov, at) else readInt32Be(moov, at).toLong() and 0xFFFFFFFFL
                val new = if (old >= boundary) old + shift else old
                if (width == 8) {
                    int32Be((new ushr 32).toInt()).copyInto(moov, at)
                    int32Be(new.toInt()).copyInto(moov, at + 4)
                } else {
                    if (new > 0xFFFFFFFFL) unsafeTags("This file is too large to edit")
                    int32Be(new.toInt()).copyInto(moov, at)
                }
                moved += old to new
            }
        }
        return moved
    }

    /** Spot-checks that the rewritten positions still point at the same audio before the original is replaced. */
    private fun verify(source: RandomAccessFile, dest: File, moved: List<Pair<Long, Long>>) {
        RandomAccessFile(dest, "r").use { patched ->
            val step = (moved.size / 256).coerceAtLeast(1)
            (moved.indices step step).map { moved[it] }.plus(listOfNotNull(moved.lastOrNull())).forEach { (old, new) ->
                val size = minOf(32L, source.length() - old).toInt()
                if (size <= 0) return@forEach
                val before = ByteArray(size)
                val after = ByteArray(size)
                source.seek(old)
                source.readFully(before)
                if (new + size > patched.length()) unsafeTags("The edited file failed its check")
                patched.seek(new)
                patched.readFully(after)
                if (!before.contentEquals(after)) unsafeTags("The edited file failed its check")
            }
        }
    }

    private fun copyRange(input: RandomAccessFile, out: OutputStream, from: Long, to: Long) {
        input.seek(from)
        val buffer = ByteArray(64 * 1024)
        var left = to - from
        while (left > 0) {
            val read = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (read < 0) unsafeTags("This file is cut short")
            out.write(buffer, 0, read)
            left -= read
        }
    }

    private fun readInt64(data: ByteArray, offset: Int): Long =
        (readInt32Be(data, offset).toLong() shl 32) or (readInt32Be(data, offset + 4).toLong() and 0xFFFFFFFFL)
}
