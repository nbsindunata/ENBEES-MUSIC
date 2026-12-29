package com.example.data.lyrics

import android.content.Context
import android.net.Uri
import com.example.data.local.LyricsDao
import com.example.data.local.LyricsEntity
import com.example.data.local.TrackEntity
import com.example.repository.OnlineStreamRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.abs

sealed interface LyricsFetchResult {
    data class Success(val lyrics: LyricsEntity) : LyricsFetchResult
    data class Candidates(val options: List<LrcLibTrackDto>) : LyricsFetchResult
    data class Error(val message: String) : LyricsFetchResult
}

class LyricsRepository(
    private val context: Context,
    private val lyricsDao: LyricsDao,
    private val apiService: LrcLibApiService = LrcLibApiService.create()
) {
    private val fallbackClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    // Community index is small and changes rarely; cache it briefly
    // so automatic lyrics fetch does not refetch it for every song.
    @Volatile
    private var communityIndexCache: Pair<Long, String>? = null

    private val syntheticAlbumNames = setOf(
        "koleksi tunggal", "impor lokal", "musik online", "audius", "soundcloud",
        "internet archive", "hearthis", "ccmixter", "youtube", "jiosaavn", "bandcamp", "unknown album"
    )

    /**
     * Lyrics auto-saved by the old loose matcher (no "•2" marker) may be a
     * different song/version with the same title. They are refetched once
     * under the strict matcher; manual/imported/adjusted lyrics are never touched.
     */
    private fun isLegacyAutoLyrics(entity: LyricsEntity): Boolean {
        // Lyrics stretched at fetch time by the removed resync carry
        // this marker; refetch them raw once so only the local sync
        // engine (plus the manual offset) adjusts timing. If the
        // refetch finds nothing, the stored copy is kept as fallback.
        if (entity.syncedLyrics.contains("[re:EnbeesResync]")) return true
        val src = entity.source.trim()
        if (src.contains("•2") || src.contains("Adjusted", ignoreCase = true)) return false
        return src.startsWith("LRCLIB", ignoreCase = true) ||
            src.startsWith("YouLyPlus", ignoreCase = true) ||
            src.startsWith("Lyrics.ovh", ignoreCase = true)
    }

    private val versionMarkerPatterns: List<Pair<String, Regex>> = listOf(
        "remix" to Regex("\\bremix\\b", RegexOption.IGNORE_CASE),
        "cover" to Regex("\\bcover (by|version)\\b|[(\\[]cover\\b", RegexOption.IGNORE_CASE),
        "live" to Regex("[(\\[]live\\b|\\blive (version|at|session|recording)\\b|\\b- live\\b", RegexOption.IGNORE_CASE),
        "acoustic" to Regex("\\bacoustic version\\b|[(\\[]acoustic\\b", RegexOption.IGNORE_CASE),
        "karaoke" to Regex("\\bkaraoke\\b", RegexOption.IGNORE_CASE),
        "instrumental" to Regex("\\binstrumental\\b", RegexOption.IGNORE_CASE),
        "spedup" to Regex("\\bsped ?up\\b", RegexOption.IGNORE_CASE),
        "slowed" to Regex("\\bslowed\\b", RegexOption.IGNORE_CASE),
        "nightcore" to Regex("\\bnightcore\\b", RegexOption.IGNORE_CASE),
        "reverb" to Regex("\\breverb\\b", RegexOption.IGNORE_CASE),
        "mashup" to Regex("\\bmashup\\b", RegexOption.IGNORE_CASE),
        "extended" to Regex("\\bextended (mix|version)\\b", RegexOption.IGNORE_CASE)
    )

    private fun versionMarkersOf(text: String): Set<String> =
        versionMarkerPatterns.filter { it.second.containsMatchIn(text) }
            .map { it.first }.toSet()

    /** Manual, imported and previously adjusted lyrics are the user's own; never touched. */
    private fun isUserLyrics(entity: LyricsEntity): Boolean {
        val src = entity.source
        return src.contains("Manual", ignoreCase = true) ||
            src.contains(EnbeesLyricsCommunity.SOURCE_LABEL, ignoreCase = true) ||
            src.contains("File .LRC", ignoreCase = true) ||
            src.contains("AI", ignoreCase = true) ||
            src.contains("Adjusted", ignoreCase = true) ||
            src.contains("Sync", ignoreCase = true)
    }

    /**
     * Synced lyrics only fit when the version matches: a remix with a
     * longer intro must not get the original's timing (lyrics run
     * during the intro), and the original must not get a remix's.
     * Same-marker versions also need a known, close duration.
     */
    private fun lyricsVersionMatches(
        track: TrackEntity,
        candidateTitle: String,
        candidateAlbum: String,
        candidateDurationSec: Double?
    ): Boolean {
        val trackMarkers = versionMarkersOf("${track.title} ${track.album}")
        val candidateMarkers = versionMarkersOf("$candidateTitle $candidateAlbum")
        if (trackMarkers != candidateMarkers) return false
        if (trackMarkers.isNotEmpty()) {
            val trackDurSec = track.durationMs / 1000.0
            if (trackDurSec <= 0.0 || candidateDurationSec == null ||
                candidateDurationSec <= 0.0 ||
                abs(candidateDurationSec - trackDurSec) > 20.0
            ) {
                return false
            }
        }
        return true
    }

    /**
     * A lyrics result only counts as this song when the title really
     * matches AND the artist is confirmed, or the title is exact with a
     * near-identical duration. Same-title songs by other artists and
     * live/remix versions with very different durations are rejected
     * instead of being saved and shown against the wrong vocal.
     */
    private fun isPlausibleLyricsMatch(
        expectedTitle: String,
        expectedArtists: List<String>,
        candidateTitle: String,
        candidateArtist: String,
        expectedDurationSec: Double,
        candidateDurationSec: Double?
    ): Boolean {
        val expectedTitleTokens = OnlineStreamRepository.tokenizeForMatch(expectedTitle)
        if (expectedTitleTokens.isEmpty() || candidateTitle.isBlank()) return false
        val titleSim = OnlineStreamRepository.tokenOverlapScore(
            expectedTitleTokens,
            OnlineStreamRepository.tokenizeForMatch(candidateTitle)
        )
        if (titleSim < 0.60) return false

        val candidateArtistTokens = OnlineStreamRepository.tokenizeForMatch(candidateArtist)
        val artistSim = expectedArtists
            .filter { it.isNotBlank() }
            .maxOfOrNull { expected ->
                OnlineStreamRepository.tokenOverlapScore(
                    OnlineStreamRepository.tokenizeForMatch(expected),
                    candidateArtistTokens
                )
            } ?: 0.0
        val artistConfirmed = candidateArtist.isNotBlank() && artistSim >= 0.34

        val durationDiff = if (expectedDurationSec > 0.0 &&
            candidateDurationSec != null && candidateDurationSec > 0.0
        ) {
            abs(candidateDurationSec - expectedDurationSec)
        } else {
            null
        }
        if (durationDiff != null && durationDiff > 60.0) return false
        if (!artistConfirmed &&
            !(titleSim >= 0.99 && durationDiff != null && durationDiff <= 12.0)
        ) {
            return false
        }
        if (durationDiff != null && durationDiff > 30.0 &&
            !(titleSim >= 0.99 && artistSim >= 0.99)
        ) {
            return false
        }
        return true
    }

    /** Synced lines running far past the track end mean a wrong version. */
    private fun syncedTimingPlausible(synced: String, trackDurationSec: Double): Boolean {
        if (synced.isBlank() || trackDurationSec <= 0.0) return true
        val lines = LrcParser.parseSyncedLrc(synced)
        if (lines.isEmpty()) return false
        val lastMs = lines.maxOf { it.endTimeMs ?: it.timeMs }
        return lastMs <= (trackDurationSec * 1000.0 + 20_000.0)
    }

    fun observeLyrics(trackUri: String): Flow<LyricsEntity?> =
        lyricsDao.observeLyricsForTrack(trackUri)

    suspend fun hasSavedLyrics(trackUri: String): Boolean = withContext(Dispatchers.IO) {
        val existing = lyricsDao.getLyricsForTrack(trackUri)
        existing != null &&
            (existing.syncedLyrics.isNotBlank() || existing.plainLyrics.isNotBlank()) &&
            !isLegacyAutoLyrics(existing)
    }

    /**
     * Auto lyrics saved for a versioned track (remix/cover/live) may
     * carry the original's timing; they do not count as saved, so the
     * strict version-aware refetch runs. User lyrics always count.
     */
    suspend fun hasSavedLyrics(track: TrackEntity): Boolean = withContext(Dispatchers.IO) {
        val existing = lyricsDao.getLyricsForTrack(track.uriString)
        if (existing == null ||
            (existing.syncedLyrics.isBlank() && existing.plainLyrics.isBlank()) ||
            isLegacyAutoLyrics(existing)
        ) {
            return@withContext false
        }
        if (isUserLyrics(existing)) return@withContext true
        versionMarkersOf("${track.title} ${track.album}").isEmpty()
    }

    /**
     * Moderated community revision from the public Enbees lyrics
     * repository. Reading is anonymous (raw files, no token anywhere
     * in the app); the entry must still pass the same strict title,
     * artist, duration and version matching as every other source,
     * so a wrong or vandalised index entry cannot relabel a song.
     */
    private fun fetchCommunityCandidate(
        track: TrackEntity,
        expectedTitle: String,
        expectedArtists: List<String>
    ): LrcLibTrackDto? {
        val trackDurSec = track.durationMs / 1000.0
        val cachedIndex = communityIndexCache
            ?.takeIf { System.currentTimeMillis() - it.first < 10 * 60 * 1000L }
            ?.second
        val indexBody = cachedIndex ?: runCatching {
            val req = Request.Builder()
                .url(EnbeesLyricsCommunity.INDEX_URL)
                .header("User-Agent", "EnbeesMusic/1.1 (Android Hi-Res Player)")
                .get()
                .build()
            fallbackClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()?.also { body ->
            communityIndexCache = System.currentTimeMillis() to body
        } ?: return null

        val entries = runCatching {
            val root = JSONObject(indexBody)
            val array: JSONArray = root.optJSONArray("entries") ?: JSONArray()
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    add(
                        EnbeesLyricsCommunity.IndexEntry(
                            title = item.optString("title"),
                            artist = item.optString("artist"),
                            album = item.optString("album"),
                            durationSec = item.optDouble("durationSec")
                                .takeIf { !it.isNaN() && it > 0.0 },
                            file = item.optString("file")
                        )
                    )
                }
            }
        }.getOrNull().orEmpty()

        val entry = entries.firstOrNull { candidate ->
            EnbeesLyricsCommunity.matchesTrack(
                trackTitle = expectedTitle,
                trackArtist = expectedArtists.firstOrNull().orEmpty()
                    .ifBlank { track.artist },
                trackAlbum = track.album,
                trackDurationSec = trackDurSec,
                entry = candidate
            ) && isPlausibleLyricsMatch(
                expectedTitle = expectedTitle,
                expectedArtists = expectedArtists,
                candidateTitle = candidate.title,
                candidateArtist = candidate.artist,
                expectedDurationSec = trackDurSec,
                candidateDurationSec = candidate.durationSec
            ) && lyricsVersionMatches(
                track, candidate.title, candidate.album, candidate.durationSec
            )
        } ?: return null

        val fileUrl = EnbeesLyricsCommunity.rawFileUrl(entry.file) ?: return null
        val synced = runCatching {
            val req = Request.Builder()
                .url(fileUrl)
                .header("User-Agent", "EnbeesMusic/1.1 (Android Hi-Res Player)")
                .get()
                .build()
            fallbackClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()?.trim().orEmpty()
        if (synced.isBlank() || !syncedTimingPlausible(synced, trackDurSec)) return null

        return LrcLibTrackDto(
            trackName = entry.title,
            artistName = entry.artist,
            albumName = entry.album.ifBlank { null },
            duration = entry.durationSec,
            plainLyrics = null,
            syncedLyrics = synced,
            sourceLabel = EnbeesLyricsCommunity.SOURCE_LABEL
        )
    }

    suspend fun autoFetchOnlineForTrack(
        track: TrackEntity,
        preferredArtist: String? = null,
        preferredTitle: String? = null
    ): LyricsEntity? = withContext(Dispatchers.IO) {
        val existing = lyricsDao.getLyricsForTrack(track.uriString)
        val legacyExisting = existing?.takeIf {
            (it.syncedLyrics.isNotBlank() || it.plainLyrics.isNotBlank()) &&
                (isLegacyAutoLyrics(it) ||
                    (!isUserLyrics(it) &&
                        versionMarkersOf("${track.title} ${track.album}").isNotEmpty()))
        }
        if (existing != null && legacyExisting == null &&
            (existing.syncedLyrics.isNotBlank() || existing.plainLyrics.isNotBlank())
        ) {
            return@withContext existing
        }

        val isOnlineTrack = track.uriString.startsWith("http", ignoreCase = true) ||
            track.folderName.startsWith("ONLINE:", ignoreCase = true)

        val candidatePairs = buildList {
            if (!preferredTitle.isNullOrBlank()) {
                add(preferredArtist.orEmpty().trim() to preferredTitle.trim())
            }
            addAll(OnlineStreamRepository.buildCleanSearchCandidates(track.title, track.artist))
        }.distinctBy { "${it.first.lowercase()}|${it.second.lowercase()}" }

        val validAlbum = if (isOnlineTrack || track.album.trim().lowercase() in syntheticAlbumNames) {
            null
        } else {
            track.album.trim().takeIf { it.isNotBlank() }
        }
        val trackDurSec = track.durationMs / 1000.0
        val expectedTitle = preferredTitle?.takeIf { it.isNotBlank() }
            ?: OnlineStreamRepository.cleanRawTrackTitle(track.title)
        val expectedArtists = (candidatePairs.map { it.first } + track.artist)
            .filter { it.isNotBlank() }.distinct()
        var plainOnlyFallback: LyricsEntity? = null

        // 0. Moderated community revision wins automatic fetch: it was
        // hand-checked against this title, artist and duration. The
        // manual Fetch flow still shows it as a choice beside the
        // other online sources instead of applying it silently.
        val community = fetchCommunityCandidate(track, expectedTitle, expectedArtists)
        if (community != null && !community.syncedLyrics.isNullOrBlank()) {
            val entity = LyricsEntity(
                trackUri = track.uriString,
                plainLyrics = "",
                syncedLyrics = community.syncedLyrics,
                source = "${EnbeesLyricsCommunity.SOURCE_LABEL} •2"
            )
            lyricsDao.saveLyrics(entity)
            return@withContext entity
        }

        // 0b. Priority: YouLyPlus / LyricsPlus word-by-word karaoke lyrics
        for ((candArtist, candTitle) in candidatePairs) {
            if (candTitle.isBlank()) continue
            val durationSec = (track.durationMs / 1000L).toInt().takeIf { it > 0 }
            val youly = fetchYouLyPlusLyrics(
                title = candTitle,
                artist = candArtist,
                album = validAlbum,
                durationSec = durationSec
            )
            if (youly != null && (youly.syncedElrc.isNotBlank() || youly.plainLyrics.isNotBlank())) {
                val metadataOk = if (youly.metadataTitle.isNotBlank() || youly.metadataArtist.isNotBlank()) {
                    isPlausibleLyricsMatch(
                        expectedTitle = expectedTitle,
                        expectedArtists = expectedArtists,
                        candidateTitle = youly.metadataTitle.ifBlank { candTitle },
                        candidateArtist = youly.metadataArtist,
                        expectedDurationSec = trackDurSec,
                        candidateDurationSec = youly.metadataDurationSec
                    )
                } else {
                    candArtist.isNotBlank()
                }
                if (metadataOk &&
                    lyricsVersionMatches(
                        track,
                        youly.metadataTitle.ifBlank { candTitle },
                        "",
                        youly.metadataDurationSec
                    ) &&
                    syncedTimingPlausible(youly.syncedElrc, trackDurSec)
                ) {
                    val entity = LyricsEntity(
                        trackUri = track.uriString,
                        plainLyrics = youly.plainLyrics,
                        syncedLyrics = youly.syncedElrc,
                        source = "${youly.sourceLabel} •2"
                    )
                    if (youly.syncedElrc.isNotBlank()) {
                        lyricsDao.saveLyrics(entity)
                        return@withContext entity
                    }
                    if (plainOnlyFallback == null) plainOnlyFallback = entity
                }
            }
        }

        // 1. Exact /api/get attempts for known (artist, title) pairs
        for ((candArtist, candTitle) in candidatePairs) {
            if (candArtist.isBlank() || candTitle.isBlank()) continue
            val exact = runCatching {
                apiService.getLyrics(
                    trackName = candTitle,
                    artistName = candArtist,
                    albumName = validAlbum,
                    durationSeconds = (track.durationMs / 1000L).toInt().takeIf { it > 0 }
                )
            }.getOrNull()

            if (exact != null && (!exact.syncedLyrics.isNullOrBlank() || !exact.plainLyrics.isNullOrBlank()) &&
                isPlausibleLyricsMatch(
                    expectedTitle = expectedTitle,
                    expectedArtists = expectedArtists,
                    candidateTitle = exact.trackName.orEmpty().ifBlank { candTitle },
                    candidateArtist = exact.artistName.orEmpty(),
                    expectedDurationSec = trackDurSec,
                    candidateDurationSec = exact.duration
                ) &&
                lyricsVersionMatches(
                    track,
                    exact.trackName.orEmpty().ifBlank { candTitle },
                    exact.albumName.orEmpty(),
                    exact.duration
                ) &&
                syncedTimingPlausible(exact.syncedLyrics.orEmpty(), trackDurSec)
            ) {
                val entity = LyricsEntity(
                    trackUri = track.uriString,
                    plainLyrics = exact.plainLyrics.orEmpty(),
                    syncedLyrics = exact.syncedLyrics.orEmpty(),
                    source = "LRCLIB •2"
                )
                if (!exact.syncedLyrics.isNullOrBlank()) {
                    lyricsDao.saveLyrics(entity)
                    return@withContext entity
                }
                if (plainOnlyFallback == null) plainOnlyFallback = entity
            }
        }

        // 2. Fuzzy /api/search across candidate queries (artist + title, then title-only)
        val queries = candidatePairs
            .map { (a, t) -> listOf(a, t).filter { it.isNotBlank() }.joinToString(" ").trim() }
            .filter { it.isNotBlank() }
            .distinct()

        for (query in queries) {
            val bestCandidate = runCatching {
                val results = apiService.searchLyrics(query)
                    .filter { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
                if (results.isEmpty()) return@runCatching null

                val refTitleTokens = OnlineStreamRepository.tokenizeForMatch(expectedTitle)

                results
                    .mapNotNull { cand ->
                        val candTitle = cand.trackName.orEmpty()
                        val candArtist = cand.artistName.orEmpty()
                        if (!isPlausibleLyricsMatch(
                                expectedTitle = expectedTitle,
                                expectedArtists = expectedArtists,
                                candidateTitle = candTitle,
                                candidateArtist = candArtist,
                                expectedDurationSec = trackDurSec,
                                candidateDurationSec = cand.duration
                            ) ||
                            !lyricsVersionMatches(
                                track, candTitle, cand.albumName.orEmpty(), cand.duration
                            ) ||
                            !syncedTimingPlausible(cand.syncedLyrics.orEmpty(), trackDurSec)
                        ) {
                            return@mapNotNull null
                        }
                        val titleSim = OnlineStreamRepository.tokenOverlapScore(
                            refTitleTokens,
                            OnlineStreamRepository.tokenizeForMatch(candTitle)
                        )
                        val candArtistTokens = OnlineStreamRepository.tokenizeForMatch(candArtist)
                        val artistSim = expectedArtists.maxOfOrNull { a ->
                            OnlineStreamRepository.tokenOverlapScore(
                                OnlineStreamRepository.tokenizeForMatch(a),
                                candArtistTokens
                            )
                        } ?: 0.0
                        val durScore = cand.duration?.let { d ->
                            if (trackDurSec > 0) {
                                val diff = abs(d - trackDurSec)
                                when {
                                    diff <= 5.0 -> 2.0
                                    diff <= 12.0 -> 1.2
                                    diff <= 25.0 -> 0.4
                                    diff <= 45.0 -> -0.8
                                    else -> -2.0
                                }
                            } else 0.0
                        } ?: 0.0

                        val score = (titleSim * 3.0) +
                            (artistSim * 2.5) +
                            (if (!cand.syncedLyrics.isNullOrBlank()) 1.2 else 0.0) +
                            durScore
                        score to cand
                    }
                    .maxByOrNull { it.first }
                    ?.second
            }.getOrNull()

            if (bestCandidate != null) {
                val entity = LyricsEntity(
                    trackUri = track.uriString,
                    plainLyrics = bestCandidate.plainLyrics.orEmpty(),
                    syncedLyrics = bestCandidate.syncedLyrics.orEmpty(),
                    source = "LRCLIB •2"
                )
                if (!bestCandidate.syncedLyrics.isNullOrBlank()) {
                    lyricsDao.saveLyrics(entity)
                    return@withContext entity
                }
                if (plainOnlyFallback == null) plainOnlyFallback = entity
            }
        }

        // 3. Fallback: lyrics.ovh plain lyrics for online or local tracks with artist + title.
        // Plain text has no version timing, but a variant track only
        // gets lyrics whose version matches, so skip it there.
        for ((candArtist, candTitle) in candidatePairs) {
            if (versionMarkersOf("${track.title} ${track.album}").isNotEmpty()) break
            if (candArtist.isBlank() || candTitle.isBlank()) continue
            val plain = fetchLyricsOvh(candArtist, candTitle)
            if (!plain.isNullOrBlank()) {
                val entity = LyricsEntity(
                    trackUri = track.uriString,
                    plainLyrics = plain.trim(),
                    syncedLyrics = "",
                    source = "Lyrics.ovh •2"
                )
                if (plainOnlyFallback == null) plainOnlyFallback = entity
                break
            }
        }

        val fallback = plainOnlyFallback
        if (fallback != null) {
            lyricsDao.saveLyrics(fallback)
            return@withContext fallback
        }
        // Strict refetch found nothing better. Old auto lyrics are only
        // kept when they can plausibly fit this version; wrong-version
        // timing (original lyrics on a remix) is removed instead of
        // running during the intro. User lyrics never reach here.
        if (legacyExisting != null &&
            versionMarkersOf("${track.title} ${track.album}").isNotEmpty()
        ) {
            lyricsDao.deleteLyrics(track.uriString)
            null
        } else {
            legacyExisting
        }
    }

    suspend fun fetchOnlineForTrack(
        track: TrackEntity,
        preferredArtist: String? = null,
        preferredTitle: String? = null
    ): LyricsFetchResult = withContext(Dispatchers.IO) {
        val isOnlineTrack = track.uriString.startsWith("http", ignoreCase = true) ||
            track.folderName.startsWith("ONLINE:", ignoreCase = true)

        val candidatePairs = buildList {
            if (!preferredTitle.isNullOrBlank()) {
                add(preferredArtist.orEmpty().trim() to preferredTitle.trim())
            }
            addAll(OnlineStreamRepository.buildCleanSearchCandidates(track.title, track.artist))
        }.distinctBy { "${it.first.lowercase()}|${it.second.lowercase()}" }

        val validAlbum = if (isOnlineTrack || track.album.trim().lowercase() in syntheticAlbumNames) {
            null
        } else {
            track.album.trim().takeIf { it.isNotBlank() }
        }
        val trackDurSec = track.durationMs / 1000.0
        val expectedTitle = preferredTitle?.takeIf { it.isNotBlank() }
            ?: OnlineStreamRepository.cleanRawTrackTitle(track.title)
        val expectedArtists = (candidatePairs.map { it.first } + track.artist)
            .filter { it.isNotBlank() }.distinct()

        // 0. A moderated community revision is offered as a choice
        // beside the other online candidates, never forced: the user
        // picks Revisi Enbees Music or an LRCLIB result themselves.
        val community = fetchCommunityCandidate(track, expectedTitle, expectedArtists)
        if (community != null) {
            val query = candidatePairs.firstOrNull()
                ?.let { (a, t) -> listOf(a, t).filter { it.isNotBlank() }.joinToString(" ") }
                .orEmpty()
            val others = if (query.isBlank()) {
                emptyList()
            } else {
                runCatching {
                    apiService.searchLyrics(query)
                        .filter { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
                        .filter { cand ->
                            isPlausibleLyricsMatch(
                                expectedTitle = expectedTitle,
                                expectedArtists = expectedArtists,
                                candidateTitle = cand.trackName.orEmpty(),
                                candidateArtist = cand.artistName.orEmpty(),
                                expectedDurationSec = trackDurSec,
                                candidateDurationSec = cand.duration
                            ) && lyricsVersionMatches(
                                track,
                                cand.trackName.orEmpty(),
                                cand.albumName.orEmpty(),
                                cand.duration
                            ) && syncedTimingPlausible(cand.syncedLyrics.orEmpty(), trackDurSec)
                        }
                        .take(9)
                }.getOrNull().orEmpty()
            }
            return@withContext LyricsFetchResult.Candidates(listOf(community) + others)
        }

        // 0b. Priority: YouLyPlus / LyricsPlus word-by-word karaoke lyrics
        for ((candArtist, candTitle) in candidatePairs) {
            if (candTitle.isBlank()) continue
            val durationSec = (track.durationMs / 1000L).toInt().takeIf { it > 0 }
            val youly = fetchYouLyPlusLyrics(
                title = candTitle,
                artist = candArtist,
                album = validAlbum,
                durationSec = durationSec
            )
            val metadataOk = youly != null && (
                if (youly.metadataTitle.isNotBlank() || youly.metadataArtist.isNotBlank()) {
                    isPlausibleLyricsMatch(
                        expectedTitle = expectedTitle,
                        expectedArtists = expectedArtists,
                        candidateTitle = youly.metadataTitle.ifBlank { candTitle },
                        candidateArtist = youly.metadataArtist,
                        expectedDurationSec = trackDurSec,
                        candidateDurationSec = youly.metadataDurationSec
                    )
                } else {
                    candArtist.isNotBlank()
                }
            )
            if (youly != null && metadataOk && youly.hasWordTiming && youly.syncedElrc.isNotBlank() &&
                lyricsVersionMatches(
                    track,
                    youly.metadataTitle.ifBlank { candTitle },
                    "",
                    youly.metadataDurationSec
                ) &&
                syncedTimingPlausible(youly.syncedElrc, trackDurSec)
            ) {
                val entity = LyricsEntity(
                    trackUri = track.uriString,
                    plainLyrics = youly.plainLyrics,
                    syncedLyrics = youly.syncedElrc,
                    source = "${youly.sourceLabel} •2",
                    updatedAtMs = System.currentTimeMillis()
                )
                lyricsDao.saveLyrics(entity)
                return@withContext LyricsFetchResult.Success(entity)
            }
        }

        // 1. Try exact match via /api/get when artist is known
        for ((candArtist, candTitle) in candidatePairs) {
            if (candArtist.isBlank() || candTitle.isBlank()) continue
            val exact = runCatching {
                apiService.getLyrics(
                    trackName = candTitle,
                    artistName = candArtist,
                    albumName = validAlbum,
                    durationSeconds = (track.durationMs / 1000L).toInt().takeIf { it > 0 }
                )
            }.getOrNull()

            if (exact != null && (!exact.syncedLyrics.isNullOrBlank() || !exact.plainLyrics.isNullOrBlank()) &&
                isPlausibleLyricsMatch(
                    expectedTitle = expectedTitle,
                    expectedArtists = expectedArtists,
                    candidateTitle = exact.trackName.orEmpty().ifBlank { candTitle },
                    candidateArtist = exact.artistName.orEmpty(),
                    expectedDurationSec = trackDurSec,
                    candidateDurationSec = exact.duration
                ) &&
                lyricsVersionMatches(
                    track,
                    exact.trackName.orEmpty().ifBlank { candTitle },
                    exact.albumName.orEmpty(),
                    exact.duration
                ) &&
                syncedTimingPlausible(exact.syncedLyrics.orEmpty(), trackDurSec)
            ) {
                val entity = LyricsEntity(
                    trackUri = track.uriString,
                    plainLyrics = exact.plainLyrics.orEmpty(),
                    syncedLyrics = exact.syncedLyrics.orEmpty(),
                    source = "LRCLIB •2"
                )
                lyricsDao.saveLyrics(entity)
                return@withContext LyricsFetchResult.Success(entity)
            }
        }

        // 2. Fallback to /api/search trying artist+title then title-only
        val queries = candidatePairs
            .map { (a, t) -> listOf(a, t).filter { it.isNotBlank() }.joinToString(" ").trim() }
            .filter { it.isNotBlank() }
            .distinct()

        for (query in queries) {
            val results = runCatching {
                apiService.searchLyrics(query)
                    .filter { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
                    .filter { cand ->
                        isPlausibleLyricsMatch(
                            expectedTitle = expectedTitle,
                            expectedArtists = expectedArtists,
                            candidateTitle = cand.trackName.orEmpty(),
                            candidateArtist = cand.artistName.orEmpty(),
                            expectedDurationSec = trackDurSec,
                            candidateDurationSec = cand.duration
                        ) && lyricsVersionMatches(
                            track,
                            cand.trackName.orEmpty(),
                            cand.albumName.orEmpty(),
                            cand.duration
                        ) && syncedTimingPlausible(cand.syncedLyrics.orEmpty(), trackDurSec)
                    }
                    .sortedByDescending { cand ->
                        val diff = cand.duration?.let { abs(it - trackDurSec) } ?: 999.0
                        (if (!cand.syncedLyrics.isNullOrBlank()) 100.0 else 0.0) - diff
                    }
            }.getOrNull().orEmpty()
            if (results.isNotEmpty()) {
                return@withContext LyricsFetchResult.Candidates(results.take(10))
            }
        }

        // 3. Fallback: lyrics.ovh (not for variant versions, see above)
        for ((candArtist, candTitle) in candidatePairs) {
            if (versionMarkersOf("${track.title} ${track.album}").isNotEmpty()) break
            if (candArtist.isBlank() || candTitle.isBlank()) continue
            val plain = fetchLyricsOvh(candArtist, candTitle)
            if (!plain.isNullOrBlank()) {
                val entity = LyricsEntity(
                    trackUri = track.uriString,
                    plainLyrics = plain.trim(),
                    syncedLyrics = "",
                    source = "Lyrics.ovh •2"
                )
                lyricsDao.saveLyrics(entity)
                return@withContext LyricsFetchResult.Success(entity)
            }
        }

        LyricsFetchResult.Error("Lirik tidak ditemukan di database online. Coba cari manual atau tempel teks lirik.")
    }

    private fun fetchYouLyPlusLyrics(
        title: String,
        artist: String,
        album: String?,
        durationSec: Int?
    ): LyricsPlusParseResult? {
        val mirrors = listOf(
            "https://lyricsplus.prjktla.my.id",
            "https://lyricsplus.binimum.org",
            "https://lyricsplus.atomix.one",
            "https://lyricsplus.prjktla.workers.dev"
        )
        val encTitle = URLEncoder.encode(title.trim(), "UTF-8")
        val encArtist = URLEncoder.encode(artist.trim(), "UTF-8")
        val albumPart = album?.takeIf { it.isNotBlank() }?.let {
            "&album=${URLEncoder.encode(it.trim(), "UTF-8")}"
        }.orEmpty()
        val durPart = durationSec?.takeIf { it > 0 }?.let { "&duration=$it" }.orEmpty()
        val sourceOrder = "apple,lyricsplus,musixmatch,spotify"

        for (base in mirrors) {
            val url = "$base/v2/lyrics/get?title=$encTitle&artist=$encArtist$albumPart$durPart&source=$sourceOrder"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "EnbeesMusic/1.1 (Android Hi-Res Player)")
                .get()
                .build()
            val parsed = runCatching {
                fallbackClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string() ?: return@use null
                    LrcParser.parseLyricsPlusJson(body)
                }
            }.getOrNull()
            if (parsed != null && (parsed.syncedElrc.isNotBlank() || parsed.plainLyrics.isNotBlank())) {
                return parsed
            }
        }
        return null
    }

    private fun fetchLyricsOvh(artist: String, title: String): String? {
        val encArtist = URLEncoder.encode(artist.trim(), "UTF-8").replace("+", "%20")
        val encTitle = URLEncoder.encode(title.trim(), "UTF-8").replace("+", "%20")
        val req = Request.Builder()
            .url("https://api.lyrics.ovh/v1/$encArtist/$encTitle")
            .header("User-Agent", "EnbeesMusic/1.0")
            .get()
            .build()
        return runCatching {
            fallbackClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string() ?: return@use null
                JSONObject(body).optString("lyrics").trim().takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    suspend fun searchOnlineLyrics(query: String): LyricsFetchResult = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            return@withContext LyricsFetchResult.Error("Masukkan judul lagu atau artis untuk mencari lirik.")
        }
        return@withContext runCatching {
            val results = apiService.searchLyrics(trimmed)
                .filter { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
            if (results.isEmpty()) {
                LyricsFetchResult.Error("Lirik tidak ditemukan di database online. Anda bisa menempel atau mengimpor file .lrc secara manual.")
            } else {
                LyricsFetchResult.Candidates(results.take(10))
            }
        }.getOrElse { ex ->
            LyricsFetchResult.Error("Gagal menghubungi server lirik online (${ex.localizedMessage ?: "periksa koneksi internet"}).")
        }
    }

    suspend fun applyCandidate(trackUri: String, candidate: LrcLibTrackDto): LyricsEntity = withContext(Dispatchers.IO) {
        val entity = LyricsEntity(
            trackUri = trackUri,
            plainLyrics = candidate.plainLyrics.orEmpty(),
            syncedLyrics = candidate.syncedLyrics.orEmpty(),
            source = "${candidate.sourceLabel ?: "LRCLIB Online"} •2",
            updatedAtMs = System.currentTimeMillis()
        )
        lyricsDao.saveLyrics(entity)
        entity
    }

    suspend fun saveManualLyrics(trackUri: String, rawText: String) = withContext(Dispatchers.IO) {
        val hasLrcTimestamps = LrcParser.parseSyncedLrc(rawText).isNotEmpty()
        val entity = LyricsEntity(
            trackUri = trackUri,
            plainLyrics = if (hasLrcTimestamps) "" else rawText.trim(),
            syncedLyrics = if (hasLrcTimestamps) rawText.trim() else "",
            source = if (hasLrcTimestamps) "LRC Manual" else "Teks Manual",
            updatedAtMs = System.currentTimeMillis()
        )
        lyricsDao.saveLyrics(entity)
    }

    suspend fun importLrcFile(trackUri: String, lrcFileUri: Uri): Boolean = withContext(Dispatchers.IO) {
        val content = runCatching {
            context.contentResolver.openInputStream(lrcFileUri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull() ?: return@withContext false

        if (content.isBlank()) return@withContext false
        val hasLrc = LrcParser.parseSyncedLrc(content).isNotEmpty()
        lyricsDao.saveLyrics(
            LyricsEntity(
                trackUri = trackUri,
                plainLyrics = if (hasLrc) "" else content.trim(),
                syncedLyrics = if (hasLrc) content.trim() else "",
                source = "File .LRC",
                updatedAtMs = System.currentTimeMillis()
            )
        )
        true
    }

    suspend fun deleteLyrics(trackUri: String) = withContext(Dispatchers.IO) {
        lyricsDao.deleteLyrics(trackUri)
    }
}
