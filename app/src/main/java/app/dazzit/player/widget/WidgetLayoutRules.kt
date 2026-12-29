package app.dazzit.player.widget

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A place on the widget, in dp from its top left corner. */
internal data class Frame(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun inset(by: Float) = Frame(left + by, top + by, right - by, bottom - by)

    companion object {
        fun sized(left: Float, top: Float, width: Float, height: Float) = Frame(left, top, left + width, top + height)
    }
}

/** The compositions a widget can take. Each is laid out on its own; none is stretched into another. */
internal enum class WidgetShape { MICRO, BAR, SQUARE, WIDE, TALL }

internal fun widgetShape(widthDp: Int, heightDp: Int): WidgetShape = when {
    heightDp < 104 -> if (widthDp < 180) WidgetShape.MICRO else WidgetShape.BAR
    widthDp >= heightDp * 1.45f -> WidgetShape.WIDE
    heightDp >= widthDp * 1.35f -> WidgetShape.TALL
    else -> WidgetShape.SQUARE
}

/** Smallest side of anything that can be tapped. */
internal const val WIDGET_TOUCH_DP = 48f

private val KEEP_FIRST = listOf(WidgetButton.PLAY, WidgetButton.NEXT, WidgetButton.PREVIOUS)

/** The buttons that fit, in the order the person chose. Play is the last one to go. */
internal fun fitButtons(buttons: List<WidgetButton>, room: Int): List<WidgetButton> {
    if (buttons.size <= room) return buttons
    val kept = (KEEP_FIRST.filter { it in buttons } + buttons).distinct().take(room.coerceAtLeast(0)).toSet()
    return buttons.filter { it in kept }
}

internal data class ButtonSpot(val button: WidgetButton, val frame: Frame)

/** What the song composition has to place. [lines] counts the smaller lines under the title. */
internal data class PlayerNeeds(
    val width: Float,
    val height: Float,
    val padding: Float,
    val face: WidgetFace,
    val buttons: List<WidgetButton>,
    val title: Boolean = true,
    val lines: Int = 1,
    val progress: Boolean = true,
    val textScale: Float = 1f,
    val buttonScale: Float = 1f,
    val artScale: Float = 1f,
)

internal data class PlayerPlan(
    val deck: Frame?,
    val text: Frame?,
    val lines: Int,
    val progress: Frame?,
    val buttons: List<ButtonSpot>,
)

internal const val TITLE_LINE_DP = 20f
internal const val SMALL_LINE_DP = 16f
private const val PROGRESS_DP = 18f
private const val GAP_DP = 8f

/** Width against height of a deck, or null when it fills whatever it is given. */
internal fun deckAspect(face: WidgetFace): Float? = when (face) {
    WidgetFace.VINYL -> 1.17f
    WidgetFace.CASSETTE -> 1.55f
    WidgetFace.PORTABLE -> 1.58f
    WidgetFace.OPEN_REEL -> 1.6f
    WidgetFace.CD, WidgetFace.DAZZLE -> 1f
    WidgetFace.WHEEL, WidgetFace.FLOW, WidgetFace.SPECTRUM -> null
    WidgetFace.CARD, WidgetFace.DAZZLE_FLOW, WidgetFace.MINIMAL -> null
}

/** Faces whose artwork runs to the edge of the widget with everything else on top of it. */
internal val WidgetFace.isBleed: Boolean get() = this == WidgetFace.CARD || this == WidgetFace.DAZZLE_FLOW

internal fun planPlayer(needs: PlayerNeeds): PlayerPlan {
    // Generous padding on a tiny widget would leave nothing in the middle.
    val n = needs.copy(padding = min(needs.padding, min(needs.width, needs.height) * 0.12f))
    return when (widgetShape(n.width.toInt(), n.height.toInt())) {
        WidgetShape.MICRO, WidgetShape.BAR -> planRow(n)
        WidgetShape.WIDE -> if (n.face.isBleed || n.face == WidgetFace.MINIMAL) planStack(n) else planSide(n)
        WidgetShape.SQUARE, WidgetShape.TALL -> planStack(n)
    }
}

private fun fit(space: Frame, aspect: Float?, scale: Float): Frame {
    val ratio = aspect ?: return space
    val width = min(space.width, space.height * ratio) * scale.coerceAtMost(1f)
    val height = width / ratio
    return Frame.sized(space.centerX - width / 2f, space.centerY - height / 2f, width, height)
}

