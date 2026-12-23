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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LibraryAddCheck
import androidx.compose.material.icons.outlined.QueueMusic
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.DailyListeningEntity
import com.example.data.local.PlaylistEntity
import com.example.data.local.TrackEntity
import com.example.ui.components.EnbeesSurfaceCard
import com.example.ui.components.TrackRowItem
import com.example.ui.formatListeningDurationReadable
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalEnbeesAccents
import com.example.viewmodel.SmartPlaylistType
import kotlinx.coroutines.flow.Flow

@Composable
fun PlaylistsScreen(
    customPlaylists: List<PlaylistEntity>,
    last100PlayedTracks: List<TrackEntity>,
    likedOnlineTracks: List<TrackEntity>,
    longestTracks: List<TrackEntity>,
    hiResTracks: List<TrackEntity>,
    favoriteTracks: List<TrackEntity>,
    mostPlayedTracks: List<TrackEntity>,
    recentTracks: List<TrackEntity>,
    downloadingProgress: Map<String, Int>,
    downloadedTrackIds: Set<String>,
    currentTrackUri: String?,
    observePlaylistTracks: (Long) -> Flow<List<TrackEntity>>,
    observePlaylistTrackCount: (Long) -> Flow<Int>,
    onPlaySmartPlaylist: (SmartPlaylistType) -> Unit,
    onPlayCustomPlaylist: (Long) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onRemoveFromPlaylist: (Long, String) -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onAddToPlaylist: (TrackEntity) -> Unit,
    onShowDetails: (TrackEntity) -> Unit,
    onEditTags: (TrackEntity) -> Unit,
    onDownloadTrack: (TrackEntity) -> Unit,
    sessionListenedMs: Long = 0L,
    todayListenedMs: Long = 0L,
    totalAllTimeMs: Long = 0L,
    reminderMinutes: Int = 60,
    recentDays: List<DailyListeningEntity> = emptyList(),
    longestPlayedTracks: List<TrackEntity> = emptyList(),
    onSetReminderMinutes: (Int) -> Unit = {},
    onResetSessionTimer: () -> Unit = {},
    scrollToStatsNonce: Int = 0
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    val listState = rememberLazyListState()

    var selectedSmartType by remember { mutableStateOf<SmartPlaylistType?>(null) }
    var selectedCustomPlaylist by remember { mutableStateOf<PlaylistEntity?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(scrollToStatsNonce) {
        if (scrollToStatsNonce > 0) {
            selectedSmartType = null
            selectedCustomPlaylist = null
            val statsIndex = 3 + customPlaylists.size.coerceAtLeast(1)
            listState.animateScrollToItem(statsIndex)
        }
    }

    if (selectedSmartType != null || selectedCustomPlaylist != null) {
        BackHandler {
            selectedSmartType = null
            selectedCustomPlaylist = null
        }
    }

    if (selectedSmartType != null) {
        val type = selectedSmartType!!
        val tracks = when (type) {
            SmartPlaylistType.HISTORY_100 -> last100PlayedTracks
            SmartPlaylistType.LIKED_ONLINE -> likedOnlineTracks
            SmartPlaylistType.LONGEST_PLAYED -> longestTracks
            SmartPlaylistType.HIRES_MASTER -> hiResTracks
            SmartPlaylistType.FAVORITES -> favoriteTracks
            SmartPlaylistType.MOST_PLAYED -> mostPlayedTracks
            SmartPlaylistType.RECENTLY_ADDED -> recentTracks
        }
        val (smartTitle, smartSub) = when (type) {
            SmartPlaylistType.HISTORY_100 -> strings.smartHistory100Title to strings.smartHistory100Sub
            SmartPlaylistType.LIKED_ONLINE -> strings.smartLikedOnlineTitle to strings.smartLikedOnlineSub
            SmartPlaylistType.LONGEST_PLAYED -> strings.smartLongestTitle to strings.smartLongestSub
            SmartPlaylistType.HIRES_MASTER -> strings.smartHiResTitle to strings.smartHiResSub
            SmartPlaylistType.FAVORITES -> strings.smartFavoritesTitle to strings.smartFavoritesSub
            SmartPlaylistType.MOST_PLAYED -> strings.smartMostPlayedTitle to strings.smartMostPlayedSub
            SmartPlaylistType.RECENTLY_ADDED -> strings.smartRecentTitle to strings.smartRecentSub
        }
        PlaylistDetailContent(
            title = smartTitle,
            subtitle = "$smartSub • ${String.format(strings.songsCountFormat, tracks.size)}",
            tracks = tracks,
            currentTrackUri = currentTrackUri,
            isRemovable = false,
            onBack = { selectedSmartType = null },
            onPlayAll = { if (tracks.isNotEmpty()) onPlayTrack(tracks.first(), tracks) },
            onPlayTrack = onPlayTrack,
            onToggleFavorite = onToggleFavorite,
            onAddToPlaylist = onAddToPlaylist,
            onShowDetails = onShowDetails,
            onEditTags = onEditTags,
            onRemoveFromPlaylist = {},
            downloadingProgress = downloadingProgress,
            downloadedTrackIds = downloadedTrackIds,
            onDownloadTrack = onDownloadTrack
        )
        return
    }

    if (selectedCustomPlaylist != null) {
        val pl = selectedCustomPlaylist!!
        val tracks by observePlaylistTracks(pl.id)
            .collectAsStateWithLifecycle(initialValue = emptyList())
        PlaylistDetailContent(
            title = pl.name,
            subtitle = String.format(strings.songsCountFormat, tracks.size),
            tracks = tracks,
            currentTrackUri = currentTrackUri,
            isRemovable = true,
            onBack = { selectedCustomPlaylist = null },
            onPlayAll = { if (tracks.isNotEmpty()) onPlayTrack(tracks.first(), tracks) },
            onPlayTrack = onPlayTrack,
            onToggleFavorite = onToggleFavorite,
            onAddToPlaylist = onAddToPlaylist,
            onShowDetails = onShowDetails,
            onEditTags = onEditTags,
            onRemoveFromPlaylist = { track -> onRemoveFromPlaylist(pl.id, track.stableId) },
            downloadingProgress = downloadingProgress,
            downloadedTrackIds = downloadedTrackIds,
            onDownloadTrack = onDownloadTrack
        )
        return
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = strings.playlistsTitle,
                        style = MaterialTheme.typography.displaySmall,
                        color = accents.goldSoft
                    )
                    Text(
                        text = strings.playlistsSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            val smartCards = listOf(
                Triple(SmartPlaylistType.HISTORY_100, Icons.Outlined.History, last100PlayedTracks.size),
                Triple(SmartPlaylistType.LIKED_ONLINE, Icons.Outlined.Favorite, likedOnlineTracks.size),
                Triple(SmartPlaylistType.FAVORITES, Icons.Outlined.FavoriteBorder, favoriteTracks.size),
                Triple(SmartPlaylistType.LONGEST_PLAYED, Icons.Outlined.Schedule, longestTracks.size),
                Triple(SmartPlaylistType.HIRES_MASTER, Icons.Outlined.HighQuality, hiResTracks.size),
                Triple(SmartPlaylistType.MOST_PLAYED, Icons.Outlined.TrendingUp, mostPlayedTracks.size),
                Triple(SmartPlaylistType.RECENTLY_ADDED, Icons.Outlined.LibraryAddCheck, recentTracks.size)
            )

            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(smartCards, key = { it.first.name }) { (type, icon, count) ->
                    SmartPlaylistCard(
                        type = type,
                        icon = icon,
                        trackCount = count,
                        onOpen = { selectedSmartType = type },
                        onPlay = { onPlaySmartPlaylist(type) }
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = strings.customPlaylistsHeading,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Button(
                    onClick = { showCreateDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent),
                    modifier = Modifier.testTag("create_playlist_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(strings.createAction, color = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }

        if (customPlaylists.isEmpty()) {
            item {
                EnbeesSurfaceCard(cornerRadius = 18.dp, contentPadding = 20.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = strings.noCustomPlaylistTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = accents.goldSoft
                        )
                        Text(
                            text = strings.noCustomPlaylistDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(customPlaylists, key = { it.id }) { pl ->
                val count by observePlaylistTrackCount(pl.id)
                    .collectAsStateWithLifecycle(initialValue = 0)

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { selectedCustomPlaylist = pl },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.78f),
                    border = BorderStroke(0.75.dp, accents.cardBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.QueueMusic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = pl.name,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = String.format(strings.songsCountFormat, count),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (count > 0) {
                            IconButton(
                                onClick = { onPlayCustomPlaylist(pl.id) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("play_custom_playlist_${pl.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = strings.play,
                                    tint = accents.goldAccent
                                )
                            }
                        }
                        IconButton(
                            onClick = { onDeletePlaylist(pl.id) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Delete playlist",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        insightsStatsSection(
            sessionListenedMs = sessionListenedMs,
            todayListenedMs = todayListenedMs,
            totalAllTimeMs = totalAllTimeMs,
            reminderMinutes = reminderMinutes,
            recentDays = recentDays,
            longestPlayedTracks = longestPlayedTracks,
            onSetReminderMinutes = onSetReminderMinutes,
            onResetSessionTimer = onResetSessionTimer,
            onPlayTrack = onPlayTrack
        )

        item { Spacer(modifier = Modifier.height(84.dp)) }
    }

    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Daftar Putar Baru", style = MaterialTheme.typography.headlineSmall) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nama daftar putar") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (name.isNotBlank()) {
                            onCreatePlaylist(name)
                            showCreateDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent)
                ) {
                    Text("Simpan", color = MaterialTheme.colorScheme.onPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Batal") }
            }
        )
    }
}

@Composable
private fun SmartPlaylistCard(
    type: SmartPlaylistType,
    icon: ImageVector,
    trackCount: Int,
    onOpen: () -> Unit,
    onPlay: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    val (smartTitle, smartSub) = when (type) {
        SmartPlaylistType.HISTORY_100 -> strings.smartHistory100Title to strings.smartHistory100Sub
        SmartPlaylistType.LIKED_ONLINE -> strings.smartLikedOnlineTitle to strings.smartLikedOnlineSub
        SmartPlaylistType.LONGEST_PLAYED -> strings.smartLongestTitle to strings.smartLongestSub
        SmartPlaylistType.HIRES_MASTER -> strings.smartHiResTitle to strings.smartHiResSub
        SmartPlaylistType.FAVORITES -> strings.smartFavoritesTitle to strings.smartFavoritesSub
        SmartPlaylistType.MOST_PLAYED -> strings.smartMostPlayedTitle to strings.smartMostPlayedSub
        SmartPlaylistType.RECENTLY_ADDED -> strings.smartRecentTitle to strings.smartRecentSub
    }
    Surface(
        modifier = Modifier
            .width(210.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onOpen)
            .testTag("smart_playlist_${type.name.lowercase()}"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.80f),
        border = BorderStroke(1.dp, accents.goldAccent.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accents.hiResGoldBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accents.goldAccent
                    )
                }
                IconButton(
                    onClick = onPlay,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = "Putar ${type.title}",
                        tint = accents.goldSoft
                    )
                }
            }

            Text(
                text = smartTitle,
                style = MaterialTheme.typography.titleMedium,
                color = accents.goldSoft,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${String.format(strings.songsCountFormat, trackCount)} • $smartSub",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PlaylistDetailContent(
    title: String,
    subtitle: String,
    tracks: List<TrackEntity>,
    currentTrackUri: String?,
    isRemovable: Boolean,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onAddToPlaylist: (TrackEntity) -> Unit,
    onShowDetails: (TrackEntity) -> Unit,
    onEditTags: (TrackEntity) -> Unit,
    onRemoveFromPlaylist: (TrackEntity) -> Unit,
    downloadingProgress: Map<String, Int> = emptyMap(),
    downloadedTrackIds: Set<String> = emptySet(),
    onDownloadTrack: (TrackEntity) -> Unit = {}
) {
    val accents = LocalEnbeesAccents.current
    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Kembali",
                    tint = accents.goldAccent
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = accents.goldSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (tracks.isNotEmpty()) {
                Button(
                    onClick = onPlayAll,
                    colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent)
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Putar", color = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }

        if (tracks.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = accents.goldAccent,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = "Daftar Putar Masih Kosong",
                        style = MaterialTheme.typography.titleMedium,
                        color = accents.goldSoft
                    )
                    Text(
                        text = "Putar lagu di Pustaka untuk mengisi daftar putar cerdas atau tambahkan lagu secara manual.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(tracks, key = { it.stableId }) { track ->
                    val playedHint = if (track.totalPlayedMs > 0) {
                        "${track.artist} • Played ${formatListeningDurationReadable(track.totalPlayedMs)}"
                    } else null
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TrackRowItem(
                            track = track,
                            isCurrentTrack = track.stableId == currentTrackUri || track.uriString == currentTrackUri,
                            onPlayClick = { onPlayTrack(track, tracks) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            onShowDetails = { onShowDetails(track) },
                            subtitleOverride = playedHint,
                            modifier = Modifier.weight(1f),
                            onEditTags = { onEditTags(track) },
                            downloadProgress = downloadingProgress[track.stableId],
                            isDownloaded = track.stableId in downloadedTrackIds,
                            onDownloadClick = if (track.isOnlineStream) { { onDownloadTrack(track) } } else null
                        )
                        if (isRemovable) {
                            IconButton(
                                onClick = { onRemoveFromPlaylist(track) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.RemoveCircleOutline,
                                    contentDescription = "Keluarkan dari daftar putar",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(84.dp)) }
            }
        }
    }
}
