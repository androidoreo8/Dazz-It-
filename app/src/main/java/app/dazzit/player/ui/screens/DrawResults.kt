package app.dazzit.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.share.DazzMeHub
import app.dazzit.player.share.DrawCard
import app.dazzit.player.sound.InterfaceSound
import app.dazzit.player.sound.LocalInterfaceSound
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.systemMotionOff
import app.dazzit.player.ui.hig.*
import app.dazzit.player.ui.theme.LocalDazzitMotion
import java.io.IOException
import kotlinx.coroutines.launch

/** Shared landing coordinates keep the revealed sleeve in place as its controls appear. */
internal class DrawLanding(width: Dp, height: Dp) {
    val wide = width > height
    val coverHeight = if (wide) height else (height - 254.dp).coerceIn(height * .34f, height * .62f)
    val side = minOf(coverHeight, width * (if (wide) .42f else .82f), 420.dp) * .92f
    val offsetX = if (wide) width * -.28f else 0.dp
    val offsetY = (coverHeight - height) * .5f
}

@Composable
internal fun DrawDetails(draw: DazzDraw, vm: DazzitViewModel, bookmarks: LibraryDrawSaved, saved: Set<String>?) {
    val pick = draw.picks[draw.index]
    val track = pick.track
    val colors = rememberHigColors()
    val sample = remember(vm, track) { DrawSample(vm) }
    LaunchedEffect(draw.closing) { if (draw.closing) sample.stop() }
    val selection = remember(pick) { listOf(pick) }
    fun accept(action: DrawAction) {
        sample.stop()
        draw.accept(vm, selection, action)
    }
    val tint = drawColor(pick.tier.tint)
    val rareTint = pick.tier.tint.ordinal <= DrawTint.Violet.ordinal
    val bookmark = remember(track) { track.drawKey() }
    val stored = bookmark in saved.orEmpty()
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landing = DrawLanding(maxWidth, maxHeight)
        val wide = landing.wide
        val coverHeight = landing.coverHeight
        val side = landing.side
        if (rareTint && LocalDazzitMotion.current.enabled && !systemMotionOff() && !LocalDeepPerformanceMode.current) {
            DrawEmbers(tint, 3 - pick.tier.tint.ordinal, Modifier.matchParentSize())
        }
        Box(Modifier.height(coverHeight).fillMaxWidth(if (wide) .44f else 1f), contentAlignment = Alignment.Center) {
            DrawCover(track, Modifier.size(side).border(2.dp, tint, ContinuousRoundedShape(HigRadius.control)))
        }
        Box(Modifier.align(Alignment.BottomEnd).fillMaxWidth(if (wide) .56f else 1f)
            .height(if (wide) maxHeight else maxHeight - coverHeight), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().dapScroll(scroll).verticalScroll(scroll)
                .padding(horizontal = 8.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                draw.notice?.let { Text(it, color = colors.label, style = HigType.footnote) }
                Text(pick.tier.line, style = HigType.footnote, color = tint, textAlign = TextAlign.Center)
                Text(track.title, style = HigType.title3, color = colors.label, textAlign = TextAlign.Center,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                if (track.artist.isNotBlank()) Text(track.artist, style = HigType.subheadline,
                    color = colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                HigButton("Play now", { accept(DrawAction.Play) }, Modifier.fillMaxWidth(),
                    size = HigButtonSize.Large, leadingIcon = Icons.Outlined.PlayArrow)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DrawIcon(Icons.Outlined.SkipNext, "Play next", { accept(DrawAction.Next) })
                    DrawIcon(Icons.AutoMirrored.Outlined.PlaylistAdd,
                        if (pick.queued) "Move to front of queue" else "Add to queue", { accept(DrawAction.Add) },
                        Modifier.testTag("dazz_draw_accept"))
                    DrawIcon(if (stored) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                        if (stored) "Remove saved pick" else "Save pick", {
                            if (!saving && draw.valid(vm, pick)) {
                                saving = true
                                scope.launch {
                                    try {
                                        bookmarks.setSaved(bookmark, !stored)
                                        saveError = false
                                    } catch (_: IOException) {
                                        saveError = true
                                    } finally {
                                        saving = false
                                    }
                                }
                            } else if (!saving) saveError = true
                        }, Modifier.testTag("dazz_draw_save"), if (stored) colors.accent else colors.label,
                        enabled = saved != null && !saving)
                }
                if (saveError) Text("Couldn’t save pick", color = colors.label)
                if (track.videoId == null) LibraryDrawPreview(vm, track, sample) { draw.valid(vm, pick) }
                Again(draw)
            }
        }
    }
}

