package com.example.ui.theme

import android.app.Activity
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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

/** The visual character of a theme beyond its palette: backdrop motif and corner language. */
enum class ThemePersonality {
    SIGNATURE_RINGS,
    ROYAL_FRAME,
    CLASSIC_GLOW,
    VELVET_BLOOM,
    FORGE_HATCH,
    OCEAN_WAVES,
    CHRONOGRAPH_TICKS,
    BOTANICAL,
    GILDED_LINES,
    FACETS,
    HORIZON
}

enum class AppThemeOption(
    val isDark: Boolean,
    val previewBg: Color,
    val previewPrimary: Color,
    val previewSecondary: Color
) {
    ENBEES_SIGNATURE(
        isDark = true,
        previewBg = Color(0xFF0B0908),
        previewPrimary = Color(0xFFD4AF37),
        previewSecondary = Color(0xFFF0D98C)
    ),
    ROYAL_MANUSCRIPT(
        isDark = false,
        previewBg = Color(0xFFF3E7CF),
        previewPrimary = Color(0xFF6E1423),
        previewSecondary = Color(0xFFA97B1F)
    ),
    ESPRESSO_GOLD(
        isDark = true,
        previewBg = EspressoBackground,
        previewPrimary = ChampagneGold,
        previewSecondary = WarmGoldMid
    ),
    ROSEWOOD_QUARTZ(
        isDark = false,
        previewBg = Color(0xFFFDF6F8),
        previewPrimary = Color(0xFFB84A6F),
        previewSecondary = Color(0xFF742442)
    ),
    VELVET_BURGUNDY(
        isDark = true,
        previewBg = Color(0xFF150B10),
        previewPrimary = Color(0xFFE091A6),
        previewSecondary = Color(0xFFF6CFD9)
    ),
    IVORY_CHAMPAGNE(
        isDark = false,
        previewBg = ParchmentBackground,
        previewPrimary = AntiqueGoldPrimary,
        previewSecondary = DeepBronzeText
    ),
    OBSIDIAN_FORGE(
        isDark = true,
        previewBg = Color(0xFF0D0F12),
        previewPrimary = Color(0xFFE67A3C),
        previewSecondary = Color(0xFFF5BA90)
    ),
    MIDNIGHT_SAPPHIRE(
        isDark = true,
        previewBg = Color(0xFF0A101B),
        previewPrimary = Color(0xFFD6B265),
        previewSecondary = Color(0xFFF2DFA8)
    ),
    CRIMSON_ONYX(
        isDark = true,
        previewBg = Color(0xFF0C090A),
        previewPrimary = Color(0xFFE04A5C),
        previewSecondary = Color(0xFFF7B4BC)
    ),
    CHRONOGRAPH_OLIVE(
        isDark = true,
        previewBg = Color(0xFF0F1410),
        previewPrimary = Color(0xFFC8AE5E),
        previewSecondary = Color(0xFFEAE0AD)
    ),
    PEARL_SAGE(
        isDark = false,
        previewBg = Color(0xFFF5F7F2),
        previewPrimary = Color(0xFF4E6E58),
        previewSecondary = Color(0xFF273D2E)
    ),
    IMPERIAL_JADE(
        isDark = true,
        previewBg = Color(0xFF081410),
        previewPrimary = Color(0xFF4FC494),
        previewSecondary = Color(0xFFBFEFD9)
    ),
    OBSIDIAN_GOLD(
        isDark = true,
        previewBg = Color(0xFF050506),
        previewPrimary = Color(0xFFE5BF52),
        previewSecondary = Color(0xFFF7E5A8)
    ),
    AMETHYST_NOIR(
        isDark = true,
        previewBg = Color(0xFF0D0915),
        previewPrimary = Color(0xFFB985FA),
        previewSecondary = Color(0xFFE8D5FF)
    ),
    OCEANIC_TEAL(
        isDark = true,
        previewBg = Color(0xFF061317),
        previewPrimary = Color(0xFF44C7CE),
        previewSecondary = Color(0xFFB9F2F5)
    ),
    SUNSET_TERRACOTTA(
        isDark = false,
        previewBg = Color(0xFFFCF5F0),
        previewPrimary = Color(0xFFC25638),
        previewSecondary = Color(0xFF6B2816)
    ),
    ARCTIC_PLATINUM(
        isDark = false,
        previewBg = Color(0xFFF4F7FB),
        previewPrimary = Color(0xFF2F6396),
        previewSecondary = Color(0xFF1A3A5C)
    ),
    HONEY_AMBER(
        isDark = false,
        previewBg = Color(0xFFFDF8EE),
        previewPrimary = Color(0xFFB86B14),
        previewSecondary = Color(0xFF5E3406)
    );

    val personality: ThemePersonality
        get() = when (this) {
            ENBEES_SIGNATURE -> ThemePersonality.SIGNATURE_RINGS
            ROYAL_MANUSCRIPT -> ThemePersonality.ROYAL_FRAME
            ESPRESSO_GOLD, IVORY_CHAMPAGNE, HONEY_AMBER -> ThemePersonality.CLASSIC_GLOW
            ROSEWOOD_QUARTZ, VELVET_BURGUNDY -> ThemePersonality.VELVET_BLOOM
            AMETHYST_NOIR -> ThemePersonality.FACETS
            OBSIDIAN_FORGE, CRIMSON_ONYX -> ThemePersonality.FORGE_HATCH
            MIDNIGHT_SAPPHIRE, OCEANIC_TEAL, ARCTIC_PLATINUM -> ThemePersonality.OCEAN_WAVES
            CHRONOGRAPH_OLIVE -> ThemePersonality.CHRONOGRAPH_TICKS
            PEARL_SAGE, IMPERIAL_JADE -> ThemePersonality.BOTANICAL
            OBSIDIAN_GOLD -> ThemePersonality.GILDED_LINES
            SUNSET_TERRACOTTA -> ThemePersonality.HORIZON
        }

    fun toggledCounterpart(): AppThemeOption = when (this) {
        ENBEES_SIGNATURE -> ROYAL_MANUSCRIPT
        ROYAL_MANUSCRIPT -> ENBEES_SIGNATURE
        ESPRESSO_GOLD -> IVORY_CHAMPAGNE
        IVORY_CHAMPAGNE -> ESPRESSO_GOLD
        VELVET_BURGUNDY -> ROSEWOOD_QUARTZ
        ROSEWOOD_QUARTZ -> VELVET_BURGUNDY
        CHRONOGRAPH_OLIVE -> PEARL_SAGE
        PEARL_SAGE -> CHRONOGRAPH_OLIVE
        OBSIDIAN_GOLD -> HONEY_AMBER
        HONEY_AMBER -> OBSIDIAN_GOLD
        OBSIDIAN_FORGE -> SUNSET_TERRACOTTA
        SUNSET_TERRACOTTA -> OBSIDIAN_FORGE
        OCEANIC_TEAL -> ARCTIC_PLATINUM
        MIDNIGHT_SAPPHIRE -> ARCTIC_PLATINUM
        ARCTIC_PLATINUM -> OCEANIC_TEAL
        else -> if (isDark) ROYAL_MANUSCRIPT else ENBEES_SIGNATURE
    }

    companion object {
        fun fromKey(key: String?, darkFallback: Boolean = true): AppThemeOption {
            val match = entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
            if (match != null) return match
            return if (darkFallback) ENBEES_SIGNATURE else ROYAL_MANUSCRIPT
        }
    }
}

private data class ThemeSpec(
    val colorScheme: ColorScheme,
    val accents: EnbeesAccents
)

private val EspressoGoldSpec = ThemeSpec(
    colorScheme = darkColorScheme(
        primary = ChampagneGold,
        onPrimary = DeepEspressoOnGold,
        primaryContainer = AntiqueGoldContainer,
        onPrimaryContainer = WarmGoldHighlight,
        secondary = CaramelCopper,
        onSecondary = DarkCocoaOnSecondary,
        secondaryContainer = RoastedBronzeContainer,
        onSecondaryContainer = SoftCaramelText,
        tertiary = AmberHiRes,
        onTertiary = DarkBronzeOnTertiary,
        tertiaryContainer = HiResBadgeContainer,
        onTertiaryContainer = WarmGoldHighlight,
        background = EspressoBackground,
        onBackground = IvoryOnSurface,
        surface = WalnutSurface,
        onSurface = IvoryOnSurface,
        surfaceVariant = MahoganyContainer,
        onSurfaceVariant = MutedSandOnVariant,
        surfaceContainerLowest = EspressoBackground,
        surfaceContainerLow = WalnutSurfaceLow,
        surfaceContainer = MahoganyContainer,
        surfaceContainerHigh = MahoganyContainerHigh,
        surfaceContainerHighest = MahoganyContainerHighest,
        outline = SubtleWalnutOutline,
        outlineVariant = HairlineWalnutOutline,
        error = WarmCrimsonError,
        errorContainer = DarkCrimsonContainer
    ),
    accents = EnbeesAccents(
        goldAccent = ChampagneGold,
        goldSoft = WarmGoldMid,
        hiResGoldBg = HiResBadgeContainer,
        hiResGoldText = AmberHiRes,
        cardBorder = HairlineWalnutOutline,
        espressoDepth = EspressoBackground,
        tributeBody = SoftIvoryBody,
        bgGradientTop = Color(0xFF1F1611),
        bgGradientMid = Color(0xFF130E0B),
        bgGradientBottom = Color(0xFF0A0807),
        bgAmbientGlow = Color(0xFFD4AF37)
    )
)

