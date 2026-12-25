package app.dazzit.player.core

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PlayerBarTheme(val label: String) {
    MATCH_SHELL("Match Shell"),
    OBBY_DAZZLE("Obby · Dazzle"),
    OLED_MINIMAL("OLED Minimal"),
    ARTWORK_TINT("Artwork Tint"),
    FROSTED_GLASS("Frosted Glass"),
}

enum class BottomPlayerBarStyle(val label: String) {
    CLASSIC("Classic"),
    FLOATING_PILL("Floating Pill"),
}

enum class BottomPlayerAction(val label: String) {
    PREV("Previous"),
    PLAY_PAUSE("Play / Pause"),
    NEXT("Next"),
    SHUFFLE("Shuffle"),
    REPEAT("Repeat"),
    LYRICS("Lyrics"),
    QUEUE("Queue"),
    FAVORITE("Favorite"),
    AB("A/B Compare"),
    OUTPUT("Output"),
    SPEED("Speed"),
}

data class BottomPlayerBarConfig(
    val style: BottomPlayerBarStyle = BottomPlayerBarStyle.CLASSIC,
    val theme: PlayerBarTheme = PlayerBarTheme.MATCH_SHELL,
    val slots: List<BottomPlayerAction> = listOf(
        BottomPlayerAction.SHUFFLE,
        BottomPlayerAction.PREV,
        BottomPlayerAction.PLAY_PAUSE,
        BottomPlayerAction.NEXT,
        BottomPlayerAction.QUEUE,
    ),
    val showSeekbar: Boolean = true,
    val showTimeLabels: Boolean = true,
    val showCodecBadge: Boolean = true,
)

enum class MiniplayerBarStyle(val label: String) {
    CLASSIC_BAR("Classic Bar"),
    FLOATING_PILL("Floating Pill"),
    ARTWORK_FOCUS("Artwork Focus"),
}

data class MiniplayerBarConfig(
    val style: MiniplayerBarStyle = MiniplayerBarStyle.FLOATING_PILL,
    val theme: PlayerBarTheme = PlayerBarTheme.MATCH_SHELL,
    val showArtwork: Boolean = true,
    val showArtist: Boolean = true,
    val showProgressBar: Boolean = true,
    val showBufferedSegment: Boolean = true,
    val showSkipNext: Boolean = true,
    val showFavorite: Boolean = false,
    val showOutputDot: Boolean = true,
)

/**
 * Shared persistent preferences & live StateFlows for two INDEPENDENTLY customizable bars:
 * 1. Bottom Player UI (Now Playing transport bar)
 * 2. Miniplayer UI (persistent bar across Home / Library / Settings)
 */
object CustomPlayerBarsPrefs {
    private const val PREFS = "dazzit_custom_player_bars"
    private const val KEY_BP_STYLE = "bp_style"
    private const val KEY_BP_THEME = "bp_theme"
    private const val KEY_BP_SLOTS = "bp_slots"
    private const val KEY_BP_SEEKBAR = "bp_seekbar"
    private const val KEY_BP_TIMES = "bp_times"
    private const val KEY_BP_CODEC = "bp_codec"

    private const val KEY_MP_STYLE = "mp_style"
    private const val KEY_MP_THEME = "mp_theme"
    private const val KEY_MP_ART = "mp_art"
    private const val KEY_MP_ARTIST = "mp_artist"
    private const val KEY_MP_PROGRESS = "mp_progress"
    private const val KEY_MP_BUFFER = "mp_buffer"
    private const val KEY_MP_NEXT = "mp_next"
    private const val KEY_MP_FAV = "mp_fav"
    private const val KEY_MP_OUT_DOT = "mp_out_dot"

    private val _bottomPlayer = MutableStateFlow(BottomPlayerBarConfig())
    val bottomPlayer: StateFlow<BottomPlayerBarConfig> = _bottomPlayer.asStateFlow()

