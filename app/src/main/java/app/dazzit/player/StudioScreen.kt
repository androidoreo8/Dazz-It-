package app.dazzit.player

import android.app.Activity
import app.dazzit.player.ui.theme.DazzitTheme
import android.view.View
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/** Keep the live graph, accessible band controls and Rust-backed editor in one screen. */
internal class StudioScreen(
    host: Activity, title: String, panel: View, commit: String,
    secondary: String? = null, extra: () -> Unit = {},
    submit: (StudioScreen) -> Unit
) : ComponentDialog(host, android.R.style.Theme_Material_NoActionBar) {
    var ready by mutableStateOf(true)

    init {
        setContentView(ComposeView(context).apply {
            setContent {
                DazzitTheme {
                    Surface(Modifier.fillMaxSize()) {
                        Column(Modifier.systemBarsPadding().imePadding()) {
                            Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),
                                verticalAlignment=Alignment.CenterVertically) {
                                IconButton(onClick={dismiss()}) {Icon(Icons.Default.ArrowBack,"Back")}
                                Text(title,style=MaterialTheme.typography.titleLarge,modifier=Modifier.weight(1f))
                                if(secondary!=null) TextButton(onClick=extra) {Text(secondary)}
                                FilledTonalButton(enabled=ready,onClick={submit(this@StudioScreen)}) {
                                    Text(if(ready) commit else "Fitting…")
                                }
                            }
                            AndroidView(factory={panel},modifier=Modifier.fillMaxWidth().weight(1f))
                        }
                    }
                }
            }
        })
    }
}
