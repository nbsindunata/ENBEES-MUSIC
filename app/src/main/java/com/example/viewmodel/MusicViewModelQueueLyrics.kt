package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.viewModelScope
import com.example.data.local.PlaylistTrackCrossRef
import com.example.data.local.TrackEntity
import com.example.data.lyrics.LrcLibTrackDto
import com.example.data.lyrics.LyricsFetchResult
import com.example.data.lyrics.LocalLyricsCalibration
import com.example.data.lyrics.LocalLyricsSyncEngine
import com.example.data.lyrics.LocalLyricsSyncPhase
import com.example.data.lyrics.LrcParser
import com.example.data.lyrics.PcmVocalFrame
import com.example.data.lyrics.LyricsTranslatorService
import com.example.player.PcmTapBus
import com.example.player.ShuffleModeOption
import com.example.repository.MetadataParser
import com.example.repository.OnlineStreamRepository
import com.example.repository.SmartShuffleQueueBuilder
import com.example.repository.SmartShuffleSelectionResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal fun MusicViewModel.suggestLyricsSearchQueryImpl(track: TrackEntity): String {
    val parsed = MetadataParser.parse(track)
    return listOf(parsed.trueArtist, parsed.trueTitle).filter { it.isNotBlank() }.joinToString(" ").trim()
        .ifBlank { MetadataParser.displayTitle(track) }
}

internal data class SmartShuffleLookaheadTrigger(
    val track: TrackEntity?,
    val currentIndex: Int,
    val queueSize: Int,
    val repeatMode: PlaybackRepeatMode,
    val enabled: Boolean
)

internal fun MusicViewModel.resetSmartShuffleSession() {
    autoPlaySimilarJob?.cancel()
    smartShuffleLookaheadJob?.cancel()
    smartShuffleInterleaveJob?.cancel()
    sameGenreQueueFillJob?.cancel()
    pendingSmartShuffleForTrackId = null
    smartShuffleAnchorTrack = null
    smartShufflePlaylistSeeds = emptyList()
    smartShuffleSessionExcludedIds.clear()
    smartShuffleTrackLabels.clear()
    _activeRadioGenreLabel.value = ""
    onlineStreamRepository.smartShuffleAiService.resetSession()
}

internal fun MusicViewModel.setSmartShuffleSeedAnchor(track: TrackEntity, queue: List<TrackEntity>) {
    smartShuffleAnchorTrack = track
    smartShufflePlaylistSeeds = if (queue.size > 1) {
        queue.filter { it.stableId != track.stableId }.take(8)
    } else {
        emptyList()
    }
}

internal fun MusicViewModel.recordSessionPlayedTrack(track: TrackEntity) {
    synchronized(recentSessionPlayedTracks) {
        recentSessionPlayedTracks.removeAll { it.stableId == track.stableId }
        recentSessionPlayedTracks.add(0, track)
        while (recentSessionPlayedTracks.size > 20) {
            recentSessionPlayedTracks.removeAt(recentSessionPlayedTracks.lastIndex)
        }
    }
}