private val IvoryChampagneSpec = ThemeSpec(
    colorScheme = lightColorScheme(
        primary = AntiqueGoldPrimary,
        onPrimary = Color.White,
        primaryContainer = AntiqueGoldContainerLight,
        onPrimaryContainer = DeepBronzeText,
        secondary = RichCocoaSecondary,
        onSecondary = Color.White,
        secondaryContainer = LatteContainerHigh,
        onSecondaryContainer = EspressoOnLight,
        tertiary = AntiqueGoldPrimary,
        onTertiary = Color.White,
        tertiaryContainer = AntiqueGoldContainerLight,
        onTertiaryContainer = DeepBronzeText,
        background = ParchmentBackground,
        onBackground = EspressoOnLight,
        surface = CreamSurface,
        onSurface = EspressoOnLight,
        surfaceVariant = LatteContainer,
        onSurfaceVariant = WarmUmberVariant,
        surfaceContainerLowest = ParchmentBackground,
        surfaceContainerLow = CreamSurfaceLow,
        surfaceContainer = LatteContainer,
        surfaceContainerHigh = LatteContainerHigh,
        surfaceContainerHighest = SandOutlineLight,
        outline = SandOutlineLight,
        outlineVariant = LatteContainerHigh,
        error = WarmCrimsonError
    ),
    accents = EnbeesAccents(
        goldAccent = AntiqueGoldPrimary,
        goldSoft = DeepBronzeText,
        hiResGoldBg = AntiqueGoldContainerLight,
        hiResGoldText = DeepBronzeText,
        cardBorder = SandOutlineLight,
        espressoDepth = CreamSurface,
        tributeBody = EspressoOnLight,
        bgGradientTop = Color(0xFFFAF5EC),
        bgGradientMid = Color(0xFFF2E8D7),
        bgGradientBottom = Color(0xFFE9DCC6),
        bgAmbientGlow = Color(0xFFC8A045)
    )
)

private val RosewoodQuartzSpec = ThemeSpec(
    colorScheme = lightColorScheme(
        primary = Color(0xFFB84A6F),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFF9DCE6),
        onPrimaryContainer = Color(0xFF5D1732),
        secondary = Color(0xFF8C5A6B),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFF2DCE3),
        onSecondaryContainer = Color(0xFF3E1F2A),
        tertiary = Color(0xFFA86F4B),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFF7E5D7),
        onTertiaryContainer = Color(0xFF472914),
        background = Color(0xFFFDF6F8),
        onBackground = Color(0xFF2B1820),
        surface = Color(0xFFF7ECEF),
        onSurface = Color(0xFF2B1820),
        surfaceVariant = Color(0xFFF0E1E6),
        onSurfaceVariant = Color(0xFF6B505A),
        surfaceContainerLowest = Color(0xFFFDF6F8),
        surfaceContainerLow = Color(0xFFF6E9EE),
        surfaceContainer = Color(0xFFEFDFE5),
        surfaceContainerHigh = Color(0xFFE7D3DB),
        surfaceContainerHighest = Color(0xFFDDC5CE),
        outline = Color(0xFFD5B7C2),
        outlineVariant = Color(0xFFE8D4DC),
        error = Color(0xFFC63D4E)
    ),
    accents = EnbeesAccents(
        goldAccent = Color(0xFFB84A6F),
        goldSoft = Color(0xFF742442),
        hiResGoldBg = Color(0xFFF9DCE6),
        hiResGoldText = Color(0xFF5D1732),
        cardBorder = Color(0xFFE5CBD4),
        espressoDepth = Color(0xFFF7ECEF),
        tributeBody = Color(0xFF38202A),
        bgGradientTop = Color(0xFFFEF7F9),
        bgGradientMid = Color(0xFFF7E7ED),
        bgGradientBottom = Color(0xFFEED6DF),
        bgAmbientGlow = Color(0xFFCE6589)
    )
)

private val VelvetBurgundySpec = ThemeSpec(
    colorScheme = darkColorScheme(
        primary = Color(0xFFE091A6),
        onPrimary = Color(0xFF2B0C17),
        primaryContainer = Color(0xFF4E2032),
        onPrimaryContainer = Color(0xFFFAD8E1),
        secondary = Color(0xFFCFA08E),
        onSecondary = Color(0xFF2A150E),
        secondaryContainer = Color(0xFF3C2029),
        onSecondaryContainer = Color(0xFFF0D5CC),
        tertiary = Color(0xFFE6BE8A),
        onTertiary = Color(0xFF281B08),
        tertiaryContainer = Color(0xFF422922),
        onTertiaryContainer = Color(0xFFF8E1C5),
        background = Color(0xFF150B10),
        onBackground = Color(0xFFF7EBEE),
        surface = Color(0xFF201119),
        onSurface = Color(0xFFF7EBEE),
        surfaceVariant = Color(0xFF2C1822),
        onSurfaceVariant = Color(0xFFCBB1BA),
        surfaceContainerLowest = Color(0xFF150B10),
        surfaceContainerLow = Color(0xFF23131B),
        surfaceContainer = Color(0xFF2C1923),
        surfaceContainerHigh = Color(0xFF36202B),
        surfaceContainerHighest = Color(0xFF422835),
        outline = Color(0xFF563544),
        outlineVariant = Color(0xFF3B212E),
        error = Color(0xFFFF8993),
        errorContainer = Color(0xFF541C24)
    ),
    accents = EnbeesAccents(
        goldAccent = Color(0xFFE091A6),
        goldSoft = Color(0xFFF6CFD9),
        hiResGoldBg = Color(0xFF3B1E2B),
        hiResGoldText = Color(0xFFF6CFD9),
        cardBorder = Color(0xFF3E2230),
        espressoDepth = Color(0xFF150B10),
        tributeBody = Color(0xFFEADDE2),
        bgGradientTop = Color(0xFF28111B),
        bgGradientMid = Color(0xFF190B12),
        bgGradientBottom = Color(0xFF0E060A),
        bgAmbientGlow = Color(0xFFE091A6)
    )
)

private val ObsidianForgeSpec = ThemeSpec(
    colorScheme = darkColorScheme(
        primary = Color(0xFFE67A3C),
        onPrimary = Color(0xFF1E0D03),
        primaryContainer = Color(0xFF4E250E),
        onPrimaryContainer = Color(0xFFFFD3B8),
        secondary = Color(0xFF9EAAB8),
        onSecondary = Color(0xFF14191F),
        secondaryContainer = Color(0xFF252B33),
        onSecondaryContainer = Color(0xFFD6DFE8),
        tertiary = Color(0xFFF0A25E),
        onTertiary = Color(0xFF241203),
        tertiaryContainer = Color(0xFF3B2313),
        onTertiaryContainer = Color(0xFFFFDFC2),
        background = Color(0xFF0D0F12),
        onBackground = Color(0xFFEDEFF2),
        surface = Color(0xFF151920),
        onSurface = Color(0xFFEDEFF2),
        surfaceVariant = Color(0xFF1E232B),
        onSurfaceVariant = Color(0xFFA6B0BC),
        surfaceContainerLowest = Color(0xFF0D0F12),
        surfaceContainerLow = Color(0xFF171B22),
        surfaceContainer = Color(0xFF1E242D),
        surfaceContainerHigh = Color(0xFF272E39),
        surfaceContainerHighest = Color(0xFF323A47),
        outline = Color(0xFF424C5C),
        outlineVariant = Color(0xFF29303B),
        error = Color(0xFFFF7A70),
        errorContainer = Color(0xFF4F1D19)
    ),
    accents = EnbeesAccents(
        goldAccent = Color(0xFFE67A3C),
        goldSoft = Color(0xFFF5BA90),
        hiResGoldBg = Color(0xFF351F12),
        hiResGoldText = Color(0xFFF5BA90),
        cardBorder = Color(0xFF2B323D),
        espressoDepth = Color(0xFF0D0F12),
        tributeBody = Color(0xFFDDE1E6),
        bgGradientTop = Color(0xFF1C212A),
        bgGradientMid = Color(0xFF111419),
        bgGradientBottom = Color(0xFF080A0D),
        bgAmbientGlow = Color(0xFFE67A3C)
    )
)

