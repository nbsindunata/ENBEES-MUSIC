package com.example.data.lyrics

import android.content.Context
import android.net.Uri
import com.example.data.local.LyricsDao
import com.example.data.local.LyricsEntity
import com.example.data.local.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

sealed interface LyricsFetchResult {
    data class Success(val lyrics: LyricsEntity) : LyricsFetchResult
    data class Candidates(val options: List<LrcLibTrackDto>) : LyricsFetchResult
    data class Error(val message: String) : LyricsFetchResult
}

class LyricsRepository(
    private val context: Context,
    private val lyricsDao: LyricsDao,
    private val apiService: LrcLibApiService = LrcLibApiService.create()
) {
    fun observeLyrics(trackUri: String): Flow<LyricsEntity?> =
        lyricsDao.observeLyricsForTrack(trackUri)

    suspend fun hasSavedLyrics(trackUri: String): Boolean = withContext(Dispatchers.IO) {
        val existing = lyricsDao.getLyricsForTrack(trackUri)
        existing != null && (existing.syncedLyrics.isNotBlank() || existing.plainLyrics.isNotBlank())
    }

    suspend fun autoFetchOnlineForTrack(track: TrackEntity): LyricsEntity? = withContext(Dispatchers.IO) {
        val existing = lyricsDao.getLyricsForTrack(track.uriString)
        if (existing != null && (existing.syncedLyrics.isNotBlank() || existing.plainLyrics.isNotBlank())) {
            return@withContext existing
        }

        val cleanTitle = track.title
            .replace(Regex("""\s*\([^)]*\)"""), "")
            .replace(Regex("""\s*\[[^]]*]"""), "")
            .trim()
            .ifBlank { track.title }

        val cleanArtist = if (track.artist == "Artis Tidak Diketahui") "" else track.artist
        val trackDurSec = (track.durationMs / 1000.0)

        // 1. Try exact match via /api/get when artist is known
        if (cleanArtist.isNotBlank()) {
            val exact = runCatching {
                apiService.getLyrics(
                    trackName = cleanTitle,
                    artistName = cleanArtist,
                    albumName = track.album.takeIf { it != "Koleksi Tunggal" && it != "Impor Lokal" },
                    durationSeconds = (track.durationMs / 1000L).toInt().takeIf { it > 0 }
                )
            }.getOrNull()

            if (exact != null && (!exact.syncedLyrics.isNullOrBlank() || !exact.plainLyrics.isNullOrBlank())) {
                val entity = LyricsEntity(
                    trackUri = track.uriString,
                    plainLyrics = exact.plainLyrics.orEmpty(),
                    syncedLyrics = exact.syncedLyrics.orEmpty(),
                    source = "LRCLIB Auto"
                )
                lyricsDao.saveLyrics(entity)
                return@withContext entity
            }
        }

        // 2. Quiet fallback to /api/search picking the closest verified match
        val query = listOf(cleanArtist, cleanTitle).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (query.isBlank()) return@withContext null

        val bestCandidate = runCatching {
            val results = apiService.searchLyrics(query)
                .filter { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }

            if (results.isEmpty()) return@runCatching null

            val matchingArtist = if (cleanArtist.isNotBlank()) {
                results.filter {
                    it.artistName?.contains(cleanArtist, ignoreCase = true) == true ||
                        cleanArtist.contains(it.artistName.orEmpty(), ignoreCase = true)
                }
            } else {
                emptyList()
            }

            val pool = matchingArtist.ifEmpty { results }
            val durationVerified = if (trackDurSec > 0) {
                pool.filter { cand ->
                    val d = cand.duration ?: return@filter false
                    kotlin.math.abs(d - trackDurSec) <= 20.0
                }
            } else {
                pool
            }

            val finalPool = when {
                durationVerified.isNotEmpty() -> durationVerified
                matchingArtist.isNotEmpty() -> matchingArtist
                trackDurSec <= 0 -> pool
                else -> emptyList()
            }

            finalPool.sortedWith(
                compareByDescending<LrcLibTrackDto> { !it.syncedLyrics.isNullOrBlank() }
                    .thenBy { cand ->
                        val d = cand.duration
                        if (d != null && trackDurSec > 0) kotlin.math.abs(d - trackDurSec) else 9999.0
                    }
            ).firstOrNull()
        }.getOrNull() ?: return@withContext null

        val entity = LyricsEntity(
            trackUri = track.uriString,
            plainLyrics = bestCandidate.plainLyrics.orEmpty(),
            syncedLyrics = bestCandidate.syncedLyrics.orEmpty(),
            source = "LRCLIB Auto"
        )
        lyricsDao.saveLyrics(entity)
        entity
    }

    suspend fun fetchOnlineForTrack(track: TrackEntity): LyricsFetchResult = withContext(Dispatchers.IO) {
        val cleanTitle = track.title
            .replace(Regex("""\s*\([^)]*\)"""), "")
            .replace(Regex("""\s*\[[^]]*]"""), "")
            .trim()
            .ifBlank { track.title }

        val cleanArtist = if (track.artist == "Artis Tidak Diketahui") "" else track.artist

        // 1. Try exact match via /api/get when artist is known
        if (cleanArtist.isNotBlank()) {
            val exact = runCatching {
                apiService.getLyrics(
                    trackName = cleanTitle,
                    artistName = cleanArtist,
                    albumName = track.album.takeIf { it != "Koleksi Tunggal" && it != "Impor Lokal" },
                    durationSeconds = (track.durationMs / 1000L).toInt().takeIf { it > 0 }
                )
            }.getOrNull()

            if (exact != null && (!exact.syncedLyrics.isNullOrBlank() || !exact.plainLyrics.isNullOrBlank())) {
                val entity = LyricsEntity(
                    trackUri = track.uriString,
                    plainLyrics = exact.plainLyrics.orEmpty(),
                    syncedLyrics = exact.syncedLyrics.orEmpty(),
                    source = "LRCLIB Online"
                )
                lyricsDao.saveLyrics(entity)
                return@withContext LyricsFetchResult.Success(entity)
            }
        }

        // 2. Fallback to /api/search
        val query = listOf(cleanArtist, cleanTitle).filter { it.isNotBlank() }.joinToString(" ")
        return@withContext searchOnlineLyrics(query)
    }

    suspend fun searchOnlineLyrics(query: String): LyricsFetchResult = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            return@withContext LyricsFetchResult.Error("Masukkan judul lagu atau artis untuk mencari lirik.")
        }
        return@withContext runCatching {
            val results = apiService.searchLyrics(trimmed)
                .filter { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
            if (results.isEmpty()) {
                LyricsFetchResult.Error("Lirik tidak ditemukan di database online. Anda bisa menempel atau mengimpor file .lrc secara manual.")
            } else {
                LyricsFetchResult.Candidates(results.take(10))
            }
        }.getOrElse { ex ->
            LyricsFetchResult.Error("Gagal menghubungi server lirik online (${ex.localizedMessage ?: "periksa koneksi internet"}).")
        }
    }

    suspend fun applyCandidate(trackUri: String, candidate: LrcLibTrackDto): LyricsEntity = withContext(Dispatchers.IO) {
        val entity = LyricsEntity(
            trackUri = trackUri,
            plainLyrics = candidate.plainLyrics.orEmpty(),
            syncedLyrics = candidate.syncedLyrics.orEmpty(),
            source = "LRCLIB Online",
            updatedAtMs = System.currentTimeMillis()
        )
        lyricsDao.saveLyrics(entity)
        entity
    }

    suspend fun saveManualLyrics(trackUri: String, rawText: String) = withContext(Dispatchers.IO) {
        val hasLrcTimestamps = LrcParser.parseSyncedLrc(rawText).isNotEmpty()
        val entity = LyricsEntity(
            trackUri = trackUri,
            plainLyrics = if (hasLrcTimestamps) "" else rawText.trim(),
            syncedLyrics = if (hasLrcTimestamps) rawText.trim() else "",
            source = if (hasLrcTimestamps) "LRC Manual" else "Teks Manual",
            updatedAtMs = System.currentTimeMillis()
        )
        lyricsDao.saveLyrics(entity)
    }

    suspend fun importLrcFile(trackUri: String, lrcFileUri: Uri): Boolean = withContext(Dispatchers.IO) {
        val content = runCatching {
            context.contentResolver.openInputStream(lrcFileUri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull() ?: return@withContext false

        if (content.isBlank()) return@withContext false
        val hasLrc = LrcParser.parseSyncedLrc(content).isNotEmpty()
        lyricsDao.saveLyrics(
            LyricsEntity(
                trackUri = trackUri,
                plainLyrics = if (hasLrc) "" else content.trim(),
                syncedLyrics = if (hasLrc) content.trim() else "",
                source = "File .LRC",
                updatedAtMs = System.currentTimeMillis()
            )
        )
        true
    }

    suspend fun deleteLyrics(trackUri: String) = withContext(Dispatchers.IO) {
        lyricsDao.deleteLyrics(trackUri)
    }
}
