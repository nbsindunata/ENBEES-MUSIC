package com.example.ui.theme

import android.app.Activity
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The visual character of a theme beyond its palette: one backdrop motif per theme. */
enum class ThemePersonality {
    SIGNATURE_RINGS,
    ROYAL_FRAME,
    CYBERPUNK_GRID,
    PREAMP_PANEL,
    SYNTHWAVE_SUN,
    WALKMAN_STRIPES,
    CLEAN_MINIMAL,
    OLED_MINIMAL,
    SIGNAL_GRID,
    CALM_LINES,
    MONO_BARS,
    NIGHT_ROAD,
    DESERT_HORIZON,
    SAKURA_PETALS,
    DEEP_SPACE_ORBIT,
    BOTANICAL_STEMS,
    CHRONOGRAPH_TICKS,
    JADE_BAMBOO,
    COFFEE_STEAM,
    VINYL_SHELVES
}

enum class AppThemeOption(
    val isDark: Boolean,
    val previewBg: Color,
    val previewPrimary: Color,
    val previewSecondary: Color
) {
    ENBEES_SIGNATURE(
        isDark = true,
        previewBg = Color(0xFF171210),
        previewPrimary = Color(0xFFC08A52),
        previewSecondary = Color(0xFF9A683C)
    ),
    ROYAL_MANUSCRIPT(
        isDark = false,
        previewBg = Color(0xFFF3E7CF),
        previewPrimary = Color(0xFF6E1423),
        previewSecondary = Color(0xFFA97B1F)
    ),
    CYBERPUNK_NEON(
        isDark = true,
        previewBg = Color(0xFF0B0618),
        previewPrimary = Color(0xFF00E5FF),
        previewSecondary = Color(0xFFFF2E9E)
    ),
    PREAMP_RACK(
        isDark = true,
        previewBg = Color(0xFF14171A),
        previewPrimary = Color(0xFF7CFC9A),
        previewSecondary = Color(0xFFE8A33D)
    ),
    SYNTHWAVE(
        isDark = true,
        previewBg = Color(0xFF160A2E),
        previewPrimary = Color(0xFFFF4FA3),
        previewSecondary = Color(0xFFFF9E45)
    ),
    KASET_WALKMAN(
        isDark = false,
        previewBg = Color(0xFFF6EBD8),
        previewPrimary = Color(0xFFE86A17),
        previewSecondary = Color(0xFF7A4A21)
    ),
    PUTIH_BERSIH(
        isDark = false,
        previewBg = Color(0xFFFFFFFF),
        previewPrimary = Color(0xFFB8862B),
        previewSecondary = Color(0xFF9AA0A6)
    ),
    HITAM_OLED(
        isDark = true,
        previewBg = Color(0xFF000000),
        previewPrimary = Color(0xFFF5B544),
        previewSecondary = Color(0xFFFFFFFF)
    ),
    TOKYO_SIGNAL(
        isDark = false,
        previewBg = Color(0xFFF4F1E6),
        previewPrimary = Color(0xFF0E6B4F),
        previewSecondary = Color(0xFF171713)
    ),
    BIRU_ABU_LEMBUT(
        isDark = false,
        previewBg = Color(0xFFEEF3F7),
        previewPrimary = Color(0xFF5B84AE),
        previewSecondary = Color(0xFF93A9BC)
    ),
    MONOKROM(
        isDark = false,
        previewBg = Color(0xFFFAFAFA),
        previewPrimary = Color(0xFF111111),
        previewSecondary = Color(0xFF8A8A8A)
    ),
    NIGHT_DRIVE(
        isDark = true,
        previewBg = Color(0xFF0A1226),
        previewPrimary = Color(0xFFF5A623),
        previewSecondary = Color(0xFF7FA8D9)
    ),
    SENJA_GURUN(
        isDark = false,
        previewBg = Color(0xFFFBEEE1),
        previewPrimary = Color(0xFFC25638),
        previewSecondary = Color(0xFFE09A52)
    ),
    SAKURA_KYOTO(
        isDark = false,
        previewBg = Color(0xFFFDF3F5),
        previewPrimary = Color(0xFFD96C85),
        previewSecondary = Color(0xFF8C4A3C)
    ),
    DEEP_SPACE(
        isDark = true,
        previewBg = Color(0xFF050914),
        previewPrimary = Color(0xFFAFC7E8),
        previewSecondary = Color(0xFFE8D9A0)
    ),
    TAMAN_BOTANI(
        isDark = false,
        previewBg = Color(0xFFF4F7EE),
        previewPrimary = Color(0xFF4E7A52),
        previewSecondary = Color(0xFFA8C3A0)
    ),
    CHRONOGRAPH(
        isDark = true,
        previewBg = Color(0xFF0F1410),
        previewPrimary = Color(0xFFC8AE5E),
        previewSecondary = Color(0xFF8AA187)
    ),
    LACQUER_GIOK(
        isDark = true,
        previewBg = Color(0xFF071A14),
        previewPrimary = Color(0xFF3ECF8E),
        previewSecondary = Color(0xFFD6BA73)
    ),
    KEDAI_KOPI(
        isDark = true,
        previewBg = Color(0xFF1C120B),
        previewPrimary = Color(0xFFD9A05B),
        previewSecondary = Color(0xFFA9713F)
    ),
    TOKO_VINYL(
        isDark = false,
        previewBg = Color(0xFFF7EFE3),
        previewPrimary = Color(0xFF9A5B2E),
        previewSecondary = Color(0xFF3E2A1A)
    );

    val personality: ThemePersonality
        get() = when (this) {
            ENBEES_SIGNATURE -> ThemePersonality.SIGNATURE_RINGS
            ROYAL_MANUSCRIPT -> ThemePersonality.ROYAL_FRAME
            CYBERPUNK_NEON -> ThemePersonality.CYBERPUNK_GRID
            PREAMP_RACK -> ThemePersonality.PREAMP_PANEL
            SYNTHWAVE -> ThemePersonality.SYNTHWAVE_SUN
            KASET_WALKMAN -> ThemePersonality.WALKMAN_STRIPES
            PUTIH_BERSIH -> ThemePersonality.CLEAN_MINIMAL
            HITAM_OLED -> ThemePersonality.OLED_MINIMAL
            TOKYO_SIGNAL -> ThemePersonality.SIGNAL_GRID
            BIRU_ABU_LEMBUT -> ThemePersonality.CALM_LINES
            MONOKROM -> ThemePersonality.MONO_BARS
            NIGHT_DRIVE -> ThemePersonality.NIGHT_ROAD
            SENJA_GURUN -> ThemePersonality.DESERT_HORIZON
            SAKURA_KYOTO -> ThemePersonality.SAKURA_PETALS
            DEEP_SPACE -> ThemePersonality.DEEP_SPACE_ORBIT
            TAMAN_BOTANI -> ThemePersonality.BOTANICAL_STEMS
            CHRONOGRAPH -> ThemePersonality.CHRONOGRAPH_TICKS
            LACQUER_GIOK -> ThemePersonality.JADE_BAMBOO
            KEDAI_KOPI -> ThemePersonality.COFFEE_STEAM
            TOKO_VINYL -> ThemePersonality.VINYL_SHELVES
        }

    /**
     * Blurred mood artwork for the backdrop (theme_bg asset .b64 files, base64
     * JPEG like the other layout assets so it ships through the text-only
     * push path). Signature/Royal keep their plain gradient identity.
     */
    val backgroundAsset: String?
        get() = when (this) {
            ENBEES_SIGNATURE, ROYAL_MANUSCRIPT -> null
            CYBERPUNK_NEON -> "theme_bg/cyberpunk_neon.b64"
            PREAMP_RACK -> "theme_bg/preamp_rack.b64"
            SYNTHWAVE -> "theme_bg/synthwave.b64"
            KASET_WALKMAN -> "theme_bg/kaset_walkman.b64"
            PUTIH_BERSIH -> "theme_bg/putih_bersih.b64"
            HITAM_OLED -> "theme_bg/hitam_oled.b64"
            TOKYO_SIGNAL -> "theme_bg/tokyo_signal.b64"
            BIRU_ABU_LEMBUT -> "theme_bg/biru_abu_lembut.b64"
            MONOKROM -> "theme_bg/monokrom.b64"
            NIGHT_DRIVE -> "theme_bg/night_drive.b64"
            SENJA_GURUN -> "theme_bg/senja_gurun.b64"
            SAKURA_KYOTO -> "theme_bg/sakura_kyoto.b64"
            DEEP_SPACE -> "theme_bg/deep_space.b64"
            TAMAN_BOTANI -> "theme_bg/taman_botani.b64"
            CHRONOGRAPH -> "theme_bg/chronograph.b64"
            LACQUER_GIOK -> "theme_bg/lacquer_giok.b64"
            KEDAI_KOPI -> "theme_bg/kedai_kopi.b64"
            TOKO_VINYL -> "theme_bg/toko_vinyl.b64"
        }

    fun toggledCounterpart(): AppThemeOption = when (this) {
        ENBEES_SIGNATURE -> ROYAL_MANUSCRIPT
        ROYAL_MANUSCRIPT -> ENBEES_SIGNATURE
        CYBERPUNK_NEON -> PUTIH_BERSIH
        PUTIH_BERSIH -> CYBERPUNK_NEON
        PREAMP_RACK -> KASET_WALKMAN
        KASET_WALKMAN -> PREAMP_RACK
        SYNTHWAVE -> SAKURA_KYOTO
        SAKURA_KYOTO -> SYNTHWAVE
        HITAM_OLED -> MONOKROM
        MONOKROM -> HITAM_OLED
        TOKYO_SIGNAL -> LACQUER_GIOK
        LACQUER_GIOK -> TOKYO_SIGNAL
        BIRU_ABU_LEMBUT -> NIGHT_DRIVE
        NIGHT_DRIVE -> BIRU_ABU_LEMBUT
        SENJA_GURUN -> KEDAI_KOPI
        KEDAI_KOPI -> SENJA_GURUN
        DEEP_SPACE -> TOKO_VINYL
        TOKO_VINYL -> DEEP_SPACE
        TAMAN_BOTANI -> CHRONOGRAPH
        CHRONOGRAPH -> TAMAN_BOTANI
    }

    companion object {
        // Saved ids from the pre-revision theme set map to the closest new mood,
        // so an update never drops the user back to the default theme.
        private val legacyKeys: Map<String, AppThemeOption> = mapOf(
            "ESPRESSO_GOLD" to KEDAI_KOPI,
            "ROSEWOOD_QUARTZ" to SAKURA_KYOTO,
            "VELVET_BURGUNDY" to SYNTHWAVE,
            "IVORY_CHAMPAGNE" to PUTIH_BERSIH,
            "OBSIDIAN_FORGE" to PREAMP_RACK,
            "MIDNIGHT_SAPPHIRE" to DEEP_SPACE,
            "CRIMSON_ONYX" to CYBERPUNK_NEON,
            "CHRONOGRAPH_OLIVE" to CHRONOGRAPH,
            "PEARL_SAGE" to TOKYO_SIGNAL,
            "PASTEL_SAGE" to TOKYO_SIGNAL,
            "IMPERIAL_JADE" to LACQUER_GIOK,
            "OBSIDIAN_GOLD" to HITAM_OLED,
            "AMETHYST_NOIR" to CYBERPUNK_NEON,
            "OCEANIC_TEAL" to DEEP_SPACE,
            "SUNSET_TERRACOTTA" to SENJA_GURUN,
            "ARCTIC_PLATINUM" to BIRU_ABU_LEMBUT,
            "HONEY_AMBER" to KASET_WALKMAN
        )

        fun fromKey(key: String?, darkFallback: Boolean = true): AppThemeOption {
            val match = entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
            if (match != null) return match
            val legacy = legacyKeys.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value
            if (legacy != null) return legacy
            return if (darkFallback) ENBEES_SIGNATURE else ROYAL_MANUSCRIPT
        }
    }
}

