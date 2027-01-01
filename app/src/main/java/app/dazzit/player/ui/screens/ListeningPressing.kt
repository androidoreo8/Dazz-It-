package app.dazzit.player.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import app.dazzit.player.data.DazzWazzItSummary
import app.dazzit.player.data.formatWrappedDuration
import java.time.LocalDate

internal enum class CardFace { CARD, FRONT, BACK }

// Only these display fields cross into the artwork. Never pass through a handle,
// album art, file identifier, device name or arbitrary codec description.
internal data class ListeningPressing(
    val edition: String,
    val duration: String,
    val format: String,
    val tracks: List<String>,
    val artists: List<String>,
    val empty: Boolean,
    val plays: Int,
    val trackCount: Int,
    val artistCount: Int,
)

internal fun listeningPressing(
    summary: DazzWazzItSummary,
    period: String,
    date: LocalDate,
    showNames: Boolean,
): ListeningPressing {
    val empty = summary.totalPlays <= 0 && summary.totalListeningMs <= 0
    fun ranking(names: List<String>): List<String> {
        if (empty || names.isEmpty()) return listOf("Not recorded")
        if (!showNames) return listOf("Names hidden")
        return names.take(3).map { raw ->
            val name = raw.replace(Regex("[\\p{Cc}\\p{Cf}]"), " ").trim()
            if (name.isBlank() || '/' in name || name.startsWith("mailto:", ignoreCase = true) ||
                name.contains('\\') || '@' in name) "Withheld" else name.take(120)
        }
    }
    val codec = summary.topCodec?.uppercase()?.takeIf {
        !empty && it in setOf("FLAC", "WAV", "ALAC", "DSF", "DFF", "MP3", "AAC", "OGG", "OPUS")
    }
    return ListeningPressing(
        "DW  /  $date    •    ${period.uppercase()}",
        when {
            empty -> "No plays"
            summary.totalListeningMs <= 0L -> "Time unavailable"
            else -> formatWrappedDuration(summary.totalListeningMs)
        },
        codec ?: "Not recorded",
        ranking(summary.topTracks.map { it.title }),
        ranking(summary.topArtists.map { it.artist }),
        empty,
        summary.totalPlays.coerceAtLeast(0),
        summary.uniqueTracksCount.coerceAtLeast(0),
        summary.uniqueArtistsCount.coerceAtLeast(0),
    )
}

/** Square sleeve, drawn independently of the window and any private overlays. */
internal fun ListeningPressing.render(face: CardFace): Bitmap {
    require(face != CardFace.CARD)
    val bitmap = Bitmap.createBitmap(1080, 1080, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val ink = 0xff14172a.toInt()
    val paper = 0xfff9edce.toInt()
    val vermilion = 0xffff623e.toInt()
    val mint = 0xff83e4c7.toInt()
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    fun disc(x: Float, y: Float, radius: Float, color: Int) {
        paint.color = color
        canvas.drawCircle(x, y, radius, paint)
    }
    fun line(value: String, x: Float, y: Float, size: Float, color: Int, width: Float = 1010f - x) {
        paint.color = color
        paint.textSize = size
        paint.typeface = if (size <= 32f) Typeface.MONOSPACE else Typeface.DEFAULT_BOLD
        canvas.drawText(TextUtils.ellipsize(value, paint, width, TextUtils.TruncateAt.END).toString(), x, y, paint)
    }
    fun rule(y: Float, color: Int) {
        paint.color = color
        canvas.drawRect(70f, y, 1010f, y + 4f, paint)
    }
    if (face == CardFace.FRONT) {
        canvas.drawColor(ink)
        disc(851f, 570f, 454f, vermilion)
        disc(829f, 570f, 411f, ink)
        paint.style = Paint.Style.STROKE
        for (i in 0..51) {
            paint.strokeWidth = if (i % 9 == 0) 5f else 1.8f
            disc(829f, 570f, 153f + i * 4.8f, if (i % 9 == 0) mint else 0xff50617a.toInt())
        }
        paint.style = Paint.Style.FILL
        disc(829f, 570f, 138f, mint)
        disc(829f, 570f, 21f, ink)
        line("DAZZ WAZZIT!    /    LISTENING PRESSING", 70f, 89f, 32f, mint)
        rule(124f, paper)
        line("SIDE", 60f, 362f, 155f, paper, 385f)
        line("A", 55f, 665f, 370f, paper, 340f)
        line("LISTENING TIME", 70f, 797f, 31f, mint)
        line(duration, 66f, 886f, if (duration.length > 10) 46f else 79f, paper, 440f)
        line(edition, 70f, 1020f, 30f, paper)
    } else {
        canvas.drawColor(paper)
        line("DAZZ WAZZIT!    /    LISTENING PRESSING", 70f, 89f, 32f, ink)
        rule(124f, ink)
        line("SIDE B", 63f, 264f, 140f, ink)
        disc(937f, 215f, 72f, vermilion)
        disc(937f, 215f, 14f, ink)
        // Only aggregate counts go on the shareable sleeve, even for a named local model.
        listOf("PLAYS" to plays, "TRACKS" to trackCount, "ARTISTS" to artistCount)
            .forEachIndexed { index, (label, value) ->
                val y = 330f + index * 178f
                rule(y, ink)
                line("0${index + 1}   /   $label", 70f, y + 50f, 31f, ink)
                line(value.toString(), 66f, y + 149f, 98f, ink)
                disc(936f, y + 95f, 55f, ink)
                disc(936f, y + 95f, 20f, if (index == 1) mint else vermilion)
                disc(936f, y + 95f, 5f, paper)
            }
        rule(880f, ink)
        line("TOP FORMAT   /   $format", 70f, 946f, 32f, ink)
        line(edition, 70f, 1020f, 30f, ink)
    }
    return bitmap
}
