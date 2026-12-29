package com.example.data.lyrics

import java.net.URLEncoder
import java.text.Normalizer
import kotlin.math.abs

/**
 * Community lyrics revisions ("Revisi Enbees Music") backed by a public
 * GitHub repository that only holds lyric files plus an index.
 *
 * Security design, deliberately:
 * - Reading needs no credential at all: the app fetches index.json and
 *   the .lrc file from raw.githubusercontent.com anonymously.
 * - Writing NEVER uses a token embedded in the APK. Any secret shipped
 *   inside an APK can be extracted by decompiling it, and a GitHub
 *   write token would let anyone vandalise or delete the whole lyrics
 *   repository. Obfuscation, BuildConfig, native code and split-string
 *   tricks do not change that; the app must be able to read the secret,
 *   so an attacker can too.
 * - The Upload button therefore submits a revision for moderation: it
 *   opens a prefilled GitHub issue in the user's own browser session
 *   (their own GitHub login, or the maintainer's). Enhanced word-level
 *   timestamps are compacted to plain line-level LRC for the
 *   submission, because word tags made real songs too long for a URL
 *   and forced an Android share sheet; line timing is what a revision
 *   actually changes. Nothing
 *   becomes visible to other users until the maintainer merges the
 *   file and its index entry into the repository.
 * - A future one-tap upload must put the write token on a server the
 *   maintainer controls (for example a small serverless worker that
 *   validates the payload, rate-limits, and opens a pull request), or
 *   use GitHub OAuth device flow so each uploader writes with their
 *   own account. The token must never move into the app.
 */
object EnbeesLyricsCommunity {

    const val SOURCE_LABEL = "Revisi Enbees Music"

    // Public lyrics-only repository. It does not exist yet; the
    // maintainer creates it once (template prepared beside staging)
    // and every read below simply finds nothing until then.
    const val REPO_OWNER = "nbsindunata"
    const val REPO_NAME = "enbees-lyrics"
    const val REPO_BRANCH = "main"

    const val INDEX_URL =
        "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$REPO_BRANCH/index.json"

    private const val RAW_BASE =
        "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$REPO_BRANCH/"

    // GitHub issue URLs stop being reliable well before this; the rare
    // still-longer submission is copied to the clipboard and the issue
    // page opened for pasting, never a share sheet.
    const val MAX_ISSUE_URL_LENGTH = 7_500

    data class IndexEntry(
        val title: String,
        val artist: String,
        val album: String,
        val durationSec: Double?,
        val file: String
    )

    /** Lowercase, strip accents and punctuation, collapse whitespace. */
    fun normalize(value: String): String {
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
        val withoutAccents = decomposed.replace(Regex("\\p{Mn}+"), "")
        return withoutAccents
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
    }

    private val versionMarkers = listOf(
        "remix", "cover", "live", "acoustic", "karaoke", "instrumental",
        "sped up", "slowed", "nightcore", "reverb", "mashup", "extended"
    )

    private fun markersOf(text: String): Set<String> {
        val normalized = " ${normalize(text)} "
        return versionMarkers.filter { normalized.contains(" $it ") }.toSet()
    }

    /**
     * A community revision only fits the same song: normalized title
     * and artist must agree, version markers (remix, live, cover and
     * friends) must match exactly, and known durations must be close.
     * The repository is moderated, but the client still refuses a
     * revision that does not describe this track.
     */
    fun matchesTrack(
        trackTitle: String,
        trackArtist: String,
        trackAlbum: String,
        trackDurationSec: Double,
        entry: IndexEntry
    ): Boolean {
        val title = normalize(trackTitle)
        val entryTitle = normalize(entry.title)
        if (title.isBlank() || entryTitle.isBlank()) return false
        if (title != entryTitle &&
            !title.startsWith("$entryTitle ") &&
            !entryTitle.startsWith("$title ")
        ) {
            return false
        }
        val artist = normalize(trackArtist)
        val entryArtist = normalize(entry.artist)
        if (artist.isBlank() || entryArtist.isBlank()) return false
        if (artist != entryArtist &&
            !artist.contains(entryArtist) &&
            !entryArtist.contains(artist)
        ) {
            return false
        }
        if (markersOf("$trackTitle $trackAlbum") != markersOf("${entry.title} ${entry.album}")) {
            return false
        }
        val entryDuration = entry.durationSec
        if (trackDurationSec > 0.0 && entryDuration != null && entryDuration > 0.0 &&
            abs(entryDuration - trackDurationSec) > 20.0
        ) {
            return false
        }
        return true
    }

