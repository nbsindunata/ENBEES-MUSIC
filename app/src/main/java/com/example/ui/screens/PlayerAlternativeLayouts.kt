package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.audiofx.Visualizer
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.SwapVert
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.local.LyricsEntity
import com.example.data.local.TrackEntity
import com.example.data.lyrics.LrcLine
import com.example.data.lyrics.LrcParser
import com.example.data.lyrics.LyricWord
import com.example.player.AudioEngineBridge
import com.example.player.AudioOutputState
import com.example.ui.components.EnbeesIcons
import com.example.ui.components.LocalTrackArtworkLoader
import com.example.ui.components.rememberPlayerArtworkUrl
import com.example.ui.displayArtist
import com.example.ui.displayTitle
import com.example.ui.formatDurationClock
import com.example.viewmodel.PlaybackRepeatMode
import com.example.viewmodel.PlaybackShuffleMode
import com.example.viewmodel.PlayerUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Layout #1: Enbees Signature — the redesign-phase player. Large rounded
 * artwork with a glass format chip and favourite button overlaid, bold sans
 * title block, lyric preview pill, and the transport row inside a floating
 * glass capsule with a gold rim, matching the online home's capsule language.
 * All existing features stay reachable through the shared bottom deck.
 */
@Composable
fun EnbeesSignaturePlayerLayout(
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
    Column(modifier = Modifier.fillMaxSize()) {
        PlayerDragHandle(palette = palette, onClose = onClose)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                contentAlignment = Alignment.Center
            ) {
                val artSize = minOf(maxWidth, maxHeight * 0.98f, 392.dp)
                Box(
                    modifier = Modifier
                        .size(artSize)
                        .shadow(26.dp, RoundedCornerShape(32.dp), ambientColor = palette.accentGlow, spotColor = palette.accentGlow)
                        .clip(RoundedCornerShape(32.dp))
                        .border(1.dp, palette.accentSoft.copy(alpha = 0.22f), RoundedCornerShape(32.dp))
                        .testTag("player_signature_artwork")
                ) {
                    HighResTrackArtwork(
                        track = track,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(onClick = onTogglePlayPause)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.62f to Color.Transparent,
                                        1.0f to Color.Black.copy(alpha = 0.42f)
                                    )
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(14.dp)
                            .widthIn(max = 264.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.Black.copy(alpha = 0.46f))
                            .border(1.dp, palette.accentSoft.copy(alpha = 0.38f), RoundedCornerShape(999.dp))
                            .clickable(onClick = onOpenPipeline)
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                            .testTag("player_signature_format_chip")
                    ) {
                        Text(
                            text = audioSpecLine,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.SansSerif
                            ),
                            color = palette.accentSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(14.dp)
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.38f))
                            .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape)
                            .clickable(onClick = onToggleFavorite)
                            .testTag("now_playing_favorite_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (track.isFavorite) EnbeesIcons.HeartFilled else EnbeesIcons.HeartOutline,
                            contentDescription = "Favorite",
                            tint = if (track.isFavorite) palette.accentSoft else Color.White,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 540.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text(
                    text = contextSubtitle.uppercase(),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.SansSerif,
                        letterSpacing = 1.4.sp
                    ),
                    color = palette.accentSoft.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.displayTitle(),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 27.sp,
                        lineHeight = 31.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.SansSerif
                    ),
                    color = palette.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.displayArtist(),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 16.sp,
                        fontFamily = FontFamily.SansSerif
                    ),
                    color = palette.onSurfaceMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(999.dp))
                        .background(palette.controlSurface.copy(alpha = 0.58f))
                        .border(1.dp, palette.accentSoft.copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 16.dp, vertical = 9.dp)
                ) {
                    SingleLineKaraokePreview(
                        parsedSynced = parsedSynced,
                        positionMs = positionMs,
                        palette = palette,
                        fallbackHint = fallbackLyricHint,
                        onClick = onOpenLyrics
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(999.dp))
                        .background(palette.controlSurface.copy(alpha = 0.76f))
                        .border(1.dp, palette.accentSoft.copy(alpha = 0.24f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                        .testTag("player_signature_transport_capsule")
                ) {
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
                val discSize = minOf(maxWidth * 0.92f, maxHeight * 0.98f, 344.dp)
                Box(contentAlignment = Alignment.Center) {
                    // Platter the record sits on: walnut-gold rim, strobe
                    // dots and a soft shadow so the disc reads solid.
                    Canvas(modifier = Modifier.size(discSize + 18.dp)) {
                        val c = center
                        val r = size.minDimension / 2f
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(Color(0xFF3A2A1C), Color(0xFF1D140E), Color(0xFF120D0A)),
                                center = c, radius = r
                            ),
                            radius = r, center = c
                        )
                        drawCircle(
                            color = palette.accentGlow.copy(alpha = 0.55f),
                            radius = r - 1.5f, center = c, style = Stroke(2f)
                        )
                        for (i in 0 until 60) {
                            val a = Math.toRadians(i * 6.0)
                            val rr = r - 7f
                            drawCircle(
                                color = Color.White.copy(alpha = if (i % 5 == 0) 0.5f else 0.22f),
                                radius = if (i % 5 == 0) 2.2f else 1.4f,
                                center = Offset(
                                    c.x + kotlin.math.cos(a).toFloat() * rr,
                                    c.y + kotlin.math.sin(a).toFloat() * rr
                                )
                            )
                        }
                    }
                    SpinningVinylDisc(
                        track = track,
                        rotationDeg = rotationDeg,
                        accentGlow = palette.accentGlow,
                        showSpindle = true,
                        onClick = onTogglePlayPause,
                        modifier = Modifier.size(discSize)
                    )
                }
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

// ---------- Curved Poster constants, read-only FFT tap & expressive lyrics helpers ----------

const val POSTER_RIM_REST_DP = 4.2f
const val POSTER_RIM_EXPAND_DP = 2.8f
const val POSTER_RIM_TOUCH_TOLERANCE_DP = 30f
const val POSTER_RIM_VISUALIZER_OFFSET_DP = 6.5f
const val POSTER_ENTER_LEAD_MS = 420L
const val POSTER_GAP_EXIT_DELAY_MS = 650L
const val POSTER_INTERLUDE_THRESHOLD_MS = 4000L

enum class LyricAlignment { Start, End }

data class PosterLyricEntry(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val words: List<LyricWord>,
    val subText: String? = null,
    val isBackground: Boolean = false,
    val alignment: LyricAlignment = LyricAlignment.Start
)

data class LyricsStyleSpec(
    val continuousGlowAlpha: Float,
    val heldGlowAlpha: Float,
    val rise: Boolean,
    val riseDp: Float,
    val wordPopScale: Float,
    val feather: Boolean,
    val shimmer: Boolean
)

enum class LyricsStyle(private val baseSpec: LyricsStyleSpec) {
    MOTION(
        LyricsStyleSpec(
            continuousGlowAlpha = 0.52f,
            heldGlowAlpha = 0.84f,
            rise = true,
            riseDp = 2.6f,
            wordPopScale = 1.0f,
            feather = true,
            shimmer = false
        )
    ),
    LIFT(
        LyricsStyleSpec(
            continuousGlowAlpha = 0f,
            heldGlowAlpha = 0f,
            rise = true,
            riseDp = 6.0f,
            wordPopScale = 1.06f,
            feather = false,
            shimmer = false
        )
    ),
    WAVE(
        LyricsStyleSpec(
            continuousGlowAlpha = 0.18f,
            heldGlowAlpha = 0.30f,
            rise = false,
            riseDp = 0f,
            wordPopScale = 1.0f,
            feather = true,
            shimmer = true
        )
    ),
    PLAIN(
        LyricsStyleSpec(
            continuousGlowAlpha = 0f,
            heldGlowAlpha = 0f,
            rise = false,
            riseDp = 0f,
            wordPopScale = 1.0f,
            feather = false,
            shimmer = false
        )
    );

    fun spec(isStrip: Boolean = false): LyricsStyleSpec {
        if (!isStrip) return baseSpec
        return baseSpec.copy(
            continuousGlowAlpha = baseSpec.continuousGlowAlpha * 0.55f,
            heldGlowAlpha = baseSpec.heldGlowAlpha * 0.55f,
            riseDp = baseSpec.riseDp * 0.5f,
            wordPopScale = 1f + (baseSpec.wordPopScale - 1f) * 0.5f
        )
    }
}

/**
 * Read-only FFT spectrum tap attached to Android's Visualizer session strictly when the Poster UI
 * is in the foreground (or auto-sync explicitly needs audio energy). Never modifies audio samples,
 * keeping DSP bypass and Bit-Perfect USB output completely untouched.
 */
class PosterSpectrumTap(private val binCount: Int = 24) {
    @Volatile var active: Boolean = false
    @Volatile var uiForeground: Boolean = false
    @Volatile var autoSyncActive: Boolean = false
    @Volatile var audible: Boolean = false

    val observing: Boolean
        get() = (active && uiForeground) || autoSyncActive

    private val lock = Any()
    private var spectrum = FloatArray(binCount)
    private var visualizer: Visualizer? = null
    private var attachedSessionId: Int = -1

    fun attachIfObserving(audioSessionId: Int) {
        if (!observing || audioSessionId <= 0) {
            release()
            return
        }
        synchronized(lock) {
            if (visualizer != null && attachedSessionId == audioSessionId) {
                runCatching { visualizer?.enabled = true }
                return
            }
            releaseLocked()
            runCatching {
                val viz = Visualizer(audioSessionId).apply {
                    captureSize = Visualizer.getCaptureSizeRange()[0].coerceAtLeast(128)
                    setDataCaptureListener(
                        object : Visualizer.OnDataCaptureListener {
                            override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, samplingRate: Int) = Unit
                            override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                                if (!observing || fft == null || fft.size < 4) return
                                val out = FloatArray(binCount)
                                val halfBins = (fft.size / 2).coerceAtLeast(1)
                                for (i in 0 until binCount) {
                                    val src = ((i + 1) * halfBins / (binCount + 1)).coerceIn(1, halfBins - 1)
                                    val re = fft[src * 2].toFloat()
                                    val im = fft[src * 2 + 1].toFloat()
                                    val mag = sqrt(re * re + im * im) / 96f
                                    out[i] = mag.coerceIn(0f, 1f)
                                }
                                spectrum = out
                                audible = out.any { it > 0.03f }
                            }
                        },
                        (Visualizer.getMaxCaptureRate() / 2).coerceAtLeast(10000),
                        false,
                        true
                    )
                    enabled = true
                }
                visualizer = viz
                attachedSessionId = audioSessionId
            }
        }
    }

    fun read(): FloatArray {
        if (!observing) return FloatArray(binCount)
        return spectrum.copyOf()
    }

    fun readBass(): Float {
        if (!observing) return 0f
        val snap = spectrum
        var sum = 0f
        val end = minOf(4, snap.lastIndex)
        for (i in 0..end) sum += snap[i]
        return if (end >= 0) (sum / (end + 1)).coerceIn(0f, 1f) else 0f
    }

    /**
     * Energy across FFT bands 5..16 (~300 Hz–3.4 kHz vocal presence range).
     */
    fun readVocalEnergy(): Float {
        if (!observing) return 0f
        val snap = spectrum
        if (snap.size <= 5) return 0f
        val end = minOf(16, snap.lastIndex)
        var sum = 0f
        var count = 0
        for (i in 5..end) {
            sum += snap[i]
            count++
        }
        return if (count > 0) (sum / count).coerceIn(0f, 1f) else 0f
    }

    fun release() {
        synchronized(lock) { releaseLocked() }
    }

    private fun releaseLocked() {
        runCatching {
            visualizer?.enabled = false
            visualizer?.release()
        }
        visualizer = null
        attachedSessionId = -1
        audible = false
        spectrum = FloatArray(binCount)
    }
}

fun posterMaxBaseSp(widthDp: Float, heightDp: Float, landscape: Boolean): Float {
    val safeW = widthDp.coerceAtLeast(1f)
    val safeH = heightDp.coerceAtLeast(1f)
    val computed = if (landscape) {
        minOf(safeH * 0.38f, safeW * 0.16f)
    } else {
        minOf(safeH * 0.44f, safeW * 0.24f)
    }
    return computed.coerceIn(14f, 116f)
}