private fun planRow(n: PlayerNeeds): PlayerPlan {
    val padY = min(n.padding, 8f)
    val inner = Frame(n.padding, padY, n.width - n.padding, n.height - padY)
    val hasDeck = n.face != WidgetFace.MINIMAL
    val deckWidth = when {
        !hasDeck -> 0f
        n.face.isBleed -> min(n.height * 1.15f, n.width * 0.4f)
        n.face == WidgetFace.SPECTRUM || n.face == WidgetFace.FLOW ->
            min(inner.height * 1.5f, inner.width * 0.34f) * n.artScale.coerceAtMost(1f)
        else -> {
            val share = if (n.width < 180f) 0.56f else 0.34f
            val most = if (n.buttons.isEmpty()) inner.width else inner.width - WIDGET_TOUCH_DP - GAP_DP
            min(min(inner.height * (deckAspect(n.face) ?: 1f) * n.artScale.coerceAtMost(1f), inner.width * share), most)
        }
    }
    val deck = when {
        !hasDeck -> null
        n.face.isBleed -> Frame(0f, 0f, deckWidth, n.height)
        else -> {
            val height = deckAspect(n.face)?.let { min(deckWidth / it, inner.height) } ?: inner.height
            Frame.sized(inner.left, inner.centerY - height / 2f, deckWidth, height)
        }
    }
    val start = if (deck == null) inner.left else deck.right + GAP_DP
    val free = inner.right - start
    val words = n.title || n.lines > 0
    val narrow = n.width < 180f
    val textMin = if (!words || (narrow && hasDeck)) 0f else 72f * n.textScale + GAP_DP
    val count = if (n.buttons.isEmpty()) 0 else ((free - textMin) / WIDGET_TOUCH_DP).toInt().coerceIn(1, n.buttons.size)
    val shown = fitButtons(n.buttons, count)
    val cell = if (shown.isEmpty()) 0f else {
        ((free - textMin) / shown.size).coerceIn(WIDGET_TOUCH_DP, WIDGET_TOUCH_DP * max(1f, n.buttonScale) + 6f)
    }
    val block = cell * shown.size
    val buttonsLeft = if (words && !(narrow && hasDeck)) inner.right - block else start + (free - block) / 2f
    val buttons = shown.mapIndexed { i, button ->
        val tall = max(WIDGET_TOUCH_DP, min(inner.height, cell))
        ButtonSpot(button, Frame.sized(buttonsLeft + i * cell, n.height / 2f - tall / 2f, cell, tall))
    }
    val textRight = if (shown.isEmpty()) inner.right else buttonsLeft - GAP_DP
    if (!words || textRight - start < 44f) return PlayerPlan(deck, null, 0, null, buttons)
    val titleHeight = if (n.title) TITLE_LINE_DP * n.textScale else 0f
    val withBar = n.progress && inner.height >= titleHeight + PROGRESS_DP + 2f
    val forText = inner.height - if (withBar) PROGRESS_DP else 0f
    val lines = ((forText - titleHeight) / (SMALL_LINE_DP * n.textScale)).toInt().coerceIn(0, min(n.lines, 2))
    val textHeight = titleHeight + lines * SMALL_LINE_DP * n.textScale
    val top = inner.centerY - (textHeight + if (withBar) PROGRESS_DP else 0f) / 2f
    return PlayerPlan(
        deck = deck,
        text = Frame(start, top, textRight, top + textHeight),
        lines = lines,
        progress = if (withBar) Frame(start, top + textHeight, textRight, top + textHeight + PROGRESS_DP) else null,
        buttons = buttons,
    )
}

private fun buttonRows(n: PlayerNeeds, space: Frame, allowTwo: Boolean): List<ButtonSpot> {
    if (n.buttons.isEmpty()) return emptyList()
    val perRow = (space.width / WIDGET_TOUCH_DP).toInt().coerceAtLeast(1)
    val rows = if (allowTwo && n.buttons.size > perRow) 2 else 1
    val shown = fitButtons(n.buttons, perRow * rows)
    val across = (shown.size + rows - 1) / rows
    val high = max(WIDGET_TOUCH_DP, min(WIDGET_TOUCH_DP * n.buttonScale, space.height * 0.4f))
    return shown.chunked(across).flatMapIndexed { row, group ->
        val cell = (space.width / group.size).coerceIn(WIDGET_TOUCH_DP, 72f * max(1f, n.buttonScale))
        val left = space.centerX - cell * group.size / 2f
        val top = space.bottom - high * (rows - row)
        group.mapIndexed { i, button -> ButtonSpot(button, Frame.sized(left + i * cell, top, cell, high)) }
    }
}

