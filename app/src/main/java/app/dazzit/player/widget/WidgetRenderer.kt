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

internal class WidgetDrawing(val bitmap: Bitmap, val size: WidgetSizeDp, val touches: List<WidgetTouch>)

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
    ): WidgetDrawing {
        val width = (size.width * pixelsPerDp).roundToInt().coerceAtLeast(1)
        val height = (size.height * pixelsPerDp).roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val lead = content.lead(kind)
        val palette = if (lead != null) extractArtworkPalette(lead.asAndroidBitmap())
        else fallbackPaletteForKey(content.state.title.ifBlank { null })
        val look = widgetLook(config, palette, content.systemDark, content.appTheme)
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
        )
        CanvasDrawScope().draw(
            Density(pixelsPerDp, 1f),
            LayoutDirection.Ltr,
            Canvas(bitmap.asImageBitmap()),
            Size(width.toFloat(), height.toFloat()),
        ) {
            face.paint(this, lead, soft)
        }
        return WidgetDrawing(bitmap, size, face.touches)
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
) {
    private val state = content.state
    private val wide = size.width.toFloat()
    private val high = size.height.toFloat()
    private val full = Frame(0f, 0f, wide, high)
    private val pad = config.paddingDp.toFloat()
    val touches = mutableListOf<WidgetTouch>()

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
        if (facts.isNotEmpty()) add(facts.joinToString(" · "))
    }

    private fun DrawScope.player(outline: Path, soft: ImageBitmap?) {
        val lines = extraLines()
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
            ),
        )
        touch(full, spokenSong(), WidgetAction.Open())
        val moment = DeckMoment(state, content.art, soft, content.before, content.after, look, config, pen)
        plan.deck?.let { deck(config.face, moment, px(it), outline) }
        plan.text?.let { words(px(it), config.showTitle, lines.take(plan.lines)) }
        plan.progress?.let { progress(px(it), moment.progress) }
        plan.buttons.forEach { button(it) }
    }

    /** The title and what goes under it, centred on the height they were given. */
    private fun DrawScope.words(at: Rect, withTitle: Boolean, lines: List<String>) {
        val titleHeight = if (withTitle) TITLE_LINE_DP * textScale * density else 0f
        val lineHeight = SMALL_LINE_DP * textScale * density
        var top = at.center.y - (titleHeight + lineHeight * lines.size) / 2f
        if (withTitle && titleHeight <= at.height + 1f) {
            pen.line(
                this, title(), Rect(at.left, top, at.right, top + titleHeight),
                TITLE_SIZE * textScale * density, look.ink, WidgetPen.STRONG, config.align,
            )
            top += titleHeight
        }
        lines.forEach { text ->
            pen.line(
                this, text, Rect(at.left, top, at.right, top + lineHeight),
                SMALL_SIZE * textScale * density, look.softInk, WidgetPen.PLAIN, config.align,
            )
            top += lineHeight
        }
    }

    private fun DrawScope.progress(at: Rect, value: Float) {
        val style = config.progress
        when {
            style.isSlim -> scene(at, at.width / density) {
                drawSlimSeekbar(style, value, value, look.ink, look.accent, 0f)
            }
            style == SeekbarStyle.CENTERED_WAVE -> {
                val count = (at.width / 5.dp.toPx()).toInt().coerceIn(8, 72)
                val bars = songBars(state.uri.ifBlank { state.title }.hashCode(), count)
                val slot = at.width / count
                bars.forEachIndexed { i, level ->
                    val x = at.left + slot * (i + 0.5f)
                    val half = at.height * 0.42f * level
                    drawLine(
                        if ((i + 0.5f) / count <= value) look.accent else look.faintInk,
                        Offset(x, at.center.y - half),
                        Offset(x, at.center.y + half),
                        slot * 0.5f,
                        StrokeCap.Round,
                    )
                }
            }
            style == SeekbarStyle.CLASSIC_LINEAR -> level(at, value, 6.dp.toPx())
            // These bars were made for a taller strip, so they are drawn a little smaller here.
            else -> scene(at, at.width / density * 1.4f) {
                drawStyledSeekbar(style, value, look.accent, look.faintInk)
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
        val side = min(min(at.width, at.height) - 4.dp.toPx(), 42.dp.toPx() * config.buttonScale)
        val active = button == WidgetButton.LIKE && state.liked ||
            button == WidgetButton.MUTE && content.volume.muted
        val main = button == WidgetButton.PLAY
        if (main) {
            drawCircle(look.accent, side / 2f, at.center)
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
        icon(
            button.icon(state),
            at.center,
            side * if (main) 0.62f else 0.54f,
            if (main) look.onAccent else if (active) look.accent else look.ink,
        )
        touch(spot.frame, button.spoken(state), button.action(state.isPlaying))
    }

    // ---- Library ----

    private fun DrawScope.library() {
        val plan = planShelf(wide, high, pad, config.library, config.showTitle, textScale)
        val tiles = content.shelf.take(plan.tiles.size)
        touch(full, "Open library", WidgetAction.Open("library:SONGS"))
        val heading = if (config.source == WidgetSource.PLAYLIST && config.playlistName.isNotBlank()) config.playlistName else config.source.title
        plan.header?.let {
            pen.line(this, heading, px(it), 13f * textScale * density, look.softInk, WidgetPen.STRONG, config.align)
        }
        if (tiles.isEmpty()) {
            val at = px(Frame(pad, 0f, wide - pad, high))
            icon(WidgetButton.LIBRARY.icon(state), at.center - Offset(0f, 14.dp.toPx()), 28.dp.toPx(), look.softInk)
            pen.line(
                this, "Nothing here yet", Rect(at.left, at.center.y + 2.dp.toPx(), at.right, at.center.y + 24.dp.toPx()),
                SMALL_SIZE * textScale * density, look.softInk, WidgetPen.PLAIN, WidgetAlign.CENTER,
            )
            return
        }
        val pairs = tiles.zip(plan.tiles)
        when (config.library) {
            WidgetLibraryLook.LIST -> pairs.forEach { (tile, frame) -> row(tile, frame) }
            WidgetLibraryLook.STACK -> stack(pairs, plan.captions)
            WidgetLibraryLook.FLOW -> coverFlow(pairs, plan.captions)
            WidgetLibraryLook.ARC -> pairs.asReversed().forEach { (tile, frame) ->
                val far = pairs.indexOfFirst { it.first === tile }
                artTile(tile, frame, if (far == 0) 1f else 0.94f - 0.10f * ((far + 1) / 2))
            }
            WidgetLibraryLook.COVERS, WidgetLibraryLook.GRID -> pairs.forEach { (tile, frame) ->
                artTile(tile, frame, 1f)
                if (plan.captions) caption(tile.title, frame)
            }
        }
    }

    private fun DrawScope.artTile(tile: ShelfTile, frame: Frame, alpha: Float) {
        val box = px(frame)
        val inner = if (config.artScale < 1f) {
            val by = box.width * (1f - config.artScale) / 2f
            Rect(box.left + by, box.top + by, box.right - by, box.bottom - by)
        } else box
        framedCover(config, tile.art, inner, blankFor(tile), alpha)
        touchTile(tile, frame)
    }

    private fun DrawScope.caption(text: String, over: Frame) {
        val high = SMALL_LINE_DP * textScale
        pen.line(
            this, text, px(Frame(over.left, over.bottom + 2f, over.right, over.bottom + 2f + high)),
            12f * textScale * density, look.ink, WidgetPen.PLAIN,
            if (config.align == WidgetAlign.START && config.artShape != WidgetArtShape.CIRCLE) WidgetAlign.START else WidgetAlign.CENTER,
        )
    }

    private fun DrawScope.row(tile: ShelfTile, frame: Frame) {
        val side = min(frame.height - 8f, 56f) * config.artScale.coerceAtMost(1f)
        val art = Frame.sized(frame.left, frame.centerY - side / 2f, side, side)
        framedCover(config, tile.art, px(art), blankFor(tile))
        val left = art.right + 10f
        val title = TITLE_LINE_DP * textScale
        val small = SMALL_LINE_DP * textScale
        val two = config.showArtist && tile.subtitle.isNotBlank() && title + small <= frame.height
        val top = frame.centerY - (title + if (two) small else 0f) / 2f
        pen.line(this, tile.title, px(Frame(left, top, frame.right, top + title)), 14f * textScale * density, look.ink)
        if (two) {
            pen.line(
                this, tile.subtitle, px(Frame(left, top + title, frame.right, top + title + small)),
                12f * textScale * density, look.softInk, WidgetPen.PLAIN,
            )
        }
        touch(frame, spoken(tile), tileAction(tile))
    }

    private fun DrawScope.stack(pairs: List<Pair<ShelfTile, Frame>>, captions: Boolean) {
        val turns = listOf(0f, 5f, 10f)
        pairs.withIndex().toList().asReversed().forEach { (i, pair) ->
            val box = px(pair.second)
            rotate(turns[i % turns.size], Offset(box.center.x, box.bottom)) {
                framedCover(config, pair.first.art, box, blankFor(pair.first), 1f - i * 0.14f)
            }
        }
        val (tile, frame) = pairs.first()
        touch(frame, spoken(tile), tileAction(tile))
        if (!captions) return
        val left = pairs.last().second.right + 14f
        val names = pairs.map { it.first }
        val rowHeight = max(WIDGET_TOUCH_DP, 40f * textScale)
        val rows = min(names.size, ((high - 2 * min(pad, 8f)) / rowHeight).toInt().coerceAtLeast(1))
        val top = high / 2f - rows * rowHeight / 2f
        names.take(rows).forEachIndexed { i, item ->
            val at = Frame.sized(left, top + i * rowHeight, wide - pad - left, rowHeight)
            val middle = at.centerY
            pen.line(
                this, item.title, px(Frame(at.left, middle - 18f * textScale, at.right, middle + 1f)),
                (if (i == 0) 14.5f else 13f) * textScale * density, if (i == 0) look.ink else look.softInk,
            )
            pen.line(
                this, item.subtitle, px(Frame(at.left, middle + 1f, at.right, middle + 16f * textScale)),
                11.5f * textScale * density, look.softInk, WidgetPen.PLAIN,
            )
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
            touchTile(tile, frame)
        }
        if (!captions) return
        val (tile, frame) = pairs.first()
        val title = 18f * textScale
        val top = frame.bottom + 3f
        val across = Frame(pad, top, wide - pad, top + title)
        pen.line(this, tile.title, px(across), 13.5f * textScale * density, look.ink, WidgetPen.STRONG, WidgetAlign.CENTER)
        val under = Frame(pad, top + title, wide - pad, min(high, top + title + 14f * textScale))
        if (under.height > 11f) {
            pen.line(this, tile.subtitle, px(under), 11.5f * textScale * density, look.softInk, WidgetPen.PLAIN, WidgetAlign.CENTER)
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
        if (textHeight > 0f) {
            words(px(Frame(pad, pad, wide - pad, pad + textHeight)), true, if (textHeight > TITLE_LINE_DP * textScale) lines.take(1) else emptyList())
        }
        val top = if (textHeight > 0f) pad + textHeight else 0f
        planControls(wide, high - top, pad, config.actions()).forEach { spot ->
            val f = spot.frame
            button(ButtonSpot(spot.button, f.copy(top = f.top + top, bottom = f.bottom + top)))
        }
    }

    private fun DrawScope.volume() {
        touch(full, "Open Dazz It!", WidgetAction.Open())
        val volume = content.volume
        val shown = if (volume.muted) 0f else volume.percent / 100f
        val text = if (volume.muted || volume.percent == 0) "Muted" else "${volume.percent}%"
        fun DrawScope.bar(at: Rect) = scene(at, at.width / density) {
            drawSlimSeekbar(SeekbarStyle.DAZZLE, shown, shown, look.accent, look.accent, 1f)
        }
        val down = WidgetButton.VOLUME_DOWN
        val up = WidgetButton.VOLUME_UP
        val mute = WidgetButton.MUTE
        if (high < 104f) {
            val padX = min(pad, 10f)
            val row = Frame(padX, high / 2f - 24f, wide - padX, high / 2f + 24f)
            val withMute = row.width >= 230f
            button(ButtonSpot(down, row.copy(right = row.left + 48f)))
            button(ButtonSpot(up, row.copy(left = row.right - 48f)))
            if (withMute) button(ButtonSpot(mute, Frame(row.right - 96f, row.top, row.right - 48f, row.bottom)))
            val middle = Frame(row.left + 54f, row.top, row.right - if (withMute) 102f else 54f, row.bottom)
            if (middle.width >= 40f) {
                pen.line(
                    this, text, px(middle.copy(bottom = middle.centerY + 2f)),
                    14f * textScale * density, look.ink, WidgetPen.STRONG, WidgetAlign.CENTER, shrink = true,
                )
                bar(px(middle.copy(top = middle.centerY)))
            }
            return
        }
        val rowTop = high - pad - 48f
        val inner = Frame(pad, pad, wide - pad, rowTop - 4f)
        val barHeight = 22f
        val figure = min(inner.height - barHeight, 64f)
        val top = inner.centerY - (figure + barHeight) / 2f
        pen.line(
            this, text, px(Frame(inner.left, top, inner.right, top + figure)), figure * 0.66f * density,
            look.ink, WidgetPen.BOLD, WidgetAlign.CENTER, shrink = true,
        )
        bar(px(Frame(inner.left, top + figure, inner.right, top + figure + barHeight)))
        val cell = min((wide - 2 * pad) / 3f, 72f)
        val left = wide / 2f - cell * 1.5f
        listOf(down, mute, up).forEachIndexed { i, item -> button(ButtonSpot(item, Frame.sized(left + i * cell, rowTop, cell, 48f))) }
    }

    // ---- Listening ----

    private fun plays(count: Int) = if (count == 1) "1 play" else "$count plays"

    private fun days(count: Int) = if (count == 1) "1 day" else "$count days"

    private fun DrawScope.statGauge() {
        val stats = content.stats
        touch(full, spokenStats(stats), WidgetAction.Open("recap"))
        val padY = if (high < 104f) min(pad, 8f) else pad
        val inner = Frame(pad, padY, wide - pad, high - padY)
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
        if (alone) return
        val rest = if (upright) Frame(inner.left, ring.bottom + 10f, inner.right, inner.bottom)
        else Frame(ring.right + 14f, inner.top, inner.right, inner.bottom)
        val facts = buildList {
            add("Week" to formatWrappedDuration(stats.weekMs))
            add("Streak" to days(stats.streak))
            if (stats.topArtist.isNotBlank()) add("Artist" to stats.topArtist)
            if (stats.topSong.isNotBlank()) add("Song" to stats.topSong)
        }
        val chart = if (rest.height >= 96f) min(rest.height * 0.36f, 64f) else 0f
        if (chart > 0f) weekBars(px(rest.copy(bottom = rest.top + chart)), stats)
        val listTop = rest.top + if (chart > 0f) chart + 8f else 0f
        val row = 22f * textScale
        val shown = facts.take(((rest.bottom - listTop) / row).toInt().coerceIn(1, 4))
        val start = listTop + (rest.bottom - listTop - shown.size * row) / 2f
        shown.forEachIndexed { i, (name, value) ->
            val at = px(Frame.sized(rest.left, start + i * row, rest.width, row))
            val size = 12.5f * textScale * density
            val label = min(pen.width(name, size, WidgetPen.PLAIN) + 8.dp.toPx(), at.width * 0.45f)
            pen.line(this, name, at.copy(right = at.left + label), size, look.softInk, WidgetPen.PLAIN)
            pen.line(this, value, at.copy(left = at.left + label), size, look.ink, WidgetPen.STRONG, WidgetAlign.END)
        }
    }

    /** Today against the best day of the last seven. */
    private fun DrawScope.dial(at: Rect, stats: WidgetStatsState) {
        val thick = at.width * 0.085f
        val box = Rect(at.left + thick, at.top + thick, at.right - thick, at.bottom - thick)
        val stroke = Stroke(thick, cap = StrokeCap.Round)
        drawArc(look.faintInk, 140f, 260f, false, box.topLeft, box.size, style = stroke)
        if (stats.todayShare > 0f) {
            drawArc(
                Brush.linearGradient(listOf(look.third, look.accent), box.bottomLeft, box.topRight),
                140f, 260f * stats.todayShare, false, box.topLeft, box.size, style = stroke,
            )
        }
        val text = Rect(box.left + thick, box.top, box.right - thick, box.bottom)
        pen.line(
            this, formatWrappedDuration(stats.todayMs),
            Rect(text.left, at.center.y - at.height * 0.17f, text.right, at.center.y + at.height * 0.09f),
            at.height * 0.20f, look.ink, WidgetPen.BOLD, WidgetAlign.CENTER, shrink = true,
        )
        val small = max(at.height * 0.095f, 11.dp.toPx())
        pen.line(
            this, "Today",
            Rect(text.left, at.center.y + at.height * 0.08f, text.right, at.center.y + at.height * 0.22f),
            small, look.softInk, WidgetPen.PLAIN, WidgetAlign.CENTER,
        )
        if (at.height >= 110.dp.toPx()) {
            pen.line(
                this, plays(stats.todayPlays),
                Rect(text.left, at.bottom - at.height * 0.20f, text.right, at.bottom - at.height * 0.04f),
                small, look.softInk, WidgetPen.PLAIN, WidgetAlign.CENTER,
            )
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
        val facts = buildList {
            add("Today" to formatWrappedDuration(stats.todayMs))
            add("Week" to formatWrappedDuration(stats.weekMs))
            add("Streak" to days(stats.streak))
            add("Plays" to stats.todayPlays.toString())
            if (stats.topArtist.isNotBlank()) add("Top artist" to stats.topArtist)
            if (stats.topSong.isNotBlank()) add("Top song" to stats.topSong)
        }
        val padY = if (high < 104f) min(pad, 8f) else pad
        val inner = Frame(pad, padY, wide - pad, high - padY)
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
                val at = px(Frame.sized(inner.left + c * (across + gap), inner.top + r * (tall + gap), across, tall))
                val first = r == 0 && c == 0
                val shape = cornered(at, min(14.dp.toPx(), at.height / 3f))
                drawPath(shape, if (first) look.accent.copy(alpha = 0.24f) else look.ink.copy(alpha = 0.08f))
                drawPath(shape, look.ink.copy(alpha = 0.10f), style = Stroke(0.75.dp.toPx()))
                val side = min(10.dp.toPx(), at.width * 0.08f)
                val small = SMALL_LINE_DP * textScale * density
                val big = min(at.height - small - 8.dp.toPx(), 30f * textScale * density)
                val top = at.center.y - (small + big) / 2f
                pen.line(
                    this, name, Rect(at.left + side, top, at.right - side, top + small),
                    11.5f * textScale * density, look.softInk, WidgetPen.PLAIN,
                )
                pen.line(
                    this, value, Rect(at.left + side, top + small, at.right - side, top + small + big),
                    big * 0.72f, look.ink, WidgetPen.BOLD, shrink = true,
                )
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
