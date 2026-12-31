package com.example.data.scanner

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.LruCache
import android.util.Size
import com.example.data.local.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject

data class PendingArtworkEmbed(
    val trackTitle: String,
    val trackUri: String,
    val taggedFilePath: String
)

object AlbumArtResolver {

    // Artwork found and tagged, but Android needs the user's
    // consent to write the song file. The UI explains and asks;
    // declining keeps the artwork saved inside Enbees only.
    val pendingArtworkEmbed =
        kotlinx.coroutines.flow.MutableStateFlow<PendingArtworkEmbed?>(null)

    fun resolvePendingArtworkEmbed(context: Context, granted: Boolean) {
        val pending = pendingArtworkEmbed.value ?: return
        pendingArtworkEmbed.value = null
        val tmp = File(pending.taggedFilePath)
        if (granted && tmp.isFile) {
            runCatching {
                context.applicationContext.contentResolver
                    .openOutputStream(Uri.parse(pending.trackUri), "wt")
                    ?.use { output ->
                        tmp.inputStream().use { input -> input.copyTo(output) }
                    }
            }
        }
        tmp.delete()
    }

    private val memoryCache = object : LruCache<String, ByteArray>(10 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray): Int = value.size
    }

    private val knownNoArt = ConcurrentHashMap.newKeySet<String>()
    // At most 3 catalog lookups at once so a long list scroll does not burst.
    private val catalogSemaphore = kotlinx.coroutines.sync.Semaphore(3)
    private val inFlightLocks = ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()

    fun peekMemory(uriString: String?): ByteArray? {
        if (uriString.isNullOrBlank()) return null
        return memoryCache.get(uriString)
    }

    fun clearNoArtCache() {
        knownNoArt.clear()
    }

    fun clearKnownNoArt(uriString: String?) {
        if (!uriString.isNullOrBlank()) {
            knownNoArt.remove(uriString)
        }
    }

    fun saveDownloadedArtwork(
        context: Context,
        uriString: String,
        title: String,
        artist: String,
        bytes: ByteArray
    ) {
        if (bytes.isEmpty() || uriString.isBlank()) return
        val cachedBytes = compactIfOversized(bytes)
        memoryCache.put(uriString, cachedBytes)
        knownNoArt.remove(uriString)
        runCatching {
            val dir = File(context.applicationContext.filesDir, "downloaded_art").apply { mkdirs() }
            File(dir, "uri_${uriString.hashCode().toUInt().toString(16)}.img").writeBytes(cachedBytes)

            val normTitle = normalizeArtKeyPart(title)
            val normArtist = normalizeArtKeyPart(artist)
            if (normTitle.isNotBlank() && normArtist.isNotBlank()) {
                val metaKey = "$normArtist|$normTitle"
                File(dir, "meta_${metaKey.hashCode().toUInt().toString(16)}.img").writeBytes(cachedBytes)
            }
            if (normTitle.isNotBlank()) {
                File(dir, "title_${normTitle.hashCode().toUInt().toString(16)}.img").writeBytes(cachedBytes)
            }
        }
    }

    suspend fun getArtworkBytes(context: Context, track: TrackEntity): ByteArray? {
        val key = track.uriString
        if (key.startsWith("http", ignoreCase = true)) return null
        memoryCache.get(key)?.let { return it }
        if (knownNoArt.contains(key)) return null

        return withContext(Dispatchers.IO) {
            memoryCache.get(key)?.let { return@withContext it }
            if (knownNoArt.contains(key)) return@withContext null

            val lock = inFlightLocks.computeIfAbsent(key) { kotlinx.coroutines.sync.Mutex() }
            lock.lock()
            try {
                memoryCache.get(key)?.let { return@withContext it }
                if (knownNoArt.contains(key)) return@withContext null

                val cacheFile = getCacheFile(context, key)
                if (cacheFile.exists() && cacheFile.length() > 0L) {
                    val cached = runCatching { cacheFile.readBytes() }.getOrNull()
                    if (cached != null && cached.isNotEmpty()) {
                        val compact = compactIfOversized(cached)
                        if (compact.size <= MAX_MEMORY_ART_BYTES) {
                            memoryCache.put(key, compact)
                        }
                        return@withContext compact
                    }
                }

                findPersistentDownloadedArtworkByUri(context, key)?.let { persisted ->
                    val compact = compactIfOversized(persisted)
                    if (compact.size <= MAX_MEMORY_ART_BYTES) {
                        memoryCache.put(key, compact)
                    }
                    return@withContext compact
                }

                val extracted = extractArtworkBytes(context, track)
                if (extracted != null && extracted.isNotEmpty()) {
                    val compact = compactIfOversized(extracted)
                    if (compact.size <= MAX_MEMORY_ART_BYTES) {
                        memoryCache.put(key, compact)
                    }
                    runCatching {
                        cacheFile.parentFile?.mkdirs()
                        cacheFile.writeBytes(compact)
                    }
                    return@withContext compact
                }

                findPersistentDownloadedArtworkByMeta(context, track)?.let { persisted ->
                    val compact = compactIfOversized(persisted)
                    if (compact.size <= MAX_MEMORY_ART_BYTES) {
                        memoryCache.put(key, compact)
                    }
                    return@withContext compact
                }

                // No embedded/persisted cover: look the song up in the
                // official catalog (strict title+artist match) and attach
                // its artwork, so local files without a cover still look
                // like the original release. A miss is remembered for a
                // week instead of retrying on every scroll.
                if (!catalogMissIsFresh(context, track)) {
                    val fetched = catalogSemaphore.withPermitCompat {
                        fetchCatalogArtwork(track)
                    }
                    if (fetched != null && fetched.isNotEmpty()) {
                        val compact = compactIfOversized(fetched)
                        if (compact.size <= MAX_MEMORY_ART_BYTES) {
                            memoryCache.put(key, compact)
                        }
                        saveDownloadedArtwork(context, key, track.title, track.artist, compact)
                        // Also embed into the song file itself so
                        // the cover travels with it and never needs
                        // searching again (user, 2026-12-31). Best
                        // effort: MediaStore may refuse writes to
                        // files we do not own; the persistent copy
                        // above still covers reopening in Enbees.
                        embedArtworkIntoTrackFile(context, track, compact)
                        return@withContext compact
                    }
                    rememberCatalogMiss(context, track)
                }

                knownNoArt.add(key)
                null
            } finally {
                lock.unlock()
                if (!lock.isLocked) {
                    inFlightLocks.remove(key, lock)
                }
            }
        }
    }

    private fun embedArtworkIntoTrackFile(
        context: Context,
        track: TrackEntity,
        cover: ByteArray
    ) {
        runCatching {
            val extension = track.filePath.substringAfterLast('.', "")
                .ifBlank { track.formatLabel.lowercase() }
            if (extension !in setOf("mp3", "m4a", "mp4", "alac", "flac", "ogg", "opus")) {
                return
            }
            val identity = com.example.data.online.AudioTagIdentity(
                title = track.title,
                artist = track.artist,
                album = track.album
            )
            val direct = File(track.filePath)
            if (direct.isFile && direct.canWrite()) {
                com.example.data.online.AudioTagWriter.embed(
                    direct, extension, identity, cover
                )
                return
            }
            // MediaStore path: copy out, tag, write back. Throws
            // when Android requires user consent for this file;
            // caught and left to the persistent artwork copy.
            val uri = Uri.parse(track.uriString)
            val resolver = context.applicationContext.contentResolver
            val tmp = File(context.applicationContext.cacheDir, "art_embed_tmp.$extension")
            resolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            } ?: return
            if (!com.example.data.online.AudioTagWriter.embed(
                    tmp, extension, identity, cover
                )
            ) {
                tmp.delete()
                return
            }
            val written = runCatching {
                resolver.openOutputStream(uri, "wt")?.use { output ->
                    tmp.inputStream().use { input -> input.copyTo(output) }
                } != null
            }.getOrDefault(false)
            if (written) {
                tmp.delete()
            } else if (pendingArtworkEmbed.value == null) {
                // Ask the user, with an explanation, instead of
                // silently giving up on embedding.
                pendingArtworkEmbed.value = PendingArtworkEmbed(
                    trackTitle = track.title,
                    trackUri = track.uriString,
                    taggedFilePath = tmp.absolutePath
                )
            } else {
                tmp.delete()
            }
        }
    }

    private fun compactIfOversized(bytes: ByteArray): ByteArray {
        if (bytes.size <= OVERSIZED_ART_THRESHOLD_BYTES) return bytes
        return runCatching {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
            if (maxSide <= 0) return bytes
            var sample = 1
            while ((maxSide / sample) > COMPACT_MAX_DIM_PX) {
                sample *= 2
            }
            val decoded = android.graphics.BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                android.graphics.BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
            ) ?: return bytes
            val out = ByteArrayOutputStream()
            decoded.compress(Bitmap.CompressFormat.JPEG, 86, out)
            decoded.recycle()
            val compressed = out.toByteArray()
            if (compressed.isNotEmpty() && compressed.size < bytes.size) compressed else bytes
        }.getOrDefault(bytes)
    }

    private const val OVERSIZED_ART_THRESHOLD_BYTES = 750_000
    private const val MAX_MEMORY_ART_BYTES = 1_500_000
    private const val COMPACT_MAX_DIM_PX = 768

    private fun getCacheFile(context: Context, uriString: String): File {
        val dir = File(context.cacheDir, "album_art")
        val safeName = uriString.hashCode().toUInt().toString(16)
        return File(dir, "$safeName.img")
    }

    private fun findPersistentDownloadedArtworkByUri(context: Context, uriString: String): ByteArray? {
        val dir = File(context.applicationContext.filesDir, "downloaded_art")
        val file = File(dir, "uri_${uriString.hashCode().toUInt().toString(16)}.img")
        return if (file.exists() && file.length() > 0L) {
            runCatching { file.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() }
        } else null
    }

    private fun findPersistentDownloadedArtworkByMeta(context: Context, track: TrackEntity): ByteArray? {
        val dir = File(context.applicationContext.filesDir, "downloaded_art")
        if (!dir.exists()) return null
        val normTitle = normalizeArtKeyPart(track.title)
        val normArtist = normalizeArtKeyPart(track.artist)
        if (normTitle.isNotBlank() && normArtist.isNotBlank()) {
            val metaFile = File(dir, "meta_${"$normArtist|$normTitle".hashCode().toUInt().toString(16)}.img")
            if (metaFile.exists() && metaFile.length() > 0L) {
                runCatching { metaFile.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
            }
        }
        val isEnbeesDownload = track.folderName.equals("Enbees Music", ignoreCase = true) ||
            track.filePath.contains("Enbees Music", ignoreCase = true)
        if (normTitle.isNotBlank() && (isEnbeesDownload || normArtist.isBlank())) {
            val titleFile = File(dir, "title_${normTitle.hashCode().toUInt().toString(16)}.img")
            if (titleFile.exists() && titleFile.length() > 0L) {
                runCatching { titleFile.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
            }
        }
        return null
    }

    private fun normalizeArtKeyPart(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("""\([^)]*(?:official|audio|video|lyric|lyrics|hd|hq|remaster|live|version)[^)]*\)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\[[^]]*]"""), "")
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .lowercase()
        return if (cleaned in setOf("artis tidak diketahui", "artis online", "unknown artist", "unknown")) "" else cleaned
    }

    private fun extractArtworkBytes(context: Context, track: TrackEntity): ByteArray? {
        val uri = Uri.parse(track.uriString)

        // 1. Direct container parsers (zero native JNI error spam)
        val containerArt = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                when (track.formatLabel) {
                    "FLAC" -> parseFlacPictureBlock(stream)
                    "MP3" -> parseId3v2Picture(stream)
                    "AAC", "ALAC" -> parseMp4CoverAtom(stream)
                    "OGG", "OPUS" -> parseOggPicture(stream)
                    else -> {
                        // Sniff magic bytes (ID3 or fLaC) for unknown/mixed extensions
                        val buffered = stream.buffered(16384)
                        buffered.mark(16)
                        val magic = ByteArray(4)
                        val r = buffered.read(magic)
                        buffered.reset()
                        when {
                            r >= 4 && magic[0] == 'f'.code.toByte() && magic[1] == 'L'.code.toByte() &&
                                magic[2] == 'a'.code.toByte() && magic[3] == 'C'.code.toByte() ->
                                parseFlacPictureBlock(buffered)
                            r >= 3 && magic[0] == 'I'.code.toByte() && magic[1] == 'D'.code.toByte() &&
                                magic[2] == '3'.code.toByte() ->
                                parseId3v2Picture(buffered)
                            else -> null
                        }
                    }
                }
            }
        }.getOrNull()
        if (containerArt != null && containerArt.isNotEmpty()) {
            return containerArt
        }

        // 2. Android 10+ ContentResolver.loadThumbnail (system-extracted audio thumbnail)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val thumbBytes = runCatching {
                val bmp = context.contentResolver.loadThumbnail(uri, Size(512, 512), null)
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
                bmp.recycle()
                out.toByteArray()
            }.getOrNull()
            if (thumbBytes != null && thumbBytes.isNotEmpty()) {
                return thumbBytes
            }
        }

        // 3. MediaMetadataRetriever ONLY when METADATA_KEY_HAS_IMAGE == "yes" (prevents getEmbeddedPicture JNI errors)
        val retriever = MediaMetadataRetriever()
        val retrieverArt = runCatching {
            retriever.setDataSource(context, uri)
            val hasImage = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_IMAGE)
            if (hasImage.equals("yes", ignoreCase = true)) {
                retriever.embeddedPicture
            } else {
                null
            }
        }.getOrNull()
        runCatching { retriever.release() }
        if (retrieverArt != null && retrieverArt.isNotEmpty()) {
            return retrieverArt
        }

        // 4. Legacy MediaStore albumart URI fallback
        if (track.albumId > 0L) {
            val albumArtUri = Uri.parse("content://media/external/audio/albumart/${track.albumId}")
            val msBytes = runCatching {
                context.contentResolver.openInputStream(albumArtUri)?.use { it.readBytes() }
            }.getOrNull()
            if (msBytes != null && msBytes.isNotEmpty()) {
                return msBytes
            }
        }

        // 5. Sibling cover image file in the same folder if filePath is readable
        if (track.filePath.startsWith("/")) {
            val folder = File(track.filePath).parentFile
            if (folder != null && folder.isDirectory) {
                val candidates = listOf(
                    "cover.jpg", "cover.jpeg", "cover.png",
                    "folder.jpg", "folder.jpeg", "folder.png",
                    "album.jpg", "front.jpg", "Cover.jpg", "Folder.jpg"
                )
                for (name in candidates) {
                    val imgFile = File(folder, name)
                    if (imgFile.exists() && imgFile.canRead() && imgFile.length() in 100L..10_000_000L) {
                        val bytes = runCatching { imgFile.readBytes() }.getOrNull()
                        if (bytes != null && bytes.isNotEmpty()) return bytes
                    }
                }
            }
        }

        return null
    }

    private fun parseId3v2Picture(stream: InputStream): ByteArray? {
        val header = readExact(stream, 10) ?: return null
        if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() ||
            header[2] != '3'.code.toByte()
        ) return null

        val majorVersion = header[3].toInt() and 0xFF
        val flags = header[5].toInt() and 0xFF
        val tagSize = ((header[6].toInt() and 0x7F) shl 21) or
            ((header[7].toInt() and 0x7F) shl 14) or
            ((header[8].toInt() and 0x7F) shl 7) or
            (header[9].toInt() and 0x7F)

        if (tagSize <= 0 || tagSize > 16_000_000) return null

        // Skip extended header if present
        var remaining = tagSize
        if ((flags and 0x40) != 0 && remaining >= 4) {
            val extHeader = readExact(stream, 4) ?: return null
            remaining -= 4
            val extSize = if (majorVersion >= 4) {
                ((extHeader[0].toInt() and 0x7F) shl 21) or
                    ((extHeader[1].toInt() and 0x7F) shl 14) or
                    ((extHeader[2].toInt() and 0x7F) shl 7) or
                    (extHeader[3].toInt() and 0x7F)
            } else {
                ((extHeader[0].toInt() and 0xFF) shl 24) or
                    ((extHeader[1].toInt() and 0xFF) shl 16) or
                    ((extHeader[2].toInt() and 0xFF) shl 8) or
                    (extHeader[3].toInt() and 0xFF)
            }
            val toSkip = (extSize - if (majorVersion >= 4) 4 else 0).coerceAtLeast(0)
            if (toSkip > 0 && toSkip <= remaining) {
                skipExact(stream, toSkip.toLong())
                remaining -= toSkip
            }
        }

        while (remaining > 10) {
            if (majorVersion == 2) {
                val fh = readExact(stream, 6) ?: break
                remaining -= 6
                val id = String(fh, 0, 3, Charsets.US_ASCII)
                val fSize = ((fh[3].toInt() and 0xFF) shl 16) or
                    ((fh[4].toInt() and 0xFF) shl 8) or
                    (fh[5].toInt() and 0xFF)
                if (fSize <= 0 || fSize > remaining) break
                if (id == "PIC") {
                    val payload = readExact(stream, fSize) ?: break
                    return extractImageMagicPayload(payload)
                } else {
                    skipExact(stream, fSize.toLong())
                    remaining -= fSize
                }
            } else {
                val fh = readExact(stream, 10) ?: break
                remaining -= 10
                if (fh[0] == 0.toByte() && fh[1] == 0.toByte()) break // padding
                val id = String(fh, 0, 4, Charsets.US_ASCII)
                val fSize = if (majorVersion >= 4) {
                    ((fh[4].toInt() and 0x7F) shl 21) or
                        ((fh[5].toInt() and 0x7F) shl 14) or
                        ((fh[6].toInt() and 0x7F) shl 7) or
                        (fh[7].toInt() and 0x7F)
                } else {
                    ((fh[4].toInt() and 0xFF) shl 24) or
                        ((fh[5].toInt() and 0xFF) shl 16) or
                        ((fh[6].toInt() and 0xFF) shl 8) or
                        (fh[7].toInt() and 0xFF)
                }
                if (fSize <= 0 || fSize > remaining) break
                if (id == "APIC") {
                    val payload = readExact(stream, fSize) ?: break
                    return extractImageMagicPayload(payload)
                } else {
                    skipExact(stream, fSize.toLong())
                    remaining -= fSize
                }
            }
        }
        return null
    }

    private fun extractImageMagicPayload(payload: ByteArray): ByteArray? {
        for (i in 0 until (payload.size - 4)) {
            val b0 = payload[i].toInt() and 0xFF
            val b1 = payload[i + 1].toInt() and 0xFF
            val b2 = payload[i + 2].toInt() and 0xFF
            val b3 = payload[i + 3].toInt() and 0xFF
            // JPEG SOI: FF D8 FF
            if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) {
                return payload.copyOfRange(i, payload.size)
            }
            // PNG magic: 89 50 4E 47
            if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) {
                return payload.copyOfRange(i, payload.size)
            }
        }
        return null
    }

    private fun parseMp4CoverAtom(stream: InputStream): ByteArray? {
        // Walk MP4 top-level atoms up to moov, then udta -> meta -> ilst -> covr -> data
        var totalRead = 0L
        while (totalRead < 128_000_000L) {
            val hdr = readExact(stream, 8) ?: return null
            totalRead += 8
            val size = ((hdr[0].toInt() and 0xFF).toLong() shl 24) or
                ((hdr[1].toInt() and 0xFF).toLong() shl 16) or
                ((hdr[2].toInt() and 0xFF).toLong() shl 8) or
                (hdr[3].toInt() and 0xFF).toLong()
            val type = String(hdr, 4, 4, Charsets.US_ASCII)
            if (size < 8) return null
            val payloadSize = size - 8
            if (type == "moov") {
                if (payloadSize > 16_000_000L) return null
                val moovBytes = readExact(stream, payloadSize.toInt()) ?: return null
                return findCovrInAtom(moovBytes, 0, moovBytes.size)
            } else {
                skipExact(stream, payloadSize)
                totalRead += payloadSize
            }
        }
        return null
    }

    private fun findCovrInAtom(data: ByteArray, start: Int, end: Int): ByteArray? {
        var offset = start
        while (offset + 8 <= end) {
            val size = ((data[offset].toInt() and 0xFF) shl 24) or
                ((data[offset + 1].toInt() and 0xFF) shl 16) or
                ((data[offset + 2].toInt() and 0xFF) shl 8) or
                (data[offset + 3].toInt() and 0xFF)
            if (size < 8 || offset + size > end) break
            val type = String(data, offset + 4, 4, Charsets.US_ASCII)
            when (type) {
                "udta", "ilst", "covr" -> {
                    val found = findCovrInAtom(data, offset + 8, offset + size)
                    if (found != null) return found
                }
                "meta" -> {
                    if (offset + 12 <= offset + size) {
                        val found = findCovrInAtom(data, offset + 12, offset + size)
                        if (found != null) return found
                    }
                }
                "data" -> {
                    if (size > 16) {
                        return data.copyOfRange(offset + 16, offset + size)
                    }
                }
            }
            offset += size
        }
        return null
    }

    private fun parseOggPicture(stream: InputStream): ByteArray? {
        val buf = ByteArray(131_072)
        val read = stream.read(buf)
        if (read <= 32) return null
        val text = String(buf, 0, read, Charsets.ISO_8859_1)
        val marker = "METADATA_BLOCK_PICTURE="
        val idx = text.indexOf(marker)
        if (idx < 0) return null
        val start = idx + marker.length
        val end = (start until read).firstOrNull { pos ->
            val ch = buf[pos].toInt() and 0xFF
            ch < 0x20 || ch > 0x7A || ch == '='.code && pos + 2 < read && buf[pos + 2] !in listOf('='.code.toByte(), 0)
        } ?: read
        val b64 = text.substring(start, end).takeWhile {
            it.isLetterOrDigit() || it == '+' || it == '/' || it == '='
        }
        if (b64.length < 32) return null
        val decoded = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return null
        return decodeFlacPicturePayload(decoded)?.second
    }

    private fun parseFlacPictureBlock(stream: InputStream): ByteArray? {
        val magic = readExact(stream, 4) ?: return null
        if (magic[0] != 'f'.code.toByte() || magic[1] != 'L'.code.toByte() ||
            magic[2] != 'a'.code.toByte() || magic[3] != 'C'.code.toByte()
        ) return null

        var isLast = false
        var blocksVisited = 0
        var fallbackPicture: ByteArray? = null

        while (!isLast && blocksVisited < 24) {
            blocksVisited++
            val header = readExact(stream, 4) ?: break
            val b0 = header[0].toInt() and 0xFF
            isLast = (b0 and 0x80) != 0
            val blockType = b0 and 0x7F
            val length = ((header[1].toInt() and 0xFF) shl 16) or
                ((header[2].toInt() and 0xFF) shl 8) or
                (header[3].toInt() and 0xFF)

            if (length <= 0 || length > 16_000_000) {
                if (length > 0) skipExact(stream, length.toLong())
                continue
            }

            if (blockType == 6) { // METADATA_BLOCK_PICTURE
                val data = readExact(stream, length) ?: break
                val parsed = decodeFlacPicturePayload(data)
                if (parsed != null) {
                    if (parsed.first == 3) { // Cover (front)
                        return parsed.second
                    }
                    if (fallbackPicture == null) {
                        fallbackPicture = parsed.second
                    }
                }
            } else {
                skipExact(stream, length.toLong())
            }
        }
        return fallbackPicture
    }

    private fun decodeFlacPicturePayload(data: ByteArray): Pair<Int, ByteArray>? {
        if (data.size < 32) return null
        var offset = 0
        fun readIntBE(): Int {
            val v = ((data[offset].toInt() and 0xFF) shl 24) or
                ((data[offset + 1].toInt() and 0xFF) shl 16) or
                ((data[offset + 2].toInt() and 0xFF) shl 8) or
                (data[offset + 3].toInt() and 0xFF)
            offset += 4
            return v
        }

        val pictureType = readIntBE()
        val mimeLen = readIntBE()
        if (mimeLen < 0 || offset + mimeLen + 4 > data.size) return null
        offset += mimeLen
        val descLen = readIntBE()
        if (descLen < 0 || offset + descLen + 20 > data.size) return null
        offset += descLen
        offset += 16 // width, height, color depth, indexed colors
        val picLen = readIntBE()
        if (picLen <= 0 || offset + picLen > data.size) return null
        val bytes = data.copyOfRange(offset, offset + picLen)
        return pictureType to bytes
    }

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

    private suspend fun <T> kotlinx.coroutines.sync.Semaphore.withPermitCompat(
        block: () -> T
    ): T {
        acquire()
        try {
            return block()
        } finally {
            release()
        }
    }

    private fun catalogMissFile(context: Context, track: TrackEntity): File {
        val dir = File(context.applicationContext.filesDir, "downloaded_art")
        val metaKey = "${normalizeArtKeyPart(track.artist)}|${normalizeArtKeyPart(track.title)}"
        return File(dir, "miss2_${metaKey.hashCode().toUInt().toString(16)}.txt")
    }

    private fun catalogMissIsFresh(context: Context, track: TrackEntity): Boolean {
        val file = catalogMissFile(context, track)
        if (!file.exists()) return false
        val at = runCatching { file.readText().trim().toLong() }.getOrNull() ?: return false
        return System.currentTimeMillis() - at < 7L * 24 * 60 * 60 * 1000
    }

    private fun rememberCatalogMiss(context: Context, track: TrackEntity) {
        runCatching {
            val file = catalogMissFile(context, track)
            file.parentFile?.mkdirs()
            file.writeText(System.currentTimeMillis().toString())
        }
    }

    /**
     * Official-catalog artwork for a local track, from iTunes and Deezer.
     * First pass is strict (exact normalized title + artist overlap) so a
     * cover version never gets dressed as the original; second pass allows
     * title containment for newer/local releases whose catalog naming
     * differs slightly (e.g. extra suffixes). Obscure tracks with no
     * confident match keep the Enbees placeholder.
     */
    private fun fetchCatalogArtwork(track: TrackEntity): ByteArray? {
        val title = normalizeArtKeyPart(track.title)
        val artist = normalizeArtKeyPart(track.artist)
        if (title.isBlank() || artist.isBlank()) return null
        return fetchItunesArtwork(track, title, artist, strict = true)
            ?: fetchDeezerArtwork(track, title, artist, strict = true)
            ?: fetchItunesArtwork(track, title, artist, strict = false)
            ?: fetchDeezerArtwork(track, title, artist, strict = false)
            ?: fetchYouTubeThumbnailArtwork(track, title, artist)
    }

    /**
     * Last resort for newer/local releases absent from iTunes/Deezer
     * (e.g. Javanese pop): the official video thumbnail from YouTube
     * search. Title must contain the track title and the artist must
     * appear in the video title or channel name.
     */
    private fun fetchYouTubeThumbnailArtwork(
        track: TrackEntity,
        title: String,
        artist: String
    ): ByteArray? {
        val payload = JSONObject().apply {
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "WEB")
                    put("clientVersion", "2.20241201.00.00")
                    put("hl", "id")
                    put("gl", "ID")
                })
            })
            put("query", "${track.artist} ${track.title} official")
        }
        val body = httpPostJson(
            "https://www.youtube.com/youtubei/v1/search?prettyPrint=false",
            payload.toString()
        ) ?: return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val videos = mutableListOf<JSONObject>()
        collectVideoRenderers(root, videos)
        for (video in videos.take(12)) {
            val videoId = video.optString("videoId").trim()
            if (videoId.length != 11) continue
            val videoTitle = normalizeArtKeyPart(runsText(video.optJSONObject("title")))
            if (!videoTitle.contains(title)) continue
            val owner = normalizeArtKeyPart(
                runsText(video.optJSONObject("ownerText")) + " " +
                    runsText(video.optJSONObject("longBylineText"))
            )
            if (!artistOverlaps(artist, "$owner $videoTitle", strict = false)) continue
            val lengthMs = parseLengthTextMs(
                video.optJSONObject("lengthText")?.optString("simpleText").orEmpty()
            )
            if (track.durationMs > 0L && lengthMs > 0L &&
                kotlin.math.abs(track.durationMs - lengthMs) > 35_000L
            ) continue
            for (quality in listOf("maxresdefault", "sddefault", "hqdefault")) {
                val bytes = httpGetBytes("https://i.ytimg.com/vi/$videoId/$quality.jpg")
                if (bytes != null && bytes.size > 10_000) return bytes
            }
        }
        return null
    }

    private fun collectVideoRenderers(node: Any?, out: MutableList<JSONObject>) {
        when (node) {
            is JSONObject -> {
                node.optJSONObject("videoRenderer")?.let { out.add(it) }
                val keys = node.keys()
                while (keys.hasNext()) collectVideoRenderers(node.opt(keys.next()), out)
            }
            is org.json.JSONArray -> {
                for (i in 0 until node.length()) collectVideoRenderers(node.opt(i), out)
            }
        }
    }

    private fun runsText(obj: JSONObject?): String {
        if (obj == null) return ""
        obj.optString("simpleText").takeIf { it.isNotBlank() }?.let { return it }
        val runs = obj.optJSONArray("runs") ?: return ""
        return buildString {
            for (i in 0 until runs.length()) {
                append(runs.optJSONObject(i)?.optString("text").orEmpty())
                append(' ')
            }
        }
    }

    private fun parseLengthTextMs(text: String): Long {
        val parts = text.trim().split(':').mapNotNull { it.toLongOrNull() }
        if (parts.isEmpty()) return 0L
        var seconds = 0L
        for (part in parts) seconds = seconds * 60 + part
        return seconds * 1000L
    }

    private fun httpPostJson(url: String, json: String): String? = runCatching {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 4_000
        conn.readTimeout = 6_000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("User-Agent", "Mozilla/5.0")
        try {
            conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) null
            else conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun artistOverlaps(artist: String, catalogArtist: String, strict: Boolean): Boolean {
        val artistTokens = artist.split(' ').filter { it.length > 2 }.toSet()
        val catalogTokens = catalogArtist.split(' ').filter { it.length > 2 }.toSet()
        if (artistTokens.isEmpty() || catalogTokens.isEmpty()) return false
        val overlap = artistTokens.intersect(catalogTokens).size
        return if (strict) overlap > 0 && overlap * 2 >= artistTokens.size
        else overlap > 0
    }

    private fun titleMatches(title: String, catalogTitle: String, strict: Boolean): Boolean {
        if (catalogTitle.isBlank()) return false
        if (strict) return catalogTitle == title
        return catalogTitle == title ||
            catalogTitle.startsWith(title) ||
            title.startsWith(catalogTitle) ||
            (title.length >= 8 && catalogTitle.contains(title))
    }

    private fun fetchItunesArtwork(
        track: TrackEntity,
        title: String,
        artist: String,
        strict: Boolean
    ): ByteArray? {
        val term = URLEncoder.encode("${track.artist} ${track.title}", "UTF-8")
        for (country in listOf("&country=ID", "")) {
            val body = httpGetText(
                "https://itunes.apple.com/search?term=$term&media=music&entity=song&limit=15$country"
            ) ?: continue
            val results = runCatching { JSONObject(body).optJSONArray("results") }
                .getOrNull() ?: continue
            for (i in 0 until results.length()) {
                val obj = results.optJSONObject(i) ?: continue
                val catalogTitle = normalizeArtKeyPart(obj.optString("trackName"))
                val catalogArtist = normalizeArtKeyPart(obj.optString("artistName"))
                if (!titleMatches(title, catalogTitle, strict)) continue
                if (!artistOverlaps(artist, catalogArtist, strict)) continue
                val catalogDuration = obj.optLong("trackTimeMillis", 0L)
                if (track.durationMs > 0L && catalogDuration > 0L &&
                    kotlin.math.abs(track.durationMs - catalogDuration) > 25_000L
                ) continue
                val artworkUrl = obj.optString("artworkUrl100").trim()
                    .replace("100x100bb", "600x600bb")
                    .replace("http://", "https://")
                if (!artworkUrl.startsWith("https://")) continue
                val bytes = httpGetBytes(artworkUrl)
                if (bytes != null && bytes.size > 2_000) return bytes
            }
        }
        return null
    }

    private fun fetchDeezerArtwork(
        track: TrackEntity,
        title: String,
        artist: String,
        strict: Boolean
    ): ByteArray? {
        val query = URLEncoder.encode("${track.artist} ${track.title}", "UTF-8")
        val body = httpGetText("https://api.deezer.com/search?q=$query&limit=15") ?: return null
        val results = runCatching { JSONObject(body).optJSONArray("data") }
            .getOrNull() ?: return null
        for (i in 0 until results.length()) {
            val obj = results.optJSONObject(i) ?: continue
            val catalogTitle = normalizeArtKeyPart(obj.optString("title"))
            val catalogArtist = normalizeArtKeyPart(
                obj.optJSONObject("artist")?.optString("name").orEmpty()
            )
            if (!titleMatches(title, catalogTitle, strict)) continue
            if (!artistOverlaps(artist, catalogArtist, strict)) continue
            val catalogDurationMs = obj.optLong("duration", 0L) * 1000L
            if (track.durationMs > 0L && catalogDurationMs > 0L &&
                kotlin.math.abs(track.durationMs - catalogDurationMs) > 25_000L
            ) continue
            val album = obj.optJSONObject("album") ?: continue
            val artworkUrl = listOf("cover_xl", "cover_big", "cover_medium")
                .firstNotNullOfOrNull { key ->
                    album.optString(key).trim().takeIf { it.startsWith("https://") }
                } ?: continue
            val bytes = httpGetBytes(artworkUrl)
            if (bytes != null && bytes.size > 2_000) return bytes
        }
        return null
    }

    private fun httpGetText(url: String): String? = runCatching {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 4_000
        conn.readTimeout = 4_000
        conn.setRequestProperty("User-Agent", "EnbeesMusic/1.1")
        try {
            if (conn.responseCode !in 200..299) null
            else conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun httpGetBytes(url: String): ByteArray? = runCatching {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 4_000
        conn.readTimeout = 6_000
        conn.setRequestProperty("User-Agent", "EnbeesMusic/1.1")
        try {
            if (conn.responseCode !in 200..299) null
            else conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}
