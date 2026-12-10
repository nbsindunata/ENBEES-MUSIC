package com.example.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.MainActivity
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

const val PLAYBACK_HTTP_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

object PowerDataSaverConfig {
    @Volatile
    var isPowerDataSaverEnabled: Boolean = false
}

object StreamHeadersRegistry {
    private val userAgentByUrl = ConcurrentHashMap<String, String>()
    private val refererByUrl = ConcurrentHashMap<String, String>()
    private val originByUrl = ConcurrentHashMap<String, String>()
    private val cookieByUrl = ConcurrentHashMap<String, String>()
    private val userAgentByHost = ConcurrentHashMap<String, String>()
    private val refererByHost = ConcurrentHashMap<String, String>()
    private val originByHost = ConcurrentHashMap<String, String>()
    private val cookieByHost = ConcurrentHashMap<String, String>()

    fun registerHeaders(
        url: String,
        userAgent: String? = null,
        referer: String? = null,
        origin: String? = null,
        cookie: String? = null
    ) {
        if (url.isBlank()) return
        val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull().orEmpty()
        if (!userAgent.isNullOrBlank()) {
            userAgentByUrl[url] = userAgent
            if (host.isNotBlank()) userAgentByHost[host] = userAgent
        }
        if (!referer.isNullOrBlank()) {
            refererByUrl[url] = referer
            if (host.isNotBlank() && !url.contains("googlevideo.com/videoplayback", ignoreCase = true)) {
                refererByHost[host] = referer
            }
        }
        if (!origin.isNullOrBlank()) {
            originByUrl[url] = origin
            if (host.isNotBlank() && !url.contains("googlevideo.com/videoplayback", ignoreCase = true)) {
                originByHost[host] = origin
            }
        }
        if (!cookie.isNullOrBlank()) {
            cookieByUrl[url] = cookie
            if (host.isNotBlank()) cookieByHost[host] = cookie
        }
    }

    fun getUserAgent(url: String?): String {
        if (url.isNullOrBlank()) return PLAYBACK_HTTP_USER_AGENT
        userAgentByUrl[url]?.let { return it }
        val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull().orEmpty()
        return userAgentByHost[host] ?: PLAYBACK_HTTP_USER_AGENT
    }

    fun getReferer(url: String?): String? {
        if (url.isNullOrBlank()) return null
        refererByUrl[url]?.let { return it }
        if (url.contains("googlevideo.com/videoplayback", ignoreCase = true)) return null
        val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull().orEmpty()
        return refererByHost[host]
    }

    fun getOrigin(url: String?): String? {
        if (url.isNullOrBlank()) return null
        originByUrl[url]?.let { return it }
        if (url.contains("googlevideo.com/videoplayback", ignoreCase = true)) return null
        val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull().orEmpty()
        return originByHost[host]
    }

    fun getCookie(url: String?): String? {
        if (url.isNullOrBlank()) return null
        cookieByUrl[url]?.let { return it }
        val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull().orEmpty()
        return cookieByHost[host]
    }
}

@UnstableApi
private object AudioStreamCacheHolder {
    private const val MAX_CACHE_BYTES = 96L * 1024L * 1024L // 96 MB balanced media cache
    @Volatile
    private var instance: SimpleCache? = null

    fun getOrCreate(context: Context): SimpleCache {
        return instance ?: synchronized(this) {
            instance ?: run {
                val cacheDir = File(context.applicationContext.cacheDir, "enbees_stream_cache")
                if (!cacheDir.exists()) cacheDir.mkdirs()
                SimpleCache(
                    cacheDir,
                    LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES),
                    StandaloneDatabaseProvider(context.applicationContext)
                ).also { instance = it }
            }
        }
    }
}

private object HighThroughputStreamingHttpClient {
    val instance: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 8
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(8, 2, TimeUnit.MINUTES))
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val url = original.url.toString()
                val ua = StreamHeadersRegistry.getUserAgent(url)
                val referer = StreamHeadersRegistry.getReferer(url)
                val origin = StreamHeadersRegistry.getOrigin(url)
                val cookie = StreamHeadersRegistry.getCookie(url)

                val builder = original.newBuilder()
                    .header("User-Agent", ua)
                    .header("Connection", "keep-alive")
                if (!referer.isNullOrBlank() && original.header("Referer") == null) {
                    builder.header("Referer", referer)
                }
                if (!origin.isNullOrBlank() && original.header("Origin") == null) {
                    builder.header("Origin", origin)
                }
                if (!cookie.isNullOrBlank() && original.header("Cookie") == null) {
                    builder.header("Cookie", cookie)
                }
                chain.proceed(builder.build())
            }
            .build()
    }
}

