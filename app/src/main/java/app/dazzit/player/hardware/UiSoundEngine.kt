package app.dazzit.player.hardware

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.net.Uri
import android.provider.OpenableColumns
import app.dazzit.player.R
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.UiSoundOutputChannel
import app.dazzit.player.data.UiSoundPreset
import app.dazzit.player.data.UserSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicLong

/**
 * Tactile and mechanical UI sound cues for Vinyl, Cassette, and shared Player UIs.
 */
enum class PlayerUiSfx(
    val rawResId: Int,
    val defaultGain: Float,
) {
    UI_TICK(R.raw.sfx_ui_tick, 0.45f),
    MOTOR_PAUSE(R.raw.sfx_motor_pause, 0.48f),
    MOTOR_RESUME(R.raw.sfx_motor_resume, 0.50f),

    // Cassette / Walkman mechanical cues
    CASSETTE_KEY_PLAY(R.raw.sfx_cassette_key_play, 0.82f),
    CASSETTE_KEY_STOP(R.raw.sfx_cassette_key_stop, 0.85f),
    CASSETTE_KEY_EJECT(R.raw.sfx_cassette_key_eject, 0.82f),
    CASSETTE_DOOR_UNLATCH(R.raw.sfx_cassette_door_unlatch, 0.82f),
    CASSETTE_DOOR_LATCH(R.raw.sfx_cassette_door_latch, 0.85f),
    CASSETTE_DOOR_LOCKED_RESIST(R.raw.sfx_cassette_door_locked_resist, 0.78f),
    CASSETTE_TAPE_LIFT(R.raw.sfx_cassette_tape_lift, 0.78f),
    CASSETTE_TAPE_TUG(R.raw.sfx_cassette_tape_tug, 0.78f),
    CASSETTE_TAPE_SLIDE(R.raw.sfx_cassette_tape_slide, 0.65f),
    CASSETTE_TAPE_SEAT(R.raw.sfx_cassette_tape_seat, 0.85f),
    CASSETTE_SEEK_CHATTER(R.raw.sfx_cassette_seek_chatter, 0.55f),
    CASSETTE_STRAIN_PULSE(R.raw.sfx_cassette_strain_pulse, 0.68f),
    CASSETTE_SEEK_RESIST(R.raw.sfx_cassette_seek_resist, 0.78f),

    // Vinyl turntable mechanical cues
    VINYL_ARM_LIFT(R.raw.sfx_vinyl_arm_lift, 0.78f),
    VINYL_ARM_DROP(R.raw.sfx_vinyl_arm_drop, 0.85f),
    VINYL_ARM_CLIP_SNAP(R.raw.sfx_vinyl_arm_clip_snap, 0.75f),
    VINYL_ARM_RETURN_SWING(R.raw.sfx_vinyl_arm_return_swing, 0.55f),
    VINYL_DISC_LIFT(R.raw.sfx_vinyl_disc_lift, 0.72f),
    VINYL_SPINDLE_TUG(R.raw.sfx_vinyl_spindle_tug, 0.72f),
    VINYL_DISC_SLIDE(R.raw.sfx_vinyl_disc_slide, 0.60f),
    VINYL_DISC_SEAT(R.raw.sfx_vinyl_disc_seat, 0.85f),
    VINYL_LOCKED_RESIST(R.raw.sfx_vinyl_locked_resist, 0.75f),
    VINYL_GROOVE_SEEK_TICK(R.raw.sfx_vinyl_groove_seek_tick, 0.45f),

    // CD Discman & Motorized CD Tray mechanical cues
    CD_KEY_PLAY(R.raw.sfx_cd_key_play, 0.80f),
    CD_KEY_STOP(R.raw.sfx_cd_key_stop, 0.82f),
    CD_KEY_OPEN(R.raw.sfx_cd_key_open, 0.80f),
    CD_LID_OPEN(R.raw.sfx_cd_lid_open, 0.78f),
    CD_LID_CLOSE(R.raw.sfx_cd_lid_close, 0.84f),
    CD_LOCKED_RESIST(R.raw.sfx_cd_locked_resist, 0.75f),
    CD_DISC_LIFT(R.raw.sfx_cd_disc_lift, 0.74f),
    CD_DISC_TUG(R.raw.sfx_cd_disc_tug, 0.76f),
    CD_DISC_SLIDE(R.raw.sfx_cd_disc_slide, 0.62f),
    CD_DISC_SEAT(R.raw.sfx_cd_disc_seat, 0.85f),
    CD_SPIN_UP(R.raw.sfx_cd_spin_up, 0.56f),
    CD_SPIN_DOWN(R.raw.sfx_cd_spin_down, 0.54f),
    CD_LASER_SEEK(R.raw.sfx_cd_laser_seek, 0.48f),
    CD_SEEK_RESIST(R.raw.sfx_cd_seek_resist, 0.78f),
    CD_TRAY_OUT(R.raw.sfx_cd_tray_out, 0.76f),
    CD_TRAY_IN(R.raw.sfx_cd_tray_in, 0.80f),

    // Open Reel tape deck mechanical cues (clean-room synthesized)
    REEL_MOUNT(R.raw.sfx_reel_mount, 0.84f),
    REEL_THREAD(R.raw.sfx_reel_thread, 0.72f),
    REEL_ENGAGE(R.raw.sfx_reel_engage, 0.82f),
    REEL_SPINUP(R.raw.sfx_reel_spinup, 0.62f),
    REEL_STOP(R.raw.sfx_reel_stop, 0.78f),
    REEL_REWIND(R.raw.sfx_reel_rewind, 0.66f),
}

