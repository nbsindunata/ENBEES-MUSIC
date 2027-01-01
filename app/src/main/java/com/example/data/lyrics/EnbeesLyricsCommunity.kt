package com.example.data.lyrics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.text.Normalizer
import java.util.concurrent.TimeUnit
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
 * - The Upload button therefore POSTs the revision to the maintainer's
 *   lyrics server (a Cloudflare Worker). The GitHub write token lives
 *   only as a secret on that server; the Worker validates the payload,
 *   rate-limits, and opens a moderated GitHub issue. The app sends no
 *   credential of any kind, and nothing becomes visible to other users
 *   until the maintainer merges the file and its index entry.
 * - Enhanced word-level timestamps are compacted to plain line-level
 *   LRC for the submission; line timing is what a revision changes.
 * - The prefilled-issue URL helpers below remain only as a documented
 *   fallback shape; the app itself uploads in-app via the Worker and
 *   never opens a browser or share sheet for it.
 */
object EnbeesLyricsCommunity {

    const val SOURCE_LABEL = "Revisi Enbees Music"

    // Public lyrics-only repository (created 2026-12-29).
    const val REPO_OWNER = "nbsindunata"
    const val REPO_NAME = "enbees-lyrics"
    const val REPO_BRANCH = "main"

    const val INDEX_URL =
        "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$REPO_BRANCH/index.json"

    // Maintainer lyrics server (Cloudflare Worker, deployed
    // 2026-12-29). It holds the GitHub write token as a server secret;
    // this URL is public and carries no credential.
    // Own domain first: workers.dev is unreliable on some mobile
    // networks (upload failures 2026-12-31); keep it as fallback.
    val SUBMIT_URLS = listOf(
        "https://lirik.enbees.my.id/submit",
        "https://enbees-lyrics.nyoman-sindunata.workers.dev/submit"
    )

    private const val RAW_BASE =
        "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$REPO_BRANCH/"

    // Legacy fallback helpers only: GitHub issue URLs stop being
    // reliable well before this length. The app uploads via SUBMIT_URL.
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

    private fun jsonString(value: String): String = buildString {
        append('"')
        for (ch in value) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) {
                    append("\\u%04x".format(ch.code))
                } else {
                    append(ch)
                }
            }
        }
        append('"')
    }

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

    /** Outcome of an in-app revision upload via the lyrics server. */
    data class SubmitResult(
        val ok: Boolean,
        val issueNumber: Int?,
        val error: String?
    )

    /**
     * JSON body for the lyrics server: track metadata plus compacted
     * line-level LRC. No credential of any kind is included.
     */
    fun submissionJson(
        title: String,
        artist: String,
        album: String,
        durationSec: Double,
        rawLyrics: String
    ): String {
        val duration = if (durationSec > 0.0) durationSec.toInt().toString() else "0"
        return "{" +
            "\"title\": ${jsonString(title)}, " +
            "\"artist\": ${jsonString(artist)}, " +
            "\"album\": ${jsonString(album)}, " +
            "\"durationSec\": $duration, " +
            "\"lyrics\": ${jsonString(compactLineLyrics(rawLyrics))}" +
            "}"
    }

    /**
     * Parse the lyrics server reply. The server answers
     * {"ok":true,"issueNumber":N,...} on success and
     * {"ok":false,"error":"..."} on failure, with an Indonesian,
     * user-safe error message that never echoes GitHub's response.
     */
    fun parseSubmitResponse(httpCode: Int, body: String?): SubmitResult {
        val text = body.orEmpty()
        val ok = httpCode in 200..299 &&
            Regex("\"ok\"\\s*:\\s*true").containsMatchIn(text)
        if (ok) {
            val issue = Regex("\"issueNumber\"\\s*:\\s*(\\d+)")
                .find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
            return SubmitResult(ok = true, issueNumber = issue, error = null)
        }
        val error = Regex("\"error\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
            .find(text)?.groupValues?.getOrNull(1)
            ?.replace("\\\"", "\"")
            ?.replace("\\\\", "\\")
            ?.takeIf { it.isNotBlank() }
        return SubmitResult(
            ok = false,
            issueNumber = null,
            error = error ?: "server lirik menjawab $httpCode"
        )
    }

    private val submitClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Upload a revision in-app: POST to the lyrics server, which opens
     * the moderated GitHub issue with its own secret token. Runs on IO;
     * every failure is reported honestly and the caller keeps the local
     * copy, so a failed upload never loses the revision.
     */
    suspend fun submitRevision(
        title: String,
        artist: String,
        album: String,
        durationSec: Double,
        rawLyrics: String,
        context: android.content.Context? = null
    ): SubmitResult = withContext(Dispatchers.IO) {
        // One automatic retry: a single dropped connection on mobile
        // data should not lose the upload (2026-12-30).
        var lastFailure: Throwable? = null
        for ((attempt, submitUrl) in SUBMIT_URLS.withIndex()) {
            val result = runCatching {
            val request = Request.Builder()
                .url(submitUrl)
                .header("User-Agent", "EnbeesMusic/1.1 (Android Hi-Res Player)")
                .post(
                    submissionJson(title, artist, album, durationSec, rawLyrics)
                        .toRequestBody("application/json; charset=utf-8".toMediaType())
                )
                .build()
            submitClient.newCall(request).execute().use { response ->
                parseSubmitResponse(response.code, response.body?.string())
            }
            }
            result.onSuccess { return@withContext it }
            val failure = result.exceptionOrNull()
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            lastFailure = failure
            if (attempt == 0) kotlinx.coroutines.delay(1_500L)
        }
        // Queue it: a dropped connection must not lose the
        // revision. Retried automatically on next app open.
        if (context != null) {
            runCatching {
                val dir = java.io.File(
                    context.applicationContext.filesDir, "pending_lyrics_uploads"
                ).apply { mkdirs() }
                val name = "pending_${System.currentTimeMillis()}.json"
                java.io.File(dir, name).writeText(
                    submissionJson(title, artist, album, durationSec, rawLyrics)
                )
            }
        }
        SubmitResult(
            ok = false,
            issueNumber = null,
            error = "tidak bisa menghubungi server lirik" +
                (lastFailure?.message?.takeIf { it.isNotBlank() }
                    ?.let { " ($it)" } ?: "")
        )
    }

    suspend fun retryPendingUploads(context: android.content.Context) {
        withContext(Dispatchers.IO) {
            val dir = java.io.File(
                context.applicationContext.filesDir, "pending_lyrics_uploads"
            )
            val files = dir.listFiles()?.sortedBy { it.name } ?: return@withContext
            for (file in files) {
                val body = runCatching { file.readText() }.getOrNull() ?: continue
                var ok = false
                for (submitUrl in SUBMIT_URLS) {
                ok = runCatching {
                    val request = Request.Builder()
                        .url(submitUrl)
                        .header("User-Agent", "EnbeesMusic/1.1 (Android Hi-Res Player)")
                        .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                    submitClient.newCall(request).execute().use { response ->
                        parseSubmitResponse(response.code, response.body?.string()).ok
                    }
                }.getOrDefault(false)
                if (ok) break
                }
                if (ok) file.delete() else break
            }
        }
    }
}