class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var lastRecoveredMediaId: String? = null
    private var recoveryCountForCurrentMedia: Int = 0
    private val mainHandler = Handler(Looper.getMainLooper())
    private fun isActivelyPlaying(player: Player?): Boolean =
        player != null &&
            player.mediaItemCount > 0 &&
            (player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING))

    private val idleStopRunnable = Runnable {
        if (!isActivelyPlaying(mediaSession?.player)) {
            stopServiceAndNotification()
        }
    }

    private fun stopServiceAndNotification() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        stopSelf()
    }

    private fun scheduleIdleStopIfNeeded(player: Player) {
        mainHandler.removeCallbacks(idleStopRunnable)
        if (isActivelyPlaying(player)) return
        val delayMs = when {
            player.playbackState == Player.STATE_IDLE ||
                player.playbackState == Player.STATE_ENDED ||
                player.mediaItemCount == 0 -> 12_000L
            else -> 60_000L
        }
        mainHandler.postDelayed(idleStopRunnable, delayMs)
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val renderersFactory = DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)

        // Balanced audiophile buffer: fast start (~200ms) with light RAM/data ceiling
        val maxBufferMs = if (PowerDataSaverConfig.isPowerDataSaverEnabled) 25_000 else 45_000
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000,      // minBufferMs
                maxBufferMs, // maxBufferMs
                200,         // bufferForPlaybackMs: instant start
                600          // bufferForPlaybackAfterRebufferMs
            )
            .setTargetBufferBytes(20 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(true)
            .setBackBuffer(20_000, false)
            .build()

        val bandwidthMeter = DefaultBandwidthMeter.Builder(this)
            .setInitialBitrateEstimate(15_000_000L)
            .build()

        val okHttpDataSourceFactory = OkHttpDataSource.Factory(HighThroughputStreamingHttpClient.instance)
            .setUserAgent(PLAYBACK_HTTP_USER_AGENT)

        val upstreamFactory: DataSource.Factory = DefaultDataSource.Factory(this, okHttpDataSourceFactory)
        val cachedUpstreamFactory: DataSource.Factory = runCatching {
            val streamCache = AudioStreamCacheHolder.getOrCreate(this)
            CacheDataSource.Factory()
                .setCache(streamCache)
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setCacheWriteDataSinkFactory(
                    CacheDataSink.Factory()
                        .setCache(streamCache)
                        .setFragmentSize(CacheDataSink.DEFAULT_FRAGMENT_SIZE)
                )
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        }.getOrElse { upstreamFactory }

        val mediaSourceFactory = DefaultMediaSourceFactory(cachedUpstreamFactory)

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setBandwidthMeter(bandwidthMeter)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                AudioEngineBridge.updateAudioSessionId(audioSessionId)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                AudioEngineBridge.updateAudioSessionId(player.audioSessionId)
                if (playbackState == Player.STATE_READY) {
                    recoveryCountForCurrentMedia = 0
                }
                scheduleIdleStopIfNeeded(player)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                scheduleIdleStopIfNeeded(player)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                scheduleIdleStopIfNeeded(player)
            }

            override fun onPlayerError(error: PlaybackException) {
                val errorCode = error.errorCode
                val errorMsg = error.message.orEmpty()
                Log.e("PlaybackService", "onPlayerError caught: code=$errorCode, msg=$errorMsg", error)

                val currentMediaItem = player.currentMediaItem
                val resolvedPlaybackUri = currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
                val currentUri = currentMediaItem?.requestMetadata?.mediaUri?.toString()
                    ?.takeIf { it.isNotBlank() }
                    ?: resolvedPlaybackUri.ifBlank { currentMediaItem?.mediaId.orEmpty() }

                val streamCache = runCatching { AudioStreamCacheHolder.getOrCreate(this@PlaybackService) }.getOrNull()
                if (streamCache != null) {
                    listOf(resolvedPlaybackUri, currentUri)
                        .distinct()
                        .filter { it.startsWith("http", ignoreCase = true) }
                        .forEach { badUrl ->
                            runCatching { streamCache.removeResource(badUrl) }
                        }
                }

                val nextBackupUrl = BackupStreamRegistry.popNextBackupStream(currentUri)
                    ?: BackupStreamRegistry.popNextBackupStream(resolvedPlaybackUri)
                if (!nextBackupUrl.isNullOrBlank()) {
                    val currentIndex = player.currentMediaItemIndex
                    val resumePos = player.currentPosition.coerceAtLeast(0L)
                    val resumePlay = player.playWhenReady
                    val isHls = EnbeesPlayerController.isHlsMediaSource(nextBackupUrl, null)

                    val newMediaItem = currentMediaItem?.buildUpon()
                        ?.setMediaId(currentUri)
                        ?.setUri(Uri.parse(nextBackupUrl))
                        ?.apply {
                            if (isHls) setMimeType(MimeTypes.APPLICATION_M3U8)
                        }
                        ?.build()

                    if (newMediaItem != null) {
                        try {
                            BackupStreamRegistry.markRecentBackupSwitch(currentUri)
                            BackupStreamRegistry.markRecentBackupSwitch(resolvedPlaybackUri)
                            player.replaceMediaItem(currentIndex, newMediaItem)
                            player.seekTo(currentIndex, resumePos)
                            player.prepare()
                            if (resumePlay) {
                                player.play()
                            }
                            return
                        } catch (t: Throwable) {
                            Log.e("PlaybackService", "Gagal beralih ke stream cadangan: ${t.message}", t)
                        }
                    }
                }

                // 2. Decoder error / reclaimed resources recovery
                val isCodecReclaimedOrDecodeError =
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED ||
                        error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED

                if (isCodecReclaimedOrDecodeError && player.mediaItemCount > 0) {
                    val currentId = player.currentMediaItem?.mediaId
                    if (currentId != lastRecoveredMediaId) {
                        lastRecoveredMediaId = currentId
                        recoveryCountForCurrentMedia = 0
                    }
                    if (recoveryCountForCurrentMedia < 2) {
                        recoveryCountForCurrentMedia++
                        val resumePos = player.currentPosition.coerceAtLeast(0L)
                        val resumePlay = player.playWhenReady
                        try {
                            player.stop()
                            player.seekTo(resumePos)
                            player.prepare()
                            if (resumePlay) {
                                player.play()
                            }
                        } catch (t: Throwable) {
                            Log.e("PlaybackService", "Gagal memulihkan decoder: ${t.message}", t)
                        }
                    }
                }
            }
        })
        AudioEngineBridge.updateAudioSessionId(player.audioSessionId)

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivityPendingIntent)
            .build()
        scheduleIdleStopIfNeeded(player)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (!isActivelyPlaying(player)) {
            player?.stop()
            stopServiceAndNotification()
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(idleStopRunnable)
        mediaSession?.run {
            player.stop()
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
