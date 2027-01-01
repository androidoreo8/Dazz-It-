package app.dazzit.player.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.data.formatWrappedDuration
import app.dazzit.player.ui.components.drawSlimSeekbar
import app.dazzit.player.ui.components.isSlim
import app.dazzit.player.ui.screens.drawStyledSeekbar
import app.dazzit.player.ui.theme.XmbColorTheme
import app.dazzit.player.ui.theme.extractArtworkPalette
import app.dazzit.player.ui.theme.fallbackPaletteForKey
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What tapping a part of a widget does. */
internal sealed interface WidgetAction {
    /** A broadcast to the player, so it also works when the app is not running. */
    data class Command(val command: WidgetCommand) : WidgetAction

    /** Opens the app, at a place in it when one is named. */
    data class Open(val destination: String? = null) : WidgetAction

    /** One of the player's own shortcuts that needs the app on screen. */
    data class Shortcut(val id: String) : WidgetAction

    data class PlayItem(val key: String, val source: WidgetSource, val playlistId: String) : WidgetAction
}

internal data class WidgetTouch(val frame: Frame, val label: String, val action: WidgetAction)

internal class WidgetDrawing(
    val bitmap: Bitmap,
    val size: WidgetSizeDp,
    val touches: List<WidgetTouch>,
    val boxes: List<WidgetBox> = emptyList(),
)

/** One cover on a library widget. [open] names the place in the app it belongs to. */
internal class ShelfTile(
    val key: String,
    val title: String,
    val subtitle: String,
    val open: String,
    val art: ImageBitmap? = null,
)

/** Volume as a widget shows it. */
internal data class WidgetVolume(val percent: Int = 0, val muted: Boolean = false)

/** Everything there is to show. Loaded once and used for every size of a widget. */
internal class WidgetContent(
    val state: WidgetPlayerState = WidgetPlayerState(),
    val art: ImageBitmap? = null,
    val before: ImageBitmap? = null,
    val after: ImageBitmap? = null,
    val shelf: List<ShelfTile> = emptyList(),
    val stats: WidgetStatsState = WidgetStatsState(),
    val volume: WidgetVolume = WidgetVolume(),
    val systemDark: Boolean = true,
    val appTheme: XmbColorTheme = XmbColorTheme.DEFAULT,
    val appAccent: Long = 0L,
) {
    /** The cover that colours the widget: the song's, or the first on the shelf. */
    fun lead(kind: WidgetKind): ImageBitmap? = if (kind == WidgetKind.LIBRARY) shelf.firstOrNull()?.art ?: art else art
}

/**
 * Draws a whole widget into one bitmap and says which parts can be tapped. Used by the home screen,
 * the live preview in settings, the widget picker and the tests, so they can never disagree.
 */
internal object WidgetRenderer {
    fun draw(
        context: Context,
        kind: WidgetKind,
        config: WidgetConfig,
        size: WidgetSizeDp,
        pixelsPerDp: Float,
        content: WidgetContent,
        recordBoxes: Boolean = false,
    ): WidgetDrawing {
        val width = (size.width * pixelsPerDp).roundToInt().coerceAtLeast(1)
        val height = (size.height * pixelsPerDp).roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val lead = content.lead(kind)
        val palette = if (lead != null) extractArtworkPalette(lead.asAndroidBitmap())
        else fallbackPaletteForKey(content.state.title.ifBlank { null })
        val look = widgetLook(config, palette, content.systemDark, content.appTheme, content.appAccent)
        val soft = lead?.let(::softened)
        val fontScale = context.resources.configuration.fontScale.coerceIn(0.9f, 1.2f)
        val face = FacePainter(
            kind = kind,
            config = config,
            size = size,
            content = content,
            look = look,
            pen = WidgetPen(context, shadow = look.floating),
            textScale = config.textScale * fontScale,
            recordBoxes = recordBoxes,
        )
        CanvasDrawScope().draw(
            Density(pixelsPerDp, 1f),
            LayoutDirection.Ltr,
            Canvas(bitmap.asImageBitmap()),
            Size(width.toFloat(), height.toFloat()),
        ) {
            face.paint(this, lead, soft)
        }
        return WidgetDrawing(bitmap, size, face.touches, face.boxes)
    }
}

