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

/** Recorded layout box for overlap and bounds checks in unit tests. */
internal enum class WidgetBoxKind { TEXT, BUTTON, ART, PROGRESS }

internal data class WidgetBox(
    val kind: WidgetBoxKind,
    val label: String,
    val frame: Frame,
    /** Bleed artwork sits behind foreground chrome by design. */
    val bleed: Boolean = false,
)

/** The compositions a widget can take. Each is laid out on its own; none is stretched into another. */
internal enum class WidgetShape { MICRO, BAR, SQUARE, WIDE, TALL }

internal fun widgetShape(widthDp: Int, heightDp: Int): WidgetShape = when {
    heightDp < 104 -> if (widthDp < 180) WidgetShape.MICRO else WidgetShape.BAR
    widthDp >= heightDp * 1.30f -> WidgetShape.WIDE
    heightDp >= widthDp * 1.35f -> WidgetShape.TALL
    else -> WidgetShape.SQUARE
}

/** Minimum interactive tap target per DESIGN.md (HigSpacing.minTouch). */
internal const val WIDGET_TOUCH_DP = 44f

/** Effective horizontal and vertical outer padding, clamped so tiny widgets keep usable space. */
internal fun effectivePadding(width: Float, height: Float, padding: Float): Pair<Float, Float> {
    val padX = when {
        width < 96f -> min(padding, 4f)
        width < 130f -> min(padding, 6f)
        width <= 160f -> min(padding, 9f)
        else -> min(padding, width * 0.10f)
    }
    val padY = when {
        height < 60f -> min(padding, 2f)
        height < 104f -> min(padding, 8f)
        height <= 120f -> min(padding, 4f)
        else -> min(padding, height * 0.10f)
    }
    return padX to padY
}

private val KEEP_FIRST = listOf(WidgetButton.PLAY, WidgetButton.NEXT, WidgetButton.PREVIOUS)

/** The buttons that fit, in the order the person chose. Play is the last one to go. */
internal fun fitButtons(buttons: List<WidgetButton>, room: Int): List<WidgetButton> {
    if (buttons.size <= room) return buttons
    val kept = (KEEP_FIRST.filter { it in buttons } + buttons).distinct().take(room.coerceAtLeast(0)).toSet()
    return buttons.filter { it in kept }
}

internal data class ButtonSpot(val button: WidgetButton, val frame: Frame, val visualDp: Float? = null)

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
    val buttonOnly: Boolean = false,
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
internal const val PROGRESS_DP = 14f
private const val GAP_DP = 8f
private const val TIGHT_GAP_DP = 6f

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
    val (padX, padY) = effectivePadding(needs.width, needs.height, needs.padding)
    val inner = Frame(padX, padY, needs.width - padX, needs.height - padY)
    val shape = widgetShape(needs.width.toInt(), needs.height.toInt())
    if (needs.buttonOnly && needs.buttons.isNotEmpty()) {
        val chosen = fitButtons(needs.buttons, 1).single()
        val touchSide = min(WIDGET_TOUCH_DP, min(inner.width, inner.height))
        val cellW = min(inner.width, max(touchSide, min(inner.width, 56f)))
        val cellH = min(inner.height, max(touchSide, min(inner.height, 48f)))
        val visual = min(min(cellW, cellH) - 6f, 34f * needs.buttonScale)
        return PlayerPlan(
            deck = null,
            text = null,
            lines = 0,
            progress = null,
            buttons = listOf(ButtonSpot(chosen, Frame.sized(inner.centerX - cellW / 2f, inner.centerY - cellH / 2f, cellW, cellH), visual)),
        )
    }
    return when (shape) {
        WidgetShape.MICRO, WidgetShape.BAR -> planRow(needs, inner)
        WidgetShape.WIDE -> when {
            needs.face.isBleed || needs.face == WidgetFace.MINIMAL -> planStack(needs, inner)
            needs.width >= 290f && canFitSideButtons(needs, inner) -> planSide(needs, inner)
            else -> planWideCompact(needs, inner)
        }
        WidgetShape.SQUARE, WidgetShape.TALL -> {
            if (needs.width <= 125f && needs.height <= 125f && !needs.face.isBleed && needs.face != WidgetFace.MINIMAL) {
                planMicroSquare(needs, inner)
            } else {
                planStack(needs, inner)
            }
        }
    }
}

