package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.data.local.TrackEntity
import com.example.ui.components.LocalTrackArtworkLoader
import com.example.ui.theme.LocalEnbeesAccents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PlayerAtmospherePalette(
    val topBg: Color,
    val midBg: Color,
    val bottomBg: Color,
    val accentGlow: Color,
    val accentSoft: Color,
    val controlSurface: Color,
    val controlSurfaceActive: Color,
    val onSurface: Color,
    val onSurfaceMuted: Color
)

/**
 * Harmoniously blends the track's album-art mood hue into the user's selected
 * Enbees app theme (respecting both Dark/Light polarity and theme surface/accent colors)
 * so the player feels alive with the cover art while staying cohesive with the rest of the app.
 */
@Composable
fun rememberPlayerAtmospherePalette(track: TrackEntity?): PlayerAtmospherePalette {
    val context = LocalContext.current
    val artworkLoader = LocalTrackArtworkLoader.current
    val accents = LocalEnbeesAccents.current
    val scheme = MaterialTheme.colorScheme

    val themeBg = scheme.background
    val themeMid = scheme.surfaceContainer
    val themeHigh = scheme.surfaceContainerHigh
    val themeHighest = scheme.surfaceContainerHighest
    val themePrimary = accents.goldAccent
    val themePrimarySoft = accents.goldSoft
    val themeOnSurface = scheme.onSurface
    val themeOnSurfaceMuted = scheme.onSurfaceVariant
    val isDarkTheme = themeBg.luminance() < 0.45f

    val extractedSeed by produceState<Color?>(
        initialValue = null,
        key1 = track?.uriString,
        key2 = track?.filePath,
        key3 = track?.albumId
    ) {
        if (track == null) {
            value = null
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bitmap: Bitmap? = when {
                    track.isOnlineStream && track.filePath.startsWith("http", ignoreCase = true) -> {
                        val loader = context.imageLoader
                        val req = ImageRequest.Builder(context)
                            .data(track.filePath)
                            .size(48)
                            .allowHardware(false)
                            .build()
                        val result = loader.execute(req)
                        if (result is SuccessResult) {
                            (result.drawable as? BitmapDrawable)?.bitmap
                        } else null
                    }
                    artworkLoader != null -> {
                        val bytes = artworkLoader.peekMemory(track.uriString)
                            ?: artworkLoader.loadArtworkBytes(context, track)
                        if (bytes != null && bytes.isNotEmpty()) {
                            decodeSampledMoodBitmap(bytes, targetMaxPx = 96)
                        } else null
                    }
                    else -> null
                }
                bitmap?.let { extractMoodColor(it) }
            }.getOrNull()
        }
    }

    val rawSeed = extractedSeed
    val targetTop: Color
    val targetMid: Color
    val targetBottom: Color
    val targetAccentGlow: Color
    val targetAccentSoft: Color
    val targetControl: Color
    val targetControlActive: Color
    val targetOnSurface: Color
    val targetOnSurfaceMuted: Color

    if (rawSeed != null) {
        val seedHsl = FloatArray(3).also { ColorUtils.colorToHSL(rawSeed.toArgb(), it) }
        val hue = seedHsl[0]
        val moodSat = seedHsl[1].coerceIn(0.16f, 0.44f)

        if (isDarkTheme) {
            val artTop = Color(ColorUtils.HSLToColor(floatArrayOf(hue, moodSat * 0.78f, 0.22f)))
            val artMid = Color(ColorUtils.HSLToColor(floatArrayOf(hue, moodSat * 0.68f, 0.14f)))
            val artBottom = Color(ColorUtils.HSLToColor(floatArrayOf(hue, moodSat * 0.52f, 0.09f)))
            val artGlow = Color(ColorUtils.HSLToColor(floatArrayOf(hue, moodSat.coerceIn(0.30f, 0.70f), 0.72f)))
            val artSoft = Color(ColorUtils.HSLToColor(floatArrayOf(hue, moodSat.coerceIn(0.24f, 0.60f), 0.86f)))

            // Blend artwork gently onto the active theme's own surfaces & accents
            targetTop = lerp(themeHigh, artTop, 0.42f)
            targetMid = lerp(themeMid, artMid, 0.36f)
            targetBottom = lerp(themeBg, artBottom, 0.26f)
            targetAccentGlow = lerp(themePrimary, artGlow, 0.42f)
            targetAccentSoft = lerp(themePrimarySoft, artSoft, 0.35f)
            targetControl = lerp(themeHighest, artTop, 0.32f).copy(alpha = 0.76f)
            targetControlActive = lerp(
                lerp(themeHighest, themePrimary, 0.26f),
                artGlow,
                0.24f
            ).copy(alpha = 0.86f)
            targetOnSurface = lerp(themeOnSurface, artSoft, 0.12f)
            targetOnSurfaceMuted = lerp(themeOnSurfaceMuted, artSoft, 0.10f)
        } else {
            val artPastelTop = Color(ColorUtils.HSLToColor(floatArrayOf(hue, moodSat * 0.62f, 0.87f)))
            val artPastelMid = Color(ColorUtils.HSLToColor(floatArrayOf(hue, moodSat * 0.50f, 0.92f)))
            val artPastelBottom = Color(ColorUtils.HSLToColor(floatArrayOf(hue, moodSat * 0.40f, 0.95f)))
            val artDeep = Color(ColorUtils.HSLToColor(floatArrayOf(hue, moodSat.coerceIn(0.36f, 0.72f), 0.34f)))

            // Keep Light themes genuinely light & cohesive with subtle artwork tinting
            targetTop = lerp(themeHigh, artPastelTop, 0.38f)
            targetMid = lerp(themeMid, artPastelMid, 0.28f)
            targetBottom = lerp(themeBg, artPastelBottom, 0.18f)
            targetAccentGlow = lerp(themePrimary, artDeep, 0.36f)
            targetAccentSoft = lerp(themePrimary, artDeep, 0.32f)
            targetControl = lerp(themeHighest, artPastelTop, 0.30f).copy(alpha = 0.82f)
            targetControlActive = lerp(themePrimary.copy(alpha = 0.22f), artPastelTop, 0.38f).copy(alpha = 0.94f)
            targetOnSurface = lerp(themeOnSurface, artDeep, 0.12f)
            targetOnSurfaceMuted = lerp(themeOnSurfaceMuted, artDeep, 0.10f)
        }
    } else {
        targetTop = themeHigh
        targetMid = themeMid
        targetBottom = themeBg
        targetAccentGlow = themePrimary
        targetAccentSoft = if (isDarkTheme) themePrimarySoft else themePrimary
        targetControl = themeHighest.copy(alpha = if (isDarkTheme) 0.76f else 0.86f)
        targetControlActive = if (isDarkTheme) {
            lerp(themeHighest, themePrimary, 0.26f).copy(alpha = 0.88f)
        } else {
            themePrimary.copy(alpha = 0.22f)
        }
        targetOnSurface = themeOnSurface
        targetOnSurfaceMuted = themeOnSurfaceMuted
    }

    val animSpec = tween<Color>(durationMillis = 520)
    val topBg by animateColorAsState(targetTop, animSpec, label = "player_top_bg")
    val midBg by animateColorAsState(targetMid, animSpec, label = "player_mid_bg")
    val bottomBg by animateColorAsState(targetBottom, animSpec, label = "player_bottom_bg")
    val accentGlow by animateColorAsState(targetAccentGlow, animSpec, label = "player_accent_glow")
    val accentSoft by animateColorAsState(targetAccentSoft, animSpec, label = "player_accent_soft")
    val controlSurface by animateColorAsState(targetControl, animSpec, label = "player_control")
    val controlSurfaceActive by animateColorAsState(targetControlActive, animSpec, label = "player_control_active")
    val onSurface by animateColorAsState(targetOnSurface, animSpec, label = "player_on_surface")
    val onSurfaceMuted by animateColorAsState(targetOnSurfaceMuted, animSpec, label = "player_on_surface_muted")

    return PlayerAtmospherePalette(
        topBg = topBg,
        midBg = midBg,
        bottomBg = bottomBg,
        accentGlow = accentGlow,
        accentSoft = accentSoft,
        controlSurface = controlSurface,
        controlSurfaceActive = controlSurfaceActive,
        onSurface = onSurface,
        onSurfaceMuted = onSurfaceMuted
    )
}

