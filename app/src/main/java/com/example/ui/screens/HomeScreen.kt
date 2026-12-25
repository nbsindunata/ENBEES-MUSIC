package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.TrackEntity
import com.example.ui.components.EnbeesBrandLogo
import com.example.ui.components.EnbeesIcons
import com.example.ui.components.OnlineSourceBrand
import com.example.ui.components.TrackRowItem
import com.example.ui.formatListeningDurationReadable
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.EnbeesThemeOrnamentDivider
import com.example.ui.theme.LocalAppThemeOption
import com.example.ui.theme.LocalEnbeesAccents
import com.example.ui.theme.enbeesCardTexture
import com.example.ui.theme.materialForTheme
import com.example.viewmodel.LibraryFilterTab
import com.example.viewmodel.LibrarySortOption
import com.example.viewmodel.OnlinePlaylistUi
import com.example.viewmodel.OnlineSearchFilterOption

@Composable
fun HomeScreen(
    tracks: List<TrackEntity>,
    hiResCount: Int,
    currentTrackUri: String?,
    hasAudioPermission: Boolean,
    isLibraryLoaded: Boolean = true,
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
    onlinePlaylists: List<OnlinePlaylistUi>,
    resolvingOnlineTrackUri: String?,
    selectedOnlinePlaylist: OnlinePlaylistUi?,
    selectedPlaylistTracks: List<TrackEntity>,
    isLoadingPlaylistTracks: Boolean,
    isSearchingOnline: Boolean,
    onlineError: String?,
    onSetOnlineMode: (Boolean) -> Unit,
    onOnlineQueryChange: (String) -> Unit,
    onSearchOnline: () -> Unit,
    onPlayOnlineTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onOpenOnlinePlaylist: (OnlinePlaylistUi) -> Unit,
    onCloseOnlinePlaylist: () -> Unit,
    onSaveOnlinePlaylist: (OnlinePlaylistUi, List<TrackEntity>) -> Unit = { _, _ -> },
    onlineSuggestions: List<String> = emptyList(),
    onSelectOnlineSuggestion: (String) -> Unit = {},
    smartShuffleEnabled: Boolean = true,
    downloadingTrackProgress: Map<String, Int> = emptyMap(),
    downloadedTrackIds: Set<String> = emptySet(),
    onDownloadOnlineTrack: (TrackEntity) -> Unit = {},
    hasUnfilteredOnlineResults: Boolean = false,
    onlineSearchFilter: OnlineSearchFilterOption = OnlineSearchFilterOption.ALL,
    selectedOnlinePlatformFilter: OnlineSourceBrand? = null,
    availableOnlinePlatforms: List<OnlineSourceBrand> = emptyList(),
    powerDataSaverEnabled: Boolean = false,
    onLoadTrendingOnline: () -> Unit = {},
    onSelectOnlineSearchFilter: (OnlineSearchFilterOption) -> Unit = {},
    onToggleOnlinePlatformFilter: (OnlineSourceBrand?) -> Unit = {},
    onResetOnlineFilters: () -> Unit = {},
    onNotInterestedTrack: (TrackEntity) -> Unit = {}
) {
    val accents = LocalEnbeesAccents.current
    val material = materialForTheme(LocalAppThemeOption.current)
    // Manuscript/plaque themes use squared controls; the rest keep pills.
    val pillRadius = if (material.doubleBorder) 8.dp else 50.dp
    val strings = LocalAppStrings.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var activeGroupFilter by remember { mutableStateOf<Pair<LibraryFilterTab, String>?>(null) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    // Scrolling the song list folds the search field + category grid away
    // so rows get the full height; search returns as a button beside
    // Putar Semua. Scrolling back to the top unfolds everything.
    val trackListState = rememberLazyListState()
    var searchForcedOpen by remember { mutableStateOf(false) }
    val headerCollapsed by remember {
        derivedStateOf {
            trackListState.firstVisibleItemIndex >= 2 ||
                (trackListState.firstVisibleItemIndex == 1 &&
                    trackListState.firstVisibleItemScrollOffset > 60)
        }
    }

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
                LibraryFilterTab.GENRES -> tracks.filter { normalizedGenreName(it.genre) == group.second }
                LibraryFilterTab.FOLDERS -> tracks.filter { it.folderName == group.second }
                else -> tracks
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                EnbeesBrandLogo(
                    modifier = Modifier.size(38.dp),
                    cornerRadius = 12.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.appName,
                        style = MaterialTheme.typography.headlineSmall,
                        color = accents.goldSoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = String.format(strings.librarySubtitleFormat, tracks.size, hiResCount),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(pillRadius))
                        .clickable(onClick = onOpenInsights)
                        .testTag("session_timer_pill"),
                    shape = RoundedCornerShape(pillRadius),
                    color = accents.hiResGoldBg,
                    border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.55f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = EnbeesIcons.Clock,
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
                            imageVector = EnbeesIcons.SyncArrows,
                            contentDescription = "Sinkronkan pustaka",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        EnbeesThemeOrnamentDivider(modifier = Modifier.padding(bottom = 6.dp))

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
                    .clip(RoundedCornerShape(pillRadius))
                    .clickable { onSetOnlineMode(false) }
                    .testTag("mode_local_library_button"),
                shape = RoundedCornerShape(pillRadius),
                color = if (!isOnlineMode) accents.goldAccent else MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    width = 0.75.dp,
                    color = if (!isOnlineMode) accents.goldAccent else accents.cardBorder
                )
            ) {
                Row(
                    modifier = Modifier.padding(vertical = 7.dp, horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
                ) {
                    Icon(
                        imageVector = EnbeesIcons.Library,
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
                    .clip(RoundedCornerShape(pillRadius))
                    .clickable { onSetOnlineMode(true) }
                    .testTag("mode_online_stream_button"),
                shape = RoundedCornerShape(pillRadius),
                color = if (isOnlineMode) accents.goldAccent else MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    width = 0.75.dp,
                    color = if (isOnlineMode) accents.goldAccent else accents.cardBorder
                )
            ) {
                Row(
                    modifier = Modifier.padding(vertical = 7.dp, horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
                ) {
                    Icon(
                        imageVector = EnbeesIcons.HomeMark,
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
            SearchScreen(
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
                onResetFilters = onResetOnlineFilters,
                onNotInterestedTrack = onNotInterestedTrack
            )
            return@Column
        }

        AnimatedVisibility(
            visible = !headerCollapsed || searchForcedOpen || searchQuery.isNotBlank(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                        imageVector = EnbeesIcons.SearchLens,
                        contentDescription = null,
                        tint = accents.goldAccent
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(EnbeesIcons.CloseX, contentDescription = "Hapus pencarian")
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
                shape = RoundedCornerShape(material.cardRadius),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accents.goldAccent,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            )

            Surface(
                modifier = Modifier
                    .height(48.dp)
                    .clip(RoundedCornerShape(material.cardRadius))
                    .clickable(onClick = onImportAudioFiles)
                    .testTag("import_audio_button"),
                shape = RoundedCornerShape(material.cardRadius),
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(1.dp, accents.goldAccent.copy(alpha = 0.6f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = EnbeesIcons.MusicNote,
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
        }

        if (tracks.isNotEmpty() && activeGroupFilter == null && searchQuery.isBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            AnimatedVisibility(
                visible = !headerCollapsed,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
            Column {
            if (selectedTab == LibraryFilterTab.ALL) {
                // Category grid (ReChord-inspired grouping, Enbees styling):
                // the library opens on Lagu/Hi-Res/Album/Artis/Genre/Folder
                // cards instead of a tall stats strip + chip row, so the
                // song list below starts higher and breathes.
                val categories = listOf(
                    Triple(EnbeesIcons.MusicNote, strings.libraryStatTracks, tracks.size) to LibraryFilterTab.ALL,
                    Triple(EnbeesIcons.HiRes, strings.tabHiRes, hiResCount) to LibraryFilterTab.HIRES,
                    Triple(EnbeesIcons.VinylDisc, strings.tabAlbums, tracks.map { it.album }.distinct().size) to LibraryFilterTab.ALBUMS,
                    Triple(EnbeesIcons.Artist, strings.tabArtists, tracks.map { it.artist }.distinct().size) to LibraryFilterTab.ARTISTS,
                    Triple(EnbeesIcons.Sparkles, "Genre", tracks.map { normalizedGenreName(it.genre) }.distinct().size) to LibraryFilterTab.GENRES,
                    Triple(EnbeesIcons.Folder, strings.tabFolders, tracks.map { it.folderName }.distinct().size) to LibraryFilterTab.FOLDERS
                )
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    categories.chunked(3).forEach { rowItems ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            rowItems.forEach { (info, tab) ->
                                LibraryCategoryCard(
                                    motif = tab.name,
                                    icon = info.first,
                                    label = info.second,
                                    count = info.third,
                                    modifier = Modifier.weight(1f),
                                    testTag = "library_category_${tab.name.lowercase()}"
                                ) {
                                    activeGroupFilter = null
                                    onSelectTab(tab)
                                }
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(pillRadius))
                            .clickable {
                                activeGroupFilter = null
                                onSelectTab(LibraryFilterTab.ALL)
                            }
                            .testTag("library_back_to_categories"),
                        shape = RoundedCornerShape(pillRadius),
                        color = accents.hiResGoldBg,
                        border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = EnbeesIcons.ArrowBack,
                                contentDescription = null,
                                tint = accents.goldAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = when (selectedTab) {
                                    LibraryFilterTab.HIRES -> strings.tabHiRes
                                    LibraryFilterTab.ALBUMS -> strings.tabAlbums
                                    LibraryFilterTab.ARTISTS -> strings.tabArtists
                                    LibraryFilterTab.GENRES -> "Genre"
                                    LibraryFilterTab.FOLDERS -> strings.tabFolders
                                    LibraryFilterTab.ALL -> strings.tabAll
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = accents.goldSoft,
                                maxLines = 1
                            )
                        }
                    }
                    Text(
                        text = "${tracks.size} ${strings.libraryStatTracks.lowercase()}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
            }
            }

            if (displayedTracks.isNotEmpty() &&
                selectedTab != LibraryFilterTab.ALBUMS &&
                selectedTab != LibraryFilterTab.ARTISTS &&
                selectedTab != LibraryFilterTab.GENRES &&
                selectedTab != LibraryFilterTab.FOLDERS
            ) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(pillRadius))
                            .clickable { onPlayTrack(displayedTracks.first(), displayedTracks) }
                            .testTag("library_play_all_button"),
                        shape = RoundedCornerShape(pillRadius),
                        color = accents.goldAccent
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = EnbeesIcons.Play,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                text = strings.libraryPlayAll,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(pillRadius))
                            .clickable { onPlayTrack(displayedTracks.random(), displayedTracks) }
                            .testTag("library_shuffle_button"),
                        shape = RoundedCornerShape(pillRadius),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.9.dp, accents.goldAccent.copy(alpha = 0.65f))
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = EnbeesIcons.Shuffle,
                                contentDescription = null,
                                tint = accents.goldAccent,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                text = strings.libraryShuffle,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = accents.goldSoft
                            )
                        }
                    }
                    if (headerCollapsed) {
                        Surface(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(material.cardRadius))
                                .clickable {
                                    searchForcedOpen = !searchForcedOpen
                                    if (!searchForcedOpen) {
                                        keyboardController?.hide()
                                        focusManager.clearFocus()
                                    }
                                }
                                .testTag("library_search_toggle_button"),
                            shape = RoundedCornerShape(material.cardRadius),
                            color = accents.hiResGoldBg,
                            border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.6f))
                        ) {
                            Icon(
                                imageVector = if (searchForcedOpen) EnbeesIcons.CloseX else EnbeesIcons.SearchLens,
                                contentDescription = strings.searchPlaceholder,
                                tint = accents.goldAccent,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(18.dp)
                            )
                        }
                    }
                    Box {
                        Surface(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(material.cardRadius))
                                .clickable { sortMenuExpanded = true }
                                .testTag("library_sort_button"),
                            shape = RoundedCornerShape(material.cardRadius),
                            color = accents.hiResGoldBg,
                            border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.6f))
                        ) {
                            Icon(
                                imageVector = EnbeesIcons.SortLines,
                                contentDescription = strings.sortLabel,
                                tint = accents.goldAccent,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(18.dp)
                            )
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
                                                imageVector = EnbeesIcons.CheckMark,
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
            }
        }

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

        if (activeGroupFilter != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { activeGroupFilter = null }) {
                    Icon(
                        imageVector = EnbeesIcons.ArrowBack,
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
                            imageVector = EnbeesIcons.Play,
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

        if (tracks.isEmpty() && !isLibraryLoaded) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    color = accents.goldAccent,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("library_initial_loading_indicator")
                )
            }
        } else if (tracks.isEmpty()) {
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
                            imageVector = EnbeesIcons.Library,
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
        } else if (activeGroupFilter == null && (selectedTab == LibraryFilterTab.ALBUMS || selectedTab == LibraryFilterTab.ARTISTS || selectedTab == LibraryFilterTab.GENRES || selectedTab == LibraryFilterTab.FOLDERS)) {
            val grouped = remember(tracks, selectedTab, sortOption) {
                val rawMap = when (selectedTab) {
                    LibraryFilterTab.ALBUMS -> tracks.groupBy { it.album }
                    LibraryFilterTab.ARTISTS -> tracks.groupBy { it.artist }
                    LibraryFilterTab.GENRES -> tracks.groupBy { normalizedGenreName(it.genre) }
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
                LibraryFilterTab.ALBUMS -> EnbeesIcons.VinylDisc
                LibraryFilterTab.ARTISTS -> EnbeesIcons.Artist
                LibraryFilterTab.GENRES -> EnbeesIcons.Sparkles
                else -> EnbeesIcons.Folder
            }

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (selectedTab == LibraryFilterTab.GENRES) {
                    items(grouped.chunked(2), key = { row -> row.joinToString("|") { it.key } }) { rowEntries ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            rowEntries.forEach { entry ->
                                val hiResInside = entry.value.count { it.isHiRes || it.isLossless }
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(material.cardRadius))
                                        .clickable { activeGroupFilter = selectedTab to entry.key }
                                        .testTag("library_genre_${entry.key.lowercase().replace(' ', '_')}"),
                                    shape = RoundedCornerShape(material.cardRadius),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(material.borderWidth, accents.cardBorder)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(54.dp)
                                                .clip(RoundedCornerShape(material.artworkRadius))
                                                .background(
                                                    Brush.linearGradient(
                                                        listOf(
                                                            accents.hiResGoldBg,
                                                            MaterialTheme.colorScheme.primaryContainer
                                                        )
                                                    )
                                                )
                                        ) {
                                            val motifAccent = accents.goldAccent
                                            val motifSoft = accents.goldSoft
                                            Canvas(modifier = Modifier.matchParentSize()) {
                                                drawGenreMotif(entry.key, motifAccent, motifSoft)
                                            }
                                        }
                                        Text(
                                            text = entry.key,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${entry.value.size} lagu" +
                                                if (hiResInside > 0) " • $hiResInside Hi-Res" else "",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                            if (rowEntries.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
                items(
                    if (selectedTab == LibraryFilterTab.GENRES) emptyList() else grouped,
                    key = { it.key }
                ) { entry ->
                    val hiResInside = entry.value.count { it.isHiRes || it.isLossless }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(material.cardRadius))
                            .clickable { activeGroupFilter = selectedTab to entry.key },
                        shape = RoundedCornerShape(material.cardRadius),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            material.borderWidth,
                            if (material.doubleBorder) accents.goldAccent.copy(alpha = 0.65f)
                            else accents.cardBorder
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .enbeesCardTexture(material, accents.goldAccent)
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(material.artworkRadius))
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
                state = trackListState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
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

@Composable
private fun LibraryCategoryCard(
    motif: String,
    icon: ImageVector,
    label: String,
    count: Int,
    modifier: Modifier = Modifier,
    testTag: String,
    onClick: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val material = materialForTheme(LocalAppThemeOption.current)
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(material.cardRadius))
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(material.cardRadius),
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.9f),
        border = BorderStroke(material.borderWidth, accents.cardBorder.copy(alpha = 0.8f))
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .background(
                        Brush.linearGradient(
                            listOf(accents.hiResGoldBg, MaterialTheme.colorScheme.primaryContainer)
                        )
                    )
            ) {
                val motifAccent = accents.goldAccent
                val motifSoft = accents.goldSoft
                Canvas(modifier = Modifier.matchParentSize()) {
                    drawCategoryMotif(motif, motifAccent, motifSoft)
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 10.dp, bottom = 8.dp)
                        .size(28.dp)
                        .clip(RoundedCornerShape(material.artworkRadius))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accents.goldAccent,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = accents.goldSoft,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Abstract vector illustration per library category, drawn in the active
 * theme's accent colours so it follows all 18 themes. Original shapes:
 * vinyl + tonearm, crystal waveform, fanned sleeves, vintage mic,
 * guitar crossed with drumsticks, and a vinyl crate.
 */
private fun DrawScope.drawCategoryMotif(kind: String, accent: Color, soft: Color) {
    val w = size.width
    val h = size.height
    // faint vinyl rings texture on every card
    for (i in 0..2) {
        drawCircle(
            color = soft.copy(alpha = 0.10f),
            radius = h * (0.55f + i * 0.28f),
            center = Offset(w * 0.92f, h * 0.1f),
            style = Stroke(width = 1.2f)
        )
    }
    when (kind) {
        "HIRES" -> {
            val bars = listOf(0.25f, 0.55f, 0.9f, 0.45f, 1f, 0.65f, 0.35f, 0.75f)
            bars.forEachIndexed { i, frac ->
                val x = w * 0.42f + i * w * 0.07f
                val barH = h * 0.72f * frac
                drawLine(
                    color = if (i % 2 == 0) accent else soft,
                    start = Offset(x, h * 0.86f - barH),
                    end = Offset(x, h * 0.86f),
                    strokeWidth = w * 0.028f,
                    cap = StrokeCap.Round
                )
            }
        }
        "ALBUMS" -> {
            listOf(-14f, 0f, 14f).forEachIndexed { i, angle ->
                rotate(angle, pivot = Offset(w * 0.72f, h * 0.95f)) {
                    drawRoundRect(
                        color = (if (i == 1) accent else soft).copy(alpha = 0.55f + i * 0.18f),
                        topLeft = Offset(w * 0.58f, h * 0.12f),
                        size = Size(h * 0.78f, h * 0.78f),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f, 6f),
                        style = Stroke(width = 2.4f)
                    )
                }
            }
        }
        "ARTISTS" -> {
            drawCircle(color = soft.copy(alpha = 0.22f), radius = h * 0.42f, center = Offset(w * 0.74f, h * 0.42f))
            drawRoundRect(
                color = accent,
                topLeft = Offset(w * 0.70f, h * 0.10f),
                size = Size(w * 0.085f, h * 0.46f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(18f, 18f)
            )
            drawArc(
                color = soft,
                startAngle = 15f,
                sweepAngle = 150f,
                useCenter = false,
                topLeft = Offset(w * 0.63f, h * 0.28f),
                size = Size(w * 0.23f, h * 0.62f),
                style = Stroke(width = 2.6f, cap = StrokeCap.Round)
            )
            drawLine(soft, Offset(w * 0.745f, h * 0.78f), Offset(w * 0.745f, h * 0.96f), 2.6f, StrokeCap.Round)
        }
        "GENRES" -> drawGuitarAndDrum(accent, soft)
        "FOLDERS" -> {
            for (i in 0..4) {
                val x = w * 0.52f + i * w * 0.085f
                drawLine(
                    color = if (i % 2 == 0) soft.copy(alpha = 0.75f) else accent.copy(alpha = 0.8f),
                    start = Offset(x, h * 0.18f),
                    end = Offset(x - w * 0.02f, h * 0.72f),
                    strokeWidth = 3f,
                    cap = StrokeCap.Round
                )
            }
            val crate = Path().apply {
                moveTo(w * 0.46f, h * 0.62f)
                lineTo(w * 0.96f, h * 0.62f)
                lineTo(w * 0.90f, h * 0.98f)
                lineTo(w * 0.52f, h * 0.98f)
                close()
            }
            drawPath(crate, color = accent.copy(alpha = 0.35f))
            drawPath(crate, color = accent, style = Stroke(width = 2.4f))
        }
        else -> { // ALL: vinyl + tonearm
            val center = Offset(w * 0.76f, h * 0.52f)
            drawCircle(color = accent.copy(alpha = 0.85f), radius = h * 0.44f, center = center)
            drawCircle(color = soft.copy(alpha = 0.5f), radius = h * 0.30f, center = center, style = Stroke(1.6f))
            drawCircle(color = soft, radius = h * 0.13f, center = center)
            drawLine(
                color = soft,
                start = Offset(w * 0.52f, h * 0.08f),
                end = Offset(w * 0.70f, h * 0.38f),
                strokeWidth = 3f,
                cap = StrokeCap.Round
            )
            drawCircle(color = soft, radius = 4f, center = Offset(w * 0.52f, h * 0.08f))
        }
    }
}

private fun DrawScope.drawGuitarAndDrum(accent: Color, soft: Color) {
    val w = size.width
    val h = size.height
    // guitar body + neck, diagonal
    drawCircle(color = accent.copy(alpha = 0.9f), radius = h * 0.30f, center = Offset(w * 0.62f, h * 0.68f))
    drawCircle(color = soft.copy(alpha = 0.75f), radius = h * 0.20f, center = Offset(w * 0.70f, h * 0.52f))
    drawLine(
        color = soft,
        start = Offset(w * 0.72f, h * 0.48f),
        end = Offset(w * 0.96f, h * 0.10f),
        strokeWidth = 5f,
        cap = StrokeCap.Round
    )
    drawCircle(color = Color.Black.copy(alpha = 0.35f), radius = h * 0.10f, center = Offset(w * 0.64f, h * 0.64f))
    // drum + crossed sticks, left of the guitar
    drawOval(
        color = soft.copy(alpha = 0.85f),
        topLeft = Offset(w * 0.30f, h * 0.58f),
        size = Size(w * 0.24f, h * 0.30f),
        style = Stroke(width = 2.6f)
    )
    drawLine(accent, Offset(w * 0.30f, h * 0.22f), Offset(w * 0.44f, h * 0.60f), 3f, StrokeCap.Round)
    drawLine(accent, Offset(w * 0.56f, h * 0.22f), Offset(w * 0.42f, h * 0.60f), 3f, StrokeCap.Round)
}

/** Small abstract motif per genre family; unknown genres get vinyl rings. */
private fun DrawScope.drawGenreMotif(genre: String, accent: Color, soft: Color) {
    val g = genre.lowercase()
    val w = size.width
    val h = size.height
    when {
        "rock" in g || "metal" in g || "punk" in g -> drawGuitarAndDrum(accent, soft)
        "jazz" in g || "blues" in g || "soul" in g -> {
            val sax = Path().apply {
                moveTo(w * 0.62f, h * 0.08f)
                cubicTo(w * 0.62f, h * 0.55f, w * 0.78f, h * 0.55f, w * 0.78f, h * 0.82f)
                cubicTo(w * 0.78f, h * 1.02f, w * 0.52f, h * 1.02f, w * 0.52f, h * 0.80f)
            }
            drawPath(sax, color = accent, style = Stroke(width = 6f, cap = StrokeCap.Round))
            drawCircle(color = soft, radius = h * 0.16f, center = Offset(w * 0.52f, h * 0.78f))
            drawCircle(color = soft, radius = 4f, center = Offset(w * 0.62f, h * 0.08f))
        }
        "dangdut" in g || "koplo" in g -> {
            drawOval(
                color = accent.copy(alpha = 0.9f),
                topLeft = Offset(w * 0.52f, h * 0.30f),
                size = Size(w * 0.34f, h * 0.52f)
            )
            drawOval(
                color = soft,
                topLeft = Offset(w * 0.52f, h * 0.30f),
                size = Size(w * 0.34f, h * 0.24f),
                style = Stroke(width = 2.6f)
            )
            drawLine(soft, Offset(w * 0.46f, h * 0.10f), Offset(w * 0.62f, h * 0.38f), 3f, StrokeCap.Round)
            drawLine(soft, Offset(w * 0.92f, h * 0.10f), Offset(w * 0.76f, h * 0.38f), 3f, StrokeCap.Round)
        }
        "electronic" in g || "edm" in g || "dance" in g || "house" in g || "techno" in g -> {
            val bars = listOf(0.35f, 0.8f, 0.5f, 1f, 0.45f, 0.85f, 0.3f)
            bars.forEachIndexed { i, frac ->
                val x = w * 0.48f + i * w * 0.065f
                drawLine(
                    color = if (i % 2 == 0) accent else soft,
                    start = Offset(x, h * 0.88f - h * 0.7f * frac),
                    end = Offset(x, h * 0.88f),
                    strokeWidth = w * 0.03f,
                    cap = StrokeCap.Round
                )
            }
        }
        "classical" in g || "klasik" in g || "orchestra" in g -> {
            drawCircle(color = accent.copy(alpha = 0.9f), radius = h * 0.26f, center = Offset(w * 0.64f, h * 0.68f))
            drawCircle(color = soft.copy(alpha = 0.8f), radius = h * 0.18f, center = Offset(w * 0.74f, h * 0.46f))
            drawLine(soft, Offset(w * 0.78f, h * 0.38f), Offset(w * 0.95f, h * 0.08f), 4f, StrokeCap.Round)
            drawLine(accent, Offset(w * 0.44f, h * 0.95f), Offset(w * 0.92f, h * 0.30f), 2.2f, StrokeCap.Round)
        }
        "hip" in g || "rap" in g -> {
            val center = Offset(w * 0.72f, h * 0.52f)
            drawCircle(color = accent.copy(alpha = 0.9f), radius = h * 0.42f, center = center)
            drawCircle(color = soft.copy(alpha = 0.55f), radius = h * 0.28f, center = center, style = Stroke(1.8f))
            drawCircle(color = soft, radius = h * 0.11f, center = center)
            drawLine(soft, Offset(w * 0.50f, h * 0.10f), Offset(w * 0.66f, h * 0.36f), 3f, StrokeCap.Round)
        }
        "pop" in g || "r&b" in g -> {
            drawCircle(color = soft.copy(alpha = 0.22f), radius = h * 0.44f, center = Offset(w * 0.74f, h * 0.44f))
            drawRoundRect(
                color = accent,
                topLeft = Offset(w * 0.70f, h * 0.10f),
                size = Size(w * 0.085f, h * 0.48f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(18f, 18f)
            )
            drawArc(
                color = soft,
                startAngle = 15f,
                sweepAngle = 150f,
                useCenter = false,
                topLeft = Offset(w * 0.63f, h * 0.28f),
                size = Size(w * 0.23f, h * 0.62f),
                style = Stroke(width = 2.6f, cap = StrokeCap.Round)
            )
        }
        else -> {
            val center = Offset(w * 0.76f, h * 0.52f)
            drawCircle(color = accent.copy(alpha = 0.85f), radius = h * 0.42f, center = center)
            drawCircle(color = soft.copy(alpha = 0.5f), radius = h * 0.28f, center = center, style = Stroke(1.6f))
            drawCircle(color = soft, radius = h * 0.12f, center = center)
        }
    }
}

/** First genre tag, title-cased; blank/unknown/numeric ID3 codes group as Lainnya. */
internal fun normalizedGenreName(raw: String): String {
    val first = raw.split(';', ',').firstOrNull()?.trim().orEmpty()
    if (first.isBlank() ||
        first.equals("unknown", ignoreCase = true) ||
        first.equals("<unknown>", ignoreCase = true) ||
        first.matches(Regex("""^\(?\d+\)?$"""))
    ) {
        return "Lainnya"
    }
    return first.lowercase().split(' ', '-', '/')
        .filter { it.isNotBlank() }
        .joinToString(" ") { word ->
            when (word) {
                "r&b" -> "R&B"
                "edm" -> "EDM"
                "dj" -> "DJ"
                else -> word.replaceFirstChar { it.uppercase() }
            }
        }
        .ifBlank { "Lainnya" }
}
