package app.dazzit.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.system.ErrnoException
import android.system.OsConstants
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import uniffi.dazzit_core.SourceCatalog
import uniffi.dazzit_core.parseSourceCatalog
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Network policy is shared by catalog, redirect and audio requests. */
internal object SourceHttp {
    fun publicAddress(ip:InetAddress):Boolean {
        if(ip.isAnyLocalAddress || ip.isLoopbackAddress || ip.isLinkLocalAddress ||
            ip.isSiteLocalAddress || ip.isMulticastAddress) return false
        val b=ip.address.map {it.toInt() and 255}
        if(b.size==16) return b[0] in 32..63 && !(b[0]==32 && b[1]==2)
        return b[0] in 1..223 && !(b[0]==100 && b[1] in 64..127) &&
            !(b[0]==198 && b[1] in 18..19) && !(b[0]==192 && b[1]==0 && b[2]==0)
    }
    fun url(raw:String):HttpUrl {
        require(raw.startsWith("https://") && raw.length<=4096 && raw.none {it.isWhitespace() || it.isISOControl() || it=='\\'})
        val u=raw.toHttpUrl()
        require(u.port==443 && u.username.isEmpty() && u.password.isEmpty() && u.fragment==null)
        require(u.host.contains('.') && u.host.last().isLetter() && !u.host.endsWith(".local"))
        return u
    }
    fun catalog(raw:String):HttpUrl {
        val u=url(raw.trim())
        if(u.host!="github.com" && u.host!="www.github.com") return u
        val p=u.encodedPathSegments.filter {it.isNotBlank()}
        require(p.size>=2) {"Specify repository owner and name"}
        val root="https://raw.githubusercontent.com/"+p[0]+"/"+p[1].removeSuffix(".git")+"/"
        return url(root+when {
            p.size==2 -> "HEAD/dazzit-source.json"
            p.size>=5 && p[2] in listOf("blob","raw") -> p.drop(3).joinToString("/")
            p.size>=4 && p[2]=="tree" -> p.drop(3).joinToString("/")+"/dazzit-source.json"
            else -> error("Choose a repository, folder or GitHub file")
        })
    }
    private val client by lazy {
        OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY)
            .dns(object:okhttp3.Dns {
                override fun lookup(hostname:String):List<InetAddress> {
                val ips=InetAddress.getAllByName(hostname).toList()
                if(ips.isEmpty() || !ips.all(::publicAddress)) throw UnknownHostException("Public hosts only")
                return ips
                }
            }).followRedirects(false).followSslRedirects(false)
            .connectTimeout(8,TimeUnit.SECONDS).readTimeout(12,TimeUnit.SECONDS)
            .build()
    }
    fun open(initial:HttpUrl,range:String?=null,validator:String?=null):Response {
        var target=initial
        repeat(5) {
            val request=Request.Builder().url(target).header("Accept-Encoding","identity")
                .header("User-Agent","Dazz-It/0.1 (https://github.com/androidoreo8/Dazz-It-)")
            if(range!=null) request.header("Range",range)
            if(validator!=null) request.header("If-Range",validator)
            val call=client.newCall(request.build())
            call.timeout().timeout(if(range==null) 20L else 40L,TimeUnit.SECONDS)
            val response=call.execute()
            if(!response.isRedirect) return response
            response.use {
                val dest=it.header("Location")?.let(target::resolve) ?: error("Missing redirect")
                target=url(dest.toString())
            }
        }
        error("Too many redirects")
    }
    fun rangeSize(header:String?,start:Long,end:Long):Long {
        val m=Regex("bytes (\\d+)-(\\d+)/(\\d+)").matchEntire(header.orEmpty()) ?: error("Invalid Content-Range")
        val size=m.groupValues[3].toLong()
        require(size in 1..(16L shl 30) && start in 0 until size && m.groupValues[1].toLong()==start &&
            m.groupValues[2].toLong()==minOf(end,size-1)) {"Mismatched audio range"}
        return size
    }
}