private fun planStack(n: PlayerNeeds): PlayerPlan {
    val inner = Frame(n.padding, n.padding, n.width - n.padding, n.height - n.padding)
    val deckless = n.face == WidgetFace.MINIMAL || n.face.isBleed
    val buttons = buttonRows(n, inner, allowTwo = inner.height >= 250f)
    var bottom = buttons.minOfOrNull { it.frame.top } ?: inner.bottom
    val deckMin = if (deckless) 0f else if (inner.height >= 210f) 96f else 72f
    var room = bottom - inner.top - deckMin - if (deckless) 0f else GAP_DP
    val titleHeight = TITLE_LINE_DP * n.textScale
    val lineHeight = SMALL_LINE_DP * n.textScale
    val title = n.title && room >= titleHeight
    if (title) room -= titleHeight
    val withBar = n.progress && room >= PROGRESS_DP + if (n.lines > 0) lineHeight else 0f
    if (withBar) room -= PROGRESS_DP
    val lines = (room / lineHeight).toInt().coerceIn(0, n.lines)
    val textHeight = (if (title) titleHeight else 0f) + lines * lineHeight

    val progress = if (withBar) Frame(inner.left, bottom - PROGRESS_DP, inner.right, bottom) else null
    bottom = progress?.top ?: bottom
    val text = when {
        textHeight <= 0f -> null
        n.face == WidgetFace.MINIMAL -> Frame(inner.left, inner.top, inner.right, bottom)
        else -> Frame(inner.left, bottom - textHeight, inner.right, bottom)
    }
    val above = Frame(inner.left, inner.top, inner.right, (text?.top ?: bottom) - GAP_DP)
    val deck = when {
        n.face == WidgetFace.MINIMAL -> null
        n.face.isBleed -> Frame(0f, 0f, n.width, n.height)
        else -> fit(above, deckAspect(n.face), n.artScale)
    }
    return PlayerPlan(deck, text, lines, progress, buttons)
}

private fun planSide(n: PlayerNeeds): PlayerPlan {
    val inner = Frame(n.padding, n.padding, n.width - n.padding, n.height - n.padding)
    val share = (0.46f * n.artScale).coerceIn(0.3f, 0.56f)
    val aspect = deckAspect(n.face)
    val width = min(inner.width * share, inner.height * (aspect ?: 1.25f))
    val deck = fit(Frame.sized(inner.left, inner.top, width, inner.height), aspect, n.artScale)
    val column = Frame(inner.left + width + GAP_DP * 1.5f, inner.top, inner.right, inner.bottom)
    val buttons = buttonRows(n, column, allowTwo = column.height >= 190f)
    val bottom = buttons.minOfOrNull { it.frame.top } ?: column.bottom
    var room = bottom - column.top
    val titleHeight = TITLE_LINE_DP * n.textScale
    val lineHeight = SMALL_LINE_DP * n.textScale
    val title = n.title && room >= titleHeight
    if (title) room -= titleHeight
    val withBar = n.progress && room >= PROGRESS_DP + if (n.lines > 0) lineHeight else 0f
    if (withBar) room -= PROGRESS_DP
    val lines = (room / lineHeight).toInt().coerceIn(0, n.lines)
    val textHeight = (if (title) titleHeight else 0f) + lines * lineHeight
    val block = textHeight + if (withBar) PROGRESS_DP else 0f
    val top = column.top + (bottom - column.top - block) / 2f
    return PlayerPlan(
        deck = deck,
        text = if (textHeight > 0f) Frame(column.left, top, column.right, top + textHeight) else null,
        lines = lines,
        progress = if (withBar) Frame(column.left, top + textHeight, column.right, top + block) else null,
        buttons = buttons,
    )
}

/** Buttons spread over the whole widget, in as many rows as they need. */
internal fun planControls(width: Float, height: Float, padding: Float, buttons: List<WidgetButton>): List<ButtonSpot> {
    val padX = min(padding, 10f)
    val padY = min(padding, 6f)
    val space = Frame(padX, padY, width - padX, height - padY)
    val perRow = (space.width / WIDGET_TOUCH_DP).toInt().coerceAtLeast(1)
    val maxRows = (space.height / WIDGET_TOUCH_DP).toInt().coerceAtLeast(1)
    val shown = fitButtons(buttons, perRow * maxRows)
    if (shown.isEmpty()) return emptyList()
    // The number of rows that keeps the buttons closest to square.
    val rows = (1..min(maxRows, shown.size)).filter { (shown.size + it - 1) / it <= perRow }.minByOrNull {
        val across = (shown.size + it - 1) / it
        abs(space.width / across - space.height / it)
    } ?: 1
    val across = (shown.size + rows - 1) / rows
    val cellHeight = max(space.height / rows, WIDGET_TOUCH_DP)
    return shown.chunked(across).flatMapIndexed { row, group ->
        val cell = space.width / group.size
        group.mapIndexed { i, button ->
            ButtonSpot(button, Frame.sized(space.left + i * cell, space.centerY - cellHeight * rows / 2f + row * cellHeight, cell, cellHeight))
        }
    }
}

