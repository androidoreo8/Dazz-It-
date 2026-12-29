package app.dazzit.player.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.dsp.PeqEngine
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

/**
 * Fullscreen interactive Parametric EQ curve editor supporting both portrait & landscape.
 * - Single-finger drag moves the active/nearest node in Frequency (`20..20k Hz`) and Gain (`-18..+18 dB`).
 * - Two-finger pinch adjusts the active band's Q factor (`0.1..12.0`).
 * Inline previews remain gesture-locked so vertical scrolling never triggers accidental edits.
 */
@Composable
fun FullscreenPeqCurveDialog(
    bands: List<PeqBand>,
    preampDb: Float,
    onUpdateBand: (index: Int, freqHz: Float, gainDb: Float, q: Float) -> Unit,
    onResetFlat: () -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedIdx by remember { mutableIntStateOf(0) }
    var touchEditMode by remember { androidx.compose.runtime.mutableStateOf(true) }
    var viewPanX by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var viewPanY by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var viewZoom by remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    val safeSelected = selectedIdx.coerceIn(0, (bands.size - 1).coerceAtLeast(0))
    val activeBand = bands.getOrNull(safeSelected)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        app.dazzit.player.dap.BindDapWindow(onDismiss)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Interactive Parametric EQ",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (activeBand != null) {
                            String.format(
                                Locale.US,
                                "Band %d · %.0f Hz · %+.1f dB · Q %.2f",
                                safeSelected + 1,
                                activeBand.freqHz,
                                activeBand.gainDb,
                                activeBand.q,
                            )
                        } else {
                            "Drag to move Hz/dB · Pinch to adjust Q"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onResetFlat,
                    modifier = Modifier.testTag("fullscreen_peq_reset_button"),
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = "Reset Flat")
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("fullscreen_peq_close_button"),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close fullscreen EQ")
                }
            }

            Spacer(Modifier.size(8.dp))

            // Explicit dual-mode switcher: View Drag (pan/zoom) vs Touch Edit (move EQ nodes)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                app.dazzit.player.ui.hig.HigButton(
                    text = "View Drag",
                    style = if (!touchEditMode) app.dazzit.player.ui.hig.HigButtonStyle.Filled else app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                    size = app.dazzit.player.ui.hig.HigButtonSize.Small,
                    onClick = { touchEditMode = false },
                    modifier = Modifier.weight(1f).testTag("fullscreen_peq_mode_view_drag"),
                )
                app.dazzit.player.ui.hig.HigButton(
                    text = "Touch Edit",
                    style = if (touchEditMode) app.dazzit.player.ui.hig.HigButtonStyle.Filled else app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                    size = app.dazzit.player.ui.hig.HigButtonSize.Small,
                    onClick = { touchEditMode = true },
                    modifier = Modifier.weight(1f).testTag("fullscreen_peq_mode_touch_edit"),
                )
            }

            Spacer(Modifier.size(8.dp))

            val primary = MaterialTheme.colorScheme.primary
            val secondary = MaterialTheme.colorScheme.secondary
            val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("fullscreen_peq_canvas_surface"),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp)
                        .graphicsLayer {
                            scaleX = viewZoom
                            scaleY = viewZoom
                            translationX = viewPanX
                            translationY = viewPanY
                        }
                        .pointerInput(bands, safeSelected, touchEditMode) {
                            detectTransformGestures { centroid, pan, zoom, _ ->
                                if (!touchEditMode) {
                                    viewZoom = (viewZoom * zoom).coerceIn(1f, 4f)
                                    viewPanX += pan.x
                                    viewPanY += pan.y
                                    return@detectTransformGestures
                                }
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                if (bands.isEmpty()) return@detectTransformGestures

                                // Pick nearest node to touch centroid when dragging/pinching.
                                val nearest = bands.indices.minByOrNull { idx ->
                                    val b = bands[idx]
                                    val bx = freqToX(b.freqHz, w)
                                    val by = dbToY(b.gainDb, h)
                                    abs(centroid.x - bx) + abs(centroid.y - by)
                                } ?: safeSelected
                                val targetIdx = if (pan != Offset.Zero && abs(zoom - 1f) < 0.02f) {
                                    selectedIdx = nearest
                                    nearest
                                } else {
                                    safeSelected
                                }
                                val b = bands[targetIdx]
                                val newX = (freqToX(b.freqHz, w) + pan.x).coerceIn(0f, w)
                                val newY = (dbToY(b.gainDb, h) + pan.y).coerceIn(0f, h)
                                val nextFreq = xToFreq(newX, w).coerceIn(20f, 20_000f)
                                val nextGain = yToDb(newY, h).coerceIn(-18f, 18f)
                                val nextQ = (b.q * zoom).coerceIn(0.1f, 12.0f)
                                onUpdateBand(targetIdx, nextFreq, nextGain, nextQ)
                            }
                        },
                ) {
                    val w = size.width
                    val h = size.height
                    // Grid lines: dB & frequency decades
                    val dbMarks = listOf(-12f, -6f, 0f, 6f, 12f)
                    dbMarks.forEach { db ->
                        val y = dbToY(db, h)
                        drawLine(
                            color = if (db == 0f) gridColor.copy(alpha = 0.85f) else gridColor,
                            start = Offset(0f, y),
                            end = Offset(w, y),
                            strokeWidth = if (db == 0f) 2f else 1f,
                        )
                    }
                    listOf(50f, 100f, 250f, 500f, 1000f, 2000f, 5000f, 10000f).forEach { f ->
                        val x = freqToX(f, w)
                        drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                    }

                    // Combined frequency response curve
                    val presetSnapshot = app.dazzit.player.core.PeqPreset(
                        name = "Live",
                        preampDb = preampDb,
                        bands = bands,
                    )
                    val samples = 140
                    val strokePath = Path()
                    val fillPath = Path()
                    val zeroY = dbToY(0f, h)
                    for (i in 0..samples) {
                        val u = i.toFloat() / samples.toFloat()
                        val x = u * w
                        val freq = xToFreq(x, w)
                        val db = PeqEngine.responseDb(
                            preset = presetSnapshot,
                            sampleRate = 48_000,
                            freqHz = freq,
                        )
                        val y = dbToY(db, h)
                        if (i == 0) {
                            strokePath.moveTo(x, y)
                            fillPath.moveTo(x, zeroY)
                            fillPath.lineTo(x, y)
                        } else {
                            strokePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                    }
                    fillPath.lineTo(w, zeroY)
                    fillPath.close()

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                primary.copy(alpha = 0.30f),
                                Color.Transparent,
                            ),
                        ),
                    )
                    drawPath(strokePath, color = primary, style = Stroke(width = 4f))

                    // Interactive band control nodes
                    bands.forEachIndexed { idx, band ->
                        val nx = freqToX(band.freqHz, w)
                        val ny = dbToY(band.gainDb, h)
                        val isSel = idx == safeSelected
                        drawCircle(
                            color = if (isSel) secondary else primary,
                            radius = if (isSel) 18f else 12f,
                            center = Offset(nx, ny),
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.9f),
                            radius = if (isSel) 7f else 5f,
                            center = Offset(nx, ny),
                        )
                    }
                }
            }

            Spacer(Modifier.size(8.dp))
            Text(
                text = "Drag any node to tune Hz and dB · Pinch two fingers to adjust Q (0.1 – 12.0)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

private val LOG_MIN = ln(20.0)
private val LOG_MAX = ln(20_000.0)

private fun freqToX(freqHz: Float, width: Float): Float {
    val clamped = freqHz.coerceIn(20f, 20_000f).toDouble()
    return (((ln(clamped) - LOG_MIN) / (LOG_MAX - LOG_MIN)) * width).toFloat()
}

private fun xToFreq(x: Float, width: Float): Float {
    val u = (x / width.coerceAtLeast(1f)).coerceIn(0f, 1f).toDouble()
    return kotlin.math.exp(LOG_MIN + u * (LOG_MAX - LOG_MIN)).toFloat()
}

private fun dbToY(db: Float, height: Float): Float {
    val norm = 1f - ((db.coerceIn(-18f, 18f) + 18f) / 36f)
    return norm * height
}

private fun yToDb(y: Float, height: Float): Float {
    val norm = 1f - (y / height.coerceAtLeast(1f)).coerceIn(0f, 1f)
    return norm * 36f - 18f
}