private val MidnightSapphireSpec = ThemeSpec(
    colorScheme = darkColorScheme(
        primary = Color(0xFFD6B265),
        onPrimary = Color(0xFF1A1405),
        primaryContainer = Color(0xFF3C3016),
        onPrimaryContainer = Color(0xFFF7E5B4),
        secondary = Color(0xFF7B98C4),
        onSecondary = Color(0xFF0B1422),
        secondaryContainer = Color(0xFF1E2D45),
        onSecondaryContainer = Color(0xFFD3E1F7),
        tertiary = Color(0xFFE6CA83),
        onTertiary = Color(0xFF1F1704),
        tertiaryContainer = Color(0xFF2A3347),
        onTertiaryContainer = Color(0xFFF5E6B8),
        background = Color(0xFF0A101B),
        onBackground = Color(0xFFEAEFF7),
        surface = Color(0xFF121C2D),
        onSurface = Color(0xFFEAEFF7),
        surfaceVariant = Color(0xFF19263D),
        onSurfaceVariant = Color(0xFFA9B7CE),
        surfaceContainerLowest = Color(0xFF0A101B),
        surfaceContainerLow = Color(0xFF131D2F),
        surfaceContainer = Color(0xFF19263C),
        surfaceContainerHigh = Color(0xFF22314C),
        surfaceContainerHighest = Color(0xFF2C3E5E),
        outline = Color(0xFF3B4F73),
        outlineVariant = Color(0xFF23324B),
        error = Color(0xFFEB7B7B),
        errorContainer = Color(0xFF4D1E22)
    ),
    accents = EnbeesAccents(
        goldAccent = Color(0xFFD6B265),
        goldSoft = Color(0xFFF2DFA8),
        hiResGoldBg = Color(0xFF242F44),
        hiResGoldText = Color(0xFFF2DFA8),
        cardBorder = Color(0xFF273650),
        espressoDepth = Color(0xFF0A101B),
        tributeBody = Color(0xFFDCE2EC),
        bgGradientTop = Color(0xFF101E36),
        bgGradientMid = Color(0xFF0B1322),
        bgGradientBottom = Color(0xFF060A13),
        bgAmbientGlow = Color(0xFFD6B265)
    )
)

private val CrimsonOnyxSpec = ThemeSpec(
    colorScheme = darkColorScheme(
        primary = Color(0xFFE04A5C),
        onPrimary = Color(0xFF24060B),
        primaryContainer = Color(0xFF541720),
        onPrimaryContainer = Color(0xFFFFD6DA),
        secondary = Color(0xFFD4A656),
        onSecondary = Color(0xFF211705),
        secondaryContainer = Color(0xFF33231D),
        onSecondaryContainer = Color(0xFFF6DFB5),
        tertiary = Color(0xFFEB7D88),
        onTertiary = Color(0xFF29080C),
        tertiaryContainer = Color(0xFF3D1920),
        onTertiaryContainer = Color(0xFFFFD8DC),
        background = Color(0xFF0C090A),
        onBackground = Color(0xFFF4ECEE),
        surface = Color(0xFF171113),
        onSurface = Color(0xFFF4ECEE),
        surfaceVariant = Color(0xFF22191C),
        onSurfaceVariant = Color(0xFFC2B0B5),
        surfaceContainerLowest = Color(0xFF0C090A),
        surfaceContainerLow = Color(0xFF1A1315),
        surfaceContainer = Color(0xFF231A1D),
        surfaceContainerHigh = Color(0xFF2E2226),
        surfaceContainerHighest = Color(0xFF3A2B30),
        outline = Color(0xFF4E3A40),
        outlineVariant = Color(0xFF332429),
        error = Color(0xFFFF867C),
        errorContainer = Color(0xFF591B18)
    ),
    accents = EnbeesAccents(
        goldAccent = Color(0xFFE04A5C),
        goldSoft = Color(0xFFF7B4BC),
        hiResGoldBg = Color(0xFF3B181E),
        hiResGoldText = Color(0xFFF7B4BC),
        cardBorder = Color(0xFF352429),
        espressoDepth = Color(0xFF0C090A),
        tributeBody = Color(0xFFE4DCDD),
        bgGradientTop = Color(0xFF210E13),
        bgGradientMid = Color(0xFF120B0D),
        bgGradientBottom = Color(0xFF080607),
        bgAmbientGlow = Color(0xFFE04A5C)
    )
)

private val ChronographOliveSpec = ThemeSpec(
    colorScheme = darkColorScheme(
        primary = Color(0xFFC8AE5E),
        onPrimary = Color(0xFF1C1807),
        primaryContainer = Color(0xFF3E3619),
        onPrimaryContainer = Color(0xFFF5EAB8),
        secondary = Color(0xFF8AA187),
        onSecondary = Color(0xFF101910),
        secondaryContainer = Color(0xFF243024),
        onSecondaryContainer = Color(0xFFD5E3D3),
        tertiary = Color(0xFFD9C47E),
        onTertiary = Color(0xFF1F1B08),
        tertiaryContainer = Color(0xFF2B3529),
        onTertiaryContainer = Color(0xFFF2E6BC),
        background = Color(0xFF0F1410),
        onBackground = Color(0xFFEDF1EB),
        surface = Color(0xFF171F18),
        onSurface = Color(0xFFEDF1EB),
        surfaceVariant = Color(0xFF1F2A21),
        onSurfaceVariant = Color(0xFFB1BEB0),
        surfaceContainerLowest = Color(0xFF0F1410),
        surfaceContainerLow = Color(0xFF18211A),
        surfaceContainer = Color(0xFF202B22),
        surfaceContainerHigh = Color(0xFF29362B),
        surfaceContainerHighest = Color(0xFF344336),
        outline = Color(0xFF455747),
        outlineVariant = Color(0xFF2B382D),
        error = Color(0xFFE38275),
        errorContainer = Color(0xFF4E211C)
    ),
    accents = EnbeesAccents(
        goldAccent = Color(0xFFC8AE5E),
        goldSoft = Color(0xFFEAE0AD),
        hiResGoldBg = Color(0xFF283327),
        hiResGoldText = Color(0xFFEAE0AD),
        cardBorder = Color(0xFF2D392E),
        espressoDepth = Color(0xFF0F1410),
        tributeBody = Color(0xFFDFE3DC),
        bgGradientTop = Color(0xFF18241A),
        bgGradientMid = Color(0xFF101711),
        bgGradientBottom = Color(0xFF0A0F0B),
        bgAmbientGlow = Color(0xFFC8AE5E)
    )
)

private val PearlSageSpec = ThemeSpec(
    colorScheme = lightColorScheme(
        primary = Color(0xFF4E6E58),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD9E7DC),
        onPrimaryContainer = Color(0xFF1A3022),
        secondary = Color(0xFF8E7440),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFECE4D0),
        onSecondaryContainer = Color(0xFF33260F),
        tertiary = Color(0xFF647F6C),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFDDE8E0),
        onTertiaryContainer = Color(0xFF1F3325),
        background = Color(0xFFF5F7F2),
        onBackground = Color(0xFF1E2620),
        surface = Color(0xFFEBF0E7),
        onSurface = Color(0xFF1E2620),
        surfaceVariant = Color(0xFFE2E9DE),
        onSurfaceVariant = Color(0xFF515E55),
        surfaceContainerLowest = Color(0xFFF5F7F2),
        surfaceContainerLow = Color(0xFFECF1E8),
        surfaceContainer = Color(0xFFE3EAE0),
        surfaceContainerHigh = Color(0xFFD9E2D5),
        surfaceContainerHighest = Color(0xFFCDD8C8),
        outline = Color(0xFFB6C3B1),
        outlineVariant = Color(0xFFD4DDD0),
        error = Color(0xFFB84545)
    ),
    accents = EnbeesAccents(
        goldAccent = Color(0xFF4E6E58),
        goldSoft = Color(0xFF273D2E),
        hiResGoldBg = Color(0xFFDCE6D8),
        hiResGoldText = Color(0xFF1A3022),
        cardBorder = Color(0xFFC9D4C4),
        espressoDepth = Color(0xFFEBF0E7),
        tributeBody = Color(0xFF2C372F),
        bgGradientTop = Color(0xFFF8FAF5),
        bgGradientMid = Color(0xFFECF2E7),
        bgGradientBottom = Color(0xFFE0EAD9),
        bgAmbientGlow = Color(0xFF6B9377)
    )
)

private val ImperialJadeSpec = ThemeSpec(
    colorScheme = darkColorScheme(
        primary = Color(0xFF4FC494),
        onPrimary = Color(0xFF062117),
        primaryContainer = Color(0xFF144734),
        onPrimaryContainer = Color(0xFFC2F5DF),
        secondary = Color(0xFFD6BA73),
        onSecondary = Color(0xFF211906),
        secondaryContainer = Color(0xFF243A2F),
        onSecondaryContainer = Color(0xFFF3E2B5),
        tertiary = Color(0xFF7AD8B0),
        onTertiary = Color(0xFF072318),
        tertiaryContainer = Color(0xFF1A3B2E),
        onTertiaryContainer = Color(0xFFCCF7E5),
        background = Color(0xFF081410),
        onBackground = Color(0xFFE9F5F0),
        surface = Color(0xFF10221C),
        onSurface = Color(0xFFE9F5F0),
        surfaceVariant = Color(0xFF173028),
        onSurfaceVariant = Color(0xFFA7C4B8),
        surfaceContainerLowest = Color(0xFF081410),
        surfaceContainerLow = Color(0xFF11241E),
        surfaceContainer = Color(0xFF173028),
        surfaceContainerHigh = Color(0xFF1F3E34),
        surfaceContainerHighest = Color(0xFF284D41),
        outline = Color(0xFF356354),
        outlineVariant = Color(0xFF214237),
        error = Color(0xFFF08078),
        errorContainer = Color(0xFF521E1B)
    ),
    accents = EnbeesAccents(
        goldAccent = Color(0xFF4FC494),
        goldSoft = Color(0xFFBFEFD9),
        hiResGoldBg = Color(0xFF1A382C),
        hiResGoldText = Color(0xFFBFEFD9),
        cardBorder = Color(0xFF224539),
        espressoDepth = Color(0xFF081410),
        tributeBody = Color(0xFFD9E7E1),
        bgGradientTop = Color(0xFF0D261D),
        bgGradientMid = Color(0xFF081712),
        bgGradientBottom = Color(0xFF040D0A),
        bgAmbientGlow = Color(0xFF4FC494)
    )
)

