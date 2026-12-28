package com.example.viewmodel

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.IntentSender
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
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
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
import com.example.data.lyrics.LyricsAiSyncService
import com.example.data.lyrics.LyricsFetchResult
import com.example.data.lyrics.LyricsRepository
import com.example.data.lyrics.LyricsSyncHint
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
import com.example.player.RepeatModeOption
import com.example.player.ShuffleModeOption
import com.example.repository.MetadataParser
import com.example.repository.OnlinePlatform
import com.example.repository.OnlinePlaylistSuggestion
import com.example.repository.OnlineSearchFilter
import com.example.repository.OnlineStreamRepository
import com.example.repository.SmartShuffleQueueBuilder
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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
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
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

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

private data class RemoteUpdate(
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
                val text = java.net.URL(
                    "https://raw.githubusercontent.com/nbsindunata/ENBEES-MUSIC/main/docs/whats-new.txt"
                ).readText().trim()
                if (text.isNotBlank()) _whatsNewBanner.value = text
            }
        }
    }
    val appVersionCode: Int = BuildConfig.VERSION_CODE

    private val db = EnbeesDatabase.getInstance(application)
    private val trackDao = db.trackDao()
    private val playlistDao = db.playlistDao()
    private val lyricsDao = db.lyricsDao()
    private val equalizerDao = db.equalizerDao()
    private val dailyListeningDao = db.dailyListeningDao()
    private val deletedSongDao = db.deletedSongDao()

    private val preferencesRepository = PreferencesRepository(application)
    private val publicBackupManager = PublicBackupManager(application)
    private val libraryRestoreMutex = Mutex()
    @Volatile
    private var hasCompletedInitialBackupRestore = false
    private val scanner = MusicLibraryScanner(application, trackDao, deletedSongDao)
    private val lyricsRepository = LyricsRepository(application, lyricsDao)
    private val onlineStreamRepository = OnlineStreamRepository.getInstance(application)
    private val trackDownloader = OnlineTrackDownloader(application, onlineStreamRepository)
    private val powerDataOptimizerAiService = PowerDataOptimizerAiService()
    private val lyricsAiSyncService = LyricsAiSyncService()
    private val lyricsTranslatorService = LyricsTranslatorService()
    private val audioOutputHelper = AudioOutputHelper(application)
    private val googleAuthManager = GoogleAuthManager(application)

    private val playRequestToken = AtomicLong(0L)
    private var rapidSkipJob: Job? = null
    @Volatile
    private var activeOnlineSearchIsTrending: Boolean = false
    private var lastQueueOfficialRadio: Boolean = false
    private var onlineHomeVisible: Boolean = true

    private var autoPlaySimilarJob: Job? = null
    private var smartShuffleLookaheadJob: Job? = null
    private var smartShuffleInterleaveJob: Job? = null
    private var streamHealingJob: Job? = null
    // Bumped whenever healing is cancelled or superseded. Healing work
    // is not always cooperatively cancellable (network resolves), so
    // the job result is applied only if its captured generation is
    // still current and its track is still the current track.
    private val streamHealingGeneration = AtomicLong(0L)
    @Volatile
    private var pendingSmartShuffleForTrackId: String? = null
    private var smartShuffleAnchorTrack: TrackEntity? = null
    private var smartShufflePlaylistSeeds: List<TrackEntity> = emptyList()
    private var originalQueueBaseline: List<TrackEntity> = emptyList()
    @Volatile
    private var activeCustomPlaylistId: Long? = null
    private val smartShuffleSessionExcludedIds = Collections.synchronizedSet(HashSet<String>())
    private val smartShuffleTrackLabels = ConcurrentHashMap<String, String>()
    private val recentSessionPlayedTracks = Collections.synchronizedList(mutableListOf<TrackEntity>())
    private val sessionBoostedArtists = Collections.synchronizedList(mutableListOf<String>())
    private val sessionBoostedGenres = Collections.synchronizedList(mutableListOf<String>())
    private val sessionRejectedArtists = Collections.synchronizedList(mutableListOf<String>())
    private val sessionRejectedGenres = Collections.synchronizedList(mutableListOf<String>())
    private val sessionRejectedIdentityKeys = Collections.synchronizedSet(HashSet<String>())
    @Volatile
    private var lastPrefetchedForTrackId: String? = null
    private val _shuffleMode = MutableStateFlow(PlaybackShuffleMode.SMART_SHUFFLE)

    private val audioPlayerManager: AudioPlayerManager = AudioPlayerManager(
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

    private fun activeStrings() = stringsFor(AppLanguage.fromCode(preferences.value.appLanguageCode))

    private fun isIndonesianLocale(): Boolean =
        AppLanguage.fromCode(preferences.value.appLanguageCode) == AppLanguage.INDONESIAN

    private fun isDeviceOnline(): Boolean {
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

    private fun TrackEntity.withSyncedFavorite(favIds: Set<String>): TrackEntity {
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

    private val _statusBanner = MutableStateFlow<String?>(null)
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

    private val _translatedLyricsLines = MutableStateFlow<Map<Int, String>>(emptyMap())
    val translatedLyricsLines: StateFlow<Map<Int, String>> = _translatedLyricsLines.asStateFlow()

    private val _isTranslatingLyrics = MutableStateFlow(false)
    val isTranslatingLyrics: StateFlow<Boolean> = _isTranslatingLyrics.asStateFlow()

    private val _showTranslatedLyrics = MutableStateFlow(false)
    val showTranslatedLyrics: StateFlow<Boolean> = _showTranslatedLyrics.asStateFlow()

    private var lastTranslatedKey: String? = null
    private var translateLyricsJob: Job? = null

    val audioOutputState: StateFlow<AudioOutputState> = audioOutputHelper.state
    val usbBitPerfectState: StateFlow<com.example.player.usb.UsbBitPerfectState> =
        com.example.player.AudioEngineBridge.usbBitPerfectState
    val activeTrackAudioFormat: StateFlow<com.example.player.usb.ActiveTrackAudioFormat> =
        com.example.player.AudioEngineBridge.activeTrackAudioFormat

    private val _isOptimizingPowerAi = MutableStateFlow(false)
    val isOptimizingPowerAi: StateFlow<Boolean> = _isOptimizingPowerAi.asStateFlow()

    private val autoFetchedTrackUris = mutableSetOf<String>()
    private var onlineSearchJob: Job? = null
    private var onlineSuggestJob: Job? = null
    private var preResolveQueueJob: Job? = null
    private var resolveOnlineTrackJob: Job? = null
    private var sameGenreQueueFillJob: Job? = null

    private val _snoozedThresholdMs = MutableStateFlow(0L)
    private val _showReminderDialog = MutableStateFlow(false)
    val showReminderDialog: StateFlow<Boolean> = _showReminderDialog.asStateFlow()

    private val _updateCheckStatus = MutableStateFlow<UpdateCheckStatus>(UpdateCheckStatus.Idle)
    val updateCheckStatus: StateFlow<UpdateCheckStatus> = _updateCheckStatus.asStateFlow()

    private val _activeRadioGenreLabel = MutableStateFlow("")
    val activeRadioGenreLabel: StateFlow<String> = _activeRadioGenreLabel.asStateFlow()
    private val _radioFillDiagnostic = MutableStateFlow("")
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

    private val favoriteStableIds: StateFlow<Set<String>> = favoriteTracks
        .map { list -> list.mapTo(HashSet()) { it.stableId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val onlineTracks: StateFlow<List<TrackEntity>> = combine(
        _rawOnlineTracks,
        favoriteStableIds,
        preferences
    ) { list, favIds, prefs ->
        val dislikedIds = parsePipeSet(prefs.dislikedTrackIdsCsv)
        val dislikedKeys = parsePipeSet(prefs.dislikedIdentityKeysCsv)
        list.filterNot { isTrackDisliked(it, dislikedIds, dislikedKeys) }
            .map { it.withSyncedFavorite(favIds) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val onlinePlaylists: StateFlow<List<OnlinePlaylistUi>> = _onlinePlaylists
        .map { list -> list.map { it.toUi() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val selectedPlaylistTracks: StateFlow<List<TrackEntity>> = combine(
        _rawSelectedPlaylistTracks,
        favoriteStableIds,
        preferences
    ) { list, favIds, prefs ->
        val dislikedIds = parsePipeSet(prefs.dislikedTrackIdsCsv)
        val dislikedKeys = parsePipeSet(prefs.dislikedIdentityKeysCsv)
        list.filterNot { isTrackDisliked(it, dislikedIds, dislikedKeys) }
            .map { it.withSyncedFavorite(favIds) }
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
                }
        }
        observeListeningReminder()
        observeAutoFetchLyrics()
        observeSmartShuffleLookahead()
        observeSmartShuffleTransitionBanners()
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
                    "Profil koreksi ${model.name} gagal diambil, coba lagi"
            } else {
                equalizerManager.applyHeadphoneCorrection(model.name, gains, model.path)
                // Keep the result list on screen after choosing a model so
                // the card does not collapse and another model can be
                // picked without searching again. Editing or deleting the
                // search text is what clears it.
                _statusBanner.value = "Koreksi headphone aktif: ${model.name}"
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

    fun suggestLyricsSearchQuery(track: TrackEntity): String {
        val parsed = MetadataParser.parse(track)
        return listOf(parsed.trueArtist, parsed.trueTitle).filter { it.isNotBlank() }.joinToString(" ").trim()
            .ifBlank { MetadataParser.displayTitle(track) }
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

    private fun setSmartShuffleSeedAnchor(track: TrackEntity, queue: List<TrackEntity>) {
        smartShuffleAnchorTrack = track
        smartShufflePlaylistSeeds = if (queue.size > 1) {
            queue.filter { it.stableId != track.stableId }.take(8)
        } else {
            emptyList()
        }
    }

    private fun recordSessionPlayedTrack(track: TrackEntity) {
        synchronized(recentSessionPlayedTracks) {
            recentSessionPlayedTracks.removeAll { it.stableId == track.stableId }
            recentSessionPlayedTracks.add(0, track)
            while (recentSessionPlayedTracks.size > 20) {
                recentSessionPlayedTracks.removeAt(recentSessionPlayedTracks.lastIndex)
            }
        }
    }

    private fun handleTrackReadyForPrefetch(readyTrack: TrackEntity) {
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
                        Log.w(TAG, "Pre-buffer queue next skipped: ${t.message}")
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
                Log.w(TAG, "Immediate pre-fetch next skipped: ${t.message}")
            }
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

    private data class ResolvedSmartShuffleCandidate(
        val pickedTrack: TrackEntity?,
        val detectedLanguage: String = "",
        val detectedGenre: String = "",
        val aiErrorMessage: String? = null
    )

    private fun snapshotFeedbackLists(): FeedbackSnapshot {
        val bArtists = synchronized(sessionBoostedArtists) { sessionBoostedArtists.toList() }
        val bGenres = synchronized(sessionBoostedGenres) { sessionBoostedGenres.toList() }
        val rArtists = synchronized(sessionRejectedArtists) { sessionRejectedArtists.toList() }
        val rGenres = synchronized(sessionRejectedGenres) { sessionRejectedGenres.toList() }
        val rIdentityKeys = synchronized(sessionRejectedIdentityKeys) { sessionRejectedIdentityKeys.toSet() }
        return FeedbackSnapshot(bArtists, bGenres, rArtists, rGenres, rIdentityKeys)
    }

    private data class FeedbackSnapshot(
        val boostedArtists: List<String>,
        val boostedGenres: List<String>,
        val rejectedArtists: List<String>,
        val rejectedGenres: List<String>,
        val rejectedIdentityKeys: Set<String>
    )

    private suspend fun resolveNextSmartShuffleCandidate(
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

    private fun ensureLongSameGenreQueueAhead(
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
                        Log.w(TAG, "[RADIO_FILL] attempt=$attempt timed out after 45s; abandoning")
                    } else {
                        Log.i(TAG, "[RADIO_FILL] attempt=$attempt emitted=$fillResult")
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
                Log.w(TAG, "Background same-genre queue fill skipped: ${t.message}")
            }
        }
    }

    private suspend fun fetchSmartShuffleRecommendationsBatch(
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

    private fun populateSmartShuffle3to1Queue(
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

    private fun recordNegativeSmartFeedback(track: TrackEntity) {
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

    private fun recordPositiveSmartFeedback(track: TrackEntity) {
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

    private fun handleManualSkipNext(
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

    private fun refreshRemainingSmartRecommendationsAfterFeedback() {
        val snapshot = playbackState.value
        val current = snapshot.currentTrack ?: return
        val baseOriginals = originalQueueBaseline.ifEmpty {
            snapshot.queue.filterNot { it.stableId in snapshot.smartRecommendedIds }
        }
        if (baseOriginals.isEmpty()) return
        populateSmartShuffle3to1Queue(anchor = current, baseOriginals = baseOriginals)
    }

    fun acceptSmartRecommendation(track: TrackEntity) {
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

    fun rejectSmartRecommendation(track: TrackEntity) {
        recordNegativeSmartFeedback(track)
        audioPlayerManager.removeTrackFromQueue(track.stableId)
        val displayTitle = MetadataParser.displayTitle(track)
        _statusBanner.value = String.format(activeStrings().smartShuffleRejectedBannerFormat, displayTitle)
        if (_shuffleMode.value == PlaybackShuffleMode.SMART_SHUFFLE) {
            refreshRemainingSmartRecommendationsAfterFeedback()
        }
    }

    private suspend fun launchResolvedSmartShuffleTrack(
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

    private fun handleQueueEnded(finishedTrack: TrackEntity) {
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
                Log.w(TAG, "Smart shuffle selection skipped: ${t.message}")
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
    private fun cancelStreamHealing() {
        streamHealingGeneration.incrementAndGet()
        streamHealingJob?.cancel()
        streamHealingJob = null
    }

    /**
     * The track played sustainedly, so its stream is proven good:
     * restore the full 4x-per-video healing budget (attempt count,
     * failed strategies, excluded clients) for next time.
     */
    private fun resetHealingBudgetAfterSuccessfulPlayback(playedTrack: TrackEntity) {
        if (!playedTrack.isOnlineStream) return
        // Mirror the budget key used in handleRequestStreamHealing
        // exactly: the YouTube videoId when there is one, otherwise
        // the full stableId (e.g. SoundCloud), or the reset would
        // clear a different key than the one that was counted.
        val videoId = OnlineStreamRepository.extractVideoIdFromUrl(playedTrack.stableId)
            ?: playedTrack.stableId
        onlineStreamRepository.selfHealingEngine.resetHealingAttempts(videoId)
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

    private fun handleRequestStreamHealing(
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
                        TAG,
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
                    Log.w(TAG, "Auto-healing could not recover ${track.stableId}: ${err.message}")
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
                    val alreadyHasLyrics = lyricsRepository.hasSavedLyrics(track.uriString)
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

    private suspend fun ensureBackupRestoredBeforeMutation() {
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

    fun searchOnlineMusic(queryOverride: String? = null) {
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
                        dislikedIdentityKeys = dislikedKeys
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
                                    _onlinePlaylists.value = bundle.playlists
                                } else {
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
                                    viewModelScope.launch {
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

    private fun startControllerQueue(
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

    fun toggleLyricsTranslation(track: TrackEntity, lines: List<String>) {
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

    fun cycleShuffleMode() {
        val currentMode = playbackState.value.shuffleMode
        val nextMode = when (currentMode) {
            PlaybackShuffleMode.NORMAL -> PlaybackShuffleMode.REGULAR_SHUFFLE
            PlaybackShuffleMode.REGULAR_SHUFFLE -> PlaybackShuffleMode.SMART_SHUFFLE
            PlaybackShuffleMode.SMART_SHUFFLE -> PlaybackShuffleMode.NORMAL
        }
        applyShuffleMode(nextMode)
    }

    fun toggleSmartShuffle() {
        val nextMode = if (_shuffleMode.value == PlaybackShuffleMode.SMART_SHUFFLE) {
            PlaybackShuffleMode.NORMAL
        } else {
            PlaybackShuffleMode.SMART_SHUFFLE
        }
        applyShuffleMode(nextMode)
    }

    private fun applyShuffleMode(nextMode: PlaybackShuffleMode) {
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
        val current = _updateCheckStatus.value
        if (current is UpdateCheckStatus.Checking || current is UpdateCheckStatus.Downloading) return
        viewModelScope.launch {
            _updateCheckStatus.value = UpdateCheckStatus.Checking
            val result = withContext(Dispatchers.IO) {
                runCatching { fetchLatestRemoteUpdate() }
            }
            val now = System.currentTimeMillis()
            preferencesRepository.setLastUpdateCheckMs(now)
            result.onSuccess { remote ->
                _updateCheckStatus.value = when {
                    remote == null -> UpdateCheckStatus.Error(
                        if (isIndonesianLocale()) {
                            "Rilis update belum bisa diakses dari aplikasi. Repo ENBEES-MUSIC masih private, jadi APK di Release tidak bisa diambil tanpa login. Buat repo/rilisnya public (atau mirror APK ke repo enbees-music-site), lalu periksa lagi."
                        } else {
                            "The update release is not reachable from the app yet. The ENBEES-MUSIC repo is still private, so the Release APK cannot be fetched without sign-in. Make the repo/release public (or mirror the APK to the enbees-music-site repo), then check again."
                        }
                    )
                    isRemoteUpdateNewer(remote) -> UpdateCheckStatus.Available(
                        versionName = remote.versionName,
                        versionCode = remote.versionCode,
                        notes = remote.notes,
                        apkUrl = remote.apkUrl,
                        apkSizeBytes = remote.apkSizeBytes
                    )
                    else -> UpdateCheckStatus.UpToDate(now)
                }
            }.onFailure { err ->
                _updateCheckStatus.value = UpdateCheckStatus.Error(
                    if (isIndonesianLocale()) {
                        "Gagal memeriksa update: ${err.localizedMessage ?: "koneksi bermasalah"}"
                    } else {
                        "Update check failed: ${err.localizedMessage ?: "network problem"}"
                    }
                )
            }
        }
    }

    /**
     * Latest APK published by CI to the GitHub Release tagged "latest".
     * The app repo is tried first; the public landing-page repo is a fallback
     * mirror location, so updates keep working if the code repo stays private
     * but the APK is mirrored there. No token is ever embedded in the app:
     * only publicly reachable releases can be used.
     */
    private fun fetchLatestRemoteUpdate(): RemoteUpdate? {
        val channelTag = if (preferences.value.updateChannel == "dev") "dev" else "latest"
        val sources = listOf(
            "nbsindunata/ENBEES-MUSIC",
            "nbsindunata/enbees-music-site"
        )
        var lastFailure: Exception? = null
        for (repo in sources) {
            // The public release page goes first: it has no API quota, and
            // api.github.com is both rate-limited per IP (HTTP 403 on shared
            // mobile networks) and sometimes simply unreachable while
            // github.com still answers. Any failure here - HTTP error or a
            // connect/read timeout - falls through to the API, then to the
            // mirror repo, instead of failing the whole check.
            fetchReleasePageUpdate(repo, channelTag)?.let { return it }
            val connection = (URL("https://api.github.com/repos/$repo/releases/tags/$channelTag")
                .openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "EnbeesMusic/$appVersionName")
            }
            try {
                when (connection.responseCode) {
                    HttpURLConnection.HTTP_OK -> {
                        val body = connection.inputStream.bufferedReader().use { it.readText() }
                        parseRemoteUpdate(body)?.let { return it }
                    }
                    HttpURLConnection.HTTP_NOT_FOUND -> Unit // private or no release yet: try mirror
                    else -> lastFailure = IllegalStateException("GitHub HTTP ${connection.responseCode}")
                }
            } catch (e: Exception) {
                lastFailure = e
            } finally {
                connection.disconnect()
            }
        }
        lastFailure?.let {
            throw IllegalStateException(
                if (isIndonesianLocale()) {
                    "Tidak bisa menghubungi GitHub saat ini. Periksa koneksi internet, coba ganti Wi-Fi/data seluler, lalu periksa lagi. APK terbaru juga bisa didownload dari landing page Enbees Music."
                } else {
                    "Could not reach GitHub right now. Check your connection, try switching between Wi-Fi and mobile data, then check again. The latest APK can also be downloaded from the Enbees Music landing page."
                }
            )
        }
        return null
    }

    /**
     * Fallback when the GitHub API is rate-limited: read the public release
     * page HTML, which carries the CI version line
     * ("Enbees Music Debug APK (v1.1.<run>, build #<run>)"), and point the
     * download at the stable latest-asset URL. Size is probed with HEAD so
     * the download card can still show progress against a known total.
     */
    private fun fetchReleasePageUpdate(repo: String, channelTag: String): RemoteUpdate? {
        val pageConnection = (URL("https://github.com/$repo/releases/tag/$channelTag")
            .openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept", "text/html")
            setRequestProperty("User-Agent", "EnbeesMusic/$appVersionName")
        }
        val html = try {
            if (pageConnection.responseCode != HttpURLConnection.HTTP_OK) return null
            pageConnection.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            return null
        } finally {
            pageConnection.disconnect()
        }
        val match = Regex(
            """Enbees Music Debug APK \(v(\d+\.\d+\.\d+), build #(\d+)\)"""
        ).find(html) ?: return null
        val buildNumber = match.groupValues[2].toIntOrNull() ?: return null
        val versionName = displayVersionName(match.groupValues[1], buildNumber)
        val apkUrl = "https://github.com/$repo/releases/download/$channelTag/Enbees.Music.apk"
        val apkSizeBytes = runCatching {
            val head = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", "EnbeesMusic/$appVersionName")
            }
            try {
                if (head.responseCode in 200..299) head.contentLengthLong else 0L
            } finally {
                head.disconnect()
            }
        }.getOrDefault(0L)
        return RemoteUpdate(
            versionName = versionName,
            versionCode = 100 + buildNumber,
            notes = "Enbees Music v$versionName (build #$buildNumber)",
            apkUrl = apkUrl,
            apkSizeBytes = apkSizeBytes,
            publishedAtMs = 0L
        )
    }

    /**
     * Release titles still say v1.1.<run> (CI workflow), but from build
     * 200 the app itself is versioned by hundreds: 200 -> 1.2.0,
     * 305 -> 1.3.5. Normalize what the update card shows so it matches
     * the installed package name after updating.
     */
    private fun displayVersionName(rawVersionName: String, buildNumber: Int?): String {
        if (buildNumber != null && buildNumber >= 200) {
            return "1.${buildNumber / 100}.${buildNumber % 100}"
        }
        return rawVersionName
    }

    private fun parseRemoteUpdate(json: String): RemoteUpdate? {
        val root = JSONObject(json)
        val assets = root.optJSONArray("assets") ?: return null
        var apkAsset: JSONObject? = null
        var fallbackAsset: JSONObject? = null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name").trim()
            if (!name.lowercase().endsWith(".apk")) continue
            if (fallbackAsset == null) fallbackAsset = asset
            if (name.equals("Enbees Music.apk", ignoreCase = true)) {
                apkAsset = asset
                break
            }
        }
        val asset = apkAsset ?: fallbackAsset ?: return null
        val apkUrl = asset.optString("browser_download_url").trim()
        if (!apkUrl.startsWith("https://")) return null

        val releaseText = listOf(
            root.optString("body"),
            root.optString("name"),
            root.optString("tag_name")
        ).joinToString("\n")
        val versionMatch = Regex("""v?(\d+)\.(\d+)\.(\d+)""").find(releaseText)
        val versionName = versionMatch?.let {
            "${it.groupValues[1]}.${it.groupValues[2]}.${it.groupValues[3]}"
        }.orEmpty()
        val buildNumber = Regex("""build\s*#?\s*(\d+)""", RegexOption.IGNORE_CASE)
            .find(releaseText)?.groupValues?.get(1)?.toIntOrNull()
        // CI publishes versionCode 100 + <run>. Version name is 1.1.<run>
        // until build 199, then the hundreds scheme (200 -> 1.2.0).
        val versionCode = buildNumber?.plus(100) ?: versionMatch?.let {
            val major = it.groupValues[1].toIntOrNull()
            val minor = it.groupValues[2].toIntOrNull()
            val patch = it.groupValues[3].toIntOrNull()
            when {
                major == 1 && minor == 1 && patch != null -> 100 + patch
                major == 1 && minor != null && minor >= 2 && patch != null ->
                    100 + minor * 100 + patch
                else -> null
            }
        }
        val publishedAtMs = listOf(
            asset.optString("updated_at"),
            root.optString("published_at"),
            root.optString("created_at")
        ).firstNotNullOfOrNull { raw ->
            runCatching { java.time.Instant.parse(raw).toEpochMilli() }.getOrNull()
        } ?: 0L

        return RemoteUpdate(
            versionName = displayVersionName(versionName, buildNumber).ifBlank { "latest" },
            versionCode = versionCode,
            notes = root.optString("body").trim().take(600),
            apkUrl = apkUrl,
            apkSizeBytes = asset.optLong("size", 0L),
            publishedAtMs = publishedAtMs
        )
    }

    private fun isRemoteUpdateNewer(remote: RemoteUpdate): Boolean {
        remote.versionCode?.let { return it > appVersionCode }
        val versionCompare = compareVersionNames(remote.versionName, appVersionName)
        if (versionCompare != 0) return versionCompare > 0
        if (remote.publishedAtMs <= 0L) return false
        val context = getApplication<Application>()
        val lastUpdateMs = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        }.getOrDefault(0L)
        return remote.publishedAtMs > lastUpdateMs + 60_000L
    }

    private fun compareVersionNames(a: String, b: String): Int {
        fun parts(v: String): List<Int> = v.removePrefix("v").split('.')
            .map { it.filter { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        val pa = parts(a)
        val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val diff = (pa.getOrNull(i) ?: 0).compareTo(pb.getOrNull(i) ?: 0)
            if (diff != 0) return diff
        }
        return 0
    }

    fun downloadAvailableUpdate() {
        val available = _updateCheckStatus.value as? UpdateCheckStatus.Available ?: return
        viewModelScope.launch {
            val context = getApplication<Application>()
            _updateCheckStatus.value = UpdateCheckStatus.Downloading(
                versionName = available.versionName,
                progressPercent = 0,
                downloadedBytes = 0L,
                totalBytes = available.apkSizeBytes
            )
            try {
                val apkFile = withContext(Dispatchers.IO) {
                    downloadUpdateApk(available)
                }
                // Verify the downloaded file really is a newer Enbees Music
                // build before handing it to the system installer.
                val archiveInfo = context.packageManager
                    .getPackageArchiveInfo(apkFile.absolutePath, 0)
                val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    archiveInfo?.longVersionCode ?: 0L
                } else {
                    (archiveInfo?.versionCode ?: 0).toLong()
                }
                if (archiveInfo == null ||
                    archiveInfo.packageName != context.packageName ||
                    archiveVersionCode <= appVersionCode.toLong()
                ) {
                    apkFile.delete()
                    _updateCheckStatus.value = UpdateCheckStatus.Error(
                        if (isIndonesianLocale()) {
                            "File update tidak valid atau tidak lebih baru dari versi terpasang, jadi dibatalkan."
                        } else {
                            "The downloaded update is invalid or not newer than the installed version, so it was cancelled."
                        }
                    )
                    return@launch
                }
                _updateCheckStatus.value = UpdateCheckStatus.ReadyToInstall(
                    versionName = available.versionName,
                    apkPath = apkFile.absolutePath
                )
                installDownloadedUpdate()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _updateCheckStatus.value = UpdateCheckStatus.Error(
                    if (isIndonesianLocale()) {
                        "Gagal mengunduh update: ${t.localizedMessage ?: "koneksi bermasalah"}"
                    } else {
                        "Failed to download the update: ${t.localizedMessage ?: "network problem"}"
                    }
                )
            }
        }
    }

    private fun downloadUpdateApk(available: UpdateCheckStatus.Available): File {
        // One automatic retry: a single connect/read timeout on a flaky
        // network should not force the user to start over manually.
        return try {
            downloadUpdateApkOnce(available)
        } catch (e: java.io.IOException) {
            downloadUpdateApkOnce(available)
        }
    }

    private fun downloadUpdateApkOnce(available: UpdateCheckStatus.Available): File {
        val context = getApplication<Application>()
        val updateDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeVersion = available.versionName
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "latest" }
        val targetFile = File(updateDir, "EnbeesMusic-$safeVersion.apk")
        val partFile = File(updateDir, "EnbeesMusic-$safeVersion.apk.part")
        if (partFile.exists()) partFile.delete()

        val connection = (URL(available.apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "EnbeesMusic/$appVersionName")
            setRequestProperty("Accept", "application/vnd.android.package-archive")
        }
        try {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            val totalBytes = available.apkSizeBytes.takeIf { it > 0L }
                ?: connection.contentLengthLong.takeIf { it > 0L }
                ?: 0L
            var downloadedBytes = 0L
            var lastPercent = -1
            connection.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read
                        if (totalBytes > 0L) {
                            val percent = ((downloadedBytes * 100L) / totalBytes)
                                .toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                _updateCheckStatus.value = UpdateCheckStatus.Downloading(
                                    versionName = available.versionName,
                                    progressPercent = percent,
                                    downloadedBytes = downloadedBytes,
                                    totalBytes = totalBytes
                                )
                            }
                        }
                    }
                    output.flush()
                }
            }
            if (totalBytes > 0L && downloadedBytes != totalBytes) {
                partFile.delete()
                throw IllegalStateException(
                    "download incomplete ($downloadedBytes/$totalBytes bytes)"
                )
            }
        } finally {
            connection.disconnect()
        }
        if (targetFile.exists()) targetFile.delete()
        if (!partFile.renameTo(targetFile)) {
            partFile.copyTo(targetFile, overwrite = true)
            partFile.delete()
        }
        return targetFile
    }

    fun installDownloadedUpdate() {
        val ready = _updateCheckStatus.value as? UpdateCheckStatus.ReadyToInstall ?: return
        val context = getApplication<Application>()
        val apkFile = File(ready.apkPath)
        if (!apkFile.exists()) {
            _updateCheckStatus.value = UpdateCheckStatus.Error(
                if (isIndonesianLocale()) {
                    "File update sudah tidak ada. Periksa pembaruan lagi untuk mengunduh ulang."
                } else {
                    "The update file is gone. Check for updates again to re-download it."
                }
            )
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            _statusBanner.value = if (isIndonesianLocale()) {
                "Izinkan Enbees Music memasang aplikasi, lalu kembali dan ketuk Pasang Sekarang."
            } else {
                "Allow Enbees Music to install apps, then come back and tap Install Now."
            }
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            return
        }
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(installIntent) }
            .onFailure { err ->
                _updateCheckStatus.value = UpdateCheckStatus.Error(
                    if (isIndonesianLocale()) {
                        "Tidak bisa membuka pemasang Android: ${err.localizedMessage ?: "kesalahan tidak dikenal"}"
                    } else {
                        "Could not open the Android installer: ${err.localizedMessage ?: "unknown error"}"
                    }
                )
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

    // ---- Not Interested & Taste Preferences ----

    private fun parseCsvList(csv: String): List<String> =
        csv.split(',').map { it.trim() }.filter { it.isNotBlank() }

    private fun parsePipeSet(pipeStr: String): Set<String> =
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
            preferencesRepository.saveTastePreferences(
                genres = genres,
                artists = artists,
                markOnboardingCompleted = true
            )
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
        audioOutputHelper.stopMonitoring()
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

private fun ShuffleModeOption.toUi(): PlaybackShuffleMode = when (this) {
    ShuffleModeOption.NORMAL -> PlaybackShuffleMode.NORMAL
    ShuffleModeOption.REGULAR_SHUFFLE -> PlaybackShuffleMode.REGULAR_SHUFFLE
    ShuffleModeOption.SMART_SHUFFLE -> PlaybackShuffleMode.SMART_SHUFFLE
}

private fun PlaybackShuffleMode.toPlayerOption(): ShuffleModeOption = when (this) {
    PlaybackShuffleMode.NORMAL -> ShuffleModeOption.NORMAL
    PlaybackShuffleMode.REGULAR_SHUFFLE -> ShuffleModeOption.REGULAR_SHUFFLE
    PlaybackShuffleMode.SMART_SHUFFLE -> ShuffleModeOption.SMART_SHUFFLE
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
    shuffleMode = shuffleMode.toUi(),
    smartRecommendedIds = smartRecommendedIds,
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
    carAudioBoostEnabled = carAudioBoostEnabled,
    activePresetName = activePresetName,
    surroundMode = surroundMode,
    spatialAudioMode = spatialAudioMode,
    crossfeedEnabled = crossfeedEnabled,
    crossfeedStrength = crossfeedStrength,
    headphoneModel = headphoneModel,
    headphoneCorrectionEnabled = headphoneCorrectionEnabled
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
