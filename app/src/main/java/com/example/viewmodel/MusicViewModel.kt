package com.example.viewmodel

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.local.DailyListeningEntity
import com.example.data.local.EnbeesDatabase
import com.example.data.local.EqPresetEntity
import com.example.data.local.LyricsEntity
import com.example.data.local.MediaDeleteOutcome
import com.example.data.local.PlaylistEntity
import com.example.data.local.PlaylistTrackCrossRef
import com.example.data.local.PreferencesRepository
import com.example.data.local.PublicBackupManager
import com.example.data.local.TrackEntity
import com.example.data.local.UserAudioPreferences
import com.example.data.lyrics.LrcLibTrackDto
import com.example.data.lyrics.LocalLyricsCalibration
import com.example.data.lyrics.LrcLine
import com.example.data.lyrics.PcmVocalFrame
import com.example.data.lyrics.LyricsRepository
import com.example.data.lyrics.LyricsTranslatorService
import com.example.data.online.GoogleAccountState
import com.example.data.online.GoogleAuthManager
import com.example.data.online.OnlineTrackDownloader
import com.example.data.online.PowerDataOptimizerAiService
import com.example.data.online.PowerDataOptimizationResult
import com.example.data.online.PowerDataUsageSnapshot
import com.example.data.scanner.AlbumArtResolver
import com.example.data.scanner.MusicLibraryScanner
import com.example.player.AudioEngineBridge
import com.example.player.AudioOutputHelper
import com.example.player.AudioOutputState
import com.example.player.AudioPlayerManager
import com.example.player.EqualizerManager
import com.example.player.EqualizerUiState
import com.example.player.PlaybackUiState
import com.example.player.PowerDataSaverConfig
import com.example.repository.MetadataParser
import com.example.repository.OnlinePlatform
import com.example.repository.OnlineHomeSection
import com.example.repository.OnlinePlaylistSuggestion
import com.example.repository.OnlineStreamRepository
import com.example.ui.components.OnlineSourceBrand
import com.example.ui.i18n.AppLanguage
import com.example.ui.i18n.stringsFor
import com.example.ui.theme.AppThemeOption
import com.example.ui.theme.CustomWallpaperSlot
import com.example.ui.theme.CustomWallpaperStore
import com.example.widget.EnbeesWidgetUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

class MusicViewModel(application: Application) : AndroidViewModel(application) {

