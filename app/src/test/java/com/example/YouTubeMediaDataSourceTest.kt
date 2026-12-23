package com.example

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import com.example.player.youtube.PlayerClientMatcher
import com.example.player.youtube.YouTubeMediaDataSource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class YouTubeMediaDataSourceTest {

    private class FakeGoogleVideoHttpDataSource(
        private val fullPayload: ByteArray
    ) : HttpDataSource {
        data class OpenedChunk(
            val position: Long,
            val length: Long,
            val headers: Map<String, String>
        )

        val openedChunks = mutableListOf<OpenedChunk>()
        private val requestProps = mutableMapOf<String, String>()
        private var currentStart: Long = 0L
        private var currentEndExclusive: Long = 0L
        private var readCursor: Long = 0L
        private var openedUri: Uri? = null

        override fun addTransferListener(transferListener: TransferListener) = Unit

        override fun setRequestProperty(name: String, value: String) {
            requestProps[name] = value
        }

        override fun clearRequestProperty(name: String) {
            requestProps.remove(name)
        }

        override fun clearAllRequestProperties() {
            requestProps.clear()
        }

        override fun getResponseCode(): Int = 206

        override fun getUri(): Uri? = openedUri

        override fun getResponseHeaders(): Map<String, List<String>> {
            val endInclusive = (currentEndExclusive - 1L).coerceAtLeast(currentStart)
            return mapOf(
                "Content-Range" to listOf("bytes $currentStart-$endInclusive/${fullPayload.size}")
            )
        }

        override fun open(dataSpec: DataSpec): Long {
            val start = dataSpec.position.coerceAtLeast(0L)
            val endExclusive = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                minOf(fullPayload.size.toLong(), start + dataSpec.length)
            } else {
                fullPayload.size.toLong()
            }
            openedUri = dataSpec.uri
            currentStart = start
            currentEndExclusive = endExclusive
            readCursor = start
            val mergedHeaders = requestProps.toMutableMap().apply {
                putAll(dataSpec.httpRequestHeaders)
            }
            openedChunks.add(
                OpenedChunk(
                    position = start,
                    length = dataSpec.length,
                    headers = mergedHeaders
                )
            )
            return (endExclusive - start).coerceAtLeast(0L)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            val remaining = (currentEndExclusive - readCursor).toInt()
            if (remaining <= 0) return C.RESULT_END_OF_INPUT
            val toCopy = minOf(length, remaining)
            System.arraycopy(fullPayload, readCursor.toInt(), buffer, offset, toCopy)
            readCursor += toCopy
            return toCopy
        }

        override fun close() = Unit
    }

    @Test
    fun youTubeMediaDataSource_enforces512KbChunkingAndStripsWebHeadersOnNativeAndroidVr() {
        val totalSize = (1_200 * 1024) // ~1.17 MB -> should split into 512KB + 512KB + remaining ~176KB
        val payload = ByteArray(totalSize) { idx -> (idx * 31 + 7).toByte() }
        val upstream = FakeGoogleVideoHttpDataSource(payload)
        val dataSource = YouTubeMediaDataSource(upstream)

        val uri = Uri.parse("https://rr1---sn.googlevideo.com/videoplayback?c=ANDROID_VR&cver=1.65.10&itag=140")
        val spec = DataSpec.Builder()
            .setUri(uri)
            .setPosition(0L)
            .setLength(C.LENGTH_UNSET.toLong())
            .setHttpRequestHeaders(
                mapOf(
                    "Cookie" to "SID=secret_cookie_value",
                    "Origin" to "https://www.youtube.com",
                    "Referer" to "https://www.youtube.com/",
                    "Authorization" to "SAPISIDHASH fake"
                )
            )
            .build()

        val reportedLength = dataSource.open(spec)
        assertEquals(totalSize.toLong(), reportedLength)

        val output = ByteArray(totalSize)
        var offset = 0
        val scratch = ByteArray(32 * 1024)
        while (true) {
            val read = dataSource.read(scratch, 0, scratch.size)
            if (read == C.RESULT_END_OF_INPUT) break
            System.arraycopy(scratch, 0, output, offset, read)
            offset += read
        }
        dataSource.close()

        assertEquals(totalSize, offset)
        assertArrayEquals(payload, output)
        assertEquals(3, upstream.openedChunks.size)
        assertEquals(512L * 1024L, upstream.openedChunks[0].length)
        assertEquals(0L, upstream.openedChunks[0].position)
        assertEquals(512L * 1024L, upstream.openedChunks[1].length)
        assertEquals(512L * 1024L, upstream.openedChunks[1].position)
        assertEquals(totalSize.toLong() - (1024L * 1024L), upstream.openedChunks[2].length)

        upstream.openedChunks.forEach { chunk ->
            assertEquals(PlayerClientMatcher.ANDROID_VR.userAgent, chunk.headers["User-Agent"])
            assertFalse(chunk.headers.keys.any { it.equals("Origin", ignoreCase = true) })
            assertFalse(chunk.headers.keys.any { it.equals("Referer", ignoreCase = true) })
            assertFalse(chunk.headers.keys.any { it.equals("Cookie", ignoreCase = true) })
            assertFalse(chunk.headers.keys.any { it.equals("Authorization", ignoreCase = true) })
        }
    }

    @Test
    fun youTubeMediaDataSource_enforces1MbChunkingAndIncludesOriginForBrowserClient() {
        val totalSize = (1_500 * 1024) // ~1.46 MB -> should split into 1MB + remaining
        val payload = ByteArray(totalSize) { idx -> (idx xor 0x5A).toByte() }
        val upstream = FakeGoogleVideoHttpDataSource(payload)
        val dataSource = YouTubeMediaDataSource(upstream)

        val uri = Uri.parse("https://rr2---sn.googlevideo.com/videoplayback?c=WEB_REMIX&cver=1.20260707.12.00")
        val spec = DataSpec.Builder()
            .setUri(uri)
            .setPosition(0L)
            .setLength(C.LENGTH_UNSET.toLong())
            .setHttpRequestHeaders(mapOf("Cookie" to "SID=must_not_leak"))
            .build()

        val reportedLength = dataSource.open(spec)
        assertEquals(totalSize.toLong(), reportedLength)

        val output = ByteArray(totalSize)
        var offset = 0
        val scratch = ByteArray(64 * 1024)
        while (true) {
            val read = dataSource.read(scratch, 0, scratch.size)
            if (read == C.RESULT_END_OF_INPUT) break
            System.arraycopy(scratch, 0, output, offset, read)
            offset += read
        }
        dataSource.close()

        assertEquals(totalSize, offset)
        assertArrayEquals(payload, output)
        assertEquals(2, upstream.openedChunks.size)
        assertEquals(1024L * 1024L, upstream.openedChunks[0].length)
        assertEquals(totalSize.toLong() - 1024L * 1024L, upstream.openedChunks[1].length)

        upstream.openedChunks.forEach { chunk ->
            assertEquals("https://music.youtube.com", chunk.headers["Origin"])
            assertEquals("https://music.youtube.com/", chunk.headers["Referer"])
            assertFalse(chunk.headers.keys.any { it.equals("Cookie", ignoreCase = true) })
        }
        assertTrue(PlayerClientMatcher.isGoogleVideoUrl(uri.toString()))
    }
}