internal const val MAX_SHELF_TILES = 12

/** Where the covers go. The first tile is always the first item of the source. */
internal data class ShelfPlan(val header: Frame?, val tiles: List<Frame>, val captions: Boolean, val columns: Int)

internal fun planShelf(width: Float, height: Float, padding: Float, look: WidgetLibraryLook, titles: Boolean, textScale: Float): ShelfPlan {
    val padY = if (height < 104f) min(padding, 8f) else padding
    var inner = Frame(padding, padY, width - padding, height - padY)
    val headerHeight = 22f * textScale
    val header = if (titles && inner.height >= 128f) Frame(inner.left, inner.top, inner.right, inner.top + headerHeight) else null
    if (header != null) inner = inner.copy(top = header.bottom + 4f)
    val caption = SMALL_LINE_DP * textScale + 2f
    return when (look) {
        WidgetLibraryLook.LIST -> {
            val rows = (inner.height / 52f).toInt().coerceIn(1, 6)
            val columns = if (inner.width >= 340f) 2 else 1
            val rowHeight = inner.height / rows
            val gap = if (columns == 2) 10f else 0f
            val wide = (inner.width - gap) / columns
            ShelfPlan(
                header,
                (0 until rows * columns).map {
                    Frame.sized(inner.left + (it % columns) * (wide + gap), inner.top + (it / columns) * rowHeight, wide, rowHeight)
                },
                captions = true,
                columns = columns,
            )
        }
        WidgetLibraryLook.GRID -> grid(inner, header, titles && inner.height >= 150f, caption)
        WidgetLibraryLook.COVERS -> {
            val captions = titles && inner.height >= 84f
            val side = min(inner.height - if (captions) caption else 0f, inner.width)
            if (side >= 150f) grid(inner, header, captions, caption) else {
                val count = ((inner.width + 8f) / (side + 8f)).toInt().coerceIn(1, MAX_SHELF_TILES)
                val gap = if (count > 1) ((inner.width - count * side) / (count - 1)).coerceAtMost(18f) else 0f
                val left = inner.centerX - (count * side + (count - 1) * gap) / 2f
                val top = inner.centerY - (side + if (captions) caption else 0f) / 2f
                ShelfPlan(header, (0 until count).map { Frame.sized(left + it * (side + gap), top, side, side) }, captions, count)
            }
        }
        WidgetLibraryLook.FLOW -> {
            val captions = titles && inner.height >= 110f
            val side = min(inner.height - if (captions) caption * 1.6f else 0f, inner.width * 0.52f)
            val centerY = inner.top + (inner.height - if (captions) caption * 1.6f else 0f) / 2f
            val reach = ((inner.width / 2f - side / 2f) / (side * 0.30f)).toInt().coerceIn(1, 4)
            val order = listOf(0) + (1..reach).flatMap { listOf(-it, it) }
            ShelfPlan(
                header,
                order.map { slot ->
                    if (slot == 0) Frame.sized(inner.centerX - side / 2f, centerY - side / 2f, side, side) else {
                        val step = (inner.width / 2f - side * 0.5f - side * 0.36f).coerceAtLeast(0f) / reach
                        val small = side * 0.86f
                        val middle = inner.centerX + (if (slot < 0) -1 else 1) * (side * 0.62f + step * (abs(slot) - 0.6f))
                        Frame.sized(middle - small * 0.3f, centerY - small / 2f, small * 0.6f, small)
                    }
                },
                captions,
                order.size,
            )
        }
        WidgetLibraryLook.STACK -> {
            val captions = titles && inner.width >= 200f
            val side = min(inner.height * 0.86f, inner.width * if (captions) 0.42f else 0.62f)
            val left = if (captions) inner.left + side * 0.10f else inner.centerX - side * 0.62f
            ShelfPlan(
                header,
                (0..2).map { Frame.sized(left + it * side * 0.13f, inner.centerY - side / 2f, side, side) },
                captions,
                3,
            )
        }
        WidgetLibraryLook.ARC -> {
            val upright = inner.height > inner.width
            val along = if (upright) inner.height else inner.width
            val across = if (upright) inner.width else inner.height
            val side = min(across * 0.74f, along * 0.46f)
            val count = ((along - side) / (side * 0.62f)).toInt().coerceIn(1, 4).let { if (it % 2 == 0) it else it + 1 }
            val order = listOf(0) + (1..count / 2).flatMap { listOf(-it, it) }
            ShelfPlan(
                header,
                order.map { slot ->
                    val far = abs(slot) / (count / 2f)
                    val size = side * (1f - 0.34f * far)
                    val middle = slot * (along - side * 0.7f) / count
                    val bend = (across - side) * 0.9f * far * far
                    val x = if (upright) inner.left + bend + size / 2f else inner.centerX + middle
                    val y = if (upright) inner.centerY + middle else inner.top + bend + size / 2f
                    Frame.sized(x - size / 2f, y - size / 2f, size, size)
                },
                captions = false,
                columns = order.size,
            )
        }
    }
}

