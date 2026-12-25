package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.local.TrackEntity
import com.example.ui.components.LocalTrackArtworkLoader
import com.example.ui.components.rememberPlayerArtworkUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Full-bleed offset spinning vinyl turntable + mathematically locked metallic tonearm.
 * Uses exact circle-circle intersection so the stylus tip ALWAYS rests squarely on the
 * vinyl groove band across every screen size and aspect ratio when playing, and parks
 * just outside the record rim when paused.
 */
@Composable
fun TurntableVinylArtwork(
    track: TrackEntity,
    isPlaying: Boolean,
    isBuffering: Boolean,
    progressFraction: Float,
    accentGlow: Color,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier
) {
    val rotationDeg = rememberSmoothVinylRotation(isPlaying = isPlaying, isBuffering = isBuffering)
    val clampedProgress = progressFraction.coerceIn(0f, 1f)

    // Smooth engagement value: 0f = parked outside rim, 1f = stylus seated firmly on groove
    val playEngage by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "tonearm_engage"
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
    ) {
        val density = LocalDensity.current
        val wPx = with(density) { maxWidth.toPx() }
        val hPx = with(density) { maxHeight.toPx() }

        // Large LP sweeping across ~80-82% of screen width, cropping organically off the left edge
        val discRadiusPx = min(wPx * 0.72f, hPx * 0.54f).coerceAtLeast(120f)
        val discDiameterPx = discRadiusPx * 2f
        val discDiameterDp = with(density) { discDiameterPx.toDp() }
        val discCenterX = discRadiusPx * 0.14f
        val discCenterY = hPx * 0.39f
        val discLeftPx = discCenterX - discRadiusPx
        val discTopPx = discCenterY - discRadiusPx

        // Pivot mounted beside the upper-right curve of the vinyl (stays near disc even on tablets)
        val pivotX = min(wPx * 0.89f, discCenterX + discRadiusPx * 1.24f)
            .coerceAtLeast(discCenterX + discRadiusPx * 1.02f)
        val pivotY = max(hPx * 0.105f, discCenterY - discRadiusPx * 0.56f)
        val pivot = Offset(pivotX, pivotY)
        val discCenter = Offset(discCenterX, discCenterY)

        // Anchor arm length to mid-groove on the lower-right quadrant (polar ~28 deg)
        val midPolarRad = Math.toRadians(28.0)
        val midGroovePt = Offset(
            discCenter.x + discRadiusPx * 0.79f * cos(midPolarRad).toFloat(),
            discCenter.y + discRadiusPx * 0.79f * sin(midPolarRad).toFloat()
        )
        val armEffectiveLen = hypot(midGroovePt.x - pivot.x, midGroovePt.y - pivot.y)

        // Groove tracking radius while playing: outer groove (0.90R) -> inner groove (0.61R)
        val playingGrooveRadius = discRadiusPx * (0.90f - clampedProgress * 0.29f)
        val parkedRadius = discRadiusPx * 1.09f

        val playingTargetPt = computeTonearmTargetPoint(
            pivot = pivot,
            armLen = armEffectiveLen,
            discCenter = discCenter,
            targetRadius = playingGrooveRadius
        )
        val parkedTargetPt = computeTonearmTargetPoint(
            pivot = pivot,
            armLen = armEffectiveLen,
            discCenter = discCenter,
            targetRadius = parkedRadius
        )

        val playingAngleDeg = angleForTipTarget(pivot, playingTargetPt)
        val parkedAngleDeg = angleForTipTarget(pivot, parkedTargetPt)
        val currentArmAngleDeg = parkedAngleDeg + (playingAngleDeg - parkedAngleDeg) * playEngage

        // wrapContentSize(unbounded = true) prevents Compose from clamping discDiameterDp down to maxWidth
        SpinningVinylDisc(
            track = track,
            rotationDeg = rotationDeg,
            accentGlow = accentGlow,
            showSpindle = false,
            onClick = onTogglePlayPause,
            modifier = Modifier
                .wrapContentSize(align = Alignment.TopStart, unbounded = true)
                .offset { IntOffset(discLeftPx.roundToInt(), discTopPx.roundToInt()) }
                .size(discDiameterDp)
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            drawMachinedTonearm(
                pivot = pivot,
                armEffectiveLen = armEffectiveLen,
                armAngleDeg = currentArmAngleDeg,
                isPlaying = isPlaying,
                accentGlow = accentGlow
            )
        }
    }
}

/**
 * Reusable glossy grooved spinning vinyl disc with rotating album art center label.
 * Used by both Turntable Vinyl (#1) and Centered Vinyl (#3) player layouts.
 */
