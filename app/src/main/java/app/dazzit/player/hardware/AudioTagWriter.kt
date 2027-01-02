package app.dazzit.player.hardware

import android.app.RecoverableSecurityException
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class TagWriteResult(
    val succeeded: Boolean,
    val writtenSidecarUri: String? = null,
    val writtenEmbedded: Boolean = false,
    val recoverableIntent: IntentSender? = null,
    val needsPermission: Boolean = false,
    val recoveryPath: String? = null,
    val message: String,
    val lyricsConflict: Boolean = false,
)

private val lyricsConflict = TagWriteResult(false, message = "Lyrics already exist", lyricsConflict = true)

/**
 * Pure Kotlin audio container tag writer & LRC sidecar writer.
 * Supports:
 * - Separate `.lrc` sidecar writing beside local files (`file://`), writable SAF trees, or app Lyrics folder.
 * - Embedded tags in MP3, WAV and DSF (ID3v2), FLAC, Ogg Vorbis, Opus, and MP4 audio (M4A, M4B, ALAC).
 */
object AudioTagWriter {

    suspend fun writeLrcSidecar(
        context: Context,
        audioUri: Uri?,
        lrcText: String,
        trackId: String = audioUri.toString(),
        replaceExisting: Boolean = true,
    ): TagWriteResult = withContext(Dispatchers.IO) {
        if (lrcText.isBlank()) {
            return@withContext TagWriteResult(succeeded = false, message = "Lyrics text empty")
        }
        val lrcBytes = lrcText.toByteArray(Charsets.UTF_8)

        // Streams have no writable song file. Use the same per-song folder and binding as local fallbacks.
        if (audioUri == null) return@withContext writeLrcAppFallback(context, "Lyrics", trackId, lrcBytes, replaceExisting)

        // 1. Direct file:// sibling .lrc
        if (audioUri.scheme.equals("file", ignoreCase = true)) {
            val audioFile = audioUri.path?.let { File(it) }
            val parent = audioFile?.parentFile
            if (audioFile != null && parent != null && parent.canWrite()) {
                val baseName = audioFile.nameWithoutExtension.ifBlank { "lyrics" }
                val lrcFile = File(parent, "$baseName.lrc")
                return@withContext try {
                    writeSidecar(lrcFile, lrcBytes, replaceExisting)
                    TagWriteResult(
                        succeeded = true,
                        writtenSidecarUri = Uri.fromFile(lrcFile).toString(),
                        message = "Saved ${lrcFile.name}",
                    )
                } catch (_: ExistingLyricsException) {
                    lyricsConflict
                } catch (e: Exception) {
                    writeLrcAppFallback(context, baseName, trackId, lrcBytes, replaceExisting)
                }
            }
        }

        // 2. SAF DocumentUri sibling if backed by persisted tree
        val displayName = queryDisplayName(context, audioUri)
        val baseName = displayName.substringBeforeLast('.', displayName).ifBlank { "lyrics" }
        val targetName = "$baseName.lrc"

        if (DocumentsContract.isDocumentUri(context, audioUri)) {
            val docId = runCatching { DocumentsContract.getDocumentId(audioUri) }.getOrNull()
            val slashIdx = docId?.lastIndexOf('/') ?: -1
            if (docId != null && slashIdx > 0) {
                val folderDocId = docId.substring(0, slashIdx)
                val parentUri = runCatching {
                    DocumentsContract.buildDocumentUriUsingTree(audioUri, folderDocId)
                }.getOrNull()
                if (parentUri != null) {
                    val existingSib = runCatching {
                        DocumentsContract.buildDocumentUriUsingTree(audioUri, "$folderDocId/$targetName")
                    }.getOrNull()
                    val resolver = context.contentResolver
                    val existing = existingSib?.takeIf { sibling ->
                        runCatching {
                            resolver.query(sibling, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                                ?.use { it.moveToFirst() && it.getString(0) == targetName } == true
                        }.getOrDefault(false)
                    }
                    if (existing != null && !replaceExisting) return@withContext lyricsConflict
                    val target = existing ?: runCatching {
                        DocumentsContract.createDocument(resolver, parentUri, "application/octet-stream", targetName)
                    }.getOrNull()
                    if (target != null && target != audioUri) {
                        try {
                            writeDocument(context, target, lrcBytes)
                            return@withContext TagWriteResult(true, writtenSidecarUri = target.toString(),
                                message = "Saved $targetName beside track")
                        } catch (e: RecoveryRequired) {
                            return@withContext TagWriteResult(false, recoveryPath = e.original.path,
                                message = "Restore lyrics from ${e.original.path}")
                        } catch (e: Exception) {
                            if (existing == null) {
                                runCatching { DocumentsContract.deleteDocument(resolver, target) }
                            }
                            if (e !is SecurityException) {
                                return@withContext TagWriteResult(false, message = "Couldn’t save separate lyrics")
                            }
                        }
                    }
                }
            }
        }

        // 3. Fallback to app-specific external Lyrics directory + customLrcUris binding
        writeLrcAppFallback(context, baseName, trackId, lrcBytes, replaceExisting)
    }

    // Old bindings still point to their original files until a new save succeeds.
    internal fun fallbackLyricsName(baseName: String, trackId: String): String {
        val safeName = baseName.replace(Regex("""[\\/:*?"<>|]"""), "_").take(70).ifBlank { "lyrics" }
        val suffix = MetadataAndArtResolver.sha256Hex(trackId).take(24)
        return "$safeName-$suffix.lrc"
    }

    private fun writeSidecar(file: File, bytes: ByteArray, replaceExisting: Boolean) {
        if (replaceExisting) return writeLocalBytes(file, bytes)
        // Create exclusively, even if another writer got here after the menu opened.
        try {
            bytes.inputStream().use { Files.copy(it, file.toPath()) }
        } catch (_: java.nio.file.FileAlreadyExistsException) {
            throw ExistingLyricsException()
        }
    }

    private fun writeLrcAppFallback(
        context: Context,
        baseName: String,
        trackId: String,
        lrcBytes: ByteArray,
        replaceExisting: Boolean,
    ): TagWriteResult {
        val dir = context.getExternalFilesDir("Lyrics") ?: File(context.filesDir, "lyrics_sidecars")
        if (!dir.exists()) dir.mkdirs()
        val outFile = File(dir, fallbackLyricsName(baseName, trackId))
        return try {
            writeSidecar(outFile, lrcBytes, replaceExisting)
            TagWriteResult(
                succeeded = true,
                writtenSidecarUri = Uri.fromFile(outFile).toString(),
                message = "Saved ${outFile.name} in app Lyrics folder",
            )
        } catch (_: ExistingLyricsException) {
            lyricsConflict
        } catch (e: Exception) {
            TagWriteResult(succeeded = false, message = e.message ?: "Failed saving LRC")
        }
    }

    suspend fun writeEmbeddedAttributes(
        context: Context,
        audioUri: Uri,
        title: String? = null,
        artist: String? = null,
        album: String? = null,
        coverBytes: ByteArray? = null,
        lyricsText: String? = null,
    ): TagWriteResult = writeTags(
        context, audioUri,
        TagEdit(title = title, artist = artist, album = album, cover = coverBytes, lyrics = lyricsText),
    )

    /** Builds and checks an edited copy first, so the song file is only replaced once the new one is complete. */
    suspend fun writeTags(
        context: Context,
        audioUri: Uri,
        edit: TagEdit,
        canReplace: () -> Boolean = { true },
    ): TagWriteResult = withContext(Dispatchers.IO) {
        if (edit.isEmpty) return@withContext TagWriteResult(succeeded = false, message = "No tag changes requested")
        val localFile = audioUri.takeIf { it.scheme.equals("file", ignoreCase = true) }?.path?.let(::File)
        val scratch = mutableListOf<File>()
        try {
            val original = localFile ?: backupFile(context).also(scratch::add).also { copy ->
                val input = context.contentResolver.openInputStream(audioUri)
                    ?: return@withContext TagWriteResult(succeeded = false, message = "Can't open this file")
                input.use { src -> copy.outputStream().use(src::copyTo) }
            }
            val patched = File.createTempFile("dazzit_tag_", ".tmp", context.cacheDir).also(scratch::add)
            patchFile(original, patched, edit)
            fun checkTarget() {
                if (!canReplace()) throw IOException("This song is loaded in the player")
            }
            if (localFile != null) {
                replaceLocalFile(localFile, patched::inputStream, ::checkTarget)
            } else {
                checkTarget()
                replaceDocument(context, audioUri, patched, original)
            }
            TagWriteResult(succeeded = true, writtenEmbedded = true, message = "Updated embedded audio tags")
        } catch (_: ExistingLyricsException) {
            lyricsConflict
        } catch (failure: RecoveryRequired) {
            scratch.remove(failure.original)
            TagWriteResult(false, recoveryPath = failure.original.path,
                message = "Save and restore failed. Original saved at ${failure.original.path}")
        } catch (sec: SecurityException) {
            TagWriteResult(
                succeeded = false,
                needsPermission = true,
                recoverableIntent = if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
                    sec.userAction.actionIntent.intentSender
                } else {
                    writePermissionRequest(context, listOf(audioUri))
                },
                message = "Android needs your permission to edit this file",
            )
        } catch (e: Exception) {
            TagWriteResult(succeeded = false, message = e.message ?: "Can't edit this file")
        } finally {
            scratch.forEach(File::delete)
        }
    }

