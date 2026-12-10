package com.example.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.MainActivity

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
        val player = AudioPlayerManager.createConfiguredExoPlayer(this)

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
