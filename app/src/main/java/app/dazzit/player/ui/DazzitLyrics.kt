package app.dazzit.player.ui

import app.dazzit.player.core.AppPowerPolicy
import android.net.Uri
import androidx.lifecycle.viewModelScope
import app.dazzit.player.core.SongLyricTiming
import app.dazzit.player.core.alignLinesToTimestamps
import app.dazzit.player.hardware.AudioTagWriter
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.LyricsRomanizer
import app.dazzit.player.hardware.RejectedLyrics
import app.dazzit.player.hardware.TagEdit
import app.dazzit.player.hardware.TrackLyrics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal fun DazzitViewModel.loadLrcFileForActiveTrackImpl(lrcUri: Uri) {
    takePersistablePermission(lrcUri)
    val track = _uiState.value.activeTrack ?: return
    customLrcUris[track.id] = lrcUri
    viewModelScope.launch {
        settingsStore.saveCustomLrcUri(track.id, lrcUri.toString())
    }
    resolveLyricsForTrack(track)

}

internal fun DazzitViewModel.refreshLyricsForActiveTrackImpl() {
    val state = _uiState.value
    when {
        state.localOnly -> {
            _uiState.update { it.copy(statusEvent = statusMessage("Switch off Local mode to search lyrics online")) }
            return
        }
        !state.settings.onlineLyricsEnabled -> {
            _uiState.update { it.copy(statusEvent = statusMessage("Turn on Online lyrics in Settings to search")) }
            return
        }
        !state.settings.lyricsProviders.anyEnabled() -> {
            _uiState.update { it.copy(statusEvent = statusMessage("Enable a lyrics provider in Settings to search")) }
            return
        }
    }
    val track = state.activeTrack ?: return
    resolveLyricsForTrack(
        track = track,
        forceOnlineOnly = true,
        promptOnFailure = true,
    )
}

/** Songs whose own lyrics stay, even when better timed ones are found online. */
internal object OwnLyrics {
    private fun prefs(context: android.content.Context) =
        context.getSharedPreferences("own_lyrics", android.content.Context.MODE_PRIVATE)

    fun kept(context: android.content.Context, trackId: String) = prefs(context).getBoolean(trackId, false)

    fun keep(context: android.content.Context, trackId: String, on: Boolean) {
        prefs(context).edit().apply { if (on) putBoolean(trackId, true) else remove(trackId) }.apply()
    }
}

internal fun DazzitUiState.matchesLyrics(track: LibraryTrack, source: TrackLyrics): Boolean =
    activeTrack?.id == track.id && activeTrack.uri == track.uri &&
        activeLyrics?.displayedSource == source

internal fun DazzitUiState.matchesLyricsOffer(track: LibraryTrack, source: TrackLyrics): Boolean =
    source.insteadOf != null && matchesLyrics(track, source)

internal data class LyricsRejection(val track: LibraryTrack, val source: TrackLyrics)

internal fun DazzitViewModel.rejectLyrics(track: LibraryTrack, source: TrackLyrics) {
    if (!_uiState.value.matchesLyrics(track, source) || source.lines.isEmpty()) return
    lyricsJob?.cancel()
    val event = StatusEvent("Lyrics rejected", rejectedLyrics = LyricsRejection(track, source))
    _uiState.update { now ->
        if (!now.matchesLyrics(track, source)) now
        else now.copy(activeLyrics = null, isLoadingLyrics = true, statusEvent = event)
    }
    if (_uiState.value.statusEvent !== event) return
    RejectedLyrics.set(getApplication(), track, source, true)
    if (sameSong(_uiState.value.activeTrack, track)) resolveLyricsForTrack(track, alternatives = source.alternatives)
}

internal fun DazzitViewModel.undoLyricsRejection(event: StatusEvent) {
    val (track, source) = event.rejectedLyrics ?: return
    val now = _uiState.value
    if (now.statusEvent !== event || !sameSong(now.activeTrack, track)) return
    lyricsJob?.cancel()
    RejectedLyrics.set(getApplication(), track, source, false)
    _uiState.update {
        if (!sameSong(it.activeTrack, track)) it
        else it.copy(activeLyrics = source, isLoadingLyrics = false, statusEvent = StatusEvent("Lyrics restored"))
    }
}

