package app.dazzit.player.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement

enum class PinKind { PLAYLIST, ALBUM, ARTIST, SONG }

/**
 * @property id stable id: the Library item id for playlists, albums and artists, the track id for
 * songs.
 */
@Serializable
data class SpeedDialPin(
    val kind: PinKind,
    val id: String,
    val title: String,
    val subtitle: String = "",
)

@Serializable
data class SpeedDialState(
    val pins: List<SpeedDialPin> = emptyList(),
    /** Id of the custom playlist that "add to playlist" shortcuts write to. */
    val quickAddId: String? = null,
)

internal object SpeedDialRules {
    const val SHOWN = 9
    /** Pins whose item is missing stay stored, so allow more than are shown. */
    const val STORED = 27
    private const val CUSTOM_PREFIX = "custom_playlist_"
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(pins: List<SpeedDialPin>): String = json.encodeToString(pins)

    fun merge(current: SpeedDialState, incoming: SpeedDialState, playlistIds: Map<String, String>): SpeedDialState {
        val pins = incoming.pins.map { pin ->
            val target = if (pin.kind == PinKind.PLAYLIST) playlistIds[pin.id.removePrefix(CUSTOM_PREFIX)] else null
            if (target == null) pin else pin.copy(id = CUSTOM_PREFIX + target)
        }
        val merged = (current.pins + pins).distinctBy { it.kind to it.id }
        require(merged.size <= STORED)
        val quickAdd = incoming.quickAddId?.let(playlistIds::get) ?: current.quickAddId
        return SpeedDialState(merged, quickAdd)
    }

    fun missingPlaylistPins(incoming: SpeedDialState, playlistIds: Map<String, String>) =
        incoming.pins.count { pin ->
            pin.kind == PinKind.PLAYLIST && pin.id.startsWith(CUSTOM_PREFIX) &&
                pin.id.removePrefix(CUSTOM_PREFIX) !in playlistIds
        }

    /** A pin this version can't read is skipped, not fatal. */
    fun decode(text: String?): List<SpeedDialPin> {
        if (text.isNullOrBlank()) return emptyList()
        val array = runCatching { json.parseToJsonElement(text) as? JsonArray }.getOrNull() ?: return emptyList()
        return array.mapNotNull { runCatching { json.decodeFromJsonElement<SpeedDialPin>(it) }.getOrNull() }
            .distinctBy { it.kind to it.id }
    }

    fun samePin(pin: SpeedDialPin, kind: PinKind, id: String) = pin.kind == kind && pin.id == id

    /**
     * @param shown how many pins Home can currently show, or null before it has looked.
     * @return the new state, or null when speed dial is full.
     */
    fun pin(state: SpeedDialState, pin: SpeedDialPin, shown: Int?): SpeedDialState? {
        if (state.pins.any { samePin(it, pin.kind, pin.id) }) return state
        if ((shown ?: state.pins.size) >= SHOWN) return null
        return state.copy(pins = (state.pins + pin).takeLast(STORED))
    }

    fun unpin(state: SpeedDialState, kind: PinKind, id: String): SpeedDialState {
        val clearsTarget = kind == PinKind.PLAYLIST && state.quickAddId != null &&
            id == CUSTOM_PREFIX + state.quickAddId
        return SpeedDialState(
            pins = state.pins.filterNot { samePin(it, kind, id) },
            quickAddId = state.quickAddId.takeUnless { clearsTarget },
        )
    }

    /** Marking a playlist pins it too. Returns null when it can't be pinned because the dial is full. */
    fun setQuickAdd(state: SpeedDialState, playlistId: String, name: String, shown: Int?): SpeedDialState? =
        pin(state, SpeedDialPin(PinKind.PLAYLIST, CUSTOM_PREFIX + playlistId, name), shown)
            ?.copy(quickAddId = playlistId)

    fun playlistDeleted(state: SpeedDialState, playlistId: String): SpeedDialState =
        unpin(state, PinKind.PLAYLIST, CUSTOM_PREFIX + playlistId).let {
            if (it.quickAddId == playlistId) it.copy(quickAddId = null) else it
        }
}

