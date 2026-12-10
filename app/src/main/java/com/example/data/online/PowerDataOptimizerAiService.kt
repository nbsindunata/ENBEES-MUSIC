package com.example.data.online

import android.util.Log
import com.google.firebase.ai.type.Schema
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException

data class PowerDataUsageSnapshot(
    val isPowerDataSaverCurrentlyOn: Boolean,
    val autoFetchLyricsEnabled: Boolean,
    val autoCheckUpdatesEnabled: Boolean,
    val smartShuffleEnabled: Boolean,
    val isCurrentlyOnlineMode: Boolean,
    val isMeteredNetwork: Boolean,
    val batteryLevelPercent: Int,
    val isCharging: Boolean,
    val cachedTracksCount: Int,
    val appLanguageCode: String
)

data class PowerDataOptimizationResult(
    val recommendedPowerDataSaver: Boolean,
    val recommendedAutoLyrics: Boolean,
    val recommendedAutoUpdateCheck: Boolean,
    val summary: String,
    val tips: List<String>
)

class PowerDataOptimizerAiService {

    private val responseSchema = Schema.obj(
        properties = mapOf(
            "recommendedPowerDataSaver" to Schema.boolean("Whether Data & Battery Saver mode should be enabled"),
            "recommendedAutoLyrics" to Schema.boolean("Whether background automatic online lyrics fetching should be active"),
            "recommendedAutoUpdateCheck" to Schema.boolean("Whether automatic update checks on settings open should be active"),
            "summary" to Schema.string("Concise 1-2 sentence optimization verdict in the user's requested language"),
            "tips" to Schema.array(
                items = Schema.string("Short actionable tip for saving battery and mobile data"),
                description = "Up to 3 concise battery and data optimization recommendations"
            )
        )
    )

    private val aiRunner by lazy { GeminiAiRunner(TAG, responseSchema) }

    suspend fun optimizePowerAndData(snapshot: PowerDataUsageSnapshot): Result<PowerDataOptimizationResult> {
        val targetLang = if (snapshot.appLanguageCode.equals("id", ignoreCase = true)) {
            "Indonesian"
        } else {
            "English"
        }
        val prompt = buildString {
            appendLine("You are the Enbees Music battery & mobile-data optimization advisor.")
            appendLine("Analyze the current device & app telemetry and pick the optimal power/data configuration so the app uses zero unnecessary idle data or battery.")
            appendLine()
            appendLine("Device & App Telemetry:")
            appendLine("- Metered Mobile Data: ${snapshot.isMeteredNetwork}")
            appendLine("- Battery Level: ${snapshot.batteryLevelPercent}% (Charging: ${snapshot.isCharging})")
            appendLine("- Current Power & Data Saver: ${snapshot.isPowerDataSaverCurrentlyOn}")
            appendLine("- Current Auto-Fetch Lyrics: ${snapshot.autoFetchLyricsEnabled}")
            appendLine("- Current Auto Update Check: ${snapshot.autoCheckUpdatesEnabled}")
            appendLine("- Smart Shuffle Enabled: ${snapshot.smartShuffleEnabled}")
            appendLine("- Online Mode Active: ${snapshot.isCurrentlyOnlineMode}")
            appendLine("- Downloaded / Local Cached Tracks: ${snapshot.cachedTracksCount}")
            appendLine()
            appendLine("Rules:")
            appendLine("1. Recommend recommendedPowerDataSaver=true when on metered data, battery <= 50%, not charging, or when maximizing battery & data efficiency.")
            appendLine("2. Set recommendedAutoLyrics=false if saving mobile data/battery matters so lyrics only fetch manually on demand.")
            appendLine("3. Set recommendedAutoUpdateCheck=false to eliminate background Settings checks when saving data/battery.")
            appendLine("4. Write summary and up to 3 concise tips strictly in $targetLang.")
        }

        return try {
            val rawJson = aiRunner.generateJson(prompt)
            if (rawJson.isBlank()) {
                return Result.failure(IllegalStateException("AI returned an empty optimization response."))
            }
            val parsed = parseRecommendationJson(rawJson)
                ?: return Result.failure(IllegalStateException("Unable to parse AI power optimization response."))
            Result.success(parsed)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Power/data AI optimization timed out", e)
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Power/data AI optimization failed", e)
            Result.failure(e)
        }
    }

    companion object {
        private const val TAG = "PowerDataOptimizerAi"

        fun parseRecommendationJson(rawJson: String): PowerDataOptimizationResult? {
            val trimmed = rawJson.trim()
            if (trimmed.isBlank()) return null
            return runCatching {
                val root = GeminiAiRunner.jsonAdapter.fromJson(trimmed) as? Map<*, *> ?: return@runCatching null
                val saver = root["recommendedPowerDataSaver"] as? Boolean ?: true
                val autoLyrics = root["recommendedAutoLyrics"] as? Boolean ?: false
                val autoUpdate = root["recommendedAutoUpdateCheck"] as? Boolean ?: false
                val summary = (root["summary"] as? String).orEmpty().trim()
                val tips = (root["tips"] as? List<*>)
                    ?.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotBlank() } }
                    ?.take(3)
                    ?: emptyList()
                if (summary.isBlank() && tips.isEmpty()) return@runCatching null
                PowerDataOptimizationResult(
                    recommendedPowerDataSaver = saver,
                    recommendedAutoLyrics = autoLyrics,
                    recommendedAutoUpdateCheck = autoUpdate,
                    summary = summary,
                    tips = tips
                )
            }.getOrNull()
        }
    }
}
