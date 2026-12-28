package app.dazzit.player.net

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import okhttp3.OkHttpClient

/**
 * Runs before any screen, service or receiver, so the Secure DNS choice is in place
 * before the first request. Provides no data.
 */
class NetworkInitProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        val app = context?.applicationContext ?: return true
        runCatching { SecureDns.load(app) }
        runCatching {
            Coil.setImageLoader(
                ImageLoaderFactory {
                    ImageLoader.Builder(app)
                        .okHttpClient { OkHttpClient.Builder().dns(SecureDns).build() }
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
