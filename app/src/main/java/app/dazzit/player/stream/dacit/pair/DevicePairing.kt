package app.dazzit.player.stream.dacit.pair

import android.content.Context
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec

internal data class PairProfile(val identity: PairIdentity, val peer: String?)

/** One local pairing, independent of stream preferences, excluded from Android backup. */
internal object DevicePairing {
    private const val ALIAS = "dazzit.dacit.identity.v1"
    private var latest: PairProfile? = null
    private var current: WifiProof? = null
    private val cooldown = PairCooldown()

    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "dacit-peer-v1"))

    @Synchronized fun load(context: Context): PairProfile {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!store.containsAlias(ALIAS)) {
            KeyPairGenerator.getInstance("EC", "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    // Conscrypt may supply the TLS transcript digest itself.
                    .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_NONE)
                    .build())
                generateKeyPair()
            }
        }
        val identity = PairIdentity(store.getCertificate(ALIAS) as X509Certificate, store.getKey(ALIAS, null) as PrivateKey)
        val text = try { file(context).readFully().decodeToString() } catch (_: java.io.FileNotFoundException) { null }
        val peer = text?.substringAfter(':')?.takeIf { validPin(it) && text == "${identity.pin}:$it" }
        return PairProfile(identity, peer).also { latest = it }
    }

    @Synchronized fun begin(profile: PairProfile, pin: String): WifiProof {
        check(profile === latest && current == null)
        cooldown.acquire(SystemClock.elapsedRealtime())
        return WifiProof(profile, pin).also { current = it }
    }

    @Synchronized fun end(proof: WifiProof) {
        if (current === proof) {
            current = null
            proof.close()
        }
    }

    @Synchronized fun save(context: Context, proof: WifiProof): PairProfile {
        check(current === proof)
        val profile = proof.verifiedProfile()
        val disk = file(context)
        val output = disk.startWrite()
        try {
            output.write("${profile.identity.pin}:${profile.peer}".toByteArray())
            disk.finishWrite(output)
        } catch (failure: Exception) {
            disk.failWrite(output)
            throw failure
        }
        check(disk.readFully().decodeToString() == "${profile.identity.pin}:${profile.peer}")
        latest = profile
        return profile
    }

    @Synchronized fun forget(context: Context, profile: PairProfile): PairProfile {
        check(profile === latest)
        current?.let { end(it) }
        val disk = file(context)
        disk.delete()
        check(!disk.baseFile.exists())
        return profile.copy(peer = null).also { latest = it }
    }
}
