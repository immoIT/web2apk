package com.example.websitetopk

import android.content.Context
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** The most recent imported track of each video stays in private device storage. */
internal class ExternalSubtitleStore(context:Context,videoId:String){
    private val folder=File(context.cacheDir,"bolt-external-subtitles")
    private val key=ExternalSubtitleSource.digest(videoId.toByteArray(Charsets.UTF_8))
    private fun file(trackId:String):AtomicFile{
        require(trackId.matches(Regex("external:[a-f0-9]{64}")))
        return AtomicFile(File(folder,"$key-${trackId.substringAfter(':')}.sub"))
    }
    data class Track(val id:String,val name:String,val bytes:ByteArray)
    fun read(trackId:String):Track?=runCatching{
        file(trackId).openRead().use{raw->
            val input=DataInputStream(raw)
            val name=input.readUTF()
            val size=input.readInt()
            require(size in 1..ExternalSubtitleSource.MAX_BYTES)
            val bytes=ByteArray(size)
            input.readFully(bytes)
            require(input.read()==-1)
            Track(ExternalSubtitleSource.externalId(bytes),name,bytes)
        }
    }.getOrNull()
    fun write(name:String,bytes:ByteArray):Track{
        require(bytes.size in 1..ExternalSubtitleSource.MAX_BYTES)
        check(folder.isDirectory||folder.mkdirs()){"Cannot store subtitle."}
        val safe=ExternalSubtitleSource.safeName(name)
        val trackId=ExternalSubtitleSource.externalId(bytes)
        val file=file(trackId)
        val raw=file.startWrite()
        try{
            val out=DataOutputStream(raw)
            out.writeUTF(safe);out.writeInt(bytes.size);out.write(bytes);out.flush()
            file.finishWrite(raw)
        }catch(t:Throwable){file.failWrite(raw);throw t}
        // Limit retained cache across videos while keeping the current track.
        val keep=file.baseFile
        var total=folder.listFiles()?.filter{it.name.endsWith(".sub")}?.sumOf{it.length()}?:0L
        folder.listFiles()?.filter{it.name.endsWith(".sub")&&it!=keep}?.sortedBy{it.lastModified()}?.forEach{
            if(total>64L*1024*1024){val size=it.length();if(it.delete())total-=size}
        }
        return Track(trackId,safe,bytes)
    }
}
