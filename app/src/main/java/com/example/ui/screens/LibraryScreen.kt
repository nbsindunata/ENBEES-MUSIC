package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.NorthWest
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.TrackEntity
import com.example.data.online.OnlinePlatform
import com.example.data.online.OnlinePlaylistSuggestion
import com.example.data.online.OnlineSearchFilter
import com.example.ui.LibraryFilterTab
import com.example.ui.LibrarySortOption
import com.example.ui.components.PlatformAppIconBadge
import com.example.ui.components.RemoteArtworkBox
import com.example.ui.components.TrackRowItem
import com.example.ui.formatListeningDurationReadable
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalEnbeesAccents

@Composable
fun LibraryScreen(
    tracks: List<TrackEntity>,
    hiResCount: Int,
    currentTrackUri: String?,
    hasAudioPermission: Boolean,
    isSyncing: Boolean,
    searchQuery: String,
    selectedTab: LibraryFilterTab,
    sortOption: LibrarySortOption,
    prioritizeHiResSort: Boolean,
    sessionListenedMs: Long,
    onSearchQueryChange: (String) -> Unit,
    onSelectTab: (LibraryFilterTab) -> Unit,
    onSelectSortOption: (LibrarySortOption) -> Unit,
    onTogglePrioritizeHiRes: (Boolean) -> Unit,
    onRequestAudioPermission: () -> Unit,
    onSyncLibrary: () -> Unit,
    onImportAudioFiles: () -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onAddToPlaylist: (TrackEntity) -> Unit,
    onShowDetails: (TrackEntity) -> Unit,
    onEditTags: (TrackEntity) -> Unit,
    onRemoveTrack: (TrackEntity) -> Unit,
    onOpenInsights: () -> Unit,
    isOnlineMode: Boolean,
    onlineQuery: String,
    onlineTracks: List<TrackEntity>,
    onlinePlaylists: List<OnlinePlaylistSuggestion>,
    resolvingOnlineTrackUri: String?,
    selectedOnlinePlaylist: OnlinePlaylistSuggestion?,
    selectedPlaylistTracks: List<TrackEntity>,
    isLoadingPlaylistTracks: Boolean,
    isSearchingOnline: Boolean,
    onlineError: String?,
    onSetOnlineMode: (Boolean) -> Unit,
    onOnlineQueryChange: (String) -> Unit,
    onSearchOnline: () -> Unit,
    onPlayOnlineTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onOpenOnlinePlaylist: (OnlinePlaylistSuggestion) -> Unit,
    onCloseOnlinePlaylist: () -> Unit,
    onSaveOnlinePlaylist: (OnlinePlaylistSuggestion, List<TrackEntity>) -> Unit = { _, _ -> },
    onlineSuggestions: List<String> = emptyList(),
    onSelectOnlineSuggestion: (String) -> Unit = {},
    smartShuffleEnabled: Boolean = true,
    downloadingTrackProgress: Map<String, Int> = emptyMap(),
    downloadedTrackIds: Set<String> = emptySet(),
    onDownloadOnlineTrack: (TrackEntity) -> Unit = {},
    hasUnfilteredOnlineResults: Boolean = false,
    onlineSearchFilter: OnlineSearchFilter = OnlineSearchFilter.ALL,
    selectedOnlinePlatformFilter: OnlinePlatform? = null,
    availableOnlinePlatforms: List<OnlinePlatform> = emptyList(),
    powerDataSaverEnabled: Boolean = false,
    onLoadTrendingOnline: () -> Unit = {},
    onSelectOnlineSearchFilter: (OnlineSearchFilter) -> Unit = {},
    onToggleOnlinePlatformFilter: (OnlinePlatform?) -> Unit = {},
    onResetOnlineFilters: () -> Unit = {}
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var activeGroupFilter by remember { mutableStateOf<Pair<LibraryFilterTab, String>?>(null) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    if (activeGroupFilter != null) {
        BackHandler { activeGroupFilter = null }
    } else if (isOnlineMode) {
        BackHandler { onSetOnlineMode(false) }
    }

    val displayedTracks = remember(tracks, activeGroupFilter) {
        val group = activeGroupFilter
        if (group == null) {
            tracks
        } else {
            when (group.first) {
                LibraryFilterTab.ALBUMS -> tracks.filter { it.album == group.second }
                LibraryFilterTab.ARTISTS -> tracks.filter { it.artist == group.second }
                LibraryFilterTab.FOLDERS -> tracks.filter { it.folderName == group.second }
                else -> tracks
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surface
                    )
                )
            )
    ) {
        // Editorial Luxury Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.appName,
                    style = MaterialTheme.typography.displaySmall,
                    color = accents.goldSoft
                )
                Text(
                    text = String.format(strings.librarySubtitleFormat, tracks.size, hiResCount),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Live Session Duration Pill
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onOpenInsights)
                        .testTag("session_timer_pill"),
                    shape = RoundedCornerShape(50),
                    color = accents.hiResGoldBg,
                    border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.55f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Timer,
                            contentDescription = "Durasi sesi dengar",
                            tint = accents.goldAccent,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = formatListeningDurationReadable(sessionListenedMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = accents.goldSoft
                        )
                    }
                }

                IconButton(
                    onClick = onSyncLibrary,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("sync_library_button")
                ) {
                    if (isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = accents.goldAccent
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Sync,
                            contentDescription = "Sinkronkan pustaka",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // Mode Switcher: Local Offline Library vs Zero-VPS Online Music Stream
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onSetOnlineMode(false) }
                    .testTag("mode_local_library_button"),
                shape = RoundedCornerShape(14.dp),
                color = if (!isOnlineMode) accents.goldAccent else MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    width = 0.75.dp,
                    color = if (!isOnlineMode) accents.goldAccent else accents.cardBorder
                )
            ) {
                Row(
                    modifier = Modifier.padding(vertical = 9.dp, horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LibraryMusic,
                        contentDescription = null,
                        tint = if (!isOnlineMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp)
                    )
                    Text(
                        text = strings.modeLocalLibrary,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (!isOnlineMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onSetOnlineMode(true) }
                    .testTag("mode_online_stream_button"),
                shape = RoundedCornerShape(14.dp),
                color = if (isOnlineMode) accents.goldAccent else MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    width = 0.75.dp,
                    color = if (isOnlineMode) accents.goldAccent else accents.cardBorder
                )
            ) {
                Row(
                    modifier = Modifier.padding(vertical = 9.dp, horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Public,
                        contentDescription = null,
                        tint = if (isOnlineMode) MaterialTheme.colorScheme.onPrimary else accents.goldAccent,
                        modifier = Modifier.size(17.dp)
                    )
                    Text(
                        text = strings.modeOnlineStream,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isOnlineMode) MaterialTheme.colorScheme.onPrimary else accents.goldSoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (isOnlineMode) {
            OnlineMusicPane(
                query = onlineQuery,
                tracks = onlineTracks,
                playlists = onlinePlaylists,
                resolvingTrackUri = resolvingOnlineTrackUri,
                selectedPlaylist = selectedOnlinePlaylist,
                selectedPlaylistTracks = selectedPlaylistTracks,
                isLoadingPlaylistTracks = isLoadingPlaylistTracks,
                isSearching = isSearchingOnline,
                error = onlineError,
                currentTrackUri = currentTrackUri,
                onQueryChange = onOnlineQueryChange,
                onSearch = onSearchOnline,
                onPlayTrack = onPlayOnlineTrack,
                onToggleFavorite = onToggleFavorite,
                onAddToPlaylist = onAddToPlaylist,
                onShowDetails = onShowDetails,
                onOpenPlaylist = onOpenOnlinePlaylist,
                onClosePlaylist = onCloseOnlinePlaylist,
                onSavePlaylist = onSaveOnlinePlaylist,
                suggestions = onlineSuggestions,
                onSelectSuggestion = onSelectOnlineSuggestion,
                smartShuffleEnabled = smartShuffleEnabled,
                downloadingTrackProgress = downloadingTrackProgress,
                downloadedTrackIds = downloadedTrackIds,
                onDownloadTrack = onDownloadOnlineTrack,
                hasUnfilteredResults = hasUnfilteredOnlineResults,
                searchFilter = onlineSearchFilter,
                selectedPlatformFilter = selectedOnlinePlatformFilter,
                availablePlatforms = availableOnlinePlatforms,
                powerDataSaverEnabled = powerDataSaverEnabled,
                onLoadTrending = onLoadTrendingOnline,
                onSelectSearchFilter = onSelectOnlineSearchFilter,
                onTogglePlatformFilter = onToggleOnlinePlatformFilter,
                onResetFilters = onResetOnlineFilters
            )
            return@Column
        }

        // Minimalist Search Bar + SAF Import Action
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                modifier = Modifier
                    .weight(1f)
                    .testTag("search_tracks_input"),
                placeholder = {
                    Text(
                        strings.searchPlaceholder,
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                        tint = accents.goldAccent
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(Icons.Filled.Close, contentDescription = "Hapus pencarian")
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        keyboardController?.hide()
                        focusManager.clearFocus()
                    }
                ),
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accents.goldAccent,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            )

            Surface(
                modifier = Modifier
                    .height(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onImportAudioFiles)
                    .testTag("import_audio_button"),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(1.dp, accents.goldAccent.copy(alpha = 0.6f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AudioFile,
                        contentDescription = "Impor FLAC atau WAV",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = strings.importAction,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Filter Tabs + Persistent Sort Selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 20.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(LibraryFilterTab.entries) { tab ->
                    val selected = selectedTab == tab && activeGroupFilter == null
                    val tabLabel = when (tab) {
                        LibraryFilterTab.ALL -> strings.tabAll
                        LibraryFilterTab.HIRES -> strings.tabHiRes
                        LibraryFilterTab.ALBUMS -> strings.tabAlbums
                        LibraryFilterTab.ARTISTS -> strings.tabArtists
                        LibraryFilterTab.FOLDERS -> strings.tabFolders
                    }
                    FilterChip(
                        selected = selected,
                        onClick = {
                            activeGroupFilter = null
                            onSelectTab(tab)
                        },
                        label = { Text(tabLabel) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accents.goldAccent,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.testTag("library_tab_${tab.name.lowercase()}")
                    )
                }

                item {
                    FilterChip(
                        selected = prioritizeHiResSort,
                        onClick = { onTogglePrioritizeHiRes(!prioritizeHiResSort) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.HighQuality,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(strings.prioritizeHiRes) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accents.hiResGoldBg,
                            selectedLabelColor = accents.goldSoft,
                            selectedLeadingIconColor = accents.goldAccent
                        ),
                        modifier = Modifier.testTag("prioritize_hires_chip")
                    )
                }
            }

            Box(modifier = Modifier.padding(end = 20.dp, start = 4.dp)) {
                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { sortMenuExpanded = true }
                        .testTag("library_sort_button"),
                    shape = RoundedCornerShape(14.dp),
                    color = accents.hiResGoldBg,
                    border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.6f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Sort,
                            contentDescription = strings.sortLabel,
                            tint = accents.goldAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = strings.sortLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = accents.goldSoft
                        )
                    }
                }

                DropdownMenu(
                    expanded = sortMenuExpanded,
                    onDismissRequest = { sortMenuExpanded = false }
                ) {
                    LibrarySortOption.entries.forEach { option ->
                        val isSelected = option == sortOption
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = sortOptionLabel(option, strings),
                                    color = if (isSelected) accents.goldSoft else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            trailingIcon = {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = accents.goldAccent
                                    )
                                }
                            },
                            onClick = {
                                sortMenuExpanded = false
                                onSelectSortOption(option)
                            },
                            modifier = Modifier.testTag("sort_option_${option.name.lowercase()}")
                        )
                    }
                }
            }
        }

        // Permission Card if not yet granted
        if (!hasAudioPermission) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.goldAccent.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = strings.permissionTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = accents.goldSoft
                    )
                    Text(
                        text = strings.permissionDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onRequestAudioPermission,
                            colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent),
                            modifier = Modifier.testTag("grant_audio_permission_button")
                        ) {
                            Text(strings.grantAudioAccess, color = MaterialTheme.colorScheme.onPrimary)
                        }
                        OutlinedButton(onClick = onImportAudioFiles) {
                            Text(strings.chooseFileManually)
                        }
                    }
                }
            }
        }

        // Group Drill-down Header
        if (activeGroupFilter != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { activeGroupFilter = null }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Kembali",
                        tint = accents.goldAccent
                    )
                }
                Text(
                    text = activeGroupFilter!!.second,
                    style = MaterialTheme.typography.titleLarge,
                    color = accents.goldSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (displayedTracks.isNotEmpty()) {
                    Button(
                        onClick = { onPlayTrack(displayedTracks.first(), displayedTracks) },
                        colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Putar", color = MaterialTheme.colorScheme.onPrimary)
                    }
                }
            }
        }

        // Content List
        if (tracks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.LibraryMusic,
                            contentDescription = null,
                            tint = accents.goldAccent,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    Text(
                        text = strings.emptyLibraryTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        color = accents.goldSoft
                    )
                    Text(
                        text = strings.emptyLibraryDesc,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = onImportAudioFiles,
                            colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent)
                        ) {
                            Text(strings.importFlacWav, color = MaterialTheme.colorScheme.onPrimary)
                        }
                        OutlinedButton(onClick = onSyncLibrary) {
                            Text(strings.rescan)
                        }
                    }
                }
            }
        } else if (activeGroupFilter == null && (selectedTab == LibraryFilterTab.ALBUMS || selectedTab == LibraryFilterTab.ARTISTS || selectedTab == LibraryFilterTab.FOLDERS)) {
            val grouped = remember(tracks, selectedTab, sortOption) {
                val rawMap = when (selectedTab) {
                    LibraryFilterTab.ALBUMS -> tracks.groupBy { it.album }
                    LibraryFilterTab.ARTISTS -> tracks.groupBy { it.artist }
                    LibraryFilterTab.FOLDERS -> tracks.groupBy { it.folderName }
                    else -> emptyMap()
                }
                val entries = rawMap.entries.toList()
                when (sortOption) {
                    LibrarySortOption.TITLE_DESC -> entries.sortedByDescending { it.key.lowercase() }
                    LibrarySortOption.RECENTLY_ADDED -> entries.sortedByDescending { entry ->
                        entry.value.maxOfOrNull { it.dateAddedSec } ?: 0L
                    }
                    LibrarySortOption.MOST_PLAYED -> entries.sortedByDescending { entry ->
                        entry.value.sumOf { it.playCount }
                    }
                    LibrarySortOption.DURATION_DESC -> entries.sortedByDescending { entry ->
                        entry.value.sumOf { it.durationMs }
                    }
                    LibrarySortOption.QUALITY_DESC -> entries.sortedWith(
                        compareByDescending<Map.Entry<String, List<TrackEntity>>> { entry ->
                            entry.value.count { it.isHiRes || it.isLossless }
                        }.thenBy { it.key.lowercase() }
                    )
                    else -> entries.sortedBy { it.key.lowercase() }
                }
            }
            val groupIcon = when (selectedTab) {
                LibraryFilterTab.ALBUMS -> Icons.Outlined.Album
                LibraryFilterTab.ARTISTS -> Icons.Outlined.Person
                else -> Icons.Outlined.FolderOpen
            }

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(grouped, key = { it.key }) { entry ->
                    val hiResInside = entry.value.count { it.isHiRes || it.isLossless }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { activeGroupFilter = selectedTab to entry.key },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.5.dp, accents.cardBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = groupIcon,
                                    contentDescription = null,
                                    tint = accents.goldAccent
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.key,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${entry.value.size} lagu" + if (hiResInside > 0) " • $hiResInside Hi-Res" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(84.dp)) }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(displayedTracks, key = { it.stableId }) { track ->
                    TrackRowItem(
                        track = track,
                        isCurrentTrack = track.stableId == currentTrackUri || track.uriString == currentTrackUri,
                        onPlayClick = {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            onPlayTrack(track, displayedTracks)
                        },
                        onToggleFavorite = { onToggleFavorite(track) },
                        onAddToPlaylist = { onAddToPlaylist(track) },
                        onShowDetails = { onShowDetails(track) },
                        onEditTags = { onEditTags(track) },
                        onRemoveFromList = { onRemoveTrack(track) }
                    )
                }
                item { Spacer(modifier = Modifier.height(84.dp)) }
            }
        }
    }
}

