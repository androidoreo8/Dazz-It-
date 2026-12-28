package app.dazzit.player.ui.components

import app.dazzit.player.ui.hig.cardVeil
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.DetailSortOption
import app.dazzit.player.ui.LibraryTrack
import kotlin.math.sin

/**
 * Subtle 3-bar animated equalizer overlay rendered inside the currently playing track's
 * thumbnail/mini-artwork on Home, Album, and Artist pages. Settles gently when paused.
 */
@Composable
fun AnimatedPlayingThumbnailOverlay(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    barColor: Color = Color.White,
    scrimAlpha: Float = 0.46f,
) {
    val phase = if (isPlaying && !LocalDeepPerformanceMode.current) {
        val transition = rememberInfiniteTransition(label = "playing_thumb_eq")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = (Math.PI * 2.0).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1050, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "playing_thumb_phase",
        )
        value
    } else {
        0f
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = scrimAlpha))
            .testTag(if (isPlaying) "playing_thumb_eq_active" else "playing_thumb_eq_paused"),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.5.dp),
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.height(14.dp),
        ) {
            repeat(3) { idx ->
                val fraction = if (isPlaying) {
                    val offset = idx * 1.45f
                    (0.32f + 0.68f * ((sin(phase + offset) + 1f) * 0.5f)).coerceIn(0.24f, 1f)
                } else {
                    when (idx) {
                        0 -> 0.28f
                        1 -> 0.42f
                        else -> 0.24f
                    }
                }
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height((14f * fraction).dp)
                        .clip(RoundedCornerShape(1.5.dp))
                        .background(barColor),
                )
            }
        }
    }
}

/**
 * Compact horizontal sort pill selector bar used on Album Detail, Artist Detail,
 * and Search Results screens. Enforces 48.dp touch targets on every interactive chip.
 */
@Composable
fun DetailSortBar(
    selected: DetailSortOption,
    ascending: Boolean,
    onSelect: (DetailSortOption) -> Unit,
    onToggleOrder: () -> Unit,
    modifier: Modifier = Modifier,
    options: List<DetailSortOption> = DetailSortOption.entries,
    showRelevanceOption: Boolean = true,
) {
    val visibleOptions = if (showRelevanceOption) options else options.filterNot { it == DetailSortOption.RELEVANCE }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("detail_sort_bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .clip(CircleShape)
                .clickable(onClick = onToggleOrder)
                .testTag("detail_sort_order_toggle"),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (ascending) Icons.Outlined.ArrowUpward else Icons.Outlined.ArrowDownward,
                    contentDescription = if (ascending) "Ascending order" else "Descending order",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(visibleOptions, key = { it.name }) { option ->
                val isSelected = option == selected
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clickable {
                            if (isSelected) onToggleOrder() else onSelect(option)
                        }
                        .testTag("detail_sort_chip_${option.name.lowercase()}"),
                    contentAlignment = Alignment.Center,
                ) {
                    val containerColor = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.72f)
                    }
                    val contentColor = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(containerColor)
                            .border(
                                width = 1.dp,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                                },
                                shape = CircleShape,
                            )
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = option.title,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = contentColor,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

private val YearRegex = Regex("""\b(19\d{2}|20\d{2})\b""")

/**
 * Extracts a best-effort release year from album/title metadata when no dedicated year column is populated.
 */
fun inferTrackYear(track: LibraryTrack): Int {
    val fromAlbum = YearRegex.find(track.album)?.value?.toIntOrNull()
    if (fromAlbum != null) return fromAlbum
    return YearRegex.find(track.title)?.value?.toIntOrNull() ?: 0
}

/**
 * Pure, deterministic track sorter shared by Album Detail, Artist Detail, and Search Results.
 * [DetailSortOption.PLAY_COUNT] uses silent [playCountsById] data without surfacing any visible counts.
 */
fun sortLibraryTracks(
    tracks: List<LibraryTrack>,
    option: DetailSortOption,
    ascending: Boolean,
    playCountsById: Map<String, Int> = emptyMap(),
    query: String = "",
): List<LibraryTrack> {
    if (tracks.size <= 1) return tracks
    val trimmedQuery = query.trim().lowercase()
    val originalIndex = tracks.withIndex().associate { it.value.id to it.index }

    val comparator: Comparator<LibraryTrack> = when (option) {
        DetailSortOption.ALPHABET -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }
        DetailSortOption.DATE_ADDED -> compareBy<LibraryTrack> { it.addedAtMs }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
        DetailSortOption.YEAR -> compareBy<LibraryTrack> {
            app.dazzit.player.core.ReleaseDateSort.parseSortKey(it.releaseDate) ?: (inferTrackYear(it) * 10_000)
        }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.album }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
        DetailSortOption.PLAY_COUNT -> compareBy<LibraryTrack> {
            playCountsById[it.id] ?: (it.videoId?.let { vid -> playCountsById[vid] } ?: 0)
        }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
        DetailSortOption.RELEVANCE -> compareBy<LibraryTrack> { track ->
            if (trimmedQuery.isBlank()) {
                originalIndex[track.id] ?: Int.MAX_VALUE
            } else {
                val t = track.title.lowercase()
                val a = track.artist.lowercase()
                val al = track.album.lowercase()
                val score = when {
                    t == trimmedQuery -> 0
                    t.startsWith(trimmedQuery) -> 1
                    t.contains(trimmedQuery) -> 2
                    a == trimmedQuery -> 3
                    a.startsWith(trimmedQuery) -> 4
                    a.contains(trimmedQuery) -> 5
                    al.contains(trimmedQuery) -> 6
                    else -> 7
                }
                score * 10_000 + (originalIndex[track.id] ?: 0)
            }
        }
    }

    return if (ascending) {
        tracks.sortedWith(comparator)
    } else {
        tracks.sortedWith(comparator.reversed())
    }
}
