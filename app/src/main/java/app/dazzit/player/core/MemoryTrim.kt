package app.dazzit.player.core

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import app.dazzit.player.hardware.LyricsRomanizer
import app.dazzit.player.ui.components.EmbeddedArtCache

/**
 * The one place that gives memory back when the app leaves the screen or the player runs low.
 * It belongs to the app, not a screen, so it also works while only the playback service is running.
 * Coil trims its own pictures.
 */
internal object MemoryTrim : ComponentCallbacks2 {
    fun install(app: Context) = app.registerComponentCallbacks(this)

    override fun onTrimMemory(level: Int) {
        EmbeddedArtCache.trim(level)
        DetailedAudioAnalyzer.trim(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) LyricsRomanizer.releaseDictionary()
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onLowMemory() = onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
}