private fun canFitSideButtons(n: PlayerNeeds, inner: Frame): Boolean {
    if (n.buttons.isEmpty()) return true
    val minButtonsW = min(n.buttons.size, 3) * WIDGET_TOUCH_DP
    val maxDeckW = inner.width * 0.44f
    return inner.width - maxDeckW - GAP_DP * 1.5f >= minButtonsW
}

private fun fit(space: Frame, aspect: Float?, scale: Float): Frame {
    if (space.width <= 0f || space.height <= 0f) return Frame.sized(space.left, space.top, 0f, 0f)
    val ratio = aspect ?: return space
    val clampedScale = scale.coerceAtMost(1f)
    val width = min(space.width, space.height * ratio) * clampedScale
    val height = width / ratio
    return Frame.sized(space.centerX - width / 2f, space.centerY - height / 2f, width, height)
}

/** Small square widget (e.g. 110x110): hero deck filling most of the height, compact Play button below. */
private fun planMicroSquare(n: PlayerNeeds, inner: Frame): PlayerPlan {
    val gap = 4f
    val buttons = if (n.buttons.isEmpty()) emptyList() else {
        val chosen = fitButtons(n.buttons, 1).single()
        val cellH = WIDGET_TOUCH_DP
        val cellW = min(inner.width, max(WIDGET_TOUCH_DP, 56f))
        val visual = 32f
        listOf(ButtonSpot(chosen, Frame.sized(inner.centerX - cellW / 2f, inner.bottom - cellH, cellW, cellH), visual))
    }
    val bottom = buttons.minOfOrNull { it.frame.top } ?: inner.bottom
    val titleHeight = TITLE_LINE_DP * min(n.textScale, 1f)
    val showTitle = buttons.isEmpty() && n.title && (bottom - inner.top) >= titleHeight + 48f
    val text = if (showTitle) Frame(inner.left, bottom - titleHeight, inner.right, bottom) else null
    val deckBottom = (text?.top ?: bottom) - if (buttons.isEmpty() && text == null) 0f else gap
    val above = Frame(inner.left, inner.top, inner.right, max(inner.top, deckBottom))
    val deck = if (above.height >= 24f && above.width >= 24f) fit(above, deckAspect(n.face), n.artScale) else null
    return PlayerPlan(deck, text, 0, null, buttons)
}

