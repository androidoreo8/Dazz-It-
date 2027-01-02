package app.dazzit.player.ui

import app.dazzit.player.core.AppPowerPolicy
import app.dazzit.player.stream.*
import android.app.Application
import androidx.lifecycle.viewModelScope
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.core.TrackSource
import app.dazzit.player.hardware.GaplessQueueBridge
import app.dazzit.player.hardware.GaplessTrackCandidate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun DazzitViewModel.scheduleAutomixBpmAnalysis(currentTrack: LibraryTrack?) {
    automixBpmJob?.cancel()
    readyOutro = null
    if (!automixBridge.isEnabled()) return
    val st = _uiState.value
    val cur = currentTrack ?: st.activeTrack ?: return
    val next = transitionPreview.peek(st, cur.id, smartMemory)
    _uiState.update { it.copy(automixStatus = app.dazzit.player.core.AutomixStatus(enabled = true)) }
    automixBpmJob = viewModelScope.launch(Dispatchers.IO) {
        val analysis = coroutineContext[Job]
        val ctx = getApplication<Application>()
        val curUri = cur.uri
        val nextUri = next?.uri
        val needsNext = nextUri != null && next.videoId == null &&
            app.dazzit.player.core.AutomixBpmAnalyzer.getCachedBpm(nextUri) == null
        if (needsNext) {
            _uiState.update { state ->
                if (analysis?.isActive == true && state.activeTrack?.id == cur.id && state.automixStatus.enabled)
                    state.copy(automixStatus = state.automixStatus.copy(nextAnalyzing = true))
                else state
            }
        }
        val cachedCur = curUri?.let {
            app.dazzit.player.core.AutomixBpmAnalyzer.getCachedProfile(it)
                ?: app.dazzit.player.core.MixCueCache.load(ctx, it, cur.durationMs)
        }
        val cachedNext = nextUri?.let {
            app.dazzit.player.core.AutomixBpmAnalyzer.getCachedProfile(it)
                ?: next?.let { n -> app.dazzit.player.core.MixCueCache.load(ctx, it, n.durationMs) }
        }
        fun publishProfiles(curProf: app.dazzit.player.core.TrackMixProfile?, nextProf: app.dazzit.player.core.TrackMixProfile?, stillAnalyzing: Boolean) {
            mainHandler.post {
                _uiState.update { st ->
                    if (analysis?.isCancelled == true || st.activeTrack?.id != cur.id) return@update st
                    val enabledNow = automixBridge.isEnabled()
                    if (!enabledNow) return@update st.copy(automixStatus = app.dazzit.player.core.AutomixStatus(enabled = false))
                    if (st.automixStatus.inMix || st.automixStatus.outroCueMs != null) {
                        return@update st.copy(automixStatus = st.automixStatus.copy(nextAnalyzing = stillAnalyzing))
                    }
                    val p = dixxitStore.getMix(cur.id, next?.id.orEmpty())?.preset ?:
                        if (app.dazzit.player.data.DixxitMixStore.isAutoPickStyle(ctx)) mixStyles.choose(curProf, nextProf)
                        else app.dazzit.player.data.DixxitMixStore.autoPreset(ctx)
                    st.copy(
                        automixStatus = st.automixStatus.copy(
                            enabled = true,
                            // Only the playback engine knows whether the next deck is primed.
                            nextAnalyzing = stillAnalyzing,
                            bpmFrom = curProf?.bpm ?: st.automixStatus.bpmFrom,
                            bpmTo = nextProf?.bpm ?: st.automixStatus.bpmTo,
                            keyFrom = curProf?.key?.label ?: st.automixStatus.keyFrom,
                            keyTo = nextProf?.key?.label ?: st.automixStatus.keyTo,
                            preset = p,
                        )
                    )
                }
            }
        }
        if (cachedCur != null || cachedNext != null) {
            publishProfiles(cachedCur, cachedNext, stillAnalyzing = needsNext && cachedNext == null)
        }
        val needsDecode = (curUri != null && cachedCur == null) || (nextUri != null && next != null && cachedNext == null)
        val curProf = if (curUri != null && cachedCur == null) {
            AppPowerPolicy.state.first { it.shouldRunBackgroundEnrichment() }
            ensureActive()
            app.dazzit.player.core.AutomixBpmAnalyzer.analyzeProfile(ctx, curUri, cur.durationMs)
        } else cachedCur
        val nextProf = if (nextUri != null && next != null && cachedNext == null) {
            AppPowerPolicy.state.first { it.shouldRunBackgroundEnrichment() }
            ensureActive()
            app.dazzit.player.core.AutomixBpmAnalyzer.analyzeProfile(ctx, nextUri, next.durationMs)
        } else cachedNext
        if (needsDecode || (cachedCur == null && cachedNext == null)) {
            publishProfiles(curProf, nextProf, stillAnalyzing = false)
        }
        if (analysis?.isActive == true && curUri != null && cur.cueStartMs == 0L && (cur.cueEndMs ?: 0L) == 0L &&
            !app.dazzit.player.core.LowEndChipsetProfile.detect(ctx).isWeakChipset &&
            !_uiState.value.settings.deepPerformanceMode && app.dazzit.player.data.VocalStemPackStore.ensureLoaded(ctx).enabled
        ) {
            AppPowerPolicy.state.first { it.shouldRunBackgroundEnrichment() }
            ensureActive()
            val unmetered = app.dazzit.player.hardware.ArtworkVideo.network(ctx) ==
                app.dazzit.player.hardware.VideoNetwork.WIFI
            app.dazzit.player.data.VocalStemPackStore.fetchMissingEngine(ctx, unmetered)?.let { message ->
                _uiState.update { it.copy(statusEvent = statusMessage(message)) }
            }
            val renderer = app.dazzit.player.core.VocalStemPreRenderer
            if (renderer.preRenderOutroStem(ctx, curUri, cur.durationMs).isSuccess) {
                val stem = renderer.readCachedOutroStem(ctx, curUri)
                if (stem != null) mainHandler.post {
                    if (automixBpmJob === analysis && !analysis.isCancelled && _uiState.value.activeTrack?.id == cur.id &&
                        app.dazzit.player.data.VocalStemPackStore.state.value.enabled
                    ) readyOutro = cur.id to stem
                }
            }
        }
    }
}

