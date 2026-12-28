package com.example.viewmodel

import android.content.IntentSender
import com.example.data.local.TrackEntity
import com.example.data.lyrics.LrcLibTrackDto
import com.example.player.EqualizerUiState
import com.example.player.PlaybackUiState
import com.example.player.RepeatModeOption
import com.example.player.ShuffleModeOption
import com.example.repository.OnlinePlatform
import com.example.repository.OnlinePlaylistSuggestion
import com.example.repository.OnlineSearchFilter
import com.example.ui.components.OnlineSourceBrand

enum class LibraryFilterTab(val label: String) {
    ALL("All"),
    HIRES("Hi-Res"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    GENRES("Genres"),
    FOLDERS("Folders")
}

enum class LibrarySortOption {
    QUALITY_DESC,
    TITLE_ASC,
    TITLE_DESC,
    ARTIST_ASC,
    ALBUM_ASC,
    RECENTLY_ADDED,
    DURATION_DESC,
    MOST_PLAYED;

    companion object {
        fun fromKey(key: String?): LibrarySortOption {
            return entries.firstOrNull { it.name.equals(key, ignoreCase = true) } ?: QUALITY_DESC
        }
    }
}

enum class SmartPlaylistType(val title: String, val subtitle: String) {
    HISTORY_100("History Play", "Your recently played local & online tracks"),
    LIKED_ONLINE("Liked Online Songs", "Your favorite online streaming collection"),
    LONGEST_PLAYED("Longest Played", "Favorites ranked by total listening time"),
    HIRES_MASTER("Hi-Res & Lossless", "Studio-grade FLAC, WAV, ALAC audio"),
    FAVORITES("Favorites", "Tracks you have hearted"),
    MOST_PLAYED("Most Played", "Ordered by playback frequency"),
    RECENTLY_ADDED("Recently Synced", "Newest additions to your local library")
}

sealed interface LyricsUiStatus {
    data object Idle : LyricsUiStatus
    data object Loading : LyricsUiStatus
    data class Candidates(val results: List<LrcLibTrackDto>) : LyricsUiStatus
    data class Message(val text: String) : LyricsUiStatus
}

sealed interface UpdateCheckStatus {
    data object Idle : UpdateCheckStatus
    data object Checking : UpdateCheckStatus
    data class UpToDate(val checkedAtMs: Long) : UpdateCheckStatus
    data class Available(
        val versionName: String,
        val versionCode: Int?,
        val notes: String,
        val apkUrl: String,
        val apkSizeBytes: Long
    ) : UpdateCheckStatus
    data class Downloading(
        val versionName: String,
        val progressPercent: Int,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateCheckStatus
    data class ReadyToInstall(
        val versionName: String,
        val apkPath: String
    ) : UpdateCheckStatus
    data class Error(val message: String) : UpdateCheckStatus
}

internal data class RemoteUpdate(
    val versionName: String,
    val versionCode: Int?,
    val notes: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val publishedAtMs: Long
)

enum class PlaybackRepeatMode {
    OFF,
    ALL,
    ONE
}

enum class PlaybackShuffleMode {
    NORMAL,
    REGULAR_SHUFFLE,
    SMART_SHUFFLE
}

data class PlayerUiState(
    val currentTrack: TrackEntity? = null,
    val queue: List<TrackEntity> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isSelfHealing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val shuffleMode: PlaybackShuffleMode = PlaybackShuffleMode.NORMAL,
    val smartRecommendedIds: Set<String> = emptySet(),
    val repeatMode: PlaybackRepeatMode = PlaybackRepeatMode.OFF,
    val sessionListenedMs: Long = 0L,
    val sleepTimerRemainingMs: Long? = null,
    val errorMessage: String? = null
)

data class EqBandState(
    val index: Int,
    val centerFreqHz: Int,
    val label: String,
    val gainDb: Float
)

data class EqUiState(
    val isEnabled: Boolean = true,
    val bitPerfectMode: Boolean = false,
    val isAttachedToSession: Boolean = false,
    val minDb: Float = -15f,
    val maxDb: Float = 15f,
    val bands: List<EqBandState> = EqualizerUiState.defaultBands().map {
        EqBandState(it.index, it.centerFreqHz, it.label, it.gainDb)
    },
    val bassBoostStrength: Int = 250,
    val virtualizerStrength: Int = 180,
    val preAmpDb: Float = 0f,
    val carAudioBoostEnabled: Boolean = false,
    val activePresetName: String = "Warm Walnut",
    val surroundMode: com.example.player.SurroundMode = com.example.player.SurroundMode.OFF,
    val spatialAudioMode: com.example.player.SpatialAudioMode = com.example.player.SpatialAudioMode.OFF,
    val crossfeedEnabled: Boolean = true,
    val crossfeedStrength: Float = 0.22f,
    val headphoneModel: String = "",
    val headphoneCorrectionEnabled: Boolean = false
)

enum class OnlineSearchFilterOption {
    ALL,
    TRACKS_ONLY,
    PLAYLISTS_ONLY,
    HIRES_LOSSLESS,
    DOWNLOADED
}

data class OnlinePlaylistUi(
    val id: String,
    val title: String,
    val creator: String,
    val artworkUrl: String,
    val trackCount: Int,
    val platform: OnlineSourceBrand,
    val preloadedTracks: List<TrackEntity> = emptyList()
)

data class GoogleAccountUiState(
    val isSignedIn: Boolean = false,
    val displayName: String = "",
    val email: String = ""
)

data class PendingMediaDeleteRequest(
    val intentSender: IntentSender,
    val track: TrackEntity
)

internal fun RepeatModeOption.toUi(): PlaybackRepeatMode = when (this) {
    RepeatModeOption.OFF -> PlaybackRepeatMode.OFF
    RepeatModeOption.ALL -> PlaybackRepeatMode.ALL
    RepeatModeOption.ONE -> PlaybackRepeatMode.ONE
}

internal fun ShuffleModeOption.toUi(): PlaybackShuffleMode = when (this) {
    ShuffleModeOption.NORMAL -> PlaybackShuffleMode.NORMAL
    ShuffleModeOption.REGULAR_SHUFFLE -> PlaybackShuffleMode.REGULAR_SHUFFLE
    ShuffleModeOption.SMART_SHUFFLE -> PlaybackShuffleMode.SMART_SHUFFLE
}

internal fun PlaybackShuffleMode.toPlayerOption(): ShuffleModeOption = when (this) {
    PlaybackShuffleMode.NORMAL -> ShuffleModeOption.NORMAL
    PlaybackShuffleMode.REGULAR_SHUFFLE -> ShuffleModeOption.REGULAR_SHUFFLE
    PlaybackShuffleMode.SMART_SHUFFLE -> ShuffleModeOption.SMART_SHUFFLE
}

internal fun PlaybackUiState.toUi(): PlayerUiState = PlayerUiState(
    currentTrack = currentTrack,
    queue = queue,
    currentIndex = currentIndex,
    isPlaying = isPlaying,
    isBuffering = isBuffering,
    isSelfHealing = isSelfHealing,
    positionMs = positionMs,
    durationMs = durationMs,
    shuffleEnabled = shuffleEnabled,
    shuffleMode = shuffleMode.toUi(),
    smartRecommendedIds = smartRecommendedIds,
    repeatMode = repeatMode.toUi(),
    sessionListenedMs = sessionListenedMs,
    sleepTimerRemainingMs = sleepTimerRemainingMs,
    errorMessage = errorMessage
)

internal fun EqualizerUiState.toUi(): EqUiState = EqUiState(
    isEnabled = isEnabled,
    bitPerfectMode = bitPerfectMode,
    isAttachedToSession = isAttachedToSession,
    minDb = minDb,
    maxDb = maxDb,
    bands = bands.map { EqBandState(it.index, it.centerFreqHz, it.label, it.gainDb) },
    bassBoostStrength = bassBoostStrength,
    virtualizerStrength = virtualizerStrength,
    preAmpDb = preAmpDb,
    carAudioBoostEnabled = carAudioBoostEnabled,
    activePresetName = activePresetName,
    surroundMode = surroundMode,
    spatialAudioMode = spatialAudioMode,
    crossfeedEnabled = crossfeedEnabled,
    crossfeedStrength = crossfeedStrength,
    headphoneModel = headphoneModel,
    headphoneCorrectionEnabled = headphoneCorrectionEnabled
)

internal fun OnlinePlatform.toBrand(): OnlineSourceBrand = when (this) {
    OnlinePlatform.ARCHIVE -> OnlineSourceBrand.ARCHIVE
    OnlinePlatform.CCMIXTER -> OnlineSourceBrand.CCMIXTER
    OnlinePlatform.JIOSAAVN -> OnlineSourceBrand.JIOSAAVN
    OnlinePlatform.AUDIUS -> OnlineSourceBrand.AUDIUS
    OnlinePlatform.HEARTHIS -> OnlineSourceBrand.HEARTHIS
    OnlinePlatform.BANDCAMP -> OnlineSourceBrand.BANDCAMP
    OnlinePlatform.SOUNDCLOUD -> OnlineSourceBrand.SOUNDCLOUD
    OnlinePlatform.YOUTUBE -> OnlineSourceBrand.YOUTUBE
}

internal fun OnlineSourceBrand.toRepoPlatform(): OnlinePlatform = when (this) {
    OnlineSourceBrand.ARCHIVE -> OnlinePlatform.ARCHIVE
    OnlineSourceBrand.CCMIXTER -> OnlinePlatform.CCMIXTER
    OnlineSourceBrand.JIOSAAVN -> OnlinePlatform.JIOSAAVN
    OnlineSourceBrand.AUDIUS -> OnlinePlatform.AUDIUS
    OnlineSourceBrand.HEARTHIS -> OnlinePlatform.HEARTHIS
    OnlineSourceBrand.BANDCAMP -> OnlinePlatform.BANDCAMP
    OnlineSourceBrand.SOUNDCLOUD -> OnlinePlatform.SOUNDCLOUD
    OnlineSourceBrand.YOUTUBE -> OnlinePlatform.YOUTUBE
}

internal fun OnlineSearchFilterOption.toRepoFilter(): OnlineSearchFilter = when (this) {
    OnlineSearchFilterOption.ALL -> OnlineSearchFilter.ALL
    OnlineSearchFilterOption.TRACKS_ONLY -> OnlineSearchFilter.TRACKS_ONLY
    OnlineSearchFilterOption.PLAYLISTS_ONLY -> OnlineSearchFilter.PLAYLISTS_ONLY
    OnlineSearchFilterOption.HIRES_LOSSLESS -> OnlineSearchFilter.HIRES_LOSSLESS
    OnlineSearchFilterOption.DOWNLOADED -> OnlineSearchFilter.DOWNLOADED
}

internal fun OnlinePlaylistSuggestion.toUi(): OnlinePlaylistUi = OnlinePlaylistUi(
    id = id,
    title = title,
    creator = creator,
    artworkUrl = artworkUrl,
    trackCount = trackCount,
    platform = platform.toBrand(),
    preloadedTracks = preloadedTracks
)

internal fun OnlinePlaylistUi.toRepoSuggestion(): OnlinePlaylistSuggestion = OnlinePlaylistSuggestion(
    id = id,
    title = title,
    creator = creator,
    artworkUrl = artworkUrl,
    trackCount = trackCount,
    platform = platform.toRepoPlatform(),
    preloadedTracks = preloadedTracks
)
