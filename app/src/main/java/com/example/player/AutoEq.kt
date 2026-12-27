package com.example.player

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Headphone correction profiles from the open AutoEq database
 * (github.com/jaakkopasanen/AutoEq, results/INDEX.md). Only the chosen
 * model's FixedBandEQ.txt is fetched, then cached in preferences, so the
 * APK stays small. FixedBandEQ uses exactly Enbees' 10 EQ frequencies
 * (31/62/125/250/500/1k/2k/4k/8k/16k Hz), so gains map 1:1 onto the
 * own DSP bands. Original Enbees code; profile data is AutoEq's.
 */
data class AutoEqModel(
    val name: String,
    val source: String,
    /** Path under results/, e.g. "oratory1990/over-ear/Sennheiser HD 600". */
    val path: String
)

object AutoEqFetcher {
    private const val RAW_BASE =
        "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/"
    private const val INDEX_URL = RAW_BASE + "INDEX.md"
    private const val INDEX_CACHE_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

    @Volatile
    private var cachedIndex: List<AutoEqModel>? = null

    // - [Sennheiser HD 600](./oratory1990/over-ear/Sennheiser%20HD%20600) by oratory1990
    private val indexLineRegex = Regex("""^- \[(.+?)]\(\./(.+?)\) by (.+?)(?: on .+)?$""")

    // Filter 1: ON PK Fc 31 Hz Gain 6.9 dB Q 1.41
    private val filterRegex =
        Regex("""Filter \d+:\s+ON\s+\w+\s+Fc\s+(\d+(?:\.\d+)?)\s+Hz\s+Gain\s+(-?\d+(?:\.\d+)?)\s+dB""")

    private fun fetchText(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 12000
        connection.setRequestProperty("User-Agent", "EnbeesMusic")
        return try {
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun parseIndex(text: String): List<AutoEqModel> =
        text.lineSequence().mapNotNull { line ->
            val match = indexLineRegex.find(line.trim()) ?: return@mapNotNull null
            val (name, encodedPath, source) = match.destructured
            AutoEqModel(
                name = name.trim(),
                source = source.trim(),
                path = decodePath(encodedPath)
            )
        }.toList()

    private fun decodePath(encoded: String): String =
        encoded.split('/').joinToString("/") { segment ->
            java.net.URLDecoder.decode(segment.replace("+", "%2B"), "UTF-8")
        }

    private fun encodePath(path: String): String =
        path.split('/').joinToString("/") { segment ->
            URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
        }

    /**
     * Loads the model index: memory first, then the on-disk cache in
     * [cacheDir] (refreshed when older than a week), then the network.
     * A stale disk cache still wins over a failed network fetch.
     */
    fun loadIndex(cacheDir: File): List<AutoEqModel> {
        cachedIndex?.let { return it }
        val cacheFile = File(cacheDir, "autoeq_index.md")
        val cacheFresh = cacheFile.exists() &&
            System.currentTimeMillis() - cacheFile.lastModified() < INDEX_CACHE_MAX_AGE_MS
        if (cacheFresh) {
            val parsed = parseIndex(cacheFile.readText())
            if (parsed.isNotEmpty()) {
                cachedIndex = parsed
                return parsed
            }
        }
        val fetched = runCatching { fetchText(INDEX_URL) }.getOrNull()
        if (fetched != null) {
            val parsed = parseIndex(fetched)
            if (parsed.isNotEmpty()) {
                runCatching { cacheFile.writeText(fetched) }
                cachedIndex = parsed
                return parsed
            }
        }
        if (cacheFile.exists()) {
            val parsed = parseIndex(cacheFile.readText())
            if (parsed.isNotEmpty()) {
                cachedIndex = parsed
                return parsed
            }
        }
        return emptyList()
    }

    /** Case-insensitive contains search; exact-prefix matches first. */
    fun search(cacheDir: File, query: String, limit: Int = 12): List<AutoEqModel> {
        val q = query.trim().lowercase()
        if (q.length < 2) return emptyList()
        return loadIndex(cacheDir)
            .filter { it.name.lowercase().contains(q) }
            .sortedWith(
                compareByDescending<AutoEqModel> { it.name.lowercase().startsWith(q) }
                    .thenBy { it.name.length }
                    .thenBy { it.name.lowercase() }
            )
            .take(limit)
    }

    /**
     * Fetches the model's FixedBandEQ.txt and returns 10 gains (dB) in
     * Enbees band order, or null when the fetch/parse fails. The file
     * prefix is the model folder name, e.g. "Sennheiser HD 600
     * FixedBandEQ.txt".
     */
    fun fetchCorrectionGains(model: AutoEqModel): FloatArray? {
        val folderName = model.path.substringAfterLast('/')
        val url = RAW_BASE + encodePath(model.path) + "/" +
            encodePath("$folderName FixedBandEQ.txt")
        val text = runCatching { fetchText(url) }.getOrNull() ?: return null
        val byFrequency = filterRegex.findAll(text).mapNotNull { match ->
            val freq = match.groupValues[1].toFloatOrNull() ?: return@mapNotNull null
            val gain = match.groupValues[2].toFloatOrNull() ?: return@mapNotNull null
            freq to gain
        }.toList()
        if (byFrequency.isEmpty()) return null
        return FloatArray(EnbeesDspBus.frequencies.size) { band ->
            val target = EnbeesDspBus.frequencies[band]
            byFrequency.minByOrNull { kotlin.math.abs(it.first - target) }
                ?.second?.coerceIn(-12f, 12f) ?: 0f
        }
    }
}