internal fun DazzitViewModel.createAutomixBridge(): app.dazzit.player.hardware.AutomixBridge = object : app.dazzit.player.hardware.AutomixBridge {
    override fun isEnabled(): Boolean =
        app.dazzit.player.core.dsp.PureModeGate.allowsProcessing &&
            _uiState.value.widditPlayback.canPreload &&
            app.dazzit.player.data.DixxitMixStore.isAutoEnabled(getApplication())

    override fun onMixActive(active: Boolean) {
        corePlayer.setAutomixActive(active)
        mainHandler.post { _uiState.update { it.copy(outputStatus = corePlayer.currentStatus()) } }
    }

    override fun allowEarlyDeck(): Boolean = !_uiState.value.settings.deepPerformanceMode

    override fun strictNativeRelock(): Boolean = app.dazzit.player.data.DixxitMixStore.strictNativeFlow.value

    override fun readyStem(trackId: String) =
        if (!app.dazzit.player.core.dsp.PureModeGate.allowsProcessing) null
        else readyOutro?.takeIf { it.first == trackId && app.dazzit.player.data.VocalStemPackStore.state.value.enabled }?.second

    override fun onStylePlayed(preset: app.dazzit.player.data.DixxitPreset) = mixStyles.played(preset)

    override fun introCueMs(fromId: String, trackId: String): Long? {
        if (!app.dazzit.player.core.dsp.PureModeGate.allowsProcessing) return null
        if (dixxitStore.getMix(fromId, trackId)?.preset == app.dazzit.player.data.DixxitPreset.CUSTOM) return 0L
        val state = _uiState.value
        val track = state.widditNext?.track?.takeIf { it.id == trackId } ?: state.queue.firstOrNull { it.id == trackId }
            ?: state.upNextQueue.firstOrNull { it.id == trackId } ?: return null
        if (track.cueStartMs > 0 || (track.cueEndMs ?: 0L) > 0) return 0L
        return app.dazzit.player.core.AutomixBpmAnalyzer.getCachedProfile(track.uri)
            ?.takeIf { it.introSilenceVerified }?.trimStartMs
    }

    override fun getMixPlan(
        song1Id: String, song2Id: String, song1DurationMs: Long, song2DurationMs: Long,
    ): app.dazzit.player.hardware.MixPlan? {
        if (!isEnabled()) return null
        val saved = dixxitStore.getMix(song1Id, song2Id)
        val st = _uiState.value
        val t1 = st.activeTrack?.takeIf { it.id == song1Id } ?: st.queue.firstOrNull { it.id == song1Id }
        val t2 = st.widditNext?.track?.takeIf { it.id == song2Id } ?: st.queue.firstOrNull { it.id == song2Id } ?: st.upNextQueue.firstOrNull { it.id == song2Id }
        val p1 = app.dazzit.player.core.AutomixBpmAnalyzer.getCachedProfile(t1?.uri)
            ?.takeIf { t1?.cueStartMs == 0L && (t1.cueEndMs ?: 0L) == 0L }
        val p2 = app.dazzit.player.core.AutomixBpmAnalyzer.getCachedProfile(t2?.uri)
            ?.takeIf { t2?.cueStartMs == 0L && (t2.cueEndMs ?: 0L) == 0L }
        val ctx = getApplication<Application>()
        val light = app.dazzit.player.core.LowEndChipsetProfile.detect(ctx).isWeakChipset || !allowEarlyDeck()
        val auto = saved == null && app.dazzit.player.data.DixxitMixStore.isAutoPickStyle(ctx)
        val preset = saved?.preset ?: if (auto) mixStyles.choose(p1, p2)
            else app.dazzit.player.data.DixxitMixStore.autoPreset(ctx)
                .takeUnless { it == app.dazzit.player.data.DixxitPreset.CUSTOM }
                ?: app.dazzit.player.data.DixxitPreset.CLEAN_HANDOFF
        val config = app.dazzit.player.hardware.planTransition(
            song1Id, song2Id, song1DurationMs, song2DurationMs, p1, p2, preset, saved,
            light, auto, app.dazzit.player.data.DixxitMixStore.isAutoSkipSilence(ctx),
        )
        val gain = if (p1 != null && p2 != null && app.dazzit.player.data.DixxitMixStore.isAutoMatchLoudness(ctx))
            app.dazzit.player.core.computeLoudnessMatchGain(p1.rmsDb, p2.rmsDb) else 1f
        return app.dazzit.player.hardware.MixPlan(
            config, p1?.key?.label, p2?.key?.label, gain, light, (p1?.trimEndMs ?: 0L) > 0L,
        )
    }

    override fun onStatus(status: app.dazzit.player.core.AutomixStatus) {
        mainHandler.post {
            if (!isEnabled()) return@post
            _uiState.update { it.copy(automixStatus = status) }
            if (status.phaseLabel == "Mix Skipped (Native Rate)") {
                mainHandler.postDelayed({
                    _uiState.update { state ->
                        if (state.automixStatus === status) state.copy(automixStatus = status.copy(phaseLabel = ""))
                        else state
                    }
                }, 2_000L)
            }
        }
    }
}

