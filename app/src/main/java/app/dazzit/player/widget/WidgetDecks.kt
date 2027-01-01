package app.dazzit.player.widget

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.CassettePlayerConfig
import app.dazzit.player.data.TapeMagneticColor
import app.dazzit.player.data.TapeReelColorMode
import app.dazzit.player.data.TapeReelFinish
import app.dazzit.player.data.VinylRecordFinish
import app.dazzit.player.ui.components.DeckLight
import app.dazzit.player.ui.components.FLOW_DISC_LABEL
import app.dazzit.player.ui.components.FlowDiscSheen
import app.dazzit.player.ui.components.computeRealisticTapePackState
import app.dazzit.player.ui.components.deckGrain
import app.dazzit.player.ui.components.drawCustomizedTapeSpoolAndHexHub
import app.dazzit.player.ui.components.drawCustomizedVinylDisc
import app.dazzit.player.ui.screens.VINYL_DISC_RADIUS_REF
import app.dazzit.player.ui.screens.VINYL_PIVOT_REL_X_REF
import app.dazzit.player.ui.screens.VINYL_PIVOT_REL_Y_REF
import app.dazzit.player.ui.screens.computeOpenReelRadii
import app.dazzit.player.ui.screens.drawCassetteTapeWindow
import app.dazzit.player.ui.screens.drawCompactDiscOptics
import app.dazzit.player.ui.screens.drawOpenReelHead
import app.dazzit.player.ui.screens.drawOpenReelPlate
import app.dazzit.player.ui.screens.drawOpenReelSpool
import app.dazzit.player.ui.screens.drawTonearmGeometry
import app.dazzit.player.ui.screens.vinylTonearmTargetAngleDeg
import kotlin.math.min

/** One moment of a song, ready to be shown on any deck. */
internal class DeckMoment(
    val state: WidgetPlayerState,
    val art: ImageBitmap?,
    val soft: ImageBitmap?,
    val before: ImageBitmap?,
    val after: ImageBitmap?,
    val look: WidgetLook,
    val config: WidgetConfig,
    val pen: WidgetPen,
) {
    val progress: Float = deckProgress(state.positionMs, state.durationMs)
    val blank: Color get() = look.palette.dominant
    val title: String get() = state.title.ifBlank { "Dazz It!" }
}

internal fun DrawScope.deck(face: WidgetFace, moment: DeckMoment, at: Rect, outline: Path) {
    // A very small widget has no room left for a picture.
    if (at.width < 1f || at.height < 1f) return
    when (face) {
        WidgetFace.WHEEL -> wheel(moment, at)
        WidgetFace.DAZZLE -> dazzle(moment, at)
        WidgetFace.DAZZLE_FLOW -> dazzleFlow(moment, at, outline)
        WidgetFace.FLOW -> flow(moment, at)
        WidgetFace.CASSETTE -> scene(at, 342f) { cassette(moment) }
        WidgetFace.PORTABLE -> scene(at, 380f) { portable(moment) }
        WidgetFace.VINYL -> scene(at, 468f) { turntable(moment) }
        WidgetFace.CD -> compactDisc(moment, at)
        WidgetFace.OPEN_REEL -> scene(at, 360f) { openReel(moment) }
        WidgetFace.SPECTRUM -> spectrum(moment, at)
        WidgetFace.CARD -> card(moment, at, outline)
        WidgetFace.MINIMAL -> Unit
    }
}

/** Radius for an artwork of this size in the shape the person chose, concentric with the widget corner. */
internal fun DrawScope.artRadius(config: WidgetConfig, side: Float): Float = when (config.artShape) {
    WidgetArtShape.ROUNDED -> {
        val concentric = (config.cornerDp - config.paddingDp).coerceAtLeast(6).dp.toPx()
        min(side * 0.16f, concentric)
    }
    WidgetArtShape.SQUARE -> 2.dp.toPx()
    WidgetArtShape.CIRCLE -> side / 2f
}

internal fun DrawScope.framedCover(config: WidgetConfig, image: ImageBitmap?, at: Rect, blank: Color, alpha: Float = 1f) {
    val radius = artRadius(config, min(at.width, at.height))
    val lift = 2.dp.toPx()
    drawPath(cornered(at.translate(0f, lift), radius), Color.Black.copy(alpha = 0.30f * alpha))
    val shape = cornered(at, radius)
    cover(image, at, blank, shape, alpha)
    drawPath(shape, Color.White.copy(alpha = 0.16f * alpha), style = Stroke(1.dp.toPx()))
}

private fun square(center: Offset, side: Float) = Rect(center.x - side / 2f, center.y - side / 2f, center.x + side / 2f, center.y + side / 2f)

// ---- Covers -------------------------------------------------------------------------------

