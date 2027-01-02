package app.dazzit.player

import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.dsp.PcmEffects
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.PeqProcessor
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.R2rDacSettings
import app.dazzit.player.core.dsp.ReplayGainProcessor
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.core.dsp.ReplayGainMode
import app.dazzit.player.core.dsp.ReplayGainSettings
import app.dazzit.player.core.smart.SmartSessionMemory
import app.dazzit.player.ui.*
import app.dazzit.player.ui.screens.songsAhead
import app.dazzit.player.core.BackupSection
import app.dazzit.player.sync.ProfilePlan
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaybackQueueTest {
    private val a = LibraryTrack("a", "A", "", "", LocalCodec.FLAC, AudioFormat(44100, 16, 2), 5000L, 800)
    private val b = a.copy(id = "b")
    private val c = a.copy(id = "c")
    private val initial = DazzitUiState(activeTrack = a, queue = listOf(a, b, c), playbackMode = PlaybackMode.SEQUENTIAL)

    @Test fun onlyDirectYoutubeTapsReachTheAccountQueue() = runBlocking {
        val vm = DazzitViewModel(ApplicationProvider.getApplicationContext())
        val video = "abc-123_DEF"
        val song = a.copy(id = "yt:$video", videoId = video)
        val taps = mutableListOf<Boolean>()
        vm.onYoutubeLikeTap = { _, _, liked -> taps += liked }
        vm._uiState.value = initial
        vm.backups.applyProfile(ProfilePlan(like = setOf(song.id)))
        assertTrue(song.id in vm.settingsStore.settingsFlow.first().likedTrackIds)
        vm.backups.applyProfile(ProfilePlan(unlike = setOf(song.id)))
        assertFalse(song.id in vm.settingsStore.settingsFlow.first().likedTrackIds)
        val backup = """{"schemaVersion":2,"appData":{"artists":[],"speedDial":{"pins":[],"quickAddId":null},"likedTrackIds":["${song.id}"]}}"""
        vm.backups.applyBackupJson(backup, setOf(BackupSection.APP_DATA))
        assertTrue(song.id in vm.settingsStore.settingsFlow.first().likedTrackIds)
        vm.toggleLikeTrack(song)
        vm.batchLikeTracks(listOf(song))
        vm.tapLikeTrack(a.copy(videoId = video))
        vm.tapLikeTrack(song.copy(uri = android.net.Uri.parse("content://local/song")))
        vm._uiState.value = initial.copy(settings = initial.settings.copy(
            homeFeedMode = app.dazzit.player.data.HomeFeedMode.LOCAL))
        vm.tapLikeTrack(song)
        assertTrue(taps.isEmpty())
        vm._uiState.value = initial
        vm.tapLikeTrack(song)
        assertTrue(song.id in vm.uiState.value.settings.likedTrackIds)
        vm.tapLikeTrack(song)
        assertFalse(song.id in vm.uiState.value.settings.likedTrackIds)
        assertEquals(listOf(true, false), taps)
    }

    @Test fun matchingTheQueueChangesWhatSmartDjActuallyPlaysAndSkipsStaleResults() {
        val original = listOf(b, c)
        val before = initial.copy(playbackMode = PlaybackMode.SMART_DJ, smartDjActive = true,
            smartDjUpcoming = original, upNextQueue = original)
        val sorted = before.applyHarmonyOrder(before, listOf(c, b))
        assertSame(sorted.upNextQueue, sorted.smartDjUpcoming)
        assertEquals(c, nextTrack(sorted)?.track)
        val edited = before.copy(upNextQueue = listOf(b))
        assertSame(edited, edited.applyHarmonyOrder(before, listOf(c, b)))
        val skipped = before.copy(activeTrack = c)
        assertSame(skipped, skipped.applyHarmonyOrder(before, listOf(c, b)))
        val mixing = before.copy(automixStatus = before.automixStatus.copy(inMix = true))
        assertSame(mixing, mixing.applyHarmonyOrder(before, listOf(c, b), automatic = true))
        assertSame(before, before.applyHarmonyOrder(before, original, automatic = true))
        val automatic = before.applyHarmonyOrder(before, listOf(c, b), automatic = true)
        assertEquals(c, nextTrack(automatic)?.track)
        assertSame(before.statusEvent, automatic.statusEvent)
    }

    @Test fun widditPrefersTheExactSongAndNeverControlsAnUnrelatedTrack() {
        val room = app.dazzit.player.integrations.widdit.WidditRoom(trackId = b.id, trackTitle = a.title)
        assertEquals(b, initial.widditTrack(room))
        assertEquals(a, initial.widditTrack(room.copy(trackId = "other-device")))
        assertNull(initial.widditTrack(room.copy(trackId = "missing", trackTitle = "Unknown")))
        assertNull(initial.widditTrack(room.copy(trackId = "")))
        val local = a.copy(id = "content://media/external/audio/media/42", title = "Local")
        val collision = initial.copy(activeTrack = local, queue = listOf(local, b))
        assertNull(collision.widditTrack(room.copy(trackId = local.id, trackTitle = "Missing")))
        assertEquals(b, collision.widditTrack(room.copy(trackId = local.id, trackTitle = b.title, trackArtist = b.artist)))
    }

    @Test fun widditGuestStreamsAnOnlineSongItDoesNotHave() {
        val room = app.dazzit.player.integrations.widdit.WidditRoom(trackId = "yt:abcdefghi_-", trackTitle = "New",
            trackArtist = "Host", trackSource = "stream", trackArtworkUrl = "https://elsewhere.example/a.jpg")
        val built = initial.widditTrack(room)!!
        assertEquals("abcdefghi_-", built.videoId)
        assertNull(built.uri)
        assertFalse("elsewhere" in built.coverUrl)
        assertNull(initial.copy(settings = initial.settings.copy(
            homeFeedMode = app.dazzit.player.data.HomeFeedMode.LOCAL)).widditTrack(room))
        val saved = a.copy(id = "dl:New", videoId = "abcdefghi_-")
        val streamed = built.copy(title = "Queued")
        assertEquals(saved, initial.copy(activeTrack = saved, queue = listOf(streamed, saved)).widditTrack(room))
        listOf("yt:short", "yt:abcdefghi_-x", "yt:abcdefghi/.", "https://elsewhere.example/a", "song:1", "byos:1", "spotify:a/b")
            .forEach { assertNull(it, initial.widditTrack(room.copy(trackId = it))) }
        assertEquals("spotify:42", initial.widditTrack(room.copy(trackId = "spotify:42"))?.id)
    }

    @Test fun lyricsConfirmationAppliesOnlyToTheDisplayedOfferAndSong() {
        val own = app.dazzit.player.hardware.TrackLyrics(emptyList(), false, "Embedded")
        val offered = own.copy(isSynced = true, insteadOf = own)
        val shown = initial.copy(activeLyrics = offered.copy(originalTiming = offered))
        assertTrue(shown.matchesLyricsOffer(a, offered))
        assertFalse(shown.matchesLyricsOffer(b, offered))
        assertFalse(shown.matchesLyricsOffer(a, own))
        assertFalse(shown.copy(activeLyrics = offered.copy(isWordSynced = true)).matchesLyricsOffer(a, offered))
    }

    @Test fun onlineBurstUsesTheVirtualCursorBeforeTheFirstSongHasLoaded() {
        val tracks = listOf(a, b, c).map { it.copy(videoId = it.id) }
        val state = initial.copy(queue = tracks, activeTrack = tracks.first(), streaming = initial.streaming.copy(mixed = true), libraryRun = true)
        val destination = queueDestination(state, manual = true, steps = 2) { _, _, _ -> error("Sequential") }
        assertEquals(tracks.last(), destination?.next?.track)
        assertEquals(tracks.first(), state.activeTrack)
        val queue = PlaybackQueue(MutableStateFlow(state))
        assertEquals(tracks.last(), queue.advance(true, SmartSessionMemory(), from = tracks[1])?.track)
    }

    @Test fun playAndPauseAfterTheAnimationOnlyChangeTheLoadingSong() {
        val vm = DazzitViewModel(ApplicationProvider.getApplicationContext())
        vm._uiState.value = initial
        val loading = Job()
        vm.streamJob = loading
        val load = DeckLoad(b.copy(videoId = "online"), false)
        vm.deckLoad = load
        vm.togglePlayPause(bypassMechanicalGate = true)
        assertTrue(load.resume)
        vm.togglePlayPause()
        assertFalse(load.resume)
        assertTrue(loading.isActive)
        assertEquals(a, vm.uiState.value.activeTrack)
        assertFalse(vm.uiState.value.isPlaying)
        loading.cancel()
    }

    @Test fun sleepDeadlineStopsAnAutomaticStreamAdvanceEvenBetweenSongs() {
        val vm = DazzitViewModel(ApplicationProvider.getApplicationContext())
        vm._uiState.value = initial.copy(isPlaying = false)
        val loading = Job()
        vm.streamJob = loading
        vm.pauseForSleepTimer()
        assertTrue(loading.isCancelled)
        assertFalse(vm.uiState.value.isPlaying)
    }

    @Test fun sleepDeadlineDuringAFormatChangeLoadsTheNewSongPaused() {
        val vm = DazzitViewModel(ApplicationProvider.getApplicationContext())
        vm._uiState.value = initial.copy(isPlaying = false,
            playbackState = app.dazzit.player.core.PlaybackState.RenegotiatingHardware(a.format))
        val loading = Job()
        vm.renegotiationJob = loading
        vm.pauseForSleepTimer()
        assertEquals(a, vm.pendingDeckLoad?.track)
        assertEquals(false, vm.pendingDeckLoad?.resume)
        loading.cancel()
    }

    @Test fun sleepDeadlineLeavesAPendingDeckPausedAndCancelsDelayedPlay() {
        val vm = DazzitViewModel(ApplicationProvider.getApplicationContext())
        vm._uiState.value = initial.copy(isPlaying = false, isMechanicalGatePending = true)
        val loading = Job()
        vm.streamJob = loading
        val load = DeckLoad(b, true)
        vm.deckLoad = load
        vm.pauseForSleepTimer()
        vm.pauseForSleepTimer()
        assertFalse(load.resume)
        assertFalse(vm.uiState.value.isMechanicalGatePending)
        assertTrue(loading.isActive)
        loading.cancel()
    }

    @Test fun exclusiveUsbConfirmationKeepsTheLivePausedIntentUntilApprovedOrRefused() {
        val load = DeckLoad(b, false)
        val request = NativeRequest(b, 7, load)
        assertSame(load, request.approvedLoad(true))
        assertEquals(false, request.approvedLoad(true)?.resume)
        val vm = DazzitViewModel(ApplicationProvider.getApplicationContext())
        vm.pendingNative = request
        vm.togglePlayPause()
        assertEquals(true, request.approvedLoad(true)?.resume)
        vm.confirmNative(false)
        assertNull(vm.pendingDeckLoad)
        assertNull(vm.deckLoad)
        assertNull(request.approvedLoad(false))
    }

    @Test fun previousCancelsUnfinishedNextWithoutPoppingHistoryOrReloadingTheActiveSong() {
        val vm = DazzitViewModel(ApplicationProvider.getApplicationContext())
        vm._uiState.value = initial.copy(positionMs = 4200L)
        val loading = Job()
        vm.streamJob = loading
        vm.deckLoad = DeckLoad(b.copy(videoId = "online"), true)
        vm.playHistory.add(c)
        vm.skipFromDeck(-1, resume = true)
        assertTrue(loading.isCancelled)
        assertNull(vm.deckLoad)
        assertEquals(a, vm.uiState.value.activeTrack)
        assertEquals(4200L, vm.uiState.value.positionMs)
        assertEquals(listOf(c), vm.playHistory)
        assertEquals(c, previousDestination(initial, b, 2, vm.playHistory, SmartSessionMemory(), undoNext = true))
    }

    @Test fun shuffleBurstAvoidsPassedSongsWithoutRecordingThem() {
        for (mode in listOf(PlaybackMode.SHUFFLE, PlaybackMode.SMART_SHUFFLE)) {
            val memory = SmartSessionMemory()
            val state = initial.copy(playbackMode = mode, upNextQueue = listOf(b), libraryRun = true)
            val queue = PlaybackQueue(MutableStateFlow(state))
            assertEquals(c, queue.advance(true, memory, steps = 2)?.track)
            val picked = mutableListOf<LibraryTrack>()
            queueDestination(state.copy(upNextQueue = emptyList()), true, 2) { cursor, temp, passed ->
                LibraryShuffle.pick(cursor, memory, temp, passed = passed)?.also { picked.add(it) }
            }
            assertEquals(setOf(b, c), picked.toSet())
            assertEquals(SmartSessionMemory(), memory)
        }
    }

    @Test fun burstConsumesOneQueuePrefixAndStopsAtTheLastAvailableTrack() {
        val state = initial.copy(upNextQueue = listOf(b, c), settings = initial.settings.copy(queueAutoContinueEnabled = false))
        val flow = MutableStateFlow(state)
        var takes = 0
        val next = PlaybackQueue(flow).advance(true, SmartSessionMemory(), steps = 3) { takes++ }
        assertEquals(c, next?.track)
        assertEquals(1, takes)
        assertTrue(flow.value.upNextQueue.isEmpty())
        assertEquals(a, flow.value.activeTrack)
    }

    @Test fun shuffleAllKeepsGoingWithAutoContinueOff() {
        val off = initial.copy(playbackMode = PlaybackMode.SMART_SHUFFLE,
            settings = initial.settings.copy(queueAutoContinueEnabled = false))
        assertNull(nextTrack(off) { c })
        assertEquals(c, nextTrack(off.copy(libraryRun = true)) { c }?.track)
    }

    @Test fun previousBurstWalksHistoryThenWrapsFromThatSong() {
        val initial = this.initial.copy(libraryRun = true)
        val history = mutableListOf(b)
        assertEquals(a, previousDestination(initial, c, 2, history, SmartSessionMemory()))
        assertTrue(history.isEmpty())
        assertEquals(b, previousDestination(initial, a, 2, history, SmartSessionMemory()))
    }

    @Test fun skipsWithNowhereToGoStayOnTheSong() {
        val memory = SmartSessionMemory()
        fun next(state: DazzitUiState) = nextTrack(state, manual = true) { c }?.track
        fun previous(state: DazzitUiState, history: List<LibraryTrack> = emptyList()) =
            previousDestination(state, state.activeTrack, 1, history.toMutableList(), memory)
        for (mode in PlaybackMode.entries) {
            val alone = initial.copy(playbackMode = mode)
            assertNull("$mode", next(alone))
            assertNull("$mode", previous(alone))
            val single = alone.copy(playOrder = listOf(a))
            assertNull("$mode", next(single))
            assertNull("$mode", previous(single))
        }
        for (mode in listOf(PlaybackMode.REPEAT_ONE, PlaybackMode.REPEAT_ALL)) {
            assertNull(previous(initial.copy(playbackMode = mode, playOrder = listOf(a)), listOf(b)))
        }
        val first = initial.copy(playOrder = listOf(a, b, c), upNextQueue = listOf(b, c))
        assertNull(previous(first))
        assertEquals(b, next(first))
        // A list opened in the middle can step back through the songs above it.
        assertEquals(b, previous(first.copy(activeTrack = c, upNextQueue = emptyList())))
        assertEquals(c, previous(first.copy(playbackMode = PlaybackMode.REPEAT_ALL)))
        // A broken file still gets past itself.
        assertEquals(b, nextTrack(initial, manual = true, recovery = true)?.track)
    }

    @Test fun explicitQueueEndsBeforeLibraryFallback() {
        val memory = SmartSessionMemory()
        for (mode in listOf(PlaybackMode.SEQUENTIAL, PlaybackMode.SHUFFLE, PlaybackMode.SMART_SHUFFLE)) {
            val flow = MutableStateFlow(initial.copy(
                queue = listOf(a, b, c, a.copy(id = "d"), a.copy(id = "e")),
                upNextQueue = listOf(b, b, c),
                settings = initial.settings.copy(queueAutoContinueEnabled = false),
                playbackMode = mode,
            ))
            val queue = PlaybackQueue(flow)
            for (song in listOf(b, b, c)) {
                assertEquals(song, queue.advance(false, memory)?.track)
                flow.value = flow.value.copy(activeTrack = song)
            }
            assertNull(TransitionPreview().peek(flow.value, c.id, memory))
            assertNull(queue.advance(false, memory))
            assertNull(queue.advance(true, memory))
            assertEquals(c, nextTrack(flow.value.copy(playbackMode = PlaybackMode.REPEAT_ONE))?.track)
            assertEquals("d", nextTrack(flow.value.copy(playbackMode = PlaybackMode.REPEAT_ALL))?.track?.id)
            assertEquals(b, nextTrack(flow.value.copy(playbackMode = PlaybackMode.SMART_DJ,
                smartDjUpcoming = listOf(b)))?.track)
            queue.enqueue(a, first = true)
            assertEquals(a, queue.advance(true, memory)?.track)
        }
    }

    @Test fun repeatAllWrapsTheChosenOrderAndRestoresItsTail() {
        for (online in listOf(false, true)) {
            val order = listOf(a, c, c).map { if (online) it.copy(videoId = it.id) else it }
            val flow = MutableStateFlow(initial.copy(
                activeTrack = order.last(), playOrder = order, playbackMode = PlaybackMode.REPEAT_ALL,
                streaming = initial.streaming.copy(mixed = false),
                settings = initial.settings.copy(queueAutoContinueEnabled = false),
            ))
            val queue = PlaybackQueue(flow)
            val memory = SmartSessionMemory()
            assertEquals(order.first(), TransitionPreview().peek(flow.value, c.id, memory))
            for (expected in order + order.first()) {
                assertEquals(expected, queue.advance(false, memory)?.track)
                flow.value = flow.value.copy(activeTrack = expected)
            }
            assertEquals(order.drop(1), flow.value.upNextQueue)
            assertEquals(order, flow.value.playOrder)
            assertEquals(order.first(), queue.advance(true, memory, steps = 3)?.track)
        }
    }

    @Test fun repeatAllResumesInsideTheListAfterGoingBackWithAnEmptyTail() {
        val state = initial.copy(playbackMode = PlaybackMode.REPEAT_ALL, playOrder = listOf(a, c))
        assertEquals(c, nextTrack(state)?.track)
        assertEquals(a, queueDestination(state, true, 2) { _, _, _ -> error("Repeat") }?.next?.track)
    }

    @Test fun repeatAllAlsoWorksForOneSong() {
        val state = initial.copy(playbackMode = PlaybackMode.REPEAT_ALL)
        assertEquals(a, nextTrack(state.copy(playOrder = listOf(a)))?.track)
        assertEquals(a, nextTrack(state.copy(queue = listOf(a)))?.track)
        // Automatic advance repeats the single song; a manual skip has nowhere to go
        // and returns null so the caller restarts it, unlike Repeat One.
        assertNull(nextTrack(state.copy(playOrder = listOf(a)), manual = true))
        assertNull(nextTrack(state.copy(queue = listOf(a)), manual = true))
    }

    @Test fun changingTheOrderKeepsTheSongAndTheListenersQueue() {
        var state = initial.copy(playbackMode = PlaybackMode.SMART_SHUFFLE, upNextQueue = listOf(b))
        for (mode in PlaybackMode.entries) {
            state = state.switchMode(mode)
            assertEquals(initial.activeTrack, state.activeTrack)
            assertEquals(initial.playbackState, state.playbackState)
            assertEquals(listOf(b), state.upNextQueue)
            // Updated owner rule: a manual skip now takes the queued song on Repeat One too.
            assertEquals(b, nextTrack(state, manual = true)?.track)
        }
        val dj = state.switchMode(PlaybackMode.SMART_DJ).copy(upNextQueue = listOf(c, b), smartDjUpcoming = listOf(c, b))
        assertEquals(c, nextTrack(dj)?.track)
        val left = dj.switchMode(PlaybackMode.SHUFFLE, djAdded = setOf("c"))
        assertEquals(listOf(b), left.upNextQueue)
        assertFalse(left.smartDjActive)
    }

    @Test fun djCompletesTheCurrentSetButOnlyRefillsAutomaticallyWhenEnabledAndActive() {
        val flow = MutableStateFlow(initial.copy(playbackMode = PlaybackMode.SMART_DJ, smartDjActive = true,
            upNextQueue = listOf(c), smartDjUpcoming = listOf(c),
            settings = initial.settings.copy(queueAutoContinueEnabled = false)))
        val queue = PlaybackQueue(flow)
        assertEquals(c, queue.advance(false, SmartSessionMemory())?.track)
        assertNull(queue.advance(false, SmartSessionMemory()))
        assertFalse(flow.value.canStartNextDjSet(manual = false))
        assertTrue(flow.value.canStartNextDjSet(manual = true))
        flow.value = flow.value.copy(settings = initial.settings.copy(queueAutoContinueEnabled = true))
        assertTrue(flow.value.canStartNextDjSet(manual = false))
        queue.clearUpNext()
        assertFalse(flow.value.canStartNextDjSet(manual = false))
    }

    @Test fun discardedStationRepliesCanRetryButClearedAndAppliedStationsStayQuiet() {
        val requests = StationRequests()
        val first = requireNotNull(requests.begin("a", 0))
        assertNull(requests.begin("a", 1))
        requests.complete(first) // Paused when the response arrived.
        val resumed = requireNotNull(requests.begin("a", 2))
        requests.complete(resumed, 15_002) // All suggestions filtered out.
        assertNull(requests.begin("a", 15_001))
        val retry = requireNotNull(requests.begin("a", 15_002))
        requests.dismiss("a")
        requests.complete(retry)
        assertFalse(requests.current(retry))
        assertNull(requests.begin("a", 30_000))
        val next = requireNotNull(requests.begin("b", 30_001))
        requests.complete(next, Long.MAX_VALUE)
        requests.complete(next)
        assertNull(requests.begin("b", 30_002))
        assertNotNull(requests.begin("a", 30_003))
    }

    @Test fun queueEditsDuringStartupWinEvenWhenCleared() {
        val saved = listOf(b)
        assertEquals(saved, initial.restoreUpNext(saved, edited = false).upNextQueue)
        assertTrue(initial.restoreUpNext(saved, edited = true).upNextQueue.isEmpty())
        val changed = initial.copy(upNextQueue = listOf(c))
        assertEquals(listOf(c), changed.restoreUpNext(saved, edited = false).upNextQueue)
    }

    @Test fun unreadableFilesCannotRepeatOrSkipPastTheLimit() {
        val failed = UnreadableTracks()
        val single = PlaybackQueue(MutableStateFlow(initial.copy(queue = listOf(a))))
        assertTrue(failed.canAdvanceFrom(a.id))
        assertNull(single.advance(true, SmartSessionMemory(), failed))
        assertFalse(failed.canAdvanceFrom(a.id))
        assertTrue(failed.canAdvanceFrom(b.id))
        assertTrue(failed.canAdvanceFrom(c.id))
        assertFalse(failed.canAdvanceFrom("fourth"))
        failed.reset()
        assertTrue(failed.canPlay(a.id))
    }

    @Test fun savedMergeKeepsFirstMatchWithoutCollapsingQueueIds() {
        val first = a.copy(videoId = "shared")
        val next = b.copy(videoId = "shared")
        assertEquals(listOf(first, c), uniqueTracks(listOf(first), listOf(next, c), listOf(c)))
        assertEquals(listOf(first, next), uniqueTracks(listOf(first), listOf(next, first), byVideo = false))
    }

    @Test fun spectrumEdgesInvalidateAcrossRateAndBinChanges() {
        val bus = app.dazzit.player.core.LiveAudioTelemetryBus
        val magnitudes = FloatArray(1025) { -90f + it * .08f }
        fun bins(rate: Int, count: Int) =
            bus.mapToLogBins(magnitudes, rate, count, 20f, 20000f)
        val original = bins(44100, 48)
        assertNotEquals(original, bins(96000, 48))
        assertEquals(24, bins(44100, 24).size)
        assertEquals(original, bins(44100, 48))
        assertEquals(original, bins(44100, 48))
    }

    @Test fun peekAndAdvanceAgreeAndEditsReplacePreloadedChoice() {
        val flow = MutableStateFlow(initial)
        val queue = PlaybackQueue(flow)
        assertEquals(b, nextTrack(flow.value)?.track)
        queue.enqueue(c, true)
        queue.enqueue(c, true)
        assertEquals(listOf(c), flow.value.upNextQueue)
        val peek = nextTrack(flow.value)
        assertEquals(c, peek?.track)
        assertEquals(peek, queue.advance(false, SmartSessionMemory()))
        assertTrue(flow.value.upNextQueue.isEmpty())
        assertTrue(flow.value.smartDjUpcoming.isEmpty())
    }

    // Updated owner rule: Repeat One repeats on automatic completion only. A manual skip
    // now takes the queued song (this used to assert that a skip kept the song and queue).
    @Test fun repeatOneRepeatsAutomaticallyButManualSkipTakesTheQueuedSong() {
        val flow = MutableStateFlow(initial.copy(playbackMode = PlaybackMode.REPEAT_ONE))
        val queue = PlaybackQueue(flow)
        queue.enqueue(b, false)
        assertEquals(a, queue.advance(false, SmartSessionMemory())?.track)
        assertEquals(listOf(b), flow.value.upNextQueue)
        assertEquals(b, queue.advance(true, SmartSessionMemory())?.track)
        assertTrue(flow.value.upNextQueue.isEmpty())
        assertEquals(PlaybackMode.REPEAT_ONE, flow.value.playbackMode)
        // The new song is now the one Repeat One repeats when it ends by itself.
        flow.value = flow.value.copy(activeTrack = b)
        assertEquals(b, queue.advance(false, SmartSessionMemory())?.track)
    }

    @Test fun repeatOneManualSkipMatchesRepeatOffQueuedLibraryAndBursts() {
        fun manual(state: DazzitUiState) = nextTrack(state, manual = true)?.track
        val queued = initial.copy(playbackMode = PlaybackMode.REPEAT_ONE, playOrder = listOf(a, b, c),
            upNextQueue = listOf(b, c), smartDjUpcoming = listOf(b, c))
        assertEquals(b, manual(queued))
        assertEquals(manual(queued.copy(playbackMode = PlaybackMode.SEQUENTIAL)), manual(queued))
        // Several quick skips move several songs, and Repeat One stays on.
        val flow = MutableStateFlow(queued)
        assertEquals(c, PlaybackQueue(flow).advance(true, SmartSessionMemory(), steps = 2)?.track)
        assertTrue(flow.value.upNextQueue.isEmpty())
        assertEquals(PlaybackMode.REPEAT_ONE, flow.value.playbackMode)
        val library = initial.copy(playbackMode = PlaybackMode.REPEAT_ONE, libraryRun = true)
        assertEquals(b, manual(library))
        assertEquals(manual(library.copy(playbackMode = PlaybackMode.SEQUENTIAL)), manual(library))
        val atEnd = library.copy(activeTrack = c)
        assertEquals(manual(atEnd.copy(playbackMode = PlaybackMode.SEQUENTIAL)), manual(atEnd))
    }

    @Test fun repeatOneAutomaticPeekStillPreloadsTheSameSongButManualSkipIgnoresIt() {
        val memory = SmartSessionMemory()
        val state = initial.copy(playbackMode = PlaybackMode.REPEAT_ONE, upNextQueue = listOf(b, c),
            smartDjUpcoming = listOf(b, c))
        // Automatic completion, gapless preload and blends still repeat this song.
        assertEquals(Origin.REPEAT, nextTrack(state)?.origin)
        assertEquals(a, TransitionPreview().peek(state, a.id, memory))
        val preview = TransitionPreview()
        assertEquals(a, preview.peek(state, a.id, memory))
        val flow = MutableStateFlow(state)
        assertEquals(b, PlaybackQueue(flow, preview).advance(true, memory)?.track)
    }

    @Test fun repeatOneManualSkipWithNowhereToGoReturnsNullSoTheCallerRestartsTheSong() {
        val only = initial.copy(playbackMode = PlaybackMode.REPEAT_ONE, queue = listOf(a), libraryRun = true)
        assertNull(nextTrack(only, manual = true))
        // repeatsOneSong stays true, which is the advancePlayback branch that seeks to 0.
        assertTrue(only.repeatsOneSong(a.id))
        val unstarted = initial.copy(playbackMode = PlaybackMode.REPEAT_ONE)
        assertNull(nextTrack(unstarted, manual = true))
        assertTrue(unstarted.repeatsOneSong(a.id))
    }

    @Test fun repeatOneRecoveryAndPreviousAreUnchanged() {
        val state = initial.copy(playbackMode = PlaybackMode.REPEAT_ONE)
        // Recovery from a broken file still escapes Repeat One.
        assertEquals(b, nextTrack(state, manual = true, recovery = true)?.track)
        assertEquals(b, nextTrack(state.copy(upNextQueue = listOf(b)), manual = true, recovery = true)?.track)
        // Previous still stays put on Repeat One, even with history behind it.
        val played = state.copy(activeTrack = c, playOrder = listOf(a, b, c))
        assertNull(previousDestination(played, c, 1, mutableListOf(b), SmartSessionMemory()))
    }

    @Test fun repeatOneCoverPreviewShowsTheManualDestination() {
        val queued = initial.copy(playbackMode = PlaybackMode.REPEAT_ONE, upNextQueue = listOf(b, c))
        assertEquals(b, queued.songsAhead().first())
        val library = initial.copy(playbackMode = PlaybackMode.REPEAT_ONE, libraryRun = true)
        assertEquals(b, library.songsAhead().first())
        assertTrue(initial.copy(playbackMode = PlaybackMode.REPEAT_ONE).songsAhead().isEmpty())
    }

    @Test fun repeatOneCanSkipAsksTheSameManualDecision() {
        val vm = DazzitViewModel(ApplicationProvider.getApplicationContext())
        vm._uiState.value = initial.copy(playbackMode = PlaybackMode.REPEAT_ONE, upNextQueue = listOf(b))
        assertTrue(vm.canSkip(1))
        vm._uiState.value = initial.copy(playbackMode = PlaybackMode.REPEAT_ONE)
        assertFalse(vm.canSkip(1))
        vm._uiState.value = initial.copy(playbackMode = PlaybackMode.REPEAT_ONE, queue = listOf(a), libraryRun = true)
        assertFalse(vm.canSkip(1))
    }

    @Test fun mixEditorFollowsTheActualNextSongAndDoesNotInventAPairAtTheEnd() {
        val preview = TransitionPreview()
        val memory = SmartSessionMemory()
        val middle = initial.copy(activeTrack = b, settings = initial.settings.copy(queueAutoContinueEnabled = true))
        assertEquals(c, preview.mixTarget(middle, memory))
        assertEquals(a, preview.mixTarget(middle.copy(upNextQueue = listOf(a)), memory))
        assertNull(preview.mixTarget(middle.copy(stopAfterTrackId = b.id), memory))
        assertNull(preview.mixTarget(middle.copy(activeTrack = c), memory))
        assertNull(preview.mixTarget(middle.copy(activeTrack = null), memory))
    }

    @Test fun mixPreviewReservesShuffleButRespectsEditsAndExplicitQueue() {
        val preview = TransitionPreview()
        val memory = SmartSessionMemory()
        for (mode in listOf(PlaybackMode.SHUFFLE, PlaybackMode.SMART_SHUFFLE)) {
            val state = initial.copy(playbackMode = mode)
            val pick = preview.peek(state, a.id, memory)
            assertTrue(pick == b || pick == c)
            repeat(5) { assertEquals(pick, preview.peek(state, a.id, memory)) }
            val other = if (pick == b) c else b
            assertEquals(other, preview.peek(state.copy(upNextQueue = listOf(other)), a.id, memory))
            assertEquals(other, preview.peek(state.copy(queue = listOf(a, other)), a.id, memory))
        }
    }

    @Test fun theSongPromisedInShuffleIsTheOnePlayedAndOnlyOnce() {
        val library = List(40) { a.copy(id = "s$it", title = "Song $it", artist = "Band $it") }
        repeat(20) {
            val flow = MutableStateFlow(initial.copy(queue = library, activeTrack = library[0], playbackMode = PlaybackMode.SHUFFLE))
            val preview = TransitionPreview()
            val promised = preview.peek(flow.value, library[0].id, SmartSessionMemory())
            assertEquals(promised, PlaybackQueue(flow, preview).advance(false, SmartSessionMemory())?.track)
            assertNull(preview.take(flow.value, library[0].id))
        }
    }

    @Test fun sequentialStopsAndManualNextWraps() {
        val end = initial.copy(activeTrack = c)
        assertNull(nextTrack(end))
        assertNull(nextTrack(end, manual = true))
        assertEquals(a, nextTrack(end.copy(libraryRun = true), manual = true)?.track)
        assertEquals(a, nextTrack(end.copy(playbackMode = PlaybackMode.REPEAT_ALL))?.track)
        val shuffle = initial.copy(playbackMode = PlaybackMode.SHUFFLE)
        assertNull(nextTrack(shuffle))
        assertEquals(c, nextTrack(shuffle) { c }?.track)
    }

    @Test fun gainFollowsTrackAndOrderAndBlocksDirectRouting() {
        val tags = a.copy(replayGainTrackDb = -3f, replayGainAlbumDb = -7f)
        val settings = initial.settings.copy(replayGainMode = "AUTO", replayGainPreampDb = 0f)
        val gain = settings.replayGainProfile()
        assertEquals(-7f, gain.trackGain(tags, PlaybackMode.SEQUENTIAL)!!, 0.001f)
        assertEquals(-3f, gain.trackGain(tags, PlaybackMode.SMART_SHUFFLE)!!, 0.001f)
        assertNull(ReplayGainSettings(mode = ReplayGainMode.OFF).trackGain(tags, PlaybackMode.SHUFFLE))
        val state = initial.copy(settings = settings)
        assertTrue(DspChainComposer.changesAudio(false, state.eqPreset, state.dspExtras()))
    }

    @Test fun sharedChainMatchesReferenceAcrossBlocksAndFormatChanges() {
        val preset = PeqEngine.flatDefault().copy(preampDb = -4f)
        val gain = ReplayGainProcessor().apply { configure(true, -3f) }
        val chain = PcmEffects(gain)
        for ((rate, channels) in listOf(44100 to 2, 96000 to 2, 48000 to 1)) {
            val reference = PeqProcessor(preset, rate, channels)
            repeat(2) {
                val samples = FloatArray(128 * channels).apply { this[0] = 0.25f }
                val expected = samples.copyOf()
                reference.processInterleaved(expected)
                gain.processInPlace(expected)
                assertTrue(chain.update(rate, channels, preset, TubeAmpSettings(), R2rDacSettings(), Tuning432Settings()))
                chain.process(samples)
                assertArrayEquals(expected, samples, 0.000001f)
            }
        }
        val clean = floatArrayOf(0.125f, -0.125f)
        val actual = clean.copyOf()
        gain.configure(false, 0f)
        assertFalse(chain.update(48000, 2, null, TubeAmpSettings(), R2rDacSettings(), Tuning432Settings()))
        chain.process(actual)
        assertArrayEquals(clean, actual, 0f)
    }

    @Test fun shuffleNeverFollowsASongWithItsOwnCopy() {
        val songs = List(20) { a.copy(id = "s$it", title = "Song $it", artist = "Band") }
        val library = songs + songs.map { it.copy(id = it.id + "-copy", durationMs = it.durationMs + 500L) }
        val random = kotlin.random.Random(5)
        var memory = SmartSessionMemory()
        var state = initial.copy(queue = library, activeTrack = library[25], playbackMode = PlaybackMode.SMART_SHUFFLE)
        val titles = List(18) {
            memory = memory.recordPlay(state.activeTrack!!)
            state.activeTrack!!.title.also {
                state = state.copy(activeTrack = LibraryShuffle.pick(state, memory, random = random))
            }
        }
        assertEquals(titles.size, titles.toSet().size)
        val pair = listOf(songs[0], songs[0].copy(id = "copy"))
        assertEquals("copy", LibraryShuffle.pick(initial.copy(queue = pair, activeTrack = songs[0]), SmartSessionMemory())?.id)
    }
}