internal fun DazzitViewModel.keepOwnLyrics(track: LibraryTrack, source: TrackLyrics) {
    if (!_uiState.value.matchesLyricsOffer(track, source)) return
    OwnLyrics.keep(getApplication(), track.id, true)
    resolveLyricsForTrack(track)
}

internal fun DazzitViewModel.saveLyrics(track: LibraryTrack, source: TrackLyrics, ask: () -> Unit) {
    if (!_uiState.value.matchesLyrics(track, source)) return
    if (source.insteadOf != null) ask() else writeLyrics(track, source, ask)
}

internal fun DazzitViewModel.replaceOwnLyrics(track: LibraryTrack, source: TrackLyrics) {
    writeLyrics(track, source, ask = null)
}

/** Only the existing Replace button can authorize overwriting a file or a tag. */
private fun DazzitViewModel.writeLyrics(track: LibraryTrack, source: TrackLyrics, ask: (() -> Unit)?) {
    val st = _uiState.value
    if (!st.matchesLyrics(track, source) || source.saved || source.lines.isEmpty()) return
    val uri = track.uri
    val embed = uri != null && st.settings.lyricsSaveDestination == app.dazzit.player.data.LyricsSaveDestination.EMBEDDED_TAG
    val offset = st.settings.lyricsOffsetMs + st.activeTrackLyricsOffsetMs
    val replace = ask == null
    viewModelScope.launch {
        val text = withContext(Dispatchers.Default) { LyricsResolver.savedLrc(source, offset) }
        if (!_uiState.value.matchesLyrics(track, source)) return@launch
        val result = if (embed && uri != null) {
            AudioTagWriter.writeTags(getApplication(), uri, TagEdit(lyrics = text, replaceLyrics = replace)) {
                _uiState.value.matchesLyrics(track, source)
            }
        } else {
            AudioTagWriter.writeLrcSidecar(getApplication(), uri, text, track.id, replaceExisting = replace)
        }
        if (result.lyricsConflict && ask != null) {
            if (_uiState.value.matchesLyrics(track, source)) ask()
            return@launch
        }
        result.writtenSidecarUri?.takeIf { result.succeeded }?.let { saved ->
            customLrcUris[track.id] = Uri.parse(saved)
            settingsStore.saveCustomLrcUri(track.id, saved)
        }
        _uiState.update { now ->
            if (!now.matchesLyrics(track, source)) return@update now
            if (!result.succeeded) return@update now.copy(
                statusEvent = StatusEvent(result.message.ifBlank { "Couldn’t save the lyrics" }),
            )
            now.copy(
                statusEvent = StatusEvent(if (replace) "Lyrics replaced" else "Lyrics saved"),
                activeLyrics = source.copy(online = false, insteadOf = null, customFile = !embed, alternatives = emptyList()),
            )
        }
    }
}

internal fun DazzitViewModel.searchLyricsWithMetadataImpl(title: String, artist: String, album: String) {
    val state = _uiState.value
    when {
        state.localOnly -> {
            _uiState.update { it.copy(statusEvent = statusMessage("Switch off Local mode to search lyrics online")) }
            return
        }
        !state.settings.onlineLyricsEnabled -> {
            _uiState.update { it.copy(statusEvent = statusMessage("Turn on Online lyrics in Settings to search")) }
            return
        }
        !state.settings.lyricsProviders.anyEnabled() -> {
            _uiState.update { it.copy(statusEvent = statusMessage("Enable a lyrics provider in Settings to search")) }
            return
        }
    }
    val track = state.activeTrack ?: return
    val providers = _uiState.value.settings.lyricsProviders
    lyricsJob?.cancel()
    lyricsJob = onlineScope.launch {
        _uiState.update { it.copy(isLoadingLyrics = true) }
        val resolved = LyricsResolver.searchOnlineWithMetadata(
            context = getApplication(),
            track = track,
            titleOverride = title,
            artistOverride = artist,
            albumOverride = album,
            providers = providers,
        )
        if (sameSong(_uiState.value.activeTrack, track)) {
            _uiState.update { st ->
                if (!sameSong(st.activeTrack, track)) return@update st
                st.copy(
                    activeLyrics = resolved ?: st.activeLyrics,
                    isLoadingLyrics = false,
                    lyricsLookupFailedPromptToken = if (resolved == null) {
                        st.lyricsLookupFailedPromptToken + 1
                    } else {
                        st.lyricsLookupFailedPromptToken
                    },
                    statusEvent = statusMessage(if (resolved != null) {
                        "Lyrics loaded (${resolved.sourceLabel})"
                    } else {
                        "No verified lyrics match found"
                    }),
                )
            }
            if (resolved != null && _uiState.value.settings.autoRomanizeLyrics) {
                LyricsRomanizer.romanizeLines(resolved.lines.map { it.text })
            }
        }
    }
}

