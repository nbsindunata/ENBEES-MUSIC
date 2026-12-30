package com.example.ui.screens

import com.example.ui.components.EnbeesLoadingIndicator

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
import androidx.compose.runtime.rememberUpdatedState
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
    onCycleRepeat: () -> Unit,
    onSeekDrag: (Float) -> Unit,
    onSeekFinish: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onOpenOutputOptions: () -> Unit,
    onOpenQueue: () -> Unit
) {
    // Real cassette physics: both reels turn the SAME way (tape travels
    // left -> right along the bottom, so both rotate counter-clockwise),
    // but at different speeds — linear tape speed is constant, so the
    // fuller pack turns slower (omega = v / r). Angles accumulate per
    // frame for perfectly smooth motion.
    val (leftPackNorm, rightPackNorm) = computeCassetteReelRadii(
        progress = seekSliderValue.coerceIn(0f, 1f),
        hubRadius = 0.135f,
        maxPackRadius = 0.255f
    )
    val (leftReelAngle, rightReelAngle) = rememberCassetteReelAngles(
        isPlaying = playbackState.isPlaying,
        isBuffering = playbackState.isBuffering,
        leftPackRadius = leftPackNorm,
        rightPackRadius = rightPackNorm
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
            // Iconic 2000s transparent clear-polycarbonate compact cassette with brown oxide tape
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color(0xFF191B20).copy(alpha = 0.38f),
                border = BorderStroke(1.4.dp, Color.White.copy(alpha = 0.34f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .aspectRatio(1.50f)
                    .shadow(22.dp, RoundedCornerShape(22.dp), ambientColor = Color(0xFF3E2419))
                    .clickable(onClick = onTogglePlayPause)
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    val progress = seekSliderValue.coerceIn(0f, 1f)

                    // Full internal clear-shell mechanics + live transferring brown ferric oxide reels
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        // Real DAP cassette face (Snowsky Echo style,
                        // user reference 2026-12-30): dark shell, teal
                        // printed label, framed tape window. Original
                        // drawing, both reels keep real tape physics.
                        drawRoundRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color(0xFF2A3438),
                                    Color(0xFF141A1D),
                                    Color(0xFF1E2A2E)
                                ),
                                start = Offset.Zero,
                                end = Offset(size.width, size.height)
                            ),
                            cornerRadius = CornerRadius(44f, 44f)
                        )
                        // Teal printed label panel
                        drawRoundRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color(0xFF175E63),
                                    Color(0xFF0E3E46),
                                    Color(0xFF123F45)
                                ),
                                start = Offset(size.width * 0.07f, size.height * 0.16f),
                                end = Offset(size.width * 0.93f, size.height * 0.80f)
                            ),
                            topLeft = Offset(size.width * 0.07f, size.height * 0.16f),
                            size = Size(size.width * 0.86f, size.height * 0.64f),
                            cornerRadius = CornerRadius(18f, 18f)
                        )
                        drawRoundRect(
                            color = Color(0xFF9ADBE8).copy(alpha = 0.55f),
                            topLeft = Offset(size.width * 0.07f, size.height * 0.16f),
                            size = Size(size.width * 0.86f, size.height * 0.64f),
                            cornerRadius = CornerRadius(18f, 18f),
                            style = Stroke(width = 2f)
                        )
                        // Tape window inset with inner shadow edge
                        drawRoundRect(
                            color = Color(0xFF07181C).copy(alpha = 0.88f),
                            topLeft = Offset(size.width * 0.13f, size.height * 0.30f),
                            size = Size(size.width * 0.74f, size.height * 0.42f),
                            cornerRadius = CornerRadius(14f, 14f)
                        )
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.28f),
                            topLeft = Offset(size.width * 0.13f, size.height * 0.30f),
                            size = Size(size.width * 0.74f, size.height * 0.42f),
                            cornerRadius = CornerRadius(14f, 14f),
                            style = Stroke(width = 1.6f)
                        )
                        // Subtle translucent polycarbonate body tint (smoke-clear 2000s plastic)
                        drawRoundRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color(0x52E2E8F0),
                                    Color(0x2494A3B8),
                                    Color(0x361E222A),
                                    Color(0x46CBD5E1)
                                ),
                                start = Offset.Zero,
                                end = Offset(size.width, size.height)
                            ),
                            cornerRadius = CornerRadius(44f, 44f)
                        )

                        // Molded internal shell ribs and dark corner slip-sheets
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.14f),
                            topLeft = Offset(10f, 10f),
                            size = Size(size.width - 20f, size.height - 20f),
                            cornerRadius = CornerRadius(36f, 36f),
                            style = Stroke(width = 2.2f)
                        )
                        drawRoundRect(
                            color = Color(0xFF161313).copy(alpha = 0.42f),
                            topLeft = Offset(22f, 22f),
                            size = Size(size.width - 44f, size.height - 44f),
                            cornerRadius = CornerRadius(24f, 24f),
                            style = Stroke(width = 1.4f)
                        )

                        // Main reel geometry spanning inside the transparent acrylic housing
                        val leftCenter = Offset(size.width * 0.285f, size.height * 0.54f)
                        val rightCenter = Offset(size.width * 0.715f, size.height * 0.54f)
                        val hubRadius = size.height * 0.135f
                        val maxPackRadius = size.height * 0.255f
                        val (leftTapeR, rightTapeR) = computeCassetteReelRadii(
                            progress = progress,
                            hubRadius = hubRadius,
                            maxPackRadius = maxPackRadius
                        )

                        // Internal corner guide rollers visible through the clear shell
                        val leftGuide = Offset(size.width * 0.12f, size.height * 0.855f)
                        val rightGuide = Offset(size.width * 0.88f, size.height * 0.855f)
                        val midLeftPost = Offset(size.width * 0.34f, size.height * 0.91f)
                        val midRightPost = Offset(size.width * 0.66f, size.height * 0.91f)

                        // Continuous brown ferric-oxide magnetic ribbon (left spool -> rollers -> head -> right spool)
                        val ribbonPath = Path().apply {
                            moveTo(leftCenter.x - leftTapeR * 0.86f, leftCenter.y + leftTapeR * 0.48f)
                            lineTo(leftGuide.x, leftGuide.y)
                            lineTo(midLeftPost.x, midLeftPost.y)
                            lineTo(midRightPost.x, midRightPost.y)
                            lineTo(rightGuide.x, rightGuide.y)
                            lineTo(rightCenter.x + rightTapeR * 0.86f, rightCenter.y + rightTapeR * 0.48f)
                        }
                        drawPath(
                            path = ribbonPath,
                            color = Color(0xFF4F2B1D),
                            style = Stroke(width = 7f, cap = StrokeCap.Round)
                        )
                        // Moving glossy sheen traveling along the brown ribbon as audio plays
                        drawPath(
                            path = ribbonPath,
                            color = Color(0xFFB87E5B).copy(alpha = 0.62f),
                            style = Stroke(
                                width = 2.6f,
                                cap = StrokeCap.Round,
                                pathEffect = PathEffect.dashPathEffect(
                                    intervals = floatArrayOf(12f, 18f),
                                    phase = -tapeTravelPhase * 30f
                                )
                            )
                        )

                        // Draw left & right brown oxide tape packs (right starts EMPTY at 0%, left ends EMPTY at 100%)
                        listOf(
                            Triple(leftCenter, leftTapeR, leftReelAngle),
                            Triple(rightCenter, rightTapeR, rightReelAngle)
                        ).forEach { (center, packR, reelAngle) ->
                            // Visible subtle transparent clear-window backing ring behind hub
                            drawCircle(
                                color = Color(0xFF0E0C0C).copy(alpha = 0.56f),
                                radius = maxPackRadius + 6f,
                                center = center
                            )
                            drawCircle(
                                color = Color.White.copy(alpha = 0.12f),
                                radius = maxPackRadius + 6f,
                                center = center,
                                style = Stroke(1.4f)
                            )

                            if (packR > hubRadius + 1.5f) {
                                // Iconic 2000s dark-brown wound ferric oxide tape pack
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            Color(0xFF3A1E14),
                                            Color(0xFF5E3323),
                                            Color(0xFF452418),
                                            Color(0xFF6B3C29)
                                        ),
                                        center = center,
                                        radius = packR
                                    ),
                                    radius = packR,
                                    center = center
                                )
                                // Concentric magnetic winding grooves
                                val ringStep = 5.5f
                                var r = hubRadius + 4f
                                while (r < packR - 2f) {
                                    drawCircle(
                                        color = Color(0xFF28130B).copy(alpha = 0.42f),
                                        radius = r,
                                        center = center,
                                        style = Stroke(1.2f)
                                    )
                                    r += ringStep
                                }
                                // Rotating specular brown ribbon sheen
                                rotate(degrees = reelAngle, pivot = center) {
                                    val sheenR = (hubRadius + packR) * 0.5f
                                    val sheenWidth = (packR - hubRadius).coerceAtLeast(3f) * 0.55f
                                    for (arcIdx in 0 until 2) {
                                        drawArc(
                                            color = Color(0xFFA96E4B).copy(alpha = 0.30f),
                                            startAngle = arcIdx * 180f + 18f,
                                            sweepAngle = 56f,
                                            useCenter = false,
                                            topLeft = Offset(center.x - sheenR, center.y - sheenR),
                                            size = Size(sheenR * 2f, sheenR * 2f),
                                            style = Stroke(width = sheenWidth, cap = StrokeCap.Round)
                                        )
                                    }
                                }
                            }
                        }

                        // Rotating white/clear toothed reel hubs
                        drawTapeReelHub(leftCenter, hubRadius, leftReelAngle)
                        drawTapeReelHub(rightCenter, hubRadius, rightReelAngle)

                        // Center window ruler / progress tick strip between spools
                        val tickCount = 6
                        for (i in 0..tickCount) {
                            val tx = size.width * (0.435f + i * 0.022f)
                            val filled = i / tickCount.toFloat() <= progress
                            drawLine(
                                color = if (filled) palette.accentSoft else Color.White.copy(alpha = 0.34f),
                                start = Offset(tx, size.height * 0.48f),
                                end = Offset(tx, size.height * 0.60f),
                                strokeWidth = 2.4f,
                                cap = StrokeCap.Round
                            )
                        }

                        // Translucent bottom trapezoidal tape-head bridge
                        val trap = Path().apply {
                            moveTo(size.width * 0.16f, size.height)
                            lineTo(size.width * 0.22f, size.height * 0.77f)
                            lineTo(size.width * 0.78f, size.height * 0.77f)
                            lineTo(size.width * 0.84f, size.height)
                            close()
                        }
                        drawPath(trap, color = Color(0x99121316))
                        drawPath(trap, color = Color.White.copy(alpha = 0.22f), style = Stroke(width = 1.6f))

                        // Guide rollers visible inside lower left/right corners
                        val rollerR = size.height * 0.048f
                        listOf(leftGuide, rightGuide).forEach { pt ->
                            drawCircle(Color(0xFFD6D3D1), radius = rollerR, center = pt)
                            drawCircle(Color(0xFF3F3F46), radius = rollerR * 0.46f, center = pt)
                            rotate(degrees = -tapeTravelPhase * 720f, pivot = pt) {
                                drawLine(
                                    color = Color(0xFF27272A),
                                    start = Offset(pt.x - rollerR * 0.82f, pt.y),
                                    end = Offset(pt.x + rollerR * 0.82f, pt.y),
                                    strokeWidth = 1.8f
                                )
                            }
                        }

                        // Metallic pressure-pad mu-metal shield & moving brown tape across bottom slot
                        val headSlotLeft = size.width * 0.33f
                        val headSlotRight = size.width * 0.67f
                        val headSlotY = size.height * 0.935f
                        drawRoundRect(
                            color = Color(0xFF0A0909),
                            topLeft = Offset(headSlotLeft, size.height * 0.895f),
                            size = Size(headSlotRight - headSlotLeft, size.height * 0.075f),
                            cornerRadius = CornerRadius(6f, 6f)
                        )
                        drawLine(
                            color = Color(0xFF5A3122),
                            start = Offset(headSlotLeft + 6f, headSlotY),
                            end = Offset(headSlotRight - 6f, headSlotY),
                            strokeWidth = 6.5f,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = Color(0xFFC48A64).copy(alpha = 0.58f),
                            start = Offset(headSlotLeft + 6f, headSlotY),
                            end = Offset(headSlotRight - 6f, headSlotY),
                            strokeWidth = 2.4f,
                            pathEffect = PathEffect.dashPathEffect(
                                intervals = floatArrayOf(12f, 12f),
                                phase = -tapeTravelPhase * 24f
                            )
                        )
                        // Brushed steel center shield + copper spring pad
                        drawRoundRect(
                            color = Color(0xFFB4A999),
                            topLeft = Offset(size.width * 0.455f, size.height * 0.865f),
                            size = Size(size.width * 0.09f, size.height * 0.045f),
                            cornerRadius = CornerRadius(3f, 3f)
                        )
                        drawRoundRect(
                            color = Color(0xFFD6D3D1),
                            topLeft = Offset(size.width * 0.478f, size.height * 0.90f),
                            size = Size(size.width * 0.044f, size.height * 0.032f),
                            cornerRadius = CornerRadius(2f, 2f)
                        )

                        // Bottom alignment holes
                        drawCircle(Color(0xFF070708), radius = 10f, center = Offset(size.width * 0.30f, size.height * 0.89f))
                        drawCircle(Color(0xFF070708), radius = 10f, center = Offset(size.width * 0.70f, size.height * 0.89f))
                        drawCircle(Color(0xFF070708), radius = 6f, center = Offset(size.width * 0.415f, size.height * 0.86f))
                        drawCircle(Color(0xFF070708), radius = 6f, center = Offset(size.width * 0.585f, size.height * 0.86f))

                        // Iconic diagonal glossy polycarbonate plastic reflections (2000s clear case sheen)
                        val glarePath1 = Path().apply {
                            moveTo(size.width * 0.06f, 0f)
                            lineTo(size.width * 0.22f, 0f)
                            lineTo(size.width * 0.0f, size.height * 0.42f)
                            lineTo(0f, size.height * 0.16f)
                            close()
                        }
                        drawPath(glarePath1, color = Color.White.copy(alpha = 0.09f))
                        val glarePath2 = Path().apply {
                            moveTo(size.width * 0.74f, 0f)
                            lineTo(size.width * 0.85f, 0f)
                            lineTo(size.width * 0.56f, size.height)
                            lineTo(size.width * 0.46f, size.height)
                            close()
                        }
                        drawPath(glarePath2, color = Color.White.copy(alpha = 0.05f))

                        // 5 silver Phillips screws visible through the clear shell
                        val screws = listOf(
                            Offset(28f, 28f),
                            Offset(size.width - 28f, 28f),
                            Offset(28f, size.height - 28f),
                            Offset(size.width - 28f, size.height - 28f),
                            Offset(size.width * 0.50f, size.height * 0.81f)
                        )
                        screws.forEach { pt ->
                            drawCircle(Color(0xFFCBD5E1), radius = 8.5f, center = pt)
                            drawCircle(Color(0xFF64748B), radius = 8.5f, center = pt, style = Stroke(1f))
                            drawLine(Color(0xFF1E293B), Offset(pt.x - 4.5f, pt.y), Offset(pt.x + 4.5f, pt.y), strokeWidth = 1.9f)
                            drawLine(Color(0xFF1E293B), Offset(pt.x, pt.y - 4.5f), Offset(pt.x, pt.y + 4.5f), strokeWidth = 1.9f)
                        }
                    }

                    // Compact retro top sticker label leaving the lower clear reel window wide open
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 14.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xE60B2228))
                            .border(0.9.dp, Color.Black.copy(alpha = 0.20f), RoundedCornerShape(8.dp))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.accentGlow.copy(alpha = 0.90f))
                                .padding(horizontal = 10.dp, vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "A  •  ENBEES  •  " + formatDurationClock(positionMs),
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFFBFEFF5)
                            )
                            Text(
                                text = track.formatLabel.ifBlank { "STEREO" },
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFFBFEFF5)
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HighResTrackArtwork(
                                track = track,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.displayTitle(),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = track.displayArtist(),
                                    fontSize = 9.5.sp,
                                    color = Color(0xFFBFEFF5).copy(alpha = 0.75f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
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
                    onTopActionClick = onTopActionClick, onCycleRepeat = onCycleRepeat,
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
    onCycleRepeat: () -> Unit,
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
                color = Color(0xFF1B130E),
                border = BorderStroke(2.dp, Color(0xFF7A5A38)),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .shadow(18.dp, RoundedCornerShape(24.dp))
            ) {
                Column(
                    modifier = Modifier
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    Color(0xFF4A3421), Color(0xFF2A1D13),
                                    Color(0xFF1D140E), Color(0xFF3A2818)
                                )
                            )
                        )
                        .padding(16.dp),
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
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                listOf("88", "92", "96", "100", "104", "108").forEach { n ->
                                    Text(
                                        n, fontSize = 8.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = Color(0xFFE6B66E).copy(alpha = 0.75f)
                                    )
                                }
                            }
                        }
                        // Glass reflection over the dial window
                        Canvas(modifier = Modifier.matchParentSize()) {
                            val glare = Path().apply {
                                moveTo(size.width * 0.08f, 0f)
                                lineTo(size.width * 0.30f, 0f)
                                lineTo(size.width * 0.12f, size.height)
                                lineTo(0f, size.height)
                                close()
                            }
                            drawPath(glare, Color.White.copy(alpha = 0.07f))
                            val glare2 = Path().apply {
                                moveTo(size.width * 0.72f, 0f)
                                lineTo(size.width * 0.82f, 0f)
                                lineTo(size.width * 0.64f, size.height)
                                lineTo(size.width * 0.56f, size.height)
                                close()
                            }
                            drawPath(glare2, Color.White.copy(alpha = 0.045f))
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
                                .size(122.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF14100D))
                                .border(2.dp, Color(0xFF8A6A42), CircleShape)
                                .clickable(onClick = onTogglePlayPause),
                            contentAlignment = Alignment.Center
                        ) {
                            HighResTrackArtwork(
                                track = track,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize(0.62f)
                                    .clip(CircleShape)
                            )
                            // Speaker cone depth: surround ring, concentric
                            // grille rings and radial ribs over the artwork.
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val c = center
                                val r = size.minDimension / 2f
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)),
                                        center = c, radius = r
                                    ),
                                    radius = r, center = c
                                )
                                for (i in 1..5) {
                                    drawCircle(
                                        color = Color(0xFFC8A165).copy(alpha = 0.30f - i * 0.035f),
                                        radius = r * (0.34f + i * 0.125f),
                                        center = c,
                                        style = Stroke(width = 2.2f)
                                    )
                                }
                                for (i in 0 until 24) {
                                    val a = Math.toRadians(i * 15.0)
                                    drawLine(
                                        color = Color.Black.copy(alpha = 0.28f),
                                        start = Offset(
                                            c.x + cos(a).toFloat() * r * 0.36f,
                                            c.y + sin(a).toFloat() * r * 0.36f
                                        ),
                                        end = Offset(
                                            c.x + cos(a).toFloat() * r * 0.97f,
                                            c.y + sin(a).toFloat() * r * 0.97f
                                        ),
                                        strokeWidth = 2f
                                    )
                                }
                                drawCircle(
                                    color = Color(0xFFD9B98C).copy(alpha = 0.8f),
                                    radius = r * 0.325f, center = c, style = Stroke(2.4f)
                                )
                                // Four mounting screws on the rim
                                for (i in 0 until 4) {
                                    val a = Math.toRadians(45.0 + i * 90.0)
                                    val pt = Offset(
                                        c.x + cos(a).toFloat() * r * 0.93f,
                                        c.y + sin(a).toFloat() * r * 0.93f
                                    )
                                    drawCircle(Color(0xFFB8A88F), radius = 5f, center = pt)
                                    drawLine(
                                        Color(0xFF3A2E20),
                                        Offset(pt.x - 3.4f, pt.y), Offset(pt.x + 3.4f, pt.y),
                                        strokeWidth = 1.6f
                                    )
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

                    // Brand plate with stereo pilot lamp
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    if (playbackState.isPlaying) Color(0xFFFFB74D)
                                    else Color(0xFF5D4B3B)
                                )
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "ENBEES  HI-RES  TUNER",
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 2.5.sp,
                            color = Color(0xFFD9B98C).copy(alpha = 0.9f)
                        )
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
                    onTopActionClick = onTopActionClick, onCycleRepeat = onCycleRepeat,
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
    onCycleRepeat: () -> Unit,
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
                    // Smoked translucent shell depth + corner screws
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRect(
                            brush = Brush.linearGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.13f),
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.22f)
                                ),
                                start = Offset.Zero,
                                end = Offset(size.width, size.height)
                            )
                        )
                        listOf(
                            Offset(18f, 18f), Offset(size.width - 18f, 18f),
                            Offset(18f, size.height - 18f), Offset(size.width - 18f, size.height - 18f)
                        ).forEach { pt ->
                            drawCircle(Color(0xFFCBD5E1).copy(alpha = 0.85f), radius = 6f, center = pt)
                            drawLine(Color(0xFF334155), Offset(pt.x - 3.6f, pt.y), Offset(pt.x + 3.6f, pt.y), strokeWidth = 1.6f)
                            drawLine(Color(0xFF334155), Offset(pt.x, pt.y - 3.6f), Offset(pt.x, pt.y + 3.6f), strokeWidth = 1.6f)
                        }
                        // Bottom loading groove
                        drawRoundRect(
                            color = Color.Black.copy(alpha = 0.35f),
                            topLeft = Offset(size.width * 0.18f, size.height - 16f),
                            size = Size(size.width * 0.64f, 6f),
                            cornerRadius = CornerRadius(3f, 3f)
                        )
                    }
                    // Handwritten-style label strip
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth(0.78f)
                            .padding(top = 12.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xEBF6F0E6))
                            .border(0.75.dp, Color.Black.copy(alpha = 0.18f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = track.displayTitle(),
                            fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            color = Color(0xFF1C1917), maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${track.displayArtist()}  •  ENBEES MD",
                            fontSize = 8.5.sp, fontFamily = FontFamily.Monospace,
                            color = Color(0xFF57534E), maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    // Spinning iridescent optical disc inside cartridge
                    BoxWithConstraints(
                        modifier = Modifier.fillMaxSize().padding(start = 22.dp, end = 22.dp, top = 56.dp, bottom = 20.dp),
                        contentAlignment = Alignment.Center
                    ) {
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
                            // Recorded data area rings
                            for (i in 0 until 14) {
                                drawCircle(
                                    color = Color.White.copy(alpha = if (i % 2 == 0) 0.10f else 0.045f),
                                    radius = r * (0.52f + i * 0.033f),
                                    center = c, style = Stroke(1.2f)
                                )
                            }
                            drawCircle(Color(0xFF0A0A0B), radius = r * 0.46f, center = c)
                            // Metal hub with drive teeth
                            drawCircle(
                                brush = Brush.radialGradient(
                                    listOf(Color(0xFFE5E7EB), Color(0xFF9CA3AF), Color(0xFF4B5563)),
                                    center = c, radius = r * 0.30f
                                ),
                                radius = r * 0.30f, center = c
                            )
                            rotate(degrees = discRotation * 1.6f, pivot = c) {
                                for (i in 0 until 6) {
                                    val a = Math.toRadians(i * 60.0)
                                    drawCircle(
                                        color = Color(0xFF1F2937),
                                        radius = r * 0.045f,
                                        center = Offset(
                                            c.x + cos(a).toFloat() * r * 0.21f,
                                            c.y + sin(a).toFloat() * r * 0.21f
                                        )
                                    )
                                }
                            }
                        }
                        HighResTrackArtwork(
                            track = track,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(sizeDp * 0.40f)
                                .clip(CircleShape)
                                .border(2.dp, Color(0xFFD9B98C).copy(alpha = 0.85f), CircleShape)
                        )
                    }

                    // Metallic shutter with stamped ridges on right edge
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .width(26.dp)
                            .height(116.dp)
                            .clip(RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFFD6D3D1), Color(0xFF8A8580), Color(0xFFC9C4BC))
                                )
                            )
                            .border(0.75.dp, Color.Black.copy(alpha = 0.35f), RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp))
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            for (i in 0 until 7) {
                                val y = size.height * (0.14f + i * 0.12f)
                                drawLine(
                                    Color.Black.copy(alpha = 0.30f),
                                    Offset(4f, y), Offset(size.width - 4f, y),
                                    strokeWidth = 2.4f, cap = StrokeCap.Round
                                )
                                drawLine(
                                    Color.White.copy(alpha = 0.45f),
                                    Offset(4f, y + 2.6f), Offset(size.width - 4f, y + 2.6f),
                                    strokeWidth = 1.4f, cap = StrokeCap.Round
                                )
                            }
                            // Slide arrow
                            val ay = size.height * 0.5f
                            drawLine(Color(0xFF292524), Offset(size.width * 0.30f, ay), Offset(size.width * 0.72f, ay), strokeWidth = 3f, cap = StrokeCap.Round)
                            drawLine(Color(0xFF292524), Offset(size.width * 0.56f, ay - 6f), Offset(size.width * 0.72f, ay), strokeWidth = 3f, cap = StrokeCap.Round)
                            drawLine(Color(0xFF292524), Offset(size.width * 0.56f, ay + 6f), Offset(size.width * 0.72f, ay), strokeWidth = 3f, cap = StrokeCap.Round)
                        }
                    }
                    // Write-protect tab, bottom-left
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(14.dp)
                            .size(width = 22.dp, height = 12.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color(0xFFE57373).copy(alpha = 0.85f))
                            .border(0.75.dp, Color.Black.copy(alpha = 0.3f), RoundedCornerShape(3.dp))
                    )
                    Text(
                        text = "MD  74",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = palette.onSurface.copy(alpha = 0.7f),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 40.dp, bottom = 14.dp)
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
                    onTopActionClick = onTopActionClick, onCycleRepeat = onCycleRepeat,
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