/** Process-wide pins, shared by Home, the Library menus and the playback service. */
internal object SpeedDial {
    const val PREF_QUICK_ADD = "quick_add"
    private const val PREF_PINS = "pins"
    private val mutable = MutableStateFlow(SpeedDialState())
    val state = mutable.asStateFlow()
    private var store: SharedPreferences? = null

    /** How many pins Home last managed to show. */
    @Volatile
    var shownCount: Int? = null

    fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences("speed_dial", Context.MODE_PRIVATE)

    @Synchronized
    fun load(context: Context): SpeedDialState {
        if (store == null) {
            val loaded = prefs(context)
            store = loaded
            mutable.value = runCatching {
                SpeedDialState(
                    SpeedDialRules.decode(loaded.getString(PREF_PINS, null)),
                    loaded.getString(PREF_QUICK_ADD, null),
                )
            }.getOrDefault(SpeedDialState())
        }
        return mutable.value
    }

    @Synchronized
    private fun update(context: Context, durable: Boolean = false, change: (SpeedDialState) -> SpeedDialState?): Boolean {
        val before = load(context)
        val after = change(before) ?: return false
        if (after != before) {
            val editor = requireNotNull(store).edit()
                .putString(PREF_PINS, SpeedDialRules.encode(after.pins))
                .putString(PREF_QUICK_ADD, after.quickAddId)
            if (durable) check(editor.commit()) else editor.apply()
            mutable.value = after
            shownCount = shownCount?.let { (it + after.pins.size - before.pins.size).coerceAtLeast(0) }
            app.dazzit.player.sync.profileEdited()
        }
        return true
    }

    @Synchronized
    fun restore(context: Context, incoming: SpeedDialState, playlistIds: Map<String, String>) {
        val next = SpeedDialRules.merge(load(context), incoming, playlistIds)
        check(requireNotNull(store).edit()
            .putString(PREF_PINS, SpeedDialRules.encode(next.pins))
            .putString(PREF_QUICK_ADD, next.quickAddId)
            .commit())
        shownCount = null
        mutable.value = next
        app.dazzit.player.sync.profileEdited()
    }

    /** Device sync. Pins that don't fit stay in the shared profile. */
    fun sync(
        context: Context, add: List<SpeedDialPin>, drop: List<SpeedDialPin>, lists: Set<String>,
        restoreQuickAdd: String? = null,
    ) {
        update(context, durable = true) { state ->
            val kept = state.pins.filterNot { pin -> drop.any { SpeedDialRules.samePin(it, pin.kind, pin.id) } }
            val next = state.copy(pins = (kept + add).distinctBy { it.kind to it.id }.take(SpeedDialRules.STORED))
            val result = lists.fold(next) { all, id -> SpeedDialRules.playlistDeleted(all, id) }
            if (restoreQuickAdd != null && result.quickAddId == null) result.copy(quickAddId = restoreQuickAdd)
            else result
        }
    }

    fun isPinned(kind: PinKind, id: String): Boolean =
        mutable.value.pins.any { SpeedDialRules.samePin(it, kind, id) }

    /** False when the dial is full. */
    fun pin(context: Context, pin: SpeedDialPin): Boolean =
        update(context) { SpeedDialRules.pin(it, pin, shownCount) }

    fun unpin(context: Context, kind: PinKind, id: String) {
        update(context) { SpeedDialRules.unpin(it, kind, id) }
    }

    fun setQuickAdd(context: Context, playlistId: String, name: String): Boolean =
        update(context) { SpeedDialRules.setQuickAdd(it, playlistId, name, shownCount) }

    fun clearQuickAdd(context: Context) {
        update(context) { it.copy(quickAddId = null) }
    }

    fun playlistDeleted(context: Context, playlistId: String) {
        update(context) { SpeedDialRules.playlistDeleted(it, playlistId) }
    }
}
