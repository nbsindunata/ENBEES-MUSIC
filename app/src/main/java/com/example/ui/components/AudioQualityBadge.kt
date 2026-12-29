package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import com.example.data.local.TrackEntity
import com.example.player.usb.ActiveTrackAudioFormat

enum class AudioQualityTier {
    HI_RES,
    LOSSLESS,
    HQ_LOSSY,
    STANDARD
}

data class AudioQualityBadgeInfo(
    val tier: AudioQualityTier,
    val formatLabel: String,
    val bitDepth: Int,
    val sampleRateHz: Int
)

private val HiResYellow = Color(0xFFF5C400)
private val HiResBlack = Color(0xFF050506)
private val LosslessGold = Color(0xFFD4AF37)
private val LossySurface = Color(0xFF1F2024)
private val LossyBorder = Color(0xFF5A523B)
private val LossyText = Color(0xFFD6CAA2)
private val DirectActiveGreen = Color(0xFF4CE08A)

private val LOSSLESS_MIME_TYPES = setOf(
    "audio/flac",
    "audio/x-flac",
    "audio/alac",
    "audio/raw",
    "audio/x-wav",
    "audio/wav",
    "audio/aiff",
    "audio/x-aiff",
    "audio/dsd",
    "audio/dff",
    "audio/dsf"
)

private val LOSSLESS_EXTENSIONS = setOf("flac", "wav", "alac", "aiff", "aif", "wv", "ape", "dsf", "dff")

private val KNOWN_LOSSY_MIME_SUBSTRINGS = listOf(
    "opus",
    "vorbis",
    "mp4a",
    "aac",
    "mpeg",
    "mp3",
    "webm",
    "ogg",
    "ac3",
    "eac3"
)

@OptIn(UnstableApi::class)
private fun isHighBitDepthPcmEncoding(pcmEncoding: Int): Boolean =
    pcmEncoding == C.ENCODING_PCM_24BIT ||
        pcmEncoding == C.ENCODING_PCM_24BIT_BIG_ENDIAN ||
        pcmEncoding == C.ENCODING_PCM_32BIT ||
        pcmEncoding == C.ENCODING_PCM_32BIT_BIG_ENDIAN ||
        pcmEncoding == C.ENCODING_PCM_FLOAT

@OptIn(UnstableApi::class)
private fun pcmEncodingBitDepth(pcmEncoding: Int): Int = when (pcmEncoding) {
    C.ENCODING_PCM_8BIT -> 8
    C.ENCODING_PCM_16BIT -> 16
    C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 24
    C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 32
    else -> 0
}

fun resolveLossyShortLabel(
    mimeType: String?,
    containerExtension: String?,
    fallbackFormatLabel: String
): String {
    val m = mimeType?.lowercase().orEmpty()
    val ext = containerExtension?.lowercase().orEmpty()
    val fb = fallbackFormatLabel.lowercase()
    // The decoded MIME type is authoritative: a predicted fallback
    // label or a container extension must never outvote it (that
    // mix printed AAC over an Opus decoder). Extension and label
    // only speak when the MIME type names no codec.
    return when {
        m.contains("opus") -> "OPUS"
        m.contains("mp4a") || m.contains("aac") -> "AAC"
        m.contains("vorbis") -> "OGG"
        m.contains("mpeg") || m.contains("mp3") -> "MP3"
        m.contains("webm") -> "OPUS"
        ext == "opus" || ext == "webm" -> "OPUS"
        ext == "m4a" || ext == "aac" -> "AAC"
        ext == "ogg" -> "OGG"
        ext == "mp3" -> "MP3"
        fb.contains("opus") || fb.contains("webm") -> "OPUS"
        fb.contains("aac") || fb.contains("m4a") -> "AAC"
        fb.contains("ogg") || fb.contains("vorbis") -> "OGG"
        fb.contains("mp3") -> "MP3"
        else -> "HQ"
    }
}

/**
 * Classifies audio quality strictly from the real ExoPlayer track Format and container metadata
 * (never from DAC max sample rate). Safely handles Format.NO_VALUE (-1) and lossy streams.
 */
