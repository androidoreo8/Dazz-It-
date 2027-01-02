package app.dazzit.player.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressFeedback
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors

/**
 * Compact 4-row horizontal paging shelf matching the reference dark OLED home design:
 * two columns peeking, crisp 48dp square thumbnails (local + coverUrl fallback), overflow menu.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun HomeCompactFourRowShelf(
    title: String,
    tracks: List<LibraryTrack>,
    horizontalPadding: Dp,
    onSelectTrack: (LibraryTrack) -> Unit,
    onMoreTrack: (LibraryTrack) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    if (tracks.isEmpty()) return
    val rowsPerColumn = 4
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = horizontalPadding)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                )
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(
                count = tracks.lastIndex / rowsPerColumn + 1,
                key = { colIdx -> "home_col_${colIdx}_${tracks[colIdx * rowsPerColumn].id}" },
                contentType = { "home_compact_column" },
            ) { colIdx ->
                val start = colIdx * rowsPerColumn
                Column(
                    modifier = Modifier.width(276.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (index in start until minOf(start + rowsPerColumn, tracks.size)) {
                        val track = tracks[index]
                        val presses = remember(track.id) { MutableInteractionSource() }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .spotlightAnchorBounds(track.id)
                                .higPressFeedback(presses, enabled = true, pressedScale = 0.985f)
                                .combinedClickable(
                                    interactionSource = presses,
                                    indication = null,
                                    onClick = { onSelectTrack(track) },
                                    onLongClickLabel = "More actions",
                                    onLongClick = { onMoreTrack(track) },
                                )
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            StitchTrackArtwork(
                                uri = track.uri,
                                contentDescription = "${track.title} artwork",
                                coverUrl = track.coverUrl,
                                maxDimPx = 144,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(6.dp)),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = track.artist.ifBlank { track.codec.name },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = { onMoreTrack(track) },
                                modifier = Modifier.size(HigSpacing.minTouch),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.MoreVert,
                                    contentDescription = "Track options",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Clean hairline Explore & Radio quick-navigation rows.
 */