private fun DazzitViewModel.currentStreamDeck(): StreamDeck? =
    streamDeck.get()?.takeIf { it.scope === streamPreloads.scope }

internal fun DazzitViewModel.createGaplessBridge(): GaplessQueueBridge = object : GaplessQueueBridge {
    override fun claimStream(candidate: GaplessTrackCandidate): android.media.MediaDataSource? {
        val deck = currentStreamDeck() ?: return null
        if (deck.track.id != candidate.trackId || deck.track.uri != candidate.uri) return null
        if (candidate.streamToken != deck.token) return null
        return mixClaims.claim(deck) { !_uiState.value.localOnly && currentStreamDeck() === deck }?.let {
            RangeSource(it, false) { mixClaims.release(deck.token) }
        }
    }

    override fun streamAllowed(token: Long) = _uiState.value.widditPlayback.canPreload && !_uiState.value.localOnly &&
        (mixClaims.reader(token) != null || mixClaims.committedTrack(token) != null ||
            currentStreamDeck()?.let { it.token == token && !it.progressive } == true)

    override fun commitStream(candidate: GaplessTrackCandidate): Boolean = synchronized(this@createGaplessBridge) {
        val deck = currentStreamDeck() ?: return@synchronized false
        if (deck.token != candidate.streamToken || peekNextCandidate(deck.from) != candidate) return@synchronized false
        mixClaims.commit(deck)
    }

    override fun peekNextCandidate(currentTrackId: String): GaplessTrackCandidate? {
        val st = _uiState.value
        if (!st.widditPlayback.canPreload) return null
        if (st.stopAfterTrackId != null && st.stopAfterTrackId == currentTrackId) return null
        val next = transitionPreview.peek(st, currentTrackId, smartMemory) ?: return null
        if (!st.allowsPlayback(next) || next.isReferenceTone || next.id.startsWith("byos:")) return null
        val replacement = savedMatchId(next)
        val videoId = if (replacement == null && next.canPlayOffline()) null else effectiveVideoId(next, replacement)
        val deck = if (videoId != null) {
            if (!st.automixStatus.enabled) return null
            currentStreamDeck()?.takeIf { it.from == currentTrackId && it.track.id == next.id &&
                it.track.videoId == videoId } ?: return null
        } else null
        val source = deck?.track ?: next
        val uri = source.uri ?: return null
        return GaplessTrackCandidate(
            trackId = next.id,
            uri = uri,
            format = source.format,
            streamed = deck != null,
            progressive = deck?.progressive == true,
            streamIntroMs = deck?.intro ?: 0L,
            streamToken = deck?.token ?: 0L,
            durationMs = source.durationMs,
            cueStartMs = next.cueStartMs,
            cueEndMs = next.cueEndMs,
            replayGainDb = st.settings.replayGainProfile().trackGain(next, st.playbackMode),
        )
    }

    override fun onGaplessTransitioned(candidate: GaplessTrackCandidate, durationMs: Long, positionMs: Long) {
        val generation = Thread.currentThread()
        val previous = _uiState.value.activeTrack?.id
        val prepared = mixClaims.committedTrack(candidate.streamToken)
        if (candidate.streamed && prepared == null) return
        mainHandler.post {
            if (generation === localEngine.playbackThread && _uiState.value.activeTrack?.id == previous) {
                // A native deck may already have crossed the boundary when the room changed.
                if (_uiState.value.widditPlayback.onlineGuest) {
                    localEngine.stop()
                    markQueueStopped()
                    widditController.state.value.room?.let { applyWidditRoomSync(it) }
                    return@post
                }
                handleGaplessTrackStarted(candidate, prepared, durationMs, positionMs)
            }
        }
    }
}