private class FacePainter(
    private val kind: WidgetKind,
    private val config: WidgetConfig,
    private val size: WidgetSizeDp,
    private val content: WidgetContent,
    private val look: WidgetLook,
    private val pen: WidgetPen,
    private val textScale: Float,
    private val recordBoxes: Boolean,
) {
    private val state = content.state
    private val wide = size.width.toFloat()
    private val high = size.height.toFloat()
    private val full = Frame(0f, 0f, wide, high)
    private val pad = config.paddingDp.toFloat()
    private val effPad = effectivePadding(wide, high, pad)
    private val padX = effPad.first
    private val padY = effPad.second
    val touches = mutableListOf<WidgetTouch>()
    val boxes = mutableListOf<WidgetBox>()

    fun paint(scope: DrawScope, lead: ImageBitmap?, soft: ImageBitmap?) = with(scope) {
        val all = Rect(Offset.Zero, this.size)
        val corner = min(config.cornerDp.dp.toPx(), min(all.width, all.height) / 2f)
        val outline = if (corner < 1f) Path().apply { addRect(all) } else cornered(all, corner)
        widgetSurface(config, look, lead, soft, outline)
        when (kind) {
            WidgetKind.PLAYER, WidgetKind.HOME, WidgetKind.TRIP -> player(outline, soft)
            WidgetKind.LIBRARY -> library()
            WidgetKind.CONTROLS -> if (config.controls == WidgetControls.VOLUME) volume() else controls()
            WidgetKind.STATS -> if (config.stats == WidgetStats.TILES) statTiles() else statGauge()
        }
    }

    private fun touch(frame: Frame, label: String, action: WidgetAction) {
        touches += WidgetTouch(frame, label, action)
    }

    private fun box(kind: WidgetBoxKind, label: String, frame: Frame, bleed: Boolean = false) {
        if (recordBoxes) boxes += WidgetBox(kind, label, frame, bleed)
    }

    // ---- Song ----

    private fun title(): String = state.title.ifBlank {
        when (kind) {
            WidgetKind.HOME -> "Jump into your music"
            WidgetKind.TRIP -> "Make a Rive playlist"
            else -> "Not playing"
        }
    }

    /** The words are part of the picture, so a screen reader gets them from here. */
    private fun spokenSong(): String =
        listOf(state.title, state.artist, "Open Dazz It!").filter { it.isNotBlank() }.joinToString(". ")

    private fun spokenStats(stats: WidgetStatsState): String =
        "Today ${formatWrappedDuration(stats.todayMs)}. Streak ${days(stats.streak)}. Open Dazz Wazz It"

    private fun extraLines(): List<String> = buildList {
        if (config.showArtist && state.artist.isNotBlank()) add(state.artist)
        if (config.showAlbum && state.album.isNotBlank()) add(state.album)
        val facts = buildList {
            if (state.route.isNotBlank()) add(state.route)
            if (config.showTime) timeLeft(state.positionMs, state.durationMs).takeIf { it.isNotBlank() }?.let(::add)
            if (config.showFileType && state.codec.isNotBlank() && state.codec != "UNKNOWN") add(state.codec)
        }
        if (facts.isNotEmpty()) add(facts.joinToString(", "))
    }

    private fun DrawScope.player(outline: Path, soft: ImageBitmap?) {
        val lines = extraLines()
        val shape = widgetShape(wide.toInt(), high.toInt())
        val buttonOnly = (wide < 96f && high < 72f) || (kind == WidgetKind.HOME && wide < 140f && high < 72f)
        val plan = planPlayer(
            PlayerNeeds(
                width = wide,
                height = high,
                padding = pad,
                face = config.face,
                buttons = config.actions(),
                title = config.showTitle,
                lines = lines.size,
                progress = config.showProgress && state.hasTrack,
                textScale = textScale,
                buttonScale = config.buttonScale,
                artScale = config.artScale,
                buttonOnly = buttonOnly,
            ),
        )
        touch(full, spokenSong(), WidgetAction.Open())
        val moment = DeckMoment(state, content.art, soft, content.before, content.after, look, config, pen)
        plan.deck?.let {
            deck(config.face, moment, px(it), outline)
            box(WidgetBoxKind.ART, "deck", it, bleed = config.face.isBleed && shape != WidgetShape.MICRO)
        }
        plan.text?.let {
            words(px(it), config.showTitle, lines.take(plan.lines), minimalHero = config.face == WidgetFace.MINIMAL && it.height >= 80f, bar = high < 80f)
            box(WidgetBoxKind.TEXT, "song", it)
        }
        plan.progress?.let {
            progress(px(it), moment.progress)
            box(WidgetBoxKind.PROGRESS, "progress", it)
        }
        plan.buttons.forEach { button(it) }
    }

    /** The title and what goes under it, centred on the height they were given. */
    private fun DrawScope.words(
        at: Rect,
        withTitle: Boolean,
        lines: List<String>,
        minimalHero: Boolean = false,
        bar: Boolean = false,
    ) {
        val baseTitleDp = when {
            minimalHero && at.width >= 240.dp.toPx() && at.height >= 140.dp.toPx() -> 28f
            minimalHero -> 22f
            bar -> 14f
            else -> TITLE_SIZE
        }
        val baseSmallDp = when {
            minimalHero && baseTitleDp >= 28f -> 17f
            minimalHero -> 15f
            else -> SMALL_SIZE
        }
        val rawTitleH = if (withTitle) (if (minimalHero) baseTitleDp * 1.28f else TITLE_LINE_DP) * textScale * density else 0f
        val rawLineH = (if (minimalHero) baseSmallDp * 1.32f else SMALL_LINE_DP) * textScale * density
        val rawGap = if (minimalHero && withTitle && lines.isNotEmpty()) 4.dp.toPx() else 0f
        val rawTotal = rawTitleH + rawGap + rawLineH * lines.size
        val fitScale = if (rawTotal > at.height && rawTotal > 0f) at.height / rawTotal else 1f
        val titleHeight = rawTitleH * fitScale
        val lineHeight = rawLineH * fitScale
        val gap = rawGap * fitScale
        var top = at.center.y - (titleHeight + gap + lineHeight * lines.size) / 2f
        if (withTitle && titleHeight >= 8f) {
            pen.line(
                this, title(), Rect(at.left, top, at.right, top + titleHeight),
                baseTitleDp * textScale * fitScale * density, look.ink,
                if (minimalHero) WidgetPen.BOLD else WidgetPen.STRONG, config.align,
            )
            top += titleHeight + gap
        }
        lines.forEachIndexed { idx, text ->
            val sizeDp = if (minimalHero && idx > 0) baseSmallDp - 2f else baseSmallDp
            pen.line(
                this, text, Rect(at.left, top, at.right, top + lineHeight),
                sizeDp * textScale * fitScale * density, look.softInk, WidgetPen.PLAIN, config.align,
            )
            top += lineHeight
        }
    }

    private fun DrawScope.progress(at: Rect, value: Float) {
        val style = config.progress
        when {
            style.isSlim -> {
                // drawSlimSeekbar insets both ends by 6.dp; widen the scene by 6.dp so the track aligns flush with `at`.
                val inset = 6f * density
                val expanded = Rect(at.left - inset, at.top, at.right + inset, at.bottom)
                scene(expanded, expanded.width / density) {
                    drawSlimSeekbar(style, value, value, look.ink, look.accent, 0f)
                }
            }
            style == SeekbarStyle.CENTERED_WAVE -> {
                val count = (at.width / 5.dp.toPx()).toInt().coerceIn(8, 72)
                val bars = songBars(state.uri.ifBlank { state.title }.hashCode(), count)
                val slot = at.width / count
                val barW = slot * 0.5f
                val firstX = at.left + barW / 2f
                val lastX = at.right - barW / 2f
                bars.forEachIndexed { i, level ->
                    val x = if (count <= 1) at.center.x else firstX + (lastX - firstX) * i / (count - 1)
                    val half = at.height * 0.42f * level
                    drawLine(
                        if ((i + 0.5f) / count <= value) look.accent else look.faintInk,
                        Offset(x, at.center.y - half),
                        Offset(x, at.center.y + half),
                        barW,
                        StrokeCap.Round,
                    )
                }
            }
            style == SeekbarStyle.CLASSIC_LINEAR -> level(at, value, 6.dp.toPx())
            else -> {
                // drawStyledSeekbar insets both ends by 6.dp in its scaled coordinate space (width * 1.4f).
                val scale = 1.4f
                val inset = (6f / scale) * density
                val expanded = Rect(at.left - inset, at.top, at.right + inset, at.bottom)
                scene(expanded, expanded.width / density * scale) {
                    drawStyledSeekbar(style, value, look.accent, look.faintInk)
                }
            }
        }
    }

    private fun DrawScope.level(at: Rect, value: Float, thick: Float) {
        val corner = CornerRadius(thick / 2f)
        val top = at.center.y - thick / 2f
        drawRoundRect(look.faintInk, Offset(at.left, top), Size(at.width, thick), corner)
        val shown = at.width * value.coerceIn(0f, 1f)
        if (shown > 0f) drawRoundRect(look.accent, Offset(at.left, top), Size(max(shown, thick), thick), corner)
    }

    private fun DrawScope.button(spot: ButtonSpot) {
        val at = px(spot.frame)
        val button = spot.button
        val maxSide = (min(at.width, at.height) - 4.dp.toPx()).coerceAtLeast(1f)
        val baseSide = (spot.visualDp ?: 42f).dp.toPx() * config.buttonScale
        val side = min(maxSide, baseSide)
        val active = button == WidgetButton.LIKE && state.liked ||
            button == WidgetButton.MUTE && content.volume.muted
        val main = button == WidgetButton.PLAY
        val locked = state.transportLocked && when (button) {
            WidgetButton.PLAY, WidgetButton.NEXT, WidgetButton.PREVIOUS, WidgetButton.MODE,
            WidgetButton.RADIO, WidgetButton.SMART_DJ -> true
            else -> false
        }
        if (main) {
            drawCircle(if (locked) look.softInk else look.accent, side / 2f, at.center)
            drawCircle(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.22f), Color.Transparent),
                    at.center.y - side / 2f,
                    at.center.y + side / 2f,
                ),
                side / 2f,
                at.center,
            )
        } else {
            // The same quiet plate as the player's buttons.
            drawCircle(look.ink.copy(alpha = if (look.floating) 0.20f else 0.12f), side / 2f, at.center)
            drawCircle(look.ink.copy(alpha = 0.18f), side / 2f, at.center, style = Stroke(0.75.dp.toPx()))
        }
        val optical = if (main && !state.isPlaying) Offset(side * 0.04f, 0f) else Offset.Zero
        icon(
            button.icon(state),
            at.center + optical,
            side * if (main) 0.60f else 0.52f,
            if (main) look.onAccent else if (locked) look.softInk else if (active) look.accent else look.ink,
        )
        if (!locked) touch(spot.frame, button.spoken(state), button.action(state.isPlaying))
        box(WidgetBoxKind.BUTTON, button.id, spot.frame)
    }

    // ---- Library ----

    private fun DrawScope.library() {
        val plan = planShelf(wide, high, pad, config.library, config.showTitle, textScale)
        val tiles = content.shelf.take(plan.tiles.size)
        val heading = if (config.source == WidgetSource.PLAYLIST && config.playlistName.isNotBlank()) config.playlistName else config.source.title
        plan.header?.let {
            pen.line(this, heading, px(it), 13f * textScale * density, look.softInk, WidgetPen.STRONG, config.align)
            box(WidgetBoxKind.TEXT, "shelf_header", it)
        }
        if (tiles.isEmpty()) {
            touch(full, "Nothing here yet. Open library", WidgetAction.Open("library:SONGS"))
            emptyLibrary(plan.header)
            return
        }
        touch(full, "Open library", WidgetAction.Open("library:SONGS"))
        val pairs = tiles.zip(plan.tiles)
        when (config.library) {
            WidgetLibraryLook.LIST -> pairs.forEach { (tile, frame) -> row(tile, frame) }
            WidgetLibraryLook.STACK -> stack(pairs, plan.captions, plan.header)
            WidgetLibraryLook.FLOW -> coverFlow(pairs, plan.captions)
            WidgetLibraryLook.ARC -> {
                pairs.asReversed().forEach { (tile, frame) ->
                    val far = pairs.indexOfFirst { it.first === tile }
                    artTile(tile, frame, if (far == 0) 1f else 0.94f - 0.10f * ((far + 1) / 2))
                }
                plan.centerCaption?.let { centerCaption(pairs.first().first, it) }
            }
            WidgetLibraryLook.COVERS, WidgetLibraryLook.GRID -> pairs.forEach { (tile, frame) ->
                artTile(tile, frame, 1f)
                if (plan.captions) caption(tile.title, frame)
            }
        }
    }

    private fun DrawScope.emptyLibrary(header: Frame?) {
        val top = header?.let { it.bottom + 4f } ?: padY
        val body = Frame(padX, top, wide - padX, high - padY)
        if (high < 80f) {
            if (wide < 150f) {
                val side = min(24f, min(body.width, body.height) - 2f).coerceAtLeast(14f)
                icon(WidgetButton.LIBRARY.icon(state), px(body).center, side.dp.toPx(), look.softInk)
                box(WidgetBoxKind.ART, "empty_icon", Frame.sized(body.centerX - side / 2f, body.centerY - side / 2f, side, side))
            } else {
                val side = min(22f, body.height - 4f).coerceAtLeast(14f)
                val gap = 8f
                val fontSize = 12.5f * min(textScale, 1.05f) * density
                val textW = min(pen.width("Nothing here yet", fontSize, WidgetPen.PLAIN) / density, body.width - side - gap)
                val totalW = side + gap + textW
                val startX = body.centerX - totalW / 2f
                val iconFrame = Frame.sized(startX, body.centerY - side / 2f, side, side)
                icon(WidgetButton.LIBRARY.icon(state), px(iconFrame).center, side.dp.toPx(), look.softInk)
                box(WidgetBoxKind.ART, "empty_icon", iconFrame)
                val textFrame = Frame(iconFrame.right + gap, body.centerY - 10f, min(body.right, iconFrame.right + gap + textW + 2f), body.centerY + 10f)
                pen.line(this, "Nothing here yet", px(textFrame), fontSize, look.softInk, WidgetPen.PLAIN, WidgetAlign.START)
                box(WidgetBoxKind.TEXT, "empty_text", textFrame)
            }
            return
        }
        val showAction = body.height >= 78f
        val lineH = SMALL_LINE_DP * min(textScale, 1.1f)
        val iconSide = min(28f, (body.height - lineH - (if (showAction) lineH + 4f else 0f) - 8f)).coerceAtLeast(0f)
        val iconPart = if (iconSide >= 16f) iconSide + 6f else 0f
        val actionPart = if (showAction) lineH + 4f else 0f
        var y = body.centerY - (iconPart + lineH + actionPart) / 2f
        if (iconSide >= 16f) {
            val iconFrame = Frame.sized(body.centerX - iconSide / 2f, y, iconSide, iconSide)
            icon(WidgetButton.LIBRARY.icon(state), px(iconFrame).center, iconSide.dp.toPx(), look.softInk)
            box(WidgetBoxKind.ART, "empty_icon", iconFrame)
            y += iconSide + 6f
        }
        val titleFrame = Frame(body.left, y, body.right, y + lineH)
        pen.line(
            this, "Nothing here yet", px(titleFrame),
            SMALL_SIZE * min(textScale, 1.1f) * density, look.softInk, WidgetPen.PLAIN, WidgetAlign.CENTER,
        )
        box(WidgetBoxKind.TEXT, "empty_text", titleFrame)
        if (showAction) {
            val actionFrame = Frame(body.left, titleFrame.bottom + 4f, body.right, min(body.bottom, titleFrame.bottom + 4f + lineH))
            pen.line(
                this, "Open library", px(actionFrame),
                11.5f * min(textScale, 1.1f) * density, look.accent, WidgetPen.STRONG, WidgetAlign.CENTER,
            )
            box(WidgetBoxKind.TEXT, "empty_action", actionFrame)
        }
    }

    private fun DrawScope.artTile(tile: ShelfTile, frame: Frame, alpha: Float) {
        val boxRect = px(frame)
        val inner = if (config.artScale < 1f) {
            val by = boxRect.width * (1f - config.artScale) / 2f
            Rect(boxRect.left + by, boxRect.top + by, boxRect.right - by, boxRect.bottom - by)
        } else boxRect
        framedCover(config, tile.art, inner, blankFor(tile), alpha)
        box(WidgetBoxKind.ART, tile.key, frame)
        touchTile(tile, frame)
    }

    private fun DrawScope.caption(text: String, over: Frame) {
        val capH = SMALL_LINE_DP * textScale
        val top = over.bottom + 2f
        val bottom = min(high - padY, top + capH)
        if (bottom - top < 8f) return
        val frame = Frame(over.left, top, over.right, bottom)
        pen.line(
            this, text, px(frame),
            11f * textScale * density, look.ink, WidgetPen.PLAIN,
            if (config.align == WidgetAlign.START && config.artShape != WidgetArtShape.CIRCLE) WidgetAlign.START else WidgetAlign.CENTER,
        )
        box(WidgetBoxKind.TEXT, "cap:$text", frame)
    }

    private fun DrawScope.centerCaption(tile: ShelfTile, area: Frame) {
        val showTitle = config.showTitle
        val showSub = config.showArtist && tile.subtitle.isNotBlank()
        if (!showTitle && !showSub) return
        val titleH = if (showTitle) TITLE_LINE_DP * textScale else 0f
        val subH = if (showSub) SMALL_LINE_DP * textScale else 0f
        val fitScale = if (titleH + subH > area.height && titleH + subH > 0f) area.height / (titleH + subH) else 1f
        var y = area.centerY - (titleH + subH) * fitScale / 2f
        if (showTitle) {
            val frame = Frame(area.left, y, area.right, y + titleH * fitScale)
            pen.line(this, tile.title, px(frame), 13.5f * textScale * fitScale * density, look.ink, WidgetPen.STRONG, WidgetAlign.CENTER)
            box(WidgetBoxKind.TEXT, "arc_title", frame)
            y += titleH * fitScale
        }
        if (showSub) {
            val frame = Frame(area.left, y, area.right, y + subH * fitScale)
            pen.line(this, tile.subtitle, px(frame), 11.5f * textScale * fitScale * density, look.softInk, WidgetPen.PLAIN, WidgetAlign.CENTER)
            box(WidgetBoxKind.TEXT, "arc_sub", frame)
        }
    }

    private fun DrawScope.row(tile: ShelfTile, frame: Frame) {
        val maxCover = if (wide < 180f) 42f else 56f
        val side = min(frame.height - (if (high < 64f) 4f else 8f), maxCover) * config.artScale.coerceAtMost(1f)
        val art = Frame.sized(frame.left, frame.centerY - side / 2f, side, side)
        framedCover(config, tile.art, px(art), blankFor(tile))
        box(WidgetBoxKind.ART, tile.key, art)
        val left = art.right + (if (wide < 140f) 8f else 10f)
        if (frame.right - left >= 20f && (config.showTitle || config.showArtist)) {
            val showTitle = config.showTitle
            val compactRow = high < 64f
            val titleH = if (showTitle) (if (compactRow) 16f else TITLE_LINE_DP) * min(textScale, if (compactRow) 1.05f else textScale) else 0f
            val smallH = SMALL_LINE_DP * textScale
            val showSub = !compactRow && config.showArtist && tile.subtitle.isNotBlank() && titleH + smallH <= frame.height
            var y = frame.centerY - (titleH + if (showSub) smallH else 0f) / 2f
            if (showTitle) {
                val f = Frame(left, y, frame.right, y + titleH)
                pen.line(this, tile.title, px(f), (if (compactRow) 12.5f else 13.5f) * min(textScale, if (compactRow) 1.05f else textScale) * density, look.ink)
                box(WidgetBoxKind.TEXT, "row_t:${tile.key}", f)
                y += titleH
            }
            if (showSub) {
                val f = Frame(left, y, frame.right, y + smallH)
                pen.line(this, tile.subtitle, px(f), 11.5f * textScale * density, look.softInk, WidgetPen.PLAIN)
                box(WidgetBoxKind.TEXT, "row_s:${tile.key}", f)
            }
        }
        touch(frame, spoken(tile), tileAction(tile))
    }

    private fun DrawScope.stack(pairs: List<Pair<ShelfTile, Frame>>, captions: Boolean, header: Frame?) {
        val turns = listOf(0f, 3.5f, 7f)
        pairs.withIndex().toList().asReversed().forEach { (i, pair) ->
            val rect = px(pair.second)
            rotate(turns[i % turns.size], Offset(rect.center.x, rect.bottom)) {
                framedCover(config, pair.first.art, rect, blankFor(pair.first), 1f - i * 0.14f)
            }
        }
        val first = pairs.first().second
        val last = pairs.last().second
        val fanSwing = last.width * 0.13f
        val union = Frame(first.left, first.top, min(wide - padX, last.right + fanSwing), last.bottom)
        box(WidgetBoxKind.ART, "stack_art", union)
        touch(first, spoken(pairs.first().first), tileAction(pairs.first().first))
        if (!captions) return
        val left = last.right + fanSwing + 10f
        if (wide - padX - left < 36f) return
        val areaTop = header?.let { it.bottom + 4f } ?: padY
        val areaBottom = high - padY
        val areaH = (areaBottom - areaTop).coerceAtLeast(0f)
        val names = pairs.map { it.first }
        val rowHeight = max(36f, 40f * textScale)
        val rows = min(names.size, (areaH / rowHeight).toInt().coerceAtLeast(1))
        val effectiveRowH = min(rowHeight, areaH / rows)
        val top = areaTop + (areaH - rows * effectiveRowH) / 2f
        names.take(rows).forEachIndexed { i, item ->
            val at = Frame.sized(left, top + i * effectiveRowH, wide - padX - left, effectiveRowH)
            val showSub = config.showArtist && item.subtitle.isNotBlank() && effectiveRowH >= 30f * textScale
            val titleH = min(18f * textScale, if (showSub) effectiveRowH * 0.56f else effectiveRowH)
            val subH = if (showSub) min(15f * textScale, effectiveRowH - titleH) else 0f
            val blockTop = at.centerY - (titleH + subH) / 2f
            val tf = Frame(at.left, blockTop, at.right, blockTop + titleH)
            pen.line(
                this, item.title, px(tf),
                (if (i == 0) 14f else 12.5f) * textScale * density, if (i == 0) look.ink else look.softInk,
            )
            box(WidgetBoxKind.TEXT, "stack_t:$i", tf)
            if (showSub) {
                val sf = Frame(at.left, tf.bottom, at.right, tf.bottom + subH)
                pen.line(
                    this, item.subtitle, px(sf),
                    11.5f * textScale * density, look.softInk, WidgetPen.PLAIN,
                )
                box(WidgetBoxKind.TEXT, "stack_s:$i", sf)
            }
            touch(at, spoken(item), tileAction(item))
        }
    }

    private fun DrawScope.coverFlow(pairs: List<Pair<ShelfTile, Frame>>, captions: Boolean) {
        // Far covers first so the middle one ends up on top.
        for (i in pairs.indices.reversed()) {
            val (tile, frame) = pairs[i]
            if (i == 0) {
                framedCover(config, tile.art, px(frame), blankFor(tile))
            } else {
                val left = i % 2 == 1
                leaningCover(tile.art, px(frame), blankFor(tile), nearLeft = left, depth = 0.10f, alpha = 1f - 0.10f * ((i - 1) / 2))
            }
            box(WidgetBoxKind.ART, tile.key, frame)
            touchTile(tile, frame)
        }
        if (!captions) return
        val (tile, frame) = pairs.first()
        val areaTop = frame.bottom + 4f
        val areaBottom = high - padY
        if (areaBottom - areaTop < 12f) return
        val showSub = config.showArtist && tile.subtitle.isNotBlank() && areaBottom - areaTop >= 28f * textScale
        val titleH = min(19f * textScale, if (showSub) (areaBottom - areaTop) * 0.56f else areaBottom - areaTop)
        val across = Frame(padX, areaTop, wide - padX, areaTop + titleH)
        pen.line(this, tile.title, px(across), 13.5f * textScale * density, look.ink, WidgetPen.STRONG, WidgetAlign.CENTER)
        box(WidgetBoxKind.TEXT, "flow_title", across)
        if (showSub) {
            val under = Frame(padX, across.bottom, wide - padX, min(areaBottom, across.bottom + 15f * textScale))
            if (under.height > 10f) {
                pen.line(this, tile.subtitle, px(under), 11.5f * textScale * density, look.softInk, WidgetPen.PLAIN, WidgetAlign.CENTER)
                box(WidgetBoxKind.TEXT, "flow_sub", under)
            }
        }
    }

    /** A sliver of a cover at the side is too small to hit on purpose, so it only decorates. */
    private fun touchTile(tile: ShelfTile, frame: Frame) {
        if (frame.width >= 36f || tile === content.shelf.first()) touch(frame, spoken(tile), tileAction(tile))
    }

    private fun blankFor(tile: ShelfTile): Color = fallbackPaletteForKey(tile.key).dominant

    private fun spoken(tile: ShelfTile): String =
        (if (config.tap == WidgetTap.PLAY) "Play " else "Open ") + tile.title

    private fun tileAction(tile: ShelfTile): WidgetAction = when (config.tap) {
        WidgetTap.PLAY -> WidgetAction.PlayItem(tile.key, config.source, config.playlistId)
        WidgetTap.OPEN -> WidgetAction.Open(tile.open)
    }

    // ---- Buttons and volume ----

    private fun DrawScope.controls() {
        touch(full, spokenSong(), WidgetAction.Open())
        val lines = extraLines()
        val textHeight = when {
            !config.showTitle || high < 112f -> 0f
            lines.isNotEmpty() && high >= 130f -> (TITLE_LINE_DP + SMALL_LINE_DP) * textScale
            else -> TITLE_LINE_DP * textScale
        }
        val textBottom = if (textHeight > 0f) {
            val tf = Frame(padX, padY, wide - padX, padY + textHeight)
            words(px(tf), true, if (textHeight > TITLE_LINE_DP * textScale) lines.take(1) else emptyList())
            box(WidgetBoxKind.TEXT, "controls_title", tf)
            tf.bottom + 4f
        } else 0f
        val areaH = high - textBottom
        planControls(wide, areaH, pad, config.actions()).forEach { spot ->
            val f = spot.frame
            val topOff = textBottom
            button(ButtonSpot(spot.button, f.copy(top = f.top + topOff, bottom = f.bottom + topOff), spot.visualDp))
        }
    }

    private fun DrawScope.volume() {
        touch(full, "Open Dazz It!", WidgetAction.Open())
        val volume = content.volume
        val shown = if (volume.muted) 0f else volume.percent / 100f
        val text = if (volume.muted || volume.percent == 0) "Muted" else "${volume.percent}%"
        // grip = 1f makes drawSlimSeekbar draw flush to `at` with zero horizontal inset.
        fun DrawScope.bar(at: Rect) = scene(at, at.width / density) {
            drawSlimSeekbar(SeekbarStyle.DAZZLE, shown, shown, look.accent, look.accent, 1f)
        }
        val down = WidgetButton.VOLUME_DOWN
        val up = WidgetButton.VOLUME_UP
        val mute = WidgetButton.MUTE
        if (high < 104f) {
            val inner = Frame(padX, padY, wide - padX, high - padY)
            if (wide < 96f) {
                val cellW = min(inner.width, 48f)
                val cellH = min(inner.height, 44f)
                val visual = min(min(cellW, cellH) - 6f, 34f)
                button(ButtonSpot(mute, Frame.sized(inner.centerX - cellW / 2f, inner.centerY - cellH / 2f, cellW, cellH), visual))
                return
            }
            if (wide < 190f) {
                val gap = 4f
                val cellW = ((inner.width - gap) / 2f).coerceAtLeast(1f)
                val cellH = min(inner.height, 44f)
                val visual = min(min(cellW, cellH) - 6f, 34f)
                val top = inner.centerY - cellH / 2f
                button(ButtonSpot(down, Frame.sized(inner.left, top, cellW, cellH), visual))
                button(ButtonSpot(up, Frame.sized(inner.left + cellW + gap, top, cellW, cellH), visual))
                return
            }
            val rowTop = inner.centerY - 22f
            val rowBot = inner.centerY + 22f
            val btnW = 44f
            val withMute = inner.width >= 216f
            val visual = 36f
            button(ButtonSpot(down, Frame(inner.left, rowTop, inner.left + btnW, rowBot), visual))
            button(ButtonSpot(up, Frame(inner.right - btnW, rowTop, inner.right, rowBot), visual))
            if (withMute) {
                button(ButtonSpot(mute, Frame(inner.right - btnW * 2f - 4f, rowTop, inner.right - btnW - 4f, rowBot), visual))
            }
            val midLeft = inner.left + btnW + 8f
            val midRight = inner.right - (if (withMute) btnW * 2f + 12f else btnW + 8f)
            if (midRight - midLeft >= 40f) {
                val labelFrame = Frame(midLeft, rowTop, midRight, inner.centerY + 1f)
                pen.line(
                    this, text, px(labelFrame),
                    13.5f * min(textScale, 1.05f) * density, look.ink, WidgetPen.STRONG, WidgetAlign.CENTER, shrink = true,
                )
                box(WidgetBoxKind.TEXT, "vol_pct", labelFrame)
                val barFrame = Frame(midLeft, inner.centerY + 3f, midRight, rowBot)
                bar(px(barFrame))
                box(WidgetBoxKind.PROGRESS, "vol_bar", barFrame)
            }
            return
        }
        val rowTop = high - padY - 48f
        val inner = Frame(padX, padY, wide - padX, rowTop - 8f)
        val barHeight = 16f
        val figure = min((inner.height - barHeight - 4f).coerceAtLeast(18f), 64f)
        val top = inner.centerY - (figure + 4f + barHeight) / 2f
        val pctFrame = Frame(inner.left, top, inner.right, top + figure)
        pen.line(
            this, text, px(pctFrame), figure * 0.68f * density,
            look.ink, WidgetPen.BOLD, WidgetAlign.CENTER, shrink = true,
        )
        box(WidgetBoxKind.TEXT, "vol_pct", pctFrame)
        val barFrame = Frame(inner.left, pctFrame.bottom + 4f, inner.right, pctFrame.bottom + 4f + barHeight)
        bar(px(barFrame))
        box(WidgetBoxKind.PROGRESS, "vol_bar", barFrame)
        val cell = min((wide - 2 * padX) / 3f, 72f)
        val shownButtons = if (cell < WIDGET_TOUCH_DP) listOf(down, up) else listOf(down, mute, up)
        val btnCell = min((wide - 2 * padX) / shownButtons.size, 72f)
        val left = wide / 2f - btnCell * shownButtons.size / 2f
        val visual = min(btnCell - 6f, 42f)
        shownButtons.forEachIndexed { i, item ->
            button(ButtonSpot(item, Frame.sized(left + i * btnCell, rowTop, btnCell, 48f), visual))
        }
    }

    // ---- Listening ----

    private fun plays(count: Int) = if (count == 1) "1 play" else "$count plays"

    private fun days(count: Int) = if (count == 1) "1 day" else "$count days"

    private fun DrawScope.statGauge() {
        val stats = content.stats
        touch(full, spokenStats(stats), WidgetAction.Open("recap"))
        val inner = Frame(padX, padY, wide - padX, high - padY)
        // Tiny sizes show the number only so nothing overlaps the dial or sibling labels.
        if ((wide < 150f && high < 72f) || wide < 96f) {
            val numberSize = min(inner.height * 0.62f, 20f * min(textScale, 1.15f)) * density
            pen.line(
                this, formatWrappedDuration(stats.todayMs), px(inner),
                numberSize, look.ink, WidgetPen.BOLD, WidgetAlign.CENTER, shrink = true,
            )
            box(WidgetBoxKind.TEXT, "stats_tiny", inner)
            return
        }
        val upright = inner.height > inner.width * 1.2f
        val alone = !upright && inner.width < inner.height * 1.5f
        val side = when {
            upright -> min(inner.width, inner.height * 0.56f)
            alone -> min(inner.width, inner.height)
            else -> min(inner.height, inner.width * 0.44f)
        }
        val ring = when {
            upright -> Frame.sized(inner.centerX - side / 2f, inner.top, side, side)
            alone -> Frame.sized(inner.centerX - side / 2f, inner.centerY - side / 2f, side, side)
            else -> Frame.sized(inner.left, inner.centerY - side / 2f, side, side)
        }
        dial(px(ring), stats)
        box(WidgetBoxKind.ART, "stats_dial", ring)
        if (alone) return
        val rest = if (upright) Frame(inner.left, ring.bottom + 10f, inner.right, inner.bottom)
        else Frame(ring.right + 14f, inner.top, inner.right, inner.bottom)
        if (rest.width < 84f || rest.height < 18f) return
        val facts = buildList {
            add("Week" to formatWrappedDuration(stats.weekMs))
            add("Streak" to days(stats.streak))
            if (stats.topArtist.isNotBlank()) add("Artist" to stats.topArtist)
            if (stats.topSong.isNotBlank()) add("Song" to stats.topSong)
        }
        val chart = if (rest.height >= 96f) min(rest.height * 0.36f, 64f) else 0f
        if (chart > 0f) {
            val cf = rest.copy(bottom = rest.top + chart)
            weekBars(px(cf), stats)
            box(WidgetBoxKind.ART, "stats_bars", cf)
        }
        val listTop = rest.top + if (chart > 0f) chart + 8f else 0f
        val row = min(22f * textScale, rest.bottom - listTop).coerceAtLeast(16f)
        val shown = facts.take(((rest.bottom - listTop) / row).toInt().coerceIn(1, 4))
        val start = listTop + (rest.bottom - listTop - shown.size * row) / 2f
        val gapDp = 6f
        shown.forEachIndexed { i, (name, value) ->
            val rowF = Frame.sized(rest.left, start + i * row, rest.width, row)
            val sizePx = 12f * min(textScale, 1.15f) * density
            val labelW = min(pen.width(name, sizePx, WidgetPen.PLAIN) / density + 2f, (rowF.width - gapDp) * 0.42f)
            val nameF = rowF.copy(right = rowF.left + labelW)
            val valF = rowF.copy(left = nameF.right + gapDp)
            pen.line(this, name, px(nameF), sizePx, look.softInk, WidgetPen.PLAIN)
            pen.line(this, value, px(valF), sizePx, look.ink, WidgetPen.STRONG, WidgetAlign.END)
            box(WidgetBoxKind.TEXT, "stat_k:$i", nameF)
            box(WidgetBoxKind.TEXT, "stat_v:$i", valF)
        }
    }

    /** Today against the best day of the last seven. */
    private fun DrawScope.dial(at: Rect, stats: WidgetStatsState) {
        val thick = at.width * 0.085f
        val boxRect = Rect(at.left + thick, at.top + thick, at.right - thick, at.bottom - thick)
        val stroke = Stroke(thick, cap = StrokeCap.Round)
        drawArc(look.faintInk, 140f, 260f, false, boxRect.topLeft, boxRect.size, style = stroke)
        if (stats.todayShare > 0f) {
            drawArc(
                Brush.linearGradient(listOf(look.third, look.accent), boxRect.bottomLeft, boxRect.topRight),
                140f, 260f * stats.todayShare, false, boxRect.topLeft, boxRect.size, style = stroke,
            )
        }
        val inner = Rect(boxRect.left + thick * 0.8f, boxRect.top + thick * 0.5f, boxRect.right - thick * 0.8f, boxRect.bottom)
        val showToday = at.height >= 76.dp.toPx()
        val showPlays = at.height >= 120.dp.toPx()
        val numberH = if (showToday) inner.height * 0.34f else inner.height * 0.56f
        val todayH = if (showToday) max(inner.height * 0.16f, 12.dp.toPx()) else 0f
        val numberTop = if (showToday) at.center.y - (numberH + todayH) * 0.54f else at.center.y - numberH / 2f
        val numberRect = Rect(inner.left, numberTop, inner.right, numberTop + numberH)
        pen.line(
            this, formatWrappedDuration(stats.todayMs),
            numberRect,
            numberH * 0.72f, look.ink, WidgetPen.BOLD, WidgetAlign.CENTER, shrink = true,
        )
        if (showToday) {
            val todayRect = Rect(inner.left, numberRect.bottom + 1.dp.toPx(), inner.right, numberRect.bottom + 1.dp.toPx() + todayH)
            val small = min(todayH * 0.74f, max(at.height * 0.09f, 10.5.dp.toPx()))
            pen.line(this, "Today", todayRect, small, look.softInk, WidgetPen.PLAIN, WidgetAlign.CENTER, shrink = true)
            if (showPlays) {
                val playsTop = max(todayRect.bottom + 2.dp.toPx(), at.bottom - at.height * 0.19f)
                val playsBottom = (at.bottom - 2.dp.toPx()).coerceAtLeast(playsTop + 1f)
                val playsRect = Rect(inner.left, playsTop, inner.right, playsBottom)
                pen.line(this, plays(stats.todayPlays), playsRect, small, look.softInk, WidgetPen.PLAIN, WidgetAlign.CENTER, shrink = true)
            }
        }
    }

    private fun DrawScope.weekBars(at: Rect, stats: WidgetStatsState) {
        val best = (stats.week.maxOrNull() ?: 0L).coerceAtLeast(1L)
        val slot = at.width / stats.week.size.coerceAtLeast(1)
        val bar = min(slot * 0.56f, 18.dp.toPx())
        stats.week.forEachIndexed { i, ms ->
            val tall = max(at.height * (ms.toFloat() / best), 3.dp.toPx())
            val today = i == stats.week.lastIndex
            drawRoundRect(
                if (today) look.accent else look.accent.copy(alpha = 0.38f),
                Offset(at.left + slot * i + (slot - bar) / 2f, at.bottom - tall),
                Size(bar, tall),
                CornerRadius(min(bar / 3f, tall / 2f)),
            )
        }
    }

    private fun DrawScope.statTiles() {
        val stats = content.stats
        touch(full, spokenStats(stats), WidgetAction.Open("recap"))
        val inner = Frame(padX, padY, wide - padX, high - padY)
        val tileRadius = max(6f, config.cornerDp - max(padX, padY))
        // Tiny sizes show a single clean number-only tile.
        if ((wide < 150f && high < 72f) || wide < 96f) {
            val at = px(inner)
            val shape = cornered(at, min(tileRadius.dp.toPx(), at.height / 3f))
            drawPath(shape, look.accent.copy(alpha = 0.24f))
            drawPath(shape, look.ink.copy(alpha = 0.10f), style = Stroke(0.75.dp.toPx()))
            val textF = inner.inset(min(6f, inner.width * 0.10f))
            val fontSize = min(textF.height * 0.62f, 20f * min(textScale, 1.15f)) * density
            pen.line(
                this, formatWrappedDuration(stats.todayMs), px(textF),
                fontSize, look.ink, WidgetPen.BOLD, WidgetAlign.CENTER, shrink = true,
            )
            box(WidgetBoxKind.TEXT, "tile_tiny", textF)
            return
        }
        val facts = buildList {
            add("Today" to formatWrappedDuration(stats.todayMs))
            add("Week" to formatWrappedDuration(stats.weekMs))
            add("Streak" to days(stats.streak))
            add("Plays" to stats.todayPlays.toString())
            if (stats.topArtist.isNotBlank()) add("Top artist" to stats.topArtist)
            if (stats.topSong.isNotBlank()) add("Top song" to stats.topSong)
        }
        val gap = 8f
        val columns = when {
            high < 104f -> (inner.width / 84f).toInt().coerceIn(1, 4)
            else -> (inner.width / 116f).toInt().coerceIn(1, 3)
        }
        val rows = (inner.height / 58f).toInt().coerceIn(1, 4)
        val shown = facts.take(columns * rows)
        val used = (shown.size + columns - 1) / columns
        val tall = (inner.height - gap * (used - 1)) / used
        shown.chunked(columns).forEachIndexed { r, group ->
            val across = (inner.width - gap * (group.size - 1)) / group.size
            group.forEachIndexed { c, (name, value) ->
                val tileF = Frame.sized(inner.left + c * (across + gap), inner.top + r * (tall + gap), across, tall)
                val at = px(tileF)
                val first = r == 0 && c == 0
                val shape = cornered(at, min(tileRadius.dp.toPx(), at.height / 3f))
                drawPath(shape, if (first) look.accent.copy(alpha = 0.24f) else look.ink.copy(alpha = 0.08f))
                drawPath(shape, look.ink.copy(alpha = 0.10f), style = Stroke(0.75.dp.toPx()))
                val sideDp = min(10f, tileF.width * 0.08f)
                val padV = min(6f, tileF.height * 0.10f)
                val smallH = min(SMALL_LINE_DP * textScale, (tileF.height - padV * 2f) * 0.38f)
                val innerGap = 2f
                val bigH = (tileF.height - padV * 2f - smallH - innerGap).coerceAtLeast(10f)
                val top = tileF.centerY - (smallH + innerGap + bigH) / 2f
                val labelF = Frame(tileF.left + sideDp, top, tileF.right - sideDp, top + smallH)
                val valueF = Frame(tileF.left + sideDp, labelF.bottom + innerGap, tileF.right - sideDp, labelF.bottom + innerGap + bigH)
                pen.line(
                    this, name, px(labelF),
                    min(11.5f * textScale, smallH * 0.78f) * density, look.softInk, WidgetPen.PLAIN, shrink = true,
                )
                pen.line(
                    this, value, px(valueF),
                    min(bigH * 0.72f, 24f * textScale) * density, look.ink, WidgetPen.BOLD, shrink = true,
                )
                box(WidgetBoxKind.TEXT, "tile_k:$r:$c", labelF)
                box(WidgetBoxKind.TEXT, "tile_v:$r:$c", valueF)
            }
        }
    }

    private companion object {
        const val TITLE_SIZE = 15f
        const val SMALL_SIZE = 12.5f
    }
}

