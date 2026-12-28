package com.example.websitetopk

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.HttpURLConnection
import java.net.URL

internal object BoltApi {
    val base = BuildConfig.WEB_URL.trimEnd('/')
    fun path(endpoint: String, id: String): String = base + "/" + endpoint + "/" + Uri.encode(id)
    fun json(vararg data: Pair<String, Any?>): JSONObject = JSONObject().apply {
        for ((k, v) in data) put(k, v ?: JSONObject.NULL)
    }

    fun request(endpoint: String, payload: JSONObject? = null): Any {
        val conn = URL(base + endpoint).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "BoltServerAndroid/1.1")
            conn.useCaches = false
            if (payload != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("Server returned HTTP $code")
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val result = JSONTokener(text).nextValue()
            if (result is JSONObject && result.has("success") && !result.optBoolean("success"))
                throw IllegalStateException(result.optString("error", "Server rejected the request").take(250))
            return result
        } finally {
            conn.disconnect()
        }
    }

    fun obj(endpoint: String, payload: JSONObject? = null) = request(endpoint, payload) as JSONObject
    fun arr(endpoint: String) = request(endpoint) as JSONArray

    /** Read a small user-selected Drive subtitle without involving the video stream. */
    fun subtitleBytes(id: String): ByteArray {
        require(id.isNotBlank())
        val cap=8*1024*1024
        val conn=URL(download(id)).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout=15_000;conn.readTimeout=25_000
            conn.useCaches=false;conn.instanceFollowRedirects=false
            conn.setRequestProperty("Accept-Encoding","identity")
            conn.setRequestProperty("User-Agent","BoltServerAndroid/1.7")
            val code=conn.responseCode
            check(code==200||code==206) { "Subtitle server returned HTTP $code" }
            val contentLength=conn.contentLengthLong
            check(contentLength<0||contentLength<=cap) { "Subtitle file too large" }
            val result=java.io.ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buffer=ByteArray(8192)
                while(true){
                    if(Thread.currentThread().isInterrupted)throw java.io.InterruptedIOException("Subtitle selection cancelled")
                    val count=input.read(buffer)
                    if(count<0)break
                    check(result.size()+count<=cap) { "Subtitle file too large" }
                    result.write(buffer,0,count)
                }
            }
            val bytes=result.toByteArray()
            check(bytes.isNotEmpty()&&(contentLength<0||contentLength==bytes.size.toLong())) { "Incomplete subtitle file" }
            if(code==206){
                val range=Regex("bytes 0-(\\d+)/(\\d+)").matchEntire(conn.getHeaderField("Content-Range").orEmpty())
                check(range!=null&&range.groupValues[1].toLong()+1==bytes.size.toLong()&&range.groupValues[2].toLong()==bytes.size.toLong()) {
                    "Incomplete subtitle range"
                }
            }
            return bytes
        } finally {conn.disconnect()}
    }

    /** Upload only the validated subtitle bytes, to the current video's actual Drive parent. */
    fun uploadSubtitle(videoId:String,filename:String,bytes:ByteArray):JSONObject{
        require(videoId.isNotBlank()&&bytes.size in 1..ExternalSubtitleSource.MAX_BYTES)
        val name=ExternalSubtitleSource.uploadName(filename,bytes)
        val boundary="BoltSubtitle"+java.util.UUID.randomUUID().toString().replace("-","")
        val mime=when(name.substringAfterLast('.')){"vtt"->"text/vtt";"srt"->"application/x-subrip";else->"text/plain"}
        val head=("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$name\"\r\nContent-Type: $mime\r\n\r\n").toByteArray(Charsets.UTF_8)
        val tail="\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
        val conn=URL(path("upload_sub_native",videoId)).openConnection() as HttpURLConnection
        try{
            conn.requestMethod="POST";conn.doOutput=true;conn.instanceFollowRedirects=false
            conn.connectTimeout=15_000;conn.readTimeout=90_000;conn.useCaches=false
            conn.setRequestProperty("Accept","application/json")
            conn.setRequestProperty("User-Agent","BoltDownloaderAndroid/1.7")
            conn.setRequestProperty("Content-Type","multipart/form-data; boundary=$boundary")
            conn.setFixedLengthStreamingMode(head.size.toLong()+bytes.size+tail.size)
            conn.outputStream.use{out->out.write(head);out.write(bytes);out.write(tail)}
            val status=conn.responseCode
            check(status in 200..299){"Subtitle upload failed (HTTP $status)."}
            val result=conn.inputStream.use{input->
                val output=java.io.ByteArrayOutputStream()
                val buf=ByteArray(4096)
                while(true){val n=input.read(buf);if(n<0)break;check(output.size()+n<=256*1024){"Invalid upload response."};output.write(buf,0,n)}
                JSONObject(output.toString("UTF-8"))
            }
            val fileId=result.optString("file_id")
            check(result.optBoolean("success",false)&&fileId.isNotBlank()&&fileId!="null"){"Server did not confirm Drive upload."}
            return JSONObject().put("id",fileId).put("name",result.optString("name",name).ifBlank{name})
        }finally{conn.disconnect()}
    }

    fun stream(id: String) = path("stream_drive", id)
    fun download(id: String) = path("download_drive", id)
}

