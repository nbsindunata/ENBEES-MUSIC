package com.example.data.lyrics

import android.util.Log
import com.example.data.local.TrackEntity
import com.example.data.online.GeminiAiRunner
import com.example.repository.OnlineStreamRepository
import com.google.firebase.ai.type.Schema
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlin.math.roundToLong

enum class LyricsSyncHint {
    AUTO_CALIBRATE,
    LYRICS_TOO_EARLY,
    LYRICS_TOO_LATE
}

data class LyricsAiSyncResult(
    val offsetMs: Long,
    val scaleFactor: Double,
    val confidenceNote: String,
    val repairedTimestampsMs: List<Long>
)

class LyricsAiSyncService {

    private val responseSchema = Schema.obj(
        properties = mapOf(
            "offsetMs" to Schema.integer("Milliseconds shift to add to existing LRC timestamps (positive delays lyrics, negative advances lyrics; -60000 to +60000)"),
            "scaleFactor" to Schema.double("Linear tempo/drift multiplier around 1.0 (range 0.90 to 1.10; 1.0 if uniform offset only)"),
            "confidenceNote" to Schema.string("Short explanation of the timing correction applied"),
            "repairedTimestampsMs" to Schema.array(
                items = Schema.integer("Corrected start timestamp in milliseconds for each lyric line"),
                description = "Optional full timestamp list aligned to trackDurationMs; leave empty if offsetMs + scaleFactor suffices"
            )
        )
    )

    private val aiRunner by lazy { GeminiAiRunner(TAG, responseSchema) }

