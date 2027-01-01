package app.dazzit.player.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.dazzit.player.R
import app.dazzit.player.ui.ShareStatCardExporter
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.screens.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun Canvas.caption(context: Context, text: String, y: Float, size: Float, ink: Int) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = context.resources.getFont(R.font.inter_bold)
        textSize = size
        color = ink
        textAlign = Paint.Align.CENTER
    }
    val width = paint.measureText(text)
    if (width > 980f) paint.textSize *= 980f / width
    drawText(text, 540f, y, paint)
}

private suspend fun PressingStats.picture(context: Context): Bitmap {
    // Use only wire data, never today's date or a cover from the receiving library.
    val copy = ListeningPressing(emptyList(), emptyList(), duration, "№ " + plays.toString().padStart(4, '0'),
        link.hashCode(), Cut.entries[Math.floorMod(plays, Cut.entries.size)], false)
    val picture = printPressing(context, copy, emptyList()).picture(CardFace.RECORD)
    val canvas = Canvas(picture)
    canvas.caption(context, "Listening Pressing    $label", 135f, 48f, 0xff191820.toInt())
    canvas.caption(context, "${playCountLabel(plays)}    $duration", 990f, 56f, 0xff191820.toInt())
    return picture
}

private fun DrawCard.picture(context: Context): Bitmap {
    val bitmap = Bitmap.createBitmap(1080, 1080, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val colors = listOf(0xffffd480.toInt(), 0xffc1a3ff.toInt(), 0xff81caff.toInt(), 0xff90e6d6.toInt())
    val tint = colors[DrawCard.tiers.indexOf(highlight)]
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = RadialGradient(540f, 370f, 600f, tint, 0xff101019.toInt(), Shader.TileMode.CLAMP)
    canvas.drawPaint(paint)
    paint.shader = null
    paint.color = 0xff12111e.toInt()
    canvas.drawCircle(540f, 417f, 318f, paint)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 2f
    paint.color = (tint and 0x00ffffff) or 0x55000000
    for (radius in 159..310 step 8) canvas.drawCircle(540f, 417f, radius.toFloat(), paint)
    paint.style = Paint.Style.FILL
    paint.color = tint
    canvas.drawCircle(540f, 417f, 144f, paint)
    paint.color = 0xff12111e.toInt()
    canvas.drawCircle(540f, 417f, 13f, paint)
    canvas.caption(context, "Dazz Draw", 378f, 35f, paint.color)
    canvas.caption(context, title, 493f, 48f, paint.color)
    var x = 540f - (total - 1) * 43f
    counts.forEachIndexed { index, count ->
        paint.color = colors[index]
        repeat(count) {
            canvas.drawRoundRect(x - 32f, 811f, x + 32f, 891f, 10f, 10f, paint)
            x += 86f
        }
    }
    canvas.caption(context, summary, 990f, 45f, -1)
    return bitmap
}

@Composable
internal fun PressingPanel(stats: PressingStats, sending: Boolean) {
    CardPanel(stats.link, "${stats.label}, ${playCountLabel(stats.plays)}, ${stats.duration}", sending) {
        stats.picture(it)
    }
}

@Composable
internal fun DrawPanel(card: DrawCard, sending: Boolean) {
    CardPanel(card.link, "Dazz Draw, ${card.title}, ${card.summary}", sending) { card.picture(it) }
}

@Composable
private fun CardPanel(link: String, label: String, sending: Boolean, render: suspend (Context) -> Bitmap) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var image by remember(link) { mutableStateOf<Bitmap?>(null) }
    var message by remember(link) { mutableStateOf("") }
    var busy by remember(link) { mutableStateOf(false) }
    var qr by remember(link) { mutableStateOf(false) }
    LaunchedEffect(link) {
        image = withContext(Dispatchers.Default) { runCatching { render(context) }.getOrNull() }
        if (image == null) message = "Picture unavailable"
    }
    Text(label)
    val preview = image
    if (preview != null) {
        Image(preview.asImageBitmap(), null, Modifier.widthIn(max = 368.dp).fillMaxWidth().aspectRatio(1f))
    }
    if (message.isNotBlank()) Text(message)
    if (sending) {
        Text("Only totals are shared.")
        if (preview != null) HigButton("Share picture", {
            busy = true
            scope.launch {
                runCatching { ShareStatCardExporter.sharePressing(context, preview) }
                    .onFailure { message = "Couldn’t share picture" }
                busy = false
            }
        }, enabled = !busy)
        HigButton(if (qr) "Hide QR" else "Show QR", { qr = !qr }, style = HigButtonStyle.Tinted)
        if (qr) OfferQr(link)
    } else Text("These totals won’t change your stats.")
}
