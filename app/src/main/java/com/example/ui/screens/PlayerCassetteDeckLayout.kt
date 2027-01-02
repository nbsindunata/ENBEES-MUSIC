package com.example.ui.screens

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Paint
import android.graphics.Typeface
import android.os.BatteryManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.data.local.TrackEntity
import com.example.data.lyrics.LrcLine
import com.example.data.lyrics.LrcParser
import com.example.player.AudioOutputState
import com.example.ui.components.AlbumArtImage
import com.example.ui.components.EnbeesIcons
import com.example.ui.components.EnbeesLoadingIndicator
import com.example.ui.displayArtist
import com.example.ui.displayTitle
import com.example.ui.formatDurationClock
import com.example.ui.i18n.LocalAppStrings
import com.example.viewmodel.PlaybackRepeatMode
import com.example.viewmodel.PlaybackShuffleMode
import com.example.viewmodel.PlayerUiState
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.delay

private val DeckTealTop = Color(0xFF2A7D94)
private val DeckTealBottom = Color(0xFF174E61)
private val DeckInk = Color(0xFF0D2B30)
private val DeckCream = Color(0xFFF4F1E8)
private val DeckOrange = Color(0xFFF0A13C)
private val DeckLcd = Color(0xFFB9CBA6)
private val DeckLcdInk = Color(0xFF22301C)

