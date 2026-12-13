package app.dazzit.player

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.input.pointer.pointerInput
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
    heroUri: android.net.Uri?,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 384.dp),
    ) {
        StitchTrackArtwork(heroUri,artworkContentDescription,Modifier.matchParentSize())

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
internal fun StitchShell(library:MusicLibrary,lyrics:Lyrics,initialUsb:Boolean,onUsb:(Boolean)->Unit,status:String,history:String,actions:Map<String,()->Unit>,tuning:Boolean,eqOn:Boolean,switchEq:(Boolean)->Unit,toggle:()->Unit) {
    val screenContext=androidx.compose.ui.platform.LocalContext.current
    val prefs=screenContext.getSharedPreferences("design",0)
    var layout by remember { mutableStateOf(DefaultLibraryStyle.entries.find { it.name==prefs.getString("orbit","") } ?: DefaultLibraryStyle.LEFT_ARC) }
    var useUsb by remember { mutableStateOf(initialUsb) }
    var tab by rememberSaveable { mutableStateOf(PrimaryNavTab.HOME) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var category by rememberSaveable { mutableIntStateOf(0) }
    val sections=listOf("Output","Sound","Library","Player","About")
    var showMiniEq by remember {mutableStateOf(prefs.getBoolean("miniEq",true))}
    var diagnostics by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    var songs by remember { mutableStateOf(emptyList<MusicLibrary.Song>()) }
    DisposableEffect(library) {
        fun reload()=library.loadSongs { songs=it }
        val handler=android.os.Handler(android.os.Looper.getMainLooper())
        val refresh=Runnable {reload()}
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,_->
            handler.removeCallbacks(refresh)
            handler.postDelayed(refresh,100)
        }
        library.observe(listener)
        reload()
        onDispose { handler.removeCallbacks(refresh);library.forget(listener) }
    }
    fun action(prefix:String)=actions.entries.first { it.key.startsWith(prefix) }.value
    val active=Playback.active!=null
    val paused=Playback.paused
    val tracks=listOfNotNull(Playback.uri)
    val current=remember(songs,tracks){songs.find {it.uri==tracks.singleOrNull()}}
    var info by remember {mutableStateOf(false)}
    val plays=androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("plays",0)
    var updated by remember {mutableIntStateOf(0)}
    DisposableEffect(plays) {
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,_-> updated++ }
        plays.registerOnSharedPreferenceChangeListener(listener)
        onDispose { plays.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val recent=remember(updated,songs) { songs.filter { plays.contains(it.uri.toString()) }.sortedByDescending { plays.getLong(it.uri.toString(),0) } }
    val ranked=remember(recent,updated) { recent.sortedByDescending { plays.getInt("count:"+it.uri,0) }.take(10) }
    val title=when(tracks.size) {
        0 -> "Dazz-It"
        1 -> current?.title ?: tracks.first().lastPathSegment?.substringAfterLast('/') ?: "Local audio"
        else -> "Queue · ${tracks.size} tracks"
    }
    LaunchedEffect(active) { if(!active) { expanded=false;info=false } }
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
                            StitchTrackArtwork(tracks.singleOrNull(),"Player",Modifier.size(46.dp).clip(RoundedCornerShape(6.dp)))
                            Column(Modifier.weight(1f).padding(horizontal=8.dp)) {
                                Text(title,maxLines=1,overflow=TextOverflow.Ellipsis)
                                Text(status,style=MonoSmStyle,color=colors.primary,maxLines=2)
                            }
                        }
                        if(showMiniEq) eq()
                        control()
                        if(active) IconButton(onClick=action("Stop music")) {Icon(Icons.Default.Close,"Stop")}
                    }
                    if(active) Timeline(true)
                    if(tab==PrimaryNavTab.SETTINGS) {
                        val icons=listOf(Icons.Default.PlayArrow,Icons.Default.Star,Icons.Default.List,Icons.Default.Home,Icons.Default.Info)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                            sections.forEachIndexed { i,label ->
                                IconButton(onClick={category=i}) {
                                    Icon(icons[i],label,tint=if(i==category) colors.primary else colors.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    StitchPrimaryNavBar(tab,{tab=it})
                }
            }
        }) { insets ->
            val body=Modifier.fillMaxSize().padding(insets)
            if(expanded) {
                BoxWithConstraints(body) {
                    val wide = maxWidth > maxHeight
                    val side = if(wide) maxHeight * .68f else minOf(maxWidth * .86f, maxHeight * .5f)
                    XmbSilkWaveBackdrop(Modifier.fillMaxSize())
                    var words by rememberSaveable { mutableStateOf(false) }
                    @Composable fun art() {
                        val track=Playback.uri
                        if(words && track!=null) {
                            key(track) { LyricPanel(lyrics,track,Modifier.size(side)) }
                            return
                        }
                        StitchTrackArtwork(tracks.singleOrNull(),title,Modifier.size(side)
                            .clip(RoundedCornerShape(22.dp)).pointerInput(Unit) {
                                var drag=0f
                                detectVerticalDragGestures(onDragStart={drag=0f},onDragEnd={
                                    if(drag>72.dp.toPx()) expanded=false
                                }) { _,dy -> drag+=dy }
                            })
                    }
                    @Composable fun transport() {
                        Text(title,style=MaterialTheme.typography.headlineMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                        Text(current?.detail ?: status,style=MonoSmStyle,color=colors.onSurfaceVariant,maxLines=2)
                        Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            TextButton(onClick={words=!words}) {Text(if(words) "Artwork" else "Lyrics")}
                            eq()
                            TextButton(onClick=action("Parametric")) {Text("Equalizer")}
                            TextButton(onClick=action("Sound effects")) {Text("Effects")}
                            TextButton(onClick=action("Saved queue")) {Text("Queue")}
                            if(current!=null) TextButton(onClick={library.actions(current)}) { Text("Track options") }
                        }
                        Timeline()
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.SpaceEvenly) {
                            IconButton(onClick={tab=PrimaryNavTab.HOME;expanded=false}) { Icon(Icons.Default.Home,"Home") }
                            IconButton(onClick={tab=PrimaryNavTab.LIBRARY;expanded=false}) { Icon(Icons.Default.List,"Library") }
                            IconButton(onClick={Playback.skip(-1)}) {Icon(Icons.Default.KeyboardArrowLeft,"Previous")}
                            Surface(shape=CircleShape,color=colors.primary,modifier=Modifier.size(64.dp)) {control()}
                            IconButton(enabled=Playback.canNext,onClick={Playback.skip(1)}) {Icon(Icons.Default.KeyboardArrowRight,"Next")}
                            IconButton(onClick=action("Stop music")) {Icon(Icons.Default.Close,"Stop")}
                        }
                    }
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp),
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                            IconButton(onClick={expanded=false}) { Icon(Icons.Default.KeyboardArrowDown,"Minimize") }
                            Text(status,Modifier.weight(1f),style=MonoSmStyle,color=colors.primary,textAlign=TextAlign.Center)
                            IconButton(onClick={info=true}) { Icon(Icons.Default.Info,"File info") }
                        }
                        if(wide) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(26.dp)) {
                            art()
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)) {transport()}
                        } else {
                            art()
                            transport()
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    if(info) AlertDialog(onDismissRequest={info=false},title={Text("File info")},
                        text={Text(listOfNotNull(current?.file ?: title,current?.detail,status).joinToString("\n\n"))},
                        confirmButton={TextButton(onClick={info=false}){Text("Done")}})
                }
            } else when(tab) {
                PrimaryNavTab.HOME -> Box(Modifier.fillMaxSize()) {
                    XmbSilkWaveBackdrop(Modifier.fillMaxSize())
                    LazyColumn(body,verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    item {
                        val featured=recent.take(3)
                        val pager=androidx.compose.foundation.pager.rememberPagerState { 1+featured.size }
                        androidx.compose.foundation.pager.HorizontalPager(state=pager) { page ->
                            val song=featured.getOrNull(page-1)
                            SeamlessHeroCard("Dazz-It",if(song==null) "Hi-Fi" else "Replay",song?.title ?: title,
                                song?.detail ?: if(active) status else "Local music · ${songs.size} tracks",
                                if(song!=null) "Play" else if(active) "Playing" else "Add music",Icons.Default.PlayArrow,"home_play",
                                { if(song!=null) library.playNow(song,featured) else if(active) expanded=true else action("Index")() },
                                "Library",null,"home_library",{tab=PrimaryNavTab.LIBRARY},song?.uri ?: current?.uri)
                        }
                        if(featured.isNotEmpty()) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center) {
                            repeat(featured.size+1) { i -> Box(Modifier.padding(4.dp).size(6.dp).background(
                                if(i==pager.currentPage) colors.primary else colors.outlineVariant,CircleShape)) }
                        }
                    }
                    if(songs.isNotEmpty()) item {
                        Text(if(recent.isEmpty()) "From your library" else "Recently Played",
                            Modifier.padding(horizontal=18.dp),style=MaterialTheme.typography.titleLarge)
                    }
                    item { androidx.compose.foundation.lazy.LazyRow(contentPadding=PaddingValues(horizontal=18.dp),horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                        items(recent.ifEmpty { songs }.take(20),key={it.uri.toString()}) { song ->
                            Column(Modifier.width(148.dp).clickable { library.playNow(song,recent.ifEmpty { songs }.take(20)) }) {
                                StitchTrackArtwork(song.uri,song.title,Modifier.size(148.dp).clip(RoundedCornerShape(12.dp)))
                                Text(song.title,maxLines=1,overflow=TextOverflow.Ellipsis)
                                Text(song.detail,maxLines=1,overflow=TextOverflow.Ellipsis,style=MonoSmStyle,color=colors.onSurfaceVariant)
                            }
                        }
                    } }
                    if(ranked.isNotEmpty()) item {
                        Text("Most Played",Modifier.padding(horizontal=18.dp),style=MaterialTheme.typography.titleLarge)
                    }
                    items(ranked.size) { i ->
                        val song=ranked[i]
                        Row(Modifier.fillMaxWidth().clickable { library.playNow(song,ranked) }.padding(horizontal=18.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            Text((i+1).toString(),style=MonoSmStyle,color=colors.primary)
                            StitchTrackArtwork(song.uri,song.title,Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)))
                            Column(Modifier.weight(1f)) {
                                Text(song.title,maxLines=1,overflow=TextOverflow.Ellipsis)
                                Text(song.detail,maxLines=1,overflow=TextOverflow.Ellipsis,style=MonoSmStyle)
                            }
                            Text("×"+plays.getInt("count:"+song.uri,0),style=MonoSmStyle)
                        }
                    }
                    item { SettingsNavRow(Icons.Default.Add,"Open Audio Files","Library",action("Index"),"home_files") }
                    item { SettingsNavRow(Icons.Default.List,"Saved queue","Edit & play",action("Saved queue"),"home_queue") }
                    }
                }
                PrimaryNavTab.LIBRARY -> Box(body) {
                    XmbVerticalGuideArcs(Modifier.fillMaxSize())
                    Column(Modifier.fillMaxSize().padding(horizontal=18.dp)) {
                        var searchOpen by rememberSaveable { mutableStateOf(search.isNotEmpty()) }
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
                            DefaultLibraryView(layout,filtered,index,{selected=it},{song ->
                                selected=filtered.indexOfFirst { it.primaryTrack.uri==song.uri }.coerceAtLeast(0)
                                library.playNow(song,filtered.map {it.primaryTrack})
                            },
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
                    Text(sections[category],style=MaterialTheme.typography.titleLarge,color=colors.primary)
                    when(category) {
                    0 -> {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Direct TP65")
                            Text("Uses DAC gain. Lower it first. Android volume may be bypassed.",style=MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked=useUsb,onCheckedChange={useUsb=it;onUsb(it)})
                    }
                    Text("Output status",style=MaterialTheme.typography.titleMedium)
                    Text(status,color=colors.primary,style=MonoSmStyle)
                    }
                    1 -> {
                    SettingsNavRow(Icons.Default.Settings,"Equalizer","Graphic / PEQ",action("Parametric"),"eq")
                    SettingsNavRow(Icons.Default.Star,"Sound effects","Tube · Vinyl",action("Sound effects"),"fx")
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("A=432 Hz · 54/55 speed",Modifier.weight(1f))
                        Switch(checked=tuning,onCheckedChange={toggle()})
                    }
                    SettingsNavRow(Icons.Default.Add,"Import EQ",".txt",action("Import EQ"),"peq_file")
                    SettingsNavRow(Icons.Default.List,"AutoEQ targets","Saved",action("Local targets"),"targets")
                    SettingsNavRow(Icons.Default.Add,"Import measurement","REW / CSV",action("Import measurement"),"measurement")
                    }
                    2 -> {
                        SettingsNavRow(Icons.Default.Add,"Add files","Library",action("Index"),"index")
                        SettingsNavRow(Icons.Default.List,"Saved queue","Edit",action("Saved queue"),"queue")
                        Text("Library layout",style=MaterialTheme.typography.titleMedium)
                        DefaultLibraryStyle.entries.forEach { option ->
                            Row(Modifier.fillMaxWidth().clickable {
                                layout=option
                                prefs.edit().putString("orbit",option.name).apply()
                            },verticalAlignment=Alignment.CenterVertically) {
                                RadioButton(selected=layout==option,onClick=null,modifier=Modifier.padding(12.dp))
                                Text(option.label)
                            }
                        }
                    }
                    3 -> {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text("Mini player EQ switch",Modifier.weight(1f))
                            Switch(checked=showMiniEq,onCheckedChange={
                                showMiniEq=it
                                prefs.edit().putBoolean("miniEq",it).apply()
                            })
                        }
                        SettingsNavRow(Icons.Default.List,"Clear listening history","",{
                            android.app.AlertDialog.Builder(screenContext).setTitle("Clear listening history?")
                                .setNegativeButton("Cancel",null).setPositiveButton("Clear") { _,_ ->
                                    plays.edit().clear().apply()
                                    updated++
                                }.show()
                        },"clear_history")
                    }
                    else -> {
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
    }
}