/** The song in the middle of the app's arc, with the songs around it falling away. */
private fun DrawScope.wheel(m: DeckMoment, at: Rect) {
    val wide = at.width > at.height * 1.25f
    val compactBar = at.height <= 56.dp.toPx()
    val main = min(
        if (wide) at.width * 0.5f else at.width * (if (compactBar) 0.72f else 0.78f),
        at.height * if (wide) 0.94f else if (compactBar) 0.76f else 0.62f,
    )
    val near = main * if (compactBar) 0.56f else 0.66f
    val center = if (wide) at.center else Offset(at.left + main / 2f + at.width * 0.04f, at.center.y)
    clipPath(Path().apply { addRect(at) }) {
        val arc = Path().apply {
            if (wide) {
                moveTo(at.left, at.bottom)
                quadraticTo(at.center.x, at.top - at.height * 0.5f, at.right, at.bottom)
            } else {
                moveTo(at.right - at.width * 0.30f, at.top)
                quadraticTo(at.left + at.width * 1.18f, at.center.y, at.right - at.width * 0.30f, at.bottom)
            }
        }
        drawPath(arc, m.look.accent.copy(alpha = 0.40f), style = Stroke(1.25.dp.toPx()))
        translate(if (wide) 0f else 6.dp.toPx(), if (wide) 6.dp.toPx() else 0f) {
            drawPath(arc, m.look.second.copy(alpha = 0.26f), style = Stroke(0.75.dp.toPx()))
        }
        val step = if (wide) main * 0.5f + near * 0.42f else main * 0.5f + near * if (compactBar) 0.14f else 0.30f
        fun side(image: ImageBitmap?, neighbour: WidgetNeighbour, way: Int) {
            if (neighbour.isEmpty) return
            val spot = if (wide) center + Offset(step * way, main * 0.12f) else center + Offset(-main * 0.08f, step * way)
            framedCover(m.config, image, square(spot, near), m.blank, 0.56f)
        }
        side(m.before, m.state.before, -1)
        side(m.after, m.state.after, 1)
        framedCover(m.config, m.art, square(center, main), m.blank)
    }
}

/** A square cover over its own glow. Like the player, it settles back a little when paused. */
private fun DrawScope.dazzle(m: DeckMoment, at: Rect) {
    val side = min(at.width, at.height) * if (m.state.isPlaying || !m.state.hasTrack) 1f else 0.9f
    val spot = square(at.center, side)
    drawCircle(
        Brush.radialGradient(
            0f to m.look.accent.copy(alpha = 0.34f),
            1f to Color.Transparent,
            center = at.center,
            radius = side * 0.72f,
        ),
        side * 0.72f,
        at.center,
    )
    framedCover(m.config, m.art, spot, m.blank)
}

/** The cover runs off the edges and melts into its own colours without a seam. */
private fun DrawScope.dazzleFlow(m: DeckMoment, at: Rect, outline: Path) {
    val bar = at.width < size.width * 0.9f
    val canvas = drawContext.canvas
    clipPath(outline) {
        if (bar) {
            if (m.art == null) {
                val side = min(at.width, at.height) - 12.dp.toPx()
                framedCover(m.config, null, square(Offset(at.left + 6.dp.toPx() + side / 2f, at.center.y), side), m.blank)
                return@clipPath
            }
            canvas.saveLayer(at, Paint())
            cover(m.art, at, m.blank, showPlaceholder = false)
            drawRect(
                Brush.horizontalGradient(
                    0f to Color.Black,
                    0.46f to Color.Black,
                    0.82f to Color.Black.copy(alpha = 0.28f),
                    1f to Color.Transparent,
                    startX = at.left,
                    endX = at.right,
                ),
                at.topLeft,
                at.size,
                blendMode = BlendMode.DstIn,
            )
            canvas.restore()
            return@clipPath
        }
        val base = if (m.look.dark) {
            lerp(m.look.palette.deepAmbient, Color(0xFF0E1015), 0.45f)
        } else {
            lerp(m.look.palette.dominant, Color(0xFFF3F4F7), 0.86f)
        }
        drawRect(base, at.topLeft, at.size)
        val artBottom = at.top + min(at.height * 0.82f, at.width * 1.15f)
        val artRect = Rect(at.left, at.top, at.right, artBottom)
        if (m.art != null) {
            canvas.saveLayer(artRect, Paint())
            cover(m.art, artRect, m.blank, showPlaceholder = false)
            drawRect(
                Brush.verticalGradient(
                    0f to Color.Black,
                    0.44f to Color.Black,
                    0.78f to Color.Black.copy(alpha = 0.30f),
                    1f to Color.Transparent,
                    startY = artRect.top,
                    endY = artRect.bottom,
                ),
                artRect.topLeft,
                artRect.size,
                blendMode = BlendMode.DstIn,
            )
            canvas.restore()
        } else {
            drawRect(
                Brush.verticalGradient(
                    listOf(lerp(m.blank, Color.White, 0.14f), base),
                    startY = at.top,
                    endY = artBottom,
                ),
                artRect.topLeft,
                artRect.size,
            )
            val noteCenter = Offset(at.center.x, at.top + at.height * 0.34f)
            val noteSize = min(at.width, at.height) * 0.24f
            icon(Icons.Rounded.MusicNote, noteCenter, noteSize, m.look.ink.copy(alpha = 0.50f))
        }
        val shade = if (m.look.dark) Color.Black else Color.White
        val scrim = adaptiveScrimAlpha(m.art, m.look, if (m.look.dark) 0.48f else 0.62f, regionTopFrac = 0.45f, shadeColor = shade)
        drawRect(
            Brush.verticalGradient(
                0f to Color.Transparent,
                0.35f to shade.copy(alpha = scrim * 0.45f),
                0.65f to shade.copy(alpha = scrim),
                1f to shade.copy(alpha = (scrim + 0.16f).coerceAtMost(0.92f)),
                startY = at.top,
                endY = at.bottom,
            ),
            at.topLeft,
            at.size,
        )
    }
}

