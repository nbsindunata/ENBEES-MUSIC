package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.local.LyricsEntity
import com.example.data.local.TrackEntity
import com.example.data.lyrics.LrcLine
import com.example.data.lyrics.LrcParser
import com.example.player.AudioOutputState
import com.example.ui.components.EnbeesIcons
import com.example.ui.components.LocalTrackArtworkLoader
import com.example.ui.displayArtist
import com.example.ui.displayTitle
import com.example.ui.formatDurationClock
import com.example.viewmodel.PlaybackRepeatMode
import com.example.viewmodel.PlaybackShuffleMode
import com.example.viewmodel.PlayerUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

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
 * Layout #4: Curved Poster — upper edge-to-edge artwork clipped along a sweeping concave diagonal wave,
 * custom curved Canvas seekbar tracing the artwork wave, warm atmospheric backdrop,
 * large bold synced lyrics + next line, vertical 6-button right rail, and bottom deck.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullPosterPlayerLayout(
    track: TrackEntity,
    playbackState: PlayerUiState,
    isOnlineTrack: Boolean,
    lyrics: LyricsEntity?,
    parsedSynced: List<LrcLine>,
    translatedLyricsLines: Map<Int, String> = emptyMap(),
    showTranslatedLyrics: Boolean = false,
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
    onSeekToMs: (Long) -> Unit = {},
    onVolumeChange: (Float) -> Unit,
    onOpenOutputOptions: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenLayoutPicker: () -> Unit = {}
) {
    val activeIndex = remember(parsedSynced, positionMs) {
        LrcParser.findActiveLineIndex(parsedSynced, positionMs)
    }
    val plainLines = remember(lyrics?.plainLyrics) {
        lyrics?.plainLyrics.orEmpty()
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
    val currentLyricText = remember(parsedSynced, activeIndex, plainLines, fallbackLyricHint) {
        when {
            parsedSynced.isNotEmpty() -> {
                val idx = if (activeIndex >= 0) activeIndex else 0
                parsedSynced.getOrNull(idx)?.text.orEmpty()
            }
            plainLines.isNotEmpty() -> plainLines.first()
            else -> fallbackLyricHint
        }
    }
    val nextLyricText = remember(parsedSynced, activeIndex, plainLines) {
        when {
            parsedSynced.isNotEmpty() -> {
                val nextIdx = if (activeIndex >= 0) activeIndex + 1 else 1
                parsedSynced.getOrNull(nextIdx)?.text.orEmpty()
            }
            plainLines.size > 1 -> plainLines[1]
            else -> ""
        }
    }

    val waveY0Frac = 0.385f
    val waveY1Frac = 0.352f
    val waveY2Frac = 0.252f
    val artContainerFrac = 0.415f

    val artworkWaveClipShape = remember {
        GenericShape { size, _ ->
            val y0 = size.height * (waveY0Frac / artContainerFrac)
            val y1 = size.height * (waveY1Frac / artContainerFrac)
            val y2 = size.height * (waveY2Frac / artContainerFrac)
            moveTo(0f, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width, y2)
            quadraticTo(size.width * 0.52f, y1, 0f, y0)
            close()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to palette.topBg,
                        0.45f to palette.midBg,
                        0.85f to palette.bottomBg,
                        1.0f to Color(0xFF0E0C08)
                    )
                )
            )
    ) {
        val density = LocalDensity.current
        val fullWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val fullHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val seekGapPx = with(density) { 6.dp.toPx() }

        // Warm ambient radial highlight matching artwork palette
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            palette.accentGlow.copy(alpha = 0.18f),
                            Color.Transparent
                        ),
                        center = Offset(fullWidthPx * 0.72f, fullHeightPx * 0.44f),
                        radius = fullWidthPx * 0.95f
                    )
                )
        )

        // Upper ~40% edge-to-edge album artwork clipped with sweeping concave wave
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(artContainerFrac)
                .align(Alignment.TopCenter)
                .clip(artworkWaveClipShape)
                .clickable(onClick = onTogglePlayPause)
        ) {
            HighResTrackArtwork(
                track = track,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // Subtle top scrim so drag handle remains crisp over bright artwork
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.42f), Color.Transparent)
                        )
                    )
            )
        }

        // Top drag handle pill
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            PlayerDragHandle(palette = palette, onClose = onClose)
        }

        // Interactive curved Canvas seekbar tracing the artwork wave
        val bandTopPx = fullHeightPx * (waveY2Frac - 0.03f)
        val bandHeightPx = fullHeightPx * ((waveY0Frac - waveY2Frac) + 0.08f)
        val bandTopDp = with(density) { bandTopPx.toDp() }
        val bandHeightDp = with(density) { bandHeightPx.toDp() }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = bandTopDp)
                .height(bandHeightDp)
                .pointerInput(durationMs) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        onSeekDrag(frac)
                        onSeekFinish()
                    }
                }
                .pointerInput(durationMs) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            onSeekDrag(frac)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                            onSeekDrag(frac)
                        },
                        onDragEnd = { onSeekFinish() },
                        onDragCancel = { onSeekFinish() }
                    )
                }
                .testTag("now_playing_seekbar")
        ) {
            val w = size.width
            val p0 = Offset(0f, (fullHeightPx * waveY0Frac + seekGapPx) - bandTopPx)
            val p1 = Offset(w * 0.52f, (fullHeightPx * waveY1Frac + seekGapPx) - bandTopPx)
            val p2 = Offset(w, (fullHeightPx * waveY2Frac + seekGapPx) - bandTopPx)

            val fullPath = Path().apply {
                moveTo(p0.x, p0.y)
                quadraticTo(p1.x, p1.y, p2.x, p2.y)
            }
            drawPath(
                path = fullPath,
                color = Color.White.copy(alpha = 0.22f),
                style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
            )

            val t = seekSliderValue.coerceIn(0f, 1f)
            val q0 = Offset(
                p0.x + (p1.x - p0.x) * t,
                p0.y + (p1.y - p0.y) * t
            )
            val q1 = Offset(
                p1.x + (p2.x - p1.x) * t,
                p1.y + (p2.y - p1.y) * t
            )
            val bt = Offset(
                q0.x + (q1.x - q0.x) * t,
                q0.y + (q1.y - q0.y) * t
            )

            val activePath = Path().apply {
                moveTo(p0.x, p0.y)
                quadraticTo(q0.x, q0.y, bt.x, bt.y)
            }
            drawPath(
                path = activePath,
                color = palette.accentSoft,
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            )

            drawCircle(
                color = palette.accentSoft.copy(alpha = 0.30f),
                radius = 9.5.dp.toPx(),
                center = bt
            )
            drawCircle(
                color = palette.accentSoft,
                radius = 5.dp.toPx(),
                center = bt
            )
        }

        // Elapsed time label at left end of curved seekbar
        val elapsedLabel = remember(positionMs) { formatDurationClock(positionMs) }
        val remainingMs = (durationMs - positionMs).coerceAtLeast(0L)
        val remainingLabel = remember(remainingMs) { "-${formatDurationClock(remainingMs)}" }

        Text(
            text = elapsedLabel,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium
            ),
            color = palette.accentSoft.copy(alpha = 0.85f),
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset {
                    IntOffset(
                        x = with(density) { 16.dp.roundToPx() },
                        y = (fullHeightPx * waveY0Frac + seekGapPx + with(density) { 8.dp.toPx() }).roundToInt()
                    )
                }
        )

        // Remaining time label at right end of curved seekbar
        Text(
            text = remainingLabel,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium
            ),
            color = palette.accentSoft.copy(alpha = 0.80f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset {
                    IntOffset(
                        x = -with(density) { 16.dp.roundToPx() },
                        y = (fullHeightPx * waveY2Frac + seekGapPx + with(density) { 8.dp.toPx() }).roundToInt()
                    )
                }
        )

        // Lower section: middle lyrics/metadata + 6-button right rail, plus bottom deck
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = maxHeight * 0.425f)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Middle-left: bold white current lyric + dimmed next line, and track title/artist/album below
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(top = 6.dp, bottom = 10.dp, end = 10.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenLyrics)
                            .padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = currentLyricText,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = 25.sp,
                                lineHeight = 31.sp,
                                fontWeight = FontWeight.ExtraBold
                            ),
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (nextLyricText.isNotBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = nextLyricText,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = 20.sp,
                                    lineHeight = 25.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = Color.White.copy(alpha = 0.42f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = track.displayTitle(),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = 20.sp,
                                fontWeight = FontWeight.ExtraBold
                            ),
                            color = palette.accentSoft,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track.displayArtist(),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = palette.onSurfaceMuted.copy(alpha = 0.90f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = contextSubtitle,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                            color = palette.onSurfaceMuted.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Middle-right: vertical stack of 6 frosted circular buttons
                Column(
                    modifier = Modifier.fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceEvenly,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    PosterRailGlassButton(
                        icon = Icons.Outlined.ScreenRotation,
                        contentDescription = "Switch player layout",
                        tint = palette.accentSoft,
                        onClick = onOpenLayoutPicker,
                        modifier = Modifier.testTag("poster_layout_switch_button")
                    )
                    PosterRailGlassButton(
                        icon = EnbeesIcons.MoreDots,
                        contentDescription = "More options",
                        tint = palette.accentSoft,
                        onClick = onOpenOutputOptions
                    )
                    PosterRailGlassButton(
                        icon = if (track.isFavorite) EnbeesIcons.HeartFilled else EnbeesIcons.HeartOutline,
                        contentDescription = "Favorite",
                        tint = if (track.isFavorite) palette.accentSoft else palette.accentSoft.copy(alpha = 0.85f),
                        onClick = onToggleFavorite,
                        modifier = Modifier.testTag("now_playing_favorite_button")
                    )
                    PosterRailGlassButton(
                        icon = EnbeesIcons.SkipPrevious,
                        contentDescription = "Previous track",
                        tint = palette.accentSoft,
                        onClick = onSkipPrevious
                    )
                    IconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(48.dp)
                            .testTag("now_playing_play_pause")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(41.dp)
                                .clip(CircleShape)
                                .background(palette.controlSurfaceActive)
                                .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            if (playbackState.isBuffering) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = palette.accentSoft
                                )
                            } else {
                                Icon(
                                    imageVector = if (playbackState.isPlaying) EnbeesIcons.Pause else EnbeesIcons.Play,
                                    contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                                    tint = palette.accentSoft,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }
                    }
                    PosterRailGlassButton(
                        icon = EnbeesIcons.SkipNext,
                        contentDescription = "Next track",
                        tint = palette.accentSoft,
                        onClick = onSkipNext
                    )
                }
            }

            // Footer deck: spec line + volume bar + centered Lossless/Hi-Res badge + 3 icons + output label
            val badgeInfo = LocalPlayerQualityBadgeInfo.current
            val isUsbDirect = LocalPlayerBitPerfectActive.current
            val routeIcon = outputCategoryIcon(audioOutputState.category)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(top = 4.dp, bottom = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = audioSpecLine,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    color = palette.onSurfaceMuted.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onOpenPipeline)
                        .testTag("audio_pipeline_spec_badge")
                        .padding(horizontal = 10.dp, vertical = 2.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = EnbeesIcons.VolumeLow,
                        contentDescription = "Volume down",
                        tint = palette.accentSoft.copy(alpha = 0.80f),
                        modifier = Modifier.size(18.dp)
                    )
                    Slider(
                        value = audioOutputState.volumeFraction.coerceIn(0f, 1f),
                        onValueChange = onVolumeChange,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.Transparent,
                            activeTrackColor = palette.accentSoft,
                            inactiveTrackColor = palette.onSurface.copy(alpha = 0.18f)
                        ),
                        thumb = { Box(modifier = Modifier.size(10.dp)) },
                        track = { sliderState ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.5.dp)
                                    .clip(CircleShape)
                                    .background(palette.onSurface.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(sliderState.value.coerceIn(0f, 1f))
                                        .height(5.5.dp)
                                        .clip(CircleShape)
                                        .background(palette.accentSoft)
                                )
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(24.dp)
                            .testTag("now_playing_volume_slider")
                    )
                    Icon(
                        imageVector = EnbeesIcons.VolumeHigh,
                        contentDescription = "Volume up",
                        tint = palette.accentSoft.copy(alpha = 0.80f),
                        modifier = Modifier.size(18.dp)
                    )
                }

                if (badgeInfo != null) {
                    com.example.ui.components.AudioQualityBadge(
                        tier = badgeInfo.tier,
                        isBitPerfectActive = isUsbDirect,
                        formatLabel = badgeInfo.formatLabel,
                        onClick = onOpenPipeline
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onOpenLyrics,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("toggle_lyrics_view_button")
                    ) {
                        Icon(
                            imageVector = EnbeesIcons.Lyrics,
                            contentDescription = "Lyrics",
                            tint = palette.accentSoft.copy(alpha = 0.88f),
                            modifier = Modifier.size(23.dp)
                        )
                    }

                    IconButton(
                        onClick = onOpenOutputOptions,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("now_playing_output_button")
                    ) {
                        Icon(
                            imageVector = routeIcon,
                            contentDescription = "Audio output and options",
                            tint = palette.accentSoft,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    IconButton(
                        onClick = onOpenQueue,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("now_playing_queue_button")
                    ) {
                        Icon(
                            imageVector = EnbeesIcons.Queue,
                            contentDescription = "Queue",
                            tint = palette.accentSoft.copy(alpha = 0.88f),
                            modifier = Modifier.size(23.dp)
                        )
                    }
                }

                Text(
                    text = audioOutputState.deviceLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = palette.accentSoft.copy(alpha = 0.86f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onOpenPipeline)
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun PosterRailGlassButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    IconButton(
        onClick = onClick,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(48.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.11f))
                .border(0.75.dp, Color.White.copy(alpha = 0.14f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(20.dp)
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
                    runCatching {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        var sample = 1
                        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
                        while (maxSide > 0 && (maxSide / sample) > 1024) {
                            sample *= 2
                        }
                        BitmapFactory.decodeByteArray(
                            bytes,
                            0,
                            bytes.size,
                            BitmapFactory.Options().apply { inSampleSize = sample }
                        )
                    }.getOrNull()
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
