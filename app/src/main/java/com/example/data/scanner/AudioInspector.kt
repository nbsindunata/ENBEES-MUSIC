package com.example.data.scanner

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class AudioTechnicalSpecs(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val genre: String? = null,
    val durationMs: Long = 0L,
    val formatLabel: String = "AUDIO",
    val sampleRateHz: Int = 44100,
    val bitDepth: Int = 16,
    val bitrateKbps: Int = 0,
    val channels: Int = 2,
    val isLossless: Boolean = false,
    val isHiRes: Boolean = false
)

object AudioInspector {

    fun inspect(
        context: Context,
        uri: Uri,
        displayName: String = "",
        mimeType: String = "",
        fileSizeBytes: Long = 0L,
        knownDurationMs: Long = 0L
    ): AudioTechnicalSpecs {
        val ext = displayName.substringAfterLast('.', "").lowercase()
        var formatLabel = inferFormatLabel(ext, mimeType)
        var sampleRate = 44100
        var bitDepth = if (formatLabel in setOf("FLAC", "WAV", "ALAC", "AIFF")) 16 else 0
        var channels = 2
        var bitrateKbps = 0
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var genre: String? = null
        var durationMs = knownDurationMs

        // 1. Parse raw container header & embedded Vorbis/RIFF tags (FLAC / WAV)
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                when (formatLabel) {
                    "FLAC" -> parseFlacMetadata(stream)?.let { parsed ->
                        if (parsed.sampleRateHz > 0) sampleRate = parsed.sampleRateHz
                        if (parsed.bitDepth > 0) bitDepth = parsed.bitDepth
                        if (parsed.channels > 0) channels = parsed.channels
                        if (!parsed.title.isNullOrBlank()) title = parsed.title
                        if (!parsed.artist.isNullOrBlank()) artist = parsed.artist
                        if (!parsed.album.isNullOrBlank()) album = parsed.album
                        if (!parsed.genre.isNullOrBlank()) genre = parsed.genre
                    }
                    "WAV" -> parseWavHeaderAndInfo(stream)?.let { parsed ->
                        if (parsed.sampleRateHz > 0) sampleRate = parsed.sampleRateHz
                        if (parsed.bitDepth > 0) bitDepth = parsed.bitDepth
                        if (parsed.channels > 0) channels = parsed.channels
                        if (!parsed.title.isNullOrBlank()) title = parsed.title
                        if (!parsed.artist.isNullOrBlank()) artist = parsed.artist
                        if (!parsed.album.isNullOrBlank()) album = parsed.album
                        if (!parsed.genre.isNullOrBlank()) genre = parsed.genre
                    }
                }
            }
        }

        // 2. MediaExtractor for codec/sampleRate/bitrate details (only when still needed)
        val needsExtractor = formatLabel == "AUDIO" || sampleRate <= 0 || bitDepth == 0 ||
            formatLabel !in setOf("FLAC", "WAV")
        if (needsExtractor) {
            val extractor = MediaExtractor()
            try {
                runCatching {
                    extractor.setDataSource(context, uri, null)
                    for (i in 0 until extractor.trackCount) {
                        val format = extractor.getTrackFormat(i)
                        val trackMime = format.getString(MediaFormat.KEY_MIME) ?: continue
                        if (trackMime.startsWith("audio/")) {
                            if (formatLabel == "AUDIO") {
                                formatLabel = inferFormatLabel(ext, trackMime)
                            }
                            if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                val sr = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                if (sr > 0) sampleRate = sr
                            }
                            if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                val ch = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                if (ch > 0) channels = ch
                            }
                            if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                                val br = format.getInteger(MediaFormat.KEY_BIT_RATE)
                                if (br > 0) bitrateKbps = br / 1000
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                                format.containsKey(MediaFormat.KEY_PCM_ENCODING)
                            ) {
                                val pcm = format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                if (bitDepth == 0) {
                                    bitDepth = when (pcm) {
                                        android.media.AudioFormat.ENCODING_PCM_FLOAT -> 32
                                        android.media.AudioFormat.ENCODING_PCM_8BIT -> 8
                                        21 -> 24
                                        22 -> 32
                                        else -> 16
                                    }
                                }
                            }
                            if (trackMime == "audio/alac") {
                                formatLabel = "ALAC"
                            }
                            break
                        }
                    }
                }
            } finally {
                runCatching { extractor.release() }
            }
        }

        // 3. MediaMetadataRetriever for ID3/MP4/Vorbis tags if still missing
        val needsRetriever = title.isNullOrBlank() || artist.isNullOrBlank() ||
            album.isNullOrBlank() || genre.isNullOrBlank() || durationMs <= 0L
        if (needsRetriever) {
            val retriever = MediaMetadataRetriever()
            try {
                runCatching {
                    retriever.setDataSource(context, uri)
                    if (title.isNullOrBlank()) {
                        title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                            ?.cleanTag()
                    }
                    if (artist.isNullOrBlank()) {
                        artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.cleanTag()
                            ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.cleanTag()
                            ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_AUTHOR)?.cleanTag()
                            ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER)?.cleanTag()
                    }
                    if (album.isNullOrBlank()) {
                        album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                            ?.cleanTag()
                    }
                    if (genre.isNullOrBlank()) {
                        genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
                            ?.cleanTag()
                    }
                    if (durationMs <= 0L) {
                        durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    }
                    if (bitrateKbps <= 0) {
                        val br = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
                        if (br > 0) bitrateKbps = br / 1000
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val bits = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull()
                        if (bits != null && bits > 0) bitDepth = bits
                        val sr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull()
                        if (sr != null && sr > 0) sampleRate = sr
                    }
                }
            } finally {
                runCatching { retriever.release() }
            }
        }

        // 4. Smart filename fallback (e.g. "01. Artist - Title.flac" or "Artist - Title.wav")
        if (artist.isNullOrBlank() && displayName.isNotBlank()) {
            val inferred = inferFromFilename(displayName)
            if (!inferred.first.isNullOrBlank()) {
                artist = inferred.first
            }
            if (title.isNullOrBlank() && !inferred.second.isNullOrBlank()) {
                title = inferred.second
            }
        }

        if (bitrateKbps <= 0 && durationMs > 0L && fileSizeBytes > 0L) {
            bitrateKbps = ((fileSizeBytes * 8L) / durationMs).toInt().coerceAtLeast(64)
        }

        val isLossless = formatLabel in setOf("FLAC", "WAV", "ALAC", "AIFF", "DSD")
        val isHiRes = isLossless && (sampleRate > 48000 || bitDepth >= 24)

        return AudioTechnicalSpecs(
            title = title,
            artist = artist,
            album = album,
            genre = genre,
            durationMs = durationMs,
            formatLabel = formatLabel,
            sampleRateHz = sampleRate,
            bitDepth = bitDepth,
            bitrateKbps = bitrateKbps,
            channels = channels,
            isLossless = isLossless,
            isHiRes = isHiRes
        )
    }

    fun inferFromFilename(displayName: String): Pair<String?, String?> {
        val base = displayName.substringBeforeLast('.').trim()
        if (base.isBlank()) return null to null
        // Strip leading track numbers like "01. ", "01 - ", "1) "
        val withoutTrackNum = base.replace(Regex("""^\d{1,3}\s*[.\-_)]\s*"""), "").trim()
        val separators = listOf(" - ", " – ", " — ")
        for (sep in separators) {
            val idx = withoutTrackNum.indexOf(sep)
            if (idx > 0 && idx + sep.length < withoutTrackNum.length) {
                val left = withoutTrackNum.substring(0, idx).trim()
                val right = withoutTrackNum.substring(idx + sep.length).trim()
                if (left.isNotBlank() && right.isNotBlank()) {
                    return left to right
                }
            }
        }
        return null to null
    }

    private fun String.cleanTag(): String? {
        val t = trim()
        return if (t.isBlank() || t.equals("<unknown>", ignoreCase = true) || t.equals("unknown", ignoreCase = true)) {
            null
        } else t
    }

    private fun inferFormatLabel(ext: String, mimeType: String): String {
        return when {
            ext == "flac" || mimeType.contains("flac", ignoreCase = true) -> "FLAC"
            ext == "wav" || mimeType.contains("wav", ignoreCase = true) -> "WAV"
            ext == "aiff" || ext == "aif" || mimeType.contains("aiff", ignoreCase = true) -> "AIFF"
            ext == "alac" || mimeType.contains("alac", ignoreCase = true) -> "ALAC"
            ext == "opus" || mimeType.contains("opus", ignoreCase = true) -> "OPUS"
            ext == "ogg" || ext == "oga" || mimeType.contains("ogg", ignoreCase = true) || mimeType.contains("vorbis", ignoreCase = true) -> "OGG"
            ext == "m4a" || ext == "aac" || mimeType.contains("mp4a", ignoreCase = true) || mimeType.contains("aac", ignoreCase = true) -> "AAC"
            ext == "mp3" || mimeType.contains("mpeg", ignoreCase = true) -> "MP3"
            ext == "dsf" || ext == "dff" -> "DSD"
            else -> ext.uppercase().ifBlank { "AUDIO" }
        }
    }

    private data class ContainerParsedInfo(
        val sampleRateHz: Int = 0,
        val channels: Int = 0,
        val bitDepth: Int = 0,
        val title: String? = null,
        val artist: String? = null,
        val album: String? = null,
        val genre: String? = null
    )

    private fun readExact(stream: InputStream, size: Int): ByteArray? {
        val buf = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val r = stream.read(buf, offset, size - offset)
            if (r <= 0) break
            offset += r
        }
        return if (offset == size) buf else null
    }

    private fun skipExact(stream: InputStream, bytes: Long) {
        var remaining = bytes
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val b = stream.read()
                if (b < 0) break
                remaining -= 1L
            }
        }
    }

    private fun parseFlacMetadata(stream: InputStream): ContainerParsedInfo? {
        val magic = readExact(stream, 4) ?: return null
        if (magic[0] != 'f'.code.toByte() || magic[1] != 'L'.code.toByte() ||
            magic[2] != 'a'.code.toByte() || magic[3] != 'C'.code.toByte()
        ) return null

        var sampleRate = 0
        var channels = 0
        var bitDepth = 0
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var genre: String? = null

        var isLast = false
        var blocksVisited = 0
        while (!isLast && blocksVisited < 16) {
            blocksVisited++
            val header = readExact(stream, 4) ?: break
            val b0 = header[0].toInt() and 0xFF
            isLast = (b0 and 0x80) != 0
            val blockType = b0 and 0x7F
            val length = ((header[1].toInt() and 0xFF) shl 16) or
                ((header[2].toInt() and 0xFF) shl 8) or
                (header[3].toInt() and 0xFF)

            if (length <= 0 || length > 2_000_000) {
                if (length > 0) skipExact(stream, length.toLong())
                continue
            }

            when (blockType) {
                0 -> { // STREAMINFO
                    val data = readExact(stream, length) ?: break
                    if (data.size >= 14) {
                        val b10 = data[10].toInt() and 0xFF
                        val b11 = data[11].toInt() and 0xFF
                        val b12 = data[12].toInt() and 0xFF
                        val b13 = data[13].toInt() and 0xFF
                        sampleRate = (b10 shl 12) or (b11 shl 4) or (b12 ushr 4)
                        channels = ((b12 ushr 1) and 0x07) + 1
                        bitDepth = (((b12 and 0x01) shl 4) or (b13 ushr 4)) + 1
                    }
                }
                4 -> { // VORBIS_COMMENT
                    val data = readExact(stream, length) ?: break
                    val tags = parseVorbisCommentBlock(data)
                    title = tags["TITLE"] ?: title
                    artist = tags["ARTIST"] ?: tags["ALBUMARTIST"] ?: tags["PERFORMER"] ?: artist
                    album = tags["ALBUM"] ?: album
                    genre = tags["GENRE"] ?: genre
                    if (artist != null && title != null && album != null && genre != null) break
                }
                else -> {
                    skipExact(stream, length.toLong())
                }
            }
        }

        return ContainerParsedInfo(sampleRate, channels, bitDepth, title, artist, album, genre)
    }

    private fun parseVorbisCommentBlock(data: ByteArray): Map<String, String> {
        val result = mutableMapOf<String, String>()
        if (data.size < 8) return result
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val vendorLen = buf.int
        if (vendorLen < 0 || vendorLen > data.size - 8) return result
        buf.position(buf.position() + vendorLen)
        if (buf.remaining() < 4) return result
        val count = buf.int.coerceIn(0, 256)
        for (i in 0 until count) {
            if (buf.remaining() < 4) break
            val commentLen = buf.int
            if (commentLen <= 0 || commentLen > buf.remaining()) break
            val bytes = ByteArray(commentLen)
            buf.get(bytes)
            val entry = String(bytes, Charsets.UTF_8)
            val eq = entry.indexOf('=')
            if (eq > 0) {
                val key = entry.substring(0, eq).trim().uppercase()
                val value = entry.substring(eq + 1).trim()
                if (value.isNotBlank() && !result.containsKey(key)) {
                    result[key] = value
                }
            }
        }
        return result
    }

    private fun parseWavHeaderAndInfo(stream: InputStream): ContainerParsedInfo? {
        val header = ByteArray(4096)
        val read = stream.read(header)
        if (read < 36) return null
        if (header[0] != 'R'.code.toByte() || header[1] != 'I'.code.toByte() ||
            header[2] != 'F'.code.toByte() || header[3] != 'F'.code.toByte()
        ) return null

        var sampleRate = 0
        var channels = 0
        var bitDepth = 0
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var genre: String? = null

        var offset = 12
        while (offset + 8 <= read) {
            val id = String(header, offset, 4, Charsets.US_ASCII)
            val chunkSize = ByteBuffer.wrap(header, offset + 4, 4)
                .order(ByteOrder.LITTLE_ENDIAN).int
            if (id == "fmt " && offset + 24 <= read) {
                channels = ByteBuffer.wrap(header, offset + 10, 2)
                    .order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
                sampleRate = ByteBuffer.wrap(header, offset + 12, 4)
                    .order(ByteOrder.LITTLE_ENDIAN).int
                bitDepth = ByteBuffer.wrap(header, offset + 22, 2)
                    .order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
            } else if (id == "LIST" && offset + 12 <= read) {
                val listType = String(header, offset + 8, 4, Charsets.US_ASCII)
                if (listType == "INFO") {
                    val listEnd = (offset + 8 + chunkSize).coerceAtMost(read)
                    var sub = offset + 12
                    while (sub + 8 <= listEnd) {
                        val subId = String(header, sub, 4, Charsets.US_ASCII)
                        val subSize = ByteBuffer.wrap(header, sub + 4, 4)
                            .order(ByteOrder.LITTLE_ENDIAN).int
                        if (subSize > 0 && sub + 8 + subSize <= listEnd) {
                            val text = String(header, sub + 8, subSize, Charsets.UTF_8)
                                .trim('\u0000', ' ')
                                .takeIf { it.isNotBlank() }
                            when (subId) {
                                "INAM" -> title = text ?: title
                                "IART" -> artist = text ?: artist
                                "IPRD" -> album = text ?: album
                                "IGNR" -> genre = text ?: genre
                            }
                        }
                        if (subSize <= 0) break
                        sub += 8 + subSize + (subSize and 1)
                    }
                }
            }
            if (chunkSize <= 0) break
            offset += 8 + chunkSize + (chunkSize and 1)
        }
        return if (sampleRate > 0 || artist != null || title != null) {
            ContainerParsedInfo(sampleRate, channels.coerceAtLeast(1), bitDepth, title, artist, album, genre)
        } else null
    }
}
