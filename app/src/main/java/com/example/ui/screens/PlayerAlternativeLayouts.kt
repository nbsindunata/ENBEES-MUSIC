package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.local.TrackEntity
import com.example.data.lyrics.LrcLine
import com.example.player.AudioOutputState
import com.example.ui.components.EnbeesIcons
import com.example.ui.components.LocalTrackArtworkLoader
import com.example.ui.displayArtist
import com.example.ui.displayTitle
import com.example.viewmodel.PlaybackRepeatMode
import com.example.viewmodel.PlaybackShuffleMode
import com.example.viewmodel.PlayerUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Layout #2: Modern Cover — large rounded album cover, editorial metadata row,
 * live lyric preview, classic horizontal transport deck, and shared bottom deck.
 */
@Composable
fun ModernCoverPlayerLayout(
    track: TrackEntity,
    playbackState: PlayerUiState,
    isOnlineTrack: Boolean,
    parsedSynced: List<LrcLine>,
    positionMs: Long,
    durationMs: Long,
    seekSliderValue: Float,
    audioSpecLine: String,
    palette: PlayerAtmospherePalette,
    audioOutputState: AudioOutputState,
    fallbackLyricHint: String,
    onClose: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenPipeline: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleFavorite: () -> Unit,
    onTopActionClick: () -> Unit,
    onSeekDrag: (Float) -> Unit,
    onSeekFinish: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onOpenOutputOptions: () -> Unit,
    onOpenQueue: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        PlayerDragHandle(palette = palette, onClose = onClose)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                contentAlignment = Alignment.Center
            ) {
                val artSize = minOf(maxWidth, maxHeight * 0.96f, 340.dp)
                HighResTrackArtwork(
                    track = track,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(artSize)
                        .shadow(22.dp, RoundedCornerShape(28.dp), ambientColor = palette.accentGlow, spotColor = palette.accentGlow)
                        .clip(RoundedCornerShape(28.dp))
                        .clickable(onClick = onTogglePlayPause)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.displayTitle(),
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontSize = 23.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = palette.accentSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track.displayArtist(),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                            color = palette.onSurfaceMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("now_playing_favorite_button")
                    ) {
                        Icon(
                            imageVector = if (track.isFavorite) EnbeesIcons.HeartFilled else EnbeesIcons.HeartOutline,
                            contentDescription = "Favorite",
                            tint = if (track.isFavorite) palette.accentSoft else palette.onSurfaceMuted
                        )
                    }
                }

                SingleLineKaraokePreview(
                    parsedSynced = parsedSynced,
                    positionMs = positionMs,
                    palette = palette,
                    fallbackHint = fallbackLyricHint,
                    onClick = onOpenLyrics
                )

                ClassicTransportRow(
                    playbackState = playbackState,
                    isOnlineTrack = isOnlineTrack,
                    palette = palette,
                    onTopActionClick = onTopActionClick,
                    onSkipPrevious = onSkipPrevious,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext,
                    onOpenOutputOptions = onOpenOutputOptions
                )
            }
        }

        PlayerBottomDeck(
            audioSpecLine = audioSpecLine,
            positionMs = positionMs,
            durationMs = durationMs,
            seekSliderValue = seekSliderValue,
            volumeFraction = audioOutputState.volumeFraction,
            audioOutputState = audioOutputState,
            lyricsActive = false,
            palette = palette,
            onSeekDrag = onSeekDrag,
            onSeekFinish = onSeekFinish,
            onVolumeChange = onVolumeChange,
            onToggleLyrics = onOpenLyrics,
            onOpenPipeline = onOpenPipeline,
            onOpenOutputOptions = onOpenOutputOptions,
            onOpenQueue = onOpenQueue
        )
    }
}

/**
 * Layout #3: Centered Vinyl — symmetric full-circle spinning LP disc with spindle hole,
 * centered title/artist, live lyric preview, and hero transport row.
 */
