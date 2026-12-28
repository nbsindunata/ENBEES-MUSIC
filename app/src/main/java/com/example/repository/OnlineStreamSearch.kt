package com.example.repository

import com.example.data.local.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

// Unified search and Online Home discovery, split out of
// OnlineStreamRepository without logic changes. These are internal
// extensions so the repository keeps its public API (searchUnifiedStreaming,
// searchUnified and searchDiscoveryStreaming delegate here) and its private
// state stays encapsulated behind internal members.

internal fun OnlineStreamRepository.buildMergedSearchBundleImpl(
    bundles: List<OnlineSearchResultBundle>,
    cleanQuery: String
): OnlineSearchResultBundle {
    val uniqueTracks = bundles
        .flatMap { it.tracks }
        .distinctBy { it.uriString }
        .distinctBy {
            "${it.folderName}|${it.title.trim().lowercase()}|${it.artist.trim().lowercase()}|${it.formatLabel}|${it.bitrateKbps}"
        }
        .let { list ->
            if (cleanQuery.isBlank()) {
                // Expert discovery home: children's/novelty songs and
                // generic background beats never belong in Featured or
                // Quick picks, however many views they have. They stay
                // findable through an explicit search.
                list.filterNot { track ->
                    OnlineStreamRepository.isChildrensOrNoveltyTrack(track) ||
                        OnlineStreamRepository.isGenericBackgroundBeatTrack(track) ||
                        OnlineStreamRepository.isBannedIndianDiscoveryTrack(track) ||
                        OnlineStreamRepository.isNonOriginalDiscoveryTrack(track)
                }
            } else {
                list
            }
        }

    val sortedTracks = OnlineStreamRepository.sortBySearchRelevanceThenQuality(
        dedupeSameSongPerPlatformImpl(uniqueTracks, cleanQuery),
        cleanQuery
    )
    val mergedPlaylists = interleaveLists(bundles.map { it.playlists })
        .distinctBy { "${it.platform.name}:${it.id}" }
        .let { playlists ->
            if (cleanQuery.isBlank()) {
                playlists.filterNot { playlist ->
                    OnlineStreamRepository.isChildrensOrNoveltyText("${playlist.title} ${playlist.creator}") ||
                        OnlineStreamRepository.isGenericBackgroundBeatText("${playlist.title} ${playlist.creator}") ||
                        playlist.platform == OnlinePlatform.JIOSAAVN ||
                        OnlineStreamRepository.isIndianOrBollywoodText("${playlist.title} ${playlist.creator}")
                }
            } else {
                playlists
            }
        }

    return OnlineSearchResultBundle(tracks = sortedTracks, playlists = mergedPlaylists)
}

/**
 * One copy per platform for the same song. UGC platforms (Audius,
 * SoundCloud, Archive) often carry the same track uploaded by four
 * different accounts; search showed all four. Cluster by platform +
 * core title + similar duration (uploader/artist text differs, so it
 * cannot be part of the identity) and keep only the best-quality
 * copy: Hi-Res/lossless first, then bitrate/sample rate, originality
 * and artwork. Single-word titles with different artists are left
 * alone — those are usually genuinely different songs.
 */
internal fun OnlineStreamRepository.dedupeSameSongPerPlatformImpl(
    tracks: List<TrackEntity>,
    cleanQuery: String
): List<TrackEntity> {
    if (tracks.size < 2) return tracks
    fun qualityScore(t: TrackEntity): Double =
        (if (t.isHiRes) 1000.0 else 0.0) +
            (if (t.isLossless) 700.0 else 0.0) +
            t.bitrateKbps.toDouble() +
            t.sampleRateHz / 1000.0 +
            OnlineStreamRepository.computeOriginalityScore(t, cleanQuery) +
            (if (t.filePath.startsWith("http", ignoreCase = true)) 25.0 else 0.0)
    val queryNorm = MetadataParser.normalize(cleanQuery)
    val groups = tracks.groupBy { t ->
        val coreTitle = OnlineStreamRepository.normalizeTitleForDuplicate(OnlineStreamRepository.cleanRawTrackTitle(t.title))
        "${t.folderName}|$coreTitle"
    }
    val kept = mutableListOf<TrackEntity>()
    for ((key, group) in groups) {
        if (group.size == 1) {
            kept.add(group.first())
            continue
        }
        val coreTitle = key.substringAfter('|')
        val titleTokens = coreTitle.split(' ').filter { it.length >= 2 }
        val sameArtist = group
            .map { MetadataParser.normalize(OnlineStreamRepository.cleanRawArtist(it.artist)) }
            .distinct().size == 1
        val collapsible = titleTokens.size >= 2 || sameArtist ||
            (coreTitle.isNotBlank() && queryNorm.contains(coreTitle))
        if (!collapsible) {
            kept.addAll(group)
            continue
        }
        // Cluster by duration: same song uploads land within ~20s of
        // each other; a very different duration is a different version
        // (live/extended) and keeps its own row.
        val sorted = group.sortedBy { it.durationMs }
        var cluster = mutableListOf<TrackEntity>()
        fun flushCluster() {
            if (cluster.isNotEmpty()) {
                kept.add(cluster.maxByOrNull { qualityScore(it) } ?: cluster.first())
                cluster = mutableListOf()
            }
        }
        for (t in sorted) {
            val ref = cluster.firstOrNull()
            val sameCluster = ref == null ||
                t.durationMs == 0L || ref.durationMs == 0L ||
                kotlin.math.abs(t.durationMs - ref.durationMs) <= 20_000L
            if (!sameCluster) flushCluster()
            cluster.add(t)
        }
        flushCluster()
    }
    // Preserve the incoming order of the survivors.
    val keptIds = kept.map { it.uriString }.toSet()
    return tracks.filter { it.uriString in keptIds }
}

