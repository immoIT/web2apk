package com.example.websitetopk

import org.junit.Test
import org.junit.Assert.*

class PlaybackLogicTest {
    @Test fun initialVideoLoaderWaitsForActualPlaybackAndFirstFrame() {
        val ready=PlaybackLogic.Phase.READY
        val preparing=PlaybackLogic.Phase.PREPARING
        assertTrue(PlaybackLogic.presentation(preparing,true,false,false,false,false).loading)
        assertTrue(PlaybackLogic.presentation(ready,true,false,true,true,false).loading)
        assertTrue(PlaybackLogic.presentation(ready,true,true,true,false,false).loading)
        assertFalse(PlaybackLogic.presentation(ready,true,true,true,true,false).loading)
    }
    @Test fun audioOnlyAndRestoredPauseCanRevealControlsWithoutVideoFrame() {
        val ready=PlaybackLogic.Phase.READY
        assertTrue(PlaybackLogic.presentation(ready,true,false,false,false,false).loading)
        assertFalse(PlaybackLogic.presentation(ready,true,true,false,false,false).loading)
        assertFalse(PlaybackLogic.presentation(ready,false,false,true,false,false).loading)
        assertFalse(PlaybackLogic.presentation(ready,true,false,true,false,false,playbackSuppressed=true).loading)
    }
    @Test fun bufferWhilePlayingShowsLoaderButRecoveredOrPausedPlaybackDoesNot() {
        val buffering=PlaybackLogic.Phase.BUFFERING
        val ready=PlaybackLogic.Phase.READY
        assertTrue(PlaybackLogic.presentation(buffering,true,false,true,true,true).loading)
        assertFalse(PlaybackLogic.presentation(buffering,false,false,true,true,true).loading)
        assertFalse(PlaybackLogic.presentation(ready,true,true,true,true,true).loading)
        assertFalse(PlaybackLogic.presentation(ready,false,false,true,true,true).loading)
    }
    @Test fun onlyEndedPlaybackClosesAndErrorsNeverTrapControls() {
        val ended=PlaybackLogic.Phase.ENDED
        assertEquals(PlaybackLogic.Presentation(false,true),
            PlaybackLogic.presentation(ended,true,false,true,true,true))
        for(phase in PlaybackLogic.Phase.entries){
            assertEquals(PlaybackLogic.Presentation(false,false),
                PlaybackLogic.presentation(phase,true,false,true,false,false,failed=true))
        }
        assertFalse(PlaybackLogic.presentation(PlaybackLogic.Phase.READY,false,false,true,true,true).close)
        assertFalse(PlaybackLogic.presentation(PlaybackLogic.Phase.BUFFERING,true,false,true,true,true).close)
    }
    @Test fun newLaunchHonorsStartBeginning() {
        assertEquals(0L,PlaybackLogic.initialPosition(true,90_000L))
        assertEquals(90_000L,PlaybackLogic.initialPosition(false,90_000L))
        assertEquals(0L,PlaybackLogic.initialPosition(false,-1L))
    }
    @Test fun sameSessionRestorationOverridesFreshLaunchSetting() {
        assertEquals(22_000L,PlaybackLogic.initialPosition(true,90_000L,22_000L))
        assertEquals(0L,PlaybackLogic.initialPosition(false,90_000L,0L))
    }
    @Test fun subtitleRestoresStableIdAfterResumeAndListReorder() {
        val savedTrackId="english-drive-id"
        assertEquals(87_000L,PlaybackLogic.initialPosition(false,87_000L))
        assertEquals(1,PlaybackLogic.restoredSubtitleIndex(savedTrackId,listOf("hindi-drive-id",savedTrackId)))
        assertEquals(0,PlaybackLogic.restoredSubtitleIndex(savedTrackId,listOf(savedTrackId,"hindi-drive-id")))
        // Starting the video at zero does not silently change its selected track.
        assertEquals(0L,PlaybackLogic.initialPosition(true,87_000L))
        assertEquals(1,PlaybackLogic.restoredSubtitleIndex(savedTrackId,listOf("hindi-drive-id",savedTrackId)))
    }
    @Test fun subtitlesOffAndUnavailableTracksNeverSelectAnUnrelatedTrack() {
        val tracks=listOf("english","hindi")
        assertEquals(-1,PlaybackLogic.restoredSubtitleIndex(null,tracks))
        assertEquals(-1,PlaybackLogic.restoredSubtitleIndex("",tracks))
        assertEquals(-1,PlaybackLogic.restoredSubtitleIndex("removed",tracks))
        assertEquals(-1,PlaybackLogic.restoredSubtitleIndex("english",emptyList()))
        assertEquals(-1,PlaybackLogic.restoredSubtitleIndex("",listOf("","english")))
    }
    @Test fun volumeClampsAndBoostIsLogarithmic() {
        assertEquals(0f,PlaybackLogic.playerVolume(-10),0.0001f)
        assertEquals(.5f,PlaybackLogic.playerVolume(50),0.0001f)
        assertEquals(1f,PlaybackLogic.playerVolume(100),0.0001f)
        assertEquals(1f,PlaybackLogic.playerVolume(300),0.0001f)
        assertEquals(0,PlaybackLogic.gainMillibels(100))
        assertEquals(602,PlaybackLogic.gainMillibels(200))
        assertEquals(954,PlaybackLogic.gainMillibels(300))
        assertEquals(954,PlaybackLogic.gainMillibels(999))
    }
    @Test fun seekAndZoomBounds() {
        assertEquals(10_000L,PlaybackLogic.SEEK_INCREMENT_MS)
        assertEquals(1f,PlaybackLogic.zoomFactor(20),0.0001f)
        assertEquals(1.35f,PlaybackLogic.zoomFactor(135),0.0001f)
        assertEquals(2f,PlaybackLogic.zoomFactor(999),0.0001f)
    }
    @Test fun displayModeCyclesInThreeTaps() {
        val fit=PlaybackLogic.displayMode(false,100)
        assertEquals(PlaybackLogic.DisplayMode.FIT,fit)
        assertEquals(PlaybackLogic.DisplayMode.FILL,fit.next())
        assertEquals(PlaybackLogic.DisplayMode.ZOOM,fit.next().next())
        assertEquals(fit,fit.next().next().next())
        assertEquals(PlaybackLogic.DisplayMode.ZOOM,PlaybackLogic.displayMode(true,135))
    }
    @Test fun fillStretchesOnlyWideLetterboxedVideo() {
        assertTrue(PlaybackLogic.shouldStretchVertically(1920,800,1f,1920,1080))
        assertTrue(PlaybackLogic.shouldStretchVertically(1920,1080,1f,1080,2400))
        assertFalse(PlaybackLogic.shouldStretchVertically(1440,1080,1f,1920,1080))
        assertFalse(PlaybackLogic.shouldStretchVertically(1080,1920,1f,1920,1080))
        assertFalse(PlaybackLogic.shouldStretchVertically(1920,1080,1f,1920,1080))
    }
    @Test fun fillUsesDisplayedAspectRatioAndHandlesUnknownSize() {
        assertTrue(PlaybackLogic.shouldStretchVertically(720,480,2f,1920,1080))
        assertFalse(PlaybackLogic.shouldStretchVertically(720,480,1f,1920,1080))
        assertFalse(PlaybackLogic.shouldStretchVertically(0,0,1f,1920,1080))
        assertFalse(PlaybackLogic.shouldStretchVertically(1920,800,1f,0,0))
        assertFalse(PlaybackLogic.shouldStretchVertically(1920,800,Float.NaN,1920,1080))
        assertFalse(PlaybackLogic.shouldStretchVertically(1920,800,0f,1920,1080))
    }
    @Test fun subtitleSizingUsesShorterViewportAndUserScale() {
        assertEquals(48.6f,PlaybackLogic.subtitleTextPixels(1080,2400,100),.001f)
        assertEquals(48.6f,PlaybackLogic.subtitleTextPixels(2400,1080,100),.001f)
        assertEquals(32.4f,PlaybackLogic.subtitleTextPixels(1280,720,100),.001f)
        assertEquals(72.9f,PlaybackLogic.subtitleTextPixels(1080,2400,150),.001f)
        assertEquals(29.16f,PlaybackLogic.subtitleTextPixels(1080,2400,0),.001f)
    }
    @Test fun captionsResolveGapsAndBackwardSeeks() {
        val index=TimedCueIndex(listOf(
            TimedCueIndex.Interval(1_000L,2_000L,listOf("A")),
            TimedCueIndex.Interval(4_000L,5_000L,listOf("B"))
        ),true)
        assertEquals(emptyList<String>(),index.at(999))
        assertEquals(listOf("A"),index.at(1_000))
        assertEquals(emptyList<String>(),index.at(2_000))
        assertEquals(listOf("B"),index.at(4_500))
        assertEquals(listOf("A"),index.at(1_500))
    }
    @Test fun overlappingCaptionsMergeOrReplaceAccordingToFormat() {
        val intervals=listOf(
            TimedCueIndex.Interval(0L,4_000L,listOf("A")),
            TimedCueIndex.Interval(1_000L,2_000L,listOf("B")))
        val merged=TimedCueIndex(intervals,true)
        assertEquals(listOf("A","B"),merged.at(1_500L))
        assertEquals(listOf("A"),merged.at(2_500L))
        val replaced=TimedCueIndex(intervals,false)
        assertEquals(listOf("B"),replaced.at(1_500L))
        assertEquals(emptyList<String>(),replaced.at(2_500L))
    }
    @Test fun syncAdjustsInFiveSecondStepsAndPreservesPlaybackPosition(){
        assertEquals(5_000_000L,PlaybackLogic.offsetAfterStep(0,1))
        assertEquals(-5_000_000L,PlaybackLogic.offsetAfterStep(0,-1))
        assertEquals(0L,PlaybackLogic.offsetAfterStep(5_000_000,-1))
        assertEquals(PlaybackLogic.MAX_SUBTITLE_OFFSET_US,PlaybackLogic.offsetAfterStep(PlaybackLogic.MAX_SUBTITLE_OFFSET_US,1))
        assertEquals(-PlaybackLogic.MAX_SUBTITLE_OFFSET_US,PlaybackLogic.offsetAfterStep(-PlaybackLogic.MAX_SUBTITLE_OFFSET_US,-1))
        val index=TimedCueIndex(listOf(TimedCueIndex.Interval(10_000_000L,12_000_000L,listOf("caption"))),true)
        assertEquals(emptyList<String>(),index.at(PlaybackLogic.subtitleClockUs(10_000,5_000_000)))
        assertEquals(listOf("caption"),index.at(PlaybackLogic.subtitleClockUs(15_000,5_000_000)))
        assertEquals(listOf("caption"),index.at(PlaybackLogic.subtitleClockUs(5_000,-5_000_000)))
    }
    @Test fun acceptsOnlyDirectHttpsSubtitleUrls(){
        assertEquals("example.org",ExternalSubtitleSource.checkedUrl(" https://example.org/captions.srt?token=test ").host)
        listOf("file:///tmp/sub.srt","http://example.org/sub.srt","ftp://host/sub","https://user:secret@example.org/a.srt","https://example.org/srt#token","https:///bad").forEach{
            assertTrue(runCatching{ExternalSubtitleSource.checkedUrl(it)}.isFailure)
        }
    }
    @Test fun validatesSubtitleInputBoundsAndKeepsStableImportedIdentity(){
        val bytes="1\n00:00:01,000 --> 00:00:02,000\nTest".toByteArray()
        assertArrayEquals(bytes,ExternalSubtitleSource.read(bytes.inputStream(),bytes.size.toLong()))
        assertTrue(runCatching{ExternalSubtitleSource.read(bytes.inputStream(),bytes.size.toLong()+1)}.isFailure)
        assertTrue(runCatching{ExternalSubtitleSource.read(ByteArray(0).inputStream())}.isFailure)
        assertTrue(runCatching{ExternalSubtitleSource.read(bytes.inputStream(),ExternalSubtitleSource.MAX_BYTES.toLong()+1)}.isFailure)
        assertTrue(runCatching{ExternalSubtitleSource.read(ByteArray(ExternalSubtitleSource.MAX_BYTES+1).inputStream())}.isFailure)
        assertEquals(ExternalSubtitleSource.externalId(bytes),ExternalSubtitleSource.externalId(bytes.copyOf()))
        assertNotEquals(ExternalSubtitleSource.externalId(bytes),ExternalSubtitleSource.externalId("different".toByteArray()))
        assertEquals("file.srt",ExternalSubtitleSource.safeName("folder/file.srt"))
    }
    @Test fun subtitleCatPathBracketsAreEscapedWithoutDoubleEncoding(){
        val original="https://www.subtitlecat.com/subs/1777/The%20Odyssey%20(2026)%201080p%20BluRay_[English]-en.srt"
        val url=ExternalSubtitleSource.checkedUrl(original)
        assertEquals("https://www.subtitlecat.com/subs/1777/The%20Odyssey%20(2026)%201080p%20BluRay_%5BEnglish%5D-en.srt",url.toString())
        assertEquals("a=one%20two&sig=A%2FB+C",ExternalSubtitleSource.checkedUrl("https://example.org/a%20b.srt?a=one%20two&sig=A%2FB+C").query)
        assertTrue(ExternalSubtitleSource.checkedUrl("https://example.org/my subtitle.srt").path.contains("%20"))
        assertTrue(runCatching{ExternalSubtitleSource.checkedUrl("https://user:pw@example.org/a.srt")}.isFailure)
    }
    @Test fun subtitleUploadNamesAreSafeAndHaveSupportedExtension(){
        val srt="1\n00:00:01,000 --> 00:00:02,000\nTest".toByteArray()
        val vtt="WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nTest".toByteArray()
        assertEquals("English.srt",ExternalSubtitleSource.uploadName("../../English.srt",srt))
        assertEquals("Download.vtt",ExternalSubtitleSource.uploadName("Download",vtt))
        val safe=ExternalSubtitleSource.uploadName("bad\"\r\nname.srt",srt)
        assertTrue(safe.endsWith(".srt")&&!safe.contains('"')&&!safe.contains('\r')&&!safe.contains('\n'))
    }
}

