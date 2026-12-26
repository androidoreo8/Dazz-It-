package app.dazzit.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.data.ArtistStatSummary
import app.dazzit.player.data.DazzWazzItSummary
import app.dazzit.player.data.TrackStatSummary
import app.dazzit.player.data.formatWrappedDuration
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.higSmoothSpring
import app.dazzit.player.ui.hig.higSnappySpring
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.InterFontFamily
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.contrastingInk
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Full-size personal listening recap chapter — Top Artists ("The Bill" gig-poster lineup).
 * Header, story progress bars, and footer navigation are hosted outside this composable.
 */
@Composable
internal fun RecapArtists(
    summary: DazzWazzItSummary,
    queue: List<LibraryTrack>,
) {
    val adaptive = LocalDazzitAdaptive.current
    val colors = rememberHigColors()
    val scheme = MaterialTheme.colorScheme
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val animate = motion.enabled && !deepPerf

    val heroReveal = remember(animate) { Animatable(if (animate) 0f else 1f) }
    val castReveal = remember(animate) { Animatable(if (animate) 0f else 1f) }
    val heroSpring = higSmoothSpring<Float>()
    val castSpring = higSnappySpring<Float>()

    LaunchedEffect(animate, summary.topArtists.firstOrNull()?.artist) {
        if (!animate) {
            heroReveal.snapTo(1f)
            castReveal.snapTo(1f)
            return@LaunchedEffect
        }
        heroReveal.snapTo(0f)
        castReveal.snapTo(0f)
        launch { heroReveal.animateTo(1f, heroSpring) }
        delay(80L)
        castReveal.animateTo(1f, castSpring)
    }

    val artists = summary.topArtists
    val headliner = artists.firstOrNull()
    val supporting = artists.drop(1)
    val useDurationWeight = artists.any { it.listenMs > 0L }
    val maxWeight = artists.maxOfOrNull {
        (if (useDurationWeight) it.listenMs else it.plays.toLong()).coerceAtLeast(1L)
    } ?: 1L

    val matchedByArtist = remember(artists, queue) {
        artists.associate { entry ->
            entry.artist to matchArtistTrack(entry.artist, queue)
        }
    }

    val horizontalPad = if (adaptive.isTinyScreen) HigSpacing.x1 + HigSpacing.half else adaptive.horizontalPadding
    val verticalPad = if (adaptive.isTinyScreen) HigSpacing.x1 else HigSpacing.x2

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = horizontalPad, vertical = verticalPad)
            .testTag("recap_artists_chapter"),
        verticalArrangement = Arrangement.spacedBy(if (adaptive.isTinyScreen) HigSpacing.x2 else HigSpacing.x3),
    ) {
        // Poster masthead
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
            ) {
                Text(
                    text = "TOP ARTISTS",
                    style = MonoSmStyle,
                    color = scheme.primary,
                )
                Text(
                    text = if (headliner != null) "Your headliner" else "Your lineup",
                    style = (if (adaptive.isTinyScreen) HigType.title2 else HigType.title1).copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.8).sp,
                    ),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (summary.uniqueArtistsCount > 0) {
                Text(
                    text = "${summary.uniqueArtistsCount} ${if (summary.uniqueArtistsCount == 1) "ACT" else "ACTS"}",
                    style = MonoSmStyle,
                    color = contrastingInk(scheme.tertiary),
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(scheme.tertiary)
                        .padding(horizontal = HigSpacing.x1 + HigSpacing.half, vertical = HigSpacing.half),
                )
            }
        }

        if (headliner == null) {
            RecapEmptyPoster(
                eyebrow = "STAGE OPEN",
                headline = "No artists ranked yet",
                note = "Play a few songs and your poster bill builds itself.",
                accent = scheme.primary,
                secondaryAccent = scheme.tertiary,
            )
        } else {
            // #1 Headliner gig-poster slab
            ArtistHeadlinerPoster(
                artist = headliner,
                matchedTrack = matchedByArtist[headliner.artist],
                isTinyScreen = adaptive.isTinyScreen,
                primary = scheme.primary,
                tertiary = scheme.tertiary,
                surfaceBase = colors.secondaryGroupedBackground,
                isDark = colors.isDark,
                reveal = { heroReveal.value },
            )

            // Supporting cast festival bill
            if (supporting.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val p = castReveal.value.coerceIn(0f, 1f)
                            alpha = p
                            translationY = (1f - p) * 20f
                        },
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = HigSpacing.x1),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "SUPPORTING BILL",
                            style = MonoSmStyle,
                            color = scheme.onSurfaceVariant,
                        )
                        Text(
                            text = if (useDurationWeight) "BY TIME" else "BY PLAYS",
                            style = MonoSmStyle,
                            color = scheme.onSurfaceVariant.copy(alpha = 0.72f),
                        )
                    }
                    HorizontalDivider(
                        thickness = higHairline(),
                        color = colors.separator.copy(alpha = 0.55f),
                    )
                    supporting.forEachIndexed { index, entry ->
                        val rank = index + 2
                        val weightValue = (if (useDurationWeight) entry.listenMs else entry.plays.toLong())
                            .coerceAtLeast(0L)
                        val share = (weightValue.toFloat() / maxWeight.toFloat()).coerceIn(0.06f, 1f)
                        val barColor = when (rank) {
                            2 -> scheme.tertiary
                            3 -> scheme.primary
                            else -> scheme.primary.copy(alpha = 0.68f)
                        }
                        SupportingArtistBillRow(
                            rank = rank,
                            artist = entry,
                            matchedTrack = matchedByArtist[entry.artist],
                            share = share,
                            barColor = barColor,
                            trackBg = scheme.outlineVariant.copy(alpha = if (colors.isDark) 0.28f else 0.42f),
                            isTinyScreen = adaptive.isTinyScreen,
                        )
                        if (index < supporting.lastIndex) {
                            HorizontalDivider(
                                thickness = higHairline(),
                                color = colors.separator.copy(alpha = 0.35f),
                            )
                        }
                    }
                }
            }

            // Concise honest stamp
            RecapPosterStamp(
                text = buildArtistStamp(summary),
                primary = scheme.primary,
                tertiary = scheme.tertiary,
            )
        }

        Spacer(modifier = Modifier.height(HigSpacing.x1))
    }
}

