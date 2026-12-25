package com.example

import android.view.KeyEvent
import com.example.data.local.TrackEntity
import com.example.player.AudioEngineBridge
import com.example.player.AudioPlayerManager
import com.example.player.PlaybackService
import com.example.repository.OnlineStreamRepository
import com.example.ui.theme.AppThemeOption
import com.example.ui.theme.bodyFontForTheme
import com.example.ui.theme.displayFontForTheme
import com.example.ui.theme.typographyForTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistAndEcosystemTest {

    @Test
    fun headsetAutoResume_onlyTriggersWithin30SecondsOfNoisyPause() {
        assertTrue(AudioEngineBridge.shouldAutoResumeAfterDisconnect(pausedByNoisyAtMs = 1_000L, nowElapsedMs = 15_000L))
        assertTrue(AudioEngineBridge.shouldAutoResumeAfterDisconnect(pausedByNoisyAtMs = 1_000L, nowElapsedMs = 31_000L))
        assertFalse(AudioEngineBridge.shouldAutoResumeAfterDisconnect(pausedByNoisyAtMs = 1_000L, nowElapsedMs = 31_001L))
        assertFalse(AudioEngineBridge.shouldAutoResumeAfterDisconnect(pausedByNoisyAtMs = 0L, nowElapsedMs = 5_000L))
        assertFalse(AudioEngineBridge.shouldAutoResumeAfterDisconnect(pausedByNoisyAtMs = 5_000L, nowElapsedMs = 4_000L))
    }

    @Test
    fun taskRemoval_stopsServiceAndUses30MinuteIdleGrace() {
        assertEquals(30 * 60_000L, AudioEngineBridge.IDLE_EMPTY_GRACE_MS)
        assertTrue(AudioEngineBridge.shouldStopServiceOnTaskRemoved(mediaItemCount = 1))
        assertTrue(AudioEngineBridge.shouldStopServiceOnTaskRemoved(mediaItemCount = 12))
        assertTrue(AudioEngineBridge.shouldStopServiceOnTaskRemoved(mediaItemCount = 0))
    }

    @Test
    fun mediaKeys_lockScreenNextAndPreviousWorkImmediatelyInsideConnectWindow() {
        assertFalse(
            PlaybackService.shouldIgnorePhantomMediaKey(
                keyCode = KeyEvent.KEYCODE_MEDIA_NEXT,
                repeatCount = 0,
                nowElapsedMs = 1_500L,
                lastDeviceConnectedAtMs = 1_000L,
                lastHeadsetHookAtMs = 0L
            )
        )
        assertFalse(
            PlaybackService.shouldIgnorePhantomMediaKey(
                keyCode = KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                repeatCount = 0,
                nowElapsedMs = 1_500L,
                lastDeviceConnectedAtMs = 1_000L,
                lastHeadsetHookAtMs = 0L
            )
        )
        assertTrue(
            PlaybackService.shouldIgnorePhantomMediaKey(
                keyCode = KeyEvent.KEYCODE_MEDIA_NEXT,
                repeatCount = 1,
                nowElapsedMs = 5_000L,
                lastDeviceConnectedAtMs = 0L,
                lastHeadsetHookAtMs = 0L
            )
        )
        assertTrue(
            PlaybackService.shouldIgnorePhantomMediaKey(
                keyCode = KeyEvent.KEYCODE_HEADSETHOOK,
                repeatCount = 0,
                nowElapsedMs = 1_500L,
                lastDeviceConnectedAtMs = 1_000L,
                lastHeadsetHookAtMs = 0L
            )
        )
    }

    @Test
    fun audioEngineBridge_cachesLibraryAndManagesNowPlayingReopenLifecycle() {
        val sample = listOf(
            TrackEntity(
                uriString = "content://media/external/audio/media/99",
                title = "Cached Track",
                artist = "Artist",
                album = "Album",
                folderName = "Music"
            )
        )
        AudioEngineBridge.updateCachedLibraryTracks(sample)
        assertEquals(sample, AudioEngineBridge.cachedLibraryTracks.value)
        AudioEngineBridge.updateCachedLibraryTracks(emptyList())

        AudioEngineBridge.requestOpenNowPlaying()
        assertTrue(AudioEngineBridge.pendingOpenNowPlaying.value)
        AudioEngineBridge.consumeOpenNowPlaying()
        assertFalse(AudioEngineBridge.pendingOpenNowPlaying.value)
    }

    @Test
    fun streamingBuffers_preventPlayPauseThrashing() {
        assertTrue(AudioPlayerManager.STREAM_MIN_BUFFER_MS >= 20_000)
        assertTrue(AudioPlayerManager.STREAM_MAX_BUFFER_MS >= 50_000)
        assertTrue(AudioPlayerManager.STREAM_PLAYBACK_BUFFER_MS in 300..800)
        assertTrue(AudioPlayerManager.STREAM_REBUFFER_MS in 800..2_000)
        assertTrue(AudioPlayerManager.STREAM_PLAYBACK_BUFFER_LOW_RAM_MS in 400..1_000)
        assertTrue(AudioPlayerManager.STREAM_REBUFFER_MS_LOW_RAM in 1_000..2_500)
    }

    @Test
    fun computeHypeQualityScore_prefersOfficialAndHiResOverSlowedCover() {
        val officialRelease = TrackEntity(
            uriString = "enbees://youtube/off1",
            title = "One Of The Girls (Official Audio)",
            artist = "The Weeknd - Topic",
            album = "YouTube Music",
            folderName = "ONLINE:YOUTUBE",
            bitrateKbps = 256
        )
        val slowedCover = TrackEntity(
            uriString = "enbees://youtube/cov1",
            title = "One Of The Girls (Slowed + Reverb Karaoke Cover)",
            artist = "Random Channel",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            bitrateKbps = 128
        )

        assertTrue(
            OnlineStreamRepository.computeHypeQualityScore(officialRelease) >
                OnlineStreamRepository.computeHypeQualityScore(slowedCover)
        )
    }

    @Test
    fun filterSameGenreAndLanguageCandidates_excludesDislikedTracksAndRejectedArtists() {
        val seed = TrackEntity(
            uriString = "enbees://youtube/seed1",
            title = "One Of The Girls",
            artist = "The Weeknd",
            album = "Alternative R&B",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 244_000L
        )
        val dislikedTrack = TrackEntity(
            uriString = "enbees://youtube/bad1",
            title = "Die For You",
            artist = "The Weeknd",
            album = "Starboy",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 260_000L
        )
        val dislikedKey = OnlineStreamRepository.trueIdentityKeyOrNull(dislikedTrack)!!
        val goodMatch = TrackEntity(
            uriString = "enbees://youtube/good1",
            title = "Snooze",
            artist = "SZA",
            album = "SOS",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 202_000L
        )
        val rejectedArtistTrack = TrackEntity(
            uriString = "enbees://youtube/rej1",
            title = "Random Song",
            artist = "Blocked Artist",
            album = "R&B",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 210_000L
        )

        val result = OnlineStreamRepository.filterSameGenreAndLanguageCandidates(
            candidates = listOf(dislikedTrack, rejectedArtistTrack, goodMatch),
            finishedTrack = seed,
            recentlyPlayedStableIds = emptySet(),
            excludedIdentityKeys = setOf(dislikedKey),
            rejectedArtists = setOf("blocked artist")
        )

        assertEquals(listOf(goodMatch), result)
        assertFalse(result.contains(dislikedTrack))
    }

    @Test
    fun typographyForTheme_usesThemeDistinctDisplayAndBodyFamilies() {
        val rosewood = typographyForTheme(AppThemeOption.ROSEWOOD_QUARTZ)
        val crimson = typographyForTheme(AppThemeOption.CRIMSON_ONYX)
        val espresso = typographyForTheme(AppThemeOption.ESPRESSO_GOLD)

        assertEquals(displayFontForTheme(AppThemeOption.ROSEWOOD_QUARTZ), rosewood.displaySmall.fontFamily)
        assertEquals(bodyFontForTheme(AppThemeOption.ROSEWOOD_QUARTZ), rosewood.bodyMedium.fontFamily)
        assertEquals(displayFontForTheme(AppThemeOption.CRIMSON_ONYX), crimson.headlineMedium.fontFamily)
        assertNotEquals(
            displayFontForTheme(AppThemeOption.ROSEWOOD_QUARTZ),
            displayFontForTheme(AppThemeOption.CRIMSON_ONYX)
        )
        assertNotEquals(
            bodyFontForTheme(AppThemeOption.ESPRESSO_GOLD),
            bodyFontForTheme(AppThemeOption.ROSEWOOD_QUARTZ)
        )
        assertEquals(espresso.labelSmall.fontFamily, rosewood.labelSmall.fontFamily)
    }
}
