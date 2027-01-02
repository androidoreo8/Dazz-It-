package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.ui.components.navMorphElement

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SwitchAccount
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dazzit.player.R
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.AddonSourceEntry
import app.dazzit.player.data.AddonSourceKind
import app.dazzit.player.data.AddonSourcesConfig
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.formatWrappedDuration
import app.dazzit.player.integrations.DiscordConnectionState
import app.dazzit.player.integrations.DiscordOnlineStatus
import app.dazzit.player.integrations.DiscordPresenceProtocol
import app.dazzit.player.integrations.ScrobbleServiceType
import app.dazzit.player.hardware.AddonSourceManager
import app.dazzit.player.stream.CacheMode
import app.dazzit.player.stream.HomeCardSlide
import app.dazzit.player.stream.HomeRecommendationPage
import app.dazzit.player.stream.InnerTubeSessionExpiredException
import app.dazzit.player.stream.MAX_STREAM_BUFFER_SECONDS
import app.dazzit.player.stream.MIN_STREAM_BUFFER_SECONDS
import app.dazzit.player.stream.MuzoConnect
import app.dazzit.player.stream.RecommendationEngine
import app.dazzit.player.stream.Resolver
import app.dazzit.player.stream.StreamSettings
import app.dazzit.player.stream.catalogue
import app.dazzit.player.stream.fetchYouTubeHomeShelves
import app.dazzit.player.stream.fetchYouTubeRewind
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.ui.AppUpdateState
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.BatchSelectionCheckBadge
import app.dazzit.player.ui.components.BatchTrackSelectionState
import app.dazzit.player.ui.components.QuestLoadingIndicator
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.spotlightAnchorBounds
import app.dazzit.player.ui.components.dragSlideBatchSelection
import app.dazzit.player.ui.components.rememberBatchTrackSelectionState
import app.dazzit.player.ui.theme.AlbumCoverShape
import app.dazzit.player.ui.theme.EditorialDisplayFontFamily
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MetaPillShape
import app.dazzit.player.ui.theme.MixCardShape
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.SuseFontFamily
import app.dazzit.player.ui.theme.applePressScale
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt


@Composable
internal fun MuzoConnectCard(muzo: MuzoConnect) {
    val activity = LocalActivity.current as? ComponentActivity
    val session = muzo.session
    val error = muzo.error
    val busy = muzo.busy
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .settingsRowSurface(nested = true)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Link,
                    contentDescription = "Muzo Connect",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text("Muzo Connect", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (session != null) {
                            "Connected as ${session.user}"
                        } else {
                            "data.kouzu.in"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (session?.isNewUser == true) {
                    AssistChip(
                        onClick = {},
                        label = { Text("New account") },
                    )
                }
            }
            if (session != null) {
                Text(
                    text = "Key stored securely",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(
                    text = "Link via browser",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!error.isNullOrBlank()) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (busy) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuestLoadingIndicator(
                        modifier = Modifier
                            .size(24.dp)
                            .testTag("muzo_loading_indicator"),
                        contentDescription = "Connecting to Muzo",
                    )
                    Text(
                        text = "Waiting for Muzo authorization…",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (session == null) {
                    Button(
                        onClick = { activity?.let { muzo.startConnect(it) } },
                        enabled = !busy,
                        modifier = Modifier.testTag("muzo_connect_button"),
                    ) {
                        Text(if (busy) "Connecting…" else "Connect Muzo")
                    }
                } else {
                    OutlinedButton(
                        onClick = { muzo.disconnect() },
                        modifier = Modifier.testTag("muzo_disconnect_button"),
                    ) {
                        Text("Disconnect")
                    }
                }
            }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun SpotifyConnectCard(
    vm: DazzitViewModel,
    onOpenSpotifyLogin: () -> Unit,
) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val settings = uiState.settings
    val spotify = vm.spotify
    val isSignedIn = spotify.isSignedIn
    val isSyncing = spotify.isSyncing
    val error = spotify.error
    val playlistsCount = uiState.spotifyPlaylists.size
    val trackCount = remember(uiState.spotifyPlaylists) {
        uiState.spotifyPlaylists.sumOf { it.tracks.size }
    }
    var showPasteSpDcDialog by remember { mutableStateOf(false) }
    var spDcDraft by remember { mutableStateOf("") }
    var spDcValidationError by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .settingsRowSurface()
            .padding(16.dp)
            .searchTarget("spotify_streaming_card").testTag("spotify_streaming_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.MusicNote,
                    contentDescription = "Spotify",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Spotify Integration",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Unofficial, may break",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.testTag("spotify_unofficial_label"),
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = settings.spotifyUnofficialEnabled,
                    onCheckedChange = vm::setSpotifyUnofficialEnabled,
                    modifier = Modifier.testTag("spotify_unofficial_master_toggle"),
                )
            }

            if (!settings.spotifyUnofficialEnabled) {
                Text(
                    text = "Off by default. When disabled, no Spotify sessions, playlist sync, or Canvas lookups run.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("spotify_disabled_notice"),
                )
            } else {
                Text(
                    text = if (isSignedIn) {
                        val name = spotify.displayName?.takeIf { it.isNotBlank() } ?: "Spotify Account"
                        val plan = spotify.product?.takeIf { it.isNotBlank() }?.replaceFirstChar { it.uppercase() }
                        if (plan != null) "Connected as $name ($plan)" else "Connected as $name"
                    } else {
                        "sp_dc + client-token"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

            if (isSignedIn) {
                Text(
                    text = if (playlistsCount > 0) {
                        "$playlistsCount playlists, $trackCount tracks, ${spotify.canvasCacheCount} Canvases"
                    } else {
                        "Tap Sync Playlists to import"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = "Playlists, Liked Songs & Canvas backdrops",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!error.isNullOrBlank()) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("spotify_error_text"),
                )
            }

            if (isSyncing) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuestLoadingIndicator(
                        modifier = Modifier
                            .size(24.dp)
                            .testTag("spotify_sync_loading_indicator"),
                        contentDescription = "Syncing Spotify playlists",
                    )
                    Text(
                        text = "Syncing playlists via Pathfinder GraphQL…",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Text(
                text = "Official OAuth2 mode: redirect URI is ${app.dazzit.player.integrations.DiscordPresenceConfig.OAUTH2_REDIRECT_URI} (App ID: ${app.dazzit.player.integrations.DiscordPresenceConfig.DEFAULT_APPLICATION_ID}).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!isSignedIn) {
                    Button(
                        onClick = onOpenSpotifyLogin,
                        modifier = Modifier.testTag("spotify_webview_login_button"),
                    ) {
                        Text("Sign in")
                    }
                    OutlinedButton(
                        onClick = {
                            spDcDraft = ""
                            spDcValidationError = null
                            showPasteSpDcDialog = true
                        },
                        modifier = Modifier.testTag("spotify_paste_cookie_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Key,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Paste sp_dc")
                    }
                } else {
                    Button(
                        onClick = { vm.syncSpotifyAccount(silent = false) },
                        enabled = !isSyncing,
                        modifier = Modifier.testTag("spotify_sync_playlists_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (isSyncing) "Syncing…" else "Import")
                    }
                    OutlinedButton(
                        onClick = { vm.exportPlaylistsToSpotify(silent = false) },
                        enabled = !isSyncing,
                        modifier = Modifier.testTag("spotify_export_playlists_button"),
                    ) {
                        Text("Export")
                    }
                    OutlinedButton(
                        onClick = { vm.signOutSpotify() },
                        modifier = Modifier.testTag("spotify_disconnect_button"),
                    ) {
                        Text("Disconnect")
                    }
                }
            }

            uiState.lastSpotifySyncSummary?.let { summary ->
                Text(
                    text = summary,
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("spotify_sync_last_summary"),
                )
            }

            HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Auto-Sync Playlists (Import & Export)", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Automatically import & export Spotify playlists on launch (default off)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = settings.spotifyAutoSyncPlaylists,
                    onCheckedChange = vm::setSpotifyAutoSyncPlaylists,
                    modifier = Modifier.testTag("spotify_auto_sync_toggle"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Spotify Canvas", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Loop vertical Canvas videos via canvaz-cache in Player UIs",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = settings.spotifyCanvasEnabled,
                    onCheckedChange = vm::setSpotifyCanvasEnabled,
                    modifier = Modifier.testTag("spotify_canvas_toggle"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Match Canvas for All Tracks", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Look up Spotify Canvas for local & YouTube tracks by title and artist",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = settings.spotifyCanvasMatchAllTracks,
                    onCheckedChange = vm::setSpotifyCanvasMatchAllTracks,
                    enabled = settings.spotifyCanvasEnabled,
                    modifier = Modifier.testTag("spotify_canvas_match_all_toggle"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Canvas on Now Playing Poster", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Show looping Canvas motion artwork directly on the Now Playing poster card (default off)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = settings.canvasOnNowPlayingPoster,
                    onCheckedChange = vm::setCanvasOnNowPlayingPoster,
                    modifier = Modifier.testTag("canvas_now_playing_poster_toggle"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Canvas on Homepage Hero", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Play looping Canvas motion artwork behind the Home hero card (default off)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = settings.canvasOnHomeHero,
                    onCheckedChange = vm::setCanvasOnHomeHero,
                    modifier = Modifier.testTag("canvas_home_hero_toggle"),
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Canvas Backdrop Opacity", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "${(settings.spotifyCanvasOpacity * 100f).roundToInt()}%",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                HigSlider(
                    value = settings.spotifyCanvasOpacity.coerceIn(0.10f, 0.90f),
                    onValueChange = vm::setSpotifyCanvasOpacity,
                    valueRange = 0.10f..0.90f,
                    enabled = settings.spotifyCanvasEnabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("spotify_canvas_opacity_slider"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Synced playlists appear under Library → Playlists",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = vm::clearSpotifyCanvasCache,
                    modifier = Modifier.testTag("spotify_clear_canvas_cache_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Clear Canvas Cache")
                }
            }
            }
    }

    if (showPasteSpDcDialog && settings.spotifyUnofficialEnabled) {
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { showPasteSpDcDialog = false },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Connect Spotify with sp_dc", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Paste your Spotify sp_dc cookie value (or full Cookie header from open.spotify.com). It is stored locally with AES-256 encryption.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = spDcDraft,
                    onValueChange = {
                        spDcDraft = it
                        spDcValidationError = null
                    },
                    label = { Text("sp_dc cookie") },
                    placeholder = { Text("sp_dc=AQ...") },
                    singleLine = true,
                    isError = spDcValidationError != null,
                    supportingText = spDcValidationError?.let { msg ->
                        { Text(msg, color = MaterialTheme.colorScheme.error) }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("spotify_sp_dc_input"),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Cancel",
                        onClick = { showPasteSpDcDialog = false },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("spotify_sp_dc_cancel_button"),
                    )
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Connect",
                        onClick = {
                            val ok = vm.completeSpotifySignIn(spDcDraft)
                            if (ok) {
                                showPasteSpDcDialog = false
                            } else {
                                spDcValidationError = spotify.error ?: "Invalid sp_dc cookie"
                            }
                        },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("spotify_sp_dc_confirm_button"),
                    )
                }
            }
        }
    }
}