/**
 * Full-size personal listening recap chapter — Top Tracks ("On Repeat" vinyl single sleeve).
 * Playable matched songs invoke [onSelectTrack] only on explicit tap (never autoplays).
 * Header, story progress bars, and footer navigation are hosted outside this composable.
 */
@Composable
internal fun RecapTracks(
    summary: DazzWazzItSummary,
    queue: List<LibraryTrack>,
    onSelectTrack: (LibraryTrack) -> Unit,
) {
    val adaptive = LocalDazzitAdaptive.current
    val colors = rememberHigColors()
    val scheme = MaterialTheme.colorScheme
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val animate = motion.enabled && !deepPerf

    val sleeveReveal = remember(animate) { Animatable(if (animate) 0f else 1f) }
    val listReveal = remember(animate) { Animatable(if (animate) 0f else 1f) }
    val sleeveSpring = higSmoothSpring<Float>()
    val listSpring = higSnappySpring<Float>()

    LaunchedEffect(animate, summary.topTracks.firstOrNull()?.id) {
        if (!animate) {
            sleeveReveal.snapTo(1f)
            listReveal.snapTo(1f)
            return@LaunchedEffect
        }
        sleeveReveal.snapTo(0f)
        listReveal.snapTo(0f)
        launch { sleeveReveal.animateTo(1f, sleeveSpring) }
        delay(90L)
        listReveal.animateTo(1f, listSpring)
    }

    val tracks = summary.topTracks
    val lead = tracks.firstOrNull()
    val bSides = tracks.drop(1)

    val matchedById = remember(tracks, queue) {
        tracks.associate { stat ->
            stat.id to matchTrackInQueue(stat, queue)
        }
    }

    val horizontalPad = if (adaptive.isTinyScreen) HigSpacing.x1 + HigSpacing.half else adaptive.horizontalPadding
    val verticalPad = if (adaptive.isTinyScreen) HigSpacing.x1 else HigSpacing.x2

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = horizontalPad, vertical = verticalPad)
            .testTag("recap_tracks_chapter"),
        verticalArrangement = Arrangement.spacedBy(if (adaptive.isTinyScreen) HigSpacing.x2 else HigSpacing.x3),
    ) {
        // Masthead
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "TOP TRACKS",
                    style = MonoSmStyle,
                    color = scheme.tertiary,
                )
                if (summary.uniqueTracksCount > 0) {
                    Text(
                        text = "${summary.uniqueTracksCount} ${if (summary.uniqueTracksCount == 1) "CUT" else "CUTS"}",
                        style = MonoSmStyle,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = if (lead != null) "Most replayed" else "Side A awaits",
                style = (if (adaptive.isTinyScreen) HigType.title2 else HigType.title1).copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.8).sp,
                ),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val topAlbum = summary.topAlbum?.takeIf { it.isNotBlank() }
            if (topAlbum != null) {
                Text(
                    text = "From your top record · $topAlbum",
                    style = HigType.footnote,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (lead == null) {
            RecapEmptyPoster(
                eyebrow = "NEEDLE UP",
                headline = "No tracks ranked yet",
                note = "Spin a few songs and your top record appears here.",
                accent = scheme.tertiary,
                secondaryAccent = scheme.primary,
            )
        } else {
            val leadMatch = matchedById[lead.id]
            LeadTrackVinylHero(
                stat = lead,
                matchedTrack = leadMatch,
                isTinyScreen = adaptive.isTinyScreen,
                primary = scheme.primary,
                tertiary = scheme.tertiary,
                surfaceCard = colors.secondaryGroupedBackground,
                isDark = colors.isDark,
                reveal = { sleeveReveal.value },
                onPlay = leadMatch?.let { track -> { onSelectTrack(track) } },
            )

            // B-Side pressing tracklist
            if (bSides.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val p = listReveal.value.coerceIn(0f, 1f)
                            alpha = p
                            translationY = (1f - p) * 20f
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = HigSpacing.x1),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "B-SIDE ROTATION",
                            style = MonoSmStyle,
                            color = scheme.onSurfaceVariant,
                        )
                        Text(
                            text = "TAP TO PLAY",
                            style = MonoSmStyle,
                            color = scheme.primary,
                        )
                    }
                    HorizontalDivider(
                        thickness = higHairline(),
                        color = colors.separator.copy(alpha = 0.55f),
                    )
                    bSides.forEachIndexed { index, stat ->
                        val matched = matchedById[stat.id]
                        TrackPressingRow(
                            rank = index + 2,
                            stat = stat,
                            matchedTrack = matched,
                            primary = scheme.primary,
                            tertiary = scheme.tertiary,
                            isTinyScreen = adaptive.isTinyScreen,
                            onSelect = matched?.let { track -> { onSelectTrack(track) } },
                        )
                        if (index < bSides.lastIndex) {
                            HorizontalDivider(
                                thickness = higHairline(),
                                color = colors.separator.copy(alpha = 0.35f),
                            )
                        }
                    }
                }
            }

            if (summary.losslessPercent > 0 || (summary.peakFormatLabel.isNotBlank() && summary.peakFormatLabel != "—")) {
                val parts = buildList {
                    if (summary.losslessPercent > 0) add("${summary.losslessPercent}% lossless")
                    if (summary.peakFormatLabel.isNotBlank() && summary.peakFormatLabel != "—") {
                        add(summary.peakFormatLabel)
                    }
                }
                RecapPosterStamp(
                    text = parts.joinToString(" · "),
                    primary = scheme.tertiary,
                    tertiary = scheme.primary,
                )
            }
        }

        Spacer(modifier = Modifier.height(HigSpacing.x1))
    }
}