private val ObsidianGoldSpec = ThemeSpec(
    colorScheme = darkColorScheme(
        primary = Color(0xFFE5BF52),
        onPrimary = Color(0xFF171204),
        primaryContainer = Color(0xFF3E310F),
        onPrimaryContainer = Color(0xFFFFEBA8),
        secondary = Color(0xFFCBB06D),
        onSecondary = Color(0xFF1D1708),
        secondaryContainer = Color(0xFF26231C),
        onSecondaryContainer = Color(0xFFEDE1BF),
        tertiary = Color(0xFFF3D478),
        onTertiary = Color(0xFF1D1503),
        tertiaryContainer = Color(0xFF332910),
        onTertiaryContainer = Color(0xFFFFEEB8),
        background = Color(0xFF050506),
        onBackground = Color(0xFFF4F1EA),
        surface = Color(0xFF0D0D10),
        onSurface = Color(0xFFF4F1EA),
        surfaceVariant = Color(0xFF16161B),
        onSurfaceVariant = Color(0xFFB8B3A7),
        surfaceContainerLowest = Color(0xFF050506),
        surfaceContainerLow = Color(0xFF101014),
        surfaceContainer = Color(0xFF18181D),
        surfaceContainerHigh = Color(0xFF222229),
        surfaceContainerHighest = Color(0xFF2C2C35),
        outline = Color(0xFF44413A),
        outlineVariant = Color(0xFF272622),
        error = Color(0xFFEF7E72),
        errorContainer = Color(0xFF521E19)
    ),
    accents = EnbeesAccents(
        goldAccent = Color(0xFFE5BF52),
        goldSoft = Color(0xFFF7E5A8),
        hiResGoldBg = Color(0xFF261F0C),
        hiResGoldText = Color(0xFFF7E5A8),
        cardBorder = Color(0xFF2B281E),
        espressoDepth = Color(0xFF050506),
        tributeBody = Color(0xFFE6E2D8),
        bgGradientTop = Color(0xFF15130E),
        bgGradientMid = Color(0xFF09090B),
        bgGradientBottom = Color(0xFF040405),
        bgAmbientGlow = Color(0xFFE5BF52)
    )
)

private val AmethystNoirSpec = ThemeSpec(
    colorScheme = darkColorScheme(
        primary = Color(0xFFB985FA),
        onPrimary = Color(0xFF1E0938),
        primaryContainer = Color(0xFF3F2366),
        onPrimaryContainer = Color(0xFFECDFFF),
        secondary = Color(0xFFD8B572),
        onSecondary = Color(0xFF211806),
        secondaryContainer = Color(0xFF2D223B),
        onSecondaryContainer = Color(0xFFF5E3BA),
        tertiary = Color(0xFFCFA6FF),
        onTertiary = Color(0xFF220A3D),
        tertiaryContainer = Color(0xFF331D4E),
        onTertiaryContainer = Color(0xFFF0E4FF),
        background = Color(0xFF0D0915),
        onBackground = Color(0xFFF1ECF8),
        surface = Color(0xFF161022),
        onSurface = Color(0xFFF1ECF8),
        surfaceVariant = Color(0xFF201730),
        onSurfaceVariant = Color(0xFFBBAED0),
        surfaceContainerLowest = Color(0xFF0D0915),
        surfaceContainerLow = Color(0xFF181126),
        surfaceContainer = Color(0xFF211833),
        surfaceContainerHigh = Color(0xFF2C2142),
        surfaceContainerHighest = Color(0xFF372A52),
        outline = Color(0xFF4C3C6E),
        outlineVariant = Color(0xFF302447),
        error = Color(0xFFFF8692),
        errorContainer = Color(0xFF541C25)
    ),
    accents = EnbeesAccents(
        goldAccent = Color(0xFFB985FA),
        goldSoft = Color(0xFFE8D5FF),
        hiResGoldBg = Color(0xFF2E1D47),
        hiResGoldText = Color(0xFFE8D5FF),
        cardBorder = Color(0xFF352652),
        espressoDepth = Color(0xFF0D0915),
        tributeBody = Color(0xFFE4DDF0),
        bgGradientTop = Color(0xFF1C1130),
        bgGradientMid = Color(0xFF100A1D),
        bgGradientBottom = Color(0xFF07050E),
        bgAmbientGlow = Color(0xFFB985FA)
    )
)

private val OceanicTealSpec = ThemeSpec(
    colorScheme = darkColorScheme(
        primary = Color(0xFF44C7CE),
        onPrimary = Color(0xFF041F22),
        primaryContainer = Color(0xFF12464B),
        onPrimaryContainer = Color(0xFFC2F7FA),
        secondary = Color(0xFFD5B774),
        onSecondary = Color(0xFF211906),
        secondaryContainer = Color(0xFF192E33),
        onSecondaryContainer = Color(0xFFF3E2BA),
        tertiary = Color(0xFF7BE0E6),
        onTertiary = Color(0xFF042224),
        tertiaryContainer = Color(0xFF14383C),
        onTertiaryContainer = Color(0xFFCFF9FB),
        background = Color(0xFF061317),
        onBackground = Color(0xFFE8F4F6),
        surface = Color(0xFF0E2026),
        onSurface = Color(0xFFE8F4F6),
        surfaceVariant = Color(0xFF152C33),
        onSurfaceVariant = Color(0xFFA2BFC5),
        surfaceContainerLowest = Color(0xFF061317),
        surfaceContainerLow = Color(0xFF0F2229),
        surfaceContainer = Color(0xFF162E36),
        surfaceContainerHigh = Color(0xFF1E3B45),
        surfaceContainerHighest = Color(0xFF274954),
        outline = Color(0xFF345E6B),
        outlineVariant = Color(0xFF1E3D47),
        error = Color(0xFFF0827A),
        errorContainer = Color(0xFF521E1B)
    ),
    accents = EnbeesAccents(
        goldAccent = Color(0xFF44C7CE),
        goldSoft = Color(0xFFB9F2F5),
        hiResGoldBg = Color(0xFF13363B),
        hiResGoldText = Color(0xFFB9F2F5),
        cardBorder = Color(0xFF1E4047),
        espressoDepth = Color(0xFF061317),
        tributeBody = Color(0xFFD7E6E9),
        bgGradientTop = Color(0xFF09242C),
        bgGradientMid = Color(0xFF06161B),
        bgGradientBottom = Color(0xFF030B0F),
        bgAmbientGlow = Color(0xFF44C7CE)
    )
)

private val SunsetTerracottaSpec = ThemeSpec(
    colorScheme = lightColorScheme(
        primary = Color(0xFFC25638),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFBDED5),
        onPrimaryContainer = Color(0xFF5C1E0E),
        secondary = Color(0xFF8C5D3B),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFF4E2D4),
        onSecondaryContainer = Color(0xFF3D2310),
        tertiary = Color(0xFFB8793E),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFF8E6D3),
        onTertiaryContainer = Color(0xFF47280B),
        background = Color(0xFFFCF5F0),
        onBackground = Color(0xFF2B1913),
        surface = Color(0xFFF6EBE3),
        onSurface = Color(0xFF2B1913),
        surfaceVariant = Color(0xFFEEE0D6),
        onSurfaceVariant = Color(0xFF6B534A),
        surfaceContainerLowest = Color(0xFFFCF5F0),
        surfaceContainerLow = Color(0xFFF5E9E0),
        surfaceContainer = Color(0xFFEDDDD2),
        surfaceContainerHigh = Color(0xFFE4D0C2),
        surfaceContainerHighest = Color(0xFFD9C1B0),
        outline = Color(0xFFCDB19E),
        outlineVariant = Color(0xFFE5D2C5),
        error = Color(0xFFC43D3D)
    ),
    accents = EnbeesAccents(
        goldAccent = Color(0xFFC25638),
        goldSoft = Color(0xFF6B2816),
        hiResGoldBg = Color(0xFFFADFD6),
        hiResGoldText = Color(0xFF5C1E0E),
        cardBorder = Color(0xFFE2C9B9),
        espressoDepth = Color(0xFFF6EBE3),
        tributeBody = Color(0xFF38221A),
        bgGradientTop = Color(0xFFFDF3EA),
        bgGradientMid = Color(0xFFF6E2D2),
        bgGradientBottom = Color(0xFFEED3BE),
        bgAmbientGlow = Color(0xFFD66B49)
    )
)

