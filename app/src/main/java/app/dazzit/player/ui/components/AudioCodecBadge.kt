package app.dazzit.player.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.stream.server.ServerLinks
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.dazzit_core.MqaSource
import uniffi.dazzit_core.inspectMusic
import java.util.Locale

/**
 * Authentic stylized source audio codec badge kinds.
 *
 * NOTE: These strictly reflect the track's source format/codec metadata and NEVER override
 * [OutputStatus], which is computed exclusively by `rust-core/src/fidelity.rs`.
 */
enum class AudioCodecBadgeKind {
    HI_RES_GOLD,
    DSD,
    MQA,
    FLAC,
    ALAC,
    WAV,
    OPUS,
    AAC,
    MP3,
    OGG,
}

data class AudioCodecBadgeSpec(
    val kind: AudioCodecBadgeKind,
    val primaryLabel: String,
    val secondaryLabel: String? = null,
    val contentDescription: String,
)

private fun formatKhzLabel(sampleRate: Int): String? = when {
    sampleRate <= 0 -> null
    sampleRate % 1000 == 0 -> "${sampleRate / 1000} kHz"
    else -> String.format(Locale.US, "%.1f kHz", sampleRate / 1000.0)
}

/**
 * Resolves the authentic source codec badge for [track], or null if no track is active.
 */
fun resolveAudioCodecBadge(track: LibraryTrack?, mqa: MqaSource? = null): AudioCodecBadgeSpec? {
    if (track == null) return null
    val fmt = track.format
    val codec = track.codec

    // 1. Native DSD / DSF / DFF
    if (codec.isDsd() || (fmt.bitDepth == 1 && fmt.sampleRate >= 2_822_400)) {
        val tier = when {
            fmt.sampleRate >= 22_579_200 -> "512"
            fmt.sampleRate >= 11_289_600 -> "256"
            fmt.sampleRate >= 5_644_800 -> "128"
            else -> "64"
        }
        return AudioCodecBadgeSpec(
            kind = AudioCodecBadgeKind.DSD,
            primaryLabel = "DSD",
            secondaryLabel = tier,
            contentDescription = "Direct Stream Digital DSD$tier audio",
        )
    }

    // 2. Source tags only. Never substitute the original rate for the file or output rate.
    if (mqa != null && track.canReadMqaTags()) {
        val rate = mqa.originalSampleRate?.let { formatKhzLabel(it.toInt()) }
        return AudioCodecBadgeSpec(
            kind = AudioCodecBadgeKind.MQA,
            primaryLabel = "MQA",
            secondaryLabel = rate?.let { "Original $it" },
            contentDescription = rate?.let { "MQA tag, original $it" } ?: "MQA tag",
        )
    }

    // 3. Hi-Res Lossless PCM (>= 24-bit or > 48 kHz)
    if (codec.isLossless() && (fmt.bitDepth >= 24 || fmt.sampleRate > 48_000)) {
        val spec = listOfNotNull(
            fmt.bitDepth.takeIf { it > 0 }?.let { "${it}-bit" },
            formatKhzLabel(fmt.sampleRate),
        ).joinToString(", ").ifBlank { codec.name }
        return AudioCodecBadgeSpec(
            kind = AudioCodecBadgeKind.HI_RES_GOLD,
            primaryLabel = "Hi-Res",
            secondaryLabel = spec,
            contentDescription = "Hi-Res Audio ${codec.name} ${fmt.formatted()}",
        )
    }

    val cdSpec = listOfNotNull(
        fmt.bitDepth.takeIf { it > 0 }?.let { "${it}-bit" },
        formatKhzLabel(fmt.sampleRate),
    ).joinToString(", ").takeIf { it.isNotBlank() }
    val bitrateTag = track.bitrateKbps.takeIf { it > 0 }?.let { "$it kbps" }

    return when (codec) {
        LocalCodec.FLAC -> AudioCodecBadgeSpec(
            kind = AudioCodecBadgeKind.FLAC,
            primaryLabel = "FLAC",
            secondaryLabel = cdSpec,
            contentDescription = "FLAC lossless audio",
        )
        LocalCodec.ALAC -> AudioCodecBadgeSpec(
            kind = AudioCodecBadgeKind.ALAC,
            primaryLabel = "ALAC",
            secondaryLabel = cdSpec,
            contentDescription = "ALAC lossless audio",
        )
        LocalCodec.WAV -> AudioCodecBadgeSpec(
            kind = AudioCodecBadgeKind.WAV,
            primaryLabel = "WAV",
            secondaryLabel = cdSpec,
            contentDescription = "Uncompressed WAV PCM audio",
        )
        LocalCodec.OPUS -> AudioCodecBadgeSpec(
            kind = AudioCodecBadgeKind.OPUS,
            primaryLabel = "OPUS",
            secondaryLabel = bitrateTag,
            contentDescription = "Opus audio",
        )
        LocalCodec.AAC -> AudioCodecBadgeSpec(
            kind = AudioCodecBadgeKind.AAC,
            primaryLabel = "AAC",
            secondaryLabel = bitrateTag,
            contentDescription = "AAC audio",
        )
        LocalCodec.MP3 -> AudioCodecBadgeSpec(
            kind = AudioCodecBadgeKind.MP3,
            primaryLabel = "MP3",
            secondaryLabel = bitrateTag,
            contentDescription = "MP3 audio",
        )
        LocalCodec.OGG -> AudioCodecBadgeSpec(
            kind = AudioCodecBadgeKind.OGG,
            primaryLabel = "OGG",
            secondaryLabel = bitrateTag,
            contentDescription = "Ogg Vorbis audio",
        )
        LocalCodec.DSF, LocalCodec.DFF -> AudioCodecBadgeSpec(
            kind = AudioCodecBadgeKind.DSD,
            primaryLabel = "DSD",
            secondaryLabel = "64",
            contentDescription = "Direct Stream Digital DSD64 audio",
        )
    }
}

