package app.dazzit.player.ui.components

import app.dazzit.player.ui.hig.GlassTextShadow
import app.dazzit.player.ui.hig.glassIconShadow
import app.dazzit.player.ui.hig.liquidSurfaceActive
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.EarmaginationState
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.LiquidGlassStyle
import app.dazzit.player.ui.hig.higLiquidGlass
import app.dazzit.player.ui.hig.higPressable

/**
 * Active Earmagination pill showing the target model and jumping straight back to Earmagination.
 */
@Composable
fun EarmaginationPill(
    targetModelName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
) {
    val label = targetModelName.trim().ifBlank { "Target" }
    val accent = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = modifier
            .testTag("earmagination_pill")
            .higLiquidGlass(LiquidGlassStyle.Overlay, CircleShape)
            .higPressable(onClick = onClick, role = Role.Button, pressedScale = 0.96f)
            .semantics { contentDescription = "Earmagination active: hear like $label" }
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.GraphicEq,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(16.dp).glassIconShadow(),
        )
        Text(
            text = label,
            style = HigType.footnote.copy(fontWeight = FontWeight.SemiBold, shadow = if (liquidSurfaceActive()) GlassTextShadow else null),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * State-driven overload: renders only while Earmagination is enabled with a selected target.
 */
@Composable
fun EarmaginationPill(
    state: EarmaginationState?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state?.enabled != true) return
    val targetLabel = state.targetModel?.displayLabel?.takeIf { it.isNotBlank() } ?: return
    EarmaginationPill(
        targetModelName = targetLabel,
        onClick = onClick,
        modifier = modifier,
        active = true,
    )
}
