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
import androidx.media3.common.ForwardingPlayer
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
import androidx.media3.session.SessionResult
import com.example.MainActivity
import com.example.R
import com.example.data.local.EnbeesDatabase
import com.example.player.youtube.StreamResolver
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
    private var backingExoPlayer: ExoPlayer? = null
    private var lastRecoveredMediaId: String? = null
    private var recoveryCountForCurrentMedia: Int = 0
    private var consecutiveSkipCount: Int = 0
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var lastAudioDeviceConnectedAtMs: Long = 0L

    @Volatile
    private var lastHeadsetHookAtMs: Long = 0L

    @Volatile
    private var pausedByBecomingNoisyAtMs: Long = 0L

    @Volatile
    private var lastUsbRefreshSignature: String? = null

    private var audioManager: AudioManager? = null
    private var isResumingLastTrack = false

    private val headsetResumeRunnable = Runnable {
        val player = mediaSession?.player ?: return@Runnable
        if (player.mediaItemCount == 0) return@Runnable
        if (!player.playWhenReady) {
            if (player.volume < 0.99f) player.volume = 1.0f
            if (player.playbackState == Player.STATE_IDLE) {
                player.prepare()
            }
            player.play()
        }
    }

    private val streamRepository by lazy { OnlineStreamRepository.getInstance(applicationContext) }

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
                val now = SystemClock.elapsedRealtime()
                lastAudioDeviceConnectedAtMs = now
                if (AudioEngineBridge.shouldAutoResumeAfterDisconnect(pausedByBecomingNoisyAtMs, now)) {
                    pausedByBecomingNoisyAtMs = 0L
                    mainHandler.removeCallbacks(headsetResumeRunnable)
                    mainHandler.postDelayed(headsetResumeRunnable, HEADSET_SETTLE_DELAY_MS)
                }
            }
            val hasUsb = devices.any { info ->
                info.isSink && (info.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && info.type == AudioDeviceInfo.TYPE_USB_HEADSET))
            }
            if (hasUsb) {
                lastUsbRefreshSignature = null
                AudioPlayerManager.refreshUsbBitPerfectPath(this@PlaybackService, backingExoPlayer)
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            val devices = removedDevices ?: return
            val removedUsb = devices.any { info ->
                info.isSink && (info.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && info.type == AudioDeviceInfo.TYPE_USB_HEADSET))
            }
            if (removedUsb) {
                lastUsbRefreshSignature = null
                AudioPlayerManager.refreshUsbBitPerfectPath(this@PlaybackService, backingExoPlayer)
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

    private val sleepTimerRunnable = Runnable {
        AudioEngineBridge.setSleepTimerDeadlineMs(null)
        runCatching { backingExoPlayer?.pause() }
        mediaSession?.player?.let { scheduleIdleStopIfNeeded(it) }
    }

    private fun scheduleSleepTimer(deadlineMs: Long?) {
        mainHandler.removeCallbacks(sleepTimerRunnable)
        if (deadlineMs == null) return
        val delayMs = deadlineMs - System.currentTimeMillis()
        if (delayMs <= 0L) {
            mainHandler.post(sleepTimerRunnable)
        } else {
            mainHandler.postDelayed(sleepTimerRunnable, delayMs)
        }
    }

    private val idleStopRunnable = Runnable {
        val player = mediaSession?.player
        if (!isActivelyPlaying(player)) {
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
        // Stay alive indefinitely while actively playing (including on Home screen / background).
        // Close automatically only after 30 minutes of inactivity (paused or empty).
        if (isActivelyPlaying(player)) return
        mainHandler.postDelayed(idleStopRunnable, AudioEngineBridge.IDLE_EMPTY_GRACE_MS)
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
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val defaultResult = super.onConnect(session, controller)
            val playerCommands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
            val sessionCommands = defaultResult.availableSessionCommands
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .setAvailablePlayerCommands(playerCommands)
                .build()
        }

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
            // Never block lock screen / SystemUI / notification transport controls.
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
        backingExoPlayer = player

        audioManager = (getSystemService(AUDIO_SERVICE) as? AudioManager)?.also { am ->
            runCatching { am.registerAudioDeviceCallback(audioDeviceCallback, mainHandler) }
        }

        AudioPlayerManager.ensureUsbBitPerfectInitialized(this, player)

        // Sleep timer is enforced here in the service, not the app UI,
        // so it survives the task being swiped from recents while the
        // foreground playback service keeps playing.
        serviceScope.launch {
            AudioEngineBridge.sleepTimerDeadlineMs.collect { deadlineMs ->
                withContext(Dispatchers.Main) { scheduleSleepTimer(deadlineMs) }
            }
        }

        var lastExclusiveActiveSignature: String? = null
        serviceScope.launch {
            AudioEngineBridge.usbBitPerfectState.collect { state ->
                val active = state.status.name.startsWith("ACTIVE")
                val signature = if (active) {
                    "${state.dacName}|${state.lockedSampleRateHz}|${state.lockedBitDepth}"
                } else null
                if (signature != null && signature != lastExclusiveActiveSignature) {
                    lastExclusiveActiveSignature = signature
                    withContext(Dispatchers.Main) {
                        // Exclusive engaging mid-track was silent
                        // until Next (2026-12-31): restart the
                        // renderer at the same position.
                        if (player.isPlaying && player.currentMediaItem != null) {
                            // A same-position seek is optimized
                            // away and exclusive stayed silent
                            // until Next. Full renderer restart:
                            val index = player.currentMediaItemIndex
                            val position = player.currentPosition
                            player.stop()
                            player.prepare()
                            player.seekTo(index, position)
                            player.play()
                        }
                    }
                } else if (!active) {
                    lastExclusiveActiveSignature = null
                }
            }
        }

        serviceScope.launch {
            AudioEngineBridge.onDriverOrFormatChanged.collect {
                withContext(Dispatchers.Main) {
                    AudioPlayerManager.refreshUsbBitPerfectPath(this@PlaybackService, player)
                    // Switching driver mid-track killed the sound
                    // until Next (2026-12-31): re-seek to the same
                    // position so the renderer reconfigures on the
                    // new path and audio resumes immediately.
                    if (player.isPlaying && player.currentMediaItem != null) {
                        val pos = player.currentPosition
                        player.seekTo(player.currentMediaItemIndex, pos)
                    }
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
                mediaId = p.currentMediaItem?.mediaId,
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
                    if (current.mediaId == formatSnapshot.mediaId &&
                        current.sampleMimeType == mime && current.decoderName == null
                    ) {
                        AudioEngineBridge.updateSourceTrackFormat(current.copy(decoderName = resolved))
                    }
                }
            }
        }

        fun refreshUsbIfRelevant(p: ExoPlayer) {
            val isUsbDriver = AudioEngineBridge.selectedDriverKey.value.contains("USB", ignoreCase = true)
            if (!isUsbDriver) return
            val fmt = p.audioFormat
            val sig = "${p.currentMediaItem?.mediaId}|${fmt?.sampleRate}|${fmt?.channelCount}|${fmt?.pcmEncoding}"
            if (sig == lastUsbRefreshSignature) return
            lastUsbRefreshSignature = sig
            AudioPlayerManager.refreshUsbBitPerfectPath(this@PlaybackService, p)
        }

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                AudioEngineBridge.updateAudioSessionId(audioSessionId)
            }

            override fun onTracksChanged(tracks: Tracks) {
                publishRealTrackFormat(player)
                refreshUsbIfRelevant(player)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // A genuinely different track starts with a fresh recovery
                // budget. STATE_READY must not reset it: a file corrupt
                // mid-track would loop ready -> error -> recover forever
                // and MAX_RECOVERIES would never be reached.
                if (mediaItem?.mediaId != lastRecoveredMediaId) {
                    recoveryCountForCurrentMedia = 0
                }
                publishRealTrackFormat(player)
                refreshUsbIfRelevant(player)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                AudioEngineBridge.updateAudioSessionId(player.audioSessionId)
                if (playbackState == Player.STATE_READY) {
                    if (player.volume < 0.99f) player.volume = 1.0f
                    publishRealTrackFormat(player)
                    refreshUsbIfRelevant(player)
                    val currentItem = player.currentMediaItem
                    StreamResolver.logPlayerFirstFrameIfPending(
                        mediaId = currentItem?.mediaId,
                        uriString = currentItem?.localConfiguration?.uri?.toString(),
                        trigger = "STATE_READY"
                    )
                }
                scheduleIdleStopIfNeeded(player)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    consecutiveSkipCount = 0
                    if (player.volume < 0.99f) {
                        player.volume = 1.0f
                    }
                    val currentItem = player.currentMediaItem
                    StreamResolver.logPlayerFirstFrameIfPending(
                        mediaId = currentItem?.mediaId,
                        uriString = currentItem?.localConfiguration?.uri?.toString(),
                        trigger = "IS_PLAYING"
                    )
                }
                scheduleIdleStopIfNeeded(player)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (playWhenReady) {
                    pausedByBecomingNoisyAtMs = 0L
                    mainHandler.removeCallbacks(headsetResumeRunnable)
                } else {
                    when (reason) {
                        Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> {
                            pausedByBecomingNoisyAtMs = SystemClock.elapsedRealtime()
                        }
                        Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,
                        Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> {
                            pausedByBecomingNoisyAtMs = 0L
                            mainHandler.removeCallbacks(headsetResumeRunnable)
                        }
                        else -> Unit
                    }
                }
                scheduleIdleStopIfNeeded(player)
            }

            override fun onPlayerError(error: PlaybackException) {
                val nextState = AudioPlayerManager.handleServicePlayerError(
                    context = this@PlaybackService,
                    player = player,
                    error = error,
                    lastRecoveredMediaId = lastRecoveredMediaId,
                    recoveryCount = recoveryCountForCurrentMedia,
                    consecutiveSkips = consecutiveSkipCount
                )
                lastRecoveredMediaId = nextState.lastRecoveredMediaId
                recoveryCountForCurrentMedia = nextState.recoveryCount
                consecutiveSkipCount = nextState.consecutiveSkips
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
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(AudioEngineBridge.EXTRA_OPEN_NOW_PLAYING, true)
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val sessionPlayer = object : ForwardingPlayer(player) {
            override fun getAvailableCommands(): Player.Commands {
                val base = super.getAvailableCommands()
                return if (mediaItemCount > 0) {
                    base.buildUpon()
                        .add(Player.COMMAND_SEEK_TO_NEXT)
                        .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                        .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                        .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                        .build()
                } else {
                    base
                }
            }

            override fun isCommandAvailable(command: Int): Boolean {
                if (mediaItemCount > 0 && (
                        command == Player.COMMAND_SEEK_TO_NEXT ||
                            command == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM ||
                            command == Player.COMMAND_SEEK_TO_PREVIOUS ||
                            command == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
                        )
                ) {
                    return true
                }
                return super.isCommandAvailable(command)
            }

            override fun seekToNext() {
                if (super.hasNextMediaItem()) {
                    super.seekToNext()
                } else {
                    AudioEngineBridge.requestSkipNextFromSession()
                }
            }

            override fun seekToNextMediaItem() {
                if (super.hasNextMediaItem()) {
                    super.seekToNextMediaItem()
                } else {
                    AudioEngineBridge.requestSkipNextFromSession()
                }
            }
        }

        mediaSession = MediaSession.Builder(this, sessionPlayer)
            .setSessionActivity(sessionActivityPendingIntent)
            .setCallback(mediaSessionCallback)
            .setBitmapLoader(FallbackLogoBitmapLoader(this))
            .build()
        scheduleIdleStopIfNeeded(player)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (AudioEngineBridge.shouldStopServiceOnTaskRemoved(player?.mediaItemCount ?: 0)) {
            runCatching { player?.pause() }
            stopServiceAndNotification()
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(idleStopRunnable)
        mainHandler.removeCallbacks(headsetResumeRunnable)
        mainHandler.removeCallbacks(sleepTimerRunnable)
        runCatching { audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback) }
        serviceScope.cancel()
        AudioPlayerManager.releaseUsbBitPerfectRuntime()
        mediaSession?.run {
            player.stop()
            player.release()
            release()
            mediaSession = null
        }
        backingExoPlayer = null
        super.onDestroy()
    }

    companion object {
        const val MEDIA_KEY_CONNECTION_DEBOUNCE_MS = 2000L
        const val HEADSET_HOOK_DEBOUNCE_MS = 350L
        const val HEADSET_SETTLE_DELAY_MS = 400L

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
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> repeatCount > 0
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
