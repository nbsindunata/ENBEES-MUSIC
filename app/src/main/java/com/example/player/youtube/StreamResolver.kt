package com.example.player.youtube

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.internal.http.HttpMethod
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request as NewPipeRequest
import org.schabi.newpipe.extractor.downloader.Response as NewPipeResponse
import org.schabi.newpipe.extractor.exceptions.AccountTerminatedException
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SoundCloudGoPlusContentException
import org.schabi.newpipe.extractor.exceptions.UnsupportedContentInCountryException
import org.schabi.newpipe.extractor.exceptions.YoutubeMusicPremiumContentException
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class PermanentlyUnplayableException(
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

data class ResolvedYouTubeStream(
    val videoId: String,
    val url: String,
    val mimeType: String,
    val formatLabel: String,
    val bitrateKbps: Int,
    val sampleRateHz: Int,
    val headers: Map<String, String>,
    val source: Source,
    val isLiveHls: Boolean = false,
    val backupUrls: List<String> = emptyList(),
    val profileId: String? = null
) {
    enum class Source {
        INNERTUBEX,
        NEWPIPE,
        NEWPIPE_LIVE_HLS
    }
}

enum class ProbeResult {
    OK,
    REFUSED,
    UNREACHABLE
}

/**
 * Orchestrates YouTube stream resolution with:
 * - Primary engine: [InnerTubeXResolver] (`v0.13.2`, anonymous Stage 1)
 * - Fallback engine: `NewPipeExtractor v0.26.3` (direct `getStreamExtractor` + `audioStreams`)
 * - 20-min `recent` cache (max 32), 10-min `unplayable` cache, and in-flight coalescing
 * - Mandatory CDN `probe(url)` starting at offset 1 MiB when `clen > 1 MiB + 16 KB`
 */
class StreamResolver(
    context: Context? = null,
    private val sharedOkHttpClient: OkHttpClient = SharedYouTubeHttpClient.instance,
    private val innerTubeXResolver: InnerTubeXResolver? = context?.let { InnerTubeXResolver.getInstance(it) },
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private data class CacheKey(
        val videoId: String,
        val maxKbps: Int,
        val requireM4a: Boolean
    )

    private data class CachedStreamEntry(
        val stream: ResolvedYouTubeStream,
        val cachedAtMs: Long,
        val maxKbps: Int,
        val requireM4a: Boolean
    )

    private val resolverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val cacheLock = Any()
    private val recent = object : LinkedHashMap<String, CachedStreamEntry>(MAX_RECENT_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedStreamEntry>?): Boolean {
            return size > MAX_RECENT_ENTRIES
        }
    }
    private val unplayable = ConcurrentHashMap<String, Pair<Long, String>>()
    private val inFlight = ConcurrentHashMap<CacheKey, Deferred<ResolvedYouTubeStream>>()

    private val extractionGate = Mutex()
    private val jsPlayerMutex = Mutex()

    // Last profile whose CDN probe passed, and when. When the same
    // profile extracts again soon after, probing again is a redundant
    // round-trip before ExoPlayer opens the same host; playback refusal
    // handling still self-heals if the URL is rejected anyway.
    @Volatile private var lastProbeOkProfileId: String? = null
    @Volatile private var lastProbeOkAtMs: Long = 0L

    private val probeClient: OkHttpClient by lazy {
        sharedOkHttpClient.newBuilder()
            .callTimeout(3, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val extractorClient: OkHttpClient by lazy {
        sharedOkHttpClient.newBuilder()
            .connectionPool(ConnectionPool(4, 30, TimeUnit.SECONDS))
            .pingInterval(5, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val newPipeDownloader by lazy {
        StreamResolverOkHttpDownloader(extractorClient)
    }

    fun mediaHeadersFor(url: String): Map<String, String> {
        innerTubeXResolver?.headersFor(url)?.takeIf { it.isNotEmpty() }?.let { minted ->
            return minted.filterKeys { k ->
                !k.equals("Cookie", ignoreCase = true) && !k.equals("Authorization", ignoreCase = true)
            }
        }
        return PlayerClient.forStreamUrl(url).mediaHeaders()
    }

    fun onPlaybackRefused(url: String, responseCode: Int) {
        if (responseCode !in REFUSED_HTTP_CODES) return
        if (!PlayerClient.isGoogleVideoUrl(url)) return
        lastProbeOkProfileId = null
        lastProbeOkAtMs = 0L

        innerTubeXResolver?.onRefused(url)
        synchronized(cacheLock) {
            val iter = recent.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                if (entry.value.stream.url == url) {
                    iter.remove()
                }
            }
        }
    }

    fun probe(url: String): ProbeResult {
        val probeStart = SystemClock.elapsedRealtime()
        val client = PlayerClient.extractClientNameParam(url) ?: "-"
        if (!url.startsWith("http", ignoreCase = true)) {
            Log.w(SPEED_TAG, "[PROBE] result=REFUSED httpCode=-1 durMs=0 client=$client reason=non_http")
            return ProbeResult.REFUSED
        }
        val rangeHeader = buildProbeRangeHeader(url)
        val headers = mediaHeadersFor(url)
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Range", rangeHeader)
            .get()
        headers.forEach { (k, v) ->
            if (!k.equals("Range", ignoreCase = true)) {
                reqBuilder.header(k, v)
            }
        }

        var httpCode = -1
        var reason = ""
        val result = try {
            probeClient.newCall(reqBuilder.build()).execute().use { resp ->
                httpCode = resp.code
                if (httpCode in REFUSED_HTTP_CODES) {
                    reason = "refused_http"
                    ProbeResult.REFUSED
                } else if (httpCode != 416 && !resp.isSuccessful) {
                    reason = "http_error"
                    ProbeResult.UNREACHABLE
                } else {
                    val contentType = resp.header("Content-Type").orEmpty().trim().lowercase(Locale.US)
                    if (httpCode != 416 && contentType.isNotEmpty() && !contentType.startsWith("audio/")) {
                        reason = "non_audio_ct:$contentType"
                        ProbeResult.REFUSED
                    } else if (httpCode == 416) {
                        ProbeResult.OK
                    } else {
                        val body = resp.body
                        val hasProbeBytes = if (body != null) {
                            runCatching { body.source().request(PROBE_BYTES) }.getOrDefault(false)
                        } else {
                            false
                        }
                        if (body != null && (hasProbeBytes || body.contentLength() in 1L..PROBE_BYTES)) {
                            ProbeResult.OK
                        } else {
                            reason = "empty_body"
                            ProbeResult.UNREACHABLE
                        }
                    }
                }
            }
        } catch (ioe: IOException) {
            reason = "${ioe.javaClass.simpleName}:${ioe.message}"
            ProbeResult.UNREACHABLE
        } catch (le: LinkageError) {
            reason = "${le.javaClass.simpleName}:${le.message}"
            ProbeResult.UNREACHABLE
        }

        val probeMs = (SystemClock.elapsedRealtime() - probeStart).coerceAtLeast(0L)
        val suffix = if (reason.isNotBlank()) " reason=$reason" else ""
        Log.i(SPEED_TAG, "[PROBE] result=${result.name} httpCode=$httpCode durMs=$probeMs client=$client$suffix")
        return result
    }

    @Throws(IOException::class)
    suspend fun resolve(
        videoId: String,
        maxKbps: Int = Int.MAX_VALUE,
        requireM4a: Boolean = false
    ): ResolvedYouTubeStream {
        val cleanId = videoId.trim()
        if (cleanId.isBlank()) {
            throw PermanentlyUnplayableException("ID video YouTube tidak valid.")
        }

        val resolveStartMs = SystemClock.elapsedRealtime()
        markResolveStart(cleanId, resolveStartMs)
        Log.i(SPEED_TAG, "[RESOLVE_START] videoId=$cleanId t=$resolveStartMs maxKbps=$maxKbps requireM4a=$requireM4a")

        // 1. Check recent cache (TTL 20 min, max 32 entries)
        getCachedStream(cleanId, maxKbps, requireM4a)?.let { cached ->
            val cacheDurMs = (SystemClock.elapsedRealtime() - resolveStartMs).coerceAtLeast(0L)
            Log.i(SPEED_TAG, "[RESOLVE_START] cache_hit videoId=$cleanId source=${cached.source} durMs=$cacheDurMs")
            return cached
        }

        // 2. Check unplayable cache (TTL 10 min)
        checkUnplayable(cleanId)?.let { reason ->
            Log.w(SPEED_TAG, "[RESOLVE_START] unplayable_cache_hit videoId=$cleanId reason=$reason")
            throw PermanentlyUnplayableException(reason)
        }

        // 3. Coalesce parallel requests for the same key using CoroutineStart.LAZY + invokeOnCompletion
        val key = CacheKey(cleanId, maxKbps, requireM4a)
        while (true) {
            val existing = inFlight[key]
            if (existing != null) {
                return existing.await()
            }
            val created = resolverScope.async(start = CoroutineStart.LAZY) {
                resolveUncached(cleanId, maxKbps, requireM4a)
            }
            val race = inFlight.putIfAbsent(key, created)
            if (race != null) {
                created.cancel()
                return race.await()
            }
            created.invokeOnCompletion {
                inFlight.remove(key, created)
            }
            created.start()
            return created.await()
        }
    }

    private suspend fun resolveUncached(
        videoId: String,
        maxKbps: Int,
        requireM4a: Boolean
    ): ResolvedYouTubeStream {
        var lastError: Throwable? = null

        // 4. Primary engine: InnerTubeXResolver (up to 3 attempts)
        if (innerTubeXResolver != null) {
            val skipClients = mutableSetOf<String>()
            for (attempt in 1..MAX_RESOLVE_ATTEMPTS) {
                val itxStart = SystemClock.elapsedRealtime()
                try {
                    val extracted = innerTubeXResolver.extract(
                        videoId = videoId,
                        maxKbps = maxKbps,
                        skipClients = skipClients,
                        requireM4a = requireM4a
                    )
                    val itxMs = (SystemClock.elapsedRealtime() - itxStart).coerceAtLeast(0L)
                    if (extracted == null) {
                        Log.w(SPEED_TAG, "[ITX] attempt=$attempt videoId=$videoId profileId=- durMs=$itxMs result=null")
                        continue
                    }

                    val url = extracted.audioUrl.trim()
                    Log.i(
                        SPEED_TAG,
                        "[ITX] attempt=$attempt videoId=$videoId profileId=${extracted.profileId} " +
                            "durMs=$itxMs result=extracted client=${PlayerClient.extractClientNameParam(url) ?: "-"}"
                    )
                    if (isLiveStreamUrl(url)) {
                        // 5. Live stream -> fetch HLS manifest URL via NewPipe
                        val npStart = SystemClock.elapsedRealtime()
                        Log.i(SPEED_TAG, "[NEWPIPE] live_hls_called videoId=$videoId")
                        val liveStream = extractLiveHlsViaNewPipe(videoId)
                        val npMs = (SystemClock.elapsedRealtime() - npStart).coerceAtLeast(0L)
                        Log.i(SPEED_TAG, "[NEWPIPE] live_hls_done videoId=$videoId durMs=$npMs success=${liveStream != null}")
                        if (liveStream != null) {
                            putCachedStream(videoId, liveStream, maxKbps, requireM4a)
                            return liveStream
                        }
                        skipClients.add(extracted.profileId)
                        continue
                    }

                    val skipProbe = extracted.profileId == lastProbeOkProfileId &&
                        SystemClock.elapsedRealtime() - lastProbeOkAtMs < PROBE_SKIP_WINDOW_MS
                    if (skipProbe) {
                        Log.i(
                            SPEED_TAG,
                            "[PROBE] result=SKIPPED profile=${extracted.profileId} reason=recent_ok"
                        )
                    }
                    val probeResult = if (skipProbe) {
                        ProbeResult.OK
                    } else {
                        withContext(Dispatchers.IO) { probe(url) }
                    }
                    when (probeResult) {
                        ProbeResult.OK -> {
                            lastProbeOkProfileId = extracted.profileId
                            lastProbeOkAtMs = SystemClock.elapsedRealtime()
                            val mime = extracted.mimeType?.ifBlank { "audio/mp4" } ?: "audio/mp4"
                            val isOpus = mime.contains("webm", true) || mime.contains("opus", true)
                            val kbps = (extracted.bitrate ?: 128_000).let { if (it > 1_000) it / 1_000 else it }.coerceIn(48, 512)
                            val resolved = ResolvedYouTubeStream(
                                videoId = videoId,
                                url = url,
                                mimeType = if (isOpus) "audio/webm" else "audio/mp4",
                                formatLabel = if (isOpus) "OPUS" else "AAC",
                                bitrateKbps = kbps,
                                sampleRateHz = extracted.sampleRate ?: if (isOpus) 48_000 else 44_100,
                                headers = mediaHeadersFor(url),
                                source = ResolvedYouTubeStream.Source.INNERTUBEX,
                                profileId = extracted.profileId
                            )
                            putCachedStream(videoId, resolved, maxKbps, requireM4a)
                            return resolved
                        }
                        ProbeResult.REFUSED -> {
                            innerTubeXResolver.onRefused(url)
                            skipClients.add(extracted.profileId)
                        }
                        ProbeResult.UNREACHABLE -> {
                            skipClients.add(extracted.profileId)
                        }
                    }
                } catch (ce: CancellationException) {
                    val itxMs = (SystemClock.elapsedRealtime() - itxStart).coerceAtLeast(0L)
                    Log.w(SPEED_TAG, "[ITX] attempt=$attempt videoId=$videoId profileId=- durMs=$itxMs result=cancelled")
                    throw ce
                } catch (pue: PermanentlyUnplayableException) {
                    val itxMs = (SystemClock.elapsedRealtime() - itxStart).coerceAtLeast(0L)
                    Log.w(SPEED_TAG, "[ITX] attempt=$attempt videoId=$videoId profileId=- durMs=$itxMs error=Permanent:${pue.message}")
                    markUnplayable(videoId, pue.message ?: "Konten YouTube tidak dapat diputar.")
                    throw pue
                } catch (le: LinkageError) {
                    val itxMs = (SystemClock.elapsedRealtime() - itxStart).coerceAtLeast(0L)
                    Log.w(SPEED_TAG, "[ITX] attempt=$attempt videoId=$videoId profileId=- durMs=$itxMs error=LinkageError:${le.message}")
                    lastError = IOException("InnerTubeX linkage error", le)
                    break
                } catch (t: Throwable) {
                    val itxMs = (SystemClock.elapsedRealtime() - itxStart).coerceAtLeast(0L)
                    Log.w(SPEED_TAG, "[ITX] attempt=$attempt videoId=$videoId profileId=- durMs=$itxMs error=${t.javaClass.simpleName}:${t.message}")
                    lastError = t
                    if (isPermanentFailure(t)) {
                        val msg = t.message ?: "Konten YouTube tidak dapat diputar."
                        markUnplayable(videoId, msg)
                        throw PermanentlyUnplayableException(msg, t)
                    }
                    Log.w(TAG, "InnerTubeX attempt $attempt failed for $videoId: ${t.message}")
                }
            }
        }

        // 6. Fallback engine: NewPipeExtractor (up to 3 attempts, backoff 1000L * attempt)
        for (attempt in 1..MAX_RESOLVE_ATTEMPTS) {
            val npStart = SystemClock.elapsedRealtime()
            Log.i(SPEED_TAG, "[NEWPIPE] called attempt=$attempt videoId=$videoId")
            try {
                val resolved = extractStreamViaNewPipe(videoId, maxKbps, requireM4a)
                val npMs = (SystemClock.elapsedRealtime() - npStart).coerceAtLeast(0L)
                Log.i(
                    SPEED_TAG,
                    "[NEWPIPE] done attempt=$attempt videoId=$videoId durMs=$npMs success=${resolved != null} " +
                        "source=${resolved?.source ?: "-"}"
                )
                if (resolved != null) {
                    putCachedStream(videoId, resolved, maxKbps, requireM4a)
                    return resolved
                }
            } catch (ce: CancellationException) {
                val npMs = (SystemClock.elapsedRealtime() - npStart).coerceAtLeast(0L)
                Log.w(SPEED_TAG, "[NEWPIPE] cancelled attempt=$attempt videoId=$videoId durMs=$npMs")
                throw ce
            } catch (pue: PermanentlyUnplayableException) {
                val npMs = (SystemClock.elapsedRealtime() - npStart).coerceAtLeast(0L)
                Log.w(SPEED_TAG, "[NEWPIPE] error attempt=$attempt videoId=$videoId durMs=$npMs err=Permanent:${pue.message}")
                markUnplayable(videoId, pue.message ?: "Konten YouTube tidak dapat diputar.")
                throw pue
            } catch (le: LinkageError) {
                val npMs = (SystemClock.elapsedRealtime() - npStart).coerceAtLeast(0L)
                Log.w(SPEED_TAG, "[NEWPIPE] error attempt=$attempt videoId=$videoId durMs=$npMs err=LinkageError:${le.message}")
                val ioe = IOException("NewPipe linkage error", le)
                lastError = ioe
                break
            } catch (t: Throwable) {
                val npMs = (SystemClock.elapsedRealtime() - npStart).coerceAtLeast(0L)
                Log.w(SPEED_TAG, "[NEWPIPE] error attempt=$attempt videoId=$videoId durMs=$npMs err=${t.javaClass.simpleName}:${t.message}")
                lastError = t
                if (isPermanentFailure(t)) {
                    val msg = t.message ?: "Konten YouTube tidak dapat diputar."
                    markUnplayable(videoId, msg)
                    throw PermanentlyUnplayableException(msg, t)
                }
                Log.w(TAG, "NewPipe attempt $attempt failed for $videoId: ${t.message}")
            }
            if (attempt < MAX_RESOLVE_ATTEMPTS) {
                delay(350L * attempt)
            }
        }

        throw (lastError as? IOException)
            ?: IOException(lastError?.message ?: "Tidak dapat memuat stream audio YouTube.", lastError)
    }

    private fun ensureNewPipeReady() {
        if (newPipeInitialized.get()) return
        synchronized(newPipeInitLock) {
            if (newPipeInitialized.get()) return
            val deviceLocale = Locale.getDefault()
            val loc = Localization(
                deviceLocale.language.ifBlank { "id" },
                deviceLocale.country.ifBlank { "ID" }
            )
            NewPipe.init(newPipeDownloader, loc)
            newPipeInitialized.set(true)
        }
    }

    private suspend fun extractLiveHlsViaNewPipe(videoId: String): ResolvedYouTubeStream? =
        extractionGate.withLock {
            withContext(Dispatchers.IO) {
                try {
                    ensureNewPipeReady()
                    val extractor = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$videoId")
                    jsPlayerMutex.withLock {
                        extractor.fetchPage()
                    }
                    val hlsUrl = extractor.hlsUrl?.trim().orEmpty()
                    if (!hlsUrl.startsWith("http", ignoreCase = true)) return@withContext null
                    ResolvedYouTubeStream(
                        videoId = videoId,
                        url = hlsUrl,
                        mimeType = "application/x-mpegURL",
                        formatLabel = "HLS",
                        bitrateKbps = 128,
                        sampleRateHz = 44_100,
                        headers = PlayerClient.forStreamUrl(hlsUrl).mediaHeaders(),
                        source = ResolvedYouTubeStream.Source.NEWPIPE_LIVE_HLS,
                        isLiveHls = true
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (le: LinkageError) {
                    throw IOException("NewPipe HLS linkage failure", le)
                } catch (t: Throwable) {
                    if (isPermanentFailure(t)) {
                        throw PermanentlyUnplayableException(t.message ?: "Siaran langsung tidak tersedia.", t)
                    }
                    null
                }
            }
        }

    private suspend fun extractStreamViaNewPipe(
        videoId: String,
        maxKbps: Int,
        requireM4a: Boolean
    ): ResolvedYouTubeStream? = extractionGate.withLock {
        withContext(Dispatchers.IO) {
            ensureNewPipeReady()
            val watchUrl = "https://www.youtube.com/watch?v=$videoId"
            val extractor = ServiceList.YouTube.getStreamExtractor(watchUrl)
            try {
                // Guard YoutubeJavaScriptPlayerManager operations without calling clearAllCaches()
                jsPlayerMutex.withLock {
                    extractor.fetchPage()
                }
            } catch (le: LinkageError) {
                throw IOException("NewPipe extractor linkage error", le)
            }

            val hlsUrl = extractor.hlsUrl?.trim().orEmpty()
            val progressiveStreams = extractor.audioStreams.orEmpty().filter { stream ->
                stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                    !stream.content.isNullOrBlank() &&
                    stream.content.trim().startsWith("http", ignoreCase = true)
            }

            if (progressiveStreams.isEmpty()) {
                if (hlsUrl.startsWith("http", ignoreCase = true)) {
                    return@withContext ResolvedYouTubeStream(
                        videoId = videoId,
                        url = hlsUrl,
                        mimeType = "application/x-mpegURL",
                        formatLabel = "HLS",
                        bitrateKbps = 128,
                        sampleRateHz = 44_100,
                        headers = PlayerClient.forStreamUrl(hlsUrl).mediaHeaders(),
                        source = ResolvedYouTubeStream.Source.NEWPIPE_LIVE_HLS,
                        isLiveHls = true
                    )
                }
                return@withContext null
            }

            val ordered = selectNewPipeAudioStreams(progressiveStreams, maxKbps, requireM4a)

            for ((candidateIndex, candidate) in ordered.withIndex()) {
                val url = candidate.content.trim()
                if (isLiveStreamUrl(url) && hlsUrl.startsWith("http", ignoreCase = true)) {
                    return@withContext ResolvedYouTubeStream(
                        videoId = videoId,
                        url = hlsUrl,
                        mimeType = "application/x-mpegURL",
                        formatLabel = "HLS",
                        bitrateKbps = 128,
                        sampleRateHz = 44_100,
                        headers = PlayerClient.forStreamUrl(hlsUrl).mediaHeaders(),
                        source = ResolvedYouTubeStream.Source.NEWPIPE_LIVE_HLS,
                        isLiveHls = true
                    )
                }

                val probeStatus = probe(url)
                if (probeStatus != ProbeResult.OK) continue

                val isOpusWebm = candidate.format == MediaFormat.WEBMA_OPUS
                val kbps = streamBitrateKbps(candidate).coerceIn(48, 512)
                // First playable candidate wins immediately. Probing the
                // rest only delayed playback; they ride along as unprobed
                // backups for the self-healing path.
                val backups = ordered.drop(candidateIndex + 1)
                    .map { it.content.trim() }
                    .filter { it.startsWith("http", ignoreCase = true) && it != url }
                    .distinct()
                return@withContext ResolvedYouTubeStream(
                    videoId = videoId,
                    url = url,
                    mimeType = if (isOpusWebm) "audio/webm" else "audio/mp4",
                    formatLabel = if (isOpusWebm) "OPUS" else "AAC",
                    bitrateKbps = kbps,
                    sampleRateHz = if (isOpusWebm) 48_000 else 44_100,
                    headers = PlayerClient.forStreamUrl(url).mediaHeaders(),
                    source = ResolvedYouTubeStream.Source.NEWPIPE,
                    backupUrls = backups
                )
            }

            null
        }
    }

    private fun getCachedStream(videoId: String, maxKbps: Int, requireM4a: Boolean): ResolvedYouTubeStream? {
        synchronized(cacheLock) {
            val entry = recent[videoId] ?: return null
            if (clockMs() - entry.cachedAtMs >= RECENT_TTL_MS) {
                recent.remove(videoId)
                return null
            }
            if (entry.requireM4a != requireM4a && requireM4a && !entry.stream.mimeType.equals("audio/mp4", true)) {
                return null
            }
            if (entry.stream.bitrateKbps > maxKbps) {
                return null
            }
            return entry.stream
        }
    }

    private fun putCachedStream(
        videoId: String,
        stream: ResolvedYouTubeStream,
        maxKbps: Int,
        requireM4a: Boolean
    ) {
        synchronized(cacheLock) {
            recent[videoId] = CachedStreamEntry(
                stream = stream,
                cachedAtMs = clockMs(),
                maxKbps = maxKbps,
                requireM4a = requireM4a
            )
        }
    }

    private fun checkUnplayable(videoId: String): String? {
        val pair = unplayable[videoId] ?: return null
        if (clockMs() >= pair.first) {
            unplayable.remove(videoId, pair)
            return null
        }
        return pair.second
    }

    private fun markUnplayable(videoId: String, reason: String) {
        unplayable[videoId] = (clockMs() + UNPLAYABLE_TTL_MS) to reason
    }

    private class StreamResolverOkHttpDownloader(
        private val client: OkHttpClient
    ) : Downloader() {
        @Throws(IOException::class, ReCaptchaException::class)
        override fun execute(request: NewPipeRequest): NewPipeResponse {
            val url = request.url()
            // Short-circuit /youtubei/v1/next directly with HTTP 200 and minimal >=50 char JSON
            if (url.contains("/youtubei/v1/next", ignoreCase = true)) {
                return NewPipeResponse(
                    200,
                    "OK",
                    mapOf("Content-Type" to listOf("application/json; charset=UTF-8")),
                    EMPTY_NEXT_RESPONSE_JSON,
                    url
                )
            }

            val httpMethod = request.httpMethod()
            val dataToSend = request.dataToSend()
            val body: RequestBody? = when {
                dataToSend != null -> dataToSend.toRequestBody("application/json; charset=utf-8".toMediaType())
                HttpMethod.requiresRequestBody(httpMethod) -> ByteArray(0).toRequestBody(null)
                else -> null
            }

            val reqBuilder = Request.Builder().url(url).method(httpMethod, body)
            var hasUa = false
            for ((name, values) in request.headers()) {
                if (name.equals("User-Agent", ignoreCase = true)) hasUa = true
                for (value in values) reqBuilder.addHeader(name, value)
            }
            if (!hasUa) {
                reqBuilder.header("User-Agent", PlayerClient.CHROME_141_UA)
            }

            val okResp = try {
                client.newCall(reqBuilder.build()).execute()
            } catch (le: LinkageError) {
                throw IOException("OkHttp linkage failure in NewPipe downloader", le)
            }
            okResp.use { resp ->
                if (resp.code == 429) {
                    throw ReCaptchaException("reCaptcha challenge (HTTP 429)", url)
                }
                return NewPipeResponse(
                    resp.code,
                    resp.message,
                    resp.headers.toMultimap(),
                    resp.body?.string().orEmpty(),
                    resp.request.url.toString()
                )
            }
        }
    }

    companion object {
        private const val TAG = "StreamResolver"
        internal const val SPEED_TAG = "ENBEES_SPEED"
        private const val MAX_RECENT_ENTRIES = 32
        private const val RECENT_TTL_MS = 20L * 60_000L
        private const val UNPLAYABLE_TTL_MS = 10L * 60_000L
        private const val MAX_RESOLVE_ATTEMPTS = 3
        private const val ONE_MB = 1024L * 1024L
        private const val PROBE_BYTES = 16L * 1024L
        private const val PROBE_SKIP_WINDOW_MS = 10L * 60_000L
        private val REFUSED_HTTP_CODES = setOf(403, 404, 410)

        const val EMPTY_NEXT_RESPONSE_JSON =
            """{"responseContext":{},"contents":{},"currentVideoEndpoint":{},"trackingParams":""}"""

        private val newPipeInitialized = AtomicBoolean(false)
        private val newPipeInitLock = Any()
        private val resolveStartByVideoId = ConcurrentHashMap<String, Long>()

        @Volatile
        private var instance: StreamResolver? = null

        fun getInstance(context: Context): StreamResolver {
            return instance ?: synchronized(this) {
                instance ?: StreamResolver(context.applicationContext).also { instance = it }
            }
        }

        fun markResolveStart(videoId: String, elapsedMs: Long = SystemClock.elapsedRealtime()) {
            val cleanId = videoId.trim()
            if (cleanId.isNotBlank()) {
                resolveStartByVideoId[cleanId] = elapsedMs
            }
        }

        fun extractYouTubeVideoIdFromMedia(mediaId: String?, uriString: String?): String? {
            ResolvingDataSource.extractEnbeesYouTubeVideoId(mediaId)?.let { return it }
            ResolvingDataSource.extractEnbeesYouTubeVideoId(uriString)?.let { return it }
            return uriString?.toHttpUrlOrNull()?.queryParameter("v")?.trim()?.takeIf { it.isNotBlank() }
        }

        fun logPlayerFirstFrameIfPending(
            mediaId: String?,
            uriString: String?,
            trigger: String
        ) {
            val videoId = extractYouTubeVideoIdFromMedia(mediaId, uriString) ?: return
            val startMs = resolveStartByVideoId.remove(videoId) ?: return
            val elapsedMs = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(0L)
            Log.i(
                SPEED_TAG,
                "[PLAYER_FIRST_FRAME] videoId=$videoId trigger=$trigger totalFromResolveStartMs=$elapsedMs"
            )
        }

        internal fun isLiveStreamUrl(url: String): Boolean {
            val httpUrl = url.trim().toHttpUrlOrNull() ?: return false
            return httpUrl.queryParameter("live") == "1" ||
                httpUrl.queryParameter("source").equals("yt_live_broadcast", ignoreCase = true)
        }

        /**
         * Builds the probe `Range` header:
         * - If `clen > 1 MiB + 16 KB`, start at offset `1 MiB` to catch CDNs that 403 past 1 MiB.
         * - Otherwise start at `0`.
         * - Caps end offset using [PlayerClient.rangeBytesFor] safely (no `Long.MAX_VALUE` overflow).
         */
        internal fun buildProbeRangeHeader(url: String): String {
            val clen = url.trim().toHttpUrlOrNull()?.queryParameter("clen")?.toLongOrNull() ?: 0L
            val start = if (clen > ONE_MB + PROBE_BYTES) ONE_MB else 0L
            val maxRangeBytes = PlayerClient.rangeBytesFor(url)
            val span = if (maxRangeBytes == Long.MAX_VALUE) PROBE_BYTES else minOf(maxRangeBytes, PROBE_BYTES)
            val end = if (start > Long.MAX_VALUE - (span - 1L)) {
                Long.MAX_VALUE - 1L
            } else {
                start + (span - 1L)
            }
            return "bytes=$start-$end"
        }

        internal fun isPermanentFailure(error: Throwable?): Boolean {
            var cur = error
            while (cur != null) {
                when (cur) {
                    is PermanentlyUnplayableException,
                    is AgeRestrictedContentException,
                    is GeographicRestrictionException,
                    is UnsupportedContentInCountryException,
                    is PaidContentException,
                    is YoutubeMusicPremiumContentException,
                    is PrivateContentException,
                    is AccountTerminatedException,
                    is SoundCloudGoPlusContentException -> return true
                }
                cur = cur.cause
            }
            return false
        }

        private fun streamBitrateKbps(stream: AudioStream): Int {
            val raw = maxOf(stream.averageBitrate, stream.bitrate)
            return if (raw > 1_000) raw / 1_000 else raw
        }

        internal fun selectNewPipeAudioStreams(
            streams: List<AudioStream>,
            maxKbps: Int,
            requireM4a: Boolean
        ): List<AudioStream> {
            val filtered = streams
                .let { list -> if (requireM4a) list.filter { it.format == MediaFormat.M4A }.ifEmpty { list } else list }
                .let { list ->
                    if (maxKbps < Int.MAX_VALUE) {
                        val underCap = list.filter { streamBitrateKbps(it) <= maxKbps }
                        underCap.ifEmpty { list.sortedBy { streamBitrateKbps(it) }.take(2) }
                    } else list
                }
            return filtered.sortedWith(
                compareByDescending<AudioStream> { streamBitrateKbps(it) }
                    .thenByDescending {
                        when (it.format) {
                            MediaFormat.M4A -> 2
                            MediaFormat.WEBMA_OPUS -> 1
                            else -> 0
                        }
                    }
            )
        }
    }
}