/**
 * Detailed breakdown dialog for Dazzer Points, reachable both by tapping the
 * Dazzer Points circle/pill badge and from the player Audio Info sheet.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DazzerPointsBreakdownDialog(
    track: LibraryTrack?,
    result: app.dazzit.player.core.DazzerPointsResult,
    onDismiss: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    remember(context) { app.dazzit.player.core.DazzerPointsState.ensureLoaded(context) }
    val activeMode by app.dazzit.player.core.DazzerPointsState.displayMode.collectAsState()
    val accent = when {
        result.score >= 90 -> Color(0xFFF5C542)
        result.score >= 76 -> MaterialTheme.colorScheme.primary
        else -> Color(0xFF94A3B8)
    }
    app.dazzit.player.ui.hig.HigSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("dazzer_points_breakdown_dialog"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                androidx.compose.material3.Surface(
                    shape = CircleShape,
                    color = accent.copy(alpha = 0.16f),
                    border = androidx.compose.foundation.BorderStroke(1.5.dp, accent.copy(alpha = 0.8f)),
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = result.grade,
                            color = accent,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
                Column {
                    Text(
                        text = "${result.score} Dazzer Points",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    )
                    Text(
                        text = track?.title?.ifBlank { "Untitled" } ?: result.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = result.summary,
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            DazzerScoreBar("Source Fidelity", result.sourceScore, result.sourceMax, accent)
            DazzerScoreBar("Sample Rate & Bit Depth", result.headroomScore, result.headroomMax, accent)
            DazzerScoreBar("Waveform Dynamics", result.dynamicsScore, result.dynamicsMax, accent)
            if (result.clippingPenalty > 0) {
                Text(
                    text = "Clipping penalty: −${result.clippingPenalty} pts",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            val techLine = buildString {
                append(if (result.isLossless) "Lossless" else "Lossy")
                if (result.codecLabel.isNotBlank()) append(" (${result.codecLabel})")
                result.bitrateKbps?.let { append(", ${it} kbps") }
                result.dynamicRangeDb?.takeIf { it > 0f }?.let {
                    append(", DR${String.format(Locale.US, "%.1f", it)} dB")
                }
            }
            Text(
                text = techLine,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (result.masteringNotes.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Mastering & Quality Notes",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    result.masteringNotes.forEach { note ->
                        Text(
                            text = note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Badge Display",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    app.dazzit.player.core.DazzerPointsDisplayMode.entries.forEach { mode ->
                        val selected = mode == activeMode
                        androidx.compose.material3.Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            border = if (selected) {
                                androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                null
                            },
                            modifier = Modifier.clickable {
                                app.dazzit.player.core.DazzerPointsState.setDisplayMode(mode, context)
                            },
                        ) {
                            Text(
                                text = mode.title,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
            app.dazzit.player.ui.hig.HigButton(
                text = "Close",
                onClick = onDismiss,
                style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun DazzerScoreBar(
    label: String,
    score: Int,
    maxScore: Int,
    accent: Color,
) {
    val fraction = if (maxScore > 0) (score.toFloat() / maxScore.toFloat()).coerceIn(0f, 1f) else 0f
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "$score of $maxScore",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(accent),
            )
        }
    }
}

private fun LibraryTrack.canReadMqaTags() =
    codec == LocalCodec.FLAC && videoId.isNullOrBlank() && !isReferenceTone && !ServerLinks.isServerTrack(id)

/** Only the displayed song needs a tag read, including songs indexed before MQA support. */
@Composable
private fun rememberMqaSource(track: LibraryTrack?): MqaSource? {
    if (track == null || !track.canReadMqaTags()) return null
    val uri = track.uri ?: return null
    if (uri.scheme != "content" && uri.scheme != "file") return null
    val resolver = androidx.compose.ui.platform.LocalContext.current.contentResolver
    // Clear the old result immediately on a track change, even if the next read fails.
    var source by remember(track.id, uri) { mutableStateOf<MqaSource?>(null) }
    LaunchedEffect(track.id, uri) {
        source = withContext(Dispatchers.IO) {
            runCatching {
                resolver.openFileDescriptor(uri, "r")?.use { inspectMusic(it.fd)?.mqa }
            }.getOrNull()
        }
    }
    return source
}

