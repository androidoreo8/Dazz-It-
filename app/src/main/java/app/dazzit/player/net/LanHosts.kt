package app.dazzit.player.net

import java.util.Locale

/** Names and addresses that only the local network (or the device) can answer. */
object LanHosts {
    private val LOCAL_SUFFIXES = listOf(
        ".local", ".localhost", ".localdomain", ".lan", ".home", ".home.arpa",
        ".internal", ".intranet", ".fritz.box", ".ts.net",
    )

    private val IPV4 = Regex("""^(25[0-5]|2[0-4]\d|1?\d?\d)(\.(25[0-5]|2[0-4]\d|1?\d?\d)){3}$""")

    fun isIpLiteral(host: String): Boolean {
        val bare = host.removePrefix("[").removeSuffix("]")
        // A hostname can never contain a colon, so any colon means IPv6.
        return ':' in bare || IPV4.matches(bare)
    }

    /** True when the normal system resolver must be used, even with Secure DNS on. */
    fun usesSystemDns(host: String): Boolean {
        if (isIpLiteral(host)) return true
        val name = host.trim().trimEnd('.').lowercase(Locale.US)
        if ('.' !in name) return true
        return LOCAL_SUFFIXES.any { name.endsWith(it) }
    }
}
