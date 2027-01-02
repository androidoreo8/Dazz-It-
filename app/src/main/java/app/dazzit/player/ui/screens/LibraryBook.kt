package app.dazzit.player.ui.screens

import android.graphics.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.data.LibraryScrollMode
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.spotlightAnchorBounds
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

// How far the loose edge of a leaf runs ahead of its spine, and how far away the reader sits, in page widths.
private const val LEAD = .55f
private const val EYE = 4.5f

/** Angle of a leaf at [s], from the spine at 0 to the loose edge at 1. The result runs from 0 to 1 for a full turn. */
internal fun leafBend(turn: Float, s: Float): Float {
    // The loose edge keeps pace with the finger, which moves along the page and not around it.
    val pull = acos((1f - 2f * turn).coerceIn(-1f, 1f)) / PI.toFloat()
    return (pull * (1f + LEAD) - LEAD * (1f - s)).coerceIn(0f, 1f)
}

/** The colours of one book. Paper stays dark in dark themes. */
@Immutable
private class Paper(val page: Color, val ink: Color, val faint: Color, val cover: Color)

/**
 * A book with one song on each leaf. A narrow screen shows the right page alone, a wide one shows
 * the artwork and its song facing each other. Pages bend as they turn and follow the finger.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookLibraryStage(
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    scrollMode: LibraryScrollMode,
    onSelect: (Int) -> Unit,
    onActivate: (LibraryBrowserItem) -> Unit,
    onLongPress: (LibraryBrowserItem) -> Unit,
    onPosition: (Float) -> Unit,
) {
    if (items.isEmpty()) return
    val turn = rememberPageTurn(items.size, activeIndex, bounce = false, onPosition)
    val deep = LocalDeepPerformanceMode.current
    val scheme = MaterialTheme.colorScheme
    val paper = remember(scheme) {
        val dark = scheme.surface.luminance() < .5f
        Paper(
            page = if (dark) lerp(scheme.surfaceContainerHigh, Color(0xFF2B2620), .6f) else Color(0xFFF6F0E2),
            ink = if (dark) Color(0xFFF1E9DA) else Color(0xFF2A241C),
            faint = if (dark) Color(0xFFB3A994) else Color(0xFF6E6250),
            cover = lerp(scheme.primary, Color.Black, .62f),
        )
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 560.dp
        val high = minOf(maxHeight * .93f, 640.dp)
        // The centred spread has a 52 dp letter strip over its right edge.
        val pageWidth = if (wide) minOf(maxWidth / 2 - 60.dp, high * .9f) else minOf(maxWidth - 36.dp, high, 420.dp)
        val pageHeight = minOf(high, pageWidth * 1.5f)
        val spine = if (wide) maxWidth / 2 else (maxWidth - pageWidth) / 2
        val topEdge = (maxHeight - pageHeight) / 2
        val travel = with(LocalDensity.current) { (pageWidth * if (wide) 2f else 1.3f).toPx().coerceAtLeast(1f) }
        val leaf by remember(turn) { derivedStateOf { floor(turn.position).toInt() } }
        val bending by remember(turn) { derivedStateOf { turn.position != floor(turn.position) } }
        val sheets = remember { mutableStateMapOf<Int, GraphicsLayer>() }

        // Pages are only recorded here. The book below draws them, flat or bent.
        Box(Modifier.offset(spine, topEdge).clearAndSetSemantics {}) {
            for (slot in leaf - 1..leaf + 2) items.getOrNull(slot)?.let { item ->
                key(slot, true) {
                    Sheet(sheets, slot * 2, pageWidth, pageHeight, paper, bending && slot == leaf) {
                        if (wide) SongPage(item, slot + 1, paper) else FullPage(item, slot + 1, paper, pageHeight < 240.dp)
                    }
                }
                // The back of the leaf before it faces this song.
                key(slot, false) {
                    Sheet(sheets, slot * 2 - 1, pageWidth, pageHeight, paper, bending && slot == leaf + 1) { PlatePage(item) }
                }
            }
        }

        val matrix = remember { Matrix() }
        val from = remember { FloatArray(8) }
        val to = remember { FloatArray(8) }
        // A lone right page is cut at the stage edge, so its left neighbour never runs under the side tabs.
        Canvas(Modifier.fillMaxSize().then(if (wide) Modifier else Modifier.clipToBounds())) {
            val page = Size(pageWidth.toPx(), pageHeight.toPx())
            val x = spine.toPx()
            val y = topEdge.toPx()
            val position = turn.position
            val current = floor(position).toInt()
            val t = position - current
            val read = (position / items.size).coerceIn(0f, 1f)
            board(paper, x, y, page, read)
            sheet(sheets[current * 2 - 1], paper, x - page.width, y, page)
            sheet(sheets[if (t > 0f) current * 2 + 2 else current * 2], paper, x, y, page)
            val arc = sin(PI.toFloat() * t)
            if (t > 0f) {
                // The lifted leaf shades both pages under it.
                drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), x, x + page.width),
                    Offset(x, y), page, alpha = .42f * arc)
                drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), x - page.width, x),
                    Offset(x - page.width, y), page, alpha = .42f * arc * t)
            }
            gutter(x, y, page)
            if (t > 0f) bentLeaf(sheets[current * 2], sheets[current * 2 + 1], paper, t, x, y, page,
                if (deep) 10 else if (wide) 22 else 16, matrix, from, to)
        }

        val item = items[activeIndex.coerceIn(0, items.lastIndex)]
        Box(
            Modifier.fillMaxSize()
                .pageTurn(turn, travel, items.size, scrollMode, 1f, onSelect)
                .testTag("book_stage"),
        ) {
            val start = if (wide) spine - pageWidth else spine
            Box(
                Modifier.offset(start, topEdge).size(if (wide) pageWidth * 2 else pageWidth, pageHeight)
                    .spotlightAnchorBounds(item.primaryTrack.id)
                    .pageActions(activeIndex, items.size, onSelect)
                    .semantics { contentDescription = listOf(item.title, item.subtitle).filter(String::isNotBlank).joinToString(", ") }
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = "Open",
                        onLongClickLabel = "Show options",
                        onLongClick = { onLongPress(item) },
                        onClick = { onActivate(item) },
                    ),
            )
        }
    }
}

@Composable
private fun Sheet(
    sheets: SnapshotStateMap<Int, GraphicsLayer>, id: Int, width: Dp, height: Dp, paper: Paper, flat: Boolean,
    content: @Composable () -> Unit,
) {
    val layer = rememberGraphicsLayer()
    // The turning leaf is drawn once per strip, so it is kept as a picture until it lands.
    SideEffect { layer.compositingStrategy = if (flat) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
    DisposableEffect(layer, id) {
        sheets[id] = layer
        onDispose { if (sheets[id] === layer) sheets.remove(id) }
    }
    Box(Modifier.requiredSize(width, height)
        .drawWithContent { layer.record { this@drawWithContent.drawContent() } }
        .background(paper.page)) { content() }
}

@Composable
private fun Artwork(item: LibraryBrowserItem, modifier: Modifier) {
    StitchTrackArtwork(uri = item.primaryTrack.uri, coverUrl = item.primaryTrack.coverUrl, contentDescription = null,
        modifier = modifier.clip(RoundedCornerShape(4.dp)), maxDimPx = 720, fillFrame = true)
}

@Composable
private fun PlatePage(item: LibraryBrowserItem) {
    Box(Modifier.fillMaxSize().padding(18.dp), contentAlignment = Alignment.Center) {
        Artwork(item, Modifier.aspectRatio(1f))
    }
}

@Composable
private fun FullPage(item: LibraryBrowserItem, number: Int, paper: Paper, short: Boolean) {
    if (short) return Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Artwork(item, Modifier.weight(1f, fill = false).aspectRatio(1f))
        Spacer(Modifier.height(6.dp))
        Text(item.title, color = paper.ink, fontFamily = FontFamily.Serif, fontSize = 17.sp, lineHeight = 21.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (item.subtitle.isNotBlank()) Text(item.subtitle, color = paper.faint, fontFamily = FontFamily.Serif,
            fontStyle = FontStyle.Italic, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Column(Modifier.fillMaxSize().padding(start = 22.dp, end = 18.dp, top = 18.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Artwork(item, Modifier.weight(1f, fill = false).aspectRatio(1f))
        Spacer(Modifier.height(14.dp))
        Heading(item, paper, TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        PageNumber(number, paper)
    }
}

@Composable
private fun SongPage(item: LibraryBrowserItem, number: Int, paper: Paper) {
    Column(Modifier.fillMaxSize().padding(start = 30.dp, end = 24.dp, top = 24.dp, bottom = 12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Heading(item, paper, TextAlign.Start)
            if (item.tracks.size > 1) {
                Spacer(Modifier.height(16.dp))
                item.tracks.take(7).forEach { track ->
                    Text(track.title, color = paper.faint, fontFamily = FontFamily.Serif, fontSize = 14.sp,
                        lineHeight = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                val album = item.primaryTrack.album
                if (album.isNotBlank() && album != item.title) {
                    Spacer(Modifier.height(12.dp))
                    Text(album, color = paper.faint, fontFamily = FontFamily.Serif, fontSize = 15.sp, lineHeight = 20.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        PageNumber(number, paper, Modifier.align(Alignment.End))
    }
}

@Composable
private fun Heading(item: LibraryBrowserItem, paper: Paper, align: TextAlign) {
    Text(item.title, color = paper.ink, fontFamily = FontFamily.Serif, fontSize = 23.sp, lineHeight = 28.sp,
        textAlign = align, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (item.subtitle.isNotBlank()) Text(item.subtitle, color = paper.faint, fontFamily = FontFamily.Serif,
        fontStyle = FontStyle.Italic, fontSize = 15.sp, lineHeight = 21.sp, textAlign = align,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CodecChip(item.codecLabel, item.isHiRes)
        Text(item.durationLabel, color = paper.faint, fontFamily = FontFamily.Serif, fontSize = 13.sp)
    }
}

@Composable
private fun PageNumber(number: Int, paper: Paper, modifier: Modifier = Modifier) {
    Text("$number", modifier, color = paper.faint, fontFamily = FontFamily.Serif, fontSize = 12.sp, maxLines = 1)
}

/** The cover and the page edges. The stack moves from right to left as you read on. */
private fun DrawScope.board(paper: Paper, x: Float, y: Float, page: Size, read: Float) {
    val lip = 7.dp.toPx()
    val corner = CornerRadius(7.dp.toPx())
    val outer = Size(page.width * 2 + 2 * lip, page.height + 2 * lip)
    repeat(4) { i ->
        val grow = (i + 1) * 4.dp.toPx()
        drawRoundRect(Color.Black, Offset(x - page.width - lip - grow, y - lip - grow * .4f),
            Size(outer.width + 2 * grow, outer.height + 1.8f * grow), CornerRadius(corner.x + grow), alpha = .09f)
    }
    drawRoundRect(paper.cover, Offset(x - page.width - lip, y - lip), outer, corner)
    val gap = 1.2.dp.toPx()
    for (side in 0..1) {
        val leaves = ceil(4f * if (side == 0) read else 1f - read).toInt()
        for (i in leaves downTo 1) {
            val edge = if (side == 0) x - page.width - i * gap else x + i * gap
            drawRect(lerp(paper.page, Color.Black, if (i % 2 == 0) .12f else .3f), Offset(edge, y + i * .4f * gap), page)
        }
    }
}

