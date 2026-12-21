package com.example.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.content.IntentCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.player.usb.ActiveTrackAudioFormat
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.example.MainActivity
import com.example.R
import com.example.data.local.EnbeesDatabase
import com.example.repository.OnlineStreamRepository
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var lastRecoveredMediaId: String? = null
    private var recoveryCountForCurrentMedia: Int = 0
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var lastAudioDeviceConnectedAtMs: Long = 0L

    @Volatile
    private var lastHeadsetHookAtMs: Long = 0L

    private var audioManager: AudioManager? = null
    private var isResumingLastTrack = false

    private val streamRepository by lazy { OnlineStreamRepository(applicationContext) }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            val devices = addedDevices ?: return
            val hasExternalHeadsetOrBt = devices.any { info ->
                if (!info.isSink) return@any false
                when (info.type) {
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> true
                    else -> {
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && info.type == AudioDeviceInfo.TYPE_HEARING_AID) ||
                            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
                    }
                }
            }
            if (hasExternalHeadsetOrBt) {
                lastAudioDeviceConnectedAtMs = SystemClock.elapsedRealtime()
            }
            val hasUsb = devices.any { info ->
                info.isSink && (info.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && info.type == AudioDeviceInfo.TYPE_USB_HEADSET))
            }
            if (hasUsb) {
                AudioPlayerManager.refreshUsbBitPerfectPath(this@PlaybackService, mediaSession?.player as? ExoPlayer)
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            val devices = removedDevices ?: return
            val removedUsb = devices.any { info ->
                info.isSink && (info.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && info.type == AudioDeviceInfo.TYPE_USB_HEADSET))
            }
            if (removedUsb) {
                AudioPlayerManager.refreshUsbBitPerfectPath(this@PlaybackService, mediaSession?.player as? ExoPlayer)
            }
        }
    }

    private fun isActivelyPlaying(player: Player?): Boolean =
        player != null &&
            player.mediaItemCount > 0 &&
            (player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING))

    private fun releaseIdleCodecKeepingPosition(player: Player?) {
        if (player == null || isActivelyPlaying(player) || player.mediaItemCount == 0) return
        when (player.playbackState) {
            Player.STATE_READY, Player.STATE_BUFFERING -> {
                val savedPos = player.currentPosition.coerceAtLeast(0L)
                runCatching {
                    player.stop()
                    if (savedPos > 0L) player.seekTo(savedPos)
                }
            }
            Player.STATE_ENDED -> {
                runCatching { player.stop() }
            }
            else -> Unit
        }
    }

    private val idleStopRunnable = Runnable {
        val player = mediaSession?.player
        if (!isActivelyPlaying(player)) {
            releaseIdleCodecKeepingPosition(player)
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
                player.mediaItemCount == 0 -> 10_000L
            else -> 18_000L
        }
        mainHandler.postDelayed(idleStopRunnable, delayMs)
    }

    private suspend fun resolveLastTrackForResumption() = runCatching {
        val dao = EnbeesDatabase.getInstance(applicationContext).trackDao()
        var track = dao.getMostRecentlyPlayedTrack() ?: dao.getFallbackTrackForResume()
        if (track != null && track.isOnlineStream) {
            track = streamRepository.healFailedOnlineTrack(track).getOrNull() ?: track
        }
        track
    }.getOrNull()

    private fun restoreLastTrackAndPlay(player: Player) {
        if (isResumingLastTrack) return
        isResumingLastTrack = true
        serviceScope.launch {
            try {
                val track = resolveLastTrackForResumption()
                if (track != null) {
                    val item = AudioPlayerManager.buildMediaItemForTrack(track)
                    withContext(Dispatchers.Main) {
                        if (player.mediaItemCount == 0 || player.playbackState == Player.STATE_IDLE) {
                            player.setMediaItems(listOf(item), 0, 0L)
                            player.volume = 1.0f
                            player.prepare()
                            player.play()
                        }
                    }
                }
            } finally {
                isResumingLastTrack = false
            }
        }
    }

    @OptIn(UnstableApi::class)
    private val mediaSessionCallback = object : MediaSession.Callback {
        @OptIn(UnstableApi::class)
        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            intent: Intent
        ): Boolean {
            val keyEvent = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                ?: return super.onMediaButtonEvent(session, controllerInfo, intent)

            val now = SystemClock.elapsedRealtime()
            val keyCode = keyEvent.keyCode

            if (shouldIgnorePhantomMediaKey(
                    keyCode = keyCode,
                    repeatCount = keyEvent.repeatCount,
                    nowElapsedMs = now,
                    lastDeviceConnectedAtMs = lastAudioDeviceConnectedAtMs,
                    lastHeadsetHookAtMs = lastHeadsetHookAtMs
                )
            ) {
                return true
            }

            if (keyEvent.action == KeyEvent.ACTION_DOWN) {
                if (keyCode == KeyEvent.KEYCODE_HEADSETHOOK) {
                    lastHeadsetHookAtMs = now
                }
                val p = session.player
                if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                    if (p.mediaItemCount == 0) {
                        restoreLastTrackAndPlay(p)
                        return true
                    } else if (p.playbackState == Player.STATE_IDLE) {
                        if (p.volume < 0.99f) p.volume = 1.0f
                        p.prepare()
                        p.play()
                        return true
                    }
                    if (p.volume < 0.99f) p.volume = 1.0f
                }
            }

            return super.onMediaButtonEvent(session, controllerInfo, intent)
        }

        @OptIn(UnstableApi::class)
        @Suppress("OVERRIDE_DEPRECATION")
        override fun onPlayerCommandRequest(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            playerCommand: Int
        ): Int {
            val isExternalController = controllerInfo.packageName != packageName
            val withinConnectWindow = lastAudioDeviceConnectedAtMs > 0L &&
                (SystemClock.elapsedRealtime() - lastAudioDeviceConnectedAtMs) in 0L..MEDIA_KEY_CONNECTION_DEBOUNCE_MS

            if (isExternalController && withinConnectWindow && (
                    playerCommand == Player.COMMAND_SEEK_TO_NEXT ||
                        playerCommand == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM ||
                        playerCommand == Player.COMMAND_SEEK_TO_PREVIOUS ||
                        playerCommand == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
                    )
            ) {
                return SessionError.ERROR_NOT_SUPPORTED
            }
            return SessionResult.RESULT_SUCCESS
        }

        @OptIn(UnstableApi::class)
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            serviceScope.launch {
                val track = resolveLastTrackForResumption()
                if (track != null) {
                    val item = AudioPlayerManager.buildMediaItemForTrack(track)
                    future.set(MediaSession.MediaItemsWithStartPosition(listOf(item), 0, 0L))
                } else {
                    future.set(MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET))
                }
            }
            return future
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val player = AudioPlayerManager.createConfiguredExoPlayer(this)

        audioManager = (getSystemService(AUDIO_SERVICE) as? AudioManager)?.also { am ->
            runCatching { am.registerAudioDeviceCallback(audioDeviceCallback, mainHandler) }
        }

        AudioPlayerManager.ensureUsbBitPerfectInitialized(this, player)

        serviceScope.launch {
            AudioEngineBridge.onDriverOrFormatChanged.collect {
                withContext(Dispatchers.Main) {
                    AudioPlayerManager.refreshUsbBitPerfectPath(this@PlaybackService, player)
                }
            }
        }

        fun publishRealTrackFormat(p: ExoPlayer) {
            val fmt = p.audioFormat
            val mime = fmt?.sampleMimeType
            val mediaUri = p.currentMediaItem?.localConfiguration?.uri?.toString()
                ?: p.currentMediaItem?.requestMetadata?.mediaUri?.toString()
                ?: p.currentMediaItem?.mediaId
            val ext = mediaUri
                ?.substringBefore('?')
                ?.substringAfterLast('.', missingDelimiterValue = "")
                ?.lowercase()
                ?.takeIf { it.isNotBlank() && it.length <= 8 }
            val cachedDecoder = mime?.let { AudioOutputHelper.peekCachedDecoderName(it) }
            val formatSnapshot = ActiveTrackAudioFormat(
                sampleMimeType = mime,
                sampleRateHz = fmt?.sampleRate ?: -1,
                channelCount = fmt?.channelCount ?: -1,
                pcmEncoding = fmt?.pcmEncoding ?: -1,
                bitrateBps = fmt?.bitrate ?: -1,
                containerExtension = ext,
                decoderName = cachedDecoder
            )
            AudioEngineBridge.updateSourceTrackFormat(formatSnapshot)
            if (!mime.isNullOrBlank() && cachedDecoder == null) {
                serviceScope.launch(Dispatchers.Default) {
                    val resolved = AudioOutputHelper.resolveDecoderName(mime)
                    val current = AudioEngineBridge.activeTrackAudioFormat.value
                    if (current.sampleMimeType == mime && current.decoderName == null) {
                        AudioEngineBridge.updateSourceTrackFormat(current.copy(decoderName = resolved))
                    }
                }
            }
        }

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                AudioEngineBridge.updateAudioSessionId(audioSessionId)
            }

            override fun onTracksChanged(tracks: Tracks) {
                publishRealTrackFormat(player)
                AudioPlayerManager.refreshUsbBitPerfectPath(this@PlaybackService, player)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                publishRealTrackFormat(player)
                AudioPlayerManager.refreshUsbBitPerfectPath(this@PlaybackService, player)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                AudioEngineBridge.updateAudioSessionId(player.audioSessionId)
                if (playbackState == Player.STATE_READY) {
                    recoveryCountForCurrentMedia = 0
                    if (player.volume < 0.99f) player.volume = 1.0f
                    publishRealTrackFormat(player)
                    AudioPlayerManager.refreshUsbBitPerfectPath(this@PlaybackService, player)
                }
                scheduleIdleStopIfNeeded(player)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && player.volume < 0.99f) {
                    player.volume = 1.0f
                }
                scheduleIdleStopIfNeeded(player)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                scheduleIdleStopIfNeeded(player)
            }

            override fun onPlayerError(error: PlaybackException) {
                val (recoveredId, count) = AudioPlayerManager.handleServicePlayerError(
                    context = this@PlaybackService,
                    player = player,
                    error = error,
                    lastRecoveredMediaId = lastRecoveredMediaId,
                    recoveryCount = recoveryCountForCurrentMedia
                )
                lastRecoveredMediaId = recoveredId
                recoveryCountForCurrentMedia = count
            }
        })
        AudioEngineBridge.updateAudioSessionId(player.audioSessionId)

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .build()
            .apply {
                setSmallIcon(R.drawable.ic_notification_enbees)
            }
        setMediaNotificationProvider(notificationProvider)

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
            .setCallback(mediaSessionCallback)
            .setBitmapLoader(FallbackLogoBitmapLoader(this))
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
        runCatching { audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback) }
        serviceScope.cancel()
        AudioPlayerManager.releaseUsbBitPerfectRuntime()
        mediaSession?.run {
            player.stop()
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }

    companion object {
        const val MEDIA_KEY_CONNECTION_DEBOUNCE_MS = 2000L
        const val HEADSET_HOOK_DEBOUNCE_MS = 350L

        fun shouldIgnorePhantomMediaKey(
            keyCode: Int,
            repeatCount: Int,
            nowElapsedMs: Long,
            lastDeviceConnectedAtMs: Long,
            lastHeadsetHookAtMs: Long
        ): Boolean {
            val withinConnectionWindow = lastDeviceConnectedAtMs > 0L &&
                (nowElapsedMs - lastDeviceConnectedAtMs) in 0L..MEDIA_KEY_CONNECTION_DEBOUNCE_MS

            return when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> withinConnectionWindow || repeatCount > 0
                KeyEvent.KEYCODE_HEADSETHOOK -> {
                    withinConnectionWindow ||
                        repeatCount > 0 ||
                        (lastHeadsetHookAtMs > 0L && (nowElapsedMs - lastHeadsetHookAtMs) in 0L..HEADSET_HOOK_DEBOUNCE_MS)
                }
                else -> false
            }
        }
    }

    @OptIn(UnstableApi::class)
    private class FallbackLogoBitmapLoader(context: Context) : BitmapLoader {
        private val appContext = context.applicationContext
        private val delegate: BitmapLoader = CacheBitmapLoader(DataSourceBitmapLoader(appContext))
        private val fallbackExecutor = Executors.newSingleThreadExecutor()
        private val fallbackBitmap: Bitmap? by lazy {
            runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeResource(appContext.resources, R.drawable.enbees_logo, opts)
            }.getOrNull()
        }

        override fun supportsMimeType(mimeType: String): Boolean = delegate.supportsMimeType(mimeType)

        override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = delegate.decodeBitmap(data)

        override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> = delegate.loadBitmap(uri)

        override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap>? {
            val upstream = super.loadBitmapFromMetadata(metadata)
            if (upstream == null) {
                val result = SettableFuture.create<Bitmap>()
                fallbackExecutor.execute {
                    val fallback = fallbackBitmap
                    if (fallback != null) result.set(fallback)
                    else result.setException(IllegalStateException("No artwork available"))
                }
                return result
            }
            val result = SettableFuture.create<Bitmap>()
            upstream.addListener(
                {
                    val loaded = runCatching { upstream.get() }.getOrNull() ?: fallbackBitmap
                    if (loaded != null) {
                        result.set(loaded)
                    } else {
                        result.setException(IllegalStateException("No artwork available"))
                    }
                },
                fallbackExecutor
            )
            return result
        }
    }
}