@Composable
fun CenteredVinylPlayerLayout(
    track: TrackEntity,
    playbackState: PlayerUiState,
    isOnlineTrack: Boolean,
    parsedSynced: List<LrcLine>,
    positionMs: Long,
    durationMs: Long,
    seekSliderValue: Float,
    audioSpecLine: String,
    palette: PlayerAtmospherePalette,
    audioOutputState: AudioOutputState,
    fallbackLyricHint: String,
    onClose: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenPipeline: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleFavorite: () -> Unit,
    onTopActionClick: () -> Unit,
    onSeekDrag: (Float) -> Unit,
    onSeekFinish: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onOpenOutputOptions: () -> Unit,
    onOpenQueue: () -> Unit
) {
    val rotationDeg = rememberSmoothVinylRotation(
        isPlaying = playbackState.isPlaying,
        isBuffering = playbackState.isBuffering
    )

    Column(modifier = Modifier.fillMaxSize()) {
        PlayerDragHandle(palette = palette, onClose = onClose)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                contentAlignment = Alignment.Center
            ) {
                val discSize = minOf(maxWidth * 0.88f, maxHeight * 0.96f, 320.dp)
                SpinningVinylDisc(
                    track = track,
                    rotationDeg = rotationDeg,
                    accentGlow = palette.accentGlow,
                    showSpindle = true,
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(discSize)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = track.displayTitle(),
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = palette.accentSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = track.displayArtist(),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                        color = palette.onSurfaceMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("now_playing_favorite_button")
                    ) {
                        Icon(
                            imageVector = if (track.isFavorite) EnbeesIcons.HeartFilled else EnbeesIcons.HeartOutline,
                            contentDescription = "Favorite",
                            tint = if (track.isFavorite) palette.accentSoft else palette.onSurfaceMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                SingleLineKaraokePreview(
                    parsedSynced = parsedSynced,
                    positionMs = positionMs,
                    palette = palette,
                    fallbackHint = fallbackLyricHint,
                    onClick = onOpenLyrics,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )

                ClassicTransportRow(
                    playbackState = playbackState,
                    isOnlineTrack = isOnlineTrack,
                    palette = palette,
                    onTopActionClick = onTopActionClick,
                    onSkipPrevious = onSkipPrevious,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext,
                    onOpenOutputOptions = onOpenOutputOptions
                )
            }
        }

        PlayerBottomDeck(
            audioSpecLine = audioSpecLine,
            positionMs = positionMs,
            durationMs = durationMs,
            seekSliderValue = seekSliderValue,
            volumeFraction = audioOutputState.volumeFraction,
            audioOutputState = audioOutputState,
            lyricsActive = false,
            palette = palette,
            onSeekDrag = onSeekDrag,
            onSeekFinish = onSeekFinish,
            onVolumeChange = onVolumeChange,
            onToggleLyrics = onOpenLyrics,
            onOpenPipeline = onOpenPipeline,
            onOpenOutputOptions = onOpenOutputOptions,
            onOpenQueue = onOpenQueue
        )
    }
}

/**
 * Layout #4: Full Poster — cinematic full-bleed artwork with deep atmospheric gradient scrim
 * melting seamlessly into the lower velvet control deck.
 */
