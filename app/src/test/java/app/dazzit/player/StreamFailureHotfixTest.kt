package app.dazzit.player

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.stream.InnerTubeSession
import app.dazzit.player.stream.InnerTubeSessionExpiredException
import app.dazzit.player.stream.StreamSettings
import app.dazzit.player.stream.SongCache
import app.dazzit.player.stream.Resolver
import app.dazzit.player.stream.YouTubeAccessDenied
import app.dazzit.player.stream.PlaybackAuthOutcome
import app.dazzit.player.stream.PlayerRefusal
import app.dazzit.player.stream.isTerminalProviderRefusal
import app.dazzit.player.stream.playbackAuthOutcome
import app.dazzit.player.stream.playbackFailureMessage
import app.dazzit.player.stream.playbackSessionStale
import app.dazzit.player.stream.StreamFailureAction
import app.dazzit.player.stream.officialYouTubeVideoId
import app.dazzit.player.stream.officialYouTubeWatchUrl
import app.dazzit.player.stream.playerPlayabilityError
import app.dazzit.player.stream.streamFailureAction
import app.dazzit.player.stream.streamFailureDropsTrack
import app.dazzit.player.stream.streamFailureMessage
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.beginTrackSelection
import app.dazzit.player.ui.openStreamInYouTube
import app.dazzit.player.ui.withStreamFailure
import java.io.IOException
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StreamFailureHotfixTest {

    @Test fun retiredResolverUsesAccountCapableDefaultWithoutChangingExplicitChoices() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = app.getSharedPreferences("stream", android.content.Context.MODE_PRIVATE)
        for ((stored, expected) in listOf(
            null to Resolver.InnerTube,
            "NewPipeExtractor" to Resolver.InnerTube,
            "InnerTube" to Resolver.InnerTube,
            "InnerTubeAlt" to Resolver.InnerTubeAlt,
        )) {
            prefs.edit().putString("resolver", stored).putBoolean("fallback", false).commit()
            val settings = SongCache(app).settings
            assertEquals(expected, settings.preferred)
            assertFalse(settings.fallback)
        }
    }

    @Test fun playbackLinksCannotBeReusedAcrossAccountSessions() {
        val session = InnerTubeSession("fixture", "fixture")
        assertSame(session.playbackScope, session.playbackScope)
        assertNotSame(session.playbackScope, session.copy().playbackScope)
    }

    @Test fun explicitRefusalsAreNotRetriedOrReportedAsMissingAccounts() {
        val refused = requireNotNull(playerPlayabilityError(
            JSONObject("""{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Sign in"}}"""),
        ))
        for (failure in listOf(refused, InnerTubeSessionExpiredException(401), YouTubeAccessDenied())) {
            var attempts = 0
            val result = runCatching {
                StreamSettings().resolve<String> {
                    attempts++
                    throw failure
                }
            }
            assertSame(failure, result.exceptionOrNull())
            assertEquals(1, attempts)
        }
        assertTrue(playbackFailureMessage(refused,
            playbackAuthOutcome(refused, savedSessionPresentAtStart = true, staleSession = false)).contains("Sign in"))
        assertFalse(playbackFailureMessage(refused,
            playbackAuthOutcome(refused, savedSessionPresentAtStart = true, staleSession = false)).contains("saved account"))
        assertTrue(playbackFailureMessage(YouTubeAccessDenied(), PlaybackAuthOutcome.SESSION_USED_REFUSED).contains("403"))
        assertTrue(playbackFailureMessage(InnerTubeSessionExpiredException(401), PlaybackAuthOutcome.SESSION_REJECTED).contains("401"))
        val bot = IOException("LOGIN_REQUIRED: Sign in to confirm you're not a bot · PRIVATE")
        val age = IOException("LOGIN_REQUIRED: Sign in to confirm your age")
        assertTrue(playbackFailureMessage(bot, PlaybackAuthOutcome.UNKNOWN).contains("verification"))
        assertFalse(playbackFailureMessage(bot, PlaybackAuthOutcome.UNKNOWN).contains("PRIVATE"))
        assertTrue(playbackFailureMessage(age, PlaybackAuthOutcome.UNKNOWN).contains("age verification"))
    }

    @Test fun signInRefusalsClassifyAsSignIn() {
        assertEquals(
            StreamFailureAction.SIGN_IN_REQUIRED,
            streamFailureAction(IOException("YouTube player: LOGIN_REQUIRED: Please sign in")),
        )
        assertEquals(
            StreamFailureAction.SIGN_IN_REQUIRED,
            streamFailureAction(IOException("Stream unplayable (LOGIN_REQUIRED): Sign in to confirm you're not a bot")),
        )
        assertEquals(
            StreamFailureAction.SIGN_IN_REQUIRED,
            streamFailureAction(IOException("wrapped", IOException("InnerTube session expired (HTTP 401)"))),
        )
    }

    @Test fun unavailableAndNoStreamClassify() {
        // Generic UNPLAYABLE/"Video unavailable" is also a needs-sign-in/blocked
        // refusal (observed for known-playable videos), so it must not drop.
        assertEquals(
            StreamFailureAction.NO_PLAYABLE_STREAM,
            streamFailureAction(IOException("YouTube player: UNPLAYABLE: Video unavailable")),
        )
        assertEquals(
            StreamFailureAction.TRACK_UNAVAILABLE,
            streamFailureAction(IOException("YouTube player: UNPLAYABLE: This video is private")),
        )
        assertEquals(
            StreamFailureAction.NO_PLAYABLE_STREAM,
            streamFailureAction(IOException("No playable stream (cipher-protected formats only)")),
        )
        assertEquals(
            StreamFailureAction.NO_PLAYABLE_STREAM,
            streamFailureAction(IOException("No playable stream")),
        )
        assertEquals(StreamFailureAction.UNKNOWN, streamFailureAction(IOException("boom")))
    }

    @Test fun ageRefusalsAreRecoverableSignInCase() {
        assertEquals(
            StreamFailureAction.SIGN_IN_REQUIRED,
            streamFailureAction(IOException("Content is age-restricted")),
        )
        assertEquals(
            StreamFailureAction.SIGN_IN_REQUIRED,
            streamFailureAction(IOException("YouTube player: LOGIN_REQUIRED: Sign in to confirm your age")),
        )
    }

    @Test fun onlyConfirmedUnavailableDropsTheTrack() {
        assertTrue(streamFailureDropsTrack(StreamFailureAction.TRACK_UNAVAILABLE))
        assertFalse(streamFailureDropsTrack(StreamFailureAction.SIGN_IN_REQUIRED))
        assertFalse(streamFailureDropsTrack(StreamFailureAction.NO_PLAYABLE_STREAM))
        assertFalse(streamFailureDropsTrack(StreamFailureAction.UNKNOWN))
        // And the classifier agrees for representative failures.
        assertFalse(streamFailureDropsTrack(streamFailureAction(IOException("UNPLAYABLE: Video unavailable"))))
        assertTrue(streamFailureDropsTrack(streamFailureAction(IOException("UNPLAYABLE: This video is private"))))
        assertFalse(streamFailureDropsTrack(streamFailureAction(IOException("No playable stream"))))
        assertFalse(streamFailureDropsTrack(streamFailureAction(IOException("boom"))))
    }

    @Test fun signInMessageIsActionableAndNeverBlamesAddons() {
        val msg = streamFailureMessage(StreamFailureAction.SIGN_IN_REQUIRED)
        assertTrue(msg.contains("Sign in"))
        assertFalse(msg.lowercase().contains("addon"))
        assertFalse(streamFailureMessage(StreamFailureAction.UNKNOWN).lowercase().contains("addon"))
    }

    @Test fun playabilityErrorSurfacesStatusAndReason() {
        val refused = playerPlayabilityError(
            JSONObject("""{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Please sign in"}}""")
        )
        assertNotNull(refused)
        assertTrue(refused!!.message!!.contains("LOGIN_REQUIRED"))
        assertTrue(refused.message!!.contains("Please sign in"))
        assertEquals(StreamFailureAction.SIGN_IN_REQUIRED, streamFailureAction(refused))

        val unplayable = playerPlayabilityError(
            JSONObject("""{"playabilityStatus":{"status":"UNPLAYABLE","reason":"Video unavailable"}}""")
        )
        assertEquals(StreamFailureAction.NO_PLAYABLE_STREAM, streamFailureAction(unplayable!!))
    }

    @Test fun resolvePreservesSignInFailureOverGenericFallback() {
        val failure = runCatching {
            app.dazzit.player.stream.StreamSettings(fallback = true).resolve<String> { resolver ->
                when (resolver) {
                    app.dazzit.player.stream.Resolver.InnerTube ->
                        throw IOException("InnerTube session expired (HTTP 401)")
                    else -> throw IOException("YouTube player: UNPLAYABLE: Video unavailable")
                }
            }
        }.exceptionOrNull()
        assertNotNull(failure)
        assertEquals(StreamFailureAction.SIGN_IN_REQUIRED, streamFailureAction(failure!!))
    }

    @Test fun officialWatchUrlOnlyForValidIds() {
        assertEquals("aqz-KE-bpKQ", officialYouTubeVideoId("aqz-KE-bpKQ"))
        assertEquals("aqz-KE-bpKQ", officialYouTubeVideoId("  aqz-KE-bpKQ "))
        assertEquals(
            "https://music.youtube.com/watch?v=aqz-KE-bpKQ",
            officialYouTubeWatchUrl("aqz-KE-bpKQ"),
        )
        for (bad in listOf(null, "", "short", "aqz-KE-bpKQextra", "bad id!2345", "../etc/passwd")) {
            assertNull(officialYouTubeVideoId(bad))
            assertNull(officialYouTubeWatchUrl(bad))
        }
    }

    @Test fun officialFallbackLaunchesOnlyOnUserTapAndKeepsQueueState() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = DazzitViewModel(app)
        awaitStartup(vm)
        val shadow = Shadows.shadowOf(app)

        // Offering the fallback must launch nothing by itself.
        vm._uiState.update { it.withStreamFailure(StreamFailureAction.NO_PLAYABLE_STREAM, "aqz-KE-bpKQ") }
        assertEquals("aqz-KE-bpKQ", vm.uiState.value.currentYouTubeOffer?.videoId)
        assertNull(shadow.nextStartedActivity)

        val queueBefore = vm.uiState.value.queue
        val activeBefore = vm.uiState.value.activeTrack
        val playingBefore = vm.uiState.value.isPlaying

        val offer = requireNotNull(vm.uiState.value.currentYouTubeOffer)
        vm.openStreamInYouTube(offer)
        vm.openStreamInYouTube(offer)

        val intent = shadow.nextStartedActivity
        assertNotNull(intent)
        assertNull(shadow.nextStartedActivity)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("https://music.youtube.com/watch?v=aqz-KE-bpKQ", intent.data.toString())
        // Queue/active/playing untouched; offer consumed; status is truthful.
        assertEquals(queueBefore, vm.uiState.value.queue)
        assertEquals(activeBefore, vm.uiState.value.activeTrack)
        assertEquals(playingBefore, vm.uiState.value.isPlaying)
        assertNull(vm.uiState.value.currentYouTubeOffer?.videoId)
        assertTrue(vm.uiState.value.transientStatus!!.contains("YouTube Music"))
        assertTrue(vm.uiState.value.transientStatus!!.contains("not in Dazz It"))
    }

    @Test fun newSelectionInvalidatesStaleOfficialOffer() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = DazzitViewModel(app)
        awaitStartup(vm)
        val shadow = Shadows.shadowOf(app)

        // Refusal for track A offers A. Selecting track B goes through the
        // production entry transition used first by choose(); the stale offer
        // must be gone and must not launch anything.
        vm._uiState.update { it.withStreamFailure(StreamFailureAction.NO_PLAYABLE_STREAM, "aqz-KE-bpKQ") }
        assertEquals("aqz-KE-bpKQ", vm.uiState.value.currentYouTubeOffer?.videoId)
        val oldOffer = requireNotNull(vm.uiState.value.currentYouTubeOffer)
        vm.beginTrackSelection()
        assertNull(vm.uiState.value.currentYouTubeOffer?.videoId)
        vm.openStreamInYouTube(oldOffer)
        assertNull(shadow.nextStartedActivity)

        // Status replacement through the production setter also invalidates.
        vm._uiState.update { it.withStreamFailure(StreamFailureAction.NO_PLAYABLE_STREAM, "aqz-KE-bpKQ") }
        val nextOffer = requireNotNull(vm.uiState.value.currentYouTubeOffer)
        vm.setTransientStatus("Loading song…")
        assertNull(vm.uiState.value.currentYouTubeOffer?.videoId)
        vm.openStreamInYouTube(nextOffer)
        assertNull(shadow.nextStartedActivity)
    }

    @Test fun delayedDismissChecksTheLiveEventInsideTheViewModel() {
        val vm = DazzitViewModel(ApplicationProvider.getApplicationContext<Application>())
        awaitStartup(vm)
        vm.setTransientStatus("Saved")
        val timer = requireNotNull(vm.uiState.value.statusEvent)
        vm.setTransientStatus("Saved")
        vm.clearTransientStatus(timer)
        assertEquals("Saved", vm.uiState.value.transientStatus)

        val reason = StreamFailureAction.NO_PLAYABLE_STREAM
        vm._uiState.update { it.withStreamFailure(reason, "aaaaaaaaaaa") }
        val pinned = requireNotNull(vm.uiState.value.statusEvent)
        vm._uiState.update { it.withStreamFailure(reason, "aaaaaaaaaaa") }
        val replacement = requireNotNull(vm.uiState.value.statusEvent)
        vm.clearTransientStatus(pinned)
        assertSame(replacement, vm.uiState.value.statusEvent)
        assertSame(requireNotNull(replacement.offer), vm.uiState.value.currentYouTubeOffer)
        vm.clearTransientStatus(replacement)
        assertNull(vm.uiState.value.transientStatus)
        assertNull(vm.uiState.value.currentYouTubeOffer)
    }

    @Test fun oldTapCannotOpenAnotherTrackOrReplaceAnUnrelatedStatus() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = DazzitViewModel(app)
        awaitStartup(vm)
        val shadow = Shadows.shadowOf(app)
        val reason = StreamFailureAction.NO_PLAYABLE_STREAM
        vm._uiState.update { it.withStreamFailure(reason, "aaaaaaaaaaa") }
        val first = requireNotNull(vm.uiState.value.currentYouTubeOffer)
        vm._uiState.update { it.withStreamFailure(reason, "bbbbbbbbbbb") }
        val second = requireNotNull(vm.uiState.value.currentYouTubeOffer)
        vm.openStreamInYouTube(first)
        assertNull(shadow.nextStartedActivity)
        assertSame(second, vm.uiState.value.currentYouTubeOffer)

        // This real action replaces the pill via copy(), bypassing setTransientStatus.
        vm.toggleStopAfterTrack("local")
        val status = vm.uiState.value.transientStatus
        assertNull(vm.uiState.value.currentYouTubeOffer)
        vm.openStreamInYouTube(second)
        assertNull(shadow.nextStartedActivity)
        assertEquals(status, vm.uiState.value.transientStatus)
    }

    @Test fun officialFallbackInvalidIdClearsPreviousOffer() {
        val reason = StreamFailureAction.NO_PLAYABLE_STREAM
        val state = app.dazzit.player.ui.DazzitUiState().withStreamFailure(reason, "aqz-KE-bpKQ")
        assertNotNull(state.currentYouTubeOffer)
        for (id in listOf(null, "not-a-valid-id!")) {
            assertNull(state.withStreamFailure(reason, id).currentYouTubeOffer)
        }
    }

    private fun awaitStartup(vm: DazzitViewModel, timeoutMs: Long = 3_000L) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!vm.uiState.value.isStartupReady && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper(16L, java.util.concurrent.TimeUnit.MILLISECONDS)
            Thread.sleep(10L)
        }
    }

    @Test fun authOutcomeDistinguishesUsedGuestStaleAndUnknown() {
        val used = PlayerRefusal("YouTube player: LOGIN_REQUIRED: Please sign in", usedSavedSession = true)
        assertEquals(PlaybackAuthOutcome.SESSION_USED_REFUSED,
            playbackAuthOutcome(used, savedSessionPresentAtStart = true, staleSession = false))
        assertTrue(playbackFailureMessage(used, PlaybackAuthOutcome.SESSION_USED_REFUSED).contains("saved account used"))

        val guest = PlayerRefusal("YouTube player: LOGIN_REQUIRED: Please sign in", usedSavedSession = false)
        assertEquals(PlaybackAuthOutcome.GUEST,
            playbackAuthOutcome(guest, savedSessionPresentAtStart = true, staleSession = false))
        val guestMessage = playbackFailureMessage(guest, PlaybackAuthOutcome.GUEST)
        assertTrue(guestMessage.contains("Sign in"))
        assertFalse(guestMessage.contains("saved account"))

        // No saved session at start: every attempt was guest, whatever the type.
        assertEquals(PlaybackAuthOutcome.GUEST,
            playbackAuthOutcome(IOException("boom"), savedSessionPresentAtStart = false, staleSession = false))
        // Unattributed typed refusals with a saved session stay unknown.
        assertEquals(PlaybackAuthOutcome.UNKNOWN,
            playbackAuthOutcome(PlayerRefusal("YouTube player: LOGIN_REQUIRED: Please sign in"),
                savedSessionPresentAtStart = true, staleSession = false))
        // A rejected (401) session is distinct from merely used.
        assertEquals(PlaybackAuthOutcome.SESSION_REJECTED,
            playbackAuthOutcome(IOException("wrap", InnerTubeSessionExpiredException(401)),
                savedSessionPresentAtStart = true, staleSession = false))
        // Wrapped guest 403 stays guest.
        assertEquals(PlaybackAuthOutcome.GUEST,
            playbackAuthOutcome(IOException("wrap", YouTubeAccessDenied(403, usedSavedSession = false)),
                savedSessionPresentAtStart = true, staleSession = false))
        // Stale wins over every attribution.
        assertEquals(PlaybackAuthOutcome.STALE_SESSION,
            playbackAuthOutcome(used, savedSessionPresentAtStart = true, staleSession = true))
        assertFalse(playbackFailureMessage(used, PlaybackAuthOutcome.STALE_SESSION).contains("saved account"))
        assertFalse(playbackFailureMessage(used, PlaybackAuthOutcome.UNKNOWN).contains("saved account"))
    }

    @Test fun staleSessionDetectionUsesPresenceAndCredentialsOnly() {
        val session = InnerTubeSession("fixture-cookie", "fixture-sapisid")
        assertFalse(playbackSessionStale(null, null))
        assertFalse(playbackSessionStale(session, session.copy(accountName = "New Name")))
        assertTrue(playbackSessionStale(session, null))
        assertTrue(playbackSessionStale(null, session))
        assertTrue(playbackSessionStale(session, InnerTubeSession("other-cookie", "fixture-sapisid")))
        assertTrue(playbackSessionStale(session, InnerTubeSession("fixture-cookie", "other-sapisid")))
    }

    @Test fun wrappedRefusalsAreTerminalAndNeverFallBack() {
        val wrapped = IOException("wrap", YouTubeAccessDenied(403, usedSavedSession = false))
        assertTrue(wrapped.isTerminalProviderRefusal())
        assertTrue(IOException("wrap", PlayerRefusal("YouTube player: LOGIN_REQUIRED: Please sign in")).isTerminalProviderRefusal())
        assertTrue(IOException("wrap", InnerTubeSessionExpiredException(401)).isTerminalProviderRefusal())
        assertFalse(IOException("InnerTube HTTP 500").isTerminalProviderRefusal())
        assertFalse(IOException("No playable stream (cipher-protected formats only)").isTerminalProviderRefusal())

        var attempts = 0
        val failure = runCatching {
            StreamSettings(fallback = true).resolve<String> { attempts++; throw wrapped }
        }.exceptionOrNull()
        assertSame(wrapped, failure)
        assertEquals(1, attempts)
    }

    @Test fun fallbackRefusalIsSurfacedWhenPrimaryFailsTransiently() {
        val primary = IOException("InnerTube HTTP 500")
        val refused = PlayerRefusal("YouTube player: LOGIN_REQUIRED: Please sign in", usedSavedSession = false)
        var attempts = 0
        val failure = runCatching {
            StreamSettings(fallback = true).resolve<String> { resolver ->
                attempts++
                throw if (resolver == Resolver.InnerTube) primary else refused
            }
        }.exceptionOrNull()
        assertSame(refused, failure)
        assertEquals(2, attempts)
    }

    @Test fun playabilityErrorPassesOkResponses() {
        assertNull(playerPlayabilityError(JSONObject("""{"playabilityStatus":{"status":"OK"}}""")))
        assertNull(playerPlayabilityError(JSONObject("""{}""")))
    }
}
