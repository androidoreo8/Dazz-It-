package app.dazzit.player.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.dazzit.player.core.LowEndChipsetProfile
import app.dazzit.player.hardware.artworkScale
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicReference

/** A track plus the local clip uri the user explicitly attached to it (Player UI Studio picker). */
internal data class HomePreviewItem(val track: LibraryTrack, val clipUri: String)

internal const val HOME_PREVIEW_SHELF_KEY = "home_visual_preview"

internal fun homePreviewShelfVisible(visibleKeys: List<Any?>): Boolean =
    visibleKeys.any { it == HOME_PREVIEW_SHELF_KEY }

internal object HomePreviewBudget {
    const val MAX_DURATION_MS = 3_000L
    const val MAX_DIMENSION_PX = 480
    const val MAX_FPS = 15.0

    fun isLocalClipUri(uri: String): Boolean =
        uri.startsWith("content://", ignoreCase = true) || uri.startsWith("file://", ignoreCase = true)

    // Measured facts only, conservative on unknowns: duration and size come from the
    // prepared player; fps must be reported by the container and within budget.
    // An unreported frame rate falls back to static artwork instead of being guessed.
    fun accepts(durationMs: Long, width: Int, height: Int, fps: Double?): Boolean =
        durationMs in 1..MAX_DURATION_MS &&
            width > 0 && height > 0 && maxOf(width, height) <= MAX_DIMENSION_PX &&
            fps != null && fps > 0.0 && fps <= MAX_FPS
}

internal fun homePreviewAllowed(
    optIn: Boolean,
    motionEnabled: Boolean,
    deepPerformance: Boolean,
    weakChipset: Boolean,
    lifecycleStarted: Boolean,
    screenInteractive: Boolean,
    expandedPlayerActive: Boolean,
    scrollSettled: Boolean,
    outerItemVisible: Boolean,
    outerScrollSettled: Boolean,
    hasLocalClip: Boolean,
): Boolean = optIn && motionEnabled && !deepPerformance && !weakChipset &&
    lifecycleStarted && screenInteractive && !expandedPlayerActive && scrollSettled &&
    outerItemVisible && outerScrollSettled && hasLocalClip

/**
 * The single Home preview slot. Binding increments a monotonic generation, so a stale
 * prepared/error callback from A can never land after B (or after A is bound again),
 * and leaving (scroll, background, Back, disposal) invalidates everything in flight.
 */
internal class HomePreviewSlot {
    private var generation = 0

    var activeKey: String? = null
        private set

    var activeGeneration = 0
        private set

    val activeCount: Int get() = if (activeKey == null) 0 else 1

    fun bind(key: String): Int {
        generation++
        activeGeneration = generation
        activeKey = key
        return generation
    }

    fun leave() {
        generation++
        activeGeneration = 0
        activeKey = null
    }

    fun isCurrent(gen: Int): Boolean = gen != 0 && gen == activeGeneration
}

/** Serializes every transport operation onto one queue (prod: one HandlerThread). */
internal fun interface PreviewExecutor {
    fun post(task: () -> Unit)
}

/** The slice of MediaPlayer the engine needs. Faked in unit tests. */
internal interface PreviewTransport {
    var onPrepared: (() -> Unit)?
    var onError: (() -> Unit)?
    var onVideoSizeChanged: ((Int, Int) -> Unit)?

    fun reset()
    fun setSurface(surface: Any)
    fun load(uri: String)
    fun prepareAsync()
    fun start()
    fun release()

    val videoWidth: Int
    val videoHeight: Int
    val durationMs: Long
}

private class MediaPlayerPreviewTransport(context: Context) : PreviewTransport {
    private val appContext = context.applicationContext
    private val player = MediaPlayer()

    override var onPrepared: (() -> Unit)? = null
        set(value) {
            field = value
            player.setOnPreparedListener { value?.invoke() }
        }
    override var onError: (() -> Unit)? = null
        set(value) {
            field = value
            player.setOnErrorListener { _, _, _ -> value?.invoke(); true }
        }
    override var onVideoSizeChanged: ((Int, Int) -> Unit)? = null
        set(value) {
            field = value
            player.setOnVideoSizeChangedListener { _, w, h -> value?.invoke(w, h) }
        }

    override fun reset() = player.reset()
    override fun setSurface(surface: Any) {
        player.setSurface(Surface(surface as SurfaceTexture))
    }
    override fun load(uri: String) {
        player.setVolume(0f, 0f)
        player.isLooping = true
        player.setDataSource(appContext, Uri.parse(uri))
    }
    override fun prepareAsync() = player.prepareAsync()
    override fun start() = player.start()
    override fun release() = player.release()
    override val videoWidth: Int get() = player.videoWidth
    override val videoHeight: Int get() = player.videoHeight
    override val durationMs: Long get() = player.duration.toLong()
}