internal fun DazzitViewModel.sameSong(a: LibraryTrack?, b: LibraryTrack?): Boolean =
    a?.id == b?.id && a?.title == b?.title && a?.artist == b?.artist && a?.uri == b?.uri

// Cancel unseen work, restart interrupted requests on return and retire completed ones.
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal fun CoroutineScope.launchVisible(work: suspend CoroutineScope.() -> Unit) = launch {
    AppPowerPolicy.visible.transformLatest { visible ->
        if (visible) {
            coroutineScope(work)
            emit(Unit)
        }
    }.first()
}

internal fun DazzitViewModel.resolveLyricsForTrack(
    track: LibraryTrack,
    forceOnlineOnly: Boolean = false,
    promptOnFailure: Boolean = false,
    alternatives: List<TrackLyrics> = emptyList(),
) {
    lyricsJob?.cancel()
    val settings = _uiState.value.settings
    val overrideUri = customLrcUris[track.id]
        ?: settings.customLrcUris[track.id]?.let { runCatching { Uri.parse(it) }.getOrNull() }
    val onlineEnabled = !_uiState.value.localOnly && settings.onlineLyricsEnabled
    val providers = settings.lyricsProviders
    // Refreshing asks for online lyrics again, so it also ends an earlier "Keep mine".
    if (forceOnlineOnly) OwnLyrics.keep(getApplication(), track.id, false)
    val keepOwn = OwnLyrics.kept(getApplication(), track.id)
    lyricsJob = viewModelScope.launchVisible {
        _uiState.update { st ->
                if (!sameSong(st.activeTrack, track)) return@update st
            st.copy(
                isLoadingLyrics = true,
                activeLyrics = if (forceOnlineOnly) st.activeLyrics else null,
            )
        }
        val resolved = LyricsResolver.resolveForTrack(
            context = getApplication(),
            track = track,
            lrcUriOverride = overrideUri,
            onlineEnabled = onlineEnabled,
            providers = providers,
            forceOnlineOnly = forceOnlineOnly,
            keepOwn = keepOwn,
            alternatives = alternatives,
        )
        if (sameSong(_uiState.value.activeTrack, track)) {
            val baseResolved = resolved ?: stLyricsFallback(forceOnlineOnly) ?: run {
                val uri = track.uri
                if (app.dazzit.player.core.SmartLyricSyncCatalog.LYRIC_MODELS_AVAILABLE &&
                    uri != null &&
                    app.dazzit.player.core.AutoLyricsPipeline.isEnabled(getApplication())
                ) {
                    val lrc = app.dazzit.player.core.AutoLyricsPipeline.generateFallbackLrc(
                        context = getApplication(),
                        uri = uri,
                        selectedModelIds = _uiState.value.settings.smartLyricEnabledModels,
                        manager = smartLyricSyncManager,
                    )
                    if (!lrc.isNullOrBlank()) {
                        LyricsResolver.parseLyricsText(lrc, "Auto-Lyrics")
                            ?.takeIf(RejectedLyrics.load(getApplication(), track)::accepts)
                    } else null
                } else null
            }
            val activeResolved = maybeApplySmartLyricSync(track, baseResolved)
            _uiState.update { st ->
                if (!sameSong(st.activeTrack, track)) return@update st
                val failedRefresh = promptOnFailure && resolved == null
                st.copy(
                    activeLyrics = activeResolved,
                    isLoadingLyrics = false,
                    smartLyricSyncStatus = if (activeResolved?.sourceLabel?.startsWith("Smart Sync") == true) {
                        activeResolved.sourceLabel
                    } else {
                        st.smartLyricSyncStatus
                    },
                    lyricsLookupFailedPromptToken = if (failedRefresh) {
                        st.lyricsLookupFailedPromptToken + 1
                    } else {
                        st.lyricsLookupFailedPromptToken
                    },
                    statusEvent = when {
                        forceOnlineOnly && resolved != null -> StatusEvent("Lyrics refreshed (${resolved.sourceLabel})")
                        failedRefresh -> StatusEvent("No verified lyrics found. Edit tags to retry")
                        else -> st.statusEvent
                    },
                )
            }
            if (activeResolved != null && _uiState.value.settings.autoRomanizeLyrics) {
                LyricsRomanizer.romanizeLines(activeResolved.lines.map { it.text })
            }
            // The lines are already on screen. Better timing arrives behind them and swaps in quietly:
            // first any timing for plain text, then word timing. A file you chose yourself stays.
            var shown = resolved
            if (onlineEnabled && resolved?.customFile != true && !(keepOwn && resolved?.online == false)) while (shown != null) {
                val current: TrackLyrics = shown
                val timed = LyricsResolver.findBetterTimed(
                    context = getApplication(),
                    track = track,
                    current = current,
                    providers = providers,
                    force = forceOnlineOnly,
                )
                if (timed != null) _uiState.update { st ->
                    if (!st.localOnly && sameSong(st.activeTrack, track) && (st.activeLyrics?.originalTiming ?: st.activeLyrics) === current) {
                        st.copy(activeLyrics = timed)
                    } else st
                }
                shown = timed
            }
        }
    }
}