private fun planRow(n: PlayerNeeds, inner: Frame): PlayerPlan {
    val hasDeck = n.face != WidgetFace.MINIMAL
    val isMicro = n.width < 180f
    val gap = if (isMicro) TIGHT_GAP_DP else GAP_DP
    val deckWidth = when {
        !hasDeck -> 0f
        n.face.isBleed && !isMicro -> min(n.height * 1.15f, n.width * 0.36f)
        n.face.isBleed -> min(inner.height, inner.width - WIDGET_TOUCH_DP - gap).coerceAtLeast(0f)
        n.face == WidgetFace.SPECTRUM || n.face == WidgetFace.FLOW ->
            min(inner.height * 1.45f, inner.width * 0.32f) * n.artScale.coerceAtMost(1f)
        else -> {
            val share = if (isMicro) 0.50f else 0.34f
            val most = if (n.buttons.isEmpty()) inner.width else inner.width - WIDGET_TOUCH_DP - gap
            min(min(inner.height * (deckAspect(n.face) ?: 1f) * n.artScale.coerceAtMost(1f), inner.width * share), most)
                .coerceAtLeast(0f)
        }
    }
    val deck = when {
        !hasDeck || deckWidth < 16f -> null
        n.face.isBleed && !isMicro -> Frame(0f, 0f, deckWidth, n.height)
        else -> {
            val height = deckAspect(n.face)?.let { min(deckWidth / it, inner.height) } ?: inner.height
            Frame.sized(inner.left, inner.centerY - height / 2f, deckWidth, height)
        }
    }
    val start = if (deck == null) inner.left else deck.right + gap
    val free = (inner.right - start).coerceAtLeast(0f)
    val words = n.title || n.lines > 0
    val rowTextScale = if (n.height < 76f) min(n.textScale, 1.05f) else n.textScale
    val textMin = if (!words || (isMicro && hasDeck)) 0f else min(72f * rowTextScale + gap, free * 0.62f)
    val count = if (n.buttons.isEmpty() || free < WIDGET_TOUCH_DP) 0 else {
        ((free - textMin) / WIDGET_TOUCH_DP).toInt().coerceIn(1, n.buttons.size)
    }
    val shown = fitButtons(n.buttons, count)
    val cell = if (shown.isEmpty()) 0f else {
        val avail = if (words && !(isMicro && hasDeck)) (free - textMin) else free
        (avail / shown.size).coerceIn(WIDGET_TOUCH_DP, WIDGET_TOUCH_DP * max(1f, n.buttonScale) + 6f)
    }
    val block = cell * shown.size
    val buttonsLeft = if (words && !(isMicro && hasDeck)) inner.right - block else start + (free - block) / 2f
    val maxBtnH = min(inner.height, max(WIDGET_TOUCH_DP, cell))
    val visualBtn = if (n.height <= 56f) 34f else if (n.height <= 72f) 38f else null
    val buttons = shown.mapIndexed { i, button ->
        val spotVisual = visualBtn?.let { if (button == WidgetButton.PLAY && n.height > 56f) it + 2f else it }
        ButtonSpot(button, Frame.sized(buttonsLeft + i * cell, inner.centerY - maxBtnH / 2f, cell, maxBtnH), spotVisual)
    }
    val textRight = if (shown.isEmpty()) inner.right else buttonsLeft - gap
    if (!words || textRight - start < 44f) return PlayerPlan(deck, null, 0, null, buttons)
    val titleHeight = if (n.title) TITLE_LINE_DP * rowTextScale else 0f
    val smallHeight = SMALL_LINE_DP * rowTextScale
    val withBar = n.progress && inner.height >= titleHeight + PROGRESS_DP + 4f
    val forText = inner.height - if (withBar) PROGRESS_DP + 4f else 0f
    val lines = ((forText - titleHeight) / smallHeight).toInt().coerceIn(0, min(n.lines, 2))
    val textHeight = titleHeight + lines * smallHeight
    val total = textHeight + if (withBar) PROGRESS_DP + 4f else 0f
    val top = inner.centerY - total / 2f
    val text = Frame(start, top, textRight, top + textHeight)
    val progress = if (withBar) Frame(start, text.bottom + 4f, textRight, text.bottom + 4f + PROGRESS_DP) else null
    return PlayerPlan(deck, text, lines, progress, buttons)
}

