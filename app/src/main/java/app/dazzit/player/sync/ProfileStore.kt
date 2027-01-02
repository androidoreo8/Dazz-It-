package app.dazzit.player.sync

import android.content.Context
import android.util.AtomicFile
import app.dazzit.player.core.BackupBundleCodec
import app.dazzit.player.data.ListeningStatsData
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import uniffi.dazzit_core.syncMerge

@Serializable
internal data class ProfileDevice(val name: String, val lastSyncMs: Long = 0L)

@Serializable
internal data class ProfileUndo(val plan: ProfilePlan, val profile: String, val links: Map<String, String>)

/** Everything except the journal stays on this device. */
@Serializable
internal data class ProfileState(
    val writer: String = newWriter(),
    val profile: String = EMPTY_PROFILE,
    val links: Map<String, String> = emptyMap(),
    /** This device's facts when the journal last matched them. */
    val base: String? = null,
    val devices: Map<String, ProfileDevice> = emptyMap(),
    val undo: ProfileUndo? = null,
    /** Set before the first change is written and cleared after the last one. */
    val pending: ProfilePlan? = null,
    val subtract: ListeningStatsData? = null,
)

internal const val EMPTY_PROFILE = """{"changes":{},"formatVersion":1}"""

/** An undone journal gets a new writer, so its discarded ids are never used twice. */
internal fun newWriter() = UUID.randomUUID().toString().replace("-", "")

/** One atomic file in storage that backups never include. */
internal class ProfileStore(context: Context) {
    private val folder = context.applicationContext.noBackupFilesDir
    private val file = AtomicFile(File(folder, "profile-v1.json"))
    private val marker = File(folder, "profile-pending")
    private val json = Json { ignoreUnknownKeys = true }

    /** Cheap enough to ask at every start. */
    val exists get() = file.baseFile.exists()
    val interrupted get() = marker.exists()

    fun load(): ProfileState {
        val text = try {
            file.readFully().decodeToString(throwOnInvalidSequence = true)
        } catch (failure: FileNotFoundException) {
            if (file.baseFile.exists()) throw failure
            return ProfileState()
        }
        return json.decodeFromString<ProfileState>(text).also {
            check(syncMerge(EMPTY_PROFILE, it.profile) == it.profile)
        }
    }

    fun save(state: ProfileState) {
        // Local rollback rows may include older metadata absent from the public journal.
        val text = json.encodeToString(state)
        if (BackupBundleCodec.hasPrivateLink(text)) throw SyncProblem("Remove private links before syncing.")
        val bytes = text.encodeToByteArray()
        if (state.pending != null) marker.createNewFile()
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (failure: Throwable) {
            file.failWrite(stream)
            throw failure
        }
        check(file.readFully().contentEquals(bytes))
        if (state.pending == null) marker.delete()
    }
}
