package com.example.data.online

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class YouTubeResolutionStrategy(val displayLabel: String) {
    NEWPIPE_EXTRACTOR("NewPipe Native"),
    INNERTUBE_ANDROID_VR("InnerTube Android VR"),
    INNERTUBE_IOS("InnerTube iOS"),
    INNERTUBE_VISIONOS("InnerTube VisionOS"),
    INNERTUBE_ANDROID_MUSIC("InnerTube Android Music"),
    INNERTUBE_ANDROID("InnerTube Android"),
    INNERTUBE_CREATOR("InnerTube Creator"),
    INNERTUBE_TV_EMBED("InnerTube TV Embed"),
    INNERTUBE_WEB_EMBEDDED("InnerTube Web Embed"),
    INNERTUBE_TVHTML5("InnerTube TV HTML5"),
    INNERTUBE_MWEB("InnerTube Mobile Web"),
    INNERTUBE_WEB("InnerTube Web Remix"),
    MIRROR_PIPED("Piped Mirror"),
    MIRROR_INVIDIOUS("Invidious Proxy"),
    WEBVIEW_EXTRACTOR("Chromium WebView"),
    CROSS_PLATFORM_MATCH("Multi-Platform Hi-Res Match")
}

enum class FailureDiagnosis {
    FORBIDDEN_403,
    BOT_OR_LOGIN_CHECK,
    EXPIRED_SIGNATURE,
    RATE_LIMIT_429,
    CODEC_OR_RANGE_ERROR,
    NETWORK_TIMEOUT,
    UNAVAILABLE
}

data class StrategyHealthSnapshot(
    val strategy: YouTubeResolutionStrategy,
    val score: Double,
    val successCount: Int,
    val failureCount: Int,
    val isInCooldown: Boolean
)

/**
 * Adaptive self-healing telemetry & recovery engine for YouTube audio streaming.
 * Monitors real-time success rates, latency, and error signatures per extraction strategy,
 * dynamically re-prioritizing healthy routes and automatically switching fallback strategies
 * when playback or stream verification encounters 403/416/bot/cipher/codec errors.
 */