/** The library card: a full cover with the song's colours rising from the foot. */
private fun DrawScope.card(m: DeckMoment, at: Rect, outline: Path) {
    val bar = at.width < size.width * 0.9f
    if (bar) {
        val side = min(at.width, at.height) - 12.dp.toPx()
        framedCover(m.config, m.art, square(Offset(at.left + 6.dp.toPx() + side / 2f, at.center.y), side), m.blank)
        return
    }
    clipPath(outline) {
        cover(m.art, at, m.blank, showPlaceholder = false)
        if (m.art == null) {
            val noteCenter = Offset(at.center.x, at.top + at.height * 0.34f)
            val noteSize = min(at.width, at.height) * 0.24f
            icon(Icons.Rounded.MusicNote, noteCenter, noteSize, Color.White.copy(alpha = 0.68f))
        }
        val foot = if (m.look.dark) {
            lerp(m.look.palette.deepAmbient, Color.Black, 0.55f)
        } else {
            lerp(m.look.palette.dominant, Color.White, 0.88f)
        }
        val lowerScrim = adaptiveScrimAlpha(m.art, m.look, 0.82f, regionTopFrac = 0.45f, shadeColor = foot)
        val upperScrim = adaptiveScrimAlpha(m.art, m.look, 0.14f, regionTopFrac = 0f, shadeColor = foot).coerceAtMost(0.55f)
        drawRect(
            Brush.verticalGradient(
                0f to foot.copy(alpha = upperScrim),
                0.32f to foot.copy(alpha = maxOf(upperScrim, 0.24f)),
                0.60f to foot.copy(alpha = lowerScrim),
                1f to foot.copy(alpha = (lowerScrim + 0.12f).coerceAtMost(0.96f)),
                startY = at.top,
                endY = at.bottom,
            ),
            at.topLeft,
            at.size,
        )
    }
    drawPath(outline, Color.White.copy(alpha = 0.18f), style = Stroke(1.dp.toPx()))
}

// ---- Discs --------------------------------------------------------------------------------

private fun DrawScope.flowRecord(m: DeckMoment, image: ImageBitmap?, base: Color, at: Rect, alpha: Float) {
    val canvas = drawContext.canvas
    if (alpha < 1f) canvas.saveLayer(at, Paint().apply { this.alpha = alpha })
    scene(at, 200f) {
        val radius = size.minDimension / 2f
        drawCustomizedVinylDisc(
            center = center,
            radius = radius,
            labelRadius = radius * FLOW_DISC_LABEL,
            finish = VinylRecordFinish.PLAIN,
            baseColor = base,
            secondaryAccent = base,
            platterAngleDeg = 0f,
            grooveSheenIntensity = 0f,
        )
        val label = square(center, radius * 2f * FLOW_DISC_LABEL)
        cover(image, label, m.blank, Path().apply { addOval(label) }, showPlaceholder = false)
        FlowDiscSheen(size, density, !m.look.dark).draw(this, null)
    }
    if (alpha < 1f) canvas.restore()
}

/** Records from the Flow player; the next and last songs lean in when there is room. */
private fun DrawScope.flow(m: DeckMoment, at: Rect) {
    val side = min(at.width, at.height)
    val room = at.width - side
    if (room > side * 0.28f) {
        val small = side * 0.74f
        val away = min(room / 2f, side * 0.62f) + (side - small) / 2f
        if (!m.state.before.isEmpty) {
            flowRecord(m, m.before, lerp(m.look.palette.secondary, Color.Black, 0.3f), square(at.center - Offset(away, 0f), small), 0.62f)
        }
        if (!m.state.after.isEmpty) {
            flowRecord(m, m.after, lerp(m.look.palette.secondary, Color.Black, 0.3f), square(at.center + Offset(away, 0f), small), 0.62f)
        }
    }
    flowRecord(m, m.art, m.look.palette.dominant, square(at.center, side), 1f)
}

/**
 * The turntable, in the player's own measurements: a 200 unit platter and an arm that sits where
 * the song is. The player stands its arm below the record, so here the arm is turned over its
 * diagonal to stand on the right, which suits a wide widget.
 */
