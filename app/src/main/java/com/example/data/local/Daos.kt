package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query(
        """
        SELECT * FROM tracks
        WHERE isRemovedByUser = 0
          AND folderName NOT LIKE 'ONLINE:%'
          AND uriString NOT LIKE 'http%'
          AND uriString NOT LIKE 'enbees://%'
        ORDER BY isHiRes DESC, isLossless DESC, title COLLATE NOCASE ASC
        """
    )
    fun observeAllTracksHiResFirst(): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT * FROM tracks
        WHERE isRemovedByUser = 0
          AND folderName NOT LIKE 'ONLINE:%'
          AND uriString NOT LIKE 'http%'
          AND uriString NOT LIKE 'enbees://%'
          AND (isLossless = 1 OR isHiRes = 1)
        ORDER BY sampleRateHz DESC, bitDepth DESC, title COLLATE NOCASE ASC
        """
    )
    fun observeHiResTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isRemovedByUser = 0 AND isFavorite = 1 ORDER BY totalPlayedMs DESC, lastPlayedAtMs DESC, title COLLATE NOCASE ASC")
    fun observeFavoriteTracks(): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT * FROM tracks
        WHERE isRemovedByUser = 0
          AND isFavorite = 1
          AND (folderName LIKE 'ONLINE:%' OR uriString LIKE 'http%' OR uriString LIKE 'enbees://%')
        ORDER BY lastPlayedAtMs DESC, totalPlayedMs DESC, title COLLATE NOCASE ASC
        """
    )
    fun observeLikedOnlineTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isRemovedByUser = 0 AND lastPlayedAtMs > 0 ORDER BY lastPlayedAtMs DESC LIMIT 100")
    fun observeLast100PlayedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isRemovedByUser = 0 AND totalPlayedMs > 0 ORDER BY totalPlayedMs DESC LIMIT 30")
    fun observeLongestPlayedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isRemovedByUser = 0 AND playCount > 0 ORDER BY playCount DESC, totalPlayedMs DESC LIMIT 30")
    fun observeMostPlayedTracks(): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT * FROM tracks
        WHERE isRemovedByUser = 0
          AND folderName NOT LIKE 'ONLINE:%'
          AND uriString NOT LIKE 'http%'
          AND uriString NOT LIKE 'enbees://%'
        ORDER BY dateAddedSec DESC LIMIT 30
        """
    )
    fun observeRecentlyAddedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks")
    suspend fun getAllTracksSnapshot(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE uriString = :uriString LIMIT 1")
    suspend fun getTrackByUri(uriString: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE isRemovedByUser = 0 AND lastPlayedAtMs > 0 ORDER BY lastPlayedAtMs DESC LIMIT 1")
    suspend fun getMostRecentlyPlayedTrack(): TrackEntity?

    @Query("SELECT * FROM tracks WHERE isRemovedByUser = 0 AND lastPlayedAtMs > 0 ORDER BY lastPlayedAtMs DESC LIMIT 20")
    suspend fun getRecentlyPlayedTracksLimit20(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE isRemovedByUser = 0 ORDER BY lastPlayedAtMs DESC, dateAddedSec DESC LIMIT 1")
    suspend fun getFallbackTrackForResume(): TrackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTracks(tracks: List<TrackEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrack(track: TrackEntity)

    @Transaction
    suspend fun upsertOnlineTrackPreservingStats(track: TrackEntity): TrackEntity {
        val stable = track.stableId
        val existing = getTrackByUri(stable)
        val normalized = if (existing != null) {
            existing.copy(
                title = track.title.ifBlank { existing.title },
                artist = track.artist.ifBlank { existing.artist },
                album = track.album.ifBlank { existing.album },
                durationMs = if (track.durationMs > 0L) track.durationMs else existing.durationMs,
                folderName = track.folderName.ifBlank { existing.folderName },
                filePath = track.filePath.ifBlank { existing.filePath },
                mimeType = track.mimeType.ifBlank { existing.mimeType },
                formatLabel = track.formatLabel.ifBlank { existing.formatLabel },
                sampleRateHz = if (track.sampleRateHz > 0) track.sampleRateHz else existing.sampleRateHz,
                bitDepth = if (track.bitDepth > 0) track.bitDepth else existing.bitDepth,
                bitrateKbps = if (track.bitrateKbps > 0) track.bitrateKbps else existing.bitrateKbps,
                isLossless = track.isLossless || existing.isLossless,
                isHiRes = track.isHiRes || existing.isHiRes,
                isRemovedByUser = false,
                canonicalUri = stable
            )
        } else {
            track.copy(
                uriString = stable,
                canonicalUri = stable,
                isImportedSaf = false,
                isRemovedByUser = false,
                dateAddedSec = if (track.dateAddedSec > 0L) track.dateAddedSec else System.currentTimeMillis() / 1000L
            )
        }
        upsertTrack(normalized)
        return normalized
    }

    @Query(
        """
        DELETE FROM tracks
        WHERE isImportedSaf = 0
          AND folderName NOT LIKE 'ONLINE:%'
          AND uriString NOT LIKE 'http%'
          AND uriString NOT LIKE 'enbees://%'
          AND uriString NOT IN (:activeUris)
        """
    )
    suspend fun deleteRemovedMediaStoreTracks(activeUris: List<String>)

    @Query(
        """
        DELETE FROM tracks
        WHERE isImportedSaf = 0
          AND folderName NOT LIKE 'ONLINE:%'
          AND uriString NOT LIKE 'http%'
          AND uriString NOT LIKE 'enbees://%'
        """
    )
    suspend fun deleteAllMediaStoreTracks()

    @Query("UPDATE tracks SET isFavorite = :favorite WHERE uriString = :uriString")
    suspend fun setFavorite(uriString: String, favorite: Boolean)

    @Query("UPDATE tracks SET playCount = playCount + 1, lastPlayedAtMs = :timestampMs WHERE uriString = :uriString")
    suspend fun recordTrackStarted(uriString: String, timestampMs: Long)

    @Query("UPDATE tracks SET totalPlayedMs = totalPlayedMs + :deltaMs, lastPlayedAtMs = :timestampMs WHERE uriString = :uriString")
    suspend fun addPlayedDuration(uriString: String, deltaMs: Long, timestampMs: Long)

    @Query("UPDATE tracks SET title = :title, artist = :artist, album = :album, hasCustomTags = 1 WHERE uriString = :uriString")
    suspend fun updateTrackMetadata(uriString: String, title: String, artist: String, album: String)

    @Query("UPDATE tracks SET isRemovedByUser = :removed WHERE uriString = :uriString")
    suspend fun setTrackRemoved(uriString: String, removed: Boolean)

    @Query("DELETE FROM tracks WHERE uriString = :uriString")
    suspend fun deleteTrackPermanently(uriString: String)

    @Query("UPDATE tracks SET isRemovedByUser = 0 WHERE isRemovedByUser = 1")
    suspend fun restoreAllRemovedTracks()

    @Query("SELECT COALESCE(SUM(totalPlayedMs), 0) FROM tracks")
    fun observeTotalAllTimePlayedMs(): Flow<Long>
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY createdAtMs DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("""
        SELECT t.* FROM tracks t
        INNER JOIN playlist_tracks pt ON t.uriString = pt.trackUri
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.sortOrder ASC, t.title COLLATE NOCASE ASC
    """)
    fun observeTracksInPlaylist(playlistId: Long): Flow<List<TrackEntity>>

    @Query("""
        SELECT t.* FROM tracks t
        INNER JOIN playlist_tracks pt ON t.uriString = pt.trackUri
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.sortOrder ASC, t.title COLLATE NOCASE ASC
    """)
    suspend fun getTracksInPlaylist(playlistId: Long): List<TrackEntity>

    @Query("SELECT COUNT(*) FROM playlist_tracks WHERE playlistId = :playlistId")
    fun observePlaylistTrackCount(playlistId: Long): Flow<Int>

    /**
     * One combined query for every custom-playlist card (count + mosaic
     * covers + detail list). Replaces the old per-card
     * observeTracksInPlaylist collection that ran one Room query per
     * playlist while the Playlist screen opened.
     */
    @Query("""
        SELECT pt.playlistId AS playlistId, t.* FROM tracks t
        INNER JOIN playlist_tracks pt ON t.uriString = pt.trackUri
        ORDER BY pt.playlistId ASC, pt.sortOrder ASC, t.title COLLATE NOCASE ASC
    """)
    fun observeAllPlaylistTracks(): Flow<List<PlaylistTrackRow>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTrackToPlaylist(ref: PlaylistTrackCrossRef)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTracksToPlaylist(refs: List<PlaylistTrackCrossRef>)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackUri = :trackUri")
    suspend fun removeTrackFromPlaylist(playlistId: Long, trackUri: String)

    @Query("DELETE FROM playlist_tracks WHERE trackUri = :trackUri")
    suspend fun removeTrackFromAllPlaylists(trackUri: String)

    @Query("SELECT * FROM playlists ORDER BY createdAtMs DESC")
    suspend fun getAllPlaylistsSnapshot(): List<PlaylistEntity>

    @Query("SELECT * FROM playlist_tracks ORDER BY sortOrder ASC")
    suspend fun getAllPlaylistCrossRefsSnapshot(): List<PlaylistTrackCrossRef>

    @Query("SELECT * FROM playlists WHERE LOWER(TRIM(name)) = LOWER(TRIM(:name)) LIMIT 1")
    suspend fun getPlaylistByNameIgnoreCase(name: String): PlaylistEntity?
}

@Dao
interface LyricsDao {
    @Query("SELECT * FROM lyrics WHERE trackUri = :trackUri LIMIT 1")
    fun observeLyricsForTrack(trackUri: String): Flow<LyricsEntity?>

    @Query("SELECT * FROM lyrics WHERE trackUri = :trackUri LIMIT 1")
    suspend fun getLyricsForTrack(trackUri: String): LyricsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveLyrics(lyrics: LyricsEntity)

    @Query("DELETE FROM lyrics WHERE trackUri = :trackUri")
    suspend fun deleteLyrics(trackUri: String)
}

@Dao
interface EqualizerDao {
    @Query("SELECT * FROM eq_presets ORDER BY isBuiltIn DESC, id ASC")
    fun observePresets(): Flow<List<EqPresetEntity>>

    @Query("SELECT COUNT(*) FROM eq_presets")
    suspend fun getPresetCount(): Int

    @Query("SELECT name FROM eq_presets")
    suspend fun getAllPresetNames(): List<String>

    @Query("UPDATE eq_presets SET bandLevelsDbCsv = :csv, bassBoostStrength = :bass, virtualizerStrength = :virt, preAmpDb = :preAmp WHERE name = :name")
    suspend fun updatePresetByName(name: String, csv: String, bass: Int, virt: Int, preAmp: Float)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPreset(preset: EqPresetEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPresets(presets: List<EqPresetEntity>)

    @Query("DELETE FROM eq_presets WHERE id = :id AND isBuiltIn = 0")
    suspend fun deleteCustomPreset(id: Long)
}

@Dao
interface DailyListeningDao {
    @Query("SELECT * FROM daily_listening WHERE dateKey = :dateKey LIMIT 1")
    fun observeDailyListening(dateKey: String): Flow<DailyListeningEntity?>

    @Query("SELECT * FROM daily_listening ORDER BY dateKey DESC LIMIT 7")
    fun observeRecentDays(): Flow<List<DailyListeningEntity>>

    @Query("SELECT * FROM daily_listening WHERE dateKey = :dateKey LIMIT 1")
    suspend fun getByDateKey(dateKey: String): DailyListeningEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDaily(entity: DailyListeningEntity)
}

@Dao
interface DeletedSongDao {
    @Query("SELECT * FROM deleted_songs ORDER BY deletedAtMs DESC")
    suspend fun getAllDeletedSongs(): List<DeletedSongEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedSong(entry: DeletedSongEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedSongs(entries: List<DeletedSongEntity>)

    @Query("DELETE FROM deleted_songs WHERE matchKey = :matchKey")
    suspend fun deleteByMatchKey(matchKey: String)

    @Query("DELETE FROM deleted_songs WHERE trackId = :trackId")
    suspend fun deleteByTrackId(trackId: String)
}

/** Row of [PlaylistDao.observeAllPlaylistTracks]: one track in one playlist. */
data class PlaylistTrackRow(
    @ColumnInfo(name = "playlistId") val playlistId: Long,
    @Embedded val track: TrackEntity
)
