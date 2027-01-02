package app.dazzit.player.sync

import android.content.Context
import app.dazzit.player.core.BackupBundle
import app.dazzit.player.core.BackupBundleCodec
import app.dazzit.player.core.BackupSection
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.data.mergeProfileHistory
import app.dazzit.player.ui.BackupActions
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import uniffi.dazzit_core.syncCollapse
import uniffi.dazzit_core.syncHistory
import uniffi.dazzit_core.syncMerge
import uniffi.dazzit_core.syncUndo
import uniffi.dazzit_core.syncUpdate
import uniffi.dazzit_core.syncView

internal class SyncProblem(message: String) : Exception(message)

private val sections = setOf(
    BackupSection.LISTENING_HISTORY, BackupSection.APP_DATA, BackupSection.SETTINGS, BackupSection.PLAYLISTS,
)

// Library edits only. Plays are counted when a sync or backup starts, never during playback.
private val edits = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

internal fun profileEdited() {
    edits.tryEmit(Unit)
}

internal class ProfileSync(
    context: Context,
    private val backups: BackupActions,
    private val online: () -> List<LibraryTrack>,
    private val library: () -> List<LibraryTrack>,
) {
    private val app = context.applicationContext
    private val store by lazy { ProfileStore(app) }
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
        if (saved.subtract != null) backups.forgetPlays(saved.subtract, saved.writer)
        backups.applyProfile(plan)
        val done = saved.copy(base = facts(), pending = null, subtract = null)
        save(done)
        return done
    }

    private suspend fun capture(history: ListeningStatsData? = null): ProfileState {
        val saved = current()
        val now = if (history == null) facts() else {
            profileFacts(backups.buildBundle(sections).copy(history = history), library())
        }
        return capture(saved, now)
    }

    private fun capture(saved: ProfileState, now: String): ProfileState {
        if (now == saved.base) return saved
        val next = syncUpdate(saved.profile, saved.writer, saved.base, now, saved.links)
            ?: throw SyncProblem("This library is too large to sync.")
        val captured = saved.copy(profile = next.profile, links = next.links, base = now)
        if (captured != saved) save(captured)
        return captured
    }

    private fun project(profile: String, tags: String): ProfileView =
        ProfileView.read(syncView(profile, tags) ?: throw SyncProblem("This library is too large to sync."))

    private suspend fun join(candidate: String): Joined {
        // Align local occurrences with the exact snapshot used to capture the journal.
        val state = current()
        val snapshot = backups.buildBundle(sections)
        val local = library()
        val saved = capture(state, profileFacts(snapshot, local))
        val merged = syncMerge(saved.profile, candidate)
            ?: throw SyncProblem("These libraries conflict or are too large to sync.")
        val joined = syncCollapse(merged, saved.writer, saved.links)
            ?: throw SyncProblem("This library is too large to sync.")
        // Online collections can disappear on sign-out. Use their tags only for lookup,
        // never as inputs to capture or as an inventory of likes, pins or history.
        val songs = (local + online()).distinctBy { it.id }
        val tags = localProfileTags(songs)
        val before = project(saved.profile, tags)
        val after = project(joined.profile, tags)
        val change = profileChange(before, after, snapshot, local, joined.links, saved.links, songs)
        return Joined(saved, joined.profile, change)
    }

    suspend fun load() = run { current(); Unit }

    /** Coalesce bursts of edits. Explicit sync and backup also catch up after process death. */
    suspend fun watch(): Unit = withContext(Dispatchers.IO) {
        suspend fun refresh() {
            try {
                if (mutable.value == null && !store.exists) return
                this@ProfileSync.run {
                    if (current().devices.isNotEmpty()) capture()
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Leave the old baseline intact. A manual sync reports the error.
            } catch (_: LinkageError) {
                // Android-only build without bindings.
            }
        }
        if (store.interrupted) {
            while (!backups.ready) delay(1000)
            refresh()
        }
        edits.collect {
            if (mutable.value?.devices?.isEmpty() == true) return@collect
            delay(1500)
            refresh()
        }
    }

    /** A backup must never fail because of the shared profile. */
    suspend fun export(selected: Set<BackupSection>): BackupBundle = try {
        archive(selected)
    } catch (_: SyncProblem) {
        backups.buildBundle(selected)
    }

    private suspend fun archive(selected: Set<BackupSection>): BackupBundle = run {
        if (!store.exists) return@run backups.buildBundle(selected)
        val saved = current()
        val bundle = backups.buildBundle(selected)
        if (saved.base == null) return@run bundle
        val archived = syncHistory(capture(bundle.history).profile)
            ?: throw SyncProblem("This library is too large to back up.")
        bundle.copy(historyProfile = archived)
    }

    /** An old backup has floors only. A new one has the original compact writer counters. */
    suspend fun restoreHistory(history: ListeningStatsData, archived: String?): Boolean = try {
        rejoin(history, archived)
    } catch (_: SyncProblem) {
        // Nothing was written yet. The ordinary history restore still works.
        false
    }

    private suspend fun rejoin(history: ListeningStatsData, archived: String?): Boolean = run {
        if (archived == null && !store.exists) return@run false
        // Validate the section before recording a resumable write.
        val section = BackupBundle(BackupBundle.CURRENT_SCHEMA_VERSION, history = history)
        BackupBundleCodec.encode(section)
        val saved = capture()
        val local = backups.buildBundle(setOf(BackupSection.LISTENING_HISTORY)).history ?: ListeningStatsData()
        val restored = mergeProfileHistory(local, history)
        if (archived == null && restored == local) return@run true
        val incoming = if (archived != null) {
            if (syncHistory(archived) != archived) throw SyncProblem("This history profile is not readable.")
            archived
        } else {
            val facts = profileFacts(section, library())
            checkNotNull(syncUpdate(EMPTY_PROFILE, newWriter(), null, facts, emptyMap())).profile
        }
        val merged = syncMerge(saved.profile, incoming)
            ?: throw SyncProblem("This library is too large to sync.")
        val songs = library()
        val tags = localProfileTags(songs)
        val view = project(merged, tags)
        val floors = historyFloors(view, songs, restored)
        val target = mergeProfileHistory(restored, floors)
        withContext(NonCancellable) {
            save(saved.copy(profile = merged, pending = ProfilePlan(history = target)))
            current()
        }
        true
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
        val previous = syncUndo(undo.profile, saved.profile, saved.writer)
            ?: throw SyncProblem("This library is too large to undo.")
        withContext(NonCancellable) {
            save(saved.copy(
                writer = newWriter(), profile = previous, links = undo.links, undo = null,
                pending = undo.plan.copy(history = ListeningStatsData()),
                subtract = undo.plan.history,
            ))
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
            capture()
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
