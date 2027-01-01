package app.dazzit.player.ui.screens

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.media.SoundPool
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.QueueMusic
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.dazzit.player.R
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.canPlayOffline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import uniffi.dazzit_core.RustSnippetPlayer
import java.io.File
import java.net.URLEncoder
import java.nio.ByteOrder
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/**
 * Prevents Android media notification / lock screen controls from spoiling the currently playing
 * track while the user is inside the Iz Dazz It? guessing game.
 */
internal object IzDazzItNotificationGuard {
    @Volatile
    var active: Boolean = false
}

enum class IzDazzItMode(
    val title: String,
    val subtitle: String,
    val badge: String,
    val accent: Color,
    val icon: ImageVector,
) {
    LOCAL(
        title = "Local Library",
        subtitle = "Songs saved on this device",
        badge = "Offline",
        accent = Color(0xFF38BDF8),
        icon = Icons.Outlined.LibraryMusic,
    ),
    MIXED_PLAYLISTS(
        title = "Mixed Playlists",
        subtitle = "Local + online playlist tracks",
        badge = "Mixed",
        accent = Color(0xFFA78BFA),
        icon = Icons.Outlined.QueueMusic,
    ),
    ONLINE_PLAYLISTS(
        title = "Online Playlists",
        subtitle = "Streaming tracks from playlists & likes",
        badge = "Online",
        accent = Color(0xFF34D399),
        icon = Icons.Outlined.CloudQueue,
    ),
    PUBLIC_DATABASE(
        title = "Public Song DB",
        subtitle = "Fast 30s studio previews across eras & genres",
        badge = "Global",
        accent = Color(0xFFFBBF24),
        icon = Icons.Outlined.Public,
    ),
}

internal data class QuizTrack(
    val title: String,
    val artist: String,
    val album: String,
    val artworkUrl: String? = null,
    val previewUrl: String? = null,
    val libraryTrack: LibraryTrack? = null,
)

internal fun LibraryTrack.isLocalSource(): Boolean = !isReferenceTone && canPlayOffline()

internal fun availableQuizModes(localOnly: Boolean): List<IzDazzItMode> =
    if (localOnly) listOf(IzDazzItMode.LOCAL) else IzDazzItMode.entries

internal fun isCorrectGuess(guess: String, target: QuizTrack): Boolean =
    izMatchesTitle(guess, target.title, target.artist)

private val PUBLIC_DB_QUERIES = listOf(
    "classic rock hits", "pop hits 2010s", "pop hits 2020s", "pop hits 2000s",
    "pop hits 90s", "80s synth pop", "70s disco hits", "indie alternative",
    "hip hop classics", "rap hits 2010s", "modern rap", "japanese pop",
    "anime opening", "kpop hits", "electronic dance", "house music",
    "dubstep bass", "r&b soul classics", "modern rnb", "synthwave retrowave",
    "jazz standards", "lo-fi beats", "metal classics", "punk rock 2000s",
    "emo rock", "country hits", "latin pop", "reggaeton hits",
    "soundtrack scores", "city pop japan", "dream pop", "shoegaze",
    "funk classics", "disco", "acoustic folk", "britpop",
    "grunge 90s", "afrobeats", "vocaloid", "jrock",
)

private val quizHttpClient by lazy {
    OkHttpClient.Builder()
        .dns(app.dazzit.player.net.SecureDns)
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()
}

internal val DAILY_DISPLAY_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())

internal fun formatDailyDate(dayKey: String): String =
    runCatching { LocalDate.parse(dayKey).format(DAILY_DISPLAY_FORMATTER) }.getOrDefault(dayKey)

private const val PREFS_NAME = "iz_dazz_it_prefs"
private const val KEY_DAILY_STARTED_DATE = "daily_started_date"
private const val KEY_DAILY_ATTEMPT_STATE = "daily_attempt_state"
private const val KEY_DAILY_BEST_DATE = "daily_best_date"
private const val KEY_DAILY_BEST_COMPLETED = "daily_best_completed"
private const val KEY_DAILY_BEST_SCORE = "daily_best_score"
private const val KEY_DAILY_BEST_CORRECT = "daily_best_correct"
private const val KEY_DAILY_BEST_ROUNDS = "daily_best_rounds"
private const val KEY_DAILY_BEST_STREAK = "daily_best_streak"
private const val KEY_DAILY_BEST_GRADE = "daily_best_grade"
private const val KEY_DAILY_BEST_HISTORY = "daily_best_history"
private const val KEY_BEST_GRADE = "best_grade"
private const val KEY_PREVIEW_CLIP_MODE = "preview_clip_mode"
private const val KEY_SFX_MUTED = "sfx_muted"

private const val PREVIEW_CACHE_DIR = "iz_preview_cache"
private const val MAX_CACHE_FILES = 16
private const val MAX_CACHE_BYTES = 40L * 1024L * 1024L
private const val RUST_WINDOW_MS = 32_000UL
private const val EXIT_ARM_DURATION_MS = 5_000L

private fun readDailyBest(prefs: SharedPreferences, dayKey: String): IzDailyBest? {
    if (prefs.getString(KEY_DAILY_BEST_DATE, null) != dayKey) return null
    if (!prefs.getBoolean(KEY_DAILY_BEST_COMPLETED, false)) return null
    val history = prefs.getString(KEY_DAILY_BEST_HISTORY, "").orEmpty()
        .split(',')
        .mapNotNull { it.trim().toIntOrNull() }
    return IzDailyBest(
        date = dayKey,
        score = prefs.getInt(KEY_DAILY_BEST_SCORE, 0),
        correct = prefs.getInt(KEY_DAILY_BEST_CORRECT, 0),
        rounds = prefs.getInt(KEY_DAILY_BEST_ROUNDS, 0),
        bestStreak = prefs.getInt(KEY_DAILY_BEST_STREAK, 0),
        grade = prefs.getString(KEY_DAILY_BEST_GRADE, "—") ?: "—",
        history = history,
    )
}

private fun isBetterDailyBest(candidate: IzDailyBest, existing: IzDailyBest?): Boolean {
    if (existing == null) return true
    if (candidate.score != existing.score) return candidate.score > existing.score
    if (candidate.correct != existing.correct) return candidate.correct > existing.correct
    return candidate.bestStreak > existing.bestStreak
}

private fun SharedPreferences.Editor.putDailyBest(best: IzDailyBest) {
    putString(KEY_DAILY_BEST_DATE, best.date)
        .putBoolean(KEY_DAILY_BEST_COMPLETED, true)
        .putInt(KEY_DAILY_BEST_SCORE, best.score)
        .putInt(KEY_DAILY_BEST_CORRECT, best.correct)
        .putInt(KEY_DAILY_BEST_ROUNDS, best.rounds)
        .putInt(KEY_DAILY_BEST_STREAK, best.bestStreak)
        .putString(KEY_DAILY_BEST_GRADE, best.grade)
        .putString(KEY_DAILY_BEST_HISTORY, best.history.joinToString(","))
}

private fun releaseMediaPlayer(mp: MediaPlayer) {
    runCatching { mp.setOnPreparedListener(null) }
    runCatching { mp.setOnErrorListener(null) }
    runCatching { if (mp.isPlaying) mp.stop() }
    runCatching { mp.reset() }
    runCatching { mp.release() }
}

private fun releaseAudioTrack(track: AudioTrack) {
    runCatching {
        if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
            track.pause()
            track.flush()
            track.stop()
        }
    }
    runCatching { track.release() }
}

/**
 * Clean-room procedural SFX player backed by Android [SoundPool].
 * Plays freshly synthesized SFX files in `res/raw/sfx_iz_*` (WAV/Ogg Vorbis).
 */
internal class IzSfxPlayer(context: Context, initialMuted: Boolean) {
    @Volatile
    var muted: Boolean = initialMuted

    private var pool: SoundPool? = runCatching {
        SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .build()
    }.getOrNull()

    private val loadedIds = mutableMapOf<Int, Int>()