/**
 * Dedicated dual-stream low-latency sonification engine for Library and Player UI sounds.
 * Routes through [AudioAttributes.USAGE_MEDIA] or [AudioAttributes.USAGE_NOTIFICATION] based on
 * independent user toggles so UI sounds never steal playback focus or disrupt USB DAC output.
 */
object UiSoundEngine {

    private const val MIN_TICK_INTERVAL_MS = 38L
    private const val MIN_GROOVE_SEEK_MS = 85L
    private const val MIN_CASSETTE_CHATTER_MS = 160L
    private const val MIN_CD_LASER_SEEK_MS = 140L
    private const val MIN_SEEK_RESIST_MS = 180L
    private const val CUSTOM_SOUND_FILENAME = "custom_ui_sound.bin"

    @Volatile
    private var appContext: Context? = null

    private val pools = ConcurrentHashMap<UiSoundOutputChannel, SoundPool>()
    private val presetLoadedIds = ConcurrentHashMap<UiSoundOutputChannel, ConcurrentHashMap<UiSoundPreset, Int>>()
    private val playerSfxLoadedIds = ConcurrentHashMap<UiSoundOutputChannel, ConcurrentHashMap<PlayerUiSfx, Int>>()
    private val lastPlayedMs = AtomicLong(0L)
    private val lastGrooveSeekMs = AtomicLong(0L)
    private val lastSeekChatterMs = AtomicLong(0L)
    private val lastLaserSeekMs = AtomicLong(0L)
    private val lastSeekResistMs = AtomicLong(0L)

    fun audioUsageForChannel(channel: UiSoundOutputChannel): Int = when (channel) {
        UiSoundOutputChannel.MEDIA -> AudioAttributes.USAGE_MEDIA
        UiSoundOutputChannel.NOTIFICATION_SYSTEM -> AudioAttributes.USAGE_NOTIFICATION
    }

    fun shouldPlayLibraryUiSound(
        enabled: Boolean,
        isMusicPlaying: Boolean,
        muteWhilePlaying: Boolean,
    ): Boolean = enabled && !(muteWhilePlaying && isMusicPlaying)

    fun shouldPlayPlayerUiSound(enabled: Boolean): Boolean = enabled

    fun shouldPlayPlayerUiSfxForStyle(
        settings: UserSettings,
        sfx: PlayerUiSfx,
    ): Boolean {
        if (!settings.playerUiSoundsEnabled) return false
        return when {
            sfx == PlayerUiSfx.CD_TRAY_OUT || sfx == PlayerUiSfx.CD_TRAY_IN ->
                settings.cdTrayPlayerConfig.uiSoundsEnabled
            sfx == PlayerUiSfx.CD_LID_OPEN || sfx == PlayerUiSfx.CD_LID_CLOSE ->
                settings.cdPlayerConfig.uiSoundsEnabled
            sfx.name.startsWith("CD_") -> when (settings.playerUiStyle) {
                PlayerUiStyle.CD_TRAY -> settings.cdTrayPlayerConfig.uiSoundsEnabled
                PlayerUiStyle.CD_PLAYER -> settings.cdPlayerConfig.uiSoundsEnabled
                else -> settings.cdPlayerConfig.uiSoundsEnabled || settings.cdTrayPlayerConfig.uiSoundsEnabled
            }
            sfx.name.startsWith("VINYL_") -> settings.vinylPlayerConfig.uiSoundsEnabled
            sfx.name.startsWith("CASSETTE_") || sfx.name.startsWith("REEL_") -> settings.cassettePlayerConfig.uiSoundsEnabled
            else -> when (settings.playerUiStyle) {
                PlayerUiStyle.DEFAULT, PlayerUiStyle.SPECTRUM -> settings.defaultPlayerConfig.uiSoundsEnabled
                PlayerUiStyle.COVERFLOW -> settings.coverFlowPlayerConfig.uiSoundsEnabled
                PlayerUiStyle.CASSETTE -> settings.cassettePlayerConfig.uiSoundsEnabled
                PlayerUiStyle.VINYL -> settings.vinylPlayerConfig.uiSoundsEnabled
                PlayerUiStyle.CD_PLAYER -> settings.cdPlayerConfig.uiSoundsEnabled
                PlayerUiStyle.CD_TRAY -> settings.cdTrayPlayerConfig.uiSoundsEnabled
                PlayerUiStyle.APPLE_MUSIC -> settings.appleMusicPlayerConfig.uiSoundsEnabled
                PlayerUiStyle.DAZU_OSU -> settings.dazuVisualizerConfig.uiSoundsEnabled
                PlayerUiStyle.DAZHU_GD -> settings.dazhuVisualizerConfig.uiSoundsEnabled
            }
        }
    }