private val ArcticPlatinumSpec = ThemeSpec(
    colorScheme = lightColorScheme(
        primary = Color(0xFF2F6396),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD6E6F7),
        onPrimaryContainer = Color(0xFF102B47),
        secondary = Color(0xFF5A718A),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFE0E8F2),
        onSecondaryContainer = Color(0xFF1E2D3D),
        tertiary = Color(0xFF3D7A9E),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFD8ECF7),
        onTertiaryContainer = Color(0xFF123347),
        background = Color(0xFFF4F7FB),
        onBackground = Color(0xFF161F2B),
        surface = Color(0xFFEBF0F7),
        onSurface = Color(0xFF161F2B),
        surfaceVariant = Color(0xFFE1E8F2),
        onSurfaceVariant = Color(0xFF4F5D6E),
        surfaceContainerLowest = Color(0xFFF4F7FB),
        surfaceContainerLow = Color(0xFFECF1F8),
        surfaceContainer = Color(0xFFE2E9F2),
        surfaceContainerHigh = Color(0xFFD7E1EE),
        surfaceContainerHighest = Color(0xFFCAD6E6),
        outline = Color(0xFFB3C2D6),
        outlineVariant = Color(0xFFD4DFEC),
        error = Color(0xFFC43D4B)
    ),
    accents = EnbeesAccents(
        goldAccent = Color(0xFF2F6396),
        goldSoft = Color(0xFF1A3A5C),
        hiResGoldBg = Color(0xFFD6E6F7),
        hiResGoldText = Color(0xFF102B47),
        cardBorder = Color(0xFFC8D5E6),
        espressoDepth = Color(0xFFEBF0F7),
        tributeBody = Color(0xFF24303F),
        bgGradientTop = Color(0xFFF7FAFE),
        bgGradientMid = Color(0xFFEAF0F8),
        bgGradientBottom = Color(0xFFDCE5F1),
        bgAmbientGlow = Color(0xFF3F77AD)
    )
)

private val HoneyAmberSpec = ThemeSpec(
    colorScheme = lightColorScheme(
        primary = Color(0xFFB86B14),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFAE4BF),
        onPrimaryContainer = Color(0xFF4D2904),
        secondary = Color(0xFF7E582C),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFF2E4CE),
        onSecondaryContainer = Color(0xFF38240E),
        tertiary = Color(0xFFA6782B),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFF6E7C6),
        onTertiaryContainer = Color(0xFF422C08),
        background = Color(0xFFFDF8EE),
        onBackground = Color(0xFF291E10),
        surface = Color(0xFFF6EEDF),
        onSurface = Color(0xFF291E10),
        surfaceVariant = Color(0xFFEDE2CE),
        onSurfaceVariant = Color(0xFF695843),
        surfaceContainerLowest = Color(0xFFFDF8EE),
        surfaceContainerLow = Color(0xFFF6EEDD),
        surfaceContainer = Color(0xFFEDE2CD),
        surfaceContainerHigh = Color(0xFFE4D5BB),
        surfaceContainerHighest = Color(0xFFD9C7A7),
        outline = Color(0xFFC9B48F),
        outlineVariant = Color(0xFFE3D5BC),
        error = Color(0xFFB84038)
    ),
    accents = EnbeesAccents(
        goldAccent = Color(0xFFB86B14),
        goldSoft = Color(0xFF5E3406),
        hiResGoldBg = Color(0xFFFAE4BF),
        hiResGoldText = Color(0xFF4D2904),
        cardBorder = Color(0xFFE0CFAF),
        espressoDepth = Color(0xFFF6EEDF),
        tributeBody = Color(0xFF362816),
        bgGradientTop = Color(0xFFFEF9ED),
        bgGradientMid = Color(0xFFF8EAD1),
        bgGradientBottom = Color(0xFFF0DCBA),
        bgAmbientGlow = Color(0xFFD18426)
    )
)


private val EnbeesSignatureSpec = ThemeSpec(
    colorScheme = darkColorScheme(
        primary = Color(0xFFD4AF37),
        onPrimary = Color(0xFF201503),
        primaryContainer = Color(0xFF3A2C10),
        onPrimaryContainer = Color(0xFFF0D98C),
        secondary = Color(0xFFB98A4A),
        onSecondary = Color(0xFF241503),
        secondaryContainer = Color(0xFF2E2114),
        onSecondaryContainer = Color(0xFFE8D3A8),
        tertiary = Color(0xFFE0A83C),
        onTertiary = Color(0xFF2A1A02),
        tertiaryContainer = Color(0xFF40300F),
        onTertiaryContainer = Color(0xFFF5DE9E),
        background = Color(0xFF0B0908),
        onBackground = Color(0xFFF5EBDD),
        surface = Color(0xFF171210),
        onSurface = Color(0xFFF5EBDD),
        surfaceVariant = Color(0xFF2A201A),
        onSurfaceVariant = Color(0xFFC9B49A),
        surfaceContainerLowest = Color(0xFF070505),
        surfaceContainerLow = Color(0xFF120D0A),
        surfaceContainer = Color(0xFF1D1611),
        surfaceContainerHigh = Color(0xFF261C15),
        surfaceContainerHighest = Color(0xFF31241A),
        outline = Color(0xFF5A4630),
        outlineVariant = Color(0xFF3A2C20),
        error = Color(0xFFE5736B),
        errorContainer = Color(0xFF4A1E1A)
    ),
    accents = EnbeesAccents(
        goldAccent = Color(0xFFD4AF37),
        goldSoft = Color(0xFFF0D98C),
        hiResGoldBg = Color(0xFF3A2C10),
        hiResGoldText = Color(0xFFF0D98C),
        cardBorder = Color(0xFF453322),
        espressoDepth = Color(0xFF0B0908),
        tributeBody = Color(0xFFEDE0CC),
        bgGradientTop = Color(0xFF211710),
        bgGradientMid = Color(0xFF120D0A),
        bgGradientBottom = Color(0xFF070505),
        bgAmbientGlow = Color(0xFFD4AF37)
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
    AppThemeOption.ESPRESSO_GOLD -> EspressoGoldSpec
    AppThemeOption.ROSEWOOD_QUARTZ -> RosewoodQuartzSpec
    AppThemeOption.VELVET_BURGUNDY -> VelvetBurgundySpec
    AppThemeOption.IVORY_CHAMPAGNE -> IvoryChampagneSpec
    AppThemeOption.OBSIDIAN_FORGE -> ObsidianForgeSpec
    AppThemeOption.MIDNIGHT_SAPPHIRE -> MidnightSapphireSpec
    AppThemeOption.CRIMSON_ONYX -> CrimsonOnyxSpec
    AppThemeOption.CHRONOGRAPH_OLIVE -> ChronographOliveSpec
    AppThemeOption.PEARL_SAGE -> PearlSageSpec
    AppThemeOption.IMPERIAL_JADE -> ImperialJadeSpec
    AppThemeOption.OBSIDIAN_GOLD -> ObsidianGoldSpec
    AppThemeOption.AMETHYST_NOIR -> AmethystNoirSpec
    AppThemeOption.OCEANIC_TEAL -> OceanicTealSpec
    AppThemeOption.SUNSET_TERRACOTTA -> SunsetTerracottaSpec
    AppThemeOption.ARCTIC_PLATINUM -> ArcticPlatinumSpec
    AppThemeOption.HONEY_AMBER -> HoneyAmberSpec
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
    EspressoGoldSpec.accents
}

val LocalAppThemeOption = staticCompositionLocalOf {
    AppThemeOption.ENBEES_SIGNATURE
}

/**
 * Applies a subtle, classic multi-stop vertical gradient with a delicate ambient glow
 * tailored to the currently active Enbees theme.
 */
fun Modifier.enbeesClassicBackdrop(): Modifier = composed {
    val accents = LocalEnbeesAccents.current
    val themeOption = LocalAppThemeOption.current
    val isDark = accents.bgGradientBottom.luminance() < 0.45f
    val topGlowAlpha = if (isDark) 0.11f else 0.13f
    val bottomGlowAlpha = if (isDark) 0.05f else 0.06f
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
        val topAmbient = Brush.radialGradient(
            colors = listOf(
                accents.bgAmbientGlow.copy(alpha = topGlowAlpha),
                accents.bgAmbientGlow.copy(alpha = topGlowAlpha * 0.25f),
                Color.Transparent
            ),
            center = Offset(size.width * 0.85f, size.height * 0.06f),
            radius = size.maxDimension * 0.62f
        )
        val lowerAmbient = Brush.radialGradient(
            colors = listOf(
                accents.bgAmbientGlow.copy(alpha = bottomGlowAlpha),
                Color.Transparent
            ),
            center = Offset(size.width * 0.12f, size.height * 0.88f),
            radius = size.maxDimension * 0.50f
        )
        onDrawBehind {
            drawRect(brush = linear)
            drawRect(brush = topAmbient)
            drawRect(brush = lowerAmbient)
            drawThemeOrnament(
                personality = themeOption.personality,
                color = accents.goldAccent,
                alpha = if (isDark) 0.24f else 0.30f
            )
        }
    }
}


/**
 * Subtle background motif that gives each theme family its own impression:
 * vinyl rings for Signature, a double manuscript frame for Royal, engraved
 * gold rules for Obsidian Gold, waves, ticks, hatch, blooms and so on.
 * Kept at very low alpha so content always stays readable.
 */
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

