package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val uriString: String,
    val mediaStoreId: Long = 0L,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long = 0L,
    val durationMs: Long = 0L,
    val folderName: String = "Internal",
    val filePath: String = "",
    val fileSizeBytes: Long = 0L,
    val mimeType: String = "",
    val formatLabel: String = "AUDIO",
    val sampleRateHz: Int = 44100,
    val bitDepth: Int = 16,
    val bitrateKbps: Int = 0,
    val channels: Int = 2,
    val isLossless: Boolean = false,
    val isHiRes: Boolean = false,
    val dateAddedSec: Long = 0L,
    val isFavorite: Boolean = false,
    val playCount: Int = 0,
    val totalPlayedMs: Long = 0L,
    val lastPlayedAtMs: Long = 0L,
    val isImportedSaf: Boolean = false,
    val hasCustomTags: Boolean = false,
    val isRemovedByUser: Boolean = false,
    val canonicalUri: String = "",
    val genre: String = ""
) {
    val stableId: String
        get() = canonicalUri.ifBlank { uriString }

    val isOnlineStream: Boolean
        get() = folderName.startsWith("ONLINE:", ignoreCase = true) ||
            uriString.startsWith("http", ignoreCase = true) ||
            uriString.startsWith("enbees://", ignoreCase = true) ||
            canonicalUri.startsWith("enbees://", ignoreCase = true) ||
            canonicalUri.startsWith("http", ignoreCase = true)
}

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val description: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackUri"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("trackUri")]
)
data class PlaylistTrackCrossRef(
    val playlistId: Long,
    val trackUri: String,
    val sortOrder: Int = 0
)

@Entity(tableName = "lyrics")
data class LyricsEntity(
    @PrimaryKey val trackUri: String,
    val plainLyrics: String = "",
    val syncedLyrics: String = "",
    val source: String = "Manual",
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "eq_presets")
data class EqPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val bandLevelsDbCsv: String,
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0,
    val preAmpDb: Float = 0f,
    val isBuiltIn: Boolean = false
)

@Entity(tableName = "daily_listening")
data class DailyListeningEntity(
    @PrimaryKey val dateKey: String,
    val totalListenedMs: Long = 0L
)

@Entity(tableName = "deleted_songs")
data class DeletedSongEntity(
    @PrimaryKey val matchKey: String,
    val trackId: String = "",
    val filePath: String = "",
    val normalizedTitleArtist: String = "",
    val deletedAtMs: Long = System.currentTimeMillis()
)
