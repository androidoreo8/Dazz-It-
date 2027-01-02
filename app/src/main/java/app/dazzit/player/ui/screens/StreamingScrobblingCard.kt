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


@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun ScrobblingCard(vm: DazzitViewModel) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val config = uiState.settings.scrobbleConfig
    val status = uiState.scrobbleStatus

    var activeLoginService by remember { mutableStateOf<ScrobbleServiceType?>(null) }
    var authUsername by rememberSaveable { mutableStateOf("") }
    var authPassword by rememberSaveable { mutableStateOf("") }
    var authApiKey by rememberSaveable { mutableStateOf("") }
    var authApiSecret by rememberSaveable { mutableStateOf("") }
    var listenBrainzToken by rememberSaveable { mutableStateOf("") }
    var authError by remember { mutableStateOf<String?>(null) }
    var authBusy by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .settingsRowSurface()
            .padding(16.dp)
            .testTag("settings_scrobbling_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Radio,
                    contentDescription = "Scrobbling",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Scrobbling",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Last.fm, Libre.fm & ListenBrainz",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (status.queuedCount > 0) {
                    AssistChip(
                        onClick = vm::flushScrobbleQueue,
                        label = {
                            Text(
                                text = "${status.queuedCount} queued",
                                style = MonoSmStyle,
                            )
                        },
                        modifier = Modifier.testTag("scrobble_flush_queue_button"),
                    )
                }
            }

            ScrobbleServiceType.entries.forEach { service ->
                val account = status.accounts[service]
                val enabled = config.isServiceEnabled(service)
                val connected = account?.connected == true
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .settingsRowSurface(nested = true)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("scrobble_service_row_${service.name.lowercase()}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = service.displayName,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = if (connected) {
                                "Signed in as ${account?.username ?: "User"}"
                            } else {
                                "Not connected"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        account?.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (connected) {
                        TextButton(
                            onClick = { vm.disconnectScrobbleService(service) },
                            modifier = Modifier.testTag("scrobble_disconnect_${service.name.lowercase()}"),
                        ) {
                            Text("Sign out")
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                authUsername = ""
                                authPassword = ""
                                authApiKey = ""
                                authApiSecret = ""
                                listenBrainzToken = ""
                                authError = null
                                activeLoginService = service
                            },
                            modifier = Modifier.testTag("scrobble_connect_${service.name.lowercase()}"),
                        ) {
                            Text("Connect")
                        }
                    }
                    app.dazzit.player.ui.hig.HigSwitch(
                        checked = enabled,
                        onCheckedChange = { checked ->
                            val next = when (service) {
                                ScrobbleServiceType.LAST_FM -> config.copy(lastFmEnabled = checked)
                                ScrobbleServiceType.LIBRE_FM -> config.copy(libreFmEnabled = checked)
                                ScrobbleServiceType.LISTENBRAINZ -> config.copy(listenBrainzEnabled = checked)
                            }
                            vm.setScrobbleConfig(next)
                        },
                        modifier = Modifier.testTag("scrobble_toggle_${service.name.lowercase()}"),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Send Now Playing",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = config.sendNowPlaying,
                    onCheckedChange = { vm.setScrobbleConfig(config.copy(sendNowPlaying = it)) },
                    modifier = Modifier.testTag("scrobble_now_playing_toggle"),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Scrobble Threshold",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "${config.thresholdPercent}% (max 4m cap)",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("scrobble_threshold_value"),
                    )
                }
                HigSlider(
                    value = config.thresholdPercent.toFloat(),
                    onValueChange = { raw ->
                        val snapped = ((raw / 5f).roundToInt() * 5).coerceIn(25, 90)
                        vm.setScrobbleConfig(config.copy(thresholdPercent = snapped))
                    },
                    valueRange = 25f..90f,
                    steps = 12,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("scrobble_threshold_slider"),
                )
            }

            status.lastScrobbleMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                Text(
                    text = msg,
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
    }

    activeLoginService?.let { service ->
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { if (!authBusy) activeLoginService = null },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Connect ${service.displayName}", style = MaterialTheme.typography.titleMedium)
                if (service == ScrobbleServiceType.LISTENBRAINZ) {
                    OutlinedTextField(
                        value = listenBrainzToken,
                        onValueChange = { listenBrainzToken = it; authError = null },
                        label = { Text("ListenBrainz User Token") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("listenbrainz_token_input"),
                    )
                } else {
                    OutlinedTextField(
                        value = authUsername,
                        onValueChange = { authUsername = it; authError = null },
                        label = { Text("Username") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = authPassword,
                        onValueChange = { authPassword = it; authError = null },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = authApiKey,
                        onValueChange = { authApiKey = it; authError = null },
                        label = { Text("API Key") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (service != ScrobbleServiceType.LIBRE_FM) {
                        OutlinedTextField(
                            value = authApiSecret,
                            onValueChange = { authApiSecret = it; authError = null },
                            label = { Text("Shared Secret") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                authError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Cancel",
                        enabled = !authBusy,
                        onClick = { activeLoginService = null },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                        modifier = Modifier.weight(1f),
                    )
                    app.dazzit.player.ui.hig.HigButton(
                        text = if (authBusy) "Connecting…" else "Connect",
                        enabled = !authBusy,
                        onClick = {
                            authBusy = true
                            authError = null
                            if (service == ScrobbleServiceType.LISTENBRAINZ) {
                                vm.connectListenBrainz(listenBrainzToken) { res ->
                                    authBusy = false
                                    res.onSuccess { activeLoginService = null }
                                        .onFailure { authError = it.message ?: "Validation failed" }
                                }
                            } else {
                                vm.connectAudioscrobbler(
                                    service = service,
                                    username = authUsername,
                                    password = authPassword,
                                    apiKey = authApiKey,
                                    apiSecret = authApiSecret,
                                ) { res ->
                                    authBusy = false
                                    res.onSuccess { activeLoginService = null }
                                        .onFailure { authError = it.message ?: "Sign-in failed" }
                                }
                            }
                        },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
