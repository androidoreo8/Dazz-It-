package app.dazzit.player

import app.dazzit.player.ui.dacLabel
import app.dazzit.player.ui.dacPeerLabels
import app.dazzit.player.ui.dacStatus
import org.junit.Test

class DacItDisplayTest {
    @Test fun incomingMetadata() {
        for (s in listOf("Host 192.0.2.4", "fe80::1", "bpa1://host")) check(app.dazzit.player.ui.dacMetadata(s, "Guest") == "Guest")
        check(app.dazzit.player.ui.dacMetadata("Disc 1: Test", "Guest") == "Disc 1: Test")
    }
    @Test fun discoveryPreservesTargetsAndDisambiguatesNames() {
        val peers = mapOf("192.0.2.1" to "Desk", "192.0.2.2" to "Desk", "::1" to "Studio")
        val labels = dacPeerLabels(peers)
        check(labels.keys == peers.keys && labels.values.toSet().size == 3)
        check(labels["::1"] == "Studio")
        check(dacPeerLabels(peers.entries.reversed().associate { it.toPair() }) == labels)
    }

    @Test fun endpointFallbacksNeverBecomeLabels() {
        for (raw in listOf("192.0.2.1", "[2001:db8::1]:8000", "fe80::1%wlan0",
            "Room 192.0.2.1", "AA:BB:CC:DD:EE:FF", "studio.local", "bpa1://test.invalid/?token=123456")) {
            check(dacLabel(raw) == "Receiver")
            check(dacStatus("Waiting for $raw") == "Waiting for sender")
            check(dacStatus("$raw · Connected") == "Sender · Connected")
            check(dacStatus("$raw · Ready") == "Sender · Ready")
        }
    }

    @Test fun safeStatesStayDistinct() {
        check(dacStatus("192.0.2.1 · 44.1 kHz") == "Sender · 44.1 kHz")
        check(dacStatus("Visible as Tablet") == "Visible as Tablet")
        check(dacStatus("Ready for PC") == "Ready for PC")
        check(dacStatus("UDP · 3 packets lost") == "UDP · 3 packets lost")
    }
}