    init {
        val sp = pool
        if (sp != null) {
            val resList = listOf(
                R.raw.sfx_iz_tap,
                R.raw.sfx_iz_skip,
                R.raw.sfx_iz_wrong,
                R.raw.sfx_iz_win_god,
                R.raw.sfx_iz_win_insane,
                R.raw.sfx_iz_win_fast,
                R.raw.sfx_iz_win_mid,
                R.raw.sfx_iz_win_clutch,
                R.raw.sfx_iz_recap_mythic,
                R.raw.sfx_iz_recap_perfect,
                R.raw.sfx_iz_recap_great,
                R.raw.sfx_iz_recap_clutch,
                R.raw.sfx_iz_recap_zero,
            )
            for (res in resList) {
                runCatching {
                    loadedIds[res] = sp.load(context, res, 1)
                }
            }
        }
    }

    private fun play(resId: Int, volume: Float = 0.85f) {
        if (muted) return
        val sp = pool ?: return
        val sampleId = loadedIds[resId] ?: return
        if (sampleId <= 0) return
        runCatching {
            sp.play(sampleId, volume, volume, 1, 0, 1.0f)
        }
    }

    fun playTap() = play(R.raw.sfx_iz_tap, 0.55f)
    fun playSkip() = play(R.raw.sfx_iz_skip, 0.68f)
    fun playWrong() = play(R.raw.sfx_iz_wrong, 0.78f)

    fun playWin(tier: IzCelebrationTier) = when (tier) {
        IzCelebrationTier.MYTHIC -> play(R.raw.sfx_iz_win_god, 0.92f)
        IzCelebrationTier.INSANE -> play(R.raw.sfx_iz_win_insane, 0.88f)
        IzCelebrationTier.FAST -> play(R.raw.sfx_iz_win_fast, 0.82f)
        IzCelebrationTier.MID -> play(R.raw.sfx_iz_win_mid, 0.78f)
        IzCelebrationTier.CLUTCH -> play(R.raw.sfx_iz_win_clutch, 0.80f)
    }

    fun playRecap(tier: IzRecapTier) = when (tier) {
        IzRecapTier.GODLIKE, IzRecapTier.SUB_SECOND_SAVANT -> play(R.raw.sfx_iz_recap_mythic, 0.92f)
        IzRecapTier.PERFECT_SNIPER, IzRecapTier.PERFECT -> play(R.raw.sfx_iz_recap_perfect, 0.88f)
        IzRecapTier.GREAT -> play(R.raw.sfx_iz_recap_great, 0.84f)
        IzRecapTier.BUZZER_SWEEP, IzRecapTier.CLUTCH_PARTIAL -> play(R.raw.sfx_iz_recap_clutch, 0.82f)
        IzRecapTier.ZERO -> play(R.raw.sfx_iz_recap_zero, 0.78f)
    }

    fun release() {
        val sp = pool
        pool = null
        loadedIds.clear()
        runCatching { sp?.release() }
    }
}

private data class PreparedAudioInfo(
    val nativeReady: Boolean,
    val key: String,
    val sampleRate: Int,
    val channels: Int,
    val loadedMs: Long,
    val audibleOffsetMs: Long,
    val trackDurationMs: Long,
    val resolvedFilePath: String? = null,
    val searchStartMs: Long = 0L,
)

/**
 * Survives screen rotation so **Iz Dazz It?** never closes, never loses round/score state,
 * never forfeits an active Daily run on orientation change, and keeps the pre-decoded
 * [RustSnippetPlayer] PCM buffer warm across layout transitions.
 */
