package com.example.data.online

import android.util.Log
import com.example.data.local.TrackEntity
import com.example.repository.MetadataParser
import com.example.repository.OnlineStreamRepository
import com.google.firebase.ai.type.Schema
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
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

    private val aiRunner by lazy {
        GeminiAiRunner(TAG, smartShuffleResponseSchema, maxOutputTokens = 8192)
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
        val normTitle = MetadataParser.normalize(MetadataParser.cleanRawTitle(title))
        val normArtist = MetadataParser.normalize(MetadataParser.cleanUploaderArtist(artist).ifBlank { artist })
        synchronized(lock) {
            queuedRecommendations.removeAll { rec ->
                val rTitle = MetadataParser.normalize(MetadataParser.cleanRawTitle(rec.title))
                val rArtist = MetadataParser.normalize(MetadataParser.cleanUploaderArtist(rec.artist).ifBlank { rec.artist })
                rTitle == normTitle && (normArtist.isBlank() || rArtist.isBlank() || rArtist == normArtist)
            }
        }
    }

    fun peekCachedSessionPlan(
        anchorKey: String,
        excludedTitlesAndArtists: Set<String>,
        rejectedIdentityKeys: Set<String> = emptySet(),
        rejectedArtists: Set<String> = emptySet()
    ): SmartShuffleAiPlan? {
        synchronized(lock) {
            if (activeAnchorKey != null && activeAnchorKey != anchorKey) return null
            val genre = activeDetectedGenre ?: return null
            val language = activeDetectedLanguage ?: return null
            val remaining = queuedRecommendations.filterNot { rec ->
                val idKey = MetadataParser.buildIdentityKey(rec.artist, rec.title)
                val normTitle = MetadataParser.cleanRawTitle(rec.title).lowercase().trim()
                val normArtist = MetadataParser.normalize(rec.artist)
                idKey in rejectedIdentityKeys ||
                    normTitle in excludedTitlesAndArtists ||
                    (normArtist.isNotBlank() && normArtist in rejectedArtists)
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
        playlistSeedTracks: List<TrackEntity> = emptyList(),
        boostedArtists: List<String> = emptyList(),
        rejectedArtists: List<String> = emptyList(),
        rejectedGenres: List<String> = emptyList(),
        rejectedIdentityKeys: Set<String> = emptySet()
    ): Result<SmartShuffleAiPlan> {
        val parsedSeed = MetadataParser.parse(seedTrack)
        val cleanTitle = parsedSeed.trueTitle.ifBlank { seedTrack.title.trim() }
        val cleanArtist = parsedSeed.trueArtist
        val anchorKey = "${seedTrack.stableId}|${playlistSeedTracks.take(3).joinToString(",") { it.stableId }}"
        val normRejectedArtists = rejectedArtists.map { MetadataParser.normalize(it) }.filter { it.isNotBlank() }.toSet()

        if (useCachedPoolIfAvailable) {
            peekCachedSessionPlan(anchorKey, excludedCoreTitles, rejectedIdentityKeys, normRejectedArtists)
                ?.let { return Result.success(it) }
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
                val parsed = MetadataParser.parse(t)
                val tTitle = parsed.trueTitle.ifBlank { t.title.trim() }
                val tArtist = parsed.trueArtist
                if (tTitle.isBlank()) null
                else if (tArtist.isNotBlank()) "- $tTitle by $tArtist"
                else "- $tTitle"
            }
            .joinToString("\n")

        val allowIndianBollywood = OnlineStreamRepository.isIndianOrBollywoodTrack(seedTrack)
        val genreEraProfile = OnlineStreamRepository.detectGenreAndEraProfile(seedTrack)

        val prompt = buildString {
            appendLine("You are Spotify's Smart Shuffle & Song Radio music curator for Enbees Music.")
            appendLine("Your job is to pick 8 seamless, cohesive follow-up tracks so the user gets a true Spotify Smart Shuffle experience — never abrupt genre jumps, never random mismatches.")
            appendLine()
            appendLine("Primary Anchor Song (Do NOT drift away from this vibe):")
            appendLine("- Title: $cleanTitle")
            if (cleanArtist.isNotBlank()) {
                appendLine("- Artist: $cleanArtist")
            }
            if (seedTrack.album.isNotBlank() && !OnlineStreamRepository.isGenericAlbumLabel(seedTrack.album)) {
                appendLine("- Album/Context: ${seedTrack.album}")
            }
            if (genreEraProfile.genreLabel.isNotBlank() || genreEraProfile.eraLabel.isNotBlank()) {
                appendLine("- Detected Style/Era Cue: ${listOf(genreEraProfile.genreLabel, genreEraProfile.eraLabel).filter { it.isNotBlank() }.joinToString(" / ")}")
            }
            if (playlistContextLines.isNotBlank()) {
                appendLine()
                appendLine("Playlist Context Tracks (keep the radio cohesive with this playlist's overall sound):")
                appendLine(playlistContextLines)
            }
            if (boostedArtists.isNotEmpty()) {
                appendLine("- Listener Liked (+) Artists to favor more: ${boostedArtists.distinct().take(6).joinToString(", ")}")
            }
            if (rejectedArtists.isNotEmpty()) {
                appendLine("- Listener Disliked/Skipped Artists to AVOID: ${rejectedArtists.distinct().take(8).joinToString(", ")}")
            }
            if (rejectedGenres.isNotEmpty()) {
                appendLine("- Listener Disliked/Skipped Sub-genres to AVOID: ${rejectedGenres.distinct().take(6).joinToString(", ")}")
            }
            if (activeAnchorKey == anchorKey && activeDetectedLanguage != null && activeDetectedGenre != null && useCachedPoolIfAvailable) {
                appendLine("- Locked Session Language: $activeDetectedLanguage")
                appendLine("- Locked Session Genre & Mood: $activeDetectedGenre")
            }
            appendLine("- Continuous Radio Round: $round")
            appendLine()
            appendLine("Strict Spotify Smart Shuffle Rules:")
            appendLine("1. Accurately identify detectedLanguage (primary vocal language of the anchor song, e.g., Indonesian, English, Japanese, Korean, Malay, Spanish, Arabic, Hindi, or Instrumental) and detectedGenre (specific subgenre + mood/tempo + musical era, e.g., '90s Indonesian Slow Rock', 'Indonesian Acoustic Pop Ballad', 'Modern R&B Soul').")
            appendLine("2. EVERY SINGLE ONE of the 8 songs MUST share the EXACT SAME vocal language as detectedLanguage (NEVER switch Indonesian -> English or English -> Indonesian), AND closely match the anchor song's genre, musical era/decade, mood, energy level, and vocal style.")
            appendLine("3. Order the 8 recommendations from closest immediate Spotify Song Radio matches (#1-#4: iconic artists & tracks fans of the anchor song play right next to it) to fresh-but-cohesive neighbors (#5-#8), across varied artists (max 2 songs by the anchor artist).")
            appendLine("4. Use exact, clean official studio song titles & artist names so live music search finds the real studio audio cleanly. Avoid mashups, slowed/reverb edits, nightcore, DJ remixes, or karaoke unless the anchor song itself is one.")
            appendLine("5. NEVER include the anchor song, live/acoustic duplicates of excluded tracks, or anything from the Excluded list below.")
            if (!allowIndianBollywood) {
                appendLine("6. STRICTLY PROHIBITED: NEVER recommend Hindi, Bollywood, Punjabi, Tamil, or Indian songs/soundtracks (e.g., T-Series, Arijit Singh, Atif Aslam, Bollywood OST) because the anchor song is NOT Indian/Hindi.")
            }
            if (recentExclusionLines.isNotBlank()) {
                appendLine()
                appendLine("Excluded Recently Played / Queued Songs:")
                appendLine(recentExclusionLines)
            }
        }

        return try {
            val rawJson = aiRunner.generateJson(prompt)
            if (rawJson.isBlank()) {
                return Result.failure(IllegalStateException("Gemini AI returned an empty Smart Shuffle response."))
            }
            val parsed = parseSmartShuffleAiJson(rawJson)
                ?: return Result.failure(IllegalStateException("Unable to parse Gemini AI Smart Shuffle recommendations."))

            val cleanNormTitle = OnlineStreamRepository.normalizeTitleForDuplicate(cleanTitle)
            val filteredRecs = parsed.recommendations.filter { rec ->
                val normTitle = OnlineStreamRepository.normalizeTitleForDuplicate(rec.title)
                val coreTitle = MetadataParser.cleanRawTitle(rec.title).lowercase().trim()
                val recIdKey = MetadataParser.buildIdentityKey(rec.artist, rec.title)
                val recArtistNorm = MetadataParser.normalize(rec.artist)
                val blockedBollywood = !allowIndianBollywood &&
                    OnlineStreamRepository.isIndianOrBollywoodText("${rec.title} ${rec.artist} ${rec.genre} ${rec.language}")
                normTitle.isNotBlank() &&
                    normTitle != cleanNormTitle &&
                    coreTitle !in excludedCoreTitles &&
                    normTitle !in excludedCoreTitles &&
                    recIdKey !in rejectedIdentityKeys &&
                    (recArtistNorm.isBlank() || recArtistNorm !in normRejectedArtists) &&
                    !blockedBollywood
            }

            val finalPlan = parsed.copy(recommendations = filteredRecs)
            synchronized(lock) {
                activeAnchorKey = anchorKey
                if (finalPlan.detectedGenre.isNotBlank()) activeDetectedGenre = finalPlan.detectedGenre
                if (finalPlan.detectedLanguage.isNotBlank()) activeDetectedLanguage = finalPlan.detectedLanguage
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

    companion object {
        private const val TAG = "SmartShuffleAiService"

        fun parseSmartShuffleAiJson(rawJson: String): SmartShuffleAiPlan? {
            val trimmed = rawJson.trim()
            if (trimmed.isBlank()) return null
            return runCatching {
                val root = GeminiAiRunner.jsonAdapter.fromJson(trimmed) as? Map<*, *> ?: return@runCatching null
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
                    "${OnlineStreamRepository.cleanRawTrackTitle(it.title).lowercase()}|${OnlineStreamRepository.cleanRawArtist(it.artist).lowercase()}"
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
