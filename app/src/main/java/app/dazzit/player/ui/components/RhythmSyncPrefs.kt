package app.dazzit.player.ui.components

import android.content.Context
import androidx.core.content.edit

/**
 * Optional global sync offsets for `dazu!` and `dazhu` (both default to `0 ms` so existing
 * timing is completely unchanged unless the user explicitly adjusts them).
 */
object RhythmSyncPrefs {
    private const val PREFS_NAME = "dazzit_rhythm_sync_prefs"
    private const val KEY_DAZU_OFFSET_MS = "dazu_global_offset_ms"
    private const val KEY_DAZHU_OFFSET_MS = "dazhu_global_offset_ms"
    const val MIN_OFFSET_MS = -500
    const val MAX_OFFSET_MS = 500

    fun loadDazuOffsetMs(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_DAZU_OFFSET_MS, 0)
            .coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS)

    fun saveDazuOffsetMs(context: Context, offsetMs: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putInt(KEY_DAZU_OFFSET_MS, offsetMs.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS))
        }
    }

    fun loadDazhuOffsetMs(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_DAZHU_OFFSET_MS, 0)
            .coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS)

    fun saveDazhuOffsetMs(context: Context, offsetMs: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putInt(KEY_DAZHU_OFFSET_MS, offsetMs.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS))
        }
    }
}