private fun DrawScope.sheet(layer: GraphicsLayer?, paper: Paper, x: Float, y: Float, page: Size) {
    translate(x, y) { if (layer == null) drawRect(paper.page, size = page) else drawLayer(layer) }
}

private fun DrawScope.gutter(x: Float, y: Float, page: Size) {
    val deep = page.width * .13f
    drawRect(Brush.horizontalGradient(0f to Color.Transparent, .5f to Color.Black, 1f to Color.Transparent,
        startX = x - deep, endX = x + deep), Offset(x - deep, y), Size(deep * 2, page.height), alpha = .34f)
}

/** Draws the turning leaf as narrow upright strips, each tilted to its own angle along the curve. */
private fun DrawScope.bentLeaf(
    front: GraphicsLayer?, back: GraphicsLayer?, paper: Paper, turn: Float, spine: Float, top: Float, page: Size,
    strips: Int, matrix: Matrix, from: FloatArray, to: FloatArray,
) {
    val canvas = drawContext.canvas.nativeCanvas
    val middle = top + page.height / 2f
    val wide = page.width / strips
    var x = 0f
    var z = 0f
    for (i in 0 until strips) {
        val angle = PI.toFloat() * leafBend(turn, (i + .5f) / strips)
        val nextX = x + cos(angle) / strips
        val nextZ = z + sin(angle) / strips
        val near = EYE / (EYE - z)
        val far = EYE / (EYE - nextZ)
        val a = spine + x * page.width * near
        val b = spine + nextX * page.width * far
        x = nextX
        z = nextZ
        if (abs(b - a) < .25f) continue
        // Past upright we are looking at the back of the leaf, which reads the other way.
        val facing = b > a
        val left = if (facing) i * wide else page.width - (i + 1) * wide
        quad(from, left, 0f, page.height, left + wide, 0f, page.height)
        val nearHalf = page.height / 2f * near
        val farHalf = page.height / 2f * far
        if (facing) quad(to, a, middle - nearHalf, middle + nearHalf, b, middle - farHalf, middle + farHalf)
        else quad(to, b, middle - farHalf, middle + farHalf, a, middle - nearHalf, middle + nearHalf)
        if (!matrix.setPolyToPoly(from, 0, to, 0, 4)) continue
        canvas.save()
        canvas.concat(matrix)
        // A hair wider than the strip, so no gap shows between neighbours.
        canvas.clipRect(left - .7f, 0f, left + wide + .7f, page.height)
        val layer = if (facing) front else back
        if (layer == null) drawRect(paper.page, size = page) else drawLayer(layer)
        val shade = sin(angle)
        drawRect(Color.Black, Offset(left - .7f, 0f), Size(wide + 1.4f, page.height), alpha = (if (facing) .46f else .3f) * shade)
        val shine = sin(2f * angle)
        if (shine != 0f) drawRect(Color.White, Offset(left - .7f, 0f), Size(wide + 1.4f, page.height), alpha = .08f * abs(shine))
        canvas.restore()
    }
}