class YouTubeSelfHealingEngine(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private data class MutableMetrics(
        val successes: AtomicInteger = AtomicInteger(0),
        val failures: AtomicInteger = AtomicInteger(0),
        @Volatile var consecutiveFailures: Int = 0,
        @Volatile var avgLatencyMs: Double = 650.0,
        @Volatile var cooldownUntilMs: Long = 0L,
        @Volatile var lastFailureDiagnosis: FailureDiagnosis? = null
    )

    private val metricsByStrategy = ConcurrentHashMap<YouTubeResolutionStrategy, MutableMetrics>()
    private val lastStrategyByVideoId = ConcurrentHashMap<String, YouTubeResolutionStrategy>()
    private val lastClientNameByVideoId = ConcurrentHashMap<String, String>()
    private val failedStrategiesByVideoId = ConcurrentHashMap<String, MutableSet<YouTubeResolutionStrategy>>()
    private val excludedClientUntilByKey = ConcurrentHashMap<String, Long>()
    private val healingAttemptCountByVideoId = ConcurrentHashMap<String, AtomicInteger>()

    init {
        YouTubeResolutionStrategy.entries.forEach { strategy ->
            metricsByStrategy[strategy] = MutableMetrics()
        }
    }

    fun diagnoseError(httpOrPlayerCode: Int? = null, message: String? = null): FailureDiagnosis {
        val msg = message.orEmpty().lowercase()
        return when {
            httpOrPlayerCode == 403 || msg.contains("403") || msg.contains("forbidden") ->
                FailureDiagnosis.FORBIDDEN_403
            httpOrPlayerCode == 429 || msg.contains("429") || msg.contains("captcha") || msg.contains("too many") ->
                FailureDiagnosis.RATE_LIMIT_429
            msg.contains("bot") || msg.contains("sign in") || msg.contains("login") || msg.contains("confirm you") ->
                FailureDiagnosis.BOT_OR_LOGIN_CHECK
            msg.contains("cipher") || msg.contains("signature") || msg.contains("expired") || httpOrPlayerCode == 410 ->
                FailureDiagnosis.EXPIRED_SIGNATURE
            httpOrPlayerCode == 416 || msg.contains("416") || msg.contains("codec") || msg.contains("decoder") || msg.contains("source error") ->
                FailureDiagnosis.CODEC_OR_RANGE_ERROR
            msg.contains("timeout") || msg.contains("timed out") || msg.contains("unable to resolve host") || msg.contains("connection") ->
                FailureDiagnosis.NETWORK_TIMEOUT
            else -> FailureDiagnosis.UNAVAILABLE
        }
    }

    fun recordSuccess(
        strategy: YouTubeResolutionStrategy,
        latencyMs: Long,
        videoId: String? = null,
        clientName: String? = null
    ) {
        val m = metricsByStrategy.getOrPut(strategy) { MutableMetrics() }
        m.successes.incrementAndGet()
        m.consecutiveFailures = 0
        m.cooldownUntilMs = 0L
        m.lastFailureDiagnosis = null
        val clampedLatency = latencyMs.coerceIn(50L, 10_000L).toDouble()
        m.avgLatencyMs = (m.avgLatencyMs * 0.7) + (clampedLatency * 0.3)
        if (!videoId.isNullOrBlank()) {
            lastStrategyByVideoId[videoId] = strategy
            val resolvedClient = clientName?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
                ?: defaultClientNameForStrategy(strategy)
            if (!resolvedClient.isNullOrBlank()) {
                lastClientNameByVideoId[videoId] = resolvedClient
            }
            // A successful resolve is NOT successful playback: the healed
            // stream can still be refused by the player (403 mid-track).
            // Clearing the attempt budget here made the 4x cap unreachable
            // whenever each heal resolved fine but playback kept failing.
            // The budget is reset only by resetHealingAttempts(), called
            // after the track has actually played sustainedly.
        }
    }

    fun recordFailure(strategy: YouTubeResolutionStrategy, diagnosis: FailureDiagnosis) {
        val m = metricsByStrategy.getOrPut(strategy) { MutableMetrics() }
        m.failures.incrementAndGet()
        m.consecutiveFailures += 1
        m.lastFailureDiagnosis = diagnosis
        val now = clockMs()
        val cooldownMs = when (diagnosis) {
            FailureDiagnosis.RATE_LIMIT_429 -> 120_000L
            FailureDiagnosis.BOT_OR_LOGIN_CHECK -> 90_000L
            FailureDiagnosis.FORBIDDEN_403, FailureDiagnosis.EXPIRED_SIGNATURE -> 45_000L
            FailureDiagnosis.NETWORK_TIMEOUT -> 20_000L
            FailureDiagnosis.CODEC_OR_RANGE_ERROR -> 15_000L
            FailureDiagnosis.UNAVAILABLE -> 10_000L
        } * m.consecutiveFailures.coerceIn(1, 3)
        m.cooldownUntilMs = now + cooldownMs
    }

    fun excludeClientTemporarily(
        videoId: String,
        clientName: String,
        ttlMs: Long = CLIENT_EXCLUDE_TTL_MS
    ) {
        val cleanId = videoId.trim()
        val cleanClient = clientName.trim().uppercase()
        if (cleanId.isBlank() || cleanClient.isBlank()) return
        excludedClientUntilByKey["$cleanId|$cleanClient"] = clockMs() + ttlMs.coerceAtLeast(1_000L)
    }

    fun isClientExcluded(videoId: String, clientName: String): Boolean {
        val cleanId = videoId.trim()
        val cleanClient = clientName.trim().uppercase()
        if (cleanId.isBlank() || cleanClient.isBlank()) return false
        val key = "$cleanId|$cleanClient"
        val until = excludedClientUntilByKey[key] ?: return false
        val now = clockMs()
        if (now >= until) {
            excludedClientUntilByKey.remove(key)
            return false
        }
        return true
    }

    fun getExcludedClients(videoId: String): Set<String> {
        val cleanId = videoId.trim()
        if (cleanId.isBlank()) return emptySet()
        val prefix = "$cleanId|"
        val now = clockMs()
        val excluded = mutableSetOf<String>()
        val iter = excludedClientUntilByKey.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (entry.key.startsWith(prefix)) {
                if (now >= entry.value) {
                    iter.remove()
                } else {
                    excluded.add(entry.key.removePrefix(prefix))
                }
            }
        }
        return excluded
    }

    fun markVideoPlaybackFailure(
        videoId: String,
        code: Int? = null,
        message: String? = null,
        clientName: String? = null
    ): FailureDiagnosis {
        val diagnosis = diagnoseError(code, message)
        val lastStrategy = lastStrategyByVideoId[videoId]
        if (lastStrategy != null) {
            failedStrategiesByVideoId.getOrPut(videoId) { ConcurrentHashMap.newKeySet() }.add(lastStrategy)
            recordFailure(lastStrategy, diagnosis)
        }
        val effectiveClient = clientName?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
            ?: lastClientNameByVideoId[videoId]
            ?: lastStrategy?.let(::defaultClientNameForStrategy)
        if (!effectiveClient.isNullOrBlank()) {
            excludeClientTemporarily(videoId, effectiveClient)
        }
        return diagnosis
    }

    fun getFailedStrategies(videoId: String): Set<YouTubeResolutionStrategy> {
        return failedStrategiesByVideoId[videoId]?.toSet().orEmpty()
    }

    fun canAttemptAutoHeal(videoId: String, maxAttempts: Int = 3): Boolean {
        val count = healingAttemptCountByVideoId.getOrPut(videoId) { AtomicInteger(0) }.incrementAndGet()
        return count <= maxAttempts
    }

    /**
     * Full reset of one video's recovery budget: attempt count, failed
     * strategies, and temporarily excluded clients. Call this only once
     * the track has genuinely played (sustained playback), never on a
     * mere successful resolve, or a stream that plays briefly then
     * errors would re-arm healing forever.
     */
    fun resetHealingAttempts(videoId: String) {
        val cleanId = videoId.trim()
        if (cleanId.isBlank()) return
        healingAttemptCountByVideoId.remove(cleanId)
        failedStrategiesByVideoId.remove(cleanId)
        val prefix = "$cleanId|"
        excludedClientUntilByKey.keys.removeIf { it.startsWith(prefix) }
    }

    fun getLastStrategy(videoId: String): YouTubeResolutionStrategy? = lastStrategyByVideoId[videoId]

    fun getLastClientName(videoId: String): String? = lastClientNameByVideoId[videoId]

    fun rankedTopLevelPhases(
        excludeStrategy: YouTubeResolutionStrategy? = null,
        excludeStrategies: Set<YouTubeResolutionStrategy> = emptySet()
    ): List<YouTubeResolutionStrategy> {
        val now = clockMs()
        val excluded = excludeStrategies + listOfNotNull(excludeStrategy)
        val orderedCandidates = listOf(
            YouTubeResolutionStrategy.NEWPIPE_EXTRACTOR,
            YouTubeResolutionStrategy.INNERTUBE_ANDROID_VR,
            YouTubeResolutionStrategy.INNERTUBE_TV_EMBED,
            YouTubeResolutionStrategy.MIRROR_INVIDIOUS,
            YouTubeResolutionStrategy.MIRROR_PIPED,
            YouTubeResolutionStrategy.INNERTUBE_IOS,
            YouTubeResolutionStrategy.WEBVIEW_EXTRACTOR,
            YouTubeResolutionStrategy.CROSS_PLATFORM_MATCH
        )
        val remaining = orderedCandidates
            .filter { it !in excluded }
            .sortedByDescending { scoreStrategy(it, now) }
        return if (YouTubeResolutionStrategy.CROSS_PLATFORM_MATCH in remaining) {
            remaining
        } else {
            remaining + YouTubeResolutionStrategy.CROSS_PLATFORM_MATCH
        }
    }

    fun rankedInnerTubeClientNames(
        excludeStrategy: YouTubeResolutionStrategy? = null,
        excludeStrategies: Set<YouTubeResolutionStrategy> = emptySet(),
        excludedClientNames: Set<String> = emptySet()
    ): List<YouTubeResolutionStrategy> {
        val now = clockMs()
        val excluded = excludeStrategies + listOfNotNull(excludeStrategy)
        val normalizedExcludedClients = excludedClientNames.map { it.trim().uppercase() }.toSet()
        val clients = listOf(
            YouTubeResolutionStrategy.INNERTUBE_ANDROID_VR,
            YouTubeResolutionStrategy.INNERTUBE_WEB_EMBEDDED,
            YouTubeResolutionStrategy.INNERTUBE_TVHTML5,
            YouTubeResolutionStrategy.INNERTUBE_TV_EMBED,
            YouTubeResolutionStrategy.INNERTUBE_VISIONOS,
            YouTubeResolutionStrategy.INNERTUBE_ANDROID_MUSIC,
            YouTubeResolutionStrategy.INNERTUBE_ANDROID,
            YouTubeResolutionStrategy.INNERTUBE_MWEB,
            YouTubeResolutionStrategy.INNERTUBE_CREATOR,
            YouTubeResolutionStrategy.INNERTUBE_IOS,
            YouTubeResolutionStrategy.INNERTUBE_WEB
        )
        return clients
            .filter { strategy ->
                strategy !in excluded &&
                    (defaultClientNameForStrategy(strategy)?.let { it !in normalizedExcludedClients } ?: true)
            }
            .sortedByDescending { scoreStrategy(it, now) }
    }

    fun healthSnapshots(): List<StrategyHealthSnapshot> {
        val now = clockMs()
        return YouTubeResolutionStrategy.entries.map { strategy ->
            val m = metricsByStrategy.getOrPut(strategy) { MutableMetrics() }
            StrategyHealthSnapshot(
                strategy = strategy,
                score = scoreStrategy(strategy, now),
                successCount = m.successes.get(),
                failureCount = m.failures.get(),
                isInCooldown = m.cooldownUntilMs > now
            )
        }.sortedByDescending { it.score }
    }

    private fun scoreStrategy(strategy: YouTubeResolutionStrategy, nowMs: Long): Double {
        val m = metricsByStrategy.getOrPut(strategy) { MutableMetrics() }
        val s = m.successes.get().toDouble()
        val f = m.failures.get().toDouble()
        val total = s + f
        // Bayesian prior smooths cold-start reliability toward native/VR/mirror priorities
        val prior = when (strategy) {
            YouTubeResolutionStrategy.NEWPIPE_EXTRACTOR -> 0.86
            YouTubeResolutionStrategy.INNERTUBE_ANDROID_VR -> 0.84
            YouTubeResolutionStrategy.INNERTUBE_WEB_EMBEDDED -> 0.78
            YouTubeResolutionStrategy.INNERTUBE_TVHTML5 -> 0.76
            YouTubeResolutionStrategy.INNERTUBE_TV_EMBED -> 0.75
            YouTubeResolutionStrategy.INNERTUBE_VISIONOS -> 0.74
            YouTubeResolutionStrategy.MIRROR_INVIDIOUS -> 0.72
            YouTubeResolutionStrategy.MIRROR_PIPED -> 0.70
            YouTubeResolutionStrategy.INNERTUBE_ANDROID_MUSIC -> 0.68
            YouTubeResolutionStrategy.INNERTUBE_IOS -> 0.66
            YouTubeResolutionStrategy.INNERTUBE_CREATOR -> 0.65
            YouTubeResolutionStrategy.INNERTUBE_ANDROID -> 0.64
            YouTubeResolutionStrategy.INNERTUBE_MWEB -> 0.62
            YouTubeResolutionStrategy.INNERTUBE_WEB -> 0.60
            YouTubeResolutionStrategy.CROSS_PLATFORM_MATCH -> 0.56
            YouTubeResolutionStrategy.WEBVIEW_EXTRACTOR -> 0.48
        }
        val posteriorRate = (s + prior * 4.0) / (total + 4.0)
        val latencyPenalty = (m.avgLatencyMs / 2500.0).coerceIn(0.0, 0.35)
        val cooldownPenalty = if (m.cooldownUntilMs > nowMs) 1.5 else 0.0
        val consecutivePenalty = (m.consecutiveFailures * 0.18).coerceAtMost(0.75)
        return (posteriorRate * 100.0) - (latencyPenalty * 20.0) - (cooldownPenalty * 50.0) - (consecutivePenalty * 30.0)
    }

    companion object {
        const val CLIENT_EXCLUDE_TTL_MS = 10L * 60_000L

        fun defaultClientNameForStrategy(strategy: YouTubeResolutionStrategy): String? = when (strategy) {
            YouTubeResolutionStrategy.INNERTUBE_ANDROID_VR -> "ANDROID_VR"
            YouTubeResolutionStrategy.INNERTUBE_IOS -> "IOS"
            YouTubeResolutionStrategy.INNERTUBE_VISIONOS -> "VISIONOS"
            YouTubeResolutionStrategy.INNERTUBE_ANDROID_MUSIC -> "ANDROID_MUSIC"
            YouTubeResolutionStrategy.INNERTUBE_ANDROID -> "ANDROID"
            YouTubeResolutionStrategy.INNERTUBE_CREATOR -> "ANDROID_CREATOR"
            YouTubeResolutionStrategy.INNERTUBE_TV_EMBED -> "TVHTML5_SIMPLY_EMBEDDED_PLAYER"
            YouTubeResolutionStrategy.INNERTUBE_WEB_EMBEDDED -> "WEB_EMBEDDED_PLAYER"
            YouTubeResolutionStrategy.INNERTUBE_TVHTML5 -> "TVHTML5"
            YouTubeResolutionStrategy.INNERTUBE_MWEB -> "MWEB"
            YouTubeResolutionStrategy.INNERTUBE_WEB -> "WEB_REMIX"
            else -> null
        }
    }
}
