package app.dazzit.player.net

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.IDN
import java.net.InetAddress

/** The small part of the DNS message format (RFC 1035) that DNS over HTTPS (RFC 8484) needs. */
internal object DnsWire {
    const val TYPE_A = 1
    const val TYPE_AAAA = 28
    const val RCODE_OK = 0
    const val RCODE_NXDOMAIN = 3

    class Answer(val rcode: Int, val addresses: List<InetAddress>, val minTtlSeconds: Long?)

    fun query(hostname: String, type: Int): ByteArray {
        val ascii = IDN.toASCII(hostname.trimEnd('.'))
        require(ascii.isNotEmpty() && ascii.length <= 253) { "Invalid hostname" }
        val out = ByteArrayOutputStream()
        // ID 0 (cache friendly), recursion desired, one question.
        out.write(byteArrayOf(0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        for (label in ascii.split('.')) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            require(bytes.size in 1..63) { "Invalid hostname" }
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0)
        out.write(byteArrayOf(0, type.toByte(), 0, 1))
        return out.toByteArray()
    }

    fun parse(message: ByteArray, type: Int): Answer {
        var at = 0
        fun need(count: Int) {
            if (count < 0 || at + count > message.size) throw IOException("Truncated DNS reply")
        }
        fun u8(): Int {
            need(1)
            return message[at++].toInt() and 0xFF
        }
        fun u16(): Int = (u8() shl 8) or u8()
        fun skipName() {
            while (true) {
                val length = u8()
                if (length == 0) return
                if (length and 0xC0 == 0xC0) {
                    u8()
                    return
                }
                if (length > 63) throw IOException("Bad DNS name")
                need(length)
                at += length
            }
        }

        need(12)
        u16()
        val flags = u16()
        if (flags and 0x8000 == 0) throw IOException("Not a DNS reply")
        val questions = u16()
        val answers = u16()
        u16()
        u16()
        repeat(questions) {
            skipName()
            need(4)
            at += 4
        }
        val found = ArrayList<InetAddress>()
        var minTtl: Long? = null
        repeat(answers) {
            skipName()
            val recordType = u16()
            val recordClass = u16()
            val ttl = (u16().toLong() shl 16) or u16().toLong()
            val length = u16()
            need(length)
            minTtl = minOf(minTtl ?: ttl, ttl)
            val wanted = recordClass == 1 && recordType == type &&
                length == (if (type == TYPE_A) 4 else 16)
            if (wanted) found += InetAddress.getByAddress(message.copyOfRange(at, at + length))
            at += length
        }
        return Answer(flags and 0x0F, found, minTtl)
    }
}