private fun quad(out: FloatArray, x0: Float, top0: Float, bottom0: Float, x1: Float, top1: Float, bottom1: Float) {
    out[0] = x0; out[1] = top0
    out[2] = x1; out[3] = top1
    out[4] = x1; out[5] = bottom1
    out[6] = x0; out[7] = bottom0
}

@Composable
internal fun BookPreview(index: Int) {
    val page = lerp(MaterialTheme.colorScheme.surfaceContainerHigh, Color(0xFF2B2620), .6f)
    Row(Modifier.fillMaxSize().padding(22.dp), horizontalArrangement = Arrangement.Center) {
        Box(Modifier.fillMaxHeight().aspectRatio(.72f).background(page), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxWidth(.76f).aspectRatio(1f).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.primary))
        }
        Spacer(Modifier.width(1.dp))
        Column(Modifier.fillMaxHeight().aspectRatio(.72f).background(page).padding(12.dp), verticalArrangement = Arrangement.Center) {
            Text("Track ${index + 1}", color = Color(0xFFF1E9DA), fontFamily = FontFamily.Serif, fontSize = 17.sp)
            Text("Artist ${index + 1}", color = Color(0xFFB3A994), fontFamily = FontFamily.Serif,
                fontStyle = FontStyle.Italic, fontSize = 13.sp)
        }
    }
}
