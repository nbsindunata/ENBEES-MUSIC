package com.example.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.TrackEntity
import com.example.data.lyrics.LrcLine
import com.example.player.AudioOutputState
import com.example.ui.components.EnbeesIcons
import com.example.ui.displayArtist
import com.example.ui.displayTitle
import com.example.ui.formatDurationClock
import com.example.viewmodel.PlaybackRepeatMode
import com.example.viewmodel.PlaybackShuffleMode
import com.example.viewmodel.PlayerUiState
import kotlin.math.cos
import kotlin.math.sin

/**
 * Layout #2: Retro 90s Compact Cassette Deck — dual spinning toothed tape reels with real
 * tape transfer proportional to track progress, sticker window showing album art,
 * brushed corner screws, bouncing LED VU bar, and tactile mechanical transport row.
 */
@Composable
fun CassetteTapePlayerLayout(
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
    val reelRotation = rememberSmoothVinylRotation(
        isPlaying = playbackState.isPlaying,
        isBuffering = playbackState.isBuffering
    )
    val tapeTravelPhase = rememberTapeTravelPhase(
        isPlaying = playbackState.isPlaying,
        isBuffering = playbackState.isBuffering
    )
    val vuPulse = rememberAnalogVuPulse(isPlaying = playbackState.isPlaying && !playbackState.isBuffering)

    Column(modifier = Modifier.fillMaxSize()) {
        RetroDragHandle(palette = palette, onClose = onClose)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            // Smoked-graphite 90s compact cassette shell
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color(0xFF1D1B1C),
                border = BorderStroke(1.2.dp, palette.accentSoft.copy(alpha = 0.28f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .aspectRatio(1.48f)
                    .shadow(18.dp, RoundedCornerShape(22.dp), ambientColor = palette.accentGlow)
                    .clickable(onClick = onTogglePlayPause)
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Molded shell texture, corner screws & live bottom head ribbon slot
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        // Subtle recessed rim
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.06f),
                            topLeft = Offset(10f, 10f),
                            size = Size(size.width - 20f, size.height - 20f),
                            cornerRadius = CornerRadius(32f, 32f),
                            style = Stroke(width = 2f)
                        )
                        // Bottom trapezoidal tape head housing
                        val trap = Path().apply {
                            moveTo(size.width * 0.16f, size.height)
                            lineTo(size.width * 0.22f, size.height * 0.78f)
                            lineTo(size.width * 0.78f, size.height * 0.78f)
                            lineTo(size.width * 0.84f, size.height)
                            close()
                        }
                        drawPath(trap, color = Color(0xFF121011))
                        drawPath(trap, color = Color.White.copy(alpha = 0.08f), style = Stroke(width = 1.5f))

                        // Open bottom magnetic head window showing moving tape ribbon
                        val headSlotLeft = size.width * 0.34f
                        val headSlotRight = size.width * 0.66f
                        val headSlotY = size.height * 0.945f
                        drawRoundRect(
                            color = Color(0xFF090808),
                            topLeft = Offset(headSlotLeft, size.height * 0.91f),
                            size = Size(headSlotRight - headSlotLeft, size.height * 0.07f),
                            cornerRadius = CornerRadius(6f, 6f)
                        )
                        // Moving bronze-oxide tape ribbon passing the playback head
                        drawLine(
                            color = Color(0xFF4A2E23),
                            start = Offset(headSlotLeft + 6f, headSlotY),
                            end = Offset(headSlotRight - 6f, headSlotY),
                            strokeWidth = 6f,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = palette.accentSoft.copy(alpha = 0.45f),
                            start = Offset(headSlotLeft + 6f, headSlotY),
                            end = Offset(headSlotRight - 6f, headSlotY),
                            strokeWidth = 2.5f,
                            pathEffect = PathEffect.dashPathEffect(
                                intervals = floatArrayOf(12f, 10f),
                                phase = -tapeTravelPhase * 22f
                            )
                        )
                        // Brushed steel playback head center block
                        drawRoundRect(
                            color = Color(0xFFB8B2AB),
                            topLeft = Offset(size.width * 0.47f, size.height * 0.895f),
                            size = Size(size.width * 0.06f, size.height * 0.045f),
                            cornerRadius = CornerRadius(3f, 3f)
                        )

                        // Four alignment holes
                        drawCircle(Color(0xFF0A090A), radius = 10f, center = Offset(size.width * 0.30f, size.height * 0.90f))
                        drawCircle(Color(0xFF0A090A), radius = 10f, center = Offset(size.width * 0.70f, size.height * 0.90f))
                        drawCircle(Color(0xFF0A090A), radius = 6f, center = Offset(size.width * 0.42f, size.height * 0.875f))
                        drawCircle(Color(0xFF0A090A), radius = 6f, center = Offset(size.width * 0.58f, size.height * 0.875f))

                        // Corner Phillips screws
                        val screws = listOf(
                            Offset(26f, 26f),
                            Offset(size.width - 26f, 26f),
                            Offset(26f, size.height - 26f),
                            Offset(size.width - 26f, size.height - 26f)
                        )
                        screws.forEach { pt ->
                            drawCircle(Color(0xFF545155), radius = 9f, center = pt)
                            drawLine(Color(0xFF1A181A), Offset(pt.x - 5f, pt.y), Offset(pt.x + 5f, pt.y), strokeWidth = 2f)
                            drawLine(Color(0xFF1A181A), Offset(pt.x, pt.y - 5f), Offset(pt.x, pt.y + 5f), strokeWidth = 2f)
                        }
                    }

                    // Printed vintage label card
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 20.dp)
                            .fillMaxHeight(0.71f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFF3ECE0))
                            .border(1.dp, Color.Black.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                    ) {
                        // Top colored label stripe synced with player accent
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.accentGlow.copy(alpha = 0.92f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "A  •  ENBEES HI-BIAS 90",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFF181414)
                            )
                            Text(
                                text = track.formatLabel.ifBlank { "TYPE II" },
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFF181414)
                            )
                        }

                        // Label track title strip
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HighResTrackArtwork(
                                track = track,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(5.dp))
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.displayTitle(),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF1C1917),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = track.displayArtist(),
                                    fontSize = 10.sp,
                                    color = Color(0xFF57534E),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Smoked transparent dual-reel window
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(Color(0xFF1A1514))
                                .border(1.2.dp, Color(0xFF44403C), RoundedCornerShape(24.dp))
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val progress = seekSliderValue.coerceIn(0f, 1f)
                                val leftCenter = Offset(size.width * 0.27f, size.height * 0.47f)
                                val rightCenter = Offset(size.width * 0.73f, size.height * 0.47f)
                                val minSpoolR = size.height * 0.27f
                                val maxSpoolR = size.height * 0.60f
                                val leftTapeR = minSpoolR + (maxSpoolR - minSpoolR) * (1f - progress * 0.85f)
                                val rightTapeR = minSpoolR + (maxSpoolR - minSpoolR) * (0.15f + progress * 0.85f)

                                val leftGuide = Offset(size.width * 0.13f, size.height * 0.86f)
                                val rightGuide = Offset(size.width * 0.87f, size.height * 0.86f)

                                // Continuous magnetic tape ribbon path from left spool -> rollers -> right spool
                                val tapeRibbonPath = Path().apply {
                                    moveTo(leftCenter.x - leftTapeR * 0.78f, leftCenter.y + leftTapeR * 0.42f)
                                    lineTo(leftGuide.x, leftGuide.y)
                                    lineTo(rightGuide.x, rightGuide.y)
                                    lineTo(rightCenter.x + rightTapeR * 0.78f, rightCenter.y + rightTapeR * 0.42f)
                                }
                                drawPath(
                                    path = tapeRibbonPath,
                                    color = Color(0xFF4B2E22),
                                    style = Stroke(width = 6.5f, cap = StrokeCap.Round)
                                )
                                // Animated oxide sheen moving smoothly left -> right while track plays
                                drawPath(
                                    path = tapeRibbonPath,
                                    color = palette.accentSoft.copy(alpha = 0.55f),
                                    style = Stroke(
                                        width = 2.6f,
                                        cap = StrokeCap.Round,
                                        pathEffect = PathEffect.dashPathEffect(
                                            intervals = floatArrayOf(14f, 16f),
                                            phase = -tapeTravelPhase * 30f
                                        )
                                    )
                                )

                                // Rotating guide rollers at bottom corners of the window
                                val rollerR = size.height * 0.085f
                                listOf(leftGuide, rightGuide).forEach { guideCenter ->
                                    drawCircle(Color(0xFF9CA3AF), radius = rollerR, center = guideCenter)
                                    drawCircle(Color(0xFF292524), radius = rollerR * 0.42f, center = guideCenter)
                                    rotate(degrees = reelRotation * 4.5f, pivot = guideCenter) {
                                        drawLine(
                                            color = Color(0xFF44403C),
                                            start = Offset(guideCenter.x - rollerR * 0.82f, guideCenter.y),
                                            end = Offset(guideCenter.x + rollerR * 0.82f, guideCenter.y),
                                            strokeWidth = 2f
                                        )
                                    }
                                }

                                // Wound magnetic tape spools transferring left -> right with rotating pack sheen
                                val spinDeg = reelRotation * 2.2f
                                listOf(leftCenter to leftTapeR, rightCenter to rightTapeR).forEach { (center, packR) ->
                                    drawCircle(Color(0xFF3A251E), radius = packR, center = center)
                                    drawCircle(
                                        color = Color(0xFF5D3A2E).copy(alpha = 0.55f),
                                        radius = packR * 0.82f,
                                        center = center,
                                        style = Stroke(2f)
                                    )
                                    drawCircle(
                                        color = Color(0xFF6B4235).copy(alpha = 0.35f),
                                        radius = packR * 0.65f,
                                        center = center,
                                        style = Stroke(1.6f)
                                    )
                                    rotate(degrees = spinDeg, pivot = center) {
                                        for (arcIndex in 0 until 2) {
                                            drawArc(
                                                color = Color(0xFFA16247).copy(alpha = 0.28f),
                                                startAngle = arcIndex * 180f + 16f,
                                                sweepAngle = 52f,
                                                useCenter = false,
                                                topLeft = Offset(center.x - packR * 0.78f, center.y - packR * 0.78f),
                                                size = Size(packR * 1.56f, packR * 1.56f),
                                                style = Stroke(width = 3f, cap = StrokeCap.Round)
                                            )
                                        }
                                    }
                                }

                                // Center progress ticks between spools
                                val tickCount = 5
                                for (i in 0..tickCount) {
                                    val x = size.width * (0.41f + i * 0.036f)
                                    drawLine(
                                        color = if (i / tickCount.toFloat() <= progress) palette.accentSoft else Color.White.copy(alpha = 0.25f),
                                        start = Offset(x, size.height * 0.33f),
                                        end = Offset(x, size.height * 0.60f),
                                        strokeWidth = 2.5f,
                                        cap = StrokeCap.Round
                                    )
                                }

                                // Rotating toothed reel hubs
                                drawTapeReelHub(leftCenter, size.height * 0.24f, spinDeg)
                                drawTapeReelHub(rightCenter, size.height * 0.24f, spinDeg)
                            }
                        }
                    }
                }
            }

            // Analog segmented LED VU meter strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 360.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.controlSurface.copy(alpha = 0.55f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("L/R", fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = palette.onSurfaceMuted)
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    val bars = 18
                    val level = if (playbackState.isPlaying) (0.45f + vuPulse * 0.52f) else 0.06f
                    for (i in 0 until bars) {
                        val frac = (i + 1) / bars.toFloat()
                        val lit = frac <= level
                        val segColor = when {
                            !lit -> palette.onSurface.copy(alpha = 0.12f)
                            frac > 0.82f -> Color(0xFFE57373)
                            else -> palette.accentSoft
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(7.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(segColor)
                        )
                    }
                }
                Text("dB", fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = palette.onSurfaceMuted)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SingleLineKaraokePreview(
                    parsedSynced = parsedSynced,
                    positionMs = positionMs,
                    palette = palette,
                    fallbackHint = fallbackLyricHint,
                    onClick = onOpenLyrics,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )

                // Chunky retro cassette mechanical transport deck
                RetroTransportBar(
                    playbackState = playbackState,
                    isOnlineTrack = isOnlineTrack,
                    isFavorite = track.isFavorite,
                    palette = palette,
                    onTopActionClick = onTopActionClick,
                    onSkipPrevious = onSkipPrevious,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext,
                    onToggleFavorite = onToggleFavorite,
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
 * Layout #3: Vintage 1970s Hi-Fi Analog Radio Tuner — glowing frequency dial scale whose
 * needle glides smoothly with playback progress, twin swinging analog VU meters, acoustic
 * speaker grille framing the cover art, and tactile brushed tuning knobs.
 */
@Composable
fun VintageRadioPlayerLayout(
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
    val vuPulse = rememberAnalogVuPulse(isPlaying = playbackState.isPlaying && !playbackState.isBuffering)
    val freqMhz = 88.0f + seekSliderValue.coerceIn(0f, 1f) * 20.0f

    Column(modifier = Modifier.fillMaxSize()) {
        RetroDragHandle(palette = palette, onClose = onClose)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            // Classic brushed-metal & walnut receiver faceplate
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color(0xFF211C18),
                border = BorderStroke(1.5.dp, Color(0xFF5D4B3B)),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .shadow(18.dp, RoundedCornerShape(24.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Glowing backlit analog FM tuner scale
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(82.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF2D2212), Color(0xFF1A140C))
                                )
                            )
                            .border(1.dp, Color(0xFF7C6245), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("FM STEREO", fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = Color(0xFFE6B66E))
                                Text(
                                    text = "${String.format(java.util.Locale.US, "%.1f", freqMhz)} MHz  •  ${formatDurationClock(positionMs)}",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.accentSoft
                                )
                            }

                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(34.dp)
                            ) {
                                val ticks = 28
                                for (i in 0..ticks) {
                                    val x = (size.width * i) / ticks
                                    val major = i % 4 == 0
                                    drawLine(
                                        color = Color(0xFFE6B66E).copy(alpha = if (major) 0.85f else 0.35f),
                                        start = Offset(x, size.height * if (major) 0.2f else 0.45f),
                                        end = Offset(x, size.height * 0.85f),
                                        strokeWidth = if (major) 2.5f else 1.2f
                                    )
                                }
                                // Glowing moving tuning needle synchronized with song progress
                                val nx = size.width * seekSliderValue.coerceIn(0f, 1f)
                                drawLine(
                                    color = Color(0xFFFF6E40).copy(alpha = 0.4f),
                                    start = Offset(nx, 0f),
                                    end = Offset(nx, size.height),
                                    strokeWidth = 9f,
                                    cap = StrokeCap.Round
                                )
                                drawLine(
                                    color = Color(0xFFFFAB91),
                                    start = Offset(nx, 0f),
                                    end = Offset(nx, size.height),
                                    strokeWidth = 3f,
                                    cap = StrokeCap.Round
                                )
                            }
                        }
                    }

                    // Lower deck: Speaker grille with embedded artwork + Twin VU needle meters + Knobs
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(116.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.5.dp, Color(0xFF6B5947), RoundedCornerShape(16.dp))
                                .clickable(onClick = onTogglePlayPause),
                            contentAlignment = Alignment.Center
                        ) {
                            HighResTrackArtwork(
                                track = track,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            // Fine perforated acoustic grille sheen overlay
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val step = 12f
                                var y = step / 2f
                                while (y < size.height) {
                                    var x = step / 2f
                                    while (x < size.width) {
                                        drawCircle(Color.Black.copy(alpha = 0.22f), radius = 1.6f, center = Offset(x, y))
                                        x += step
                                    }
                                    y += step
                                }
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AnalogVuMeter(
                                    label = "L",
                                    level = if (playbackState.isPlaying) 0.35f + vuPulse * 0.58f else 0.05f,
                                    modifier = Modifier.weight(1f)
                                )
                                AnalogVuMeter(
                                    label = "R",
                                    level = if (playbackState.isPlaying) 0.30f + vuPulse * 0.62f else 0.05f,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = track.displayTitle(),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.accentSoft,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = track.displayArtist(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFD6C7B5),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            // Knurled metallic rotary knob accents
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                RotaryKnob(label = "TUNING", angleDeg = seekSliderValue * 220f - 110f)
                                RotaryKnob(label = "VOL", angleDeg = audioOutputState.volumeFraction * 220f - 110f)
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SingleLineKaraokePreview(
                    parsedSynced = parsedSynced,
                    positionMs = positionMs,
                    palette = palette,
                    fallbackHint = fallbackLyricHint,
                    onClick = onOpenLyrics,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )

                RetroTransportBar(
                    playbackState = playbackState,
                    isOnlineTrack = isOnlineTrack,
                    isFavorite = track.isFavorite,
                    palette = palette,
                    onTopActionClick = onTopActionClick,
                    onSkipPrevious = onSkipPrevious,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext,
                    onToggleFavorite = onToggleFavorite,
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
 * Layout #4: MiniDisc Y2K — translucent metallic optical cartridge framing a spinning
 * holographic silver disc with album art inset and a crisp dot-matrix LCD readout bar.
 */
@Composable
fun MiniDiscPlayerLayout(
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
    val discRotation = rememberSmoothVinylRotation(
        isPlaying = playbackState.isPlaying,
        isBuffering = playbackState.isBuffering
    )

    Column(modifier = Modifier.fillMaxSize()) {
        RetroDragHandle(palette = palette, onClose = onClose)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            // Translucent Y2K MiniDisc Cartridge Shell
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = palette.controlSurface.copy(alpha = 0.42f),
                border = BorderStroke(1.3.dp, palette.accentSoft.copy(alpha = 0.40f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 310.dp)
                    .aspectRatio(0.95f)
                    .shadow(20.dp, RoundedCornerShape(26.dp), ambientColor = palette.accentGlow)
                    .clickable(onClick = onTogglePlayPause)
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    // Spinning iridescent optical disc inside cartridge
                    BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(22.dp), contentAlignment = Alignment.Center) {
                        val sizeDp = minOf(maxWidth, maxHeight)
                        Canvas(modifier = Modifier.size(sizeDp)) {
                            val c = Offset(size.width / 2f, size.height / 2f)
                            val r = size.minDimension / 2f
                            drawCircle(Color(0xFF1F2428), radius = r, center = c)
                            rotate(degrees = discRotation * 1.6f, pivot = c) {
                                drawArc(
                                    brush = Brush.sweepGradient(
                                        0f to Color(0xFFB0BEC5),
                                        0.16f to Color(0xFF80DEEA).copy(alpha = 0.85f),
                                        0.32f to Color(0xFFECEFF1),
                                        0.48f to palette.accentGlow.copy(alpha = 0.78f),
                                        0.68f to Color(0xFFCFD8DC),
                                        0.84f to Color(0xFFCE93D8).copy(alpha = 0.65f),
                                        1f to Color(0xFFB0BEC5),
                                        center = c
                                    ),
                                    startAngle = 0f,
                                    sweepAngle = 360f,
                                    useCenter = true
                                )
                            }
                            drawCircle(Color.White.copy(alpha = 0.4f), radius = r - 1.5f, center = c, style = Stroke(2f))
                            drawCircle(Color(0xFF0A0A0B), radius = r * 0.46f, center = c)
                        }
                        HighResTrackArtwork(
                            track = track,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(sizeDp * 0.44f)
                                .clip(CircleShape)
                        )
                    }

                    // Metallic shutter latch accent on right edge
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .width(24.dp)
                            .height(104.dp)
                            .clip(RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp))
                            .background(Color.White.copy(alpha = 0.16f))
                            .border(0.75.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp))
                    )
                    Text(
                        text = "MD  74",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = palette.onSurface.copy(alpha = 0.7f),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(14.dp)
                    )
                }
            }

            // Crisp dot-matrix backlit LCD readout bar
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFF101914),
                border = BorderStroke(1.dp, Color(0xFF4ADE80).copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 360.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.displayTitle().uppercase(),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFFA7F3D0),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${track.displayArtist()} • ${track.formatLabel}",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFF6EE7B7).copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = formatDurationClock(positionMs),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFFA7F3D0)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SingleLineKaraokePreview(
                    parsedSynced = parsedSynced,
                    positionMs = positionMs,
                    palette = palette,
                    fallbackHint = fallbackLyricHint,
                    onClick = onOpenLyrics,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )

                RetroTransportBar(
                    playbackState = playbackState,
                    isOnlineTrack = isOnlineTrack,
                    isFavorite = track.isFavorite,
                    palette = palette,
                    onTopActionClick = onTopActionClick,
                    onSkipPrevious = onSkipPrevious,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext,
                    onToggleFavorite = onToggleFavorite,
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

@Composable
private fun rememberAnalogVuPulse(isPlaying: Boolean): Float {
    if (!isPlaying) return 0f
    val transition = rememberInfiniteTransition(label = "vu_meter")
    val p by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 480, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "vu_pulse"
    )
    return p
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawTapeReelHub(
    center: Offset,
    radius: Float,
    angleDeg: Float
) {
    drawCircle(Color(0xFFE7E2D8), radius = radius, center = center)
    drawCircle(Color(0xFF1F1C1B), radius = radius * 0.56f, center = center)
    rotate(degrees = angleDeg, pivot = center) {
        for (k in 0 until 6) {
            val a = Math.toRadians(k * 60.0)
            val sx = center.x + cos(a).toFloat() * (radius * 0.56f)
            val sy = center.y + sin(a).toFloat() * (radius * 0.56f)
            val ex = center.x + cos(a).toFloat() * (radius * 0.94f)
            val ey = center.y + sin(a).toFloat() * (radius * 0.94f)
            drawLine(Color(0xFF2B2624), Offset(sx, sy), Offset(ex, ey), strokeWidth = radius * 0.19f)
        }
    }
}

@Composable
private fun rememberTapeTravelPhase(
    isPlaying: Boolean,
    isBuffering: Boolean
): Float {
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying, isBuffering) {
        if (!isPlaying || isBuffering) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos == 0L) {
                    lastNanos = frameNanos
                } else {
                    val elapsedNanos = frameNanos - lastNanos
                    if (elapsedNanos >= 33_000_000L) {
                        val deltaSec = (elapsedNanos / 1_000_000_000f).coerceIn(0f, 0.10f)
                        phase = (phase + deltaSec * 2.2f) % 1f
                        lastNanos = frameNanos
                    }
                }
            }
        }
    }
    return phase
}

