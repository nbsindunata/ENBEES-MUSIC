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
}