fun binarySearchMaxFit(
    minValue: Float,
    maxValue: Float,
    iterations: Int = 8,
    fits: (Float) -> Boolean
): Float {
    if (fits(maxValue)) return maxValue
    var lo = minValue
    var hi = maxValue
    repeat(iterations.coerceAtLeast(1)) {
        val mid = (lo + hi) * 0.5f
        if (fits(mid)) lo = mid else hi = mid
    }
    return lo
}

fun posterWordScales(words: List<String>): List<Float> {
    if (words.size <= 1) return List(words.size) { 1.0f }
    val heroIndex = words
        .withIndex()
        .filter { it.value.count { ch -> ch.isLetterOrDigit() } >= 3 }
        .minByOrNull { it.value.count { ch -> ch.isLetterOrDigit() } }
        ?.index
    return words.mapIndexed { idx, raw ->
        val letterCount = raw.count { it.isLetterOrDigit() }
        when {
            idx == heroIndex -> 1.55f
            letterCount >= 10 -> 0.74f
            else -> 1.0f
        }
    }
}

fun balancedPosterWrap(
    wordWidths: List<Float>,
    space: Float,
    fitWidth: Float
): List<IntRange> {
    val n = wordWidths.size
    if (n == 0) return emptyList()
    if (n == 1) return listOf(0..0)

    fun lineWidth(from: Int, toInclusive: Int): Float {
        var total = 0f
        for (i in from..toInclusive) {
            total += wordWidths[i]
            if (i > from) total += space
        }
        return total
    }

    if (lineWidth(0, n - 1) <= fitWidth) {
        return listOf(0 until n)
    }

    val dpCost = FloatArray(n + 1) { Float.POSITIVE_INFINITY }
    val dpBreak = IntArray(n + 1) { n }
    dpCost[n] = 0f

    for (i in n - 1 downTo 0) {
        var w = 0f
        for (j in i until n) {
            w += wordWidths[j] + if (j > i) space else 0f
            if (j > i && w > fitWidth) break
            val slack = (fitWidth - w).coerceAtLeast(0f)
            val wordCount = j - i + 1
            val isLastLine = j == n - 1
            val orphanPenalty = if (isLastLine && wordCount == 1 && n >= 3) {
                fitWidth * fitWidth * 2.5f
            } else {
                0f
            }
            val linePenalty = (slack * slack) + orphanPenalty
            val total = linePenalty + dpCost[j + 1]
            if (total < dpCost[i]) {
                dpCost[i] = total
                dpBreak[i] = j + 1
            }
        }
    }

    val result = mutableListOf<IntRange>()
    var cur = 0
    while (cur < n) {
        val next = dpBreak[cur].coerceAtLeast(cur + 1)
        result += cur until next
        cur = next
    }
    return result
}

private fun isCjkChar(ch: Char): Boolean {
    val code = ch.code
    return code in 0x4E00..0x9FFF ||
        code in 0x3400..0x4DBF ||
        code in 0x3040..0x30FF ||
        code in 0x31F0..0x31FF
}

private fun isJoinedScriptChar(ch: Char): Boolean {
    val code = ch.code
    return code in 0x0600..0x06FF || // Arabic
        code in 0x0750..0x077F ||
        code in 0x08A0..0x08FF ||
        code in 0x0900..0x097F || // Devanagari
        code in 0x0E00..0x0E7F || // Thai
        isCjkChar(ch)
}

fun posterSplitsIntoLetters(word: String): Boolean {
    if (word.isEmpty()) return false
    return word.none(::isJoinedScriptChar)
}

fun posterSungLength(text: String): Float {
    var total = 0f
    for (ch in text) {
        total += when {
            ch.isWhitespace() -> 0.25f
            isCjkChar(ch) -> 1.65f
            ch.isLetterOrDigit() -> 1.0f
            else -> 0.4f
        }
    }
    return total.coerceAtLeast(0.5f)
}

fun posterTimedWords(line: LrcLine, nextStartMs: Long?): List<LyricWord> {
    if (line.words.isNotEmpty()) return line.words
    val rawText = line.text
    if (rawText.isBlank()) return emptyList()

    val start = line.timeMs.coerceAtLeast(0L)
    val end = (line.endTimeMs ?: nextStartMs?.let {
        start + ((it - start) * 0.90f).toLong().coerceAtLeast(400L)
    } ?: (start + (posterSungLength(rawText) * 160f).toLong().coerceIn(900L, 6_000L)))
        .coerceAtLeast(start + 120L)

    val segments = mutableListOf<String>()
    val lines = rawText.split("\n")
    lines.forEachIndexed { lineIdx, part ->
        val trimmed = part.trim()
        if (trimmed.isNotEmpty()) {
            val hasSpaces = trimmed.any { it.isWhitespace() }
            if (hasSpaces) {
                val spaceTokens = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
                spaceTokens.forEachIndexed { tokIdx, tok ->
                    val suffix = if (tokIdx < spaceTokens.lastIndex) " " else ""
                    segments += tok + suffix
                }
            } else if (trimmed.any(::isCjkChar) && trimmed.length > 2) {
                // Split CJK runs while keeping trailing punctuation attached
                val buf = StringBuilder()
                trimmed.forEach { ch ->
                    if (isCjkChar(ch) && buf.isNotEmpty()) {
                        segments += buf.toString()
                        buf.clear()
                    }
                    buf.append(ch)
                }
                if (buf.isNotEmpty()) segments += buf.toString()
            } else {
                segments += trimmed
            }
        }
        if (lineIdx < lines.lastIndex) {
            if (segments.isNotEmpty()) {
                segments[segments.lastIndex] = segments.last() + "\n"
            } else {
                segments += "\n"
            }
        }
    }

    if (segments.isEmpty()) return emptyList()
    val weights = segments.map { posterSungLength(it) }
    val weightSum = weights.sum().coerceAtLeast(1f)
    val totalSpan = (end - start).coerceAtLeast(segments.size * 40L)
    var cursor = start
    return segments.mapIndexed { idx, seg ->
        val slice = if (idx == segments.lastIndex) {
            (end - cursor).coerceAtLeast(40L)
        } else {
            ((totalSpan * (weights[idx] / weightSum)).toLong()).coerceAtLeast(40L)
        }
        val wEnd = (cursor + slice).coerceAtLeast(cursor + 40L)
        LyricWord(startMs = cursor, endMs = wEnd, text = seg).also {
            cursor = wEnd
        }
    }
}

fun resolveLyricsLines(
    primary: List<LrcLine>,
    activeSecondary: Map<Int, String>?,
    swap: Boolean
): Pair<List<LrcLine>, Map<Int, String>> {
    val cleanSecondary = activeSecondary.orEmpty().filterValues { it.isNotBlank() }
    if (!swap || cleanSecondary.isEmpty()) {
        return primary to cleanSecondary
    }
    val swappedPrimary = primary.mapIndexed { idx, line ->
        val sec = cleanSecondary[idx]
        if (!sec.isNullOrBlank()) line.copy(text = sec, words = emptyList()) else line
    }
    val swappedSecondary = buildMap {
        primary.forEachIndexed { idx, line ->
            if (!cleanSecondary[idx].isNullOrBlank()) {
                put(idx, line.text)
            }
        }
    }
    return swappedPrimary to swappedSecondary
}

fun posterPrepareLines(
    lines: List<LrcLine>,
    secondaryMap: Map<Int, String> = emptyMap(),
    backgroundMap: Map<Int, LrcLine> = emptyMap()
): List<PosterLyricEntry> {
    val out = mutableListOf<PosterLyricEntry>()
    lines.forEachIndexed { idx, line ->
        val nextStart = lines.getOrNull(idx + 1)?.timeMs
        val fallbackEnd = line.endTimeMs
            ?: nextStart?.let { maxOf(line.timeMs + 600L, it - 120L) }
            ?: (line.timeMs + 3_500L)
        out += PosterLyricEntry(
            text = line.text,
            startMs = line.timeMs,
            endMs = fallbackEnd,
            words = posterTimedWords(line, nextStart),
            subText = secondaryMap[idx]?.takeIf { it.isNotBlank() },
            isBackground = false,
            alignment = LyricAlignment.Start
        )
        backgroundMap[idx]?.let { bg ->
            val bgEnd = bg.endTimeMs ?: fallbackEnd
            out += PosterLyricEntry(
                text = bg.text,
                startMs = bg.timeMs,
                endMs = bgEnd.coerceAtLeast(bg.timeMs + 300L),
                words = posterTimedWords(bg, bgEnd),
                subText = null,
                isBackground = true,
                alignment = LyricAlignment.End
            )
        }
    }
    return out.sortedBy { it.startMs }
}

fun posterOverlapsOf(
    entries: List<PosterLyricEntry>,
    positionMs: Long
): List<PosterLyricEntry> {
    if (entries.isEmpty()) return emptyList()
    val leadPos = positionMs + POSTER_ENTER_LEAD_MS

    val active = mutableListOf<PosterLyricEntry>()
    entries.forEachIndexed { idx, entry ->
        val isLast = idx == entries.lastIndex
        val nextEntry = entries.getOrNull(idx + 1)
        val hasLongGapAfter = nextEntry != null && (nextEntry.startMs - entry.endMs) >= 1_500L
        val keepUntil = when {
            isLast -> Long.MAX_VALUE
            hasLongGapAfter -> entry.endMs + POSTER_GAP_EXIT_DELAY_MS
            else -> entry.endMs + 150L
        }
        if (leadPos >= entry.startMs && positionMs <= keepUntil) {
            active += entry
        }
    }
    if (active.size <= 1) return active

    // Ignore sequential lines or brief (~200ms) same-voice tails; stack only true overlaps / backing vocals.
    val latest = active.maxByOrNull { it.startMs } ?: return active
    return active.filter { candidate ->
        if (candidate === latest) return@filter true
        val overlapMs = candidate.endMs - latest.startMs
        val isDifferentVoice = candidate.isBackground != latest.isBackground ||
            candidate.alignment != latest.alignment
        isDifferentVoice && overlapMs > 200L
    }
}

fun posterStackFitScale(overlapCount: Int): Float = when {
    overlapCount <= 1 -> 1.0f
    overlapCount == 2 -> 0.78f
    else -> 0.64f
}

fun posterSideOf(
    entry: PosterLyricEntry,
    duet: Boolean,
    rtl: Boolean
): LyricAlignment {
    if (!duet) return if (rtl) LyricAlignment.End else LyricAlignment.Start
    val base = entry.alignment
    return if (!rtl) base else if (base == LyricAlignment.Start) LyricAlignment.End else LyricAlignment.Start
}

private data class BezierProjection(
    val t: Float,
    val point: Offset,
    val distancePx: Float
)

private fun evalQuadBezier(p0: Offset, p1: Offset, p2: Offset, t: Float): Offset {
    val u = 1f - t
    return Offset(
        x = u * u * p0.x + 2f * u * t * p1.x + t * t * p2.x,
        y = u * u * p0.y + 2f * u * t * p1.y + t * t * p2.y
    )
}

private fun quadBezierTangentDeg(p0: Offset, p1: Offset, p2: Offset, t: Float): Float {
    val dx = 2f * (1f - t) * (p1.x - p0.x) + 2f * t * (p2.x - p1.x)
    val dy = 2f * (1f - t) * (p1.y - p0.y) + 2f * t * (p2.y - p1.y)
    return (atan2(dy, dx) * (180.0 / PI)).toFloat()
}

private fun projectOntoQuadBezier(p0: Offset, p1: Offset, p2: Offset, touch: Offset, samples: Int = 56): BezierProjection {
    var bestT = 0f
    var bestPt = p0
    var bestDist = Float.MAX_VALUE
    for (i in 0..samples) {
        val t = i.toFloat() / samples.toFloat()
        val pt = evalQuadBezier(p0, p1, p2, t)
        val d = hypot(pt.x - touch.x, pt.y - touch.y)
        if (d < bestDist) {
            bestDist = d
            bestT = t
            bestPt = pt
        }
    }
    return BezierProjection(bestT, bestPt, bestDist)
}

