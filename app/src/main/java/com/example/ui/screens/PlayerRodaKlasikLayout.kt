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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Layout #11: Roda Klasik — a white classic click-wheel player, drawn in
 * original Enbees code from the user's reference mood (no copied assets).
 * The wheel really turns and only steps the volume; seeking is done by
 * dragging the blue progress bar inside the screen box. Centre button
 * is play/pause, left/right of the ring are previous/next, MENU on top
 * opens the layout picker. Pairs naturally with the Putih Bersih theme,
 * but the white body stays physical in every theme.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    onCycleRepeat: () -> Unit,
    onSeekDrag: (Float) -> Unit,
    onSeekFinish: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onOpenOutputOptions: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenLayoutPicker: () -> Unit,
    aodEnabled: Boolean = false,
    onOpenAod: () -> Unit = {}
) {
    val bodyWhite = Color(0xFFF7F7F4)
    val bodyEdge = Color(0xFFD8D8D2)
    val ink = Color(0xFF22221F)
    val inkMuted = Color(0xFF6E6E66)

    var wheelVolume by remember(track.uriString) {
        mutableFloatStateOf(audioOutputState.volumeFraction.coerceIn(0f, 1f))
    }
    var wheelDragging by remember { mutableStateOf(false) }

    // The VOLUME chip must follow the real media volume live: hardware
    // keys and the bottom-deck slider change it outside the wheel, so the
    // displayed value comes from audioOutputState, not the wheel's local
    // stepping value. While the wheel itself is turning, its local value
    // leads (system volume is quantised and reported back with lag); on
    // release it resyncs to the actual volume.
    val liveVolume = audioOutputState.volumeFraction.coerceIn(0f, 1f)
    LaunchedEffect(liveVolume, wheelDragging) {
        if (!wheelDragging) wheelVolume = liveVolume
    }
    val displayedVolume = if (wheelDragging) wheelVolume else liveVolume

    // Live phone battery for the screen's battery indicator.
    val context = LocalContext.current
    var batteryPercent by remember { mutableStateOf(-1) }
    DisposableEffect(context) {
        fun readBattery(intent: Intent?) {
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            batteryPercent = if (level >= 0 && scale > 0) {
                (level * 100 / scale).coerceIn(0, 100)
            } else {
                -1
            }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                readBattery(intent)
            }
        }
        val sticky = context.registerReceiver(
            receiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        readBattery(sticky)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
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
                    // --- Screen: classic Now Playing box (user's reference) ---
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFFFFFFFF), Color(0xFFF2F2EC))
                                )
                            )
                            .border(2.dp, Color(0xFF1A1A18), RoundedCornerShape(6.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .testTag("player_roda_klasik_screen")
                    ) {
                        // Top bar: play glyph, Now Playing, live battery.
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (playbackState.isPlaying) {
                                    EnbeesIcons.Pause
                                } else {
                                    EnbeesIcons.Play
                                },
                                contentDescription = null,
                                tint = ink,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.size(6.dp))
                            Text(
                                text = "Now Playing",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.SansSerif
                                ),
                                color = ink,
                                modifier = Modifier.weight(1f)
                            )
                            if (aodEnabled) {
                                // Inside the white screen box so it is
                                // never clipped by the body corner.
                                Icon(
                                    imageVector = Icons.Outlined.Album,
                                    contentDescription = "Always on Display",
                                    tint = inkMuted,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable(onClick = onOpenAod)
                                        .testTag("player_open_aod_button")
                                )
                                Spacer(Modifier.size(8.dp))
                            }
                            Icon(
                                imageVector = if (track.isFavorite) {
                                    EnbeesIcons.HeartFilled
                                } else {
                                    EnbeesIcons.HeartOutline
                                },
                                contentDescription = "Favorite",
                                tint = if (track.isFavorite) Color(0xFFC0392B) else inkMuted,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clickable(onClick = onToggleFavorite)
                                    .testTag("now_playing_favorite_button")
                            )
                            Spacer(Modifier.size(8.dp))
                            if (batteryPercent >= 0) {
                                Text(
                                    text = "$batteryPercent%",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace
                                    ),
                                    color = inkMuted
                                )
                                Spacer(Modifier.size(4.dp))
                            }
                            // Battery outline with live fill level.
                            Box(
                                modifier = Modifier
                                    .size(width = 26.dp, height = 12.dp)
                                    .border(1.dp, inkMuted, RoundedCornerShape(3.dp))
                                    .padding(1.5.dp)
                                    .testTag("player_roda_klasik_battery")
                            ) {
                                if (batteryPercent > 0) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(batteryPercent / 100f)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(
                                                if (batteryPercent <= 15) {
                                                    Color(0xFFC0392B)
                                                } else {
                                                    Color(0xFF3E7C59)
                                                }
                                            )
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            // Artwork left, with its glossy reflection below.
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    modifier = Modifier
                                        .size(96.dp)
                                        .shadow(4.dp, RoundedCornerShape(4.dp))
                                        .clip(RoundedCornerShape(4.dp))
                                        .border(1.dp, Color(0xFFC9CDC2), RoundedCornerShape(4.dp))
                                        .clickable(onClick = onTogglePlayPause)
                                ) {
                                    HighResTrackArtwork(
                                        track = track,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(width = 96.dp, height = 30.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                ) {
                                    HighResTrackArtwork(
                                        track = track,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(96.dp)
                                            .graphicsLayer {
                                                scaleY = -1f
                                                alpha = 0.35f
                                            }
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(
                                                        Color.Transparent,
                                                        Color(0xFFF2F2EC)
                                                    )
                                                )
                                            )
                                    )
                                }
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
                                Spacer(Modifier.height(2.dp))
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
                                if (track.album.isNotBlank()) {
                                    Text(
                                        text = track.album.trim(),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily.SansSerif
                                        ),
                                        color = inkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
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
                        Spacer(Modifier.height(10.dp))
                        // Blue seekbar with knob, classic screen style.
                        // Draggable: onSeekDrag previews the position
                        // (PlayerScreen feeds it back through
                        // seekSliderValue/positionMs, so the clocks and
                        // lyric line follow the finger) and
                        // onSeekFinish commits the seek on release.
                        Slider(
                            value = seekSliderValue.coerceIn(0f, 1f),
                            onValueChange = onSeekDrag,
                            onValueChangeFinished = onSeekFinish,
                            enabled = durationMs > 0L,
                            colors = SliderDefaults.colors(
                                thumbColor = Color.Transparent,
                                activeTrackColor = Color(0xFF2F6BDE),
                                inactiveTrackColor = Color(0xFFD8DCE2),
                                disabledThumbColor = Color.Transparent,
                                disabledActiveTrackColor = Color(0xFF2F6BDE),
                                disabledInactiveTrackColor = Color(0xFFD8DCE2)
                            ),
                            thumb = {
                                Box(
                                    modifier = Modifier
                                        .size(13.dp)
                                        .shadow(2.dp, CircleShape)
                                        .clip(CircleShape)
                                        .background(Color.White)
                                        .border(1.dp, Color(0xFFB9C4D6), CircleShape)
                                )
                            },
                            track = { sliderState ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(Color(0xFFD8DCE2)),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(
                                                sliderState.value.coerceIn(0f, 1f)
                                            )
                                            .height(5.dp)
                                            .background(
                                                Brush.horizontalGradient(
                                                    listOf(
                                                        Color(0xFF5B8DEF),
                                                        Color(0xFF2F6BDE)
                                                    )
                                                )
                                            )
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(26.dp)
                                .testTag("player_roda_klasik_seekbar")
                        )
                        Spacer(Modifier.height(4.dp))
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
                                    accentSoft = Color(0xFF2F6BDE)
                                ),
                                fallbackHint = fallbackLyricHint,
                                onClick = onOpenLyrics
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // --- Volume chip: the wheel only controls volume ---
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xFFE4E4DE))
                            .border(1.dp, bodyEdge, RoundedCornerShape(999.dp))
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .testTag("player_roda_klasik_volume_chip"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "VOLUME",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = 1.5.sp
                            ),
                            color = ink
                        )
                        Text(
                            text = "${(displayedVolume * 100f).roundToInt()}%",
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
                            .pointerInput(track.uriString) {
                                var lastAngle: Float? = null
                                var accumulated = 0f
                                detectDragGestures(
                                    onDragStart = { offset ->
                                        wheelDragging = true
                                        lastAngle = wheelAngleDegrees(
                                            offset,
                                            size.width / 2f,
                                            size.height / 2f
                                        )
                                        accumulated = 0f
                                    },
                                    onDragEnd = {
                                        wheelDragging = false
                                        lastAngle = null
                                    },
                                    onDragCancel = {
                                        wheelDragging = false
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
                                                wheelVolume =
                                                    (wheelVolume + 0.04f).coerceIn(0f, 1f)
                                                onVolumeChange(wheelVolume)
                                            }
                                            while (accumulated <= -12f) {
                                                accumulated += 12f
                                                wheelVolume =
                                                    (wheelVolume - 0.04f).coerceIn(0f, 1f)
                                                onVolumeChange(wheelVolume)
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
                        // Bottom glyph zone: repeat always lives here so
                        // loop works online and offline, with honest
                        // icon (RepeatOne) and active tint. Shuffle only
                        // exists offline and sits bottom-left of it.
                        val repeatActive = playbackState.repeatMode != PlaybackRepeatMode.OFF
                        val repeatIcon = if (playbackState.repeatMode == PlaybackRepeatMode.ONE) {
                            EnbeesIcons.RepeatOne
                        } else {
                            EnbeesIcons.Repeat
                        }
                        val repeatTint = if (repeatActive) Color(0xFF2F6BDE) else inkMuted
                        if (isOnlineTrack) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = wheelSize * 0.02f)
                                    .size(44.dp)
                                    .clickable(onClick = onCycleRepeat)
                                    .testTag("player_roda_klasik_repeat"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = repeatIcon,
                                    contentDescription = "Repeat mode",
                                    tint = repeatTint,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        } else {
                            val shuffleActive =
                                playbackState.shuffleMode != PlaybackShuffleMode.NORMAL
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(
                                        start = wheelSize * 0.17f,
                                        bottom = wheelSize * 0.055f
                                    )
                                    .size(44.dp)
                                    .clickable(onClick = onTopActionClick)
                                    .testTag("player_roda_klasik_shuffle"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (playbackState.shuffleMode == PlaybackShuffleMode.SMART_SHUFFLE) {
                                        EnbeesIcons.SmartShuffle
                                    } else {
                                        EnbeesIcons.Shuffle
                                    },
                                    contentDescription = "Shuffle mode",
                                    tint = if (shuffleActive) Color(0xFF2F6BDE) else inkMuted,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(
                                        end = wheelSize * 0.17f,
                                        bottom = wheelSize * 0.055f
                                    )
                                    .size(44.dp)
                                    .clickable(onClick = onCycleRepeat)
                                    .testTag("player_roda_klasik_repeat"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = repeatIcon,
                                    contentDescription = "Repeat mode",
                                    tint = repeatTint,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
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
            onOpenQueue = onOpenQueue,
            showSpecAndSeek = false
        )
    }
}

private fun wheelAngleDegrees(position: Offset, centerX: Float, centerY: Float): Float {
    return (atan2(position.y - centerY, position.x - centerX) * 180.0 / PI).toFloat()
}