@Composable
private fun Again(draw: DazzDraw) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.size(HigSpacing.x6))
        HigButton("Pull again", { draw.arm(draw.count) }, Modifier.weight(1f).testTag("dazz_draw_another"),
            style = HigButtonStyle.Plain)
        DrawIcon(Icons.Outlined.Share, "Share pulls", {
            val tiers = draw.picks.map { it.tier.tint }
            tiers.getOrNull(draw.best)?.let { DazzMeHub.previewDraw(DrawCard.from(tiers, it)) }
        }, Modifier.testTag("dazz_draw_share"))
    }
}

private const val DEAL_STEP = 55f

@Composable
internal fun DrawSummary(draw: DazzDraw, vm: DazzitViewModel, animate: Boolean) {
    val picks = draw.picks
    val colors = rememberHigColors()
    val scroll = rememberScrollState()
    val deep = LocalDeepPerformanceMode.current
    val sound by rememberUpdatedState(LocalInterfaceSound.current)
    val length = 360f + DEAL_STEP * picks.lastIndex + 700f
    val deal = remember(picks) { Animatable(if (animate && !deep && !draw.dealt) 0f else length) }
    LaunchedEffect(deal) {
        if (draw.dealt) return@LaunchedEffect
        draw.dealt = true
        if (deal.value < length) {
            sound(InterfaceSound.DEAL)
            deal.animateTo(length, tween(length.toInt(), easing = LinearEasing))
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val top = picks[draw.best].tier.tint
        if (animate && !deep && top.ordinal <= DrawTint.Violet.ordinal) {
            DrawEmbers(drawColor(top), 3 - top.ordinal, Modifier.matchParentSize())
        }
        val columns = if (maxWidth < 360.dp && maxHeight > 540.dp) 3 else 5
        Column(Modifier.widthIn(max = 620.dp).fillMaxWidth().dapScroll(scroll).verticalScroll(scroll)
            .padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            draw.notice?.let { Text(it, color = colors.label, style = HigType.footnote) }
            val best = picks[draw.best]
            Text(best.track.title, color = colors.label, style = HigType.title3, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(best.tier.line, color = drawColor(best.tier.tint), style = HigType.footnote)
            for (start in picks.indices step columns) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(columns) { col ->
                        val at = start + col
                        val pick = picks.getOrNull(at)
                        if (pick == null) Spacer(Modifier.weight(1f)) else {
                            val rare = at == draw.best
                            val tint = drawColor(pick.tier.tint)
                            val label = listOf(pick.track.title, pick.track.artist, pick.tier.line)
                                .filter(String::isNotBlank).joinToString(", ")
                            DrawCover(pick.track, Modifier.weight(1f).aspectRatio(1f)
                                .graphicsLayer {
                                    val p = deal.value.range(DEAL_STEP * at, DEAL_STEP * at + 360f)
                                    if (p < 1f) {
                                        val left = (1f - p) * (1f - p) * (1f - p)
                                        alpha = (p * 3f).coerceAtMost(1f)
                                        cameraDistance = 14f * density
                                        rotationY = -95f * left
                                        translationY = 30.dp.toPx() * left
                                        scaleX = 1f + .22f * left
                                        scaleY = scaleX
                                    }
                                }
                                .semantics { contentDescription = label }
                                .higPressable({ draw.details(at) }, role = Role.Button)
                                .border(if (rare) 3.dp else 1.dp, if (rare) tint else tint.copy(alpha = .55f),
                                    ContinuousRoundedShape(HigRadius.control))
                                .padding(if (rare) 4.dp else 1.dp)
                                .foil(if (rare) .5f else 0f) { deal.value.range(length - 700f, length) }, 192)
                        }
                    }
                }
            }
            HigButton("Play all", { draw.accept(vm, picks, DrawAction.Play) }, Modifier.fillMaxWidth(),
                size = HigButtonSize.Large, leadingIcon = Icons.Outlined.PlayArrow)
            HigButton("Add all", { draw.accept(vm, picks, DrawAction.Add) }, Modifier.fillMaxWidth(),
                style = HigButtonStyle.Tinted)
            Again(draw)
        }
    }
}
