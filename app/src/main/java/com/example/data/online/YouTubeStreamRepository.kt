package com.example.data.online

import com.example.data.local.TrackEntity
import com.example.player.PLAYBACK_HTTP_USER_AGENT
import com.example.player.StreamHeadersRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.internal.http.HttpMethod
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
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
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class ExtractedYouTubeAudio(
    val streamUrl: String,
    val userAgent: String,
    val formatLabel: String,
    val mimeType: String,
    val bitrateKbps: Int,
    val sampleRateHz: Int,
    val backupStreamUrls: List<String> = emptyList()
)

/**
 * Native YouTube search and audio extraction repository powered by NewPipeExtractor
 * with a custom OkHttpClient downloader (no backend server or API key required).
 */
class YouTubeStreamRepository(
    private val customOkHttpClient: OkHttpClient = defaultOkHttpClient(),
    private val cookieProvider: ((String) -> String?)? = null
) {
    private val downloader: NewPipeOkHttpDownloader by lazy {
        NewPipeOkHttpDownloader(customOkHttpClient, cookieProvider)
    }

    fun ensureInitialized() {
        if (initialized.get()) return
        synchronized(initLock) {
            if (!initialized.get()) {
                try {
                    NewPipe.init(
                        downloader,
                        Localization("id", "ID"),
                        ContentCountry("ID")
                    )
                    initialized.set(true)
                } catch (t: Throwable) {
                    android.util.Log.e("YouTubeStreamRepo", "NewPipe.init singleton guard caught: ${t.message}", t)
                    initialized.set(true)
                }
            }
        }
    }

    suspend fun searchTracks(query: String, limit: Int = 10): Result<OnlineSearchResultBundle> =
        withContext(Dispatchers.IO) {
            try {
                ensureInitialized()
                val effectiveQuery = query.trim().ifBlank { "trending music official audio" }
                val searchExtractor = ServiceList.YouTube.getSearchExtractor(effectiveQuery)
                searchExtractor.fetchPage()

                val items = searchExtractor.initialPage?.items.orEmpty()
                val tracks = mutableListOf<TrackEntity>()
                val playlists = mutableListOf<OnlinePlaylistSuggestion>()

                for (item in items) {
                    when (item) {
                        is StreamInfoItem -> {
                            if (tracks.size >= limit) continue
                            mapStreamInfoItemToTrack(item)?.let { tracks.add(it) }
                        }
                        is PlaylistInfoItem -> {
                            if (playlists.size >= 4) continue
                            mapPlaylistInfoItem(item)?.let { playlists.add(it) }
                        }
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

    suspend fun extractBestAudioStream(videoUrlOrId: String): Result<ExtractedYouTubeAudio> =
        withContext(Dispatchers.IO) {
            try {
                ensureInitialized()
                val watchUrl = toYouTubeWatchUrl(videoUrlOrId)
                    ?: return@withContext Result.failure(
                        IllegalArgumentException("Tautan video YouTube tidak valid.")
                    )

                val streamExtractor = ServiceList.YouTube.getStreamExtractor(watchUrl)
                streamExtractor.fetchPage()

                val audioStreams = streamExtractor.audioStreams
                if (audioStreams.isNullOrEmpty()) {
                    return@withContext Result.failure(
                        IllegalStateException("Daftar audioStreams YouTube kosong atau tidak tersedia untuk lagu ini.")
                    )
                }

                val validAudioStreams = audioStreams.filter { stream ->
                    val url = stream.content?.trim().orEmpty()
                    url.isNotBlank() && url.startsWith("http", ignoreCase = true)
                }

                if (validAudioStreams.isEmpty()) {
                    return@withContext Result.failure(
                        IllegalStateException("URL stream audio YouTube kosong atau tidak valid.")
                    )
                }

                val rankedStreams = selectRankedAudioStreams(validAudioStreams)
                val best = rankedStreams.firstOrNull()
                    ?: return@withContext Result.failure(
                        IllegalStateException("Stream audio YouTube belum tersedia untuk lagu ini. Coba pilih hasil lain.")
                    )

                val streamUrl = best.content.trim()
                val ua = inferUserAgentForExtractedStream(streamUrl)
                val isHls = best.deliveryMethod == DeliveryMethod.HLS ||
                    streamUrl.contains(".m3u8", ignoreCase = true)
                val cookies = cookieProvider?.invoke(streamUrl)
                StreamHeadersRegistry.registerHeaders(
                    url = streamUrl,
                    userAgent = ua,
                    referer = if (!cookies.isNullOrBlank()) "https://www.youtube.com/" else null,
                    origin = if (!cookies.isNullOrBlank()) "https://www.youtube.com" else null,
                    cookie = cookies
                )

                // Register backup audio streams (.m4a or .opus alternative codec)
                val backupUrls = mutableListOf<String>()
                for (backup in rankedStreams.drop(1)) {
                    val bUrl = backup.content?.trim().orEmpty()
                    if (bUrl.isNotBlank() && bUrl != streamUrl) {
                        val bUa = inferUserAgentForExtractedStream(bUrl)
                        StreamHeadersRegistry.registerHeaders(
                            url = bUrl,
                            userAgent = bUa,
                            referer = if (!cookies.isNullOrBlank()) "https://www.youtube.com/" else null,
                            origin = if (!cookies.isNullOrBlank()) "https://www.youtube.com" else null,
                            cookie = cookies
                        )
                        backupUrls.add(bUrl)
                    }
                }
                if (backupUrls.isNotEmpty()) {
                    com.example.player.BackupStreamRegistry.registerBackupStreams(streamUrl, backupUrls)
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
                        userAgent = ua,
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
                if (t is ExtractionException) {
                    android.util.Log.w(
                        "YouTubeStreamRepo",
                        "extractBestAudioStream recoverable (${t.javaClass.simpleName}): ${t.message}"
                    )
                } else {
                    android.util.Log.e("YouTubeStreamRepo", "extractBestAudioStream error: ${t.message}", t)
                }
                Result.failure(IllegalStateException(toFriendlyErrorMessage(t, isSearch = false), t))
            }
        }

    suspend fun loadPlaylistTracks(playlistUrlOrId: String, limit: Int = 15): Result<List<TrackEntity>> =
        withContext(Dispatchers.IO) {
            try {
                ensureInitialized()
                val clean = playlistUrlOrId.trim()
                val playlistUrl = if (clean.startsWith("http", ignoreCase = true)) {
                    clean
                } else {
                    "https://www.youtube.com/playlist?list=$clean"
                }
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
        if (durationSec <= 0L) return null // Skip live streams or invalid durations

        val title = item.name?.trim().orEmpty().ifBlank { return null }
        val artist = item.uploaderName?.trim().orEmpty().ifBlank { "Artis Online" }
        val highestThumb = item.thumbnails
            .orEmpty()
            .filter { !it.url.isNullOrBlank() }
            .maxByOrNull { it.width.coerceAtLeast(0) * it.height.coerceAtLeast(0) }
            ?.url
            ?.replace("http://", "https://")
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        return TrackEntity(
            uriString = "enbees://youtube/$videoId",
            title = title,
            artist = artist,
            album = "YouTube",
            durationMs = durationSec * 1000L,
            folderName = "ONLINE:${OnlinePlatform.YOUTUBE.name}",
            filePath = highestThumb,
            mimeType = "audio/mp4",
            formatLabel = "AAC",
            sampleRateHz = 44100,
            bitDepth = 16,
            bitrateKbps = 128,
            channels = 2,
            fileSizeBytes = 0L,
            isLossless = false,
            isHiRes = false
        )
    }

    private fun mapPlaylistInfoItem(item: PlaylistInfoItem): OnlinePlaylistSuggestion? {
        val rawUrl = item.url?.trim().orEmpty()
        val listId = Regex("""[?&]list=([^&]+)""").find(rawUrl)?.groupValues?.getOrNull(1)
            ?: rawUrl.takeIf { it.isNotBlank() }
            ?: return null
        val title = item.name?.trim().orEmpty().ifBlank { return null }
        val creator = item.uploaderName?.trim().orEmpty().ifBlank { "Koleksi Pilihan" }
        val thumb = item.thumbnails
            .orEmpty()
            .filter { !it.url.isNullOrBlank() }
            .maxByOrNull { it.width.coerceAtLeast(0) * it.height.coerceAtLeast(0) }
            ?.url
            ?.replace("http://", "https://")
            .orEmpty()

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
        private val cookieProvider: ((String) -> String?)? = null
    ) : Downloader() {

        @Throws(IOException::class, ReCaptchaException::class)
        override fun execute(request: Request): Response {
            val httpMethod = request.httpMethod()
            val url = request.url()
            val headers = request.headers()
            val dataToSend = request.dataToSend()

            val requestBody: RequestBody? = when {
                dataToSend != null -> dataToSend.toRequestBody(null)
                HttpMethod.requiresRequestBody(httpMethod) -> ByteArray(0).toRequestBody(null)
                else -> null
            }

            val builder = okhttp3.Request.Builder()
                .url(url)
                .method(httpMethod, requestBody)

            var hasUserAgent = false
            var hasAcceptLanguage = false
            var hasCookie = false
            var hasAuthorization = false
            var clientNameHeader: String? = null
            for ((headerName, headerValues) in headers) {
                if (headerName.equals("User-Agent", ignoreCase = true)) {
                    hasUserAgent = true
                }
                if (headerName.equals("Accept-Language", ignoreCase = true)) {
                    hasAcceptLanguage = true
                }
                if (headerName.equals("Cookie", ignoreCase = true)) {
                    hasCookie = true
                }
                if (headerName.equals("Authorization", ignoreCase = true)) {
                    hasAuthorization = true
                }
                if (headerName.equals("X-YouTube-Client-Name", ignoreCase = true)) {
                    clientNameHeader = headerValues.firstOrNull()?.trim()
                }
                for (value in headerValues) {
                    builder.addHeader(headerName, value)
                }
            }

            if (!hasUserAgent) {
                builder.header("User-Agent", NEWPIPE_DESKTOP_USER_AGENT)
            }
            if (!hasAcceptLanguage) {
                val loc = request.localization()
                val lang = loc?.localizationCode ?: "id-ID"
                builder.header("Accept-Language", "$lang,en;q=0.8")
            }
            val isAppClientRequest = clientNameHeader != null &&
                clientNameHeader in setOf("3", "5", "14", "21", "28", "29", "30")
            val isWebClientRequest = !isAppClientRequest

            if (isWebClientRequest && YouTubeAuthHelper.isYouTubeApiHost(url)) {
                val cookies = cookieProvider?.invoke(url)?.takeIf { it.isNotBlank() }
                if (cookies != null) {
                    if (!hasCookie) {
                        builder.header("Cookie", cookies)
                    }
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

            client.newCall(builder.build()).execute().use { okResponse ->
                if (okResponse.code == 429) {
                    throw ReCaptchaException("reCaptcha Challenge requested", url)
                }
                val bodyString = okResponse.body?.string().orEmpty()
                return Response(
                    okResponse.code,
                    okResponse.message,
                    okResponse.headers.toMultimap(),
                    bodyString,
                    okResponse.request.url.toString()
                )
            }
        }
    }

    companion object {
        private const val NEWPIPE_DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; rv:128.0) Gecko/20100101 Firefox/128.0"

        private val initialized = AtomicBoolean(false)
        private val initLock = Any()

        fun defaultOkHttpClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(18, TimeUnit.SECONDS)
                .writeTimeout(12, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }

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
            val watchMatch = Regex("""[?&]v=([A-Za-z0-9_-]{6,})""").find(trimmed)?.groupValues?.getOrNull(1)
            if (!watchMatch.isNullOrBlank()) return watchMatch
            val shortMatch = Regex("""youtu\.be/([A-Za-z0-9_-]{6,})""").find(trimmed)?.groupValues?.getOrNull(1)
            if (!shortMatch.isNullOrBlank()) return shortMatch
            val shortsMatch = Regex("""/(?:shorts|embed|live)/([A-Za-z0-9_-]{6,})""").find(trimmed)?.groupValues?.getOrNull(1)
            if (!shortsMatch.isNullOrBlank()) return shortsMatch
            return null
        }

        fun selectRankedAudioStreams(audioStreams: List<AudioStream>): List<AudioStream> {
            val progressive = audioStreams
                .filter { stream ->
                    val url = stream.content?.trim().orEmpty()
                    val isDirectHttp = stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP || stream.isUrl
                    isDirectHttp &&
                        url.startsWith("http", ignoreCase = true) &&
                        !url.contains(".m3u8", ignoreCase = true)
                }
                .sortedWith(
                    compareByDescending<AudioStream> { streamBitrateKbps(it) }
                        .thenByDescending { streamCodecCompatibilityPriority(it.format) }
                )

            val hls = audioStreams
                .filter { stream ->
                    val url = stream.content?.trim().orEmpty()
                    (stream.deliveryMethod == DeliveryMethod.HLS || url.contains(".m3u8", ignoreCase = true)) &&
                        url.startsWith("http", ignoreCase = true)
                }
                .sortedWith(
                    compareByDescending<AudioStream> { streamBitrateKbps(it) }
                        .thenByDescending { streamCodecCompatibilityPriority(it.format) }
                )

            val allSorted = progressive + hls
            if (allSorted.isEmpty()) return emptyList()

            val primary = allSorted.first()
            val isPrimaryM4a = primary.format == MediaFormat.M4A || primary.format == MediaFormat.MPEG_4

            // Alternate codec preference: if primary is .m4a, prefer .opus backup; if primary is .opus, prefer .m4a backup
            val alternativeCodecStream = allSorted.firstOrNull { candidate ->
                if (candidate.content == primary.content) return@firstOrNull false
                val isCandidateM4a = candidate.format == MediaFormat.M4A || candidate.format == MediaFormat.MPEG_4
                val isCandidateOpus = candidate.format == MediaFormat.WEBMA_OPUS ||
                    candidate.format == MediaFormat.OPUS ||
                    candidate.format == MediaFormat.WEBMA
                if (isPrimaryM4a) isCandidateOpus else isCandidateM4a
            }

            val remaining = allSorted.filter {
                it.content != primary.content && it.content != alternativeCodecStream?.content
            }

            return buildList {
                add(primary)
                if (alternativeCodecStream != null) {
                    add(alternativeCodecStream)
                }
                addAll(remaining)
            }
        }

        fun selectHighestBitrateAudioStream(audioStreams: List<AudioStream>): AudioStream? {
            return selectRankedAudioStreams(audioStreams).firstOrNull()
        }

        private fun streamBitrateKbps(stream: AudioStream): Int {
            val avg = stream.averageBitrate
            val raw = stream.bitrate
            val best = maxOf(avg, raw)
            return if (best > 1_000) best / 1_000 else best
        }

        private fun streamCodecCompatibilityPriority(format: MediaFormat?): Int = when (format) {
            MediaFormat.M4A, MediaFormat.MPEG_4 -> 3
            MediaFormat.WEBMA_OPUS, MediaFormat.OPUS, MediaFormat.WEBMA -> 2
            MediaFormat.MP3 -> 1
            else -> 0
        }

        fun inferUserAgentForExtractedStream(streamUrl: String): String {
            val clientTag = Regex("""[?&]c=([^&]+)""", RegexOption.IGNORE_CASE)
                .find(streamUrl)?.groupValues?.getOrNull(1)?.uppercase()
            return when (clientTag) {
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

        fun toFriendlyErrorMessage(error: Throwable, isSearch: Boolean): String {
            return when (error) {
                is AgeRestrictedContentException ->
                    "Video YouTube dibatasi usia dan tidak dapat diputar."
                is GeographicRestrictionException ->
                    "Lagu YouTube ini dibatasi di wilayah Anda."
                is PrivateContentException ->
                    "Konten YouTube bersifat pribadi atau telah dihapus."
                is PaidContentException ->
                    "Konten YouTube ini memerlukan akses berbayar."
                is ContentNotAvailableException -> {
                    val msg = error.message.orEmpty()
                    if (msg.contains("bot", ignoreCase = true) ||
                        msg.contains("sign in", ignoreCase = true) ||
                        msg.contains("login", ignoreCase = true) ||
                        msg.contains("confirm", ignoreCase = true)
                    ) {
                        "YouTube temporarily requested verification. Switching to alternate stream recovery..."
                    } else {
                        "YouTube video is unavailable or removed."
                    }
                }
                is ReCaptchaException ->
                    "YouTube membatasi permintaan sementara (CAPTCHA). Coba lagi sebentar atau pilih sumber lain."
                is UnknownHostException,
                is SocketTimeoutException,
                is IOException ->
                    if (isSearch) {
                        "Koneksi jaringan bermasalah saat mencari lagu online. Periksa internet Anda."
                    } else {
                        "Gagal memuat audio karena koneksi jaringan bermasalah. Coba lagi."
                    }
                is ExtractionException ->
                    if (isSearch) {
                        "Gagal membaca daftar lagu dari YouTube. Coba ulangi pencarian."
                    } else {
                        "Gagal mengekstrak stream audio YouTube untuk lagu ini. Coba pilih hasil lain."
                    }
                else ->
                    if (isSearch) {
                        "Pencarian YouTube sedang terganggu. Coba lagi atau gunakan hasil platform lain."
                    } else {
                        "Audio tidak dapat dimuat saat ini. Silakan pilih lagu lain."
                    }
            }
        }
    }
}