@Composable
fun FullPosterPlayerLayout(
    track: TrackEntity,
    playbackState: PlayerUiState,
    isOnlineTrack: Boolean,
    parsedSynced: List<LrcLine>,
    positionMs: Long,
    durationMs: Long,
    seekSliderValue: Float,
    contextSubtitle: String,
    audioSpecLine: String,
    palette: PlayerAtmospherePalette,
    audioOutputState: AudioOutputState,
    fallbackLyricHint: String,
    onClose: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenPipeline: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleFavorite: () -> Unit,
    onTopActionClick: () -> Unit,
    onSeekDrag: (Float) -> Unit,
    onSeekFinish: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onOpenOutputOptions: () -> Unit,
    onOpenQueue: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize()) {
        // Full-bleed poster artwork across top ~72% of screen
        HighResTrackArtwork(
            track = track,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.82f)
                .align(Alignment.TopCenter)
                .clickable(onClick = onTogglePlayPause)
        )

        // Cinematic vertical scrim melting artwork smoothly into player palette
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Black.copy(alpha = 0.42f),
                            0.22f to Color.Transparent,
                            0.46f to palette.midBg.copy(alpha = 0.58f),
                            0.66f to palette.midBg.copy(alpha = 0.94f),
                            1.0f to palette.bottomBg
                        )
                    )
                )
        )

        Column(modifier = Modifier.fillMaxSize()) {
            PlayerDragHandle(palette = palette, onClose = onClose)

            Spacer(modifier = Modifier.weight(1f))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.displayTitle(),
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = 26.sp,
                                fontWeight = FontWeight.ExtraBold
                            ),
                            color = palette.accentSoft,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track.displayArtist(),
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                            color = palette.onSurface.copy(alpha = 0.88f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = contextSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.onSurfaceMuted.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("now_playing_favorite_button")
                    ) {
                        Icon(
                            imageVector = if (track.isFavorite) EnbeesIcons.HeartFilled else EnbeesIcons.HeartOutline,
                            contentDescription = "Favorite",
                            tint = if (track.isFavorite) palette.accentSoft else palette.onSurface
                        )
                    }
                }

                SingleLineKaraokePreview(
                    parsedSynced = parsedSynced,
                    positionMs = positionMs,
                    palette = palette,
                    fallbackHint = fallbackLyricHint,
                    onClick = onOpenLyrics
                )

                ClassicTransportRow(
                    playbackState = playbackState,
                    isOnlineTrack = isOnlineTrack,
                    palette = palette,
                    onTopActionClick = onTopActionClick,
                    onSkipPrevious = onSkipPrevious,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext,
                    onOpenOutputOptions = onOpenOutputOptions
                )
            }

            PlayerBottomDeck(
                audioSpecLine = audioSpecLine,
                positionMs = positionMs,
                durationMs = durationMs,
                seekSliderValue = seekSliderValue,
                volumeFraction = audioOutputState.volumeFraction,
                audioOutputState = audioOutputState,
                lyricsActive = false,
                palette = palette,
                onSeekDrag = onSeekDrag,
                onSeekFinish = onSeekFinish,
                onVolumeChange = onVolumeChange,
                onToggleLyrics = onOpenLyrics,
                onOpenPipeline = onOpenPipeline,
                onOpenOutputOptions = onOpenOutputOptions,
                onOpenQueue = onOpenQueue
            )
        }
    }
}

@Composable
private fun PlayerDragHandle(
    palette: PlayerAtmospherePalette,
    onClose: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                var dragTotal = 0f
                detectVerticalDragGestures(
                    onDragStart = { dragTotal = 0f },
                    onVerticalDrag = { _, dragAmount ->
                        dragTotal += dragAmount
                        if (dragTotal > 100f) {
                            dragTotal = 0f
                            onClose()
                        }
                    }
                )
            }
            .clickable(onClick = onClose)
            .testTag("now_playing_close")
            .padding(top = 10.dp, bottom = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(38.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(palette.onSurface.copy(alpha = 0.34f))
        )
    }
}