/**
 * Layout #4: Curved Poster — full-bleed top artwork clipped to a sweeping concave curve,
 * cached AndroidX Palette 4-orb mesh gradient backdrop, curved rim seekbar (4.2dp rest /
 * 7.0dp expanded / 30dp curve projection touch) with read-only spectrum rim visualizer,
 * expressive kinetic lyrics + 6-button frosted rail, metadata, and full bottom footer deck.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    onOpenLayoutPicker: () -> Unit = {},
    onCycleRepeat: () -> Unit = {},
    onSwapLyrics: (() -> Unit)? = null,
    lyricsStyle: LyricsStyle = LyricsStyle.MOTION
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var uiForeground by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            uiForeground = event == Lifecycle.Event.ON_RESUME || event == Lifecycle.Event.ON_START
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val audioSessionId by AudioEngineBridge.audioSessionId.collectAsState()
    val spectrumTap = remember { PosterSpectrumTap(binCount = 24) }
    var spectrumBars by remember { mutableStateOf(FloatArray(24)) }
    val isBitPerfectActive = LocalPlayerBitPerfectActive.current
    val badgeInfo = LocalPlayerQualityBadgeInfo.current

    LaunchedEffect(playbackState.isPlaying, uiForeground, audioSessionId, isBitPerfectActive) {
        spectrumTap.active = playbackState.isPlaying && !isBitPerfectActive
        spectrumTap.uiForeground = uiForeground
        if (spectrumTap.observing) {
            spectrumTap.attachIfObserving(audioSessionId)
            while (isActive && spectrumTap.observing) {
                spectrumBars = spectrumTap.read()
                delay(42L)
            }
        } else {
            spectrumTap.release()
            spectrumBars = FloatArray(24)
        }
    }
    DisposableEffect(Unit) {
        onDispose { spectrumTap.release() }
    }

    var localSwapSecondary by remember(track.uriString) { mutableStateOf(false) }
    val effectiveSwap = showTranslatedLyrics || localSwapSecondary
    val hasSecondaryLyrics = remember(translatedLyricsLines) {
        translatedLyricsLines.values.any { it.isNotBlank() }
    }

    val (resolvedPrimary, resolvedSecondary) = remember(parsedSynced, translatedLyricsLines, effectiveSwap) {
        resolveLyricsLines(parsedSynced, translatedLyricsLines, effectiveSwap && hasSecondaryLyrics)
    }
    val preparedEntries = remember(resolvedPrimary, resolvedSecondary) {
        posterPrepareLines(resolvedPrimary, resolvedSecondary)
    }
    val plainLines = remember(lyrics?.plainLyrics) {
        lyrics?.plainLyrics.orEmpty()
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
    val showOpeningInterlude = remember(preparedEntries, positionMs) {
        val first = preparedEntries.firstOrNull() ?: return@remember false
        first.startMs >= POSTER_INTERLUDE_THRESHOLD_MS && positionMs < (first.startMs - POSTER_ENTER_LEAD_MS)
    }
    val activeEntries = remember(preparedEntries, positionMs) {
        posterOverlapsOf(preparedEntries, positionMs)
    }
    val currentEntry = activeEntries.lastOrNull()
    // During a long instrumental gap there is no current entry. Show the
    // upcoming line itself, dimmed (not yet white), so the eye already
    // rests on what will be sung next; it turns white when its time
    // comes. No interlude dots.
    val upcomingEntry = remember(preparedEntries, positionMs) {
        preparedEntries.firstOrNull { it.startMs > positionMs + POSTER_ENTER_LEAD_MS }
    }
    val inLyricGap = preparedEntries.isNotEmpty() && currentEntry == null && !showOpeningInterlude
    val nextEntryText = remember(preparedEntries, currentEntry, upcomingEntry, plainLines) {
        when {
            currentEntry != null -> {
                val idx = preparedEntries.indexOf(currentEntry)
                preparedEntries.getOrNull(idx + 1)?.text.orEmpty()
            }
            preparedEntries.isNotEmpty() -> upcomingEntry?.text.orEmpty()
            plainLines.size > 1 -> plainLines[1]
            else -> ""
        }
    }
    val meshPalette = rememberPosterMeshPalette(track)
    val styleSpec = remember(lyricsStyle) { lyricsStyle.spec(isStrip = false) }
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    // Slightly lowered sweeping concave curve from left (lower) to right (higher)
    val waveY0Frac = 0.405f
    val waveY1Frac = 0.372f
    val waveY2Frac = 0.285f
    val artContainerFrac = 0.435f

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

    var isScrubbingRim by remember { mutableStateOf(false) }
    val rimThicknessDp by animateDpAsState(
        targetValue = if (isScrubbingRim) {
            (POSTER_RIM_REST_DP + POSTER_RIM_EXPAND_DP).dp
        } else {
            POSTER_RIM_REST_DP.dp
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "poster_rim_thickness"
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(meshPalette.baseColor)
    ) {
        val density = LocalDensity.current
        val fullWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val fullHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val rimGapPx = with(density) { 4.dp.toPx() }
        val touchTolerancePx = with(density) { POSTER_RIM_TOUCH_TOLERANCE_DP.dp.toPx() }
        val visualizerOffsetPx = with(density) { POSTER_RIM_VISUALIZER_OFFSET_DP.dp.toPx() }

        // 4 wide radial mesh gradient orbs (radius = 0.95 * screenWidth, alpha 210 -> 0) + vertical dark scrim
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.width * 0.95f
            val anchors = listOf(
                Offset(size.width * 0.20f, size.height * 0.16f),
                Offset(size.width * 0.84f, size.height * 0.22f),
                Offset(size.width * 0.76f, size.height * 0.66f),
                Offset(size.width * 0.18f, size.height * 0.78f)
            )
            anchors.forEachIndexed { idx, center ->
                val orbColor = meshPalette.orbColors[idx]
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            orbColor.copy(alpha = 210f / 255f),
                            orbColor.copy(alpha = 0f)
                        ),
                        center = center,
                        radius = radius
                    ),
                    radius = radius,
                    center = center
                )
            }
            // Dark vertical scrim for crisp contrast: #8C000000 (0%), #59000000 (42%), #CC000000 (100%)
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0x8C000000),
                        0.42f to Color(0x59000000),
                        1.0f to Color(0xCC000000)
                    )
                )
            )
        }

        // Upper full-bleed edge-to-edge album artwork clipped with concave sweeping curve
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
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0x8C000000), Color.Transparent)
                        )
                    )
            )
        }

        // Top drag handle pill respecting status bar inset
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
        ) {
            PlayerDragHandle(palette = palette, onClose = onClose)
        }

        // Curved Rim Seekbar + Read-Only Spectrum Rim Visualizer
        val p0Full = Offset(0f, fullHeightPx * waveY0Frac + rimGapPx)
        val p1Full = Offset(fullWidthPx * 0.52f, fullHeightPx * waveY1Frac + rimGapPx)
        val p2Full = Offset(fullWidthPx, fullHeightPx * waveY2Frac + rimGapPx)

        val bandTopPx = (minOf(p0Full.y, p1Full.y, p2Full.y) - with(density) { 36.dp.toPx() }).coerceAtLeast(0f)
        val bandBottomPx = maxOf(p0Full.y, p1Full.y, p2Full.y) + with(density) { 46.dp.toPx() }
        val bandTopDp = with(density) { bandTopPx.toDp() }
        val bandHeightDp = with(density) { (bandBottomPx - bandTopPx).coerceAtLeast(1f).toDp() }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = bandTopDp)
                .height(bandHeightDp)
                .pointerInput(durationMs, p0Full, p1Full, p2Full, bandTopPx) {
                    val p0 = Offset(p0Full.x, p0Full.y - bandTopPx)
                    val p1 = Offset(p1Full.x, p1Full.y - bandTopPx)
                    val p2 = Offset(p2Full.x, p2Full.y - bandTopPx)
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startProj = projectOntoQuadBezier(p0, p1, p2, down.position)
                        if (startProj.distancePx > touchTolerancePx) return@awaitEachGesture
                        down.consume()
                        isScrubbingRim = true
                        onSeekDrag(startProj.t.coerceIn(0f, 1f))
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                change.consume()
                                val proj = projectOntoQuadBezier(p0, p1, p2, change.position)
                                onSeekDrag(proj.t.coerceIn(0f, 1f))
                            }
                        } finally {
                            isScrubbingRim = false
                            onSeekFinish()
                        }
                    }
                }
                .testTag("now_playing_seekbar")
        ) {
            val p0 = Offset(0f, p0Full.y - bandTopPx)
            val p1 = Offset(size.width * 0.52f, p1Full.y - bandTopPx)
            val p2 = Offset(size.width, p2Full.y - bandTopPx)

            // Read-only rim visualizer offset 6.5dp below seekbar curve
            if (playbackState.isPlaying && uiForeground) {
                val barCount = spectrumBars.size
                val maxBarPx = 14.dp.toPx()
                for (i in 0 until barCount) {
                    val frac = (i + 0.5f) / barCount.toFloat()
                    val energy = spectrumBars[i].coerceIn(0f, 1f)
                    if (energy <= 0.02f) continue
                    val pt = evalQuadBezier(p0, p1, p2, frac)
                    val tangentRad = quadBezierTangentDeg(p0, p1, p2, frac) * (PI.toFloat() / 180f)
                    val nx = -sin(tangentRad)
                    val ny = kotlin.math.cos(tangentRad)
                    val barStart = Offset(pt.x + nx * visualizerOffsetPx, pt.y + ny * visualizerOffsetPx)
                    val barLen = (energy * maxBarPx).coerceAtLeast(2.dp.toPx())
                    val barEnd = Offset(barStart.x + nx * barLen, barStart.y + ny * barLen)
                    drawLine(
                        color = Color.White.copy(alpha = (0.28f + energy * 0.42f).coerceIn(0f, 0.72f)),
                        start = barStart,
                        end = barEnd,
                        strokeWidth = 2.4.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            // Unplayed curved track (translucent white)
            val fullPath = Path().apply {
                moveTo(p0.x, p0.y)
                quadraticTo(p1.x, p1.y, p2.x, p2.y)
            }
            val strokePx = rimThicknessDp.toPx()
            drawPath(
                path = fullPath,
                color = Color.White.copy(alpha = 0.28f),
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            // Played curved track (bright white)
            val t = seekSliderValue.coerceIn(0f, 1f)
            val q0 = Offset(p0.x + (p1.x - p0.x) * t, p0.y + (p1.y - p0.y) * t)
            val q1 = Offset(p1.x + (p2.x - p1.x) * t, p1.y + (p2.y - p1.y) * t)
            val bt = Offset(q0.x + (q1.x - q0.x) * t, q0.y + (q1.y - q0.y) * t)
            val activePath = Path().apply {
                moveTo(p0.x, p0.y)
                quadraticTo(q0.x, q0.y, bt.x, bt.y)
            }
            drawPath(
                path = activePath,
                color = Color.White,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }

        // Tangent-aligned elapsed (left) and remaining (right) labels directly under the curved rim
        val elapsedLabel = remember(positionMs) { formatDurationClock(positionMs) }
        val remainingMs = (durationMs - positionMs).coerceAtLeast(0L)
        val remainingLabel = remember(remainingMs) { "-${formatDurationClock(remainingMs)}" }
        val leftPt = evalQuadBezier(p0Full, p1Full, p2Full, 0.06f)
        val rightPt = evalQuadBezier(p0Full, p1Full, p2Full, 0.94f)
        val leftAngleDeg = quadBezierTangentDeg(p0Full, p1Full, p2Full, 0.06f)
        val rightAngleDeg = quadBezierTangentDeg(p0Full, p1Full, p2Full, 0.94f)
        val labelDropPx = with(density) { 11.dp.toPx() }

        Text(
            text = elapsedLabel,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace
            ),
            color = Color.White.copy(alpha = 0.88f),
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset {
                    IntOffset(
                        x = leftPt.x.roundToInt(),
                        y = (leftPt.y + labelDropPx).roundToInt()
                    )
                }
                .graphicsLayer { rotationZ = leftAngleDeg }
        )

        Text(
            text = remainingLabel,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace
            ),
            color = Color.White.copy(alpha = 0.82f),
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset {
                    IntOffset(
                        x = (rightPt.x - with(density) { 38.dp.toPx() }).roundToInt(),
                        y = (rightPt.y + labelDropPx).roundToInt()
                    )
                }
                .graphicsLayer { rotationZ = rightAngleDeg }
        )

        // Lower section: Asymmetric 2-column center + metadata & full footer deck
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = maxHeight * 0.445f)
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left column: Expressive kinetic lyrics + metadata below
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(top = 4.dp, bottom = 8.dp, end = 10.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onOpenLyrics),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        val lyricBoxWidthDp = maxWidth.value
                        val lyricBoxHeightDp = maxHeight.value
                        val textMeasurer = rememberTextMeasurer()
                        val displayText = when {
                            showOpeningInterlude || inLyricGap ->
                                upcomingEntry?.text?.takeIf { it.isNotBlank() } ?: fallbackLyricHint
                            currentEntry != null -> currentEntry.text
                            preparedEntries.isEmpty() && plainLines.isNotEmpty() -> plainLines.first()
                            else -> fallbackLyricHint
                        }
                        val subText = currentEntry?.subText?.takeIf { it.isNotBlank() }
                        val maxSp = remember(lyricBoxWidthDp, lyricBoxHeightDp) {
                            posterMaxBaseSp(
                                widthDp = lyricBoxWidthDp,
                                heightDp = lyricBoxHeightDp * 0.62f,
                                landscape = lyricBoxWidthDp > lyricBoxHeightDp * 1.4f
                            )
                        }
                        val stackScale = remember(activeEntries.size) {
                            posterStackFitScale(activeEntries.size)
                        }
                        val fittedSp = remember(displayText, lyricBoxWidthDp, maxSp, stackScale) {
                            val words = displayText.split(Regex("\\s+")).filter { it.isNotBlank() }
                            val availPx = with(density) { (lyricBoxWidthDp - 8f).coerceAtLeast(60f).dp.toPx() }
                            binarySearchMaxFit(minValue = 16f, maxValue = minOf(maxSp, 48f) * stackScale, iterations = 8) { candidateSp ->
                                val res = textMeasurer.measure(
                                    text = displayText,
                                    style = androidx.compose.ui.text.TextStyle(
                                        fontSize = candidateSp.sp,
                                        lineHeight = (candidateSp * 1.15f).sp,
                                        fontWeight = FontWeight.ExtraBold
                                    ),
                                    maxLines = if (words.size <= 3) 2 else 3
                                )
                                res.size.width <= availPx && !res.hasVisualOverflow
                            }.coerceIn(16f, 48f)
                        }

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.Center
                        ) {
                            val words = remember(displayText) {
                                displayText.split(Regex("\\s+")).filter { it.isNotBlank() }
                            }
                            val wordScales = remember(words) { posterWordScales(words) }
                            val wordGlow = if (styleSpec.continuousGlowAlpha > 0f && !showOpeningInterlude && !inLyricGap) {
                                Shadow(
                                    color = Color.White.copy(alpha = styleSpec.continuousGlowAlpha),
                                    offset = Offset.Zero,
                                    blurRadius = 18f
                                )
                            } else null

                            if (activeEntries.size > 1) {
                                activeEntries.forEach { entry ->
                                    val align = posterSideOf(entry, duet = true, rtl = isRtl)
                                    Text(
                                        text = entry.text,
                                        style = MaterialTheme.typography.headlineMedium.copy(
                                            fontSize = (fittedSp * 0.85f).sp,
                                            lineHeight = (fittedSp * 1.05f).sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            shadow = wordGlow
                                        ),
                                        color = if (entry === currentEntry) Color.White else Color.White.copy(alpha = 0.62f),
                                        textAlign = if (align == LyricAlignment.End) TextAlign.End else TextAlign.Start,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                }
                            } else if (words.size > 1 && !showOpeningInterlude && !inLyricGap && words.size <= 10) {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    words.forEachIndexed { idx, word ->
                                        val emphasized = (fittedSp * wordScales[idx].coerceAtMost(1.32f)).coerceIn(15f, 52f)
                                        Text(
                                            text = word,
                                            style = MaterialTheme.typography.headlineMedium.copy(
                                                fontSize = emphasized.sp,
                                                lineHeight = (emphasized * 1.08f).sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                shadow = wordGlow
                                            ),
                                            color = Color.White,
                                            modifier = Modifier.graphicsLayer {
                                                if (styleSpec.rise && playbackState.isPlaying) {
                                                    translationY = -with(density) { (styleSpec.riseDp * 0.35f).dp.toPx() }
                                                }
                                            }
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = displayText,
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontSize = fittedSp.sp,
                                        lineHeight = (fittedSp * 1.14f).sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        shadow = wordGlow
                                    ),
                                    color = if (showOpeningInterlude || inLyricGap) Color.White.copy(alpha = 0.42f) else Color.White,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (!subText.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = subText,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 13.5.sp,
                                        lineHeight = 18.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = Color.White.copy(alpha = 0.60f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (nextEntryText.isNotBlank() && !showOpeningInterlude && !inLyricGap) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = nextEntryText,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = (fittedSp * 0.62f).coerceIn(14f, 22f).sp,
                                        lineHeight = (fittedSp * 0.78f).coerceIn(18f, 27f).sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = Color.White.copy(alpha = 0.42f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Metadata block left-aligned directly below lyrics
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = track.displayTitle(),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = 22.sp,
                                fontWeight = FontWeight.ExtraBold
                            ),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track.displayArtist(),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = contextSubtitle,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                            color = Color.White.copy(alpha = 0.56f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Right column (54dp wide): 6 uniform circular frosted translucent buttons
                Column(
                    modifier = Modifier
                        .width(54.dp)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceEvenly,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 1. Loop / repeat mode. Lyrics already has its own
                    // button in the bottom deck, so the rail top is the
                    // repeat toggle instead of a second lyrics button.
                    PosterRailGlassButton(
                        icon = if (playbackState.repeatMode == PlaybackRepeatMode.ONE) {
                            EnbeesIcons.RepeatOne
                        } else {
                            EnbeesIcons.Repeat
                        },
                        contentDescription = "Repeat mode",
                        tint = if (playbackState.repeatMode != PlaybackRepeatMode.OFF) {
                            Color(0xFFFFD54F)
                        } else {
                            Color.White.copy(alpha = 0.90f)
                        },
                        onClick = onCycleRepeat,
                        modifier = Modifier.testTag("poster_repeat_button")
                    )
                    // 2. Overflow menu (...)
                    PosterRailGlassButton(
                        icon = EnbeesIcons.MoreDots,
                        contentDescription = "More options",
                        tint = Color.White.copy(alpha = 0.90f),
                        onClick = onOpenOutputOptions,
                        modifier = Modifier.testTag("poster_more_options_button")
                    )
                    // 3. Favorite (heart)
                    PosterRailGlassButton(
                        icon = if (track.isFavorite) EnbeesIcons.HeartFilled else EnbeesIcons.HeartOutline,
                        contentDescription = "Favorite",
                        tint = if (track.isFavorite) Color(0xFFFF6B8A) else Color.White.copy(alpha = 0.90f),
                        onClick = onToggleFavorite,
                        modifier = Modifier.testTag("now_playing_favorite_button")
                    )
                    // 4. Previous
                    PosterRailGlassButton(
                        icon = EnbeesIcons.SkipPrevious,
                        contentDescription = "Previous track",
                        tint = Color.White.copy(alpha = 0.92f),
                        onClick = onSkipPrevious
                    )
                    // 5. Play / Pause
                    PosterRailGlassButton(
                        icon = if (playbackState.isPlaying) EnbeesIcons.Pause else EnbeesIcons.Play,
                        contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                        tint = Color.White,
                        isBuffering = playbackState.isBuffering,
                        emphasized = true,
                        onClick = onTogglePlayPause,
                        modifier = Modifier.testTag("now_playing_play_pause")
                    )
                    // 6. Next
                    PosterRailGlassButton(
                        icon = EnbeesIcons.SkipNext,
                        contentDescription = "Next track",
                        tint = Color.White.copy(alpha = 0.92f),
                        onClick = onSkipNext
                    )
                }
            }

            // Footer deck: technical spec + volume slider + quality/output label + 3 nav icons + device label
            val routeIcon = outputCategoryIcon(audioOutputState.category)
            val qualityText = remember(badgeInfo, isBitPerfectActive) {
                when {
                    isBitPerfectActive -> "Bit-Perfect"
                    badgeInfo?.tier == com.example.ui.components.AudioQualityTier.HI_RES -> "Hi-Res Lossless"
                    badgeInfo?.tier == com.example.ui.components.AudioQualityTier.LOSSLESS -> "Lossless"
                    else -> "High quality"
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(top = 4.dp, bottom = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
                ) {
                    Text(
                        text = audioSpecLine,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        ),
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onOpenPipeline)
                            .testTag("audio_pipeline_spec_badge")
                            .padding(horizontal = 10.dp, vertical = 2.dp)
                    )
                    if (badgeInfo != null) {
                        com.example.ui.components.AudioQualityBadge(
                            tier = badgeInfo.tier,
                            isBitPerfectActive = isBitPerfectActive,
                            formatLabel = badgeInfo.formatLabel,
                            onClick = onOpenPipeline
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = EnbeesIcons.VolumeLow,
                        contentDescription = "Volume down",
                        tint = Color.White.copy(alpha = 0.75f),
                        modifier = Modifier.size(18.dp)
                    )
                    Slider(
                        value = audioOutputState.volumeFraction.coerceIn(0f, 1f),
                        onValueChange = onVolumeChange,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.Transparent,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                        ),
                        thumb = { Box(modifier = Modifier.size(10.dp)) },
                        track = { sliderState ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.22f)),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(sliderState.value.coerceIn(0f, 1f))
                                        .height(5.dp)
                                        .clip(CircleShape)
                                        .background(Color.White)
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
                        tint = Color.White.copy(alpha = 0.75f),
                        modifier = Modifier.size(18.dp)
                    )
                }

                // Centered quality / output path indicator row
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onOpenPipeline)
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Headphones,
                        contentDescription = qualityText,
                        tint = if (isBitPerfectActive) Color(0xFFFFD54F) else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = qualityText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = if (isBitPerfectActive) Color(0xFFFFD54F) else Color.White.copy(alpha = 0.85f),
                        maxLines = 1
                    )
                }

                // 3 evenly spaced bottom navigation icons: Lyrics (left), Cast/Output (center), Queue (right)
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
                            tint = Color.White.copy(alpha = 0.88f),
                            modifier = Modifier.size(23.dp)
                        )
                    }

                    IconButton(
                        onClick = onOpenPipeline,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("now_playing_output_button")
                    ) {
                        Icon(
                            imageVector = routeIcon,
                            contentDescription = "Audio pipeline",
                            tint = Color.White,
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
                            tint = Color.White.copy(alpha = 0.88f),
                            modifier = Modifier.size(23.dp)
                        )
                    }
                }

                Text(
                    text = audioOutputState.deviceLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = Color.White.copy(alpha = 0.56f),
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
    modifier: Modifier = Modifier,
    isBuffering: Boolean = false,
    emphasized: Boolean = false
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
                .background(Color.White.copy(alpha = if (emphasized) 0.22f else 0.12f))
                .border(
                    width = 0.8.dp,
                    color = Color.White.copy(alpha = if (emphasized) 0.30f else 0.16f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (isBuffering) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = tint
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = tint,
                    modifier = Modifier.size(20.dp)
                )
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
        // Hold back unrevised thumbnails so the player never flashes the
        // wrong artwork before the official cover lands.
        val displayArtUrl = rememberPlayerArtworkUrl(track)
        var useFallback by remember(displayArtUrl) { mutableStateOf(false) }
        Box(modifier = modifier.background(Color(0xFF050506)), contentAlignment = Alignment.Center) {
            if (useFallback || displayArtUrl == null) {
                Image(
                    painter = painterResource(id = R.drawable.enbees_logo),
                    contentDescription = track.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp)
                )
            }
            if (displayArtUrl != null) AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(displayArtUrl)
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

/**
 * Layout #9: Enbees Woofer — an oversized speaker cone cropped by the
 * top-left of the screen, album art as the dust cap, glass rail on the
 * right (loop on top), title block bottom-left, shared bottom deck.
 * Original Canvas drawing in the Enbees brown/gold identity.
 */
