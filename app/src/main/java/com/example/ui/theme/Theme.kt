package com.example.ui.theme

import android.app.Activity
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
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

enum class AppThemeOption(
    val isDark: Boolean,
    val previewBg: Color,
    val previewPrimary: Color,
    val previewSecondary: Color
) {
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

    fun toggledCounterpart(): AppThemeOption = when (this) {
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
        else -> if (isDark) IVORY_CHAMPAGNE else ESPRESSO_GOLD
    }

    companion object {
        fun fromKey(key: String?, darkFallback: Boolean = true): AppThemeOption {
            val match = entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
            if (match != null) return match
            return if (darkFallback) ESPRESSO_GOLD else IVORY_CHAMPAGNE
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

private fun themeSpecFor(option: AppThemeOption): ThemeSpec = when (option) {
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

/**
 * Applies a subtle, classic multi-stop vertical gradient with a delicate ambient glow
 * tailored to the currently active Enbees theme.
 */
fun Modifier.enbeesClassicBackdrop(): Modifier = composed {
    val accents = LocalEnbeesAccents.current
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
        }
    }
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

    CompositionLocalProvider(LocalEnbeesAccents provides spec.accents) {
        MaterialTheme(
            colorScheme = spec.colorScheme,
            typography = typographyForTheme(themeOption),
            shapes = EnbeesShapes,
            content = content
        )
    }
}
