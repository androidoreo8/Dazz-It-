package app.dazzit.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.sound.InterfaceSound
import app.dazzit.player.sound.LocalInterfaceSound
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.visualizerVisible
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.rememberHigColors
import kotlin.math.cos
import kotlin.math.sin

private enum class Beats(val chime: Int, val hit: Int, val end: Int, val sound: InterfaceSound, val rise: InterfaceSound) {
    Ink(1360, 2340, 3040, InterfaceSound.INK, InterfaceSound.RISE_INK),
    Blue(1640, 2740, 3540, InterfaceSound.BLUE, InterfaceSound.RISE_BLUE),
    Violet(2120, 3440, 4440, InterfaceSound.VIOLET, InterfaceSound.RISE_VIOLET),
    Gold(2780, 4440, 5840, InterfaceSound.GOLD, InterfaceSound.RISE_GOLD),
}

@Composable
internal fun drawColor(tint: DrawTint): Color {
    val colors = rememberHigColors()
    return when (tint) {
        DrawTint.Gold -> if (colors.isDark) Color(0xFFFFD36A) else Color(0xFF865400)
        DrawTint.Violet -> if (colors.isDark) Color(0xFFC5A3FF) else Color(0xFF7434B8)
        DrawTint.Blue -> if (colors.isDark) Color(0xFF81C4FF) else Color(0xFF005CAF)
        DrawTint.Accent -> if (colors.isDark) Color(0xFFE1E4EC) else Color(0xFF495266)
    }
}