    suspend fun resyncLyricsTiming(
        track: TrackEntity,
        syncedLrc: String,
        plainLyrics: String,
        currentPositionMs: Long,
        trackDurationMs: Long,
        hint: LyricsSyncHint,
        appLanguageCode: String
    ): Result<String> {
        val parsedLines = LrcParser.parseSyncedLrc(syncedLrc)
        val plainLines = plainLyrics.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (parsedLines.isEmpty() && plainLines.isEmpty()) {
            return Result.failure(IllegalArgumentException("No lyrics available to synchronize."))
        }

        val cleanTitle = OnlineStreamRepository.cleanRawTrackTitle(track.title).ifBlank { track.title }
        val cleanArtist = OnlineStreamRepository.cleanRawArtist(track.artist).ifBlank { track.artist }
        val noteLang = if (appLanguageCode.equals("id", ignoreCase = true)) "Indonesian" else "English"

        val hintInstruction = when (hint) {
            LyricsSyncHint.AUTO_CALIBRATE -> "Analyze intro length, line pacing, last timestamp vs track duration (${trackDurationMs}ms), and music video vs studio version offset."
            LyricsSyncHint.LYRICS_TOO_EARLY -> "User reports LYRICS APPEAR TOO EARLY (ahead of vocal). Shift timestamps later (positive offsetMs, typically +1500 to +12000ms depending on intro/video gap) and check tempo drift."
            LyricsSyncHint.LYRICS_TOO_LATE -> "User reports LYRICS APPEAR TOO LATE (behind vocal). Shift timestamps earlier (negative offsetMs, typically -1500 to -12000ms) so vocals match."
        }

        val sampleLines = if (parsedLines.isNotEmpty()) {
            val head = parsedLines.take(12)
            val tail = if (parsedLines.size > 16) parsedLines.takeLast(6) else emptyList()
            buildString {
                head.forEachIndexed { idx, l ->
                    appendLine("#$idx [${l.timeMs}ms] ${l.text}")
                }
                if (tail.isNotEmpty()) {
                    appendLine("...")
                    tail.forEachIndexed { i, l ->
                        val origIdx = parsedLines.size - tail.size + i
                        appendLine("#$origIdx [${l.timeMs}ms] ${l.text}")
                    }
                }
            }
        } else {
            plainLines.take(45).mapIndexed { idx, text -> "#$idx $text" }.joinToString("\n")
        }

        val prompt = buildString {
            appendLine("You are a precision audio-lyrics time-alignment engine for Enbees Music.")
            appendLine("Song: $cleanTitle by $cleanArtist")
            appendLine("Track Duration: ${trackDurationMs}ms | Current Playback Position: ${currentPositionMs}ms")
            appendLine("Total Lyric Lines: ${if (parsedLines.isNotEmpty()) parsedLines.size else plainLines.size}")
            appendLine("Mode: ${if (parsedLines.isNotEmpty()) "RESYNC_EXISTING_LRC" else "TIMECODE_PLAIN_LYRICS"}")
            appendLine("User Sync Hint: $hintInstruction")
            appendLine()
            if (parsedLines.isNotEmpty()) {
                appendLine("Synced LRC Sample:")
                appendLine(sampleLines)
                appendLine()
                appendLine("Return offsetMs (in ms) and scaleFactor (usually 0.96..1.04) to align every timestamp: newTime = (oldTime * scaleFactor) + offsetMs.")
                appendLine("Keep repairedTimestampsMs empty when existing timestamps just need offset/scale adjustment.")
            } else {
                appendLine("Plain Lyric Lines:")
                appendLine(sampleLines)
                appendLine()
                appendLine("Generate realistic start timestamps (in ms, strictly ascending, within 0..${(trackDurationMs - 3000L).coerceAtLeast(30_000L)}ms) in repairedTimestampsMs accounting for typical vocal intro (~8-18s), verse/chorus cadence, and instrumental breaks.")
            }
            appendLine("Write confidenceNote strictly in $noteLang.")
        }

        return try {
            val rawJson = aiRunner.generateJson(prompt)
            if (rawJson.isBlank()) {
                return Result.failure(IllegalStateException("AI returned an empty lyrics timing response."))
            }
            val syncResult = parseSyncResultJson(rawJson)
                ?: return Result.failure(IllegalStateException("Unable to parse AI lyrics timing result."))

            val rebuilt = buildRealignedLrc(
                parsedLines = parsedLines,
                plainLines = plainLines,
                trackDurationMs = trackDurationMs,
                result = syncResult
            )
            if (rebuilt.isBlank()) {
                Result.failure(IllegalStateException("Unable to construct synced lyrics."))
            } else {
                Result.success(rebuilt)
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI lyrics sync timed out", e)
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI lyrics sync failed", e)
            Result.failure(e)
        }
    }

    companion object {
        private const val TAG = "LyricsAiSyncService"

        fun parseSyncResultJson(rawJson: String): LyricsAiSyncResult? {
            val trimmed = rawJson.trim()
            if (trimmed.isBlank()) return null
            return runCatching {
                val root = GeminiAiRunner.jsonAdapter.fromJson(trimmed) as? Map<*, *> ?: return@runCatching null
                val offsetMs = (root["offsetMs"] as? Number)?.toLong()?.coerceIn(-60_000L, 60_000L) ?: 0L
                val scaleFactor = (root["scaleFactor"] as? Number)?.toDouble()?.coerceIn(0.90, 1.10) ?: 1.0
                val note = (root["confidenceNote"] as? String).orEmpty().trim()
                val repaired = (root["repairedTimestampsMs"] as? List<*>)
                    ?.mapNotNull { (it as? Number)?.toLong()?.coerceAtLeast(0L) }
                    ?: emptyList()
                LyricsAiSyncResult(
                    offsetMs = offsetMs,
                    scaleFactor = scaleFactor,
                    confidenceNote = note,
                    repairedTimestampsMs = repaired
                )
            }.getOrNull()
        }

        fun buildRealignedLrc(
            parsedLines: List<LrcLine>,
            plainLines: List<String>,
            trackDurationMs: Long,
            result: LyricsAiSyncResult
        ): String {
            val maxAllowedMs = if (trackDurationMs > 5_000L) trackDurationMs - 500L else Long.MAX_VALUE
            val alignedLines: List<LrcLine> = when {
                parsedLines.isNotEmpty() && result.repairedTimestampsMs.size == parsedLines.size -> {
                    var prevTs = 0L
                    parsedLines.mapIndexed { index, line ->
                        val rawTs = result.repairedTimestampsMs[index].coerceIn(prevTs, maxAllowedMs)
                        prevTs = rawTs
                        LrcLine(timeMs = rawTs, text = line.text)
                    }
                }
                parsedLines.isNotEmpty() -> {
                    var prevTs = 0L
                    parsedLines.map { line ->
                        val scaled = (line.timeMs * result.scaleFactor).roundToLong() + result.offsetMs
                        val clamped = scaled.coerceIn(prevTs, maxAllowedMs)
                        prevTs = clamped
                        LrcLine(timeMs = clamped, text = line.text)
                    }
                }
                plainLines.isNotEmpty() && result.repairedTimestampsMs.isNotEmpty() -> {
                    val count = plainLines.size
                    val timestamps = result.repairedTimestampsMs
                    var prevTs = 0L
                    plainLines.mapIndexed { index, text ->
                        val ts = if (index < timestamps.size) {
                            timestamps[index]
                        } else {
                            val totalSpan = (trackDurationMs.takeIf { it > 15_000L } ?: (count * 4_500L + 10_000L)) - 6_000L
                            val intro = 8_000L.coerceAtMost(totalSpan / 4L)
                            intro + ((totalSpan - intro) * index / count.coerceAtLeast(1))
                        }
                        val clamped = ts.coerceIn(prevTs, maxAllowedMs)
                        prevTs = clamped
                        LrcLine(timeMs = clamped, text = text)
                    }
                }
                plainLines.isNotEmpty() -> {
                    val totalSpan = (trackDurationMs.takeIf { it > 15_000L } ?: (plainLines.size * 4_200L + 10_000L)) - 4_000L
                    val intro = 8_000L.coerceAtMost(totalSpan / 5L)
                    val usable = (totalSpan - intro).coerceAtLeast(plainLines.size * 1_500L)
                    plainLines.mapIndexed { index, text ->
                        val ts = intro + (usable * index / plainLines.size.coerceAtLeast(1))
                        LrcLine(timeMs = ts.coerceIn(0L, maxAllowedMs), text = text)
                    }
                }
                else -> emptyList()
            }
            return LrcParser.formatLrc(alignedLines)
        }
    }
}
