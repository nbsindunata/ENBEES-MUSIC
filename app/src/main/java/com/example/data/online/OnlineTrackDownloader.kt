package com.example.data.online

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.data.local.TrackEntity
import com.example.data.scanner.AlbumArtResolver
import com.example.data.scanner.AudioInspector
import com.example.player.AudioPlayerManager
import com.example.player.BackupStreamRegistry
import com.example.player.PLAYBACK_HTTP_USER_AGENT
import com.example.player.StreamHeadersRegistry
import com.example.repository.OnlineStreamRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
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
        ensureDownloadNotificationChannel()
        val notifId = ((track.stableId.hashCode() and 0x7FFFFFFF) % 100_000) + 4100
        // A download must carry the revised identity, not the fan-upload
        // junk it arrived with: swapped title/artist is corrected against
        // the catalog first, and even a normal track gets its official
        // album/genre/year filled for the embedded tags.
        val revision = withTimeoutOrNull(7000L) {
            onlineStreamRepository.reviseOnlineTrackIdentity(track)
        }
        val enrichment = if (revision == null && track.isOnlineStream) {
            withTimeoutOrNull(2500L) {
                onlineStreamRepository.enrichOnlineTrackMetadata(track)
            }
        } else {
            null
        }
        val syntheticAlbums = setOf(
            "musik online", "audius", "soundcloud", "hearthis", "ccmixter",
            "internet archive", "jiosaavn", "bandcamp", "youtube"
        )
        val effectiveTrack = revision?.track ?: enrichment?.let { e ->
            track.copy(
                filePath = e.artworkUrl ?: track.filePath,
                album = if (track.album.trim().lowercase() in syntheticAlbums &&
                    !e.officialAlbum.isNullOrBlank()
                ) {
                    e.officialAlbum
                } else {
                    track.album
                },
                genre = track.genre.ifBlank { e.genre }
            )
        } ?: track
        val tagIdentity = AudioTagIdentity(
            title = if (revision != null) {
                effectiveTrack.title
            } else {
                OnlineStreamRepository.cleanRawTrackTitle(effectiveTrack.title)
                    .ifBlank { effectiveTrack.title.trim() }
            },
            artist = if (revision != null) {
                effectiveTrack.artist
            } else {
                cleanArtistForTag(effectiveTrack.artist)
            },
            album = effectiveTrack.album
                .takeUnless { it.isBlank() || it.trim().lowercase() in syntheticAlbums }
                ?: "",
            genre = effectiveTrack.genre,
            year = revision?.year ?: enrichment?.year ?: 0,
            trackNumber = revision?.trackNumber ?: enrichment?.trackNumber ?: 0
        )
        val cleanTitle = tagIdentity.title.ifBlank { "Enbees Track" }
        var lastNotifiedPct = -1

        fun reportProgress(pct: Int) {
            val clamped = pct.coerceIn(0, 100)
            onProgress(clamped)
            if (clamped in 1..99 && clamped != lastNotifiedPct && (clamped == 1 || clamped - lastNotifiedPct >= 5)) {
                lastNotifiedPct = clamped
                postDownloadProgressNotification(notifId, cleanTitle, clamped)
            } else if (clamped >= 100) {
                lastNotifiedPct = 100
                cancelDownloadNotification(notifId)
            }
        }

        try {
            reportProgress(1)
            val resolution = onlineStreamRepository.resolveDownloadCandidates(track).getOrElse { err ->
                postDownloadFinishedNotification(notifId, cleanTitle, success = false, subtitle = err.localizedMessage)
                return@withContext Result.failure(err)
            }

            val initialCandidates = resolution.candidateStreams.filter {
                it.uriString.startsWith("http", ignoreCase = true)
            }
            if (initialCandidates.isEmpty()) {
                val err = IllegalStateException("Stream URL is not downloadable.")
                postDownloadFinishedNotification(notifId, cleanTitle, success = false, subtitle = err.message)
                return@withContext Result.failure(err)
            }

            var lastError: Throwable? = null
            val attemptedUrls = HashSet<String>()

            suspend fun tryDownloadCandidate(candidate: TrackEntity): Result<DownloadedTrackResult> {
                val url = candidate.uriString
                if (!attemptedUrls.add(url)) {
                    return Result.failure(IllegalStateException("Candidate URL already attempted"))
                }
                val isHls = AudioPlayerManager.isHlsMediaSource(url, candidate.mimeType)
                return if (isHls) {
                    downloadHlsToMediaStore(
                        originalTrack = effectiveTrack,
                        resolvedTrack = candidate,
                        playlistUrl = url,
                        tagIdentity = tagIdentity,
                        onProgress = ::reportProgress
                    )
                } else {
                    downloadProgressiveChunkedToMediaStore(
                        originalTrack = effectiveTrack,
                        resolvedTrack = candidate,
                        streamUrl = url,
                        tagIdentity = tagIdentity,
                        onProgress = ::reportProgress
                    )
                }
            }

            for (candidate in initialCandidates) {
                currentCoroutineContext().ensureActive()
                val attempt = tryDownloadCandidate(candidate)
                if (attempt.isSuccess) {
                    val result = attempt.getOrThrow()
                    postDownloadFinishedNotification(
                        notificationId = notifId,
                        title = cleanTitle,
                        success = true,
                        subtitle = result.displayPath
                    )
                    return@withContext attempt
                }
                lastError = attempt.exceptionOrNull()
                Log.w(TAG, "Download candidate failed (${candidate.formatLabel}), trying fallback: ${lastError?.message}")
            }

            // Force cross-strategy re-resolution (.m4a / alternate YouTube client / cross-platform mirror) if all initial streams failed (e.g. HTTP 403)
            val healedTrack = onlineStreamRepository.healFailedOnlineTrack(
                track = resolution.primaryTrack,
                errorCode = 403,
                errorMessage = lastError?.message ?: "HTTP 403 fallback"
            ).getOrNull()

            if (healedTrack != null && healedTrack.uriString.startsWith("http", ignoreCase = true)) {
                val healedBackups = BackupStreamRegistry.peekAllBackupStreams(healedTrack.uriString)
                    .filter { it.startsWith("http", ignoreCase = true) && !AudioPlayerManager.isHlsMediaSource(it) }
                    .map { bUrl ->
                        val isM4a = bUrl.contains("mp4", true) || bUrl.contains("itag=140", true) || bUrl.contains(".m4a", true)
                        healedTrack.copy(
                            uriString = bUrl,
                            formatLabel = if (isM4a) "AAC" else healedTrack.formatLabel,
                            mimeType = if (isM4a) "audio/mp4" else healedTrack.mimeType
                        )
                    }
                val healedCandidates = (listOf(healedTrack) + healedBackups).distinctBy { it.uriString }
                for (healedCand in healedCandidates) {
                    currentCoroutineContext().ensureActive()
                    val attempt = tryDownloadCandidate(healedCand)
                    if (attempt.isSuccess) {
                        val result = attempt.getOrThrow()
                        postDownloadFinishedNotification(
                            notificationId = notifId,
                            title = cleanTitle,
                            success = true,
                            subtitle = result.displayPath
                        )
                        return@withContext attempt
                    }
                    lastError = attempt.exceptionOrNull()
                }
            }

            val finalError = lastError ?: IllegalStateException("Download failed on all audio formats.")
            postDownloadFinishedNotification(
                notificationId = notifId,
                title = cleanTitle,
                success = false,
                subtitle = finalError.localizedMessage
            )
            Result.failure(finalError)
        } catch (ce: CancellationException) {
            NotificationManagerCompat.from(context).cancel(notifId)
            throw ce
        } catch (t: Throwable) {
            Log.e(TAG, "Download failed for ${track.title}: ${t.message}", t)
            postDownloadFinishedNotification(notifId, cleanTitle, success = false, subtitle = t.localizedMessage)
            Result.failure(t)
        }
    }

    private suspend fun downloadProgressiveChunkedToMediaStore(
        originalTrack: TrackEntity,
        resolvedTrack: TrackEntity,
        streamUrl: String,
        tagIdentity: AudioTagIdentity,
        onProgress: (Int) -> Unit
    ): Result<DownloadedTrackResult> {
        val firstRangeEnd = DOWNLOAD_CHUNK_SIZE_BYTES - 1L
        val firstReq = buildAuthorizedRequest(streamUrl, rangeHeader = "bytes=0-$firstRangeEnd")

        httpClient.newCall(firstReq).execute().use { firstResp ->
            if (!firstResp.isSuccessful) {
                return Result.failure(IllegalStateException("HTTP ${firstResp.code} while downloading audio"))
            }
            val firstBody = firstResp.body
                ?: return Result.failure(IllegalStateException("Empty download response"))
            val contentType = firstResp.header("Content-Type")
            if (isNonAudioErrorContentType(contentType)) {
                return Result.failure(IllegalStateException("Server returned non-audio content ($contentType)"))
            }

            val meta = resolveAudioFormatMeta(streamUrl, contentType, resolvedTrack)
            // Download to a temp file first so tags can be embedded into
            // the file itself before it is published to Music/.
            val tempFile = File.createTempFile("enbees_dl_", ".tmp", context.cacheDir)

            var bytesWritten = 0L
            var completedSuccessfully = false
            try {
                if (firstResp.code == 206) {
                    val totalFromRange = parseTotalBytesFromContentRange(firstResp.header("Content-Range")) ?: 0L
                    FileOutputStream(tempFile, true).use { out ->
                        var lastReportedPct = 1
                        firstBody.byteStream().use { input ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = input.read(buf)
                                if (read == -1) break
                                out.write(buf, 0, read)
                                bytesWritten += read
                                if (totalFromRange > 0L) {
                                    val pct = ((bytesWritten * 98L) / totalFromRange).toInt().coerceIn(2, 99)
                                    if (pct != lastReportedPct) {
                                        lastReportedPct = pct
                                        onProgress(pct)
                                    }
                                }
                            }
                        }

                        if (totalFromRange > bytesWritten) {
                            val remainingChunks = computeByteRangeChunks(totalFromRange, DOWNLOAD_CHUNK_SIZE_BYTES)
                                .filter { it.first >= bytesWritten }

                            for (chunkRange in remainingChunks) {
                                val startByte = maxOf(chunkRange.first, bytesWritten)
                                if (startByte > chunkRange.last) continue
                                val chunkBytes = fetchChunkWithRetry(streamUrl, startByte, chunkRange.last)
                                out.write(chunkBytes)
                                bytesWritten += chunkBytes.size
                                val pct = ((bytesWritten * 98L) / totalFromRange).toInt().coerceIn(2, 99)
                                if (pct != lastReportedPct) {
                                    lastReportedPct = pct
                                    onProgress(pct)
                                }
                            }
                        } else if (totalFromRange == 0L) {
                            // Server responded 206 with Content-Range: bytes 0-.../* (unknown total)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val nextStart = bytesWritten
                                val nextEnd = nextStart + DOWNLOAD_CHUNK_SIZE_BYTES - 1L
                                val nextChunk = fetchOptionalNextChunk(streamUrl, nextStart, nextEnd) ?: break
                                if (nextChunk.isEmpty()) break
                                out.write(nextChunk)
                                bytesWritten += nextChunk.size
                                onProgress((lastReportedPct + 3).coerceAtMost(95).also { lastReportedPct = it })
                                if (nextChunk.size < DOWNLOAD_CHUNK_SIZE_BYTES) break
                            }
                        }
                        out.flush()
                    }
                } else {
                    // Server returned 200 OK ignoring Range header -> stream full response safely
                    val totalBytes = firstBody.contentLength().coerceAtLeast(0L)
                    FileOutputStream(tempFile, true).use { out ->
                        firstBody.byteStream().use { input ->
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
                }

                if (bytesWritten <= 0L) {
                    throw IllegalStateException("Downloaded audio file was empty.")
                }
                completedSuccessfully = true
            } finally {
                if (!completedSuccessfully && tempFile.exists()) {
                    tempFile.delete()
                }
            }

            val published = publishDownloadedTempFile(
                tempFile = tempFile,
                meta = meta,
                originalTrack = originalTrack,
                resolvedTrack = resolvedTrack,
                tagIdentity = tagIdentity
            )
            onProgress(100)
            return Result.success(
                DownloadedTrackResult(
                    localTrack = published.first,
                    displayPath = "${Environment.DIRECTORY_MUSIC}/$ENBEES_MUSIC_FOLDER/${published.third}",
                    fileSizeBytes = published.second
                )
            )
        }
    }

    private suspend fun fetchChunkWithRetry(url: String, startByte: Long, endByte: Long): ByteArray {
        var lastError: Throwable? = null
        for (attempt in 1..MAX_CHUNK_RETRIES) {
            currentCoroutineContext().ensureActive()
            val req = buildAuthorizedRequest(url, rangeHeader = "bytes=$startByte-$endByte")
            val attemptResult = runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IOException("HTTP ${resp.code} on byte range $startByte-$endByte")
                    }
                    val bytes = resp.body?.bytes() ?: ByteArray(0)
                    if (bytes.isEmpty()) {
                        throw IOException("Empty byte range $startByte-$endByte")
                    }
                    bytes
                }
            }
            if (attemptResult.isSuccess) return attemptResult.getOrThrow()
            lastError = attemptResult.exceptionOrNull()
            if (attempt < MAX_CHUNK_RETRIES) {
                delay(350L * attempt)
            }
        }
        throw lastError ?: IOException("Chunk download failed after retries ($startByte-$endByte)")
    }

    private suspend fun fetchOptionalNextChunk(url: String, startByte: Long, endByte: Long): ByteArray? {
        for (attempt in 1..MAX_CHUNK_RETRIES) {
            currentCoroutineContext().ensureActive()
            val req = buildAuthorizedRequest(url, rangeHeader = "bytes=$startByte-$endByte")
            var hitEof = false
            val res = runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.code == 416) {
                        hitEof = true
                        return@use null
                    }
                    if (!resp.isSuccessful) {
                        throw IOException("HTTP ${resp.code} on range $startByte-$endByte")
                    }
                    resp.body?.bytes()
                }
            }
            if (hitEof) return null
            if (res.isSuccess) return res.getOrNull()
            if (attempt < MAX_CHUNK_RETRIES) delay(350L * attempt)
            else throw (res.exceptionOrNull() ?: IOException("Failed chunk $startByte-$endByte"))
        }
        return null
    }

    private fun isNonAudioErrorContentType(contentType: String?): Boolean {
        val ct = contentType.orEmpty().lowercase()
        return listOf("text/html", "application/xhtml", "application/json", "text/xml", "application/xml")
            .any { ct.contains(it) }
    }

    private suspend fun downloadHlsToMediaStore(
        originalTrack: TrackEntity,
        resolvedTrack: TrackEntity,
        playlistUrl: String,
        tagIdentity: AudioTagIdentity,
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
        val tempFile = File.createTempFile("enbees_dl_", ".tmp", context.cacheDir)

        var bytesWritten = 0L
        var completedSuccessfully = false
        try {
            FileOutputStream(tempFile, true).use { out ->
                val allUrls = buildList {
                    parsed.initSegmentUrl?.let { add(it) }
                    addAll(parsed.segmentUrls)
                }
                val totalCount = allUrls.size.coerceAtLeast(1)
                allUrls.forEachIndexed { idx, segUrl ->
                    currentCoroutineContext().ensureActive()
                    val segBytes = fetchBytesWithRetry(segUrl)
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
            if (!completedSuccessfully && tempFile.exists()) {
                tempFile.delete()
            }
        }

        val published = publishDownloadedTempFile(
            tempFile = tempFile,
            meta = meta,
            originalTrack = originalTrack,
            resolvedTrack = resolvedTrack,
            tagIdentity = tagIdentity
        )
        onProgress(100)
        return Result.success(
            DownloadedTrackResult(
                localTrack = published.first,
                displayPath = "${Environment.DIRECTORY_MUSIC}/$ENBEES_MUSIC_FOLDER/${published.third}",
                fileSizeBytes = published.second
            )
        )
    }

    /**
     * Fetch cover bytes for tagging/cache: revised official artwork first,
     * then the resolved track's art, then the YouTube thumbnail.
     */
    private suspend fun fetchCoverBytes(
        originalTrack: TrackEntity,
        resolvedTrack: TrackEntity
    ): ByteArray? {
        val ytId = OnlineStreamRepository.extractVideoIdFromUrl(originalTrack.stableId)
            ?: OnlineStreamRepository.extractVideoIdFromUrl(resolvedTrack.stableId)
        val candidateUrls = buildList {
            originalTrack.filePath.takeIf { it.startsWith("http", ignoreCase = true) }?.let { add(it) }
            resolvedTrack.filePath.takeIf { it.startsWith("http", ignoreCase = true) }?.let { add(it) }
            if (!ytId.isNullOrBlank()) {
                add("https://i.ytimg.com/vi/$ytId/hqdefault.jpg")
            }
        }.distinct()
        for (url in candidateUrls) {
            val downloaded = withTimeoutOrNull(3000L) { fetchBytes(url) }
            if (downloaded != null && downloaded.size in 256..8_000_000) return downloaded
        }
        val enrichedUrl = withTimeoutOrNull(2500L) {
            onlineStreamRepository.enrichOnlineTrackMetadata(originalTrack)?.artworkUrl
        }
        if (!enrichedUrl.isNullOrBlank()) {
            val downloaded = withTimeoutOrNull(3000L) { fetchBytes(enrichedUrl) }
            if (downloaded != null && downloaded.size in 256..8_000_000) return downloaded
        }
        return null
    }

    /**
     * Embed the revised identity into the downloaded temp file's own tags,
     * then publish it to Music/Enbees Music with the revised file name and
     * MediaStore fields. Tag embedding is best-effort and fail-safe: an
     * unsupported container (WebM/WAV/raw AAC) still publishes with the
     * revised name/metadata everywhere else.
     */
    private suspend fun publishDownloadedTempFile(
        tempFile: File,
        meta: AudioFileFormatMeta,
        originalTrack: TrackEntity,
        resolvedTrack: TrackEntity,
        tagIdentity: AudioTagIdentity
    ): Triple<TrackEntity, Long, String> {
        try {
            val coverBytes = fetchCoverBytes(originalTrack, resolvedTrack)
            val embedded = AudioTagWriter.embed(tempFile, meta.extension, tagIdentity, coverBytes)
            Log.i(
                TAG,
                "Tag embed .${meta.extension}: $embedded for " +
                    "${tagIdentity.artist} - ${tagIdentity.title}"
            )
            val cleanTitle = tagIdentity.title.ifBlank { "Enbees Track" }
            val cleanArtist = tagIdentity.artist
            val fileName = sanitizeFileName(cleanArtist, cleanTitle, meta.extension)
            val sink = createOutputDestination(
                fileName = fileName,
                title = cleanTitle,
                artist = cleanArtist,
                album = tagIdentity.album.ifBlank { ENBEES_MUSIC_FOLDER },
                mimeType = meta.mimeType,
                genre = tagIdentity.genre,
                year = tagIdentity.year
            )
            var copied = 0L
            var published = false
            try {
                sink.outputStream.use { out ->
                    tempFile.inputStream().use { input -> copied = input.copyTo(out) }
                }
                published = copied > 0L
            } finally {
                if (!published) sink.abort()
            }
            val savedTrack = sink.finalizeAndBuildTrack(
                originalTrack = originalTrack,
                resolvedTrack = resolvedTrack,
                cleanTitle = cleanTitle,
                cleanArtist = cleanArtist,
                meta = meta,
                bytesWritten = copied,
                genre = tagIdentity.genre
            )
            persistCoverArtForDownloadedTrack(originalTrack, resolvedTrack, savedTrack, coverBytes)
            return Triple(savedTrack, copied, fileName)
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
    }

    private suspend fun persistCoverArtForDownloadedTrack(
        originalTrack: TrackEntity,
        resolvedTrack: TrackEntity,
        savedTrack: TrackEntity,
        prefetchedArtBytes: ByteArray? = null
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

            var artBytes: ByteArray? = prefetchedArtBytes
            if (artBytes == null) {
                for (url in candidateUrls) {
                    val downloaded = withTimeoutOrNull(3000L) { fetchBytes(url) }
                    if (downloaded != null && downloaded.size in 256..8_000_000) {
                        artBytes = downloaded
                        break
                    }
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

    private fun ensureDownloadNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(DOWNLOAD_NOTIFICATION_CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    DOWNLOAD_NOTIFICATION_CHANNEL_ID,
                    "Unduhan Audio",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Progres unduhan lagu Enbees Music"
                    setSound(null, null)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun postDownloadProgressNotification(notificationId: Int, title: String, progressPct: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            val builder = NotificationCompat.Builder(context, DOWNLOAD_NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText("Mengunduh audio ($progressPct%)")
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setProgress(100, progressPct.coerceIn(0, 100), progressPct <= 1)
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        } catch (_: SecurityException) {
            // Permission revoked concurrently
        } catch (_: Throwable) {
            // Ignore notification errors on restricted OEM ROMs
        }
    }

    private fun cancelDownloadNotification(notificationId: Int) {
        try {
            NotificationManagerCompat.from(context).cancel(notificationId)
        } catch (_: Throwable) {
            // Ignore cancellation errors on restricted OEM ROMs
        }
    }

    private fun postDownloadFinishedNotification(
        notificationId: Int,
        title: String,
        success: Boolean,
        subtitle: String?
    ) {
        // Always cancel the ongoing progress notification first so MIUI/Android 13 never leaves a 100% bar stuck
        cancelDownloadNotification(notificationId)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            val icon = if (success) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error
            val statusTitle = if (success) "Unduhan Selesai: $title" else "Unduhan Gagal: $title"
            val builder = NotificationCompat.Builder(context, DOWNLOAD_NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(icon)
                .setContentTitle(statusTitle)
                .setContentText(subtitle?.takeIf { it.isNotBlank() } ?: if (success) "Tersimpan di Music/$ENBEES_MUSIC_FOLDER" else "Coba ulangi unduhan")
                .setAutoCancel(true)
                .setOngoing(false)
                .setOnlyAlertOnce(true)
                .setTimeoutAfter(if (success) 4_000L else 8_000L)
                .setProgress(0, 0, false)
            // Use a separate completion ID so OEM notification shades don't reuse the old ongoing progress flags
            val finishedId = notificationId + 500_000
            NotificationManagerCompat.from(context).notify(finishedId, builder.build())
        } catch (_: SecurityException) {
            // Permission revoked concurrently
        } catch (_: Throwable) {
            // Ignore notification errors on restricted OEM ROMs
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

    private suspend fun fetchBytesWithRetry(url: String): ByteArray? {
        for (attempt in 1..MAX_CHUNK_RETRIES) {
            currentCoroutineContext().ensureActive()
            val bytes = fetchBytes(url)
            if (bytes != null) return bytes
            if (attempt < MAX_CHUNK_RETRIES) delay(300L * attempt)
        }
        return null
    }

    private fun buildAuthorizedRequest(url: String, rangeHeader: String? = null): Request {
        val ua = StreamHeadersRegistry.getUserAgent(url).ifBlank { PLAYBACK_HTTP_USER_AGENT }
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("Accept", "*/*")
            .header("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7")
        if (!rangeHeader.isNullOrBlank()) {
            builder.header("Range", rangeHeader)
        }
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
            bytesWritten: Long,
            genre: String
        ): TrackEntity
    }

    private fun createOutputDestination(
        fileName: String,
        title: String,
        artist: String,
        album: String,
        mimeType: String,
        genre: String = "",
        year: Int = 0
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
                if (year > 0) put(MediaStore.Audio.Media.YEAR, year)
                if (genre.isNotBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    put(MediaStore.Audio.Media.GENRE, genre)
                }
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
                    bytesWritten: Long,
                    genre: String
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
                        genre = genre,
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
                    bytesWritten: Long,
                    genre: String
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
                        genre = genre,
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
        const val DOWNLOAD_CHUNK_SIZE_BYTES = 512L * 1024L
        const val MAX_CHUNK_RETRIES = 3
        const val DOWNLOAD_NOTIFICATION_CHANNEL_ID = "enbees_downloads"

        private val ILLEGAL_FILENAME_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F]+""")
        private val MULTISPACE = Regex("""\s+""")

        fun computeByteRangeChunks(
            totalBytes: Long,
            chunkSizeBytes: Long = DOWNLOAD_CHUNK_SIZE_BYTES
        ): List<LongRange> {
            if (totalBytes <= 0L || chunkSizeBytes <= 0L) return emptyList()
            val ranges = mutableListOf<LongRange>()
            var start = 0L
            while (start < totalBytes) {
                val end = minOf(start + chunkSizeBytes - 1L, totalBytes - 1L)
                ranges.add(start..end)
                start = end + 1L
            }
            return ranges
        }

        fun parseTotalBytesFromContentRange(header: String?): Long? {
            val clean = header?.trim().orEmpty()
            if (clean.isBlank()) return null
            val match = Regex("""bytes\s+\d+-\d+/(\d+)""", RegexOption.IGNORE_CASE).find(clean)
            return match?.groupValues?.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L }
        }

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
                ct.contains("webm") || trackMime.contains("webm") || urlNoQuery.endsWith(".webm") ->
                    // YouTube home streams are Opus in a WebM
                    // container. MediaStore's audio collection
                    // rejects the audio/webm MIME type outright
                    // ("Download failed: Unsupported MIME type
                    // audio/webm", 2026-12-31), so publish the
                    // same bytes as .opus/audio-opus, which
                    // MediaStore accepts and players sniff fine.
                    AudioFileFormatMeta("opus", "audio/opus", "OPUS")
                ct.contains("opus") || urlNoQuery.endsWith(".opus") ->
                    AudioFileFormatMeta("opus", "audio/opus", "OPUS")
                ct.contains("ogg") || urlNoQuery.endsWith(".ogg") || label == "OGG" ->
                    AudioFileFormatMeta("ogg", "audio/ogg", "OGG")
                ct.contains("mp4") || ct.contains("m4a") || ct.contains("aac") ||
                    trackMime.contains("mp4") ||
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
