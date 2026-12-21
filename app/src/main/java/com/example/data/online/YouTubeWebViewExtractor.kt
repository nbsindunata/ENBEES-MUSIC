package com.example.data.online

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.player.StreamHeadersRegistry
import com.example.repository.ExtractedYouTubeAudio
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Fallback YouTube audio extractor backed by Android's Chromium WebView.
 * Runs YouTube's native player JS + BotGuard challenge inside WebView and captures
 * the resulting direct googlevideo.com audio stream URL + headers for Media3 ExoPlayer.
 *
 * Includes strict guards against Chromium renderer crashes (`aw_browser_terminator.cc`)
 * and headless/emulator environments without hardware DRM render nodes.
 */
class YouTubeWebViewExtractor(private val context: Context) {

    fun isExtractionAvailable(): Boolean {
        return !rendererCrashed.get() && !slowInitDisabled.get() && !isUnsupportedRendererEnvironment()
    }

    fun getYouTubeCookies(): String? {
        if (!isExtractionAvailable()) return null
        cachedCookies?.let { return it }
        return runCatching {
            CookieManager.getInstance().getCookie("https://www.youtube.com")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()?.also { cachedCookies = it }
    }

    suspend fun extractAudioStream(
        videoId: String,
        timeoutMs: Long = 5_000L
    ): ExtractedYouTubeAudio? {
        val cleanId = videoId.trim()
        if (cleanId.isBlank() || !isExtractionAvailable()) return null

        val result = CompletableDeferred<ExtractedYouTubeAudio?>()
        var webView: WebView? = null

        try {
            val initSucceeded = withTimeoutOrNull(2_500L) {
                withContext(Dispatchers.Main) {
                    if (!isExtractionAvailable()) {
                        result.complete(null)
                        return@withContext false
                    }
                    val startMs = SystemClock.elapsedRealtime()
                    webView = createAndLoadExtractorWebView(cleanId, result)
                    val initElapsedMs = SystemClock.elapsedRealtime() - startMs
                    if (initElapsedMs > MAX_ALLOWED_INIT_MS) {
                        slowInitDisabled.set(true)
                    }
                    true
                }
            } ?: false
            if (!initSucceeded) {
                slowInitDisabled.set(true)
                return null
            }
            return withTimeoutOrNull(timeoutMs) {
                result.await()
            }
        } catch (_: Throwable) {
            return null
        } finally {
            withContext(NonCancellable + Dispatchers.Main) {
                runCatching {
                    webView?.apply {
                        webViewClient = WebViewClient()
                        stopLoading()
                        removeAllViews()
                        destroy()
                    }
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createAndLoadExtractorWebView(
        videoId: String,
        result: CompletableDeferred<ExtractedYouTubeAudio?>
    ): WebView {
        val wv = WebView(context.applicationContext)
        wv.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
            }
        }
        wv.layout(0, 0, 360, 640)

        val initialCookies = runCatching {
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(wv, true)
            cookieManager.getCookie("https://www.youtube.com")?.trim()?.takeIf { it.isNotBlank() }
        }.getOrNull()
        cachedCookies = initialCookies

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadsImagesAutomatically = false
            blockNetworkImage = true
            allowFileAccess = false
            allowContentAccess = false
            builtInZoomControls = false
            displayZoomControls = false
            setNeedInitialFocus(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        val effectiveUa = wv.settings.userAgentString

        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val url = request?.url?.toString() ?: return null

                if (shouldSkipHeavyWebResource(url)) {
                    return WebResourceResponse(
                        "text/plain",
                        "utf-8",
                        ByteArrayInputStream(ByteArray(0))
                    )
                }

                if (!url.contains("googlevideo.com/videoplayback", ignoreCase = true)) {
                    return null
                }

                val isAudioStream = url.contains("mime=audio", ignoreCase = true) ||
                    AUDIO_ITAG_REGEX.containsMatchIn(url)
                if (!isAudioStream) return null

                val cleanUrl = stripTransientRangeParams(url)
                val reqUa = request.requestHeaders["User-Agent"]?.takeIf { it.isNotBlank() } ?: effectiveUa
                val cookies = cachedCookies
                val isOpus = url.contains("audio%2Fwebm", ignoreCase = true) ||
                    url.contains("audio/webm", ignoreCase = true) ||
                    url.contains("itag=251", ignoreCase = true) ||
                    url.contains("itag=250", ignoreCase = true) ||
                    url.contains("itag=249", ignoreCase = true)

                StreamHeadersRegistry.registerHeaders(
                    url = cleanUrl,
                    userAgent = reqUa,
                    referer = "https://m.youtube.com/",
                    origin = "https://m.youtube.com",
                    cookie = cookies
                )

                val kbps = when {
                    url.contains("itag=251") -> 160
                    url.contains("itag=140") -> 128
                    url.contains("itag=250") -> 70
                    url.contains("itag=249") -> 50
                    else -> 128
                }

                result.complete(
                    ExtractedYouTubeAudio(
                        streamUrl = cleanUrl,
                        userAgent = reqUa,
                        formatLabel = if (isOpus) "OPUS" else "AAC",
                        mimeType = if (isOpus) "audio/webm" else "audio/mp4",
                        bitrateKbps = kbps,
                        sampleRateHz = if (isOpus) 48000 else 44100
                    )
                )
                return null
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (rendererCrashed.get() || result.isCompleted) return
                val jsKickPlay = """
                    (function() {
                      var tries = 0;
                      var timer = setInterval(function() {
                        tries++;
                        try {
                          var btn = document.querySelector('.ytp-large-play-button, button[aria-label*="Play"], button[aria-label*="Putar"]');
                          if (btn) btn.click();
                          var v = document.querySelector('video');
                          if (v) {
                            v.muted = true;
                            if (v.paused) {
                              var p = v.play();
                              if (p && p.catch) p.catch(function(){});
                            }
                          }
                        } catch (e) {}
                        if (tries >= 12) clearInterval(timer);
                      }, 350);
                    })();
                """.trimIndent()
                view?.evaluateJavascript(jsKickPlay, null)
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                rendererCrashed.set(true)
                result.complete(null)
                runCatching {
                    view?.apply {
                        webViewClient = WebViewClient()
                        stopLoading()
                        removeAllViews()
                        destroy()
                    }
                }
                // Return true to prevent Android from terminating the host application.
                return true
            }
        }

        wv.loadUrl(
            "https://m.youtube.com/watch?v=$videoId",
            mapOf("Referer" to "https://m.youtube.com/")
        )
        return wv
    }

    companion object {
        private val AUDIO_ITAG_REGEX = Regex("""[?&]itag=(?:140|251|250|249|139|171)(?:&|$)""")
        private val HEAVY_RESOURCE_EXT_REGEX = Regex(
            """\.(?:png|jpe?g|webp|gif|ico|svg|woff2?|ttf|otf)(?:\?|$)""",
            RegexOption.IGNORE_CASE
        )
        private const val MAX_ALLOWED_INIT_MS = 1_500L
        internal val rendererCrashed = AtomicBoolean(false)
        internal val slowInitDisabled = AtomicBoolean(false)
        @Volatile private var cachedCookies: String? = null

        internal fun isUnsupportedRendererEnvironment(
            fingerprint: String? = Build.FINGERPRINT,
            model: String? = Build.MODEL,
            manufacturer: String? = Build.MANUFACTURER,
            brand: String? = Build.BRAND,
            device: String? = Build.DEVICE,
            product: String? = Build.PRODUCT,
            hardware: String? = Build.HARDWARE
        ): Boolean {
            val fp = fingerprint.orEmpty()
            val mdl = model.orEmpty()
            val mfg = manufacturer.orEmpty()
            val brd = brand.orEmpty()
            val dev = device.orEmpty()
            val prd = product.orEmpty()
            val hw = hardware.orEmpty()

            return fp.startsWith("generic", ignoreCase = true) ||
                fp.startsWith("unknown", ignoreCase = true) ||
                mdl.contains("google_sdk", ignoreCase = true) ||
                mdl.contains("Emulator", ignoreCase = true) ||
                mdl.contains("Android SDK built for", ignoreCase = true) ||
                mdl.contains("Cuttlefish", ignoreCase = true) ||
                mfg.contains("Genymotion", ignoreCase = true) ||
                (brd.startsWith("generic", ignoreCase = true) && dev.startsWith("generic", ignoreCase = true)) ||
                prd.contains("sdk_gphone", ignoreCase = true) ||
                prd.contains("emulator", ignoreCase = true) ||
                prd.contains("simulator", ignoreCase = true) ||
                prd.contains("_cf_", ignoreCase = true) ||
                prd.startsWith("cf_", ignoreCase = true) ||
                dev.contains("vsoc", ignoreCase = true) ||
                dev.contains("emulator", ignoreCase = true) ||
                hw.contains("goldfish", ignoreCase = true) ||
                hw.contains("ranchu", ignoreCase = true) ||
                hw.contains("vbox", ignoreCase = true) ||
                hw.contains("cutf", ignoreCase = true) ||
                hw.contains("vsoc", ignoreCase = true)
        }

        internal fun shouldSkipHeavyWebResource(url: String): Boolean {
            val lower = url.lowercase()
            if (lower.contains("googlevideo.com") || lower.contains("youtube.com/watch")) return false
            return HEAVY_RESOURCE_EXT_REGEX.containsMatchIn(lower) ||
                lower.contains("doubleclick.net") ||
                lower.contains("googleadservices.com") ||
                lower.contains("/api/stats/") ||
                lower.contains("/ptracking")
        }

        fun stripTransientRangeParams(rawUrl: String): String {
            return runCatching {
                val parsed = Uri.parse(rawUrl)
                val builder = parsed.buildUpon().clearQuery()
                for (name in parsed.queryParameterNames) {
                    if (name == "range" || name == "rn" || name == "rbuf") continue
                    parsed.getQueryParameters(name).forEach { value ->
                        builder.appendQueryParameter(name, value)
                    }
                }
                builder.build().toString()
            }.getOrDefault(rawUrl)
        }
    }
}