private data class ThemeSpec(
    val colorScheme: ColorScheme,
    val accents: EnbeesAccents
)

/**
 * Builds a full spec from the few colours that carry a theme's mood.
 * Containers and surfaces derive from [surface]/[surfaceVariant] so every
 * theme stays internally consistent; ornaments live on the backdrop only.
 */
private fun makeSpec(
    dark: Boolean,
    primary: Color,
    onPrimary: Color,
    primaryContainer: Color,
    onPrimaryContainer: Color,
    secondary: Color,
    tertiary: Color,
    background: Color,
    surface: Color,
    surfaceVariant: Color,
    onBackground: Color,
    onSurfaceVariant: Color,
    outline: Color,
    gradientTop: Color,
    gradientBottom: Color,
    glow: Color
): ThemeSpec {
    val scheme = if (dark) {
        darkColorScheme(
            primary = primary, onPrimary = onPrimary,
            primaryContainer = primaryContainer, onPrimaryContainer = onPrimaryContainer,
            secondary = secondary, onSecondary = background,
            secondaryContainer = surfaceVariant, onSecondaryContainer = onBackground,
            tertiary = tertiary, onTertiary = background,
            tertiaryContainer = surfaceVariant, onTertiaryContainer = onBackground,
            background = background, onBackground = onBackground,
            surface = surface, onSurface = onBackground,
            surfaceVariant = surfaceVariant, onSurfaceVariant = onSurfaceVariant,
            surfaceContainerLowest = background, surfaceContainerLow = surface,
            surfaceContainer = surfaceVariant, surfaceContainerHigh = surfaceVariant,
            surfaceContainerHighest = surfaceVariant,
            outline = outline, outlineVariant = surfaceVariant
        )
    } else {
        lightColorScheme(
            primary = primary, onPrimary = onPrimary,
            primaryContainer = primaryContainer, onPrimaryContainer = onPrimaryContainer,
            secondary = secondary, onSecondary = background,
            secondaryContainer = surfaceVariant, onSecondaryContainer = onBackground,
            tertiary = tertiary, onTertiary = background,
            tertiaryContainer = surfaceVariant, onTertiaryContainer = onBackground,
            background = background, onBackground = onBackground,
            surface = surface, onSurface = onBackground,
            surfaceVariant = surfaceVariant, onSurfaceVariant = onSurfaceVariant,
            surfaceContainerLowest = background, surfaceContainerLow = surface,
            surfaceContainer = surfaceVariant, surfaceContainerHigh = surfaceVariant,
            surfaceContainerHighest = surfaceVariant,
            outline = outline, outlineVariant = surfaceVariant
        )
    }
    return ThemeSpec(
        colorScheme = scheme,
        accents = EnbeesAccents(
            goldAccent = primary,
            goldSoft = secondary,
            hiResGoldBg = primaryContainer,
            hiResGoldText = onPrimaryContainer,
            cardBorder = outline,
            espressoDepth = background,
            tributeBody = onBackground,
            bgGradientTop = gradientTop,
            bgGradientMid = background,
            bgGradientBottom = gradientBottom,
            bgAmbientGlow = glow
        )
    )
}