private fun buttonRows(n: PlayerNeeds, space: Frame, allowTwo: Boolean, visualCap: Float? = null): List<ButtonSpot> {
    if (n.buttons.isEmpty()) return emptyList()
    val perRow = (space.width / WIDGET_TOUCH_DP).toInt().coerceAtLeast(1)
    val rows = if (allowTwo && n.buttons.size > perRow) 2 else 1
    val shown = fitButtons(n.buttons, perRow * rows)
    // Avoid 2+1 or 3+1 orphan rows when a second row is actually used.
    val across = if (rows == 2 && shown.size == 4) 2 else (shown.size + rows - 1) / rows
    val high = min(space.height * 0.42f, max(WIDGET_TOUCH_DP, min(48f * n.buttonScale, space.height * 0.42f)))
        .coerceAtLeast(min(WIDGET_TOUCH_DP, space.height))
    return shown.chunked(across).flatMapIndexed { row, group ->
        val cell = (space.width / group.size).coerceIn(min(WIDGET_TOUCH_DP, space.width), 72f * max(1f, n.buttonScale))
        val left = space.centerX - cell * group.size / 2f
        val top = space.bottom - high * (rows - row)
        val dense = cell < 48f
        group.mapIndexed { i, button ->
            val v = visualCap ?: if (dense) {
                if (button == WidgetButton.PLAY) 38f else 34f
            } else {
                null
            }
            ButtonSpot(button, Frame.sized(left + i * cell, top, cell, high), v)
        }
    }
}

private fun planStack(n: PlayerNeeds, inner: Frame): PlayerPlan {
    val deckless = n.face == WidgetFace.MINIMAL || n.face.isBleed
    val buttons = buttonRows(n, inner, allowTwo = inner.height >= 250f)
    var bottom = buttons.minOfOrNull { it.frame.top } ?: inner.bottom
    val deckMin = if (deckless) 0f else if (inner.height >= 210f) 96f else 64f
    val buttonGap = if (buttons.isNotEmpty()) GAP_DP else 0f
    var room = bottom - buttonGap - inner.top - deckMin - if (deckless) 0f else GAP_DP
    val titleHeight = TITLE_LINE_DP * n.textScale
    val lineHeight = SMALL_LINE_DP * n.textScale
    val title = n.title && room >= titleHeight
    if (title) room -= titleHeight
    val withBar = n.progress && room >= PROGRESS_DP + 4f + if (n.lines > 0) lineHeight else 0f
    if (withBar) room -= PROGRESS_DP + 4f
    val lines = (room / lineHeight).toInt().coerceIn(0, n.lines)
    val textHeight = (if (title) titleHeight else 0f) + lines * lineHeight

    bottom -= buttonGap
    val progress = if (withBar) Frame(inner.left, bottom - PROGRESS_DP, inner.right, bottom) else null
    bottom = if (progress != null) progress.top - 4f else bottom
    val text = when {
        textHeight <= 0f -> null
        n.face == WidgetFace.MINIMAL -> Frame(inner.left, inner.top, inner.right, max(inner.top + textHeight, bottom))
        else -> Frame(inner.left, bottom - textHeight, inner.right, bottom)
    }
    val above = Frame(inner.left, inner.top, inner.right, max(inner.top, (text?.top ?: bottom) - GAP_DP))
    val deck = when {
        n.face == WidgetFace.MINIMAL -> null
        n.face.isBleed -> Frame(0f, 0f, n.width, n.height)
        above.height < 16f || above.width < 16f -> null
        else -> fit(above, deckAspect(n.face), n.artScale)
    }
    return PlayerPlan(deck, text, lines, progress, buttons)
}

/**
 * Medium-wide non-bleed widgets (like 250x180): deck on the left, text beside it,
 * full-width progress bar aligned with both edges, and balanced buttons across the bottom.
 */