    val appVersionName: String = BuildConfig.VERSION_NAME
    private val _whatsNewBanner = MutableStateFlow<String?>(null)
    val whatsNewBanner: StateFlow<String?> = _whatsNewBanner
    fun dismissWhatsNewBanner() { _whatsNewBanner.value = null }
    private fun checkWhatsNewBanner() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val prefs = getApplication<Application>()
                    .getSharedPreferences("enbees_whats_new", android.content.Context.MODE_PRIVATE)
                val seen = prefs.getInt("seen_version", 0)
                if (seen == appVersionCode) return@runCatching
                prefs.edit().putInt("seen_version", appVersionCode).apply()
                if (seen == 0) return@runCatching
                // Banner body follows the chosen app language:
                // Indonesian file for id, English file otherwise.
                val lang = preferencesRepository.preferencesFlow.first().appLanguageCode
                val file = if (lang.equals("id", ignoreCase = true)) {
                    "whats-new.txt"
                } else {
                    "whats-new-en.txt"
                }
                val text = java.net.URL(
                    "https://raw.githubusercontent.com/nbsindunata/ENBEES-MUSIC/main/docs/$file"
                ).readText().trim()
                if (text.isNotBlank()) _whatsNewBanner.value = text
            }
        }
    }
    val appVersionCode: Int = BuildConfig.VERSION_CODE

    internal val db = EnbeesDatabase.getInstance(application)
    internal val trackDao = db.trackDao()
    internal val playlistDao = db.playlistDao()
    private val lyricsDao = db.lyricsDao()
    private val equalizerDao = db.equalizerDao()
    private val dailyListeningDao = db.dailyListeningDao()
    private val deletedSongDao = db.deletedSongDao()

    internal val preferencesRepository = PreferencesRepository(application)
    internal val publicBackupManager = PublicBackupManager(application)
    private val libraryRestoreMutex = Mutex()
    @Volatile
    private var hasCompletedInitialBackupRestore = false
    private val scanner = MusicLibraryScanner(application, trackDao, deletedSongDao)
    internal val lyricsRepository = LyricsRepository(application, lyricsDao)
    internal val onlineStreamRepository = OnlineStreamRepository.getInstance(application)
    private val trackDownloader = OnlineTrackDownloader(application, onlineStreamRepository)
    private val powerDataOptimizerAiService = PowerDataOptimizerAiService()
    internal val lyricsTranslatorService = LyricsTranslatorService()
    private val audioOutputHelper = AudioOutputHelper(application)
    private val googleAuthManager = GoogleAuthManager(application)

    private val playRequestToken = AtomicLong(0L)
    private var rapidSkipJob: Job? = null
    @Volatile
    private var activeOnlineSearchIsTrending: Boolean = false
    internal var lastQueueOfficialRadio: Boolean = false
    private var onlineHomeVisible: Boolean = true

    internal var autoPlaySimilarJob: Job? = null
    internal var smartShuffleLookaheadJob: Job? = null
    internal var smartShuffleInterleaveJob: Job? = null
    internal var streamHealingJob: Job? = null
    // Bumped whenever healing is cancelled or superseded. Healing work
    // is not always cooperatively cancellable (network resolves), so
    // the job result is applied only if its captured generation is
    // still current and its track is still the current track.
    internal val streamHealingGeneration = AtomicLong(0L)
    @Volatile
    internal var pendingSmartShuffleForTrackId: String? = null
    internal var smartShuffleAnchorTrack: TrackEntity? = null
    internal var smartShufflePlaylistSeeds: List<TrackEntity> = emptyList()
    internal var originalQueueBaseline: List<TrackEntity> = emptyList()
    @Volatile
    internal var activeCustomPlaylistId: Long? = null
    internal val smartShuffleSessionExcludedIds = Collections.synchronizedSet(HashSet<String>())
    internal val smartShuffleTrackLabels = ConcurrentHashMap<String, String>()
    internal val recentSessionPlayedTracks = Collections.synchronizedList(mutableListOf<TrackEntity>())
    internal val sessionBoostedArtists = Collections.synchronizedList(mutableListOf<String>())
    internal val sessionBoostedGenres = Collections.synchronizedList(mutableListOf<String>())
    internal val sessionRejectedArtists = Collections.synchronizedList(mutableListOf<String>())
    internal val sessionRejectedGenres = Collections.synchronizedList(mutableListOf<String>())
    internal val sessionRejectedIdentityKeys = Collections.synchronizedSet(HashSet<String>())
    @Volatile
    internal var lastPrefetchedForTrackId: String? = null
    internal val _shuffleMode = MutableStateFlow(PlaybackShuffleMode.SMART_SHUFFLE)

    internal val audioPlayerManager: AudioPlayerManager = AudioPlayerManager(
        context = application,
        trackDao = trackDao,
        dailyListeningDao = dailyListeningDao,
        scope = viewModelScope,
        isSameCoreSong = { a, b -> OnlineStreamRepository.isSameCoreSong(a, b) },
        onQueueEnded = { finishedTrack -> handleQueueEnded(finishedTrack) },
        isSmartShuffleEnabled = { _shuffleMode.value == PlaybackShuffleMode.SMART_SHUFFLE },
        onRequestStreamHealing = { track, resumePos, errCode, errMsg ->
            handleRequestStreamHealing(track, resumePos, errCode, errMsg)
        },
        onCancelStreamHealing = { cancelStreamHealing() },
        onStreamPlaybackSucceeded = { playedTrack ->
            resetHealingBudgetAfterSuccessfulPlayback(playedTrack)
        },
        onTrackReadyForPrefetch = { readyTrack ->
            handleTrackReadyForPrefetch(readyTrack)
        },
        onManualSkipNext = { skippedTrack, positionMs, isSmartRec ->
            handleManualSkipNext(skippedTrack, positionMs, isSmartRec)
        }
    )
    private val equalizerManager = EqualizerManager(equalizerDao, preferencesRepository, viewModelScope)

    private var observerStarted = false

    internal fun activeStrings() = stringsFor(AppLanguage.fromCode(preferences.value.appLanguageCode))

    internal fun isIndonesianLocale(): Boolean =
        AppLanguage.fromCode(preferences.value.appLanguageCode) == AppLanguage.INDONESIAN

    internal fun isDeviceOnline(): Boolean {
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun showErrorWithToast(message: String) {
        if (message.contains("Firebase", ignoreCase = true)) return
        _statusBanner.value = message
        Toast.makeText(getApplication(), message, Toast.LENGTH_SHORT).show()
    }

    internal fun TrackEntity.withSyncedFavorite(favIds: Set<String>): TrackEntity {
        val fav = stableId in favIds
        return if (isFavorite == fav) this else copy(isFavorite = fav)
    }

    private val initialAudioPermissionGranted: Boolean = run {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        ContextCompat.checkSelfPermission(application, perm) == PackageManager.PERMISSION_GRANTED
    }

    private val _hasAudioPermission = MutableStateFlow(initialAudioPermissionGranted)
    val hasAudioPermission: StateFlow<Boolean> = _hasAudioPermission.asStateFlow()

    private val _isLibraryLoaded = MutableStateFlow(AudioEngineBridge.cachedLibraryTracks.value.isNotEmpty())
    val isLibraryLoaded: StateFlow<Boolean> = _isLibraryLoaded.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    internal val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _pendingMediaDeletePermission = MutableStateFlow<PendingMediaDeleteRequest?>(null)
    val pendingMediaDeletePermission: StateFlow<PendingMediaDeleteRequest?> = _pendingMediaDeletePermission.asStateFlow()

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
    private val _rawOnlineHomeSections =
        MutableStateFlow<List<OnlineHomeSection>>(emptyList())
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

    internal val _lyricsStatus = MutableStateFlow<LyricsUiStatus>(LyricsUiStatus.Idle)
    val lyricsStatus: StateFlow<LyricsUiStatus> = _lyricsStatus.asStateFlow()

    internal val _isAutoFetchingLyrics = MutableStateFlow(false)
    val isAutoFetchingLyrics: StateFlow<Boolean> = _isAutoFetchingLyrics.asStateFlow()

    internal val _localLyricsCalibration = MutableStateFlow<LocalLyricsCalibration?>(null)
    val localLyricsCalibration: StateFlow<LocalLyricsCalibration?> =
        _localLyricsCalibration.asStateFlow()

    // Local lyric-sync session. Frames are feature scores only, never
    // stored audio. A seek clears the heard pattern but keeps a saved
    // calibration for the same track and lyric text.
    internal var localLyricsSyncSessionKey: String? = null
    internal var localLyricsSyncTrackUri: String? = null
    internal var localLyricsSyncLines: List<LrcLine> = emptyList()
    internal var localLyricsSyncDurationMs: Long = 0L
    internal val localLyricsVocalFrames = mutableListOf<PcmVocalFrame>()
    internal var localLyricsLastFramePositionMs: Long = -1L
    internal var localLyricsLastEstimateAtMs: Long = 0L
    internal var localLyricsListeningSinceMs: Long = 0L
    internal var localLyricsEstimateJob: Job? = null
    // One-shot lock: once an estimate has been applied for this
    // session it is never re-estimated, so the shift cannot walk
    // back and forth under the playing lyrics.
    internal var localLyricsLockApplied: Boolean = false

    internal val _translatedLyricsLines = MutableStateFlow<Map<Int, String>>(emptyMap())
    val translatedLyricsLines: StateFlow<Map<Int, String>> = _translatedLyricsLines.asStateFlow()

    internal val _isTranslatingLyrics = MutableStateFlow(false)
    val isTranslatingLyrics: StateFlow<Boolean> = _isTranslatingLyrics.asStateFlow()

    internal val _showTranslatedLyrics = MutableStateFlow(false)
    val showTranslatedLyrics: StateFlow<Boolean> = _showTranslatedLyrics.asStateFlow()

    internal var lastTranslatedKey: String? = null
    internal var translateLyricsJob: Job? = null

    val audioOutputState: StateFlow<AudioOutputState> = audioOutputHelper.state
    val usbBitPerfectState: StateFlow<com.example.player.usb.UsbBitPerfectState> =
        com.example.player.AudioEngineBridge.usbBitPerfectState
    val activeTrackAudioFormat: StateFlow<com.example.player.usb.ActiveTrackAudioFormat> =
        com.example.player.AudioEngineBridge.activeTrackAudioFormat

    private val _isOptimizingPowerAi = MutableStateFlow(false)
    val isOptimizingPowerAi: StateFlow<Boolean> = _isOptimizingPowerAi.asStateFlow()

    internal val autoFetchedTrackUris = mutableSetOf<String>()
    private var onlineSearchJob: Job? = null
    private var onlineSuggestJob: Job? = null
    internal var preResolveQueueJob: Job? = null
    private var resolveOnlineTrackJob: Job? = null
    internal var sameGenreQueueFillJob: Job? = null

    private val _snoozedThresholdMs = MutableStateFlow(0L)
    private val _showReminderDialog = MutableStateFlow(false)
    val showReminderDialog: StateFlow<Boolean> = _showReminderDialog.asStateFlow()

    internal val _updateCheckStatus = MutableStateFlow<UpdateCheckStatus>(UpdateCheckStatus.Idle)
    val updateCheckStatus: StateFlow<UpdateCheckStatus> = _updateCheckStatus.asStateFlow()

    internal val _activeRadioGenreLabel = MutableStateFlow("")
    val activeRadioGenreLabel: StateFlow<String> = _activeRadioGenreLabel.asStateFlow()
    internal val _radioFillDiagnostic = MutableStateFlow("")
    val radioFillDiagnostic: StateFlow<String> = _radioFillDiagnostic.asStateFlow()

    val preferences: StateFlow<UserAudioPreferences> = preferencesRepository.preferencesFlow
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            preferencesRepository.readCachedStartupPreferences().also {
                com.example.player.AudioEngineBridge.updateSelectedDriverKey(it.audioOutputDriver)
            }
        )

    val currentSortOption: StateFlow<LibrarySortOption> = preferences
        .map { LibrarySortOption.fromKey(it.librarySortOption) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibrarySortOption.QUALITY_DESC)

    val playbackState: StateFlow<PlayerUiState> = audioPlayerManager.state
        .map { it.toUi().copy(positionMs = 0L, sessionListenedMs = 0L) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, audioPlayerManager.state.value.toUi().copy(positionMs = 0L, sessionListenedMs = 0L))
    val playbackPosition: StateFlow<PlayerUiState> = audioPlayerManager.state
        .map { it.toUi() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, PlaybackUiState().toUi())

    val equalizerState: StateFlow<EqUiState> = equalizerManager.state
        .map { it.toUi() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, EqualizerUiState().toUi())

    val googleAccountState: StateFlow<GoogleAccountUiState> = googleAuthManager.accountState
        .map { GoogleAccountUiState(it.isSignedIn, it.displayName, it.email) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, GoogleAccountUiState())

    val allTracks: StateFlow<List<TrackEntity>> = trackDao.observeAllTracksHiResFirst()
        .map { raw ->
            val deduped = deduplicateTracks(raw)
            AudioEngineBridge.updateCachedLibraryTracks(deduped)
            _isLibraryLoaded.value = true
            deduped
        }
        .flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            AudioEngineBridge.cachedLibraryTracks.value
        )

    val hiResTracks: StateFlow<List<TrackEntity>> = trackDao.observeHiResTracks()
        .map { deduplicateTracks(it) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val hiddenLibraryFolders: StateFlow<Set<String>> = preferences
        .map { it.hiddenLibraryFolders }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    // Library lists exclude hidden folders; allTracks stays complete
    // for the folder manager, playlists, favorites and download checks.
    val visibleLibraryTracks: StateFlow<List<TrackEntity>> = combine(
        allTracks,
        hiddenLibraryFolders
    ) { tracks, hidden -> filterVisibleLibraryTracks(tracks, hidden) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val visibleHiResTracks: StateFlow<List<TrackEntity>> = combine(
        hiResTracks,
        hiddenLibraryFolders
    ) { tracks, hidden -> filterVisibleLibraryTracks(tracks, hidden) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val libraryFolders: StateFlow<List<LibraryFolderUi>> = combine(
        allTracks,
        hiddenLibraryFolders
    ) { tracks, hidden -> libraryFolderSummaries(tracks, hidden) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun toggleLibraryFolderVisibility(folderKey: String) {
        viewModelScope.launch {
            val current = preferences.value.hiddenLibraryFolders
            val next = if (folderKey in current) current - folderKey else current + folderKey
            preferencesRepository.setHiddenLibraryFolders(next)
        }
    }

    fun setWidgetBackgroundMode(mode: String) {
        viewModelScope.launch { preferencesRepository.setWidgetBackgroundMode(mode) }
    }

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
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    internal val favoriteStableIds: StateFlow<Set<String>> = favoriteTracks
        .map { list -> list.mapTo(HashSet()) { it.stableId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    // Only the dislike lists may remap the home bundle: combining
    // with the whole preferences object re-filtered and re-copied
    // every home track on any preference write (volume, taste,
    // wallpaper, calibration), handing Compose a brand-new list
    // and freezing the home (device, 2026-12-28).
    private val dislikedLists = preferences
        .map { it.dislikedTrackIdsCsv to it.dislikedIdentityKeysCsv }
        .distinctUntilChanged()

    val onlineTracks: StateFlow<List<TrackEntity>> = combine(
        _rawOnlineTracks,
        favoriteStableIds,
        dislikedLists
    ) { list, favIds, (dislikedCsv, dislikedKeysCsv) ->
        val dislikedIds = parsePipeSet(dislikedCsv)
        val dislikedKeys = parsePipeSet(dislikedKeysCsv)
        list.filterNot { isTrackDisliked(it, dislikedIds, dislikedKeys) }
            .map { it.withSyncedFavorite(favIds) }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val onlineHomeSections: StateFlow<List<OnlineHomeSection>> = combine(
        _rawOnlineHomeSections,
        favoriteStableIds,
        dislikedLists
    ) { sections, favIds, (dislikedCsv, dislikedKeysCsv) ->
        val dislikedIds = parsePipeSet(dislikedCsv)
        val dislikedKeys = parsePipeSet(dislikedKeysCsv)
        sections.map { section ->
            section.copy(
                tracks = section.tracks
                    .filterNot { isTrackDisliked(it, dislikedIds, dislikedKeys) }
                    .map { it.withSyncedFavorite(favIds) }
            )
        }.filter { it.tracks.isNotEmpty() }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val onlinePlaylists: StateFlow<List<OnlinePlaylistUi>> = _onlinePlaylists
        .map { list -> list.map { it.toUi() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val selectedPlaylistTracks: StateFlow<List<TrackEntity>> = combine(
        _rawSelectedPlaylistTracks,
        favoriteStableIds,
        dislikedLists
    ) { list, favIds, (dislikedCsv, dislikedKeysCsv) ->
        val dislikedIds = parsePipeSet(dislikedCsv)
        val dislikedKeys = parsePipeSet(dislikedKeysCsv)
        list.filterNot { isTrackDisliked(it, dislikedIds, dislikedKeys) }
            .map { it.withSyncedFavorite(favIds) }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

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
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val availableOnlinePlatforms: StateFlow<List<OnlineSourceBrand>> = combine(
        onlineTracks,
        _onlinePlaylists
    ) { tracks, playlists ->
        (tracks.mapNotNull { OnlinePlatform.fromTrack(it)?.toBrand() } + playlists.map { it.platform.toBrand() })
            .distinct()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredTracks: StateFlow<List<TrackEntity>> = combine(
        visibleLibraryTracks,
        visibleHiResTracks,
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
                it.genre.lowercase().contains(q) ||
                it.folderName.lowercase().contains(q)
        }
    }.flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            AudioEngineBridge.cachedLibraryTracks.value
        )

    val customPlaylists: StateFlow<List<PlaylistEntity>> = playlistDao.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * All custom-playlist tracks from ONE combined DAO query, grouped by
     * playlist id. Playlist cards read count/covers from this map instead
     * of each collecting its own Room query.
     */
    val playlistTracksById: StateFlow<Map<Long, List<TrackEntity>>> =
        playlistDao.observeAllPlaylistTracks()
            .map { rows -> rows.groupBy({ it.playlistId }, { it.track }) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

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
        .distinctUntilChanged()
        .flatMapLatest { uri ->
            if (uri == null) flowOf(null) else lyricsRepository.observeLyrics(uri)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private fun checkLiveAnnouncement() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val text = java.net.URL(
                    "https://raw.githubusercontent.com/nbsindunata/ENBEES-MUSIC/main/docs/announcement.txt"
                ).readText().trim()
                if (text.isBlank()) return@runCatching
                val prefs = getApplication<Application>()
                    .getSharedPreferences("enbees_announcement", android.content.Context.MODE_PRIVATE)
                if (prefs.getString("last", "") == text) return@runCatching
                prefs.edit().putString("last", text).apply()
                val ctx = getApplication<Application>()
                val manager = ctx.getSystemService(android.content.Context.NOTIFICATION_SERVICE)
                    as android.app.NotificationManager
                val channel = android.app.NotificationChannel(
                    "enbees_announcement", "Pengumuman Enbees",
                    android.app.NotificationManager.IMPORTANCE_DEFAULT
                )
                manager.createNotificationChannel(channel)
                val notification = android.app.Notification.Builder(ctx, "enbees_announcement")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("Pengumuman Enbees Music")
                    .setContentText(text)
                    .setStyle(android.app.Notification.BigTextStyle().bigText(text))
                    .setAutoCancel(true)
                    .build()
                manager.notify(77123, notification)
            }
        }
    }

    init {
        checkWhatsNewBanner()
        // Live radio-fill stage for the queue-sheet diagnostic line.
        viewModelScope.launch {
            onlineStreamRepository.radioFillDiagnosticFlow.collect { stage ->
                if (stage.isNotBlank()) _radioFillDiagnostic.value = stage
            }
        }
        viewModelScope.launch {
            val initialSmart = runCatching { preferencesRepository.preferencesFlow.first().smartShuffleEnabled }.getOrDefault(true)
            val initialMode = if (initialSmart) PlaybackShuffleMode.SMART_SHUFFLE else PlaybackShuffleMode.NORMAL
            _shuffleMode.value = initialMode
            audioPlayerManager.setShuffleModeOption(initialMode.toPlayerOption())
        }
        viewModelScope.launch {
            preferences.map { it.powerDataSaverEnabled }.distinctUntilChanged().collect { enabled ->
                PowerDataSaverConfig.isPowerDataSaverEnabled = enabled
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            publicBackupManager.syncDeletedSongsFromPublicBackup(db)
        }
        audioPlayerManager.connect()
        audioOutputHelper.refresh(if (isIndonesianLocale()) "Perangkat ini" else "This phone")
        viewModelScope.launch {
            playbackState
                .map { it.currentTrack?.uriString }
                .distinctUntilChanged()
                .collect {
                    translateLyricsJob?.cancel()
                    _isTranslatingLyrics.value = false
                    _showTranslatedLyrics.value = false
                    _translatedLyricsLines.value = emptyMap()
                    lastTranslatedKey = null
                    // Status lirik lagu sebelumnya jangan ikut ke lagu berikutnya.
                    if (_lyricsStatus.value is LyricsUiStatus.Message) {
                        _lyricsStatus.value = LyricsUiStatus.Idle
                    }
                }
        }
        observeListeningReminder()
        observeAutoFetchLyrics()
        observeLocalLyricsSync()
        observeSmartShuffleLookahead()
        observeSmartShuffleTransitionBanners()
        observeWidgetPublishing()
        observeWidgetPlayRequests()
        observeBufferingWatchdog()
    }

    private fun observeWidgetPublishing() {
        viewModelScope.launch(Dispatchers.Default) {
            var lastKey = ""
            combine(
                audioPlayerManager.state
                    .map { it.copy(positionMs = 0L, sessionListenedMs = 0L) }
                    .distinctUntilChanged(),
                preferences,
                favoriteTracks,
                last100PlayedTracks
            ) { playback, prefs, favorites, recent ->
                Triple(playback, prefs, favorites.ifEmpty { recent })
            }.collect { (playback, prefs, fallback) ->
                val nextIds = playback.queue
                    .drop((playback.currentIndex + 1).coerceAtLeast(0))
                    .take(12)
                    .joinToString(",") { it.stableId }
                val key = listOf(
                    playback.currentTrack?.stableId.orEmpty(),
                    playback.isPlaying.toString(),
                    playback.isBuffering.toString(),
                    nextIds,
                    fallback.take(12).joinToString(",") { it.stableId },
                    prefs.selectedThemeId,
                    prefs.widgetBackgroundMode,
                    prefs.customThemeWallpaperVersion.toString()
                ).joinToString("|")
                if (key == lastKey) return@collect
                lastKey = key
                EnbeesWidgetUpdater.publish(
                    context = getApplication(),
                    playback = playback.copy(
                        positionMs = audioPlayerManager.state.value.positionMs
                    ),
                    preferences = prefs,
                    fallbackTracks = fallback
                )
            }
        }
    }

    private fun observeWidgetPlayRequests() {
        viewModelScope.launch {
            var lastHandledCounter = 0L
            AudioEngineBridge.widgetPlayRequests.collect { (counter, stableId) ->
                if (counter == 0L || counter == lastHandledCounter || stableId.isBlank()) {
                    return@collect
                }
                // A tap from hours ago must not start music on next open.
                if (System.currentTimeMillis() -
                    AudioEngineBridge.widgetPlayRequestedAtMs > 30_000L
                ) {
                    return@collect
                }
                lastHandledCounter = counter
                val queueIndex = playbackState.value.queue
                    .indexOfFirst { it.stableId == stableId }
                if (queueIndex >= 0) {
                    seekToQueueIndex(queueIndex)
                    return@collect
                }
                // Favorite/recent fallback row: wait briefly for the
                // library to load on a cold start, then play in context.
                var attempts = 0
                while (attempts < 25) {
                    val pools = listOf(
                        favoriteTracks.value,
                        last100PlayedTracks.value,
                        allTracks.value
                    )
                    val pool = pools.firstOrNull { list ->
                        list.any { it.stableId == stableId }
                    }
                    val track = pool?.firstOrNull { it.stableId == stableId }
                    if (track != null && pool != null) {
                        // Window around the track, not the whole
                        // library: queue prep over thousands of tracks
                        // on the main thread ANR'd from a widget tap.
                        val at = pool.indexOfFirst { it.stableId == stableId }
                        val window = pool.subList(
                            (at - 24).coerceAtLeast(0),
                            (at + 25).coerceAtMost(pool.size)
                        )
                        playTrack(track, window)
                        return@collect
                    }
                    attempts++
                    delay(200L)
                }
            }
        }
    }

    // Playback Transport & Equalizer Bridges
    // Pause deliberately does NOT cancel stream healing: the healed
    // stream may still be swapped in, it just must not force playback
    // (AudioPlayerManager.replaceHealedCurrentTrack honours
    // playWhenReady). Changing track does cancel healing.
    fun togglePlayPause() = audioPlayerManager.togglePlayPause()
    fun pausePlayback() = audioPlayerManager.pausePlayback()
    fun skipNext() {
        cancelStreamHealing()
        rapidSkipJob?.cancel()
        audioPlayerManager.skipNext()
        val snap = playbackState.value
        val active = snap.currentTrack
        if (active != null &&
            (active.isOnlineStream || _shuffleMode.value == PlaybackShuffleMode.SMART_SHUFFLE)
        ) {
            rapidSkipJob = viewModelScope.launch {
                delay(180L)
                val latest = playbackState.value
                val current = latest.currentTrack ?: return@launch
                if (current.isOnlineStream ||
                    _shuffleMode.value == PlaybackShuffleMode.SMART_SHUFFLE
                ) {
                    val remaining = (latest.queue.size - 1 - latest.currentIndex).coerceAtLeast(0)
                    if (remaining < 12) {
                        ensureLongSameGenreQueueAhead(
                            anchor = smartShuffleAnchorTrack ?: current,
                            minAhead = 12,
                            targetTotalAhead = 20
                        )
                    }
                }
            }
        }
    }
    fun skipPrevious() {
        // AudioPlayerManager cancels healing only when Previous
        // actually changes track, not when it restarts the same one.
        audioPlayerManager.skipPrevious()
    }
    fun seekTo(positionMs: Long) = audioPlayerManager.seekTo(positionMs)
    fun seekToQueueIndex(index: Int) {
        // AudioPlayerManager cancels healing when the target entry is
        // a different track than the current one.
        audioPlayerManager.seekToQueueIndex(index)
    }
    fun toggleShuffle() = cycleShuffleMode()
    fun cycleRepeatMode() = audioPlayerManager.cycleRepeatMode()
    fun setSleepTimerMinutes(minutes: Int?) = audioPlayerManager.setSleepTimerMinutes(minutes)
    fun clearPlaybackError() = audioPlayerManager.clearError()

    fun setEqEnabled(enabled: Boolean) = equalizerManager.setEqEnabled(enabled)
    fun setBitPerfectMode(enabled: Boolean) = equalizerManager.setBitPerfectMode(enabled)
    fun updateEqBandGain(index: Int, gainDb: Float) = equalizerManager.updateBandGain(index, gainDb)
    fun setBassBoost(strength: Int) = equalizerManager.setBassBoost(strength)
    fun setVirtualizer(strength: Int) = equalizerManager.setVirtualizer(strength)
    fun setPreAmp(db: Float) = equalizerManager.setPreAmp(db)
    fun setCarAudioBoostEnabled(enabled: Boolean) = equalizerManager.setCarAudioBoostEnabled(enabled)
    fun toggleCarAudioBoost() = equalizerManager.setCarAudioBoostEnabled(!equalizerManager.state.value.carAudioBoostEnabled)
    fun setCrossfeedEnabled(enabled: Boolean) = equalizerManager.setCrossfeedEnabled(enabled)
    fun setCrossfeedStrength(strength: Float) = equalizerManager.setCrossfeedStrength(strength)
    fun setHeadphoneCorrectionEnabled(enabled: Boolean) =
        equalizerManager.setHeadphoneCorrectionEnabled(enabled)

    private val _autoEqResults =
        MutableStateFlow<List<com.example.player.AutoEqModel>>(emptyList())
    val autoEqResults: StateFlow<List<com.example.player.AutoEqModel>> =
        _autoEqResults.asStateFlow()

    private val _autoEqSearching = MutableStateFlow(false)
    val autoEqSearching: StateFlow<Boolean> = _autoEqSearching.asStateFlow()

    private var autoEqSearchJob: Job? = null

    /**
     * Clears AutoEq results and cancels a search still running, used when
     * the search text is edited or deleted so stale rows cannot linger or
     * arrive late under the new text.
     */
    fun clearAutoEqResults() {
        autoEqSearchJob?.cancel()
        autoEqSearchJob = null
        _autoEqResults.value = emptyList()
        _autoEqSearching.value = false
    }

    /** Searches the AutoEq model index (fetched once, then cached). */
    fun searchAutoEqModels(query: String) {
        autoEqSearchJob?.cancel()
        if (query.trim().length < 2) {
            _autoEqResults.value = emptyList()
            _autoEqSearching.value = false
            return
        }
        _autoEqSearching.value = true
        autoEqSearchJob = viewModelScope.launch(Dispatchers.IO) {
            val results = runCatching {
                com.example.player.AutoEqFetcher.search(
                    getApplication<Application>().cacheDir,
                    query
                )
            }.getOrDefault(emptyList())
            // The blocking search above cannot be interrupted, so a job
            // cancelled by editing/deleting the text (or a newer search)
            // must not publish its now-stale results when it returns.
            ensureActive()
            _autoEqResults.value = results
            _autoEqSearching.value = false
        }
    }

    /** Fetches the chosen model's correction and applies it to the DSP. */
    fun applyAutoEqModel(model: com.example.player.AutoEqModel) {
        _autoEqSearching.value = true
        viewModelScope.launch(Dispatchers.IO) {
            val gains = runCatching {
                com.example.player.AutoEqFetcher.fetchCorrectionGains(model)
            }.getOrNull()
            _autoEqSearching.value = false
            if (gains == null) {
                _statusBanner.value =
                    String.format(activeStrings().headphoneCorrectionFailedFormat, model.name)
            } else {
                equalizerManager.applyHeadphoneCorrection(model.name, gains, model.path)
                // Keep the result list on screen after choosing a model so
                // the card does not collapse and another model can be
                // picked without searching again. Editing or deleting the
                // search text is what clears it.
                _statusBanner.value = String.format(activeStrings().headphoneCorrectionActiveFormat, model.name)
            }
        }
    }

    // Auto-detected headphone/TWS and the AutoEq profile offered for it.
    // The user only chooses "pakai" or "tidak"; nothing is applied
    // without that choice, and a declined offer is remembered.
    private val _headphoneSuggestion =
        MutableStateFlow<com.example.player.AutoEqSuggestion?>(null)
    val headphoneSuggestion: StateFlow<com.example.player.AutoEqSuggestion?> =
        _headphoneSuggestion.asStateFlow()

    private val _detectedHeadphoneLabel = MutableStateFlow("")
    val detectedHeadphoneLabel: StateFlow<String> =
        _detectedHeadphoneLabel.asStateFlow()

    private var headphoneDetectJob: Job? = null

    private val headphoneDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshHeadphoneDetection()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshHeadphoneDetection()
        }
    }

    private var headphoneCallbackRegistered = false

    private fun registerHeadphoneDetection() {
        if (headphoneCallbackRegistered) return
        headphoneCallbackRegistered = true
        runCatching {
            (getApplication<Application>()
                .getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
                ?.registerAudioDeviceCallback(
                    headphoneDeviceCallback,
                    Handler(Looper.getMainLooper())
                )
        }
    }

    /**
     * Detects the connected headphone/TWS and looks up its AutoEq
     * profile: exact model when the database has it, nearest same-brand
     * profile otherwise. No offer is made when that profile is already
     * active, when a different profile is already active and this is
     * only a nearest guess, or when the user already declined it.
     */
    fun refreshHeadphoneDetection() {
        // Registered lazily here, not in init: the callback property is
        // declared below the init block and is not initialized yet then.
        registerHeadphoneDetection()
        headphoneDetectJob?.cancel()
        headphoneDetectJob = viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val detected = com.example.player.HeadphoneDetector.detect(app)
            if (detected == null) {
                _detectedHeadphoneLabel.value = ""
                _headphoneSuggestion.value = null
                return@launch
            }
            _detectedHeadphoneLabel.value = if (detected.hasUsableName) {
                "${detected.name} (${detected.kindLabel})"
            } else {
                "Headphone ${detected.kindLabel}"
            }
            if (!detected.hasUsableName) {
                _headphoneSuggestion.value = null
                return@launch
            }
            val suggestion = runCatching {
                com.example.player.AutoEqMatcher.suggestForDevice(
                    app.cacheDir,
                    detected.name,
                    detected.kindLabel
                )
            }.getOrNull()
            ensureActive()
            if (suggestion == null) {
                _headphoneSuggestion.value = null
                return@launch
            }
            val eq = equalizerManager.state.value
            val alreadyActive = eq.headphoneCorrectionEnabled &&
                eq.headphoneModel.equals(suggestion.model.name, ignoreCase = true)
            val otherProfileActive = eq.headphoneCorrectionEnabled &&
                eq.headphoneModel.isNotBlank() && !alreadyActive
            val dismissedFor = runCatching {
                preferencesRepository.preferencesFlow.first()
                    .headphoneSuggestionDismissedFor
            }.getOrDefault("")
            ensureActive()
            _headphoneSuggestion.value = when {
                alreadyActive -> null
                otherProfileActive && !suggestion.exactMatch -> null
                headphoneSuggestionKey(suggestion) in
                    dismissedFor.split('\n') -> null
                else -> suggestion
            }
        }
    }

    private fun headphoneSuggestionKey(
        suggestion: com.example.player.AutoEqSuggestion
    ): String = suggestion.deviceName.lowercase() + "|" + suggestion.model.path

    /** User chose "pakai" on the detected-device offer. */
    fun applyHeadphoneSuggestion() {
        val suggestion = _headphoneSuggestion.value ?: return
        _headphoneSuggestion.value = null
        applyAutoEqModel(suggestion.model)
    }

    /** User chose "tidak"; remember it so the offer does not nag. */
    fun dismissHeadphoneSuggestion() {
        val suggestion = _headphoneSuggestion.value ?: return
        _headphoneSuggestion.value = null
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val existing = preferencesRepository.preferencesFlow.first()
                    .headphoneSuggestionDismissedFor
                val key = headphoneSuggestionKey(suggestion)
                if (key !in existing.split('\n')) {
                    preferencesRepository.setHeadphoneSuggestionDismissedFor(
                        if (existing.isBlank()) key else existing + "\n" + key
                    )
                }
            }
        }
    }

    fun setSurroundMode(mode: com.example.player.SurroundMode) = equalizerManager.setSurroundMode(mode)
    fun setSpatialAudioMode(mode: com.example.player.SpatialAudioMode) = equalizerManager.setSpatialAudioMode(mode)
    fun applyEqPreset(preset: EqPresetEntity) = equalizerManager.applyPreset(preset)
    fun saveCustomEqPreset(name: String) = equalizerManager.saveCurrentAsPreset(name)
    fun deleteCustomEqPreset(id: Long) = equalizerManager.deleteCustomPreset(id)

    fun peekTrackArtwork(uriString: String?): ByteArray? = AlbumArtResolver.peekMemory(uriString)

    suspend fun loadTrackArtwork(context: Context, track: TrackEntity): ByteArray? =
        AlbumArtResolver.getArtworkBytes(context, track)

    fun suggestLyricsSearchQuery(track: TrackEntity): String =
        suggestLyricsSearchQueryImpl(track = track)

    fun acceptSmartRecommendation(track: TrackEntity) =
        acceptSmartRecommendationImpl(track = track)

    fun rejectSmartRecommendation(track: TrackEntity) =
        rejectSmartRecommendationImpl(track = track)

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

    internal suspend fun ensureBackupRestoredBeforeMutation() {
        if (hasCompletedInitialBackupRestore) return
        libraryRestoreMutex.withLock {
            if (hasCompletedInitialBackupRestore) return
            publicBackupManager.syncDeletedSongsFromPublicBackup(db)
            val prefs = preferencesRepository.preferencesFlow.first()
            if (!prefs.hasRestoredBackupOnInstall) {
                val restoredCount = publicBackupManager.restorePlaylistsFromPublicBackup(db)
                if (_hasAudioPermission.value || restoredCount == 0) {
                    preferencesRepository.setHasRestoredBackupOnInstall(true)
                }
            }
            hasCompletedInitialBackupRestore = true
        }
    }

    private suspend fun restoreBackupAndScanMediaStore(): Int = libraryRestoreMutex.withLock {
        publicBackupManager.syncDeletedSongsFromPublicBackup(db)
        val count = scanner.syncMediaStoreLibrary()
        val prefs = preferencesRepository.preferencesFlow.first()
        if (!prefs.hasRestoredBackupOnInstall) {
            publicBackupManager.restorePlaylistsFromPublicBackup(db)
            preferencesRepository.setHasRestoredBackupOnInstall(true)
        }
        hasCompletedInitialBackupRestore = true
        count
    }

    private fun schedulePublicBackupSync() {
        viewModelScope.launch(Dispatchers.IO) {
            ensureBackupRestoredBeforeMutation()
            publicBackupManager.exportCurrentDatabaseToPublicBackup(db)
        }
    }

    fun syncLibrary() {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            val count = restoreBackupAndScanMediaStore()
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
        if (enabled && _rawOnlineTracks.value.isEmpty() && !_isSearchingOnline.value && onlineSearchJob?.isActive != true) {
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

    fun searchOnlineMusic(queryOverride: String? = null, forceRefresh: Boolean = false) {
        val query = (queryOverride ?: _onlineQuery.value).trim()
        onlineSuggestJob?.cancel()
        _onlineSearchSuggestions.value = emptyList()
        onlineSearchJob?.cancel()
        activeOnlineSearchIsTrending = query.isBlank()
        onlineHomeVisible = query.isBlank()
        onlineSearchJob = viewModelScope.launch {
            _isSearchingOnline.value = true
            _onlineError.value = null
            var receivedAnyResult = false
            var prewarmLaunched = false
            try {
                if (query.isBlank()) {
                    val prefs = preferences.value
                    val dislikedIds = parsePipeSet(prefs.dislikedTrackIdsCsv)
                    val dislikedKeys = parsePipeSet(prefs.dislikedIdentityKeysCsv)
                    // Online Home staged: cache/YouTube first paint,
                    // other platforms merge in gradually. Spinner ends
                    // at first emission, not after every platform.
                    onlineStreamRepository.searchDiscoveryStreaming(
                        favoriteGenres = parseCsvList(prefs.favoriteGenresCsv),
                        favoriteArtists = parseCsvList(prefs.favoriteArtistsCsv),
                        dislikedIds = dislikedIds,
                        dislikedIdentityKeys = dislikedKeys,
                        forceRefresh = forceRefresh
                    ).collect { res ->
                        res.onSuccess { bundle ->
                            if (_onlineQuery.value.trim().isNotBlank()) return@onSuccess
                            if (bundle.tracks.isNotEmpty() || bundle.playlists.isNotEmpty()) {
                                val firstPaint = !receivedAnyResult
                                receivedAnyResult = true
                                // Freeze first-paint order: staged
                                // platform arrivals append below and
                                // refresh metadata in place, never
                                // reshuffle songs under the user's
                                // finger (misclick glitch).
                                if (firstPaint) {
                                    _rawOnlineTracks.value = bundle.tracks
                                    _rawOnlineHomeSections.value = bundle.homeSections
                                    _onlinePlaylists.value = bundle.playlists
                                } else {
                                    // Sections merge by title with the
                                    // same freeze rule as tracks:
                                    // existing order stays, metadata
                                    // refreshes in place, new songs
                                    // append inside their own section.
                                    val incomingSections =
                                        bundle.homeSections.associateBy { it.title }
                                    val existingTitles =
                                        _rawOnlineHomeSections.value.map { it.title }.toSet()
                                    _rawOnlineHomeSections.value =
                                        _rawOnlineHomeSections.value.map { section ->
                                            val incoming = incomingSections[section.title]
                                                ?: return@map section
                                            val incomingById =
                                                incoming.tracks.associateBy { it.stableId }
                                            val sectionIds =
                                                section.tracks.map { it.stableId }.toSet()
                                            section.copy(
                                                tracks = section.tracks.map {
                                                    incomingById[it.stableId] ?: it
                                                } + incoming.tracks.filterNot {
                                                    it.stableId in sectionIds
                                                }
                                            )
                                        } + bundle.homeSections.filterNot {
                                            it.title in existingTitles
                                        }
                                    val incomingById = bundle.tracks.associateBy { it.stableId }
                                    val existingIds = _rawOnlineTracks.value.map { it.stableId }.toSet()
                                    _rawOnlineTracks.value =
                                        _rawOnlineTracks.value.map { incomingById[it.stableId] ?: it } +
                                            bundle.tracks.filterNot { it.stableId in existingIds }
                                    val existingPlaylistIds =
                                        _onlinePlaylists.value.map { it.id }.toSet()
                                    _onlinePlaylists.value = _onlinePlaylists.value +
                                        bundle.playlists.filterNot { it.id in existingPlaylistIds }
                                }
                                _onlineError.value = null
                                _isSearchingOnline.value = false
                                if (firstPaint && !prewarmLaunched) {
                                    prewarmLaunched = true
                                    // Delayed, and tied to this search
                                    // job: prewarming eight stream
                                    // resolves plus identity revisions
                                    // the instant the home painted used
                                    // to compete with the remaining
                                    // home sources, artwork enrichment
                                    // and the lyrics fetch for the same
                                    // network, making the home itself
                                    // feel slow. A tap before the delay
                                    // ends still resolves on click.
                                    launch {
                                        delay(3_000L)
                                        val featured = bundle.tracks
                                            .distinctBy { it.stableId }
                                            .filter {
                                                it.filePath.startsWith("http", ignoreCase = true) &&
                                                    !it.filePath.contains("waveform", ignoreCase = true)
                                            }
                                            .ifEmpty { bundle.tracks }
                                            .take(5)
                                        val featuredIds = featured.map { it.stableId }.toSet()
                                        val quickPicks = bundle.tracks
                                            .distinctBy { it.stableId }
                                            .filterNot { it.stableId in featuredIds }
                                            .take(3)
                                        onlineStreamRepository.prewarmFeaturedTracks(
                                            featured + quickPicks,
                                            maxCount = 8
                                        )
                                    }
                                }
                            }
                        }.onFailure { err ->
                            if (!receivedAnyResult) {
                                _onlineError.value = err.localizedMessage
                                    ?: "Failed to load online music. Check your connection."
                            }
                        }
                    }
                } else {
                    onlineStreamRepository.searchUnifiedStreaming(query).collect { res ->
                        res.onSuccess { bundle ->
                            if (!_onlineQuery.value.trim().equals(query, ignoreCase = true)) return@onSuccess
                            if (bundle.tracks.isNotEmpty() || bundle.playlists.isNotEmpty()) {
                                receivedAnyResult = true
                                _rawOnlineTracks.value = bundle.tracks
                                _rawOnlineHomeSections.value = emptyList()
                                _onlinePlaylists.value = bundle.playlists
                                _onlineError.value = null
                                _isSearchingOnline.value = false
                                if (!prewarmLaunched) {
                                    prewarmLaunched = true
                                    viewModelScope.launch {
                                        onlineStreamRepository.prewarmFeaturedTracks(
                                            bundle.tracks,
                                            maxCount = 5
                                        )
                                    }
                                }
                            } else if (!receivedAnyResult) {
                                _rawOnlineTracks.value = emptyList()
                                _rawOnlineHomeSections.value = emptyList()
                                _onlinePlaylists.value = emptyList()
                            }
                        }.onFailure { err ->
                            if (!receivedAnyResult) {
                                _onlineError.value = err.localizedMessage
                                    ?: "Failed to load online music. Check your connection."
                            }
                        }
                    }
                }
                if (!receivedAnyResult && _onlineError.value == null) {
                    _onlineError.value = if (isIndonesianLocale()) {
                        "Tidak ada lagu yang cocok untuk \"$query\". Coba kata kunci lain."
                    } else {
                        "No matching tracks found for \"$query\". Try another keyword."
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (!receivedAnyResult) {
                    _onlineError.value = t.localizedMessage ?: "Network error while searching online music."
                }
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
        activeCustomPlaylistId = null
        if (track.isOnlineStream) {
            playOnlineTrack(track, queue, onReadyToPlay = onReadyToPlay)
        } else {
            playTrack(track, queue)
            onReadyToPlay()
        }
    }

    fun playOnlineTrack(
        track: TrackEntity,
        queue: List<TrackEntity> = onlineTracks.value,
        clearCustomPlaylistContext: Boolean = true,
        onReadyToPlay: () -> Unit = {}
    ) {
        val requestUri = track.uriString
        if (_resolvingOnlineTrackUri.value == requestUri && resolveOnlineTrackJob?.isActive == true) return
        // Clicking a (different) song supersedes healing for the
        // previous track, even before the new queue starts.
        cancelStreamHealing()
        val requestToken = playRequestToken.incrementAndGet()
        // Home/discovery click: the queue must be seed + same-genre
        // radio, not the whole home list. Walking the home list made
        // Next drift from APT (K-pop) into Malay slow rock, covers
        // and compilations. Manual search keeps list order.
        val isHomeDiscoveryClick = onlineHomeVisible || activeOnlineSearchIsTrending
        lastQueueOfficialRadio = isHomeDiscoveryClick
        if (activeOnlineSearchIsTrending && onlineSearchJob?.isActive == true) {
            onlineSearchJob?.cancel()
            activeOnlineSearchIsTrending = false
            _isSearchingOnline.value = false
        }
        resolveOnlineTrackJob?.cancel()
        // The clicked song wins the network: background pre-resolve and
        // radio fill from the previous song stop immediately instead of
        // competing with this click's resolve.
        preResolveQueueJob?.cancel()
        sameGenreQueueFillJob?.cancel()
        if (clearCustomPlaylistContext) activeCustomPlaylistId = null
        resetSmartShuffleSession()
        if (track.isOnlineStream) {
            _resolvingOnlineTrackUri.value = requestUri
        }
        resolveOnlineTrackJob = viewModelScope.launch(Dispatchers.Main) {
            try {
                val dedupedQueue = if (isHomeDiscoveryClick) {
                    listOf(track)
                } else {
                    withContext(Dispatchers.Default) {
                        OnlineStreamRepository.deduplicateCrossPlatformForQueue(
                            tracks = queue,
                            preferredTrack = track
                        ).ifEmpty { listOf(track) }
                    }
                }
                setSmartShuffleSeedAnchor(track, dedupedQueue)

                // Optimistic start (Vivi lesson): a YouTube lazy item
                // or direct-HTTP track goes to the player NOW and the
                // resolving data source resolves during prepare, while
                // the player UI is already open. Waiting for a full
                // resolve before opening the player cost ~6s of
                // "Menyiapkan stream" on device. Healing on playback
                // error remains the safety net.
                val cachedPlayable = onlineStreamRepository.cachedPlayableTrack(track)
                val startTrack = cachedPlayable ?: track
                val optimistic = cachedPlayable != null ||
                    track.stableId.startsWith("enbees://youtube/", ignoreCase = true) ||
                    track.uriString.startsWith("http", ignoreCase = true)
                if (optimistic) {
                    if (playRequestToken.get() != requestToken) return@launch
                    _resolvingOnlineTrackUri.value = null
                    val favIds = favoriteStableIds.value
                    startControllerQueue(
                        startTrack.withSyncedFavorite(favIds),
                        dedupedQueue.map { it.withSyncedFavorite(favIds) },
                        alreadyDeduped = true
                    )
                    onReadyToPlay()
                    ensureLongSameGenreQueueAhead(
                        anchor = track,
                        minAhead = 12,
                        targetTotalAhead = 20,
                        delayMs = if (isHomeDiscoveryClick) 500L else 1_500L,
                        officialRadioOnly = isHomeDiscoveryClick
                    )
                    preResolveQueueJob?.cancel()
                    preResolveQueueJob = viewModelScope.launch(Dispatchers.IO) {
                        try {
                            if (playRequestToken.get() != requestToken) return@launch
                            val preCacheCandidates = mutableListOf<TrackEntity>()
                            onlineStreamRepository.preResolveUpcomingTracks(
                                selectedTrack = track,
                                queue = dedupedQueue,
                                maxCount = 6
                            ) { nextResolved ->
                                if (playRequestToken.get() != requestToken) return@preResolveUpcomingTracks
                                synchronized(preCacheCandidates) {
                                    if (preCacheCandidates.size < 2) preCacheCandidates += nextResolved
                                }
                                withContext(Dispatchers.Main) {
                                    if (playRequestToken.get() == requestToken) {
                                        audioPlayerManager.appendResolvedTrackIfMissing(
                                            nextResolved.withSyncedFavorite(favoriteStableIds.value)
                                        )
                                    }
                                }
                            }
                            // Let the clicked song establish first,
                            // then pull bytes for the next two.
                            delay(1_500L)
                            if (playRequestToken.get() == requestToken &&
                                !PowerDataSaverConfig.isPowerDataSaverEnabled
                            ) {
                                val snapshot = synchronized(preCacheCandidates) {
                                    preCacheCandidates.toList()
                                }
                                if (snapshot.isNotEmpty()) {
                                    audioPlayerManager.preCacheTrackBytes(snapshot)
                                }
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (e: Throwable) {
                            Log.w(TAG, "Pre-resolve upcoming failed: ${e.message}")
                        }
                    }
                    return@launch
                }

                val result = withContext(Dispatchers.IO) {
                    try {
                        onlineStreamRepository.resolvePlayableQueue(track, dedupedQueue)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        Log.e(TAG, "Online queue extraction failed: ${t.message}", t)
                        Result.failure(t)
                    }
                }

                if (playRequestToken.get() != requestToken) return@launch
                withContext(Dispatchers.Main) {
                    result.onSuccess { (resolvedTrack, resolvedQueue) ->
                        try {
                            val favIds = favoriteStableIds.value
                            val syncedTrack = resolvedTrack.withSyncedFavorite(favIds)
                            val syncedQueue = resolvedQueue.map { it.withSyncedFavorite(favIds) }
                            startControllerQueue(syncedTrack, syncedQueue, alreadyDeduped = true)
                            onReadyToPlay()
                            ensureLongSameGenreQueueAhead(
                                anchor = track,
                                minAhead = 12,
                                targetTotalAhead = 20,
                                delayMs = 4_000L,
                                officialRadioOnly = isHomeDiscoveryClick
                            )
                            preResolveQueueJob?.cancel()
                            preResolveQueueJob = viewModelScope.launch(Dispatchers.IO) {
                                try {
                                    if (playRequestToken.get() != requestToken) return@launch
                                    onlineStreamRepository.preResolveUpcomingTracks(
                                        selectedTrack = track,
                                        queue = dedupedQueue,
                                        maxCount = 2
                                    ) { nextResolved ->
                                        if (playRequestToken.get() != requestToken) return@preResolveUpcomingTracks
                                        withContext(Dispatchers.Main) {
                                            if (playRequestToken.get() == requestToken) {
                                                audioPlayerManager.appendResolvedTrackIfMissing(
                                                    nextResolved.withSyncedFavorite(favoriteStableIds.value)
                                                )
                                            }
                                        }
                                    }
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (e: Throwable) {
                                    Log.w(TAG, "Pre-resolve upcoming failed: ${e.message}")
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
                if (_resolvingOnlineTrackUri.value == requestUri) {
                    _resolvingOnlineTrackUri.value = null
                }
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
            ensureBackupRestoredBeforeMutation()
            publicBackupManager.exportCurrentDatabaseToPublicBackup(db)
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
                    val dlBlacklist = PublicBackupManager.buildDeletedSongEntity(downloaded.localTrack)
                    val origBlacklist = PublicBackupManager.buildDeletedSongEntity(track)
                    deletedSongDao.deleteByMatchKey(dlBlacklist.matchKey)
                    deletedSongDao.deleteByMatchKey(origBlacklist.matchKey)
                    deletedSongDao.deleteByTrackId(downloaded.localTrack.stableId)
                    deletedSongDao.deleteByTrackId(track.stableId)
                    trackDao.upsertTrack(downloaded.localTrack)
                    _completedDownloadedStableIds.update { it + key }
                    ensureBackupRestoredBeforeMutation()
                    publicBackupManager.exportCurrentDatabaseToPublicBackup(db)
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

    fun playTrack(
        track: TrackEntity,
        queue: List<TrackEntity> = filteredTracks.value,
        clearCustomPlaylistContext: Boolean = true
    ) {
        // Last click wins: a slow online resolve/heal from the previous
        // tap must not hijack this local track when it finally returns.
        playRequestToken.incrementAndGet()
        resolveOnlineTrackJob?.cancel()
        cancelStreamHealing()
        preResolveQueueJob?.cancel()
        _resolvingOnlineTrackUri.value = null
        if (clearCustomPlaylistContext) activeCustomPlaylistId = null
        resetSmartShuffleSession()
        setSmartShuffleSeedAnchor(track, queue)
        startControllerQueue(track, queue)
    }

    internal fun startControllerQueue(
        track: TrackEntity,
        queue: List<TrackEntity>,
        alreadyDeduped: Boolean = false
    ) {
        try {
            recordSessionPlayedTrack(track)
            lastPrefetchedForTrackId = null
            val rawList = if (queue.any { it.stableId == track.stableId || it.uriString == track.uriString }) {
                queue
            } else {
                listOf(track)
            }
            val hasAnyOnline = track.isOnlineStream || rawList.any { it.isOnlineStream }
            val list = if (hasAnyOnline && !alreadyDeduped) {
                OnlineStreamRepository.deduplicateCrossPlatformForQueue(
                    tracks = rawList,
                    preferredTrack = track
                ).ifEmpty { listOf(track) }
            } else {
                rawList
            }
            originalQueueBaseline = list
            val idx = list.indexOfFirst { it.stableId == track.stableId || it.uriString == track.uriString }
                .coerceAtLeast(0)
            _lyricsStatus.value = LyricsUiStatus.Idle
            val activeMode = _shuffleMode.value
            audioPlayerManager.playQueue(
                tracks = list,
                startIndex = idx,
                smartRecommendedIds = emptySet(),
                shuffleMode = activeMode.toPlayerOption(),
                skipFuzzyDedup = alreadyDeduped
            )
            if (activeMode == PlaybackShuffleMode.SMART_SHUFFLE) {
                populateSmartShuffle3to1Queue(
                    anchor = track,
                    baseOriginals = list,
                    deferDelayMs = if (!hasAnyOnline) 1_800L else 0L
                )
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start playTrack: ${t.message}", t)
            showErrorWithToast("Unable to play audio: ${t.localizedMessage ?: "Unsupported format"}")
        }
    }

    fun playSmartPlaylist(type: SmartPlaylistType) {
        activeCustomPlaylistId = null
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
                    activeCustomPlaylistId = playlistId
                    val first = tracks.first()
                    if (first.isOnlineStream) {
                        playOnlineTrack(first, tracks, clearCustomPlaylistContext = false, onReadyToPlay = onReady)
                    } else {
                        playTrack(first, tracks, clearCustomPlaylistContext = false)
                        onReady()
                    }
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

    fun createPlaylist(name: String, description: String = "") {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            ensureBackupRestoredBeforeMutation()
            playlistDao.insertPlaylist(
                PlaylistEntity(name = trimmed, description = description.trim())
            )
            publicBackupManager.exportCurrentDatabaseToPublicBackup(db)
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            ensureBackupRestoredBeforeMutation()
            playlistDao.deletePlaylist(playlistId)
            publicBackupManager.exportCurrentDatabaseToPublicBackup(db)
        }
    }

    fun addTrackToPlaylist(playlistId: Long, track: TrackEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            ensureBackupRestoredBeforeMutation()
            val stable = if (track.isOnlineStream) {
                trackDao.upsertOnlineTrackPreservingStats(track).stableId
            } else {
                track.stableId
            }
            playlistDao.addTrackToPlaylist(
                PlaylistTrackCrossRef(playlistId = playlistId, trackUri = stable)
            )
            publicBackupManager.exportCurrentDatabaseToPublicBackup(db)
            _statusBanner.value = if (isIndonesianLocale()) {
                "\"${track.title}\" ditambahkan ke daftar putar"
            } else {
                "Added \"${track.title}\" to playlist"
            }
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, trackUri: String) {
        viewModelScope.launch(Dispatchers.IO) {
            ensureBackupRestoredBeforeMutation()
            playlistDao.removeTrackFromPlaylist(playlistId, trackUri)
            publicBackupManager.exportCurrentDatabaseToPublicBackup(db)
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
        if (PublicBackupManager.isDownloadedInEnbeesFolder(track)) {
            viewModelScope.launch(Dispatchers.IO) {
                when (val outcome = publicBackupManager.deleteDownloadedTrackPhysically(track)) {
                    is MediaDeleteOutcome.Deleted -> {
                        finalizeTrackDeletion(track = track, isPhysicalPermanent = true)
                    }
                    is MediaDeleteOutcome.NeedsUserPermission -> {
                        _pendingMediaDeletePermission.value = PendingMediaDeleteRequest(
                            intentSender = outcome.intentSender,
                            track = outcome.track
                        )
                    }
                    is MediaDeleteOutcome.Failed -> {
                        withContext(Dispatchers.Main) {
                            showErrorWithToast(outcome.message)
                        }
                    }
                }
            }
        } else {
            viewModelScope.launch(Dispatchers.IO) {
                finalizeTrackDeletion(track = track, isPhysicalPermanent = false)
            }
        }
    }

    fun onMediaDeletePermissionResult(granted: Boolean) {
        val pending = _pendingMediaDeletePermission.value
        _pendingMediaDeletePermission.value = null
        if (!granted || pending == null) return
        viewModelScope.launch(Dispatchers.IO) {
            val ok = publicBackupManager.completePendingMediaDeleteAfterGrant(pending.track)
            if (ok) {
                finalizeTrackDeletion(track = pending.track, isPhysicalPermanent = true)
            } else {
                withContext(Dispatchers.Main) {
                    showErrorWithToast(
                        if (isIndonesianLocale()) "Gagal menghapus file audio." else "Unable to delete audio file."
                    )
                }
            }
        }
    }

    private suspend fun finalizeTrackDeletion(track: TrackEntity, isPhysicalPermanent: Boolean) {
        withContext(Dispatchers.Main) {
            audioPlayerManager.removeTrackFromQueue(track.uriString)
            lastRemovedTrack = if (isPhysicalPermanent) null else track
        }
        ensureBackupRestoredBeforeMutation()
        playlistDao.removeTrackFromAllPlaylists(track.stableId)
        if (isPhysicalPermanent || track.isImportedSaf) {
            trackDao.deleteTrackPermanently(track.stableId)
        } else {
            trackDao.setTrackRemoved(track.stableId, true)
        }
        if (!track.isOnlineStream) {
            val blacklistEntry = PublicBackupManager.buildDeletedSongEntity(track)
            deletedSongDao.insertDeletedSong(blacklistEntry)
            val deletedKey = buildDownloadMatchKey(track.title, track.artist)
            val deletedTitleOnly = cleanDownloadTitle(track.title)
            val matchedOnlineIds = knownOnlineTracks.value
                .filter { online ->
                    buildDownloadMatchKey(online.title, online.artist) == deletedKey ||
                        (deletedTitleOnly.isNotBlank() && cleanDownloadTitle(online.title) == deletedTitleOnly)
                }
                .mapTo(HashSet()) { it.stableId }
            if (matchedOnlineIds.isNotEmpty()) {
                _completedDownloadedStableIds.update { it - matchedOnlineIds }
            }
        }
        publicBackupManager.exportCurrentDatabaseToPublicBackup(db)

        val bannerMsg = if (isPhysicalPermanent) {
            String.format(activeStrings().permanentDeleteNoticeFormat, track.title)
        } else {
            if (isIndonesianLocale()) {
                "${track.title} dihapus dari daftar"
            } else {
                "Removed ${track.title} from list"
            }
        }
        withContext(Dispatchers.Main) {
            _statusBanner.value = bannerMsg
        }
    }

    fun undoLastRemovedTrack() {
        val track = lastRemovedTrack ?: return
        lastRemovedTrack = null
        viewModelScope.launch(Dispatchers.IO) {
            ensureBackupRestoredBeforeMutation()
            if (track.isImportedSaf) {
                trackDao.upsertTrack(track.copy(isRemovedByUser = false))
            } else {
                trackDao.setTrackRemoved(track.stableId, false)
            }
            if (!track.isOnlineStream) {
                val entry = PublicBackupManager.buildDeletedSongEntity(track)
                deletedSongDao.deleteByMatchKey(entry.matchKey)
                deletedSongDao.deleteByTrackId(track.stableId)
            }
            publicBackupManager.exportCurrentDatabaseToPublicBackup(db)
            withContext(Dispatchers.Main) {
                _statusBanner.value = if (isIndonesianLocale()) {
                    "${track.title} dipulihkan ke daftar"
                } else {
                    "Restored ${track.title}"
                }
            }
        }
    }

    fun importPublicBackupFile(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val summary = publicBackupManager.importBackupFromUri(db, uri)
            if (summary != null) {
                preferencesRepository.setHasRestoredBackupOnInstall(true)
                hasCompletedInitialBackupRestore = true
                scanner.syncMediaStoreLibrary()
                withContext(Dispatchers.Main) {
                    _statusBanner.value = String.format(
                        activeStrings().backupRestoreSuccessFormat,
                        summary.restoredPlaylistsCount,
                        summary.restoredDeletedSongsCount
                    )
                }
            } else {
                withContext(Dispatchers.Main) {
                    showErrorWithToast(
                        if (isIndonesianLocale()) "File backup JSON tidak valid." else "Invalid backup JSON file."
                    )
                }
            }
        }
    }

    fun fetchOnlineLyrics(track: TrackEntity) =
        fetchOnlineLyricsImpl(track = track)

    fun searchOnlineLyrics(query: String) =
        searchOnlineLyricsImpl(query = query)

    fun applyLyricCandidate(trackUri: String, candidate: LrcLibTrackDto) =
        applyLyricCandidateImpl(trackUri = trackUri, candidate = candidate)

    fun saveManualLyrics(trackUri: String, rawText: String) =
        saveManualLyricsImpl(trackUri = trackUri, rawText = rawText)

    fun saveRevisedLyrics(trackUri: String, rawText: String) =
        saveRevisedLyricsImpl(trackUri = trackUri, rawText = rawText)

    fun importLrcFile(trackUri: String, uri: Uri) =
        importLrcFileImpl(trackUri = trackUri, uri = uri)

    fun dismissLyricsStatus() = dismissLyricsStatusImpl()

    fun shiftManualLyricsOffset(deltaMs: Long) =
        shiftManualLyricsOffsetImpl(deltaMs = deltaMs)

    fun startAudioOutputMonitoring() {
        audioOutputHelper.startMonitoring(if (isIndonesianLocale()) "Perangkat ini" else "This phone")
    }

    fun stopAudioOutputMonitoring() {
        audioOutputHelper.stopMonitoring()
    }

    fun setMediaVolumeFraction(fraction: Float) {
        audioOutputHelper.setMediaVolumeFraction(fraction)
    }

    fun setPlayerLayoutStyle(layoutKey: String) {
        viewModelScope.launch {
            preferencesRepository.setPlayerLayoutStyle(layoutKey)
        }
    }

    fun setAudioOutputDriver(driverKey: String) {
        com.example.player.AudioEngineBridge.updateSelectedDriverKey(driverKey)
        viewModelScope.launch {
            preferencesRepository.setAudioOutputDriver(driverKey)
        }
    }

    fun setOutputSampleRateMode(modeKey: String) {
        viewModelScope.launch {
            preferencesRepository.setOutputSampleRateMode(modeKey)
        }
    }

    fun setFloat32PcmEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setFloat32PcmEnabled(enabled)
        }
    }

    fun setAodEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setAodEnabled(enabled)
        }
    }

    fun setAodStyle(styleKey: String) {
        viewModelScope.launch {
            preferencesRepository.setAodStyle(styleKey)
        }
    }

    fun toggleLyricsTranslation(track: TrackEntity, lines: List<String>) =
        toggleLyricsTranslationImpl(track = track, lines = lines)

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

    // Custom photo wallpaper slots: theme = whole-app backdrop,
    // player = player background only (track artwork stays original).
    fun setCustomThemeWallpaper(uri: Uri) = setCustomWallpaper(uri, CustomWallpaperSlot.THEME)

    fun setCustomPlayerWallpaper(uri: Uri) = setCustomWallpaper(uri, CustomWallpaperSlot.PLAYER)

    private fun setCustomWallpaper(uri: Uri, slot: CustomWallpaperSlot) {
        viewModelScope.launch {
            val version = withContext(Dispatchers.IO) {
                CustomWallpaperStore.copyFromUri(getApplication(), uri, slot)
            }
            if (version == null) {
                _statusBanner.value = if (isIndonesianLocale()) {
                    "Foto tidak bisa dibaca, coba foto lain"
                } else {
                    "That photo could not be read, try another one"
                }
                return@launch
            }
            when (slot) {
                CustomWallpaperSlot.THEME ->
                    preferencesRepository.setCustomThemeWallpaperVersion(version)
                CustomWallpaperSlot.PLAYER ->
                    preferencesRepository.setCustomPlayerWallpaperVersion(version)
            }
        }
    }

    fun clearCustomThemeWallpaper() = clearCustomWallpaper(CustomWallpaperSlot.THEME)

    fun clearCustomPlayerWallpaper() = clearCustomWallpaper(CustomWallpaperSlot.PLAYER)

    private fun clearCustomWallpaper(slot: CustomWallpaperSlot) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                CustomWallpaperStore.delete(getApplication(), slot)
            }
            when (slot) {
                CustomWallpaperSlot.THEME ->
                    preferencesRepository.setCustomThemeWallpaperVersion(0L)
                CustomWallpaperSlot.PLAYER ->
                    preferencesRepository.setCustomPlayerWallpaperVersion(0L)
            }
        }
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
                // Local rules instead of Firebase AI (not configured in
                // the public build): same three switches, instant and
                // offline. Saver on when metered or battery <= 50%
                // and not charging.
                val saver = snapshot.isMeteredNetwork ||
                    (snapshot.batteryLevelPercent <= 50 && !snapshot.isCharging)
                val idLang = snapshot.appLanguageCode.equals("id", ignoreCase = true)
                val res = Result.success(
                    PowerDataOptimizationResult(
                        recommendedPowerDataSaver = saver,
                        recommendedAutoLyrics = !saver,
                        recommendedAutoUpdateCheck = !saver,
                        summary = if (idLang) {
                            if (saver) "Mode hemat dinyalakan: baterai ${snapshot.batteryLevelPercent}%${if (snapshot.isMeteredNetwork) ", data seluler terdeteksi" else ""}. Lirik dan cek update otomatis dimatikan."
                            else "Kondisi aman: baterai ${snapshot.batteryLevelPercent}% dan jaringan tidak terbatas. Semua fitur otomatis tetap menyala."
                        } else {
                            if (saver) "Saver on: battery ${snapshot.batteryLevelPercent}%${if (snapshot.isMeteredNetwork) ", metered data detected" else ""}. Auto lyrics and update checks off."
                            else "All good: battery ${snapshot.batteryLevelPercent}% on unmetered network. Automatic features stay on."
                        },
                        tips = emptyList()
                    )
                )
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

    fun cycleShuffleMode() = cycleShuffleModeImpl()

    fun toggleSmartShuffle() = toggleSmartShuffleImpl()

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

    fun setUpdateChannel(channel: String) = setUpdateChannelImpl(channel)

    fun setAutoCheckUpdates(enabled: Boolean) = setAutoCheckUpdatesImpl(enabled)

    fun checkForUpdates() = checkForUpdatesImpl()

    fun downloadAvailableUpdate() = downloadAvailableUpdateImpl()

    fun installDownloadedUpdate() = installDownloadedUpdateImpl()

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

    // ---- Not Interested & Taste Preferences ----

    internal fun parseCsvList(csv: String): List<String> =
        csv.split(',').map { it.trim() }.filter { it.isNotBlank() }

    internal fun parsePipeSet(pipeStr: String): Set<String> =
        pipeStr.split('|').map { it.trim() }.filter { it.isNotBlank() }.toSet()

    private fun isTrackDisliked(
        track: TrackEntity,
        dislikedIds: Set<String>,
        dislikedKeys: Set<String>
    ): Boolean {
        if (dislikedIds.isEmpty() && dislikedKeys.isEmpty()) return false
        if (track.stableId in dislikedIds || track.uriString in dislikedIds) return true
        val idKey = OnlineStreamRepository.trueIdentityKeyOrNull(track)
        return idKey != null && idKey in dislikedKeys
    }

    fun markTrackNotInterested(track: TrackEntity) {
        recordNegativeSmartFeedback(track)
        val idKey = OnlineStreamRepository.trueIdentityKeyOrNull(track)
        audioPlayerManager.removeTrackFromQueue(track.stableId)
        _rawOnlineTracks.update { list -> list.filterNot { it.stableId == track.stableId || it.uriString == track.uriString } }
        viewModelScope.launch(Dispatchers.IO) {
            preferencesRepository.addDislikedTrack(track.stableId, idKey)
        }
        val title = MetadataParser.displayTitle(track)
        _statusBanner.value = String.format(activeStrings().notInterestedBannerFormat, title)
        if (_shuffleMode.value == PlaybackShuffleMode.SMART_SHUFFLE) {
            refreshRemainingSmartRecommendationsAfterFeedback()
        }
    }

    fun saveTastePreferences(genres: List<String>, artists: List<String>) {
        viewModelScope.launch {
            // Guarded: a DataStore write failure here used to be an
            // uncaught exception in viewModelScope, which force-closes
            // the app the moment the user changes Taste. The home
            // refresh below is already failure-tolerant; saving must
            // be too, with an honest banner instead of a crash.
            try {
                preferencesRepository.saveTastePreferences(
                    genres = genres,
                    artists = artists,
                    markOnboardingCompleted = true
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.e(TAG, "saveTastePreferences failed", t)
                _statusBanner.value = if (isIndonesianLocale()) {
                    "Gagal menyimpan selera musik, coba lagi"
                } else {
                    "Failed to save music taste, please try again"
                }
                return@launch
            }
            if (_onlineQuery.value.isBlank() && isOnlineMode.value) {
                searchOnlineMusic("")
            }
            _statusBanner.value = if (isIndonesianLocale()) {
                "Preferensi genre & artis diterapkan ke Beranda Online"
            } else {
                "Genre & artist preferences applied to Online Discovery"
            }
        }
    }

    override fun onCleared() {
        headphoneDetectJob?.cancel()
        runCatching {
            (getApplication<Application>()
                .getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
                ?.unregisterAudioDeviceCallback(headphoneDeviceCallback)
        }
        rapidSkipJob?.cancel()
        translateLyricsJob?.cancel()
        localLyricsEstimateJob?.cancel()
        com.example.player.PcmTapBus.lyricsSyncEnabled = false
        com.example.player.PcmTapBus.vocalFrameListener = null
        com.example.player.PcmTapBus.updatePlaybackAnchor(null, 0L, false)
        audioOutputHelper.stopMonitoring()
        googleAuthManager.release()
        audioPlayerManager.disconnect()
        equalizerManager.release()
        super.onCleared()
    }

    companion object {
        internal const val TAG = "MusicViewModel"
    }
}