private fun DrawScope.turntable(m: DeckMoment) {
    val platter = min(200.dp.toPx(), size.height / 2f)
    val middle = Offset(platter, size.height / 2f)
    val u = platter / 200f
    drawCircle(Color.Black.copy(alpha = 0.34f), platter * 0.99f, middle + Offset(0f, 5f * u))
    drawCircle(
        Brush.sweepGradient(
            0f to Color(0xFF6C747A), 0.18f to Color(0xFF23282C), 0.36f to Color(0xFF848D93),
            0.60f to Color(0xFF1D2124), 0.82f to Color(0xFF727A80), 1f to Color(0xFF6C747A),
            center = middle,
        ),
        platter,
        middle,
    )
    val label = 78f * u
    drawCustomizedVinylDisc(
        center = middle,
        radius = VINYL_DISC_RADIUS_REF * u,
        labelRadius = label,
        finish = VinylRecordFinish.PLAIN,
        baseColor = Color(0xFF15171B),
        secondaryAccent = m.look.third,
        platterAngleDeg = 0f,
        grooveSheenIntensity = 1f,
    )
    val sticker = square(middle, label * 2f)
    rotate(deckAngle(m.state.positionMs, 0.35f), middle) {
        cover(m.art, sticker, m.blank, Path().apply { addOval(sticker) }, showPlaceholder = false)
    }
    drawCircle(Color.Black.copy(alpha = 0.5f), label, middle, style = Stroke(1.5f * u))
    drawCircle(Color(0xFFD7DEE2), 6f * u, middle)
    drawCircle(Color(0xFF15171C), 3f * u, middle)

    val pivot = middle + Offset(VINYL_PIVOT_REL_X_REF * u, VINYL_PIVOT_REL_Y_REF * u)
    val angle = vinylTonearmTargetAngleDeg(m.state.isPlaying, m.progress)
    scale(1f, -1f, middle) {
        rotate(-90f, middle) {
            drawCircle(Color(0xFF20262A), 20f * u, pivot)
            drawCircle(Color(0xFF7A8589), 20f * u, pivot, style = Stroke(1.4f * u))
            drawCircle(Color(0xFF3A4246), 12f * u, pivot)
            // Down and right on the widget is right and down here, once the arm is turned over.
            translate(4f * u, 3f * u) {
                rotate(angle, pivot) { arm(m, pivot, u, shadow = true) }
            }
            rotate(angle, pivot) { arm(m, pivot, u, shadow = false) }
        }
    }
}

private fun DrawScope.arm(m: DeckMoment, pivot: Offset, scale: Float, shadow: Boolean) = drawTonearmGeometry(
    pivot = pivot,
    scale = scale,
    primaryAccent = m.look.accent,
    secondaryAccent = m.look.second,
    tertiaryAccent = m.look.third,
    isPlaying = m.state.isPlaying,
    shadowOnly = shadow,
)

private fun DrawScope.compactDisc(m: DeckMoment, at: Rect) {
    val spot = square(at.center, min(at.width, at.height))
    scene(spot, 236f) {
        val radius = size.minDimension / 2f
        drawCircle(Color.Black.copy(alpha = 0.30f), radius * 0.985f, center + Offset(0f, 3.dp.toPx()))
        rotate(deckAngle(m.state.positionMs, 0.35f), center) {
            drawCompactDiscOptics(m.look.accent, m.look.second, m.look.third, DeckLight(m.look.accent), false, 1f)
            val label = square(center, radius * 2f * 124f / 236f)
            cover(m.art, label, m.blank, Path().apply { addOval(label) }, showPlaceholder = false)
        }
        val line = Stroke(1.dp.toPx())
        drawCircle(Color.Black.copy(alpha = 0.35f), radius * 124f / 236f, center, style = line)
        drawCircle(Color(0xFFDDE6EB).copy(alpha = 0.80f), radius * 58f / 236f, center)
        drawCircle(Color.White.copy(alpha = 0.7f), radius * 58f / 236f, center, style = line)
        drawCircle(Color(0xFF14171B), radius * 30f / 236f, center)
        drawCircle(Color(0xFF8C979E), radius * 30f / 236f, center, style = Stroke(2.dp.toPx()))
    }
}

// ---- Tape ---------------------------------------------------------------------------------

private val WidgetTape = CassettePlayerConfig()

