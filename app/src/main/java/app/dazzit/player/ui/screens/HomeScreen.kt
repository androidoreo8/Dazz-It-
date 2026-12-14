package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.StitchMiniplayerCard
import app.dazzit.player.ui.components.StitchMiniplayerReopenPill
import app.dazzit.player.ui.components.StitchPrimaryNavBar
import app.dazzit.player.ui.components.StitchPrimaryNavRail
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: DazzitUiState,
    onOpenNowPlaying: () -> Unit,
    onNavigateTab: (PrimaryNavTab) -> Unit,
    onSelectTrack: (LibraryTrack) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onShufflePlay: () -> Unit,
    onDismissMiniplayer: () -> Unit = {},
    onRestoreMiniplayer: () -> Unit = {},
    onEnqueueTrack: (LibraryTrack) -> Unit,
) {
    val activeOrFirst = uiState.activeTrack ?: uiState.queue.firstOrNull()
    val motion = LocalDazzitMotion.current
    val adaptive = LocalDazzitAdaptive.current
    val hPad = adaptive.horizontalPadding
    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent),
    ) {
        if (adaptive.useNavigationRail) {
            StitchPrimaryNavRail(
                activeTab = PrimaryNavTab.HOME,
                onSelectTab = onNavigateTab,
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .background(Color.Transparent),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = adaptive.contentMaxWidth)
                    .align(Alignment.Center),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                MusicHome(Modifier.weight(1f).fillMaxWidth().padding(horizontal = hPad), onSelectTrack, onEnqueueTrack)

                // Fixed Footer: Miniplayer (or Reopen Pill) + Primary Nav (Home active)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.86f))
                        .padding(horizontal = hPad)
                        .padding(
                            top = if (adaptive.isTinyScreen) 4.dp else 6.dp,
                            bottom = adaptive.footerBottomPadding,
                        )
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(adaptive.footerSpacing),
                ) {
                    AnimatedVisibility(
                        visible = uiState.isMiniplayerVisible,
                        enter = motion.expandVerticalEnter(),
                        exit = motion.shrinkVerticalExit() +
                            if (motion.enabled) slideOutVertically(motion.tweenSpec(220)) { -it / 2 } else androidx.compose.animation.ExitTransition.None,
                    ) {
                        StitchMiniplayerCard(
                            track = activeOrFirst,
                            isPlaying = uiState.isPlaying,
                            onOpenNowPlaying = onOpenNowPlaying,
                            onSkipNext = onSkipNext,
                            onSkipPrevious = onSkipPrevious,
                            onShufflePlay = onShufflePlay,
                            onTogglePlayPause = onTogglePlayPause,
                            onDismissMiniplayer = onDismissMiniplayer,
                        )
                    }

                    AnimatedVisibility(
                        visible = !uiState.isMiniplayerVisible,
                        enter = motion.expandVerticalEnter(),
                        exit = motion.shrinkVerticalExit(),
                    ) {
                        StitchMiniplayerReopenPill(
                            track = activeOrFirst,
                            isPlaying = uiState.isPlaying,
                            onRestoreMiniplayer = onRestoreMiniplayer,
                            onOpenNowPlaying = onOpenNowPlaying,
                        )
                    }

                    if (!adaptive.useNavigationRail) {
                        StitchPrimaryNavBar(
                            activeTab = PrimaryNavTab.HOME,
                            onSelectTab = onNavigateTab,
                        )
                    }
                }
            }
        }
    }


}