/** Two bounded windows. Network reads happen on the proxy worker, never an audio callback. */
internal class RangeAudio(private val url:HttpUrl,
    private val fetch:(HttpUrl,String,String?)->Response={u,r,v->SourceHttp.open(u,r,v)}) {
    private val chunks=object:LinkedHashMap<Long,ByteArray>(3,0.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Long,ByteArray>?)=size>2
    }
    var length=0L
        private set
    private var validator:String?=null
    private val block=512*1024
    private fun window(start:Long):ByteArray {
        chunks[start]?.let {return it}
        val end=start+block-1
        fetch(url,"bytes=$start-$end",validator).use { r ->
            check(r.code==206) {"Source must support byte ranges (HTTP ${r.code})"}
            val size=SourceHttp.rangeSize(r.header("Content-Range"),start,end)
            val tag=r.header("ETag")?.takeUnless {it.startsWith("W/")} ?: r.header("Last-Modified")
            if(length==0L) {length=size;validator=tag}
            check(length==size && validator==tag) {"Source changed during playback"}
            val bytes=ByteArray(minOf(size-start,block.toLong()).toInt())
            java.io.DataInputStream(checkNotNull(r.body).byteStream()).readFully(bytes)
            chunks[start]=bytes
            return bytes
        }
    }
    fun read(offset:Long,size:Int,data:ByteArray):Int {
        require(offset>=0 && size in 0..data.size)
        if(length==0L) window(0)
        var n=0
        while(n<size && offset+n<length) {
            val pos=offset+n
            val start=pos/block*block
            val buf=window(start)
            val from=(pos-start).toInt()
            val count=minOf(size-n,buf.size-from)
            buf.copyInto(data,n,from,from+count)
            n+=count
        }
        return n
    }
    fun descriptor(context:Context):ParcelFileDescriptor {
        window(0)
        val thread=HandlerThread("DazzIt-range").apply {start()}
        val callback=object:ProxyFileDescriptorCallback() {
            override fun onGetSize()=length
            override fun onRead(offset:Long,size:Int,data:ByteArray):Int=try {
                read(offset,size,data)
            } catch(_:Exception) {throw ErrnoException("BYOS read",OsConstants.EIO)}
            override fun onRelease(){chunks.clear();thread.quitSafely()}
        }
        return try {
            context.getSystemService(StorageManager::class.java).openProxyFileDescriptor(
                ParcelFileDescriptor.MODE_READ_ONLY,callback,Handler(thread.looper))
        } catch(e:Exception) {thread.quitSafely();throw e}
    }
}

internal class Byos(context:Context) {
    private val prefs=context.applicationContext.getSharedPreferences("byos-v1",0)
    data class Source(val id:String,val origin:String,val catalog:SourceCatalog)
    class Preview internal constructor(val source:Source,internal val body:String)
    private fun parse(origin:String,body:String):Source {
        val catalog=parseSourceCatalog(body)
        catalog.tracks.forEach {SourceHttp.url(it.url)}
        return Source(UUID.nameUUIDFromBytes(origin.toByteArray()).toString(),origin,catalog)
    }
    suspend fun preview(link:String)=withContext(Dispatchers.IO) {
        val origin=SourceHttp.catalog(link)
        val body=SourceHttp.open(origin).use {
            if(it.code==404) error("No catalog found. Link a dazzit-source.json or M3U file.")
            check(it.code==200) {"Catalog HTTP ${it.code}"}
            val source=checkNotNull(it.body).source()
            require(!source.request(1048577L)) {"Catalog exceeds 1 MiB"}
            source.readByteArray().decodeToString(throwOnInvalidSequence=true)
        }
        Preview(parse(origin.toString(),body),body)
    }
    suspend fun install(preview:Preview)=withContext(Dispatchers.IO) {
        val s=preview.source
        check(prefs.edit().putString(s.id,s.origin+"\n"+preview.body).commit())
        s
    }
    suspend fun list()=withContext(Dispatchers.IO) {
        prefs.all.values.filterIsInstance<String>().mapNotNull {
            runCatching {parse(it.substringBefore('\n'),it.substringAfter('\n'))}.getOrNull()
        }
    }
    suspend fun remove(id:String)=withContext(Dispatchers.IO) {prefs.edit().remove(id).commit()}
    fun item(source:Source,index:Int):Uri {
        val track=source.catalog.tracks[index]
        val key=UUID.nameUUIDFromBytes(track.url.toByteArray())
        return Uri.Builder().scheme("byos").authority(source.id).appendPath(index.toString())
            .appendPath(key.toString()).appendPath(track.title).build()
    }
    fun open(context:Context,uri:Uri):ParcelFileDescriptor {
        val id=checkNotNull(uri.authority)
        val data=prefs.getString(id,null) ?: error("Source removed")
        val source=parse(data.substringBefore('\n'),data.substringAfter('\n'))
        val index=uri.pathSegments.first().toInt()
        require(item(source,index)==uri) {"Source changed. Choose the track again."}
        return RangeAudio(SourceHttp.url(source.catalog.tracks[index].url)).descriptor(context)
    }
}