@Composable
private fun ArtistHeadlinerPoster(
    artist: ArtistStatSummary,
    matchedTrack: LibraryTrack?,
    isTinyScreen: Boolean,
    primary: Color,
    tertiary: Color,
    surfaceBase: Color,
    isDark: Boolean,
    reveal: () -> Float,
) {
    val shape = ContinuousRoundedShape(HigRadius.sheet)
    // Solid poster slab anchored in theme primary with luminance-safe second stop for contrastingInk.
    val slabTop = if (isDark) lerp(primary, surfaceBase, 0.06f) else primary
    val ink = contrastingInk(slabTop)
    val slabBottom = if (ink == Color.Black) {
        lerp(slabTop, tertiary, 0.24f)
    } else {
        lerp(slabTop, Color.Black, 0.16f)
    }
    val mutedInk = ink.copy(alpha = 0.78f)
    val discAccent = ink.copy(alpha = 0.18f)
    val badgeInk = contrastingInk(tertiary)
    val avatarSize = if (isTinyScreen) 64.dp else 88.dp

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val p = reveal().coerceIn(0f, 1f)
                alpha = p
                val scale = 0.96f + 0.04f * p
                scaleX = scale
                scaleY = scale
                translationY = (1f - p) * 22f
            }
            .clip(shape)
            .background(Brush.linearGradient(listOf(slabTop, slabBottom)))
            .border(higHairline(), ink.copy(alpha = 0.14f), shape),
    ) {
        val discSize = minOf(maxWidth * 0.62f, if (isTinyScreen) 172.dp else 230.dp)

        // Concentric vinyl groove graphic bleeding off top-right poster corner
        VinylGrooveDisc(
            modifier = Modifier
                .size(discSize)
                .align(Alignment.TopEnd)
                .offset(x = discSize * 0.28f, y = -discSize * 0.22f)
                .graphicsLayer {
                    val p = reveal().coerceIn(0f, 1f)
                    rotationZ = (1f - p) * -18f
                },
            discColor = Color.Transparent,
            grooveColor = discAccent,
            accentRingColor = tertiary.copy(alpha = 0.45f),
            labelColor = tertiary.copy(alpha = 0.35f),
            spindleColor = slabTop,
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (isTinyScreen) HigSpacing.x2 else HigSpacing.x3),
            verticalArrangement = Arrangement.spacedBy(if (isTinyScreen) HigSpacing.x1 + HigSpacing.half else HigSpacing.x2),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(tertiary)
                        .padding(horizontal = HigSpacing.x1 + HigSpacing.half, vertical = HigSpacing.half),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(HigSpacing.half),
                ) {
                    Text(
                        text = "NO. 01",
                        style = MonoSmStyle.copy(fontWeight = FontWeight.Bold),
                        color = badgeInk,
                    )
                    Text(
                        text = "HEADLINER",
                        style = MonoSmStyle,
                        color = badgeInk.copy(alpha = 0.85f),
                    )
                }

                // Giant translucent rank numeral
                Text(
                    text = "01",
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = if (isTinyScreen) 34.sp else 46.sp,
                    lineHeight = if (isTinyScreen) 34.sp else 46.sp,
                    letterSpacing = (-2).sp,
                    color = ink.copy(alpha = 0.22f),
                )
            }

            // Circular artist portrait beside bold poster name
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RecapArtworkBadge(
                    track = matchedTrack,
                    label = artist.artist,
                    size = avatarSize,
                    shape = CircleShape,
                    fallbackBg = lerp(slabBottom, Color.Black, 0.25f),
                    fallbackAccent = tertiary,
                    borderColor = ink.copy(alpha = 0.28f),
                    isArtist = true,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
                ) {
                    Text(
                        text = artist.artist,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = if (isTinyScreen) 24.sp else 32.sp,
                        lineHeight = if (isTinyScreen) 27.sp else 35.sp,
                        letterSpacing = (-1.1).sp,
                        color = ink,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Your top artist",
                        style = HigType.footnote,
                        color = mutedInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Poster divider + honest stats row
            HorizontalDivider(thickness = higHairline(), color = ink.copy(alpha = 0.22f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x2),
                verticalAlignment = Alignment.Bottom,
            ) {
                if (artist.listenMs > 0L) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = formatWrappedDuration(artist.listenMs),
                            style = (if (isTinyScreen) HigType.headline else HigType.title2).copy(
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-0.5).sp,
                            ),
                            color = ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "LISTENED",
                            style = MonoSmStyle,
                            color = mutedInk,
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${artist.plays}",
                        style = (if (isTinyScreen) HigType.headline else HigType.title2).copy(
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.5).sp,
                        ),
                        color = ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (artist.plays == 1) "PLAY" else "PLAYS",
                        style = MonoSmStyle,
                        color = mutedInk,
                    )
                }
            }
        }
    }
}