private val CyberpunkNeonSpec = makeSpec(
    dark = true,
    Color(0xFF00E5FF),
    Color(0xFF00181D),
    Color(0xFF123A4A),
    Color(0xFFBFF3FF),
    Color(0xFFFF2E9E),
    Color(0xFFB388FF),
    Color(0xFF0B0618),
    Color(0xFF150C2B),
    Color(0xFF1F1440),
    Color(0xFFEAF6FF),
    Color(0xFFA9B8D8),
    Color(0xFF2E4A6B),
    Color(0xFF1A0B38),
    Color(0xFF05030D),
    Color(0xFF00E5FF)
)

private val PreampRackSpec = makeSpec(
    dark = true,
    Color(0xFF7CFC9A),
    Color(0xFF06240F),
    Color(0xFF1D3A26),
    Color(0xFFD2FFDD),
    Color(0xFFE8A33D),
    Color(0xFF9EAAB8),
    Color(0xFF14171A),
    Color(0xFF1C2026),
    Color(0xFF262C35),
    Color(0xFFEDF2EA),
    Color(0xFFA6B0BC),
    Color(0xFF424C5C),
    Color(0xFF22272E),
    Color(0xFF0B0D0F),
    Color(0xFF7CFC9A)
)

private val SynthwaveSpec = makeSpec(
    dark = true,
    Color(0xFFFF4FA3),
    Color(0xFF2B0718),
    Color(0xFF4A1440),
    Color(0xFFFFD6EA),
    Color(0xFFFF9E45),
    Color(0xFF7BE0E6),
    Color(0xFF160A2E),
    Color(0xFF221145),
    Color(0xFF2E1A5C),
    Color(0xFFF7ECFF),
    Color(0xFFC4B3E0),
    Color(0xFF4C3578),
    Color(0xFF2A1252),
    Color(0xFF0C0519),
    Color(0xFFFF4FA3)
)

private val KasetWalkmanSpec = makeSpec(
    dark = false,
    Color(0xFFC9540D),
    Color(0xFFFFFFFF),
    Color(0xFFFBE3CC),
    Color(0xFF5C2E08),
    Color(0xFF7A4A21),
    Color(0xFF2E6E6A),
    Color(0xFFF6EBD8),
    Color(0xFFFBF4E6),
    Color(0xFFEFE0C6),
    Color(0xFF33200F),
    Color(0xFF6B5138),
    Color(0xFFCDB493),
    Color(0xFFFBF1DE),
    Color(0xFFEAD9BC),
    Color(0xFFE86A17)
)

private val PutihBersihSpec = makeSpec(
    dark = false,
    Color(0xFF9A6E1F),
    Color(0xFFFFFFFF),
    Color(0xFFF3E7CF),
    Color(0xFF4A3408),
    Color(0xFF6B7280),
    Color(0xFFB8862B),
    Color(0xFFFFFFFF),
    Color(0xFFF7F7F5),
    Color(0xFFECECE8),
    Color(0xFF1A1A1A),
    Color(0xFF5F6368),
    Color(0xFFD8D8D2),
    Color(0xFFFFFFFF),
    Color(0xFFF0F0EC),
    Color(0xFFB8862B)
)

private val HitamOledSpec = makeSpec(
    dark = true,
    Color(0xFFF5B544),
    Color(0xFF1D1200),
    Color(0xFF3A2A0C),
    Color(0xFFFFE9BC),
    Color(0xFFFFFFFF),
    Color(0xFFC8C8C8),
    Color(0xFF000000),
    Color(0xFF0A0A0A),
    Color(0xFF161616),
    Color(0xFFFFFFFF),
    Color(0xFFB8B8B8),
    Color(0xFF333333),
    Color(0xFF0A0A0A),
    Color(0xFF000000),
    Color(0xFFF5B544)
)

private val TokyoSignalSpec = makeSpec(
    // Japanese editorial-technical: cream paper, black ink, signal green,
    // mono labels (label styles are already mono) and near-square corners.
    dark = false,
    Color(0xFF0E6B4F),
    Color(0xFFFFFFFF),
    Color(0xFFDCE8DD),
    Color(0xFF0B3D2D),
    Color(0xFF171713),
    Color(0xFF2B9EB7),
    Color(0xFFF4F1E6),
    Color(0xFFFBF8EF),
    Color(0xFFE9E4D4),
    Color(0xFF171713),
    Color(0xFF5A574C),
    Color(0xFFB9B2A0),
    Color(0xFFF7F3E8),
    Color(0xFFEDE7D6),
    Color(0xFF0E6B4F)
)

