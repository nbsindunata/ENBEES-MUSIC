package com.example.data.scanner

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.data.local.DeletedSongDao
import com.example.data.local.PublicBackupManager
import com.example.data.local.TrackDao
import com.example.data.local.TrackEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MusicLibraryScanner(
    private val context: Context,
    private val trackDao: TrackDao,
    private val deletedSongDao: DeletedSongDao? = null
) {
    suspend fun syncMediaStoreLibrary(): Int = withContext(Dispatchers.IO) {
        AlbumArtResolver.clearNoArtCache()
        val existingByUri = trackDao.getAllTracksSnapshot().associateBy { it.uriString }
        val discovered = mutableListOf<TrackEntity>()

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val deletedSongs = deletedSongDao?.getAllDeletedSongs().orEmpty()
        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.SIZE)
            add(MediaStore.Audio.Media.DATE_ADDED)
            add(MediaStore.Audio.Media.DATA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.Audio.Media.GENRE)
            }
        }.toTypedArray()

        val selection = "${MediaStore.Audio.Media.DURATION} >= ?"
        val selectionArgs = arrayOf("3000") // At least 3 seconds to skip short notification clips

        var querySucceeded = false
        runCatching {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else -1
                val genreCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.GENRE)
                } else -1

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id
                    )
                    val uriStr = contentUri.toString()
                    val displayName = cursor.getString(nameCol) ?: ""
                    val mime = cursor.getString(mimeCol) ?: ""
                    val fileSize = cursor.getLong(sizeCol)
                    val durationMs = cursor.getLong(durCol)
                    val rawPath = if (dataCol >= 0) cursor.getString(dataCol) ?: "" else ""
                    val relPath = if (relPathCol >= 0) cursor.getString(relPathCol) ?: "" else ""
                    val folderName = when {
                        rawPath.isNotBlank() -> rawPath
                            .substringBeforeLast('/', "")
                            .substringAfterLast('/', "Music")
                            .ifBlank { "Music" }
                        relPath.isNotBlank() -> relPath
                            .trimEnd('/')
                            .substringAfterLast('/', "Music")
                            .ifBlank { "Music" }
                        else -> "Music"
                    }

                    val existing = existingByUri[uriStr]
                    val specs = AudioInspector.inspect(
                        context = context,
                        uri = contentUri,
                        displayName = displayName,
                        mimeType = mime,
                        fileSizeBytes = fileSize,
                        knownDurationMs = durationMs
                    )

                    val mediaStoreTitle = cursor.getString(titleCol)?.takeIf {
                        it.isNotBlank() && !it.equals(displayName.substringBeforeLast('.'), ignoreCase = true)
                    }
                    val mediaStoreArtist = cursor.getString(artistCol)
                        ?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                    val mediaStoreAlbum = cursor.getString(albumCol)
                        ?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }

                    val rawTitle = if (existing?.hasCustomTags == true) {
                        existing.title
                    } else {
                        specs.title ?: mediaStoreTitle
                            ?: cursor.getString(titleCol)?.takeIf { it.isNotBlank() }
                            ?: displayName.substringBeforeLast('.').ifBlank { "Track Audio" }
                    }
                    val rawArtist = if (existing?.hasCustomTags == true) {
                        existing.artist
                    } else {
                        mediaStoreArtist ?: specs.artist ?: "Artis Tidak Diketahui"
                    }
                    val rawAlbum = if (existing?.hasCustomTags == true) {
                        existing.album
                    } else {
                        mediaStoreAlbum ?: specs.album ?: "Koleksi Tunggal"
                    }

                    val candidateTrack = TrackEntity(
                        uriString = uriStr,
                        mediaStoreId = id,
                        title = rawTitle,
                        artist = rawArtist,
                        album = rawAlbum,
                        albumId = cursor.getLong(albumIdCol),
                        durationMs = specs.durationMs.coerceAtLeast(durationMs),
                        folderName = folderName,
                        filePath = rawPath,
                        fileSizeBytes = fileSize,
                        mimeType = mime,
                        formatLabel = specs.formatLabel,
                        sampleRateHz = specs.sampleRateHz,
                        bitDepth = specs.bitDepth,
                        bitrateKbps = specs.bitrateKbps,
                        channels = specs.channels,
                        isLossless = specs.isLossless,
                        isHiRes = specs.isHiRes,
                        dateAddedSec = cursor.getLong(dateCol),
                        isFavorite = existing?.isFavorite ?: false,
                        playCount = existing?.playCount ?: 0,
                        totalPlayedMs = existing?.totalPlayedMs ?: 0L,
                        lastPlayedAtMs = existing?.lastPlayedAtMs ?: 0L,
                        isImportedSaf = false,
                        hasCustomTags = existing?.hasCustomTags ?: false,
                        isRemovedByUser = false,
                        genre = (if (genreCol >= 0) cursor.getString(genreCol) else null)
                            ?.takeIf { it.isNotBlank() }
                            ?: specs.genre?.takeIf { it.isNotBlank() }
                            ?: existing?.genre.orEmpty()
                    )
                    val isBlacklisted = PublicBackupManager.isTrackBlacklisted(candidateTrack, deletedSongs)
                    discovered += candidateTrack.copy(
                        isRemovedByUser = (existing?.isRemovedByUser ?: false) || isBlacklisted
                    )
                }
                querySucceeded = true
            }
        }

        if (discovered.isNotEmpty()) {
            trackDao.upsertTracks(discovered)
            trackDao.deleteRemovedMediaStoreTracks(discovered.map { it.uriString })
        } else if (querySucceeded && existingByUri.isEmpty()) {
            // Genuinely empty device and nothing stored: safe to clean.
            trackDao.deleteAllMediaStoreTracks()
        }
        // Otherwise the query failed (permission revoked, MediaStore
        // error, SD card unmounted) or returned empty while a library
        // exists. Never wipe stored tracks/favorites/play counts on a
        // failed scan — stale rows are recoverable, deleted ones are not.

        discovered.count { !it.isRemovedByUser }
    }

    suspend fun importSafAudioUris(uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext 0
        val existingByUri = trackDao.getAllTracksSnapshot().associateBy { it.uriString }
        val imported = mutableListOf<TrackEntity>()

        for (uri in uris) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "Audio"
            var fileSize = 0L
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                if (c.moveToFirst()) {
                    if (nameIdx >= 0) displayName = c.getString(nameIdx) ?: displayName
                    if (sizeIdx >= 0) fileSize = c.getLong(sizeIdx)
                }
            }
            val mime = context.contentResolver.getType(uri) ?: ""
            val specs = AudioInspector.inspect(
                context = context,
                uri = uri,
                displayName = displayName,
                mimeType = mime,
                fileSizeBytes = fileSize
            )
            val uriStr = uri.toString()
            val existing = existingByUri[uriStr]
            imported += TrackEntity(
                uriString = uriStr,
                mediaStoreId = 0L,
                title = if (existing?.hasCustomTags == true) existing.title else (specs.title ?: displayName.substringBeforeLast('.')),
                artist = if (existing?.hasCustomTags == true) existing.artist else (specs.artist ?: "Artis Tidak Diketahui"),
                album = if (existing?.hasCustomTags == true) existing.album else (specs.album ?: "Impor Lokal"),
                albumId = 0L,
                durationMs = specs.durationMs,
                folderName = "Impor Langsung",
                filePath = uriStr,
                fileSizeBytes = fileSize,
                mimeType = mime,
                formatLabel = specs.formatLabel,
                sampleRateHz = specs.sampleRateHz,
                bitDepth = specs.bitDepth,
                bitrateKbps = specs.bitrateKbps,
                channels = specs.channels,
                isLossless = specs.isLossless,
                isHiRes = specs.isHiRes,
                dateAddedSec = System.currentTimeMillis() / 1000L,
                isFavorite = existing?.isFavorite ?: false,
                playCount = existing?.playCount ?: 0,
                totalPlayedMs = existing?.totalPlayedMs ?: 0L,
                lastPlayedAtMs = existing?.lastPlayedAtMs ?: 0L,
                isImportedSaf = true,
                hasCustomTags = existing?.hasCustomTags ?: false,
                isRemovedByUser = false
            )
        }

        if (imported.isNotEmpty()) {
            trackDao.upsertTracks(imported)
        }
        imported.size
    }

    @OptIn(FlowPreview::class)
    fun observeMediaStoreChanges(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        val resolver: ContentResolver = context.contentResolver
        resolver.registerContentObserver(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            true,
            observer
        )
        awaitClose {
            resolver.unregisterContentObserver(observer)
        }
    }.debounce(1200L)

    fun startAutoSyncObserver(scope: CoroutineScope, onSynced: (Int) -> Unit = {}) {
        scope.launch {
            observeMediaStoreChanges().collect {
                val count = syncMediaStoreLibrary()
                onSynced(count)
            }
        }
    }
}
