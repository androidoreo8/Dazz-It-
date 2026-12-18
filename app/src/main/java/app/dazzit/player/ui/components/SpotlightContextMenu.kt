package app.dazzit.player.ui.components

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle

data class SpotlightMenuAction(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val isDestructive: Boolean = false,
    val onClick: () -> Unit,
)

data class SpotlightMenuTarget(
    val track: LibraryTrack,
    val title: String = track.title,
    val subtitle: String = track.artist,
    val badge: String? = null,
    val actions: List<SpotlightMenuAction>,
)

/**
 * Standard ordered action list for Library & Discovery track long-press spotlight menus.
 * Guarantees that **Add to Queue** is 1st and **Add to Playlist** is 2nd in Library UIs.
 */
fun buildStandardTrackSpotlightActions(
    track: LibraryTrack,
    onAddToQueue: (LibraryTrack) -> Unit,
    onAddToPlaylist: (LibraryTrack) -> Unit,
    onPlayNow: ((LibraryTrack) -> Unit)? = null,
    onPlayNext: ((LibraryTrack) -> Unit)? = null,
    onStartRadio: ((LibraryTrack) -> Unit)? = null,
    onOpenArtist: ((String) -> Unit)? = null,
    onOpenAlbum: ((String, String) -> Unit)? = null,
    onShare: ((LibraryTrack) -> Unit)? = null,
    onDownload: ((LibraryTrack) -> Unit)? = null,
    onRepairMetadata: ((LibraryTrack) -> Unit)? = null,
    onRemove: ((LibraryTrack) -> Unit)? = null,
): List<SpotlightMenuAction> = buildList {
    // 1st action (MANDATORY in Library UIs): Add to Queue
    add(
        SpotlightMenuAction(
            id = "add_to_queue",
            label = "Add to Queue",
            icon = Icons.AutoMirrored.Outlined.QueueMusic,
            onClick = { onAddToQueue(track) },
        ),
    )
    // 2nd action (MANDATORY in Library UIs): Add to Playlist
    add(
        SpotlightMenuAction(
            id = "add_to_playlist",
            label = "Add to Playlist",
            icon = Icons.AutoMirrored.Outlined.PlaylistAdd,
            onClick = { onAddToPlaylist(track) },
        ),
    )
    if (onPlayNext != null) {
        add(
            SpotlightMenuAction(
                id = "play_next",
                label = "Play Next",
                icon = Icons.AutoMirrored.Outlined.PlaylistPlay,
                onClick = { onPlayNext(track) },
            ),
        )
    }
    if (onPlayNow != null) {
        add(
            SpotlightMenuAction(
                id = "play_now",
                label = "Play Now",
                icon = Icons.Outlined.PlayArrow,
                onClick = { onPlayNow(track) },
            ),
        )
    }
    if (onStartRadio != null) {
        add(
            SpotlightMenuAction(
                id = "start_radio",
                label = "Start Radio",
                icon = Icons.Outlined.Radio,
                onClick = { onStartRadio(track) },
            ),
        )
    }
    if (onOpenArtist != null && track.artist.isNotBlank()) {
        add(
            SpotlightMenuAction(
                id = "go_to_artist",
                label = "Artist",
                icon = Icons.Outlined.Person,
                onClick = { onOpenArtist(track.artist) },
            ),
        )
    }
    if (onOpenAlbum != null && track.album.isNotBlank()) {
        add(
            SpotlightMenuAction(
                id = "go_to_album",
                label = "Album",
                icon = Icons.Outlined.Album,
                onClick = { onOpenAlbum(track.album, track.artist) },
            ),
        )
    }
    val isStreamTrack = !track.isReferenceTone && (
        !track.videoId.isNullOrBlank() ||
            track.id.startsWith("yt:") ||
            track.id.startsWith("spotify:") ||
            track.uri == null ||
            track.uri.scheme.equals("http", ignoreCase = true) ||
            track.uri.scheme.equals("https", ignoreCase = true)
        )
    if (onDownload != null && isStreamTrack) {
        add(
            SpotlightMenuAction(
                id = "download_stream",
                label = "Download (Highest Quality)",
                icon = Icons.Outlined.Download,
                onClick = { onDownload(track) },
            ),
        )
    }
    if (onShare != null) {
        add(
            SpotlightMenuAction(
                id = "share",
                label = "Share",
                icon = Icons.Outlined.Share,
                onClick = { onShare(track) },
            ),
        )
    }
    if (onRepairMetadata != null && !track.isReferenceTone) {
        add(
            SpotlightMenuAction(
                id = "repair_metadata",
                label = "Edit Tags",
                icon = Icons.Outlined.Build,
                onClick = { onRepairMetadata(track) },
            ),
        )
    }
    if (onRemove != null && !track.isReferenceTone) {
        add(
            SpotlightMenuAction(
                id = "remove",
                label = "Remove",
                icon = Icons.Outlined.DeleteOutline,
                isDestructive = true,
                onClick = { onRemove(track) },
            ),
        )
    }
}

