package app.dazzit.player.widget

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.R
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.data.WoodSpecies
import app.dazzit.player.ui.theme.XmbColorTheme
import app.dazzit.player.ui.theme.extractArtworkPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws every face and layout for real, so a face that throws is caught before a home screen shows it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetRenderTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val songSizes = listOf(110 to 48, 110 to 110, 250 to 64, 250 to 180, 150 to 300, 320 to 320)
        .map { (w, h) -> WidgetSizeDp(w, h) }
    private val full = WidgetSamples.content()
    private val empty = WidgetContent()

    private fun draw(kind: WidgetKind, config: WidgetConfig, size: WidgetSizeDp, content: WidgetContent = full, scale: Float = 1f): WidgetDrawing {
        val drawing = WidgetRenderer.draw(context, kind, config, size, scale, content, recordBoxes = true)
        val name = "$kind ${config.face} ${config.library} ${config.finish} ${size.width}x${size.height}"
        assertEquals(name, size.width, drawing.bitmap.width)
        assertEquals(name, size.height, drawing.bitmap.height)
        assertTrue(name, hasInk(drawing.bitmap))
        assertTrue(name, drawing.touches.size in 1..WidgetViews.MAX_TOUCHES)
        assertTrue(name, drawing.touches.all { it.label.isNotBlank() })
        assertLayoutClean(name + (if (content === empty) " empty" else ""), kind, config, size, drawing)
        keepPicture(name + (if (content === empty) " empty" else "") + " ${config.controls} ${config.stats} ${config.progress} ${config.backdrop} ${config.accent} ${config.woodSpecies}") {
            WidgetRenderer.draw(context, kind, config, size, 2f, content).bitmap
        }
        return drawing
    }

    private fun assertLayoutClean(name: String, kind: WidgetKind, config: WidgetConfig, size: WidgetSizeDp, drawing: WidgetDrawing) {
        val (padX, padY) = effectivePadding(size.width.toFloat(), size.height.toFloat(), config.paddingDp.toFloat())
        val allowArtOverlap = kind == WidgetKind.LIBRARY &&
            config.library in setOf(WidgetLibraryLook.STACK, WidgetLibraryLook.FLOW, WidgetLibraryLook.ARC)
        drawing.boxes.forEachIndexed { i, box ->
            val f = box.frame
            assertTrue("$name empty box ${box.kind}:${box.label} $f", f.width > 0f && f.height > 0f)
            if (box.bleed) {
                assertTrue(
                    "$name bleed out of widget ${box.label} $f",
                    f.left >= -0.8f && f.top >= -0.8f && f.right <= size.width + 0.8f && f.bottom <= size.height + 0.8f,
                )
            } else {
                assertTrue(
                    "$name out of padded bounds ${box.kind}:${box.label} $f pad=($padX,$padY)",
                    f.left >= padX - 0.8f && f.top >= padY - 0.8f &&
                        f.right <= size.width - padX + 0.8f && f.bottom <= size.height - padY + 0.8f,
                )
            }
            drawing.boxes.drop(i + 1).forEach { other ->
                if (box.bleed || other.bleed) return@forEach
                if (allowArtOverlap && box.kind == WidgetBoxKind.ART && other.kind == WidgetBoxKind.ART) return@forEach
                assertFalse(
                    "$name overlap ${box.kind}:${box.label} $f vs ${other.kind}:${other.label} ${other.frame}",
                    overlaps(f, other.frame),
                )
            }
        }
    }

    private fun overlaps(a: Frame, b: Frame) =
        minOf(a.right, b.right) - maxOf(a.left, b.left) > 0.6f && minOf(a.bottom, b.bottom) - maxOf(a.top, b.top) > 0.6f

    /** With DAZZIT_WIDGET_SHOTS set, every drawing is also saved, so people can look at it. */
    private fun keepPicture(name: String, picture: () -> Bitmap) {
        val folder = System.getenv("DAZZIT_WIDGET_SHOTS")?.let(::File) ?: return
        folder.mkdirs()
        val file = File(folder, name.replace(Regex("[^A-Za-z0-9]+"), "-") + ".png")
        if (!file.exists()) file.outputStream().use { picture().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun hasInk(bitmap: Bitmap): Boolean {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels.any { it ushr 24 > 40 } && pixels.toSet().size > 4
    }

    @Test
    fun everyFaceDrawsAtEverySize() {
        for (face in WidgetFace.entries) for (size in songSizes) {
            val config = WidgetConfigs.default(WidgetKind.PLAYER).copy(face = face, showAlbum = true, showTime = true, showFileType = true)
            draw(WidgetKind.PLAYER, config, size)
            draw(WidgetKind.PLAYER, config.copy(tone = WidgetTone.LIGHT), size, empty)
        }
    }

    @Test
    fun everyLibraryLookDraws() {
        for (look in WidgetLibraryLook.entries) for (size in songSizes) {
            val config = WidgetConfigs.default(WidgetKind.LIBRARY).copy(library = look)
            draw(WidgetKind.LIBRARY, config, size)
            draw(WidgetKind.LIBRARY, config.copy(tap = WidgetTap.OPEN, artShape = WidgetArtShape.CIRCLE), size, empty)
        }
    }

    @Test
    fun theOtherKindsDraw() {
        for (size in songSizes + WidgetSizeDp(60, 48)) {
            WidgetControls.entries.forEach {
                draw(WidgetKind.CONTROLS, WidgetConfigs.default(WidgetKind.CONTROLS).copy(controls = it), size)
                draw(WidgetKind.CONTROLS, WidgetConfigs.default(WidgetKind.CONTROLS).copy(controls = it), size, empty)
            }
            WidgetStats.entries.forEach {
                draw(WidgetKind.STATS, WidgetConfigs.default(WidgetKind.STATS).copy(stats = it), size)
                draw(WidgetKind.STATS, WidgetConfigs.default(WidgetKind.STATS).copy(stats = it), size, empty)
            }
            draw(WidgetKind.HOME, WidgetConfigs.default(WidgetKind.HOME), size)
            draw(WidgetKind.HOME, WidgetConfigs.default(WidgetKind.HOME), size, empty)
            draw(WidgetKind.TRIP, WidgetConfigs.default(WidgetKind.TRIP), size)
            draw(WidgetKind.TRIP, WidgetConfigs.default(WidgetKind.TRIP), size, empty)
        }
    }

    @Test
    fun brightCoverGetsReadableScrim() {
        val whiteBmp = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.WHITE) }
        val whiteArt = whiteBmp.asImageBitmap()
        val palette = extractArtworkPalette(whiteBmp)
        val look = widgetLook(WidgetConfigs.default(WidgetKind.PLAYER), palette, systemDark = true, XmbColorTheme.DEFAULT)
        val scrim = adaptiveScrimAlpha(whiteArt, look, baseAlpha = 0.44f)
        assertTrue(contrastRatio(lerp(Color.White, Color.Black, scrim).luminance(), look.ink.luminance()) >= 4.5f)
        val brightContent = WidgetSamples.content().let {
            WidgetContent(it.state, art = whiteArt, before = whiteArt, after = whiteArt, shelf = it.shelf, stats = it.stats, volume = it.volume)
        }
        draw(WidgetKind.PLAYER, WidgetConfigs.default(WidgetKind.PLAYER).copy(face = WidgetFace.CARD), WidgetSizeDp(250, 180), brightContent)
        draw(WidgetKind.PLAYER, WidgetConfigs.default(WidgetKind.PLAYER).copy(face = WidgetFace.DAZZLE_FLOW), WidgetSizeDp(250, 180), brightContent)
        draw(WidgetKind.PLAYER, WidgetConfigs.default(WidgetKind.PLAYER).copy(face = WidgetFace.DAZZLE, backdrop = WidgetBackdrop.ARTWORK), WidgetSizeDp(250, 180), brightContent)
    }

    @Test
    fun everySurfaceAndProgressBarDraws() {
        val size = WidgetSizeDp(250, 150)
        val base = WidgetConfigs.default(WidgetKind.PLAYER).copy(backdrop = WidgetBackdrop.SURFACE)
        for (finish in SurfaceFinish.entries) for (tone in WidgetTone.entries) draw(WidgetKind.PLAYER, base.copy(finish = finish, tone = tone), size)
        WoodSpecies.entries.forEach { draw(WidgetKind.PLAYER, base.copy(finish = SurfaceFinish.WOOD, woodSpecies = it), size) }
        SeekbarStyle.entries.forEach { draw(WidgetKind.PLAYER, base.copy(progress = it), size) }
        WidgetBackdrop.entries.forEach { draw(WidgetKind.PLAYER, base.copy(backdrop = it, cornerDp = 0, opacity = 0.4f), size) }
        WidgetAccent.entries.forEach { draw(WidgetKind.PLAYER, base.copy(accent = it), size) }
    }

    @Test
    fun playTurnsIntoPauseAndCoversCarryTheirSong() {
        val config = WidgetConfigs.default(WidgetKind.PLAYER)
        val playing = draw(WidgetKind.PLAYER, config, WidgetSizeDp(250, 180))
        assertTrue(playing.touches.any { it.label == "Pause" && it.action == WidgetAction.Command(WidgetCommand.PAUSE) })
        val idle = draw(WidgetKind.PLAYER, config, WidgetSizeDp(250, 180), empty)
        assertTrue(idle.touches.any { it.label == "Play" && it.action == WidgetAction.Command(WidgetCommand.PLAY) })
        val shelf = draw(WidgetKind.LIBRARY, WidgetConfigs.default(WidgetKind.LIBRARY), WidgetSizeDp(250, 110))
        assertTrue(shelf.touches.any { (it.action as? WidgetAction.PlayItem)?.key == "sample:0" })
    }

    @Test
    fun theDrawingLandsInTheWidgetLayout() {
        val views = WidgetViews.build(
            context, 7, WidgetKind.PLAYER, WidgetConfigs.default(WidgetKind.PLAYER), listOf(WidgetSizeDp(250, 180)), full,
        )
        val root = views.apply(context, FrameLayout(context))
        assertNotNull(root.findViewById<View>(R.id.widget_face))
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_slot_1).visibility)
        assertEquals("Evening Light. Harbor Radio. Open Dazz It!", root.findViewById<View>(R.id.widget_hit_1).contentDescription)
        assertTrue(root.findViewById<View>(R.id.widget_hit_2).hasOnClickListeners())
        assertEquals(View.GONE, root.findViewById<View>(R.id.widget_slot_18).visibility)
    }

    @Test
    fun looksAreKeptPerWidgetAndFollowARestore() {
        val look = WidgetConfig(cornerDp = 3)
        WidgetStore.save(context, 11, look)
        WidgetStore.save(context, 12, look.copy(cornerDp = 4))
        assertEquals(3, WidgetStore.load(context, 11, WidgetKind.PLAYER).cornerDp)
        // The new ids can be the old ones the other way round.
        WidgetStore.restored(context, intArrayOf(11, 12), intArrayOf(12, 11))
        assertEquals(3, WidgetStore.saved(context, 12)?.cornerDp)
        assertEquals(4, WidgetStore.saved(context, 11)?.cornerDp)
        WidgetStore.delete(context, intArrayOf(11))
        assertNull(WidgetStore.saved(context, 11))
        assertEquals(WidgetConfigs.default(WidgetKind.STATS), WidgetStore.load(context, 11, WidgetKind.STATS))

        WidgetStore.setPending(context, WidgetKind.HOME, look)
        assertNull(WidgetStore.takePending(context, WidgetKind.TRIP))
        assertEquals(look.cornerDp, WidgetStore.takePending(context, WidgetKind.HOME)?.cornerDp)
        assertNull(WidgetStore.takePending(context, WidgetKind.HOME))

        WidgetStore.savePreset(context, WidgetPreset("Oak", WidgetKind.PLAYER, look))
        assertFalse(WidgetStore.presets(context).isEmpty())
        WidgetStore.deletePreset(context, WidgetPreset("Oak", WidgetKind.PLAYER, look))
        assertTrue(WidgetStore.presets(context).isEmpty())
    }

    @Test
    fun theSameContentIsNotDrawnTwice() {
        val sizes = listOf(WidgetSizeDp(250, 180))
        val card = WidgetConfig(face = WidgetFace.CARD, showProgress = false)
        fun at(ms: Long, config: WidgetConfig) = WidgetViews.signature(
            WidgetKind.PLAYER, config, sizes, WidgetContent(state = WidgetSamples.state.copy(positionMs = ms)),
        )
        assertEquals(at(1_000L, card), at(50_000L, card))
        assertFalse(at(1_000L, card.copy(face = WidgetFace.CASSETTE)) == at(50_000L, card.copy(face = WidgetFace.CASSETTE)))
        assertFalse(at(1_000L, card) == at(1_000L, card.copy(cornerDp = 2)))
    }
}
