package com.example.data.lyrics

data class LrcLine(
    val timeMs: Long,
    val text: String
)

object LrcParser {
    private val TIMESTAMP_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")

    fun parseSyncedLrc(rawLrc: String): List<LrcLine> {
        if (rawLrc.isBlank()) return emptyList()
        val lines = mutableListOf<LrcLine>()
        rawLrc.lines().forEach { line ->
            val matches = TIMESTAMP_REGEX.findAll(line).toList()
            if (matches.isNotEmpty()) {
                val lyricText = line.replace(TIMESTAMP_REGEX, "").trim()
                if (lyricText.isNotBlank()) {
                    matches.forEach { match ->
                        val min = match.groupValues[1].toLongOrNull() ?: 0L
                        val sec = match.groupValues[2].toLongOrNull() ?: 0L
                        val fracStr = match.groupValues.getOrNull(3).orEmpty()
                        val ms = when (fracStr.length) {
                            1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                            2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                            3 -> fracStr.toLongOrNull() ?: 0L
                            else -> 0L
                        }
                        val totalMs = (min * 60_000L) + (sec * 1000L) + ms
                        lines += LrcLine(timeMs = totalMs, text = lyricText)
                    }
                }
            }
        }
        return lines.sortedBy { it.timeMs }
    }

    fun findActiveLineIndex(lines: List<LrcLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var active = -1
        for (i in lines.indices) {
            if (lines[i].timeMs <= positionMs + 150L) {
                active = i
            } else {
                break
            }
        }
        return active
    }

    fun formatTimestampMs(timeMs: Long): String {
        val safeMs = timeMs.coerceAtLeast(0L)
        val totalSeconds = safeMs / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val centis = (safeMs % 1000L) / 10L
        return String.format(java.util.Locale.US, "[%02d:%02d.%02d]", minutes, seconds, centis)
    }

    fun formatLrc(lines: List<LrcLine>): String {
        if (lines.isEmpty()) return ""
        return lines
            .sortedBy { it.timeMs }
            .joinToString("\n") { line ->
                "${formatTimestampMs(line.timeMs)} ${line.text.trim()}"
            }
    }

    fun shiftSyncedLrc(rawLrc: String, deltaMs: Long): String {
        val parsed = parseSyncedLrc(rawLrc)
        if (parsed.isEmpty()) return rawLrc
        val shifted = parsed.map { line ->
            line.copy(timeMs = (line.timeMs + deltaMs).coerceAtLeast(0L))
        }
        return formatLrc(shifted)
    }
}