private val BiruAbuLembutSpec = makeSpec(
    dark = false,
    Color(0xFF3F6E9E),
    Color(0xFFFFFFFF),
    Color(0xFFD8E6F2),
    Color(0xFF16324C),
    Color(0xFF64798C),
    Color(0xFF7FA8C9),
    Color(0xFFEEF3F7),
    Color(0xFFF8FBFD),
    Color(0xFFE0EAF2),
    Color(0xFF1C2A38),
    Color(0xFF52687C),
    Color(0xFFB9CBDC),
    Color(0xFFF4F8FB),
    Color(0xFFDDE8F1),
    Color(0xFF5B84AE)
)

private val MonokromSpec = makeSpec(
    dark = false,
    Color(0xFF111111),
    Color(0xFFFFFFFF),
    Color(0xFFE4E4E4),
    Color(0xFF111111),
    Color(0xFF555555),
    Color(0xFF111111),
    Color(0xFFFAFAFA),
    Color(0xFFFFFFFF),
    Color(0xFFEDEDED),
    Color(0xFF111111),
    Color(0xFF555555),
    Color(0xFFCFCFCF),
    Color(0xFFFFFFFF),
    Color(0xFFECECEC),
    Color(0xFF111111)
)

private val NightDriveSpec = makeSpec(
    dark = true,
    Color(0xFFF5A623),
    Color(0xFF241300),
    Color(0xFF4A2E08),
    Color(0xFFFFE3B0),
    Color(0xFF7FA8D9),
    Color(0xFFE86A4A),
    Color(0xFF0A1226),
    Color(0xFF111C38),
    Color(0xFF1A294C),
    Color(0xFFEEF2FA),
    Color(0xFFA9BCE0),
    Color(0xFF33497A),
    Color(0xFF12204A),
    Color(0xFF050A18),
    Color(0xFFF5A623)
)

private val SenjaGurunSpec = makeSpec(
    dark = false,
    Color(0xFFB34A2E),
    Color(0xFFFFFFFF),
    Color(0xFFFBDED2),
    Color(0xFF5C1E0E),
    Color(0xFF8C5D3B),
    Color(0xFFD98A4A),
    Color(0xFFFBEEE1),
    Color(0xFFFFF7EC),
    Color(0xFFF4E2D0),
    Color(0xFF33190E),
    Color(0xFF71503E),
    Color(0xFFD8B49A),
    Color(0xFFFDF3E6),
    Color(0xFFF0D7BC),
    Color(0xFFD66B49)
)

private val SakuraKyotoSpec = makeSpec(
    dark = false,
    Color(0xFFC04A68),
    Color(0xFFFFFFFF),
    Color(0xFFF9DCE4),
    Color(0xFF57182C),
    Color(0xFF8C4A3C),
    Color(0xFF7A9B76),
    Color(0xFFFDF3F5),
    Color(0xFFFFF9FA),
    Color(0xFFF7E4E9),
    Color(0xFF331A20),
    Color(0xFF71505A),
    Color(0xFFDEC0C9),
    Color(0xFFFEF7F8),
    Color(0xFFF6DEE5),
    Color(0xFFD96C85)
)

private val DeepSpaceSpec = makeSpec(
    dark = true,
    Color(0xFFAFC7E8),
    Color(0xFF0A1626),
    Color(0xFF22365C),
    Color(0xFFDCE9FA),
    Color(0xFFE8D9A0),
    Color(0xFF8AA8D9),
    Color(0xFF050914),
    Color(0xFF0B1326),
    Color(0xFF14203C),
    Color(0xFFEAF0FA),
    Color(0xFFA3B4D4),
    Color(0xFF2C4066),
    Color(0xFF0D1832),
    Color(0xFF02040A),
    Color(0xFF7FA8D9)
)

private val TamanBotaniSpec = makeSpec(
    dark = false,
    Color(0xFF3E6B42),
    Color(0xFFFFFFFF),
    Color(0xFFDCE9D8),
    Color(0xFF1C331E),
    Color(0xFF8C7440),
    Color(0xFF6B9377),
    Color(0xFFF4F7EE),
    Color(0xFFFBFDF7),
    Color(0xFFE6EDDC),
    Color(0xFF22301E),
    Color(0xFF55684E),
    Color(0xFFBCCDB0),
    Color(0xFFF8FBF2),
    Color(0xFFE2EBD4),
    Color(0xFF6B9377)
)

private val ChronographSpec = makeSpec(
    dark = true,
    Color(0xFFC8AE5E),
    Color(0xFF1C1807),
    Color(0xFF3E3619),
    Color(0xFFF5EAB8),
    Color(0xFF8AA187),
    Color(0xFFD9C47E),
    Color(0xFF0F1410),
    Color(0xFF171F18),
    Color(0xFF202B22),
    Color(0xFFEDF1EB),
    Color(0xFFB1BEB0),
    Color(0xFF455747),
    Color(0xFF18241A),
    Color(0xFF0A0F0B),
    Color(0xFFC8AE5E)
)

private val LacquerGiokSpec = makeSpec(
    dark = true,
    Color(0xFF3ECF8E),
    Color(0xFF04231A),
    Color(0xFF144734),
    Color(0xFFC2F5DF),
    Color(0xFFD6BA73),
    Color(0xFF7AD8B0),
    Color(0xFF071A14),
    Color(0xFF0E2A20),
    Color(0xFF173D2E),
    Color(0xFFE9F5F0),
    Color(0xFFA7C4B8),
    Color(0xFF2E5C4A),
    Color(0xFF0D2E22),
    Color(0xFF030F0B),
    Color(0xFF3ECF8E)
)

private val KedaiKopiSpec = makeSpec(
    dark = true,
    Color(0xFFD9A05B),
    Color(0xFF241300),
    Color(0xFF4A2E12),
    Color(0xFFF7E3C2),
    Color(0xFFA9713F),
    Color(0xFFE8C48A),
    Color(0xFF1C120B),
    Color(0xFF2A1B11),
    Color(0xFF3A2718),
    Color(0xFFF5EAD9),
    Color(0xFFC9AC8A),
    Color(0xFF5C4030),
    Color(0xFF2E1D12),
    Color(0xFF120B07),
    Color(0xFFD9A05B)
)

