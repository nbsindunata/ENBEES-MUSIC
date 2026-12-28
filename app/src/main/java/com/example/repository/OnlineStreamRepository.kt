package com.example.repository

import android.content.Context
import android.util.Log
import com.example.data.local.TrackEntity
import com.example.data.online.FailureDiagnosis
import com.example.data.online.IdentityAiJudge
import com.example.data.online.IdentityCandidate
import com.example.data.online.SmartShuffleAiService
import com.example.data.online.YouTubeAuthHelper
import com.example.data.online.YouTubeResolutionStrategy
import com.example.data.online.YouTubeSelfHealingEngine
import com.example.data.online.YouTubeWebViewExtractor
import com.example.player.AudioPlayerManager
import com.example.player.BackupStreamRegistry
import com.example.player.PLAYBACK_HTTP_USER_AGENT
import com.example.player.PowerDataSaverConfig
import com.example.player.StreamHeadersRegistry
import com.example.player.youtube.PermanentlyUnplayableException
import com.example.player.youtube.PlayerClient
import com.example.player.youtube.PlayerClientMatcher
import com.example.player.youtube.SharedYouTubeHttpClient
import com.example.player.youtube.StreamResolver
import com.example.player.youtube.VisitorDataProvider
import com.squareup.moshi.Moshi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.internal.http.HttpMethod
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs
import org.schabi.newpipe.extractor.downloader.Request as NewPipeRequest
import org.schabi.newpipe.extractor.downloader.Response as NewPipeResponse