    private val _miniplayer = MutableStateFlow(MiniplayerBarConfig())
    val miniplayer: StateFlow<MiniplayerBarConfig> = _miniplayer.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val bpStyle = BottomPlayerBarStyle.entries.firstOrNull {
            it.name == prefs.getString(KEY_BP_STYLE, null)
        } ?: BottomPlayerBarStyle.CLASSIC
        val rawSlots = prefs.getString(KEY_BP_SLOTS, null)
        val slots = rawSlots?.split(',')
            ?.mapNotNull { token -> BottomPlayerAction.entries.firstOrNull { it.name == token.trim() } }
            ?.take(5)
            ?.ifEmpty { null }
            ?: BottomPlayerBarConfig().slots

        val bpTheme = PlayerBarTheme.entries.firstOrNull {
            it.name == prefs.getString(KEY_BP_THEME, null)
        } ?: PlayerBarTheme.MATCH_SHELL
        _bottomPlayer.value = BottomPlayerBarConfig(
            style = bpStyle,
            theme = bpTheme,
            slots = slots,
            showSeekbar = prefs.getBoolean(KEY_BP_SEEKBAR, true),
            showTimeLabels = prefs.getBoolean(KEY_BP_TIMES, true),
            showCodecBadge = prefs.getBoolean(KEY_BP_CODEC, true),
        )

        val mpStyle = MiniplayerBarStyle.entries.firstOrNull {
            it.name == prefs.getString(KEY_MP_STYLE, null)
        } ?: MiniplayerBarStyle.FLOATING_PILL

        val mpTheme = PlayerBarTheme.entries.firstOrNull {
            it.name == prefs.getString(KEY_MP_THEME, null)
        } ?: PlayerBarTheme.MATCH_SHELL
        _miniplayer.value = MiniplayerBarConfig(
            style = mpStyle,
            theme = mpTheme,
            showArtwork = prefs.getBoolean(KEY_MP_ART, true),
            showArtist = prefs.getBoolean(KEY_MP_ARTIST, true),
            showProgressBar = prefs.getBoolean(KEY_MP_PROGRESS, true),
            showBufferedSegment = prefs.getBoolean(KEY_MP_BUFFER, true),
            showSkipNext = prefs.getBoolean(KEY_MP_NEXT, true),
            showFavorite = prefs.getBoolean(KEY_MP_FAV, false),
            showOutputDot = prefs.getBoolean(KEY_MP_OUT_DOT, true),
        )
        loaded = true
    }

    fun ensureLoaded(context: Context) {
        if (!loaded) load(context)
    }

    fun saveBottomPlayer(context: Context, next: BottomPlayerBarConfig) {
        val safe = next.copy(slots = next.slots.take(5).ifEmpty { listOf(BottomPlayerAction.PLAY_PAUSE) })
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString(KEY_BP_STYLE, safe.style.name)
            putString(KEY_BP_THEME, safe.theme.name)
            putString(KEY_BP_SLOTS, safe.slots.joinToString(",") { it.name })
            putBoolean(KEY_BP_SEEKBAR, safe.showSeekbar)
            putBoolean(KEY_BP_TIMES, safe.showTimeLabels)
            putBoolean(KEY_BP_CODEC, safe.showCodecBadge)
        }
        _bottomPlayer.value = safe
        loaded = true
    }

    fun saveMiniplayer(context: Context, next: MiniplayerBarConfig) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString(KEY_MP_STYLE, next.style.name)
            putString(KEY_MP_THEME, next.theme.name)
            putBoolean(KEY_MP_ART, next.showArtwork)
            putBoolean(KEY_MP_ARTIST, next.showArtist)
            putBoolean(KEY_MP_PROGRESS, next.showProgressBar)
            putBoolean(KEY_MP_BUFFER, next.showBufferedSegment)
            putBoolean(KEY_MP_NEXT, next.showSkipNext)
            putBoolean(KEY_MP_FAV, next.showFavorite)
            putBoolean(KEY_MP_OUT_DOT, next.showOutputDot)
        }
        _miniplayer.value = next
        loaded = true
    }

    fun updateBottomPlayer(context: Context, transform: (BottomPlayerBarConfig) -> BottomPlayerBarConfig) {
        ensureLoaded(context)
        saveBottomPlayer(context, transform(_bottomPlayer.value))
    }

    fun updateMiniplayer(context: Context, transform: (MiniplayerBarConfig) -> MiniplayerBarConfig) {
        ensureLoaded(context)
        saveMiniplayer(context, transform(_miniplayer.value))
    }
}
