package com.example.player.youtube

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Log
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.InnerTubeLogEvent
import com.metrolist.innertubex.InnerTubeLogLevel
import com.metrolist.innertubex.InnerTubeLogger
import com.metrolist.innertubex.cipher.PlayerConfigRepository
import com.metrolist.innertubex.cipher.RemotePlayerConfigStore
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.ExtractedStream
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.PoTokenResult
import com.metrolist.innertubex.extraction.TokenProvider
import com.metrolist.innertubex.extraction.TokenProviderCapabilities
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.extraction.generateClientPlaybackNonce
import com.metrolist.innertubex.models.YouTubeLocale
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Primary anonymous YouTube audio stream resolver powered by InnerTubeX (`v0.13.2`).
 * Tahap 1 runs strictly anonymous (`cookie = null`, `poTokenProvider = null`).
 */
class InnerTubeXResolver(
    context: Context,
    private val sharedOkHttpClient: OkHttpClient = SharedYouTubeHttpClient.instance,
    private val poTokenProvider: TokenProvider? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    data class MintedEntry(
        val videoId: String,
        val profileId: String,
        val headers: Map<String, String>
    )

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    var debugLogging: Boolean = true

    private val logger: InnerTubeLogger = object : InnerTubeLogger {
        override fun log(event: InnerTubeLogEvent) {
            val message = buildString {
                append('[')
                append(event.tag)
                append("] ")
                append(event.message)
                event.mediaId?.takeIf { it.isNotBlank() }?.let {
                    append(" (media=")
                    append(it)
                    append(')')
                }
            }
            // Never log raw cookies or authorization credentials.
            val sanitized = message
                .replace(Regex("""(?i)(cookie|authorization|sapisid|sid)\s*[:=]\s*\S+"""), "$1=[redacted]")
            when (event.level) {
                InnerTubeLogLevel.DEBUG -> if (debugLogging) Log.d(SPEED_TAG, "[ITX_DBG] $sanitized")
                InnerTubeLogLevel.INFO -> Log.i(TAG, sanitized)
                InnerTubeLogLevel.WARN -> Log.w(TAG, sanitized)
                InnerTubeLogLevel.ERROR -> Log.e(TAG, sanitized)
            }
        }
    }

    private val http: HttpClient = HttpClient(OkHttp) {
        engine {
            preconfigured = sharedOkHttpClient
        }
        install(ContentNegotiation) {
            json(
                Json {
                    ignoreUnknownKeys = true
                    explicitNulls = false
                    encodeDefaults = true
                }
            )
        }
        install(HttpTimeout) {
            // Click-path budget: a hung profile must fail in seconds so
            // the next profile/fallback can play, not after 30s.
            requestTimeoutMillis = 12_000L
            connectTimeoutMillis = 6_000L
            socketTimeoutMillis = 8_000L
        }
        expectSuccess = false
    }

    private val repository: PlayerConfigRepository = object : PlayerConfigRepository {
        override val enabled: Boolean = true
        override val sourceUrl: String = PLAYER_CONFIG_SOURCE_URL
        override val defaultSourceUrl: String = PLAYER_CONFIG_SOURCE_URL

        override var cachedJson: String
            get() = prefs.getString(KEY_JSON, "").orEmpty()
            set(value) {
                prefs.edit().apply {
                    if (value.isEmpty()) remove(KEY_JSON) else putString(KEY_JSON, value)
                }.apply()
            }

        override var cachedAtMs: Long
            get() = prefs.getLong(KEY_CACHED_AT_MS, 0L)
            set(value) {
                prefs.edit().putLong(KEY_CACHED_AT_MS, value).apply()
            }

        override var cachedSourceUrl: String
            get() = prefs.getString(KEY_SOURCE_URL, "").orEmpty()
            set(value) {
                prefs.edit().apply {
                    if (value.isEmpty()) remove(KEY_SOURCE_URL) else putString(KEY_SOURCE_URL, value)
                }.apply()
            }

        override var cachedEtag: String
            get() = prefs.getString(KEY_ETAG, "").orEmpty()
            set(value) {
                prefs.edit().apply {
                    if (value.isEmpty()) remove(KEY_ETAG) else putString(KEY_ETAG, value)
                }.apply()
            }
    }

    private val innerTube: InnerTube = InnerTube(
        httpClient = http,
        logger = logger
    ).apply {
        val deviceLocale = Locale.getDefault()
        val gl = deviceLocale.country.uppercase(Locale.US).takeIf { it.length == 2 } ?: "ID"
        val hl = deviceLocale.language.lowercase(Locale.US).takeIf { it.length in 2..3 } ?: "id"
        locale = YouTubeLocale(gl = gl, hl = hl)
        // Tahap 1: strictly anonymous mode (`cookie = null`, `dataSyncId = null`, `delegatedSessionId = null`).
        // `InnerTube.replaceSession` requires a non-null `authUser` string in v0.13.2, so pass "0".
        replaceSession(
            null, // cookie
            null, // visitorData
            null, // dataSyncId
            "0",  // authUser (required non-null by InnerTubeX v0.13.2)
            false, // useLoginForBrowse
            null  // delegatedSessionId
        )
    }

    private val remoteStore: RemotePlayerConfigStore = RemotePlayerConfigStore(
        httpClient = http,
        repository = repository,
        logger = logger
    )

    private val cipherService: YouTubeCipherService = YouTubeCipherService(
        httpClient = http,
        remotePlayerConfigStore = remoteStore,
        logger = logger
    )

    private val wrappedTokenProvider: TokenProvider = object : TokenProvider {
        override val capabilities: TokenProviderCapabilities
            get() = poTokenProvider?.capabilities
                ?: TokenProviderCapabilities(providers = emptySet(), usesWebView = false)

        override suspend fun getPoToken(
            videoId: String,
            clientName: String,
            visitorData: String?
        ): PoTokenResult? {
            return poTokenProvider?.getPoToken(videoId, clientName, visitorData)
        }
    }

    private val extractor: InnerTubeExtractor = InnerTubeExtractor(
        configParser = YtConfigParserImpl(http, innerTube, remoteStore, logger, cipherService),
        cipherService = cipherService,
        innerTube = innerTube,
        tokenProvider = wrappedTokenProvider,
        logger = logger
    )

    private val mintedLock = Any()
    private val minted = object : LinkedHashMap<String, MintedEntry>(MAX_MINTED_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MintedEntry>?): Boolean {
            return size > MAX_MINTED_ENTRIES
        }
    }

    private val excludedByVideo = ConcurrentHashMap<String, ConcurrentHashMap<String, Long>>()

    // Global circuit breaker: a profile refused on two different videos
    // within the window is systematically refused for this device/IP, so
    // every later song would repeat the same failed extract+probe.
    // Exclude it for all videos for a while; one refusal alone may be
    // video-specific (age/region) and only excludes that video.
    private val refusedVideosByProfile = ConcurrentHashMap<String, ConcurrentHashMap<String, Long>>()
    private val globallyExcludedUntil = ConcurrentHashMap<String, Long>()

    init {
        val hasCachedBeforeWarm = repository.cachedJson.isNotBlank()
        Log.i(
            SPEED_TAG,
            "[CONFIG] init_cache cached=$hasCachedBeforeWarm bytes=${repository.cachedJson.length} " +
                "cachedAtMs=${repository.cachedAtMs} source=${repository.cachedSourceUrl.ifBlank { repository.sourceUrl }}"
        )
        scope.launch {
            if (WARM_DELAY_MS > 0L) delay(WARM_DELAY_MS)
            val warmStart = SystemClock.elapsedRealtime()
            Log.i(SPEED_TAG, "[WARM] start t=$warmStart")
            try {
                extractor.prewarm()
                val warmMs = (SystemClock.elapsedRealtime() - warmStart).coerceAtLeast(0L)
                val cfgJson = repository.cachedJson
                val cfgBytes = cfgJson.length
                val cfgLoaded = cfgBytes > 0 && repository.cachedSourceUrl.contains("player_configs.json", ignoreCase = true)
                Log.i(SPEED_TAG, "[WARM] done durMs=$warmMs status=OK")
                Log.i(
                    SPEED_TAG,
                    "[CONFIG] faraday_player_configs loaded=$cfgLoaded bytes=$cfgBytes cachedAtMs=${repository.cachedAtMs} etag=${repository.cachedEtag.ifBlank { "-" }}"
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val warmMs = (SystemClock.elapsedRealtime() - warmStart).coerceAtLeast(0L)
                Log.w(SPEED_TAG, "[WARM] error durMs=$warmMs err=${t.javaClass.simpleName}:${t.message}")
                Log.w(
                    SPEED_TAG,
                    "[CONFIG] faraday_player_configs cached=${repository.cachedJson.isNotBlank()} bytes=${repository.cachedJson.length}"
                )
            }
        }
    }

    fun headersFor(url: String): Map<String, String>? {
        synchronized(mintedLock) {
            return minted[url]?.headers?.takeIf { it.isNotEmpty() }
        }
    }

    fun mintedEntryFor(url: String): MintedEntry? {
        synchronized(mintedLock) {
            return minted[url]
        }
    }

    fun excludedFor(videoId: String): Set<String> {
        val now = clockMs()
        val out = mutableSetOf<String>()
        val globalIter = globallyExcludedUntil.entries.iterator()
        while (globalIter.hasNext()) {
            val entry = globalIter.next()
            if (now >= entry.value) globalIter.remove() else out.add(entry.key)
        }
        val map = excludedByVideo[videoId] ?: return out
        val iter = map.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (now >= entry.value) {
                iter.remove()
            } else {
                out.add(entry.key)
            }
        }
        if (map.isEmpty()) {
            excludedByVideo.remove(videoId, map)
        }
        return out
    }

    fun excludeProfile(videoId: String, profileId: String, ttlMs: Long = EXCLUDE_TTL_MS) {
        val cleanId = videoId.trim()
        val cleanProfile = profileId.trim()
        if (cleanId.isBlank() || cleanProfile.isBlank()) return
        excludedByVideo.getOrPut(cleanId) { ConcurrentHashMap() }[cleanProfile] = clockMs() + ttlMs
    }

    fun onRefused(url: String) {
        val entry = synchronized(mintedLock) { minted.remove(url) }
        if (entry != null) {
            excludeProfile(entry.videoId, entry.profileId)
            val now = clockMs()
            val refused = refusedVideosByProfile.getOrPut(entry.profileId) { ConcurrentHashMap() }
            refused[entry.videoId] = now
            val recentDistinct = refused.entries.count { now - it.value < REFUSAL_WINDOW_MS }
            if (recentDistinct >= 2) {
                globallyExcludedUntil[entry.profileId] = now + GLOBAL_EXCLUDE_TTL_MS
                Log.w(
                    SPEED_TAG,
                    "[CIRCUIT] profile=${entry.profileId} refused on $recentDistinct videos; " +
                        "excluded globally for ${GLOBAL_EXCLUDE_TTL_MS / 60_000L}min"
                )
            }
        }
        scope.launch {
            runCatching { cipherService.refreshAfterStreamRejection() }
                .onFailure { t ->
                    if (t !is CancellationException) {
                        Log.w(TAG, "Cipher refresh after refusal failed: ${t.message}")
                    }
                }
        }
    }

    suspend fun extract(
        videoId: String,
        maxKbps: Int = Int.MAX_VALUE,
        skipClients: Set<String> = emptySet(),
        requireM4a: Boolean = false
    ): ExtractedStream? {
        val cleanId = videoId.trim()
        if (cleanId.isBlank()) return null

        val quality = when {
            requireM4a -> AudioQuality.MP4
            maxKbps <= 64 -> AudioQuality.LOW
            else -> AudioQuality.AUTO
        }
        val hints = ContentHints().withStreamCapabilities(
            allowHls = false,
            allowSabr = false,
            allowBoundedRange = true
        )
        val excluded = excludedFor(cleanId) + skipClients
        val nonce = generateClientPlaybackNonce()

        val stream = try {
            extractor.extract(
                videoId = cleanId,
                hints = hints,
                excludedClients = excluded,
                audioQuality = quality,
                clientPlaybackNonce = nonce
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (le: LinkageError) {
            throw IOException("InnerTubeX runtime linkage failure", le)
        } ?: return null

        if (stream.sabrBootstrap != null) {
            Log.w(TAG, "Rejected SABR-only stream for $cleanId (profile=${stream.profileId})")
            excludeProfile(cleanId, stream.profileId)
            return null
        }

        val url = stream.audioUrl.trim()
        if (!url.startsWith("http", ignoreCase = true)) {
            excludeProfile(cleanId, stream.profileId)
            return null
        }

        val cleanHeaders = buildMap<String, String> {
            stream.headers.forEach { (k, v) ->
                val lower = k.lowercase(Locale.US)
                // Never attach cookies on anonymous Stage 1 requests.
                if (lower != "cookie" && lower != "authorization") {
                    put(k, v)
                }
            }
            if (keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                putAll(PlayerClient.forStreamUrl(url).mediaHeaders())
            }
        }

        synchronized(mintedLock) {
            minted[url] = MintedEntry(
                videoId = cleanId,
                profileId = stream.profileId,
                headers = cleanHeaders
            )
        }
        return stream
    }

    companion object {
        private const val TAG = "InnerTubeXResolver"
        internal const val SPEED_TAG = "ENBEES_SPEED"
        private const val PREFS_NAME = "innertubex_player_config"
        private const val KEY_JSON = "json"
        private const val KEY_CACHED_AT_MS = "cached_at_ms"
        private const val KEY_SOURCE_URL = "source_url"
        private const val KEY_ETAG = "etag"
        private const val PLAYER_CONFIG_SOURCE_URL =
            "https://raw.githubusercontent.com/MetrolistGroup/faraday/master/registry/player_configs.json"
        private const val WARM_DELAY_MS = 0L
        private const val MAX_MINTED_ENTRIES = 64
        const val EXCLUDE_TTL_MS = 10L * 60_000L
        private const val REFUSAL_WINDOW_MS = 10L * 60_000L
        private const val GLOBAL_EXCLUDE_TTL_MS = 15L * 60_000L

        @Volatile
        private var instance: InnerTubeXResolver? = null

        fun getInstance(context: Context): InnerTubeXResolver {
            return instance ?: synchronized(this) {
                instance ?: InnerTubeXResolver(context.applicationContext).also { instance = it }
            }
        }
    }
}