private fun planWideCompact(n: PlayerNeeds, inner: Frame): PlayerPlan {
    val buttons = buttonRows(n, inner, allowTwo = false)
    val buttonsTop = buttons.minOfOrNull { it.frame.top } ?: inner.bottom
    val titleHeight = TITLE_LINE_DP * n.textScale
    val lineHeight = SMALL_LINE_DP * n.textScale
    val btnGap = if (buttons.isNotEmpty()) GAP_DP else 0f
    val withBar = n.progress && (buttonsTop - btnGap - inner.top - PROGRESS_DP - TIGHT_GAP_DP) >= max(44f, if (n.title) titleHeight else 0f)
    val progress = if (withBar) {
        val barBottom = buttonsTop - btnGap
        Frame(inner.left, barBottom - PROGRESS_DP, inner.right, barBottom)
    } else null
    val topBottom = (progress?.top ?: buttonsTop) - (if (progress != null) TIGHT_GAP_DP else btnGap)
    val topZone = Frame(inner.left, inner.top, inner.right, max(inner.top, topBottom))
    val hasWords = n.title || n.lines > 0
    if (!hasWords) {
        val deck = if (topZone.height >= 16f && topZone.width >= 16f) fit(topZone, deckAspect(n.face), n.artScale) else null
        return PlayerPlan(deck, null, 0, progress, buttons)
    }
    val minTextW = min(84f, topZone.width * 0.45f)
    val aspect = deckAspect(n.face) ?: 1.25f
    val maxDeckW = (topZone.width - minTextW - GAP_DP).coerceAtLeast(0f)
    val deckW = min(maxDeckW, topZone.height * aspect * n.artScale.coerceAtMost(1f))
    val deck = if (deckW >= 28f && topZone.height >= 28f) {
        fit(Frame.sized(topZone.left, topZone.top, deckW, topZone.height), deckAspect(n.face), n.artScale)
    } else null
    val colLeft = if (deck != null) deck.right + GAP_DP else topZone.left
    val colRight = topZone.right
    if (colRight - colLeft < 40f) return PlayerPlan(deck, null, 0, progress, buttons)
    var room = topZone.height
    val title = n.title && room >= titleHeight
    if (title) room -= titleHeight
    val lines = (room / lineHeight).toInt().coerceIn(0, n.lines)
    val textH = (if (title) titleHeight else 0f) + lines * lineHeight
    val text = if (textH > 0f) {
        val textTop = topZone.centerY - textH / 2f
        Frame(colLeft, textTop, colRight, textTop + textH)
    } else null
    return PlayerPlan(deck, text, lines, progress, buttons)
}

private fun planSide(n: PlayerNeeds, inner: Frame): PlayerPlan {
    val share = (0.44f * n.artScale).coerceIn(0.30f, 0.50f)
    val aspect = deckAspect(n.face)
    val width = min(inner.width * share, inner.height * (aspect ?: 1.25f))
    val deck = fit(Frame.sized(inner.left, inner.top, width, inner.height), aspect, n.artScale)
    val column = Frame(inner.left + width + GAP_DP * 1.5f, inner.top, inner.right, inner.bottom)
    val buttons = buttonRows(n, column, allowTwo = column.height >= 190f)
    val bottom = buttons.minOfOrNull { it.frame.top } ?: column.bottom
    var room = bottom - (if (buttons.isNotEmpty()) GAP_DP else 0f) - column.top
    val titleHeight = TITLE_LINE_DP * n.textScale
    val lineHeight = SMALL_LINE_DP * n.textScale
    val title = n.title && room >= titleHeight
    if (title) room -= titleHeight
    val withBar = n.progress && room >= PROGRESS_DP + 4f + if (n.lines > 0) lineHeight else 0f
    if (withBar) room -= PROGRESS_DP + 4f
    val lines = (room / lineHeight).toInt().coerceIn(0, n.lines)
    val textHeight = (if (title) titleHeight else 0f) + lines * lineHeight
    val block = textHeight + if (withBar) PROGRESS_DP + 4f else 0f
    val top = column.top + (bottom - (if (buttons.isNotEmpty()) GAP_DP else 0f) - column.top - block) / 2f
    return PlayerPlan(
        deck = deck,
        text = if (textHeight > 0f) Frame(column.left, top, column.right, top + textHeight) else null,
        lines = lines,
        progress = if (withBar) Frame(column.left, top + textHeight + 4f, column.right, top + block) else null,
        buttons = buttons,
    )
}

/**
 * Buttons spread cleanly over the widget. On roomy cards (e.g. 250x180, 320x320) with Play plus
 * secondary controls, Play anchors the middle of the top row flanked by Previous/Next, with the
 * remaining buttons balanced beneath.
 */
