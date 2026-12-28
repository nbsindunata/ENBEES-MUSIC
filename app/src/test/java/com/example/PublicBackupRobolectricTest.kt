package com.example

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

import com.example.data.local.EnbeesDatabase
import com.example.data.local.TrackEntity
import com.example.data.local.UserAudioPreferences
import com.example.data.lyrics.LrcParser
import com.example.data.lyrics.LyricsTranslatorService
import com.example.data.online.FailureDiagnosis
import com.example.data.online.YouTubeResolutionStrategy
import com.example.data.online.YouTubeSelfHealingEngine
import com.example.player.AudioPlayerManager
import com.example.repository.OnlinePlatform
import com.example.repository.OnlinePlaylistSuggestion
import com.example.repository.OnlineSearchFilter
import com.example.repository.OnlineStreamRepository
import com.example.viewmodel.LibrarySortOption
import com.example.viewmodel.SmartPlaylistType
import com.example.ui.i18n.AppLanguage
import com.example.ui.i18n.indonesianStrings
import com.example.ui.i18n.themeDisplayInfo
import com.example.ui.screens.PlayerLayoutStyle
import com.example.ui.theme.AppThemeOption
import com.example.ui.theme.backgroundGradientColorsFor
import com.example.ui.theme.displayFontForTheme
import com.example.ui.theme.bodyFontForTheme
import com.example.ui.theme.typographyForTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PublicBackupRobolectricTest {
    @Test
    fun publicBackupManager_serializesAndBlacklistsDeletedSongsAcrossReinstalls() {
        val downloadedTrack = TrackEntity(
            uriString = "content://media/external/audio/media/901",
            canonicalUri = "content://media/external/audio/media/901",
            title = "Bintang Kehidupan (Official Video)",
            artist = "Nike Ardilla",
            album = "Bintang Kehidupan",
            folderName = "Enbees Music",
            filePath = "/storage/emulated/0/Music/Enbees Music/Nike Ardilla - Bintang Kehidupan.m4a",
            bitrateKbps = 320
        )
        assertTrue(com.example.data.local.PublicBackupManager.isDownloadedInEnbeesFolder(downloadedTrack))

        val deletedEntity = com.example.data.local.PublicBackupManager.buildDeletedSongEntity(downloadedTrack)
        assertEquals(downloadedTrack.stableId, deletedEntity.trackId)
        assertEquals(downloadedTrack.filePath, deletedEntity.filePath)
        assertTrue(deletedEntity.normalizedTitleArtist.contains("bintang kehidupan"))

        // After uninstall/reinstall MediaStore assigns a brand-new content URI ID, yet blacklist still matches!
        val rescannedAfterReinstall = downloadedTrack.copy(
            uriString = "content://media/external/audio/media/9999",
            canonicalUri = "content://media/external/audio/media/9999",
            title = "Bintang Kehidupan",
            artist = "Nike Ardilla - Topic",
            filePath = ""
        )
        assertTrue(
            com.example.data.local.PublicBackupManager.isTrackBlacklisted(
                track = rescannedAfterReinstall,
                deletedSongs = listOf(deletedEntity)
            )
        )

        val unrelatedTrack = downloadedTrack.copy(
            uriString = "content://media/external/audio/media/555",
            canonicalUri = "content://media/external/audio/media/555",
            title = "Seberkas Sinar",
            artist = "Nike Ardilla",
            filePath = "/storage/emulated/0/Music/Enbees Music/Nike Ardilla - Seberkas Sinar.m4a"
        )
        assertFalse(
            com.example.data.local.PublicBackupManager.isTrackBlacklisted(
                track = unrelatedTrack,
                deletedSongs = listOf(deletedEntity)
            )
        )

        val backupDoc = com.example.data.local.EnbeesBackupDocument(
            version = 1,
            updatedAtMs = 1_700_000_000_000L,
            playlists = listOf(
                com.example.data.local.BackupPlaylist(
                    name = "Favorit Mobil",
                    description = "Slow Rock 90an",
                    tracks = listOf(
                        com.example.data.local.BackupPlaylistTrack(
                            title = "Kangen",
                            artist = "Dewa 19",
                            uriString = "enbees://youtube/kangen1",
                            folderName = "ONLINE:YOUTUBE"
                        )
                    )
                )
            ),
            deleted_songs = listOf(
                com.example.data.local.BackupDeletedSong(
                    trackId = deletedEntity.trackId,
                    filePath = deletedEntity.filePath,
                    normalizedTitleArtist = deletedEntity.normalizedTitleArtist,
                    deletedAtMs = deletedEntity.deletedAtMs
                )
            )
        )
        val json = com.example.data.local.PublicBackupManager.serializeBackupDocument(backupDoc)
        val parsed = com.example.data.local.PublicBackupManager.parseBackupDocument(json)
        assertTrue(parsed != null)
        assertEquals(1, parsed!!.playlists.size)
        assertEquals("Favorit Mobil", parsed.playlists[0].name)
        assertEquals("Kangen", parsed.playlists[0].tracks[0].title)
        assertEquals(1, parsed.deleted_songs.size)
        assertEquals(deletedEntity.normalizedTitleArtist, parsed.deleted_songs[0].normalizedTitleArtist)
    }
}