private fun decodeSampledMoodBitmap(bytes: ByteArray, targetMaxPx: Int = 96): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    if (bounds.outWidth > 0 && bounds.outHeight > 0) {
        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
        while ((maxSide / sample) > targetMaxPx * 2) {
            sample *= 2
        }
    }
    return BitmapFactory.decodeByteArray(
        bytes,
        0,
        bytes.size,
        BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
    )
}

private fun extractMoodColor(source: Bitmap): Color? {
    val scaled = Bitmap.createScaledBitmap(source, 20, 20, true)
    val hsv = FloatArray(3)
    var bestScore = -1f
    var bestColor: Int? = null
    var sumR = 0L
    var sumG = 0L
    var sumB = 0L
    var count = 0

    for (y in 0 until scaled.height) {
        for (x in 0 until scaled.width) {
            val px = scaled.getPixel(x, y)
            val a = (px ushr 24) and 0xFF
            if (a < 180) continue
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            sumR += r
            sumG += g
            sumB += b
            count++

            ColorUtils.RGBToHSL(r, g, b, hsv)
            val sat = hsv[1]
            val light = hsv[2]
            if (light < 0.10f || light > 0.90f) continue
            val vibrancy = sat * 1.4f + (1f - kotlin.math.abs(light - 0.48f)) * 0.6f
            if (vibrancy > bestScore) {
                bestScore = vibrancy
                bestColor = px
            }
        }
    }
    if (scaled !== source) {
        scaled.recycle()
    }
    if (bestColor != null) return Color(bestColor)
    if (count == 0) return null
    return Color((sumR / count).toInt(), (sumG / count).toInt(), (sumB / count).toInt())
}
