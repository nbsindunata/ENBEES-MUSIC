package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.TrackEntity
import com.example.ui.LibraryFilterTab
import com.example.ui.components.TrackRowItem
import com.example.ui.formatListeningDurationReadable
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalAurumAccents

@Composable
fun LibraryScreen(
    tracks: List<TrackEntity>,
    hiResCount: Int,
    currentTrackUri: String?,
    isPlaying: Boolean,
    hasAudioPermission: Boolean,
    isSyncing: Boolean,
    searchQuery: String,
    selectedTab: LibraryFilterTab,
    prioritizeHiResSort: Boolean,
    darkTheme: Boolean,
    sessionListenedMs: Long,
    onSearchQueryChange: (String) -> Unit,
    onSelectTab: (LibraryFilterTab) -> Unit,
    onTogglePrioritizeHiRes: (Boolean) -> Unit,
    onToggleTheme: (Boolean) -> Unit,
    onRequestAudioPermission: () -> Unit,
    onSyncLibrary: () -> Unit,
    onImportAudioFiles: () -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onAddToPlaylist: (TrackEntity) -> Unit,
    onShowDetails: (TrackEntity) -> Unit,
    onEditTags: (TrackEntity) -> Unit,
    onRemoveTrack: (TrackEntity) -> Unit,
    onOpenInsights: () -> Unit
) {
    val accents = LocalAurumAccents.current
    val strings = LocalAppStrings.current
    var activeGroupFilter by remember { mutableStateOf<Pair<LibraryFilterTab, String>?>(null) }

    if (activeGroupFilter != null) {
        BackHandler { activeGroupFilter = null }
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

                IconButton(
                    onClick = { onToggleTheme(!darkTheme) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("theme_toggle_button")
                ) {
                    Icon(
                        imageVector = if (darkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                        contentDescription = "Ubah tema coklat gelap atau terang",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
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

        // Filter Tabs
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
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
            val grouped = remember(tracks, selectedTab) {
                when (selectedTab) {
                    LibraryFilterTab.ALBUMS -> tracks.groupBy { it.album }
                    LibraryFilterTab.ARTISTS -> tracks.groupBy { it.artist }
                    LibraryFilterTab.FOLDERS -> tracks.groupBy { it.folderName }
                    else -> emptyMap()
                }.entries.sortedBy { it.key.lowercase() }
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
                items(displayedTracks, key = { it.uriString }) { track ->
                    TrackRowItem(
                        track = track,
                        isPlaying = isPlaying,
                        isCurrentTrack = track.uriString == currentTrackUri,
                        onPlayClick = { onPlayTrack(track, displayedTracks) },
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