/**
 * One reusable decoder core for the whole shelf, and process-wide at most one engine
 * (see [HomePreviewEngineHolder]). Every operation is posted to the single executor
 * queue, so a rebind always runs reset() on the previous source before loading the
 * next, and a lease release (player release) queued before a later bind always runs
 * first — ownership is serialized by the queue, never raced across remounts.
 *
 * Each load publishes an immutable identity (generation + uri) atomically on the
 * executor before prepareAsync, and registers listeners capturing that exact identity.
 * Callbacks re-enter through the executor and are honored only when the captured
 * identity is still the published one and the slot generation is still current.
 */
internal class HomePreviewEngine(
    val slot: HomePreviewSlot,
    private val executor: PreviewExecutor,
    private val transportFactory: () -> PreviewTransport,
    private val fpsProbe: (String) -> Double?,
    private val mainPoster: (() -> Unit) -> Unit,
) {
    var onReady: (gen: Int, width: Int, height: Int) -> Unit = { _, _, _ -> }
    var onSize: (gen: Int, width: Int, height: Int) -> Unit = { _, _, _ -> }
    var onFail: (gen: Int) -> Unit = {}

    private data class Load(val gen: Int, val uri: String)

    private val published = AtomicReference<Load?>(null)
    private var transport: PreviewTransport? = null

    private fun postFail(load: Load) {
        mainPoster { if (slot.isCurrent(load.gen)) onFail(load.gen) }
    }

    fun bind(gen: Int, clipUri: String, surface: Any) {
        executor.post {
            val load = Load(gen, clipUri)
            published.set(load)
            runCatching {
                val t = transport ?: transportFactory().also { transport = it }
                t.reset()
                t.onPrepared = { executor.post { handlePrepared(load) } }
                t.onError = {
                    executor.post {
                        if (published.get() === load && slot.isCurrent(gen)) {
                            published.compareAndSet(load, null)
                            runCatching { t.reset() }
                            postFail(load)
                        }
                    }
                }
                t.onVideoSizeChanged = { w, h ->
                    executor.post {
                        if (published.get() === load && slot.isCurrent(gen)) {
                            mainPoster { if (slot.isCurrent(gen)) onSize(gen, w, h) }
                        }
                    }
                }
                if (!HomePreviewBudget.isLocalClipUri(clipUri)) error("remote clip")
                t.setSurface(surface)
                t.load(clipUri)
                t.prepareAsync()
            }.onFailure {
                published.compareAndSet(load, null)
                runCatching { transport?.reset() }
                postFail(load)
            }
        }
    }

    private fun handlePrepared(load: Load) {
        if (published.get() !== load || !slot.isCurrent(load.gen)) return
        val t = transport ?: return
        runCatching {
            val fps = fpsProbe(load.uri)
            if (!HomePreviewBudget.accepts(t.durationMs, t.videoWidth, t.videoHeight, fps)) {
                published.compareAndSet(load, null)
                t.reset()
                postFail(load)
                return@runCatching
            }
            t.start()
            val w = t.videoWidth
            val h = t.videoHeight
            mainPoster { if (slot.isCurrent(load.gen)) onReady(load.gen, w, h) }
        }.onFailure {
            published.compareAndSet(load, null)
            postFail(load)
        }
    }

    fun stop() {
        executor.post {
            published.set(null)
            runCatching { transport?.reset() }
        }
    }

    /** Lease dropped to zero: release the player on the same queue. A later bind
     *  re-creates it after this task, so release always precedes re-acquisition. */
    fun releasePlayer() {
        executor.post {
            published.set(null)
            runCatching { transport?.release() }
            transport = null
        }
    }
}

/** Prod executor: the HandlerThread is created lazily on the first queued task —
 *  acquiring an engine while every gate is false never starts a thread. */
private class LazyWorkerExecutor : PreviewExecutor {
    private val lock = Any()
    private var handler: Handler? = null

    override fun post(task: () -> Unit) {
        val h = synchronized(lock) {
            handler ?: Handler(HandlerThread("HomePreview").apply { start() }.looper).also { handler = it }
        }
        h.post(task)
    }
}

/**
 * Process-wide single engine with lease counting. Acquire happens only when a bind is
 * actually attempted (all gates already passed at the call site); losing the last
 * lease queues the player release on the engine's own worker.
 */
internal object HomePreviewEngineHolder {
    private var engine: HomePreviewEngine? = null
    private var leases = 0

