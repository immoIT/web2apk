package com.example.websitetopk

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/** On-device, bounded subtitle ingestion. URLs are normalized without changing existing escapes. */
internal object ExternalSubtitleSource {
    const val MAX_BYTES=8*1024*1024
    private const val MAX_REDIRECTS=5
    // Preserve existing percent escapes (e.g. %20) and signed-query delimiters,
    // but encode raw spaces, square brackets, Unicode and other invalid path characters.
    private fun encodePart(value:String,query:Boolean):String{
        val out=StringBuilder()
        var i=0
        val safe="-._~!$&'()*+,;=:@/"+if(query)"?" else ""
        while(i<value.length){
            val ch=value[i]
            if(ch=='%'&&i+2<value.length&&value.substring(i+1,i+3).all{it in "0123456789abcdefABCDEF"}){
                out.append(value,i,i+3);i+=3;continue
            }
            val cp=value.codePointAt(i)
            if(cp in 65..90||cp in 97..122||cp in 48..57||cp<128&&ch in safe)out.appendCodePoint(cp)
            else String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).forEach{
                out.append('%').append(String.format(Locale.ROOT,"%02X",it.toInt() and 255))
            }
            i+=Character.charCount(cp)
        }
        return out.toString()
    }
    fun checkedUrl(value:String):URL {
        val raw=value.trim()
        require(raw.length in 1..4096&&!raw.contains('#')&&!raw.any{it.isISOControl()}){"Enter a valid HTTPS subtitle link."}
        val parts=Regex("(?i)^https://([^/?#]+)([^?#]*)(?:\\?(.*))?$").matchEntire(raw)
            ?:throw IllegalArgumentException("Enter a direct HTTPS subtitle link.")
        val authority=parts.groupValues[1]
        val path=encodePart(parts.groupValues[2],false)
        val query=parts.groups[3]?.value?.let{"?"+encodePart(it,true)}.orEmpty()
        val uri=runCatching{URI("https://"+authority+path+query)}.getOrElse{throw IllegalArgumentException("Enter a valid HTTPS subtitle link.")}
        require(uri.scheme=="https"&&!uri.host.isNullOrBlank()&&uri.rawUserInfo==null&&uri.rawFragment==null&&uri.port in -1..65535){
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
    fun uploadName(raw:String,bytes:ByteArray):String{
        val source=safeName(raw)
        val prefix=if(bytes.size>=2&&((bytes[0].toInt() and 255)==255&&(bytes[1].toInt() and 255)==254||
            (bytes[0].toInt() and 255)==254&&(bytes[1].toInt() and 255)==255))
            bytes.copyOf(minOf(bytes.size,1024)).toString(Charsets.UTF_16)
        else bytes.copyOf(minOf(bytes.size,1024)).toString(Charsets.UTF_8)
        val clean=prefix.trimStart('\uFEFF',' ','\t','\r','\n')
        val ext=source.substringAfterLast('.',"").lowercase(Locale.ROOT)
        val format=when{
            clean.startsWith("WEBVTT",true)->"vtt"
            clean.contains("[Script Info]",true)||clean.contains("[V4+ Styles]",true)->if(ext=="ssa")"ssa" else "ass"
            ext in setOf("srt","vtt","ass","ssa")->ext
            else->"srt"
        }
        val stem=(if(ext in setOf("srt","vtt","ass","ssa")) source.substringBeforeLast('.') else source)
            .replace(Regex("[^A-Za-z0-9 ._()\\-]"),"_").trim(' ','.').take(100).ifBlank{"Subtitle"}
        return "$stem.$format"
    }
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
                    return Download(safeName(url.toURI().path),bytes)
                }
            }finally{conn.disconnect()}
        }
        error("Too many subtitle redirects.")
    }
}
