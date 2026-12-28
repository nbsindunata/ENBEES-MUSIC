package com.example.repository

import com.example.data.local.TrackEntity

internal const val ONLINE_PLATFORM_PREFIX = "ONLINE:"

enum class OnlinePlatform(val displayName: String) {
    ARCHIVE("Internet Archive"),
    CCMIXTER("ccMixter"),
    JIOSAAVN("JioSaavn"),
    AUDIUS("Audius"),
    HEARTHIS("Hearthis"),
    BANDCAMP("Bandcamp"),
    SOUNDCLOUD("SoundCloud"),
    YOUTUBE("YouTube");

    companion object {
        fun fromTrack(track: TrackEntity?): OnlinePlatform? {
            if (track == null || !track.folderName.startsWith(ONLINE_PLATFORM_PREFIX)) return null
            val key = track.folderName.removePrefix(ONLINE_PLATFORM_PREFIX)
            return entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
        }
    }
}

enum class OnlineSearchFilter {
    ALL,
    TRACKS_ONLY,
    PLAYLISTS_ONLY,
    HIRES_LOSSLESS,
    DOWNLOADED
}

data class OnlinePlaylistSuggestion(
    val id: String,
    val title: String,
    val creator: String,
    val artworkUrl: String,
    val trackCount: Int,
    val platform: OnlinePlatform,
    val preloadedTracks: List<TrackEntity> = emptyList()
)

data class OnlineHomeSection(
    val title: String,
    val tracks: List<TrackEntity>
)

data class OnlineSearchResultBundle(
    val tracks: List<TrackEntity>,
    val playlists: List<OnlinePlaylistSuggestion>,
    // Home only: tracks grouped by the source that produced them
    // (global chart, Indonesian chart, one Taste genre/artist), so
    // shelf labels can honestly name their contents instead of
    // slicing one mixed list under neutral titles.
    val homeSections: List<OnlineHomeSection> = emptyList()
)

data class OnlineTrackEnrichment(
    val artworkUrl: String? = null,
    val officialTitle: String? = null,
    val officialArtist: String? = null,
    val officialAlbum: String? = null,
    val durationMs: Long = 0L,
    val genre: String = "",
    val year: Int = 0,
    val trackNumber: Int = 0
)

/**
 * Catalog-proven identity revision for a swapped/junk online track:
 * the corrected track plus release facts the TrackEntity has no fields
 * for, used when embedding tags into a downloaded file.
 */
data class RevisedTrackIdentity(
    val track: TrackEntity,
    val year: Int = 0,
    val trackNumber: Int = 0
)

data class ExtractedYouTubeAudio(
    val streamUrl: String,
    val userAgent: String,
    val formatLabel: String,
    val mimeType: String,
    val bitrateKbps: Int,
    val sampleRateHz: Int,
    val backupStreamUrls: List<String> = emptyList()
)

data class SmartShuffleSelectionResult(
    val track: TrackEntity,
    val detectedGenre: String,
    val detectedLanguage: String,
    val usedAi: Boolean
)

data class SmartShuffleOutcome(
    val selection: SmartShuffleSelectionResult? = null,
    val aiErrorMessage: String? = null
)

data class GenreEraProfile(
    val genreLabel: String,
    val eraLabel: String,
    val searchKeywords: List<String>
)

data class DownloadResolutionResult(
    val primaryTrack: TrackEntity,
    val candidateStreams: List<TrackEntity>
)
