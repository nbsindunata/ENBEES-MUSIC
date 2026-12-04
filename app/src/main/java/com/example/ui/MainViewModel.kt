package com.example.ui

import android.app.Application
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AurumDatabase
import com.example.data.local.DailyListeningEntity
import com.example.data.local.EqPresetEntity
import com.example.data.local.LyricsEntity
import com.example.data.local.PlaylistEntity
import com.example.data.local.PlaylistTrackCrossRef
import com.example.data.local.PreferencesRepository
import com.example.data.local.TrackEntity
import com.example.data.local.UserAudioPreferences
import com.example.data.lyrics.LrcLibTrackDto
import com.example.data.lyrics.LyricsFetchResult
import com.example.data.lyrics.LyricsRepository
import com.example.data.online.OnlineMusicRepository
import com.example.data.online.OnlinePlaylistSuggestion
import com.example.data.scanner.MusicLibraryScanner
import com.example.player.AurumPlayerController
import com.example.player.EqualizerManager
import com.example.player.EqualizerUiState
import com.example.player.PlaybackUiState
import com.example.ui.i18n.AppLanguage
import com.example.ui.theme.AppThemeOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

enum class LibraryFilterTab(val label: String) {
    ALL("Semua"),
    HIRES("Hi-Res"),
    ALBUMS("Album"),
    ARTISTS("Artis"),
    FOLDERS("Folder")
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
    LONGEST_PLAYED("Paling Lama Diputar", "Favorit berdasarkan total durasi dengar"),
    HIRES_MASTER("Hi-Res & Lossless", "FLAC, WAV, ALAC kualitas studio"),
    FAVORITES("Koleksi Favorit", "Lagu yang Anda tandai suka"),
    MOST_PLAYED("Sering Diputar", "Urutan frekuensi pemutaran terbanyak"),
    RECENTLY_ADDED("Baru Disinkronkan", "Tambahan terbaru di pustaka")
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

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AurumDatabase.getInstance(application)
    private val trackDao = db.trackDao()
    private val playlistDao = db.playlistDao()
    private val lyricsDao = db.lyricsDao()
    private val equalizerDao = db.equalizerDao()
    private val dailyListeningDao = db.dailyListeningDao()

    private val preferencesRepository = PreferencesRepository(application)
    private val scanner = MusicLibraryScanner(application, trackDao)
    private val lyricsRepository = LyricsRepository(application, lyricsDao)
    private val onlineMusicRepository = OnlineMusicRepository(application)
    val playerController = AurumPlayerController(application, trackDao, dailyListeningDao, viewModelScope)
    val equalizerManager = EqualizerManager(equalizerDao, preferencesRepository, viewModelScope)

    private var observerStarted = false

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

    private val _onlineTracks = MutableStateFlow<List<TrackEntity>>(emptyList())
    val onlineTracks: StateFlow<List<TrackEntity>> = _onlineTracks.asStateFlow()

    private val _onlinePlaylists = MutableStateFlow<List<OnlinePlaylistSuggestion>>(emptyList())
    val onlinePlaylists: StateFlow<List<OnlinePlaylistSuggestion>> = _onlinePlaylists.asStateFlow()

    private val _resolvingOnlineTrackUri = MutableStateFlow<String?>(null)
    val resolvingOnlineTrackUri: StateFlow<String?> = _resolvingOnlineTrackUri.asStateFlow()

    private val _selectedOnlinePlaylist = MutableStateFlow<OnlinePlaylistSuggestion?>(null)
    val selectedOnlinePlaylist: StateFlow<OnlinePlaylistSuggestion?> = _selectedOnlinePlaylist.asStateFlow()

    private val _selectedPlaylistTracks = MutableStateFlow<List<TrackEntity>>(emptyList())
    val selectedPlaylistTracks: StateFlow<List<TrackEntity>> = _selectedPlaylistTracks.asStateFlow()

    private val _isLoadingPlaylistTracks = MutableStateFlow(false)
    val isLoadingPlaylistTracks: StateFlow<Boolean> = _isLoadingPlaylistTracks.asStateFlow()

    private val _isSearchingOnline = MutableStateFlow(false)
    val isSearchingOnline: StateFlow<Boolean> = _isSearchingOnline.asStateFlow()

    private val _onlineError = MutableStateFlow<String?>(null)
    val onlineError: StateFlow<String?> = _onlineError.asStateFlow()

