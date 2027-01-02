package com.example.websitetopk

import org.junit.Assert.*
import org.junit.Test

class NativeUiLogicTest {
    @Test fun directExtractionFlagsAreIndependentAndDisabledForZip(){
        assertEquals(mapOf("auto_extract_audio" to false,"auto_extract_subtitles" to false),
            NativeUiLogic.autoExtractionFlags(false,false))
        assertEquals(mapOf("auto_extract_audio" to true,"auto_extract_subtitles" to false),
            NativeUiLogic.autoExtractionFlags(true,false))
        assertEquals(mapOf("auto_extract_audio" to false,"auto_extract_subtitles" to true),
            NativeUiLogic.autoExtractionFlags(false,true))
        assertEquals(mapOf("auto_extract_audio" to true,"auto_extract_subtitles" to true),
            NativeUiLogic.autoExtractionFlags(true,true))
        assertEquals(mapOf("auto_extract_audio" to false,"auto_extract_subtitles" to false),
            NativeUiLogic.autoExtractionFlags(true,true,extractZip=true))
    }
    @Test fun accordionKeepsOnlySelectedFolderPath() {
        assertEquals(listOf("b"), NativeUiLogic.nextFolderPath(setOf("a","a1"), emptyList(),"b"))
        assertEquals(listOf("a","a2"), NativeUiLogic.nextFolderPath(setOf("a","a1"),listOf("a"),"a2"))
        assertEquals(listOf("a"), NativeUiLogic.nextFolderPath(setOf("a","a2"),listOf("a"),"a2"))
        assertEquals(emptyList<String>(),NativeUiLogic.nextFolderPath(setOf("a","a2"),emptyList(),"a"))
        assertEquals(listOf("a"),NativeUiLogic.nextFolderPath(emptySet(),listOf("a"),"a1",true))
    }
    @Test fun pauseStateSurvivesLegacyProgressAndResumeClearsIt() {
        assertTrue(NativeUiLogic.pausedOnProgress(true,null,false))
        assertFalse(NativeUiLogic.pausedOnProgress(false,null,false))
        assertFalse(NativeUiLogic.pausedOnProgress(true,false,false))
        assertTrue(NativeUiLogic.pausedOnProgress(false,true,false))
        assertFalse(NativeUiLogic.pausedOnProgress(true,null,true))
        assertFalse(NativeUiLogic.applyPauseAck(true,false))
        assertTrue(NativeUiLogic.applyPauseAck(true,true))
        assertTrue(NativeUiLogic.applyPauseAck(false,false))
    }
    @Test fun activeTasksDisplayNumericAndFormattedSize() {
        assertEquals("File size: 8.0 GiB  •  Transferred: 2.0 GiB",
            NativeUiLogic.taskFileSize("direct","downloading",8L*1024*1024*1024,2L*1024*1024*1024))
        assertEquals("File size: 6.4 GB  •  Transferred: 1.5 GB",
            NativeUiLogic.taskFileSize("torrent","downloading","6.4 GB","1.5 GB"))
        assertEquals("File size: Unknown  •  Transferred: 0 B",
            NativeUiLogic.taskFileSize("direct","downloading",0,0))
        assertNull(NativeUiLogic.taskFileSize("torrent","select_torrent",5,0))
        assertNull(NativeUiLogic.taskFileSize("extract_sub","uploading",12,4))
        assertTrue(NativeUiLogic.hasFileSize("7.2 GB"))
        assertFalse(NativeUiLogic.hasFileSize("0 B"))
    }
    @Test fun vobSubChoicesRequireAdvertisedSupportAndDefaultToOriginal(){
        assertEquals(listOf("vobsub","srt_ocr"),NativeUiLogic.vobSubFormats("DVD_SUBTITLE",listOf("srt_ocr","vobsub","bogus")))
        assertEquals(listOf("vobsub"),NativeUiLogic.vobSubFormats("S_VOBSUB",listOf("vobsub")))
        assertEquals(emptyList<String>(),NativeUiLogic.vobSubFormats("DVD_SUBTITLE",emptyList()))
        assertEquals(emptyList<String>(),NativeUiLogic.vobSubFormats("SUBRIP",listOf("vobsub","srt_ocr")))
        assertEquals("IDX + SUB",NativeUiLogic.vobSubFormatLabel("vobsub"))
        assertEquals("SRT (OCR)",NativeUiLogic.vobSubFormatLabel("srt_ocr"))
    }
    @Test fun matchOnlyCompleteUnambiguousSiblingPairs(){
        assertEquals(0 to 1,NativeUiLogic.vobSubPairIndices(listOf("ENG.idx","ENG.sub","HIN.sub"),1))
        assertEquals(0 to 1,NativeUiLogic.vobSubPairIndices(listOf("ENG.IDX","eng.SUB"),0))
        assertNull(NativeUiLogic.vobSubPairIndices(listOf("ENG.idx","HIN.sub"),0))
        assertNull(NativeUiLogic.vobSubPairIndices(listOf("ENG.idx","ENG.sub","eng.SUB"),0))
        assertNull(NativeUiLogic.vobSubPairIndices(listOf("ENG.srt"),0))
    }
}

