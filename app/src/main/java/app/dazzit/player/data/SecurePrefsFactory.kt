package app.dazzit.player.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import java.io.File
import java.security.KeyStore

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

    fun openOrNull(
        context: Context,
        fileName: String,
    ): SharedPreferences? {
        val appContext = context.applicationContext ?: context
        return synchronized(lock) {
            tryOpen(appContext, fileName)
                ?: run {
                    // Self-heal corrupted preference file and retry once cleanly.
                    purgeCorruptedStore(appContext, fileName, resetMasterKey = false)
                    tryOpen(appContext, fileName)
                }
                ?: run {
                    // If the Keystore master key itself was invalidated, reset alias + file once.
                    purgeCorruptedStore(appContext, fileName, resetMasterKey = true)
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

    internal fun purgeCorruptedStore(
        context: Context,
        fileName: String,
        resetMasterKey: Boolean,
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
        if (resetMasterKey) {
            runCatching {
                val ks = KeyStore.getInstance("AndroidKeyStore")
                ks.load(null)
                if (ks.containsAlias(MasterKeys.AES256_GCM_SPEC.keystoreAlias)) {
                    ks.deleteEntry(MasterKeys.AES256_GCM_SPEC.keystoreAlias)
                }
            }
        }
    }
}