@Composable
fun SpinningVinylDisc(
    track: TrackEntity,
    rotationDeg: Float,
    accentGlow: Color,
    showSpindle: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .clip(CircleShape)
            .semantics { contentDescription = track.title }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        val labelDiameter = minOf(maxWidth, maxHeight) * 0.50f

        // Static grooved vinyl disc drawn once & cached (zero per-frame Canvas redraws)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val center = Offset(cx, cy)
                    val radius = size.minDimension / 2f

                    val shadowBrush = Brush.radialGradient(
                        colors = listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent),
                        center = center,
                        radius = radius * 1.03f
                    )
                    val vinylBrush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF171618),
                            Color(0xFF0B0A0C),
                            Color(0xFF151316),
                            Color(0xFF080709)
                        ),
                        center = center,
                        radius = radius
                    )
                    val staticHighlightBrush = Brush.sweepGradient(
                        0f to Color.Transparent,
                        0.05f to Color.White.copy(alpha = 0.09f),
                        0.12f to Color.White.copy(alpha = 0.02f),
                        0.19f to Color.Transparent,
                        0.52f to Color.Transparent,
                        0.58f to Color.White.copy(alpha = 0.08f),
                        0.65f to Color.Transparent,
                        1f to Color.Transparent,
                        center = center
                    )

                    onDrawBehind {
                        drawStaticVinylDisc(
                            center = center,
                            radius = radius,
                            shadowBrush = shadowBrush,
                            vinylBrush = vinylBrush,
                            staticHighlightBrush = staticHighlightBrush
                        )
                    }
                }
        )

        // Rotating light sheen handled purely by GPU layer transform
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = rotationDeg * 0.25f }
                .drawWithCache {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val rotatingSheenBrush = Brush.sweepGradient(
                        0f to Color.Transparent,
                        0.08f to accentGlow.copy(alpha = 0.07f),
                        0.18f to Color.Transparent,
                        0.56f to Color.White.copy(alpha = 0.05f),
                        0.68f to Color.Transparent,
                        1f to Color.Transparent,
                        center = center
                    )
                    onDrawBehind {
                        drawArc(
                            brush = rotatingSheenBrush,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = true
                        )
                    }
                }
        )

        Box(
            modifier = Modifier
                .size(labelDiameter)
                .graphicsLayer { rotationZ = rotationDeg }
                .clip(CircleShape)
                .background(Color(0xFF050506)),
            contentAlignment = Alignment.Center
        ) {
            VinylCenterLabelArt(track = track, modifier = Modifier.fillMaxSize())
        }

        Canvas(modifier = Modifier.size(labelDiameter)) {
            val r = size.minDimension / 2f
            val c = Offset(size.width / 2f, size.height / 2f)
            drawCircle(
                color = Color.Black.copy(alpha = 0.28f),
                radius = r,
                center = c,
                style = Stroke(width = 4f)
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.16f),
                radius = r - 2f,
                center = c,
                style = Stroke(width = 1.5f)
            )
            if (showSpindle) {
                drawCircle(
                    color = Color(0xFF141316),
                    radius = r * 0.11f,
                    center = c
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.45f),
                    radius = r * 0.085f,
                    center = c,
                    style = Stroke(width = 2f)
                )
                drawCircle(
                    color = Color(0xFF070708),
                    radius = r * 0.045f,
                    center = c
                )
            }
        }
    }
}

@Composable
fun rememberSmoothVinylRotation(
    isPlaying: Boolean,
    isBuffering: Boolean
): Float {
    var rotationDeg by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying, isBuffering) {
        if (!isPlaying || isBuffering) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos == 0L) {
                    lastNanos = frameNanos
                } else {
                    val elapsedNanos = frameNanos - lastNanos
                    // Advance every frame: gating to ~45fps skipped
                    // alternate frames and made rotation step visibly.
                    val deltaSec = (elapsedNanos / 1_000_000_000f).coerceIn(0f, 0.05f)
                    rotationDeg = (rotationDeg + deltaSec * 22f) % 360f
                    lastNanos = frameNanos
                }
            }
        }
    }
    return rotationDeg
}

private fun computeTonearmTargetPoint(
    pivot: Offset,
    armLen: Float,
    discCenter: Offset,
    targetRadius: Float
): Offset {
    val dx = discCenter.x - pivot.x
    val dy = discCenter.y - pivot.y
    val d = hypot(dx, dy)
    val canIntersect = d > 0.001f && d < armLen + targetRadius && d > kotlin.math.abs(armLen - targetRadius)
    if (canIntersect) {
        val a = (armLen * armLen - targetRadius * targetRadius + d * d) / (2f * d)
        val hSq = (armLen * armLen - a * a).coerceAtLeast(0f)
        val h = sqrt(hSq)
        val p2x = pivot.x + a * (dx / d)
        val p2y = pivot.y + a * (dy / d)
        val rx = -dy * (h / d)
        val ry = dx * (h / d)
        val i1 = Offset(p2x + rx, p2y + ry)
        val i2 = Offset(p2x - rx, p2y - ry)
        // Pick the lower intersection so the arm sweeps downward across the record grooves
        return if (i1.y >= i2.y) i1 else i2
    }
    // Fallback for extreme aspect ratios
    val polar = Math.toRadians(28.0)
    return Offset(
        discCenter.x + targetRadius * cos(polar).toFloat(),
        discCenter.y + targetRadius * sin(polar).toFloat()
    )
}

