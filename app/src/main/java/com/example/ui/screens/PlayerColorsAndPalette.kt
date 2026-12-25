package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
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
            targetTop = lerp(themeHigh, artTop, 0.70f)
            targetMid = lerp(themeMid, artMid, 0.62f)
            targetBottom = lerp(themeBg, artBottom, 0.50f)
            targetAccentGlow = lerp(themePrimary, artGlow, 0.62f)
            targetAccentSoft = lerp(themePrimarySoft, artSoft, 0.55f)
            targetControl = lerp(themeHighest, artTop, 0.45f).copy(alpha = 0.76f)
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
            targetTop = lerp(themeHigh, artPastelTop, 0.58f)
            targetMid = lerp(themeMid, artPastelMid, 0.48f)
            targetBottom = lerp(themeBg, artPastelBottom, 0.34f)
            targetAccentGlow = lerp(themePrimary, artDeep, 0.55f)
            targetAccentSoft = lerp(themePrimary, artDeep, 0.50f)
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

// ---------- Adaptive Poster Mesh Gradient Palette (AndroidX Palette, cached per artwork) ----------

data class PosterMeshPalette(
    val baseColor: Color,
    val orbColors: List<Color>
) {
    init {
        require(orbColors.size == 4) { "PosterMeshPalette requires exactly 4 orb colors" }
    }
}

object PosterMeshDefaults {
    val FALLBACK_ARGB = listOf(
        0xFF3A1C71.toInt(),
        0xFFD76D77.toInt(),
        0xFF2B5876.toInt(),
        0xFFFFAF7B.toInt()
    )
    const val MAX_COLOR_COUNT = 24
    const val SATURATION_MULTIPLIER = 1.35f
    const val MIN_LIGHTNESS = 0.28f
    const val MAX_LIGHTNESS = 0.58f
    const val BASE_LIGHTNESS = 0.10f
}

private val posterMeshCache = LruCache<String, PosterMeshPalette>(64)

fun tunePosterMeshColor(argb: Int): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(argb, hsl)
    hsl[1] = (hsl[1] * PosterMeshDefaults.SATURATION_MULTIPLIER).coerceIn(0f, 1f)
    hsl[2] = hsl[2].coerceIn(PosterMeshDefaults.MIN_LIGHTNESS, PosterMeshDefaults.MAX_LIGHTNESS)
    return Color(ColorUtils.HSLToColor(hsl))
}

fun tunePosterMeshColors(rawSwatchesByPopulation: List<Int>): PosterMeshPalette {
    val resolvedArgb = List(4) { idx ->
        rawSwatchesByPopulation.getOrNull(idx) ?: PosterMeshDefaults.FALLBACK_ARGB[idx]
    }
    val orbs = resolvedArgb.map(::tunePosterMeshColor)
    val baseHsl = FloatArray(3)
    ColorUtils.colorToHSL(resolvedArgb.first(), baseHsl)
    baseHsl[1] = (baseHsl[1] * PosterMeshDefaults.SATURATION_MULTIPLIER).coerceIn(0f, 1f)
    baseHsl[2] = PosterMeshDefaults.BASE_LIGHTNESS
    val baseColor = Color(ColorUtils.HSLToColor(baseHsl))
    return PosterMeshPalette(baseColor = baseColor, orbColors = orbs)
}

fun extractPosterMeshPalette(bitmap: Bitmap): PosterMeshPalette {
    val softwareBitmap = if (bitmap.config == Bitmap.Config.HARDWARE) {
        bitmap.copy(Bitmap.Config.ARGB_8888, false)
    } else {
        bitmap
    }
    val palette = Palette.from(softwareBitmap)
        .maximumColorCount(PosterMeshDefaults.MAX_COLOR_COUNT)
        .clearFilters()
        .generate()
    if (softwareBitmap !== bitmap) {
        softwareBitmap.recycle()
    }
    val sorted = palette.swatches
        .sortedByDescending { it.population }
        .map { it.rgb }
    return tunePosterMeshColors(sorted)
}

@Composable
fun rememberPosterMeshPalette(track: TrackEntity?): PosterMeshPalette {
    val context = LocalContext.current
    val artworkLoader = LocalTrackArtworkLoader.current
    val cacheKey = remember(track?.uriString, track?.filePath, track?.albumId) {
        if (track == null) null else "${track.uriString}|${track.filePath}|${track.albumId}"
    }
    val defaultPalette = remember { tunePosterMeshColors(emptyList()) }
    val cachedPalette = remember(cacheKey) {
        cacheKey?.let { posterMeshCache.get(it) } ?: defaultPalette
    }

    val rawMesh by produceState(
        initialValue = cachedPalette,
        key1 = cacheKey
    ) {
        if (track == null || cacheKey == null) {
            value = defaultPalette
            return@produceState
        }
        posterMeshCache.get(cacheKey)?.let {
            value = it
            return@produceState
        }
        val computed = withContext(Dispatchers.IO) {
            runCatching {
                val bitmap: Bitmap? = when {
                    track.isOnlineStream && track.filePath.startsWith("http", ignoreCase = true) -> {
                        val req = ImageRequest.Builder(context)
                            .data(track.filePath)
                            .size(160)
                            .allowHardware(false)
                            .build()
                        val result = context.imageLoader.execute(req)
                        if (result is SuccessResult) {
                            (result.drawable as? BitmapDrawable)?.bitmap
                        } else null
                    }
                    artworkLoader != null -> {
                        val bytes = artworkLoader.peekMemory(track.uriString)
                            ?: artworkLoader.loadArtworkBytes(context, track)
                        if (bytes != null && bytes.isNotEmpty()) {
                            decodeSampledMoodBitmap(bytes, targetMaxPx = 128)
                        } else null
                    }
                    else -> null
                }
                bitmap?.let(::extractPosterMeshPalette) ?: defaultPalette
            }.getOrDefault(defaultPalette)
        }
        posterMeshCache.put(cacheKey, computed)
        value = computed
    }

    val animSpec = tween<Color>(durationMillis = 560)
    val base by animateColorAsState(rawMesh.baseColor, animSpec, label = "poster_mesh_base")
    val c0 by animateColorAsState(rawMesh.orbColors[0], animSpec, label = "poster_mesh_c0")
    val c1 by animateColorAsState(rawMesh.orbColors[1], animSpec, label = "poster_mesh_c1")
    val c2 by animateColorAsState(rawMesh.orbColors[2], animSpec, label = "poster_mesh_c2")
    val c3 by animateColorAsState(rawMesh.orbColors[3], animSpec, label = "poster_mesh_c3")
    return PosterMeshPalette(baseColor = base, orbColors = listOf(c0, c1, c2, c3))
}

