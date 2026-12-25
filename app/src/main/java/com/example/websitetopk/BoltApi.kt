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