/** The player's cassette, 342 by 221 dp, with the song written on its label. */
private fun DrawScope.cassette(m: DeckMoment) {
    val s = m.look.scheme
    val all = Rect(Offset.Zero, size)
    val shell = cornered(all, 14.dp.toPx())
    drawPath(shell, Brush.linearGradient(0f to Color(0xFF2A2F36), 0.5f to Color(0xFF1B1F25), 1f to Color(0xFF111418)))
    val light = DeckLight(m.look.accent)
    clipPath(shell) { deckGrain(light) }
    drawPath(shell, Color.White.copy(alpha = 0.20f), style = Stroke(1.5.dp.toPx()))
    listOf(
        Offset(14.dp.toPx(), 14.dp.toPx()) to 45f,
        Offset(size.width - 14.dp.toPx(), 14.dp.toPx()) to -12f,
        Offset(14.dp.toPx(), size.height - 14.dp.toPx()) to 90f,
        Offset(size.width - 14.dp.toPx(), size.height - 14.dp.toPx()) to 12f,
    ).forEach { (spot, turn) -> screw(spot, turn) }

    // Label card
    val label = Rect(24.dp.toPx(), 12.dp.toPx(), size.width - 24.dp.toPx(), size.height - 54.dp.toPx())
    val card = cornered(label, 8.dp.toPx())
    drawPath(card, Brush.verticalGradient(listOf(Color(0xFFEDEBE4), Color(0xFFD9D5CB)), label.top, label.bottom))
    drawPath(card, Color.Black.copy(alpha = 0.30f), style = Stroke(1.dp.toPx()))
    val pad = 12.dp.toPx()
    val stripe = Rect(label.left + pad, label.top + 32.dp.toPx(), label.right - pad, label.top + 36.dp.toPx())
    if (m.state.hasTrack) {
        drawRect(m.look.palette.vibrant, stripe.topLeft, Size(stripe.width * 2f / 3f, stripe.height))
        drawRect(m.look.palette.secondary, Offset(stripe.left + stripe.width * 2f / 3f, stripe.top), Size(stripe.width / 3f, stripe.height))
    } else {
        // Solid neutral stripe when idle so it cannot be mistaken for a tape progress bar.
        drawRect(Color(0xFFB5B9BF), stripe.topLeft, stripe.size)
    }
    m.pen.line(
        this, m.title, Rect(stripe.left, label.top + 4.dp.toPx(), stripe.right - 18.dp.toPx(), stripe.top),
        18.dp.toPx(), Color(0xFF1B1D21), WidgetPen.BOLD,
    )
    drawCircle(
        if (m.state.isPlaying) Color(0xFFE5484D) else Color(0xFF8E9196),
        4.5.dp.toPx(),
        Offset(stripe.right - 5.dp.toPx(), label.top + 18.dp.toPx()),
    )

    // Tape window
    val window = Rect(label.left + pad, stripe.bottom + 8.dp.toPx(), label.right - pad, label.bottom - 10.dp.toPx())
    val glass = cornered(window, 6.dp.toPx())
    drawPath(glass, Color(0xFF0B0D10))
    clipPath(glass) {
        if (m.art != null) {
            cover(m.art, Rect(window.center.x - window.width * 0.23f, window.top, window.center.x + window.width * 0.23f, window.bottom), m.blank, null, 0.42f, showPlaceholder = false)
        }
        if (m.state.hasTrack) {
            scene(window, window.width / density) {
                drawCassetteTapeWindow(
                    config = WidgetTape,
                    progress = m.progress,
                    leftAngle = deckAngle(m.state.positionMs, 1f),
                    rightAngle = deckAngle(m.state.positionMs, 1f),
                    accent = m.look.palette.vibrant,
                    outline = Color(0xFF8B929B),
                    outlineVariant = Color(0xFF4A5058),
                    textured = true,
                )
            }
        } else {
            scene(window, window.width / density) {
                drawEmptyCassetteWindow(Color(0xFF8B929B), Color(0xFF4A5058))
            }
        }
    }
    drawPath(glass, Color.Black.copy(alpha = 0.55f), style = Stroke(1.5.dp.toPx()))

    // Head bridge
    val half = size.width * 236f / 318f / 2f
    val top = size.height - 42.dp.toPx()
    val bridge = Path().apply {
        moveTo(center.x - half + 12.dp.toPx(), top)
        lineTo(center.x + half - 12.dp.toPx(), top)
        lineTo(center.x + half, size.height)
        lineTo(center.x - half, size.height)
        close()
    }
    drawPath(bridge, Brush.verticalGradient(listOf(Color(0xFF2B3037), Color(0xFF15181C)), top, size.height))
    drawPath(bridge, Color.White.copy(alpha = 0.14f), style = Stroke(1.dp.toPx()))
    val holes = size.height - 20.dp.toPx()
    for (way in listOf(-1, 1)) {
        drawCircle(Color(0xFF07090B), 7.dp.toPx(), Offset(center.x + way * (half - 58.dp.toPx()), holes))
        drawCircle(s.outline.copy(alpha = 0.6f), 7.dp.toPx(), Offset(center.x + way * (half - 58.dp.toPx()), holes), style = Stroke(1.dp.toPx()))
        drawCircle(Color(0xFF07090B), 5.dp.toPx(), Offset(center.x + way * (half - 32.dp.toPx()), holes))
    }
    drawRoundRect(Color(0xFF3A4048), Offset(center.x - 24.dp.toPx(), holes - 8.dp.toPx()), Size(48.dp.toPx(), 8.dp.toPx()), CornerRadius(2.dp.toPx()))
    drawRoundRect(m.look.third.copy(alpha = 0.8f), Offset(center.x - 16.dp.toPx(), holes - 6.dp.toPx()), Size(32.dp.toPx(), 4.dp.toPx()), CornerRadius(2.dp.toPx()))
    drawRoundRect(Color(0xFF7A828C), Offset(center.x - 32.dp.toPx(), holes + 4.dp.toPx()), Size(64.dp.toPx(), 4.dp.toPx()), CornerRadius(2.dp.toPx()))
}

