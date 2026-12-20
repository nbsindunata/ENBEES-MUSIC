package com.example.data.online

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.squareup.moshi.Moshi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import java.io.IOException

internal class GeminiAiRunner(
    private val tag: String,
    private val schema: Schema,
    private val maxOutputTokens: Int = 4096,
    private val primaryTimeoutMs: Long = DEFAULT_PRIMARY_TIMEOUT_MS,
    private val fallbackTimeoutMs: Long = DEFAULT_FALLBACK_TIMEOUT_MS
) {
    private fun buildModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = this@GeminiAiRunner.maxOutputTokens
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            }
        )

    private val primaryModel by lazy { buildModel("gemini-4-hydrogen", ThinkingLevel.LOW) }
    private val fallbackModel by lazy { buildModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL) }

    suspend fun generateJson(prompt: String): String {
        val model = runWithFallback { candidate ->
            val buffer = StringBuilder()
            candidate.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }
        return model
    }

    private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
        try {
            return withTimeout(primaryTimeoutMs) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(tag, "Primary AI model timed out; failing over to flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(tag, "Primary AI model hit transient error; failing over to flash-lite", e)
        }
        return withTimeout(fallbackTimeoutMs) { block(fallbackModel) }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException || e is IOException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    companion object {
        private const val DEFAULT_PRIMARY_TIMEOUT_MS = 12_000L
        private const val DEFAULT_FALLBACK_TIMEOUT_MS = 16_000L
        private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
            "unavailable", "overloaded", "high demand", "resource exhausted",
            "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
        )

        val jsonAdapter by lazy { Moshi.Builder().build().adapter(Any::class.java) }
    }
}
