package com.example.data.online

import android.util.Log
import com.example.data.local.TrackEntity
import com.example.repository.MetadataParser
import com.example.repository.OnlineStreamRepository
import com.google.firebase.ai.type.Schema
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.concurrent.atomic.AtomicInteger

data class AiTrackRecommendation(
    val title: String,
    val artist: String,
    val genre: String,
    val language: String,
    val releaseYear: Int? = null
)

data class SmartShuffleAiPlan(
    val detectedGenre: String,
    val detectedLanguage: String,
    val recommendations: List<AiTrackRecommendation>,
    val detectedEra: String = "",
    val detectedMood: String = "",
    val searchQueries: List<String> = emptyList(),
    val detectedReleaseYear: Int? = null
)

class SmartShuffleAiService {

    private val recommendationItemSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string("Exact official studio song title without brackets or YouTube video tags"),
            "artist" to Schema.string("Primary performing artist or band name"),
            "genre" to Schema.string("Specific music subgenre matching the seed song"),
            "language" to Schema.string("Primary vocal language matching the seed song (e.g. Indonesian, English, Malay, Japanese, Korean, Spanish, Arabic, Hindi, Instrumental)"),
            "releaseYear" to Schema.string("Original 4-digit release year of this recommended song (e.g. '2007', '1984', '2021') close to the seed song's release year")
        )
    )

    private val smartShuffleResponseSchema = Schema.obj(
        properties = mapOf(
            "detectedGenre" to Schema.string("Specific primary music genre and subgenre of the seed song after identifying the artist and song (e.g. 'Indonesian Alternative Slow Rock', '80s Japanese City Pop', 'Dangdut Koplo', 'Classic Heavy Metal', 'Modern Indie Folk', '90s Boom Bap Hip-Hop', 'K-Pop Synth Pop', 'Smooth Jazz Ballad', 'Acoustic Pop Ballad', 'EDM Progressive House')"),
            "detectedLanguage" to Schema.string("Exact primary vocal language of the seed song (e.g. Indonesian, English, Malay, Javanese, Sundanese, Japanese, Korean, Chinese, Spanish, Arabic, French, Hindi, or Instrumental)"),
            "detectedEra" to Schema.string("Musical era or decade of the seed song (e.g. '1980s', '1990s', '2000s', '2010s', 'Modern 2020s')"),
            "detectedReleaseYear" to Schema.string("Exact 4-digit original release year of the seed song (e.g. '2008', '1984', '1995', '2023'), or empty string if unknown"),
            "detectedMood" to Schema.string("Concise mood and energy profile (e.g. 'Melancholic & Nostalgic', 'Upbeat & Groovy', 'Chill Late-Night', 'Energetic & Driving', 'Romantic Acoustic')"),
            "searchQueries" to Schema.array(
                items = Schema.string("Concise music search query matching this exact genre, subgenre, release year/era, and vocal language"),
                description = "4 distinct music search queries that return popular real songs matching the exact detectedGenre, detectedReleaseYear/detectedEra, detectedMood, and detectedLanguage"
            ),
            "recommendations" to Schema.array(
                items = recommendationItemSchema,
                description = "20 distinct famous real playable studio songs by varied peer artists sharing BOTH the exact same vocal language and closely matching genre, release year/era, and mood as the seed song — zero duplicate titles or alternate versions, never children/novelty songs or generic beats"
            )
        )
    )

    private val aiRunner by lazy {
        GeminiAiRunner(
            tag = TAG,
            schema = smartShuffleResponseSchema,
            maxOutputTokens = 3072,
            primaryTimeoutMs = 10_000L,
            fallbackTimeoutMs = 12_000L
        )
    }

    private val lock = Any()
    private val queuedRecommendations = ArrayDeque<AiTrackRecommendation>()
    private var activeDetectedGenre: String? = null
    private var activeDetectedLanguage: String? = null
    private var activeDetectedEra: String? = null
    private var activeDetectedReleaseYear: Int? = null
    private var activeDetectedMood: String? = null
    private var activeSearchQueries: List<String> = emptyList()
    private var activeAnchorKey: String? = null
    private val roundCounter = AtomicInteger(0)

    fun resetSession() {
        synchronized(lock) {
            queuedRecommendations.clear()
            activeDetectedGenre = null
            activeDetectedLanguage = null
            activeDetectedEra = null
            activeDetectedReleaseYear = null
            activeDetectedMood = null
            activeSearchQueries = emptyList()
            activeAnchorKey = null
        }
    }

    fun currentSessionGenreBadge(): String? {
        synchronized(lock) {
            val yearOrEra = activeDetectedReleaseYear?.toString()
                ?: activeDetectedEra?.takeIf { it.isNotBlank() }
            val parts = listOfNotNull(
                activeDetectedLanguage?.takeIf { it.isNotBlank() },
                activeDetectedGenre?.takeIf { it.isNotBlank() },
                yearOrEra
            )
            return parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")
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
            if (remaining.size < 2 && activeSearchQueries.isEmpty()) return null
            return SmartShuffleAiPlan(
                detectedGenre = genre,
                detectedLanguage = language,
                recommendations = remaining,
                detectedEra = activeDetectedEra.orEmpty(),
                detectedMood = activeDetectedMood.orEmpty(),
                searchQueries = activeSearchQueries,
                detectedReleaseYear = activeDetectedReleaseYear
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
        rejectedIdentityKeys: Set<String> = emptySet(),
        metadataHint: String = "",
        seedReleaseYear: Int? = null,
        preferredUserGenres: List<String> = emptyList(),
        preferredUserArtists: List<String> = emptyList()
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
            .take(24)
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

        val prompt = buildString {
            appendLine("You are an expert universal musicologist and radio curator for Enbees Music (similar to Spotify Song Radio & Smart Shuffle across ALL genres worldwide).")
            appendLine("FIRST, identify the exact singer/band and song below using your music knowledge and catalog metadata hint. Classify its true specific genre/subgenre, vocal language, era/decade, and mood. THEN curate 20 seamless, famous, HIGH-HYPE / POPULAR charting follow-up songs + 4 genre-matched search queries.")
            appendLine()
            appendLine("Primary Seed Song (Analyze carefully — NEVER assume a default genre!):")
            appendLine("- Title: $cleanTitle")
            if (cleanArtist.isNotBlank()) {
                appendLine("- Artist: $cleanArtist")
            }
            if (seedTrack.album.isNotBlank() && !OnlineStreamRepository.isGenericAlbumLabel(seedTrack.album)) {
                appendLine("- Album/Context: ${seedTrack.album}")
            }
            if (metadataHint.isNotBlank()) {
                appendLine("- Catalog Metadata Hint (Genre/Album/Year): $metadataHint")
            }
            if (seedReleaseYear != null) {
                appendLine("- Seed Original Release Year: $seedReleaseYear")
            }
            if (playlistContextLines.isNotBlank()) {
                appendLine()
                appendLine("Playlist Context Tracks (keep the radio cohesive with the user's current playlist):")
                appendLine(playlistContextLines)
            }
            if (preferredUserGenres.isNotEmpty()) {
                appendLine("- Listener Taste Profile Genres (tie-breaker only if compatible with seed): ${preferredUserGenres.distinct().take(6).joinToString(", ")}")
            }
            if (preferredUserArtists.isNotEmpty()) {
                appendLine("- Listener Taste Profile Artists (favor if matching seed genre/language): ${preferredUserArtists.distinct().take(6).joinToString(", ")}")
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
                appendLine("- Session Locked Language: $activeDetectedLanguage")
                appendLine("- Session Locked Genre: $activeDetectedGenre")
                if (activeDetectedReleaseYear != null) appendLine("- Session Locked Release Year: $activeDetectedReleaseYear")
                if (!activeDetectedEra.isNullOrBlank()) appendLine("- Session Locked Era: $activeDetectedEra")
            }
            appendLine("- Continuous Radio Round: $round")
            appendLine()
            appendLine("Strict Universal Curation Rules:")
            appendLine("1. Support EVERY genre in the world accurately (e.g., Alternative R&B, Dark Synth-Pop, Rock, Slow Rock, Alternative, Metal, Punk, Pop, Indie, Jazz, City Pop, K-Pop, J-Pop, Lo-Fi, Hip-Hop, Rap, Soul, Funk, Dangdut, Koplo, Reggae, Folk, Acoustic, Classical, EDM, Blues, Country, Latin, Arabic, Gospel, Ambient). Never default to a single genre.")
            appendLine("2. Set detectedGenre to a specific, accurate subgenre (e.g., 'Alternative R&B & Dark Synth-Pop', '2000s Indonesian Alternative Slow Rock', '80s Japanese City Pop', 'Classic Heavy Metal', 'Indonesian Indie Folk').")
            appendLine("3. Set detectedReleaseYear to the seed song's exact 4-digit original release year. Prioritize HIGH-HYPE, trending, viral, or acclaimed charting songs in that exact subgenre released within roughly ±6 years (max ±10 years if needed).")
            appendLine("4. NEVER match tracks merely by sharing a word in the title (for example, if the seed title is 'One Of The Girls', do NOT recommend unrelated pop songs titled 'One' or 'Girl'; recommend true Alternative R&B / Dark Synth-Pop peer hits like SZA, The Weeknd, Don Toliver, Brent Faiyaz, Chase Atlantic, Frank Ocean, Daniel Caesar).")
            appendLine("5. Set detectedLanguage to the seed song's exact primary vocal language. EVERY SINGLE ONE of the 20 recommendations MUST share that EXACT vocal language and match the seed song's genre, release year/era, sonic vibe, and mood.")
            appendLine("6. Order recommendations from highest-rated viral/iconic Song Radio matches (#1-#8) to cohesive acclaimed peers (#9-#20). Include varied peer artists (max 2 songs by the seed artist). Prefer songs a genre expert would name first: the peer artist's best-known studio hits, not obscure uploads.")
            appendLine("7. Generate 4 concise, high-precision `searchQueries` written in the natural language of the genre/region incorporating charting hits + matching era so live YouTube search returns popular exact-genre songs (e.g., 'alternative rnb hits dark synth pop 2023 2024', 'lagu slow rock indonesia 2005 2010').")
            appendLine("8. Use exact official studio song titles & artist names (no mashups, slowed/reverb, nightcore, DJ remixes, or karaoke unless the seed song itself is one).")
            appendLine("9. STRICT ZERO DUPLICATES: NEVER include the seed song, the same song twice, alternate versions (live/acoustic/remaster/lyric/video) of the same song, or anything from the Excluded list below.")
            appendLine("10. EXPERT RADIO ONLY: NEVER recommend children/nursery/novelty songs (Baby Shark, Pinkfong, Cocomelon, lagu anak/balita), generic lofi/type/chill beats, background/study/sleep/royalty-free music, or anonymous beat uploads unless the seed song itself is exactly that kind of track. Every recommendation must be a real, named, vocal studio song by a known artist in the seed genre.")
            appendLine("11. GENRE PEERS, NOT MOOD NEIGHBOURS: match the seed subgenre and scene. Example: Indonesian alternative slow rock (Ipang, BIP, Kotak, Nidji, D'Masiv, Letto, Ungu, Padi, Sheila On 7, Dewa 19, Noah/Peterpan, Cokelat, Gigi, Naff, Radja, Ada Band, Element, Kerispatih, Kangen Band, ST12, Wali, Armada) must stay with famous Indonesian slow-rock/alternative band hits of a similar era — never modern solo pop, dangdut, lofi, or 90s tembang kenangan oldies unless the seed itself is from that era. Hip-hop/R&B seeds stay with famous hip-hop/R&B vocal hits, never lofi beats.")
            if (!allowIndianBollywood) {
                appendLine("12. STRICTLY PROHIBITED: Do NOT recommend Hindi, Bollywood, Bhojpuri, Punjabi, Tamil, or Telugu songs/soundtracks because the seed song is NOT Indian/Hindi.")
            }
            if (recentExclusionLines.isNotBlank()) {
                appendLine()
                appendLine("Excluded Recently Played / Queued / Disliked Songs:")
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

            val seedIsIndianByAi = parsed.detectedLanguage.contains("hindi", ignoreCase = true) ||
                parsed.detectedLanguage.contains("punjabi", ignoreCase = true) ||
                parsed.detectedLanguage.contains("tamil", ignoreCase = true) ||
                parsed.detectedLanguage.contains("telugu", ignoreCase = true) ||
                parsed.detectedLanguage.contains("bhojpuri", ignoreCase = true) ||
                parsed.detectedGenre.contains("bollywood", ignoreCase = true)
            val allowIndianEffective = allowIndianBollywood || seedIsIndianByAi

            val cleanNormTitle = OnlineStreamRepository.normalizeTitleForDuplicate(cleanTitle)
            val filteredRecs = parsed.recommendations.filter { rec ->
                val normTitle = OnlineStreamRepository.normalizeTitleForDuplicate(rec.title)
                val coreTitle = MetadataParser.cleanRawTitle(rec.title).lowercase().trim()
                val recIdKey = MetadataParser.buildIdentityKey(rec.artist, rec.title)
                val recArtistNorm = MetadataParser.normalize(rec.artist)
                val blockedBollywood = !allowIndianEffective &&
                    OnlineStreamRepository.isIndianOrBollywoodText("${rec.title} ${rec.artist} ${rec.genre} ${rec.language}")
                normTitle.isNotBlank() &&
                    normTitle != cleanNormTitle &&
                    coreTitle !in excludedCoreTitles &&
                    normTitle !in excludedCoreTitles &&
                    recIdKey !in rejectedIdentityKeys &&
                    (recArtistNorm.isBlank() || recArtistNorm !in normRejectedArtists) &&
                    !blockedBollywood
            }

            val cleanQueries = parsed.searchQueries
                .map { it.trim() }
                .filter { q ->
                    q.length >= 4 && (allowIndianEffective || !OnlineStreamRepository.isIndianOrBollywoodText(q))
                }
                .distinct()
                .take(4)

            val finalPlan = parsed.copy(
                recommendations = filteredRecs,
                searchQueries = cleanQueries,
                detectedReleaseYear = parsed.detectedReleaseYear ?: seedReleaseYear
            )
            synchronized(lock) {
                activeAnchorKey = anchorKey
                if (finalPlan.detectedGenre.isNotBlank()) activeDetectedGenre = finalPlan.detectedGenre
                if (finalPlan.detectedLanguage.isNotBlank()) activeDetectedLanguage = finalPlan.detectedLanguage
                if (finalPlan.detectedEra.isNotBlank()) activeDetectedEra = finalPlan.detectedEra
                if (finalPlan.detectedReleaseYear != null) activeDetectedReleaseYear = finalPlan.detectedReleaseYear
                if (finalPlan.detectedMood.isNotBlank()) activeDetectedMood = finalPlan.detectedMood
                if (finalPlan.searchQueries.isNotEmpty()) activeSearchQueries = finalPlan.searchQueries
                queuedRecommendations.clear()
                queuedRecommendations.addAll(filteredRecs)
            }
            Result.success(finalPlan)
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Smart Shuffle AI timed out after fallback attempt; falling back to catalog curation: ${e.message}")
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Smart Shuffle AI unavailable; falling back to catalog curation: ${e.message}")
            Result.failure(e)
        }
    }

    companion object {
        private const val TAG = "SmartShuffleAiService"

        private fun parseYearValue(raw: Any?): Int? {
            val year = when (raw) {
                is Number -> raw.toInt()
                is String -> Regex("""\b(19[5-9]\d|20[0-2]\d)\b""").find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()
                else -> null
            }
            return year?.takeIf { it in 1950..2027 }
        }

        fun parseSmartShuffleAiJson(rawJson: String): SmartShuffleAiPlan? {
            val trimmed = rawJson.trim()
            if (trimmed.isBlank()) return null
            return runCatching {
                val root = GeminiAiRunner.jsonAdapter.fromJson(trimmed) as? Map<*, *> ?: return@runCatching null
                val detectedGenre = (root["detectedGenre"] as? String).orEmpty().trim()
                val detectedLanguage = (root["detectedLanguage"] as? String).orEmpty().trim()
                val detectedEra = (root["detectedEra"] as? String).orEmpty().trim()
                val detectedMood = (root["detectedMood"] as? String).orEmpty().trim()
                val detectedReleaseYear = parseYearValue(root["detectedReleaseYear"])
                    ?: parseYearValue(detectedEra)
                val rawQueries = root["searchQueries"] as? List<*> ?: emptyList<Any?>()
                val searchQueries = rawQueries.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotBlank) }.distinct()
                val rawList = root["recommendations"] as? List<*> ?: emptyList<Any?>()
                val seenRecKeys = HashSet<String>()
                val recommendations = rawList.mapNotNull { item ->
                    val map = item as? Map<*, *> ?: return@mapNotNull null
                    val title = (map["title"] as? String).orEmpty().trim()
                    val artist = (map["artist"] as? String).orEmpty().trim()
                    if (title.isBlank()) return@mapNotNull null
                    val normTitle = OnlineStreamRepository.normalizeTitleForDuplicate(title)
                    val normArtist = OnlineStreamRepository.normalizeArtistForDuplicate(artist)
                    val exactKey = "$normArtist|$normTitle"
                    val canonicalKey = listOf(normArtist, normTitle).sorted().joinToString("|")
                    if (normTitle.isNotBlank() && (exactKey in seenRecKeys || canonicalKey in seenRecKeys)) {
                        return@mapNotNull null
                    }
                    if (normTitle.isNotBlank()) {
                        seenRecKeys.add(exactKey)
                        seenRecKeys.add(canonicalKey)
                    }
                    val genre = (map["genre"] as? String).orEmpty().trim().ifBlank { detectedGenre }
                    val language = (map["language"] as? String).orEmpty().trim().ifBlank { detectedLanguage }
                    val releaseYear = parseYearValue(map["releaseYear"])
                    AiTrackRecommendation(
                        title = title,
                        artist = artist,
                        genre = genre,
                        language = language,
                        releaseYear = releaseYear
                    )
                }
                if (recommendations.isEmpty() && detectedGenre.isBlank() && detectedLanguage.isBlank()) {
                    return@runCatching null
                }
                SmartShuffleAiPlan(
                    detectedGenre = detectedGenre,
                    detectedLanguage = detectedLanguage,
                    recommendations = recommendations,
                    detectedEra = detectedEra,
                    detectedMood = detectedMood,
                    searchQueries = searchQueries,
                    detectedReleaseYear = detectedReleaseYear
                )
            }.getOrNull()
        }
    }
}
