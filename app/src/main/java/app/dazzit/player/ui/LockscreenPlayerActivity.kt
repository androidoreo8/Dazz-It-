package app.dazzit.player.ui

import android.app.KeyguardManager
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.hardware.ArtworkLoader
import app.dazzit.player.hardware.PlaybackOwner
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.higSnappySpring
import app.dazzit.player.ui.hig.higToggleSpring
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.DazzitMotionConfig
import app.dazzit.player.ui.theme.DazzitTheme
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.ProvideDazzitAdaptive
import coil.compose.SubcomposeAsyncImage

/**
 * Minimal, opt-in fullscreen lockscreen playback surface.
 * Exposes playback transport and unlock/dismiss only—no settings, library editing, or file access.
 */
class LockscreenPlayerActivity : ComponentActivity() {

    private val player by lazy { PlaybackOwner.player(application) }
    private val keyguardManager by lazy { getSystemService(KeyguardManager::class.java) }
    private var isKeyguardLocked by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        applyLockscreenWindowFlags()
        PlaybackOwner.attach()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        window.decorView.setBackgroundColor(AndroidColor.BLACK)
        isKeyguardLocked = keyguardManager?.isKeyguardLocked == true

        setContent {
            val uiState by player.uiState.collectAsState()
            val motion = remember(uiState.settings.animationsEnabled, uiState.settings.animationSpeed) {
                DazzitMotionConfig(
                    enabled = uiState.settings.animationsEnabled,
                    speed = uiState.settings.animationSpeed,
                )
            }
            DazzitTheme(
                darkTheme = true,
                xmbColorTheme = uiState.settings.xmbColorTheme,
                motionConfig = motion,
            ) {
                CompositionLocalProvider(
                    LocalDeepPerformanceMode provides uiState.settings.deepPerformanceMode,
                ) {
                    ProvideDazzitAdaptive {
                        LockscreenPlayerScreen(
                            track = uiState.activeTrack,
                            isPlaying = uiState.isPlaying,
                            controlsEnabled = uiState.activeTrack != null || uiState.queue.isNotEmpty(),
                            isLocked = isKeyguardLocked,
                            onPrevious = player::skipPrevious,
                            onPlayPause = player::togglePlayPause,
                            onNext = player::skipNext,
                            onUnlockOrDismiss = ::unlockOrDismiss,
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isKeyguardLocked = keyguardManager?.isKeyguardLocked == true
    }

    override fun onDestroy() {
        PlaybackOwner.detach(isChangingConfigurations)
        super.onDestroy()
    }

    private fun applyLockscreenWindowFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
    }

    private fun unlockOrDismiss() {
        val km = keyguardManager
        if (km != null && km.isKeyguardLocked) {
            km.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        finish()
                    }
                },
            )
        } else {
            finish()
        }
    }
}

@Composable
private fun LockscreenPlayerScreen(
    track: LibraryTrack?,
    isPlaying: Boolean,
    controlsEnabled: Boolean,
    isLocked: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onUnlockOrDismiss: () -> Unit,
) {
    val colors = rememberHigColors()
    val adaptive = LocalDazzitAdaptive.current
    val horizontalPad = adaptive.horizontalPadding
    val verticalPad = if (adaptive.isTinyScreen) HigSpacing.x2 else HigSpacing.x3

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.groupedBackground)
            .safeDrawingPadding()
            .padding(horizontal = horizontalPad, vertical = verticalPad),
        contentAlignment = Alignment.Center,
    ) {
        if (adaptive.useSplitLandscapeLayout) {
            Row(
                modifier = Modifier
                    .widthIn(max = adaptive.stageMaxWidth)
                    .fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x4, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LockscreenArtwork(
                    track = track,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .aspectRatio(1f)
                        .widthIn(max = 320.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    LockscreenTrackText(
                        track = track,
                        isTinyScreen = adaptive.isTinyScreen,
                    )
                    Spacer(Modifier.height(HigSpacing.x3))
                    LockscreenTransportRow(
                        isPlaying = isPlaying,
                        enabled = controlsEnabled,
                        buttonSize = adaptive.transportButtonSize,
                        playSize = adaptive.playButtonSize,
                        onPrevious = onPrevious,
                        onPlayPause = onPlayPause,
                        onNext = onNext,
                    )
                    Spacer(Modifier.height(HigSpacing.x3))
                    UnlockDismissButton(isLocked = isLocked, onClick = onUnlockOrDismiss)
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .widthIn(max = adaptive.contentMaxWidth)
                    .fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Spacer(Modifier.height(if (adaptive.isTinyScreen) HigSpacing.half else HigSpacing.x2))
                LockscreenArtwork(
                    track = track,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(vertical = if (adaptive.isTinyScreen) HigSpacing.x1 else HigSpacing.x2)
                        .aspectRatio(1f)
                        .widthIn(max = if (adaptive.isTinyScreen) 200.dp else 360.dp),
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(if (adaptive.isTinyScreen) HigSpacing.x1 else HigSpacing.x2))
                    LockscreenTrackText(
                        track = track,
                        isTinyScreen = adaptive.isTinyScreen,
                    )
                    Spacer(Modifier.height(if (adaptive.isTinyScreen) HigSpacing.x2 else HigSpacing.x4))
                    LockscreenTransportRow(
                        isPlaying = isPlaying,
                        enabled = controlsEnabled,
                        buttonSize = adaptive.transportButtonSize,
                        playSize = adaptive.playButtonSize,
                        onPrevious = onPrevious,
                        onPlayPause = onPlayPause,
                        onNext = onNext,
                    )
                    Spacer(Modifier.height(if (adaptive.isTinyScreen) HigSpacing.x2 else HigSpacing.x4))
                    UnlockDismissButton(isLocked = isLocked, onClick = onUnlockOrDismiss)
                }
            }
        }
    }
}