private fun DazzitViewModel.maybeApplySmartLyricSync(track: LibraryTrack, lyrics: TrackLyrics?): TrackLyrics? {
    // Older builds saved timed note marks under this label. They are not lyrics.
    if (!app.dazzit.player.core.SmartLyricSyncCatalog.LYRIC_MODELS_AVAILABLE &&
        lyrics?.sourceLabel == "Auto-Lyrics"
    ) return null
    if (!_uiState.value.settings.smartLyricSyncEnabled || lyrics == null || lyrics.isSynced) return lyrics
    val aligned = app.dazzit.player.core.SmartLyricSyncCatalog.alignLinesToTimestamps(
        lines = lyrics.lines.map { it.text },
        durationMs = track.durationMs.takeIf { it > 0L } ?: _uiState.value.durationMs,
    )
    if (aligned.isEmpty()) return lyrics
    return lyrics.copy(
        lines = aligned.map { (ts, text) -> app.dazzit.player.hardware.LyricLine(ts, text) },
        isSynced = true,
        sourceLabel = "Smart Sync (Estimated)",
        originalTiming = lyrics,
    )
}

internal suspend fun DazzitViewModel.observeLyricTiming() {
    // Ignore position ticks and our own display-only updates. A new source
    // (including real word timing) immediately cancels the previous scan.
    fun raw(st: DazzitUiState) = st.activeLyrics?.originalTiming ?: st.activeLyrics
    fun audio(st: DazzitUiState) = !st.settings.deepPerformanceMode
    _uiState.distinctUntilChanged { old, next ->
        sameSong(old.activeTrack, next.activeTrack) && raw(old) === raw(next) &&
            old.settings.smartLyricSyncEnabled == next.settings.smartLyricSyncEnabled && audio(old) == audio(next)
    }.collectLatest { st ->
        val track = st.activeTrack ?: return@collectLatest
        val original = raw(st) ?: return@collectLatest
        fun show(value: TrackLyrics) {
            _uiState.update { now ->
                if (!sameSong(track, now.activeTrack) || raw(now) !== original ||
                    st.settings.smartLyricSyncEnabled != now.settings.smartLyricSyncEnabled || audio(st) != audio(now)
                ) now else now.copy(
                    activeLyrics = value,
                    smartLyricSyncStatus = value.sourceLabel.takeIf { value.originalTiming != null },
                )
            }
        }
        show(maybeApplySmartLyricSync(track, original) ?: original)
        if (!st.settings.smartLyricSyncEnabled || !audio(st)) return@collectLatest
        try {
            SongLyricTiming.refine(getApplication(), songs, track, original) { _uiState.value }?.let(::show)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // Source removed or permission revoked. Keep the initial display.
        } catch (_: UnsatisfiedLinkError) {
            // Native timing unavailable for this ABI.
        }
    }
}

