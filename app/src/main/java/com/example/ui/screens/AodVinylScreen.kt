package com.example.ui.screens

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.TrackEntity
import com.example.ui.components.AlbumArtImage
import com.example.ui.components.EnbeesIcons
import com.example.ui.displayArtist
import com.example.ui.displayTitle
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

enum class AodVinylStyle(
    val key: String,
    val labelId: String,
    val labelEn: String
) {
    VINYL_SILHOUETTE(
        key = "VINYL_SILHOUETTE",
        labelId = "Siluet Vinyl",
        labelEn = "Vinyl Silhouette"
    ),
    VINYL_GROOVE(
        key = "VINYL_GROOVE",
        labelId = "Vinyl Garis Halus",
        labelEn = "Outlined Vinyl"
    ),
    VINYL_ARTWORK(
        key = "VINYL_ARTWORK",
        labelId = "Vinyl Sampul Redup",
        labelEn = "Dimmed Artwork Vinyl"
    );

    companion object {
        fun fromKey(key: String?): AodVinylStyle =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: VINYL_SILHOUETTE
    }
}

/**
 * Pure-black OLED Always on Display (AOD) overlay with burn-in pixel shift,
 * dimmed brightness, FLAG_KEEP_SCREEN_ON, live clock, and selectable spinning vinyl silhouette.
 */
