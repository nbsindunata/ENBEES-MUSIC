package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.local.TrackEntity
import com.example.ui.components.AddToPlaylistDialog
import com.example.ui.components.AudioDetailsDialog
import com.example.ui.components.ConfirmRemoveTrackDialog
import com.example.ui.components.EditTrackTagsDialog
import com.example.ui.components.ListeningReminderDialog
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.YouTubeLoginDialog
import com.example.ui.i18n.AppLanguage
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.i18n.stringsFor
import com.example.ui.screens.EqualizerScreen
import com.example.ui.screens.InsightsScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.PlaylistsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AppThemeOption
import com.example.ui.theme.AurumAudioTheme
import com.example.ui.theme.LocalAurumAccents

private data class AurumNavItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private object AurumRoutes {
    const val LIBRARY = "library"
    const val PLAYLISTS = "playlists"
    const val EQUALIZER = "equalizer"
    const val INSIGHTS = "insights"
    const val SETTINGS = "settings"
}

@Composable
fun AurumApp(viewModel: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val currentLanguage = remember(preferences.appLanguageCode) {
        AppLanguage.fromCode(preferences.appLanguageCode)
    }
    val activeTheme = remember(preferences.selectedThemeId, preferences.darkTheme) {
        AppThemeOption.fromKey(preferences.selectedThemeId, preferences.darkTheme)
    }
    val localizedStrings = remember(currentLanguage) { stringsFor(currentLanguage) }

    CompositionLocalProvider(LocalAppStrings provides localizedStrings) {
    AurumAudioTheme(themeOption = activeTheme, darkTheme = activeTheme.isDark) {
        val strings = LocalAppStrings.current
        val navController = rememberNavController()
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = navBackStackEntry?.destination?.route ?: AurumRoutes.LIBRARY

        val accents = LocalAurumAccents.current
        val snackbarHostState = remember { SnackbarHostState() }

        val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
        val eqState by viewModel.equalizerState.collectAsStateWithLifecycle()
        val eqPresets by viewModel.eqPresets.collectAsStateWithLifecycle()
        val filteredTracks by viewModel.filteredTracks.collectAsStateWithLifecycle()
        val hiResTracks by viewModel.hiResTracks.collectAsStateWithLifecycle()
        val hasAudioPermission by viewModel.hasAudioPermission.collectAsStateWithLifecycle()
        val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
        val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
        val selectedLibraryTab by viewModel.selectedLibraryTab.collectAsStateWithLifecycle()
        val customPlaylists by viewModel.customPlaylists.collectAsStateWithLifecycle()
        val longestPlayed by viewModel.longestPlayedTracks.collectAsStateWithLifecycle()
        val todayListenedMs by viewModel.todayListenedMs.collectAsStateWithLifecycle()
        val totalAllTimeMs by viewModel.totalAllTimePlayedMs.collectAsStateWithLifecycle()
        val recentDays by viewModel.recentDailyListening.collectAsStateWithLifecycle()
        val currentLyrics by viewModel.currentLyrics.collectAsStateWithLifecycle()
        val lyricsStatus by viewModel.lyricsStatus.collectAsStateWithLifecycle()
        val isAutoFetchingLyrics by viewModel.isAutoFetchingLyrics.collectAsStateWithLifecycle()
        val currentSortOption by viewModel.currentSortOption.collectAsStateWithLifecycle()
        val isOnlineMode by viewModel.isOnlineMode.collectAsStateWithLifecycle()
        val onlineQuery by viewModel.onlineQuery.collectAsStateWithLifecycle()
        val onlineTracks by viewModel.onlineTracks.collectAsStateWithLifecycle()
        val onlinePlaylists by viewModel.onlinePlaylists.collectAsStateWithLifecycle()
        val resolvingOnlineTrackUri by viewModel.resolvingOnlineTrackUri.collectAsStateWithLifecycle()
        val selectedOnlinePlaylist by viewModel.selectedOnlinePlaylist.collectAsStateWithLifecycle()
        val selectedPlaylistTracks by viewModel.selectedPlaylistTracks.collectAsStateWithLifecycle()
        val isLoadingPlaylistTracks by viewModel.isLoadingPlaylistTracks.collectAsStateWithLifecycle()
        val isSearchingOnline by viewModel.isSearchingOnline.collectAsStateWithLifecycle()
        val onlineError by viewModel.onlineError.collectAsStateWithLifecycle()
        val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
        val showReminderDialog by viewModel.showReminderDialog.collectAsStateWithLifecycle()
        val updateCheckStatus by viewModel.updateCheckStatus.collectAsStateWithLifecycle()
        val showYouTubeLoginDialog by viewModel.showYouTubeLoginDialog.collectAsStateWithLifecycle()

        var showNowPlaying by remember { mutableStateOf(false) }
        var trackForPlaylistDialog by remember { mutableStateOf<TrackEntity?>(null) }
        var trackForDetailsDialog by remember { mutableStateOf<TrackEntity?>(null) }
        var trackForEditTagsDialog by remember { mutableStateOf<TrackEntity?>(null) }
        var trackForRemoveDialog by remember { mutableStateOf<TrackEntity?>(null) }

        val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

        val permissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions()
        ) { results ->
            val granted = results[audioPermission] == true
            viewModel.onPermissionStatusChanged(granted)
        }

        val safAudioLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenMultipleDocuments()
        ) { uris ->
            if (uris.isNotEmpty()) {
                viewModel.importAudioFiles(uris)
            }
        }

        val safLrcLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri ->
            val trackUri = playbackState.currentTrack?.uriString
            if (uri != null && trackUri != null) {
                viewModel.importLrcFile(trackUri, uri)
            }
        }

        LaunchedEffect(Unit) {
            val isGranted = ContextCompat.checkSelfPermission(
                context,
                audioPermission
            ) == PackageManager.PERMISSION_GRANTED
            viewModel.onPermissionStatusChanged(isGranted)
            if (!isGranted) {
                val toRequest = buildList {
                    add(audioPermission)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        add(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }.toTypedArray()
                permissionLauncher.launch(toRequest)
            }
        }

        LaunchedEffect(statusBanner) {
            val msg = statusBanner
            if (msg != null) {
                val isUndo = msg.contains("dihapus dari daftar")
                val isYouTubeSessionPrompt = msg.contains("Sesi YouTube", ignoreCase = true) ||
                    msg.contains("Login YouTube", ignoreCase = true)
                val res = snackbarHostState.showSnackbar(
                    message = msg,
                    actionLabel = when {
                        isUndo -> strings.undo
                        isYouTubeSessionPrompt -> "Kelola Sesi"
                        else -> null
                    }
                )
                if (res == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                    when {
                        isUndo -> viewModel.undoLastRemovedTrack()
                        isYouTubeSessionPrompt -> viewModel.openYouTubeLoginDialog()
                    }
                }
                viewModel.clearStatusBanner()
            }
        }

        LaunchedEffect(playbackState.errorMessage) {
            val err = playbackState.errorMessage
            if (err != null) {
                snackbarHostState.showSnackbar(err)
                viewModel.playerController.clearError()
            }
        }

        val navItems = remember(strings) {
            listOf(
                AurumNavItem(AurumRoutes.LIBRARY, strings.navLibrary, Icons.Filled.LibraryMusic, Icons.Outlined.LibraryMusic),
                AurumNavItem(AurumRoutes.PLAYLISTS, strings.navPlaylists, Icons.Filled.QueueMusic, Icons.Outlined.QueueMusic),
                AurumNavItem(AurumRoutes.EQUALIZER, strings.navEqualizer, Icons.Filled.Equalizer, Icons.Outlined.Equalizer),
                AurumNavItem(AurumRoutes.INSIGHTS, strings.navInsights, Icons.Filled.Insights, Icons.Outlined.Insights),
                AurumNavItem(AurumRoutes.SETTINGS, strings.navSettings, Icons.Filled.Settings, Icons.Outlined.Settings)
            )
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                contentWindowInsets = WindowInsets.safeDrawing,
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = {
                    SnackbarHost(hostState = snackbarHostState) { data ->
                        androidx.compose.material3.Snackbar(
                            snackbarData = data,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            actionColor = accents.goldAccent,
                            dismissActionContentColor = accents.goldSoft
                        )
                    }
                },
                bottomBar = {
                    if (!useNavigationRail && !showNowPlaying) {
                        Column {
                            val currentTrack = playbackState.currentTrack
                            if (currentTrack != null) {
                                MiniPlayerBar(
                                    track = currentTrack,
                                    isPlaying = playbackState.isPlaying,
                                    positionMs = playbackState.positionMs,
                                    durationMs = playbackState.durationMs,
                                    onOpenNowPlaying = { showNowPlaying = true },
                                    onTogglePlayPause = { viewModel.playerController.togglePlayPause() },
                                    onSkipNext = { viewModel.playerController.skipNext() }
                                )
                            }
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface,
                                tonalElevation = 4.dp
                            ) {
                                navItems.forEach { item ->
                                    val selected = currentRoute == item.route
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = {
                                            navController.navigate(item.route) {
                                                popUpTo(AurumRoutes.LIBRARY) { saveState = true }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                                contentDescription = item.label
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = item.label,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                            selectedTextColor = accents.goldSoft,
                                            indicatorColor = accents.goldAccent,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        modifier = Modifier.testTag("nav_${item.route}")
                                    )
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavigationRail && !showNowPlaying) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxHeight()
                        ) {
                            navItems.forEach { item ->
                                val selected = currentRoute == item.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(item.route) {
                                            popUpTo(AurumRoutes.LIBRARY) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = item.label
                                        )
                                    },
                                    label = { Text(item.label) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                        selectedTextColor = accents.goldSoft,
                                        indicatorColor = accents.goldAccent
                                    ),
                                    modifier = Modifier.testTag("nav_rail_${item.route}")
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        NavHost(
                            navController = navController,
                            startDestination = AurumRoutes.LIBRARY
                        ) {
                            composable(AurumRoutes.LIBRARY) {
                                LibraryScreen(
                                    tracks = filteredTracks,
                                    hiResCount = hiResTracks.size,
                                    currentTrackUri = playbackState.currentTrack?.uriString,
                                    isPlaying = playbackState.isPlaying,
                                    hasAudioPermission = hasAudioPermission,
                                    isSyncing = isSyncing,
                                    searchQuery = searchQuery,
                                    selectedTab = selectedLibraryTab,
                                    sortOption = currentSortOption,
                                    prioritizeHiResSort = preferences.prioritizeHiResSort,
                                    sessionListenedMs = playbackState.sessionListenedMs,
                                    onSearchQueryChange = viewModel::updateSearchQuery,
                                    onSelectTab = viewModel::selectLibraryTab,
                                    onSelectSortOption = viewModel::setLibrarySortOption,
                                    onTogglePrioritizeHiRes = viewModel::setPrioritizeHiResSort,
                                    onRequestAudioPermission = {
                                        val toRequest = buildList {
                                            add(audioPermission)
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                add(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                        }.toTypedArray()
                                        permissionLauncher.launch(toRequest)
                                    },
                                    onSyncLibrary = viewModel::syncLibrary,
                                    onImportAudioFiles = {
                                        safAudioLauncher.launch(arrayOf("audio/*"))
                                    },
                                    onPlayTrack = { track, queue ->
                                        viewModel.playTrack(track, queue)
                                        showNowPlaying = true
                                    },
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onAddToPlaylist = { trackForPlaylistDialog = it },
                                    onShowDetails = { trackForDetailsDialog = it },
                                    onEditTags = { trackForEditTagsDialog = it },
                                    onRemoveTrack = { trackForRemoveDialog = it },
                                    onOpenInsights = {
                                        navController.navigate(AurumRoutes.INSIGHTS) {
                                            popUpTo(AurumRoutes.LIBRARY) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    isOnlineMode = isOnlineMode,
                                    onlineQuery = onlineQuery,
                                    onlineTracks = onlineTracks,
                                    onlinePlaylists = onlinePlaylists,
                                    resolvingOnlineTrackUri = resolvingOnlineTrackUri,
                                    selectedOnlinePlaylist = selectedOnlinePlaylist,
                                    selectedPlaylistTracks = selectedPlaylistTracks,
                                    isLoadingPlaylistTracks = isLoadingPlaylistTracks,
                                    isSearchingOnline = isSearchingOnline,
                                    onlineError = onlineError,
                                    isYouTubeSignedIn = preferences.isYouTubeSignedIn,
                                    onSetOnlineMode = viewModel::setOnlineMode,
                                    onOnlineQueryChange = viewModel::updateOnlineQuery,
                                    onSearchOnline = { viewModel.searchOnlineMusic() },
                                    onPlayOnlineTrack = { track, queue ->
                                        try {
                                            viewModel.playOnlineTrack(track, queue) {
                                                viewModel.closeOnlinePlaylist()
                                                showNowPlaying = true
                                            }
                                        } catch (t: Throwable) {
                                            Log.e("AurumApp", "Gagal memanggil playOnlineTrack: ${t.message}", t)
                                            Toast.makeText(context, "Gagal memutar lagu: ${t.localizedMessage ?: "Terjadi kesalahan"}", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    onOpenOnlinePlaylist = viewModel::openOnlinePlaylist,
                                    onCloseOnlinePlaylist = viewModel::closeOnlinePlaylist,
                                    onOpenYouTubeLogin = viewModel::openYouTubeLoginDialog
                                )
                            }

                            composable(AurumRoutes.PLAYLISTS) {
                                PlaylistsScreen(
                                    viewModel = viewModel,
                                    currentTrackUri = playbackState.currentTrack?.uriString,
                                    isPlaying = playbackState.isPlaying,
                                    onPlayTrack = { track, queue ->
                                        viewModel.playTrack(track, queue)
                                        showNowPlaying = true
                                    },
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onAddToPlaylist = { trackForPlaylistDialog = it },
                                    onShowDetails = { trackForDetailsDialog = it },
                                    onEditTags = { trackForEditTagsDialog = it }
                                )
                            }

                            composable(AurumRoutes.EQUALIZER) {
                                EqualizerScreen(
                                    eqState = eqState,
                                    presets = eqPresets,
                                    onToggleEnabled = viewModel.equalizerManager::setEqEnabled,
                                    onToggleBitPerfect = viewModel.equalizerManager::setBitPerfectMode,
                                    onUpdateBandGain = viewModel.equalizerManager::updateBandGain,
                                    onSetBassBoost = viewModel.equalizerManager::setBassBoost,
                                    onSetVirtualizer = viewModel.equalizerManager::setVirtualizer,
                                    onSetPreAmp = viewModel.equalizerManager::setPreAmp,
                                    onApplyPreset = viewModel.equalizerManager::applyPreset,
                                    onSaveCustomPreset = viewModel.equalizerManager::saveCurrentAsPreset,
                                    onDeleteCustomPreset = viewModel.equalizerManager::deleteCustomPreset
                                )
                            }

                            composable(AurumRoutes.INSIGHTS) {
                                InsightsScreen(
                                    sessionListenedMs = playbackState.sessionListenedMs,
                                    todayListenedMs = todayListenedMs,
                                    totalAllTimeMs = totalAllTimeMs,
                                    reminderMinutes = preferences.reminderMinutes,
                                    recentDays = recentDays,
                                    longestPlayedTracks = longestPlayed,
                                    onSetReminderMinutes = viewModel::setReminderMinutes,
                                    onResetSessionTimer = viewModel::resetSessionTimer,
                                    onPlayTrack = { track, queue ->
                                        viewModel.playTrack(track, queue)
                                        showNowPlaying = true
                                    }
                                )
                            }

                            composable(AurumRoutes.SETTINGS) {
                                SettingsScreen(
                                    preferences = preferences,
                                    activeTheme = activeTheme,
                                    updateCheckStatus = updateCheckStatus,
                                    onSelectTheme = viewModel::setSelectedTheme,
                                    onSelectLanguage = viewModel::setAppLanguage,
                                    onTogglePrioritizeHiRes = viewModel::setPrioritizeHiResSort,
                                    onToggleAutoFetchLyrics = viewModel::setAutoFetchLyrics,
                                    onSelectUpdateChannel = viewModel::setUpdateChannel,
                                    onToggleAutoCheckUpdates = viewModel::setAutoCheckUpdates,
                                    onCheckForUpdates = viewModel::checkForUpdates,
                                    onOpenYouTubeLogin = viewModel::openYouTubeLoginDialog,
                                    onClearYouTubeSession = viewModel::clearYouTubeSession
                                )
                            }
                        }

                        if (useNavigationRail && playbackState.currentTrack != null && !showNowPlaying) {
                            MiniPlayerBar(
                                track = playbackState.currentTrack!!,
                                isPlaying = playbackState.isPlaying,
                                positionMs = playbackState.positionMs,
                                durationMs = playbackState.durationMs,
                                onOpenNowPlaying = { showNowPlaying = true },
                                onTogglePlayPause = { viewModel.playerController.togglePlayPause() },
                                onSkipNext = { viewModel.playerController.skipNext() },
                                modifier = Modifier.align(Alignment.BottomCenter)
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = showNowPlaying && playbackState.currentTrack != null,
                enter = slideInVertically(initialOffsetY = { it }),
                exit = slideOutVertically(targetOffsetY = { it })
            ) {
                NowPlayingScreen(
                    playbackState = playbackState,
                    equalizerState = eqState,
                    lyrics = currentLyrics,
                    lyricsStatus = lyricsStatus,
                    isAutoFetchingLyrics = isAutoFetchingLyrics,
                    onClose = { showNowPlaying = false },
                    onTogglePlayPause = { viewModel.playerController.togglePlayPause() },
                    onSkipNext = { viewModel.playerController.skipNext() },
                    onSkipPrevious = { viewModel.playerController.skipPrevious() },
                    onSeekTo = { viewModel.playerController.seekTo(it) },
                    onToggleShuffle = { viewModel.playerController.toggleShuffle() },
                    onCycleRepeat = { viewModel.playerController.cycleRepeatMode() },
                    onToggleFavorite = viewModel::toggleFavorite,
                    onAddToPlaylist = { trackForPlaylistDialog = it },
                    onOpenEqualizer = {
                        showNowPlaying = false
                        navController.navigate(AurumRoutes.EQUALIZER) {
                            popUpTo(AurumRoutes.LIBRARY) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onFetchOnlineLyrics = viewModel::fetchOnlineLyrics,
                    onSearchOnlineLyrics = viewModel::searchOnlineLyrics,
                    onApplyLyricCandidate = viewModel::applyLyricCandidate,
                    onSaveManualLyrics = viewModel::saveManualLyrics,
                    onImportLrcFile = { safLrcLauncher.launch(arrayOf("*/*")) },
                    onDismissLyricsStatus = viewModel::dismissLyricsStatus,
                    onSetSleepTimer = { viewModel.playerController.setSleepTimerMinutes(it) }
                )
            }
        }

        if (showReminderDialog) {
            ListeningReminderDialog(
                sessionMs = playbackState.sessionListenedMs,
                reminderMinutes = preferences.reminderMinutes,
                onPauseAndRest = viewModel::pauseAndResetReminder,
                onContinueListening = viewModel::snoozeReminderAndContinue
            )
        }

        trackForPlaylistDialog?.let { targetTrack ->
            AddToPlaylistDialog(
                track = targetTrack,
                playlists = customPlaylists,
                onSelectPlaylist = { pl ->
                    viewModel.addTrackToPlaylist(pl.id, targetTrack.uriString)
                    trackForPlaylistDialog = null
                },
                onCreateNewPlaylist = { name ->
                    viewModel.createPlaylist(name)
                },
                onDismiss = { trackForPlaylistDialog = null }
            )
        }

        trackForDetailsDialog?.let { targetTrack ->
            AudioDetailsDialog(
                track = targetTrack,
                onDismiss = { trackForDetailsDialog = null }
            )
        }

        trackForEditTagsDialog?.let { targetTrack ->
            EditTrackTagsDialog(
                track = targetTrack,
                onSave = { newTitle, newArtist, newAlbum ->
                    viewModel.updateTrackMetadata(targetTrack, newTitle, newArtist, newAlbum)
                    trackForEditTagsDialog = null
                },
                onDismiss = { trackForEditTagsDialog = null }
            )
        }

        trackForRemoveDialog?.let { targetTrack ->
            ConfirmRemoveTrackDialog(
                track = targetTrack,
                onConfirm = {
                    viewModel.removeTrackFromList(targetTrack)
                    trackForRemoveDialog = null
                },
                onDismiss = { trackForRemoveDialog = null }
            )
        }

        if (showYouTubeLoginDialog) {
            YouTubeLoginDialog(
                isSignedIn = preferences.isYouTubeSignedIn,
                currentAccountLabel = preferences.youtubeAccountLabel,
                onSaveSession = viewModel::saveYouTubeSession,
                onClearSession = viewModel::clearYouTubeSession,
                onDismiss = viewModel::dismissYouTubeLoginDialog
            )
        }
    }
    }
}