    @Synchronized
    fun acquire(context: Context): HomePreviewEngine {
        val current = engine ?: create(context.applicationContext).also { engine = it }
        leases++
        return current
    }

    @Synchronized
    fun release(engineToRelease: HomePreviewEngine) {
        if (engineToRelease !== engine) return
        leases--
        if (leases <= 0) {
            leases = 0
            engineToRelease.releasePlayer()
        }
    }

    private fun create(appContext: Context): HomePreviewEngine {
        val slot = HomePreviewSlot()
        val main = Handler(Looper.getMainLooper())
        return HomePreviewEngine(
            slot = slot,
            executor = LazyWorkerExecutor(),
            transportFactory = { MediaPlayerPreviewTransport(appContext) },
            fpsProbe = { uri ->
                runCatching {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(appContext, Uri.parse(uri))
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                            ?.toDoubleOrNull()
                    } finally {
                        retriever.release()
                    }
                }.getOrNull()
            },
            mainPoster = { task -> main.post(task) },
        )
    }
}

@Composable
private fun rememberHomePreviewLifecycleStarted(): Boolean {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var started by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            started = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycle.addObserver(observer)
        started = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return started
}

@Composable
private fun rememberHomePreviewScreenInteractive(): Boolean {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val power = remember(appContext) { appContext.getSystemService(PowerManager::class.java) }
    var interactive by remember(appContext) { mutableStateOf(power?.isInteractive ?: true) }
    DisposableEffect(appContext) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> interactive = false
                    Intent.ACTION_SCREEN_ON -> interactive = true
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        // Screen on/off are system broadcasts; NOT_EXPORTED still receives them and
        // keeps the receiver unreachable from other apps.
        val registered = runCatching {
            ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }.isSuccess
        interactive = power?.isInteractive ?: true
        onDispose {
            if (registered) runCatching { appContext.unregisterReceiver(receiver) }
        }
    }
    return interactive
}