fun classifyAudioQuality(
    mimeType: String?,
    sampleRateHz: Int,
    pcmEncoding: Int,
    containerExtension: String? = null,
    bitrateBps: Int = -1,
    fallbackIsLossless: Boolean = false,
    fallbackFormatLabel: String = "",
    fallbackBitDepth: Int = 0,
    fallbackSampleRateHz: Int = 0,
    fallbackBitrateKbps: Int = 0
): AudioQualityBadgeInfo {
    val normalizedMime = mimeType?.lowercase()?.trim().orEmpty()
    val normalizedExt = containerExtension?.lowercase()?.trim()?.removePrefix(".").orEmpty()
    val normalizedFb = fallbackFormatLabel.lowercase().trim()

    val validSampleRate = when {
        sampleRateHz > 0 -> sampleRateHz
        fallbackSampleRateHz > 0 -> fallbackSampleRateHz
        else -> 0
    }
    val validBitrateKbps = when {
        bitrateBps > 0 -> bitrateBps / 1000
        fallbackBitrateKbps > 0 -> fallbackBitrateKbps
        else -> 0
    }
    val bitDepthFromEncoding = pcmEncodingBitDepth(pcmEncoding)
    val effectiveBitDepth = when {
        bitDepthFromEncoding > 0 -> bitDepthFromEncoding
        fallbackBitDepth > 0 -> fallbackBitDepth
        else -> 0
    }

    val isExplicitlyLossy = normalizedMime.isNotEmpty() &&
        KNOWN_LOSSY_MIME_SUBSTRINGS.any { normalizedMime.contains(it) } &&
        normalizedMime !in LOSSLESS_MIME_TYPES

    val isLosslessMime = normalizedMime in LOSSLESS_MIME_TYPES
    val isLosslessExt = normalizedExt in LOSSLESS_EXTENSIONS
    val isLosslessLabel = normalizedFb in LOSSLESS_EXTENSIONS ||
        normalizedFb.contains("flac") ||
        normalizedFb.contains("alac") ||
        normalizedFb.contains("wav") ||
        normalizedFb.contains("aiff")

    // Never promote a known lossy stream (e.g., Opus 48 kHz or AAC) to HI_RES or LOSSLESS.
    val isTrulyLossless = if (isExplicitlyLossy) {
        false
    } else if (isLosslessMime || isLosslessExt) {
        true
    } else if (normalizedMime.isEmpty()) {
        fallbackIsLossless || isLosslessLabel
    } else {
        false
    }

    return if (isTrulyLossless) {
        val isHiRes = validSampleRate > 48_000 ||
            isHighBitDepthPcmEncoding(pcmEncoding) ||
            effectiveBitDepth >= 24
        val label = when {
            normalizedMime.contains("flac") || normalizedExt == "flac" -> "FLAC"
            normalizedMime.contains("alac") || normalizedExt == "alac" -> "ALAC"
            normalizedMime.contains("wav") || normalizedExt == "wav" -> "WAV"
            normalizedMime.contains("aiff") || normalizedExt == "aiff" -> "AIFF"
            else -> fallbackFormatLabel.uppercase().ifBlank { "LOSSLESS" }
        }
        AudioQualityBadgeInfo(
            tier = if (isHiRes) AudioQualityTier.HI_RES else AudioQualityTier.LOSSLESS,
            formatLabel = label,
            bitDepth = if (effectiveBitDepth > 0) effectiveBitDepth else 16,
            sampleRateHz = validSampleRate
        )
    } else {
        val shortLabel = resolveLossyShortLabel(normalizedMime, normalizedExt, fallbackFormatLabel)
        val isHighQualityLossy = isExplicitlyLossy ||
            validBitrateKbps >= 96 ||
            normalizedMime.isNotEmpty() ||
            shortLabel != "HQ"
        AudioQualityBadgeInfo(
            tier = if (isHighQualityLossy) AudioQualityTier.HQ_LOSSY else AudioQualityTier.STANDARD,
            formatLabel = shortLabel,
            bitDepth = 0,
            sampleRateHz = validSampleRate
        )
    }
}