@Composable
private fun AnalogVuMeter(
    label: String,
    level: Float,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFFFAF3E0))
            .border(1.dp, Color(0xFF786855), RoundedCornerShape(8.dp))
            .padding(6.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pivot = Offset(size.width / 2f, size.height * 1.15f)
            val r = size.height * 0.92f
            drawArc(
                color = Color(0xFF292524),
                startAngle = 215f,
                sweepAngle = 72f,
                useCenter = false,
                topLeft = Offset(pivot.x - r, pivot.y - r),
                size = Size(r * 2, r * 2),
                style = Stroke(width = 2.2f)
            )
            drawArc(
                color = Color(0xFFDC2626),
                startAngle = 287f,
                sweepAngle = 38f,
                useCenter = false,
                topLeft = Offset(pivot.x - r, pivot.y - r),
                size = Size(r * 2, r * 2),
                style = Stroke(width = 3.0f)
            )
            val deg = 218f + level.coerceIn(0f, 1f) * 102f
            val rad = Math.toRadians(deg.toDouble())
            val end = Offset(pivot.x + cos(rad).toFloat() * r * 0.96f, pivot.y + sin(rad).toFloat() * r * 0.96f)
            drawLine(Color(0xFF1C1917), pivot, end, strokeWidth = 2.5f, cap = StrokeCap.Round)
        }
        Text(
            text = label,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = Color(0xFF44403C),
            modifier = Modifier.align(Alignment.BottomStart)
        )
    }
}