@Composable
fun SpeakerConePlayerLayout(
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
    onCycleRepeat: () -> Unit,
    onSeekDrag: (Float) -> Unit,
    onSeekFinish: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onOpenOutputOptions: () -> Unit,
    onOpenQueue: () -> Unit
) {
    // Beat-following cone excursion: sharp attack on the beat, smooth
    // decay between, plus expanding wave rings across the cone — the
    // driver visibly pumps air instead of breathing on a fixed loop.
    val beatTime = rememberBeatTime(playbackState.isPlaying, playbackState.isBuffering)
    val beatPhase = (beatTime * 2.1f) % 1f
    val pulse = 1f + 0.028f * kotlin.math.exp(-beatPhase * 3.4f) *
        if (playbackState.isPlaying && !playbackState.isBuffering) 1f else 0f

    Column(
        modifier = Modifier
            .fillMaxSize()

    ) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val diameter = maxWidth * 1.28f
                val centerX = maxWidth * 0.34f
                val centerY = maxHeight * 0.44f
                Box(
                    modifier = Modifier
                        .size(diameter)
                        .offset(x = centerX - diameter / 2, y = centerY - diameter / 2)
                        .graphicsLayer { scaleX = pulse; scaleY = pulse }
                        .clickable(onClick = onTogglePlayPause),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val c = center
                        val r = size.minDimension / 2f
                        // Mounting rim
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(Color(0xFF4A423C), Color(0xFF241D19), Color(0xFF14100D)),
                                center = c, radius = r
                            ),
                            radius = r, center = c
                        )
                        drawCircle(
                            color = palette.accentGlow.copy(alpha = 0.65f),
                            radius = r - 2f, center = c, style = Stroke(3f)
                        )
                        // Rubber surround (torus shading)
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(
                                    Color(0xFF0D0B0A), Color(0xFF3A332E),
                                    Color(0xFF171310), Color(0xFF090807)
                                ),
                                center = c, radius = r * 0.94f
                            ),
                            radius = r * 0.94f, center = c
                        )
                        // Cone sloping inward toward the dust cap
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(
                                    Color(0xFF100D0B), Color(0xFF2C2521),
                                    Color(0xFF463B33), Color(0xFF1B1512)
                                ),
                                center = c, radius = r * 0.80f
                            ),
                            radius = r * 0.80f, center = c
                        )
                        // Cone ribs
                        for (i in 1..7) {
                            drawCircle(
                                color = Color.White.copy(alpha = 0.05f),
                                radius = r * (0.30f + i * 0.068f),
                                center = c, style = Stroke(2f)
                            )
                            drawCircle(
                                color = Color.Black.copy(alpha = 0.35f),
                                radius = r * (0.30f + i * 0.068f) + 2.4f,
                                center = c, style = Stroke(1.6f)
                            )
                        }
                        // Directional sheen so the cone reads three-dimensional
                        drawArc(
                            brush = Brush.sweepGradient(
                                0f to Color.Transparent,
                                0.12f to Color.White.copy(alpha = 0.10f),
                                0.26f to Color.Transparent,
                                0.60f to Color.Transparent,
                                0.72f to palette.accentGlow.copy(alpha = 0.10f),
                                0.86f to Color.Transparent,
                                1f to Color.Transparent,
                                center = c
                            ),
                            startAngle = 0f, sweepAngle = 360f, useCenter = true
                        )
                        // Expanding beat waves rolling out across the cone
                        if (playbackState.isPlaying && !playbackState.isBuffering) {
                            for (i in 0 until 3) {
                                val waveFrac = (beatTime * 0.85f + i / 3f) % 1f
                                drawCircle(
                                    color = palette.accentGlow.copy(
                                        alpha = (1f - waveFrac) * 0.20f
                                    ),
                                    radius = r * (0.34f + waveFrac * 0.52f),
                                    center = c,
                                    style = Stroke(width = 3.2f * (1f - waveFrac) + 0.8f)
                                )
                            }
                        }
                        // Dust-cap seat ring (artwork sits inside)
                        drawCircle(Color(0xFF0B0908), radius = r * 0.315f, center = c)
                        drawCircle(
                            color = palette.accentGlow.copy(alpha = 0.8f),
                            radius = r * 0.315f, center = c, style = Stroke(3f)
                        )
                        // Rim screws
                        for (i in 0 until 6) {
                            val a = Math.toRadians(30.0 + i * 60.0)
                            val pt = Offset(
                                c.x + kotlin.math.cos(a).toFloat() * r * 0.965f,
                                c.y + kotlin.math.sin(a).toFloat() * r * 0.965f
                            )
                            drawCircle(Color(0xFFC9BBA6), radius = r * 0.022f, center = pt)
                            drawLine(
                                Color(0xFF3A2E20),
                                Offset(pt.x - r * 0.014f, pt.y),
                                Offset(pt.x + r * 0.014f, pt.y),
                                strokeWidth = 2.4f
                            )
                        }
                    }
                    HighResTrackArtwork(
                        track = track,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize(0.30f)
                            .clip(CircleShape)
                    )
                }
            }

            // Drag handle / close
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .clickable(onClick = onClose)
                    .testTag("now_playing_close")
                    .padding(top = 10.dp, bottom = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(palette.onSurface.copy(alpha = 0.30f))
                )
            }

            // Right glass rail: loop on top, then options, favorite,
            // previous, play/pause, next.
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PosterRailGlassButton(
                    icon = if (playbackState.repeatMode == PlaybackRepeatMode.ONE) {
                        EnbeesIcons.RepeatOne
                    } else {
                        EnbeesIcons.Repeat
                    },
                    contentDescription = "Repeat mode",
                    tint = if (playbackState.repeatMode != PlaybackRepeatMode.OFF) {
                        palette.accentSoft
                    } else {
                        palette.onSurface.copy(alpha = 0.92f)
                    },
                    onClick = onCycleRepeat,
                    modifier = Modifier.testTag("speaker_repeat_button")
                )
                PosterRailGlassButton(
                    icon = EnbeesIcons.MoreDots,
                    contentDescription = "More options",
                    tint = palette.onSurface.copy(alpha = 0.92f),
                    onClick = onOpenOutputOptions
                )
                PosterRailGlassButton(
                    icon = if (track.isFavorite) EnbeesIcons.HeartFilled else EnbeesIcons.HeartOutline,
                    contentDescription = "Favorite",
                    tint = if (track.isFavorite) Color(0xFFFF6B8A) else palette.onSurface.copy(alpha = 0.92f),
                    onClick = onToggleFavorite,
                    modifier = Modifier.testTag("now_playing_favorite_button")
                )
                PosterRailGlassButton(
                    icon = EnbeesIcons.SkipPrevious,
                    contentDescription = "Previous track",
                    tint = palette.onSurface.copy(alpha = 0.95f),
                    onClick = onSkipPrevious
                )
                PosterRailGlassButton(
                    icon = if (playbackState.isPlaying) EnbeesIcons.Pause else EnbeesIcons.Play,
                    contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                    tint = palette.accentSoft,
                    isBuffering = playbackState.isBuffering,
                    emphasized = true,
                    onClick = onTogglePlayPause,
                    modifier = Modifier.testTag("now_playing_play_pause")
                )
                PosterRailGlassButton(
                    icon = EnbeesIcons.SkipNext,
                    contentDescription = "Next track",
                    tint = palette.onSurface.copy(alpha = 0.95f),
                    onClick = onSkipNext
                )
            }

            // Title block bottom-left, clear of the rail
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 96.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = track.displayTitle(),
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold
                    ),
                    color = palette.accentSoft,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.displayArtist(),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                    color = palette.onSurfaceMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = contextSubtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                    color = palette.onSurfaceMuted.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                SingleLineKaraokePreview(
                    parsedSynced = parsedSynced,
                    positionMs = positionMs,
                    palette = palette,
                    fallbackHint = fallbackLyricHint,
                    onClick = onOpenLyrics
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

/** Seconds clock that only advances while playing; drives beat motion. */
@Composable
private fun rememberBeatTime(isPlaying: Boolean, isBuffering: Boolean): Float {
    var timeSec by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying, isBuffering) {
        if (!isPlaying || isBuffering) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { frameNanos ->
                if (lastNanos == 0L) {
                    lastNanos = frameNanos
                } else {
                    val delta = ((frameNanos - lastNanos) / 1_000_000_000f)
                        .coerceIn(0f, 0.05f)
                    timeSec += delta
                    lastNanos = frameNanos
                }
            }
        }
    }
    return timeSec
}

