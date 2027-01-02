package app.dazzit.player.ui.components

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun MissingTrackArtwork(
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "?",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// Cache only the hardware limit across rows. Performance mode can change at runtime.
@Volatile private var cachedArtworkLimit: Int? = null

private fun deviceArtworkLimit(context: android.content.Context): Int =
    cachedArtworkLimit ?: app.dazzit.player.core.LowEndChipsetProfile.detect(context).let { profile ->
        val limit = if (profile.isWeakChipset) minOf(256, profile.recommendedArtworkMaxPx.takeIf { it > 0 } ?: 256) else 0
        cachedArtworkLimit = limit
        limit
    }

/** The cache key includes the size, so preloads must apply the same limits as the image. */
@Composable
internal fun stitchArtworkMaxPx(requested: Int): Int {
    val limit = if (LocalDeepPerformanceMode.current) 256 else deviceArtworkLimit(LocalContext.current)
    return if (limit > 0 && (requested == 0 || requested > limit)) limit else requested
}

/** Remember a Coil model capped to [maxDimPx] and the device/performance-mode artwork limit. */
@Composable
internal fun rememberSizedArtworkModel(coverUrl: String, maxDimPx: Int): Any {
    val context = LocalContext.current
    val effectiveMaxDimPx = stitchArtworkMaxPx(maxDimPx)
    val upgradedUrl = remember(coverUrl) { app.dazzit.player.stream.upgradeYouTubeArtworkUrl(coverUrl) }
    return remember(context, upgradedUrl, effectiveMaxDimPx) {
        if (effectiveMaxDimPx > 0) {
            coil.request.ImageRequest.Builder(context)
                .data(upgradedUrl)
                .size(effectiveMaxDimPx)
                .scale(coil.size.Scale.FIT)
                .build()
        } else {
            upgradedUrl
        }
    }
}

/** Number only repeated IDs. A re-sort or insertion elsewhere must not change a row's key. */
internal inline fun <T> stableItemKeys(items: List<T>, section: String, idOf: (T) -> String): List<String> {
    val counts = HashMap<String, Int>()
    return items.map { item ->
        val id = idOf(item)
        val occurrence = counts.merge(id, 1, Int::plus)
        if (occurrence == 1) "$section:$id" else "$section#$occurrence:$id"
    }
}

private enum class RemoteArtworkState { Loading, Loaded, Missing }

@Composable
fun StitchTrackArtwork(
    uri: Uri?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    maxDimPx: Int = 0,
    blurRadiusDp: androidx.compose.ui.unit.Dp = 0.dp,
    isUnavailable: Boolean = false,
    coverUrl: String = "",
    fillFrame: Boolean = false,
    forceFit: Boolean = false,
) {
    if (isUnavailable) {
        MissingTrackArtwork(modifier = modifier)
        return
    }
    val context = LocalContext.current
    val effectiveMaxDimPx = stitchArtworkMaxPx(maxDimPx)
    val uriKey = uri?.toString()
    val artRevision by EmbeddedArtCache.revision.collectAsStateWithLifecycle()
    val artState = remember(uriKey, effectiveMaxDimPx, artRevision) {
        mutableStateOf(uri?.let { EmbeddedArtCache.getBestCached(it, effectiveMaxDimPx) })
    }
    var artMissing by remember(uriKey, effectiveMaxDimPx, artRevision) {
        mutableStateOf(uri == null || EmbeddedArtCache.isKnownMiss(uri))
    }
    LaunchedEffect(uriKey, effectiveMaxDimPx, artRevision) {
        if (uri != null) {
            // A preload may have completed after remember() but before this effect started.
            val image = EmbeddedArtCache.getCached(uri, effectiveMaxDimPx)
                ?: if (!EmbeddedArtCache.isKnownMiss(uri)) EmbeddedArtCache.load(context, uri, effectiveMaxDimPx) else null
            if (image != null) artState.value = image
            artMissing = image == null
        }
    }
    val resolvedBitmap = artState.value
    remember(context) { app.dazzit.player.core.AudioUiEnhancementPrefs.ensureLoaded(context) }
    val enhancementState by app.dazzit.player.core.AudioUiEnhancementPrefs.state.collectAsStateWithLifecycle()
    val useFit = (forceFit || enhancementState.fitArtworkNoCrop) && blurRadiusDp == 0.dp && !fillFrame
    val effectModifier = if (blurRadiusDp > 0.dp && android.os.Build.VERSION.SDK_INT >= 31) {
        modifier.then(Modifier.clipToBounds())
    } else {
        modifier
    }
    if (resolvedBitmap != null) {
        Image(
            bitmap = resolvedBitmap,
            contentDescription = contentDescription,
            contentScale = if (useFit) ContentScale.Fit else ContentScale.Crop,
            modifier = effectModifier,
        )
    } else if (coverUrl.isNotBlank()) {
        val artworkModel = rememberSizedArtworkModel(coverUrl, maxDimPx)
        var remoteState by remember(coverUrl) { mutableStateOf(RemoteArtworkState.Loading) }
        coil.compose.AsyncImage(
            model = artworkModel,
            contentDescription = contentDescription,
            contentScale = if (useFit) ContentScale.Fit else ContentScale.Crop,
            onLoading = { remoteState = RemoteArtworkState.Loading },
            onSuccess = { remoteState = RemoteArtworkState.Loaded },
            onError = { remoteState = RemoteArtworkState.Missing },
            modifier = effectModifier.artworkLoadingShimmer(
                loading = remoteState == RemoteArtworkState.Loading,
                artMissing = remoteState == RemoteArtworkState.Missing,
                showMissingNote = blurRadiusDp == 0.dp,
            ),
        )
    } else {
        Box(
            modifier = effectModifier.artworkLoadingShimmer(
                loading = !artMissing,
                artMissing = artMissing,
                showMissingNote = blurRadiusDp == 0.dp,
            ),
        )
    }
}