internal fun planControls(width: Float, height: Float, padding: Float, buttons: List<WidgetButton>): List<ButtonSpot> {
    val (padX, padY) = effectivePadding(width, height, padding)
    val space = Frame(padX, padY, width - padX, height - padY)
    val perRow = (space.width / WIDGET_TOUCH_DP).toInt().coerceAtLeast(1)
    val maxRows = (space.height / WIDGET_TOUCH_DP).toInt().coerceAtLeast(1)
    val shown = fitButtons(buttons, perRow * maxRows)
    if (shown.isEmpty()) return emptyList()

    val heroPlay = WidgetButton.PLAY in shown && shown.size >= 4 && space.height >= 120f && space.width >= 132f
    if (heroPlay) {
        val primaries = buildList {
            if (WidgetButton.PREVIOUS in shown) add(WidgetButton.PREVIOUS)
            add(WidgetButton.PLAY)
            if (WidgetButton.NEXT in shown) add(WidgetButton.NEXT)
        }
        val rest = shown.filter { it !in primaries }
        if (primaries.size >= 2 && rest.isNotEmpty()) {
            val restRows = if (rest.size > perRow) 2 else 1
            val restAcross = if (restRows == 2 && rest.size == 4) 2 else (rest.size + restRows - 1) / restRows
            val primaryRowH = (space.height * if (restRows == 1) 0.56f else 0.44f).coerceAtLeast(WIDGET_TOUCH_DP)
            val restRowH = ((space.height - primaryRowH) / restRows).coerceAtLeast(min(WIDGET_TOUCH_DP, space.height))
            val usedPrimaryH = space.height - restRowH * restRows
            val spots = mutableListOf<ButtonSpot>()
            val primaryCellW = space.width / primaries.size
            val bigSide = min(min(primaryCellW, usedPrimaryH) - 10f, 88f)
            val midSide = min(min(primaryCellW, usedPrimaryH) - 14f, 64f)
            primaries.forEachIndexed { i, button ->
                val visual = if (button == WidgetButton.PLAY) bigSide else midSide
                spots += ButtonSpot(
                    button,
                    Frame.sized(space.left + i * primaryCellW, space.top, primaryCellW, usedPrimaryH),
                    visual.coerceAtLeast(28f),
                )
            }
            rest.chunked(restAcross).forEachIndexed { r, group ->
                val cellW = (space.width / group.size).coerceAtLeast(min(WIDGET_TOUCH_DP, space.width))
                val rowLeft = space.centerX - cellW * group.size / 2f
                val secVisual = min(min(cellW, restRowH) - 14f, 56f).coerceAtLeast(28f)
                group.forEachIndexed { c, button ->
                    spots += ButtonSpot(
                        button,
                        Frame.sized(rowLeft + c * cellW, space.top + usedPrimaryH + r * restRowH, cellW, restRowH),
                        secVisual,
                    )
                }
            }
            return spots
        }
    }

    // Balanced rectangular rows when there is no hero transport split.
    val rows = (1..min(maxRows, shown.size))
        .filter { (shown.size + it - 1) / it <= perRow }
        .minByOrNull { r ->
            val across = (shown.size + r - 1) / r
            val orphanPenalty = if (r > 1 && shown.size % across == 1) 40f else 0f
            abs(space.width / across - space.height / r) + orphanPenalty
        } ?: 1
    val across = if (rows == 2 && shown.size == 4) 2 else (shown.size + rows - 1) / rows
    val cellHeight = min(space.height / rows, space.height).coerceAtLeast(min(WIDGET_TOUCH_DP, space.height))
    val visual = if (height <= 56f) 34f else null
    return shown.chunked(across).flatMapIndexed { row, group ->
        val cell = space.width / group.size
        group.mapIndexed { i, button ->
            val v = visual ?: min(min(cell, cellHeight) - 12f, 56f).coerceAtLeast(28f)
            ButtonSpot(
                button,
                Frame.sized(space.left + i * cell, space.centerY - cellHeight * rows / 2f + row * cellHeight, cell, cellHeight),
                v,
            )
        }
    }
}

