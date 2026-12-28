package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.CoverFlowConfig
import app.dazzit.player.data.FlowVariant
import app.dazzit.player.data.LibraryScrollMode
import app.dazzit.player.ui.components.CoverFlowCarousel
import app.dazzit.player.ui.components.DiscFlowCarousel
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle

@Composable
fun CoverFlowLibraryStage(
    scrollMode: LibraryScrollMode,
    config: CoverFlowConfig,
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    firstTapInstaPlay: Boolean,
    onActiveIndexChange: (Int) -> Unit,
    onActivateItem: (LibraryBrowserItem) -> Unit,
    onHeaderReadout: (String?) -> Unit,
    onLiveScrollPos: ((Float) -> Unit)? = null,
    onLongPressItem: ((LibraryBrowserItem) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val safeConfig = config.clamped()
    val safeIndex = activeIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    val activeItem = items.getOrNull(safeIndex)
    val motion = LocalDazzitMotion.current

    LaunchedEffect(activeItem?.id, items.size) {
        onHeaderReadout(activeItem?.codecLabel)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("cover_flow_library_stage"),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (safeConfig.showTrackMetadata && activeItem != null) {
            AnimatedContent(
                targetState = activeItem.id,
                transitionSpec = {
                    if (!motion.enabled) EnterTransition.None togetherWith ExitTransition.None
                    else fadeIn(motion.tweenSpec(200)) togetherWith fadeOut(motion.tweenSpec(160))
                },
                label = "coverFlowHeaderMeta",
            ) { _ ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = activeItem.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = activeItem.subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        val onItemClick: (Int, LibraryBrowserItem) -> Unit = { clickedIdx, item ->
            if (firstTapInstaPlay || clickedIdx == safeIndex) {
                onActiveIndexChange(clickedIdx)
                onActivateItem(item)
            } else {
                onActiveIndexChange(clickedIdx)
            }
        }
        val onItemLongPress: ((Int, LibraryBrowserItem) -> Unit)? =
            onLongPressItem?.let { cb -> { _, item -> cb(item) } }
        val carouselModifier = Modifier
            .weight(1f)
            .fillMaxWidth()

        if (safeConfig.variant == FlowVariant.DISCS) {
            DiscFlowCarousel(
                items = items,
                activeIndex = safeIndex,
                config = safeConfig,
                scrollMode = scrollMode,
                onActiveIndexChange = onActiveIndexChange,
                onItemClick = onItemClick,
                onLiveScrollPos = onLiveScrollPos,
                onItemLongPress = onItemLongPress,
                modifier = carouselModifier,
            )
        } else {
            CoverFlowCarousel(
                items = items,
                activeIndex = safeIndex,
                config = safeConfig,
                scrollMode = scrollMode,
                onActiveIndexChange = onActiveIndexChange,
                onItemClick = onItemClick,
                onLiveScrollPos = onLiveScrollPos,
                onItemLongPress = onItemLongPress,
                modifier = carouselModifier,
            )
        }

        if (safeConfig.showTrackMetadata && activeItem != null) {
            Row(
                modifier = Modifier
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CodecChip(label = activeItem.codecLabel, isHiRes = activeItem.isHiRes)
                Text(
                    text = activeItem.durationLabel,
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