@Composable
fun AodVinylScreen(
    track: TrackEntity?,
    isPlaying: Boolean,
    styleKey: String,
    isIndonesian: Boolean,
    onTogglePlayPause: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val style = remember(styleKey) { AodVinylStyle.fromKey(styleKey) }

    BackHandler(onBack = onDismiss)

    // Keep screen awake & gently dim brightness while AOD is active, restoring previous window state on exit
    DisposableEffect(context) {
        val activity = context as? Activity
        val window = activity?.window
        val previousBrightness = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window?.let { w ->
            val lp = w.attributes
            lp.screenBrightness = 0.08f
            w.attributes = lp
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window?.let { w ->
                val lp = w.attributes
                lp.screenBrightness = previousBrightness
                w.attributes = lp
            }
        }
    }

    var currentTimeMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            currentTimeMs = System.currentTimeMillis()
            delay(15_000L)
        }
    }

    // Subtle slow pixel drift for OLED burn-in protection
    val driftTransition = rememberInfiniteTransition(label = "aod_burnin_drift")
    val driftAngle by driftTransition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 120_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "aod_drift_angle"
    )
    val driftX = (cos(driftAngle) * 14f).roundToInt()
    val driftY = (sin(driftAngle) * 18f).roundToInt()

    val spinAngle = if (isPlaying) {
        val spinTransition = rememberInfiniteTransition(label = "aod_vinyl_spin")
        val deg by spinTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 9_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "aod_vinyl_deg"
        )
        deg
    } else {
        0f
    }

    var showWakeHint by remember { mutableStateOf(false) }
    LaunchedEffect(showWakeHint) {
        if (showWakeHint) {
            delay(2500L)
            showWakeHint = false
        }
    }

    val clockText = remember(currentTimeMs) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(currentTimeMs))
    }
    val dateText = remember(currentTimeMs, isIndonesian) {
        val locale = if (isIndonesian) Locale("id", "ID") else Locale.getDefault()
        SimpleDateFormat("EEE, d MMM", locale).format(Date(currentTimeMs))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { onDismiss() },
                    onTap = { showWakeHint = true }
                )
            }
            .testTag("aod_vinyl_screen"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .offset { IntOffset(driftX, driftY) }
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Minimal OLED clock
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = clockText,
                    fontSize = 54.sp,
                    fontWeight = FontWeight.Light,
                    fontFamily = FontFamily.Monospace,
                    color = Color.White.copy(alpha = 0.72f),
                    letterSpacing = 2.sp
                )
                Text(
                    text = dateText,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.40f)
                )
            }

            // Spinning vinyl silhouette / icon selectable in Settings
            AodVinylIconVisual(
                style = style,
                track = track,
                spinAngle = spinAngle,
                modifier = Modifier
                    .size(168.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onTogglePlayPause
                    )
            )

            // Dimmed song info
            if (track != null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = track.displayTitle(),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                        color = Color.White.copy(alpha = 0.68f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = track.displayArtist(),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.42f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("aod_play_pause_button")
                ) {
                    Icon(
                        imageVector = if (isPlaying) EnbeesIcons.Pause else EnbeesIcons.Play,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = Color.White.copy(alpha = 0.56f),
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }

        // Subtle wake / exit pill at bottom
        Surface(
            onClick = onDismiss,
            shape = RoundedCornerShape(50),
            color = Color.White.copy(alpha = if (showWakeHint) 0.14f else 0.05f),
            border = BorderStroke(0.75.dp, Color.White.copy(alpha = if (showWakeHint) 0.34f else 0.14f)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 36.dp)
                .minimumInteractiveComponentSize()
                .testTag("aod_exit_button")
        ) {
            Text(
                text = if (isIndonesian) "Ketuk 2x atau tekan untuk keluar" else "Double tap or press to exit",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = if (showWakeHint) 0.72f else 0.34f),
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
fun AodVinylIconVisual(
    style: AodVinylStyle,
    track: TrackEntity? = null,
    spinAngle: Float = 0f,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        when (style) {
            AodVinylStyle.VINYL_SILHOUETTE -> {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val r = size.minDimension / 2f
                    val center = Offset(size.width / 2f, size.height / 2f)
                    rotate(degrees = spinAngle, pivot = center) {
                        // Solid dark-grey OLED silhouette disc
                        drawCircle(Color(0xFF141416), radius = r, center = center)
                        drawCircle(Color.White.copy(alpha = 0.30f), radius = r, center = center, style = Stroke(width = 2.2f))
                        // Subtle concentric vinyl grooves
                        for (i in 1..5) {
                            val gr = r * (0.42f + i * 0.10f)
                            drawCircle(
                                color = Color.White.copy(alpha = 0.10f),
                                radius = gr,
                                center = center,
                                style = Stroke(width = 1.2f)
                            )
                        }
                        // Rotating highlight arcs creating clear spinning perception
                        for (k in 0 until 2) {
                            val arcR = r * 0.74f
                            drawArc(
                                color = Color.White.copy(alpha = 0.42f),
                                startAngle = k * 180f + 22f,
                                sweepAngle = 46f,
                                useCenter = false,
                                topLeft = Offset(center.x - arcR, center.y - arcR),
                                size = Size(arcR * 2f, arcR * 2f),
                                style = Stroke(width = 3.2f, cap = StrokeCap.Round)
                            )
                        }
                        // Center label & spindle hole
                        drawCircle(Color.White.copy(alpha = 0.24f), radius = r * 0.30f, center = center)
                        drawCircle(Color.Black, radius = r * 0.085f, center = center)
                    }
                }
            }

            AodVinylStyle.VINYL_GROOVE -> {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val r = size.minDimension / 2f
                    val center = Offset(size.width / 2f, size.height / 2f)
                    rotate(degrees = spinAngle, pivot = center) {
                        drawCircle(Color.White.copy(alpha = 0.48f), radius = r, center = center, style = Stroke(width = 2.4f))
                        listOf(0.84f, 0.70f, 0.56f, 0.34f).forEachIndexed { idx, frac ->
                            drawArc(
                                color = Color.White.copy(alpha = if (idx == 3) 0.52f else 0.22f),
                                startAngle = idx * 65f,
                                sweepAngle = 250f,
                                useCenter = false,
                                topLeft = Offset(center.x - r * frac, center.y - r * frac),
                                size = Size(r * frac * 2f, r * frac * 2f),
                                style = Stroke(width = if (idx == 3) 2.2f else 1.5f, cap = StrokeCap.Round)
                            )
                        }
                        // Subtle spinning marker notch
                        drawLine(
                            color = Color.White.copy(alpha = 0.72f),
                            start = Offset(center.x + r * 0.14f, center.y),
                            end = Offset(center.x + r * 0.32f, center.y),
                            strokeWidth = 2.5f,
                            cap = StrokeCap.Round
                        )
                        drawCircle(Color.White.copy(alpha = 0.45f), radius = r * 0.09f, center = center, style = Stroke(width = 1.8f))
                    }
                }
            }

            AodVinylStyle.VINYL_ARTWORK -> {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val r = size.minDimension / 2f
                    val center = Offset(size.width / 2f, size.height / 2f)
                    rotate(degrees = spinAngle, pivot = center) {
                        drawCircle(Color(0xFF101012), radius = r, center = center)
                        drawCircle(Color.White.copy(alpha = 0.32f), radius = r, center = center, style = Stroke(width = 2.0f))
                        for (i in 1..4) {
                            drawCircle(
                                color = Color.White.copy(alpha = 0.09f),
                                radius = r * (0.48f + i * 0.11f),
                                center = center,
                                style = Stroke(width = 1.2f)
                            )
                        }
                        drawArc(
                            color = Color.White.copy(alpha = 0.38f),
                            startAngle = 28f,
                            sweepAngle = 52f,
                            useCenter = false,
                            topLeft = Offset(center.x - r * 0.78f, center.y - r * 0.78f),
                            size = Size(r * 1.56f, r * 1.56f),
                            style = Stroke(width = 2.6f, cap = StrokeCap.Round)
                        )
                    }
                }
                if (track != null) {
                    AlbumArtImage(
                        track = track,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        cornerRadius = 32.dp
                    )
                    // Dim veil so OLED center label stays gentle on eyes
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.48f))
                    )
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(Color.Black)
                    )
                } else {
                    Canvas(modifier = Modifier.size(64.dp)) {
                        drawCircle(Color.White.copy(alpha = 0.24f), radius = size.minDimension / 2f)
                        drawCircle(Color.Black, radius = size.minDimension * 0.14f)
                    }
                }
            }
        }
    }
}
