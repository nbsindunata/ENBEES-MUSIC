package com.example

import com.example.data.local.TrackEntity
import com.example.viewmodel.filterVisibleLibraryTracks
import com.example.viewmodel.libraryFolderKeyForTrack
import com.example.viewmodel.libraryFolderSummaries
import com.example.widget.widgetNextRows
import com.example.repository.OnlineStreamHelpers
import com.example.viewmodel.shouldTriggerBufferingWatchdog
import com.example.widget.widgetRowCapacity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderWidgetTest {

    private fun track(
        id: String,
        folder: String = "Music",
        path: String = "/storage/emulated/0/Music/$id.flac"
    ) = TrackEntity(
        uriString = "content://media/$id",
        canonicalUri = id,
        title = "Song $id",
        artist = "Artist",
        album = "Album",
        folderName = folder,
        filePath = path
    )

    @Test
    fun folderKey_sameNameDifferentPathHidesIndependently() {
        val internal = track("a")
        val sdCard = track("b", path = "/storage/1234-5678/Music/b.flac")
        assertTrue(libraryFolderKeyForTrack(internal) != libraryFolderKeyForTrack(sdCard))
        val visible = filterVisibleLibraryTracks(
            listOf(internal, sdCard),
            setOf(libraryFolderKeyForTrack(internal))
        )
        assertEquals(listOf("b"), visible.map { it.stableId })
    }

    @Test
    fun folderSummaries_countsHiddenAndOrder() {
        val tracks = listOf(
            track("a"),
            track("b"),
            track(
                "c",
                folder = "WhatsApp Audio",
                path = "/storage/emulated/0/WhatsApp/Media/WhatsApp Audio/c.opus"
            )
        )
        val hidden = setOf(libraryFolderKeyForTrack(tracks[2]))
        val summaries = libraryFolderSummaries(tracks, hidden)
        assertEquals(2, summaries.size)
        assertEquals("Music", summaries[0].name)
        assertEquals(2, summaries[0].trackCount)
        assertEquals(false, summaries[0].hidden)
        assertEquals("WhatsApp Audio", summaries[1].name)
        assertEquals(true, summaries[1].hidden)
    }

    @Test
    fun folderKey_importedWithoutPathFallsBackToName() {
        val imported = track("x", folder = "Imported", path = "")
        assertEquals("name:Imported", libraryFolderKeyForTrack(imported))
    }

    @Test
    fun widgetRows_nextInQueueFirst() {
        val queue = listOf(track("a"), track("b"), track("c"), track("d"))
        val rows = widgetNextRows(queue, currentIndex = 1, currentStableId = "b", fallback = emptyList())
        assertEquals(listOf("c", "d"), rows.map { it.stableId })
    }

    @Test
    fun widgetRowCapacity_followsDraggedHeight() {
        assertEquals(1, widgetRowCapacity(140))
        assertEquals(4, widgetRowCapacity(320))
        assertEquals(8, widgetRowCapacity(500))
        assertEquals(12, widgetRowCapacity(900))
    }

    @Test
    fun dedupe_largeLibraryKeepsPreferredAndDropsCopies() {
        val preferred = track("p").copy(title = "Sekali Lagi", artist = "Ipang")
        val copy = track("c").copy(title = "Sekali Lagi (Official Audio)", artist = "Ipang")
        val many = (1..400).map { track("t$it") }
        val out = OnlineStreamHelpers.deduplicateCrossPlatformForQueue(
            tracks = listOf(copy) + many + listOf(preferred),
            preferredTrack = preferred
        )
        assertTrue(out.any { it.stableId == preferred.stableId })
        assertTrue(out.none { it.stableId == copy.stableId })
        assertEquals(401, out.size)
    }

    @Test
    fun widgetRows_fallbackTopsUpShortQueue() {
        val queue = listOf(track("a"), track("b"))
        val fallback = listOf(track("a"), track("b"), track("f1"))
        val rows = widgetNextRows(queue, currentIndex = 0, currentStableId = "a", fallback = fallback)
        assertEquals(listOf("b", "f1"), rows.map { it.stableId })
    }

    @Test
    fun bufferingWatchdog_onlyWhenStuck() {
        assertTrue(shouldTriggerBufferingWatchdog(9_000L, 0L, 0L))
        assertTrue(shouldTriggerBufferingWatchdog(12_000L, 30_000L, 30_400L))
        assertEquals(false, shouldTriggerBufferingWatchdog(8_000L, 0L, 0L))
        assertEquals(false, shouldTriggerBufferingWatchdog(9_000L, 0L, 5_000L))
    }

    @Test
    fun widgetRows_fallbackWhenQueueExhausted() {
        val queue = listOf(track("a"))
        val fallback = listOf(track("a"), track("f1"), track("f2"))
        val rows = widgetNextRows(queue, currentIndex = 0, currentStableId = "a", fallback = fallback)
        assertEquals(listOf("f1", "f2"), rows.map { it.stableId })
    }
}
