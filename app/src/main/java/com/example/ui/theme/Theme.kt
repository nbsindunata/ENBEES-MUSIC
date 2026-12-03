package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val AurumDarkColorScheme = darkColorScheme(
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
)

private val AurumLightColorScheme = lightColorScheme(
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
)

@Immutable
data class AurumAccents(
    val goldAccent: Color,
    val goldSoft: Color,
    val hiResGoldBg: Color,
    val hiResGoldText: Color,
    val cardBorder: Color,
    val espressoDepth: Color
)

val LocalAurumAccents = staticCompositionLocalOf {
    AurumAccents(
        goldAccent = ChampagneGold,
        goldSoft = WarmGoldHighlight,
        hiResGoldBg = HiResBadgeContainer,
        hiResGoldText = AmberHiRes,
        cardBorder = HairlineWalnutOutline,
        espressoDepth = EspressoBackground
    )
}

val AurumShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun AurumAudioTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) AurumDarkColorScheme else AurumLightColorScheme
    val accents = if (darkTheme) {
        AurumAccents(
            goldAccent = ChampagneGold,
            goldSoft = WarmGoldHighlight,
            hiResGoldBg = HiResBadgeContainer,
            hiResGoldText = AmberHiRes,
            cardBorder = HairlineWalnutOutline,
            espressoDepth = EspressoBackground
        )
    } else {
        AurumAccents(
            goldAccent = AntiqueGoldPrimary,
            goldSoft = DeepBronzeText,
            hiResGoldBg = AntiqueGoldContainerLight,
            hiResGoldText = DeepBronzeText,
            cardBorder = SandOutlineLight,
            espressoDepth = CreamSurface
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
    }

    CompositionLocalProvider(LocalAurumAccents provides accents) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = AurumShapes,
            content = content
        )
    }
}
