package app.dazzit.player.ui

import app.dazzit.player.stream.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun DazzitViewModel.startTrackRadioImpl(seedTrack: LibraryTrack, adventurousness: Float) {
    val st = _uiState.value
    if (!st.allowsPlayback(seedTrack)) return
    val initialQueue = radioQueue(st.localCandidates(), seedTrack, adventurousness)
    upNextEdited = true
    _uiState.update { cur ->
        cur.copy(
            upNextQueue = initialQueue,
            smartDjUpcoming = initialQueue,
            statusEvent = statusMessage("Radio · ${seedTrack.title}"),
        )
    }
    selectTrackAndPlay(seedTrack)
    if (st.localOnly) return
    // Also fetch online YouTube Music discovery tracks to blend into the radio queue!
    onlineScope.launch(Dispatchers.IO) {
        val online = runCatching {
            catalogue("${seedTrack.artist} ${seedTrack.title} mix", musicLogin.session)
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(emptyList())
            .filter { it.id != seedTrack.id }
            .take(10)
        ensureActive()
        if (online.isNotEmpty()) {
            _uiState.update { cur ->
                if (cur.localOnly) return@update cur
                val merged = (cur.upNextQueue + online).distinctBy { it.videoId ?: it.id }
                cur.copy(upNextQueue = merged, smartDjUpcoming = merged)
            }
        }
    }
}

internal fun DazzitViewModel.startArtistRadioImpl(artistName: String, adventurousness: Float) {
    val clean = artistName.trim()
    if (clean.isBlank()) return
    val st = _uiState.value
    val seed = st.localCandidates().firstOrNull { it.artist.contains(clean, ignoreCase = true) }
    if (seed != null) {
        startTrackRadio(seed, adventurousness)
    } else {
        if (st.localOnly) return
        _uiState.update { it.copy(statusEvent = statusMessage("Starting $clean Radio…")) }
        onlineScope.launch(Dispatchers.IO) {
            val online = runCatching { catalogue(clean, musicLogin.session) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(emptyList())
            val first = online.firstOrNull()
            if (first != null) {
                withContext(Dispatchers.Main) {
                    if (_uiState.value.localOnly) return@withContext
                    upNextEdited = true
                    _uiState.update { cur ->
                        if (cur.localOnly) return@update cur
                        val next = online.drop(1)
                        cur.copy(upNextQueue = next, smartDjUpcoming = next)
                    }
                    selectTrackAndPlay(first)
                }
            } else {
                withContext(Dispatchers.Main) {
                    setTransientStatus("No tracks found for $clean")
                }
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
    exploreSearchJob = onlineScope.launch(Dispatchers.IO) {
        var fetched = runCatching {
            searchCatalogueRanked(query, musicLogin.session, open = songs.openConnection)
        }.onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
            if (it.isTerminalProviderRefusal()) {
                exploreSearchController.markSearchFailed(query)
                return@launch
            }
        }.getOrNull()
        if (fetched == null || (fetched.tracks.isEmpty() && fetched.primaryArtist == null)) {
            kotlinx.coroutines.delay(350L)
            fetched = runCatching {
                searchCatalogueRanked(query, musicLogin.session, open = songs.openConnection)
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
        }
        ensureActive()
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
