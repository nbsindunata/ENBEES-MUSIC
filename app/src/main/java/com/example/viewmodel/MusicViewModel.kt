package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.BatteryManager
import android.util.Log
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.local.DailyListeningEntity
import com.example.data.local.EnbeesDatabase
import com.example.data.local.EqPresetEntity
import com.example.data.local.LyricsEntity
import com.example.data.local.PlaylistEntity
import com.example.data.local.PlaylistTrackCrossRef
import com.example.data.local.PreferencesRepository
import com.example.data.local.TrackEntity
import com.example.data.local.UserAudioPreferences
import com.example.data.lyrics.LrcLibTrackDto
import com.example.data.lyrics.LyricsAiSyncService
import com.example.data.lyrics.LyricsFetchResult
import com.example.data.lyrics.LyricsRepository
import com.example.data.lyrics.LyricsSyncHint
import com.example.data.online.GoogleAccountState
import com.example.data.online.GoogleAuthManager
import com.example.data.online.OnlineTrackDownloader
import com.example.data.online.PowerDataOptimizerAiService
import com.example.data.online.PowerDataUsageSnapshot
import com.example.data.scanner.AlbumArtResolver
import com.example.data.scanner.MusicLibraryScanner
import com.example.player.AudioPlayerManager
import com.example.player.EqualizerManager
import com.example.player.EqualizerUiState
import com.example.player.PlaybackUiState
import com.example.player.PowerDataSaverConfig
import com.example.player.RepeatModeOption
import com.example.repository.OnlinePlatform
import com.example.repository.OnlinePlaylistSuggestion
import com.example.repository.OnlineSearchFilter
import com.example.repository.OnlineStreamRepository
import com.example.repository.SmartShuffleSelectionResult
import com.example.ui.components.OnlineSourceBrand
import com.example.ui.i18n.AppLanguage
import com.example.ui.i18n.stringsFor
import com.example.ui.theme.AppThemeOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

enum class LibraryFilterTab(val label: String) {
    ALL("All"),
    HIRES("Hi-Res"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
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
}

enum class PlaybackRepeatMode {
    OFF,
    ALL,
    ONE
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
    val activePresetName: String = "Warm Walnut"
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

class MusicViewModel(application: Application) : AndroidViewModel(application) {

    val appVersionName: String = BuildConfig.VERSION_NAME
    val appVersionCode: Int = BuildConfig.VERSION_CODE

    private val db = EnbeesDatabase.getInstance(application)
    private val trackDao = db.trackDao()
    private val playlistDao = db.playlistDao()
    private val lyricsDao = db.lyricsDao()
    private val equalizerDao = db.equalizerDao()
    private val dailyListeningDao = db.dailyListeningDao()

    private val preferencesRepository = PreferencesRepository(application)
    private val scanner = MusicLibraryScanner(application, trackDao)
    private val lyricsRepository = LyricsRepository(application, lyricsDao)
    private val onlineStreamRepository = OnlineStreamRepository(application)
    private val trackDownloader = OnlineTrackDownloader(application, onlineStreamRepository)
    private val powerDataOptimizerAiService = PowerDataOptimizerAiService()
    private val lyricsAiSyncService = LyricsAiSyncService()
    private val googleAuthManager = GoogleAuthManager(application)

    private var autoPlaySimilarJob: Job? = null
    private var smartShuffleLookaheadJob: Job? = null
    private var streamHealingJob: Job? = null
    @Volatile
    private var pendingSmartShuffleForTrackId: String? = null
    private var smartShuffleAnchorTrack: TrackEntity? = null
    private var smartShufflePlaylistSeeds: List<TrackEntity> = emptyList()
    private val smartShuffleSessionExcludedIds = Collections.synchronizedSet(HashSet<String>())
    private val smartShuffleTrackLabels = ConcurrentHashMap<String, String>()

    private val audioPlayerManager: AudioPlayerManager = AudioPlayerManager(
        context = application,
        trackDao = trackDao,
        dailyListeningDao = dailyListeningDao,
        scope = viewModelScope,
        isSameCoreSong = { a, b -> OnlineStreamRepository.isSameCoreSong(a, b) },
        onQueueEnded = { finishedTrack -> handleQueueEnded(finishedTrack) },
        isSmartShuffleEnabled = { preferences.value.smartShuffleEnabled },
        onRequestStreamHealing = { track, resumePos, errCode, errMsg ->
            handleRequestStreamHealing(track, resumePos, errCode, errMsg)
        }
    )
    private val equalizerManager = EqualizerManager(equalizerDao, preferencesRepository, viewModelScope)

    private var observerStarted = false

    private fun activeStrings() = stringsFor(AppLanguage.fromCode(preferences.value.appLanguageCode))

    private fun isIndonesianLocale(): Boolean =
        AppLanguage.fromCode(preferences.value.appLanguageCode) == AppLanguage.INDONESIAN

    private fun showErrorWithToast(message: String) {
        _statusBanner.value = message
        Toast.makeText(getApplication(), message, Toast.LENGTH_SHORT).show()
    }

    private fun TrackEntity.withSyncedFavorite(favIds: Set<String>): TrackEntity {
        val fav = stableId in favIds
        return if (isFavorite == fav) this else copy(isFavorite = fav)
    }

    private val _hasAudioPermission = MutableStateFlow(false)
    val hasAudioPermission: StateFlow<Boolean> = _hasAudioPermission.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedLibraryTab = MutableStateFlow(LibraryFilterTab.ALL)
    val selectedLibraryTab: StateFlow<LibraryFilterTab> = _selectedLibraryTab.asStateFlow()

    private val _isOnlineMode = MutableStateFlow(false)
    val isOnlineMode: StateFlow<Boolean> = _isOnlineMode.asStateFlow()

    private val _onlineQuery = MutableStateFlow("")
    val onlineQuery: StateFlow<String> = _onlineQuery.asStateFlow()

    private val _onlineSearchSuggestions = MutableStateFlow<List<String>>(emptyList())
    val onlineSearchSuggestions: StateFlow<List<String>> = _onlineSearchSuggestions.asStateFlow()

    private val _rawOnlineTracks = MutableStateFlow<List<TrackEntity>>(emptyList())
    private val _onlinePlaylists = MutableStateFlow<List<OnlinePlaylistSuggestion>>(emptyList())

    private val _resolvingOnlineTrackUri = MutableStateFlow<String?>(null)
    val resolvingOnlineTrackUri: StateFlow<String?> = _resolvingOnlineTrackUri.asStateFlow()

    private val _selectedOnlinePlaylist = MutableStateFlow<OnlinePlaylistUi?>(null)
    val selectedOnlinePlaylist: StateFlow<OnlinePlaylistUi?> = _selectedOnlinePlaylist.asStateFlow()

    private val _rawSelectedPlaylistTracks = MutableStateFlow<List<TrackEntity>>(emptyList())

    private val _isLoadingPlaylistTracks = MutableStateFlow(false)
    val isLoadingPlaylistTracks: StateFlow<Boolean> = _isLoadingPlaylistTracks.asStateFlow()

    private val _isSearchingOnline = MutableStateFlow(false)
    val isSearchingOnline: StateFlow<Boolean> = _isSearchingOnline.asStateFlow()

    private val _onlineSearchFilter = MutableStateFlow(OnlineSearchFilterOption.ALL)
    val onlineSearchFilter: StateFlow<OnlineSearchFilterOption> = _onlineSearchFilter.asStateFlow()

    private val _selectedOnlinePlatformFilter = MutableStateFlow<OnlineSourceBrand?>(null)
    val selectedOnlinePlatformFilter: StateFlow<OnlineSourceBrand?> = _selectedOnlinePlatformFilter.asStateFlow()

    private val _onlineError = MutableStateFlow<String?>(null)
    val onlineError: StateFlow<String?> = _onlineError.asStateFlow()

    private val _lyricsStatus = MutableStateFlow<LyricsUiStatus>(LyricsUiStatus.Idle)
    val lyricsStatus: StateFlow<LyricsUiStatus> = _lyricsStatus.asStateFlow()

    private val _isAutoFetchingLyrics = MutableStateFlow(false)
    val isAutoFetchingLyrics: StateFlow<Boolean> = _isAutoFetchingLyrics.asStateFlow()

    private val _isAiSyncingLyrics = MutableStateFlow(false)
    val isAiSyncingLyrics: StateFlow<Boolean> = _isAiSyncingLyrics.asStateFlow()

    private val _isOptimizingPowerAi = MutableStateFlow(false)
    val isOptimizingPowerAi: StateFlow<Boolean> = _isOptimizingPowerAi.asStateFlow()