private fun grid(inner: Frame, header: Frame?, captions: Boolean, caption: Float): ShelfPlan {
    val under = if (captions) caption else 0f
    val gap = 8f
    // Pick the split that shows the most covers without going under a comfortable size.
    var columns = 1
    var rows = 1
    for (c in 1..4) for (r in 1..4) {
        if (c * r > MAX_SHELF_TILES) continue
        val side = min((inner.width - gap * (c - 1)) / c, (inner.height - gap * (r - 1)) / r - under)
        if (side >= 64f && c * r > columns * rows) {
            columns = c
            rows = r
        }
    }
    val side = min((inner.width - gap * (columns - 1)) / columns, (inner.height - gap * (rows - 1)) / rows - under)
        .coerceAtLeast(24f)
    val gapX = if (columns > 1) ((inner.width - side * columns) / (columns - 1)).coerceAtMost(20f) else 0f
    val gapY = if (rows > 1) ((inner.height - (side + under) * rows) / (rows - 1)).coerceAtMost(20f) else 0f
    val left = inner.centerX - (side * columns + gapX * (columns - 1)) / 2f
    val top = inner.centerY - ((side + under) * rows + gapY * (rows - 1)) / 2f
    return ShelfPlan(
        header,
        (0 until rows * columns).map {
            Frame.sized(left + (it % columns) * (side + gapX), top + (it / columns) * (side + under + gapY), side, side)
        },
        captions,
        columns,
    )
}

/**
 * How much to shrink the bitmaps of one widget. Android refuses an update whose bitmaps together
 * pass 1.5 screens, so this stays near half of that and also caps a single very large widget.
 */
internal fun widgetBitmapScale(sizesPx: List<Pair<Int, Int>>, screenWidth: Int, screenHeight: Int, weak: Boolean): Float {
    val pixels = sizesPx.sumOf { (w, h) -> w.toLong() * h }
    if (pixels <= 0L) return 1f
    val screen = screenWidth.toLong().coerceAtLeast(1L) * screenHeight.coerceAtLeast(1)
    val budget = min(screen * 0.85, if (weak) 700_000.0 else 3_000_000.0)
    return if (pixels <= budget) 1f else sqrt(budget / pixels).toFloat()
}

/** Different sizes only, and never more than the budget can carry. */
internal fun distinctSizes(sizes: List<WidgetSizeDp>, most: Int = 4): List<WidgetSizeDp> {
    val clean = sizes.filter { it.width > 0 && it.height > 0 }.distinct()
    if (clean.size <= most) return clean
    val sorted = clean.sortedBy { it.width * it.height }
    return (0 until most).map { sorted[it * (sorted.size - 1) / (most - 1)] }.distinct()
}

internal fun deckProgress(positionMs: Long, durationMs: Long): Float =
    if (durationMs <= 0L) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)

/** Where a reel or record has turned to, so two draws of the same moment look the same. */
internal fun deckAngle(positionMs: Long, turnsPerMinute: Float): Float =
    ((positionMs.coerceAtLeast(0L) / 60_000.0 * turnsPerMinute * 360.0) % 360.0).toFloat()

/** The same bars for the same song, like the app's waveform seekbar. */
internal fun songBars(seed: Int, count: Int): FloatArray = FloatArray(count.coerceAtLeast(0)) { i ->
    val a = sin((i + 1) * 0.42f + (seed % 17) * 0.3f)
    val b = cos((i + 3) * 0.87f)
    (0.28f + 0.68f * abs(a * 0.65f + b * 0.35f)).coerceIn(0.22f, 1f)
}
