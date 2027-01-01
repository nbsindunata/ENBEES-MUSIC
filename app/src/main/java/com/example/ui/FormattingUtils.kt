package com.example.ui

import com.example.data.local.TrackEntity
import com.example.player.usb.ActiveTrackAudioFormat
import com.example.repository.MetadataParser
import java.util.Locale

fun TrackEntity.displayTitle(): String = MetadataParser.displayTitle(this)

fun TrackEntity.displayArtist(): String = MetadataParser.displayArtist(this)

fun TrackEntity.displaySubtitle(): String {
    val cleanArtist = displayArtist()
    val cleanAlbum = album.trim()
    val genericAlbums = setOf(
        "", "youtube", "audius", "soundcloud", "hearthis", "hearthis.at",
        "ccmixter", "internet archive", "jiosaavn", "bandcamp",
        "musik online", "online", "koleksi pilihan", "enbees music",
        "single", "unknown", "unknown album"
    )
    return if (cleanAlbum.lowercase(Locale.ROOT) in genericAlbums) {
        cleanArtist
    } else {
        "$cleanArtist • $cleanAlbum"
    }
}

fun formatDurationClock(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L)) / 1000L
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

fun formatListeningDurationReadable(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L)) / 1000L
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return when {
        hours > 0 -> "${hours}h ${minutes}m"
        minutes > 0 -> "${minutes}m ${seconds}s"
        else -> "${seconds}s"
    }
}

fun formatSampleRateKhz(sampleRateHz: Int): String {
    val khz = sampleRateHz / 1000.0
    return if (khz % 1.0 == 0.0) {
        "${khz.toInt()} kHz"
    } else {
        String.format(Locale.US, "%.1f kHz", khz)
    }
}

fun TrackEntity.technicalSummary(): String {
    val sr = formatSampleRateKhz(sampleRateHz)
    return if (bitDepth > 0 && isLossless) {
        "$formatLabel • ${bitDepth}-bit / $sr"
    } else if (bitrateKbps > 0) {
        "$formatLabel • ${bitrateKbps} kbps • $sr"
    } else {
        "$formatLabel • $sr"
    }
}

fun TrackEntity.albumArtModel(): Any? {
    return if (albumId > 0L) {
        "content://media/external/audio/albumart/$albumId"
    } else null
}

/**
 * Display copy of this track corrected to the codec ExoPlayer is
 * actually decoding. The stored track carries the format predicted
 * at resolve time, which goes stale on a backup-stream switch, a
 * cached URL, or a fallback source (seen on device: opus decoder
 * and OPUS badge over an AAC 128 kbps spec line). Only a snapshot
 * decoded from this track may correct it; identity fields and the
 * stored track stay untouched.
 */
fun TrackEntity.withActualDecodedFormat(snapshot: ActiveTrackAudioFormat): TrackEntity {
    val actual = snapshot.takeIf { it.matchesTrack(stableId, uriString) } ?: return this
    val actualLabel = actual.actualFormatLabel() ?: return this
    val actualLossless = actualLabel in setOf("FLAC", "ALAC", "WAV", "AIFF", "DSD")
    return copy(
        formatLabel = actualLabel,
        mimeType = actual.sampleMimeType?.takeIf { it.isNotBlank() } ?: mimeType,
        isLossless = actualLossless,
        // A lossy codec has no bit depth; keeping a predicted
        // 24-bit would print a lossless-style spec line.
        bitDepth = if (actualLossless) bitDepth else 0,
        sampleRateHz = actual.sampleRateHz.takeIf { it > 0 } ?: sampleRateHz,
        bitrateKbps = actual.bitrateBps.takeIf { it > 0 }?.div(1_000)?.takeIf { it > 0 }
            ?: bitrateKbps,
        channels = actual.channelCount.takeIf { it > 0 } ?: channels
    )
}
