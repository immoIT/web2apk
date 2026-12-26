package com.example.websitetopk

import org.junit.Test
import org.junit.Assert.*

class PlaybackLogicTest {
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
}
