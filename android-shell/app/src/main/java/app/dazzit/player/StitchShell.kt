package app.dazzit.player

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

// Navigation and design tokens from the repository's Compose UI (8b81f2e).
enum class PrimaryNavTab(val label: String) {
    HOME("Home"),
    LIBRARY("Library"),
    SETTINGS("Settings"),
}

@Composable
fun StitchPrimaryNavBar(
    activeTab: PrimaryNavTab,
    onSelectTab: (PrimaryNavTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PrimaryNavTab.entries.forEach { tab ->
            val selected = tab == activeTab
            val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(
                        role = Role.Tab,
                        onClick = { onSelectTab(tab) },
                    )
                    .semantics { contentDescription = tab.label }
                    .padding(vertical = 8.dp)
                    .testTag("nav_tab_${tab.name.lowercase()}"),
                contentAlignment = Alignment.Center,
            ) {
                StitchPrimaryNavIcon(
                    tab = tab,
                    tint = tint,
                    strokeWidthDp = if (selected) 1.85f else 1.6f,
                )
            }
        }
    }
}

@Composable
fun StitchPrimaryNavIcon(
    tab: PrimaryNavTab,
    tint: Color,
    strokeWidthDp: Float = 1.6f,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(28.dp)) {
        val sx = size.width / 24f
        val sy = size.height / 24f
        val stroke = Stroke(
            width = strokeWidthDp.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        when (tab) {
            PrimaryNavTab.HOME -> {
                val roof = Path().apply {
                    moveTo(3f * sx, 10.5f * sy)
                    lineTo(12f * sx, 3f * sy)
                    lineTo(21f * sx, 10.5f * sy)
                }
                val body = Path().apply {
                    moveTo(5.5f * sx, 8.5f * sy)
                    lineTo(5.5f * sx, 20f * sy)
                    lineTo(18.5f * sx, 20f * sy)
                    lineTo(18.5f * sx, 8.5f * sy)
                }
                val door = Path().apply {
                    moveTo(10f * sx, 20f * sy)
                    lineTo(10f * sx, 14.5f * sy)
                    lineTo(14f * sx, 14.5f * sy)
                    lineTo(14f * sx, 20f * sy)
                }
                drawPath(roof, tint, style = stroke)
                drawPath(body, tint, style = stroke)
                drawPath(door, tint, style = stroke)
            }

            PrimaryNavTab.LIBRARY -> {
                val stem = Path().apply {
                    moveTo(9f * sx, 18f * sy)
                    lineTo(9f * sx, 5f * sy)
                    lineTo(20f * sx, 3f * sy)
                    lineTo(20f * sx, 16f * sy)
                }
                drawPath(stem, tint, style = stroke)
                drawCircle(
                    color = tint,
                    radius = 2.5f * sx,
                    center = Offset(6.5f * sx, 18f * sy),
                    style = stroke,
                )
                drawCircle(
                    color = tint,
                    radius = 2.5f * sx,
                    center = Offset(17.5f * sx, 16f * sy),
                    style = stroke,
                )
            }

            PrimaryNavTab.SETTINGS -> {
                val cx = 12f * sx
                val cy = 12f * sy
                drawCircle(
                    color = tint,
                    radius = 3.1f * sx,
                    center = Offset(cx, cy),
                    style = stroke,
                )
                val gear = Path()
                val teeth = 8
                val outerR = 8.8f * sx
                val innerR = 6.3f * sx
                val totalSteps = teeth * 4
                for (step in 0..totalSteps) {
                    val angle = (step.toDouble() / totalSteps.toDouble()) * 2.0 * Math.PI - Math.PI / 2.0
                    val mod = step % 4
                    val r = if (mod == 0 || mod == 1) outerR else innerR
                    val px = cx + (r * kotlin.math.cos(angle)).toFloat()
                    val py = cy + (r * kotlin.math.sin(angle)).toFloat()
                    if (step == 0) gear.moveTo(px, py) else gear.lineTo(px, py)
                }
                gear.close()
                drawPath(gear, tint, style = stroke)
            }
        }
    }
}