@Composable
private fun SupportingArtistBillRow(
    rank: Int,
    artist: ArtistStatSummary,
    matchedTrack: LibraryTrack?,
    share: Float,
    barColor: Color,
    trackBg: Color,
    isTinyScreen: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    val avatarSize = if (isTinyScreen) 36.dp else 44.dp
    val meta = buildString {
        if (artist.listenMs > 0L) {
            append(formatWrappedDuration(artist.listenMs))
            append(" · ")
        }
        append("${artist.plays} ${if (artist.plays == 1) "play" else "plays"}")
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = HigSpacing.x1 + HigSpacing.half),
        verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1 + HigSpacing.half),
        ) {
            Text(
                text = rank.toString().padStart(2, '0'),
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontSize = if (isTinyScreen) 18.sp else 22.sp,
                lineHeight = if (isTinyScreen) 20.sp else 24.sp,
                letterSpacing = (-0.8).sp,
                color = barColor,
                modifier = Modifier.width(if (isTinyScreen) 28.dp else 34.dp),
            )
            RecapArtworkBadge(
                track = matchedTrack,
                label = artist.artist,
                size = avatarSize,
                shape = CircleShape,
                fallbackBg = scheme.surfaceContainerHigh,
                fallbackAccent = barColor,
                borderColor = scheme.outlineVariant.copy(alpha = 0.4f),
                isArtist = true,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = artist.artist,
                    style = (if (isTinyScreen) HigType.subheadline else HigType.headline).copy(
                        fontWeight = FontWeight.Bold,
                    ),
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = meta,
                    style = MonoSmStyle,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Proportional listening share rail
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isTinyScreen) 4.dp else 5.dp)
                .clip(CircleShape)
                .background(trackBg),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(share)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(barColor),
            )
        }
    }
}

