package app.dazzit.player.sync

import android.content.Context
import app.dazzit.player.core.BackupSection
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.ui.BackupActions
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import uniffi.dazzit_core.syncCollapse
import uniffi.dazzit_core.syncMerge
import uniffi.dazzit_core.syncUpdate
import uniffi.dazzit_core.syncView

internal class SyncProblem(message: String) : Exception(message)

private val sections = setOf(
    BackupSection.LISTENING_HISTORY, BackupSection.APP_DATA, BackupSection.SETTINGS, BackupSection.PLAYLISTS,
)

/** Nothing runs here during playback. What changed is worked out when a sync starts. */
internal class ProfileSync(
    context: Context,
    private val backups: BackupActions,
    private val library: () -> List<LibraryTrack>,
) {
    private val app = context.applicationContext
    private val store = ProfileStore(app)
    private val lock = Mutex()
    private val mutable = MutableStateFlow<ProfileState?>(null)
    val state = mutable.asStateFlow()

    private class Joined(val before: ProfileState, val profile: String, val change: ProfileChange)

    private suspend fun <T> run(action: suspend () -> T): T = lock.withLock {
        if (!backups.ready) throw SyncProblem("Try again after startup.")
        withContext(Dispatchers.IO) { action() }
    }

    private fun save(next: ProfileState) {
        store.save(next)
        mutable.value = next
    }

    private suspend fun facts() = profileFacts(backups.buildBundle(sections), library())

    /** Finishes an interrupted sync first. */
    private suspend fun current(): ProfileState {
        val saved = mutable.value ?: store.load()
        mutable.value = saved
        val plan = saved.pending ?: return saved
        backups.applyProfile(plan)
        val done = saved.copy(base = facts(), pending = null)
        save(done)
        return done
    }

    private suspend fun capture(): ProfileState {
        val saved = current()
        val now = facts()
        val next = syncUpdate(saved.profile, saved.writer, saved.base, now, saved.links)
            ?: throw SyncProblem("This library is too large to sync.")
        val captured = saved.copy(profile = next.profile, links = next.links, base = now)
        if (captured != saved) save(captured)
        return captured
    }

    private suspend fun join(candidate: String): Joined {
        val saved = capture()
        val merged = syncMerge(saved.profile, candidate) ?: throw SyncProblem("The two profiles don’t match.")
        val joined = checkNotNull(syncCollapse(merged, saved.writer, saved.links))
        val songs = library()
        val tags = localProfileTags(songs)
        val before = ProfileView.read(checkNotNull(syncView(saved.profile, tags)))
        val after = ProfileView.read(checkNotNull(syncView(joined.profile, tags)))
        val change = profileChange(before, after, backups.buildBundle(sections), songs, joined.links)
        return Joined(saved, joined.profile, change)
    }

    suspend fun load() = run { current(); Unit }

    /** Called after startup, and only when the marker exists. */
    suspend fun resume() {
        if (store.interrupted) load()
    }

    suspend fun outgoing(): String = run { capture().profile }

    class Review(val summary: ProfileReview, val changes: ProfilePlan)

    // Creation times for newly received playlists are assigned locally at apply time.
    private fun Joined.review() = Review(change.review, change.plan.copy(
        putPlaylists = change.plan.putPlaylists.map { it.copy(createdAtMs = 0L) },
    ))

    suspend fun review(candidate: String): Review = run { join(candidate).review() }

    suspend fun accept(candidate: String, device: String, approved: Review): Review? = run {
        val joined = join(candidate)
        check(device in joined.before.devices)
        val fresh = joined.review()
        if (approved.changes != fresh.changes || approved.summary != fresh.summary) return@run fresh
        val old = joined.before
        // Once writing starts it finishes, even when the sheet is closed.
        withContext(NonCancellable) {
            val entry = old.devices[device]?.copy(lastSyncMs = System.currentTimeMillis())
            save(old.copy(
                profile = joined.profile,
                links = joined.change.links,
                devices = if (entry == null) old.devices else old.devices + (device to entry),
                undo = if (joined.change.review.empty) old.undo
                    else ProfileUndo(joined.change.undo, old.profile, old.links),
                pending = joined.change.plan,
            ))
            current()
        }
        null
    }

    suspend fun undo() = run {
        val saved = capture()
        val undo = saved.undo ?: return@run
        withContext(NonCancellable) {
            save(saved.copy(
                writer = newWriter(), profile = undo.profile, links = undo.links, undo = null,
                pending = undo.plan.copy(history = ListeningStatsData()),
            ))
            backups.forgetPlays(undo.plan.history)
            current()
            Unit
        }
    }

    suspend fun remember(device: String) = run {
        val saved = current()
        if (device !in saved.devices) {
            val used = saved.devices.values.mapTo(hashSetOf()) { it.name }
            val name = generateSequence(1) { it + 1 }.map { "Device $it" }.first { it !in used }
            save(saved.copy(devices = saved.devices + (device to ProfileDevice(name))))
        }
    }

    suspend fun rename(device: String, name: String) = run {
        val saved = current()
        val old = saved.devices[device]
        val clean = name.trim().take(40)
        if (old != null && clean.isNotEmpty()) {
            save(saved.copy(devices = saved.devices + (device to old.copy(name = clean))))
        }
    }

    suspend fun forget(device: String) = run {
        ProfileKeys.forget(app, device.pin())
        val saved = current()
        save(saved.copy(devices = saved.devices - device))
    }
}

internal fun ByteArray.device() = joinToString("") { "%02x".format(it) }
internal fun String.pin() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
