package app.dazzit.player.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val TAPE_LENGTH = 10
private const val NEWEST = 60

/** Which songs a tape may use, judged only from plays, likes and dates kept on this device. */
internal enum class TapeMood(val title: String) {
    Mix("Mix"), Familiar("Favourites"), Deep("Deep cuts"), Unheard("Unplayed"), Recent("Just added");

    private fun holds(track: LibraryTrack, plays: Map<String, Int>, liked: Set<String>): Boolean {
        val count = plays[track.id] ?: 0
        return when (this) {
            Familiar -> track.id in liked || count >= 3
            Deep -> count in 1..2 && track.id !in liked
            Unheard -> count == 0 && track.id !in liked
            else -> true
        }
    }

    fun pool(catalog: List<LibraryTrack>, plays: Map<String, Int>, liked: Set<String>): List<LibraryTrack> =
        if (this == Recent) catalog.filter { it.addedAtMs > 0 }.sortedByDescending { it.addedAtMs }.take(NEWEST)
        else catalog.filter { holds(it, plays, liked) }
}

// A mix opens with something loved, then keeps alternating with songs that rarely get a turn.
private val MIX_ORDER = listOf(TapeMood.Familiar, TapeMood.Familiar, TapeMood.Unheard, TapeMood.Deep, TapeMood.Familiar,
    TapeMood.Unheard, TapeMood.Familiar, TapeMood.Deep, TapeMood.Unheard, TapeMood.Mix)

/**
 * Fills the gaps on a tape and leaves held songs where they are. Songs already [passed] over only
 * return once nothing else is left, and an artist gets a third song only for the same reason.
 */
internal fun fillTape(
    old: List<LibraryTrack>,
    hold: Set<String>,
    passed: Set<String>,
    mood: TapeMood,
    catalog: List<LibraryTrack>,
    plays: Map<String, Int>,
    liked: Set<String>,
    pick: (List<LibraryTrack>) -> LibraryTrack?,
): List<LibraryTrack> {
    val pool = mood.pool(catalog, plays, liked)
    val slots = MutableList(TAPE_LENGTH) { i -> old.getOrNull(i)?.takeIf { it.id in hold && it in catalog } }
    for (i in slots.indices) {
        if (slots[i] != null) continue
        val used = slots.filterNotNull()
        val ids = used.mapTo(HashSet()) { it.id }
        val free = pool.filter { it.id !in ids }
        val fresh = free.filter { it.id !in passed }.ifEmpty { free }
        val artists = used.groupingBy { it.artist }.eachCount()
        val spread = fresh.filter { (artists[it.artist] ?: 0) < 2 }.ifEmpty { fresh }
        val group = if (mood == TapeMood.Mix) MIX_ORDER[i].pool(spread, plays, liked).ifEmpty { spread } else spread
        if (group.isNotEmpty()) slots[i] = pick(group) ?: return emptyList()
    }
    return slots.filterNotNull()
}

/** "Friday Night", then "Friday Night 2" when that name is taken. */
internal fun tapeName(now: LocalDateTime, taken: Set<String>): String {
    val part = when (now.hour) { in 5..11 -> "Morning"; in 12..16 -> "Afternoon"; in 17..20 -> "Evening"; else -> "Night" }
    // Past midnight still belongs to the night before.
    val day = (if (now.hour < 5) now.minusDays(1) else now).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    val name = "$day $part"
    return if (name !in taken) name else generateSequence(2) { it + 1 }.map { "$name $it" }.first { it !in taken }
}

/** The tape on the table. Songs come from the same native draw as Dazz Draw. */
internal class Mixtape : ViewModel() {
    var mood by mutableStateOf(TapeMood.Mix)
        private set
    var songs by mutableStateOf(emptyList<LibraryTrack>())
        private set
    var kept by mutableStateOf(emptySet<String>())
        private set
    var title by mutableStateOf("")
        private set
    var saved by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var empty by mutableStateOf(false)
        private set
    /** Counts whole new tapes, so only those get the big entrance. */
    var cut by mutableIntStateOf(0)
        private set
    var shown = 0
    private var passed = emptySet<String>()
    private var drawing: Job? = null
    private var source: List<LibraryTrack>? = null

    fun keep(id: String) {
        if (!busy && songs.any { it.id == id }) kept = if (id in kept) kept - id else kept + id
    }

    /** A filter or rescan can invalidate both the displayed tape and a draw still in progress. */
    fun refresh(vm: DazzitViewModel, catalog: List<LibraryTrack>) {
        if (source == catalog) return
        source = catalog
        drawing?.cancel()
        busy = false
        val valid = songs.filter { it in catalog }
        if (valid == songs && songs.isNotEmpty() && songs.size >= minOf(TAPE_LENGTH, catalog.size)) return
        songs = valid
        kept = kept intersect valid.mapTo(HashSet()) { it.id }
        saved = false
        mood = TapeMood.Mix
        fill(vm, catalog)
    }

    fun choose(vm: DazzitViewModel, next: TapeMood, visible: List<LibraryTrack>) {
        if (busy || next == mood) return
        mood = next
        fill(vm, visible)
    }

    fun save(name: String, write: (String, List<LibraryTrack>) -> Unit) {
        val clean = name.trim()
        if (clean.isEmpty() || songs.isEmpty()) return
        title = clean
        saved = true
        write(clean, songs)
    }

    /** Swaps [only] one song, or every song that isn't kept. */
    fun fill(vm: DazzitViewModel, catalog: List<LibraryTrack>, only: String? = null) {
        if (busy) return
        busy = true
        val live = vm.uiState.value
        val before = songs
        val hold = if (only != null) before.mapTo(HashSet()) { it.id }.apply { remove(only) } else kept
        val skip = passed + before.map { it.id }
        val wanted = mood
        drawing = viewModelScope.launch {
            try {
                val liked = live.settings.likedTrackIds
                val next = withContext(Dispatchers.Default) {
                    fillTape(before, hold, skip, wanted, catalog, live.playCountsById, liked) { pool ->
                        ensureActive()
                        drawBatch(pool, emptySet(), 1, live.playCountsById, liked).firstOrNull()
                            ?.let { pick -> pick.track.takeIf { pick.handle.finish(true) } }
                    }
                }
                if (next.isEmpty() && before.isNotEmpty()) return@launch
                empty = next.isEmpty()
                songs = next
                kept = kept intersect next.mapTo(HashSet()) { it.id }
                passed = if (skip.size > NEWEST) before.mapTo(HashSet()) { it.id } else skip
                saved = false
                if (only == null && kept.isEmpty()) {
                    title = tapeName(LocalDateTime.now(), live.customPlaylists.mapTo(HashSet()) { it.name })
                    cut++
                }
            } catch (_: LinkageError) {
                ensureActive()
                empty = songs.isEmpty()
            } finally {
                if (isActive) busy = false
            }
        }
    }
}
