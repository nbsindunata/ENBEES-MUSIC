package com.example.player.youtube

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource as Media3ResolvingDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException

/**
 * Factory wrapping Media3's [Media3ResolvingDataSource] to lazily resolve `enbees://youtube/<videoId>`
 * URIs through [StreamResolver] (InnerTubeX primary + NewPipeExtractor fallback) on ExoPlayer's
 * loader thread, while leaving local Hi-Fi/Hi-Res (`content://`, `file://`) and non-YouTube URIs untouched.
 */
object ResolvingDataSource {
    const val RESOLVE_TIMEOUT_MS = 120_000L

    private const val YOUTUBE_SCHEME = "enbees"
    private const val YOUTUBE_HOST = "youtube"

    @OptIn(UnstableApi::class)
    fun createFactory(
        upstreamFactory: DataSource.Factory,
        streamResolver: StreamResolver
    ): DataSource.Factory {
        val resolver = object : Media3ResolvingDataSource.Resolver {
            @Throws(IOException::class)
            override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
                val uri = dataSpec.uri
                val videoId = extractEnbeesYouTubeVideoId(uri)
                if (videoId == null) {
                    return dataSpec
                }
                val resolved = try {
                    runBlocking(Dispatchers.IO) {
                        withTimeout(RESOLVE_TIMEOUT_MS) {
                            streamResolver.resolve(videoId)
                        }
                    }
                } catch (tce: TimeoutCancellationException) {
                    throw IOException("Waktu memuat stream audio YouTube habis.", tce)
                } catch (ioe: IOException) {
                    throw ioe
                } catch (le: LinkageError) {
                    throw IOException("Gagal memuat resolver YouTube.", le)
                } catch (t: Throwable) {
                    throw IOException(t.message ?: "Tidak dapat memuat stream audio YouTube.", t)
                }

                val targetUrl = resolved.url
                val profile = PlayerClient.forStreamUrl(targetUrl)
                val sanitizedHeaders = buildMap<String, String> {
                    dataSpec.httpRequestHeaders.forEach { (key, value) ->
                        val lower = key.lowercase()
                        if (lower == "cookie" || lower == "authorization") return@forEach
                        if (profile.isNative && (lower == "origin" || lower == "referer")) return@forEach
                        put(key, value)
                    }
                    streamResolver.mediaHeadersFor(targetUrl).forEach { (key, value) ->
                        val lower = key.lowercase()
                        if (lower == "cookie" || lower == "authorization" || lower == "range") return@forEach
                        if (profile.isNative && (lower == "origin" || lower == "referer")) return@forEach
                        put(key, value)
                    }
                }
                return dataSpec.buildUpon()
                    .setUri(Uri.parse(targetUrl))
                    .setHttpRequestHeaders(sanitizedHeaders)
                    .build()
            }
        }
        return Media3ResolvingDataSource.Factory(upstreamFactory, resolver)
    }

    internal fun extractEnbeesYouTubeVideoId(uri: Uri?): String? {
        if (uri == null) return null
        return extractEnbeesYouTubeVideoId(uri.toString())
    }

    internal fun extractEnbeesYouTubeVideoId(rawUri: String?): String? {
        val raw = rawUri?.trim().orEmpty()
        if (!raw.startsWith("$YOUTUBE_SCHEME://$YOUTUBE_HOST/", ignoreCase = true)) {
            return null
        }
        return raw.substringAfter("$YOUTUBE_HOST/", missingDelimiterValue = "")
            .substringBefore('?')
            .substringBefore('#')
            .trim()
            .takeIf { it.isNotBlank() }
    }
}
