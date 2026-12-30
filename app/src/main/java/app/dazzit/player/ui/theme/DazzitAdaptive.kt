package app.dazzit.player.ui.theme

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.PerformanceTelemetry
import kotlin.math.roundToInt

/**
 * Container-measured viewport bucket covering tiny DAPs (e.g. Surfans F20 Pro Plus),
 * phones, landscape handhelds, foldables, and large tablets (Redmi Pad Pro / Legion Y70).
 */
enum class DazzitScreenClass(val label: String) {
    MICRO_COMPACT("Mini DAP"),
    COMPACT_PORTRAIT("Compact"),
    COMPACT_LANDSCAPE("Landscape"),
    MEDIUM("Medium"),
    EXPANDED_TABLET("Tablet"),
}

@Immutable
data class DazzitAdaptiveMetrics(
    val widthDp: Dp = 390.dp,
    val heightDp: Dp = 844.dp,
    val screenClass: DazzitScreenClass = DazzitScreenClass.COMPACT_PORTRAIT,
    val verticalBars: Dp = 0.dp,
) {
    val isLandscape: Boolean
        get() = widthDp > heightDp && widthDp >= 420.dp

    val isTinyScreen: Boolean
        get() = screenClass == DazzitScreenClass.MICRO_COMPACT

    // Keep edge-to-edge dimensions for deck geometry. Only chrome density
    // depends on space between the system bars. The keyboard is independent.
    val usableHeight: Dp get() = (heightDp - verticalBars).coerceAtLeast(0.dp)
    val isShortWindow: Boolean
        get() = isShortScreenHeight(usableHeight)

    val isCompactVertical: Boolean
        get() = isTinyScreen || isShortWindow || (isLandscape && heightDp < 520.dp)

    val useNavigationRail: Boolean
        get() = screenClass == DazzitScreenClass.EXPANDED_TABLET || isLandscape

    val useSplitLandscapeLayout: Boolean
        get() = isLandscape

    val horizontalPadding: Dp
        get() = when (screenClass) {
            DazzitScreenClass.MICRO_COMPACT -> 10.dp
            DazzitScreenClass.COMPACT_PORTRAIT -> 20.dp
            DazzitScreenClass.COMPACT_LANDSCAPE -> 16.dp
            DazzitScreenClass.MEDIUM -> 24.dp
            DazzitScreenClass.EXPANDED_TABLET -> 28.dp
        }

    val contentMaxWidth: Dp
        get() = when (screenClass) {
            DazzitScreenClass.MICRO_COMPACT -> 600.dp
            DazzitScreenClass.COMPACT_PORTRAIT -> 600.dp
            DazzitScreenClass.COMPACT_LANDSCAPE -> 900.dp
            DazzitScreenClass.MEDIUM -> 840.dp
            DazzitScreenClass.EXPANDED_TABLET -> 1240.dp
        }

    val stageMaxWidth: Dp
        get() = when (screenClass) {
            DazzitScreenClass.MICRO_COMPACT -> 600.dp
            DazzitScreenClass.COMPACT_PORTRAIT -> 600.dp
            DazzitScreenClass.COMPACT_LANDSCAPE -> 1000.dp
            DazzitScreenClass.MEDIUM -> 960.dp
            DazzitScreenClass.EXPANDED_TABLET -> 1360.dp
        }

    val footerSpacing: Dp
        get() = when {
            isShortWindow -> 4.dp
            isTinyScreen -> 6.dp
            isLandscape && heightDp < 520.dp -> 6.dp
            else -> 12.dp
        }

    val footerBottomPadding: Dp
        get() = when {
            isShortWindow -> 4.dp
            isTinyScreen -> 8.dp
            isLandscape && heightDp < 520.dp -> 8.dp
            else -> 16.dp
        }

    val miniplayerMinHeight: Dp
        get() = when {
            isShortWindow -> 44.dp
            isTinyScreen || (isLandscape && heightDp < 460.dp) -> 50.dp
            else -> 64.dp
        }

    val navBarMinHeight: Dp
        get() = when {
            isShortWindow -> 44.dp
            isTinyScreen || (isLandscape && heightDp < 460.dp) -> 48.dp
            else -> 52.dp
        }

    val homeHeroMinHeight: Dp
        get() = when {
            isTinyScreen -> 200.dp
            isLandscape && heightDp < 500.dp -> 220.dp
            screenClass == DazzitScreenClass.EXPANDED_TABLET -> 420.dp
            else -> 384.dp
        }

    val homeRecentCardSize: Dp
        get() = when {
            isTinyScreen -> 84.dp
            screenClass == DazzitScreenClass.EXPANDED_TABLET -> 132.dp
            else -> 112.dp
        }

    val transportButtonSize: Dp
        get() = when {
            isTinyScreen -> 48.dp
            isLandscape && heightDp < 460.dp -> 48.dp
            else -> 56.dp
        }

    val playButtonSize: Dp
        get() = when {
            isTinyScreen -> 52.dp
            isLandscape && heightDp < 460.dp -> 56.dp
            else -> 64.dp
        }
}

/** True when vertical space is cramped (under 480 dp, e.g. compact DAPs or landscape). */
fun isShortScreenHeight(heightDp: Dp): Boolean = heightDp < 480.dp

/** Settings hides its miniplayer on short windows so rows stay visible above the dock. */
fun shouldShowSettingsMiniplayer(heightDp: Dp): Boolean = !isShortScreenHeight(heightDp)

fun classifyScreenSize(widthDp: Dp, heightDp: Dp): DazzitScreenClass {
    val isWide = widthDp > heightDp
    return when {
        widthDp < 340.dp || heightDp < 400.dp -> {
            if (isWide && widthDp >= 440.dp) DazzitScreenClass.COMPACT_LANDSCAPE
            else DazzitScreenClass.MICRO_COMPACT
        }
        widthDp >= 840.dp -> DazzitScreenClass.EXPANDED_TABLET
        isWide && heightDp < 560.dp -> DazzitScreenClass.COMPACT_LANDSCAPE
        widthDp >= 600.dp -> DazzitScreenClass.MEDIUM
        else -> DazzitScreenClass.COMPACT_PORTRAIT
    }
}

val LocalDazzitAdaptive = staticCompositionLocalOf { DazzitAdaptiveMetrics() }

@Composable
fun ProvideDazzitAdaptive(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val bars = WindowInsets.systemBars
        val verticalBars = with(density) { (bars.getTop(this) + bars.getBottom(this)).toDp() }
        val metrics = remember(maxWidth, maxHeight, verticalBars) {
            DazzitAdaptiveMetrics(
                widthDp = maxWidth,
                heightDp = maxHeight,
                verticalBars = verticalBars,
                screenClass = classifyScreenSize(maxWidth, maxHeight),
            )
        }
        LaunchedEffect(metrics.screenClass, maxWidth, maxHeight) {
            PerformanceTelemetry.setScreenProfile(
                "${metrics.screenClass.label} (${maxWidth.value.roundToInt()}×${maxHeight.value.roundToInt()}dp)",
            )
        }
        CompositionLocalProvider(LocalDazzitAdaptive provides metrics) {
            content()
        }
    }
}
