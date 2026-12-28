package app.dazzit.player.ui.components

import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.drawToBitmap
import app.dazzit.player.core.AbCompareState
import app.dazzit.player.core.BlindResultTaunts
import app.dazzit.player.core.RecapLeaderboardStore
import app.dazzit.player.ui.ShareStatCardExporter
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigProgressArc
import app.dazzit.player.ui.hig.HigProgressTone
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle

/**
 * Shareable, HIG-styled A/B & ABX results card matching the visual flair of `Dazz Wazzit!`.
 * Reuses [ShareStatCardExporter] for gallery Save & system Share sheet.
 */
@Composable
fun AbCompareResultsCard(
    state: AbCompareState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = rememberHigColors()
    val context = LocalContext.current
    val rootView = LocalView.current
    val cardShape = ContinuousRoundedShape(HigRadius.sheet)
    val taunt = remember(state.blindWins, state.blindTrials, state.difficulty, state.bypassAllEq, state.loudnessMatchEnabled, state.abxEnabled) {
        BlindResultTaunts.pickContextual(state, seed = state.blindTrials * 31 + state.blindWins * 17 + state.xp)
    }

    // Record best ABX/AB score locally for Dazz Wazzit! Ranking tab
    remember(state.blindTrials, state.accuracyPercent) {
        if (state.blindTrials >= 4) {
            RecapLeaderboardStore.recordAbxScore(
                context = context,
                handle = RecapLeaderboardStore.loadSelfHandle(context),
                accuracyPercent = state.accuracyPercent,
            )
        }
        true
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .then(
                if (app.dazzit.player.ui.hig.liquidSurfaceActive()) Modifier else Modifier
                    .background(Brush.verticalGradient(listOf(colors.accent.copy(alpha = 0.22f), colors.groupedBackground)))
                    .border(1.dp, colors.accent.copy(alpha = 0.45f), cardShape),
            )
            .padding(HigSpacing.x3)
            .testTag("ab_results_share_card"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HigSpacing.x2),
    ) {
        Text(
            text = if (state.abxEnabled) "ABX CHALLENGE REPORT" else "A/B BLIND REPORT",
            style = MonoSmStyle.copy(letterSpacing = 1.4.sp),
            color = colors.accent,
        )

        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(120.dp)) {
            HigProgressArc(
                progress = (state.accuracyPercent / 100f).coerceIn(0.04f, 1f),
                size = 120.dp,
                strokeWidth = 9.dp,
                tone = HigProgressTone.Accent,
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "${state.accuracyPercent}%",
                    style = HigType.title1.copy(fontWeight = FontWeight.Bold),
                    color = colors.label,
                )
                Text(
                    text = "${state.blindWins}/${state.blindTrials}",
                    style = MonoSmStyle,
                    color = colors.secondaryLabel,
                )
            }
        }

        Text(
            text = "${state.rankTitle} · ${state.xp} XP",
            style = MonoMdStyle.copy(fontWeight = FontWeight.SemiBold),
            color = colors.label,
        )
        if (state.accuracyPercent == 67) {
            val animateSeesaw = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current
            val phase = if (animateSeesaw) {
                val seesaw = rememberInfiniteTransition(label = "abx67Seesaw")
                val animatedPhase by seesaw.animateFloat(
                    initialValue = -1f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 600, easing = FastOutSlowInEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "abx67Phase",
                )
                animatedPhase
            } else {
                0f
            }
            // Right hand goes up first (negative Y), left hand goes up as right goes down; right hand flipped horizontally.
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 4.dp),
            ) {
                Text(
                    text = "🫴",
                    fontSize = 30.sp,
                    modifier = Modifier.graphicsLayer {
                        translationY = phase * 9.dp.toPx()
                    },
                )
                Text(
                    text = "🫴",
                    fontSize = 30.sp,
                    modifier = Modifier.graphicsLayer {
                        scaleX = -1f
                        translationY = -phase * 9.dp.toPx()
                    },
                )
            }
        } else {
            Text(
                text = taunt,
                style = HigType.headline,
                color = colors.accent,
                textAlign = TextAlign.Center,
            )
        }
        Text(
            text = "${state.scoreVerdict} · ${state.confidenceLabel}",
            style = HigType.caption1,
            color = colors.secondaryLabel,
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(HigSpacing.half))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            HigButton(
                text = "Save",
                style = HigButtonStyle.Tinted,
                onClick = {
                    runCatching {
                        val bmp = rootView.drawToBitmap()
                        val ok = ShareStatCardExporter.savePageBitmapToGallery(context, bmp, "ABX_Result_${state.accuracyPercent}pct")
                        Toast.makeText(
                            context,
                            if (ok) "Saved to Pictures/DazzIt" else "Could not save image",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
                modifier = Modifier.weight(1f).testTag("ab_results_save_button"),
            )
            HigButton(
                text = "Share",
                onClick = {
                    runCatching {
                        val bmp = rootView.drawToBitmap()
                        ShareStatCardExporter.sharePageBitmap(context, bmp, "ABX_Result_${state.accuracyPercent}pct")
                    }
                },
                modifier = Modifier.weight(1f).testTag("ab_results_share_button"),
            )
        }
        HigButton(
            text = "Done",
            style = HigButtonStyle.Plain,
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