/**
 * Layout: Reel-to-Reel Studio — open metal reels with differential
 * rotation (fuller pack slower), brown tape path over the head block,
 * artwork label under the tape path, shared bottom deck.
 */
@Composable
fun ReelToReelPlayerLayout(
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
    val progress = seekSliderValue.coerceIn(0f, 1f)
    val leftPackNorm = 0.42f + 0.58f * sqrt(1f - progress)
    val rightPackNorm = 0.42f + 0.58f * sqrt(progress)
    var leftAngle by remember { mutableFloatStateOf(0f) }
    var rightAngle by remember { mutableFloatStateOf(40f) }
    val leftR by rememberUpdatedStateCompat(leftPackNorm)
    val rightR by rememberUpdatedStateCompat(rightPackNorm)
    LaunchedEffect(playbackState.isPlaying, playbackState.isBuffering) {
        if (!playbackState.isPlaying || playbackState.isBuffering) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { frameNanos ->
                if (lastNanos == 0L) {
                    lastNanos = frameNanos
                } else {
                    val delta = ((frameNanos - lastNanos) / 1_000_000_000f)
                        .coerceIn(0f, 0.05f)
                    leftAngle = (leftAngle - delta * 26f / leftR) % 360f
                    rightAngle = (rightAngle - delta * 26f / rightR) % 360f
                    lastNanos = frameNanos
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()

    ) {
        PlayerDragHandle(palette = palette, onClose = onClose)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color(0xFF1D140E),
                border = BorderStroke(1.5.dp, palette.accentGlow.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 440.dp)
                    .shadow(20.dp, RoundedCornerShape(24.dp))
                    .clickable(onClick = onTogglePlayPause)
            ) {
                Column(
                    modifier = Modifier
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF3A2818), Color(0xFF241A12), Color(0xFF17100B))
                            )
                        )
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "ENBEES REEL-TO-REEL",
                            fontSize = 10.sp, fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace, letterSpacing = 2.sp,
                            color = palette.accentSoft
                        )
                        Text(
                            "15 IPS • STEREO",
                            fontSize = 9.sp, fontFamily = FontFamily.Monospace,
                            color = palette.onSurfaceMuted
                        )
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.62f)
                    ) {
                        val reelR = minOf(size.width * 0.235f, size.height * 0.44f)
                        val leftC = Offset(size.width * 0.265f, size.height * 0.46f)
                        val rightC = Offset(size.width * 0.735f, size.height * 0.46f)
                        val leftPackR = reelR * leftPackNorm
                        val rightPackR = reelR * rightPackNorm
                        val guideL = Offset(size.width * 0.36f, size.height * 0.93f)
                        val guideR = Offset(size.width * 0.64f, size.height * 0.93f)

                        // Tape path: left pack -> guide -> head -> guide -> right pack
                        val tape = Path().apply {
                            moveTo(leftC.x - leftPackR * 0.55f, leftC.y + leftPackR * 0.84f)
                            lineTo(guideL.x, guideL.y)
                            lineTo(guideR.x, guideR.y)
                            lineTo(rightC.x + rightPackR * 0.55f, rightC.y + rightPackR * 0.84f)
                        }
                        drawPath(tape, Color(0xFF4F2B1D), style = Stroke(7f, cap = StrokeCap.Round))
                        drawPath(
                            tape, Color(0xFFC48A64).copy(alpha = 0.55f),
                            style = Stroke(2.2f, cap = StrokeCap.Round)
                        )

                        listOf(
                            Triple(leftC, leftPackR, leftAngle),
                            Triple(rightC, rightPackR, rightAngle)
                        ).forEach { (c, packR, angle) ->
                            // Brown tape pack with winding grooves
                            drawCircle(
                                brush = Brush.radialGradient(
                                    listOf(Color(0xFF5E3323), Color(0xFF3A1E14), Color(0xFF6B3C29)),
                                    center = c, radius = packR
                                ),
                                radius = packR, center = c
                            )
                            var gr = reelR * 0.30f
                            while (gr < packR - 2f) {
                                drawCircle(
                                    Color(0xFF28130B).copy(alpha = 0.4f),
                                    radius = gr, center = c, style = Stroke(1.2f)
                                )
                                gr += 5f
                            }
                            // Machined metal flange with three cutout windows
                            drawCircle(
                                color = Color(0xFFB8B2A8).copy(alpha = 0.16f),
                                radius = reelR, center = c
                            )
                            drawCircle(
                                brush = Brush.sweepGradient(
                                    listOf(
                                        Color(0xFF8A8580), Color(0xFFE5E0D8),
                                        Color(0xFF6B6660), Color(0xFFD6D0C6), Color(0xFF8A8580)
                                    ),
                                    center = c
                                ),
                                radius = reelR, center = c, style = Stroke(reelR * 0.075f)
                            )
                            rotateCanvas(angle, c) {
                                for (i in 0 until 3) {
                                    val a = Math.toRadians(i * 120.0)
                                    val wc = Offset(
                                        c.x + kotlin.math.cos(a).toFloat() * reelR * 0.63f,
                                        c.y + kotlin.math.sin(a).toFloat() * reelR * 0.63f
                                    )
                                    drawCircle(Color(0xFF120D0A).copy(alpha = 0.88f), reelR * 0.27f, wc)
                                    drawCircle(
                                        Color(0xFFD6D0C6).copy(alpha = 0.75f),
                                        reelR * 0.27f, wc, style = Stroke(2.4f)
                                    )
                                    // Spoke between windows
                                    drawLine(
                                        Color(0xFFCFC8BC).copy(alpha = 0.85f),
                                        Offset(
                                            c.x + kotlin.math.cos(a + 1.047).toFloat() * reelR * 0.30f,
                                            c.y + kotlin.math.sin(a + 1.047).toFloat() * reelR * 0.30f
                                        ),
                                        Offset(
                                            c.x + kotlin.math.cos(a + 1.047).toFloat() * reelR * 0.94f,
                                            c.y + kotlin.math.sin(a + 1.047).toFloat() * reelR * 0.94f
                                        ),
                                        strokeWidth = reelR * 0.10f, cap = StrokeCap.Round
                                    )
                                }
                            }
                            // Hub + clamp
                            drawCircle(
                                brush = Brush.radialGradient(
                                    listOf(Color(0xFFE5E0D8), Color(0xFF8A8580), Color(0xFF4A453F)),
                                    center = c, radius = reelR * 0.24f
                                ),
                                radius = reelR * 0.24f, center = c
                            )
                            drawCircle(Color(0xFF1C1712), reelR * 0.085f, c)
                            drawCircle(
                                palette.accentGlow.copy(alpha = 0.9f),
                                reelR * 0.24f, c, style = Stroke(2f)
                            )
                        }

                        // Guide rollers + head block
                        listOf(guideL, guideR).forEach { pt ->
                            drawCircle(Color(0xFFD6D0C6), 9f, pt)
                            drawCircle(Color(0xFF3A342E), 4f, pt)
                        }
                        drawRoundRect(
                            brush = Brush.linearGradient(
                                listOf(Color(0xFFD6D0C6), Color(0xFF8A8580), Color(0xFFC9C4BC))
                            ),
                            topLeft = Offset(size.width * 0.455f, size.height * 0.845f),
                            size = androidx.compose.ui.geometry.Size(size.width * 0.09f, size.height * 0.11f),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(5f, 5f)
                        )
                        drawRoundRect(
                            color = Color(0xFF2A211A),
                            topLeft = Offset(size.width * 0.482f, size.height * 0.90f),
                            size = androidx.compose.ui.geometry.Size(size.width * 0.036f, size.height * 0.045f),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f, 3f)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HighResTrackArtwork(
                            track = track,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, palette.accentGlow.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                track.displayTitle(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold, color = palette.accentSoft,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                track.displayArtist(),
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.onSurfaceMuted,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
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
                                tint = if (track.isFavorite) Color(0xFFFF6B8A) else palette.onSurfaceMuted,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth().widthIn(max = 460.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SingleLineKaraokePreview(
                    parsedSynced = parsedSynced, positionMs = positionMs,
                    palette = palette, fallbackHint = fallbackLyricHint,
                    onClick = onOpenLyrics, modifier = Modifier.padding(horizontal = 8.dp)
                )
                ClassicTransportRow(
                    playbackState = playbackState, isOnlineTrack = isOnlineTrack,
                    palette = palette, onTopActionClick = onTopActionClick,
                    onSkipPrevious = onSkipPrevious, onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext, onOpenOutputOptions = onOpenOutputOptions
                )
            }
        }
        PlayerBottomDeck(
            audioSpecLine = audioSpecLine, positionMs = positionMs,
            durationMs = durationMs, seekSliderValue = seekSliderValue,
            volumeFraction = audioOutputState.volumeFraction,
            audioOutputState = audioOutputState, lyricsActive = false,
            palette = palette, onSeekDrag = onSeekDrag, onSeekFinish = onSeekFinish,
            onVolumeChange = onVolumeChange, onToggleLyrics = onOpenLyrics,
            onOpenPipeline = onOpenPipeline, onOpenOutputOptions = onOpenOutputOptions,
            onOpenQueue = onOpenQueue
        )
    }
}

