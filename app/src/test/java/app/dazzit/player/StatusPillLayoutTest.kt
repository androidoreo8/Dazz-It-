package app.dazzit.player

import android.view.View.MeasureSpec
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import app.dazzit.player.stream.cast.CastTarget
import app.dazzit.player.stream.cast.CastUiState
import app.dazzit.player.ui.components.FloatingStatusPill
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.TopStatusPill
import app.dazzit.player.ui.theme.DazzitMotionConfig
import app.dazzit.player.ui.theme.LocalDazzitMotion
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StatusPillLayoutTest {
    // One test: Compose keeps its frame clock between tests, and Robolectric resets the looper under it.
    @Test fun narrowPhoneAndSmallPlayer() {
        checkSlot(width = 320, deepPerformance = false)
        checkSlot(width = 384, deepPerformance = true)
    }

    private fun checkSlot(width: Int, deepPerformance: Boolean) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val view = ComposeView(controller.get())
            controller.get().setContentView(view)
            val notification = mutableStateOf(false)
            var stops = 0
            val speaker = "Living room speaker ".repeat(20).trimEnd()
            val status = CastUiState(target = CastTarget("tv", speaker), waitingForPlay = deepPerformance).speakerStatus!!
            view.setContent {
                CompositionLocalProvider(
                    LocalDazzitMotion provides DazzitMotionConfig(enabled = deepPerformance),
                    LocalDeepPerformanceMode provides deepPerformance,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        TopStatusPill(notification.value, status, { stops++ }, Modifier.align(Alignment.TopCenter)) {
                            FloatingStatusPill("Saved", Modifier.testTag("notice"), singleLine = true)
                        }
                    }
                }
            }

            val initial = nodes(view, width)
            val banner = initial.single { it.tag == "cast_banner" }.boundsInRoot
            val message = initial.single { it.text == status }
            val layouts = mutableListOf<TextLayoutResult>()
            assertTrue(message.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts))
            assertEquals(1, layouts.single().lineCount)
            assertTrue(layouts.single().isLineEllipsized(0))
            val stop = initial.single { it.config.getOrNull(SemanticsActions.OnClick) != null }
            val target = stop.boundsInRoot
            assertTrue(target.width >= 44 && target.height >= 44)
            assertTrue(message.boundsInRoot.right <= target.left && target.right <= width - 20)
            assertTrue(initial.single { it.text == "Stop" }.boundsInRoot.width > 0f)

            notification.value = true
            val notice = nodes(view, width)
            assertTrue(notice.none { it.tag == "cast_banner" || it.text == "Stop" })
            val replacement = notice.single { it.tag == "notice" }.boundsInRoot
            assertEquals(banner.top, replacement.top, 0.5f)
            assertEquals(banner.center.x, replacement.center.x, 0.5f)
            assertEquals(banner.height, replacement.height, 0.5f)

            notification.value = false
            val restored = nodes(view, width).single { it.config.getOrNull(SemanticsActions.OnClick) != null }
            assertTrue(restored.config[SemanticsActions.OnClick].action!!.invoke())
            assertEquals(1, stops)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private val SemanticsNode.tag get() = config.getOrNull(SemanticsProperties.TestTag)
    private val SemanticsNode.text get() = config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text

    private fun nodes(view: ComposeView, width: Int): List<SemanticsNode> {
        // A swap needs a few frames: recompose, then measure and place the new occupant.
        repeat(8) {
            Snapshot.sendApplyNotifications()
            ShadowLooper.idleMainLooper(32L, TimeUnit.MILLISECONDS)
            view.requestLayout()
            view.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(512, MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, width, 512)
        }
        val root = (view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode
        val result = mutableListOf<SemanticsNode>()
        fun visit(node: SemanticsNode) {
            result.add(node)
            node.children.forEach(::visit)
        }
        visit(root)
        return result
    }
}