internal suspend fun OnlineStreamRepository.fetchCatalogIdentitiesImpl(query: String): List<OnlineStreamRepository.CatalogIdentity> {
    val key = query.lowercase().trim()
    val now = System.currentTimeMillis()
    catalogIdentityCache[key]?.let { (at, list) ->
        if (now - at < 30 * 60_000L) return list
    }
    var identities = emptyList<OnlineStreamRepository.CatalogIdentity>()
    for (country in listOf("&country=ID", "")) {
        val url = "https://itunes.apple.com/search?term=${encode(query)}" +
            "&media=music&entity=song&limit=25$country"
        val body = httpGet(url, fast = true) ?: continue
        val results = runCatching { JSONObject(body).optJSONArray("results") }
            .getOrNull() ?: continue
        identities = buildList {
            for (i in 0 until results.length()) {
                val obj = results.optJSONObject(i) ?: continue
                val title = obj.optString("trackName").trim()
                val artist = obj.optString("artistName").trim()
                if (title.isBlank() || artist.isBlank()) continue
                add(
                    OnlineStreamRepository.CatalogIdentity(
                        title = title,
                        artist = artist,
                        album = obj.optString("collectionName").trim(),
                        artworkUrl = obj.optString("artworkUrl100").trim()
                            .replace("100x100bb", "1200x1200bb")
                            .replace("http://", "https://")
                            .takeIf { it.startsWith("https://") },
                        durationMs = obj.optLong("trackTimeMillis", 0L)
                    )
                )
            }
        }
        if (identities.isNotEmpty()) break
    }
    catalogIdentityCache[key] = now to identities
    return identities
}

private val versionMarkers = listOf(
    "cover", "acoustic", "akustik", "live", "remix", "karaoke",
    "slowed", "nightcore", "sped up", "instrumental", "piano version",
    "8d", "reverb", "tribute", "in the style of"
)

internal fun OnlineStreamRepository.hasVersionMarkerImpl(text: String): Boolean {
    val lower = text.lowercase()
    return versionMarkers.any { lower.contains(it) }
}

/**
 * Search results as the original song: when the query identifies a
 * specific song (title + artist in the query), only the original
 * recording remains — one best-quality copy per platform (dedupe
 * already ran) with official title/artist/album/artwork attached,
 * so the user simply picks a platform. A cover by a named performer
 * is a different recording: it is excluded here, never relabelled
 * as the original. Generic searches keep every result; tracks that
 * confidently match a catalog identity still get original metadata.
 */
