package com.example.websitetopk

import kotlin.math.log10
import kotlin.math.roundToInt

/** Pure playback decisions, shared by the player and JVM regression tests. */
internal object PlaybackLogic {
    enum class Phase { PREPARING, BUFFERING, READY, ENDED }
    data class Presentation(val loading:Boolean,val close:Boolean=false)

    /** Initial video waits for a rendered frame and actual play; audio-only waits for actual play.
     * Restored pause/suppression and playback errors must expose recovery controls. */
    fun presentation(phase:Phase,playRequested:Boolean,isPlaying:Boolean,videoSelected:Boolean,
                     frameRendered:Boolean,previouslyPresented:Boolean,failed:Boolean=false,
                     playbackSuppressed:Boolean=false):Presentation = when {
        failed -> Presentation(false)
        phase==Phase.ENDED -> Presentation(false,true)
        phase==Phase.PREPARING -> Presentation(true)
        phase==Phase.BUFFERING -> Presentation(!previouslyPresented || playRequested)
        previouslyPresented || !playRequested || playbackSuppressed -> Presentation(false)
        else -> Presentation(!isPlaying || (videoSelected && !frameRendered))
    }

    enum class DisplayMode(val label: String) {
        FIT("Fit"), FILL("Fill"), ZOOM("Zoom");
        fun next(): DisplayMode = when(this) { FIT -> FILL; FILL -> ZOOM; ZOOM -> FIT }
    }
    fun displayMode(fill: Boolean, zoom: Int): DisplayMode =
        if (zoom > 100) DisplayMode.ZOOM else if (fill) DisplayMode.FILL else DisplayMode.FIT
    /** Stretch vertically only when Fit would leave top/bottom letterboxing.
     * Narrower videos keep their side bars; unknown dimensions safely remain Fit. */
    fun shouldStretchVertically(videoWidth: Int, videoHeight: Int, pixelRatio: Float,
                                viewportWidth: Int, viewportHeight: Int): Boolean =
        videoWidth > 0 && videoHeight > 0 && viewportWidth > 0 && viewportHeight > 0 &&
            pixelRatio.isFinite() && pixelRatio > 0f &&
            videoWidth.toDouble() * pixelRatio * viewportHeight > viewportWidth.toDouble() * videoHeight
    const val SUBTITLE_STEP_US=5_000_000L
    const val MAX_SUBTITLE_OFFSET_US=3_600_000_000L
    fun offsetAfterStep(offsetUs:Long,steps:Int):Long=
        (offsetUs.coerceIn(-MAX_SUBTITLE_OFFSET_US,MAX_SUBTITLE_OFFSET_US)+steps.coerceIn(-1,1)*SUBTITLE_STEP_US)
            .coerceIn(-MAX_SUBTITLE_OFFSET_US,MAX_SUBTITLE_OFFSET_US)
    /** Positive delay means show a cue later, negative means show it earlier. */
    fun subtitleClockUs(positionMs:Long,delayUs:Long):Long=positionMs*1000L-delayUs
    val SUBTITLE_SIZES = listOf(60, 75, 90, 100, 110, 125, 150)
    // Use the shorter viewport edge rather than portrait height; avoid giant phone captions.
    fun subtitleTextPixels(width: Int, height: Int, percent: Int): Float =
        minOf(width, height).coerceAtLeast(1) * .045f * (percent.coerceIn(60,150) / 100f)
    const val SEEK_INCREMENT_MS = 10_000L
    const val NORMAL_VOLUME = 100
    const val MAX_VOLUME = 300
    fun initialPosition(startBeginning: Boolean, savedPosition: Long, restoredPosition: Long? = null): Long =
        (restoredPosition ?: if (startBeginning) 0L else savedPosition).coerceAtLeast(0L)
    /** Match the same track after a reopen, even if the server reordered its subtitle list. */
    fun restoredSubtitleIndex(savedTrackId: String?, availableTrackIds: List<String>): Int =
        if (savedTrackId.isNullOrBlank()) -1 else availableTrackIds.indexOf(savedTrackId)
    fun gainMillibels(percent: Int): Int =
        if (percent <= NORMAL_VOLUME) 0 else (2000.0 * log10(percent.coerceAtMost(MAX_VOLUME) / 100.0)).roundToInt()
    fun playerVolume(percent: Int): Float = percent.coerceIn(0, NORMAL_VOLUME) / 100f
    fun zoomFactor(percent: Int): Float = percent.coerceIn(100, 200) / 100f
}

/** Binary-search timed cues; MERGE retains all overlapping intervals, REPLACE uses the newest. */
internal class TimedCueIndex<T>(intervals: List<Interval<T>>, private val merge: Boolean) {
    internal data class Interval<T>(val startUs: Long, val endUs: Long, val cues: List<T>)
    private val sorted = intervals.sortedBy { it.startUs }
    private val prefixEnd = LongArray(sorted.size).apply {
        var latest = Long.MIN_VALUE
        sorted.forEachIndexed { index, cue ->
            latest = maxOf(latest, cue.endUs)
            this[index] = latest
        }
    }

    fun at(timeUs: Long): List<T> {
        var low = 0
        var high = sorted.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (sorted[mid].startUs <= timeUs) low = mid + 1 else high = mid
        }
        val last = low - 1
        if (last < 0) return emptyList()
        if (!merge) return sorted[last].takeIf { timeUs < it.endUs }?.cues ?: emptyList()
        val result = ArrayList<List<T>>()
        var i = last
        while (i >= 0 && prefixEnd[i] > timeUs) {
            val cue = sorted[i]
            if (timeUs < cue.endUs) result.add(cue.cues)
            i--
        }
        return result.asReversed().flatten()
    }
}