/**
 * Apple Music-style full-screen spotlight context menu host.
 * Blurs the entire underlying screen (`Modifier.blur(20.dp)` on Android 12+ with rich scrim fallback)
 * while spotlighting the long-pressed item cleanly in sharp focus above a compact "More" action card.
 */
@Composable
fun SpotlightContextMenuHost(
    target: SpotlightMenuTarget?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val isActive = target != null
    val blurRadius by animateDpAsState(
        targetValue = if (isActive) 20.dp else 0.dp,
        animationSpec = motion.tweenSpec(220),
        label = "spotlightBgBlur",
    )

    BackHandler(enabled = isActive, onBack = onDismiss)

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (blurRadius > 0.5.dp && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Modifier.blur(blurRadius)
                    } else {
                        Modifier
                    },
                ),
            content = content,
        )

        AnimatedVisibility(
            visible = isActive,
            enter = fadeIn(motion.tweenSpec(180)),
            exit = fadeOut(motion.tweenSpec(160)),
            modifier = Modifier.fillMaxSize(),
        ) {
            val activeTarget = target ?: return@AnimatedVisibility
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.44f else 0.72f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    )
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 20.dp)
                    .testTag("spotlight_context_menu_overlay"),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 360.dp)
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Sharp, unblurred spotlight card of the long-pressed item
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        tonalElevation = 8.dp,
                        shadowElevation = 18.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                                RoundedCornerShape(18.dp),
                            )
                            .testTag("spotlight_preview_card"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            StitchTrackArtwork(
                                uri = activeTarget.track.uri,
                                contentDescription = activeTarget.title,
                                maxDimPx = 0,
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = activeTarget.title,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (activeTarget.subtitle.isNotBlank()) {
                                    Text(
                                        text = activeTarget.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (!activeTarget.badge.isNullOrBlank()) {
                                    Text(
                                        text = activeTarget.badge,
                                        style = MonoSmStyle,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    // Crisp floating Apple-style action menu
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                        tonalElevation = 10.dp,
                        shadowElevation = 20.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                RoundedCornerShape(18.dp),
                            )
                            .testTag("spotlight_actions_card"),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                        ) {
                            activeTarget.actions.forEachIndexed { idx, action ->
                                val tint = if (action.isDestructive) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 50.dp)
                                        .clickable {
                                            onDismiss()
                                            action.onClick()
                                        }
                                        .padding(horizontal = 18.dp, vertical = 12.dp)
                                        .testTag("spotlight_action_${action.id}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = action.label,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = if (idx < 2) FontWeight.SemiBold else FontWeight.Medium,
                                        ),
                                        color = tint,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(
                                        imageVector = action.icon,
                                        contentDescription = action.label,
                                        tint = if (action.isDestructive) tint else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                if (idx < activeTarget.actions.lastIndex) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f),
                                        thickness = 0.75.dp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