private val TokoVinylSpec = makeSpec(
    dark = false,
    Color(0xFF8A4E24),
    Color(0xFFFFFFFF),
    Color(0xFFF3DFC8),
    Color(0xFF47280B),
    Color(0xFF3E2A1A),
    Color(0xFFB8862B),
    Color(0xFFF7EFE3),
    Color(0xFFFDFAF3),
    Color(0xFFEFE2CE),
    Color(0xFF2E1E10),
    Color(0xFF6B5138),
    Color(0xFFD3BC9C),
    Color(0xFFFBF4E6),
    Color(0xFFEDDCBE),
    Color(0xFF9A5B2E)
)

private val EnbeesSignatureSpec = ThemeSpec(
    // Burnt-wood palette chosen by the owner: tan / caramel / walnut /
    // charcoal-brown / near-black. Deliberately less yellow than the
    // old champagne gold.
    colorScheme = darkColorScheme(
        primary = Color(0xFFC08A52),
        onPrimary = Color(0xFF1D120A),
        primaryContainer = Color(0xFF4B2D18),
        onPrimaryContainer = Color(0xFFEBD3B3),
        secondary = Color(0xFF9A683C),
        onSecondary = Color(0xFF1D120A),
        secondaryContainer = Color(0xFF33241A),
        onSecondaryContainer = Color(0xFFDEC39E),
        tertiary = Color(0xFFB57A45),
        onTertiary = Color(0xFF1D120A),
        tertiaryContainer = Color(0xFF3B2A1C),
        onTertiaryContainer = Color(0xFFE8CFA8),
        background = Color(0xFF171210),
        onBackground = Color(0xFFF1E4D3),
        surface = Color(0xFF1E1713),
        onSurface = Color(0xFFF1E4D3),
        surfaceVariant = Color(0xFF33261D),
        onSurfaceVariant = Color(0xFFC4A98C),
        surfaceContainerLowest = Color(0xFF100C0A),
        surfaceContainerLow = Color(0xFF1B1411),
        surfaceContainer = Color(0xFF241B16),
        surfaceContainerHigh = Color(0xFF2E2119),
        surfaceContainerHighest = Color(0xFF3B2A20),
        outline = Color(0xFF6B4A33),
        outlineVariant = Color(0xFF453122),
        error = Color(0xFFE5736B),
        errorContainer = Color(0xFF4A1E1A)
    ),
    accents = EnbeesAccents(
        goldAccent = Color(0xFFC08A52),
        goldSoft = Color(0xFFD9B98C),
        hiResGoldBg = Color(0xFF3A281A),
        hiResGoldText = Color(0xFFEBD3B3),
        cardBorder = Color(0xFF4E3826),
        espressoDepth = Color(0xFF171210),
        tributeBody = Color(0xFFE9DCC8),
        bgGradientTop = Color(0xFF2A1B12),
        bgGradientMid = Color(0xFF171210),
        bgGradientBottom = Color(0xFF0E0B09),
        bgAmbientGlow = Color(0xFF9A683C)
    )
)

private val RoyalManuscriptSpec = ThemeSpec(
    colorScheme = lightColorScheme(
        primary = Color(0xFF6E1423),
        onPrimary = Color(0xFFFFF6E3),
        primaryContainer = Color(0xFFEAD9AE),
        onPrimaryContainer = Color(0xFF4A2E12),
        secondary = Color(0xFFA97B1F),
        onSecondary = Color(0xFFFFF8E8),
        secondaryContainer = Color(0xFFF0DFB2),
        onSecondaryContainer = Color(0xFF5C3A14),
        tertiary = Color(0xFF355E3B),
        onTertiary = Color(0xFFF2F7EC),
        tertiaryContainer = Color(0xFFDCE8CF),
        onTertiaryContainer = Color(0xFF23402A),
        background = Color(0xFFF3E7CF),
        onBackground = Color(0xFF2E1D12),
        surface = Color(0xFFFBF3DF),
        onSurface = Color(0xFF2E1D12),
        surfaceVariant = Color(0xFFE7D6B4),
        onSurfaceVariant = Color(0xFF6B4E2E),
        surfaceContainerLowest = Color(0xFFFAF0D8),
        surfaceContainerLow = Color(0xFFF7EBD2),
        surfaceContainer = Color(0xFFF1E0BC),
        surfaceContainerHigh = Color(0xFFEAD3A8),
        surfaceContainerHighest = Color(0xFFE0C48F),
        outline = Color(0xFFB99B62),
        outlineVariant = Color(0xFFD8BE8A),
        error = Color(0xFF9E2B25),
        errorContainer = Color(0xFFF3D2C8)
    ),
    accents = EnbeesAccents(
        goldAccent = Color(0xFFA97B1F),
        goldSoft = Color(0xFF5C3A14),
        hiResGoldBg = Color(0xFFEAD9AE),
        hiResGoldText = Color(0xFF6E1423),
        cardBorder = Color(0xFFC9AE77),
        espressoDepth = Color(0xFFFBF3DF),
        tributeBody = Color(0xFF3A2818),
        bgGradientTop = Color(0xFFFAF0D8),
        bgGradientMid = Color(0xFFF3E3C2),
        bgGradientBottom = Color(0xFFEAD3A8),
        bgAmbientGlow = Color(0xFFB8860B)
    )
)

private fun themeSpecFor(option: AppThemeOption): ThemeSpec = when (option) {
    AppThemeOption.ENBEES_SIGNATURE -> EnbeesSignatureSpec
    AppThemeOption.ROYAL_MANUSCRIPT -> RoyalManuscriptSpec
    AppThemeOption.CYBERPUNK_NEON -> CyberpunkNeonSpec
    AppThemeOption.PREAMP_RACK -> PreampRackSpec
    AppThemeOption.SYNTHWAVE -> SynthwaveSpec
    AppThemeOption.KASET_WALKMAN -> KasetWalkmanSpec
    AppThemeOption.PUTIH_BERSIH -> PutihBersihSpec
    AppThemeOption.HITAM_OLED -> HitamOledSpec
    AppThemeOption.TOKYO_SIGNAL -> TokyoSignalSpec
    AppThemeOption.BIRU_ABU_LEMBUT -> BiruAbuLembutSpec
    AppThemeOption.MONOKROM -> MonokromSpec
    AppThemeOption.NIGHT_DRIVE -> NightDriveSpec
    AppThemeOption.SENJA_GURUN -> SenjaGurunSpec
    AppThemeOption.SAKURA_KYOTO -> SakuraKyotoSpec
    AppThemeOption.DEEP_SPACE -> DeepSpaceSpec
    AppThemeOption.TAMAN_BOTANI -> TamanBotaniSpec
    AppThemeOption.CHRONOGRAPH -> ChronographSpec
    AppThemeOption.LACQUER_GIOK -> LacquerGiokSpec
    AppThemeOption.KEDAI_KOPI -> KedaiKopiSpec
    AppThemeOption.TOKO_VINYL -> TokoVinylSpec
}

