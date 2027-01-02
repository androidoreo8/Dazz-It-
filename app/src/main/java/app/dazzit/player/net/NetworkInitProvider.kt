package app.dazzit.player.net

import app.dazzit.player.stream.YoutubeAddOn
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import app.dazzit.player.core.LowEndChipsetProfile
import app.dazzit.player.core.MemoryTrim
import app.dazzit.player.data.StorageCleanup
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.memory.MemoryCache
import okhttp3.OkHttpClient

/**
 * Runs before any screen, service or receiver, so the Secure DNS choice is in place
 * before the first request. Also starts the app-wide memory and storage care. Provides no data.
 */
class NetworkInitProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        val app = context?.applicationContext ?: return true
        runCatching { SecureDns.load(app) }
        YoutubeAddOn.attach(app)
        runCatching { MemoryTrim.install(app) }
        runCatching { StorageCleanup.schedule(app) }
        runCatching {
            Coil.setImageLoader(
                ImageLoaderFactory {
                    ImageLoader.Builder(app)
                        .okHttpClient { OkHttpClient.Builder().dns(SecureDns).build() }
                        .apply {
                            // Coil takes a fifth of the app's memory by default. Covers here have their own cache too.
                            if (LowEndChipsetProfile.detect(app).isWeakChipset) {
                                memoryCache { MemoryCache.Builder(app).maxSizePercent(0.12).build() }
                            }
                        }
                        .build()
                },
            )
        }
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