@Composable
fun HomeQuickNavRows(
    horizontalPadding: Dp,
    onExploreClick: () -> Unit,
    onRadioClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val separatorColor = rememberHigColors().separator
    Column(modifier = modifier.fillMaxWidth().padding(horizontal = horizontalPadding)) {
        HorizontalDivider(thickness = higHairline(), color = separatorColor)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onExploreClick)
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(Icons.Outlined.GridView, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
            Text("Explore", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalDivider(thickness = higHairline(), color = separatorColor)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onRadioClick)
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(Icons.Outlined.Radio, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
            Text("Radio", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalDivider(thickness = higHairline(), color = separatorColor)
    }
}

private enum class HomeMoodCard(val label: String, val bg: Color, val stroke: Color, val query: String) {
    ENERGY("Energy", Color(0xFF00C244), Color(0xFFB7FF9E), "energy workout hits"),
    RELAX("Relax", Color(0xFF38B6FF), Color(0xFFE0F7FF), "chill relax ambient"),
    BLUE("Feeling Blue", Color(0xFF2842B8), Color(0xFF93C5FD), "sad acoustic indie"),
    FEEL_GOOD("Feel Good", Color(0xFFF5B700), Color(0xFFFFF3B0), "feel good upbeat pop"),
}

/**
 * Colorful original geometric line-art "Find Your Mood" horizontal shelf (zero external assets).
 */
@Composable
fun HomeFindYourMoodShelf(
    horizontalPadding: Dp,
    onSelectMood: (title: String, query: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Find Your Mood",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "Show all",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val st = remember { Stroke(width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
            HomeMoodCard.entries.forEach { mood ->
                Column(
                    modifier = Modifier
                        .width(126.dp)
                        .higPressable(onClick = { onSelectMood(mood.label, mood.query) }),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(126.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(mood.bg),
                        contentAlignment = Alignment.Center,
                    ) {
                        val moodPath = remember { Path() }
                        Canvas(modifier = Modifier.size(72.dp)) {
                            val w = size.width
                            val h = size.height
                            when (mood) {
                                HomeMoodCard.ENERGY -> {
                                    moodPath.rewind()
                                    moodPath.moveTo(w * 0.56f, h * 0.08f)
                                    moodPath.lineTo(w * 0.22f, h * 0.54f)
                                    moodPath.lineTo(w * 0.48f, h * 0.54f)
                                    moodPath.lineTo(w * 0.40f, h * 0.92f)
                                    moodPath.lineTo(w * 0.78f, h * 0.44f)
                                    moodPath.lineTo(w * 0.52f, h * 0.44f)
                                    moodPath.close()
                                    drawPath(moodPath, mood.stroke, style = st)
                                }
                                HomeMoodCard.RELAX -> {
                                    drawOval(mood.stroke, Offset(w * 0.16f, h * 0.58f), Size(w * 0.68f, h * 0.28f), style = st)
                                    drawOval(mood.stroke, Offset(w * 0.24f, h * 0.36f), Size(w * 0.52f, h * 0.22f), style = st)
                                    drawOval(mood.stroke, Offset(w * 0.32f, h * 0.18f), Size(w * 0.36f, h * 0.18f), style = st)
                                }
                                HomeMoodCard.BLUE -> {
                                    drawOval(mood.stroke, Offset(w * 0.12f, h * 0.14f), Size(w * 0.76f, h * 0.16f), style = st)
                                    drawOval(mood.stroke, Offset(w * 0.22f, h * 0.34f), Size(w * 0.56f, h * 0.14f), style = st)
                                    drawOval(mood.stroke, Offset(w * 0.32f, h * 0.52f), Size(w * 0.36f, h * 0.12f), style = st)
                                    drawOval(mood.stroke, Offset(w * 0.40f, h * 0.68f), Size(w * 0.20f, h * 0.10f), style = st)
                                }
                                HomeMoodCard.FEEL_GOOD -> {
                                    moodPath.rewind()
                                    moodPath.moveTo(w * 0.5f, h * 0.08f)
                                    moodPath.quadraticTo(w * 0.56f, h * 0.44f, w * 0.92f, h * 0.5f)
                                    moodPath.quadraticTo(w * 0.56f, h * 0.56f, w * 0.5f, h * 0.92f)
                                    moodPath.quadraticTo(w * 0.44f, h * 0.56f, w * 0.08f, h * 0.5f)
                                    moodPath.quadraticTo(w * 0.44f, h * 0.44f, w * 0.5f, h * 0.08f)
                                    moodPath.close()
                                    drawPath(moodPath, mood.stroke, style = st)
                                }
                            }
                        }
                    }
                    Text(
                        text = mood.label,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Large square editorial shelf ("From the community", "Forgotten favorites").
 */
@Composable
fun HomeSquareCardShelf(
    title: String,
    tracks: List<LibraryTrack>,
    horizontalPadding: Dp,
    onSelectTrack: (LibraryTrack) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (tracks.isEmpty()) return
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = horizontalPadding),
        )
        val shownTracks = remember(tracks) { tracks.take(12) }
        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(
                shownTracks,
                key = { "${title}_${it.id}" },
                contentType = { "home_square_card" },
            ) { track ->
                Column(
                    modifier = Modifier
                        .width(142.dp)
                        .higPressable(onClick = { onSelectTrack(track) }),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StitchTrackArtwork(
                        uri = track.uri,
                        contentDescription = "${track.title} artwork",
                        coverUrl = track.coverUrl,
                        maxDimPx = 320,
                        modifier = Modifier
                            .size(142.dp)
                            .clip(RoundedCornerShape(10.dp)),
                    )
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track.artist.ifBlank { track.codec.name },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
