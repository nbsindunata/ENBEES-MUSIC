package com.example.repository

import android.util.Log
import com.example.data.local.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

// Radio queue building, split out of OnlineStreamRepository without logic
// changes. These are internal extensions so the repository keeps its public
// API (buildSameGenreRadioQueue delegates here) and its private state stays
// encapsulated behind internal members.

/**
 * Proactively builds a long, cohesive same-genre & same-language radio queue
 * across ALL genres and languages worldwide. A fast deterministic genre-profile
 * search fills the first runway while Gemini AI classification (grounded in real
 * catalog metadata) runs in parallel; AI picks 20 curated songs + 4 genre-matched
 * search queries for the rest. Candidates are emitted lazily-playable so the
 * queue is long within seconds; stream resolution happens on transition /
 * next-track lookahead, not for every queued song up front.
 */
internal suspend fun OnlineStreamRepository.buildSameGenreRadioQueueImpl(
    anchorTrack: TrackEntity,
    recentlyPlayedTracks: List<TrackEntity> = emptyList(),
    extraExcludedStableIds: Set<String> = emptySet(),
    extraExcludedIdentityKeys: Set<String> = emptySet(),
    playlistSeedTracks: List<TrackEntity> = emptyList(),
    boostedArtists: List<String> = emptyList(),
    boostedGenres: List<String> = emptyList(),
    rejectedArtists: List<String> = emptyList(),
    rejectedGenres: List<String> = emptyList(),
    targetCount: Int = 12,
    preferredUserGenres: List<String> = emptyList(),
    preferredUserArtists: List<String> = emptyList(),
    officialRadioOnly: Boolean = false,
    onTrackReady: suspend (SmartShuffleSelectionResult) -> Boolean
): Int = withContext(Dispatchers.IO) {
    val goal = targetCount.coerceIn(1, 24)
    // Radio/recommendation ban: see findNextSmartShuffleTrack.
    val allowIndianBollywood = false
    val parsedAnchor = MetadataParser.parse(anchorTrack)
    val genreEraProfile = OnlineStreamRepository.detectGenreAndEraProfile(anchorTrack)
    val expectedBaseLang = OnlineStreamRepository.detectTrackLanguageHint(anchorTrack)

    val recentHistory = recentlyPlayedTracks.take(25)
    val excludedTracks = (recentHistory.take(6) + anchorTrack).distinctBy { it.stableId }
    val excludedStableIds = buildSet {
        addAll(extraExcludedStableIds)
        excludedTracks.forEach { add(it.stableId) }
    }
    val excludedIdentityKeys = buildSet {
        addAll(extraExcludedIdentityKeys)
        excludedTracks.forEach { OnlineStreamRepository.trueIdentityKeyOrNull(it)?.let(::add) }
    }
    val normBoostedArtists = boostedArtists.map { MetadataParser.normalize(it) }.filter { it.isNotBlank() }.toSet()
    val normRejectedArtists = rejectedArtists.map { MetadataParser.normalize(it) }.filter { it.isNotBlank() }.toSet()
    val normRejectedGenres = rejectedGenres.map { it.lowercase().trim() }.filter { it.isNotBlank() }.toSet()
    val excludedCoreTitles = buildSet {
        excludedTracks.forEach { t ->
            addAll(OnlineStreamRepository.extractCoreTrackTitles(t))
            OnlineStreamRepository.normalizeTitleForDuplicate(MetadataParser.parse(t).trueTitle).takeIf { it.isNotBlank() }?.let(::add)
        }
    }
    val recentTitleArtistList = recentHistory.take(20).mapNotNull { t ->
        val p = MetadataParser.parse(t)
        val titlePart = p.trueTitle.ifBlank { t.title.trim() }
        when {
            titlePart.isBlank() -> null
            p.trueArtist.isNotBlank() -> "$titlePart - ${p.trueArtist}"
            else -> titlePart
        }
    }

    val cleanArtist = parsedAnchor.trueArtist
    val cleanTitle = parsedAnchor.trueTitle.ifBlank { OnlineStreamRepository.cleanRawTrackTitle(anchorTrack.title) }
    val seenIds = excludedStableIds.toMutableSet()
    val seenIdentityKeys = excludedIdentityKeys.toMutableSet()
    val seenCoreTitles = excludedCoreTitles.toMutableSet()
    val artistUsageCount = mutableMapOf<String, Int>()
    val anchorArtistNorm = MetadataParser.normalize(cleanArtist)
    var resolvedTotal = 0

    val seenTracks = excludedTracks.toMutableList()
    val emittedTracks = excludedTracks.toMutableList()
    val candidateQueue = mutableListOf<Pair<TrackEntity, Pair<String, String>>>()

    fun tryEnqueueCandidate(cand: TrackEntity, langLabel: String, genreLabel: String, maxPerArtist: Int): Boolean {
        if (OnlineStreamRepository.isBannedIndianDiscoveryTrack(cand)) return false
        if (cand.stableId in seenIds) return false
        if (OnlineStreamRepository.isUnoriginalVersion(cand, anchorTrack)) return false
        val idKey = OnlineStreamRepository.trueIdentityKeyOrNull(cand)
        if (idKey != null && idKey in seenIdentityKeys) return false
        val coreTitles = OnlineStreamRepository.extractCoreTrackTitles(cand)
        if (coreTitles.isEmpty() || coreTitles.any { it in seenCoreTitles }) return false
        if (seenTracks.any { OnlineStreamRepository.isSameCoreSong(it, cand) }) return false
        val candArtistNorm = MetadataParser.normalize(MetadataParser.parse(cand).trueArtist)
        if (candArtistNorm.isNotBlank() && candArtistNorm in normRejectedArtists) return false
        val usedByArtist = if (candArtistNorm.isNotBlank()) artistUsageCount.getOrDefault(candArtistNorm, 0) else 0
        if (usedByArtist >= maxPerArtist) return false

        seenIds.add(cand.stableId)
        if (idKey != null) seenIdentityKeys.add(idKey)
        seenCoreTitles.addAll(coreTitles)
        seenTracks.add(cand)
        if (candArtistNorm.isNotBlank()) artistUsageCount[candArtistNorm] = usedByArtist + 1
        candidateQueue.add(cand to (langLabel to genreLabel))
        return true
    }
    // Emit a candidate into the queue immediately when it can play
    // lazily: direct http streams, and enbees://youtube/<id> items the
    // player's ResolvingDataSource resolves on transition. Resolving
    // every recommendation up front (5s+ each, many failing) is why
    // the queue used to show a single next track for ages. Only exotic
    // schemes still resolve before emission. The next track ahead is
    // pre-resolved separately by the ViewModel lookahead.
    suspend fun emitCandidate(
        cand: TrackEntity,
        langLabel: String,
        genreLabel: String,
        usedAi: Boolean
    ): Boolean {
        if (resolvedTotal >= goal) return false
        if (OnlineStreamRepository.isBannedIndianDiscoveryTrack(cand)) return false
        if (emittedTracks.any { OnlineStreamRepository.isSameCoreSong(it, cand) }) return false
        val lazyPlayable = cand.uriString.startsWith("http", ignoreCase = true) ||
            cand.uriString.startsWith("enbees://youtube/", ignoreCase = true)
        val ready = if (lazyPlayable) {
            cand
        } else {
            withTimeoutOrNull(5_200L) { resolveSingleTrack(cand) }
                ?.takeIf { it.uriString.startsWith("http", ignoreCase = true) }
                ?: return false
        }
        val thumbnailed = if (!ready.filePath.startsWith("http", ignoreCase = true)) {
            OnlineStreamRepository.extractVideoIdFromUrl(ready.stableId)?.let { videoId ->
                ready.copy(filePath = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg")
            } ?: ready
        } else {
            ready
        }
        // Broken artist ("Title - Single" as the artist): attach the
        // official catalog artist, album and original artwork before
        // it reaches the player. Artwork-only repair is deliberately
        // NOT done here: per-candidate catalog lookups on a slow link
        // blocked the whole queue fill (blocking reads ignore
        // coroutine timeouts), leaving a 1-track queue despite the
        // radio returning 49 songs.
        val withArtwork = if (hasBrokenOnlineArtist(thumbnailed)) {
            withTimeoutOrNull(3_500L) { repairOnlineTrackMetadata(thumbnailed) }
                ?: thumbnailed
        } else {
            thumbnailed
        }
        if (OnlineStreamRepository.isBannedIndianDiscoveryTrack(withArtwork)) return false
        val accepted = onTrackReady(
            SmartShuffleSelectionResult(
                track = withArtwork,
                detectedGenre = genreLabel,
                detectedLanguage = langLabel,
                usedAi = usedAi
            )
        )
        if (accepted) {
            emittedTracks.add(withArtwork)
            resolvedTotal++
        }
        return accepted
    }


    // 1. Catalog grounding + Gemini AI plan run in parallel with the
    //    deterministic quick fill below; neither may delay the first
    //    recommendations reaching the queue.
    val aiPlanDeferred = async {
        val catalogMeta = withTimeoutOrNull(1600L) {
            lookupCatalogSeedMetadata(anchorTrack, cleanArtist, cleanTitle)
        } ?: OnlineStreamRepository.CatalogSeedMetadata()
        val seedYear = catalogMeta.releaseYear
            ?: OnlineStreamRepository.extractReleaseYear(anchorTrack.album, anchorTrack.title)
        val plan = withTimeoutOrNull(18_000L) {
        runCatching {
            smartShuffleAiService.getSmartShufflePlan(
                seedTrack = anchorTrack,
                recentlyPlayedTitles = recentTitleArtistList,
                excludedCoreTitles = excludedCoreTitles,
                useCachedPoolIfAvailable = true,
                playlistSeedTracks = playlistSeedTracks,
                boostedArtists = boostedArtists,
                rejectedArtists = rejectedArtists,
                rejectedGenres = rejectedGenres,
                rejectedIdentityKeys = excludedIdentityKeys,
                metadataHint = catalogMeta.hint,
                seedReleaseYear = seedYear,
                preferredUserGenres = preferredUserGenres,
                preferredUserArtists = preferredUserArtists
            ).getOrNull()
        }.getOrNull()
        }
        plan to seedYear
    }

    // Fast deterministic fill while the AI plan is still thinking:
    // genre-profile searches (e.g. Indonesian alternative slow rock
    // 2000s for Ipang) through the same genre guard, emitted lazily.
    // The queue reaches a long runway in seconds instead of waiting
    // on AI classification plus per-track stream resolution.
    if ((officialRadioOnly || genreEraProfile.searchKeywords.isNotEmpty()) && resolvedTotal < goal) {
        // Peer-artist queries first: generic genre searches mostly
        // return long compilations/covers that the genre guard rightly
        // rejects, leaving the queue at one track. Searching famous
        // peer bands directly returns real official songs that pass.
        val peerArtists = when {
            genreEraProfile.genreLabel.contains("Alternative Slow Rock", ignoreCase = true) -> listOf(
                "Dewa 19", "Padi", "Ungu", "Sheila On 7", "Peterpan", "Kotak",
                "D'Masiv", "Nidji", "Letto", "Seventeen", "ST12", "Armada",
                "Gigi", "Drive", "J-Rocks", "Cokelat"
            )
            genreEraProfile.genreLabel.contains("Slow Rock", ignoreCase = true) -> listOf(
                "Slank", "Nike Ardilla", "God Bless", "Iwan Fals", "Chrisye",
                "Jamrud", "Boomerang", "Power Slaves", "Inka Christie", "Stinky"
            )
            genreEraProfile.genreLabel.contains("Hip-Hop", ignoreCase = true) -> listOf(
                "Kendrick Lamar", "SZA", "Drake", "The Weeknd", "Eminem",
                "J. Cole", "Frank Ocean", "Daniel Caesar", "Post Malone", "Usher"
            )
            else -> emptyList()
        }.filter { MetadataParser.normalize(it) != anchorArtistNorm }
        val peerQueries = peerArtists.take(8).map { "$it official audio" }
        val quickGoal = minOf(goal, 14)
        val emitMutex = Mutex()

        suspend fun emitFiltered(
            hits: List<TrackEntity>,
            sourceLabel: String,
            preserveOrder: Boolean = false,
            bypassGenreFilter: Boolean = false,
            emitGoal: Int = quickGoal
        ): Int {
            if (hits.isEmpty()) return 0
            setRadioDiagnostic("$sourceLabel: ${hits.size} hasil, menyaring genre…")
            val filteredRaw = if (bypassGenreFilter) {
                // Official YouTube Music radio: YouTube already matched
                // the vibe, so no keyword genre guessing. Only drop
                // repeats, rejected artists and obvious non-songs.
                val anchorIsKids = OnlineStreamRepository.isChildrensOrNoveltyTrack(anchorTrack)
                hits.filter { cand ->
                    val artist = MetadataParser.normalize(MetadataParser.parse(cand).trueArtist)
                    val idKey = OnlineStreamRepository.trueIdentityKeyOrNull(cand)
                    (cand.durationMs == 0L || cand.durationMs in 60_000L..600_000L) &&
                        !OnlineStreamRepository.isBannedIndianDiscoveryTrack(cand) &&
                        cand.stableId !in excludedStableIds &&
                        (idKey == null || idKey !in excludedIdentityKeys) &&
                        (artist.isBlank() || artist !in normRejectedArtists) &&
                        (anchorIsKids || !OnlineStreamRepository.isChildrensOrNoveltyTrack(cand)) &&
                        excludedTracks.none { OnlineStreamRepository.isSameCoreSong(it, cand) }
                }
            } else try {
                OnlineStreamRepository.filterSameGenreAndLanguageCandidates(
                candidates = hits,
                finishedTrack = anchorTrack,
                recentlyPlayedStableIds = excludedStableIds,
                recentlyPlayedCoreTitles = excludedCoreTitles,
                expectedLanguage = expectedBaseLang,
                recentlyPlayedTracks = excludedTracks,
                allowIndianBollywood = allowIndianBollywood,
                excludedIdentityKeys = excludedIdentityKeys,
                    rejectedArtists = normRejectedArtists,
                    rejectedGenres = normRejectedGenres
                )
            } catch (t: Throwable) {
                setRadioDiagnostic(
                    "$sourceLabel: saringan genre gagal ${t.javaClass.simpleName}: ${t.message}"
                )
                throw t
            }
            val filtered = if (preserveOrder) filteredRaw else filteredRaw.sortedByDescending { cand ->
                OnlineStreamRepository.computeOriginalityScore(cand, "") +
                    (if (cand.filePath.startsWith("http", ignoreCase = true)) 8 else 0) +
                    (if (cand.durationMs in 120_000L..480_000L) 6 else 0)
            }
            setRadioDiagnostic(
                "$sourceLabel: ${hits.size} hasil, ${filtered.size} lolos genre, memasukkan ke antrean…")
            var emittedHere = 0
            emitMutex.withLock {
                for (cand in filtered) {
                    if (resolvedTotal >= emitGoal) break
                    if (tryEnqueueCandidate(
                            cand,
                            expectedBaseLang.displayName,
                            genreEraProfile.genreLabel,
                            maxPerArtist = if (officialRadioOnly) 99 else 2
                        )
                    ) {
                        if (emitCandidate(
                                cand,
                                expectedBaseLang.displayName,
                                genreEraProfile.genreLabel,
                                usedAi = false
                            )
                        ) emittedHere++
                    }
                }
            }
            Log.i(
                OnlineStreamRepository.TAG,
                "[RADIO_FILL] $sourceLabel hits=${hits.size} " +
                    "filtered=${filtered.size} emitted=$emittedHere total=$resolvedTotal"
            )
            setRadioDiagnostic(
                "$sourceLabel: ${hits.size} hasil, ${filtered.size} lolos genre, " +
                    "$emittedHere masuk antrean (total $resolvedTotal)" +
                    if (lastHttpDiagnostic.isNotBlank()) " • $lastHttpDiagnostic" else ""
            )
            return emittedHere
        }

        // 1) One YouTube Music radio request for the seed song. On the
        //    slow links this app actually runs on (single-digit KB/s
        //    in user screenshots), ten parallel searches split the
        //    bandwidth and every response died unfinished at the
        //    timeout, leaving exactly one recommendation. One request
        //    gets the whole pipe and returns ~50 related songs.
        val radioHits = runCatching {
            fetchYouTubeRadioQueue(anchorTrack, cleanArtist, cleanTitle)
        }.getOrDefault(emptyList())
        runCatching {
            emitFiltered(
                radioHits, "youtube-radio", preserveOrder = true,
                bypassGenreFilter = true,
                emitGoal = if (officialRadioOnly) goal else quickGoal
            )
        }
            .onFailure {
                setRadioDiagnostic(
                    "youtube-radio gagal ${it.javaClass.simpleName}: ${it.message}"
                )
            }

        // Home clicks use official YT Music radio ONLY: no peer
        // searches, no AI plan. Thin radio refills later.
        if (officialRadioOnly) {
            if (resolvedTotal == 0) {
                // Never leave the queue empty: fall back to
                // YT Music song search for the same artist.
                val songs = runCatching {
                    fetchYouTubeMusicSongs("$cleanArtist lagu")
                }.getOrDefault(emptyList())
                runCatching {
                    emitFiltered(
                        songs, "yt-music-songs", preserveOrder = true,
                        bypassGenreFilter = true, emitGoal = goal
                    )
                }
            }
            aiPlanDeferred.cancel()
            return@withContext resolvedTotal
        }

        // 2) Peer-artist searches only if radio came back thin, two at
        //    a time on the patient client, emitting as each lands.
        if (resolvedTotal < 8) {
            val fallbackQueries =
                (peerQueries + genreEraProfile.searchKeywords.take(2)).distinct().take(4)
            for (q in fallbackQueries) {
                if (resolvedTotal >= 8) break
                setRadioDiagnostic(
                    "radio masuk $resolvedTotal, mencari '$q'…"
                )
                val hits = withTimeoutOrNull(15_000L) {
                    runCatching {
                        fetchYouTubeViaInnerTube(q, fast = false).tracks
                    }.getOrDefault(emptyList())
                } ?: emptyList()
                runCatching { emitFiltered(hits, "quick q='$q'") }
                    .onFailure {
                        setRadioDiagnostic(
                            "quick q='$q' gagal ${it.javaClass.simpleName}: ${it.message}"
                        )
                    }
            }
        }
        Log.i(
            OnlineStreamRepository.TAG,
            "[RADIO_FILL] quick online done emitted=$resolvedTotal " +
                "genre=${genreEraProfile.genreLabel}"
        )
        if (resolvedTotal > 0) {
            aiPlanDeferred.cancel()
            return@withContext resolvedTotal
        }
    }

    setRadioDiagnostic("radio kosong, menunggu rencana AI…")
    val (aiPlan, seedReleaseYear) = aiPlanDeferred.await()
    val resolvedSeedYear = aiPlan?.detectedReleaseYear ?: seedReleaseYear
    val allowIndianEffective = false
    val resolvedLang = OnlineStreamRepository.TrackLanguage.fromLabel(aiPlan?.detectedLanguage)
        .takeIf { it != OnlineStreamRepository.TrackLanguage.UNKNOWN }
        ?: expectedBaseLang
    val resolvedGenre = aiPlan?.detectedGenre?.takeIf { it.isNotBlank() }
        ?: genreEraProfile.genreLabel
    val includeJioSaavn = false

    // 2. Resolve AI's curated recommendations FIRST (all 14 songs in chunks of 4),
    //    prioritizing boosted artists and closest release years, and immediately stream ready tracks!
    if (aiPlan != null && aiPlan.recommendations.isNotEmpty()) {
        val aiRecs = aiPlan.recommendations.filterNot { rec ->
            val recArtist = MetadataParser.normalize(rec.artist)
            val recGenre = rec.genre.lowercase().trim()
            val recIdKey = MetadataParser.buildIdentityKey(rec.artist, rec.title)
            recIdKey in seenIdentityKeys ||
                (recArtist.isNotBlank() && recArtist in normRejectedArtists) ||
                (recGenre.isNotBlank() && normRejectedGenres.any { recGenre.contains(it) }) ||
                (!allowIndianEffective && OnlineStreamRepository.isIndianOrBollywoodText("${rec.title} ${rec.artist} ${rec.genre} ${rec.language}"))
        }.sortedByDescending { rec ->
            val boosted = if (MetadataParser.normalize(rec.artist) in normBoostedArtists) 2.0 else 0.0
            boosted + OnlineStreamRepository.releaseYearProximityScore(resolvedSeedYear, rec.releaseYear)
        }
        for (recBatch in aiRecs.chunked(4)) {
            if (resolvedTotal >= goal) break
            val matchedCandidates = coroutineScope {
                recBatch.map { rec ->
                    async {
                        val q = listOf(rec.artist, rec.title).filter { it.isNotBlank() }.joinToString(" ").trim()
                        if (q.isBlank()) return@async null
                        val hits = withTimeoutOrNull(4000L) { fetchYouTube(q).tracks }.orEmpty()
                        val filtered = OnlineStreamRepository.filterSameGenreAndLanguageCandidates(
                            candidates = hits,
                            finishedTrack = anchorTrack,
                            recentlyPlayedStableIds = excludedStableIds,
                            recentlyPlayedCoreTitles = excludedCoreTitles,
                            expectedLanguage = resolvedLang,
                            recentlyPlayedTracks = excludedTracks,
                            allowIndianBollywood = allowIndianEffective,
                            excludedIdentityKeys = excludedIdentityKeys,
                            rejectedArtists = normRejectedArtists,
                            rejectedGenres = normRejectedGenres
                        ).filter { OnlineStreamRepository.isAcceptableAiSearchMatch(rec.title, rec.artist, it, anchorTrack) }
                        val best = filtered.firstOrNull() ?: return@async null
                        smartShuffleAiService.markRecommendationUsed(rec.title, rec.artist)
                        Triple(
                            best,
                            rec.language.ifBlank { resolvedLang.displayName },
                            rec.genre.ifBlank { resolvedGenre }
                        )
                    }
                }.awaitAll().filterNotNull()
            }
            val newlyQueued = mutableListOf<Pair<TrackEntity, Pair<String, String>>>()
            matchedCandidates.forEach { (cand, langLabel, genreLabel) ->
                if (tryEnqueueCandidate(cand, langLabel, genreLabel, maxPerArtist = 2)) {
                    newlyQueued.add(cand to (langLabel to genreLabel))
                }
            }
            for ((cand, meta) in newlyQueued) {
                if (resolvedTotal >= goal) break
                emitCandidate(cand, meta.first, meta.second, usedAi = true)
            }
        }
    }

    // 3. Supplement remaining slots using AI's own genre/era/language searchQueries first!
    //    Hardcoded heuristic queries run ONLY when AI failed or returned no searchQueries.
    if (resolvedTotal < goal) {
        val remainingNeed = (goal - resolvedTotal).coerceAtLeast(1)
        val supplementQueries = buildList {
            if (aiPlan != null && aiPlan.searchQueries.isNotEmpty()) {
                aiPlan.searchQueries.forEach { q -> if (q.isNotBlank()) add(q) }
            } else {
                val genreHint = genreEraProfile.genreLabel.takeIf { it.isNotBlank() }
                val langKeyword = resolvedLang.queryKeyword
                val yearToken = resolvedSeedYear?.toString().orEmpty()
                genreEraProfile.searchKeywords.forEach { add(it) }
                if (genreHint != null && langKeyword.isNotBlank()) {
                    val eraPart = yearToken.ifBlank { genreEraProfile.eraLabel }.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
                    add("$langKeyword $genreHint$eraPart songs")
                }
                if (cleanArtist.isNotBlank() && anchorArtistNorm !in normRejectedArtists) {
                    add("$cleanArtist popular songs")
                }
                if (genreHint != null) add("$genreHint${yearToken.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()} popular songs")
            }
            if (isEmpty() && cleanTitle.isNotBlank()) add(cleanTitle)
        }.distinct().take(4)

        val searchResults = coroutineScope {
            val discoveryTasks = supplementQueries.map { q ->
                async {
                    withTimeoutOrNull(4200L) { fetchYouTube(q).tracks }.orEmpty()
                }
            }
            val extraUnified = async {
                val firstQ = supplementQueries.firstOrNull() ?: return@async emptyList()
                withTimeoutOrNull(4000L) {
                    searchUnified(query = firstQ, includeJioSaavn = includeJioSaavn).getOrNull()?.tracks.orEmpty()
                }.orEmpty()
            }
            discoveryTasks.awaitAll().flatten() + extraUnified.await()
        }

        val filteredPool = OnlineStreamRepository.filterSameGenreAndLanguageCandidates(
            candidates = searchResults,
            finishedTrack = anchorTrack,
            recentlyPlayedStableIds = excludedStableIds,
            recentlyPlayedCoreTitles = excludedCoreTitles,
            expectedLanguage = resolvedLang,
            recentlyPlayedTracks = excludedTracks,
            allowIndianBollywood = allowIndianEffective,
            excludedIdentityKeys = excludedIdentityKeys,
            rejectedArtists = normRejectedArtists,
            rejectedGenres = normRejectedGenres
        )
        val genreTokens = OnlineStreamRepository.tokenizeForMatch("$resolvedGenre ${resolvedSeedYear ?: ""} ${aiPlan?.detectedEra ?: genreEraProfile.eraLabel} ${aiPlan?.detectedMood.orEmpty()}")
        val normBoostedGenres = boostedGenres.map { it.lowercase().trim() }.filter { it.isNotBlank() }
        val rankedPool = filteredPool.sortedByDescending { cand ->
            val candParsed = MetadataParser.parse(cand)
            val candArtistNorm = MetadataParser.normalize(candParsed.trueArtist)
            val candLang = OnlineStreamRepository.detectTrackLanguageHint(cand)
            val langBonus = if (resolvedLang != OnlineStreamRepository.TrackLanguage.UNKNOWN && candLang == resolvedLang) 2.5 else 0.0
            val yearBonus = OnlineStreamRepository.releaseYearProximityScore(resolvedSeedYear, OnlineStreamRepository.extractReleaseYear(cand.album, cand.title))
            val indoRockBonus = if (resolvedLang == OnlineStreamRepository.TrackLanguage.INDONESIAN &&
                resolvedGenre.contains("Slow Rock", ignoreCase = true) &&
                OnlineStreamHelpers.matchesKnownArtistSet(candArtistNorm, cand.title.lowercase(), OnlineStreamHelpers.INDO_SLOW_ROCK_ARTISTS)
            ) 2.2 else 0.0
            val feedbackBoost = if (candArtistNorm in normBoostedArtists) 1.5 else 0.0
            val candLower = "${cand.title} ${cand.artist} ${cand.album}".lowercase()
            val likedGenreBoost = if (normBoostedGenres.any { candLower.contains(it) }) 0.8 else 0.0
            val genreTokenBonus = if (genreTokens.isNotEmpty()) {
                OnlineStreamRepository.tokenOverlapScore(genreTokens, OnlineStreamRepository.tokenizeForMatch("${candParsed.trueTitle} ${candParsed.trueArtist} ${cand.album}"))
            } else 0.0
            val hypeBonus = OnlineStreamRepository.computeHypeQualityScore(cand)
            val varietyPenalty = if (anchorArtistNorm.isNotBlank() && candArtistNorm == anchorArtistNorm) -0.4 else 0.0
            langBonus + yearBonus + indoRockBonus + feedbackBoost + likedGenreBoost + genreTokenBonus + hypeBonus + varietyPenalty
        }
        val supplementStart = candidateQueue.size
        for (cand in rankedPool) {
            if (candidateQueue.size - supplementStart >= remainingNeed + 5) break
            tryEnqueueCandidate(cand, resolvedLang.displayName, resolvedGenre, maxPerArtist = 2)
        }
        if (candidateQueue.size - supplementStart < remainingNeed) {
            for (cand in rankedPool) {
                if (candidateQueue.size - supplementStart >= remainingNeed + 3) break
                tryEnqueueCandidate(cand, resolvedLang.displayName, resolvedGenre, maxPerArtist = 3)
            }
        }

        val supplementQueue = candidateQueue.drop(supplementStart)
        for ((cand, meta) in supplementQueue) {
            if (resolvedTotal >= goal) break
            emitCandidate(cand, meta.first, meta.second, usedAi = aiPlan != null)
        }
    }
    resolvedTotal
}

/**
 * YouTube Music radio for the seed: ONE request returns ~50 related
 * songs. Ten parallel artist searches on a slow link split a few
 * KB/s ten ways and every response timed out unfinished, leaving a
 * one-track queue; a single radio request gets the full bandwidth.
 * Local seeds first resolve to a videoId with one search.
 */
internal suspend fun OnlineStreamRepository.fetchYouTubeRadioQueue(
    seedTrack: TrackEntity,
    cleanArtist: String,
    cleanTitle: String
): List<TrackEntity> {
    var videoId = OnlineStreamRepository.extractVideoIdFromUrl(seedTrack.stableId)
        ?: OnlineStreamRepository.extractVideoIdFromUrl(seedTrack.uriString)
    if (videoId.isNullOrBlank()) {
        val seedQuery = listOf(cleanArtist, cleanTitle, "official audio")
            .filter { it.isNotBlank() }.joinToString(" ")
        if (seedQuery.isBlank()) return emptyList()
        val seedHits = runCatching {
            fetchYouTubeViaInnerTube(seedQuery, fast = false).tracks
        }.getOrDefault(emptyList())
        val seedMatch = seedHits.firstOrNull { OnlineStreamRepository.isSameCoreSong(seedTrack, it) }
            ?: seedHits.firstOrNull()
        videoId = seedMatch?.let {
            OnlineStreamRepository.extractVideoIdFromUrl(it.stableId) ?: OnlineStreamRepository.extractVideoIdFromUrl(it.uriString)
        }
    }
    if (videoId.isNullOrBlank()) {
        setRadioDiagnostic("radio: seed tidak ketemu ($lastHttpDiagnostic)")
        return emptyList()
    }
    // Try in order, each only if the previous came back empty:
    // YouTube Music radio with visitorData, the same bare (a stale
    // visitorData can poison InnerTube answers), then the plain
    // YouTube RD mix. On a healthy link the first succeeds and the
    // rest never run.
    val attempts = listOf(
        Triple("https://music.youtube.com/youtubei/v1/next?prettyPrint=false", "WEB_REMIX", "RDAMVM$videoId") to true,
        Triple("https://music.youtube.com/youtubei/v1/next?prettyPrint=false", "WEB_REMIX", "RDAMVM$videoId") to false,
        Triple("https://www.youtube.com/youtubei/v1/next?prettyPrint=false", "WEB", "RD$videoId") to false
    )
    for ((attempt, withVisitorData) in attempts) {
        val (url, clientName, playlistId) = attempt
        val tracks = fetchRadioPanel(url, clientName, playlistId, videoId, withVisitorData)
        if (tracks.isNotEmpty()) {
            Log.i(OnlineStreamRepository.TAG, "[RADIO_FILL] youtube radio seed=$videoId client=$clientName vd=$withVisitorData tracks=${tracks.size}")
            setRadioDiagnostic("radio $clientName: ${tracks.size} lagu, menyaring genre…")
            return tracks
        }
    }
    setRadioDiagnostic("radio kosong ($lastHttpDiagnostic)")
    Log.i(OnlineStreamRepository.TAG, "[RADIO_FILL] youtube radio seed=$videoId tracks=0 http=$lastHttpDiagnostic")
    return emptyList()
}

internal fun OnlineStreamRepository.fetchRadioPanel(
    url: String,
    clientName: String,
    playlistId: String,
    videoId: String,
    withVisitorData: Boolean
): List<TrackEntity> {
    val vData = if (withVisitorData) {
        visitorDataProvider.visitorData?.takeIf { it.isNotBlank() }
    } else {
        null
    }
    val clientVersion = if (clientName == "WEB_REMIX") "1.20250101.01.00" else "2.20250101.00.00"
    val payload = JSONObject().apply {
        put("videoId", videoId)
        put("playlistId", playlistId)
        put("context", JSONObject().apply {
            put("client", JSONObject().apply {
                put("clientName", clientName)
                put("clientVersion", clientVersion)
                put("hl", "id")
                put("gl", "ID")
                if (!vData.isNullOrBlank()) put("visitorData", vData)
            })
        })
    }
    val headers = buildMap {
        put("X-YouTube-Client-Name", if (clientName == "WEB_REMIX") "67" else "1")
        put("X-YouTube-Client-Version", clientVersion)
        if (clientName == "WEB_REMIX") {
            put("Origin", "https://music.youtube.com")
            put("Referer", "https://music.youtube.com/")
        }
        if (!vData.isNullOrBlank()) put("X-Goog-Visitor-Id", vData)
    }
    val body = httpPostJson(
        url = url,
        jsonBody = payload.toString(),
        headers = headers,
        fast = false
    ) ?: return emptyList()
    val tracks = mutableListOf<TrackEntity>()
    runCatching { collectRadioPanelItems(JSONObject(body), tracks) }
    return tracks
        .distinctBy { it.uriString }
        .filter { OnlineStreamRepository.extractVideoIdFromUrl(it.uriString) != videoId }
}

internal fun OnlineStreamRepository.collectRadioPanelItems(node: Any?, tracks: MutableList<TrackEntity>) {
    when (node) {
        is JSONObject -> {
            node.optJSONObject("playlistPanelVideoRenderer")
                ?.let { parseRadioPanelItem(it)?.let(tracks::add) }
            val keys = node.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (k == "playlistPanelVideoRenderer") continue
                collectRadioPanelItems(node.opt(k), tracks)
            }
        }
        is JSONArray -> for (i in 0 until node.length()) {
            collectRadioPanelItems(node.opt(i), tracks)
        }
    }
}

internal fun OnlineStreamRepository.parseRadioPanelItem(item: JSONObject): TrackEntity? {
    val videoId = item.optString("videoId").trim()
    if (videoId.isBlank()) return null
    val title = extractInnerTubeText(item.optJSONObject("title")).ifBlank { return null }
    val artist = extractInnerTubeText(item.optJSONObject("longBylineText"))
        .substringBefore(" •").trim()
        .ifBlank { "Artis Online" }
    val durationMs = parseInnerTubeDurationMs(
        extractInnerTubeText(item.optJSONObject("lengthText"))
    )
    val thumbs = item.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
    val thumb = thumbs?.optJSONObject((thumbs.length() - 1).coerceAtLeast(0))
        ?.optString("url")?.takeIf { it.startsWith("http") }
        ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
    return buildOnlineTrack(
        "enbees://youtube/$videoId", title, artist, "YouTube",
        durationMs, thumb, OnlinePlatform.YOUTUBE, "audio/mp4", "AAC", 44100, 16, 128
    )
}
