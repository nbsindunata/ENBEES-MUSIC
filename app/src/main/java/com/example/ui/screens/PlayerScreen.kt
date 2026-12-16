package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.LyricsEntity
import com.example.data.local.TrackEntity
import com.example.data.lyrics.LrcLibTrackDto
import com.example.data.lyrics.LrcParser
import com.example.data.lyrics.LyricsSyncHint
import com.example.ui.components.AlbumArtImage
import com.example.ui.components.FormatSpecBadge
import com.example.ui.displayArtist
import com.example.ui.displaySubtitle
import com.example.ui.displayTitle
import com.example.ui.formatDurationClock
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.technicalSummary
import com.example.ui.theme.LocalEnbeesAccents
import com.example.viewmodel.EqUiState
import com.example.viewmodel.LyricsUiStatus
import com.example.viewmodel.PlaybackRepeatMode
import com.example.viewmodel.PlaybackShuffleMode
import com.example.viewmodel.PlayerUiState

@Composable
fun PlayerScreen(
    playbackState: PlayerUiState,
    equalizerState: EqUiState,
    lyrics: LyricsEntity?,
    lyricsStatus: LyricsUiStatus,
    isAutoFetchingLyrics: Boolean,
    onClose: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onAddToPlaylist: (TrackEntity) -> Unit,
    onOpenEqualizer: () -> Unit,
    onFetchOnlineLyrics: (TrackEntity) -> Unit,
    onSearchOnlineLyrics: (String) -> Unit,
    onApplyLyricCandidate: (String, LrcLibTrackDto) -> Unit,
    onSaveManualLyrics: (String, String) -> Unit,
    onImportLrcFile: () -> Unit,
    onDismissLyricsStatus: () -> Unit,
    onSetSleepTimer: (Int?) -> Unit,
    smartShuffleEnabled: Boolean = true,
    onToggleSmartShuffle: () -> Unit = {},
    downloadProgress: Int? = null,
    isDownloaded: Boolean = false,
    onDownloadTrack: ((TrackEntity) -> Unit)? = null,
    isAiSyncingLyrics: Boolean = false,
    onAiResyncLyrics: (TrackEntity, LyricsSyncHint) -> Unit = { _, _ -> },
    onShiftLyricsTiming: (TrackEntity, Long) -> Unit = { _, _ -> },
    onSuggestLyricsQuery: (TrackEntity) -> String = { it.title },
    onSelectQueueIndex: (Int) -> Unit = {},
    onAcceptSmartRecommendation: (TrackEntity) -> Unit = {},
    onRejectSmartRecommendation: (TrackEntity) -> Unit = {}
) {
    BackHandler { onClose() }

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        keyboardController?.hide()
        focusManager.clearFocus()
    }

    val track = playbackState.currentTrack ?: return
    val isOnlineTrack = track.isOnlineStream
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    var showLyricsPane by remember { mutableStateOf(false) }
    var showManualLyricsDialog by remember { mutableStateOf(false) }
    var showOnlineSearchDialog by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }

    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderDragPos by remember { mutableFloatStateOf(0f) }

    val duration = playbackState.durationMs.coerceAtLeast(1L)
    val currentSliderValue = if (isDraggingSlider) {
        sliderDragPos
    } else {
        (playbackState.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    }

    val signalPathLabel = if (equalizerState.bitPerfectMode) {
        "BIT-PERFECT • ${track.technicalSummary()}"
    } else {
        "DSP ${equalizerState.activePresetName.uppercase()} • ${track.technicalSummary()}"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.background
                    )
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(bottom = 12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 580.dp)
                .align(Alignment.Center)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("now_playing_close")
                ) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = "Tutup pemutar layar penuh",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = accents.hiResGoldBg,
                    border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.55f))
                ) {
                    Text(
                        text = signalPathLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = accents.goldSoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }

                IconButton(
                    onClick = { showLyricsPane = !showLyricsPane },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("toggle_lyrics_view_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lyrics,
                        contentDescription = if (showLyricsPane) "Tampilkan Sampul" else "Tampilkan Lirik",
                        tint = if (showLyricsPane) accents.goldAccent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(targetState = showLyricsPane, label = "artwork_or_lyrics") { isLyrics ->
                    if (!isLyrics) {
                        BoxWithConstraints(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            val artSide = (minOf(maxWidth, maxHeight) - 52.dp).coerceIn(150.dp, 280.dp)
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                AlbumArtImage(
                                    track = track,
                                    modifier = Modifier
                                        .size(artSide)
                                        .sizeIn(maxWidth = 280.dp, maxHeight = 280.dp)
                                        .aspectRatio(1f),
                                    cornerRadius = 26.dp,
                                    artSizePx = 512
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FormatSpecBadge(track = track)
                                    if (isAutoFetchingLyrics && lyrics == null) {
                                        Surface(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable { showLyricsPane = true },
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(10.dp),
                                                    strokeWidth = 1.5.dp,
                                                    color = accents.goldAccent
                                                )
                                                Text(
                                                    text = strings.autoFetchingLyricsHint,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = accents.goldSoft
                                                )
                                            }
                                        }
                                    } else if (lyrics != null) {
                                        Surface(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable { showLyricsPane = true }
                                                .testTag("lyrics_available_chip"),
                                            color = accents.hiResGoldBg,
                                            border = BorderStroke(0.5.dp, accents.goldAccent.copy(alpha = 0.6f))
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Lyrics,
                                                    contentDescription = null,
                                                    tint = accents.goldAccent,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                                Text(
                                                    text = strings.lyricsAvailable,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = accents.goldSoft
                                                )
                                            }
                                        }
                                    } else {
                                        Surface(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable {
                                                    showLyricsPane = true
                                                    onFetchOnlineLyrics(track)
                                                }
                                                .testTag("artwork_fetch_online_lyrics_chip"),
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            border = BorderStroke(0.5.dp, accents.goldAccent.copy(alpha = 0.5f))
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.CloudDownload,
                                                    contentDescription = null,
                                                    tint = accents.goldAccent,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                                Text(
                                                    text = strings.fetchOnlineLyrics,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = accents.goldSoft
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        LyricsCenterPanel(
                            track = track,
                            lyrics = lyrics,
                            lyricsStatus = lyricsStatus,
                            isAutoFetchingLyrics = isAutoFetchingLyrics,
                            isAiSyncingLyrics = isAiSyncingLyrics,
                            positionMs = playbackState.positionMs,
                            onSeekTo = onSeekTo,
                            onFetchOnline = { onFetchOnlineLyrics(track) },
                            onOpenSearchDialog = { showOnlineSearchDialog = true },
                            onOpenManualEdit = { showManualLyricsDialog = true },
                            onImportLrc = onImportLrcFile,
                            onAiResync = { hint -> onAiResyncLyrics(track, hint) },
                            onShiftTiming = { deltaMs -> onShiftLyricsTiming(track, deltaMs) }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val isCurrentSmartRec = track.stableId in playbackState.smartRecommendedIds
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (isCurrentSmartRec) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = strings.smartShuffleRecBadge,
                                tint = accents.goldAccent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = track.displayTitle(),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = track.displaySubtitle(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = { onToggleFavorite(track) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("now_playing_favorite_button")
                ) {
                    Icon(
                        imageVector = if (track.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (track.isFavorite) accents.goldAccent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Slider(
                value = currentSliderValue,
                onValueChange = {
                    isDraggingSlider = true
                    sliderDragPos = it
                },
                onValueChangeFinished = {
                    isDraggingSlider = false
                    onSeekTo((sliderDragPos * duration).toLong())
                },
                colors = SliderDefaults.colors(
                    thumbColor = accents.goldAccent,
                    activeTrackColor = accents.goldAccent,
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("now_playing_seekbar")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val shownPos = if (isDraggingSlider) (sliderDragPos * duration).toLong() else playbackState.positionMs
                Text(
                    text = formatDurationClock(shownPos),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = formatDurationClock(duration),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val shuffleMode = playbackState.shuffleMode
                val shuffleDesc = when (shuffleMode) {
                    PlaybackShuffleMode.NORMAL -> strings.shuffleModeNormal
                    PlaybackShuffleMode.REGULAR_SHUFFLE -> strings.shuffleModeRegular
                    PlaybackShuffleMode.SMART_SHUFFLE -> strings.shuffleModeSmart
                }
                IconButton(
                    onClick = onToggleShuffle,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("now_playing_shuffle_cycle_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Shuffle,
                            contentDescription = shuffleDesc,
                            tint = if (shuffleMode != PlaybackShuffleMode.NORMAL) {
                                accents.goldAccent
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        if (shuffleMode == PlaybackShuffleMode.SMART_SHUFFLE) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                tint = accents.goldAccent,
                                modifier = Modifier
                                    .size(12.dp)
                                    .align(Alignment.TopEnd)
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onSkipPrevious,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Filled.SkipPrevious,
                        contentDescription = "Sebelumnya",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(34.dp)
                    )
                }

                Surface(
                    modifier = Modifier
                        .size(70.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onTogglePlayPause)
                        .testTag("now_playing_play_pause"),
                    shape = CircleShape,
                    color = accents.goldAccent
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (playbackState.isBuffering && !playbackState.isPlaying) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 2.5.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(
                                imageVector = if (playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (playbackState.isPlaying) "Jeda" else "Putar",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onSkipNext,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Filled.SkipNext,
                        contentDescription = "Berikutnya",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(34.dp)
                    )
                }

                IconButton(
                    onClick = onCycleRepeat,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = if (playbackState.repeatMode == PlaybackRepeatMode.ONE) {
                            Icons.Filled.RepeatOne
                        } else {
                            Icons.Filled.Repeat
                        },
                        contentDescription = "Ulangi",
                        tint = if (playbackState.repeatMode != PlaybackRepeatMode.OFF) {
                            accents.goldAccent
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onOpenEqualizer,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Outlined.Equalizer, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(strings.navEqualizer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(
                    onClick = { onAddToPlaylist(track) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("now_playing_add_to_playlist")
                ) {
                    Icon(Icons.Outlined.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(strings.navPlaylists, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val currentShuffleMode = playbackState.shuffleMode
                val isSmartActive = currentShuffleMode == PlaybackShuffleMode.SMART_SHUFFLE
                val isRegularActive = currentShuffleMode == PlaybackShuffleMode.REGULAR_SHUFFLE
                val shuffleLabel = when (currentShuffleMode) {
                    PlaybackShuffleMode.NORMAL -> strings.shuffleModeNormal
                    PlaybackShuffleMode.REGULAR_SHUFFLE -> strings.shuffleModeRegular
                    PlaybackShuffleMode.SMART_SHUFFLE -> strings.shuffleModeSmart
                }
                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onToggleShuffle)
                        .testTag("now_playing_smart_shuffle_button"),
                    shape = RoundedCornerShape(50),
                    color = when {
                        isSmartActive -> accents.hiResGoldBg
                        isRegularActive -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    border = BorderStroke(
                        0.75.dp,
                        when {
                            isSmartActive -> accents.goldAccent.copy(alpha = 0.85f)
                            isRegularActive -> accents.goldAccent.copy(alpha = 0.5f)
                            else -> MaterialTheme.colorScheme.outlineVariant
                        }
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (isSmartActive) Icons.Filled.AutoAwesome else Icons.Filled.Shuffle,
                            contentDescription = shuffleLabel,
                            tint = if (currentShuffleMode != PlaybackShuffleMode.NORMAL) accents.goldAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = shuffleLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (currentShuffleMode != PlaybackShuffleMode.NORMAL) accents.goldSoft else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickable { showQueueSheet = true }
                        .testTag("now_playing_queue_button"),
                    shape = RoundedCornerShape(50),
                    color = if (playbackState.smartRecommendedIds.isNotEmpty()) {
                        accents.hiResGoldBg
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    border = BorderStroke(
                        0.75.dp,
                        if (playbackState.smartRecommendedIds.isNotEmpty()) {
                            accents.goldAccent.copy(alpha = 0.65f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        }
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.QueueMusic,
                            contentDescription = strings.queueSheetTitle,
                            tint = if (playbackState.smartRecommendedIds.isNotEmpty()) accents.goldAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "${playbackState.queue.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (playbackState.smartRecommendedIds.isNotEmpty()) accents.goldSoft else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
                if (isOnlineTrack && onDownloadTrack != null) {
                    val isBusy = downloadProgress != null
                    Surface(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .clickable(enabled = !isBusy) { onDownloadTrack(track) }
                            .testTag("now_playing_download_button"),
                        shape = RoundedCornerShape(50),
                        color = if (isDownloaded) accents.hiResGoldBg else MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            0.75.dp,
                            if (isDownloaded || isBusy) accents.goldAccent.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outlineVariant
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    strokeWidth = 1.8.dp,
                                    color = accents.goldAccent
                                )
                                Text(
                                    text = if (downloadProgress != null && downloadProgress >= 0) {
                                        String.format(strings.downloadingProgressFormat, downloadProgress)
                                    } else {
                                        strings.downloadOffline
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accents.goldSoft,
                                    maxLines = 1
                                )
                            } else {
                                Icon(
                                    imageVector = if (isDownloaded) Icons.Outlined.CheckCircle else Icons.Outlined.Download,
                                    contentDescription = strings.downloadOffline,
                                    tint = if (isDownloaded) accents.goldAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = if (isDownloaded) strings.downloadedOffline else strings.downloadOffline,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isDownloaded) accents.goldSoft else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
                TextButton(
                    onClick = { showSleepTimerDialog = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Outlined.Bedtime, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    val sleepMs = playbackState.sleepTimerRemainingMs
                    Text(
                        text = if (sleepMs != null) formatDurationClock(sleepMs) else strings.sleepTimer,
                        maxLines = 1
                    )
                }
            }
        }
    }

    if (lyricsStatus is LyricsUiStatus.Candidates) {
        AlertDialog(
            onDismissRequest = onDismissLyricsStatus,
            title = { Text("Pilih Lirik Online", style = MaterialTheme.typography.headlineSmall) },
            text = {
                LazyColumn(modifier = Modifier.height(280.dp)) {
                    itemsIndexed(lyricsStatus.results) { _, item ->
                        val isSynced = !item.syncedLyrics.isNullOrBlank()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onApplyLyricCandidate(track.uriString, item)
                                }
                                .padding(vertical = 10.dp)
                        ) {
                            Text(
                                text = item.trackName ?: track.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${item.artistName ?: "Artis"} • ${if (isSynced) "Tersinkron (.lrc)" else "Teks Biasa"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isSynced) accents.goldAccent else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissLyricsStatus) { Text("Tutup") }
            }
        )
    }

    if (showOnlineSearchDialog) {
        val initialQuery = remember(track.uriString, track.title, track.artist) {
            onSuggestLyricsQuery(track)
        }
        var query by remember(track.uriString, initialQuery) { mutableStateOf(initialQuery) }
        AlertDialog(
            onDismissRequest = { showOnlineSearchDialog = false },
            title = { Text("Cari Lirik Online", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Masukkan judul lagu dan nama artis untuk mencari lirik dari database LRCLIB online.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Judul / Artis") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showOnlineSearchDialog = false
                        onSearchOnlineLyrics(query)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent)
                ) {
                    Text("Cari", color = MaterialTheme.colorScheme.onPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showOnlineSearchDialog = false }) { Text("Batal") }
            }
        )
    }

    if (showManualLyricsDialog) {
        var text by remember {
            mutableStateOf(lyrics?.syncedLyrics?.ifBlank { lyrics.plainLyrics } ?: "")
        }
        AlertDialog(
            onDismissRequest = { showManualLyricsDialog = false },
            title = { Text("Edit / Tempel Lirik", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Mendukung format LRC bertanda waktu ([01:23.45] Baris lirik) maupun teks biasa.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                        placeholder = { Text("[00:12.00] Masukkan lirik lagu...") }
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveManualLyrics(track.uriString, text)
                        showManualLyricsDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent)
                ) {
                    Text("Simpan Lirik", color = MaterialTheme.colorScheme.onPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualLyricsDialog = false }) { Text("Batal") }
            }
        )
    }

    if (showSleepTimerDialog) {
        val options = listOf(null to "Matikan Timer", 15 to "15 Menit", 30 to "30 Menit", 45 to "45 Menit", 60 to "60 Menit")
        AlertDialog(
            onDismissRequest = { showSleepTimerDialog = false },
            title = { Text("Timer Tidur", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column {
                    options.forEach { (mins, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSetSleepTimer(mins)
                                    showSleepTimerDialog = false
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSleepTimerDialog = false }) { Text("Tutup") }
            }
        )
    }

    if (showQueueSheet) {
        ActiveQueueBottomSheet(
            queue = playbackState.queue,
            currentIndex = playbackState.currentIndex,
            smartRecommendedIds = playbackState.smartRecommendedIds,
            shuffleMode = playbackState.shuffleMode,
            onSelectIndex = { idx ->
                onSelectQueueIndex(idx)
                showQueueSheet = false
            },
            onAcceptRecommendation = onAcceptSmartRecommendation,
            onRejectRecommendation = onRejectSmartRecommendation,
            onDismiss = { showQueueSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActiveQueueBottomSheet(
    queue: List<TrackEntity>,
    currentIndex: Int,
    smartRecommendedIds: Set<String>,
    shuffleMode: PlaybackShuffleMode,
    onSelectIndex: (Int) -> Unit,
    onAcceptRecommendation: (TrackEntity) -> Unit,
    onRejectRecommendation: (TrackEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.queueSheetTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val modeLabel = when (shuffleMode) {
                        PlaybackShuffleMode.NORMAL -> strings.shuffleModeNormal
                        PlaybackShuffleMode.REGULAR_SHUFFLE -> strings.shuffleModeRegular
                        PlaybackShuffleMode.SMART_SHUFFLE -> "${strings.shuffleModeSmart} ✨ (3:1)"
                    }
                    Text(
                        text = "${queue.size} • $modeLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (shuffleMode == PlaybackShuffleMode.SMART_SHUFFLE) accents.goldAccent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text(strings.close, color = accents.goldAccent)
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(queue, key = { idx, item -> "${item.stableId}_$idx" }) { index, item ->
                    val isCurrent = index == currentIndex
                    val isSmartRec = item.stableId in smartRecommendedIds
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectIndex(index) }
                            .testTag("queue_item_$index"),
                        shape = RoundedCornerShape(14.dp),
                        color = when {
                            isCurrent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                            isSmartRec -> accents.hiResGoldBg.copy(alpha = 0.55f)
                            else -> MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        border = BorderStroke(
                            width = if (isCurrent || isSmartRec) 0.9.dp else 0.5.dp,
                            color = when {
                                isCurrent -> accents.goldAccent
                                isSmartRec -> accents.goldAccent.copy(alpha = 0.55f)
                                else -> accents.cardBorder
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                AlbumArtImage(
                                    track = item,
                                    modifier = Modifier.size(44.dp),
                                    cornerRadius = 10.dp
                                )
                                if (isCurrent) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.6f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.GraphicEq,
                                            contentDescription = null,
                                            tint = accents.goldAccent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (isSmartRec) {
                                        Icon(
                                            imageVector = Icons.Filled.AutoAwesome,
                                            contentDescription = strings.smartShuffleRecBadge,
                                            tint = accents.goldAccent,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    Text(
                                        text = item.displayTitle(),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (isCurrent) accents.goldSoft else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = if (isSmartRec) {
                                        "${item.displayArtist()} • ${strings.smartShuffleRecBadge}"
                                    } else {
                                        item.displayArtist()
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isSmartRec) accents.goldSoft else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (isSmartRec) {
                                IconButton(
                                    onClick = { onAcceptRecommendation(item) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("queue_accept_rec_$index")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Add,
                                        contentDescription = strings.smartShuffleSaveAction,
                                        tint = accents.goldAccent
                                    )
                                }
                                IconButton(
                                    onClick = { onRejectRecommendation(item) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("queue_reject_rec_$index")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Remove,
                                        contentDescription = strings.smartShuffleRejectAction,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsCenterPanel(
    track: TrackEntity,
    lyrics: LyricsEntity?,
    lyricsStatus: LyricsUiStatus,
    isAutoFetchingLyrics: Boolean,
    isAiSyncingLyrics: Boolean,
    positionMs: Long,
    onSeekTo: (Long) -> Unit,
    onFetchOnline: () -> Unit,
    onOpenSearchDialog: () -> Unit,
    onOpenManualEdit: () -> Unit,
    onImportLrc: () -> Unit,
    onAiResync: (LyricsSyncHint) -> Unit,
    onShiftTiming: (Long) -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    var aiSyncMenuExpanded by remember { mutableStateOf(false) }
    val parsedSynced = remember(lyrics?.syncedLyrics) {
        LrcParser.parseSyncedLrc(lyrics?.syncedLyrics.orEmpty())
    }
    val activeIndex = remember(parsedSynced, positionMs) {
        LrcParser.findActiveLineIndex(parsedSynced, positionMs)
    }
    val listState = rememberLazyListState()

    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0 && activeIndex < parsedSynced.size) {
            listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f))
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = lyrics?.source?.let { String.format(strings.lyricsSourceFormat, it) } ?: strings.lyricsNone,
                style = MaterialTheme.typography.labelMedium,
                color = accents.goldAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row {
                IconButton(
                    onClick = onFetchOnline,
                    modifier = Modifier.testTag("lyrics_header_fetch_online")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudDownload,
                        contentDescription = strings.fetchOnlineLyrics,
                        tint = accents.goldAccent
                    )
                }
                IconButton(onClick = onOpenSearchDialog) {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = "Cari lirik online",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(onClick = onImportLrc) {
                    Icon(
                        imageVector = Icons.Outlined.FileOpen,
                        contentDescription = "Impor file .lrc",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(onClick = onOpenManualEdit) {
                    Icon(
                        imageVector = Icons.Outlined.EditNote,
                        contentDescription = "Edit lirik manual",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        val hasLyricsContent = parsedSynced.isNotEmpty() || !lyrics?.plainLyrics.isNullOrBlank()
        if (lyricsStatus is LyricsUiStatus.Loading || (isAutoFetchingLyrics && !hasLyricsContent)) {
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(color = accents.goldAccent)
                    Text(
                        text = if (isAutoFetchingLyrics && lyricsStatus !is LyricsUiStatus.Loading) {
                            strings.autoFetchingLyricsHint
                        } else {
                            "Mencari lirik online untuk ${track.title}..."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        } else if (parsedSynced.isNotEmpty()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                itemsIndexed(parsedSynced) { idx, line ->
                    val isActive = idx == activeIndex
                    Text(
                        text = line.text,
                        style = if (isActive) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                        color = if (isActive) accents.goldSoft else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSeekTo(line.timeMs) }
                            .padding(vertical = 4.dp, horizontal = 8.dp)
                    )
                }
            }
        } else if (!lyrics?.plainLyrics.isNullOrBlank()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = lyrics?.plainLyrics.orEmpty(),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = strings.lyricsEmptyTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = accents.goldSoft
                    )
                    Text(
                        text = strings.lyricsEmptyDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = onFetchOnline,
                        colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent),
                        modifier = Modifier.testTag("fetch_online_lyrics_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CloudDownload,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.fetchOnlineLyrics, color = MaterialTheme.colorScheme.onPrimary)
                    }
                    OutlinedButton(onClick = onOpenManualEdit) {
                        Text(strings.manualLyricsButton)
                    }
                }
            }
        }

        if (hasLyricsContent && lyricsStatus !is LyricsUiStatus.Loading) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (parsedSynced.isNotEmpty()) {
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(enabled = !isAiSyncingLyrics) { onShiftTiming(-500L) }
                                .testTag("lyrics_shift_earlier_button"),
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(0.75.dp, accents.cardBorder)
                        ) {
                            Text(
                                text = "-0.5s",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }

                    Box {
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(enabled = !isAiSyncingLyrics) { aiSyncMenuExpanded = true }
                                .testTag("lyrics_ai_resync_button"),
                            shape = RoundedCornerShape(50),
                            color = accents.hiResGoldBg,
                            border = BorderStroke(0.85.dp, accents.goldAccent.copy(alpha = 0.7f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isAiSyncingLyrics) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = accents.goldAccent
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.AutoAwesome,
                                        contentDescription = null,
                                        tint = accents.goldAccent,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                                Text(
                                    text = if (isAiSyncingLyrics) strings.aiSyncingLyricsHint else strings.aiSyncLyricsAction,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = accents.goldSoft
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = aiSyncMenuExpanded,
                            onDismissRequest = { aiSyncMenuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(strings.aiSyncAutoCalibrate) },
                                onClick = {
                                    aiSyncMenuExpanded = false
                                    onAiResync(LyricsSyncHint.AUTO_CALIBRATE)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(strings.aiSyncTooEarly) },
                                onClick = {
                                    aiSyncMenuExpanded = false
                                    onAiResync(LyricsSyncHint.LYRICS_TOO_EARLY)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(strings.aiSyncTooLate) },
                                onClick = {
                                    aiSyncMenuExpanded = false
                                    onAiResync(LyricsSyncHint.LYRICS_TOO_LATE)
                                }
                            )
                        }
                    }

                    if (parsedSynced.isNotEmpty()) {
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(enabled = !isAiSyncingLyrics) { onShiftTiming(500L) }
                                .testTag("lyrics_shift_later_button"),
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(0.75.dp, accents.cardBorder)
                        ) {
                            Text(
                                text = "+0.5s",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onFetchOnline,
                        border = BorderStroke(1.dp, accents.goldAccent.copy(alpha = 0.65f)),
                        modifier = Modifier.testTag("fetch_online_lyrics_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CloudDownload,
                            contentDescription = null,
                            tint = accents.goldAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = strings.fetchOnlineLyrics,
                            style = MaterialTheme.typography.labelMedium,
                            color = accents.goldSoft
                        )
                    }
                    OutlinedButton(onClick = onOpenSearchDialog) {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        if (lyricsStatus is LyricsUiStatus.Message) {
            Text(
                text = lyricsStatus.text,
                style = MaterialTheme.typography.bodySmall,
                color = accents.goldAccent,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}
