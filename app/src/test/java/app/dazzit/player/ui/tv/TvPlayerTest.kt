package app.dazzit.player.ui.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.KeyEvent
import android.view.View.MeasureSpec
import android.view.ViewConfiguration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.core.content.ContextCompat
import app.dazzit.player.R
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.UserSettings
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.EmbeddedArtCache
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.LocalTelevisionPlayer
import app.dazzit.player.ui.screens.StudioPlayer
import app.dazzit.player.ui.theme.DazzitMotionConfig
import app.dazzit.player.ui.theme.DazzitTheme
import app.dazzit.player.ui.theme.ProvideDazzitAdaptive
import app.dazzit.player.ui.wheel.WheelKind
import app.dazzit.player.ui.wheel.WheelPage
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvPlayerTest {
    private val sampleLyrics = TrackLyrics(
        lines = listOf(
            LyricLine(0L, "Harbor lights along the wall"),
            LyricLine(55_000L, "Keep the needles in the groove"),
            LyricLine(70_000L, "Quiet echoes down the hall"),
            LyricLine(95_000L, "Soft guitars begin to move"),
        ),
        isSynced = true,
        sourceLabel = "Sample",
    )

    @Suppress("UNCHECKED_CAST")
    private fun preloadSampleArtwork(activity: ComponentActivity): Uri {
        val uri = Uri.parse("android.resource://${activity.packageName}/${R.drawable.studio_evening_light}")
        val drawable = checkNotNull(ContextCompat.getDrawable(activity, R.drawable.studio_evening_light))
        val bmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, bmp.width, bmp.height)
        drawable.draw(canvas)
        val img = bmp.asImageBitmap()
        val cacheField = EmbeddedArtCache::class.java.getDeclaredField("cache").apply { isAccessible = true }
        val sizesField = EmbeddedArtCache::class.java.getDeclaredField("sizes").apply { isAccessible = true }
        val cache = cacheField.get(EmbeddedArtCache) as LruCache<String, ImageBitmap>
        val sizes = sizesField.get(EmbeddedArtCache) as MutableMap<String, MutableSet<Int>>
        listOf(0, 256, 512).forEach { dim ->
            cache.put("${uri}_$dim", img)
            synchronized(sizes) { sizes.getOrPut(uri.toString()) { mutableSetOf() }.add(dim) }
        }
        return uri
    }

    private fun sampleState(activity: ComponentActivity, option: TvPlayerOption, showLyrics: Boolean = false): DazzitUiState {
        val uri = preloadSampleArtwork(activity)
        val track = LibraryTrack(
            id = "tv:sample",
            uri = uri,
            title = "Evening Light",
            artist = "Dazz It!",
            album = "Quiet Sessions",
            codec = LocalCodec.FLAC,
            format = AudioFormat(44_100, 16, 2),
            durationMs = 180_000L,
            bitrateKbps = 0,
        )
        return DazzitUiState(
            settings = option.applyTo(UserSettings(animationsEnabled = false)),
            activeTrack = track,
            queue = listOf(track),
            isPlaying = false,
            positionMs = 62_000L,
            durationMs = track.durationMs,
            playbackState = PlaybackState.Paused(62_000L),
            showLyrics = showLyrics,
            activeLyrics = sampleLyrics,
        )
    }

    private var frameClock = BroadcastFrameClock()
    private var frameTimeNanos = 0L

    private fun withScreen(test: (ComponentActivity, ComposeView) -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        // Earlier Robolectric Compose tests leave AndroidUiDispatcher.Main bound to a reset
        // looper/choreographer, so give each screen a Recomposer on the current test looper.
        val mainHandler = Handler(Looper.getMainLooper())
        val dispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                mainHandler.post(block)
            }
        }
        val clock = BroadcastFrameClock()
        val job = SupervisorJob()
        val scope = CoroutineScope(job + dispatcher + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        frameClock = clock
        frameTimeNanos = 0L
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        try {
            val activity = controller.get()
            val view = ComposeView(activity)
            view.setParentCompositionContext(recomposer)
            activity.setContentView(view)
            view.dispatchWindowFocusChanged(true)
            test(activity, view)
        } finally {
            recomposer.cancel()
            job.cancel()
            controller.pause().stop().destroy()
        }
    }

    private fun layout(view: ComposeView, widthPx: Int, heightPx: Int): List<SemanticsNode> {
        repeat(8) {
            Snapshot.sendApplyNotifications()
            ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS)
            frameTimeNanos += 16_000_000L
            frameClock.sendFrame(frameTimeNanos)
            ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS)
            view.getChildAt(0).forceLayout()
            view.requestLayout()
            view.measure(
                MeasureSpec.makeMeasureSpec(widthPx, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(heightPx, MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, widthPx, heightPx)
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

    private fun diag(activity: ComponentActivity, view: ComposeView, nodes: List<SemanticsNode>): String {
        val focused = nodes.filter { it.focused() }.map {
            it.tag() ?: it.config.getOrNull(SemanticsProperties.ContentDescription) ?: it.config.getOrNull(SemanticsProperties.Text)
        }
        val tagged = nodes.filter { it.tag() != null }.map { "${it.tag()}(f=${it.focused()},s=${it.selected()})" }
        val child = view.getChildAt(0)
        return "life=${activity.lifecycle.currentState} winFocus=${view.hasWindowFocus()} viewFocus=${view.hasFocus()} " +
            "childFocus=${child?.hasFocus()} childFocusable=${child?.isFocusable}/${child?.isFocusableInTouchMode} " +
            "touch=${view.isInTouchMode} findFocus=${view.findFocus()?.javaClass?.simpleName} focused=$focused tagged=$tagged"
    }

    private fun key(view: ComposeView, widthPx: Int, heightPx: Int, code: Int, hold: Boolean = false) {
        view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        if (hold) ShadowLooper.idleMainLooper(ViewConfiguration.getLongPressTimeout() + 80L, TimeUnit.MILLISECONDS)
        view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        layout(view, widthPx, heightPx)
    }

    private fun SemanticsNode.tag() = config.getOrNull(SemanticsProperties.TestTag)
    private fun SemanticsNode.selected() = config.getOrNull(SemanticsProperties.Selected) == true
    private fun SemanticsNode.focused() = config.getOrNull(SemanticsProperties.Focused) == true

    private fun saveShot(view: ComposeView, widthPx: Int, heightPx: Int, name: String) {
        val folder = System.getenv("DAZZIT_TV_SHOTS")?.let(::File) ?: return
        folder.mkdirs()
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val file = File(folder, "$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    // Robolectric resets its looper between tests while Compose retains the frame clock.
    @Test
    fun televisionPlayersAndControls() {
        playerOptionsAndPhoneDefaultUnchanged()
        remoteControlsFocusOrderAndMenuWork()
        everyPlayerRendersAt1080pAnd720pInSafeAreaAndSavesPicker()
    }

    private fun playerOptionsAndPhoneDefaultUnchanged() = withScreen { _, view ->
        assertTrue(tvPlayerOptions.none { it.style == PlayerUiStyle.DAZHU_GD })
        assertTrue(tvPlayerOptions.map { it.style }.toSet().containsAll(PlayerUiStyle.selectable))
        var seenPhoneDefault: Boolean? = null
        view.setContent { seenPhoneDefault = LocalTelevisionPlayer.current }
        layout(view, 960, 540)
        assertEquals(false, seenPhoneDefault)
    }

    private fun remoteControlsFocusOrderAndMenuWork() = withScreen { activity, view ->
        val w = 960
        val h = 540
        var plays = 0
        var prevs = 0
        var nexts = 0
        var queues = 0
        var lyrics = 0
        var likes = 0
        var styles = 0
        var menus = 0
        val seeks = mutableListOf<Boolean>()
        val option = tvPlayerOptions.first()
        val state = sampleState(activity, option)

        view.setContent {
            DazzitTheme(darkTheme = true, motionConfig = DazzitMotionConfig(enabled = false)) {
                CompositionLocalProvider(LocalDeepPerformanceMode provides true) {
                    TvSafeArea {
                        ProvideDazzitAdaptive {
                            TvPlayerSurface(
                                ui = state,
                                positionMs = state.positionMs,
                                onTogglePlayPause = { plays++ },
                                onPrevious = { prevs++ },
                                onNext = { nexts++ },
                                onSeekPreview = { forward, _ -> seeks += forward },
                                onOpenQueue = { queues++ },
                                onToggleLyrics = { lyrics++ },
                                onToggleLike = { likes++ },
                                onOpenStylePicker = { styles++ },
                                onOpenSongMenu = { menus++ },
                                deck = { StudioPlayer(state, animate = false, open = false, lyrics = false) },
                            )
                        }
                    }
                }
            }
        }

        val initial = layout(view, w, h)
        assertTrue("Initial focus missing: ${diag(activity, view, initial)}", initial.any { it.tag() == "tv_player_surface" && it.focused() })
        assertTrue("Initial strip missing: ${diag(activity, view, initial)}", initial.any { it.tag() == "tv_player_strip" })

        // Short OK plays/pauses; Hold OK opens song menu; Left/Right seek.
        key(view, w, h, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, plays)
        key(view, w, h, KeyEvent.KEYCODE_DPAD_CENTER, hold = true)
        assertEquals(1, plays)
        assertEquals(1, menus)
        key(view, w, h, KeyEvent.KEYCODE_DPAD_LEFT)
        key(view, w, h, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(listOf(false, true), seeks)

        // Down reveals the 8-button control row, landing on Play/Pause.
        key(view, w, h, KeyEvent.KEYCODE_DPAD_DOWN)
        var nodes = layout(view, w, h)
        assertTrue(nodes.any { it.tag() == "tv_player_controls" })
        assertTrue(nodes.any { it.tag() == "tv_control_play" && it.selected() })

        // Hold OK on Play inside control row also opens song menu.
        key(view, w, h, KeyEvent.KEYCODE_DPAD_CENTER, hold = true)
        assertEquals(2, menus)

        // Traverse to Previous (index 0) and stop at end.
        key(view, w, h, KeyEvent.KEYCODE_DPAD_LEFT)
        key(view, w, h, KeyEvent.KEYCODE_DPAD_LEFT)
        nodes = layout(view, w, h)
        assertTrue(nodes.any { it.tag() == "tv_control_previous" && it.selected() })
        key(view, w, h, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, prevs)

        val expected = listOf(
            "tv_control_play" to { assertEquals(2, plays) },
            "tv_control_next" to { assertEquals(1, nexts) },
            "tv_control_queue" to { assertEquals(1, queues) },
            "tv_control_lyrics" to { assertEquals(1, lyrics) },
            "tv_control_like" to { assertEquals(1, likes) },
            "tv_control_style" to { assertEquals(1, styles) },
        )
        expected.forEach { (tag, check) ->
            key(view, w, h, KeyEvent.KEYCODE_DPAD_RIGHT)
            nodes = layout(view, w, h)
            assertTrue("Expected $tag selected", nodes.any { it.tag() == tag && it.selected() })
            key(view, w, h, KeyEvent.KEYCODE_DPAD_CENTER)
            check()
        }

        // Right to Full screen, activate, confirm strip & controls hide, Back exits full screen.
        key(view, w, h, KeyEvent.KEYCODE_DPAD_RIGHT)
        key(view, w, h, KeyEvent.KEYCODE_DPAD_RIGHT) // clamped at end
        nodes = layout(view, w, h)
        assertTrue(nodes.any { it.tag() == "tv_control_fullscreen" && it.selected() })
        key(view, w, h, KeyEvent.KEYCODE_DPAD_CENTER)
        nodes = layout(view, w, h)
        assertTrue(nodes.none { it.tag() == "tv_player_controls" })
        assertTrue(nodes.none { it.tag() == "tv_player_strip" })
        activity.onBackPressedDispatcher.onBackPressed()
        nodes = layout(view, w, h)
        assertTrue(nodes.any { it.tag() == "tv_player_strip" })

        // Down then Up hides control row and keeps focus on surface.
        key(view, w, h, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(layout(view, w, h).any { it.tag() == "tv_player_controls" })
        key(view, w, h, KeyEvent.KEYCODE_DPAD_UP)
        nodes = layout(view, w, h)
        assertTrue(nodes.none { it.tag() == "tv_player_controls" })
        assertTrue(nodes.any { it.tag() == "tv_player_surface" && it.focused() })

        // Down then Back hides control row.
        key(view, w, h, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(layout(view, w, h).any { it.tag() == "tv_player_controls" })
        activity.onBackPressedDispatcher.onBackPressed()
        assertTrue(layout(view, w, h).none { it.tag() == "tv_player_controls" })
    }

    private fun everyPlayerRendersAt1080pAnd720pInSafeAreaAndSavesPicker() = withScreen { activity, view ->
        val active = mutableStateOf(sampleState(activity, tvPlayerOptions.first()))
        view.setContent {
            val current = active.value
            DazzitTheme(darkTheme = true, motionConfig = DazzitMotionConfig(enabled = false)) {
                CompositionLocalProvider(LocalDeepPerformanceMode provides true) {
                    TvSafeArea {
                        ProvideDazzitAdaptive {
                            TvPlayerSurface(
                                ui = current,
                                positionMs = current.positionMs,
                                onTogglePlayPause = {},
                                onPrevious = {},
                                onNext = {},
                                onSeekPreview = { _, _ -> },
                                onOpenQueue = {},
                                onToggleLyrics = {},
                                onToggleLike = {},
                                onOpenStylePicker = {},
                                onOpenSongMenu = {},
                                deck = { StudioPlayer(current, animate = false, open = false, lyrics = current.showLyrics) },
                            )
                        }
                    }
                }
            }
        }

        val sizes = listOf(960 to 540, 640 to 360)
        for ((w, h) in sizes) {
            val leftEdge = w * 0.05f - 1f
            val rightEdge = w * 0.95f + 1f
            val topEdge = h * 0.05f - 1f
            val bottomEdge = h * 0.95f + 1f
            for (option in tvPlayerOptions) {
                active.value = sampleState(activity, option)
                val nodes = layout(view, w, h)
                if (w == 960 && h == 540) saveShot(view, w, h, option.id)
                assertTrue("${option.id} missing player focus at ${w}x${h}: ${diag(activity, view, nodes)}",
                    nodes.any { it.tag() == "tv_player_surface" && it.focused() })
                assertTrue("${option.id} fell back to plain list at ${w}x${h}",
                    nodes.none { it.tag() == "tv_list" })

                key(view, w, h, KeyEvent.KEYCODE_DPAD_DOWN)
                val openNodes = layout(view, w, h)
                val controlNodes = openNodes.filter { it.tag()?.startsWith("tv_control_") == true }
                assertEquals("${option.id} control count at ${w}x${h}", 8, controlNodes.size)
                controlNodes.forEach { node ->
                    val b = node.boundsInRoot
                    assertTrue(
                        "${option.id} ${node.tag()} out of safe area $b at ${w}x${h}",
                        b.left >= leftEdge && b.right <= rightEdge && b.top >= topEdge && b.bottom <= bottomEdge,
                    )
                }
                if (w == 960 && h == 540 && option.id == "vinyl_standard") {
                    saveShot(view, w, h, "vinyl_standard_controls")
                }
                key(view, w, h, KeyEvent.KEYCODE_DPAD_UP)
            }
        }

        // Capture a lyrics-beside-deck shot at 1080p.
        active.value = sampleState(activity, tvPlayerOptions.first { it.id == "vinyl_standard" }, showLyrics = true)
        layout(view, 960, 540)
        saveShot(view, 960, 540, "vinyl_standard_lyrics")

        // Verify the arrow-key player picker updates preview and saves selection.
        var picked: TvPlayerOption? = null
        val pickerPage = WheelPage(WheelKind.ROOT, "Player style", arg = TvScreen.PLAYER_STYLE.name)
        val pickerUi = sampleState(activity, tvPlayerOptions.first())
        view.setContent {
            DazzitTheme(darkTheme = true, motionConfig = DazzitMotionConfig(enabled = false)) {
                CompositionLocalProvider(LocalDeepPerformanceMode provides true) {
                    TvSafeArea {
                        ProvideDazzitAdaptive {
                            TvPlayerPickerLayout(pickerUi, pickerPage) { picked = it }
                        }
                    }
                }
            }
        }
        val pickerNodes = layout(view, 960, 540)
        assertTrue(pickerNodes.any { it.tag() == "tv_player_picker" })
        assertTrue(pickerNodes.any { it.tag() == "tv_player_picker_preview" })
        key(view, 960, 540, KeyEvent.KEYCODE_DPAD_DOWN)
        key(view, 960, 540, KeyEvent.KEYCODE_DPAD_DOWN)
        key(view, 960, 540, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(tvPlayerOptions[2].id, picked?.id)
    }
}
