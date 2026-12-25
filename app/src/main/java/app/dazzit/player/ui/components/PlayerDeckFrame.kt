package app.dazzit.player.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.FreeformLayoutPrefs
import app.dazzit.player.core.FreeformModuleId
import app.dazzit.player.core.FreeformModuleState

/**
 * Option A modular deck frame: renders Player UI slots in a customizable ordered vertical stack
 * with per-module nudge offsets, yellow center-snap guide, resize, collapse, hide (closing gaps
 * cleanly), and reorder controls.
 */
@Composable
fun PlayerDeckFrame(
    styleKey: String,
    stage: @Composable () -> Unit,
    title: @Composable () -> Unit,
    dock: (@Composable () -> Unit)? = null,
    progress: @Composable () -> Unit,
    controls: @Composable () -> Unit,
    badges: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalSpacing: Dp = 8.dp,
    stageWeight: Float = 1f,
) {
    val states by FreeformLayoutPrefs.states.collectAsState()
    val editingStyleKey by FreeformLayoutPrefs.editingStyleKey.collectAsState()
    val editMode = editingStyleKey == styleKey
    val storeState = FreeformLayoutPrefs.stateFor(states, styleKey)

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(verticalSpacing),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            storeState.moduleOrder.forEach { id ->
                val slotContent: (@Composable () -> Unit)? = when (id) {
                    FreeformModuleId.STAGE -> stage
                    FreeformModuleId.TITLE -> title
                    FreeformModuleId.DOCK -> dock
                    FreeformModuleId.PROGRESS -> progress
                    FreeformModuleId.CONTROLS -> controls
                }
                if (slotContent != null) {
                    val mState = storeState.modules[id] ?: FreeformModuleState()
                    val isVisible = !mState.hidden || editMode
                    val fillWeight = id == FreeformModuleId.STAGE && isVisible && !mState.collapsed
                    val mod = if (fillWeight) {
                        Modifier.fillMaxWidth().weight(stageWeight, fill = true)
                    } else {
                        Modifier.fillMaxWidth()
                    }
                    FreeformEditableModule(
                        id = id,
                        allowReorder = true,
                        modifier = mod,
                        content = slotContent,
                    )
                }
            }
        }
        if (badges != null) {
            Box(modifier = Modifier.align(Alignment.TopEnd)) {
                badges()
            }
        }
    }
}