internal fun WidgetButton.action(isPlaying: Boolean): WidgetAction = when (this) {
    WidgetButton.PLAY -> WidgetAction.Command(if (isPlaying) WidgetCommand.PAUSE else WidgetCommand.PLAY)
    WidgetButton.PREVIOUS -> WidgetAction.Command(WidgetCommand.PREVIOUS)
    WidgetButton.NEXT -> WidgetAction.Command(WidgetCommand.NEXT)
    WidgetButton.MODE -> WidgetAction.Command(WidgetCommand.MODE)
    WidgetButton.LIKE -> WidgetAction.Command(WidgetCommand.LIKE)
    WidgetButton.RADIO -> WidgetAction.Command(WidgetCommand.RADIO)
    WidgetButton.SMART_DJ -> WidgetAction.Command(WidgetCommand.SMART_DJ)
    WidgetButton.VOLUME_DOWN -> WidgetAction.Command(WidgetCommand.VOL_DOWN)
    WidgetButton.VOLUME_UP -> WidgetAction.Command(WidgetCommand.VOL_UP)
    WidgetButton.MUTE -> WidgetAction.Command(WidgetCommand.VOL_MUTE)
    WidgetButton.QUEUE, WidgetButton.LYRICS, WidgetButton.OUTPUT -> WidgetAction.Shortcut(id)
    WidgetButton.SEARCH -> WidgetAction.Open("search")
    WidgetButton.LIBRARY -> WidgetAction.Open("library:SONGS")
    WidgetButton.RECAP -> WidgetAction.Open("recap")
    // The generator lives on the Library's Playlists tab.
    WidgetButton.RIVE -> WidgetAction.Open("library:PLAYLISTS")
}
