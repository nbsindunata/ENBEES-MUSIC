package com.example.repository

import com.example.data.local.TrackEntity
import org.json.JSONArray
import org.json.JSONObject

// Official YouTube Music Charts (browse FEmusic_charts), prepared
// 2026-12-28. NOT verified live: music.youtube.com is unreachable
// from the development environment, so the request and response
// shapes below follow the documented InnerTube charts structure
// (country selected through formData.selectedValues, ZZ = Global;
// the page carries carousels of chart playlists plus a top-artists
// shelf, not a plain song list). The caller therefore treats an
// empty or thin result as failure and falls back to the previous
// search-based home, so a wrong guess here can never blank the
// home. First device test decides whether the content is really
// the official trending list.

internal data class ChartPlaylistCandidate(
    val title: String,
    val browseId: String,
    val score: Int
)

internal object OnlineStreamChartsParser {

    /**
     * Every chart playlist on the Charts page, best first. Only
     * playlist items count: their navigation endpoint browses a
     * VL-prefixed playlist (or watches a PL playlist). Artist
     * items browse a UC channel and album charts are skipped, so
     * neither can be mistaken for the trending song list.
     */
    fun chartPlaylistCandidates(root: JSONObject): List<ChartPlaylistCandidate> {
        val found = mutableListOf<ChartPlaylistCandidate>()
        collect(root, found)
        return bestCandidates(found)
    }

    fun bestChartPlaylist(root: JSONObject): ChartPlaylistCandidate? =
        chartPlaylistCandidates(root).firstOrNull()

    /** Selection rules, pure so unit tests need no org.json. */
    fun bestCandidates(
        candidates: List<ChartPlaylistCandidate>
    ): List<ChartPlaylistCandidate> = candidates
        .filter { it.score >= 0 && it.browseId.startsWith("VL") }
        .distinctBy { it.browseId }
        .sortedByDescending { it.score }

    private fun collect(node: Any?, found: MutableList<ChartPlaylistCandidate>) {
        when (node) {
            is JSONObject -> {
                node.optJSONObject("musicTwoRowItemRenderer")
                    ?.let { candidate(it)?.let(found::add) }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (key == "musicTwoRowItemRenderer") continue
                    collect(node.opt(key), found)
                }
            }
            is JSONArray -> for (i in 0 until node.length()) {
                collect(node.opt(i), found)
            }
        }
    }

    private fun candidate(item: JSONObject): ChartPlaylistCandidate? {
        val title = textOf(item.optJSONObject("title")).trim()
        if (title.isBlank()) return null
        val lower = title.lowercase()
        val navigation = item.optJSONObject("navigationEndpoint")
        val browseId = navigation
            ?.optJSONObject("browseEndpoint")
            ?.optString("browseId").orEmpty().trim()
        val playlistId = navigation
            ?.optJSONObject("watchPlaylistEndpoint")
            ?.optString("playlistId").orEmpty().trim()
            .ifBlank {
                navigation?.optJSONObject("watchEndpoint")
                    ?.optString("playlistId").orEmpty().trim()
            }
        val playlistBrowseId = when {
            browseId.startsWith("VL") -> browseId
            playlistId.isNotBlank() -> "VL$playlistId"
            else -> return null
        }
        return ChartPlaylistCandidate(title, playlistBrowseId, scoreTitle(lower))
    }

    // Song charts only. Device evidence 2026-12-28: accepting a
    // music-video/trending chart filled the home with Indian and
    // novelty trending videos globally and dangdut/koplo cover
    // videos in Indonesia, because that is what trends as video.
    // A video, trending, album or unrecognised playlist therefore
    // scores negative, bestCandidates returns nothing, and the
    // caller falls back to YouTube Music Songs search, which
    // returns original recordings. Indonesian titles are scored
    // too because the ID chart page answers in Indonesian.
    fun scoreTitle(lowerTitle: String): Int = when {
        "album" in lowerTitle -> -1
        "music videos" in lowerTitle || "video musik" in lowerTitle -> -1
        "trending" in lowerTitle || "sedang tren" in lowerTitle -> -1
        "top songs" in lowerTitle || "lagu teratas" in lowerTitle ||
            "top tracks" in lowerTitle -> 100
        "daily" in lowerTitle || "harian" in lowerTitle -> 80
        "weekly" in lowerTitle || "mingguan" in lowerTitle -> 70
        else -> -1
    }

    private fun textOf(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText").trim()
        if (simple.isNotEmpty()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        return buildString {
            for (i in 0 until runs.length()) {
                append(runs.optJSONObject(i)?.optString("text").orEmpty())
            }
        }.trim()
    }
}