/** Plain ARGB palette for the home-screen widget (RemoteViews cannot
 * read Compose colors, so the widget renders from these ints). */
data class WidgetThemeColors(
    val bgTop: Int,
    val bgMid: Int,
    val bgBottom: Int,
    val accent: Int,
    val onAccent: Int,
    val text: Int,
    val mutedText: Int,
    val isDark: Boolean
)

fun widgetColorsFor(option: AppThemeOption): WidgetThemeColors {
    val spec = themeSpecFor(option)
    val accents = spec.accents
    return WidgetThemeColors(
        bgTop = accents.bgGradientTop.toArgb(),
        bgMid = accents.bgGradientMid.toArgb(),
        bgBottom = accents.bgGradientBottom.toArgb(),
        accent = accents.goldAccent.toArgb(),
        onAccent = spec.colorScheme.onPrimary.toArgb(),
        text = spec.colorScheme.onBackground.toArgb(),
        mutedText = spec.colorScheme.onSurfaceVariant.toArgb(),
        isDark = option.isDark
    )
}

fun backgroundGradientColorsFor(option: AppThemeOption): Triple<Color, Color, Color> {
    val accents = themeSpecFor(option).accents
    return Triple(accents.bgGradientTop, accents.bgGradientMid, accents.bgGradientBottom)
}

@Immutable
data class EnbeesAccents(
    val goldAccent: Color,
    val goldSoft: Color,
    val hiResGoldBg: Color,
    val hiResGoldText: Color,
    val cardBorder: Color,
    val espressoDepth: Color,
    val tributeBody: Color = SoftIvoryBody,
    val bgGradientTop: Color = espressoDepth,
    val bgGradientMid: Color = espressoDepth,
    val bgGradientBottom: Color = espressoDepth,
    val bgAmbientGlow: Color = goldAccent
)

val LocalEnbeesAccents = staticCompositionLocalOf {
    EnbeesSignatureSpec.accents
}

val LocalAppThemeOption = staticCompositionLocalOf {
    AppThemeOption.ENBEES_SIGNATURE
}

/**
 * Version stamp of the user's custom theme wallpaper photo (0 = none).
 * When set, the backdrop paints that photo full-bleed instead of the
 * theme mood artwork; the palette stays the selected theme's.
 */
val LocalCustomThemeWallpaperVersion = staticCompositionLocalOf { 0L }

/**
 * Applies a subtle, classic multi-stop vertical gradient with a delicate ambient glow
 * tailored to the currently active Enbees theme.
 */
fun Modifier.enbeesClassicBackdrop(): Modifier = composed {
    val accents = LocalEnbeesAccents.current
    val themeOption = LocalAppThemeOption.current
    val context = LocalContext.current
    val isDark = accents.bgGradientBottom.luminance() < 0.45f
    // Mood artwork instead of thin vector ornaments (user direction
    // 2026-12-27): the mockup-derived images are pre-blurred, so what
    // shows is each theme's atmosphere and colour field, never fake UI.
    // Decoded off the main thread; the gradient paints first meanwhile.
    val customWallpaperVersion = LocalCustomThemeWallpaperVersion.current
    val customBitmap = rememberCustomWallpaperBitmap(
        CustomWallpaperSlot.THEME,
        customWallpaperVersion
    )
    val backdropBitmap by produceState<ImageBitmap?>(null, themeOption) {
        value = themeOption.backgroundAsset?.let { asset ->
            withContext(Dispatchers.IO) {
                runCatching {
                    val b64 = context.assets.open(asset).bufferedReader().use { it.readText() }
                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }.getOrNull()
            }
        }
    }
    drawWithCache {
        val linear = Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to accents.bgGradientTop,
                0.48f to accents.bgGradientMid,
                1.0f to accents.bgGradientBottom
            ),
            start = Offset(0f, 0f),
            end = Offset(size.width * 0.25f, size.height)
        )
        // Readability scrim over the artwork: stronger at the bottom
        // where lists and the nav bar sit.
        // A user photo is not pre-blurred like the mood artwork, so its
        // scrim is stronger to keep lists and headers readable.
        val hasCustomPhoto = customBitmap != null
        val scrim = Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to accents.bgGradientTop.copy(
                    alpha = if (hasCustomPhoto) 0.52f else if (isDark) 0.34f else 0.42f
                ),
                0.55f to accents.bgGradientMid.copy(
                    alpha = if (hasCustomPhoto) 0.66f else if (isDark) 0.48f else 0.56f
                ),
                1.0f to accents.bgGradientBottom.copy(
                    alpha = if (hasCustomPhoto) 0.84f else if (isDark) 0.66f else 0.72f
                )
            )
        )
        val topAmbient = Brush.radialGradient(
            colors = listOf(
                accents.bgAmbientGlow.copy(alpha = if (isDark) 0.11f else 0.13f),
                Color.Transparent
            ),
            center = Offset(size.width * 0.85f, size.height * 0.06f),
            radius = size.maxDimension * 0.62f
        )
        onDrawBehind {
            drawRect(brush = linear)
            val bitmap = customBitmap ?: backdropBitmap
            if (bitmap != null && size.width > 0f && size.height > 0f) {
                // Centre-crop fill.
                val scale = maxOf(size.width / bitmap.width, size.height / bitmap.height)
                val dstW = (bitmap.width * scale).toInt().coerceAtLeast(1)
                val dstH = (bitmap.height * scale).toInt().coerceAtLeast(1)
                drawImage(
                    image = bitmap,
                    dstOffset = IntOffset(
                        ((size.width - dstW) / 2f).toInt(),
                        ((size.height - dstH) / 2f).toInt()
                    ),
                    dstSize = IntSize(dstW, dstH)
                )
                drawRect(brush = scrim)
            }
            drawRect(brush = topAmbient)
        }
    }
}


private fun DrawScope.drawOrnamentDiamond(center: Offset, radius: Float, color: Color, filled: Boolean = false) {
    val path = androidx.compose.ui.graphics.Path().apply {
        moveTo(center.x, center.y - radius)
        lineTo(center.x + radius, center.y)
        lineTo(center.x, center.y + radius)
        lineTo(center.x - radius, center.y)
        close()
    }
    if (filled) drawPath(path, color) else drawPath(path, color, style = Stroke(width = 1.4f))
}

