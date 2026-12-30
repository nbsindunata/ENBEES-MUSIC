package com.example.data.lyrics

import kotlin.math.abs
import kotlin.math.min

/**
 * One short PCM feature frame from the in-pipeline tap. [positionMs] is
 * the estimated media position of the frame, [vocalScore] is a local
 * vocal-likelihood score and [onsetScore] marks a fresh vocal-band
 * attack. No audio leaves the device and no speech is recognised.
 */
data class PcmVocalFrame(
    val trackUri: String,
    val positionMs: Long,
    val vocalScore: Float,
    val onsetScore: Float,
    val energy: Float
)

enum class LocalLyricsSyncPhase {
    IDLE,
    LISTENING,
    CALIBRATED,
    UNAVAILABLE
}

data class LocalLyricsCalibration(
    val trackUri: String,
    val shiftMs: Long = 0L,
    // User's own offset, layered on top of the automatic fit. Some
    // listeners like the line a touch earlier or later than the vocal,
    // so the manual control stays beside the local sync.
    val manualOffsetMs: Long = 0L,
    val scale: Double = 1.0,
    val confidence: Float = 0f,
    val observedMs: Long = 0L,
    val phase: LocalLyricsSyncPhase = LocalLyricsSyncPhase.LISTENING
)

/**
 * Local lyric timing calibration: lock the first vocal, nothing else.
 *
 * This is deliberately not presented as a trained neural network: it is
 * a small on-device signal model. The PCM tap scores likely vocal
 * activity from centre-channel dominance, vocal-band energy, zero
 * crossings and spectral attacks. This engine looks only for the first
 * sustained vocal attack near the intro, compares it with the first
 * lyric line, and shifts every timestamp by that one difference. The
 * LRC already carries its own timing after the first line, so later
 * verses are never re-matched: a repeated or similar verse cannot be
 * mistaken for the first one and pull the whole song onto the wrong
 * line, which a whole-song correlation could do.
 *
 * Proportional scaling is not inferred from the vocal pattern at all.
 * It is applied only when the track duration is far from the lyric
 * body's end (a genuinely different-length version, e.g. single
 * lyrics on a much longer music video). This engine is the only
 * automatic timing adjustment: no fetch-time or display-time resync
 * pre-stretches the lines. A separate manual offset can still be
 * layered on top. The stored LRC is never rewritten.
 */
object LocalLyricsSyncEngine {
    private const val MAX_SHIFT_MS = 3_000L
    // Below this the supplied timing already fits the first vocal;
    // onset detection latency alone is worth a few hundred ms, so a
    // smaller move would be chasing noise.
    private const val IDENTITY_SHIFT_MS = 400L
    // First-vocal lock confidence. Deliberately below the persistence
    // threshold in the ViewModel: the lock is re-derived from the
    // intro on every play instead of being saved and trusted blindly.
    private const val LOCK_CONFIDENCE = 0.58f

    fun transformLines(
        lines: List<LrcLine>,
        calibration: LocalLyricsCalibration?
    ): List<LrcLine> {
        if (lines.isEmpty() || calibration == null) return lines
        if (calibration.shiftMs == 0L && calibration.manualOffsetMs == 0L &&
            abs(calibration.scale - 1.0) < 0.0005) return lines
        val anchorMs = lines.first().timeMs
        // A saved AI shift beyond the lock window is a wrong intro
        // attack (Despacito 2026-12-30: correct LRC displayed ~4 s
        // early); ignore it, manual offset still applies.
        val aiShiftMs = calibration.shiftMs.takeIf { abs(it) <= MAX_SHIFT_MS } ?: 0L
        fun mapTime(timeMs: Long): Long =
            (anchorMs + (timeMs - anchorMs) * calibration.scale +
                aiShiftMs + calibration.manualOffsetMs)
                .toLong().coerceAtLeast(0L)
        return lines.map { line ->
            val start = mapTime(line.timeMs)
            val end = line.endTimeMs?.let { mapTime(it).coerceAtLeast(start) }
            val words = line.words.map { word ->
                val wordStart = mapTime(word.startMs)
                val wordEnd = mapTime(word.endMs).coerceAtLeast(wordStart + 40L)
                word.copy(startMs = wordStart, endMs = wordEnd)
            }
            line.copy(timeMs = start, endTimeMs = end, words = words)
        }
    }

