package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

val DisplaySerifFont = singleWeightFamily(R.font.cormorant_garamond)
val BodySansFont = singleWeightFamily(R.font.plus_jakarta_sans)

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
val BodoniModaFont = singleWeightFamily(R.font.bodoni_moda)
val DmSerifDisplayFont = singleWeightFamily(R.font.dm_serif_display)
val BebasNeueFont = singleWeightFamily(R.font.bebas_neue)
val BricolageGrotesqueFont = singleWeightFamily(R.font.bricolage_grotesque)
val InstrumentSerifFont = singleWeightFamily(R.font.instrument_serif)
val ChakraPetchFont = singleWeightFamily(R.font.chakra_petch)
val PhilosopherFont = singleWeightFamily(R.font.philosopher)
val ManropeFont = singleWeightFamily(R.font.manrope)
val SoraFont = singleWeightFamily(R.font.sora)
val UrbanistFont = singleWeightFamily(R.font.urbanist)
val DmSansFont = singleWeightFamily(R.font.dm_sans)
val FigtreeFont = singleWeightFamily(R.font.figtree)
val LexendFont = singleWeightFamily(R.font.lexend)
val NunitoFont = singleWeightFamily(R.font.nunito)

private fun singleWeightFamily(resId: Int): FontFamily = FontFamily(
    Font(resId, FontWeight.Normal),
    Font(resId, FontWeight.Medium),
    Font(resId, FontWeight.SemiBold),
    Font(resId, FontWeight.Bold)
)

fun displayFontForTheme(option: AppThemeOption): FontFamily = when (option) {
    AppThemeOption.ENBEES_SIGNATURE -> OutfitFont
    AppThemeOption.ROYAL_MANUSCRIPT -> CinzelFont
    AppThemeOption.CYBERPUNK_NEON -> ChakraPetchFont
    AppThemeOption.PREAMP_RACK -> OswaldFont
    AppThemeOption.SYNTHWAVE -> SyneFont
    AppThemeOption.KASET_WALKMAN -> BebasNeueFont
    AppThemeOption.PUTIH_BERSIH -> OutfitFont
    AppThemeOption.HITAM_OLED -> SpaceGroteskFont
    AppThemeOption.TOKYO_SIGNAL -> SpaceGroteskFont
    AppThemeOption.BIRU_ABU_LEMBUT -> ManropeFont
    AppThemeOption.MONOKROM -> OswaldFont
    AppThemeOption.NIGHT_DRIVE -> ChakraPetchFont
    AppThemeOption.SENJA_GURUN -> LoraFont
    AppThemeOption.SAKURA_KYOTO -> InstrumentSerifFont
    AppThemeOption.DEEP_SPACE -> SpaceGroteskFont
    AppThemeOption.TAMAN_BOTANI -> FrauncesFont
    AppThemeOption.CHRONOGRAPH -> ChakraPetchFont
    AppThemeOption.LACQUER_GIOK -> PhilosopherFont
    AppThemeOption.KEDAI_KOPI -> PlayfairDisplayFont
    AppThemeOption.TOKO_VINYL -> DmSerifDisplayFont
}

fun bodyFontForTheme(option: AppThemeOption): FontFamily = when (option) {
    AppThemeOption.ENBEES_SIGNATURE -> BodySansFont
    AppThemeOption.ROYAL_MANUSCRIPT -> LoraFont
    AppThemeOption.CYBERPUNK_NEON -> SpaceGroteskFont
    AppThemeOption.PREAMP_RACK -> SpaceGroteskFont
    AppThemeOption.SYNTHWAVE -> OutfitFont
    AppThemeOption.KASET_WALKMAN -> QuicksandFont
    AppThemeOption.PUTIH_BERSIH -> DmSansFont
    AppThemeOption.HITAM_OLED -> ManropeFont
    AppThemeOption.TOKYO_SIGNAL -> DmSansFont
    AppThemeOption.BIRU_ABU_LEMBUT -> DmSansFont
    AppThemeOption.MONOKROM -> MontserratFont
    AppThemeOption.NIGHT_DRIVE -> ManropeFont
    AppThemeOption.SENJA_GURUN -> OutfitFont
    AppThemeOption.SAKURA_KYOTO -> NunitoFont
    AppThemeOption.DEEP_SPACE -> SoraFont
    AppThemeOption.TAMAN_BOTANI -> FigtreeFont
    AppThemeOption.CHRONOGRAPH -> UrbanistFont
    AppThemeOption.LACQUER_GIOK -> SoraFont
    AppThemeOption.KEDAI_KOPI -> LoraFont
    AppThemeOption.TOKO_VINYL -> UrbanistFont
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
