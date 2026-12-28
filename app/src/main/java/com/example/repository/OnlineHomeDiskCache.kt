package com.example.repository

import com.example.data.local.TrackEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Persistent Online Home paint cache.
//
// The home bundle used to live only in an in-memory map, so every
// cold start (and every process death while the app sat in recents)
// repainted from the network: chart page, chart playlist, fallback
// searches and artwork enrichment all over again, spinner first.
// That is why reopening the app always loaded slowly even though
// the same home had been on screen minutes earlier.
//
// The last complete-or-fallback bundle is now also written to one
// small JSON file per home plan (no-Taste, or one Taste selection).
// On open it paints instantly and the network refresh runs behind
// it; a bundle younger than the in-memory TTL and built from the
// official charts skips the refresh entirely. A fallback bundle
// (chart failed, search answered) still paints, but always
// refreshes so the chart is retried. Sections are stored as track
// uri lists so shelf labels and contents survive the restart
// exactly as they were shown. Any read/write failure is silent:
// the network path is the fallback, never a crash.

internal data class HomeDiskCacheEntry(
    val timestampMs: Long,
    val bundle: OnlineSearchResultBundle,
    val homeComplete: Boolean
)

private fun OnlineStreamRepository.homeDiskCacheFile(cacheKey: String): File? =
    appContext?.let {
        File(it.filesDir, "online_home_${cacheKey.hashCode()}.json")
    }

internal fun OnlineStreamRepository.readHomeDiskCache(
    cacheKey: String
): HomeDiskCacheEntry? = runCatching {
    val file = homeDiskCacheFile(cacheKey)?.takeIf { it.isFile }
        ?: return@runCatching null
    val root = JSONObject(file.readText())
    if (root.optString("key") != cacheKey) return@runCatching null
    val tracksJson = root.optJSONArray("tracks") ?: return@runCatching null
    val tracks = buildList {
        for (i in 0 until tracksJson.length()) {
            val obj = tracksJson.optJSONObject(i) ?: continue
            val uri = obj.optString("uri").trim()
            val title = obj.optString("title").trim()
            if (uri.isBlank() || title.isBlank()) continue
            add(
                TrackEntity(
                    uriString = uri,
                    title = title,
                    artist = obj.optString("artist").ifBlank { "Artis Online" },
                    album = obj.optString("album").ifBlank { "YouTube" },
                    durationMs = obj.optLong("durationMs", 0L),
                    folderName = obj.optString("folder")
                        .ifBlank { "${ONLINE_PLATFORM_PREFIX}YOUTUBE" },
                    filePath = obj.optString("artwork"),
                    mimeType = obj.optString("mime").ifBlank { "audio/mp4" },
                    formatLabel = obj.optString("format").ifBlank { "AAC" },
                    sampleRateHz = obj.optInt("sampleRateHz", 44100),
                    bitDepth = obj.optInt("bitDepth", 16),
                    bitrateKbps = obj.optInt("bitrateKbps", 128),
                    channels = 2,
                    fileSizeBytes = obj.optLong("fileSizeBytes", 0L),
                    isLossless = obj.optBoolean("lossless", false),
                    isHiRes = obj.optBoolean("hiRes", false)
                )
            )
        }
    }
    if (tracks.isEmpty()) return@runCatching null
    val byUri = tracks.associateBy { it.uriString }
    val sectionsJson = root.optJSONArray("sections") ?: JSONArray()
    val sections = buildList {
        for (i in 0 until sectionsJson.length()) {
            val obj = sectionsJson.optJSONObject(i) ?: continue
            val label = obj.optString("label").trim()
            val uris = obj.optJSONArray("uris") ?: continue
            val sectionTracks = buildList {
                for (j in 0 until uris.length()) {
                    byUri[uris.optString(j)]?.let(::add)
                }
            }
            if (label.isNotBlank() && sectionTracks.isNotEmpty()) {
                add(OnlineHomeSection(label, sectionTracks))
            }
        }
    }
    HomeDiskCacheEntry(
        timestampMs = root.optLong("timestampMs", 0L),
        bundle = OnlineSearchResultBundle(tracks, emptyList(), sections),
        homeComplete = root.optBoolean("homeComplete", true)
    )
}.getOrNull()

internal fun OnlineStreamRepository.writeHomeDiskCache(
    cacheKey: String,
    bundle: OnlineSearchResultBundle,
    homeComplete: Boolean
) {
    runCatching {
        val file = homeDiskCacheFile(cacheKey) ?: return@runCatching
        val tracksJson = JSONArray()
        for (track in bundle.tracks) {
            tracksJson.put(JSONObject().apply {
                put("uri", track.uriString)
                put("title", track.title)
                put("artist", track.artist)
                put("album", track.album)
                put("durationMs", track.durationMs)
                put("folder", track.folderName)
                put("artwork", track.filePath)
                put("mime", track.mimeType)
                put("format", track.formatLabel)
                put("sampleRateHz", track.sampleRateHz)
                put("bitDepth", track.bitDepth)
                put("bitrateKbps", track.bitrateKbps)
                put("fileSizeBytes", track.fileSizeBytes)
                put("lossless", track.isLossless)
                put("hiRes", track.isHiRes)
            })
        }
        val sectionsJson = JSONArray()
        for (section in bundle.homeSections) {
            sectionsJson.put(JSONObject().apply {
                put("label", section.title)
                put("uris", JSONArray().apply {
                    section.tracks.forEach { put(it.uriString) }
                })
            })
        }
        val root = JSONObject().apply {
            put("key", cacheKey)
            put("timestampMs", System.currentTimeMillis())
            put("homeComplete", homeComplete)
            put("tracks", tracksJson)
            put("sections", sectionsJson)
        }
        // Write-then-rename so a process death mid-write can never
        // leave a truncated file that paints a broken home.
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(root.toString())
        if (!tmp.renameTo(file)) {
            file.writeText(root.toString())
            tmp.delete()
        }
    }
}

// retry build marker
