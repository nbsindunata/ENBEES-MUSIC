package com.example.data.lyrics

import kotlin.math.abs
import kotlin.math.max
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
 * Local lyric timing calibration.
 *
 * This is deliberately not presented as a trained neural network: it is
 * a small on-device signal model. The PCM tap scores likely vocal
 * activity from centre-channel dominance, vocal-band energy, zero
 * crossings and spectral attacks. This engine then cross-correlates that
 * activity with the expected vocal windows and line onsets in the LRC.
 * It estimates a constant shift first and, after enough of the song has
 * been heard, a proportional scale as well. That covers a late vocal
 * entry and a single-versus-music-video duration mismatch without any
 * cloud request. A separate manual offset can still be layered on top.
 */
object LocalLyricsSyncEngine {
    private const val BIN_MS = 100L
    private const val MAX_SHIFT_MS = 20_000L
    private const val MIN_OBSERVED_MS = 18_000L
    // The first-vocal estimate may still rescue an early full
    // correlation that cannot pass yet (see estimate below), but only
    // while playback is still near the start of the song. After this
    // much listening, a rejected full fit stays rejected instead of
    // falling back to the weaker provisional signal.
    private const val PROVISIONAL_MAX_OBSERVED_MS = 60_000L
    private const val MIN_LINE_STARTS = 4
    private const val AFFINE_MIN_OBSERVED_MS = 75_000L

