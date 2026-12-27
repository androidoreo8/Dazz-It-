package app.dazzit.player.ui.components

import app.dazzit.player.ui.hig.GlassTextShadow
import app.dazzit.player.ui.hig.glassIconShadow
import app.dazzit.player.ui.hig.liquidSurfaceActive
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AllInclusive
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.AutomixStatus
import app.dazzit.player.ui.hig.*

internal val AutomixStatus.showTransition: Boolean
    get() = enabled && inMix && !handedOver

@Composable
fun AutomixPhasePill(status: AutomixStatus, modifier: Modifier = Modifier) {
    if (!status.showTransition) return
    Row(
        modifier.higLiquidGlass(LiquidGlassStyle.Overlay, CircleShape)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Outlined.AllInclusive, null, Modifier.size(18.dp).glassIconShadow(), tint = MaterialTheme.colorScheme.primary)
        Text(
            status.phaseLabel.takeIf { it.isNotBlank() }?.let { "Mixxit!  /  $it" } ?: "Mixxit!",
            style = if (liquidSurfaceActive()) HigType.footnote.copy(shadow = GlassTextShadow) else HigType.footnote, color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