/**
 * Ornamental divider under screen headers, in the active theme's language.
 * Counts/shapes differ per personality; the backdrop itself is mood artwork.
 */
@Composable
fun EnbeesThemeOrnamentDivider(modifier: Modifier = Modifier) {
    val accents = LocalEnbeesAccents.current
    val personality = LocalAppThemeOption.current.personality
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .height(16.dp)
    ) {
        val w = size.width
        val cy = size.height / 2f
        val color = accents.goldAccent
        val line = color.copy(alpha = 0.65f)
        val faint = color.copy(alpha = 0.35f)
        when (personality) {
            ThemePersonality.ROYAL_FRAME, ThemePersonality.JADE_BAMBOO -> {
                drawLine(line, Offset(0f, cy), Offset(w * 0.42f, cy), strokeWidth = 1.6f)
                drawLine(line, Offset(w * 0.58f, cy), Offset(w, cy), strokeWidth = 1.6f)
                drawLine(faint, Offset(0f, cy + 4.dp.toPx()), Offset(w * 0.42f, cy + 4.dp.toPx()), strokeWidth = 1f)
                drawLine(faint, Offset(w * 0.58f, cy + 4.dp.toPx()), Offset(w, cy + 4.dp.toPx()), strokeWidth = 1f)
                drawOrnamentDiamond(Offset(w / 2f, cy + 2.dp.toPx()), 6.dp.toPx(), line, filled = true)
                drawOrnamentDiamond(Offset(w * 0.46f, cy + 2.dp.toPx()), 3.5.dp.toPx(), faint)
                drawOrnamentDiamond(Offset(w * 0.54f, cy + 2.dp.toPx()), 3.5.dp.toPx(), faint)
            }
            ThemePersonality.SIGNATURE_RINGS, ThemePersonality.VINYL_SHELVES, ThemePersonality.OLED_MINIMAL -> {
                drawLine(faint, Offset(0f, cy), Offset(w * 0.40f, cy), strokeWidth = 1.4f)
                drawLine(faint, Offset(w * 0.60f, cy), Offset(w, cy), strokeWidth = 1.4f)
                listOf(0.46f, 0.50f, 0.54f).forEachIndexed { index, fraction ->
                    drawCircle(if (index == 1) line else faint, if (index == 1) 6.dp.toPx() else 4.dp.toPx(), Offset(w * fraction, cy), style = Stroke(width = 1.6f))
                }
                drawCircle(line, 2f, Offset(w / 2f, cy))
            }
            ThemePersonality.CHRONOGRAPH_TICKS, ThemePersonality.PREAMP_PANEL, ThemePersonality.MONO_BARS, ThemePersonality.SIGNAL_GRID -> {
                val count = 28
                repeat(count) { index ->
                    val x = w * index / (count - 1)
                    val long = index % 4 == 0
                    drawLine(if (long) line else faint,
                        Offset(x, cy - if (long) 6.dp.toPx() else 3.5.dp.toPx()),
                        Offset(x, cy + if (long) 6.dp.toPx() else 3.5.dp.toPx()),
                        strokeWidth = if (long) 2f else 1.2f)
                }
            }
            ThemePersonality.BOTANICAL_STEMS, ThemePersonality.SAKURA_PETALS -> {
                repeat(7) { index ->
                    val cx = w * (0.08f + index * 0.14f)
                    drawArc(if (index % 2 == 0) line else faint, 180f, 180f, false,
                        Offset(cx - 16.dp.toPx(), cy - 8.dp.toPx()), Size(32.dp.toPx(), 16.dp.toPx()), style = Stroke(width = 1.6f))
                }
            }
            ThemePersonality.CYBERPUNK_GRID, ThemePersonality.SYNTHWAVE_SUN, ThemePersonality.NIGHT_ROAD -> {
                drawLine(line, Offset(0f, cy), Offset(w * 0.44f, cy), strokeWidth = 2f)
                drawLine(faint, Offset(w * 0.44f, cy), Offset(w * 0.56f, cy - 6.dp.toPx()), strokeWidth = 2f)
                drawLine(line, Offset(w * 0.56f, cy - 6.dp.toPx()), Offset(w, cy - 6.dp.toPx()), strokeWidth = 2f)
                drawLine(faint, Offset(0f, cy + 5.dp.toPx()), Offset(w, cy + 5.dp.toPx()), strokeWidth = 1f)
            }
            ThemePersonality.WALKMAN_STRIPES, ThemePersonality.CALM_LINES, ThemePersonality.COFFEE_STEAM -> {
                repeat(3) { index ->
                    val y = cy - 4.dp.toPx() + index * 4.dp.toPx()
                    drawLine(if (index == 1) line else faint, Offset(0f, y), Offset(w, y), strokeWidth = if (index == 1) 2.2f else 1.2f)
                }
            }
            ThemePersonality.DESERT_HORIZON, ThemePersonality.DEEP_SPACE_ORBIT -> {
                drawLine(line, Offset(0f, cy + 4.dp.toPx()), Offset(w, cy + 4.dp.toPx()), strokeWidth = 1.6f)
                drawLine(faint, Offset(0f, cy + 7.dp.toPx()), Offset(w, cy + 7.dp.toPx()), strokeWidth = 1f)
                drawCircle(line, 6.dp.toPx(), Offset(w / 2f, cy - 1.dp.toPx()), style = Stroke(width = 1.6f))
                drawCircle(faint, 3.dp.toPx(), Offset(w / 2f, cy - 1.dp.toPx()))
            }
            ThemePersonality.CLEAN_MINIMAL -> {
                drawLine(faint, Offset(w * 0.30f, cy), Offset(w * 0.70f, cy), strokeWidth = 1.2f)
                drawCircle(line, 2.5f, Offset(w / 2f, cy))
            }
        }
    }
}

/** Surface material of a theme: how cards, artwork, badges and the nav bar are built. */
enum class CardTexture {
    NONE, PARCHMENT_LINES, VINYL_RINGS, GILDED_RULES, HATCH, WAVES, TICKS, BLOOM, FACETS, HORIZON
}

data class ThemeMaterial(
    val cardRadius: Dp,
    val artworkRadius: Dp,
    val borderWidth: Dp,
    val doubleBorder: Boolean,
    val texture: CardTexture,
    val badgeRadius: Dp,
    val navRadius: Dp
)

