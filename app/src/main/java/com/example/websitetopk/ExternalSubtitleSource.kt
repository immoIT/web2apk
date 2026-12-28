package com.example.websitetopk

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/** On-device, bounded subtitle ingestion. Never sends local files to Bolt's server. */
internal object ExternalSubtitleSource {
    const val MAX_BYTES=8*1024*1024
    private const val MAX_REDIRECTS=5
    fun checkedUrl(value:String):URL {
        val raw=value.trim()
        require(raw.length in 1..4096){"Enter a valid HTTPS subtitle link."}
        val uri=runCatching{URI(raw)}.getOrElse{throw IllegalArgumentException("Enter a valid HTTPS subtitle link.")}
        require(uri.scheme.equals("https",true)&&!uri.host.isNullOrBlank()&&uri.rawUserInfo==null&&uri.rawFragment==null){
            "Use a direct HTTPS subtitle link without embedded credentials."
        }
        return uri.toURL()
    }
    fun read(input:InputStream,declaredLength:Long=-1):ByteArray {
        require(declaredLength<0||declaredLength<=MAX_BYTES){"Subtitle file exceeds 8 MB."}
        val result=ByteArrayOutputStream()
        val buffer=ByteArray(8192)
        while(true){
            if(Thread.currentThread().isInterrupted)throw InterruptedIOException("Subtitle selection cancelled.")
            val n=input.read(buffer)
            if(n<0)break
            require(result.size()+n<=MAX_BYTES){"Subtitle file exceeds 8 MB."}
            result.write(buffer,0,n)
        }
        val bytes=result.toByteArray()
        require(bytes.isNotEmpty()&&(declaredLength<0||declaredLength==bytes.size.toLong())){"Empty or incomplete subtitle file."}
        return bytes
    }
    fun safeName(raw:String):String=raw.substringAfterLast('/').substringAfterLast('\\')
        .replace(Regex("[\\p{Cntrl}]"),"").trim().take(120).ifBlank{"External subtitle"}
    fun digest(value:ByteArray):String=MessageDigest.getInstance("SHA-256").digest(value)
        .joinToString(""){String.format(Locale.ROOT,"%02x",it.toInt() and 255)}
    fun externalId(bytes:ByteArray)="external:"+digest(bytes)
    data class Download(val name:String,val bytes:ByteArray)
    /** Follow only bounded HTTPS redirects. Do not pass session headers or log URL tokens. */
    fun download(value:String):Download {
        var url=checkedUrl(value)
        repeat(MAX_REDIRECTS+1){attempt->
            if(Thread.currentThread().isInterrupted)throw InterruptedIOException("Subtitle selection cancelled.")
            val conn=url.openConnection() as HttpURLConnection
            try{
                conn.instanceFollowRedirects=false
                conn.useCaches=false
                conn.connectTimeout=12_000;conn.readTimeout=20_000
                conn.setRequestProperty("Accept","text/plain, text/vtt, application/x-subrip, application/octet-stream, */*")
                conn.setRequestProperty("Accept-Encoding","identity")
                conn.setRequestProperty("User-Agent","BoltDownloaderAndroid/1.7")
                val code=conn.responseCode
                if(code in listOf(301,302,303,307,308)){
                    require(attempt<MAX_REDIRECTS){"Too many subtitle redirects."}
                    val location=conn.getHeaderField("Location")?:error("Subtitle redirect has no destination.")
                    url=checkedUrl(URL(url,location).toString())
                }else{
                    require(code==200){"Subtitle link returned HTTP $code."}
                    val contentType=conn.contentType.orEmpty().lowercase(Locale.ROOT)
                    require(!contentType.contains("text/html")&&!contentType.contains("application/xhtml")){"Use a direct subtitle file link, not a web page."}
                    val bytes=conn.inputStream.use{read(it,conn.contentLengthLong)}
                    return Download(safeName(url.path),bytes)
                }
            }finally{conn.disconnect()}
        }
        error("Too many subtitle redirects.")
    }
}