@Composable
internal fun DrawReveal(draw: DazzDraw, animate: Boolean) {
    val page = draw.page
    val card = draw.index
    val opening = page == DrawPage.Opening
    val cards = page == DrawPage.Cards
    val shared = opening && draw.picks.size > 1
    val pick = draw.picks[if (shared) draw.best else card]
    val tier = pick.tier.tint
    val beats = when (tier) {
        DrawTint.Accent -> Beats.Ink
        DrawTint.Blue -> Beats.Blue
        DrawTint.Violet -> Beats.Violet
        DrawTint.Gold -> Beats.Gold
    }
    val deep = LocalDeepPerformanceMode.current
    val full = opening && !deep
    val hit = if (full) beats.hit else if (cards) 180 + beats.ordinal * 65 else 120
    // A card stays up, so its clock runs until the last spark is gone. A tap can move on sooner.
    val end = if (full) beats.end else hit + if (cards) 1700 else 480
    val light = drawColor(firstLight(tier, full && draw.upgrade))
    val tint = drawColor(tier)
    val haptic = LocalHapticFeedback.current
    val sound by rememberUpdatedState(LocalInterfaceSound.current)
    val visible = visualizerVisible()
    val closing = draw.closing
    val exposed by remember(page, card, hit) { derivedStateOf { draw.elapsed >= hit } }
    LaunchedEffect(page, card, animate, visible, closing, deep) {
        if (closing || !visible) return@LaunchedEffect
        if (!animate) {
            draw.result()
            return@LaunchedEffect
        }
        val clock = Animatable(draw.elapsed)
        suspend fun to(ms: Int) {
            if (clock.value >= ms) return
            clock.animateTo(ms.toFloat(), tween((ms - clock.value).toInt(), easing = LinearEasing)) {
                if (page == draw.page && card == draw.index && !draw.closing) draw.elapsed = value
            }
        }
        if (clock.value == 0f) {
            if (full) to(105) // Leave room for the last detent in the shared interface sound limiter.
            sound(if (full) beats.rise else InterfaceSound.CARD)
        }
        if (full) {
            if (clock.value < 840f) {
                to(840)
                sound(InterfaceSound.DETENT)
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            if (clock.value < beats.chime) {
                to(beats.chime)
                sound(beats.sound)
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            if (clock.value < hit - 360) {
                to(hit - 360)
                sound(InterfaceSound.FLIP)
            }
        }
        if (clock.value < hit) {
            to(hit)
            when {
                opening -> sound(if (beats.ordinal > 1) InterfaceSound.SLAM else InterfaceSound.HIT)
                tier != DrawTint.Accent -> sound(beats.sound)
            }
            haptic.performHapticFeedback(if (cards && tier == DrawTint.Accent) HapticFeedbackType.TextHandleMove
                else HapticFeedbackType.LongPress)
        }
        if (!shared && card == draw.best) draw.bestSeen = true
        if (full && !shared && clock.value < hit + 150) {
            to(hit + 150)
            sound(beats.sound)
        }
        to(end)
        if (!cards && page == draw.page && card == draw.index) draw.advance()
    }

    if (!animate) return
    val next = if (card == draw.picks.lastIndex) "Show all" else "Next"
    val tap = if (!cards) Modifier else Modifier.clickable(
        remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClickLabel = next,
    ) { if (draw.page == page && draw.index == card && exposed) draw.advance() }
    Column(Modifier.fillMaxSize().then(tap), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).graphicsLayer {
            if (!deep) {
                val push = (if (full) 4f + 3f * beats.ordinal else 1.5f * beats.ordinal).dp.toPx()
                translationX = kick(draw.elapsed - hit, push)
                translationY = kick(draw.elapsed - hit - 12f, push * .7f)
            }
        }, contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth, maxHeight, 480.dp) * .73f
            val landing = if (!deep && draw.picks.size == 1) DrawLanding(maxWidth, maxHeight) else null
            val chime = beats.chime.toFloat()
            val finalLight by remember(page, card, full) { derivedStateOf { !full || draw.elapsed >= chime } }
            val color = if (finalLight) tint else light
            val silhouette = if (full) hit - 360f else 0f
            if (!deep) DrawAura(color, beats.ordinal, hit.toFloat(), chime, full) { draw.elapsed }
            // Resolve just one upcoming cover while the current scene is visible.
            val upcoming = when {
                shared -> 0
                cards -> card + 1
                else -> -1
            }
            draw.picks.getOrNull(upcoming)?.let {
                DrawCover(it.track, Modifier.size(side).graphicsLayer { alpha = 0f })
            }
            if (opening) {
                DrawVinyl(Modifier.size(side).graphicsLayer {
                    val ms = draw.elapsed
                    val wind = ms.range(0f, silhouette.coerceAtLeast(1f))
                    val exit = ms.range(silhouette, hit.toFloat())
                    rotationZ = if (deep) 0f else (720f + 240f * beats.ordinal) * wind * wind
                    scaleX = if (deep) 1f else .78f + .22f * wind - .16f * exit
                    // The record starts to strain against the spindle before a rare cover.
                    if (full) translationX = sin(ms * .09f) * beats.ordinal * 1.3.dp.toPx() * wind * wind * (1f - exit)
                    scaleY = scaleX
                    alpha = if (shared) 1f else 1f - exit
                }, if (finalLight) tint else Color(0xFF71717B))
            }
            val sleeve = Modifier.size(side)
            // The light may spill past the stage, the rising sleeve may not.
            Box(Modifier.matchParentSize().clipToBounds(), contentAlignment = Alignment.Center) {
                Box(sleeve.graphicsLayer {
                    val ms = draw.elapsed
                    val lift = ms.range(0f, 840f).ease()
                    val close = ms.range(silhouette, hit - 160f).ease()
                    translationY = if (full) -size.height * (.18f + .42f * lift) * (1f - close) else 0f
                    rotationZ = if (full) -6f * lift * (1f - close) else 0f
                    alpha = if (ms >= hit) 0f else if (full) 1f - .45f * lift * (1f - close) else 1f
                    if (cards && !deep) {
                        cameraDistance = 18f * density
                        rotationY = -82f * (1f - ms.range(0f, hit.toFloat()).ease())
                    }
                }.background(Color(0xFF121218))) {
                    Canvas(Modifier.fillMaxSize()) {
                        val ms = draw.elapsed
                        val ink = Color(0xFF8C929E)
                        val stamp = size.width * .035f
                        for (i in 0..5) {
                            val tick = Offset(size.width * .08f + stamp * i * .38f, size.height * .09f)
                            drawLine(ink, tick, tick + Offset(0f, if (i % 3 == 0) stamp else stamp * .5f),
                                1.dp.toPx(), alpha = .68f)
                        }
                        val leak = if (full) ms.range(840f, chime) * (1f - ms.range(silhouette, hit - 160f)) else 1f
                        val length = size.width * .5f * leak
                        val edge = Offset(center.x, size.height)
                        for (i in 1..4) {
                            drawLine(color, edge - Offset(length, 0f), edge + Offset(length, 0f),
                                size.width * .02f * i * i, alpha = leak / (i * i))
                        }
                        drawCircle(color, size.width * .18f, alpha = leak * .75f)
                        drawCircle(Color.Black, size.width * .025f)
                    }
                }
            }
            if (!shared) DrawCover(pick.track, sleeve.graphicsLayer {
                val ms = draw.elapsed
                val settle = ms.range(hit + 40f, hit + 420f).ease()
                alpha = if (ms >= hit) 1f else 0f
                if (!deep) {
                    scaleX = slamScale(ms - hit, if (full) .34f else .12f)
                    if (landing != null) {
                        val land = ms.range(end - 300f, end.toFloat()).ease()
                        translationX = landing.offsetX.toPx() * land
                        translationY = landing.offsetY.toPx() * land
                        scaleX += (landing.side.toPx() / size.width.coerceAtLeast(1f) - 1f) * land
                    }
                    scaleY = scaleX
                    rotationZ = -2.5f * (1f - settle)
                }
            }.clip(sleeveShape).foil(if (deep) 0f else .22f + .16f * beats.ordinal) {
                draw.elapsed.range(hit + 160f, hit + 760f)
            })
            if (!deep) DrawBurst(tint, beats.ordinal, hit.toFloat(), full) { draw.elapsed }
        }
        if (cards) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (exposed) pick.track.title else "", style = HigType.title3,
                    textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Text(if (exposed) pick.tier.line else "", color = tint, style = HigType.footnote, maxLines = 1)
                Text(next, style = HigType.headline, modifier = Modifier.padding(vertical = 12.dp))
            }
        }
    }
}
