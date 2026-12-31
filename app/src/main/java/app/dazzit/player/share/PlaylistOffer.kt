package app.dazzit.player.share

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale

/** Public, reusable matching hints. A code is not proof of ownership or of sender identity. */
internal class PlaylistOffer private constructor(
    private val salt: ByteArray,
    private val keys: List<String>,
) {
    val count get() = keys.size
    val link get() = PREFIX + encode(salt) + keys.joinToString("")

    /** Order and repeats are meaningful. Ambiguous local copies are never picked automatically. */
    fun <T : Any> resolve(candidates: List<T>, tags: (T) -> Tags): List<T> {
        val requested = keys.toSet()
        val index = HashMap<String, T?>()
        val digest = MessageDigest.getInstance("SHA-256")
        for (item in candidates) {
            val key = tags(item).key(digest, salt) ?: continue
            if (key in requested) index[key] = if (key in index) null else item
        }
        return keys.mapNotNull(index::get)
    }

    class Tags(val title: String, val artist: String, val album: String, val durationMs: Long) {
        internal fun key(digest: MessageDigest, salt: ByteArray): String? {
            if (durationMs <= 0 || title.isBlank() || artist.isBlank()) return null
            val fields = listOf(title, artist, album)
            if (fields.any { it.length > 512 || '\u0000' in it }) return null
            digest.update(salt)
            for (field in fields) {
                digest.update(field.trim().lowercase(Locale.ROOT).toByteArray())
                digest.update(0.toByte())
            }
            return encode(digest.digest(durationMs.toString().toByteArray()).copyOf(12))
        }
    }

    companion object {
        private const val PREFIX = "dazzit-music://share/v1/playlist/"
        private const val WIDTH = 16 // 12 bytes per field, unpadded URL-safe Base64
        const val LIMIT = 32
        private val alphabet = Regex("[A-Za-z0-9_-]+")
        private fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        fun create(tags: List<Tags>): PlaylistOffer? {
            if (tags.size !in 1..LIMIT) return null
            val salt = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val digest = MessageDigest.getInstance("SHA-256")
            return PlaylistOffer(salt, tags.map { it.key(digest, salt) ?: return null })
        }

        fun parse(raw: String): PlaylistOffer? {
            if (!raw.startsWith(PREFIX) || raw.length > PREFIX.length + WIDTH * (LIMIT + 1)) return null
            val body = raw.removePrefix(PREFIX)
            if (body.length < WIDTH * 2 || body.length % WIDTH != 0 || !alphabet.matches(body)) return null
            return PlaylistOffer(Base64.getUrlDecoder().decode(body.take(WIDTH)), body.drop(WIDTH).chunked(WIDTH))
        }
    }
}