internal fun JSONArray.objects(): List<JSONObject> =
    (0 until length()).mapNotNull { optJSONObject(it) }

internal data class DriveNode(
    val id: String,
    val name: String,
    val folder: Boolean,
    val size: Long,
    val children: List<DriveNode>
) {
    companion object {
        fun parse(json: JSONObject): DriveNode = DriveNode(
            json.optString("gdrive_id"), json.optString("name", "Untitled"),
            json.optBoolean("is_folder"), json.optLong("size"),
            (json.optJSONArray("children") ?: JSONArray()).objects().map(::parse)
        )
    }

    val extension: String get() = name.substringAfterLast('.', "").lowercase()
    val playable: Boolean get() = extension in setOf("mp4", "mkv", "webm", "mov", "avi", "ts", "m4v", "mp3", "m4a", "aac", "flac", "ogg", "wav", "opus")
}

internal fun displayBytes(size: Long): String {
    if (size < 1024L) return "$size B"
    val units = arrayOf("KiB", "MiB", "GiB", "TiB")
    var n = size.toDouble()
    var i = -1
    while (n >= 1024 && i < units.lastIndex) { n /= 1024; i++ }
    return String.format(java.util.Locale.US, "%.1f %s", n, units[i])
}

/** The extraction service stores audio-track-LANG[-videoId].ext; labels never expose that filename. */
internal fun audioLanguageLabel(track: JSONObject): String {
    val fromMeta = sequenceOf("lang", "language", "safe_lang")
        .map { track.optString(it).trim() }
        .firstOrNull { it.isNotBlank() && it != "null" }
    val filename = track.optString("name", track.optString("filename"))
    val fromName = Regex("^audio-track-([A-Za-z0-9_]+)(?:[-.]|$)", RegexOption.IGNORE_CASE)
        .find(filename)?.groupValues?.get(1)
    val raw = (fromMeta ?: fromName ?: "").trim().uppercase(java.util.Locale.ROOT)
    val match = Regex("^([A-Z]+)([0-9_]*)$").matchEntire(raw)
    val code = match?.groupValues?.get(1) ?: raw
    val suffix = match?.groupValues?.get(2).orEmpty()
    val aliases = mapOf("EN" to "ENG", "ENGLISH" to "ENG", "HI" to "HIN", "HINDI" to "HIN",
        "TA" to "TAM", "TAMIL" to "TAM", "TE" to "TEL", "TELUGU" to "TEL",
        "ML" to "MAL", "MALAYALAM" to "MAL", "KN" to "KAN", "KANNADA" to "KAN",
        "BN" to "BEN", "BENGALI" to "BEN", "PA" to "PAN", "PUNJABI" to "PAN",
        "MR" to "MAR", "MARATHI" to "MAR", "GU" to "GUJ", "GUJARATI" to "GUJ")
    if (code.isBlank() || code == "UND" || code == "UNKNOWN") return "Unknown audio"
    if (code == "TRACK" || code == "TRK") return "Track " + suffix.trim('_')
    val normalized = aliases[code] ?: if (code.length == 2)
        runCatching { java.util.Locale(code.lowercase(java.util.Locale.ROOT)).getISO3Language().uppercase(java.util.Locale.ROOT) }.getOrDefault(code)
    else code
    return normalized + if (suffix.isBlank()) "" else " " + suffix.trim('_')
}

