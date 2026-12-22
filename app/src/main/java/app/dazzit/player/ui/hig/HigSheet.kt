package app.dazzit.player.ui.hig

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Apple HIG bottom sheet wrapper using continuous top corners, Regular material tint,
 * and a 36×5dp capsule grabber.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HigSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = rememberHigColors()
    val shape = remember { ContinuousRoundedShape(HigRadius.sheet, topOnly = true) }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        shape = shape,
        containerColor = HigMaterial.Regular.tintColor(colors.isDark),
        scrimColor = Color.Black.copy(alpha = 0.3f),
        dragHandle = { HigGrabber() },
        content = content,
    )
}

@Composable
fun HigGrabber(modifier: Modifier = Modifier) {
    val colors = rememberHigColors()
    Box(
        modifier = modifier
            .padding(top = 5.dp, bottom = HigSpacing.x1)
            .size(width = 36.dp, height = 5.dp)
            .background(color = colors.tertiaryLabel, shape = CircleShape),
    )
}
