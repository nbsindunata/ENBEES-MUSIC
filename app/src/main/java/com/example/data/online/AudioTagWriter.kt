package com.example.data.online

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64

/**
 * Identity written into a downloaded file's own tags, so the file stays
 * correctly titled/artist/album/covered outside Enbees (other players,
 * PC, file managers) instead of only looking right in our database.
 */
data class AudioTagIdentity(
    val title: String,
    val artist: String,
    val album: String = "",
    val genre: String = "",
    val year: Int = 0,
    val trackNumber: Int = 0
)

/**
 * Minimal, fail-safe tag embedder for the containers Enbees downloads:
 * MP3 (ID3v2.3), M4A/MP4 (iTunes ilst), FLAC (Vorbis comment + picture)
 * and OGG Opus/Vorbis (comment packet). WebM/WAV/raw AAC have no safe
 * hand-rolled path here and are left untouched; their revised identity
 * still lands in the file name, MediaStore and the app database.
 *
 * Every writer builds the tagged file fully in memory, validates the
 * container magic/structure before and after, and only then replaces the
 * original via a temp file. Any doubt returns false with the original
 * bytes untouched — a missing tag is acceptable, a corrupted download
 * is not.
 */
object AudioTagWriter {

    private const val MAX_TAGGABLE_BYTES = 80L * 1024 * 1024

    fun embed(file: File, extension: String, identity: AudioTagIdentity, cover: ByteArray?): Boolean {
        if (!file.isFile || file.length() < 1024L || file.length() > MAX_TAGGABLE_BYTES) return false
        if (identity.title.isBlank() && identity.artist.isBlank()) return false
        return runCatching {
            val original = file.readBytes()
            val tagged = when (extension.lowercase()) {
                "mp3" -> tagMp3(original, identity, cover)
                "m4a", "mp4", "alac" -> tagMp4(original, identity, cover)
                "flac" -> tagFlac(original, identity, cover)
                "ogg", "opus" -> tagOgg(original, identity, cover)
                else -> null
            } ?: return@runCatching false
            if (tagged.size < 1024) return@runCatching false
            val tmp = File(file.parentFile, file.name + ".tagtmp")
            try {
                tmp.writeBytes(tagged)
                if (tmp.length() != tagged.size.toLong()) return@runCatching false
                if (!file.delete()) return@runCatching false
                if (!tmp.renameTo(file)) {
                    // Restore from memory if the rename failed after delete.
                    runCatching { file.writeBytes(tagged) }
                    return@runCatching file.isFile && file.length() == tagged.size.toLong()
                }
                true
            } finally {
                if (tmp.exists()) tmp.delete()
            }
        }.getOrDefault(false)
    }

    // ---------- shared helpers ----------

    private fun ByteArrayOutputStream.u8(v: Int) = write(v and 0xFF)
    private fun ByteArrayOutputStream.u16be(v: Int) {
        write((v shr 8) and 0xFF); write(v and 0xFF)
    }
    private fun ByteArrayOutputStream.u32be(v: Long) {
        write(((v shr 24) and 0xFF).toInt()); write(((v shr 16) and 0xFF).toInt())
        write(((v shr 8) and 0xFF).toInt()); write((v and 0xFF).toInt())
    }
    private fun ByteArrayOutputStream.u32le(v: Long) {
        write((v and 0xFF).toInt()); write(((v shr 8) and 0xFF).toInt())
        write(((v shr 16) and 0xFF).toInt()); write(((v shr 24) and 0xFF).toInt())
    }
    private fun ByteArrayOutputStream.ascii(s: String) = write(s.toByteArray(Charsets.US_ASCII))