@Composable
private fun RotaryKnob(label: String, angleDeg: Float) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Brush.radialGradient(listOf(Color(0xFFD6D3D1), Color(0xFF57534E), Color(0xFF292524))))
                .border(1.dp, Color(0xFF1C1917), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                rotate(degrees = angleDeg, pivot = center) {
                    drawLine(
                        color = Color(0xFF1C1917),
                        start = Offset(center.x, center.y - size.minDimension * 0.14f),
                        end = Offset(center.x, size.minDimension * 0.14f),
                        strokeWidth = 3f,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
        Text(label, fontSize = 7.5.sp, fontFamily = FontFamily.Monospace, color = Color(0xFFA8A29E))
    }
}

@Composable
private fun RetroDragHandle(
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
            .padding(top = 10.dp, bottom = 10.dp),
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
private fun RetroTransportBar(
    playbackState: PlayerUiState,
    isOnlineTrack: Boolean,
    isFavorite: Boolean,
    palette: PlayerAtmospherePalette,
    onTopActionClick: () -> Unit,
    onSkipPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleFavorite: () -> Unit,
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
        IconButton(onClick = onTopActionClick, modifier = Modifier.minimumInteractiveComponentSize()) {
            Icon(modeIcon, contentDescription = "Mode", tint = if (modeActive) palette.accentSoft else palette.onSurfaceMuted, modifier = Modifier.size(21.dp))
        }
        IconButton(onClick = onSkipPrevious, modifier = Modifier.minimumInteractiveComponentSize()) {
            Icon(EnbeesIcons.SkipPrevious, contentDescription = "Previous", tint = palette.onSurface, modifier = Modifier.size(28.dp))
        }
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(58.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(palette.accentSoft)
                .clickable(onClick = onTogglePlayPause)
                .testTag("now_playing_play_pause"),
            contentAlignment = Alignment.Center
        ) {
            if (playbackState.isBuffering) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.4.dp, color = palette.bottomBg)
            } else {
                Icon(
                    imageVector = if (playbackState.isPlaying) EnbeesIcons.Pause else EnbeesIcons.Play,
                    contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                    tint = palette.bottomBg,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
        IconButton(onClick = onSkipNext, modifier = Modifier.minimumInteractiveComponentSize()) {
            Icon(EnbeesIcons.SkipNext, contentDescription = "Next", tint = palette.onSurface, modifier = Modifier.size(28.dp))
        }
        IconButton(
            onClick = onToggleFavorite,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("now_playing_favorite_button")
        ) {
            Icon(
                imageVector = if (isFavorite) EnbeesIcons.HeartFilled else EnbeesIcons.HeartOutline,
                contentDescription = "Favorite",
                tint = if (isFavorite) palette.accentSoft else palette.onSurfaceMuted,
                modifier = Modifier.size(22.dp)
            )
        }
        IconButton(onClick = onOpenOutputOptions, modifier = Modifier.minimumInteractiveComponentSize()) {
            Icon(EnbeesIcons.MoreDots, contentDescription = "More options", tint = palette.onSurfaceMuted, modifier = Modifier.size(22.dp))
        }
    }
}
