package com.example.data.online

import android.content.Context
import com.example.data.local.TrackEntity
import com.example.player.PLAYBACK_HTTP_USER_AGENT
import com.example.player.StreamHeadersRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

private const val ONLINE_PLATFORM_PREFIX = "ONLINE:"

enum class OnlinePlatform(val displayName: String) {
    ARCHIVE("Internet Archive"),
    CCMIXTER("ccMixter"),
    JIOSAAVN("JioSaavn"),
    AUDIUS("Audius"),
    HEARTHIS("Hearthis"),
    BANDCAMP("Bandcamp"),
    SOUNDCLOUD("SoundCloud"),
    YOUTUBE("YouTube");

    companion object {
        fun fromTrack(track: TrackEntity?): OnlinePlatform? {
            if (track == null) return null
            if (!track.folderName.startsWith(ONLINE_PLATFORM_PREFIX)) return null
            val key = track.folderName.removePrefix(ONLINE_PLATFORM_PREFIX)
            return entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
        }
    }
}

data class OnlinePlaylistSuggestion(
    val id: String,
    val title: String,
    val creator: String,
    val artworkUrl: String,
    val trackCount: Int,
    val platform: OnlinePlatform,
    val preloadedTracks: List<TrackEntity> = emptyList()
)

data class OnlineSearchResultBundle(
    val tracks: List<TrackEntity>,
    val playlists: List<OnlinePlaylistSuggestion>
)

data class OnlineTrackEnrichment(
    val artworkUrl: String? = null,
    val officialTitle: String? = null,
    val officialArtist: String? = null,
    val officialAlbum: String? = null,
    val durationMs: Long = 0L
)

data class SmartShuffleSelectionResult(
    val track: TrackEntity,
    val detectedGenre: String,
    val detectedLanguage: String,
    val usedAi: Boolean
)

data class SmartShuffleOutcome(
    val selection: SmartShuffleSelectionResult? = null,
    val aiErrorMessage: String? = null
)

