package app.dazzit.player.hardware

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.net.Uri
import android.provider.OpenableColumns
import app.dazzit.player.R
import app.dazzit.player.data.UiSoundPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Dedicated low-latency sonification engine for Library card scrolling & UI interactions.
 * Runs via [SoundPool] under [AudioAttributes.USAGE_ASSISTANCE_SONIFICATION] so it never steals
 * playback audio focus or interferes with bit-perfect USB DAC routing.
 */
object UiSoundEngine {

    private const val MIN_TICK_INTERVAL_MS = 38L
    private const val CUSTOM_SOUND_FILENAME = "custom_ui_sound.bin"

    @Volatile
    private var pool: SoundPool? = null

    @Volatile
    private var appContext: Context? = null

    private val loadedIds = ConcurrentHashMap<UiSoundPreset, Int>()
    private val lastPlayedMs = AtomicLong(0L)

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (pool != null) return
        synchronized(this) {
            if (pool != null) return
            try {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val sp = SoundPool.Builder()
                    .setMaxStreams(4)
                    .setAudioAttributes(attrs)
                    .build()
                pool = sp
                loadPresetIfNeeded(app, sp, UiSoundPreset.DECK_CLICK)
                loadPresetIfNeeded(app, sp, UiSoundPreset.ROTARY_CLICK)
                loadPresetIfNeeded(app, sp, UiSoundPreset.TACTILE_SWITCH)
                loadPresetIfNeeded(app, sp, UiSoundPreset.XMB_CRYSTAL)
                loadPresetIfNeeded(app, sp, UiSoundPreset.SNAP_TOGGLE)
                loadPresetIfNeeded(app, sp, UiSoundPreset.SOFT_PLUCK)
                loadCustomFromDisk(app, sp)
            } catch (_: Throwable) {
            }
        }
    }

    private fun rawResFor(preset: UiSoundPreset): Int? = when (preset) {
        UiSoundPreset.DECK_CLICK -> R.raw.deck_ui_navigation
        UiSoundPreset.ROTARY_CLICK -> R.raw.ui_rotary_click
        UiSoundPreset.TACTILE_SWITCH -> R.raw.ui_tactile_switch
        UiSoundPreset.XMB_CRYSTAL -> R.raw.ui_xmb_crystal
        UiSoundPreset.SNAP_TOGGLE -> R.raw.ui_snap_toggle
        UiSoundPreset.SOFT_PLUCK -> R.raw.ui_soft_pluck
        UiSoundPreset.CUSTOM -> null
    }

    private fun loadPresetIfNeeded(context: Context, sp: SoundPool, preset: UiSoundPreset) {
        if (loadedIds.containsKey(preset)) return
        val resId = rawResFor(preset) ?: return
        try {
            val soundId = sp.load(context, resId, 1)
            if (soundId > 0) loadedIds[preset] = soundId
        } catch (_: Throwable) {
        }
    }

    private fun loadCustomFromDisk(context: Context, sp: SoundPool) {
        val customFile = File(context.filesDir, CUSTOM_SOUND_FILENAME)
        if (!customFile.exists() || customFile.length() <= 0L) return
        try {
            FileInputStream(customFile).use { fis ->
                val oldId = loadedIds.remove(UiSoundPreset.CUSTOM)
                if (oldId != null && oldId > 0) sp.unload(oldId)
                val newId = sp.load(fis.fd, 0L, customFile.length(), 1)
                if (newId > 0) loadedIds[UiSoundPreset.CUSTOM] = newId
            }
        } catch (_: Throwable) {
        }
    }

    suspend fun importCustomSound(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        init(app)
        val outFile = File(app.filesDir, CUSTOM_SOUND_FILENAME)
        try {
            val bytes = app.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                var total = 0
                val maxBytes = 1024 * 1024
                while (total < maxBytes) {
                    val read = input.read(chunk, 0, minOf(chunk.size, maxBytes - total))
                    if (read <= 0) break
                    buffer.write(chunk, 0, read)
                    total += read
                }
                buffer.toByteArray()
            } ?: return@withContext null

            if (bytes.isEmpty()) return@withContext null
            outFile.writeBytes(bytes)
            pool?.let { loadCustomFromDisk(app, it) }

            val label = queryDisplayName(app, uri)
                ?: uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null }
                ?: "Custom Sound"
            label
        } catch (_: Exception) {
            null
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx)?.takeIf { it.isNotBlank() } else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun playScrollTick(
        context: Context,
        enabled: Boolean,
        preset: UiSoundPreset,
        volume: Float,
        isMusicPlaying: Boolean,
        muteWhilePlaying: Boolean,
        rate: Float = 1.0f,
    ) {
        if (!enabled) return
        if (muteWhilePlaying && isMusicPlaying) return
        val now = System.currentTimeMillis()
        val prev = lastPlayedMs.get()
        if (now - prev < MIN_TICK_INTERVAL_MS) return
        if (!lastPlayedMs.compareAndSet(prev, now)) return

        playInternal(context, preset, volume, rate)
    }

    fun previewPreset(
        context: Context,
        preset: UiSoundPreset,
        volume: Float,
    ) {
        lastPlayedMs.set(System.currentTimeMillis())
        playInternal(context, preset, volume, rate = 1.0f)
    }

    private fun playInternal(
        context: Context,
        preset: UiSoundPreset,
        volume: Float,
        rate: Float,
    ) {
        init(context)
        val sp = pool ?: return
        val effectivePreset = if (preset == UiSoundPreset.CUSTOM && !loadedIds.containsKey(UiSoundPreset.CUSTOM)) {
            UiSoundPreset.DECK_CLICK
        } else {
            preset
        }
        val soundId = loadedIds[effectivePreset] ?: return
        val safeVol = volume.coerceIn(0.05f, 1.0f)
        val safeRate = rate.coerceIn(0.85f, 1.25f)
        try {
            sp.play(soundId, safeVol, safeVol, 1, 0, safeRate)
        } catch (_: Throwable) {
        }
    }

    fun release() {
        synchronized(this) {
            try {
                pool?.release()
            } catch (_: Throwable) {
            }
            pool = null
            loadedIds.clear()
        }
    }
}
