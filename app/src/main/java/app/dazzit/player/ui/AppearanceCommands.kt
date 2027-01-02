package app.dazzit.player.ui

import android.app.Application
import android.net.Uri
import app.dazzit.player.data.DefaultLibraryStyle
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.LyricsAnimationStyle
import app.dazzit.player.data.LyricsWindowStyle
import app.dazzit.player.data.PerformanceTelemetry
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.data.SettingsCategory
import app.dazzit.player.data.SettingsRepository
import app.dazzit.player.data.StartPlace
import app.dazzit.player.data.StartupPageMode
import app.dazzit.player.ui.components.PrimaryNavTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class AppearanceCommands(
    private val _uiState: MutableStateFlow<DazzitUiState>,
    private val viewModelScope: CoroutineScope,
    private val settingsRepo: SettingsRepository,
    private val application: Application,
    private val setTransientStatus: (String) -> Unit,
) {
    private var currentActiveNavTab: PrimaryNavTab? = null

    fun setStartupPageMode(mode: StartupPageMode) {
        _uiState.update { it.copy(settings = it.settings.copy(startupPageMode = mode)) }
        settingsRepo.recordStartupPageModeSync(mode)
        viewModelScope.launch { settingsRepo.setStartupPageMode(mode) }
    }

    fun setStartPlace(place: StartPlace) {
        _uiState.update {
            it.copy(settings = it.settings.copy(startupPageMode = StartupPageMode.LIBRARY_PLACE, startPlace = place))
        }
        viewModelScope.launch { settingsRepo.setStartPlace(place) }
    }

    fun recordActiveNavTab(tab: PrimaryNavTab) {
        val prevCurrent = currentActiveNavTab
        currentActiveNavTab = tab
        if (prevCurrent != null && prevCurrent != tab) {
            _uiState.update { st ->
                st.copy(
                    previousNavTab = prevCurrent,
                    settings = st.settings.copy(lastNavTab = tab.name),
                )
            }
            settingsRepo.recordLastNavTabSync(tab.name)
            viewModelScope.launch { settingsRepo.setLastNavTab(tab.name) }
        } else if (_uiState.value.settings.lastNavTab != tab.name) {
            _uiState.update { it.copy(settings = it.settings.copy(lastNavTab = tab.name)) }
            settingsRepo.recordLastNavTabSync(tab.name)
            viewModelScope.launch { settingsRepo.setLastNavTab(tab.name) }
        }
    }

    fun setLastSettingsCategory(category: SettingsCategory) {
        if (_uiState.value.settings.lastSettingsCategory != category) {
            _uiState.update { it.copy(settings = it.settings.copy(lastSettingsCategory = category)) }
            viewModelScope.launch { settingsRepo.setLastSettingsCategory(category) }
        }
    }

    fun setPlayerUiStyle(requested: PlayerUiStyle) {
        val style = requested.selectableOrDefault()
        _uiState.update { it.copy(settings = it.settings.copy(playerUiStyle = style)) }
        viewModelScope.launch { settingsRepo.setPlayerUiStyle(style) }
    }

    fun setMiniplayerTransitionStyle(style: app.dazzit.player.data.MiniplayerTransitionStyle) {
        _uiState.update { it.copy(settings = it.settings.copy(miniplayerTransitionStyle = style)) }
        viewModelScope.launch { settingsRepo.setMiniplayerTransitionStyle(style) }
    }

    fun setMiniplayerManualToggleEnabled(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(miniplayerManualToggleEnabled = enabled)) }
        viewModelScope.launch { settingsRepo.setMiniplayerManualToggleEnabled(enabled) }
    }

    fun setPerformanceTelemetryEnabled(enabled: Boolean) {
        PerformanceTelemetry.setEnabled(enabled)
        viewModelScope.launch { settingsRepo.setPerformanceTelemetryEnabled(enabled) }
    }

    fun setMergeListeningStats(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setMergeListeningStats(enabled) }
        _uiState.update {
            it.copy(statusEvent = statusMessage(if (enabled) "Merged Recap On" else "Recap Cards Split"))
        }
    }

    fun resetArcConfig() {
        viewModelScope.launch {
            settingsRepo.resetArcConfig()
            _uiState.update { it.copy(statusEvent = statusMessage("Default settings reset")) }
        }
    }

    fun resetCardDeckConfig() {
        viewModelScope.launch {
            settingsRepo.resetCardDeckConfig()
            _uiState.update { it.copy(statusEvent = statusMessage("Card Deck settings reset")) }
        }
    }

    fun resetClusterConfig() {
        viewModelScope.launch {
            settingsRepo.resetClusterConfig()
            _uiState.update { it.copy(statusEvent = statusMessage("Cluster settings reset")) }
        }
    }

    fun resetDoorFlipConfig() {
        viewModelScope.launch {
            settingsRepo.resetDoorFlipConfig()
            _uiState.update { it.copy(statusEvent = statusMessage("Door Flip settings reset")) }
        }
    }

    fun resetWall3DConfig() {
        viewModelScope.launch {
            settingsRepo.resetWall3DConfig()
            _uiState.update { it.copy(statusEvent = statusMessage("3D Wall settings reset")) }
        }
    }

    fun resetCoverFlowConfig() {
        viewModelScope.launch {
            settingsRepo.resetCoverFlowConfig()
            _uiState.update { it.copy(statusEvent = statusMessage("Flow settings reset")) }
        }
    }

    fun setDefaultPlayerConfig(config: app.dazzit.player.data.DefaultPlayerConfig) {
        val safe = config.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(defaultPlayerConfig = safe)) }
        viewModelScope.launch { settingsRepo.setDefaultPlayerConfig(safe) }
    }

    fun resetDefaultPlayerConfig() {
        val defaults = app.dazzit.player.data.DefaultPlayerConfig()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(defaultPlayerConfig = defaults),
                statusEvent = statusMessage("Default Player settings reset"),
            )
        }
        viewModelScope.launch { settingsRepo.resetDefaultPlayerConfig() }
    }

    fun setCoverFlowPlayerConfig(config: app.dazzit.player.data.CoverFlowPlayerConfig) {
        val safe = config.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(coverFlowPlayerConfig = safe)) }
        viewModelScope.launch { settingsRepo.setCoverFlowPlayerConfig(safe) }
    }

    fun resetCoverFlowPlayerConfig() {
        val defaults = app.dazzit.player.data.CoverFlowPlayerConfig()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(coverFlowPlayerConfig = defaults),
                statusEvent = statusMessage("Flow player settings reset"),
            )
        }
        viewModelScope.launch { settingsRepo.resetCoverFlowPlayerConfig() }
    }

    fun setCassettePlayerConfig(config: app.dazzit.player.data.CassettePlayerConfig) {
        val safe = config.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(cassettePlayerConfig = safe)) }
        viewModelScope.launch { settingsRepo.setCassettePlayerConfig(safe) }
    }

    fun resetCassettePlayerConfig() {
        val defaults = app.dazzit.player.data.CassettePlayerConfig()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(cassettePlayerConfig = defaults),
                statusEvent = statusMessage("Cassette settings reset"),
            )
        }
        viewModelScope.launch { settingsRepo.resetCassettePlayerConfig() }
    }

    fun setVinylPlayerConfig(config: app.dazzit.player.data.VinylPlayerConfig) {
        val safe = config.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(vinylPlayerConfig = safe)) }
        viewModelScope.launch { settingsRepo.setVinylPlayerConfig(safe) }
    }

    fun resetVinylPlayerConfig() {
        val defaults = app.dazzit.player.data.VinylPlayerConfig()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(vinylPlayerConfig = defaults),
                statusEvent = statusMessage("Vinyl settings reset"),
            )
        }
        viewModelScope.launch { settingsRepo.resetVinylPlayerConfig() }
    }

    fun setAppleMusicPlayerConfig(config: app.dazzit.player.data.AppleMusicPlayerConfig) {
        val safe = config.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(appleMusicPlayerConfig = safe)) }
        viewModelScope.launch { settingsRepo.setAppleMusicPlayerConfig(safe) }
    }

    fun resetAppleMusicPlayerConfig() {
        val defaults = app.dazzit.player.data.AppleMusicPlayerConfig()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(appleMusicPlayerConfig = defaults),
                statusEvent = statusMessage("Dazzle player reset"),
            )
        }
        viewModelScope.launch { settingsRepo.resetAppleMusicPlayerConfig() }
    }

    fun setPlayerElementColorStyle(style: app.dazzit.player.data.PlayerElementColorStyle) {
        _uiState.update { it.copy(settings = it.settings.copy(playerElementColorStyle = style)) }
        viewModelScope.launch { settingsRepo.setPlayerElementColorStyle(style) }
    }

    fun setPlayerBackgroundStyle(style: app.dazzit.player.data.PlayerBackgroundStyle) {
        _uiState.update { it.copy(settings = it.settings.copy(playerBackgroundStyle = style)) }
        viewModelScope.launch { settingsRepo.setPlayerBackgroundStyle(style) }
    }

    fun setPlayerBackdropStyle(style: app.dazzit.player.data.PlayerBackdropStyle) {
        _uiState.update { it.copy(settings = it.settings.copy(playerBackdropStyle = style)) }
        viewModelScope.launch { settingsRepo.setPlayerBackdropStyle(style) }
    }

    fun setMiniLyricsStyle(style: app.dazzit.player.data.MiniLyricsStyle) {
        _uiState.update { it.copy(settings = it.settings.copy(miniLyricsStyle = style)) }
        viewModelScope.launch { settingsRepo.setMiniLyricsStyle(style) }
    }

    fun setSwapRomanizationAsMain(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(swapRomanizationAsMain = enabled)) }
        viewModelScope.launch { settingsRepo.setSwapRomanizationAsMain(enabled) }
    }

    fun setDisplayRefreshRateTarget(target: app.dazzit.player.data.DisplayRefreshRateTarget) {
        _uiState.update { it.copy(settings = it.settings.copy(displayRefreshRateTarget = target)) }
        viewModelScope.launch { settingsRepo.setDisplayRefreshRateTarget(target) }
    }

    fun setDetailSortOption(option: app.dazzit.player.data.DetailSortOption) {
        _uiState.update { it.copy(settings = it.settings.copy(detailSortOption = option)) }
        viewModelScope.launch { settingsRepo.setDetailSortOption(option) }
    }

    fun setLibrarySourceFilter(filter: app.dazzit.player.data.LibrarySourceFilter) {
        _uiState.update { it.copy(settings = it.settings.copy(librarySourceFilter = filter)) }
        viewModelScope.launch { settingsRepo.setLibrarySourceFilter(filter) }
    }

    /**
     * Copies a Photo Picker URI into app-internal filesDir/playlist_covers so custom covers
     * persist cleanly across reboots with zero broad storage permissions.
     */
    fun savePlaylistCoverOverride(playlistId: String, sourceUri: Uri) {
        if (playlistId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val savedUri = runCatching {
                val dir = java.io.File(application.filesDir, "playlist_covers").apply { mkdirs() }
                val safeName = playlistId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
                val dest = java.io.File(dir, "${safeName}_${System.currentTimeMillis()}.jpg")
                application.contentResolver.openInputStream(sourceUri)?.use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                } ?: error("Cannot read selected image")
                Uri.fromFile(dest).toString()
            }.getOrNull()
            withContext(Dispatchers.Main) {
                if (savedUri != null) {
                    val replaced = _uiState.value.settings.playlistCoverOverrides[playlistId]
                    _uiState.update { state ->
                        val next = state.settings.playlistCoverOverrides + (playlistId to savedUri)
                        state.copy(
                            settings = state.settings.copy(playlistCoverOverrides = next),
                            statusEvent = statusMessage("Playlist cover updated"),
                        )
                    }
                    settingsRepo.setPlaylistCoverOverride(playlistId, savedUri)
                    deleteUnusedCover(replaced)
                } else {
                    setTransientStatus("Could not load selected cover image")
                }
            }
        }
    }

    fun clearPlaylistCoverOverride(playlistId: String) {
        if (playlistId.isBlank()) return
        val removed = _uiState.value.settings.playlistCoverOverrides[playlistId]
        _uiState.update { state ->
            val next = state.settings.playlistCoverOverrides - playlistId
            state.copy(
                settings = state.settings.copy(playlistCoverOverrides = next),
                statusEvent = statusMessage("Playlist cover reset"),
            )
        }
        viewModelScope.launch {
            settingsRepo.setPlaylistCoverOverride(playlistId, null)
            deleteUnusedCover(removed)
        }
    }

    /** Deletes this app's own copy of a cover that was replaced or reset, unless another playlist shows it. */
    private suspend fun deleteUnusedCover(uri: String?) {
        if (uri == null || uri in _uiState.value.settings.playlistCoverOverrides.values) return
        withContext(Dispatchers.IO) {
            val path = Uri.parse(uri).takeIf { it.scheme == "file" }?.path ?: return@withContext
            val file = java.io.File(path)
            if (file.parentFile == java.io.File(application.filesDir, "playlist_covers")) file.delete()
        }
    }

    fun applyDeclarativeThemePack(pack: app.dazzit.player.data.DeclarativeThemePack) {
        viewModelScope.launch { restoreThemePack(pack, pack.name, announce = true) }
    }

    suspend fun restoreThemePack(
        pack: app.dazzit.player.data.DeclarativeThemePack,
        activeName: String?,
        announce: Boolean = false,
    ) {
        val current = _uiState.value.settings
        val prevSnapshot = if (current.previousThemeSnapshotJson.isNullOrBlank()) {
            app.dazzit.player.data.DeclarativeThemePack.exportJson(
                app.dazzit.player.data.DeclarativeThemePack.fromCurrentSettings(
                    settings = current,
                    name = "Previous Setup",
                ),
            )
        } else {
            current.previousThemeSnapshotJson
        }
        val nextDark = pack.darkTheme
        val nextXmb = app.dazzit.player.ui.theme.XmbColorTheme.fromStoredName(pack.xmbColorTheme)
        val nextGrad = app.dazzit.player.ui.theme.XmbGradientVariant.fromStoredName(pack.xmbGradientVariant)
        val nextShell = app.dazzit.player.ui.components.AppUiShell.fromStoredName(pack.appUiShell)
        val nextLib = LibraryTheme.fromStoredName(pack.libraryTheme)
        val nextDefaultLib = DefaultLibraryStyle.fromStoredName(pack.defaultLibraryStyle, pack.libraryTheme)
        val nextPlayer = PlayerUiStyle.fromStoredName(pack.playerUiStyle)
        val nextElemStyle = app.dazzit.player.data.PlayerElementColorStyle.fromStoredName(pack.playerElementColorStyle)
        val nextBgStyle = app.dazzit.player.data.PlayerBackgroundStyle.fromStoredName(pack.playerBackgroundStyle)
        val nextSeek = SeekbarStyle.entries.firstOrNull { it.name == pack.seekbarStyle } ?: current.seekbarStyle
        val nextDock = app.dazzit.player.data.PlayerDockAction.normalizeDockIds(pack.playerDockActionIds)
        val nextVinylVar = app.dazzit.player.data.VinylDeckVariation.entries.firstOrNull { it.name == pack.vinylDeckVariation }
            ?: current.vinylPlayerConfig.deckVariation
        val nextCassLayout = app.dazzit.player.data.CassetteDeckLayout.entries.firstOrNull { it.name == pack.cassetteDeckLayout }
            ?: current.cassettePlayerConfig.deckLayout
        val nextLyricsWin = LyricsWindowStyle.fromStoredName(pack.lyricsWindowStyle)
        val nextMiniLyrics = app.dazzit.player.data.MiniLyricsStyle.fromStoredName(pack.miniLyricsStyle)
        val nextLyricsAnim = LyricsAnimationStyle.fromStoredName(pack.lyricsAnimationStyle)
        val nextFontScale = pack.lyricsFontScale.coerceIn(0.80f, 1.50f)
        val nextAnimSpeed = pack.animationSpeed.coerceIn(0.4f, 2.0f)

        val updatedSettings = current.copy(
            darkTheme = nextDark,
            xmbColorTheme = nextXmb,
            customAccent = pack.customAccent,
            xmbGradientVariant = nextGrad,
            appUiShell = nextShell,
            libraryTheme = nextLib,
            defaultLibraryStyle = nextDefaultLib,
            playerUiStyle = nextPlayer,
            playerElementColorStyle = nextElemStyle,
            playerBackgroundStyle = nextBgStyle,
            seekbarStyle = nextSeek,
            playerDockActionIds = nextDock,
            vinylPlayerConfig = current.vinylPlayerConfig.copy(deckVariation = nextVinylVar),
            cassettePlayerConfig = current.cassettePlayerConfig.copy(deckLayout = nextCassLayout),
            lyricsWindowStyle = nextLyricsWin,
            miniLyricsStyle = nextMiniLyrics,
            lyricsAnimationStyle = nextLyricsAnim,
            lyricsFontScale = nextFontScale,
            animationSpeed = nextAnimSpeed,
            activeThemePackName = activeName,
            previousThemeSnapshotJson = prevSnapshot,
        )
        _uiState.update {
            it.copy(
                settings = updatedSettings,
                statusEvent = if (announce) StatusEvent("Applied theme pack: ${pack.name}") else it.statusEvent,
            )
        }
        withContext(Dispatchers.IO) {
            settingsRepo.setDarkTheme(nextDark)
            settingsRepo.setXmbColorTheme(nextXmb)
            settingsRepo.setCustomAccent(pack.customAccent)
            settingsRepo.setXmbGradientVariant(nextGrad)
            settingsRepo.setAppUiShell(nextShell)
            settingsRepo.setLibraryTheme(nextLib)
            settingsRepo.setDefaultLibraryStyle(nextDefaultLib)
            settingsRepo.setPlayerUiStyle(nextPlayer)
            settingsRepo.setPlayerElementColorStyle(nextElemStyle)
            settingsRepo.setPlayerBackgroundStyle(nextBgStyle)
            settingsRepo.setSeekbarStyle(nextSeek)
            settingsRepo.setPlayerDockActionIds(nextDock)
            settingsRepo.setVinylPlayerConfig(updatedSettings.vinylPlayerConfig)
            settingsRepo.setCassettePlayerConfig(updatedSettings.cassettePlayerConfig)
            settingsRepo.setLyricsWindowStyle(nextLyricsWin)
            settingsRepo.setMiniLyricsStyle(nextMiniLyrics)
            settingsRepo.setLyricsAnimationStyle(nextLyricsAnim)
            settingsRepo.setLyricsFontScale(nextFontScale)
            settingsRepo.setAnimationSpeed(nextAnimSpeed)
            settingsRepo.setActiveThemePackMeta(activeName, prevSnapshot)
        }
    }

    fun revertDeclarativeThemePack() {
        val snapJson = _uiState.value.settings.previousThemeSnapshotJson ?: return
        val restored = app.dazzit.player.data.DeclarativeThemePack.parseAndValidate(snapJson).getOrNull() ?: return
        viewModelScope.launch {
            restoreThemePack(restored, null)
            settingsRepo.setActiveThemePackMeta(null, null)
            _uiState.update {
                it.copy(
                    settings = it.settings.copy(activeThemePackName = null, previousThemeSnapshotJson = null),
                    statusEvent = statusMessage("Reverted to previous theme"),
                )
            }
        }
    }

    fun setCdPlayerConfig(config: app.dazzit.player.data.CdPlayerConfig) {
        val safe = config.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(cdPlayerConfig = safe)) }
        viewModelScope.launch { settingsRepo.setCdPlayerConfig(safe) }
    }

    fun resetCdPlayerConfig() {
        val defaults = app.dazzit.player.data.CdPlayerConfig()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(cdPlayerConfig = defaults),
                statusEvent = statusMessage("CD Player settings reset"),
            )
        }
        viewModelScope.launch { settingsRepo.resetCdPlayerConfig() }
    }

    fun setCdTrayPlayerConfig(config: app.dazzit.player.data.CdTrayPlayerConfig) {
        val safe = config.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(cdTrayPlayerConfig = safe)) }
        viewModelScope.launch { settingsRepo.setCdTrayPlayerConfig(safe) }
    }

    fun resetCdTrayPlayerConfig() {
        val defaults = app.dazzit.player.data.CdTrayPlayerConfig()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(cdTrayPlayerConfig = defaults),
                statusEvent = statusMessage("CD Tray settings reset"),
            )
        }
        viewModelScope.launch { settingsRepo.resetCdTrayPlayerConfig() }
    }

    fun setDazuVisualizerConfig(config: app.dazzit.player.data.DazuVisualizerConfig) {
        val safe = config.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(dazuVisualizerConfig = safe)) }
        viewModelScope.launch { settingsRepo.setDazuVisualizerConfig(safe) }
    }

    fun resetDazuVisualizerConfig() {
        val defaults = app.dazzit.player.data.DazuVisualizerConfig()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(dazuVisualizerConfig = defaults),
                statusEvent = statusMessage("dazu! visualizer reset"),
            )
        }
        viewModelScope.launch { settingsRepo.resetDazuVisualizerConfig() }
    }

    fun setDazhuVisualizerConfig(config: app.dazzit.player.data.DazhuVisualizerConfig) {
        val safe = config.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(dazhuVisualizerConfig = safe)) }
        viewModelScope.launch { settingsRepo.setDazhuVisualizerConfig(safe) }
    }

    fun resetDazhuVisualizerConfig() {
        val defaults = app.dazzit.player.data.DazhuVisualizerConfig()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(dazhuVisualizerConfig = defaults),
                statusEvent = statusMessage("dazhu visualizer reset"),
            )
        }
        viewModelScope.launch { settingsRepo.resetDazhuVisualizerConfig() }
    }


    fun setXmbColorTheme(theme: app.dazzit.player.ui.theme.XmbColorTheme) {
        _uiState.update { it.copy(settings = it.settings.copy(xmbColorTheme = theme, customAccent = 0L)) }
        viewModelScope.launch { settingsRepo.setXmbColorTheme(theme) }
    }

    fun setCustomAccent(argb: Long) {
        _uiState.update { it.copy(settings = it.settings.copy(customAccent = argb)) }
        viewModelScope.launch { settingsRepo.setCustomAccent(argb) }
    }

    fun setXmbGradientVariant(variant: app.dazzit.player.ui.theme.XmbGradientVariant) {
        _uiState.update { it.copy(settings = it.settings.copy(xmbGradientVariant = variant)) }
        viewModelScope.launch { settingsRepo.setXmbGradientVariant(variant) }
    }

    fun setAppUiShell(shell: app.dazzit.player.ui.components.AppUiShell) {
        _uiState.update { it.copy(settings = it.settings.copy(appUiShell = shell)) }
        viewModelScope.launch { settingsRepo.setAppUiShell(shell) }
    }

    fun setLibrarySortBy(sortBy: app.dazzit.player.data.LibrarySortBy) {
        _uiState.update { it.copy(settings = it.settings.copy(librarySortBy = sortBy)) }
        viewModelScope.launch { settingsRepo.setLibrarySortBy(sortBy) }
    }
}
