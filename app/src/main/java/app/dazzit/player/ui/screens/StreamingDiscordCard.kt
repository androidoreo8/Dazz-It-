package app.dazzit.player.ui.screens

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
import androidx.compose.material3.Slider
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


@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun DiscordRichPresenceCard(vm: DazzitViewModel) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val config = uiState.settings.discordPresenceConfig
    val status = uiState.discordStatus
    var showTokenDialog by remember { mutableStateOf(false) }
    var tokenDraft by remember { mutableStateOf("") }

    val previewTrack = uiState.activeTrack ?: remember {
        app.dazzit.player.ui.LibraryTrack(
            id = "preview_sample",
            title = "Midnight Hi-Res",
            artist = "Reference Artist",
            album = "Master Session",
            codec = LocalCodec.FLAC,
            format = AudioFormat(96_000, 24, 2),
            durationMs = 240_000L,
            bitrateKbps = 4608,
        )
    }
    val previewDetails = remember(config.detailsTemplate, previewTrack) {
        DiscordPresenceProtocol.formatTemplate(config.detailsTemplate, previewTrack)
    }
    val previewState = remember(config.stateTemplate, previewTrack) {
        DiscordPresenceProtocol.formatTemplate(config.stateTemplate, previewTrack)
    }
    val previewBadge = remember(config.largeTextTemplate, previewTrack) {
        DiscordPresenceProtocol.formatTemplate(config.largeTextTemplate, previewTrack)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .settingsRowSurface()
            .padding(16.dp)
            .testTag("settings_discord_rp_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Sync,
                    contentDescription = "Discord Rich Presence",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Discord Rich Presence",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = when {
                            status.connectionState == DiscordConnectionState.CONNECTED ->
                                "Connected${status.discordUsername?.let { " as $it" } ?: ""}, ${status.activeStatusLabel}"
                            status.hasToken ->
                                "Linked${status.discordUsername?.let { " as $it" } ?: ""}, ${status.activeStatusLabel}"
                            else -> "${status.connectionState.label}, not linked"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status.connectionState == DiscordConnectionState.CONNECTED || status.hasToken) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = config.enabled,
                    onCheckedChange = { vm.setDiscordPresenceConfig(config.copy(enabled = it)) },
                    modifier = Modifier.testTag("discord_rp_toggle"),
                )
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
                val ctx = androidx.compose.ui.platform.LocalContext.current
                OutlinedButton(
                    onClick = {
                        val appId = if (config.applicationId.isBlank() || config.applicationId == "1210000000000000000") {
                            app.dazzit.player.integrations.DiscordPresenceConfig.DEFAULT_APPLICATION_ID
                        } else {
                            config.applicationId
                        }
                        val state = app.dazzit.player.integrations.DiscordPresenceConfig.newOAuthState()
                        val url = app.dazzit.player.integrations.DiscordPresenceConfig.buildOAuth2AuthorizeUrl(appId, state)
                        val uri = android.net.Uri.parse(url)
                        val appUri = android.net.Uri.parse(
                            url.replaceFirst("https://discord.com/oauth2/authorize", "discord://action/oauth2/authorize"),
                        )
                        val discordAppIntent = android.content.Intent(android.content.Intent.ACTION_VIEW, appUri).apply {
                            setPackage("com.discord")
                            addCategory(android.content.Intent.CATEGORY_DEFAULT)
                            addCategory(android.content.Intent.CATEGORY_BROWSABLE)
                            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        val baseIntent = android.content.Intent(android.content.Intent.ACTION_VIEW, uri).apply {
                            addCategory(android.content.Intent.CATEGORY_BROWSABLE)
                            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        val opened = runCatching {
                            ctx.startActivity(discordAppIntent)
                            true
                        }.getOrDefault(false) || runCatching {
                            ctx.startActivity(baseIntent)
                            true
                        }.getOrDefault(false) || runCatching {
                            ctx.startActivity(android.content.Intent(baseIntent).setPackage("com.brave.browser"))
                            true
                        }.getOrDefault(false) || runCatching {
                            ctx.startActivity(android.content.Intent(baseIntent).setPackage("com.android.chrome"))
                            true
                        }.getOrDefault(false)
                        if (!opened) {
                            val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("Discord Sign-In URL", url))
                            android.widget.Toast.makeText(
                                ctx,
                                "No browser handled the link—sign-in URL copied to clipboard!",
                                android.widget.Toast.LENGTH_LONG,
                            ).show()
                        }
                    },
                    modifier = Modifier.testTag("discord_rp_oauth_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Key,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (status.hasToken || status.connectionState == DiscordConnectionState.CONNECTED) "Reconnect" else "Sign in with Discord")
                }
                if (status.hasToken || status.connectionState == DiscordConnectionState.CONNECTED) {
                    TextButton(
                        onClick = vm::disconnectDiscord,
                        modifier = Modifier.testTag("discord_rp_disconnect_button"),
                    ) {
                        Text("Disconnect")
                    }
                }
            }

            status.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            // Live Presence Preview
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .settingsRowSurface(nested = true)
                    .padding(12.dp)
                    .testTag("discord_rp_preview_box"),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = "LISTENING TO ${config.appName.ifBlank { "DAZZ IT!" }.uppercase()}",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = previewDetails.ifBlank { previewTrack.title },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = previewState.ifBlank { previewTrack.artist },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (config.showCodecBadge && previewBadge.isNotBlank()) {
                    Text(
                        text = previewBadge,
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            OutlinedTextField(
                value = config.appName,
                onValueChange = { vm.setDiscordPresenceConfig(config.copy(appName = it)) },
                label = { Text("Activity Name (\"Listening to ...\")") },
                placeholder = { Text("Dazz It!") },
                singleLine = true,
                supportingText = { Text("Changes the \"Listening to ${config.appName.ifBlank { "Dazz It!" }}\" header in Discord.") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("discord_rp_app_name_input"),
            )
            OutlinedTextField(
                value = config.detailsTemplate,
                onValueChange = { vm.setDiscordPresenceConfig(config.copy(detailsTemplate = it)) },
                label = { Text("Details Line Template") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("discord_rp_details_input"),
            )
            OutlinedTextField(
                value = config.stateTemplate,
                onValueChange = { vm.setDiscordPresenceConfig(config.copy(stateTemplate = it)) },
                label = { Text("State Line Template") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("discord_rp_state_input"),
            )
            OutlinedTextField(
                value = config.largeTextTemplate,
                onValueChange = { vm.setDiscordPresenceConfig(config.copy(largeTextTemplate = it)) },
                label = { Text("Cover hover text") },
                supportingText = { Text("Tokens: {title} {artist} {album} {codec} {sampleRate} {bitDepth}") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("discord_rp_badge_input"),
            )

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Show Track Timestamps", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = config.showTimestamps,
                    onCheckedChange = { vm.setDiscordPresenceConfig(config.copy(showTimestamps = it)) },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Show sound quality", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = config.showCodecBadge,
                    onCheckedChange = { vm.setDiscordPresenceConfig(config.copy(showCodecBadge = it)) },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Clear Activity When Paused", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = config.clearActivityOnPause,
                    onCheckedChange = { vm.setDiscordPresenceConfig(config.copy(clearActivityOnPause = it)) },
                )
            }

            val statusShortLabels = listOf("On", "Idle", "DND", "Invis", "Keep")
            Text("Auto-Status While Playing", style = MaterialTheme.typography.labelLarge)
            app.dazzit.player.ui.hig.HigSegmentedControl(
                options = statusShortLabels,
                selectedIndex = DiscordOnlineStatus.entries.indexOf(config.playingStatus).coerceAtLeast(0),
                onSelect = { idx ->
                    DiscordOnlineStatus.entries.getOrNull(idx)?.let { st ->
                        vm.setDiscordPresenceConfig(config.copy(playingStatus = st))
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("discord_playing_status_segmented"),
            )

            Text("Status while paused", style = MaterialTheme.typography.labelLarge)
            app.dazzit.player.ui.hig.HigSegmentedControl(
                options = statusShortLabels,
                selectedIndex = DiscordOnlineStatus.entries.indexOf(config.pausedStatus).coerceAtLeast(0),
                onSelect = { idx ->
                    DiscordOnlineStatus.entries.getOrNull(idx)?.let { st ->
                        vm.setDiscordPresenceConfig(config.copy(pausedStatus = st))
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("discord_paused_status_segmented"),
            )
    }

    if (showTokenDialog) {
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { showTokenDialog = false },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Discord Gateway Token", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Stored hardware-encrypted on this device and used only for Discord Gateway v10 presence updates.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = tokenDraft,
                    onValueChange = { tokenDraft = it },
                    label = { Text("Gateway Token") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("discord_token_dialog_input"),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Cancel",
                        onClick = { showTokenDialog = false },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                        modifier = Modifier.weight(1f),
                    )
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Save",
                        onClick = {
                            vm.setDiscordGatewayToken(tokenDraft)
                            showTokenDialog = false
                        },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