private fun DazzitViewModel.handleGaplessTrackStarted(
    candidate: GaplessTrackCandidate,
    prepared: LibraryTrack?,
    reportedDurationMs: Long,
    carriedMs: Long,
) {
    val state = _uiState.value
    val trackId = candidate.trackId
    // A posted callback may outlive Local selection or its original reader.
    // Never re-resolve a revoked stream to a new download with the same song ID.
    if (candidate.progressive && !gaplessBridge.streamAllowed(candidate.streamToken)) return
    val prevTrack = state.activeTrack
    val shared = state.widditNext?.takeIf { it.track.id == trackId }
    val nextTrack = prepared
        ?: shared?.track
        ?: state.queue.firstOrNull { it.id == trackId }
        ?: state.upNextQueue.firstOrNull { it.id == trackId }
        ?: state.smartDjUpcoming.firstOrNull { it.id == trackId }
        ?: state.playOrder.firstOrNull { it.id == trackId }
        ?: return
    if (!state.allowsPlayback(nextTrack) || nextTrack.uri != candidate.uri) return
    songReader = if (candidate.progressive) mixClaims.reader(candidate.streamToken) ?: return else null
    sharedSelection = selectionId.takeIf { shared != null }
    hostStartPending = false
    if (shared != null) consumeWidditRequests(shared.count)
    unreadable.reset()
    listening.flush()

    if (prevTrack != null && prevTrack.id != nextTrack.id) {
        recordPlayHistoryTrack(prevTrack)
        maybeRememberCassetteSimulationPosition(prevTrack, state.positionMs, state.durationMs)
    }

    val effectiveDur = if (reportedDurationMs > 0L) reportedDurationMs else nextTrack.durationMs
    val nextSource = nextTrack.videoId?.let { TrackSource.YouTubeMusic(it) } ?: TrackSource.LocalFile(
        path = nextTrack.uri?.toString() ?: nextTrack.title,
        codec = nextTrack.codec,
    )
    // loadSource recomputes immediately using the last reported facts.
    val pendingUsb = state.outputFacts
        ?.takeIf { it.mixerBehaviorGranted == app.dazzit.player.core.MixerBehavior.EXCLUSIVE_DIRECT }
        ?.copy(verification = app.dazzit.player.core.Verification.ASSUMED)
    pendingUsb?.let { corePlayer.reportOutputFacts(it) }
    corePlayer.loadSource(nextSource, nextTrack.format)
    corePlayer.updatePlaybackState(PlaybackState.Playing(carriedMs, effectiveDur))

    smartMemory = smartMemory.recordPlay(nextTrack)
    listening.begin(nextTrack, carriedMs)
    if (state.widditPlayback.onlineHost) widditPlays.reset(nextTrack.id)
    countPlay(nextTrack)

    _uiState.update { st ->
        val consume = shared == null && st.playbackMode != PlaybackMode.REPEAT_ONE
        val wrap = shared == null && st.playbackMode == PlaybackMode.REPEAT_ALL && st.playOrder.isNotEmpty() &&
            st.upNextQueue.none { st.allowsPlayback(it) }
        val newUpNext = when {
            wrap -> st.repeatFrom(st.activeTrack?.id).after(nextTrack.id)
            consume -> st.upNextQueue.after(nextTrack.id)
            else -> st.upNextQueue
        }
        val newSmartDj = if (wrap || st.smartDjUpcoming === st.upNextQueue) newUpNext
            else if (consume) st.smartDjUpcoming.after(nextTrack.id) else st.smartDjUpcoming
        st.copy(
            activeTrack = nextTrack,
            outputFacts = pendingUsb ?: st.outputFacts,
            durationMs = effectiveDur,
            positionMs = carriedMs,
            isPlaying = true,
            playbackState = PlaybackState.Playing(carriedMs, effectiveDur),
            outputStatus = corePlayer.currentStatus(),
            upNextQueue = newUpNext,
            smartDjUpcoming = newSmartDj,
            libraryRun = st.libraryRun || shared == null && !wrap && nextTrack.id != st.activeTrack?.id &&
                st.upNextQueue.none { it.id == nextTrack.id } && st.smartDjUpcoming.none { it.id == nextTrack.id },
            smartDjNote = if (st.smartDjActive) {
                "${st.smartDjChapterTitle ?: "Smart DJ"}, playing ${nextTrack.title}"
            } else st.smartDjNote,
            statusEvent = null,
        )
    }
    if (state.widditPlayback.onlineHost) widditController.publishCommand()
    appendProbeLog("Gapless transition -> ${nextTrack.title} (${nextTrack.format.formatted()})")
    scrobbleManager.onTrackSelected(nextTrack, effectiveDur)
    discordClient.onPlaybackChanged(
        track = nextTrack,
        playing = true,
        posMs = carriedMs,
        durMs = effectiveDur,
    )

    persistPlaybackCheckpoint(force = true)
    resolveSpotifyCanvasForTrack(nextTrack)
    prefetchUpcomingStreamTrack()
    scheduleAutomixBpmAnalysis(nextTrack)
    syncMediaSession(force = true)
}
