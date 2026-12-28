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

/**
 * An AutoEq profile offered for a detected device. [exactMatch] is true
 * only when the device name really is that model; otherwise [model] is
 * the nearest same-brand profile and must be presented as an estimate,
 * never as the device's own correction.
 */
data class AutoEqSuggestion(
    val deviceName: String,
    val deviceKindLabel: String,
    val model: AutoEqModel,
    val exactMatch: Boolean
)

object AutoEqMatcher {

    private val stopWords = setOf(
        "bluetooth", "headset", "headphones", "headphone", "earbuds",
        "earbud", "tws", "wireless", "audio", "le", "true", "stereo"
    )

    // Brand aliases Android device names use without the parent brand,
    // e.g. a TWS reports "soundcore A20i" while AutoEq lists it under
    // "Anker Soundcore ...".
    private val brandAliases = mapOf(
        "soundcore" to "anker"
    )

    private fun tokens(name: String): List<String> {
        val base = name.lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .split(' ')
            .filter { it.isNotBlank() && it !in stopWords }
        val expanded = base.toMutableList()
        for (token in base) {
            brandAliases[token]?.let { alias ->
                if (alias !in expanded) expanded.add(alias)
            }
        }
        return expanded
    }

    private fun isCodeToken(token: String): Boolean =
        token.any { it.isDigit() } && token.any { it.isLetter() }

    private val codeRegex = Regex("^([a-z]*)(\\d+)([a-z]*)$")

    /** How close two model codes are, e.g. a20i vs p25i or c30i. */
    private fun codeCloseness(deviceCode: String, modelCode: String): Double {
        if (deviceCode == modelCode) return 50.0
        val device = codeRegex.find(deviceCode) ?: return 0.0
        val model = codeRegex.find(modelCode) ?: return 0.0
        var score = 0.0
        if (device.groupValues[1].isNotEmpty() &&
            device.groupValues[1] == model.groupValues[1]
        ) {
            score += 4.0
        }
        if (device.groupValues[3].isNotEmpty() &&
            device.groupValues[3] == model.groupValues[3]
        ) {
            score += 4.0
        }
        val diff = kotlin.math.abs(
            device.groupValues[2].toInt() - model.groupValues[2].toInt()
        )
        score += maxOf(0.0, 10.0 - diff / 5.0)
        return score
    }

    private fun sourceRank(source: String): Int = when {
        source.contains("oratory", ignoreCase = true) -> 3
        source.contains("rtings", ignoreCase = true) -> 2
        source.contains("kuulokenurkka", ignoreCase = true) -> 1
        else -> 0
    }

    /**
     * Finds the AutoEq profile for a detected [deviceName]: the exact
     * model when the database has it, otherwise the nearest same-brand
     * profile (closest model code), or null when nothing shares even a
     * brand token with the device. Blocking; call off the main thread.
     */
    fun suggestForDevice(
        cacheDir: File,
        deviceName: String,
        deviceKindLabel: String
    ): AutoEqSuggestion? {
        val deviceTokens = tokens(deviceName)
        if (deviceTokens.isEmpty()) return null
        val deviceSet = deviceTokens.toSet()
        val deviceCodes = deviceTokens.filter { isCodeToken(it) }

        data class Scored(
            val model: AutoEqModel,
            val score: Double,
            val exact: Boolean
        )

        val scored = AutoEqFetcher.loadIndex(cacheDir).mapNotNull { model ->
            val modelTokens = tokens(model.name)
            if (modelTokens.isEmpty()) return@mapNotNull null
            val modelSet = modelTokens.toSet()
            val overlap = modelSet intersect deviceSet
            val modelCodes = modelTokens.filter { isCodeToken(it) }
            // A device reporting only its model code ("A20i") shares no
            // brand token with any profile; allow it to match on a very
            // close code alone instead of offering nothing.
            val codeOnlyDevice = deviceTokens.all { isCodeToken(it) }
            val bestCodeCloseness =
                if (deviceCodes.isNotEmpty() && modelCodes.isNotEmpty()) {
                    deviceCodes.maxOf { deviceCode ->
                        modelCodes.maxOf { modelCode ->
                            codeCloseness(deviceCode, modelCode)
                        }
                    }
                } else {
                    0.0
                }
            if (overlap.isEmpty() &&
                !(codeOnlyDevice && bestCodeCloseness >= 12.0)
            ) {
                return@mapNotNull null
            }
            val exact = modelSet == deviceSet ||
                deviceSet.containsAll(modelSet) ||
                (modelSet.containsAll(deviceSet) && deviceSet.size >= 2 &&
                    deviceSet.any { token -> token.any { it.isDigit() } })
            var score = overlap.size * 10.0 + bestCodeCloseness
            // Extra model words the device does not have (a different
            // sub-line such as "Life") make it a worse nearest guess.
            score -= (modelSet - deviceSet).size * 1.5
            if (!exact && score < 10.0) return@mapNotNull null
            Scored(model, score, exact)
        }
        if (scored.isEmpty()) return null

        // One entry per model name; the same model measured by several
        // sources should be offered once, best source first.
        val best = scored
            .groupBy { it.model.name.lowercase() }
            .values
            .map { group ->
                group.maxWithOrNull(
                    compareBy<Scored> { it.score }
                        .thenBy { sourceRank(it.model.source) }
                )!!
            }
            .maxWithOrNull(
                compareBy<Scored> { it.exact }
                    .thenBy { it.score }
                    .thenBy { sourceRank(it.model.source) }
                    .thenBy { -it.model.name.length }
            ) ?: return null

        return AutoEqSuggestion(
            deviceName = deviceName,
            deviceKindLabel = deviceKindLabel,
            model = best.model,
            exactMatch = best.exact
        )
    }
}