internal suspend fun OnlineStreamRepository.originalizeSearchResultsImpl(
    bundle: OnlineSearchResultBundle,
    cleanQuery: String
): OnlineSearchResultBundle {
    if (cleanQuery.isBlank() || bundle.tracks.isEmpty()) return bundle
    if (hasVersionMarkerImpl(cleanQuery)) return bundle
    val identities = runCatching { fetchCatalogIdentitiesImpl(cleanQuery) }
        .getOrDefault(emptyList())
    if (identities.isEmpty()) return bundle

    val stopwords = setOf(
        "official", "audio", "video", "lyrics", "lirik", "mp3",
        "full", "album", "music", "musik", "lagu", "song"
    )
    val queryTokens = OnlineStreamRepository.tokenizeForMatch(cleanQuery).filter { it !in stopwords }.toSet()
    fun coreTitleOf(title: String): String =
        OnlineStreamRepository.normalizeTitleForDuplicate(OnlineStreamRepository.cleanRawTrackTitle(title))

    val primary = identities
        .filterNot { hasVersionMarkerImpl(it.title) }
        .maxByOrNull { id ->
            val titleTokens = OnlineStreamRepository.tokenizeForMatch(id.title).toSet()
            val artistTokens = OnlineStreamRepository.tokenizeForMatch(id.artist).toSet()
            val titleInQuery = if (titleTokens.isNotEmpty() &&
                queryTokens.containsAll(titleTokens)
            ) 100.0 else OnlineStreamRepository.tokenOverlapScore(titleTokens, queryTokens) * 60.0
            val artistInQuery = if (artistTokens.any { it in queryTokens }) 40.0 else 0.0
            titleInQuery + artistInQuery
        }
    val primaryTitleTokens = primary?.let { OnlineStreamRepository.tokenizeForMatch(it.title).toSet() }.orEmpty()
    val primaryArtistTokens = primary?.let { OnlineStreamRepository.tokenizeForMatch(it.artist).toSet() }.orEmpty()
    val specificSongQuery = primary != null &&
        primaryTitleTokens.isNotEmpty() &&
        queryTokens.containsAll(primaryTitleTokens) &&
        (primaryArtistTokens.any { it in queryTokens } ||
            queryTokens.size <= primaryTitleTokens.size + 1)

    fun isOriginalMatch(track: TrackEntity, id: OnlineStreamRepository.CatalogIdentity): Boolean {
        if (coreTitleOf(track.title) != coreTitleOf(id.title)) return false
        if (hasVersionMarkerImpl(track.title) || hasVersionMarkerImpl(track.album)) return false
        val durationOk = track.durationMs == 0L || id.durationMs == 0L ||
            kotlin.math.abs(track.durationMs - id.durationMs) <= 15_000L
        if (!durationOk) return false
        val artistOverlap = OnlineStreamRepository.tokenOverlapScore(
            OnlineStreamRepository.tokenizeForMatch(OnlineStreamRepository.cleanRawArtist(track.artist)),
            OnlineStreamRepository.tokenizeForMatch(id.artist)
        )
        if (artistOverlap >= 0.34) return true
        if (hasBrokenOnlineArtist(track)) return true
        val artistNorm = MetadataParser.normalize(OnlineStreamRepository.cleanRawArtist(track.artist))
        val genericUploader = listOf(
            "music", "musik", "official", "records", "channel",
            "topic", "audio", "entertainment", "media", "yt", "youtube"
        ).any { artistNorm.contains(it) } ||
            artistNorm.any { it.isDigit() } ||
            artistNorm.contains('_')
        if (genericUploader) return true
        // A plausible named performer who is not the original artist
        // (a cover singer) only counts with artwork identity proof.
        val artPathKey = track.filePath.substringAfter("mzstatic.com", "")
            .substringBeforeLast("/").takeIf { it.length > 12 }
        return artPathKey != null && id.artworkUrl?.contains(artPathKey) == true
    }

    fun originalized(track: TrackEntity, id: OnlineStreamRepository.CatalogIdentity): TrackEntity =
        track.copy(
            title = id.title.substringBefore(" (").substringBefore(" [").trim()
                .ifBlank { track.title },
            artist = id.artist,
            album = id.album.ifBlank { track.album },
            filePath = id.artworkUrl ?: track.filePath
        )

    if (specificSongQuery && primary != null) {
        val matched = bundle.tracks
            .filter { isOriginalMatch(it, primary) }
            .map { originalized(it, primary) }
        if (matched.isNotEmpty()) {
            return bundle.copy(tracks = matched)
        }
        return bundle
    }

    // Generic search: keep everything, attach original metadata only
    // where the match is confident.
    val updated = bundle.tracks.map { track ->
        val match = identities.firstOrNull { id ->
            !hasVersionMarkerImpl(id.title) && isOriginalMatch(track, id)
        }
        if (match != null) originalized(track, match) else track
    }
    return bundle.copy(tracks = updated)
}