private fun DazzitViewModel.stLyricsFallback(keepExisting: Boolean): TrackLyrics? =
    if (keepExisting) _uiState.value.activeLyrics else null

internal fun DazzitViewModel.setSmartLyricSyncEnabledImpl(enabled: Boolean) {
    _uiState.update { it.copy(settings = it.settings.copy(smartLyricSyncEnabled = enabled)) }
    viewModelScope.launch { settingsStore.setSmartLyricSyncEnabled(enabled) }
}

internal fun DazzitViewModel.toggleSmartLyricModelImpl(modelId: String, checked: Boolean) {
    if (!app.dazzit.player.core.SmartLyricSyncCatalog.LYRIC_MODELS_AVAILABLE) return
    viewModelScope.launch {
        val current = _uiState.value.settings.smartLyricEnabledModels.toMutableSet()
        if (checked) current.add(modelId) else current.remove(modelId)
        settingsStore.setSmartLyricEnabledModels(current)
        smartLyricSyncManager.reconcileSidecars(current)
    }
}

internal fun DazzitViewModel.downloadSmartLyricModelImpl(info: app.dazzit.player.core.SmartLyricModelInfo) {
    if (!app.dazzit.player.core.SmartLyricSyncCatalog.LYRIC_MODELS_AVAILABLE) return
    onlineScope.launch {
        val current = _uiState.value.settings.smartLyricEnabledModels.toMutableSet()
        current.add(info.modelId)
        settingsStore.setSmartLyricEnabledModels(current)
        _uiState.update { it.copy(statusEvent = statusMessage("Downloading ${info.displayName}…")) }
        if (!smartLyricSyncManager.sileroVadInstalled()) {
            smartLyricSyncManager.downloadModel(app.dazzit.player.core.SmartLyricSyncCatalog.sileroVadInfo())
        }
        val result = smartLyricSyncManager.downloadModel(info)
        _uiState.update {
            it.copy(
                statusEvent = statusMessage(result.fold(
                    onSuccess = { "Downloaded ${info.displayName}" },
                    onFailure = { err -> err.message ?: "Download failed for ${info.displayName}" },
                )),
            )
        }
    }
}

internal fun DazzitViewModel.importSmartLyricModelImpl(info: app.dazzit.player.core.SmartLyricModelInfo, uri: android.net.Uri) {
    if (!app.dazzit.player.core.SmartLyricSyncCatalog.LYRIC_MODELS_AVAILABLE) return
    viewModelScope.launch {
        val result = smartLyricSyncManager.importLocalModel(info.modelId, uri)
        if (result.isSuccess) {
            val current = _uiState.value.settings.smartLyricEnabledModels.toMutableSet()
            current.add(info.modelId)
            settingsStore.setSmartLyricEnabledModels(current)
        }
        _uiState.update {
            it.copy(
                statusEvent = statusMessage(result.fold(
                    onSuccess = { "Imported ${info.displayName}" },
                    onFailure = { err -> err.message ?: "Import failed for ${info.displayName}" },
                )),
            )
        }
    }
}

internal fun DazzitViewModel.deleteSmartLyricModelImpl(modelId: String) {
    viewModelScope.launch {
        val remaining = _uiState.value.settings.smartLyricEnabledModels - modelId
        _uiState.update { st -> st.copy(settings = st.settings.copy(smartLyricEnabledModels = remaining)) }
        val removed = smartLyricSyncManager.deleteIfUnreferenced(modelId, remaining)
        settingsStore.setSmartLyricEnabledModels(remaining)
        _uiState.update {
            it.copy(
                statusEvent = statusMessage(if (removed) {
                    "Removed $modelId"
                } else if (remaining.contains(modelId)) {
                    "Kept $modelId (still used by another pack)"
                } else {
                    "$modelId is not downloaded"
                }),
            )
        }
    }
}
