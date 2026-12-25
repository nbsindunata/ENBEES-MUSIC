package com.example.ui.screens

import androidx.compose.ui.graphics.vector.ImageVector
import com.example.ui.components.EnbeesIcons

enum class PlayerLayoutStyle(
    val key: String,
    val titleId: String,
    val titleEn: String,
    val subtitleId: String,
    val subtitleEn: String,
    val icon: ImageVector
) {
    ENBEES_SIGNATURE(
        key = "ENBEES_SIGNATURE",
        titleId = "Enbees Signature",
        titleEn = "Enbees Signature",
        subtitleId = "Artwork besar & kapsul kaca emas",
        subtitleEn = "Bold artwork & gold glass capsule",
        icon = EnbeesIcons.LayoutGrid
    ),
    TURNTABLE(
        key = "TURNTABLE",
        titleId = "Turntable Vinyl",
        titleEn = "Turntable Vinyl",
        subtitleId = "Piringan besar & jarum",
        subtitleEn = "Offset disc & tonearm",
        icon = EnbeesIcons.Library
    ),
    CASSETTE(
        key = "CASSETTE",
        titleId = "Kaset Retro",
        titleEn = "Retro Cassette",
        subtitleId = "Pita magnetik 90-an & VU",
        subtitleEn = "90s dual-reel tape & VU",
        icon = EnbeesIcons.Queue
    ),
    VINTAGE_RADIO(
        key = "VINTAGE_RADIO",
        titleId = "Radio Klasik",
        titleEn = "Vintage Radio",
        subtitleId = "Skala frekuensi analog",
        subtitleEn = "Warm analog tuner dial",
        icon = EnbeesIcons.Equalizer
    ),
    MINIDISC(
        key = "MINIDISC",
        titleId = "MiniDisc Y2K",
        titleEn = "MiniDisc Y2K",
        subtitleId = "Kaset optik & layar LCD",
        subtitleEn = "Optical disc & dot LCD",
        icon = EnbeesIcons.Pipeline
    ),
    MODERN_COVER(
        key = "MODERN_COVER",
        titleId = "Sampul Modern",
        titleEn = "Modern Cover",
        subtitleId = "Cover besar & rapi",
        subtitleEn = "Bold cover & clean deck",
        icon = EnbeesIcons.LayoutGrid
    ),
    CENTERED_VINYL(
        key = "CENTERED_VINYL",
        titleId = "Vinyl Tengah",
        titleEn = "Centered Vinyl",
        subtitleId = "Piringan simetris",
        subtitleEn = "Symmetric spinning disc",
        icon = EnbeesIcons.LibraryFilled
    ),
    FULL_POSTER(
        key = "FULL_POSTER",
        titleId = "Poster Penuh",
        titleEn = "Full Poster",
        subtitleId = "Artwork layar penuh",
        subtitleEn = "Full-bleed cinematic art",
        icon = EnbeesIcons.OutputPhone
    ),
    SPEAKER_CONE(
        key = "SPEAKER_CONE",
        titleId = "Speaker Woofer",
        titleEn = "Woofer Speaker",
        subtitleId = "Cone besar & rel kaca",
        subtitleEn = "Oversized cone & glass rail",
        icon = EnbeesIcons.OutputSpeaker
    );

    fun title(isIndonesian: Boolean): String = if (isIndonesian) titleId else titleEn
    fun subtitle(isIndonesian: Boolean): String = if (isIndonesian) subtitleId else subtitleEn

    companion object {
        fun fromKey(rawKey: String?): PlayerLayoutStyle {
            return entries.firstOrNull { it.key.equals(rawKey, ignoreCase = true) } ?: ENBEES_SIGNATURE
        }
    }
}