internal fun OnlineStreamRepository.searchUnifiedStreamingImpl(query: String): Flow<Result<OnlineSearchResultBundle>> = channelFlow {
    val cleanQuery = query.trim()
    val cacheKey = cleanQuery.lowercase()
    val cached = searchCache[cacheKey]
    val now = System.currentTimeMillis()
    if (cached != null && now - cached.timestampMs < 3 * 60_000L) {
        send(Result.success(
            if (cleanQuery.isBlank()) banIndianFromDiscoveryBundleImpl(cached.bundle)
            else cached.bundle
        ))
        return@channelFlow
    }

    // Prewarm the catalog identity lookup in parallel with platform
    // searches so originalizing the first merged emission is free.
    if (cleanQuery.isNotBlank()) {
        launch(Dispatchers.IO) {
            runCatching { fetchCatalogIdentitiesImpl(cleanQuery) }
        }
    }
    val mutex = Mutex()
    val collectedBundles = mutableListOf<OnlineSearchResultBundle>()
    var lastEmittedBundle: OnlineSearchResultBundle? = null
    val isBlankDiscovery = cleanQuery.isBlank()

    val jobs = buildList {
        add(launch(Dispatchers.IO) {
            withTimeoutOrNull(7500L) { runCatching { fetchYouTube(cleanQuery) }.getOrNull() }?.let { b ->
                val merged = mutex.withLock {
                    collectedBundles.add(b)
                    originalizeSearchResultsImpl(buildMergedSearchBundleImpl(collectedBundles, cleanQuery), cleanQuery).also { lastEmittedBundle = it }
                }
                if (merged.tracks.isNotEmpty() || merged.playlists.isNotEmpty()) send(Result.success(merged))
            }
        })
        add(launch(Dispatchers.IO) {
            withTimeoutOrNull(3600L) { runCatching { fetchAudius(cleanQuery) }.getOrNull() }?.let { b ->
                val merged = mutex.withLock {
                    collectedBundles.add(b)
                    originalizeSearchResultsImpl(buildMergedSearchBundleImpl(collectedBundles, cleanQuery), cleanQuery).also { lastEmittedBundle = it }
                }
                if (merged.tracks.isNotEmpty() || merged.playlists.isNotEmpty()) send(Result.success(merged))
            }
        })
        add(launch(Dispatchers.IO) {
            withTimeoutOrNull(3800L) { runCatching { fetchSoundCloud(cleanQuery) }.getOrNull() }?.let { b ->
                val merged = mutex.withLock {
                    collectedBundles.add(b)
                    originalizeSearchResultsImpl(buildMergedSearchBundleImpl(collectedBundles, cleanQuery), cleanQuery).also { lastEmittedBundle = it }
                }
                if (merged.tracks.isNotEmpty() || merged.playlists.isNotEmpty()) send(Result.success(merged))
            }
        })
        add(launch(Dispatchers.IO) {
            withTimeoutOrNull(3500L) { runCatching { fetchJioSaavn(cleanQuery) }.getOrNull() }?.let { b ->
                val merged = mutex.withLock {
                    collectedBundles.add(b)
                    originalizeSearchResultsImpl(buildMergedSearchBundleImpl(collectedBundles, cleanQuery), cleanQuery).also { lastEmittedBundle = it }
                }
                if (merged.tracks.isNotEmpty() || merged.playlists.isNotEmpty()) send(Result.success(merged))
            }
        })
        add(launch(Dispatchers.IO) {
            withTimeoutOrNull(3600L) { runCatching { fetchArchive(cleanQuery) }.getOrNull() }?.let { b ->
                val merged = mutex.withLock {
                    collectedBundles.add(b)
                    originalizeSearchResultsImpl(buildMergedSearchBundleImpl(collectedBundles, cleanQuery), cleanQuery).also { lastEmittedBundle = it }
                }
                if (merged.tracks.isNotEmpty() || merged.playlists.isNotEmpty()) send(Result.success(merged))
            }
        })
        add(launch(Dispatchers.IO) {
            withTimeoutOrNull(3200L) { runCatching { fetchCcMixter(cleanQuery) }.getOrNull() }?.let { b ->
                val merged = mutex.withLock {
                    collectedBundles.add(b)
                    originalizeSearchResultsImpl(buildMergedSearchBundleImpl(collectedBundles, cleanQuery), cleanQuery).also { lastEmittedBundle = it }
                }
                if (merged.tracks.isNotEmpty() || merged.playlists.isNotEmpty()) send(Result.success(merged))
            }
        })
        add(launch(Dispatchers.IO) {
            withTimeoutOrNull(3200L) { runCatching { fetchHearthis(cleanQuery) }.getOrNull() }?.let { b ->
                val merged = mutex.withLock {
                    collectedBundles.add(b)
                    originalizeSearchResultsImpl(buildMergedSearchBundleImpl(collectedBundles, cleanQuery), cleanQuery).also { lastEmittedBundle = it }
                }
                if (merged.tracks.isNotEmpty() || merged.playlists.isNotEmpty()) send(Result.success(merged))
            }
        })
        add(launch(Dispatchers.IO) {
            withTimeoutOrNull(3500L) { runCatching { fetchBandcamp(cleanQuery) }.getOrNull() }?.let { b ->
                val merged = mutex.withLock {
                    collectedBundles.add(b)
                    originalizeSearchResultsImpl(buildMergedSearchBundleImpl(collectedBundles, cleanQuery), cleanQuery).also { lastEmittedBundle = it }
                }
                if (merged.tracks.isNotEmpty() || merged.playlists.isNotEmpty()) send(Result.success(merged))
            }
        })
    }

    jobs.forEach { it.join() }

    var finalBundle = lastEmittedBundle
    if (isBlankDiscovery && finalBundle != null && finalBundle.tracks.isNotEmpty()) {
        val enriched = enrichDiscoveryArtwork(finalBundle, resortTrending = true)
        if (enriched != finalBundle) {
            finalBundle = enriched
            send(Result.success(enriched))
        }
    }
    val bundleToCache = finalBundle
    if (bundleToCache == null && collectedBundles.isEmpty()) {
        send(
            Result.failure(
                IllegalStateException("Tidak dapat terhubung ke layanan musik online. Periksa koneksi internet Anda.")
            )
        )
    } else if (bundleToCache != null && bundleToCache.tracks.isNotEmpty()) {
        val hasYouTube = bundleToCache.tracks.any { OnlinePlatform.fromTrack(it) == OnlinePlatform.YOUTUBE }
        if (hasYouTube) {
            searchCache[cacheKey] = OnlineStreamRepository.CachedSearchEntry(System.currentTimeMillis(), bundleToCache)
        }
    }
}

