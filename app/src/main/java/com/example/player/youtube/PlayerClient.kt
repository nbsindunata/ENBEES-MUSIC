package com.example.player.youtube

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper

/**
 * Resolves exact HTTP identity headers (`User-Agent`, plus `Origin`/`Referer` strictly for
 * browser/web clients) and anti-throttle HTTP `Range` chunk limits for `googlevideo.com` URLs.
 */
data class PlayerClientIdentity(
    val clientName: String,
    val clientVersion: String,
    val userAgent: String,
    val origin: String? = null
) {
    val referer: String?
        get() = origin?.let { "$it/" }

    val isNative: Boolean
        get() = origin == null

    fun mediaHeaders(): Map<String, String> = buildMap {
        put("User-Agent", userAgent)
        if (origin != null) {
            put("Origin", origin)
            referer?.let { put("Referer", it) }
        }
    }
}

object PlayerClient {

    const val CHROME_141_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36"

    private const val RANGE_512_KB = 512L * 1024L
    private const val RANGE_1_MB = 1024L * 1024L

    val IOS = PlayerClientIdentity(
        clientName = "IOS",
        clientVersion = "21.26.4",
        userAgent = "com.google.ios.youtube/21.26.4 (iPhone16,2; U; CPU iOS 18_5 like Mac OS X;)",
        origin = null
    )

    val IOS_RECENT = PlayerClientIdentity(
        clientName = "IOS",
        clientVersion = "21.29.1",
        userAgent = "com.google.ios.youtube/21.29.1 (iPhone17,1; U; CPU iOS 18_6 like Mac OS X;)",
        origin = null
    )

    val ANDROID_VR = PlayerClientIdentity(
        clientName = "ANDROID_VR",
        clientVersion = "1.65.10",
        userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
        origin = null
    )

    val ANDROID_VR_LEGACY = PlayerClientIdentity(
        clientName = "ANDROID_VR",
        clientVersion = "1.43.32",
        userAgent = "com.google.android.apps.youtube.vr.oculus/1.43.32 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
        origin = null
    )

    val ANDROID_MUSIC = PlayerClientIdentity(
        clientName = "ANDROID_MUSIC",
        clientVersion = "8.39.42",
        userAgent = "com.google.android.apps.youtube.music/8.39.42 (Linux; U; Android 15; Pixel 9) gzip",
        origin = null
    )

    val ANDROID = PlayerClientIdentity(
        clientName = "ANDROID",
        clientVersion = "21.26.364",
        userAgent = "com.google.android.youtube/21.26.364 (Linux; U; Android 15; Pixel 9) gzip",
        origin = null
    )

    val VISIONOS: PlayerClientIdentity
        get() = PlayerClientIdentity(
            clientName = "VISIONOS",
            clientVersion = "1.02",
            userAgent = resolveVisionOsUserAgent(),
            origin = null
        )

    val TVHTML5 = PlayerClientIdentity(
        clientName = "TVHTML5",
        clientVersion = "7.20260707.07.00",
        userAgent = "Mozilla/5.0 (SMART-TV; LINUX; Tizen 7.0) AppleWebKit/537.36 (KHTML, like Gecko) 94.0.4606.31/7.0 TV Safari/537.36 SamsungBrowser/5.0",
        origin = "https://www.youtube.com"
    )

    val WEB_REMIX = PlayerClientIdentity(
        clientName = "WEB_REMIX",
        clientVersion = "1.20260707.12.00",
        userAgent = CHROME_141_UA,
        origin = "https://music.youtube.com"
    )

    val WEB = PlayerClientIdentity(
        clientName = "WEB",
        clientVersion = "2.20260708.00.00",
        userAgent = CHROME_141_UA,
        origin = "https://www.youtube.com"
    )

    val MWEB = PlayerClientIdentity(
        clientName = "MWEB",
        clientVersion = "2.20260708.00.00",
        userAgent = CHROME_141_UA,
        origin = "https://www.youtube.com"
    )

    private fun resolveVisionOsUserAgent(): String {
        return runCatching {
            YoutubeParsingHelper.getVisionOsUserAgent(NewPipe.getPreferredLocalization())
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: runCatching {
                YoutubeParsingHelper.getVisionOsUserAgent(Localization.DEFAULT)
            }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: "com.google.ios.youtube/21.26.4 (RealityDevice14,1; U; CPU visionOS 2_0 like Mac OS X;)"
    }

    fun isGoogleVideoUrl(url: String?): Boolean {
        val host = url?.trim()?.toHttpUrlOrNull()?.host?.lowercase() ?: return false
        return host == "googlevideo.com" || host.endsWith(".googlevideo.com")
    }

    fun extractClientNameParam(url: String?): String? {
        return url?.trim()?.toHttpUrlOrNull()?.queryParameter("c")?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
    }

    fun forStreamUrl(url: String): PlayerClientIdentity {
        val httpUrl = url.trim().toHttpUrlOrNull() ?: return IOS
        val c = httpUrl.queryParameter("c")?.trim()?.uppercase().orEmpty()
        val cver = httpUrl.queryParameter("cver")?.trim().orEmpty()
        return when {
            c == "IOS" -> {
                if (cver == IOS_RECENT.clientVersion || cver.startsWith("21.29")) IOS_RECENT else IOS
            }
            c == "ANDROID_VR" -> {
                if (cver == ANDROID_VR_LEGACY.clientVersion || cver.startsWith("1.43")) ANDROID_VR_LEGACY else ANDROID_VR
            }
            c == "ANDROID_MUSIC" -> ANDROID_MUSIC
            c == "ANDROID" -> ANDROID
            c == "VISIONOS" -> VISIONOS
            c == "TVHTML5" || c.startsWith("TVHTML5_SIMPLY") -> TVHTML5
            c == "WEB_REMIX" -> WEB_REMIX
            c == "MWEB" -> MWEB
            c == "WEB" || c == "WEB_EMBEDDED_PLAYER" -> WEB
            else -> IOS
        }
    }

    fun rangeBytesFor(url: String): Long {
        if (!isGoogleVideoUrl(url)) return Long.MAX_VALUE
        val c = extractClientNameParam(url).orEmpty()
        return if (c == "ANDROID_VR" || c.startsWith("TVHTML5_SIMPLY")) {
            RANGE_512_KB
        } else {
            RANGE_1_MB
        }
    }
}
