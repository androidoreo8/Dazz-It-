package app.dazzit.player.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AllInclusive
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.AutomixStatus
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlin.math.roundToInt

/**
 * Compact Apple-style Automix status pill displayed on Now Playing during live transitions
 * or background BPM analysis.
 */
@Composable
fun AutomixPhasePill(
    status: AutomixStatus,
    modifier: Modifier = Modifier,
) {
    val visible = status.inMix || (status.enabled && status.nextAnalyzing)
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + scaleIn(initialScale = 0.92f),
        exit = fadeOut() + scaleOut(targetScale = 0.92f),
        modifier = modifier,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (status.inMix && status.phaseLabel.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.62f))
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), CircleShape)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AllInclusive,
                        contentDescription = "Automix active",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = status.phaseLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                    )
                }
            }
            val keySuffix = if (!status.keyFrom.isNullOrBlank() && !status.keyTo.isNullOrBlank()) {
                " · ${status.keyFrom} → ${status.keyTo}"
            } else ""
            val bpmLine = when {
                status.inMix && status.bpmFrom != null && status.bpmTo != null ->
                    "Mixxit! · ${status.bpmFrom.roundToInt()} → ${status.bpmTo.roundToInt()} BPM$keySuffix"
                status.inMix -> "Mixxit! · mixing$keySuffix"
                status.nextAnalyzing -> "Mixxit! · next: analysing…"
                else -> null
            }
            if (bpmLine != null) {
                Text(
                    text = bpmLine,
                    style = MonoSmStyle,
                    color = Color.White.copy(alpha = 0.78f),
                )
            }
        }
    }
}