@Composable
private fun rememberUpdatedStateCompat(value: Float): androidx.compose.runtime.State<Float> =
    androidx.compose.runtime.rememberUpdatedState(value)

private fun androidx.compose.ui.graphics.drawscope.DrawScope.rotateCanvas(
    degrees: Float,
    pivot: Offset,
    block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit
) {
    withTransform({ rotate(degrees, pivot) }, block)
}

/**
 * Layout: Gunungan Hidup — a full wayang kayon drawn in original line
 * art (tree of life, kala head, tiger and bull, guardian figures,
 * pendopo house) with the artwork set into the house doorway. While
 * playing, the whole gunungan sways right-left around its base pivot
 * like a dalang waving the kayon, tip swinging widest; the artwork is
 * part of the same rotating group, so it follows the sway exactly.
 * Pausing eases the amplitude back to upright.
 */
@Composable
fun GununganPlayerLayout(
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
    val swayClock = rememberBeatTime(playbackState.isPlaying, playbackState.isBuffering)
    val swayAmplitude by animateFloatAsState(
        targetValue = if (playbackState.isPlaying && !playbackState.isBuffering) 1f else 0f,
        animationSpec = tween(durationMillis = 750),
        label = "gunungan_sway_amplitude"
    )
    // Slow dalang wave (3.6s) plus a quicker tip flutter (1.8s).
    val swayDeg = swayAmplitude * (
        sin(swayClock * 1.745f) * 3.1f + sin(swayClock * 3.491f + 0.7f) * 0.55f
        )
    val glowPulse = swayAmplitude * (0.5f + 0.5f * sin(swayClock * 3.491f))
    Column(
        modifier = Modifier
            .fillMaxSize()

    ) {
        PlayerDragHandle(palette = palette, onClose = onClose)
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            // Faint kawung field, background only
            Canvas(modifier = Modifier.fillMaxSize()) {
                val step = size.width / 5.2f
                var row = 0
                var y = step * 0.4f
                while (y < size.height) {
                    var x = if (row % 2 == 0) step * 0.4f else step * 0.9f
                    while (x < size.width) {
                        drawCircle(
                            color = palette.accentGlow.copy(alpha = 0.055f),
                            radius = step * 0.52f, center = Offset(x, y),
                            style = Stroke(1.6f)
                        )
                        x += step
                    }
                    y += step * 0.86f
                    row++
                }
            }
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceEvenly
            ) {
                BoxWithConstraints(contentAlignment = Alignment.Center) {
                    val gunW = minOf(maxWidth * 0.88f, 322.dp)
                    val gunH = gunW * 1.30f
                    // Breathing halo behind the kayon
                    Box(
                        modifier = Modifier
                            .size(gunW + 34.dp, gunH + 34.dp)
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        palette.accentGlow.copy(alpha = 0.15f + 0.09f * glowPulse),
                                        Color.Transparent
                                    )
                                ),
                                CircleShape
                            )
                    )
                    // Ground shadow stays planted while the kayon waves
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .size(gunW * 0.60f, 16.dp)
                            .background(
                                Brush.radialGradient(
                                    listOf(Color.Black.copy(alpha = 0.42f), Color.Transparent)
                                ),
                                CircleShape
                            )
                    )
                    // The living gunungan: one rotating group, pivot at
                    // the base, so tip swings widest and the artwork in
                    // the house doorway follows right-left with it.
                    Box(
                        modifier = Modifier
                            .size(gunW, gunH)
                            .graphicsLayer {
                                rotationZ = swayDeg
                                transformOrigin =
                                    androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.97f)
                            }
                            .clickable(onClick = onTogglePlayPause)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height
                            fun pt(x: Float, y: Float) = Offset(w * x, h * y)
                            val cream = Color(0xFFF3E3C2)
                            val goldLine = palette.accentGlow
                            val thin = (w * 0.0055f).coerceAtLeast(1.4f)
                            val med = (w * 0.0085f).coerceAtLeast(2f)

                            fun silhouette(inset: Float): Path = Path().apply {
                                moveTo(w * 0.5f, h * (0.006f + inset))
                                cubicTo(
                                    w * (0.66f - inset * 0.4f), h * (0.10f + inset),
                                    w * (0.88f - inset), h * 0.28f,
                                    w * (0.93f - inset), h * 0.47f
                                )
                                cubicTo(
                                    w * (0.965f - inset), h * 0.62f,
                                    w * (0.94f - inset), h * 0.78f,
                                    w * (0.885f - inset), h * 0.90f
                                )
                                cubicTo(
                                    w * (0.85f - inset), h * 0.955f,
                                    w * (0.80f - inset * 0.5f), h * (0.985f - inset),
                                    w * 0.72f, h * (0.992f - inset)
                                )
                                lineTo(w * 0.28f, h * (0.992f - inset))
                                cubicTo(
                                    w * (0.20f + inset * 0.5f), h * (0.985f - inset),
                                    w * (0.15f + inset), h * 0.955f,
                                    w * (0.115f + inset), h * 0.90f
                                )
                                cubicTo(
                                    w * (0.06f + inset), h * 0.78f,
                                    w * (0.035f + inset), h * 0.62f,
                                    w * (0.07f + inset), h * 0.47f
                                )
                                cubicTo(
                                    w * (0.12f + inset), h * 0.28f,
                                    w * (0.34f + inset * 0.4f), h * (0.10f + inset),
                                    w * 0.5f, h * (0.006f + inset)
                                )
                                close()
                            }

                            // Soft cast shadow, then the leather body
                            withTransform({ translate(0f, h * 0.012f) }) {
                                drawPath(silhouette(0f), Color.Black.copy(alpha = 0.35f))
                            }
                            drawPath(
                                silhouette(0f),
                                brush = Brush.verticalGradient(
                                    listOf(
                                        Color(0xFF33200F), Color(0xFF1D1108),
                                        Color(0xFF2A180B), Color(0xFF170D06)
                                    )
                                )
                            )
                            drawPath(
                                silhouette(0f), goldLine.copy(alpha = 0.9f),
                                style = Stroke(med + 1f)
                            )
                            drawPath(
                                silhouette(0.022f), cream.copy(alpha = 0.45f),
                                style = Stroke(thin)
                            )

                            // Flame curls hugging the inner edge
                            for (side in listOf(-1f, 1f)) {
                                var i = 0
                                while (i < 7) {
                                    val fy = 0.20f + i * 0.105f
                                    val fx = 0.5f + side * (0.30f + 0.085f * sin(i * 1.15f))
                                    val curl = Path().apply {
                                        moveTo(w * fx, h * fy)
                                        quadraticBezierTo(
                                            w * (fx + side * 0.055f), h * (fy - 0.028f),
                                            w * (fx + side * 0.012f), h * (fy - 0.058f)
                                        )
                                        quadraticBezierTo(
                                            w * (fx - side * 0.02f), h * (fy - 0.03f),
                                            w * fx, h * fy
                                        )
                                    }
                                    drawPath(
                                        curl, goldLine.copy(alpha = 0.5f),
                                        style = Stroke(thin, cap = StrokeCap.Round)
                                    )
                                    i++
                                }
                            }

                            // Tree of life: trunk, symmetric branches, leaves
                            val trunk = Path().apply {
                                moveTo(w * 0.478f, h * 0.545f)
                                quadraticBezierTo(w * 0.49f, h * 0.36f, w * 0.5f, h * 0.16f)
                                quadraticBezierTo(w * 0.51f, h * 0.36f, w * 0.522f, h * 0.545f)
                                close()
                            }
                            drawPath(trunk, Color(0xFF4A2C15))
                            drawPath(trunk, cream.copy(alpha = 0.55f), style = Stroke(thin))
                            val branchRows = listOf(
                                Triple(0.20f, 0.30f, 0.135f),
                                Triple(0.28f, 0.40f, 0.205f),
                                Triple(0.365f, 0.465f, 0.29f),
                                Triple(0.45f, 0.50f, 0.375f)
                            )
                            for (side in listOf(-1f, 1f)) {
                                for ((by, reach, tipY) in branchRows) {
                                    val branch = Path().apply {
                                        moveTo(w * 0.5f, h * by)
                                        quadraticBezierTo(
                                            w * (0.5f + side * reach * 0.55f), h * (by - 0.045f),
                                            w * (0.5f + side * reach), h * tipY
                                        )
                                    }
                                    drawPath(
                                        branch, cream.copy(alpha = 0.75f),
                                        style = Stroke(med, cap = StrokeCap.Round)
                                    )
                                    // Leaf clusters along the branch
                                    var k = 0
                                    while (k < 4) {
                                        val f = 0.35f + k * 0.2f
                                        val lx = 0.5f + side * reach * f
                                        val ly = by + (tipY - by) * f - 0.03f * sin(f * 3.14f)
                                        drawCircle(
                                            goldLine.copy(alpha = 0.55f),
                                            radius = w * 0.016f, center = pt(lx, ly),
                                            style = Stroke(thin)
                                        )
                                        drawCircle(
                                            cream.copy(alpha = 0.8f),
                                            radius = w * 0.005f, center = pt(lx, ly)
                                        )
                                        k++
                                    }
                                    // Bird silhouette at the branch tip
                                    val bx = 0.5f + side * reach
                                    val bird = Path().apply {
                                        moveTo(w * (bx - side * 0.028f), h * (tipY - 0.012f))
                                        quadraticBezierTo(
                                            w * bx, h * (tipY - 0.034f),
                                            w * (bx + side * 0.03f), h * (tipY - 0.014f)
                                        )
                                    }
                                    drawPath(
                                        bird, cream.copy(alpha = 0.85f),
                                        style = Stroke(med, cap = StrokeCap.Round)
                                    )
                                }
                            }

                            // Kala head guarding the house roof
                            val kala = pt(0.5f, 0.53f)
                            var spike = 0
                            while (spike < 9) {
                                val a = (spike / 8f - 0.5f) * 2.4f
                                drawLine(
                                    goldLine.copy(alpha = 0.8f),
                                    Offset(
                                        kala.x + sin(a) * w * 0.045f,
                                        kala.y - kotlin.math.cos(a) * h * 0.030f
                                    ),
                                    Offset(
                                        kala.x + sin(a) * w * 0.075f,
                                        kala.y - kotlin.math.cos(a) * h * 0.052f
                                    ),
                                    strokeWidth = med, cap = StrokeCap.Round
                                )
                                spike++
                            }
                            drawCircle(Color(0xFF3A2113), w * 0.052f, kala)
                            drawCircle(cream.copy(alpha = 0.85f), w * 0.052f, kala, style = Stroke(med))
                            drawCircle(cream, w * 0.009f, pt(0.482f, 0.526f))
                            drawCircle(cream, w * 0.009f, pt(0.518f, 0.526f))
                            val grin = Path().apply {
                                moveTo(w * 0.472f, h * 0.543f)
                                quadraticBezierTo(w * 0.5f, h * 0.558f, w * 0.528f, h * 0.543f)
                            }
                            drawPath(grin, cream.copy(alpha = 0.85f), style = Stroke(thin, cap = StrokeCap.Round))

                            // Tiger (left) and bull (right) over peacock fans
                            for (side in listOf(-1f, 1f)) {
                                fun mx(x: Float) = if (side < 0f) x else 1f - x
                                // Peacock fan behind the beast
                                var feather = 0
                                while (feather < 5) {
                                    val fa = (feather / 4f - 0.5f) * 1.9f
                                    val base = pt(mx(0.30f), 0.665f)
                                    val tip = Offset(
                                        base.x + sin(fa) * w * 0.16f * -side,
                                        base.y - kotlin.math.cos(fa) * h * 0.085f
                                    )
                                    drawLine(
                                        goldLine.copy(alpha = 0.45f), base, tip,
                                        strokeWidth = thin, cap = StrokeCap.Round
                                    )
                                    drawCircle(
                                        goldLine.copy(alpha = 0.6f), w * 0.011f, tip,
                                        style = Stroke(thin)
                                    )
                                    feather++
                                }
                                // Body, head, legs, tail
                                val body = Path().apply {
                                    moveTo(w * mx(0.185f), h * 0.575f)
                                    quadraticBezierTo(w * mx(0.27f), h * 0.545f, w * mx(0.375f), h * 0.565f)
                                    quadraticBezierTo(w * mx(0.415f), h * 0.60f, w * mx(0.385f), h * 0.625f)
                                    quadraticBezierTo(w * mx(0.28f), h * 0.645f, w * mx(0.20f), h * 0.63f)
                                    quadraticBezierTo(w * mx(0.165f), h * 0.605f, w * mx(0.185f), h * 0.575f)
                                    close()
                                }
                                drawPath(body, Color(0xFF2E1B0E))
                                drawPath(body, cream.copy(alpha = 0.85f), style = Stroke(med))
                                val headC = pt(mx(0.405f), 0.568f)
                                drawCircle(Color(0xFF2E1B0E), w * 0.034f, headC)
                                drawCircle(cream.copy(alpha = 0.85f), w * 0.034f, headC, style = Stroke(med))
                                drawCircle(cream, w * 0.006f, pt(mx(0.412f), 0.564f))
                                if (side < 0f) {
                                    // Tiger stripes + ear
                                    var stripe = 0
                                    while (stripe < 4) {
                                        val sx = 0.23f + stripe * 0.038f
                                        drawLine(
                                            goldLine.copy(alpha = 0.75f),
                                            pt(sx, 0.562f), pt(sx + 0.012f, 0.625f),
                                            strokeWidth = thin, cap = StrokeCap.Round
                                        )
                                        stripe++
                                    }
                                    drawCircle(cream.copy(alpha = 0.85f), w * 0.011f, pt(0.392f, 0.54f), style = Stroke(thin))
                                } else {
                                    // Bull horns + hump
                                    val horn = Path().apply {
                                        moveTo(w * mx(0.388f), h * 0.545f)
                                        quadraticBezierTo(w * mx(0.405f), h * 0.518f, w * mx(0.432f), h * 0.53f)
                                        moveTo(w * mx(0.42f), h * 0.545f)
                                        quadraticBezierTo(w * mx(0.44f), h * 0.522f, w * mx(0.452f), h * 0.545f)
                                    }
                                    drawPath(horn, cream.copy(alpha = 0.9f), style = Stroke(med, cap = StrokeCap.Round))
                                    drawCircle(goldLine.copy(alpha = 0.7f), w * 0.02f, pt(mx(0.345f), 0.555f), style = Stroke(thin))
                                }
                                for (legX in listOf(0.215f, 0.255f, 0.335f, 0.37f)) {
                                    drawLine(
                                        cream.copy(alpha = 0.85f),
                                        pt(mx(legX), 0.632f), pt(mx(legX - 0.006f), 0.672f),
                                        strokeWidth = med, cap = StrokeCap.Round
                                    )
                                }
                                val tail = Path().apply {
                                    moveTo(w * mx(0.182f), h * 0.585f)
                                    quadraticBezierTo(
                                        w * mx(0.135f), h * 0.60f,
                                        w * mx(0.15f), h * 0.655f
                                    )
                                }
                                drawPath(tail, cream.copy(alpha = 0.8f), style = Stroke(med, cap = StrokeCap.Round))
                            }

                            // Pendopo house: patterned roof over the doorway
                            val roof = Path().apply {
                                moveTo(w * 0.295f, h * 0.672f)
                                lineTo(w * 0.705f, h * 0.672f)
                                lineTo(w * 0.615f, h * 0.578f)
                                lineTo(w * 0.385f, h * 0.578f)
                                close()
                            }
                            drawPath(roof, Color(0xFF402613))
                            drawPath(roof, goldLine.copy(alpha = 0.9f), style = Stroke(med))
                            var lattice = 0
                            while (lattice < 6) {
                                val f = lattice / 5f
                                drawLine(
                                    cream.copy(alpha = 0.35f),
                                    pt(0.315f + f * 0.37f, 0.668f),
                                    pt(0.395f + f * 0.21f, 0.584f),
                                    strokeWidth = thin
                                )
                                drawLine(
                                    cream.copy(alpha = 0.35f),
                                    pt(0.685f - f * 0.37f, 0.668f),
                                    pt(0.605f - f * 0.21f, 0.584f),
                                    strokeWidth = thin
                                )
                                lattice++
                            }
                            drawLine(
                                goldLine, pt(0.375f, 0.576f), pt(0.625f, 0.576f),
                                strokeWidth = med + 1f, cap = StrokeCap.Round
                            )
                            // Doorway cavity behind the artwork
                            drawRoundRect(
                                Color(0xFF120A05),
                                topLeft = pt(0.345f, 0.678f),
                                size = androidx.compose.ui.geometry.Size(w * 0.31f, h * 0.222f),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.02f, w * 0.02f)
                            )
                            // Pillars with capitals
                            for (px in listOf(0.328f, 0.672f)) {
                                drawLine(
                                    cream.copy(alpha = 0.9f),
                                    pt(px, 0.678f), pt(px, 0.902f),
                                    strokeWidth = med + 1.5f, cap = StrokeCap.Round
                                )
                                drawLine(
                                    goldLine.copy(alpha = 0.9f),
                                    pt(px - 0.02f, 0.686f), pt(px + 0.02f, 0.686f),
                                    strokeWidth = med, cap = StrokeCap.Round
                                )
                                drawLine(
                                    goldLine.copy(alpha = 0.9f),
                                    pt(px - 0.02f, 0.894f), pt(px + 0.02f, 0.894f),
                                    strokeWidth = med, cap = StrokeCap.Round
                                )
                            }
                            // Guardian figures flanking the house
                            for (side in listOf(-1f, 1f)) {
                                fun mx(x: Float) = if (side < 0f) x else 1f - x
                                val gx = mx(0.185f)
                                drawCircle(Color(0xFF2E1B0E), w * 0.030f, pt(gx, 0.735f))
                                drawCircle(cream.copy(alpha = 0.9f), w * 0.030f, pt(gx, 0.735f), style = Stroke(med))
                                // Crown spikes
                                var cs = 0
                                while (cs < 3) {
                                    val ca = (cs - 1) * 0.55f
                                    drawLine(
                                        goldLine.copy(alpha = 0.9f),
                                        Offset(w * gx + sin(ca) * w * 0.026f, h * 0.735f - kotlin.math.cos(ca) * w * 0.028f),
                                        Offset(w * gx + sin(ca) * w * 0.042f, h * 0.735f - kotlin.math.cos(ca) * w * 0.05f),
                                        strokeWidth = thin, cap = StrokeCap.Round
                                    )
                                    cs++
                                }
                                val robe = Path().apply {
                                    moveTo(w * mx(0.155f), h * 0.775f)
                                    lineTo(w * mx(0.215f), h * 0.775f)
                                    lineTo(w * mx(0.235f), h * 0.905f)
                                    lineTo(w * mx(0.135f), h * 0.905f)
                                    close()
                                }
                                drawPath(robe, Color(0xFF2E1B0E))
                                drawPath(robe, cream.copy(alpha = 0.8f), style = Stroke(med))
                                // Shield with star, spear in outer hand
                                val shieldC = pt(mx(0.185f), 0.835f)
                                drawCircle(Color(0xFF402613), w * 0.042f, shieldC)
                                drawCircle(goldLine.copy(alpha = 0.9f), w * 0.042f, shieldC, style = Stroke(med))
                                var star = 0
                                while (star < 5) {
                                    val a1 = -1.5708f + star * 1.2566f
                                    val a2 = a1 + 2.5133f
                                    drawLine(
                                        cream.copy(alpha = 0.9f),
                                        Offset(shieldC.x + kotlin.math.cos(a1) * w * 0.026f, shieldC.y + sin(a1) * w * 0.026f),
                                        Offset(shieldC.x + kotlin.math.cos(a2) * w * 0.026f, shieldC.y + sin(a2) * w * 0.026f),
                                        strokeWidth = thin, cap = StrokeCap.Round
                                    )
                                    star++
                                }
                                drawLine(
                                    cream.copy(alpha = 0.85f),
                                    pt(mx(0.115f), 0.72f), pt(mx(0.115f), 0.91f),
                                    strokeWidth = med, cap = StrokeCap.Round
                                )
                                val spearTip = Path().apply {
                                    moveTo(w * mx(0.115f), h * 0.688f)
                                    lineTo(w * mx(0.128f), h * 0.725f)
                                    lineTo(w * mx(0.102f), h * 0.725f)
                                    close()
                                }
                                drawPath(spearTip, goldLine.copy(alpha = 0.95f))
                            }
                            // House steps
                            var stepI = 0
                            while (stepI < 3) {
                                val sy = 0.912f + stepI * 0.022f
                                val insetX = 0.315f - stepI * 0.022f
                                drawLine(
                                    cream.copy(alpha = 0.75f - stepI * 0.15f),
                                    pt(insetX, sy), pt(1f - insetX, sy),
                                    strokeWidth = med, cap = StrokeCap.Round
                                )
                                stepI++
                            }
                            // Apex jewel
                            val jewel = Path().apply {
                                moveTo(w * 0.5f, h * 0.028f)
                                lineTo(w * 0.522f, h * 0.058f)
                                lineTo(w * 0.5f, h * 0.088f)
                                lineTo(w * 0.478f, h * 0.058f)
                                close()
                            }
                            drawPath(jewel, palette.accentSoft)
                            drawPath(jewel, goldLine, style = Stroke(thin))
                        }
                        // Artwork set into the house doorway — inside the
                        // rotating group, so it sways with the gunungan.
                        HighResTrackArtwork(
                            track = track,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .offset(x = gunW * 0.35f, y = gunH * 0.682f)
                                .size(gunW * 0.30f, gunH * 0.214f)
                                .clip(RoundedCornerShape(7.dp))
                                .border(
                                    1.4.dp, palette.accentGlow.copy(alpha = 0.9f),
                                    RoundedCornerShape(7.dp)
                                )
                        )
                        // Threshold line over the doorway's lower edge
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawLine(
                                palette.accentGlow.copy(alpha = 0.9f),
                                Offset(size.width * 0.335f, size.height * 0.902f),
                                Offset(size.width * 0.665f, size.height * 0.902f),
                                strokeWidth = 3f, cap = StrokeCap.Round
                            )
                        }
                    }
                }
                Column(
                    modifier = Modifier.fillMaxWidth().widthIn(max = 460.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(Modifier.width(34.dp).height(1.dp).background(palette.accentGlow.copy(alpha = 0.7f)))
                        Box(
                            Modifier.size(6.dp).graphicsLayer { rotationZ = 45f }
                                .background(palette.accentSoft)
                        )
                        Box(Modifier.width(34.dp).height(1.dp).background(palette.accentGlow.copy(alpha = 0.7f)))
                    }
                    Text(
                        track.displayTitle(),
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontSize = 23.sp, fontWeight = FontWeight.Bold
                        ),
                        color = palette.accentSoft, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            track.displayArtist(),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                            color = palette.onSurfaceMuted, maxLines = 1,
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
                                tint = if (track.isFavorite) Color(0xFFFF6B8A) else palette.onSurfaceMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    SingleLineKaraokePreview(
                        parsedSynced = parsedSynced, positionMs = positionMs,
                        palette = palette, fallbackHint = fallbackLyricHint,
                        onClick = onOpenLyrics, modifier = Modifier.padding(horizontal = 8.dp)
                    )
                    ClassicTransportRow(
                        playbackState = playbackState, isOnlineTrack = isOnlineTrack,
                        palette = palette, onTopActionClick = onTopActionClick,
                        onSkipPrevious = onSkipPrevious, onTogglePlayPause = onTogglePlayPause,
                        onSkipNext = onSkipNext, onOpenOutputOptions = onOpenOutputOptions
                    )
                }
            }
        }
        PlayerBottomDeck(
            audioSpecLine = audioSpecLine, positionMs = positionMs,
            durationMs = durationMs, seekSliderValue = seekSliderValue,
            volumeFraction = audioOutputState.volumeFraction,
            audioOutputState = audioOutputState, lyricsActive = false,
            palette = palette, onSeekDrag = onSeekDrag, onSeekFinish = onSeekFinish,
            onVolumeChange = onVolumeChange, onToggleLyrics = onOpenLyrics,
            onOpenPipeline = onOpenPipeline, onOpenOutputOptions = onOpenOutputOptions,
            onOpenQueue = onOpenQueue
        )
    }
}

