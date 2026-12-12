package app.dazzit.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.screens.LibraryScreen
import app.dazzit.player.ui.screens.PeqScreen
import app.dazzit.player.ui.screens.ProbeScreen
import app.dazzit.player.ui.screens.SettingsScreen
import app.dazzit.player.ui.screens.XmbNowPlayingScreen
import app.dazzit.player.ui.theme.DazzitTheme
import kotlinx.serialization.Serializable

@Serializable
object NowPlayingRoute

@Serializable
object LibraryRoute

@Serializable
object SettingsRoute

@Serializable
object EqRoute

@Serializable
object ProbeRoute

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: DazzitViewModel = viewModel()
            val uiState by vm.uiState.collectAsStateWithLifecycle()
            val navController = rememberNavController()

            val pickSingleAudio = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri != null) {
                    vm.addAndPlayUri(uri)
                }
            }

            val pickMultipleAudio = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenMultipleDocuments(),
            ) { uris ->
                if (uris.isNotEmpty()) {
                    vm.addUrisToLibrary(uris)
                }
            }

            DazzitTheme(darkTheme = uiState.settings.darkTheme) {
                NavHost(
                    navController = navController,
                    startDestination = NowPlayingRoute,
                ) {
                    composable<NowPlayingRoute> {
                        XmbNowPlayingScreen(
                            uiState = uiState,
                            onOpenAudioFile = { pickSingleAudio.launch(arrayOf("audio/*")) },
                            onNavigateLibrary = { navController.navigate(LibraryRoute) },
                            onNavigateEq = { navController.navigate(EqRoute) },
                            onNavigateProbe = { navController.navigate(ProbeRoute) },
                            onNavigateSettings = { navController.navigate(SettingsRoute) },
                            onTogglePlayPause = vm::togglePlayPause,
                            onSkipNext = vm::skipNext,
                            onSkipPrevious = vm::skipPrevious,
                            onStopAndReset = vm::stopAndReset,
                            onRestartTrack = vm::restartTrack,
                            onCyclePlaybackMode = vm::cyclePlaybackMode,
                            onSeekTo = vm::seekTo,
                            onVolumeChange = vm::setVolume,
                            onToggleLyrics = vm::toggleLyrics,
                            onDockIndexChange = vm::setXmbDockIndex,
                        )
                    }

                    composable<LibraryRoute> {
                        LibraryScreen(
                            uiState = uiState,
                            onBackToNowPlaying = { navController.popBackStack() },
                            onOpenSettings = { navController.navigate(SettingsRoute) },
                            onOpenEq = { navController.navigate(EqRoute) },
                            onOpenProbe = { navController.navigate(ProbeRoute) },
                            onAddFiles = { pickMultipleAudio.launch(arrayOf("audio/*")) },
                            onSelectTrack = { track ->
                                vm.selectTrackAndPlay(track)
                                navController.popBackStack(NowPlayingRoute, inclusive = false)
                            },
                        )
                    }

                    composable<SettingsRoute> {
                        SettingsScreen(
                            uiState = uiState,
                            onBack = { navController.popBackStack() },
                            onSelectLibraryTheme = vm::setLibraryTheme,
                            onSelectSeekbarStyle = vm::setSeekbarStyle,
                            onSelectPlaySwipeUp = vm::setPlaySwipeUpAction,
                            onSelectPlaySwipeDown = vm::setPlaySwipeDownAction,
                            onSelectModeSwipeLeft = vm::setModeSwipeLeftAction,
                            onSelectModeSwipeRight = vm::setModeSwipeRightAction,
                            onToggleDarkTheme = vm::setDarkTheme,
                            onOpenEq = { navController.navigate(EqRoute) },
                            onOpenProbe = { navController.navigate(ProbeRoute) },
                        )
                    }

                    composable<EqRoute> {
                        PeqScreen(
                            uiState = uiState,
                            onBack = { navController.popBackStack() },
                            onToggleEq = vm::toggleEqEnabled,
                            onSelectPreset = vm::selectEqPreset,
                            onPreampChange = vm::updatePreampDb,
                            onAutoPreamp = vm::applyRecommendedPreamp,
                            onUpdateBand = vm::updateBand,
                            onAddBand = vm::addBand,
                            onRemoveBand = vm::removeBand,
                            onImportText = vm::importPeqText,
                            onExportText = vm::exportCurrentPeqText,
                        )
                    }

                    composable<ProbeRoute> {
                        ProbeScreen(
                            uiState = uiState,
                            onBack = { navController.popBackStack() },
                            onPingCore = vm::pingCore,
                            onScanOutputs = vm::scanOutputs,
                            onTryBitPerfect = vm::tryBitPerfect,
                            onClearBitPerfect = vm::clearBitPerfect,
                            onReadUsbDescriptors = vm::readUsbDescriptors,
                            onPlayUsbTestTone = vm::playUsbTestTone,
                            onParseTp65Fixture = vm::parseBundledTp65Fixture,
                        )
                    }
                }
            }
        }
    }
}
