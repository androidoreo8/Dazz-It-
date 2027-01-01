package app.dazzit.player.ui

import app.dazzit.player.ui.screens.playCountLabel
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import app.dazzit.player.data.DazzWazzItSummary
import app.dazzit.player.data.JournalRange
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.data.buildCalendarHeatmap
import app.dazzit.player.data.computeRangeSummary
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Generates a crisp 1080×1350 shareable PNG stat card into cacheDir/share_cards/
 * and shares it via FileProvider with zero storage permissions.
 * Also supports capturing & saving/sharing any Dazz Wazzit! page screenshot.
 */
object ShareStatCardExporter {

    /** Fixed canvas independent of the device viewport, font scale and scroll position. */
    fun renderStoryPoster(summary: DazzWazzItSummary, period: String, accent: Int): Bitmap {
        val image = Bitmap.createBitmap(1080, 1350, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val ink = Color.rgb(15, 13, 24)
        val bright = androidx.core.graphics.ColorUtils.blendARGB(accent, Color.WHITE, 0.48f)
        canvas.drawColor(ink)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.style = Paint.Style.STROKE
        for (ring in 0..28) {
            paint.strokeWidth = if (ring % 5 == 0) 7f else 2f
            paint.color = androidx.core.graphics.ColorUtils.blendARGB(ink, bright, 0.12f + ring * 0.012f)
            canvas.drawCircle(1010f, 120f, 110f + ring * 16f, paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = bright
        canvas.drawCircle(1010f, 120f, 90f, paint)
        paint.color = ink
        canvas.drawCircle(1010f, 120f, 15f, paint)
        val text = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG)
        fun line(value: String, baseline: Float, size: Float, color: Int = Color.WHITE) {
            text.color = color
            text.typeface = Typeface.create("sans-serif", Typeface.BOLD)
            text.textSize = size
            val clean = value.replace(10.toChar(), ' ').replace(13.toChar(), ' ')
            val width = text.measureText(clean)
            if (width > 920f) text.textSize = maxOf(size * 0.68f, size * 920f / width)
            val fit = android.text.TextUtils.ellipsize(clean, text, 920f, android.text.TextUtils.TruncateAt.END)
            canvas.drawText(fit.toString(), 80f, baseline, text)
        }
        line("DAZZ WAZZ IT!    /    " + period.uppercase(), 106f, 34f, bright)
        line("%,d".format(summary.totalMinutes), 382f, 246f)
        line("minutes of music", 460f, 64f, bright)
        line(summary.listenerPersona, 620f, 90f)
        line("01    /    TOP ARTIST", 750f, 32f, bright)
        line(summary.topArtists.firstOrNull()?.artist ?: "Unrecorded", 850f, 86f)
        line("02    /    TOP TRACK", 967f, 32f, bright)
        line(summary.topTracks.firstOrNull()?.title ?: "Unrecorded", 1067f, 86f)
        paint.color = bright
        canvas.drawRect(80f, 1160f, 1000f, 1164f, paint)
        line("${playCountLabel(summary.totalPlays)}    /    ${summary.uniqueArtistsCount} artists    /    ${summary.activeDaysCount} active days", 1250f, 40f)
        return image
    }

    private fun cachedPng(dir: File, label: String, bitmap: Bitmap): File {
        val file = File.createTempFile("dazz_wazz_it_${label}_", ".png", dir)
        check(writeRecapPng(
            open = { FileOutputStream(file) },
            encode = { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) },
            discard = { file.delete() },
        ))
        return file
    }

    fun sharePageBitmap(context: Context, bitmap: Bitmap, label: String = "recap") {
        context.startActivity(pageIntent(context, bitmap, label))
    }

    internal suspend fun sharePressing(context: Context, preview: Bitmap) {
        val chooser = withContext(Dispatchers.IO) {
            val cutoff = System.currentTimeMillis() - 60L * 60L * 1000L
            File(context.cacheDir, "share_cards").listFiles()?.filter {
                it.name.startsWith("dazz_wazz_it_record_") && it.lastModified() < cutoff
            }?.forEach { it.delete() }
            pageIntent(context, preview, "record")
        }
        context.startActivity(chooser)
    }

    private fun pageIntent(context: Context, bitmap: Bitmap, label: String): Intent {
        val dir = File(context.cacheDir, "share_cards").apply { mkdirs() }
        val safeLabel = label.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "recap" }
        val outFile = cachedPng(dir, safeLabel, bitmap)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            if (label != "record") putExtra(Intent.EXTRA_TEXT, "My Dazz Wazzit! listening recap")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(intent, "Share Dazz Wazzit! page").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun savePageBitmapToGallery(context: Context, bitmap: Bitmap, label: String = "recap"): Boolean {
        val safeLabel = label.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "recap" }
        val displayName = "DazzWazzIt_${safeLabel}_${System.currentTimeMillis()}.png"
        return runCatching {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/DazzIt")
                    put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return false
            writeRecapPng(
                open = { resolver.openOutputStream(uri) },
                encode = { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) },
                publish = {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        values.clear()
                        values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
                        resolver.update(uri, values, null, null) == 1
                    } else true
                },
                discard = { resolver.delete(uri, null, null) },
            )
        }.getOrDefault(false)
    }

    fun renderCardBitmap(
        stats: ListeningStatsData,
        range: JournalRange,
    ): Bitmap {
        val width = 1080
        val height = 1350
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val summary: DazzWazzItSummary = computeRangeSummary(stats, range)
        val heatmap = buildCalendarHeatmap(stats, weeks = 12)

        // Deep studio gradient background
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                intArrayOf(
                    Color.parseColor("#0C1020"),
                    Color.parseColor("#131A30"),
                    Color.parseColor("#080A12"),
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // Subtle luminous accent glow orbs
        val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(46, 108, 168, 255)
        }
        canvas.drawCircle(width * 0.86f, height * 0.16f, 290f, orbPaint)
        orbPaint.color = Color.argb(34, 167, 139, 250)
        canvas.drawCircle(width * 0.14f, height * 0.78f, 260f, orbPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(48, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(RectF(42f, 42f, width - 42f, height - 42f), 44f, 44f, borderPaint)

        val monoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8AB4F8")
            textSize = 28f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.14f
        }
        canvas.drawText("DAZZ WAZZIT! · ${range.label.uppercase()}", 92f, 128f, monoPaint)

        val personaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            textSize = 34f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        canvas.drawText(summary.listenerPersona, 92f, 184f, personaPaint)

        // Hero listening duration
        val heroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 132f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText(
            if (summary.totalPlays > 0) summary.formattedDuration else "0m",
            92f,
            346f,
            heroPaint,
        )

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 34f
        }
        canvas.drawText(
            "${playCountLabel(summary.totalPlays)} · ${summary.currentStreakDays}d streak · ${summary.losslessPercent}% lossless",
            92f,
            406f,
            subPaint,
        )

        // Metric tiles row
        val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(115, 255, 255, 255).let { Color.argb(26, 255, 255, 255) }
        }
        val tileLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 24f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        val tileValue = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 44f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val tiles = listOf(
            "DAYS" to "${summary.activeDaysCount}",
            "ARTISTS" to "${summary.uniqueArtistsCount}",
            "BEST STREAK" to "${summary.longestStreakDays}d",
        )
        val tileW = (width - 184f - 40f) / 3f
        tiles.forEachIndexed { i, (label, value) ->
            val left = 92f + i * (tileW + 20f)
            val rect = RectF(left, 468f, left + tileW, 600f)
            canvas.drawRoundRect(rect, 28f, 28f, tilePaint)
            canvas.drawText(label, left + 26f, 514f, tileLabel)
            canvas.drawText(value, left + 26f, 570f, tileValue)
        }

        // Top Artist & Top Track
        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8AB4F8")
            textSize = 24f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.12f
        }
        val entryTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 42f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val entryMeta = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            textSize = 28f
        }

        canvas.drawText("TOP ARTIST", 92f, 686f, sectionPaint)
        val topArtist = summary.topArtists.firstOrNull()
        canvas.drawText(
            (topArtist?.artist ?: "No plays yet").take(28),
            92f,
            742f,
            entryTitle,
        )
        canvas.drawText(
            if (topArtist != null) playCountLabel(topArtist.plays) else "Play local tracks to build your journal",
            92f,
            784f,
            entryMeta,
        )

        canvas.drawText("TOP TRACK", 92f, 868f, sectionPaint)
        val topTrack = summary.topTracks.firstOrNull()
        canvas.drawText(
            (topTrack?.title ?: "—").take(28),
            92f,
            924f,
            entryTitle,
        )
        canvas.drawText(
            topTrack?.artist?.take(36) ?: summary.peakFormatLabel,
            92f,
            966f,
            entryMeta,
        )

        // Mini 12-week activity heatmap strip
        canvas.drawText("12-WEEK RHYTHM HEATMAP", 92f, 1054f, sectionPaint)
        val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val cellColors = intArrayOf(
            Color.argb(38, 255, 255, 255),
            Color.parseColor("#1E3A5F"),
            Color.parseColor("#2E5E99"),
            Color.parseColor("#5B8DEF"),
            Color.parseColor("#93C5FD"),
        )
        val cols = 12
        val rows = 7
        val availW = width - 184f
        val gap = 10f
        val cellSize = ((availW - gap * (cols - 1)) / cols).coerceAtMost(62f)
        val gridTop = 1084f
        heatmap.forEachIndexed { idx, cell ->
            val col = idx / rows
            val row = idx % rows
            if (col < cols) {
                val x = 92f + col * (cellSize + gap)
                val y = gridTop + row * (cellSize * 0.42f + 6f)
                cellPaint.color = cellColors[cell.intensity.coerceIn(0, 4)]
                canvas.drawRoundRect(
                    RectF(x, y, x + cellSize, y + cellSize * 0.42f),
                    6f, 6f,
                    cellPaint,
                )
            }
        }

        // Footer
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 24f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        canvas.drawText("Local-first listening journal · Dazz It!", 92f, 1286f, footerPaint)

        return bitmap
    }

    fun exportAndShareCard(
        context: Context,
        stats: ListeningStatsData,
        range: JournalRange,
    ): Boolean {
        return runCatching {
            val dir = File(context.cacheDir, "share_cards").apply { mkdirs() }
            val bitmap = renderCardBitmap(stats, range)
            val file = try {
                cachedPng(dir, range.name.lowercase(), bitmap)
            } finally {
                bitmap.recycle()
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Dazz It! — Dazz Wazzit! (${range.label})")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share Stat Card"))
            true
        }.getOrDefault(false)
    }
}
