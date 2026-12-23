package com.example.player.youtube

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.example.player.StreamHeadersRegistry
import okhttp3.OkHttpClient
import java.io.IOException

/**
 * Media3 [HttpDataSource] wrapper around [OkHttpDataSource] for YouTube `googlevideo.com` streams:
 * 1. Matches `c` & `cver` headers dynamically via [PlayerClientMatcher] (never sending `Origin`/`Referer`
 *    or web cookies on native client URLs).
 * 2. Enforces bounded HTTP `Range` chunking (512 KB for `ANDROID_VR` / `TVHTML5_SIMPLY*`, 1 MB for other
 *    `googlevideo.com` streams) and transparently chains consecutive chunks until EOF / `contentLength`.
 */
@OptIn(UnstableApi::class)
class YouTubeMediaDataSource internal constructor(
    private val upstream: HttpDataSource
) : HttpDataSource {

    constructor(okHttpClient: OkHttpClient = SharedYouTubeHttpClient.instance) : this(
        OkHttpDataSource.Factory(okHttpClient).createDataSource()
    )

    class Factory(
        private val okHttpClient: OkHttpClient = SharedYouTubeHttpClient.instance
    ) : HttpDataSource.Factory {
        private val defaultRequestProperties = HttpDataSource.RequestProperties()

        override fun createDataSource(): YouTubeMediaDataSource {
            val upstreamFactory = OkHttpDataSource.Factory(okHttpClient)
            val snapshot = defaultRequestProperties.snapshot
            if (snapshot.isNotEmpty()) {
                upstreamFactory.setDefaultRequestProperties(snapshot)
            }
            return YouTubeMediaDataSource(upstreamFactory.createDataSource())
        }

        override fun setDefaultRequestProperties(
            defaultRequestProperties: Map<String, String>
        ): HttpDataSource.Factory {
            this.defaultRequestProperties.clearAndSet(defaultRequestProperties)
            return this
        }
    }

    private var baseDataSpec: DataSpec? = null
    private var activeProfile: PlayerClientProfile? = null
    private var isGoogleVideoStream: Boolean = false
    private var chunkedMode: Boolean = false
    private var chunkLimitBytes: Long = Long.MAX_VALUE
    private var currentPosition: Long = 0L
    private var bytesRemainingToDeliver: Long = C.LENGTH_UNSET.toLong()
    private var bytesReadInCurrentChunk: Long = 0L
    private var lastRequestedChunkLength: Long = 0L
    private var upstreamOpened: Boolean = false

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun setRequestProperty(name: String, value: String) {
        upstream.setRequestProperty(name, value)
    }

    override fun clearRequestProperty(name: String) {
        upstream.clearRequestProperty(name)
    }

    override fun clearAllRequestProperties() {
        upstream.clearAllRequestProperties()
    }

    override fun getResponseCode(): Int = upstream.responseCode

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        val url = dataSpec.uri.toString()
        baseDataSpec = dataSpec
        isGoogleVideoStream = PlayerClientMatcher.isGoogleVideoUrl(url)

        if (!isGoogleVideoStream) {
            chunkedMode = false
            activeProfile = null
            chunkLimitBytes = Long.MAX_VALUE
            applyNonGoogleVideoHeaders(url, dataSpec)
            val openedLength = upstream.open(dataSpec)
            upstreamOpened = true
            return openedLength
        }

        val profile = PlayerClientMatcher.forStreamUrl(url)
        activeProfile = profile
        chunkLimitBytes = PlayerClientMatcher.rangeBytesFor(url)
        currentPosition = dataSpec.position.coerceAtLeast(0L)

        val requestedLength = dataSpec.length
        val needsChunking = chunkLimitBytes < Long.MAX_VALUE &&
            (requestedLength == C.LENGTH_UNSET.toLong() || requestedLength > chunkLimitBytes)

        if (!needsChunking) {
            chunkedMode = false
            applyGoogleVideoProfileHeaders(profile)
            val sanitizedSpec = sanitizeDataSpecForProfile(dataSpec, profile, currentPosition, requestedLength)
            val openedLength = upstream.open(sanitizedSpec)
            upstreamOpened = true
            return openedLength
        }

        val firstChunkLength = if (requestedLength != C.LENGTH_UNSET.toLong()) {
            minOf(chunkLimitBytes, requestedLength)
        } else {
            chunkLimitBytes
        }

        val firstChunkSpec = sanitizeDataSpecForProfile(dataSpec, profile, currentPosition, firstChunkLength)
        applyGoogleVideoProfileHeaders(profile)
        val firstOpenedLength = upstream.open(firstChunkSpec)
        upstreamOpened = true
        bytesReadInCurrentChunk = 0L
        lastRequestedChunkLength = firstChunkLength

        val headers = upstream.responseHeaders
        val contentRange = parseContentRange(headers)
        val serverIgnoredRange = contentRange == null &&
            (firstOpenedLength == C.LENGTH_UNSET.toLong() || firstOpenedLength > firstChunkLength)

        if (serverIgnoredRange) {
            chunkedMode = false
            return firstOpenedLength
        }

        chunkedMode = true
        val totalResourceLength = contentRange?.totalLength
        bytesRemainingToDeliver = when {
            requestedLength != C.LENGTH_UNSET.toLong() -> {
                if (totalResourceLength != null) {
                    minOf(requestedLength, (totalResourceLength - currentPosition).coerceAtLeast(0L))
                } else {
                    requestedLength
                }
            }
            totalResourceLength != null -> {
                (totalResourceLength - currentPosition).coerceAtLeast(0L)
            }
            firstOpenedLength != C.LENGTH_UNSET.toLong() && firstOpenedLength < firstChunkLength -> {
                firstOpenedLength
            }
            else -> C.LENGTH_UNSET.toLong()
        }
        return bytesRemainingToDeliver
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (!chunkedMode) {
            return upstream.read(buffer, offset, length)
        }
        if (bytesRemainingToDeliver == 0L) {
            return C.RESULT_END_OF_INPUT
        }

        while (true) {
            val maxToRead = if (bytesRemainingToDeliver != C.LENGTH_UNSET.toLong()) {
                minOf(length.toLong(), bytesRemainingToDeliver).toInt()
            } else {
                length
            }
            if (maxToRead <= 0) return C.RESULT_END_OF_INPUT

            val bytesRead = upstream.read(buffer, offset, maxToRead)
            if (bytesRead > 0) {
                currentPosition += bytesRead
                bytesReadInCurrentChunk += bytesRead
                if (bytesRemainingToDeliver != C.LENGTH_UNSET.toLong()) {
                    bytesRemainingToDeliver = (bytesRemainingToDeliver - bytesRead).coerceAtLeast(0L)
                }
                return bytesRead
            }

            // Current chunk hit EOF; close it cleanly before chaining to the next Range chunk.
            closeUpstreamSafely()

            if (bytesRemainingToDeliver == 0L) {
                return C.RESULT_END_OF_INPUT
            }
            if (bytesRemainingToDeliver == C.LENGTH_UNSET.toLong() &&
                bytesReadInCurrentChunk < lastRequestedChunkLength
            ) {
                bytesRemainingToDeliver = 0L
                return C.RESULT_END_OF_INPUT
            }
            if (bytesReadInCurrentChunk == 0L) {
                bytesRemainingToDeliver = 0L
                return C.RESULT_END_OF_INPUT
            }

            val nextSpecBase = baseDataSpec ?: return C.RESULT_END_OF_INPUT
            val profile = activeProfile ?: PlayerClientMatcher.forStreamUrl(nextSpecBase.uri.toString())
            val nextChunkLength = if (bytesRemainingToDeliver != C.LENGTH_UNSET.toLong()) {
                minOf(chunkLimitBytes, bytesRemainingToDeliver)
            } else {
                chunkLimitBytes
            }
            if (nextChunkLength <= 0L) {
                bytesRemainingToDeliver = 0L
                return C.RESULT_END_OF_INPUT
            }

            val nextChunkSpec = sanitizeDataSpecForProfile(
                base = nextSpecBase,
                profile = profile,
                position = currentPosition,
                length = nextChunkLength
            )
            applyGoogleVideoProfileHeaders(profile)
            val openedNext = try {
                upstream.open(nextChunkSpec).also { upstreamOpened = true }
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                if (e.responseCode == 416 && bytesRemainingToDeliver == C.LENGTH_UNSET.toLong()) {
                    bytesRemainingToDeliver = 0L
                    return C.RESULT_END_OF_INPUT
                }
                throw e
            }

            bytesReadInCurrentChunk = 0L
            lastRequestedChunkLength = nextChunkLength

            val nextRange = parseContentRange(upstream.responseHeaders)
            if (bytesRemainingToDeliver == C.LENGTH_UNSET.toLong() && nextRange?.totalLength != null) {
                bytesRemainingToDeliver = (nextRange.totalLength - currentPosition).coerceAtLeast(0L)
            }
            if (openedNext == 0L || bytesRemainingToDeliver == 0L) {
                closeUpstreamSafely()
                return C.RESULT_END_OF_INPUT
            }
        }
    }

    @Throws(IOException::class)
    override fun close() {
        baseDataSpec = null
        activeProfile = null
        isGoogleVideoStream = false
        chunkedMode = false
        chunkLimitBytes = Long.MAX_VALUE
        bytesRemainingToDeliver = C.LENGTH_UNSET.toLong()
        bytesReadInCurrentChunk = 0L
        lastRequestedChunkLength = 0L
        closeUpstreamSafely()
    }

    private fun closeUpstreamSafely() {
        if (upstreamOpened) {
            upstreamOpened = false
            upstream.close()
        }
    }

    private fun applyGoogleVideoProfileHeaders(profile: PlayerClientProfile) {
        upstream.clearAllRequestProperties()
        profile.mediaHeaders().forEach { (key, value) ->
            upstream.setRequestProperty(key, value)
        }
    }

    private fun applyNonGoogleVideoHeaders(url: String, dataSpec: DataSpec) {
        upstream.clearAllRequestProperties()
        val existingKeys = dataSpec.httpRequestHeaders.keys.map { it.lowercase() }.toSet()
        if ("user-agent" !in existingKeys) {
            upstream.setRequestProperty("User-Agent", StreamHeadersRegistry.getUserAgent(url))
        }
        if ("referer" !in existingKeys) {
            StreamHeadersRegistry.getReferer(url)?.let { upstream.setRequestProperty("Referer", it) }
        }
        if ("origin" !in existingKeys) {
            StreamHeadersRegistry.getOrigin(url)?.let { upstream.setRequestProperty("Origin", it) }
        }
        if ("cookie" !in existingKeys) {
            StreamHeadersRegistry.getCookie(url)?.let { upstream.setRequestProperty("Cookie", it) }
        }
    }

    private fun sanitizeDataSpecForProfile(
        base: DataSpec,
        profile: PlayerClientProfile,
        position: Long,
        length: Long
    ): DataSpec {
        val filteredHeaders = buildMap<String, String> {
            base.httpRequestHeaders.forEach { (key, value) ->
                val lower = key.lowercase()
                if (lower == "cookie" || lower == "authorization") return@forEach
                if (profile.isNative && (lower == "origin" || lower == "referer")) return@forEach
                if (lower == "user-agent" || lower == "origin" || lower == "referer") return@forEach
                put(key, value)
            }
            putAll(profile.mediaHeaders())
        }
        return base.buildUpon()
            .setPosition(position)
            .setLength(length)
            .setHttpRequestHeaders(filteredHeaders)
            .build()
    }

    internal data class ContentRangeInfo(
        val start: Long,
        val end: Long,
        val totalLength: Long?
    )

    companion object {
        private val CONTENT_RANGE_REGEX = Regex(
            """bytes\s+(\d+)-(\d+)/(\d+|\*)""",
            RegexOption.IGNORE_CASE
        )

        internal fun parseContentRange(headers: Map<String, List<String>>): ContentRangeInfo? {
            val raw = headers.entries
                .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
                ?.value
                ?.firstOrNull()
                ?.trim()
                ?: return null
            val match = CONTENT_RANGE_REGEX.find(raw) ?: return null
            val start = match.groupValues[1].toLongOrNull() ?: return null
            val end = match.groupValues[2].toLongOrNull() ?: return null
            val total = match.groupValues[3].takeIf { it != "*" }?.toLongOrNull()
            return ContentRangeInfo(start = start, end = end, totalLength = total)
        }
    }
}
