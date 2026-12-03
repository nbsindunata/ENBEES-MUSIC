package com.example.ui

import android.app.Application
import android.net.Uri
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
import com.example.data.scanner.MusicLibraryScanner
import com.example.player.AurumPlayerController
import com.example.player.EqualizerManager
import com.example.player.EqualizerUiState
import com.example.player.PlaybackUiState
import com.example.ui.i18n.AppLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LibraryFilterTab(val label: String) {
    ALL("Semua"),
    HIRES("Hi-Res"),
    ALBUMS("Album"),
    ARTISTS("Artis"),
    FOLDERS("Folder")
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

    private val _lyricsStatus = MutableStateFlow<LyricsUiStatus>(LyricsUiStatus.Idle)
    val lyricsStatus: StateFlow<LyricsUiStatus> = _lyricsStatus.asStateFlow()

    private val _snoozedThresholdMs = MutableStateFlow(0L)
    private val _showReminderDialog = MutableStateFlow(false)
    val showReminderDialog: StateFlow<Boolean> = _showReminderDialog.asStateFlow()

    private val _updateCheckStatus = MutableStateFlow<UpdateCheckStatus>(UpdateCheckStatus.Idle)
    val updateCheckStatus: StateFlow<UpdateCheckStatus> = _updateCheckStatus.asStateFlow()

    val preferences: StateFlow<UserAudioPreferences> = preferencesRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserAudioPreferences())

    val playbackState: StateFlow<PlaybackUiState> = playerController.state
    val equalizerState: StateFlow<EqualizerUiState> = equalizerManager.state

    val allTracks: StateFlow<List<TrackEntity>> = trackDao.observeAllTracksHiResFirst()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val hiResTracks: StateFlow<List<TrackEntity>> = trackDao.observeHiResTracks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteTracks: StateFlow<List<TrackEntity>> = trackDao.observeFavoriteTracks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val longestPlayedTracks: StateFlow<List<TrackEntity>> = trackDao.observeLongestPlayedTracks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mostPlayedTracks: StateFlow<List<TrackEntity>> = trackDao.observeMostPlayedTracks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyAddedTracks: StateFlow<List<TrackEntity>> = trackDao.observeRecentlyAddedTracks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredTracks: StateFlow<List<TrackEntity>> = combine(
        allTracks,
        hiResTracks,
        _searchQuery,
        _selectedLibraryTab,
        preferences
    ) { all, hires, query, tab, prefs ->
        val base = when (tab) {
            LibraryFilterTab.HIRES -> hires
            else -> if (prefs.prioritizeHiResSort) all else all.sortedBy { it.title.lowercase() }
        }
        val q = query.trim().lowercase()
        if (q.isEmpty()) base else base.filter {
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

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun playTrack(track: TrackEntity, queue: List<TrackEntity> = filteredTracks.value) {
        val list = if (queue.any { it.uriString == track.uriString }) queue else listOf(track)
        val idx = list.indexOfFirst { it.uriString == track.uriString }.coerceAtLeast(0)
        _lyricsStatus.value = LyricsUiStatus.Idle
        playerController.playQueue(list, idx)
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
            when (val res = lyricsRepository.fetchOnlineForTrack(track)) {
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

    fun setPrioritizeHiResSort(prioritize: Boolean) {
        viewModelScope.launch { preferencesRepository.setPrioritizeHiResSort(prioritize) }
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

    override fun onCleared() {
        playerController.disconnect()
        equalizerManager.release()
        super.onCleared()
    }
}