/**
 * Renders [FidelityStatusPill] stacked cleanly above the optional authentic [AudioCodecLogoBadge].
 */
@Composable
fun FidelityStatusWithCodecBadge(
    status: OutputStatus,
    track: LibraryTrack?,
    showCodecBadge: Boolean,
    modifier: Modifier = Modifier,
    horizontalAlignment: Alignment.Horizontal = Alignment.End,
    playCount: Int? = null,
    onClick: (() -> Unit)? = null,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    remember(context) { app.dazzit.player.core.DazzerPointsState.ensureLoaded(context) }
    val motion = LocalDazzitMotion.current
    val mqa = if (showCodecBadge) rememberMqaSource(track) else null
    val spec = remember(track, mqa) { resolveAudioCodecBadge(track, mqa) }
    Column(
        modifier = modifier,
        horizontalAlignment = horizontalAlignment,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        // 1. Fidelity badge (top)
        FidelityStatusPill(
            status = status,
            onClick = onClick,
        )
        // 2. Codec badge (below fidelity)
        AnimatedVisibility(
            visible = showCodecBadge && spec != null,
            enter = fadeIn(motion.tweenSpec(220)) + expandVertically(motion.tweenSpec(220)),
            exit = fadeOut(motion.tweenSpec(160)) + shrinkVertically(motion.tweenSpec(180)),
        ) {
            spec?.let { resolved ->
                AudioCodecLogoBadge(
                    spec = resolved,
                    onClick = onClick,
                )
            }
        }
        // 3. Dazzer Points badge + Play Count pill side by side (below codec)
        val dazzerMode by app.dazzit.player.core.DazzerPointsState.displayMode.collectAsState()
        val showPlayCountPill by app.dazzit.player.core.DazzerPointsState.showPlayCountPill.collectAsState()
        val dazzerResult = remember(track?.id, track?.codec, track?.format, track?.bitrateKbps) {
            app.dazzit.player.core.DazzerPointsEngine.scoreTrack(track)
        }
        val showDazzer = dazzerMode != app.dazzit.player.core.DazzerPointsDisplayMode.OFF && dazzerResult != null
        val showPlays = showPlayCountPill && playCount != null
        if (showDazzer || showPlays) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showDazzer && dazzerResult != null) {
                    var showDazzerBreakdown by remember { mutableStateOf(false) }
                    val badgeAccent = when {
                        dazzerResult.score >= 90 -> Color(0xFFF5C542)
                        dazzerResult.score >= 76 -> Color(0xFF38BDF8)
                        else -> Color(0xFF94A3B8)
                    }
                    val isCircle = dazzerMode == app.dazzit.player.core.DazzerPointsDisplayMode.NUMBER_ONLY ||
                        dazzerMode == app.dazzit.player.core.DazzerPointsDisplayMode.GRADE_ONLY
                    androidx.compose.material3.Surface(
                        shape = CircleShape,
                        color = Color(0xFF0E131B).copy(alpha = 0.78f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, badgeAccent.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .then(if (isCircle) Modifier.size(30.dp) else Modifier)
                            .clickable { showDazzerBreakdown = true }
                            .testTag("dazzer_points_badge"),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(
                                horizontal = if (isCircle) 0.dp else 9.dp,
                                vertical = if (isCircle) 0.dp else 3.dp,
                            ),
                        ) {
                            Text(
                                text = when (dazzerMode) {
                                    app.dazzit.player.core.DazzerPointsDisplayMode.NUMBER_ONLY -> "${dazzerResult.score}"
                                    app.dazzit.player.core.DazzerPointsDisplayMode.GRADE_ONLY -> dazzerResult.grade
                                    else -> "${dazzerResult.grade} ${dazzerResult.score}"
                                },
                                color = badgeAccent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                    if (showDazzerBreakdown) {
                        DazzerPointsBreakdownDialog(
                            track = track,
                            result = dazzerResult,
                            onDismiss = { showDazzerBreakdown = false },
                        )
                    }
                }
                if (showPlays && playCount != null) {
                    androidx.compose.material3.Surface(
                        shape = CircleShape,
                        color = Color(0xFF0E131B).copy(alpha = 0.78f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                        modifier = Modifier.testTag("library_play_count_pill"),
                    ) {
                        Text(
                            text = "▶ $playCount",
                            color = Color.White.copy(alpha = 0.92f),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
        PidazzingStatusPill()
    }
}

/**
 * Authentic stylized vector emblem for Hi-Res Gold, DSD, MQA, FLAC, ALAC, WAV, and lossy codecs.
 */
@Composable
fun AudioCodecLogoBadge(
    spec: AudioCodecBadgeSpec,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val clickMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    val baseMod = modifier
        .semantics(mergeDescendants = true) { contentDescription = spec.contentDescription }
        .testTag("audio_codec_badge_${spec.kind.name.lowercase(Locale.US)}")

    when (spec.kind) {
        AudioCodecBadgeKind.HI_RES_GOLD -> HiResGoldBadge(spec = spec, modifier = baseMod.then(clickMod))
        AudioCodecBadgeKind.DSD -> DsdEmblemBadge(spec = spec, modifier = baseMod.then(clickMod))
        AudioCodecBadgeKind.MQA -> MqaSourceBadge(spec = spec, modifier = baseMod.then(clickMod))
        AudioCodecBadgeKind.FLAC,
        AudioCodecBadgeKind.ALAC,
        AudioCodecBadgeKind.WAV,
        -> LosslessAudiophileBadge(spec = spec, modifier = baseMod.then(clickMod))
        AudioCodecBadgeKind.OPUS,
        AudioCodecBadgeKind.AAC,
        AudioCodecBadgeKind.MP3,
        AudioCodecBadgeKind.OGG,
        -> LossyHairlineBadge(spec = spec, modifier = baseMod.then(clickMod))
    }
}

/**
 * Converts compact legacy secondary labels ("16/44.1k", "96k") and full labels
 * ("24-bit · 96 kHz") into clean display segments with tabular numerals.
 */
internal fun normalizeCodecDetailSegments(raw: String?): List<String> {
    val detail = raw?.trim().orEmpty()
    if (detail.isEmpty()) return emptyList()
    val slashRate = Regex("""^(\d+)\s*/\s*(\d+(?:\.\d+)?)\s*k$""").matchEntire(detail)
    val normalized = when {
        slashRate != null -> "${slashRate.groupValues[1]}-bit, ${slashRate.groupValues[2]} kHz"
        else -> {
            val rateOnly = Regex("""^(\d+(?:\.\d+)?)\s*k$""").matchEntire(detail)
            if (rateOnly != null) "${rateOnly.groupValues[1]} kHz" else detail
        }
    }
    return normalized.split(',', '·').map { it.trim() }.filter { it.isNotEmpty() }
}

internal fun readableBadgeAccent(color: Color, minLuminance: Float = 0.45f): Color {
    val lum = color.luminance()
    if (lum >= minLuminance) return color
    val t = ((minLuminance - lum) / (1f - lum).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
    return lerp(color, Color.White, t)
}

@Composable
private fun CodecDetailText(
    detail: String?,
    textColor: Color,
    dotColor: Color,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 9.5.sp,
    fontWeight: FontWeight = FontWeight.SemiBold,
) {
    val segments = remember(detail) { normalizeCodecDetailSegments(detail) }
    if (segments.isEmpty()) return
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(2.5.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        segments.forEachIndexed { index, segment ->
            if (index > 0) {
                Box(
                    modifier = Modifier
                        .size(2.5.dp)
                        .clip(CircleShape)
                        .background(dotColor.copy(alpha = 0.72f)),
                )
            }
            Text(
                text = segment,
                style = MonoSmStyle.copy(
                    fontSize = fontSize,
                    lineHeight = fontSize * 1.25f,
                    fontWeight = fontWeight,
                    letterSpacing = 0.2.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = textColor,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun HiResGoldBadge(
    spec: AudioCodecBadgeSpec,
    modifier: Modifier = Modifier,
) {
    val goldLight = Color(0xFFF6DC8C)
    val goldMid = Color(0xFFD9AE4A)
    val goldDeep = Color(0xFFA9791E)
    val obsidian = Color(0xFF0C0A06)
    val shape = RoundedCornerShape(6.dp)

    Row(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF16120A), Color(0xFF090806))))
            .border(1.dp, goldMid.copy(alpha = 0.9f), shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .background(Brush.verticalGradient(listOf(goldLight, goldMid, goldDeep)))
                .padding(horizontal = 7.dp, vertical = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "Hi-Res",
                color = obsidian,
                fontSize = 10.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = (-0.25).sp,
            )
            Text(
                text = "AUDIO",
                color = obsidian.copy(alpha = 0.88f),
                fontSize = 6.5.sp,
                lineHeight = 7.5.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.25.sp,
            )
        }
        CodecDetailText(
            detail = spec.secondaryLabel,
            textColor = goldLight,
            dotColor = goldMid,
            modifier = Modifier.padding(horizontal = 7.dp),
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun DsdEmblemBadge(
    spec: AudioCodecBadgeSpec,
    modifier: Modifier = Modifier,
) {
    val cobaltDark = Color(0xFF07101E)
    val cobaltMid = Color(0xFF14325A)
    val cobaltEdge = Color(0xFF2D578C)
    val silverBright = Color(0xFFF2F7FD)
    val tierInk = Color(0xFFA6D9FF)
    val shape = RoundedCornerShape(6.dp)

    Row(
        modifier = modifier
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(cobaltDark, cobaltMid)))
            .border(1.dp, cobaltEdge, shape)
            .padding(start = 7.dp, end = 6.dp, top = 3.5.dp, bottom = 3.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Canvas(modifier = Modifier.size(width = 14.dp, height = 10.dp)) {
            val w = size.width
            val h = size.height
            val path = Path().apply {
                moveTo(0f, h * 0.5f)
                cubicTo(w * 0.25f, 0f, w * 0.35f, h, w * 0.55f, h * 0.5f)
                cubicTo(w * 0.72f, 0f, w * 0.85f, h * 0.9f, w, h * 0.45f)
            }
            drawPath(
                path = path,
                color = silverBright,
                style = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round),
            )
        }
        Text(
            text = spec.primaryLabel,
            color = silverBright,
            fontSize = 10.5.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 1.1.sp,
        )
        spec.secondaryLabel?.let { mult ->
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.White.copy(alpha = 0.10f))
                    .border(1.dp, cobaltEdge, RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            ) {
                Text(
                    text = mult,
                    style = MonoSmStyle.copy(
                        fontSize = 8.5.sp,
                        lineHeight = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.3.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = tierInk,
                )
            }
        }
    }
}

@Composable
private fun MqaSourceBadge(
    spec: AudioCodecBadgeSpec,
    modifier: Modifier = Modifier,
) {
    val studioBg = Color(0xFF0A0E14)
    val studioBlue = Color(0xFF3FBDFF)
    val studioWhite = Color(0xFFF4F8FC)
    val detailInk = Color(0xFF9BD9FF)
    val shape = RoundedCornerShape(6.dp)

    Row(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF121A26), studioBg)))
            .border(1.dp, studioBlue.copy(alpha = 0.72f), shape)
            .padding(start = 7.dp, end = 8.dp, top = 3.5.dp, bottom = 3.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = spec.primaryLabel,
            color = studioWhite,
            fontSize = 10.5.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.4.sp,
        )
        spec.secondaryLabel?.let { detail ->
            Text(
                text = detail,
                color = detailInk,
                style = MonoSmStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
            )
        }
    }
}

@Composable
private fun LosslessAudiophileBadge(
    spec: AudioCodecBadgeSpec,
    modifier: Modifier = Modifier,
) {
    val accent = readableBadgeAccent(MaterialTheme.colorScheme.primary)
    val labelInk = Color(0xFFF5F8FC)
    val detailInk = Color(0xFFE2E9F2)
    val shape = RoundedCornerShape(6.dp)

    Row(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF171C24), Color(0xFF0A0D12))))
            .border(1.dp, accent.copy(alpha = 0.80f), shape)
            .padding(start = 7.dp, end = 8.dp, top = 3.5.dp, bottom = 3.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Canvas(modifier = Modifier.width(11.dp).height(10.dp)) {
            val barW = size.width / 5f
            val heights = floatArrayOf(0.45f, 0.95f, 0.65f)
            heights.forEachIndexed { idx, frac ->
                val x = barW * (idx * 2 + 0.5f)
                val barH = size.height * frac
                drawLine(
                    color = accent,
                    start = Offset(x, size.height - barH),
                    end = Offset(x, size.height),
                    strokeWidth = 1.7.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }
        Text(
            text = spec.primaryLabel,
            color = labelInk,
            fontSize = 10.5.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.1.sp,
        )
        CodecDetailText(
            detail = spec.secondaryLabel,
            textColor = detailInk,
            dotColor = accent,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun LossyHairlineBadge(
    spec: AudioCodecBadgeSpec,
    modifier: Modifier = Modifier,
) {
    val labelInk = Color(0xFFDDE4EE)
    val detailInk = Color(0xFFB9C4D1)
    val shape = RoundedCornerShape(6.dp)

    Row(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF141920), Color(0xFF0B0E13))))
            .border(1.dp, Color.White.copy(alpha = 0.26f), shape)
            .padding(start = 7.dp, end = 8.dp, top = 3.5.dp, bottom = 3.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = spec.primaryLabel,
            color = labelInk,
            fontSize = 10.sp,
            lineHeight = 11.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.0.sp,
        )
        CodecDetailText(
            detail = spec.secondaryLabel,
            textColor = detailInk,
            dotColor = Color.White.copy(alpha = 0.42f),
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
