package com.example.data.lyrics

import android.util.Log
import com.example.data.online.GeminiAiRunner
import com.google.firebase.ai.type.Schema
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import java.util.concurrent.ConcurrentHashMap

class LyricsTranslatorService {
    private val cache = ConcurrentHashMap<String, Map<Int, String>>()

    private val responseSchema = Schema.obj(
        properties = mapOf(
            "translations" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "index" to Schema.integer("Original 0-based line index"),
                        "text" to Schema.string("Natural poetic translation matching the original line")
                    )
                ),
                description = "Translated lines preserving exact indices"
            )
        )
    )

    private val aiRunner by lazy { GeminiAiRunner(TAG, responseSchema, maxOutputTokens = 4096) }

    suspend fun translateLines(
        cacheKey: String,
        lines: List<String>,
        targetLanguageCode: String,
        songTitle: String,
        songArtist: String
    ): Result<Map<Int, String>> {
        if (lines.isEmpty()) return Result.success(emptyMap())
        val key = "$cacheKey|$targetLanguageCode"
        cache[key]?.let { return Result.success(it) }

        val targetLangName = when (targetLanguageCode.lowercase()) {
            "id" -> "Indonesian"
            "en" -> "English"
            "ja" -> "Japanese"
            "ko" -> "Korean"
            "es" -> "Spanish"
            "de" -> "German"
            else -> "Indonesian"
        }

        val sample = lines.take(120).mapIndexed { idx, text -> "$idx: $text" }.joinToString("\n")
        val prompt = buildString {
            appendLine("Translate the following song lyrics naturally and poetically into $targetLangName.")
            appendLine("Song: $songTitle by $songArtist")
            appendLine("Keep the same emotional tone and concise line length for karaoke display.")
            appendLine("If a line is already in $targetLangName, provide a very brief natural paraphrase or keep it unchanged.")
            appendLine("Return every line index accurately in the translations array.")
            appendLine()
            appendLine(sample)
        }

        return try {
            val rawJson = aiRunner.generateJson(prompt)
            val parsed = parseTranslationJson(rawJson)
            if (parsed.isEmpty()) {
                Result.failure(IllegalStateException("Translation returned empty content."))
            } else {
                cache[key] = parsed
                Result.success(parsed)
            }
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "Lyrics translation timed out", e)
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Lyrics translation failed", e)
            Result.failure(e)
        }
    }

    companion object {
        private const val TAG = "LyricsTranslator"

        fun resolveTargetLanguage(appLanguageCode: String, sampleLines: List<String>): String {
            val sample = sampleLines.take(12).joinToString(" ").lowercase()
            val commonIndonesian = listOf("aku", "kamu", "yang", "dan", "tidak", "cinta", "hati", "rindu", "kita", "dengan", "untuk", "bila", "akan", "dalam")
            val indoHits = commonIndonesian.count { word ->
                Regex("""\b$word\b""").containsMatchIn(sample)
            }
            return when {
                appLanguageCode.equals("id", ignoreCase = true) && indoHits >= 3 -> "en"
                appLanguageCode.equals("en", ignoreCase = true) && indoHits == 0 -> "id"
                appLanguageCode.equals("id", ignoreCase = true) -> "id"
                else -> appLanguageCode.ifBlank { "id" }
            }
        }

        fun parseTranslationJson(rawJson: String): Map<Int, String> {
            val trimmed = rawJson.trim()
            if (trimmed.isBlank()) return emptyMap()
            return runCatching {
                val root = GeminiAiRunner.jsonAdapter.fromJson(trimmed) as? Map<*, *> ?: return@runCatching emptyMap()
                val arr = root["translations"] as? List<*> ?: return@runCatching emptyMap()
                buildMap {
                    arr.forEach { entry ->
                        val obj = entry as? Map<*, *> ?: return@forEach
                        val idx = (obj["index"] as? Number)?.toInt() ?: return@forEach
                        val txt = (obj["text"] as? String)?.trim().orEmpty()
                        if (idx >= 0 && txt.isNotBlank()) put(idx, txt)
                    }
                }
            }.getOrDefault(emptyMap())
        }
    }
}
