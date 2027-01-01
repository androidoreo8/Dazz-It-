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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import java.util.concurrent.atomic.AtomicBoolean

/** A track plus the local clip uri the user explicitly attached to it (Player UI Studio picker). */
internal data class HomePreviewItem(val track: LibraryTrack, val clipUri: String)

internal object HomePreviewBudget {
    const val MAX_DURATION_MS = 3_000L
    const val MAX_DIMENSION_PX = 480
    const val MAX_FPS = 15.0

    fun isLocalClipUri(uri: String): Boolean =
        uri.startsWith("content://", ignoreCase = true) || uri.startsWith("file://", ignoreCase = true)

    // Measured facts only: duration and size come from the prepared player, fps from the
    // container when it reports one. Unknown fps (null) is accepted and reported as a
    // limitation rather than guessed.
    fun accepts(durationMs: Long, width: Int, height: Int, fps: Double?): Boolean =
        durationMs in 1..MAX_DURATION_MS &&
            width > 0 && height > 0 && maxOf(width, height) <= MAX_DIMENSION_PX &&
            (fps == null || (fps > 0.0 && fps <= MAX_FPS))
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
    hasLocalClip: Boolean,
): Boolean = optIn && motionEnabled && !deepPerformance && !weakChipset &&
    lifecycleStarted && screenInteractive && !expandedPlayerActive && scrollSettled && hasLocalClip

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

/**
 * One reusable decoder for the whole shelf: a single HandlerThread and a single
 * MediaPlayer. Every operation is posted to that one worker, so a rebind always runs
 * reset() on the previous source before setDataSource on the next — release-before-rebind
 * is serialized by the queue, never raced. Callbacks carry the slot generation they were
 * loaded under and are dropped when the slot has moved on. Silent, looping, local only.
 */
private class HomePreviewDecoder(private val context: Context, private val slot: HomePreviewSlot) {
    var onReady: (gen: Int, width: Int, height: Int) -> Unit = { _, _, _ -> }
    var onFail: (gen: Int) -> Unit = {}

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("HomePreview").apply { start() }
    private val worker = Handler(thread.looper)
    private val closed = AtomicBoolean(false)

    @Volatile private var loadGen = 0
    @Volatile private var loadUri = ""
    private var player: MediaPlayer? = null
    private var surface: Surface? = null

    private fun fail(gen: Int) {
        main.post { if (slot.isCurrent(gen)) onFail(gen) }
    }

    fun bind(gen: Int, clipUri: String, surfaceTexture: SurfaceTexture) {
        if (closed.get()) return
        worker.post {
            if (closed.get()) return@post
            loadGen = gen
            loadUri = clipUri
            runCatching {
                if (!HomePreviewBudget.isLocalClipUri(clipUri)) error("remote clip")
                val mp = player ?: MediaPlayer().also { created ->
                    player = created
                    created.setOnPreparedListener { ready -> onPrepared(loadGen, loadUri, ready) }
                    created.setOnErrorListener { _, _, _ ->
                        fail(loadGen)
                        true
                    }
                    created.setOnVideoSizeChangedListener { _, w, h ->
                        val g = loadGen
                        main.post { if (slot.isCurrent(g)) onReadySize(g, w, h) }
                    }
                }
                mp.reset()
                surface?.release()
                surface = Surface(surfaceTexture)
                mp.setSurface(surface)
                mp.setVolume(0f, 0f)
                mp.isLooping = true
                mp.setDataSource(appContext, Uri.parse(clipUri))
                mp.prepareAsync()
            }.onFailure {
                runCatching { player?.reset() }
                fail(gen)
            }
        }
    }

    private fun onReadySize(gen: Int, width: Int, height: Int) {
        // Size-only updates before prepared: keep the callback surface small and let
        // onPrepared deliver the authoritative measured size.
        if (width > 0 && height > 0) onSizeOnly(gen, width, height)
    }

    var onSizeOnly: (gen: Int, width: Int, height: Int) -> Unit = { _, _, _ -> }

    private fun onPrepared(gen: Int, clipUri: String, ready: MediaPlayer) {
        worker.post {
            if (closed.get() || gen != loadGen || !slot.isCurrent(gen)) return@post
            runCatching {
                val width = ready.videoWidth
                val height = ready.videoHeight
                val duration = ready.duration.toLong()
                val fps = runCatching {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(appContext, Uri.parse(clipUri))
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                            ?.toDoubleOrNull()
                    } finally {
                        retriever.release()
                    }
                }.getOrNull()
                if (!HomePreviewBudget.accepts(duration, width, height, fps)) {
                    ready.reset()
                    fail(gen)
                    return@runCatching
                }
                ready.start()
                main.post { if (slot.isCurrent(gen)) onReady(gen, width, height) }
            }.onFailure { fail(gen) }
        }
    }

    fun stop() {
        worker.post {
            loadGen = 0
            runCatching { player?.reset() }
            surface?.release()
            surface = null
        }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        worker.post {
            runCatching { player?.release() }
            player = null
            surface?.release()
            surface = null
            thread.quitSafely()
        }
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
        val registered = runCatching {
            ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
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
 * centered tile only. Every other tile is the normal static artwork, and the tile box
 * never changes size, so starting/stopping a preview cannot shift Home layout.
 * No light sampling: VideoLight is deliberately not used here.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeVisualPreviewShelf(
    items: List<HomePreviewItem>,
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

    val slot = remember { HomePreviewSlot() }
    val decoder = remember(context, slot) { HomePreviewDecoder(context, slot) }
    var visibleGen by remember { mutableIntStateOf(0) }
    var videoWidth by remember { mutableIntStateOf(0) }
    var videoHeight by remember { mutableIntStateOf(0) }
    var failedKey by remember { mutableStateOf<String?>(null) }
    var surfaceTexture by remember { mutableStateOf<SurfaceTexture?>(null) }
    var textureView by remember { mutableStateOf<TextureView?>(null) }

    SideEffect {
        decoder.onReady = { gen, w, h ->
            videoWidth = w
            videoHeight = h
            visibleGen = gen
        }
        decoder.onSizeOnly = { _, w, h ->
            videoWidth = w
            videoHeight = h
        }
        decoder.onFail = { gen ->
            failedKey = slot.activeKey?.takeIf { gen == slot.activeGeneration }
            visibleGen = 0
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

    LaunchedEffect(videoWidth, videoHeight, textureView) {
        textureView?.let(::transform)
    }

    // Single binding point. Any change of tile, surface, gate or lifecycle re-runs this:
    // leaving invalidates the generation first, then the queued reset runs on the worker
    // before the next load, so a stale frame can never be posted to the new tile.
    LaunchedEffect(activeKey, surfaceTexture) {
        val item = activeItem
        val st = surfaceTexture
        if (item == null || st == null || failedKey == activeKey) {
            slot.leave()
            decoder.stop()
            visibleGen = 0
            return@LaunchedEffect
        }
        videoWidth = 0
        videoHeight = 0
        val gen = slot.bind("${item.track.id}\n${item.clipUri}")
        decoder.bind(gen, item.clipUri, st)
    }

    DisposableEffect(Unit) {
        onDispose {
            slot.leave()
            decoder.close()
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
                                    alpha = if (visibleGen != 0 && visibleGen == slot.activeGeneration) 1f else 0.001f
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

                                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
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
