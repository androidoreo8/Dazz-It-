package app.dazzit.player.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import uniffi.dazzit_core.syncIdentity

/** Separate from audio streaming trust. Never export this file or the wrapping key. */
internal object ProfileKeys {
    private const val ALIAS = "dazzit.profile.v1"
    private const val PROVIDER = "AndroidKeyStore"
    private const val IV = 12
    private const val IDENTITY = 64
    private const val PIN = 32
    private const val MAX_PEERS = 16

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create)
        val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        val spec = KeyGenParameterSpec.Builder(ALIAS, purposes)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply {
            init(spec)
        }.generateKey()
    }

    private fun save(file: AtomicFile, clear: ByteArray) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        val iv = cipher.iv
        check(iv.size == IV)
        val sealed = iv + cipher.doFinal(clear)
        val stream = file.startWrite()
        try {
            stream.write(sealed)
            file.finishWrite(stream)
        } catch (failure: Exception) {
            file.failWrite(stream)
            throw failure
        }
        check(file.readFully().contentEquals(sealed))
    }

    private fun load(file: AtomicFile): ByteArray {
        val sealed = try {
            file.openRead().use { input ->
                val length = input.channel.size()
                check(length in (IV + IDENTITY + 16).toLong()..(IV + IDENTITY + 16 + MAX_PEERS * PIN).toLong())
                java.io.DataInputStream(input).run { ByteArray(length.toInt()).also { readFully(it) } }
            }
        } catch (failure: FileNotFoundException) {
            if (file.baseFile.exists()) throw failure
            val bytes = checkNotNull(syncIdentity())
            try {
                check(bytes.size == IDENTITY)
                save(file, bytes)
                return bytes
            } catch (error: Throwable) {
                bytes.fill(0)
                throw error
            }
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, sealed, 0, IV))
        return cipher.doFinal(sealed, IV, sealed.size - IV)
    }

    @Synchronized private fun <T> access(
        context: Context,
        block: (ByteArray, MutableList<ByteArray>) -> T,
    ): T {
        val file = AtomicFile(File(context.noBackupFilesDir, "profile-keys-v1"))
        val bytes = load(file)
        val identity = bytes.copyOfRange(0, IDENTITY)
        try {
            check((bytes.size - IDENTITY) % PIN == 0)
            val peers = (IDENTITY until bytes.size step PIN).mapTo(mutableListOf()) {
                bytes.copyOfRange(it, it + PIN)
            }
            val result = block(identity, peers)
            check(peers.size <= MAX_PEERS)
            val updated = ByteArray(IDENTITY + peers.size * PIN)
            try {
                identity.copyInto(updated)
                peers.forEachIndexed { i, pin -> pin.copyInto(updated, IDENTITY + i * PIN) }
                if (!updated.contentEquals(bytes)) save(file, updated)
            } finally {
                updated.fill(0)
            }
            return result
        } finally {
            bytes.fill(0)
            identity.fill(0)
        }
    }

    fun peers(context: Context): List<ByteArray> = access(context) { _, pins -> pins.toList() }

    fun <T> open(context: Context, peer: ByteArray?, block: (ByteArray) -> T): T =
        access(context) { identity, pins ->
            check(peer == null || pins.any { it.contentEquals(peer) })
            block(identity)
        }

    /** Both devices reach the same answer, so nobody has to choose who goes first. */
    fun hosts(context: Context, peer: ByteArray): Boolean = open(context, peer) { identity ->
        val own = identity.copyOfRange(IDENTITY - PIN, IDENTITY)
        val at = own.indices.first { own[it] != peer[it] }
        own[at].toUByte() < peer[at].toUByte()
    }

    fun remember(context: Context, peer: ByteArray) = access(context) { _, pins ->
        require(peer.size == PIN)
        if (pins.none { it.contentEquals(peer) }) pins.add(peer.copyOf())
        Unit
    }

    fun forget(context: Context, peer: ByteArray) = access(context) { _, pins ->
        pins.removeAll { it.contentEquals(peer) }
    }
}
