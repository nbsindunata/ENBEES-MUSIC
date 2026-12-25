package com.example.data.local

import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import com.example.data.online.OnlineTrackDownloader
import com.example.repository.OnlineStreamRepository
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class EnbeesBackupDocument(
    val version: Int = 1,
    val updatedAtMs: Long = System.currentTimeMillis(),
    val playlists: List<BackupPlaylist> = emptyList(),
    val deleted_songs: List<BackupDeletedSong> = emptyList()
)

data class BackupPlaylist(
    val name: String,
    val description: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val tracks: List<BackupPlaylistTrack> = emptyList()
)

data class BackupPlaylistTrack(
    val title: String,
    val artist: String,
    val album: String = "",
    val uriString: String = "",
    val canonicalUri: String = "",
    val filePath: String = "",
    val durationMs: Long = 0L,
    val folderName: String = "",
    val mimeType: String = "",
    val formatLabel: String = "AUDIO",
    val sampleRateHz: Int = 44100,
    val bitDepth: Int = 16,
    val bitrateKbps: Int = 0,
    val channels: Int = 2,
    val isLossless: Boolean = false,
    val isHiRes: Boolean = false,
    val sortOrder: Int = 0
)

data class BackupDeletedSong(
    val trackId: String = "",
    val filePath: String = "",
    val normalizedTitleArtist: String = "",
    val deletedAtMs: Long = System.currentTimeMillis()
)

sealed interface MediaDeleteOutcome {
    data object Deleted : MediaDeleteOutcome
    data class NeedsUserPermission(val intentSender: IntentSender, val track: TrackEntity) : MediaDeleteOutcome
    data class Failed(val message: String) : MediaDeleteOutcome
}

data class BackupRestoreSummary(
    val restoredPlaylistsCount: Int,
    val restoredDeletedSongsCount: Int
)

class PublicBackupManager(private val context: Context) {

    private val ioMutex = Mutex()

    suspend fun deleteDownloadedTrackPhysically(track: TrackEntity): MediaDeleteOutcome = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val targetUri = resolveMediaStoreUri(track)

        if (targetUri == null) {
            return@withContext deleteLegacyFileFallback(track.filePath)
        }

        if (targetUri.scheme.equals("file", ignoreCase = true)) {
            return@withContext deleteLegacyFileFallback(targetUri.path ?: track.filePath)
        }

        try {
            val deletedRows = resolver.delete(targetUri, null, null)
            if (deletedRows > 0) {
                MediaDeleteOutcome.Deleted
            } else {
                // File may have been deleted externally; treat missing row as deleted if path also absent
                val legacyFile = track.filePath.takeIf { it.isNotBlank() }?.let(::File)
                if (legacyFile != null && legacyFile.exists() && legacyFile.delete()) {
                    MediaDeleteOutcome.Deleted
                } else {
                    MediaDeleteOutcome.Deleted
                }
            }
        } catch (se: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                handlePostQSecurityException(resolver, targetUri, se, track)
            } else {
                MediaDeleteOutcome.Failed(se.localizedMessage ?: "Permission denied while deleting file")
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Physical delete failed for ${track.title}: ${t.message}", t)
            MediaDeleteOutcome.Failed(t.localizedMessage ?: "Failed to delete audio file")
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun handlePostQSecurityException(
        resolver: ContentResolver,
        targetUri: Uri,
        se: SecurityException,
        track: TrackEntity
    ): MediaDeleteOutcome {
        if (se is RecoverableSecurityException) {
            return MediaDeleteOutcome.NeedsUserPermission(se.userAction.actionIntent.intentSender, track)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return runCatching {
                MediaStore.createDeleteRequest(resolver, listOf(targetUri)).intentSender
            }.fold(
                onSuccess = { sender -> MediaDeleteOutcome.NeedsUserPermission(sender, track) },
                onFailure = { err -> MediaDeleteOutcome.Failed(err.localizedMessage ?: "Unable to request delete permission") }
            )
        }
        return MediaDeleteOutcome.Failed(se.localizedMessage ?: "Permission denied while deleting file")
    }

    suspend fun completePendingMediaDeleteAfterGrant(track: TrackEntity): Boolean = withContext(Dispatchers.IO) {
        val targetUri = resolveMediaStoreUri(track) ?: return@withContext true
        if (targetUri.scheme.equals("file", ignoreCase = true)) {
            val f = File(targetUri.path ?: track.filePath)
            return@withContext !f.exists() || f.delete()
        }
        runCatching {
            val existsStill = context.contentResolver.query(
                targetUri,
                arrayOf(MediaStore.MediaColumns._ID),
                null,
                null,
                null
            )?.use { it.moveToFirst() } ?: false
            if (!existsStill) {
                true
            } else {
                context.contentResolver.delete(targetUri, null, null) >= 0
            }
        }.getOrDefault(true)
    }

    private fun resolveMediaStoreUri(track: TrackEntity): Uri? {
        val parsed = runCatching { Uri.parse(track.uriString) }.getOrNull()
        if (parsed != null && (parsed.scheme == "content" || parsed.scheme == "file")) {
            return parsed
        }
        if (track.mediaStoreId > 0L) {
            return ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, track.mediaStoreId)
        }
        return null
    }