fun materialForTheme(option: AppThemeOption): ThemeMaterial = when (option.personality) {
    // Glass capsule over vinyl-black: very round.
    ThemePersonality.SIGNATURE_RINGS -> ThemeMaterial(24.dp, 16.dp, 1.dp, false, CardTexture.NONE, 50.dp, 32.dp)
    // A page from a royal manuscript: near-square corners, double gilded border.
    ThemePersonality.ROYAL_FRAME -> ThemeMaterial(8.dp, 4.dp, 1.2.dp, true, CardTexture.NONE, 3.dp, 14.dp)
    // Angular technical panels: cyberpunk, preamp rack, monochrome bars.
    ThemePersonality.CYBERPUNK_GRID, ThemePersonality.PREAMP_PANEL, ThemePersonality.MONO_BARS, ThemePersonality.SIGNAL_GRID ->
        ThemeMaterial(6.dp, 4.dp, 1.dp, false, CardTexture.NONE, 3.dp, 12.dp)
    // Retro plastic / paper label rounding.
    ThemePersonality.WALKMAN_STRIPES, ThemePersonality.VINYL_SHELVES, ThemePersonality.COFFEE_STEAM ->
        ThemeMaterial(16.dp, 10.dp, 0.9.dp, false, CardTexture.NONE, 8.dp, 24.dp)
    // Super-simple minimal: clean white / OLED black / calm lines.
    ThemePersonality.CLEAN_MINIMAL, ThemePersonality.OLED_MINIMAL, ThemePersonality.CALM_LINES ->
        ThemeMaterial(20.dp, 14.dp, 0.75.dp, false, CardTexture.NONE, 50.dp, 32.dp)
    // Soft organic rounding.
    ThemePersonality.BOTANICAL_STEMS, ThemePersonality.SAKURA_PETALS ->
        ThemeMaterial(26.dp, 18.dp, 0.75.dp, false, CardTexture.NONE, 50.dp, 32.dp)
    // Horizon / orbit themes: medium-soft.
    ThemePersonality.SYNTHWAVE_SUN, ThemePersonality.DESERT_HORIZON, ThemePersonality.DEEP_SPACE_ORBIT, ThemePersonality.NIGHT_ROAD ->
        ThemeMaterial(18.dp, 12.dp, 0.85.dp, false, CardTexture.NONE, 10.dp, 26.dp)
    // Precision instruments and lacquer: tighter, firmer border.
    ThemePersonality.CHRONOGRAPH_TICKS, ThemePersonality.JADE_BAMBOO ->
        ThemeMaterial(12.dp, 8.dp, 1.dp, false, CardTexture.NONE, 6.dp, 18.dp)
}

/**
 * Cards stay clean floating paper: ornaments live on the backdrop and the
 * header divider only, never inside cards. Kept as a no-op so call sites
 * stay unchanged if a subtle texture ever returns.
 */
@Suppress("UNUSED_PARAMETER")
fun Modifier.enbeesCardTexture(material: ThemeMaterial, color: Color): Modifier = this

/** Corner language per theme family. */
fun shapesForTheme(option: AppThemeOption): Shapes = when (option.personality) {
    ThemePersonality.SIGNATURE_RINGS -> Shapes(
        extraSmall = RoundedCornerShape(14.dp), small = RoundedCornerShape(20.dp),
        medium = RoundedCornerShape(28.dp), large = RoundedCornerShape(36.dp),
        extraLarge = RoundedCornerShape(44.dp)
    )
    ThemePersonality.ROYAL_FRAME -> Shapes(
        extraSmall = RoundedCornerShape(3.dp), small = RoundedCornerShape(5.dp),
        medium = RoundedCornerShape(8.dp), large = RoundedCornerShape(12.dp),
        extraLarge = RoundedCornerShape(16.dp)
    )
    ThemePersonality.CYBERPUNK_GRID, ThemePersonality.PREAMP_PANEL, ThemePersonality.MONO_BARS, ThemePersonality.SIGNAL_GRID -> Shapes(
        extraSmall = RoundedCornerShape(2.dp), small = RoundedCornerShape(4.dp),
        medium = RoundedCornerShape(6.dp), large = RoundedCornerShape(10.dp),
        extraLarge = RoundedCornerShape(14.dp)
    )
    ThemePersonality.BOTANICAL_STEMS, ThemePersonality.SAKURA_PETALS -> Shapes(
        extraSmall = RoundedCornerShape(12.dp), small = RoundedCornerShape(18.dp),
        medium = RoundedCornerShape(26.dp), large = RoundedCornerShape(34.dp),
        extraLarge = RoundedCornerShape(42.dp)
    )
    ThemePersonality.CLEAN_MINIMAL, ThemePersonality.OLED_MINIMAL, ThemePersonality.CALM_LINES -> Shapes(
        extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(16.dp),
        medium = RoundedCornerShape(22.dp), large = RoundedCornerShape(30.dp),
        extraLarge = RoundedCornerShape(38.dp)
    )
    ThemePersonality.WALKMAN_STRIPES, ThemePersonality.VINYL_SHELVES, ThemePersonality.COFFEE_STEAM,
    ThemePersonality.SYNTHWAVE_SUN, ThemePersonality.DESERT_HORIZON, ThemePersonality.DEEP_SPACE_ORBIT,
    ThemePersonality.NIGHT_ROAD -> Shapes(
        extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp),
        extraLarge = RoundedCornerShape(32.dp)
    )
    ThemePersonality.CHRONOGRAPH_TICKS, ThemePersonality.JADE_BAMBOO -> Shapes(
        extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(10.dp),
        medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(20.dp),
        extraLarge = RoundedCornerShape(26.dp)
    )
}


val EnbeesShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun EnbeesAudioTheme(
    themeOption: AppThemeOption = AppThemeOption.ENBEES_SIGNATURE,
    darkTheme: Boolean = themeOption.isDark,
    customThemeWallpaperVersion: Long = 0L,
    content: @Composable () -> Unit
) {
    val spec = themeSpecFor(themeOption)
    val effectiveIsDark = themeOption.isDark

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !effectiveIsDark
                    isAppearanceLightNavigationBars = !effectiveIsDark
                }
            }
        }
    }

    CompositionLocalProvider(
        LocalEnbeesAccents provides spec.accents,
        LocalAppThemeOption provides themeOption,
        LocalCustomThemeWallpaperVersion provides customThemeWallpaperVersion
    ) {
        MaterialTheme(
            colorScheme = spec.colorScheme,
            typography = typographyForTheme(themeOption),
            shapes = shapesForTheme(themeOption),
            content = content
        )
    }
}