class OnlineStreamRepository(
    context: Context? = null,
    private val youTubeWebViewExtractor: YouTubeWebViewExtractor? = context?.let { YouTubeWebViewExtractor(it) },
    val selfHealingEngine: YouTubeSelfHealingEngine = YouTubeSelfHealingEngine(),
    val smartShuffleAiService: SmartShuffleAiService = SmartShuffleAiService(),
    private val identityAiJudge: IdentityAiJudge = IdentityAiJudge(),
    newPipeHttpClient: OkHttpClient = SharedYouTubeHttpClient.instance,
    private val cookieProvider: ((String) -> String?)? = null,
    private val visitorDataProvider: VisitorDataProvider = VisitorDataProvider.shared,
    private val streamResolver: StreamResolver? = context?.let { StreamResolver.getInstance(it) }
) {
    private val appContext: Context? = context?.applicationContext
    private val newPipeDownloader by lazy {
        NewPipeOkHttpDownloader(newPipeHttpClient, cookieProvider, visitorDataProvider)
    }

    private val client: OkHttpClient by lazy {
        SharedYouTubeHttpClient.instance.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val builder = original.newBuilder().header("Connection", "keep-alive")
                if (original.header("User-Agent") == null) {
                    builder.header("User-Agent", PLAYBACK_HTTP_USER_AGENT)
                }
                chain.proceed(builder.build())
            }
            .build()
    }

    // Last radio-fill stage summary, surfaced in the queue sheet so a
    // screenshot shows where the fill died (radio hits / filtered /
    // emitted / HTTP error) instead of guessing from a 2-track queue.
    @Volatile var lastRadioFillDiagnostic: String = ""
        private set
    private val _radioFillDiagnosticFlow = MutableStateFlow("")
    val radioFillDiagnosticFlow: StateFlow<String> = _radioFillDiagnosticFlow.asStateFlow()

    private fun setRadioDiagnostic(text: String) {
        lastRadioFillDiagnostic = text
        _radioFillDiagnosticFlow.value = text
    }
    @Volatile private var lastHttpDiagnostic: String = ""

    private val fastClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(2800, TimeUnit.MILLISECONDS)
            .readTimeout(3500, TimeUnit.MILLISECONDS)
            // Hard bound: coroutine timeouts cannot interrupt a blocking
            // socket read, but OkHttp callTimeout can. Without this a
            // single hung search held the whole radio queue fill hostage.
            .callTimeout(4500, TimeUnit.MILLISECONDS)
            .build()
    }

    private data class CachedSearchEntry(
        val timestampMs: Long,
        val bundle: OnlineSearchResultBundle
    )

    private val searchCache = ConcurrentHashMap<String, CachedSearchEntry>()
    private val suggestCache = ConcurrentHashMap<String, List<String>>()

    // Official cover art the app finds by itself (Apple Music/iTunes catalog),
    // keyed by normalized artist_title identity. Empty string = looked up but
    // no confident match; timestamped so misses are retried later, hits are
    // reused for hours instead of re-querying on every home load.
    private val officialArtworkCache = ConcurrentHashMap<String, Pair<Long, String>>()
    private data class CachedRevision(val atMs: Long, val revision: RevisedTrackIdentity?)
    private val revisedIdentityCache = ConcurrentHashMap<String, CachedRevision>()

    private data class CatalogIdentity(
        val title: String,
        val artist: String,
        val album: String,
        val artworkUrl: String?,
        val durationMs: Long
    )

    private val catalogIdentityCache =
        ConcurrentHashMap<String, Pair<Long, List<CatalogIdentity>>>()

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

    @Volatile private var cachedSoundCloudClientId: String? = null
    @Volatile private var cachedYouTubeVisitorData: String? = null
    @Volatile private var cachedYouTubeVisitorDataAtMs: Long = 0L
    @Volatile private var cachedPlayerJsUrl: String? = null
    @Volatile private var cachedPlayerSts: Int? = null
    @Volatile private var cachedPlayerMetaAtMs: Long = 0L
    @Volatile private var preferredPipedBase: String? = null
    @Volatile private var preferredInvidiousBase: String? = null

    private val soundCloudTranscodingCache = ConcurrentHashMap<String, String>()
    private val resolvedStreamUrlCache = ConcurrentHashMap<String, String>()

    // One extraction per track at a time: a click on a featured song joins
    // the warm-up already running for it instead of starting a second,
    // competing extraction from zero.
    private val inFlightResolves =
        ConcurrentHashMap<String, CompletableDeferred<Result<TrackEntity>>>()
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

    fun ensureNewPipeInitialized() {
        if (newPipeInitialized.get()) return
        synchronized(newPipeInitLock) {
            if (!newPipeInitialized.get()) {
                try {
                    NewPipe.init(
                        newPipeDownloader,
                        Localization("id", "ID"),
                        ContentCountry("ID")
                    )
                } catch (t: Throwable) {
                    Log.w(TAG, "NewPipe init guard: ${t.message}")
                } finally {
                    newPipeInitialized.set(true)
                }
            }
        }
    }

    suspend fun searchYouTubeTracks(query: String, limit: Int = 10): Result<OnlineSearchResultBundle> =
        withContext(Dispatchers.IO) {
            try {
                ensureNewPipeInitialized()
                val effectiveQuery = query.trim().ifBlank { "musik populer indonesia official audio" }
                val searchExtractor = ServiceList.YouTube.getSearchExtractor(effectiveQuery)
                searchExtractor.fetchPage()

                val tracks = mutableListOf<TrackEntity>()
                val playlists = mutableListOf<OnlinePlaylistSuggestion>()
                for (item in searchExtractor.initialPage?.items.orEmpty()) {
                    when (item) {
                        is StreamInfoItem -> if (tracks.size < limit) mapStreamInfoItemToTrack(item)?.let(tracks::add)
                        is PlaylistInfoItem -> if (playlists.size < 4) mapPlaylistInfoItem(item)?.let(playlists::add)
                    }
                }
                Result.success(
                    OnlineSearchResultBundle(
                        tracks = tracks.distinctBy { it.uriString },
                        playlists = playlists.distinctBy { it.id }
                    )
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Result.failure(IllegalStateException(toFriendlyErrorMessage(t, isSearch = true), t))
            }
        }

    suspend fun extractBestYouTubeAudioStream(
        videoUrlOrId: String,
        excludedClients: Set<String> = emptySet()
    ): Result<ExtractedYouTubeAudio> =
        withContext(Dispatchers.IO) {
            try {
                ensureNewPipeInitialized()
                visitorDataProvider.ensureVisitorData(refresh = false)
                val watchUrl = toYouTubeWatchUrl(videoUrlOrId)
                    ?: return@withContext Result.failure(IllegalArgumentException("Tautan video YouTube tidak valid."))

                val streamExtractor = ServiceList.YouTube.getStreamExtractor(watchUrl)
                streamExtractor.fetchPage()

                val normalizedExcluded = excludedClients.map { it.trim().uppercase() }.toSet()
                val validAudioStreams = streamExtractor.audioStreams.orEmpty().filter { stream ->
                    val url = stream.content?.trim().orEmpty()
                    url.startsWith("http", ignoreCase = true)
                }.let { allValid ->
                    if (normalizedExcluded.isEmpty()) allValid
                    else allValid.filter { stream ->
                        val c = PlayerClientMatcher.extractClientNameParam(stream.content)
                        c == null || c !in normalizedExcluded
                    }
                }
                if (validAudioStreams.isEmpty()) {
                    return@withContext Result.failure(
                        IllegalStateException("Stream audio YouTube tidak tersedia untuk lagu ini.")
                    )
                }

                val rankedStreams = selectRankedAudioStreams(validAudioStreams)
                val best = rankedStreams.firstOrNull()
                    ?: return@withContext Result.failure(
                        IllegalStateException("Stream audio YouTube belum tersedia untuk lagu ini.")
                    )

                val streamUrl = best.content.trim()
                val primaryProfile = PlayerClientMatcher.forStreamUrl(streamUrl)
                val isHls = best.deliveryMethod == DeliveryMethod.HLS || streamUrl.contains(".m3u8", ignoreCase = true)
                val cookies = if (primaryProfile.isNative) null else cookieProvider?.invoke(streamUrl)
                StreamHeadersRegistry.registerHeaders(
                    url = streamUrl,
                    userAgent = primaryProfile.userAgent,
                    referer = primaryProfile.referer,
                    origin = primaryProfile.origin,
                    cookie = cookies
                )

                val backupUrls = mutableListOf<String>()
                for (backup in rankedStreams.drop(1)) {
                    val bUrl = backup.content?.trim().orEmpty()
                    if (bUrl.isNotBlank() && bUrl != streamUrl) {
                        val bProfile = PlayerClientMatcher.forStreamUrl(bUrl)
                        val bCookies = if (bProfile.isNative) null else cookieProvider?.invoke(bUrl)
                        StreamHeadersRegistry.registerHeaders(
                            url = bUrl,
                            userAgent = bProfile.userAgent,
                            referer = bProfile.referer,
                            origin = bProfile.origin,
                            cookie = bCookies
                        )
                        backupUrls.add(bUrl)
                    }
                }
                if (backupUrls.isNotEmpty()) {
                    BackupStreamRegistry.registerBackupStreams(streamUrl, backupUrls)
                }

                val mediaFormat = best.format
                val isOpus = mediaFormat == MediaFormat.WEBMA_OPUS ||
                    mediaFormat == MediaFormat.OPUS ||
                    mediaFormat == MediaFormat.WEBMA ||
                    mediaFormat?.mimeType?.contains("webm", ignoreCase = true) == true
                val isMp3 = mediaFormat == MediaFormat.MP3
                val rawBitrate = maxOf(best.averageBitrate, best.bitrate)
                val kbps = when {
                    rawBitrate > 1_000 -> (rawBitrate / 1_000).coerceIn(48, 512)
                    rawBitrate > 0 -> rawBitrate.coerceIn(48, 512)
                    else -> 128
                }

                Result.success(
                    ExtractedYouTubeAudio(
                        streamUrl = streamUrl,
                        userAgent = primaryProfile.userAgent,
                        formatLabel = when {
                            isMp3 -> "MP3"
                            isOpus -> "OPUS"
                            else -> "AAC"
                        },
                        mimeType = when {
                            isHls -> "application/x-mpegURL"
                            isMp3 -> "audio/mpeg"
                            isOpus -> "audio/webm"
                            else -> "audio/mp4"
                        },
                        bitrateKbps = kbps,
                        sampleRateHz = if (isOpus) 48000 else 44100,
                        backupStreamUrls = backupUrls
                    )
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Result.failure(IllegalStateException(toFriendlyErrorMessage(t, isSearch = false), t))
            }
        }

    suspend fun loadYouTubeNewPipePlaylistTracks(
        playlistUrlOrId: String,
        limit: Int = 15
    ): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
        try {
            ensureNewPipeInitialized()
            visitorDataProvider.ensureVisitorData(refresh = false)
            val clean = playlistUrlOrId.trim()
            val playlistUrl = if (clean.startsWith("http", ignoreCase = true)) clean
            else "https://www.youtube.com/playlist?list=$clean"
            val playlistExtractor = ServiceList.YouTube.getPlaylistExtractor(playlistUrl)
            playlistExtractor.fetchPage()
            val tracks = playlistExtractor.initialPage?.items
                .orEmpty()
                .filterIsInstance<StreamInfoItem>()
                .mapNotNull { mapStreamInfoItemToTrack(it) }
                .take(limit)
            Result.success(tracks)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(IllegalStateException(toFriendlyErrorMessage(t, isSearch = true), t))
        }
    }

    private fun mapStreamInfoItemToTrack(item: StreamInfoItem): TrackEntity? {
        val videoUrl = item.url?.trim().orEmpty()
        val videoId = extractVideoIdFromUrl(videoUrl) ?: return null
        val durationSec = item.duration
        if (durationSec <= 0L) return null
        val title = item.name?.trim().orEmpty().ifBlank { return null }
        val artist = item.uploaderName?.trim().orEmpty().ifBlank { "Artis Online" }
        val highestThumb = item.thumbnails.orEmpty()
            .filter { !it.url.isNullOrBlank() }
            .maxByOrNull { it.width.coerceAtLeast(0) * it.height.coerceAtLeast(0) }
            ?.url
            ?.replace("http://", "https://")
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        return buildOnlineTrack(
            uriString = "enbees://youtube/$videoId",
            title = title,
            artist = artist,
            album = "YouTube",
            durationMs = durationSec * 1000L,
            artworkUrl = highestThumb,
            platform = OnlinePlatform.YOUTUBE,
            mimeType = "audio/mp4",
            formatLabel = "AAC",
            sampleRateHz = 44100,
            bitDepth = 16,
            bitrateKbps = 128
        )
    }

    private fun mapPlaylistInfoItem(item: PlaylistInfoItem): OnlinePlaylistSuggestion? {
        val rawUrl = item.url?.trim().orEmpty()
        val listId = Regex("""[?&]list=([^&]+)""").find(rawUrl)?.groupValues?.getOrNull(1)
            ?: rawUrl.takeIf { it.isNotBlank() } ?: return null
        val title = item.name?.trim().orEmpty().ifBlank { return null }
        val creator = item.uploaderName?.trim().orEmpty().ifBlank { "Koleksi Pilihan" }
        val thumb = item.thumbnails.orEmpty()
            .filter { !it.url.isNullOrBlank() }
            .maxByOrNull { it.width.coerceAtLeast(0) * it.height.coerceAtLeast(0) }
            ?.url?.replace("http://", "https://").orEmpty()

        return OnlinePlaylistSuggestion(
            id = listId,
            title = title,
            creator = creator,
            artworkUrl = thumb,
            trackCount = item.streamCount.toInt().coerceAtLeast(0),
            platform = OnlinePlatform.YOUTUBE
        )
    }

    private class NewPipeOkHttpDownloader(
        private val client: OkHttpClient,
        private val cookieProvider: ((String) -> String?)? = null,
        private val visitorDataProvider: VisitorDataProvider? = null
    ) : Downloader() {
        @Throws(IOException::class, ReCaptchaException::class)
        override fun execute(request: NewPipeRequest): NewPipeResponse {
            val httpMethod = request.httpMethod()
            val url = request.url()
            val dataToSend = request.dataToSend()
            val requestBody: RequestBody? = when {
                dataToSend != null -> dataToSend.toRequestBody(null)
                HttpMethod.requiresRequestBody(httpMethod) -> ByteArray(0).toRequestBody(null)
                else -> null
            }

            val builder = Request.Builder().url(url).method(httpMethod, requestBody)
            var hasUserAgent = false
            var hasAcceptLanguage = false
            var hasCookie = false
            var hasAuthorization = false
            var hasVisitorId = false
            var clientNameHeader: String? = null

            for ((headerName, headerValues) in request.headers()) {
                when {
                    headerName.equals("User-Agent", true) -> hasUserAgent = true
                    headerName.equals("Accept-Language", true) -> hasAcceptLanguage = true
                    headerName.equals("Cookie", true) -> hasCookie = true
                    headerName.equals("Authorization", true) -> hasAuthorization = true
                    headerName.equals("X-Goog-Visitor-Id", true) -> hasVisitorId = true
                    headerName.equals("X-YouTube-Client-Name", true) ->
                        clientNameHeader = headerValues.firstOrNull()?.trim()
                }
                for (value in headerValues) builder.addHeader(headerName, value)
            }

            if (!hasUserAgent) builder.header("User-Agent", NEWPIPE_DESKTOP_USER_AGENT)
            if (!hasAcceptLanguage) {
                val lang = request.localization()?.localizationCode ?: "id-ID"
                builder.header("Accept-Language", "$lang,en;q=0.8")
            }

            val isGoogleVideo = PlayerClientMatcher.isGoogleVideoUrl(url)
            if (!hasVisitorId && !isGoogleVideo && YouTubeAuthHelper.isYouTubeApiHost(url)) {
                visitorDataProvider?.visitorData?.takeIf { it.isNotBlank() }?.let { vData ->
                    builder.header("X-Goog-Visitor-Id", vData)
                }
            }

            val isWebClientRequest = clientNameHeader == null ||
                clientNameHeader !in setOf("3", "5", "14", "21", "28", "29", "30")
            if (isWebClientRequest && !isGoogleVideo && YouTubeAuthHelper.isYouTubeApiHost(url)) {
                val cookies = cookieProvider?.invoke(url)?.takeIf { it.isNotBlank() }
                if (cookies != null) {
                    if (!hasCookie) builder.header("Cookie", cookies)
                    if (!hasAuthorization) {
                        YouTubeAuthHelper.buildSapisidAuthorizationHeader(cookies)?.let { sapisidAuth ->
                            builder.header("Authorization", sapisidAuth)
                            builder.header("Origin", "https://www.youtube.com")
                            builder.header("X-Origin", "https://www.youtube.com")
                            builder.header("X-Goog-AuthUser", "0")
                        }
                    }
                }
            }

            val builtRequest = builder.build()
            return SharedYouTubeHttpClient.executeWithRetry(maxRetries = 2) {
                client.newCall(builtRequest).execute().use { okResponse ->
                    if (okResponse.code == 429) throw ReCaptchaException("reCaptcha Challenge requested", url)
                    NewPipeResponse(
                        okResponse.code,
                        okResponse.message,
                        okResponse.headers.toMultimap(),
                        okResponse.body?.string().orEmpty(),
                        okResponse.request.url.toString()
                    )
                }
            }
        }
    }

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

    private fun trackWithCachedUrl(track: TrackEntity, cachedUrl: String): TrackEntity {
        val cachedIsHls = AudioPlayerManager.isHlsMediaSource(cachedUrl, track.mimeType)
        return track.copy(
            uriString = cachedUrl,
            canonicalUri = track.stableId,
            mimeType = if (cachedIsHls) "application/x-mpegURL" else track.mimeType
        )
    }

    private fun buildOrderedBaseUrls(preferred: String?, all: List<String>): List<String> = buildList {
        preferred?.let { add(it) }
        all.filterNot { it == preferred }.forEach { add(it) }
    }

    private fun buildMergedSearchBundle(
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
                        isChildrensOrNoveltyTrack(track) ||
                            isGenericBackgroundBeatTrack(track) ||
                            isBannedIndianDiscoveryTrack(track) ||
                            isNonOriginalDiscoveryTrack(track)
                    }
                } else {
                    list
                }
            }

        val sortedTracks = sortBySearchRelevanceThenQuality(
            dedupeSameSongPerPlatform(uniqueTracks, cleanQuery),
            cleanQuery
        )
        val mergedPlaylists = interleaveLists(bundles.map { it.playlists })
            .distinctBy { "${it.platform.name}:${it.id}" }
            .let { playlists ->
                if (cleanQuery.isBlank()) {
                    playlists.filterNot { playlist ->
                        isChildrensOrNoveltyText("${playlist.title} ${playlist.creator}") ||
                            isGenericBackgroundBeatText("${playlist.title} ${playlist.creator}") ||
                            playlist.platform == OnlinePlatform.JIOSAAVN ||
                            isIndianOrBollywoodText("${playlist.title} ${playlist.creator}")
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
    private fun dedupeSameSongPerPlatform(
        tracks: List<TrackEntity>,
        cleanQuery: String
    ): List<TrackEntity> {
        if (tracks.size < 2) return tracks
        fun qualityScore(t: TrackEntity): Double =
            (if (t.isHiRes) 1000.0 else 0.0) +
                (if (t.isLossless) 700.0 else 0.0) +
                t.bitrateKbps.toDouble() +
                t.sampleRateHz / 1000.0 +
                computeOriginalityScore(t, cleanQuery) +
                (if (t.filePath.startsWith("http", ignoreCase = true)) 25.0 else 0.0)
        val queryNorm = MetadataParser.normalize(cleanQuery)
        val groups = tracks.groupBy { t ->
            val coreTitle = normalizeTitleForDuplicate(cleanRawTrackTitle(t.title))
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
                .map { MetadataParser.normalize(cleanRawArtist(it.artist)) }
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

    private suspend fun fetchCatalogIdentities(query: String): List<CatalogIdentity> {
        val key = query.lowercase().trim()
        val now = System.currentTimeMillis()
        catalogIdentityCache[key]?.let { (at, list) ->
            if (now - at < 30 * 60_000L) return list
        }
        var identities = emptyList<CatalogIdentity>()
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
                        CatalogIdentity(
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

    private fun hasVersionMarker(text: String): Boolean {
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
    private suspend fun originalizeSearchResults(
        bundle: OnlineSearchResultBundle,
        cleanQuery: String
    ): OnlineSearchResultBundle {
        if (cleanQuery.isBlank() || bundle.tracks.isEmpty()) return bundle
        if (hasVersionMarker(cleanQuery)) return bundle
        val identities = runCatching { fetchCatalogIdentities(cleanQuery) }
            .getOrDefault(emptyList())
        if (identities.isEmpty()) return bundle

        val stopwords = setOf(
            "official", "audio", "video", "lyrics", "lirik", "mp3",
            "full", "album", "music", "musik", "lagu", "song"
        )
        val queryTokens = tokenizeForMatch(cleanQuery).filter { it !in stopwords }.toSet()
        fun coreTitleOf(title: String): String =
            normalizeTitleForDuplicate(cleanRawTrackTitle(title))

        val primary = identities
            .filterNot { hasVersionMarker(it.title) }
            .maxByOrNull { id ->
                val titleTokens = tokenizeForMatch(id.title).toSet()
                val artistTokens = tokenizeForMatch(id.artist).toSet()
                val titleInQuery = if (titleTokens.isNotEmpty() &&
                    queryTokens.containsAll(titleTokens)
                ) 100.0 else tokenOverlapScore(titleTokens, queryTokens) * 60.0
                val artistInQuery = if (artistTokens.any { it in queryTokens }) 40.0 else 0.0
                titleInQuery + artistInQuery
            }
        val primaryTitleTokens = primary?.let { tokenizeForMatch(it.title).toSet() }.orEmpty()
        val primaryArtistTokens = primary?.let { tokenizeForMatch(it.artist).toSet() }.orEmpty()
        val specificSongQuery = primary != null &&
            primaryTitleTokens.isNotEmpty() &&
            queryTokens.containsAll(primaryTitleTokens) &&
            (primaryArtistTokens.any { it in queryTokens } ||
                queryTokens.size <= primaryTitleTokens.size + 1)

        fun isOriginalMatch(track: TrackEntity, id: CatalogIdentity): Boolean {
            if (coreTitleOf(track.title) != coreTitleOf(id.title)) return false
            if (hasVersionMarker(track.title) || hasVersionMarker(track.album)) return false
            val durationOk = track.durationMs == 0L || id.durationMs == 0L ||
                kotlin.math.abs(track.durationMs - id.durationMs) <= 15_000L
            if (!durationOk) return false
            val artistOverlap = tokenOverlapScore(
                tokenizeForMatch(cleanRawArtist(track.artist)),
                tokenizeForMatch(id.artist)
            )
            if (artistOverlap >= 0.34) return true
            if (hasBrokenOnlineArtist(track)) return true
            val artistNorm = MetadataParser.normalize(cleanRawArtist(track.artist))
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

        fun originalized(track: TrackEntity, id: CatalogIdentity): TrackEntity =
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
                !hasVersionMarker(id.title) && isOriginalMatch(track, id)
            }
            if (match != null) originalized(track, match) else track
        }
        return bundle.copy(tracks = updated)
    }

    fun searchUnifiedStreaming(query: String): Flow<Result<OnlineSearchResultBundle>> = channelFlow {
        val cleanQuery = query.trim()
        val cacheKey = cleanQuery.lowercase()
        val cached = searchCache[cacheKey]
        val now = System.currentTimeMillis()
        if (cached != null && now - cached.timestampMs < 3 * 60_000L) {
            send(Result.success(
                if (cleanQuery.isBlank()) banIndianFromDiscoveryBundle(cached.bundle)
                else cached.bundle
            ))
            return@channelFlow
        }

        // Prewarm the catalog identity lookup in parallel with platform
        // searches so originalizing the first merged emission is free.
        if (cleanQuery.isNotBlank()) {
            launch(Dispatchers.IO) {
                runCatching { fetchCatalogIdentities(cleanQuery) }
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
                        originalizeSearchResults(buildMergedSearchBundle(collectedBundles, cleanQuery), cleanQuery).also { lastEmittedBundle = it }
                    }
                    if (merged.tracks.isNotEmpty() || merged.playlists.isNotEmpty()) send(Result.success(merged))
                }
            })
            add(launch(Dispatchers.IO) {
                withTimeoutOrNull(3600L) { runCatching { fetchAudius(cleanQuery) }.getOrNull() }?.let { b ->
                    val merged = mutex.withLock {
                        collectedBundles.add(b)
                        originalizeSearchResults(buildMergedSearchBundle(collectedBundles, cleanQuery), cleanQuery).also { lastEmittedBundle = it }
                    }
                    if (merged.tracks.isNotEmpty() || merged.playlists.isNotEmpty()) send(Result.success(merged))
                }
            })
            add(launch(Dispatchers.IO) {
                withTimeoutOrNull(3800L) { runCatching { fetchSoundCloud(cleanQuery) }.getOrNull() }?.let { b ->
                    val merged = mutex.withLock {
                        collectedBundles.add(b)
                        originalizeSearchResults(buildMergedSearchBundle(collectedBundles, cleanQuery), cleanQuery).also { lastEmittedBundle = it }
                    }
                    if (merged.tracks.isNotEmpty() || merged.playlists.isNotEmpty()) send(Result.success(merged))
                }
            })
            add(launch(Dispatchers.IO) {
                withTimeoutOrNull(3500L) { runCatching { fetchJioSaavn(cleanQuery) }.getOrNull() }?.let { b ->
                    val merged = mutex.withLock {
                        collectedBundles.add(b)
                        originalizeSearchResults(buildMergedSearchBundle(collectedBundles, cleanQuery), cleanQuery).also { lastEmittedBundle = it }
                    }
                    if (merged.tracks.isNotEmpty() || merged.playlists.isNotEmpty()) send(Result.success(merged))
                }
            })
            add(launch(Dispatchers.IO) {
                withTimeoutOrNull(3600L) { runCatching { fetchArchive(cleanQuery) }.getOrNull() }?.let { b ->
                    val merged = mutex.withLock {
                        collectedBundles.add(b)
                        originalizeSearchResults(buildMergedSearchBundle(collectedBundles, cleanQuery), cleanQuery).also { lastEmittedBundle = it }
                    }
                    if (merged.tracks.isNotEmpty() || merged.playlists.isNotEmpty()) send(Result.success(merged))
                }
            })
            add(launch(Dispatchers.IO) {
                withTimeoutOrNull(3200L) { runCatching { fetchCcMixter(cleanQuery) }.getOrNull() }?.let { b ->
                    val merged = mutex.withLock {
                        collectedBundles.add(b)
                        originalizeSearchResults(buildMergedSearchBundle(collectedBundles, cleanQuery), cleanQuery).also { lastEmittedBundle = it }
                    }
                    if (merged.tracks.isNotEmpty() || merged.playlists.isNotEmpty()) send(Result.success(merged))
                }
            })
            add(launch(Dispatchers.IO) {
                withTimeoutOrNull(3200L) { runCatching { fetchHearthis(cleanQuery) }.getOrNull() }?.let { b ->
                    val merged = mutex.withLock {
                        collectedBundles.add(b)
                        originalizeSearchResults(buildMergedSearchBundle(collectedBundles, cleanQuery), cleanQuery).also { lastEmittedBundle = it }
                    }
                    if (merged.tracks.isNotEmpty() || merged.playlists.isNotEmpty()) send(Result.success(merged))
                }
            })
            add(launch(Dispatchers.IO) {
                withTimeoutOrNull(3500L) { runCatching { fetchBandcamp(cleanQuery) }.getOrNull() }?.let { b ->
                    val merged = mutex.withLock {
                        collectedBundles.add(b)
                        originalizeSearchResults(buildMergedSearchBundle(collectedBundles, cleanQuery), cleanQuery).also { lastEmittedBundle = it }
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
                searchCache[cacheKey] = CachedSearchEntry(System.currentTimeMillis(), bundleToCache)
            }
        }
    }

    suspend fun searchUnified(
        query: String,
        includeJioSaavn: Boolean = true
    ): Result<OnlineSearchResultBundle> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        val cacheKey = if (includeJioSaavn) cleanQuery.lowercase() else "${cleanQuery.lowercase()}|no_saavn"
        val cached = searchCache[cacheKey]
        val now = System.currentTimeMillis()
        if (cached != null && now - cached.timestampMs < 3 * 60_000L) {
            return@withContext Result.success(
                if (cleanQuery.isBlank()) banIndianFromDiscoveryBundle(cached.bundle)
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

            val mergedBundle = buildMergedSearchBundle(bundles, cleanQuery)
            val resultBundle = if (cleanQuery.isBlank()) {
                banIndianFromDiscoveryBundle(
                    enrichDiscoveryArtwork(mergedBundle, resortTrending = true)
                )
            } else {
                originalizeSearchResults(mergedBundle, cleanQuery)
            }
            if (resultBundle.tracks.isNotEmpty()) {
                val hasYouTube = resultBundle.tracks.any { OnlinePlatform.fromTrack(it) == OnlinePlatform.YOUTUBE }
                if (hasYouTube) {
                    searchCache[cacheKey] = CachedSearchEntry(System.currentTimeMillis(), resultBundle)
                }
            }
            Result.success(resultBundle)
        }
    }

    /**
     * Online Home, YouTube-Music-first staged loading (user direction
     * 2026-12-26, Vivi lesson): the home must look ready immediately,
     * not spin while eight platforms race. Cached bundle emits first
     * when present; then YouTube results emit as soon as they land;
     * the other platforms join gradually afterwards and each arrival
     * re-emits the merged bundle. Manual search stays all-platform
     * (searchUnifiedStreaming). Artwork enrichment runs last so it
     * never delays first paint.
     */
    fun searchDiscoveryStreaming(
        favoriteGenres: List<String>,
        favoriteArtists: List<String>,
        dislikedIds: Set<String> = emptySet(),
        dislikedIdentityKeys: Set<String> = emptySet()
    ): Flow<Result<OnlineSearchResultBundle>> = channelFlow {
        val cleanArtists = favoriteArtists.map { it.trim() }
            .filter { it.isNotBlank() }.distinctBy { it.lowercase() }
        val cleanGenres = favoriteGenres.map { it.trim() }
            .filter { it.isNotBlank() }.distinctBy { it.lowercase() }
        val personalized = cleanArtists.isNotEmpty() || cleanGenres.isNotEmpty()
        // Home follows the user's Taste selection when set (artists
        // first, then genres), filled out with curated trending.
        // YT Music Songs search + junk filters keep uploads out.
        val tasteQueries = (cleanArtists.take(2).map { "$it lagu" } +
            cleanGenres.take(2).map { "$it hits terpopuler" })
        // Default (no Taste set): top global only.
        val queries = if (tasteQueries.isEmpty()) listOf(
            "billboard hot 100 top songs",
            "global top 50 songs",
            "lagu indonesia hits terpopuler",
            "lagu viral indonesia terpopuler"
        ) else (tasteQueries + listOf(
            "billboard hot 100 top songs",
            "global top 50 songs"
        )).distinct().take(4)
        val cacheKey = if (personalized) {
            "yt-taste|" + (cleanArtists + cleanGenres).joinToString("|").lowercase()
        } else "yt-home-global4"
        val cached = searchCache[cacheKey]
        if (cached != null &&
            System.currentTimeMillis() - cached.timestampMs < 30 * 60_000L &&
            cached.bundle.tracks.isNotEmpty()
        ) {
            send(Result.success(
                filterOutDislikedBundle(cached.bundle, dislikedIds, dislikedIdentityKeys)
            ))
        }

        val normArtists = cleanArtists.map { MetadataParser.normalize(it) }
            .filter { it.isNotBlank() }.toSet()
        val normGenres = cleanGenres.map { it.lowercase() }
        fun present(bundles: List<OnlineSearchResultBundle>): OnlineSearchResultBundle {
            val rawMerged = buildMergedSearchBundle(bundles, "")
            // Home shows original songs only: no covers, live,
            // remix, karaoke, compilations or junk uploads.
            val junkMarkers = listOf(
                "cover", "live", "remix", "karaoke", "instrumental",
                "acoustic version", "sped up", "slowed", "nightcore",
                "compilation", "full album", "nonstop", "1 hour",
                "top hits", "top 100", "top 50", "top 40", "hits 20", "pop-20", "pop 20", "best songs", "playlist", "lyrics video", "sexy love", "love songs", "romantic songs", "instrumental music", "background music", "relaxing music", "sleep music", "study music", "cafe music", "jazz music",
                "status wa", "story wa", "terbaru", "lagu galau",
                "lagu romantis", "lagu populer", "lagu sedih",
                "slow rock indonesia", "pop rock indonesia",
                "lagu indonesia", "official video", "music video"
            )
            val merged = rawMerged.copy(tracks = rawMerged.tracks.filter { track ->
                val text = "${track.title} ${track.artist} ${track.album}".lowercase()
                !track.title.contains("|") &&
                    junkMarkers.none { text.contains(it) } &&
                    (track.durationMs == 0L || track.durationMs in 60_000L..600_000L)
            })
            if (!personalized) {
                val order = bundles.flatMap { it.tracks }
                    .mapIndexed { index, track -> track.uriString to index }.toMap()
                return merged.copy(tracks = merged.tracks.sortedBy {
                    order[it.uriString] ?: Int.MAX_VALUE
                })
            }
            val reranked = merged.tracks.sortedByDescending { track ->
                val parsed = MetadataParser.parse(track)
                val artistNorm = MetadataParser.normalize(parsed.trueArtist)
                val lowerText = "${track.title} ${track.artist} ${track.album}".lowercase()
                val artistMatch = if (artistNorm.isNotBlank() && artistNorm in normArtists) 3.0 else 0.0
                val genreMatch = if (normGenres.any { g -> lowerText.contains(g) }) 1.4 else 0.0
                artistMatch + genreMatch + computeHypeQualityScore(track)
            }
            return merged.copy(tracks = reranked)
        }

        val mutex = Mutex()
        val collected = mutableListOf<Pair<Int, OnlineSearchResultBundle>>()
        var lastEmitted: OnlineSearchResultBundle? = null
        val ytGate = CompletableDeferred<Unit>()
        suspend fun offer(bundle: OnlineSearchResultBundle?, queryIndex: Int = 0) {
            if (bundle == null) return
            val merged = mutex.withLock {
                collected.add(queryIndex to bundle)
                present(collected.sortedBy { it.first }.map { it.second })
                    .also { lastEmitted = it }
            }
            if (merged.tracks.isNotEmpty() || merged.playlists.isNotEmpty()) {
                send(Result.success(
                    filterOutDislikedBundle(merged, dislikedIds, dislikedIdentityKeys)
                ))
            }
        }

        val jobs = mutableListOf<kotlinx.coroutines.Job>()
        // Stage 1: official YouTube Music home first (original
        // songs), search queries only as fallback filler.
        // YT Music home browse removed: it returns localized
        // personalized junk (dangdut uploads) ahead of queries.
        queries.forEachIndexed { queryIndex, q ->
            jobs += launch(Dispatchers.IO) {
                val b = withTimeoutOrNull(7500L) {
                    val songs = runCatching { fetchYouTubeMusicSongs(q, globalLocale = tasteQueries.isEmpty() && (q.contains("billboard") || q.contains("global"))) }
                        .getOrDefault(emptyList())
                    if (songs.isNotEmpty()) {
                        OnlineSearchResultBundle(songs, emptyList())
                    } else {
                        runCatching { fetchYouTube(q) }.getOrNull()
                    }
                }
                if (b != null && b.tracks.isNotEmpty() && !ytGate.isCompleted) {
                    ytGate.complete(Unit)
                }
                offer(b, queryIndex)
            }
        }
        // Gate opens on first YouTube bundle, or after 2.5s so a slow
        // YouTube never blocks the rest forever.
        launch(Dispatchers.IO) {
            delay(2500L)
            if (!ytGate.isCompleted) ytGate.complete(Unit)
        }
        // Home is full YouTube Music (user direction 2026-12-26):
        // casual users get a fast, coherent home + official radio;
        // multi-platform only appears in manual search, where
        // audiophile users pick the highest-quality copy.
        jobs.joinAll()

        val finalBundle = lastEmitted
        if (finalBundle == null || finalBundle.tracks.isEmpty()) {
            if (cached == null) {
                send(Result.failure(IllegalStateException(
                    "Tidak dapat terhubung ke layanan musik online. Periksa koneksi internet Anda."
                )))
            }
            return@channelFlow
        }
        // Stage 3: official artwork enrichment, after the home is live.
        val enriched = runCatching {
            enrichDiscoveryArtwork(finalBundle, resortTrending = !personalized)
        }.getOrDefault(finalBundle)
        if (enriched.tracks.isNotEmpty()) {
            searchCache[cacheKey] = CachedSearchEntry(System.currentTimeMillis(), enriched)
        }
        if (enriched != finalBundle) {
            send(Result.success(
                filterOutDislikedBundle(enriched, dislikedIds, dislikedIdentityKeys)
            ))
        }
    }

    suspend fun searchPersonalizedDiscovery(
        favoriteGenres: List<String>,
        favoriteArtists: List<String>,
        spotifyTopArtists: List<String> = emptyList(),
        spotifyTopTracks: List<String> = emptyList(),
        dislikedIds: Set<String> = emptySet(),
        dislikedIdentityKeys: Set<String> = emptySet()
    ): Result<OnlineSearchResultBundle> = withContext(Dispatchers.IO) {
        val cleanArtists = (spotifyTopArtists + favoriteArtists)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
        val cleanGenres = favoriteGenres
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
        val cleanSpotifyTracks = spotifyTopTracks
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }

        if (cleanArtists.isEmpty() && cleanGenres.isEmpty() && cleanSpotifyTracks.isEmpty()) {
            return@withContext searchUnified("", includeJioSaavn = false).map { bundle ->
                filterOutDislikedBundle(bundle, dislikedIds, dislikedIdentityKeys)
            }
        }

        val discoveryQueries = buildList {
            cleanSpotifyTracks.take(2).forEach { trackQuery ->
                add("$trackQuery official audio")
            }
            cleanArtists.take(3).forEach { artist ->
                add("$artist top hits official audio")
            }
            cleanGenres.take(3).forEach { genre ->
                add("$genre trending hits official audio")
            }
        }.distinct().take(4)

        val cacheKey = "personalized|" + discoveryQueries.joinToString("|").lowercase()
        val cached = searchCache[cacheKey]
        val now = System.currentTimeMillis()
        if (cached != null && now - cached.timestampMs < 3 * 60_000L) {
            return@withContext Result.success(
                filterOutDislikedBundle(cached.bundle, dislikedIds, dislikedIdentityKeys)
            )
        }

        coroutineScope {
            val bundles = discoveryQueries.flatMap { q ->
                listOf(
                    async { withTimeoutOrNull(7500L) { runCatching { fetchYouTube(q) }.getOrNull() } },
                    async { withTimeoutOrNull(3400L) { runCatching { fetchSoundCloud(q) }.getOrNull() } },
                    async { withTimeoutOrNull(3200L) { runCatching { fetchAudius(q) }.getOrNull() } }
                )
            }.awaitAll().filterNotNull()

            if (bundles.isEmpty()) {
                return@coroutineScope searchUnified("", includeJioSaavn = false).map { bundle ->
                    filterOutDislikedBundle(bundle, dislikedIds, dislikedIdentityKeys)
                }
            }

            val normArtists = cleanArtists.map { MetadataParser.normalize(it) }.filter { it.isNotBlank() }.toSet()
            val normGenres = cleanGenres.map { it.lowercase() }
            val merged = buildMergedSearchBundle(bundles, "")
            val rerankedTracks = merged.tracks.sortedByDescending { track ->
                val parsed = MetadataParser.parse(track)
                val artistNorm = MetadataParser.normalize(parsed.trueArtist)
                val lowerText = "${track.title} ${track.artist} ${track.album}".lowercase()
                val artistMatch = if (artistNorm.isNotBlank() && artistNorm in normArtists) 3.0 else 0.0
                val genreMatch = if (normGenres.any { g -> lowerText.contains(g) }) 1.4 else 0.0
                artistMatch + genreMatch + computeHypeQualityScore(track)
            }
            // Keep the personalized order, just attach official artwork to
            // the tracks that will actually be shown near the top.
            val finalBundle = enrichDiscoveryArtwork(
                merged.copy(tracks = rerankedTracks),
                resortTrending = false
            )
            if (finalBundle.tracks.isNotEmpty()) {
                searchCache[cacheKey] = CachedSearchEntry(System.currentTimeMillis(), finalBundle)
            }
            Result.success(filterOutDislikedBundle(finalBundle, dislikedIds, dislikedIdentityKeys))
        }
    }

    private fun filterOutDislikedBundle(
        bundle: OnlineSearchResultBundle,
        dislikedIds: Set<String>,
        dislikedIdentityKeys: Set<String>
    ): OnlineSearchResultBundle {
        // Discovery/home only: Indian songs and non-original variants
        // (remix/cover/live) never appear here, even from a bundle
        // cached before these bans. Explicit search does not pass
        // through this filter.
        val banned = banIndianFromDiscoveryBundle(bundle)
        if (dislikedIds.isEmpty() && dislikedIdentityKeys.isEmpty()) return banned
        val filteredTracks = banned.tracks.filterNot { track ->
            val idKey = trueIdentityKeyOrNull(track)
            track.stableId in dislikedIds ||
                track.uriString in dislikedIds ||
                (idKey != null && idKey in dislikedIdentityKeys)
        }
        return banned.copy(tracks = filteredTracks)
    }

    private fun banIndianFromDiscoveryBundle(
        bundle: OnlineSearchResultBundle
    ): OnlineSearchResultBundle = bundle.copy(
        tracks = bundle.tracks.filterNot {
            isBannedIndianDiscoveryTrack(it) || isNonOriginalDiscoveryTrack(it)
        },
        playlists = bundle.playlists.filterNot { playlist ->
            playlist.platform == OnlinePlatform.JIOSAAVN ||
                isIndianOrBollywoodText("${playlist.title} ${playlist.creator}")
        }
    )

    suspend fun prewarmYouTubeTracks(tracks: List<TrackEntity>, maxCount: Int = 2) =
        prewarmFeaturedTracks(tracks, maxCount)

    /**
     * Featured songs are on stage: resolve their stream URLs in the
     * background as soon as the home bundle lands, whatever platform they
     * came from, so a tap plays from cache instead of extracting first.
     * Batches of three keep the network polite; a click during warm-up
     * joins the in-flight resolve (see inFlightResolves).
     */
    suspend fun prewarmFeaturedTracks(tracks: List<TrackEntity>, maxCount: Int = 5) =
        withContext(Dispatchers.IO) {
            if (PowerDataSaverConfig.isPowerDataSaverEnabled) return@withContext
            val targets = tracks.asSequence()
                .filter { it.isOnlineStream }
                .distinctBy { it.stableId }
                .take(maxCount.coerceIn(1, 8))
                .toList()
            targets.chunked(3).forEach { batch ->
                coroutineScope {
                    batch.map { track ->
                        async {
                            // Identity revision rides along so a featured
                            // tap opens with official title/artwork, not
                            // a thumbnail that swaps mid-player.
                            // Identity revision must not block the
                            // resolve batch: a click joining this
                            // warm-up waits for sound, not metadata.
                            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                                withTimeoutOrNull(7_000L) { reviseOnlineTrackIdentity(track) }
                            }
                            if (getValidCachedStreamUrl(track.stableId) == null) {
                                withTimeoutOrNull(6_000L) { resolveSingleTrack(track) }
                            }
                        }
                    }.awaitAll()
                }
            }
        }

    suspend fun resolvePlayableQueue(
        selectedTrack: TrackEntity,
        queue: List<TrackEntity>
    ): Result<Pair<TrackEntity, List<TrackEntity>>> = withContext(Dispatchers.IO) {
        val resolvedSelected = withTimeoutOrNull(16_000L) {
            resolveSingleTrackResult(selectedTrack)
        }?.getOrElse { err ->
            val fallbackMsg = "Audio from ${OnlinePlatform.fromTrack(selectedTrack)?.displayName ?: "this source"} is temporarily unavailable. Try another result."
            return@withContext Result.failure(
                IllegalStateException(err.localizedMessage?.takeIf { it.isNotBlank() } ?: fallbackMsg, err)
            )
        } ?: return@withContext Result.failure(
            IllegalStateException("Loading stream took too long. Please try again or pick another result.")
        )

        val targetStable = selectedTrack.stableId
        val limitedQueue = if (queue.size > 14) {
            val idx = queue.indexOfFirst { it.stableId == targetStable }.coerceAtLeast(0)
            val start = (idx - 1).coerceAtLeast(0)
            queue.subList(start, (start + 14).coerceAtMost(queue.size))
        } else queue

        val seenIdentityKeys = HashSet<String>().apply {
            trueIdentityKeyOrNull(resolvedSelected)?.let(::add)
        }
        val immediateQueue = limitedQueue.mapNotNull { item ->
            when {
                item.stableId == targetStable -> resolvedSelected
                isSameCoreSong(resolvedSelected, item) -> null
                !item.isOnlineStream -> {
                    val idKey = trueIdentityKeyOrNull(item)
                    if (idKey == null || seenIdentityKeys.add(idKey)) item else null
                }
                else -> {
                    val cachedUrl = getValidCachedStreamUrl(item.stableId)
                        ?.takeIf { !isStreamUrlFailed(it) }
                        ?: return@mapNotNull null
                    val idKey = trueIdentityKeyOrNull(item)
                    if (idKey != null && !seenIdentityKeys.add(idKey)) return@mapNotNull null
                    trackWithCachedUrl(item, cachedUrl)
                }
            }
        }
        val finalQueue = if (immediateQueue.any { it.stableId == resolvedSelected.stableId }) {
            immediateQueue
        } else listOf(resolvedSelected) + immediateQueue

        Result.success(resolvedSelected to finalQueue)
    }

    suspend fun healFailedOnlineTrack(
        track: TrackEntity,
        errorCode: Int? = null,
        errorMessage: String? = null
    ): Result<TrackEntity> = withContext(Dispatchers.IO) {
        val stableId = track.stableId
        markStreamUrlFailed(track.uriString)
        resolvedStreamUrlCache.remove(stableId)
        resolvedStreamUrlCache.remove(track.uriString)
        BackupStreamRegistry.clear(track.uriString)
        BackupStreamRegistry.clear(stableId)

        val videoId = extractVideoIdFromUrl(stableId)
        if (!videoId.isNullOrBlank()) {
            // Notify StreamResolver on 403/404/410 rejections so its client profile is excluded for 10 min.
            if (errorCode != null && errorCode in setOf(403, 404, 410) && PlayerClient.isGoogleVideoUrl(track.uriString)) {
                streamResolver?.onPlaybackRefused(track.uriString, errorCode)
            }
            // Refresh visitorData (0-click) and record failed videoId+clientName into 10-minute exclude cache.
            visitorDataProvider.ensureVisitorData(refresh = true)
            val failedClientName = PlayerClient.extractClientNameParam(track.uriString)
                ?: if (PlayerClient.isGoogleVideoUrl(track.uriString)) {
                    PlayerClient.forStreamUrl(track.uriString).clientName
                } else {
                    selfHealingEngine.getLastClientName(videoId)
                }
            val previousStrategy = selfHealingEngine.getLastStrategy(videoId)
            selfHealingEngine.markVideoPlaybackFailure(
                videoId = videoId,
                code = errorCode,
                message = errorMessage,
                clientName = failedClientName
            )
            val excluded = selfHealingEngine.getFailedStrategies(videoId) + setOfNotNull(previousStrategy)
            val healed = resolveYouTubeStreamTrackResult(
                videoId = videoId,
                baseTrack = track.copy(uriString = stableId, canonicalUri = stableId),
                excludeStrategy = previousStrategy,
                excludeStrategies = excluded
            )
            healed.onSuccess { resolved -> resolvedStreamUrlCache[stableId] = resolved.uriString }
            return@withContext healed
        }

        if (stableId.startsWith("enbees://soundcloud/")) {
            val scId = stableId.removePrefix("enbees://soundcloud/")
            val scResolved = resolveSoundCloudStreamUrl(scId)
            if (scResolved != null && !isStreamUrlFailed(scResolved.url)) {
                resolvedStreamUrlCache[stableId] = scResolved.url
                if (scResolved.backupUrls.isNotEmpty()) {
                    BackupStreamRegistry.registerBackupStreams(scResolved.url, scResolved.backupUrls)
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
            mergeUniqueSuggestions(clean, ytTask.await(), itunesTask.await(), saavnTask.await(), limit = 7)
        }
        if (merged.isNotEmpty()) suggestCache[cacheKey] = merged
        merged
    }

    suspend fun findSmartShuffleBatch(
        anchorTrack: TrackEntity,
        recentlyPlayedTracks: List<TrackEntity> = emptyList(),
        extraExcludedStableIds: Set<String> = emptySet(),
        extraExcludedIdentityKeys: Set<String> = emptySet(),
        playlistSeedTracks: List<TrackEntity> = emptyList(),
        boostedArtists: List<String> = emptyList(),
        boostedGenres: List<String> = emptyList(),
        rejectedArtists: List<String> = emptyList(),
        rejectedGenres: List<String> = emptyList(),
        count: Int = 3,
        preferredUserGenres: List<String> = emptyList(),
        preferredUserArtists: List<String> = emptyList()
    ): List<SmartShuffleSelectionResult> = withContext(Dispatchers.IO) {
        val targetCount = count.coerceIn(1, 20)
        val picked = mutableListOf<SmartShuffleSelectionResult>()
        val dynamicExcludedIds = extraExcludedStableIds.toMutableSet()
        val dynamicExcludedIdentityKeys = extraExcludedIdentityKeys.toMutableSet()
        val dynamicHistory = recentlyPlayedTracks.toMutableList()
        var currentSeed = anchorTrack

        repeat(targetCount) { idx ->
            val outcome = findNextSmartShuffleTrack(
                finishedTrack = currentSeed,
                recentlyPlayedTracks = dynamicHistory,
                extraExcludedStableIds = dynamicExcludedIds,
                extraExcludedIdentityKeys = dynamicExcludedIdentityKeys,
                useCachedAiPool = idx > 0,
                anchorTrack = anchorTrack,
                playlistSeedTracks = playlistSeedTracks,
                boostedArtists = boostedArtists,
                boostedGenres = boostedGenres,
                rejectedArtists = rejectedArtists,
                rejectedGenres = rejectedGenres,
                preferredUserGenres = preferredUserGenres,
                preferredUserArtists = preferredUserArtists
            )
            val sel = outcome.selection ?: return@repeat
            picked.add(sel)
            dynamicExcludedIds.add(sel.track.stableId)
            trueIdentityKeyOrNull(sel.track)?.let(dynamicExcludedIdentityKeys::add)
            dynamicHistory.add(0, sel.track)
            currentSeed = sel.track
        }
        picked
    }

    suspend fun findNextSmartShuffleTrack(
        finishedTrack: TrackEntity,
        recentlyPlayedTracks: List<TrackEntity> = emptyList(),
        extraExcludedStableIds: Set<String> = emptySet(),
        extraExcludedIdentityKeys: Set<String> = emptySet(),
        useCachedAiPool: Boolean = true,
        anchorTrack: TrackEntity = finishedTrack,
        playlistSeedTracks: List<TrackEntity> = emptyList(),
        boostedArtists: List<String> = emptyList(),
        boostedGenres: List<String> = emptyList(),
        rejectedArtists: List<String> = emptyList(),
        rejectedGenres: List<String> = emptyList(),
        preferredUserGenres: List<String> = emptyList(),
        preferredUserArtists: List<String> = emptyList()
    ): SmartShuffleOutcome = withContext(Dispatchers.IO) {
        val recentHistory = recentlyPlayedTracks.take(20.coerceAtLeast(recentlyPlayedTracks.size))
        val excludedTracks = (recentHistory + finishedTrack + anchorTrack).distinctBy { it.stableId }
        // Recommendation queue ban: Indian songs only via explicit
        // search, even when the seed itself is Indian.
        val parsedAnchor = MetadataParser.parse(anchorTrack)
        val genreEraProfile = detectGenreAndEraProfile(anchorTrack)

        val excludedStableIds = buildSet {
            addAll(extraExcludedStableIds)
            excludedTracks.forEach { add(it.stableId) }
        }
        val excludedIdentityKeys = buildSet {
            addAll(extraExcludedIdentityKeys)
            excludedTracks.forEach { trueIdentityKeyOrNull(it)?.let(::add) }
        }
        val normBoostedArtists = boostedArtists.map { MetadataParser.normalize(it) }.filter { it.isNotBlank() }.toSet()
        val normRejectedArtists = rejectedArtists.map { MetadataParser.normalize(it) }.filter { it.isNotBlank() }.toSet()
        val normRejectedGenres = rejectedGenres.map { it.lowercase().trim() }.filter { it.isNotBlank() }.toSet()
        val excludedCoreTitles = buildSet {
            excludedTracks.forEach { t ->
                addAll(extractCoreTrackTitles(t))
                normalizeTitleForDuplicate(MetadataParser.parse(t).trueTitle).takeIf { it.isNotBlank() }?.let(::add)
            }
        }
        val recentTitleArtistList = recentHistory.take(20).mapNotNull { t ->
            val p = MetadataParser.parse(t)
            val titlePart = p.trueTitle.ifBlank { t.title.trim() }
            val artistPart = p.trueArtist
            when {
                titlePart.isBlank() -> null
                artistPart.isNotBlank() -> "$titlePart - $artistPart"
                else -> titlePart
            }
        }

        val cleanArtist = parsedAnchor.trueArtist
        val cleanTitle = parsedAnchor.trueTitle.ifBlank { cleanRawTrackTitle(anchorTrack.title) }
        val anchorKey = "${anchorTrack.stableId}|${playlistSeedTracks.take(3).joinToString(",") { it.stableId }}"
        val hasCachedAiPlan = useCachedAiPool &&
            smartShuffleAiService.peekCachedSessionPlan(
                anchorKey = anchorKey,
                excludedTitlesAndArtists = excludedCoreTitles,
                rejectedIdentityKeys = excludedIdentityKeys,
                rejectedArtists = normRejectedArtists
            ) != null
        val catalogMeta = if (!hasCachedAiPlan) {
            withTimeoutOrNull(1800L) {
                lookupCatalogSeedMetadata(anchorTrack, cleanArtist, cleanTitle)
            } ?: CatalogSeedMetadata()
        } else CatalogSeedMetadata()
        val metadataHint = catalogMeta.hint
        val seedReleaseYear = catalogMeta.releaseYear
            ?: extractReleaseYear(anchorTrack.album, anchorTrack.title)

        var aiErrorMsg: String? = null
        var aiLanguageHint: String? = null
        var aiGenreHint: String? = null

        val aiPlanResult = runCatching {
            smartShuffleAiService.getSmartShufflePlan(
                seedTrack = anchorTrack,
                recentlyPlayedTitles = recentTitleArtistList,
                excludedCoreTitles = excludedCoreTitles,
                useCachedPoolIfAvailable = useCachedAiPool,
                playlistSeedTracks = playlistSeedTracks,
                boostedArtists = boostedArtists,
                rejectedArtists = rejectedArtists,
                rejectedGenres = rejectedGenres,
                rejectedIdentityKeys = excludedIdentityKeys,
                metadataHint = metadataHint,
                seedReleaseYear = seedReleaseYear,
                preferredUserGenres = preferredUserGenres,
                preferredUserArtists = preferredUserArtists
            )
        }.getOrElse { Result.failure(it) }

        aiPlanResult.onFailure { err ->
            if (err is CancellationException) throw err
            aiErrorMsg = err.localizedMessage ?: "AI Smart Shuffle unavailable"
        }

        val aiPlan = aiPlanResult.getOrNull()
        val resolvedSeedYear = aiPlan?.detectedReleaseYear ?: seedReleaseYear
        val allowIndianEffective = false
        if (aiPlan != null) {
            aiLanguageHint = aiPlan.detectedLanguage.takeIf { it.isNotBlank() }
            aiGenreHint = aiPlan.detectedGenre.takeIf { it.isNotBlank() }
            val expectedLanguage = TrackLanguage.fromLabel(aiLanguageHint)
                .takeIf { it != TrackLanguage.UNKNOWN }
                ?: detectTrackLanguageHint(anchorTrack)
            val includeSaavnForPlan = false

            val sortedByFeedback = aiPlan.recommendations
                .filterNot { rec ->
                    val recGenre = rec.genre.lowercase().trim()
                    val recArtist = MetadataParser.normalize(rec.artist)
                    val recIdKey = MetadataParser.buildIdentityKey(rec.artist, rec.title)
                    recIdKey in excludedIdentityKeys ||
                        (recArtist.isNotBlank() && recArtist in normRejectedArtists) ||
                        (recGenre.isNotBlank() && normRejectedGenres.any { recGenre.contains(it) })
                }
                .sortedByDescending { rec ->
                    val boosted = if (MetadataParser.normalize(rec.artist) in normBoostedArtists) 2.0 else 0.0
                    boosted + releaseYearProximityScore(resolvedSeedYear, rec.releaseYear)
                }
            val orderedRecs = if (sortedByFeedback.size > 4) {
                sortedByFeedback.take(4).shuffled() + sortedByFeedback.drop(4)
            } else sortedByFeedback.shuffled()

            for (rec in orderedRecs.take(8)) {
                if (!allowIndianEffective && isIndianOrBollywoodText("${rec.title} ${rec.artist} ${rec.genre} ${rec.language}")) {
                    continue
                }
                smartShuffleAiService.markRecommendationUsed(rec.title, rec.artist)
                val query = listOf(rec.artist, rec.title).filter { it.isNotBlank() }.joinToString(" ").trim()
                if (query.isBlank()) continue
                val bundle = withTimeoutOrNull(4500L) {
                    searchUnified(
                        query = query,
                        includeJioSaavn = includeSaavnForPlan
                    ).getOrNull()
                } ?: continue

                val filtered = filterSameGenreAndLanguageCandidates(
                    candidates = bundle.tracks,
                    finishedTrack = finishedTrack,
                    recentlyPlayedStableIds = excludedStableIds,
                    recentlyPlayedCoreTitles = excludedCoreTitles,
                    expectedLanguage = expectedLanguage,
                    recentlyPlayedTracks = excludedTracks,
                    allowIndianBollywood = allowIndianEffective,
                    excludedIdentityKeys = excludedIdentityKeys,
                    rejectedArtists = normRejectedArtists,
                    rejectedGenres = normRejectedGenres
                ).filter { cand ->
                    isAcceptableAiSearchMatch(rec.title, rec.artist, cand, anchorTrack)
                }
                if (filtered.isEmpty()) continue

                val recTitleTokens = tokenizeForMatch(rec.title)
                val recArtistTokens = tokenizeForMatch(rec.artist)
                val rankedMatches = filtered.sortedByDescending { cand ->
                    val candParsed = MetadataParser.parse(cand)
                    val tScore = tokenOverlapScore(recTitleTokens, tokenizeForMatch(candParsed.trueTitle))
                    val aScore = if (recArtistTokens.isNotEmpty()) {
                        maxOf(
                            tokenOverlapScore(recArtistTokens, tokenizeForMatch(candParsed.trueArtist)),
                            tokenOverlapScore(recArtistTokens, tokenizeForMatch(cand.title))
                        )
                    } else 0.0
                    val langBonus = if (expectedLanguage != TrackLanguage.UNKNOWN &&
                        detectTrackLanguageHint(cand) == expectedLanguage
                    ) 0.6 else 0.0
                    (tScore * 2.8) + (aScore * 1.6) + langBonus
                }

                for (candidate in rankedMatches.take(2)) {
                    val resolved = withTimeoutOrNull(5000L) { resolveSingleTrack(candidate) }
                    if (resolved != null && !isBannedIndianDiscoveryTrack(resolved) &&
                        resolved.uriString.startsWith("http", ignoreCase = true)) {
                        return@withContext SmartShuffleOutcome(
                            selection = SmartShuffleSelectionResult(
                                track = resolved,
                                detectedGenre = rec.genre.ifBlank { aiGenreHint ?: genreEraProfile.genreLabel },
                                detectedLanguage = rec.language.ifBlank { aiLanguageHint ?: expectedLanguage.displayName },
                                usedAi = true
                            ),
                            aiErrorMessage = null
                        )
                    }
                }
            }
        }

        val detectedLang = TrackLanguage.fromLabel(aiLanguageHint)
            .takeIf { it != TrackLanguage.UNKNOWN }
            ?: detectTrackLanguageHint(anchorTrack)
        val genreHint = aiGenreHint?.takeIf { it.isNotBlank() }
            ?: genreEraProfile.genreLabel.takeIf { it.isNotBlank() }
            ?: detectGenreForTrack(anchorTrack, cleanArtist, cleanTitle)
        val includeSaavnFallback = false

        val langQueryPrefix = detectedLang.queryKeyword
        val genreQueries = buildList {
            // Prefer AI-curated genre/era/language queries for ALL genres worldwide
            aiPlan?.searchQueries?.forEach { if (it.isNotBlank()) add(it) }
            boostedArtists.firstOrNull()?.takeIf { it.isNotBlank() }?.let { likedArtist ->
                if (MetadataParser.normalize(likedArtist) !in normRejectedArtists) {
                    add("$likedArtist popular songs")
                }
            }
            if (aiPlan == null || aiPlan.searchQueries.isEmpty()) {
                genreEraProfile.searchKeywords.forEach { kw -> add(kw) }
                if (!genreHint.isNullOrBlank() && langQueryPrefix.isNotBlank()) {
                    val eraPart = genreEraProfile.eraLabel.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
                    add("$langQueryPrefix $genreHint$eraPart songs")
                    add("$genreHint$eraPart $langQueryPrefix music")
                }
                if (!genreHint.isNullOrBlank()) add("$genreHint songs")
            }
            if (cleanArtist.isNotBlank() && MetadataParser.normalize(cleanArtist) !in normRejectedArtists) {
                add("$cleanArtist popular songs")
            }
            if (isEmpty() && cleanTitle.isNotBlank()) add(cleanTitle)
        }.distinct()

        val collectedPool = mutableListOf<TrackEntity>()
        val seenIds = mutableSetOf<String>()
        val seenIdentityKeys = excludedIdentityKeys.toMutableSet()
        for (query in genreQueries.take(4)) {
            val bundle = withTimeoutOrNull(4200L) {
                searchUnified(
                    query = query,
                    includeJioSaavn = includeSaavnFallback
                ).getOrNull()
            } ?: continue
            val filtered = filterSameGenreAndLanguageCandidates(
                candidates = bundle.tracks,
                finishedTrack = finishedTrack,
                recentlyPlayedStableIds = excludedStableIds,
                recentlyPlayedCoreTitles = excludedCoreTitles,
                expectedLanguage = detectedLang,
                recentlyPlayedTracks = excludedTracks,
                allowIndianBollywood = allowIndianEffective,
                excludedIdentityKeys = excludedIdentityKeys,
                rejectedArtists = normRejectedArtists,
                rejectedGenres = normRejectedGenres
            )
            for (cand in filtered) {
                val idKey = trueIdentityKeyOrNull(cand)
                if (seenIds.add(cand.stableId) && (idKey == null || seenIdentityKeys.add(idKey))) {
                    collectedPool.add(cand)
                }
            }
            if (collectedPool.size >= 10) break
        }

        val anchorArtistTokens = tokenizeForMatch(cleanArtist)
        val genreTokens = tokenizeForMatch("${genreEraProfile.genreLabel} ${genreEraProfile.eraLabel}")
        val normBoostedGenres = boostedGenres.map { it.lowercase().trim() }.filter { it.isNotBlank() }
        val prioritizedPool = collectedPool.sortedByDescending { cand ->
            val candParsed = MetadataParser.parse(cand)
            val candArtistNorm = MetadataParser.normalize(candParsed.trueArtist)
            val artistBonus = if (anchorArtistTokens.isNotEmpty()) {
                tokenOverlapScore(anchorArtistTokens, tokenizeForMatch("${candParsed.trueArtist} ${candParsed.trueTitle}"))
            } else 0.0
            val feedbackBoost = if (candArtistNorm in normBoostedArtists) 1.5 else 0.0
            val candTextLower = "${cand.title} ${cand.artist} ${cand.album}".lowercase()
            val likedGenreBoost = if (normBoostedGenres.any { candTextLower.contains(it) }) 0.8 else 0.0
            val langBonus = if (detectedLang != TrackLanguage.UNKNOWN && detectTrackLanguageHint(cand) == detectedLang) 1.0 else 0.0
            val yearBonus = releaseYearProximityScore(resolvedSeedYear, extractReleaseYear(cand.album, cand.title))
            val genreEraBonus = if (genreTokens.isNotEmpty()) {
                tokenOverlapScore(genreTokens, tokenizeForMatch("${candParsed.trueTitle} ${candParsed.trueArtist} ${cand.album}")) * 1.2
            } else 0.0
            val ytBonus = if (OnlinePlatform.fromTrack(cand) == OnlinePlatform.YOUTUBE) 0.4 else 0.0
            (artistBonus * 2.0) + feedbackBoost + likedGenreBoost + langBonus + yearBonus + genreEraBonus + ytBonus
        }

        val randomizedCandidates = if (prioritizedPool.size > 4) {
            prioritizedPool.take(4).shuffled() + prioritizedPool.drop(4).take(4)
        } else prioritizedPool.shuffled()

        for (candidate in randomizedCandidates) {
            val resolved = withTimeoutOrNull(5000L) { resolveSingleTrack(candidate) }
            if (resolved != null && !isBannedIndianDiscoveryTrack(resolved) &&
                resolved.uriString.startsWith("http", ignoreCase = true)) {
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

    private data class CatalogSeedMetadata(
        val hint: String = "",
        val releaseYear: Int? = null,
        val primaryGenre: String? = null,
        val albumName: String? = null
    )

    private fun lookupCatalogSeedMetadata(
        track: TrackEntity,
        cleanArtist: String,
        cleanTitle: String
    ): CatalogSeedMetadata {
        val term = listOf(cleanArtist, cleanTitle).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (term.isBlank()) return CatalogSeedMetadata(releaseYear = extractReleaseYear(track.album, track.title))
        val url = "https://itunes.apple.com/search?term=${encode(term)}&media=music&entity=song&limit=3"
        val body = httpGet(url, fast = true)
            ?: return CatalogSeedMetadata(releaseYear = extractReleaseYear(track.album, track.title))
        return runCatching {
            val arr = JSONObject(body).optJSONArray("results")
                ?: return@runCatching CatalogSeedMetadata(releaseYear = extractReleaseYear(track.album, track.title))
            val expTitle = tokenizeForMatch(cleanTitle)
            val expArtist = tokenizeForMatch(cleanArtist)
            var bestMeta = CatalogSeedMetadata()
            var bestScore = -1.0
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val tName = obj.optString("trackName").trim()
                val aName = obj.optString("artistName").trim()
                val titleScore = if (expTitle.isNotEmpty()) tokenOverlapScore(expTitle, tokenizeForMatch(tName)) else 0.0
                val artistScore = if (expArtist.isNotEmpty()) tokenOverlapScore(expArtist, tokenizeForMatch(aName)) else 0.0
                val score = titleScore * 2.0 + artistScore * 1.5
                if (score > bestScore && score >= 0.4) {
                    bestScore = score
                    val genre = obj.optString("primaryGenreName").trim()
                        .takeIf { it.isNotBlank() && !it.equals("Music", ignoreCase = true) }
                    val album = obj.optString("collectionName").trim()
                        .takeIf { it.isNotBlank() && !isGenericAlbumLabel(it) }
                    val year = obj.optString("releaseDate").trim()
                        .take(4)
                        .toIntOrNull()
                        ?.takeIf { it in 1950..2027 }
                    val parts = buildList {
                        genre?.let { add("Genre: $it") }
                        album?.let { add("Album: $it") }
                        year?.let { add("Year: $it") }
                    }
                    if (parts.isNotEmpty()) {
                        bestMeta = CatalogSeedMetadata(
                            hint = parts.joinToString(" | "),
                            releaseYear = year,
                            primaryGenre = genre,
                            albumName = album
                        )
                    }
                }
            }
            if (bestMeta.releaseYear == null) {
                bestMeta.copy(releaseYear = extractReleaseYear(track.album, track.title))
            } else bestMeta
        }.getOrDefault(CatalogSeedMetadata(releaseYear = extractReleaseYear(track.album, track.title)))
    }

    private fun detectGenreForTrack(track: TrackEntity, cleanArtist: String, cleanTitle: String): String? {
        val term = listOf(cleanArtist, cleanTitle).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (term.isNotBlank()) {
            val url = "https://itunes.apple.com/search?term=${encode(term)}&media=music&entity=song&limit=3"
            httpGet(url, fast = true)?.let { body ->
                val itunesGenre = runCatching {
                    val arr = JSONObject(body).optJSONArray("results") ?: return@runCatching null
                    (0 until arr.length()).firstNotNullOfOrNull { idx ->
                        arr.optJSONObject(idx)?.optString("primaryGenreName")?.trim()?.takeIf {
                            it.isNotBlank() && !it.equals("Music", ignoreCase = true)
                        }
                    }
                }.getOrNull()
                if (!itunesGenre.isNullOrBlank()) return itunesGenre
            }
        }
        val albumLower = track.album.trim().lowercase()
        if (KNOWN_GENRE_KEYWORDS.any { albumLower.contains(it) }) return track.album.trim()
        return null
    }

    suspend fun preResolveUpcomingTracks(
        selectedTrack: TrackEntity,
        queue: List<TrackEntity>,
        maxCount: Int = 12,
        onTrackResolved: suspend (TrackEntity) -> Unit
    ) = withContext(Dispatchers.IO) {
        val selectedPos = queue.indexOfFirst {
            it.stableId == selectedTrack.stableId || it.uriString == selectedTrack.uriString
        }.coerceAtLeast(0)
        val upcomingPending = queue.drop(selectedPos + 1)
            .filter { it.isOnlineStream && getValidCachedStreamUrl(it.stableId) == null }
            .take(maxCount.coerceIn(1, 20))

        upcomingPending.chunked(3).forEach { batch ->
            coroutineScope {
                batch.map { candidate ->
                    async {
                        val resolved = withTimeoutOrNull(5000L) { resolveSingleTrack(candidate) }
                        if (resolved != null && resolved.uriString.startsWith("http", ignoreCase = true)) {
                            onTrackResolved(resolved)
                        }
                    }
                }.awaitAll()
            }
        }
    }

    /**
     * Proactively builds a long, cohesive same-genre & same-language radio queue
     * across ALL genres and languages worldwide. A fast deterministic genre-profile
     * search fills the first runway while Gemini AI classification (grounded in real
     * catalog metadata) runs in parallel; AI picks 20 curated songs + 4 genre-matched
     * search queries for the rest. Candidates are emitted lazily-playable so the
     * queue is long within seconds; stream resolution happens on transition /
     * next-track lookahead, not for every queued song up front.
     */
    suspend fun buildSameGenreRadioQueue(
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
        val genreEraProfile = detectGenreAndEraProfile(anchorTrack)
        val expectedBaseLang = detectTrackLanguageHint(anchorTrack)

        val recentHistory = recentlyPlayedTracks.take(25)
        val excludedTracks = (recentHistory.take(6) + anchorTrack).distinctBy { it.stableId }
        val excludedStableIds = buildSet {
            addAll(extraExcludedStableIds)
            excludedTracks.forEach { add(it.stableId) }
        }
        val excludedIdentityKeys = buildSet {
            addAll(extraExcludedIdentityKeys)
            excludedTracks.forEach { trueIdentityKeyOrNull(it)?.let(::add) }
        }
        val normBoostedArtists = boostedArtists.map { MetadataParser.normalize(it) }.filter { it.isNotBlank() }.toSet()
        val normRejectedArtists = rejectedArtists.map { MetadataParser.normalize(it) }.filter { it.isNotBlank() }.toSet()
        val normRejectedGenres = rejectedGenres.map { it.lowercase().trim() }.filter { it.isNotBlank() }.toSet()
        val excludedCoreTitles = buildSet {
            excludedTracks.forEach { t ->
                addAll(extractCoreTrackTitles(t))
                normalizeTitleForDuplicate(MetadataParser.parse(t).trueTitle).takeIf { it.isNotBlank() }?.let(::add)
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
        val cleanTitle = parsedAnchor.trueTitle.ifBlank { cleanRawTrackTitle(anchorTrack.title) }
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
            if (isBannedIndianDiscoveryTrack(cand)) return false
            if (cand.stableId in seenIds) return false
            if (isUnoriginalVersion(cand, anchorTrack)) return false
            val idKey = trueIdentityKeyOrNull(cand)
            if (idKey != null && idKey in seenIdentityKeys) return false
            val coreTitles = extractCoreTrackTitles(cand)
            if (coreTitles.isEmpty() || coreTitles.any { it in seenCoreTitles }) return false
            if (seenTracks.any { isSameCoreSong(it, cand) }) return false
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
            if (isBannedIndianDiscoveryTrack(cand)) return false
            if (emittedTracks.any { isSameCoreSong(it, cand) }) return false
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
                extractVideoIdFromUrl(ready.stableId)?.let { videoId ->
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
            if (isBannedIndianDiscoveryTrack(withArtwork)) return false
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
            } ?: CatalogSeedMetadata()
            val seedYear = catalogMeta.releaseYear
                ?: extractReleaseYear(anchorTrack.album, anchorTrack.title)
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
                    val anchorIsKids = isChildrensOrNoveltyTrack(anchorTrack)
                    hits.filter { cand ->
                        val artist = MetadataParser.normalize(MetadataParser.parse(cand).trueArtist)
                        val idKey = trueIdentityKeyOrNull(cand)
                        (cand.durationMs == 0L || cand.durationMs in 60_000L..600_000L) &&
                            !isBannedIndianDiscoveryTrack(cand) &&
                            cand.stableId !in excludedStableIds &&
                            (idKey == null || idKey !in excludedIdentityKeys) &&
                            (artist.isBlank() || artist !in normRejectedArtists) &&
                            (anchorIsKids || !isChildrensOrNoveltyTrack(cand)) &&
                            excludedTracks.none { isSameCoreSong(it, cand) }
                    }
                } else try {
                    filterSameGenreAndLanguageCandidates(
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
                    computeOriginalityScore(cand, "") +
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
                    TAG,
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
                TAG,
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
        val resolvedLang = TrackLanguage.fromLabel(aiPlan?.detectedLanguage)
            .takeIf { it != TrackLanguage.UNKNOWN }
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
                    (!allowIndianEffective && isIndianOrBollywoodText("${rec.title} ${rec.artist} ${rec.genre} ${rec.language}"))
            }.sortedByDescending { rec ->
                val boosted = if (MetadataParser.normalize(rec.artist) in normBoostedArtists) 2.0 else 0.0
                boosted + releaseYearProximityScore(resolvedSeedYear, rec.releaseYear)
            }
            for (recBatch in aiRecs.chunked(4)) {
                if (resolvedTotal >= goal) break
                val matchedCandidates = coroutineScope {
                    recBatch.map { rec ->
                        async {
                            val q = listOf(rec.artist, rec.title).filter { it.isNotBlank() }.joinToString(" ").trim()
                            if (q.isBlank()) return@async null
                            val hits = withTimeoutOrNull(4000L) { fetchYouTube(q).tracks }.orEmpty()
                            val filtered = filterSameGenreAndLanguageCandidates(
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
                            ).filter { isAcceptableAiSearchMatch(rec.title, rec.artist, it, anchorTrack) }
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

            val filteredPool = filterSameGenreAndLanguageCandidates(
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
            val genreTokens = tokenizeForMatch("$resolvedGenre ${resolvedSeedYear ?: ""} ${aiPlan?.detectedEra ?: genreEraProfile.eraLabel} ${aiPlan?.detectedMood.orEmpty()}")
            val normBoostedGenres = boostedGenres.map { it.lowercase().trim() }.filter { it.isNotBlank() }
            val rankedPool = filteredPool.sortedByDescending { cand ->
                val candParsed = MetadataParser.parse(cand)
                val candArtistNorm = MetadataParser.normalize(candParsed.trueArtist)
                val candLang = detectTrackLanguageHint(cand)
                val langBonus = if (resolvedLang != TrackLanguage.UNKNOWN && candLang == resolvedLang) 2.5 else 0.0
                val yearBonus = releaseYearProximityScore(resolvedSeedYear, extractReleaseYear(cand.album, cand.title))
                val indoRockBonus = if (resolvedLang == TrackLanguage.INDONESIAN &&
                    resolvedGenre.contains("Slow Rock", ignoreCase = true) &&
                    matchesKnownArtistSet(candArtistNorm, cand.title.lowercase(), INDO_SLOW_ROCK_ARTISTS)
                ) 2.2 else 0.0
                val feedbackBoost = if (candArtistNorm in normBoostedArtists) 1.5 else 0.0
                val candLower = "${cand.title} ${cand.artist} ${cand.album}".lowercase()
                val likedGenreBoost = if (normBoostedGenres.any { candLower.contains(it) }) 0.8 else 0.0
                val genreTokenBonus = if (genreTokens.isNotEmpty()) {
                    tokenOverlapScore(genreTokens, tokenizeForMatch("${candParsed.trueTitle} ${candParsed.trueArtist} ${cand.album}"))
                } else 0.0
                val hypeBonus = computeHypeQualityScore(cand)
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
                    OnlinePlatform.HEARTHIS, OnlinePlatform.CCMIXTER, OnlinePlatform.BANDCAMP -> emptyList()
                }
                sortByHighestAudioQuality(raw)
            }
        }

    fun hasBrokenOnlineArtist(track: TrackEntity): Boolean {
        val artist = MetadataParser.normalize(track.artist)
        if (artist.isBlank()) return true
        if (artist in setOf("artis online", "unknown artist", "unknown", "various artists", "online artist")) return true
        val title = MetadataParser.normalize(cleanRawTrackTitle(track.title))
        val album = MetadataParser.normalize(track.album)
        return artist == title || artist == album ||
            artist == "$title single" || artist == "$album single" ||
            track.artist.trim().endsWith("- Single", ignoreCase = true)
    }

    /**
     * Attach the official catalog identity to an online track whose
     * source metadata is broken (artist missing or equal to the
     * album/single title) or whose artwork is a platform placeholder /
     * video thumbnail. The catalog match must be an exact-title song;
     * scoring prefers an artwork-path identity match, then the same
     * album, then the closest duration, so the player shows the real
     * artist and original cover instead of "Title - Single" as artist.
     */

    @Volatile
    private var diskRevisionCacheLoaded = false

    /**
     * Revised identities survive process death: a song revised once must
     * open with its official title/artwork immediately on every later
     * play, not flash the fan-upload thumbnail while the catalog query
     * repeats. Stored as one small JSON file in filesDir, 30-day TTL.
     */
    private fun loadDiskRevisionCacheLocked() {
        if (diskRevisionCacheLoaded) return
        diskRevisionCacheLoaded = true
        val file = appContext?.let { java.io.File(it.filesDir, "revised_identity_cache.json") }
            ?: return
        runCatching {
            if (!file.isFile) return@runCatching
            val root = JSONObject(file.readText())
            val now = System.currentTimeMillis()
            val keys = root.keys()
            while (keys.hasNext()) {
                val stableId = keys.next()
                val obj = root.optJSONObject(stableId) ?: continue
                val atMs = obj.optLong("atMs", 0L)
                if (now - atMs > 30L * 24 * 60 * 60_000L) continue
                val title = obj.optString("title").trim()
                val artist = obj.optString("artist").trim()
                if (title.isBlank() || artist.isBlank()) continue
                // Placeholder track; only identity fields are read back and
                // copied onto the real track at lookup time.
                val placeholder = TrackEntity(
                    uriString = stableId,
                    title = title,
                    artist = artist,
                    album = obj.optString("album"),
                    filePath = obj.optString("artwork"),
                    genre = obj.optString("genre")
                )
                revisedIdentityCache[stableId] = CachedRevision(
                    atMs = atMs,
                    revision = RevisedTrackIdentity(
                        track = placeholder,
                        year = obj.optInt("year", 0),
                        trackNumber = obj.optInt("trackNumber", 0)
                    )
                )
            }
        }
    }

    private fun saveDiskRevisionCacheLocked() {
        val file = appContext?.let { java.io.File(it.filesDir, "revised_identity_cache.json") }
            ?: return
        runCatching {
            val root = JSONObject()
            for ((stableId, cached) in revisedIdentityCache) {
                val revision = cached.revision ?: continue
                root.put(
                    stableId,
                    JSONObject()
                        .put("atMs", cached.atMs)
                        .put("title", revision.track.title)
                        .put("artist", revision.track.artist)
                        .put("album", revision.track.album)
                        .put("artwork", revision.track.filePath)
                        .put("genre", revision.track.genre)
                        .put("year", revision.year)
                        .put("trackNumber", revision.trackNumber)
                )
            }
            val tmp = java.io.File(file.parentFile, file.name + ".tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString())
                tmp.delete()
            }
        }
    }

    /**
     * Revise a swapped/junk online identity against the official catalog.
     *
     * Fan uploads often arrive with title and artist roles exchanged plus
     * clickbait junk, e.g. title "ROSE & Bruno Mars ~ Viral TikTok" with
     * artist "Too Good to Say Goodbye" (the real song is Bruno Mars —
     * "Too Good to Say Goodbye"). Lyrics search, the player and downloads
     * all fail on that identity. Revision is accepted only on catalog
     * evidence, never on text patterns alone:
     *  - swapped: catalog title tokens exactly equal our artist field and
     *    the catalog artist appears inside our title field, or
     *  - contained: junk-marked title contains both the catalog title and
     *    catalog artist;
     * and the duration must agree (<=15s, or <=60s for an explicit
     * sped-up/slowed/nightcore upload, which keeps its version suffix).
     * A named cover singer therefore never gets revised into the original
     * artist: the original artist is not inside the cover's title field.
     * Cover/acoustic/live/remix/karaoke uploads are left untouched.
     * Only junk-marked or broken-artist tracks pay the catalog queries;
     * results (including misses) are cached per stableId.
     */
    suspend fun reviseOnlineTrackIdentity(track: TrackEntity): RevisedTrackIdentity? =
        withContext(Dispatchers.IO) {
            if (!track.isOnlineStream) return@withContext null
            val rawTitle = track.title.trim()
            val rawArtist = track.artist.trim()
            if (rawTitle.isBlank() || rawArtist.isBlank()) return@withContext null
            val lowerTitle = rawTitle.lowercase()
            val versionSuffix = when {
                "sped up" in lowerTitle || "spedup" in lowerTitle -> " (Sped Up)"
                "slowed" in lowerTitle -> " (Slowed)"
                "nightcore" in lowerTitle -> " (Nightcore)"
                else -> ""
            }
            val junkMarkers = listOf(
                "viral", "tiktok", "tik tok", "fyp", "terjemahan", "lirik",
                "lyrics", "official audio", "official video", "official music",
                "full song", "sped up", "spedup", "slowed", "nightcore",
                // Descriptor junk fan uploads hide behind, e.g.
                // title "Libianca | late night vibes", artist "People".
                "late night", "vibes", "chill", "aesthetic", "playlist",
                "nonstop", "best song", "sad song", "top hits",
                "status wa", "story wa", "1 hour", "hour loop"
            )
            val hasJunk = junkMarkers.any { it in lowerTitle }
            // Structural suspicion: "Some Name | descriptor" while the
            // artist field holds a short phrase that is not that name —
            // classic swapped identity even without junk words. This
            // only opens the catalog check; revision still needs the
            // catalog evidence below.
            val artistFieldTokens = tokenizeForMatch(rawArtist)
            val titleSegments = rawTitle.split('|', '~', '•')
                .map { it.trim() }.filter { it.isNotBlank() }
            val firstSegmentTokens = titleSegments.firstOrNull()
                ?.let { tokenizeForMatch(it) }.orEmpty()
            val structuralSuspicion = titleSegments.size > 1 &&
                firstSegmentTokens.isNotEmpty() &&
                !artistFieldTokens.containsAll(firstSegmentTokens) &&
                artistFieldTokens.size <= 3
            val versionClaim = listOf(
                "cover", "akustik", "acoustic", "live", "remix", "karaoke", "instrumental"
            ).any { it in lowerTitle }
            if (versionClaim && versionSuffix.isBlank()) return@withContext null
            if (!hasJunk && !structuralSuspicion && !hasBrokenOnlineArtist(track)) return@withContext null

            val cacheKey = track.stableId
            synchronized(revisedIdentityCache) { loadDiskRevisionCacheLocked() }
            revisedIdentityCache[cacheKey]?.let { cached ->
                val ttl = if (cached.revision != null) {
                    30L * 24 * 60 * 60_000L
                } else {
                    30 * 60_000L
                }
                if (System.currentTimeMillis() - cached.atMs < ttl) {
                    val revision = cached.revision ?: return@withContext null
                    // Identity fields onto the real track (disk entries
                    // hold a placeholder track with only those fields).
                    return@withContext revision.copy(
                        track = track.copy(
                            title = revision.track.title,
                            artist = revision.track.artist,
                            album = revision.track.album.ifBlank { track.album },
                            genre = revision.track.genre.ifBlank { track.genre },
                            filePath = revision.track.filePath
                                .takeIf { it.startsWith("http", ignoreCase = true) }
                                ?: track.filePath
                        )
                    )
                }
            }

            val titleTokens = tokenizeForMatch(rawTitle)
            val artistTokens = tokenizeForMatch(rawArtist)
            val cleanedTitleNames = rawTitle
                .replace(
                    Regex(
                        "(?i)\\b(viral|tiktok|tik tok|fyp|terjemahan|lirik|lyrics|official|audio|video|music|full song|sped up|spedup|slowed|nightcore|late night|vibes|chill|aesthetic|playlist|nonstop|best song|sad song|top hits|status wa|story wa|1 hour|hour loop|mix)\\b"
                    ),
                    " "
                )
                .replace(Regex("[~|]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            val queries = listOf(
                "$rawArtist $cleanedTitleNames",
                rawArtist,
                "$cleanedTitleNames $rawArtist"
            ).map { it.trim() }.filter { it.isNotBlank() }.distinct().take(3)

            // Layer 2: every catalog candidate that passes the evidence
            // gates is scored (duration distance + version-marker
            // penalties). A clear winner is accepted deterministically;
            // a close or distant pool goes to the AI judge (layer 3).
            val scoredCandidates =
                linkedMapOf<String, Triple<Double, RevisedTrackIdentity, IdentityCandidate>>()
            for (query in queries) {
                currentCoroutineContext().ensureActive()
                val url = "https://itunes.apple.com/search?term=${encode(query)}" +
                    "&media=music&entity=song&limit=25"
                val body = httpGet(url, fast = true) ?: continue
                val results = runCatching { JSONObject(body).optJSONArray("results") }
                    .getOrNull() ?: continue
                for (i in 0 until results.length()) {
                    val obj = results.optJSONObject(i) ?: continue
                    val tName = obj.optString("trackName").trim()
                    val aName = obj.optString("artistName").trim()
                    if (tName.isBlank() || aName.isBlank()) continue
                    val bareTitle = tName.substringBefore(" (").substringBefore(" [").trim()
                    val catTitleTokens = tokenizeForMatch(bareTitle)
                    val catArtistTokens = tokenizeForMatch(aName)
                    if (catTitleTokens.isEmpty() || catArtistTokens.isEmpty()) continue

                    val swapped = catTitleTokens == artistTokens
                    val contained = (hasJunk || structuralSuspicion) &&
                        titleTokens.containsAll(catTitleTokens) &&
                        titleTokens.containsAll(catArtistTokens)
                    if (!swapped && !contained) continue

                    val artistInTitle = catArtistTokens.count { it in titleTokens }
                        .toDouble() / catArtistTokens.size.toDouble()
                    if (swapped && artistInTitle < 0.5) continue

                    val durMs = obj.optLong("trackTimeMillis", 0L)
                    val diffSec = if (track.durationMs > 0L && durMs > 0L) {
                        abs(track.durationMs - durMs) / 1000.0
                    } else {
                        999.0
                    }
                    // Pool allowance is wider than the deterministic
                    // acceptance bar (15s): distant candidates may still
                    // be judged by AI, never auto-accepted.
                    val allowanceSec = if (versionSuffix.isBlank()) 45.0 else 75.0
                    if (diffSec > allowanceSec &&
                        !(track.durationMs <= 0L && artistInTitle >= 0.99)
                    ) continue

                    // Already the correct identity; nothing to revise.
                    if (MetadataParser.normalize(bareTitle) ==
                        MetadataParser.normalize(cleanRawTrackTitle(rawTitle)) &&
                        MetadataParser.normalize(aName) == MetadataParser.normalize(rawArtist)
                    ) continue

                    // Version-marker consistency: a feat./remix/live
                    // catalog version must not beat the plain original
                    // on duration alone when the upload never mentions
                    // that version (Libianca "People" 3:05 vs the
                    // Becky G version 3:23 for a 3:17 upload).
                    val lowerCatTitle = tName.lowercase()
                    val lowerCatArtist = aName.lowercase()
                    val featMarkers = listOf("feat.", "feat ", "ft.", "featuring")
                    val featInCatalog = featMarkers.any {
                        it in lowerCatTitle || it in lowerCatArtist
                    }
                    val featInUpload = featMarkers.any {
                        it in lowerTitle || it in rawArtist.lowercase()
                    }
                    var penalty = 0.0
                    if (featInCatalog && !featInUpload) penalty += 25.0
                    for (marker in listOf(
                        "remix", "live", "acoustic", "akustik", "cover",
                        "karaoke", "instrumental", "piano version"
                    )) {
                        if (marker in lowerCatTitle && marker !in lowerTitle) {
                            penalty += 25.0
                        }
                    }
                    if (!swapped) penalty += 2.0
                    if (artistInTitle < 0.99) penalty += (1.0 - artistInTitle) * 6.0
                    val score = diffSec + penalty

                    val artwork = obj.optString("artworkUrl100").trim()
                        .replace("100x100bb", "1200x1200bb")
                        .replace("http://", "https://")
                        .takeIf { it.startsWith("https://") }
                    val collection = obj.optString("collectionName").trim()
                    val revisionTitle = if (featInCatalog && featInUpload) {
                        tName
                    } else {
                        bareTitle + versionSuffix
                    }
                    val candidateKey = listOf(
                        revisionTitle.lowercase(), aName.lowercase(),
                        collection.lowercase()
                    ).joinToString("|")
                    val existing = scoredCandidates[candidateKey]
                    if (existing == null || score < existing.first) {
                        scoredCandidates[candidateKey] = Triple(
                            score,
                            RevisedTrackIdentity(
                                track = track.copy(
                                    title = revisionTitle,
                                    artist = aName,
                                    album = collection.ifBlank { track.album },
                                    genre = obj.optString("primaryGenreName").trim()
                                        .ifBlank { track.genre },
                                    filePath = artwork ?: track.filePath
                                ),
                                year = obj.optString("releaseDate").take(4)
                                    .toIntOrNull() ?: 0,
                                trackNumber = obj.optInt("trackNumber", 0)
                            ),
                            IdentityCandidate(
                                title = tName,
                                artist = aName,
                                album = collection,
                                durationSec = durMs / 1000L,
                                genre = obj.optString("primaryGenreName").trim(),
                                year = obj.optString("releaseDate").take(4)
                                    .toIntOrNull() ?: 0
                            )
                        )
                    }
                }
                if (scoredCandidates.values.any { it.first <= 3.0 }) break
            }
            val ranked = scoredCandidates.values.sortedBy { it.first }
            var best: RevisedTrackIdentity? = null
            if (ranked.isNotEmpty()) {
                val top = ranked.first()
                val second = ranked.getOrNull(1)
                val deterministicWin = top.first <= 15.0 &&
                    (second == null || second.first - top.first >= 8.0)
                best = when {
                    deterministicWin -> top.second
                    ranked.size >= 2 -> {
                        // Layer 3: AI judge picks among catalog
                        // candidates only; on failure/unsure, a strong
                        // top candidate still wins, a distant one does not.
                        val pool = ranked.take(5)
                        identityAiJudge.chooseCandidate(
                            rawTitle = rawTitle,
                            rawArtist = rawArtist,
                            durationSec = track.durationMs / 1000L,
                            candidates = pool.map { it.third }
                        )?.let { pool[it].second }
                            ?: top.second.takeIf { top.first <= 15.0 }
                    }
                    top.first <= 15.0 -> top.second
                    else -> null
                }
            }
            revisedIdentityCache[cacheKey] =
                CachedRevision(System.currentTimeMillis(), best)
            if (best != null) {
                synchronized(revisedIdentityCache) { saveDiskRevisionCacheLocked() }
            }
            best
        }

    suspend fun repairOnlineTrackMetadata(track: TrackEntity): TrackEntity =
        withContext(Dispatchers.IO) {
            if (!track.isOnlineStream) return@withContext track
            // Swapped/junk identity first: catalog revision fixes title,
            // artist, album, genre and artwork in one proven step.
            reviseOnlineTrackIdentity(track)?.let { return@withContext it.track }
            val needsArtist = hasBrokenOnlineArtist(track)
            val art = track.filePath.trim()
            val needsArtwork = !art.startsWith("http", ignoreCase = true) ||
                art.contains("waveform", ignoreCase = true) ||
                art.contains("ytimg.com", ignoreCase = true)
            if (!needsArtist && !needsArtwork) return@withContext track

            if (!needsArtist) {
                val enrichment = enrichOnlineTrackMetadata(track)
                    ?: return@withContext track
                return@withContext track.copy(
                    filePath = enrichment.artworkUrl ?: track.filePath,
                    album = if (isGenericAlbumLabel(track.album)) {
                        enrichment.officialAlbum ?: track.album
                    } else {
                        track.album
                    }
                )
            }

            val cleanTitle = cleanRawTrackTitle(track.title).trim()
            if (cleanTitle.isBlank()) return@withContext track
            val titleTokens = tokenizeForMatch(cleanTitle)
            val albumNorm = MetadataParser.normalize(track.album)
            val artPathKey = art.substringAfter("mzstatic.com", "")
                .substringBeforeLast("/").takeIf { it.length > 12 }
            var best: TrackEntity? = null
            var bestScore = Double.NEGATIVE_INFINITY
            for (country in listOf("", "&country=ID")) {
                currentCoroutineContext().ensureActive()
                val url = "https://itunes.apple.com/search?term=${encode(cleanTitle)}" +
                    "&media=music&entity=song&limit=25$country"
                val body = httpGet(url, fast = true) ?: continue
                val results = runCatching { JSONObject(body).optJSONArray("results") }
                    .getOrNull() ?: continue
                for (i in 0 until results.length()) {
                    val obj = results.optJSONObject(i) ?: continue
                    val tName = obj.optString("trackName").trim()
                    val aName = obj.optString("artistName").trim()
                    if (tName.isBlank() || aName.isBlank()) continue
                    val bareTitle = tName.substringBefore(" (").substringBefore(" [").trim()
                    val titleOverlap = tokenOverlapScore(titleTokens, tokenizeForMatch(bareTitle))
                    if (titleOverlap < 0.99) continue
                    val collection = obj.optString("collectionName").trim()
                    val durMs = obj.optLong("trackTimeMillis", 0L)
                    val diffSec = if (track.durationMs > 0L && durMs > 0L) {
                        abs(track.durationMs - durMs) / 1000.0
                    } else {
                        999.0
                    }
                    if (diffSec > 30.0) continue
                    val artwork = obj.optString("artworkUrl100").trim()
                        .replace("100x100bb", "1200x1200bb")
                        .replace("http://", "https://")
                        .takeIf { it.startsWith("https://") }
                    var score = 100.0 - diffSec
                    if (albumNorm.isNotBlank() &&
                        MetadataParser.normalize(collection) == albumNorm
                    ) score += 25.0
                    if (artPathKey != null && artwork != null &&
                        artwork.contains(artPathKey)
                    ) score += 200.0
                    // A real album (not another "Title - Single") is the
                    // original-release impression the player should show.
                    if (collection.isNotBlank() &&
                        !collection.endsWith("- Single", ignoreCase = true)
                    ) score += 6.0
                    if (score > bestScore) {
                        bestScore = score
                        best = track.copy(
                            title = bareTitle,
                            artist = aName,
                            album = collection.ifBlank { track.album },
                            filePath = artwork ?: track.filePath
                        )
                    }
                }
                if (best != null) break
            }
            best ?: track
        }

    suspend fun enrichOnlineTrackMetadata(track: TrackEntity): OnlineTrackEnrichment? = withContext(Dispatchers.IO) {
        for ((candArtist, candTitle) in buildCleanSearchCandidates(track.title, track.artist)) {
            currentCoroutineContext().ensureActive()
            val term = listOf(candArtist, candTitle).filter { it.isNotBlank() }.joinToString(" ").trim()
            if (term.isBlank()) continue
            val url = "https://itunes.apple.com/search?term=${encode(term)}&media=music&entity=song&limit=10"
            val body = httpGet(url, fast = true) ?: continue
            val results = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: continue
            pickBestItunesMatch(results, candTitle, candArtist, track.durationMs)?.let { return@withContext it }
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
            if (titleOverlap < 0.60) continue

            val artistOverlap = if (expArtistTokens.isNotEmpty()) {
                tokenOverlapScore(expArtistTokens, tokenizeForMatch(aName))
            } else 0.0

            val durMs = obj.optLong("trackTimeMillis", 0L)
            val durationClose = expectedDurationMs > 0L && durMs > 0L &&
                abs(expectedDurationMs - durMs) <= 20_000L
            // Attaching the wrong cover is worse than keeping the platform
            // art, so a match must confirm the artist, or be an exact-title
            // match with a near-identical duration.
            val artistConfirmed = expArtistTokens.isNotEmpty() && artistOverlap >= 0.34
            if (!artistConfirmed && !(titleOverlap >= 0.99 && durationClose)) continue

            val durPenalty = if (expectedDurationMs > 0L && durMs > 0L) {
                val diffSec = abs(expectedDurationMs - durMs) / 1000.0
                if (diffSec <= 12.0) 0.35 else if (diffSec <= 35.0) 0.1 else -0.25
            } else 0.0

            val score = (titleOverlap * 2.0) + (artistOverlap * 1.4) + durPenalty
            if (score > bestScore) {
                bestScore = score
                val highResArt = obj.optString("artworkUrl100").trim()
                    .replace("100x100bb", "1200x1200bb")
                    .replace("http://", "https://")
                    .takeIf { it.startsWith("https://") }
                bestMatch = OnlineTrackEnrichment(
                    artworkUrl = highResArt,
                    officialTitle = tName,
                    officialArtist = aName,
                    officialAlbum = obj.optString("collectionName").trim().takeIf { it.isNotBlank() },
                    durationMs = durMs,
                    genre = obj.optString("primaryGenreName").trim(),
                    year = obj.optString("releaseDate").take(4).toIntOrNull() ?: 0,
                    trackNumber = obj.optInt("trackNumber", 0)
                )
            }
        }
        return bestMatch
    }

    private fun needsOfficialArtwork(track: TrackEntity): Boolean {
        val art = track.filePath.trim()
        if (art.contains("mzstatic.com", ignoreCase = true)) return false
        if (!art.startsWith("http", ignoreCase = true) ||
            art.contains("waveform", ignoreCase = true)
        ) {
            return true
        }
        // JioSaavn and Bandcamp already ship the original square cover.
        // YouTube thumbnails and UGC platform art (avatar, waveform, random
        // upload image) are replaced by the official cover when one is found.
        return OnlinePlatform.fromTrack(track) !in setOf(
            OnlinePlatform.JIOSAAVN,
            OnlinePlatform.BANDCAMP
        )
    }

    private fun artworkIdentityKey(track: TrackEntity): String =
        trueIdentityKeyOrNull(track) ?: track.stableId

    /**
     * Find high-quality official cover art for the discovery tracks that are
     * about to be shown and attach it to each track (filePath carries the
     * artwork URL for online tracks, so the cover follows the song into the
     * queue, player and downloads).
     *
     * Every platform stays eligible for the top of the home: a good-quality
     * trending track from Audius/SoundCloud/Archive/etc. keeps its place,
     * it just no longer has to wear its waveform/avatar placeholder art.
     * A confident catalog match also acts as proof the song is a real
     * release, so after attaching, trending order is recomputed with that
     * verification bonus. Unmatched spam keeps its originality penalty and
     * cannot ride claimed bitrate into the Featured row.
     */
    private suspend fun enrichDiscoveryArtwork(
        bundle: OnlineSearchResultBundle,
        resortTrending: Boolean
    ): OnlineSearchResultBundle {
        if (bundle.tracks.isEmpty()) return bundle
        val now = System.currentTimeMillis()
        val artworkByKey = mutableMapOf<String, String>()
        val freshMissKeys = mutableSetOf<String>()
        for (track in bundle.tracks) {
            val key = artworkIdentityKey(track)
            val cached = officialArtworkCache[key] ?: continue
            val ttlMs = if (cached.second.isBlank()) 5 * 60_000L else 6 * 60 * 60_000L
            if (now - cached.first >= ttlMs) continue
            if (cached.second.isBlank()) freshMissKeys.add(key) else artworkByKey[key] = cached.second
        }

        val indexedCandidates = bundle.tracks.withIndex()
            .filter { (_, track) ->
                needsOfficialArtwork(track) &&
                    artworkIdentityKey(track) !in artworkByKey &&
                    artworkIdentityKey(track) !in freshMissKeys
            }
            .take(48)
        // Visible top rows first, then other-platform tracks (the ones whose
        // own artwork is usually the ugly placeholder), then the rest.
        // One lookup per song identity, shared by every platform copy.
        val prioritized = (
            indexedCandidates.filter { it.index < 12 } +
                indexedCandidates.filter {
                    OnlinePlatform.fromTrack(it.value) !in setOf(
                        OnlinePlatform.YOUTUBE,
                        OnlinePlatform.JIOSAAVN
                    )
                } +
                indexedCandidates
            )
            .distinctBy { artworkIdentityKey(it.value) }
            .take(21)

        if (prioritized.isNotEmpty()) {
            coroutineScope {
                prioritized.chunked(7).forEach { batch ->
                    batch.map { indexed ->
                        async {
                            val track = indexed.value
                            val key = artworkIdentityKey(track)
                            val found = try {
                                withTimeoutOrNull(2200L) {
                                    enrichOnlineTrackMetadata(track)
                                }?.artworkUrl
                                    ?.takeIf { it.startsWith("https://", ignoreCase = true) }
                                    .orEmpty()
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Throwable) {
                                ""
                            }
                            officialArtworkCache[key] = System.currentTimeMillis() to found
                            key to found
                        }
                    }.awaitAll().forEach { (key, artwork) ->
                        if (artwork.isNotBlank()) artworkByKey[key] = artwork
                    }
                }
            }
        }

        if (artworkByKey.isEmpty()) return bundle
        val enrichedTracks = bundle.tracks.map { track ->
            val artwork = artworkByKey[artworkIdentityKey(track)]
            when {
                !artwork.isNullOrBlank() -> track.copy(filePath = artwork)
                track.filePath.contains("waveform", ignoreCase = true) -> track.copy(filePath = "")
                else -> track
            }
        }
        val ordered = if (resortTrending) {
            sortTrendingPopularHiResFirst(enrichedTracks)
        } else {
            enrichedTracks
        }
        return bundle.copy(tracks = ordered)
    }

    suspend fun resolveTrackForDownload(track: TrackEntity): Result<TrackEntity> = withContext(Dispatchers.IO) {
        resolveSingleTrackResult(track)
    }

    suspend fun resolveDownloadCandidates(track: TrackEntity): Result<DownloadResolutionResult> = withContext(Dispatchers.IO) {
        val primaryResult = resolveSingleTrackResult(track)
        val primary = primaryResult.getOrElse { return@withContext Result.failure(it) }

        val backupUrls = BackupStreamRegistry.peekAllBackupStreams(primary.uriString)
            .filter { it.startsWith("http", ignoreCase = true) && !AudioPlayerManager.isHlsMediaSource(it) }

        val backupTracks = backupUrls.map { bUrl ->
            val lower = bUrl.lowercase()
            val isM4a = lower.contains("mime=audio%2fmp4") ||
                lower.contains("mime=audio/mp4") ||
                lower.contains("itag=140") ||
                lower.contains("itag=139") ||
                lower.contains(".m4a")
            val isOpus = lower.contains("mime=audio%2fwebm") ||
                lower.contains("mime=audio/webm") ||
                lower.contains("itag=251") ||
                lower.contains("itag=250") ||
                lower.contains("itag=249") ||
                lower.contains(".opus") ||
                lower.contains(".webm")
            primary.copy(
                uriString = bUrl,
                formatLabel = when {
                    isM4a -> "AAC"
                    isOpus -> "OPUS"
                    else -> primary.formatLabel
                },
                mimeType = when {
                    isM4a -> "audio/mp4"
                    isOpus -> "audio/webm"
                    else -> primary.mimeType
                }
            )
        }

        // Order progressive non-HLS primary first, then .m4a/AAC fallbacks before other backups
        val m4aBackups = backupTracks.filter { it.formatLabel == "AAC" || it.mimeType.contains("mp4", true) }
        val otherBackups = backupTracks.filterNot { it in m4aBackups }
        val candidates = (listOf(primary) + m4aBackups + otherBackups).distinctBy { it.uriString }
        Result.success(DownloadResolutionResult(primaryTrack = primary, candidateStreams = candidates))
    }

    private suspend fun resolveSingleTrack(track: TrackEntity): TrackEntity? =
        resolveSingleTrackResult(track).getOrNull()

    private suspend fun resolveSingleTrackResult(track: TrackEntity): Result<TrackEntity> {
        val key = track.stableId
        val mine = CompletableDeferred<Result<TrackEntity>>()
        val existing = inFlightResolves.putIfAbsent(key, mine)
        if (existing != null) {
            return try {
                existing.await()
            } catch (ce: CancellationException) {
                // The warm-up that owned this resolve timed out; the click
                // that joined it retries as owner instead of failing.
                if (currentCoroutineContext().isActive) resolveSingleTrackResult(track)
                else throw ce
            }
        }
        return try {
            val result = resolveSingleTrackResultInternal(track)
            mine.complete(result)
            result
        } catch (ce: CancellationException) {
            mine.completeExceptionally(ce)
            throw ce
        } catch (t: Throwable) {
            mine.completeExceptionally(t)
            throw t
        } finally {
            inFlightResolves.remove(key, mine)
        }
    }

    private suspend fun resolveSingleTrackResultInternal(track: TrackEntity): Result<TrackEntity> {
        val stableId = track.stableId
        val uri = track.uriString

        getValidCachedStreamUrl(stableId)?.let { cached ->
            if (!isStreamUrlFailed(cached)) {
                if (stableId.startsWith("enbees://youtube/", ignoreCase = true)) {
                    val vid = extractVideoIdFromUrl(stableId) ?: stableId.removePrefix("enbees://youtube/")
                    val t = android.os.SystemClock.elapsedRealtime()
                    StreamResolver.markResolveStart(vid, t)
                    Log.i(StreamResolver.SPEED_TAG, "[RESOLVE_START] videoId=$vid t=$t repo_cache_hit=true")
                }
                return Result.success(trackWithCachedUrl(track, cached))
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
                        BackupStreamRegistry.registerBackupStreams(scResolved.url, scResolved.backupUrls)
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
                    if (crossFallback != null) Result.success(crossFallback.copy(canonicalUri = stableId))
                    else Result.failure(IllegalStateException("SoundCloud audio stream could not be loaded right now."))
                }
            }
            stableId.startsWith("enbees://youtube/") || stableId.contains("youtube.com/watch", ignoreCase = true) -> {
                val videoId = extractVideoIdFromUrl(stableId) ?: stableId.removePrefix("enbees://youtube/")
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
            val probed = probePlayableStream(
                url = candidateUrl,
                userAgent = PLAYBACK_HTTP_USER_AGENT,
                extraHeaders = buildHeadersForDirectUrl(candidateUrl),
                expectHls = expectHls
            )
            if (probed != null && !isStreamUrlFailed(probed.finalUrl)) {
                registerHeadersForDirectUrl(probed.finalUrl, PLAYBACK_HTTP_USER_AGENT)
                if (probed.finalUrl != candidateUrl) {
                    registerHeadersForDirectUrl(candidateUrl, PLAYBACK_HTTP_USER_AGENT)
                }
                // First playable URL wins immediately. Probing the 160/96
                // downgrades for backups used to add two round-trips
                // before featured songs could start; heal-on-failure
                // covers the backup role instead.
                chosenTrack = track.copy(
                    uriString = probed.finalUrl,
                    canonicalUri = stableId,
                    mimeType = if (probed.isHls) "application/x-mpegURL" else track.mimeType
                )
                break
            } else {
                markStreamUrlFailed(candidateUrl)
            }
        }

        if (chosenTrack != null) {
            if (backupUrls.isNotEmpty()) {
                BackupStreamRegistry.registerBackupStreams(chosenTrack.uriString, backupUrls)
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
        val origin = if (lower.contains("bcbits.com") || lower.contains("bandcamp.com")) "https://bandcamp.com" else null
        StreamHeadersRegistry.registerHeaders(url = url, userAgent = userAgent, referer = referer, origin = origin)
    }

    /** Prewarmed/cached playable copy of a track, if a valid stream
     *  URL is already known. Lets a click start instantly even for
     *  platforms whose lazy URI the player cannot resolve itself. */
    fun cachedPlayableTrack(track: TrackEntity): TrackEntity? {
        val cached = getValidCachedStreamUrl(track.stableId) ?: return null
        if (isStreamUrlFailed(cached)) return null
        return trackWithCachedUrl(track, cached)
    }

    private fun getValidCachedStreamUrl(key: String): String? {
        val cached = resolvedStreamUrlCache[key] ?: return null
        val expireSec = Regex("""[?&]expire=(\d+)""").find(cached)?.groupValues?.getOrNull(1)?.toLongOrNull()
        if (expireSec != null && (System.currentTimeMillis() / 1000L) >= expireSec - 120L) {
            resolvedStreamUrlCache.remove(key)
            return null
        }
        return cached
    }

    private suspend fun fetchArchive(query: String): OnlineSearchResultBundle = coroutineScope {
        val musicLucene = if (query.isBlank()) {
            "mediatype:(audio) AND (collection:(audio_music) OR subject:(pop OR rock OR jazz OR acoustic OR indie)) AND NOT subject:(spoken) AND NOT subject:(audiobook)"
        } else {
            val safe = query.replace("\"", " ").trim()
            "(title:($safe) OR creator:($safe) OR subject:($safe)) AND mediatype:(audio)"
        }
        val losslessLucene = if (query.isBlank()) {
            "mediatype:(audio) AND (format:(\"24bit Flac\") OR format:(Flac) OR format:(WAVE)) AND (collection:(audio_music) OR collection:(opensource_audio)) AND NOT subject:(spoken) AND NOT subject:(audiobook)"
        } else {
            val safe = query.replace("\"", " ").trim()
            "(title:($safe) OR creator:($safe)) AND mediatype:(audio) AND (format:(Flac) OR format:(\"24bit Flac\") OR format:(WAVE))"
        }

        val musicUrl = "https://archive.org/advancedsearch.php?q=${encode(musicLucene)}&fl[]=identifier&fl[]=title&fl[]=creator&sort[]=downloads+desc&rows=5&page=1&output=json"
        val losslessUrl = "https://archive.org/advancedsearch.php?q=${encode(losslessLucene)}&fl[]=identifier&fl[]=title&fl[]=creator&sort[]=downloads+desc&rows=6&page=1&output=json"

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
                    if (id.isNotBlank() && seenIds.add(id)) add(doc)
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
                val qualityOptionsForLead = tracks.filter { it.title.lowercase() == leadTitle }
                    .distinctBy { "${it.formatLabel}|${it.bitrateKbps}" }.take(2)
                val otherLead = tracks.filter { it.title.lowercase() != leadTitle }.take(1)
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
            val computedBitrate = if (parsedBitrate > 0) parsedBitrate
            else if (fileSizeBytes > 0L && durationMs > 1000L) ((fileSizeBytes * 8L) / durationMs).toInt() else 0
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
            candidates.add(
                buildOnlineTrack(
                    uriString = "https://archive.org/download/$identifier/$encodedPath",
                    title = f.optString("title").trim()
                        .ifBlank { name.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ') }
                        .ifBlank { fallbackTitle },
                    artist = f.optString("artist").trim()
                        .ifBlank { f.optString("creator").trim() }
                        .ifBlank { fallbackCreator.ifBlank { "Artis Online" } },
                    album = fallbackTitle,
                    durationMs = durationMs,
                    artworkUrl = artworkUrl,
                    platform = OnlinePlatform.ARCHIVE,
                    mimeType = when {
                        isFlac -> "audio/flac"
                        isWav -> "audio/wav"
                        isM4a || isAlac -> "audio/mp4"
                        isOgg -> "audio/ogg"
                        else -> "audio/mpeg"
                    },
                    formatLabel = when {
                        isFlac -> "FLAC"
                        isWav -> "WAV"
                        isAlac -> "ALAC"
                        isM4a -> "AAC"
                        else -> lower.substringAfterLast('.').uppercase()
                    },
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
                if (trimmed.startsWith("[")) JSONArray(trimmed)
                else JSONObject(trimmed).let { it.optJSONArray("results") ?: it.optJSONArray("list") }
            }.getOrNull() ?: return@async emptyList()

            buildList {
                for (i in 0 until arr.length().coerceAtMost(14)) {
                    arr.optJSONObject(i)?.let { parseJioSaavnTrack(it)?.let(::add) }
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
                    val creator = unescapeHtmlEntities(p.optString("description").trim().ifBlank { "JioSaavn Editorial" })
                    add(OnlinePlaylistSuggestion(id, title, creator, art, 0, OnlinePlatform.JIOSAAVN))
                }
            }
        }
        OnlineSearchResultBundle(tracksDeferred.await(), playlistsDeferred.await())
    }

    private fun loadJioSaavnPlaylistTracks(playlistId: String): List<TrackEntity> {
        val body = httpGet("https://www.jiosaavn.com/api.php?__call=playlist.getDetails&_format=json&_marker=0&ctx=web6dot0&api_version=4&listid=${encode(playlistId)}")
            ?: return emptyList()
        val arr = runCatching {
            JSONObject(body).let { it.optJSONArray("list") ?: it.optJSONArray("songs") }
        }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { parseJioSaavnTrack(it)?.let(::add) }
            }
        }
    }

    private fun parseJioSaavnTrack(obj: JSONObject): TrackEntity? {
        val moreInfo = obj.optJSONObject("more_info")
        val encrypted = moreInfo?.optString("encrypted_media_url")?.takeIf { it.isNotBlank() }
            ?: obj.optString("encrypted_media_url").takeIf { it.isNotBlank() } ?: return null
        val supports320 = moreInfo?.optString("320kbps").equals("true", ignoreCase = true) ||
            obj.optString("320kbps").equals("true", ignoreCase = true)
        val decryptedUrl = decryptJioSaavnUrl(encrypted, prefer320 = supports320) ?: return null
        val bitrate = if (decryptedUrl.contains("_320.")) 320 else if (decryptedUrl.contains("_160.")) 160 else 96
        val title = unescapeHtmlEntities(obj.optString("title").trim().ifBlank { obj.optString("song").trim() })
            .ifBlank { return null }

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
        val subtitleArtist = obj.optString("subtitle").trim()
            .split("•", "·", "|")
            .map { it.trim() }
            .firstOrNull { segment ->
                segment.isNotBlank() &&
                    !segment.equals(title, ignoreCase = true) &&
                    !segment.equals(obj.optString("album").trim(), ignoreCase = true) &&
                    !segment.endsWith("- Single", ignoreCase = true) &&
                    !segment.endsWith("- EP", ignoreCase = true)
            }.orEmpty()
        val artist = unescapeHtmlEntities(
            artistFromMap.ifBlank { subtitleArtist }
                .ifBlank { obj.optString("primary_artists").trim() }
                .ifBlank { "Artis Online" }
        )
        val album = unescapeHtmlEntities(
            moreInfo?.optString("album")?.trim().orEmpty().ifBlank { obj.optString("album").trim() }.ifBlank { "JioSaavn" }
        )
        val durationSec = moreInfo?.optString("duration")?.toDoubleOrNull() ?: obj.optString("duration").toDoubleOrNull() ?: 0.0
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

    private suspend fun fetchCcMixter(query: String): OnlineSearchResultBundle {
        val url = if (query.isBlank()) "https://ccmixter.org/api/query?f=json&limit=10&sort=rank"
        else "https://ccmixter.org/api/query?f=json&search=${encode(query)}&limit=10"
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
                            durationMs = parseDurationMs(fmtInfo?.optString("ps")),
                            artworkUrl = "",
                            platform = OnlinePlatform.CCMIXTER,
                            mimeType = if (mime.isNotBlank()) mime else if (isFlac) "audio/flac" else "audio/mpeg",
                            formatLabel = formatLabel,
                            sampleRateHz = sampleRateHz,
                            bitDepth = 16,
                            bitrateKbps = bitrateKbps,
                            isLossless = isLossless,
                            isHiRes = sampleRateHz > 48000 && isLossless,
                            fileSizeBytes = fObj.optLong("file_filesize", 0L)
                        )
                    )
                }
                sortByHighestAudioQuality(fileCandidates).distinctBy { it.formatLabel }.take(2).forEach(::add)
            }
        }
        return OnlineSearchResultBundle(tracks, emptyList())
    }

    private suspend fun fetchAudius(query: String): OnlineSearchResultBundle = coroutineScope {
        val tracksDeferred = async {
            val url = if (query.isBlank()) "https://api.audius.co/v1/tracks/trending?app_name=EnbeesMusic&limit=14"
            else "https://api.audius.co/v1/tracks/search?query=${encode(query)}&app_name=EnbeesMusic"
            val body = httpGet(url, fast = true) ?: return@async emptyList()
            val arr = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: return@async emptyList()
            buildList {
                for (i in 0 until arr.length().coerceAtMost(12)) {
                    arr.optJSONObject(i)?.let { parseAudiusTrack(it)?.let(::add) }
                }
            }
        }
        val playlistsDeferred = async {
            val url = if (query.isBlank()) "https://api.audius.co/v1/playlists/trending?app_name=EnbeesMusic&limit=6"
            else "https://api.audius.co/v1/playlists/search?query=${encode(query)}&app_name=EnbeesMusic"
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
                        ?: artwork?.optString("150x150")?.takeIf { it.isNotBlank() } ?: ""
                    val count = obj.optInt("track_count", obj.optJSONArray("playlist_contents")?.length() ?: 0)
                    add(OnlinePlaylistSuggestion(id, name, creator, artUrl, count, OnlinePlatform.AUDIUS))
                }
            }
        }
        OnlineSearchResultBundle(tracksDeferred.await(), playlistsDeferred.await())
    }

    private fun loadAudiusPlaylistTracks(playlistId: String): List<TrackEntity> {
        val body = httpGet("https://api.audius.co/v1/playlists/$playlistId/tracks?app_name=EnbeesMusic") ?: return emptyList()
        val arr = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { parseAudiusTrack(it)?.let(::add) }
            }
        }
    }

    private fun parseAudiusTrack(obj: JSONObject): TrackEntity? {
        val id = obj.optString("id").trim()
        if (id.isBlank() || !obj.optBoolean("is_streamable", true)) return null
        val artwork = obj.optJSONObject("artwork")
        val artUrl = artwork?.optString("480x480")?.takeIf { it.isNotBlank() }
            ?: artwork?.optString("1000x1000")?.takeIf { it.isNotBlank() }
            ?: artwork?.optString("150x150")?.takeIf { it.isNotBlank() } ?: ""
        val user = obj.optJSONObject("user")
        val title = obj.optString("title").trim().ifBlank { "Untitled Track" }
        val artist = user?.optString("name")?.trim().orEmpty().ifBlank {
            user?.optString("handle")?.trim().orEmpty().ifBlank { "Artis Online" }
        }
        return buildOnlineTrack(
            uriString = "https://api.audius.co/v1/tracks/$id/stream?app_name=EnbeesMusic",
            title = title,
            artist = artist,
            album = obj.optString("genre").trim().ifBlank { "Audius" },
            durationMs = (obj.optDouble("duration", 0.0).coerceAtLeast(0.0) * 1000.0).toLong(),
            artworkUrl = artUrl,
            platform = OnlinePlatform.AUDIUS,
            mimeType = "audio/mpeg",
            formatLabel = "MP3",
            sampleRateHz = 48000,
            bitDepth = 16,
            bitrateKbps = 320
        )
    }

    private suspend fun fetchHearthis(query: String): OnlineSearchResultBundle {
        val url = if (query.isBlank()) "https://api-v2.hearthis.at/?type=popular&count=10"
        else "https://api-v2.hearthis.at/search/?q=${encode(query)}&type=tracks&count=10"
        val body = httpGet(url, fast = true) ?: return OnlineSearchResultBundle(emptyList(), emptyList())
        if (!body.trimStart().startsWith("[")) return OnlineSearchResultBundle(emptyList(), emptyList())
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
                val artist = obj.optJSONObject("user")?.optString("username")?.trim().orEmpty().ifBlank { "Artis Online" }
                val formatLabel = when {
                    dlExtLossless && dlLower.endsWith(".flac") -> "FLAC"
                    dlExtLossless && dlLower.endsWith(".wav") -> "WAV"
                    else -> "MP3"
                }
                val parsedBitrate = obj.optString("bitrate").toIntOrNull() ?: obj.optInt("bitrate", 0)
                val durationSec = obj.optString("duration").toDoubleOrNull() ?: obj.optDouble("duration", 0.0)
                add(
                    buildOnlineTrack(
                        uriString = chosenUrl,
                        title = title,
                        artist = artist,
                        album = obj.optString("genre").trim().ifBlank { "Hearthis" },
                        durationMs = (durationSec.coerceAtLeast(0.0) * 1000.0).toLong(),
                        artworkUrl = obj.optString("artwork_url").trim().replace("http://", "https://"),
                        platform = OnlinePlatform.HEARTHIS,
                        mimeType = if (formatLabel == "FLAC") "audio/flac" else if (formatLabel == "WAV") "audio/wav" else "audio/mpeg",
                        formatLabel = formatLabel,
                        sampleRateHz = 44100,
                        bitDepth = 16,
                        bitrateKbps = when {
                            parsedBitrate in 64..3000 -> parsedBitrate
                            dlExtLossless -> 1411
                            else -> 320
                        },
                        isLossless = dlExtLossless
                    )
                )
            }
        }
        return OnlineSearchResultBundle(tracks, emptyList())
    }

    private suspend fun fetchBandcamp(query: String): OnlineSearchResultBundle = coroutineScope {
        val searchSeed = query.ifBlank { "electronic" }
        val url = "https://bandcamp.com/api/bcsearch_public_api/1/autocomplete_elastic?search_text=${encode(searchSeed)}&full_resp=true"
        val body = httpGet(url, fast = true) ?: return@coroutineScope OnlineSearchResultBundle(emptyList(), emptyList())
        val results = runCatching {
            JSONObject(body).optJSONObject("auto")?.optJSONArray("results") ?: JSONObject(body).optJSONArray("results")
        }.getOrNull() ?: return@coroutineScope OnlineSearchResultBundle(emptyList(), emptyList())

        val candidates = buildList {
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val type = item.optString("type").lowercase()
                if (type != "t" && type != "a") continue
                val itemUrl = item.optString("url").trim().takeIf { it.startsWith("https://") } ?: continue
                val imgId = item.optLong("img_id", 0L)
                val fallbackArt = if (imgId > 0L) "https://f4.bcbits.com/img/a${imgId}_10.jpg" else ""
                add(listOf(type, itemUrl, item.optString("name").trim(), item.optString("band_name").trim(), fallbackArt))
                if (size >= 3) break
            }
        }

        val parsedItems = candidates.map { info ->
            async {
                withTimeoutOrNull(1800L) {
                    val pageUrl = info[1]
                    val html = httpGet(pageUrl, fast = true) ?: return@withTimeoutOrNull null
                    val attrMatch = Regex("""data-tralbum="([^"]+)"""").find(html) ?: return@withTimeoutOrNull null
                    val tralbum = JSONObject(unescapeHtmlEntities(attrMatch.groupValues[1]))
                    val trackInfo = tralbum.optJSONArray("trackinfo") ?: return@withTimeoutOrNull null
                    val albumArtId = tralbum.optJSONObject("current")?.optLong("art_id", 0L) ?: 0L
                    val artUrl = if (albumArtId > 0L) "https://f4.bcbits.com/img/a${albumArtId}_10.jpg" else info[4]
                    val bandArtist = tralbum.optString("artist").trim().ifBlank { info[3] }.ifBlank { "Bandcamp Artist" }
                    val albumTitle = tralbum.optJSONObject("current")?.optString("title")?.trim().orEmpty()
                        .ifBlank { info[2] }.ifBlank { "Bandcamp" }

                    val extractedTracks = buildList {
                        for (tIdx in 0 until trackInfo.length()) {
                            val t = trackInfo.optJSONObject(tIdx) ?: continue
                            val streamUrl = t.optJSONObject("file")?.optString("mp3-128")?.trim()
                                ?.takeIf { it.startsWith("http") } ?: continue
                            val tTitle = t.optString("title").trim().ifBlank { info[2] }.ifBlank { continue }
                            add(
                                buildOnlineTrack(
                                    uriString = streamUrl,
                                    title = tTitle,
                                    artist = bandArtist,
                                    album = albumTitle,
                                    durationMs = (t.optDouble("duration", 0.0).coerceAtLeast(0.0) * 1000.0).toLong(),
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
                        OnlinePlaylistSuggestion(pageUrl, albumTitle, bandArtist, artUrl, extractedTracks.size, OnlinePlatform.BANDCAMP, extractedTracks)
                    } else null
                    extractedTracks.take(2) to playlist
                }
            }
        }.awaitAll().filterNotNull()

        OnlineSearchResultBundle(parsedItems.flatMap { it.first }, parsedItems.mapNotNull { it.second })
    }

    private suspend fun getOrFetchSoundCloudClientId(): String? {
        cachedSoundCloudClientId?.let { return it }
        val homeHtml = httpGet("https://soundcloud.com/discover", fast = true) ?: return null
        val scripts = Regex("""https://a-v2\.sndcdn\.com/assets/[^"'\s]+\.js""")
            .findAll(homeHtml).map { it.value }.toList().takeLast(4).reversed()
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
        if (!found.isNullOrBlank()) cachedSoundCloudClientId = found
        return cachedSoundCloudClientId
    }

    private suspend fun fetchSoundCloud(query: String): OnlineSearchResultBundle = coroutineScope {
        val clientId = getOrFetchSoundCloudClientId()
            ?: return@coroutineScope OnlineSearchResultBundle(emptyList(), emptyList())

        val tracksDeferred = async {
            val url = if (query.isBlank()) "https://api-v2.soundcloud.com/charts?kind=top&genre=soundcloud%3Agenres%3Aall-music&client_id=$clientId&limit=10"
            else "https://api-v2.soundcloud.com/search/tracks?q=${encode(query)}&client_id=$clientId&limit=10"
            val body = httpGet(url, fast = true) ?: return@async emptyList()
            val arr = runCatching { JSONObject(body).optJSONArray("collection") }.getOrNull() ?: return@async emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val rawObj = arr.optJSONObject(i) ?: continue
                    parseSoundCloudTrack(rawObj.optJSONObject("track") ?: rawObj)?.let(::add)
                }
            }
        }
        val playlistsDeferred = async {
            if (query.isBlank()) return@async emptyList()
            val body = httpGet("https://api-v2.soundcloud.com/search/playlists?q=${encode(query)}&client_id=$clientId&limit=5", fast = true)
                ?: return@async emptyList()
            val arr = runCatching { JSONObject(body).optJSONArray("collection") }.getOrNull() ?: return@async emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optLong("id", 0L)
                    val title = obj.optString("title").trim()
                    if (id <= 0L || title.isBlank()) continue
                    val user = obj.optJSONObject("user")
                    val creator = user?.optString("username")?.trim().orEmpty().ifBlank { "Koleksi Pilihan" }
                    val art = (obj.optString("artwork_url").takeIf { it.isNotBlank() } ?: user?.optString("avatar_url").orEmpty())
                        .replace("-large.", "-t500x500.")
                    add(OnlinePlaylistSuggestion(id.toString(), title, creator, art, obj.optInt("track_count", 0), OnlinePlatform.SOUNDCLOUD))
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
                val kbps = if (isAac) (if (preset.contains("160")) 160 else 256) else 128
                if (progressiveUrl == null || kbps > progBitrateKbps) {
                    progressiveUrl = tUrl
                    progFormatLabel = if (isAac) "AAC" else "MP3"
                    progMimeType = if (isAac) "audio/mp4" else "audio/mpeg"
                    progBitrateKbps = kbps
                }
            } else if (protocol == "hls") {
                val isAac = preset.contains("aac") || mime.contains("mp4")
                val isOpus = preset.contains("opus") || mime.contains("opus")
                val kbps = if (isAac) (if (preset.contains("160")) 160 else 256) else 128
                if (hlsUrl == null || kbps > hlsBitrateKbps) {
                    hlsUrl = tUrl
                    hlsFormatLabel = if (isAac) "AAC" else if (isOpus) "OPUS" else "MP3"
                    hlsBitrateKbps = kbps
                }
            }
        }

        val chosenTranscodingUrl = progressiveUrl ?: hlsUrl ?: return null
        val isHls = progressiveUrl == null
        val formatLabel = if (isHls) hlsFormatLabel else progFormatLabel
        val trackIdStr = id.toString()
        soundCloudTranscodingCache[trackIdStr] = chosenTranscodingUrl

        val user = obj.optJSONObject("user")
        val art = (obj.optString("artwork_url").takeIf { it.isNotBlank() } ?: user?.optString("avatar_url").orEmpty())
            .replace("-large.", "-t500x500.")
        return buildOnlineTrack(
            uriString = "enbees://soundcloud/$trackIdStr",
            title = obj.optString("title").trim().ifBlank { "Untitled Track" },
            artist = user?.optString("username")?.trim().orEmpty().ifBlank { "Artis Online" },
            album = obj.optString("genre").trim().ifBlank { "SoundCloud" },
            durationMs = obj.optLong("full_duration", obj.optLong("duration", 0L)),
            artworkUrl = art,
            platform = OnlinePlatform.SOUNDCLOUD,
            mimeType = if (isHls) "application/x-mpegURL" else progMimeType,
            formatLabel = formatLabel,
            sampleRateHz = if (formatLabel == "OPUS") 48000 else 44100,
            bitDepth = 16,
            bitrateKbps = if (isHls) hlsBitrateKbps else progBitrateKbps
        )
    }

    private suspend fun resolveSoundCloudStreamUrl(trackId: String): SoundCloudStreamResult? {
        val clientId = getOrFetchSoundCloudClientId() ?: return null
        val candidates = mutableListOf<Pair<String, Boolean>>()
        soundCloudTranscodingCache[trackId]?.takeIf { it.isNotBlank() }?.let {
            candidates.add(it to it.contains("/hls", ignoreCase = true))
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
                    if (protocol == "progressive") progressive.add(u to false)
                    else if (protocol == "hls") hls.add(u to true)
                }
                (progressive + hls).forEach { pair ->
                    if (candidates.none { it.first == pair.first }) candidates.add(pair)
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

            val probed = probePlayableStream(resolvedUrl, PLAYBACK_HTTP_USER_AGENT, expectHls = hintHls)
            if (probed == null || isStreamUrlFailed(probed.finalUrl)) {
                markStreamUrlFailed(resolvedUrl)
                continue
            }
            StreamHeadersRegistry.registerHeaders(url = probed.finalUrl, userAgent = PLAYBACK_HTTP_USER_AGENT)
            if (primary == null) {
                primary = SoundCloudStreamResult(probed.finalUrl, probed.isHls || hintHls)
            } else if (probed.finalUrl != primary.url) {
                backups.add(probed.finalUrl)
                if (backups.size >= 2) break
            }
        }
        return primary?.copy(backupUrls = backups.distinct())
    }

    private suspend fun loadSoundCloudPlaylistTracks(playlistId: String): List<TrackEntity> {
        val clientId = getOrFetchSoundCloudClientId() ?: return emptyList()
        val body = httpGet("https://api-v2.soundcloud.com/playlists/$playlistId?client_id=$clientId") ?: return emptyList()
        val tracksArr = JSONObject(body).optJSONArray("tracks") ?: return emptyList()
        val parsed = mutableListOf<TrackEntity>()
        val missingIds = mutableListOf<Long>()
        for (i in 0 until tracksArr.length()) {
            val tObj = tracksArr.optJSONObject(i) ?: continue
            val parsedTrack = parseSoundCloudTrack(tObj)
            if (parsedTrack != null) parsed.add(parsedTrack)
            else if (!tObj.has("title")) {
                val stubId = tObj.optLong("id", 0L)
                if (stubId > 0L) missingIds.add(stubId)
            }
        }
        if (missingIds.isNotEmpty()) {
            val batchBody = httpGet("https://api-v2.soundcloud.com/tracks?ids=${missingIds.take(15).joinToString(",")}&client_id=$clientId")
            if (batchBody != null && batchBody.trimStart().startsWith("[")) {
                val arr = JSONArray(batchBody)
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { parseSoundCloudTrack(it)?.let(parsed::add) }
                }
            }
        }
        return parsed
    }

    private suspend fun fetchYouTube(query: String): OnlineSearchResultBundle = coroutineScope {
        val rawBundle = if (query.isBlank()) {
            val idDeferred = async {
                raceFirstNonNull(
                    timeoutMs = 4500L,
                    producers = listOf(
                        { runCatching { fetchYouTubeViaInnerTube("lagu pop rock indonesia terpopuler official audio -anak -balita") }.getOrNull()?.takeIf { it.tracks.isNotEmpty() } },
                        { searchYouTubeTracks("lagu pop rock indonesia terpopuler official audio -anak -balita", limit = 16).getOrNull()?.takeIf { it.tracks.isNotEmpty() } }
                    )
                )
            }
            val globalDeferred = async {
                raceFirstNonNull(
                    timeoutMs = 4500L,
                    producers = listOf(
                        { runCatching { fetchYouTubeViaInnerTube("popular songs top hits official audio -kids -nursery") }.getOrNull()?.takeIf { it.tracks.isNotEmpty() } },
                        { searchYouTubeTracks("popular songs top hits official audio -kids -nursery", limit = 16).getOrNull()?.takeIf { it.tracks.isNotEmpty() } }
                    )
                )
            }
            val idRes = idDeferred.await()
            val glRes = globalDeferred.await()
            val combinedTracks = interleaveLists(listOfNotNull(idRes?.tracks, glRes?.tracks))
                .distinctBy { it.uriString }
            val combinedPlaylists = interleaveLists(listOfNotNull(idRes?.playlists, glRes?.playlists))
                .distinctBy { it.id }
            OnlineSearchResultBundle(combinedTracks, combinedPlaylists)
        } else {
            // Race direct InnerTube JSON search and NewPipeExtractor in parallel so whichever
            // succeeds first returns immediately without waiting on sequential timeouts.
            val primaryProducers = listOf<suspend () -> OnlineSearchResultBundle?>(
                {
                    runCatching { fetchYouTubeViaInnerTube(query) }
                        .onFailure { Log.w(TAG, "InnerTube search failed: ${it.message}") }
                        .getOrNull()
                        ?.takeIf { it.tracks.isNotEmpty() || it.playlists.isNotEmpty() }
                },
                {
                    searchYouTubeTracks(query, limit = 16)
                        .onFailure { Log.w(TAG, "NewPipe search failed: ${it.message}") }
                        .getOrNull()
                        ?.takeIf { it.tracks.isNotEmpty() || it.playlists.isNotEmpty() }
                }
            )
            raceFirstNonNull(timeoutMs = 4500L, producers = primaryProducers)
                ?: OnlineSearchResultBundle(emptyList(), emptyList())
        }.takeIf { it.tracks.isNotEmpty() || it.playlists.isNotEmpty() }
            ?: run {
                val producers = buildList<suspend () -> OnlineSearchResultBundle?> {
                    buildOrderedBaseUrls(preferredPipedBase, pipedInstances).forEach { base ->
                        add {
                            runCatching { fetchYouTubeViaPiped(base, query) }.getOrNull()
                                ?.takeIf { it.tracks.isNotEmpty() || it.playlists.isNotEmpty() }
                                ?.also { preferredPipedBase = base }
                        }
                    }
                    buildOrderedBaseUrls(preferredInvidiousBase, invidiousInstances).forEach { base ->
                        add {
                            runCatching { fetchYouTubeViaInvidious(base, query) }.getOrNull()
                                ?.takeIf { it.tracks.isNotEmpty() || it.playlists.isNotEmpty() }
                                ?.also { preferredInvidiousBase = base }
                        }
                    }
                }
                raceFirstNonNull(timeoutMs = 2800L, producers = producers)
                    ?: OnlineSearchResultBundle(emptyList(), emptyList())
            }

        val queryLower = query.lowercase()
        val wantsLongMix = listOf("album", "mix", "full", "nonstop", "live", "concert").any { queryLower.contains(it) }
        if (wantsLongMix || rawBundle.tracks.size <= 4) return@coroutineScope rawBundle

        val normalTracks = rawBundle.tracks.filter { it.durationMs in 1L..900_000L }
        val filteredTracks = if (normalTracks.size >= 4) normalTracks.take(12)
        else (normalTracks + rawBundle.tracks.filter { it.durationMs > 900_000L }.take(2)).take(12)
        rawBundle.copy(tracks = filteredTracks)
    }

    private suspend fun fetchYouTubeViaInnerTube(
        query: String,
        fast: Boolean = true,
        useVisitorData: Boolean = true
    ): OnlineSearchResultBundle {
        // Use cached visitorData immediately without stalling search on sw.js_data network call.
        // A stale visitorData can make InnerTube answer empty/400 while
        // the same request without it succeeds, so empty results retry
        // once bare (see below).
        val vData = if (useVisitorData) {
            visitorDataProvider.visitorData?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        val payload = JSONObject().apply {
            put("query", query)
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", PlayerClientMatcher.WEB.clientName)
                    put("clientVersion", PlayerClientMatcher.WEB.clientVersion)
                    put("hl", "en")
                    put("gl", "ID")
                    if (!vData.isNullOrBlank()) put("visitorData", vData)
                })
            })
        }
        val headers = buildMap {
            putAll(PlayerClientMatcher.WEB.mediaHeaders())
            if (!vData.isNullOrBlank()) put("X-Goog-Visitor-Id", vData)
        }
        val body = httpPostJson(
            url = "https://www.youtube.com/youtubei/v1/search?prettyPrint=false",
            jsonBody = payload.toString(),
            headers = headers,
            fast = fast
        )
        if (body == null) {
            return if (vData != null) {
                fetchYouTubeViaInnerTube(query, fast = fast, useVisitorData = false)
            } else {
                OnlineSearchResultBundle(emptyList(), emptyList())
            }
        }

        val tracks = mutableListOf<TrackEntity>()
        val playlists = mutableListOf<OnlinePlaylistSuggestion>()
        runCatching { collectInnerTubeSearchItems(JSONObject(body), tracks, playlists) }
        if (tracks.isEmpty() && vData != null) {
            return fetchYouTubeViaInnerTube(query, fast = fast, useVisitorData = false)
        }
        return OnlineSearchResultBundle(
            tracks = tracks.distinctBy { it.uriString }.take(10),
            playlists = playlists.distinctBy { it.id }.take(5)
        )
    }

    /**
     * YouTube Music radio for the seed: ONE request returns ~50 related
     * songs. Ten parallel artist searches on a slow link split a few
     * KB/s ten ways and every response timed out unfinished, leaving a
     * one-track queue; a single radio request gets the full bandwidth.
     * Local seeds first resolve to a videoId with one search.
     */
    /**
     * Official YouTube Music home (browse FEmusic_home): original
     * songs curated by YT Music, like Vivi/Metrolist show. Search
     * results are full of junk uploads, so home must not come from
     * search queries.
     */
    private suspend fun fetchYouTubeMusicHome(): List<TrackEntity> {
        val vData = visitorDataProvider.visitorData?.takeIf { it.isNotBlank() }
        val payload = JSONObject().apply {
            put("browseId", "FEmusic_home")
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", "1.20250101.01.00")
                    put("hl", "id")
                    put("gl", "ID")
                    if (!vData.isNullOrBlank()) put("visitorData", vData)
                })
            })
        }
        val headers = buildMap {
            put("X-YouTube-Client-Name", "67")
            put("X-YouTube-Client-Version", "1.20250101.01.00")
            put("Origin", "https://music.youtube.com")
            put("Referer", "https://music.youtube.com/")
            if (!vData.isNullOrBlank()) put("X-Goog-Visitor-Id", vData)
        }
        val body = httpPostJson(
            url = "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false",
            jsonBody = payload.toString(),
            headers = headers,
            fast = false
        ) ?: return emptyList()
        val tracks = mutableListOf<TrackEntity>()
        runCatching { collectMusicHomeItems(JSONObject(body), tracks) }
        return tracks.distinctBy { it.uriString }.take(40)
    }

    /** YouTube Music song-filtered search: original songs only. */
    private suspend fun fetchYouTubeMusicSongs(query: String, globalLocale: Boolean = false): List<TrackEntity> {
        val vData = visitorDataProvider.visitorData?.takeIf { it.isNotBlank() }
        val payload = JSONObject().apply {
            put("query", query)
            // Songs filter params for WEB_REMIX search.
            put("params", "EgWKAQIIAWoMEAMQBBAJEA4QChAF")
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", "1.20250101.01.00")
                    put("hl", if (globalLocale) "en" else "id")
                    put("gl", if (globalLocale) "US" else "ID")
                    if (!vData.isNullOrBlank()) put("visitorData", vData)
                })
            })
        }
        val headers = buildMap {
            put("X-YouTube-Client-Name", "67")
            put("X-YouTube-Client-Version", "1.20250101.01.00")
            put("Origin", "https://music.youtube.com")
            put("Referer", "https://music.youtube.com/")
            if (!vData.isNullOrBlank()) put("X-Goog-Visitor-Id", vData)
        }
        val body = httpPostJson(
            url = "https://music.youtube.com/youtubei/v1/search?prettyPrint=false",
            jsonBody = payload.toString(),
            headers = headers,
            fast = false
        ) ?: return emptyList()
        val tracks = mutableListOf<TrackEntity>()
        runCatching { collectMusicHomeItems(JSONObject(body), tracks) }
        return tracks.distinctBy { it.uriString }.take(25)
    }

    private fun collectMusicHomeItems(node: Any?, tracks: MutableList<TrackEntity>) {
        when (node) {
            is JSONObject -> {
                node.optJSONObject("musicResponsiveListItemRenderer")
                    ?.let { parseMusicHomeItem(it)?.let(tracks::add) }
                node.optJSONObject("musicTwoRowItemRenderer")
                    ?.let { parseMusicHomeItem(it)?.let(tracks::add) }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k == "musicResponsiveListItemRenderer" ||
                        k == "musicTwoRowItemRenderer"
                    ) continue
                    collectMusicHomeItems(node.opt(k), tracks)
                }
            }
            is JSONArray -> for (i in 0 until node.length()) {
                collectMusicHomeItems(node.opt(i), tracks)
            }
        }
    }

    private fun parseMusicHomeItem(item: JSONObject): TrackEntity? {
        // videoId lives in the play overlay or navigation endpoint.
        var videoId = item.optJSONObject("overlay")
            ?.optJSONObject("musicItemThumbnailOverlayRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("musicPlayButtonRenderer")
            ?.optJSONObject("playNavigationEndpoint")
            ?.optJSONObject("watchEndpoint")
            ?.optString("videoId").orEmpty()
        if (videoId.isBlank()) {
            videoId = item.optJSONObject("navigationEndpoint")
                ?.optJSONObject("watchEndpoint")
                ?.optString("videoId").orEmpty()
        }
        if (videoId.isBlank()) return null
        val flex = item.optJSONArray("flexColumns")
        val title = if (flex != null && flex.length() > 0) {
            extractInnerTubeText(
                flex.optJSONObject(0)
                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text")
            )
        } else {
            extractInnerTubeText(item.optJSONObject("title"))
        }.trim()
        if (title.isBlank()) return null
        val subtitle = if (flex != null && flex.length() > 1) {
            extractInnerTubeText(
                flex.optJSONObject(1)
                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text")
            )
        } else {
            extractInnerTubeText(item.optJSONObject("subtitle"))
        }
        val artist = subtitle.substringBefore(" •").trim()
            .ifBlank { "Artis Online" }
        val thumbs = item.optJSONObject("thumbnail")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
        val thumb = thumbs?.optJSONObject((thumbs.length() - 1).coerceAtLeast(0))
            ?.optString("url")?.takeIf { it.startsWith("http") }
            ?.replace(Regex("""=w\d+-h\d+"""), "=w544-h544")
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        return buildOnlineTrack(
            "enbees://youtube/$videoId", title, artist, "YouTube",
            0L, thumb, OnlinePlatform.YOUTUBE, "audio/mp4", "AAC", 44100, 16, 128
        )
    }

    private suspend fun fetchYouTubeRadioQueue(
        seedTrack: TrackEntity,
        cleanArtist: String,
        cleanTitle: String
    ): List<TrackEntity> {
        var videoId = extractVideoIdFromUrl(seedTrack.stableId)
            ?: extractVideoIdFromUrl(seedTrack.uriString)
        if (videoId.isNullOrBlank()) {
            val seedQuery = listOf(cleanArtist, cleanTitle, "official audio")
                .filter { it.isNotBlank() }.joinToString(" ")
            if (seedQuery.isBlank()) return emptyList()
            val seedHits = runCatching {
                fetchYouTubeViaInnerTube(seedQuery, fast = false).tracks
            }.getOrDefault(emptyList())
            val seedMatch = seedHits.firstOrNull { isSameCoreSong(seedTrack, it) }
                ?: seedHits.firstOrNull()
            videoId = seedMatch?.let {
                extractVideoIdFromUrl(it.stableId) ?: extractVideoIdFromUrl(it.uriString)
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
                Log.i(TAG, "[RADIO_FILL] youtube radio seed=$videoId client=$clientName vd=$withVisitorData tracks=${tracks.size}")
                setRadioDiagnostic("radio $clientName: ${tracks.size} lagu, menyaring genre…")
                return tracks
            }
        }
        setRadioDiagnostic("radio kosong ($lastHttpDiagnostic)")
        Log.i(TAG, "[RADIO_FILL] youtube radio seed=$videoId tracks=0 http=$lastHttpDiagnostic")
        return emptyList()
    }

    private fun fetchRadioPanel(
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
            .filter { extractVideoIdFromUrl(it.uriString) != videoId }
    }

    private fun collectRadioPanelItems(node: Any?, tracks: MutableList<TrackEntity>) {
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

    private fun parseRadioPanelItem(item: JSONObject): TrackEntity? {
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

    private fun collectInnerTubeSearchItems(
        node: Any?,
        tracks: MutableList<TrackEntity>,
        playlists: MutableList<OnlinePlaylistSuggestion>
    ) {
        when (node) {
            is JSONObject -> {
                if (tracks.size < 12) node.optJSONObject("videoRenderer")?.let { parseInnerTubeVideoRenderer(it)?.let(tracks::add) }
                if (playlists.size < 5) node.optJSONObject("playlistRenderer")?.let { parseInnerTubePlaylistRenderer(it)?.let(playlists::add) }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k == "videoRenderer" || k == "playlistRenderer") continue
                    collectInnerTubeSearchItems(node.opt(k), tracks, playlists)
                }
            }
            is JSONArray -> for (i in 0 until node.length()) collectInnerTubeSearchItems(node.opt(i), tracks, playlists)
        }
    }

    private fun parseInnerTubeVideoRenderer(vr: JSONObject): TrackEntity? {
        val videoId = vr.optString("videoId").trim()
        if (videoId.isBlank()) return null
        val durationMs = parseInnerTubeDurationMs(extractInnerTubeText(vr.optJSONObject("lengthText")))
        if (durationMs <= 0L) return null
        val title = extractInnerTubeText(vr.optJSONObject("title")).ifBlank { return null }
        val artist = extractInnerTubeText(vr.optJSONObject("ownerText"))
            .ifBlank { extractInnerTubeText(vr.optJSONObject("longBylineText")) }
            .ifBlank { "Artis Online" }
        val thumbs = vr.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumb = thumbs?.optJSONObject((thumbs.length() - 1).coerceAtLeast(0))?.optString("url")
            ?.takeIf { it.startsWith("http") } ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        return buildOnlineTrack("enbees://youtube/$videoId", title, artist, "YouTube", durationMs, thumb, OnlinePlatform.YOUTUBE, "audio/mp4", "AAC", 44100, 16, 128)
    }

    private fun parseInnerTubePlaylistRenderer(pr: JSONObject): OnlinePlaylistSuggestion? {
        val playlistId = pr.optString("playlistId").trim()
        if (playlistId.isBlank()) return null
        val title = extractInnerTubeText(pr.optJSONObject("title")).ifBlank { return null }
        val creator = extractInnerTubeText(pr.optJSONObject("shortBylineText"))
            .ifBlank { extractInnerTubeText(pr.optJSONObject("longBylineText")) }
            .ifBlank { "Koleksi Pilihan" }
        val count = pr.optString("videoCount").toIntOrNull()
            ?: extractInnerTubeText(pr.optJSONObject("videoCountText")).filter { it.isDigit() }.toIntOrNull() ?: 0
        val thumbs = pr.optJSONArray("thumbnails")?.optJSONObject(0)?.optJSONArray("thumbnails")
        val thumb = thumbs?.optJSONObject((thumbs.length() - 1).coerceAtLeast(0))?.optString("url")
            ?.takeIf { it.startsWith("http") } ?: ""
        return OnlinePlaylistSuggestion(playlistId, title, creator, thumb, count, OnlinePlatform.YOUTUBE)
    }

    private fun extractInnerTubeText(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText").trim()
        if (simple.isNotEmpty()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        return buildString {
            for (i in 0 until runs.length()) append(runs.optJSONObject(i)?.optString("text").orEmpty())
        }.trim()
    }

    private fun fetchYouTubeViaPiped(baseUrl: String, query: String): OnlineSearchResultBundle {
        val tracks = mutableListOf<TrackEntity>()
        if (query.isBlank()) {
            val trendJson = httpGet("$baseUrl/trending?region=ID", fast = true)
            if (trendJson != null && trendJson.trimStart().startsWith("[")) {
                val arr = JSONArray(trendJson)
                for (i in 0 until arr.length().coerceAtMost(8)) arr.optJSONObject(i)?.let { parsePipedStreamItem(it)?.let(tracks::add) }
            }
        } else {
            val songJson = httpGet("$baseUrl/search?q=${encode(query)}&filter=music_songs", fast = true)
                ?: httpGet("$baseUrl/search?q=${encode(query)}&filter=videos", fast = true)
            val items = songJson?.let { JSONObject(it).optJSONArray("items") }
            if (items != null) {
                for (i in 0 until items.length().coerceAtMost(8)) items.optJSONObject(i)?.let { parsePipedStreamItem(it)?.let(tracks::add) }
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
        val thumb = obj.optString("thumbnail").trim().ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }
        return buildOnlineTrack("enbees://youtube/$videoId", title, artist, "YouTube", (durationSec * 1000.0).toLong(), thumb, OnlinePlatform.YOUTUBE, "audio/mp4", "AAC", 44100, 16, 128)
    }

    private fun fetchYouTubeViaInvidious(baseUrl: String, query: String): OnlineSearchResultBundle {
        val tracks = mutableListOf<TrackEntity>()
        if (query.isBlank()) {
            val body = httpGet("$baseUrl/api/v1/popular?region=ID", fast = true)
                ?: httpGet("$baseUrl/api/v1/search?q=${encode("musik populer indonesia")}&type=video&region=ID", fast = true)
                ?: return OnlineSearchResultBundle(emptyList(), emptyList())
            val arr = JSONArray(body)
            for (i in 0 until arr.length().coerceAtMost(8)) arr.optJSONObject(i)?.let { parseInvidiousVideo(it)?.let(tracks::add) }
        } else {
            val body = httpGet("$baseUrl/api/v1/search?q=${encode(query)}&type=video", fast = true)
            if (body != null && body.trimStart().startsWith("[")) {
                val arr = JSONArray(body)
                for (i in 0 until arr.length().coerceAtMost(8)) arr.optJSONObject(i)?.let { parseInvidiousVideo(it)?.let(tracks::add) }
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
        val thumbUrl = obj.optJSONArray("videoThumbnails")?.optJSONObject(0)?.optString("url")
            ?.takeIf { it.startsWith("http") } ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        return buildOnlineTrack("enbees://youtube/$videoId", title, artist, "YouTube", (durationSec * 1000.0).toLong(), thumbUrl, OnlinePlatform.YOUTUBE, "audio/mp4", "AAC", 44100, 16, 128)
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
        val origin: String? = null,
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

    private suspend fun getOrFetchYouTubeVisitorData(): String? {
        val now = System.currentTimeMillis()
        visitorDataProvider.ensureVisitorData(refresh = false)?.takeIf { it.isNotBlank() }?.let {
            cachedYouTubeVisitorData = it
            cachedYouTubeVisitorDataAtMs = now
            return it
        }
        cachedYouTubeVisitorData?.let { if (now - cachedYouTubeVisitorDataAtMs < 25 * 60_000L) return it }
        val payload = JSONObject().apply {
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", PlayerClientMatcher.ANDROID_VR.clientName)
                    put("clientVersion", PlayerClientMatcher.ANDROID_VR.clientVersion)
                    put("hl", "id")
                    put("gl", "ID")
                })
            })
        }
        val body = httpPostJson(
            url = "https://youtubei.googleapis.com/youtubei/v1/visitor_id?prettyPrint=false",
            jsonBody = payload.toString(),
            headers = mapOf("User-Agent" to PlayerClientMatcher.ANDROID_VR.userAgent)
        ) ?: return cachedYouTubeVisitorData
        runCatching {
            JSONObject(body).optJSONObject("responseContext")?.optString("visitorData")?.trim()
        }.getOrNull()?.takeIf { it.isNotBlank() }?.let {
            cachedYouTubeVisitorData = it
            cachedYouTubeVisitorDataAtMs = now
        }
        return cachedYouTubeVisitorData
    }

    private fun fetchWatchPagePlayerMeta(videoId: String, ytCookies: String?): WatchPagePlayerMeta {
        val headers = buildMap {
            put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36")
            put("Accept-Language", "id-ID,id;q=0.9,en;q=0.8")
            if (!ytCookies.isNullOrBlank()) put("Cookie", ytCookies)
        }
        val watchHtml = httpGetWithHeaders("https://www.youtube.com/watch?v=$videoId&bpctr=9999999999&has_verified=1", headers)
        var fullJsUrl = watchHtml?.let { extractJsUrl(it) }
        var sts = watchHtml?.let { extractSts(it) }
        var playerResponse = watchHtml?.let { extractEmbeddedJsonObject(it, "ytInitialPlayerResponse") }

        if (fullJsUrl.isNullOrBlank() || sts == null) {
            val embedHtml = httpGetWithHeaders("https://www.youtube.com/embed/$videoId", headers + ("Referer" to "https://www.youtube.com/"))
            if (!embedHtml.isNullOrBlank()) {
                if (fullJsUrl.isNullOrBlank()) fullJsUrl = extractJsUrl(embedHtml)
                if (sts == null) sts = extractSts(embedHtml)
                if (playerResponse == null) playerResponse = extractEmbeddedJsonObject(embedHtml, "ytInitialPlayerResponse")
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
        return WatchPagePlayerMeta(sts ?: cachedPlayerSts, fullJsUrl ?: cachedPlayerJsUrl, playerResponse)
    }

    private fun extractJsUrl(html: String): String? =
        Regex(""""(?:PLAYER_JS_URL|jsUrl)"\s*:\s*"([^"]+)"""").find(html)?.groupValues?.getOrNull(1)
            ?.replace("\\/", "/")?.let { if (it.startsWith("http")) it else "https://www.youtube.com$it" }

    private fun extractSts(html: String): Int? =
        Regex(""""STS"\s*:\s*(\d+)""").find(html)?.groupValues?.getOrNull(1)?.toIntOrNull()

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
            if (escaped) { escaped = false; continue }
            if (ch == '\\' && inString) { escaped = true; continue }
            if (ch == '"') { inString = !inString; continue }
            if (!inString) {
                if (ch == '{') depth++
                else if (ch == '}') {
                    depth--
                    if (depth == 0) return runCatching { JSONObject(html.substring(braceStart, i + 1)) }.getOrNull()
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
        if (ops.isNotEmpty()) cipherOpsCache[url] = ops
        return ops
    }

    private suspend fun tryResolveYouTubeViaNewPipe(
        videoId: String,
        baseTrack: TrackEntity,
        stableId: String
    ): Pair<TrackEntity?, Throwable?> {
        val startedAt = System.currentTimeMillis()
        val excludedClients = selfHealingEngine.getExcludedClients(videoId)
        val newPipeRes = extractBestYouTubeAudioStream(videoId, excludedClients)
        val extracted = newPipeRes.getOrNull()
        if (extracted != null) {
            val allUrls = (listOf(extracted.streamUrl) + extracted.backupStreamUrls)
                .filter { it.startsWith("http", ignoreCase = true) && !isStreamUrlFailed(it) }.distinct()
            var verifiedPrimaryUrl: String? = null
            var verifiedIsHls = false
            val verifiedBackups = mutableListOf<String>()

            for (candidateUrl in allUrls) {
                val profile = PlayerClientMatcher.forStreamUrl(candidateUrl)
                val isHls = candidateUrl.contains(".m3u8", ignoreCase = true) ||
                    (candidateUrl == extracted.streamUrl && extracted.mimeType.equals("application/x-mpegURL", true))
                val probed = probePlayableStream(
                    url = candidateUrl,
                    userAgent = profile.userAgent,
                    extraHeaders = profile.mediaHeaders(),
                    expectHls = isHls
                )
                if (probed != null && !isStreamUrlFailed(probed.finalUrl)) {
                    val finalProfile = PlayerClientMatcher.forStreamUrl(probed.finalUrl)
                    StreamHeadersRegistry.registerHeaders(
                        url = probed.finalUrl,
                        userAgent = finalProfile.userAgent,
                        referer = finalProfile.referer,
                        origin = finalProfile.origin,
                        cookie = null
                    )
                    if (probed.finalUrl != candidateUrl) {
                        StreamHeadersRegistry.registerHeaders(
                            url = candidateUrl,
                            userAgent = profile.userAgent,
                            referer = profile.referer,
                            origin = profile.origin,
                            cookie = null
                        )
                    }
                    if (verifiedPrimaryUrl == null) {
                        verifiedPrimaryUrl = probed.finalUrl
                        verifiedIsHls = probed.isHls
                    } else if (probed.finalUrl != verifiedPrimaryUrl) {
                        verifiedBackups.add(probed.finalUrl)
                    }
                } else {
                    markStreamUrlFailed(candidateUrl)
                    PlayerClientMatcher.extractClientNameParam(candidateUrl)?.let { failedClient ->
                        selfHealingEngine.excludeClientTemporarily(videoId, failedClient)
                    }
                }
            }

            if (verifiedPrimaryUrl != null) {
                if (verifiedBackups.isNotEmpty()) {
                    BackupStreamRegistry.registerBackupStreams(verifiedPrimaryUrl, verifiedBackups.distinct())
                }
                val winningClient = PlayerClientMatcher.extractClientNameParam(verifiedPrimaryUrl)
                    ?: PlayerClientMatcher.forStreamUrl(verifiedPrimaryUrl).clientName
                selfHealingEngine.recordSuccess(
                    YouTubeResolutionStrategy.NEWPIPE_EXTRACTOR,
                    System.currentTimeMillis() - startedAt,
                    videoId,
                    clientName = winningClient
                )
                return baseTrack.copy(
                    uriString = verifiedPrimaryUrl,
                    canonicalUri = stableId,
                    formatLabel = extracted.formatLabel,
                    mimeType = if (verifiedIsHls) "application/x-mpegURL" else extracted.mimeType,
                    bitrateKbps = extracted.bitrateKbps,
                    sampleRateHz = extracted.sampleRateHz
                ) to null
            } else {
                selfHealingEngine.recordFailure(YouTubeResolutionStrategy.NEWPIPE_EXTRACTOR, FailureDiagnosis.FORBIDDEN_403)
                return null to IllegalStateException("Extracted stream rejected by upstream host.")
            }
        } else {
            val err = newPipeRes.exceptionOrNull()
            selfHealingEngine.recordFailure(
                YouTubeResolutionStrategy.NEWPIPE_EXTRACTOR,
                selfHealingEngine.diagnoseError(message = err?.message)
            )
            return null to err
        }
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

        // Opsi B primary resolver: InnerTubeX v0.13.2 (anonymous Stage 1) + NewPipeExtractor v0.26.3 fallback
        val primaryResolver = streamResolver
        if (primaryResolver != null && excludeStrategies.isEmpty() && excludeStrategy == null) {
            try {
                val resolved = primaryResolver.resolve(videoId)
                val profile = PlayerClient.forStreamUrl(resolved.url)
                StreamHeadersRegistry.registerHeaders(
                    url = resolved.url,
                    userAgent = resolved.headers["User-Agent"] ?: profile.userAgent,
                    referer = if (profile.isNative) null else (resolved.headers["Referer"] ?: profile.referer),
                    origin = if (profile.isNative) null else (resolved.headers["Origin"] ?: profile.origin),
                    cookie = null
                )
                val validBackups = resolved.backupUrls.filter { !isStreamUrlFailed(it) && it != resolved.url }
                if (validBackups.isNotEmpty()) {
                    validBackups.forEach { bUrl ->
                        val bProfile = PlayerClient.forStreamUrl(bUrl)
                        StreamHeadersRegistry.registerHeaders(
                            url = bUrl,
                            userAgent = bProfile.userAgent,
                            referer = bProfile.referer,
                            origin = bProfile.origin,
                            cookie = null
                        )
                    }
                    BackupStreamRegistry.registerBackupStreams(resolved.url, validBackups.distinct())
                }
                return Result.success(
                    baseTrack.copy(
                        uriString = resolved.url,
                        canonicalUri = stableId,
                        formatLabel = resolved.formatLabel,
                        mimeType = resolved.mimeType,
                        bitrateKbps = resolved.bitrateKbps,
                        sampleRateHz = resolved.sampleRateHz
                    )
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (pue: PermanentlyUnplayableException) {
                return Result.failure(pue)
            } catch (t: Throwable) {
                lastError = t
                Log.w("OnlineStreamRepo", "StreamResolver primary failed for $videoId, falling back: ${t.message}")
            }
        }

        val phases = selfHealingEngine.rankedTopLevelPhases(excludeStrategy, excludeStrategies)
        val attemptedNewPipe = AtomicBoolean(false)
        val attemptedInnerTube = AtomicBoolean(false)
        val attemptedMirrors = AtomicBoolean(false)
        val deadlineMs = System.currentTimeMillis() + 14_000L

        val hasNewPipePhase = YouTubeResolutionStrategy.NEWPIPE_EXTRACTOR in phases
        val hasInnerTubePhase = phases.any { it.name.startsWith("INNERTUBE_") }
        if (hasNewPipePhase && hasInnerTubePhase) {
            attemptedNewPipe.set(true)
            attemptedInnerTube.set(true)
            val raceWin = raceFirstNonNull<TrackEntity>(
                timeoutMs = 7_000L,
                producers = listOf(
                    {
                        val (resolved, err) = tryResolveYouTubeViaNewPipe(videoId, baseTrack, stableId)
                        if (err != null && lastError == null) lastError = err
                        resolved
                    },
                    {
                        val startedAt = System.currentTimeMillis()
                        val (innerTubeFallback, playabilityHint, winStrategy) = resolveYouTubeViaInnerTube(
                            videoId, excludeStrategy, excludeStrategies
                        )
                        if (innerTubeFallback != null && winStrategy != null && !isStreamUrlFailed(innerTubeFallback.url)) {
                            val primaryMatched = if (PlayerClientMatcher.isGoogleVideoUrl(innerTubeFallback.url)) {
                                PlayerClientMatcher.forStreamUrl(innerTubeFallback.url)
                            } else null
                            val primaryOrigin = primaryMatched?.origin ?: innerTubeFallback.origin
                            val primaryReferer = primaryMatched?.referer ?: primaryOrigin?.let { "$it/" }
                            val primaryUa = primaryMatched?.userAgent ?: innerTubeFallback.userAgent
                            StreamHeadersRegistry.registerHeaders(
                                url = innerTubeFallback.url,
                                userAgent = primaryUa,
                                referer = primaryReferer,
                                origin = primaryOrigin,
                                cookie = null
                            )
                            val validBackups = innerTubeFallback.backupUrls.filter { !isStreamUrlFailed(it) && it != innerTubeFallback.url }
                            validBackups.forEach { bUrl ->
                                val bMatched = if (PlayerClientMatcher.isGoogleVideoUrl(bUrl)) PlayerClientMatcher.forStreamUrl(bUrl) else null
                                val bOrigin = bMatched?.origin ?: innerTubeFallback.origin
                                val bReferer = bMatched?.referer ?: bOrigin?.let { "$it/" }
                                StreamHeadersRegistry.registerHeaders(
                                    url = bUrl,
                                    userAgent = bMatched?.userAgent ?: innerTubeFallback.userAgent,
                                    referer = bReferer,
                                    origin = bOrigin,
                                    cookie = null
                                )
                            }
                            if (validBackups.isNotEmpty()) BackupStreamRegistry.registerBackupStreams(innerTubeFallback.url, validBackups)
                            selfHealingEngine.recordSuccess(
                                winStrategy,
                                System.currentTimeMillis() - startedAt,
                                videoId,
                                clientName = innerTubeFallback.clientName ?: primaryMatched?.clientName
                            )
                            baseTrack.copy(
                                uriString = innerTubeFallback.url,
                                canonicalUri = stableId,
                                formatLabel = innerTubeFallback.formatLabel,
                                mimeType = innerTubeFallback.mimeType,
                                bitrateKbps = innerTubeFallback.bitrateKbps,
                                sampleRateHz = innerTubeFallback.sampleRateHz
                            )
                        } else {
                            if (!playabilityHint.isNullOrBlank()) lastHint = playabilityHint
                            null
                        }
                    }
                )
            )
            if (raceWin != null) return Result.success(raceWin)
        }

        for (phase in phases) {
            val startedAt = System.currentTimeMillis()
            val remainingMs = deadlineMs - startedAt
            if (remainingMs <= 800L) break
            if (phase == YouTubeResolutionStrategy.WEBVIEW_EXTRACTOR && remainingMs < 5_500L) {
                continue
            }
            when (phase) {
                YouTubeResolutionStrategy.NEWPIPE_EXTRACTOR -> {
                    if (attemptedNewPipe.compareAndSet(false, true)) {
                        val (resolved, err) = tryResolveYouTubeViaNewPipe(videoId, baseTrack, stableId)
                        if (resolved != null) return Result.success(resolved)
                        if (err != null) lastError = err
                    }
                }
                YouTubeResolutionStrategy.INNERTUBE_ANDROID_VR,
                YouTubeResolutionStrategy.INNERTUBE_IOS,
                YouTubeResolutionStrategy.INNERTUBE_VISIONOS,
                YouTubeResolutionStrategy.INNERTUBE_ANDROID_MUSIC,
                YouTubeResolutionStrategy.INNERTUBE_ANDROID,
                YouTubeResolutionStrategy.INNERTUBE_WEB_EMBEDDED,
                YouTubeResolutionStrategy.INNERTUBE_TVHTML5,
                YouTubeResolutionStrategy.INNERTUBE_TV_EMBED,
                YouTubeResolutionStrategy.INNERTUBE_MWEB,
                YouTubeResolutionStrategy.INNERTUBE_CREATOR,
                YouTubeResolutionStrategy.INNERTUBE_WEB -> {
                    if (attemptedInnerTube.compareAndSet(false, true)) {
                        val (innerTubeFallback, playabilityHint, winStrategy) = resolveYouTubeViaInnerTube(
                            videoId, excludeStrategy, excludeStrategies
                        )
                        if (innerTubeFallback != null && winStrategy != null && !isStreamUrlFailed(innerTubeFallback.url)) {
                            val primaryMatched = if (PlayerClientMatcher.isGoogleVideoUrl(innerTubeFallback.url)) {
                                PlayerClientMatcher.forStreamUrl(innerTubeFallback.url)
                            } else null
                            val primaryOrigin = primaryMatched?.origin ?: innerTubeFallback.origin
                            val primaryReferer = primaryMatched?.referer ?: primaryOrigin?.let { "$it/" }
                            val primaryUa = primaryMatched?.userAgent ?: innerTubeFallback.userAgent
                            StreamHeadersRegistry.registerHeaders(
                                url = innerTubeFallback.url,
                                userAgent = primaryUa,
                                referer = primaryReferer,
                                origin = primaryOrigin,
                                cookie = null
                            )
                            val validBackups = innerTubeFallback.backupUrls.filter { !isStreamUrlFailed(it) && it != innerTubeFallback.url }
                            validBackups.forEach { bUrl ->
                                val bMatched = if (PlayerClientMatcher.isGoogleVideoUrl(bUrl)) PlayerClientMatcher.forStreamUrl(bUrl) else null
                                val bOrigin = bMatched?.origin ?: innerTubeFallback.origin
                                val bReferer = bMatched?.referer ?: bOrigin?.let { "$it/" }
                                StreamHeadersRegistry.registerHeaders(
                                    url = bUrl,
                                    userAgent = bMatched?.userAgent ?: innerTubeFallback.userAgent,
                                    referer = bReferer,
                                    origin = bOrigin,
                                    cookie = null
                                )
                            }
                            if (validBackups.isNotEmpty()) BackupStreamRegistry.registerBackupStreams(innerTubeFallback.url, validBackups)
                            selfHealingEngine.recordSuccess(
                                winStrategy,
                                System.currentTimeMillis() - startedAt,
                                videoId,
                                clientName = innerTubeFallback.clientName ?: primaryMatched?.clientName
                            )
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
                            if (!ytCookies.isNullOrBlank()) put("Cookie", ytCookies)
                        }
                        val probed = probePlayableStream(webViewExtracted.streamUrl, webViewExtracted.userAgent, extraHeaders)
                        if (probed != null && !isStreamUrlFailed(probed.finalUrl)) {
                            StreamHeadersRegistry.registerHeaders(probed.finalUrl, webViewExtracted.userAgent, "https://m.youtube.com/", "https://m.youtube.com", ytCookies)
                            if (probed.finalUrl != webViewExtracted.streamUrl) {
                                StreamHeadersRegistry.registerHeaders(webViewExtracted.streamUrl, webViewExtracted.userAgent, "https://m.youtube.com/", "https://m.youtube.com", ytCookies)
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
                YouTubeResolutionStrategy.MIRROR_PIPED, YouTubeResolutionStrategy.MIRROR_INVIDIOUS -> {
                    if (attemptedMirrors.compareAndSet(false, true)) {
                        val mirrorFallback = resolveYouTubeViaMirrors(videoId)
                        if (mirrorFallback != null && !isStreamUrlFailed(mirrorFallback.url)) {
                            StreamHeadersRegistry.registerHeaders(url = mirrorFallback.url, userAgent = mirrorFallback.userAgent)
                            if (mirrorFallback.backupUrls.isNotEmpty()) {
                                BackupStreamRegistry.registerBackupStreams(mirrorFallback.url, mirrorFallback.backupUrls)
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
                        } else selfHealingEngine.recordFailure(phase, FailureDiagnosis.UNAVAILABLE)
                    }
                }
                YouTubeResolutionStrategy.CROSS_PLATFORM_MATCH -> {
                    val crossPlatformMatch = resolveCrossPlatformAudioMatch(baseTrack)
                    if (crossPlatformMatch != null && !isStreamUrlFailed(crossPlatformMatch.uriString)) {
                        selfHealingEngine.recordSuccess(phase, System.currentTimeMillis() - startedAt, videoId)
                        return Result.success(crossPlatformMatch.copy(canonicalUri = stableId))
                    } else selfHealingEngine.recordFailure(phase, FailureDiagnosis.UNAVAILABLE)
                }
            }
        }

        val isBotGateHint = lastHint?.let { h ->
            listOf("bot", "sign in", "confirm you", "login").any { h.contains(it, ignoreCase = true) }
        } == true

        return Result.failure(
            when {
                isBotGateHint -> IllegalStateException("YouTube temporarily requested verification on this network and no alternate audio mirror matched. Try another search result or platform.")
                !lastHint.isNullOrBlank() -> IllegalStateException(lastHint)
                else -> lastError ?: IllegalStateException("YouTube stream could not be recovered automatically right now. Try another track.")
            }
        )
    }

    private suspend fun resolveCrossPlatformAudioMatch(baseTrack: TrackEntity): TrackEntity? = coroutineScope {
        val queriesToTry = buildCleanSearchCandidates(baseTrack.title, baseTrack.artist)
            .map { (a, t) -> listOf(a, t).filter { it.isNotBlank() }.joinToString(" ").trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(2)
            .toMutableList()
        if (queriesToTry.isEmpty()) {
            cleanRawTrackTitle(baseTrack.title).trim().takeIf { it.isNotBlank() }?.let(queriesToTry::add)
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

            val ranked = bundles.flatMap { it.tracks }
                .filter { it.uriString != baseTrack.uriString && it.stableId != baseTrack.stableId && !isStreamUrlFailed(it.uriString) }
                .mapNotNull { cand -> val score = scoreCrossPlatformMatch(baseTrack, cand); if (score > 0.0) cand to score else null }
                .sortedByDescending { it.second }
                .take(8)

            var chosenMatch: TrackEntity? = null
            val verifiedBackups = mutableListOf<String>()
            for ((candidate, _) in ranked) {
                var resolvedHls = false
                val playableUri = when {
                    candidate.uriString.startsWith("enbees://soundcloud/") -> {
                        val scRes = resolveSoundCloudStreamUrl(candidate.uriString.removePrefix("enbees://soundcloud/"))
                        if (scRes != null) { resolvedHls = scRes.isHls; scRes.url } else null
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
                if (probed.finalUrl != playableUri) registerHeadersForDirectUrl(playableUri, PLAYBACK_HTTP_USER_AGENT)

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
                BackupStreamRegistry.registerBackupStreams(chosenMatch.uriString, verifiedBackups.distinct())
            }
            return chosenMatch
        }

        for (query in queriesToTry) searchAndPickBestMatch(query)?.let { return@coroutineScope it }
        val enriched = withTimeoutOrNull(2500L) { enrichOnlineTrackMetadata(baseTrack) }
        if (enriched != null) {
            val enrichedQuery = listOfNotNull(enriched.officialArtist, enriched.officialTitle)
                .filter { it.isNotBlank() }.joinToString(" ").trim()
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
        for (tag in rejectTags) if (!refLower.contains(tag) && candLower.contains(tag)) return -1.0
        val isCoverMismatch = !refLower.contains("cover") && candLower.contains("cover")

        val candCleanTitle = cleanRawTrackTitle(candidate.title).ifBlank { candidate.title }
        val candTitleTokens = tokenizeForMatch(candCleanTitle)
        if (candTitleTokens.isEmpty()) return -1.0

        val parsedRef = buildCleanSearchCandidates(reference.title, reference.artist).firstOrNull()
        val refTitleCandidates = listOfNotNull(
            cleanRawTrackTitle(reference.title).ifBlank { reference.title }.takeIf { it.isNotBlank() },
            parsedRef?.second?.takeIf { it.isNotBlank() }
        ).distinct()
        if (refTitleCandidates.isEmpty()) return -1.0

        val titleOverlap = refTitleCandidates.maxOf { v ->
            val t = tokenizeForMatch(v)
            if (t.isEmpty()) 0.0 else tokenOverlapScore(t, candTitleTokens)
        }
        if (titleOverlap < 0.55) return -1.0

        val refArtistCandidates = listOfNotNull(
            cleanRawArtist(reference.artist).takeIf { it.isNotBlank() },
            parsedRef?.first?.takeIf { it.isNotBlank() }
        ).distinct()
        val candCombined = tokenizeForMatch("${candidate.artist} ${candidate.title}")
        val artistOverlap = if (refArtistCandidates.isNotEmpty()) {
            refArtistCandidates.maxOf { v ->
                val t = tokenizeForMatch(v)
                if (t.isEmpty()) 0.5 else tokenOverlapScore(t, candCombined)
            }
        } else 0.5
        if (refArtistCandidates.isNotEmpty() && artistOverlap < 0.34) return -1.0

        if (reference.durationMs > 0L && candidate.durationMs > 0L) {
            if (reference.durationMs < 480_000L && candidate.durationMs > 720_000L) return -1.0
            if (abs(reference.durationMs - candidate.durationMs) / 1000.0 > 90.0) return -1.0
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
        return (titleOverlap * 2.2) + (artistOverlap * 1.4) + durationBonus + qualityBonus + (if (isCoverMismatch) -0.45 else 0.0)
    }

    private data class ResolvedStreamInfo(
        val url: String,
        val userAgent: String,
        val formatLabel: String,
        val mimeType: String,
        val bitrateKbps: Int,
        val sampleRateHz: Int,
        val requiresWebHeaders: Boolean = false,
        val origin: String? = null,
        val clientName: String? = null,
        val backupUrls: List<String> = emptyList()
    )

    private suspend fun resolveYouTubeViaInnerTube(
        videoId: String,
        excludeStrategy: YouTubeResolutionStrategy? = null,
        excludeStrategies: Set<YouTubeResolutionStrategy> = emptySet()
    ): Triple<ResolvedStreamInfo?, String?, YouTubeResolutionStrategy?> {
        val visitorData = getOrFetchYouTubeVisitorData()
        val now = System.currentTimeMillis()
        val watchMetaLazy = lazy {
            if (cachedPlayerSts == null || now - cachedPlayerMetaAtMs > 20 * 60_000L) fetchWatchPagePlayerMeta(videoId, null)
            else WatchPagePlayerMeta(cachedPlayerSts, cachedPlayerJsUrl, null)
        }
        val desktopUa = PlayerClientMatcher.WEB.userAgent
        val visionOsProfile = PlayerClientMatcher.VISIONOS
        var lastReason: String? = null

        val profileByStrategy = mapOf(
            YouTubeResolutionStrategy.INNERTUBE_ANDROID_VR to InnerTubePlayerProfile(
                clientName = PlayerClientMatcher.ANDROID_VR.clientName,
                clientVersion = PlayerClientMatcher.ANDROID_VR.clientVersion,
                clientIdHeader = "28",
                userAgent = PlayerClientMatcher.ANDROID_VR.userAgent,
                osName = "Android",
                osVersion = "12L",
                isWebClient = false,
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                origin = null,
                deviceMake = "Oculus",
                deviceModel = "Quest 3",
                androidSdkVersion = 32
            ),
            YouTubeResolutionStrategy.INNERTUBE_IOS to InnerTubePlayerProfile(
                clientName = PlayerClientMatcher.IOS.clientName,
                clientVersion = PlayerClientMatcher.IOS.clientVersion,
                clientIdHeader = "5",
                userAgent = PlayerClientMatcher.IOS.userAgent,
                osName = "iOS",
                osVersion = "18.5",
                isWebClient = false,
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                origin = null,
                deviceMake = "Apple",
                deviceModel = "iPhone16,2"
            ),
            YouTubeResolutionStrategy.INNERTUBE_VISIONOS to InnerTubePlayerProfile(
                clientName = visionOsProfile.clientName,
                clientVersion = visionOsProfile.clientVersion,
                clientIdHeader = "101",
                userAgent = visionOsProfile.userAgent,
                osName = "visionOS",
                osVersion = "2.0",
                isWebClient = false,
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                origin = null,
                deviceMake = "Apple",
                deviceModel = "RealityDevice14,1"
            ),
            YouTubeResolutionStrategy.INNERTUBE_ANDROID_MUSIC to InnerTubePlayerProfile(
                clientName = PlayerClientMatcher.ANDROID_MUSIC.clientName,
                clientVersion = PlayerClientMatcher.ANDROID_MUSIC.clientVersion,
                clientIdHeader = "21",
                userAgent = PlayerClientMatcher.ANDROID_MUSIC.userAgent,
                osName = "Android",
                osVersion = "15",
                isWebClient = false,
                endpointUrl = "https://music.youtube.com/youtubei/v1/player?prettyPrint=false",
                origin = null,
                deviceMake = "Google",
                deviceModel = "Pixel 9",
                androidSdkVersion = 35
            ),
            YouTubeResolutionStrategy.INNERTUBE_ANDROID to InnerTubePlayerProfile(
                clientName = PlayerClientMatcher.ANDROID.clientName,
                clientVersion = PlayerClientMatcher.ANDROID.clientVersion,
                clientIdHeader = "3",
                userAgent = PlayerClientMatcher.ANDROID.userAgent,
                osName = "Android",
                osVersion = "15",
                isWebClient = false,
                endpointUrl = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false",
                origin = null,
                deviceMake = "Google",
                deviceModel = "Pixel 9",
                androidSdkVersion = 35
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
                origin = "https://www.youtube.com",
                embedUrl = "https://www.youtube.com/"
            ),
            YouTubeResolutionStrategy.INNERTUBE_TVHTML5 to InnerTubePlayerProfile(
                clientName = PlayerClientMatcher.TVHTML5.clientName,
                clientVersion = PlayerClientMatcher.TVHTML5.clientVersion,
                clientIdHeader = "7",
                userAgent = PlayerClientMatcher.TVHTML5.userAgent,
                osName = "Tizen",
                osVersion = "7.0",
                isWebClient = true,
                endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
                origin = PlayerClientMatcher.TVHTML5.origin
            ),
            YouTubeResolutionStrategy.INNERTUBE_TV_EMBED to InnerTubePlayerProfile(
                clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                clientVersion = "2.0",
                clientIdHeader = "85",
                userAgent = PlayerClientMatcher.TVHTML5.userAgent,
                osName = "Tizen",
                osVersion = "7.0",
                isWebClient = true,
                endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
                origin = "https://www.youtube.com",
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
                endpointUrl = "https://m.youtube.com/youtubei/v1/player?prettyPrint=false",
                origin = "https://m.youtube.com"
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
                origin = null,
                deviceMake = "Google",
                deviceModel = "Pixel 8",
                androidSdkVersion = 34
            ),
            YouTubeResolutionStrategy.INNERTUBE_WEB to InnerTubePlayerProfile(
                clientName = PlayerClientMatcher.WEB_REMIX.clientName,
                clientVersion = PlayerClientMatcher.WEB_REMIX.clientVersion,
                clientIdHeader = "67",
                userAgent = PlayerClientMatcher.WEB_REMIX.userAgent,
                osName = "Windows",
                osVersion = "10.0",
                isWebClient = true,
                endpointUrl = "https://music.youtube.com/youtubei/v1/player?prettyPrint=false",
                origin = PlayerClientMatcher.WEB_REMIX.origin
            )
        )

        val excludedClientNames = selfHealingEngine.getExcludedClients(videoId)
        val orderedStrategies = selfHealingEngine.rankedInnerTubeClientNames(
            excludeStrategy = excludeStrategy,
            excludeStrategies = excludeStrategies,
            excludedClientNames = excludedClientNames
        )
        val cipherOpsLazy = lazy { getOrLoadCipherOps(watchMetaLazy.value.playerJsUrl) }

        suspend fun attemptStrategy(strategy: YouTubeResolutionStrategy): Triple<ResolvedStreamInfo, String?, YouTubeResolutionStrategy>? {
            val profile = profileByStrategy[strategy] ?: return null
            var localReason: String? = null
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
                    if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
                }
                val contextJson = JSONObject().apply {
                    put("client", clientJson)
                    if (profile.embedUrl != null) put("thirdParty", JSONObject().apply { put("embedUrl", profile.embedUrl) })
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
                    if (!visitorData.isNullOrBlank()) put("X-Goog-Visitor-Id", visitorData)
                    if (profile.origin != null) {
                        put("Origin", profile.origin)
                        put("Referer", "${profile.origin}/")
                        put("X-Origin", profile.origin)
                    }
                }
                val resp = httpPostJson(profile.endpointUrl, payload.toString(), headers) ?: return@runCatching emptyList()
                val playerJson = JSONObject(resp)
                extractPlayabilityReason(playerJson)?.let { localReason = it; lastReason = it }
                extractAllDirectStreamInfos(
                    playerJson = playerJson,
                    userAgent = profile.userAgent,
                    requiresWebHeaders = profile.origin != null,
                    origin = profile.origin,
                    clientName = profile.clientName
                ) { cipherOpsLazy.value }
            }.getOrDefault(emptyList())

            val verifiedList = mutableListOf<ResolvedStreamInfo>()
            for (cand in candidates.take(3)) {
                if (isStreamUrlFailed(cand.url)) continue
                val verified = verifyPlayableStream(cand, null)
                if (verified != null) {
                    verifiedList.add(verified)
                    if (verifiedList.size >= 2) break
                } else {
                    markStreamUrlFailed(cand.url)
                    PlayerClientMatcher.extractClientNameParam(cand.url)?.let { failedC ->
                        selfHealingEngine.excludeClientTemporarily(videoId, failedC)
                    }
                }
            }
            return if (verifiedList.isNotEmpty()) {
                val primary = verifiedList.first()
                Triple(primary.copy(backupUrls = verifiedList.drop(1).map { it.url }.distinct()), null, strategy)
            } else {
                val diag = if (candidates.isNotEmpty()) FailureDiagnosis.FORBIDDEN_403 else selfHealingEngine.diagnoseError(message = localReason)
                selfHealingEngine.recordFailure(strategy, diag)
                selfHealingEngine.excludeClientTemporarily(videoId, profile.clientName)
                null
            }
        }

        // Fast-path race: try top 3 healthy InnerTube clients concurrently so the fastest unthrottled stream wins!
        val primaryWave = orderedStrategies.take(3)
        if (primaryWave.isNotEmpty()) {
            val fastWinner = raceFirstNonNull(
                timeoutMs = 3_600L,
                producers = primaryWave.map { strategy -> suspend { attemptStrategy(strategy) } }
            )
            if (fastWinner != null) {
                return Triple(fastWinner.first, null, fastWinner.third)
            }
        }

        val innerTubeDeadlineMs = System.currentTimeMillis() + 4_500L
        for (strategy in orderedStrategies.drop(3)) {
            if (System.currentTimeMillis() >= innerTubeDeadlineMs) break
            attemptStrategy(strategy)?.let { return Triple(it.first, null, it.third) }
        }

        val embeddedPlayerJson = runCatching { watchMetaLazy.value.initialPlayerResponse }.getOrNull()
        if (embeddedPlayerJson != null) {
            val directInfos = runCatching {
                extractAllDirectStreamInfos(
                    playerJson = embeddedPlayerJson,
                    userAgent = desktopUa,
                    requiresWebHeaders = true,
                    origin = "https://www.youtube.com",
                    clientName = "WEB"
                ) { cipherOpsLazy.value }
            }.getOrDefault(emptyList())
            val verifiedList = mutableListOf<ResolvedStreamInfo>()
            for (cand in directInfos.take(3)) {
                if (isStreamUrlFailed(cand.url)) continue
                val verified = verifyPlayableStream(cand, null)
                if (verified != null) verifiedList.add(verified) else markStreamUrlFailed(cand.url)
            }
            if (verifiedList.isNotEmpty()) {
                val primary = verifiedList.first()
                return Triple(primary.copy(backupUrls = verifiedList.drop(1).map { it.url }.distinct()), null, YouTubeResolutionStrategy.INNERTUBE_WEB)
            }
        }
        return Triple(null, lastReason, null)
    }

    private fun extractPlayabilityReason(playerJson: JSONObject): String? {
        val statusObj = playerJson.optJSONObject("playabilityStatus") ?: return null
        val status = statusObj.optString("status").trim()
        if (status.equals("OK", ignoreCase = true)) return null
        val reason = statusObj.optString("reason").trim().ifBlank {
            statusObj.optJSONObject("errorScreen")?.optJSONObject("playerErrorMessageRenderer")
                ?.optJSONObject("reason")?.let { extractInnerTubeText(it) }.orEmpty()
        }
        return reason.ifBlank { status.takeIf { it.isNotBlank() } }
    }

    private fun verifyPlayableStream(info: ResolvedStreamInfo, activeCookies: String?): ResolvedStreamInfo? {
        if (isStreamUrlFailed(info.url)) return null
        val expectHls = info.mimeType.equals("application/x-mpegURL", ignoreCase = true) ||
            info.url.contains(".m3u8", ignoreCase = true)
        if (PlayerClientMatcher.isGoogleVideoUrl(info.url)) {
            val matched = PlayerClientMatcher.forStreamUrl(info.url)
            val probed = probePlayableStream(
                url = info.url,
                userAgent = matched.userAgent,
                extraHeaders = matched.mediaHeaders(),
                expectHls = expectHls
            ) ?: return null
            val finalMatched = PlayerClientMatcher.forStreamUrl(probed.finalUrl)
            return info.copy(
                url = probed.finalUrl,
                userAgent = finalMatched.userAgent,
                mimeType = if (probed.isHls) "application/x-mpegURL" else info.mimeType,
                requiresWebHeaders = !finalMatched.isNative,
                origin = finalMatched.origin,
                clientName = info.clientName ?: finalMatched.clientName
            )
        }
        val effectiveOrigin = info.origin ?: if (info.requiresWebHeaders) "https://www.youtube.com" else null
        val headers = buildMap {
            put("User-Agent", info.userAgent)
            if (effectiveOrigin != null) {
                put("Referer", "$effectiveOrigin/")
                put("Origin", effectiveOrigin)
                if (!activeCookies.isNullOrBlank()) put("Cookie", activeCookies)
            }
        }
        val probed = probePlayableStream(info.url, info.userAgent, headers, expectHls = expectHls) ?: return null
        return info.copy(url = probed.finalUrl, mimeType = if (probed.isHls) "application/x-mpegURL" else info.mimeType)
    }

    private suspend fun resolveYouTubeViaMirrors(videoId: String): ResolvedStreamInfo? {
        val producers = buildList<suspend () -> ResolvedStreamInfo?> {
            buildOrderedBaseUrls(preferredPipedBase, pipedInstances).forEach { base ->
                add {
                    val info = resolveYouTubeFromPipedMirror(base, videoId)
                    if (info != null && !isStreamUrlFailed(info.url)) {
                        val isHls = info.mimeType.equals("application/x-mpegURL", ignoreCase = true) || info.url.contains(".m3u8", ignoreCase = true)
                        val probed = probePlayableStream(info.url, info.userAgent, expectHls = isHls)
                        if (probed != null) {
                            preferredPipedBase = base
                            info.copy(url = probed.finalUrl, mimeType = if (probed.isHls) "application/x-mpegURL" else info.mimeType)
                        } else { markStreamUrlFailed(info.url); null }
                    } else null
                }
            }
            buildOrderedBaseUrls(preferredInvidiousBase, invidiousInstances).forEach { base ->
                add {
                    val info = resolveYouTubeFromInvidiousMirror(base, videoId)
                    if (info != null && !isStreamUrlFailed(info.url)) {
                        val probed = probePlayableStream(info.url, info.userAgent)
                        if (probed != null) {
                            preferredInvidiousBase = base
                            info.copy(url = probed.finalUrl, mimeType = if (probed.isHls) "application/x-mpegURL" else info.mimeType)
                        } else { markStreamUrlFailed(info.url); null }
                    } else null
                }
                add {
                    val proxyUrl = "$base/latest_version?id=$videoId&itag=140&local=true"
                    if (!isStreamUrlFailed(proxyUrl)) {
                        val probed = probePlayableStream(proxyUrl, PLAYBACK_HTTP_USER_AGENT)
                        if (probed != null) {
                            preferredInvidiousBase = base
                            ResolvedStreamInfo(probed.finalUrl, PLAYBACK_HTTP_USER_AGENT, "AAC", if (probed.isHls) "application/x-mpegURL" else "audio/mp4", 128, 44100)
                        } else { markStreamUrlFailed(proxyUrl); null }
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
        origin: String? = null,
        clientName: String? = null,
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
                val score = rawBitrate + if (mime.contains("mp4") || mime.contains("m4a")) 50_000 else 0
                scored.add(
                    score to ResolvedStreamInfo(
                        url = resolvedUrl,
                        userAgent = userAgent,
                        formatLabel = if (isOpus) "OPUS" else "AAC",
                        mimeType = if (isOpus) "audio/webm" else "audio/mp4",
                        bitrateKbps = kbps,
                        sampleRateHz = f.optString("audioSampleRate").toIntOrNull() ?: 48000,
                        requiresWebHeaders = requiresWebHeaders,
                        origin = origin,
                        clientName = clientName
                    )
                )
            }
        }

        val sortedAdaptive = scored.sortedByDescending { it.first }.map { it.second }.toMutableList()
        val ordered = if (sortedAdaptive.size >= 2) {
            val first = sortedAdaptive.first()
            val altCodec = sortedAdaptive.firstOrNull { it.formatLabel != first.formatLabel }
            buildList {
                add(first)
                if (altCodec != null) add(altCodec)
                sortedAdaptive.filterTo(this) { it.url != first.url && it.url != altCodec?.url }
            }.toMutableList()
        } else sortedAdaptive.toMutableList()

        val formats = streamingData.optJSONArray("formats")
        if (formats != null) {
            for (i in 0 until formats.length()) {
                val f = formats.optJSONObject(i) ?: continue
                val resolvedUrl = extractPlayableFormatUrl(f, cipherOpsProvider) ?: continue
                if (!isDirectPlayableHttpUrl(resolvedUrl)) continue
                ordered.add(ResolvedStreamInfo(resolvedUrl, userAgent, "AAC", "audio/mp4", 96, 44100, requiresWebHeaders, origin, clientName))
                break
            }
        }
        val hlsManifest = streamingData.optString("hlsManifestUrl").trim()
        if (hlsManifest.startsWith("http", ignoreCase = true)) {
            ordered.add(ResolvedStreamInfo(hlsManifest, userAgent, "AAC", "application/x-mpegURL", 128, 44100, requiresWebHeaders, origin, clientName))
        }
        return ordered.distinctBy { it.url }
    }

    private fun extractPlayableFormatUrl(
        formatObj: JSONObject,
        cipherOpsProvider: () -> List<YouTubeAuthHelper.CipherOp>
    ): String? {
        val directUrl = formatObj.optString("url").trim()
        if (directUrl.startsWith("http", ignoreCase = true)) return directUrl
        val rawCipher = formatObj.optString("signatureCipher").trim().ifBlank { formatObj.optString("cipher").trim() }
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
        val json = JSONObject(httpGet("$base/streams/$videoId") ?: return@runCatching null)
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
                best = ResolvedStreamInfo(streamUrl, PLAYBACK_HTTP_USER_AGENT, if (isOpus) "OPUS" else "AAC", if (isOpus) "audio/webm" else "audio/mp4", kbps, 48000)
            }
        }
        if (best != null) return@runCatching best
        val hls = json.optString("hls").trim()
        if (hls.startsWith("http", ignoreCase = true)) {
            ResolvedStreamInfo(hls, PLAYBACK_HTTP_USER_AGENT, "AAC", "application/x-mpegURL", 128, 44100)
        } else null
    }.getOrNull()

    private fun resolveYouTubeFromInvidiousMirror(base: String, videoId: String): ResolvedStreamInfo? = runCatching {
        val body = httpGet("$base/api/v1/videos/$videoId?local=true", fast = true)
            ?: httpGet("$base/api/v1/videos/$videoId", fast = true) ?: return@runCatching null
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
                    best = ResolvedStreamInfo(streamUrl, PLAYBACK_HTTP_USER_AGENT, if (isOpus) "OPUS" else "AAC", if (isOpus) "audio/webm" else "audio/mp4", kbps, 48000)
                }
            }
        }
        if (best != null) return@runCatching best
        val formatStreams = json.optJSONArray("formatStreams")
        if (formatStreams != null) {
            for (i in 0 until formatStreams.length()) {
                val f = formatStreams.optJSONObject(i) ?: continue
                if (!f.optString("type").lowercase().contains("mp4")) continue
                val rawUrl = f.optString("url").trim()
                val streamUrl = if (rawUrl.startsWith("/")) "$base$rawUrl" else rawUrl
                if (isDirectPlayableHttpUrl(streamUrl)) {
                    return@runCatching ResolvedStreamInfo(streamUrl, PLAYBACK_HTTP_USER_AGENT, "AAC", "audio/mp4", 128, 44100)
                }
            }
        }
        val hlsUrl = json.optString("hlsUrl").trim().let { if (it.startsWith("/")) "$base$it" else it }
        if (hlsUrl.startsWith("http", ignoreCase = true)) {
            ResolvedStreamInfo(hlsUrl, PLAYBACK_HTTP_USER_AGENT, "AAC", "application/x-mpegURL", 128, 44100)
        } else null
    }.getOrNull()

    private suspend fun loadYouTubePlaylistTracks(playlistId: String): List<TrackEntity> {
        val newPipeTracks = withTimeoutOrNull(4200L) {
            loadYouTubeNewPipePlaylistTracks(playlistId, limit = 15).getOrNull()
        }
        if (!newPipeTracks.isNullOrEmpty()) return newPipeTracks

        val producers = pipedInstances.map { base ->
            suspend {
                runCatching {
                    val body = httpGet("$base/playlists/$playlistId", fast = true) ?: return@runCatching emptyList()
                    val arr = JSONObject(body).optJSONArray("relatedStreams") ?: return@runCatching emptyList()
                    buildList<TrackEntity> {
                        for (i in 0 until arr.length().coerceAtMost(12)) {
                            arr.optJSONObject(i)?.let { parsePipedStreamItem(it)?.let(::add) }
                        }
                    }
                }.getOrNull()?.takeIf { it.isNotEmpty() }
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
        val isGoogleVideo = PlayerClientMatcher.isGoogleVideoUrl(url)

        fun executeProbe(useRangeHeader: Boolean): Pair<Int, StreamProbeResult?> {
            return runCatching {
                SharedYouTubeHttpClient.executeWithRetry(maxRetries = 1) {
                    val reqBuilder = Request.Builder().url(url).header("User-Agent", userAgent)
                        .apply { if (useRangeHeader) header("Range", "bytes=0-1023") }.get()
                    extraHeaders.forEach { (k, v) ->
                        if (!k.equals("User-Agent", ignoreCase = true)) reqBuilder.header(k, v)
                    }
                    fastClient.newCall(reqBuilder.build()).execute().use { resp ->
                        val contentType = resp.header("Content-Type").orEmpty()
                        val bodyStream = resp.body?.byteStream() ?: return@executeWithRetry resp.code to null
                        val buffer = ByteArray(128)
                        var readTotal = 0
                        while (readTotal < buffer.size) {
                            val n = bodyStream.read(buffer, readTotal, buffer.size - readTotal)
                            if (n <= 0) break
                            readTotal += n
                        }
                        val eval = evaluateStreamResponse(resp.code, contentType, buffer, readTotal, expectHls)
                            ?: return@executeWithRetry resp.code to null
                        resp.code to StreamProbeResult(resp.request.url.toString(), contentType, eval)
                    }
                }
            }.getOrDefault(0 to null)
        }

        val preferRangeFirst = isGoogleVideo && !expectHls
        val (firstCode, firstResult) = executeProbe(useRangeHeader = preferRangeFirst)
        if (firstResult != null) return firstResult
        if (!preferRangeFirst && (firstCode == 416 || firstCode == 400)) {
            val (_, rangedResult) = executeProbe(useRangeHeader = true)
            if (rangedResult != null) return rangedResult
        } else if (preferRangeFirst && (firstCode == 416 || firstCode == 400)) {
            val (_, fullResult) = executeProbe(useRangeHeader = false)
            if (fullResult != null) return fullResult
        }
        return null
    }

    private fun httpGetWithHeaders(url: String, headers: Map<String, String>): String? {
        val reqBuilder = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        val req = reqBuilder.build()
        return runCatching {
            SharedYouTubeHttpClient.executeWithRetry(maxRetries = 2) {
                fastClient.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null }
            }
        }.getOrNull()
    }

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
        filePath = artworkUrl.takeUnless { it.contains("waveform", ignoreCase = true) }.orEmpty(),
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
            for (list in lists) if (idx < list.size) result.add(list[idx])
        }
        return result
    }

    internal fun parseInnerTubeDurationMs(raw: String): Long {
        val text = raw.trim()
        if (text.isBlank()) return 0L
        val normalized = if (':' !in text && '.' in text) text.replace('.', ':') else text
        val parts = normalized.split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            2 -> ((parts[0] * 60L) + parts[1]) * 1000L
            3 -> ((parts[0] * 3600L) + (parts[1] * 60L) + parts[2]) * 1000L
            else -> parseDurationMs(raw)
        }.coerceAtLeast(0L)
    }

    private fun parseDurationMs(raw: Any?): Long {
        val text = raw?.toString()?.trim().orEmpty()
        if (text.isBlank() || text.equals("null", ignoreCase = true)) return 0L
        text.toDoubleOrNull()?.let { return (it.coerceAtLeast(0.0) * 1000.0).toLong() }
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
                        if (value != null) winner.complete(value)
                        else if (remaining.decrementAndGet() == 0) winner.complete(null)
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
            SharedYouTubeHttpClient.executeWithRetry(maxRetries = 2) {
                httpClient.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null }
            }
        }.getOrNull()
    }

    private fun httpPostJson(
        url: String,
        jsonBody: String,
        headers: Map<String, String> = emptyMap(),
        fast: Boolean = true
    ): String? {
        val reqBuilder = Request.Builder().url(url).post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        val req = reqBuilder.build()
        val httpClient = if (fast) fastClient else client
        return runCatching {
            SharedYouTubeHttpClient.executeWithRetry(maxRetries = 2) {
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        resp.body?.string()
                    } else {
                        lastHttpDiagnostic = "HTTP ${resp.code} ${url.substringAfter("://").substringBefore("/")}"
                        Log.w(TAG, "POST $url failed: HTTP ${resp.code}")
                        null
                    }
                }
            }
        }.onFailure { t ->
            lastHttpDiagnostic = "${t.javaClass.simpleName}: ${t.message?.take(60)}"
            Log.w(TAG, "POST $url exception: ${t.message}")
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
        @Volatile
        private var instance: OnlineStreamRepository? = null

        /**
         * One shared instance for ViewModel and PlaybackService: stream
         * URL cache, in-flight resolves and the failed-URL registry must
         * agree, otherwise healing in the service cannot stop the UI
         * from handing back the same dead URL from its own cache.
         */
        fun getInstance(context: Context): OnlineStreamRepository =
            instance ?: synchronized(this) {
                instance ?: OnlineStreamRepository(context.applicationContext)
                    .also { instance = it }
            }

        private const val TAG = "OnlineStreamRepository"
        private const val NEWPIPE_DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; rv:128.0) Gecko/20100101 Firefox/128.0"

        private val newPipeInitialized = AtomicBoolean(false)
        private val newPipeInitLock = Any()

        fun defaultYouTubeHttpClient(): OkHttpClient = SharedYouTubeHttpClient.instance

        fun toYouTubeWatchUrl(videoUrlOrId: String): String? {
            val raw = videoUrlOrId.trim()
            if (raw.isBlank()) return null
            if (raw.startsWith("enbees://youtube/", ignoreCase = true)) {
                val id = raw.removePrefix("enbees://youtube/").trim()
                return if (id.isNotBlank()) "https://www.youtube.com/watch?v=$id" else null
            }
            if (raw.startsWith("http", ignoreCase = true)) {
                return extractVideoIdFromUrl(raw)?.let { "https://www.youtube.com/watch?v=$it" } ?: raw
            }
            return "https://www.youtube.com/watch?v=$raw"
        }

        fun extractVideoIdFromUrl(url: String): String? {
            val trimmed = url.trim()
            if (trimmed.isBlank()) return null
            if (trimmed.startsWith("enbees://youtube/", ignoreCase = true)) {
                return trimmed.removePrefix("enbees://youtube/").trim().takeIf { it.isNotBlank() }
            }
            return Regex("""[?&]v=([A-Za-z0-9_-]{6,})""").find(trimmed)?.groupValues?.getOrNull(1)
                ?: Regex("""youtu\.be/([A-Za-z0-9_-]{6,})""").find(trimmed)?.groupValues?.getOrNull(1)
                ?: Regex("""/(?:shorts|embed|live)/([A-Za-z0-9_-]{6,})""").find(trimmed)?.groupValues?.getOrNull(1)
        }

        fun selectRankedAudioStreams(audioStreams: List<AudioStream>): List<AudioStream> {
            val progressive = audioStreams.filter { stream ->
                val url = stream.content?.trim().orEmpty()
                (stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP || stream.isUrl) &&
                    url.startsWith("http", ignoreCase = true) && !url.contains(".m3u8", ignoreCase = true)
            }.sortedWith(compareByDescending<AudioStream> { streamBitrateKbps(it) }.thenByDescending { streamCodecCompatibilityPriority(it.format) })

            val hls = audioStreams.filter { stream ->
                val url = stream.content?.trim().orEmpty()
                (stream.deliveryMethod == DeliveryMethod.HLS || url.contains(".m3u8", ignoreCase = true)) &&
                    url.startsWith("http", ignoreCase = true)
            }.sortedWith(compareByDescending<AudioStream> { streamBitrateKbps(it) }.thenByDescending { streamCodecCompatibilityPriority(it.format) })

            val allSorted = progressive + hls
            if (allSorted.isEmpty()) return emptyList()
            val primary = allSorted.first()
            val isPrimaryM4a = primary.format == MediaFormat.M4A || primary.format == MediaFormat.MPEG_4
            val alternativeCodecStream = allSorted.firstOrNull { candidate ->
                if (candidate.content == primary.content) return@firstOrNull false
                val isCandM4a = candidate.format == MediaFormat.M4A || candidate.format == MediaFormat.MPEG_4
                val isCandOpus = candidate.format == MediaFormat.WEBMA_OPUS || candidate.format == MediaFormat.OPUS || candidate.format == MediaFormat.WEBMA
                if (isPrimaryM4a) isCandOpus else isCandM4a
            }
            val remaining = allSorted.filter { it.content != primary.content && it.content != alternativeCodecStream?.content }
            return buildList {
                add(primary)
                if (alternativeCodecStream != null) add(alternativeCodecStream)
                addAll(remaining)
            }
        }

        fun selectHighestBitrateAudioStream(audioStreams: List<AudioStream>): AudioStream? =
            selectRankedAudioStreams(audioStreams).firstOrNull()

        private fun streamBitrateKbps(stream: AudioStream): Int {
            val best = maxOf(stream.averageBitrate, stream.bitrate)
            return if (best > 1_000) best / 1_000 else best
        }

        private fun streamCodecCompatibilityPriority(format: MediaFormat?): Int = when (format) {
            MediaFormat.M4A, MediaFormat.MPEG_4 -> 3
            MediaFormat.WEBMA_OPUS, MediaFormat.OPUS, MediaFormat.WEBMA -> 2
            MediaFormat.MP3 -> 1
            else -> 0
        }

        fun inferUserAgentForExtractedStream(streamUrl: String): String {
            return when (Regex("""[?&]c=([^&]+)""", RegexOption.IGNORE_CASE).find(streamUrl)?.groupValues?.getOrNull(1)?.uppercase()) {
                "ANDROID" -> "com.google.android.youtube/19.09.37 (Linux; U; Android 11) gzip"
                "ANDROID_VR" -> "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
                "ANDROID_MUSIC" -> "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 14) gzip"
                "ANDROID_CREATOR" -> "com.google.android.apps.youtube.creator/24.47.100 (Linux; U; Android 14; en_US; Pixel 8) gzip"
                "IOS" -> "com.google.ios.youtube/19.29.1 (iPhone16,2; U; CPU iOS 17_5_1 like Mac OS X;)"
                "TVHTML5", "TVHTML5_SIMPLY_EMBEDDED_PLAYER" -> "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
                "WEB", "MWEB", "WEB_REMIX", "WEB_EMBEDDED_PLAYER" -> NEWPIPE_DESKTOP_USER_AGENT
                else -> PLAYBACK_HTTP_USER_AGENT
            }
        }

        fun toFriendlyErrorMessage(error: Throwable, isSearch: Boolean): String = when (error) {
            is AgeRestrictedContentException -> "Video YouTube dibatasi usia dan tidak dapat diputar."
            is GeographicRestrictionException -> "Lagu YouTube ini dibatasi di wilayah Anda."
            is PrivateContentException -> "Konten YouTube bersifat pribadi atau telah dihapus."
            is PaidContentException -> "Konten YouTube ini memerlukan akses berbayar."
            is ContentNotAvailableException -> {
                val msg = error.message.orEmpty()
                if (listOf("bot", "sign in", "login", "confirm").any { msg.contains(it, ignoreCase = true) }) {
                    "YouTube temporarily requested verification. Switching to alternate stream recovery..."
                } else "YouTube video is unavailable or removed."
            }
            is ReCaptchaException -> "YouTube membatasi permintaan sementara (CAPTCHA). Coba lagi sebentar atau pilih sumber lain."
            is UnknownHostException, is SocketTimeoutException, is IOException ->
                if (isSearch) "Koneksi jaringan bermasalah saat mencari lagu online. Periksa internet Anda."
                else "Gagal memuat audio karena koneksi jaringan bermasalah. Coba lagi."
            is ExtractionException ->
                if (isSearch) "Gagal membaca daftar lagu dari YouTube. Coba ulangi pencarian."
                else "Gagal mengekstrak stream audio YouTube untuk lagu ini. Coba pilih hasil lain."
            else ->
                if (isSearch) "Pencarian YouTube sedang terganggu. Coba lagi atau gunakan hasil platform lain."
                else "Audio tidak dapat dimuat saat ini. Silakan pilih lagu lain."
        }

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
                b.bitrateKbps.compareTo(a.bitrateKbps).takeIf { it != 0 }?.let { return@Comparator it }
                b.sampleRateHz.compareTo(a.sampleRateHz).takeIf { it != 0 }?.let { return@Comparator it }
                b.bitDepth.compareTo(a.bitDepth).takeIf { it != 0 }?.let { return@Comparator it }
            }
            b.uriString.startsWith("http", true).compareTo(a.uriString.startsWith("http", true)).takeIf { it != 0 }?.let { return@Comparator it }
            b.filePath.startsWith("http", true).compareTo(a.filePath.startsWith("http", true)).takeIf { it != 0 }?.let { return@Comparator it }
            a.title.lowercase().compareTo(b.title.lowercase())
        }

        fun sortByHighestAudioQuality(tracks: List<TrackEntity>): List<TrackEntity> =
            tracks.sortedWith(AUDIO_QUALITY_COMPARATOR)

        private val SEARCH_VARIANT_TAGS = listOf(
            "remix", "dj", "jedag jedug", "slowed", "reverb", "speed up", "sped up",
            "nightcore", "8d", "cover", "karaoke", "instrumental", "mashup", "bootleg",
            "koplo", "breakbeat", "lofi", "lo-fi", "chipmunk", "1 hour", "full album",
            "nonstop", "reaction"
        )

        private val NON_ORIGINAL_KEYWORDS = listOf(
            "remix", "dj", "jedag jedug", "slowed", "reverb", "speed up", "sped up",
            "nightcore", "8d", "cover", "karaoke", "instrumental", "mashup", "bootleg",
            "koplo", "breakbeat", "chipmunk"
        )

        private val OFFICIAL_ORIGINAL_KEYWORDS = listOf(
            "official audio", "official video", "official music video",
            "official mv", "official lyric video", "official visualizer"
        )

        private val LYRIC_ORIGINAL_KEYWORDS = listOf("lyrics", "lyric", "lirik")

        private fun containsKeywordToken(textLower: String, keywordLower: String): Boolean {
            if (textLower.isBlank() || keywordLower.isBlank()) return false
            return Regex("""(?<!\p{L}|\p{N})${Regex.escape(keywordLower)}(?!\p{L}|\p{N})""")
                .containsMatchIn(textLower)
        }

        fun isNonOriginalVariant(track: TrackEntity, query: String): Boolean =
            computeOriginalityScore(track, query) < 0

        fun computeOriginalityScore(track: TrackEntity, query: String): Int {
            val lowerText = "${track.title} ${track.artist} ${track.album}".lowercase()
            val queryLower = query.trim().lowercase()
            val queryWantsLongMix = listOf("album", "mix", "full", "nonstop", "concert", "live")
                .any { containsKeywordToken(queryLower, it) }

            val unmatchedNonOriginalCount = NON_ORIGINAL_KEYWORDS.count { kw ->
                containsKeywordToken(lowerText, kw) && !containsKeywordToken(queryLower, kw)
            }
            val hasLongMixTag = listOf("1 hour", "full album", "nonstop", "megamix")
                .any { lowerText.contains(it) && !queryLower.contains(it) }
            val isLongMixMismatch = (!queryWantsLongMix && track.durationMs > 900_000L) || hasLongMixTag

            val hasSpamSignal = listOf(".com", ".net", ".xyz", "www.", "http://", "https://")
                .any { lowerText.contains(it) }
            if (hasSpamSignal) return -60

            if (unmatchedNonOriginalCount > 0 || isLongMixMismatch) {
                val basePenalty = unmatchedNonOriginalCount.coerceAtLeast(1) * 20
                val mixPenalty = if (isLongMixMismatch) 15 else 0
                return -(basePenalty + mixPenalty)
            }

            val hasOfficialTag = OFFICIAL_ORIGINAL_KEYWORDS.any { lowerText.contains(it) }
            val hasLyricsTag = LYRIC_ORIGINAL_KEYWORDS.any { containsKeywordToken(lowerText, it) }

            val cleanArtist = cleanRawArtist(track.artist).lowercase()
            val artistLower = track.artist.lowercase()
            val queryTokens = queryLower.replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
                .split(Regex("""\s+""")).filter { it.length >= 2 }
            val artistTokens = tokenizeForMatch(cleanArtist)
            val isVerifiedArtistChannel = cleanArtist.isNotBlank() &&
                cleanArtist !in GENERIC_ARTISTS &&
                (
                    artistLower.contains("- topic") ||
                        artistLower.contains("vevo") ||
                        artistLower.contains("official") ||
                        (queryTokens.isNotEmpty() && artistTokens.any { aTok -> queryTokens.any { it == aTok } }) ||
                        track.folderName.uppercase() == "ONLINE:JIOSAAVN"
                    )

            return when {
                hasOfficialTag || isVerifiedArtistChannel -> 140
                hasLyricsTag -> 130
                else -> 110
            }
        }

        private data class RankedSearchTrack(
            val track: TrackEntity,
            val relevanceBucket: Int,
            val originalityScore: Int,
            val congruenceScore: Int
        )

        /**
         * Manual-search originality tie-break after audio quality:
         * official/lyric identity signals plus artwork presence and a
         * plausible song duration. Platform alone earns nothing here,
         * so an official JioSaavn AAC copy cannot outrank a hi-res
         * copy of the same song merely for being official.
         */
        private fun searchCongruenceScore(track: TrackEntity, originalityScore: Int): Int {
            var score = originalityScore
            val art = track.filePath
            score += when {
                art.contains("mzstatic.com", ignoreCase = true) -> 15
                art.startsWith("http", ignoreCase = true) &&
                    !art.contains("waveform", ignoreCase = true) -> 6
                else -> 0
            }
            score += when {
                track.durationMs in 120_000L..600_000L -> 6
                track.durationMs in 60_000L..900_000L -> 3
                track.durationMs > 900_000L -> -10
                else -> 0
            }
            return score
        }

        fun sortTrendingPopularHiResFirst(tracks: List<TrackEntity>): List<TrackEntity> {
            if (tracks.size <= 1) return tracks
            return tracks.sortedWith(
                compareByDescending<TrackEntity> { trendingScore(it) }
                    .then(AUDIO_QUALITY_COMPARATOR)
            )
        }

        /**
         * Home ranking: originality is the base, then real audio quality and
         * artwork can lift a track. A trending hi-res/lossless song from
         * another platform whose official cover the app found and attached
         * (mzstatic artwork) can reach the top rows next to official
         * YouTube/JioSaavn tracks, while spam and non-original variants keep
         * their negative score no matter what bitrate they claim.
         */
        private fun trendingScore(track: TrackEntity): Int {
            // Defence in depth for personalized reranking paths that do not
            // pass through the blank-discovery filter above.
            if (isChildrensOrNoveltyTrack(track)) return -100
            if (isGenericBackgroundBeatTrack(track)) return -70
            val originality = computeOriginalityScore(track, "")
            if (originality < 0) return originality
            var score = when {
                originality >= 140 -> 100
                originality >= 130 -> 92
                else -> 84
            }
            score += when {
                track.isHiRes -> 16
                track.isLossless -> 12
                track.bitrateKbps >= 320 -> 10
                track.bitrateKbps >= 256 -> 8
                track.bitrateKbps >= 192 -> 6
                track.bitrateKbps >= 160 -> 4
                track.bitrateKbps >= 128 -> 2
                else -> 0
            }
            if (track.sampleRateHz >= 96_000) score += 4
            else if (track.sampleRateHz >= 48_000) score += 2
            val art = track.filePath
            score += when {
                art.contains("mzstatic.com", ignoreCase = true) -> 10
                art.startsWith("http", ignoreCase = true) &&
                    !art.contains("waveform", ignoreCase = true) -> 4
                else -> 0
            }
            return score
        }

        fun sortBySearchRelevanceThenQuality(tracks: List<TrackEntity>, query: String): List<TrackEntity> {
            val cleanQuery = query.trim()
            if (tracks.size <= 1) return tracks
            if (cleanQuery.isBlank()) {
                return sortTrendingPopularHiResFirst(tracks)
            }

            val queryLower = cleanQuery.lowercase()
            val queryTokens = queryLower.replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
                .split(Regex("""\s+""")).filter { it.isNotBlank() }.distinct()
            if (queryTokens.isEmpty()) {
                return sortTrendingPopularHiResFirst(tracks)
            }

            val normQuery = queryTokens.joinToString(" ")

            val ranked = tracks.map { track ->
                val cleanTitle = cleanRawTrackTitle(track.title).ifBlank { track.title.trim() }
                val cleanArtist = cleanRawArtist(track.artist).ifBlank { track.artist.trim() }
                val titleTokens = tokenizeForMatch(cleanTitle)
                val artistTokens = tokenizeForMatch(cleanArtist)
                val rawTokens = tokenizeForMatch("${track.title} ${track.artist}")
                val combinedCleanTokens = (titleTokens + artistTokens).distinct()

                val matchedClean = queryTokens.count { q -> combinedCleanTokens.any { it == q || (q.length >= 3 && it.startsWith(q)) } }
                val matchedAny = queryTokens.count { q -> rawTokens.any { it == q || (q.length >= 3 && it.startsWith(q)) } }
                val tokenCoverage = (maxOf(matchedClean.toDouble(), matchedAny * 0.85) / queryTokens.size.toDouble()).coerceIn(0.0, 1.0)

                val normTitle = titleTokens.joinToString(" ")
                val normArtist = artistTokens.joinToString(" ")
                val normArtistTitle = listOf(normArtist, normTitle).filter { it.isNotBlank() }.joinToString(" ")
                val normTitleArtist = listOf(normTitle, normArtist).filter { it.isNotBlank() }.joinToString(" ")
                val isExactPhraseMatch = normQuery.isNotBlank() && (
                    normTitle == normQuery || normArtist == normQuery || normTitle.contains(normQuery) ||
                        normArtistTitle.contains(normQuery) || normTitleArtist.contains(normQuery)
                    )

                val relevanceBucket = when {
                    tokenCoverage >= 0.99 && isExactPhraseMatch -> 5
                    tokenCoverage >= 0.99 -> 4
                    tokenCoverage >= 0.70 -> 3
                    tokenCoverage >= 0.45 -> 2
                    tokenCoverage > 0.0 -> 1
                    else -> 0
                }
                val originalityScore = computeOriginalityScore(track, cleanQuery)

                RankedSearchTrack(
                    track = track,
                    relevanceBucket = relevanceBucket,
                    originalityScore = originalityScore,
                    congruenceScore = searchCongruenceScore(track, originalityScore)
                )
            }

            // Manual search (expert path): among results that match the
            // query and are not non-original variants, highest audio
            // quality first from any platform, then originality and
            // identity congruence (lyrics/duration/artwork signals).
            // Relevance stays the gate so an unrelated hi-res file does
            // not top a specific-song search, and remix/cover/spam
            // variants stay below originals unless the query asked for
            // them. Blank-query home/trending ranking is untouched.
            return ranked.sortedWith(
                compareByDescending<RankedSearchTrack> { it.relevanceBucket }
                    .thenByDescending { it.originalityScore >= 0 }
                    .thenComparator { a, b -> AUDIO_QUALITY_COMPARATOR.compare(a.track, b.track) }
                    .thenByDescending { it.congruenceScore }
            ).map { it.track }
        }

        fun decryptJioSaavnUrl(encryptedMediaUrl: String?, prefer320: Boolean = true): String? {
            if (encryptedMediaUrl.isNullOrBlank()) return null
            return runCatching {
                val decoded = decodeBase64(encryptedMediaUrl.trim())
                val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec("38346591".toByteArray(Charsets.UTF_8), "DES"))
                val decrypted = String(cipher.doFinal(decoded), Charsets.UTF_8).trim()
                val upgraded = decrypted.replace("http://", "https://").let { url ->
                    if (prefer320) url.replace(Regex("""_(?:96|160|48|12)\.mp4$"""), "_320.mp4")
                    else url.replace(Regex("""_(?:96|48|12)\.mp4$"""), "_160.mp4")
                }
                upgraded.takeIf { it.startsWith("https://") }
            }.getOrNull()
        }

        private fun decodeBase64(input: String): ByteArray {
            val clean = input.replace(Regex("""\s+"""), "")
            val table = IntArray(256) { -1 }
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".forEachIndexed { idx, c -> table[c.code] = idx }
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

        fun unescapeHtmlEntities(raw: String): String = raw
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")

        fun isGenericAlbumLabel(album: String): Boolean {
            val lower = album.trim().lowercase()
            return lower in setOf(
                "youtube", "soundcloud", "audius", "internet archive", "jiosaavn",
                "ccmixter", "hearthis", "bandcamp", "musik online", "enbees music"
            )
        }

        fun trueIdentityKey(track: TrackEntity): String =
            MetadataParser.parse(track).normalizedIdentityKey

        fun trueIdentityKeyOrNull(track: TrackEntity): String? {
            val parsed = MetadataParser.parse(track)
            val normTitle = MetadataParser.normalize(parsed.trueTitle)
            val normArtist = MetadataParser.normalize(parsed.trueArtist)
            return if (normArtist.isNotBlank() && normTitle.isNotBlank()) {
                "${normArtist}_${normTitle}"
            } else null
        }

        fun deduplicateCrossPlatformForQueue(
            tracks: List<TrackEntity>,
            preferredTrack: TrackEntity? = null
        ): List<TrackEntity> {
            val out = mutableListOf<TrackEntity>()
            val outNormTitles = ArrayList<String>(tracks.size)
            val seenIds = HashSet<String>(tracks.size * 2)
            val seenIdentityKeys = HashSet<String>(tracks.size * 2)
            val preferredNormTitle = preferredTrack?.let {
                normalizeTitleForDuplicate(MetadataParser.parse(it).trueTitle)
            }
            if (preferredTrack != null) {
                seenIds.add(preferredTrack.stableId)
                trueIdentityKeyOrNull(preferredTrack)?.let { seenIdentityKeys.add(it) }
            }
            for (track in tracks) {
                if (preferredTrack != null &&
                    (track.stableId == preferredTrack.stableId || track.uriString == preferredTrack.uriString)
                ) {
                    if (out.none { it.stableId == track.stableId || it.uriString == track.uriString }) {
                        out.add(track)
                        outNormTitles.add(preferredNormTitle.orEmpty())
                    }
                    continue
                }
                if (!seenIds.add(track.stableId)) continue
                val parsed = MetadataParser.parse(track)
                val normTitle = normalizeTitleForDuplicate(parsed.trueTitle)
                val normArtist = MetadataParser.normalize(parsed.trueArtist)
                val key = if (normArtist.isNotBlank() && normTitle.isNotBlank()) "${normArtist}_${normTitle}" else null
                if (preferredTrack != null &&
                    !preferredNormTitle.isNullOrBlank() &&
                    normTitle == preferredNormTitle &&
                    isDistinctiveSongTitle(normTitle)
                ) {
                    continue
                }
                if (preferredTrack != null && isSameCoreSong(preferredTrack, track)) continue
                if (key != null && !seenIdentityKeys.add(key)) continue
                if (normTitle.isNotBlank() && isDistinctiveSongTitle(normTitle) && normTitle in outNormTitles) continue
                if (out.any { isSameCoreSong(it, track) }) continue
                out.add(track)
                outNormTitles.add(normTitle)
            }
            return out
        }

        fun cleanRawTrackTitle(raw: String): String = MetadataParser.cleanRawTitle(raw)

        fun cleanRawArtist(raw: String): String = MetadataParser.cleanUploaderArtist(raw)

        fun buildCleanSearchCandidates(rawTitle: String, rawArtist: String): List<Pair<String, String>> {
            val parsed = MetadataParser.parse(rawTitle, rawArtist)
            val cleanedTitle = MetadataParser.cleanRawTitle(rawTitle).ifBlank { rawTitle.trim() }
            val cleanedArtist = MetadataParser.cleanUploaderArtist(rawArtist)
            val result = mutableListOf<Pair<String, String>>()
            if (parsed.trueTitle.isNotBlank()) {
                result.add(parsed.trueArtist to parsed.trueTitle)
            }
            if (cleanedArtist.isNotBlank()) result.add(cleanedArtist to cleanedTitle)
            if (cleanedTitle.isNotBlank()) result.add("" to cleanedTitle)
            return result.distinctBy { "${it.first.lowercase()}|${it.second.lowercase()}" }
        }

        fun tokenizeForMatch(text: String): Set<String> = text.lowercase()
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .split(Regex("""\s+""")).filter { it.length >= 2 }.toSet()

        fun tokenOverlapScore(expected: Set<String>, actual: Set<String>): Double {
            if (expected.isEmpty() || actual.isEmpty()) return 0.0
            return expected.count { it in actual }.toDouble() / expected.size.toDouble()
        }

        fun evaluateStreamResponse(
            code: Int,
            contentType: String?,
            prefixBytes: ByteArray,
            length: Int,
            expectHls: Boolean = false
        ): Boolean? {
            if (code !in 200..299 || length <= 0) return null
            val ct = contentType.orEmpty().lowercase()
            if (listOf("text/html", "application/xhtml", "application/json", "text/xml", "application/xml", "text/javascript", "application/javascript", "image/").any { ct.contains(it) }) {
                return null
            }
            val prefixText = String(prefixBytes, 0, length.coerceIn(0, prefixBytes.size), Charsets.UTF_8).trimStart()
            if (prefixText.startsWith("<") || prefixText.startsWith("{") || prefixText.startsWith("[")) return null
            val isHlsBody = prefixText.startsWith("#EXTM3U", ignoreCase = true)
            val isHlsContentType = ct.contains("mpegurl")
            if (ct.contains("text/plain") && !isHlsBody) return null
            if (expectHls && !isHlsBody && !isHlsContentType) return null
            return isHlsBody || isHlsContentType
        }

        private val CHILDRENS_OR_NOVELTY_MARKERS = listOf(
            "baby shark", "pinkfong", "cocomelon", "nursery rhyme", "nursery rhymes",
            "kids song", "kids songs", "children song", "children's song", "childrens song",
            "lagu anak", "anak anak", "lagu balita", "balita", "toddler song",
            "preschool song", "kindergarten song", "super simple songs", "chu chu tv",
            "little angel kids", "bounce patrol", "wheels on the bus", "old macdonald",
            "twinkle twinkle little star", "abc song", "phonics song", "counting song",
            "learn colors", "belajar berhitung", "mengenal warna", "mengenal huruf",
            "dongeng anak", "kartun anak", "lagu paud", "lagu tk ", "kids cartoon",
            "children cartoon", "educational song for kids", "song for kids",
            "songs for kids", "for children", "mini stars kids"
        )

        private val GENERIC_BACKGROUND_BEAT_MARKERS = listOf(
            "type beat", "chill beat", "lofi beat", "lo-fi beat", "hip hop beat",
            "hip-hop beat", "rap beat", "instrumental beat", "background music",
            "royalty free music", "no copyright music", "copyright free music",
            "free download beat", "beat tape", "study music", "sleep music",
            "meditation music", "relaxing background", "cafe music", "jazz cafe",
            "bossa nova cafe", "music for studying", "music for sleeping",
            "chill beats to", "beats to relax", "beats to study"
        )

        fun isChildrensOrNoveltyText(rawText: String): Boolean {
            val lower = " ${rawText.lowercase()} "
            return CHILDRENS_OR_NOVELTY_MARKERS.any { lower.contains(it) }
        }

        fun isGenericBackgroundBeatText(rawText: String): Boolean {
            val lower = " ${rawText.lowercase()} "
            return GENERIC_BACKGROUND_BEAT_MARKERS.any { lower.contains(it) }
        }

        fun isChildrensOrNoveltyTrack(track: TrackEntity): Boolean =
            isChildrensOrNoveltyText("${track.title} ${track.artist} ${track.album}")

        private val UNORIGINAL_TITLE_PATTERNS = listOf(
            "\\bviral\\b", "\\btik ?tok\\b", "\\bremix\\b", "^dj\\b", "\\bjedag ?jedug\\b",
            "\\bfull ?bass\\b", "\\bsped ?up\\b", "\\bslowed\\b", "\\breverb\\b", "\\bnightcore\\b",
            "\\bmashup\\b", "\\bkaraoke\\b", "\\bcover (by|version)\\b", "[(\\[]cover\\b",
            "\\bfull album\\b", "\\bkumpulan\\b", "\\bnonstop\\b"
        ).map { Regex(it, RegexOption.IGNORE_CASE) }

        /** Remix/cover/"viral TikTok" uploads, unless the seed is the same kind. */
        fun isUnoriginalVersion(cand: TrackEntity, seed: TrackEntity): Boolean =
            UNORIGINAL_TITLE_PATTERNS.any {
                it.containsMatchIn(cand.title.trim()) && !it.containsMatchIn(seed.title.trim())
            }

        private val NON_ORIGINAL_DISCOVERY_PATTERNS = listOf(
            "\\bremix\\b", "\\bkaraoke\\b", "\\binstrumental\\b",
            "\\bsped ?up\\b", "\\bslowed\\b", "\\bnightcore\\b",
            "\\breverb\\b", "\\bmashup\\b", "\\bbreakbeat\\b",
            "\\bcover (by|version)\\b", "[(\\[]cover\\b",
            "[(\\[]live\\b", "\\blive (version|at|session|recording)\\b",
            "\\b- live\\b", "\\bacoustic version\\b", "[(\\[]acoustic\\b",
            "\\bpiano version\\b", "\\btribute\\b", "\\b8d\\b",
            "\\bextended (mix|version)\\b", "\\bdj mix\\b", "\\bkoplo\\b",
            "\\bviral\\b", "\\btik ?tok\\b", "\\bjedag ?jedug\\b",
            "\\bfull ?bass\\b"
        ).map { Regex(it, RegexOption.IGNORE_CASE) }

        /**
         * Home/Unggulan is original songs only. The variant marker is
         * often only in the album name (e.g. album "... (The
         * Chainsmokers Remix)" with a clean title), so title, artist
         * and album are all checked. Explicit search never uses this.
         */
        fun isNonOriginalDiscoveryTrack(track: TrackEntity): Boolean {
            val text = "${track.title} ${track.artist} ${track.album}"
            return NON_ORIGINAL_DISCOVERY_PATTERNS.any { it.containsMatchIn(text) }
        }

        fun isGenericBackgroundBeatTrack(track: TrackEntity): Boolean =
            isGenericBackgroundBeatText("${track.title} ${track.artist} ${track.album}")

        private val KNOWN_GENRE_KEYWORDS = listOf(
            "pop", "rock", "jazz", "hip hop", "hip-hop", "rap", "r&b", "soul",
            "electronic", "edm", "dance", "house", "techno", "trance", "indie",
            "alternative", "metal", "punk", "folk", "acoustic", "classical",
            "blues", "reggae", "country", "dangdut", "koplo", "lo-fi", "lofi",
            "ambient", "soundtrack", "k-pop", "j-pop", "latin", "funk", "ballad"
        )

        private val suggestJsonAdapter by lazy { Moshi.Builder().build().adapter(Any::class.java) }

        private val INDONESIAN_MARKERS = setOf(
            "aku", "kamu", "cinta", "rindu", "hati", "ku", "kau", "yang", "dan", "untuk",
            "tak", "bukan", "jangan", "selalu", "seperti", "kenangan", "pulang", "malam",
            "senja", "lagu", "bersama", "kekasih", "janjiku", "bintang", "langit", "jiwa",
            "rasa", "pergi", "tinggal", "menunggu", "tertulis", "abadi", "sendiri", "jatuh",
            "doa", "kasih", "sayang", "bahagia", "luka", "hujan", "pagi", "kisah", "cerita",
            "seribu", "berlari", "melihat", "mengerti", "bertahan", "terbaik", "dangdut",
            "koplo", "musikindo", "dewa", "noah", "tulus", "raisa", "mahalini", "judika",
            "peterpan", "sheila", "rossa", "kangen", "pupus", "seandainya", "separuh",
            "bila", "pelangi", "laskar", "indonesia", "indonesian", "setia", "menghapus",
            "sekali", "lagi", "ada", "hilang", "gantinya", "tiada", "tidak", "bisa",
            "sudah", "belum", "pernah", "akan", "tentang", "antara", "dalam", "karena",
            "sampai", "hingga", "dengan", "tanpa", "jika", "kalau", "saat", "waktu",
            "hari", "jalan", "terakhir", "pertama", "hanya", "masih", "ingin", "cukup",
            "biar", "biarlah", "harus", "mungkin", "nanti", "dulu", "semua", "kita",
            "kami", "mereka", "dirimu", "diriku", "hatiku", "cintaku", "jiwaku", "pilu",
            "sepi", "sunyi", "mimpi", "cahaya", "bumi", "surga", "mati", "hidup",
            "nafas", "nafasku", "air", "mata", "tersenyum", "menangis", "berjanji",
            "bersamamu", "kembali", "ipang", "lazuardi", "lirik", "tembang", "lawas"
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
                when (Character.UnicodeBlock.of(ch)) {
                    Character.UnicodeBlock.HIRAGANA, Character.UnicodeBlock.KATAKANA -> hasKana = true
                    Character.UnicodeBlock.HANGUL_SYLLABLES, Character.UnicodeBlock.HANGUL_JAMO, Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO -> hasHangul = true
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
            if (isIndianOrBollywoodText(lower)) return TrackLanguage.HINDI
            if (listOf("instrumental", "piano solo", "lofi beat", "karaoke").any { lower.contains(it) }) {
                return TrackLanguage.INSTRUMENTAL
            }

            val cleanTokens = "${cleanRawTrackTitle(track.title)} ${cleanRawArtist(track.artist)} ${track.album}"
                .lowercase().replace("'", "").replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
                .split(Regex("""\s+""")).filter { it.length >= 2 }
            val indoScore = cleanTokens.count { it in INDONESIAN_MARKERS }
            val engScore = cleanTokens.count { it in ENGLISH_MARKERS }
            val spaScore = cleanTokens.count { it in SPANISH_MARKERS }

            val normArtist = normalizeArtistForDuplicate(track.artist)
            val matchesIndoArtist = matchesKnownArtistSet(normArtist, lower, INDO_SLOW_ROCK_ARTISTS) ||
                matchesKnownArtistSet(normArtist, lower, INDO_MODERN_POP_ARTISTS) ||
                matchesKnownArtistSet(normArtist, lower, INDO_DANGDUT_MARKERS)
            if (matchesIndoArtist && engScore < 2) {
                return TrackLanguage.INDONESIAN
            }

            return when {
                indoScore > engScore && indoScore > spaScore && indoScore >= 1 -> TrackLanguage.INDONESIAN
                engScore > indoScore && engScore > spaScore && engScore >= 1 -> TrackLanguage.ENGLISH
                spaScore > indoScore && spaScore > engScore && spaScore >= 1 -> TrackLanguage.SPANISH
                else -> TrackLanguage.UNKNOWN
            }
        }

        private val INDIAN_BOLLYWOOD_MARKERS = setOf(
            "hindi", "bollywood", "punjabi", "tamil", "telugu", "bhojpuri", "marathi",
            "gujarati", "kannada", "malayalam", "bengali", "haryanvi", "desi",
            "nagpuri", "khortha", "maithili", "rajasthani", "gujrati", "odia", "assamese",
            "tseries", "zeemusic", "sonymusicindia", "saregama", "yrf", "tips",
            "arijit", "atif", "shreya", "neha kakkar", "badshah", "diljit",
            "lata mangeshkar", "kishore kumar", "sonu nigam", "udit narayan",
            "kumar sanu", "jubin nautiyal", "alka yagnik", "pritam", "a r rahman",
            "khesari", "pawan singh", "ravi singh", "indu sonali", "nirahua",
            "singh", "yadav", "sonali", "devi", "sharma", "verma", "gupta",
            "mishra", "pandey", "tiwari", "tripathi", "choudhary", "thakur", "patel",
            "jawani", "dhamaka", "bhabhi", "piya", "saiya", "saiyaan", "bewafa",
            "pyar", "pyaar", "ishq", "mohabbat", "sanam", "rabba", "tere", "meri",
            "mera", "dil", "gori", "balam", "bhakti", "bhajan", "ghazal", "qawwali",
            "aarti", "chalisa", "gana", "geet", "jhankar", "chhora", "chhori",
            "pagli", "deewana", "deewani", "mastani", "jhumka", "lehenga", "chunri",
            "tum hi ho", "kesariya", "chaleya", "apna bana le", "humdard",
            "tera ban jaunga", "pal pal dil ke paas", "kalank", "gerua", "janam",
            "india", "indian", "hindustani", "carnatic", "jiosaavn",
            "anirudh", "armaan malik", "darshan raval", "vishal mishra",
            "b praak", "guru randhawa", "harrdy sandhu", "dhvani bhanushali",
            "tulsi kumar", "palak muchhal", "sunidhi chauhan",
            "shankar mahadevan", "sid sriram", "jonita gandhi",
            "sachet tandon", "parampara thakur", "mohammed irfan",
            "speed records", "white hill music", "desi music factory",
            "shemaroo", "wave music", "vyrl originals",
            "kya hua", "kabhi jo", "zindagi", "aashiqui", "sajna", "mahiya",
            "heeriye", "tauba", "naina", "sajni", "raataan", "ve kamleya"
        )

        fun isIndianOrBollywoodText(rawText: String): Boolean {
            if (rawText.isBlank()) return false
            for (ch in rawText) {
                when (Character.UnicodeBlock.of(ch)) {
                    Character.UnicodeBlock.DEVANAGARI,
                    Character.UnicodeBlock.BENGALI,
                    Character.UnicodeBlock.GURMUKHI,
                    Character.UnicodeBlock.GUJARATI,
                    Character.UnicodeBlock.TAMIL,
                    Character.UnicodeBlock.TELUGU,
                    Character.UnicodeBlock.KANNADA,
                    Character.UnicodeBlock.MALAYALAM,
                    Character.UnicodeBlock.ORIYA -> return true
                }
            }
            val lower = rawText.lowercase()
            if (listOf("t-series", "zee music", "sony music india", "tips official", "bollywood", "hindi song", "punjabi song", "lyrical: ", "full video song").any { lower.contains(it) }) {
                return true
            }
            val tokens = tokenizeForMatch(lower)
            if (tokens.any { it in INDIAN_BOLLYWOOD_MARKERS }) return true
            return INDIAN_BOLLYWOOD_MARKERS.any { marker -> marker.contains(' ') && lower.contains(marker) }
        }

        fun isIndianOrBollywoodQuery(query: String): Boolean = isIndianOrBollywoodText(query)

        fun isIndianOrBollywoodTrack(track: TrackEntity): Boolean {
            val lang = detectTrackLanguageHint(track)
            if (lang == TrackLanguage.HINDI) return true
            return isIndianOrBollywoodText(
                "${track.title} ${track.artist} ${track.album} ${track.folderName}"
            )
        }

        /**
         * Hard ban for home shelves and every recommendation queue
         * (official radio, same-genre radio, Smart Shuffle). Indian
         * songs stay available only through explicit search, which
         * never calls this. JioSaavn counts as Indian catalog here:
         * romanized Hindi titles from it often carry no marker the
         * text check could catch.
         */
        fun isBannedIndianDiscoveryTrack(track: TrackEntity): Boolean =
            OnlinePlatform.fromTrack(track) == OnlinePlatform.JIOSAAVN ||
                isIndianOrBollywoodTrack(track)

        private val RELEASE_YEAR_REGEX = Regex("""\b(19[5-9]\d|20[0-2]\d)\b""")

        fun extractReleaseYear(vararg texts: String): Int? {
            for (raw in texts) {
                if (raw.isBlank()) continue
                val match = RELEASE_YEAR_REGEX.find(raw)
                val year = match?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (year != null && year in 1950..2027) return year
            }
            return null
        }

        fun releaseYearProximityScore(seedYear: Int?, candidateYear: Int?): Double {
            if (seedYear == null || candidateYear == null) return 0.0
            val diff = abs(seedYear - candidateYear)
            return when {
                diff <= 3 -> 2.6
                diff <= 6 -> 1.8
                diff <= 10 -> 0.9
                diff <= 15 -> 0.2
                diff <= 20 -> -0.6
                else -> -1.4
            }
        }

        fun normalizeTitleForDuplicate(raw: String): String {
            return cleanRawTrackTitle(raw)
                .lowercase()
                .replace(Regex("""\b(?:feat|ft|featuring)\.?\s+[^()\[\]\-–—|]+"""), " ")
                .replace(Regex("""\b(?:official|video|klip|klipnya|lyric|lyrics|lirik|audio|mv|hd|hq|4k|uhd|live|acoustic|akustik|unplugged|remastered|remaster|remix|koplo|slowed|reverb|nightcore|radio|edit|extended|original|mix|karaoke|cover|instrumental|full|song|clip|music|version|ver|topic|single|session)\b"""), " ")
                .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
        }

        fun normalizeArtistForDuplicate(raw: String): String {
            return cleanRawArtist(raw)
                .lowercase()
                .replace(Regex("""\b(?:official|channel|music|vevo|topic|records|entertainment)\b"""), " ")
                .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
        }

        private fun matchesKnownArtistSet(
            normArtist: String,
            combinedLower: String,
            markers: Set<String>
        ): Boolean {
            if (markers.isEmpty()) return false
            val artistTokens = if (normArtist.isNotBlank()) " $normArtist " else ""
            val cleanCombined = " ${combinedLower.replace(Regex("""[^\p{L}\p{N}\s]"""), " ").replace(Regex("""\s+"""), " ").trim()} "
            return markers.any { rawMarker ->
                val marker = rawMarker.lowercase().replace(Regex("""[^\p{L}\p{N}\s]"""), " ").replace(Regex("""\s+"""), " ").trim()
                if (marker.length < 2) false
                else if (marker.contains(' ')) artistTokens.contains(" $marker ") || cleanCombined.contains(" $marker ")
                else artistTokens.contains(" $marker ") || cleanCombined.contains(" $marker ")
            }
        }

        // 2000s Indonesian alternative / slow-rock bands. Ipang belongs
        // here, not with 90s tembang kenangan: recommending Nike Ardilla
        // era oldies after "Sekali Lagi" is the wrong radio.
        private val INDO_MODERN_SLOW_ROCK_ARTISTS = setOf(
            "ipang", "ipang lazuardi", "bip", "kotak", "drive", "d'masiv", "dmasiv",
            "nidji", "letto", "seventeen", "st12", "wali", "repvblik", "armada",
            "govinda", "flanella", "utopia", "caffein", "j-rocks", "ungu", "padi",
            "sheila on 7", "dewa", "dewa 19", "peterpan", "noah", "cokelat", "gigi",
            "naff", "radja", "ada band", "element", "kerispatih", "kangen band",
            "samsons", "vierra", "last child", "for revenge", "stand here alone",
            "hyndia", "wings band", "d bagindas", "bagindas", "hijau daun",
            "killing me inside", "vagetoz", "sindentosca", "bondan prakoso",
            "superman is dead", "endank soekamti", "pas band", "kla project",
            "ari lasso", "once mekel", "marcello tahitoe", "ello", "cakra khan",
            "virgoun", "anji", "judika", "andmesh"
        )

        private val INDO_CLASSIC_SLOW_ROCK_ARTISTS = setOf(
            "nike ardilla", "inka christie", "poppy mercury", "sultan", "stinky",
            "power slaves", "god bless", "grass rock", "mahadewa", "the rock",
            "t.r.i.a.d", "base jam", "chrisye", "jamrud", "iwan fals", "slank",
            "boomerang", "deddy dores", "nicky astria", "amy search", "exists",
            "iklim", "slam", "spoon", "may", "wings", "ebiet g ade",
            "tommy j pisa", "betharia sonata", "broery marantika", "glenn fredly",
            "rossa", "bcl", "krisdayanti"
        )

        private val INDO_SLOW_ROCK_ARTISTS =
            INDO_MODERN_SLOW_ROCK_ARTISTS + INDO_CLASSIC_SLOW_ROCK_ARTISTS

        private val HIPHOP_RNB_ARTISTS = setOf(
            "kendrick lamar", "sza", "drake", "the weeknd", "travis scott",
            "post malone", "eminem", "jay-z", "kanye west", "ye", "j cole",
            "childish gambino", "frank ocean", "daniel caesar", "brent faiyaz",
            "don toliver", "chase atlantic", "partynextdoor", "summer walker",
            "h.e.r", "giveon", "khalid", "doja cat", "nicki minaj", "cardi b",
            "megan thee stallion", "lil nas x", "jack harlow", "21 savage",
            "future", "metro boomin", "tyler the creator", "asap rocky",
            "logic", "nf", "macklemore", "wiz khalifa",
            "usher", "chris brown", "trey songz", "ne-yo", "alicia keys",
            "beyonce", "rihanna", "tinashe", "jhene aiko", "kehlani",
            "rich brian", "niko", "warren hue", "saykoji", "iye", "ramengvrl"
        )

        private val INDO_DANGDUT_MARKERS = setOf(
            "dangdut", "koplo", "campursari", "denny caknan", "happy asmara",
            "rhoma irama", "rita sugiarto", "via vallen", "nella kharisma",
            "evie tamala", "mansyur s", "meggy z", "iyeth bustami", "lesti"
        )

        private val INDO_MODERN_POP_ARTISTS = setOf(
            "tulus", "mahalini", "raisa", "isyana", "lyodra", "tiara andini",
            "ziva magnolya", "fabio asher", "rizky febian", "hindia", "feast",
            "nadin amizah", "pamungkas", "kunto aji", "juicy luicy", "bernadya",
            "yura yunita", "fiersa besari", "ardhito pramono", "sal priadi",
            "for revenge", "last child", "virgoun", "budi doremi", "anji"
        )

        fun detectGenreAndEraProfile(track: TrackEntity): GenreEraProfile {
            val combined = "${track.title} ${track.artist} ${track.album}".lowercase()
            val normArtist = normalizeArtistForDuplicate(track.artist)
            val lang = detectTrackLanguageHint(track)

            if (matchesKnownArtistSet(normArtist, combined, INDO_DANGDUT_MARKERS)) {
                return GenreEraProfile(
                    genreLabel = "Dangdut Koplo",
                    eraLabel = "Indonesia",
                    searchKeywords = listOf("lagu dangdut populer indonesia", "dangdut klasik terbaik")
                )
            }
            if (matchesKnownArtistSet(normArtist, combined, INDO_MODERN_SLOW_ROCK_ARTISTS)) {
                return GenreEraProfile(
                    genreLabel = "Indonesian Alternative Slow Rock",
                    eraLabel = "2000s",
                    searchKeywords = listOf(
                        "lagu slow rock indonesia 2000an populer official audio",
                        "band indonesia 2000an lagu hits official audio",
                        "lagu rock alternatif indonesia terpopuler official audio",
                        "slow rock indonesia terbaik official audio"
                    )
                )
            }
            if (matchesKnownArtistSet(normArtist, combined, INDO_CLASSIC_SLOW_ROCK_ARTISTS) ||
                combined.contains("slow rock") || combined.contains("lawas") ||
                combined.contains("90an") || combined.contains("nostalgia") ||
                combined.contains("tembang kenangan")
            ) {
                return GenreEraProfile(
                    genreLabel = "Indonesian Slow Rock",
                    eraLabel = "90s Classics",
                    searchKeywords = listOf(
                        "lagu slow rock indonesia populer 90an official audio",
                        "tembang kenangan slow rock indonesia terbaik official audio",
                        "lagu rock indonesia 90an terpopuler official audio"
                    )
                )
            }
            if (matchesKnownArtistSet(normArtist, combined, HIPHOP_RNB_ARTISTS) ||
                listOf("hip hop", "hip-hop", "r&b", "rnb", "rap ").any { combined.contains(it) }
            ) {
                return GenreEraProfile(
                    genreLabel = "Hip-Hop / Alternative R&B",
                    eraLabel = "Modern",
                    searchKeywords = listOf(
                        "hip hop r&b hits official audio",
                        "alternative rnb popular songs official audio",
                        "best hip hop songs official audio",
                        "r&b hits official audio"
                    )
                )
            }
            if (matchesKnownArtistSet(normArtist, combined, INDO_MODERN_POP_ARTISTS) ||
                lang == TrackLanguage.INDONESIAN
            ) {
                return GenreEraProfile(
                    genreLabel = "Indonesian Pop",
                    eraLabel = "Modern",
                    searchKeywords = listOf("lagu pop indonesia terbaru terpopuler", "musik pop indonesia hits")
                )
            }
            if (listOf("rock", "metal", "grunge", "punk", "alternative", "queen", "scorpions", "bon jovi", "nirvana", "coldplay", "oasis", "linkin park").any { combined.contains(it) }) {
                return GenreEraProfile(
                    genreLabel = "Rock / Alternative",
                    eraLabel = "Classic & Modern",
                    searchKeywords = listOf("classic rock greatest hits official audio")
                )
            }
            return GenreEraProfile(
                genreLabel = KNOWN_GENRE_KEYWORDS.firstOrNull { combined.contains(it) }.orEmpty(),
                eraLabel = "",
                searchKeywords = emptyList()
            )
        }

        internal fun extractCoreTrackTitles(track: TrackEntity): Set<String> = buildSet {
            val parsed = MetadataParser.parse(track)
            val trueTitleLower = parsed.trueTitle.lowercase().trim()
            if (trueTitleLower.isNotBlank()) add(trueTitleLower)
            val trueNorm = MetadataParser.normalize(parsed.trueTitle)
            if (trueNorm.isNotBlank()) add(trueNorm)

            val cleaned = cleanRawTrackTitle(track.title).lowercase().trim()
            if (cleaned.isNotBlank()) add(cleaned)
            val normDup = normalizeTitleForDuplicate(track.title)
            if (normDup.isNotBlank()) add(normDup)
            buildCleanSearchCandidates(track.title, track.artist).forEach { (_, extractedTitle) ->
                val norm = extractedTitle.lowercase().trim()
                if (norm.isNotBlank()) add(norm)
                val dup = normalizeTitleForDuplicate(extractedTitle)
                if (dup.isNotBlank()) add(dup)
            }
            val normArtist = parsed.trueArtist.lowercase().trim()
            if (normArtist.length >= 2 && cleaned.startsWith("$normArtist ")) {
                cleaned.removePrefix(normArtist).trim(' ', '-', '–', '—', ':').takeIf { it.isNotBlank() }?.let(::add)
            }
        }

        private fun isDistinctiveSongTitle(normTitle: String): Boolean {
            if (normTitle.isBlank()) return false
            val words = normTitle.split(' ').filter { it.isNotBlank() }
            return (words.size >= 2 && normTitle.length >= 6) || normTitle.length >= 7
        }

        fun isSameCoreSong(a: TrackEntity, b: TrackEntity): Boolean {
            if (a.stableId == b.stableId || a.uriString == b.uriString) return true
            val parsedA = MetadataParser.parse(a)
            val parsedB = MetadataParser.parse(b)

            val keyA = trueIdentityKeyOrNull(a)
            val keyB = trueIdentityKeyOrNull(b)
            // Exact same normalized artist + title means same song even when MV vs Studio Audio duration differs
            if (keyA != null && keyB != null && keyA == keyB) return true

            val normA = normalizeTitleForDuplicate(parsedA.trueTitle)
            val normB = normalizeTitleForDuplicate(parsedB.trueTitle)
            val artistA = normalizeArtistForDuplicate(parsedA.trueArtist)
            val artistB = normalizeArtistForDuplicate(parsedB.trueArtist)
            // Catch swapped artist/title uploads like "Dewa 19 - Kangen" vs "Kangen - Dewa 19"
            if (normA.isNotBlank() && normB.isNotBlank() && artistA.isNotBlank() && artistB.isNotBlank() &&
                normA == artistB && artistA == normB
            ) {
                return true
            }

            // Catch covers & re-uploads of the exact same distinctive song title across different uploaders
            // (e.g., 11x "Die With A Smile" by EBDAGOAT, Arif Project, Eric Brownson, San Turruido, Lady Gaga)
            if (normA.isNotBlank() && normA == normB && isDistinctiveSongTitle(normA)) {
                return true
            }
            val rawNormA = normalizeTitleForDuplicate(a.title)
            val rawNormB = normalizeTitleForDuplicate(b.title)
            if (rawNormA.isNotBlank() && rawNormA == rawNormB && isDistinctiveSongTitle(rawNormA)) {
                return true
            }

            val titlesA = extractCoreTrackTitles(a)
            val titlesB = extractCoreTrackTitles(b)
            val hasTitleMatch = (normA.isNotBlank() && normA == normB) || titlesA.any { it in titlesB }
            if (!hasTitleMatch) return false

            // Check distinctive core title overlap across parsed/cleaned titles even when uploader differs
            if (titlesA.any { t -> t in titlesB && isDistinctiveSongTitle(normalizeTitleForDuplicate(t)) }) {
                return true
            }

            val durKnown = a.durationMs > 15_000L && b.durationMs > 15_000L
            val durDiff = if (durKnown) abs(a.durationMs - b.durationMs) else 0L

            if (artistA.isNotBlank() && artistB.isNotBlank() &&
                (artistA == artistB || artistA.contains(artistB) || artistB.contains(artistA))
            ) {
                return !durKnown || durDiff <= 65_000L
            }

            if (artistA.isBlank() || artistB.isBlank()) {
                return !durKnown || durDiff <= 45_000L
            }

            if (durKnown && durDiff > 45_000L) return false
            val tokensA = tokenizeForMatch("${parsedA.trueArtist} ${parsedA.trueTitle}")
            val tokensB = tokenizeForMatch("${parsedB.trueArtist} ${parsedB.trueTitle}")
            return tokenOverlapScore(tokenizeForMatch(artistA), tokensB) >= 0.5 ||
                tokenOverlapScore(tokenizeForMatch(artistB), tokensA) >= 0.5
        }

        fun filterOnlineSearchResults(
            tracks: List<TrackEntity>,
            playlists: List<OnlinePlaylistSuggestion>,
            filter: OnlineSearchFilter,
            selectedPlatform: OnlinePlatform?,
            downloadedIds: Set<String>
        ): Pair<List<TrackEntity>, List<OnlinePlaylistSuggestion>> {
            val platformTracks = if (selectedPlatform == null) tracks else tracks.filter { OnlinePlatform.fromTrack(it) == selectedPlatform }
            val platformPlaylists = if (selectedPlatform == null) playlists else playlists.filter { it.platform == selectedPlatform }
            return when (filter) {
                OnlineSearchFilter.ALL -> platformTracks to platformPlaylists
                OnlineSearchFilter.TRACKS_ONLY -> platformTracks to emptyList()
                OnlineSearchFilter.PLAYLISTS_ONLY -> emptyList<TrackEntity>() to platformPlaylists
                OnlineSearchFilter.HIRES_LOSSLESS -> platformTracks.filter { it.isHiRes || it.isLossless } to emptyList()
                OnlineSearchFilter.DOWNLOADED -> platformTracks.filter { it.stableId in downloadedIds } to emptyList()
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
            expectedLanguage: TrackLanguage = TrackLanguage.UNKNOWN,
            recentlyPlayedTracks: List<TrackEntity> = emptyList(),
            allowIndianBollywood: Boolean = false,
            excludedIdentityKeys: Set<String> = emptySet(),
            rejectedArtists: Set<String> = emptySet(),
            rejectedGenres: Set<String> = emptySet()
        ): List<TrackEntity> {
            val recentWindow = (recentlyPlayedTracks.take(20) + finishedTrack).distinctBy { it.stableId }
            val refCoreTitles = buildSet {
                addAll(extractCoreTrackTitles(finishedTrack))
                addAll(recentlyPlayedCoreTitles)
                recentWindow.forEach { addAll(extractCoreTrackTitles(it)) }
            }
            val refStableIds = recentlyPlayedStableIds + recentWindow.map { it.stableId }
            val refIdentityKeys = buildSet {
                addAll(excludedIdentityKeys)
                recentWindow.forEach { trueIdentityKeyOrNull(it)?.let(::add) }
            }

            val INDO_LABEL_HINTS = listOf(
                "aquarius", "musica", "nagaswara", "trinity", "emotion", "sony music indonesia",
                "warner music indonesia", "universal music indonesia", "hp music", "pelangi",
                "slow rock", "tembang", "kenangan", "lagu", "musik", "indo", "indonesia", "90an", "2000an"
            )
            val anchorProfile = detectGenreAndEraProfile(finishedTrack)
            val anchorTextLower = "${finishedTrack.title} ${finishedTrack.artist} ${finishedTrack.album}".lowercase()
            val anchorIsKids = isChildrensOrNoveltyTrack(finishedTrack)
            val anchorWantsBeat = listOf(
                "lofi", "lo-fi", "chillhop", "jazzhop", "type beat", "instrumental beat",
                "background music", "study music", "sleep music"
            ).any { anchorTextLower.contains(it) }
            val anchorIsIndoSlowRock = anchorProfile.genreLabel.contains("Slow Rock", ignoreCase = true)
            val anchorIsHipHopRnb = anchorProfile.genreLabel.contains("Hip-Hop", ignoreCase = true)
            val anchorIsDangdut = anchorProfile.genreLabel.contains("Dangdut", ignoreCase = true)
            val filtered = candidates.filter { cand ->
                val candParsed = MetadataParser.parse(cand)
                val candIdKey = trueIdentityKeyOrNull(cand)
                val candArtistNorm = MetadataParser.normalize(candParsed.trueArtist)
                val candTextLower = "${cand.title} ${cand.artist} ${cand.album}".lowercase()
                val candCoreTitles = extractCoreTrackTitles(cand)
                val candLang = detectTrackLanguageHint(cand)
                val candPlatform = OnlinePlatform.fromTrack(cand)
                // JioSaavn is an Indian catalog: recommendation paths
                // never take it. Explicit search still can.
                val blockSaavnForNonIndian = candPlatform == OnlinePlatform.JIOSAAVN
                val languageCompatible = when {
                    expectedLanguage == TrackLanguage.UNKNOWN -> true
                    candLang == expectedLanguage -> true
                    candLang == TrackLanguage.UNKNOWN && expectedLanguage == TrackLanguage.INDONESIAN -> {
                        // Do NOT blindly allow UNKNOWN-language songs from foreign catalogs (e.g. JioSaavn Bhojpuri)
                        !blockSaavnForNonIndian && (
                            candPlatform == OnlinePlatform.YOUTUBE ||
                                INDO_LABEL_HINTS.any { candTextLower.contains(it) } ||
                                matchesKnownArtistSet(candArtistNorm, candTextLower, INDO_SLOW_ROCK_ARTISTS) ||
                                matchesKnownArtistSet(candArtistNorm, candTextLower, INDO_MODERN_POP_ARTISTS)
                            )
                    }
                    candLang == TrackLanguage.UNKNOWN -> true
                    else -> false
                }
                val bollywoodAllowed = !isBannedIndianDiscoveryTrack(cand)
                val duplicateOfRecent = recentWindow.any { isSameCoreSong(it, cand) }
                val rejectedMatch = (candIdKey != null && candIdKey in refIdentityKeys) ||
                    (candArtistNorm.isNotBlank() && candArtistNorm in rejectedArtists) ||
                    (rejectedGenres.isNotEmpty() && rejectedGenres.any { candTextLower.contains(it) })

                val kidsAllowed = anchorIsKids || !isChildrensOrNoveltyTrack(cand)
                val beatAllowed = anchorWantsBeat || !isGenericBackgroundBeatTrack(cand)
                if (isUnoriginalVersion(cand, finishedTrack)) return@filter false
                val genreCompatible = when {
                    anchorIsIndoSlowRock ->
                        matchesKnownArtistSet(candArtistNorm, candTextLower, INDO_SLOW_ROCK_ARTISTS) ||
                            listOf(
                                "slow rock", "rock indonesia", "band indonesia",
                                "rock alternatif", "alternative rock indonesia"
                            ).any { candTextLower.contains(it) } ||
                            (
                                candLang == TrackLanguage.INDONESIAN &&
                                    !matchesKnownArtistSet(candArtistNorm, candTextLower, INDO_MODERN_POP_ARTISTS) &&
                                    INDO_LABEL_HINTS.any { candTextLower.contains(it) } &&
                                    computeOriginalityScore(cand, "") >= 110
                                )
                    anchorIsHipHopRnb ->
                        matchesKnownArtistSet(candArtistNorm, candTextLower, HIPHOP_RNB_ARTISTS) ||
                            listOf("hip hop", "hip-hop", "r&b", "rnb", " rap ").any {
                                " $candTextLower ".contains(it)
                            } ||
                            (
                                candLang == TrackLanguage.ENGLISH &&
                                    computeOriginalityScore(cand, "") >= 130
                                )
                    anchorIsDangdut ->
                        matchesKnownArtistSet(candArtistNorm, candTextLower, INDO_DANGDUT_MARKERS) ||
                            listOf("dangdut", "koplo", "campursari").any { candTextLower.contains(it) }
                    else -> true
                }

                bollywoodAllowed &&
                    kidsAllowed &&
                    beatAllowed &&
                    genreCompatible &&
                    !blockSaavnForNonIndian &&
                    !rejectedMatch &&
                    cand.stableId !in refStableIds &&
                    !duplicateOfRecent &&
                    candCoreTitles.isNotEmpty() &&
                    candCoreTitles.none { it in refCoreTitles } &&
                    languageCompatible &&
                    (cand.durationMs == 0L || cand.durationMs in 45_000L..660_000L)
            }
            val deduped = deduplicateCrossPlatformForQueue(filtered)
            return if (expectedLanguage == TrackLanguage.UNKNOWN) deduped
            else deduped.sortedByDescending { if (detectTrackLanguageHint(it) == expectedLanguage) 1 else 0 }
        }

        fun computeHypeQualityScore(track: TrackEntity): Double {
            val lower = "${track.title} ${track.artist} ${track.album}".lowercase()
            var score = if (OnlinePlatform.fromTrack(track) == OnlinePlatform.YOUTUBE) 0.5 else 0.15
            if (listOf("official", "topic", "vevo", "records", "music", "audio").any { lower.contains(it) }) {
                score += 0.65
            }
            if (track.isHiRes) score += 0.45
            else if (track.isLossless) score += 0.30
            else if (track.bitrateKbps >= 256) score += 0.20
            if (listOf("cover", "karaoke", "slowed", "reverb", "nightcore", "8d", "tutorial", "reaction").any { lower.contains(it) }) {
                score -= 1.2
            }
            if (isChildrensOrNoveltyTrack(track)) score -= 5.0
            if (isGenericBackgroundBeatTrack(track)) score -= 3.0
            return score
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

            val anchorLower = "${anchorTrack.title} $recTitle".lowercase()
            val candLower = "${candidate.title} ${candidate.album}".lowercase()
            if (UNWANTED_SMART_SHUFFLE_TAGS.any { candLower.contains(it) && !anchorLower.contains(it) }) return false

            val titleOverlap = tokenOverlapScore(tokenizeForMatch(cleanRecTitle), tokenizeForMatch(cleanCandTitle))
            val titleSubstringMatch = (cleanRecTitle.length >= 4 && cleanCandTitle.contains(cleanRecTitle)) ||
                (cleanCandTitle.length >= 4 && cleanRecTitle.contains(cleanCandTitle))
            if (titleOverlap < 0.50 && !titleSubstringMatch) return false

            val recArtistTokens = tokenizeForMatch(cleanRawArtist(recArtist).lowercase().trim())
            if (recArtistTokens.isNotEmpty() && titleOverlap < 0.85) {
                val candCombinedTokens = tokenizeForMatch("${candidate.artist} ${candidate.title}")
                if (tokenOverlapScore(recArtistTokens, candCombinedTokens) < 0.34) return false
            }
            return true
        }

        fun parseYouTubeSuggestResponse(rawBody: String): List<String> {
            val trimmed = rawBody.trim()
            if (trimmed.isBlank()) return emptyList()
            val jsonText = if (trimmed.startsWith("[")) trimmed else {
                val start = trimmed.indexOf('[')
                val end = trimmed.lastIndexOf(']')
                if (start in 0 until end) trimmed.substring(start, end + 1) else return emptyList()
            }
            return runCatching {
                val root = suggestJsonAdapter.fromJson(jsonText) as? List<*> ?: return@runCatching emptyList()
                val arr = root.getOrNull(1) as? List<*> ?: return@runCatching emptyList()
                buildList {
                    for (item in arr) {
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
                ((root["songs"] as? Map<*, *>)?.get("data") as? List<*>)?.take(5)?.forEach { item ->
                    val s = item as? Map<*, *> ?: return@forEach
                    val title = unescapeHtmlEntities((s["title"] as? String).orEmpty().trim())
                    val singers = unescapeHtmlEntities(((s["more_info"] as? Map<*, *>)?.get("primary_artists") as? String).orEmpty().trim())
                    if (title.isNotBlank()) out.add(if (singers.isNotBlank()) "$title - $singers" else title)
                }
                ((root["topquery"] as? Map<*, *>)?.get("data") as? List<*>)?.take(3)?.forEach { item ->
                    val q = item as? Map<*, *> ?: return@forEach
                    val title = unescapeHtmlEntities((q["title"] as? String).orEmpty().trim())
                    if (title.isNotBlank()) out.add(title)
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
                        if (track.isNotBlank()) add(if (artist.isNotBlank()) "$track - $artist" else track)
                    }
                }
            }.getOrDefault(emptyList())
        }

        fun mergeUniqueSuggestions(prefix: String, vararg lists: List<String>, limit: Int = 7): List<String> {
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
