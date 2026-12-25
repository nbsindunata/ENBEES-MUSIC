package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.DailyListeningEntity
import com.example.data.local.PlaylistEntity
import com.example.data.local.TrackEntity
import com.example.ui.components.AlbumArtImage
import com.example.ui.components.EnbeesIcons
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
    // 0 = Semua, 1 = Playlist Saya, 2 = Cerdas (Spotify-style filter chips)
    var playlistFilter by remember { mutableStateOf(0) }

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
        contentPadding = PaddingValues(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = strings.playlistsTitle,
                            style = MaterialTheme.typography.headlineMedium,
                            color = accents.goldSoft
                        )
                        Text(
                            text = strings.playlistsSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(50.dp))
                            .clickable { showCreateDialog = true }
                            .testTag("create_playlist_button"),
                        shape = RoundedCornerShape(50.dp),
                        color = accents.goldAccent
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = EnbeesIcons.Plus,
                                contentDescription = strings.createAction,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Semua", strings.customPlaylistsHeading, "Cerdas").forEachIndexed { index, label ->
                        val selected = playlistFilter == index
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50.dp))
                                .clickable { playlistFilter = index }
                                .testTag("playlist_filter_$index"),
                            shape = RoundedCornerShape(50.dp),
                            color = if (selected) accents.goldAccent
                            else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                0.75.dp,
                                if (selected) accents.goldAccent else accents.cardBorder
                            )
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        if (playlistFilter != 1) {
            item {
                Text(
                    text = if (strings.close == "Tutup") "Playlist Cerdas" else "Smart Playlists",
                    style = MaterialTheme.typography.titleMedium,
                    color = accents.goldSoft,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
            val smartCards = listOf(
                Triple(SmartPlaylistType.FAVORITES, EnbeesIcons.HeartFilled, favoriteTracks),
                Triple(SmartPlaylistType.HISTORY_100, EnbeesIcons.HistoryClock, last100PlayedTracks),
                Triple(SmartPlaylistType.LIKED_ONLINE, EnbeesIcons.HeartOutline, likedOnlineTracks),
                Triple(SmartPlaylistType.MOST_PLAYED, EnbeesIcons.TrendingChart, mostPlayedTracks),
                Triple(SmartPlaylistType.HIRES_MASTER, EnbeesIcons.HiRes, hiResTracks),
                Triple(SmartPlaylistType.RECENTLY_ADDED, EnbeesIcons.LibraryAdd, recentTracks),
                Triple(SmartPlaylistType.LONGEST_PLAYED, EnbeesIcons.Clock, longestTracks)
            )
            items(smartCards.chunked(2), key = { row -> row.joinToString("|") { it.first.name } }) { rowCards ->
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowCards.forEach { (type, icon, cardTracks) ->
                        SmartPlaylistCard(
                            type = type,
                            icon = icon,
                            coverTracks = cardTracks,
                            modifier = Modifier.weight(1f),
                            onOpen = { selectedSmartType = type },
                            onPlay = { onPlaySmartPlaylist(type) }
                        )
                    }
                    if (rowCards.size == 1) Spacer(modifier = Modifier.weight(1f))
                }
            }
        }

        if (playlistFilter != 2) {
            item {
                Text(
                    text = strings.customPlaylistsHeading,
                    style = MaterialTheme.typography.titleMedium,
                    color = accents.goldSoft,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        }

        if (playlistFilter != 2 && customPlaylists.isEmpty()) {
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
        } else if (playlistFilter != 2) {
            items(customPlaylists.chunked(2), key = { row -> row.joinToString("|") { it.id.toString() } }) { rowPlaylists ->
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowPlaylists.forEach { pl ->
                        val playlistTracks by observePlaylistTracks(pl.id)
                            .collectAsStateWithLifecycle(initialValue = emptyList())
                        val count = playlistTracks.size
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { selectedCustomPlaylist = pl },
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f),
                            border = BorderStroke(0.75.dp, accents.cardBorder)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Box {
                                    PlaylistMosaicCover(
                                        tracks = playlistTracks,
                                        fallbackIcon = EnbeesIcons.Queue,
                                        fallbackLetter = pl.name.trim().firstOrNull()?.uppercase(),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(1f)
                                    )
                                    Surface(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(32.dp)
                                            .clip(RoundedCornerShape(50.dp))
                                            .clickable { onDeletePlaylist(pl.id) },
                                        shape = RoundedCornerShape(50.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = EnbeesIcons.Trash,
                                                contentDescription = "Delete playlist",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    if (count > 0) {
                                        Surface(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(8.dp)
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(50.dp))
                                                .clickable { onPlayCustomPlaylist(pl.id) }
                                                .testTag("play_custom_playlist_${pl.id}"),
                                            shape = RoundedCornerShape(50.dp),
                                            color = accents.goldAccent
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = EnbeesIcons.Play,
                                                    contentDescription = strings.play,
                                                    tint = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = pl.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = String.format(strings.songsCountFormat, count),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    if (rowPlaylists.size == 1) Spacer(modifier = Modifier.weight(1f))
                }
            }
        }

        if (playlistFilter == 0) insightsStatsSection(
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
    coverTracks: List<TrackEntity>,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onPlay: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    val smartTitle = when (type) {
        SmartPlaylistType.HISTORY_100 -> strings.smartHistory100Title
        SmartPlaylistType.LIKED_ONLINE -> strings.smartLikedOnlineTitle
        SmartPlaylistType.LONGEST_PLAYED -> strings.smartLongestTitle
        SmartPlaylistType.HIRES_MASTER -> strings.smartHiResTitle
        SmartPlaylistType.FAVORITES -> strings.smartFavoritesTitle
        SmartPlaylistType.MOST_PLAYED -> strings.smartMostPlayedTitle
        SmartPlaylistType.RECENTLY_ADDED -> strings.smartRecentTitle
    }
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen)
            .testTag("smart_playlist_${type.name.lowercase()}"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f),
        border = BorderStroke(0.75.dp, accents.cardBorder)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box {
                PlaylistMosaicCover(
                    tracks = coverTracks,
                    fallbackIcon = icon,
                    fallbackLetter = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                )
                if (coverTracks.isNotEmpty()) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .size(40.dp)
                            .clip(RoundedCornerShape(50.dp))
                            .clickable(onClick = onPlay),
                        shape = RoundedCornerShape(50.dp),
                        color = accents.goldAccent
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = EnbeesIcons.Play,
                                contentDescription = "Putar $smartTitle",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = smartTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = String.format(strings.songsCountFormat, coverTracks.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

/**
 * Playlist cover: 2x2 artwork mosaic when at least four distinct albums
 * are inside, one full artwork below that, and the Enbees gradient tile
 * (icon or initial letter) when the playlist is still empty.
 */
@Composable
private fun PlaylistMosaicCover(
    tracks: List<TrackEntity>,
    fallbackIcon: ImageVector,
    fallbackLetter: String?,
    modifier: Modifier = Modifier
) {
    val accents = LocalEnbeesAccents.current
    val distinct = remember(tracks) {
        tracks.distinctBy { "${it.artist.lowercase()}|${it.album.lowercase()}" }
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.linearGradient(
                    listOf(accents.hiResGoldBg, MaterialTheme.colorScheme.primaryContainer)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        when {
            distinct.size >= 4 -> {
                Column(modifier = Modifier.matchParentSize()) {
                    Row(modifier = Modifier.weight(1f)) {
                        AlbumArtImage(
                            track = distinct[0],
                            modifier = Modifier.weight(1f).fillMaxSize(),
                            cornerRadius = 0.dp,
                            artSizePx = 220
                        )
                        AlbumArtImage(
                            track = distinct[1],
                            modifier = Modifier.weight(1f).fillMaxSize(),
                            cornerRadius = 0.dp,
                            artSizePx = 220
                        )
                    }
                    Row(modifier = Modifier.weight(1f)) {
                        AlbumArtImage(
                            track = distinct[2],
                            modifier = Modifier.weight(1f).fillMaxSize(),
                            cornerRadius = 0.dp,
                            artSizePx = 220
                        )
                        AlbumArtImage(
                            track = distinct[3],
                            modifier = Modifier.weight(1f).fillMaxSize(),
                            cornerRadius = 0.dp,
                            artSizePx = 220
                        )
                    }
                }
            }
            distinct.isNotEmpty() -> {
                AlbumArtImage(
                    track = distinct.first(),
                    modifier = Modifier.matchParentSize(),
                    cornerRadius = 0.dp,
                    artSizePx = 360
                )
            }
            fallbackLetter != null -> {
                Text(
                    text = fallbackLetter,
                    style = MaterialTheme.typography.displaySmall,
                    color = accents.goldSoft
                )
            }
            else -> {
                Icon(
                    imageVector = fallbackIcon,
                    contentDescription = null,
                    tint = accents.goldAccent,
                    modifier = Modifier.size(44.dp)
                )
            }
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
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = EnbeesIcons.ArrowBack,
                    contentDescription = "Kembali",
                    tint = accents.goldAccent
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(width = 116.dp, height = 92.dp),
                contentAlignment = Alignment.Center
            ) {
                val stackTracks = tracks
                    .distinctBy { "${it.artist.lowercase()}|${it.album.lowercase()}" }
                    .take(3)
                if (stackTracks.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(88.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(accents.goldAccent, MaterialTheme.colorScheme.primaryContainer)
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = EnbeesIcons.Queue,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(40.dp)
                        )
                    }
                } else {
                    val rotations = listOf(-9f, 9f, 0f)
                    val offsets = listOf(-20, 20, 0)
                    // back cards first, hero artwork last (on top)
                    val ordered = stackTracks.indices.sortedBy { if (it == 0) 2 else it }
                    ordered.forEach { index ->
                        AlbumArtImage(
                            track = stackTracks[index],
                            modifier = Modifier
                                .offset(x = offsets[index].dp)
                                .size(80.dp)
                                .graphicsLayer { rotationZ = rotations[index] },
                            cornerRadius = 12.dp,
                            artSizePx = 260
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = accents.goldSoft,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (tracks.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50.dp))
                        .clickable(onClick = onPlayAll)
                        .testTag("playlist_detail_play_all"),
                    shape = RoundedCornerShape(50.dp),
                    color = accents.goldAccent
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = EnbeesIcons.Play,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Putar",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50.dp))
                        .clickable { onPlayTrack(tracks.random(), tracks) }
                        .testTag("playlist_detail_shuffle"),
                    shape = RoundedCornerShape(50.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.9.dp, accents.goldAccent.copy(alpha = 0.65f))
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = EnbeesIcons.Shuffle,
                            contentDescription = null,
                            tint = accents.goldAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Acak",
                            style = MaterialTheme.typography.labelLarge,
                            color = accents.goldSoft
                        )
                    }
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
                        imageVector = EnbeesIcons.Sparkles,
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
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(tracks, key = { idx, track -> "${idx}_${track.stableId}" }) { _, track ->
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
                                    imageVector = EnbeesIcons.MinusCircle,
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
