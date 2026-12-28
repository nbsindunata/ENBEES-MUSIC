package com.example.data.lyrics

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class LyricWord(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

data class LrcLine(
    val timeMs: Long,
    val text: String,
    val endTimeMs: Long? = null,
    val words: List<LyricWord> = emptyList()
)

data class LyricsPlusParseResult(
    val syncedElrc: String,
    val plainLyrics: String,
    val sourceLabel: String,
    val hasWordTiming: Boolean,
    val metadataTitle: String = "",
    val metadataArtist: String = "",
    val metadataDurationSec: Double? = null
)

object LrcParser {
    private val TIMESTAMP_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val WORD_TAG_REGEX = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>""")
    private val OFFSET_REGEX = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)

    private fun parseTimeParts(minStr: String, secStr: String, fracStr: String): Long {
        val min = minStr.toLongOrNull() ?: 0L
        val sec = secStr.toLongOrNull() ?: 0L
        val ms = when (fracStr.length) {
            1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
            2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
            3 -> fracStr.toLongOrNull() ?: 0L
            else -> 0L
        }
        return (min * 60_000L) + (sec * 1000L) + ms
    }

    fun parseSyncedLrc(rawLrc: String): List<LrcLine> {
        if (rawLrc.isBlank()) return emptyList()
        // LRC [offset:] tag: positive shifts lyrics earlier, negative
        // later. Ignoring it left whole files systematically early or
        // late by the tagged amount.
        val offsetMs = OFFSET_REGEX.find(rawLrc)?.groupValues?.getOrNull(1)
            ?.toLongOrNull()?.coerceIn(-30_000L, 30_000L) ?: 0L
        val lines = mutableListOf<LrcLine>()
        rawLrc.lines().forEach { line ->
            val matches = TIMESTAMP_REGEX.findAll(line).toList()
            if (matches.isNotEmpty()) {
                val body = line.replace(TIMESTAMP_REGEX, "").trim()
                val wordMatches = WORD_TAG_REGEX.findAll(body).toList()
                val lyricText = body.replace(WORD_TAG_REGEX, "").trim()
                if (lyricText.isNotBlank()) {
                    matches.forEach { match ->
                        val totalMs = (parseTimeParts(
                            match.groupValues[1],
                            match.groupValues[2],
                            match.groupValues.getOrNull(3).orEmpty()
                        ) - offsetMs).coerceAtLeast(0L)
                        val (parsedWords, parsedEndMs) = if (wordMatches.isNotEmpty()) {
                            parseEnhancedWords(body, wordMatches, totalMs, offsetMs)
                        } else {
                            emptyList<LyricWord>() to null
                        }
                        lines += LrcLine(
                            timeMs = totalMs,
                            text = lyricText,
                            endTimeMs = parsedEndMs,
                            words = parsedWords
                        )
                    }
                }
            }
        }
        return lines.sortedBy { it.timeMs }
    }

    private fun parseEnhancedWords(
        body: String,
        matches: List<MatchResult>,
        lineStartMs: Long,
        offsetMs: Long = 0L
    ): Pair<List<LyricWord>, Long?> {
        val rawSegments = mutableListOf<Pair<Long, String>>()
        var explicitEndMs: Long? = null
        for (i in matches.indices) {
            val m = matches[i]
            val ts = parseTimeParts(
                m.groupValues[1],
                m.groupValues[2],
                m.groupValues.getOrNull(3).orEmpty()
            ).minus(offsetMs).coerceAtLeast(lineStartMs)
            val startIdx = m.range.last + 1
            val endIdx = if (i + 1 < matches.size) matches[i + 1].range.first else body.length
            val chunk = body.substring(startIdx, endIdx)
            if (i == matches.lastIndex && chunk.isBlank()) {
                explicitEndMs = ts
            } else if (chunk.isNotEmpty()) {
                rawSegments += ts to chunk
            }
        }
        if (rawSegments.isEmpty()) return emptyList<LyricWord>() to explicitEndMs
        val words = rawSegments.mapIndexed { idx, (startMs, chunk) ->
            val nextStart = rawSegments.getOrNull(idx + 1)?.first
                ?: explicitEndMs
                ?: (startMs + (chunk.trim().length.coerceAtLeast(2) * 85L).coerceIn(180L, 900L))
            LyricWord(
                startMs = startMs,
                endMs = nextStart.coerceAtLeast(startMs + 40L),
                text = chunk
            )
        }
        return words to (explicitEndMs ?: words.lastOrNull()?.endMs)
    }

    fun findActiveLineIndex(lines: List<LrcLine>, positionMs: Long): Int {
        // No early bias: the old +120ms activated the next line before
        // its timestamp while the sweep still used the raw position,
        // so lines visibly jumped ahead of the vocal.
        var lo = 0
        var hi = lines.size - 1
        var active = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                active = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return active
    }

    /**
     * Computes a smooth 0f..1f horizontal karaoke highlight progress across [line].
     * Uses exact word/syllable timings from YouLyPlus/ELRC when present, and falls back
     * to smooth proportional timing across the line window for standard LRC files.
     */
    fun computeLineSweepProgress(
        line: LrcLine,
        nextLineStartMs: Long?,
        positionMs: Long
    ): Float {
        if (line.text.isEmpty()) return 0f
        if (positionMs < line.timeMs) return 0f

        val words = line.words
        if (words.isNotEmpty()) {
            val totalChars = words.sumOf { it.text.length }.coerceAtLeast(1)
            var consumedChars = 0f
            for (word in words) {
                val len = word.text.length.toFloat()
                when {
                    positionMs >= word.endMs -> consumedChars += len
                    positionMs <= word.startMs -> return (consumedChars / totalChars).coerceIn(0f, 1f)
                    else -> {
                        val span = (word.endMs - word.startMs).coerceAtLeast(1L).toFloat()
                        val frac = ((positionMs - word.startMs).toFloat() / span).coerceIn(0f, 1f)
                        return ((consumedChars + len * frac) / totalChars).coerceIn(0f, 1f)
                    }
                }
            }
            return 1f
        }

        val estimatedEndMs = line.endTimeMs
            ?: nextLineStartMs?.let { nextStart ->
                val gap = (nextStart - line.timeMs).coerceAtLeast(400L)
                // Finish sweep slightly before the next line starts for natural breath pacing
                line.timeMs + (gap * 0.88f).toLong().coerceIn(500L, 6_500L)
            }
            ?: (line.timeMs + (line.text.length.coerceAtLeast(10) * 85L).coerceIn(1_800L, 5_500L))
        val span = (estimatedEndMs - line.timeMs).coerceAtLeast(350L).toFloat()
        return ((positionMs - line.timeMs).toFloat() / span).coerceIn(0f, 1f)
    }

    fun formatTimestampMs(timeMs: Long): String {
        val safeMs = timeMs.coerceAtLeast(0L)
        val totalSeconds = safeMs / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val centis = (safeMs % 1000L) / 10L
        return String.format(Locale.US, "[%02d:%02d.%02d]", minutes, seconds, centis)
    }

    private fun formatWordTimestampMs(timeMs: Long): String {
        val safeMs = timeMs.coerceAtLeast(0L)
        val totalSeconds = safeMs / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val centis = (safeMs % 1000L) / 10L
        return String.format(Locale.US, "<%02d:%02d.%02d>", minutes, seconds, centis)
    }

    fun formatLrc(lines: List<LrcLine>): String {
        if (lines.isEmpty()) return ""
        return lines
            .sortedBy { it.timeMs }
            .joinToString("\n") { line ->
                if (line.words.isNotEmpty()) {
                    val wordBody = buildString {
                        line.words.forEach { w ->
                            append(formatWordTimestampMs(w.startMs))
                            append(w.text)
                        }
                        val endMs = line.endTimeMs ?: line.words.lastOrNull()?.endMs
                        if (endMs != null) {
                            append(formatWordTimestampMs(endMs))
                        }
                    }
                    "${formatTimestampMs(line.timeMs)}$wordBody"
                } else {
                    "${formatTimestampMs(line.timeMs)} ${line.text.trim()}"
                }
            }
    }

    /**
     * Re-sync auto-fetched lyrics when this track's version runs longer
     * or shorter than the version the timestamps were made for (extended
     * intro/outro, slower upload, radio edit). The giveaway is the gap
     * after the last lyric line: a normal outro can leave up to ~40s.
     * A much larger gap means the extra time is spread through the song,
     * so every timestamp is stretched proportionally, anchored at the
     * first line (the intro offset the singer actually starts at stays).
     * Lyrics running past the track end are compressed the same way.
     * Manual/imported lyrics must not pass through here.
     */
    fun resyncSyncedLrcToTrackDuration(rawLrc: String, trackDurationMs: Long): String {
        if (trackDurationMs <= 0L) return rawLrc
        val parsed = parseSyncedLrc(rawLrc)
        if (parsed.size < 8) return rawLrc
        val firstStart = parsed.first().timeMs
        val gaps = parsed.zipWithNext { a, b -> b.timeMs - a.timeMs }
            .filter { it in 500L..30_000L }.sorted()
        val medianGap = if (gaps.isEmpty()) 3_500L else gaps[gaps.size / 2]
        val lastEnd = parsed.maxOf { it.endTimeMs ?: (it.timeMs + medianGap) }
        if (lastEnd <= firstStart + 30_000L) return rawLrc
        val outroGap = trackDurationMs - lastEnd
        // Normal outro: nothing to fix. This window must stay wide: many
        // songs end vocals 20-30s before the track ends (fade-out /
        // instrumental tail). Calm Down (3:59) ends singing at ~3:36;
        // the old 22s threshold read that 23s outro as a longer version
        // and stretched every timestamp ~5%, leaving lyrics ~6s behind
        // by the second chorus. Only a clearly abnormal gap (>40s of
        // silence after the last line, or lyrics running >15s past the
        // track end) means a genuinely different-length version.
        if (outroGap in -15_000L..40_000L) return rawLrc
        // Target outro ~15s; distribute the excess over the lyric body.
        val targetLastEnd = trackDurationMs - 15_000L
        if (targetLastEnd <= firstStart + 30_000L) return rawLrc
        val scale = (targetLastEnd - firstStart).toDouble() / (lastEnd - firstStart).toDouble()
        // The cap must cover a single's lyrics on its much longer music
        // video: Negoro Angin is a 5:12 single but the played MV track
        // runs 6:55, needing scale ~1.38. The old 1.20 cap rejected
        // that case and returned the raw timestamps, so the active
        // line ran ~20s ahead of the vocal by the first chorus.
        if (scale !in 0.70..1.50) return rawLrc
        return formatLrc(scaleLines(parsed, firstStart, scale))
    }

    /**
     * Proportional re-sync when both version durations are known at
     * fetch time (the candidate's catalog duration and this track's):
     * more trustworthy than guessing from the outro gap at display
     * time, and it stops the display-time resync from stretching a
     * second time. Anchored at the first line, like the outro-gap
     * variant. Small differences are left alone.
     */
    fun resyncSyncedLrcBetweenDurations(
        rawLrc: String,
        fromDurationMs: Long,
        toDurationMs: Long
    ): String {
        if (fromDurationMs <= 0L || toDurationMs <= 0L) return rawLrc
        if (kotlin.math.abs(toDurationMs - fromDurationMs) <= 20_000L) return rawLrc
        val parsed = parseSyncedLrc(rawLrc)
        if (parsed.size < 8) return rawLrc
        val firstStart = parsed.first().timeMs
        val scale = toDurationMs.toDouble() / fromDurationMs.toDouble()
        if (scale !in 0.70..1.50) return rawLrc
        return formatLrc(scaleLines(parsed, firstStart, scale))
    }

    private fun scaleLines(lines: List<LrcLine>, anchorMs: Long, scale: Double): List<LrcLine> {
        fun mapTime(t: Long): Long =
            (anchorMs + (t - anchorMs) * scale).toLong().coerceAtLeast(0L)
        return lines.map { line ->
            val newStart = mapTime(line.timeMs)
            val newEnd = line.endTimeMs?.let { mapTime(it).coerceAtLeast(newStart) }
            val newWords = line.words.map { w ->
                val ws = mapTime(w.startMs)
                val we = mapTime(w.endMs).coerceAtLeast(ws + 40L)
                w.copy(startMs = ws, endMs = we)
            }
            line.copy(timeMs = newStart, endTimeMs = newEnd, words = newWords)
        }
    }

    /**
     * The timing the local sync engine starts from. Auto-fetched lyrics
     * may belong to a shorter or longer version, so they keep the
     * proportional duration resync; manual and imported lyrics are used
     * exactly as supplied. There is no user offset: the local PCM
     * calibration is applied on top of these lines at display time.
     */
    fun displayBaseLines(rawLrc: String, source: String, trackDurationMs: Long): List<LrcLine> {
        val isAutoLyrics = listOf("LRCLIB", "YouLyPlus", "Lyrics.ovh", "LyricsPlus")
            .any { source.contains(it, ignoreCase = true) } &&
            !source.contains("Adjusted", ignoreCase = true) &&
            !rawLrc.contains("[re:EnbeesResync]")
        return parseSyncedLrc(
            if (isAutoLyrics) resyncSyncedLrcToTrackDuration(rawLrc, trackDurationMs) else rawLrc
        )
    }

    /**
     * Parses YouLyPlus / LyricsPlus v2 JSON (`/v2/lyrics/get`) into Enhanced LRC
     * preserving syllable/word timing inside Room's existing `syncedLyrics` column.
     */
    fun parseLyricsPlusJson(rawJson: String): LyricsPlusParseResult? {
        if (rawJson.isBlank()) return null
        return runCatching {
            val root = JSONObject(rawJson)
            if (root.optBoolean("error", false)) return@runCatching null
            val lyricsArray = root.optJSONArray("lyrics") ?: return@runCatching null
            if (lyricsArray.length() == 0) return@runCatching null

            val metadata = root.optJSONObject("metadata")
            val upstreamSource = metadata?.optString("source")?.takeIf { it.isNotBlank() }
                ?: metadata?.optString("provider")?.takeIf { it.isNotBlank() }
            val sourceLabel = if (!upstreamSource.isNullOrBlank()) {
                val pretty = upstreamSource.replaceFirstChar {
                    if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString()
                }
                "YouLyPlus ($pretty)"
            } else {
                "YouLyPlus (LyricsPlus)"
            }

            val parsedLines = mutableListOf<LrcLine>()
            val plainBuilder = mutableListOf<String>()
            var anyWordTiming = false

            for (i in 0 until lyricsArray.length()) {
                val item = lyricsArray.optJSONObject(i) ?: continue
                val lineText = item.optString("text").trim()
                val startMs = item.optLong("time", -1L).coerceAtLeast(0L)
                val durationMs = item.optLong("duration", 0L).coerceAtLeast(0L)
                val endMs = item.optLong("endTime", -1L).takeIf { it > startMs }
                    ?: if (durationMs > 0L) startMs + durationMs else null

                val wordsArray: JSONArray? = item.optJSONArray("syllabus")?.takeIf { it.length() > 0 }
                    ?: item.optJSONArray("words")?.takeIf { it.length() > 0 }

                val words = if (wordsArray != null) {
                    buildWordsFromJson(wordsArray, lineText, startMs, endMs)
                } else {
                    emptyList()
                }

                val resolvedText = lineText.ifBlank {
                    words.joinToString("") { it.text }.trim()
                }
                if (resolvedText.isBlank()) continue
                plainBuilder += resolvedText

                if (words.isNotEmpty()) {
                    anyWordTiming = true
                }
                if (item.has("time")) {
                    parsedLines += LrcLine(
                        timeMs = startMs,
                        text = resolvedText,
                        endTimeMs = endMs ?: words.lastOrNull()?.endMs,
                        words = words
                    )
                }
            }

            if (parsedLines.isEmpty() && plainBuilder.isEmpty()) return@runCatching null
            LyricsPlusParseResult(
                syncedElrc = formatLrc(parsedLines),
                plainLyrics = plainBuilder.joinToString("\n"),
                sourceLabel = sourceLabel,
                hasWordTiming = anyWordTiming,
                metadataTitle = metadata?.optString("title")?.trim().orEmpty(),
                metadataArtist = metadata?.optString("artist")?.trim().orEmpty(),
                metadataDurationSec = parseMetadataDurationSec(metadata)
            )
        }.getOrNull()
    }

    private fun parseMetadataDurationSec(metadata: JSONObject?): Double? {
        if (metadata == null) return null
        val numeric = metadata.optDouble("duration", 0.0)
        if (numeric > 0.0) return if (numeric > 10_000.0) numeric / 1000.0 else numeric
        val text = metadata.optString("totalDuration").trim()
        if (text.isBlank()) return null
        val parts = text.split(":").map { it.toDoubleOrNull() ?: return null }
        return when (parts.size) {
            2 -> parts[0] * 60.0 + parts[1]
            3 -> parts[0] * 3600.0 + parts[1] * 60.0 + parts[2]
            else -> null
        }?.takeIf { it > 0.0 }
    }

    private fun buildWordsFromJson(
        array: JSONArray,
        fallbackLineText: String,
        lineStartMs: Long,
        lineEndMs: Long?
    ): List<LyricWord> {
        val raw = mutableListOf<LyricWord>()
        for (j in 0 until array.length()) {
            val w = array.optJSONObject(j) ?: continue
            val chunk = w.optString("text")
            if (chunk.isEmpty()) continue
            val ws = w.optLong("time", lineStartMs).coerceAtLeast(0L)
            val wd = w.optLong("duration", 0L).coerceAtLeast(0L)
            val we = if (wd > 0L) ws + wd else ws + 240L
            val part = w.optString("part").lowercase(Locale.US)
            val isBg = w.optBoolean("isBackground", false)
            if (isBg || part == "background") continue
            raw += LyricWord(startMs = ws, endMs = we.coerceAtLeast(ws + 40L), text = chunk)
        }
        if (raw.isEmpty()) return emptyList()

        // Ensure natural spaces exist if upstream returned tokens without trailing whitespace
        val hasSpaces = raw.any { it.text.contains(' ') }
        val normalized = if (!hasSpaces && fallbackLineText.contains(' ') && raw.size > 1) {
            raw.mapIndexed { idx, word ->
                if (idx < raw.lastIndex) word.copy(text = "${word.text} ") else word
            }
        } else {
            raw
        }

        val last = normalized.last()
        val finalEnd = lineEndMs?.coerceAtLeast(last.endMs) ?: last.endMs
        return normalized.dropLast(1) + last.copy(endMs = finalEnd)
    }
}