    private val autoFetchedTrackUris = mutableSetOf<String>()
    private var onlineSearchJob: Job? = null
    private var onlineSuggestJob: Job? = null
    private var preResolveQueueJob: Job? = null

    private val _snoozedThresholdMs = MutableStateFlow(0L)
    private val _showReminderDialog = MutableStateFlow(false)
    val showReminderDialog: StateFlow<Boolean> = _showReminderDialog.asStateFlow()

    private val _updateCheckStatus = MutableStateFlow<UpdateCheckStatus>(UpdateCheckStatus.Idle)
    val updateCheckStatus: StateFlow<UpdateCheckStatus> = _updateCheckStatus.asStateFlow()

    val preferences: StateFlow<UserAudioPreferences> = preferencesRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserAudioPreferences())

    val currentSortOption: StateFlow<LibrarySortOption> = preferences
        .map { LibrarySortOption.fromKey(it.librarySortOption) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibrarySortOption.QUALITY_DESC)

    val playbackState: StateFlow<PlayerUiState> = audioPlayerManager.state
        .map { it.toUi() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, PlaybackUiState().toUi())

    val equalizerState: StateFlow<EqUiState> = equalizerManager.state
        .map { it.toUi() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, EqualizerUiState().toUi())

    val googleAccountState: StateFlow<GoogleAccountUiState> = googleAuthManager.accountState
        .map { GoogleAccountUiState(it.isSignedIn, it.displayName, it.email) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, GoogleAccountUiState())

