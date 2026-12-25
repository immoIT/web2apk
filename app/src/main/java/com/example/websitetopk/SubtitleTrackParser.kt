package com.example.websitetopk

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import java.util.Locale

@androidx.annotation.OptIn(UnstableApi::class)
internal object SubtitleTrackParser {
    private const val MAX_CUES=50_000

    /** Parse the complete text track off the UI thread, retaining styled native Media3 cues. */
    fun parse(name: String, input: ByteArray): TimedCueIndex<Cue> {
        val data = when {
            input.size>=2 && ((input[0].toInt() and 255)==255 && (input[1].toInt() and 255)==254 ||
                             (input[0].toInt() and 255)==254 && (input[1].toInt() and 255)==255) ->
                input.toString(Charsets.UTF_16).toByteArray(Charsets.UTF_8)
            input.size>=3 && (input[0].toInt() and 255)==239 && (input[1].toInt() and 255)==187 &&
                (input[2].toInt() and 255)==191 -> input.copyOfRange(3,input.size)
            else -> input
        }
        val prefix=data.copyOfRange(0,minOf(data.size,512)).toString(Charsets.UTF_8).trimStart()
        val lower=name.lowercase(Locale.ROOT)
        val mime=when {
            prefix.startsWith("WEBVTT",true) -> MimeTypes.TEXT_VTT
            prefix.contains("[Script Info]",true) || prefix.contains("[V4+ Styles]",true) ||
                lower.endsWith(".ass") || lower.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            lower.endsWith(".vtt") -> MimeTypes.TEXT_VTT
            else -> MimeTypes.APPLICATION_SUBRIP
        }
        val format=Format.Builder().setSampleMimeType(mime).build()
        val factory=DefaultSubtitleParserFactory()
        val parser=factory.create(format)
        val merge=parser.cueReplacementBehavior==Format.CUE_REPLACEMENT_BEHAVIOR_MERGE
        val timed=ArrayList<TimedCueIndex.Interval<Cue>>()
        parser.parse(data, SubtitleParser.OutputOptions.allCues()) { cue ->
            check(timed.size<MAX_CUES) { "Subtitle contains too many cues" }
            val start=if(cue.startTimeUs==C.TIME_UNSET)0L else cue.startTimeUs
            val end=if(cue.endTimeUs==C.TIME_UNSET)Long.MAX_VALUE else cue.endTimeUs
            if(end>start)timed.add(TimedCueIndex.Interval(start,end,cue.cues.toList()))
        }
        check(timed.any { it.cues.isNotEmpty() }) { "No subtitle cues" }
        return TimedCueIndex(timed,merge)
    }
}