package com.example

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import com.example.data.local.TrackEntity
import com.example.data.online.OnlineTrackDownloader
import com.example.player.AudioEngineBridge
import com.example.player.AudioPlayerManager
import com.example.player.youtube.ChunkedDataSource
import com.example.player.youtube.PermanentlyUnplayableException
import com.example.player.youtube.PlayerClient
import com.example.player.youtube.ResolvingDataSource
import com.example.player.youtube.StreamResolver
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OpsiBYouTubeStackTest {

    private class FakeHttpDataSource(
        private val fullPayload: ByteArray = ByteArray(0),
        private val failWithHttpCode: Int? = null
    ) : HttpDataSource {
        data class OpenedChunk(val position: Long, val length: Long, val headers: Map<String, String>)

        val openedChunks = mutableListOf<OpenedChunk>()
        private val props = mutableMapOf<String, String>()
        private var start = 0L
        private var endExclusive = 0L
        private var cursor = 0L
        private var openedUri: Uri? = null

        override fun addTransferListener(transferListener: TransferListener) = Unit
        override fun setRequestProperty(name: String, value: String) { props[name] = value }
        override fun clearRequestProperty(name: String) { props.remove(name) }
        override fun clearAllRequestProperties() { props.clear() }
        override fun getResponseCode(): Int = failWithHttpCode ?: 206
        override fun getUri(): Uri? = openedUri
        override fun getResponseHeaders(): Map<String, List<String>> {
            val endInc = (endExclusive - 1L).coerceAtLeast(start)
            return mapOf("Content-Range" to listOf("bytes $start-$endInc/${fullPayload.size}"))
        }

        override fun open(dataSpec: DataSpec): Long {
            if (failWithHttpCode != null) {
                throw HttpDataSource.InvalidResponseCodeException(
                    failWithHttpCode,
                    "Refused",
                    null,
                    emptyMap(),
                    dataSpec,
                    ByteArray(0)
                )
            }
            val s = dataSpec.position.coerceAtLeast(0L)
            val e = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                minOf(fullPayload.size.toLong(), s + dataSpec.length)
            } else {
                fullPayload.size.toLong()
            }
            openedUri = dataSpec.uri
            start = s
            endExclusive = e
            cursor = s
            val merged = props.toMutableMap().apply { putAll(dataSpec.httpRequestHeaders) }
            openedChunks.add(OpenedChunk(s, dataSpec.length, merged))
            return (e - s).coerceAtLeast(0L)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            val remaining = (endExclusive - cursor).toInt()
            if (remaining <= 0) return C.RESULT_END_OF_INPUT
            val n = minOf(length, remaining)
            System.arraycopy(fullPayload, cursor.toInt(), buffer, offset, n)
            cursor += n
            return n
        }

        override fun close() = Unit
    }

    @Test
    fun playerClient_matchesAllProfilesChrome141VisionOs102AndRangeLimits() {
        val ios = PlayerClient.forStreamUrl("https://rr1---sn.googlevideo.com/videoplayback?c=IOS&cver=21.26.4")
        assertEquals("IOS", ios.clientName)
        assertEquals("21.26.4", ios.clientVersion)
        assertTrue(ios.isNative)
        assertFalse(ios.mediaHeaders().containsKey("Origin"))

        val iosRecent = PlayerClient.forStreamUrl("https://rr1---sn.googlevideo.com/videoplayback?c=IOS&cver=21.29.1")
        assertEquals("21.29.1", iosRecent.clientVersion)

        val vr = PlayerClient.forStreamUrl("https://rr1---sn.googlevideo.com/videoplayback?c=ANDROID_VR&cver=1.65.10")
        assertEquals("1.65.10", vr.clientVersion)
        assertTrue(vr.isNative)
        assertEquals(512L * 1024L, PlayerClient.rangeBytesFor("https://rr1---sn.googlevideo.com/videoplayback?c=ANDROID_VR&cver=1.65.10"))

        val vrLegacy = PlayerClient.forStreamUrl("https://rr1---sn.googlevideo.com/videoplayback?c=ANDROID_VR&cver=1.43.32")
        assertEquals("1.43.32", vrLegacy.clientVersion)

        val tvSimply = "https://rr1---sn.googlevideo.com/videoplayback?c=TVHTML5_SIMPLY_EMBEDDED_PLAYER"
        assertEquals(512L * 1024L, PlayerClient.rangeBytesFor(tvSimply))

        val tv = PlayerClient.forStreamUrl("https://rr1---sn.googlevideo.com/videoplayback?c=TVHTML5&cver=7.20260707.07.00")
        assertEquals("7.20260707.07.00", tv.clientVersion)
        assertEquals("https://www.youtube.com", tv.origin)
        assertEquals("https://www.youtube.com/", tv.referer)

        val vision = PlayerClient.forStreamUrl("https://rr1---sn.googlevideo.com/videoplayback?c=VISIONOS")
        assertEquals("VISIONOS", vision.clientName)
        assertEquals("1.02", vision.clientVersion)
        assertTrue(vision.isNative)
        assertEquals(
            YoutubeParsingHelper.getVisionOsUserAgent(NewPipe.getPreferredLocalization()),
            vision.userAgent
        )

        val webRemix = PlayerClient.forStreamUrl("https://rr1---sn.googlevideo.com/videoplayback?c=WEB_REMIX&cver=1.20260707.12.00")
        assertEquals(PlayerClient.CHROME_141_UA, webRemix.userAgent)
        assertEquals("https://music.youtube.com", webRemix.origin)
        assertEquals("https://music.youtube.com/", webRemix.referer)

        val web = PlayerClient.forStreamUrl("https://rr1---sn.googlevideo.com/videoplayback?c=WEB&cver=2.20260708.00.00")
        assertEquals(PlayerClient.CHROME_141_UA, web.userAgent)
        assertEquals("https://www.youtube.com", web.origin)

        val mweb = PlayerClient.forStreamUrl("https://rr1---sn.googlevideo.com/videoplayback?c=MWEB&cver=2.20260708.00.00")
        assertEquals(PlayerClient.CHROME_141_UA, mweb.userAgent)
        assertEquals("https://www.youtube.com", mweb.origin)

        val fallback = PlayerClient.forStreamUrl("https://example.com/audio.m4a")
        assertEquals("IOS", fallback.clientName)
        assertEquals(Long.MAX_VALUE, PlayerClient.rangeBytesFor("https://example.com/audio.m4a"))
        assertEquals(1024L * 1024L, PlayerClient.rangeBytesFor("https://rr1---sn.googlevideo.com/videoplayback?c=IOS"))
    }

    @Test
    fun streamResolver_probeRangeLiveDetectionPermanentFailuresAndNextJson() {
        val largeClen = (2L * 1024L * 1024L).toString()
        val largeUrl = "https://rr1---sn.googlevideo.com/videoplayback?c=IOS&clen=$largeClen"
        assertEquals("bytes=${1024L * 1024L}-${1024L * 1024L + 16L * 1024L - 1L}", StreamResolver.buildProbeRangeHeader(largeUrl))

        val smallUrl = "https://rr1---sn.googlevideo.com/videoplayback?c=ANDROID_VR&clen=50000"
        assertEquals("bytes=0-${16L * 1024L - 1L}", StreamResolver.buildProbeRangeHeader(smallUrl))

        val nonGvUrl = "https://cdn.example.com/stream.m4a?clen=$largeClen"
        assertEquals("bytes=${1024L * 1024L}-${1024L * 1024L + 16L * 1024L - 1L}", StreamResolver.buildProbeRangeHeader(nonGvUrl))

        assertTrue(StreamResolver.isLiveStreamUrl("https://rr1---sn.googlevideo.com/videoplayback?live=1"))
        assertTrue(StreamResolver.isLiveStreamUrl("https://rr1---sn.googlevideo.com/videoplayback?source=yt_live_broadcast"))
        assertFalse(StreamResolver.isLiveStreamUrl("https://rr1---sn.googlevideo.com/videoplayback?source=youtube"))

        assertTrue(StreamResolver.isPermanentFailure(PermanentlyUnplayableException("blocked")))
        assertTrue(StreamResolver.isPermanentFailure(AgeRestrictedContentException("age")))
        assertTrue(StreamResolver.isPermanentFailure(GeographicRestrictionException("geo")))
        assertTrue(StreamResolver.isPermanentFailure(PaidContentException("paid")))
        assertTrue(StreamResolver.isPermanentFailure(PrivateContentException("private")))
        assertFalse(StreamResolver.isPermanentFailure(IOException("transient timeout")))

        assertTrue(StreamResolver.EMPTY_NEXT_RESPONSE_JSON.length >= 50)
    }

    @Test
    fun chunkedDataSource_chunks512KbStripsCookiesAndReportsRefused403() {
        val totalSize = 1_100 * 1024
        val payload = ByteArray(totalSize) { idx -> (idx * 17 + 3).toByte() }
        val upstream = FakeHttpDataSource(payload)
        val ds = ChunkedDataSource(
            upstream = upstream,
            headersProvider = { mapOf("User-Agent" to PlayerClient.ANDROID_VR.userAgent, "Cookie" to "SID=leak", "Origin" to "https://www.youtube.com") }
        )
        val url = "https://rr1---sn.googlevideo.com/videoplayback?c=ANDROID_VR&cver=1.65.10"
        val spec = DataSpec.Builder()
            .setUri(Uri.parse(url))
            .setPosition(0L)
            .setLength(C.LENGTH_UNSET.toLong())
            .setHttpRequestHeaders(mapOf("Cookie" to "SID=secret", "Authorization" to "Bearer bad"))
            .build()

        assertEquals(totalSize.toLong(), ds.open(spec))
        val out = ByteArray(totalSize)
        var off = 0
        val buf = ByteArray(32 * 1024)
        while (true) {
            val r = ds.read(buf, 0, buf.size)
            if (r == C.RESULT_END_OF_INPUT) break
            System.arraycopy(buf, 0, out, off, r)
            off += r
        }
        ds.close()

        assertArrayEquals(payload, out)
        assertEquals(3, upstream.openedChunks.size)
        assertEquals(512L * 1024L, upstream.openedChunks[0].length)
        upstream.openedChunks.forEach { chunk ->
            assertFalse(chunk.headers.keys.any { it.equals("Cookie", ignoreCase = true) })
            assertFalse(chunk.headers.keys.any { it.equals("Authorization", ignoreCase = true) })
            assertFalse(chunk.headers.keys.any { it.equals("Origin", ignoreCase = true) })
            assertFalse(chunk.headers.keys.any { it.equals("Referer", ignoreCase = true) })
        }

        // Verify 403 refusal callback
        var refusedUrl: String? = null
        var refusedCode = -1
        val failingDs = ChunkedDataSource(
            upstream = FakeHttpDataSource(failWithHttpCode = 403),
            onPlaybackRefused = { u, c ->
                refusedUrl = u
                refusedCode = c
            }
        )
        var threw = false
        try {
            failingDs.open(spec)
        } catch (_: HttpDataSource.InvalidResponseCodeException) {
            threw = true
        }
        assertTrue(threw)
        assertEquals(url, refusedUrl)
        assertEquals(403, refusedCode)
    }

    @Test
    fun resolvingDataSource_extractsOnlyEnbeesYouTubeVideoIds() {
        assertEquals("dQw4w9WgXcQ", ResolvingDataSource.extractEnbeesYouTubeVideoId("enbees://youtube/dQw4w9WgXcQ"))
        assertEquals("abc123XYZ", ResolvingDataSource.extractEnbeesYouTubeVideoId("enbees://youtube/abc123XYZ?foo=bar"))
        assertNull(ResolvingDataSource.extractEnbeesYouTubeVideoId("content://media/external/audio/media/42"))
        assertNull(ResolvingDataSource.extractEnbeesYouTubeVideoId("file:///storage/emulated/0/Music/song.flac"))
        assertNull(ResolvingDataSource.extractEnbeesYouTubeVideoId("https://rr1---sn.googlevideo.com/videoplayback"))
    }

    @Test
    fun onlineTrackDownloader_savesWebmOpusAsOpusAndMp4AsM4a() {
        val baseTrack = TrackEntity(
            uriString = "https://rr1---sn.googlevideo.com/videoplayback?itag=251",
            title = "Test Track",
            artist = "Test Artist",
            album = "YouTube",
            durationMs = 180_000L,
            folderName = "ONLINE:YOUTUBE",
            mimeType = "audio/webm",
            formatLabel = "OPUS",
            sampleRateHz = 48_000,
            bitDepth = 16,
            bitrateKbps = 160
        )

        val webmMeta = OnlineTrackDownloader.resolveAudioFormatMeta(
            streamUrl = baseTrack.uriString,
            contentType = "audio/webm; codecs=opus",
            track = baseTrack
        )
        assertEquals("opus", webmMeta.extension)
        assertEquals("audio/opus", webmMeta.mimeType)
        assertEquals("OPUS", webmMeta.formatLabel)

        val mp4Meta = OnlineTrackDownloader.resolveAudioFormatMeta(
            streamUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=140",
            contentType = "audio/mp4; codecs=mp4a.40.2",
            track = baseTrack.copy(mimeType = "audio/mp4", formatLabel = "AAC")
        )
        assertEquals("m4a", mp4Meta.extension)
        assertEquals("audio/mp4", mp4Meta.mimeType)
        assertEquals("AAC", mp4Meta.formatLabel)
    }

    @Test
    fun chunkedDataSource_usesClenWithoutContentRangeAndRetriesEmptyRangesUpToMax() {
        val totalSize = 700 * 1024
        val payload = ByteArray(totalSize) { idx -> (idx * 31 + 7).toByte() }
        var openCount = 0
        val flakyUpstream = object : HttpDataSource {
            private var start = 0L
            private var endExclusive = 0L
            private var cursor = 0L
            private var openedUri: Uri? = null

            override fun addTransferListener(transferListener: TransferListener) = Unit
            override fun setRequestProperty(name: String, value: String) = Unit
            override fun clearRequestProperty(name: String) = Unit
            override fun clearAllRequestProperties() = Unit
            override fun getResponseCode(): Int = 206
            override fun getUri(): Uri? = openedUri
            // Intentionally omit Content-Range so ChunkedDataSource must rely on `clen`
            override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()

            override fun open(dataSpec: DataSpec): Long {
                openCount++
                openedUri = dataSpec.uri
                // Simulate 2 empty range opens after the first chunk before succeeding
                if (openCount == 2 || openCount == 3) {
                    start = dataSpec.position
                    endExclusive = dataSpec.position
                    cursor = dataSpec.position
                    return 0L
                }
                start = dataSpec.position
                val requestedEnd = minOf(payload.size.toLong(), start + dataSpec.length)
                // Simulate an early drop on the very first chunk after 256 KB
                endExclusive = if (openCount == 1) minOf(requestedEnd, start + 256L * 1024L) else requestedEnd
                cursor = start
                return (endExclusive - start).coerceAtLeast(0L)
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (length == 0) return 0
                val rem = (endExclusive - cursor).toInt()
                if (rem <= 0) return C.RESULT_END_OF_INPUT
                val n = minOf(length, rem)
                System.arraycopy(payload, cursor.toInt(), buffer, offset, n)
                cursor += n
                return n
            }

            override fun close() = Unit
        }

        val url = "https://rr1---sn.googlevideo.com/videoplayback?c=IOS&cver=21.26.4&clen=$totalSize"
        val ds = ChunkedDataSource(upstream = flakyUpstream)
        val spec = DataSpec.Builder().setUri(Uri.parse(url)).setPosition(0L).setLength(C.LENGTH_UNSET.toLong()).build()

        assertEquals(totalSize.toLong(), ds.open(spec))
        val out = ByteArray(totalSize)
        var off = 0
        val buf = ByteArray(64 * 1024)
        while (true) {
            val r = ds.read(buf, 0, buf.size)
            if (r == C.RESULT_END_OF_INPUT) break
            System.arraycopy(buf, 0, out, off, r)
            off += r
        }
        ds.close()

        assertEquals(totalSize, off)
        assertArrayEquals(payload, out)
        assertEquals(ChunkedDataSource.MAX_EMPTY_RANGES, 3)

        // Verify source gives up cleanly after MAX_EMPTY_RANGES consecutive empty opens
        var emptyOpens = 0
        val alwaysEmptyUpstream = object : HttpDataSource {
            override fun addTransferListener(transferListener: TransferListener) = Unit
            override fun setRequestProperty(name: String, value: String) = Unit
            override fun clearRequestProperty(name: String) = Unit
            override fun clearAllRequestProperties() = Unit
            override fun getResponseCode(): Int = 206
            override fun getUri(): Uri? = Uri.parse(url)
            override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()
            override fun open(dataSpec: DataSpec): Long {
                emptyOpens++
                return 0L
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = C.RESULT_END_OF_INPUT
            override fun close() = Unit
        }
        val emptyDs = ChunkedDataSource(upstream = alwaysEmptyUpstream)
        assertEquals(totalSize.toLong(), emptyDs.open(spec))
        // Data is still owed, so giving up is reported as an error.
        org.junit.Assert.assertThrows(java.io.IOException::class.java) { emptyDs.read(buf, 0, buf.size) }
        emptyDs.close()
        // Initial open + MAX_EMPTY_RANGES retries = 4 total opens
        assertEquals(1 + ChunkedDataSource.MAX_EMPTY_RANGES, emptyOpens)
    }

    @Test
    fun media3RecoveryAndLifecycleConstants_matchSpecification() {
        assertEquals(120_000L, ResolvingDataSource.RESOLVE_TIMEOUT_MS)
        assertEquals(8, AudioPlayerManager.PERMANENT_CAUSE_DEPTH)
        assertEquals(2, AudioPlayerManager.MAX_RECOVERIES)
        assertEquals(4, AudioPlayerManager.MAX_CONSECUTIVE_SKIPS)
        assertEquals(30 * 60_000L, AudioEngineBridge.IDLE_EMPTY_GRACE_MS)

        // Build cause chain with PermanentlyUnplayableException at depth 8 (should match)
        var chain8: Throwable = PermanentlyUnplayableException("blocked")
        repeat(8) { idx -> chain8 = IOException("wrapper $idx", chain8) }
        assertTrue(AudioPlayerManager.isPermanentPlaybackError(chain8))

        // Depth 9 should be beyond PERMANENT_CAUSE_DEPTH = 8
        val chain9 = IOException("wrapper 8", chain8)
        assertFalse(AudioPlayerManager.isPermanentPlaybackError(chain9))

        // Network errors preserve intact cache
        val netFail = PlaybackException("no network", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        val netTimeout = PlaybackException("timeout", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
        val http503 = PlaybackException("503", null, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
        assertFalse(AudioPlayerManager.shouldEvictCacheForError(netFail, null))
        assertFalse(AudioPlayerManager.shouldEvictCacheForError(netTimeout, null))
        assertFalse(AudioPlayerManager.shouldEvictCacheForError(http503, 503))

        // Corrupt/refused stream errors evict cache
        val parseErr = PlaybackException("corrupt", null, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)
        val decodeErr = PlaybackException("decode", null, PlaybackException.ERROR_CODE_DECODING_FAILED)
        val http403 = PlaybackException("403", null, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
        assertTrue(AudioPlayerManager.shouldEvictCacheForError(parseErr, null))
        assertTrue(AudioPlayerManager.shouldEvictCacheForError(decodeErr, null))
        assertTrue(AudioPlayerManager.shouldEvictCacheForError(http403, 403))
        assertTrue(AudioPlayerManager.shouldEvictCacheForError(http403, 410))
    }

    @Test
    fun onlineStreamRepository_parsesColonAndIndonesianDotYouTubeDurations() {
        val repo = com.example.repository.OnlineStreamRepository(context = null)
        assertEquals(163_000L, repo.parseInnerTubeDurationMs("2:43"))
        assertEquals(163_000L, repo.parseInnerTubeDurationMs("2.43"))
        assertEquals(298_000L, repo.parseInnerTubeDurationMs("4.58"))
        assertEquals(3_763_000L, repo.parseInnerTubeDurationMs("1:02:43"))
        assertEquals(3_763_000L, repo.parseInnerTubeDurationMs("1.02.43"))
        assertEquals(0L, repo.parseInnerTubeDurationMs(""))
    }
}
