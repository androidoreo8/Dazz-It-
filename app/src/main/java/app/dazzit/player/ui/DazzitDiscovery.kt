package app.dazzit.player.ui

import app.dazzit.player.stream.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun DazzitViewModel.radioSearch(
    query: String, seedId: String? = null, publish: (List<LibraryTrack>) -> Unit,
) {
    radioJob?.cancel()
    val attempt = musicLogin.capture(songs)
    val before = _uiState.value
    val selection = selectionId
    val transport = transportRevision
    val revision = playbackQueue.editRevision
    radioJob = onlineScope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching { searchCatalogueRanked(query, attempt.session, open = attempt).tracks }
        }
        ensureActive()
        val current = _uiState.value
        val active = current.activeTrack?.id
        if (!attempt.current || current.localOnly || selection != selectionId || transport != transportRevision ||
            revision != playbackQueue.editRevision || current.upNextQueue != before.upNextQueue ||
            (active != before.activeTrack?.id && (seedId == null || active != seedId))) return@launch
        result.onSuccess(publish).onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
            setTransientStatus(playbackRefusalMessage(it, attempt.session, musicLogin.session))
        }
    }
}

internal fun DazzitViewModel.startTrackRadioImpl(seedTrack: LibraryTrack, adventurousness: Float) {
    val st = _uiState.value
    if (st.selectionLocked || !st.allowsPlayback(seedTrack)) return
    val initialQueue = radioQueue(st.radioCandidates(seedTrack), seedTrack, adventurousness)
    upNextEdited = true
    _uiState.update { cur ->
        cur.copy(
            upNextQueue = initialQueue,
            smartDjUpcoming = initialQueue,
            statusEvent = statusMessage("Radio from ${seedTrack.title}"),
        )
    }
    selectTrackAndPlay(seedTrack)
    if (st.localOnly || !st.streaming.mixed && seedTrack.videoId == null) return
    radioSearch("${seedTrack.artist} ${seedTrack.title} mix", seedTrack.id) { tracks ->
        _uiState.update { cur ->
            if (cur.localOnly) return@update cur
            val online = tracks.filter { it.id != seedTrack.id && cur.sameQueueSource(seedTrack, it) }.take(10)
            if (online.isEmpty()) return@update cur
            val merged = (cur.upNextQueue + online).distinctBy { it.videoId ?: it.id }
            cur.copy(upNextQueue = merged, smartDjUpcoming = merged)
        }
    }
}

internal fun DazzitUiState.wantsStation() = !widditPlayback.followsHost && !localOnly && isPlaying && activeTrack?.videoId != null &&
    upNextQueue.isEmpty() && !streaming.mixed && settings.queueAutoContinueEnabled &&
    stopAfterTrackId != activeTrack.id &&
    playbackMode != PlaybackMode.REPEAT_ONE && playbackMode != PlaybackMode.REPEAT_ALL

/** Position callbacks can race a clear or a reply for an earlier song. */
internal class StationRequests {
    class Request(val seed: String)
    private var pending: Request? = null
    private var settled: String? = null
    private var retryAt = 0L

    @Synchronized fun begin(seed: String, now: Long): Request? {
        if (pending?.seed == seed || settled == seed && now < retryAt) return null
        settled = null
        return Request(seed).also { pending = it }
    }

    @Synchronized fun dismiss(seed: String?) {
        pending = null
        settled = seed
        retryAt = Long.MAX_VALUE
    }

    @Synchronized fun complete(request: Request, retryAt: Long = 0L) {
        if (pending !== request) return
        pending = null
        settled = request.seed
        this.retryAt = retryAt
    }

    @Synchronized fun current(request: Request) = pending === request
}

/** Keeps a YouTube song going with YouTube's own station, once nothing else is waiting. */
internal fun DazzitViewModel.continueWithStation() {
    val seed = _uiState.value.takeIf { it.wantsStation() }?.activeTrack ?: return
    val id = seed.videoId ?: return
    val request = stationRequests.begin(seed.id, android.os.SystemClock.elapsedRealtime()) ?: return
    val attempt = musicLogin.capture(songs)
    onlineScope.launch {
        val found = withContext(Dispatchers.IO) { runCatching { stationTracks(id, attempt.session, attempt) } }
        found.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
        if (!attempt.current || !stationRequests.current(request)) return@launch
        val heard = heardIds.toMutableSet()
        val next = onePerRecording(listOf(seed) + found.getOrDefault(emptyList()))
            .filter { it.id != seed.id && it.id !in heard }.take(25)
        if (next.isEmpty()) {
            stationRequests.complete(request, android.os.SystemClock.elapsedRealtime() + 15_000L)
            return@launch
        }
        val applied = _uiState.updateAndGet {
            if (stationRequests.current(request) && it.activeTrack?.id == seed.id && it.wantsStation())
                it.copy(upNextQueue = next) else it
        }
        if (applied.upNextQueue === next) stationRequests.complete(request, Long.MAX_VALUE)
    }.invokeOnCompletion { stationRequests.complete(request) }
}

