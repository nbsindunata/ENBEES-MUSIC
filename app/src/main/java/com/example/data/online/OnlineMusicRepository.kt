package com.example.data.online

import com.example.data.local.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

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
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) EnbeesMusic/1.0 Mobile Safari/537.36"
                    )
                    .build()
                chain.proceed(req)
            }
            .build()
    }

    private val pipedInstances = listOf(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.adminforge.de",
        "https://api.piped.private.coffee",
        "https://pipedapi.leptons.xyz",
        "https://piped-api.lunar.icu"
    )

    private val invidiousInstances = listOf(
        "https://inv.nadeko.net",
        "https://vid.priv.au",
        "https://invidious.nerdvpn.de",
        "https://invidious.fdn.fr"
    )

    @Volatile
    private var cachedSoundCloudClientId: String? = null
    private val soundCloudTranscodingCache = ConcurrentHashMap<String, String>()
    private val resolvedStreamUrlCache = ConcurrentHashMap<String, String>()

    suspend fun searchUnified(query: String): Result<OnlineSearchResultBundle> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        coroutineScope {
            val audiusTask = async {
                withTimeoutOrNull(7500L) { runCatching { fetchAudius(cleanQuery) }.getOrNull() }
            }
            val youtubeTask = async {
                withTimeoutOrNull(7500L) { runCatching { fetchYouTube(cleanQuery) }.getOrNull() }
            }
            val soundCloudTask = async {
                withTimeoutOrNull(7500L) { runCatching { fetchSoundCloud(cleanQuery) }.getOrNull() }
            }
            val archiveTask = async {
                withTimeoutOrNull(8500L) { runCatching { fetchArchive(cleanQuery) }.getOrNull() }
            }
            val hearthisTask = async {
                withTimeoutOrNull(6500L) { runCatching { fetchHearthis(cleanQuery) }.getOrNull() }
            }

            val bundles = listOfNotNull(
                youtubeTask.await(),
                soundCloudTask.await(),
                archiveTask.await(),
                audiusTask.await(),
                hearthisTask.await()
            )

            if (bundles.isEmpty()) {
                return@coroutineScope Result.failure(
                    IllegalStateException("Tidak dapat terhubung ke layanan musik online. Periksa koneksi internet Anda.")
                )
            }

            val mergedTracks = interleaveLists(bundles.map { it.tracks })
                .distinctBy { it.uriString }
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
                IllegalStateException("Audio dari ${OnlinePlatform.fromTrack(selectedTrack)?.displayName ?: "platform ini"} sedang tidak tersedia. Coba pilih hasil lain.")
            )

        val limitedQueue = if (queue.size > 12) {
            val idx = queue.indexOfFirst { it.uriString == selectedTrack.uriString }.coerceAtLeast(0)
            val start = (idx - 2).coerceAtLeast(0)
            val end = (start + 12).coerceAtMost(queue.size)
            queue.subList(start, end)
        } else {
            queue
        }

        val resolvedQueue = coroutineScope {
            limitedQueue.map { item ->
                async {
                    if (item.uriString == selectedTrack.uriString) {
                        resolvedSelected
                    } else if (item.uriString.startsWith("http", ignoreCase = true)) {
                        item
                    } else {
                        withTimeoutOrNull(5000L) { resolveSingleTrack(item) }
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
                return@withContext Result.success(playlist.preloadedTracks)
            }
            runCatching {
                when (playlist.platform) {
                    OnlinePlatform.AUDIUS -> loadAudiusPlaylistTracks(playlist.id)
                    OnlinePlatform.YOUTUBE -> loadYouTubePlaylistTracks(playlist.id)
                    OnlinePlatform.SOUNDCLOUD -> loadSoundCloudPlaylistTracks(playlist.id)
                    OnlinePlatform.ARCHIVE -> loadArchiveItemTracks(playlist.id, playlist.title, "", playlist.artworkUrl)
                    OnlinePlatform.HEARTHIS -> emptyList()
                }
            }
        }

    private fun resolveSingleTrack(track: TrackEntity): TrackEntity? {
        val uri = track.uriString
        if (uri.startsWith("http", ignoreCase = true)) return track
        resolvedStreamUrlCache[uri]?.let { cached ->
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

    // =========================================================================
    // 1. AUDIUS (Full Tracks & Playlists)
    // =========================================================================

    private suspend fun fetchAudius(query: String): OnlineSearchResultBundle = coroutineScope {
        val tracksDeferred = async {
            val url = if (query.isBlank()) {
                "https://api.audius.co/v1/tracks/trending?app_name=EnbeesMusic&limit=15"
            } else {
                "https://api.audius.co/v1/tracks/search?query=${encode(query)}&app_name=EnbeesMusic"
            }
            val body = httpGet(url) ?: return@async emptyList()
            val arr = JSONObject(body).optJSONArray("data") ?: return@async emptyList()
            buildList {
                for (i in 0 until arr.length().coerceAtMost(15)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseAudiusTrack(obj)?.let { add(it) }
                }
            }
        }

        val playlistsDeferred = async {
            val url = if (query.isBlank()) {
                "https://api.audius.co/v1/playlists/trending?app_name=EnbeesMusic&limit=8"
            } else {
                "https://api.audius.co/v1/playlists/search?query=${encode(query)}&app_name=EnbeesMusic"
            }
            val body = httpGet(url) ?: return@async emptyList()
            val arr = JSONObject(body).optJSONArray("data") ?: return@async emptyList()
            buildList {
                for (i in 0 until arr.length().coerceAtMost(8)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val name = obj.optString("playlist_name").trim()
                    if (id.isBlank() || name.isBlank()) continue
                    val user = obj.optJSONObject("user")
                    val creator = user?.optString("name")?.takeIf { it.isNotBlank() }
                        ?: user?.optString("handle")?.takeIf { it.isNotBlank() }
                        ?: "Audius"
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
            user?.optString("handle")?.trim().orEmpty().ifBlank { "Audius Artist" }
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
            formatLabel = "STREAM",
            bitrateKbps = 320
        )
    }

    // =========================================================================
    // 2. YOUTUBE (Piped + Invidious Federated Search & Audio Stream)
    // =========================================================================

    private fun fetchYouTube(query: String): OnlineSearchResultBundle {
        // Try Piped mirrors first
        for (base in pipedInstances) {
            val result = runCatching { fetchYouTubeViaPiped(base, query) }.getOrNull()
            if (result != null && (result.tracks.isNotEmpty() || result.playlists.isNotEmpty())) {
                return result
            }
        }
        // Fallback to Invidious mirrors
        for (base in invidiousInstances) {
            val result = runCatching { fetchYouTubeViaInvidious(base, query) }.getOrNull()
            if (result != null && (result.tracks.isNotEmpty() || result.playlists.isNotEmpty())) {
                return result
            }
        }
        return OnlineSearchResultBundle(emptyList(), emptyList())
    }

    private fun fetchYouTubeViaPiped(baseUrl: String, query: String): OnlineSearchResultBundle {
        val tracks = mutableListOf<TrackEntity>()
        val playlists = mutableListOf<OnlinePlaylistSuggestion>()

        if (query.isBlank()) {
            val trendJson = httpGet("$baseUrl/trending?region=ID")
            if (trendJson != null && trendJson.trimStart().startsWith("[")) {
                val arr = JSONArray(trendJson)
                for (i in 0 until arr.length().coerceAtMost(12)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parsePipedStreamItem(obj)?.let { tracks.add(it) }
                }
            }
        } else {
            val songJson = httpGet("$baseUrl/search?q=${encode(query)}&filter=music_songs")
                ?: httpGet("$baseUrl/search?q=${encode(query)}&filter=videos")
            if (songJson != null) {
                val items = JSONObject(songJson).optJSONArray("items")
                if (items != null) {
                    for (i in 0 until items.length().coerceAtMost(12)) {
                        val obj = items.optJSONObject(i) ?: continue
                        parsePipedStreamItem(obj)?.let { tracks.add(it) }
                    }
                }
            }
            val plJson = httpGet("$baseUrl/search?q=${encode(query)}&filter=playlists")
            if (plJson != null) {
                val items = JSONObject(plJson).optJSONArray("items")
                if (items != null) {
                    for (i in 0 until items.length().coerceAtMost(6)) {
                        val obj = items.optJSONObject(i) ?: continue
                        val rawUrl = obj.optString("url")
                        val plId = rawUrl.substringAfter("list=", "").substringBefore("&")
                        val name = obj.optString("name").ifBlank { obj.optString("title") }.trim()
                        if (plId.isBlank() || name.isBlank()) continue
                        val creator = obj.optString("uploaderName").trim().ifBlank { "YouTube" }
                        val thumb = obj.optString("thumbnail").trim()
                        val count = obj.optInt("videos", 0)
                        playlists.add(
                            OnlinePlaylistSuggestion(
                                id = plId,
                                title = name,
                                creator = creator,
                                artworkUrl = thumb,
                                trackCount = count,
                                platform = OnlinePlatform.YOUTUBE
                            )
                        )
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
        val artist = obj.optString("uploaderName").trim().ifBlank { "YouTube" }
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
            formatLabel = "STREAM",
            bitrateKbps = 128
        )
    }

    private fun fetchYouTubeViaInvidious(baseUrl: String, query: String): OnlineSearchResultBundle {
        val tracks = mutableListOf<TrackEntity>()
        val playlists = mutableListOf<OnlinePlaylistSuggestion>()

        if (query.isBlank()) {
            val body = httpGet("$baseUrl/api/v1/popular") ?: return OnlineSearchResultBundle(emptyList(), emptyList())
            val arr = JSONArray(body)
            for (i in 0 until arr.length().coerceAtMost(12)) {
                val obj = arr.optJSONObject(i) ?: continue
                parseInvidiousVideo(obj)?.let { tracks.add(it) }
            }
        } else {
            val body = httpGet("$baseUrl/api/v1/search?q=${encode(query)}&type=video")
            if (body != null && body.trimStart().startsWith("[")) {
                val arr = JSONArray(body)
                for (i in 0 until arr.length().coerceAtMost(12)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseInvidiousVideo(obj)?.let { tracks.add(it) }
                }
            }
            val plBody = httpGet("$baseUrl/api/v1/search?q=${encode(query)}&type=playlist")
            if (plBody != null && plBody.trimStart().startsWith("[")) {
                val arr = JSONArray(plBody)
                for (i in 0 until arr.length().coerceAtMost(6)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val plId = obj.optString("playlistId").trim()
                    val title = obj.optString("title").trim()
                    if (plId.isBlank() || title.isBlank()) continue
                    val creator = obj.optString("author").trim().ifBlank { "YouTube" }
                    val thumb = obj.optString("playlistThumbnail").trim()
                    val count = obj.optInt("videoCount", 0)
                    playlists.add(
                        OnlinePlaylistSuggestion(
                            id = plId,
                            title = title,
                            creator = creator,
                            artworkUrl = thumb,
                            trackCount = count,
                            platform = OnlinePlatform.YOUTUBE
                        )
                    )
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
        val artist = obj.optString("author").trim().ifBlank { "YouTube" }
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
            formatLabel = "STREAM",
            bitrateKbps = 128
        )
    }

    private fun resolveYouTubeStreamUrl(videoId: String): String? {
        for (base in pipedInstances) {
            val url = runCatching {
                val body = httpGet("$base/streams/$videoId") ?: return@runCatching null
                val json = JSONObject(body)
                val audioStreams = json.optJSONArray("audioStreams") ?: return@runCatching null
                var bestUrl: String? = null
                var bestBitrate = -1
                for (i in 0 until audioStreams.length()) {
                    val s = audioStreams.optJSONObject(i) ?: continue
                    val streamUrl = s.optString("url")
                    if (!streamUrl.startsWith("http")) continue
                    val mime = s.optString("mimeType").lowercase()
                    val bitrate = s.optInt("bitrate", 0) + if (mime.contains("mp4") || mime.contains("m4a")) 50_000 else 0
                    if (bitrate > bestBitrate) {
                        bestBitrate = bitrate
                        bestUrl = streamUrl
                    }
                }
                bestUrl
            }.getOrNull()
            if (url != null) return url
        }

        for (base in invidiousInstances) {
            val url = runCatching {
                val body = httpGet("$base/api/v1/videos/$videoId") ?: return@runCatching null
                val json = JSONObject(body)
                val formats = json.optJSONArray("adaptiveFormats") ?: return@runCatching null
                var bestUrl: String? = null
                var bestBitrate = -1
                for (i in 0 until formats.length()) {
                    val f = formats.optJSONObject(i) ?: continue
                    val type = f.optString("type").lowercase()
                    if (!type.startsWith("audio/")) continue
                    val streamUrl = f.optString("url")
                    if (!streamUrl.startsWith("http")) continue
                    val bitrate = f.optString("bitrate").toIntOrNull() ?: 0
                    if (bitrate > bestBitrate) {
                        bestBitrate = bitrate
                        bestUrl = streamUrl
                    }
                }
                bestUrl
            }.getOrNull()
            if (url != null) return url
        }
        return null
    }

    private fun loadYouTubePlaylistTracks(playlistId: String): List<TrackEntity> {
        for (base in pipedInstances) {
            val tracks: List<TrackEntity>? = runCatching {
                val body = httpGet("$base/playlists/$playlistId") ?: return@runCatching emptyList()
                val arr = JSONObject(body).optJSONArray("relatedStreams") ?: return@runCatching emptyList()
                buildList<TrackEntity> {
                    for (i in 0 until arr.length().coerceAtMost(25)) {
                        val obj = arr.optJSONObject(i) ?: continue
                        parsePipedStreamItem(obj)?.let { add(it) }
                    }
                }
            }.getOrNull()
            if (!tracks.isNullOrEmpty()) return tracks
        }
        for (base in invidiousInstances) {
            val tracks: List<TrackEntity>? = runCatching {
                val body = httpGet("$base/api/v1/playlists/$playlistId") ?: return@runCatching emptyList()
                val arr = JSONObject(body).optJSONArray("videos") ?: return@runCatching emptyList()
                buildList<TrackEntity> {
                    for (i in 0 until arr.length().coerceAtMost(25)) {
                        val obj = arr.optJSONObject(i) ?: continue
                        parseInvidiousVideo(obj)?.let { add(it) }
                    }
                }
            }.getOrNull()
            if (!tracks.isNullOrEmpty()) return tracks
        }
        return emptyList()
    }

    // =========================================================================
    // 3. SOUNDCLOUD (Dynamic client_id Auto-Discovery + v2 Progressive MP3)
    // =========================================================================

    private fun getOrFetchSoundCloudClientId(): String? {
        cachedSoundCloudClientId?.let { return it }
        val homeHtml = httpGet("https://soundcloud.com/discover") ?: return null
        val scriptRegex = Regex("""https://a-v2\.sndcdn\.com/assets/[^"'\s]+\.js""")
        val scripts = scriptRegex.findAll(homeHtml).map { it.value }.toList().takeLast(4).reversed()
        val clientIdRegex = Regex("""client_id\s*[:=]\s*["']([a-zA-Z0-9]{24,40})["']""")
        for (scriptUrl in scripts) {
            val js = httpGet(scriptUrl) ?: continue
            val match = clientIdRegex.find(js)?.groupValues?.getOrNull(1)
            if (!match.isNullOrBlank()) {
                cachedSoundCloudClientId = match
                return match
            }
        }
        return null
    }

    private suspend fun fetchSoundCloud(query: String): OnlineSearchResultBundle = coroutineScope {
        val clientId = getOrFetchSoundCloudClientId()
            ?: return@coroutineScope OnlineSearchResultBundle(emptyList(), emptyList())

        val tracksDeferred = async {
            val url = if (query.isBlank()) {
                "https://api-v2.soundcloud.com/charts?kind=top&genre=soundcloud%3Agenres%3Aall-music&client_id=$clientId&limit=12"
            } else {
                "https://api-v2.soundcloud.com/search/tracks?q=${encode(query)}&client_id=$clientId&limit=12"
            }
            val body = httpGet(url) ?: return@async emptyList()
            val arr = JSONObject(body).optJSONArray("collection") ?: return@async emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val raw = arr.optJSONObject(i) ?: continue
                    val trackObj = raw.optJSONObject("track") ?: raw
                    parseSoundCloudTrack(trackObj)?.let { add(it) }
                }
            }
        }

        val playlistsDeferred = async {
            if (query.isBlank()) return@async emptyList()
            val url = "https://api-v2.soundcloud.com/search/playlists?q=${encode(query)}&client_id=$clientId&limit=6"
            val body = httpGet(url) ?: return@async emptyList()
            val arr = JSONObject(body).optJSONArray("collection") ?: return@async emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optLong("id", 0L)
                    val title = obj.optString("title").trim()
                    if (id <= 0L || title.isBlank()) continue
                    val user = obj.optJSONObject("user")
                    val creator = user?.optString("username")?.trim().orEmpty().ifBlank { "SoundCloud" }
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
        val artist = user?.optString("username")?.trim().orEmpty().ifBlank { "SoundCloud" }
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
            mimeType = "audio/mpeg",
            formatLabel = "MP3",
            bitrateKbps = 128
        )
    }

    private fun resolveSoundCloudStreamUrl(trackId: String): String? {
        val clientId = getOrFetchSoundCloudClientId() ?: return null
        var transcodingUrl = soundCloudTranscodingCache[trackId]
        if (transcodingUrl.isNullOrBlank()) {
            val trackBody = httpGet("https://api-v2.soundcloud.com/tracks/$trackId?client_id=$clientId")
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
        val streamBody = httpGet("$transcodingUrl${sep}client_id=$clientId") ?: return null
        return JSONObject(streamBody).optString("url").takeIf { it.startsWith("http") }
    }

    private fun loadSoundCloudPlaylistTracks(playlistId: String): List<TrackEntity> {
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
            "&fl[]=identifier&fl[]=title&fl[]=creator&sort[]=downloads+desc&rows=10&page=1&output=json"
        val body = httpGet(url) ?: return@coroutineScope OnlineSearchResultBundle(emptyList(), emptyList())
        val docs = JSONObject(body).optJSONObject("response")?.optJSONArray("docs")
            ?: return@coroutineScope OnlineSearchResultBundle(emptyList(), emptyList())

        val itemResults = (0 until docs.length().coerceAtMost(8)).map { idx ->
            async {
                val doc = docs.optJSONObject(idx) ?: return@async null
                val identifier = doc.optString("identifier").trim()
                if (identifier.isBlank()) return@async null
                val itemTitle = parseArchiveStringField(doc, "title").ifBlank { identifier }
                val itemCreator = parseArchiveStringField(doc, "creator").ifBlank { "Internet Archive" }
                val artUrl = "https://archive.org/services/img/$identifier"
                val tracks = withTimeoutOrNull(4500L) {
                    loadArchiveItemTracks(identifier, itemTitle, itemCreator, artUrl)
                }.orEmpty()
                if (tracks.isEmpty()) return@async null
                val playlist = if (tracks.size >= 2) {
                    OnlinePlaylistSuggestion(
                        id = identifier,
                        title = itemTitle,
                        creator = itemCreator,
                        artworkUrl = artUrl,
                        trackCount = tracks.size,
                        platform = OnlinePlatform.ARCHIVE,
                        preloadedTracks = tracks
                    )
                } else null
                tracks.first() to playlist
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
        val body = httpGet("https://archive.org/metadata/$identifier/files") ?: return emptyList()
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
                .ifBlank { fallbackCreator.ifBlank { "Internet Archive" } }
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
            .take(20)
    }

    // =========================================================================
    // 5. HEARTHIS.AT (Open Full-Track Audio & DJ Catalog)
    // =========================================================================

    private fun fetchHearthis(query: String): OnlineSearchResultBundle {
        val url = if (query.isBlank()) {
            "https://api-v2.hearthis.at/?type=popular&count=12"
        } else {
            "https://api-v2.hearthis.at/search/?q=${encode(query)}&type=tracks&count=12"
        }
        val body = httpGet(url) ?: return OnlineSearchResultBundle(emptyList(), emptyList())
        if (!body.trimStart().startsWith("[")) {
            return OnlineSearchResultBundle(emptyList(), emptyList())
        }
        val arr = JSONArray(body)
        val tracks = buildList {
            for (i in 0 until arr.length().coerceAtMost(12)) {
                val obj = arr.optJSONObject(i) ?: continue
                val streamUrl = obj.optString("stream_url").trim()
                    .replace("http://", "https://")
                if (!streamUrl.startsWith("https://")) continue
                val title = obj.optString("title").trim().ifBlank { continue }
                val user = obj.optJSONObject("user")
                val artist = user?.optString("username")?.trim().orEmpty().ifBlank { "Hearthis Artist" }
                val artUrl = obj.optString("artwork_url").trim()
                    .replace("http://", "https://")
                val durationSec = obj.optString("duration").toDoubleOrNull()
                    ?: obj.optDouble("duration", 0.0)
                add(
                    buildOnlineTrack(
                        uriString = streamUrl,
                        title = title,
                        artist = artist,
                        album = obj.optString("genre").trim().ifBlank { "Hearthis" },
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
        return OnlineSearchResultBundle(tracks, emptyList())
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

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun httpGet(url: String): String? {
        val req = Request.Builder().url(url).get().build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }
}