/**
 * Vertical cassette deck (user-approved preview 2027-01-02): teal deck
 * body on the left, grey mechanical rail on the right. The cassette is
 * the original Enbees cassette turned vertical inside a clear mica
 * shell; tape packs transfer with real progress, both toothed white
 * hubs and the side rollers turn while playing. Arrangement studied
 * from the user reference, all drawing original.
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
    val strings = LocalAppStrings.current
    val progress = seekSliderValue.coerceIn(0f, 1f)
    val (topPackNorm, bottomPackNorm) = computeCassetteReelRadii(
        progress = progress,
        hubRadius = 0.30f,
        maxPackRadius = 0.50f
    )
    val (topReelAngle, bottomReelAngle) = rememberDeckReelAngles(
        isPlaying = playbackState.isPlaying,
        isBuffering = playbackState.isBuffering,
        topPackRadius = topPackNorm,
        bottomPackRadius = bottomPackNorm
    )
    val tapePhase = rememberDeckTapePhase(
        isPlaying = playbackState.isPlaying,
        isBuffering = playbackState.isBuffering
    )
    val batteryPercent = rememberDeckBatteryPercent()

    // Honest tape-position indicator: lossy sits at I, lossless at
    // CrO2, hi-res (over 16-bit or over 48 kHz) at MET.
    val tapePositionIndex = when {
        track.bitDepth > 16 || track.sampleRateHz > 48000 -> 2
        track.isLossless -> 1
        else -> 0
    }

    val nextTrack = remember(playbackState.queue, playbackState.currentIndex, playbackState.repeatMode) {
        val queue = playbackState.queue
        val idx = playbackState.currentIndex
        when {
            queue.isEmpty() -> null
            playbackState.repeatMode == PlaybackRepeatMode.ONE -> queue.getOrNull(idx)
            idx + 1 < queue.size -> queue[idx + 1]
            playbackState.repeatMode == PlaybackRepeatMode.ALL -> queue.firstOrNull()
            else -> null
        }
    }

    val activeLyricIdx = remember(parsedSynced, positionMs) {
        LrcParser.findActiveLineIndex(parsedSynced, positionMs)
    }
    val activeLyric = parsedSynced.getOrNull(activeLyricIdx)
        ?: parsedSynced.firstOrNull()
    val upcomingLyric = if (activeLyricIdx >= 0) {
        parsedSynced.getOrNull(activeLyricIdx + 1)
    } else {
        parsedSynced.getOrNull(1)
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(8.dp)
            .clip(RoundedCornerShape(22.dp))
            .shadow(18.dp, RoundedCornerShape(22.dp))
    ) {
        // ---- Teal deck body ----
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .background(Brush.linearGradient(listOf(DeckTealTop, DeckTealBottom)))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Enbees Deck",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clickable(onClick = onClose)
                        .testTag("now_playing_close")
                )
            }

            // Counter + tape position selector + battery lamp
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val counter = ((positionMs / 500L).coerceIn(0L, 9999L)).toString().padStart(4, '0')
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(Color(0xFF101114))
                            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(7.dp))
                    ) {
                        counter.forEachIndexed { i, digit ->
                            Text(
                                text = digit.toString(),
                                fontSize = 15.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                            if (i < 3) {
                                Box(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .height(24.dp)
                                        .background(Color.White.copy(alpha = 0.18f))
                                )
                            }
                        }
                    }
                    Text(
                        text = "COUNTER",
                        fontSize = 7.5.sp,
                        letterSpacing = 2.sp,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xFF101114))
                    ) {
                        val thumbW = 34.dp
                        val travel = (maxWidth - thumbW).coerceAtLeast(0.dp)
                        Box(
                            modifier = Modifier
                                .offset(x = travel * (tapePositionIndex / 2f))
                                .width(thumbW)
                                .height(12.dp)
                                .align(Alignment.CenterStart)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Brush.verticalGradient(listOf(Color(0xFFE8E8E8), Color(0xFF9A9A9A)))),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("||", fontSize = 7.sp, color = Color(0xFF333333))
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        listOf("I", "CrO₂", "MET", "BATT").forEachIndexed { i, label ->
                            Text(
                                text = label,
                                fontSize = 8.5.sp,
                                fontWeight = if (i == tapePositionIndex) FontWeight.Bold else FontWeight.Normal,
                                color = if (i == tapePositionIndex) Color(0xFFF0C56B) else Color.White.copy(alpha = 0.8f)
                            )
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val lowBattery = batteryPercent in 0..20
                    Box(
                        modifier = Modifier
                            .size(11.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        if (lowBattery) Color(0xFFFF8A7A) else Color(0xFF7A4A42),
                                        if (lowBattery) Color(0xFFC0392B) else Color(0xFF4A2A24)
                                    )
                                )
                            )
                    )
                    if (batteryPercent >= 0) {
                        Text(
                            text = "$batteryPercent%",
                            fontSize = 7.5.sp,
                            color = Color.White.copy(alpha = 0.8f)
                        )
                    }
                }
            }

            // ---- Clear mica cassette, turned vertical ----
            DeckCassetteShell(
                track = track,
                positionMs = positionMs,
                progress = progress,
                topPackNorm = topPackNorm,
                bottomPackNorm = bottomPackNorm,
                topReelAngle = topReelAngle,
                bottomReelAngle = bottomReelAngle,
                tapePhase = tapePhase,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clickable(onClick = onTogglePlayPause)
            )

            // ---- Lyrics box, its own box above next track ----
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF123A42), DeckInk)))
                    .clickable(onClick = onOpenLyrics)
                    .testTag("toggle_lyrics_view_button")
                    .padding(horizontal = 11.dp, vertical = 7.dp)
            ) {
                Text(
                    text = "♪ " + strings.deckLyricsLabel,
                    fontSize = 8.5.sp,
                    letterSpacing = 2.sp,
                    color = Color(0xFF8FD8DC),
                    maxLines = 1
                )
                Text(
                    text = activeLyric?.text?.takeIf { it.isNotBlank() } ?: fallbackLyricHint,
                    fontSize = 14.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = upcomingLyric?.text.orEmpty(),
                    fontSize = 11.5.sp,
                    lineHeight = 14.sp,
                    color = Color(0xFF9FC6CC),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // ---- Next track LCD ----
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFFC9D8B8), DeckLcd)))
                    .clickable(onClick = onOpenQueue)
                    .padding(horizontal = 11.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "▶ " + strings.deckNextTrackLabel,
                    fontSize = 8.5.sp,
                    letterSpacing = 2.sp,
                    color = DeckLcdInk.copy(alpha = 0.85f),
                    maxLines = 1
                )
                Text(
                    text = nextTrack?.displayTitle() ?: strings.deckQueueEndLabel,
                    fontSize = 14.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = DeckLcdInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Favorite and loop/shuffle stay on this row; the audio
            // pipeline inspector stays reachable through the gear
            // options sheet, so no feature is cut.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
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
                DeckMiniIcon(
                    icon = modeIcon,
                    description = if (isOnlineTrack) strings.repeatModeTitle else strings.libraryShuffle,
                    active = modeActive,
                    onClick = onTopActionClick
                )
                if (!isOnlineTrack) {
                    DeckMiniIcon(
                        icon = if (playbackState.repeatMode == PlaybackRepeatMode.ONE) EnbeesIcons.RepeatOne else EnbeesIcons.Repeat,
                        description = strings.repeatModeTitle,
                        active = playbackState.repeatMode != PlaybackRepeatMode.OFF,
                        onClick = onCycleRepeat,
                        testTag = "player_repeat_button"
                    )
                }
                DeckMiniIcon(
                    icon = if (track.isFavorite) EnbeesIcons.HeartFilled else EnbeesIcons.HeartOutline,
                    description = strings.smartFavoritesTitle,
                    active = track.isFavorite,
                    onClick = onToggleFavorite,
                    testTag = "now_playing_favorite_button"
                )
            }

            Text(
                text = strings.deckMotto,
                fontSize = 8.sp,
                letterSpacing = 2.sp,
                color = Color.White.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp)
            ) {
                val stepX = 22f
                val stepY = 14f
                var row = 0
                var y = stepY / 2f
                while (y < size.height) {
                    var x = stepX / 2f + if (row % 2 == 0) 0f else stepX / 2f
                    while (x < size.width) {
                        drawCircle(DeckInk.copy(alpha = 0.65f), radius = 2.6f, center = Offset(x, y))
                        x += stepX
                    }
                    y += stepY
                    row++
                }
            }
        }

        // ---- Grey mechanical rail ----
        DeckRail(
            playbackState = playbackState,
            positionMs = positionMs,
            progress = progress,
            volumeFraction = audioOutputState.volumeFraction.coerceIn(0f, 1f),
            stringsVolume = strings.deckVolumeLabel,
            onTogglePlayPause = onTogglePlayPause,
            onStop = {
                if (playbackState.isPlaying) onTogglePlayPause()
                onSeekDrag(0f)
                onSeekFinish()
            },
            onSkipPrevious = onSkipPrevious,
            onSkipNext = onSkipNext,
            onOpenQueue = onOpenQueue,
            onOpenSettings = onOpenOutputOptions,
            onSeekDrag = onSeekDrag,
            onSeekFinish = onSeekFinish,
            onVolumeChange = onVolumeChange
        )
    }
}

@Composable
private fun DeckMiniIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    active: Boolean,
    onClick: () -> Unit,
    testTag: String? = null
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (active) DeckOrange else Color.White.copy(alpha = 0.82f),
            modifier = Modifier.size(19.dp)
        )
    }
}

/**
 * Tangent point on a circle seen from an external point, choosing
 * the left-hand tangent so the tape runs from its guide roller
 * across the top of the upper pack (under the lower pack) and
 * wraps onto the left flank, following the red guide lines the
 * user drew. With d the centre-to-roller distance and r the pack
 * radius, the touch point sits at distance r squared over d from
 * the centre along the centre-to-roller axis, offset
 * perpendicular by r times sqrt(d squared minus r squared) over
 * d. The segment roller-to-touch-point then meets the circle at
 * exactly that one point and stays outside it everywhere else;
 * from there the tape follows the rim arc to the left quadrant.
 */
