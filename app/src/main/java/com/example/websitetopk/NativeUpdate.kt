package com.example.websitetopk

import android.app.DownloadManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import java.io.File
import java.security.MessageDigest

/** Durable, app-private APK download. Android always handles installation consent. */
internal class NativeUpdate(private val context: Context) {
    data class Release(val version: String, val url: String, val size: Long, val digest: String)
    data class Snapshot(val percent: Int, val message: String, val ready: Boolean = false, val failed: Boolean = false)
    private val prefs = context.getSharedPreferences("bolt_app_update", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    private fun id() = prefs.getLong("download", -1L)
    private fun file(version: String): File = File(directory(), "Bolt-Downloader-$version.apk")
    private fun directory(): File = File(requireNotNull(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)), "bolt-updates")
    private fun installedVersion() = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    fun pendingVersion(): String? {
        val v = prefs.getString("version", null) ?: return null
        if (v == installedVersion()) {
            if (id() >= 0) runCatching { manager.remove(id()) }
            prefs.edit().clear().apply()
            return null
        }
        return v
    }
    fun start(release: Release) {
        require(release.version.matches(Regex("[0-9]+[.][0-9]+[.][0-9]+")))
        require(release.url == "https://github.com/immoIT/web2apk/releases/download/bolt-downloader-native-v"+release.version+"/Bolt-Downloader-native-tv-release.apk")
        if (id() >= 0) manager.remove(id())
        prefs.edit().clear().apply()
        val dir = directory()
        require(dir.exists() || dir.mkdirs()) { "Update storage unavailable" }
        val dest = file(release.version)
        if (dest.exists()) require(dest.delete()) { "Unable to replace previous update" }
        val request = DownloadManager.Request(Uri.parse(release.url))
            .setTitle("Bolt Downloader "+release.version)
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, "bolt-updates/"+dest.name)
        val download = manager.enqueue(request)
        prefs.edit().putLong("download",download).putString("version",release.version)
            .putLong("size",release.size).putString("digest",release.digest)
            .putBoolean("auto_install",true).apply()
    }
    fun snapshot(): Snapshot? {
        val v = pendingVersion() ?: return null
        prefs.getString("failure", null)?.let { return Snapshot(100,it,failed=true) }
        if (id()<0) return Snapshot(0,"Download unavailable. Retry update.",failed=true)
        return runCatching {
            manager.query(DownloadManager.Query().setFilterById(id()))?.use { cursor ->
                if (!cursor.moveToFirst()) return@use Snapshot(0,"Download unavailable. Retry update.",failed=true)
                val status=cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val bytes=cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                val total=cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)).takeIf { it>0 } ?: prefs.getLong("size",0)
                val percent=if(total>0) ((bytes.toDouble()/total)*100).toInt().coerceIn(0,99) else -1
                when(status) {
                    DownloadManager.STATUS_SUCCESSFUL -> Snapshot(100,"Download complete • 100%",ready=true)
                    DownloadManager.STATUS_FAILED -> Snapshot(0,"Download failed. Retry update.",failed=true)
                    DownloadManager.STATUS_PENDING -> Snapshot(-1,"Connecting to GitHub…")
                    DownloadManager.STATUS_PAUSED -> Snapshot(percent,"Download paused • waiting for network")
                    else -> Snapshot(percent,if(percent<0)"Downloading…" else "Downloading • $percent%")
                }
            } ?: Snapshot(0,"Download unavailable. Retry update.",failed=true)
        }.getOrElse { Snapshot(0,"Update unavailable. Retry update.",failed=true) }
    }
    fun takeAutoInstall(): Boolean {
        if(!prefs.getBoolean("auto_install",false))return false
        prefs.edit().putBoolean("auto_install",false).apply()
        return true
    }
    fun markFailed(message: String) {
        prefs.edit().putString("failure",message).putBoolean("auto_install",false).apply()
    }
    @Suppress("DEPRECATION")
    fun verifiedFile(): File {
        val v=pendingVersion() ?: error("No update downloaded")
        require(snapshot()?.ready==true) { "Download not complete" }
        val apk=file(v)
        require(apk.isFile && apk.length()>0) { "Downloaded APK missing" }
        val size=prefs.getLong("size",0)
        require(size<=0 || apk.length()==size) { "APK size mismatch" }
        val digest=prefs.getString("digest","").orEmpty()
        if(digest.startsWith("sha256:")) {
            val sha=MessageDigest.getInstance("SHA-256")
            apk.inputStream().use { input ->
                val buffer=ByteArray(65536)
                while(true) {val count=input.read(buffer);if(count<0)break;sha.update(buffer,0,count)}
            }
            val actual=sha.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            require(actual.equals(digest.removePrefix("sha256:"),true)) { "APK checksum mismatch" }
        }
        val pm=context.packageManager
        val archive=pm.getPackageArchiveInfo(apk.absolutePath,0) ?: error("Invalid Android package")
        val current=pm.getPackageInfo(context.packageName,0)
        require(archive.packageName==context.packageName && archive.versionName==v) { "Unexpected update package or version" }
        val archiveCode=if(Build.VERSION.SDK_INT>=28)archive.longVersionCode else archive.versionCode.toLong()
        val currentCode=if(Build.VERSION.SDK_INT>=28)current.longVersionCode else current.versionCode.toLong()
        require(archiveCode>currentCode) { "Update is not newer than installed app" }

        // Some Android builds do not populate signingInfo for an archive.
        // Use legacy GET_SIGNATURES only when the modern current signer set is unavailable.
        // Never fall back after a real mismatch, and never bypass the pinned certificate.
        fun certHashes(info:android.content.pm.PackageInfo?,modern:Boolean):Set<String> {
            val certs=if(modern && Build.VERSION.SDK_INT>=28) info?.signingInfo?.apkContentsSigners else info?.signatures
            return certs.orEmpty().map { signature ->
                UpdateSigning.sha256(signature.toByteArray())
            }.toSet()
        }
        fun getSigners(fetch:(Int)->android.content.pm.PackageInfo?):Set<String> {
            val modern=if(Build.VERSION.SDK_INT>=28) runCatching {
                certHashes(fetch(PackageManager.GET_SIGNING_CERTIFICATES),true)
            }.getOrDefault(emptySet()) else emptySet()
            return if(modern.isNotEmpty()) modern else runCatching {
                certHashes(fetch(PackageManager.GET_SIGNATURES),false)
            }.getOrDefault(emptySet())
        }
        val installed=getSigners { flags -> pm.getPackageInfo(context.packageName,flags) }
        val downloaded=getSigners { flags -> pm.getPackageArchiveInfo(apk.absolutePath,flags) }
        val result=UpdateSigning.validate(installed,downloaded)
        if(result!=UpdateSigning.Result.MATCH) {
            android.util.Log.w("BoltNative","APK update certificate validation: "+result.name)
            error(when(result) {
                UpdateSigning.Result.INSTALLED_UNAVAILABLE -> "Cannot read installed app signing certificate. Try the official APK manually without uninstalling."
                UpdateSigning.Result.ARCHIVE_UNAVAILABLE -> "Cannot read downloaded APK signing certificate. Try installing the official APK manually without uninstalling."
                UpdateSigning.Result.INSTALLED_UNTRUSTED -> "Installed app is not signed with the official release key. Back up settings before switching to the official APK."
                UpdateSigning.Result.ARCHIVE_UNTRUSTED -> "Downloaded APK is not signed with the official release key. Update blocked."
                UpdateSigning.Result.MATCH -> "Unexpected verification error"
            })
        }
        return apk
    }
}