    private fun deleteLegacyFileFallback(path: String): MediaDeleteOutcome {
        if (path.isBlank()) return MediaDeleteOutcome.Deleted
        val file = File(path)
        return if (!file.exists() || file.delete()) {
            MediaDeleteOutcome.Deleted
        } else {
            MediaDeleteOutcome.Failed("Unable to delete local audio file")
        }
    }

    suspend fun syncDeletedSongsFromPublicBackup(
        db: EnbeesDatabase,
        overrideDoc: EnbeesBackupDocument? = null
    ): Int = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val doc = overrideDoc ?: readBackupDocumentInternal() ?: return@withLock 0
            if (doc.deleted_songs.isEmpty()) return@withLock 0

            val entities = doc.deleted_songs.mapNotNull { entry ->
                val norm = entry.normalizedTitleArtist.trim()
                val path = entry.filePath.trim()
                val id = entry.trackId.trim()
                if (norm.isBlank() && path.isBlank() && id.isBlank()) return@mapNotNull null
                DeletedSongEntity(
                    matchKey = buildMatchKey(id, path, norm),
                    trackId = id,
                    filePath = path,
                    normalizedTitleArtist = norm,
                    deletedAtMs = entry.deletedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                )
            }
            if (entities.isEmpty()) return@withLock 0