internal val coverRevision=mutableLongStateOf(0L)
private val covers = object: android.util.LruCache<String,android.graphics.Bitmap>(16*1024*1024) {
    override fun sizeOf(key:String, value:android.graphics.Bitmap) = value.allocationByteCount
}
private val artworkWorkers = kotlinx.coroutines.sync.Semaphore(2)

@Composable
internal fun StitchTrackArtwork(uri:android.net.Uri?, contentDescription:String?, modifier:Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val version=coverRevision.longValue
    val bitmap by produceState<android.graphics.Bitmap?>(null,uri,version) {
        value = null
        if(uri == null) return@produceState
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            artworkWorkers.withPermit {
                val key="$version:$uri"
                covers.get(key) ?: runCatching {
                    val local=TagEditor.art(context,uri)
                    val data=if(local.exists()) local.readBytes() else {
                    val reader = android.media.MediaMetadataRetriever()
                    try {
                        reader.setDataSource(context,uri)
                        reader.embeddedPicture
                    } finally { reader.release() } ?: return@runCatching null
                    }
                    val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true }
                    android.graphics.BitmapFactory.decodeByteArray(data,0,data.size,options)
                    while(maxOf(options.outWidth,options.outHeight)/options.inSampleSize > 800) options.inSampleSize *= 2
                    options.inJustDecodeBounds=false
                    android.graphics.BitmapFactory.decodeByteArray(data,0,data.size,options)?.also { covers.put(key,it) }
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


@Composable
private fun Timeline(compact:Boolean=false) {
    val pos=Playback.elapsed
    val total=Playback.duration
    val fraction=if(total>0) (pos.toFloat()/total).coerceIn(0f,1f) else 0f
    val progress=remember(Playback.active,Playback.index) { androidx.compose.animation.core.Animatable(fraction) }
    LaunchedEffect(fraction,Playback.paused,progress) {
        if(Playback.paused || kotlin.math.abs(fraction-progress.value)>.04f) progress.snapTo(fraction)
        else progress.animateTo(fraction,androidx.compose.animation.core.tween(200,easing=androidx.compose.animation.core.LinearEasing))
    }
    fun time(ms:Long)="%d:%02d".format(ms/60000,ms/1000%60)
    Column {
        var drag by remember(Playback.active,Playback.index,total){mutableStateOf<Float?>(null)}
        var released by remember(Playback.active,Playback.index,total){mutableStateOf<Float?>(null)}
        LaunchedEffect(pos,progress) { if(released!=null && kotlin.math.abs(fraction-released!!)>0.001f) released=null }
        if(!compact && total>0) Slider(value=drag ?: released ?: progress.value,onValueChange={drag=it},onValueChangeFinished={
            released=drag
            drag?.let { Playback.seek((it.toDouble()*total).toLong()) }
            drag=null
        }) else LinearProgressIndicator(progress={progress.value},modifier=Modifier.fillMaxWidth().height(if(compact) 2.dp else 5.dp))
        if(!compact) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text(time(drag?.let{(it*total).toLong()} ?: pos),style=MonoSmStyle)
            Text(if(total>0) time(total) else "—",style=MonoSmStyle)
        }
    }
}
