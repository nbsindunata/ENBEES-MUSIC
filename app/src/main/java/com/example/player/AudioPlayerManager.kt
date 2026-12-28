package com.example.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.example.player.youtube.ChunkedDataSource
import com.example.player.youtube.PermanentlyUnplayableException
import com.example.player.youtube.PlayerClient
import com.example.player.youtube.PlayerClientMatcher
import com.example.player.youtube.ResolvingDataSource
import com.example.player.youtube.SharedYouTubeHttpClient
import com.example.player.youtube.StreamResolver
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import com.example.player.usb.ActiveTrackAudioFormat
import com.example.player.usb.UsbBitPerfect14Manager
import com.example.player.usb.UsbBitPerfectState
import com.example.player.usb.UsbBitPerfectStatus
import com.example.player.usb.UsbDacDetector
import com.example.player.usb.UsbDirectAudioSink
import com.example.player.usb.UsbUserSpaceDriver
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.local.DailyListeningDao
import com.example.data.local.DailyListeningEntity
import com.example.data.local.TrackDao
import com.example.data.local.TrackEntity
import com.example.data.scanner.AlbumArtResolver
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

const val PLAYBACK_HTTP_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

enum class RepeatModeOption {
    OFF,
    ALL,
    ONE
}

enum class ShuffleModeOption {
    NORMAL,
    REGULAR_SHUFFLE,
    SMART_SHUFFLE;

    fun next(): ShuffleModeOption = when (this) {
        NORMAL -> REGULAR_SHUFFLE
        REGULAR_SHUFFLE -> SMART_SHUFFLE
        SMART_SHUFFLE -> NORMAL
    }
}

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
        if (PlayerClientMatcher.isGoogleVideoUrl(url)) {
            val profile = PlayerClientMatcher.forStreamUrl(url)
            userAgentByUrl[url] = profile.userAgent
            refererByUrl.remove(url)
            originByUrl.remove(url)
            cookieByUrl.remove(url)
            if (!profile.isNative) {
                profile.referer?.let { refererByUrl[url] = it }
                profile.origin?.let { originByUrl[url] = it }
            }
            return
        }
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
        if (PlayerClientMatcher.isGoogleVideoUrl(url)) {
            return PlayerClientMatcher.forStreamUrl(url).userAgent
        }
        userAgentByUrl[url]?.let { return it }
        val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull().orEmpty()
        return userAgentByHost[host] ?: PLAYBACK_HTTP_USER_AGENT
    }

    fun getReferer(url: String?): String? {
        if (url.isNullOrBlank()) return null
        if (PlayerClientMatcher.isGoogleVideoUrl(url)) {
            return PlayerClientMatcher.forStreamUrl(url).referer
        }
        refererByUrl[url]?.let { return it }
        if (url.contains("googlevideo.com/videoplayback", ignoreCase = true)) return null
        val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull().orEmpty()
        return refererByHost[host]
    }

    fun getOrigin(url: String?): String? {
        if (url.isNullOrBlank()) return null
        if (PlayerClientMatcher.isGoogleVideoUrl(url)) {
            return PlayerClientMatcher.forStreamUrl(url).origin
        }
        originByUrl[url]?.let { return it }
        if (url.contains("googlevideo.com/videoplayback", ignoreCase = true)) return null
        val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull().orEmpty()
        return originByHost[host]
    }

    fun getCookie(url: String?): String? {
        if (url.isNullOrBlank()) return null
        if (PlayerClientMatcher.isGoogleVideoUrl(url)) return null
        cookieByUrl[url]?.let { return it }
        val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull().orEmpty()
        return cookieByHost[host]
    }
}

@UnstableApi
private object AudioStreamCacheHolder {
    private const val MAX_CACHE_BYTES = 256L * 1024L * 1024L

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
                val builder = original.newBuilder()
                    .header("User-Agent", StreamHeadersRegistry.getUserAgent(url))
                    .header("Connection", "keep-alive")
                StreamHeadersRegistry.getReferer(url)?.takeIf { original.header("Referer") == null }
                    ?.let { builder.header("Referer", it) }
                StreamHeadersRegistry.getOrigin(url)?.takeIf { original.header("Origin") == null }
                    ?.let { builder.header("Origin", it) }
                StreamHeadersRegistry.getCookie(url)?.takeIf { original.header("Cookie") == null }
                    ?.let { builder.header("Cookie", it) }
                chain.proceed(builder.build())
            }
            .build()
    }
}

data class PlaybackUiState(
    val currentTrack: TrackEntity? = null,
    val queue: List<TrackEntity> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isSelfHealing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val shuffleMode: ShuffleModeOption = ShuffleModeOption.NORMAL,
    val smartRecommendedIds: Set<String> = emptySet(),
    val repeatMode: RepeatModeOption = RepeatModeOption.OFF,
    val sessionListenedMs: Long = 0L,
    val sleepTimerRemainingMs: Long? = null,
    val errorMessage: String? = null
)