@Composable
private fun LockscreenArtwork(
    track: LibraryTrack?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = rememberHigColors()
    val hairline = higHairline()
    val shape = remember { ContinuousRoundedShape(HigRadius.sheet) }
    var localBitmap by remember(track?.uri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(track?.uri) {
        val uri = track?.uri
        localBitmap = if (uri != null && uri.scheme != "http" && uri.scheme != "https") {
            runCatching { ArtworkLoader.loadNotificationBitmap(context, uri, 768) }.getOrNull()
        } else {
            null
        }
    }

    val remoteUrl = track?.coverUrl?.takeIf { it.isNotBlank() }

    Box(
        modifier = modifier
            .clip(shape)
            .background(colors.secondaryGroupedBackground, shape)
            .border(hairline, colors.separator.copy(alpha = 0.45f), shape),
        contentAlignment = Alignment.Center,
    ) {
        when {
            localBitmap != null -> {
                Image(
                    bitmap = localBitmap!!.asImageBitmap(),
                    contentDescription = track?.title ?: "Album artwork",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            remoteUrl != null -> {
                SubcomposeAsyncImage(
                    model = remoteUrl,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    loading = { ArtworkPlaceholder(colors.tertiaryLabel) },
                    error = { ArtworkPlaceholder(colors.tertiaryLabel) },
                )
            }
            else -> ArtworkPlaceholder(colors.tertiaryLabel)
        }
    }
}

@Composable
private fun ArtworkPlaceholder(tint: Color) {
    Icon(
        imageVector = Icons.Rounded.Album,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(64.dp),
    )
}

@Composable
private fun LockscreenTrackText(
    track: LibraryTrack?,
    isTinyScreen: Boolean,
) {
    val colors = rememberHigColors()
    val title = track?.title?.takeIf { it.isNotBlank() } ?: "Nothing Playing"
    val artist = track?.artist?.takeIf { it.isNotBlank() }.orEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = HigSpacing.x1),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = if (isTinyScreen) HigType.title3 else HigType.title2,
            color = colors.label,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        if (artist.isNotEmpty()) {
            Spacer(Modifier.height(HigSpacing.half))
            Text(
                text = artist,
                style = if (isTinyScreen) HigType.subheadline else HigType.callout,
                color = colors.secondaryLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun LockscreenTransportRow(
    isPlaying: Boolean,
    enabled: Boolean,
    buttonSize: Dp,
    playSize: Dp,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
) {
    val colors = rememberHigColors()
    val haptics = LocalHapticFeedback.current
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val animate = motion.enabled && !deepPerf

    Row(
        horizontalArrangement = Arrangement.spacedBy(HigSpacing.x3, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TransportIconButton(
            icon = Icons.Rounded.SkipPrevious,
            label = "Previous track",
            size = buttonSize.coerceAtLeast(HigSpacing.minTouch),
            iconSize = if (buttonSize <= 48.dp) 28.dp else 34.dp,
            tint = colors.label,
            background = Color.Transparent,
            enabled = enabled,
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onPrevious()
            },
        )

        val playShape = CircleShape
        val fadeSpec = higSnappySpring<Float>()
        val scaleSpec = higToggleSpring<Float>()
        Box(
            modifier = Modifier
                .size(playSize.coerceAtLeast(HigSpacing.minTouch))
                .higPressable(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onPlayPause()
                    },
                    enabled = enabled,
                    role = Role.Button,
                    pressedScale = 0.94f,
                )
                .clip(playShape)
                .background(if (enabled) colors.accent else colors.fill, playShape)
                .semantics { contentDescription = if (isPlaying) "Pause" else "Play" },
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = isPlaying,
                transitionSpec = {
                    if (animate) {
                        (fadeIn(fadeSpec) + scaleIn(initialScale = 0.82f, animationSpec = scaleSpec)) togetherWith
                            (fadeOut(fadeSpec) + scaleOut(targetScale = 0.82f, animationSpec = fadeSpec))
                    } else {
                        fadeIn(snap()) togetherWith fadeOut(snap())
                    }
                },
                label = "lockscreenPlayPause",
            ) { playing ->
                Icon(
                    imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = if (enabled) MaterialTheme.colorScheme.onPrimary else colors.tertiaryLabel,
                    modifier = Modifier.size(if (playSize <= 56.dp) 30.dp else 36.dp),
                )
            }
        }

        TransportIconButton(
            icon = Icons.Rounded.SkipNext,
            label = "Next track",
            size = buttonSize.coerceAtLeast(HigSpacing.minTouch),
            iconSize = if (buttonSize <= 48.dp) 28.dp else 34.dp,
            tint = colors.label,
            background = Color.Transparent,
            enabled = enabled,
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onNext()
            },
        )
    }
}

@Composable
private fun TransportIconButton(
    icon: ImageVector,
    label: String,
    size: Dp,
    iconSize: Dp,
    tint: Color,
    background: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = rememberHigColors()
    Box(
        modifier = Modifier
            .size(size)
            .higPressable(
                onClick = onClick,
                enabled = enabled,
                role = Role.Button,
                pressedScale = 0.92f,
            )
            .clip(CircleShape)
            .background(background, CircleShape)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) tint else colors.tertiaryLabel,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
private fun UnlockDismissButton(
    isLocked: Boolean,
    onClick: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    HigButton(
        text = if (isLocked) "Unlock" else "Dismiss",
        leadingIcon = if (isLocked) Icons.Rounded.LockOpen else Icons.Rounded.Close,
        style = HigButtonStyle.Gray,
        size = HigButtonSize.Medium,
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        modifier = Modifier.heightIn(min = HigSpacing.minTouch),
    )
}