internal class IzDazzItViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext: Context = application.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val previewCacheDir: File = File(appContext.cacheDir, PREVIEW_CACHE_DIR)

    // Dialog & launcher state (owned here so rotation never dismisses the game!)
    var showSplash by mutableStateOf(false)
    var showGame by mutableStateOf(false)
    var logoOrigin by mutableStateOf(Offset.Unspecified)

    // Daily anti-cheat & stats
    var activeDayKey by mutableStateOf(LocalDate.now().toString())
    var dailyAttemptState by mutableStateOf(IzDailyAttemptState.NOT_STARTED)
    var dailyIsScoredRun by mutableStateOf(false)
    var dailyNotice by mutableStateOf<String?>(null)
    var dailyBest by mutableStateOf<IzDailyBest?>(null)
    var bestGrade by mutableStateOf(prefs.getString(KEY_BEST_GRADE, "—") ?: "—")

    // Active game state
    var selectedMode by mutableStateOf<IzDazzItMode?>(null)
    var isDailyMode by mutableStateOf(false)
    var pool by mutableStateOf<List<QuizTrack>>(emptyList())
    var reservePool by mutableStateOf<List<QuizTrack>>(emptyList())
    var suggestionPool by mutableStateOf<List<QuizTrack>>(emptyList())
    var roundIndex by mutableIntStateOf(0)
    var stepIndex by mutableIntStateOf(0)
    var session by mutableStateOf(IzSession())
    var guessHistory by mutableStateOf<List<String>>(emptyList())
    var guessText by mutableStateOf("")
    var feedback by mutableStateOf<String?>(null)
    var revealed by mutableStateOf(false)
    var roundScored by mutableStateOf(false)
    var lastRoundWon by mutableStateOf(false)
    var lastRoundPoints by mutableStateOf<Int?>(null)
    var winningSlotIndex by mutableIntStateOf(-1)
    var lastWinningTier by mutableStateOf(IzCelebrationTier.MID)
    var sessionComplete by mutableStateOf(false)
    var isNewDailyBest by mutableStateOf(false)
    private var savedClipMode by mutableStateOf(prefs.getBoolean(KEY_PREVIEW_CLIP_MODE, true))
    internal var challengeHook by mutableStateOf<Boolean?>(null)
        private set
    val previewClipMode: Boolean get() = challengeHook ?: savedClipMode

    /** The accepted challenge being played. Its songs, order and starting point stay fixed. */
    internal var rival by mutableStateOf<app.dazzit.player.share.SongChallenge?>(null)
        private set

    // Audio & loading state
    var isLoadingPool by mutableStateOf(false)
    var isPreparingRound by mutableStateOf(false)
    var isRoundAudioReady by mutableStateOf(false)
    var isBuffering by mutableStateOf(false)
    var isPlayingSnippet by mutableStateOf(false)
    var activePlaybackMs by mutableLongStateOf(0L)
    var activeClipProgress by mutableFloatStateOf(0f)

    // Exit confirm & dopamine FX signals
    var exitArmed by mutableStateOf(false)
    var sfxMuted by mutableStateOf(prefs.getBoolean(KEY_SFX_MUTED, false))
    var wrongShakeToken by mutableIntStateOf(0)
    var winBurstToken by mutableIntStateOf(0)
    var skipPulseToken by mutableIntStateOf(0)
    var recapRevealToken by mutableIntStateOf(0)

    val sfx: IzSfxPlayer = IzSfxPlayer(appContext, sfxMuted)

    val currentTrack: QuizTrack?
        get() = pool.getOrNull(roundIndex)

    val isActiveGameplay: Boolean
        get() = selectedMode != null && !sessionComplete && !isLoadingPool && currentTrack != null

    val currentGrade: String
        get() = gradeForSession(session)

    // Confine construction, playback, polling and disposal to the same serial queue.
    private val snippetDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val rustPlayer = lazy(LazyThreadSafetyMode.NONE) {
        try {
            RustSnippetPlayer()
        } catch (_: LinkageError) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }
    private val existingPlayer: RustSnippetPlayer?
        get() = if (rustPlayer.isInitialized()) rustPlayer.value else null

    private var preparedInfo: PreparedAudioInfo? = null
    private val audibleStartCache = mutableMapOf<String, Long>()
    private var fallbackMediaPlayer: MediaPlayer? = null
    private var snippetUsingLibrary = false

    @Volatile
    private var snippetToken: Long = 0L

    @Volatile
    private var loadToken: Long = 0L

    private var prepareKey: String? = null

    private var prepareJob: Job? = null
    private var snippetJob: Job? = null
    private var audibleLookupJob: Job? = null
    private var bufferWatchdogJob: Job? = null
    private var loadModeJob: Job? = null
    private var exitArmJob: Job? = null

    private var stopLibraryCallback: (() -> Unit)? = null

    init {
        refreshDailyState(LocalDate.now().toString())
    }

    fun openSplash() {
        refreshDailyState(LocalDate.now().toString())
        showSplash = true
    }

    fun revealGameFromSplash() {
        showGame = true
    }

    fun finishSplash() {
        showSplash = false
    }

    fun toggleSfxMuted() {
        sfxMuted = !sfxMuted
        sfx.muted = sfxMuted
        prefs.edit().putBoolean(KEY_SFX_MUTED, sfxMuted).apply()
        if (!sfxMuted) sfx.playTap()
    }

    fun disarmExit() {
        exitArmJob?.cancel()
        exitArmJob = null
        exitArmed = false
    }

    fun armExit() {
        if (exitArmed) return
        sfx.playTap()
        exitArmJob?.cancel()
        exitArmed = true
        exitArmJob = viewModelScope.launch {
            delay(EXIT_ARM_DURATION_MS)
            exitArmed = false
            exitArmJob = null
        }
    }

    /**
     * Shared entry point for top-right exit button, BackHandler, and Dialog dismiss.
     * Returns true if the caller should fire an "armed" haptic, false if confirmed/closed immediately.
     */
    fun handleExitOrBackTrigger(onStopLibrary: () -> Unit): Boolean {
        if (isActiveGameplay) {
            if (!exitArmed) {
                armExit()
                return true
            }
            confirmExitToLobby(onStopLibrary)
            return false
        }
        if (selectedMode != null) {
            exitToLobby(onStopLibrary)
        } else {
            closeGame(onStopLibrary)
        }
        return false
    }

    fun confirmExitToLobby(onStopLibrary: () -> Unit) {
        disarmExit()
        val nextState = IzDailyAttemptPolicy.confirmExit(
            currentState = dailyAttemptState,
            isDailyMode = isDailyMode,
            isScoredRun = dailyIsScoredRun,
        )
        if (nextState != dailyAttemptState) {
            dailyAttemptState = nextState
            prefs.edit()
                .putString(KEY_DAILY_STARTED_DATE, activeDayKey)
                .putString(KEY_DAILY_ATTEMPT_STATE, nextState.name)
                .commit()
            dailyNotice = IzDailyAttemptPolicy.FORFEIT_NOTICE
        }
        exitToLobby(onStopLibrary)
    }

    fun refreshDailyState(todayKey: String = LocalDate.now().toString()) {
        activeDayKey = todayKey
        val storedDate = prefs.getString(KEY_DAILY_STARTED_DATE, null)
        val storedState = IzDailyAttemptState.fromStored(prefs.getString(KEY_DAILY_ATTEMPT_STATE, null))
        val check = IzDailyAttemptPolicy.resolveForLobby(storedDate, storedState, todayKey)
        dailyAttemptState = check.state
        dailyNotice = check.notice
        if (check.didForfeitOnReopen) {
            prefs.edit()
                .putString(KEY_DAILY_STARTED_DATE, todayKey)
                .putString(KEY_DAILY_ATTEMPT_STATE, IzDailyAttemptState.FORFEITED.name)
                .commit()
        }
        dailyBest = readDailyBest(prefs, todayKey)
    }

    fun resetRoundAndSessionState() {
        disarmExit()
        roundIndex = 0
        stepIndex = 0
        session = IzSession()
        guessHistory = emptyList()
        guessText = ""
        revealed = false
        roundScored = false
        lastRoundWon = false
        lastRoundPoints = null
        winningSlotIndex = -1
        sessionComplete = false
        isNewDailyBest = false
        feedback = null
        isRoundAudioReady = false
        isPreparingRound = false
        preparedInfo = null
    }

    fun startDailyChallenge(
        localById: Map<String, LibraryTrack>,
        onStopLibrary: () -> Unit,
    ) {
        stopLibraryCallback = onStopLibrary
        stopSnippet(onStopLibrary)
        loadToken += 1L
        loadModeJob?.cancel()
        loadModeJob = null
        clearPreparedAudioAsync()

        val today = LocalDate.now().toString()
        refreshDailyState(today)
        val storedDate = prefs.getString(KEY_DAILY_STARTED_DATE, null)
        val storedState = IzDailyAttemptState.fromStored(prefs.getString(KEY_DAILY_ATTEMPT_STATE, null))
        val (nextState, isScored) = IzDailyAttemptPolicy.beginAttempt(storedDate, storedState, today)

        val dailyIds = if (localById.isEmpty()) emptyList() else izDailyOrder(localById.keys.toList(), today)
        val dailyTracks = dailyIds.mapNotNull { localById[it] }.map {
            QuizTrack(it.title, it.artist, it.album, libraryTrack = it)
        }

        if (dailyTracks.isNotEmpty() && isScored) {
            // Only a durable IN_PROGRESS marker grants a scored attempt.
            dailyIsScoredRun = prefs.edit()
                .putString(KEY_DAILY_STARTED_DATE, today)
                .putString(KEY_DAILY_ATTEMPT_STATE, IzDailyAttemptState.IN_PROGRESS.name)
                .commit()
            if (dailyIsScoredRun) {
                dailyAttemptState = IzDailyAttemptState.IN_PROGRESS
                dailyNotice = null
            } else {
                dailyNotice = "Couldn’t save today’s attempt. Practice only."
            }
        } else {
            dailyAttemptState = nextState
            dailyIsScoredRun = false
        }

        challengeHook = null
        rival = null
        isDailyMode = true
        selectedMode = IzDazzItMode.LOCAL
        resetRoundAndSessionState()
        isLoadingPool = false
        pool = dailyTracks
        reservePool = emptyList()
        suggestionPool = localById.values.map { QuizTrack(it.title, it.artist, it.album, libraryTrack = it) }
        if (dailyTracks.isEmpty()) {
            feedback = "No local tracks found yet. Scan a folder first."
        } else {
            prepareCurrentRoundAudio()
        }
    }

    fun startMode(
        mode: IzDazzItMode,
        localTracks: List<LibraryTrack>,
        customPlaylists: List<CustomPlaylist>,
        onlineFallbackTracks: List<LibraryTrack>,
        localOnly: Boolean,
        innerTubeSession: app.dazzit.player.stream.InnerTubeSession?,
        onStopLibrary: () -> Unit,
        localChallengeHook: Boolean? = null,
        challenge: app.dazzit.player.share.SongChallenge? = null,
        challengeSongs: List<LibraryTrack> = emptyList(),
    ) {
        if (mode !in availableQuizModes(localOnly)) return
        rival = challenge.takeIf { mode == IzDazzItMode.LOCAL && challengeSongs.isNotEmpty() }
        val fixedSongs = challengeSongs.takeIf { rival != null }
        challengeHook = (rival?.hook ?: localChallengeHook).takeIf { mode == IzDazzItMode.LOCAL }
        stopLibraryCallback = onStopLibrary
        stopSnippet(onStopLibrary)
        loadToken += 1L
        val token = loadToken
        loadModeJob?.cancel()
        loadModeJob = null
        clearPreparedAudioAsync()

        isDailyMode = false
        dailyIsScoredRun = false
        selectedMode = mode
        resetRoundAndSessionState()
        isLoadingPool = true
        loadModeJob = viewModelScope.launch {
            val resolved: List<QuizTrack> = when (mode) {
                IzDazzItMode.LOCAL -> localTracks
                    .filter { it.isLocalSource() }
                    .distinctBy { it.id }
                    .shuffled()
                    .map { QuizTrack(it.title, it.artist, it.album, libraryTrack = it) }

                IzDazzItMode.MIXED_PLAYLISTS -> {
                    val byId = (localTracks + onlineFallbackTracks).associateBy { it.id }
                    customPlaylists
                        .flatMap { it.trackIds }
                        .mapNotNull { byId[it] }
                        .ifEmpty { localTracks + onlineFallbackTracks }
                        .distinctBy { it.id }
                        .shuffled()
                        .map { QuizTrack(it.title, it.artist, it.album, libraryTrack = it) }
                }

                IzDazzItMode.ONLINE_PLAYLISTS -> {
                    val byId = (localTracks + onlineFallbackTracks).associateBy { it.id }
                    (customPlaylists.flatMap { it.trackIds }.mapNotNull { byId[it] } + onlineFallbackTracks)
                        .filter { !it.isLocalSource() }
                        .distinctBy { it.id }
                        .shuffled()
                        .map { QuizTrack(it.title, it.artist, it.album, libraryTrack = it) }
                }

                IzDazzItMode.PUBLIC_DATABASE -> {
                    if (localOnly) return@launch
                    val itunes = fetchPublicQuizTracks()
                    currentCoroutineContext().ensureActive()
                    val deezerChart = fetchDeezerChartQuizTracks()
                    currentCoroutineContext().ensureActive()
                    val deezerSearch = fetchDeezerSearchQuizTracks()
                    currentCoroutineContext().ensureActive()
                    val combined = (itunes + deezerChart + deezerSearch)
                        .distinctBy { "${it.title.lowercase(Locale.US)}|${it.artist.lowercase(Locale.US)}" }
                        .shuffled()
                    combined.ifEmpty {
                        currentCoroutineContext().ensureActive()
                        fetchYouTubeQuizTracks(innerTubeSession)
                    }
                }
            }
            if (!isActive || token != loadToken || selectedMode != mode || isDailyMode) {
                return@launch
            }
            pool = fixedSongs?.map { QuizTrack(it.title, it.artist, it.album, libraryTrack = it) }
                ?: resolved.take(IZ_ROUNDS_PER_GAME)
            reservePool = if (fixedSongs != null) emptyList() else resolved.drop(IZ_ROUNDS_PER_GAME).take(20)
            suggestionPool = resolved
            isLoadingPool = false
            loadModeJob = null
            if (resolved.isEmpty()) {
                feedback = when (mode) {
                    IzDazzItMode.LOCAL -> "No local tracks found yet. Scan a folder first."
                    IzDazzItMode.ONLINE_PLAYLISTS -> "No online playlist tracks available."
                    IzDazzItMode.PUBLIC_DATABASE -> "Could not load public songs. Check your internet connection."
                    IzDazzItMode.MIXED_PLAYLISTS -> "No tracks available in playlists yet."
                }
            } else {
                prepareCurrentRoundAudio()
            }
        }
    }

    fun exitToLobby(onStopLibrary: () -> Unit) {
        disarmExit()
        stopSnippet(onStopLibrary)
        loadToken += 1L
        loadModeJob?.cancel()
        loadModeJob = null
        clearPreparedAudioAsync()
        isLoadingPool = false
        refreshDailyState(LocalDate.now().toString())
        selectedMode = null
        challengeHook = null
        rival = null
        isDailyMode = false
        dailyIsScoredRun = false
        sessionComplete = false
        isNewDailyBest = false
        pool = emptyList()
        reservePool = emptyList()
        suggestionPool = emptyList()
        feedback = null
    }

    fun closeGame(onStopLibrary: () -> Unit) {
        disarmExit()
        loadToken += 1L
        loadModeJob?.cancel()
        loadModeJob = null
        stopSnippet(onStopLibrary)
        clearPreparedAudioAsync()
        isLoadingPool = false
        showSplash = false
        showGame = false
    }

    fun handleLocalOnlyEnforced(localOnly: Boolean, onStopLibrary: () -> Unit) {
        if (localOnly && selectedMode != null && selectedMode != IzDazzItMode.LOCAL) {
            val fetchingPublicClips = selectedMode == IzDazzItMode.PUBLIC_DATABASE
            exitToLobby(onStopLibrary)
            if (fetchingPublicClips) quizHttpClient.dispatcher.cancelAll()
        }
    }

    fun togglePreviewClipMode(onStopLibrary: () -> Unit) {
        if (rival != null) return
        if (challengeHook != null) {
            challengeHook = !previewClipMode
        } else {
            savedClipMode = !savedClipMode
            prefs.edit().putBoolean(KEY_PREVIEW_CLIP_MODE, savedClipMode).apply()
        }
        stopSnippet(onStopLibrary)
        preparedInfo = null
        isRoundAudioReady = false
        prepareCurrentRoundAudio()
    }

    private fun trackPrepKey(target: QuizTrack, useHookMode: Boolean): String =
        buildString {
            append(target.previewUrl ?: target.libraryTrack?.id ?: target.title)
            append('|')
            append(target.libraryTrack?.uri?.toString().orEmpty())
            append('|')
            append(if (useHookMode && target.previewUrl.isNullOrBlank()) "hook" else "intro")
        }

    private fun computeSearchStartMs(target: QuizTrack, useHookMode: Boolean): Long {
        if (!useHookMode || !target.previewUrl.isNullOrBlank()) return 0L
        val dur = target.libraryTrack?.durationMs ?: 0L
        return if (dur > 15_000L) {
            (dur * 0.30f).toLong().coerceAtMost((dur - 32_000L).coerceAtLeast(0L))
        } else {
            0L
        }
    }

    private fun clearPreparedAudioAsync() {
        prepareJob?.cancel()
        prepareJob = null
        prepareKey = null
        preparedInfo = null
        isRoundAudioReady = false
        isPreparingRound = false
        viewModelScope.launch(snippetDispatcher) {
            runCatching { existingPlayer?.clear() }
        }
    }

    // Main-thread callers share one preparation. Stopping playback cancels only its waiter.
    private fun prepareCurrentRoundAudio(): Job? {
        val target = currentTrack ?: return null
        val useHookMode = previewClipMode
        val key = trackPrepKey(target, useHookMode)
        if (preparedInfo?.key == key && isRoundAudioReady) return null
        if (prepareKey == key) prepareJob?.takeIf { it.isActive }?.let { return it }

        prepareJob?.cancel()
        prepareJob = null
        prepareKey = key
        preparedInfo = null
        isRoundAudioReady = false
        val previewUrl = target.previewUrl?.takeIf { it.isNotBlank() }
        val localUri = target.libraryTrack?.uri?.takeIf { target.libraryTrack.isLocalSource() }
        if (previewUrl == null && localUri == null) {
            isPreparingRound = false
            return null
        }

        isPreparingRound = true
        prepareJob = viewModelScope.launch {
            try {
                val searchStartMs = computeSearchStartMs(target, useHookMode)
                val cachedFile = previewUrl?.let { withContext(Dispatchers.IO) { downloadPreviewToCache(it) } }
                val info = withContext(snippetDispatcher) {
                    rustPlayer.value?.let { prepareWithRust(it, cachedFile, localUri, key, searchStartMs) }
                }
                ensureActive()
                // A MediaPlayer source can still be ready when native decoding failed.
                preparedInfo = info ?: PreparedAudioInfo(
                    nativeReady = false,
                    key = key,
                    sampleRate = 44_100,
                    channels = 2,
                    loadedMs = 30_000L,
                    audibleOffsetMs = 0L,
                    trackDurationMs = target.libraryTrack?.durationMs ?: 30_000L,
                    resolvedFilePath = cachedFile?.absolutePath,
                    searchStartMs = searchStartMs,
                )
                isRoundAudioReady = if (info != null) info.loadedMs > 0L else cachedFile != null || localUri != null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                isRoundAudioReady = false
            } finally {
                if (isActive) isPreparingRound = false
            }
        }
        return prepareJob
    }

    private fun prepareWithRust(
        rp: RustSnippetPlayer,
        cachedPreview: File?,
        localUri: Uri?,
        key: String,
        searchStartMs: Long,
    ): PreparedAudioInfo? {
        if (cachedPreview != null && cachedPreview.isFile && cachedPreview.length() > 0L) {
            val json = runCatching {
                rp.prepareFile(cachedPreview.absolutePath, 0UL, RUST_WINDOW_MS, true)
            }.getOrNull() ?: return null
            return parsePreparedJson(json, key, cachedPreview.absolutePath, 0L)
        }
        val uri = localUri ?: return null
        val directPath = resolveDirectFilePath(uri)
        if (directPath != null) {
            val json = runCatching {
                rp.prepareFile(directPath, searchStartMs.toULong(), RUST_WINDOW_MS, true)
            }.getOrNull()
            if (json != null) {
                return parsePreparedJson(json, key, directPath, searchStartMs)
            }
        }
        // Pass /proc/self/fd/<fd> ONLY during prepareFile and close ParcelFileDescriptor in finally!
        var pfd: ParcelFileDescriptor? = null
        try {
            pfd = appContext.contentResolver.openFileDescriptor(uri, "r") ?: return null
            val fdPath = "/proc/self/fd/${pfd.fd}"
            val json = runCatching {
                rp.prepareFile(fdPath, searchStartMs.toULong(), RUST_WINDOW_MS, true)
            }.getOrNull() ?: return null
            return parsePreparedJson(json, key, null, searchStartMs)
        } finally {
            runCatching { pfd?.close() }
        }
    }

    private fun parsePreparedJson(
        json: String,
        key: String,
        resolvedFilePath: String?,
        searchStartMs: Long,
    ): PreparedAudioInfo? = runCatching {
        val obj = JSONObject(json)
        PreparedAudioInfo(
            nativeReady = true,
            key = key,
            sampleRate = obj.optInt("sample_rate", 44_100).coerceAtLeast(8_000),
            channels = obj.optInt("channels", 2).coerceIn(1, 2),
            loadedMs = obj.optLong("loaded_ms", 0L),
            audibleOffsetMs = obj.optLong("audible_offset_ms", 0L),
            trackDurationMs = obj.optLong("track_duration_ms", 0L),
            resolvedFilePath = resolvedFilePath,
            searchStartMs = searchStartMs,
        )
    }.getOrNull()

    private fun resolveDirectFilePath(uri: Uri): String? {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val p = uri.path
            if (!p.isNullOrBlank() && File(p).canRead()) return p
        }
        if (uri.scheme.equals("content", ignoreCase = true)) {
            @Suppress("DEPRECATION")
            runCatching {
                appContext.contentResolver.query(
                    uri,
                    arrayOf(MediaStore.Audio.Media.DATA),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val path = cursor.getString(0)
                        if (!path.isNullOrBlank() && File(path).canRead()) return path
                    }
                }
            }
        }
        return null
    }

    private suspend fun downloadPreviewToCache(url: String): File? {
        if (!previewCacheDir.exists()) previewCacheDir.mkdirs()
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        val name = digest.joinToString("") { "%02x".format(it) }.take(24) + ".audio"
        val file = File(previewCacheDir, name)
        if (file.isFile && file.length() > 1_024L) {
            file.setLastModified(System.currentTimeMillis())
            return file
        }
        val tmp = File.createTempFile("iz_dl_", ".tmp", previewCacheDir)
        try {
            val req = Request.Builder().url(url).build()
            quizHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val source = resp.body?.byteStream() ?: return null
                tmp.outputStream().use { out ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        out.write(buffer, 0, count)
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            if (tmp.length() <= 1_024L || !tmp.renameTo(file)) return null
            trimPreviewCache()
            return file.takeIf { it.isFile }
        } finally {
            tmp.delete()
        }
    }

    private fun trimPreviewCache() {
        val files = previewCacheDir.listFiles()?.filter { it.isFile && it.extension == "audio" }
            ?.sortedBy { it.lastModified() } ?: return
        var count = files.size
        var totalBytes = files.sumOf { it.length() }
        for (f in files) {
            if (count <= MAX_CACHE_FILES && totalBytes <= MAX_CACHE_BYTES) break
            val len = f.length()
            if (runCatching { f.delete() }.getOrDefault(false)) {
                count -= 1
                totalBytes -= len
            }
        }
    }

    private fun cleanupPreviewCache() {
        runCatching {
            if (previewCacheDir.exists()) {
                previewCacheDir.deleteRecursively()
            }
        }
    }

    private fun releaseFallbackMediaPlayer() {
        val mp = fallbackMediaPlayer
        fallbackMediaPlayer = null
        if (mp != null) releaseMediaPlayer(mp)
    }

    fun stopSnippet(onStopLibrary: (() -> Unit)? = stopLibraryCallback) {
        snippetToken += 1L
        bufferWatchdogJob?.cancel()
        bufferWatchdogJob = null
        audibleLookupJob?.cancel()
        audibleLookupJob = null
        snippetJob?.cancel()
        snippetJob = null

        val wasUsingLibrary = snippetUsingLibrary
        snippetUsingLibrary = false
        releaseFallbackMediaPlayer()
        viewModelScope.launch(snippetDispatcher) {
            runCatching { existingPlayer?.stop() }
        }
        if (wasUsingLibrary) {
            onStopLibrary?.invoke()
        }
        isBuffering = false
        isPlayingSnippet = false
        activePlaybackMs = 0L
        activeClipProgress = 0f
    }

    fun playCurrentSnippet(
        startMs: Long = 0L,
        endMs: Long = IZ_SNIPPET_STEPS_MS[stepIndex],
        localOnly: Boolean,
        onPlayLibraryTrack: (LibraryTrack) -> Unit,
        onSeekLibraryTrack: ((Long) -> Unit)?,
        onStopLibrary: () -> Unit,
        isLibraryTrackPlaying: (String) -> Boolean,
    ) {
        stopLibraryCallback = onStopLibrary
        val target = currentTrack ?: return
        if (localOnly && (selectedMode != IzDazzItMode.LOCAL ||
                !target.previewUrl.isNullOrBlank() || target.libraryTrack?.isLocalSource() != true)
        ) {
            return
        }
        val startedRoundIndex = roundIndex
        val useHookMode = previewClipMode
        val key = trackPrepKey(target, useHookMode)
        val safeStart = startMs.coerceAtLeast(0L)
        val safeEnd = endMs.coerceAtLeast(safeStart + 10L)

        stopSnippet(onStopLibrary)
        val token = snippetToken
        feedback = null

        val previewUrl = target.previewUrl?.takeIf { it.isNotBlank() }
        val localUri = target.libraryTrack?.uri?.takeIf { target.libraryTrack.isLocalSource() }

        if (previewUrl != null || localUri != null) {
            onStopLibrary()
            snippetUsingLibrary = false
            isBuffering = !isRoundAudioReady || preparedInfo?.key != key
            snippetJob = viewModelScope.launch {
                try {
                    prepareCurrentRoundAudio()?.join()
                    if (!isActive || token != snippetToken) return@launch
                    val info = preparedInfo?.takeIf { it.key == key && it.nativeReady }
                    if (info != null && info.loadedMs > 0L) {
                        val clampedEnd = safeEnd.coerceAtMost(info.loadedMs)
                        val clampedStart = safeStart.coerceAtMost((clampedEnd - 10L).coerceAtLeast(0L))
                        val playedViaRust = withContext(snippetDispatcher) {
                            runCatching {
                                checkNotNull(existingPlayer).playSlice(clampedStart.toULong(), clampedEnd.toULong())
                                true
                            }.getOrDefault(false)
                        }
                        if (!isActive || token != snippetToken) return@launch
                        if (playedViaRust) {
                            isBuffering = false
                            isPlayingSnippet = true
                            pollRustStatus(clampedStart, clampedEnd, token)
                            return@launch
                        }

                        // Fallback: slicePcm16Bytes -> AudioTrack(MODE_STATIC) off the UI thread.
                        val pcm = withContext(snippetDispatcher) {
                            runCatching {
                                existingPlayer?.slicePcm16Bytes(clampedStart.toULong(), clampedEnd.toULong())
                            }.getOrNull()
                        }
                        if (!isActive || token != snippetToken) return@launch
                        if (pcm != null && pcm.isNotEmpty()) {
                            playStaticPcmFallback(pcm, info.sampleRate, clampedStart, clampedEnd, token)
                            return@launch
                        }
                    }

                    // If Rust couldn't prepare/play, gracefully fall back to MediaPlayer.
                    playMediaPlayerFallback(target, localUri, useHookMode, startedRoundIndex, safeStart, safeEnd, token, onStopLibrary)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (token == snippetToken) {
                        playMediaPlayerFallback(target, localUri, useHookMode, startedRoundIndex, safeStart, safeEnd, token, onStopLibrary)
                    }
                }
            }
            return
        }

        // YouTube tracks with no local/preview file fall back to library playback.
        if (target.libraryTrack != null) {
            snippetUsingLibrary = true
            isBuffering = true
            onPlayLibraryTrack(target.libraryTrack)
            bufferWatchdogJob = viewModelScope.launch {
                val started = kotlinx.coroutines.withTimeoutOrNull(12_000L) {
                    while (!isLibraryTrackPlaying(target.libraryTrack.id)) delay(16L)
                    true
                }
                if (token != snippetToken) return@launch
                bufferWatchdogJob = null
                if (started == null) {
                    stopSnippet(onStopLibrary)
                    feedback = "Playback timed out. Try again."
                } else {
                    isBuffering = false
                    isPlayingSnippet = true
                    val seeked = safeStart > 0L && onSeekLibraryTrack != null &&
                        runCatching { onSeekLibraryTrack(safeStart) }.isSuccess
                    startCountdownAndStop(
                        if (seeked) safeStart else 0L, safeEnd,
                        usedLibrary = true, token = token, onStopLibrary = onStopLibrary,
                    )
                }
            }
        } else {
            feedback = "No playable audio source for this track."
        }
    }

    private suspend fun pollRustStatus(
        startMs: Long,
        endMs: Long,
        token: Long,
    ) {
        val durationMs = (endMs - startMs).coerceAtLeast(10L)
        var lastProgressNs = System.nanoTime()
        var lastPosition = startMs
        while (currentCoroutineContext().isActive && token == snippetToken) {
            val status = withContext(snippetDispatcher) {
                runCatching { JSONObject(checkNotNull(existingPlayer).statusJson()) }.getOrNull()
            }
            if (token != snippetToken) return
            val error = when {
                status == null -> "Could not read playback status."
                status.isNull("last_error") -> null
                else -> status.optString("last_error").takeIf { it.isNotBlank() }
            }
            val posMs = status?.optLong("position_ms", lastPosition) ?: lastPosition
            if (posMs > lastPosition) {
                lastPosition = posMs
                lastProgressNs = System.nanoTime()
            }
            val stalled = status?.optBoolean("playing") == true &&
                System.nanoTime() - lastProgressNs >= 2_000_000_000L
            if (error != null || stalled) {
                stopSnippet()
                feedback = error ?: "Playback stalled. Try again."
                return
            }
            if (status?.optBoolean("playing") != true) break
            activePlaybackMs = posMs.coerceIn(startMs, endMs)
            activeClipProgress = ((posMs - startMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            delay(if (durationMs <= 200L) 12L else 20L)
        }
        if (token == snippetToken) {
            isPlayingSnippet = false
            isBuffering = false
            activePlaybackMs = 0L
            activeClipProgress = 0f
            snippetJob = null
        }
    }

    private suspend fun playStaticPcmFallback(
        pcm: ByteArray,
        sampleRate: Int,
        startMs: Long,
        endMs: Long,
        token: Long,
    ) {
        // Keep ownership across the cancellable return from withContext.
        val ownedTrack = AtomicReference<AudioTrack?>(null)
        try {
            withContext(snippetDispatcher) {
                val format = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate.coerceAtLeast(8_000))
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(pcm.size.coerceAtLeast(4))
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                ownedTrack.set(track)
                val written = track.write(pcm, 0, pcm.size)
                check(written == pcm.size) { "Incomplete clip write" }
                ensureActive()
                if (token == snippetToken) track.play()
            }
            if (token != snippetToken) return
            isBuffering = false
            isPlayingSnippet = true
            val durationMs = (endMs - startMs).coerceAtLeast(10L)
            val startedAt = System.nanoTime()
            while (currentCoroutineContext().isActive && token == snippetToken) {
                val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
                if (elapsedMs >= durationMs + 50L) break
                activePlaybackMs = (startMs + elapsedMs).coerceAtMost(endMs)
                activeClipProgress = (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                delay(if (durationMs <= 200L) 12L else 18L)
            }
        } finally {
            withContext(NonCancellable + snippetDispatcher) {
                ownedTrack.getAndSet(null)?.let(::releaseAudioTrack)
            }
            if (token == snippetToken) {
                isPlayingSnippet = false
                isBuffering = false
                activePlaybackMs = 0L
                activeClipProgress = 0f
                snippetJob = null
            }
        }
    }

    private fun playMediaPlayerFallback(
        target: QuizTrack,
        localUri: Uri?,
        useHookMode: Boolean,
        startedRoundIndex: Int,
        startMs: Long,
        endMs: Long,
        token: Long,
        onStopLibrary: () -> Unit,
    ) {
        if (token != snippetToken) return
        isBuffering = true
        var createdPlayer: MediaPlayer? = null
        runCatching {
            val mp = MediaPlayer().also { createdPlayer = it }.apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
            }
            fallbackMediaPlayer = mp
            mp.setOnPreparedListener { ready ->
                if (token == snippetToken) {
                    bufferWatchdogJob?.cancel()
                    bufferWatchdogJob = null
                }
                if (token != snippetToken || fallbackMediaPlayer !== ready) {
                    releaseMediaPlayer(ready)
                    return@setOnPreparedListener
                }
                val hookBaseMs = if (useHookMode && target.previewUrl.isNullOrBlank()) {
                    val dur = runCatching { ready.duration.toLong() }.getOrDefault(0L)
                    if (dur > 15_000L) (dur * 0.30f).toLong().coerceAtMost((dur - 32_000L).coerceAtLeast(0L)) else 0L
                } else 0L
                val cacheKey = localUri?.let { "$it|$hookBaseMs" }
                val cachedAudibleBase = cacheKey?.let { audibleStartCache[it] }
                if (localUri != null && cachedAudibleBase == null && target.previewUrl.isNullOrBlank()) {
                    audibleLookupJob?.cancel()
                    audibleLookupJob = viewModelScope.launch {
                        val firstAudible = findFirstAudibleOffsetMs(appContext, localUri, hookBaseMs)
                        if (!isActive || token != snippetToken || fallbackMediaPlayer !== ready) return@launch
                        audibleStartCache[cacheKey!!] = firstAudible
                        runCatching { ready.seekTo((firstAudible + startMs).toInt()) }
                        isBuffering = false
                        isPlayingSnippet = true
                        runCatching { ready.start() }.onFailure {
                            if (token == snippetToken) {
                                stopSnippet(onStopLibrary)
                                feedback = "Could not play audio clip."
                            }
                            return@launch
                        }
                        audibleLookupJob = null
                        startCountdownAndStop(startMs, endMs, usedLibrary = false, token = token, onStopLibrary = onStopLibrary)
                    }
                    return@setOnPreparedListener
                }
                val baseMs = cachedAudibleBase ?: hookBaseMs
                val seekPosMs = baseMs + startMs
                if (seekPosMs > 0L) runCatching { ready.seekTo(seekPosMs.toInt()) }
                isBuffering = false
                isPlayingSnippet = true
                runCatching { ready.start() }.onFailure {
                    if (token == snippetToken) {
                        stopSnippet(onStopLibrary)
                        feedback = "Could not play audio clip."
                    }
                    return@setOnPreparedListener
                }
                startCountdownAndStop(startMs, endMs, usedLibrary = false, token = token, onStopLibrary = onStopLibrary)
            }
            mp.setOnErrorListener { failed, _, _ ->
                if (token == snippetToken && fallbackMediaPlayer === failed) {
                    stopSnippet(onStopLibrary)
                    feedback = "Preview failed — tap Play to retry or Skip."
                }
                true
            }
            val cachedPath = preparedInfo?.resolvedFilePath
            when {
                !cachedPath.isNullOrBlank() && File(cachedPath).isFile -> mp.setDataSource(cachedPath)
                !target.previewUrl.isNullOrBlank() -> mp.setDataSource(target.previewUrl)
                localUri != null -> mp.setDataSource(appContext, localUri)
                else -> error("No audio source")
            }
            mp.prepareAsync()
            bufferWatchdogJob?.cancel()
            bufferWatchdogJob = viewModelScope.launch {
                delay(10_000L)
                if (!isActive || token != snippetToken || fallbackMediaPlayer !== mp || !isBuffering) return@launch
                stopSnippet(onStopLibrary)
                if (revealed || roundScored || sessionComplete || startedRoundIndex != roundIndex ||
                    startedRoundIndex !in pool.indices || pool[startedRoundIndex] !== target
                ) {
                    return@launch
                }
                val usedKeys = pool.map { "${it.title.lowercase(Locale.US)}|${it.artist.lowercase(Locale.US)}" }.toSet()
                val replacement = if (isDailyMode) null else reservePool.firstOrNull {
                    "${it.title.lowercase(Locale.US)}|${it.artist.lowercase(Locale.US)}" !in usedKeys
                }
                if (replacement != null) {
                    pool = pool.toMutableList().apply { this[startedRoundIndex] = replacement }
                    reservePool = reservePool.filterNot { it === replacement }
                    stepIndex = 0
                    guessHistory = emptyList()
                    guessText = ""
                    feedback = "Track took too long — swapped to a new song."
                    prepareCurrentRoundAudio()
                } else {
                    feedback = "Buffering timed out — tap Play to retry or Skip."
                }
            }
        }.onFailure {
            val player = createdPlayer
            if (token == snippetToken) {
                val wasAttached = player != null && fallbackMediaPlayer === player
                stopSnippet(onStopLibrary)
                if (!wasAttached && player != null) releaseMediaPlayer(player)
                feedback = "Could not load audio clip."
            } else if (player != null && fallbackMediaPlayer !== player) {
                releaseMediaPlayer(player)
            }
        }
    }

    private fun startCountdownAndStop(
        startMs: Long,
        endMs: Long,
        usedLibrary: Boolean,
        token: Long,
        onStopLibrary: () -> Unit,
    ) {
        val durationMs = (endMs - startMs).coerceAtLeast(10L)
        snippetJob?.cancel()
        snippetJob = viewModelScope.launch {
            val startedAt = System.nanoTime()
            while (isActive && token == snippetToken) {
                val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
                if (elapsedMs >= durationMs) break
                activePlaybackMs = startMs + elapsedMs
                activeClipProgress = (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                delay(if (durationMs <= 200L) 10L else 18L)
            }
            if (!isActive || token != snippetToken) return@launch
            activePlaybackMs = 0L
            activeClipProgress = 0f
            releaseFallbackMediaPlayer()
            if (usedLibrary) {
                snippetUsingLibrary = false
                onStopLibrary()
            }
            isPlayingSnippet = false
            isBuffering = false
            snippetJob = null
        }
    }

    fun finishRound(won: Boolean, winSlot: Int = -1) {
        if (revealed || roundScored) return
        roundScored = true
        revealed = true
        lastRoundWon = won
        winningSlotIndex = if (won) winSlot else -1
        val prevScore = session.score
        val updated = session.finish(
            won = won,
            stepIndex = stepIndex,
            stepCount = IZ_SNIPPET_STEPS_MS.size,
        )
        session = updated
        lastRoundPoints = updated.score - prevScore
        if (won) {
            lastWinningTier = izCelebrationTierForStep(stepIndex)
            winBurstToken += 1
        }
    }

    fun completeSession(onStopLibrary: () -> Unit): IzRecapDescriptor {
        disarmExit()
        stopSnippet(onStopLibrary)
        sessionComplete = true
        recapRevealToken += 1
        val finalGrade = gradeForSession(session)
        val descriptor = classifyIzRecap(session)

        // Never record bestGrade or dailyBest for unscored practice or forfeited Daily replays.
        val canRecordStats = !isDailyMode || dailyIsScoredRun
        if (canRecordStats && IZ_GRADE_ORDER.indexOf(finalGrade) > IZ_GRADE_ORDER.indexOf(bestGrade)) {
            bestGrade = finalGrade
            prefs.edit().putString(KEY_BEST_GRADE, bestGrade).apply()
        }

        if (isDailyMode) {
            val nextState = IzDailyAttemptPolicy.completeAttempt(
                currentState = dailyAttemptState,
                isDailyMode = true,
                isScoredRun = dailyIsScoredRun,
            )
            if (nextState != dailyAttemptState && nextState == IzDailyAttemptState.COMPLETED) {
                val existing = readDailyBest(prefs, activeDayKey)
                val candidate = IzDailyBest(
                    date = activeDayKey,
                    score = session.score,
                    correct = session.correct,
                    rounds = session.rounds,
                    bestStreak = session.bestStreak,
                    grade = finalGrade,
                    history = session.history,
                )
                val improved = isBetterDailyBest(candidate, existing)
                val saved = prefs.edit()
                    .putString(KEY_DAILY_STARTED_DATE, activeDayKey)
                    .putString(KEY_DAILY_ATTEMPT_STATE, nextState.name)
                    .apply { if (improved) putDailyBest(candidate) }
                    .commit()
                dailyAttemptState = nextState
                isNewDailyBest = saved && improved
                dailyBest = if (isNewDailyBest) candidate else existing
                if (!saved) dailyNotice = "Couldn’t save today’s result."
            } else {
                isNewDailyBest = false
            }
        }
        return descriptor
    }

    fun submitGuess(
        onStopLibrary: () -> Unit,
        onWin: (IzCelebrationTier) -> Unit,
        onWrong: () -> Unit,
    ) {
        val target = currentTrack ?: return
        if (revealed || roundScored || guessText.isBlank()) return
        val cleanGuess = guessText.trim()
        val nextHistory = guessHistory + cleanGuess
        guessHistory = nextHistory
        if (isCorrectGuess(cleanGuess, target)) {
            stopSnippet(onStopLibrary)
            finishRound(won = true, winSlot = nextHistory.lastIndex)
            feedback = "Solved in ${IZ_SNIPPET_LABELS[stepIndex]}"
            onWin(lastWinningTier)
        } else {
            guessText = ""
            wrongShakeToken += 1
            if (stepIndex < IZ_SNIPPET_STEPS_MS.lastIndex) {
                stepIndex += 1
                skipPulseToken += 1
                feedback = "Not quite — unlocked ${IZ_SNIPPET_LABELS[stepIndex]}."
            } else {
                stopSnippet(onStopLibrary)
                finishRound(won = false)
                feedback = "Out of tries — it was \"${target.title}\"."
            }
            onWrong()
        }
    }

    fun skipStepOrRound(
        localOnly: Boolean,
        onPlayLibraryTrack: (LibraryTrack) -> Unit,
        onSeekLibraryTrack: ((Long) -> Unit)?,
        onStopLibrary: () -> Unit,
        isLibraryTrackPlaying: (String) -> Boolean,
        onRecap: (IzRecapDescriptor) -> Unit,
        onSkip: () -> Unit,
    ) {
        val target = currentTrack ?: return
        if (revealed) {
            stopSnippet(onStopLibrary)
            if (roundIndex < pool.lastIndex) {
                roundIndex += 1
                stepIndex = 0
                guessHistory = emptyList()
                guessText = ""
                revealed = false
                roundScored = false
                lastRoundWon = false
                lastRoundPoints = null
                winningSlotIndex = -1
                feedback = null
                preparedInfo = null
                isRoundAudioReady = false
                prepareCurrentRoundAudio()
            } else {
                val descriptor = completeSession(onStopLibrary)
                onRecap(descriptor)
            }
            return
        }
        if (stepIndex < IZ_SNIPPET_STEPS_MS.lastIndex) {
            val prevEnd = IZ_SNIPPET_STEPS_MS[stepIndex]
            stopSnippet(onStopLibrary)
            guessHistory = guessHistory + IZ_SKIP_SENTINEL
            stepIndex += 1
            skipPulseToken += 1
            val nextEnd = IZ_SNIPPET_STEPS_MS[stepIndex]
            feedback = "Unlocked ${IZ_SNIPPET_LABELS[stepIndex]}."
            onSkip()
            // Continue seamlessly from where the previous slice ended.
            playCurrentSnippet(
                startMs = prevEnd,
                endMs = nextEnd,
                localOnly = localOnly,
                onPlayLibraryTrack = onPlayLibraryTrack,
                onSeekLibraryTrack = onSeekLibraryTrack,
                onStopLibrary = onStopLibrary,
                isLibraryTrackPlaying = isLibraryTrackPlaying,
            )
        } else {
            stopSnippet(onStopLibrary)
            guessHistory = guessHistory + IZ_SKIP_SENTINEL
            finishRound(won = false)
            feedback = "Skipped — it was \"${target.title}\"."
        }
    }

    override fun onCleared() {
        disarmExit()
        loadToken += 1L
        snippetToken += 1L
        prepareJob?.cancel()
        loadModeJob?.cancel()
        snippetJob?.cancel()
        audibleLookupJob?.cancel()
        bufferWatchdogJob?.cancel()
        releaseFallbackMediaPlayer()
        // viewModelScope has already been cancelled. Queue disposal behind any native call.
        CoroutineScope(snippetDispatcher).launch {
            val rp = existingPlayer
            runCatching { rp?.stop() }
            runCatching { rp?.clear() }
            runCatching { rp?.close() }
            cleanupPreviewCache()
        }
        sfx.release()
        super.onCleared()
    }
}

private suspend fun findFirstAudibleOffsetMs(
    context: Context,
    uri: Uri,
    searchStartMs: Long,
): Long = withContext(Dispatchers.IO) {
    val extractor = MediaExtractor()
    var codec: android.media.MediaCodec? = null
    try {
        extractor.setDataSource(context, uri, null)
        val trackIdx = (0 until extractor.trackCount).firstOrNull { i ->
            extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: return@withContext searchStartMs
        extractor.selectTrack(trackIdx)
        val format = extractor.getTrackFormat(trackIdx)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: return@withContext searchStartMs
        if (searchStartMs > 0L) {
            extractor.seekTo(searchStartMs * 1_000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        }
        val dec = android.media.MediaCodec.createDecoderByType(mime)
        codec = dec
        dec.configure(format, null, null, 0)
        dec.start()
        val info = android.media.MediaCodec.BufferInfo()
        val maxEndUs = (searchStartMs + 12_000L) * 1_000L
        val threshold = 490
        var sawEos = false
        var iterations = 0
        while (iterations++ < 220) {
            currentCoroutineContext().ensureActive()
            if (!sawEos) {
                val inIdx = dec.dequeueInputBuffer(5_000L)
                if (inIdx >= 0) {
                    val buf = dec.getInputBuffer(inIdx)
                    val sampleSize = if (buf != null) extractor.readSampleData(buf, 0) else -1
                    if (sampleSize < 0) {
                        dec.queueInputBuffer(inIdx, 0, 0, 0L, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        sawEos = true
                    } else {
                        val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                        dec.queueInputBuffer(inIdx, 0, sampleSize, ptsUs, 0)
                        extractor.advance()
                    }
                }
            }
            val outIdx = dec.dequeueOutputBuffer(info, 5_000L)
            if (outIdx >= 0) {
                val outBuf = dec.getOutputBuffer(outIdx)
                if (outBuf != null && info.size >= 2) {
                    outBuf.position(info.offset)
                    outBuf.limit(info.offset + info.size)
                    val sb = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    while (sb.hasRemaining()) {
                        if (abs(sb.get().toInt()) >= threshold) {
                            dec.releaseOutputBuffer(outIdx, false)
                            return@withContext (info.presentationTimeUs / 1_000L).coerceAtLeast(searchStartMs)
                        }
                    }
                }
                dec.releaseOutputBuffer(outIdx, false)
                if ((info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 || info.presentationTimeUs >= maxEndUs) {
                    break
                }
            }
        }
        searchStartMs
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        searchStartMs
    } finally {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { extractor.release() }
    }
}

private suspend fun fetchPublicQuizTracks(): List<QuizTrack> = withContext(Dispatchers.IO) {
    val seeds = PUBLIC_DB_QUERIES.shuffled().take(3)
    val all = mutableListOf<QuizTrack>()
    for (seed in seeds) {
        currentCoroutineContext().ensureActive()
        val q = URLEncoder.encode(seed, "UTF-8")
        val url = "https://itunes.apple.com/search?term=$q&entity=song&limit=50&media=music"
        runCatching {
            val req = Request.Builder().url(url).build()
            quizHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("results") ?: return@use
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val preview = obj.optString("previewUrl")
                    val title = obj.optString("trackName")
                    val artist = obj.optString("artistName")
                    if (preview.isNotBlank() && title.isNotBlank()) {
                        all.add(
                            QuizTrack(
                                title = title,
                                artist = artist,
                                album = obj.optString("collectionName"),
                                artworkUrl = obj.optString("artworkUrl100").replace("100x100bb", "500x500bb"),
                                previewUrl = preview,
                            ),
                        )
                    }
                }
            }
        }
    }
    all.distinctBy { "${it.title.lowercase(Locale.US)}|${it.artist.lowercase(Locale.US)}" }.shuffled()
}

private suspend fun fetchDeezerSearchQuizTracks(): List<QuizTrack> = withContext(Dispatchers.IO) {
    val seeds = PUBLIC_DB_QUERIES.shuffled().take(2)
    val all = mutableListOf<QuizTrack>()
    for (seed in seeds) {
        currentCoroutineContext().ensureActive()
        val q = URLEncoder.encode(seed, "UTF-8")
        runCatching {
            val req = Request.Builder().url("https://api.deezer.com/search?q=$q&limit=50").build()
            quizHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data") ?: return@use
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val preview = obj.optString("preview")
                    val title = obj.optString("title")
                    val artist = obj.optJSONObject("artist")?.optString("name").orEmpty()
                    val album = obj.optJSONObject("album")?.optString("title").orEmpty()
                    val cover = obj.optJSONObject("album")?.optString("cover_big").orEmpty().ifBlank { null }
                    if (preview.isNotBlank() && title.isNotBlank()) {
                        all.add(QuizTrack(title, artist, album, cover, preview))
                    }
                }
            }
        }
    }
    all
}

private suspend fun fetchDeezerChartQuizTracks(): List<QuizTrack> = withContext(Dispatchers.IO) {
    runCatching {
        val req = Request.Builder().url("https://api.deezer.com/chart/0/tracks?limit=100").build()
        quizHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use emptyList()
            val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data") ?: return@use emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val preview = obj.optString("preview")
                    val title = obj.optString("title")
                    val artist = obj.optJSONObject("artist")?.optString("name").orEmpty()
                    val album = obj.optJSONObject("album")?.optString("title").orEmpty()
                    val cover = obj.optJSONObject("album")?.optString("cover_big").orEmpty().ifBlank { null }
                    if (preview.isNotBlank() && title.isNotBlank()) {
                        add(QuizTrack(title, artist, album, cover, preview))
                    }
                }
            }
        }
    }.getOrDefault(emptyList())
}

private suspend fun fetchYouTubeQuizTracks(
    session: app.dazzit.player.stream.InnerTubeSession? = null,
): List<QuizTrack> = withContext(Dispatchers.IO) {
    val seed = PUBLIC_DB_QUERIES.random()
    runCatching {
        app.dazzit.player.stream.searchCatalogueRanked(seed, session).tracks
            .filter { !it.videoId.isNullOrBlank() && it.title.isNotBlank() }
            .shuffled()
            .take(25)
            .map { t ->
                QuizTrack(
                    title = t.title,
                    artist = t.artist,
                    album = t.album,
                    artworkUrl = t.coverUrl.ifBlank { null },
                    libraryTrack = t,
                )
            }
    }.getOrDefault(emptyList())
}
