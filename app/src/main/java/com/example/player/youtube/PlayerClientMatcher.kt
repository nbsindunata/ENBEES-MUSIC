package com.example.player.youtube

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper

/**
 * Matches YouTube media/stream URLs (`c` and `cver` query parameters) to exact client profiles
 * and determines anti-throttle HTTP Range chunk sizes for `googlevideo.com`.
 */
data class PlayerClientProfile(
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

object PlayerClientMatcher {

    val IOS = PlayerClientProfile(PlayerClient.IOS.clientName, PlayerClient.IOS.clientVersion, PlayerClient.IOS.userAgent, PlayerClient.IOS.origin)
    val IOS_RECENT = PlayerClientProfile(PlayerClient.IOS_RECENT.clientName, PlayerClient.IOS_RECENT.clientVersion, PlayerClient.IOS_RECENT.userAgent, PlayerClient.IOS_RECENT.origin)
    val ANDROID = PlayerClientProfile(PlayerClient.ANDROID.clientName, PlayerClient.ANDROID.clientVersion, PlayerClient.ANDROID.userAgent, PlayerClient.ANDROID.origin)
    val ANDROID_MUSIC = PlayerClientProfile(PlayerClient.ANDROID_MUSIC.clientName, PlayerClient.ANDROID_MUSIC.clientVersion, PlayerClient.ANDROID_MUSIC.userAgent, PlayerClient.ANDROID_MUSIC.origin)
    val ANDROID_VR = PlayerClientProfile(PlayerClient.ANDROID_VR.clientName, PlayerClient.ANDROID_VR.clientVersion, PlayerClient.ANDROID_VR.userAgent, PlayerClient.ANDROID_VR.origin)
    val ANDROID_VR_LEGACY = PlayerClientProfile(PlayerClient.ANDROID_VR_LEGACY.clientName, PlayerClient.ANDROID_VR_LEGACY.clientVersion, PlayerClient.ANDROID_VR_LEGACY.userAgent, PlayerClient.ANDROID_VR_LEGACY.origin)
    val VISIONOS: PlayerClientProfile
        get() = PlayerClient.VISIONOS.let { PlayerClientProfile(it.clientName, it.clientVersion, it.userAgent, it.origin) }
    val WEB_REMIX = PlayerClientProfile(PlayerClient.WEB_REMIX.clientName, PlayerClient.WEB_REMIX.clientVersion, PlayerClient.WEB_REMIX.userAgent, PlayerClient.WEB_REMIX.origin)
    val WEB = PlayerClientProfile(PlayerClient.WEB.clientName, PlayerClient.WEB.clientVersion, PlayerClient.WEB.userAgent, PlayerClient.WEB.origin)
    val TVHTML5 = PlayerClientProfile(PlayerClient.TVHTML5.clientName, PlayerClient.TVHTML5.clientVersion, PlayerClient.TVHTML5.userAgent, PlayerClient.TVHTML5.origin)

    fun isGoogleVideoUrl(url: String?): Boolean = PlayerClient.isGoogleVideoUrl(url)

    fun extractClientNameParam(url: String?): String? = PlayerClient.extractClientNameParam(url)

    fun forStreamUrl(url: String): PlayerClientProfile {
        val identity = PlayerClient.forStreamUrl(url)
        return PlayerClientProfile(
            clientName = identity.clientName,
            clientVersion = identity.clientVersion,
            userAgent = identity.userAgent,
            origin = identity.origin
        )
    }

    fun rangeBytesFor(url: String): Long = PlayerClient.rangeBytesFor(url)
}