private fun deckTangentPoint(center: Offset, radius: Float, external: Offset): Offset {
    val dx = external.x - center.x
    val dy = external.y - center.y
    val d = sqrt(dx * dx + dy * dy)
    if (d <= radius || d == 0f) {
        // Roller inside the pack cannot happen with the deck
        // geometry; fall back to the rim point facing the roller.
        val scale = if (d == 0f) 0f else radius / d
        return Offset(center.x + dx * scale, center.y + dy * scale)
    }
    val ux = dx / d
    val uy = dy / d
    val along = radius * radius / d
    val aside = radius * sqrt(d * d - radius * radius) / d
    val baseX = center.x + ux * along
    val baseY = center.y + uy * along
    // Perpendicular offsets give the two tangent points; keep the
    // one further left, so the tape crosses over the top of the
    // upper pack and under the lower pack towards the left flank.
    val first = Offset(baseX - uy * aside, baseY + ux * aside)
    val second = Offset(baseX + uy * aside, baseY - ux * aside)
    return if (first.x <= second.x) first else second
}

@Composable
private fun DeckCassetteShell(
    track: TrackEntity,
    positionMs: Long,
    progress: Float,
    topPackNorm: Float,
    bottomPackNorm: Float,
    topReelAngle: Float,
    bottomReelAngle: Float,
    tapePhase: Float,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.40f),
                        Color.White.copy(alpha = 0.12f),
                        Color.White.copy(alpha = 0.26f),
                        Color.White.copy(alpha = 0.08f)
                    )
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
            .padding(8.dp)
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            // Vertical printed label: tan strip over dark title panel.
            Column(
                modifier = Modifier
                    .width(46.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(8.dp))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(Brush.verticalGradient(listOf(Color(0xFFE2B98C), Color(0xFFD9A877))))
                ) {
                    DeckVerticalText(
                        text = "A · ENBEES · " + formatDurationClock(positionMs) + " · " +
                            track.formatLabel.ifBlank { "STEREO" },
                        color = Color(0xFF2B1C10),
                        textSizePx = 30f,
                        bold = false,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(2f)
                        .background(Brush.verticalGradient(listOf(Color(0xFF123F47), DeckInk)))
                ) {
                    DeckVerticalText(
                        text = track.displayTitle() + "  ·  " + track.displayArtist(),
                        color = Color.White,
                        textSizePx = 36f,
                        bold = true,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            // Tape window with reels, rollers, head and mica on top.
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(9.dp))
            ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawRect(
                    brush = Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.04f)),
                        start = Offset.Zero,
                        end = Offset(w, h)
                    )
                )
                // Right guide channel where rollers and head live.
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = 0.28f)),
                        startX = w - 92f,
                        endX = w
                    ),
                    topLeft = Offset(w - 92f, h * 0.06f),
                    size = Size(92f, h * 0.88f)
                )
                drawLine(
                    Color.White.copy(alpha = 0.45f),
                    Offset(w - 92f, h * 0.06f),
                    Offset(w - 92f, h * 0.94f),
                    strokeWidth = 2f
                )

                val reelAreaRight = w - 92f
                val centerX = reelAreaRight / 2f
                val topCenter = Offset(centerX, h * 0.27f)
                val bottomCenter = Offset(centerX, h * 0.73f)
                val maxPackR = minOf(reelAreaRight, h * 0.42f) / 2f
                val hubR = maxPackR * 0.60f
                val topPackR = maxPackR * (topPackNorm / 0.50f)
                val bottomPackR = maxPackR * (bottomPackNorm / 0.50f)

                // Vertical tape path through the head, moving dashes.
                // Each diagonal run follows the red guide lines: a
                // true tangent from its guide roller centre to the
                // pack circle, touching the wound tape at exactly
                // one point over the top of the upper pack (under
                // the lower pack), then wrapping along the rim arc
                // to the left flank (upper-left quadrant on top,
                // lower-left below) without ever crossing the black
                // pack towards the hub. The radius follows the
                // transferring pack; when a pack is wound down past
                // the hub, the tape wraps the hub edge instead.
                val tapeX = w - 58f
                val topRoller = Offset(tapeX, h * 0.10f)
                val bottomRoller = Offset(tapeX, h * 0.90f)
                val topTapeR = maxOf(topPackR, hubR)
                val bottomTapeR = maxOf(bottomPackR, hubR)
                val topTangent = deckTangentPoint(
                    center = topCenter,
                    radius = topTapeR,
                    external = topRoller
                )
                val bottomTangent = deckTangentPoint(
                    center = bottomCenter,
                    radius = bottomTapeR,
                    external = bottomRoller
                )
                // Rim arc from the tangent point to the left flank:
                // target angle -135 degrees (upper-left) on top and
                // +135 degrees (lower-left) below, in canvas angles
                // where 0 points right and positive turns clockwise.
                fun Path.rimArcToLeftFlank(center: Offset, radius: Float, tangent: Offset, targetDeg: Float) {
                    val startDeg = Math.toDegrees(
                        atan2((tangent.y - center.y).toDouble(), (tangent.x - center.x).toDouble())
                    ).toFloat()
                    var sweep = targetDeg - startDeg
                    while (sweep > 180f) sweep -= 360f
                    while (sweep < -180f) sweep += 360f
                    val arcR = radius + 4f
                    arcTo(
                        rect = Rect(
                            left = center.x - arcR,
                            top = center.y - arcR,
                            right = center.x + arcR,
                            bottom = center.y + arcR
                        ),
                        startAngleDegrees = startDeg,
                        sweepAngleDegrees = sweep,
                        forceMoveTo = false
                    )
                }
                val tapePath = Path().apply {
                    // Start at the upper-left flank, wrap over the
                    // top rim to the tangent point, run straight to
                    // the top roller, down through the head to the
                    // bottom roller, straight to the lower tangent
                    // point, then wrap under the rim to the
                    // lower-left flank. The rim arcs are drawn in
                    // reverse on top so the whole path stays one
                    // continuous stroke for the moving dashes.
                    val topArcR = topTapeR + 4f
                    val topStartDeg = Math.toDegrees(
                        atan2((topTangent.y - topCenter.y).toDouble(), (topTangent.x - topCenter.x).toDouble())
                    ).toFloat()
                    var topSweep = -135f - topStartDeg
                    while (topSweep > 180f) topSweep -= 360f
                    while (topSweep < -180f) topSweep += 360f
                    arcTo(
                        rect = Rect(
                            left = topCenter.x - topArcR,
                            top = topCenter.y - topArcR,
                            right = topCenter.x + topArcR,
                            bottom = topCenter.y + topArcR
                        ),
                        startAngleDegrees = -135f,
                        sweepAngleDegrees = -topSweep,
                        forceMoveTo = true
                    )
                    lineTo(topRoller.x, topRoller.y)
                    lineTo(bottomRoller.x, bottomRoller.y)
                    lineTo(bottomTangent.x, bottomTangent.y)
                    rimArcToLeftFlank(bottomCenter, bottomTapeR, bottomTangent, 135f)
                }
                drawPath(tapePath, Color(0xFF17110B), style = Stroke(width = 7f, cap = StrokeCap.Round))
                drawPath(
                    tapePath,
                    Color(0xFF8A5A2E).copy(alpha = 0.75f),
                    style = Stroke(
                        width = 2.6f,
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(
                            intervals = floatArrayOf(12f, 16f),
                            phase = -tapePhase * 56f
                        )
                    )
                )

                // Black wound tape packs, transferring with progress.
                listOf(topCenter to topPackR, bottomCenter to bottomPackR).forEach { (center, packR) ->
                    if (packR > hubR + 2f) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(Color(0xFF26282E), Color(0xFF101114), Color(0xFF1D1F24)),
                                center = center,
                                radius = packR
                            ),
                            radius = packR,
                            center = center
                        )
                        var r = hubR + 5f
                        while (r < packR - 2f) {
                            drawCircle(
                                Color.Black.copy(alpha = 0.5f),
                                radius = r,
                                center = center,
                                style = Stroke(1.2f)
                            )
                            r += 5.5f
                        }
                    }
                }

                drawDeckToothedHub(topCenter, hubR, topReelAngle)
                drawDeckToothedHub(bottomCenter, hubR, bottomReelAngle)

                // Progress ticks between the reels.
                for (i in 0..4) {
                    val tx = centerX - 44f + i * 22f
                    drawLine(
                        color = if (i / 4f <= progress) DeckOrange else Color.White.copy(alpha = 0.55f),
                        start = Offset(tx, h * 0.485f),
                        end = Offset(tx, h * 0.515f),
                        strokeWidth = 3f,
                        cap = StrokeCap.Round
                    )
                }

                // Big white guide rollers and the head, right side.
                val rollerR = 40f
                listOf(topRoller, bottomRoller).forEach { pt ->
                    drawCircle(Color(0xFFB8B2A4), radius = rollerR, center = pt)
                    drawCircle(DeckCream, radius = rollerR * 0.88f, center = pt)
                    // Clockwise, same sense as the reels: tape
                    // leaves the upper pack, runs down the right
                    // side through the head to the lower pack, so
                    // the roller surface in contact with the tape
                    // travels with it. Canvas rotation is positive
                    // clockwise and tapePhase only increases.
                    rotate(degrees = tapePhase * 720f, pivot = pt) {
                        for (k in 0 until 3) {
                            val a = Math.toRadians(k * 120.0)
                            drawLine(
                                Color(0xFF8A8578),
                                Offset(pt.x, pt.y),
                                Offset(
                                    pt.x + cos(a).toFloat() * rollerR * 0.8f,
                                    pt.y + sin(a).toFloat() * rollerR * 0.8f
                                ),
                                strokeWidth = 6f,
                                cap = StrokeCap.Round
                            )
                        }
                    }
                    drawCircle(Color(0xFFD8D2C4), radius = rollerR * 0.30f, center = pt)
                    drawCircle(Color(0xFF8A8578), radius = rollerR * 0.12f, center = pt)
                }
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color(0xFF8A7A66), Color(0xFFC9BDA8), Color(0xFF8A7A66)),
                        startX = tapeX - 20f,
                        endX = tapeX + 20f
                    ),
                    topLeft = Offset(tapeX - 20f, h * 0.50f - 36f),
                    size = Size(40f, 72f),
                    cornerRadius = CornerRadius(7f, 7f)
                )

                // Mica layer on the very top: sparse vertical lines
                // plus a diagonal glass sheen over everything.
                val lineStep = w / 6f
                var lx = lineStep
                while (lx < w - 4f) {
                    drawLine(
                        Color.White.copy(alpha = 0.30f),
                        Offset(lx, 0f),
                        Offset(lx, h),
                        strokeWidth = 1.6f
                    )
                    lx += lineStep
                }
                val sheen = Path().apply {
                    moveTo(w * 0.10f, 0f)
                    lineTo(w * 0.34f, 0f)
                    lineTo(w * 0.10f, h)
                    lineTo(0f, h)
                    close()
                }
                drawPath(sheen, Color.White.copy(alpha = 0.10f))
                val sheen2 = Path().apply {
                    moveTo(w * 0.72f, 0f)
                    lineTo(w * 0.82f, 0f)
                    lineTo(w * 0.58f, h)
                    lineTo(w * 0.50f, h)
                    close()
                }
                drawPath(sheen2, Color.White.copy(alpha = 0.06f))

                // Small vertical print on the mica at the cassette
                // top edge, letter bottoms facing right so it reads
                // bottom to top.
                val specPaint = Paint().apply {
                    isAntiAlias = true
                    color = Color.White.copy(alpha = 0.92f).toArgb()
                    textSize = 21f
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                    setShadowLayer(3f, 0f, 1f, Color.Black.copy(alpha = 0.7f).toArgb())
                }
                val specTexts = listOf(
                    track.formatLabel.ifBlank { "AUDIO" }.uppercase(),
                    "POSITION",
                    if (track.bitDepth > 0) "${track.bitDepth}-BIT" else "16-BIT",
                    if (track.sampleRateHz > 0) {
                        val khz = track.sampleRateHz / 1000f
                        if (khz % 1f == 0f) "${khz.toInt()} KHZ" else "$khz KHZ"
                    } else {
                        "44.1 KHZ"
                    }
                )
                specTexts.forEachIndexed { i, label ->
                    // Top-aligned at the cassette top edge, clear of
                    // the wound pack: after the -90 degree turn the
                    // text runs upward from the anchor, so anchoring
                    // one text length below the top edge puts every
                    // label top flush near the rim.
                    val x = w - 112f - i * 34f
                    val labelLen = specPaint.measureText(label)
                    with(drawContext.canvas.nativeCanvas) {
                        save()
                        translate(x, 18f + labelLen)
                        rotate(-90f)
                        drawText(label, 0f, 0f, specPaint)
                        restore()
                    }
                }
            }
            // Track artwork as a small round label in the centre of
            // the lower reel hub, turning with the reel (same angle,
            // so it stops on pause and buffering). Geometry mirrors
            // the canvas above in pixels: hub radius is 0.60 of the
            // max pack radius, the label is about half the hub
            // diameter so the gear teeth and spokes stay visible.
            // AlbumArtImage with hideUnrevisedArtwork shows the real,
            // identity-revised cover and falls back to the Enbees
            // logo when the track has no artwork.
            val density = LocalDensity.current
            val windowWPx = with(density) { maxWidth.toPx() }
            val windowHPx = with(density) { maxHeight.toPx() }
            val reelAreaRightPx = windowWPx - 92f
            val maxPackRPx = minOf(reelAreaRightPx, windowHPx * 0.42f) / 2f
            val hubRPx = maxPackRPx * 0.60f
            val artDiameterPx = hubRPx * 1.02f
            val artCenterXPx = reelAreaRightPx / 2f
            val artCenterYPx = windowHPx * 0.73f
            AlbumArtImage(
                track = track,
                cornerRadius = 999.dp,
                artSizePx = 360,
                hideUnrevisedArtwork = true,
                modifier = Modifier
                    .offset(
                        x = with(density) { (artCenterXPx - artDiameterPx / 2f).toDp() },
                        y = with(density) { (artCenterYPx - artDiameterPx / 2f).toDp() }
                    )
                    .size(with(density) { artDiameterPx.toDp() })
                    .clip(CircleShape)
                    .border(1.5.dp, DeckCream.copy(alpha = 0.9f), CircleShape)
                    .graphicsLayer { rotationZ = bottomReelAngle }
            )
            // Mica lines pass over the label too, like the rest of
            // the cassette: redraw only the sparse vertical lines,
            // clipped to the label bounds.
            Canvas(modifier = Modifier.fillMaxSize()) {
                clipRect(
                    left = artCenterXPx - artDiameterPx / 2f,
                    top = artCenterYPx - artDiameterPx / 2f,
                    right = artCenterXPx + artDiameterPx / 2f,
                    bottom = artCenterYPx + artDiameterPx / 2f
                ) {
                    val lineStep = size.width / 6f
                    var lx = lineStep
                    while (lx < size.width - 4f) {
                        drawLine(
                            Color.White.copy(alpha = 0.30f),
                            Offset(lx, 0f),
                            Offset(lx, size.height),
                            strokeWidth = 1.6f
                        )
                        lx += lineStep
                    }
                }
            }
            }
        }
        // Phillips screws on the very top layer, above the mica
        // lines and sheen, the printed label, the tape packs and
        // path, the rollers and head, the spec print and the reel
        // artwork label: four corners plus one mid right, each
        // turned a different way like real screws. The zIndex pins
        // this canvas above every sibling in the shell, and the
        // inner rim line is drawn first so nothing crosses a screw.
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(10f)
        ) {
            drawRoundRect(
                color = Color.White.copy(alpha = 0.35f),
                topLeft = Offset(2f, 2f),
                size = Size(size.width - 4f, size.height - 4f),
                cornerRadius = CornerRadius(26f, 26f),
                style = Stroke(2f)
            )
            val inset = 16f
            val screws = listOf(
                Offset(inset, inset) to 0f,
                Offset(size.width - inset, inset) to 24f,
                Offset(inset, size.height - inset) to -18f,
                Offset(size.width - inset, size.height - inset) to 41f,
                Offset(size.width - inset, size.height / 2f) to 12f
            )
            screws.forEach { (pt, turn) -> drawDeckScrew(pt, 21f, turn) }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDeckScrew(
    center: Offset,
    radius: Float,
    turnDeg: Float
) {
    drawCircle(
        brush = Brush.radialGradient(
            listOf(Color(0xFF6A6E73), Color(0xFF17191D)),
            center = Offset(center.x - radius * 0.3f, center.y - radius * 0.3f),
            radius = radius * 1.4f
        ),
        radius = radius,
        center = center
    )
    rotate(degrees = turnDeg, pivot = center) {
        drawLine(
            Color(0xFF050607),
            Offset(center.x - radius * 0.62f, center.y),
            Offset(center.x + radius * 0.62f, center.y),
            strokeWidth = radius * 0.30f,
            cap = StrokeCap.Round
        )
        drawLine(
            Color(0xFF050607),
            Offset(center.x, center.y - radius * 0.62f),
            Offset(center.x, center.y + radius * 0.62f),
            strokeWidth = radius * 0.30f,
            cap = StrokeCap.Round
        )
    }
    drawCircle(
        Color.White.copy(alpha = 0.35f),
        radius = radius * 0.22f,
        center = Offset(center.x - radius * 0.38f, center.y - radius * 0.42f)
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDeckToothedHub(
    center: Offset,
    radius: Float,
    angleDeg: Float
) {
    drawCircle(Color(0xFFCFC9BA), radius = radius, center = center)
    drawCircle(DeckCream, radius = radius * 0.94f, center = center)
    rotate(degrees = angleDeg, pivot = center) {
        // Gear teeth around the white hub ring.
        for (k in 0 until 24) {
            val a = Math.toRadians(k * 15.0)
            val inner = radius * 0.72f
            val outer = radius * 0.92f
            drawLine(
                Color(0xFFB8B2A4),
                Offset(center.x + cos(a).toFloat() * inner, center.y + sin(a).toFloat() * inner),
                Offset(center.x + cos(a).toFloat() * outer, center.y + sin(a).toFloat() * outer),
                strokeWidth = radius * 0.09f,
                cap = StrokeCap.Round
            )
        }
        // Six drive spokes toward the spindle hole.
        for (k in 0 until 6) {
            val a = Math.toRadians(k * 60.0 + 30.0)
            drawLine(
                Color(0xFF8A8578),
                Offset(
                    center.x + cos(a).toFloat() * radius * 0.30f,
                    center.y + sin(a).toFloat() * radius * 0.30f
                ),
                Offset(
                    center.x + cos(a).toFloat() * radius * 0.66f,
                    center.y + sin(a).toFloat() * radius * 0.66f
                ),
                strokeWidth = radius * 0.13f,
                cap = StrokeCap.Round
            )
        }
    }
    drawCircle(Color(0xFFE9E4D8), radius = radius * 0.56f, center = center)
    drawCircle(Color(0xFFCFC9BA), radius = radius * 0.56f, center = center, style = Stroke(3f))
    drawCircle(Color(0xFF8A8578), radius = radius * 0.20f, center = center)
    drawCircle(Color(0xFF5A5548), radius = radius * 0.10f, center = center)
}

/** Vertical print reading bottom to top, letter bottoms on the right. */
@Composable
private fun DeckVerticalText(
    text: String,
    color: Color,
    textSizePx: Float,
    bold: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val paint = Paint().apply {
            isAntiAlias = true
            this.color = color.toArgb()
            textSize = textSizePx
            typeface = Typeface.create(
                Typeface.SANS_SERIF,
                if (bold) Typeface.BOLD else Typeface.NORMAL
            )
        }
        val maxLen = size.height - 28f
        var label = text
        while (label.length > 4 && paint.measureText(label) > maxLen) {
            label = label.dropLast(1)
        }
        if (label.length < text.length) label = label.dropLast(1).trimEnd() + "…"
        val textLen = paint.measureText(label)
        with(drawContext.canvas.nativeCanvas) {
            save()
            translate(size.width / 2f + textSizePx * 0.35f, size.height / 2f + textLen / 2f)
            rotate(-90f)
            drawText(label, 0f, 0f, paint)
            restore()
        }
    }
}

@Composable
private fun DeckRail(
    playbackState: PlayerUiState,
    positionMs: Long,
    progress: Float,
    volumeFraction: Float,
    stringsVolume: String,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenSettings: () -> Unit,
    onSeekDrag: (Float) -> Unit,
    onSeekFinish: () -> Unit,
    onVolumeChange: (Float) -> Unit
) {
    var showVolumePopup by remember { mutableStateOf(false) }
    var volumePopupValue by remember { mutableFloatStateOf(volumeFraction) }
    var lastKnownVolume by remember { mutableFloatStateOf(volumeFraction) }
    var sliderDragging by remember { mutableStateOf(false) }
    // Physical volume keys change the fraction outside the slider:
    // surface the same popup briefly, never a permanent percent.
    LaunchedEffect(volumeFraction) {
        if (kotlin.math.abs(volumeFraction - lastKnownVolume) > 0.001f) {
            lastKnownVolume = volumeFraction
            volumePopupValue = volumeFraction
            showVolumePopup = true
        }
    }
    LaunchedEffect(showVolumePopup, volumePopupValue) {
        if (showVolumePopup) {
            delay(1200L)
            if (!sliderDragging) showVolumePopup = false
        }
    }

    Box(
        modifier = Modifier
            .width(104.dp)
            .fillMaxHeight()
            .background(
                Brush.horizontalGradient(
                    listOf(Color(0xFF9FA3A8), Color(0xFFC2C6CA), Color(0xFF8F939A))
                )
            )
            .padding(start = 6.dp, end = 10.dp, top = 14.dp, bottom = 12.dp)
    ) {
        Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // Long vertical volume slider left of the buttons.
            Column(
                modifier = Modifier
                    .width(34.dp)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .width(26.dp)
                        .testTag("now_playing_volume_slider")
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                val frac = (1f - offset.y / size.height).coerceIn(0f, 1f)
                                volumePopupValue = frac
                                showVolumePopup = true
                                onVolumeChange(frac)
                            }
                        }
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragStart = { offset ->
                                    sliderDragging = true
                                    val frac = (1f - offset.y / size.height).coerceIn(0f, 1f)
                                    volumePopupValue = frac
                                    showVolumePopup = true
                                    onVolumeChange(frac)
                                },
                                onDragEnd = { sliderDragging = false },
                                onDragCancel = { sliderDragging = false }
                            ) { change, _ ->
                                change.consume()
                                val frac = (1f - change.position.y / size.height).coerceIn(0f, 1f)
                                volumePopupValue = frac
                                showVolumePopup = true
                                onVolumeChange(frac)
                            }
                        }
                ) {
                    val trackHeight = maxHeight
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .width(4.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color(0xFF2B2B2E))
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .width(4.dp)
                            .height(trackHeight * volumeFraction)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFFC65A1E), Color(0xFF8A3C10))
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .offset(y = trackHeight * (1f - volumeFraction) - 8.dp)
                            .width(28.dp)
                            .height(16.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Brush.verticalGradient(listOf(Color(0xFFE8E8E8), Color(0xFF9A9A9A))))
                            .shadow(3.dp, RoundedCornerShape(4.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("≡", fontSize = 9.sp, color = Color(0xFF555555))
                    }
                }
                Text(
                    text = stringsVolume,
                    fontSize = 6.5.sp,
                    letterSpacing = 0.8.sp,
                    color = Color(0xFF444444),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Visible,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Time capsule with circular seek ring.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            Brush.radialGradient(listOf(Color(0xFF2C2D31), Color(0xFF101114)))
                        )
                        .padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = formatDurationClock(positionMs),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1
                    )
                    DeckSeekRing(
                        progress = progress,
                        onSeekDrag = onSeekDrag,
                        onSeekFinish = onSeekFinish
                    )
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(DeckOrange)
                    )
                }
                DeckRailButton(
                    modifier = Modifier.weight(1f),
                    glowing = true,
                    testTag = "now_playing_play_pause",
                    onClick = onTogglePlayPause
                ) {
                    if (playbackState.isBuffering) {
                        EnbeesLoadingIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.4.dp,
                            color = Color(0xFFFFC95E)
                        )
                    } else {
                        Icon(
                            imageVector = if (playbackState.isPlaying) EnbeesIcons.Pause else EnbeesIcons.Play,
                            contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                            tint = Color(0xFFFFC95E),
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                DeckRailButton(modifier = Modifier.weight(1f), onClick = onStop) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color.White)
                    )
                }
                DeckRailButton(modifier = Modifier.weight(1f), onClick = onSkipPrevious) {
                    Icon(
                        imageVector = EnbeesIcons.SkipPrevious,
                        contentDescription = "Previous",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
                DeckRailButton(modifier = Modifier.weight(1f), onClick = onSkipNext) {
                    Icon(
                        imageVector = EnbeesIcons.SkipNext,
                        contentDescription = "Next",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
                DeckRailButton(
                    modifier = Modifier.weight(1f),
                    testTag = "now_playing_queue_button",
                    onClick = onOpenQueue
                ) {
                    Icon(
                        imageVector = EnbeesIcons.MusicNote,
                        contentDescription = "Queue",
                        tint = Color.White,
                        modifier = Modifier.size(27.dp)
                    )
                }
                DeckRailButton(modifier = Modifier.weight(1f), onClick = onOpenSettings) {
                    Icon(
                        imageVector = EnbeesIcons.Settings,
                        contentDescription = "Settings",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }

        if (showVolumePopup) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val popupY = (maxHeight * (1f - volumePopupValue)).coerceIn(0.dp, maxHeight - 34.dp)
                Box(
                    modifier = Modifier
                        .offset(x = (-38).dp, y = popupY)
                        .clip(RoundedCornerShape(9.dp))
                        .background(Color(0xFF101114))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "${(volumePopupValue * 100).roundToInt()}%",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFFFFC95E),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun DeckRailButton(
    modifier: Modifier = Modifier,
    glowing: Boolean = false,
    testTag: String? = null,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (glowing) {
                    Brush.radialGradient(listOf(Color(0xFFA8541C), Color(0xFF4A1C05)))
                } else {
                    Brush.verticalGradient(listOf(Color(0xFF26272B), Color(0xFF141518)))
                }
            )
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun DeckSeekRing(
    progress: Float,
    onSeekDrag: (Float) -> Unit,
    onSeekFinish: () -> Unit
) {
    val density = LocalDensity.current
    Canvas(
        modifier = Modifier
            // Perfect circle: width follows the capsule but never
            // exceeds 56dp, height locked to the same value by the
            // 1:1 aspect ratio, so the ring cannot stretch oval
            // when the rail squeezes it.
            .widthIn(max = 56.dp)
            .fillMaxWidth(0.78f)
            .aspectRatio(1f)
            .testTag("now_playing_seekbar")
            .pointerInput(Unit) {
                fun fractionAt(offset: Offset): Float {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    var frac = ((atan2(offset.y - cy, offset.x - cx) + Math.PI / 2) / (2 * Math.PI)).toFloat()
                    if (frac < 0f) frac += 1f
                    return frac.coerceIn(0f, 1f)
                }
                detectTapGestures { offset ->
                    onSeekDrag(fractionAt(offset))
                    onSeekFinish()
                }
            }
            .pointerInput(Unit) {
                fun fractionAt(offset: Offset): Float {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    var frac = ((atan2(offset.y - cy, offset.x - cx) + Math.PI / 2) / (2 * Math.PI)).toFloat()
                    if (frac < 0f) frac += 1f
                    return frac.coerceIn(0f, 1f)
                }
                detectDragGestures(
                    onDragStart = { offset -> onSeekDrag(fractionAt(offset)) },
                    onDragEnd = { onSeekFinish() },
                    onDragCancel = { onSeekFinish() }
                ) { change, _ ->
                    change.consume()
                    onSeekDrag(fractionAt(change.position))
                }
            }
    ) {
        val strokePx = with(density) { 5.dp.toPx() }
        val inset = strokePx / 2f + 2f
        // Diameter from the smaller side, centred, so the ring is
        // a true circle even if constraints ever squeeze the box.
        val diameter = minOf(size.width, size.height) - inset * 2
        val arcTopLeft = Offset(
            (size.width - diameter) / 2f,
            (size.height - diameter) / 2f
        )
        drawArc(
            color = Color(0xFFE8E8E8),
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = Size(diameter, diameter),
            style = Stroke(width = strokePx, cap = StrokeCap.Round)
        )
        drawArc(
            color = DeckOrange,
            startAngle = -90f,
            sweepAngle = 360f * progress,
            useCenter = false,
            topLeft = arcTopLeft,
            size = Size(diameter, diameter),
            style = Stroke(width = strokePx, cap = StrokeCap.Round)
        )
        drawCircle(Color(0xFF57C8DC), radius = 6f, center = center)
    }
}

@Composable
private fun rememberDeckBatteryPercent(): Int {
    val context = LocalContext.current
    var batteryPercent by remember { mutableIntStateOf(-1) }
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
    return batteryPercent
}

@Composable
private fun rememberDeckReelAngles(
    isPlaying: Boolean,
    isBuffering: Boolean,
    topPackRadius: Float,
    bottomPackRadius: Float
): Pair<Float, Float> {
    var topAngle by remember { mutableFloatStateOf(0f) }
    var bottomAngle by remember { mutableFloatStateOf(0f) }
    val topR = rememberUpdatedDeckFloat(topPackRadius)
    val bottomR = rememberUpdatedDeckFloat(bottomPackRadius)
    LaunchedEffect(isPlaying, isBuffering) {
        if (!isPlaying || isBuffering) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { frameNanos ->
                if (lastNanos == 0L) {
                    lastNanos = frameNanos
                } else {
                    val deltaSec = ((frameNanos - lastNanos) / 1_000_000_000f)
                        .coerceIn(0f, 0.05f)
                    // Tape runs top to bottom on the right side, so
                    // both hubs turn clockwise, fuller pack slower.
                    topAngle = (topAngle + deltaSec * 15f / topR.value.coerceAtLeast(0.05f)) % 360f
                    bottomAngle = (bottomAngle + deltaSec * 15f / bottomR.value.coerceAtLeast(0.05f)) % 360f
                    lastNanos = frameNanos
                }
            }
        }
    }
    return topAngle to bottomAngle
}

@Composable
private fun rememberUpdatedDeckFloat(value: Float): androidx.compose.runtime.State<Float> {
    return androidx.compose.runtime.rememberUpdatedState(value)
}

@Composable
private fun rememberDeckTapePhase(isPlaying: Boolean, isBuffering: Boolean): Float {
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying, isBuffering) {
        if (!isPlaying || isBuffering) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { frameNanos ->
                if (lastNanos == 0L) {
                    lastNanos = frameNanos
                } else {
                    val deltaSec = ((frameNanos - lastNanos) / 1_000_000_000f)
                        .coerceIn(0f, 0.05f)
                    phase = (phase + deltaSec * 2.2f) % 1f
                    lastNanos = frameNanos
                }
            }
        }
    }
    return phase
}
