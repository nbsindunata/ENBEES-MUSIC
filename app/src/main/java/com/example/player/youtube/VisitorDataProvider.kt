package com.example.player.youtube

import com.squareup.moshi.Moshi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException

/**
 * Zero-click YouTube `visitorData` provider fetched from `https://www.youtube.com/sw.js_data`.
 * Respects active session-bound visitor tokens unless [ensureVisitorData] is explicitly called
 * with `refresh = true` during stream recovery.
 */
class VisitorDataProvider(
    private val httpClient: OkHttpClient = SharedYouTubeHttpClient.instance,
    private val swJsDataUrl: String = SW_JS_DATA_URL
) {

    @Volatile
    var visitorData: String? = null
        private set

    @Volatile
    var isSessionBound: Boolean = false
        private set

    private val fetchMutex = Mutex()

    fun bindSessionVisitorData(token: String?) {
        val clean = token?.trim()?.takeIf { VISITOR_DATA_REGEX.matches(it) } ?: return
        visitorData = clean
        isSessionBound = true
    }

    suspend fun ensureVisitorData(refresh: Boolean = false): String? {
        val existing = visitorData
        if (!refresh && !existing.isNullOrBlank()) {
            return existing
        }
        if (!refresh && isSessionBound) {
            return existing
        }

        return fetchMutex.withLock {
            val current = visitorData
            if (!refresh && !current.isNullOrBlank()) {
                return@withLock current
            }
            if (!refresh && isSessionBound) {
                return@withLock current
            }

            val fetched = withContext(Dispatchers.IO) {
                runCatching {
                    SharedYouTubeHttpClient.executeWithRetry(maxRetries = 2) {
                        val req = Request.Builder()
                            .url(swJsDataUrl)
                            .header("User-Agent", DESKTOP_BROWSER_UA)
                            .header("Accept", "*/*")
                            .header("Accept-Language", "en-US,en;q=0.9")
                            .header("Referer", "https://www.youtube.com/")
                            .get()
                            .build()
                        httpClient.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) {
                                throw IOException("sw.js_data returned HTTP ${resp.code}")
                            }
                            val rawBody = resp.body?.string().orEmpty()
                            extractVisitorDataFromSwJsBody(rawBody)
                        }
                    }
                }.getOrNull()
            }

            if (!fetched.isNullOrBlank()) {
                if (!isSessionBound || refresh) {
                    visitorData = fetched
                    if (refresh) {
                        isSessionBound = false
                    }
                }
            }
            visitorData
        }
    }

    companion object {
        const val SW_JS_DATA_URL = "https://www.youtube.com/sw.js_data"
        private const val DESKTOP_BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"

        internal val VISITOR_DATA_REGEX = Regex("""Cg[A-Za-z0-9_%-]{40,}""")

        private val jsonAdapter by lazy {
            Moshi.Builder().build().adapter(Any::class.java)
        }

        val shared: VisitorDataProvider by lazy {
            VisitorDataProvider(SharedYouTubeHttpClient.instance)
        }

        internal fun stripAntiHijackingPrefix(rawBody: String): String {
            if (rawBody.isBlank()) return ""
            val trimmed = rawBody.trimStart()
            return if (trimmed.startsWith(")]}'")) {
                trimmed.substringAfter("\n", trimmed.drop(5))
            } else {
                rawBody.substringAfter("\n", rawBody.drop(5)).let { stripped ->
                    val strippedTrimmed = stripped.trimStart()
                    if (trimmed.startsWith("[") || trimmed.startsWith("{")) trimmed
                    else if (strippedTrimmed.startsWith("[") || strippedTrimmed.startsWith("{")) stripped
                    else trimmed
                }
            }
        }

        internal fun extractVisitorDataFromSwJsBody(rawBody: String): String? {
            if (rawBody.isBlank()) return null
            val cleaned = stripAntiHijackingPrefix(rawBody).trim()
            if (cleaned.isBlank()) return null
            val moshiParsed = runCatching { jsonAdapter.fromJson(cleaned) }.getOrNull()
            if (moshiParsed != null) {
                findFirstVisitorDataToken(moshiParsed)?.let { return it }
            }
            val orgJsonParsed = runCatching { JSONTokener(cleaned).nextValue() }.getOrNull()
            return findFirstVisitorDataToken(orgJsonParsed)
        }

        private fun findFirstVisitorDataToken(node: Any?): String? {
            return when (node) {
                is String -> VISITOR_DATA_REGEX.find(node)?.value
                is List<*> -> {
                    for (item in node) {
                        findFirstVisitorDataToken(item)?.let { return it }
                    }
                    null
                }
                is Map<*, *> -> {
                    for (value in node.values) {
                        findFirstVisitorDataToken(value)?.let { return it }
                    }
                    null
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        findFirstVisitorDataToken(node.opt(i))?.let { return it }
                    }
                    null
                }
                is JSONObject -> {
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        findFirstVisitorDataToken(node.opt(key))?.let { return it }
                    }
                    null
                }
                else -> null
            }
        }
    }
}
