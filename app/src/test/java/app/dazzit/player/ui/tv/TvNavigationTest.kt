package app.dazzit.player.ui.tv

import android.app.UiModeManager
import android.content.pm.PackageManager
import android.content.Intent
import android.content.res.Configuration
import android.view.KeyEvent
import android.view.View.MeasureSpec
import android.view.ViewConfiguration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextLayoutResult
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.ListeningSessionEntry
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.data.UserSettings
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.AppUiShell
import app.dazzit.player.ui.components.AppUiShellHost
import app.dazzit.player.ui.components.LocalAppUiShell
import app.dazzit.player.ui.theme.DazzitMotionConfig
import app.dazzit.player.ui.theme.DazzitTheme
import app.dazzit.player.ui.wheel.*
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvNavigationTest {
    private fun screen(test: (ComponentActivity, ComposeView) -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            val view = ComposeView(activity)
            activity.setContentView(view)
            test(activity, view)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun nodes(view: ComposeView): List<SemanticsNode> {
        repeat(8) {
            Snapshot.sendApplyNotifications()
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS)
            // The outer host can keep exactly the same size when the keyed page changes.
            // Measure the new lazy content even if Android would reuse the child measurement.
            view.getChildAt(0).forceLayout()
            view.requestLayout()
            view.measure(MeasureSpec.makeMeasureSpec(960, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(540, MeasureSpec.EXACTLY))
            view.layout(0, 0, 960, 540)
            (view.getChildAt(0) as ViewRootForTest).measureAndLayoutForTest()
        }
        val root = (view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode
        return buildList {
            fun visit(node: SemanticsNode) {
                add(node)
                node.children.forEach(::visit)
            }
            visit(root)
        }
    }

    private val SemanticsNode.text get() = config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text

    private fun focused(view: ComposeView, title: String) {
        val all = nodes(view)
        val visible = all.mapNotNull { it.text }
        assertTrue("No focus for $title in $visible", all.any { it.config.getOrNull(SemanticsProperties.Focused) == true })
        val selected = all.filter { it.config.getOrNull(SemanticsProperties.Selected) == true }
        assertEquals("Expected one selection for $title in $visible", 1, selected.size)
        val active = selected.single()
        assertTrue("Expected $title, selected ${active.children.mapNotNull { it.text }} in $visible",
            active.children.any { it.text == title })
        val text = active.children.first { it.text == title }
        val bounds = active.boundsInRoot
        assertTrue(bounds.left >= 48 && bounds.right <= 912 && bounds.top >= 27 && bounds.bottom <= 513)
        assertEquals(active.size.height.toFloat(), bounds.height, 1f)
        val layouts = mutableListOf<TextLayoutResult>()
        assertTrue(text.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts))
        val layout = layouts.single()
        // Compose counts even a horizontal ellipsis as exceeding maxLines and therefore
        // didOverflowHeight. Check both the measured line and its visible bounds directly.
        assertEquals(1, layout.lineCount)
        assertTrue(layout.multiParagraph.height <= layout.size.height)
        assertTrue(layout.getLineTop(0) >= 0f)
        assertTrue(layout.getLineBottom(0) <= layout.size.height)
        assertTrue(text.boundsInRoot.height >= layout.size.height - 1)
        assertTrue(text.boundsInRoot.top >= bounds.top && text.boundsInRoot.bottom <= bounds.bottom)
        if (title.length > 100) assertTrue(layout.isLineEllipsized(0))
        else {
            assertFalse(layout.isLineEllipsized(0))
            assertFalse(layout.didOverflowHeight)
        }
    }

    private fun key(view: ComposeView, code: Int, hold: Boolean = false) {
        view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        if (hold) ShadowLooper.idleMainLooper(ViewConfiguration.getLongPressTimeout() + 80L, TimeUnit.MILLISECONDS)
        view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        nodes(view)
    }

    // Robolectric resets its looper between tests while Compose retains the frame clock.
    @Test fun televisionAndPhoneNavigation() {
        remoteRestoresRowsAfterMenuAndBack()
        homeShortcutsAndSearchCancellation()
        tvModeOrLeanbackWinsAndPhonesRetainTheirChosenShell()
        queueSelectionReturnsToOnePlayerAndSeekingAccelerates()
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        assertTrue(launcher.isTvLauncherStart())
        assertFalse(launcher.isTvSessionStart())
        assertFalse(Intent().isTvSessionStart())
        assertTrue(Intent().addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).isTvSessionStart())
    }

    private fun remoteRestoresRowsAfterMenuAndBack() = screen { activity, view ->
        val state = WheelShellState()
        val long = "Very long title ".repeat(15)
        val songs = mutableStateOf((0..15).toList())
        var plays = 0
        view.setContent {
            DazzitTheme(motionConfig = DazzitMotionConfig(enabled = false)) {
                TvSafeArea {
                    TvNavigation(state) { page ->
                        val items = when (page.kind) {
                            WheelKind.ACTIONS -> listOf(tvRow("Play next") { state.pop() })
                            else -> if (page.arg == TvScreen.LIBRARY.name) songs.value.map { n ->
                                WheelRow("song$n", if (n == 12) long else "Song $n", "Artist",
                                    menu = { state.push(WheelPage(WheelKind.ACTIONS, "Menu")) },
                                    open = { plays++ })
                            } else tvHomeRows(state) {}
                        }
                        TvList(page, items) { Box(Modifier.fillMaxWidth(.4f)) { TvHeading(page.title) } }
                    }
                }
            }
        }
        focused(view, "Now Playing")
        key(view, KeyEvent.KEYCODE_DPAD_UP)
        focused(view, "Now Playing")
        key(view, KeyEvent.KEYCODE_DPAD_DOWN)
        focused(view, "Library")
        key(view, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(TvScreen.LIBRARY.name, state.stack.last().arg)
        focused(view, "Song 0")
        repeat(12) { key(view, KeyEvent.KEYCODE_DPAD_DOWN) }
        focused(view, long)
        key(view, KeyEvent.KEYCODE_DPAD_CENTER, hold = true)
        assertEquals(0, plays)
        assertEquals(WheelKind.ACTIONS, state.stack.last().kind)
        focused(view, "Play next")
        songs.value = listOf(100) + songs.value
        activity.onBackPressedDispatcher.onBackPressed()
        focused(view, long)
        key(view, KeyEvent.KEYCODE_ENTER)
        assertEquals(1, plays)
        activity.onBackPressedDispatcher.onBackPressed()
        focused(view, "Library")
        assertEquals(1, state.stack.size)
        assertFalse(activity.onBackPressedDispatcher.hasEnabledCallbacks())
    }

    private fun homeShortcutsAndSearchCancellation() = screen { _, view ->
        val state = WheelShellState()
        val home = TvHomeState()
        var field: WheelText? = null
        val links = tvHomeRows(state) { field = it }.associateBy { it.title }
        val start = listOf(tvRow("Search online") {}, tvRow("Pair a phone") {}, tvRow("Sign in") {})
        view.setContent {
            DazzitTheme(motionConfig = DazzitMotionConfig(enabled = false)) {
                TvSafeArea {
                    TvHomeLayout(state.stack.first(), home, links, start, null, false, null, null, null)
                }
            }
        }
        focused(view, "Search online")
        key(view, KeyEvent.KEYCODE_DPAD_DOWN)
        focused(view, "Pair a phone")
        key(view, KeyEvent.KEYCODE_DPAD_RIGHT)
        focused(view, "Sign in")
        key(view, KeyEvent.KEYCODE_DPAD_DOWN)
        focused(view, "Library")
        key(view, KeyEvent.KEYCODE_DPAD_RIGHT)
        focused(view, "Search")
        key(view, KeyEvent.KEYCODE_DPAD_CENTER)
        val search = checkNotNull(field)
        assertEquals(1, state.stack.size)
        search.set("")
        assertEquals(1, state.stack.size)
        search.set("Artist")
        assertEquals(WheelKind.SEARCH, state.stack.last().kind)
        assertEquals("Artist", state.searchQuery)
    }

    private fun tvModeOrLeanbackWinsAndPhonesRetainTheirChosenShell() = screen { activity, view ->
        val manager = checkNotNull(activity.getSystemService(UiModeManager::class.java))
        val pm = shadowOf(activity.packageManager)
        pm.setSystemFeature(PackageManager.FEATURE_LEANBACK, false)
        shadowOf(manager).setCurrentModeType(Configuration.UI_MODE_TYPE_TELEVISION)
        assertTrue(activity.isTelevision())
        shadowOf(manager).setCurrentModeType(Configuration.UI_MODE_TYPE_NORMAL)
        pm.setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        assertTrue(activity.isTelevision())
        pm.setSystemFeature(PackageManager.FEATURE_LEANBACK, false)
        assertFalse(activity.isTelevision())
        val selected = mutableStateOf(AppUiShell.XROSS_MEDIA_BAR)
        view.setContent {
            if (activity.isTelevision()) Text("TV")
            else AppUiShellHost(selected.value) { Text(LocalAppUiShell.current.title) }
        }
        AppUiShell.entries.filter { it.isAvailable }.forEach {
            selected.value = it
            assertTrue(nodes(view).any { node -> node.text == it.title })
        }
    }

    private fun queueSelectionReturnsToOnePlayerAndSeekingAccelerates() {
        val state = WheelShellState()
        state.showPlayer()
        val player = state.stack.last()
        state.push(WheelPage(WheelKind.QUEUE, "Queue"))
        state.showPlayer()
        assertSame(player, state.stack.last())
        assertTrue(state.pop())
        assertFalse(state.pop())
        assertEquals(5_000L, tvSeek(0, 60_000, true, 0))
        assertEquals(15_000L, tvSeek(5_000, 60_000, true, 6))
        assertEquals(60_000L, tvSeek(45_000, 60_000, true, 20))
        assertEquals(0L, tvSeek(20_000, 60_000, false, 20))
        assertEquals("Unavailable", tvLabel("https://example.invalid/a?token=test"))
        assertEquals("1 day", tvCount(1, "day"))
        assertEquals("3 days", tvCount(3, "day"))
        assertEquals("1 artist", tvCount(1, "artist"))
        assertEquals("2 songs", tvCount(2, "song"))
        val online = LibraryTrack(
            id = "yt:abc12345678", title = "Song A", artist = "Artist A", album = "Album A",
            codec = LocalCodec.OPUS, format = AudioFormat(48_000, 16, 2),
            durationMs = 180_000L, bitrateKbps = 128, videoId = "abc12345678",
        )
        val queued = online.copy(id = "yt:def12345678", title = "Song B", videoId = "def12345678")
        val log = listOf(
            ListeningSessionEntry(id = online.id, title = online.title, artist = online.artist,
                album = online.album, codecName = "OPUS", isLossless = false, sampleRate = 48_000,
                bitDepth = 16, startedAtMs = 100L, durationMs = 60_000L, dateIso = "2027-01-02", hourOfDay = 10),
            ListeningSessionEntry(id = queued.id, title = queued.title, artist = queued.artist,
                album = queued.album, codecName = "OPUS", isLossless = false, sampleRate = 48_000,
                bitDepth = 16, startedAtMs = 200L, durationMs = 60_000L, dateIso = "2027-01-02", hourOfDay = 10),
        )
        val ui = DazzitUiState(
            activeTrack = online,
            upNextQueue = listOf(queued),
            listeningStatsData = ListeningStatsData(playLog = log),
        )
        assertEquals(listOf(queued.id, online.id), tvRecentTracks(ui).map { it.id })
        assertTrue(tvRecentTracks(ui.copy(settings = UserSettings(homeFeedMode = HomeFeedMode.LOCAL))).isEmpty())
    }
}