internal fun DazzitViewModel.startArtistRadioImpl(artistName: String, adventurousness: Float) {
    val clean = artistName.trim()
    if (clean.isBlank() || _uiState.value.selectionLocked) return
    val st = _uiState.value
    val seed = st.localCandidates().firstOrNull { it.artist.contains(clean, ignoreCase = true) }
    if (seed != null) {
        startTrackRadio(seed, adventurousness)
    } else {
        if (st.localOnly) return
        _uiState.update { it.copy(statusEvent = statusMessage("Starting $clean Radio…")) }
        radioSearch(clean) { online ->
            val first = online.firstOrNull()
            if (first != null) {
                upNextEdited = true
                val next = online.drop(1)
                _uiState.update { it.copy(upNextQueue = next, smartDjUpcoming = next) }
                selectTrackAndPlay(first)
            } else {
                setTransientStatus("No tracks found for $clean")
            }
        }
    }
}

internal fun DazzitViewModel.adoptExploreInitialQueryImpl(initialQuery: String) {
    if (_uiState.value.localOnly) {
        if (initialQuery.isNotBlank()) submitExploreQuery(initialQuery)
        return
    }
    val queryToFetch = exploreSearchController.adoptInitialQuery(initialQuery)
    if (queryToFetch != null) {
        runExploreRemoteSearch(queryToFetch)
    }
}

internal fun DazzitViewModel.updateExploreDraftImpl(draft: String) {
    exploreSearchController.updateDraft(draft)
}

internal fun DazzitViewModel.submitExploreQueryImpl(raw: String, forceRefresh: Boolean) {
    val clean = raw.trim()
    if (clean.isNotBlank()) {
        addRecentSearch(clean)
    }
    val queryToFetch = exploreSearchController.submitQuery(clean, forceRefresh = forceRefresh || _uiState.value.localOnly)
    if (queryToFetch != null) {
        runExploreRemoteSearch(queryToFetch)
    }
}

internal fun DazzitViewModel.updateExploreScrollImpl(index: Int, offset: Int) {
    exploreSearchController.updateScrollPosition(index, offset)
}

internal fun DazzitViewModel.clearExploreSearchImpl() {
    exploreSearchJob?.cancel()
    exploreSearchController.clearSearch()
}

private fun DazzitViewModel.runExploreRemoteSearch(query: String) {
    exploreSearchJob?.cancel()
    if (_uiState.value.localOnly) {
        exploreSearchController.recordRemoteResults(query, emptyList())
        return
    }
    val attempt = musicLogin.capture(songs)
    exploreSearchJob = onlineScope.launch(Dispatchers.IO) {
        fun failed(error: Throwable) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            attempt.checkCurrent()
            if (error.isTerminalProviderRefusal()) {
                exploreSearchController.markSearchFailed(query)
                setTransientStatus(playbackRefusalMessage(error, attempt.session, musicLogin.session))
            }
        }
        var fetched = runCatching {
            searchCatalogueRanked(query, attempt.session, open = attempt)
        }.onFailure {
            failed(it)
            if (it.isTerminalProviderRefusal()) return@launch
        }.getOrNull()
        if (fetched == null || (fetched.tracks.isEmpty() && fetched.primaryArtist == null)) {
            kotlinx.coroutines.delay(350L)
            fetched = runCatching {
                searchCatalogueRanked(query, attempt.session, open = attempt)
            }.onFailure { failed(it) }.getOrNull()
        }
        ensureActive()
        attempt.checkCurrent()
        if (fetched != null) {
            exploreSearchController.recordRemoteResults(
                query = query,
                results = fetched.tracks,
                primaryArtist = fetched.primaryArtist,
            )
        } else {
            exploreSearchController.markSearchFailed(query)
        }
    }
}