/**
 * Trending songs from the official Charts page for [country]
 * ("ZZ" global, "ID" Indonesia): browse FEmusic_charts with the
 * country selected, follow the best chart playlist on the page,
 * and read its songs in chart order. Any failure (network, shape
 * change, no playlist) returns empty so the caller can fall back
 * to the previous search-based home.
 */
internal suspend fun OnlineStreamRepository.fetchYouTubeMusicCharts(
    country: String
): List<TrackEntity> {
    val global = country.equals("ZZ", ignoreCase = true)
    // The chart playlist id changes rarely. Remembering it turns
    // the usual chart load from two sequential browse POSTs (page,
    // then playlist) into one, which is the single biggest home
    // latency saving available here. A remembered id that stops
    // delivering is forgotten and the full page is read again.
    val remembered = readRememberedChartPlaylist(country)
    if (remembered != null) {
        val tracks = fetchChartPlaylist(remembered, global)
        if (tracks.size >= 20) return tracks
        forgetRememberedChartPlaylist(country)
    }
    val chartsBody = browseYouTubeMusic(
        payload = JSONObject().apply {
            put("browseId", "FEmusic_charts")
            put("formData", JSONObject().apply {
                put("selectedValues", JSONArray().put(country.uppercase()))
            })
        },
        globalLocale = global
    ) ?: return emptyList()
    val candidate = runCatching {
        OnlineStreamChartsParser.bestChartPlaylist(JSONObject(chartsBody))
    }.getOrNull() ?: return emptyList()

    val tracks = fetchChartPlaylist(candidate.browseId, global)
    if (tracks.size >= 20) {
        rememberChartPlaylist(country, candidate.browseId)
    }
    return tracks
}

private suspend fun OnlineStreamRepository.fetchChartPlaylist(
    browseId: String,
    global: Boolean
): List<TrackEntity> {
    val playlistBody = browseYouTubeMusic(
        payload = JSONObject().apply {
            put("browseId", browseId)
        },
        globalLocale = global
    ) ?: return emptyList()
    val tracks = mutableListOf<TrackEntity>()
    runCatching { collectMusicHomeItems(JSONObject(playlistBody), tracks) }
    return tracks.distinctBy { it.uriString }.take(50)
}

private fun OnlineStreamRepository.chartPlaylistFile(country: String) =
    appContext?.let {
        java.io.File(it.filesDir, "chart_playlist_${country.uppercase()}.txt")
    }

private fun OnlineStreamRepository.readRememberedChartPlaylist(
    country: String
): String? = runCatching {
    chartPlaylistFile(country)?.takeIf { it.isFile }
        ?.readText()?.trim()?.takeIf { it.startsWith("VL") }
}.getOrNull()

private fun OnlineStreamRepository.rememberChartPlaylist(
    country: String,
    browseId: String
) {
    runCatching { chartPlaylistFile(country)?.writeText(browseId) }
}

private fun OnlineStreamRepository.forgetRememberedChartPlaylist(
    country: String
) {
    runCatching { chartPlaylistFile(country)?.delete() }
}

/** One WEB_REMIX browse POST, same client shape as song search. */
internal suspend fun OnlineStreamRepository.browseYouTubeMusic(
    payload: JSONObject,
    globalLocale: Boolean
): String? {
    val vData = visitorDataProvider.visitorData?.takeIf { it.isNotBlank() }
    payload.put("context", JSONObject().apply {
        put("client", JSONObject().apply {
            put("clientName", "WEB_REMIX")
            put("clientVersion", "1.20250101.01.00")
            put("hl", if (globalLocale) "en" else "id")
            put("gl", if (globalLocale) "US" else "ID")
            if (!vData.isNullOrBlank()) put("visitorData", vData)
        })
    })
    val headers = buildMap {
        put("X-YouTube-Client-Name", "67")
        put("X-YouTube-Client-Version", "1.20250101.01.00")
        put("Origin", "https://music.youtube.com")
        put("Referer", "https://music.youtube.com/")
        if (!vData.isNullOrBlank()) put("X-Goog-Visitor-Id", vData)
    }
    // fast client + no retry: see fetchYouTubeMusicSongs. A home
    // browse must fail over to the search fallback quickly, not
    // retry a hung socket while the home spinner waits.
    return httpPostJson(
        url = "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false",
        jsonBody = payload.toString(),
        headers = headers,
        fast = true,
        maxRetries = 0
    )
}
