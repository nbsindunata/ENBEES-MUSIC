package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

val DisplaySerifFont = FontFamily(
    Font(R.font.cormorant_garamond, FontWeight.Normal),
    Font(R.font.cormorant_garamond, FontWeight.SemiBold),
    Font(R.font.cormorant_garamond, FontWeight.Bold)
)

val BodySansFont = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold)
)

val TechnicalMonoFont = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium)
)

val PlayfairDisplayFont = singleWeightFamily(R.font.playfair_display)
val LoraFont = singleWeightFamily(R.font.lora)
val SpaceGroteskFont = singleWeightFamily(R.font.space_grotesk)
val OswaldFont = singleWeightFamily(R.font.oswald)
val MontserratFont = singleWeightFamily(R.font.montserrat)
val SyneFont = singleWeightFamily(R.font.syne)
val OutfitFont = singleWeightFamily(R.font.outfit)
val FrauncesFont = singleWeightFamily(R.font.fraunces)
val CinzelFont = singleWeightFamily(R.font.cinzel)
val QuicksandFont = singleWeightFamily(R.font.quicksand)

private fun singleWeightFamily(resId: Int): FontFamily = FontFamily(
    Font(resId, FontWeight.Normal),
    Font(resId, FontWeight.Medium),
    Font(resId, FontWeight.SemiBold),
    Font(resId, FontWeight.Bold)
)

fun displayFontForTheme(option: AppThemeOption): FontFamily = when (option) {
    AppThemeOption.ESPRESSO_GOLD -> DisplaySerifFont
    AppThemeOption.ROSEWOOD_QUARTZ -> FrauncesFont
    AppThemeOption.VELVET_BURGUNDY -> PlayfairDisplayFont
    AppThemeOption.IVORY_CHAMPAGNE -> CinzelFont
    AppThemeOption.OBSIDIAN_FORGE -> OswaldFont
    AppThemeOption.MIDNIGHT_SAPPHIRE -> SyneFont
    AppThemeOption.CRIMSON_ONYX -> OswaldFont
    AppThemeOption.CHRONOGRAPH_OLIVE -> SpaceGroteskFont
    AppThemeOption.PEARL_SAGE -> LoraFont
    AppThemeOption.IMPERIAL_JADE -> PlayfairDisplayFont
    AppThemeOption.OBSIDIAN_GOLD -> CinzelFont
    AppThemeOption.AMETHYST_NOIR -> PlayfairDisplayFont
    AppThemeOption.OCEANIC_TEAL -> SyneFont
    AppThemeOption.SUNSET_TERRACOTTA -> FrauncesFont
    AppThemeOption.ARCTIC_PLATINUM -> SpaceGroteskFont
    AppThemeOption.HONEY_AMBER -> LoraFont
}

fun bodyFontForTheme(option: AppThemeOption): FontFamily = when (option) {
    AppThemeOption.ESPRESSO_GOLD -> BodySansFont
    AppThemeOption.ROSEWOOD_QUARTZ -> QuicksandFont
    AppThemeOption.VELVET_BURGUNDY -> LoraFont
    AppThemeOption.IVORY_CHAMPAGNE -> BodySansFont
    AppThemeOption.OBSIDIAN_FORGE -> SpaceGroteskFont
    AppThemeOption.MIDNIGHT_SAPPHIRE -> MontserratFont
    AppThemeOption.CRIMSON_ONYX -> OutfitFont
    AppThemeOption.CHRONOGRAPH_OLIVE -> MontserratFont
    AppThemeOption.PEARL_SAGE -> QuicksandFont
    AppThemeOption.IMPERIAL_JADE -> OutfitFont
    AppThemeOption.OBSIDIAN_GOLD -> BodySansFont
    AppThemeOption.AMETHYST_NOIR -> OutfitFont
    AppThemeOption.OCEANIC_TEAL -> MontserratFont
    AppThemeOption.SUNSET_TERRACOTTA -> BodySansFont
    AppThemeOption.ARCTIC_PLATINUM -> OutfitFont
    AppThemeOption.HONEY_AMBER -> QuicksandFont
}

fun buildThemeTypography(
    displayFont: FontFamily,
    bodyFont: FontFamily,
    monoFont: FontFamily = TechnicalMonoFont
): Typography = Typography(
    displaySmall = TextStyle(
        fontFamily = displayFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = displayFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.25).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = displayFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp
    ),
    titleLarge = TextStyle(
        fontFamily = bodyFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = bodyFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.1.sp
    ),
    titleSmall = TextStyle(
        fontFamily = bodyFont,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = bodyFont,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = bodyFont,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontFamily = bodyFont,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = bodyFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.2.sp
    ),
    labelMedium = TextStyle(
        fontFamily = monoFont,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.4.sp
    ),
    labelSmall = TextStyle(
        fontFamily = monoFont,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        letterSpacing = 0.5.sp
    )
)

fun typographyForTheme(option: AppThemeOption): Typography = buildThemeTypography(
    displayFont = displayFontForTheme(option),
    bodyFont = bodyFontForTheme(option),
    monoFont = TechnicalMonoFont
)

val Typography: Typography = buildThemeTypography(
    displayFont = DisplaySerifFont,
    bodyFont = BodySansFont,
    monoFont = TechnicalMonoFont
)
