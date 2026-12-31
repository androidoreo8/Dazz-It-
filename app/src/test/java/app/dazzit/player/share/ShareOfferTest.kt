package app.dazzit.player.share

import java.security.KeyPairGenerator
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Test

class ShareOfferTest {
    @Test fun canonicalLinksOnly() {
        val v = "2.0.2-nightly.5"
        check(ReleaseLink.parse(ReleaseLink.publicUrl(v)) == v)
        check(ReleaseLink.parse(ReleaseLink.VIEW + v) == v)
        listOf("2.0.3-beta.10", "2.0.0/../x", "2.0.0?token=x", "2.0.0%00", "v2.0.0", "2.0.0#x").forEach {
            check(ReleaseLink.parse(ReleaseLink.VIEW + it) == null)
        }
        check(ReleaseLink.parse("https://192.0.2.1/2.0.0") == null)
    }

    @Test fun issuerPeerConsentRevocationAndExpiry() {
        val gen = KeyPairGenerator.getInstance("EC").apply { initialize(256) }
        val keys = gen.generateKeyPair()
        val other = gen.generateKeyPair()
        val peer = UUID.randomUUID()
        var now = 1000L
        var elapsed = 10L
        for (kind in OfferKind.entries) {
            val s = OfferSession(peer, kind, keys.private, { now }, { elapsed })
            check(runCatching { s.issue(false) }.isFailure)
            val link = s.issue(true)
            val p = checkNotNull(OfferPreview.verify(link, keys.public, now))
            check(p.kind == kind && peer.toString() !in link)
            check(OfferPreview.verify(link, other.public, now) == null)
            check(OfferPreview.verify(link.replace("/${kind.wire}/", if (kind == OfferKind.EQ) "/room/" else "/eq/"), keys.public, now) == null)
            check(OfferPreview.verify(link, keys.public, now + 120) == null)
            check(!s.redeem(p, peer, false) && !s.redeem(p, UUID.randomUUID(), true))
            val wins = AtomicInteger()
            List(4) { thread { if (s.redeem(p, peer, true)) wins.incrementAndGet() } }.forEach { it.join() }
            check(wins.get() == 1 && !s.redeem(p, peer, true))
            fun fresh() = checkNotNull(OfferPreview.verify(s.issue(true), keys.public, now))
            val revoked = fresh()
            s.revoke()
            check(!s.redeem(revoked, peer, true))
            val expired = fresh()
            elapsed += 120
            check(!s.redeem(expired, peer, true))
            val stale = fresh()
            s.close()
            check(!s.redeem(stale, peer, true))
        }
    }
}
