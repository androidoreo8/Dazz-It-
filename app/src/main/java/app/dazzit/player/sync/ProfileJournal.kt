package app.dazzit.player.sync

import android.content.Context
import android.util.AtomicFile
import app.dazzit.player.core.BackupBundle
import app.dazzit.player.ui.LibraryTrack
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import uniffi.dazzit_core.syncAppend
import uniffi.dazzit_core.syncMerge
import uniffi.dazzit_core.syncSeed
import uniffi.dazzit_core.syncView

/** One transaction covers the profile journal, its first undo point and the sync time.
 * Only the Rust-validated journal is written to disk.
 */
internal object ProfileJournal {
    private const val EMPTY = """{"changes":{},"formatVersion":1}"""
    private const val MAX = 4 * 1024 * 1024

    internal class Snapshot(
        val profile: String,
        val writer: String,
        val undo: String?,
        val lastSyncMs: Long,
    ) {
        fun views(candidate: String, library: List<LibraryTrack>): Pair<String, String> {
            check(profile != EMPTY)
            val tags = localProfileTags(library)
            return checkNotNull(syncView(profile, tags)) to checkNotNull(syncView(candidate, tags))
        }
    }

    private fun writer() = UUID.randomUUID().toString().replace("-", "")
    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "profile-v1"))

    private fun DataInputStream.readProfile(): String {
        val size = readInt()
        check(size in 1..MAX)
        val raw = ByteArray(size).also { readFully(it) }.decodeToString(throwOnInvalidSequence = true)
        return checkNotNull(syncMerge(EMPTY, raw))
    }

    private fun DataOutputStream.writeProfile(text: String) {
        val bytes = text.encodeToByteArray()
        check(bytes.size in 1..MAX)
        writeInt(bytes.size)
        write(bytes)
    }

    private fun save(context: Context, state: Snapshot) {
        val disk = file(context)
        val stream = disk.startWrite()
        try {
            DataOutputStream(stream).apply {
                writeUTF(state.writer)
                writeLong(state.lastSyncMs)
                writeProfile(state.profile)
                writeBoolean(state.undo != null)
                state.undo?.let { writeProfile(it) }
                flush()
            }
            disk.finishWrite(stream)
        } catch (e: Throwable) {
            disk.failWrite(stream)
            throw e
        }
        val saved = load(disk)
        check(saved.profile == state.profile && saved.undo == state.undo &&
            saved.writer == state.writer && saved.lastSyncMs == state.lastSyncMs)
    }

    private fun load(disk: AtomicFile): Snapshot = DataInputStream(disk.openRead()).use { input ->
        val id = input.readUTF()
        check(id.length == 32)
        val time = input.readLong()
        val profile = input.readProfile()
        val undo = if (input.readBoolean()) input.readProfile() else null
        check(input.read() == -1)
        Snapshot(profile, id, undo, time)
    }

    @Synchronized fun snapshot(context: Context): Snapshot {
        val disk = file(context)
        return try {
            load(disk)
        } catch (failure: FileNotFoundException) {
            if (disk.baseFile.exists()) throw failure
            Snapshot(EMPTY, writer(), null, 0).also { save(context, it) }
        }
    }

    /** Never reseed a live journal from a restored aggregate. */
    @Synchronized fun seed(context: Context, snapshot: BackupBundle, library: List<LibraryTrack>) {
        val old = this.snapshot(context)
        check(old.profile == EMPTY && old.undo == null)
        val seeded = checkNotNull(syncSeed(old.writer, profileFacts(snapshot, library)))
        save(context, Snapshot(seeded, old.writer, null, 0))
    }

    @Synchronized fun append(context: Context, edits: String) {
        val old = snapshot(context)
        val next = checkNotNull(syncAppend(old.profile, old.writer, edits))
        save(context, Snapshot(next, old.writer, old.undo, old.lastSyncMs))
    }

    /** Refuse to overwrite any local edits made while reviewing a candidate. */
    @Synchronized fun accept(context: Context, before: Snapshot, candidate: String) {
        val live = snapshot(context)
        check(live.writer == before.writer && live.profile == before.profile)
        check(syncMerge(live.profile, candidate) == candidate)
        save(context, Snapshot(candidate, live.writer, live.undo ?: live.profile, System.currentTimeMillis()))
    }

    /** Explicit local rollback. A fresh writer prevents reuse of discarded event IDs. */
    @Synchronized fun undo(context: Context) {
        val old = snapshot(context)
        save(context, Snapshot(checkNotNull(old.undo), writer(), old.profile, 0))
    }
}
