package com.example.player.youtube

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Single shared OkHttpClient & transient-IO retry helpers shared between
 * NewPipe/InnerTube extraction, VisitorDataProvider, and YouTubeMediaDataSource.
 * Never logs Cookie or authorization credentials.
 */
object SharedYouTubeHttpClient {

    val instance: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 48
            maxRequestsPerHost = 12
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(8, 2, TimeUnit.MINUTES))
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    internal fun isTimeoutException(throwable: Throwable?): Boolean {
        var current: Throwable? = throwable
        while (current != null) {
            if (current is SocketTimeoutException ||
                current is TimeoutException ||
                current is InterruptedIOException
            ) {
                return true
            }
            val msg = current.message
            if (!msg.isNullOrBlank() &&
                (msg.contains("timeout", ignoreCase = true) ||
                    msg.contains("timed out", ignoreCase = true))
            ) {
                return true
            }
            current = current.cause
        }
        return false
    }

    /**
     * Retries transient [IOException]s up to [maxRetries] times (capped at 3) with exponential backoff.
     * Never retries [SocketTimeoutException] or other timeout exceptions so callers fail fast.
     */
    fun <T> executeWithRetry(
        maxRetries: Int = 2,
        initialBackoffMs: Long = 200L,
        sleeper: (Long) -> Unit = { ms -> Thread.sleep(ms) },
        block: () -> T
    ): T {
        val cappedRetries = maxRetries.coerceIn(0, 3)
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (ioe: IOException) {
                if (isTimeoutException(ioe) || attempt >= cappedRetries) {
                    throw ioe
                }
                val delayMs = (initialBackoffMs * (1L shl attempt)).coerceAtLeast(0L)
                attempt++
                if (delayMs > 0L) {
                    sleeper(delayMs)
                }
            }
        }
    }

    /**
     * Coroutine-friendly variant of [executeWithRetry] using non-blocking [delay].
     */
    suspend fun <T> executeSuspendWithRetry(
        maxRetries: Int = 2,
        initialBackoffMs: Long = 200L,
        delayFn: suspend (Long) -> Unit = { ms -> delay(ms) },
        block: suspend () -> T
    ): T {
        val cappedRetries = maxRetries.coerceIn(0, 3)
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (ioe: IOException) {
                if (isTimeoutException(ioe) || attempt >= cappedRetries) {
                    throw ioe
                }
                val delayMs = (initialBackoffMs * (1L shl attempt)).coerceAtLeast(0L)
                attempt++
                if (delayMs > 0L) {
                    delayFn(delayMs)
                }
            }
        }
    }
}