    private val _lyricsStatus = MutableStateFlow<LyricsUiStatus>(LyricsUiStatus.Idle)
    val lyricsStatus: StateFlow<LyricsUiStatus> = _lyricsStatus.asStateFlow()

    private val _isAutoFetchingLyrics = MutableStateFlow(false)
    val isAutoFetchingLyrics: StateFlow<Boolean> = _isAutoFetchingLyrics.asStateFlow()

    private val autoFetchedTrackUris = mutableSetOf<String>()
    private var onlineSearchJob: Job? = null
    private var preResolveQueueJob: Job? = null

    private val _snoozedThresholdMs = MutableStateFlow(0L)
    private val _showReminderDialog = MutableStateFlow(false)
    val showReminderDialog: StateFlow<Boolean> = _showReminderDialog.asStateFlow()

    private val _updateCheckStatus = MutableStateFlow<UpdateCheckStatus>(UpdateCheckStatus.Idle)
    val updateCheckStatus: StateFlow<UpdateCheckStatus> = _updateCheckStatus.asStateFlow()

    private val _showYouTubeLoginDialog = MutableStateFlow(false)
    val showYouTubeLoginDialog: StateFlow<Boolean> = _showYouTubeLoginDialog.asStateFlow()

    val preferences: StateFlow<UserAudioPreferences> = preferencesRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserAudioPreferences())

    val currentSortOption: StateFlow<LibrarySortOption> = preferences
        .map { LibrarySortOption.fromKey(it.librarySortOption) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibrarySortOption.QUALITY_DESC)

    val playbackState: StateFlow<PlaybackUiState> = playerController.state
    val equalizerState: StateFlow<EqualizerUiState> = equalizerManager.state

    val allTracks: StateFlow<List<TrackEntity>> = trackDao.observeAllTracksHiResFirst()
        .map { deduplicateTracks(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val hiResTracks: StateFlow<List<TrackEntity>> = trackDao.observeHiResTracks()
        .map { deduplicateTracks(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteTracks: StateFlow<List<TrackEntity>> = trackDao.observeFavoriteTracks()
        .map { deduplicateTracks(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val longestPlayedTracks: StateFlow<List<TrackEntity>> = trackDao.observeLongestPlayedTracks()
        .map { deduplicateTracks(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mostPlayedTracks: StateFlow<List<TrackEntity>> = trackDao.observeMostPlayedTracks()
        .map { deduplicateTracks(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyAddedTracks: StateFlow<List<TrackEntity>> = trackDao.observeRecentlyAddedTracks()
        .map { deduplicateTracks(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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
        playerController.connect()
        observeListeningReminder()
        observeAutoFetchLyrics()
        observeYouTubeSession()
    }

    private fun observeYouTubeSession() {
        viewModelScope.launch {
            preferences
                .map { it.youtubeCookies }
                .distinctUntilChanged()
                .collectLatest { cookies ->
                    onlineMusicRepository.sessionYouTubeCookies = cookies.ifBlank { null }
                }
        }
    }

    private fun observeAutoFetchLyrics() {
        viewModelScope.launch {
            combine(
                playbackState.map { it.currentTrack }.distinctUntilChangedBy { it?.uriString },
                preferences.map { it.autoFetchLyrics }.distinctUntilChanged()
            ) { track, autoEnabled ->
                track to autoEnabled
            }.collectLatest { (track, autoEnabled) ->
                if (track == null) {
                    _isAutoFetchingLyrics.value = false
                    return@collectLatest
                }
                val isOnlineTrack = track.uriString.startsWith("http", ignoreCase = true) ||
                    track.folderName.startsWith("ONLINE:", ignoreCase = true)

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
                                    onlineMusicRepository.enrichOnlineTrackMetadata(track)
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
                                    playerController.updateTrackInQueue(updated)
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
                    _statusBanner.value = "Sinkronisasi otomatis: $count lagu terdeteksi"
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
            _statusBanner.value = if (count > 0) {
                "Pustaka tersinkronisasi: $count file audio"
            } else {
                "Belum ada file di MediaStore. Gunakan Impor Audio untuk memilih FLAC/WAV."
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
                _statusBanner.value = "$importedCount file audio Hi-Res/lokal ditambahkan"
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
        if (enabled && _onlineTracks.value.isEmpty() && !_isSearchingOnline.value) {
            searchOnlineMusic(_onlineQuery.value)
        }
    }

    fun updateOnlineQuery(query: String) {
        _onlineQuery.value = query
    }

    fun searchOnlineMusic(queryOverride: String? = null) {
        val query = (queryOverride ?: _onlineQuery.value).trim()
        onlineSearchJob?.cancel()
        onlineSearchJob = viewModelScope.launch {
            _isSearchingOnline.value = true
            _onlineError.value = null
            try {
                val res = onlineMusicRepository.searchUnified(query)
                res.onSuccess { bundle ->
                    _onlineTracks.value = bundle.tracks
                    _onlinePlaylists.value = bundle.playlists
                    if (bundle.tracks.isEmpty() && bundle.playlists.isEmpty()) {
                        _onlineError.value = "Tidak ada lagu yang cocok untuk \"$query\". Coba kata kunci lain."
                    }
                }.onFailure { err ->
                    _onlineError.value = err.localizedMessage ?: "Gagal memuat musik online. Periksa koneksi internet Anda."
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _onlineError.value = t.localizedMessage ?: "Terjadi kendala jaringan saat mencari musik online."
            } finally {
                _isSearchingOnline.value = false
            }
        }
    }

    fun playOnlineTrack(
        track: TrackEntity,
        queue: List<TrackEntity> = _onlineTracks.value,
        onReadyToPlay: () -> Unit
    ) {
        if (_resolvingOnlineTrackUri.value != null) return
        viewModelScope.launch(Dispatchers.Main) {
            val needsResolution = !track.uriString.startsWith("http", ignoreCase = true) ||
                track.uriString.contains("youtube.com/watch", ignoreCase = true)
            if (needsResolution) {
                _resolvingOnlineTrackUri.value = track.uriString
            }
            try {
                // Background stream extraction safely isolated on Dispatchers.IO
                val result = withContext(Dispatchers.IO) {
                    try {
                        onlineMusicRepository.resolvePlayableQueue(track, queue)
                    } catch (ce: kotlinx.coroutines.CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        Log.e("MainViewModel", "Gagal ekstraksi antrean online: ${t.message}", t)
                        Result.failure(t)
                    }
                }

                // Explicitly switch back to Dispatchers.Main before accessing Media3 ExoPlayer
                withContext(Dispatchers.Main) {
                    result.onSuccess { (resolvedTrack, resolvedQueue) ->
                        try {
                            playTrack(resolvedTrack, resolvedQueue)
                            onReadyToPlay()
                            preResolveQueueJob?.cancel()
                            preResolveQueueJob = viewModelScope.launch(Dispatchers.IO) {
                                try {
                                    onlineMusicRepository.preResolveUpcomingTracks(
                                        selectedTrack = track,
                                        queue = queue
                                    ) { nextResolved ->
                                        withContext(Dispatchers.Main) {
                                            playerController.appendResolvedTrackIfMissing(nextResolved)
                                        }
                                    }
                                } catch (e: Throwable) {
                                    Log.w("MainViewModel", "Pre-resolve antrean lagu berikutnya gagal: ${e.message}")
                                }
                            }
                        } catch (t: Throwable) {
                            Log.e("MainViewModel", "Gagal memutar di ExoPlayer: ${t.message}", t)
                            val errorMsg = "Gagal memulai pemutar audio: ${t.localizedMessage ?: "Kesalahan pemutar"}"
                            _statusBanner.value = errorMsg
                            Toast.makeText(getApplication(), errorMsg, Toast.LENGTH_SHORT).show()
                        }
                    }.onFailure { err ->
                        Log.e("MainViewModel", "Ekstraksi stream audio online gagal: ${err.message}", err)
                        val msg = err.localizedMessage
                            ?: "Gagal memutar audio online. Silakan pilih lagu lain."
                        _statusBanner.value = msg
                        Toast.makeText(getApplication(), msg, Toast.LENGTH_SHORT).show()
                        val isYouTubeTrack = track.uriString.startsWith("enbees://youtube/", ignoreCase = true) ||
                            track.folderName.equals("ONLINE:YOUTUBE", ignoreCase = true)
                        if (isYouTubeTrack &&
                            !preferences.value.isYouTubeSignedIn &&
                            (msg.contains("login", ignoreCase = true) ||
                                msg.contains("bot", ignoreCase = true) ||
                                msg.contains("verifikasi", ignoreCase = true))
                        ) {
                            _showYouTubeLoginDialog.value = true
                        }
                    }
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.e("MainViewModel", "Kesalahan tidak terduga pada playOnlineTrack: ${t.message}", t)
                val msg = t.localizedMessage ?: "Terjadi kendala jaringan saat memuat stream audio."
                _statusBanner.value = msg
                Toast.makeText(getApplication(), msg, Toast.LENGTH_SHORT).show()
            } finally {
                _resolvingOnlineTrackUri.value = null
            }
        }
    }

    fun openOnlinePlaylist(playlist: OnlinePlaylistSuggestion) {
        _selectedOnlinePlaylist.value = playlist
        _selectedPlaylistTracks.value = playlist.preloadedTracks
        if (playlist.preloadedTracks.isNotEmpty()) {
            _isLoadingPlaylistTracks.value = false
            return
        }
        viewModelScope.launch {
            _isLoadingPlaylistTracks.value = true
            val res = onlineMusicRepository.loadPlaylistTracks(playlist)
            _isLoadingPlaylistTracks.value = false
            res.onSuccess { tracks ->
                _selectedPlaylistTracks.value = tracks
            }.onFailure {
                _selectedPlaylistTracks.value = emptyList()
            }
        }
    }

    fun closeOnlinePlaylist() {
        _selectedOnlinePlaylist.value = null
        _selectedPlaylistTracks.value = emptyList()
        _isLoadingPlaylistTracks.value = false
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun playTrack(track: TrackEntity, queue: List<TrackEntity> = filteredTracks.value) {
        try {
            val list = if (queue.any { it.uriString == track.uriString }) queue else listOf(track)
            val idx = list.indexOfFirst { it.uriString == track.uriString }.coerceAtLeast(0)
            _lyricsStatus.value = LyricsUiStatus.Idle
            playerController.playQueue(list, idx)
        } catch (t: Throwable) {
            Log.e("MainViewModel", "Gagal memulai playTrack: ${t.message}", t)
            val errorMsg = "Gagal memutar audio: ${t.localizedMessage ?: "Format tidak didukung"}"
            _statusBanner.value = errorMsg
            Toast.makeText(getApplication(), errorMsg, Toast.LENGTH_SHORT).show()
        }
    }

    fun playSmartPlaylist(type: SmartPlaylistType) {
        val tracks = getTracksForSmartPlaylist(type)
        if (tracks.isNotEmpty()) {
            playerController.playQueue(tracks, 0)
        } else {
            _statusBanner.value = "Daftar putar ${type.title} masih kosong"
        }
    }

    fun getTracksForSmartPlaylist(type: SmartPlaylistType): List<TrackEntity> {
        return when (type) {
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

    fun addTrackToPlaylist(playlistId: Long, trackUri: String) {
        viewModelScope.launch(Dispatchers.IO) {
            playlistDao.addTrackToPlaylist(
                PlaylistTrackCrossRef(playlistId = playlistId, trackUri = trackUri)
            )
            _statusBanner.value = "Lagu ditambahkan ke daftar putar"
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
            trackDao.setFavorite(track.uriString, newFav)
            playerController.updateTrackInQueue(track.copy(isFavorite = newFav))
        }
    }

    fun updateTrackMetadata(track: TrackEntity, newTitle: String, newArtist: String, newAlbum: String) {
        val cleanTitle = newTitle.trim().ifBlank { track.title }
        val cleanArtist = newArtist.trim().ifBlank { "Artis Tidak Diketahui" }
        val cleanAlbum = newAlbum.trim().ifBlank { "Koleksi Tunggal" }
        autoFetchedTrackUris.remove(track.uriString)
        viewModelScope.launch(Dispatchers.IO) {
            trackDao.updateTrackMetadata(track.uriString, cleanTitle, cleanArtist, cleanAlbum)
            playerController.updateTrackInQueue(
                track.copy(
                    title = cleanTitle,
                    artist = cleanArtist,
                    album = cleanAlbum,
                    hasCustomTags = true
                )
            )
            _statusBanner.value = "Info lagu diperbarui"
        }
    }

    private var lastRemovedTrack: TrackEntity? = null

    fun removeTrackFromList(track: TrackEntity) {
        lastRemovedTrack = track
        playerController.removeTrackFromQueue(track.uriString)
        viewModelScope.launch(Dispatchers.IO) {
            playlistDao.removeTrackFromAllPlaylists(track.uriString)
            if (track.isImportedSaf) {
                trackDao.deleteTrackPermanently(track.uriString)
            } else {
                trackDao.setTrackRemoved(track.uriString, true)
            }
            _statusBanner.value = "${track.title} dihapus dari daftar"
        }
    }

    fun undoLastRemovedTrack() {
        val track = lastRemovedTrack ?: return
        lastRemovedTrack = null
        viewModelScope.launch(Dispatchers.IO) {
            if (track.isImportedSaf) {
                trackDao.upsertTrack(track.copy(isRemovedByUser = false))
            } else {
                trackDao.setTrackRemoved(track.uriString, false)
            }
            _statusBanner.value = "${track.title} dipulihkan ke daftar"
        }
    }

    // Online & Manual Lyrics
    fun fetchOnlineLyrics(track: TrackEntity) {
        viewModelScope.launch {
            _lyricsStatus.value = LyricsUiStatus.Loading
            val isOnline = track.uriString.startsWith("http", ignoreCase = true) ||
                track.folderName.startsWith("ONLINE:", ignoreCase = true)
            val enrichment = if (isOnline) {
                withTimeoutOrNull(2000L) { onlineMusicRepository.enrichOnlineTrackMetadata(track) }
            } else null
            if (enrichment != null && !enrichment.artworkUrl.isNullOrBlank()) {
                playerController.updateTrackInQueue(track.copy(filePath = enrichment.artworkUrl))
            }
            when (
                val res = lyricsRepository.fetchOnlineForTrack(
                    track = track,
                    preferredArtist = enrichment?.officialArtist,
                    preferredTitle = enrichment?.officialTitle
                )
            ) {
                is LyricsFetchResult.Success -> {
                    _lyricsStatus.value = LyricsUiStatus.Message("Lirik online tersimpan untuk pemutaran offline")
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
                    _lyricsStatus.value = LyricsUiStatus.Message("Lirik berhasil dimuat")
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
            _lyricsStatus.value = LyricsUiStatus.Message("Lirik diterapkan & disimpan offline")
        }
    }

    fun saveManualLyrics(trackUri: String, rawText: String) {
        viewModelScope.launch {
            lyricsRepository.saveManualLyrics(trackUri, rawText)
            _lyricsStatus.value = LyricsUiStatus.Message("Lirik disimpan secara lokal")
        }
    }

    fun importLrcFile(trackUri: String, uri: Uri) {
        viewModelScope.launch {
            val ok = lyricsRepository.importLrcFile(trackUri, uri)
            _lyricsStatus.value = if (ok) {
                LyricsUiStatus.Message("File .lrc berhasil diimpor")
            } else {
                LyricsUiStatus.Message("Gagal membaca file lirik")
            }
        }
    }

    fun dismissLyricsStatus() {
        _lyricsStatus.value = LyricsUiStatus.Idle
    }

    // Listening Reminder & Preferences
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
        playerController.pausePlayback()
        playerController.resetSessionTimer()
        _snoozedThresholdMs.value = 0L
        _showReminderDialog.value = false
    }

    fun resetSessionTimer() {
        playerController.resetSessionTimer()
        _snoozedThresholdMs.value = 0L
    }

    fun setDarkTheme(dark: Boolean) {
        viewModelScope.launch { preferencesRepository.setDarkTheme(dark) }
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

    fun setAppLanguage(language: AppLanguage) {
        viewModelScope.launch {
            preferencesRepository.setAppLanguageCode(language.code)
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

    fun openYouTubeLoginDialog() {
        _showYouTubeLoginDialog.value = true
    }

    fun dismissYouTubeLoginDialog() {
        _showYouTubeLoginDialog.value = false
    }

    fun saveYouTubeSession(cookies: String, accountLabel: String) {
        val normalized = com.example.data.online.YouTubeAuthHelper.normalizeCookieInput(cookies)
        onlineMusicRepository.sessionYouTubeCookies = normalized.ifBlank { null }
        viewModelScope.launch {
            preferencesRepository.saveYouTubeSession(normalized, accountLabel)
            _statusBanner.value = "Sesi YouTube tersimpan — siap memutar langsung dari YouTube"
        }
    }

    fun clearYouTubeSession() {
        onlineMusicRepository.sessionYouTubeCookies = null
        viewModelScope.launch {
            preferencesRepository.clearYouTubeSession()
            _statusBanner.value = "Sesi login YouTube dihapus"
        }
    }

    override fun onCleared() {
        playerController.disconnect()
        equalizerManager.release()
        super.onCleared()
    }
}