private fun DrawScope.screw(at: Offset, turn: Float) {
    val radius = 4.5.dp.toPx()
    drawCircle(Color(0xFF454B54), radius, at)
    drawCircle(Color(0xFF8B929B), radius, at, style = Stroke(1.dp.toPx()))
    rotate(turn, at) {
        drawLine(Color(0xFFAEB5BE), at - Offset(radius * 0.62f, 0f), at + Offset(radius * 0.62f, 0f), 1.dp.toPx(), StrokeCap.Round)
    }
}

/** The two-tone portable deck, 380 by 240 dp: painted lid with the tape, brushed metal below. */
private fun DrawScope.portable(m: DeckMoment) {
    val all = Rect(Offset.Zero, size)
    val body = cornered(all, 26.dp.toPx())
    val light = DeckLight(m.look.accent)
    val paint = lerp(Color(0xFF285C6F), m.look.palette.vibrant, 0.34f)
    val split = size.height * 0.60f
    drawPath(body, Color(0xFF16191E))
    clipPath(body) {
        drawRect(
            Brush.verticalGradient(listOf(lerp(paint, Color(0xFF5D9AB0), 0.28f), lerp(paint, Color(0xFF132D38), 0.36f)), 0f, split),
            size = Size(size.width, split),
        )
        drawRect(
            Brush.verticalGradient(listOf(Color(0xFFA7ACB2), Color(0xFF81878F)), split, size.height),
            Offset(0f, split),
            Size(size.width, size.height - split),
        )
        scene(Rect(0f, split, size.width, size.height), size.width / density) { deckGrain(light, brushed = true) }
        drawRect(Color.Black.copy(alpha = 0.5f), Offset(0f, split - 1.dp.toPx()), Size(size.width, 2.dp.toPx()))
        drawRect(Color.White.copy(alpha = 0.34f), Offset(0f, split + 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
    }

    // Lid window with the cassette behind it
    val window = Rect(26.dp.toPx(), 16.dp.toPx(), size.width - 26.dp.toPx(), split - 12.dp.toPx())
    val glass = cornered(window, 12.dp.toPx())
    drawPath(glass, Color(0xFF14181D))
    val label = Rect(window.left + 12.dp.toPx(), window.top + 8.dp.toPx(), window.right - 12.dp.toPx(), window.top + 38.dp.toPx())
    drawPath(cornered(label, 5.dp.toPx()), Brush.verticalGradient(listOf(Color(0xFFE7E8EC), Color(0xFFD2D5DC)), label.top, label.bottom))
    drawRect(m.look.palette.vibrant, Offset(label.left + 8.dp.toPx(), label.bottom - 6.dp.toPx()), Size(label.width - 16.dp.toPx(), 2.5.dp.toPx()))
    m.pen.line(
        this, m.title, Rect(label.left + 9.dp.toPx(), label.top, label.right - 9.dp.toPx(), label.bottom - 6.dp.toPx()),
        17.dp.toPx(), Color(0xFF1B1D21), WidgetPen.BOLD,
    )
    val pack = if (m.state.hasTrack) computeRealisticTapePackState(m.progress) else null
    val hubs = Rect(window.left, label.bottom, window.right, window.bottom)
    clipPath(glass) {
        clipPath(Path().apply { addRect(hubs) }) {
            val reach = hubs.height * 0.78f
            val y = hubs.center.y + 1.dp.toPx()
            fun hub(x: Float, fraction: Float, leader: Boolean, blend: Float) = drawCustomizedTapeSpoolAndHexHub(
                center = Offset(x, y),
                hubR = 15.dp.toPx(),
                maxSpoolR = reach,
                packFraction = fraction,
                leaderOnly = leader,
                angleDeg = deckAngle(m.state.positionMs, 1f),
                reelFinish = TapeReelFinish.BRUSHED_ALUMINUM,
                reelColorMode = TapeReelColorMode.NATURAL,
                customReelColorArgb = 0xFF7FD1E8L,
                albumAccent = m.look.palette.vibrant,
                tapeColor = TapeMagneticColor.CLASSIC_BROWN,
                outlineColor = Color(0xFF8B929B),
                leaderBlend = blend,
                textureEnabled = true,
            )
            if (pack != null) {
                hub(window.left + window.width * 0.28f, pack.supplyPackFraction, pack.supplyLeaderOnly, pack.supplyLeaderBlend)
                hub(window.left + window.width * 0.72f, pack.takeUpPackFraction, pack.takeUpLeaderOnly, pack.takeUpLeaderBlend)
            } else {
                hub(window.left + window.width * 0.28f, 0f, true, 1f)
                hub(window.left + window.width * 0.72f, 0f, true, 1f)
            }
        }
        drawRect(
            Brush.linearGradient(
                0.18f to Color.Transparent, 0.30f to Color.White.copy(alpha = 0.10f), 0.42f to Color.Transparent,
                start = window.topLeft, end = window.bottomRight,
            ),
            window.topLeft,
            window.size,
        )
    }
    drawPath(glass, Color.Black.copy(alpha = 0.6f), style = Stroke(2.dp.toPx()))

    // Position slider and lamps on the metal
    val rail = Rect(34.dp.toPx(), split + 42.dp.toPx(), size.width - 34.dp.toPx(), split + 50.dp.toPx())
    drawRoundRect(Color(0xFF22262B), rail.topLeft, rail.size, CornerRadius(4.dp.toPx()))
    drawRoundRect(Color(0xFFE06D22), rail.topLeft, Size(rail.width * m.progress, rail.height), CornerRadius(4.dp.toPx()))
    val thumb = Offset(rail.left + rail.width * m.progress, rail.center.y)
    drawRoundRect(Color.Black.copy(alpha = 0.35f), thumb - Offset(13.dp.toPx(), 12.dp.toPx()), Size(26.dp.toPx(), 28.dp.toPx()), CornerRadius(4.dp.toPx()))
    drawRoundRect(
        Brush.verticalGradient(listOf(Color(0xFFF0F2F4), Color(0xFF9AA0A7)), thumb.y - 14.dp.toPx(), thumb.y + 14.dp.toPx()),
        thumb - Offset(13.dp.toPx(), 14.dp.toPx()), Size(26.dp.toPx(), 28.dp.toPx()), CornerRadius(4.dp.toPx()),
    )
    for (i in -2..2) {
        val x = thumb.x + i * 4.dp.toPx()
        drawLine(Color(0xFF5B6168), Offset(x, thumb.y - 9.dp.toPx()), Offset(x, thumb.y + 9.dp.toPx()), 1.2.dp.toPx())
    }
    for (i in 0..5) {
        val on = m.state.isPlaying && i < 4
        drawCircle(
            if (on) Color(0xFFFF7A1A) else Color(0xFF5A4A3E),
            3.5.dp.toPx(),
            Offset(40.dp.toPx() + i * 13.dp.toPx(), split + 18.dp.toPx()),
        )
    }
    drawPath(body, Color(0xFF343B45), style = Stroke(2.dp.toPx()))
}

/** The reel deck, 360 by 225 dp, with the tape wound on as far as the song has played. */
private fun DrawScope.openReel(m: DeckMoment) {
    val hub = stillOpenReel(m.look.accent, m.progress, deckAngle(m.state.positionMs, 1f), m.state.isPlaying)
    cover(m.art, hub, m.blank, Path().apply { addOval(hub) }, showPlaceholder = false)
    drawCircle(Color.Black.copy(alpha = 0.55f), hub.width / 2f, hub.center, style = Stroke(1.5.dp.toPx()))
}

/**
 * The reel deck without its label, for a canvas 360 by 225 dp. Returns where the label goes on the
 * supply reel. Also the still preview of the Open Reel player in the studio.
 */
internal fun DrawScope.stillOpenReel(accent: Color, progress: Float, turn: Float, playing: Boolean): Rect {
    val plate = cornered(Rect(Offset.Zero, size), 16.dp.toPx())
    drawPath(plate, Brush.verticalGradient(listOf(Color(0xFF2B313A), Color(0xFF191D23))))
    clipPath(plate) { drawOpenReelPlate() }
    drawPath(plate, Color.White.copy(alpha = 0.16f), style = Stroke(1.5.dp.toPx()))
    val reel = 80.dp.toPx()
    val left = Offset(100.dp.toPx(), 92.dp.toPx())
    val right = Offset(size.width - 100.dp.toPx(), 92.dp.toPx())
    for (spot in listOf(left, right)) {
        val under = spot + Offset(0f, 6.dp.toPx())
        drawCircle(
            Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.62f), Color.Black.copy(alpha = 0.18f), Color.Transparent), under, reel * 1.12f),
            reel * 1.12f,
            under,
        )
    }
    val (leftPack, rightPack) = computeOpenReelRadii(progress, 0.36f, 0.86f)
    val headY = size.height - 28.dp.toPx()
    val head = Offset(size.width / 2f, headY)
    val guides = listOf(Offset(52.dp.toPx(), headY - 6.dp.toPx()), Offset(size.width - 52.dp.toPx(), headY - 6.dp.toPx()))
    val tape = Color(0xFF4B2B1B)
    val path = Path().apply {
        moveTo(left.x - reel * leftPack * 0.72f, left.y + reel * leftPack * 0.68f)
        lineTo(guides[0].x, guides[0].y)
        lineTo(head.x, head.y)
        lineTo(guides[1].x, guides[1].y)
        lineTo(right.x + reel * rightPack * 0.72f, right.y + reel * rightPack * 0.68f)
    }
    drawPath(path, Color.Black.copy(alpha = 0.45f), style = Stroke(8.dp.toPx(), cap = StrokeCap.Round))
    drawPath(path, tape, style = Stroke(4.2.dp.toPx(), cap = StrokeCap.Round))
    drawPath(path, Color.White.copy(alpha = 0.26f), style = Stroke(1.4.dp.toPx(), cap = StrokeCap.Round))
    drawOpenReelHead(head, guides, if (playing) Color(0xFF4ADE80) else Color(0xFFFBBF24))
    val light = DeckLight(accent)
    for ((spot, pack) in listOf(left to leftPack, right to rightPack)) {
        drawOpenReelSpool(
            light = light,
            center = spot,
            outerRadius = reel,
            tapeRadius = reel * pack,
            angleDeg = turn,
            metalBase = Color(0xFFD0D5DC),
            tapeColor = tape,
            finish = TapeReelFinish.BRUSHED_ALUMINUM,
            accent = accent,
        )
    }
    return square(left, reel * 0.68f)
}

