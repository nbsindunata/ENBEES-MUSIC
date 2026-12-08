package com.example.data.online

import android.util.Log
import com.example.data.local.TrackEntity
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.squareup.moshi.Moshi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

data class AiTrackRecommendation(
    val title: String,
    val artist: String,
    val genre: String,
    val language: String
)

data class SmartShuffleAiPlan(
    val detectedGenre: String,
    val detectedLanguage: String,
    val recommendations: List<AiTrackRecommendation>
)

class SmartShuffleAiService {

    private val recommendationItemSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string("Official song title without brackets or YouTube video tags"),
            "artist" to Schema.string("Primary performing artist or band name"),
            "genre" to Schema.string("Music genre matching the seed song"),
            "language" to Schema.string("Primary vocal language matching the seed song (e.g. Indonesian, English, Japanese, Korean, Malay, Spanish, Instrumental)")
        )
    )

    private val smartShuffleResponseSchema = Schema.obj(
        properties = mapOf(
            "detectedGenre" to Schema.string("Primary music genre of the seed song"),
            "detectedLanguage" to Schema.string("Primary vocal language of the seed song (e.g. Indonesian, English, Japanese, Korean, Malay, Arabic, Spanish, Instrumental)"),
            "recommendations" to Schema.array(
                items = recommendationItemSchema,
                description = "8 distinct real playable songs sharing BOTH the exact same vocal language and matching genre as the seed song"
            )
        )
    )

    private fun buildGenerationConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = smartShuffleResponseSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        // gemini-4-hydrogen defaults to HIGH and rejects MINIMAL with HTTP 400; LOW minimizes latency safely.
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildGenerationConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildGenerationConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val lock = Any()
    private val queuedRecommendations = ArrayDeque<AiTrackRecommendation>()
    private var activeDetectedGenre: String? = null
    private var activeDetectedLanguage: String? = null
    private var activeAnchorKey: String? = null
    private val roundCounter = AtomicInteger(0)

    fun resetSession() {
        synchronized(lock) {
            queuedRecommendations.clear()
            activeDetectedGenre = null
            activeDetectedLanguage = null
            activeAnchorKey = null
        }
    }

    fun markRecommendationUsed(title: String, artist: String) {
        val normTitle = OnlineMusicRepository.cleanRawTrackTitle(title).lowercase().trim()
        val normArtist = OnlineMusicRepository.cleanRawArtist(artist).lowercase().trim()
        synchronized(lock) {
            queuedRecommendations.removeAll { rec ->
                val rTitle = OnlineMusicRepository.cleanRawTrackTitle(rec.title).lowercase().trim()
                val rArtist = OnlineMusicRepository.cleanRawArtist(rec.artist).lowercase().trim()
                rTitle == normTitle && (normArtist.isBlank() || rArtist.isBlank() || rArtist == normArtist)
            }
        }
    }

    fun peekCachedSessionPlan(
        anchorKey: String,
        excludedTitlesAndArtists: Set<String>
    ): SmartShuffleAiPlan? {
        synchronized(lock) {
            if (activeAnchorKey != null && activeAnchorKey != anchorKey) return null
            val genre = activeDetectedGenre ?: return null
            val language = activeDetectedLanguage ?: return null
            val remaining = queuedRecommendations.filterNot { rec ->
                val normTitle = OnlineMusicRepository.cleanRawTrackTitle(rec.title).lowercase().trim()
                normTitle in excludedTitlesAndArtists
            }
            if (remaining.size < 2) return null
            return SmartShuffleAiPlan(
                detectedGenre = genre,
                detectedLanguage = language,
                recommendations = remaining
            )
        }
    }

    suspend fun getSmartShufflePlan(
        seedTrack: TrackEntity,
        recentlyPlayedTitles: List<String>,
        excludedCoreTitles: Set<String>,
        useCachedPoolIfAvailable: Boolean = true,
        playlistSeedTracks: List<TrackEntity> = emptyList()
    ): Result<SmartShuffleAiPlan> {
        val cleanTitle = OnlineMusicRepository.cleanRawTrackTitle(seedTrack.title).ifBlank { seedTrack.title.trim() }
        val cleanArtist = OnlineMusicRepository.cleanRawArtist(seedTrack.artist).ifBlank { seedTrack.artist.trim() }
        val anchorKey = "${seedTrack.stableId}|${playlistSeedTracks.take(3).joinToString(",") { it.stableId }}"

        if (useCachedPoolIfAvailable) {
            peekCachedSessionPlan(anchorKey, excludedCoreTitles)?.let { cached ->
                return Result.success(cached)
            }
        }

        val round = roundCounter.incrementAndGet()

        val recentExclusionLines = recentlyPlayedTitles
            .filter { it.isNotBlank() }
            .distinct()
            .take(50)
            .joinToString("\n") { "- $it" }

        val playlistContextLines = playlistSeedTracks
            .filter { it.stableId != seedTrack.stableId }
            .distinctBy { it.stableId }
            .take(5)
            .mapNotNull { t ->
                val tTitle = OnlineMusicRepository.cleanRawTrackTitle(t.title).ifBlank { t.title.trim() }
                val tArtist = OnlineMusicRepository.cleanRawArtist(t.artist)
                if (tTitle.isBlank()) null
                else if (tArtist.isNotBlank()) "- $tTitle by $tArtist"
                else "- $tTitle"
            }
            .joinToString("\n")

        val prompt = buildString {
            appendLine("You are Spotify's Smart Shuffle & Song Radio music curator for Enbees Music.")
            appendLine("Your job is to pick 8 seamless, cohesive follow-up tracks so the user gets a true Spotify Smart Shuffle experience — never abrupt genre jumps, never random mismatches.")
            appendLine()
            appendLine("Primary Anchor Song (Do NOT drift away from this vibe):")
            appendLine("- Title: $cleanTitle")
            appendLine("- Artist: ${cleanArtist.ifBlank { "Unknown" }}")
            if (seedTrack.album.isNotBlank()) {
                appendLine("- Album/Context: ${seedTrack.album}")
            }
            if (playlistContextLines.isNotBlank()) {
                appendLine()
                appendLine("Playlist Context Tracks (keep the radio cohesive with this playlist's overall sound):")
                appendLine(playlistContextLines)
            }
            if (activeAnchorKey == anchorKey && activeDetectedLanguage != null && activeDetectedGenre != null && useCachedPoolIfAvailable) {
                appendLine("- Locked Session Language: $activeDetectedLanguage")
                appendLine("- Locked Session Genre & Mood: $activeDetectedGenre")
            }
            appendLine("- Continuous Radio Round: $round")
            appendLine()
            appendLine("Strict Spotify Smart Shuffle Rules:")
            appendLine("1. Accurately identify detectedLanguage (primary vocal language of the anchor song, e.g., Indonesian, English, Japanese, Korean, Malay, Spanish, Arabic, Hindi, or Instrumental) and detectedGenre (specific subgenre + mood/tempo, e.g., 'Indonesian Acoustic Pop Ballad', 'Indie Folk Pop', 'Modern R&B Soul').")
            appendLine("2. EVERY SINGLE ONE of the 8 songs MUST share the EXACT SAME vocal language as detectedLanguage (NEVER switch Indonesian -> English or English -> Indonesian), AND closely match the anchor song's genre, mood, energy level, tempo, and vocal style.")
            appendLine("3. Order the 8 recommendations from closest immediate Spotify Song Radio matches (#1-#4: artists & tracks fans of the anchor song play right next to it) to fresh-but-cohesive neighbors (#5-#8), across varied artists (max 2 songs by the anchor artist).")
            appendLine("4. Use exact, clean official studio song titles & artist names so live music search finds the real studio audio cleanly. Avoid mashups, slowed/reverb edits, nightcore, DJ remixes, or karaoke unless the anchor song itself is one.")
            appendLine("5. NEVER include the anchor song, live/acoustic duplicates of excluded tracks, or anything from the Excluded list below.")
            if (recentExclusionLines.isNotBlank()) {
                appendLine()
                appendLine("Excluded Recently Played / Queued Songs:")
                appendLine(recentExclusionLines)
            }
        }

        return try {
            val rawJson = runWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }
            if (rawJson.isBlank()) {
                return Result.failure(IllegalStateException("Gemini AI returned an empty Smart Shuffle response."))
            }
            val parsed = parseSmartShuffleAiJson(rawJson)
                ?: return Result.failure(IllegalStateException("Unable to parse Gemini AI Smart Shuffle recommendations."))

            val filteredRecs = parsed.recommendations.filter { rec ->
                val normTitle = OnlineMusicRepository.cleanRawTrackTitle(rec.title).lowercase().trim()
                normTitle.isNotBlank() &&
                    normTitle != cleanTitle.lowercase().trim() &&
                    normTitle !in excludedCoreTitles
            }

            val finalPlan = parsed.copy(recommendations = filteredRecs)
            synchronized(lock) {
                activeAnchorKey = anchorKey
                if (finalPlan.detectedGenre.isNotBlank()) {
                    activeDetectedGenre = finalPlan.detectedGenre
                }
                if (finalPlan.detectedLanguage.isNotBlank()) {
                    activeDetectedLanguage = finalPlan.detectedLanguage
                }
                queuedRecommendations.clear()
                queuedRecommendations.addAll(filteredRecs)
            }
            Result.success(finalPlan)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Smart Shuffle AI timed out after fallback attempt", e)
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Smart Shuffle AI failed", e)
            Result.failure(e)
        }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException || e is IOException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary AI model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over to flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary AI model hit transient error; failing over to flash-lite", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    companion object {
        private const val TAG = "SmartShuffleAiService"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L

        private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
            "unavailable",
            "overloaded",
            "high demand",
            "resource exhausted",
            "resource_exhausted",
            "quota",
            "rate limit",
            "too many requests",
            "deadline exceeded"
        )

        private val jsonAdapter by lazy {
            Moshi.Builder().build().adapter(Any::class.java)
        }

        fun parseSmartShuffleAiJson(rawJson: String): SmartShuffleAiPlan? {
            val trimmed = rawJson.trim()
            if (trimmed.isBlank()) return null
            return runCatching {
                val root = jsonAdapter.fromJson(trimmed) as? Map<*, *> ?: return@runCatching null
                val detectedGenre = (root["detectedGenre"] as? String).orEmpty().trim()
                val detectedLanguage = (root["detectedLanguage"] as? String).orEmpty().trim()
                val rawList = root["recommendations"] as? List<*> ?: emptyList<Any?>()
                val recommendations = rawList.mapNotNull { item ->
                    val map = item as? Map<*, *> ?: return@mapNotNull null
                    val title = (map["title"] as? String).orEmpty().trim()
                    val artist = (map["artist"] as? String).orEmpty().trim()
                    if (title.isBlank()) return@mapNotNull null
                    val genre = (map["genre"] as? String).orEmpty().trim().ifBlank { detectedGenre }
                    val language = (map["language"] as? String).orEmpty().trim().ifBlank { detectedLanguage }
                    AiTrackRecommendation(
                        title = title,
                        artist = artist,
                        genre = genre,
                        language = language
                    )
                }.distinctBy {
                    "${OnlineMusicRepository.cleanRawTrackTitle(it.title).lowercase()}|${OnlineMusicRepository.cleanRawArtist(it.artist).lowercase()}"
                }
                if (recommendations.isEmpty() && detectedGenre.isBlank() && detectedLanguage.isBlank()) {
                    return@runCatching null
                }
                SmartShuffleAiPlan(
                    detectedGenre = detectedGenre,
                    detectedLanguage = detectedLanguage,
                    recommendations = recommendations
                )
            }.getOrNull()
        }
    }
}