@Composable
fun StitchShell(status:String, history:String, actions: Map<String,()->Unit>, tuning:Boolean, eqOn:Boolean, switchEq:(Boolean)->Unit, toggle:()->Unit) {
    var tab by rememberSaveable { mutableStateOf(PrimaryNavTab.HOME) }
    var diagnostics by rememberSaveable { mutableStateOf(false) }
    DazzitTheme {
        val colors=MaterialTheme.colorScheme
        Scaffold(bottomBar={
            Surface(tonalElevation=4.dp) {
                Column(Modifier.navigationBarsPadding().padding(horizontal=18.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(status,Modifier.weight(1f),color=colors.primary, style=MaterialTheme.typography.labelLarge)
                        Text("EQ",style=MaterialTheme.typography.labelMedium)
                        Switch(checked=eqOn,onCheckedChange=switchEq,modifier=Modifier.semantics {contentDescription="Toggle EQ"})
                        TextButton(onClick=actions.getValue("Pause / resume")) { Text(if(status.contains("Paused")) "Resume" else "Pause") }
                        TextButton(onClick=actions.getValue("Stop music")) { Text("Stop") }
                    }
                    StitchPrimaryNavBar(tab,{tab=it})
                }
            }
        }) { padding ->
            key(tab) {
                Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(22.dp),
                    verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text("DAZZ-IT    /    ${tab.label.uppercase()}",color=colors.primary,style=MaterialTheme.typography.labelLarge)
                    fun action(prefix:String)=actions.entries.first { it.key.startsWith(prefix) }
                    @Composable fun tile(prefix:String,title:String,subtitle:String) {
                        Surface(onClick=action(prefix).value,shape=RoundedCornerShape(16.dp),color=colors.surfaceContainer,
                            modifier=Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(18.dp)) {
                                Text(title,style=MaterialTheme.typography.titleMedium)
                                Text(subtitle,color=colors.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    when(tab) {
                        PrimaryNavTab.HOME -> {
                            Text("Listen",style=MaterialTheme.typography.headlineLarge)
                            tile("Saved queue","Saved queue","Edit the order or choose an output")
                            tile("Direct TP65","Direct USB","TP65 · select files · −36 dB ceiling")
                            tile("Android mixer","Android mixer","Select local audio files")
                            tile("Parametric","Equalizer","Graphic · Parametric · AutoEQ")
                            tile("Sound effects","Sound effects","Tube · Vinyl")
                            Text(history.trim().takeLast(420),style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                        }
                        PrimaryNavTab.LIBRARY -> {
                            Text("Your music",style=MaterialTheme.typography.headlineLarge)
                            tile("Music library","Browse library","Search by title, artist, album or filename")
                            tile("Index","Index music files","Choose documents to add or refresh")
                            tile("Saved queue","Saved queue","View, reorder and play")
                            tile("Add music","Add to queue","Select up to 32 tracks")
                        }
                        PrimaryNavTab.SETTINGS -> {
                            Text("Sound",style=MaterialTheme.typography.headlineLarge)
                            tile("Parametric","Equalizer","Graphic · Parametric · AutoEQ")
                            tile("Sound effects","Sound effects","Tube · Vinyl")
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text("A=432 Hz · 54/55 speed",Modifier.weight(1f))
                                Switch(checked=tuning,onCheckedChange={toggle()})
                            }
                            tile("Import EQ","Import EQ","APO-compatible parametric text")
                            tile("Local targets","AutoEQ targets","Import .txt or choose a saved curve")
                            tile("Import measurement","Import measurement","REW text or CSV")
                            tile("Credits","Credits & licenses","Software and measurement sources")
                            OutlinedButton(onClick={diagnostics=!diagnostics}) {Text("Diagnostics")}
                            if(diagnostics) {
                                actions.entries.dropWhile { !it.key.startsWith("Copy report") }.forEach { entry ->
                                    TextButton(onClick=entry.value){Text(entry.key)}
                                }
                                Text(history,style=MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