/** Empty cassette window with bare hubs and neutral scale ticks so idle state shows no progress. */
private fun DrawScope.drawEmptyCassetteWindow(outline: Color, outlineVariant: Color) {
    val w = size.width
    val h = size.height
    val hubR = (h * 0.21f).coerceIn(11.dp.toPx(), 17.dp.toPx())
    val maxSpoolR = (h * 0.45f).coerceAtLeast(hubR + 10.dp.toPx())
    for (x in listOf(w * 0.22f, w * 0.78f)) {
        drawCustomizedTapeSpoolAndHexHub(
            textureEnabled = true,
            center = Offset(x, h * 0.50f),
            hubR = hubR,
            maxSpoolR = maxSpoolR,
            packFraction = 0f,
            leaderOnly = true,
            angleDeg = 0f,
            reelFinish = WidgetTape.reelFinish,
            reelColorMode = WidgetTape.reelColorMode,
            customReelColorArgb = WidgetTape.customReelColorArgb,
            albumAccent = outlineVariant,
            tapeColor = WidgetTape.tapeColor,
            outlineColor = outline,
            leaderBlend = 1f,
        )
    }
    val tickWidth = 3.5.dp.toPx()
    val tickGap = 5.dp.toPx()
    val startX = (w - (5 * tickWidth + 4 * tickGap)) * 0.5f
    val heights = listOf(8.dp.toPx(), 12.dp.toPx(), 8.dp.toPx(), 12.dp.toPx(), 8.dp.toPx())
    heights.forEachIndexed { idx, th ->
        val tx = startX + idx * (tickWidth + tickGap)
        drawRoundRect(
            color = outlineVariant,
            topLeft = Offset(tx, (h - th) * 0.5f),
            size = Size(tickWidth, th),
            cornerRadius = CornerRadius(tickWidth * 0.5f, tickWidth * 0.5f),
        )
    }
}