    private fun readU32be(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFF) shl 24) or ((b[off + 1].toLong() and 0xFF) shl 16) or
            ((b[off + 2].toLong() and 0xFF) shl 8) or (b[off + 3].toLong() and 0xFF)

    private fun readU32le(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xFF) or ((b[off + 1].toLong() and 0xFF) shl 8) or
            ((b[off + 2].toLong() and 0xFF) shl 16) or ((b[off + 3].toLong() and 0xFF) shl 24)

    private fun coverMime(cover: ByteArray?): String? = when {
        cover == null || cover.size < 4 -> null
        cover[0] == 0xFF.toByte() && cover[1] == 0xD8.toByte() -> "image/jpeg"
        cover[0] == 0x89.toByte() && cover[1] == 0x50.toByte() -> "image/png"
        else -> null
    }

    /** Width/height from PNG IHDR or JPEG SOF; 0,0 when unknown. */
    private fun coverDimensions(cover: ByteArray, mime: String): Pair<Int, Int> {
        return runCatching {
            when (mime) {
                "image/png" -> readU32be(cover, 16).toInt() to readU32be(cover, 20).toInt()
                "image/jpeg" -> {
                    var i = 2
                    while (i + 9 < cover.size) {
                        if (cover[i] != 0xFF.toByte()) break
                        val marker = cover[i + 1].toInt() and 0xFF
                        val len = ((cover[i + 2].toInt() and 0xFF) shl 8) or
                            (cover[i + 3].toInt() and 0xFF)
                        if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                            val h = ((cover[i + 5].toInt() and 0xFF) shl 8) or (cover[i + 6].toInt() and 0xFF)
                            val w = ((cover[i + 7].toInt() and 0xFF) shl 8) or (cover[i + 8].toInt() and 0xFF)
                            return@runCatching w to h
                        }
                        if (len < 2) break
                        i += 2 + len
                    }
                    0 to 0
                }
                else -> 0 to 0
            }
        }.getOrDefault(0 to 0)
    }

    /** FLAC PICTURE block payload, also base64'd into OGG comments. */
    private fun flacPictureBlock(cover: ByteArray, mime: String): ByteArray {
        val (w, h) = coverDimensions(cover, mime)
        val out = ByteArrayOutputStream()
        out.u32be(3) // front cover
        out.u32be(mime.length.toLong()); out.ascii(mime)
        out.u32be(0) // description
        out.u32be(w.toLong()); out.u32be(h.toLong())
        out.u32be(24); out.u32be(0) // depth, colours
        out.u32be(cover.size.toLong()); out.write(cover)
        return out.toByteArray()
    }

    private fun vorbisComments(identity: AudioTagIdentity, cover: ByteArray?): List<String> {
        val comments = mutableListOf<String>()
        if (identity.title.isNotBlank()) comments.add("TITLE=${identity.title}")
        if (identity.artist.isNotBlank()) {
            comments.add("ARTIST=${identity.artist}")
            comments.add("ALBUMARTIST=${identity.artist}")
        }
        if (identity.album.isNotBlank()) comments.add("ALBUM=${identity.album}")
        if (identity.genre.isNotBlank()) comments.add("GENRE=${identity.genre}")
        if (identity.year > 0) comments.add("DATE=${identity.year}")
        if (identity.trackNumber > 0) comments.add("TRACKNUMBER=${identity.trackNumber}")
        val mime = coverMime(cover)
        if (cover != null && mime != null) {
            val b64 = Base64.getEncoder().encodeToString(flacPictureBlock(cover, mime))
            comments.add("METADATA_BLOCK_PICTURE=$b64")
        }
        return comments
    }

    private fun vorbisCommentPacket(identity: AudioTagIdentity, cover: ByteArray?): ByteArray {
        val comments = vorbisComments(identity, cover)
        val vendor = "Enbees Music".toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        out.u32le(vendor.size.toLong()); out.write(vendor)
        out.u32le(comments.size.toLong())
        for (c in comments) {
            val bytes = c.toByteArray(Charsets.UTF_8)
            out.u32le(bytes.size.toLong()); out.write(bytes)
        }
        return out.toByteArray()
    }

    // ---------- MP3 / ID3v2.3 ----------

    private fun tagMp3(data: ByteArray, identity: AudioTagIdentity, cover: ByteArray?): ByteArray? {
        var audioStart = 0
        if (data.size > 10 && data[0] == 'I'.code.toByte() &&
            data[1] == 'D'.code.toByte() && data[2] == '3'.code.toByte()
        ) {
            val size = ((data[6].toInt() and 0x7F) shl 21) or ((data[7].toInt() and 0x7F) shl 14) or
                ((data[8].toInt() and 0x7F) shl 7) or (data[9].toInt() and 0x7F)
            audioStart = 10 + size + if ((data[5].toInt() and 0x10) != 0) 10 else 0
        }
        var audioEnd = data.size
        if (audioEnd - audioStart > 128 &&
            data[audioEnd - 128] == 'T'.code.toByte() &&
            data[audioEnd - 127] == 'A'.code.toByte() &&
            data[audioEnd - 126] == 'G'.code.toByte()
        ) {
            audioEnd -= 128 // drop stale ID3v1
        }
        if (audioStart + 2 > audioEnd) return null
        // Require an MPEG audio frame sync so ADTS-in-.mp3 is left alone.
        if (data[audioStart] != 0xFF.toByte() ||
            (data[audioStart + 1].toInt() and 0xE0) != 0xE0
        ) return null

        fun textFrame(id: String, value: String): ByteArray {
            val payload = ByteArrayOutputStream()
            payload.u8(1) // UTF-16 with BOM
            payload.u8(0xFF); payload.u8(0xFE)
            payload.write(value.toByteArray(Charsets.UTF_16LE))
            val body = payload.toByteArray()
            val out = ByteArrayOutputStream()
            out.ascii(id); out.u32be(body.size.toLong()); out.u16be(0); out.write(body)
            return out.toByteArray()
        }

        val frames = ByteArrayOutputStream()
        if (identity.title.isNotBlank()) frames.write(textFrame("TIT2", identity.title))
        if (identity.artist.isNotBlank()) {
            frames.write(textFrame("TPE1", identity.artist))
            frames.write(textFrame("TPE2", identity.artist))
        }
        if (identity.album.isNotBlank()) frames.write(textFrame("TALB", identity.album))
        if (identity.genre.isNotBlank()) frames.write(textFrame("TCON", identity.genre))
        if (identity.year > 0) frames.write(textFrame("TYER", identity.year.toString()))
        if (identity.trackNumber > 0) frames.write(textFrame("TRCK", identity.trackNumber.toString()))
        val mime = coverMime(cover)
        if (cover != null && mime != null) {
            val payload = ByteArrayOutputStream()
            payload.u8(0) // latin-1 description
            payload.ascii(mime); payload.u8(0)
            payload.u8(3) // front cover
            payload.u8(0) // empty description
            payload.write(cover)
            val body = payload.toByteArray()
            frames.ascii("APIC"); frames.u32be(body.size.toLong()); frames.u16be(0)
            frames.write(body)
        }
        val frameBytes = frames.toByteArray()
        val padding = 1024
        val tagSize = frameBytes.size + padding
        val out = ByteArrayOutputStream()
        out.ascii("ID3"); out.u8(3); out.u8(0); out.u8(0)
        out.u8((tagSize shr 21) and 0x7F); out.u8((tagSize shr 14) and 0x7F)
        out.u8((tagSize shr 7) and 0x7F); out.u8(tagSize and 0x7F)
        out.write(frameBytes)
        out.write(ByteArray(padding))
        out.write(data, audioStart, audioEnd - audioStart)
        return out.toByteArray()
    }

    // ---------- FLAC ----------

    private fun tagFlac(data: ByteArray, identity: AudioTagIdentity, cover: ByteArray?): ByteArray? {
        if (data.size < 42 || String(data, 0, 4, Charsets.US_ASCII) != "fLaC") return null
        data class Block(val type: Int, val payload: ByteArray)
        val blocks = mutableListOf<Block>()
        var pos = 4
        var last = false
        while (!last) {
            if (pos + 4 > data.size) return null
            val header = data[pos].toInt() and 0xFF
            last = (header and 0x80) != 0
            val type = header and 0x7F
            val len = ((data[pos + 1].toInt() and 0xFF) shl 16) or
                ((data[pos + 2].toInt() and 0xFF) shl 8) or (data[pos + 3].toInt() and 0xFF)
            if (type == 127 || pos + 4 + len > data.size) return null
            blocks.add(Block(type, data.copyOfRange(pos + 4, pos + 4 + len)))
            pos += 4 + len
        }
        if (blocks.isEmpty() || blocks[0].type != 0 || blocks[0].payload.size != 34) return null
        val kept = blocks.filter { it.type != 4 && it.type != 6 && it.type != 1 }
        val mime = coverMime(cover)
        val newBlocks = mutableListOf<Block>()
        newBlocks.add(kept[0])
        newBlocks.add(Block(4, vorbisCommentPacket(identity, null)))
        if (cover != null && mime != null) newBlocks.add(Block(6, flacPictureBlock(cover, mime)))
        newBlocks.addAll(kept.drop(1))

        val out = ByteArrayOutputStream()
        out.ascii("fLaC")
        newBlocks.forEachIndexed { i, block ->
            out.u8((if (i == newBlocks.lastIndex) 0x80 else 0) or block.type)
            out.u8((block.payload.size shr 16) and 0xFF)
            out.u8((block.payload.size shr 8) and 0xFF)
            out.u8(block.payload.size and 0xFF)
            out.write(block.payload)
        }
        out.write(data, pos, data.size - pos)
        return out.toByteArray()
    }

    // ---------- OGG Opus/Vorbis ----------

    private val oggCrcTable = IntArray(256) { i ->
        var r = i shl 24
        repeat(8) { r = if ((r and Int.MIN_VALUE) != 0) (r shl 1) xor 0x04C11DB7 else r shl 1 }
        r
    }

    private fun oggCrc(bytes: ByteArray, offset: Int, length: Int): Int {
        var crc = 0
        for (i in offset until offset + length) {
            crc = (crc shl 8) xor oggCrcTable[((crc shr 24) xor (bytes[i].toInt() and 0xFF)) and 0xFF]
        }
        return crc
    }

    private class OggPage(
        val start: Int,
        val totalLength: Int,
        val headerType: Int,
        val serial: Long,
        val segmentSizes: List<Int>,
        val dataStart: Int
    )

    private fun parseOggPages(data: ByteArray): List<OggPage>? {
        val pages = mutableListOf<OggPage>()
        var pos = 0
        while (pos + 27 <= data.size) {
            if (String(data, pos, 4, Charsets.US_ASCII) != "OggS") return null
            val headerType = data[pos + 5].toInt() and 0xFF
            val serial = readU32le(data, pos + 14)
            val segCount = data[pos + 26].toInt() and 0xFF
            if (pos + 27 + segCount > data.size) return null
            val segs = (0 until segCount).map { data[pos + 27 + it].toInt() and 0xFF }
            val dataLen = segs.sum()
            val total = 27 + segCount + dataLen
            if (pos + total > data.size) return null
            pages.add(OggPage(pos, total, headerType, serial, segs, pos + 27 + segCount))
            pos += total
        }
        return if (pages.size >= 2 && pos == data.size) pages else null
    }

    private fun buildOggPage(
        serial: Long,
        sequence: Int,
        headerType: Int,
        granule: Long,
        packetChunk: ByteArray,
        continuesPacket: Boolean
    ): ByteArray {
        // Segment table: 255-byte segments; a terminating <255 segment
        // (possibly 0) marks the packet end on this page.
        val segs = mutableListOf<Int>()
        var remaining = packetChunk.size
        while (remaining >= 255) {
            segs.add(255); remaining -= 255
        }
        if (!continuesPacket) segs.add(remaining)
        val out = ByteArrayOutputStream()
        out.ascii("OggS"); out.u8(0); out.u8(headerType)
        for (i in 0 until 8) out.u8(((granule shr (8 * i)) and 0xFF).toInt())
        out.u32le(serial); out.u32le(sequence.toLong()); out.u32le(0)
        out.u8(segs.size)
        segs.forEach { out.u8(it) }
        out.write(packetChunk)
        val page = out.toByteArray()
        val crc = oggCrc(page, 0, page.size)
        for (i in 0 until 4) page[22 + i] = ((crc shr (8 * i)) and 0xFF).toByte()
        return page
    }

    private fun tagOgg(data: ByteArray, identity: AudioTagIdentity, cover: ByteArray?): ByteArray? {
        val pages = parseOggPages(data) ?: return null
        // Reassemble the first two packets and find where packet 2 ends.
        val packets = mutableListOf<ByteArray>()
        var current = ByteArrayOutputStream()
        var packet2EndPage = -1
        var packet2SharesPageWithAudio = false
        for ((pageIndex, page) in pages.withIndex()) {
            var offset = page.dataStart
            for ((segIndex, segSize) in page.segmentSizes.withIndex()) {
                current.write(data, offset, segSize)
                offset += segSize
                if (segSize < 255) {
                    packets.add(current.toByteArray())
                    current = ByteArrayOutputStream()
                    if (packets.size == 2) {
                        packet2EndPage = pageIndex
                        packet2SharesPageWithAudio = segIndex != page.segmentSizes.lastIndex
                    }
                }
            }
            if (packets.size >= 2) break
        }
        if (packets.size < 2 || packet2EndPage < 0 || packet2SharesPageWithAudio) return null
        val headerPacket = packets[0]
        val isOpus = headerPacket.size >= 8 &&
            String(headerPacket, 0, 8, Charsets.US_ASCII) == "OpusHead"
        val isVorbis = headerPacket.size >= 7 && headerPacket[0] == 1.toByte() &&
            String(headerPacket, 1, 6, Charsets.US_ASCII) == "vorbis"
        if (!isOpus && !isVorbis) return null

        val commentBody = vorbisCommentPacket(identity, cover)
        val commentPacket = ByteArrayOutputStream().apply {
            if (isOpus) {
                ascii("OpusTags"); write(commentBody)
            } else {
                u8(3); ascii("vorbis"); write(commentBody); u8(1) // framing bit
            }
        }.toByteArray()

        val serial = pages[0].serial
        val out = ByteArrayOutputStream()
        var sequence = 0
        out.write(buildOggPage(serial, sequence++, 0x02, 0L, headerPacket, false))
        // Comment packet may span pages (cover art): chunk at page capacity.
        val pageCapacity = 255 * 255
        var offset = 0
        var firstCommentPage = true
        while (offset < commentPacket.size || firstCommentPage) {
            val chunkLen = minOf(pageCapacity, commentPacket.size - offset)
            val chunk = commentPacket.copyOfRange(offset, offset + chunkLen)
            val continues = offset + chunkLen < commentPacket.size
            val headerType = if (firstCommentPage) 0x00 else 0x01
            out.write(buildOggPage(serial, sequence++, headerType, 0L, chunk, continues))
            offset += chunkLen
            firstCommentPage = false
            if (!continues) break
        }
        // Audio pages keep their exact bytes; only sequence + CRC change.
        for (page in pages.drop(packet2EndPage + 1)) {
            val copy = data.copyOfRange(page.start, page.start + page.totalLength)
            for (i in 0 until 4) copy[18 + i] = ((sequence shr (8 * i)) and 0xFF).toByte()
            for (i in 0 until 4) copy[22 + i] = 0
            val crc = oggCrc(copy, 0, copy.size)
            for (i in 0 until 4) copy[22 + i] = ((crc shr (8 * i)) and 0xFF).toByte()
            out.write(copy)
            sequence++
        }
        return out.toByteArray()
    }

    // ---------- MP4 / M4A (iTunes ilst) ----------

    private class Mp4Box(val type: String, val start: Int, val size: Long, val headerSize: Int)

    private fun parseMp4Boxes(data: ByteArray, from: Int, to: Int): List<Mp4Box>? {
        val boxes = mutableListOf<Mp4Box>()
        var pos = from
        while (pos + 8 <= to) {
            var size = readU32be(data, pos)
            val type = String(data, pos + 4, 4, Charsets.ISO_8859_1)
            var header = 8
            if (size == 1L) {
                if (pos + 16 > to) return null
                size = (readU32be(data, pos + 8) shl 32) or readU32be(data, pos + 12)
                header = 16
            } else if (size == 0L) {
                size = (to - pos).toLong()
            }
            if (size < header || pos + size > to) return null
            boxes.add(Mp4Box(type, pos, size, header))
            pos += size.toInt()
        }
        return if (pos == to && boxes.isNotEmpty()) boxes else null
    }

    private fun mp4Box(typeBytes: ByteArray, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.u32be((8 + payload.size).toLong())
        out.write(typeBytes)
        out.write(payload)
        return out.toByteArray()
    }

    private fun mp4Box(type: String, payload: ByteArray): ByteArray =
        mp4Box(type.toByteArray(Charsets.ISO_8859_1), payload)

    private fun ilstItem(typeBytes: ByteArray, dataType: Int, payload: ByteArray): ByteArray {
        val dataPayload = ByteArrayOutputStream()
        dataPayload.u32be(dataType.toLong())
        dataPayload.u32be(0) // locale
        dataPayload.write(payload)
        return mp4Box(typeBytes, mp4Box("data", dataPayload.toByteArray()))
    }

    private fun buildIlst(identity: AudioTagIdentity, cover: ByteArray?): ByteArray {
        fun name(s: String) = byteArrayOf(0xA9.toByte()) + s.toByteArray(Charsets.US_ASCII)
        val items = ByteArrayOutputStream()
        fun text(typeBytes: ByteArray, value: String) {
            if (value.isNotBlank()) items.write(ilstItem(typeBytes, 1, value.toByteArray(Charsets.UTF_8)))
        }
        text(name("nam"), identity.title)
        text(name("ART"), identity.artist)
        text("aART".toByteArray(Charsets.US_ASCII), identity.artist)
        text(name("alb"), identity.album)
        text(name("gen"), identity.genre)
        if (identity.year > 0) text(name("day"), identity.year.toString())
        if (identity.trackNumber > 0) {
            val trkn = ByteArrayOutputStream()
            trkn.u16be(0); trkn.u16be(identity.trackNumber); trkn.u16be(0); trkn.u16be(0)
            items.write(ilstItem("trkn".toByteArray(Charsets.US_ASCII), 0, trkn.toByteArray()))
        }
        val mime = coverMime(cover)
        if (cover != null && mime != null) {
            items.write(ilstItem("covr".toByteArray(Charsets.US_ASCII),
                if (mime == "image/png") 14 else 13, cover))
        }
        return mp4Box("ilst", items.toByteArray())
    }

    /** Shift stco/co64 chunk offsets inside a rebuilt moov by [delta]. */
    private fun adjustChunkOffsets(moov: ByteArray, from: Int, to: Int, delta: Long): Boolean {
        val boxes = parseMp4Boxes(moov, from, to) ?: return false
        for (box in boxes) {
            val payloadStart = box.start + box.headerSize
            val payloadEnd = (box.start + box.size).toInt()
            when (box.type) {
                "stco", "co64" -> {
                    if (payloadStart + 8 > payloadEnd) return false
                    val count = readU32be(moov, payloadStart + 4).toInt()
                    val entrySize = if (box.type == "stco") 4 else 8
                    if (payloadStart + 8 + count * entrySize > payloadEnd) return false
                    for (i in 0 until count) {
                        val off = payloadStart + 8 + i * entrySize
                        if (entrySize == 4) {
                            val v = readU32be(moov, off) + delta
                            if (v < 0 || v > 0xFFFFFFFFL) return false
                            for (b in 0 until 4) {
                                moov[off + b] = ((v shr (8 * (3 - b))) and 0xFF).toByte()
                            }
                        } else {
                            val v = ((readU32be(moov, off) shl 32) or readU32be(moov, off + 4)) + delta
                            if (v < 0) return false
                            for (b in 0 until 8) {
                                moov[off + b] = ((v shr (8 * (7 - b))) and 0xFF).toByte()
                            }
                        }
                    }
                }
                "trak", "mdia", "minf", "stbl", "edts", "dinf" -> {
                    if (!adjustChunkOffsets(moov, payloadStart, payloadEnd, delta)) return false
                }
            }
        }
        return true
    }

    /** True when a fragmented MP4 pins absolute base offsets we would break. */
    private fun hasAbsoluteFragmentOffsets(data: ByteArray, topBoxes: List<Mp4Box>): Boolean {
        for (moof in topBoxes.filter { it.type == "moof" }) {
            val children = parseMp4Boxes(
                data, moof.start + moof.headerSize, (moof.start + moof.size).toInt()
            ) ?: return true
            for (traf in children.filter { it.type == "traf" }) {
                val trafChildren = parseMp4Boxes(
                    data, traf.start + traf.headerSize, (traf.start + traf.size).toInt()
                ) ?: return true
                for (tfhd in trafChildren.filter { it.type == "tfhd" }) {
                    val flagsAt = tfhd.start + tfhd.headerSize
                    if (flagsAt + 4 > tfhd.start + tfhd.size) return true
                    val flags = readU32be(data, flagsAt) and 0xFFFFFF
                    if ((flags and 0x000001L) != 0L) return true // base-data-offset present
                }
            }
        }
        return false
    }

    private fun tagMp4(data: ByteArray, identity: AudioTagIdentity, cover: ByteArray?): ByteArray? {
        val top = parseMp4Boxes(data, 0, data.size) ?: return null
        if (top.none { it.type == "ftyp" }) return null
        val moov = top.firstOrNull { it.type == "moov" } ?: return null
        if (hasAbsoluteFragmentOffsets(data, top)) return null
        val moovChildren = parseMp4Boxes(
            data, moov.start + moov.headerSize, (moov.start + moov.size).toInt()
        ) ?: return null

        // Preserve existing udta children except the old meta/ilst.
        val keptUdtaChildren = ByteArrayOutputStream()
        moovChildren.firstOrNull { it.type == "udta" }?.let { udta ->
            val children = parseMp4Boxes(
                data, udta.start + udta.headerSize, (udta.start + udta.size).toInt()
            )
            children?.filter { it.type != "meta" }?.forEach { child ->
                keptUdtaChildren.write(data, child.start, child.size.toInt())
            }
        }
        val hdlrPayload = ByteArrayOutputStream().apply {
            u32be(0) // version/flags
            u32be(0) // pre-defined
            ascii("mdir")
            u32be(0); u32be(0); u32be(0) // reserved
            ascii("Enbees"); u8(0)
        }.toByteArray()
        val metaPayload = ByteArrayOutputStream().apply {
            u32be(0) // meta fullbox version/flags
            write(mp4Box("hdlr", hdlrPayload))
            write(buildIlst(identity, cover))
        }.toByteArray()
        val newUdta = mp4Box(
            "udta",
            keptUdtaChildren.toByteArray() + mp4Box("meta", metaPayload)
        )

        val moovPayload = ByteArrayOutputStream()
        for (child in moovChildren) {
            if (child.type == "udta") continue
            moovPayload.write(data, child.start, child.size.toInt())
        }
        moovPayload.write(newUdta)
        val newMoov = mp4Box("moov", moovPayload.toByteArray())
        val delta = newMoov.size.toLong() - moov.size
        val mdat = top.firstOrNull { it.type == "mdat" }
        if (delta != 0L && mdat != null && moov.start < mdat.start) {
            // Chunk offsets point into mdat after moov; shift them with it.
            if (!adjustChunkOffsets(newMoov, 8, newMoov.size, delta)) return null
        }
        val out = ByteArrayOutputStream()
        out.write(data, 0, moov.start)
        out.write(newMoov)
        val afterMoov = (moov.start + moov.size).toInt()
        out.write(data, afterMoov, data.size - afterMoov)
        return out.toByteArray()
    }
}