    /** Android 11+ asks once for a whole group of songs. Null when these files can't be unlocked that way. */
    fun writePermissionRequest(context: Context, uris: List<Uri>): IntentSender? =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || uris.isEmpty()) null
        else runCatching { MediaStore.createWriteRequest(context.contentResolver, uris).intentSender }.getOrNull()

    private fun backupFile(context: Context): File {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "Tag recovery")
        dir.mkdirs()
        return File.createTempFile("original_", ".bak", dir)
    }

    internal fun writeLocalBytes(target: File, bytes: ByteArray) =
        replaceLocalFile(target, { bytes.inputStream() }) {}

    internal fun replaceLocalFile(target: File, source: () -> InputStream, checkTarget: () -> Unit) {
        val sibling = File.createTempFile(".dazzit_swap_", ".tmp", target.absoluteFile.parentFile)
        try {
            sibling.outputStream().use { out ->
                source().use { it.copyTo(out) }
                out.fd.sync()
            }
            verify(source, sibling::inputStream)
            checkTarget()
            Files.move(sibling.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            sibling.delete()
        }
    }

    internal fun writeDocument(context: Context, uri: Uri, bytes: ByteArray) {
        if (uri.scheme == "file") return writeLocalBytes(File(requireNotNull(uri.path)), bytes)
        val staged = File.createTempFile("export_", ".tmp", context.cacheDir)
        var backup: File? = null
        try {
            staged.writeBytes(bytes)
            verify({ bytes.inputStream() }, staged::inputStream)
            val original = backupFile(context).also { backup = it }
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Can't read this file")
            input.use { src -> original.outputStream().use(src::copyTo) }
            replaceDocument(context, uri, staged, original)
        } catch (failure: RecoveryRequired) {
            backup = null
            throw failure
        } finally {
            backup?.delete()
            staged.delete()
        }
    }

    private fun replaceDocument(context: Context, uri: Uri, staged: File, original: File) {
        val resolver = context.contentResolver
        overwrite(staged, original, {
            resolver.openInputStream(uri) ?: throw IOException("Can't verify the saved file")
        }) {
            // A provider must support seeking. Never open the original with w or wt.
            val stream = resolver.openOutputStream(uri, "rw") ?: throw IOException("Can't open this file")
            if (stream !is FileOutputStream) {
                stream.close()
                throw IOException("Can't safely replace this file")
            }
            stream
        }
    }

    /** Writes over the song in place, putting the original back if that fails part way. */
    internal class RecoveryRequired(val original: File, cause: Exception) : IOException(cause)

    private fun verify(source: () -> InputStream, read: () -> InputStream, prefixOnly: Boolean = false) {
        source().use { src ->
            java.io.DataInputStream(read().buffered()).use { dst ->
                val a = ByteArray(65536)
                val b = ByteArray(a.size)
                while (true) {
                    val n = src.read(a)
                    if (n < 0) break
                    dst.readFully(b, 0, n)
                    if (!a.contentEquals(b)) throw IOException("Saved file differs from staged data")
                }
                if (!prefixOnly && dst.read() != -1) throw IOException("Unexpected trailing data")
            }
        }
    }

    internal fun overwrite(patched: File, backup: File, read: () -> InputStream, open: () -> OutputStream?) {
        fun output() = open() ?: throw IOException("Can't open this file")
        fun write(file: File, stream: OutputStream) {
            stream.use { dst ->
                val channel = (dst as? FileOutputStream)?.channel
                channel?.position(0)
                file.inputStream().use { it.copyTo(dst) }
                dst.flush()
                if (channel != null) {
                    channel.force(true)
                    // Do not shorten the old file until all replacement bytes are readable.
                    verify(file::inputStream, read, prefixOnly = true)
                    if (channel.size() > file.length()) channel.truncate(file.length())
                }
            }
            verify(file::inputStream, read)
        }
        // An open failure must not trigger a second attempt or a spurious recovery warning.
        val out = output()
        if (out is FileOutputStream) {
            try {
                if (out.channel.size() != backup.length()) throw IOException("File changed before saving")
                verify(backup::inputStream, read)
            } catch (failure: Exception) {
                out.close()
                throw failure
            }
        }
        try {
            write(patched, out)
        } catch (e: Exception) {
            try {
                write(backup, output())
            } catch (restore: Exception) {
                throw RecoveryRequired(backup, restore)
            }
            throw e
        }
    }

    /** Writes an edited copy of [source] to [dest]. Throws, leaving [source] alone, when the file can't be edited safely. */
    internal fun patchFile(source: File, dest: File, edit: TagEdit) {
        val head = source.inputStream().use { it.readUpTo(12) }
        fun has(at: Int, magic: String) =
            head.size >= at + magic.length && String(head, at, magic.length, Charsets.ISO_8859_1) == magic
        when {
            has(4, "ftyp") -> return Mp4TagPatcher.patch(source, dest, edit)
            has(0, "RIFF") && has(8, "WAVE") -> return patchWav(source, dest, edit)
            has(0, "DSD ") -> return patchDsf(source, dest, edit)
        }
        source.inputStream().buffered(64 * 1024).use { input ->
            dest.outputStream().buffered(64 * 1024).use { out ->
                when {
                    has(0, "fLaC") -> patchFlac(input, out, edit)
                    has(0, "OggS") -> OggTagPatcher.patch(input, out, edit)
                    has(0, "ID3") || isMpegFrame(head) -> {
                        val frames = readId3(input, has(0, "ID3"))
                        val audio = input.readUpTo(4)
                        if (!isMpegFrame(audio)) unsafeTags("This file has no supported MPEG audio")
                        out.write(buildEditedId3(frames, edit))
                        out.write(audio)
                        input.copyTo(out)
                    }
                    else -> unsafeTags("This file type can't hold tags")
                }
            }
        }
    }

    /** In-memory form of [patchFile]; null when the bytes can't be edited safely. */
    internal fun patchAudioBytesByHeader(
        original: ByteArray,
        title: String? = null,
        artist: String? = null,
        album: String? = null,
        coverBytes: ByteArray? = null,
        lyricsText: String? = null,
    ): ByteArray? = patchBytes(
        original, TagEdit(title = title, artist = artist, album = album, cover = coverBytes, lyrics = lyricsText),
    )

    internal fun patchBytes(original: ByteArray, edit: TagEdit): ByteArray? {
        val source = File.createTempFile("dazzit_tag_", ".src")
        val dest = File.createTempFile("dazzit_tag_", ".out")
        return try {
            source.writeBytes(original)
            patchFile(source, dest, edit)
            dest.readBytes()
        } catch (_: TagFormatException) {
            null
        } finally {
            source.delete()
            dest.delete()
        }
    }

    // ---- FLAC ----

    private fun patchFlac(input: InputStream, out: OutputStream, edit: TagEdit) {
        input.readUpTo(4)
        val blocks = mutableListOf<Pair<Int, ByteArray>>()
        var comments: VorbisComments? = null
        var metadataBytes = 0
        val pictures = mutableListOf<ByteArray>()
        var last = false
        while (!last) {
            val header = input.readUpTo(4)
            if (header.size < 4) unsafeTags("This FLAC file is damaged")
            last = (header[0].toInt() and 0x80) != 0
            val size = readInt32Be(header, 0) and 0xFFFFFF
            metadataBytes += size + 4
            if (metadataBytes > MAX_METADATA_BLOCK_BYTES) unsafeTags("Tags in this file are too large")
            val body = input.readUpTo(size)
            if (body.size < size) unsafeTags("This FLAC file is damaged")
            when (val type = header[0].toInt() and 0x7F) {
                1 -> Unit // Old padding; fresh padding is added below.
                4 -> {
                    if (comments != null) unsafeTags("Duplicate FLAC comment blocks")
                    comments = VorbisComments.parse(body, 0)
                }
                6 -> pictures += body
                else -> blocks += type to body
            }
        }
        if (blocks.firstOrNull()?.first != 0) unsafeTags("This FLAC file is damaged")
        val edited = comments ?: VorbisComments.empty()
        edited.apply(edit)
        edit.cover?.let { cover ->
            pictures.removeAll(::isMainCover)
            pictures.add(0, encodePictureBlock(cover))
        }
        blocks += 4 to edited.encode()
        pictures.forEach { blocks += 6 to it }
        blocks += 1 to ByteArray(256)
        if (blocks.any { it.second.size > 0xFFFFFF }) unsafeTags("That cover is too large for a FLAC file")
        out.write("fLaC".toByteArray(Charsets.ISO_8859_1))
        blocks.forEachIndexed { i, (type, body) ->
            out.write(int32Be(body.size or ((if (i == blocks.lastIndex) type or 0x80 else type) shl 24)))
            out.write(body)
        }
        input.copyTo(out)
    }

    // ---- WAV and DSF, which carry an ID3v2 tag ----

    private fun patchWav(source: File, dest: File, edit: TagEdit) {
        var frames: Id3Tag? = null
        source.inputStream().buffered(64 * 1024).use { input ->
            dest.outputStream().buffered(64 * 1024).use { out ->
                out.write(input.readUpTo(12))
                var chunks = 0
                while (true) {
                    val header = input.readUpTo(8)
                    if (header.isEmpty()) break
                    if (header.size < 8) unsafeTags("This WAV file is damaged")
                    val size = readInt32Le(header, 4).toLong() and 0xFFFFFFFFL
                    val padding = (size and 1L).toInt()
                    chunks++
                    if (String(header, 0, 4, Charsets.ISO_8859_1).equals("id3 ", ignoreCase = true)) {
                        if (size > MAX_METADATA_BLOCK_BYTES) unsafeTags("Tags in this file are too large")
                        if (frames != null) unsafeTags("Duplicate WAV tags")
                        val body = input.tagBytes(size.toInt()).inputStream()
                        input.tagBytes(padding)
                        frames = readId3(body, hasTag = true)
                        if (body.readBytes().any { it != 0.toByte() }) unsafeTags("Unusual WAV tag layout")
                    } else {
                        out.write(header)
                        if (!copyExactBytes(input, out, size)) unsafeTags("This WAV file is cut short")
                        input.readUpTo(padding)
                        out.write(ByteArray(padding))
                    }
                }
                if (chunks == 0) unsafeTags("This WAV file is damaged")
                val tag = buildEditedId3(frames ?: Id3Tag(), edit)
                out.write("id3 ".toByteArray(Charsets.ISO_8859_1))
                out.write(int32Le(tag.size))
                out.write(tag)
                out.write(ByteArray(tag.size and 1))
            }
        }
        val riffSize = dest.length() - 8
        if (riffSize > 0xFFFF_FFFFL) unsafeTags("This file is too large to edit")
        RandomAccessFile(dest, "rw").use { raf ->
            raf.seek(4L)
            raf.write(int32Le(riffSize.toInt()))
        }
    }

    /** DSF stores its size and the tag's position as 64-bit numbers in the first 28 bytes, with the tag at the end. */
    private fun patchDsf(source: File, dest: File, edit: TagEdit) {
        source.inputStream().buffered(64 * 1024).use { input ->
            val header = input.readUpTo(28)
            if (header.size < 28) unsafeTags("This DSF file is damaged")
            fun int64(at: Int) =
                (readInt32Le(header, at).toLong() and 0xFFFFFFFFL) or (readInt32Le(header, at + 4).toLong() shl 32)
            fun putInt64(at: Int, value: Long) {
                int32Le(value.toInt()).copyInto(header, at)
                int32Le((value ushr 32).toInt()).copyInto(header, at + 4)
            }
            val oldTag = int64(20)
            val audioEnd = if (oldTag == 0L) source.length() else oldTag
            if (audioEnd !in 28..source.length()) unsafeTags("This DSF file is damaged")
            dest.outputStream().buffered(64 * 1024).use { out ->
                out.write(header)
                if (!copyExactBytes(input, out, audioEnd - 28)) unsafeTags("This DSF file is cut short")
                val frames = readId3(input, hasTag = oldTag != 0L)
                if (input.read() != -1) unsafeTags("Unusual DSF tag layout")
                val tag = buildEditedId3(frames, edit)
                out.write(tag)
                putInt64(12, audioEnd + tag.size)
                putInt64(20, audioEnd)
            }
            RandomAccessFile(dest, "rw").use { it.write(header) }
        }
    }

    // ---- ID3v2 ----

    internal fun isMpegFrame(head: ByteArray): Boolean =
        head.size >= 4 && head[0] == 0xFF.toByte() && (head[1].toInt() and 0xE0) == 0xE0 &&
            (head[1].toInt() and 0x18) != 0x08 && (head[1].toInt() and 6) != 0 &&
            (head[2].toInt() and 0xF0) != 0xF0 && (head[2].toInt() and 12) != 12

    private class Id3Tag(
        val version: Int = 3,
        val frames: List<Pair<String, ByteArray>> = emptyList(),
        val rawLyrics: Map<ByteArray, ByteArray> = emptyMap(),
        val tagUnsynced: Boolean = false,
    )

    internal fun readId3Comment(input: InputStream): String =
        plainComment(readId3(input, true).frames)?.second.orEmpty()

    private fun plainComment(frames: List<Pair<String, ByteArray>>): Pair<ByteArray, String>? {
        var found: Pair<ByteArray, String>? = null
        for ((id, body) in frames) {
            if (id != "COMM") continue
            val text = decodePlainComment(body) ?: continue
            if (found != null) unsafeTags("This song has several comments")
            found = body to text
        }
        return found
    }

    /** Reads the leading tag and leaves [input] at the first byte after it. */
    private fun readId3(input: InputStream, hasTag: Boolean): Id3Tag {
        if (!hasTag) return Id3Tag()
        val header = input.readUpTo(10)
        if (header.size < 10 || String(header, 0, 3, Charsets.ISO_8859_1) != "ID3") unsafeTags("Tags in this file are damaged")
        val version = header[3].toInt() and 0xFF
        val flags = header[5].toInt() and 0xFF
        // Version 2.2 uses a different frame layout, so rewriting it would lose the existing tags.
        if (version !in 3..4) unsafeTags("This file uses an older tag version that can't be edited")
        val size = syncSafeToInt(header, 6)
        if (size > MAX_METADATA_BLOCK_BYTES) unsafeTags("Tags in this file are too large")
        val raw = input.readUpTo(size)
        if (raw.size < size) unsafeTags("This file is cut short")
        if (version == 4 && (flags and 0x10) != 0) {
            val footer = input.tagBytes(10)
            if (String(footer, 0, 3, Charsets.ISO_8859_1) != "3DI" ||
                !(3..9).all { footer[it] == header[it] }) unsafeTags("Damaged ID3 footer")
        }
        val body = if (version == 3 && (flags and 0x80) != 0) undoUnsync(raw) else raw
        val rawLyrics = mutableMapOf<ByteArray, ByteArray>()
        val frames = parseId3v2Frames(body, 0, body.size, version, flags, rawLyrics)
        return Id3Tag(version, frames, rawLyrics, (flags and 0x80) != 0)
    }

    /** Removes the zero byte that unsynchronised tags add after every 0xFF. */
    private fun undoUnsync(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(data.size)
        var afterFf = false
        data.forEach { byte ->
            if (!(afterFf && byte == 0.toByte())) out.write(byte.toInt())
            afterFf = byte == 0xFF.toByte()
        }
        return out.toByteArray()
    }

    private fun buildEditedId3(tag: Id3Tag, edit: TagEdit): ByteArray {
        val existing = tag.frames
        val replaced = mutableSetOf<String>()
        val added = mutableListOf<Pair<String, ByteArray>>()
        fun text(id: String, value: String?, vararg aliases: String) {
            if (value == null) return
            replaced += id
            replaced += aliases
            if (value.isNotBlank()) added += id to encodeId3TextPayload(value)
        }
        fun numbering(id: String, number: Int?, total: Int?) {
            if (number == null && total == null) return
            val current = existing.firstOrNull { it.first == id }?.let { decodeId3Text(it.second) }
            text(id, mergeNumbering(current, number, total).orEmpty())
        }
        text("TIT2", edit.title)
        text("TPE1", edit.artist)
        text("TALB", edit.album)
        text("TPE2", edit.albumArtist)
        text("TCON", edit.genre)
        if (tag.version == 4) text("TDRC", edit.year, "TYER", "TDAT", "TIME")
        else text("TYER", edit.year, "TDRC", "TDAT", "TIME")
        numbering("TRCK", edit.track, edit.trackTotal)
        numbering("TPOS", edit.disc, edit.discTotal)
        if (edit.lyrics != null) {
            // The writer targets only English USLT with an empty description.
            val matching = existing.count { (id, body) -> id == "USLT" && isDefaultLyric(body) }
            if (matching > 0 && !edit.replaceLyrics) throw ExistingLyricsException()
            if (matching > 1) {
                unsafeTags("This song has several matching lyrics")
            }
            if (edit.lyrics.isNotBlank()) added += "USLT" to encodeId3UsltPayload(edit.lyrics)
        }
        val replacedComment = if (edit.comment != null) plainComment(existing)?.first else null
        if (edit.comment?.isNotBlank() == true) {
            val body = encodeId3UsltPayload(edit.comment)
            replacedComment?.copyInto(body, 1, 1, 4) // Keep the original language.
            added += "COMM" to body
        }
        if (edit.cover != null) added += "APIC" to encodeId3ApicPayload(edit.cover)
        val kept = existing.filterNot { (id, body) ->
            id in replaced ||
                (id == "USLT" && edit.lyrics != null && isDefaultLyric(body)) ||
                (id == "COMM" && body === replacedComment) ||
                (id == "APIC" && edit.cover != null && isMainId3Picture(body))
        }
        // A tag-wide escape scheme cannot be copied into our unescaped header.
        if (tag.tagUnsynced && kept.any { it.first == "USLT" || it.first == "SYLT" }) {
            unsafeTags("Can't safely copy these lyrics")
        }
        return buildId3Tag(kept + added, tag)
    }

    private fun isDefaultLyric(body: ByteArray): Boolean {
        if (body.size < 5 || String(body, 1, 3, Charsets.ISO_8859_1) != "eng") return false
        return when (body[0].toInt()) {
            0, 3 -> body[4] == 0.toByte()
            1, 2 -> {
                val bom = body.size >= 6 && body[0].toInt() == 1 &&
                    ((body[4].toInt() == -1 && body[5].toInt() == -2) ||
                        (body[4].toInt() == -2 && body[5].toInt() == -1))
                val at = if (bom) 6 else 4
                body.size >= at + 2 && body[at].toInt() == 0 && body[at + 1].toInt() == 0
            }
            else -> false
        }
    }

    private fun isMainId3Picture(body: ByteArray): Boolean {
        val mimeEnd = (1 until body.size).firstOrNull { body[it] == 0.toByte() } ?: return true
        return body.getOrNull(mimeEnd + 1)?.toInt().let { it == null || it == 3 || it == 0 }
    }

    private fun decodeId3Text(body: ByteArray): String {
        if (body.isEmpty()) return ""
        val charset = when (body[0].toInt()) {
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> Charsets.ISO_8859_1
        }
        return String(body, 1, body.size - 1, charset).trim('\u0000', ' ')
    }

    private fun parseId3v2Frames(
        data: ByteArray,
        start: Int,
        end: Int,
        majorVersion: Int,
        hasTagFlagsByte: Int,
        rawLyrics: MutableMap<ByteArray, ByteArray>,
    ): List<Pair<String, ByteArray>> {
        if (majorVersion !in 3..4) return emptyList()
        val frames = mutableListOf<Pair<String, ByteArray>>()
        var pos = start
        // Skip optional extended header
        if ((hasTagFlagsByte and 0x40) != 0 && pos + 4 <= end) {
            val extSize = if (majorVersion == 4) syncSafeToInt(data, pos) else readInt32Be(data, pos)
            val skip = if (majorVersion == 4) extSize else 4 + extSize
            if (skip !in 6..(end - pos)) unsafeTags("Damaged ID3 header")
            pos += skip
        }
        while (pos + 10 <= end) {
            val b0 = data[pos].toInt() and 0xFF
            if (b0 == 0) break // padding
            val id = String(data, pos, 4, Charsets.ISO_8859_1)
            if (!id.all { it in 'A'..'Z' || it in '0'..'9' }) unsafeTags("Damaged ID3 frame")
            val frameSize = if (majorVersion == 4) syncSafeToInt(data, pos + 4) else readInt32Be(data, pos + 4)
            val flags2 = data[pos + 9].toInt() and 0xFF
            if (frameSize !in 1..(end - pos - 10)) unsafeTags("Damaged ID3 frame")
            var payloadStart = pos + 10
            val payloadEnd = pos + 10 + frameSize
            pos = payloadEnd

            // Never silently discard protected, compressed, encrypted or grouped frames.
            val supported = if (majorVersion == 4) 0x03 else 0
            if (data[payloadStart - 2] != 0.toByte() || (flags2 and supported.inv()) != 0) {
                unsafeTags("This song uses unsupported ID3 flags")
            }
            // Strip v2.4 Data Length Indicator (4-byte syncsafe integer) when present
            if (majorVersion == 4 && (flags2 and 0x01) != 0) {
                if (payloadEnd - payloadStart < 4) unsafeTags("Damaged ID3 frame")
                payloadStart += 4
            }
            var payload = data.copyOfRange(payloadStart, payloadEnd)
            if (majorVersion == 4 && ((flags2 and 0x02) != 0 || (hasTagFlagsByte and 0x80) != 0)) payload = undoUnsync(payload)
            // Keep the existing UTF-16 text normalization for Android readers.
            if (majorVersion == 4 && id.startsWith("T") && id != "TXXX" && payload.isNotEmpty() && payload[0] == 0x03.toByte()) {
                val utf8Text = decodeTagString(payload, 1, payload.size - 1, Charsets.UTF_8).trimEnd('\u0000')
                payload = encodeId3TextPayload(utf8Text)
            }
            if (id == "USLT" || id == "SYLT") {
                if (flags2 != 0) rawLyrics[payload] = data.copyOfRange(payloadEnd - frameSize - 10, payloadEnd)
            }
            frames += id to payload
        }
        if ((pos until end).any { data[it] != 0.toByte() }) unsafeTags("Damaged ID3 padding")
        return frames
    }

    private fun buildId3Tag(frames: List<Pair<String, ByteArray>>, tag: Id3Tag): ByteArray {
        val version = tag.version
        val body = ByteArrayOutputStream()
        for ((id, payload) in frames) {
            val raw = tag.rawLyrics[payload]
            if (raw != null) {
                body.write(raw)
                continue
            }
            val fixedId = id.padEnd(4, ' ').take(4).toByteArray(Charsets.ISO_8859_1)
            body.write(fixedId)
            body.write(if (version == 4) ByteArray(4).also { writeSyncSafeInt(it, 0, payload.size) } else int32Be(payload.size))
            body.write(0)
            body.write(0)
            body.write(payload)
        }
        // Small 64-byte zero padding
        body.write(ByteArray(64))
        val bodyBytes = body.toByteArray()
        val header = ByteArray(10)
        header[0] = 'I'.code.toByte()
        header[1] = 'D'.code.toByte()
        header[2] = '3'.code.toByte()
        header[3] = version.toByte()
        header[4] = 0
        header[5] = 0
        writeSyncSafeInt(header, 6, bodyBytes.size)
        return header + bodyBytes
    }

    private fun encodeId3TextPayload(text: String): ByteArray =
        // ID3v2.3 has no UTF-8, so text is stored as UTF-16 with a byte order mark.
        byteArrayOf(1, 0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)

    private fun encodeId3UsltPayload(text: String): ByteArray {
        // Encoding (0x01 UTF-16LE with BOM), lang "eng", empty desc (0x00, 0x00), lyrics body
        val utf16 = text.toByteArray(Charsets.UTF_16LE)
        val out = ByteArrayOutputStream(8 + utf16.size)
        out.write(0x01)
        out.write('e'.code)
        out.write('n'.code)
        out.write('g'.code)
        out.write(0xFF)
        out.write(0xFE)
        out.write(0x00)
        out.write(0x00)
        out.write(0xFF)
        out.write(0xFE)
        out.write(utf16)
        return out.toByteArray()
    }

    private fun encodeId3ApicPayload(imageBytes: ByteArray): ByteArray {
        val mime = imageMime(imageBytes).toByteArray(Charsets.ISO_8859_1)
        val out = ByteArrayOutputStream(4 + mime.size + imageBytes.size)
        out.write(0x00) // ISO-8859-1 description
        out.write(mime)
        out.write(0x00) // null terminator after MIME
        out.write(0x03) // Cover (front)
        out.write(0x00) // empty description null terminator
        out.write(imageBytes)
        return out.toByteArray()
    }

    private fun syncSafeToInt(buf: ByteArray, offset: Int): Int {
        if ((offset until offset + 4).any { buf[it] < 0 }) unsafeTags("Invalid ID3 size")
        return ((buf[offset].toInt() and 0x7F) shl 21) or
            ((buf[offset + 1].toInt() and 0x7F) shl 14) or
            ((buf[offset + 2].toInt() and 0x7F) shl 7) or
            (buf[offset + 3].toInt() and 0x7F)
    }

    private fun writeSyncSafeInt(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value shr 21) and 0x7F).toByte()
        buf[offset + 1] = ((value shr 14) and 0x7F).toByte()
        buf[offset + 2] = ((value shr 7) and 0x7F).toByte()
        buf[offset + 3] = (value and 0x7F).toByte()
    }

    internal fun queryDisplayName(context: Context, uri: Uri): String {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            return uri.path?.let { File(it).name } ?: "track"
        }
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: uri.lastPathSegment ?: "track"
        } catch (_: Exception) {
            uri.lastPathSegment ?: "track"
        }
    }

    private fun copyExactBytes(src: InputStream, dst: OutputStream, bytes: Long): Boolean {
        val buf = ByteArray(64 * 1024)
        var remaining = bytes
        while (remaining > 0L) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val n = src.read(buf, 0, toRead)
            if (n < 0) return false
            dst.write(buf, 0, n)
            remaining -= n.toLong()
        }
        return true
    }

    private const val MAX_METADATA_BLOCK_BYTES = 32 * 1024 * 1024
}