private fun angleForTipTarget(pivot: Offset, target: Offset): Float {
    val dx = target.x - pivot.x
    val dy = target.y - pivot.y
    // Rotating local (0, +L) clockwise by theta yields (-L*sin(theta), L*cos(theta))
    return Math.toDegrees(atan2(-dx.toDouble(), dy.toDouble())).toFloat()
}

@Composable
private fun VinylCenterLabelArt(
    track: TrackEntity,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val artworkLoader = LocalTrackArtworkLoader.current

    if (track.isOnlineStream && track.filePath.startsWith("http", ignoreCase = true)) {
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
                        .padding(14.dp)
                )
            }
            if (displayArtUrl != null) AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(displayArtUrl)
                    .size(560)
                    .crossfade(true)
                    .build(),
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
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
                        while (maxSide > 0 && (maxSide / sample) > 720) {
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
                contentScale = ContentScale.Crop,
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
                        .padding(18.dp)
                )
            }
        }
    }
}

private fun DrawScope.drawStaticVinylDisc(
    center: Offset,
    radius: Float,
    shadowBrush: Brush,
    vinylBrush: Brush,
    staticHighlightBrush: Brush
) {
    drawCircle(
        brush = shadowBrush,
        radius = radius * 1.03f,
        center = center
    )

    drawCircle(
        brush = vinylBrush,
        radius = radius,
        center = center
    )

    drawCircle(
        color = Color.White.copy(alpha = 0.20f),
        radius = radius - 1.5f,
        center = center,
        style = Stroke(width = 2.5f)
    )
    drawCircle(
        color = Color.Black.copy(alpha = 0.72f),
        radius = radius - 6f,
        center = center,
        style = Stroke(width = 4f)
    )

    val grooveStart = radius * 0.53f
    val grooveEnd = radius * 0.965f
    val grooveCount = 64
    val step = (grooveEnd - grooveStart) / grooveCount
    for (i in 0..grooveCount) {
        val r = grooveStart + i * step
        val isTrackGap = (i == 14 || i == 30 || i == 44 || i == 56)
        drawCircle(
            color = if (isTrackGap) Color.White.copy(alpha = 0.11f) else Color.White.copy(alpha = if (i % 2 == 0) 0.055f else 0.026f),
            radius = r,
            center = center,
            style = Stroke(width = if (isTrackGap) 3.2f else 1.1f)
        )
    }

    drawArc(
        brush = staticHighlightBrush,
        startAngle = 0f,
        sweepAngle = 360f,
        useCenter = true
    )

    // Deadwax run-out ring between grooves and label.
    drawCircle(
        color = Color.White.copy(alpha = 0.07f),
        radius = radius * 0.545f,
        center = center,
        style = Stroke(width = radius * 0.028f)
    )
    drawCircle(
        color = Color(0xFF0A090B),
        radius = radius * 0.515f,
        center = center
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.14f),
        radius = radius * 0.515f,
        center = center,
        style = Stroke(width = 1.6f)
    )
}

