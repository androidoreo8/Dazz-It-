package app.dazzit.player.core

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject

data class AlbumTagOverride(
    val albumTitle: String,
    val albumArtist: String,
    val year: String = "",
    val genre: String = "",
)

/**
 * Non-destructive manual album-level tag overrides stored in SharedPreferences.
 * Allows editing album title, album artist, year, and genre safely without mutating source FLAC/DSD files.
 */
object AlbumTagOverridesStore {
    private const val PREFS = "dazzit_album_tag_overrides"
    private const val KEY_MAP = "overrides_json"

    fun loadAll(context: Context): Map<String, AlbumTagOverride> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MAP, "{}").orEmpty()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                obj.keys().forEach { key ->
                    val o = obj.optJSONObject(key) ?: return@forEach
                    put(
                        key,
                        AlbumTagOverride(
                            albumTitle = o.optString("albumTitle"),
                            albumArtist = o.optString("albumArtist"),
                            year = o.optString("year"),
                            genre = o.optString("genre"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun save(context: Context, albumKey: String, override: AlbumTagOverride) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val obj = runCatching { JSONObject(prefs.getString(KEY_MAP, "{}").orEmpty()) }.getOrDefault(JSONObject())
        obj.put(
            albumKey,
            JSONObject()
                .put("albumTitle", override.albumTitle.trim())
                .put("albumArtist", override.albumArtist.trim())
                .put("year", override.year.trim())
                .put("genre", override.genre.trim()),
        )
        prefs.edit { putString(KEY_MAP, obj.toString()) }
    }

    fun remove(context: Context, albumKey: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val obj = runCatching { JSONObject(prefs.getString(KEY_MAP, "{}").orEmpty()) }.getOrDefault(JSONObject())
        obj.remove(albumKey)
        prefs.edit { putString(KEY_MAP, obj.toString()) }
    }
}
