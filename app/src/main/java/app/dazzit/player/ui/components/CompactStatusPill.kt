package app.dazzit.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline

internal val CompactPillIconSize = 14.dp
internal val CompactPillTextStyle = HigType.caption2.copy(fontWeight = FontWeight.SemiBold)

/** Shared geometry and type. The caller owns the status colours, text and actions. */
@Composable
internal fun CompactStatusPill(
    color: Color,
    borderColor: Color,
    modifier: Modifier = Modifier,
    interaction: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(color)
            .border(higHairline(), borderColor, CircleShape)
            .then(interaction)
            .padding(horizontal = HigSpacing.x1, vertical = HigSpacing.half),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HigSpacing.half),
    ) {
        ProvideTextStyle(CompactPillTextStyle, content)
    }
}
