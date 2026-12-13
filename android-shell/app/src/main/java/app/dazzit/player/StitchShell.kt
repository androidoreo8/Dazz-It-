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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.sync.withPermit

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
private fun Cover(description:String,modifier:Modifier) {
    Image(androidx.compose.ui.res.painterResource(R.drawable.dac_cover),description,
        modifier,contentScale=androidx.compose.ui.layout.ContentScale.Crop)
}

@Composable
private fun SeamlessHeroCard(

    artworkContentDescription: String,
    watermark: String,
    title: String,
    subtitle: String,
    primaryLabel: String,
    primaryIcon: androidx.compose.ui.graphics.vector.ImageVector,
    primaryTag: String,
    onPrimaryClick: () -> Unit,
    secondaryLabel: String,
    secondaryIcon: androidx.compose.ui.graphics.vector.ImageVector?,
    secondaryTag: String,
    onSecondaryClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 384.dp),
    ) {
        Cover(artworkContentDescription,Modifier.matchParentSize())

        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.5f to MaterialTheme.colorScheme.surface.copy(alpha = 0.42f),
                        1.0f to MaterialTheme.colorScheme.surface,
                    ),
                ),
        )

        XmbVerticalGuideArcs(
            modifier = Modifier.matchParentSize(),

        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 120.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = watermark,
                fontFamily = SuseFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 86.sp,
                lineHeight = 88.sp,
                letterSpacing = (-3).sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f),
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(onClick = onPrimaryClick)
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                        .testTag(primaryTag),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = primaryLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Icon(
                        imageVector = primaryIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(onClick = onSecondaryClick)
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                        .testTag(secondaryTag),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (secondaryIcon != null) {
                        Icon(
                            imageVector = secondaryIcon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = secondaryLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun XmbVerticalGuideArcs(modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
    val secondary = MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f)
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val p1 = Path().apply {
            moveTo(w * 0.28f, -h * 0.02f)
            cubicTo(w * 0.63f, h * 0.27f, w * 0.63f, h * 0.72f, w * 0.28f, h * 1.02f)
        }
        val p2 = Path().apply {
            moveTo(w * 0.22f, -h * 0.02f)
            cubicTo(w * 0.56f, h * 0.27f, w * 0.56f, h * 0.72f, w * 0.22f, h * 1.02f)
        }
        drawPath(p1, primary, style = Stroke(width = 1.25.dp.toPx(), cap = StrokeCap.Round))
        drawPath(p2, secondary, style = Stroke(width = 0.75.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
private fun EmptyLibraryStage(onAddFiles: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Default.PlayArrow,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "No matching tracks",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Open FLAC, WAV or ALAC files from device storage.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Surface(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onAddFiles)
                .testTag("empty_library_add_button"),
            color = MaterialTheme.colorScheme.primary,
        ) {
            Text(
                text = "Open Audio Files",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    value: String,
    onClick: () -> Unit,
    tag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MonoSmStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Icon(
            imageVector = Icons.Default.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun StitchShell(library:MusicLibrary,initialUsb:Boolean,onUsb:(Boolean)->Unit,status:String,history:String,actions:Map<String,()->Unit>,tuning:Boolean,eqOn:Boolean,switchEq:(Boolean)->Unit,toggle:()->Unit) {
    val prefs=androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("design",0)
    var layout by remember { mutableStateOf(DefaultLibraryStyle.entries.find { it.name==prefs.getString("orbit","") } ?: DefaultLibraryStyle.LEFT_ARC) }
    var useUsb by remember { mutableStateOf(initialUsb) }
    var tab by rememberSaveable { mutableStateOf(PrimaryNavTab.HOME) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var diagnostics by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    var songs by remember { mutableStateOf(emptyList<MusicLibrary.Song>()) }
    DisposableEffect(library) {
        fun reload()=library.loadSongs { songs=it }
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,_->reload() }
        library.observe(listener)
        reload()
        onDispose { library.forget(listener) }
    }
    fun action(prefix:String)=actions.entries.first { it.key.startsWith(prefix) }.value
    val active=Playback.active!=null
    val paused=Playback.paused
    val tracks=Playback.tracks
    val title=when(tracks.size) {
        0 -> "Dazz-It"
        1 -> songs.find {it.uri==tracks.first()}?.title ?: tracks.first().lastPathSegment?.substringAfterLast('/') ?: "Local audio"
        else -> "Queue · ${tracks.size} tracks"
    }
    LaunchedEffect(active) { if(!active) expanded=false }
    BackHandler(expanded || tab!=PrimaryNavTab.HOME) {
        if(expanded) expanded=false else tab=PrimaryNavTab.HOME
    }
    DazzitTheme {
        val colors=MaterialTheme.colorScheme
        @Composable fun control() {
            IconButton(onClick=if(active) action("Pause / resume") else action("Saved queue")) {
                if(active && !paused) Text("Ⅱ",style=MaterialTheme.typography.titleLarge,modifier=Modifier.semantics { contentDescription="Pause" })
                else Icon(Icons.Default.PlayArrow,if(active) "Resume" else "Open queue")
            }
        }
        @Composable fun eq() {
            Text("EQ",style=MaterialTheme.typography.labelMedium)
            Switch(checked=eqOn,onCheckedChange=switchEq,modifier=Modifier.semantics {contentDescription="Toggle EQ"})
        }
        Scaffold(bottomBar={
            if(!expanded) Surface(tonalElevation=4.dp) {
                Column(Modifier.navigationBarsPadding().padding(horizontal=14.dp)) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(colors.surfaceContainer).padding(6.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).clickable { if(active) expanded=true else action("Saved queue")() },
                            verticalAlignment=Alignment.CenterVertically) {
                            StitchTrackArtwork(tracks.firstOrNull(),"Player",Modifier.size(46.dp).clip(RoundedCornerShape(6.dp)))
                            Column(Modifier.weight(1f).padding(horizontal=8.dp)) {
                                Text(title,maxLines=1,overflow=TextOverflow.Ellipsis)
                                Text(status,style=MonoSmStyle,color=colors.primary,maxLines=2)
                            }
                        }
                        eq()
                        control()
                        if(active) IconButton(onClick=action("Stop music")) {Icon(Icons.Default.Close,"Stop")}
                    }
                    StitchPrimaryNavBar(tab,{tab=it})
                }
            }
        }) { insets ->
            val body=Modifier.fillMaxSize().padding(insets)
            if(expanded) {
                Box(body) {
                    XmbVerticalGuideArcs(Modifier.fillMaxSize())
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(18.dp)) {
                        TextButton(onClick={expanded=false},modifier=Modifier.align(Alignment.Start)) {Text("⌄   Now playing")}
                        StitchTrackArtwork(tracks.firstOrNull(),"Dazz-It",Modifier.widthIn(max=440.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp)))
                        Text(title,style=MaterialTheme.typography.headlineMedium)
                        Text(status,color=colors.primary,style=MonoSmStyle)
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(18.dp)) {
                            control()
                            TextButton(onClick=action("Stop music")) {Text("Stop")}
                            eq()
                        }
                        SettingsNavRow(Icons.Default.Settings,"Equalizer","EQ",action("Parametric"),"player_eq")
                        SettingsNavRow(Icons.Default.Star,"Sound effects","Tube · Vinyl",action("Sound effects"),"player_fx")
                    }
                }
            } else when(tab) {
                PrimaryNavTab.HOME -> Box(Modifier.fillMaxSize()) {
                    XmbSilkWaveBackdrop(Modifier.fillMaxSize())
                    LazyColumn(body,verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    item {
                        SeamlessHeroCard("Dazz-It","Hi-Fi",title,if(active) status else "Local music · ${songs.size} indexed",
                            if(active) "Playing" else "Open files",Icons.Default.PlayArrow,"home_play",
                            { if(active) expanded=true else if(useUsb) action("Direct TP65")() else action("Android mixer")() },
                            "Library",null,"home_library",{tab=PrimaryNavTab.LIBRARY})
                    }
                    item { Column(Modifier.padding(horizontal=18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        if(songs.isNotEmpty()) Text("From your library",style=MaterialTheme.typography.titleLarge)
                    } }
                    item { androidx.compose.foundation.lazy.LazyRow(contentPadding=PaddingValues(horizontal=18.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        items(songs.take(20)) { song ->
                            Column(Modifier.width(126.dp).clickable { library.playNow(song) }) {
                                StitchTrackArtwork(song.uri,song.title,Modifier.size(126.dp).clip(RoundedCornerShape(12.dp)))
                                Text(song.title,maxLines=2,overflow=TextOverflow.Ellipsis)
                            }
                        }
                    } }
                    item { SettingsNavRow(Icons.Default.List,"Saved queue","Edit & play",action("Saved queue"),"home_queue") }
                    }
                }
                PrimaryNavTab.LIBRARY -> Box(body) {
                    XmbVerticalGuideArcs(Modifier.fillMaxSize())
                    Column(Modifier.fillMaxSize().padding(horizontal=18.dp)) {
                        var searchOpen by rememberSaveable { mutableStateOf(false) }
                        var menu by remember { mutableStateOf(false) }
                        var reversed by rememberSaveable { mutableStateOf(false) }
                        val filtered=remember(search,songs,reversed){
                            val rows=songs.filter { it.toString().contains(search,true)||it.file.contains(search,true) }
                                .sortedBy { it.title.lowercase() }.map(::LibraryBrowserItem)
                            if(reversed) rows.reversed() else rows
                        }
                        var selected by rememberSaveable(search) { mutableIntStateOf(0) }
                        val index=selected.coerceIn(0,filtered.lastIndex.coerceAtLeast(0))
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text("${filtered.size} Tracks",Modifier.weight(1f),style=MaterialTheme.typography.headlineMedium,maxLines=1)
                            IconButton(onClick={searchOpen=!searchOpen;if(!searchOpen) search=""}) { Icon(Icons.Default.Search,"Search") }
                            IconButton(onClick=action("Index")) { Icon(Icons.Default.Add,"Index music files") }
                            IconButton(onClick={menu=true}) { Icon(Icons.Default.List,"Library layout") }
                            DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                                DefaultLibraryStyle.entries.forEach { option ->
                                    DropdownMenuItem(text={Text(option.label)},onClick={
                                        layout=option
                                        prefs.edit().putString("orbit",option.name).apply()
                                        menu=false
                                    })
                                }
                            }
                        }
                        if(searchOpen) OutlinedTextField(search,{search=it},Modifier.fillMaxWidth(),label={Text("Search music")},singleLine=true)
                        if(filtered.isEmpty()) EmptyLibraryStage(action("Index"))
                        else {
                            DefaultLibraryView(layout,filtered,index,{selected=it},library::playNow,
                                {reversed=!reversed;selected=0},{},Modifier.fillMaxWidth().weight(1f))
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                TextButton(onClick=action("Saved queue")) {Text("Queue")}
                                Text(layout.label,Modifier.weight(1f),textAlign=TextAlign.Center,style=MonoSmStyle,color=colors.primary)
                                IconButton(onClick={library.actions(filtered[index].primaryTrack)}) {Icon(Icons.Default.MoreVert,"Track options")}
                            }
                        }
                    }
                }
                PrimaryNavTab.SETTINGS -> Column(body.verticalScroll(rememberScrollState()).padding(18.dp),
                    verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text("Settings",style=MaterialTheme.typography.headlineLarge)
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Direct TP65")
                            Text("Uses DAC gain. Lower it first. Android volume may be bypassed.",style=MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked=useUsb,onCheckedChange={useUsb=it;onUsb(it)})
                    }
                    Text("Output status",style=MaterialTheme.typography.titleMedium)
                    Text(status,color=colors.primary,style=MonoSmStyle)
                    SettingsNavRow(Icons.Default.Settings,"Equalizer","Graphic / PEQ",action("Parametric"),"eq")
                    SettingsNavRow(Icons.Default.Star,"Sound effects","Tube · Vinyl",action("Sound effects"),"fx")
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("A=432 Hz · 54/55 speed",Modifier.weight(1f))
                        Switch(checked=tuning,onCheckedChange={toggle()})
                    }
                    SettingsNavRow(Icons.Default.Add,"Import EQ",".txt",action("Import EQ"),"peq_file")
                    SettingsNavRow(Icons.Default.List,"AutoEQ targets","Saved",action("Local targets"),"targets")
                    SettingsNavRow(Icons.Default.Add,"Import measurement","REW / CSV",action("Import measurement"),"measurement")
                    SettingsNavRow(Icons.Default.Info,"Credits & licenses","",action("Credits"),"credits")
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

private val covers = object: android.util.LruCache<String,android.graphics.Bitmap>(16*1024*1024) {
    override fun sizeOf(key:String, value:android.graphics.Bitmap) = value.allocationByteCount
}
private val artworkWorkers = kotlinx.coroutines.sync.Semaphore(2)

@Composable
internal fun StitchTrackArtwork(uri:android.net.Uri?, contentDescription:String?, modifier:Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val bitmap by produceState<android.graphics.Bitmap?>(null,uri) {
        value = null
        if(uri == null) return@produceState
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            artworkWorkers.withPermit {
                covers.get(uri.toString()) ?: runCatching {
                    val reader = android.media.MediaMetadataRetriever()
                    val data = try {
                        reader.setDataSource(context,uri)
                        reader.embeddedPicture
                    } finally { reader.release() } ?: return@runCatching null
                    val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true }
                    android.graphics.BitmapFactory.decodeByteArray(data,0,data.size,options)
                    while(maxOf(options.outWidth,options.outHeight)/options.inSampleSize > 800) options.inSampleSize *= 2
                    options.inJustDecodeBounds=false
                    android.graphics.BitmapFactory.decodeByteArray(data,0,data.size,options)?.also { covers.put(uri.toString(),it) }
                }.getOrNull()
            }
        }
    }
    val picture = bitmap
    if(picture == null) Cover(contentDescription.orEmpty(),modifier)
    else Image(picture.asImageBitmap(),contentDescription,modifier,contentScale=androidx.compose.ui.layout.ContentScale.Crop)
}

@Composable
fun XmbSilkWaveBackdrop(
    modifier: Modifier = Modifier,
    alpha: Float = 0.24f,
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val outline = MaterialTheme.colorScheme.outlineVariant

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        fun wavePath(yOffset: Float, amp: Float): Path = Path().apply {
            moveTo(-w * 0.05f, h * yOffset)
            cubicTo(
                w * 0.22f, h * (yOffset - amp),
                w * 0.48f, h * (yOffset + amp * 1.1f),
                w * 0.72f, h * (yOffset - amp * 0.35f),
            )
            cubicTo(
                w * 0.86f, h * (yOffset - amp * 0.9f),
                w * 0.95f, h * (yOffset - amp * 0.2f),
                w * 1.05f, h * (yOffset - amp * 0.45f),
            )
        }

        drawPath(
            path = wavePath(0.46f, 0.16f),
            color = primary.copy(alpha = alpha),
            style = Stroke(width = 3.2f, cap = StrokeCap.Round),
        )
        drawPath(
            path = wavePath(0.55f, 0.13f),
            color = secondary.copy(alpha = alpha * 0.75f),
            style = Stroke(width = 2.0f, cap = StrokeCap.Round),
        )
        drawPath(
            path = wavePath(0.64f, 0.10f),
            color = outline.copy(alpha = alpha * 0.65f),
            style = Stroke(width = 1.5f, cap = StrokeCap.Round),
        )
    }
}