    fun init(context: Context, channel: UiSoundOutputChannel = UiSoundOutputChannel.NOTIFICATION_SYSTEM) {
        val app = context.applicationContext ?: context
        appContext = app
        if (pools.containsKey(channel)) return
        kotlin.concurrent.thread(start = true, isDaemon = true, name = "dazzit-ui-sfx-init") {
            runCatching { ensurePool(app, channel) }
        }
    }

    private fun ensurePool(context: Context, channel: UiSoundOutputChannel): SoundPool? {
        pools[channel]?.let { return it }
        return synchronized(this) {
            pools[channel]?.let { return@synchronized it }
            try {
                val attrs = AudioAttributes.Builder()
                    .setUsage(audioUsageForChannel(channel))
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val sp = SoundPool.Builder()
                    .setMaxStreams(6)
                    .setAudioAttributes(attrs)
                    .build()
                pools[channel] = sp
                val presetMap = presetLoadedIds.getOrPut(channel) { ConcurrentHashMap() }
                UiSoundPreset.entries.forEach { preset ->
                    loadPresetIfNeeded(context, sp, presetMap, preset)
                }
                loadCustomFromDisk(context, sp, presetMap)
                val sfxMap = playerSfxLoadedIds.getOrPut(channel) { ConcurrentHashMap() }
                PlayerUiSfx.entries.forEach { sfx ->
                    loadPlayerSfxIfNeeded(context, sp, sfxMap, sfx)
                }
                sp
            } catch (_: Throwable) {
                null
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

    private fun loadPresetIfNeeded(
        context: Context,
        sp: SoundPool,
        map: ConcurrentHashMap<UiSoundPreset, Int>,
        preset: UiSoundPreset,
    ) {
        if (map.containsKey(preset)) return
        val resId = rawResFor(preset) ?: return
        try {
            val soundId = sp.load(context, resId, 1)
            if (soundId > 0) map[preset] = soundId
        } catch (_: Throwable) {
        }
    }

    private fun loadPlayerSfxIfNeeded(
        context: Context,
        sp: SoundPool,
        map: ConcurrentHashMap<PlayerUiSfx, Int>,
        sfx: PlayerUiSfx,
    ) {
        if (map.containsKey(sfx)) return
        try {
            val soundId = sp.load(context, sfx.rawResId, 1)
            if (soundId > 0) map[sfx] = soundId
        } catch (_: Throwable) {
        }
    }

    private fun loadCustomFromDisk(
        context: Context,
        sp: SoundPool,
        map: ConcurrentHashMap<UiSoundPreset, Int>,
    ) {
        val customFile = File(context.filesDir, CUSTOM_SOUND_FILENAME)
        if (!customFile.exists() || customFile.length() <= 0L) return
        try {
            FileInputStream(customFile).use { fis ->
                val oldId = map.remove(UiSoundPreset.CUSTOM)
                if (oldId != null && oldId > 0) sp.unload(oldId)
                val newId = sp.load(fis.fd, 0L, customFile.length(), 1)
                if (newId > 0) map[UiSoundPreset.CUSTOM] = newId
            }
        } catch (_: Throwable) {
        }
    }

    suspend fun importCustomSound(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        init(app, UiSoundOutputChannel.NOTIFICATION_SYSTEM)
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
            pools.forEach { (ch, sp) ->
                val map = presetLoadedIds.getOrPut(ch) { ConcurrentHashMap() }
                loadCustomFromDisk(app, sp, map)
            }

            queryDisplayName(app, uri)
                ?: uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null }
                ?: "Custom Sound"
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
        channel: UiSoundOutputChannel = UiSoundOutputChannel.NOTIFICATION_SYSTEM,
    ) {
        if (!shouldPlayLibraryUiSound(enabled, isMusicPlaying, muteWhilePlaying)) return
        val now = System.currentTimeMillis()
        val prev = lastPlayedMs.get()
        if (now - prev < MIN_TICK_INTERVAL_MS) return
        if (!lastPlayedMs.compareAndSet(prev, now)) return

        playPresetInternal(context, channel, preset, volume, rate)
    }

    fun previewPreset(
        context: Context,
        preset: UiSoundPreset,
        volume: Float,
        channel: UiSoundOutputChannel = UiSoundOutputChannel.NOTIFICATION_SYSTEM,
    ) {
        lastPlayedMs.set(System.currentTimeMillis())
        playPresetInternal(context, channel, preset, volume, rate = 1.0f)
    }

    fun playPlayerSfx(
        context: Context,
        sfx: PlayerUiSfx,
        enabled: Boolean,
        channel: UiSoundOutputChannel,
        volume: Float,
        rate: Float = 1.0f,
    ) {
        if (!shouldPlayPlayerUiSound(enabled)) return

        val now = System.currentTimeMillis()
        var effectiveRate = rate
        when (sfx) {
            PlayerUiSfx.VINYL_GROOVE_SEEK_TICK -> {
                val prev = lastGrooveSeekMs.get()
                if (now - prev < MIN_GROOVE_SEEK_MS) return
                if (!lastGrooveSeekMs.compareAndSet(prev, now)) return
                effectiveRate = 0.96f + ThreadLocalRandom.current().nextFloat() * 0.08f
            }
            PlayerUiSfx.CASSETTE_SEEK_CHATTER -> {
                val prev = lastSeekChatterMs.get()
                if (now - prev < MIN_CASSETTE_CHATTER_MS) return
                if (!lastSeekChatterMs.compareAndSet(prev, now)) return
                effectiveRate = 0.96f + ThreadLocalRandom.current().nextFloat() * 0.08f
            }
            PlayerUiSfx.CD_LASER_SEEK -> {
                val prev = lastLaserSeekMs.get()
                if (now - prev < MIN_CD_LASER_SEEK_MS) return
                if (!lastLaserSeekMs.compareAndSet(prev, now)) return
                effectiveRate = 0.96f + ThreadLocalRandom.current().nextFloat() * 0.08f
            }
            PlayerUiSfx.CASSETTE_SEEK_RESIST,
            PlayerUiSfx.CD_SEEK_RESIST -> {
                val prev = lastSeekResistMs.get()
                if (now - prev < MIN_SEEK_RESIST_MS) return
                if (!lastSeekResistMs.compareAndSet(prev, now)) return
                effectiveRate = 0.97f + ThreadLocalRandom.current().nextFloat() * 0.06f
            }
            else -> Unit
        }

        val sp = ensurePool(context.applicationContext, channel) ?: return
        val map = playerSfxLoadedIds[channel] ?: return
        val soundId = map[sfx] ?: return
        val scaledVol = (volume.coerceIn(0.05f, 1.0f) * sfx.defaultGain).coerceIn(0.03f, 1.0f)
        val safeRate = effectiveRate.coerceIn(0.85f, 1.25f)
        try {
            sp.play(soundId, scaledVol, scaledVol, 1, 0, safeRate)
        } catch (_: Throwable) {
        }
    }

    private fun playPresetInternal(
        context: Context,
        channel: UiSoundOutputChannel,
        preset: UiSoundPreset,
        volume: Float,
        rate: Float,
    ) {
        val sp = ensurePool(context.applicationContext, channel) ?: return
        val map = presetLoadedIds[channel] ?: return
        val effectivePreset = if (preset == UiSoundPreset.CUSTOM && !map.containsKey(UiSoundPreset.CUSTOM)) {
            UiSoundPreset.DECK_CLICK
        } else {
            preset
        }
        val soundId = map[effectivePreset] ?: return
        val safeVol = volume.coerceIn(0.05f, 1.0f)
        val safeRate = rate.coerceIn(0.85f, 1.25f)
        try {
            sp.play(soundId, safeVol, safeVol, 1, 0, safeRate)
        } catch (_: Throwable) {
        }
    }

    fun release() {
        synchronized(this) {
            pools.values.forEach { sp ->
                try {
                    sp.release()
                } catch (_: Throwable) {
                }
            }
            pools.clear()
            presetLoadedIds.clear()
            playerSfxLoadedIds.clear()
        }
    }
}