// ---- Bars ---------------------------------------------------------------------------------

/** Bars that belong to the song, lit up to where it has played. They stand still between redraws. */
private fun DrawScope.spectrum(m: DeckMoment, at: Rect) {
    val count = (at.width / 7.dp.toPx()).toInt().coerceIn(10, 48)
    val bars = songBars(m.state.uri.ifBlank { m.state.title }.hashCode(), count)
    val base = at.bottom - 1.dp.toPx()
    val high = at.height * 0.92f
    for (i in 1..3) {
        val y = base - high * i / 4f
        drawLine(m.look.ink.copy(alpha = 0.07f), Offset(at.left, y), Offset(at.right, y), 1f)
    }
    val slot = at.width / count
    val lit = Brush.verticalGradient(
        0f to m.look.accent, 0.65f to m.look.accent.copy(alpha = 0.86f), 1f to m.look.accent.copy(alpha = 0.42f),
        startY = base - high, endY = base,
    )
    bars.forEachIndexed { i, level ->
        val played = m.state.hasTrack && (i + 0.5f) / count <= m.progress
        val barHeight = high * level
        val x = at.left + i * slot + slot * 0.16f
        val width = slot * 0.68f
        val corner = CornerRadius(width * 0.35f)
        if (played) drawRoundRect(lit, Offset(x, base - barHeight), Size(width, barHeight), corner)
        else drawRoundRect(m.look.ink.copy(alpha = 0.22f), Offset(x, base - barHeight), Size(width, barHeight), corner)
        drawRect(
            if (played) m.look.accent else m.look.ink.copy(alpha = 0.34f),
            Offset(x, (base - barHeight - 4.dp.toPx()).coerceAtLeast(at.top)),
            Size(width, 1.5.dp.toPx()),
        )
    }
    drawLine(m.look.accent.copy(alpha = 0.45f), Offset(at.left, base), Offset(at.right, base), 1.dp.toPx())
}
