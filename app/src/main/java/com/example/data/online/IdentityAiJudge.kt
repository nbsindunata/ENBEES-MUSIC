package com.example.data.online

import android.util.Log
import com.google.firebase.ai.type.Schema
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** One official-catalog candidate the AI judge may choose from. */
data class IdentityCandidate(
    val title: String,
    val artist: String,
    val album: String,
    val durationSec: Long,
    val genre: String,
    val year: Int
)

/**
 * Layer 3 of identity revision: an AI judge for ambiguous catalog
 * candidates only.
 *
 * Layers 1-2 (suspicion triggers + catalog evidence scoring in
 * OnlineStreamRepository) settle most swapped/junk uploads without AI.
 * When several catalog candidates remain plausible, this judge picks
 * one of them — it can never invent a title or artist outside the
 * candidate list, and "not sure" (-1) is always an allowed answer.
 * Only upload metadata text is sent, never audio. Results are cached
 * permanently by the caller, so a song pays this cost at most once.
 */
class IdentityAiJudge {

    private val responseSchema = Schema.obj(
        properties = mapOf(
            "candidateIndex" to Schema.integer(
                "0-based index of the chosen candidate, or -1 when none is convincingly the same recording"
            ),
            "confidence" to Schema.string("high, medium, or low"),
            "reason" to Schema.string("One short sentence explaining the choice")
        )
    )

    private val aiRunner by lazy {
        GeminiAiRunner(
            tag = TAG,
            schema = responseSchema,
            maxOutputTokens = 256,
            primaryTimeoutMs = 4_000L,
            fallbackTimeoutMs = 4_000L
        )
    }

    suspend fun chooseCandidate(
        rawTitle: String,
        rawArtist: String,
        durationSec: Long,
        candidates: List<IdentityCandidate>
    ): Int? {
        if (candidates.size < 2) return null
        val candidateLines = candidates.mapIndexed { index, c ->
            "$index. \"${c.title}\" by ${c.artist} | album \"${c.album}\" | " +
                "${c.durationSec}s | ${c.genre} | ${c.year}"
        }.joinToString("\n")
        val prompt = """
            A fan-uploaded song arrived with possibly swapped or junk metadata.
            Upload title field: "$rawTitle"
            Upload artist field: "$rawArtist"
            Upload duration: ${durationSec}s

            Official catalog candidates:
            $candidateLines

            Choose the candidate that is the same recording, or -1 if none is convincing.
            Rules:
            - Title and artist fields may be swapped; the real artist often hides inside the title field.
            - Words like viral, TikTok, lyrics, late night vibes, chill, playlist, mix are upload junk, not part of the song.
            - A featured artist, remix, live, acoustic, or cover version only matches if the upload metadata also indicates that version. Prefer the plain original when the upload names no featured artist.
            - A named cover singer must never be matched to the original artist's recording.
            - Duration may differ by a few seconds from intro/outro padding, but a large difference argues against a match.
            Answer with the candidate index, your confidence, and one short reason.
        """.trimIndent()
        return try {
            val rawJson = withTimeoutOrNull(5_000L) { aiRunner.generateJson(prompt) }
                ?: return null
            val obj = JSONObject(rawJson)
            val index = obj.optInt("candidateIndex", -1)
            val confidence = obj.optString("confidence").trim().lowercase()
            Log.d(TAG, "AI identity judge chose $index ($confidence): ${obj.optString("reason")}")
            if (index in candidates.indices && confidence != "low") index else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "AI identity judge unavailable: ${e.message}")
            null
        }
    }

    private companion object {
        const val TAG = "IdentityAiJudge"
    }
}
