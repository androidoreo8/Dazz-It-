package app.dazzit.player.ui.components

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import app.dazzit.player.ui.hig.pageDepth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import app.dazzit.player.dap.dapControlsEnabled
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.dap.usingDapKeys
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigOverlayDialog
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higSnappySpring
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.launch

object GesturesTutorialPrefs {
    private const val PREFS_NAME = "dazzit_tutorial_prefs"
    private const val KEY_SHOWN = "first_launch_gestures_tutorial_shown"

    fun hasShown(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SHOWN, false)

    fun markShown(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SHOWN, true)
            .apply()
    }
}

private data class TutorialCardData(
    val icon: ImageVector,
    val title: String,
    val body: String,
)

/**
 * Clean, skippable 3-card onboarding sheet teaching users about swipe gestures
 * on the bottom player buttons and where to customize them.
 * Shares HIG materials across both `Daxx` and `Obby`.
 */
@Composable
fun FirstLaunchGesturesTutorialDialog(
    onDismiss: () -> Unit,
) {
    val colors = rememberHigColors()
    val motion = LocalDazzitMotion.current
    val scope = rememberCoroutineScope()
    val shape = remember { ContinuousRoundedShape(HigRadius.sheet) }
    val springSpec = higSnappySpring<Float>()

    val cards = remember {
        listOf(
            TutorialCardData(
                icon = Icons.Outlined.PlayCircle,
                title = "Swipe the play button",
                body = "Tap to play or pause. Swipe right for the next song or left for the last one, and swipe Up or Down for custom shortcuts.",
            ),
            TutorialCardData(
                icon = Icons.AutoMirrored.Outlined.QueueMusic,
                title = "Queue & Shuffle Controls",
                body = "Tap Queue for Up Next and History. Every transport button supports custom swipe directions in Settings → Transport Gestures.",
            ),
            TutorialCardData(
                icon = Icons.Outlined.Tune,
                title = "Volume on the Seekbar",
                body = "Drag left or right on the seekbar to seek. Drag up or down right on the seekbar to adjust volume smoothly.",
            ),
            TutorialCardData(
                icon = Icons.Outlined.Tune,
                title = "Raise the bar yourself!",
                body = "Reorder, swap, and resize bottom player buttons anytime inside Player UI Studio.",
            ),
        )
    }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { cards.size })
    val primaryFocus = remember { FocusRequester() }
    val keysActive = usingDapKeys() || dapControlsEnabled()
    LaunchedEffect(pagerState.currentPage, keysActive) {
        if (keysActive && pagerState.currentPage == cards.lastIndex) {
            runCatching { primaryFocus.requestFocus() }
        }
    }

    HigOverlayDialog(
        onDismissRequest = onDismiss,
        shape = shape,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = true),
    ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
                .testTag("first_launch_gestures_tutorial"),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
            ) { page ->
                androidx.compose.foundation.layout.Box(Modifier.pageDepth(pagerState, page)) {
                    val card = cards[page]
                    val cardScroll = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .dapScroll(cardScroll)
                            .verticalScroll(cardScroll)
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // Interactive spotlight coach-mark halo
                        val pulseScale = remember { Animatable(1f) }
                        LaunchedEffect(pagerState.currentPage, motion.enabled) {
                            if (motion.enabled) {
                                pulseScale.snapTo(0.86f)
                                pulseScale.animateTo(1.12f, springSpec)
                                pulseScale.animateTo(1f, springSpec)
                            } else {
                                pulseScale.snapTo(1f)
                            }
                        }
                        Box(
                            modifier = Modifier.size(68.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .graphicsLayer {
                                        scaleX = pulseScale.value
                                        scaleY = pulseScale.value
                                    }
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                            )
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = card.icon,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                        }
                        Text(
                            text = "${page + 1} of ${cards.size}",
                            style = HigType.caption2,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = card.title,
                            style = HigType.title3,
                            color = colors.label,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = card.body,
                            style = HigType.subheadline,
                            color = colors.secondaryLabel,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            // Minimal dot indicator
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(cards.size) { idx ->
                    val active = idx == pagerState.currentPage
                    Box(
                        modifier = Modifier
                            .size(width = if (active) 18.dp else 6.dp, height = 6.dp)
                            .clip(CircleShape)
                            .background(
                                if (active) MaterialTheme.colorScheme.primary
                                else colors.tertiaryLabel.copy(alpha = 0.45f),
                            ),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (pagerState.currentPage < cards.lastIndex) {
                    HigButton(
                        text = "Skip",
                        onClick = onDismiss,
                        style = HigButtonStyle.Gray,
                        size = HigButtonSize.Medium,
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                    )
                    HigButton(
                        text = "Next",
                        onClick = {
                            scope.launch {
                                if (motion.enabled) pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                else pagerState.scrollToPage(pagerState.currentPage + 1)
                            }
                        },
                        style = HigButtonStyle.Filled,
                        size = HigButtonSize.Medium,
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp).focusRequester(primaryFocus),
                    )
                } else {
                    HigButton(
                        text = "Dazzit!",
                        onClick = onDismiss,
                        style = HigButtonStyle.Filled,
                        size = HigButtonSize.Large,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp).focusRequester(primaryFocus),
                    )
                }
            }
        }
    }
}