private fun DrawScope.drawThemeOrnament(
    personality: ThemePersonality,
    color: Color,
    alpha: Float
) {
    val w = size.width
    val h = size.height
    val minDim = size.minDimension
    val line = color.copy(alpha = alpha)
    val faint = color.copy(alpha = alpha * 0.55f)
    when (personality) {
        ThemePersonality.SIGNATURE_RINGS -> {
            val center = Offset(w * 0.92f, h * 0.05f)
            listOf(0.30f, 0.44f, 0.58f, 0.72f).forEachIndexed { index, fraction ->
                drawCircle(
                    color = if (index % 2 == 0) line else faint,
                    radius = minDim * fraction,
                    center = center,
                    style = Stroke(width = 1.4f)
                )
            }
            drawCircle(color = line, radius = minDim * 0.035f, center = center)
            val lower = Offset(w * 0.02f, h * 0.96f)
            listOf(0.16f, 0.26f, 0.36f).forEach { fraction ->
                drawCircle(color = faint, radius = minDim * fraction, center = lower, style = Stroke(width = 1.2f))
            }
            repeat(18) { index ->
                val angle = Math.toRadians(105.0 + index * 7.0)
                val r = minDim * 0.65f
                drawCircle(
                    color = line,
                    radius = 2.2f,
                    center = Offset(
                        center.x + (r * kotlin.math.cos(angle)).toFloat(),
                        center.y + (r * kotlin.math.sin(angle)).toFloat()
                    )
                )
            }
        }
        ThemePersonality.ROYAL_FRAME -> {
            val outer = 14.dp.toPx()
            val inner = 21.dp.toPx()
            drawRect(
                color = line,
                topLeft = Offset(outer, outer),
                size = Size(w - outer * 2, h - outer * 2),
                style = Stroke(width = 1.6f)
            )
            drawRect(
                color = faint,
                topLeft = Offset(inner, inner),
                size = Size(w - inner * 2, h - inner * 2),
                style = Stroke(width = 1f)
            )
            val corner = 34.dp.toPx()
            val corners = listOf(
                Offset(outer, outer) to Offset(1f, 1f),
                Offset(w - outer, outer) to Offset(-1f, 1f),
                Offset(outer, h - outer) to Offset(1f, -1f),
                Offset(w - outer, h - outer) to Offset(-1f, -1f)
            )
            corners.forEach { (origin, dir) ->
                drawLine(line, origin, Offset(origin.x + corner * dir.x, origin.y), strokeWidth = 3f)
                drawLine(line, origin, Offset(origin.x, origin.y + corner * dir.y), strokeWidth = 3f)
                drawCircle(
                    color = line,
                    radius = 3.2f,
                    center = Offset(origin.x + 10.dp.toPx() * dir.x, origin.y + 10.dp.toPx() * dir.y)
                )
            }
            // Diamond lattice running down both sides of the manuscript frame.
            var latticeY = outer + 56.dp.toPx()
            while (latticeY < h - outer - 40.dp.toPx()) {
                drawOrnamentDiamond(Offset(outer, latticeY), 5.dp.toPx(), line)
                drawOrnamentDiamond(Offset(w - outer, latticeY), 5.dp.toPx(), line)
                latticeY += 64.dp.toPx()
            }
            // Crest medallions centred on the top and bottom frame rules.
            listOf(outer, h - outer).forEach { cy ->
                drawCircle(color = line, radius = 11.dp.toPx(), center = Offset(w / 2f, cy), style = Stroke(width = 1.6f))
                drawOrnamentDiamond(Offset(w / 2f, cy), 6.dp.toPx(), line, filled = true)
            }
        }
        ThemePersonality.GILDED_LINES -> {
            repeat(7) { index ->
                val y = h * (0.08f + index * 0.045f)
                drawLine(
                    color = if (index % 2 == 0) line else faint,
                    start = Offset(w * 0.08f, y),
                    end = Offset(w * 0.92f, y),
                    strokeWidth = if (index == 3) 2f else 1f
                )
            }
            val cx = w * 0.5f
            val cy = h * 0.215f
            val r = minDim * 0.045f
            drawLine(line, Offset(cx, cy - r), Offset(cx + r, cy), strokeWidth = 1.6f)
            drawLine(line, Offset(cx + r, cy), Offset(cx, cy + r), strokeWidth = 1.6f)
            drawLine(line, Offset(cx, cy + r), Offset(cx - r, cy), strokeWidth = 1.6f)
            drawLine(line, Offset(cx - r, cy), Offset(cx, cy - r), strokeWidth = 1.6f)
            repeat(7) { index ->
                val y = h * (0.68f + index * 0.045f)
                drawLine(
                    color = if (index % 2 == 0) faint else line,
                    start = Offset(w * 0.08f, y),
                    end = Offset(w * 0.92f, y),
                    strokeWidth = 1f
                )
            }
            repeat(5) { index ->
                drawOrnamentDiamond(
                    Offset(w * (0.30f + index * 0.10f), h * 0.565f),
                    5.dp.toPx(),
                    if (index == 2) line else faint,
                    filled = index == 2
                )
            }
        }
        ThemePersonality.OCEAN_WAVES -> {
            repeat(3) { index ->
                val radius = minDim * (0.55f + index * 0.22f)
                drawArc(
                    color = if (index % 2 == 0) line else faint,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.5f - radius, h * 1.02f - radius),
                    size = Size(radius * 2, radius * 2),
                    style = Stroke(width = 1.5f)
                )
            }
            repeat(2) { index ->
                val radius = minDim * (0.42f + index * 0.20f)
                drawArc(
                    color = faint,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.08f - radius, -radius * 0.55f),
                    size = Size(radius * 2, radius * 2),
                    style = Stroke(width = 1.4f)
                )
            }
        }
        ThemePersonality.FORGE_HATCH -> {
            repeat(9) { index ->
                val offset = index * minDim * 0.07f
                drawLine(
                    color = if (index % 2 == 0) line else faint,
                    start = Offset(offset, 0f),
                    end = Offset(0f, offset),
                    strokeWidth = 1.4f
                )
            }
            repeat(9) { index ->
                val offset = index * minDim * 0.07f
                drawLine(
                    color = if (index % 2 == 0) line else faint,
                    start = Offset(w - offset, h),
                    end = Offset(w, h - offset),
                    strokeWidth = 1.4f
                )
            }
            listOf(
                Offset(18.dp.toPx(), 18.dp.toPx()),
                Offset(w - 18.dp.toPx(), 18.dp.toPx()),
                Offset(18.dp.toPx(), h - 18.dp.toPx()),
                Offset(w - 18.dp.toPx(), h - 18.dp.toPx())
            ).forEach { rivet ->
                drawCircle(color = line, radius = 4.dp.toPx(), center = rivet, style = Stroke(width = 1.6f))
                drawCircle(color = line, radius = 1.6f, center = rivet)
            }
        }
        ThemePersonality.CHRONOGRAPH_TICKS -> {
            val center = Offset(w * 0.88f, h * 0.10f)
            val radius = minDim * 0.34f
            repeat(24) { index ->
                val angle = Math.toRadians(index * 15.0)
                val long = index % 6 == 0
                val innerR = radius * if (long) 0.86f else 0.93f
                drawLine(
                    color = if (long) line else faint,
                    start = Offset(
                        center.x + (innerR * kotlin.math.cos(angle)).toFloat(),
                        center.y + (innerR * kotlin.math.sin(angle)).toFloat()
                    ),
                    end = Offset(
                        center.x + (radius * kotlin.math.cos(angle)).toFloat(),
                        center.y + (radius * kotlin.math.sin(angle)).toFloat()
                    ),
                    strokeWidth = if (long) 2.2f else 1.2f
                )
            }
            drawCircle(color = faint, radius = radius, center = center, style = Stroke(width = 1.2f))
            drawCircle(color = faint, radius = radius * 0.72f, center = center, style = Stroke(width = 1f))
            drawLine(line, center, Offset(center.x, center.y - radius * 0.62f), strokeWidth = 2.4f)
            drawLine(line, center, Offset(center.x + radius * 0.45f, center.y + radius * 0.20f), strokeWidth = 2f)
            drawCircle(color = line, radius = 4f, center = center)
            val small = Offset(w * 0.10f, h * 0.92f)
            val smallR = minDim * 0.16f
            drawCircle(color = faint, radius = smallR, center = small, style = Stroke(width = 1.2f))
            repeat(12) { index ->
                val angle = Math.toRadians(index * 30.0)
                drawLine(
                    color = faint,
                    start = Offset(
                        small.x + (smallR * 0.85f * kotlin.math.cos(angle)).toFloat(),
                        small.y + (smallR * 0.85f * kotlin.math.sin(angle)).toFloat()
                    ),
                    end = Offset(
                        small.x + (smallR * kotlin.math.cos(angle)).toFloat(),
                        small.y + (smallR * kotlin.math.sin(angle)).toFloat()
                    ),
                    strokeWidth = 1.2f
                )
            }
        }
        ThemePersonality.BOTANICAL -> {
            val centers = listOf(
                Offset(w * 0.10f, h * 0.88f) to 0.16f,
                Offset(w * 0.22f, h * 0.94f) to 0.11f,
                Offset(w * 0.90f, h * 0.12f) to 0.13f
            )
            centers.forEach { (center, fraction) ->
                repeat(5) { petal ->
                    val angle = Math.toRadians(petal * 72.0 - 90.0)
                    val petalCenter = Offset(
                        center.x + (minDim * fraction * 0.55f * kotlin.math.cos(angle)).toFloat(),
                        center.y + (minDim * fraction * 0.55f * kotlin.math.sin(angle)).toFloat()
                    )
                    drawCircle(
                        color = faint,
                        radius = minDim * fraction * 0.42f,
                        center = petalCenter,
                        style = Stroke(width = 1.3f)
                    )
                }
                drawCircle(color = line, radius = 3f, center = center)
            }
            // Curving stems sweeping in from the lower corners.
            repeat(3) { index ->
                val radius = minDim * (0.35f + index * 0.16f)
                drawArc(
                    color = faint,
                    startAngle = 270f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(-radius * 0.4f, h - radius * 1.4f),
                    size = Size(radius * 2, radius * 2),
                    style = Stroke(width = 1.3f)
                )
                drawArc(
                    color = faint,
                    startAngle = 180f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(w - radius * 1.6f, -radius * 0.6f),
                    size = Size(radius * 2, radius * 2),
                    style = Stroke(width = 1.3f)
                )
            }
        }
        ThemePersonality.VELVET_BLOOM -> {
            drawCircle(color = faint, radius = minDim * 0.42f, center = Offset(w * 0.92f, h * 0.08f))
            drawCircle(color = faint, radius = minDim * 0.30f, center = Offset(w * 0.04f, h * 0.92f))
            drawCircle(
                color = line,
                radius = minDim * 0.42f,
                center = Offset(w * 0.92f, h * 0.08f),
                style = Stroke(width = 1.2f)
            )
            repeat(4) { index ->
                val radius = minDim * (0.55f + index * 0.18f)
                drawArc(
                    color = faint,
                    startAngle = 90f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(w - radius, -radius * 0.35f),
                    size = Size(radius * 2, radius * 2),
                    style = Stroke(width = 1.3f)
                )
            }
        }
        ThemePersonality.FACETS -> {
            repeat(6) { index ->
                val startX = w * (0.55f + index * 0.09f)
                drawLine(
                    color = if (index % 2 == 0) line else faint,
                    start = Offset(startX, h),
                    end = Offset(w, h - (w - startX)),
                    strokeWidth = 1.3f
                )
            }
            repeat(6) { index ->
                val endX = w * (0.45f - index * 0.09f)
                drawLine(
                    color = if (index % 2 == 0) faint else line,
                    start = Offset(0f, endX * 0.6f),
                    end = Offset(endX, 0f),
                    strokeWidth = 1.3f
                )
            }
            drawOrnamentDiamond(Offset(w * 0.86f, h * 0.16f), 12.dp.toPx(), line)
            drawOrnamentDiamond(Offset(w * 0.74f, h * 0.10f), 7.dp.toPx(), faint)
        }
        ThemePersonality.HORIZON -> {
            repeat(4) { index ->
                val y = h * (0.82f + index * 0.045f)
                drawLine(
                    color = if (index % 2 == 0) line else faint,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1.5f
                )
            }
            drawCircle(
                color = line,
                radius = minDim * 0.09f,
                center = Offset(w * 0.82f, h * 0.80f),
                style = Stroke(width = 1.5f)
            )
            drawCircle(color = faint, radius = minDim * 0.055f, center = Offset(w * 0.82f, h * 0.80f))
            repeat(5) { index ->
                val y = h * (0.875f + index * 0.028f)
                val half = minDim * (0.10f - index * 0.014f)
                drawLine(line, Offset(w * 0.82f - half, y), Offset(w * 0.82f + half, y), strokeWidth = 2f)
            }
            drawCircle(color = faint, radius = minDim * 0.14f, center = Offset(w * 0.10f, h * 0.10f), style = Stroke(width = 1.2f))
        }
        ThemePersonality.CLASSIC_GLOW -> {
            // Quiet double ring and diamond, so classic themes still have a mark.
            val center = Offset(w * 0.90f, h * 0.06f)
            listOf(0.22f, 0.32f, 0.42f).forEach { fraction ->
                drawCircle(color = faint, radius = minDim * fraction, center = center, style = Stroke(width = 1.2f))
            }
            drawOrnamentDiamond(Offset(w * 0.10f, h * 0.90f), 9.dp.toPx(), line)
            drawOrnamentDiamond(Offset(w * 0.18f, h * 0.94f), 5.dp.toPx(), faint, filled = true)
        }
    }
}