internal const val MAX_SHELF_TILES = 12

/** Where the covers go. The first tile is always the first item of the source. */
internal data class ShelfPlan(
    val header: Frame?,
    val tiles: List<Frame>,
    val captions: Boolean,
    val columns: Int,
    /** Reserved text area directly under the center cover for [WidgetLibraryLook.ARC]. */
    val centerCaption: Frame? = null,
)

internal fun planShelf(width: Float, height: Float, padding: Float, look: WidgetLibraryLook, titles: Boolean, textScale: Float): ShelfPlan {
    val (padX, padY) = effectivePadding(width, height, padding)
    var inner = Frame(padX, padY, width - padX, height - padY)
    val headerHeight = 22f * textScale
    val header = if (titles && inner.height >= 128f) Frame(inner.left, inner.top, inner.right, inner.top + headerHeight) else null
    if (header != null) inner = inner.copy(top = header.bottom + 4f)
    val caption = SMALL_LINE_DP * textScale + 4f
    return when (look) {
        WidgetLibraryLook.LIST -> {
            val minRowH = if (height < 64f) inner.height else 48f
            val rows = (inner.height / minRowH).toInt().coerceIn(1, 6)
            val columns = if (inner.width >= 340f) 2 else 1
            val rowHeight = inner.height / rows
            val gap = if (columns == 2) 10f else 0f
            val wide = (inner.width - gap) / columns
            ShelfPlan(
                header,
                (0 until rows * columns).map {
                    Frame.sized(inner.left + (it % columns) * (wide + gap), inner.top + (it / columns) * rowHeight, wide, rowHeight)
                },
                captions = titles,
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
            val capBlock = if (captions) (TITLE_LINE_DP + SMALL_LINE_DP) * textScale + 4f else 0f
            val artH = (inner.height - capBlock).coerceAtLeast(24f)
            val side = min(artH, inner.width * 0.52f)
            val centerY = inner.top + artH / 2f
            val reach = ((inner.width / 2f - side / 2f) / (side * 0.30f)).toInt().coerceIn(1, 4)
            val order = listOf(0) + (1..reach).flatMap { listOf(-it, it) }
            val step = (inner.width / 2f - side * 0.5f - side * 0.30f).coerceAtLeast(0f) / reach
            ShelfPlan(
                header,
                order.map { slot ->
                    if (slot == 0) Frame.sized(inner.centerX - side / 2f, centerY - side / 2f, side, side) else {
                        val small = side * 0.84f
                        val half = small * 0.30f
                        val rawMid = inner.centerX + (if (slot < 0) -1 else 1) * (side * 0.60f + step * (abs(slot) - 0.6f))
                        val clampedMid = rawMid.coerceIn(inner.left + half, inner.right - half)
                        Frame.sized(clampedMid - half, centerY - small / 2f, small * 0.60f, small)
                    }
                },
                captions,
                order.size,
            )
        }
        WidgetLibraryLook.STACK -> {
            val captions = titles && inner.width >= 200f
            // Reserve room for subtle card fan rotation so the stack never clips or collides with captions.
            val maxSide = if (captions) min(inner.height * 0.78f, inner.width * 0.38f) else min(inner.height * 0.78f, inner.width * 0.56f)
            val left = if (captions) inner.left + 2f else inner.centerX - maxSide * 0.63f
            ShelfPlan(
                header,
                (0..2).map { Frame.sized(left + it * maxSide * 0.13f, inner.centerY - maxSide / 2f, maxSide, maxSide) },
                captions,
                3,
            )
        }
        WidgetLibraryLook.ARC -> {
            val upright = inner.height > inner.width
            val withCenterCaption = titles && inner.height >= 120f
            val captionH = if (withCenterCaption) (TITLE_LINE_DP + SMALL_LINE_DP) * textScale else 0f
            val captionGap = if (withCenterCaption) 6f else 0f
            val arcSpace = if (withCenterCaption) {
                Frame(inner.left, inner.top, inner.right, max(inner.top + 32f, inner.bottom - captionH - captionGap))
            } else inner
            val along = if (upright) arcSpace.height else arcSpace.width
            val across = if (upright) arcSpace.width else arcSpace.height
            val side = min(across * (if (withCenterCaption) 0.86f else 0.78f), along * 0.46f)
            val count = ((along - side) / (side * 0.62f)).toInt().coerceIn(1, 4).let { if (it % 2 == 0) it else it + 1 }
            val order = listOf(0) + (1..count / 2).flatMap { listOf(-it, it) }
            val maxBend = if (upright) min(side * 0.18f, (across - side) * 0.5f) else min(side * 0.22f, (across - side) * 0.75f)
            // Keep lower edges of arc covers grounded together along a gentle symmetric curve.
            val totalSpan = side + maxBend.coerceAtLeast(0f)
            val centerTop = if (upright) arcSpace.centerX - totalSpan / 2f else arcSpace.centerY - totalSpan / 2f
            ShelfPlan(
                header = header,
                tiles = order.map { slot ->
                    val far = abs(slot) / (count / 2f)
                    val tileSize = side * (1f - 0.30f * far)
                    val middle = slot * (along - side * 0.72f) / count
                    val x = if (upright) {
                        val base = centerTop + maxBend * far * far
                        (base + tileSize / 2f).coerceIn(arcSpace.left + tileSize / 2f, arcSpace.right - tileSize / 2f)
                    } else {
                        (arcSpace.centerX + middle).coerceIn(arcSpace.left + tileSize / 2f, arcSpace.right - tileSize / 2f)
                    }
                    val y = if (upright) {
                        (arcSpace.centerY + middle).coerceIn(arcSpace.top + tileSize / 2f, arcSpace.bottom - tileSize / 2f)
                    } else {
                        val baseBottom = centerTop + side + maxBend * 0.35f * far * far
                        (baseBottom - tileSize / 2f).coerceIn(arcSpace.top + tileSize / 2f, arcSpace.bottom - tileSize / 2f)
                    }
                    Frame.sized(x - tileSize / 2f, y - tileSize / 2f, tileSize, tileSize)
                },
                captions = withCenterCaption,
                columns = order.size,
                centerCaption = if (withCenterCaption) Frame(inner.left, arcSpace.bottom + captionGap, inner.right, inner.bottom) else null,
            )
        }
    }
}

private fun grid(inner: Frame, header: Frame?, captions: Boolean, caption: Float): ShelfPlan {
    val under = if (captions) caption else 0f
    val gap = 8f
    // Allow smaller square covers on short bar heights (like 250x64) so bars fill across instead of one lonely cover.
    val minSide = min(64f, inner.height).coerceAtLeast(24f)
    var columns = 1
    var rows = 1
    for (c in 1..4) for (r in 1..4) {
        if (c * r > MAX_SHELF_TILES) continue
        val side = min((inner.width - gap * (c - 1)) / c, (inner.height - gap * (r - 1)) / r - under)
        if (side >= minSide && c * r > columns * rows) {
            columns = c
            rows = r
        }
    }
    val side = min((inner.width - gap * (columns - 1)) / columns, (inner.height - gap * (rows - 1)) / rows - under)
        .coerceAtLeast(20f)
    val gapX = if (columns > 1) ((inner.width - side * columns) / (columns - 1)).coerceIn(gap, 20f) else 0f
    val gapY = if (rows > 1) ((inner.height - (side + under) * rows) / (rows - 1)).coerceIn(gap, 20f) else 0f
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
