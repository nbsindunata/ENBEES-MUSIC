package com.example.player.youtube

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.example.player.StreamHeadersRegistry
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.IOException

/**
 * Media3 [HttpDataSource] that wraps [OkHttpDataSource] for anti-throttle YouTube `googlevideo.com`
 * playback:
 * 1. Resolves exact client headers (`User-Agent`, plus `Origin`/`Referer` strictly for browser clients)
 *    via [StreamResolver.mediaHeadersFor] / [PlayerClient.forStreamUrl].
 * 2. Strips `Cookie` and `Authorization` on all `googlevideo.com` requests (and strips `Origin`/`Referer`
 *    on native client URLs).
 * 3. Enforces bounded HTTP `Range` chunking via [PlayerClient.rangeBytesFor] (512 KB for `ANDROID_VR`
 *    and `TVHTML5_SIMPLY*`, 1 MB for other `googlevideo.com` URLs) and chains consecutive chunks seamlessly.
 * 4. Reports HTTP 403/404/410 rejections on `googlevideo.com` URLs to [onPlaybackRefused].
 */
@OptIn(UnstableApi::class)
class ChunkedDataSource internal constructor(
    private val upstream: HttpDataSource,
    private val headersProvider: (String) -> Map<String, String> = { url -> PlayerClient.forStreamUrl(url).mediaHeaders() },
    private val onPlaybackRefused: (url: String, responseCode: Int) -> Unit = { _, _ -> }
) : HttpDataSource {

    constructor(
        okHttpClient: OkHttpClient = SharedYouTubeHttpClient.instance,
        streamResolver: StreamResolver? = null
    ) : this(
        upstream = OkHttpDataSource.Factory(okHttpClient).createDataSource(),
        headersProvider = { url ->
            streamResolver?.mediaHeadersFor(url) ?: PlayerClient.forStreamUrl(url).mediaHeaders()
        },
        onPlaybackRefused = { url, code ->
            streamResolver?.onPlaybackRefused(url, code)
        }
    )

    class Factory(
        private val okHttpClient: OkHttpClient = SharedYouTubeHttpClient.instance,
        private val streamResolver: StreamResolver? = null
    ) : HttpDataSource.Factory {
        private val defaultRequestProperties = HttpDataSource.RequestProperties()

        override fun createDataSource(): ChunkedDataSource {
            val upstreamFactory = OkHttpDataSource.Factory(okHttpClient)
            val snapshot = defaultRequestProperties.snapshot
            if (snapshot.isNotEmpty()) {
                upstreamFactory.setDefaultRequestProperties(snapshot)
            }
            return ChunkedDataSource(
                upstream = upstreamFactory.createDataSource(),
                headersProvider = { url ->
                    streamResolver?.mediaHeadersFor(url) ?: PlayerClient.forStreamUrl(url).mediaHeaders()
                },
                onPlaybackRefused = { url, code ->
                    streamResolver?.onPlaybackRefused(url, code)
                }
            )
        }

        override fun setDefaultRequestProperties(
            defaultRequestProperties: Map<String, String>
        ): HttpDataSource.Factory {
            this.defaultRequestProperties.clearAndSet(defaultRequestProperties)
            return this
        }
    }

    private var baseDataSpec: DataSpec? = null
    private var activeProfile: PlayerClientIdentity? = null
    private var activeUrl: String = ""
    private var activeResolvedHeaders: Map<String, String> = emptyMap()
    private var isGoogleVideoStream: Boolean = false
    private var chunkedMode: Boolean = false
    private var chunkLimitBytes: Long = Long.MAX_VALUE
    private var currentPosition: Long = 0L
    private var bytesRemainingToDeliver: Long = C.LENGTH_UNSET.toLong()
    private var knownTotalLength: Long? = null
    private var bytesReadInCurrentChunk: Long = 0L
    private var lastRequestedChunkLength: Long = 0L
    private var emptyRangeRetries: Int = 0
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
        activeUrl = url
        isGoogleVideoStream = PlayerClient.isGoogleVideoUrl(url)

        if (!isGoogleVideoStream) {
            chunkedMode = false
            activeProfile = null
            activeResolvedHeaders = emptyMap()
            chunkLimitBytes = Long.MAX_VALUE
            applyNonGoogleVideoHeaders(url, dataSpec)
            val openedLength = upstream.open(dataSpec)
            upstreamOpened = true
            return openedLength
        }

        val profile = PlayerClient.forStreamUrl(url)
        val resolvedHeaders = sanitizeGoogleVideoHeaders(profile, headersProvider(url))
        activeProfile = profile
        activeResolvedHeaders = resolvedHeaders
        chunkLimitBytes = PlayerClient.rangeBytesFor(url)
        currentPosition = dataSpec.position.coerceAtLeast(0L)

        val requestedLength = dataSpec.length
        val needsChunking = chunkLimitBytes < Long.MAX_VALUE &&
            (requestedLength == C.LENGTH_UNSET.toLong() || requestedLength > chunkLimitBytes)

        if (!needsChunking) {
            chunkedMode = false
            applyGoogleVideoHeaders(resolvedHeaders)
            val sanitizedSpec = sanitizeDataSpecForProfile(dataSpec, profile, resolvedHeaders, currentPosition, requestedLength)
            val openedLength = openWithRefusalCheck(url, sanitizedSpec)
            upstreamOpened = true
            return openedLength
        }

        val firstChunkLength = if (requestedLength != C.LENGTH_UNSET.toLong()) {
            minOf(chunkLimitBytes, requestedLength)
        } else {
            chunkLimitBytes
        }

        val firstChunkSpec = sanitizeDataSpecForProfile(dataSpec, profile, resolvedHeaders, currentPosition, firstChunkLength)
        applyGoogleVideoHeaders(resolvedHeaders)
        val firstOpenedLength = openWithRefusalCheck(url, firstChunkSpec)
        upstreamOpened = true
        bytesReadInCurrentChunk = 0L
        lastRequestedChunkLength = firstChunkLength
        emptyRangeRetries = 0

        val contentRange = YouTubeMediaDataSource.parseContentRange(upstream.responseHeaders)
        val clenTotal = parseClenParam(url)
        val serverIgnoredRange = contentRange == null &&
            (firstOpenedLength == C.LENGTH_UNSET.toLong() || firstOpenedLength > firstChunkLength)

        if (serverIgnoredRange) {
            chunkedMode = false
            knownTotalLength = clenTotal
            return firstOpenedLength
        }

        chunkedMode = true
        val totalResourceLength = contentRange?.totalLength ?: clenTotal
        knownTotalLength = totalResourceLength
        bytesRemainingToDeliver = when {
            requestedLength != C.LENGTH_UNSET.toLong() -> {
                if (totalResourceLength != null) {
                    minOf(requestedLength, (totalResourceLength - currentPosition).coerceAtLeast(0L))
                } else {
                    requestedLength
                }
            }
            totalResourceLength != null -> (totalResourceLength - currentPosition).coerceAtLeast(0L)
            firstOpenedLength != C.LENGTH_UNSET.toLong() && firstOpenedLength < firstChunkLength -> firstOpenedLength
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
                emptyRangeRetries = 0
                if (bytesRemainingToDeliver != C.LENGTH_UNSET.toLong()) {
                    bytesRemainingToDeliver = (bytesRemainingToDeliver - bytesRead).coerceAtLeast(0L)
                }
                return bytesRead
            }

            closeUpstreamSafely()

            if (bytesRemainingToDeliver == 0L) {
                return C.RESULT_END_OF_INPUT
            }
            if (bytesRemainingToDeliver == C.LENGTH_UNSET.toLong() &&
                knownTotalLength == null &&
                bytesReadInCurrentChunk > 0L &&
                bytesReadInCurrentChunk < lastRequestedChunkLength
            ) {
                bytesRemainingToDeliver = 0L
                return C.RESULT_END_OF_INPUT
            }
            if (bytesReadInCurrentChunk == 0L) {
                emptyRangeRetries++
                if (emptyRangeRetries > MAX_EMPTY_RANGES) {
                    // Data is still owed but the server keeps returning
                    // empty ranges: surface an error so playback recovery
                    // or healing can act, instead of silently truncating
                    // the song as if it had ended.
                    throw IOException(
                        "Empty range at $currentPosition with " +
                            "$bytesRemainingToDeliver bytes remaining"
                    )
                }
            }

            val nextSpecBase = baseDataSpec ?: return C.RESULT_END_OF_INPUT
            val profile = activeProfile ?: PlayerClient.forStreamUrl(activeUrl)
            val resolvedHeaders = activeResolvedHeaders.ifEmpty { sanitizeGoogleVideoHeaders(profile, headersProvider(activeUrl)) }

            while (true) {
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
                    resolvedHeaders = resolvedHeaders,
                    position = currentPosition,
                    length = nextChunkLength
                )
                applyGoogleVideoHeaders(resolvedHeaders)
                val openedNext = try {
                    openWithRefusalCheck(activeUrl, nextChunkSpec).also { upstreamOpened = true }
                } catch (e: HttpDataSource.InvalidResponseCodeException) {
                    if (e.responseCode == 416 && bytesRemainingToDeliver == C.LENGTH_UNSET.toLong()) {
                        bytesRemainingToDeliver = 0L
                        return C.RESULT_END_OF_INPUT
                    }
                    throw e
                }

                bytesReadInCurrentChunk = 0L
                lastRequestedChunkLength = nextChunkLength

                val nextRange = YouTubeMediaDataSource.parseContentRange(upstream.responseHeaders)
                val nextTotal = nextRange?.totalLength ?: knownTotalLength
                if (nextTotal != null) {
                    knownTotalLength = nextTotal
                    if (bytesRemainingToDeliver == C.LENGTH_UNSET.toLong()) {
                        bytesRemainingToDeliver = (nextTotal - currentPosition).coerceAtLeast(0L)
                    }
                }
                if (bytesRemainingToDeliver == 0L) {
                    closeUpstreamSafely()
                    return C.RESULT_END_OF_INPUT
                }
                if (openedNext == 0L) {
                    closeUpstreamSafely()
                    emptyRangeRetries++
                    if (emptyRangeRetries > MAX_EMPTY_RANGES) {
                        throw IOException(
                            "Empty range at $currentPosition with " +
                                "$bytesRemainingToDeliver bytes remaining"
                        )
                    }
                    continue
                }
                break
            }
        }
    }

    @Throws(IOException::class)
    override fun close() {
        baseDataSpec = null
        activeProfile = null
        activeUrl = ""
        activeResolvedHeaders = emptyMap()
        isGoogleVideoStream = false
        chunkedMode = false
        chunkLimitBytes = Long.MAX_VALUE
        bytesRemainingToDeliver = C.LENGTH_UNSET.toLong()
        knownTotalLength = null
        bytesReadInCurrentChunk = 0L
        lastRequestedChunkLength = 0L
        emptyRangeRetries = 0
        closeUpstreamSafely()
    }

    @Throws(IOException::class)
    private fun openWithRefusalCheck(url: String, dataSpec: DataSpec): Long {
        return try {
            upstream.open(dataSpec)
        } catch (e: HttpDataSource.InvalidResponseCodeException) {
            if (e.responseCode in REFUSED_HTTP_CODES) {
                runCatching { onPlaybackRefused(url, e.responseCode) }
            }
            throw e
        }
    }

    private fun closeUpstreamSafely() {
        if (upstreamOpened) {
            upstreamOpened = false
            upstream.close()
        }
    }

    private fun applyGoogleVideoHeaders(headers: Map<String, String>) {
        upstream.clearAllRequestProperties()
        headers.forEach { (key, value) ->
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

    private fun sanitizeGoogleVideoHeaders(
        profile: PlayerClientIdentity,
        rawHeaders: Map<String, String>
    ): Map<String, String> = buildMap {
        putAll(profile.mediaHeaders())
        rawHeaders.forEach { (key, value) ->
            val lower = key.lowercase()
            if (lower == "cookie" || lower == "authorization" || lower == "range") return@forEach
            if (profile.isNative && (lower == "origin" || lower == "referer")) return@forEach
            if (value.isNotBlank()) put(key, value)
        }
    }

    private fun sanitizeDataSpecForProfile(
        base: DataSpec,
        profile: PlayerClientIdentity,
        resolvedHeaders: Map<String, String>,
        position: Long,
        length: Long
    ): DataSpec {
        val filteredHeaders = buildMap {
            base.httpRequestHeaders.forEach { (key, value) ->
                val lower = key.lowercase()
                if (lower == "cookie" || lower == "authorization") return@forEach
                if (profile.isNative && (lower == "origin" || lower == "referer")) return@forEach
                if (lower == "user-agent" || lower == "origin" || lower == "referer") return@forEach
                put(key, value)
            }
            putAll(resolvedHeaders)
        }
        return base.buildUpon()
            .setPosition(position)
            .setLength(length)
            .setHttpRequestHeaders(filteredHeaders)
            .build()
    }

    companion object {
        const val MAX_EMPTY_RANGES = 3
        internal val REFUSED_HTTP_CODES = setOf(403, 404, 410)

        internal fun parseClenParam(url: String): Long? {
            return url.toHttpUrlOrNull()
                ?.queryParameter("clen")
                ?.toLongOrNull()
                ?.takeIf { it > 0L }
        }
    }
}