/**
 * Ornamental divider under screen headers, drawn in the active theme's
 * language: line-diamond-line for manuscript/gilded, rings for Signature,
 * ticks for Chronograph, waves, hatch, petals, facets or horizon.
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
            ThemePersonality.ROYAL_FRAME, ThemePersonality.GILDED_LINES, ThemePersonality.CLASSIC_GLOW -> {
                drawLine(line, Offset(0f, cy), Offset(w * 0.42f, cy), strokeWidth = 1.6f)
                drawLine(line, Offset(w * 0.58f, cy), Offset(w, cy), strokeWidth = 1.6f)
                drawLine(faint, Offset(0f, cy + 4.dp.toPx()), Offset(w * 0.42f, cy + 4.dp.toPx()), strokeWidth = 1f)
                drawLine(faint, Offset(w * 0.58f, cy + 4.dp.toPx()), Offset(w, cy + 4.dp.toPx()), strokeWidth = 1f)
                drawOrnamentDiamond(Offset(w / 2f, cy + 2.dp.toPx()), 6.dp.toPx(), line, filled = true)
                drawOrnamentDiamond(Offset(w * 0.46f, cy + 2.dp.toPx()), 3.5.dp.toPx(), faint)
                drawOrnamentDiamond(Offset(w * 0.54f, cy + 2.dp.toPx()), 3.5.dp.toPx(), faint)
            }
            ThemePersonality.SIGNATURE_RINGS -> {
                drawLine(faint, Offset(0f, cy), Offset(w * 0.40f, cy), strokeWidth = 1.4f)
                drawLine(faint, Offset(w * 0.60f, cy), Offset(w, cy), strokeWidth = 1.4f)
                listOf(0.46f, 0.50f, 0.54f).forEachIndexed { index, fraction ->
                    drawCircle(
                        color = if (index == 1) line else faint,
                        radius = if (index == 1) 6.dp.toPx() else 4.dp.toPx(),
                        center = Offset(w * fraction, cy),
                        style = Stroke(width = 1.6f)
                    )
                }
                drawCircle(color = line, radius = 2f, center = Offset(w / 2f, cy))
            }
            ThemePersonality.CHRONOGRAPH_TICKS, ThemePersonality.FORGE_HATCH -> {
                val count = 28
                repeat(count) { index ->
                    val x = w * index / (count - 1)
                    val long = index % 4 == 0
                    drawLine(
                        color = if (long) line else faint,
                        start = Offset(x, cy - if (long) 6.dp.toPx() else 3.5.dp.toPx()),
                        end = Offset(x, cy + if (long) 6.dp.toPx() else 3.5.dp.toPx()),
                        strokeWidth = if (long) 2f else 1.2f
                    )
                }
            }
            ThemePersonality.OCEAN_WAVES, ThemePersonality.VELVET_BLOOM, ThemePersonality.BOTANICAL -> {
                repeat(7) { index ->
                    val cx = w * (0.08f + index * 0.14f)
                    drawArc(
                        color = if (index % 2 == 0) line else faint,
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(cx - 16.dp.toPx(), cy - 8.dp.toPx()),
                        size = Size(32.dp.toPx(), 16.dp.toPx()),
                        style = Stroke(width = 1.6f)
                    )
                }
            }
            ThemePersonality.FACETS -> {
                repeat(9) { index ->
                    val x = w * (0.06f + index * 0.11f)
                    drawOrnamentDiamond(
                        Offset(x, cy),
                        if (index == 4) 6.dp.toPx() else 4.dp.toPx(),
                        if (index % 2 == 0) line else faint,
                        filled = index == 4
                    )
                }
            }
            ThemePersonality.HORIZON -> {
                drawLine(line, Offset(0f, cy + 4.dp.toPx()), Offset(w, cy + 4.dp.toPx()), strokeWidth = 1.6f)
                drawLine(faint, Offset(0f, cy + 7.dp.toPx()), Offset(w, cy + 7.dp.toPx()), strokeWidth = 1f)
                drawCircle(color = line, radius = 6.dp.toPx(), center = Offset(w / 2f, cy - 1.dp.toPx()), style = Stroke(width = 1.6f))
                drawCircle(color = faint, radius = 3.dp.toPx(), center = Offset(w / 2f, cy - 1.dp.toPx()))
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
    // Glass capsule over vinyl-black: very round, ring texture.
    ThemePersonality.SIGNATURE_RINGS -> ThemeMaterial(24.dp, 16.dp, 1.dp, false, CardTexture.VINYL_RINGS, 50.dp, 32.dp)
    // A page from a royal manuscript: near-square corners, double gilded
    // border, ruled parchment lines inside every card.
    ThemePersonality.ROYAL_FRAME -> ThemeMaterial(8.dp, 4.dp, 1.2.dp, true, CardTexture.PARCHMENT_LINES, 3.dp, 14.dp)
    ThemePersonality.CLASSIC_GLOW -> ThemeMaterial(20.dp, 12.dp, 0.75.dp, false, CardTexture.NONE, 6.dp, 32.dp)
    ThemePersonality.VELVET_BLOOM -> ThemeMaterial(26.dp, 18.dp, 0.75.dp, false, CardTexture.BLOOM, 50.dp, 32.dp)
    ThemePersonality.FORGE_HATCH -> ThemeMaterial(8.dp, 6.dp, 1.dp, false, CardTexture.HATCH, 4.dp, 14.dp)
    ThemePersonality.OCEAN_WAVES -> ThemeMaterial(22.dp, 14.dp, 0.75.dp, false, CardTexture.WAVES, 50.dp, 30.dp)
    ThemePersonality.CHRONOGRAPH_TICKS -> ThemeMaterial(14.dp, 8.dp, 1.dp, false, CardTexture.TICKS, 6.dp, 20.dp)
    ThemePersonality.BOTANICAL -> ThemeMaterial(24.dp, 16.dp, 0.75.dp, false, CardTexture.BLOOM, 50.dp, 32.dp)
    // Engraved plaque: squared corners, double gold rule, inscription lines.
    ThemePersonality.GILDED_LINES -> ThemeMaterial(10.dp, 6.dp, 1.2.dp, true, CardTexture.GILDED_RULES, 2.dp, 16.dp)
    ThemePersonality.FACETS -> ThemeMaterial(14.dp, 8.dp, 0.9.dp, false, CardTexture.FACETS, 6.dp, 20.dp)
    ThemePersonality.HORIZON -> ThemeMaterial(22.dp, 14.dp, 0.75.dp, false, CardTexture.HORIZON, 50.dp, 30.dp)
}

/**
 * Draws the theme's card texture behind card content: ruled parchment lines
 * with a manuscript margin rule for Royal, vinyl rings for Signature,
 * engraved rules for Gilded, and so on. Very low alpha by design.
 */
