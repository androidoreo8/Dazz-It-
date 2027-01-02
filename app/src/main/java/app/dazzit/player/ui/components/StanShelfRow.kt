package app.dazzit.player.ui.components

import app.dazzit.player.ui.hig.cardVeil
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.StanShelfStore
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale

/**
 * Offline Favorite Local Artists shelf rendered at the top of Library → Artists.
 * Backed by [StanShelfStore] and included in portable JSON backups.
 */
@Composable
fun StanShelfSection(
    localTracks: List<LibraryTrack>,
    onSelectArtist: (artist: String, tracks: List<LibraryTrack>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    remember(context) { StanShelfStore.ensureLoaded(context) }
    val pinned by StanShelfStore.artistsFlow.collectAsState()

    val grouped = remember(localTracks) {
        localTracks
            .filter { it.videoId == null && !it.isReferenceTone }
            .groupBy { it.artist.trim().ifBlank { "Unknown Artist" } }
    }
    if (grouped.isEmpty()) return

    val pinnedLower = remember(pinned) { pinned.map { it.lowercase(Locale.US) }.toSet() }
    val pinnedEntries = remember(grouped, pinnedLower) {
        grouped.entries.filter { it.key.lowercase(Locale.US) in pinnedLower }
            .sortedBy { it.key.lowercase(Locale.US) }
    }
    val suggestedEntries = remember(grouped, pinnedLower) {
        grouped.entries.filter { it.key.lowercase(Locale.US) !in pinnedLower }
            .sortedByDescending { it.value.size }
            .take(8)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Star,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Stan Shelf",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = if (pinnedEntries.isEmpty()) "Tap ★ to pin" else "${pinnedEntries.size} pinned",
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        val displayList = if (pinnedEntries.isNotEmpty()) pinnedEntries else suggestedEntries
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(displayList, key = { it.key }) { (artist, tracks) ->
                val isPinned = artist.lowercase(Locale.US) in pinnedLower
                val lead = tracks.firstOrNull()
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .border(
                            width = 0.75.dp,
                            color = if (isPinned) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                            shape = RoundedCornerShape(14.dp),
                        )
                        .clickable { onSelectArtist(artist, tracks) }
                        .padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        StitchTrackArtwork(
                            uri = lead?.uri,
                            coverUrl = lead?.coverUrl.orEmpty(),
                            contentDescription = "$artist artwork",
                            maxDimPx = 144,
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape),
                        )
                        Box(
                            modifier = Modifier
                                .size(HigSpacing.minTouch)
                                .clip(CircleShape)
                                .clickable(role = Role.Button) { StanShelfStore.toggle(context, artist) },
                            contentAlignment = Alignment.TopEnd,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.cardVeil(0.88f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (isPinned) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                    contentDescription = if (isPinned) "Unpin $artist" else "Pin $artist to Stan Shelf",
                                    tint = if (isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = artist,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${tracks.size} ${if (tracks.size == 1) "track" else "tracks"}",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