    val allTracks: StateFlow<List<TrackEntity>> = trackDao.observeAllTracksHiResFirst()
        .map { deduplicateTracks(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val hiResTracks: StateFlow<List<TrackEntity>> = trackDao.observeHiResTracks()
        .map { deduplicateTracks(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteTracks: StateFlow<List<TrackEntity>> = trackDao.observeFavoriteTracks()
        .map { list -> list.distinctBy { it.stableId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val likedOnlineTracks: StateFlow<List<TrackEntity>> = trackDao.observeLikedOnlineTracks()
        .map { list -> list.distinctBy { it.stableId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val last100PlayedTracks: StateFlow<List<TrackEntity>> = trackDao.observeLast100PlayedTracks()
        .map { list -> list.distinctBy { it.stableId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val longestPlayedTracks: StateFlow<List<TrackEntity>> = trackDao.observeLongestPlayedTracks()
        .map { list -> list.distinctBy { it.stableId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mostPlayedTracks: StateFlow<List<TrackEntity>> = trackDao.observeMostPlayedTracks()
        .map { list -> list.distinctBy { it.stableId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyAddedTracks: StateFlow<List<TrackEntity>> = trackDao.observeRecentlyAddedTracks()
        .map { deduplicateTracks(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val favoriteStableIds: StateFlow<Set<String>> = favoriteTracks
        .map { list -> list.mapTo(HashSet()) { it.stableId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val onlineTracks: StateFlow<List<TrackEntity>> = combine(_rawOnlineTracks, favoriteStableIds) { list, favIds ->
        list.map { it.withSyncedFavorite(favIds) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val onlinePlaylists: StateFlow<List<OnlinePlaylistUi>> = _onlinePlaylists
        .map { list -> list.map { it.toUi() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val selectedPlaylistTracks: StateFlow<List<TrackEntity>> = combine(_rawSelectedPlaylistTracks, favoriteStableIds) { list, favIds ->
        list.map { it.withSyncedFavorite(favIds) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _downloadingTrackProgress = MutableStateFlow<Map<String, Int>>(emptyMap())
    val downloadingTrackProgress: StateFlow<Map<String, Int>> = _downloadingTrackProgress.asStateFlow()

    private val _completedDownloadedStableIds = MutableStateFlow<Set<String>>(emptySet())

    private val knownOnlineTracks: StateFlow<List<TrackEntity>> = combine(
        onlineTracks,
        selectedPlaylistTracks,
        last100PlayedTracks,
        likedOnlineTracks
    ) { searchList, playlistList, historyList, likedList ->
        (searchList + playlistList + historyList + likedList)
            .filter { it.isOnlineStream }
            .distinctBy { it.stableId }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloadedTrackIds: StateFlow<Set<String>> = combine(
        _completedDownloadedStableIds,
        allTracks,
        knownOnlineTracks
    ) { manualIds, localTracks, onlinePool ->
        val enbeesLocal = localTracks.filter {
            it.folderName.equals(OnlineTrackDownloader.ENBEES_MUSIC_FOLDER, ignoreCase = true)
        }
        if (enbeesLocal.isEmpty()) {
            manualIds
        } else {
            val localKeys = enbeesLocal.mapTo(HashSet()) { buildDownloadMatchKey(it.title, it.artist) }
            val localTitleOnlyKeys = enbeesLocal
                .filter { cleanDownloadArtist(it.artist).isBlank() }
                .mapTo(HashSet()) { cleanDownloadTitle(it.title) }
            buildSet {
                addAll(manualIds)
                for (online in onlinePool) {
                    val key = buildDownloadMatchKey(online.title, online.artist)
                    val titleOnly = cleanDownloadTitle(online.title)
                    if (key in localKeys || (titleOnly.isNotBlank() && titleOnly in localTitleOnlyKeys)) {
                        add(online.stableId)
                    }
                }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val filteredOnlineTracks: StateFlow<List<TrackEntity>> = combine(
        onlineTracks,
        _onlineSearchFilter,
        _selectedOnlinePlatformFilter,
        downloadedTrackIds
    ) { tracks, filter, platform, downloaded ->
        OnlineStreamRepository.filterOnlineSearchResults(
            tracks = tracks,
            playlists = emptyList(),
            filter = filter.toRepoFilter(),
            selectedPlatform = platform?.toRepoPlatform(),
            downloadedIds = downloaded
        ).first
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredOnlinePlaylists: StateFlow<List<OnlinePlaylistUi>> = combine(
        _onlinePlaylists,
        _onlineSearchFilter,
        _selectedOnlinePlatformFilter,
        downloadedTrackIds
    ) { playlists, filter, platform, downloaded ->
        OnlineStreamRepository.filterOnlineSearchResults(
            tracks = emptyList(),
            playlists = playlists,
            filter = filter.toRepoFilter(),
            selectedPlatform = platform?.toRepoPlatform(),
            downloadedIds = downloaded
        ).second.map { it.toUi() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val availableOnlinePlatforms: StateFlow<List<OnlineSourceBrand>> = combine(
        onlineTracks,
        _onlinePlaylists
    ) { tracks, playlists ->
        (tracks.mapNotNull { OnlinePlatform.fromTrack(it)?.toBrand() } + playlists.map { it.platform.toBrand() })
            .distinct()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredTracks: StateFlow<List<TrackEntity>> = combine(
        allTracks,
        hiResTracks,
        _searchQuery,
        _selectedLibraryTab,
        preferences
    ) { all, hires, query, tab, prefs ->
        val base = if (tab == LibraryFilterTab.HIRES) hires else all
        val sortOption = LibrarySortOption.fromKey(prefs.librarySortOption)
        val sorted = sortTracks(base, sortOption)
        val q = query.trim().lowercase()
        if (q.isEmpty()) sorted else sorted.filter {
            it.title.lowercase().contains(q) ||
                it.artist.lowercase().contains(q) ||
                it.album.lowercase().contains(q) ||
                it.formatLabel.lowercase().contains(q) ||
                it.folderName.lowercase().contains(q)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val customPlaylists: StateFlow<List<PlaylistEntity>> = playlistDao.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val eqPresets: StateFlow<List<EqPresetEntity>> = equalizerDao.observePresets()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val todayKey: String
        get() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    val todayListenedMs: StateFlow<Long> = dailyListeningDao.observeDailyListening(todayKey)
        .map { it?.totalListenedMs ?: 0L }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    val totalAllTimePlayedMs: StateFlow<Long> = trackDao.observeTotalAllTimePlayedMs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    val recentDailyListening: StateFlow<List<DailyListeningEntity>> = dailyListeningDao.observeRecentDays()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val currentLyrics: StateFlow<LyricsEntity?> = playbackState
        .map { it.currentTrack?.uriString }
        .flatMapLatest { uri ->
            if (uri == null) flowOf(null) else lyricsRepository.observeLyrics(uri)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    init {
        viewModelScope.launch {
            preferences.map { it.powerDataSaverEnabled }.distinctUntilChanged().collect { enabled ->
                PowerDataSaverConfig.isPowerDataSaverEnabled = enabled
            }
        }
        audioPlayerManager.connect()
        observeListeningReminder()
        observeAutoFetchLyrics()
        observeSmartShuffleLookahead()
        observeSmartShuffleTransitionBanners()
    }

    // Playback Transport & Equalizer Bridges
    fun togglePlayPause() = audioPlayerManager.togglePlayPause()
    fun pausePlayback() = audioPlayerManager.pausePlayback()
    fun skipNext() = audioPlayerManager.skipNext()
    fun skipPrevious() = audioPlayerManager.skipPrevious()
    fun seekTo(positionMs: Long) = audioPlayerManager.seekTo(positionMs)
    fun toggleShuffle() = audioPlayerManager.toggleShuffle()
    fun cycleRepeatMode() = audioPlayerManager.cycleRepeatMode()
    fun setSleepTimerMinutes(minutes: Int?) = audioPlayerManager.setSleepTimerMinutes(minutes)
    fun clearPlaybackError() = audioPlayerManager.clearError()

    fun setEqEnabled(enabled: Boolean) = equalizerManager.setEqEnabled(enabled)
    fun setBitPerfectMode(enabled: Boolean) = equalizerManager.setBitPerfectMode(enabled)
    fun updateEqBandGain(index: Int, gainDb: Float) = equalizerManager.updateBandGain(index, gainDb)
    fun setBassBoost(strength: Int) = equalizerManager.setBassBoost(strength)
    fun setVirtualizer(strength: Int) = equalizerManager.setVirtualizer(strength)
    fun setPreAmp(db: Float) = equalizerManager.setPreAmp(db)
    fun applyEqPreset(preset: EqPresetEntity) = equalizerManager.applyPreset(preset)
    fun saveCustomEqPreset(name: String) = equalizerManager.saveCurrentAsPreset(name)
    fun deleteCustomEqPreset(id: Long) = equalizerManager.deleteCustomPreset(id)

    fun peekTrackArtwork(uriString: String?): ByteArray? = AlbumArtResolver.peekMemory(uriString)

    suspend fun loadTrackArtwork(context: Context, track: TrackEntity): ByteArray? =
        AlbumArtResolver.getArtworkBytes(context, track)

    fun suggestLyricsSearchQuery(track: TrackEntity): String {
        val pair = OnlineStreamRepository.buildCleanSearchCandidates(track.title, track.artist).firstOrNull()
        return if (pair != null) {
            listOf(pair.first, pair.second).filter { it.isNotBlank() }.joinToString(" ").trim()
        } else {
            OnlineStreamRepository.cleanRawTrackTitle(track.title)
        }
    }

    private data class SmartShuffleLookaheadTrigger(
        val track: TrackEntity?,
        val currentIndex: Int,
        val queueSize: Int,
        val repeatMode: PlaybackRepeatMode,
        val enabled: Boolean
    )

    private fun resetSmartShuffleSession() {
        autoPlaySimilarJob?.cancel()
        smartShuffleLookaheadJob?.cancel()
        pendingSmartShuffleForTrackId = null
        smartShuffleAnchorTrack = null
        smartShufflePlaylistSeeds = emptyList()
        smartShuffleSessionExcludedIds.clear()
        smartShuffleTrackLabels.clear()
        onlineStreamRepository.smartShuffleAiService.resetSession()
    }

    private fun setSmartShuffleSeedAnchor(track: TrackEntity, queue: List<TrackEntity>) {
        smartShuffleAnchorTrack = track
        smartShufflePlaylistSeeds = if (queue.size > 1) {
            queue.filter { it.stableId != track.stableId }.take(8)
        } else {
            emptyList()
        }
    }

    private fun observeSmartShuffleLookahead() {
        viewModelScope.launch {
            combine(
                playbackState.map {
                    SmartShuffleLookaheadTrigger(
                        track = it.currentTrack,
                        currentIndex = it.currentIndex,
                        queueSize = it.queue.size,
                        repeatMode = it.repeatMode,
                        enabled = false
                    )
                }.distinctUntilChangedBy {
                    listOf(it.track?.stableId, it.currentIndex, it.queueSize, it.repeatMode)
                },
                preferences.map { it.smartShuffleEnabled }.distinctUntilChanged()
            ) { trigger, enabled ->
                trigger.copy(enabled = enabled)
            }.collectLatest { trigger ->
                val seedTrack = trigger.track ?: return@collectLatest
                if (!trigger.enabled || trigger.repeatMode != PlaybackRepeatMode.OFF) {
                    return@collectLatest
                }
                val desiredLookahead = if (preferences.value.powerDataSaverEnabled) 1 else 2
                val remainingAhead = trigger.queueSize - 1 - trigger.currentIndex
                if (trigger.currentIndex < 0 || remainingAhead >= desiredLookahead) {
                    return@collectLatest
                }
                delay(150L)
                if (smartShufflePlaylistSeeds.isNotEmpty() && preResolveQueueJob?.isActive == true) {
                    var waitedMs = 0L
                    while (preResolveQueueJob?.isActive == true && waitedMs < 2400L) {
                        delay(250L)
                        waitedMs += 250L
                    }
                }
                val latestPlayback = playbackState.value
                val latestRemaining = latestPlayback.queue.size - 1 - latestPlayback.currentIndex
                val latestLookahead = if (preferences.value.powerDataSaverEnabled) 1 else 2
                if (!preferences.value.smartShuffleEnabled ||
                    latestPlayback.repeatMode != PlaybackRepeatMode.OFF ||
                    latestPlayback.currentTrack?.stableId != seedTrack.stableId ||
                    latestPlayback.currentIndex < 0 ||
                    latestRemaining >= latestLookahead
                ) {
                    return@collectLatest
                }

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
                        val targetLookahead = if (preferences.value.powerDataSaverEnabled) 1 else 2
                        if (!preferences.value.smartShuffleEnabled ||
                            currentNow.repeatMode != PlaybackRepeatMode.OFF ||
                            currentNow.currentTrack?.stableId != seedTrack.stableId ||
                            currentNow.currentIndex < 0 ||
                            currentRemaining >= targetLookahead
                        ) {
                            return@launch
                        }
                        smartShuffleSessionExcludedIds.add(nextTrack.stableId)
                        smartShuffleTrackLabels[nextTrack.stableId] = buildSmartShuffleDisplayLabel(
                            track = nextTrack,
                            detectedLanguage = nextInfo.detectedLanguage,
                            detectedGenre = nextInfo.detectedGenre
                        )
                        audioPlayerManager.appendSmartShuffleTrackIfMissing(nextTrack)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        Log.w(TAG, "Smart Shuffle lookahead skipped: ${t.message}")
                    }
                }
            }
        }
    }

    private fun observeSmartShuffleTransitionBanners() {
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

    private fun buildSmartShuffleDisplayLabel(
        track: TrackEntity,
        detectedLanguage: String,
        detectedGenre: String
    ): String {
        val meta = listOf(detectedLanguage, detectedGenre)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" • ")
        return if (meta.isNotBlank()) {
            "${track.title} • ${track.artist} ($meta)"
        } else {
            "${track.title} • ${track.artist}"
        }
    }

    private data class ResolvedSmartShuffleCandidate(
        val pickedTrack: TrackEntity?,
        val detectedLanguage: String = "",
        val detectedGenre: String = "",
        val aiErrorMessage: String? = null
    )

    private suspend fun resolveNextSmartShuffleCandidate(
        seedTrack: TrackEntity,
        anchorTrack: TrackEntity = seedTrack,
        playlistSeedTracks: List<TrackEntity> = emptyList()
    ): ResolvedSmartShuffleCandidate {
        val historyTracks = last100PlayedTracks.value
        val currentQueue = playbackState.value.queue
        val combinedRecent = (historyTracks + currentQueue).distinctBy { it.stableId }
        val extraExcluded = buildSet {
            addAll(smartShuffleSessionExcludedIds)
            add(seedTrack.stableId)
            add(anchorTrack.stableId)
            currentQueue.forEach { add(it.stableId) }
            historyTracks.forEach { add(it.stableId) }
        }

        val outcome = onlineStreamRepository.findNextSmartShuffleTrack(
            finishedTrack = seedTrack,
            recentlyPlayedTracks = combinedRecent,
            extraExcludedStableIds = extraExcluded,
            useCachedAiPool = true,
            anchorTrack = anchorTrack,
            playlistSeedTracks = playlistSeedTracks
        )
        val onlineSelection: SmartShuffleSelectionResult? = outcome.selection
        val picked = onlineSelection?.track ?: pickLocalSmartShuffleFallback(anchorTrack, extraExcluded)
        val readyTrack = picked?.withSyncedFavorite(favoriteStableIds.value)
        return ResolvedSmartShuffleCandidate(
            pickedTrack = readyTrack,
            detectedLanguage = onlineSelection?.detectedLanguage.orEmpty(),
            detectedGenre = onlineSelection?.detectedGenre.orEmpty(),
            aiErrorMessage = outcome.aiErrorMessage
        )
    }

    private suspend fun launchResolvedSmartShuffleTrack(nextInfo: ResolvedSmartShuffleCandidate): Boolean {
        val readyTrack = nextInfo.pickedTrack ?: return false
        smartShuffleSessionExcludedIds.add(readyTrack.stableId)
        val label = buildSmartShuffleDisplayLabel(
            track = readyTrack,
            detectedLanguage = nextInfo.detectedLanguage,
            detectedGenre = nextInfo.detectedGenre
        )
        smartShuffleTrackLabels[readyTrack.stableId] = label
        withContext(Dispatchers.Main) {
            startControllerQueue(readyTrack, listOf(readyTrack))
            _statusBanner.value = String.format(activeStrings().autoPlaySimilarHint, label)
        }
        return true
    }

    private fun handleQueueEnded(finishedTrack: TrackEntity) {
        if (!preferences.value.smartShuffleEnabled) return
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
                Log.w(TAG, "Smart shuffle selection skipped: ${t.message}")
            } finally {
                if (pendingSmartShuffleForTrackId == finishedTrack.stableId) {
                    pendingSmartShuffleForTrackId = null
                }
            }
        }
    }

    private fun advanceSmartShuffleAfterError(failedTrack: TrackEntity, fallbackErrorMessage: String?) {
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
                if (!launchResolvedSmartShuffleTrack(nextInfo)) {
                    withContext(Dispatchers.Main) {
                        audioPlayerManager.setSelfHealingStatus(
                            healing = false,
                            errorMessage = nextInfo.aiErrorMessage ?: fallbackErrorMessage ?: "Unable to recover stream."
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    audioPlayerManager.setSelfHealingStatus(
                        healing = false,
                        errorMessage = fallbackErrorMessage ?: t.localizedMessage ?: "Unable to recover stream."
                    )
                }
            }
        }
    }

    private fun pickLocalSmartShuffleFallback(
        finishedTrack: TrackEntity,
        recentIds: Set<String>
    ): TrackEntity? {
        val pool = allTracks.value.filter {
            it.stableId != finishedTrack.stableId &&
                it.uriString != finishedTrack.uriString &&
                !OnlineStreamRepository.isSameCoreSong(finishedTrack, it) &&
                it.stableId !in recentIds
        }
        val fallbackPool = pool.ifEmpty {
            allTracks.value.filter {
                it.stableId != finishedTrack.stableId &&
                    it.uriString != finishedTrack.uriString &&
                    !OnlineStreamRepository.isSameCoreSong(finishedTrack, it)
            }
        }
        if (fallbackPool.isEmpty()) return null

        val expectedLang = OnlineStreamRepository.detectTrackLanguageHint(finishedTrack)
        val sameLangPool = if (expectedLang != OnlineStreamRepository.TrackLanguage.UNKNOWN) {
            fallbackPool.filter {
                OnlineStreamRepository.detectTrackLanguageHint(it) == expectedLang
            }.ifEmpty {
                fallbackPool.filter {
                    val candLang = OnlineStreamRepository.detectTrackLanguageHint(it)
                    candLang == expectedLang || candLang == OnlineStreamRepository.TrackLanguage.UNKNOWN
                }
            }
        } else emptyList()

        val activePool = sameLangPool.ifEmpty { fallbackPool }
        val sameArtistOrAlbum = activePool.filter {
            (finishedTrack.artist.isNotBlank() && it.artist.equals(finishedTrack.artist, ignoreCase = true)) ||
                (finishedTrack.album.isNotBlank() && it.album.equals(finishedTrack.album, ignoreCase = true))
        }
        return (sameArtistOrAlbum.ifEmpty { activePool }).random()
    }

    private fun handleRequestStreamHealing(
        track: TrackEntity,
        resumePositionMs: Long,
        errorCode: Int,
        errorMessage: String?
    ): Boolean {
        val videoId = OnlineStreamRepository.extractVideoIdFromUrl(track.stableId) ?: track.stableId
        if (!onlineStreamRepository.selfHealingEngine.canAttemptAutoHeal(videoId, maxAttempts = 3)) {
            if (preferences.value.smartShuffleEnabled && playbackState.value.repeatMode == PlaybackRepeatMode.OFF) {
                advanceSmartShuffleAfterError(track, errorMessage)
                return true
            }
            return false
        }
        streamHealingJob?.cancel()
        streamHealingJob = viewModelScope.launch(Dispatchers.IO) {
            val strings = activeStrings()
            val healedResult = onlineStreamRepository.healFailedOnlineTrack(
                track = track,
                errorCode = errorCode,
                errorMessage = errorMessage
            )
            withContext(Dispatchers.Main) {
                healedResult.onSuccess { healed ->
                    val syncedFav = healed.withSyncedFavorite(favoriteStableIds.value)
                    audioPlayerManager.replaceHealedCurrentTrack(syncedFav, resumePositionMs)
                    _statusBanner.value = strings.selfHealingStreamHint
                }.onFailure { err ->
                    Log.w(TAG, "Auto-healing could not recover ${track.stableId}: ${err.message}")
                    if (preferences.value.smartShuffleEnabled && playbackState.value.repeatMode == PlaybackRepeatMode.OFF) {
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

    private fun observeAutoFetchLyrics() {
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

                if (powerSaverEnabled) {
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
                    val alreadyHasLyrics = lyricsRepository.hasSavedLyrics(track.uriString)
                    if (!alreadyHasLyrics) {
                        _isAutoFetchingLyrics.value = true
                    }
                    try {
                        coroutineScope {
                            val enrichmentDeferred = async {
                                withTimeoutOrNull(2200L) {
                                    onlineStreamRepository.enrichOnlineTrackMetadata(track)
                                }
                            }
                            val enrichment = enrichmentDeferred.await()
                            val workingTrack = if (enrichment != null) {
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
                                    preferredArtist = enrichment?.officialArtist,
                                    preferredTitle = enrichment?.officialTitle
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
                    if (lyricsRepository.hasSavedLyrics(track.uriString)) {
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

    private fun deduplicateTracks(tracks: List<TrackEntity>): List<TrackEntity> {
        if (tracks.size <= 1) return tracks

        fun qualityRank(t: TrackEntity): Long {
            var score = 0L
            if (t.isHiRes) score += 10_000_000L
            if (t.isLossless) score += 5_000_000L
            score += t.sampleRateHz.toLong()
            score += t.bitDepth.toLong() * 1_000L
            score += t.bitrateKbps.toLong()
            if (t.artist != "Artis Tidak Diketahui") score += 500L
            if (t.hasCustomTags) score += 300L
            if (t.isFavorite) score += 200L
            if (!t.isImportedSaf) score += 50L
            return score
        }

        val normalizedSpace = Regex("""\s+""")
        val seenPaths = mutableSetOf<String>()
        val uniqueTracks = mutableListOf<TrackEntity>()
        val buckets = mutableMapOf<Pair<String, String>, MutableList<Int>>()

        for (track in tracks) {
            val cleanPath = track.filePath.trim().lowercase()
            if (cleanPath.isNotEmpty() && !track.isImportedSaf) {
                if (!seenPaths.add(cleanPath)) continue
            }

            val normTitle = track.title.trim().lowercase().replace(normalizedSpace, " ")
            val normArtist = track.artist.trim().lowercase().replace(normalizedSpace, " ")
            val key = normTitle to normArtist

            val existingIndices = buckets[key]
            if (existingIndices == null) {
                val idx = uniqueTracks.size
                uniqueTracks.add(track)
                buckets[key] = mutableListOf(idx)
            } else {
                val matchIdx = existingIndices.firstOrNull { existingIdx ->
                    val existing = uniqueTracks[existingIdx]
                    track.durationMs == 0L ||
                        existing.durationMs == 0L ||
                        abs(track.durationMs - existing.durationMs) <= 5000L
                }
                if (matchIdx == null) {
                    val idx = uniqueTracks.size
                    uniqueTracks.add(track)
                    existingIndices.add(idx)
                } else {
                    val existing = uniqueTracks[matchIdx]
                    if (qualityRank(track) > qualityRank(existing)) {
                        uniqueTracks[matchIdx] = track.copy(
                            isFavorite = track.isFavorite || existing.isFavorite
                        )
                    } else if (track.isFavorite && !existing.isFavorite) {
                        uniqueTracks[matchIdx] = existing.copy(isFavorite = true)
                    }
                }
            }
        }
        return uniqueTracks
    }

    private fun sortTracks(tracks: List<TrackEntity>, option: LibrarySortOption): List<TrackEntity> {
        return when (option) {
            LibrarySortOption.QUALITY_DESC -> tracks.sortedWith(
                compareByDescending<TrackEntity> { it.isHiRes }
                    .thenByDescending { it.isLossless }
                    .thenByDescending { it.sampleRateHz }
                    .thenByDescending { it.bitDepth }
                    .thenByDescending { it.bitrateKbps }
                    .thenBy { it.title.lowercase() }
            )
            LibrarySortOption.TITLE_ASC -> tracks.sortedBy { it.title.lowercase() }
            LibrarySortOption.TITLE_DESC -> tracks.sortedByDescending { it.title.lowercase() }
            LibrarySortOption.ARTIST_ASC -> tracks.sortedWith(
                compareBy<TrackEntity> { it.artist.lowercase() }
                    .thenBy { it.album.lowercase() }
                    .thenBy { it.title.lowercase() }
            )
            LibrarySortOption.ALBUM_ASC -> tracks.sortedWith(
                compareBy<TrackEntity> { it.album.lowercase() }
                    .thenBy { it.title.lowercase() }
            )
            LibrarySortOption.RECENTLY_ADDED -> tracks.sortedWith(
                compareByDescending<TrackEntity> { it.dateAddedSec }
                    .thenBy { it.title.lowercase() }
            )
            LibrarySortOption.DURATION_DESC -> tracks.sortedWith(
                compareByDescending<TrackEntity> { it.durationMs }
                    .thenBy { it.title.lowercase() }
            )
            LibrarySortOption.MOST_PLAYED -> tracks.sortedWith(
                compareByDescending<TrackEntity> { it.playCount }
                    .thenByDescending { it.totalPlayedMs }
                    .thenBy { it.title.lowercase() }
            )
        }
    }

    private fun observeListeningReminder() {
        viewModelScope.launch {
            combine(playbackState, preferences, _snoozedThresholdMs) { pb, prefs, snoozedUntil ->
                val limitMin = prefs.reminderMinutes
                if (limitMin <= 0 || !pb.isPlaying) {
                    false
                } else {
                    val thresholdMs = limitMin * 60_000L
                    pb.sessionListenedMs >= thresholdMs && pb.sessionListenedMs >= snoozedUntil
                }
            }.collect { shouldTrigger ->
                if (shouldTrigger) {
                    _showReminderDialog.value = true
                }
            }
        }
    }

    fun onPermissionStatusChanged(granted: Boolean) {
        _hasAudioPermission.value = granted
        if (granted) {
            if (!observerStarted) {
                observerStarted = true
                scanner.startAutoSyncObserver(viewModelScope) { count ->
                    _statusBanner.value = if (isIndonesianLocale()) {
                        "Sinkronisasi otomatis: $count lagu terdeteksi"
                    } else {
                        "Auto-sync: $count tracks detected"
                    }
                }
            }
            syncLibrary()
        }
    }

    fun syncLibrary() {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            val count = scanner.syncMediaStoreLibrary()
            _isSyncing.value = false
            val isId = isIndonesianLocale()
            _statusBanner.value = if (count > 0) {
                if (isId) "Pustaka tersinkronisasi: $count file audio" else "Library synced: $count audio files"
            } else {
                if (isId) "Belum ada file di MediaStore. Gunakan Impor untuk memilih FLAC/WAV."
                else "No local audio found yet. Tap Import to add FLAC/WAV files."
            }
        }
    }

    fun importAudioFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isSyncing.value = true
            val importedCount = scanner.importSafAudioUris(uris)
            _isSyncing.value = false
            if (importedCount > 0) {
                _statusBanner.value = if (isIndonesianLocale()) {
                    "$importedCount file audio Hi-Res/lokal ditambahkan"
                } else {
                    "$importedCount Hi-Res/local audio files added"
                }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectLibraryTab(tab: LibraryFilterTab) {
        _selectedLibraryTab.value = tab
    }

    fun setOnlineMode(enabled: Boolean) {
        _isOnlineMode.value = enabled
        if (enabled && _rawOnlineTracks.value.isEmpty() && !_isSearchingOnline.value && !preferences.value.powerDataSaverEnabled) {
            searchOnlineMusic(_onlineQuery.value)
        }
    }

    fun setOnlineSearchFilter(filter: OnlineSearchFilterOption) {
        _onlineSearchFilter.value = filter
    }

    fun toggleOnlinePlatformFilter(platform: OnlineSourceBrand?) {
        _selectedOnlinePlatformFilter.value = if (_selectedOnlinePlatformFilter.value == platform) {
            null
        } else {
            platform
        }
    }

    fun clearOnlineFilters() {
        _onlineSearchFilter.value = OnlineSearchFilterOption.ALL
        _selectedOnlinePlatformFilter.value = null
    }

    fun updateOnlineQuery(query: String) {
        _onlineQuery.value = query
        onlineSuggestJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _onlineSearchSuggestions.value = emptyList()
            return
        }
        onlineSuggestJob = viewModelScope.launch {
            delay(200L)
            val suggestions = runCatching {
                onlineStreamRepository.suggestOnlineQueries(trimmed)
            }.getOrDefault(emptyList())
            if (_onlineQuery.value.trim().equals(trimmed, ignoreCase = true)) {
                _onlineSearchSuggestions.value = suggestions
            }
        }
    }

    fun selectOnlineSuggestion(suggestion: String) {
        onlineSuggestJob?.cancel()
        _onlineSearchSuggestions.value = emptyList()
        _onlineQuery.value = suggestion
        searchOnlineMusic(suggestion)
    }

    fun clearOnlineSuggestions() {
        onlineSuggestJob?.cancel()
        _onlineSearchSuggestions.value = emptyList()
    }

    fun searchOnlineMusic(queryOverride: String? = null) {
        val query = (queryOverride ?: _onlineQuery.value).trim()
        onlineSuggestJob?.cancel()
        _onlineSearchSuggestions.value = emptyList()
        onlineSearchJob?.cancel()
        onlineSearchJob = viewModelScope.launch {
            _isSearchingOnline.value = true
            _onlineError.value = null
            try {
                val res = onlineStreamRepository.searchUnified(query)
                res.onSuccess { bundle ->
                    _rawOnlineTracks.value = bundle.tracks
                    _onlinePlaylists.value = bundle.playlists
                    if (bundle.tracks.isEmpty() && bundle.playlists.isEmpty()) {
                        _onlineError.value = if (isIndonesianLocale()) {
                            "Tidak ada lagu yang cocok untuk \"$query\". Coba kata kunci lain."
                        } else {
                            "No matching tracks found for \"$query\". Try another keyword."
                        }
                    }
                }.onFailure { err ->
                    _onlineError.value = err.localizedMessage ?: "Failed to load online music. Check your connection."
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _onlineError.value = t.localizedMessage ?: "Network error while searching online music."
            } finally {
                _isSearchingOnline.value = false
            }
        }
    }

    fun playAnyTrack(
        track: TrackEntity,
        queue: List<TrackEntity> = filteredTracks.value,
        onReadyToPlay: () -> Unit = {}
    ) {
        if (track.isOnlineStream) {
            playOnlineTrack(track, queue, onReadyToPlay)
        } else {
            playTrack(track, queue)
            onReadyToPlay()
        }
    }

    fun playOnlineTrack(
        track: TrackEntity,
        queue: List<TrackEntity> = onlineTracks.value,
        onReadyToPlay: () -> Unit = {}
    ) {
        if (_resolvingOnlineTrackUri.value != null) return
        resetSmartShuffleSession()
        setSmartShuffleSeedAnchor(track, queue)
        viewModelScope.launch(Dispatchers.Main) {
            if (track.isOnlineStream) {
                _resolvingOnlineTrackUri.value = track.uriString
            }
            try {
                val result = withContext(Dispatchers.IO) {
                    try {
                        onlineStreamRepository.resolvePlayableQueue(track, queue)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        Log.e(TAG, "Online queue extraction failed: ${t.message}", t)
                        Result.failure(t)
                    }
                }

                withContext(Dispatchers.Main) {
                    result.onSuccess { (resolvedTrack, resolvedQueue) ->
                        try {
                            val favIds = favoriteStableIds.value
                            val syncedTrack = resolvedTrack.withSyncedFavorite(favIds)
                            val syncedQueue = resolvedQueue.map { it.withSyncedFavorite(favIds) }
                            startControllerQueue(syncedTrack, syncedQueue)
                            onReadyToPlay()
                            preResolveQueueJob?.cancel()
                            if (!preferences.value.powerDataSaverEnabled) {
                                preResolveQueueJob = viewModelScope.launch(Dispatchers.IO) {
                                    try {
                                        onlineStreamRepository.preResolveUpcomingTracks(
                                            selectedTrack = track,
                                            queue = queue
                                        ) { nextResolved ->
                                            withContext(Dispatchers.Main) {
                                                audioPlayerManager.appendResolvedTrackIfMissing(
                                                    nextResolved.withSyncedFavorite(favoriteStableIds.value)
                                                )
                                            }
                                        }
                                    } catch (e: Throwable) {
                                        Log.w(TAG, "Pre-resolve upcoming failed: ${e.message}")
                                    }
                                }
                            }
                        } catch (t: Throwable) {
                            Log.e(TAG, "ExoPlayer failed to start: ${t.message}", t)
                            showErrorWithToast("Unable to start audio player: ${t.localizedMessage ?: "Player error"}")
                        }
                    }.onFailure { err ->
                        Log.w(TAG, "Online stream unavailable: ${err.message}")
                        showErrorWithToast(
                            err.localizedMessage ?: "Unable to play this online track. Please try another result."
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.e(TAG, "Unexpected error in playOnlineTrack: ${t.message}", t)
                showErrorWithToast(t.localizedMessage ?: "Network issue while loading stream.")
            } finally {
                _resolvingOnlineTrackUri.value = null
            }
        }
    }

    fun openOnlinePlaylist(playlist: OnlinePlaylistUi) {
        _selectedOnlinePlaylist.value = playlist
        _rawSelectedPlaylistTracks.value = playlist.preloadedTracks
        if (playlist.preloadedTracks.isNotEmpty()) {
            _isLoadingPlaylistTracks.value = false
            return
        }
        viewModelScope.launch {
            _isLoadingPlaylistTracks.value = true
            val res = onlineStreamRepository.loadPlaylistTracks(playlist.toRepoSuggestion())
            _isLoadingPlaylistTracks.value = false
            res.onSuccess { tracks ->
                _rawSelectedPlaylistTracks.value = tracks
            }.onFailure {
                _rawSelectedPlaylistTracks.value = emptyList()
            }
        }
    }

    fun closeOnlinePlaylist() {
        _selectedOnlinePlaylist.value = null
        _rawSelectedPlaylistTracks.value = emptyList()
        _isLoadingPlaylistTracks.value = false
    }

    fun saveOnlinePlaylistToLibrary(
        playlist: OnlinePlaylistUi,
        loadedTracks: List<TrackEntity> = emptyList()
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val suggestion = playlist.toRepoSuggestion()
            val sourceTracks = when {
                loadedTracks.isNotEmpty() -> loadedTracks
                playlist.preloadedTracks.isNotEmpty() -> playlist.preloadedTracks
                else -> onlineStreamRepository.loadPlaylistTracks(suggestion).getOrDefault(emptyList())
            }
            val newPlaylistId = playlistDao.insertPlaylist(
                PlaylistEntity(
                    name = playlist.title,
                    description = "${playlist.platform.displayName} • ${playlist.creator}"
                )
            )
            if (sourceTracks.isNotEmpty()) {
                val refs = sourceTracks.mapIndexed { idx, track ->
                    val normalized = if (track.isOnlineStream) {
                        trackDao.upsertOnlineTrackPreservingStats(track)
                    } else {
                        track
                    }
                    PlaylistTrackCrossRef(
                        playlistId = newPlaylistId,
                        trackUri = normalized.stableId,
                        sortOrder = idx
                    )
                }
                playlistDao.addTracksToPlaylist(refs)
            }
            _statusBanner.value = String.format(activeStrings().playlistSavedFormat, playlist.title)
        }
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun downloadOnlineTrack(track: TrackEntity) {
        if (!track.isOnlineStream) return
        val key = track.stableId
        if (_downloadingTrackProgress.value.containsKey(key)) return

        _downloadingTrackProgress.update { it + (key to 0) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val result = trackDownloader.downloadTrackToDeviceMusic(track) { pct ->
                    _downloadingTrackProgress.update { it + (key to pct) }
                }
                val strings = activeStrings()
                result.onSuccess { downloaded ->
                    trackDao.upsertTrack(downloaded.localTrack)
                    _completedDownloadedStableIds.update { it + key }
                    withContext(Dispatchers.Main) {
                        _statusBanner.value = String.format(strings.downloadCompleteFormat, downloaded.localTrack.title)
                    }
                }.onFailure { err ->
                    Log.e(TAG, "Download failed for ${track.title}: ${err.message}", err)
                    val msg = err.localizedMessage ?: "Network error"
                    withContext(Dispatchers.Main) {
                        _statusBanner.value = String.format(strings.downloadFailedFormat, msg)
                    }
                }
            } finally {
                _downloadingTrackProgress.update { it - key }
            }
        }
    }

    private fun cleanDownloadTitle(rawTitle: String): String {
        return OnlineStreamRepository.cleanRawTrackTitle(rawTitle)
            .ifBlank { rawTitle }
            .lowercase()
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun cleanDownloadArtist(rawArtist: String): String {
        val cleaned = OnlineStreamRepository.cleanRawArtist(rawArtist).trim()
        return if (cleaned.equals("Artis Online", ignoreCase = true) ||
            cleaned.equals("Artis Tidak Diketahui", ignoreCase = true)
        ) {
            ""
        } else {
            cleaned.lowercase().replace(Regex("""\s+"""), " ").trim()
        }
    }

    private fun buildDownloadMatchKey(title: String, artist: String): String {
        return "${cleanDownloadArtist(artist)}|${cleanDownloadTitle(title)}"
    }

    fun playTrack(track: TrackEntity, queue: List<TrackEntity> = filteredTracks.value) {
        resetSmartShuffleSession()
        setSmartShuffleSeedAnchor(track, queue)
        startControllerQueue(track, queue)
    }

    private fun startControllerQueue(track: TrackEntity, queue: List<TrackEntity>) {
        try {
            val list = if (queue.any { it.stableId == track.stableId || it.uriString == track.uriString }) {
                queue
            } else {
                listOf(track)
            }
            val idx = list.indexOfFirst { it.stableId == track.stableId || it.uriString == track.uriString }
                .coerceAtLeast(0)
            _lyricsStatus.value = LyricsUiStatus.Idle
            audioPlayerManager.playQueue(list, idx)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start playTrack: ${t.message}", t)
            showErrorWithToast("Unable to play audio: ${t.localizedMessage ?: "Unsupported format"}")
        }
    }

    fun playSmartPlaylist(type: SmartPlaylistType) {
        val tracks = getTracksForSmartPlaylist(type)
        if (tracks.isNotEmpty()) {
            playAnyTrack(tracks.first(), tracks)
        } else {
            _statusBanner.value = if (isIndonesianLocale()) {
                "Daftar putar ${type.title} masih kosong"
            } else {
                "Playlist ${type.title} is empty"
            }
        }
    }

    fun playCustomPlaylist(playlistId: Long, onReady: () -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            val tracks = playlistDao.getTracksInPlaylist(playlistId)
            withContext(Dispatchers.Main) {
                if (tracks.isNotEmpty()) {
                    playAnyTrack(tracks.first(), tracks, onReady)
                } else {
                    _statusBanner.value = if (isIndonesianLocale()) "Daftar putar masih kosong" else "Playlist is empty"
                }
            }
        }
    }

    fun getTracksForSmartPlaylist(type: SmartPlaylistType): List<TrackEntity> {
        return when (type) {
            SmartPlaylistType.HISTORY_100 -> last100PlayedTracks.value
            SmartPlaylistType.LIKED_ONLINE -> likedOnlineTracks.value
            SmartPlaylistType.LONGEST_PLAYED -> longestPlayedTracks.value
            SmartPlaylistType.HIRES_MASTER -> hiResTracks.value
            SmartPlaylistType.FAVORITES -> favoriteTracks.value
            SmartPlaylistType.MOST_PLAYED -> mostPlayedTracks.value
            SmartPlaylistType.RECENTLY_ADDED -> recentlyAddedTracks.value
        }
    }

    fun observePlaylistTracks(playlistId: Long) =
        playlistDao.observeTracksInPlaylist(playlistId)

    fun observePlaylistTrackCount(playlistId: Long) =
        playlistDao.observePlaylistTrackCount(playlistId)

    fun createPlaylist(name: String, description: String = "") {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            playlistDao.insertPlaylist(
                PlaylistEntity(name = trimmed, description = description.trim())
            )
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            playlistDao.deletePlaylist(playlistId)
        }
    }

    fun addTrackToPlaylist(playlistId: Long, track: TrackEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val stable = if (track.isOnlineStream) {
                trackDao.upsertOnlineTrackPreservingStats(track).stableId
            } else {
                track.stableId
            }
            playlistDao.addTrackToPlaylist(
                PlaylistTrackCrossRef(playlistId = playlistId, trackUri = stable)
            )
            _statusBanner.value = if (isIndonesianLocale()) {
                "\"${track.title}\" ditambahkan ke daftar putar"
            } else {
                "Added \"${track.title}\" to playlist"
            }
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, trackUri: String) {
        viewModelScope.launch(Dispatchers.IO) {
            playlistDao.removeTrackFromPlaylist(playlistId, trackUri)
        }
    }

    fun toggleFavorite(track: TrackEntity) {
        val newFav = !track.isFavorite
        viewModelScope.launch(Dispatchers.IO) {
            val stable = if (track.isOnlineStream) {
                trackDao.upsertOnlineTrackPreservingStats(track).stableId
            } else {
                track.stableId
            }
            trackDao.setFavorite(stable, newFav)
            audioPlayerManager.updateTrackInQueue(track.copy(isFavorite = newFav, canonicalUri = stable))
        }
    }

    fun updateTrackMetadata(track: TrackEntity, newTitle: String, newArtist: String, newAlbum: String) {
        val cleanTitle = newTitle.trim().ifBlank { track.title }
        val cleanArtist = newArtist.trim().ifBlank { "Artis Tidak Diketahui" }
        val cleanAlbum = newAlbum.trim().ifBlank { "Koleksi Tunggal" }
        autoFetchedTrackUris.remove(track.uriString)
        viewModelScope.launch(Dispatchers.IO) {
            trackDao.updateTrackMetadata(track.stableId, cleanTitle, cleanArtist, cleanAlbum)
            audioPlayerManager.updateTrackInQueue(
                track.copy(
                    title = cleanTitle,
                    artist = cleanArtist,
                    album = cleanAlbum,
                    hasCustomTags = true
                )
            )
            _statusBanner.value = if (isIndonesianLocale()) "Info lagu diperbarui" else "Track info updated"
        }
    }

    private var lastRemovedTrack: TrackEntity? = null

    fun removeTrackFromList(track: TrackEntity) {
        lastRemovedTrack = track
        audioPlayerManager.removeTrackFromQueue(track.uriString)
        viewModelScope.launch(Dispatchers.IO) {
            playlistDao.removeTrackFromAllPlaylists(track.stableId)
            if (track.isImportedSaf) {
                trackDao.deleteTrackPermanently(track.stableId)
            } else {
                trackDao.setTrackRemoved(track.stableId, true)
            }
            _statusBanner.value = if (isIndonesianLocale()) {
                "${track.title} dihapus dari daftar"
            } else {
                "Removed ${track.title} from list"
            }
        }
    }

    fun undoLastRemovedTrack() {
        val track = lastRemovedTrack ?: return
        lastRemovedTrack = null
        viewModelScope.launch(Dispatchers.IO) {
            if (track.isImportedSaf) {
                trackDao.upsertTrack(track.copy(isRemovedByUser = false))
            } else {
                trackDao.setTrackRemoved(track.stableId, false)
            }
            _statusBanner.value = if (isIndonesianLocale()) {
                "${track.title} dipulihkan ke daftar"
            } else {
                "Restored ${track.title}"
            }
        }
    }

    fun fetchOnlineLyrics(track: TrackEntity) {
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

    fun searchOnlineLyrics(query: String) {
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

    fun applyLyricCandidate(trackUri: String, candidate: LrcLibTrackDto) {
        viewModelScope.launch {
            lyricsRepository.applyCandidate(trackUri, candidate)
            _lyricsStatus.value = LyricsUiStatus.Message("Lyrics applied & saved offline")
        }
    }

    fun saveManualLyrics(trackUri: String, rawText: String) {
        viewModelScope.launch {
            lyricsRepository.saveManualLyrics(trackUri, rawText)
            _lyricsStatus.value = LyricsUiStatus.Message("Lyrics saved locally")
        }
    }

    fun importLrcFile(trackUri: String, uri: Uri) {
        viewModelScope.launch {
            val ok = lyricsRepository.importLrcFile(trackUri, uri)
            _lyricsStatus.value = if (ok) {
                LyricsUiStatus.Message(".lrc file imported")
            } else {
                LyricsUiStatus.Message("Unable to read .lrc file")
            }
        }
    }

    fun dismissLyricsStatus() {
        _lyricsStatus.value = LyricsUiStatus.Idle
    }

    fun shiftLyricsTiming(track: TrackEntity, deltaMs: Long) {
        viewModelScope.launch {
            val updated = lyricsRepository.shiftSavedLyrics(track.uriString, deltaMs)
            val strings = activeStrings()
            _lyricsStatus.value = if (updated != null) {
                val sec = abs(deltaMs) / 1000.0
                val msg = if (deltaMs < 0L) {
                    String.format(strings.lyricsShiftedEarlierFormat, sec)
                } else {
                    String.format(strings.lyricsShiftedLaterFormat, sec)
                }
                LyricsUiStatus.Message(msg)
            } else {
                LyricsUiStatus.Message(strings.lyricsNone)
            }
        }
    }

    fun aiResyncLyrics(track: TrackEntity, hint: LyricsSyncHint = LyricsSyncHint.AUTO_CALIBRATE) {
        if (_isAiSyncingLyrics.value) return
        val activeLyrics = currentLyrics.value
        val synced = activeLyrics?.syncedLyrics.orEmpty()
        val plain = activeLyrics?.plainLyrics.orEmpty()
        if (synced.isBlank() && plain.isBlank()) return

        viewModelScope.launch {
            _isAiSyncingLyrics.value = true
            val strings = activeStrings()
            _lyricsStatus.value = LyricsUiStatus.Message(strings.aiSyncingLyricsHint)
            try {
                val posMs = playbackState.value.positionMs
                val durMs = playbackState.value.durationMs.takeIf { it > 0L } ?: track.durationMs
                val res = withContext(Dispatchers.IO) {
                    lyricsAiSyncService.resyncLyricsTiming(
                        track = track,
                        syncedLrc = synced,
                        plainLyrics = plain,
                        currentPositionMs = posMs,
                        trackDurationMs = durMs,
                        hint = hint,
                        appLanguageCode = preferences.value.appLanguageCode
                    )
                }
                res.onSuccess { newLrc ->
                    lyricsRepository.saveAiSyncedLyrics(
                        trackUri = track.uriString,
                        syncedLrc = newLrc,
                        sourceLabel = "AI Time-Sync"
                    )
                    _lyricsStatus.value = LyricsUiStatus.Message(strings.aiSyncCompleteMsg)
                }.onFailure { err ->
                    _lyricsStatus.value = LyricsUiStatus.Message(
                        err.localizedMessage ?: "AI lyrics sync failed"
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                _isAiSyncingLyrics.value = false
            }
        }
    }

    fun setReminderMinutes(minutes: Int) {
        viewModelScope.launch {
            preferencesRepository.setReminderMinutes(minutes)
            _snoozedThresholdMs.value = 0L
        }
    }

    fun snoozeReminderAndContinue() {
        val currentSession = playbackState.value.sessionListenedMs
        val step = (preferences.value.reminderMinutes.coerceAtLeast(15)) * 60_000L
        _snoozedThresholdMs.value = currentSession + step
        _showReminderDialog.value = false
    }

    fun pauseAndResetReminder() {
        audioPlayerManager.pausePlayback()
        audioPlayerManager.resetSessionTimer()
        _snoozedThresholdMs.value = 0L
        _showReminderDialog.value = false
    }

    fun resetSessionTimer() {
        audioPlayerManager.resetSessionTimer()
        _snoozedThresholdMs.value = 0L
    }

    fun setSelectedTheme(theme: AppThemeOption) {
        viewModelScope.launch { preferencesRepository.setSelectedTheme(theme) }
    }

    fun setPrioritizeHiResSort(prioritize: Boolean) {
        viewModelScope.launch { preferencesRepository.setPrioritizeHiResSort(prioritize) }
    }

    fun setLibrarySortOption(option: LibrarySortOption) {
        viewModelScope.launch { preferencesRepository.setLibrarySortOption(option.name) }
    }

    fun setAutoFetchLyrics(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoFetchLyrics(enabled) }
    }

    fun setPowerDataSaverEnabled(enabled: Boolean) {
        PowerDataSaverConfig.isPowerDataSaverEnabled = enabled
        viewModelScope.launch { preferencesRepository.setPowerDataSaverEnabled(enabled) }
    }

    fun optimizeBatteryAndDataWithAi(context: Context) {
        if (_isOptimizingPowerAi.value) return
        viewModelScope.launch {
            _isOptimizingPowerAi.value = true
            try {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                val isMetered = cm?.isActiveNetworkMetered ?: false
                val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                val batteryPct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                    ?.takeIf { it in 0..100 } ?: 75
                val isCharging = bm?.isCharging ?: false

                val prefs = preferences.value
                val snapshot = PowerDataUsageSnapshot(
                    isPowerDataSaverCurrentlyOn = prefs.powerDataSaverEnabled,
                    autoFetchLyricsEnabled = prefs.autoFetchLyrics,
                    autoCheckUpdatesEnabled = prefs.autoCheckUpdates,
                    smartShuffleEnabled = prefs.smartShuffleEnabled,
                    isCurrentlyOnlineMode = isOnlineMode.value,
                    isMeteredNetwork = isMetered,
                    batteryLevelPercent = batteryPct,
                    isCharging = isCharging,
                    cachedTracksCount = allTracks.value.size,
                    appLanguageCode = prefs.appLanguageCode
                )
                val strings = stringsFor(AppLanguage.fromCode(prefs.appLanguageCode))
                val res = withContext(Dispatchers.IO) {
                    powerDataOptimizerAiService.optimizePowerAndData(snapshot)
                }
                res.onSuccess { opt ->
                    PowerDataSaverConfig.isPowerDataSaverEnabled = opt.recommendedPowerDataSaver
                    val fullSummary = buildString {
                        append(opt.summary)
                        if (opt.tips.isNotEmpty()) {
                            append("\n• ")
                            append(opt.tips.joinToString("\n• "))
                        }
                    }
                    preferencesRepository.setAiOptimizationResult(
                        powerSaver = opt.recommendedPowerDataSaver,
                        autoLyrics = opt.recommendedAutoLyrics,
                        autoUpdates = opt.recommendedAutoUpdateCheck,
                        summary = fullSummary
                    )
                    _statusBanner.value = strings.aiOptimizationDoneBanner
                }.onFailure { err ->
                    _statusBanner.value = err.localizedMessage ?: "AI optimization failed"
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                _isOptimizingPowerAi.value = false
            }
        }
    }

    fun toggleSmartShuffle() {
        val next = !preferences.value.smartShuffleEnabled
        if (next && smartShuffleAnchorTrack == null) {
            playbackState.value.currentTrack?.let { current ->
                setSmartShuffleSeedAnchor(current, playbackState.value.queue)
            }
        }
        viewModelScope.launch { preferencesRepository.setSmartShuffleEnabled(next) }
    }

    fun setAppLanguage(language: AppLanguage) {
        viewModelScope.launch {
            preferencesRepository.setAppLanguageCode(language.code)
        }
    }

    fun selectInitialLanguage(language: AppLanguage) {
        viewModelScope.launch {
            preferencesRepository.setInitialLanguageSelected(language.code)
        }
    }

    fun setUpdateChannel(channel: String) {
        viewModelScope.launch {
            preferencesRepository.setUpdateChannel(channel)
            _updateCheckStatus.value = UpdateCheckStatus.Idle
        }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setAutoCheckUpdates(enabled)
        }
    }

    fun checkForUpdates() {
        if (_updateCheckStatus.value is UpdateCheckStatus.Checking) return
        viewModelScope.launch {
            _updateCheckStatus.value = UpdateCheckStatus.Checking
            delay(850)
            val now = System.currentTimeMillis()
            preferencesRepository.setLastUpdateCheckMs(now)
            _updateCheckStatus.value = UpdateCheckStatus.UpToDate(now)
        }
    }

    fun attemptSilentGoogleSignIn(context: Context) {
        googleAuthManager.attemptAutoSignIn(context, viewModelScope)
    }

    fun signInWithGoogle(context: Context) {
        googleAuthManager.signInWithGoogle(
            context = context,
            scope = viewModelScope,
            onAuthSuccess = { state ->
                val who = state.email.ifBlank { state.displayName }
                _statusBanner.value = "${activeStrings().googleSignedInActive}: $who"
            },
            onAuthError = { msg ->
                _statusBanner.value = msg
            }
        )
    }

    fun signOutGoogle() {
        googleAuthManager.signOut(viewModelScope) {
            _statusBanner.value = if (isIndonesianLocale()) "Akun Google keluar" else "Signed out of Google"
        }
    }

    override fun onCleared() {
        googleAuthManager.release()
        audioPlayerManager.disconnect()
        equalizerManager.release()
        super.onCleared()
    }

    companion object {
        private const val TAG = "MusicViewModel"
    }
}

private fun RepeatModeOption.toUi(): PlaybackRepeatMode = when (this) {
    RepeatModeOption.OFF -> PlaybackRepeatMode.OFF
    RepeatModeOption.ALL -> PlaybackRepeatMode.ALL
    RepeatModeOption.ONE -> PlaybackRepeatMode.ONE
}

private fun PlaybackUiState.toUi(): PlayerUiState = PlayerUiState(
    currentTrack = currentTrack,
    queue = queue,
    currentIndex = currentIndex,
    isPlaying = isPlaying,
    isBuffering = isBuffering,
    isSelfHealing = isSelfHealing,
    positionMs = positionMs,
    durationMs = durationMs,
    shuffleEnabled = shuffleEnabled,
    repeatMode = repeatMode.toUi(),
    sessionListenedMs = sessionListenedMs,
    sleepTimerRemainingMs = sleepTimerRemainingMs,
    errorMessage = errorMessage
)

private fun EqualizerUiState.toUi(): EqUiState = EqUiState(
    isEnabled = isEnabled,
    bitPerfectMode = bitPerfectMode,
    isAttachedToSession = isAttachedToSession,
    minDb = minDb,
    maxDb = maxDb,
    bands = bands.map { EqBandState(it.index, it.centerFreqHz, it.label, it.gainDb) },
    bassBoostStrength = bassBoostStrength,
    virtualizerStrength = virtualizerStrength,
    preAmpDb = preAmpDb,
    activePresetName = activePresetName
)

private fun OnlinePlatform.toBrand(): OnlineSourceBrand = when (this) {
    OnlinePlatform.ARCHIVE -> OnlineSourceBrand.ARCHIVE
    OnlinePlatform.CCMIXTER -> OnlineSourceBrand.CCMIXTER
    OnlinePlatform.JIOSAAVN -> OnlineSourceBrand.JIOSAAVN
    OnlinePlatform.AUDIUS -> OnlineSourceBrand.AUDIUS
    OnlinePlatform.HEARTHIS -> OnlineSourceBrand.HEARTHIS
    OnlinePlatform.BANDCAMP -> OnlineSourceBrand.BANDCAMP
    OnlinePlatform.SOUNDCLOUD -> OnlineSourceBrand.SOUNDCLOUD
    OnlinePlatform.YOUTUBE -> OnlineSourceBrand.YOUTUBE
}

private fun OnlineSourceBrand.toRepoPlatform(): OnlinePlatform = when (this) {
    OnlineSourceBrand.ARCHIVE -> OnlinePlatform.ARCHIVE
    OnlineSourceBrand.CCMIXTER -> OnlinePlatform.CCMIXTER
    OnlineSourceBrand.JIOSAAVN -> OnlinePlatform.JIOSAAVN
    OnlineSourceBrand.AUDIUS -> OnlinePlatform.AUDIUS
    OnlineSourceBrand.HEARTHIS -> OnlinePlatform.HEARTHIS
    OnlineSourceBrand.BANDCAMP -> OnlinePlatform.BANDCAMP
    OnlineSourceBrand.SOUNDCLOUD -> OnlinePlatform.SOUNDCLOUD
    OnlineSourceBrand.YOUTUBE -> OnlinePlatform.YOUTUBE
}

private fun OnlineSearchFilterOption.toRepoFilter(): OnlineSearchFilter = when (this) {
    OnlineSearchFilterOption.ALL -> OnlineSearchFilter.ALL
    OnlineSearchFilterOption.TRACKS_ONLY -> OnlineSearchFilter.TRACKS_ONLY
    OnlineSearchFilterOption.PLAYLISTS_ONLY -> OnlineSearchFilter.PLAYLISTS_ONLY
    OnlineSearchFilterOption.HIRES_LOSSLESS -> OnlineSearchFilter.HIRES_LOSSLESS
    OnlineSearchFilterOption.DOWNLOADED -> OnlineSearchFilter.DOWNLOADED
}

private fun OnlinePlaylistSuggestion.toUi(): OnlinePlaylistUi = OnlinePlaylistUi(
    id = id,
    title = title,
    creator = creator,
    artworkUrl = artworkUrl,
    trackCount = trackCount,
    platform = platform.toBrand(),
    preloadedTracks = preloadedTracks
)

private fun OnlinePlaylistUi.toRepoSuggestion(): OnlinePlaylistSuggestion = OnlinePlaylistSuggestion(
    id = id,
    title = title,
    creator = creator,
    artworkUrl = artworkUrl,
    trackCount = trackCount,
    platform = platform.toRepoPlatform(),
    preloadedTracks = preloadedTracks
)
