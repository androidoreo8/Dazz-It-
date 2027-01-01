package app.dazzit.player.widget

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import app.dazzit.player.ui.PlaybackMode
import app.dazzit.player.ui.theme.XmbColorTheme

/** Made-up songs with covers drawn here, for the widget picker, the gallery and the tests. */
internal object WidgetSamples {
    private val titles = listOf(
        "Evening Light" to "Harbor Radio",
        "Paper Planes Home" to "Small Hours",
        "Tape Garden" to "Violet Motel",
        "Slow Meridian" to "Kite Season",
        "Glass Orchard" to "North Arcade",
        "First Train Out" to "The Lanterns",
    )
    private val tones = listOf(
        0xFFE58A5B to 0xFF7A2C4E,
        0xFF5BB8C9 to 0xFF1F3F73,
        0xFFB9A3E8 to 0xFF4A347F,
        0xFFE7C76B to 0xFF8A4B21,
        0xFF7FC89B to 0xFF1E5A56,
        0xFFE58AA8 to 0xFF5D2B66,
    )

    fun cover(index: Int, side: Int = 240): ImageBitmap {
        val image = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
        val (light, deep) = tones[index % tones.size]
        val s = side.toFloat()
        CanvasDrawScope().draw(Density(1f, 1f), LayoutDirection.Ltr, Canvas(image), Size(s, s)) {
            drawRect(Brush.linearGradient(listOf(Color(light), Color(deep)), Offset.Zero, Offset(s, s)))
            drawCircle(Color.White.copy(alpha = 0.30f), s * 0.15f, Offset(s * (0.30f + 0.08f * (index % 5)), s * 0.32f))
            val hills = Path().apply {
                moveTo(0f, s * 0.82f)
                lineTo(s * 0.30f, s * 0.50f)
                lineTo(s * 0.52f, s * 0.74f)
                lineTo(s * 0.72f, s * 0.58f)
                lineTo(s, s * 0.84f)
                lineTo(s, s)
                lineTo(0f, s)
                close()
            }
            drawPath(hills, Color(deep).copy(alpha = 0.62f))
        }
        return image
    }

    val state = WidgetPlayerState(
        title = titles[0].first,
        artist = titles[0].second,
        album = "Low Tide",
        uri = "sample:0",
        codec = "FLAC",
        positionMs = 96_000L,
        durationMs = 236_000L,
        isPlaying = true,
        liked = true,
        mode = PlaybackMode.SHUFFLE.name,
        before = WidgetNeighbour(titles[1].first, "sample:1"),
        after = WidgetNeighbour(titles[2].first, "sample:2"),
    )

    fun shelf(count: Int = MAX_SHELF_TILES): List<ShelfTile> = (0 until count).map { i ->
        val (title, artist) = titles[i % titles.size]
        ShelfTile("sample:$i", title, artist, "library:SONGS", cover(i, 160))
    }

    val stats = WidgetStatsState(
        date = "2026-01-01",
        todayMs = 74 * 60_000L,
        todayPlays = 21,
        week = listOf(38L, 64L, 41L, 96L, 52L, 110L, 74L).map { it * 60_000L },
        streak = 12,
        topArtist = titles[0].second,
        topSong = titles[0].first,
    )

    /** A whole sample, or the sample song on top of what [real] already knows. */
    fun content(real: WidgetContent? = null): WidgetContent = WidgetContent(
        state = state,
        art = cover(0, 360),
        before = cover(1),
        after = cover(2),
        shelf = real?.shelf ?: shelf(),
        stats = real?.stats ?: stats,
        volume = real?.volume ?: WidgetVolume(60),
        systemDark = real?.systemDark ?: true,
        appTheme = real?.appTheme ?: XmbColorTheme.DEFAULT,
        appAccent = real?.appAccent ?: 0L,
    )
}
