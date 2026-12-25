package app.dazzit.player.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.core.AutomixStatus
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlin.math.roundToInt

/**
 * Dynamic Island-style Mixxit! capsule rendered on Now Playing.
 * Smoothly morphs between analysing, ready countdown, and active transition phases.
 */
@Composable
fun AutomixPhasePill(
    status: AutomixStatus,
    modifier: Modifier = Modifier,
) {
    val visible = status.inMix || (status.enabled && (status.nextAnalyzing || status.ready))
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) +
            scaleIn(
                initialScale = 0.82f,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 420f),
            ),
        exit = fadeOut(spring(dampingRatio = 0.90f, stiffness = Spring.StiffnessMedium)) +
            scaleOut(
                targetScale = 0.84f,
                animationSpec = spring(dampingRatio = 0.90f, stiffness = 440f),
            ),
        modifier = modifier,
    ) {
        val headline = when {
            status.inMix && status.phaseLabel.isNotBlank() -> status.phaseLabel
            status.inMix -> "Mixing"
            status.nextAnalyzing -> "Analysing next"
            status.ready && status.startsInSec != null && status.startsInSec > 0 ->
                "Mix in ${status.startsInSec}s"
            status.ready -> "Mixxit! ready"
            else -> "Mixxit!"
        }
        val keySuffix = if (!status.keyFrom.isNullOrBlank() && !status.keyTo.isNullOrBlank()) {
            " · ${status.keyFrom} → ${status.keyTo}"
        } else ""
        val subtitle = when {
            status.bpmFrom != null && status.bpmTo != null ->
                "${status.bpmFrom.roundToInt()} → ${status.bpmTo.roundToInt()} BPM$keySuffix"
            status.inMix -> "Blending$keySuffix"
            status.nextAnalyzing -> "BPM & key"
            else -> null
        }

        val accent = MaterialTheme.colorScheme.primary
        Box(
            modifier = Modifier
                .shadow(
                    elevation = 16.dp,
                    shape = CircleShape,
                    ambientColor = Color.Black.copy(alpha = 0.65f),
                    spotColor = if (status.inMix) accent.copy(alpha = 0.35f) else Color.Black.copy(alpha = 0.55f),
                )
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF14151A).copy(alpha = 0.94f),
                            Color(0xFF07070A).copy(alpha = 0.96f),
                        )
                    )
                )
                .border(
                    width = 0.75.dp,
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (status.inMix) 0.24f else 0.14f),
                            Color.White.copy(alpha = 0.04f),
                        )
                    ),
                    shape = CircleShape,
                )
                .animateContentSize(
                    animationSpec = spring(dampingRatio = 0.84f, stiffness = 420f)
                )
                .defaultMinSize(minHeight = 44.dp)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(
                            if (status.inMix) accent.copy(alpha = 0.22f)
                            else Color.White.copy(alpha = 0.08f)
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AllInclusive,
                        contentDescription = "Mixxit! active",
                        tint = if (status.inMix) accent else Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.size(16.dp),
                    )
                }
                AnimatedContent(
                    targetState = headline to subtitle,
                    transitionSpec = {
                        (fadeIn(spring(stiffness = 500f)) + scaleIn(initialScale = 0.95f)) togetherWith
                            fadeOut(spring(stiffness = 500f))
                    },
                    label = "mixxitIslandContent",
                ) { (title, sub) ->
                    Column(
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                letterSpacing = (-0.2).sp,
                            ),
                            color = Color.White,
                            maxLines = 1,
                        )
                        if (!sub.isNullOrBlank()) {
                            Text(
                                text = sub,
                                style = MonoSmStyle.copy(fontSize = 11.sp),
                                color = Color.White.copy(alpha = 0.68f),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}