internal suspend fun OnlineStreamRepository.searchUnifiedImpl(
    query: String,
    includeJioSaavn: Boolean = true
): Result<OnlineSearchResultBundle> = withContext(Dispatchers.IO) {
    val cleanQuery = query.trim()
    val cacheKey = if (includeJioSaavn) cleanQuery.lowercase() else "${cleanQuery.lowercase()}|no_saavn"
    val cached = searchCache[cacheKey]
    val now = System.currentTimeMillis()
    if (cached != null && now - cached.timestampMs < 3 * 60_000L) {
        return@withContext Result.success(
            if (cleanQuery.isBlank()) banIndianFromDiscoveryBundleImpl(cached.bundle)
            else cached.bundle
        )
    }

    coroutineScope {
        val bundles = listOfNotNull(
            async { withTimeoutOrNull(3800L) { runCatching { fetchArchive(cleanQuery) }.getOrNull() } },
            if (includeJioSaavn) {
                async { withTimeoutOrNull(3400L) { runCatching { fetchJioSaavn(cleanQuery) }.getOrNull() } }
            } else null,
            async { withTimeoutOrNull(3200L) { runCatching { fetchCcMixter(cleanQuery) }.getOrNull() } },
            async { withTimeoutOrNull(3400L) { runCatching { fetchAudius(cleanQuery) }.getOrNull() } },
            async { withTimeoutOrNull(3200L) { runCatching { fetchHearthis(cleanQuery) }.getOrNull() } },
            async { withTimeoutOrNull(3400L) { runCatching { fetchBandcamp(cleanQuery) }.getOrNull() } },
            async { withTimeoutOrNull(3600L) { runCatching { fetchSoundCloud(cleanQuery) }.getOrNull() } },
            async { withTimeoutOrNull(7500L) { runCatching { fetchYouTube(cleanQuery) }.getOrNull() } }
        ).awaitAll().filterNotNull()

        if (bundles.isEmpty()) {
            return@coroutineScope Result.failure(
                IllegalStateException("Tidak dapat terhubung ke layanan musik online. Periksa koneksi internet Anda.")
            )
        }

        val mergedBundle = buildMergedSearchBundleImpl(bundles, cleanQuery)
        val resultBundle = if (cleanQuery.isBlank()) {
            banIndianFromDiscoveryBundleImpl(
                enrichDiscoveryArtwork(mergedBundle, resortTrending = true)
            )
        } else {
            originalizeSearchResultsImpl(mergedBundle, cleanQuery)
        }
        if (resultBundle.tracks.isNotEmpty()) {
            val hasYouTube = resultBundle.tracks.any { OnlinePlatform.fromTrack(it) == OnlinePlatform.YOUTUBE }
            if (hasYouTube) {
                searchCache[cacheKey] = OnlineStreamRepository.CachedSearchEntry(System.currentTimeMillis(), resultBundle)
            }
        }
        Result.success(resultBundle)
    }
}

/**
 * Online Home (remade 2026-12-28). One simple path, no reranking:
 *
 * 1. [OnlineStreamHelpers.buildTasteHomeQueries] turns the Taste
 *    selection into explicit YouTube Music queries. Global genres
 *    and artists query in English with a global locale, Indonesian
 *    genres and artists query in Indonesian. Taste set means only
 *    Taste queries run: no global or Indonesian filler shelves are
 *    mixed in, so Pop alone shows English/global pop only.
 * 2. Taste queries are YouTube Music Songs search only. With no
 *    Taste, the sources are the official Charts page (global,
 *    then Indonesia); a chart that fails or survives filtering
 *    too thinly falls back to the previous search queries, and
 *    that fallback bundle is never cached. There is no
 *    regular-YouTube or other-platform fallback on the home, and
 *    the local library never personalizes it.
 * 3. Results keep YouTube Music's own order, interleaved round
 *    robin across queries so every Taste pick is represented near
 *    the top. No hype score, genre-text match, or trending resort
 *    can promote an unrelated old song or album filler.
 * 4. Only original songs survive: remix/cover/live/karaoke and
 *    other variants, compilations, kids/novelty, generic beats,
 *    banned Indian discovery tracks, and non-song album filler
 *    (skit/speech/intro/outro) are filtered here and again in
 *    [filterOutDislikedBundleImpl] for cached bundles.
 *
 * A cached bundle (memory, then disk) paints first; a fresh
 * complete bundle skips the refresh. Fresh results emit as soon
 * as the first source lands, again when the plan completes, and
 * again after artwork enrichment. A partial paint without the
 * first source is never emitted, because first-paint order is
 * frozen in the ViewModel.
 */
