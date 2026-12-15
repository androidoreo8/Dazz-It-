package app.dazzit.player

import java.net.InetAddress
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class ByosTest {
    @Test fun links() {
        val root="https://raw.githubusercontent.com/user/repo/"
        assertEquals(root+"HEAD/dazzit-source.json",SourceHttp.catalog("https://github.com/user/repo.git").toString())
        assertEquals(root+"main/set/list.m3u",SourceHttp.catalog("https://github.com/user/repo/blob/main/set/list.m3u").toString())
        assertEquals(root+"main/set/dazzit-source.json",SourceHttp.catalog("https://github.com/user/repo/tree/main/set").toString())
        assertEquals("https://example.org/music",SourceHttp.catalog("https://example.org/music").toString())
    }
    @Test fun privateHosts() {
        for(raw in listOf("file:///etc","http://example.org","https://127.0.0.1","https://a:b@example.org","https://localhost","https://example.org:4443"))
            assertTrue(runCatching { SourceHttp.url(raw) }.isFailure)
        for(raw in listOf("127.0.0.1","169.254.1.2","192.168.0.1","100.64.0.2","::1","fd00::1"))
            assertFalse(SourceHttp.publicAddress(InetAddress.getByName(raw)))
    }
    @Test fun ranges() {
        assertEquals(42L,SourceHttp.rangeSize("bytes 0-41/42",0,512))
        assertTrue(runCatching { SourceHttp.rangeSize("bytes 0-41/42",1,512) }.isFailure)
        assertTrue(runCatching { SourceHttp.rangeSize("bytes 0-40/42",0,512) }.isFailure)
    }
    @Test fun cachedReadsAndSeek() {
        val bytes=ByteArray(540000){(it%251).toByte()}
        var requests=0
        val audio=RangeAudio(SourceHttp.url("https://example.org/test")) {url,range,validator->
            val start=range.substringAfter('=').substringBefore('-').toInt()
            val end=minOf(bytes.lastIndex,range.substringAfter('-').toInt())
            if(requests++>0) assertEquals("\"v1\"",validator)
            Response.Builder().request(Request.Builder().url(url).build()).protocol(Protocol.HTTP_1_1)
                .message("Partial").code(206).header("ETag","\"v1\"")
                .header("Content-Range","bytes $start-$end/${bytes.size}")
                .body(bytes.copyOfRange(start,end+1).toResponseBody()).build()
        }
        val b=ByteArray(64)
        assertEquals(64,audio.read(524270,64,b))
        assertArrayEquals(bytes.copyOfRange(524270,524334),b)
        assertEquals(4,audio.read(539996,64,b))
        assertEquals(0,audio.read(540000,64,b))
        assertEquals(64,audio.read(0,64,b))
        assertArrayEquals(bytes.copyOfRange(0,64),b)
        assertEquals(2,requests)
    }
}
