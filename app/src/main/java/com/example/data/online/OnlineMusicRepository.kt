package com.example.data.online

import com.example.data.local.TrackEntity
import com.example.player.PLAYBACK_HTTP_USER_AGENT
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val ONLINE_PLATFORM_PREFIX = "ONLINE:"

enum class OnlinePlatform(val displayName: String) {
    YOUTUBE("YouTube"),
    SOUNDCLOUD("SoundCloud"),
    ARCHIVE("Internet Archive"),
    AUDIUS("Audius"),
    HEARTHIS("Hearthis");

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

class OnlineMusicRepository {

    private val client: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 48
            maxRequestsPerHost = 14
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val builder = original.newBuilder()
                if (original.header("User-Agent") == null) {
                    builder.header("User-Agent", PLAYBACK_HTTP_USER_AGENT)
                }
                chain.proceed(builder.build())
            }
            .build()
    }

    private val fastClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(2500, TimeUnit.MILLISECONDS)
            .readTimeout(2800, TimeUnit.MILLISECONDS)
            .build()
    }

    private val pipedInstances = listOf(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.adminforge.de",
        "https://api.piped.private.coffee",
        "https://pipedapi.leptons.xyz",
        "https://piped-api.lunar.icu",
        "https://pipedapi.in.projectsegfau.lt"
    )

    private val invidiousInstances = listOf(
        "https://inv.nadeko.net",
        "https://invidious.nerdvpn.de",
        "https://yewtu.be",
        "https://invidious.perennialte.ch",
        "https://inv.tux.pizza"
    )

    @Volatile
    private var cachedSoundCloudClientId: String? = null
    @Volatile
    private var cachedYouTubeVisitorData: String? = null
    @Volatile
    private var cachedYouTubeVisitorDataAtMs: Long = 0L
    @Volatile
    private var preferredPipedBase: String? = null
    @Volatile
    private var preferredInvidiousBase: String? = null

    private val soundCloudTranscodingCache = ConcurrentHashMap<String, String>()
    private val resolvedStreamUrlCache = ConcurrentHashMap<String, String>()

    suspend fun searchUnified(query: String): Result<OnlineSearchResultBundle> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        coroutineScope {
            val audiusTask = async {
                withTimeoutOrNull(2600L) { runCatching { fetchAudius(cleanQuery) }.getOrNull() }
            }
            val hearthisTask = async {
                withTimeoutOrNull(2400L) { runCatching { fetchHearthis(cleanQuery) }.getOrNull() }
            }
            val soundCloudTask = async {
                withTimeoutOrNull(3000L) { runCatching { fetchSoundCloud(cleanQuery) }.getOrNull() }
            }
            val youtubeTask = async {
                withTimeoutOrNull(3200L) { runCatching { fetchYouTube(cleanQuery) }.getOrNull() }
            }
            val archiveTask = async {
                withTimeoutOrNull(2300L) { runCatching { fetchArchive(cleanQuery) }.getOrNull() }
            }

            val bundles = listOfNotNull(
                audiusTask.await(),
                youtubeTask.await(),
                soundCloudTask.await(),
                hearthisTask.await(),
                archiveTask.await()
            )

            if (bundles.isEmpty()) {
                return@coroutineScope Result.failure(
                    IllegalStateException("Tidak dapat terhubung ke layanan musik online. Periksa koneksi internet Anda.")
                )
            }

            // Show ONLY tracks that already have a verified direct HTTP(S) audio URL ready for 1-tap playback
            val mergedTracks = interleaveLists(bundles.map { it.tracks })
                .filter { it.uriString.startsWith("http", ignoreCase = true) }
                .distinctBy { it.uriString }
                .distinctBy { "${it.title.trim().lowercase()}|${it.artist.trim().lowercase()}" }

            val mergedPlaylists = interleaveLists(bundles.map { it.playlists })
                .distinctBy { "${it.platform.name}:${it.id}" }

            Result.success(
                OnlineSearchResultBundle(
                    tracks = mergedTracks,
                    playlists = mergedPlaylists
                )
            )
        }
    }

    suspend fun resolvePlayableQueue(
        selectedTrack: TrackEntity,
        queue: List<TrackEntity>
    ): Result<Pair<TrackEntity, List<TrackEntity>>> = withContext(Dispatchers.IO) {
        val resolvedSelected = resolveSingleTrack(selectedTrack)
            ?: return@withContext Result.failure(
                IllegalStateException("Audio sedang tidak tersedia. Coba pilih lagu lain.")
            )

        val limitedQueue = if (queue.size > 12) {
            val idx = queue.indexOfFirst { it.uriString == selectedTrack.uriString }.coerceAtLeast(0)
            val start = (idx - 1).coerceAtLeast(0)
            val end = (start + 12).coerceAtMost(queue.size)
            queue.subList(start, end)
        } else {
            queue
        }

        val selectedPos = limitedQueue.indexOfFirst { it.uriString == selectedTrack.uriString }.coerceAtLeast(0)
        val indicesToPreResolve = limitedQueue.indices
            .filter { idx ->
                idx > selectedPos &&
                    !limitedQueue[idx].uriString.startsWith("http", ignoreCase = true) &&
                    getValidCachedStreamUrl(limitedQueue[idx].uriString) == null
            }
            .take(3)
            .toSet()

        val resolvedQueue = coroutineScope {
            limitedQueue.mapIndexed { index, item ->
                async {
                    if (item.uriString == selectedTrack.uriString) {
                        resolvedSelected
                    } else if (item.uriString.startsWith("http", ignoreCase = true)) {
                        item
                    } else {
                        val cached = getValidCachedStreamUrl(item.uriString)
                        if (cached != null) {
                            item.copy(uriString = cached)
                        } else if (index in indicesToPreResolve) {
                            withTimeoutOrNull(2800L) { resolveSingleTrack(item) }
                        } else {
                            null
                        }
                    }
                }
            }.awaitAll().filterNotNull()
        }

        val finalQueue = if (resolvedQueue.any { it.uriString == resolvedSelected.uriString }) {
            resolvedQueue
        } else {
            listOf(resolvedSelected) + resolvedQueue
        }

        Result.success(resolvedSelected to finalQueue)
    }

    suspend fun loadPlaylistTracks(playlist: OnlinePlaylistSuggestion): Result<List<TrackEntity>> =
        withContext(Dispatchers.IO) {
            if (playlist.preloadedTracks.isNotEmpty()) {
                return@withContext Result.success(
                    playlist.preloadedTracks.filter { it.uriString.startsWith("http", ignoreCase = true) }
                )
            }
            runCatching {
                val rawTracks = when (playlist.platform) {
                    OnlinePlatform.AUDIUS -> loadAudiusPlaylistTracks(playlist.id)
                    OnlinePlatform.YOUTUBE -> loadYouTubePlaylistTracks(playlist.id)
                    OnlinePlatform.SOUNDCLOUD -> loadSoundCloudPlaylistTracks(playlist.id)
                    OnlinePlatform.ARCHIVE -> loadArchiveItemTracks(playlist.id, playlist.title, "", playlist.artworkUrl)
                    OnlinePlatform.HEARTHIS -> emptyList()
                }
                resolveAndFilterPlayableTracks(rawTracks, maxVerifyCount = 12, perTrackTimeoutMs = 2200L)
            }
        }

    private suspend fun resolveAndFilterPlayableTracks(
        candidates: List<TrackEntity>,
        maxVerifyCount: Int,
        perTrackTimeoutMs: Long
    ): List<TrackEntity> = coroutineScope {
        if (candidates.isEmpty()) return@coroutineScope emptyList()
        candidates.take(maxVerifyCount).map { track ->
            async {
                withTimeoutOrNull(perTrackTimeoutMs) {
                    if (track.uriString.startsWith("http", ignoreCase = true)) {
                        val finalUrl = resolveReachableStreamUrl(track.uriString) ?: return@withTimeoutOrNull null
                        track.copy(uriString = finalUrl)
                    } else {
                        resolveSingleTrack(track)
                    }
                }
            }
        }.awaitAll().filterNotNull()
    }

    private suspend fun resolveSingleTrack(track: TrackEntity): TrackEntity? {
        val uri = track.uriString
        if (uri.startsWith("http", ignoreCase = true)) return track
        getValidCachedStreamUrl(uri)?.let { cached ->
            return track.copy(uriString = cached)
        }
        val resolvedUrl = when {
            uri.startsWith("enbees://youtube/") -> {
                val videoId = uri.removePrefix("enbees://youtube/")
                resolveYouTubeStreamUrl(videoId)
            }
            uri.startsWith("enbees://soundcloud/") -> {
                val trackId = uri.removePrefix("enbees://soundcloud/")
                resolveSoundCloudStreamUrl(trackId)
            }
            else -> null
        } ?: return null

        resolvedStreamUrlCache[uri] = resolvedUrl
        return track.copy(uriString = resolvedUrl)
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
    // 1. AUDIUS (Full Tracks & Playlists)
    // =========================================================================

    private suspend fun fetchAudius(query: String): OnlineSearchResultBundle = coroutineScope {
        val tracksDeferred = async {
            val url = if (query.isBlank()) {
                "https://api.audius.co/v1/tracks/trending?app_name=EnbeesMusic&limit=12"
            } else {
                "https://api.audius.co/v1/tracks/search?query=${encode(query)}&app_name=EnbeesMusic"
            }
            val body = httpGet(url, fast = true) ?: return@async emptyList()
            val arr = JSONObject(body).optJSONArray("data") ?: return@async emptyList()
            val raw = buildList {
                for (i in 0 until arr.length().coerceAtMost(10)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseAudiusTrack(obj)?.let { add(it) }
                }
            }
            resolveAndFilterPlayableTracks(raw, maxVerifyCount = 8, perTrackTimeoutMs = 1500L)
        }

        val playlistsDeferred = async {
            val url = if (query.isBlank()) {
                "https://api.audius.co/v1/playlists/trending?app_name=EnbeesMusic&limit=6"
            } else {
                "https://api.audius.co/v1/playlists/search?query=${encode(query)}&app_name=EnbeesMusic"
            }
            val body = httpGet(url, fast = true) ?: return@async emptyList()
            val arr = JSONObject(body).optJSONArray("data") ?: return@async emptyList()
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
        val arr = JSONObject(body).optJSONArray("data") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseAudiusTrack(obj)?.let { add(it) }
            }
        }
    }

    private fun parseAudiusTrack(obj: JSONObject): TrackEntity? {
        val id = obj.optString("id").trim()
        if (id.isBlank() || obj.optBoolean("is_streamable", true) == false) return null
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
        val album = obj.optString("genre").trim().ifBlank { "Musik Online" }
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
            formatLabel = "STREAM",
            bitrateKbps = 320
        )
    }

    // =========================================================================
    // 2. YOUTUBE (Direct InnerTube Client + Concurrent Piped & Invidious Mirrors)
    // =========================================================================

    private suspend fun fetchYouTube(query: String): OnlineSearchResultBundle {
        // Race direct InnerTube search (when query is present) + Piped + Invidious mirrors in parallel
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
        val rawBundle = raceFirstNonNull(timeoutMs = 1700L, producers = producers)
            ?: return OnlineSearchResultBundle(emptyList(), emptyList())

        // Pre-resolve & verify top 5 candidates in parallel so unplayable tracks are filtered out
        val verifiedTracks = resolveAndFilterPlayableTracks(
            candidates = rawBundle.tracks,
            maxVerifyCount = 5,
            perTrackTimeoutMs = 2000L
        )
        return OnlineSearchResultBundle(
            tracks = verifiedTracks,
            playlists = if (verifiedTracks.isNotEmpty()) rawBundle.playlists else emptyList()
        )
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
            tracks = tracks.distinctBy { it.uriString }.take(12),
            playlists = playlists.distinctBy { it.id }.take(6)
        )
    }

    private fun collectInnerTubeSearchItems(
        node: Any?,
        tracks: MutableList<TrackEntity>,
        playlists: MutableList<OnlinePlaylistSuggestion>
    ) {
        when (node) {
            is JSONObject -> {
                if (tracks.size < 14) {
                    node.optJSONObject("videoRenderer")?.let { vr ->
                        parseInnerTubeVideoRenderer(vr)?.let { tracks.add(it) }
                    }
                }
                if (playlists.size < 6) {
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
        if (durationMs <= 0L) return null // Skip livestreams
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
            album = "Musik Online",
            durationMs = durationMs,
            artworkUrl = thumb,
            platform = OnlinePlatform.YOUTUBE,
            mimeType = "audio/mp4",
            formatLabel = "STREAM",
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
        val thumbs = pr.optJSONArray("thumbnails")
            ?.optJSONObject(0)
            ?.optJSONArray("thumbnails")
        val thumb = thumbs?.optJSONObject((thumbs.length() - 1).coerceAtLeast(0))?.optString("url")
            ?.takeIf { it.startsWith("http") }
            ?: ""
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
        val playlists = mutableListOf<OnlinePlaylistSuggestion>()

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
        return OnlineSearchResultBundle(tracks, playlists)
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
        if (durationSec <= 0.0) return null // Skip livestreams
        val title = obj.optString("title").trim().ifBlank { return null }
        val artist = obj.optString("uploaderName").trim().ifBlank { "Artis Online" }
        val thumb = obj.optString("thumbnail").trim()
            .ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }
        return buildOnlineTrack(
            uriString = "enbees://youtube/$videoId",
            title = title,
            artist = artist,
            album = "Musik Online",
            durationMs = (durationSec * 1000.0).toLong(),
            artworkUrl = thumb,
            platform = OnlinePlatform.YOUTUBE,
            mimeType = "audio/mp4",
            formatLabel = "STREAM",
            bitrateKbps = 128
        )
    }

    private fun fetchYouTubeViaInvidious(baseUrl: String, query: String): OnlineSearchResultBundle {
        val tracks = mutableListOf<TrackEntity>()
        val playlists = mutableListOf<OnlinePlaylistSuggestion>()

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
        return OnlineSearchResultBundle(tracks, playlists)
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
            album = "Musik Online",
            durationMs = (durationSec * 1000.0).toLong(),
            artworkUrl = thumbUrl,
            platform = OnlinePlatform.YOUTUBE,
            mimeType = "audio/mp4",
            formatLabel = "STREAM",
            bitrateKbps = 128
        )
    }

    private suspend fun resolveYouTubeStreamUrl(videoId: String): String? {
        // 1. Primary: Direct InnerTube Player API directly from device IP (avoids proxy server IP blocks)
        resolveYouTubeViaInnerTube(videoId)?.let { return it }

        // 2. Fallback: Race Piped & Invidious mirrors concurrently instead of blocking sequentially
        val producers = buildList<suspend () -> String?> {
            val orderedPiped = buildList {
                preferredPipedBase?.let { add(it) }
                pipedInstances.filterNot { it == preferredPipedBase }.forEach { add(it) }
            }
            orderedPiped.forEach { base ->
                add {
                    val url = resolveYouTubeFromPipedMirror(base, videoId)
                    if (url != null && isStreamUrlReachable(url)) {
                        preferredPipedBase = base
                        url
                    } else null
                }
            }
            val orderedInvidious = buildList {
                preferredInvidiousBase?.let { add(it) }
                invidiousInstances.filterNot { it == preferredInvidiousBase }.forEach { add(it) }
            }
            orderedInvidious.forEach { base ->
                add {
                    val url = resolveYouTubeFromInvidiousMirror(base, videoId)
                    if (url != null && isStreamUrlReachable(url)) {
                        preferredInvidiousBase = base
                        url
                    } else null
                }
            }
        }
        return raceFirstNonNull(timeoutMs = 5500L, producers = producers)
    }

    private data class InnerTubePlayerProfile(
        val clientName: String,
        val clientVersion: String,
        val clientIdHeader: String,
        val userAgent: String,
        val osName: String,
        val osVersion: String,
        val deviceMake: String? = null,
        val deviceModel: String? = null,
        val androidSdkVersion: Int? = null,
        val verifyReachable: Boolean = true
    )

    private fun getOrFetchYouTubeVisitorData(): String? {
        val now = System.currentTimeMillis()
        cachedYouTubeVisitorData?.let { existing ->
            if (now - cachedYouTubeVisitorDataAtMs < 25 * 60_000L) return existing
        }
        val payload = JSONObject().apply {
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "ANDROID_VR")
                    put("clientVersion", "1.60.19")
                    put("hl", "id")
                    put("gl", "ID")
                })
            })
        }
        val body = httpPostJson(
            url = "https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false",
            jsonBody = payload.toString(),
            headers = mapOf(
                "User-Agent" to "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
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

    private fun resolveYouTubeViaInnerTube(videoId: String): String? {
        val visitorData = getOrFetchYouTubeVisitorData()
        val profiles = listOf(
            InnerTubePlayerProfile(
                clientName = "ANDROID_VR",
                clientVersion = "1.60.19",
                clientIdHeader = "28",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                osName = "Android",
                osVersion = "12L",
                deviceMake = "Oculus",
                deviceModel = "Quest 3",
                androidSdkVersion = 32
            ),
            InnerTubePlayerProfile(
                clientName = "ANDROID_VR",
                clientVersion = "1.43.32",
                clientIdHeader = "28",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.43.32 (Linux; U; Android 10; Pacific Build/QQ3A.200805.001) gzip",
                osName = "Android",
                osVersion = "10",
                deviceMake = "Oculus",
                deviceModel = "Quest 2",
                androidSdkVersion = 29
            ),
            InnerTubePlayerProfile(
                clientName = "ANDROID_TESTSUITE",
                clientVersion = "1.9",
                clientIdHeader = "30",
                userAgent = "com.google.android.youtube/1.9 (Linux; U; Android 14) gzip",
                osName = "Android",
                osVersion = "14",
                androidSdkVersion = 34
            ),
            InnerTubePlayerProfile(
                clientName = "ANDROID_MUSIC",
                clientVersion = "7.29.52",
                clientIdHeader = "21",
                userAgent = "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 14) gzip",
                osName = "Android",
                osVersion = "14",
                androidSdkVersion = 34
            ),
            InnerTubePlayerProfile(
                clientName = "IOS",
                clientVersion = "19.29.1",
                clientIdHeader = "5",
                userAgent = "com.google.ios.youtube/19.29.1 (iPhone16,2; U; CPU iOS 17_5_1 like Mac OS X)",
                osName = "iPhone",
                osVersion = "17.5.1.21F90",
                deviceMake = "Apple",
                deviceModel = "iPhone16,2",
                verifyReachable = true
            )
        )

        for (profile in profiles) {
            val streamUrl = runCatching {
                val clientJson = JSONObject().apply {
                    put("clientName", profile.clientName)
                    put("clientVersion", profile.clientVersion)
                    put("osName", profile.osName)
                    put("osVersion", profile.osVersion)
                    put("hl", "id")
                    put("gl", "ID")
                    profile.deviceMake?.let { put("deviceMake", it) }
                    profile.deviceModel?.let { put("deviceModel", it) }
                    profile.androidSdkVersion?.let { put("androidSdkVersion", it) }
                    if (!visitorData.isNullOrBlank()) {
                        put("visitorData", visitorData)
                    }
                }
                val payload = JSONObject().apply {
                    put("videoId", videoId)
                    put("contentCheckOk", true)
                    put("racyCheckOk", true)
                    put("context", JSONObject().apply {
                        put("client", clientJson)
                    })
                }
                val headers = buildMap {
                    put("User-Agent", profile.userAgent)
                    put("X-YouTube-Client-Name", profile.clientIdHeader)
                    put("X-YouTube-Client-Version", profile.clientVersion)
                    put("Origin", "https://www.youtube.com")
                    if (!visitorData.isNullOrBlank()) {
                        put("X-Goog-Visitor-Id", visitorData)
                    }
                }
                val resp = httpPostJson(
                    url = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
                    jsonBody = payload.toString(),
                    headers = headers
                ) ?: return@runCatching null

                val candidate = extractBestDirectStreamUrl(JSONObject(resp)) ?: return@runCatching null
                if (!profile.verifyReachable || isStreamUrlReachable(candidate)) candidate else null
            }.getOrNull()
            if (streamUrl != null) return streamUrl
        }
        return null
    }

    private fun extractBestDirectStreamUrl(playerJson: JSONObject): String? {
        val streamingData = playerJson.optJSONObject("streamingData") ?: return null

        val adaptive = streamingData.optJSONArray("adaptiveFormats")
        var bestAudioUrl: String? = null
        var bestScore = -1
        if (adaptive != null) {
            for (i in 0 until adaptive.length()) {
                val f = adaptive.optJSONObject(i) ?: continue
                val mime = f.optString("mimeType").lowercase()
                if (!mime.startsWith("audio/")) continue
                val streamUrl = f.optString("url").trim()
                if (!isDirectPlayableHttpUrl(streamUrl)) continue
                val bitrate = f.optInt("bitrate", 0)
                val codecBonus = if (mime.contains("mp4") || mime.contains("m4a")) 50_000 else 0
                val score = bitrate + codecBonus
                if (score > bestScore) {
                    bestScore = score
                    bestAudioUrl = streamUrl
                }
            }
        }
        if (bestAudioUrl != null) return bestAudioUrl

        // Progressive fallback (e.g., itag 18 MP4) if adaptive audio URLs are absent
        val formats = streamingData.optJSONArray("formats")
        var bestProgressiveUrl: String? = null
        var bestProgressiveScore = Int.MAX_VALUE
        if (formats != null) {
            for (i in 0 until formats.length()) {
                val f = formats.optJSONObject(i) ?: continue
                val streamUrl = f.optString("url").trim()
                if (!isDirectPlayableHttpUrl(streamUrl)) continue
                val bitrate = f.optInt("bitrate", 500_000)
                if (bitrate < bestProgressiveScore) {
                    bestProgressiveScore = bitrate
                    bestProgressiveUrl = streamUrl
                }
            }
        }
        return bestProgressiveUrl
    }

    private fun isDirectPlayableHttpUrl(url: String): Boolean {
        if (!url.startsWith("http", ignoreCase = true)) return false
        val lower = url.lowercase()
        return !lower.contains(".m3u8") && !lower.contains("/manifest/hls")
    }

    private fun resolveYouTubeFromPipedMirror(base: String, videoId: String): String? = runCatching {
        val body = httpGet("$base/streams/$videoId") ?: return@runCatching null
        val json = JSONObject(body)
        val audioStreams = json.optJSONArray("audioStreams") ?: return@runCatching null
        var bestUrl: String? = null
        var bestBitrate = -1
        for (i in 0 until audioStreams.length()) {
            val s = audioStreams.optJSONObject(i) ?: continue
            val streamUrl = s.optString("url").trim()
            if (!isDirectPlayableHttpUrl(streamUrl)) continue
            val mime = s.optString("mimeType").lowercase()
            val bitrate = s.optInt("bitrate", 0) + if (mime.contains("mp4") || mime.contains("m4a")) 50_000 else 0
            if (bitrate > bestBitrate) {
                bestBitrate = bitrate
                bestUrl = streamUrl
            }
        }
        bestUrl
    }.getOrNull()

    private fun resolveYouTubeFromInvidiousMirror(base: String, videoId: String): String? = runCatching {
        val body = httpGet("$base/api/v1/videos/$videoId") ?: return@runCatching null
        val json = JSONObject(body)
        val formats = json.optJSONArray("adaptiveFormats") ?: return@runCatching null
        var bestUrl: String? = null
        var bestBitrate = -1
        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            val type = f.optString("type").lowercase()
            if (!type.startsWith("audio/")) continue
            val rawUrl = f.optString("url").trim()
            val streamUrl = if (rawUrl.startsWith("/")) "$base$rawUrl" else rawUrl
            if (!isDirectPlayableHttpUrl(streamUrl)) continue
            val bitrate = f.optString("bitrate").toIntOrNull() ?: 0
            if (bitrate > bestBitrate) {
                bestBitrate = bitrate
                bestUrl = streamUrl
            }
        }
        bestUrl
    }.getOrNull()

    private fun isStreamUrlReachable(url: String): Boolean = resolveReachableStreamUrl(url) != null

    private fun resolveReachableStreamUrl(url: String): String? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", PLAYBACK_HTTP_USER_AGENT)
            .header("Range", "bytes=0-1")
            .get()
            .build()
        fastClient.newCall(req).execute().use { resp ->
            if (resp.code in 200..299) {
                resp.request.url.toString()
            } else {
                null
            }
        }
    }.getOrNull()

    private suspend fun loadYouTubePlaylistTracks(playlistId: String): List<TrackEntity> {
        val producers = buildList<suspend () -> List<TrackEntity>?> {
            pipedInstances.forEach { base ->
                add {
                    val tracks = runCatching {
                        val body = httpGet("$base/playlists/$playlistId", fast = true) ?: return@runCatching emptyList()
                        val arr = JSONObject(body).optJSONArray("relatedStreams") ?: return@runCatching emptyList()
                        buildList<TrackEntity> {
                            for (i in 0 until arr.length().coerceAtMost(15)) {
                                val obj = arr.optJSONObject(i) ?: continue
                                parsePipedStreamItem(obj)?.let { add(it) }
                            }
                        }
                    }.getOrNull()
                    tracks?.takeIf { it.isNotEmpty() }
                }
            }
            invidiousInstances.forEach { base ->
                add {
                    val tracks = runCatching {
                        val body = httpGet("$base/api/v1/playlists/$playlistId", fast = true) ?: return@runCatching emptyList()
                        val arr = JSONObject(body).optJSONArray("videos") ?: return@runCatching emptyList()
                        buildList<TrackEntity> {
                            for (i in 0 until arr.length().coerceAtMost(15)) {
                                val obj = arr.optJSONObject(i) ?: continue
                                parseInvidiousVideo(obj)?.let { add(it) }
                            }
                        }
                    }.getOrNull()
                    tracks?.takeIf { it.isNotEmpty() }
                }
            }
        }
        return raceFirstNonNull(timeoutMs = 3500L, producers = producers).orEmpty()
    }

    // =========================================================================
    // 3. SOUNDCLOUD (Dynamic client_id Auto-Discovery + Verified Progressive MP3)
    // =========================================================================

    private suspend fun getOrFetchSoundCloudClientId(): String? {
        cachedSoundCloudClientId?.let { return it }
        val homeHtml = httpGet("https://soundcloud.com/discover", fast = true) ?: return null
        val scriptRegex = Regex("""https://a-v2\.sndcdn\.com/assets/[^"'\s]+\.js""")
        val scripts = scriptRegex.findAll(homeHtml).map { it.value }.toList().takeLast(4).reversed()
        val clientIdRegex = Regex("""client_id\s*[:=]\s*["']([a-zA-Z0-9]{24,40})["']""")
        val found = raceFirstNonNull(
            timeoutMs = 1800L,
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
            val arr = JSONObject(body).optJSONArray("collection") ?: return@async emptyList()
            val raw = buildList {
                for (i in 0 until arr.length()) {
                    val rawObj = arr.optJSONObject(i) ?: continue
                    val trackObj = rawObj.optJSONObject("track") ?: rawObj
                    parseSoundCloudTrack(trackObj)?.let { add(it) }
                }
            }
            resolveAndFilterPlayableTracks(raw, maxVerifyCount = 6, perTrackTimeoutMs = 1700L)
        }

        val playlistsDeferred = async {
            if (query.isBlank()) return@async emptyList()
            val url = "https://api-v2.soundcloud.com/search/playlists?q=${encode(query)}&client_id=$clientId&limit=5"
            val body = httpGet(url, fast = true) ?: return@async emptyList()
            val arr = JSONObject(body).optJSONArray("collection") ?: return@async emptyList()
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
        for (i in 0 until transcodings.length()) {
            val t = transcodings.optJSONObject(i) ?: continue
            if (t.optBoolean("snipped", false)) continue
            val protocol = t.optJSONObject("format")?.optString("protocol")?.lowercase()
            if (protocol == "progressive") {
                progressiveUrl = t.optString("url")
                break
            }
        }
        if (progressiveUrl.isNullOrBlank()) return null

        val trackIdStr = id.toString()
        soundCloudTranscodingCache[trackIdStr] = progressiveUrl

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
            album = obj.optString("genre").trim().ifBlank { "Musik Online" },
            durationMs = durationMs,
            artworkUrl = art,
            platform = OnlinePlatform.SOUNDCLOUD,
            mimeType = "audio/mpeg",
            formatLabel = "MP3",
            bitrateKbps = 128
        )
    }

    private suspend fun resolveSoundCloudStreamUrl(trackId: String): String? {
        val clientId = getOrFetchSoundCloudClientId() ?: return null
        var transcodingUrl = soundCloudTranscodingCache[trackId]
        if (transcodingUrl.isNullOrBlank()) {
            val trackBody = httpGet("https://api-v2.soundcloud.com/tracks/$trackId?client_id=$clientId", fast = true)
                ?: return null
            val obj = JSONObject(trackBody)
            val transcodings = obj.optJSONObject("media")?.optJSONArray("transcodings") ?: return null
            for (i in 0 until transcodings.length()) {
                val t = transcodings.optJSONObject(i) ?: continue
                if (t.optJSONObject("format")?.optString("protocol") == "progressive") {
                    transcodingUrl = t.optString("url")
                    break
                }
            }
        }
        if (transcodingUrl.isNullOrBlank()) return null
        val sep = if (transcodingUrl.contains("?")) "&" else "?"
        val streamBody = httpGet("$transcodingUrl${sep}client_id=$clientId", fast = true) ?: return null
        val directUrl = JSONObject(streamBody).optString("url").takeIf { it.startsWith("http") } ?: return null
        return resolveReachableStreamUrl(directUrl)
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
    // 4. INTERNET ARCHIVE (Open Audio Archive & Multi-Track Album Collections)
    // =========================================================================

    private suspend fun fetchArchive(query: String): OnlineSearchResultBundle = coroutineScope {
        val luceneQuery = if (query.isBlank()) {
            "mediatype:(audio) AND (subject:(music) OR collection:(audio_music) OR collection:(opensource_audio))"
        } else {
            val safe = query.replace("\"", " ").trim()
            "(title:($safe) OR creator:($safe) OR subject:($safe)) AND mediatype:(audio)"
        }
        val url = "https://archive.org/advancedsearch.php?q=${encode(luceneQuery)}" +
            "&fl[]=identifier&fl[]=title&fl[]=creator&sort[]=downloads+desc&rows=4&page=1&output=json"
        val body = httpGet(url, fast = true) ?: return@coroutineScope OnlineSearchResultBundle(emptyList(), emptyList())
        val docs = JSONObject(body).optJSONObject("response")?.optJSONArray("docs")
            ?: return@coroutineScope OnlineSearchResultBundle(emptyList(), emptyList())

        val itemResults = (0 until docs.length().coerceAtMost(3)).map { idx ->
            async {
                val doc = docs.optJSONObject(idx) ?: return@async null
                val identifier = doc.optString("identifier").trim()
                if (identifier.isBlank()) return@async null
                val itemTitle = parseArchiveStringField(doc, "title").ifBlank { identifier }
                val itemCreator = parseArchiveStringField(doc, "creator").ifBlank { "Koleksi Pilihan" }
                val artUrl = "https://archive.org/services/img/$identifier"
                val tracks = withTimeoutOrNull(1400L) {
                    loadArchiveItemTracks(identifier, itemTitle, itemCreator, artUrl)
                }.orEmpty()
                if (tracks.isEmpty()) return@async null
                val firstPlayable = resolveReachableStreamUrl(tracks.first().uriString) ?: return@async null
                val verifiedFirst = tracks.first().copy(uriString = firstPlayable)
                val playlist = if (tracks.size >= 2) {
                    OnlinePlaylistSuggestion(
                        id = identifier,
                        title = itemTitle,
                        creator = itemCreator,
                        artworkUrl = artUrl,
                        trackCount = tracks.size,
                        platform = OnlinePlatform.ARCHIVE,
                        preloadedTracks = listOf(verifiedFirst) + tracks.drop(1)
                    )
                } else null
                verifiedFirst to playlist
            }
        }.awaitAll().filterNotNull()

        OnlineSearchResultBundle(
            tracks = itemResults.map { it.first },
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
        val files = JSONObject(body).optJSONArray("result")
            ?: JSONObject(body).optJSONArray("files")
            ?: return emptyList()

        val candidates = mutableListOf<Pair<Int, TrackEntity>>()
        for (i in 0 until files.length()) {
            val f = files.optJSONObject(i) ?: continue
            val name = f.optString("name").trim()
            if (name.isBlank()) continue
            val lower = name.lowercase()
            val priority = when {
                lower.endsWith(".mp3") && !lower.contains("_64kb") -> 4
                lower.endsWith(".m4a") -> 3
                lower.endsWith(".flac") -> 2
                lower.endsWith(".ogg") -> 1
                else -> 0
            }
            if (priority == 0) continue

            val encodedPath = name.split("/").joinToString("/") { encode(it).replace("+", "%20") }
            val streamUrl = "https://archive.org/download/$identifier/$encodedPath"
            val trackTitle = f.optString("title").trim()
                .ifBlank { name.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ') }
                .ifBlank { fallbackTitle }
            val trackArtist = f.optString("artist").trim()
                .ifBlank { f.optString("creator").trim() }
                .ifBlank { fallbackCreator.ifBlank { "Artis Online" } }
            val durationMs = parseDurationMs(f.opt("length"))
            val isFlac = lower.endsWith(".flac")
            candidates.add(
                priority to buildOnlineTrack(
                    uriString = streamUrl,
                    title = trackTitle,
                    artist = trackArtist,
                    album = fallbackTitle,
                    durationMs = durationMs,
                    artworkUrl = artworkUrl,
                    platform = OnlinePlatform.ARCHIVE,
                    mimeType = if (isFlac) "audio/flac" else "audio/mpeg",
                    formatLabel = if (isFlac) "FLAC" else lower.substringAfterLast('.').uppercase(),
                    bitrateKbps = if (isFlac) 1411 else 192,
                    isLossless = isFlac
                )
            )
        }
        return candidates
            .sortedByDescending { it.first }
            .map { it.second }
            .distinctBy { it.title.lowercase() }
            .take(15)
    }

    // =========================================================================
    // 5. HEARTHIS.AT (Open Full-Track Audio & DJ Catalog)
    // =========================================================================

    private suspend fun fetchHearthis(query: String): OnlineSearchResultBundle {
        val url = if (query.isBlank()) {
            "https://api-v2.hearthis.at/?type=popular&count=8"
        } else {
            "https://api-v2.hearthis.at/search/?q=${encode(query)}&type=tracks&count=8"
        }
        val body = httpGet(url, fast = true) ?: return OnlineSearchResultBundle(emptyList(), emptyList())
        if (!body.trimStart().startsWith("[")) {
            return OnlineSearchResultBundle(emptyList(), emptyList())
        }
        val arr = JSONArray(body)
        val raw = buildList {
            for (i in 0 until arr.length().coerceAtMost(8)) {
                val obj = arr.optJSONObject(i) ?: continue
                val streamUrl = obj.optString("stream_url").trim()
                    .replace("http://", "https://")
                if (!streamUrl.startsWith("https://")) continue
                val title = obj.optString("title").trim().ifBlank { continue }
                val user = obj.optJSONObject("user")
                val artist = user?.optString("username")?.trim().orEmpty().ifBlank { "Artis Online" }
                val artUrl = obj.optString("artwork_url").trim()
                    .replace("http://", "https://")
                val durationSec = obj.optString("duration").toDoubleOrNull()
                    ?: obj.optDouble("duration", 0.0)
                add(
                    buildOnlineTrack(
                        uriString = streamUrl,
                        title = title,
                        artist = artist,
                        album = obj.optString("genre").trim().ifBlank { "Musik Online" },
                        durationMs = (durationSec.coerceAtLeast(0.0) * 1000.0).toLong(),
                        artworkUrl = artUrl,
                        platform = OnlinePlatform.HEARTHIS,
                        mimeType = "audio/mpeg",
                        formatLabel = "STREAM",
                        bitrateKbps = 192
                    )
                )
            }
        }
        val verified = resolveAndFilterPlayableTracks(raw, maxVerifyCount = 6, perTrackTimeoutMs = 1500L)
        return OnlineSearchResultBundle(verified, emptyList())
    }

    // =========================================================================
    // HELPERS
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
        bitrateKbps: Int,
        isLossless: Boolean = false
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
        sampleRateHz = 44100,
        bitDepth = 16,
        bitrateKbps = bitrateKbps,
        channels = 2,
        isLossless = isLossless,
        isHiRes = false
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
}