internal fun OnlineStreamRepository.searchDiscoveryStreamingImpl(
    favoriteGenres: List<String>,
    favoriteArtists: List<String>,
    dislikedIds: Set<String> = emptySet(),
    dislikedIdentityKeys: Set<String> = emptySet(),
    forceRefresh: Boolean = false
): Flow<Result<OnlineSearchResultBundle>> = channelFlow {
    val plan = OnlineStreamHelpers.buildTasteHomeQueries(
        favoriteGenres, favoriteArtists
    )
    val personalized = favoriteGenres.any { it.isNotBlank() } ||
        favoriteArtists.any { it.isNotBlank() }
    // v2: bundles cached by the old reranked Taste path must not
    // repaint the home after this remake. v3: no-Taste home now
    // reads the official Charts page. v4: song-chart-only plus
    // source sections; a v3 bundle is the mixed, Indian/cover-
    // carrying home seen on device 2026-12-28 and must not repaint.
    val cacheKey = if (personalized) {
        "yt-taste-v4|" + plan.joinToString("|") {
            it.query.lowercase() + if (it.globalLocale) "@en" else "@id"
        }
    } else "yt-home-v4"
    // Paint first, refresh behind it. A fresh complete bundle
    // (official charts delivered) younger than the TTL needs no
    // refresh at all: reopening the home used to refetch charts,
    // fallback searches and artwork enrichment every single time,
    // even seconds after the same bundle had painted. A fallback
    // bundle paints too but always refreshes, so the chart is
    // retried. The disk copy makes the same paint survive process
    // death, which the in-memory map never did.
    val cached = searchCache[cacheKey]
        ?: readHomeDiskCache(cacheKey)?.let { disk ->
            OnlineStreamRepository.CachedSearchEntry(
                disk.timestampMs, disk.bundle, disk.homeComplete
            ).also { searchCache[cacheKey] = it }
        }
    if (cached != null && cached.bundle.tracks.isNotEmpty()) {
        send(Result.success(
            filterOutDislikedBundleImpl(cached.bundle, dislikedIds, dislikedIdentityKeys)
        ))
        val fresh = System.currentTimeMillis() - cached.timestampMs < 30 * 60_000L
        if (fresh && cached.homeComplete && !forceRefresh) return@channelFlow
    }

    fun present(
        bundlesByQuery: List<Pair<Int, List<TrackEntity>>>
    ): OnlineSearchResultBundle {
        val ordered = bundlesByQuery.sortedBy { it.first }
        val bundles = ordered.map { it.second }
        val tracks = mutableListOf<TrackEntity>()
        val seenUris = mutableSetOf<String>()
        val seenTitles = mutableSetOf<String>()
        // Accepted tracks per source, in source order, so shelves
        // keep global and Indonesian (or each Taste pick) separate
        // under honest labels instead of slicing one mixed list.
        val acceptedBySource = mutableMapOf<Int, MutableList<TrackEntity>>()
        fun accept(track: TrackEntity, sourceIndex: Int) {
            if (track.durationMs != 0L &&
                track.durationMs !in 60_000L..600_000L
            ) return
            if (OnlineStreamRepository.isNonOriginalDiscoveryTrack(track) ||
                OnlineStreamRepository.isBannedIndianDiscoveryTrack(track) ||
                OnlineStreamRepository.isChildrensOrNoveltyTrack(track) ||
                OnlineStreamRepository.isGenericBackgroundBeatTrack(track)
            ) return
            // One copy of a title on the home: the same song by a
            // cover singer (Pulung by Denny Caknan and by a cover
            // artist, both seen 2026-12-28) is a duplicate here,
            // and the first, chart-ordered copy wins.
            val titleKey = MetadataParser.normalize(track.title)
            if (titleKey.isBlank() ||
                !seenUris.add(track.uriString) ||
                !seenTitles.add(titleKey)
            ) return
            tracks.add(track)
            acceptedBySource.getOrPut(sourceIndex) { mutableListOf() }
                .add(track)
        }
        if (personalized) {
            // Round robin: every Taste pick is represented near
            // the top, in YouTube Music's own order per query.
            val maxSize = bundles.maxOfOrNull { it.size } ?: 0
            for (index in 0 until maxSize) {
                for ((sourceIndex, bundle) in ordered) {
                    bundle.getOrNull(index)?.let { accept(it, sourceIndex) }
                }
            }
        } else {
            // No Taste: global trending first, Indonesian
            // shelves after. Interleaving would put an
            // Indonesian song in Featured and mix the shelves
            // the labels promise to keep separate.
            for ((sourceIndex, bundle) in ordered) {
                for (track in bundle) accept(track, sourceIndex)
            }
        }
        val sections = ordered.mapNotNull { (sourceIndex, _) ->
            val sectionTracks = acceptedBySource[sourceIndex].orEmpty()
            val label = plan.getOrNull(sourceIndex)?.label.orEmpty()
            if (sectionTracks.isEmpty() || label.isBlank()) null
            else OnlineHomeSection(label, sectionTracks)
        }
        return OnlineSearchResultBundle(tracks, emptyList(), sections)
    }

    val mutex = Mutex()
    val collected = mutableListOf<Pair<Int, List<TrackEntity>>>()
    var lastEmitted: OnlineSearchResultBundle? = null
    var earlyEmitted = false
    suspend fun emitCollected() {
        val merged = mutex.withLock {
            present(collected.toList()).also { lastEmitted = it }
        }
        if (merged.tracks.isNotEmpty()) {
            send(Result.success(
                filterOutDislikedBundleImpl(merged, dislikedIds, dislikedIdentityKeys)
            ))
        }
    }
    // First fresh paint as soon as the first source (global chart,
    // or the first Taste pick) lands, instead of waiting out the
    // whole plan or a fixed 2.5 s. A partial paint without source
    // zero is never emitted: the ViewModel freezes first-paint
    // order, so an Indonesian-only or second-pick-only paint used
    // to own Featured for the whole session (the ngawur first home
    // that only a restart fixed).
    suspend fun emitEarlyIfFirstSourceLanded() {
        val shouldEmit = mutex.withLock {
            val landed = collected.any { it.first == 0 }
            if (landed && !earlyEmitted) {
                earlyEmitted = true
                true
            } else false
        }
        if (shouldEmit) emitCollected()
    }

    // Charts sources that actually delivered; a fallback-only
    // bundle is cached for instant paint but marked incomplete,
    // so the next home open still retries the official chart.
    val chartSources = plan.count { it.chartCountry != null }
    val chartDelivered = AtomicInteger(0)
    val jobs = plan.mapIndexed { queryIndex, tasteQuery ->
        launch(Dispatchers.IO) {
            val chartCountry = tasteQuery.chartCountry
            val songs = if (chartCountry != null) {
                val chart = withTimeoutOrNull(6000L) {
                    runCatching {
                        fetchYouTubeMusicCharts(chartCountry)
                    }.getOrDefault(emptyList())
                }.orEmpty()
                // Accept the chart only when enough of it survives
                // the same discovery filters present() applies;
                // a music-video chart full of official-video
                // titles must not shrink the home.
                val usable = chart.count { track ->
                    (track.durationMs == 0L ||
                        track.durationMs in 60_000L..600_000L) &&
                        !OnlineStreamRepository.isNonOriginalDiscoveryTrack(track) &&
                        !OnlineStreamRepository.isBannedIndianDiscoveryTrack(track) &&
                        !OnlineStreamRepository.isChildrensOrNoveltyTrack(track) &&
                        !OnlineStreamRepository.isGenericBackgroundBeatTrack(track)
                }
                if (usable >= 20) {
                    chartDelivered.incrementAndGet()
                    chart
                } else {
                    // Chart failed or thin: previous search-based
                    // sources, in their established order.
                    coroutineScope {
                        tasteQuery.fallbackQueries.map { fallback ->
                            async {
                                withTimeoutOrNull(7500L) {
                                    runCatching {
                                        fetchYouTubeMusicSongs(
                                            fallback.query,
                                            globalLocale = fallback.globalLocale
                                        )
                                    }.getOrDefault(emptyList())
                                }.orEmpty()
                            }
                        }.awaitAll().flatten()
                    }
                }
            } else {
                withTimeoutOrNull(7500L) {
                    runCatching {
                        fetchYouTubeMusicSongs(
                            tasteQuery.query,
                            globalLocale = tasteQuery.globalLocale
                        )
                    }.getOrDefault(emptyList())
                }.orEmpty()
            }
            if (songs.isNotEmpty()) {
                mutex.withLock { collected.add(queryIndex to songs) }
            }
            emitEarlyIfFirstSourceLanded()
        }
    }
    jobs.joinAll()
    // Final paint only when it adds a source the early paint did
    // not have; re-emitting the identical bundle just churns the
    // list under the user's finger.
    val finalSources = mutex.withLock { collected.map { it.first }.toSet() }
    if (!earlyEmitted || finalSources.size > 1) {
        emitCollected()
    }

    val finalBundle = lastEmitted
    if (finalBundle == null || finalBundle.tracks.isEmpty()) {
        if (cached == null) {
            send(Result.failure(IllegalStateException(
                "Tidak dapat terhubung ke layanan musik online. Periksa koneksi internet Anda."
            )))
        }
        return@channelFlow
    }
    // Cache before enrichment, fallback bundles included: the
    // cache write used to sit behind up to ~7 s of artwork
    // lookups and was skipped entirely for fallback bundles, so
    // closing the app during enrichment (or a chart that kept
    // failing) meant the next open started from the network
    // again. homeComplete=false keeps the refresh-and-retry-chart
    // behaviour for fallback paints.
    val homeComplete = chartDelivered.get() >= chartSources
    searchCache[cacheKey] = OnlineStreamRepository.CachedSearchEntry(
        System.currentTimeMillis(), finalBundle, homeComplete
    )
    writeHomeDiskCache(cacheKey, finalBundle, homeComplete)
    // Artwork enrichment last, order preserved: it must never
    // reshuffle songs under the user's finger.
    val enrichedRaw = runCatching {
        enrichDiscoveryArtwork(finalBundle, resortTrending = false)
    }.getOrDefault(finalBundle)
    // Sections must carry the enriched copies, not stale
    // pre-enrichment artwork/metadata, in cache and emission alike.
    val enrichedByUri = enrichedRaw.tracks.associateBy { it.uriString }
    val enriched = enrichedRaw.copy(
        homeSections = enrichedRaw.homeSections.map { section ->
            section.copy(
                tracks = section.tracks.mapNotNull {
                    enrichedByUri[it.uriString]
                }
            )
        }.filter { it.tracks.isNotEmpty() }
    )
    if (enriched.tracks.isNotEmpty() && enriched != finalBundle) {
        searchCache[cacheKey] = OnlineStreamRepository.CachedSearchEntry(
            System.currentTimeMillis(), enriched, homeComplete
        )
        writeHomeDiskCache(cacheKey, enriched, homeComplete)
    }
    if (enriched != finalBundle) {
        send(Result.success(
            filterOutDislikedBundleImpl(enriched, dislikedIds, dislikedIdentityKeys)
        ))
    }
// flowOn: present(), the discovery filters and enrichment are
// CPU work over the whole bundle. Collected from viewModelScope
// they ran on the main thread and froze the home for about two
// seconds on open (device, 2026-12-28); the per-query fetches
// already run on IO inside.
}.flowOn(Dispatchers.Default)

