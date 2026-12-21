package app.dazzit.player.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import app.dazzit.player.ui.screens.PlayerControls
import androidx.compose.ui.platform.LocalContext

@Composable
internal fun PopLine(index: Int, text: String, scale: Float) {
    if (text.isBlank()) return
    val fast = PlayerControls.performance(LocalContext.current).value
    key(index, text) {
        val progress = remember { Animatable(if (fast) 1f else .72f) }
        LaunchedEffect(fast) {
            if (fast) progress.snapTo(1f)
            else progress.animateTo(1f, spring(dampingRatio = .54f, stiffness = 370f))
        }
        BoxWithConstraints(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.CenterStart) {
            val size = (maxWidth.value / 7f).coerceIn(26f, 68f) * scale
            Text(text, fontSize = size.sp, lineHeight = (size * 1.1f).sp, fontWeight = FontWeight.Bold,
                color = Color.White, modifier = Modifier.verticalScroll(rememberScrollState()).graphicsLayer {
                    scaleX = progress.value
                    scaleY = progress.value
                    alpha = ((progress.value - .72f) / .28f).coerceIn(0f, 1f)
                })
        }
    }
}
