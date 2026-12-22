package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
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
import com.example.viewmodel.PlaybackRepeatMode
import com.example.viewmodel.PlaybackShuffleMode
import com.example.viewmodel.PlayerUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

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
 * Layout #4: Full Poster — cinematic full-bleed artwork seamlessly gradient-blended into
 * the theme-harmonized player backdrop, with live lyrics floating directly over the artwork
 * (active line luminous, unexposed lines subtly translucent so artwork shines through).
 */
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
    onOpenQueue: () -> Unit
) {
    val darkBase = Color(0xFF0B0A0D)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to darkBase,
                        0.40f to palette.midBg.copy(alpha = 0.55f),
                        0.82f to palette.bottomBg.copy(alpha = 0.88f),
                        1.0f to darkBase
                    )
                )
            )
    ) {
        // Subtle ambient blurred artwork wash filling the background seamlessly
        HighResTrackArtwork(
            track = track,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(0.28f)
                .blur(40.dp)
        )

        // Deep dark atmospheric vignette so upper lyrics stay sharp even on pure white artwork
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Black.copy(alpha = 0.86f),
                            0.30f to Color.Black.copy(alpha = 0.72f),
                            0.58f to Color.Black.copy(alpha = 0.45f),
                            0.84f to Color.Black.copy(alpha = 0.82f),
                            1.0f to Color.Black.copy(alpha = 0.94f)
                        )
                    )
                )
        )

        Column(modifier = Modifier.fillMaxSize()) {
            PlayerDragHandle(palette = palette, onClose = onClose)

            // Open upper dark-gradient slot holding centered high-contrast live lyrics
            PosterOverlaidLyricsStage(
                lyrics = lyrics,
                parsedSynced = parsedSynced,
                translatedLyricsLines = translatedLyricsLines,
                showTranslatedLyrics = showTranslatedLyrics,
                positionMs = positionMs,
                palette = palette,
                fallbackHint = fallbackLyricHint,
                onSeekToMs = onSeekToMs,
                onOpenLyrics = onOpenLyrics,
                onTogglePlayPause = onTogglePlayPause,
                modifier = Modifier
                    .weight(0.42f)
                    .fillMaxWidth()
            )

            // Full visible poster artwork anchored lower with blurred/feathered fade on all 4 edges
            Box(
                modifier = Modifier
                    .weight(0.58f)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .clickable(onClick = onTogglePlayPause),
                contentAlignment = Alignment.BottomCenter
            ) {
                HighResTrackArtwork(
                    track = track,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 460.dp)
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            // Soft feather along top & bottom edges
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to Color.Transparent,
                                        0.16f to Color.Black,
                                        0.86f to Color.Black,
                                        1.0f to Color.Transparent
                                    )
                                ),
                                blendMode = BlendMode.DstIn
                            )
                            // Soft feather along left & right edges approaching screen borders
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colorStops = arrayOf(
                                        0.0f to Color.Transparent,
                                        0.14f to Color.Black,
                                        0.86f to Color.Black,
                                        1.0f to Color.Transparent
                                    )
                                ),
                                blendMode = BlendMode.DstIn
                            )
                        }
                )
            }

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
                                fontSize = 23.sp,
                                fontWeight = FontWeight.ExtraBold
                            ),
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track.displayArtist(),
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                            color = Color.White.copy(alpha = 0.84f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = contextSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.64f),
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
                            tint = if (track.isFavorite) palette.accentSoft else Color.White.copy(alpha = 0.90f)
                        )
                    }
                }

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
private fun PosterOverlaidLyricsStage(
    lyrics: LyricsEntity?,
    parsedSynced: List<LrcLine>,
    translatedLyricsLines: Map<Int, String>,
    showTranslatedLyrics: Boolean,
    positionMs: Long,
    palette: PlayerAtmospherePalette,
    fallbackHint: String,
    onSeekToMs: (Long) -> Unit,
    onOpenLyrics: () -> Unit,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val activeIndex = remember(parsedSynced, positionMs) {
        LrcParser.findActiveLineIndex(parsedSynced, positionMs)
    }
    val effectiveCenterIndex = when {
        activeIndex >= 0 -> activeIndex
        parsedSynced.isNotEmpty() -> 0
        else -> -1
    }
    val plainLines = remember(lyrics?.plainLyrics) {
        lyrics?.plainLyrics.orEmpty()
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
    val listState = rememberLazyListState()
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var userScrollingHold by remember { mutableStateOf(false) }
    var hasInitialCentered by remember(parsedSynced.size, parsedSynced.firstOrNull()?.timeMs) {
        mutableStateOf(false)
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            userScrollingHold = true
        } else if (userScrollingHold) {
            delay(2200)
            userScrollingHold = false
        }
    }

    val defaultHalfLinePx = remember(density) { with(density) { 20.dp.toPx() }.toInt() }
    val centerPaddingDp = remember(viewportHeightPx, density) {
        if (viewportHeightPx > 0) {
            with(density) { (viewportHeightPx / 2f).toDp() }
        } else {
            72.dp
        }
    }

    LaunchedEffect(effectiveCenterIndex, parsedSynced.size, viewportHeightPx, userScrollingHold) {
        if (userScrollingHold || viewportHeightPx <= 0 || effectiveCenterIndex < 0 || effectiveCenterIndex >= parsedSynced.size) {
            return@LaunchedEffect
        }
        val measuredHalf = listState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.index == effectiveCenterIndex }
            ?.size
            ?.div(2)
            ?: defaultHalfLinePx
        runCatching {
            if (!hasInitialCentered) {
                listState.scrollToItem(effectiveCenterIndex, measuredHalf)
                hasInitialCentered = true
            } else {
                listState.animateScrollToItem(effectiveCenterIndex, measuredHalf)
            }
        }
    }

    val strongShadow = remember {
        Shadow(
            color = Color.Black.copy(alpha = 0.85f),
            offset = Offset(0f, 2f),
            blurRadius = 10f
        )
    }

    Box(
        modifier = modifier
            .onSizeChanged { viewportHeightPx = it.height }
            .clickable(onClick = onTogglePlayPause)
    ) {
        when {
            parsedSynced.isNotEmpty() -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to Color.Transparent,
                                        0.16f to Color.Black,
                                        0.84f to Color.Black,
                                        1.0f to Color.Transparent
                                    )
                                ),
                                blendMode = BlendMode.DstIn
                            )
                        },
                    contentPadding = PaddingValues(
                        start = 24.dp,
                        end = 24.dp,
                        top = centerPaddingDp,
                        bottom = centerPaddingDp
                    ),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    itemsIndexed(parsedSynced, key = { idx, line -> "poster_${line.timeMs}_$idx" }) { idx, line ->
                        val isActive = idx == activeIndex
                        val distance = if (activeIndex >= 0) abs(idx - activeIndex) else idx.coerceAtMost(4)
                        val targetAlpha = when {
                            isActive -> 1.0f
                            distance == 1 -> 0.50f
                            distance == 2 -> 0.30f
                            else -> 0.16f
                        }
                        val lineAlpha by animateFloatAsState(
                            targetValue = targetAlpha,
                            animationSpec = tween(260),
                            label = "poster_lyric_alpha_$idx"
                        )
                        val lineScale by animateFloatAsState(
                            targetValue = if (isActive) 1.02f else 0.95f,
                            animationSpec = tween(260),
                            label = "poster_lyric_scale_$idx"
                        )
                        val nextStart = parsedSynced.getOrNull(idx + 1)?.timeMs
                        val sweep = when {
                            isActive -> LrcParser.computeLineSweepProgress(line, nextStart, positionMs)
                            activeIndex > idx -> 1f
                            else -> 0f
                        }
                        val translated = if (showTranslatedLyrics) translatedLyricsLines[idx] else null

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    scaleX = lineScale
                                    scaleY = lineScale
                                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                                }
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    userScrollingHold = false
                                    onSeekToMs(line.timeMs)
                                }
                                .padding(vertical = 2.dp)
                                .alpha(lineAlpha)
                        ) {
                            if (isActive) {
                                KaraokeSweepText(
                                    text = line.text,
                                    sweepProgress = sweep,
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontSize = 21.sp,
                                        lineHeight = 27.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    ),
                                    dimColor = Color.White.copy(alpha = 0.62f),
                                    activeColor = Color.White,
                                    glowColor = Color.Black.copy(alpha = 0.8f),
                                    baseShadow = strongShadow,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                Text(
                                    text = line.text,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = 18.sp,
                                        lineHeight = 23.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        shadow = strongShadow
                                    ),
                                    color = Color.White.copy(alpha = 0.92f),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            if (!translated.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = translated,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = if (isActive) 13.5.sp else 12.5.sp,
                                        lineHeight = 18.sp,
                                        shadow = Shadow(
                                            color = Color.Black.copy(alpha = 0.45f),
                                            offset = Offset(0f, 1.5f),
                                            blurRadius = 4f
                                        )
                                    ),
                                    color = if (isActive) {
                                        palette.accentSoft.copy(alpha = 0.94f)
                                    } else {
                                        Color.White.copy(alpha = 0.72f)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            plainLines.isNotEmpty() -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to Color.Transparent,
                                        0.10f to Color.Black,
                                        0.88f to Color.Black,
                                        1.0f to Color.Transparent
                                    )
                                ),
                                blendMode = BlendMode.DstIn
                            )
                        },
                    contentPadding = PaddingValues(
                        start = 24.dp,
                        end = 24.dp,
                        top = 40.dp,
                        bottom = 52.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(11.dp)
                ) {
                    itemsIndexed(plainLines) { _, line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 18.sp,
                                lineHeight = 24.sp,
                                fontWeight = FontWeight.Medium,
                                shadow = Shadow(
                                    color = Color.Black.copy(alpha = 0.45f),
                                    offset = Offset(0f, 2f),
                                    blurRadius = 6f
                                )
                            ),
                            color = Color.White.copy(alpha = 0.74f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenLyrics)
                        )
                    }
                }
            }

            else -> {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.Black.copy(alpha = 0.34f),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 24.dp, vertical = 14.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onOpenLyrics)
                ) {
                    Text(
                        text = "$fallbackHint  ›",
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                        color = Color.White.copy(alpha = 0.76f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }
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
