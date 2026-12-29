package com.example

import com.example.data.lyrics.EnbeesLyricsCommunity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnbeesLyricsCommunityTest {

    private val entry = EnbeesLyricsCommunity.IndexEntry(
        title = "Physical",
        artist = "Dua Lipa",
        album = "Future Nostalgia",
        durationSec = 194.0,
        file = "lyrics/dua-lipa/physical-194s.lrc"
    )

    @Test
    fun matchesTrack_sameSongCloseDuration_matches() {
        assertTrue(
            EnbeesLyricsCommunity.matchesTrack(
                trackTitle = "Physical",
                trackArtist = "Dua Lipa",
                trackAlbum = "Future Nostalgia",
                trackDurationSec = 195.0,
                entry = entry
            )
        )
    }

    @Test
    fun matchesTrack_farDurationOrRemix_rejected() {
        assertFalse(
            EnbeesLyricsCommunity.matchesTrack(
                "Physical", "Dua Lipa", "Future Nostalgia", 260.0, entry
            )
        )
        assertFalse(
            EnbeesLyricsCommunity.matchesTrack(
                "Physical (Remix)", "Dua Lipa", "Future Nostalgia", 194.0, entry
            )
        )
        assertFalse(
            EnbeesLyricsCommunity.matchesTrack(
                "Physical", "Other Artist", "Future Nostalgia", 194.0, entry
            )
        )
    }

    @Test
    fun rawFileUrl_onlyPlainLyricsPaths() {
        assertNotNull(EnbeesLyricsCommunity.rawFileUrl(entry.file))
        assertNull(EnbeesLyricsCommunity.rawFileUrl("../secret.lrc"))
        assertNull(EnbeesLyricsCommunity.rawFileUrl("lyrics/../../etc/passwd"))
        assertNull(EnbeesLyricsCommunity.rawFileUrl("https://example.com/x.lrc"))
    }

    @Test
    fun uploadableRevision_requiresSyncedTimestamps() {
        assertTrue(
            EnbeesLyricsCommunity.isUploadableRevision(
                "[00:01.00] Satu\n[00:03.00] Dua\n[00:05.00] Tiga"
            )
        )
        assertFalse(EnbeesLyricsCommunity.isUploadableRevision("Satu\nDua\nTiga"))
    }

    @Test
    fun submissionIssueUrl_carriesLyricsAndNoCredential() {
        val url = EnbeesLyricsCommunity.submissionIssueUrl(
            title = "Physical",
            artist = "Dua Lipa",
            album = "Future Nostalgia",
            durationSec = 194.0,
            rawLyrics = "[00:01.00] Satu\n[00:03.00] Dua\n[00:05.00] Tiga"
        )
        assertNotNull(url)
        assertTrue(url!!.startsWith("https://github.com/nbsindunata/enbees-lyrics/issues/new"))
        assertFalse(url.contains("token", ignoreCase = true))
        assertFalse(url.contains("ghp_"))
        assertFalse(url.contains("github_pat"))
    }

    @Test
    fun submissionIssueUrl_tooLongFallsBackToShare() {
        val longLyrics = (1..400).joinToString("\n") { "[00:0${it % 10}.00] Baris lirik nomor $it yang cukup panjang" }
        assertNull(
            EnbeesLyricsCommunity.submissionIssueUrl(
                "Physical", "Dua Lipa", "Future Nostalgia", 194.0, longLyrics
            )
        )
    }

    @Test
    fun suggestedFilePath_isStableSlug() {
        assertEquals(
            "lyrics/dua-lipa/physical-194s.lrc",
            EnbeesLyricsCommunity.suggestedFilePath("Physical", "Dua Lipa", 194.0)
        )
    }
}