@Composable
private fun LeadTrackVinylHero(
    stat: TrackStatSummary,
    matchedTrack: LibraryTrack?,
    isTinyScreen: Boolean,
    primary: Color,
    tertiary: Color,
    surfaceCard: Color,
    isDark: Boolean,
    reveal: () -> Float,
    onPlay: (() -> Unit)?,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = ContinuousRoundedShape(HigRadius.sheet)
    val cardTop = if (isDark) lerp(surfaceCard, tertiary, 0.14f) else lerp(surfaceCard, tertiary, 0.10f)
    val cardBottom = if (isDark) lerp(surfaceCard, primary, 0.10f) else lerp(surfaceCard, primary, 0.08f)
    val vinylBody = if (isDark) Color(0xFF101114) else Color(0xFF191A1F)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val p = reveal().coerceIn(0f, 1f)
                alpha = p
                val scale = 0.96f + 0.04f * p
                scaleX = scale
                scaleY = scale
                translationY = (1f - p) * 24f
            }
            .clip(shape)
            .background(Brush.verticalGradient(listOf(cardTop, cardBottom)))
            .border(higHairline(), tertiary.copy(alpha = 0.35f), shape)
            .padding(if (isTinyScreen) HigSpacing.x2 else HigSpacing.x3),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x2),
        ) {
            // Top stamp row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(tertiary)
                        .padding(horizontal = HigSpacing.x1 + HigSpacing.half, vertical = HigSpacing.half),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "SIDE A · #1",
                        style = MonoSmStyle.copy(fontWeight = FontWeight.Bold),
                        color = contrastingInk(tertiary),
                    )
                }
                if (stat.codecName.isNotBlank()) {
                    Text(
                        text = stat.codecName.uppercase(),
                        style = MonoSmStyle,
                        color = primary,
                    )
                }
            }

            // Album sleeve with half-emerged grooved vinyl disc
            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                val sleeveSize = minOf(
                    maxWidth * 0.62f,
                    if (isTinyScreen) 128.dp else 184.dp,
                )
                val discOverhang = sleeveSize * 0.42f
                val groupWidth = sleeveSize + discOverhang

                Box(
                    modifier = Modifier
                        .width(groupWidth)
                        .height(sleeveSize),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    // Sliding grooved vinyl record behind the sleeve (compositor-only, zero relayout)
                    VinylGrooveDisc(
                        modifier = Modifier
                            .size(sleeveSize * 0.94f)
                            .align(Alignment.CenterEnd)
                            .graphicsLayer {
                                val p = reveal().coerceIn(0f, 1f)
                                translationX = -(1f - p) * discOverhang.toPx() * 0.55f
                                rotationZ = p * 36f
                            },
                        discColor = vinylBody,
                        grooveColor = Color.White.copy(alpha = 0.14f),
                        accentRingColor = primary.copy(alpha = 0.52f),
                        labelColor = tertiary,
                        spindleColor = vinylBody,
                    )

                    // Front square sleeve with real artwork (or vinyl fallback)
                    RecapArtworkBadge(
                        track = matchedTrack,
                        label = stat.title,
                        size = sleeveSize,
                        shape = ContinuousRoundedShape(HigRadius.group),
                        fallbackBg = lerp(surfaceCard, primary, 0.25f),
                        fallbackAccent = tertiary,
                        borderColor = scheme.onSurface.copy(alpha = 0.18f),
                        isArtist = false,
                    )
                }
            }

            // Oversized track title & artist
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
            ) {
                Text(
                    text = stat.title,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = if (isTinyScreen) 22.sp else 28.sp,
                    lineHeight = if (isTinyScreen) 25.sp else 31.sp,
                    letterSpacing = (-0.9).sp,
                    color = scheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stat.artist.ifBlank { "Unknown Artist" },
                    style = HigType.callout.copy(fontWeight = FontWeight.SemiBold),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Stats + single clear play CTA
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val primaryStat = if (stat.listenMs > 0L) {
                        formatWrappedDuration(stat.listenMs)
                    } else {
                        "${stat.plays} ${if (stat.plays == 1) "spin" else "spins"}"
                    }
                    Text(
                        text = primaryStat,
                        style = HigType.headline.copy(fontWeight = FontWeight.ExtraBold),
                        color = primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val secondaryStat = if (stat.listenMs > 0L) {
                        "${stat.plays} ${if (stat.plays == 1) "play" else "plays"}"
                    } else {
                        "ON REPEAT"
                    }
                    Text(
                        text = secondaryStat.uppercase(),
                        style = MonoSmStyle,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(modifier = Modifier.width(HigSpacing.x1))

                if (onPlay != null) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = HigSpacing.minTouch)
                            .clip(CircleShape)
                            .background(primary)
                            .higPressable(
                                onClick = onPlay,
                                role = Role.Button,
                            )
                            .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1)
                            .testTag("recap_tracks_play_hero"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(HigSpacing.half),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = "Play ${stat.title}",
                            tint = contrastingInk(primary),
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Play #1",
                            style = HigType.subheadline.copy(fontWeight = FontWeight.Bold),
                            color = contrastingInk(primary),
                            maxLines = 1,
                        )
                    }
                } else {
                    Text(
                        text = "NOT IN QUEUE",
                        style = MonoSmStyle,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(CircleShape)
                            .border(higHairline(), scheme.outlineVariant.copy(alpha = 0.6f), CircleShape)
                            .padding(horizontal = HigSpacing.x1 + HigSpacing.half, vertical = HigSpacing.x1),
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackPressingRow(
    rank: Int,
    stat: TrackStatSummary,
    matchedTrack: LibraryTrack?,
    primary: Color,
    tertiary: Color,
    isTinyScreen: Boolean,
    onSelect: (() -> Unit)?,
) {
    val scheme = MaterialTheme.colorScheme
    val artSize = if (isTinyScreen) 40.dp else 48.dp
    val meta = buildString {
        append(stat.artist.ifBlank { "Unknown Artist" })
        if (stat.listenMs > 0L) {
            append(" · ")
            append(formatWrappedDuration(stat.listenMs))
        }
        append(" · ")
        append("${stat.plays}×")
    }

    val baseModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = HigSpacing.minTouch + HigSpacing.x1)
    val interactiveModifier = if (onSelect != null) {
        baseModifier
            .higPressable(onClick = onSelect, role = Role.Button)
            .testTag("recap_track_row_$rank")
    } else {
        baseModifier
    }

    Row(
        modifier = interactiveModifier.padding(vertical = HigSpacing.x1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1 + HigSpacing.half),
    ) {
        Text(
            text = rank.toString().padStart(2, '0'),
            style = MonoMdStyle.copy(fontWeight = FontWeight.Bold),
            color = if (rank == 2) tertiary else primary,
            modifier = Modifier.width(24.dp),
        )
        RecapArtworkBadge(
            track = matchedTrack,
            label = stat.title,
            size = artSize,
            shape = ContinuousRoundedShape(HigRadius.control),
            fallbackBg = scheme.surfaceContainerHigh,
            fallbackAccent = if (rank == 2) tertiary else primary,
            borderColor = scheme.outlineVariant.copy(alpha = 0.35f),
            isArtist = false,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stat.title,
                style = (if (isTinyScreen) HigType.subheadline else HigType.headline).copy(
                    fontWeight = FontWeight.SemiBold,
                ),
                color = if (matchedTrack != null) scheme.onSurface else scheme.onSurface.copy(alpha = 0.72f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = meta,
                style = MonoSmStyle,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onSelect != null) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Play ${stat.title}",
                    tint = primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun RecapArtworkBadge(
    track: LibraryTrack?,
    label: String,
    size: Dp,
    shape: Shape,
    fallbackBg: Color,
    fallbackAccent: Color,
    borderColor: Color,
    isArtist: Boolean,
    modifier: Modifier = Modifier,
) {
    val hasSource = track != null && (track.uri != null || track.coverUrl.isNotBlank())
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(fallbackBg)
            .border(higHairline(), borderColor, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (hasSource) {
            StitchTrackArtwork(
                uri = track?.uri,
                coverUrl = track?.coverUrl.orEmpty(),
                contentDescription = "$label artwork",
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            val initial = label.trim().firstOrNull()?.uppercaseChar()?.toString()
            if (isArtist && initial != null) {
                Text(
                    text = initial,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = (size.value * 0.42f).sp,
                    color = fallbackAccent,
                )
            } else {
                Icon(
                    imageVector = if (isArtist) Icons.Outlined.MusicNote else Icons.Outlined.Album,
                    contentDescription = null,
                    tint = fallbackAccent,
                    modifier = Modifier.size(size * 0.48f),
                )
            }
        }
    }
}

@Composable
private fun VinylGrooveDisc(
    modifier: Modifier = Modifier,
    discColor: Color,
    grooveColor: Color,
    accentRingColor: Color,
    labelColor: Color,
    spindleColor: Color,
) {
    Canvas(modifier = modifier) {
        val radius = minOf(size.width, size.height) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)

        if (discColor.alpha > 0f) {
            drawCircle(color = discColor, radius = radius, center = center)
        }

        // Subtle outer rim highlight
        drawCircle(
            color = grooveColor,
            radius = radius - 1.5f,
            center = center,
            style = Stroke(width = 1.5f),
        )

        // Concentric pressing grooves
        val grooveRatios = floatArrayOf(0.90f, 0.82f, 0.74f, 0.66f, 0.58f, 0.50f)
        for (ratio in grooveRatios) {
            drawCircle(
                color = grooveColor,
                radius = radius * ratio,
                center = center,
                style = Stroke(width = 1f),
            )
        }

        // Two diagonal vinyl sheen arcs in the theme accent color
        val arcRadius = radius * 0.78f
        val arcTopLeft = Offset(center.x - arcRadius, center.y - arcRadius)
        val arcSize = Size(arcRadius * 2f, arcRadius * 2f)
        drawArc(
            color = accentRingColor,
            startAngle = -50f,
            sweepAngle = 42f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = 2.5f, cap = StrokeCap.Round),
        )
        drawArc(
            color = accentRingColor,
            startAngle = 130f,
            sweepAngle = 42f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = 2.5f, cap = StrokeCap.Round),
        )

        // Center record label & spindle hole
        drawCircle(color = labelColor, radius = radius * 0.34f, center = center)
        drawCircle(color = spindleColor, radius = radius * 0.09f, center = center)
    }
}

@Composable
private fun RecapEmptyPoster(
    eyebrow: String,
    headline: String,
    note: String,
    accent: Color,
    secondaryAccent: Color,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = ContinuousRoundedShape(HigRadius.sheet)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(scheme.surfaceContainerLow)
            .border(higHairline(), accent.copy(alpha = 0.3f), shape)
            .padding(HigSpacing.x3),
    ) {
        VinylGrooveDisc(
            modifier = Modifier
                .size(132.dp)
                .align(Alignment.CenterEnd)
                .offset(x = 44.dp),
            discColor = Color.Transparent,
            grooveColor = accent.copy(alpha = 0.16f),
            accentRingColor = secondaryAccent.copy(alpha = 0.28f),
            labelColor = accent.copy(alpha = 0.2f),
            spindleColor = scheme.surfaceContainerLow,
        )
        Column(
            modifier = Modifier.fillMaxWidth(0.84f),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            Text(text = eyebrow, style = MonoSmStyle, color = accent)
            Text(
                text = headline,
                style = HigType.title2.copy(fontWeight = FontWeight.ExtraBold),
                color = scheme.onSurface,
            )
            Text(
                text = note,
                style = HigType.body,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RecapPosterStamp(
    text: String,
    primary: Color,
    tertiary: Color,
) {
    if (text.isBlank()) return
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(tertiary),
        )
        Text(
            text = text.uppercase(),
            style = MonoSmStyle,
            color = primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun buildArtistStamp(summary: DazzWazzItSummary): String = buildList {
    if (summary.activeDaysCount > 0) {
        add("${summary.activeDaysCount} active ${if (summary.activeDaysCount == 1) "day" else "days"}")
    }
    if (summary.totalPlays > 0) {
        add("${summary.totalPlays} ${if (summary.totalPlays == 1) "play" else "plays"}")
    }
    if (summary.totalListeningMs > 0L) {
        add(formatWrappedDuration(summary.totalListeningMs))
    }
}.joinToString(" · ")

private fun matchTrackInQueue(
    stat: TrackStatSummary,
    queue: List<LibraryTrack>,
): LibraryTrack? = queue.firstOrNull { it.id == stat.id }
    ?: queue.firstOrNull {
        it.title.equals(stat.title, ignoreCase = true) &&
            it.artist.equals(stat.artist, ignoreCase = true)
    }

private fun matchArtistTrack(
    artist: String,
    queue: List<LibraryTrack>,
): LibraryTrack? {
    val needle = artist.trim()
    if (needle.isEmpty()) return null
    val exact = queue.filter { it.artist.trim().equals(needle, ignoreCase = true) }
    exact.firstOrNull { it.uri != null || it.coverUrl.isNotBlank() }?.let { return it }
    val byAlbumArtist = queue.filter { it.albumArtist.trim().equals(needle, ignoreCase = true) }
    byAlbumArtist.firstOrNull { it.uri != null || it.coverUrl.isNotBlank() }?.let { return it }
    return exact.firstOrNull() ?: byAlbumArtist.firstOrNull()
}