fun classifyTrackAudioQuality(
    track: TrackEntity,
    activeFormat: ActiveTrackAudioFormat
): AudioQualityBadgeInfo {
    val trackExt = track.uriString
        .substringBefore('?')
        .substringAfterLast('.', missingDelimiterValue = "")
        .lowercase()
        .takeIf { it.isNotBlank() && it.length <= 8 }
    // A decoded-format snapshot from the previous song must never
    // badge this one; without a matching identity it is ignored.
    val snapshot = activeFormat.takeIf { it.matchesTrack(track.stableId, track.uriString) }
    return classifyAudioQuality(
        mimeType = snapshot?.sampleMimeType?.takeIf { it.isNotBlank() }
            ?: track.mimeType.takeIf { it.isNotBlank() },
        sampleRateHz = snapshot?.sampleRateHz ?: -1,
        pcmEncoding = snapshot?.pcmEncoding ?: -1,
        containerExtension = snapshot?.containerExtension ?: trackExt,
        bitrateBps = snapshot?.bitrateBps ?: -1,
        fallbackIsLossless = track.isLossless,
        fallbackFormatLabel = track.formatLabel,
        fallbackBitDepth = track.bitDepth,
        fallbackSampleRateHz = track.sampleRateHz,
        fallbackBitrateKbps = track.bitrateKbps
    )
}

/**
 * Classic yellow-black "Hi-Res AUDIO" audiophile sticker badge (compact 22.dp–24.dp tall,
 * min 48.dp touch target when clickable). Strictly reflects the actual decoded track format.
 */
@Composable
fun AudioQualityBadge(
    tier: AudioQualityTier,
    isBitPerfectActive: Boolean,
    formatLabel: String = "",
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (tier == AudioQualityTier.STANDARD && !isBitPerfectActive) return

    val description = when (tier) {
        AudioQualityTier.HI_RES -> if (isBitPerfectActive) "Hi-Res Audio USB Direct Bit-Perfect" else "Hi-Res Audio"
        AudioQualityTier.LOSSLESS -> if (isBitPerfectActive) "Lossless Audio USB Direct Bit-Perfect" else "Lossless Audio"
        AudioQualityTier.HQ_LOSSY -> "${formatLabel.ifBlank { "HQ" }} Audio"
        AudioQualityTier.STANDARD -> "Standard Audio"
    }

    val containerModifier = if (onClick != null) {
        modifier
            .minimumInteractiveComponentSize()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .testTag("audio_quality_badge")
    } else {
        modifier
            .semantics { contentDescription = description }
            .testTag("audio_quality_badge")
    }

    Row(
        modifier = containerModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        when (tier) {
            AudioQualityTier.HI_RES -> {
                Surface(
                    shape = RoundedCornerShape(2.5.dp),
                    color = HiResBlack,
                    border = BorderStroke(1.dp, HiResYellow)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.height(23.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Hi-Res",
                            color = HiResYellow,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            lineHeight = 9.sp,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 4.5.dp, vertical = 1.dp)
                        )
                        Box(
                            modifier = Modifier
                                .background(HiResYellow)
                                .padding(horizontal = 5.dp, vertical = 0.5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "AUDIO",
                                color = HiResBlack,
                                fontSize = 6.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.1.sp,
                                lineHeight = 7.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            AudioQualityTier.LOSSLESS -> {
                Surface(
                    shape = RoundedCornerShape(2.5.dp),
                    color = HiResBlack.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, LosslessGold)
                ) {
                    Text(
                        text = "LOSSLESS",
                        color = LosslessGold,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.5.dp)
                    )
                }
            }
            AudioQualityTier.HQ_LOSSY -> {
                Surface(
                    shape = RoundedCornerShape(2.5.dp),
                    color = LossySurface,
                    border = BorderStroke(0.75.dp, LossyBorder)
                ) {
                    Text(
                        text = formatLabel.ifBlank { "HQ" }.uppercase(),
                        color = LossyText,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.6.sp,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.5.dp)
                    )
                }
            }
            AudioQualityTier.STANDARD -> Unit
        }

        if (isBitPerfectActive) {
            Surface(
                shape = RoundedCornerShape(2.5.dp),
                color = HiResBlack.copy(alpha = 0.9f),
                border = BorderStroke(0.75.dp, DirectActiveGreen.copy(alpha = 0.8f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(DirectActiveGreen)
                    )
                    Text(
                        text = "DIRECT",
                        color = DirectActiveGreen,
                        fontSize = 6.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