            db.deletedSongDao().insertDeletedSongs(entities)
            val allTracks = db.trackDao().getAllTracksSnapshot()
            for (t in allTracks) {
                if (!t.isRemovedByUser && isTrackBlacklisted(t, entities)) {
                    db.trackDao().setTrackRemoved(t.uriString, true)
                    db.playlistDao().removeTrackFromAllPlaylists(t.stableId)
                }
            }
            entities.size
        }
    }

    suspend fun restorePlaylistsFromPublicBackup(
        db: EnbeesDatabase,
        overrideDoc: EnbeesBackupDocument? = null
    ): Int = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val doc = overrideDoc ?: readBackupDocumentInternal() ?: return@withLock 0
            if (doc.playlists.isEmpty()) return@withLock 0

            val deletedSongs = db.deletedSongDao().getAllDeletedSongs()
            val allScannedTracks = db.trackDao().getAllTracksSnapshot().filter { !it.isRemovedByUser }
            val tracksByUri = allScannedTracks.associateBy { it.uriString }
            val tracksByPath = allScannedTracks
                .filter { it.filePath.isNotBlank() }
                .associateBy { it.filePath.lowercase() }
            val tracksByNorm = allScannedTracks
                .mapNotNull { t ->
                    val k = normalizeTitleArtistForBlacklist(t.title, t.artist)
                    if (k.isBlank()) null else k to t
                }
                .toMap()

            var restoredPlaylists = 0
            for (backupPlaylist in doc.playlists) {
                val cleanName = backupPlaylist.name.trim()
                if (cleanName.isBlank()) continue
                val existing = db.playlistDao().getPlaylistByNameIgnoreCase(cleanName)
                val playlistId = existing?.id ?: db.playlistDao().insertPlaylist(
                    PlaylistEntity(
                        name = cleanName,
                        description = backupPlaylist.description,
                        createdAtMs = backupPlaylist.createdAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                    )
                )

                val refsToAdd = mutableListOf<PlaylistTrackCrossRef>()
                for ((idx, bTrack) in backupPlaylist.tracks.withIndex()) {
                    val candidate = bTrack.toTrackEntity()
                    if (isTrackBlacklisted(candidate, deletedSongs)) continue

                    val matchedLocal = tracksByUri[bTrack.uriString]
                        ?: bTrack.canonicalUri.takeIf { it.isNotBlank() }?.let { tracksByUri[it] }
                        ?: bTrack.filePath.takeIf { it.isNotBlank() }?.let { tracksByPath[it.lowercase()] }
                        ?: normalizeTitleArtistForBlacklist(bTrack.title, bTrack.artist)
                            .takeIf { it.isNotBlank() }
                            ?.let { tracksByNorm[it] }

                    val resolvedUri = when {
                        matchedLocal != null -> matchedLocal.stableId
                        candidate.isOnlineStream -> {
                            db.trackDao().upsertOnlineTrackPreservingStats(candidate).stableId
                        }
                        else -> null
                    }
                    if (!resolvedUri.isNullOrBlank()) {
                        refsToAdd += PlaylistTrackCrossRef(
                            playlistId = playlistId,
                            trackUri = resolvedUri,
                            sortOrder = if (bTrack.sortOrder >= 0) bTrack.sortOrder else idx
                        )
                    }
                }
                if (refsToAdd.isNotEmpty()) {
                    db.playlistDao().addTracksToPlaylist(refsToAdd)
                }
                restoredPlaylists++
            }
            restoredPlaylists
        }
    }

    suspend fun importBackupFromUri(
        db: EnbeesDatabase,
        uri: Uri
    ): BackupRestoreSummary? = withContext(Dispatchers.IO) {
        val raw = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        }.getOrNull() ?: return@withContext null
        val doc = parseBackupDocument(raw) ?: return@withContext null
        val deletedCount = syncDeletedSongsFromPublicBackup(db, overrideDoc = doc)
        val playlistCount = restorePlaylistsFromPublicBackup(db, overrideDoc = doc)
        exportCurrentDatabaseToPublicBackup(db)
        BackupRestoreSummary(
            restoredPlaylistsCount = playlistCount,
            restoredDeletedSongsCount = deletedCount
        )
    }

    suspend fun exportCurrentDatabaseToPublicBackup(db: EnbeesDatabase): Boolean = withContext(Dispatchers.IO) {
        // Backup export is best-effort bookkeeping after deletes/playlist
        // edits; it must never take the app down with it.
        runCatching {
        ioMutex.withLock {
            val playlists = db.playlistDao().getAllPlaylistsSnapshot()
            val crossRefs = db.playlistDao().getAllPlaylistCrossRefsSnapshot()
            val tracksByStable = db.trackDao().getAllTracksSnapshot().associateBy { it.stableId }
            val deletedSongs = db.deletedSongDao().getAllDeletedSongs()

            val refsByPlaylist = crossRefs.groupBy { it.playlistId }
            val backupPlaylists = playlists.map { pl ->
                val refs = refsByPlaylist[pl.id].orEmpty().sortedBy { it.sortOrder }
                val plTracks = refs.mapNotNull { ref ->
                    val t = tracksByStable[ref.trackUri] ?: return@mapNotNull null
                    if (t.isRemovedByUser || isTrackBlacklisted(t, deletedSongs)) return@mapNotNull null
                    BackupPlaylistTrack(
                        title = t.title,
                        artist = t.artist,
                        album = t.album,
                        uriString = t.uriString,
                        canonicalUri = t.canonicalUri,
                        filePath = t.filePath,
                        durationMs = t.durationMs,
                        folderName = t.folderName,
                        mimeType = t.mimeType,
                        formatLabel = t.formatLabel,
                        sampleRateHz = t.sampleRateHz,
                        bitDepth = t.bitDepth,
                        bitrateKbps = t.bitrateKbps,
                        channels = t.channels,
                        isLossless = t.isLossless,
                        isHiRes = t.isHiRes,
                        sortOrder = ref.sortOrder
                    )
                }
                BackupPlaylist(
                    name = pl.name,
                    description = pl.description,
                    createdAtMs = pl.createdAtMs,
                    tracks = plTracks
                )
            }

            // Preserve any previously backed-up deleted songs from existing file if readable
            val existingDeleted = readBackupDocumentInternal()?.deleted_songs.orEmpty()
            val mergedDeletedMap = LinkedHashMap<String, BackupDeletedSong>()
            for (d in existingDeleted) {
                val key = buildMatchKey(d.trackId, d.filePath, d.normalizedTitleArtist)
                mergedDeletedMap[key] = d
            }
            for (d in deletedSongs) {
                val key = buildMatchKey(d.trackId, d.filePath, d.normalizedTitleArtist)
                mergedDeletedMap[key] = BackupDeletedSong(
                    trackId = d.trackId,
                    filePath = d.filePath,
                    normalizedTitleArtist = d.normalizedTitleArtist,
                    deletedAtMs = d.deletedAtMs
                )
            }

            val doc = EnbeesBackupDocument(
                version = 1,
                updatedAtMs = System.currentTimeMillis(),
                playlists = backupPlaylists,
                deleted_songs = mergedDeletedMap.values.toList()
            )
            writeBackupDocumentInternal(doc)
        }
        }.onFailure { err ->
            Log.w(TAG, "Public backup export failed: ${err.message}", err)
        }.getOrDefault(false)
    }

    private fun readBackupDocumentInternal(): EnbeesBackupDocument? {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val projection = arrayOf(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DISPLAY_NAME
            )
            val selection = "${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("%$BACKUP_FOLDER_NAME%", "enbees_backup%")
            runCatching {
                resolver.query(
                    collection,
                    projection,
                    selection,
                    args,
                    "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val itemUri = ContentUris.withAppendedId(collection, id)
                        val text = runCatching {
                            resolver.openInputStream(itemUri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        }.getOrNull()
                        val parsed = text?.let { parseBackupDocument(it) }
                        if (parsed != null) return parsed
                    }
                }
            }
        }

        val legacyFile = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
            "$BACKUP_FOLDER_NAME/$BACKUP_FILE_NAME"
        )
        if (legacyFile.exists() && legacyFile.canRead()) {
            val parsed = runCatching { legacyFile.readText(Charsets.UTF_8) }
                .getOrNull()
                ?.let { parseBackupDocument(it) }
            if (parsed != null) return parsed
        }
        return null
    }

    private fun writeBackupDocumentInternal(doc: EnbeesBackupDocument): Boolean {
        val json = serializeBackupDocument(doc)
        val jsonBytes = json.toByteArray(Charsets.UTF_8)
        val resolver: ContentResolver = context.contentResolver

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val relativePath = "${Environment.DIRECTORY_DOCUMENTS}/$BACKUP_FOLDER_NAME"
            val selection = "${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.Files.FileColumns.DISPLAY_NAME} = ?"
            val args = arrayOf("%$BACKUP_FOLDER_NAME%", BACKUP_FILE_NAME)

            var existingUri: Uri? = null
            runCatching {
                resolver.query(
                    collection,
                    arrayOf(MediaStore.Files.FileColumns._ID),
                    selection,
                    args,
                    "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID))
                        existingUri = ContentUris.withAppendedId(collection, id)
                    }
                }
            }

            val targetExistingUri = existingUri
            if (targetExistingUri != null) {
                val overwritten = runCatching {
                    resolver.openOutputStream(targetExistingUri, "wt")?.use { out ->
                        out.write(jsonBytes)
                        out.flush()
                    }
                    true
                }.getOrDefault(false)
                if (overwritten) return true
            }

            val inserted = runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Files.FileColumns.DISPLAY_NAME, BACKUP_FILE_NAME)
                    put(MediaStore.Files.FileColumns.MIME_TYPE, "application/json")
                    put(MediaStore.Files.FileColumns.RELATIVE_PATH, relativePath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val newUri = resolver.insert(collection, values) ?: return@runCatching false
                resolver.openOutputStream(newUri, "w")?.use { out ->
                    out.write(jsonBytes)
                    out.flush()
                }
                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(newUri, doneValues, null, null)
                true
            }.getOrDefault(false)
            if (inserted) return true
        }

        return runCatching {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                BACKUP_FOLDER_NAME
            )
            if (!dir.exists()) dir.mkdirs()
            val dest = File(dir, BACKUP_FILE_NAME)
            dest.writeBytes(jsonBytes)
            MediaScannerConnection.scanFile(
                context,
                arrayOf(dest.absolutePath),
                arrayOf("application/json"),
                null
            )
            true
        }.onFailure { err ->
            Log.w(TAG, "Backup export failed: ${err.message}")
        }.getOrDefault(false)
    }

    private fun BackupPlaylistTrack.toTrackEntity(): TrackEntity = TrackEntity(
        uriString = uriString,
        canonicalUri = canonicalUri.ifBlank { uriString },
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        folderName = folderName,
        filePath = filePath,
        mimeType = mimeType,
        formatLabel = formatLabel,
        sampleRateHz = sampleRateHz,
        bitDepth = bitDepth,
        bitrateKbps = bitrateKbps,
        channels = channels,
        isLossless = isLossless,
        isHiRes = isHiRes
    )

    companion object {
        private const val TAG = "PublicBackupManager"
        const val BACKUP_FOLDER_NAME = "EnbeesMusic"
        const val BACKUP_FILE_NAME = "enbees_backup.json"

        /**
         * Hand-written JSON for the backup document. Moshi's reflective
         * Kotlin adapter crashed the R8-minified build on delete
         * ("No JsonAdapter for class java.util.ArrayList" — obfuscation
         * strips the generic signatures reflection needs), so this file
         * format is written/read explicitly. Field names are unchanged,
         * existing enbees_backup.json files stay readable.
         */
        fun serializeBackupDocument(doc: EnbeesBackupDocument): String {
            val playlists = JSONArray()
            for (pl in doc.playlists) {
                val tracks = JSONArray()
                for (t in pl.tracks) {
                    tracks.put(
                        JSONObject()
                            .put("title", t.title)
                            .put("artist", t.artist)
                            .put("album", t.album)
                            .put("uriString", t.uriString)
                            .put("canonicalUri", t.canonicalUri)
                            .put("filePath", t.filePath)
                            .put("durationMs", t.durationMs)
                            .put("folderName", t.folderName)
                            .put("mimeType", t.mimeType)
                            .put("formatLabel", t.formatLabel)
                            .put("sampleRateHz", t.sampleRateHz)
                            .put("bitDepth", t.bitDepth)
                            .put("bitrateKbps", t.bitrateKbps)
                            .put("channels", t.channels)
                            .put("isLossless", t.isLossless)
                            .put("isHiRes", t.isHiRes)
                            .put("sortOrder", t.sortOrder)
                    )
                }
                playlists.put(
                    JSONObject()
                        .put("name", pl.name)
                        .put("description", pl.description)
                        .put("createdAtMs", pl.createdAtMs)
                        .put("tracks", tracks)
                )
            }
            val deleted = JSONArray()
            for (d in doc.deleted_songs) {
                deleted.put(
                    JSONObject()
                        .put("trackId", d.trackId)
                        .put("filePath", d.filePath)
                        .put("normalizedTitleArtist", d.normalizedTitleArtist)
                        .put("deletedAtMs", d.deletedAtMs)
                )
            }
            return JSONObject()
                .put("version", doc.version)
                .put("updatedAtMs", doc.updatedAtMs)
                .put("playlists", playlists)
                .put("deleted_songs", deleted)
                .toString()
        }

        fun parseBackupDocument(rawJson: String): EnbeesBackupDocument? {
            val clean = rawJson.trim()
            if (clean.isBlank()) return null
            return runCatching {
                val root = JSONObject(clean)
                val playlists = mutableListOf<BackupPlaylist>()
                val plArray = root.optJSONArray("playlists") ?: JSONArray()
                for (i in 0 until plArray.length()) {
                    val pl = plArray.optJSONObject(i) ?: continue
                    val tracks = mutableListOf<BackupPlaylistTrack>()
                    val trArray = pl.optJSONArray("tracks") ?: JSONArray()
                    for (j in 0 until trArray.length()) {
                        val t = trArray.optJSONObject(j) ?: continue
                        tracks += BackupPlaylistTrack(
                            title = t.optString("title"),
                            artist = t.optString("artist"),
                            album = t.optString("album"),
                            uriString = t.optString("uriString"),
                            canonicalUri = t.optString("canonicalUri"),
                            filePath = t.optString("filePath"),
                            durationMs = t.optLong("durationMs", 0L),
                            folderName = t.optString("folderName"),
                            mimeType = t.optString("mimeType"),
                            formatLabel = t.optString("formatLabel", "AUDIO"),
                            sampleRateHz = t.optInt("sampleRateHz", 44100),
                            bitDepth = t.optInt("bitDepth", 16),
                            bitrateKbps = t.optInt("bitrateKbps", 0),
                            channels = t.optInt("channels", 2),
                            isLossless = t.optBoolean("isLossless", false),
                            isHiRes = t.optBoolean("isHiRes", false),
                            sortOrder = t.optInt("sortOrder", 0)
                        )
                    }
                    playlists += BackupPlaylist(
                        name = pl.optString("name"),
                        description = pl.optString("description"),
                        createdAtMs = pl.optLong("createdAtMs", 0L),
                        tracks = tracks
                    )
                }
                val deleted = mutableListOf<BackupDeletedSong>()
                val delArray = root.optJSONArray("deleted_songs") ?: JSONArray()
                for (i in 0 until delArray.length()) {
                    val d = delArray.optJSONObject(i) ?: continue
                    deleted += BackupDeletedSong(
                        trackId = d.optString("trackId"),
                        filePath = d.optString("filePath"),
                        normalizedTitleArtist = d.optString("normalizedTitleArtist"),
                        deletedAtMs = d.optLong("deletedAtMs", 0L)
                    )
                }
                EnbeesBackupDocument(
                    version = root.optInt("version", 1),
                    updatedAtMs = root.optLong("updatedAtMs", 0L),
                    playlists = playlists,
                    deleted_songs = deleted
                )
            }.getOrNull()
        }

        fun normalizeTitleArtistForBlacklist(title: String, artist: String): String {
            val normTitle = OnlineStreamRepository.normalizeTitleForDuplicate(title)
            if (normTitle.isBlank()) return ""
            val normArtist = OnlineStreamRepository.normalizeArtistForDuplicate(artist)
            return "$normTitle|$normArtist"
        }

        fun buildMatchKey(trackId: String, filePath: String, normalizedTitleArtist: String): String {
            val cleanTa = normalizedTitleArtist.trim().lowercase()
            val cleanPath = filePath.trim().lowercase()
            val cleanId = trackId.trim().lowercase()
            return when {
                cleanTa.isNotBlank() && cleanTa.substringBefore('|').isNotBlank() -> "ta:$cleanTa"
                cleanPath.isNotBlank() -> "fp:$cleanPath"
                else -> "id:$cleanId"
            }
        }

        fun buildDeletedSongEntity(track: TrackEntity): DeletedSongEntity {
            val normTa = normalizeTitleArtistForBlacklist(track.title, track.artist)
            val id = track.stableId.trim()
            val path = track.filePath.trim()
            return DeletedSongEntity(
                matchKey = buildMatchKey(id, path, normTa),
                trackId = id,
                filePath = path,
                normalizedTitleArtist = normTa,
                deletedAtMs = System.currentTimeMillis()
            )
        }

        fun isTrackBlacklisted(track: TrackEntity, deletedSongs: List<DeletedSongEntity>): Boolean {
            if (deletedSongs.isEmpty()) return false
            val trackStableLower = track.stableId.trim().lowercase()
            val trackUriLower = track.uriString.trim().lowercase()
            val trackPathLower = track.filePath.trim().lowercase()
            val trackNormTa = normalizeTitleArtistForBlacklist(track.title, track.artist)
            val trackNormTitle = trackNormTa.substringBefore('|')
            val trackNormArtist = trackNormTa.substringAfter('|', "")

            return deletedSongs.any { entry ->
                val dId = entry.trackId.trim().lowercase()
                val dPath = entry.filePath.trim().lowercase()
                val dTa = entry.normalizedTitleArtist.trim().lowercase()
                val dTitle = dTa.substringBefore('|')
                val dArtist = dTa.substringAfter('|', "")

                val idMatch = dId.isNotBlank() && (dId == trackStableLower || dId == trackUriLower)
                val pathMatch = dPath.isNotBlank() && trackPathLower.isNotBlank() && dPath == trackPathLower
                val titleArtistMatch = dTitle.isNotBlank() && trackNormTitle == dTitle && (
                    (dArtist.isNotBlank() && trackNormArtist.isNotBlank() &&
                        (dArtist == trackNormArtist || dArtist.contains(trackNormArtist) || trackNormArtist.contains(dArtist))) ||
                        (dArtist.isBlank() && trackNormArtist.isBlank() && dTitle.length >= 4)
                    )
                idMatch || pathMatch || titleArtistMatch
            }
        }

        fun isDownloadedInEnbeesFolder(track: TrackEntity): Boolean {
            if (track.isOnlineStream) return false
            if (track.folderName.equals(OnlineTrackDownloader.ENBEES_MUSIC_FOLDER, ignoreCase = true)) {
                return true
            }
            val lowerPath = track.filePath.lowercase()
            return lowerPath.contains("/${OnlineTrackDownloader.ENBEES_MUSIC_FOLDER.lowercase()}/") ||
                lowerPath.contains("enbees%20music")
        }
    }
}
