package com.example.ui.screens

import com.example.ui.components.EnbeesLoadingIndicator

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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.NorthWest
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.TrackEntity
import com.example.ui.components.AlbumArtImage
import com.example.ui.displayArtist
import com.example.ui.displayTitle
import com.example.ui.components.OnlineSourceBrand
import com.example.ui.components.PlatformAppIconBadge
import com.example.ui.components.RemoteArtworkBox
import com.example.ui.components.TrackRowItem
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalAppThemeOption
import com.example.ui.theme.LocalEnbeesAccents
import com.example.ui.theme.materialForTheme
import com.example.viewmodel.OnlinePlaylistUi
import com.example.viewmodel.OnlineSearchFilterOption

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    query: String,
    tracks: List<TrackEntity>,
    playlists: List<OnlinePlaylistUi>,
    resolvingTrackUri: String?,
    selectedPlaylist: OnlinePlaylistUi?,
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
    onOpenPlaylist: (OnlinePlaylistUi) -> Unit,
    onClosePlaylist: () -> Unit,
    onSavePlaylist: (OnlinePlaylistUi, List<TrackEntity>) -> Unit,
    suggestions: List<String>,
    onSelectSuggestion: (String) -> Unit,
    smartShuffleEnabled: Boolean,
    downloadingTrackProgress: Map<String, Int>,
    downloadedTrackIds: Set<String>,
    onDownloadTrack: (TrackEntity) -> Unit,
    hasUnfilteredResults: Boolean,
    searchFilter: OnlineSearchFilterOption,
    selectedPlatformFilter: OnlineSourceBrand?,
    availablePlatforms: List<OnlineSourceBrand>,
    powerDataSaverEnabled: Boolean,
    onLoadTrending: () -> Unit,
    onSelectSearchFilter: (OnlineSearchFilterOption) -> Unit,
    onTogglePlatformFilter: (OnlineSourceBrand?) -> Unit,
    onResetFilters: () -> Unit,
    onNotInterestedTrack: (TrackEntity) -> Unit = {},
    homeSections: List<com.example.repository.OnlineHomeSection> = emptyList()
) {
    val accents = LocalEnbeesAccents.current
    val material = materialForTheme(LocalAppThemeOption.current)
    val strings = LocalAppStrings.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val dismissKeyboardAndSearch = {
        keyboardController?.hide()
        focusManager.clearFocus()
        onSearch()
    }

    // One surface, two states: the online home (discovery sections) is the
    // resting state; tapping the search pill expands it in place into the
    // search experience (field, suggestions, filters, results). Back or the
    // back arrow collapses to the home and reloads trending.
    var searchExpanded by rememberSaveable { mutableStateOf(query.isNotBlank()) }
    val showOnlineHome = !searchExpanded
    val searchFocusRequester = remember { FocusRequester() }
    val collapseSearch = {
        searchExpanded = false
        keyboardController?.hide()
        focusManager.clearFocus()
        if (query.isNotBlank()) {
            onQueryChange("")
            onLoadTrending()
        }
    }
    BackHandler(enabled = searchExpanded) { collapseSearch() }
    LaunchedEffect(searchExpanded) {
        if (searchExpanded) {
            runCatching { searchFocusRequester.requestFocus() }
            keyboardController?.show()
        }
    }
    val onlineListState = rememberLazyListState()
    val homeBarVisible by remember {
        derivedStateOf {
            onlineListState.firstVisibleItemIndex == 0 &&
                onlineListState.firstVisibleItemScrollOffset < 60
        }
    }
    LaunchedEffect(searchExpanded) {
        runCatching { onlineListState.scrollToItem(0) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (showOnlineHome) {
          AnimatedVisibility(visible = homeBarVisible) {
           Column {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 2.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = strings.onlineHomeTitle,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp, lineHeight = 30.sp),
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = strings.onlineHomeSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable { searchExpanded = true }
                        .testTag("online_search_pill_button"),
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.75.dp, accents.cardBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                            tint = accents.goldAccent,
                            modifier = Modifier.size(21.dp)
                        )
                        Text(
                            text = strings.onlineSearchPlaceholder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
                Surface(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .clickable { searchExpanded = true }
                        .testTag("online_search_circle_button"),
                    shape = CircleShape,
                    color = accents.goldAccent,
                    shadowElevation = 8.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = strings.onlineSearchAction,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(24.dp)
                        )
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
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = collapseSearch)
                        .testTag("online_search_back_button"),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.75.dp, accents.cardBorder)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = strings.cancel,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(searchFocusRequester)
                        .testTag("online_search_input"),
                    placeholder = {
                        Text(
                            text = strings.onlineSearchPlaceholder,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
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
                    shape = RoundedCornerShape(50),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accents.goldAccent,
                        unfocusedBorderColor = accents.cardBorder,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                )
                Surface(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .clickable(onClick = dismissKeyboardAndSearch)
                        .testTag("online_search_submit_button"),
                    shape = CircleShape,
                    color = accents.goldAccent,
                    shadowElevation = 8.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = strings.onlineSearchAction,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(23.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        AnimatedVisibility(
            visible = searchExpanded && suggestions.isNotEmpty() && !isSearching && query.isNotBlank()
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 8.dp)
                    .testTag("online_search_suggestions_card"),
                shape = RoundedCornerShape(material.cardRadius),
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

        if (searchExpanded && query.isNotBlank() && hasUnfilteredResults && !isSearching) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .testTag("online_search_filters_row"),
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(OnlineSearchFilterOption.entries, key = { it.name }) { filterOption ->
                    val isSelected = searchFilter == filterOption
                    val label = when (filterOption) {
                        OnlineSearchFilterOption.ALL -> strings.filterAll
                        OnlineSearchFilterOption.TRACKS_ONLY -> strings.filterTracksOnly
                        OnlineSearchFilterOption.PLAYLISTS_ONLY -> strings.filterPlaylistsOnly
                        OnlineSearchFilterOption.HIRES_LOSSLESS -> strings.filterHiResLossless
                        OnlineSearchFilterOption.DOWNLOADED -> strings.filterDownloaded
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

        if (showOnlineHome) {
            Text(
                text = strings.onlineExpertHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 10.dp)
                    .testTag("online_expert_hint")
            )
        }

        AnimatedVisibility(visible = resolvingTrackUri != null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 10.dp)
                    .testTag("resolving_stream_banner"),
                shape = RoundedCornerShape(material.cardRadius),
                color = accents.hiResGoldBg,
                border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    EnbeesLoadingIndicator(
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
                    EnbeesLoadingIndicator(color = accents.goldAccent)
                    Text(
                        text = if (showOnlineHome) "Menyiapkan beranda online..." else "Mencari lagu lintas platform...",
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
                        onClick = { if (showOnlineHome) onLoadTrending() else onSearch() },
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
                        text = when {
                            hasUnfilteredResults -> strings.noFilteredResultsHint
                            powerDataSaverEnabled -> "Mode Hemat Daya aktif — beranda tidak dimuat otomatis. Ketuk tombol di bawah untuk memuat, atau matikan di Pengaturan."
                            else -> strings.onlineEmptyHint
                        },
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
            // Slicing is remembered per bundle: the root collects
            // dozens of flows (lyrics calibration, audio output,
            // preferences), so this screen recomposes for reasons
            // that have nothing to do with the home. Re-slicing
            // and re-deduping the whole bundle on every such
            // recomposition froze the home for about two seconds
            // on open and after scrolling (device, 2026-12-28).
            val homeSlices = remember(tracks, homeSections) {
                val featured = tracks
                    .distinctBy { it.stableId }
                    .filter {
                        it.filePath.startsWith("http", ignoreCase = true) &&
                            !it.filePath.contains("waveform", ignoreCase = true)
                    }
                    .ifEmpty { tracks }
                    .take(5)
                val featuredIds = featured.map { it.stableId }.toSet()
                // Non-overlapping slices: Featured, Quick picks and
                // Speed dial used to re-show the same first songs
                // three times (device evidence 2026-12-28).
                val pool = tracks.distinctBy { it.stableId }
                val quickPicks = pool.filterNot { it.stableId in featuredIds }
                    .take(16)
                val quickPickIds = quickPicks.map { it.stableId }.toSet()
                val speedDial = pool.filterNot {
                    it.stableId in featuredIds || it.stableId in quickPickIds
                }.take(12)
                val shownIds = featuredIds + quickPickIds +
                    speedDial.map { it.stableId }.toSet()
                // Shelves are the bundle's source sections (Global
                // Top Hits, Indonesian Hits, or one Taste
                // genre/artist each), so a label always names its
                // contents and global/Indonesian never mix inside
                // a shelf. Songs already shown above are excluded.
                // Only a bundle without sections (old cache) falls
                // back to numbered chunks, never repeated titles.
                val visibleIds = pool.map { it.stableId }.toSet()
                val sectionShelves = homeSections.mapNotNull { section ->
                    val rest = section.tracks.filter {
                        it.stableId in visibleIds &&
                            it.stableId !in shownIds
                    }.distinctBy { it.stableId }
                    if (rest.isEmpty()) null
                    else section.title to rest
                }
                val shelves = if (sectionShelves.isNotEmpty()) {
                    sectionShelves
                } else {
                    pool.filterNot { it.stableId in shownIds }
                        .chunked(10)
                        .mapIndexed { index, chunk ->
                            "More songs ${index + 1}" to chunk
                        }
                }
                HomeSlices(featured, quickPicks, speedDial, shelves)
            }
            val featuredTracks = homeSlices.featured
            val quickPickTracks = homeSlices.quickPicks
            val speedDialTracks = homeSlices.speedDial
            LazyColumn(
                state = onlineListState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 90.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Online home sections (resting state): a Featured carousel
                // with the next card peeking, Quick picks in compact rows,
                // then playlists and the full trending list below, where
                // every existing action stays available.
                if (showOnlineHome && tracks.isNotEmpty()) {
                    item(key = "online_home_moods") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(
                                listOf("Feel good", "Relax", "Energize", "Commute", "Chill", "Focus", "Party", "Romance"),
                                key = { it }
                            ) { mood ->
                                Surface(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            searchExpanded = true
                                            onQueryChange(mood)
                                            onSearch()
                                        },
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(0.6.dp, accents.cardBorder)
                                ) {
                                    Text(
                                        text = mood,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }
                    }
                    item(key = "online_home_featured") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            OnlineSectionTitle(title = strings.onlineFeaturedLabel)
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(featuredTracks, key = { "featured_${it.stableId}" }, contentType = { "home_hero" }) { track ->
                                    OnlineHeroCard(
                                        track = track,
                                        label = strings.onlineFeaturedLabel,
                                        modifier = Modifier.width(292.dp),
                                        cardHeight = 340.dp,
                                        onPlayClick = {
                                            runCatching { onPlayTrack(track, tracks) }
                                        },
                                        onToggleFavorite = { onToggleFavorite(track) }
                                    )
                                }
                            }
                        }
                    }
                    if (quickPickTracks.isNotEmpty()) {
                        item(key = "online_home_quick_picks") {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                OnlineSectionTitle(title = strings.onlineQuickPicksLabel)
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                                ) {
                                    items(
                                        quickPickTracks.chunked(4),
                                        key = { chunk -> "quick_${chunk.first().stableId}" },
                                        contentType = { "home_quick_chunk" }
                                    ) { chunk ->
                                        Column(modifier = Modifier.fillParentMaxWidth(0.94f)) {
                                            chunk.forEach { track ->
                                                OnlineQuickPickRow(
                                                    track = track,
                                                    isCurrentTrack = track.stableId == currentTrackUri ||
                                                        track.uriString == currentTrackUri,
                                                    onClick = {
                                                        runCatching { onPlayTrack(track, tracks) }
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                    if (speedDialTracks.isNotEmpty()) {
                        item(key = "online_home_speed_dial") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OnlineSectionTitle(title = "Speed dial")
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(
                                        speedDialTracks.chunked(3),
                                        key = { chunk -> "dial_${chunk.first().stableId}" },
                                        contentType = { "home_dial_chunk" }
                                    ) { chunk ->
                                        Column(
                                            modifier = Modifier.width(112.dp),
                                            verticalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            chunk.forEach { track ->
                                                Column(
                                                    modifier = Modifier
                                                        .width(112.dp)
                                                        .clip(RoundedCornerShape(14.dp))
                                                        .clickable {
                                                            runCatching { onPlayTrack(track, tracks) }
                                                        }
                                                ) {
                                                    AlbumArtImage(
                                                        track = track,
                                                        modifier = Modifier.size(112.dp),
                                                        cornerRadius = 14.dp,
                                                        artSizePx = 308
                                                    )
                                                    Spacer(modifier = Modifier.height(5.dp))
                                                    Text(
                                                        text = track.displayTitle(),
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = track.displayArtist(),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    }
                    if (showOnlineHome && tracks.isNotEmpty()) {
                        val shelfChunks = homeSlices.shelves
                        items(
                            shelfChunks.indices.toList(),
                            key = { "home_shelf_$it" },
                            contentType = { "home_shelf" }
                        ) { shelfIndex ->
                            val (shelfTitle, shelfTracks) = shelfChunks[shelfIndex]
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OnlineSectionTitle(title = shelfTitle)
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(shelfTracks, key = { "shelf_${shelfIndex}_${it.stableId}" }, contentType = { "home_shelf_card" }) { track ->
                                        Column(
                                            modifier = Modifier
                                                .width(132.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .clickable {
                                                    runCatching { onPlayTrack(track, tracks) }
                                                }
                                        ) {
                                            AlbumArtImage(
                                                track = track,
                                                modifier = Modifier.size(132.dp),
                                                cornerRadius = 14.dp,
                                                artSizePx = 360
                                            )
                                            Spacer(modifier = Modifier.height(5.dp))
                                            Text(
                                                text = track.displayTitle(),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = track.displayArtist(),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                if (playlists.isNotEmpty() && !showOnlineHome) {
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
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "›",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = accents.goldAccent
                                )
                            }

                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(playlists.distinctBy { "${it.platform.name}:${it.id}" }, key = { "${it.platform.name}:${it.id}" }) { playlist ->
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

                if (tracks.isNotEmpty() && !showOnlineHome) {
                    item(key = "online_tracks_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = if (showOnlineHome || query.isBlank()) strings.onlineTrendingLabel else strings.onlineTracksResultsLabel,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (showOnlineHome || query.isBlank()) {
                            }
                        }
                    }

                    if (!showOnlineHome) items(tracks.distinctBy { it.stableId }, key = { it.stableId }) { track ->
                        Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                            TrackRowItem(
                                track = track,
                                isCurrentTrack = track.stableId == currentTrackUri || track.uriString == currentTrackUri,
                                onPlayClick = {
                                    keyboardController?.hide()
                                    focusManager.clearFocus()
                                    runCatching {
                                        onPlayTrack(track, listOf(track))
                                    }
                                },
                                onToggleFavorite = { onToggleFavorite(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) },
                                onShowDetails = { onShowDetails(track) },
                                isOnlineStream = true,
                                isResolvingStream = resolvingTrackUri == track.uriString || resolvingTrackUri == track.stableId,
                                downloadProgress = downloadingTrackProgress[track.stableId],
                                isDownloaded = track.stableId in downloadedTrackIds,
                                onDownloadClick = { onDownloadTrack(track) },
                                onNotInterested = { onNotInterestedTrack(track) },
                                showPlatformBadge = !showOnlineHome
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
                onDownloadTrack = onDownloadTrack,
                onNotInterestedTrack = onNotInterestedTrack
            )
        }
    }
}


private data class HomeSlices(
    val featured: List<TrackEntity>,
    val quickPicks: List<TrackEntity>,
    val speedDial: List<TrackEntity>,
    val shelves: List<Pair<String, List<TrackEntity>>>
)

@Composable
private fun OnlineSectionTitle(title: String) {
    val accents = LocalEnbeesAccents.current
    val material = materialForTheme(LocalAppThemeOption.current)
    Row(
        modifier = Modifier.padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "›",
            style = MaterialTheme.typography.titleLarge,
            color = accents.goldAccent
        )
    }
}

@Composable
private fun OnlineQuickPickRow(
    track: TrackEntity,
    isCurrentTrack: Boolean,
    onClick: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val material = materialForTheme(LocalAppThemeOption.current)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(material.cardRadius))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp)
            .testTag("online_quick_pick_${track.stableId}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AlbumArtImage(
            track = track,
            modifier = Modifier.size(52.dp),
            cornerRadius = 12.dp,
            artSizePx = 180
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.displayTitle(),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (isCurrentTrack) accents.goldSoft else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.displayArtist(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Filled.PlayArrow,
            contentDescription = null,
            tint = accents.goldAccent,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun OnlineHeroCard(
    track: TrackEntity,
    label: String,
    onPlayClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    cardHeight: Dp = 320.dp
) {
    val accents = LocalEnbeesAccents.current
    val material = materialForTheme(LocalAppThemeOption.current)
    val strings = LocalAppStrings.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(cardHeight)
            .clip(RoundedCornerShape((material.cardRadius.value + 6f).dp))
            .clickable(onClick = onPlayClick)
            .testTag("online_home_hero_card")
    ) {
        AlbumArtImage(
            track = track,
            modifier = Modifier.fillMaxSize(),
            cornerRadius = 28.dp,
            artSizePx = 720
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.25f),
                            Color.Black.copy(alpha = 0.88f)
                        )
                    )
                )
        )
        Surface(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(16.dp),
            shape = RoundedCornerShape(50),
            color = Color.Black.copy(alpha = 0.45f),
            border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.35f))
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = track.displayTitle(),
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 28.sp, lineHeight = 32.sp),
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.displayArtist(),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.82f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onPlayClick)
                        .testTag("online_home_hero_play_button"),
                    shape = RoundedCornerShape(50),
                    color = Color.White
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            text = strings.play,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.Black
                        )
                    }
                }
                Surface(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onToggleFavorite)
                        .testTag("online_home_hero_favorite_button"),
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.18f),
                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.45f))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.FavoriteBorder,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OnlinePlaylistSuggestionCard(
    playlist: OnlinePlaylistUi,
    onClick: () -> Unit,
    onSaveClick: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val material = materialForTheme(LocalAppThemeOption.current)
    val strings = LocalAppStrings.current

    Surface(
        modifier = Modifier
            .width(158.dp)
            .clip(RoundedCornerShape(material.cardRadius))
            .clickable(onClick = onClick)
            .testTag("online_playlist_card_${playlist.id}"),
        shape = RoundedCornerShape(material.cardRadius),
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

                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(7.dp)
                        .minimumInteractiveComponentSize()
                        .size(32.dp)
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
    playlist: OnlinePlaylistUi,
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
    onDownloadTrack: (TrackEntity) -> Unit,
    onNotInterestedTrack: (TrackEntity) -> Unit = {}
) {
    val accents = LocalEnbeesAccents.current
    val material = materialForTheme(LocalAppThemeOption.current)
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
                    shape = RoundedCornerShape(material.cardRadius),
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
                shape = RoundedCornerShape(material.cardRadius),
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
                EnbeesLoadingIndicator(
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
                EnbeesLoadingIndicator(color = accents.goldAccent)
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
                        onDownloadClick = { onDownloadTrack(track) },
                        onNotInterested = { onNotInterestedTrack(track) }
                    )
                }
            }
        }
    }
}
