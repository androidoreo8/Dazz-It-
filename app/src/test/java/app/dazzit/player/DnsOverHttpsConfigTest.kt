package app.dazzit.player

import app.dazzit.player.core.DnsOverHttpsConfig
import app.dazzit.player.core.DnsOverHttpsPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DnsOverHttpsConfigTest {
    @Test
    fun defaultsToDisabledCloudflareOptIn() {
        val config = DnsOverHttpsConfig()
        assertFalse(config.enabled)
        assertEquals(DnsOverHttpsPreset.CLOUDFLARE, config.preset)
        assertEquals("", config.customUrl)
        assertTrue(config.isValid())
        assertNull(config.resolvedEndpointOrNull())
        assertTrue(config.bootstrapIps().isEmpty())
    }

    @Test
    fun builtInPresetsValidateAndExposeBootstrapIpsWhenEnabled() {
        val builtIns = listOf(
            DnsOverHttpsPreset.CLOUDFLARE to "https://cloudflare-dns.com/dns-query",
            DnsOverHttpsPreset.QUAD9 to "https://dns.quad9.net/dns-query",
            DnsOverHttpsPreset.ADGUARD to "https://dns.adguard-dns.com/dns-query",
        )
        for ((preset, expectedUrl) in builtIns) {
            val url = preset.endpointUrl!!
            assertEquals(expectedUrl, DnsOverHttpsConfig.validateEndpointUrl(url))

            val disabled = DnsOverHttpsConfig(enabled = false, preset = preset)
            assertNull(disabled.resolvedEndpointOrNull())
            assertTrue(disabled.bootstrapIps().isEmpty())
            assertTrue(disabled.isValid())

            val enabled = DnsOverHttpsConfig(enabled = true, preset = preset)
            assertEquals(expectedUrl, enabled.resolvedEndpointOrNull())
            assertTrue(enabled.bootstrapIps().isNotEmpty())
            assertTrue(enabled.isValid())
        }

        assertNull(DnsOverHttpsPreset.CUSTOM.endpointUrl)
        assertTrue(DnsOverHttpsPreset.CUSTOM.bootstrapIps.isEmpty())
    }

    @Test
    fun normalizesValidCustomEndpoints() {
        assertEquals(
            "https://dns.example.com/dns-query",
            DnsOverHttpsConfig.validateEndpointUrl("  https://DNS.Example.COM:443/dns-query/  "),
        )
        assertEquals(
            "https://dns.example.com:8443/custom/path",
            DnsOverHttpsConfig.validateEndpointUrl("https://dns.example.com:8443/custom/path///"),
        )
        assertEquals(
            "https://dns.example.com",
            DnsOverHttpsConfig.validateEndpointUrl("https://dns.example.com/"),
        )
        assertEquals(
            "https://[2606:4700:4700::1111]/dns-query",
            DnsOverHttpsConfig.validateEndpointUrl("https://[2606:4700:4700::1111]/dns-query"),
        )
        assertEquals(
            "https://[2606:4700:4700::1111]:8443/dns-query",
            DnsOverHttpsConfig.validateEndpointUrl("https://[2606:4700:4700::1111]:8443/dns-query"),
        )
        assertEquals(
            "https://192.168.1.2/dns-query",
            DnsOverHttpsConfig.validateEndpointUrl("https://192.168.1.2/dns-query"),
        )
    }

    @Test
    fun rejectsUnsafeOrMalformedCustomEndpoints() {
        val invalid = listOf(
            "",
            "   ",
            "dns.example.com/dns-query",
            "//dns.example.com/dns-query",
            "http://cloudflare-dns.com/dns-query",
            "http://127.0.0.1/dns-query",
            "ftp://dns.example.com/dns-query",
            "dns://dns.example.com/dns-query",
            "https://user:pass@dns.example.com/dns-query",
            "https://user@dns.example.com/dns-query",
            "https://@dns.example.com/dns-query",
            "https://user%3Apass@dns.example.com/dns-query",
            "https://dns.example.com/dns-query?name=example.com",
            "https://dns.example.com/dns-query?",
            "https://dns.example.com/dns-query#section",
            "https://dns.example.com/dns-query#",
            "https://dns.example.com/dns query",
            "https://dns.example.com/dns\nquery",
            "https://",
            "https:///dns-query",
            "https://dns.example.com:/dns-query",
            "https://dns.example.com:0/dns-query",
            "https://dns.example.com:65536/dns-query",
            "https://dns.example.com:abc/dns-query",
            "https://0.0.0.0/dns-query",
            "https://[::]/dns-query",
            "https://.dns.example.com/dns-query",
            "https://dns.example.com./dns-query",
            "https://dns..example.com/dns-query",
            "https://dns.example.com/../secret",
            "https://dns.example.com\\dns-query",
            "https://dns.example.com/a\\b",
        )
        for (url in invalid) {
            assertNull("Expected null for '$url'", DnsOverHttpsConfig.normalizedOrNull(url))
            assertThrowsIllegalArg("Expected rejection for '$url'") {
                DnsOverHttpsConfig.validateEndpointUrl(url)
            }
        }
    }

    @Test
    fun customPresetConfigResolvesOnlyWhenEnabledAndValid() {
        val validEnabled = DnsOverHttpsConfig(
            enabled = true,
            preset = DnsOverHttpsPreset.CUSTOM,
            customUrl = "https://DNS.Example.org:443/dns-query/",
        )
        assertTrue(validEnabled.isValid())
        assertEquals("https://dns.example.org/dns-query", validEnabled.resolvedEndpointOrNull())
        assertTrue(validEnabled.bootstrapIps().isEmpty())

        val invalidEnabled = DnsOverHttpsConfig(
            enabled = true,
            preset = DnsOverHttpsPreset.CUSTOM,
            customUrl = "http://dns.example.org/dns-query",
        )
        assertFalse(invalidEnabled.isValid())
        assertNull(invalidEnabled.resolvedEndpointOrNull())

        val invalidDisabled = invalidEnabled.copy(enabled = false)
        assertTrue(invalidDisabled.isValid())
        assertNull(invalidDisabled.resolvedEndpointOrNull())
    }

    private fun assertThrowsIllegalArg(message: String, block: () -> Unit) {
        try {
            block()
            throw AssertionError(message)
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }
}