/**
 * Layout: Oscilloscope Hi-Res — audio-lab trace over a measurement
 * grid, mono readouts, small artwork; the "every bit is a promise"
 * layout for listeners who want to see the signal.
 */
@Composable
fun OscilloscopePlayerLayout(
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
    val beatTime = rememberBeatTime(playbackState.isPlaying, playbackState.isBuffering)
    val amplitude = if (playbackState.isPlaying && !playbackState.isBuffering) 1f else 0.14f
    Column(
        modifier = Modifier
            .fillMaxSize()

    ) {
        PlayerDragHandle(palette = palette, onClose = onClose)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color(0xFF0A0F0C),
                border = BorderStroke(1.2.dp, Color(0xFF3E5A46).copy(alpha = 0.8f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 440.dp)
                    .shadow(18.dp, RoundedCornerShape(20.dp))
                    .clickable(onClick = onTogglePlayPause)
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
                        Text(
                            "ENBEES AUDIO LAB",
                            fontSize = 10.sp, fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace, letterSpacing = 2.sp,
                            color = Color(0xFF9FD8AE)
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(7.dp).clip(CircleShape)
                                    .background(
                                        if (playbackState.isPlaying) Color(0xFF4ADE80)
                                        else Color(0xFF36503E)
                                    )
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (playbackState.isPlaying) "LIVE" else "HOLD",
                                fontSize = 9.sp, fontFamily = FontFamily.Monospace,
                                color = Color(0xFF9FD8AE).copy(alpha = 0.85f)
                            )
                        }
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(218.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF071009))
                    ) {
                        val gridColor = Color(0xFF2E4A36).copy(alpha = 0.55f)
                        val cols = 10
                        val rows = 6
                        for (i in 0..cols) {
                            val x = size.width * i / cols
                            drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), 1f)
                        }
                        for (i in 0..rows) {
                            val y = size.height * i / rows
                            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), 1f)
                        }
                        drawLine(
                            Color(0xFF4A7A58).copy(alpha = 0.8f),
                            Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), 1.4f
                        )
                        // Beat envelope: sharp attack, smooth decay, twice a bar
                        val beatPhase = (beatTime * 2.1f) % 1f
                        val envelope = amplitude *
                            (0.55f + 0.45f * kotlin.math.exp(-beatPhase * 3.2f))
                        fun trace(phaseShift: Float, ampScale: Float): Path {
                            val path = Path()
                            val steps = 140
                            for (i in 0..steps) {
                                val fx = i / steps.toFloat()
                                val x = fx * size.width
                                val t = beatTime * 6.5f + phaseShift
                                val wave = sin(fx * 22f - t * 3.1f) * 0.52f +
                                    sin(fx * 47f - t * 5.3f) * 0.28f +
                                    sin(fx * 9f - t * 1.7f) * 0.34f
                                val window = sin(fx * PI.toFloat()).coerceAtLeast(0.12f)
                                val y = size.height / 2f -
                                    wave * envelope * ampScale * window * size.height * 0.34f
                                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            return path
                        }
                        drawPath(
                            trace(1.9f, 0.55f),
                            Color(0xFF4ADE80).copy(alpha = 0.28f),
                            style = Stroke(2f, cap = StrokeCap.Round)
                        )
                        drawPath(
                            trace(0f, 1f),
                            palette.accentGlow.copy(alpha = 0.30f),
                            style = Stroke(9f, cap = StrokeCap.Round)
                        )
                        drawPath(
                            trace(0f, 1f),
                            Color(0xFFFFD98A),
                            style = Stroke(3f, cap = StrokeCap.Round)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "FORMAT" to track.formatLabel.ifBlank { "AUDIO" },
                            "POSISI" to com.example.ui.formatDurationClock(positionMs),
                            "DURASI" to com.example.ui.formatDurationClock(durationMs)
                        ).forEach { (label, value) ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF101812))
                                    .border(0.75.dp, Color(0xFF2E4A36), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    label, fontSize = 8.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color(0xFF7FA98C)
                                )
                                Text(
                                    value, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color(0xFFD8F3DE), maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Text(
                        audioSpecLine,
                        fontSize = 10.5.sp, fontFamily = FontFamily.Monospace,
                        color = palette.accentSoft.copy(alpha = 0.9f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onOpenPipeline)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().widthIn(max = 460.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HighResTrackArtwork(
                    track = track,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(58.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, palette.accentGlow.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        track.displayTitle(),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, color = palette.accentSoft,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        track.displayArtist(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.onSurfaceMuted, maxLines = 1,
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
                        tint = if (track.isFavorite) Color(0xFFFF6B8A) else palette.onSurfaceMuted,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth().widthIn(max = 460.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SingleLineKaraokePreview(
                    parsedSynced = parsedSynced, positionMs = positionMs,
                    palette = palette, fallbackHint = fallbackLyricHint,
                    onClick = onOpenLyrics, modifier = Modifier.padding(horizontal = 8.dp)
                )
                ClassicTransportRow(
                    playbackState = playbackState, isOnlineTrack = isOnlineTrack,
                    palette = palette, onTopActionClick = onTopActionClick,
                    onSkipPrevious = onSkipPrevious, onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext, onOpenOutputOptions = onOpenOutputOptions
                )
            }
        }
        PlayerBottomDeck(
            audioSpecLine = audioSpecLine, positionMs = positionMs,
            durationMs = durationMs, seekSliderValue = seekSliderValue,
            volumeFraction = audioOutputState.volumeFraction,
            audioOutputState = audioOutputState, lyricsActive = false,
            palette = palette, onSeekDrag = onSeekDrag, onSeekFinish = onSeekFinish,
            onVolumeChange = onVolumeChange, onToggleLyrics = onOpenLyrics,
            onOpenPipeline = onOpenPipeline, onOpenOutputOptions = onOpenOutputOptions,
            onOpenQueue = onOpenQueue
        )
    }
}