internal fun OnlineStreamRepository.filterOutDislikedBundleImpl(
    bundle: OnlineSearchResultBundle,
    dislikedIds: Set<String>,
    dislikedIdentityKeys: Set<String>
): OnlineSearchResultBundle {
    // Discovery/home only: Indian songs and non-original variants
    // (remix/cover/live) never appear here, even from a bundle
    // cached before these bans. Explicit search does not pass
    // through this filter.
    val banned = banIndianFromDiscoveryBundleImpl(bundle)
    if (dislikedIds.isEmpty() && dislikedIdentityKeys.isEmpty()) return banned
    fun isDisliked(track: TrackEntity): Boolean {
        val idKey = OnlineStreamRepository.trueIdentityKeyOrNull(track)
        return track.stableId in dislikedIds ||
            track.uriString in dislikedIds ||
            (idKey != null && idKey in dislikedIdentityKeys)
    }
    return banned.copy(
        tracks = banned.tracks.filterNot(::isDisliked),
        homeSections = banned.homeSections.map { section ->
            section.copy(tracks = section.tracks.filterNot(::isDisliked))
        }.filter { it.tracks.isNotEmpty() }
    )
}

internal fun OnlineStreamRepository.banIndianFromDiscoveryBundleImpl(
    bundle: OnlineSearchResultBundle
): OnlineSearchResultBundle {
    fun banned(track: TrackEntity): Boolean =
        OnlineStreamRepository.isBannedIndianDiscoveryTrack(track) ||
            OnlineStreamRepository.isNonOriginalDiscoveryTrack(track) ||
            OnlineStreamRepository.isChildrensOrNoveltyTrack(track) ||
            OnlineStreamRepository.isGenericBackgroundBeatTrack(track) ||
            (track.durationMs != 0L && track.durationMs !in 60_000L..600_000L)
    // Same one-title rule as present(), applied again here so a
    // cached or artwork-enriched bundle cannot reintroduce a
    // cover copy of a title already on the home.
    val keptTracks = bundle.tracks.filterNot(::banned)
        .distinctBy { MetadataParser.normalize(it.title) }
    val keptUris = keptTracks.map { it.uriString }.toSet()
    return bundle.copy(
        tracks = keptTracks,
        playlists = bundle.playlists.filterNot { playlist ->
            playlist.platform == OnlinePlatform.JIOSAAVN ||
                OnlineStreamRepository.isIndianOrBollywoodText("${playlist.title} ${playlist.creator}")
        },
        homeSections = bundle.homeSections.map { section ->
            section.copy(
                tracks = section.tracks.filter { it.uriString in keptUris }
            )
        }.filter { it.tracks.isNotEmpty() }
    )
}