fun Modifier.enbeesCardTexture(material: ThemeMaterial, color: Color): Modifier = drawBehind {
    val w = size.width
    val h = size.height
    val line = color.copy(alpha = 0.20f)
    val faint = color.copy(alpha = 0.12f)
    when (material.texture) {
        CardTexture.PARCHMENT_LINES -> {
            var y = 15.dp.toPx()
            while (y < h) {
                drawLine(faint, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                y += 15.dp.toPx()
            }
            // Manuscript margin rule down the right edge, clear of the artwork.
            drawLine(
                color.copy(alpha = 0.32f),
                Offset(w - 14.dp.toPx(), 6.dp.toPx()),
                Offset(w - 14.dp.toPx(), h - 6.dp.toPx()),
                strokeWidth = 1.4f
            )
            // Illuminated corner flourishes inside the double border.
            val inset = 7.dp.toPx()
            val arm = 13.dp.toPx()
            listOf(
                Offset(inset, inset) to Offset(1f, 1f),
                Offset(w - inset, inset) to Offset(-1f, 1f),
                Offset(inset, h - inset) to Offset(1f, -1f),
                Offset(w - inset, h - inset) to Offset(-1f, -1f)
            ).forEach { (origin, dir) ->
                drawLine(line, origin, Offset(origin.x + arm * dir.x, origin.y), strokeWidth = 2f)
                drawLine(line, origin, Offset(origin.x, origin.y + arm * dir.y), strokeWidth = 2f)
                drawCircle(
                    color = line,
                    radius = 2.4f,
                    center = Offset(origin.x + 5.dp.toPx() * dir.x, origin.y + 5.dp.toPx() * dir.y)
                )
            }
        }
        CardTexture.VINYL_RINGS -> {
            val center = Offset(w, 0f)
            listOf(0.35f, 0.55f, 0.75f).forEach { fraction ->
                drawCircle(line, radius = h * fraction, center = center, style = Stroke(width = 1.1f))
            }
        }
        CardTexture.GILDED_RULES -> {
            listOf(5.dp.toPx(), 8.dp.toPx(), h - 8.dp.toPx(), h - 5.dp.toPx()).forEach { y ->
                drawLine(line, Offset(10.dp.toPx(), y), Offset(w - 10.dp.toPx(), y), strokeWidth = 1f)
            }
        }
        CardTexture.HATCH -> {
            repeat(6) { index ->
                val offset = index * 12.dp.toPx()
                drawLine(faint, Offset(w - offset, 0f), Offset(w, offset), strokeWidth = 1.2f)
            }
        }
        CardTexture.WAVES -> {
            repeat(2) { index ->
                val radius = h * (0.7f + index * 0.35f)
                drawArc(
                    color = faint,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.82f - radius, h - radius),
                    size = Size(radius * 2, radius * 2),
                    style = Stroke(width = 1.2f)
                )
            }
        }
        CardTexture.TICKS -> {
            val center = Offset(w - 18.dp.toPx(), 18.dp.toPx())
            repeat(12) { index ->
                val angle = Math.toRadians(index * 30.0)
                val innerR = 9.dp.toPx()
                val outerR = 13.dp.toPx()
                drawLine(
                    line,
                    Offset(center.x + (innerR * kotlin.math.cos(angle)).toFloat(), center.y + (innerR * kotlin.math.sin(angle)).toFloat()),
                    Offset(center.x + (outerR * kotlin.math.cos(angle)).toFloat(), center.y + (outerR * kotlin.math.sin(angle)).toFloat()),
                    strokeWidth = 1.2f
                )
            }
        }
        CardTexture.BLOOM -> {
            drawCircle(faint, radius = h * 0.55f, center = Offset(w, 0f))
            drawCircle(line, radius = h * 0.55f, center = Offset(w, 0f), style = Stroke(width = 1f))
        }
        CardTexture.FACETS -> {
            repeat(4) { index ->
                val startX = w * (0.72f + index * 0.08f)
                drawLine(faint, Offset(startX, h), Offset(w, h - (w - startX)), strokeWidth = 1.1f)
            }
        }
        CardTexture.HORIZON -> {
            repeat(3) { index ->
                val y = h - (6 + index * 7).dp.toPx()
                drawLine(faint, Offset(0f, y), Offset(w, y), strokeWidth = 1.2f)
            }
        }
        CardTexture.NONE -> Unit
    }
}

/** Corner language per theme: pill-soft for Signature, bookish-small for Royal, angular for Forge. */
fun shapesForTheme(option: AppThemeOption): Shapes = when (option.personality) {
    ThemePersonality.SIGNATURE_RINGS -> Shapes(
        extraSmall = RoundedCornerShape(14.dp),
        small = RoundedCornerShape(20.dp),
        medium = RoundedCornerShape(28.dp),
        large = RoundedCornerShape(36.dp),
        extraLarge = RoundedCornerShape(44.dp)
    )
    ThemePersonality.ROYAL_FRAME -> Shapes(
        extraSmall = RoundedCornerShape(3.dp),
        small = RoundedCornerShape(5.dp),
        medium = RoundedCornerShape(8.dp),
        large = RoundedCornerShape(12.dp),
        extraLarge = RoundedCornerShape(16.dp)
    )
    ThemePersonality.FORGE_HATCH -> Shapes(
        extraSmall = RoundedCornerShape(2.dp),
        small = RoundedCornerShape(4.dp),
        medium = RoundedCornerShape(8.dp),
        large = RoundedCornerShape(12.dp),
        extraLarge = RoundedCornerShape(16.dp)
    )
    ThemePersonality.GILDED_LINES -> Shapes(
        extraSmall = RoundedCornerShape(4.dp),
        small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(18.dp),
        extraLarge = RoundedCornerShape(24.dp)
    )
    ThemePersonality.VELVET_BLOOM, ThemePersonality.BOTANICAL -> Shapes(
        extraSmall = RoundedCornerShape(12.dp),
        small = RoundedCornerShape(18.dp),
        medium = RoundedCornerShape(26.dp),
        large = RoundedCornerShape(34.dp),
        extraLarge = RoundedCornerShape(42.dp)
    )
    ThemePersonality.OCEAN_WAVES, ThemePersonality.HORIZON -> Shapes(
        extraSmall = RoundedCornerShape(10.dp),
        small = RoundedCornerShape(16.dp),
        medium = RoundedCornerShape(24.dp),
        large = RoundedCornerShape(32.dp),
        extraLarge = RoundedCornerShape(40.dp)
    )
    ThemePersonality.CHRONOGRAPH_TICKS, ThemePersonality.FACETS -> Shapes(
        extraSmall = RoundedCornerShape(6.dp),
        small = RoundedCornerShape(10.dp),
        medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(22.dp),
        extraLarge = RoundedCornerShape(28.dp)
    )
    ThemePersonality.CLASSIC_GLOW -> EnbeesShapes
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
    themeOption: AppThemeOption = AppThemeOption.ESPRESSO_GOLD,
    darkTheme: Boolean = themeOption.isDark,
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
        LocalAppThemeOption provides themeOption
    ) {
        MaterialTheme(
            colorScheme = spec.colorScheme,
            typography = typographyForTheme(themeOption),
            shapes = shapesForTheme(themeOption),
            content = content
        )
    }
}