class AudioPlayerManager(
    private val context: Context,
    private val trackDao: TrackDao,
    private val dailyListeningDao: DailyListeningDao,
    private val scope: CoroutineScope,
    private val isSameCoreSong: (TrackEntity, TrackEntity) -> Boolean = { a, b ->
        a.stableId == b.stableId || a.uriString == b.uriString
    },
    private val onQueueEnded: (TrackEntity) -> Unit = {},
    private val isSmartShuffleEnabled: () -> Boolean = { true },
    private val onRequestStreamHealing: (track: TrackEntity, resumePositionMs: Long, errorCode: Int, errorMessage: String?) -> Boolean = { _, _, _, _ -> false },
    // The user (or auto-advance) moved to a different track: any stream
    // healing still running for the previous track must be cancelled so
    // its result can never overwrite the new track.
    private val onCancelStreamHealing: () -> Unit = {},
    // The current track has played sustainedly, so its stream is proven
    // good and the per-video healing budget may be reset.
    private val onStreamPlaybackSucceeded: (TrackEntity) -> Unit = {},
    private val onTrackReadyForPrefetch: (TrackEntity) -> Unit = {},
    private val onManualSkipNext: (track: TrackEntity, positionMs: Long, isSmartRecommendation: Boolean) -> Unit = { _, _, _ -> }
) {
    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var progressJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var sessionSkipObserverJob: Job? = null
    private var lastHandledSessionSkipRequest: Long = AudioEngineBridge.sessionSkipNextRequests.value
    private var queueTracks: List<TrackEntity> = emptyList()
    private var controllerWindowStartIndex: Int = 0
    private var controllerWindowSize: Int = 0
    private var pendingPlayRequest: PendingPlayRequest? = null
    // Repeat mode the user asked for. Kept separately from the
    // controller so a tap while the controller is not connected yet
    // (or after the service restarted with a fresh player) is not
    // silently dropped: it is re-applied on connect and on playQueue.
    private var desiredRepeatMode: RepeatModeOption? = null
    private var lastTransitionGlobalIndex: Int? = null
    private var pendingUnflushedMs: Long = 0L
    private var lastTickTimeMs: Long = 0L
    private var lastStartedStableId: String? = null
    private var lastReadyPrefetchStableId: String? = null
    private var notifiedQueueEndForStableId: String? = null
    // Sustained-playback tracking for the healing-budget reset. Only
    // accumulated isPlaying time counts; STATE_READY alone must not
    // reset the budget or a stream that loads, plays a moment, then
    // errors mid-track would re-arm healing forever (same trap the
    // PlaybackService recovery budget documents).
    private var sustainedPlayStableId: String? = null
    private var sustainedPlayMs: Long = 0L
    private var sustainedPlayNotifiedStableId: String? = null

    private data class PendingPlayRequest(
        val tracks: List<TrackEntity>,
        val startIndex: Int,
        val smartRecommendedIds: Set<String>,
        val shuffleMode: ShuffleModeOption,
        val startPositionMs: Long = 0L
    )

    private fun Int.toRepeatModeOption(): RepeatModeOption = when (this) {
        Player.REPEAT_MODE_ALL -> RepeatModeOption.ALL
        Player.REPEAT_MODE_ONE -> RepeatModeOption.ONE
        else -> RepeatModeOption.OFF
    }

    private fun RepeatModeOption.toPlayerRepeatMode(): Int = when (this) {
        RepeatModeOption.ALL -> Player.REPEAT_MODE_ALL
        RepeatModeOption.ONE -> Player.REPEAT_MODE_ONE
        RepeatModeOption.OFF -> Player.REPEAT_MODE_OFF
    }

    private fun applyDesiredRepeatMode(c: MediaController) {
        val desired = desiredRepeatMode ?: return
        if (c.repeatMode != desired.toPlayerRepeatMode()) {
            c.repeatMode = desired.toPlayerRepeatMode()
        }
    }

    private fun resetSustainedPlayTracking() {
        sustainedPlayStableId = null
        sustainedPlayMs = 0L
        sustainedPlayNotifiedStableId = null
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            lastTickTimeMs = System.currentTimeMillis()
            val c = controller
            if (isPlaying && c != null && c.volume < 0.99f) {
                c.volume = 1.0f
            }
            val buffering = c?.playbackState == Player.STATE_BUFFERING
            val effectivePlaying = isPlaying || (c?.playWhenReady == true && buffering)
            _state.value = _state.value.copy(isPlaying = effectivePlaying, isBuffering = buffering)
            if (effectivePlaying || buffering) {
                startProgressLoop()
            } else {
                stopProgressLoop()
                flushAccumulatedListeningTime()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val mediaId = mediaItem?.mediaId
            val globalIdx = mediaId?.let { id ->
                queueTracks.indexOfFirst { it.stableId == id || it.uriString == id }
            }?.takeIf { it >= 0 }
            val matched = globalIdx?.let { queueTracks[it] } ?: mediaItem?.toTrackEntity()
            val index = globalIdx ?: controller?.currentMediaItemIndex ?: -1
            // Repeat-all only wraps inside the controller window (max
            // 48 items). When the real queue is longer, ExoPlayer would
            // loop the window slice and skip the rest of the queue, so
            // redirect the wrap to the true next queue entry (or back
            // to the real first track at the queue end).
            val previousGlobalIndex = lastTransitionGlobalIndex
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT &&
                controller?.repeatMode == Player.REPEAT_MODE_ALL &&
                controller?.shuffleModeEnabled != true &&
                queueTracks.size > controllerWindowSize &&
                previousGlobalIndex != null && globalIdx != null
            ) {
                val expectedIndex = if (previousGlobalIndex < queueTracks.lastIndex) {
                    previousGlobalIndex + 1
                } else {
                    0
                }
                if (globalIdx != expectedIndex) {
                    lastTransitionGlobalIndex = expectedIndex
                    playQueue(
                        tracks = queueTracks,
                        startIndex = expectedIndex,
                        smartRecommendedIds = _state.value.smartRecommendedIds,
                        shuffleMode = _state.value.shuffleMode,
                        skipFuzzyDedup = true
                    )
                    return
                }
            }
            lastTransitionGlobalIndex = globalIdx ?: index.takeIf { it >= 0 }
            // A transition to a genuinely different track (manual Next/
            // Previous, queue tap, notification/headset skip that bypass
            // this manager, or auto-advance) supersedes any healing
            // still running for the previous track. A healed replacement
            // keeps the same stableId, so it never cancels itself here.
            val previousStableId = _state.value.currentTrack?.stableId
            if (matched != null && previousStableId != null &&
                matched.stableId != previousStableId
            ) {
                onCancelStreamHealing()
                resetSustainedPlayTracking()
            }
            notifiedQueueEndForStableId = null
            lastReadyPrefetchStableId = null
            _state.value = _state.value.copy(
                currentTrack = matched,
                currentIndex = index,
                durationMs = matched?.durationMs ?: controller?.duration?.coerceAtLeast(0L) ?: 0L,
                positionMs = 0L,
                isSelfHealing = false
            )
            val stable = matched?.stableId ?: mediaId
            if (stable != null && stable != lastStartedStableId) {
                lastStartedStableId = stable
                scope.launch(Dispatchers.IO) {
                    if (matched != null && matched.isOnlineStream) {
                        trackDao.upsertOnlineTrackPreservingStats(matched)
                    }
                    trackDao.recordTrackStarted(stable, System.currentTimeMillis())
                }
            }
            if (controller?.playbackState == Player.STATE_READY && matched != null && lastReadyPrefetchStableId != matched.stableId) {
                lastReadyPrefetchStableId = matched.stableId
                onTrackReadyForPrefetch(matched)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val c = controller ?: return
            val currentTrack = _state.value.currentTrack
            val dur = c.duration.takeIf { it > 0 } ?: currentTrack?.durationMs ?: 0L
            val buffering = playbackState == Player.STATE_BUFFERING
            _state.value = _state.value.copy(
                durationMs = dur,
                isBuffering = buffering,
                isSelfHealing = if (playbackState == Player.STATE_READY) false else _state.value.isSelfHealing
            )

            if (c.isPlaying || buffering) startProgressLoop() else stopProgressLoop()

            if (playbackState == Player.STATE_READY) {
                if (c.volume < 0.99f) {
                    c.volume = 1.0f
                }
                if (currentTrack != null && lastReadyPrefetchStableId != currentTrack.stableId) {
                    lastReadyPrefetchStableId = currentTrack.stableId
                    onTrackReadyForPrefetch(currentTrack)
                }
            }

            if (playbackState == Player.STATE_ENDED &&
                currentTrack != null &&
                notifiedQueueEndForStableId != currentTrack.stableId &&
                shouldTriggerAutoAdvanceOnEnded(
                    durationMs = dur,
                    currentPositionMs = c.currentPosition.coerceAtLeast(0L),
                    repeatMode = c.repeatMode,
                    hasNextMediaItem = c.hasNextMediaItem()
                )
            ) {
                val currGlobalIdx = _state.value.currentIndex
                if (currGlobalIdx >= 0 && currGlobalIdx + 1 < queueTracks.size) {
                    playQueue(
                        tracks = queueTracks,
                        startIndex = currGlobalIdx + 1,
                        smartRecommendedIds = _state.value.smartRecommendedIds,
                        shuffleMode = _state.value.shuffleMode
                    )
                } else {
                    notifiedQueueEndForStableId = currentTrack.stableId
                    onQueueEnded(currentTrack)
                }
            }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            val currentMode = _state.value.shuffleMode
            val nextMode = when {
                currentMode == ShuffleModeOption.SMART_SHUFFLE && isSmartShuffleEnabled() -> ShuffleModeOption.SMART_SHUFFLE
                shuffleModeEnabled -> ShuffleModeOption.REGULAR_SHUFFLE
                else -> ShuffleModeOption.NORMAL
            }
            _state.value = _state.value.copy(
                shuffleEnabled = nextMode != ShuffleModeOption.NORMAL,
                shuffleMode = nextMode
            )
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            val mode = repeatMode.toRepeatModeOption()
            desiredRepeatMode = mode
            _state.value = _state.value.copy(repeatMode = mode)
        }

        @OptIn(UnstableApi::class)
        override fun onPlayerError(error: PlaybackException) {
            val isCodecReclaimed = error.errorCode == PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED
            val currentTrack = _state.value.currentTrack
            val currentUri = currentTrack?.uriString.orEmpty()
            val stableUri = currentTrack?.stableId.orEmpty()
            val hasBackup = BackupStreamRegistry.hasBackup(currentUri) ||
                BackupStreamRegistry.wasRecentlySwitchedToBackup(currentUri) ||
                BackupStreamRegistry.wasRecentlySwitchedToBackup(stableUri)

            // Any error means this stream is not proven good: sustained
            // playback must be earned again before the healing budget
            // for this track may reset.
            resetSustainedPlayTracking()

            if (isCodecReclaimed || hasBackup) return

            if (currentTrack != null && currentTrack.isOnlineStream) {
                val recordedStatus = consumeRecordedHttpFailure(currentUri)
                    ?: consumeRecordedHttpFailure(stableUri)
                val extractedStatus = recordedStatus ?: extractHttpStatusCode(error)
                val effectiveCode = extractedStatus ?: error.errorCode
                val effectiveMsg = if (effectiveCode == 403) "HTTP 403 Forbidden" else error.message
                val resumePos = controller?.currentPosition?.coerceAtLeast(0L) ?: _state.value.positionMs
                val healingStarted = onRequestStreamHealing(currentTrack, resumePos, effectiveCode, effectiveMsg)
                if (healingStarted) {
                    _state.value = _state.value.copy(isSelfHealing = true, errorMessage = null)
                    return
                }
            }

            Log.e(TAG, "Player error code=${error.errorCode}", error)
            _state.value = _state.value.copy(
                isSelfHealing = false,
                errorMessage = "Audio playback failed: ${error.localizedMessage ?: "Unsupported stream or network error"}"
            )
        }
    }

    fun connect() {
        if (sessionSkipObserverJob?.isActive != true) {
            lastHandledSessionSkipRequest = AudioEngineBridge.sessionSkipNextRequests.value
            sessionSkipObserverJob = scope.launch(Dispatchers.Main) {
                AudioEngineBridge.sessionSkipNextRequests.collect { seq ->
                    if (seq > lastHandledSessionSkipRequest) {
                        lastHandledSessionSkipRequest = seq
                        skipNext()
                    }
                }
            }
        }
        if (controllerFuture != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener({
            runCatching {
                val mediaController = future.get()
                controller = mediaController
                mediaController.addListener(playerListener)
                applyDesiredRepeatMode(mediaController)
                val pending = pendingPlayRequest
                pendingPlayRequest = null
                if (pending != null) {
                    playQueue(
                        tracks = pending.tracks,
                        startIndex = pending.startIndex,
                        smartRecommendedIds = pending.smartRecommendedIds,
                        shuffleMode = pending.shuffleMode,
                        startPositionMs = pending.startPositionMs
                    )
                } else {
                    syncFromConnectedController(mediaController)
                }
            }
            .onFailure { error ->
                Log.w("AudioPlayerManager", "MediaController connection failed", error)
                // Forget the failed attempt so the next connect() retries.
                if (controllerFuture === future) {
                    MediaController.releaseFuture(future)
                    controllerFuture = null
                    controller = null
                }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun syncFromConnectedController(mediaController: MediaController) {
        val count = mediaController.mediaItemCount
        if (count <= 0) {
            controllerWindowStartIndex = 0
            controllerWindowSize = 0
            desiredRepeatMode = mediaController.repeatMode.toRepeatModeOption()
            _state.value = _state.value.copy(
                shuffleEnabled = mediaController.shuffleModeEnabled,
                repeatMode = mediaController.repeatMode.toRepeatModeOption()
            )
            return
        }

        val reconstructedItems = (0 until count).map { i -> mediaController.getMediaItemAt(i) }
        val reconstructedRaw = reconstructedItems.map { it.toTrackEntity() }
        // A controller reconnect can expose only a slice of the real
        // queue; never let it truncate a longer queue we already hold
        // for the same current track (queue "resetting" to a few songs).
        val existingCurrent = _state.value.currentTrack
        val reconstructedQueue = if (
            queueTracks.size > reconstructedRaw.size &&
            existingCurrent != null &&
            queueTracks.any { it.stableId == existingCurrent.stableId || it.uriString == existingCurrent.uriString } &&
            reconstructedRaw.any { it.stableId == existingCurrent.stableId || it.uriString == existingCurrent.uriString }
        ) {
            Log.w(
                TAG,
                "[QUEUE] reconnect exposed ${reconstructedRaw.size} items; " +
                    "preserving existing queue of ${queueTracks.size}"
            )
            queueTracks
        } else {
            reconstructedRaw
        }
        val reconstructedSmartIds = reconstructedItems.mapNotNullTo(HashSet()) { item ->
            if (item.mediaMetadata.extras?.getBoolean(EXTRA_IS_SMART_RECOMMENDATION, false) == true) {
                item.mediaId.takeIf { it.isNotBlank() }
            } else null
        }
        queueTracks = reconstructedQueue
        controllerWindowStartIndex = 0
        controllerWindowSize = reconstructedQueue.size
        val controllerCurrentId = mediaController.currentMediaItem?.mediaId
        val idx = reconstructedQueue.indexOfFirst {
            it.stableId == controllerCurrentId || it.uriString == controllerCurrentId
        }.takeIf { it >= 0 }
            ?: mediaController.currentMediaItemIndex.coerceIn(0, reconstructedQueue.lastIndex)
        val current = reconstructedQueue[idx]
        val isPlaying = mediaController.isPlaying
        val isBuffering = mediaController.playbackState == Player.STATE_BUFFERING
        val pos = mediaController.currentPosition.coerceAtLeast(0L)
        val dur = mediaController.duration.takeIf { it > 0 } ?: current.durationMs
        val inferredMode = when {
            isSmartShuffleEnabled() -> ShuffleModeOption.SMART_SHUFFLE
            mediaController.shuffleModeEnabled -> ShuffleModeOption.REGULAR_SHUFFLE
            else -> ShuffleModeOption.NORMAL
        }

        desiredRepeatMode = mediaController.repeatMode.toRepeatModeOption()
        lastStartedStableId = current.stableId
        lastTickTimeMs = System.currentTimeMillis()
        _state.value = _state.value.copy(
            queue = reconstructedQueue,
            currentTrack = current,
            currentIndex = idx,
            isPlaying = isPlaying,
            isBuffering = isBuffering,
            positionMs = pos,
            durationMs = dur,
            shuffleEnabled = inferredMode != ShuffleModeOption.NORMAL,
            shuffleMode = inferredMode,
            smartRecommendedIds = reconstructedSmartIds,
            repeatMode = mediaController.repeatMode.toRepeatModeOption()
        )

        scope.launch(Dispatchers.IO) {
            val dbTrack = trackDao.getTrackByUri(current.stableId) ?: trackDao.getTrackByUri(current.uriString)
            if (dbTrack != null) {
                val merged = current.copy(
                    isFavorite = dbTrack.isFavorite,
                    playCount = dbTrack.playCount,
                    totalPlayedMs = dbTrack.totalPlayedMs,
                    lastPlayedAtMs = dbTrack.lastPlayedAtMs
                )
                withContext(Dispatchers.Main) {
                    val updatedQueue = queueTracks.map { if (it.stableId == current.stableId) merged else it }
                    queueTracks = updatedQueue
                    if (_state.value.currentTrack?.stableId == current.stableId) {
                        _state.value = _state.value.copy(currentTrack = merged, queue = updatedQueue)
                    }
                }
            }
        }

        if (isPlaying || isBuffering) startProgressLoop() else stopProgressLoop()
        restoreSleepCountdownFromBridge()
    }

    fun disconnect() {
        sessionSkipObserverJob?.cancel()
        sessionSkipObserverJob = null
        flushAccumulatedListeningTime()
        stopProgressLoop()
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
    }

    fun playQueue(
        tracks: List<TrackEntity>,
        startIndex: Int = 0,
        smartRecommendedIds: Set<String> = emptySet(),
        shuffleMode: ShuffleModeOption = _state.value.shuffleMode,
        startPositionMs: Long = 0L,
        skipFuzzyDedup: Boolean = false
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post {
                playQueue(tracks, startIndex, smartRecommendedIds, shuffleMode, startPositionMs, skipFuzzyDedup)
            }
            return
        }
        if (tracks.isEmpty()) return
        // Starting a queue supersedes healing for whatever played
        // before; a late heal result must not overwrite this queue.
        onCancelStreamHealing()
        resetSustainedPlayTracking()
        try {
            val rawSafeIndex = startIndex.coerceIn(0, tracks.lastIndex)
            val targetTrack = tracks[rawSafeIndex]
            val seenStableIds = HashSet<String>(tracks.size * 2)
            val seenUris = HashSet<String>(tracks.size * 2)
            val hasOnlineInQueue = tracks.any { it.isOnlineStream }
            val runFuzzySameSongCheck = !skipFuzzyDedup &&
                ((hasOnlineInQueue && tracks.size <= 25) || (!hasOnlineInQueue && tracks.size <= 20))
            val dedupedTracks = ArrayList<TrackEntity>(tracks.size)
            for (t in tracks) {
                val isTarget = t.stableId == targetTrack.stableId || t.uriString == targetTrack.uriString
                if (!seenStableIds.add(t.stableId) || !seenUris.add(t.uriString)) {
                    continue
                }
                if (isTarget) {
                    dedupedTracks.add(t)
                    continue
                }
                if (runFuzzySameSongCheck) {
                    if (isSameCoreSong(targetTrack, t)) continue
                    if (dedupedTracks.any { isSameCoreSong(it, t) }) continue
                }
                dedupedTracks.add(t)
            }
            val finalTracks = dedupedTracks.ifEmpty { listOf(targetTrack) }
            val safeIndex = finalTracks.indexOfFirst {
                it.stableId == targetTrack.stableId || it.uriString == targetTrack.uriString
            }.coerceAtLeast(0)
            val safeStartPos = startPositionMs.coerceAtLeast(0L)
            queueTracks = finalTracks
            notifiedQueueEndForStableId = null
            lastReadyPrefetchStableId = null
            _state.value = _state.value.copy(
                queue = finalTracks,
                currentTrack = targetTrack,
                currentIndex = safeIndex,
                durationMs = targetTrack.durationMs,
                positionMs = safeStartPos,
                smartRecommendedIds = smartRecommendedIds,
                shuffleMode = shuffleMode,
                shuffleEnabled = shuffleMode != ShuffleModeOption.NORMAL,
                isSelfHealing = false,
                errorMessage = null
            )

            val stable = targetTrack.stableId
            if (stable != lastStartedStableId) {
                lastStartedStableId = stable
                scope.launch(Dispatchers.IO) {
                    if (targetTrack.isOnlineStream) trackDao.upsertOnlineTrackPreservingStats(targetTrack)
                    trackDao.recordTrackStarted(stable, System.currentTimeMillis())
                }
            }

            val c = controller
            if (c == null) {
                pendingPlayRequest = PendingPlayRequest(finalTracks, safeIndex, smartRecommendedIds, shuffleMode, safeStartPos)
                connect()
                return
            }
            pendingPlayRequest = null

            val (windowedTracks, localStartIndex) = sliceQueueWindow(finalTracks, safeIndex)
            controllerWindowStartIndex = safeIndex - localStartIndex
            controllerWindowSize = windowedTracks.size

            c.volume = 1.0f
            c.shuffleModeEnabled = (shuffleMode == ShuffleModeOption.REGULAR_SHUFFLE)
            c.setMediaItems(
                windowedTracks.map { it.toMediaItem(isSmartRecommendation = it.stableId in smartRecommendedIds) },
                localStartIndex,
                safeStartPos
            )
            applyDesiredRepeatMode(c)
            c.prepare()
            c.play()
            startProgressLoop()
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start playback: ${t.message}", t)
            _state.value = _state.value.copy(
                errorMessage = "Unable to start audio: ${t.localizedMessage ?: "Player error"}"
            )
        }
    }

    fun setShuffleModeOption(mode: ShuffleModeOption) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { setShuffleModeOption(mode) }
            return
        }
        _state.value = _state.value.copy(
            shuffleMode = mode,
            shuffleEnabled = mode != ShuffleModeOption.NORMAL
        )
        controller?.shuffleModeEnabled = (mode == ShuffleModeOption.REGULAR_SHUFFLE)
    }

    fun syncQueuePreservingCurrent(
        newQueueIn: List<TrackEntity>,
        smartRecommendedIdsIn: Set<String>,
        shuffleMode: ShuffleModeOption,
        allowQueueShrink: Boolean = false
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post {
                syncQueuePreservingCurrent(newQueueIn, smartRecommendedIdsIn, shuffleMode, allowQueueShrink)
            }
            return
        }
        if (newQueueIn.isEmpty()) return
        val current = _state.value.currentTrack
        // Guard: a background refresh rebuilding from the original
        // baseline must not collapse a long radio queue back to a few
        // songs mid-playback. Merge instead: keep existing order, append
        // genuinely new tracks. Only an explicit user action (turning
        // Smart Shuffle off) may shrink the queue.
        val shrinkBlocked = !allowQueueShrink &&
            current != null &&
            queueTracks.size > newQueueIn.size &&
            queueTracks.any { it.stableId == current.stableId || it.uriString == current.uriString } &&
            newQueueIn.any { it.stableId == current.stableId || it.uriString == current.uriString }
        val newQueue = if (shrinkBlocked) {
            val existingIds = queueTracks.map { it.stableId }.toSet()
            val additions = newQueueIn.filter { it.stableId !in existingIds }
            Log.w(
                TAG,
                "[QUEUE] blocked shrink ${queueTracks.size} -> ${newQueueIn.size}; " +
                    "merged ${additions.size} new tracks instead"
            )
            queueTracks + additions
        } else {
            newQueueIn
        }
        val smartRecommendedIds = if (shrinkBlocked) {
            (_state.value.smartRecommendedIds + smartRecommendedIdsIn)
                .intersect(newQueue.map { it.stableId }.toSet())
        } else {
            smartRecommendedIdsIn
        }
        val newCurrIdx = if (current != null) {
            newQueue.indexOfFirst { it.stableId == current.stableId || it.uriString == current.uriString }
        } else 0

        if (current == null || newCurrIdx < 0) {
            playQueue(newQueue, 0, smartRecommendedIds, shuffleMode)
            return
        }

        queueTracks = newQueue
        val c = controller
        if (c == null || c.mediaItemCount == 0) {
            _state.value = _state.value.copy(
                queue = newQueue,
                currentIndex = newCurrIdx,
                smartRecommendedIds = smartRecommendedIds,
                shuffleMode = shuffleMode,
                shuffleEnabled = shuffleMode != ShuffleModeOption.NORMAL
            )
            return
        }

        val (windowedTracks, localCurrIdx) = sliceQueueWindow(newQueue, newCurrIdx)
        val newWindowStart = newCurrIdx - localCurrIdx
        controllerWindowStartIndex = newWindowStart
        controllerWindowSize = windowedTracks.size

        c.shuffleModeEnabled = (shuffleMode == ShuffleModeOption.REGULAR_SHUFFLE)
        val currCtrlIdx = c.currentMediaItemIndex.coerceIn(0, (c.mediaItemCount - 1).coerceAtLeast(0))
        val currItem = c.getMediaItemAt(currCtrlIdx)
        val currentStillMatches = currItem.mediaId == current.stableId ||
            currItem.mediaId == current.uriString ||
            currItem.localConfiguration?.uri?.toString() == current.uriString

        if (!currentStillMatches) {
            val pos = c.currentPosition.coerceAtLeast(0L)
            val wasPlaying = c.isPlaying || c.playWhenReady
            c.setMediaItems(
                windowedTracks.map { it.toMediaItem(isSmartRecommendation = it.stableId in smartRecommendedIds) },
                localCurrIdx,
                pos
            )
            applyDesiredRepeatMode(c)
            c.prepare()
            if (wasPlaying) c.play()
        } else {
            val expectedIds = windowedTracks.map { it.stableId }
            val existingIds = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId }
            if (expectedIds != existingIds) {
                val itemCount = c.mediaItemCount
                if (currCtrlIdx + 1 < itemCount) {
                    c.removeMediaItems(currCtrlIdx + 1, itemCount)
                }
                if (currCtrlIdx > 0) {
                    c.removeMediaItems(0, currCtrlIdx)
                }
                val before = windowedTracks.take(localCurrIdx)
                if (before.isNotEmpty()) {
                    c.addMediaItems(0, before.map { it.toMediaItem(isSmartRecommendation = it.stableId in smartRecommendedIds) })
                }
                val after = windowedTracks.drop(localCurrIdx + 1)
                if (after.isNotEmpty()) {
                    c.addMediaItems(after.map { it.toMediaItem(isSmartRecommendation = it.stableId in smartRecommendedIds) })
                }
            }
        }

        _state.value = _state.value.copy(
            queue = newQueue,
            currentIndex = newCurrIdx,
            smartRecommendedIds = smartRecommendedIds,
            shuffleMode = shuffleMode,
            shuffleEnabled = shuffleMode != ShuffleModeOption.NORMAL
        )
    }

    fun markSmartRecommendationSaved(stableId: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { markSmartRecommendationSaved(stableId) }
            return
        }
        val updatedIds = _state.value.smartRecommendedIds - stableId
        _state.value = _state.value.copy(smartRecommendedIds = updatedIds)
        val c = controller ?: return
        val idx = queueTracks.indexOfFirst { it.stableId == stableId }
        if (idx in 0 until c.mediaItemCount && idx != c.currentMediaItemIndex) {
            c.replaceMediaItem(idx, queueTracks[idx].toMediaItem(isSmartRecommendation = false))
        }
    }

    fun replaceHealedCurrentTrack(healedTrack: TrackEntity, resumePositionMs: Long) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { replaceHealedCurrentTrack(healedTrack, resumePositionMs) }
            return
        }
        val c = controller ?: return
        // Stale-result guard: healing is asynchronous and the user may
        // have moved to another track meanwhile. Only swap the stream
        // if the healed track is still the current one, in both the UI
        // state and the controller window; otherwise drop the result
        // instead of overwriting the new track.
        val current = _state.value.currentTrack
        val idx = c.currentMediaItemIndex
        val controllerMediaId = if (idx in 0 until c.mediaItemCount) {
            c.getMediaItemAt(idx).mediaId
        } else {
            null
        }
        val stillCurrent = current != null &&
            (current.stableId == healedTrack.stableId ||
                current.stableId == healedTrack.canonicalUri) &&
            (controllerMediaId == healedTrack.stableId ||
                controllerMediaId == current.stableId ||
                controllerMediaId == current.uriString)
        if (!stillCurrent) {
            Log.w(
                TAG,
                "Dropping stale healed stream for ${healedTrack.stableId}; " +
                    "current is ${current?.stableId}"
            )
            return
        }
        // Respect a pause pressed while healing ran: playWhenReady is
        // false only if the user (or focus loss) paused, so resume
        // playback only when it was still wanted.
        val resumePlay = c.playWhenReady
        queueTracks = queueTracks.map {
            if (it.stableId == healedTrack.stableId || it.uriString == healedTrack.uriString) healedTrack else it
        }
        _state.value = _state.value.copy(
            queue = queueTracks,
            currentTrack = healedTrack,
            isSelfHealing = false,
            errorMessage = null
        )
        // The replacement stream must prove itself again: re-fire the
        // ready/prefetch signal and re-earn the sustained-playback
        // healing-budget reset.
        lastReadyPrefetchStableId = null
        resetSustainedPlayTracking()
        runCatching {
            c.replaceMediaItem(idx, healedTrack.toMediaItem())
            c.seekTo(idx, resumePositionMs.coerceAtLeast(0L))
            c.prepare()
            if (resumePlay) c.play()
        }.onFailure { t ->
            Log.e(TAG, "Failed to swap healed stream: ${t.message}", t)
            _state.value = _state.value.copy(
                isSelfHealing = false,
                errorMessage = "Recovered stream failed to start."
            )
        }
    }

    fun setSelfHealingStatus(healing: Boolean, errorMessage: String? = null) {
        _state.value = _state.value.copy(
            isSelfHealing = healing,
            errorMessage = errorMessage ?: if (healing) null else _state.value.errorMessage
        )
    }

    fun togglePlayPause() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause()
        } else if (c.playbackState == Player.STATE_IDLE && c.mediaItemCount > 0) {
            val resumePos = c.currentPosition.takeIf { it > 0L } ?: _state.value.positionMs.coerceAtLeast(0L)
            if (c.volume < 0.99f) c.volume = 1.0f
            if (resumePos > 0L) c.seekTo(resumePos)
            c.prepare()
            c.play()
        } else if (c.playbackState == Player.STATE_IDLE && queueTracks.isNotEmpty()) {
            playQueue(
                tracks = queueTracks,
                startIndex = _state.value.currentIndex.coerceAtLeast(0),
                startPositionMs = _state.value.positionMs.coerceAtLeast(0L)
            )
        } else {
            if (c.volume < 0.99f) c.volume = 1.0f
            c.play()
        }
    }

    fun pausePlayback() {
        controller?.pause()
    }

    /**
     * True while playback is wanted (playing, buffering toward play, or
     * errored with playWhenReady still set). False only after an
     * explicit pause/focus-loss pause, unlike isPlaying which is also
     * false in the error state. Recovery paths use this so they never
     * force playback over a user pause.
     */
    fun isPlaybackWanted(): Boolean = controller?.playWhenReady == true

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        controller?.seekTo(clamped)
        _state.value = _state.value.copy(positionMs = clamped)
    }

    fun skipNext() {
        // Next supersedes healing for the track being left, whichever
        // branch below actually performs the move.
        onCancelStreamHealing()
        val c = controller ?: return
        val currentTrack = _state.value.currentTrack
        val posMs = c.currentPosition.coerceAtLeast(0L)
        if (currentTrack != null) {
            val isSmartRec = currentTrack.stableId in _state.value.smartRecommendedIds
            onManualSkipNext(currentTrack, posMs, isSmartRec)
        }
        val globalIdx = _state.value.currentIndex
        if (c.hasNextMediaItem()) {
            c.seekToNextMediaItem()
        } else if (globalIdx >= 0 && globalIdx + 1 < queueTracks.size) {
            playQueue(
                tracks = queueTracks,
                startIndex = globalIdx + 1,
                smartRecommendedIds = _state.value.smartRecommendedIds,
                shuffleMode = _state.value.shuffleMode
            )
        } else {
            if (currentTrack != null && c.repeatMode == Player.REPEAT_MODE_OFF &&
                (currentTrack.isOnlineStream || isSmartShuffleEnabled())
            ) {
                notifiedQueueEndForStableId = currentTrack.stableId
                onQueueEnded(currentTrack)
            } else if (queueTracks.size > 1 || (queueTracks.isNotEmpty() && c.repeatMode != Player.REPEAT_MODE_OFF)) {
                if (controllerWindowStartIndex > 0) {
                    playQueue(
                        tracks = queueTracks,
                        startIndex = 0,
                        smartRecommendedIds = _state.value.smartRecommendedIds,
                        shuffleMode = _state.value.shuffleMode
                    )
                } else {
                    c.seekTo(0, 0L)
                }
            }
        }
    }

    fun skipPrevious() {
        val c = controller ?: return
        val globalIdx = _state.value.currentIndex
        if (c.currentPosition > 3500L) {
            // Restarting the same track: healing for it stays valid.
            c.seekTo(0L)
        } else if (c.hasPreviousMediaItem()) {
            onCancelStreamHealing()
            c.seekToPreviousMediaItem()
        } else if (globalIdx > 0 && globalIdx - 1 in queueTracks.indices) {
            onCancelStreamHealing()
            playQueue(
                tracks = queueTracks,
                startIndex = globalIdx - 1,
                smartRecommendedIds = _state.value.smartRecommendedIds,
                shuffleMode = _state.value.shuffleMode
            )
        } else {
            c.seekTo(0L)
        }
    }

    fun seekToQueueIndex(index: Int) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { seekToQueueIndex(index) }
            return
        }
        if (index !in queueTracks.indices) return
        val c = controller ?: return
        val targetTrack = queueTracks[index]
        // Jumping to a different queue entry supersedes healing for the
        // track being left (the playQueue branch cancels again, which
        // is harmless).
        if (targetTrack.stableId != _state.value.currentTrack?.stableId) {
            onCancelStreamHealing()
            resetSustainedPlayTracking()
        }
        val localIdx = index - controllerWindowStartIndex
        if (localIdx in 0 until c.mediaItemCount &&
            c.getMediaItemAt(localIdx).mediaId == targetTrack.stableId
        ) {
            notifiedQueueEndForStableId = null
            lastReadyPrefetchStableId = null
            _state.value = _state.value.copy(
                currentTrack = targetTrack,
                currentIndex = index,
                positionMs = 0L,
                durationMs = targetTrack.durationMs,
                isSelfHealing = false,
                errorMessage = null
            )
            c.seekTo(localIdx, 0L)
            c.prepare()
            c.play()
        } else {
            playQueue(
                tracks = queueTracks,
                startIndex = index,
                smartRecommendedIds = _state.value.smartRecommendedIds,
                shuffleMode = _state.value.shuffleMode
            )
        }
    }

    fun toggleShuffle() {
        val next = _state.value.shuffleMode.next()
        setShuffleModeOption(next)
    }

    fun cycleRepeatMode() {
        // Cycle from the UI state and update it immediately, so the
        // button always responds. Previously this returned silently
        // when the controller was not connected yet and the tap was
        // lost; now the choice is stored and applied on connect.
        val next = when (_state.value.repeatMode) {
            RepeatModeOption.OFF -> RepeatModeOption.ALL
            RepeatModeOption.ALL -> RepeatModeOption.ONE
            RepeatModeOption.ONE -> RepeatModeOption.OFF
        }
        desiredRepeatMode = next
        _state.value = _state.value.copy(repeatMode = next)
        controller?.let { applyDesiredRepeatMode(it) }
    }

    fun resetSessionTimer() {
        _state.value = _state.value.copy(sessionListenedMs = 0L)
    }

    fun setSleepTimerMinutes(minutes: Int?) {
        sleepTimerJob?.cancel()
        if (minutes == null || minutes <= 0) {
            AudioEngineBridge.setSleepTimerDeadlineMs(null)
            _state.value = _state.value.copy(sleepTimerRemainingMs = null)
            return
        }
        // The deadline lives in the bridge and is enforced by
        // PlaybackService, so it still fires after the app task is
        // swiped away; this job only drives the countdown display.
        val deadlineMs = System.currentTimeMillis() + minutes * 60_000L
        AudioEngineBridge.setSleepTimerDeadlineMs(deadlineMs)
        startSleepCountdown(deadlineMs)
    }

    private fun startSleepCountdown(deadlineMs: Long) {
        sleepTimerJob?.cancel()
        _state.value = _state.value.copy(
            sleepTimerRemainingMs = (deadlineMs - System.currentTimeMillis()).coerceAtLeast(0L)
        )
        sleepTimerJob = scope.launch {
            while (isActive) {
                val remaining = deadlineMs - System.currentTimeMillis()
                if (remaining <= 0L) break
                _state.value = _state.value.copy(sleepTimerRemainingMs = remaining)
                delay(minOf(1000L, remaining))
            }
            if (isActive) {
                // Service normally pauses first; this is only a fallback
                // for when the service is not running.
                pausePlayback()
                AudioEngineBridge.setSleepTimerDeadlineMs(null)
                _state.value = _state.value.copy(sleepTimerRemainingMs = null)
            }
        }
    }

    private fun restoreSleepCountdownFromBridge() {
        val deadlineMs = AudioEngineBridge.sleepTimerDeadlineMs.value ?: return
        if (deadlineMs > System.currentTimeMillis()) {
            startSleepCountdown(deadlineMs)
        } else {
            AudioEngineBridge.setSleepTimerDeadlineMs(null)
        }
    }

    fun clearError() {
        _state.value = _state.value.copy(errorMessage = null)
    }

    fun updateTrackInQueue(updated: TrackEntity) {
        queueTracks = queueTracks.map {
            if (it.stableId == updated.stableId || it.uriString == updated.uriString) updated else it
        }
        val current = _state.value.currentTrack
        _state.value = _state.value.copy(
            queue = queueTracks,
            currentTrack = if (current != null && (current.stableId == updated.stableId || current.uriString == updated.uriString)) {
                updated
            } else current
        )
    }

    fun appendResolvedTrackIfMissing(resolved: TrackEntity) {
        if (!resolved.uriString.startsWith("http", ignoreCase = true)) return
        appendSmartShuffleTrackIfMissing(resolved)
    }

    /**
     * Forward byte pre-cache (Vivi/Metrolist lesson): download the
     * first 512KB of the next tracks into the stream cache under
     * their stable cache key, so Next starts from disk instead of
     * the network. Blocking; call from IO. Failures are silent.
     */
    @OptIn(UnstableApi::class)
    fun preCacheTrackBytes(tracks: List<TrackEntity>, bytesPerTrack: Long = 512L * 1024L) {
        val candidates = tracks.filter {
            it.uriString.startsWith("http", ignoreCase = true) &&
                !isHlsMediaSource(it.uriString, it.mimeType)
        }.take(2)
        if (candidates.isEmpty()) return
        val appContext = context.applicationContext
        val streamCache = runCatching { AudioStreamCacheHolder.getOrCreate(appContext) }
            .getOrNull() ?: return
        val upstream = ChunkedDataSource.Factory(
            okHttpClient = SharedYouTubeHttpClient.instance,
            streamResolver = StreamResolver.getInstance(appContext)
        )
        val factory = CacheDataSource.Factory()
            .setCache(streamCache)
            .setUpstreamDataSourceFactory(upstream)
            .setCacheWriteDataSinkFactory(
                CacheDataSink.Factory()
                    .setCache(streamCache)
                    .setFragmentSize(CacheDataSink.DEFAULT_FRAGMENT_SIZE)
            )
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        for (track in candidates) {
            runCatching {
                if (streamCache.isCached(track.stableId, 0L, bytesPerTrack)) return@runCatching
                val spec = DataSpec.Builder()
                    .setUri(Uri.parse(track.uriString))
                    .setKey(track.stableId)
                    .setPosition(0L)
                    .setLength(bytesPerTrack)
                    .build()
                CacheWriter(factory.createDataSource(), spec, null, null).cache()
                Log.i(TAG, "Pre-cached ${bytesPerTrack / 1024}KB for ${track.title}")
            }.onFailure { Log.w(TAG, "Pre-cache failed for ${track.title}: ${it.message}") }
        }
    }

    fun appendSmartShuffleTrackIfMissing(track: TrackEntity, isSmartRecommendation: Boolean = false): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { appendSmartShuffleTrackIfMissing(track, isSmartRecommendation) }
            return false
        }
        if (track.uriString.isBlank()) return false
        // Repeat on means the current queue loops as-is; a refill that
        // was already in flight when the user enabled repeat must not
        // extend it with new recommendations.
        if (_state.value.repeatMode != RepeatModeOption.OFF) return false
        if (queueTracks.any { it.stableId == track.stableId || it.uriString == track.uriString }) return false
        if (queueTracks.size <= 30 && queueTracks.any { isSameCoreSong(it, track) }) return false
        val newSmartIds = if (isSmartRecommendation) {
            _state.value.smartRecommendedIds + track.stableId
        } else {
            _state.value.smartRecommendedIds
        }
        queueTracks = queueTracks + track
        _state.value = _state.value.copy(queue = queueTracks, smartRecommendedIds = newSmartIds)
        controller?.addMediaItem(track.toMediaItem(isSmartRecommendation = isSmartRecommendation))
        return true
    }

    fun replaceOrAppendNextPrebufferedTrack(
        currentTrackStableId: String,
        nextTrack: TrackEntity,
        isSmartRecommendation: Boolean = false
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post {
                replaceOrAppendNextPrebufferedTrack(currentTrackStableId, nextTrack, isSmartRecommendation)
            }
            return
        }
        if (nextTrack.uriString.isBlank()) return
        val active = _state.value.currentTrack ?: return
        if (active.stableId != currentTrackStableId) return

        val c = controller ?: return
        val currentIdx = c.currentMediaItemIndex.takeIf { it >= 0 }
            ?: queueTracks.indexOfFirst { it.stableId == currentTrackStableId }
        if (currentIdx < 0) return

        val nextIdx = currentIdx + 1
        if (nextIdx < queueTracks.size) {
            val existingNext = queueTracks[nextIdx]
            if (existingNext.stableId == nextTrack.stableId || isSameCoreSong(existingNext, nextTrack)) {
                val updatedQueue = queueTracks.toMutableList().also { it[nextIdx] = nextTrack }
                val keepSmart = isSmartRecommendation || (existingNext.stableId in _state.value.smartRecommendedIds)
                val updatedIds = if (keepSmart) _state.value.smartRecommendedIds + nextTrack.stableId else _state.value.smartRecommendedIds
                queueTracks = updatedQueue
                _state.value = _state.value.copy(queue = updatedQueue, smartRecommendedIds = updatedIds)
                if (nextIdx < c.mediaItemCount) {
                    val existingItemUri = c.getMediaItemAt(nextIdx).localConfiguration?.uri?.toString()
                    if (existingItemUri != nextTrack.uriString) {
                        c.replaceMediaItem(nextIdx, nextTrack.toMediaItem(isSmartRecommendation = keepSmart))
                    }
                }
            }
            return
        }

        // Appending a new song past the queue end would break repeat
        // (the loop would grow instead of wrapping). Replacing the
        // existing next track above stays allowed.
        if (_state.value.repeatMode != RepeatModeOption.OFF) return
        if (queueTracks.any {
                it.stableId == nextTrack.stableId || it.uriString == nextTrack.uriString || isSameCoreSong(it, nextTrack)
            }
        ) return

        val updatedIds = if (isSmartRecommendation) {
            _state.value.smartRecommendedIds + nextTrack.stableId
        } else {
            _state.value.smartRecommendedIds
        }
        queueTracks = queueTracks + nextTrack
        _state.value = _state.value.copy(queue = queueTracks, smartRecommendedIds = updatedIds)
        c.addMediaItem(nextTrack.toMediaItem(isSmartRecommendation = isSmartRecommendation))
    }

    fun removeTrackFromQueue(uriString: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { removeTrackFromQueue(uriString) }
            return
        }
        val idx = queueTracks.indexOfFirst { it.uriString == uriString || it.stableId == uriString }
        if (idx < 0) return
        val removedStableId = queueTracks[idx].stableId
        val newSmartIds = _state.value.smartRecommendedIds - removedStableId - uriString
        val newQueue = queueTracks.filterNot { it.uriString == uriString || it.stableId == uriString }
        queueTracks = newQueue
        val c = controller
        if (newQueue.isEmpty()) {
            c?.stop()
            c?.clearMediaItems()
            _state.value = _state.value.copy(
                queue = emptyList(),
                currentTrack = null,
                currentIndex = -1,
                smartRecommendedIds = emptySet(),
                isPlaying = false,
                positionMs = 0L,
                durationMs = 0L
            )
            return
        }
        val wasCurrent = _state.value.currentTrack?.let { it.uriString == uriString || it.stableId == uriString } == true
        if (wasCurrent) {
            val nextIdx = idx.coerceIn(0, newQueue.lastIndex)
            playQueue(
                tracks = newQueue,
                startIndex = nextIdx,
                smartRecommendedIds = newSmartIds,
                shuffleMode = _state.value.shuffleMode
            )
            return
        }
        val localIdx = idx - controllerWindowStartIndex
        if (c != null && localIdx in 0 until c.mediaItemCount) {
            c.removeMediaItem(localIdx)
            controllerWindowSize = (controllerWindowSize - 1).coerceAtLeast(0)
        } else if (idx < controllerWindowStartIndex) {
            controllerWindowStartIndex = (controllerWindowStartIndex - 1).coerceAtLeast(0)
        }
        val newCurrIdx = newQueue.indexOfFirst { it.stableId == _state.value.currentTrack?.stableId }
        _state.value = _state.value.copy(
            queue = newQueue,
            currentIndex = newCurrIdx,
            smartRecommendedIds = newSmartIds
        )
    }

    private fun stopProgressLoop() {
        progressJob?.cancel()
        progressJob = null
    }

    private fun startProgressLoop() {
        if (progressJob?.isActive == true) return
        lastTickTimeMs = System.currentTimeMillis()
        progressJob = scope.launch {
            while (isActive) {
                val c = controller
                if (c != null) {
                    val now = System.currentTimeMillis()
                    val pos = c.currentPosition.coerceAtLeast(0L)
                    val dur = c.duration.takeIf { it > 0 } ?: _state.value.currentTrack?.durationMs ?: 0L
                    val playing = c.isPlaying
                    val buffering = c.playbackState == Player.STATE_BUFFERING

                    var newSessionMs = _state.value.sessionListenedMs
                    if (playing) {
                        val delta = (now - lastTickTimeMs).coerceIn(0L, 1500L)
                        newSessionMs += delta
                        pendingUnflushedMs += delta
                        if (pendingUnflushedMs >= 4000L) flushAccumulatedListeningTime()
                        // Sustained actual playback proves the stream
                        // good; only then may the healing budget reset.
                        // Pausing simply stops accumulating, and any
                        // error/transition/replacement resets tracking.
                        val playingTrack = _state.value.currentTrack
                        if (playingTrack != null && playingTrack.isOnlineStream) {
                            if (sustainedPlayStableId != playingTrack.stableId) {
                                sustainedPlayStableId = playingTrack.stableId
                                sustainedPlayMs = 0L
                            }
                            sustainedPlayMs += delta
                            if (sustainedPlayMs >= HEALING_BUDGET_RESET_PLAY_MS &&
                                sustainedPlayNotifiedStableId != playingTrack.stableId
                            ) {
                                sustainedPlayNotifiedStableId = playingTrack.stableId
                                onStreamPlaybackSucceeded(playingTrack)
                            }
                        }
                    }
                    lastTickTimeMs = now

                    _state.value = _state.value.copy(
                        positionMs = pos,
                        durationMs = dur,
                        isPlaying = playing,
                        isBuffering = buffering,
                        sessionListenedMs = newSessionMs
                    )
                    if (!playing && !buffering) {
                        progressJob = null
                        break
                    }
                }
                delay(500L)
            }
        }
    }

    private fun flushAccumulatedListeningTime() {
        val delta = pendingUnflushedMs
        if (delta <= 0L) return
        pendingUnflushedMs = 0L
        val current = _state.value.currentTrack ?: return
        val stableId = current.stableId
        val now = System.currentTimeMillis()
        val dateKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
        scope.launch(Dispatchers.IO) {
            if (current.isOnlineStream) trackDao.upsertOnlineTrackPreservingStats(current)
            trackDao.addPlayedDuration(stableId, delta, now)
            val existingDaily = dailyListeningDao.getByDateKey(dateKey)
            dailyListeningDao.upsertDaily(
                DailyListeningEntity(
                    dateKey = dateKey,
                    totalListenedMs = (existingDaily?.totalListenedMs ?: 0L) + delta
                )
            )
        }
    }

    private fun TrackEntity.toMediaItem(isSmartRecommendation: Boolean = false): MediaItem =
        buildMediaItemForTrack(this, isSmartRecommendation)

    private fun MediaItem.toTrackEntity(): TrackEntity {
        val extras = mediaMetadata.extras
        val localUri = localConfiguration?.uri?.toString().orEmpty()
        val uriStr = extras?.getString(EXTRA_URI_STRING)?.takeIf { it.isNotBlank() } ?: localUri.ifBlank { mediaId }
        val canonical = extras?.getString(EXTRA_CANONICAL_URI)?.takeIf { it.isNotBlank() } ?: mediaId.ifBlank { uriStr }
        return TrackEntity(
            uriString = uriStr,
            canonicalUri = canonical,
            mediaStoreId = extras?.getLong(EXTRA_MEDIA_STORE_ID, 0L) ?: 0L,
            title = extras?.getString(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
                ?: mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() } ?: "Enbees Track",
            artist = extras?.getString(EXTRA_ARTIST)?.takeIf { it.isNotBlank() }
                ?: mediaMetadata.artist?.toString()?.takeIf { it.isNotBlank() } ?: "Artis Tidak Diketahui",
            album = extras?.getString(EXTRA_ALBUM)?.takeIf { it.isNotBlank() }
                ?: mediaMetadata.albumTitle?.toString()?.takeIf { it.isNotBlank() } ?: "Enbees Music",
            albumId = extras?.getLong(EXTRA_ALBUM_ID, 0L) ?: 0L,
            durationMs = extras?.getLong(EXTRA_DURATION_MS, 0L) ?: 0L,
            folderName = extras?.getString(EXTRA_FOLDER_NAME)?.ifBlank { "Internal" } ?: "Internal",
            filePath = extras?.getString(EXTRA_FILE_PATH)?.takeIf { it.isNotBlank() }
                ?: mediaMetadata.artworkUri?.toString().orEmpty(),
            fileSizeBytes = extras?.getLong(EXTRA_FILE_SIZE_BYTES, 0L) ?: 0L,
            mimeType = extras?.getString(EXTRA_MIME_TYPE).orEmpty(),
            formatLabel = extras?.getString(EXTRA_FORMAT_LABEL)?.ifBlank { "AUDIO" } ?: "AUDIO",
            sampleRateHz = extras?.getInt(EXTRA_SAMPLE_RATE_HZ, 44100) ?: 44100,
            bitDepth = extras?.getInt(EXTRA_BIT_DEPTH, 16) ?: 16,
            bitrateKbps = extras?.getInt(EXTRA_BITRATE_KBPS, 0) ?: 0,
            channels = extras?.getInt(EXTRA_CHANNELS, 2) ?: 2,
            isLossless = extras?.getBoolean(EXTRA_IS_LOSSLESS, false) ?: false,
            isHiRes = extras?.getBoolean(EXTRA_IS_HIRES, false) ?: false,
            dateAddedSec = extras?.getLong(EXTRA_DATE_ADDED_SEC, 0L) ?: 0L,
            isFavorite = extras?.getBoolean(EXTRA_IS_FAVORITE, false) ?: false,
            isImportedSaf = extras?.getBoolean(EXTRA_IS_IMPORTED_SAF, false) ?: false
        )
    }

    companion object {
        private const val TAG = "AudioPlayerManager"
        // Accumulated isPlaying time that proves a stream good enough
        // to reset its per-video healing budget.
        private const val HEALING_BUDGET_RESET_PLAY_MS = 10_000L
        const val STREAM_MIN_BUFFER_MS = 45_000
        const val STREAM_MIN_BUFFER_LOW_RAM_MS = 30_000
        const val STREAM_MAX_BUFFER_MS = 90_000
        const val STREAM_MAX_BUFFER_LOW_RAM_MS = 60_000
        // Start fast: ~0.45s of media is enough to begin on a healthy
        // connection while the 20s minimum buffer keeps filling behind
        // playback. The old 1.5s/3s values added a full second of
        // silence to every cold click and every Next.
        const val STREAM_PLAYBACK_BUFFER_MS = 250
        const val STREAM_PLAYBACK_BUFFER_LOW_RAM_MS = 400
        const val STREAM_REBUFFER_MS = 1_000
        const val STREAM_REBUFFER_MS_LOW_RAM = 1_400
        private const val EXTRA_URI_STRING = "enbees_uri"
        private const val EXTRA_CANONICAL_URI = "enbees_canonical_uri"
        private const val EXTRA_MEDIA_STORE_ID = "enbees_ms_id"
        private const val EXTRA_TITLE = "enbees_title"
        private const val EXTRA_ARTIST = "enbees_artist"
        private const val EXTRA_ALBUM = "enbees_album"
        private const val EXTRA_ALBUM_ID = "enbees_album_id"
        private const val EXTRA_DURATION_MS = "enbees_duration"
        private const val EXTRA_FOLDER_NAME = "enbees_folder"
        private const val EXTRA_FILE_PATH = "enbees_path"
        private const val EXTRA_FILE_SIZE_BYTES = "enbees_size"
        private const val EXTRA_MIME_TYPE = "enbees_mime"
        private const val EXTRA_FORMAT_LABEL = "enbees_fmt"
        private const val EXTRA_SAMPLE_RATE_HZ = "enbees_sr"
        private const val EXTRA_BIT_DEPTH = "enbees_bits"
        private const val EXTRA_BITRATE_KBPS = "enbees_kbps"
        private const val EXTRA_CHANNELS = "enbees_ch"
        private const val EXTRA_IS_LOSSLESS = "enbees_lossless"
        private const val EXTRA_IS_HIRES = "enbees_hires"
        private const val EXTRA_DATE_ADDED_SEC = "enbees_added"
        private const val EXTRA_IS_FAVORITE = "enbees_fav"
        private const val EXTRA_IS_IMPORTED_SAF = "enbees_saf"
        private const val EXTRA_IS_SMART_RECOMMENDATION = "enbees_smart_rec"

        fun shouldTriggerAutoAdvanceOnEnded(
            durationMs: Long,
            currentPositionMs: Long,
            repeatMode: Int,
            hasNextMediaItem: Boolean
        ): Boolean {
            if (repeatMode != Player.REPEAT_MODE_OFF || hasNextMediaItem) return false
            if (durationMs <= 0L) return false
            val thresholdMs = (durationMs - 2000L).coerceAtLeast(0L)
            return currentPositionMs >= thresholdMs
        }

        const val MAX_CONTROLLER_QUEUE_ITEMS = 48
        private const val WINDOW_PRIOR_TRACKS = 24
        private const val MAX_INLINE_ARTWORK_BYTES = 48_000

        fun sliceQueueWindow(
            tracks: List<TrackEntity>,
            targetIndex: Int,
            maxItems: Int = MAX_CONTROLLER_QUEUE_ITEMS
        ): Pair<List<TrackEntity>, Int> {
            if (tracks.isEmpty()) return emptyList<TrackEntity>() to 0
            val safeTarget = targetIndex.coerceIn(0, tracks.lastIndex)
            if (tracks.size <= maxItems || maxItems <= 0) {
                return tracks to safeTarget
            }
            val start = (safeTarget - WINDOW_PRIOR_TRACKS)
                .coerceAtMost(tracks.size - maxItems)
                .coerceAtLeast(0)
            val endExclusive = (start + maxItems).coerceAtMost(tracks.size)
            return tracks.subList(start, endExclusive) to (safeTarget - start)
        }

        @OptIn(UnstableApi::class)
        fun buildMediaItemForTrack(
            track: TrackEntity,
            isSmartRecommendation: Boolean = false,
            includeArtworkData: Boolean = false
        ): MediaItem {
            val artworkUri = when {
                track.filePath.startsWith("http", ignoreCase = true) -> Uri.parse(track.filePath)
                track.albumId > 0L -> Uri.parse("content://media/external/audio/albumart/${track.albumId}")
                else -> null
            }
            val artworkBytes = if (includeArtworkData && artworkUri == null) {
                (AlbumArtResolver.peekMemory(track.uriString) ?: AlbumArtResolver.peekMemory(track.stableId))
                    ?.takeIf { it.size <= MAX_INLINE_ARTWORK_BYTES }
            } else null

            val extras = Bundle().apply {
                putString(EXTRA_URI_STRING, track.uriString)
                putString(EXTRA_CANONICAL_URI, track.canonicalUri)
                putLong(EXTRA_MEDIA_STORE_ID, track.mediaStoreId)
                putString(EXTRA_TITLE, track.title)
                putString(EXTRA_ARTIST, track.artist)
                putString(EXTRA_ALBUM, track.album)
                putLong(EXTRA_ALBUM_ID, track.albumId)
                putLong(EXTRA_DURATION_MS, track.durationMs)
                putString(EXTRA_FOLDER_NAME, track.folderName)
                putString(EXTRA_FILE_PATH, track.filePath)
                putLong(EXTRA_FILE_SIZE_BYTES, track.fileSizeBytes)
                putString(EXTRA_MIME_TYPE, track.mimeType)
                putString(EXTRA_FORMAT_LABEL, track.formatLabel)
                putInt(EXTRA_SAMPLE_RATE_HZ, track.sampleRateHz)
                putInt(EXTRA_BIT_DEPTH, track.bitDepth)
                putInt(EXTRA_BITRATE_KBPS, track.bitrateKbps)
                putInt(EXTRA_CHANNELS, track.channels)
                putBoolean(EXTRA_IS_LOSSLESS, track.isLossless)
                putBoolean(EXTRA_IS_HIRES, track.isHiRes)
                putLong(EXTRA_DATE_ADDED_SEC, track.dateAddedSec)
                putBoolean(EXTRA_IS_FAVORITE, track.isFavorite)
                putBoolean(EXTRA_IS_IMPORTED_SAF, track.isImportedSaf)
                putBoolean(EXTRA_IS_SMART_RECOMMENDATION, isSmartRecommendation)
            }

            val metadata = MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(track.artist)
                .setAlbumTitle(track.album)
                .setExtras(extras)
                .apply {
                    if (artworkUri != null) {
                        setArtworkUri(artworkUri)
                    } else if (artworkBytes != null) {
                        setArtworkData(artworkBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                    }
                }
                .build()

            return MediaItem.Builder()
                .setMediaId(track.stableId)
                .setUri(Uri.parse(track.uriString))
                .apply {
                    if (isHlsMediaSource(track.uriString, track.mimeType)) {
                        setMimeType(MimeTypes.APPLICATION_M3U8)
                    } else if (track.uriString.startsWith("enbees://", ignoreCase = true) ||
                        track.uriString.startsWith("http", ignoreCase = true)
                    ) {
                        // Stable cache key: signed stream URLs change on
                        // every resolve, so URL-keyed cache entries were
                        // never hit on replay/Next. Key by track instead.
                        setCustomCacheKey(track.stableId)
                    }
                }
                .setMediaMetadata(metadata)
                .build()
        }

        fun isHlsMediaSource(uriString: String, mimeType: String? = null): Boolean {
            val mime = mimeType.orEmpty()
            val url = uriString.lowercase()
            return mime.equals(MimeTypes.APPLICATION_M3U8, ignoreCase = true) ||
                mime.equals("application/vnd.apple.mpegurl", ignoreCase = true) ||
                mime.equals("audio/mpegurl", ignoreCase = true) ||
                url.contains(".m3u8") ||
                url.contains("/manifest/hls") ||
                url.contains("cf-hls-media.sndcdn.com") ||
                url.contains("cf-hls-opus-media.sndcdn.com") ||
                (url.contains("sndcdn.com") && url.contains("/playlist/"))
        }

        @Volatile
        private var usbDacDetector: UsbDacDetector? = null
        @Volatile
        private var usbBitPerfect14Manager: UsbBitPerfect14Manager? = null
        @Volatile
        private var usbUserSpaceDriver: UsbUserSpaceDriver? = null
        @Volatile
        private var lastConfiguredPcmFormat: Format? = null
        @Volatile
        private var activeServicePlayer: ExoPlayer? = null
        @Volatile
        private var lastUsbLockSignature: String? = null
        @Volatile
        private var lastConfiguredPcmSignature: String? = null
        @Volatile
        private var usbFallbackSignature: String? = null
        private val isRefreshingUsb = AtomicBoolean(false)
        private val usbRefreshHandler by lazy { Handler(Looper.getMainLooper()) }

        private fun isUsbExclusiveSelected(): Boolean =
            AudioEngineBridge.selectedDriverKey.value.equals("USB_EXCLUSIVE", ignoreCase = true)

        @OptIn(UnstableApi::class)
        private fun pcmEncodingToBitDepth(encoding: Int): Int = when (encoding) {
            C.ENCODING_PCM_8BIT -> 8
            C.ENCODING_PCM_16BIT -> 16
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 24
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 32
            else -> 16
        }

        @OptIn(UnstableApi::class)
        private fun pcmEncodingToLabel(encoding: Int): String = when (encoding) {
            C.ENCODING_PCM_8BIT -> "PCM 8-bit"
            C.ENCODING_PCM_16BIT -> "PCM 16-bit"
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> "PCM 24-bit"
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN -> "PCM 32-bit"
            C.ENCODING_PCM_FLOAT -> "PCM Float32"
            else -> "PCM"
        }

        fun ensureUsbBitPerfectInitialized(context: Context, player: ExoPlayer) {
            val appContext = context.applicationContext
            activeServicePlayer = player
            if (usbUserSpaceDriver == null) {
                usbUserSpaceDriver = UsbUserSpaceDriver()
            }
            if (usbBitPerfect14Manager == null) {
                usbBitPerfect14Manager = UsbBitPerfect14Manager(appContext) { active, rateHz, bitDepth, encLabel, devName ->
                    if (!isUsbExclusiveSelected()) return@UsbBitPerfect14Manager
                    if (active) {
                        AudioEngineBridge.updateUsbBitPerfectState(
                            UsbBitPerfectState(
                                status = UsbBitPerfectStatus.ACTIVE_ANDROID_14_HAL,
                                dacName = devName,
                                lockedSampleRateHz = rateHz,
                                lockedBitDepth = bitDepth,
                                lockedEncodingLabel = encLabel,
                                nativeUserSpaceAvailable = UsbUserSpaceDriver.nativeLoaded
                            )
                        )
                    } else {
                        refreshUsbBitPerfectPath(appContext, player)
                    }
                }
            }
            if (usbDacDetector == null) {
                usbDacDetector = UsbDacDetector(
                    context = appContext,
                    onDacChanged = { _, _ -> refreshUsbBitPerfectPath(appContext, player) },
                    onPermissionResult = { _, _ -> refreshUsbBitPerfectPath(appContext, player) },
                    onDetached = {
                        clearUsbBitPerfectPath()
                    }
                ).also { it.start() }
            } else {
                usbDacDetector?.start()
            }
            refreshUsbBitPerfectPath(appContext, player)
        }

        @OptIn(UnstableApi::class)
        fun refreshUsbBitPerfectPath(context: Context, player: ExoPlayer? = activeServicePlayer) {
            val exclusiveSelected = isUsbExclusiveSelected()
            if (!exclusiveSelected &&
                AudioEngineBridge.usbBitPerfectState.value.status == UsbBitPerfectStatus.INACTIVE &&
                !AudioEngineBridge.forceBypassDspForUsbExclusive.value
            ) {
                return
            }
            if (!isRefreshingUsb.compareAndSet(false, true)) return
            try {
                val detector = usbDacDetector
                val hal14 = usbBitPerfect14Manager
                val userSpace = usbUserSpaceDriver
                val usbDevice = detector?.findConnectedDac()
                val audioDevice = hal14?.findActiveUsbAudioDevice()
                val hasAnyUsbDac = usbDevice != null || audioDevice != null

                if (!exclusiveSelected || !hasAnyUsbDac) {
                    lastUsbLockSignature = null
                    hal14?.clear()
                    userSpace?.close()
                    AudioEngineBridge.updateForceBypassDspForUsbExclusive(false)
                    AudioEngineBridge.updateUsbBitPerfectState(
                        UsbBitPerfectState(
                            status = UsbBitPerfectStatus.INACTIVE,
                            dacName = usbDevice?.let { UsbDacDetector.buildDisplayName(it) }
                                ?: audioDevice?.productName?.toString(),
                            nativeUserSpaceAvailable = UsbUserSpaceDriver.nativeLoaded
                        )
                    )
                    return
                }

                // Lock DSP bypass, unity gain, and 1.0x speed while USB Exclusive + DAC are active.
                AudioEngineBridge.updateForceBypassDspForUsbExclusive(true)
                player?.let { p ->
                    runCatching {
                        if (Looper.myLooper() == Looper.getMainLooper()) {
                            if (p.volume < 0.999f) p.volume = 1.0f
                            if (p.playbackParameters != PlaybackParameters.DEFAULT) {
                                p.playbackParameters = PlaybackParameters.DEFAULT
                            }
                        } else {
                            usbRefreshHandler.post {
                                if (p.volume < 0.999f) p.volume = 1.0f
                                if (p.playbackParameters != PlaybackParameters.DEFAULT) {
                                    p.playbackParameters = PlaybackParameters.DEFAULT
                                }
                            }
                        }
                    }
                }

                if (!AudioEngineBridge.dspBypassVerified.value) {
                    lastUsbLockSignature = null
                    AudioEngineBridge.updateUsbBitPerfectState(
                        UsbBitPerfectState(
                            status = UsbBitPerfectStatus.BLOCKED_BY_DSP,
                            dacName = usbDevice?.let { UsbDacDetector.buildDisplayName(it) }
                                ?: audioDevice?.productName?.toString(),
                            reasonDetail = "DSP effect still active",
                            nativeUserSpaceAvailable = UsbUserSpaceDriver.nativeLoaded
                        )
                    )
                    return
                }

                val fmt = lastConfiguredPcmFormat ?: player?.audioFormat
                val trackRate = fmt?.sampleRate?.takeIf { it > 0 } ?: 44_100
                val trackChannels = fmt?.channelCount?.takeIf { it > 0 } ?: 2
                val trackEncoding = fmt?.pcmEncoding?.takeIf { it != Format.NO_VALUE && it != 0 } ?: C.ENCODING_PCM_16BIT
                val targetSignature = "${usbDevice?.deviceId ?: -1}:${audioDevice?.id ?: -1}:$trackRate:$trackChannels:$trackEncoding"
                if (targetSignature == usbFallbackSignature) {
                    // This exact format already failed on this DAC and
                    // the sink is playing the downgraded fallback; do
                    // not re-lock bit-perfect and break it again.
                    AudioEngineBridge.updateForceBypassDspForUsbExclusive(false)
                    AudioEngineBridge.updateUsbBitPerfectState(
                        UsbBitPerfectState(
                            status = UsbBitPerfectStatus.FALLBACK_AUDIOFLINGER,
                            dacName = usbDevice?.let { UsbDacDetector.buildDisplayName(it) }
                                ?: audioDevice?.productName?.toString(),
                            lockedSampleRateHz = 0,
                            lockedBitDepth = pcmEncodingToBitDepth(trackEncoding),
                            lockedEncodingLabel = pcmEncodingToLabel(trackEncoding),
                            reasonDetail = "Native format refused; playing downgraded fallback",
                            nativeUserSpaceAvailable = UsbUserSpaceDriver.nativeLoaded
                        )
                    )
                    return
                }
                val currentStatus = AudioEngineBridge.usbBitPerfectState.value.status
                if (targetSignature == lastUsbLockSignature &&
                    (currentStatus == UsbBitPerfectStatus.ACTIVE_ANDROID_14_HAL ||
                        currentStatus == UsbBitPerfectStatus.ACTIVE_USB_USERSPACE)
                ) {
                    return
                }

                // Path 1: Android 14+ (API 34+) Native HAL bit-perfect mixer negotiation
                if (hal14 != null && hal14.isApiSupported()) {
                    val res = hal14.tryEnableBitPerfect(
                        trackSampleRateHz = trackRate,
                        trackChannelCount = trackChannels,
                        trackPcmEncoding = trackEncoding,
                        frameworkAudioAttributes = UsbBitPerfect14Manager.createMusicFrameworkAudioAttributes()
                    )
                    if (res.applied) {
                        lastUsbLockSignature = targetSignature
                        userSpace?.close()
                        AudioEngineBridge.updateUsbBitPerfectState(
                            UsbBitPerfectState(
                                status = UsbBitPerfectStatus.ACTIVE_ANDROID_14_HAL,
                                dacName = res.activeDeviceName ?: usbDevice?.let { UsbDacDetector.buildDisplayName(it) },
                                lockedSampleRateHz = res.sampleRateHz,
                                lockedBitDepth = res.bitDepth,
                                lockedEncodingLabel = res.encodingLabel,
                                nativeUserSpaceAvailable = UsbUserSpaceDriver.nativeLoaded
                            )
                        )
                        return
                    }
                }

                // Path 2: USB User-Space driver (Android 13 & below, or HAL rejection fallback)
                val dacName = usbDevice?.let { UsbDacDetector.buildDisplayName(it) }
                    ?: audioDevice?.productName?.toString()
                if (usbDevice != null && !detector.hasPermission(usbDevice)) {
                    if (UsbUserSpaceDriver.nativeLoaded) {
                        lastUsbLockSignature = null
                        detector.requestPermissionIfNeeded(usbDevice)
                        AudioEngineBridge.updateUsbBitPerfectState(
                            UsbBitPerfectState(
                                status = UsbBitPerfectStatus.WAITING_USB_PERMISSION,
                                dacName = dacName,
                                reasonDetail = "USB host permission required",
                                nativeUserSpaceAvailable = true
                            )
                        )
                        return
                    }
                }

                // DAC silent on some songs: the user-space driver stayed
                // locked at the previous track's sample rate. Reopen it
                // whenever the new track's rate differs.
                if (userSpace != null && userSpace.isOpen &&
                    userSpace.activeSampleRateHz != trackRate
                ) {
                    runCatching { userSpace.close() }
                    lastUsbLockSignature = null
                }
                if (userSpace != null && userSpace.isOpen) {
                    lastUsbLockSignature = targetSignature
                    AudioEngineBridge.updateUsbBitPerfectState(
                        UsbBitPerfectState(
                            status = UsbBitPerfectStatus.ACTIVE_USB_USERSPACE,
                            dacName = userSpace.activeDeviceName ?: dacName,
                            lockedSampleRateHz = userSpace.activeSampleRateHz,
                            lockedBitDepth = userSpace.activeBitDepth,
                            lockedEncodingLabel = "PCM ${userSpace.activeBitDepth}-bit",
                            nativeUserSpaceAvailable = true
                        )
                    )
                    return
                }

                // If native user-space driver is available and permitted, sink will open it on next configure;
                // otherwise honestly report standard AudioFlinger fallback.
                if (usbDevice != null && detector.hasPermission(usbDevice) && UsbUserSpaceDriver.nativeLoaded) {
                    val manager = detector.getUsbManager()
                    if (manager != null && userSpace != null) {
                        val opened = userSpace.openAndStart(
                            usbManager = manager,
                            device = usbDevice,
                            desiredSampleRateHz = trackRate,
                            desiredBitDepth = pcmEncodingToBitDepth(trackEncoding),
                            desiredChannels = trackChannels
                        )
                        if (opened) {
                            lastUsbLockSignature = targetSignature
                            AudioEngineBridge.updateUsbBitPerfectState(
                                UsbBitPerfectState(
                                    status = UsbBitPerfectStatus.ACTIVE_USB_USERSPACE,
                                    dacName = userSpace.activeDeviceName ?: dacName,
                                    lockedSampleRateHz = userSpace.activeSampleRateHz,
                                    lockedBitDepth = userSpace.activeBitDepth,
                                    lockedEncodingLabel = "PCM ${userSpace.activeBitDepth}-bit",
                                    nativeUserSpaceAvailable = true
                                )
                            )
                            return
                        }
                    }
                }

                lastUsbLockSignature = null
                AudioEngineBridge.updateUsbBitPerfectState(
                    UsbBitPerfectState(
                        status = UsbBitPerfectStatus.FALLBACK_AUDIOFLINGER,
                        dacName = dacName,
                        lockedSampleRateHz = 0,
                        lockedBitDepth = pcmEncodingToBitDepth(trackEncoding),
                        lockedEncodingLabel = pcmEncodingToLabel(trackEncoding),
                        reasonDetail = if (!UsbUserSpaceDriver.nativeLoaded) {
                            "Native USB isochronous module not bundled in this build"
                        } else {
                            "DAC or OS HAL declined bit-perfect mode"
                        },
                        nativeUserSpaceAvailable = UsbUserSpaceDriver.nativeLoaded
                    )
                )
            } finally {
                isRefreshingUsb.set(false)
            }
        }

        fun clearUsbBitPerfectPath() {
            lastUsbLockSignature = null
            lastConfiguredPcmSignature = null
            usbFallbackSignature = null
            usbBitPerfect14Manager?.clear()
            usbUserSpaceDriver?.close()
            AudioEngineBridge.updateForceBypassDspForUsbExclusive(false)
            AudioEngineBridge.updateUsbBitPerfectState(
                UsbBitPerfectState(
                    status = UsbBitPerfectStatus.INACTIVE,
                    nativeUserSpaceAvailable = UsbUserSpaceDriver.nativeLoaded
                )
            )
        }

        fun releaseUsbBitPerfectRuntime() {
            clearUsbBitPerfectPath()
            usbDacDetector?.stop()
            usbDacDetector = null
            usbBitPerfect14Manager?.release()
            usbBitPerfect14Manager = null
            usbUserSpaceDriver?.close()
            usbUserSpaceDriver = null
            activeServicePlayer = null
            lastConfiguredPcmFormat = null
        }

        @OptIn(UnstableApi::class)
        private fun tryEngageUserSpaceFromSink(context: Context, pcmFormat: Format): Boolean {
            if (!isUsbExclusiveSelected()) return false
            if (!AudioEngineBridge.dspBypassVerified.value) return false
            val halState = AudioEngineBridge.usbBitPerfectState.value
            if (halState.status == UsbBitPerfectStatus.ACTIVE_ANDROID_14_HAL) return false
            val detector = usbDacDetector ?: return false
            val userSpace = usbUserSpaceDriver ?: return false
            if (!UsbUserSpaceDriver.nativeLoaded) return false
            val device = detector.findConnectedDac() ?: return false
            if (!detector.hasPermission(device)) {
                detector.requestPermissionIfNeeded(device)
                AudioEngineBridge.updateUsbBitPerfectState(
                    UsbBitPerfectState(
                        status = UsbBitPerfectStatus.WAITING_USB_PERMISSION,
                        dacName = UsbDacDetector.buildDisplayName(device),
                        nativeUserSpaceAvailable = true
                    )
                )
                return false
            }
            val manager = detector.getUsbManager() ?: return false
            val rate = pcmFormat.sampleRate.takeIf { it > 0 } ?: 44_100
            val channels = pcmFormat.channelCount.takeIf { it > 0 } ?: 2
            val bitDepth = pcmEncodingToBitDepth(pcmFormat.pcmEncoding)
            val opened = userSpace.openAndStart(manager, device, rate, bitDepth, channels)
            if (opened) {
                AudioEngineBridge.updateUsbBitPerfectState(
                    UsbBitPerfectState(
                        status = UsbBitPerfectStatus.ACTIVE_USB_USERSPACE,
                        dacName = userSpace.activeDeviceName ?: UsbDacDetector.buildDisplayName(device),
                        lockedSampleRateHz = userSpace.activeSampleRateHz,
                        lockedBitDepth = userSpace.activeBitDepth,
                        lockedEncodingLabel = "PCM ${userSpace.activeBitDepth}-bit",
                        nativeUserSpaceAvailable = true
                    )
                )
            }
            return opened
        }

        @OptIn(UnstableApi::class)
        fun createConfiguredExoPlayer(context: Context): ExoPlayer {
            val appContext = context.applicationContext
            // Claim exclusive control of this audio session so OEM
            // system effects (Dolby/DTS/etc.) do not stack on top of
            // Enbees DSP and glitch on some phones.
            runCatching {
                val sessionId = android.media.AudioManager.AUDIO_SESSION_ID_GENERATE
                val intent = android.content.Intent(
                    android.media.audiofx.AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION
                ).apply {
                    putExtra(android.media.audiofx.AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
                    putExtra(android.media.audiofx.AudioEffect.EXTRA_PACKAGE_NAME, appContext.packageName)
                    putExtra(android.media.audiofx.AudioEffect.EXTRA_CONTENT_TYPE, android.media.AudioManager.STREAM_MUSIC)
                }
                appContext.sendBroadcast(intent)
            }
            val audioAttributes = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build()

            if (usbUserSpaceDriver == null) {
                usbUserSpaceDriver = UsbUserSpaceDriver()
            }

            val renderersFactory = object : DefaultRenderersFactory(appContext) {
                override fun buildAudioSink(
                    context: Context,
                    enableFloatOutput: Boolean,
                    enableAudioTrackPlaybackParams: Boolean
                ): AudioSink {
                    val delegate = DefaultAudioSink.Builder(context)
                        .setAudioProcessors(arrayOf(EnbeesDspProcessor(), PcmTapAudioProcessor()))
                        .setEnableFloatOutput(true)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .build()
                    val driver = usbUserSpaceDriver ?: UsbUserSpaceDriver().also { usbUserSpaceDriver = it }
                    return UsbDirectAudioSink(
                        delegate = delegate,
                        userSpaceDriver = driver,
                        onFormatConfigured = { pcmFmt ->
                            lastConfiguredPcmFormat = pcmFmt
                            val sig = "${pcmFmt.sampleRate}:${pcmFmt.channelCount}:${pcmFmt.pcmEncoding}"
                            if (sig != lastConfiguredPcmSignature) {
                                lastConfiguredPcmSignature = sig
                                if (isUsbExclusiveSelected()) {
                                    usbRefreshHandler.post {
                                        refreshUsbBitPerfectPath(appContext, activeServicePlayer)
                                    }
                                }
                            }
                        },
                        tryEngageUserSpace = { pcmFmt ->
                            tryEngageUserSpaceFromSink(appContext, pcmFmt)
                        },
                        onUserSpaceEnded = {
                            if (isUsbExclusiveSelected()) {
                                usbRefreshHandler.post {
                                    refreshUsbBitPerfectPath(appContext, activeServicePlayer)
                                }
                            }
                        },
                        onFallbackEngaged = { fmt, reason ->
                            // Remember this device and format so refresh
                            // does not re-lock bit-perfect over the
                            // downgraded playback that is now working.
                            val detector = usbDacDetector
                            val usbDevice = detector?.findConnectedDac()
                            val audioDevice = usbBitPerfect14Manager?.findActiveUsbAudioDevice()
                            usbFallbackSignature =
                                "${usbDevice?.deviceId ?: -1}:${audioDevice?.id ?: -1}:" +
                                    "${fmt.sampleRate}:${fmt.channelCount}:${fmt.pcmEncoding}"
                            lastUsbLockSignature = null
                            usbBitPerfect14Manager?.clear()
                            AudioEngineBridge.updateForceBypassDspForUsbExclusive(false)
                            AudioEngineBridge.updateUsbBitPerfectState(
                                UsbBitPerfectState(
                                    status = UsbBitPerfectStatus.FALLBACK_AUDIOFLINGER,
                                    dacName = usbDevice?.let { UsbDacDetector.buildDisplayName(it) }
                                        ?: audioDevice?.productName?.toString(),
                                    lockedSampleRateHz = 0,
                                    lockedBitDepth = pcmEncodingToBitDepth(fmt.pcmEncoding),
                                    lockedEncodingLabel = pcmEncodingToLabel(fmt.pcmEncoding),
                                    reasonDetail = "Native format refused; playing downgraded fallback: " + reason,
                                    nativeUserSpaceAvailable = UsbUserSpaceDriver.nativeLoaded
                                )
                            )
                        }
                    )
                }
            }.setEnableDecoderFallback(true)

            val isLowRam = runCatching {
                val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                am?.isLowRamDevice == true
            }.getOrDefault(false)
            val loadControl = DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    if (isLowRam) STREAM_MIN_BUFFER_LOW_RAM_MS else STREAM_MIN_BUFFER_MS,
                    if (isLowRam) STREAM_MAX_BUFFER_LOW_RAM_MS else STREAM_MAX_BUFFER_MS,
                    if (isLowRam) STREAM_PLAYBACK_BUFFER_LOW_RAM_MS else STREAM_PLAYBACK_BUFFER_MS,
                    if (isLowRam) STREAM_REBUFFER_MS_LOW_RAM else STREAM_REBUFFER_MS
                )
                .setTargetBufferBytes(if (isLowRam) 16 * 1024 * 1024 else 28 * 1024 * 1024)
                .setPrioritizeTimeOverSizeThresholds(true)
                .setBackBuffer(if (isLowRam) 10_000 else 20_000, false)
                .build()

            val bandwidthMeter = DefaultBandwidthMeter.Builder(appContext)
                .setInitialBitrateEstimate(15_000_000L)
                .build()

            val streamResolver = StreamResolver.getInstance(appContext)
            val youTubeHttpFactory = ChunkedDataSource.Factory(
                okHttpClient = SharedYouTubeHttpClient.instance,
                streamResolver = streamResolver
            )
            val localDataSourceFactory: DataSource.Factory = DefaultDataSource.Factory(appContext, youTubeHttpFactory)
            val lazyHttpCachedFactory: DataSource.Factory by lazy {
                runCatching {
                    val streamCache = AudioStreamCacheHolder.getOrCreate(appContext)
                    CacheDataSource.Factory()
                        .setCache(streamCache)
                        .setUpstreamDataSourceFactory(youTubeHttpFactory)
                        .setCacheWriteDataSinkFactory(
                            CacheDataSink.Factory()
                                .setCache(streamCache)
                                .setFragmentSize(CacheDataSink.DEFAULT_FRAGMENT_SIZE)
                        )
                        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                }.getOrElse { youTubeHttpFactory }
            }
            val schemeRoutingFactory = DataSource.Factory {
                SchemeRoutingDataSource(
                    localFactory = localDataSourceFactory,
                    httpFactoryProvider = { lazyHttpCachedFactory }
                )
            }
            val resolvingFactory = ResolvingDataSource.createFactory(
                upstreamFactory = schemeRoutingFactory,
                streamResolver = streamResolver
            )

            return ExoPlayer.Builder(appContext, renderersFactory)
                .setMediaSourceFactory(DefaultMediaSourceFactory(resolvingFactory))
                .setLoadControl(loadControl)
                .setBandwidthMeter(bandwidthMeter)
                .setAudioAttributes(audioAttributes, true)
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .build()
                .apply {
                    playWhenReady = false
                    volume = 1.0f
                }
        }

        const val PERMANENT_CAUSE_DEPTH = 8
        const val MAX_RECOVERIES = 2
        const val MAX_CONSECUTIVE_SKIPS = 4

        data class ErrorRecoveryState(
            val lastRecoveredMediaId: String?,
            val recoveryCount: Int,
            val consecutiveSkips: Int
        )

        private val recordedHttpFailureByUri = ConcurrentHashMap<String, Int>()
        private val cacheEvictHttpCodes = setOf(403, 404, 410, 416)

        internal fun isPermanentPlaybackError(
            error: Throwable?,
            maxDepth: Int = PERMANENT_CAUSE_DEPTH
        ): Boolean {
            var cur = error
            var depth = 0
            while (cur != null && depth <= maxDepth) {
                if (cur is PermanentlyUnplayableException) {
                    return true
                }
                val name = cur.javaClass.name
                if (name == "org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException" ||
                    name == "org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException" ||
                    name == "org.schabi.newpipe.extractor.exceptions.UnsupportedContentInCountryException" ||
                    name == "org.schabi.newpipe.extractor.exceptions.PaidContentException" ||
                    name == "org.schabi.newpipe.extractor.exceptions.YoutubeMusicPremiumContentException" ||
                    name == "org.schabi.newpipe.extractor.exceptions.PrivateContentException" ||
                    name == "org.schabi.newpipe.extractor.exceptions.AccountTerminatedException" ||
                    name == "org.schabi.newpipe.extractor.exceptions.SoundCloudGoPlusContentException"
                ) {
                    return true
                }
                cur = cur.cause
                depth++
            }
            return false
        }

        @OptIn(UnstableApi::class)
        internal fun shouldEvictCacheForError(
            error: PlaybackException,
            httpStatus: Int?
        ): Boolean {
            if (httpStatus != null && httpStatus in cacheEvictHttpCodes) {
                return true
            }
            return when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                PlaybackException.ERROR_CODE_TIMEOUT,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED -> false

                PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
                PlaybackException.ERROR_CODE_DECODING_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED -> true

                else -> false
            }
        }

        @OptIn(UnstableApi::class)
        internal fun extractHttpStatusCode(error: PlaybackException): Int? {
            var cur: Throwable? = error
            var depth = 0
            while (cur != null && depth <= PERMANENT_CAUSE_DEPTH) {
                if (cur is HttpDataSource.InvalidResponseCodeException) {
                    return cur.responseCode
                }
                cur = cur.cause
                depth++
            }
            val msg = error.message.orEmpty()
            return if (msg.contains("403")) 403 else null
        }

        internal fun consumeRecordedHttpFailure(uri: String?): Int? {
            if (uri.isNullOrBlank()) return null
            return recordedHttpFailureByUri.remove(uri)
        }

        @OptIn(UnstableApi::class)
        fun handleServicePlayerError(
            context: Context,
            player: ExoPlayer,
            error: PlaybackException,
            lastRecoveredMediaId: String?,
            recoveryCount: Int,
            consecutiveSkips: Int = 0
        ): ErrorRecoveryState {
            val currentMediaItem = player.currentMediaItem
            val resolvedPlaybackUri = currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
            val currentUri = currentMediaItem?.requestMetadata?.mediaUri?.toString()
                ?.takeIf { it.isNotBlank() }
                ?: resolvedPlaybackUri.ifBlank { currentMediaItem?.mediaId.orEmpty() }

            val httpStatus = extractHttpStatusCode(error)
            if (httpStatus != null) {
                if (currentUri.isNotBlank()) recordedHttpFailureByUri[currentUri] = httpStatus
                if (resolvedPlaybackUri.isNotBlank()) recordedHttpFailureByUri[resolvedPlaybackUri] = httpStatus
            }

            // Preserve intact cache on network/timeout errors; evict only on corrupt/invalid stream errors.
            if (shouldEvictCacheForError(error, httpStatus)) {
                val httpUrlsToEvict = listOf(resolvedPlaybackUri, currentUri)
                    .distinct()
                    .filter { it.startsWith("http", ignoreCase = true) }
                if (httpUrlsToEvict.isNotEmpty()) {
                    val streamCache = runCatching { AudioStreamCacheHolder.getOrCreate(context) }.getOrNull()
                    if (streamCache != null) {
                        httpUrlsToEvict.forEach { badUrl -> runCatching { streamCache.removeResource(badUrl) } }
                    }
                }
            }

            if (httpStatus != null && httpStatus in setOf(403, 404, 410) && PlayerClient.isGoogleVideoUrl(resolvedPlaybackUri)) {
                runCatching {
                    StreamResolver.getInstance(context).onPlaybackRefused(resolvedPlaybackUri, httpStatus)
                }
                val failedClient = PlayerClient.extractClientNameParam(resolvedPlaybackUri)
                    ?: PlayerClient.forStreamUrl(resolvedPlaybackUri).clientName
                BackupStreamRegistry.removeBackupsForClient(currentUri, failedClient)
                BackupStreamRegistry.removeBackupsForClient(resolvedPlaybackUri, failedClient)
            }

            val isPermanent = isPermanentPlaybackError(error)
            val resumePlay = player.playWhenReady

            if (!isPermanent) {
                val nextBackupUrl = BackupStreamRegistry.popNextBackupStream(currentUri)
                    ?: BackupStreamRegistry.popNextBackupStream(resolvedPlaybackUri)
                if (!nextBackupUrl.isNullOrBlank()) {
                    val currentIndex = player.currentMediaItemIndex
                    val resumePos = player.currentPosition.coerceAtLeast(0L)
                    val newMediaItem = currentMediaItem?.buildUpon()
                        ?.setMediaId(currentUri)
                        ?.setUri(Uri.parse(nextBackupUrl))
                        ?.apply {
                            if (isHlsMediaSource(nextBackupUrl, null)) setMimeType(MimeTypes.APPLICATION_M3U8)
                        }
                        ?.build()

                    if (newMediaItem != null) {
                        runCatching {
                            BackupStreamRegistry.markRecentBackupSwitch(currentUri)
                            BackupStreamRegistry.markRecentBackupSwitch(resolvedPlaybackUri)
                            player.replaceMediaItem(currentIndex, newMediaItem)
                            player.seekTo(currentIndex, resumePos)
                            player.prepare()
                            if (resumePlay) player.play()
                            return ErrorRecoveryState(lastRecoveredMediaId, recoveryCount, consecutiveSkips)
                        }.onFailure { t ->
                            Log.e(TAG, "Backup stream switch failed: ${t.message}", t)
                        }
                    }
                }
            }
            BackupStreamRegistry.clearRecentBackupSwitch(currentUri)
            BackupStreamRegistry.clearRecentBackupSwitch(resolvedPlaybackUri)

            val currentId = player.currentMediaItem?.mediaId
            val resetCount = if (currentId != lastRecoveredMediaId) 0 else recoveryCount
            val resumePos = player.currentPosition.coerceAtLeast(0L)

            if (!isPermanent && error.errorCode == PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED && !resumePlay) {
                runCatching {
                    player.stop()
                    if (resumePos > 0L) player.seekTo(resumePos)
                }
                return ErrorRecoveryState(currentId, resetCount, consecutiveSkips)
            }

            val isRecoverableError = !isPermanent && (
                error.errorCode == PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
                    error.errorCode == PlaybackException.ERROR_CODE_TIMEOUT ||
                    error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
                )

            if (isRecoverableError && player.mediaItemCount > 0 && resetCount < MAX_RECOVERIES) {
                runCatching {
                    player.stop()
                    player.seekTo(resumePos)
                    player.prepare()
                    if (resumePlay) player.play()
                }.onFailure { t ->
                    Log.e(TAG, "Playback recovery failed: ${t.message}", t)
                }
                return ErrorRecoveryState(currentId, resetCount + 1, consecutiveSkips)
            }

            // Auto-skip truly unplayable tracks so the queue never stalls
            // on a missing, corrupt, or unsupported local file. Network/HTTP
            // stream errors still belong to the healing path, which
            // re-resolves the SAME song and resumes mid-track; skipping
            // those here raced it and made songs jump by themselves.
            val isLocalSource = !resolvedPlaybackUri.startsWith("http", ignoreCase = true)
            val isUnplayableLocal = isLocalSource && error.errorCode in setOf(
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED
            )
            val recoveriesExhausted = resetCount >= MAX_RECOVERIES && (
                error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                    (isLocalSource && (
                        error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                            error.errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
                        ))
                )
            val shouldAutoSkip = isPermanent || isUnplayableLocal || recoveriesExhausted
            if (shouldAutoSkip && consecutiveSkips < MAX_CONSECUTIVE_SKIPS) {
                runCatching {
                    if (player.hasNextMediaItem()) {
                        player.seekToNextMediaItem()
                        player.prepare()
                        if (resumePlay) player.play()
                    } else {
                        // Next track may live outside the controller window
                        // (or need smart refill): let the app-side queue
                        // advance instead of stalling on the broken item.
                        player.pause()
                        AudioEngineBridge.requestSkipNextFromSession()
                    }
                }.onFailure { t ->
                    Log.e(TAG, "Auto-skip after playback failure failed: ${t.message}", t)
                }
                return ErrorRecoveryState(
                    lastRecoveredMediaId = null,
                    recoveryCount = 0,
                    consecutiveSkips = consecutiveSkips + 1
                )
            }
            if (shouldAutoSkip) {
                // Skip budget exhausted: stop instead of error-looping.
                runCatching { player.pause() }
            }

            return ErrorRecoveryState(currentId, resetCount, consecutiveSkips)
        }
    }
}

@UnstableApi
private class SchemeRoutingDataSource(
    private val localFactory: DataSource.Factory,
    private val httpFactoryProvider: () -> DataSource.Factory
) : DataSource {
    private val transferListeners = mutableListOf<TransferListener>()
    private var localDataSource: DataSource? = null
    private var httpDataSource: DataSource? = null
    private var activeDataSource: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        transferListeners.add(transferListener)
        localDataSource?.addTransferListener(transferListener)
        httpDataSource?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val scheme = dataSpec.uri.scheme?.lowercase()
        val isHttp = scheme == "http" || scheme == "https"
        val ds = if (isHttp) {
            httpDataSource ?: httpFactoryProvider().createDataSource().also { created ->
                transferListeners.forEach { created.addTransferListener(it) }
                httpDataSource = created
            }
        } else {
            localDataSource ?: localFactory.createDataSource().also { created ->
                transferListeners.forEach { created.addTransferListener(it) }
                localDataSource = created
            }
        }
        activeDataSource = ds
        return ds.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        return activeDataSource?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
    }

    override fun getUri(): Uri? = activeDataSource?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        activeDataSource?.responseHeaders ?: emptyMap()

    override fun close() {
        val current = activeDataSource
        activeDataSource = null
        current?.close()
    }
}
