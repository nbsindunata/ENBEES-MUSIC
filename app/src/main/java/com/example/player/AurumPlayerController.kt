package com.example.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.local.DailyListeningDao
import com.example.data.local.DailyListeningEntity
import com.example.data.local.TrackDao
import com.example.data.local.TrackEntity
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PlaybackUiState(
    val currentTrack: TrackEntity? = null,
    val queue: List<TrackEntity> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val sessionListenedMs: Long = 0L,
    val sleepTimerRemainingMs: Long? = null,
    val errorMessage: String? = null
)

class AurumPlayerController(
    private val context: Context,
    private val trackDao: TrackDao,
    private val dailyListeningDao: DailyListeningDao,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var progressJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var queueTracks: List<TrackEntity> = emptyList()
    private var pendingUnflushedMs: Long = 0L
    private var lastTickTimeMs: Long = 0L
    private var lastStartedUri: String? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            lastTickTimeMs = System.currentTimeMillis()
            _state.value = _state.value.copy(isPlaying = isPlaying)
            if (!isPlaying) {
                flushAccumulatedListeningTime()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val uri = mediaItem?.mediaId
            val matched = queueTracks.firstOrNull { it.uriString == uri }
            val index = controller?.currentMediaItemIndex ?: -1
            _state.value = _state.value.copy(
                currentTrack = matched,
                currentIndex = index,
                durationMs = matched?.durationMs ?: controller?.duration?.coerceAtLeast(0L) ?: 0L,
                positionMs = 0L
            )
            if (uri != null && uri != lastStartedUri) {
                lastStartedUri = uri
                scope.launch(Dispatchers.IO) {
                    trackDao.recordTrackStarted(uri, System.currentTimeMillis())
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val c = controller ?: return
            val dur = c.duration.takeIf { it > 0 } ?: _state.value.currentTrack?.durationMs ?: 0L
            _state.value = _state.value.copy(
                durationMs = dur,
                isBuffering = (playbackState == Player.STATE_BUFFERING)
            )
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            _state.value = _state.value.copy(shuffleEnabled = shuffleModeEnabled)
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            _state.value = _state.value.copy(repeatMode = repeatMode)
        }

        @OptIn(UnstableApi::class)
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            val isCodecReclaimed = error.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED
            val currentUri = _state.value.currentTrack?.uriString.orEmpty()
            val hasBackup = BackupStreamRegistry.hasBackup(currentUri)
            Log.e("AurumPlayerController", "onPlayerError caught: code=${error.errorCode}, message=${error.message}, hasBackup=$hasBackup", error)

            // If PlaybackService is attempting automatic recovery or fallback to secondary stream, don't interrupt with error message
            if (isCodecReclaimed || hasBackup) {
                return
            }
            _state.value = _state.value.copy(
                errorMessage = "Gagal memutar audio: ${error.localizedMessage ?: "Format tidak didukung"}"
            )
        }
    }

    fun connect() {
        if (controllerFuture != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener({
            runCatching {
                val mediaController = future.get()
                controller = mediaController
                mediaController.addListener(playerListener)
                startProgressLoop()
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun disconnect() {
        flushAccumulatedListeningTime()
        progressJob?.cancel()
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
    }

    fun playQueue(tracks: List<TrackEntity>, startIndex: Int = 0) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post {
                playQueue(tracks, startIndex)
            }
            return
        }
        if (tracks.isEmpty()) return
        try {
            val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
            queueTracks = tracks
            val targetTrack = tracks[safeIndex]
            _state.value = _state.value.copy(
                queue = tracks,
                currentTrack = targetTrack,
                currentIndex = safeIndex,
                durationMs = targetTrack.durationMs,
                positionMs = 0L,
                errorMessage = null
            )

            val c = controller
            if (c != null) {
                val mediaItems = tracks.map { it.toMediaItem() }
                c.setMediaItems(mediaItems, safeIndex, 0L)
                c.prepare()
                c.play()
            }
        } catch (t: Throwable) {
            Log.e("AurumPlayerController", "Gagal memulai pemutaran di ExoPlayer: ${t.message}", t)
            _state.value = _state.value.copy(
                errorMessage = "Gagal memulai audio: ${t.localizedMessage ?: "Kesalahan pemutar"}"
            )
        }
    }

    fun togglePlayPause() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_IDLE && queueTracks.isNotEmpty()) {
                val idx = _state.value.currentIndex.coerceAtLeast(0)
                playQueue(queueTracks, idx)
            } else {
                c.play()
            }
        }
    }

    fun pausePlayback() {
        controller?.pause()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0L))
        _state.value = _state.value.copy(positionMs = positionMs.coerceAtLeast(0L))
    }

    fun skipNext() {
        val c = controller ?: return
        if (c.hasNextMediaItem()) {
            c.seekToNextMediaItem()
        } else if (queueTracks.isNotEmpty()) {
            c.seekTo(0, 0L)
        }
    }

    fun skipPrevious() {
        val c = controller ?: return
        if (c.currentPosition > 3500L) {
            c.seekTo(0L)
        } else if (c.hasPreviousMediaItem()) {
            c.seekToPreviousMediaItem()
        } else {
            c.seekTo(0L)
        }
    }

    fun toggleShuffle() {
        val c = controller ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
    }

    fun cycleRepeatMode() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun resetSessionTimer() {
        _state.value = _state.value.copy(sessionListenedMs = 0L)
    }

    fun setSleepTimerMinutes(minutes: Int?) {
        sleepTimerJob?.cancel()
        if (minutes == null || minutes <= 0) {
            _state.value = _state.value.copy(sleepTimerRemainingMs = null)
            return
        }
        var remaining = minutes * 60_000L
        _state.value = _state.value.copy(sleepTimerRemainingMs = remaining)
        sleepTimerJob = scope.launch {
            while (remaining > 0 && isActive) {
                delay(1000L)
                remaining -= 1000L
                _state.value = _state.value.copy(sleepTimerRemainingMs = remaining.coerceAtLeast(0L))
            }
            if (isActive) {
                pausePlayback()
                _state.value = _state.value.copy(sleepTimerRemainingMs = null)
            }
        }
    }

    fun clearError() {
        _state.value = _state.value.copy(errorMessage = null)
    }

    fun updateTrackInQueue(updated: TrackEntity) {
        queueTracks = queueTracks.map { if (it.uriString == updated.uriString) updated else it }
        val current = _state.value.currentTrack
        _state.value = _state.value.copy(
            queue = queueTracks,
            currentTrack = if (current?.uriString == updated.uriString) updated else current
        )
    }

    fun appendResolvedTrackIfMissing(resolved: TrackEntity) {
        if (!resolved.uriString.startsWith("http", ignoreCase = true)) return
        if (queueTracks.any { it.uriString == resolved.uriString }) return
        queueTracks = queueTracks + resolved
        _state.value = _state.value.copy(queue = queueTracks)
        controller?.addMediaItem(resolved.toMediaItem())
    }

    fun removeTrackFromQueue(uriString: String) {
        val idx = queueTracks.indexOfFirst { it.uriString == uriString }
        if (idx < 0) return
        val newQueue = queueTracks.filterNot { it.uriString == uriString }
        queueTracks = newQueue
        val c = controller
        if (newQueue.isEmpty()) {
            c?.stop()
            c?.clearMediaItems()
            _state.value = _state.value.copy(
                queue = emptyList(),
                currentTrack = null,
                currentIndex = -1,
                isPlaying = false,
                positionMs = 0L,
                durationMs = 0L
            )
            return
        }
        val wasCurrent = _state.value.currentTrack?.uriString == uriString
        if (c != null && idx < c.mediaItemCount) {
            c.removeMediaItem(idx)
        }
        if (wasCurrent) {
            val nextIdx = idx.coerceIn(0, newQueue.lastIndex)
            val nextTrack = newQueue[nextIdx]
            _state.value = _state.value.copy(
                queue = newQueue,
                currentTrack = nextTrack,
                currentIndex = nextIdx,
                durationMs = nextTrack.durationMs,
                positionMs = 0L
            )
        } else {
            val newCurrIdx = newQueue.indexOfFirst { it.uriString == _state.value.currentTrack?.uriString }
            _state.value = _state.value.copy(
                queue = newQueue,
                currentIndex = newCurrIdx
            )
        }
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        lastTickTimeMs = System.currentTimeMillis()
        progressJob = scope.launch {
            while (isActive) {
                val c = controller
                if (c != null) {
                    val now = System.currentTimeMillis()
                    val pos = c.currentPosition.coerceAtLeast(0L)
                    val dur = c.duration.takeIf { it > 0 } ?: _state.value.currentTrack?.durationMs ?: 0L
                    val playing = c.isPlaying

                    var newSessionMs = _state.value.sessionListenedMs
                    if (playing) {
                        val delta = (now - lastTickTimeMs).coerceIn(0L, 1500L)
                        newSessionMs += delta
                        pendingUnflushedMs += delta
                        if (pendingUnflushedMs >= 4000L) {
                            flushAccumulatedListeningTime()
                        }
                    }
                    lastTickTimeMs = now

                    _state.value = _state.value.copy(
                        positionMs = pos,
                        durationMs = dur,
                        isPlaying = playing,
                        sessionListenedMs = newSessionMs
                    )
                }
                delay(500L)
            }
        }
    }

    private fun flushAccumulatedListeningTime() {
        val delta = pendingUnflushedMs
        if (delta <= 0L) return
        pendingUnflushedMs = 0L
        val trackUri = _state.value.currentTrack?.uriString ?: return
        val now = System.currentTimeMillis()
        val dateKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
        scope.launch(Dispatchers.IO) {
            trackDao.addPlayedDuration(trackUri, delta, now)
            val existingDaily = dailyListeningDao.getByDateKey(dateKey)
            dailyListeningDao.upsertDaily(
                DailyListeningEntity(
                    dateKey = dateKey,
                    totalListenedMs = (existingDaily?.totalListenedMs ?: 0L) + delta
                )
            )
        }
    }

    private fun TrackEntity.toMediaItem(): MediaItem {
        val artworkBytes = com.example.data.scanner.AlbumArtResolver.peekMemory(uriString)
        val artworkUri = when {
            filePath.startsWith("http", ignoreCase = true) -> Uri.parse(filePath)
            albumId > 0L -> Uri.parse("content://media/external/audio/albumart/$albumId")
            else -> null
        }

        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .apply {
                if (artworkBytes != null) {
                    setArtworkData(artworkBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                } else if (artworkUri != null) {
                    setArtworkUri(artworkUri)
                }
            }
            .build()

        val isHls = mimeType.equals(MimeTypes.APPLICATION_M3U8, ignoreCase = true) ||
            uriString.contains(".m3u8", ignoreCase = true) ||
            uriString.contains("/manifest/hls", ignoreCase = true)

        return MediaItem.Builder()
            .setMediaId(uriString)
            .setUri(Uri.parse(uriString))
            .apply {
                if (isHls) {
                    setMimeType(MimeTypes.APPLICATION_M3U8)
                }
            }
            .setMediaMetadata(metadata)
            .build()
    }
}
