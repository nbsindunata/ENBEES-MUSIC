package com.example

import com.example.data.local.TrackEntity
import com.example.data.lyrics.LrcParser
import com.example.data.online.OnlinePlatform
import com.example.ui.LibrarySortOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun onlinePlatform_fromTrack_identifiesSourceCorrectly() {
        val ytTrack = TrackEntity(
            uriString = "enbees://youtube/abc123",
            title = "Test Song",
            artist = "Artist",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE"
        )
        val localTrack = TrackEntity(
            uriString = "content://media/external/audio/media/1",
            title = "Local FLAC",
            artist = "Artist",
            album = "Album",
            folderName = "Music"
        )

        assertEquals(OnlinePlatform.YOUTUBE, OnlinePlatform.fromTrack(ytTrack))
        assertNull(OnlinePlatform.fromTrack(localTrack))
    }

    @Test
    fun lrcParser_parsesSyncedLines() {
        val lines = LrcParser.parseSyncedLrc("[00:12.50] First line\n[01:02.00] Second line")
        assertEquals(2, lines.size)
        assertEquals(12_500L, lines[0].timeMs)
        assertEquals("First line", lines[0].text)
        assertEquals(62_000L, lines[1].timeMs)
    }

    @Test
    fun sortOption_fromKey_fallsBackToQualityDesc() {
        assertEquals(LibrarySortOption.TITLE_ASC, LibrarySortOption.fromKey("TITLE_ASC"))
        assertTrue(LibrarySortOption.fromKey("unknown") == LibrarySortOption.QUALITY_DESC)
    }
}
