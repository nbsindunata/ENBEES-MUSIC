package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.example.viewmodel.PlayerUiState
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Layout #11: Roda Klasik — a white classic click-wheel player, drawn in
 * original Enbees code from the user's reference mood (no copied assets).
 * The wheel really turns: rotating it steps the volume, or scrubs the
 * track in SEEK mode (tap the VOLUME/SEEK chip to switch). Centre button
 * is play/pause, left/right of the ring are previous/next, MENU on top
 * opens the layout picker. Pairs naturally with the Putih Bersih theme,
 * but the white body stays physical in every theme.
 */
@Composable
fun RodaKlasikPlayerLayout(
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
    onOpenQueue: () -> Unit,
    onOpenLayoutPicker: () -> Unit
) {
    val bodyWhite = Color(0xFFF7F7F4)
    val bodyEdge = Color(0xFFD8D8D2)
    val ink = Color(0xFF22221F)
    val inkMuted = Color(0xFF6E6E66)
    val screenBg = Color(0xFFEFF2EC)

    var seekMode by remember { mutableStateOf(false) }
    var wheelVolume by remember(track.uriString) {
        mutableFloatStateOf(audioOutputState.volumeFraction.coerceIn(0f, 1f))
    }
    var wheelSeek by remember(track.uriString) {
        mutableFloatStateOf(seekSliderValue.coerceIn(0f, 1f))
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Simple close handle in the classic body's own language.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClose)
                .testTag("now_playing_close")
                .padding(top = 10.dp, bottom = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(width = 44.dp, height = 5.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(palette.onSurfaceMuted.copy(alpha = 0.45f))
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 430.dp),
                contentAlignment = Alignment.Center
            ) {
                val bodyHeight = maxHeight
                val wheelSize = minOf(maxWidth * 0.74f, bodyHeight * 0.46f, 308.dp)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .shadow(24.dp, RoundedCornerShape(36.dp))
                        .clip(RoundedCornerShape(36.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFFFCFCFA), bodyWhite, Color(0xFFEDEDE8))
                            )
                        )
                        .border(1.dp, bodyEdge, RoundedCornerShape(36.dp))
                        .padding(horizontal = 22.dp, vertical = 20.dp)
                        .testTag("player_roda_klasik_body"),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // --- Screen ---
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(screenBg)
                            .border(1.dp, Color(0xFFC9CDC2), RoundedCornerShape(14.dp))
                            .padding(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "ENBEES",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    letterSpacing = 2.sp
                                ),
                                color = inkMuted,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = if (track.isFavorite) {
                                    EnbeesIcons.HeartFilled
                                } else {
                                    EnbeesIcons.HeartOutline
                                },
                                contentDescription = "Favorite",
                                tint = if (track.isFavorite) Color(0xFFC0392B) else inkMuted,
                                modifier = Modifier
                                    .size(20.dp)
                                    .clickable(onClick = onToggleFavorite)
                                    .testTag("now_playing_favorite_button")
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(92.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(1.dp, Color(0xFFC9CDC2), RoundedCornerShape(8.dp))
                                    .clickable(onClick = onTogglePlayPause)
                            ) {
                                HighResTrackArtwork(
                                    track = track,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.displayTitle(),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = 17.sp,
                                        lineHeight = 21.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.SansSerif
                                    ),
                                    color = ink,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = track.displayArtist(),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 13.sp,
                                        fontFamily = FontFamily.SansSerif
                                    ),
                                    color = inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = audioSpecLine,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 9.5.sp,
                                        fontFamily = FontFamily.Monospace
                                    ),
                                    color = inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable(onClick = onOpenPipeline)
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        // Progress line, classic thin bar.
                        val progress = if (seekMode) {
                            wheelSeek
                        } else if (durationMs > 0L) {
                            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0xFFD5DAD0))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progress)
                                    .height(4.dp)
                                    .background(Color(0xFF3E7C59))
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = formatDurationClock(positionMs),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace
                                ),
                                color = inkMuted,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "-${formatDurationClock((durationMs - positionMs).coerceAtLeast(0L))}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace
                                ),
                                color = inkMuted
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenLyrics)
                        ) {
                            SingleLineKaraokePreview(
                                parsedSynced = parsedSynced,
                                positionMs = positionMs,
                                palette = palette.copy(
                                    onSurface = ink,
                                    onSurfaceMuted = inkMuted,
                                    accentSoft = Color(0xFF3E7C59)
                                ),
                                fallbackHint = fallbackLyricHint,
                                onClick = onOpenLyrics
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // --- Mode chip: what the wheel controls ---
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xFFE4E4DE))
                            .border(1.dp, bodyEdge, RoundedCornerShape(999.dp))
                            .clickable { seekMode = !seekMode }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .testTag("player_roda_klasik_mode_chip"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (seekMode) "SEEK" else "VOLUME",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = 1.5.sp
                            ),
                            color = ink
                        )
                        Text(
                            text = if (seekMode) {
                                formatDurationClock((wheelSeek * durationMs).toLong())
                            } else {
                                "${(wheelVolume * 100f).roundToInt()}%"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            ),
                            color = inkMuted
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    // --- Click wheel ---
                    Box(
                        modifier = Modifier
                            .size(wheelSize)
                            .shadow(10.dp, CircleShape)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(Color(0xFFF2F2EE), Color(0xFFE3E3DD), Color(0xFFD4D4CC))
                                )
                            )
                            .border(1.dp, bodyEdge, CircleShape)
                            .pointerInput(seekMode, track.uriString) {
                                var lastAngle: Float? = null
                                var accumulated = 0f
                                detectDragGestures(
                                    onDragStart = { offset ->
                                        lastAngle = wheelAngleDegrees(
                                            offset,
                                            size.width / 2f,
                                            size.height / 2f
                                        )
                                        accumulated = 0f
                                        if (seekMode) {
                                            wheelSeek = seekSliderValue.coerceIn(0f, 1f)
                                        }
                                    },
                                    onDragEnd = {
                                        if (seekMode) onSeekFinish()
                                        lastAngle = null
                                    },
                                    onDragCancel = {
                                        if (seekMode) onSeekFinish()
                                        lastAngle = null
                                    },
                                    onDrag = { change, _ ->
                                        val angle = wheelAngleDegrees(
                                            change.position,
                                            size.width / 2f,
                                            size.height / 2f
                                        )
                                        val previous = lastAngle
                                        if (previous != null) {
                                            var delta = angle - previous
                                            if (delta > 180f) delta -= 360f
                                            if (delta < -180f) delta += 360f
                                            accumulated += delta
                                            // One step per 12 degrees of turn,
                                            // clockwise increases.
                                            while (accumulated >= 12f) {
                                                accumulated -= 12f
                                                if (seekMode) {
                                                    wheelSeek = (wheelSeek + 0.01f).coerceIn(0f, 1f)
                                                    onSeekDrag(wheelSeek)
                                                } else {
                                                    wheelVolume = (wheelVolume + 0.04f).coerceIn(0f, 1f)
                                                    onVolumeChange(wheelVolume)
                                                }
                                            }
                                            while (accumulated <= -12f) {
                                                accumulated += 12f
                                                if (seekMode) {
                                                    wheelSeek = (wheelSeek - 0.01f).coerceIn(0f, 1f)
                                                    onSeekDrag(wheelSeek)
                                                } else {
                                                    wheelVolume = (wheelVolume - 0.04f).coerceIn(0f, 1f)
                                                    onVolumeChange(wheelVolume)
                                                }
                                            }
                                        }
                                        lastAngle = angle
                                        change.consume()
                                    }
                                )
                            }
                            .testTag("player_roda_klasik_wheel"),
                        contentAlignment = Alignment.Center
                    ) {
                        // Tick dots around the ring so the turn reads physically.
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val radius = size.minDimension / 2f - 10.dp.toPx()
                            repeat(36) { index ->
                                val a = index * (2.0 * PI / 36.0)
                                drawCircle(
                                    color = Color(0xFFB9B9B0),
                                    radius = if (index % 9 == 0) 2.6f else 1.6f,
                                    center = Offset(
                                        center.x + (cos(a) * radius).toFloat(),
                                        center.y + (sin(a) * radius).toFloat()
                                    )
                                )
                            }
                        }
                        // MENU (top): layout picker.
                        Text(
                            text = "MENU",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.SansSerif,
                                letterSpacing = 2.sp
                            ),
                            color = inkMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = wheelSize * 0.055f)
                                .clickable(onClick = onOpenLayoutPicker)
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .testTag("player_roda_klasik_menu")
                        )
                        // Previous (left) / Next (right).
                        Icon(
                            imageVector = EnbeesIcons.SkipPrevious,
                            contentDescription = "Previous",
                            tint = inkMuted,
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = wheelSize * 0.045f)
                                .size(30.dp)
                                .clickable(onClick = onSkipPrevious)
                                .padding(4.dp)
                                .testTag("player_roda_klasik_previous")
                        )
                        Icon(
                            imageVector = EnbeesIcons.SkipNext,
                            contentDescription = "Next",
                            tint = inkMuted,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = wheelSize * 0.045f)
                                .size(30.dp)
                                .clickable(onClick = onSkipNext)
                                .padding(4.dp)
                                .testTag("player_roda_klasik_next")
                        )
                        // Shuffle/repeat hint (bottom), classic play glyph zone
                        // is the centre button in this layout.
                        Icon(
                            imageVector = if (isOnlineTrack) {
                                EnbeesIcons.Repeat
                            } else {
                                EnbeesIcons.Shuffle
                            },
                            contentDescription = if (isOnlineTrack) "Repeat" else "Shuffle",
                            tint = inkMuted,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = wheelSize * 0.045f)
                                .size(22.dp)
                                .clickable(onClick = onTopActionClick)
                                .padding(3.dp)
                        )
                        // Centre button: play/pause.
                        Box(
                            modifier = Modifier
                                .size(wheelSize * 0.40f)
                                .shadow(6.dp, CircleShape)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        listOf(Color(0xFFFFFFFF), Color(0xFFECECE6))
                                    )
                                )
                                .border(1.dp, bodyEdge, CircleShape)
                                .clickable(onClick = onTogglePlayPause)
                                .testTag("player_roda_klasik_play_pause"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (playbackState.isPlaying) {
                                    EnbeesIcons.Pause
                                } else {
                                    EnbeesIcons.Play
                                },
                                contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                                tint = ink,
                                modifier = Modifier.size(wheelSize * 0.16f)
                            )
                        }
                    }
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

private fun wheelAngleDegrees(position: Offset, centerX: Float, centerY: Float): Float {
    return (atan2(position.y - centerY, position.x - centerX) * 180.0 / PI).toFloat()
}
