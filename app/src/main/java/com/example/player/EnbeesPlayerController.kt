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
import com.example.data.online.OnlineMusicRepository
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
    val isSelfHealing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val sessionListenedMs: Long = 0L,
    val sleepTimerRemainingMs: Long? = null,
    val errorMessage: String? = null
)

class EnbeesPlayerController(
    private val context: Context,
    private val trackDao: TrackDao,
    private val dailyListeningDao: DailyListeningDao,
    private val scope: CoroutineScope,
    private val onQueueEnded: (TrackEntity) -> Unit = {},
    private val isSmartShuffleEnabled: () -> Boolean = { true },
    private val onRequestStreamHealing: (track: TrackEntity, resumePositionMs: Long, errorCode: Int, errorMessage: String?) -> Boolean = { _, _, _, _ -> false }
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
    private var lastStartedStableId: String? = null
    private var notifiedQueueEndForStableId: String? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            lastTickTimeMs = System.currentTimeMillis()
            val c = controller
            val buffering = c?.playbackState == Player.STATE_BUFFERING
            _state.value = _state.value.copy(
                isPlaying = isPlaying,
                isBuffering = buffering
            )
            if (isPlaying || buffering) {
                startProgressLoop()
            } else {
                stopProgressLoop()
                flushAccumulatedListeningTime()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val mediaId = mediaItem?.mediaId
            val matched = queueTracks.firstOrNull { it.stableId == mediaId || it.uriString == mediaId }
                ?: mediaItem?.toTrackEntity()
            val index = controller?.currentMediaItemIndex ?: -1
            notifiedQueueEndForStableId = null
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

            if (c.isPlaying || buffering) {
                startProgressLoop()
            } else {
                stopProgressLoop()
            }

            if (playbackState == Player.STATE_ENDED &&
                currentTrack != null &&
                c.repeatMode == Player.REPEAT_MODE_OFF &&
                !c.hasNextMediaItem() &&
                notifiedQueueEndForStableId != currentTrack.stableId
            ) {
                notifiedQueueEndForStableId = currentTrack.stableId
                onQueueEnded(currentTrack)
            }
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
            val currentTrack = _state.value.currentTrack
            val currentUri = currentTrack?.uriString.orEmpty()
            val stableUri = currentTrack?.stableId.orEmpty()
            val hasBackup = BackupStreamRegistry.hasBackup(currentUri) ||
                BackupStreamRegistry.wasRecentlySwitchedToBackup(currentUri) ||
                BackupStreamRegistry.wasRecentlySwitchedToBackup(stableUri)
            Log.e("EnbeesPlayerController", "onPlayerError caught: code=${error.errorCode}, message=${error.message}, hasBackup=$hasBackup", error)

            if (isCodecReclaimed || hasBackup) {
                return
            }

            if (currentTrack != null && currentTrack.isOnlineStream) {
                val resumePos = controller?.currentPosition?.coerceAtLeast(0L) ?: _state.value.positionMs
                val healingStarted = onRequestStreamHealing(
                    currentTrack,
                    resumePos,
                    error.errorCode,
                    error.message
                )
                if (healingStarted) {
                    _state.value = _state.value.copy(isSelfHealing = true, errorMessage = null)
                    return
                }
            }

            _state.value = _state.value.copy(
                isSelfHealing = false,
                errorMessage = "Audio playback failed: ${error.localizedMessage ?: "Unsupported stream or network error"}"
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
                syncFromConnectedController(mediaController)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun syncFromConnectedController(mediaController: MediaController) {
        val count = mediaController.mediaItemCount
        if (count <= 0) {
            _state.value = _state.value.copy(
                shuffleEnabled = mediaController.shuffleModeEnabled,
                repeatMode = mediaController.repeatMode
            )
            return
        }

        val reconstructedQueue = (0 until count).map { i ->
            mediaController.getMediaItemAt(i).toTrackEntity()
        }
        queueTracks = reconstructedQueue
        val idx = mediaController.currentMediaItemIndex.coerceIn(0, reconstructedQueue.lastIndex)
        val current = reconstructedQueue[idx]
        val isPlaying = mediaController.isPlaying
        val isBuffering = mediaController.playbackState == Player.STATE_BUFFERING
        val pos = mediaController.currentPosition.coerceAtLeast(0L)
        val dur = mediaController.duration.takeIf { it > 0 } ?: current.durationMs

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
            shuffleEnabled = mediaController.shuffleModeEnabled,
            repeatMode = mediaController.repeatMode
        )

        scope.launch(Dispatchers.IO) {
            val dbTrack = trackDao.getTrackByUri(current.stableId)
                ?: trackDao.getTrackByUri(current.uriString)
            if (dbTrack != null) {
                val merged = current.copy(
                    isFavorite = dbTrack.isFavorite,
                    playCount = dbTrack.playCount,
                    totalPlayedMs = dbTrack.totalPlayedMs,
                    lastPlayedAtMs = dbTrack.lastPlayedAtMs
                )
                val updatedQueue = queueTracks.map {
                    if (it.stableId == current.stableId) merged else it
                }
                queueTracks = updatedQueue
                if (_state.value.currentTrack?.stableId == current.stableId) {
                    _state.value = _state.value.copy(
                        currentTrack = merged,
                        queue = updatedQueue
                    )
                }
            }
        }

        if (isPlaying || isBuffering) {
            startProgressLoop()
        } else {
            stopProgressLoop()
        }
    }

    fun disconnect() {
        flushAccumulatedListeningTime()
        stopProgressLoop()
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
            notifiedQueueEndForStableId = null
            _state.value = _state.value.copy(
                queue = tracks,
                currentTrack = targetTrack,
                currentIndex = safeIndex,
                durationMs = targetTrack.durationMs,
                positionMs = 0L,
                isSelfHealing = false,
                errorMessage = null
            )

            // Persist initial play start immediately for online/offline history tracking
            val stable = targetTrack.stableId
            if (stable != lastStartedStableId) {
                lastStartedStableId = stable
                scope.launch(Dispatchers.IO) {
                    if (targetTrack.isOnlineStream) {
                        trackDao.upsertOnlineTrackPreservingStats(targetTrack)
                    }
                    trackDao.recordTrackStarted(stable, System.currentTimeMillis())
                }
            }

            val c = controller
            if (c != null) {
                val mediaItems = tracks.map { it.toMediaItem() }
                c.setMediaItems(mediaItems, safeIndex, 0L)
                c.prepare()
                c.play()
                startProgressLoop()
            }
        } catch (t: Throwable) {
            Log.e("EnbeesPlayerController", "Failed to start playback in ExoPlayer: ${t.message}", t)
            _state.value = _state.value.copy(
                errorMessage = "Unable to start audio: ${t.localizedMessage ?: "Player error"}"
            )
        }
    }

    fun replaceHealedCurrentTrack(healedTrack: TrackEntity, resumePositionMs: Long) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post {
                replaceHealedCurrentTrack(healedTrack, resumePositionMs)
            }
            return
        }
        val c = controller ?: return
        val idx = c.currentMediaItemIndex.coerceAtLeast(0)
        queueTracks = queueTracks.map {
            if (it.stableId == healedTrack.stableId || it.uriString == healedTrack.uriString) healedTrack else it
        }
        _state.value = _state.value.copy(
            queue = queueTracks,
            currentTrack = healedTrack,
            isSelfHealing = false,
            errorMessage = null
        )
        runCatching {
            c.replaceMediaItem(idx, healedTrack.toMediaItem())
            c.seekTo(idx, resumePositionMs.coerceAtLeast(0L))
            c.prepare()
            c.play()
        }.onFailure { t ->
            Log.e("EnbeesPlayerController", "Failed to swap healed stream: ${t.message}", t)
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
        } else {
            val currentTrack = _state.value.currentTrack
            if (currentTrack != null &&
                c.repeatMode == Player.REPEAT_MODE_OFF &&
                isSmartShuffleEnabled()
            ) {
                notifiedQueueEndForStableId = currentTrack.stableId
                onQueueEnded(currentTrack)
            } else if (queueTracks.size > 1 || (queueTracks.isNotEmpty() && c.repeatMode != Player.REPEAT_MODE_OFF)) {
                c.seekTo(0, 0L)
            }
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
        queueTracks = queueTracks.map {
            if (it.stableId == updated.stableId || it.uriString == updated.uriString) updated else it
        }
        val current = _state.value.currentTrack
        _state.value = _state.value.copy(
            queue = queueTracks,
            currentTrack = if (current != null && (current.stableId == updated.stableId || current.uriString == updated.uriString)) {
                updated
            } else {
                current
            }
        )
    }

    fun appendResolvedTrackIfMissing(resolved: TrackEntity) {
        if (!resolved.uriString.startsWith("http", ignoreCase = true)) return
        appendSmartShuffleTrackIfMissing(resolved)
    }

    fun appendSmartShuffleTrackIfMissing(track: TrackEntity) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post {
                appendSmartShuffleTrackIfMissing(track)
            }
            return
        }
        if (track.uriString.isBlank()) return
        if (queueTracks.any {
                it.stableId == track.stableId ||
                    it.uriString == track.uriString ||
                    OnlineMusicRepository.isSameCoreSong(it, track)
            }
        ) {
            return
        }
        queueTracks = queueTracks + track
        _state.value = _state.value.copy(queue = queueTracks)
        controller?.addMediaItem(track.toMediaItem())
    }

    fun removeTrackFromQueue(uriString: String) {
        val idx = queueTracks.indexOfFirst { it.uriString == uriString || it.stableId == uriString }
        if (idx < 0) return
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
                isPlaying = false,
                positionMs = 0L,
                durationMs = 0L
            )
            return
        }
        val wasCurrent = _state.value.currentTrack?.let { it.uriString == uriString || it.stableId == uriString } == true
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
            val newCurrIdx = newQueue.indexOfFirst { it.stableId == _state.value.currentTrack?.stableId }
            _state.value = _state.value.copy(
                queue = newQueue,
                currentIndex = newCurrIdx
            )
        }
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
                        if (pendingUnflushedMs >= 4000L) {
                            flushAccumulatedListeningTime()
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
            if (current.isOnlineStream) {
                trackDao.upsertOnlineTrackPreservingStats(current)
            }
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

    private fun TrackEntity.toMediaItem(): MediaItem {
        val artworkBytes = com.example.data.scanner.AlbumArtResolver.peekMemory(uriString)
            ?: com.example.data.scanner.AlbumArtResolver.peekMemory(stableId)
        val artworkUri = when {
            filePath.startsWith("http", ignoreCase = true) -> Uri.parse(filePath)
            albumId > 0L -> Uri.parse("content://media/external/audio/albumart/$albumId")
            else -> null
        }

        val extras = Bundle().apply {
            putString(EXTRA_URI_STRING, uriString)
            putString(EXTRA_CANONICAL_URI, canonicalUri)
            putLong(EXTRA_MEDIA_STORE_ID, mediaStoreId)
            putString(EXTRA_TITLE, title)
            putString(EXTRA_ARTIST, artist)
            putString(EXTRA_ALBUM, album)
            putLong(EXTRA_ALBUM_ID, albumId)
            putLong(EXTRA_DURATION_MS, durationMs)
            putString(EXTRA_FOLDER_NAME, folderName)
            putString(EXTRA_FILE_PATH, filePath)
            putLong(EXTRA_FILE_SIZE_BYTES, fileSizeBytes)
            putString(EXTRA_MIME_TYPE, mimeType)
            putString(EXTRA_FORMAT_LABEL, formatLabel)
            putInt(EXTRA_SAMPLE_RATE_HZ, sampleRateHz)
            putInt(EXTRA_BIT_DEPTH, bitDepth)
            putInt(EXTRA_BITRATE_KBPS, bitrateKbps)
            putInt(EXTRA_CHANNELS, channels)
            putBoolean(EXTRA_IS_LOSSLESS, isLossless)
            putBoolean(EXTRA_IS_HIRES, isHiRes)
            putLong(EXTRA_DATE_ADDED_SEC, dateAddedSec)
            putBoolean(EXTRA_IS_FAVORITE, isFavorite)
            putBoolean(EXTRA_IS_IMPORTED_SAF, isImportedSaf)
        }

        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setExtras(extras)
            .apply {
                if (artworkBytes != null) {
                    setArtworkData(artworkBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                } else if (artworkUri != null) {
                    setArtworkUri(artworkUri)
                }
            }
            .build()

        val isHls = isHlsMediaSource(uriString, mimeType)

        return MediaItem.Builder()
            .setMediaId(stableId)
            .setUri(Uri.parse(uriString))
            .apply {
                if (isHls) {
                    setMimeType(MimeTypes.APPLICATION_M3U8)
                }
            }
            .setMediaMetadata(metadata)
            .build()
    }

    private fun MediaItem.toTrackEntity(): TrackEntity {
        val extras = mediaMetadata.extras
        val localUri = localConfiguration?.uri?.toString().orEmpty()
        val uriStr = extras?.getString(EXTRA_URI_STRING)?.takeIf { it.isNotBlank() }
            ?: localUri.ifBlank { mediaId }
        val canonical = extras?.getString(EXTRA_CANONICAL_URI)?.takeIf { it.isNotBlank() }
            ?: mediaId.ifBlank { uriStr }
        val metaTitle = extras?.getString(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
            ?: mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() }
            ?: "Enbees Track"
        val metaArtist = extras?.getString(EXTRA_ARTIST)?.takeIf { it.isNotBlank() }
            ?: mediaMetadata.artist?.toString()?.takeIf { it.isNotBlank() }
            ?: "Artis Tidak Diketahui"
        val metaAlbum = extras?.getString(EXTRA_ALBUM)?.takeIf { it.isNotBlank() }
            ?: mediaMetadata.albumTitle?.toString()?.takeIf { it.isNotBlank() }
            ?: "Enbees Music"
        val metaFilePath = extras?.getString(EXTRA_FILE_PATH)?.takeIf { it.isNotBlank() }
            ?: mediaMetadata.artworkUri?.toString().orEmpty()
        return TrackEntity(
            uriString = uriStr,
            canonicalUri = canonical,
            mediaStoreId = extras?.getLong(EXTRA_MEDIA_STORE_ID, 0L) ?: 0L,
            title = metaTitle,
            artist = metaArtist,
            album = metaAlbum,
            albumId = extras?.getLong(EXTRA_ALBUM_ID, 0L) ?: 0L,
            durationMs = extras?.getLong(EXTRA_DURATION_MS, 0L) ?: 0L,
            folderName = extras?.getString(EXTRA_FOLDER_NAME)?.ifBlank { "Internal" } ?: "Internal",
            filePath = metaFilePath,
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
    }
}