class OnlineMusicRepository(
    context: Context? = null,
    private val youTubeWebViewExtractor: YouTubeWebViewExtractor? = context?.let { YouTubeWebViewExtractor(it) },
    youTubeStreamRepository: YouTubeStreamRepository? = null,
    val selfHealingEngine: YouTubeSelfHealingEngine = YouTubeSelfHealingEngine(),
    val smartShuffleAiService: SmartShuffleAiService = SmartShuffleAiService()
) {
    private val youTubeStreamRepository: YouTubeStreamRepository = youTubeStreamRepository
        ?: YouTubeStreamRepository()

    constructor(youTubeStreamRepository: YouTubeStreamRepository) : this(
        context = null,
        youTubeWebViewExtractor = null,
        youTubeStreamRepository = youTubeStreamRepository
    )

    private val client: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 128
            maxRequestsPerHost = 32
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(24, 5, TimeUnit.MINUTES))
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val builder = original.newBuilder()
                    .header("Connection", "keep-alive")
                if (original.header("User-Agent") == null) {
                    builder.header("User-Agent", PLAYBACK_HTTP_USER_AGENT)
                }
                chain.proceed(builder.build())
            }
            .build()
    }

    private val fastClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(2800, TimeUnit.MILLISECONDS)
            .readTimeout(3500, TimeUnit.MILLISECONDS)
            .build()
    }

    private data class CachedSearchEntry(
        val timestampMs: Long,
        val bundle: OnlineSearchResultBundle
    )

    private val searchCache = ConcurrentHashMap<String, CachedSearchEntry>()
    private val suggestCache = ConcurrentHashMap<String, List<String>>()

    private val pipedInstances = listOf(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.adminforge.de",
        "https://api.piped.private.coffee",
        "https://pipedapi.leptons.xyz",
        "https://piped-api.lunar.icu",
        "https://pipedapi.darkness.services"
    )

    private val invidiousInstances = listOf(
        "https://inv.nadeko.net",
        "https://invidious.nerdvpn.de",
        "https://yewtu.be",
        "https://invidious.perennialte.ch",
        "https://invidious.jing.rocks",
        "https://invidious.privacyredirect.com"
    )

    @Volatile
    private var cachedSoundCloudClientId: String? = null
    @Volatile
    private var cachedYouTubeVisitorData: String? = null
    @Volatile
    private var cachedYouTubeVisitorDataAtMs: Long = 0L
    @Volatile
    private var cachedPlayerJsUrl: String? = null
    @Volatile
    private var cachedPlayerSts: Int? = null
    @Volatile
    private var cachedPlayerMetaAtMs: Long = 0L
    @Volatile
    private var preferredPipedBase: String? = null
    @Volatile
    private var preferredInvidiousBase: String? = null

    private val soundCloudTranscodingCache = ConcurrentHashMap<String, String>()
    private val resolvedStreamUrlCache = ConcurrentHashMap<String, String>()
    private val cipherOpsCache = ConcurrentHashMap<String, List<YouTubeAuthHelper.CipherOp>>()
    private val failedStreamUrls = ConcurrentHashMap<String, Long>()

    private data class SoundCloudStreamResult(
        val url: String,
        val isHls: Boolean,
        val backupUrls: List<String> = emptyList()
    )

    internal data class StreamProbeResult(
        val finalUrl: String,
        val contentType: String,
        val isHls: Boolean
    )

    private fun markStreamUrlFailed(url: String?) {
        val clean = url?.trim().orEmpty()
        if (clean.startsWith("http", ignoreCase = true)) {
            failedStreamUrls[clean] = System.currentTimeMillis()
        }
    }

    private fun isStreamUrlFailed(url: String?): Boolean {
        val clean = url?.trim().orEmpty()
        if (clean.isBlank()) return true
        val failedAt = failedStreamUrls[clean] ?: return false
        if (System.currentTimeMillis() - failedAt > 5 * 60_000L) {
            failedStreamUrls.remove(clean)
            return false
        }
        return true
    }

    suspend fun searchUnified(query: String): Result<OnlineSearchResultBundle> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        val cacheKey = cleanQuery.lowercase()
        val cached = searchCache[cacheKey]
        val now = System.currentTimeMillis()
        if (cached != null && now - cached.timestampMs < 3 * 60_000L) {
            return@withContext Result.success(cached.bundle)
        }

        coroutineScope {
            val archiveTask = async {
                withTimeoutOrNull(3600L) { runCatching { fetchArchive(cleanQuery) }.getOrNull() }
            }
            val ccMixterTask = async {
                withTimeoutOrNull(3100L) { runCatching { fetchCcMixter(cleanQuery) }.getOrNull() }
            }
            val jioSaavnTask = async {
                withTimeoutOrNull(3400L) { runCatching { fetchJioSaavn(cleanQuery) }.getOrNull() }
            }
            val audiusTask = async {
                withTimeoutOrNull(3400L) { runCatching { fetchAudius(cleanQuery) }.getOrNull() }
            }
            val hearthisTask = async {
                withTimeoutOrNull(3100L) { runCatching { fetchHearthis(cleanQuery) }.getOrNull() }
            }
            val bandcampTask = async {
                withTimeoutOrNull(3400L) { runCatching { fetchBandcamp(cleanQuery) }.getOrNull() }
            }
            val soundCloudTask = async {
                withTimeoutOrNull(3600L) { runCatching { fetchSoundCloud(cleanQuery) }.getOrNull() }
            }
            val youtubeTask = async {
                withTimeoutOrNull(3800L) { runCatching { fetchYouTube(cleanQuery) }.getOrNull() }
            }

            val bundles = listOfNotNull(
                archiveTask.await(),
                jioSaavnTask.await(),
                ccMixterTask.await(),
                audiusTask.await(),
                hearthisTask.await(),
                bandcampTask.await(),
                soundCloudTask.await(),
                youtubeTask.await()
            )

            if (bundles.isEmpty()) {
                return@coroutineScope Result.failure(
                    IllegalStateException("Tidak dapat terhubung ke layanan musik online. Periksa koneksi internet Anda.")
                )
            }

            val uniqueTracks = bundles
                .flatMap { it.tracks }
                .distinctBy { it.uriString }
                .distinctBy {
                    "${it.folderName}|${it.title.trim().lowercase()}|${it.artist.trim().lowercase()}|${it.formatLabel}|${it.bitrateKbps}"
                }

            val sortedTracks = sortBySearchRelevanceThenQuality(uniqueTracks, cleanQuery)

            val mergedPlaylists = interleaveLists(bundles.map { it.playlists })
                .distinctBy { "${it.platform.name}:${it.id}" }

            val resultBundle = OnlineSearchResultBundle(
                tracks = sortedTracks,
                playlists = mergedPlaylists
            )
            if (sortedTracks.isNotEmpty()) {
                searchCache[cacheKey] = CachedSearchEntry(System.currentTimeMillis(), resultBundle)
            }
            Result.success(resultBundle)
        }
    }

    suspend fun resolvePlayableQueue(
        selectedTrack: TrackEntity,
        queue: List<TrackEntity>
    ): Result<Pair<TrackEntity, List<TrackEntity>>> = withContext(Dispatchers.IO) {
        val selectedResult = resolveSingleTrackResult(selectedTrack)
        val resolvedSelected = selectedResult.getOrElse { err ->
            val fallbackMsg = "Audio from ${OnlinePlatform.fromTrack(selectedTrack)?.displayName ?: "this source"} is temporarily unavailable. Try another result."
            return@withContext Result.failure(
                IllegalStateException(err.localizedMessage?.takeIf { it.isNotBlank() } ?: fallbackMsg, err)
            )
        }

        val targetStable = selectedTrack.stableId
        val limitedQueue = if (queue.size > 14) {
            val idx = queue.indexOfFirst { it.stableId == targetStable }.coerceAtLeast(0)
            val start = (idx - 1).coerceAtLeast(0)
            val end = (start + 14).coerceAtMost(queue.size)
            queue.subList(start, end)
        } else {
            queue
        }

        val immediateQueue = limitedQueue.mapNotNull { item ->
            when {
                item.stableId == targetStable -> resolvedSelected
                !item.isOnlineStream -> item
                else -> getValidCachedStreamUrl(item.stableId)
                    ?.takeIf { !isStreamUrlFailed(it) }
                    ?.let { cached ->
                        val cachedIsHls = com.example.player.EnbeesPlayerController.isHlsMediaSource(cached, item.mimeType)
                        item.copy(
                            uriString = cached,
                            canonicalUri = item.stableId,
                            mimeType = if (cachedIsHls) "application/x-mpegURL" else item.mimeType
                        )
                    }
            }
        }

        val finalQueue = if (immediateQueue.any { it.stableId == resolvedSelected.stableId }) {
            immediateQueue
        } else {
            listOf(resolvedSelected) + immediateQueue
        }

        Result.success(resolvedSelected to finalQueue)
    }

    /**
     * AI-style automatic stream healing invoked when ExoPlayer encounters a playback error
     * (403/416/bot/cipher/codec). Evicts stale stream URLs, penalizes the failed strategy,
     * and re-resolves via the healthiest alternative path or cross-platform match.
     */
    suspend fun healFailedOnlineTrack(
        track: TrackEntity,
        errorCode: Int? = null,
        errorMessage: String? = null
    ): Result<TrackEntity> = withContext(Dispatchers.IO) {
        val stableId = track.stableId
        markStreamUrlFailed(track.uriString)
        resolvedStreamUrlCache.remove(stableId)
        resolvedStreamUrlCache.remove(track.uriString)
        com.example.player.BackupStreamRegistry.clear(track.uriString)
        com.example.player.BackupStreamRegistry.clear(stableId)

        val videoId = YouTubeStreamRepository.extractVideoIdFromUrl(stableId)
        if (!videoId.isNullOrBlank()) {
            val previousStrategy = selfHealingEngine.getLastStrategy(videoId)
            selfHealingEngine.markVideoPlaybackFailure(videoId, errorCode, errorMessage)
            val excluded = selfHealingEngine.getFailedStrategies(videoId) + setOfNotNull(previousStrategy)
            val healed = resolveYouTubeStreamTrackResult(
                videoId = videoId,
                baseTrack = track.copy(uriString = stableId, canonicalUri = stableId),
                excludeStrategy = previousStrategy,
                excludeStrategies = excluded
            )
            healed.onSuccess { resolved ->
                resolvedStreamUrlCache[stableId] = resolved.uriString
            }
            return@withContext healed
        }

        if (stableId.startsWith("enbees://soundcloud/")) {
            val scId = stableId.removePrefix("enbees://soundcloud/")
            val scResolved = resolveSoundCloudStreamUrl(scId)
            if (scResolved != null && !isStreamUrlFailed(scResolved.url)) {
                resolvedStreamUrlCache[stableId] = scResolved.url
                if (scResolved.backupUrls.isNotEmpty()) {
                    com.example.player.BackupStreamRegistry.registerBackupStreams(
                        primaryUri = scResolved.url,
                        backupUrls = scResolved.backupUrls
                    )
                }
                return@withContext Result.success(
                    track.copy(
                        uriString = scResolved.url,
                        canonicalUri = stableId,
                        mimeType = if (scResolved.isHls) "application/x-mpegURL" else track.mimeType
                    )
                )
            }
        }

        val crossMatch = resolveCrossPlatformAudioMatch(track)
        if (crossMatch != null) {
            resolvedStreamUrlCache[stableId] = crossMatch.uriString
            return@withContext Result.success(crossMatch.copy(canonicalUri = stableId))
        }
        Result.failure(IllegalStateException(errorMessage ?: "Stream recovery failed"))
    }

    /**
     * Fetches lightweight word & song suggestions as the user types in the online search bar
     * (YouTube Suggest, JioSaavn Autocomplete, iTunes Music Search) with fast timeouts and memory cache.
     */
    suspend fun suggestOnlineQueries(prefix: String): List<String> = withContext(Dispatchers.IO) {
        val clean = prefix.trim()
        if (clean.length < 2) return@withContext emptyList()
        val cacheKey = clean.lowercase()
        suggestCache[cacheKey]?.let { return@withContext it }

        val merged = coroutineScope {
            val ytTask = async {
                withTimeoutOrNull(1400L) {
                    val url = "https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&q=${encode(clean)}"
                    httpGet(url, fast = true)?.let { parseYouTubeSuggestResponse(it) }.orEmpty()
                }.orEmpty()
            }
            val saavnTask = async {
                withTimeoutOrNull(1400L) {
                    val url = "https://www.jiosaavn.com/api.php?__call=autocomplete.get&_format=json&_marker=0&ctx=web6dot0&query=${encode(clean)}"
                    httpGet(url, fast = true)?.let { parseJioSaavnSuggestResponse(it) }.orEmpty()
                }.orEmpty()
            }
            val itunesTask = async {
                withTimeoutOrNull(1400L) {
                    val url = "https://itunes.apple.com/search?term=${encode(clean)}&media=music&entity=song&limit=5"
                    httpGet(url, fast = true)?.let { parseItunesSuggestResponse(it) }.orEmpty()
                }.orEmpty()
            }
            mergeUniqueSuggestions(
                prefix = clean,
                ytTask.await(),
                itunesTask.await(),
                saavnTask.await(),
                limit = 7
            )
        }
        if (merged.isNotEmpty()) {
            suggestCache[cacheKey] = merged
        }
        merged
    }

    /**
     * Smart Shuffle: discovers and resolves a random track matching BOTH the same genre
     * and the same vocal language as [finishedTrack] using Gemini AI + live catalog verification.
     */
    suspend fun findSimilarOnlineTrack(
        finishedTrack: TrackEntity,
        recentlyPlayedStableIds: Set<String>
    ): TrackEntity? = findNextSmartShuffleTrack(
        finishedTrack = finishedTrack,
        recentlyPlayedTracks = emptyList(),
        extraExcludedStableIds = recentlyPlayedStableIds,
        useCachedAiPool = false
    ).selection?.track

    suspend fun findNextSmartShuffleTrack(
        finishedTrack: TrackEntity,
        recentlyPlayedTracks: List<TrackEntity> = emptyList(),
        extraExcludedStableIds: Set<String> = emptySet(),
        useCachedAiPool: Boolean = true,
        anchorTrack: TrackEntity = finishedTrack,
        playlistSeedTracks: List<TrackEntity> = emptyList()
    ): SmartShuffleOutcome = withContext(Dispatchers.IO) {
        val excludedStableIds = buildSet {
            addAll(extraExcludedStableIds)
            recentlyPlayedTracks.forEach { add(it.stableId) }
            add(finishedTrack.stableId)
            add(anchorTrack.stableId)
        }
        val excludedCoreTitles = buildSet {
            addAll(extractCoreTrackTitles(finishedTrack))
            addAll(extractCoreTrackTitles(anchorTrack))
            recentlyPlayedTracks.forEach { addAll(extractCoreTrackTitles(it)) }
        }
        val recentTitleArtistList = recentlyPlayedTracks
            .take(50)
            .mapNotNull { t ->
                val titlePart = cleanRawTrackTitle(t.title).ifBlank { t.title.trim() }
                val artistPart = cleanRawArtist(t.artist)
                if (titlePart.isBlank()) null
                else if (artistPart.isNotBlank()) "$titlePart - $artistPart"
                else titlePart
            }

        var aiErrorMsg: String? = null
        var aiLanguageHint: String? = null
        var aiGenreHint: String? = null

        val aiPlanResult = runCatching {
            smartShuffleAiService.getSmartShufflePlan(
                seedTrack = anchorTrack,
                recentlyPlayedTitles = recentTitleArtistList,
                excludedCoreTitles = excludedCoreTitles,
                useCachedPoolIfAvailable = useCachedAiPool,
                playlistSeedTracks = playlistSeedTracks
            )
        }.getOrElse { Result.failure(it) }

        aiPlanResult.onFailure { err ->
            if (err is kotlinx.coroutines.CancellationException) throw err
            aiErrorMsg = err.localizedMessage ?: "AI Smart Shuffle unavailable"
            android.util.Log.e("OnlineMusicRepository", "AI Smart Shuffle plan failed: $aiErrorMsg", err)
        }

        val aiPlan = aiPlanResult.getOrNull()
        if (aiPlan != null) {
            aiLanguageHint = aiPlan.detectedLanguage.takeIf { it.isNotBlank() }
            aiGenreHint = aiPlan.detectedGenre.takeIf { it.isNotBlank() }
            val expectedLanguage = TrackLanguage.fromLabel(aiLanguageHint)
                .takeIf { it != TrackLanguage.UNKNOWN }
                ?: detectTrackLanguageHint(anchorTrack)

            // Spotify Radio feel: keep immediate sonic neighbors near the front with gentle variety among top 4
            val orderedRecs = if (aiPlan.recommendations.size > 4) {
                aiPlan.recommendations.take(4).shuffled() + aiPlan.recommendations.drop(4)
            } else {
                aiPlan.recommendations.shuffled()
            }

            for (rec in orderedRecs.take(6)) {
                smartShuffleAiService.markRecommendationUsed(rec.title, rec.artist)
                val query = listOf(rec.artist, rec.title).filter { it.isNotBlank() }.joinToString(" ").trim()
                if (query.isBlank()) continue

                val bundle = withTimeoutOrNull(4500L) {
                    searchUnified(query).getOrNull()
                } ?: continue

                val filtered = filterSameGenreAndLanguageCandidates(
                    candidates = bundle.tracks,
                    finishedTrack = finishedTrack,
                    recentlyPlayedStableIds = excludedStableIds,
                    recentlyPlayedCoreTitles = excludedCoreTitles,
                    expectedLanguage = expectedLanguage
                ).filter { cand ->
                    isAcceptableAiSearchMatch(
                        recTitle = rec.title,
                        recArtist = rec.artist,
                        candidate = cand,
                        anchorTrack = anchorTrack
                    )
                }

                if (filtered.isEmpty()) continue

                val recTitleTokens = tokenizeForMatch(rec.title)
                val recArtistTokens = tokenizeForMatch(rec.artist)
                val rankedMatches = filtered.sortedByDescending { cand ->
                    val tScore = tokenOverlapScore(recTitleTokens, tokenizeForMatch(cleanRawTrackTitle(cand.title)))
                    val aScore = if (recArtistTokens.isNotEmpty()) {
                        maxOf(
                            tokenOverlapScore(recArtistTokens, tokenizeForMatch(cand.artist)),
                            tokenOverlapScore(recArtistTokens, tokenizeForMatch(cand.title))
                        )
                    } else 0.0
                    val langBonus = if (expectedLanguage != TrackLanguage.UNKNOWN &&
                        detectTrackLanguageHint(cand) == expectedLanguage
                    ) 0.6 else 0.0
                    (tScore * 2.8) + (aScore * 1.6) + langBonus
                }

                for (candidate in rankedMatches.take(2)) {
                    val resolved = withTimeoutOrNull(5000L) {
                        resolveSingleTrack(candidate)
                    }
                    if (resolved != null && resolved.uriString.startsWith("http", ignoreCase = true)) {
                        return@withContext SmartShuffleOutcome(
                            selection = SmartShuffleSelectionResult(
                                track = resolved,
                                detectedGenre = rec.genre.ifBlank { aiGenreHint.orEmpty() },
                                detectedLanguage = rec.language.ifBlank {
                                    aiLanguageHint ?: expectedLanguage.displayName
                                },
                                usedAi = true
                            ),
                            aiErrorMessage = null
                        )
                    }
                }
            }
        }

        // Heuristic fallback anchored on original anchorTrack keeping language & genre aligned
        val cleanArtist = cleanRawArtist(anchorTrack.artist)
        val cleanTitle = cleanRawTrackTitle(anchorTrack.title)
        val detectedLang = TrackLanguage.fromLabel(aiLanguageHint)
            .takeIf { it != TrackLanguage.UNKNOWN }
            ?: detectTrackLanguageHint(anchorTrack)
        val genreHint = aiGenreHint ?: detectGenreForTrack(anchorTrack, cleanArtist, cleanTitle)

        val langQueryPrefix = detectedLang.queryKeyword
        val genreQueries = buildList {
            if (cleanArtist.isNotBlank()) {
                add("$cleanArtist popular songs")
                add("$cleanArtist")
            }
            if (!genreHint.isNullOrBlank() && langQueryPrefix.isNotBlank()) {
                add("$langQueryPrefix $genreHint songs")
                add("$genreHint $langQueryPrefix music")
            }
            if (!genreHint.isNullOrBlank()) {
                add("$genreHint songs")
            }
            if (cleanTitle.isNotBlank()) {
                add(cleanTitle)
            }
        }.distinct()

        val collectedPool = mutableListOf<TrackEntity>()
        val seenIds = mutableSetOf<String>()

        for (query in genreQueries.take(3)) {
            val bundle = withTimeoutOrNull(4200L) {
                searchUnified(query).getOrNull()
            } ?: continue

            val filtered = filterSameGenreAndLanguageCandidates(
                candidates = bundle.tracks,
                finishedTrack = finishedTrack,
                recentlyPlayedStableIds = excludedStableIds,
                recentlyPlayedCoreTitles = excludedCoreTitles,
                expectedLanguage = detectedLang
            )
            for (cand in filtered) {
                if (seenIds.add(cand.stableId)) {
                    collectedPool.add(cand)
                }
            }
            if (collectedPool.size >= 10) break
        }

        val anchorArtistTokens = tokenizeForMatch(cleanArtist)
        val prioritizedPool = collectedPool.sortedByDescending { cand ->
            val artistBonus = if (anchorArtistTokens.isNotEmpty()) {
                tokenOverlapScore(anchorArtistTokens, tokenizeForMatch("${cand.artist} ${cand.title}"))
            } else 0.0
            val langBonus = if (detectedLang != TrackLanguage.UNKNOWN && detectTrackLanguageHint(cand) == detectedLang) 1.0 else 0.0
            artistBonus * 2.0 + langBonus
        }

        val randomizedCandidates = if (prioritizedPool.size > 4) {
            prioritizedPool.take(4).shuffled() + prioritizedPool.drop(4).take(4)
        } else {
            prioritizedPool.shuffled()
        }

        for (candidate in randomizedCandidates) {
            val resolved = withTimeoutOrNull(5000L) {
                resolveSingleTrack(candidate)
            }
            if (resolved != null && resolved.uriString.startsWith("http", ignoreCase = true)) {
                return@withContext SmartShuffleOutcome(
                    selection = SmartShuffleSelectionResult(
                        track = resolved,
                        detectedGenre = genreHint.orEmpty(),
                        detectedLanguage = detectedLang.displayName,
                        usedAi = false
                    ),
                    aiErrorMessage = aiErrorMsg
                )
            }
        }
        SmartShuffleOutcome(selection = null, aiErrorMessage = aiErrorMsg)
    }

    private fun detectGenreForTrack(
        track: TrackEntity,
        cleanArtist: String,
        cleanTitle: String
    ): String? {
        val term = listOf(cleanArtist, cleanTitle).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (term.isNotBlank()) {
            val url = "https://itunes.apple.com/search?term=${encode(term)}&media=music&entity=song&limit=3"
            val body = httpGet(url, fast = true)
            if (body != null) {
                val itunesGenre = runCatching {
                    val arr = JSONObject(body).optJSONArray("results") ?: return@runCatching null
                    (0 until arr.length()).firstNotNullOfOrNull { idx ->
                        arr.optJSONObject(idx)?.optString("primaryGenreName")?.trim()?.takeIf {
                            it.isNotBlank() && !it.equals("Music", ignoreCase = true)
                        }
                    }
                }.getOrNull()
                if (!itunesGenre.isNullOrBlank()) {
                    return itunesGenre
                }
            }
        }

        val albumLower = track.album.trim().lowercase()
        if (KNOWN_GENRE_KEYWORDS.any { albumLower.contains(it) }) {
            return track.album.trim()
        }
        return null
    }

    suspend fun preResolveUpcomingTracks(
        selectedTrack: TrackEntity,
        queue: List<TrackEntity>,
        onTrackResolved: suspend (TrackEntity) -> Unit
    ) = withContext(Dispatchers.IO) {
        val selectedPos = queue.indexOfFirst {
            it.stableId == selectedTrack.stableId || it.uriString == selectedTrack.uriString
        }.coerceAtLeast(0)
        val upcomingPending = queue
            .drop(selectedPos + 1)
            .filter { item ->
                item.isOnlineStream && getValidCachedStreamUrl(item.stableId) == null
            }
            .take(3)

        coroutineScope {
            upcomingPending.map { candidate ->
                async {
                    val resolved = withTimeoutOrNull(4500L) { resolveSingleTrack(candidate) }
                    if (resolved != null && resolved.uriString.startsWith("http", ignoreCase = true)) {
                        onTrackResolved(resolved)
                    }
                }
            }.awaitAll()
        }
    }

    suspend fun loadPlaylistTracks(playlist: OnlinePlaylistSuggestion): Result<List<TrackEntity>> =
        withContext(Dispatchers.IO) {
            if (playlist.preloadedTracks.isNotEmpty()) {
                return@withContext Result.success(sortByHighestAudioQuality(playlist.preloadedTracks))
            }
            runCatching {
                val raw = when (playlist.platform) {
                    OnlinePlatform.AUDIUS -> loadAudiusPlaylistTracks(playlist.id)
                    OnlinePlatform.JIOSAAVN -> loadJioSaavnPlaylistTracks(playlist.id)
                    OnlinePlatform.SOUNDCLOUD -> loadSoundCloudPlaylistTracks(playlist.id)
                    OnlinePlatform.ARCHIVE -> loadArchiveItemTracks(playlist.id, playlist.title, playlist.creator, playlist.artworkUrl)
                    OnlinePlatform.YOUTUBE -> loadYouTubePlaylistTracks(playlist.id)
                    OnlinePlatform.HEARTHIS,
                    OnlinePlatform.CCMIXTER,
                    OnlinePlatform.BANDCAMP -> emptyList()
                }
                sortByHighestAudioQuality(raw)
            }
        }

    suspend fun enrichOnlineTrackMetadata(track: TrackEntity): OnlineTrackEnrichment? = withContext(Dispatchers.IO) {
        val candidates = buildCleanSearchCandidates(track.title, track.artist)
        for ((candArtist, candTitle) in candidates) {
            val term = listOf(candArtist, candTitle).filter { it.isNotBlank() }.joinToString(" ").trim()
            if (term.isBlank()) continue
            val url = "https://itunes.apple.com/search?term=${encode(term)}&media=music&entity=song&limit=6"
            val body = httpGet(url, fast = true) ?: continue
            val results = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: continue
            val best = pickBestItunesMatch(results, candTitle, candArtist, track.durationMs)
            if (best != null) return@withContext best
        }
        null
    }

    private fun pickBestItunesMatch(
        results: JSONArray,
        expectedTitle: String,
        expectedArtist: String,
        expectedDurationMs: Long
    ): OnlineTrackEnrichment? {
        val expTitleTokens = tokenizeForMatch(expectedTitle)
        val expArtistTokens = tokenizeForMatch(expectedArtist)
        if (expTitleTokens.isEmpty()) return null

        var bestScore = -1.0
        var bestMatch: OnlineTrackEnrichment? = null

        for (i in 0 until results.length()) {
            val obj = results.optJSONObject(i) ?: continue
            val tName = obj.optString("trackName").trim()
            val aName = obj.optString("artistName").trim()
            if (tName.isBlank() || aName.isBlank()) continue

            val titleOverlap = tokenOverlapScore(expTitleTokens, tokenizeForMatch(tName))
            if (titleOverlap < 0.50) continue

            val artistOverlap = if (expArtistTokens.isNotEmpty()) {
                tokenOverlapScore(expArtistTokens, tokenizeForMatch(aName))
            } else 0.0

            val durMs = obj.optLong("trackTimeMillis", 0L)
            val durPenalty = if (expectedDurationMs > 0L && durMs > 0L) {
                val diffSec = abs(expectedDurationMs - durMs) / 1000.0
                if (diffSec <= 12.0) 0.35 else if (diffSec <= 35.0) 0.1 else -0.25
            } else 0.0

            val score = (titleOverlap * 2.0) + (artistOverlap * 1.4) + durPenalty
            if (score > bestScore) {
                bestScore = score
                val art100 = obj.optString("artworkUrl100").trim()
                val highResArt = art100
                    .replace("100x100bb", "600x600bb")
                    .replace("http://", "https://")
                    .takeIf { it.startsWith("https://") }
                bestMatch = OnlineTrackEnrichment(
                    artworkUrl = highResArt,
                    officialTitle = tName,
                    officialArtist = aName,
                    officialAlbum = obj.optString("collectionName").trim().takeIf { it.isNotBlank() },
                    durationMs = durMs
                )
            }
        }
        return bestMatch
    }

    suspend fun resolveTrackForDownload(track: TrackEntity): Result<TrackEntity> = withContext(Dispatchers.IO) {
        resolveSingleTrackResult(track)
    }

    private suspend fun resolveSingleTrack(track: TrackEntity): TrackEntity? {
        return resolveSingleTrackResult(track).getOrNull()
    }

    private suspend fun resolveSingleTrackResult(track: TrackEntity): Result<TrackEntity> {
        val stableId = track.stableId
        val uri = track.uriString

        getValidCachedStreamUrl(stableId)?.let { cached ->
            if (!isStreamUrlFailed(cached)) {
                val cachedIsHls = com.example.player.EnbeesPlayerController.isHlsMediaSource(cached, track.mimeType)
                return Result.success(
                    track.copy(
                        uriString = cached,
                        canonicalUri = stableId,
                        mimeType = if (cachedIsHls) "application/x-mpegURL" else track.mimeType
                    )
                )
            }
        }

        val isVirtualEnbeesUri = stableId.startsWith("enbees://", ignoreCase = true) ||
            uri.contains("youtube.com/watch", ignoreCase = true)

        if (!isVirtualEnbeesUri && uri.startsWith("http", ignoreCase = true)) {
            return resolveDirectHttpOnlineTrack(track, stableId, uri)
        }

        val base = track.copy(uriString = stableId, canonicalUri = stableId)
        val resolvedResult: Result<TrackEntity> = when {
            stableId.startsWith("enbees://soundcloud/") -> {
                val trackId = stableId.removePrefix("enbees://soundcloud/")
                val scResolved = resolveSoundCloudStreamUrl(trackId)
                if (scResolved != null) {
                    if (scResolved.backupUrls.isNotEmpty()) {
                        com.example.player.BackupStreamRegistry.registerBackupStreams(
                            primaryUri = scResolved.url,
                            backupUrls = scResolved.backupUrls
                        )
                    }
                    Result.success(
                        base.copy(
                            uriString = scResolved.url,
                            canonicalUri = stableId,
                            mimeType = if (scResolved.isHls) "application/x-mpegURL" else base.mimeType
                        )
                    )
                } else {
                    val crossFallback = resolveCrossPlatformAudioMatch(track)
                    if (crossFallback != null) {
                        Result.success(crossFallback.copy(canonicalUri = stableId))
                    } else {
                        Result.failure(IllegalStateException("SoundCloud audio stream could not be loaded right now."))
                    }
                }
            }
            stableId.startsWith("enbees://youtube/") || stableId.contains("youtube.com/watch", ignoreCase = true) -> {
                val videoId = YouTubeStreamRepository.extractVideoIdFromUrl(stableId)
                    ?: stableId.removePrefix("enbees://youtube/")
                resolveYouTubeStreamTrackResult(videoId, base)
            }
            else -> Result.failure(IllegalStateException("Unrecognized online audio source."))
        }

        val resolvedTrack = resolvedResult.getOrNull() ?: return resolvedResult
        resolvedStreamUrlCache[stableId] = resolvedTrack.uriString
        return Result.success(resolvedTrack)
    }

    private suspend fun resolveDirectHttpOnlineTrack(
        track: TrackEntity,
        stableId: String,
        uri: String
    ): Result<TrackEntity> {
        val candidateUrls = buildList {
            if (!isStreamUrlFailed(uri)) add(uri)
            if (uri.contains("saavncdn.com", ignoreCase = true)) {
                val downgraded160 = uri.replace(Regex("""_320\.mp4$"""), "_160.mp4")
                val downgraded96 = uri.replace(Regex("""_(?:320|160)\.mp4$"""), "_96.mp4")
                if (downgraded160 != uri && !isStreamUrlFailed(downgraded160)) add(downgraded160)
                if (downgraded96 != uri && !isStreamUrlFailed(downgraded96)) add(downgraded96)
            }
        }

        val expectHls = track.mimeType.equals("application/x-mpegURL", ignoreCase = true) ||
            uri.contains(".m3u8", ignoreCase = true)

        var chosenTrack: TrackEntity? = null
        val backupUrls = mutableListOf<String>()

        for (candidateUrl in candidateUrls) {
            val headers = buildHeadersForDirectUrl(candidateUrl)
            val probed = probePlayableStream(
                url = candidateUrl,
                userAgent = PLAYBACK_HTTP_USER_AGENT,
                extraHeaders = headers,
                expectHls = expectHls
            )
            if (probed != null && !isStreamUrlFailed(probed.finalUrl)) {
                registerHeadersForDirectUrl(probed.finalUrl, PLAYBACK_HTTP_USER_AGENT)
                if (probed.finalUrl != candidateUrl) {
                    registerHeadersForDirectUrl(candidateUrl, PLAYBACK_HTTP_USER_AGENT)
                }
                if (chosenTrack == null) {
                    chosenTrack = track.copy(
                        uriString = probed.finalUrl,
                        canonicalUri = stableId,
                        mimeType = if (probed.isHls) "application/x-mpegURL" else track.mimeType
                    )
                } else if (probed.finalUrl != chosenTrack.uriString) {
                    backupUrls.add(probed.finalUrl)
                }
            } else {
                markStreamUrlFailed(candidateUrl)
            }
        }

        if (chosenTrack != null) {
            if (backupUrls.isNotEmpty()) {
                com.example.player.BackupStreamRegistry.registerBackupStreams(
                    primaryUri = chosenTrack.uriString,
                    backupUrls = backupUrls
                )
            }
            resolvedStreamUrlCache[stableId] = chosenTrack.uriString
            return Result.success(chosenTrack)
        }

        val crossMatch = resolveCrossPlatformAudioMatch(track)
        if (crossMatch != null) {
            val synced = crossMatch.copy(canonicalUri = stableId)
            resolvedStreamUrlCache[stableId] = synced.uriString
            return Result.success(synced)
        }
        return Result.failure(
            IllegalStateException("Audio from ${OnlinePlatform.fromTrack(track)?.displayName ?: "this source"} is temporarily unavailable (403/blocked). Try another result.")
        )
    }

    private fun buildHeadersForDirectUrl(url: String): Map<String, String> {
        val lower = url.lowercase()
        return buildMap {
            put("User-Agent", PLAYBACK_HTTP_USER_AGENT)
            if (lower.contains("bcbits.com") || lower.contains("bandcamp.com")) {
                put("Referer", "https://bandcamp.com/")
                put("Origin", "https://bandcamp.com")
            } else if (lower.contains("hearthis.at")) {
                put("Referer", "https://hearthis.at/")
            }
        }
    }

    private fun registerHeadersForDirectUrl(url: String, userAgent: String) {
        val lower = url.lowercase()
        val referer = when {
            lower.contains("bcbits.com") || lower.contains("bandcamp.com") -> "https://bandcamp.com/"
            lower.contains("hearthis.at") -> "https://hearthis.at/"
            else -> null
        }
        val origin = when {
            lower.contains("bcbits.com") || lower.contains("bandcamp.com") -> "https://bandcamp.com"
            else -> null
        }
        StreamHeadersRegistry.registerHeaders(
            url = url,
            userAgent = userAgent,
            referer = referer,
            origin = origin
        )
    }

    private fun getValidCachedStreamUrl(key: String): String? {
        val cached = resolvedStreamUrlCache[key] ?: return null
        val expireSec = Regex("""[?&]expire=(\d+)""").find(cached)?.groupValues?.getOrNull(1)?.toLongOrNull()
        if (expireSec != null) {
            val nowSec = System.currentTimeMillis() / 1000L
            if (nowSec >= expireSec - 120L) {
                resolvedStreamUrlCache.remove(key)
                return null
            }
        }
        return cached
    }

    // =========================================================================
    // 1. INTERNET ARCHIVE (Hi-Res 24-bit FLAC, 16-bit FLAC/WAV, 320 kbps MP3)
    // =========================================================================

    private suspend fun fetchArchive(query: String): OnlineSearchResultBundle = coroutineScope {
        val musicLucene = if (query.isBlank()) {
            "mediatype:(audio) AND (collection:(audio_music) OR collection:(opensource_audio) OR subject:(music))"
        } else {
            val safe = query.replace("\"", " ").trim()
            "(title:($safe) OR creator:($safe) OR subject:($safe)) AND mediatype:(audio)"
        }
        val losslessLucene = if (query.isBlank()) {
            "mediatype:(audio) AND (format:(\"24bit Flac\") OR format:(Flac)) AND (collection:(etree) OR collection:(audio_music))"
        } else {
            val safe = query.replace("\"", " ").trim()
            "(title:($safe) OR creator:($safe)) AND mediatype:(audio) AND (format:(Flac) OR format:(\"24bit Flac\") OR format:(WAVE))"
        }

        val musicUrl = "https://archive.org/advancedsearch.php?q=${encode(musicLucene)}" +
            "&fl[]=identifier&fl[]=title&fl[]=creator&sort[]=downloads+desc&rows=5&page=1&output=json"
        val losslessUrl = "https://archive.org/advancedsearch.php?q=${encode(losslessLucene)}" +
            "&fl[]=identifier&fl[]=title&fl[]=creator&sort[]=downloads+desc&rows=4&page=1&output=json"

        val musicDeferred = async { httpGet(musicUrl, fast = true) }
        val losslessDeferred = async { httpGet(losslessUrl, fast = true) }

        val mergedDocs = buildList {
            val seenIds = mutableSetOf<String>()
            listOfNotNull(losslessDeferred.await(), musicDeferred.await()).forEach { body ->
                val docs = runCatching {
                    JSONObject(body).optJSONObject("response")?.optJSONArray("docs")
                }.getOrNull() ?: return@forEach
                for (i in 0 until docs.length()) {
                    val doc = docs.optJSONObject(i) ?: continue
                    val id = doc.optString("identifier").trim()
                    if (id.isNotBlank() && seenIds.add(id)) {
                        add(doc)
                    }
                }
            }
        }.take(6)

        val itemResults = mergedDocs.map { doc ->
            async {
                val identifier = doc.optString("identifier").trim()
                val itemTitle = parseArchiveStringField(doc, "title").ifBlank { identifier }
                val itemCreator = parseArchiveStringField(doc, "creator").ifBlank { "Artis Online" }
                val artUrl = "https://archive.org/services/img/$identifier"
                val tracks = withTimeoutOrNull(2200L) {
                    loadArchiveItemTracks(identifier, itemTitle, itemCreator, artUrl)
                }.orEmpty()
                if (tracks.isEmpty()) return@async null

                val leadTitle = tracks.first().title.lowercase()
                val qualityOptionsForLead = tracks
                    .filter { it.title.lowercase() == leadTitle }
                    .distinctBy { "${it.formatLabel}|${it.bitrateKbps}" }
                    .take(2)
                val otherLead = tracks
                    .filter { it.title.lowercase() != leadTitle }
                    .take(1)

                val playlist = if (tracks.size >= 2) {
                    OnlinePlaylistSuggestion(
                        id = identifier,
                        title = itemTitle,
                        creator = itemCreator,
                        artworkUrl = artUrl,
                        trackCount = tracks.distinctBy { it.title.lowercase() }.size,
                        platform = OnlinePlatform.ARCHIVE,
                        preloadedTracks = tracks
                    )
                } else null
                (qualityOptionsForLead + otherLead) to playlist
            }
        }.awaitAll().filterNotNull()

        OnlineSearchResultBundle(
            tracks = itemResults.flatMap { it.first },
            playlists = itemResults.mapNotNull { it.second }
        )
    }

    private fun parseArchiveStringField(doc: JSONObject, key: String): String {
        val raw = doc.opt(key) ?: return ""
        return when (raw) {
            is JSONArray -> raw.optString(0).trim()
            else -> raw.toString().trim()
        }
    }

    private fun loadArchiveItemTracks(
        identifier: String,
        fallbackTitle: String,
        fallbackCreator: String,
        artworkUrl: String
    ): List<TrackEntity> {
        val body = httpGet("https://archive.org/metadata/$identifier/files", fast = true) ?: return emptyList()
        val files = runCatching {
            JSONObject(body).optJSONArray("result") ?: JSONObject(body).optJSONArray("files")
        }.getOrNull() ?: return emptyList()

        val candidates = mutableListOf<TrackEntity>()
        for (i in 0 until files.length()) {
            val f = files.optJSONObject(i) ?: continue
            val name = f.optString("name").trim()
            if (name.isBlank()) continue
            val lower = name.lowercase()
            val formatTag = f.optString("format").trim()
            val lowerFormat = formatTag.lowercase()

            val is24BitFlac = lower.endsWith(".flac") && (lowerFormat.contains("24bit") || lower.contains("24bit"))
            val isFlac = lower.endsWith(".flac")
            val isWav = lower.endsWith(".wav")
            val isAlac = lower.endsWith(".m4a") && lowerFormat.contains("lossless")
            val isM4a = lower.endsWith(".m4a")
            val isMp3 = lower.endsWith(".mp3")
            val isOgg = lower.endsWith(".ogg") || lower.endsWith(".opus")

            if (!isFlac && !isWav && !isAlac && !isM4a && !isMp3 && !isOgg) continue
            if (lower.contains("_64kb") || (lower.contains("_vbr_mp3") && lower.endsWith(".png"))) continue

            val durationMs = parseDurationMs(f.opt("length"))
            val fileSizeBytes = f.optString("size").toLongOrNull() ?: f.optLong("size", 0L)
            val parsedBitrate = f.optString("bitrate").replace(Regex("""[^\d]"""), "").toIntOrNull()
                ?: f.optInt("bitrate", 0)
            val computedBitrate = if (parsedBitrate > 0) {
                parsedBitrate
            } else if (fileSizeBytes > 0L && durationMs > 1000L) {
                ((fileSizeBytes * 8L) / durationMs).toInt()
            } else 0

            val parsedSr = f.optString("sample_rate").replace(Regex("""[^\d]"""), "").toIntOrNull()
                ?: f.optInt("sample_rate", 0)

            val bitDepth = if (is24BitFlac) 24 else 16
            val sampleRateHz = when {
                parsedSr in 8000..384000 -> parsedSr
                is24BitFlac -> 96000
                else -> 44100
            }
            val isLossless = isFlac || isWav || isAlac
            val isHiRes = isLossless && (bitDepth >= 24 || sampleRateHz > 48000)
            val bitrateKbps = when {
                computedBitrate in 32..9600 -> computedBitrate
                isHiRes -> 2304
                isLossless -> 1411
                lower.contains("320") || lowerFormat.contains("320") -> 320
                isM4a -> 256
                isMp3 -> 192
                else -> 160
            }

            val encodedPath = name.split("/").joinToString("/") { encode(it).replace("+", "%20") }
            val streamUrl = "https://archive.org/download/$identifier/$encodedPath"
            val trackTitle = f.optString("title").trim()
                .ifBlank { name.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ') }
                .ifBlank { fallbackTitle }
            val trackArtist = f.optString("artist").trim()
                .ifBlank { f.optString("creator").trim() }
                .ifBlank { fallbackCreator.ifBlank { "Artis Online" } }

            val mimeType = when {
                isFlac -> "audio/flac"
                isWav -> "audio/wav"
                isM4a || isAlac -> "audio/mp4"
                isOgg -> "audio/ogg"
                else -> "audio/mpeg"
            }
            val formatLabel = when {
                isFlac -> "FLAC"
                isWav -> "WAV"
                isAlac -> "ALAC"
                isM4a -> "AAC"
                else -> lower.substringAfterLast('.').uppercase()
            }

            candidates.add(
                buildOnlineTrack(
                    uriString = streamUrl,
                    title = trackTitle,
                    artist = trackArtist,
                    album = fallbackTitle,
                    durationMs = durationMs,
                    artworkUrl = artworkUrl,
                    platform = OnlinePlatform.ARCHIVE,
                    mimeType = mimeType,
                    formatLabel = formatLabel,
                    sampleRateHz = sampleRateHz,
                    bitDepth = bitDepth,
                    bitrateKbps = bitrateKbps,
                    isLossless = isLossless,
                    isHiRes = isHiRes,
                    fileSizeBytes = fileSizeBytes
                )
            )
        }

        return sortByHighestAudioQuality(candidates)
            .distinctBy { "${it.title.lowercase()}|${it.formatLabel}|${it.bitrateKbps}" }
            .take(24)
    }

    // =========================================================================
    // 2. JIOSAAVN (Mainstream Global & Asian Catalog — 320 kbps AAC Direct)
    // =========================================================================

    private suspend fun fetchJioSaavn(query: String): OnlineSearchResultBundle = coroutineScope {
        val tracksDeferred = async {
            val url = if (query.isBlank()) {
                "https://www.jiosaavn.com/api.php?__call=content.getTrending&api_version=4&_format=json&_marker=0&ctx=web6dot0&entity_type=song&entity_language=english"
            } else {
                "https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&ctx=web6dot0&api_version=4&n=14&p=1&q=${encode(query)}"
            }
            val body = httpGet(url, fast = true) ?: return@async emptyList()
            val arr = runCatching {
                val trimmed = body.trimStart()
                if (trimmed.startsWith("[")) {
                    JSONArray(trimmed)
                } else {
                    val root = JSONObject(trimmed)
                    root.optJSONArray("results") ?: root.optJSONArray("list")
                }
            }.getOrNull() ?: return@async emptyList()

            buildList {
                for (i in 0 until arr.length().coerceAtMost(14)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseJioSaavnTrack(obj)?.let { add(it) }
                }
            }
        }

        val playlistsDeferred = async {
            if (query.isBlank()) return@async emptyList()
            val url = "https://www.jiosaavn.com/api.php?__call=autocomplete.get&_format=json&_marker=0&ctx=web6dot0&query=${encode(query)}"
            val body = httpGet(url, fast = true) ?: return@async emptyList()
            val playlistsData = runCatching {
                JSONObject(body).optJSONObject("playlists")?.optJSONArray("data")
            }.getOrNull() ?: return@async emptyList()

            buildList {
                for (i in 0 until playlistsData.length().coerceAtMost(5)) {
                    val p = playlistsData.optJSONObject(i) ?: continue
                    val id = p.optString("id").trim()
                    val title = unescapeHtmlEntities(p.optString("title").trim())
                    if (id.isBlank() || title.isBlank()) continue
                    val art = p.optString("image").trim()
                        .replace("150x150", "500x500")
                        .replace("50x50", "500x500")
                        .replace("http://", "https://")
                    val creator = unescapeHtmlEntities(
                        p.optString("description").trim().ifBlank { "JioSaavn Editorial" }
                    )
                    add(
                        OnlinePlaylistSuggestion(
                            id = id,
                            title = title,
                            creator = creator,
                            artworkUrl = art,
                            trackCount = 0,
                            platform = OnlinePlatform.JIOSAAVN
                        )
                    )
                }
            }
        }

        OnlineSearchResultBundle(tracksDeferred.await(), playlistsDeferred.await())
    }

    private fun loadJioSaavnPlaylistTracks(playlistId: String): List<TrackEntity> {
        val url = "https://www.jiosaavn.com/api.php?__call=playlist.getDetails&_format=json&_marker=0&ctx=web6dot0&api_version=4&listid=${encode(playlistId)}"
        val body = httpGet(url) ?: return emptyList()
        val arr = runCatching {
            val root = JSONObject(body)
            root.optJSONArray("list") ?: root.optJSONArray("songs")
        }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseJioSaavnTrack(obj)?.let { add(it) }
            }
        }
    }

    private fun parseJioSaavnTrack(obj: JSONObject): TrackEntity? {
        val moreInfo = obj.optJSONObject("more_info")
        val encrypted = moreInfo?.optString("encrypted_media_url")?.takeIf { it.isNotBlank() }
            ?: obj.optString("encrypted_media_url").takeIf { it.isNotBlank() }
            ?: return null

        val supports320 = moreInfo?.optString("320kbps").equals("true", ignoreCase = true) ||
            obj.optString("320kbps").equals("true", ignoreCase = true)
        val decryptedUrl = decryptJioSaavnUrl(encrypted, prefer320 = supports320) ?: return null
        val bitrate = if (decryptedUrl.contains("_320.")) 320 else if (decryptedUrl.contains("_160.")) 160 else 96

        val title = unescapeHtmlEntities(
            obj.optString("title").trim().ifBlank { obj.optString("song").trim() }
        ).ifBlank { return null }

        val primaryArtists = moreInfo?.optJSONObject("artistMap")?.optJSONArray("primary_artists")
        val artistFromMap = buildString {
            if (primaryArtists != null) {
                for (i in 0 until primaryArtists.length().coerceAtMost(2)) {
                    val name = primaryArtists.optJSONObject(i)?.optString("name")?.trim().orEmpty()
                    if (name.isNotBlank()) {
                        if (isNotEmpty()) append(", ")
                        append(name)
                    }
                }
            }
        }
        val artist = unescapeHtmlEntities(
            artistFromMap.ifBlank { obj.optString("subtitle").trim().substringBefore(" - ") }
                .ifBlank { obj.optString("primary_artists").trim() }
                .ifBlank { "Artis Online" }
        )
        val album = unescapeHtmlEntities(
            moreInfo?.optString("album")?.trim().orEmpty()
                .ifBlank { obj.optString("album").trim() }
                .ifBlank { "JioSaavn" }
        )
        val durationSec = moreInfo?.optString("duration")?.toDoubleOrNull()
            ?: obj.optString("duration").toDoubleOrNull()
            ?: 0.0
        val artUrl = obj.optString("image").trim()
            .replace("150x150", "500x500")
            .replace("50x50", "500x500")
            .replace("http://", "https://")

        return buildOnlineTrack(
            uriString = decryptedUrl,
            title = title,
            artist = artist,
            album = album,
            durationMs = (durationSec.coerceAtLeast(0.0) * 1000.0).toLong(),
            artworkUrl = artUrl,
            platform = OnlinePlatform.JIOSAAVN,
            mimeType = "audio/mp4",
            formatLabel = "AAC",
            sampleRateHz = 44100,
            bitDepth = 16,
            bitrateKbps = bitrate
        )
    }

    // =========================================================================
    // 3. CCMIXTER (FLAC Lossless & 320 kbps MP3 Open Music Catalog)
    // =========================================================================

    private suspend fun fetchCcMixter(query: String): OnlineSearchResultBundle {
        val url = if (query.isBlank()) {
            "https://ccmixter.org/api/query?f=json&limit=10&sort=rank"
        } else {
            "https://ccmixter.org/api/query?f=json&search=${encode(query)}&limit=10"
        }
        val body = httpGet(url, fast = true) ?: return OnlineSearchResultBundle(emptyList(), emptyList())
        val trimmed = body.trimStart()
        if (!trimmed.startsWith("[")) return OnlineSearchResultBundle(emptyList(), emptyList())
        val arr = runCatching { JSONArray(trimmed) }.getOrNull() ?: return OnlineSearchResultBundle(emptyList(), emptyList())

        val tracks = buildList {
            for (i in 0 until arr.length().coerceAtMost(10)) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("upload_name").trim().ifBlank { continue }
                val artist = obj.optString("user_real_name").trim()
                    .ifBlank { obj.optString("user_name").trim() }
                    .ifBlank { "Artis ccMixter" }
                val filesArr = obj.optJSONArray("files") ?: continue

                val fileCandidates = mutableListOf<TrackEntity>()
                for (fIdx in 0 until filesArr.length()) {
                    val fObj = filesArr.optJSONObject(fIdx) ?: continue
                    val dlUrl = fObj.optString("download_url").trim().replace("http://", "https://")
                    if (!dlUrl.startsWith("https://")) continue

                    val fmtInfo = fObj.optJSONObject("file_format_info")
                    val mime = fmtInfo?.optString("mime_type")?.lowercase().orEmpty()
                    val fmtName = fmtInfo?.optString("format-name")?.uppercase().orEmpty()
                    val isFlac = fmtName.contains("FLAC") || mime.contains("flac") || dlUrl.lowercase().endsWith(".flac")
                    val isWav = fmtName.contains("WAV") || mime.contains("wav") || dlUrl.lowercase().endsWith(".wav")
                    val isMp3 = fmtName.contains("MP3") || mime.contains("mpeg") || dlUrl.lowercase().endsWith(".mp3")
                    if (!isFlac && !isWav && !isMp3) continue

                    val srRaw = fmtInfo?.optString("sr")?.trim().orEmpty()
                    val sampleRateHz = when {
                        srRaw.contains("96") -> 96000
                        srRaw.contains("48") -> 48000
                        else -> 44100
                    }
                    val brRaw = fmtInfo?.optString("br")?.replace(Regex("""[^\d]"""), "")?.toIntOrNull() ?: 0
                    val isLossless = isFlac || isWav
                    val bitrateKbps = when {
                        brRaw in 64..3000 -> brRaw
                        isLossless -> 1411
                        fmtInfo?.optString("br")?.contains("VBR", ignoreCase = true) == true -> 256
                        else -> 320
                    }
                    val durationMs = parseDurationMs(fmtInfo?.optString("ps"))
                    val sizeBytes = fObj.optLong("file_filesize", 0L)
                    val formatLabel = when {
                        isFlac -> "FLAC"
                        isWav -> "WAV"
                        else -> "MP3"
                    }
                    fileCandidates.add(
                        buildOnlineTrack(
                            uriString = dlUrl,
                            title = title,
                            artist = artist,
                            album = "ccMixter",
                            durationMs = durationMs,
                            artworkUrl = "",
                            platform = OnlinePlatform.CCMIXTER,
                            mimeType = if (mime.isNotBlank()) mime else if (isFlac) "audio/flac" else "audio/mpeg",
                            formatLabel = formatLabel,
                            sampleRateHz = sampleRateHz,
                            bitDepth = 16,
                            bitrateKbps = bitrateKbps,
                            isLossless = isLossless,
                            isHiRes = sampleRateHz > 48000 && isLossless,
                            fileSizeBytes = sizeBytes
                        )
                    )
                }
                sortByHighestAudioQuality(fileCandidates)
                    .distinctBy { it.formatLabel }
                    .take(2)
                    .forEach { add(it) }
            }
        }
        return OnlineSearchResultBundle(tracks, emptyList())
    }

    // =========================================================================
    // 4. AUDIUS (320 kbps Full Tracks & Playlists)
    // =========================================================================

    private suspend fun fetchAudius(query: String): OnlineSearchResultBundle = coroutineScope {
        val tracksDeferred = async {
            val url = if (query.isBlank()) {
                "https://api.audius.co/v1/tracks/trending?app_name=EnbeesMusic&limit=14"
            } else {
                "https://api.audius.co/v1/tracks/search?query=${encode(query)}&app_name=EnbeesMusic"
            }
            val body = httpGet(url, fast = true) ?: return@async emptyList()
            val arr = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: return@async emptyList()
            buildList {
                for (i in 0 until arr.length().coerceAtMost(12)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseAudiusTrack(obj)?.let { add(it) }
                }
            }
        }

        val playlistsDeferred = async {
            val url = if (query.isBlank()) {
                "https://api.audius.co/v1/playlists/trending?app_name=EnbeesMusic&limit=6"
            } else {
                "https://api.audius.co/v1/playlists/search?query=${encode(query)}&app_name=EnbeesMusic"
            }
            val body = httpGet(url, fast = true) ?: return@async emptyList()
            val arr = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: return@async emptyList()
            buildList {
                for (i in 0 until arr.length().coerceAtMost(6)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val name = obj.optString("playlist_name").trim()
                    if (id.isBlank() || name.isBlank()) continue
                    val user = obj.optJSONObject("user")
                    val creator = user?.optString("name")?.takeIf { it.isNotBlank() }
                        ?: user?.optString("handle")?.takeIf { it.isNotBlank() }
                        ?: "Koleksi Pilihan"
                    val artwork = obj.optJSONObject("artwork")
                    val artUrl = artwork?.optString("480x480")?.takeIf { it.isNotBlank() }
                        ?: artwork?.optString("1000x1000")?.takeIf { it.isNotBlank() }
                        ?: artwork?.optString("150x150")?.takeIf { it.isNotBlank() }
                        ?: ""
                    val trackCount = obj.optInt("track_count", obj.optJSONArray("playlist_contents")?.length() ?: 0)
                    add(
                        OnlinePlaylistSuggestion(
                            id = id,
                            title = name,
                            creator = creator,
                            artworkUrl = artUrl,
                            trackCount = trackCount,
                            platform = OnlinePlatform.AUDIUS
                        )
                    )
                }
            }
        }

        OnlineSearchResultBundle(tracksDeferred.await(), playlistsDeferred.await())
    }

    private fun loadAudiusPlaylistTracks(playlistId: String): List<TrackEntity> {
        val body = httpGet("https://api.audius.co/v1/playlists/$playlistId/tracks?app_name=EnbeesMusic")
            ?: return emptyList()
        val arr = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseAudiusTrack(obj)?.let { add(it) }
            }
        }
    }

    private fun parseAudiusTrack(obj: JSONObject): TrackEntity? {
        val id = obj.optString("id").trim()
        if (id.isBlank() || !obj.optBoolean("is_streamable", true)) return null
        val streamUrl = "https://api.audius.co/v1/tracks/$id/stream?app_name=EnbeesMusic"
        val artwork = obj.optJSONObject("artwork")
        val artUrl = artwork?.optString("480x480")?.takeIf { it.isNotBlank() }
            ?: artwork?.optString("1000x1000")?.takeIf { it.isNotBlank() }
            ?: artwork?.optString("150x150")?.takeIf { it.isNotBlank() }
            ?: ""
        val user = obj.optJSONObject("user")
        val title = obj.optString("title").trim().ifBlank { "Untitled Track" }
        val artist = user?.optString("name")?.trim().orEmpty().ifBlank {
            user?.optString("handle")?.trim().orEmpty().ifBlank { "Artis Online" }
        }
        val album = obj.optString("genre").trim().ifBlank { "Audius" }
        val durationMs = (obj.optDouble("duration", 0.0).coerceAtLeast(0.0) * 1000.0).toLong()
        return buildOnlineTrack(
            uriString = streamUrl,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            artworkUrl = artUrl,
            platform = OnlinePlatform.AUDIUS,
            mimeType = "audio/mpeg",
            formatLabel = "MP3",
            sampleRateHz = 48000,
            bitDepth = 16,
            bitrateKbps = 320
        )
    }

    // =========================================================================
    // 5. HEARTHIS.AT (High-Bitrate Full Tracks)
    // =========================================================================

    private suspend fun fetchHearthis(query: String): OnlineSearchResultBundle {
        val url = if (query.isBlank()) {
            "https://api-v2.hearthis.at/?type=popular&count=10"
        } else {
            "https://api-v2.hearthis.at/search/?q=${encode(query)}&type=tracks&count=10"
        }
        val body = httpGet(url, fast = true) ?: return OnlineSearchResultBundle(emptyList(), emptyList())
        if (!body.trimStart().startsWith("[")) {
            return OnlineSearchResultBundle(emptyList(), emptyList())
        }
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return OnlineSearchResultBundle(emptyList(), emptyList())
        val tracks = buildList {
            for (i in 0 until arr.length().coerceAtMost(10)) {
                val obj = arr.optJSONObject(i) ?: continue
                val streamUrl = obj.optString("stream_url").trim().replace("http://", "https://")
                val downloadUrl = obj.optString("download_url").trim().replace("http://", "https://")
                val downloadable = obj.optString("downloadable") == "1"
                val dlLower = downloadUrl.lowercase()
                val dlExtLossless = downloadable && (dlLower.endsWith(".flac") || dlLower.endsWith(".wav"))

                val chosenUrl = when {
                    dlExtLossless && downloadUrl.startsWith("https://") -> downloadUrl
                    streamUrl.startsWith("https://") -> streamUrl
                    else -> continue
                }
                val title = obj.optString("title").trim().ifBlank { continue }
                val user = obj.optJSONObject("user")
                val artist = user?.optString("username")?.trim().orEmpty().ifBlank { "Artis Online" }
                val artUrl = obj.optString("artwork_url").trim().replace("http://", "https://")
                val durationSec = obj.optString("duration").toDoubleOrNull()
                    ?: obj.optDouble("duration", 0.0)
                val parsedBitrate = obj.optString("bitrate").toIntOrNull() ?: obj.optInt("bitrate", 0)
                val formatLabel = when {
                    dlExtLossless && dlLower.endsWith(".flac") -> "FLAC"
                    dlExtLossless && dlLower.endsWith(".wav") -> "WAV"
                    else -> "MP3"
                }
                val isLossless = dlExtLossless
                val bitrateKbps = when {
                    parsedBitrate in 64..3000 -> parsedBitrate
                    isLossless -> 1411
                    else -> 320
                }
                add(
                    buildOnlineTrack(
                        uriString = chosenUrl,
                        title = title,
                        artist = artist,
                        album = obj.optString("genre").trim().ifBlank { "Hearthis" },
                        durationMs = (durationSec.coerceAtLeast(0.0) * 1000.0).toLong(),
                        artworkUrl = artUrl,
                        platform = OnlinePlatform.HEARTHIS,
                        mimeType = if (formatLabel == "FLAC") "audio/flac" else if (formatLabel == "WAV") "audio/wav" else "audio/mpeg",
                        formatLabel = formatLabel,
                        sampleRateHz = 44100,
                        bitDepth = 16,
                        bitrateKbps = bitrateKbps,
                        isLossless = isLossless
                    )
                )
            }
        }
        return OnlineSearchResultBundle(tracks, emptyList())
    }

    // =========================================================================
    // 6. BANDCAMP (Indie & Independent Label Catalogs via Tralbum JSON)
    // =========================================================================

    private suspend fun fetchBandcamp(query: String): OnlineSearchResultBundle = coroutineScope {
        val searchSeed = query.ifBlank { "electronic" }
        val url = "https://bandcamp.com/api/bcsearch_public_api/1/autocomplete_elastic?search_text=${encode(searchSeed)}&full_resp=true"
        val body = httpGet(url, fast = true) ?: return@coroutineScope OnlineSearchResultBundle(emptyList(), emptyList())
        val results = runCatching {
            JSONObject(body).optJSONObject("auto")?.optJSONArray("results")
                ?: JSONObject(body).optJSONArray("results")
        }.getOrNull() ?: return@coroutineScope OnlineSearchResultBundle(emptyList(), emptyList())

        val candidates = buildList {
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val type = item.optString("type").lowercase()
                if (type != "t" && type != "a") continue
                val itemUrl = item.optString("url").trim().takeIf { it.startsWith("https://") } ?: continue
                val fallbackName = item.optString("name").trim()
                val fallbackBand = item.optString("band_name").trim()
                val imgId = item.optLong("img_id", 0L)
                val fallbackArt = if (imgId > 0L) "https://f4.bcbits.com/img/a${imgId}_10.jpg" else ""
                add(listOf(type, itemUrl, fallbackName, fallbackBand, fallbackArt))
                if (size >= 3) break
            }
        }

        val parsedItems = candidates.map { info ->
            async {
                withTimeoutOrNull(1800L) {
                    val pageUrl = info[1]
                    val html = httpGet(pageUrl, fast = true) ?: return@withTimeoutOrNull null
                    val attrMatch = Regex("""data-tralbum="([^"]+)"""").find(html) ?: return@withTimeoutOrNull null
                    val decodedJson = unescapeHtmlEntities(attrMatch.groupValues[1])
                    val tralbum = JSONObject(decodedJson)
                    val trackInfo = tralbum.optJSONArray("trackinfo") ?: return@withTimeoutOrNull null
                    val albumArtId = tralbum.optJSONObject("current")?.optLong("art_id", 0L) ?: 0L
                    val artUrl = if (albumArtId > 0L) {
                        "https://f4.bcbits.com/img/a${albumArtId}_10.jpg"
                    } else info[4]
                    val bandArtist = tralbum.optString("artist").trim().ifBlank { info[3] }.ifBlank { "Bandcamp Artist" }
                    val albumTitle = tralbum.optJSONObject("current")?.optString("title")?.trim().orEmpty()
                        .ifBlank { info[2] }.ifBlank { "Bandcamp" }

                    val extractedTracks = buildList {
                        for (tIdx in 0 until trackInfo.length()) {
                            val t = trackInfo.optJSONObject(tIdx) ?: continue
                            val streamUrl = t.optJSONObject("file")?.optString("mp3-128")?.trim()
                                ?.takeIf { it.startsWith("http") } ?: continue
                            val tTitle = t.optString("title").trim().ifBlank { info[2] }.ifBlank { continue }
                            val durSec = t.optDouble("duration", 0.0)
                            add(
                                buildOnlineTrack(
                                    uriString = streamUrl,
                                    title = tTitle,
                                    artist = bandArtist,
                                    album = albumTitle,
                                    durationMs = (durSec.coerceAtLeast(0.0) * 1000.0).toLong(),
                                    artworkUrl = artUrl,
                                    platform = OnlinePlatform.BANDCAMP,
                                    mimeType = "audio/mpeg",
                                    formatLabel = "MP3",
                                    sampleRateHz = 44100,
                                    bitDepth = 16,
                                    bitrateKbps = 128
                                )
                            )
                        }
                    }
                    if (extractedTracks.isEmpty()) return@withTimeoutOrNull null
                    val playlist = if (info[0] == "a" && extractedTracks.size >= 2) {
                        OnlinePlaylistSuggestion(
                            id = pageUrl,
                            title = albumTitle,
                            creator = bandArtist,
                            artworkUrl = artUrl,
                            trackCount = extractedTracks.size,
                            platform = OnlinePlatform.BANDCAMP,
                            preloadedTracks = extractedTracks
                        )
                    } else null
                    extractedTracks.take(2) to playlist
                }
            }
        }.awaitAll().filterNotNull()

        OnlineSearchResultBundle(
            tracks = parsedItems.flatMap { it.first },
            playlists = parsedItems.mapNotNull { it.second }
        )
    }

    // =========================================================================
    // 7. SOUNDCLOUD (Dynamic client_id + Progressive AAC/MP3 + Playlists)
    // =========================================================================

    private suspend fun getOrFetchSoundCloudClientId(): String? {
        cachedSoundCloudClientId?.let { return it }
        val homeHtml = httpGet("https://soundcloud.com/discover", fast = true) ?: return null
        val scriptRegex = Regex("""https://a-v2\.sndcdn\.com/assets/[^"'\s]+\.js""")
        val scripts = scriptRegex.findAll(homeHtml).map { it.value }.toList().takeLast(4).reversed()
        val clientIdRegex = Regex("""client_id\s*[:=]\s*["']([a-zA-Z0-9]{24,40})["']""")
        val found = raceFirstNonNull(
            timeoutMs = 2000L,
            producers = scripts.map { scriptUrl ->
                suspend {
                    httpGet(scriptUrl, fast = true)?.let { js ->
                        clientIdRegex.find(js)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                    }
                }
            }
        )
        if (!found.isNullOrBlank()) {
            cachedSoundCloudClientId = found
        }
        return cachedSoundCloudClientId
    }

    private suspend fun fetchSoundCloud(query: String): OnlineSearchResultBundle = coroutineScope {
        val clientId = getOrFetchSoundCloudClientId()
            ?: return@coroutineScope OnlineSearchResultBundle(emptyList(), emptyList())

        val tracksDeferred = async {
            val url = if (query.isBlank()) {
                "https://api-v2.soundcloud.com/charts?kind=top&genre=soundcloud%3Agenres%3Aall-music&client_id=$clientId&limit=10"
            } else {
                "https://api-v2.soundcloud.com/search/tracks?q=${encode(query)}&client_id=$clientId&limit=10"
            }
            val body = httpGet(url, fast = true) ?: return@async emptyList()
            val arr = runCatching { JSONObject(body).optJSONArray("collection") }.getOrNull() ?: return@async emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val rawObj = arr.optJSONObject(i) ?: continue
                    val trackObj = rawObj.optJSONObject("track") ?: rawObj
                    parseSoundCloudTrack(trackObj)?.let { add(it) }
                }
            }
        }

        val playlistsDeferred = async {
            if (query.isBlank()) return@async emptyList()
            val url = "https://api-v2.soundcloud.com/search/playlists?q=${encode(query)}&client_id=$clientId&limit=5"
            val body = httpGet(url, fast = true) ?: return@async emptyList()
            val arr = runCatching { JSONObject(body).optJSONArray("collection") }.getOrNull() ?: return@async emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optLong("id", 0L)
                    val title = obj.optString("title").trim()
                    if (id <= 0L || title.isBlank()) continue
                    val user = obj.optJSONObject("user")
                    val creator = user?.optString("username")?.trim().orEmpty().ifBlank { "Koleksi Pilihan" }
                    val art = (obj.optString("artwork_url").takeIf { it.isNotBlank() }
                        ?: user?.optString("avatar_url").orEmpty())
                        .replace("-large.", "-t500x500.")
                    val count = obj.optInt("track_count", 0)
                    add(
                        OnlinePlaylistSuggestion(
                            id = id.toString(),
                            title = title,
                            creator = creator,
                            artworkUrl = art,
                            trackCount = count,
                            platform = OnlinePlatform.SOUNDCLOUD
                        )
                    )
                }
            }
        }

        OnlineSearchResultBundle(tracksDeferred.await(), playlistsDeferred.await())
    }

    private fun parseSoundCloudTrack(obj: JSONObject): TrackEntity? {
        val id = obj.optLong("id", 0L)
        if (id <= 0L) return null
        val policy = obj.optString("policy").uppercase()
        if (policy == "SNIP" || policy == "BLOCK") return null

        val transcodings = obj.optJSONObject("media")?.optJSONArray("transcodings") ?: return null
        var progressiveUrl: String? = null
        var progFormatLabel = "MP3"
        var progMimeType = "audio/mpeg"
        var progBitrateKbps = 128

        var hlsUrl: String? = null
        var hlsFormatLabel = "MP3"
        var hlsBitrateKbps = 128

        for (i in 0 until transcodings.length()) {
            val t = transcodings.optJSONObject(i) ?: continue
            if (t.optBoolean("snipped", false)) continue
            val fmt = t.optJSONObject("format")
            val protocol = fmt?.optString("protocol")?.lowercase()
            val preset = t.optString("preset").lowercase()
            val mime = fmt?.optString("mime_type")?.lowercase().orEmpty()
            val tUrl = t.optString("url").trim()
            if (tUrl.isBlank()) continue

            if (protocol == "progressive") {
                val isAac = preset.contains("aac") || mime.contains("mp4")
                val kbps = if (isAac) {
                    if (preset.contains("160")) 160 else 256
                } else 128
                if (progressiveUrl == null || kbps > progBitrateKbps) {
                    progressiveUrl = tUrl
                    progFormatLabel = if (isAac) "AAC" else "MP3"
                    progMimeType = if (isAac) "audio/mp4" else "audio/mpeg"
                    progBitrateKbps = kbps
                }
            } else if (protocol == "hls") {
                val isAac = preset.contains("aac") || mime.contains("mp4")
                val isOpus = preset.contains("opus") || mime.contains("opus")
                val kbps = when {
                    isAac -> if (preset.contains("160")) 160 else 256
                    isOpus -> 128
                    else -> 128
                }
                if (hlsUrl == null || kbps > hlsBitrateKbps) {
                    hlsUrl = tUrl
                    hlsFormatLabel = when {
                        isAac -> "AAC"
                        isOpus -> "OPUS"
                        else -> "MP3"
                    }
                    hlsBitrateKbps = kbps
                }
            }
        }

        val chosenTranscodingUrl = progressiveUrl ?: hlsUrl ?: return null
        val isHls = (progressiveUrl == null)
        val formatLabel = if (isHls) hlsFormatLabel else progFormatLabel
        val mimeType = if (isHls) "application/x-mpegURL" else progMimeType
        val bitrateKbps = if (isHls) hlsBitrateKbps else progBitrateKbps

        val trackIdStr = id.toString()
        soundCloudTranscodingCache[trackIdStr] = chosenTranscodingUrl

        val title = obj.optString("title").trim().ifBlank { "Untitled Track" }
        val user = obj.optJSONObject("user")
        val artist = user?.optString("username")?.trim().orEmpty().ifBlank { "Artis Online" }
        val art = (obj.optString("artwork_url").takeIf { it.isNotBlank() }
            ?: user?.optString("avatar_url").orEmpty())
            .replace("-large.", "-t500x500.")
        val durationMs = obj.optLong("full_duration", obj.optLong("duration", 0L))
        return buildOnlineTrack(
            uriString = "enbees://soundcloud/$trackIdStr",
            title = title,
            artist = artist,
            album = obj.optString("genre").trim().ifBlank { "SoundCloud" },
            durationMs = durationMs,
            artworkUrl = art,
            platform = OnlinePlatform.SOUNDCLOUD,
            mimeType = mimeType,
            formatLabel = formatLabel,
            sampleRateHz = if (formatLabel == "OPUS") 48000 else 44100,
            bitDepth = 16,
            bitrateKbps = bitrateKbps
        )
    }

    private suspend fun resolveSoundCloudStreamUrl(trackId: String): SoundCloudStreamResult? {
        val clientId = getOrFetchSoundCloudClientId() ?: return null
        val candidates = mutableListOf<Pair<String, Boolean>>()

        val cachedTranscoding = soundCloudTranscodingCache[trackId]
        if (!cachedTranscoding.isNullOrBlank()) {
            candidates.add(cachedTranscoding to cachedTranscoding.contains("/hls", ignoreCase = true))
        }

        val trackBody = httpGet("https://api-v2.soundcloud.com/tracks/$trackId?client_id=$clientId", fast = true)
        if (!trackBody.isNullOrBlank()) {
            val transcodings = runCatching {
                JSONObject(trackBody).optJSONObject("media")?.optJSONArray("transcodings")
            }.getOrNull()
            if (transcodings != null) {
                val progressive = mutableListOf<Pair<String, Boolean>>()
                val hls = mutableListOf<Pair<String, Boolean>>()
                for (i in 0 until transcodings.length()) {
                    val t = transcodings.optJSONObject(i) ?: continue
                    if (t.optBoolean("snipped", false)) continue
                    val protocol = t.optJSONObject("format")?.optString("protocol")?.lowercase()
                    val u = t.optString("url").trim()
                    if (u.isBlank()) continue
                    if (protocol == "progressive") {
                        progressive.add(u to false)
                    } else if (protocol == "hls") {
                        hls.add(u to true)
                    }
                }
                (progressive + hls).forEach { pair ->
                    if (candidates.none { it.first == pair.first }) {
                        candidates.add(pair)
                    }
                }
            }
        }

        var primary: SoundCloudStreamResult? = null
        val backups = mutableListOf<String>()

        for ((transcodingUrl, hintHls) in candidates) {
            val sep = if (transcodingUrl.contains("?")) "&" else "?"
            val streamBody = httpGet("$transcodingUrl${sep}client_id=$clientId", fast = true) ?: continue
            val resolvedUrl = runCatching {
                JSONObject(streamBody).optString("url").takeIf { it.startsWith("http") }
            }.getOrNull() ?: continue
            if (isStreamUrlFailed(resolvedUrl)) continue

            val probed = probePlayableStream(
                url = resolvedUrl,
                userAgent = PLAYBACK_HTTP_USER_AGENT,
                expectHls = hintHls
            )
            if (probed == null || isStreamUrlFailed(probed.finalUrl)) {
                markStreamUrlFailed(resolvedUrl)
                continue
            }
            StreamHeadersRegistry.registerHeaders(url = probed.finalUrl, userAgent = PLAYBACK_HTTP_USER_AGENT)
            if (primary == null) {
                primary = SoundCloudStreamResult(
                    url = probed.finalUrl,
                    isHls = probed.isHls || hintHls
                )
            } else if (probed.finalUrl != primary.url) {
                backups.add(probed.finalUrl)
                if (backups.size >= 2) break
            }
        }
        return primary?.copy(backupUrls = backups.distinct())
    }

    private suspend fun loadSoundCloudPlaylistTracks(playlistId: String): List<TrackEntity> {
        val clientId = getOrFetchSoundCloudClientId() ?: return emptyList()
        val body = httpGet("https://api-v2.soundcloud.com/playlists/$playlistId?client_id=$clientId")
            ?: return emptyList()
        val tracksArr = JSONObject(body).optJSONArray("tracks") ?: return emptyList()
        val parsed = mutableListOf<TrackEntity>()
        val missingIds = mutableListOf<Long>()
        for (i in 0 until tracksArr.length()) {
            val tObj = tracksArr.optJSONObject(i) ?: continue
            val parsedTrack = parseSoundCloudTrack(tObj)
            if (parsedTrack != null) {
                parsed.add(parsedTrack)
            } else if (!tObj.has("title")) {
                val stubId = tObj.optLong("id", 0L)
                if (stubId > 0L) missingIds.add(stubId)
            }
        }
        if (missingIds.isNotEmpty()) {
            val idsParam = missingIds.take(15).joinToString(",")
            val batchBody = httpGet("https://api-v2.soundcloud.com/tracks?ids=$idsParam&client_id=$clientId")
            if (batchBody != null && batchBody.trimStart().startsWith("[")) {
                val arr = JSONArray(batchBody)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseSoundCloudTrack(obj)?.let { parsed.add(it) }
                }
            }
        }
        return parsed
    }

    // =========================================================================
    // 8. YOUTUBE (ANDROID/VR InnerTube + Verified Client Headers + Mirrors)
    // =========================================================================

    private suspend fun fetchYouTube(query: String): OnlineSearchResultBundle {
        // Primary native path: NewPipeExtractor (ServiceList.YouTube.getSearchExtractor)
        val rawBundle = withTimeoutOrNull(3500L) {
            youTubeStreamRepository.searchTracks(query, limit = 16).getOrNull()
        }?.takeIf { it.tracks.isNotEmpty() || it.playlists.isNotEmpty() }
            ?: run {
                val producers = buildList<suspend () -> OnlineSearchResultBundle?> {
                    if (query.isNotBlank()) {
                        add {
                            val res = runCatching { fetchYouTubeViaInnerTube(query) }.getOrNull()
                            if (res != null && (res.tracks.isNotEmpty() || res.playlists.isNotEmpty())) res else null
                        }
                    }
                    val orderedPiped = buildList {
                        preferredPipedBase?.let { add(it) }
                        pipedInstances.filterNot { it == preferredPipedBase }.forEach { add(it) }
                    }
                    orderedPiped.forEach { base ->
                        add {
                            val res = runCatching { fetchYouTubeViaPiped(base, query) }.getOrNull()
                            if (res != null && (res.tracks.isNotEmpty() || res.playlists.isNotEmpty())) {
                                preferredPipedBase = base
                                res
                            } else null
                        }
                    }
                    val orderedInvidious = buildList {
                        preferredInvidiousBase?.let { add(it) }
                        invidiousInstances.filterNot { it == preferredInvidiousBase }.forEach { add(it) }
                    }
                    orderedInvidious.forEach { base ->
                        add {
                            val res = runCatching { fetchYouTubeViaInvidious(base, query) }.getOrNull()
                            if (res != null && (res.tracks.isNotEmpty() || res.playlists.isNotEmpty())) {
                                preferredInvidiousBase = base
                                res
                            } else null
                        }
                    }
                }
                raceFirstNonNull(timeoutMs = 2600L, producers = producers)
                    ?: OnlineSearchResultBundle(emptyList(), emptyList())
            }

        val queryLower = query.lowercase()
        val wantsLongMix = queryLower.contains("album") ||
            queryLower.contains("mix") ||
            queryLower.contains("full") ||
            queryLower.contains("nonstop") ||
            queryLower.contains("live") ||
            queryLower.contains("concert")

        if (wantsLongMix || rawBundle.tracks.size <= 4) {
            return rawBundle
        }

        val normalTracks = rawBundle.tracks.filter { it.durationMs in 1L..900_000L }
        val filteredTracks = if (normalTracks.size >= 4) {
            normalTracks.take(12)
        } else {
            (normalTracks + rawBundle.tracks.filter { it.durationMs > 900_000L }.take(2)).take(12)
        }
        return rawBundle.copy(tracks = filteredTracks)
    }

    private fun fetchYouTubeViaInnerTube(query: String): OnlineSearchResultBundle {
        val payload = JSONObject().apply {
            put("query", query)
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "WEB")
                    put("clientVersion", "2.20250205.01.00")
                    put("hl", "id")
                    put("gl", "ID")
                })
            })
        }
        val body = httpPostJson(
            url = "https://www.youtube.com/youtubei/v1/search?prettyPrint=false",
            jsonBody = payload.toString(),
            headers = mapOf(
                "User-Agent" to PLAYBACK_HTTP_USER_AGENT,
                "Origin" to "https://www.youtube.com",
                "Referer" to "https://www.youtube.com/"
            )
        ) ?: return OnlineSearchResultBundle(emptyList(), emptyList())

        val root = JSONObject(body)
        val tracks = mutableListOf<TrackEntity>()
        val playlists = mutableListOf<OnlinePlaylistSuggestion>()
        collectInnerTubeSearchItems(root, tracks, playlists)
        return OnlineSearchResultBundle(
            tracks = tracks.distinctBy { it.uriString }.take(10),
            playlists = playlists.distinctBy { it.id }.take(5)
        )
    }

    private fun collectInnerTubeSearchItems(
        node: Any?,
        tracks: MutableList<TrackEntity>,
        playlists: MutableList<OnlinePlaylistSuggestion>
    ) {
        when (node) {
            is JSONObject -> {
                if (tracks.size < 12) {
                    node.optJSONObject("videoRenderer")?.let { vr ->
                        parseInnerTubeVideoRenderer(vr)?.let { tracks.add(it) }
                    }
                }
                if (playlists.size < 5) {
                    node.optJSONObject("playlistRenderer")?.let { pr ->
                        parseInnerTubePlaylistRenderer(pr)?.let { playlists.add(it) }
                    }
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k == "videoRenderer" || k == "playlistRenderer") continue
                    collectInnerTubeSearchItems(node.opt(k), tracks, playlists)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectInnerTubeSearchItems(node.opt(i), tracks, playlists)
                }
            }
        }
    }

    private fun parseInnerTubeVideoRenderer(vr: JSONObject): TrackEntity? {
        val videoId = vr.optString("videoId").trim()
        if (videoId.isBlank()) return null
        val durationText = extractInnerTubeText(vr.optJSONObject("lengthText"))
        val durationMs = parseDurationMs(durationText)
        if (durationMs <= 0L) return null
        val title = extractInnerTubeText(vr.optJSONObject("title")).ifBlank { return null }
        val artist = extractInnerTubeText(vr.optJSONObject("ownerText"))
            .ifBlank { extractInnerTubeText(vr.optJSONObject("longBylineText")) }
            .ifBlank { "Artis Online" }
        val thumbs = vr.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumb = thumbs?.optJSONObject((thumbs.length() - 1).coerceAtLeast(0))?.optString("url")
            ?.takeIf { it.startsWith("http") }
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        return buildOnlineTrack(
            uriString = "enbees://youtube/$videoId",
            title = title,
            artist = artist,
            album = "YouTube",
            durationMs = durationMs,
            artworkUrl = thumb,
            platform = OnlinePlatform.YOUTUBE,
            mimeType = "audio/mp4",
            formatLabel = "AAC",
            sampleRateHz = 44100,
            bitDepth = 16,
            bitrateKbps = 128
        )
    }

    private fun parseInnerTubePlaylistRenderer(pr: JSONObject): OnlinePlaylistSuggestion? {
        val playlistId = pr.optString("playlistId").trim()
        if (playlistId.isBlank()) return null
        val title = extractInnerTubeText(pr.optJSONObject("title")).ifBlank { return null }
        val creator = extractInnerTubeText(pr.optJSONObject("shortBylineText"))
            .ifBlank { extractInnerTubeText(pr.optJSONObject("longBylineText")) }
            .ifBlank { "Koleksi Pilihan" }
        val count = pr.optString("videoCount").toIntOrNull()
            ?: extractInnerTubeText(pr.optJSONObject("videoCountText"))
                .filter { it.isDigit() }.toIntOrNull()
            ?: 0
        val thumbs = pr.optJSONArray("thumbnails")?.optJSONObject(0)?.optJSONArray("thumbnails")
        val thumb = thumbs?.optJSONObject((thumbs.length() - 1).coerceAtLeast(0))?.optString("url")
            ?.takeIf { it.startsWith("http") } ?: ""
        return OnlinePlaylistSuggestion(
            id = playlistId,
            title = title,
            creator = creator,
            artworkUrl = thumb,
            trackCount = count,
            platform = OnlinePlatform.YOUTUBE
        )
    }

    private fun extractInnerTubeText(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText").trim()
        if (simple.isNotEmpty()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        return buildString {
            for (i in 0 until runs.length()) {
                append(runs.optJSONObject(i)?.optString("text").orEmpty())
            }
        }.trim()
    }

    private fun fetchYouTubeViaPiped(baseUrl: String, query: String): OnlineSearchResultBundle {
        val tracks = mutableListOf<TrackEntity>()
        if (query.isBlank()) {
            val trendJson = httpGet("$baseUrl/trending?region=ID", fast = true)
            if (trendJson != null && trendJson.trimStart().startsWith("[")) {
                val arr = JSONArray(trendJson)
                for (i in 0 until arr.length().coerceAtMost(8)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parsePipedStreamItem(obj)?.let { tracks.add(it) }
                }
            }
        } else {
            val songJson = httpGet("$baseUrl/search?q=${encode(query)}&filter=music_songs", fast = true)
                ?: httpGet("$baseUrl/search?q=${encode(query)}&filter=videos", fast = true)
            if (songJson != null) {
                val items = JSONObject(songJson).optJSONArray("items")
                if (items != null) {
                    for (i in 0 until items.length().coerceAtMost(8)) {
                        val obj = items.optJSONObject(i) ?: continue
                        parsePipedStreamItem(obj)?.let { tracks.add(it) }
                    }
                }
            }
        }
        return OnlineSearchResultBundle(tracks, emptyList())
    }

    private fun parsePipedStreamItem(obj: JSONObject): TrackEntity? {
        val rawUrl = obj.optString("url")
        val videoId = when {
            rawUrl.contains("v=") -> rawUrl.substringAfter("v=").substringBefore("&")
            rawUrl.startsWith("/watch/") -> rawUrl.removePrefix("/watch/")
            else -> ""
        }.trim()
        if (videoId.isBlank()) return null
        val durationSec = obj.optDouble("duration", 0.0)
        if (durationSec <= 0.0) return null
        val title = obj.optString("title").trim().ifBlank { return null }
        val artist = obj.optString("uploaderName").trim().ifBlank { "Artis Online" }
        val thumb = obj.optString("thumbnail").trim()
            .ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }
        return buildOnlineTrack(
            uriString = "enbees://youtube/$videoId",
            title = title,
            artist = artist,
            album = "YouTube",
            durationMs = (durationSec * 1000.0).toLong(),
            artworkUrl = thumb,
            platform = OnlinePlatform.YOUTUBE,
            mimeType = "audio/mp4",
            formatLabel = "AAC",
            sampleRateHz = 44100,
            bitDepth = 16,
            bitrateKbps = 128
        )
    }

    private fun fetchYouTubeViaInvidious(baseUrl: String, query: String): OnlineSearchResultBundle {
        val tracks = mutableListOf<TrackEntity>()
        if (query.isBlank()) {
            val body = httpGet("$baseUrl/api/v1/popular", fast = true)
                ?: return OnlineSearchResultBundle(emptyList(), emptyList())
            val arr = JSONArray(body)
            for (i in 0 until arr.length().coerceAtMost(8)) {
                val obj = arr.optJSONObject(i) ?: continue
                parseInvidiousVideo(obj)?.let { tracks.add(it) }
            }
        } else {
            val body = httpGet("$baseUrl/api/v1/search?q=${encode(query)}&type=video", fast = true)
            if (body != null && body.trimStart().startsWith("[")) {
                val arr = JSONArray(body)
                for (i in 0 until arr.length().coerceAtMost(8)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseInvidiousVideo(obj)?.let { tracks.add(it) }
                }
            }
        }
        return OnlineSearchResultBundle(tracks, emptyList())
    }

    private fun parseInvidiousVideo(obj: JSONObject): TrackEntity? {
        val videoId = obj.optString("videoId").trim()
        if (videoId.isBlank() || obj.optBoolean("liveNow", false)) return null
        val durationSec = obj.optDouble("lengthSeconds", 0.0)
        if (durationSec <= 0.0) return null
        val title = obj.optString("title").trim().ifBlank { return null }
        val artist = obj.optString("author").trim().ifBlank { "Artis Online" }
        val thumbs = obj.optJSONArray("videoThumbnails")
        val thumbUrl = thumbs?.optJSONObject(0)?.optString("url")
            ?.takeIf { it.startsWith("http") }
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        return buildOnlineTrack(
            uriString = "enbees://youtube/$videoId",
            title = title,
            artist = artist,
            album = "YouTube",
            durationMs = (durationSec * 1000.0).toLong(),
            artworkUrl = thumbUrl,
            platform = OnlinePlatform.YOUTUBE,
            mimeType = "audio/mp4",
            formatLabel = "AAC",
            sampleRateHz = 44100,
            bitDepth = 16,
            bitrateKbps = 128
        )
    }

    private data class InnerTubePlayerProfile(
        val clientName: String,
        val clientVersion: String,
        val clientIdHeader: String,
        val userAgent: String,
        val osName: String,
        val osVersion: String,
        val isWebClient: Boolean,
        val endpointUrl: String,
        val embedUrl: String? = null,
        val deviceMake: String? = null,
        val deviceModel: String? = null,
        val androidSdkVersion: Int? = null
    )

    private data class WatchPagePlayerMeta(
        val sts: Int?,
        val playerJsUrl: String?,
        val initialPlayerResponse: JSONObject?
    )

    private fun getOrFetchYouTubeVisitorData(): String? {
        val now = System.currentTimeMillis()
        cachedYouTubeVisitorData?.let { existing ->
            if (now - cachedYouTubeVisitorDataAtMs < 25 * 60_000L) return existing
        }
        val swBody = httpGet("https://www.youtube.com/sw.js_data", fast = true)
        val swVisitor = swBody?.let {
            Regex("""(Cgt[A-Za-z0-9_%-]{15,})""").find(it)?.groupValues?.getOrNull(1)?.trim()
        }
        if (!swVisitor.isNullOrBlank()) {
            cachedYouTubeVisitorData = swVisitor
            cachedYouTubeVisitorDataAtMs = now
            return cachedYouTubeVisitorData
        }

        val payload = JSONObject().apply {
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "ANDROID_VR")
                    put("clientVersion", "1.71.26")
                    put("hl", "id")
                    put("gl", "ID")
                })
            })
        }
        val body = httpPostJson(
            url = "https://youtubei.googleapis.com/youtubei/v1/visitor_id?prettyPrint=false",
            jsonBody = payload.toString(),
            headers = mapOf(
                "User-Agent" to "com.google.android.apps.youtube.vr.oculus/1.71.26 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
            )
        ) ?: return cachedYouTubeVisitorData
        val vData = runCatching {
            JSONObject(body).optJSONObject("responseContext")?.optString("visitorData")?.trim()
        }.getOrNull()
        if (!vData.isNullOrBlank()) {
            cachedYouTubeVisitorData = vData
            cachedYouTubeVisitorDataAtMs = now
        }
        return cachedYouTubeVisitorData
    }

    private fun fetchWatchPagePlayerMeta(videoId: String, ytCookies: String?): WatchPagePlayerMeta {
        val headers = buildMap {
            put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36")
            put("Accept-Language", "id-ID,id;q=0.9,en;q=0.8")
            if (!ytCookies.isNullOrBlank()) {
                put("Cookie", ytCookies)
            }
        }
        val watchHtml = httpGetWithHeaders(
            url = "https://www.youtube.com/watch?v=$videoId&bpctr=9999999999&has_verified=1",
            headers = headers
        )
        var fullJsUrl = watchHtml?.let { html ->
            Regex(""""(?:PLAYER_JS_URL|jsUrl)"\s*:\s*"([^"]+)"""")
                .find(html)?.groupValues?.getOrNull(1)
                ?.replace("\\/", "/")
                ?.let { path -> if (path.startsWith("http")) path else "https://www.youtube.com$path" }
        }
        var sts = watchHtml?.let { html ->
            Regex(""""STS"\s*:\s*(\d+)""").find(html)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }
        var playerResponse = watchHtml?.let { extractEmbeddedJsonObject(it, "ytInitialPlayerResponse") }

        // Fallback to /embed/<videoId> if watch HTML didn't expose player JS / STS (common under bot-gate)
        if (fullJsUrl.isNullOrBlank() || sts == null) {
            val embedHtml = httpGetWithHeaders(
                url = "https://www.youtube.com/embed/$videoId",
                headers = headers + ("Referer" to "https://www.youtube.com/")
            )
            if (!embedHtml.isNullOrBlank()) {
                if (fullJsUrl.isNullOrBlank()) {
                    fullJsUrl = Regex(""""(?:PLAYER_JS_URL|jsUrl)"\s*:\s*"([^"]+)"""")
                        .find(embedHtml)?.groupValues?.getOrNull(1)
                        ?.replace("\\/", "/")
                        ?.let { path -> if (path.startsWith("http")) path else "https://www.youtube.com$path" }
                }
                if (sts == null) {
                    sts = Regex(""""STS"\s*:\s*(\d+)""").find(embedHtml)?.groupValues?.getOrNull(1)?.toIntOrNull()
                }
                if (playerResponse == null) {
                    playerResponse = extractEmbeddedJsonObject(embedHtml, "ytInitialPlayerResponse")
                }
            }
        }

        if (!fullJsUrl.isNullOrBlank()) {
            cachedPlayerJsUrl = fullJsUrl
            cachedPlayerMetaAtMs = System.currentTimeMillis()
        }
        if (sts != null) {
            cachedPlayerSts = sts
            cachedPlayerMetaAtMs = System.currentTimeMillis()
        }
        return WatchPagePlayerMeta(
            sts = sts ?: cachedPlayerSts,
            playerJsUrl = fullJsUrl ?: cachedPlayerJsUrl,
            initialPlayerResponse = playerResponse
        )
    }

    private fun extractEmbeddedJsonObject(html: String, marker: String): JSONObject? {
        val idx = html.indexOf(marker)
        if (idx < 0) return null
        val braceStart = html.indexOf('{', idx)
        if (braceStart < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in braceStart until html.length) {
            val ch = html[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == '{') depth++
                else if (ch == '}') {
                    depth--
                    if (depth == 0) {
                        val rawJson = html.substring(braceStart, i + 1)
                        return runCatching { JSONObject(rawJson) }.getOrNull()
                    }
                }
            }
        }
        return null
    }

    private fun getOrLoadCipherOps(playerJsUrl: String?): List<YouTubeAuthHelper.CipherOp> {
        val url = playerJsUrl?.takeIf { it.startsWith("http") } ?: return emptyList()
        cipherOpsCache[url]?.let { return it }
        val js = httpGet(url, fast = false) ?: return emptyList()
        val ops = YouTubeAuthHelper.parseCipherOperations(js)
        if (ops.isNotEmpty()) {
            cipherOpsCache[url] = ops
        }
        return ops
    }

    private suspend fun resolveYouTubeStreamTrackResult(
        videoId: String,
        baseTrack: TrackEntity,
        excludeStrategy: YouTubeResolutionStrategy? = null,
        excludeStrategies: Set<YouTubeResolutionStrategy> = emptySet()
    ): Result<TrackEntity> {
        val stableId = baseTrack.stableId
        var lastError: Throwable? = null
        var lastHint: String? = null
        val phases = selfHealingEngine.rankedTopLevelPhases(excludeStrategy, excludeStrategies)
        val attemptedInnerTube = java.util.concurrent.atomic.AtomicBoolean(false)
        val attemptedMirrors = java.util.concurrent.atomic.AtomicBoolean(false)

        for (phase in phases) {
            val startedAt = System.currentTimeMillis()
            when (phase) {
                YouTubeResolutionStrategy.NEWPIPE_EXTRACTOR -> {
                    val newPipeRes = youTubeStreamRepository.extractBestAudioStream(videoId)
                    val extracted = newPipeRes.getOrNull()
                    if (extracted != null) {
                        val allUrls = (listOf(extracted.streamUrl) + extracted.backupStreamUrls)
                            .filter { it.startsWith("http", ignoreCase = true) && !isStreamUrlFailed(it) }
                            .distinct()
                        var verifiedPrimaryUrl: String? = null
                        var verifiedUa = extracted.userAgent
                        var verifiedIsHls = false
                        val verifiedBackups = mutableListOf<String>()

                        for (candidateUrl in allUrls) {
                            val candUa = YouTubeStreamRepository.inferUserAgentForExtractedStream(candidateUrl)
                            val isHls = candidateUrl.contains(".m3u8", ignoreCase = true) ||
                                (candidateUrl == extracted.streamUrl && extracted.mimeType.equals("application/x-mpegURL", ignoreCase = true))
                            val headers = mapOf("User-Agent" to candUa)
                            val probed = probePlayableStream(
                                url = candidateUrl,
                                userAgent = candUa,
                                extraHeaders = headers,
                                expectHls = isHls
                            )
                            if (probed != null && !isStreamUrlFailed(probed.finalUrl)) {
                                StreamHeadersRegistry.registerHeaders(url = probed.finalUrl, userAgent = candUa)
                                if (probed.finalUrl != candidateUrl) {
                                    StreamHeadersRegistry.registerHeaders(url = candidateUrl, userAgent = candUa)
                                }
                                if (verifiedPrimaryUrl == null) {
                                    verifiedPrimaryUrl = probed.finalUrl
                                    verifiedUa = candUa
                                    verifiedIsHls = probed.isHls
                                } else if (probed.finalUrl != verifiedPrimaryUrl) {
                                    verifiedBackups.add(probed.finalUrl)
                                }
                            } else {
                                markStreamUrlFailed(candidateUrl)
                            }
                        }

                        if (verifiedPrimaryUrl != null) {
                            if (verifiedBackups.isNotEmpty()) {
                                com.example.player.BackupStreamRegistry.registerBackupStreams(
                                    primaryUri = verifiedPrimaryUrl,
                                    backupUrls = verifiedBackups.distinct()
                                )
                            }
                            selfHealingEngine.recordSuccess(phase, System.currentTimeMillis() - startedAt, videoId)
                            return Result.success(
                                baseTrack.copy(
                                    uriString = verifiedPrimaryUrl,
                                    canonicalUri = stableId,
                                    formatLabel = extracted.formatLabel,
                                    mimeType = if (verifiedIsHls) "application/x-mpegURL" else extracted.mimeType,
                                    bitrateKbps = extracted.bitrateKbps,
                                    sampleRateHz = extracted.sampleRateHz
                                )
                            )
                        } else {
                            selfHealingEngine.recordFailure(phase, FailureDiagnosis.FORBIDDEN_403)
                        }
                    } else {
                        val err = newPipeRes.exceptionOrNull()
                        lastError = err
                        selfHealingEngine.recordFailure(phase, selfHealingEngine.diagnoseError(message = err?.message))
                    }
                }
                YouTubeResolutionStrategy.INNERTUBE_ANDROID_VR,
                YouTubeResolutionStrategy.INNERTUBE_IOS,
                YouTubeResolutionStrategy.INNERTUBE_WEB_EMBEDDED,
                YouTubeResolutionStrategy.INNERTUBE_TVHTML5,
                YouTubeResolutionStrategy.INNERTUBE_TV_EMBED,
                YouTubeResolutionStrategy.INNERTUBE_MWEB,
                YouTubeResolutionStrategy.INNERTUBE_CREATOR,
                YouTubeResolutionStrategy.INNERTUBE_WEB -> {
                    if (attemptedInnerTube.compareAndSet(false, true)) {
                        val (innerTubeFallback, playabilityHint, winStrategy) = resolveYouTubeViaInnerTube(
                            videoId = videoId,
                            excludeStrategy = excludeStrategy,
                            excludeStrategies = excludeStrategies
                        )
                        if (innerTubeFallback != null && winStrategy != null && !isStreamUrlFailed(innerTubeFallback.url)) {
                            val referer = if (innerTubeFallback.requiresWebHeaders) "https://www.youtube.com/" else null
                            val origin = if (innerTubeFallback.requiresWebHeaders) "https://www.youtube.com" else null
                            StreamHeadersRegistry.registerHeaders(
                                url = innerTubeFallback.url,
                                userAgent = innerTubeFallback.userAgent,
                                referer = referer,
                                origin = origin
                            )
                            val validBackups = innerTubeFallback.backupUrls.filter { !isStreamUrlFailed(it) && it != innerTubeFallback.url }
                            validBackups.forEach { bUrl ->
                                StreamHeadersRegistry.registerHeaders(
                                    url = bUrl,
                                    userAgent = innerTubeFallback.userAgent,
                                    referer = referer,
                                    origin = origin
                                )
                            }
                            if (validBackups.isNotEmpty()) {
                                com.example.player.BackupStreamRegistry.registerBackupStreams(
                                    primaryUri = innerTubeFallback.url,
                                    backupUrls = validBackups
                                )
                            }
                            selfHealingEngine.recordSuccess(winStrategy, System.currentTimeMillis() - startedAt, videoId)
                            return Result.success(
                                baseTrack.copy(
                                    uriString = innerTubeFallback.url,
                                    canonicalUri = stableId,
                                    formatLabel = innerTubeFallback.formatLabel,
                                    mimeType = innerTubeFallback.mimeType,
                                    bitrateKbps = innerTubeFallback.bitrateKbps,
                                    sampleRateHz = innerTubeFallback.sampleRateHz
                                )
                            )
                        } else if (!playabilityHint.isNullOrBlank()) {
                            lastHint = playabilityHint
                        }
                    }
                }
                YouTubeResolutionStrategy.WEBVIEW_EXTRACTOR -> {
                    val webViewExtracted = youTubeWebViewExtractor?.extractAudioStream(videoId)
                    if (webViewExtracted != null && !isStreamUrlFailed(webViewExtracted.streamUrl)) {
                        val ytCookies = youTubeWebViewExtractor?.getYouTubeCookies()
                        val extraHeaders = buildMap {
                            put("Referer", "https://m.youtube.com/")
                            put("Origin", "https://m.youtube.com")
                            if (!ytCookies.isNullOrBlank()) {
                                put("Cookie", ytCookies)
                            }
                        }
                        val probed = probePlayableStream(
                            url = webViewExtracted.streamUrl,
                            userAgent = webViewExtracted.userAgent,
                            extraHeaders = extraHeaders
                        )
                        if (probed != null && !isStreamUrlFailed(probed.finalUrl)) {
                            StreamHeadersRegistry.registerHeaders(
                                url = probed.finalUrl,
                                userAgent = webViewExtracted.userAgent,
                                referer = "https://m.youtube.com/",
                                origin = "https://m.youtube.com",
                                cookie = ytCookies
                            )
                            if (probed.finalUrl != webViewExtracted.streamUrl) {
                                StreamHeadersRegistry.registerHeaders(
                                    url = webViewExtracted.streamUrl,
                                    userAgent = webViewExtracted.userAgent,
                                    referer = "https://m.youtube.com/",
                                    origin = "https://m.youtube.com",
                                    cookie = ytCookies
                                )
                            }
                            selfHealingEngine.recordSuccess(phase, System.currentTimeMillis() - startedAt, videoId)
                            return Result.success(
                                baseTrack.copy(
                                    uriString = probed.finalUrl,
                                    canonicalUri = stableId,
                                    formatLabel = webViewExtracted.formatLabel,
                                    mimeType = if (probed.isHls) "application/x-mpegURL" else webViewExtracted.mimeType,
                                    bitrateKbps = webViewExtracted.bitrateKbps,
                                    sampleRateHz = webViewExtracted.sampleRateHz
                                )
                            )
                        } else {
                            markStreamUrlFailed(webViewExtracted.streamUrl)
                            selfHealingEngine.recordFailure(phase, FailureDiagnosis.FORBIDDEN_403)
                        }
                    } else if (youTubeWebViewExtractor?.isExtractionAvailable() == true) {
                        selfHealingEngine.recordFailure(phase, FailureDiagnosis.NETWORK_TIMEOUT)
                    }
                }
                YouTubeResolutionStrategy.MIRROR_PIPED,
                YouTubeResolutionStrategy.MIRROR_INVIDIOUS -> {
                    if (attemptedMirrors.compareAndSet(false, true)) {
                        val mirrorFallback = resolveYouTubeViaMirrors(videoId)
                        if (mirrorFallback != null && !isStreamUrlFailed(mirrorFallback.url)) {
                            StreamHeadersRegistry.registerHeaders(
                                url = mirrorFallback.url,
                                userAgent = mirrorFallback.userAgent
                            )
                            if (mirrorFallback.backupUrls.isNotEmpty()) {
                                com.example.player.BackupStreamRegistry.registerBackupStreams(
                                    primaryUri = mirrorFallback.url,
                                    backupUrls = mirrorFallback.backupUrls
                                )
                            }
                            selfHealingEngine.recordSuccess(phase, System.currentTimeMillis() - startedAt, videoId)
                            return Result.success(
                                baseTrack.copy(
                                    uriString = mirrorFallback.url,
                                    canonicalUri = stableId,
                                    formatLabel = mirrorFallback.formatLabel,
                                    mimeType = mirrorFallback.mimeType,
                                    bitrateKbps = mirrorFallback.bitrateKbps,
                                    sampleRateHz = mirrorFallback.sampleRateHz
                                )
                            )
                        } else {
                            selfHealingEngine.recordFailure(phase, FailureDiagnosis.UNAVAILABLE)
                        }
                    }
                }
                YouTubeResolutionStrategy.CROSS_PLATFORM_MATCH -> {
                    val crossPlatformMatch = resolveCrossPlatformAudioMatch(baseTrack)
                    if (crossPlatformMatch != null && !isStreamUrlFailed(crossPlatformMatch.uriString)) {
                        selfHealingEngine.recordSuccess(phase, System.currentTimeMillis() - startedAt, videoId)
                        return Result.success(crossPlatformMatch.copy(canonicalUri = stableId))
                    } else {
                        selfHealingEngine.recordFailure(phase, FailureDiagnosis.UNAVAILABLE)
                    }
                }
            }
        }

        val isBotGateHint = lastHint?.let { hint ->
            hint.contains("bot", ignoreCase = true) ||
                hint.contains("sign in", ignoreCase = true) ||
                hint.contains("confirm you", ignoreCase = true) ||
                hint.contains("login", ignoreCase = true)
        } == true

        val friendlyErr = when {
            isBotGateHint -> IllegalStateException(
                "YouTube temporarily requested verification on this network and no alternate audio mirror matched. Try another search result or platform."
            )
            !lastHint.isNullOrBlank() -> IllegalStateException(lastHint)
            else -> lastError ?: IllegalStateException("YouTube stream could not be recovered automatically right now. Try another track.")
        }
        return Result.failure(friendlyErr)
    }

    private suspend fun resolveCrossPlatformAudioMatch(baseTrack: TrackEntity): TrackEntity? = coroutineScope {
        val candidates = buildCleanSearchCandidates(baseTrack.title, baseTrack.artist)
        val queriesToTry = candidates
            .map { (artistPart, titlePart) ->
                listOf(artistPart, titlePart)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                    .trim()
            }
            .filter { it.isNotBlank() }
            .distinct()
            .take(2)
            .toMutableList()

        if (queriesToTry.isEmpty()) {
            val fallbackClean = cleanRawTrackTitle(baseTrack.title).trim()
            if (fallbackClean.isNotBlank()) queriesToTry.add(fallbackClean)
        }
        if (queriesToTry.isEmpty()) return@coroutineScope null

        suspend fun searchAndPickBestMatch(searchQuery: String): TrackEntity? {
            val bundles = listOf(
                async { withTimeoutOrNull(3800L) { runCatching { fetchSoundCloud(searchQuery) }.getOrNull() } },
                async { withTimeoutOrNull(3600L) { runCatching { fetchJioSaavn(searchQuery) }.getOrNull() } },
                async { withTimeoutOrNull(3600L) { runCatching { fetchAudius(searchQuery) }.getOrNull() } },
                async { withTimeoutOrNull(3400L) { runCatching { fetchHearthis(searchQuery) }.getOrNull() } },
                async { withTimeoutOrNull(3600L) { runCatching { fetchBandcamp(searchQuery) }.getOrNull() } },
                async { withTimeoutOrNull(3800L) { runCatching { fetchArchive(searchQuery) }.getOrNull() } }
            ).awaitAll().filterNotNull()

            val allPool = bundles.flatMap { it.tracks }
            if (allPool.isEmpty()) return null

            val ranked = allPool
                .filter { candidate ->
                    candidate.uriString != baseTrack.uriString &&
                        candidate.stableId != baseTrack.stableId &&
                        !isStreamUrlFailed(candidate.uriString)
                }
                .mapNotNull { candidate ->
                    val score = scoreCrossPlatformMatch(baseTrack, candidate)
                    if (score > 0.0) candidate to score else null
                }
                .sortedByDescending { it.second }
                .take(8)

            var chosenMatch: TrackEntity? = null
            val verifiedBackups = mutableListOf<String>()

            for ((candidate, _) in ranked) {
                var resolvedHls = false
                val playableUri = when {
                    candidate.uriString.startsWith("enbees://soundcloud/") -> {
                        val scId = candidate.uriString.removePrefix("enbees://soundcloud/")
                        val scRes = resolveSoundCloudStreamUrl(scId)
                        if (scRes != null) {
                            resolvedHls = scRes.isHls
                            scRes.url
                        } else null
                    }
                    candidate.uriString.startsWith("http", ignoreCase = true) -> candidate.uriString
                    else -> null
                } ?: continue

                if (isStreamUrlFailed(playableUri) || playableUri == baseTrack.uriString) continue

                val probed = probePlayableStream(
                    url = playableUri,
                    userAgent = PLAYBACK_HTTP_USER_AGENT,
                    extraHeaders = buildHeadersForDirectUrl(playableUri),
                    expectHls = resolvedHls || candidate.mimeType.equals("application/x-mpegURL", ignoreCase = true)
                )
                if (probed == null || isStreamUrlFailed(probed.finalUrl)) {
                    markStreamUrlFailed(playableUri)
                    continue
                }

                registerHeadersForDirectUrl(probed.finalUrl, PLAYBACK_HTTP_USER_AGENT)
                if (probed.finalUrl != playableUri) {
                    registerHeadersForDirectUrl(playableUri, PLAYBACK_HTTP_USER_AGENT)
                }

                if (chosenMatch == null) {
                    val isHls = probed.isHls || resolvedHls
                    chosenMatch = baseTrack.copy(
                        uriString = probed.finalUrl,
                        filePath = candidate.filePath.takeIf { it.startsWith("http") } ?: baseTrack.filePath,
                        formatLabel = candidate.formatLabel,
                        mimeType = if (isHls) "application/x-mpegURL" else candidate.mimeType,
                        bitrateKbps = candidate.bitrateKbps,
                        sampleRateHz = candidate.sampleRateHz,
                        bitDepth = candidate.bitDepth,
                        isLossless = candidate.isLossless,
                        isHiRes = candidate.isHiRes
                    )
                } else if (probed.finalUrl != chosenMatch.uriString) {
                    verifiedBackups.add(probed.finalUrl)
                    if (verifiedBackups.size >= 2) break
                }
            }
            if (chosenMatch != null && verifiedBackups.isNotEmpty()) {
                com.example.player.BackupStreamRegistry.registerBackupStreams(
                    primaryUri = chosenMatch.uriString,
                    backupUrls = verifiedBackups.distinct()
                )
            }
            return chosenMatch
        }

        for (query in queriesToTry) {
            searchAndPickBestMatch(query)?.let { return@coroutineScope it }
        }

        // Last-resort query using iTunes official studio title/artist normalization
        val enriched = withTimeoutOrNull(2500L) { enrichOnlineTrackMetadata(baseTrack) }
        if (enriched != null) {
            val enrichedQuery = listOfNotNull(enriched.officialArtist, enriched.officialTitle)
                .filter { it.isNotBlank() }
                .joinToString(" ")
                .trim()
            if (enrichedQuery.isNotBlank() && queriesToTry.none { it.equals(enrichedQuery, ignoreCase = true) }) {
                searchAndPickBestMatch(enrichedQuery)?.let { return@coroutineScope it }
            }
        }
        null
    }

    internal fun scoreCrossPlatformMatch(reference: TrackEntity, candidate: TrackEntity): Double {
        val refLower = reference.title.lowercase()
        val candLower = candidate.title.lowercase()
        val rejectTags = listOf("remix", "breakbeat", "slowed", "reverb", "sped up", "karaoke", "instrumental")
        for (tag in rejectTags) {
            if (!refLower.contains(tag) && candLower.contains(tag)) {
                return -1.0
            }
        }
        val isCoverMismatch = !refLower.contains("cover") && candLower.contains("cover")

        val candCleanTitle = cleanRawTrackTitle(candidate.title).ifBlank { candidate.title }
        val candTitleTokens = tokenizeForMatch(candCleanTitle)
        if (candTitleTokens.isEmpty()) return -1.0

        val parsedRef = buildCleanSearchCandidates(reference.title, reference.artist).firstOrNull()
        val refCleanTitle = cleanRawTrackTitle(reference.title).ifBlank { reference.title }
        val refTitleCandidates = listOfNotNull(
            refCleanTitle.takeIf { it.isNotBlank() },
            parsedRef?.second?.takeIf { it.isNotBlank() }
        ).distinct()
        if (refTitleCandidates.isEmpty()) return -1.0

        val titleOverlap = refTitleCandidates.maxOf { refTitleVariant ->
            val refTokens = tokenizeForMatch(refTitleVariant)
            if (refTokens.isEmpty()) 0.0 else tokenOverlapScore(refTokens, candTitleTokens)
        }
        if (titleOverlap < 0.55) return -1.0

        val refArtistCandidates = listOfNotNull(
            cleanRawArtist(reference.artist).takeIf { it.isNotBlank() },
            parsedRef?.first?.takeIf { it.isNotBlank() }
        ).distinct()
        val candCombined = tokenizeForMatch("${candidate.artist} ${candidate.title}")
        val artistOverlap = if (refArtistCandidates.isNotEmpty()) {
            refArtistCandidates.maxOf { refArtistVariant ->
                val refArtistTokens = tokenizeForMatch(refArtistVariant)
                if (refArtistTokens.isEmpty()) 0.5 else tokenOverlapScore(refArtistTokens, candCombined)
            }
        } else 0.5
        if (refArtistCandidates.isNotEmpty() && artistOverlap < 0.34) return -1.0

        if (reference.durationMs > 0L && candidate.durationMs > 0L) {
            if (reference.durationMs < 480_000L && candidate.durationMs > 720_000L) return -1.0
            val diffSec = abs(reference.durationMs - candidate.durationMs) / 1000.0
            if (diffSec > 90.0) return -1.0
        }

        val durationBonus = if (reference.durationMs > 0L && candidate.durationMs > 0L) {
            val diffSec = abs(reference.durationMs - candidate.durationMs) / 1000.0
            when {
                diffSec <= 15.0 -> 0.45
                diffSec <= 35.0 -> 0.20
                else -> -0.15
            }
        } else 0.0

        val qualityBonus = when {
            candidate.isHiRes -> 0.35
            candidate.isLossless -> 0.25
            candidate.bitrateKbps >= 256 -> 0.15
            else -> 0.05
        }
        val coverPenalty = if (isCoverMismatch) -0.45 else 0.0

        return (titleOverlap * 2.2) + (artistOverlap * 1.4) + durationBonus + qualityBonus + coverPenalty
    }

    private data class ResolvedStreamInfo(
        val url: String,
        val userAgent: String,
        val formatLabel: String,
        val mimeType: String,
        val bitrateKbps: Int,
        val sampleRateHz: Int,
        val requiresWebHeaders: Boolean = false,
        val backupUrls: List<String> = emptyList()
    )

    private fun resolveYouTubeViaInnerTube(
        videoId: String,
        excludeStrategy: YouTubeResolutionStrategy? = null,
        excludeStrategies: Set<YouTubeResolutionStrategy> = emptySet()
    ): Triple<ResolvedStreamInfo?, String?, YouTubeResolutionStrategy?> {
        val visitorData = getOrFetchYouTubeVisitorData()
        val now = System.currentTimeMillis()
        val watchMetaLazy = lazy {
            if (cachedPlayerSts == null || now - cachedPlayerMetaAtMs > 20 * 60_000L) {
                fetchWatchPagePlayerMeta(videoId, null)
            } else {
                WatchPagePlayerMeta(cachedPlayerSts, cachedPlayerJsUrl, null)
            }
        }

        val desktopUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"
        var lastReason: String? = null

        val profileByStrategy = mapOf(
            YouTubeResolutionStrategy.INNERTUBE_ANDROID_VR to InnerTubePlayerProfile(
                clientName = "ANDROID_VR",
                clientVersion = "1.71.26",
                clientIdHeader = "28",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.71.26 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                osName = "Android",
                osVersion = "12L",
                isWebClient = false,
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                deviceMake = "Oculus",
                deviceModel = "Quest 3",
                androidSdkVersion = 32
            ),
            YouTubeResolutionStrategy.INNERTUBE_IOS to InnerTubePlayerProfile(
                clientName = "IOS",
                clientVersion = "20.10.4",
                clientIdHeader = "5",
                userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
                osName = "iOS",
                osVersion = "18.3.2.22D82",
                isWebClient = false,
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                deviceMake = "Apple",
                deviceModel = "iPhone16,2"
            ),
            YouTubeResolutionStrategy.INNERTUBE_WEB_EMBEDDED to InnerTubePlayerProfile(
                clientName = "WEB_EMBEDDED_PLAYER",
                clientVersion = "1.20250401.01.00",
                clientIdHeader = "56",
                userAgent = desktopUa,
                osName = "Windows",
                osVersion = "10.0",
                isWebClient = true,
                endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
                embedUrl = "https://www.youtube.com/"
            ),
            YouTubeResolutionStrategy.INNERTUBE_TVHTML5 to InnerTubePlayerProfile(
                clientName = "TVHTML5",
                clientVersion = "7.20250401.13.00",
                clientIdHeader = "7",
                userAgent = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version",
                osName = "Linux",
                osVersion = "5.15",
                isWebClient = true,
                endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
            ),
            YouTubeResolutionStrategy.INNERTUBE_TV_EMBED to InnerTubePlayerProfile(
                clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                clientVersion = "2.0",
                clientIdHeader = "85",
                userAgent = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version",
                osName = "Linux",
                osVersion = "5.15",
                isWebClient = true,
                endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
                embedUrl = "https://www.youtube.com/"
            ),
            YouTubeResolutionStrategy.INNERTUBE_MWEB to InnerTubePlayerProfile(
                clientName = "MWEB",
                clientVersion = "2.20250401.01.00",
                clientIdHeader = "2",
                userAgent = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Mobile Safari/537.36",
                osName = "Android",
                osVersion = "14",
                isWebClient = true,
                endpointUrl = "https://m.youtube.com/youtubei/v1/player?prettyPrint=false"
            ),
            YouTubeResolutionStrategy.INNERTUBE_CREATOR to InnerTubePlayerProfile(
                clientName = "ANDROID_CREATOR",
                clientVersion = "24.47.100",
                clientIdHeader = "14",
                userAgent = "com.google.android.apps.youtube.creator/24.47.100 (Linux; U; Android 14; en_US; Pixel 8) gzip",
                osName = "Android",
                osVersion = "14",
                isWebClient = false,
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                deviceMake = "Google",
                deviceModel = "Pixel 8",
                androidSdkVersion = 34
            ),
            YouTubeResolutionStrategy.INNERTUBE_WEB to InnerTubePlayerProfile(
                clientName = "WEB_REMIX",
                clientVersion = "1.20250401.01.00",
                clientIdHeader = "67",
                userAgent = desktopUa,
                osName = "Windows",
                osVersion = "10.0",
                isWebClient = true,
                endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
            )
        )

        val orderedStrategies = selfHealingEngine.rankedInnerTubeClientNames(excludeStrategy, excludeStrategies)
        val cipherOpsLazy = lazy { getOrLoadCipherOps(watchMetaLazy.value.playerJsUrl) }

        for (strategy in orderedStrategies) {
            val profile = profileByStrategy[strategy] ?: continue
            val candidates = runCatching {
                val clientJson = JSONObject().apply {
                    put("clientName", profile.clientName)
                    put("clientVersion", profile.clientVersion)
                    put("osName", profile.osName)
                    put("osVersion", profile.osVersion)
                    put("hl", "en")
                    put("gl", "US")
                    profile.deviceMake?.let { put("deviceMake", it) }
                    profile.deviceModel?.let { put("deviceModel", it) }
                    profile.androidSdkVersion?.let { put("androidSdkVersion", it) }
                    if (!visitorData.isNullOrBlank()) {
                        put("visitorData", visitorData)
                    }
                }
                val contextJson = JSONObject().apply {
                    put("client", clientJson)
                    if (profile.embedUrl != null) {
                        put("thirdParty", JSONObject().apply {
                            put("embedUrl", profile.embedUrl)
                        })
                    }
                }
                val payload = JSONObject().apply {
                    put("videoId", videoId)
                    put("contentCheckOk", true)
                    put("racyCheckOk", true)
                    put("context", contextJson)
                    if (profile.isWebClient) {
                        watchMetaLazy.value.sts?.let { sts ->
                            put("playbackContext", JSONObject().apply {
                                put("contentPlaybackContext", JSONObject().apply {
                                    put("html5Preference", "HTML5_PREF_WANTS")
                                    put("signatureTimestamp", sts)
                                })
                            })
                        }
                    }
                }

                val headers = buildMap {
                    put("User-Agent", profile.userAgent)
                    put("X-YouTube-Client-Name", profile.clientIdHeader)
                    put("X-YouTube-Client-Version", profile.clientVersion)
                    if (!visitorData.isNullOrBlank()) {
                        put("X-Goog-Visitor-Id", visitorData)
                    }
                    if (profile.isWebClient) {
                        put("Origin", "https://www.youtube.com")
                        put("Referer", "https://www.youtube.com/")
                        put("X-Origin", "https://www.youtube.com")
                    }
                }

                val resp = httpPostJson(
                    url = profile.endpointUrl,
                    jsonBody = payload.toString(),
                    headers = headers
                ) ?: return@runCatching emptyList()

                val playerJson = JSONObject(resp)
                extractPlayabilityReason(playerJson)?.let { lastReason = it }
                extractAllDirectStreamInfos(
                    playerJson = playerJson,
                    userAgent = profile.userAgent,
                    requiresWebHeaders = profile.isWebClient,
                    cipherOpsProvider = { cipherOpsLazy.value }
                )
            }.getOrDefault(emptyList())

            val verifiedList = mutableListOf<ResolvedStreamInfo>()
            for (cand in candidates.take(4)) {
                if (isStreamUrlFailed(cand.url)) continue
                val verified = verifyPlayableStream(cand, null)
                if (verified != null) {
                    verifiedList.add(verified)
                    if (verifiedList.size >= 3) break
                } else {
                    markStreamUrlFailed(cand.url)
                }
            }
            if (verifiedList.isNotEmpty()) {
                val primary = verifiedList.first()
                val backups = verifiedList.drop(1).map { it.url }.distinct()
                return Triple(primary.copy(backupUrls = backups), null, strategy)
            } else {
                val diag = if (candidates.isNotEmpty()) FailureDiagnosis.FORBIDDEN_403
                else selfHealingEngine.diagnoseError(message = lastReason)
                selfHealingEngine.recordFailure(strategy, diag)
            }
        }
        // Final check on watch/embed initialPlayerResponse if InnerTube API calls were gated
        val embeddedPlayerJson = runCatching { watchMetaLazy.value.initialPlayerResponse }.getOrNull()
        if (embeddedPlayerJson != null) {
            val directInfos = runCatching {
                extractAllDirectStreamInfos(
                    playerJson = embeddedPlayerJson,
                    userAgent = desktopUa,
                    requiresWebHeaders = true,
                    cipherOpsProvider = { cipherOpsLazy.value }
                )
            }.getOrDefault(emptyList())
            val verifiedList = mutableListOf<ResolvedStreamInfo>()
            for (cand in directInfos.take(3)) {
                if (isStreamUrlFailed(cand.url)) continue
                val verified = verifyPlayableStream(cand, null)
                if (verified != null) {
                    verifiedList.add(verified)
                } else {
                    markStreamUrlFailed(cand.url)
                }
            }
            if (verifiedList.isNotEmpty()) {
                val primary = verifiedList.first()
                val backups = verifiedList.drop(1).map { it.url }.distinct()
                return Triple(primary.copy(backupUrls = backups), null, YouTubeResolutionStrategy.INNERTUBE_WEB)
            }
        }
        return Triple(null, lastReason, null)
    }

    private fun extractPlayabilityReason(playerJson: JSONObject): String? {
        val statusObj = playerJson.optJSONObject("playabilityStatus") ?: return null
        val status = statusObj.optString("status").trim()
        if (status.equals("OK", ignoreCase = true)) return null
        val reason = statusObj.optString("reason").trim()
            .ifBlank {
                statusObj.optJSONObject("errorScreen")
                    ?.optJSONObject("playerErrorMessageRenderer")
                    ?.optJSONObject("reason")
                    ?.let { extractInnerTubeText(it) }
                    .orEmpty()
            }
        return when {
            reason.isNotBlank() -> reason
            status.isNotBlank() -> status
            else -> null
        }
    }

    private fun verifyPlayableStream(info: ResolvedStreamInfo, activeCookies: String?): ResolvedStreamInfo? {
        if (isStreamUrlFailed(info.url)) return null
        val expectHls = info.mimeType.equals("application/x-mpegURL", ignoreCase = true) ||
            info.url.contains(".m3u8", ignoreCase = true)
        val headers = buildMap {
            put("User-Agent", info.userAgent)
            if (info.requiresWebHeaders) {
                put("Referer", "https://www.youtube.com/")
                put("Origin", "https://www.youtube.com")
                if (!activeCookies.isNullOrBlank()) {
                    put("Cookie", activeCookies)
                }
            }
        }
        val probed = probePlayableStream(info.url, info.userAgent, headers, expectHls = expectHls) ?: return null
        return info.copy(
            url = probed.finalUrl,
            mimeType = if (probed.isHls) "application/x-mpegURL" else info.mimeType
        )
    }

    private suspend fun resolveYouTubeViaMirrors(videoId: String): ResolvedStreamInfo? {
        val producers = buildList<suspend () -> ResolvedStreamInfo?> {
            val orderedPiped = buildList {
                preferredPipedBase?.let { add(it) }
                pipedInstances.filterNot { it == preferredPipedBase }.forEach { add(it) }
            }
            orderedPiped.forEach { base ->
                add {
                    val info = resolveYouTubeFromPipedMirror(base, videoId)
                    if (info != null && !isStreamUrlFailed(info.url)) {
                        val isHls = info.mimeType.equals("application/x-mpegURL", ignoreCase = true) ||
                            info.url.contains(".m3u8", ignoreCase = true)
                        val probed = probePlayableStream(info.url, info.userAgent, expectHls = isHls)
                        if (probed != null) {
                            preferredPipedBase = base
                            info.copy(
                                url = probed.finalUrl,
                                mimeType = if (probed.isHls) "application/x-mpegURL" else info.mimeType
                            )
                        } else {
                            markStreamUrlFailed(info.url)
                            null
                        }
                    } else null
                }
            }
            val orderedInvidious = buildList {
                preferredInvidiousBase?.let { add(it) }
                invidiousInstances.filterNot { it == preferredInvidiousBase }.forEach { add(it) }
            }
            orderedInvidious.forEach { base ->
                add {
                    val info = resolveYouTubeFromInvidiousMirror(base, videoId)
                    if (info != null && !isStreamUrlFailed(info.url)) {
                        val probed = probePlayableStream(info.url, info.userAgent)
                        if (probed != null) {
                            preferredInvidiousBase = base
                            info.copy(
                                url = probed.finalUrl,
                                mimeType = if (probed.isHls) "application/x-mpegURL" else info.mimeType
                            )
                        } else {
                            markStreamUrlFailed(info.url)
                            null
                        }
                    } else null
                }
                add {
                    val proxyUrl = "$base/latest_version?id=$videoId&itag=140&local=true"
                    if (!isStreamUrlFailed(proxyUrl)) {
                        val probed = probePlayableStream(proxyUrl, PLAYBACK_HTTP_USER_AGENT)
                        if (probed != null) {
                            preferredInvidiousBase = base
                            ResolvedStreamInfo(
                                url = probed.finalUrl,
                                userAgent = PLAYBACK_HTTP_USER_AGENT,
                                formatLabel = "AAC",
                                mimeType = if (probed.isHls) "application/x-mpegURL" else "audio/mp4",
                                bitrateKbps = 128,
                                sampleRateHz = 44100
                            )
                        } else {
                            markStreamUrlFailed(proxyUrl)
                            null
                        }
                    } else null
                }
            }
        }
        return raceFirstNonNull(timeoutMs = 5200L, producers = producers)
    }

    private fun extractAllDirectStreamInfos(
        playerJson: JSONObject,
        userAgent: String,
        requiresWebHeaders: Boolean = false,
        cipherOpsProvider: () -> List<YouTubeAuthHelper.CipherOp> = { emptyList() }
    ): List<ResolvedStreamInfo> {
        val streamingData = playerJson.optJSONObject("streamingData") ?: return emptyList()
        val scored = mutableListOf<Pair<Int, ResolvedStreamInfo>>()
        val adaptive = streamingData.optJSONArray("adaptiveFormats")
        if (adaptive != null) {
            for (i in 0 until adaptive.length()) {
                val f = adaptive.optJSONObject(i) ?: continue
                val mime = f.optString("mimeType").lowercase()
                if (!mime.startsWith("audio/")) continue
                val resolvedUrl = extractPlayableFormatUrl(f, cipherOpsProvider) ?: continue
                if (!isDirectPlayableHttpUrl(resolvedUrl)) continue
                val rawBitrate = f.optInt("bitrate", 128_000)
                val kbps = (rawBitrate / 1000).coerceIn(48, 512)
                val isOpus = mime.contains("opus") || mime.contains("webm")
                val codecBonus = if (mime.contains("mp4") || mime.contains("m4a")) 50_000 else 0
                val score = rawBitrate + codecBonus
                scored.add(
                    score to ResolvedStreamInfo(
                        url = resolvedUrl,
                        userAgent = userAgent,
                        formatLabel = if (isOpus) "OPUS" else "AAC",
                        mimeType = if (isOpus) "audio/webm" else "audio/mp4",
                        bitrateKbps = kbps,
                        sampleRateHz = f.optString("audioSampleRate").toIntOrNull() ?: 48000,
                        requiresWebHeaders = requiresWebHeaders
                    )
                )
            }
        }

        val sortedAdaptive = scored.sortedByDescending { it.first }.map { it.second }.toMutableList()

        // Ensure alternate codec (.m4a vs .opus) is prioritized right after primary for ExoPlayer fallback
        val ordered = if (sortedAdaptive.size >= 2) {
            val first = sortedAdaptive.first()
            val altCodec = sortedAdaptive.firstOrNull { it.formatLabel != first.formatLabel }
            buildList {
                add(first)
                if (altCodec != null) add(altCodec)
                sortedAdaptive.filterTo(this) { it.url != first.url && it.url != altCodec?.url }
            }
        } else {
            sortedAdaptive
        }.toMutableList()

        val formats = streamingData.optJSONArray("formats")
        if (formats != null) {
            for (i in 0 until formats.length()) {
                val f = formats.optJSONObject(i) ?: continue
                val resolvedUrl = extractPlayableFormatUrl(f, cipherOpsProvider) ?: continue
                if (!isDirectPlayableHttpUrl(resolvedUrl)) continue
                ordered.add(
                    ResolvedStreamInfo(
                        url = resolvedUrl,
                        userAgent = userAgent,
                        formatLabel = "AAC",
                        mimeType = "audio/mp4",
                        bitrateKbps = 96,
                        sampleRateHz = 44100,
                        requiresWebHeaders = requiresWebHeaders
                    )
                )
                break
            }
        }

        val hlsManifest = streamingData.optString("hlsManifestUrl").trim()
        if (hlsManifest.startsWith("http", ignoreCase = true)) {
            ordered.add(
                ResolvedStreamInfo(
                    url = hlsManifest,
                    userAgent = userAgent,
                    formatLabel = "AAC",
                    mimeType = "application/x-mpegURL",
                    bitrateKbps = 128,
                    sampleRateHz = 44100,
                    requiresWebHeaders = requiresWebHeaders
                )
            )
        }
        return ordered.distinctBy { it.url }
    }

    private fun extractPlayableFormatUrl(
        formatObj: JSONObject,
        cipherOpsProvider: () -> List<YouTubeAuthHelper.CipherOp>
    ): String? {
        val directUrl = formatObj.optString("url").trim()
        if (directUrl.startsWith("http", ignoreCase = true)) return directUrl
        val rawCipher = formatObj.optString("signatureCipher").trim()
            .ifBlank { formatObj.optString("cipher").trim() }
        if (rawCipher.isBlank()) return null

        val params = YouTubeAuthHelper.parseFormEncodedParams(rawCipher)
        val baseUrl = params["url"]?.takeIf { it.startsWith("http", ignoreCase = true) } ?: return null
        val rawSig = params["s"] ?: return null
        val sp = params["sp"]?.takeIf { it.isNotBlank() } ?: "sig"
        val ops = cipherOpsProvider()
        if (ops.isEmpty()) return null
        val decipheredSig = YouTubeAuthHelper.applyCipherOperations(rawSig, ops)
        val sep = if (baseUrl.contains("?")) "&" else "?"
        return "$baseUrl$sep$sp=${encode(decipheredSig)}"
    }

    private fun resolveYouTubeFromPipedMirror(base: String, videoId: String): ResolvedStreamInfo? = runCatching {
        val body = httpGet("$base/streams/$videoId") ?: return@runCatching null
        val json = JSONObject(body)
        val audioStreams = json.optJSONArray("audioStreams") ?: return@runCatching null
        var best: ResolvedStreamInfo? = null
        var bestScore = -1
        for (i in 0 until audioStreams.length()) {
            val s = audioStreams.optJSONObject(i) ?: continue
            val streamUrl = s.optString("url").trim()
            if (!isDirectPlayableHttpUrl(streamUrl)) continue
            val mime = s.optString("mimeType").lowercase()
            val rawBitrate = s.optInt("bitrate", 128_000)
            val kbps = if (rawBitrate > 1000) (rawBitrate / 1000).coerceIn(48, 512) else rawBitrate.coerceIn(48, 512)
            val isOpus = mime.contains("opus") || mime.contains("webm")
            val score = rawBitrate + if (mime.contains("mp4") || mime.contains("m4a")) 50_000 else 0
            if (score > bestScore) {
                bestScore = score
                best = ResolvedStreamInfo(
                    url = streamUrl,
                    userAgent = PLAYBACK_HTTP_USER_AGENT,
                    formatLabel = if (isOpus) "OPUS" else "AAC",
                    mimeType = if (isOpus) "audio/webm" else "audio/mp4",
                    bitrateKbps = kbps,
                    sampleRateHz = 48000
                )
            }
        }
        if (best != null) return@runCatching best
        val hls = json.optString("hls").trim()
        if (hls.startsWith("http", ignoreCase = true)) {
            return@runCatching ResolvedStreamInfo(
                url = hls,
                userAgent = PLAYBACK_HTTP_USER_AGENT,
                formatLabel = "AAC",
                mimeType = "application/x-mpegURL",
                bitrateKbps = 128,
                sampleRateHz = 44100
            )
        }
        null
    }.getOrNull()

    private fun resolveYouTubeFromInvidiousMirror(base: String, videoId: String): ResolvedStreamInfo? = runCatching {
        val body = httpGet("$base/api/v1/videos/$videoId?local=true", fast = true)
            ?: httpGet("$base/api/v1/videos/$videoId", fast = true)
            ?: return@runCatching null
        val json = JSONObject(body)
        val formats = json.optJSONArray("adaptiveFormats")
        var best: ResolvedStreamInfo? = null
        var bestBitrate = -1
        if (formats != null) {
            for (i in 0 until formats.length()) {
                val f = formats.optJSONObject(i) ?: continue
                val type = f.optString("type").lowercase()
                if (!type.startsWith("audio/")) continue
                val rawUrl = f.optString("url").trim()
                val streamUrl = if (rawUrl.startsWith("/")) "$base$rawUrl" else rawUrl
                if (!isDirectPlayableHttpUrl(streamUrl)) continue
                val rawBitrate = f.optString("bitrate").toIntOrNull() ?: 128_000
                val kbps = if (rawBitrate > 1000) (rawBitrate / 1000).coerceIn(48, 512) else rawBitrate.coerceIn(48, 512)
                val isOpus = type.contains("opus") || type.contains("webm")
                if (rawBitrate > bestBitrate) {
                    bestBitrate = rawBitrate
                    best = ResolvedStreamInfo(
                        url = streamUrl,
                        userAgent = PLAYBACK_HTTP_USER_AGENT,
                        formatLabel = if (isOpus) "OPUS" else "AAC",
                        mimeType = if (isOpus) "audio/webm" else "audio/mp4",
                        bitrateKbps = kbps,
                        sampleRateHz = 48000
                    )
                }
            }
        }
        if (best != null) return@runCatching best

        val formatStreams = json.optJSONArray("formatStreams")
        if (formatStreams != null) {
            for (i in 0 until formatStreams.length()) {
                val f = formatStreams.optJSONObject(i) ?: continue
                val type = f.optString("type").lowercase()
                if (!type.contains("mp4")) continue
                val rawUrl = f.optString("url").trim()
                val streamUrl = if (rawUrl.startsWith("/")) "$base$rawUrl" else rawUrl
                if (!isDirectPlayableHttpUrl(streamUrl)) continue
                return@runCatching ResolvedStreamInfo(
                    url = streamUrl,
                    userAgent = PLAYBACK_HTTP_USER_AGENT,
                    formatLabel = "AAC",
                    mimeType = "audio/mp4",
                    bitrateKbps = 128,
                    sampleRateHz = 44100
                )
            }
        }

        val hlsUrl = json.optString("hlsUrl").trim().let { if (it.startsWith("/")) "$base$it" else it }
        if (hlsUrl.startsWith("http", ignoreCase = true)) {
            return@runCatching ResolvedStreamInfo(
                url = hlsUrl,
                userAgent = PLAYBACK_HTTP_USER_AGENT,
                formatLabel = "AAC",
                mimeType = "application/x-mpegURL",
                bitrateKbps = 128,
                sampleRateHz = 44100
            )
        }
        null
    }.getOrNull()

    private suspend fun loadYouTubePlaylistTracks(playlistId: String): List<TrackEntity> {
        val newPipeTracks = withTimeoutOrNull(4200L) {
            youTubeStreamRepository.loadPlaylistTracks(playlistId, limit = 15).getOrNull()
        }
        if (!newPipeTracks.isNullOrEmpty()) return newPipeTracks

        val producers = buildList<suspend () -> List<TrackEntity>?> {
            pipedInstances.forEach { base ->
                add {
                    val tracks = runCatching {
                        val body = httpGet("$base/playlists/$playlistId", fast = true) ?: return@runCatching emptyList()
                        val arr = JSONObject(body).optJSONArray("relatedStreams") ?: return@runCatching emptyList()
                        buildList<TrackEntity> {
                            for (i in 0 until arr.length().coerceAtMost(12)) {
                                val obj = arr.optJSONObject(i) ?: continue
                                parsePipedStreamItem(obj)?.let { add(it) }
                            }
                        }
                    }.getOrNull()
                    tracks?.takeIf { it.isNotEmpty() }
                }
            }
        }
        return raceFirstNonNull(timeoutMs = 3200L, producers = producers).orEmpty()
    }

    private fun isDirectPlayableHttpUrl(url: String): Boolean {
        if (!url.startsWith("http", ignoreCase = true)) return false
        val lower = url.lowercase()
        return !lower.contains(".m3u8") && !lower.contains("/manifest/hls")
    }

    private fun probePlayableStream(
        url: String,
        userAgent: String,
        extraHeaders: Map<String, String> = emptyMap(),
        expectHls: Boolean = false
    ): StreamProbeResult? {
        if (isStreamUrlFailed(url)) return null

        fun executeProbe(useRangeHeader: Boolean): Pair<Int, StreamProbeResult?> {
            return runCatching {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .apply {
                        if (useRangeHeader) {
                            header("Range", "bytes=0-511")
                        }
                    }
                    .get()
                extraHeaders.forEach { (k, v) ->
                    if (!k.equals("User-Agent", ignoreCase = true)) {
                        reqBuilder.header(k, v)
                    }
                }
                fastClient.newCall(reqBuilder.build()).execute().use { resp ->
                    val contentType = resp.header("Content-Type").orEmpty()
                    val bodyStream = resp.body?.byteStream() ?: return@runCatching resp.code to null
                    val buffer = ByteArray(128)
                    var readTotal = 0
                    while (readTotal < buffer.size) {
                        val n = bodyStream.read(buffer, readTotal, buffer.size - readTotal)
                        if (n <= 0) break
                        readTotal += n
                    }
                    val eval = evaluateStreamResponse(
                        code = resp.code,
                        contentType = contentType,
                        prefixBytes = buffer,
                        length = readTotal,
                        expectHls = expectHls
                    ) ?: return@runCatching resp.code to null
                    resp.code to StreamProbeResult(
                        finalUrl = resp.request.url.toString(),
                        contentType = contentType,
                        isHls = eval
                    )
                }
            }.getOrDefault(0 to null)
        }

        // First probe using an un-ranged GET (identical to ExoPlayer OkHttpDataSource.open)
        // so servers returning 403 on full-stream requests are caught before ExoPlayer sees them.
        val (firstCode, firstResult) = executeProbe(useRangeHeader = false)
        if (firstResult != null) return firstResult
        // Only fall back to a Range probe if the server rejected un-ranged GET with 416/400 (never on 403/401/404)
        if (firstCode == 416 || firstCode == 400) {
            val (_, rangedResult) = executeProbe(useRangeHeader = true)
            if (rangedResult != null) return rangedResult
        }
        return null
    }

    private fun httpGetWithHeaders(url: String, headers: Map<String, String>): String? {
        val reqBuilder = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        return runCatching {
            fastClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }

    // =========================================================================
    // HELPERS, CRYPTO & AUDIO-SPEC RANKING
    // =========================================================================

    private fun buildOnlineTrack(
        uriString: String,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        artworkUrl: String,
        platform: OnlinePlatform,
        mimeType: String,
        formatLabel: String,
        sampleRateHz: Int = 44100,
        bitDepth: Int = 16,
        bitrateKbps: Int,
        isLossless: Boolean = false,
        isHiRes: Boolean = false,
        fileSizeBytes: Long = 0L
    ): TrackEntity = TrackEntity(
        uriString = uriString,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        folderName = "$ONLINE_PLATFORM_PREFIX${platform.name}",
        filePath = artworkUrl,
        mimeType = mimeType,
        formatLabel = formatLabel,
        sampleRateHz = sampleRateHz,
        bitDepth = bitDepth,
        bitrateKbps = bitrateKbps,
        channels = 2,
        fileSizeBytes = fileSizeBytes,
        isLossless = isLossless,
        isHiRes = isHiRes
    )

    private fun <T> interleaveLists(lists: List<List<T>>): List<T> {
        val result = mutableListOf<T>()
        val maxSize = lists.maxOfOrNull { it.size } ?: 0
        for (idx in 0 until maxSize) {
            for (list in lists) {
                if (idx < list.size) {
                    result.add(list[idx])
                }
            }
        }
        return result
    }

    private fun parseDurationMs(raw: Any?): Long {
        val text = raw?.toString()?.trim().orEmpty()
        if (text.isBlank() || text.equals("null", ignoreCase = true)) return 0L
        text.toDoubleOrNull()?.let { sec ->
            return (sec.coerceAtLeast(0.0) * 1000.0).toLong()
        }
        val parts = text.split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            2 -> ((parts[0] * 60L) + parts[1]) * 1000L
            3 -> ((parts[0] * 3600L) + (parts[1] * 60L) + parts[2]) * 1000L
            else -> 0L
        }.coerceAtLeast(0L)
    }

    private suspend fun <T : Any> raceFirstNonNull(
        timeoutMs: Long,
        producers: List<suspend () -> T?>
    ): T? {
        if (producers.isEmpty()) return null
        return withTimeoutOrNull(timeoutMs) {
            coroutineScope {
                val winner = CompletableDeferred<T?>()
                val remaining = AtomicInteger(producers.size)
                val jobs = producers.map { producer ->
                    launch {
                        val value = runCatching { producer() }.getOrNull()
                        if (value != null) {
                            winner.complete(value)
                        } else if (remaining.decrementAndGet() == 0) {
                            winner.complete(null)
                        }
                    }
                }
                try {
                    winner.await()
                } finally {
                    jobs.forEach { it.cancel() }
                }
            }
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun httpGet(url: String, fast: Boolean = false): String? {
        val req = Request.Builder().url(url).get().build()
        val httpClient = if (fast) fastClient else client
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }

    private fun httpPostJson(
        url: String,
        jsonBody: String,
        headers: Map<String, String> = emptyMap(),
        fast: Boolean = true
    ): String? {
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val reqBuilder = Request.Builder()
            .url(url)
            .post(jsonBody.toRequestBody(mediaType))
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        val httpClient = if (fast) fastClient else client
        return runCatching {
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }

    enum class TrackLanguage(val displayName: String, val queryKeyword: String) {
        INDONESIAN("Indonesian", "Indonesia"),
        MALAY("Malay", "Malaysia"),
        ENGLISH("English", "English"),
        JAPANESE("Japanese", "Japanese"),
        KOREAN("Korean", "Korean"),
        CHINESE("Chinese", "Mandarin Chinese"),
        ARABIC("Arabic", "Arabic"),
        HINDI("Hindi", "Hindi Bollywood"),
        SPANISH("Spanish", "Spanish Latin"),
        GERMAN("German", "German"),
        FRENCH("French", "French"),
        INSTRUMENTAL("Instrumental", "Instrumental"),
        UNKNOWN("", "");

        companion object {
            fun fromLabel(label: String?): TrackLanguage {
                val norm = label?.trim()?.lowercase().orEmpty()
                if (norm.isBlank()) return UNKNOWN
                return when {
                    norm.contains("indo") || norm == "id" -> INDONESIAN
                    norm.contains("malay") || norm.contains("melayu") -> MALAY
                    norm.contains("eng") || norm == "en" -> ENGLISH
                    norm.contains("jap") || norm == "ja" || norm == "jp" || norm.contains("nihon") -> JAPANESE
                    norm.contains("kor") || norm == "ko" || norm == "kr" -> KOREAN
                    norm.contains("chin") || norm.contains("mandarin") || norm.contains("canto") -> CHINESE
                    norm.contains("arab") -> ARABIC
                    norm.contains("hindi") || norm.contains("bollywood") -> HINDI
                    norm.contains("span") || norm.contains("espa") || norm.contains("latin") -> SPANISH
                    norm.contains("germ") || norm.contains("deutsch") -> GERMAN
                    norm.contains("fren") || norm.contains("fran") -> FRENCH
                    norm.contains("instr") -> INSTRUMENTAL
                    else -> UNKNOWN
                }
            }
        }
    }

    companion object {
        private val GENERIC_ARTISTS = setOf(
            "artis tidak diketahui", "unknown artist", "artis online", "artis ccmixter",
            "koleksi pilihan", "various artists", "unknown", "bandcamp artist"
        )

        private val AUDIO_QUALITY_COMPARATOR = Comparator<TrackEntity> { a, b ->
            if (a.isHiRes != b.isHiRes) return@Comparator b.isHiRes.compareTo(a.isHiRes)
            if (a.isLossless != b.isLossless) return@Comparator b.isLossless.compareTo(a.isLossless)
            if (a.isLossless) {
                b.bitDepth.compareTo(a.bitDepth).takeIf { it != 0 }?.let { return@Comparator it }
                b.sampleRateHz.compareTo(a.sampleRateHz).takeIf { it != 0 }?.let { return@Comparator it }
                b.bitrateKbps.compareTo(a.bitrateKbps).takeIf { it != 0 }?.let { return@Comparator it }
            } else {
                // For lossy streams (e.g. AAC/MP3 256-320kbps vs OPUS 160kbps resampled to 48kHz),
                // bitrate is the primary indicator of audio clarity.
                b.bitrateKbps.compareTo(a.bitrateKbps).takeIf { it != 0 }?.let { return@Comparator it }
                b.sampleRateHz.compareTo(a.sampleRateHz).takeIf { it != 0 }?.let { return@Comparator it }
                b.bitDepth.compareTo(a.bitDepth).takeIf { it != 0 }?.let { return@Comparator it }
            }
            b.uriString.startsWith("http", ignoreCase = true)
                .compareTo(a.uriString.startsWith("http", ignoreCase = true))
                .takeIf { it != 0 }?.let { return@Comparator it }
            b.filePath.startsWith("http", ignoreCase = true)
                .compareTo(a.filePath.startsWith("http", ignoreCase = true))
                .takeIf { it != 0 }?.let { return@Comparator it }
            a.title.lowercase().compareTo(b.title.lowercase())
        }

        fun sortByHighestAudioQuality(tracks: List<TrackEntity>): List<TrackEntity> {
            return tracks.sortedWith(AUDIO_QUALITY_COMPARATOR)
        }

        private val SEARCH_VARIANT_TAGS = listOf(
            "remix", "breakbeat", "slowed", "reverb", "sped up", "karaoke",
            "cover", "instrumental", "nightcore", "1 hour", "full album",
            "nonstop", "reaction", "live"
        )

        private data class RankedSearchTrack(
            val track: TrackEntity,
            val tier: Int,
            val specificity: Double,
            val canonicalKey: String
        )

        fun sortBySearchRelevanceThenQuality(
            tracks: List<TrackEntity>,
            query: String
        ): List<TrackEntity> {
            val cleanQuery = query.trim()
            if (cleanQuery.isBlank() || tracks.size <= 1) {
                return sortByHighestAudioQuality(tracks)
            }

            val queryLower = cleanQuery.lowercase()
            val queryTokens = cleanQuery.lowercase()
                .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
                .split(Regex("""\s+"""))
                .filter { it.isNotBlank() }
                .distinct()
            if (queryTokens.isEmpty()) {
                return sortByHighestAudioQuality(tracks)
            }
            val normQuery = queryTokens.joinToString(" ")
            val queryWantsLongMix = queryLower.contains("album") ||
                queryLower.contains("mix") ||
                queryLower.contains("full") ||
                queryLower.contains("nonstop") ||
                queryLower.contains("concert") ||
                queryLower.contains("live")

            val ranked = tracks.map { track ->
                val cleanTitle = cleanRawTrackTitle(track.title).ifBlank { track.title.trim() }
                val cleanArtist = cleanRawArtist(track.artist).ifBlank { track.artist.trim() }

                val titleTokens = tokenizeForMatch(cleanTitle)
                val artistTokens = tokenizeForMatch(cleanArtist)
                val rawTokens = tokenizeForMatch("${track.title} ${track.artist}")
                val combinedCleanTokens = (titleTokens + artistTokens).distinct()

                val matchedClean = queryTokens.count { q ->
                    combinedCleanTokens.any { tok -> tok == q || (q.length >= 3 && tok.startsWith(q)) }
                }
                val matchedAny = queryTokens.count { q ->
                    rawTokens.any { tok -> tok == q || (q.length >= 3 && tok.startsWith(q)) }
                }
                val effectiveMatches = maxOf(matchedClean.toDouble(), matchedAny * 0.85)
                val tokenCoverage = (effectiveMatches / queryTokens.size.toDouble()).coerceIn(0.0, 1.0)

                val normTitle = titleTokens.joinToString(" ")
                val normArtist = artistTokens.joinToString(" ")
                val normArtistTitle = listOf(normArtist, normTitle).filter { it.isNotBlank() }.joinToString(" ")
                val normTitleArtist = listOf(normTitle, normArtist).filter { it.isNotBlank() }.joinToString(" ")
                val isExactPhraseMatch = normQuery.isNotBlank() && (
                    normTitle == normQuery ||
                        normArtist == normQuery ||
                        normTitle.contains(normQuery) ||
                        normArtistTitle.contains(normQuery) ||
                        normTitleArtist.contains(normQuery)
                    )

                val lowerTitleAndArtist = "${track.title.lowercase()} ${track.artist.lowercase()}"
                val unmatchedVariantTags = SEARCH_VARIANT_TAGS.filter { tag ->
                    !queryLower.contains(tag) && lowerTitleAndArtist.contains(tag)
                }
                val variantPenaltyCount = unmatchedVariantTags.size
                val isLongMixMismatch = !queryWantsLongMix && track.durationMs > 900_000L

                val tier = when {
                    tokenCoverage >= 0.99 && variantPenaltyCount == 0 && !isLongMixMismatch -> 4
                    (tokenCoverage >= 0.99 && (variantPenaltyCount > 0 || isLongMixMismatch)) ||
                        (tokenCoverage >= 0.70 && variantPenaltyCount == 0 && !isLongMixMismatch) -> 3
                    tokenCoverage >= 0.45 -> 2
                    tokenCoverage > 0.0 -> 1
                    else -> 0
                }

                val extraTokens = (combinedCleanTokens.size - queryTokens.size).coerceAtLeast(0)
                val specificity = (if (isExactPhraseMatch) 2.5 else 0.0) +
                    (tokenCoverage * 3.0) -
                    (variantPenaltyCount * 1.1) -
                    (if (isLongMixMismatch) 1.5 else 0.0) -
                    (extraTokens * 0.05).coerceAtMost(0.6)

                val parsedPair = buildCleanSearchCandidates(track.title, track.artist).firstOrNull()
                val canonicalTokens = tokenizeForMatch(
                    "${parsedPair?.first.orEmpty()} ${parsedPair?.second.orEmpty()}"
                ).sorted().joinToString(" ")
                val variantSuffix = buildString {
                    if (unmatchedVariantTags.isNotEmpty()) {
                        append("|var:")
                        append(unmatchedVariantTags.sorted().joinToString(","))
                    }
                    if (isLongMixMismatch) {
                        append("|longmix")
                    }
                }
                val canonicalKey = canonicalTokens.ifBlank { cleanTitle.lowercase() } + variantSuffix

                RankedSearchTrack(
                    track = track,
                    tier = tier,
                    specificity = specificity,
                    canonicalKey = canonicalKey
                )
            }

            // Propagate top relevance within the exact same song across platforms so that
            // equal/same song results cluster together ordered strictly by highest audio quality first.
            val groupBestTier = HashMap<String, Int>()
            val groupBestSpecificity = HashMap<String, Double>()
            for (item in ranked) {
                val curTier = groupBestTier[item.canonicalKey] ?: -1
                if (item.tier > curTier) groupBestTier[item.canonicalKey] = item.tier
                val curSpec = groupBestSpecificity[item.canonicalKey] ?: Double.NEGATIVE_INFINITY
                if (item.specificity > curSpec) groupBestSpecificity[item.canonicalKey] = item.specificity
            }

            return ranked.sortedWith(
                compareByDescending<RankedSearchTrack> { groupBestTier[it.canonicalKey] ?: it.tier }
                    .thenByDescending {
                        val bestSpec = groupBestSpecificity[it.canonicalKey] ?: it.specificity
                        (bestSpec * 4.0).toInt()
                    }
                    .thenComparator { a, b -> AUDIO_QUALITY_COMPARATOR.compare(a.track, b.track) }
            ).map { it.track }
        }

        fun decryptJioSaavnUrl(encryptedMediaUrl: String?, prefer320: Boolean = true): String? {
            if (encryptedMediaUrl.isNullOrBlank()) return null
            return runCatching {
                val decoded = decodeBase64(encryptedMediaUrl.trim())
                val keySpec = SecretKeySpec("38346591".toByteArray(Charsets.UTF_8), "DES")
                val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
                cipher.init(Cipher.DECRYPT_MODE, keySpec)
                val decrypted = String(cipher.doFinal(decoded), Charsets.UTF_8).trim()
                val upgraded = decrypted
                    .replace("http://", "https://")
                    .let { url ->
                        if (prefer320) {
                            url.replace(Regex("""_(?:96|160|48|12)\.mp4$"""), "_320.mp4")
                        } else {
                            url.replace(Regex("""_(?:96|48|12)\.mp4$"""), "_160.mp4")
                        }
                    }
                upgraded.takeIf { it.startsWith("https://") }
            }.getOrNull()
        }

        private fun decodeBase64(input: String): ByteArray {
            val clean = input.replace(Regex("""\s+"""), "")
            val table = IntArray(256) { -1 }
            val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
            chars.forEachIndexed { idx, c -> table[c.code] = idx }
            val out = ArrayList<Byte>((clean.length * 3) / 4)
            var buffer = 0
            var bits = 0
            for (ch in clean) {
                if (ch == '=') break
                val v = if (ch.code < 256) table[ch.code] else -1
                if (v < 0) continue
                buffer = (buffer shl 6) or v
                bits += 6
                if (bits >= 8) {
                    bits -= 8
                    out.add(((buffer shr bits) and 0xFF).toByte())
                }
            }
            return out.toByteArray()
        }

        fun unescapeHtmlEntities(raw: String): String {
            return raw
                .replace("&quot;", "\"")
                .replace("&#039;", "'")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
        }

        fun cleanRawTrackTitle(raw: String): String {
            return raw
                .replace(Regex("""\.(mp3|flac|wav|m4a|ogg|aac|opus)$""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""^\d{1,3}\s*[.\-_)]\s+"""), "")
                .replace(Regex("""\s*\|\s*(?:Official|Music|Lyric|Lyrics|Video|Audio|Live|HD|HQ).*$""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s+OST\.?\s+.*$""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s*\([^)]*(?:official|audio|video|lyric|lyrics|hd|hq|remaster|live|version|radio edit|cover|visualizer|feat\.?|ft\.?)[^)]*\)""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s*\[[^]]*]"""), "")
                .replace(Regex("""\s+(?:feat\.?|ft\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s*\([^)]*\)"""), "")
                .replace('_', ' ')
                .replace(Regex("""\s+"""), " ")
                .trim()
        }

        fun cleanRawArtist(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.lowercase() in GENERIC_ARTISTS) return ""
            return trimmed
                .replace(Regex("""\s+(?:feat\.?|ft\.?|x|&|,)\s+.*$""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s+"""), " ")
                .trim()
        }

        fun buildCleanSearchCandidates(rawTitle: String, rawArtist: String): List<Pair<String, String>> {
            val cleanedTitle = cleanRawTrackTitle(rawTitle).ifBlank { rawTitle.trim() }
            val cleanedArtist = cleanRawArtist(rawArtist)
            val result = mutableListOf<Pair<String, String>>()

            val dashMatch = Regex("""^(.+?)\s+[-–—]\s+(.+)$""").find(cleanedTitle)
            if (dashMatch != null) {
                val left = dashMatch.groupValues[1].trim()
                val right = dashMatch.groupValues[2].trim()
                if (left.isNotBlank() && right.isNotBlank()) {
                    result.add(cleanRawArtist(left) to right)
                    if (cleanedArtist.isNotBlank()) {
                        result.add(cleanedArtist to right)
                    }
                }
            }

            if (cleanedArtist.isNotBlank()) {
                result.add(cleanedArtist to cleanedTitle)
            }
            if (cleanedTitle.isNotBlank()) {
                result.add("" to cleanedTitle)
            }
            return result.distinctBy { "${it.first.lowercase()}|${it.second.lowercase()}" }
        }

        fun tokenizeForMatch(text: String): Set<String> {
            return text.lowercase()
                .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
                .split(Regex("""\s+"""))
                .filter { it.length >= 2 }
                .toSet()
        }

        fun tokenOverlapScore(expected: Set<String>, actual: Set<String>): Double {
            if (expected.isEmpty() || actual.isEmpty()) return 0.0
            val matches = expected.count { it in actual }
            return matches.toDouble() / expected.size.toDouble()
        }

        /**
         * Validates HTTP response status, Content-Type, and initial payload magic bytes
         * to prevent HTML/JSON/XML error pages or empty streams from reaching ExoPlayer.
         * Returns `true` if the stream is HLS (#EXTM3U), `false` if valid progressive audio,
         * or `null` if invalid/unplayable.
         */
        fun evaluateStreamResponse(
            code: Int,
            contentType: String?,
            prefixBytes: ByteArray,
            length: Int,
            expectHls: Boolean = false
        ): Boolean? {
            if (code !in 200..299 || length <= 0) return null
            val safeLen = length.coerceIn(0, prefixBytes.size)
            val ct = contentType.orEmpty().lowercase()

            if (ct.contains("text/html") ||
                ct.contains("application/xhtml") ||
                ct.contains("application/json") ||
                ct.contains("text/xml") ||
                ct.contains("application/xml") ||
                ct.contains("text/javascript") ||
                ct.contains("application/javascript") ||
                ct.contains("image/")
            ) {
                return null
            }

            val prefixText = String(prefixBytes, 0, safeLen, Charsets.UTF_8).trimStart()
            if (prefixText.startsWith("<") ||
                prefixText.startsWith("{") ||
                prefixText.startsWith("[")
            ) {
                return null
            }

            val isHlsBody = prefixText.startsWith("#EXTM3U", ignoreCase = true)
            val isHlsContentType = ct.contains("mpegurl")

            if (ct.contains("text/plain") && !isHlsBody) {
                return null
            }

            if (expectHls && !isHlsBody && !isHlsContentType) {
                return null
            }

            return isHlsBody || isHlsContentType
        }

        private val KNOWN_GENRE_KEYWORDS = listOf(
            "pop", "rock", "jazz", "hip hop", "hip-hop", "rap", "r&b", "soul",
            "electronic", "edm", "dance", "house", "techno", "trance", "indie",
            "alternative", "metal", "punk", "folk", "acoustic", "classical",
            "blues", "reggae", "country", "dangdut", "koplo", "lo-fi", "lofi",
            "ambient", "soundtrack", "k-pop", "j-pop", "latin", "funk", "ballad"
        )

        private val suggestJsonAdapter by lazy {
            com.squareup.moshi.Moshi.Builder().build().adapter(Any::class.java)
        }

        private val INDONESIAN_MARKERS = setOf(
            "aku", "kamu", "cinta", "rindu", "hati", "ku", "kau", "yang", "dan", "untuk",
            "tak", "bukan", "jangan", "selalu", "seperti", "kenangan", "pulang", "malam",
            "senja", "lagu", "bersama", "kekasih", "janjiku", "bintang", "langit", "jiwa",
            "rasa", "pergi", "tinggal", "menunggu", "tertulis", "abadi", "sendiri", "jatuh",
            "doa", "kasih", "sayang", "bahagia", "luka", "hujan", "pagi", "kisah", "cerita",
            "seribu", "berlari", "melihat", "mengerti", "bertahan", "terbaik", "dangdut",
            "koplo", "musikindo", "dewa", "noah", "tulus", "raisa", "mahalini", "judika",
            "peterpan", "sheila", "rossa", "kangen", "pupus", "seandainya", "separuh",
            "bila", "pelangi", "laskar", "indonesia", "indonesian", "setia", "menghapus"
        )

        private val ENGLISH_MARKERS = setOf(
            "the", "you", "love", "heart", "my", "me", "we", "your", "with", "night",
            "dreams", "dream", "forever", "away", "still", "dont", "cant", "never",
            "always", "falling", "broken", "beautiful", "tonight", "without", "someone",
            "eyes", "remember", "yesterday", "kiss", "rain", "yellow", "clocks", "fix",
            "paradise", "every", "time", "back", "home", "world", "burn", "light",
            "shadow", "angel", "dance", "starlight", "song", "official", "english"
        )

        private val SPANISH_MARKERS = setOf(
            "amor", "corazon", "corazón", "contigo", "noche", "siempre", "besos",
            "alma", "vida", "quiero", "cancion", "canción", "bailando", "cuando",
            "estrella", "eres", "todo", "feliz", "cielo", "tiempo"
        )

        fun detectTrackLanguageHint(track: TrackEntity): TrackLanguage {
            val combined = "${track.title} ${track.artist} ${track.album}"
            var hasKana = false
            var hasHangul = false
            var hasHan = false
            var hasArabic = false
            var hasDevanagari = false

            for (ch in combined) {
                val block = Character.UnicodeBlock.of(ch)
                when (block) {
                    Character.UnicodeBlock.HIRAGANA,
                    Character.UnicodeBlock.KATAKANA -> hasKana = true
                    Character.UnicodeBlock.HANGUL_SYLLABLES,
                    Character.UnicodeBlock.HANGUL_JAMO,
                    Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO -> hasHangul = true
                    Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS -> hasHan = true
                    Character.UnicodeBlock.ARABIC -> hasArabic = true
                    Character.UnicodeBlock.DEVANAGARI -> hasDevanagari = true
                }
            }

            if (hasKana) return TrackLanguage.JAPANESE
            if (hasHangul) return TrackLanguage.KOREAN
            if (hasHan) return TrackLanguage.CHINESE
            if (hasArabic) return TrackLanguage.ARABIC
            if (hasDevanagari) return TrackLanguage.HINDI

            val lower = combined.lowercase()
            if (lower.contains("instrumental") ||
                lower.contains("piano solo") ||
                lower.contains("lofi beat") ||
                lower.contains("karaoke")
            ) {
                return TrackLanguage.INSTRUMENTAL
            }

            val cleanTokens = "${cleanRawTrackTitle(track.title)} ${cleanRawArtist(track.artist)} ${track.album}"
                .lowercase()
                .replace("'", "")
                .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
                .split(Regex("""\s+"""))
                .filter { it.length >= 2 }

            val indoScore = cleanTokens.count { it in INDONESIAN_MARKERS }
            val engScore = cleanTokens.count { it in ENGLISH_MARKERS }
            val spaScore = cleanTokens.count { it in SPANISH_MARKERS }

            return when {
                indoScore > engScore && indoScore > spaScore && indoScore >= 1 -> TrackLanguage.INDONESIAN
                engScore > indoScore && engScore > spaScore && engScore >= 1 -> TrackLanguage.ENGLISH
                spaScore > indoScore && spaScore > engScore && spaScore >= 1 -> TrackLanguage.SPANISH
                else -> TrackLanguage.UNKNOWN
            }
        }

        internal fun extractCoreTrackTitles(track: TrackEntity): Set<String> = buildSet {
            val cleaned = cleanRawTrackTitle(track.title).lowercase().trim()
            if (cleaned.isNotBlank()) add(cleaned)
            buildCleanSearchCandidates(track.title, track.artist).forEach { (_, extractedTitle) ->
                val norm = extractedTitle.lowercase().trim()
                if (norm.isNotBlank()) add(norm)
            }
        }

        fun filterSameGenreCandidates(
            candidates: List<TrackEntity>,
            finishedTrack: TrackEntity,
            recentlyPlayedStableIds: Set<String>
        ): List<TrackEntity> = filterSameGenreAndLanguageCandidates(
            candidates = candidates,
            finishedTrack = finishedTrack,
            recentlyPlayedStableIds = recentlyPlayedStableIds,
            recentlyPlayedCoreTitles = emptySet(),
            expectedLanguage = TrackLanguage.UNKNOWN
        )

        fun filterSameGenreAndLanguageCandidates(
            candidates: List<TrackEntity>,
            finishedTrack: TrackEntity,
            recentlyPlayedStableIds: Set<String>,
            recentlyPlayedCoreTitles: Set<String> = emptySet(),
            expectedLanguage: TrackLanguage = TrackLanguage.UNKNOWN
        ): List<TrackEntity> {
            val refCoreTitles = extractCoreTrackTitles(finishedTrack) + recentlyPlayedCoreTitles
            val filtered = candidates.filter { cand ->
                val candCoreTitles = extractCoreTrackTitles(cand)
                val candLang = detectTrackLanguageHint(cand)
                val languageCompatible = expectedLanguage == TrackLanguage.UNKNOWN ||
                    candLang == TrackLanguage.UNKNOWN ||
                    candLang == expectedLanguage

                cand.stableId !in recentlyPlayedStableIds &&
                    cand.stableId != finishedTrack.stableId &&
                    cand.uriString != finishedTrack.uriString &&
                    candCoreTitles.isNotEmpty() &&
                    candCoreTitles.none { it in refCoreTitles } &&
                    languageCompatible &&
                    (cand.durationMs == 0L || cand.durationMs in 45_000L..660_000L)
            }

            if (expectedLanguage == TrackLanguage.UNKNOWN) return filtered
            return filtered.sortedByDescending { cand ->
                if (detectTrackLanguageHint(cand) == expectedLanguage) 1 else 0
            }
        }

        private val UNWANTED_SMART_SHUFFLE_TAGS = listOf(
            "slowed", "reverb", "nightcore", "8d audio", "karaoke", "sped up",
            "chipmunk", "reaction", "tutorial", "full album", "mashup",
            "megamix", "1 hour", "breakbeat", "koplo remix", "dj remix"
        )

        fun isAcceptableAiSearchMatch(
            recTitle: String,
            recArtist: String,
            candidate: TrackEntity,
            anchorTrack: TrackEntity
        ): Boolean {
            val cleanRecTitle = cleanRawTrackTitle(recTitle).lowercase().trim()
            val cleanCandTitle = cleanRawTrackTitle(candidate.title).lowercase().trim()
            if (cleanRecTitle.isBlank() || cleanCandTitle.isBlank()) return false

            val anchorLower = "${anchorTrack.title} ${recTitle}".lowercase()
            val candLower = "${candidate.title} ${candidate.album}".lowercase()
            if (UNWANTED_SMART_SHUFFLE_TAGS.any { tag -> candLower.contains(tag) && !anchorLower.contains(tag) }) {
                return false
            }

            val recTitleTokens = tokenizeForMatch(cleanRecTitle)
            val candTitleTokens = tokenizeForMatch(cleanCandTitle)
            val titleOverlap = tokenOverlapScore(recTitleTokens, candTitleTokens)
            val titleSubstringMatch = (cleanRecTitle.length >= 4 && cleanCandTitle.contains(cleanRecTitle)) ||
                (cleanCandTitle.length >= 4 && cleanRecTitle.contains(cleanCandTitle))

            if (titleOverlap < 0.50 && !titleSubstringMatch) {
                return false
            }

            val cleanRecArtist = cleanRawArtist(recArtist).lowercase().trim()
            val recArtistTokens = tokenizeForMatch(cleanRecArtist)
            if (recArtistTokens.isNotEmpty() && titleOverlap < 0.85) {
                val candCombinedTokens = tokenizeForMatch("${candidate.artist} ${candidate.title}")
                val artistOverlap = tokenOverlapScore(recArtistTokens, candCombinedTokens)
                if (artistOverlap < 0.34) {
                    return false
                }
            }
            return true
        }

        fun parseYouTubeSuggestResponse(rawBody: String): List<String> {
            val trimmed = rawBody.trim()
            if (trimmed.isBlank()) return emptyList()
            val jsonText = if (trimmed.startsWith("[")) {
                trimmed
            } else {
                val start = trimmed.indexOf('[')
                val end = trimmed.lastIndexOf(']')
                if (start in 0 until end) trimmed.substring(start, end + 1) else return emptyList()
            }
            return runCatching {
                val root = suggestJsonAdapter.fromJson(jsonText) as? List<*> ?: return@runCatching emptyList()
                val suggestionsArr = root.getOrNull(1) as? List<*> ?: return@runCatching emptyList()
                buildList {
                    for (item in suggestionsArr) {
                        val text = when (item) {
                            is String -> item
                            is List<*> -> (item.firstOrNull() as? String).orEmpty()
                            else -> ""
                        }.trim()
                        if (text.isNotBlank()) add(unescapeHtmlEntities(text))
                    }
                }
            }.getOrDefault(emptyList())
        }

        fun parseJioSaavnSuggestResponse(rawBody: String): List<String> {
            val trimmed = rawBody.trim()
            if (trimmed.isBlank()) return emptyList()
            return runCatching {
                val root = suggestJsonAdapter.fromJson(trimmed) as? Map<*, *> ?: return@runCatching emptyList()
                val out = mutableListOf<String>()
                val songs = (root["songs"] as? Map<*, *>)?.get("data") as? List<*>
                if (songs != null) {
                    for (item in songs.take(5)) {
                        val s = item as? Map<*, *> ?: continue
                        val title = unescapeHtmlEntities((s["title"] as? String).orEmpty().trim())
                        val moreInfo = s["more_info"] as? Map<*, *>
                        val singers = unescapeHtmlEntities((moreInfo?.get("primary_artists") as? String).orEmpty().trim())
                        if (title.isNotBlank()) {
                            if (singers.isNotBlank()) out.add("$title - $singers") else out.add(title)
                        }
                    }
                }
                val topQuery = (root["topquery"] as? Map<*, *>)?.get("data") as? List<*>
                if (topQuery != null) {
                    for (item in topQuery.take(3)) {
                        val q = item as? Map<*, *> ?: continue
                        val title = unescapeHtmlEntities((q["title"] as? String).orEmpty().trim())
                        if (title.isNotBlank()) out.add(title)
                    }
                }
                out
            }.getOrDefault(emptyList())
        }

        fun parseItunesSuggestResponse(rawBody: String): List<String> {
            val trimmed = rawBody.trim()
            if (trimmed.isBlank()) return emptyList()
            return runCatching {
                val root = suggestJsonAdapter.fromJson(trimmed) as? Map<*, *> ?: return@runCatching emptyList()
                val results = root["results"] as? List<*> ?: return@runCatching emptyList()
                buildList {
                    for (item in results.take(5)) {
                        val obj = item as? Map<*, *> ?: continue
                        val track = (obj["trackName"] as? String).orEmpty().trim()
                        val artist = (obj["artistName"] as? String).orEmpty().trim()
                        if (track.isNotBlank()) {
                            if (artist.isNotBlank()) add("$track - $artist") else add(track)
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }

        fun mergeUniqueSuggestions(
            prefix: String,
            vararg lists: List<String>,
            limit: Int = 7
        ): List<String> {
            val seen = HashSet<String>()
            val merged = mutableListOf<String>()
            val cleanPrefix = prefix.trim().lowercase()
            val maxLen = lists.maxOfOrNull { it.size } ?: 0
            for (idx in 0 until maxLen) {
                for (list in lists) {
                    if (idx < list.size) {
                        val item = list[idx].trim().replace(Regex("""\s+"""), " ")
                        val key = item.lowercase()
                        if (item.isNotBlank() && key != cleanPrefix && seen.add(key)) {
                            merged.add(item)
                            if (merged.size >= limit) return merged
                        }
                    }
                }
            }
            return merged
        }
    }
}
