package app.dazzit.player.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import java.io.File

/**
 * Centralized, thread-safe, self-healing factory for [EncryptedSharedPreferences].
 *
 * Eliminates 1st- and 2nd-launch cold-start crashes caused by:
 * - Concurrent Android Keystore / Tink initialization races across multiple stores on startup.
 * - Restored backup XML files whose hardware-backed master key does not exist on the device
 *   (`AEADBadTagException` / `InvalidProtocolBufferException` / `KeyStoreException`).
 * - Partially written preference files from an interrupted first boot.
 */
object SecurePrefsFactory {

    private val lock = Any()

    internal fun openWithoutReset(context: Context, fileName: String): SharedPreferences? =
        synchronized(lock) { tryOpen(context.applicationContext ?: context, fileName) }

    fun openOrNull(
        context: Context,
        fileName: String,
    ): SharedPreferences? {
        val appContext = context.applicationContext ?: context
        return synchronized(lock) {
            tryOpen(appContext, fileName)
                ?: run {
                    // Self-heal corrupted preference file and retry once cleanly.
                    // The master key is shared. Deleting it would also destroy other stores.
                    purgeCorruptedStore(appContext, fileName)
                    tryOpen(appContext, fileName)
                }
        }
    }

    private fun tryOpen(context: Context, fileName: String): SharedPreferences? =
        try {
            val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
            EncryptedSharedPreferences.create(
                fileName,
                masterKeyAlias,
                context,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (_: Throwable) {
            null
        }

    private fun purgeCorruptedStore(
        context: Context,
        fileName: String,
    ) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                context.deleteSharedPreferences(fileName)
            } else {
                context.getSharedPreferences(fileName, Context.MODE_PRIVATE).edit().clear().commit()
                val prefsFile = File(context.applicationInfo.dataDir, "shared_prefs/$fileName.xml")
                if (prefsFile.exists()) prefsFile.delete()
            }
        }
    }
}