private fun DrawScope.drawMachinedTonearm(
    pivot: Offset,
    armEffectiveLen: Float,
    armAngleDeg: Float,
    isPlaying: Boolean,
    accentGlow: Color
) {
    val scale = (size.minDimension / 390f).coerceIn(0.75f, 1.35f)
    val tip = Offset(pivot.x, pivot.y + armEffectiveLen)

    // Rounded dark vertical base housing behind the gimbal
    drawRoundRect(
        color = Color(0xFF141114),
        topLeft = Offset(pivot.x - 30f * scale, pivot.y - 34f * scale),
        size = Size(60f * scale, 108f * scale),
        cornerRadius = CornerRadius(30f * scale, 30f * scale)
    )
    drawRoundRect(
        color = Color.White.copy(alpha = 0.09f),
        topLeft = Offset(pivot.x - 30f * scale, pivot.y - 34f * scale),
        size = Size(60f * scale, 108f * scale),
        cornerRadius = CornerRadius(30f * scale, 30f * scale),
        style = Stroke(width = 1.6f * scale)
    )

    // Outer metallic bearing ring
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFF0D0C0F), Color(0xFFD5D4D8), Color(0xFF6B6A70)),
            center = pivot,
            radius = 27f * scale
        ),
        radius = 27f * scale,
        center = pivot
    )
    drawCircle(
        color = Color(0xFF18161A),
        radius = 20f * scale,
        center = pivot
    )

    // Rotate around pivot so local stylus tip (pivot.x, pivot.y + armEffectiveLen) lands ON the groove
    rotate(degrees = armAngleDeg, pivot = pivot) {
        val shadowOffset = Offset(-6f * scale, 10f * scale)
        val armPath = Path().apply {
            moveTo(pivot.x, pivot.y - 14f * scale)
            lineTo(pivot.x + 12f * scale, pivot.y + armEffectiveLen * 0.68f)
            quadraticTo(
                pivot.x + 14f * scale,
                pivot.y + armEffectiveLen * 0.84f,
                tip.x + 3f * scale,
                tip.y - 26f * scale
            )
            lineTo(tip.x, tip.y - 18f * scale)
        }

        // Shadow along the arm
        drawLine(
            color = Color.Black.copy(alpha = 0.36f),
            start = pivot + shadowOffset,
            end = tip + shadowOffset,
            strokeWidth = 9f * scale,
            cap = StrokeCap.Round
        )

        // Counterweight cylinder behind pivot
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color(0xFF7D7B82), Color(0xFFE7E6EA), Color(0xFF5D5B62)),
                startX = pivot.x - 13f * scale,
                endX = pivot.x + 13f * scale
            ),
            topLeft = Offset(pivot.x - 13f * scale, pivot.y - 52f * scale),
            size = Size(26f * scale, 32f * scale),
            cornerRadius = CornerRadius(6f * scale, 6f * scale)
        )

        // Brushed metallic S-tube
        drawPath(
            path = armPath,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF8C8B92), Color(0xFFF0EFF3), Color(0xFF77767D)),
                start = Offset(pivot.x - 10f * scale, pivot.y),
                end = Offset(pivot.x + 20f * scale, pivot.y)
            ),
            style = Stroke(width = 8.5f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = armPath,
            color = Color.White.copy(alpha = 0.55f),
            style = Stroke(width = 2.0f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Machined pivot cap
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color(0xFF939298), Color(0xFFEEEEF2), Color(0xFF6B6A71)),
                startX = pivot.x - 15f * scale,
                endX = pivot.x + 15f * scale
            ),
            topLeft = Offset(pivot.x - 15f * scale, pivot.y - 18f * scale),
            size = Size(30f * scale, 36f * scale),
            cornerRadius = CornerRadius(10f * scale, 10f * scale)
        )
        drawCircle(Color(0xFF28272B), radius = 2.8f * scale, center = Offset(pivot.x, pivot.y - 7f * scale))
        drawCircle(Color(0xFF28272B), radius = 2.8f * scale, center = Offset(pivot.x, pivot.y + 7f * scale))

        // Headshell & cartridge anchored so the stylus tip hits EXACTLY `tip`
        val headshellCenter = Offset(tip.x, tip.y - 22f * scale)
        rotate(degrees = 12f, pivot = tip) {
            val liftPath = Path().apply {
                moveTo(headshellCenter.x - 10f * scale, headshellCenter.y + 2f * scale)
                quadraticTo(
                    headshellCenter.x - 24f * scale,
                    headshellCenter.y + 10f * scale,
                    headshellCenter.x - 14f * scale,
                    headshellCenter.y + 20f * scale
                )
            }
            drawPath(
                path = liftPath,
                color = Color(0xFFDCDCE0),
                style = Stroke(width = 2.4f * scale, cap = StrokeCap.Round)
            )

            drawRoundRect(
                color = Color(0xFF151418),
                topLeft = Offset(headshellCenter.x - 11f * scale, headshellCenter.y - 20f * scale),
                size = Size(22f * scale, 40f * scale),
                cornerRadius = CornerRadius(5f * scale, 5f * scale)
            )
            drawCircle(Color(0xFFD5D4D8), radius = 2.1f * scale, center = Offset(headshellCenter.x - 4f * scale, headshellCenter.y - 6f * scale))
            drawCircle(Color(0xFFD5D4D8), radius = 2.1f * scale, center = Offset(headshellCenter.x + 4f * scale, headshellCenter.y - 6f * scale))

            if (isPlaying) {
                drawCircle(
                    color = accentGlow.copy(alpha = 0.78f),
                    radius = 6f * scale,
                    center = tip
                )
            }
            drawLine(
                color = Color(0xFFEEEEF2),
                start = Offset(tip.x, tip.y - 5f * scale),
                end = tip,
                strokeWidth = 2.3f * scale,
                cap = StrokeCap.Round
            )
        }
    }
}
