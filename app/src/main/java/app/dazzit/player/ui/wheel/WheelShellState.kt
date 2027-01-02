package app.dazzit.player.ui.wheel

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.dazzit.player.dap.Action
import app.dazzit.player.dap.WheelAccel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.LibraryCategory

internal enum class WheelKind {
    ROOT, CATEGORY, GROUP, GENRES, GENRE, QUEUE, SEARCH, ACTIONS, PLAYLIST_PICK, DETAILS, HELP
}

/** One level of the list. It keeps its own highlighted row and scroll position. */
internal class WheelPage(
    val kind: WheelKind,
    val title: String,
    val category: LibraryCategory = LibraryCategory.SONGS,
    val arg: String = "",
    val tracks: List<LibraryTrack> = emptyList(),
    val queueIndex: Int = -1,
    val playlistId: String = "",
    val albumArtist: String = "",
    val previewLimit: Int? = null,
) {
    var index by mutableIntStateOf(0)
    var key: String? = null
    val list = LazyListState()
    /** Last built library rows, so going back does not flash an empty list. */
    var items: List<LibraryBrowserItem>? = null
}

/** Lives in the activity, so the place survives a visit to any other screen. */
internal class WheelShellState {
    val stack = mutableStateListOf(WheelPage(WheelKind.ROOT, "Dazz It!"))
    var searchQuery by mutableStateOf("")
    var letter by mutableStateOf<Char?>(null)
    val accel = WheelAccel()
    var handler: ((Action) -> Boolean)? = null

    fun push(page: WheelPage) {
        accel.reset()
        stack.add(page)
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        accel.reset()
        stack.removeAt(stack.lastIndex)
        return true
    }

    fun toRoot() {
        while (pop()) Unit
    }

    /** Where another screen asked the library to go. */
    fun jump(category: LibraryCategory, name: String) {
        toRoot()
        when {
            category == LibraryCategory.SONGS && name.isNotBlank() -> {
                searchQuery = name
                push(WheelPage(WheelKind.SEARCH, "Search"))
            }
            name.isBlank() -> push(WheelPage(WheelKind.CATEGORY, category.label, category))
            else -> push(WheelPage(WheelKind.GROUP, name, category, name))
        }
    }
}

/** A text field being typed with the wheel. */
internal class WheelText(
    val text: String,
    val secret: Boolean = false,
    val set: (String) -> Unit,
    val done: () -> Unit = {},
)

/** What the list needs from the app around it. */
internal class WheelHost(
    val state: WheelShellState,
    val openPlayer: () -> Unit,
    val openSettings: () -> Unit,
    val navigate: (Any) -> Unit,
    val openOutput: () -> Unit,
    val openApps: (() -> Unit)?,
    val switchMode: () -> Unit,
    val leave: () -> Unit,
    val typeText: (WheelText) -> Unit,
    val wheelControls: Boolean = true,
)

/** Null whenever the ordinary screens are in charge. */
internal val LocalWheelHost = compositionLocalOf<WheelHost?> { null }