    /** Only plain repo-relative lyric paths may be fetched. */
    fun rawFileUrl(file: String): String? {
        val clean = file.trim().trimStart('/')
        if (!clean.startsWith("lyrics/") || clean.contains("..") ||
            clean.contains('\\') || !clean.endsWith(".lrc", ignoreCase = true)
        ) {
            return null
        }
        return RAW_BASE + clean.split('/').joinToString("/") {
            URLEncoder.encode(it, "UTF-8").replace("+", "%20")
        }
    }

    fun slug(value: String): String =
        normalize(value).replace(' ', '-').ifBlank { "unknown" }

    /** Suggested repository path for a submitted revision. */
    fun suggestedFilePath(title: String, artist: String, durationSec: Double): String {
        val durationPart = if (durationSec > 0.0) "-${durationSec.toInt()}s" else ""
        return "lyrics/${slug(artist)}/${slug(title)}$durationPart.lrc"
    }

    /**
     * A shareable revision must carry timestamps; plain text cannot
     * prove its timing against another copy of the song.
     */
    fun isUploadableRevision(rawText: String): Boolean =
        LrcParser.parseSyncedLrc(rawText).size >= 3

    /**
     * Line-level LRC for submission: drops enhanced word tags
     * (<mm:ss.xx> per word), which tripled the size and pushed real
     * songs past the issue-URL limit into a share sheet. The revised
     * line timing (including a whole-song shift) is preserved exactly;
     * [offset:] is baked in by the parser.
     */
    fun compactLineLyrics(rawLyrics: String): String {
        val lines = LrcParser.parseSyncedLrc(rawLyrics)
        if (lines.isEmpty()) return rawLyrics.trim()
        return lines.joinToString("\n") { line ->
            "${LrcParser.formatTimestampMs(line.timeMs)} ${line.text.trim()}"
        }
    }

    fun submissionTitle(title: String, artist: String): String =
        "[Revisi Lirik] $artist - $title"

    fun submissionBody(
        title: String,
        artist: String,
        album: String,
        durationSec: Double,
        rawLyrics: String
    ): String {
        val durationText = if (durationSec > 0.0) durationSec.toInt().toString() else ""
        return buildString {
            appendLine("Revisi lirik manual dari aplikasi ENBEES-MUSIC.")
            appendLine()
            appendLine("- Judul: $title")
            appendLine("- Artis: $artist")
            appendLine("- Album: $album")
            appendLine("- Durasi (detik): $durationText")
            appendLine("- File tujuan: ${suggestedFilePath(title, artist, durationSec)}")
            appendLine()
            appendLine("Entri index.json:")
            appendLine("```json")
            appendLine(
                "{\"title\": ${jsonString(title)}, \"artist\": ${jsonString(artist)}, " +
                    "\"album\": ${jsonString(album)}, " +
                    "\"durationSec\": ${durationText.ifBlank { "null" }}, " +
                    "\"file\": ${jsonString(suggestedFilePath(title, artist, durationSec))}}"
            )
            appendLine("```")
            appendLine()
            appendLine("Lirik (.lrc):")
            appendLine("```lrc")
            appendLine(compactLineLyrics(rawLyrics))
            appendLine("```")
        }
    }

    private fun jsonString(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    /**
     * Prefilled GitHub issue URL, or null when even the compacted
     * line-level lyrics are too long to travel inside a URL; the caller
     * then copies the body to the clipboard and opens
     * [fallbackIssueUrl] for pasting.
     * The URL carries only the lyrics and track metadata the user is
     * submitting; no credential of any kind.
     */
    fun submissionIssueUrl(
        title: String,
        artist: String,
        album: String,
        durationSec: Double,
        rawLyrics: String
    ): String? {
        val encodedTitle = URLEncoder.encode(submissionTitle(title, artist), "UTF-8")
        val encodedBody = URLEncoder.encode(
            submissionBody(title, artist, album, durationSec, rawLyrics), "UTF-8"
        )
        val url = "https://github.com/$REPO_OWNER/$REPO_NAME/issues/new" +
            "?title=$encodedTitle&body=$encodedBody"
        return url.takeIf { it.length <= MAX_ISSUE_URL_LENGTH }
    }

    /**
     * Short prefilled issue page for the rare submission whose compacted
     * lyrics still exceed the URL limit. The full body travels via the
     * clipboard instead; still no credential anywhere.
     */
    fun fallbackIssueUrl(title: String, artist: String): String {
        val encodedTitle = URLEncoder.encode(submissionTitle(title, artist), "UTF-8")
        val encodedBody = URLEncoder.encode(
            "Revisi lirik terlalu panjang untuk URL, isi lengkapnya sudah " +
                "disalin ke clipboard. Tempel (paste) di sini, lalu kirim.",
            "UTF-8"
        )
        return "https://github.com/$REPO_OWNER/$REPO_NAME/issues/new" +
            "?title=$encodedTitle&body=$encodedBody"
    }
}
