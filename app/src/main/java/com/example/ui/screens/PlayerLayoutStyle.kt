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
    ),
    REEL_TO_REEL(
        key = "REEL_TO_REEL",
        titleId = "Reel-to-Reel Studio",
        titleEn = "Reel-to-Reel Studio",
        subtitleId = "Gulungan pita mesin studio",
        subtitleEn = "Open-reel studio deck",
        icon = EnbeesIcons.LibraryFilled
    ),
    GUNUNGAN(
        key = "GUNUNGAN",
        titleId = "Gunungan",
        titleEn = "Gunungan",
        subtitleId = "Bingkai wayang & kawung emas",
        subtitleEn = "Wayang arch & gold kawung",
        icon = EnbeesIcons.LayoutGrid
    ),
    OSCILLOSCOPE(
        key = "OSCILLOSCOPE",
        titleId = "Osiloskop Hi-Res",
        titleEn = "Hi-Res Oscilloscope",
        subtitleId = "Gelombang sinyal & readout lab",
        subtitleEn = "Signal trace & lab readouts",
        icon = EnbeesIcons.Equalizer
    ),
    RODA_KLASIK(
        key = "RODA_KLASIK",
        titleId = "Roda Klasik",
        titleEn = "Classic Wheel",
        subtitleId = "Click wheel putih, putar untuk volume/seek",
        subtitleEn = "White click wheel, turn for volume/seek",
        icon = EnbeesIcons.LayoutGrid
    );

    fun title(isIndonesian: Boolean): String = if (isIndonesian) titleId else titleEn
    fun subtitle(isIndonesian: Boolean): String = if (isIndonesian) subtitleId else subtitleEn

    companion object {
        fun fromKey(rawKey: String?): PlayerLayoutStyle {
            return entries.firstOrNull { it.key.equals(rawKey, ignoreCase = true) } ?: ENBEES_SIGNATURE
        }
    }
}