@Composable
private fun ClassicTransportRow(
    playbackState: PlayerUiState,
    isOnlineTrack: Boolean,
    palette: PlayerAtmospherePalette,
    onTopActionClick: () -> Unit,
    onSkipPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onOpenOutputOptions: () -> Unit
) {
    val modeIcon = if (isOnlineTrack) {
        if (playbackState.repeatMode == PlaybackRepeatMode.ONE) EnbeesIcons.RepeatOne else EnbeesIcons.Repeat
    } else {
        if (playbackState.shuffleMode == PlaybackShuffleMode.SMART_SHUFFLE) EnbeesIcons.SmartShuffle else EnbeesIcons.Shuffle
    }
    val modeActive = if (isOnlineTrack) {
        playbackState.repeatMode != PlaybackRepeatMode.OFF
    } else {
        playbackState.shuffleMode != PlaybackShuffleMode.NORMAL
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(
            onClick = onTopActionClick,
            modifier = Modifier.minimumInteractiveComponentSize()
        ) {
            Icon(
                imageVector = modeIcon,
                contentDescription = if (isOnlineTrack) "Repeat mode" else "Shuffle mode",
                tint = if (modeActive) palette.accentSoft else palette.onSurfaceMuted,
                modifier = Modifier.size(22.dp)
            )
        }

        IconButton(
            onClick = onSkipPrevious,
            modifier = Modifier.minimumInteractiveComponentSize()
        ) {
            Icon(
                imageVector = EnbeesIcons.SkipPrevious,
                contentDescription = "Previous track",
                tint = palette.onSurface,
                modifier = Modifier.size(30.dp)
            )
        }

        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(64.dp)
                .clip(CircleShape)
                .background(palette.accentSoft)
                .clickable(onClick = onTogglePlayPause)
                .testTag("now_playing_play_pause"),
            contentAlignment = Alignment.Center
        ) {
            if (playbackState.isBuffering) {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 2.6.dp,
                    color = palette.bottomBg
                )
            } else {
                Icon(
                    imageVector = if (playbackState.isPlaying) EnbeesIcons.Pause else EnbeesIcons.Play,
                    contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                    tint = palette.bottomBg,
                    modifier = Modifier.size(32.dp)
                )
            }
        }

        IconButton(
            onClick = onSkipNext,
            modifier = Modifier.minimumInteractiveComponentSize()
        ) {
            Icon(
                imageVector = EnbeesIcons.SkipNext,
                contentDescription = "Next track",
                tint = palette.onSurface,
                modifier = Modifier.size(30.dp)
            )
        }

        IconButton(
            onClick = onOpenOutputOptions,
            modifier = Modifier.minimumInteractiveComponentSize()
        ) {
            Icon(
                imageVector = EnbeesIcons.MoreDots,
                contentDescription = "More options",
                tint = palette.onSurfaceMuted,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
fun HighResTrackArtwork(
    track: TrackEntity,
    contentScale: ContentScale,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val artworkLoader = LocalTrackArtworkLoader.current

    if (track.isOnlineStream && track.filePath.startsWith("http", ignoreCase = true)) {
        var useFallback by remember(track.filePath) { mutableStateOf(false) }
        Box(modifier = modifier.background(Color(0xFF050506)), contentAlignment = Alignment.Center) {
            if (useFallback) {
                Image(
                    painter = painterResource(id = R.drawable.enbees_logo),
                    contentDescription = track.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp)
                )
            }
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(track.filePath)
                    .size(720)
                    .crossfade(true)
                    .build(),
                contentDescription = track.title,
                contentScale = contentScale,
                onError = { useFallback = true },
                onSuccess = { useFallback = false },
                modifier = Modifier.fillMaxSize()
            )
        }
    } else {
        var localBitmap by remember(track.uriString, track.albumId) { mutableStateOf<Bitmap?>(null) }
        LaunchedEffect(track.uriString, track.albumId, artworkLoader) {
            val bytes = artworkLoader?.peekMemory(track.uriString)
                ?: withContext(Dispatchers.IO) { artworkLoader?.loadArtworkBytes(context, track) }
            localBitmap = if (bytes != null && bytes.isNotEmpty()) {
                withContext(Dispatchers.Default) {
                    runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
                }
            } else null
        }
        val imageBitmap = remember(localBitmap) { localBitmap?.asImageBitmap() }
        if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = track.title,
                contentScale = contentScale,
                modifier = modifier
            )
        } else {
            Box(modifier = modifier.background(Color(0xFF050506)), contentAlignment = Alignment.Center) {
                Image(
                    painter = painterResource(id = R.drawable.enbees_logo),
                    contentDescription = track.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(28.dp)
                )
            }
        }
    }
}