internal fun MusicViewModel.handleTrackReadyForPrefetch(readyTrack: TrackEntity) {
    recordSessionPlayedTrack(readyTrack)
    val snapshot = playbackState.value
    if (snapshot.repeatMode != PlaybackRepeatMode.OFF) return
    if (lastPrefetchedForTrackId == readyTrack.stableId && smartShuffleLookaheadJob?.isActive == true) return
    lastPrefetchedForTrackId = readyTrack.stableId

    val currentIdx = snapshot.currentIndex
    if (currentIdx < 0) return

    val nextIdx = currentIdx + 1
    if (nextIdx < snapshot.queue.size) {
        if (readyTrack.isOnlineStream ||
            _shuffleMode.value == PlaybackShuffleMode.SMART_SHUFFLE
        ) {
            val remainingAhead = (snapshot.queue.size - 1 - currentIdx).coerceAtLeast(0)
            if (remainingAhead < 12) {
                ensureLongSameGenreQueueAhead(
                    anchor = smartShuffleAnchorTrack ?: readyTrack,
                    minAhead = 12,
                    targetTotalAhead = 20
                )
            }
        }
        val nextTrack = snapshot.queue[nextIdx]
        if (nextTrack.isOnlineStream && !nextTrack.uriString.startsWith("http", ignoreCase = true)) {
            smartShuffleLookaheadJob?.cancel()
            smartShuffleLookaheadJob = viewModelScope.launch(Dispatchers.IO) {
                try {
                    val resolved = onlineStreamRepository.resolveTrackForDownload(nextTrack).getOrNull()
                        ?: return@launch
                    val readyNext = resolved.withSyncedFavorite(favoriteStableIds.value)
                    val keepSmart = nextTrack.stableId in playbackState.value.smartRecommendedIds
                    audioPlayerManager.replaceOrAppendNextPrebufferedTrack(
                        readyTrack.stableId,
                        readyNext,
                        isSmartRecommendation = keepSmart
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.w(MusicViewModel.TAG, "Pre-buffer queue next skipped: ${t.message}")
                }
            }
        }
        return
    }

    val isSmartActive = _shuffleMode.value == PlaybackShuffleMode.SMART_SHUFFLE
    if (!readyTrack.isOnlineStream && !isSmartActive) return
    smartShuffleLookaheadJob?.cancel()
    smartShuffleLookaheadJob = viewModelScope.launch(Dispatchers.IO) {
        try {
            val anchor = smartShuffleAnchorTrack ?: readyTrack
            val nextInfo = resolveNextSmartShuffleCandidate(
                seedTrack = readyTrack,
                anchorTrack = anchor,
                playlistSeedTracks = smartShufflePlaylistSeeds
            )
            val nextTrack = nextInfo.pickedTrack ?: return@launch
            val currentNow = playbackState.value
            if (currentNow.repeatMode != PlaybackRepeatMode.OFF ||
                currentNow.currentTrack?.stableId != readyTrack.stableId
            ) {
                return@launch
            }
            smartShuffleSessionExcludedIds.add(nextTrack.stableId)
            smartShuffleTrackLabels[nextTrack.stableId] = buildSmartShuffleDisplayLabel(
                track = nextTrack,
                detectedLanguage = nextInfo.detectedLanguage,
                detectedGenre = nextInfo.detectedGenre
            )
            audioPlayerManager.replaceOrAppendNextPrebufferedTrack(
                currentTrackStableId = readyTrack.stableId,
                nextTrack = nextTrack,
                isSmartRecommendation = isSmartActive
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(MusicViewModel.TAG, "Immediate pre-fetch next skipped: ${t.message}")
        }
    }
}

internal fun MusicViewModel.observeSmartShuffleLookahead() {
    viewModelScope.launch {
        combine(
            playbackState.map {
                SmartShuffleLookaheadTrigger(
                    track = it.currentTrack,
                    currentIndex = it.currentIndex,
                    queueSize = it.queue.size,
                    repeatMode = it.repeatMode,
                    enabled = it.shuffleMode == PlaybackShuffleMode.SMART_SHUFFLE
                )
            }.distinctUntilChangedBy {
                listOf(it.track?.stableId, it.currentIndex, it.queueSize, it.repeatMode, it.enabled)
            },
            _shuffleMode
        ) { trigger, mode ->
            trigger.copy(enabled = mode == PlaybackShuffleMode.SMART_SHUFFLE)
        }.collectLatest { trigger ->
            val seedTrack = trigger.track ?: return@collectLatest
            if ((!seedTrack.isOnlineStream && !trigger.enabled) ||
                trigger.repeatMode != PlaybackRepeatMode.OFF
            ) {
                return@collectLatest
            }
            val remainingAhead = trigger.queueSize - 1 - trigger.currentIndex
            if (trigger.currentIndex < 0) return@collectLatest
            if ((seedTrack.isOnlineStream || trigger.enabled) && remainingAhead < 12) {
                ensureLongSameGenreQueueAhead(
                    anchor = smartShuffleAnchorTrack ?: seedTrack,
                    minAhead = 12,
                    targetTotalAhead = 20
                )
            }
            if (remainingAhead >= 1) {
                return@collectLatest
            }
            if (lastPrefetchedForTrackId == seedTrack.stableId && smartShuffleLookaheadJob?.isActive == true) {
                return@collectLatest
            }
            if (smartShufflePlaylistSeeds.isNotEmpty() && preResolveQueueJob?.isActive == true) {
                var waitedMs = 0L
                while (preResolveQueueJob?.isActive == true && waitedMs < 1800L) {
                    delay(150L)
                    waitedMs += 150L
                }
            }
            val latestPlayback = playbackState.value
            val latestRemaining = latestPlayback.queue.size - 1 - latestPlayback.currentIndex
            val isSmartNow = _shuffleMode.value == PlaybackShuffleMode.SMART_SHUFFLE
            if ((!seedTrack.isOnlineStream && !isSmartNow) ||
                latestPlayback.repeatMode != PlaybackRepeatMode.OFF ||
                latestPlayback.currentTrack?.stableId != seedTrack.stableId ||
                latestPlayback.currentIndex < 0 ||
                latestRemaining >= 1
            ) {
                return@collectLatest
            }

            lastPrefetchedForTrackId = seedTrack.stableId
            smartShuffleLookaheadJob?.cancel()
            smartShuffleLookaheadJob = launch(Dispatchers.IO) {
                try {
                    val anchor = smartShuffleAnchorTrack ?: seedTrack
                    val nextInfo = resolveNextSmartShuffleCandidate(
                        seedTrack = seedTrack,
                        anchorTrack = anchor,
                        playlistSeedTracks = smartShufflePlaylistSeeds
                    )
                    if (nextInfo.aiErrorMessage != null && nextInfo.pickedTrack == null) {
                        withContext(Dispatchers.Main) {
                            _statusBanner.value = nextInfo.aiErrorMessage
                        }
                    }
                    val nextTrack = nextInfo.pickedTrack ?: return@launch
                    val currentNow = playbackState.value
                    val currentRemaining = currentNow.queue.size - 1 - currentNow.currentIndex
                    val smartStillActive = _shuffleMode.value == PlaybackShuffleMode.SMART_SHUFFLE
                    if ((!seedTrack.isOnlineStream && !smartStillActive) ||
                        currentNow.repeatMode != PlaybackRepeatMode.OFF ||
                        currentNow.currentTrack?.stableId != seedTrack.stableId ||
                        currentNow.currentIndex < 0 ||
                        currentRemaining >= 1
                    ) {
                        return@launch
                    }
                    val repairedNext = if (
                        onlineStreamRepository.hasBrokenOnlineArtist(nextTrack)
                    ) {
                        withTimeoutOrNull(4_000L) {
                            onlineStreamRepository.repairOnlineTrackMetadata(nextTrack)
                        } ?: nextTrack
                    } else {
                        nextTrack
                    }
                    smartShuffleSessionExcludedIds.add(repairedNext.stableId)
                    smartShuffleTrackLabels[repairedNext.stableId] = buildSmartShuffleDisplayLabel(
                        track = repairedNext,
                        detectedLanguage = nextInfo.detectedLanguage,
                        detectedGenre = nextInfo.detectedGenre
                    )
                    audioPlayerManager.replaceOrAppendNextPrebufferedTrack(
                        currentTrackStableId = seedTrack.stableId,
                        nextTrack = repairedNext,
                        isSmartRecommendation = smartStillActive
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.w(MusicViewModel.TAG, "Smart Shuffle lookahead skipped: ${t.message}")
                }
            }
        }
    }
}

internal fun MusicViewModel.observeSmartShuffleTransitionBanners() {
    viewModelScope.launch {
        playbackState
            .map { it.currentTrack?.stableId }
            .distinctUntilChanged()
            .collect { stableId ->
                if (stableId == null) return@collect
                val label = smartShuffleTrackLabels.remove(stableId) ?: return@collect
                _statusBanner.value = String.format(activeStrings().autoPlaySimilarHint, label)
            }
    }
}

internal fun MusicViewModel.buildSmartShuffleDisplayLabel(
    track: TrackEntity,
    detectedLanguage: String,
    detectedGenre: String
): String {
    val cleanTitle = MetadataParser.displayTitle(track)
    val cleanArtist = MetadataParser.displayArtist(track)
    val meta = listOf(detectedLanguage, detectedGenre)
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString(" • ")
    return if (meta.isNotBlank()) {
        "$cleanTitle • $cleanArtist ($meta)"
    } else {
        "$cleanTitle • $cleanArtist"
    }
}

internal data class ResolvedSmartShuffleCandidate(
    val pickedTrack: TrackEntity?,
    val detectedLanguage: String = "",
    val detectedGenre: String = "",
    val aiErrorMessage: String? = null
)

internal fun MusicViewModel.snapshotFeedbackLists(): FeedbackSnapshot {
    val bArtists = synchronized(sessionBoostedArtists) { sessionBoostedArtists.toList() }
    val bGenres = synchronized(sessionBoostedGenres) { sessionBoostedGenres.toList() }
    val rArtists = synchronized(sessionRejectedArtists) { sessionRejectedArtists.toList() }
    val rGenres = synchronized(sessionRejectedGenres) { sessionRejectedGenres.toList() }
    val rIdentityKeys = synchronized(sessionRejectedIdentityKeys) { sessionRejectedIdentityKeys.toSet() }
    return FeedbackSnapshot(bArtists, bGenres, rArtists, rGenres, rIdentityKeys)
}

internal data class FeedbackSnapshot(
    val boostedArtists: List<String>,
    val boostedGenres: List<String>,
    val rejectedArtists: List<String>,
    val rejectedGenres: List<String>,
    val rejectedIdentityKeys: Set<String>
)

internal suspend fun MusicViewModel.resolveNextSmartShuffleCandidate(
    seedTrack: TrackEntity,
    anchorTrack: TrackEntity = seedTrack,
    playlistSeedTracks: List<TrackEntity> = emptyList()
): ResolvedSmartShuffleCandidate {
    val sessionRecent = synchronized(recentSessionPlayedTracks) { recentSessionPlayedTracks.toList() }
    val dbRecent20 = runCatching { trackDao.getRecentlyPlayedTracksLimit20() }.getOrDefault(emptyList())
    val historyTracks = (sessionRecent + dbRecent20 + last100PlayedTracks.value.take(20))
        .distinctBy { it.stableId }
        .take(20)
    val currentQueue = playbackState.value.queue
    val combinedRecent = (historyTracks + currentQueue).distinctBy { it.stableId }
    val feedback = snapshotFeedbackLists()
    val prefs = preferences.value
    val dislikedIds = parsePipeSet(prefs.dislikedTrackIdsCsv)
    val dislikedIdentityKeys = parsePipeSet(prefs.dislikedIdentityKeysCsv)
    val userGenres = parseCsvList(prefs.favoriteGenresCsv)
    val userArtists = parseCsvList(prefs.favoriteArtistsCsv)
        .distinctBy { it.lowercase() }
    val extraExcluded = buildSet {
        addAll(smartShuffleSessionExcludedIds)
        addAll(dislikedIds)
        add(seedTrack.stableId)
        add(anchorTrack.stableId)
        currentQueue.forEach { add(it.stableId) }
        historyTracks.forEach { add(it.stableId) }
    }
    val mergedRejectedKeys = feedback.rejectedIdentityKeys + dislikedIdentityKeys

    val skipOnlineFetch = !seedTrack.isOnlineStream && !isDeviceOnline()
    val outcome = when {
        skipOnlineFetch -> null
        !seedTrack.isOnlineStream -> withTimeoutOrNull(4_500L) {
            onlineStreamRepository.findNextSmartShuffleTrack(
                finishedTrack = seedTrack,
                recentlyPlayedTracks = combinedRecent,
                extraExcludedStableIds = extraExcluded,
                extraExcludedIdentityKeys = mergedRejectedKeys,
                useCachedAiPool = true,
                anchorTrack = anchorTrack,
                playlistSeedTracks = playlistSeedTracks,
                boostedArtists = feedback.boostedArtists,
                boostedGenres = feedback.boostedGenres,
                rejectedArtists = feedback.rejectedArtists,
                rejectedGenres = feedback.rejectedGenres,
                preferredUserGenres = userGenres,
                preferredUserArtists = userArtists
            )
        }
        else -> onlineStreamRepository.findNextSmartShuffleTrack(
            finishedTrack = seedTrack,
            recentlyPlayedTracks = combinedRecent,
            extraExcludedStableIds = extraExcluded,
            extraExcludedIdentityKeys = mergedRejectedKeys,
            useCachedAiPool = true,
            anchorTrack = anchorTrack,
            playlistSeedTracks = playlistSeedTracks,
            boostedArtists = feedback.boostedArtists,
            boostedGenres = feedback.boostedGenres,
            rejectedArtists = feedback.rejectedArtists,
            rejectedGenres = feedback.rejectedGenres,
            preferredUserGenres = userGenres,
            preferredUserArtists = userArtists
        )
    }
    val onlineSelection: SmartShuffleSelectionResult? = outcome?.selection
    // Online-only recommendations: if the online pick fails, return
    // nothing and let the refill retry. Substituting a local-library
    // song here is exactly the mixing the user rejected.
    val picked = onlineSelection?.track?.takeIf { it.isOnlineStream }
    val readyTrack = picked?.withSyncedFavorite(favoriteStableIds.value)
    return ResolvedSmartShuffleCandidate(
        pickedTrack = readyTrack,
        detectedLanguage = onlineSelection?.detectedLanguage.orEmpty(),
        detectedGenre = onlineSelection?.detectedGenre.orEmpty(),
        aiErrorMessage = outcome?.aiErrorMessage
    )
}

internal fun MusicViewModel.ensureLongSameGenreQueueAhead(
    anchor: TrackEntity,
    minAhead: Int = 12,
    targetTotalAhead: Int = 20,
    delayMs: Long = 0L,
    officialRadioOnly: Boolean? = null
) {
    val officialRadioOnly = officialRadioOnly ?: lastQueueOfficialRadio
    // Local seeds get the same long same-genre radio as online seeds
    // when Smart Shuffle is on; previously a local song only ever got
    // one recommendation appended, so Next ran out immediately.
    if (!anchor.isOnlineStream &&
        _shuffleMode.value != PlaybackShuffleMode.SMART_SHUFFLE
    ) return
    val snapshot = playbackState.value
    if (snapshot.repeatMode != PlaybackRepeatMode.OFF) return
    val remainingAhead = (snapshot.queue.size - 1 - snapshot.currentIndex).coerceAtLeast(0)
    if (remainingAhead >= minAhead) return
    if (sameGenreQueueFillJob?.isActive == true) return

    sameGenreQueueFillJob = viewModelScope.launch(Dispatchers.IO) {
        try {
            // Let the song that just started win the network first;
            // recommendations stream into the queue one by one after.
            if (delayMs > 0L) delay(delayMs)
            val latestSnapshot = playbackState.value
            val sessionRecent = synchronized(recentSessionPlayedTracks) { recentSessionPlayedTracks.toList() }
            val dbRecent = runCatching { trackDao.getRecentlyPlayedTracksLimit20() }.getOrDefault(emptyList())
            val historyTracks = (sessionRecent + dbRecent + latestSnapshot.queue).distinctBy { it.stableId }
            val feedback = snapshotFeedbackLists()
            val prefs = preferences.value
            val dislikedIds = parsePipeSet(prefs.dislikedTrackIdsCsv)
            val dislikedIdentityKeys = parsePipeSet(prefs.dislikedIdentityKeysCsv)
            val userGenres = parseCsvList(prefs.favoriteGenresCsv)
            val userArtists = parseCsvList(prefs.favoriteArtistsCsv)
                .distinctBy { it.lowercase() }
            val excludedIds = buildSet {
                addAll(smartShuffleSessionExcludedIds)
                addAll(dislikedIds)
                add(anchor.stableId)
                latestSnapshot.queue.forEach { add(it.stableId) }
                sessionRecent.forEach { add(it.stableId) }
            }
            // Online-only radio: recommendations always come from
            // online sources, never mixed with the local library,
            // even when the seed song itself is a local file.

            // Up to three fill attempts: a single pass can come back
            // short when searches/AI return few usable candidates, and
            // nothing else retriggers the fill while the same song
            // keeps playing. Each attempt re-excludes what is already
            // queued so it only adds new songs.
            var attempt = 0
            while (attempt < 3) {
                attempt++
                val snapNow = playbackState.value
                if (snapNow.repeatMode != PlaybackRepeatMode.OFF) break
                val anchorMismatch = smartShuffleAnchorTrack?.stableId
                    ?.let { it != anchor.stableId } == true
                if (anchorMismatch) break
                val remainingNow =
                    (snapNow.queue.size - 1 - snapNow.currentIndex).coerceAtLeast(0)
                if (remainingNow >= minAhead) break
                val desiredNow = (targetTotalAhead - remainingNow).coerceIn(6, 20)
                val excludedNow = excludedIds +
                    snapNow.queue.map { it.stableId } +
                    smartShuffleSessionExcludedIds
                val fillDeferred = async(Dispatchers.IO) {
                onlineStreamRepository.buildSameGenreRadioQueue(
                anchorTrack = anchor,
                recentlyPlayedTracks = historyTracks,
                extraExcludedStableIds = excludedNow,
                extraExcludedIdentityKeys = feedback.rejectedIdentityKeys + dislikedIdentityKeys,
                playlistSeedTracks = smartShufflePlaylistSeeds,
                boostedArtists = feedback.boostedArtists,
                boostedGenres = feedback.boostedGenres,
                rejectedArtists = feedback.rejectedArtists,
                rejectedGenres = feedback.rejectedGenres,
                targetCount = desiredNow,
                preferredUserGenres = userGenres,
                preferredUserArtists = userArtists,
                officialRadioOnly = officialRadioOnly
            ) { sel ->
                val currentNow = playbackState.value
                val anchorMismatchNow = smartShuffleAnchorTrack?.stableId
                    ?.let { it != anchor.stableId } == true
                if (currentNow.repeatMode != PlaybackRepeatMode.OFF || anchorMismatchNow) {
                    return@buildSameGenreRadioQueue false
                }
                val readyTrack = sel.track.withSyncedFavorite(favoriteStableIds.value)
                smartShuffleSessionExcludedIds.add(readyTrack.stableId)
                onlineStreamRepository.smartShuffleAiService.currentSessionGenreBadge()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { _activeRadioGenreLabel.value = it }
                smartShuffleTrackLabels[readyTrack.stableId] = if (officialRadioOnly) {
                    "Radio YT Music"
                } else {
                    buildSmartShuffleDisplayLabel(
                        track = readyTrack,
                        detectedLanguage = sel.detectedLanguage,
                        detectedGenre = sel.detectedGenre
                    )
                }
                withContext(Dispatchers.Main) {
                    val anchorStillMatches = smartShuffleAnchorTrack?.stableId
                        ?.let { it == anchor.stableId } ?: true
                    if (playbackState.value.repeatMode == PlaybackRepeatMode.OFF &&
                        anchorStillMatches
                    ) {
                        audioPlayerManager.appendSmartShuffleTrackIfMissing(
                            track = readyTrack,
                            isSmartRecommendation = true
                        )
                    } else {
                        false
                    }
                }
                }
                }
                val fillResult = withTimeoutOrNull(45_000L) { fillDeferred.await() }
                if (fillResult == null) {
                    fillDeferred.cancel()
                    Log.w(MusicViewModel.TAG, "[RADIO_FILL] attempt=$attempt timed out after 45s; abandoning")
                } else {
                    Log.i(MusicViewModel.TAG, "[RADIO_FILL] attempt=$attempt emitted=$fillResult")
                }
                _radioFillDiagnostic.value =
                    onlineStreamRepository.lastRadioFillDiagnostic +
                        if (fillResult == null) " • timeout, coba lagi lagu berikutnya" else ""
                // A timed-out attempt may still have blocking downloads
                // in flight; starting another attempt immediately only
                // splits a slow link further. The next track change /
                // lookahead retriggers the fill.
                if (fillResult == null) break
                if (attempt < 3) delay(2_500L)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(MusicViewModel.TAG, "Background same-genre queue fill skipped: ${t.message}")
        }
    }
}

internal suspend fun MusicViewModel.fetchSmartShuffleRecommendationsBatch(
    anchorTrack: TrackEntity,
    baseOriginals: List<TrackEntity>,
    desiredCount: Int
): List<TrackEntity> {
    val count = desiredCount.coerceIn(1, 12)
    val sessionRecent = synchronized(recentSessionPlayedTracks) { recentSessionPlayedTracks.toList() }
    val historyTracks = (sessionRecent + last100PlayedTracks.value.take(15)).distinctBy { it.stableId }
    val combinedRecent = (historyTracks + baseOriginals).distinctBy { it.stableId }
    val feedback = snapshotFeedbackLists()
    val prefs = preferences.value
    val dislikedIds = parsePipeSet(prefs.dislikedTrackIdsCsv)
    val dislikedIdentityKeys = parsePipeSet(prefs.dislikedIdentityKeysCsv)
    val userGenres = parseCsvList(prefs.favoriteGenresCsv)
    val userArtists = parseCsvList(prefs.favoriteArtistsCsv)
        .distinctBy { it.lowercase() }
    val extraExcluded = buildSet {
        addAll(smartShuffleSessionExcludedIds)
        addAll(dislikedIds)
        baseOriginals.forEach { add(it.stableId) }
        historyTracks.forEach { add(it.stableId) }
    }

    val offlineOnlySeed = !anchorTrack.isOnlineStream && baseOriginals.none { it.isOnlineStream }
    val onlineResults = if (offlineOnlySeed && !isDeviceOnline()) {
        emptyList()
    } else {
        runCatching {
            val fetchBatch: suspend () -> List<SmartShuffleSelectionResult> = {
                onlineStreamRepository.findSmartShuffleBatch(
                    anchorTrack = anchorTrack,
                    recentlyPlayedTracks = combinedRecent,
                    extraExcludedStableIds = extraExcluded,
                    extraExcludedIdentityKeys = feedback.rejectedIdentityKeys + dislikedIdentityKeys,
                    playlistSeedTracks = smartShufflePlaylistSeeds,
                    boostedArtists = feedback.boostedArtists,
                    boostedGenres = feedback.boostedGenres,
                    rejectedArtists = feedback.rejectedArtists,
                    rejectedGenres = feedback.rejectedGenres,
                    count = count,
                    preferredUserGenres = userGenres,
                    preferredUserArtists = userArtists
                )
            }
            if (offlineOnlySeed) {
                withTimeoutOrNull(4_500L) { fetchBatch() } ?: emptyList()
            } else {
                fetchBatch()
            }
        }.getOrDefault(emptyList())
    }

    val favIds = favoriteStableIds.value
    val collected = mutableListOf<TrackEntity>()
    onlineResults.forEach { res ->
        val synced = res.track.withSyncedFavorite(favIds)
        smartShuffleTrackLabels[synced.stableId] = buildSmartShuffleDisplayLabel(
            track = synced,
            detectedLanguage = res.detectedLanguage,
            detectedGenre = res.detectedGenre
        )
        collected.add(synced)
    }

    // Online-only: a short online batch stays short. Never top it
    // up from the local library.
    return collected.filter { it.isOnlineStream }
}

internal fun MusicViewModel.populateSmartShuffle3to1Queue(
    anchor: TrackEntity,
    baseOriginals: List<TrackEntity>,
    deferDelayMs: Long = 0L
) {
    if (baseOriginals.isEmpty()) return
    smartShuffleInterleaveJob?.cancel()
    smartShuffleInterleaveJob = viewModelScope.launch(Dispatchers.IO) {
        if (deferDelayMs > 0L) {
            delay(deferDelayMs)
        }
        if (_shuffleMode.value != PlaybackShuffleMode.SMART_SHUFFLE) return@launch
        if (baseOriginals.size <= 3) {
            // Single-song radio: stream ~20 same-genre recommendations
            // into the queue as each one resolves, instead of waiting
            // for a batch and inserting a single track.
            ensureLongSameGenreQueueAhead(
                anchor = anchor,
                minAhead = 20,
                targetTotalAhead = 20,
                delayMs = 2_500L
            )
            return@launch
        }
        val desiredRecs = ((baseOriginals.size + 2) / 3).coerceIn(3, 12)
        val recs = fetchSmartShuffleRecommendationsBatch(
            anchorTrack = anchor,
            baseOriginals = baseOriginals,
            desiredCount = desiredRecs
        )
        if (recs.isEmpty() || _shuffleMode.value != PlaybackShuffleMode.SMART_SHUFFLE) return@launch

        val activeCurrent = playbackState.value.currentTrack
        val interleaved = SmartShuffleQueueBuilder.interleaveRecommendations3to1(
            originalQueue = baseOriginals,
            currentTrackStableId = activeCurrent?.stableId ?: anchor.stableId,
            recommendations = recs,
            originalsPerRecommendation = 3
        )
        if (interleaved.smartRecommendedIds.isNotEmpty()) {
            smartShuffleSessionExcludedIds.addAll(interleaved.smartRecommendedIds)
            withContext(Dispatchers.Main) {
                if (_shuffleMode.value == PlaybackShuffleMode.SMART_SHUFFLE) {
                    audioPlayerManager.syncQueuePreservingCurrent(
                        newQueueIn = interleaved.queue,
                        smartRecommendedIdsIn = interleaved.smartRecommendedIds,
                        shuffleMode = ShuffleModeOption.SMART_SHUFFLE
                    )
                }
            }
        }
    }
}

internal fun MusicViewModel.recordNegativeSmartFeedback(track: TrackEntity) {
    val parsed = MetadataParser.parse(track)
    val profile = OnlineStreamRepository.detectGenreAndEraProfile(track)
    val idKey = OnlineStreamRepository.trueIdentityKeyOrNull(track)
    smartShuffleSessionExcludedIds.add(track.stableId)
    if (!idKey.isNullOrBlank()) {
        sessionRejectedIdentityKeys.add(idKey)
    }
    if (parsed.trueArtist.isNotBlank()) {
        synchronized(sessionBoostedArtists) {
            sessionBoostedArtists.removeAll { it.equals(parsed.trueArtist, ignoreCase = true) }
        }
        synchronized(sessionRejectedArtists) {
            if (sessionRejectedArtists.none { it.equals(parsed.trueArtist, ignoreCase = true) }) {
                sessionRejectedArtists.add(parsed.trueArtist)
            }
        }
    }
    val genreToken = profile.genreLabel.ifBlank { profile.searchKeywords.firstOrNull().orEmpty() }
    if (genreToken.isNotBlank()) {
        synchronized(sessionBoostedGenres) {
            sessionBoostedGenres.removeAll { it.equals(genreToken, ignoreCase = true) }
        }
        synchronized(sessionRejectedGenres) {
            if (sessionRejectedGenres.none { it.equals(genreToken, ignoreCase = true) }) {
                sessionRejectedGenres.add(genreToken)
            }
        }
    }
}

internal fun MusicViewModel.recordPositiveSmartFeedback(track: TrackEntity) {
    val parsed = MetadataParser.parse(track)
    val profile = OnlineStreamRepository.detectGenreAndEraProfile(track)
    if (parsed.trueArtist.isNotBlank()) {
        synchronized(sessionRejectedArtists) {
            sessionRejectedArtists.removeAll { it.equals(parsed.trueArtist, ignoreCase = true) }
        }
        synchronized(sessionBoostedArtists) {
            if (sessionBoostedArtists.none { it.equals(parsed.trueArtist, ignoreCase = true) }) {
                sessionBoostedArtists.add(parsed.trueArtist)
            }
        }
    }
    val genreToken = profile.genreLabel.ifBlank { profile.searchKeywords.firstOrNull().orEmpty() }
    if (genreToken.isNotBlank()) {
        synchronized(sessionRejectedGenres) {
            sessionRejectedGenres.removeAll { it.equals(genreToken, ignoreCase = true) }
        }
        synchronized(sessionBoostedGenres) {
            if (sessionBoostedGenres.none { it.equals(genreToken, ignoreCase = true) }) {
                sessionBoostedGenres.add(genreToken)
            }
        }
    }
}

internal fun MusicViewModel.handleManualSkipNext(
    skippedTrack: TrackEntity,
    positionMs: Long,
    isSmartRecommendation: Boolean
) {
    if (!isSmartRecommendation || positionMs >= 12_000L) return
    recordNegativeSmartFeedback(skippedTrack)
    if (_shuffleMode.value == PlaybackShuffleMode.SMART_SHUFFLE) {
        refreshRemainingSmartRecommendationsAfterFeedback()
    }
}

internal fun MusicViewModel.refreshRemainingSmartRecommendationsAfterFeedback() {
    val snapshot = playbackState.value
    val current = snapshot.currentTrack ?: return
    val baseOriginals = originalQueueBaseline.ifEmpty {
        snapshot.queue.filterNot { it.stableId in snapshot.smartRecommendedIds }
    }
    if (baseOriginals.isEmpty()) return
    populateSmartShuffle3to1Queue(anchor = current, baseOriginals = baseOriginals)
}

internal fun MusicViewModel.acceptSmartRecommendationImpl(track: TrackEntity) {
    audioPlayerManager.markSmartRecommendationSaved(track.stableId)
    if (originalQueueBaseline.none { it.stableId == track.stableId }) {
        originalQueueBaseline = originalQueueBaseline + track
    }
    recordPositiveSmartFeedback(track)
    val targetPlaylistId = activeCustomPlaylistId
    viewModelScope.launch(Dispatchers.IO) {
        ensureBackupRestoredBeforeMutation()
        val stable = if (track.isOnlineStream) {
            trackDao.upsertOnlineTrackPreservingStats(track).stableId
        } else {
            track.stableId
        }
        trackDao.setFavorite(stable, true)
        audioPlayerManager.updateTrackInQueue(track.copy(isFavorite = true, canonicalUri = stable))
        if (targetPlaylistId != null) {
            playlistDao.addTrackToPlaylist(PlaylistTrackCrossRef(playlistId = targetPlaylistId, trackUri = stable))
        }
        publicBackupManager.exportCurrentDatabaseToPublicBackup(db)
        val displayTitle = MetadataParser.displayTitle(track)
        withContext(Dispatchers.Main) {
            _statusBanner.value = String.format(activeStrings().smartShuffleSavedBannerFormat, displayTitle)
        }
    }
}

internal fun MusicViewModel.rejectSmartRecommendationImpl(track: TrackEntity) {
    recordNegativeSmartFeedback(track)
    audioPlayerManager.removeTrackFromQueue(track.stableId)
    val displayTitle = MetadataParser.displayTitle(track)
    _statusBanner.value = String.format(activeStrings().smartShuffleRejectedBannerFormat, displayTitle)
    if (_shuffleMode.value == PlaybackShuffleMode.SMART_SHUFFLE) {
        refreshRemainingSmartRecommendationsAfterFeedback()
    }
}

internal suspend fun MusicViewModel.launchResolvedSmartShuffleTrack(
    nextInfo: ResolvedSmartShuffleCandidate,
    expectedCurrentStableId: String? = null,
    onlyIfPlaybackWanted: Boolean = false
): Boolean {
    val readyTrack = nextInfo.pickedTrack ?: return false
    smartShuffleSessionExcludedIds.add(readyTrack.stableId)
    val label = buildSmartShuffleDisplayLabel(
        track = readyTrack,
        detectedLanguage = nextInfo.detectedLanguage,
        detectedGenre = nextInfo.detectedGenre
    )
    smartShuffleTrackLabels[readyTrack.stableId] = label
    val isSmartActive = _shuffleMode.value == PlaybackShuffleMode.SMART_SHUFFLE
    return withContext(Dispatchers.Main) {
        // Recovery fallback: check-and-mutate in the same Main
        // block, so a user Next cannot slip between the guard and
        // the skip and get hijacked by this launch.
        if (expectedCurrentStableId != null &&
            playbackState.value.currentTrack?.stableId != expectedCurrentStableId
        ) {
            return@withContext false
        }
        // Recovery fallback must not force playback if the user
        // paused while it was resolving.
        if (onlyIfPlaybackWanted && !audioPlayerManager.isPlaybackWanted()) {
            return@withContext false
        }
        audioPlayerManager.replaceOrAppendNextPrebufferedTrack(
            currentTrackStableId = playbackState.value.currentTrack?.stableId ?: readyTrack.stableId,
            nextTrack = readyTrack,
            isSmartRecommendation = isSmartActive
        )
        if (playbackState.value.queue.size <= 1) {
            startControllerQueue(readyTrack, listOf(readyTrack))
        } else {
            audioPlayerManager.skipNext()
        }
        _statusBanner.value = String.format(activeStrings().autoPlaySimilarHint, label)
        true
    }
}

internal fun MusicViewModel.handleQueueEnded(finishedTrack: TrackEntity) {
    if (!finishedTrack.isOnlineStream && _shuffleMode.value != PlaybackShuffleMode.SMART_SHUFFLE) return
    if (playbackState.value.repeatMode != PlaybackRepeatMode.OFF) return
    if (autoPlaySimilarJob?.isActive == true && pendingSmartShuffleForTrackId == finishedTrack.stableId) {
        return
    }
    autoPlaySimilarJob?.cancel()
    pendingSmartShuffleForTrackId = finishedTrack.stableId
    autoPlaySimilarJob = viewModelScope.launch(Dispatchers.IO) {
        try {
            val anchor = smartShuffleAnchorTrack ?: finishedTrack
            val nextInfo = resolveNextSmartShuffleCandidate(
                seedTrack = finishedTrack,
                anchorTrack = anchor,
                playlistSeedTracks = smartShufflePlaylistSeeds
            )
            if (!launchResolvedSmartShuffleTrack(nextInfo) && nextInfo.aiErrorMessage != null) {
                withContext(Dispatchers.Main) {
                    _statusBanner.value = nextInfo.aiErrorMessage
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(MusicViewModel.TAG, "Smart shuffle selection skipped: ${t.message}")
        } finally {
            if (pendingSmartShuffleForTrackId == finishedTrack.stableId) {
                pendingSmartShuffleForTrackId = null
            }
        }
    }
}

/**
 * Cancels in-flight stream healing and invalidates its result.
 * Called on every track change (Next/Previous/queue jump/new song
 * click/auto-advance, via AudioPlayerManager callbacks and the
 * transport functions above) so a late heal can never overwrite
 * the track the user moved to. Pause does not call this.
 */
internal fun MusicViewModel.cancelStreamHealing() {
    streamHealingGeneration.incrementAndGet()
    streamHealingJob?.cancel()
    streamHealingJob = null
}

/**
 * The track played sustainedly, so its stream is proven good:
 * restore the full 4x-per-video healing budget (attempt count,
 * failed strategies, excluded clients) for next time.
 */
internal fun MusicViewModel.resetHealingBudgetAfterSuccessfulPlayback(playedTrack: TrackEntity) {
    if (!playedTrack.isOnlineStream) return
    // Mirror the budget key used in handleRequestStreamHealing
    // exactly: the YouTube videoId when there is one, otherwise
    // the full stableId (e.g. SoundCloud), or the reset would
    // clear a different key than the one that was counted.
    val videoId = OnlineStreamRepository.extractVideoIdFromUrl(playedTrack.stableId)
        ?: playedTrack.stableId
    onlineStreamRepository.selfHealingEngine.resetHealingAttempts(videoId)
}

internal fun MusicViewModel.advanceSmartShuffleAfterError(failedTrack: TrackEntity, fallbackErrorMessage: String?) {
    autoPlaySimilarJob?.cancel()
    autoPlaySimilarJob = viewModelScope.launch(Dispatchers.IO) {
        try {
            smartShuffleSessionExcludedIds.add(failedTrack.stableId)
            val anchor = smartShuffleAnchorTrack ?: failedTrack
            val nextInfo = resolveNextSmartShuffleCandidate(
                seedTrack = failedTrack,
                anchorTrack = anchor,
                playlistSeedTracks = smartShufflePlaylistSeeds
            )
            // The user may have moved to another track while this
            // recovery fallback was resolving; never hijack that
            // track with a skip or an error banner.
            if (playbackState.value.currentTrack?.stableId != failedTrack.stableId) {
                return@launch
            }
            if (!launchResolvedSmartShuffleTrack(
                    nextInfo,
                    expectedCurrentStableId = failedTrack.stableId,
                    onlyIfPlaybackWanted = true
                )
            ) {
                withContext(Dispatchers.Main) {
                    if (playbackState.value.currentTrack?.stableId == failedTrack.stableId) {
                        audioPlayerManager.setSelfHealingStatus(
                            healing = false,
                            errorMessage = nextInfo.aiErrorMessage ?: fallbackErrorMessage ?: "Unable to recover stream."
                        )
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            withContext(Dispatchers.Main) {
                if (playbackState.value.currentTrack?.stableId == failedTrack.stableId) {
                    audioPlayerManager.setSelfHealingStatus(
                        healing = false,
                        errorMessage = fallbackErrorMessage ?: t.localizedMessage ?: "Unable to recover stream."
                    )
                }
            }
        }
    }
}

internal fun MusicViewModel.handleRequestStreamHealing(
    track: TrackEntity,
    resumePositionMs: Long,
    errorCode: Int,
    errorMessage: String?
): Boolean {
    val videoId = OnlineStreamRepository.extractVideoIdFromUrl(track.stableId) ?: track.stableId
    if (!onlineStreamRepository.selfHealingEngine.canAttemptAutoHeal(videoId, maxAttempts = 4)) {
        if ((track.isOnlineStream || _shuffleMode.value == PlaybackShuffleMode.SMART_SHUFFLE) &&
            playbackState.value.repeatMode == PlaybackRepeatMode.OFF
        ) {
            advanceSmartShuffleAfterError(track, errorMessage)
            return true
        }
        return false
    }
    // A new heal supersedes any previous one. The captured
    // generation is invalidated by cancelStreamHealing() on every
    // track change, so a result that returns after the user moved
    // on (healing resolves are not always cooperatively
    // cancellable) is dropped instead of overwriting the new
    // track. Pausing does not invalidate it; the swap itself
    // honours playWhenReady and will not force playback.
    streamHealingJob?.cancel()
    val healingGeneration = streamHealingGeneration.incrementAndGet()
    streamHealingJob = viewModelScope.launch(Dispatchers.IO) {
        val strings = activeStrings()
        val healedResult = onlineStreamRepository.healFailedOnlineTrack(
            track = track,
            errorCode = errorCode,
            errorMessage = errorMessage
        )
        withContext(Dispatchers.Main) {
            val stillCurrent = streamHealingGeneration.get() == healingGeneration &&
                playbackState.value.currentTrack?.stableId == track.stableId
            if (!stillCurrent) {
                Log.w(
                    MusicViewModel.TAG,
                    "Dropping stale healing result for ${track.stableId}; " +
                        "current is ${playbackState.value.currentTrack?.stableId}"
                )
                return@withContext
            }
            healedResult.onSuccess { healed ->
                val syncedFav = healed.withSyncedFavorite(favoriteStableIds.value)
                audioPlayerManager.replaceHealedCurrentTrack(syncedFav, resumePositionMs)
                _statusBanner.value = strings.selfHealingStreamHint
            }.onFailure { err ->
                Log.w(MusicViewModel.TAG, "Auto-healing could not recover ${track.stableId}: ${err.message}")
                if ((track.isOnlineStream || _shuffleMode.value == PlaybackShuffleMode.SMART_SHUFFLE) &&
                    playbackState.value.repeatMode == PlaybackRepeatMode.OFF
                ) {
                    advanceSmartShuffleAfterError(track, err.localizedMessage ?: errorMessage)
                } else {
                    audioPlayerManager.setSelfHealingStatus(
                        healing = false,
                        errorMessage = err.localizedMessage ?: errorMessage ?: "Unable to recover stream."
                    )
                }
            }
        }
    }
    return true
}


/**
 * A stream can sit in STATE_BUFFERING forever without ever raising
 * onPlayerError (slow/dead ccMixter-style hosts, video 2026-12-30:
 * track after track stuck at 0:00 with the morphing loader). Healing
 * only ran on player errors, so nothing recovered or skipped.
 * Nine seconds of buffering with no position progress is a dead
 * stream: heal it, and the existing budget then advances the queue.
 */
internal fun shouldTriggerBufferingWatchdog(
    bufferingMs: Long,
    startPositionMs: Long,
    currentPositionMs: Long
): Boolean =
    bufferingMs >= 9_000L && currentPositionMs <= startPositionMs + 500L

internal fun MusicViewModel.observeBufferingWatchdog() {
    viewModelScope.launch {
        playbackState
            // Only track + buffering: isPlaying toggles while a dead
            // stream buffers, and collectLatest would cancel the
            // 9-second wait every toggle (Cidade Sol stuck loading,
            // 2026-12-30, watchdog never fired).
            .map { it.currentTrack?.stableId to it.isBuffering }
            .distinctUntilChanged()
            .collectLatest { (stableId, buffering) ->
                if (stableId.isNullOrBlank() || !buffering) {
                    return@collectLatest
                }
                val track = playbackState.value.currentTrack ?: return@collectLatest
                if (!track.isOnlineStream) return@collectLatest
                val startPositionMs = playbackState.value.positionMs
                delay(9_000L)
                val now = playbackState.value
                val current = now.currentTrack ?: return@collectLatest
                if (current.stableId != stableId || !now.isBuffering) {
                    return@collectLatest
                }
                if (!shouldTriggerBufferingWatchdog(
                        bufferingMs = 9_000L,
                        startPositionMs = startPositionMs,
                        currentPositionMs = now.positionMs
                    )
                ) {
                    return@collectLatest
                }
                Log.w(
                    MusicViewModel.TAG,
                    "Buffering watchdog: ${current.stableId} stuck at " +
                        "${now.positionMs}ms, healing"
                )
                audioPlayerManager.setSelfHealingStatus(healing = true, errorMessage = null)
                handleRequestStreamHealing(
                    track = current,
                    resumePositionMs = now.positionMs.coerceAtLeast(0L),
                    errorCode = 2002,
                    errorMessage = "Buffering timeout"
                )
            }
    }
}

internal fun MusicViewModel.observeAutoFetchLyrics() {
    viewModelScope.launch {
        combine(
            playbackState.map { it.currentTrack }.distinctUntilChangedBy { it?.uriString },
            preferences.map { it.autoFetchLyrics to it.powerDataSaverEnabled }.distinctUntilChanged()
        ) { track, prefsPair ->
            Triple(track, prefsPair.first, prefsPair.second)
        }.collectLatest { (track, autoEnabled, powerSaverEnabled) ->
            if (track == null) {
                _isAutoFetchingLyrics.value = false
                return@collectLatest
            }
            val isOnlineTrack = track.isOnlineStream

            if (powerSaverEnabled && !isOnlineTrack) {
                _isAutoFetchingLyrics.value = false
                return@collectLatest
            }
            if (!isOnlineTrack && !autoEnabled) {
                _isAutoFetchingLyrics.value = false
                return@collectLatest
            }
            if (!isOnlineTrack && autoFetchedTrackUris.contains(track.uriString)) {
                _isAutoFetchingLyrics.value = false
                return@collectLatest
            }

            delay(if (isOnlineTrack) 120L else 400L)

            if (isOnlineTrack) {
                val alreadyHasLyrics = lyricsRepository.hasSavedLyrics(track)
                if (!alreadyHasLyrics) {
                    _isAutoFetchingLyrics.value = true
                }
                try {
                    coroutineScope {
                        // Swapped/junk identity (e.g. title "ROSE &
                        // Bruno Mars ~ Viral TikTok", artist "Too Good
                        // to Say Goodbye") is revised against the
                        // catalog first, so the player, queue and
                        // lyrics all work on the real song identity.
                        val revision = withTimeoutOrNull(6500L) {
                            onlineStreamRepository.reviseOnlineTrackIdentity(track)
                        }
                        val enrichment = if (revision == null) {
                            async {
                                withTimeoutOrNull(2200L) {
                                    onlineStreamRepository.enrichOnlineTrackMetadata(track)
                                }
                            }.await()
                        } else {
                            null
                        }
                        val workingTrack = if (revision != null) {
                            if (revision.track != track) {
                                audioPlayerManager.updateTrackInQueue(revision.track)
                            }
                            revision.track
                        } else if (enrichment != null) {
                            val genericArtists = setOf(
                                "artis online", "artis ccmixter", "artis tidak diketahui", "koleksi pilihan", "bandcamp artist"
                            )
                            val syntheticAlbums = setOf(
                                "musik online", "audius", "soundcloud", "hearthis", "ccmixter", "internet archive", "jiosaavn", "bandcamp", "youtube"
                            )
                            val updated = track.copy(
                                filePath = enrichment.artworkUrl ?: track.filePath,
                                artist = if (track.artist.trim().lowercase() in genericArtists && !enrichment.officialArtist.isNullOrBlank()) {
                                    enrichment.officialArtist
                                } else track.artist,
                                album = if (track.album.trim().lowercase() in syntheticAlbums && !enrichment.officialAlbum.isNullOrBlank()) {
                                    enrichment.officialAlbum
                                } else track.album
                            )
                            if (updated != track) {
                                audioPlayerManager.updateTrackInQueue(updated)
                            }
                            updated
                        } else {
                            track
                        }

                        if (!alreadyHasLyrics) {
                            val fetched = lyricsRepository.autoFetchOnlineForTrack(
                                track = workingTrack,
                                preferredArtist = revision?.track?.artist
                                    ?: enrichment?.officialArtist,
                                preferredTitle = revision?.track?.title
                                    ?: enrichment?.officialTitle
                            )
                            if (fetched != null) {
                                autoFetchedTrackUris.add(track.uriString)
                            }
                        }
                    }
                } finally {
                    _isAutoFetchingLyrics.value = false
                }
            } else {
                if (lyricsRepository.hasSavedLyrics(track)) {
                    autoFetchedTrackUris.add(track.uriString)
                    _isAutoFetchingLyrics.value = false
                    return@collectLatest
                }
                _isAutoFetchingLyrics.value = true
                try {
                    val fetched = lyricsRepository.autoFetchOnlineForTrack(track)
                    if (fetched != null) {
                        autoFetchedTrackUris.add(track.uriString)
                    }
                } finally {
                    _isAutoFetchingLyrics.value = false
                }
            }
        }
    }
}

internal fun MusicViewModel.fetchOnlineLyricsImpl(track: TrackEntity) {
    viewModelScope.launch {
        _lyricsStatus.value = LyricsUiStatus.Loading
        val enrichment = if (track.isOnlineStream) {
            withTimeoutOrNull(2000L) { onlineStreamRepository.enrichOnlineTrackMetadata(track) }
        } else null
        if (enrichment != null && !enrichment.artworkUrl.isNullOrBlank()) {
            audioPlayerManager.updateTrackInQueue(track.copy(filePath = enrichment.artworkUrl))
        }
        when (
            val res = lyricsRepository.fetchOnlineForTrack(
                track = track,
                preferredArtist = enrichment?.officialArtist,
                preferredTitle = enrichment?.officialTitle
            )
        ) {
            is LyricsFetchResult.Success -> {
                _lyricsStatus.value = LyricsUiStatus.Message("Synced lyrics saved for offline playback")
            }
            is LyricsFetchResult.Candidates -> {
                _lyricsStatus.value = LyricsUiStatus.Candidates(res.options)
            }
            is LyricsFetchResult.Error -> {
                _lyricsStatus.value = LyricsUiStatus.Message(res.message)
            }
        }
    }
}

internal fun MusicViewModel.searchOnlineLyricsImpl(query: String) {
    viewModelScope.launch {
        _lyricsStatus.value = LyricsUiStatus.Loading
        when (val res = lyricsRepository.searchOnlineLyrics(query)) {
            is LyricsFetchResult.Success -> {
                _lyricsStatus.value = LyricsUiStatus.Message("Lyrics loaded")
            }
            is LyricsFetchResult.Candidates -> {
                _lyricsStatus.value = LyricsUiStatus.Candidates(res.options)
            }
            is LyricsFetchResult.Error -> {
                _lyricsStatus.value = LyricsUiStatus.Message(res.message)
            }
        }
    }
}

internal fun MusicViewModel.applyLyricCandidateImpl(trackUri: String, candidate: LrcLibTrackDto) {
    viewModelScope.launch {
        lyricsRepository.applyCandidate(trackUri, candidate)
        _lyricsStatus.value = LyricsUiStatus.Message("Lyrics applied & saved offline")
    }
}

internal fun MusicViewModel.saveManualLyricsImpl(trackUri: String, rawText: String) {
    viewModelScope.launch {
        lyricsRepository.saveManualLyrics(trackUri, rawText)
        _lyricsStatus.value = LyricsUiStatus.Message("Lyrics saved locally")
    }
}

/**
 * After a revision upload succeeds, the shifted lyrics become this
 * track's local lyrics and the shift that produced them is cleared,
 * so replaying the song uses the revision exactly as uploaded
 * instead of the old lyrics plus a stale offset (2026-12-30).
 */
internal fun MusicViewModel.saveRevisedLyricsImpl(trackUri: String, rawText: String) {
    viewModelScope.launch {
        lyricsRepository.saveManualLyrics(trackUri, rawText)
        localLyricsSyncPrefs().edit()
            .remove("manual_${trackUri.hashCode()}")
            .apply()
        _localLyricsCalibration.value =
            _localLyricsCalibration.value?.takeIf { it.trackUri == trackUri }
                ?.copy(shiftMs = 0L, manualOffsetMs = 0L, scale = 1.0)
        _lyricsStatus.value =
            LyricsUiStatus.Message(activeStrings().lyricsRevisionApplied)
    }
}

internal fun MusicViewModel.importLrcFileImpl(trackUri: String, uri: Uri) {
    viewModelScope.launch {
        val ok = lyricsRepository.importLrcFile(trackUri, uri)
        _lyricsStatus.value = if (ok) {
            LyricsUiStatus.Message(".lrc file imported")
        } else {
            LyricsUiStatus.Message("Unable to read .lrc file")
        }
    }
}

internal fun MusicViewModel.dismissLyricsStatusImpl() {
    _lyricsStatus.value = LyricsUiStatus.Idle
}

/**
 * Automatic local lyric sync, with the user's manual offset layered on
 * top and no cloud resync: while synced lyrics are playing, the PCM tap
 * publishes vocal feature frames and [LocalLyricsSyncEngine] locks
 * onto the first vocal attack only, then shifts every timestamp by
 * that one difference. Later verses are never re-matched, so a
 * repeated or similar verse cannot pull the lyrics onto the wrong
 * line. The stored LRC is never rewritten; the result is a display
 * transform, re-derived from the intro on each play.
 */
internal fun MusicViewModel.observeLocalLyricsSync() {
    PcmTapBus.vocalFrameListener = { frame -> onLocalLyricsVocalFrame(frame) }
    viewModelScope.launch {
        combine(
            playbackPosition,
            currentLyrics,
            preferences.map { it.powerDataSaverEnabled }.distinctUntilChanged()
        ) { playback, lyrics, powerSaverEnabled ->
            Triple(playback, lyrics, powerSaverEnabled)
        }.collect { (playback, lyrics, powerSaverEnabled) ->
            val track = playback.currentTrack
            PcmTapBus.updatePlaybackAnchor(
                trackUri = track?.uriString,
                positionMs = playback.positionMs,
                isPlaying = playback.isPlaying && !playback.isBuffering
            )
            if (track == null || lyrics == null || lyrics.trackUri != track.uriString ||
                lyrics.syncedLyrics.isBlank()
            ) {
                if (track == null) {
                    PcmTapBus.lyricsSyncEnabled = false
                    localLyricsSyncSessionKey = null
                    localLyricsSyncTrackUri = null
                    localLyricsSyncLines = emptyList()
                    synchronized(localLyricsVocalFrames) { localLyricsVocalFrames.clear() }
                    _localLyricsCalibration.value = null
                } else {
                    // Lyrics often arrive seconds after playback
                    // starts (auto-fetch competing with the home
                    // load). Listening only started once lyrics
                    // existed, so the intro was already gone and
                    // the first-vocal lock could never engage for
                    // that play. Buffer feature frames from the
                    // start of the track instead; the session
                    // below reuses them when lyrics land. Bounded
                    // to the intro window so a track without
                    // lyrics does not keep the tap running.
                    if (localLyricsSyncTrackUri != track.uriString) {
                        localLyricsSyncTrackUri = track.uriString
                        localLyricsSyncSessionKey = null
                        localLyricsSyncLines = emptyList()
                        synchronized(localLyricsVocalFrames) {
                            localLyricsVocalFrames.clear()
                        }
                        localLyricsLastFramePositionMs = -1L
                        localLyricsLockApplied = false
                    }
                    PcmTapBus.lyricsSyncEnabled = playback.isPlaying &&
                        !playback.isBuffering && !powerSaverEnabled &&
                        playback.positionMs < 75_000L
                }
                return@collect
            }

            val durationMs = playback.durationMs.takeIf { it > 0L } ?: track.durationMs
            // Duration is not part of the session identity: a
            // duration that arrives or is revised mid-song used to
            // reset the session, clear the heard frames and
            // re-derive the lock, shifting the lyrics again.
            val sessionKey = listOf(
                track.uriString,
                lyrics.source,
                lyrics.syncedLyrics.hashCode().toString()
            ).joinToString("|")
            if (sessionKey != localLyricsSyncSessionKey) {
                val sameTrack = localLyricsSyncTrackUri == track.uriString
                localLyricsSyncSessionKey = sessionKey
                localLyricsSyncTrackUri = track.uriString
                localLyricsSyncDurationMs = durationMs
                // Raw LRC timing: the engine locks the first vocal
                // against the supplied timestamps themselves, with
                // no resync pre-stretching them first.
                localLyricsSyncLines = LrcParser.parseSyncedLrc(lyrics.syncedLyrics)
                if (!sameTrack) {
                    synchronized(localLyricsVocalFrames) {
                        localLyricsVocalFrames.clear()
                    }
                    localLyricsLastFramePositionMs = -1L
                }
                // Same track: frames buffered while lyrics were
                // still fetching are the intro the lock needs.
                localLyricsLastEstimateAtMs = 0L
                localLyricsListeningSinceMs = SystemClock.elapsedRealtime()
                localLyricsLockApplied = false
                localLyricsEstimateJob?.cancel()
                _localLyricsCalibration.value = loadLocalLyricsCalibration(
                    sessionKey,
                    track.uriString,
                    if (powerSaverEnabled) {
                        LocalLyricsSyncPhase.UNAVAILABLE
                    } else {
                        LocalLyricsSyncPhase.LISTENING
                    }
                )
            }

            if (durationMs > 0L) localLyricsSyncDurationMs = durationMs
            // Trusted lyrics (community revision, manual edit, own
            // .lrc file) are already fitted by a human: never let
            // the AI shift them again, and skip listening entirely
            // so playback stays lighter (user, 2026-12-30).
            val trustedLyrics = lyrics.source.contains("Revisi Enbees Music") ||
                lyrics.source.contains("LRC Manual") ||
                lyrics.source.contains("File .LRC")
            if (trustedLyrics) {
                val current = _localLyricsCalibration.value
                if (current != null && current.trackUri == track.uriString &&
                    (current.shiftMs != 0L || current.scale != 1.0)
                ) {
                    _localLyricsCalibration.value = current.copy(
                        shiftMs = 0L,
                        scale = 1.0,
                        phase = LocalLyricsSyncPhase.UNAVAILABLE
                    )
                }
            }
            val canListen = !trustedLyrics && localLyricsSyncLines.size >= 4 &&
                playback.isPlaying && !playback.isBuffering && !powerSaverEnabled
            PcmTapBus.lyricsSyncEnabled = canListen
            if (canListen && PcmTapBus.isHearing()) {
                localLyricsListeningSinceMs = SystemClock.elapsedRealtime()
            }
            val tapUnavailable = canListen &&
                SystemClock.elapsedRealtime() - localLyricsListeningSinceMs > 10_000L &&
                !PcmTapBus.isHearing()
            val current = _localLyricsCalibration.value
            if (current != null && current.trackUri == track.uriString &&
                current.phase != LocalLyricsSyncPhase.CALIBRATED
            ) {
                _localLyricsCalibration.value = current.copy(
                    phase = if (powerSaverEnabled || localLyricsSyncLines.size < 4 || tapUnavailable) {
                        LocalLyricsSyncPhase.UNAVAILABLE
                    } else {
                        LocalLyricsSyncPhase.LISTENING
                    }
                )
            }
        }
    }
}

private fun MusicViewModel.onLocalLyricsVocalFrame(frame: PcmVocalFrame) {
    if (frame.trackUri != localLyricsSyncTrackUri) return
    // No lyrics yet: buffer intro frames only, estimate nothing.
    if (localLyricsSyncLines.size < 4) {
        if (frame.positionMs > 90_000L) return
        synchronized(localLyricsVocalFrames) {
            val last = localLyricsLastFramePositionMs
            if (last >= 0L && (frame.positionMs < last - 1_000L ||
                    frame.positionMs > last + 2_500L)
            ) {
                localLyricsVocalFrames.clear()
            }
            localLyricsLastFramePositionMs = frame.positionMs
            localLyricsVocalFrames += frame
            while (localLyricsVocalFrames.size > 2_000) {
                localLyricsVocalFrames.removeAt(0)
            }
        }
        return
    }
    val shouldEstimate: Boolean
    synchronized(localLyricsVocalFrames) {
        val last = localLyricsLastFramePositionMs
        // A seek invalidates the heard pattern. Pause/resume does not:
        // frames simply stop and continue near the same position.
        if (last >= 0L && (frame.positionMs < last - 1_000L || frame.positionMs > last + 2_500L)) {
            localLyricsVocalFrames.clear()
        }
        localLyricsLastFramePositionMs = frame.positionMs
        localLyricsVocalFrames += frame
        // Keep at most about fifteen minutes of 100 ms-scale features.
        while (localLyricsVocalFrames.size > 18_000) {
            localLyricsVocalFrames.removeAt(0)
        }
        val observedMs = if (localLyricsVocalFrames.size < 2) {
            0L
        } else {
            localLyricsVocalFrames.last().positionMs - localLyricsVocalFrames.first().positionMs
        }
        val now = SystemClock.elapsedRealtime()
        // One-shot: after the first lock is applied, never
        // re-estimate. Re-estimating every two seconds with a
        // smoothing step of up to a second let the shift walk
        // back and forth, flipping the active line and scrolling
        // the list up and down while the song played.
        shouldEstimate = !localLyricsLockApplied &&
            observedMs >= 8_000L &&
            now - localLyricsLastEstimateAtMs >= 2_000L &&
            localLyricsEstimateJob?.isActive != true
        if (shouldEstimate) localLyricsLastEstimateAtMs = now
    }
    if (!shouldEstimate) return

    val sessionKey = localLyricsSyncSessionKey ?: return
    val trackUri = localLyricsSyncTrackUri ?: return
    val lines = localLyricsSyncLines
    val durationMs = localLyricsSyncDurationMs
    localLyricsEstimateJob = viewModelScope.launch(Dispatchers.Default) {
        // Copy off the audio thread; the frame callback only appends.
        val frames = synchronized(localLyricsVocalFrames) { localLyricsVocalFrames.toList() }
        val estimate = LocalLyricsSyncEngine.estimate(
            trackUri = trackUri,
            lines = lines,
            frames = frames,
            trackDurationMs = durationMs
        ) ?: return@launch
        if (sessionKey != localLyricsSyncSessionKey) return@launch
        // Apply the lock directly, once. Bounded-step smoothing
        // toward it over repeated estimates was the other half of
        // the back-and-forth: the shift kept moving every two
        // seconds instead of landing and staying.
        val applied = estimate.copy(
            manualOffsetMs = _localLyricsCalibration.value
                ?.takeIf { it.trackUri == estimate.trackUri }
                ?.manualOffsetMs ?: 0L
        )
        localLyricsLockApplied = true
        _localLyricsCalibration.value = applied
        if (applied.confidence >= 0.72f && applied.observedMs >= 30_000L) {
            saveLocalLyricsCalibration(sessionKey, applied)
        }
    }
}

private fun MusicViewModel.localLyricsSyncPrefs() =
    getApplication<Application>().getSharedPreferences(
        "enbees_local_lyrics_sync",
        Context.MODE_PRIVATE
    )

private fun MusicViewModel.loadLocalLyricsCalibration(
    sessionKey: String,
    trackUri: String,
    idlePhase: LocalLyricsSyncPhase
): LocalLyricsCalibration {
    val prefs = localLyricsSyncPrefs()
    val key = sessionKey.hashCode().toString()
    // Fit keys are versioned: a shift saved by the old whole-song
    // correlation must not be reused now that sync locks the first
    // vocal only. The manual offset is the user's preference for
    // the song, so it is keyed by track alone: keying it by lyric
    // source and text hash lost it whenever Fetch Online Lyrics
    // replaced the lyrics. The old session key is read once as a
    // migration fallback.
    val manualKey = "manual_${trackUri.hashCode()}"
    val manualOffsetMs = if (prefs.contains(manualKey)) {
        prefs.getLong(manualKey, 0L)
    } else {
        prefs.getLong("${key}_manual", 0L)
    }
    val hasFit = prefs.contains("${key}_v2_shift")
    return LocalLyricsCalibration(
        trackUri = trackUri,
        shiftMs = prefs.getLong("${key}_v2_shift", 0L),
        manualOffsetMs = manualOffsetMs,
        scale = prefs.getFloat("${key}_v2_scale", 1f).toDouble(),
        confidence = prefs.getFloat("${key}_v2_confidence", 0f),
        observedMs = prefs.getLong("${key}_v2_observed", 0L),
        phase = if (hasFit) LocalLyricsSyncPhase.CALIBRATED else idlePhase
    )
}

/**
 * Manual lyric offset, kept beside the automatic local sync. It is a
 * display transform layered on top of the automatic fit and saved per
 * track, so a listener who likes the line earlier or
 * later keeps that preference on the next play. The stored LRC and the
 * automatic calibration are untouched.
 */
internal fun MusicViewModel.shiftManualLyricsOffsetImpl(deltaMs: Long) {
    val trackUri = localLyricsSyncTrackUri ?: return
    val current = _localLyricsCalibration.value
        ?.takeIf { it.trackUri == trackUri }
        ?: LocalLyricsCalibration(trackUri = trackUri)
    // No artificial cap: some uploads start a minute off, and the
        // user asked to shift freely in half-second steps.
        val manualOffsetMs = current.manualOffsetMs + deltaMs
    _localLyricsCalibration.value = current.copy(manualOffsetMs = manualOffsetMs)
    // Per track, not per lyric text: see loadLocalLyricsCalibration.
    localLyricsSyncPrefs().edit()
        .putLong("manual_${trackUri.hashCode()}", manualOffsetMs)
        .apply()
}

private fun MusicViewModel.saveLocalLyricsCalibration(
    sessionKey: String,
    calibration: LocalLyricsCalibration
) {
    val key = sessionKey.hashCode().toString()
    localLyricsSyncPrefs().edit()
        .putLong("${key}_v2_shift", calibration.shiftMs)
        .putFloat("${key}_v2_scale", calibration.scale.toFloat())
        .putFloat("${key}_v2_confidence", calibration.confidence)
        .putLong("${key}_v2_observed", calibration.observedMs)
        .apply()
}

internal fun MusicViewModel.toggleLyricsTranslationImpl(track: TrackEntity, lines: List<String>) {
    if (lines.isEmpty()) return
    if (_showTranslatedLyrics.value) {
        _showTranslatedLyrics.value = false
        return
    }
    val cacheKey = "${track.uriString}|${lines.size}|${lines.firstOrNull()?.hashCode() ?: 0}"
    if (lastTranslatedKey == cacheKey && _translatedLyricsLines.value.isNotEmpty()) {
        _showTranslatedLyrics.value = true
        return
    }
    if (_isTranslatingLyrics.value) return
    translateLyricsJob?.cancel()
    translateLyricsJob = viewModelScope.launch {
        _isTranslatingLyrics.value = true
        try {
            val targetLang = LyricsTranslatorService.resolveTargetLanguage(
                appLanguageCode = preferences.value.appLanguageCode,
                sampleLines = lines
            )
            val res = withContext(Dispatchers.IO) {
                lyricsTranslatorService.translateLines(
                    cacheKey = cacheKey,
                    lines = lines,
                    targetLanguageCode = targetLang,
                    songTitle = MetadataParser.displayTitle(track),
                    songArtist = MetadataParser.displayArtist(track)
                )
            }
            res.onSuccess { map ->
                lastTranslatedKey = cacheKey
                _translatedLyricsLines.value = map
                _showTranslatedLyrics.value = true
            }.onFailure { err ->
                val fallbackMsg = if (isIndonesianLocale()) {
                    "Gagal menerjemahkan lirik. Periksa koneksi internet."
                } else {
                    "Failed to translate lyrics. Check your connection."
                }
                _lyricsStatus.value = LyricsUiStatus.Message(err.localizedMessage ?: fallbackMsg)
            }
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            _isTranslatingLyrics.value = false
        }
    }
}

internal fun MusicViewModel.cycleShuffleModeImpl() {
    val currentMode = playbackState.value.shuffleMode
    val nextMode = when (currentMode) {
        PlaybackShuffleMode.NORMAL -> PlaybackShuffleMode.REGULAR_SHUFFLE
        PlaybackShuffleMode.REGULAR_SHUFFLE -> PlaybackShuffleMode.SMART_SHUFFLE
        PlaybackShuffleMode.SMART_SHUFFLE -> PlaybackShuffleMode.NORMAL
    }
    applyShuffleMode(nextMode)
}

internal fun MusicViewModel.toggleSmartShuffleImpl() {
    val nextMode = if (_shuffleMode.value == PlaybackShuffleMode.SMART_SHUFFLE) {
        PlaybackShuffleMode.NORMAL
    } else {
        PlaybackShuffleMode.SMART_SHUFFLE
    }
    applyShuffleMode(nextMode)
}

internal fun MusicViewModel.applyShuffleMode(nextMode: PlaybackShuffleMode) {
    _shuffleMode.value = nextMode
    viewModelScope.launch {
        preferencesRepository.setSmartShuffleEnabled(nextMode == PlaybackShuffleMode.SMART_SHUFFLE)
    }

    val currentPlayback = playbackState.value
    val currentQueue = currentPlayback.queue
    val currentTrack = currentPlayback.currentTrack
    val strings = activeStrings()

    if (currentQueue.isNotEmpty() && originalQueueBaseline.isEmpty()) {
        originalQueueBaseline = currentQueue.filterNot { it.stableId in currentPlayback.smartRecommendedIds }
    }

    when (nextMode) {
        PlaybackShuffleMode.NORMAL,
        PlaybackShuffleMode.REGULAR_SHUFFLE -> {
            smartShuffleInterleaveJob?.cancel()
            val playerMode = nextMode.toPlayerOption()
            if (currentQueue.isNotEmpty() && currentPlayback.smartRecommendedIds.isNotEmpty()) {
                val cleanedQueue = SmartShuffleQueueBuilder.stripUnsavedRecommendations(
                    currentQueue = currentQueue,
                    smartRecommendedIds = currentPlayback.smartRecommendedIds,
                    originalBaseline = originalQueueBaseline
                )
                if (cleanedQueue.isNotEmpty()) {
                    audioPlayerManager.syncQueuePreservingCurrent(
                        newQueueIn = cleanedQueue,
                        smartRecommendedIdsIn = emptySet(),
                        shuffleMode = playerMode,
                        allowQueueShrink = true
                    )
                } else {
                    audioPlayerManager.setShuffleModeOption(playerMode)
                }
            } else {
                audioPlayerManager.setShuffleModeOption(playerMode)
            }
            _statusBanner.value = if (nextMode == PlaybackShuffleMode.NORMAL) {
                strings.shuffleModeNormal
            } else {
                strings.shuffleModeRegular
            }
        }

        PlaybackShuffleMode.SMART_SHUFFLE -> {
            audioPlayerManager.setShuffleModeOption(ShuffleModeOption.SMART_SHUFFLE)
            _statusBanner.value = strings.shuffleModeSmart
            if (currentTrack != null) {
                if (smartShuffleAnchorTrack == null) {
                    setSmartShuffleSeedAnchor(currentTrack, currentQueue)
                }
                val base = originalQueueBaseline.ifEmpty {
                    currentQueue.filterNot { it.stableId in currentPlayback.smartRecommendedIds }
                }
                if (base.isNotEmpty()) {
                    populateSmartShuffle3to1Queue(anchor = currentTrack, baseOriginals = base)
                }
            }
        }
    }
}
