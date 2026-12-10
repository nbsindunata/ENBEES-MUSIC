package com.example.data.online

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.example.data.local.TrackEntity
import com.example.data.scanner.AlbumArtResolver
import com.example.data.scanner.AudioInspector
import com.example.player.AudioPlayerManager
import com.example.player.PLAYBACK_HTTP_USER_AGENT
import com.example.player.StreamHeadersRegistry
import com.example.repository.OnlineStreamRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.URI
import java.util.concurrent.TimeUnit

data class AudioFileFormatMeta(
    val extension: String,
    val mimeType: String,
    val formatLabel: String
)

data class DownloadedTrackResult(
    val localTrack: TrackEntity,
    val displayPath: String,
    val fileSizeBytes: Long
)

class OnlineTrackDownloader(
    private val context: Context,
    private val onlineStreamRepository: OnlineStreamRepository
) {
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(4, 2, TimeUnit.MINUTES))
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun downloadTrackToDeviceMusic(
        track: TrackEntity,
        onProgress: (Int) -> Unit
    ): Result<DownloadedTrackResult> = withContext(Dispatchers.IO) {
        try {
            onProgress(1)
            val resolved = onlineStreamRepository.resolveTrackForDownload(track).getOrElse { err ->
                return@withContext Result.failure(err)
            }
            val streamUrl = resolved.uriString
            if (!streamUrl.startsWith("http", ignoreCase = true)) {
                return@withContext Result.failure(IllegalStateException("Stream URL is not downloadable."))
            }

            val isHls = AudioPlayerManager.isHlsMediaSource(streamUrl, resolved.mimeType)
            if (isHls) {
                return@withContext downloadHlsToMediaStore(
                    originalTrack = track,
                    resolvedTrack = resolved,
                    playlistUrl = streamUrl,
                    onProgress = onProgress
                )
            }

            return@withContext downloadProgressiveToMediaStore(
                originalTrack = track,
                resolvedTrack = resolved,
                streamUrl = streamUrl,
                onProgress = onProgress
            )
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.e(TAG, "Download failed for ${track.title}: ${t.message}", t)
            Result.failure(t)
        }
    }

    private suspend fun downloadProgressiveToMediaStore(
        originalTrack: TrackEntity,
        resolvedTrack: TrackEntity,
        streamUrl: String,
        onProgress: (Int) -> Unit
    ): Result<DownloadedTrackResult> {
        val request = buildAuthorizedRequest(streamUrl)
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                return Result.failure(IllegalStateException("HTTP ${response.code} while downloading audio"))
            }
            val body = response.body ?: return Result.failure(IllegalStateException("Empty download response"))
            val contentType = response.header("Content-Type")
            val totalBytes = body.contentLength().coerceAtLeast(0L)
            val meta = resolveAudioFormatMeta(streamUrl, contentType, resolvedTrack)
            val cleanArtist = cleanArtistForTag(originalTrack.artist.ifBlank { resolvedTrack.artist })
            val cleanTitle = OnlineStreamRepository.cleanRawTrackTitle(originalTrack.title)
                .ifBlank { originalTrack.title.trim().ifBlank { "Enbees Track" } }
            val fileName = sanitizeFileName(cleanArtist, cleanTitle, meta.extension)

            val sink = createOutputDestination(
                fileName = fileName,
                title = cleanTitle,
                artist = cleanArtist,
                album = originalTrack.album.ifBlank { ENBEES_MUSIC_FOLDER },
                mimeType = meta.mimeType
            )

            var bytesWritten = 0L
            var completedSuccessfully = false
            try {
                sink.outputStream.use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(16 * 1024)
                        var lastReportedPct = 1
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                            bytesWritten += read
                            if (totalBytes > 0L) {
                                val pct = ((bytesWritten * 98L) / totalBytes).toInt().coerceIn(2, 99)
                                if (pct != lastReportedPct) {
                                    lastReportedPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                    out.flush()
                }
                if (bytesWritten <= 0L) {
                    throw IllegalStateException("Downloaded audio file was empty.")
                }
                completedSuccessfully = true
            } finally {
                if (!completedSuccessfully) {
                    sink.abort()
                }
            }

            val savedTrack = sink.finalizeAndBuildTrack(
                originalTrack = originalTrack,
                resolvedTrack = resolvedTrack,
                cleanTitle = cleanTitle,
                cleanArtist = cleanArtist,
                meta = meta,
                bytesWritten = bytesWritten
            )
            persistCoverArtForDownloadedTrack(originalTrack, resolvedTrack, savedTrack)
            onProgress(100)
            return Result.success(
                DownloadedTrackResult(
                    localTrack = savedTrack,
                    displayPath = "${Environment.DIRECTORY_MUSIC}/$ENBEES_MUSIC_FOLDER/$fileName",
                    fileSizeBytes = bytesWritten
                )
            )
        }
    }

    private suspend fun downloadHlsToMediaStore(
        originalTrack: TrackEntity,
        resolvedTrack: TrackEntity,
        playlistUrl: String,
        onProgress: (Int) -> Unit
    ): Result<DownloadedTrackResult> {
        val initialText = fetchText(playlistUrl)
            ?: return Result.failure(IllegalStateException("Unable to load HLS playlist"))

        val (mediaPlaylistUrl, mediaText) = resolveMediaPlaylist(playlistUrl, initialText)
            ?: return Result.failure(IllegalStateException("No playable audio segments in HLS playlist"))

        val parsed = parseM3u8Playlist(mediaPlaylistUrl, mediaText)
        if (parsed.segmentUrls.isEmpty()) {
            return Result.failure(IllegalStateException("HLS audio stream has zero segments"))
        }

        val firstSeg = parsed.segmentUrls.first()
        val ext = when {
            parsed.initSegmentUrl != null || firstSeg.contains(".m4s", ignoreCase = true) || firstSeg.contains(".mp4", ignoreCase = true) -> "m4a"
            firstSeg.contains(".aac", ignoreCase = true) -> "aac"
            firstSeg.contains(".mp3", ignoreCase = true) -> "mp3"
            else -> "aac"
        }
        val mime = when (ext) {
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            else -> "audio/aac"
        }
        val formatLabel = when (ext) {
            "m4a" -> "AAC"
            "mp3" -> "MP3"
            else -> "AAC"
        }
        val meta = AudioFileFormatMeta(extension = ext, mimeType = mime, formatLabel = formatLabel)
        val cleanArtist = cleanArtistForTag(originalTrack.artist.ifBlank { resolvedTrack.artist })
        val cleanTitle = OnlineStreamRepository.cleanRawTrackTitle(originalTrack.title)
            .ifBlank { originalTrack.title.trim().ifBlank { "Enbees Track" } }
        val fileName = sanitizeFileName(cleanArtist, cleanTitle, meta.extension)

        val sink = createOutputDestination(
            fileName = fileName,
            title = cleanTitle,
            artist = cleanArtist,
            album = originalTrack.album.ifBlank { ENBEES_MUSIC_FOLDER },
            mimeType = meta.mimeType
        )

        var bytesWritten = 0L
        var completedSuccessfully = false
        try {
            sink.outputStream.use { out ->
                val allUrls = buildList {
                    parsed.initSegmentUrl?.let { add(it) }
                    addAll(parsed.segmentUrls)
                }
                val totalCount = allUrls.size.coerceAtLeast(1)
                allUrls.forEachIndexed { idx, segUrl ->
                    currentCoroutineContext().ensureActive()
                    val segBytes = fetchBytes(segUrl)
                        ?: throw IllegalStateException("Failed downloading HLS audio segment ${idx + 1}/$totalCount")
                    out.write(segBytes)
                    bytesWritten += segBytes.size
                    val pct = (((idx + 1) * 98L) / totalCount).toInt().coerceIn(2, 99)
                    onProgress(pct)
                }
                out.flush()
            }
            if (bytesWritten <= 0L) {
                throw IllegalStateException("Downloaded HLS audio was empty.")
            }
            completedSuccessfully = true
        } finally {
            if (!completedSuccessfully) {
                sink.abort()
            }
        }

        val savedTrack = sink.finalizeAndBuildTrack(
            originalTrack = originalTrack,
            resolvedTrack = resolvedTrack,
            cleanTitle = cleanTitle,
            cleanArtist = cleanArtist,
            meta = meta,
            bytesWritten = bytesWritten
        )
        persistCoverArtForDownloadedTrack(originalTrack, resolvedTrack, savedTrack)
        onProgress(100)
        return Result.success(
            DownloadedTrackResult(
                localTrack = savedTrack,
                displayPath = "${Environment.DIRECTORY_MUSIC}/$ENBEES_MUSIC_FOLDER/$fileName",
                fileSizeBytes = bytesWritten
            )
        )
    }

    private suspend fun persistCoverArtForDownloadedTrack(
        originalTrack: TrackEntity,
        resolvedTrack: TrackEntity,
        savedTrack: TrackEntity
    ) {
        AlbumArtResolver.clearKnownNoArt(savedTrack.uriString)
        runCatching {
            val ytId = OnlineStreamRepository.extractVideoIdFromUrl(originalTrack.stableId)
                ?: OnlineStreamRepository.extractVideoIdFromUrl(resolvedTrack.stableId)
            val candidateUrls = buildList {
                originalTrack.filePath.takeIf { it.startsWith("http", ignoreCase = true) }?.let { add(it) }
                resolvedTrack.filePath.takeIf { it.startsWith("http", ignoreCase = true) }?.let { add(it) }
                if (!ytId.isNullOrBlank()) {
                    add("https://i.ytimg.com/vi/$ytId/hqdefault.jpg")
                }
            }.distinct()

            var artBytes: ByteArray? = null
            for (url in candidateUrls) {
                val downloaded = withTimeoutOrNull(3000L) { fetchBytes(url) }
                if (downloaded != null && downloaded.size in 256..8_000_000) {
                    artBytes = downloaded
                    break
                }
            }
            if (artBytes == null) {
                val enrichedUrl = withTimeoutOrNull(2500L) {
                    onlineStreamRepository.enrichOnlineTrackMetadata(originalTrack)?.artworkUrl
                }
                if (!enrichedUrl.isNullOrBlank()) {
                    val downloaded = withTimeoutOrNull(3000L) { fetchBytes(enrichedUrl) }
                    if (downloaded != null && downloaded.size in 256..8_000_000) {
                        artBytes = downloaded
                    }
                }
            }
            if (artBytes != null) {
                AlbumArtResolver.saveDownloadedArtwork(
                    context = context,
                    uriString = savedTrack.uriString,
                    title = savedTrack.title,
                    artist = savedTrack.artist,
                    bytes = artBytes
                )
            }
        }.onFailure { err ->
            Log.w(TAG, "Cover art persist skipped: ${err.message}")
        }
    }

    private fun resolveMediaPlaylist(baseUrl: String, text: String): Pair<String, String>? {
        val lines = text.lines().map { it.trim() }
        val hasSegments = lines.any { it.isNotEmpty() && !it.startsWith("#") && !it.contains(".m3u8", ignoreCase = true) }
        if (lines.any { it.startsWith("#EXTINF", ignoreCase = true) } || hasSegments) {
            return baseUrl to text
        }
        val variantPath = lines.firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return null
        val variantUrl = resolveRelativeUrl(baseUrl, variantPath)
        val variantText = fetchText(variantUrl) ?: return null
        return variantUrl to variantText
    }

    private fun fetchText(url: String): String? {
        return runCatching {
            httpClient.newCall(buildAuthorizedRequest(url)).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        }.getOrNull()
    }

    private fun fetchBytes(url: String): ByteArray? {
        return runCatching {
            httpClient.newCall(buildAuthorizedRequest(url)).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.bytes()
            }
        }.getOrNull()
    }

    private fun buildAuthorizedRequest(url: String): Request {
        val ua = StreamHeadersRegistry.getUserAgent(url).ifBlank { PLAYBACK_HTTP_USER_AGENT }
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("Accept", "*/*")
        StreamHeadersRegistry.getReferer(url)?.let { builder.header("Referer", it) }
        StreamHeadersRegistry.getOrigin(url)?.let { builder.header("Origin", it) }
        StreamHeadersRegistry.getCookie(url)?.let { builder.header("Cookie", it) }
        return builder.build()
    }

    private interface DownloadSink {
        val outputStream: OutputStream
        fun abort()
        fun finalizeAndBuildTrack(
            originalTrack: TrackEntity,
            resolvedTrack: TrackEntity,
            cleanTitle: String,
            cleanArtist: String,
            meta: AudioFileFormatMeta,
            bytesWritten: Long
        ): TrackEntity
    }

    private fun createOutputDestination(
        fileName: String,
        title: String,
        artist: String,
        album: String,
        mimeType: String
    ): DownloadSink {
        val resolver: ContentResolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val relativePath = "${Environment.DIRECTORY_MUSIC}/$ENBEES_MUSIC_FOLDER"
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.TITLE, title)
                put(MediaStore.Audio.Media.ARTIST, artist)
                put(MediaStore.Audio.Media.ALBUM, album)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.RELATIVE_PATH, relativePath)
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val itemUri = resolver.insert(collection, values)
                ?: throw IllegalStateException("Unable to create audio file in Music/$ENBEES_MUSIC_FOLDER")
            val os = resolver.openOutputStream(itemUri)
                ?: run {
                    resolver.delete(itemUri, null, null)
                    throw IllegalStateException("Unable to open output stream for download")
                }

            return object : DownloadSink {
                override val outputStream: OutputStream = os
                override fun abort() {
                    runCatching { resolver.delete(itemUri, null, null) }
                }
                override fun finalizeAndBuildTrack(
                    originalTrack: TrackEntity,
                    resolvedTrack: TrackEntity,
                    cleanTitle: String,
                    cleanArtist: String,
                    meta: AudioFileFormatMeta,
                    bytesWritten: Long
                ): TrackEntity {
                    val doneValues = ContentValues().apply {
                        put(MediaStore.Audio.Media.IS_PENDING, 0)
                        put(MediaStore.Audio.Media.SIZE, bytesWritten)
                    }
                    resolver.update(itemUri, doneValues, null, null)

                    val specs = AudioInspector.inspect(
                        context = context,
                        uri = itemUri,
                        displayName = fileName,
                        mimeType = meta.mimeType,
                        fileSizeBytes = bytesWritten,
                        knownDurationMs = originalTrack.durationMs.coerceAtLeast(resolvedTrack.durationMs)
                    )
                    val uriStr = itemUri.toString()
                    val isLossless = specs.isLossless || meta.formatLabel in setOf("FLAC", "WAV", "ALAC")
                    val isHiRes = specs.isHiRes || (isLossless && (specs.bitDepth >= 24 || specs.sampleRateHz > 48000))
                    return TrackEntity(
                        uriString = uriStr,
                        canonicalUri = uriStr,
                        mediaStoreId = itemUri.lastPathSegment?.toLongOrNull() ?: 0L,
                        title = cleanTitle,
                        artist = cleanArtist,
                        album = album,
                        durationMs = specs.durationMs.coerceAtLeast(originalTrack.durationMs),
                        folderName = ENBEES_MUSIC_FOLDER,
                        filePath = "/storage/emulated/0/$relativePath/$fileName",
                        fileSizeBytes = bytesWritten,
                        mimeType = meta.mimeType,
                        formatLabel = specs.formatLabel.ifBlank { meta.formatLabel },
                        sampleRateHz = specs.sampleRateHz.takeIf { it > 0 } ?: resolvedTrack.sampleRateHz.takeIf { it > 0 } ?: 44100,
                        bitDepth = specs.bitDepth.takeIf { it > 0 } ?: 16,
                        bitrateKbps = specs.bitrateKbps.takeIf { it > 0 } ?: resolvedTrack.bitrateKbps,
                        channels = specs.channels.takeIf { it > 0 } ?: 2,
                        isLossless = isLossless,
                        isHiRes = isHiRes,
                        dateAddedSec = System.currentTimeMillis() / 1000L,
                        isFavorite = originalTrack.isFavorite,
                        isImportedSaf = false
                    )
                }
            }
        } else {
            val musicRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
            val preferredDir = File(musicRoot, ENBEES_MUSIC_FOLDER)
            val targetDir = if (preferredDir.exists() || preferredDir.mkdirs()) {
                preferredDir
            } else {
                File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC), ENBEES_MUSIC_FOLDER).apply { mkdirs() }
            }
            var destFile = File(targetDir, fileName)
            if (destFile.exists()) {
                val base = fileName.substringBeforeLast('.')
                val ext = fileName.substringAfterLast('.', "m4a")
                destFile = File(targetDir, "${base}_${System.currentTimeMillis() % 10000}.$ext")
            }
            val os = FileOutputStream(destFile)
            return object : DownloadSink {
                override val outputStream: OutputStream = os
                override fun abort() {
                    runCatching { if (destFile.exists()) destFile.delete() }
                }
                override fun finalizeAndBuildTrack(
                    originalTrack: TrackEntity,
                    resolvedTrack: TrackEntity,
                    cleanTitle: String,
                    cleanArtist: String,
                    meta: AudioFileFormatMeta,
                    bytesWritten: Long
                ): TrackEntity {
                    MediaScannerConnection.scanFile(
                        context,
                        arrayOf(destFile.absolutePath),
                        arrayOf(meta.mimeType),
                        null
                    )
                    val fileUri = Uri.fromFile(destFile)
                    val specs = AudioInspector.inspect(
                        context = context,
                        uri = fileUri,
                        displayName = destFile.name,
                        mimeType = meta.mimeType,
                        fileSizeBytes = bytesWritten,
                        knownDurationMs = originalTrack.durationMs.coerceAtLeast(resolvedTrack.durationMs)
                    )
                    val uriStr = fileUri.toString()
                    val isLossless = specs.isLossless || meta.formatLabel in setOf("FLAC", "WAV", "ALAC")
                    val isHiRes = specs.isHiRes || (isLossless && (specs.bitDepth >= 24 || specs.sampleRateHz > 48000))
                    return TrackEntity(
                        uriString = uriStr,
                        canonicalUri = uriStr,
                        mediaStoreId = 0L,
                        title = cleanTitle,
                        artist = cleanArtist,
                        album = album,
                        durationMs = specs.durationMs.coerceAtLeast(originalTrack.durationMs),
                        folderName = ENBEES_MUSIC_FOLDER,
                        filePath = destFile.absolutePath,
                        fileSizeBytes = bytesWritten,
                        mimeType = meta.mimeType,
                        formatLabel = specs.formatLabel.ifBlank { meta.formatLabel },
                        sampleRateHz = specs.sampleRateHz.takeIf { it > 0 } ?: resolvedTrack.sampleRateHz.takeIf { it > 0 } ?: 44100,
                        bitDepth = specs.bitDepth.takeIf { it > 0 } ?: 16,
                        bitrateKbps = specs.bitrateKbps.takeIf { it > 0 } ?: resolvedTrack.bitrateKbps,
                        channels = specs.channels.takeIf { it > 0 } ?: 2,
                        isLossless = isLossless,
                        isHiRes = isHiRes,
                        dateAddedSec = System.currentTimeMillis() / 1000L,
                        isFavorite = originalTrack.isFavorite,
                        isImportedSaf = true
                    )
                }
            }
        }
    }

    companion object {
        private const val TAG = "OnlineTrackDownloader"
        const val ENBEES_MUSIC_FOLDER = "Enbees Music"

        private val ILLEGAL_FILENAME_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F]+""")
        private val MULTISPACE = Regex("""\s+""")

        private fun cleanArtistForTag(rawArtist: String): String {
            val cleaned = OnlineStreamRepository.cleanRawArtist(rawArtist)
            return if (cleaned.equals("Artis Online", ignoreCase = true) ||
                cleaned.equals("Artis Tidak Diketahui", ignoreCase = true) ||
                cleaned.isBlank()
            ) {
                ""
            } else {
                cleaned
            }
        }

        fun sanitizeFileName(artist: String, title: String, extension: String): String {
            val cleanTitle = OnlineStreamRepository.cleanRawTrackTitle(title)
                .ifBlank { title }
                .replace(ILLEGAL_FILENAME_CHARS, " ")
                .replace(MULTISPACE, " ")
                .trim()
                .ifBlank { "Enbees Audio" }
            val cleanArtist = artist
                .replace(ILLEGAL_FILENAME_CHARS, " ")
                .replace(MULTISPACE, " ")
                .trim()
            val combined = if (cleanArtist.isNotBlank() &&
                !cleanTitle.lowercase().startsWith(cleanArtist.lowercase())
            ) {
                "$cleanArtist - $cleanTitle"
            } else {
                cleanTitle
            }
            val safeBase = combined.take(96).trim().trimEnd('.')
            val safeExt = extension.lowercase().replace(Regex("""[^a-z0-9]"""), "").ifBlank { "m4a" }
            return "$safeBase.$safeExt"
        }

        fun resolveAudioFormatMeta(
            streamUrl: String,
            contentType: String?,
            track: TrackEntity
        ): AudioFileFormatMeta {
            val ct = contentType.orEmpty().lowercase()
            val urlNoQuery = streamUrl.substringBefore('?').lowercase()
            val label = track.formatLabel.uppercase()
            val trackMime = track.mimeType.lowercase()

            return when {
                ct.contains("flac") || urlNoQuery.endsWith(".flac") || trackMime.contains("flac") ->
                    AudioFileFormatMeta("flac", "audio/flac", "FLAC")
                ct.contains("wav") || ct.contains("wave") || urlNoQuery.endsWith(".wav") || trackMime.contains("wav") ->
                    AudioFileFormatMeta("wav", "audio/wav", "WAV")
                ct.contains("mpeg") || urlNoQuery.endsWith(".mp3") || label == "MP3" || trackMime == "audio/mpeg" ->
                    AudioFileFormatMeta("mp3", "audio/mpeg", "MP3")
                ct.contains("opus") || urlNoQuery.endsWith(".opus") ->
                    AudioFileFormatMeta("opus", "audio/opus", "OPUS")
                ct.contains("ogg") || urlNoQuery.endsWith(".ogg") || label == "OGG" ->
                    AudioFileFormatMeta("ogg", "audio/ogg", "OGG")
                ct.contains("webm") || urlNoQuery.endsWith(".webm") ->
                    AudioFileFormatMeta("webm", "audio/webm", if (label == "OPUS") "OPUS" else "WEBM")
                ct.contains("mp4") || ct.contains("m4a") || ct.contains("aac") ||
                    urlNoQuery.endsWith(".m4a") || urlNoQuery.endsWith(".mp4") || urlNoQuery.endsWith(".aac") ||
                    label in setOf("AAC", "ALAC", "M4A") ->
                    AudioFileFormatMeta("m4a", "audio/mp4", if (label == "ALAC") "ALAC" else "AAC")
                else -> AudioFileFormatMeta("m4a", "audio/mp4", label.ifBlank { "AAC" })
            }
        }

        data class ParsedM3u8Playlist(
            val initSegmentUrl: String?,
            val segmentUrls: List<String>
        )

        fun parseM3u8Playlist(playlistUrl: String, content: String): ParsedM3u8Playlist {
            var initSeg: String? = null
            val segments = mutableListOf<String>()
            val mapUriRegex = Regex("""URI="([^"]+)"""")

            for (rawLine in content.lines()) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue
                if (line.startsWith("#EXT-X-MAP:", ignoreCase = true)) {
                    val uriPart = mapUriRegex.find(line)?.groupValues?.getOrNull(1)
                    if (!uriPart.isNullOrBlank()) {
                        initSeg = resolveRelativeUrl(playlistUrl, uriPart)
                    }
                    continue
                }
                if (line.startsWith("#")) continue
                segments.add(resolveRelativeUrl(playlistUrl, line))
            }
            return ParsedM3u8Playlist(initSegmentUrl = initSeg, segmentUrls = segments)
        }

        fun resolveRelativeUrl(baseUrl: String, candidate: String): String {
            if (candidate.startsWith("http://", ignoreCase = true) ||
                candidate.startsWith("https://", ignoreCase = true)
            ) {
                return candidate
            }
            return runCatching {
                URI(baseUrl).resolve(candidate).toString()
            }.getOrElse { candidate }
        }
    }
}
