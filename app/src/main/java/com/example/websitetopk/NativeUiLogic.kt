package com.example.websitetopk

/** Pure state and formatting rules shared by task and library rendering. */
internal object NativeUiLogic {
    /** Independent opt-in flags; archive extraction never starts media sidecar jobs. */
    fun autoExtractionFlags(audio:Boolean,subtitles:Boolean,extractZip:Boolean=false):Map<String,Boolean> =
        mapOf("auto_extract_audio" to (audio && !extractZip),
              "auto_extract_subtitles" to (subtitles && !extractZip))

    fun nextFolderPath(open: Set<String>, ancestors: List<String>, folder: String,
                       searchAutomaticallyExpanded: Boolean = false): List<String> =
        if (folder in open || searchAutomaticallyExpanded) ancestors else ancestors + folder

    /** Legacy progress messages omit paused; don't undo a local pause on stale progress. */
    fun pausedOnProgress(previous: Boolean, explicit: Boolean?, phaseChanged: Boolean): Boolean =
        explicit ?: (previous && !phaseChanged)

    fun applyPauseAck(localAck: Boolean, currentlyPaused: Boolean): Boolean =
        !localAck || currentlyPaused

    // Only expose formats the server advertised. Older servers keep text extraction unchanged.
    fun vobSubFormats(codec:String,advertised:List<String>):List<String> {
        if(codec.trim().uppercase(java.util.Locale.ROOT) !in setOf("DVD_SUBTITLE","VOBSUB","S_VOBSUB"))return emptyList()
        return listOf("vobsub","srt_ocr").filter{it in advertised}
    }
    fun vobSubFormatLabel(format:String):String=when(format){
        "vobsub"->"IDX + SUB"
        "srt_ocr"->"SRT (OCR)"
        else->"Unsupported"
    }
    /** Find one unambiguous IDX/SUB pair among siblings only. */
    fun vobSubPairIndices(names:List<String>,selected:Int):Pair<Int,Int>?{
        val name=names.getOrNull(selected)?:return null
        val ext=name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
        if(ext !in setOf("idx","sub"))return null
        val stem=name.substringBeforeLast('.')
        val idx=names.indices.filter{names[it].substringBeforeLast('.').equals(stem,true)&&names[it].substringAfterLast('.', "").equals("idx",true)}
        val sub=names.indices.filter{names[it].substringBeforeLast('.').equals(stem,true)&&names[it].substringAfterLast('.', "").equals("sub",true)}
        return if(idx.size==1&&sub.size==1)idx.single() to sub.single() else null
    }

    private val humanSize = Regex("(?i)^([0-9]+(?:[.,][0-9]+)?)\\s*(B|KB|KIB|MB|MIB|GB|GIB|TB|TIB|PB|PIB)$")
    private fun sizeLabel(raw: Any?, allowZero: Boolean): String? {
        val number = when (raw) {
            is Number -> raw.toLong()
            is String -> raw.trim().toLongOrNull()
            else -> null
        }
        if (number != null) {
            if (number < 0L || (!allowZero && number == 0L)) return null
            return displayBytes(number)
        }
        val m = humanSize.matchEntire((raw as? String)?.trim().orEmpty()) ?: return null
        val quantity = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        if (!quantity.isFinite() || (!allowZero && quantity == 0.0)) return null
        return m.groupValues[1] + " " + m.groupValues[2].uppercase(java.util.Locale.ROOT)
    }

    fun hasFileSize(raw: Any?): Boolean = sizeLabel(raw, false) != null

    fun taskFileSize(mode: String, phase: String, total: Any?, transferred: Any?): String? {
        // These progress counters refer to track/file counts, not bytes.
        if (phase in setOf("select_torrent", "select_audio", "select_subs") ||
            mode == "extract_sub" || (mode == "extract" && phase != "uploading" && phase != "downloading")) return null
        val size = sizeLabel(total, false) ?: "Unknown"
        val done = sizeLabel(transferred, true)
        return "File size: $size" + (done?.let { "  •  Transferred: $it" } ?: "")
    }
}