/**
 * Opt-in featured shelf: one user-attached local clip animates, on the settled,
 * centered tile only, and only while this shelf itself is actually visible in the
 * outer Home list and that list has settled. Every other tile is the normal static
 * artwork, and the tile box never changes size, so starting/stopping a preview cannot
 * shift Home layout. No light sampling: VideoLight is deliberately not used here.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeVisualPreviewShelf(
    items: List<HomePreviewItem>,
    homeListState: LazyListState,
    horizontalPadding: Dp,
    expandedPlayerActive: Boolean,
    onSelectTrack: (LibraryTrack) -> Unit,
    onLongPressTrack: (LibraryTrack) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val context = LocalContext.current
    val motion = LocalDazzitMotion.current
    val weakChipset = remember(context) { LowEndChipsetProfile.detect(context).isWeakChipset }
    val lifecycleStarted = rememberHomePreviewLifecycleStarted()
    val screenInteractive = rememberHomePreviewScreenInteractive()

    // Outer-list intersection: this shelf's own BrowseList item must be on screen,
    // and the outer vertical scroll must have settled, before anything may play.
    val outerItemVisible by remember(homeListState) {
        derivedStateOf {
            homePreviewShelfVisible(homeListState.layoutInfo.visibleItemsInfo.map { it.key })
        }
    }
    var outerScrollSettled by remember { mutableStateOf(false) }
    LaunchedEffect(outerItemVisible, homeListState.isScrollInProgress) {
        if (!outerItemVisible || homeListState.isScrollInProgress) {
            outerScrollSettled = false
        } else {
            delay(250)
            outerScrollSettled = true
        }
    }

    var engine by remember { mutableStateOf<HomePreviewEngine?>(null) }
    val leaseRef = remember { AtomicReference<HomePreviewEngine?>(null) }
    var preparedGen by remember { mutableIntStateOf(0) }
    var visibleGen by remember { mutableIntStateOf(0) }
    var videoWidth by remember { mutableIntStateOf(0) }
    var videoHeight by remember { mutableIntStateOf(0) }
    var failedKey by remember { mutableStateOf<String?>(null) }
    var surfaceTexture by remember { mutableStateOf<SurfaceTexture?>(null) }
    var textureView by remember { mutableStateOf<TextureView?>(null) }

    SideEffect {
        engine?.let { e ->
            e.onReady = { gen, w, h ->
                videoWidth = w
                videoHeight = h
                preparedGen = gen
            }
            e.onSize = { _, w, h ->
                videoWidth = w
                videoHeight = h
            }
            e.onFail = { gen ->
                failedKey = e.slot.activeKey?.takeIf { gen == e.slot.activeGeneration }
                preparedGen = 0
                visibleGen = 0
            }
        }
    }

    val pagerState = rememberPagerState(pageCount = { items.size })
    var settledPage by remember { mutableIntStateOf(-1) }
    LaunchedEffect(pagerState.currentPage, pagerState.isScrollInProgress) {
        if (pagerState.isScrollInProgress) {
            settledPage = -1
        } else {
            delay(250)
            settledPage = pagerState.currentPage
        }
    }

    val allowed = homePreviewAllowed(
        optIn = true,
        motionEnabled = motion.enabled,
        deepPerformance = LocalDeepPerformanceMode.current,
        weakChipset = weakChipset,
        lifecycleStarted = lifecycleStarted,
        screenInteractive = screenInteractive,
        expandedPlayerActive = expandedPlayerActive,
        scrollSettled = settledPage >= 0,
        outerItemVisible = outerItemVisible,
        outerScrollSettled = outerScrollSettled,
        hasLocalClip = true,
    )
    val activeItem = if (allowed) items.getOrNull(settledPage) else null
    val activeKey = activeItem?.let { "${it.track.id}\n${it.clipUri}" }

    fun transform(tv: TextureView) {
        val scale = artworkScale(tv.width, tv.height, videoWidth, videoHeight, fit = false, circle = false) ?: return
        tv.setTransform(Matrix().apply {
            setScale(scale.x, scale.y, tv.width * 0.5f, tv.height * 0.5f)
        })
    }

    fun resetTexture() {
        visibleGen = 0
        preparedGen = 0
        videoWidth = 0
        videoHeight = 0
        textureView?.setTransform(Matrix())
    }

    LaunchedEffect(videoWidth, videoHeight, textureView) {
        textureView?.let(::transform)
    }

    // Single binding point. Any change of tile, surface, gate or lifecycle re-runs this:
    // leaving invalidates the generation first, then the queued reset runs on the worker
    // before the next load, so a stale frame can never be posted to the new tile. The
    // shared engine is leased only here — when a bind is genuinely attempted — so no
    // decoder thread exists while every gate is false.
    LaunchedEffect(activeKey, surfaceTexture) {
        val item = activeItem
        val st = surfaceTexture
        if (item == null || st == null || failedKey == activeKey) {
            engine?.slot?.leave()
            engine?.stop()
            resetTexture()
            return@LaunchedEffect
        }
        val e = engine ?: HomePreviewEngineHolder.acquire(context).also { acquired ->
            engine = acquired
            leaseRef.set(acquired)
        }
        resetTexture()
        val gen = e.slot.bind("${item.track.id}\n${item.clipUri}")
        e.bind(gen, item.clipUri, st)
    }

    DisposableEffect(Unit) {
        onDispose {
            leaseRef.getAndSet(null)?.let { leased ->
                leased.slot.leave()
                leased.stop()
                HomePreviewEngineHolder.release(leased)
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth().testTag("home_visual_preview_shelf"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "Video previews",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = horizontalPadding),
        )
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = horizontalPadding),
            pageSpacing = 12.dp,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            val item = items[page]
            val isActive = allowed && page == settledPage
            Column(
                modifier = Modifier
                    .width(240.dp)
                    .combinedClickable(
                        onClick = { onSelectTrack(item.track) },
                        onLongClick = { onLongPressTrack(item.track) },
                    )
                    .testTag("home_visual_preview_tile_$page"),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(240.dp, 200.dp)
                        .clip(RoundedCornerShape(12.dp)),
                ) {
                    StitchTrackArtwork(
                        uri = item.track.uri,
                        contentDescription = "${item.track.title} artwork",
                        coverUrl = item.track.coverUrl,
                        maxDimPx = 480,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (isActive) {
                        AndroidView(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    alpha = if (visibleGen != 0 &&
                                        visibleGen == (engine?.slot?.activeGeneration ?: 0)
                                    ) 1f else 0.001f
                                },
                            factory = { ctx ->
                                TextureView(ctx).apply {
                                    val tv = this
                                    isOpaque = false
                                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                                            textureView = tv
                                            surfaceTexture = st
                                        }

                                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                                            transform(tv)
                                        }

                                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                            if (surfaceTexture === st) surfaceTexture = null
                                            if (textureView === tv) textureView = null
                                            return true
                                        }

                                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                                            // Reveal only a frame this surface actually posted,
                                            // for the generation the engine has prepared.
                                            val activeGen = engine?.slot?.activeGeneration ?: 0
                                            if (surfaceTexture === st && preparedGen != 0 &&
                                                preparedGen == activeGen
                                            ) {
                                                visibleGen = activeGen
                                                transform(tv)
                                            }
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
                Text(
                    text = item.track.title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.track.artist.ifBlank { item.track.codec.name },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