internal fun computeCassetteReelRadii(
    progress: Float,
    hubRadius: Float,
    maxPackRadius: Float
): Pair<Float, Float> {
    val clamped = progress.coerceIn(0f, 1f)
    val span = (maxPackRadius - hubRadius).coerceAtLeast(0f)
    val leftFrac = kotlin.math.sqrt((1f - clamped).coerceAtLeast(0f))
    val rightFrac = kotlin.math.sqrt(clamped)
    return (hubRadius + span * leftFrac) to (hubRadius + span * rightFrac)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawTapeReelHub(
    center: Offset,
    radius: Float,
    angleDeg: Float
) {
    drawCircle(Color(0xFFF5F3EE), radius = radius, center = center)
    drawCircle(Color(0xFF9E9B95), radius = radius, center = center, style = Stroke(width = 1.6f))
    drawCircle(Color(0xFF1A1717), radius = radius * 0.56f, center = center)
    drawCircle(Color(0xFFC0392B), radius = radius * 0.30f, center = center)
    drawCircle(Color(0xFFF5F3EE), radius = radius * 0.13f, center = center)
    rotate(degrees = angleDeg, pivot = center) {
        for (k in 0 until 6) {
            val a = Math.toRadians(k * 60.0)
            val sx = center.x + cos(a).toFloat() * (radius * 0.55f)
            val sy = center.y + sin(a).toFloat() * (radius * 0.55f)
            val ex = center.x + cos(a).toFloat() * (radius * 0.94f)
            val ey = center.y + sin(a).toFloat() * (radius * 0.94f)
            drawLine(Color(0xFF2B2624), Offset(sx, sy), Offset(ex, ey), strokeWidth = radius * 0.20f)
        }
    }
}

/**
 * Accumulates left/right cassette reel angles with differential speed:
 * omega proportional to 1/packRadius, counter-clockwise (negative) so
 * the tape visibly travels from the left pack to the right pack.
 * Updated every frame from the frame clock — no stepping.
 */
@Composable
private fun rememberCassetteReelAngles(
    isPlaying: Boolean,
    isBuffering: Boolean,
    leftPackRadius: Float,
    rightPackRadius: Float
): Pair<Float, Float> {
    var leftAngle by remember { mutableFloatStateOf(0f) }
    var rightAngle by remember { mutableFloatStateOf(0f) }
    val leftR by rememberUpdatedState(leftPackRadius)
    val rightR by rememberUpdatedState(rightPackRadius)
    LaunchedEffect(isPlaying, isBuffering) {
        if (!isPlaying || isBuffering) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos == 0L) {
                    lastNanos = frameNanos
                } else {
                    val deltaSec = ((frameNanos - lastNanos) / 1_000_000_000f)
                        .coerceIn(0f, 0.05f)
                    // Constant linear tape speed: fuller pack, slower turn.
                    leftAngle = (leftAngle - deltaSec * 15f / leftR.coerceAtLeast(0.05f)) % 360f
                    rightAngle = (rightAngle - deltaSec * 15f / rightR.coerceAtLeast(0.05f)) % 360f
                    lastNanos = frameNanos
                }
            }
        }
    }
    return leftAngle to rightAngle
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
                    val deltaSec = (elapsedNanos / 1_000_000_000f).coerceIn(0f, 0.05f)
                    phase = (phase + deltaSec * 2.2f) % 1f
                    lastNanos = frameNanos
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
                // Knurled edge ticks
                for (i in 0 until 24) {
                    val a = Math.toRadians(i * 15.0)
                    val r = size.minDimension / 2f
                    drawLine(
                        color = Color.Black.copy(alpha = 0.45f),
                        start = Offset(
                            center.x + cos(a).toFloat() * r * 0.86f,
                            center.y + sin(a).toFloat() * r * 0.86f
                        ),
                        end = Offset(
                            center.x + cos(a).toFloat() * r * 0.99f,
                            center.y + sin(a).toFloat() * r * 0.99f
                        ),
                        strokeWidth = 2f
                    )
                }
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color.White.copy(alpha = 0.35f), Color.Transparent),
                        center = Offset(center.x - size.minDimension * 0.18f, center.y - size.minDimension * 0.18f),
                        radius = size.minDimension * 0.42f
                    ),
                    radius = size.minDimension * 0.42f,
                    center = Offset(center.x - size.minDimension * 0.18f, center.y - size.minDimension * 0.18f)
                )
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
    onCycleRepeat: () -> Unit,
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
            Icon(modeIcon, contentDescription = if (isOnlineTrack) "Repeat mode" else "Shuffle mode", tint = if (modeActive) palette.accentSoft else palette.onSurfaceMuted, modifier = Modifier.size(21.dp))
        }
        // Offline the mode button is shuffle, so repeat gets its own
        // button; online the mode button already is repeat.
        if (!isOnlineTrack) {
            IconButton(
                onClick = onCycleRepeat,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("player_repeat_button")
            ) {
                Icon(
                    imageVector = if (playbackState.repeatMode == PlaybackRepeatMode.ONE) {
                        EnbeesIcons.RepeatOne
                    } else {
                        EnbeesIcons.Repeat
                    },
                    contentDescription = "Repeat mode",
                    tint = if (playbackState.repeatMode != PlaybackRepeatMode.OFF) {
                        palette.accentSoft
                    } else {
                        palette.onSurfaceMuted
                    },
                    modifier = Modifier.size(21.dp)
                )
            }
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
                EnbeesLoadingIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.4.dp, color = palette.bottomBg)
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