    fun transformLines(
        lines: List<LrcLine>,
        calibration: LocalLyricsCalibration?
    ): List<LrcLine> {
        if (lines.isEmpty() || calibration == null) return lines
        if (calibration.shiftMs == 0L && calibration.manualOffsetMs == 0L &&
            abs(calibration.scale - 1.0) < 0.0005) return lines
        val anchorMs = lines.first().timeMs
        fun mapTime(timeMs: Long): Long =
            (anchorMs + (timeMs - anchorMs) * calibration.scale +
                calibration.shiftMs + calibration.manualOffsetMs)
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

    fun estimate(
        trackUri: String,
        lines: List<LrcLine>,
        frames: List<PcmVocalFrame>,
        trackDurationMs: Long
    ): LocalLyricsCalibration? {
        val result = estimateInternal(trackUri, lines, frames, trackDurationMs)
        if (result != null) return result
        // Early-playback gap: crossing MIN_OBSERVED_MS switches from
        // the provisional first-vocal path to the full correlation,
        // but the full fit also needs MIN_LINE_STARTS observed line
        // starts. With lines ~8 s apart, 24 s of listening contains
        // only two sung starts, so every candidate is rejected and
        // the provisional estimate that would have succeeded a few
        // seconds earlier is never tried. While still early, fall
        // back to it; it keeps its own guards (playback must have
        // begun near the intro, sustained attack after quieter audio,
        // shifted windows must beat the unshifted ones) and its low
        // confidence, so it is never persisted.
        if (lines.size < MIN_LINE_STARTS) return null
        val sortedFrames = frames
            .filter { it.trackUri == trackUri && it.positionMs >= 0L }
            .sortedBy { it.positionMs }
        if (sortedFrames.size < 40) return null
        val observedMs = sortedFrames.last().positionMs - sortedFrames.first().positionMs
        if (observedMs !in MIN_OBSERVED_MS..PROVISIONAL_MAX_OBSERVED_MS) return null
        return estimateFromFirstVocal(trackUri, lines, sortedFrames, observedMs)
    }

    private fun estimateInternal(
        trackUri: String,
        lines: List<LrcLine>,
        frames: List<PcmVocalFrame>,
        trackDurationMs: Long
    ): LocalLyricsCalibration? {
        if (lines.size < MIN_LINE_STARTS || frames.size < 40) return null
        val sortedFrames = frames
            .filter { it.trackUri == trackUri && it.positionMs >= 0L }
            .sortedBy { it.positionMs }
        if (sortedFrames.size < 40) return null
        val firstObserved = sortedFrames.first().positionMs
        val lastObserved = sortedFrames.last().positionMs
        val observedMs = lastObserved - firstObserved
        if (observedMs < MIN_OBSERVED_MS) {
            return estimateFromFirstVocal(trackUri, lines, sortedFrames, observedMs)
        }

        val binCount = ((max(lastObserved, trackDurationMs.coerceAtLeast(lastObserved)) / BIN_MS) + 2)
            .toInt().coerceIn(2, 12_000)
        val vocal = FloatArray(binCount)
        val onset = FloatArray(binCount)
        val observed = BooleanArray(binCount)
        for (frame in sortedFrames) {
            val bin = (frame.positionMs / BIN_MS).toInt()
            if (bin !in 0 until binCount) continue
            observed[bin] = true
            vocal[bin] = max(vocal[bin], frame.vocalScore.coerceIn(0f, 1f))
            onset[bin] = max(onset[bin], frame.onsetScore.coerceIn(0f, 1f))
        }
        val observedBins = observed.count { it }
        if (observedBins < MIN_OBSERVED_MS / BIN_MS * 0.55) return null

        val vocalPrefix = DoubleArray(binCount + 1)
        val observedPrefix = IntArray(binCount + 1)
        for (i in 0 until binCount) {
            vocalPrefix[i + 1] = vocalPrefix[i] + if (observed[i]) vocal[i].toDouble() else 0.0
            observedPrefix[i + 1] = observedPrefix[i] + if (observed[i]) 1 else 0
        }
        val totalVocal = vocalPrefix[binCount]
        if (totalVocal < 18.0) return null

        val anchorMs = lines.first().timeMs
        val windows = lines.mapIndexed { index, line ->
            val nextStart = lines.getOrNull(index + 1)?.timeMs
            val estimatedEnd = line.endTimeMs ?: nextStart?.let { next ->
                val gap = (next - line.timeMs).coerceAtLeast(500L)
                line.timeMs + min((gap * 0.88).toLong(), 6_500L).coerceAtLeast(500L)
            } ?: (line.timeMs + 3_500L)
            LineWindow(line.timeMs, estimatedEnd.coerceAtLeast(line.timeMs + 400L))
        }
        val onsetLineStarts = lines.mapIndexedNotNull { index, line ->
            val previousEnd = if (index == 0) 0L else windows[index - 1].endMs
            if (index == 0 || line.timeMs - previousEnd >= 1_200L) line.timeMs else null
        }

        fun transformed(timeMs: Long, shiftMs: Long, scale: Double): Long =
            (anchorMs + (timeMs - anchorMs) * scale + shiftMs).toLong()

        fun score(shiftMs: Long, scale: Double): Candidate? {
            var expectedObservedBins = 0
            var expectedVocal = 0.0
            var startsObserved = 0
            for (window in windows) {
                val startBin = (transformed(window.startMs, shiftMs, scale) / BIN_MS).toInt()
                val endBin = (transformed(window.endMs, shiftMs, scale) / BIN_MS).toInt()
                val from = startBin.coerceIn(0, binCount)
                val to = endBin.coerceIn(from, binCount)
                if (to > from) {
                    val count = observedPrefix[to] - observedPrefix[from]
                    expectedObservedBins += count
                    expectedVocal += vocalPrefix[to] - vocalPrefix[from]
                    if (count >= 3) startsObserved++
                }
            }
            if (startsObserved < MIN_LINE_STARTS || expectedObservedBins < 60) return null

            var onsetReward = 0.0
            var onsetStartsObserved = 0
            for (startMs in onsetLineStarts) {
                val centreBin = (transformed(startMs, shiftMs, scale) / BIN_MS).toInt()
                var best = 0f
                var anyObserved = false
                for (bin in (centreBin - 3)..(centreBin + 3)) {
                    if (bin in 0 until binCount && observed[bin]) {
                        anyObserved = true
                        best = max(best, onset[bin])
                    }
                }
                if (anyObserved) {
                    onsetStartsObserved++
                    onsetReward += best.toDouble()
                }
            }

            val expectedMean = expectedVocal / expectedObservedBins.toDouble()
            val gapObservedBins = (observedBins - expectedObservedBins).coerceAtLeast(1)
            val gapMean = (totalVocal - expectedVocal).coerceAtLeast(0.0) / gapObservedBins
            val onsetMean = if (onsetStartsObserved == 0) 0.0 else onsetReward / onsetStartsObserved
            // Vocal windows should be active, gaps comparatively quiet,
            // and fresh attacks should land on line starts after gaps.
            // A tiny identity prior prevents needless movement when the
            // supplied LRC already fits.
            val identityPenalty = abs(shiftMs) / 400_000.0 + abs(scale - 1.0) * 0.08
            val value = expectedMean * 1.45 - gapMean * 0.75 + onsetMean * 0.55 - identityPenalty
            return Candidate(shiftMs, scale, value, expectedMean, gapMean, onsetMean, startsObserved)
        }

        val scales = if (observedMs >= AFFINE_MIN_OBSERVED_MS) {
            generateSequence(0.90) { it + 0.01 }.takeWhile { it <= 1.451 }.toList()
        } else {
            listOf(1.0)
        }
        val coarse = mutableListOf<Candidate>()
        for (scale in scales) {
            var shift = -MAX_SHIFT_MS
            while (shift <= MAX_SHIFT_MS) {
                score(shift, scale)?.let(coarse::add)
                shift += 250L
            }
        }
        val coarseBest = coarse.maxByOrNull { it.score } ?: return null

        val fine = mutableListOf<Candidate>()
        val fineScales = if (scales.size == 1) {
            listOf(1.0)
        } else {
            generateSequence(coarseBest.scale - 0.01) { it + 0.002 }
                .takeWhile { it <= coarseBest.scale + 0.0101 }
                .map { it.coerceIn(0.90, 1.45) }
                .distinct()
                .toList()
        }
        for (scale in fineScales) {
            var shift = coarseBest.shiftMs - 250L
            while (shift <= coarseBest.shiftMs + 250L) {
                score(shift.coerceIn(-MAX_SHIFT_MS, MAX_SHIFT_MS), scale)?.let(fine::add)
                shift += 50L
            }
        }
        val best = fine.maxByOrNull { it.score } ?: coarseBest
        val identity = score(0L, 1.0)
        val runnerUp = coarse
            .filter { abs(it.shiftMs - best.shiftMs) > 1_000L || abs(it.scale - best.scale) > 0.03 }
            .maxByOrNull { it.score }
        val margin = best.score - (runnerUp?.score ?: best.score)
        val improvement = best.score - (identity?.score ?: best.score)
        val separation = (best.expectedMean - best.gapMean).coerceIn(-1.0, 1.0)
        val confidence = (
            0.30 +
                separation * 0.55 +
                best.onsetMean * 0.25 +
                margin.coerceIn(0.0, 0.35) * 0.75 +
                min(observedMs / 120_000.0, 1.0) * 0.12
            ).toFloat().coerceIn(0f, 1f)

        // Do not move lyrics on a weak or ambiguous fit. An identity
        // result is still useful: it confirms the supplied timing.
        val isIdentity = abs(best.shiftMs) <= 150L && abs(best.scale - 1.0) <= 0.005
        if (confidence < 0.55f) return null
        if (!isIdentity && improvement < 0.035) return null
        // Periodic line spacing aliases: shifting by one line period
        // can score almost as well as the true shift, especially when
        // listening started mid-song and only a few starts are
        // observed. Confidence saturates on separation/onset alone,
        // so require a real margin over the best distant candidate
        // before moving lyrics; more listening separates the alias.
        if (!isIdentity && runnerUp != null && margin < 0.035) return null
        if (separation < 0.08 && best.onsetMean < 0.35) return null

        return LocalLyricsCalibration(
            trackUri = trackUri,
            shiftMs = if (isIdentity) 0L else best.shiftMs,
            scale = if (isIdentity) 1.0 else best.scale,
            confidence = confidence,
            observedMs = observedMs,
            phase = LocalLyricsSyncPhase.CALIBRATED
        )
    }


    /**
     * Provisional first-vocal estimate for playback that really began
     * near the intro. A sustained vocal-like attack after quieter audio
     * is compared with the first lyric line, then checked against the
     * next few line windows. It is intentionally low-confidence and is
     * replaced by the full correlation once enough song has been heard;
     * starting mid-song never uses this path.
     */
    private fun estimateFromFirstVocal(
        trackUri: String,
        lines: List<LrcLine>,
        frames: List<PcmVocalFrame>,
        observedMs: Long
    ): LocalLyricsCalibration? {
        val firstLineMs = lines.first().timeMs
        if (frames.first().positionMs > min(5_000L, firstLineMs + 2_000L)) return null
        val onsetIndex = frames.indices.firstOrNull { index ->
            val frame = frames[index]
            if (frame.vocalScore < 0.62f) return@firstOrNull false
            val sustained = frames.drop(index).takeWhile { it.positionMs <= frame.positionMs + 600L }
                .count { it.vocalScore >= 0.55f } >= 3
            val quietBefore = frames.take(index)
                .filter { it.positionMs >= frame.positionMs - 2_000L }
                .let { before ->
                    before.isEmpty() || before.map { it.vocalScore }.average() < 0.38
                }
            sustained && quietBefore && (frame.onsetScore >= 0.30f || frame.positionMs <= 1_000L)
        } ?: return null
        val onsetMs = frames[onsetIndex].positionMs
        if (frames.last().positionMs < onsetMs + 4_000L) return null
        val shiftMs = onsetMs - firstLineMs
        if (abs(shiftMs) !in 400L..MAX_SHIFT_MS) return null

        fun windowMean(shift: Long): Double {
            val scores = mutableListOf<Float>()
            for (line in lines.take(4)) {
                val start = line.timeMs + shift
                val end = (line.endTimeMs ?: (line.timeMs + 4_500L)) + shift
                frames.filter { it.positionMs in start until end }
                    .forEach { scores += it.vocalScore }
            }
            return if (scores.isEmpty()) 0.0 else scores.average()
        }
        if (windowMean(shiftMs) < windowMean(0L) + 0.12) return null
        return LocalLyricsCalibration(
            trackUri = trackUri,
            shiftMs = shiftMs,
            scale = 1.0,
            confidence = 0.58f,
            observedMs = observedMs,
            phase = LocalLyricsSyncPhase.CALIBRATED
        )
    }

    private data class LineWindow(val startMs: Long, val endMs: Long)

    private data class Candidate(
        val shiftMs: Long,
        val scale: Double,
        val score: Double,
        val expectedMean: Double,
        val gapMean: Double,
        val onsetMean: Double,
        val startsObserved: Int
    )
}
