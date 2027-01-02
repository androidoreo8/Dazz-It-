package app.dazzit.player.ui.screens

import app.dazzit.player.ui.components.spotlightAnchorBounds
import app.dazzit.player.ui.hig.cardVeil
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SwitchAccount
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import app.dazzit.player.ui.hig.HigSpacing
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.share.DazzMeHub
import app.dazzit.player.stream.HomeCardSlide
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.ui.AppUpdateState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.theme.AlbumCoverShape
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MetaPillShape
import app.dazzit.player.ui.theme.MixCardShape
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.SuseFontFamily
import app.dazzit.player.ui.theme.applePressScale
import coil.compose.AsyncImage

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RabbitHoleCard(
    track: LibraryTrack,
    badge: String,
    isAnchor: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    tag: String,
) {
    Surface(
        shape = MixCardShape,
        color = if (isAnchor) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = Modifier
            .width(146.dp)
            .border(
                width = if (isAnchor) 1.dp else 0.75.dp,
                color = if (isAnchor) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                shape = MixCardShape,
            )
            .applePressScale(0.96f)
            .clip(MixCardShape)
            .spotlightAnchorBounds(track.id)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag(tag),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .clip(AlbumCoverShape)
                    .background(MaterialTheme.colorScheme.surfaceContainer),
            ) {
                if (track.coverUrl.isNotBlank()) {
                    AsyncImage(
                        model = upgradeYouTubeArtworkUrl(track.coverUrl),
                        contentDescription = track.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    StitchTrackArtwork(
                        uri = track.uri,
                        contentDescription = track.title,
                        maxDimPx = 336,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Surface(
                shape = MetaPillShape,
                color = if (isAnchor) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Text(
                    text = badge,
                    style = MonoSmStyle,
                    color = if (isAnchor) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
            Text(
                text = track.title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.artist,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun HomeRecommendationCardPage(
    slide: HomeCardSlide,
    horizontalPadding: Dp,
    pageIndex: Int,
    pageCount: Int,
    canvasUrl: String? = null,
    canvasOpacity: Float = 0.65f,
    isPlaying: Boolean = false,
    onViewRecap: () -> Unit,
    onOpenRanking: () -> Unit = onViewRecap,
    onShareRecap: () -> Unit,
    onPlaySlide: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_rec_page_$pageIndex"),
    ) {
        val artworkFade = remember {
            Brush.verticalGradient(
                0.0f to Color.Black,
                0.46f to Color.Black.copy(alpha = 0.80f),
                0.78f to Color.Black.copy(alpha = 0.28f),
                1.0f to Color.Transparent,
            )
        }
        // Artwork progressively fades transparent toward the bottom (no sharp hard edge cutoff)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = artworkFade,
                        blendMode = BlendMode.DstIn,
                    )
                },
        ) {
            if (slide.coverUrl.isNotBlank()) {
                AsyncImage(
                    model = upgradeYouTubeArtworkUrl(slide.coverUrl),
                    contentDescription = slide.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                StitchTrackArtwork(
                    uri = slide.localCoverUri,
                    contentDescription = slide.title,
                    maxDimPx = 512,
                    fillFrame = true,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (!canvasUrl.isNullOrBlank()) {
                app.dazzit.player.ui.components.SpotifyCanvasBackdrop(
                    canvasUrl = canvasUrl,
                    isPlaying = isPlaying,
                    opacity = canvasOpacity.coerceIn(0.45f, 0.95f),
                    enabled = true,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("home_hero_canvas_overlay"),
                )
            }
        }

        val isShort = LocalDazzitAdaptive.current.isShortWindow
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomStart)
                .padding(horizontal = horizontalPadding, vertical = if (isShort) 10.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(if (isShort) 6.dp else 10.dp),
        ) {
            if (!slide.isDazzWazzIt) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.78f),
                ) {
                    Text(
                        text = slide.sourceTag.uppercase(),
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            // Title only — subtext ("0 local tracks...") intentionally removed on Dazz Wazzit!
            Text(
                text = if (slide.isDazzWazzIt) "Dazz Wazzit!" else slide.title,
                style = (if (isShort) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium).copy(
                    fontFamily = SuseFontFamily,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag(if (slide.isDazzWazzIt) "home_dazz_wazz_it_title" else "home_rec_page_title_$pageIndex"),
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (slide.isDazzWazzIt) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .applePressScale(0.92f)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onViewRecap)
                            .testTag("home_hero_view_recap_btn"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "View",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .heightIn(min = HigSpacing.minTouch)
                            .applePressScale(0.92f)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onShareRecap)
                            .testTag("home_hero_share_recap_btn"),
                    ) {
                        Text(
                            text = "Share",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.wrapContentSize().padding(horizontal = 16.dp, vertical = 9.dp),
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .heightIn(min = HigSpacing.minTouch)
                            .applePressScale(0.92f)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onOpenRanking)
                            .testTag("home_hero_ranking_btn"),
                    ) {
                        Text(
                            text = "Ranking",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.wrapContentSize().padding(horizontal = 16.dp, vertical = 9.dp),
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .applePressScale(0.92f)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onPlaySlide)
                            .testTag("home_rec_play_btn_$pageIndex"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (slide.isYouTubeRewind) "Play Rewind" else "Play Mix",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        }
                    }
                }

                Spacer(Modifier.weight(1f))

                if (pageCount > 1) {
                    Text(
                        text = "${pageIndex + 1} of $pageCount",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/**
 * Top-right Sign-In / Signed-In Account Display Picture button.
 * Morphs smoothly into a rounded Pill with a Download icon next to it when an update is available.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeAccountAndUpdateControl(
    isSignedIn: Boolean,
    avatarUrl: String?,
    accountName: String?,
    appUpdate: AppUpdateState,
    onSignInClick: () -> Unit,
    onOpenLeaderboards: () -> Unit,
    onRefreshProfile: () -> Unit,
    onSignOut: () -> Unit,
    onUpdateClick: () -> Unit,
) {
    val motion = LocalDazzitMotion.current
    var showAccountMenu by remember { mutableStateOf(false) }

    Box {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.88f),
            modifier = Modifier
                .animateContentSize(motion.microSpringSpec())
                .border(
                    width = 1.dp,
                    color = if (appUpdate.updateAvailable) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                    },
                    shape = RoundedCornerShape(999.dp),
                )
                .testTag("home_account_update_btn"),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(
                    horizontal = if (appUpdate.updateAvailable || !isSignedIn) 4.dp else 0.dp,
                ),
            ) {
                if (appUpdate.updateAvailable) {
                    Row(
                        modifier = Modifier
                            .applePressScale(0.92f)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(role = Role.Button, onClick = onUpdateClick)
                            .heightIn(min = HigSpacing.minTouch)
                            .padding(vertical = 4.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("home_app_update_download_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Update",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                }

                if (isSignedIn) {
                    Box(
                        modifier = Modifier
                            .size(HigSpacing.minTouch)
                            .applePressScale(0.92f)
                            .clip(CircleShape)
                            .combinedClickable(
                                role = Role.Button,
                                onClickLabel = "Account menu",
                                onClick = { showAccountMenu = true },
                                onLongClickLabel = "Open Dazz Me!",
                                onLongClick = { DazzMeHub.open() },
                            )
                            .testTag("home_account_avatar_btn")
                            .clearAndSetSemantics {
                                contentDescription = accountName?.takeIf { it.isNotBlank() } ?: "Signed-in account"
                            }
                            .padding(5.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        val initial = accountName?.trim()?.firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
                        Text(
                            text = initial,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        if (!avatarUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = avatarUrl,
                                contentDescription = accountName ?: "Signed-in account",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .applePressScale(0.92f)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(role = Role.Button, onClick = onSignInClick)
                            .heightIn(min = HigSpacing.minTouch)
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("home_signin_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AccountCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Sign in",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        app.dazzit.player.ui.hig.HigPopoverMenu(
            expanded = showAccountMenu,
            alignEnd = true,
            onDismissRequest = { showAccountMenu = false },
        ) {
            DazzMeMenuItem { showAccountMenu = false }
            DropdownMenuItem(
                text = { Text("Friend Leaderboards") },
                leadingIcon = { Icon(Icons.Outlined.Explore, contentDescription = null) },
                onClick = {
                    showAccountMenu = false
                    onOpenLeaderboards()
                },
            )
            DropdownMenuItem(
                text = { Text(accountName ?: "YouTube Account") },
                onClick = { showAccountMenu = false },
                enabled = false,
            )
            DropdownMenuItem(
                text = { Text("Refresh profile") },
                leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                onClick = {
                    showAccountMenu = false
                    onRefreshProfile()
                },
            )
            DropdownMenuItem(
                text = { Text("Switch account") },
                leadingIcon = { Icon(Icons.Outlined.SwitchAccount, contentDescription = null) },
                onClick = {
                    showAccountMenu = false
                    onSignInClick()
                },
            )
            DropdownMenuItem(
                text = { Text("Sign out") },
                leadingIcon = { Icon(Icons.Outlined.Logout, contentDescription = null) },
                onClick = {
                    showAccountMenu = false
                    onSignOut()
                },
            )
        }
    }
}

@Composable
internal fun DazzMeMenuItem(dismiss: () -> Unit) {
    DropdownMenuItem(
        text = { Text("Dazz Me!") },
        leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
        onClick = {
            dismiss()
            DazzMeHub.open()
        },
        modifier = Modifier.testTag("home_dazz_me"),
    )
}
