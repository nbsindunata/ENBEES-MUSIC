package com.example.ui

import com.example.R

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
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
import com.example.ui.components.EnbeesBrandLogo
import com.example.ui.components.EnbeesIcons
import com.example.ui.components.LocalTrackArtworkLoader
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.TasteSelectionDialog
import com.example.ui.components.TrackArtworkLoader
import com.example.ui.i18n.AppLanguage
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.i18n.stringsFor
import com.example.ui.screens.AodVinylScreen
import com.example.ui.screens.EqualizerScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.PlayerScreen
import com.example.ui.screens.PlaylistsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AppThemeOption
import com.example.ui.theme.EnbeesAudioTheme
import com.example.ui.theme.LocalAppThemeOption
import com.example.ui.theme.LocalEnbeesAccents
import com.example.ui.theme.materialForTheme
import com.example.ui.theme.ThemePersonality
import com.example.ui.theme.enbeesClassicBackdrop
import com.example.player.AudioEngineBridge
import com.example.viewmodel.MusicViewModel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class EnbeesNavItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private object EnbeesRoutes {
    const val LIBRARY = "library"
    const val PLAYLISTS = "playlists"
    const val EQUALIZER = "equalizer"
    const val SETTINGS = "settings"
}

private fun NavHostController.navigateTopLevel(route: String) {
    navigate(route) {
        popUpTo(EnbeesRoutes.LIBRARY) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

private suspend fun SnackbarHostState.showTimedSnackbar(
    message: String,
    actionLabel: String? = null,
    durationMs: Long = 2500L
): SnackbarResult = coroutineScope {
    val timerJob = launch {
        delay(durationMs)
        currentSnackbarData?.dismiss()
    }
    try {
        showSnackbar(
            message = message,
            actionLabel = actionLabel,
            duration = SnackbarDuration.Indefinite
        )
    } finally {
        timerJob.cancel()
    }
}

@Composable
fun EnbeesApp(
    viewModel: MusicViewModel = viewModel(),
    initialTheme: AppThemeOption = AppThemeOption.ENBEES_SIGNATURE
) {
    val context = LocalContext.current
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val currentLanguage = remember(preferences.appLanguageCode) {
        AppLanguage.fromCode(preferences.appLanguageCode)
    }
    val activeTheme = remember(preferences.isLoaded, preferences.selectedThemeId, preferences.darkTheme, initialTheme) {
        if (!preferences.isLoaded && preferences.selectedThemeId == initialTheme.name) {
            initialTheme
        } else {
            AppThemeOption.fromKey(preferences.selectedThemeId, preferences.darkTheme)
        }
    }
    val localizedStrings = remember(currentLanguage) { stringsFor(currentLanguage) }
    val artworkLoader = remember(viewModel) {
        object : TrackArtworkLoader {
            override fun peekMemory(uriString: String?): ByteArray? = viewModel.peekTrackArtwork(uriString)
            override suspend fun loadArtworkBytes(context: Context, track: TrackEntity): ByteArray? =
                viewModel.loadTrackArtwork(context, track)
        }
    }

    CompositionLocalProvider(
        LocalAppStrings provides localizedStrings,
        LocalTrackArtworkLoader provides artworkLoader
    ) {
        EnbeesAudioTheme(
            themeOption = activeTheme,
            darkTheme = activeTheme.isDark,
            customThemeWallpaperVersion = preferences.customThemeWallpaperVersion
        ) {
            val strings = LocalAppStrings.current
            val navController = rememberNavController()
            val navBackStackEntry by navController.currentBackStackEntryAsState()
            val currentRoute = navBackStackEntry?.destination?.route ?: EnbeesRoutes.LIBRARY

            val accents = LocalEnbeesAccents.current
            val material = materialForTheme(LocalAppThemeOption.current)
            val snackbarHostState = remember { SnackbarHostState() }

            val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
            val whatsNewBanner by viewModel.whatsNewBanner.collectAsStateWithLifecycle()
            whatsNewBanner?.let { bannerText ->
                AlertDialog(
                    onDismissRequest = { viewModel.dismissWhatsNewBanner() },
                    title = {
                        androidx.compose.foundation.layout.Row(
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.enbees_logo),
                                contentDescription = null,
                                modifier = Modifier.size(40.dp).clip(CircleShape)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("Apa yang Baru..?", style = MaterialTheme.typography.headlineSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        }
                    },
                    text = { Text(bannerText, style = MaterialTheme.typography.bodyLarge) },
                    confirmButton = {
                        TextButton(onClick = { viewModel.dismissWhatsNewBanner() }) {
                            Text("Siap")
                        }
                    }
                )
            }
            val eqState by viewModel.equalizerState.collectAsStateWithLifecycle()
            val autoEqResults by viewModel.autoEqResults.collectAsStateWithLifecycle()
            val autoEqSearching by viewModel.autoEqSearching.collectAsStateWithLifecycle()
            val headphoneSuggestion by viewModel.headphoneSuggestion.collectAsStateWithLifecycle()
            val detectedHeadphoneLabel by viewModel.detectedHeadphoneLabel.collectAsStateWithLifecycle()
            val eqPresets by viewModel.eqPresets.collectAsStateWithLifecycle()
            val filteredTracks by viewModel.filteredTracks.collectAsStateWithLifecycle()
            val allLibraryTracks by viewModel.visibleLibraryTracks.collectAsStateWithLifecycle()
            val visibleHiResTracks by viewModel.visibleHiResTracks.collectAsStateWithLifecycle()
            val libraryFolders by viewModel.libraryFolders.collectAsStateWithLifecycle()
            val hiResTracks by viewModel.hiResTracks.collectAsStateWithLifecycle()
            val hasAudioPermission by viewModel.hasAudioPermission.collectAsStateWithLifecycle()
            val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
            val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
            val selectedLibraryTab by viewModel.selectedLibraryTab.collectAsStateWithLifecycle()
            val customPlaylists by viewModel.customPlaylists.collectAsStateWithLifecycle()
            val playlistTracksById by viewModel.playlistTracksById.collectAsStateWithLifecycle()
            val last100PlayedTracks by viewModel.last100PlayedTracks.collectAsStateWithLifecycle()
            val likedOnlineTracks by viewModel.likedOnlineTracks.collectAsStateWithLifecycle()
            val longestPlayed by viewModel.longestPlayedTracks.collectAsStateWithLifecycle()
            val favoriteTracks by viewModel.favoriteTracks.collectAsStateWithLifecycle()
            val mostPlayedTracks by viewModel.mostPlayedTracks.collectAsStateWithLifecycle()
            val recentlyAddedTracks by viewModel.recentlyAddedTracks.collectAsStateWithLifecycle()
            val todayListenedMs by viewModel.todayListenedMs.collectAsStateWithLifecycle()
            val totalAllTimeMs by viewModel.totalAllTimePlayedMs.collectAsStateWithLifecycle()
            val recentDays by viewModel.recentDailyListening.collectAsStateWithLifecycle()
            val currentLyrics by viewModel.currentLyrics.collectAsStateWithLifecycle()
            val lyricsStatus by viewModel.lyricsStatus.collectAsStateWithLifecycle()
            val isAutoFetchingLyrics by viewModel.isAutoFetchingLyrics.collectAsStateWithLifecycle()
            val currentSortOption by viewModel.currentSortOption.collectAsStateWithLifecycle()
            val isOnlineMode by viewModel.isOnlineMode.collectAsStateWithLifecycle()
            val onlineQuery by viewModel.onlineQuery.collectAsStateWithLifecycle()
            val onlineSuggestions by viewModel.onlineSearchSuggestions.collectAsStateWithLifecycle()
            val onlineTracks by viewModel.onlineTracks.collectAsStateWithLifecycle()
            val onlineHomeSections by viewModel.onlineHomeSections.collectAsStateWithLifecycle()
            val onlinePlaylists by viewModel.onlinePlaylists.collectAsStateWithLifecycle()
            val filteredOnlineTracks by viewModel.filteredOnlineTracks.collectAsStateWithLifecycle()
            val filteredOnlinePlaylists by viewModel.filteredOnlinePlaylists.collectAsStateWithLifecycle()
            val onlineSearchFilter by viewModel.onlineSearchFilter.collectAsStateWithLifecycle()
            val selectedOnlinePlatformFilter by viewModel.selectedOnlinePlatformFilter.collectAsStateWithLifecycle()
            val availableOnlinePlatforms by viewModel.availableOnlinePlatforms.collectAsStateWithLifecycle()
            val resolvingOnlineTrackUri by viewModel.resolvingOnlineTrackUri.collectAsStateWithLifecycle()
            val selectedOnlinePlaylist by viewModel.selectedOnlinePlaylist.collectAsStateWithLifecycle()
            val selectedPlaylistTracks by viewModel.selectedPlaylistTracks.collectAsStateWithLifecycle()
            val isLoadingPlaylistTracks by viewModel.isLoadingPlaylistTracks.collectAsStateWithLifecycle()
            val isSearchingOnline by viewModel.isSearchingOnline.collectAsStateWithLifecycle()
            val onlineError by viewModel.onlineError.collectAsStateWithLifecycle()
            val downloadingTrackProgress by viewModel.downloadingTrackProgress.collectAsStateWithLifecycle()
            val downloadedTrackIds by viewModel.downloadedTrackIds.collectAsStateWithLifecycle()
            val localLyricsCalibration by viewModel.localLyricsCalibration.collectAsStateWithLifecycle()
            val translatedLyricsLines by viewModel.translatedLyricsLines.collectAsStateWithLifecycle()
            val isTranslatingLyrics by viewModel.isTranslatingLyrics.collectAsStateWithLifecycle()
            val showTranslatedLyrics by viewModel.showTranslatedLyrics.collectAsStateWithLifecycle()
            val audioOutputState by viewModel.audioOutputState.collectAsStateWithLifecycle()
            val usbBitPerfectState by viewModel.usbBitPerfectState.collectAsStateWithLifecycle()
            val activeTrackAudioFormat by viewModel.activeTrackAudioFormat.collectAsStateWithLifecycle()
            val isOptimizingPowerAi by viewModel.isOptimizingPowerAi.collectAsStateWithLifecycle()
            val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
            val showReminderDialog by viewModel.showReminderDialog.collectAsStateWithLifecycle()
            val updateCheckStatus by viewModel.updateCheckStatus.collectAsStateWithLifecycle()
            val googleAccountState by viewModel.googleAccountState.collectAsStateWithLifecycle()
            val pendingMediaDeletePermission by viewModel.pendingMediaDeletePermission.collectAsStateWithLifecycle()
            val activeRadioGenreLabel by viewModel.activeRadioGenreLabel.collectAsStateWithLifecycle()
            val radioFillDiagnostic by viewModel.radioFillDiagnostic.collectAsStateWithLifecycle()
            val isLibraryLoaded by viewModel.isLibraryLoaded.collectAsStateWithLifecycle()
            val pendingOpenNowPlaying by AudioEngineBridge.pendingOpenNowPlaying.collectAsStateWithLifecycle()

            var showIntroSplash by remember { mutableStateOf(true) }
            LaunchedEffect(Unit) {
                delay(1250L)
                showIntroSplash = false
            }
            var showNowPlaying by remember { mutableStateOf(AudioEngineBridge.lastWasNowPlayingVisible.value) }
            var showAodScreen by remember { mutableStateOf(false) }

            // Screen behaviour in the player, tied to the AI power saver:
            // saver OFF -> keep the screen awake while listening in the
            // player; saver ON -> let it sleep on its own (no power-button
            // press needed) and, when the in-app AOD is enabled, drift
            // into AOD after 60s without a touch so long listening
            // sessions sip battery on the dim AOD instead of the full
            // player. Any touch resets the idle clock.
            var lastPlayerTouchMs by remember {
                mutableLongStateOf(System.currentTimeMillis())
            }
            val appContext = LocalContext.current
            DisposableEffect(
                showNowPlaying, showAodScreen,
                preferences.powerDataSaverEnabled, playbackState.isPlaying
            ) {
                val window = (appContext as? Activity)?.window
                if (!showAodScreen) {
                    if (showNowPlaying && playbackState.isPlaying &&
                        !preferences.powerDataSaverEnabled
                    ) {
                        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }
                onDispose { }
            }
            LaunchedEffect(
                showNowPlaying, showAodScreen, lastPlayerTouchMs,
                preferences.powerDataSaverEnabled, preferences.aodEnabled,
                playbackState.isPlaying
            ) {
                if (showNowPlaying && !showAodScreen &&
                    preferences.powerDataSaverEnabled && preferences.aodEnabled &&
                    playbackState.isPlaying
                ) {
                    delay(60_000L)
                    showAodScreen = true
                }
            }
            var initialLanguageDismissed by remember { mutableStateOf(false) }
            var tasteOnboardingDismissed by remember { mutableStateOf(false) }
            var showEditTasteDialog by remember { mutableStateOf(false) }
            var scrollToStatsNonce by remember { mutableStateOf(0) }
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

            val backupImportLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    viewModel.importPublicBackupFile(uri)
                }
            }

            val mediaDeleteLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartIntentSenderForResult()
            ) { result ->
                viewModel.onMediaDeletePermissionResult(result.resultCode == Activity.RESULT_OK)
            }

            val artworkWriteLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartIntentSenderForResult()
            ) { result ->
                com.example.data.scanner.AlbumArtResolver
                    .resolvePendingArtworkEmbed(
                        context, result.resultCode == Activity.RESULT_OK
                    )
            }
            val pendingArtworkEmbed by com.example.data.scanner.AlbumArtResolver
                .pendingArtworkEmbed.collectAsStateWithLifecycle()
            pendingArtworkEmbed?.let { pending ->
                AlertDialog(
                    onDismissRequest = {
                        com.example.data.scanner.AlbumArtResolver
                            .resolvePendingArtworkEmbed(context, false)
                    },
                    title = { Text("Simpan artwork ke file lagu?") },
                    text = {
                        Text(
                            "Artwork untuk \u201C${pending.trackTitle}\u201D sudah " +
                                "ditemukan. Android meminta izinmu untuk " +
                                "menanamnya ke file lagu, supaya cover " +
                                "ikut file ke mana pun dan tidak perlu " +
                                "dicari lagi. Kalau tidak mau, artwork " +
                                "tetap tersimpan di Enbees dan tampil " +
                                "setiap lagu ini dibuka."
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            runCatching {
                                val request = android.provider.MediaStore
                                    .createWriteRequest(
                                        context.contentResolver,
                                        listOf(android.net.Uri.parse(pending.trackUri))
                                    )
                                artworkWriteLauncher.launch(
                                    IntentSenderRequest.Builder(
                                        request.intentSender
                                    ).build()
                                )
                            }.onFailure {
                                com.example.data.scanner.AlbumArtResolver
                                    .resolvePendingArtworkEmbed(context, false)
                            }
                        }) { Text("Izinkan") }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            com.example.data.scanner.AlbumArtResolver
                                .resolvePendingArtworkEmbed(context, false)
                        }) { Text("Simpan di Enbees saja") }
                    }
                )
            }

            LaunchedEffect(pendingOpenNowPlaying, playbackState.currentTrack) {
                if (pendingOpenNowPlaying && playbackState.currentTrack != null) {
                    showNowPlaying = true
                    AudioEngineBridge.consumeOpenNowPlaying()
                }
            }

            LaunchedEffect(showNowPlaying) {
                AudioEngineBridge.setLastNowPlayingVisible(showNowPlaying)
            }

            LaunchedEffect(pendingMediaDeletePermission) {
                val req = pendingMediaDeletePermission ?: return@LaunchedEffect
                runCatching {
                    mediaDeleteLauncher.launch(IntentSenderRequest.Builder(req.intentSender).build())
                }.onFailure {
                    viewModel.onMediaDeletePermissionResult(false)
                }
            }

            LaunchedEffect(Unit) {
                viewModel.attemptSilentGoogleSignIn(context)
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
                val msg = statusBanner ?: return@LaunchedEffect
                val isUndo = msg.contains("dihapus dari daftar") || msg.startsWith("Removed ")
                val res = snackbarHostState.showTimedSnackbar(
                    message = msg,
                    actionLabel = if (isUndo) strings.undo else null
                )
                if (res == SnackbarResult.ActionPerformed && isUndo) {
                    viewModel.undoLastRemovedTrack()
                }
                viewModel.clearStatusBanner()
            }

            LaunchedEffect(playbackState.errorMessage) {
                val err = playbackState.errorMessage ?: return@LaunchedEffect
                snackbarHostState.showTimedSnackbar(message = err)
                viewModel.clearPlaybackError()
            }

            val navItems = remember(strings) {
                listOf(
                    EnbeesNavItem(EnbeesRoutes.LIBRARY, strings.navLibrary, EnbeesIcons.LibraryFilled, EnbeesIcons.Library),
                    EnbeesNavItem(EnbeesRoutes.PLAYLISTS, strings.navPlaylists, EnbeesIcons.Playlists, EnbeesIcons.Playlists),
                    EnbeesNavItem(EnbeesRoutes.EQUALIZER, strings.navEqualizer, EnbeesIcons.Equalizer, EnbeesIcons.Equalizer),
                    EnbeesNavItem(EnbeesRoutes.SETTINGS, strings.navSettings, EnbeesIcons.Settings, EnbeesIcons.Settings)
                )
            }

            val activeTrackIdentifier = playbackState.currentTrack?.stableId ?: playbackState.currentTrack?.uriString

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .enbeesClassicBackdrop()
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.changes.any { it.pressed && !it.previousPressed }) {
                                    lastPlayerTouchMs = System.currentTimeMillis()
                                }
                            }
                        }
                    }
            ) {
                val useNavigationRail = maxWidth >= 600.dp

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    contentWindowInsets = WindowInsets.safeDrawing,
                    containerColor = Color.Transparent,
                    snackbarHost = {
                        SnackbarHost(hostState = snackbarHostState) { data ->
                            Snackbar(
                                snackbarData = data,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(16.dp),
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                actionColor = accents.goldAccent,
                                dismissActionContentColor = accents.goldSoft
                            )
                        }
                    },
                    bottomBar = {
                        if (!useNavigationRail && !showNowPlaying) {
                            // Scaffold only passes contentWindowInsets to the
                            // content slot; a custom bottomBar must respect the
                            // system navigation bar itself. Without this the
                            // floating capsule (and the mini player above it)
                            // is drawn under the 3-button navigation bar and
                            // under the gesture pill, so system buttons
                            // overlap the capsule and steal its bottom taps.
                            // navigationBarsPadding adds exactly the system
                            // inset on whichever edge the bar sits, on top of
                            // the capsule's own 12.dp floating margin.
                            Column(modifier = Modifier.navigationBarsPadding()) {
                                val currentTrack = playbackState.currentTrack
                                if (currentTrack != null) {
                                    MiniPlayerBar(
                                        track = currentTrack.withActualDecodedFormat(activeTrackAudioFormat),
                                        isPlaying = playbackState.isPlaying,
                                        positionMs = playbackState.positionMs,
                                        durationMs = playbackState.durationMs,
                                        onOpenNowPlaying = { showNowPlaying = true },
                                        onTogglePlayPause = viewModel::togglePlayPause,
                                        onSkipNext = viewModel::skipNext
                                    )
                                }
                                // Floating capsule navigation: the bar hovers above the
                                // content with the selected destination in a gold pill,
                                // instead of a full-width bar glued to the screen edge.
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                        .padding(top = 2.dp, bottom = 12.dp),
                                    shape = RoundedCornerShape(material.navRadius),
                                    color = accents.bgGradientBottom.copy(alpha = 0.94f),
                                    border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.22f)),
                                    shadowElevation = 14.dp
                                ) {
                                    Row(
                                        modifier = Modifier.padding(6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        navItems.forEach { item ->
                                            val selected = currentRoute == item.route
                                            Column(
                                                modifier = Modifier
                                                    .weight(if (selected) 1.35f else 1f)
                                                    .height(56.dp)
                                                    .clip(RoundedCornerShape((material.navRadius.value - 6f).coerceAtLeast(6f).dp))
                                                    .background(
                                                        if (selected) accents.goldAccent
                                                        else Color.Transparent
                                                    )
                                                    .clickable { navController.navigateTopLevel(item.route) }
                                                    .testTag("nav_${item.route}"),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center
                                            ) {
                                                Icon(
                                                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                                    contentDescription = item.label,
                                                    tint = if (selected) {
                                                        MaterialTheme.colorScheme.onPrimary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    }
                                                )
                                                Text(
                                                    text = item.label,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (selected) {
                                                        MaterialTheme.colorScheme.onPrimary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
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
                                containerColor = accents.bgGradientBottom.copy(alpha = 0.76f),
                                modifier = Modifier.fillMaxHeight()
                            ) {
                                navItems.forEach { item ->
                                    val selected = currentRoute == item.route
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { navController.navigateTopLevel(item.route) },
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
                                startDestination = EnbeesRoutes.LIBRARY
                            ) {
                                composable(EnbeesRoutes.LIBRARY) {
                                    HomeScreen(
                                        tracks = filteredTracks,
                                        libraryTracks = allLibraryTracks,
                                        hiResCount = visibleHiResTracks.size,
                                        currentTrackUri = activeTrackIdentifier,
                                        hasAudioPermission = hasAudioPermission,
                                        isLibraryLoaded = isLibraryLoaded,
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
                                            scrollToStatsNonce++
                                            navController.navigateTopLevel(EnbeesRoutes.PLAYLISTS)
                                        },
                                        isOnlineMode = isOnlineMode,
                                        onlineQuery = onlineQuery,
                                        onlineTracks = filteredOnlineTracks,
                                        onlineHomeSections = onlineHomeSections,
                                        onlinePlaylists = filteredOnlinePlaylists,
                                        hasUnfilteredOnlineResults = onlineTracks.isNotEmpty() || onlinePlaylists.isNotEmpty(),
                                        onlineSearchFilter = onlineSearchFilter,
                                        selectedOnlinePlatformFilter = selectedOnlinePlatformFilter,
                                        availableOnlinePlatforms = availableOnlinePlatforms,
                                        powerDataSaverEnabled = preferences.powerDataSaverEnabled,
                                        resolvingOnlineTrackUri = resolvingOnlineTrackUri,
                                        selectedOnlinePlaylist = selectedOnlinePlaylist,
                                        selectedPlaylistTracks = selectedPlaylistTracks,
                                        isLoadingPlaylistTracks = isLoadingPlaylistTracks,
                                        isSearchingOnline = isSearchingOnline,
                                        onlineError = onlineError,
                                        onSetOnlineMode = viewModel::setOnlineMode,
                                        onOnlineQueryChange = viewModel::updateOnlineQuery,
                                        onSearchOnline = { viewModel.searchOnlineMusic() },
                                        onLoadTrendingOnline = { viewModel.searchOnlineMusic("", forceRefresh = true) },
                                        onSelectOnlineSearchFilter = viewModel::setOnlineSearchFilter,
                                        onToggleOnlinePlatformFilter = viewModel::toggleOnlinePlatformFilter,
                                        onResetOnlineFilters = viewModel::clearOnlineFilters,
                                        onPlayOnlineTrack = { track, queue ->
                                            try {
                                                viewModel.playOnlineTrack(track, queue) {
                                                    viewModel.closeOnlinePlaylist()
                                                    showNowPlaying = true
                                                }
                                            } catch (t: Throwable) {
                                                Log.e("EnbeesApp", "playOnlineTrack failed: ${t.message}", t)
                                                Toast.makeText(
                                                    context,
                                                    "Unable to play track: ${t.localizedMessage ?: "Unexpected error"}",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        },
                                        onOpenOnlinePlaylist = viewModel::openOnlinePlaylist,
                                        onCloseOnlinePlaylist = viewModel::closeOnlinePlaylist,
                                        onSaveOnlinePlaylist = viewModel::saveOnlinePlaylistToLibrary,
                                        onlineSuggestions = onlineSuggestions,
                                        onSelectOnlineSuggestion = viewModel::selectOnlineSuggestion,
                                        smartShuffleEnabled = preferences.smartShuffleEnabled,
                                        downloadingTrackProgress = downloadingTrackProgress,
                                        downloadedTrackIds = downloadedTrackIds,
                                        onDownloadOnlineTrack = viewModel::downloadOnlineTrack,
                                        onNotInterestedTrack = viewModel::markTrackNotInterested,
                                        libraryFolders = libraryFolders,
                                        onToggleFolderVisibility = viewModel::toggleLibraryFolderVisibility
                                    )
                                }

                                composable(EnbeesRoutes.PLAYLISTS) {
                                    PlaylistsScreen(
                                        customPlaylists = customPlaylists,
                                        last100PlayedTracks = last100PlayedTracks,
                                        likedOnlineTracks = likedOnlineTracks,
                                        longestTracks = longestPlayed,
                                        hiResTracks = hiResTracks,
                                        favoriteTracks = favoriteTracks,
                                        mostPlayedTracks = mostPlayedTracks,
                                        recentTracks = recentlyAddedTracks,
                                        downloadingProgress = downloadingTrackProgress,
                                        downloadedTrackIds = downloadedTrackIds,
                                        currentTrackUri = activeTrackIdentifier,
                                        playlistTracksById = playlistTracksById,
                                        onPlaySmartPlaylist = viewModel::playSmartPlaylist,
                                        onPlayCustomPlaylist = { playlistId ->
                                            viewModel.playCustomPlaylist(playlistId)
                                        },
                                        onCreatePlaylist = viewModel::createPlaylist,
                                        onDeletePlaylist = viewModel::deletePlaylist,
                                        onRemoveFromPlaylist = viewModel::removeTrackFromPlaylist,
                                        onPlayTrack = { track, queue ->
                                            viewModel.playAnyTrack(track, queue) {
                                                showNowPlaying = true
                                            }
                                        },
                                        onToggleFavorite = viewModel::toggleFavorite,
                                        onAddToPlaylist = { trackForPlaylistDialog = it },
                                        onShowDetails = { trackForDetailsDialog = it },
                                        onEditTags = { trackForEditTagsDialog = it },
                                        onDownloadTrack = viewModel::downloadOnlineTrack,
                                        sessionListenedMs = playbackState.sessionListenedMs,
                                        todayListenedMs = todayListenedMs,
                                        totalAllTimeMs = totalAllTimeMs,
                                        reminderMinutes = preferences.reminderMinutes,
                                        recentDays = recentDays,
                                        longestPlayedTracks = longestPlayed,
                                        onSetReminderMinutes = viewModel::setReminderMinutes,
                                        onResetSessionTimer = viewModel::resetSessionTimer,
                                        scrollToStatsNonce = scrollToStatsNonce
                                    )
                                }

                                composable(EnbeesRoutes.EQUALIZER) {
                                    EqualizerScreen(
                                        eqState = eqState,
                                        presets = eqPresets,
                                        onToggleEnabled = viewModel::setEqEnabled,
                                        onToggleBitPerfect = viewModel::setBitPerfectMode,
                                        onUpdateBandGain = viewModel::updateEqBandGain,
                                        onSetBassBoost = viewModel::setBassBoost,
                                        onSetVirtualizer = viewModel::setVirtualizer,
                                        onSetPreAmp = viewModel::setPreAmp,
                                        onApplyPreset = viewModel::applyEqPreset,
                                        onSaveCustomPreset = viewModel::saveCustomEqPreset,
                                        onDeleteCustomPreset = viewModel::deleteCustomEqPreset,
                                        onSelectSurroundMode = viewModel::setSurroundMode,
                                        onSelectSpatialAudioMode = viewModel::setSpatialAudioMode,
                                        autoEqResults = autoEqResults,
                                        autoEqSearching = autoEqSearching,
                                        onSearchAutoEq = viewModel::searchAutoEqModels,
                                        onClearAutoEqResults = viewModel::clearAutoEqResults,
                                        onApplyAutoEq = viewModel::applyAutoEqModel,
                                        onToggleHeadphoneCorrection =
                                            viewModel::setHeadphoneCorrectionEnabled,
                                        headphoneSuggestion = headphoneSuggestion,
                                        detectedHeadphoneLabel = detectedHeadphoneLabel,
                                        onDetectHeadphone =
                                            viewModel::refreshHeadphoneDetection,
                                        onApplyHeadphoneSuggestion =
                                            viewModel::applyHeadphoneSuggestion,
                                        onDismissHeadphoneSuggestion =
                                            viewModel::dismissHeadphoneSuggestion,
                                        onToggleCrossfeed = viewModel::setCrossfeedEnabled,
                                        onSetCrossfeedStrength = viewModel::setCrossfeedStrength
                                    )
                                }

                                composable(EnbeesRoutes.SETTINGS) {
                                    SettingsScreen(
                                        preferences = preferences,
                                        activeTheme = activeTheme,
                                        updateCheckStatus = updateCheckStatus,
                                        onSelectTheme = viewModel::setSelectedTheme,
                                        onPickCustomThemeWallpaper = viewModel::setCustomThemeWallpaper,
                                        onClearCustomThemeWallpaper = viewModel::clearCustomThemeWallpaper,
                                        onPickCustomPlayerWallpaper = viewModel::setCustomPlayerWallpaper,
                                        onClearCustomPlayerWallpaper = viewModel::clearCustomPlayerWallpaper,
                                        onSelectLanguage = viewModel::setAppLanguage,
                                        onTogglePrioritizeHiRes = viewModel::setPrioritizeHiResSort,
                                        onToggleAutoFetchLyrics = viewModel::setAutoFetchLyrics,
                                        onSelectUpdateChannel = viewModel::setUpdateChannel,
                                        onToggleAutoCheckUpdates = viewModel::setAutoCheckUpdates,
                                        onCheckForUpdates = viewModel::checkForUpdates,
                                        onDownloadUpdate = viewModel::downloadAvailableUpdate,
                                        onInstallUpdate = viewModel::installDownloadedUpdate,
                                        appVersionName = viewModel.appVersionName,
                                        appVersionCode = viewModel.appVersionCode,
                                        accountState = googleAccountState,
                                        onSignInWithGoogle = { viewModel.signInWithGoogle(context) },
                                        onSignOutGoogle = viewModel::signOutGoogle,
                                        isOptimizingPowerAi = isOptimizingPowerAi,
                                        onTogglePowerDataSaver = viewModel::setPowerDataSaverEnabled,
                                        onOptimizeBatteryAndDataWithAi = { viewModel.optimizeBatteryAndDataWithAi(context) },
                                        carAudioBoostEnabled = eqState.carAudioBoostEnabled,
                                        onToggleCarAudioBoost = viewModel::setCarAudioBoostEnabled,
                                        onImportBackupFile = {
                                            backupImportLauncher.launch(arrayOf("application/json", "*/*"))
                                        },
                                        onSelectAudioOutputDriver = viewModel::setAudioOutputDriver,
                                        onSelectOutputSampleRateMode = viewModel::setOutputSampleRateMode,
                                        onToggleFloat32Pcm = viewModel::setFloat32PcmEnabled,
                                        onToggleAod = viewModel::setAodEnabled,
                                        onSelectAodStyle = viewModel::setAodStyle,
                                        onPreviewAod = { showAodScreen = true },
                                        onOpenTasteEditor = { showEditTasteDialog = true },
                                        onSelectWidgetBackgroundMode = viewModel::setWidgetBackgroundMode
                                    )
                                }
                            }

                            if (useNavigationRail && playbackState.currentTrack != null && !showNowPlaying) {
                                MiniPlayerBar(
                                    track = playbackState.currentTrack!!.withActualDecodedFormat(activeTrackAudioFormat),
                                    isPlaying = playbackState.isPlaying,
                                    positionMs = playbackState.positionMs,
                                    durationMs = playbackState.durationMs,
                                    onOpenNowPlaying = { showNowPlaying = true },
                                    onTogglePlayPause = viewModel::togglePlayPause,
                                    onSkipNext = viewModel::skipNext,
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
                    PlayerScreen(
                        playbackState = playbackState,
                        positionFlow = viewModel.playbackPosition,
                        equalizerState = eqState,
                        lyrics = currentLyrics,
                        lyricsStatus = lyricsStatus,
                        isAutoFetchingLyrics = isAutoFetchingLyrics,
                        onClose = { showNowPlaying = false },
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onSkipNext = viewModel::skipNext,
                        onSkipPrevious = viewModel::skipPrevious,
                        onSeekTo = viewModel::seekTo,
                        onToggleShuffle = viewModel::cycleShuffleMode,
                        onCycleRepeat = viewModel::cycleRepeatMode,
                        onToggleFavorite = viewModel::toggleFavorite,
                        onAddToPlaylist = { trackForPlaylistDialog = it },
                        onOpenEqualizer = {
                            showNowPlaying = false
                            navController.navigateTopLevel(EnbeesRoutes.EQUALIZER)
                        },
                        onFetchOnlineLyrics = viewModel::fetchOnlineLyrics,
                        onSearchOnlineLyrics = viewModel::searchOnlineLyrics,
                        onApplyLyricCandidate = viewModel::applyLyricCandidate,
                        onSaveManualLyrics = viewModel::saveManualLyrics,
                        onSaveRevisedLyrics = viewModel::saveRevisedLyrics,
                        onImportLrcFile = { safLrcLauncher.launch(arrayOf("*/*")) },
                        onDismissLyricsStatus = viewModel::dismissLyricsStatus,
                        onSetSleepTimer = viewModel::setSleepTimerMinutes,
                        smartShuffleEnabled = preferences.smartShuffleEnabled,
                        onToggleSmartShuffle = viewModel::toggleSmartShuffle,
                        downloadProgress = playbackState.currentTrack?.let { downloadingTrackProgress[it.stableId] },
                        isDownloaded = playbackState.currentTrack?.let { it.stableId in downloadedTrackIds } == true,
                        onDownloadTrack = viewModel::downloadOnlineTrack,
                        localLyricsCalibration = localLyricsCalibration,
                        onShiftManualLyricsOffset = viewModel::shiftManualLyricsOffset,
                        onSuggestLyricsQuery = viewModel::suggestLyricsSearchQuery,
                        onSelectQueueIndex = viewModel::seekToQueueIndex,
                        onAcceptSmartRecommendation = viewModel::acceptSmartRecommendation,
                        onRejectSmartRecommendation = viewModel::rejectSmartRecommendation,
                        translatedLyricsLines = translatedLyricsLines,
                        showTranslatedLyrics = showTranslatedLyrics,
                        isTranslatingLyrics = isTranslatingLyrics,
                        onToggleLyricsTranslation = viewModel::toggleLyricsTranslation,
                        audioOutputState = audioOutputState,
                        onStartAudioOutputMonitoring = viewModel::startAudioOutputMonitoring,
                        onStopAudioOutputMonitoring = viewModel::stopAudioOutputMonitoring,
                        onSetMediaVolumeFraction = viewModel::setMediaVolumeFraction,
                        playerLayoutStyle = preferences.playerLayoutStyle,
                        customPlayerWallpaperVersion = preferences.customPlayerWallpaperVersion,
                        onSelectPlayerLayoutStyle = viewModel::setPlayerLayoutStyle,
                        audioOutputDriver = preferences.audioOutputDriver,
                        outputSampleRateMode = preferences.outputSampleRateMode,
                        float32PcmEnabled = preferences.float32PcmEnabled,
                        onSelectAudioOutputDriver = viewModel::setAudioOutputDriver,
                        onSelectOutputSampleRateMode = viewModel::setOutputSampleRateMode,
                        onToggleFloat32Pcm = viewModel::setFloat32PcmEnabled,
                        activeRadioGenreLabel = activeRadioGenreLabel,
                        radioFillDiagnostic = radioFillDiagnostic,
                        usbBitPerfectState = usbBitPerfectState,
                        activeTrackAudioFormat = activeTrackAudioFormat,
                        aodEnabled = preferences.aodEnabled,
                        onOpenAod = { showAodScreen = true },
                        onMarkNotInterested = viewModel::markTrackNotInterested
                    )
                }

                AnimatedVisibility(
                    visible = showAodScreen,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    AodVinylScreen(
                        track = playbackState.currentTrack,
                        isPlaying = playbackState.isPlaying,
                        styleKey = preferences.aodStyle,
                        isIndonesian = AppLanguage.fromCode(preferences.appLanguageCode) == AppLanguage.INDONESIAN,
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onDismiss = { showAodScreen = false }
                    )
                }

                AnimatedVisibility(
                    visible = showIntroSplash,
                    enter = fadeIn(animationSpec = tween(durationMillis = 220)),
                    exit = fadeOut(animationSpec = tween(durationMillis = 380))
                ) {
                    EnbeesIntroSplash(
                        theme = activeTheme,
                        onSkip = { showIntroSplash = false }
                    )
                }
            }

            val shouldShowLanguagePicker = preferences.isLoaded && !preferences.hasSelectedInitialLanguage && !initialLanguageDismissed
            if (shouldShowLanguagePicker) {
                InitialLanguagePickerDialog(
                    onSelectLanguage = { lang ->
                        initialLanguageDismissed = true
                        viewModel.selectInitialLanguage(lang)
                    }
                )
            }

            val savedTasteGenres = remember(preferences.favoriteGenresCsv) {
                preferences.favoriteGenresCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
            }
            val savedTasteArtists = remember(preferences.favoriteArtistsCsv) {
                preferences.favoriteArtistsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
            }
            val shouldShowTasteOnboarding = preferences.isLoaded &&
                !shouldShowLanguagePicker &&
                !preferences.hasCompletedTasteOnboarding &&
                !tasteOnboardingDismissed

            if (shouldShowTasteOnboarding || showEditTasteDialog) {
                val onboardingMode = shouldShowTasteOnboarding && !showEditTasteDialog
                TasteSelectionDialog(
                    initialGenres = savedTasteGenres,
                    initialArtists = savedTasteArtists,
                    isOnboarding = onboardingMode,
                    onSave = { genres, artists ->
                        if (onboardingMode) tasteOnboardingDismissed = true
                        showEditTasteDialog = false
                        viewModel.saveTastePreferences(genres, artists)
                    },
                    onSkipOrDismiss = {
                        if (onboardingMode) {
                            tasteOnboardingDismissed = true
                            viewModel.saveTastePreferences(savedTasteGenres, savedTasteArtists)
                        }
                        showEditTasteDialog = false
                    }
                )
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
                        viewModel.addTrackToPlaylist(pl.id, targetTrack)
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
        }
    }
}


/**
 * Fresh opening display: a short themed intro over the already-composed app.
 * The active theme drives the mood — Signature gets vinyl rings and bold
 * spaced type, Royal Manuscript a framed parchment title, Gilded Inscription
 * engraved gold rules — via the shared themed backdrop. Tap to skip; it
 * dismisses itself after about a second and never blocks startup work.
 */
@Composable
private fun EnbeesIntroSplash(
    theme: AppThemeOption,
    onSkip: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(
            1f,
            animationSpec = tween(
                durationMillis = 1150,
                easing = androidx.compose.animation.core.FastOutSlowInEasing
            )
        )
    }
    val p = progress.value

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(accents.bgGradientTop, accents.bgGradientMid, accents.bgGradientBottom)
                )
            )
            .clickable(onClick = onSkip)
            .testTag("enbees_intro_splash"),
        contentAlignment = Alignment.Center
    ) {
        // Logo only: one full turn while growing into place.
        Box(contentAlignment = Alignment.Center) {
            EnbeesBrandLogo(
                modifier = Modifier
                    .size(148.dp)
                    .graphicsLayer {
                        rotationZ = p * 360f
                        val grow = 0.55f + 0.52f * p
                        scaleX = grow
                        scaleY = grow
                        alpha = (p * 2.2f).coerceAtMost(1f)
                    },
                cornerRadius = 74.dp,
                borderAlpha = 0f
            )
        }
    }
}

@Composable
private fun InitialLanguagePickerDialog(
    onSelectLanguage: (AppLanguage) -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current

    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        ),
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(24.dp),
        icon = {
            Icon(
                imageVector = Icons.Outlined.Language,
                contentDescription = null,
                tint = accents.goldAccent
            )
        },
        title = {
            Text(
                text = strings.firstLaunchLangTitle,
                style = MaterialTheme.typography.headlineSmall,
                color = accents.goldSoft
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = strings.firstLaunchLangSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val initialChoices = listOf(AppLanguage.ENGLISH, AppLanguage.INDONESIAN)
                initialChoices.forEach { lang ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelectLanguage(lang) }
                            .testTag("initial_lang_${lang.code}"),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, accents.goldAccent.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = accents.hiResGoldBg
                            ) {
                                Text(
                                    text = lang.flagBadge,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = accents.goldAccent,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = lang.nativeName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = accents.goldSoft
                                )
                                Text(
                                    text = lang.regionLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = null,
                                tint = accents.goldAccent
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {}
    )
}
