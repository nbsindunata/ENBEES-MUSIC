package com.example

import com.example.data.lyrics.EnbeesLyricsCommunity
import com.example.data.lyrics.LrcParser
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
    fun submissionIssueUrl_stillTooLongAfterCompaction_returnsNullForClipboardFallback() {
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

    @Test
    fun shiftAllTimestamps_movesEveryLineAndWordOnce() {
        val raw = "[00:14.40]<00:14.40>You <00:14.71>stepped\n" +
            "[00:20.79]<00:20.79>Yes, <00:21.00>you"
        val shifted = LrcParser.shiftAllTimestamps(raw, 1500L)
        assertTrue(shifted.contains("[00:15.90]<00:15.90>You <00:16.21>stepped"))
        assertTrue(shifted.contains("[00:22.29]<00:22.29>Yes, <00:22.50>you"))
        val earlier = LrcParser.shiftAllTimestamps(raw, -20_000L)
        assertTrue(earlier.startsWith("[00:00.00]"))
    }

    @Test
    fun shiftAllTimestamps_fullSixtySecondsBothWays() {
        // Some lyrics start up to a minute off: the whole +/-60 second
        // range must move every line and word timestamp together.
        val raw = "[00:14.40]<00:14.40>You <00:14.71>stepped\n" +
            "[01:20.79]<01:20.79>Yes, <01:21.00>you"
        val later = LrcParser.shiftAllTimestamps(raw, 60_000L)
        assertTrue(later.contains("[01:14.40]<01:14.40>You <01:14.71>stepped"))
        assertTrue(later.contains("[02:20.79]<02:20.79>Yes, <02:21.00>you"))
        val earlier = LrcParser.shiftAllTimestamps(later, -60_000L)
        assertEquals(raw, earlier)
    }

    @Test
    fun compactLineLyrics_enhancedWordTagsFitIssueUrl() {
        // Screenshot case: word-level ELRC pushed the URL past the
        // limit into a share sheet. Line-level compaction must fit.
        val enhanced = (1..60).joinToString("\n") { i ->
            val sec = i * 3
            "[%02d:%02d.00]".format(sec / 60, sec % 60) +
                (1..8).joinToString("") { w ->
                    "<%02d:%02d.%02d>kata$w ".format(sec / 60, sec % 60, w * 10)
                }
        }
        val compact = EnbeesLyricsCommunity.compactLineLyrics(enhanced)
        assertFalse(compact.contains("<"))
        assertTrue(compact.lines().size == 60)
        assertNotNull(
            EnbeesLyricsCommunity.submissionIssueUrl(
                "I Just Might", "Bruno Mars", "", 213.0, enhanced
            )
        )
    }

    @Test
    fun fallbackIssueUrl_shortAndNoCredential() {
        val url = EnbeesLyricsCommunity.fallbackIssueUrl("Physical", "Dua Lipa")
        assertTrue(url.startsWith("https://github.com/nbsindunata/enbees-lyrics/issues/new"))
        assertTrue(url.length < 1000)
        assertFalse(url.contains("ghp_"))
        assertFalse(url.contains("github_pat"))
    }

    @Test
    fun submissionJson_compactLyricsEscapedAndNoCredential() {
        val json = EnbeesLyricsCommunity.submissionJson(
            title = "Physical \"Live\"",
            artist = "Dua Lipa",
            album = "Future Nostalgia",
            durationSec = 194.0,
            rawLyrics = "[00:01.00]<00:01.00>Satu\n[00:03.00]Dua\n[00:05.00]Tiga"
        )
        assertTrue(json.contains("\"durationSec\": 194"))
        assertTrue(json.contains("Physical \\\"Live\\\""))
        assertTrue(json.contains("[00:01.00] Satu\\n[00:03.00] Dua"))
        assertFalse(json.contains("<00:01.00>"))
        assertFalse(json.contains("token", ignoreCase = true))
        assertFalse(json.contains("ghp_"))
        assertFalse(json.contains("github_pat"))
        assertTrue(
            EnbeesLyricsCommunity.SUBMIT_URL ==
                "https://enbees-lyrics.nyoman-sindunata.workers.dev/submit"
        )
    }

    @Test
    fun parseSubmitResponse_successAndFailure() {
        val ok = EnbeesLyricsCommunity.parseSubmitResponse(
            200, "{\"ok\":true,\"issueNumber\":7,\"issueUrl\":\"https://example.invalid/7\"}"
        )
        assertTrue(ok.ok)
        assertEquals(7, ok.issueNumber)
        assertNull(ok.error)

        val rate = EnbeesLyricsCommunity.parseSubmitResponse(
            429, "{\"ok\":false,\"error\":\"terlalu banyak kiriman, coba lagi nanti\"}"
        )
        assertFalse(rate.ok)
        assertEquals("terlalu banyak kiriman, coba lagi nanti", rate.error)

        // A 200 without ok:true is not a success, and a non-JSON body
        // still yields an honest error instead of a crash.
        assertFalse(EnbeesLyricsCommunity.parseSubmitResponse(200, "hello").ok)
        assertFalse(EnbeesLyricsCommunity.parseSubmitResponse(502, null).ok)
    }
}
