package app.dazzit.player.share

import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.util.Base64
import java.util.UUID

/** V1 QR and Android VIEW links. Private payloads never travel in the URI. */
internal enum class OfferKind(val wire: String) {
    ROOM("room"), PAIR("pair"), CONTROL("control"), MATCH("match"), SCORE("score"),
    PRESSING("pressing"), RANKING("ranking"), POSTER("poster"), EQ("eq"), LAYOUT("layout"),
    ALBUM("album"), PLAYLIST("playlist"), SETTINGS("settings"), DRAW("draw"), FILE("file")
}

internal object ReleaseLink {
    const val BASE = "https://github.com/androidoreo8/Dazz-It-/releases/tag/v"
    const val VIEW = "dazzit-music://share/v1/release/"
    private val version = Regex("""(?:0|[1-9][0-9]{0,5})(?:\.(?:0|[1-9][0-9]{0,5})){2}(?:-(?:nightly|beta)\.[1-9])?""")

    fun parse(raw: String): String? {
        if (raw.length > 128) return null
        val value = when {
            raw.startsWith(BASE) -> raw.removePrefix(BASE)
            raw.startsWith(VIEW) -> raw.removePrefix(VIEW)
            else -> return null
        }
        return value.takeIf { version.matches(it) }
    }

    fun publicUrl(value: String): String {
        require(version.matches(value))
        return BASE + value
    }
}

/** Only an authenticated session may supply the verification key. Never trust a key from a QR. */
internal class OfferPreview private constructor(
    val kind: OfferKind, val id: UUID, val expires: Long, internal val link: String,
) {
    companion object {
        const val PREFIX = "dazzit-music://share/v1/offer/"
        const val TTL = 120L

        fun verify(link: String, pinnedSessionKey: PublicKey, now: Long): OfferPreview? {
            if (link.length !in 120..320 || !link.startsWith(PREFIX)) return null
            return runCatching {
                val parts = link.removePrefix(PREFIX).split('/')
                require(parts.size == 4)
                val kind = OfferKind.entries.single { it.wire == parts[0] }
                val id = UUID.fromString(parts[1])
                require(id.toString() == parts[1] && id.version() == 4)
                val expiry = parts[2].toLong()
                require(now >= 0 && expiry > now && expiry - now <= TTL && expiry.toString() == parts[2])
                val signature = Base64.getUrlDecoder().decode(parts[3])
                require(Base64.getUrlEncoder().withoutPadding().encodeToString(signature) == parts[3])
                require(Signature.getInstance("SHA256withECDSA").run {
                    initVerify(pinnedSessionKey)
                    update(link.substringBeforeLast('/').toByteArray())
                    verify(signature)
                })
                OfferPreview(kind, id, expiry, link)
            }.getOrNull()
        }
    }
}

/**
 * Sender-side session only. Bind to one authenticated peer and one approved capability.
 * A new offer supersedes the previous one. Closing the session invalidates all outstanding IDs.
 * Redemption authorizes a preview exchange only, never installation, playback or import.
 */
internal class OfferSession(
    private val peer: UUID,
    private val kind: OfferKind,
    private val signingKey: PrivateKey,
    private val wallSeconds: () -> Long,
    private val elapsedSeconds: () -> Long,
) : AutoCloseable {
    private var active: String? = null
    private var issued = 0L
    private var started = 0L
    private var closed = false

    @Synchronized fun issue(senderApproved: Boolean): String {
        check(!closed && senderApproved)
        issued = wallSeconds()
        started = elapsedSeconds()
        active = null
        val body = "${OfferPreview.PREFIX}${kind.wire}/${UUID.randomUUID()}/${Math.addExact(issued, OfferPreview.TTL)}"
        val sig = Signature.getInstance("SHA256withECDSA").run {
            initSign(signingKey)
            update(body.toByteArray())
            sign()
        }
        return "$body/${Base64.getUrlEncoder().withoutPadding().encodeToString(sig)}".also { active = it }
    }

    @Synchronized fun redeem(preview: OfferPreview, authenticatedPeer: UUID, recipientApproved: Boolean): Boolean {
        if (closed || !recipientApproved || peer != authenticatedPeer || active != preview.link) return false
        active = null
        return wallSeconds() in issued until preview.expires &&
            elapsedSeconds() - started in 0L until OfferPreview.TTL
    }

    @Synchronized fun revoke() { active = null }
    @Synchronized override fun close() { closed = true; active = null }
}