private fun sortOptionLabel(option: LibrarySortOption, strings: AppStrings): String = when (option) {
    LibrarySortOption.QUALITY_DESC -> strings.sortQualityDesc
    LibrarySortOption.TITLE_ASC -> strings.sortTitleAsc
    LibrarySortOption.TITLE_DESC -> strings.sortTitleDesc
    LibrarySortOption.ARTIST_ASC -> strings.sortArtistAsc
    LibrarySortOption.ALBUM_ASC -> strings.sortAlbumAsc
    LibrarySortOption.RECENTLY_ADDED -> strings.sortRecentDesc
    LibrarySortOption.DURATION_DESC -> strings.sortDurationDesc
    LibrarySortOption.MOST_PLAYED -> strings.sortMostPlayedDesc
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OnlineMusicPane(
    query: String,
    tracks: List<TrackEntity>,
    playlists: List<OnlinePlaylistSuggestion>,
    resolvingTrackUri: String?,
    selectedPlaylist: OnlinePlaylistSuggestion?,
    selectedPlaylistTracks: List<TrackEntity>,
    isLoadingPlaylistTracks: Boolean,
    isSearching: Boolean,
    error: String?,
    currentTrackUri: String?,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onAddToPlaylist: (TrackEntity) -> Unit,
    onShowDetails: (TrackEntity) -> Unit,
    onOpenPlaylist: (OnlinePlaylistSuggestion) -> Unit,
    onClosePlaylist: () -> Unit,
    onSavePlaylist: (OnlinePlaylistSuggestion, List<TrackEntity>) -> Unit,
    suggestions: List<String>,
    onSelectSuggestion: (String) -> Unit,
    smartShuffleEnabled: Boolean,
    downloadingTrackProgress: Map<String, Int>,
    downloadedTrackIds: Set<String>,
    onDownloadTrack: (TrackEntity) -> Unit,
    hasUnfilteredResults: Boolean,
    searchFilter: OnlineSearchFilter,
    selectedPlatformFilter: OnlinePlatform?,
    availablePlatforms: List<OnlinePlatform>,
    powerDataSaverEnabled: Boolean,
    onLoadTrending: () -> Unit,
    onSelectSearchFilter: (OnlineSearchFilter) -> Unit,
    onTogglePlatformFilter: (OnlinePlatform?) -> Unit,
    onResetFilters: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val dismissKeyboardAndSearch = {
        keyboardController?.hide()
        focusManager.clearFocus()
        onSearch()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Unified Multi-Platform Search Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .weight(1f)
                    .testTag("online_search_input"),
                placeholder = {
                    Text(
                        text = strings.onlineSearchPlaceholder,
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                        tint = accents.goldAccent
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Filled.Close, contentDescription = strings.cancel)
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { dismissKeyboardAndSearch() }),
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accents.goldAccent,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            )

            Button(
                onClick = dismissKeyboardAndSearch,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent),
                modifier = Modifier
                    .height(52.dp)
                    .testTag("online_search_submit_button")
            ) {
                Text(
                    text = strings.onlineSearchAction,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        AnimatedVisibility(
            visible = suggestions.isNotEmpty() && !isSearching && query.isNotBlank()
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 8.dp)
                    .testTag("online_search_suggestions_card"),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.45f)),
                tonalElevation = 4.dp
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    suggestions.forEachIndexed { idx, suggestion ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable {
                                    keyboardController?.hide()
                                    focusManager.clearFocus()
                                    onSelectSuggestion(suggestion)
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .testTag("online_suggestion_item_$idx"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = suggestion,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Outlined.NorthWest,
                                contentDescription = null,
                                tint = accents.goldAccent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        if (idx < suggestions.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                modifier = Modifier.padding(horizontal = 14.dp)
                            )
                        }
                    }
                }
            }
        }

        if (hasUnfilteredResults && !isSearching) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .testTag("online_search_filters_row"),
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(OnlineSearchFilter.entries, key = { it.name }) { filterOption ->
                    val isSelected = searchFilter == filterOption
                    val label = when (filterOption) {
                        OnlineSearchFilter.ALL -> strings.filterAll
                        OnlineSearchFilter.TRACKS_ONLY -> strings.filterTracksOnly
                        OnlineSearchFilter.PLAYLISTS_ONLY -> strings.filterPlaylistsOnly
                        OnlineSearchFilter.HIRES_LOSSLESS -> strings.filterHiResLossless
                        OnlineSearchFilter.DOWNLOADED -> strings.filterDownloaded
                    }
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectSearchFilter(filterOption) },
                        label = { Text(label, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accents.goldAccent,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            borderColor = accents.cardBorder,
                            selectedBorderColor = accents.goldAccent
                        ),
                        modifier = Modifier.testTag("online_filter_${filterOption.name.lowercase()}")
                    )
                }
                if (availablePlatforms.size > 1) {
                    items(availablePlatforms, key = { "plat_${it.name}" }) { platform ->
                        val isPlatSelected = selectedPlatformFilter == platform
                        FilterChip(
                            selected = isPlatSelected,
                            onClick = { onTogglePlatformFilter(platform) },
                            label = { Text(platform.displayName, maxLines = 1) },
                            leadingIcon = if (isPlatSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = accents.hiResGoldBg,
                                selectedLabelColor = accents.goldSoft,
                                selectedLeadingIconColor = accents.goldAccent,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isPlatSelected,
                                borderColor = accents.cardBorder,
                                selectedBorderColor = accents.goldAccent
                            ),
                            modifier = Modifier.testTag("online_platform_filter_${platform.name.lowercase()}")
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = resolvingTrackUri != null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 10.dp)
                    .testTag("resolving_stream_banner"),
                shape = RoundedCornerShape(14.dp),
                color = accents.hiResGoldBg,
                border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = accents.goldAccent
                    )
                    Text(
                        text = "Menyiapkan stream audio berkualitas tinggi...",
                        style = MaterialTheme.typography.bodySmall,
                        color = accents.goldSoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (isSearching) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(color = accents.goldAccent)
                    Text(
                        text = "Mencari lagu lintas platform...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else if (error != null) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudOff,
                        contentDescription = null,
                        tint = accents.goldAccent,
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = onSearch,
                        colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent),
                        modifier = Modifier.testTag("online_retry_button")
                    ) {
                        Text(strings.onlineRetry, color = MaterialTheme.colorScheme.onPrimary)
                    }
                }
            }
        } else if (tracks.isEmpty() && playlists.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Public,
                        contentDescription = null,
                        tint = accents.goldAccent,
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = if (hasUnfilteredResults) strings.noFilteredResultsHint else strings.onlineEmptyHint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    if (hasUnfilteredResults) {
                        OutlinedButton(
                            onClick = onResetFilters,
                            border = BorderStroke(1.dp, accents.goldAccent.copy(alpha = 0.65f)),
                            modifier = Modifier.testTag("online_reset_filters_button")
                        ) {
                            Text(strings.resetFilterAction, color = accents.goldSoft)
                        }
                    } else if (powerDataSaverEnabled) {
                        Button(
                            onClick = onLoadTrending,
                            colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent),
                            modifier = Modifier.testTag("online_load_trending_button")
                        ) {
                            Text(strings.loadTrendingOnlineAction, color = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 90.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (playlists.isNotEmpty()) {
                    item(key = "online_playlists_section") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp, bottom = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.QueueMusic,
                                    contentDescription = null,
                                    tint = accents.goldAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = strings.onlinePlaylistSuggestions,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = accents.goldSoft
                                )
                            }

                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(playlists, key = { "${it.platform.name}:${it.id}" }) { playlist ->
                                    OnlinePlaylistSuggestionCard(
                                        playlist = playlist,
                                        onClick = {
                                            keyboardController?.hide()
                                            focusManager.clearFocus()
                                            onOpenPlaylist(playlist)
                                        },
                                        onSaveClick = {
                                            onSavePlaylist(playlist, playlist.preloadedTracks)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (tracks.isNotEmpty()) {
                    item(key = "online_tracks_header") {
                        Text(
                            text = if (query.isBlank()) strings.onlineTrendingLabel else strings.onlineTracksResultsLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = accents.goldSoft,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)
                        )
                    }

                    items(tracks, key = { it.stableId }) { track ->
                        Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                            TrackRowItem(
                                track = track,
                                isCurrentTrack = track.stableId == currentTrackUri || track.uriString == currentTrackUri,
                                onPlayClick = {
                                    keyboardController?.hide()
                                    focusManager.clearFocus()
                                    runCatching {
                                        val targetQueue = if (smartShuffleEnabled) listOf(track) else tracks
                                        onPlayTrack(track, targetQueue)
                                    }
                                },
                                onToggleFavorite = { onToggleFavorite(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) },
                                onShowDetails = { onShowDetails(track) },
                                isOnlineStream = true,
                                isResolvingStream = resolvingTrackUri == track.uriString || resolvingTrackUri == track.stableId,
                                downloadProgress = downloadingTrackProgress[track.stableId],
                                isDownloaded = track.stableId in downloadedTrackIds,
                                onDownloadClick = { onDownloadTrack(track) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (selectedPlaylist != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onClosePlaylist,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            OnlinePlaylistBottomSheetContent(
                playlist = selectedPlaylist,
                tracks = selectedPlaylistTracks,
                isLoading = isLoadingPlaylistTracks,
                resolvingTrackUri = resolvingTrackUri,
                currentTrackUri = currentTrackUri,
                onPlayAll = {
                    keyboardController?.hide()
                    focusManager.clearFocus()
                    if (selectedPlaylistTracks.isNotEmpty()) {
                        onPlayTrack(selectedPlaylistTracks.first(), selectedPlaylistTracks)
                    }
                },
                onSavePlaylist = {
                    onSavePlaylist(selectedPlaylist, selectedPlaylistTracks)
                },
                onPlayTrack = { track ->
                    keyboardController?.hide()
                    focusManager.clearFocus()
                    onPlayTrack(track, selectedPlaylistTracks)
                },
                onToggleFavorite = onToggleFavorite,
                onAddToPlaylist = onAddToPlaylist,
                onShowDetails = onShowDetails,
                downloadingTrackProgress = downloadingTrackProgress,
                downloadedTrackIds = downloadedTrackIds,
                onDownloadTrack = onDownloadTrack
            )
        }
    }
}

@Composable
private fun OnlinePlaylistSuggestionCard(
    playlist: OnlinePlaylistSuggestion,
    onClick: () -> Unit,
    onSaveClick: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current

    Surface(
        modifier = Modifier
            .width(158.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("online_playlist_card_${playlist.id}"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.6.dp, accents.cardBorder)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
            ) {
                RemoteArtworkBox(
                    imageUrl = playlist.artworkUrl,
                    contentDescription = playlist.title,
                    cornerRadius = 0.dp,
                    artSizePx = 240,
                    modifier = Modifier.fillMaxSize()
                )

                PlatformAppIconBadge(
                    platform = playlist.platform,
                    size = 24.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                )

                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(7.dp)
                        .size(30.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onSaveClick)
                        .testTag("save_online_playlist_${playlist.id}"),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.9f),
                    border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.7f))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.PlaylistAdd,
                            contentDescription = strings.savePlaylistAction,
                            tint = accents.goldAccent,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = playlist.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = accents.goldSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = if (playlist.trackCount > 0) {
                    "${playlist.creator} • ${String.format(strings.songsCountFormat, playlist.trackCount)}"
                } else {
                    playlist.creator
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun OnlinePlaylistBottomSheetContent(
    playlist: OnlinePlaylistSuggestion,
    tracks: List<TrackEntity>,
    isLoading: Boolean,
    resolvingTrackUri: String?,
    currentTrackUri: String?,
    onPlayAll: () -> Unit,
    onSavePlaylist: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onAddToPlaylist: (TrackEntity) -> Unit,
    onShowDetails: (TrackEntity) -> Unit,
    downloadingTrackProgress: Map<String, Int>,
    downloadedTrackIds: Set<String>,
    onDownloadTrack: (TrackEntity) -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RemoteArtworkBox(
                imageUrl = playlist.artworkUrl,
                contentDescription = playlist.title,
                cornerRadius = 14.dp,
                artSizePx = 180,
                modifier = Modifier.size(64.dp)
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = accents.goldSoft,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PlatformAppIconBadge(
                        platform = playlist.platform,
                        size = 20.dp
                    )
                    Text(
                        text = playlist.creator,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (tracks.isNotEmpty()) {
                Button(
                    onClick = onPlayAll,
                    colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("online_playlist_play_all")
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(strings.onlinePlayAll, color = MaterialTheme.colorScheme.onPrimary, maxLines = 1)
                }
            }
            OutlinedButton(
                onClick = onSavePlaylist,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, accents.goldAccent.copy(alpha = 0.65f)),
                modifier = Modifier
                    .weight(1f)
                    .testTag("save_online_playlist_sheet")
            ) {
                Icon(
                    imageVector = Icons.Outlined.PlaylistAdd,
                    contentDescription = null,
                    tint = accents.goldAccent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(strings.savePlaylistAction, color = accents.goldSoft, maxLines = 1)
            }
        }

        AnimatedVisibility(visible = resolvingTrackUri != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = accents.goldAccent
                )
                Text(
                    text = "Menyiapkan stream audio...",
                    style = MaterialTheme.typography.bodySmall,
                    color = accents.goldSoft
                )
            }
        }

        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = accents.goldAccent)
            }
        } else if (tracks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 28.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = strings.onlinePlaylistEmpty,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(tracks, key = { idx, t -> "${idx}_${t.stableId}" }) { _, track ->
                    TrackRowItem(
                        track = track,
                        isCurrentTrack = track.stableId == currentTrackUri || track.uriString == currentTrackUri,
                        onPlayClick = {
                            runCatching {
                                onPlayTrack(track)
                            }
                        },
                        onToggleFavorite = { onToggleFavorite(track) },
                        onAddToPlaylist = { onAddToPlaylist(track) },
                        onShowDetails = { onShowDetails(track) },
                        isOnlineStream = true,
                        isResolvingStream = resolvingTrackUri == track.uriString || resolvingTrackUri == track.stableId,
                        downloadProgress = downloadingTrackProgress[track.stableId],
                        isDownloaded = track.stableId in downloadedTrackIds,
                        onDownloadClick = { onDownloadTrack(track) }
                    )
                }
            }
        }
    }
}