    /**
     * Estimate the one constant shift from the first vocal attack.
     * Returns null when playback did not begin near the intro (a seek
     * or mid-song start must never re-lock onto a later, similar
     * verse), when no sustained attack after quieter audio is heard,
     * or when the first line has not been heard long enough yet.
     */
    fun estimate(
        trackUri: String,
        lines: List<LrcLine>,
        frames: List<PcmVocalFrame>,
        trackDurationMs: Long
    ): LocalLyricsCalibration? {
        if (lines.isEmpty() || frames.size < 40) return null
        val sortedFrames = frames
            .filter { it.trackUri == trackUri && it.positionMs >= 0L }
            .sortedBy { it.positionMs }
        if (sortedFrames.size < 40) return null
        val firstLineMs = lines.first().timeMs
        // Playback must really have begun near the intro. Starting or
        // seeking into the middle of the song keeps whatever shift was
        // already locked (or none); it never locks onto a later verse.
        if (sortedFrames.first().positionMs > min(5_000L, firstLineMs + 2_000L)) return null

        // The first vocal can only land within one shift window of the
        // first line, so later verses are not even scanned. This also
        // keeps the scan bounded however long the song has played.
        val scanUntilMs = firstLineMs + MAX_SHIFT_MS
        val onsetIndex = sortedFrames.indices.firstOrNull { index ->
            val frame = sortedFrames[index]
            if (frame.positionMs > scanUntilMs) return@firstOrNull false
            if (frame.vocalScore < 0.62f) return@firstOrNull false
            var sustainedCount = 0
            var j = index
            while (j < sortedFrames.size &&
                sortedFrames[j].positionMs <= frame.positionMs + 600L
            ) {
                if (sortedFrames[j].vocalScore >= 0.55f) sustainedCount++
                j++
            }
            if (sustainedCount < 3) return@firstOrNull false
            var quietSum = 0.0
            var quietCount = 0
            var k = index - 1
            while (k >= 0 && sortedFrames[k].positionMs >= frame.positionMs - 2_000L) {
                quietSum += sortedFrames[k].vocalScore
                quietCount++
                k--
            }
            val quietBefore = quietCount == 0 || quietSum / quietCount < 0.38
            quietBefore && (frame.onsetScore >= 0.30f || frame.positionMs <= 1_000L)
        } ?: return null

        val onsetMs = sortedFrames[onsetIndex].positionMs
        // Hear the first line actually being sung before trusting the
        // attack; a lone blip in the intro must not move every line.
        if (sortedFrames.last().positionMs < onsetMs + 4_000L) return null
        val rawShiftMs = onsetMs - firstLineMs
        if (abs(rawShiftMs) > MAX_SHIFT_MS) return null
        val shiftMs = if (abs(rawShiftMs) <= IDENTITY_SHIFT_MS) 0L else rawShiftMs

        return LocalLyricsCalibration(
            trackUri = trackUri,
            shiftMs = shiftMs,
            scale = durationScale(lines, trackDurationMs),
            confidence = LOCK_CONFIDENCE,
            observedMs = sortedFrames.last().positionMs - sortedFrames.first().positionMs,
            phase = LocalLyricsSyncPhase.CALIBRATED
        )
    }

    /**
     * Proportional scale from durations only, never from matching
     * later verses: a normal outro (up to ~40 s after the last line,
     * or lyrics running up to 15 s past the track end) means the same
     * version, so no scaling. Only a clearly different-length
     * version stretches, anchored at the first line.
     */
    private fun durationScale(lines: List<LrcLine>, trackDurationMs: Long): Double {
        if (trackDurationMs <= 0L || lines.size < 8) return 1.0
        val firstStart = lines.first().timeMs
        val gaps = lines.zipWithNext { a, b -> b.timeMs - a.timeMs }
            .filter { it in 500L..30_000L }.sorted()
        val medianGap = if (gaps.isEmpty()) 3_500L else gaps[gaps.size / 2]
        val lastEnd = lines.maxOf { it.endTimeMs ?: (it.timeMs + medianGap) }
        if (lastEnd <= firstStart + 30_000L) return 1.0
        val outroGap = trackDurationMs - lastEnd
        if (outroGap in -15_000L..40_000L) return 1.0
        val targetLastEnd = trackDurationMs - 15_000L
        if (targetLastEnd <= firstStart + 30_000L) return 1.0
        val scale = (targetLastEnd - firstStart).toDouble() / (lastEnd - firstStart).toDouble()
        return if (scale in 0.70..1.50) scale else 1.0
    }
}
