package com.example

import com.example.data.local.EnbeesDatabase
import com.example.data.local.TrackEntity
import com.example.data.local.UserAudioPreferences
import com.example.data.lyrics.LocalLyricsCalibration
import com.example.data.lyrics.LocalLyricsSyncEngine
import com.example.data.lyrics.LrcLine
import com.example.data.lyrics.LrcParser
import com.example.data.lyrics.PcmVocalFrame
import com.example.data.lyrics.LyricsTranslatorService
import com.example.data.online.FailureDiagnosis
import com.example.data.online.YouTubeResolutionStrategy
import com.example.data.online.YouTubeSelfHealingEngine
import com.example.player.AudioPlayerManager
import com.example.repository.OnlinePlatform
import com.example.repository.OnlinePlaylistSuggestion
import com.example.repository.OnlineSearchFilter
import com.example.repository.OnlineStreamHelpers
import com.example.repository.OnlineStreamChartsParser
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

class ExampleUnitTest {
    @Test
    fun youTubeStreamRepository_initializesNewPipeAndParsesUrlsAndErrors() {
        val repo = OnlineStreamRepository()
        repo.ensureNewPipeInitialized()
        assertTrue(NewPipe.getDownloader() != null)
        assertEquals("YouTube", ServiceList.YouTube.serviceInfo.name)

        assertEquals(
            "dQw4w9WgXcQ",
            OnlineStreamRepository.extractVideoIdFromUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL123")
        )
        assertEquals(
            "dQw4w9WgXcQ",
            OnlineStreamRepository.extractVideoIdFromUrl("https://youtu.be/dQw4w9WgXcQ?si=abc")
        )
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            OnlineStreamRepository.toYouTubeWatchUrl("enbees://youtube/dQw4w9WgXcQ")
        )

        val androidUa = OnlineStreamRepository.inferUserAgentForExtractedStream("https://rr1.googlevideo.com/videoplayback?c=ANDROID")
        assertTrue(androidUa.contains("com.google.android.youtube"))

        val recaptchaMsg = OnlineStreamRepository.toFriendlyErrorMessage(
            ReCaptchaException("captcha", "https://youtube.com"),
            isSearch = false
        )
        assertTrue(recaptchaMsg.contains("CAPTCHA", ignoreCase = true))

        val ageMsg = OnlineStreamRepository.toFriendlyErrorMessage(
            AgeRestrictedContentException("18+"),
            isSearch = false
        )
        assertTrue(ageMsg.contains("usia", ignoreCase = true))

        val ioMsg = OnlineStreamRepository.toFriendlyErrorMessage(
            IOException("timeout"),
            isSearch = true
        )
        assertTrue(ioMsg.contains("koneksi", ignoreCase = true))
    }

    @Test
    fun onlinePlatform_fromTrack_identifiesSourceCorrectly() {
        val ccMixterTrack = TrackEntity(
            uriString = "https://ccmixter.org/content/artist/song.flac",
            title = "Test Song",
            artist = "Artist",
            album = "ccMixter",
            folderName = "ONLINE:CCMIXTER"
        )
        val ytTrack = TrackEntity(
            uriString = "enbees://youtube/abc123",
            title = "Test Song",
            artist = "Artist",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE"
        )
        val saavnTrack = TrackEntity(
            uriString = "https://aac.saavncdn.com/test_320.mp4",
            title = "Test Song",
            artist = "Artist",
            album = "JioSaavn",
            folderName = "ONLINE:JIOSAAVN"
        )
        val bandcampTrack = TrackEntity(
            uriString = "enbees://bandcamp/https%3A%2F%2Fartist.bandcamp.com%2Ftrack%2Fdemo",
            title = "Test Song",
            artist = "Artist",
            album = "Bandcamp",
            folderName = "ONLINE:BANDCAMP"
        )
        val localTrack = TrackEntity(
            uriString = "content://media/external/audio/media/1",
            title = "Local FLAC",
            artist = "Artist",
            album = "Album",
            folderName = "Music"
        )

        assertEquals(OnlinePlatform.CCMIXTER, OnlinePlatform.fromTrack(ccMixterTrack))
        assertEquals(OnlinePlatform.YOUTUBE, OnlinePlatform.fromTrack(ytTrack))
        assertEquals(OnlinePlatform.JIOSAAVN, OnlinePlatform.fromTrack(saavnTrack))
        assertEquals(OnlinePlatform.BANDCAMP, OnlinePlatform.fromTrack(bandcampTrack))
        assertNull(OnlinePlatform.fromTrack(localTrack))
    }

    @Test
    fun sortByHighestAudioQuality_ordersHiResThenLosslessThenBitrateDesc() {
        val mp3Low = TrackEntity(
            uriString = "https://example.com/128.mp3",
            title = "Track MP3 128",
            artist = "Artist",
            album = "SoundCloud",
            folderName = "ONLINE:SOUNDCLOUD",
            formatLabel = "MP3",
            sampleRateHz = 44100,
            bitDepth = 16,
            bitrateKbps = 128
        )
        val aac320 = TrackEntity(
            uriString = "https://aac.saavncdn.com/song_320.mp4",
            title = "Track AAC 320",
            artist = "Artist",
            album = "JioSaavn",
            folderName = "ONLINE:JIOSAAVN",
            formatLabel = "AAC",
            sampleRateHz = 44100,
            bitDepth = 16,
            bitrateKbps = 320
        )
        val flac16 = TrackEntity(
            uriString = "https://archive.org/download/item/song.flac",
            title = "Track FLAC 16",
            artist = "Artist",
            album = "Archive",
            folderName = "ONLINE:ARCHIVE",
            formatLabel = "FLAC",
            sampleRateHz = 44100,
            bitDepth = 16,
            bitrateKbps = 1000,
            isLossless = true,
            isHiRes = false
        )
        val flacHiRes = TrackEntity(
            uriString = "https://archive.org/download/item/song24.flac",
            title = "Track HiRes 24",
            artist = "Artist",
            album = "Archive",
            folderName = "ONLINE:ARCHIVE",
            formatLabel = "FLAC",
            sampleRateHz = 96000,
            bitDepth = 24,
            bitrateKbps = 3200,
            isLossless = true,
            isHiRes = true
        )

        val sorted = OnlineStreamRepository.sortByHighestAudioQuality(listOf(mp3Low, aac320, flac16, flacHiRes))
        assertEquals(listOf(flacHiRes, flac16, aac320, mp3Low), sorted)
    }

    @Test
    fun decryptJioSaavnUrl_decryptsAndUpgradesTo320Kbps() {
        val plainUrl = "http://aac.saavncdn.com/123/sample_track_96.mp4"
        val keySpec = SecretKeySpec("38346591".toByteArray(Charsets.UTF_8), "DES")
        val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, keySpec)
        val encryptedB64 = Base64.getEncoder().encodeToString(cipher.doFinal(plainUrl.toByteArray(Charsets.UTF_8)))

        val decrypted320 = OnlineStreamRepository.decryptJioSaavnUrl(encryptedB64, prefer320 = true)
        assertEquals("https://aac.saavncdn.com/123/sample_track_320.mp4", decrypted320)

        val decrypted160 = OnlineStreamRepository.decryptJioSaavnUrl(encryptedB64, prefer320 = false)
        assertEquals("https://aac.saavncdn.com/123/sample_track_160.mp4", decrypted160)
    }

    @Test
    fun buildCleanSearchCandidates_parsesArtistDashTitleAndStripsTags() {
        val candidates = OnlineStreamRepository.buildCleanSearchCandidates(
            rawTitle = "01 - Coldplay - Yellow (Official Audio) [HD].flac",
            rawArtist = "Artis Online"
        )
        assertTrue(candidates.any { it.first.equals("Coldplay", ignoreCase = true) && it.second.equals("Yellow", ignoreCase = true) })
    }

    @Test
    fun lrcParser_parsesSyncedLines() {
        val lines = LrcParser.parseSyncedLrc("[00:12.50] First line\n[01:02.00] Second line")
        assertEquals(2, lines.size)
        assertEquals(12_500L, lines[0].timeMs)
        assertEquals("First line", lines[0].text)
        assertEquals(62_000L, lines[1].timeMs)
    }

    @Test
    fun sortOption_fromKey_fallsBackToQualityDesc() {
        assertEquals(LibrarySortOption.TITLE_ASC, LibrarySortOption.fromKey("TITLE_ASC"))
        assertTrue(LibrarySortOption.fromKey("unknown") == LibrarySortOption.QUALITY_DESC)
    }

    @Test
    fun appThemeOption_hasTwentyDistinctThemesAndSafeFallbacks() {
        assertEquals(20, AppThemeOption.entries.size)
        assertEquals(AppThemeOption.ENBEES_SIGNATURE, AppThemeOption.fromKey("unknown", darkFallback = true))
        assertEquals(AppThemeOption.ROYAL_MANUSCRIPT, AppThemeOption.fromKey("unknown", darkFallback = false))
        assertEquals(AppThemeOption.ROYAL_MANUSCRIPT, AppThemeOption.ENBEES_SIGNATURE.toggledCounterpart())
        assertEquals(AppThemeOption.ENBEES_SIGNATURE, AppThemeOption.ROYAL_MANUSCRIPT.toggledCounterpart())
        assertEquals(AppThemeOption.DEEP_SPACE, AppThemeOption.fromKey("midnight_sapphire"))
        assertEquals(AppThemeOption.HITAM_OLED, AppThemeOption.fromKey("obsidian_gold"))
        assertEquals(AppThemeOption.SAKURA_KYOTO, AppThemeOption.SYNTHWAVE.toggledCounterpart())
        assertEquals(AppThemeOption.SYNTHWAVE, AppThemeOption.SAKURA_KYOTO.toggledCounterpart())
    }

    @Test
    fun themeDisplayInfo_allThemesHaveElegantNamesWithoutPersonaLabels() {
        val forbiddenWords = listOf("wanita", "pria", "kasar", "frontal", "karir", "muda", "tua", "mapan")
        for (lang in listOf(AppLanguage.INDONESIAN, AppLanguage.ENGLISH)) {
            val titles = mutableSetOf<String>()
            for (theme in AppThemeOption.entries) {
                val info = themeDisplayInfo(theme, lang)
                assertTrue(info.title.isNotBlank())
                assertTrue(info.subtitle.isNotBlank())
                assertTrue(info.isDarkLabel.isNotBlank())
                titles.add(info.title)
                val lowerTitle = info.title.lowercase()
                for (word in forbiddenWords) {
                    assertTrue("Theme title '${info.title}' must not contain '$word'", !lowerTitle.contains(word))
                }
            }
            assertEquals(20, titles.size)
        }
    }

    @Test
    fun indonesianDedicationStrings_matchExactRequiredCopy() {
        val s = indonesianStrings()
        assertEquals("DARI ENBEES, UNTUK PENDENGAR SEJATI", s.enbeesTributeEyebrow)
        assertEquals("Setiap Bit Adalah Janji.", s.enbeesTributeHeadline)
        assertEquals(
            "Musik lahir dari napas, getar senar, dan ruang yang merekamnya. Tugas kami sederhana namun sakral: mengantarnya ke telinga Anda tanpa mengurangi sehelai pun kejujurannya — tanpa resample tersembunyi, tanpa kompromi, tanpa dusta.",
            s.enbeesTributeParagraph1
        )
        assertEquals(
            "Dari berkas Hi-Res di pustaka Anda hingga DAC USB yang berdenyut bit-perfect, Enbees menjaga jalurnya tetap murni. Dan bila Anda ingin menyelam lebih dalam, setiap nuansa kami serahkan ke tangan Anda — karena telinga Andalah maestro terakhirnya.",
            s.enbeesTributeParagraph2
        )
        assertEquals("Dengarkanlah sebagaimana ia dilahirkan: utuh, jujur, dan berdenyut hidup.", s.enbeesTributeClosing)
        assertEquals("— Enbees | Setia pada Setiap Bit", s.enbeesPledgeBadge)
    }

    @Test
    fun youTubeStreamRepository_mapsBotVerificationContentErrorAccurately() {
        val botError = org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException(
            "Got error: \"Sign in to confirm that you're not a bot\""
        )
        val botMsg = OnlineStreamRepository.toFriendlyErrorMessage(botError, isSearch = false)
        assertTrue(
            botMsg.contains("verification", ignoreCase = true) ||
                botMsg.contains("recovery", ignoreCase = true)
        )

        val deletedError = org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException(
            "This video is unavailable"
        )
        val deletedMsg = OnlineStreamRepository.toFriendlyErrorMessage(deletedError, isSearch = false)
        assertTrue(
            deletedMsg.contains("unavailable", ignoreCase = true) ||
                deletedMsg.contains("removed", ignoreCase = true)
        )
    }

    @Test
    fun cleanRawTrackTitle_stripsPipeOfficialAndOstSuffixes() {
        assertEquals(
            "Rossa - Ayat Ayat Cinta",
            OnlineStreamRepository.cleanRawTrackTitle("Rossa - Ayat Ayat Cinta | Official Music Video")
        )
        assertEquals(
            "Rossa - Aku Baik Saja",
            OnlineStreamRepository.cleanRawTrackTitle("Rossa - Aku Baik Saja OST. Takdir Cinta")
        )
    }

    @Test
    fun scoreCrossPlatformMatch_prefersExactOriginalAndRejectsRemix() {
        val repo = OnlineStreamRepository()
        val ytRef = TrackEntity(
            uriString = "enbees://youtube/a_QUsz48A-o",
            title = "Rossa - Aku Baik Saja OST. Takdir Cinta",
            artist = "Rossa Official",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 266_000L
        )
        val scOriginal = TrackEntity(
            uriString = "https://cf-hls-media.sndcdn.com/playlist/sample.m3u8",
            title = "Aku Baik Saja",
            artist = "Rossa",
            album = "SoundCloud",
            folderName = "ONLINE:SOUNDCLOUD",
            durationMs = 265_000L,
            bitrateKbps = 128
        )
        val scRemix = TrackEntity(
            uriString = "https://cf-media.sndcdn.com/remix.mp3",
            title = "Aku Baik Saja (Breakbeat Slowed Remix)",
            artist = "DJ Sample",
            album = "SoundCloud",
            folderName = "ONLINE:SOUNDCLOUD",
            durationMs = 265_000L,
            bitrateKbps = 128
        )
        val scCompilation = TrackEntity(
            uriString = "https://cf-media.sndcdn.com/mix.mp3",
            title = "Rossa Full Album Nonstop Aku Baik Saja",
            artist = "Rossa",
            album = "SoundCloud",
            folderName = "ONLINE:SOUNDCLOUD",
            durationMs = 1_800_000L,
            bitrateKbps = 128
        )

        val originalScore = repo.scoreCrossPlatformMatch(ytRef, scOriginal)
        val remixScore = repo.scoreCrossPlatformMatch(ytRef, scRemix)
        val compilationScore = repo.scoreCrossPlatformMatch(ytRef, scCompilation)

        assertTrue("Expected positive match score for original track, got $originalScore", originalScore > 2.5)
        assertTrue("Expected remix to be rejected, got $remixScore", remixScore < 0.0)
        assertTrue("Expected compilation mix to be rejected, got $compilationScore", compilationScore < 0.0)
    }

    @Test
    fun youTubeWebViewExtractor_detectsUnsupportedEmulatorsAndSkipsHeavyAssets() {
        assertTrue(
            com.example.data.online.YouTubeWebViewExtractor.isUnsupportedRendererEnvironment(
                fingerprint = "google/sdk_gphone64_x86_64/emu64x:15/AP31/123:userdebug/dev-keys",
                model = "sdk_gphone64_x86_64",
                manufacturer = "Google",
                brand = "google",
                device = "emu64x",
                product = "sdk_gphone64_x86_64",
                hardware = "ranchu"
            )
        )
        assertTrue(
            com.example.data.online.YouTubeWebViewExtractor.isUnsupportedRendererEnvironment(
                fingerprint = "google/aosp_cf_x86_64_phone/vsoc_x86_64:14/AP2A/123:userdebug/test-keys",
                model = "Cuttlefish x86_64 phone",
                manufacturer = "Google",
                brand = "google",
                device = "vsoc_x86_64",
                product = "aosp_cf_x86_64_phone",
                hardware = "cutf_cvm"
            )
        )
        assertTrue(
            !com.example.data.online.YouTubeWebViewExtractor.isUnsupportedRendererEnvironment(
                fingerprint = "google/husky/husky:15/AP4A/123:user/release-keys",
                model = "Pixel 8 Pro",
                manufacturer = "Google",
                brand = "google",
                device = "husky",
                product = "husky",
                hardware = "husky"
            )
        )
        assertTrue(
            com.example.data.online.YouTubeWebViewExtractor.shouldSkipHeavyWebResource(
                "https://i.ytimg.com/vi/abc123/hqdefault.jpg"
            )
        )
        assertTrue(
            !com.example.data.online.YouTubeWebViewExtractor.shouldSkipHeavyWebResource(
                "https://rr1---sn-4g5e6nsz.googlevideo.com/videoplayback?itag=251"
            )
        )
    }

    @Test
    fun youTubeAuthHelper_normalizesCookiesAndComputesSapisidHash() {
        val rawHeader = "Cookie: VISITOR_INFO1_LIVE=xyz; SAPISID=my_sapi_secret/123; __Secure-3PAPISID=my_3p_secret/456; SID=abc"
        val normalized = com.example.data.online.YouTubeAuthHelper.normalizeCookieInput(rawHeader)
        assertTrue(com.example.data.online.YouTubeAuthHelper.hasValidYouTubeAuthCookies(normalized))
        assertEquals("my_sapi_secret/123", com.example.data.online.YouTubeAuthHelper.extractCookieValue(normalized, "SAPISID"))

        val auth = com.example.data.online.YouTubeAuthHelper.buildSapisidAuthorizationHeader(
            rawCookies = normalized,
            origin = "https://www.youtube.com",
            timestampSec = 1700000000L
        )
        assertTrue(!auth.isNullOrBlank())
        assertTrue(auth!!.contains("SAPISIDHASH 1700000000_"))
        assertTrue(auth.contains("SAPISID3PHASH 1700000000_"))
        assertTrue(Regex("""SAPISIDHASH 1700000000_[0-9a-f]{40}""").containsMatchIn(auth))

        val netscape = """
            # Netscape HTTP Cookie File
            .youtube.com	TRUE	/	TRUE	1799999999	SAPISID	netscape_sapi_val
            .youtube.com	TRUE	/	FALSE	1799999999	SID	netscape_sid_val
            .example.com	TRUE	/	FALSE	1799999999	OTHER	ignore_me
        """.trimIndent()
        val netscapeNorm = com.example.data.online.YouTubeAuthHelper.normalizeCookieInput(netscape)
        assertTrue(com.example.data.online.YouTubeAuthHelper.hasValidYouTubeAuthCookies(netscapeNorm))
        assertEquals("netscape_sapi_val", com.example.data.online.YouTubeAuthHelper.extractCookieValue(netscapeNorm, "SAPISID"))
        assertNull(com.example.data.online.YouTubeAuthHelper.extractCookieValue(netscapeNorm, "OTHER"))

        assertTrue(com.example.data.online.YouTubeAuthHelper.isYouTubeHost("https://www.youtube.com/youtubei/v1/player"))
        assertTrue(!com.example.data.online.YouTubeAuthHelper.isYouTubeHost("https://api-v2.soundcloud.com/tracks"))
    }

    @Test
    fun sortBySearchRelevanceThenQuality_enforcesRelevanceFirstThenHighestQualityAcrossPlatforms() {
        val unrelatedHiRes = TrackEntity(
            uriString = "https://archive.org/download/symphony/symphony.flac",
            title = "Symphony No 5 Allegro",
            artist = "Philharmonic Orchestra",
            album = "Internet Archive",
            folderName = "ONLINE:ARCHIVE",
            formatLabel = "FLAC",
            sampleRateHz = 96000,
            bitDepth = 24,
            bitrateKbps = 3200,
            isLossless = true,
            isHiRes = true
        )
        val youtubeCopy = TrackEntity(
            uriString = "enbees://youtube/abc123",
            title = "Rossa - Ayat Ayat Cinta | Official Music Video",
            artist = "Trinity Optima Production",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            formatLabel = "OPUS",
            sampleRateHz = 48000,
            bitDepth = 16,
            bitrateKbps = 160
        )
        val soundCloudCopy = TrackEntity(
            uriString = "enbees://soundcloud/sc999",
            title = "Ayat Ayat Cinta",
            artist = "Rossa",
            album = "SoundCloud",
            folderName = "ONLINE:SOUNDCLOUD",
            formatLabel = "AAC",
            sampleRateHz = 44100,
            bitDepth = 16,
            bitrateKbps = 256
        )
        val audiusFlacCopy = TrackEntity(
            uriString = "https://audius.co/stream/rossa_ayat.flac",
            title = "Ayat Ayat Cinta",
            artist = "Rossa",
            album = "Audius",
            folderName = "ONLINE:AUDIUS",
            formatLabel = "FLAC",
            sampleRateHz = 44100,
            bitDepth = 16,
            bitrateKbps = 1100,
            isLossless = true
        )
        val remixCopy = TrackEntity(
            uriString = "https://hearthis.at/dj/remix.mp3",
            title = "Rossa - Ayat Ayat Cinta (Breakbeat Remix)",
            artist = "DJ Demo",
            album = "Hearthis",
            folderName = "ONLINE:HEARTHIS",
            formatLabel = "MP3",
            sampleRateHz = 44100,
            bitDepth = 16,
            bitrateKbps = 320
        )

        val sorted = OnlineStreamRepository.sortBySearchRelevanceThenQuality(
            tracks = listOf(unrelatedHiRes, youtubeCopy, remixCopy, soundCloudCopy, audiusFlacCopy),
            query = "Rossa Ayat Ayat Cinta"
        )

        // Same relevant song across platforms comes first sorted strictly by highest audio quality,
        // followed by remix variant, and unrelated Hi-Res stays at the bottom.
        assertEquals(
            listOf(audiusFlacCopy, soundCloudCopy, youtubeCopy, remixCopy, unrelatedHiRes),
            sorted
        )
    }

    @Test
    fun manualSearch_qualityFirst_officialJioSaavnDoesNotOutrankHiRes() {
        val officialJioSaavn = TrackEntity(
            uriString = "https://aac.saavncdn.com/kangen_320.mp4",
            title = "Kangen",
            artist = "Dewa 19",
            album = "Dewa 19",
            folderName = "ONLINE:JIOSAAVN",
            formatLabel = "AAC",
            sampleRateHz = 44100,
            bitDepth = 16,
            bitrateKbps = 320,
            durationMs = 312_000L
        )
        val hiResArchive = TrackEntity(
            uriString = "https://archive.org/download/kangen/kangen_24_96.flac",
            title = "Kangen",
            artist = "Dewa 19",
            album = "Archive",
            folderName = "ONLINE:ARCHIVE",
            formatLabel = "FLAC",
            sampleRateHz = 96000,
            bitDepth = 24,
            bitrateKbps = 2900,
            isLossless = true,
            isHiRes = true,
            durationMs = 312_000L
        )
        val sorted = OnlineStreamRepository.sortBySearchRelevanceThenQuality(
            tracks = listOf(officialJioSaavn, hiResArchive),
            query = "Dewa 19 Kangen"
        )
        assertEquals(listOf(hiResArchive, officialJioSaavn), sorted)
    }

    @Test
    fun youTubeCipherOperations_andApiHostMatching_workDeterministically() {
        assertTrue(com.example.data.online.YouTubeAuthHelper.isYouTubeApiHost("https://youtubei.googleapis.com/youtubei/v1/player"))
        assertTrue(com.example.data.online.YouTubeAuthHelper.isYouTubeApiHost("https://www.youtube.com/watch?v=abc"))
        assertTrue(!com.example.data.online.YouTubeAuthHelper.isYouTubeApiHost("https://example.com/api"))

        val mockPlayerJs = """
            var ab=function(a){a=a.split("");cd.sw(a,3);cd.sp(a,2);cd.rv(a);return a.join("")};
            var cd={
                rv:function(a){a.reverse()},
                sp:function(a,b){a.splice(0,b)},
                sw:function(a,b){var c=a[0];a[0]=a[b%a.length];a[b%a.length]=c}
            };
        """.trimIndent()

        val ops = com.example.data.online.YouTubeAuthHelper.parseCipherOperations(mockPlayerJs)
        assertEquals(3, ops.size)
        assertEquals(com.example.data.online.YouTubeAuthHelper.CipherOpType.SWAP, ops[0].type)
        assertEquals(3, ops[0].param)
        assertEquals(com.example.data.online.YouTubeAuthHelper.CipherOpType.SPLICE, ops[1].type)
        assertEquals(2, ops[1].param)
        assertEquals(com.example.data.online.YouTubeAuthHelper.CipherOpType.REVERSE, ops[2].type)

        val solved = com.example.data.online.YouTubeAuthHelper.applyCipherOperations("abcdefgh", ops)
        // 1. swap(3): 'a' and 'd' -> "dbcaefgh"
        // 2. splice(2): drop first 2 -> "caefgh"
        // 3. reverse: "hgfeac"
        assertEquals("hgfeac", solved)

        val parsedParams = com.example.data.online.YouTubeAuthHelper.parseFormEncodedParams("s=my_signature&sp=sig&url=https%3A%2F%2Fgooglevideo.com%2Fvideoplayback")
        assertEquals("my_signature", parsedParams["s"])
        assertEquals("sig", parsedParams["sp"])
        assertEquals("https://googlevideo.com/videoplayback", parsedParams["url"])
    }

    @Test
    fun backupStreamRegistry_registersAndPopsFallbackStreams() {
        val primary = "https://googlevideo.com/videoplayback?itag=140&primary=true"
        val backupM4a = "https://googlevideo.com/videoplayback?itag=139&backup=m4a"
        val backupOpus = "https://googlevideo.com/videoplayback?itag=251&backup=opus"

        com.example.player.BackupStreamRegistry.clearAll()
        assertFalse(com.example.player.BackupStreamRegistry.hasBackup(primary))

        // Register valid backups with empty and duplicate filtering
        com.example.player.BackupStreamRegistry.registerBackupStreams(
            primaryUri = primary,
            backupUrls = listOf("", backupOpus, "   ", backupM4a, backupOpus, primary)
        )

        assertTrue(com.example.player.BackupStreamRegistry.hasBackup(primary))
        assertEquals(backupOpus, com.example.player.BackupStreamRegistry.popNextBackupStream(primary))
        assertTrue(com.example.player.BackupStreamRegistry.hasBackup(primary))
        assertEquals(backupM4a, com.example.player.BackupStreamRegistry.popNextBackupStream(primary))
        assertFalse(com.example.player.BackupStreamRegistry.hasBackup(primary))
        assertNull(com.example.player.BackupStreamRegistry.popNextBackupStream(primary))
    }

    @Test
    fun enbeesDatabaseAndEnglishDefault_matchBrandingAndDefaults() {
        assertEquals("enbees_audio.db", EnbeesDatabase.DATABASE_NAME)
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromCode(null))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromCode("unknown"))
        val defaults = UserAudioPreferences()
        assertEquals("en", defaults.appLanguageCode)
        assertFalse(defaults.hasSelectedInitialLanguage)
    }

    @Test
    fun typographyForTheme_mapsDistinctCharacterFontsPerTheme() {
        val espressoTypo = typographyForTheme(AppThemeOption.KEDAI_KOPI)
        val forgeTypo = typographyForTheme(AppThemeOption.PREAMP_RACK)
        val sapphireTypo = typographyForTheme(AppThemeOption.DEEP_SPACE)

        assertNotEquals(
            displayFontForTheme(AppThemeOption.KEDAI_KOPI),
            displayFontForTheme(AppThemeOption.PREAMP_RACK)
        )
        assertNotEquals(
            bodyFontForTheme(AppThemeOption.KEDAI_KOPI),
            bodyFontForTheme(AppThemeOption.DEEP_SPACE)
        )
        assertEquals(
            displayFontForTheme(AppThemeOption.PREAMP_RACK),
            forgeTypo.displaySmall.fontFamily
        )
        assertEquals(
            bodyFontForTheme(AppThemeOption.DEEP_SPACE),
            sapphireTypo.bodyLarge.fontFamily
        )
        assertEquals(
            displayFontForTheme(AppThemeOption.KEDAI_KOPI),
            espressoTypo.headlineMedium.fontFamily
        )
    }

    @Test
    fun trackEntityStableId_prefersCanonicalUriAndFallsBackToUriString() {
        val localTrack = TrackEntity(
            uriString = "content://media/external/audio/media/42",
            title = "Local Track",
            artist = "Artist",
            album = "Album"
        )
        assertEquals("content://media/external/audio/media/42", localTrack.stableId)

        val resolvedOnlineTrack = TrackEntity(
            uriString = "https://rr1.googlevideo.com/videoplayback?expire=999",
            canonicalUri = "enbees://youtube/dQw4w9WgXcQ",
            title = "Online Track",
            artist = "Artist",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE"
        )
        assertEquals("enbees://youtube/dQw4w9WgXcQ", resolvedOnlineTrack.stableId)
    }

    @Test
    fun youTubeSelfHealingEngine_diagnosesDemotesRecoversAndCapsRetries() {
        var nowMs = 1_000_000L
        val engine = YouTubeSelfHealingEngine(clockMs = { nowMs })

        assertEquals(FailureDiagnosis.FORBIDDEN_403, engine.diagnoseError(403, "HTTP 403 Forbidden"))
        assertEquals(FailureDiagnosis.CODEC_OR_RANGE_ERROR, engine.diagnoseError(416, "Range error 416"))
        assertEquals(
            FailureDiagnosis.BOT_OR_LOGIN_CHECK,
            engine.diagnoseError(null, "Sign in to confirm you're not a bot")
        )
        assertEquals(FailureDiagnosis.EXPIRED_SIGNATURE, engine.diagnoseError(410, "cipher expired"))
        assertEquals(FailureDiagnosis.NETWORK_TIMEOUT, engine.diagnoseError(null, "Socket timed out"))

        // Failing strategy gets put in cooldown and demoted behind healthy ones
        engine.recordFailure(YouTubeResolutionStrategy.NEWPIPE_EXTRACTOR, FailureDiagnosis.FORBIDDEN_403)
        val rankedAfterFailure = engine.rankedTopLevelPhases()
        assertNotEquals(YouTubeResolutionStrategy.NEWPIPE_EXTRACTOR, rankedAfterFailure.first())
        assertTrue(
            engine.healthSnapshots().first { it.strategy == YouTubeResolutionStrategy.NEWPIPE_EXTRACTOR }.isInCooldown
        )

        // Recording success clears cooldown and restores healthy status
        engine.recordSuccess(YouTubeResolutionStrategy.NEWPIPE_EXTRACTOR, latencyMs = 220L, videoId = "vid1")
        assertFalse(
            engine.healthSnapshots().first { it.strategy == YouTubeResolutionStrategy.NEWPIPE_EXTRACTOR }.isInCooldown
        )

        // Attempt limiter enforces maxAttempts and resets cleanly
        assertTrue(engine.canAttemptAutoHeal("vid2", maxAttempts = 2))
        assertTrue(engine.canAttemptAutoHeal("vid2", maxAttempts = 2))
        assertFalse(engine.canAttemptAutoHeal("vid2", maxAttempts = 2))
        engine.resetHealingAttempts("vid2")
        assertTrue(engine.canAttemptAutoHeal("vid2", maxAttempts = 2))
    }

    @Test
    fun onlineStreamRepository_evaluateStreamResponse_rejectsHtmlJson416AndDetectsHls() {
        val htmlBytes = "<!DOCTYPE html><html><body>Error</body></html>".toByteArray()
        assertNull(OnlineStreamRepository.evaluateStreamResponse(200, "text/html", htmlBytes, htmlBytes.size))
        assertNull(OnlineStreamRepository.evaluateStreamResponse(200, "audio/mpeg", htmlBytes, htmlBytes.size))

        val jsonBytes = """{"error":"not available"}""".toByteArray()
        assertNull(OnlineStreamRepository.evaluateStreamResponse(200, "application/json", jsonBytes, jsonBytes.size))
        assertNull(OnlineStreamRepository.evaluateStreamResponse(200, "audio/mp4", jsonBytes, jsonBytes.size))

        val audioBytes = byteArrayOf(0x00, 0x00, 0x00, 0x20, 0x66, 0x74, 0x79, 0x70)
        assertNull(OnlineStreamRepository.evaluateStreamResponse(416, "audio/mp4", audioBytes, audioBytes.size))
        assertNull(OnlineStreamRepository.evaluateStreamResponse(200, "audio/mp4", audioBytes, 0))

        val plainError = "Not found".toByteArray()
        assertNull(OnlineStreamRepository.evaluateStreamResponse(200, "text/plain", plainError, plainError.size))

        val hlsManifest = "#EXTM3U\n#EXT-X-VERSION:3\n".toByteArray()
        assertEquals(true, OnlineStreamRepository.evaluateStreamResponse(200, "text/plain", hlsManifest, hlsManifest.size))
        assertEquals(
            true,
            OnlineStreamRepository.evaluateStreamResponse(200, "application/vnd.apple.mpegurl", hlsManifest, hlsManifest.size, expectHls = true)
        )

        assertEquals(
            false,
            OnlineStreamRepository.evaluateStreamResponse(206, "audio/mp4", audioBytes, audioBytes.size, expectHls = false)
        )
        assertNull(
            OnlineStreamRepository.evaluateStreamResponse(206, "audio/mp4", audioBytes, audioBytes.size, expectHls = true)
        )
    }

    @Test
    fun audioPlayerManager_isHlsMediaSource_detectsSoundCloudHlsAndM3u8() {
        assertTrue(
            AudioPlayerManager.isHlsMediaSource(
                "https://cf-hls-media.sndcdn.com/playlist/abc.128.mp3?Policy=1",
                null
            )
        )
        assertTrue(
            AudioPlayerManager.isHlsMediaSource(
                "https://cf-hls-opus-media.sndcdn.com/playlist/xyz.64.opus?Policy=1",
                null
            )
        )
        assertTrue(
            AudioPlayerManager.isHlsMediaSource(
                "https://example.com/audio/master.m3u8?token=123",
                null
            )
        )
        assertTrue(
            AudioPlayerManager.isHlsMediaSource(
                "https://cdn.example.com/stream",
                "application/x-mpegURL"
            )
        )
        assertFalse(
            AudioPlayerManager.isHlsMediaSource(
                "https://cf-media.sndcdn.com/track.128.mp3?Policy=1",
                "audio/mpeg"
            )
        )
        assertFalse(
            AudioPlayerManager.isHlsMediaSource(
                "https://cdn.example.com/audio.flac",
                "audio/flac"
            )
        )
    }

    @Test
    fun scoreCrossPlatformMatch_matchesDashArtistTitleAndLabelUploader() {
        val repo = OnlineStreamRepository()
        val ytTrack = TrackEntity(
            uriString = "enbees://youtube/test123",
            title = "Dewa 19 - Kangen (Official Music Video)",
            artist = "Aquarius Musikindo",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 315_000L
        )
        val studioMatch = TrackEntity(
            uriString = "https://aac.saavncdn.com/sample_320.mp4",
            title = "Kangen",
            artist = "Dewa 19",
            album = "Dewa 19",
            folderName = "ONLINE:JIOSAAVN",
            durationMs = 312_000L,
            bitrateKbps = 320
        )
        val unrelatedTrack = TrackEntity(
            uriString = "https://aac.saavncdn.com/other_320.mp4",
            title = "Pupus",
            artist = "Dewa 19",
            album = "Bintang Lima",
            folderName = "ONLINE:JIOSAAVN",
            durationMs = 300_000L,
            bitrateKbps = 320
        )

        val matchScore = repo.scoreCrossPlatformMatch(ytTrack, studioMatch)
        val unrelatedScore = repo.scoreCrossPlatformMatch(ytTrack, unrelatedTrack)
        assertTrue("Expected positive match score for Artist - Title track, got $matchScore", matchScore > 3.0)
        assertTrue("Expected unrelated track to be rejected, got $unrelatedScore", unrelatedScore < 0.0)
    }

    @Test
    fun youTubeSelfHealingEngine_includesEmbedAndTvHtml5ClientsAndDemotesBotBlockedClients() {
        var nowMs = 1_000_000L
        val engine = YouTubeSelfHealingEngine(clockMs = { nowMs })
        val initialClients = engine.rankedInnerTubeClientNames()
        assertTrue(YouTubeResolutionStrategy.INNERTUBE_WEB_EMBEDDED in initialClients)
        assertTrue(YouTubeResolutionStrategy.INNERTUBE_TVHTML5 in initialClients)
        assertTrue(YouTubeResolutionStrategy.INNERTUBE_MWEB in initialClients)

        engine.recordFailure(YouTubeResolutionStrategy.INNERTUBE_ANDROID_VR, FailureDiagnosis.BOT_OR_LOGIN_CHECK)
        engine.recordFailure(YouTubeResolutionStrategy.INNERTUBE_IOS, FailureDiagnosis.BOT_OR_LOGIN_CHECK)
        val afterBotCheck = engine.rankedInnerTubeClientNames()
        assertEquals(YouTubeResolutionStrategy.INNERTUBE_WEB_EMBEDDED, afterBotCheck.first())
    }

    @Test
    fun initialLanguageDefaults_guardAgainstPrematureDialogAndEnableSmartShuffle() {
        val defaults = UserAudioPreferences()
        assertFalse(defaults.isLoaded)
        assertFalse(defaults.hasSelectedInitialLanguage)
        assertTrue(defaults.smartShuffleEnabled)
        assertEquals("en", defaults.appLanguageCode)
    }

    @Test
    fun historyPlayStrings_containNo100AcrossAllLanguages() {
        assertEquals("History Play", SmartPlaylistType.HISTORY_100.title)
        assertFalse(SmartPlaylistType.HISTORY_100.subtitle.contains("100"))
        for (lang in AppLanguage.entries) {
            val strings = com.example.ui.i18n.stringsFor(lang)
            assertEquals("History Play", strings.smartHistory100Title)
            assertFalse("Subtitle for ${lang.code} must not contain 100", strings.smartHistory100Sub.contains("100"))
        }
    }

    @Test
    fun onlineSearchSuggestions_parsersAndMergeHandleYouTubeJioSaavnAndItunes() {
        val ytFirefoxJson = """["ross",["rossa aku baik saja","rossa ayat ayat cinta","rossa pudar"]]"""
        val ytParsed = OnlineStreamRepository.parseYouTubeSuggestResponse(ytFirefoxJson)
        assertEquals(listOf("rossa aku baik saja", "rossa ayat ayat cinta", "rossa pudar"), ytParsed)

        val ytJsonp = """window.google.ac.h(["dewa",[["dewa 19 kangen",0],["dewa 19 pupus",0]]])"""
        val ytJsonpParsed = OnlineStreamRepository.parseYouTubeSuggestResponse(ytJsonp)
        assertEquals(listOf("dewa 19 kangen", "dewa 19 pupus"), ytJsonpParsed)

        val saavnJson = """{"songs":{"data":[{"title":"Kangen &amp; Rindu","more_info":{"primary_artists":"Dewa 19"}}]},"topquery":{"data":[{"title":"Dewa 19 Hits"}]}}"""
        val saavnParsed = OnlineStreamRepository.parseJioSaavnSuggestResponse(saavnJson)
        assertEquals(listOf("Kangen & Rindu - Dewa 19", "Dewa 19 Hits"), saavnParsed)

        val itunesJson = """{"results":[{"trackName":"Kangen","artistName":"Dewa 19"}]}"""
        val itunesParsed = OnlineStreamRepository.parseItunesSuggestResponse(itunesJson)
        assertEquals(listOf("Kangen - Dewa 19"), itunesParsed)

        val merged = OnlineStreamRepository.mergeUniqueSuggestions(
            prefix = "Kangen - Dewa 19",
            ytJsonpParsed,
            itunesParsed,
            saavnParsed,
            listOf("DEWA 19 KANGEN")
        )
        assertFalse(merged.any { it.equals("Kangen - Dewa 19", ignoreCase = true) })
        assertEquals(1, merged.count { it.equals("dewa 19 kangen", ignoreCase = true) })
        assertTrue(merged.contains("Kangen & Rindu - Dewa 19"))
    }

    @Test
    fun filterSameGenreCandidates_excludesFinishedAndRecentlyPlayedTracks() {
        val finished = TrackEntity(
            uriString = "enbees://youtube/ref1",
            title = "Coldplay - Yellow (Official Video)",
            artist = "Coldplay",
            album = "Parachutes",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 260_000L
        )
        val duplicateTitle = TrackEntity(
            uriString = "https://cdn.example.com/yellow_alt.mp3",
            title = "Yellow",
            artist = "Coldplay",
            album = "Acoustic",
            folderName = "ONLINE:AUDIUS",
            durationMs = 240_000L
        )
        val recentlyPlayed = TrackEntity(
            uriString = "enbees://youtube/recent2",
            title = "Fix You",
            artist = "Coldplay",
            album = "X&Y",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 290_000L
        )
        val validCandidate = TrackEntity(
            uriString = "https://cdn.example.com/clocks.flac",
            title = "Clocks",
            artist = "Coldplay",
            album = "Alternative",
            folderName = "ONLINE:AUDIUS",
            durationMs = 307_000L
        )

        val filtered = OnlineStreamRepository.filterSameGenreCandidates(
            candidates = listOf(finished, duplicateTitle, recentlyPlayed, validCandidate),
            finishedTrack = finished,
            recentlyPlayedStableIds = setOf(recentlyPlayed.stableId)
        )
        assertEquals(listOf(validCandidate), filtered)
    }

    @Test
    fun streamRecoveryGuards_trackRecentBackupSwitchAndExcludedVideoStrategies() {
        com.example.player.BackupStreamRegistry.clearAll()
        val uri = "https://cdn.example.com/audio.mp3"
        com.example.player.BackupStreamRegistry.registerBackupStreams(
            primaryUri = uri,
            backupUrls = listOf("https://cdn.example.com/backup.m4a")
        )
        assertTrue(com.example.player.BackupStreamRegistry.hasBackup(uri))
        val popped = com.example.player.BackupStreamRegistry.popNextBackupStream(uri)
        assertEquals("https://cdn.example.com/backup.m4a", popped)
        com.example.player.BackupStreamRegistry.markRecentBackupSwitch(uri)
        assertFalse(com.example.player.BackupStreamRegistry.hasBackup(uri))
        assertTrue(com.example.player.BackupStreamRegistry.wasRecentlySwitchedToBackup(uri))

        val engine = YouTubeSelfHealingEngine()
        engine.recordSuccess(YouTubeResolutionStrategy.NEWPIPE_EXTRACTOR, 300L, "vid123")
        engine.markVideoPlaybackFailure("vid123", 2004, "Response code: 403")
        val failedSet = engine.getFailedStrategies("vid123")
        assertTrue(YouTubeResolutionStrategy.NEWPIPE_EXTRACTOR in failedSet)
        val remainingPhases = engine.rankedTopLevelPhases(excludeStrategies = failedSet)
        assertFalse(YouTubeResolutionStrategy.NEWPIPE_EXTRACTOR in remainingPhases)

        assertTrue(
            OnlineStreamRepository.inferUserAgentForExtractedStream("https://rr1.googlevideo.com/videoplayback?c=TVHTML5")
                .contains("Cobalt")
        )
        assertTrue(
            OnlineStreamRepository.inferUserAgentForExtractedStream("https://rr1.googlevideo.com/videoplayback?c=WEB_EMBEDDED_PLAYER")
                .contains("Firefox")
        )
    }

    @Test
    fun smartShuffleAiService_parseSmartShuffleAiJson_parsesLanguageGenreAndDeduplicates() {
        val rawJson = """
            {
              "detectedGenre": "Indonesian Pop",
              "detectedLanguage": "Indonesian",
              "recommendations": [
                {"title": "Monokrom", "artist": "Tulus", "genre": "Indonesian Pop", "language": "Indonesian"},
                {"title": "Monokrom (Official Video)", "artist": "Tulus", "genre": "Indonesian Pop", "language": "Indonesian"},
                {"title": "Separuh Aku", "artist": "NOAH", "genre": "Indonesian Pop Rock", "language": "Indonesian"},
                {"title": "Sial", "artist": "Mahalini", "genre": "Indonesian Pop", "language": "Indonesian"}
              ]
            }
        """.trimIndent()

        val parsed = com.example.data.online.SmartShuffleAiService.parseSmartShuffleAiJson(rawJson)
        assertTrue(parsed != null)
        assertEquals("Indonesian Pop", parsed!!.detectedGenre)
        assertEquals("Indonesian", parsed.detectedLanguage)
        assertEquals(3, parsed.recommendations.size)
        assertEquals("Monokrom", parsed.recommendations[0].title)
        assertEquals("Tulus", parsed.recommendations[0].artist)
        assertEquals("Indonesian", parsed.recommendations[1].language)
    }

    @Test
    fun detectTrackLanguageHint_and_filterSameGenreAndLanguageCandidates_enforceSameLanguage() {
        val indoSeed = TrackEntity(
            uriString = "enbees://youtube/indo_seed",
            title = "Kangen",
            artist = "Dewa 19",
            album = "Pop Indonesia",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 280_000L
        )
        val indoCandidate = TrackEntity(
            uriString = "enbees://youtube/indo_next",
            title = "Menghapus Jejakmu (Official Video)",
            artist = "Peterpan",
            album = "Pop Indonesia",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 220_000L
        )
        val engCandidate = TrackEntity(
            uriString = "enbees://youtube/eng_next",
            title = "You Belong With Me (Forever Love)",
            artist = "Taylor Swift",
            album = "Fearless",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 230_000L
        )
        val duplicateHistoryCandidate = TrackEntity(
            uriString = "enbees://soundcloud/kangen_alt",
            title = "Kangen (Live Acoustic)",
            artist = "Dewa 19",
            album = "Live",
            folderName = "ONLINE:SOUNDCLOUD",
            durationMs = 260_000L
        )
        val jpTrack = TrackEntity(
            uriString = "enbees://youtube/jp1",
            title = "きらり",
            artist = "藤井風",
            album = "J-Pop",
            folderName = "ONLINE:YOUTUBE"
        )
        val krTrack = TrackEntity(
            uriString = "enbees://youtube/kr1",
            title = "밤편지",
            artist = "아이유",
            album = "K-Pop",
            folderName = "ONLINE:YOUTUBE"
        )

        assertEquals(
            OnlineStreamRepository.TrackLanguage.INDONESIAN,
            OnlineStreamRepository.detectTrackLanguageHint(indoSeed)
        )
        assertEquals(
            OnlineStreamRepository.TrackLanguage.INDONESIAN,
            OnlineStreamRepository.detectTrackLanguageHint(indoCandidate)
        )
        assertEquals(
            OnlineStreamRepository.TrackLanguage.ENGLISH,
            OnlineStreamRepository.detectTrackLanguageHint(engCandidate)
        )
        assertEquals(
            OnlineStreamRepository.TrackLanguage.JAPANESE,
            OnlineStreamRepository.detectTrackLanguageHint(jpTrack)
        )
        assertEquals(
            OnlineStreamRepository.TrackLanguage.KOREAN,
            OnlineStreamRepository.detectTrackLanguageHint(krTrack)
        )

        val filtered = OnlineStreamRepository.filterSameGenreAndLanguageCandidates(
            candidates = listOf(engCandidate, duplicateHistoryCandidate, indoCandidate),
            finishedTrack = indoSeed,
            recentlyPlayedStableIds = emptySet(),
            recentlyPlayedCoreTitles = setOf("kangen"),
            expectedLanguage = OnlineStreamRepository.TrackLanguage.INDONESIAN
        )
        assertEquals(listOf(indoCandidate), filtered)
    }

    @Test
    fun onlineTrackDownloader_sanitizesFilenamesDetectsFormatsAndParsesHls() {
        val cleaned = com.example.data.online.OnlineTrackDownloader.sanitizeFileName(
            artist = "Tulus / Official",
            title = "Hati-Hati di Jalan (Official Video) [HD]",
            extension = "mp3"
        )
        assertEquals("Tulus Official - Hati-Hati di Jalan.mp3", cleaned)

        val noDupArtist = com.example.data.online.OnlineTrackDownloader.sanitizeFileName(
            artist = "Dewa 19",
            title = "Dewa 19 - Kangen",
            extension = "flac"
        )
        assertEquals("Dewa 19 - Kangen.flac", noDupArtist)

        val flacMeta = com.example.data.online.OnlineTrackDownloader.resolveAudioFormatMeta(
            streamUrl = "https://cdn.example.com/track/song_master.flac?token=abc",
            contentType = "application/octet-stream",
            track = TrackEntity(uriString = "u", title = "Song", artist = "A", album = "B")
        )
        assertEquals("flac", flacMeta.extension)
        assertEquals("audio/flac", flacMeta.mimeType)
        assertEquals("FLAC", flacMeta.formatLabel)

        val mp3Meta = com.example.data.online.OnlineTrackDownloader.resolveAudioFormatMeta(
            streamUrl = "https://cdn.example.com/stream?id=42",
            contentType = "audio/mpeg",
            track = TrackEntity(uriString = "u", title = "Song", artist = "A", album = "B")
        )
        assertEquals("mp3", mp3Meta.extension)
        assertEquals("MP3", mp3Meta.formatLabel)

        val m3u8 = """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-MAP:URI="init/audio_init.mp4"
            #EXTINF:4.0,
            seg_001.m4s
            #EXTINF:4.0,
            https://cdn.example.com/hls/seg_002.m4s
        """.trimIndent()
        val parsed = com.example.data.online.OnlineTrackDownloader.parseM3u8Playlist(
            playlistUrl = "https://cdn.example.com/hls/media.m3u8",
            content = m3u8
        )
        assertEquals("https://cdn.example.com/hls/init/audio_init.mp4", parsed.initSegmentUrl)
        assertEquals(
            listOf(
                "https://cdn.example.com/hls/seg_001.m4s",
                "https://cdn.example.com/hls/seg_002.m4s"
            ),
            parsed.segmentUrls
        )
    }

    @Test
    fun smartShuffle_isAcceptableAiSearchMatch_filtersUnrelatedAndRemixes() {
        val anchor = TrackEntity(
            uriString = "enbees://youtube/anchor1",
            title = "Monokrom",
            artist = "Tulus",
            album = "Monokrom",
            folderName = "ONLINE:YOUTUBE"
        )
        val validYoutubeHit = TrackEntity(
            uriString = "enbees://youtube/hit1",
            title = "Fiersa Besari - Celengan Rindu (Official Lyric Video)",
            artist = "Fiersa Besari",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE"
        )
        val wrongSongSameArtistOrVibe = TrackEntity(
            uriString = "enbees://youtube/wrong1",
            title = "Tutorial Gitar Pemula Kunci Dasar",
            artist = "Channel Lain",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE"
        )
        val slowedRemix = TrackEntity(
            uriString = "enbees://youtube/slowed1",
            title = "Celengan Rindu (Slowed + Reverb Nightcore)",
            artist = "Fiersa Besari",
            album = "Remix",
            folderName = "ONLINE:YOUTUBE"
        )

        assertTrue(
            OnlineStreamRepository.isAcceptableAiSearchMatch(
                recTitle = "Celengan Rindu",
                recArtist = "Fiersa Besari",
                candidate = validYoutubeHit,
                anchorTrack = anchor
            )
        )
        assertFalse(
            OnlineStreamRepository.isAcceptableAiSearchMatch(
                recTitle = "Celengan Rindu",
                recArtist = "Fiersa Besari",
                candidate = wrongSongSameArtistOrVibe,
                anchorTrack = anchor
            )
        )
        assertFalse(
            OnlineStreamRepository.isAcceptableAiSearchMatch(
                recTitle = "Celengan Rindu",
                recArtist = "Fiersa Besari",
                candidate = slowedRemix,
                anchorTrack = anchor
            )
        )
    }

    @Test
    fun isSameCoreSong_detectsDownloadedLocalAndOnlineDuplicatesAcrossPlatforms() {
        val onlineYt = TrackEntity(
            uriString = "enbees://youtube/kangen123",
            title = "Dewa 19 - Kangen (Official Music Video)",
            artist = "Aquarius Musikindo",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 312_000L
        )
        val downloadedLocal = TrackEntity(
            uriString = "file:///storage/emulated/0/Music/Enbees%20Music/Dewa%2019%20-%20Kangen.mp3",
            title = "Kangen",
            artist = "Dewa 19",
            album = "Enbees Music",
            folderName = "Enbees Music",
            durationMs = 315_000L
        )
        val differentSongSameArtist = TrackEntity(
            uriString = "enbees://youtube/pupus456",
            title = "Dewa 19 - Pupus (Official Audio)",
            artist = "Dewa 19",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 305_000L
        )

        assertTrue(OnlineStreamRepository.isSameCoreSong(onlineYt, downloadedLocal))
        assertFalse(OnlineStreamRepository.isSameCoreSong(onlineYt, differentSongSameArtist))
        assertFalse(OnlineStreamRepository.isSameCoreSong(downloadedLocal, differentSongSameArtist))
    }

    @Test
    fun filterOnlineSearchResults_filtersByCategoryAndPlatformAccurately() {
        val ytTrack = TrackEntity(
            uriString = "enbees://youtube/a1",
            title = "Song A",
            artist = "Artist A",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            bitrateKbps = 160
        )
        val archiveFlac = TrackEntity(
            uriString = "https://archive.org/download/a/song.flac",
            title = "Song B Hi-Res",
            artist = "Artist B",
            album = "Archive",
            folderName = "ONLINE:ARCHIVE",
            isLossless = true,
            isHiRes = true,
            bitrateKbps = 2400
        )
        val scPlaylist = OnlinePlaylistSuggestion(
            id = "pl1",
            title = "Chill Mix",
            creator = "DJ",
            artworkUrl = "",
            trackCount = 12,
            platform = OnlinePlatform.SOUNDCLOUD
        )

        val tracks = listOf(ytTrack, archiveFlac)
        val playlists = listOf(scPlaylist)

        val (hiResOnly, hiResPl) = OnlineStreamRepository.filterOnlineSearchResults(
            tracks = tracks,
            playlists = playlists,
            filter = OnlineSearchFilter.HIRES_LOSSLESS,
            selectedPlatform = null,
            downloadedIds = setOf(ytTrack.stableId)
        )
        assertEquals(listOf(archiveFlac), hiResOnly)
        assertTrue(hiResPl.isEmpty())

        val (savedOnly, _) = OnlineStreamRepository.filterOnlineSearchResults(
            tracks = tracks,
            playlists = playlists,
            filter = OnlineSearchFilter.DOWNLOADED,
            selectedPlatform = null,
            downloadedIds = setOf(ytTrack.stableId)
        )
        assertEquals(listOf(ytTrack), savedOnly)

        val (plTracks, plOnly) = OnlineStreamRepository.filterOnlineSearchResults(
            tracks = tracks,
            playlists = playlists,
            filter = OnlineSearchFilter.PLAYLISTS_ONLY,
            selectedPlatform = OnlinePlatform.SOUNDCLOUD,
            downloadedIds = emptySet()
        )
        assertTrue(plTracks.isEmpty())
        assertEquals(listOf(scPlaylist), plOnly)
    }

    @Test
    fun lrcParser_formatsAndLocalCalibrationTransformsSyncedLyricsSafely() {
        val raw = "[00:01.00] First line\n[00:10.50] Second line"
        val parsed = LrcParser.parseSyncedLrc(raw)
        val transformed = LocalLyricsSyncEngine.transformLines(
            parsed,
            LocalLyricsCalibration(trackUri = "track", shiftMs = -2_000L)
        )
        assertEquals(0L, transformed[0].timeMs)
        assertEquals(8_500L, transformed[1].timeMs)

        // Manual offset layers on top of the automatic fit: a listener
        // who likes the line earlier keeps both adjustments.
        val manual = LocalLyricsSyncEngine.transformLines(
            parsed,
            LocalLyricsCalibration(
                trackUri = "track",
                shiftMs = 1_000L,
                manualOffsetMs = -500L
            )
        )
        assertEquals(1_500L, manual[0].timeMs)
        assertEquals(11_000L, manual[1].timeMs)

        val formatted = LrcParser.formatLrc(transformed)
        assertTrue(formatted.contains("[00:00.00] First line"))
        assertTrue(formatted.contains("[00:08.50] Second line"))
    }

    @Test
    fun localLyricsSyncEngine_locksFirstVocalOnlyAndScalesOnlyOnFarDuration() {
        fun framesFor(
            lines: List<LrcLine>,
            shiftMs: Long,
            scale: Double,
            endMs: Long
        ): List<PcmVocalFrame> {
            val anchor = lines.first().timeMs
            fun map(timeMs: Long): Long =
                (anchor + (timeMs - anchor) * scale + shiftMs).toLong()
            val windows = lines.map { map(it.timeMs) to map(it.endTimeMs ?: (it.timeMs + 4_000L)) }
            return (0L..endMs step 100L).map { position ->
                val inVocal = windows.any { position in it.first until it.second }
                val onset = windows.any { kotlin.math.abs(position - it.first) <= 100L }
                PcmVocalFrame(
                    trackUri = "track",
                    positionMs = position,
                    vocalScore = if (inVocal) 0.92f else 0.06f,
                    onsetScore = if (onset) 1f else 0f,
                    energy = if (inVocal) 0.2f else 0.02f
                )
            }
        }

        val shiftLines = (0 until 14).map { i ->
            val start = 10_000L + i * 8_000L
            LrcLine(timeMs = start, text = "Line $i", endTimeMs = start + 4_500L)
        }
        // One constant shift from the first vocal; every later line
        // keeps the LRC's own timing plus that same difference.
        val shifted = LocalLyricsSyncEngine.estimate(
            trackUri = "track",
            lines = shiftLines,
            frames = framesFor(shiftLines, shiftMs = 6_000L, scale = 1.0, endMs = 130_000L),
            trackDurationMs = 140_000L
        )
        assertTrue(shifted != null)
        assertTrue(shifted!!.shiftMs in 5_500L..6_500L)
        assertEquals(1.0, shifted.scale, 0.01)
        assertTrue(shifted.confidence < 0.72f)

        // Similar repeated verses are never re-matched: even when
        // only the first line is ever heard sung and the rest of the
        // song is instrumental, the lock still comes from that first
        // vocal alone. A whole-song correlation rejected this, and
        // with periodic similar verses it could alias onto the wrong
        // verse instead.
        val firstOnlyFrames = framesFor(
            shiftLines.take(1), shiftMs = 6_000L, scale = 1.0, endMs = 130_000L
        )
        val firstOnly = LocalLyricsSyncEngine.estimate(
            trackUri = "track",
            lines = shiftLines,
            frames = firstOnlyFrames,
            trackDurationMs = 140_000L
        )
        assertTrue(firstOnly != null)
        assertTrue(firstOnly!!.shiftMs in 5_500L..6_500L)
        assertEquals(1.0, firstOnly.scale, 0.01)

        // A stretched vocal pattern alone never creates a scale:
        // when the track duration is not far from the lyric body,
        // later verses are not matched to infer one.
        val scaleLines = (0 until 16).map { i ->
            val start = 10_000L + i * 10_000L
            LrcLine(timeMs = start, text = "Scale $i", endTimeMs = start + 5_000L)
        }
        val stretchedButSameDuration = LocalLyricsSyncEngine.estimate(
            trackUri = "track",
            lines = scaleLines,
            frames = framesFor(scaleLines, shiftMs = 2_000L, scale = 1.30, endMs = 230_000L),
            trackDurationMs = 180_000L
        )
        assertTrue(stretchedButSameDuration != null)
        assertTrue(stretchedButSameDuration!!.shiftMs in 1_500L..2_500L)
        assertEquals(1.0, stretchedButSameDuration.scale, 0.01)

        // Proportional scale only when the version duration is far
        // from the lyric body (single lyrics on a longer video):
        // last line ends 165s, track 226.5s, scale from durations.
        val scaled = LocalLyricsSyncEngine.estimate(
            trackUri = "track",
            lines = scaleLines,
            frames = framesFor(scaleLines, shiftMs = 2_000L, scale = 1.30, endMs = 230_000L),
            trackDurationMs = 226_500L
        )
        assertTrue(scaled != null)
        assertTrue(scaled!!.shiftMs in 1_500L..2_500L)
        assertEquals(1.30, scaled.scale, 0.03)

        val identity = LocalLyricsSyncEngine.estimate(
            trackUri = "track",
            lines = shiftLines,
            frames = framesFor(shiftLines, shiftMs = 0L, scale = 1.0, endMs = 130_000L),
            trackDurationMs = 140_000L
        )
        assertTrue(identity != null)
        assertEquals(0L, identity!!.shiftMs)
        assertEquals(1.0, identity.scale, 0.01)

        // The lock is available early, as soon as the first line has
        // been heard being sung.
        val early = LocalLyricsSyncEngine.estimate(
            trackUri = "track",
            lines = shiftLines,
            frames = framesFor(shiftLines, shiftMs = 6_000L, scale = 1.0, endMs = 24_000L),
            trackDurationMs = 140_000L
        )
        assertTrue(early != null)
        assertTrue(early!!.shiftMs in 5_500L..6_500L)
        assertTrue(early.confidence < 0.72f)

        // Guards stay: constant ambiguous audio never locks, and
        // starting mid-song never locks onto a later similar verse.
        assertNull(
            LocalLyricsSyncEngine.estimate(
                trackUri = "track",
                lines = shiftLines,
                frames = (0L..24_000L step 100L).map { position ->
                    PcmVocalFrame("track", position, vocalScore = 0.55f, onsetScore = 0f, energy = 0.2f)
                },
                trackDurationMs = 140_000L
            )
        )
        assertNull(
            LocalLyricsSyncEngine.estimate(
                trackUri = "track",
                lines = shiftLines,
                frames = framesFor(shiftLines, shiftMs = 6_000L, scale = 1.0, endMs = 36_000L)
                    .filter { it.positionMs >= 12_000L },
                trackDurationMs = 140_000L
            )
        )
        val ambiguousFrames = (0L..130_000L step 100L).map { position ->
            PcmVocalFrame("track", position, vocalScore = 0.55f, onsetScore = 0f, energy = 0.2f)
        }
        assertNull(
            LocalLyricsSyncEngine.estimate(
                trackUri = "track",
                lines = shiftLines,
                frames = ambiguousFrames,
                trackDurationMs = 140_000L
            )
        )
    }

    @Test
    fun powerDataOptimizerAiService_parsesRecommendationJson() {
        val json = """
            {
              "recommendedPowerDataSaver": true,
              "recommendedAutoLyrics": false,
              "recommendedAutoUpdateCheck": false,
              "summary": "Mode hemat diaktifkan untuk mengurangi pemakaian data seluler.",
              "tips": ["Matikan lirik otomatis di jaringan seluler", "Gunakan pustaka lokal saat offline"]
            }
        """.trimIndent()
        val result = com.example.data.online.PowerDataOptimizerAiService.parseRecommendationJson(json)
        assertTrue(result != null)
        assertTrue(result!!.recommendedPowerDataSaver)
        assertFalse(result.recommendedAutoLyrics)
        assertFalse(result.recommendedAutoUpdateCheck)
        assertEquals(2, result.tips.size)
    }

    @Test
    fun carAudioBoost_constantIsWithinSafePreampRange() {
        val boostMb = com.example.player.EqualizerManager.CAR_AUDIO_BOOST_MB
        assertTrue("CAR_AUDIO_BOOST_MB ($boostMb) must be in 400..600 mB", boostMb in 400..600)
    }

    @Test
    fun antiBollywoodAndGenreEraLock_blocksHindiUnlessSeedIsIndian() {
        val indoSlowRockSeed = TrackEntity(
            uriString = "enbees://youtube/nike1",
            title = "Nike Ardilla - Bintang Kehidupan (Official Music Video)",
            artist = "Nike Ardilla",
            album = "Bintang Kehidupan",
            folderName = "ONLINE:YOUTUBE"
        )
        val bollywoodCandidate = TrackEntity(
            uriString = "enbees://jiosaavn/bolly1",
            title = "Kesariya Tera Ishq Hai Piya - Brahmastra",
            artist = "Arijit Singh & Pritam",
            album = "T-Series Bollywood Hits",
            folderName = "ONLINE:JIOSAAVN"
        )
        val indoSameEraCandidate = TrackEntity(
            uriString = "enbees://youtube/poppy1",
            title = "Poppy Mercury - Surat Undangan (Official Audio)",
            artist = "Poppy Mercury",
            album = "Slow Rock 90an",
            folderName = "ONLINE:YOUTUBE"
        )

        assertTrue(OnlineStreamRepository.isIndianOrBollywoodTrack(bollywoodCandidate))
        assertFalse(OnlineStreamRepository.isIndianOrBollywoodTrack(indoSlowRockSeed))

        val profile = OnlineStreamRepository.detectGenreAndEraProfile(indoSlowRockSeed)
        assertTrue(profile.genreLabel.contains("Slow Rock", ignoreCase = true))

        val filteredForIndo = OnlineStreamRepository.filterSameGenreAndLanguageCandidates(
            candidates = listOf(bollywoodCandidate, indoSameEraCandidate),
            finishedTrack = indoSlowRockSeed,
            recentlyPlayedStableIds = emptySet(),
            recentlyPlayedTracks = emptyList()
        )
        assertEquals(listOf(indoSameEraCandidate), filteredForIndo)

        val hindiSeed = bollywoodCandidate.copy(uriString = "enbees://youtube/hindiSeed")
        val anotherBollywoodTrack = TrackEntity(
            uriString = "enbees://jiosaavn/bolly2",
            title = "Tum Hi Ho - Aashiqui 2",
            artist = "Arijit Singh & Mithoon",
            album = "Bollywood Classics",
            folderName = "ONLINE:JIOSAAVN"
        )
        val filteredForHindi = OnlineStreamRepository.filterSameGenreAndLanguageCandidates(
            candidates = listOf(anotherBollywoodTrack, indoSameEraCandidate),
            finishedTrack = hindiSeed,
            recentlyPlayedStableIds = emptySet(),
            recentlyPlayedTracks = emptyList()
        )
        // Indian songs are only reachable through explicit search.
        assertFalse(filteredForHindi.contains(anotherBollywoodTrack))
    }

    @Test
    fun crossPlatformAntiDuplicateAndLast20Exclusion_filtersNormalizedDuplicatesAndRecent20() {
        val seed = TrackEntity(
            uriString = "enbees://youtube/seed_dewa",
            title = "Dewa 19 - Risalah Hati (Official Video)",
            artist = "Dewa 19",
            album = "Bintang Lima",
            folderName = "ONLINE:YOUTUBE"
        )
        val sameSongSoundCloud = TrackEntity(
            uriString = "enbees://soundcloud/risalah_sc",
            title = "Risalah Hati [Lyrics] HD Audio",
            artist = "Dewa 19 - Topic",
            album = "SoundCloud",
            folderName = "ONLINE:SOUNDCLOUD"
        )
        val recentHistory = (1..20).map { i ->
            TrackEntity(
                uriString = "enbees://youtube/recent_$i",
                title = "Lagu Lama $i",
                artist = "Artis $i",
                album = "Album $i",
                folderName = "ONLINE:YOUTUBE"
            )
        }
        val candidateFromRecent20 = recentHistory[19].copy(uriString = "enbees://audius/recent_dup_20")
        val freshTrack = TrackEntity(
            uriString = "enbees://youtube/sheila_sephia",
            title = "Sheila On 7 - Sephia",
            artist = "Sheila On 7",
            album = "Kisah Klasik",
            folderName = "ONLINE:YOUTUBE"
        )

        val filtered = OnlineStreamRepository.filterSameGenreAndLanguageCandidates(
            candidates = listOf(sameSongSoundCloud, candidateFromRecent20, freshTrack),
            finishedTrack = seed,
            recentlyPlayedStableIds = recentHistory.map { it.stableId }.toSet(),
            recentlyPlayedTracks = recentHistory
        )
        assertEquals(listOf(freshTrack), filtered)
    }

    @Test
    fun onlineTrackDownloader_computesByteRangeChunksAndContentRange() {
        val total = com.example.data.online.OnlineTrackDownloader.parseTotalBytesFromContentRange("bytes 0-0/1200000")
        assertEquals(1_200_000L, total)
        assertNull(com.example.data.online.OnlineTrackDownloader.parseTotalBytesFromContentRange("invalid"))

        val chunks = com.example.data.online.OnlineTrackDownloader.computeByteRangeChunks(
            totalBytes = 1_200_000L,
            chunkSizeBytes = 524_288L
        )
        assertEquals(3, chunks.size)
        assertEquals(0L..524_287L, chunks[0])
        assertEquals(524_288L..1_048_575L, chunks[1])
        assertEquals(1_048_576L..1_199_999L, chunks[2])
    }

    @Test
    fun playerGuards_preventEarlyAutoAdvanceAndIgnorePhantomHeadsetKeys() {
        // Auto-advance guard on STATE_ENDED
        assertFalse(
            AudioPlayerManager.shouldTriggerAutoAdvanceOnEnded(
                durationMs = 200_000L,
                currentPositionMs = 45_000L,
                repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF,
                hasNextMediaItem = false
            )
        )
        assertTrue(
            AudioPlayerManager.shouldTriggerAutoAdvanceOnEnded(
                durationMs = 200_000L,
                currentPositionMs = 198_500L,
                repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF,
                hasNextMediaItem = false
            )
        )

        // Lock-screen / intentional Next keys are never blocked by the connect window; only repeats are ignored
        assertFalse(
            com.example.player.PlaybackService.shouldIgnorePhantomMediaKey(
                keyCode = android.view.KeyEvent.KEYCODE_MEDIA_NEXT,
                repeatCount = 0,
                nowElapsedMs = 5_000L,
                lastDeviceConnectedAtMs = 4_200L,
                lastHeadsetHookAtMs = 0L
            )
        )
        assertTrue(
            com.example.player.PlaybackService.shouldIgnorePhantomMediaKey(
                keyCode = android.view.KeyEvent.KEYCODE_MEDIA_NEXT,
                repeatCount = 1,
                nowElapsedMs = 5_000L,
                lastDeviceConnectedAtMs = 4_200L,
                lastHeadsetHookAtMs = 0L
            )
        )
        assertFalse(
            com.example.player.PlaybackService.shouldIgnorePhantomMediaKey(
                keyCode = android.view.KeyEvent.KEYCODE_MEDIA_NEXT,
                repeatCount = 0,
                nowElapsedMs = 8_000L,
                lastDeviceConnectedAtMs = 4_200L,
                lastHeadsetHookAtMs = 0L
            )
        )
        assertTrue(
            com.example.player.PlaybackService.shouldIgnorePhantomMediaKey(
                keyCode = android.view.KeyEvent.KEYCODE_HEADSETHOOK,
                repeatCount = 0,
                nowElapsedMs = 10_200L,
                lastDeviceConnectedAtMs = 1_000L,
                lastHeadsetHookAtMs = 10_000L
            )
        )
    }

    @Test
    fun searchOrdering_prioritizesOriginalVersionsOverHighBitrateRemixesUnlessExplicitlySearched() {
        val losslessRemix = TrackEntity(
            uriString = "https://audius.co/stream/kangen_koplo.flac",
            title = "Kangen (DJ Koplo Jedag Jedug Remix)",
            artist = "DJ Velocity",
            album = "Bootleg",
            folderName = "ONLINE:AUDIUS",
            formatLabel = "FLAC",
            bitrateKbps = 1200,
            isLossless = true
        )
        val slowedReverb = TrackEntity(
            uriString = "enbees://soundcloud/kangen_slowed",
            title = "Kangen (Slowed + Reverb Nightcore 8D)",
            artist = "Slowed Hub",
            album = "SoundCloud",
            folderName = "ONLINE:SOUNDCLOUD",
            formatLabel = "MP3",
            bitrateKbps = 320
        )
        val karaokeCover = TrackEntity(
            uriString = "enbees://youtube/kangen_karaoke",
            title = "Kangen (Karaoke Instrumental Cover)",
            artist = "Karaoke Studio",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            formatLabel = "OPUS",
            bitrateKbps = 192
        )
        val officialYtLowBitrate = TrackEntity(
            uriString = "enbees://youtube/kangen_official",
            title = "Dewa 19 - Kangen (Official Music Video)",
            artist = "Aquarius Musikindo",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            formatLabel = "OPUS",
            bitrateKbps = 160
        )
        val officialJioSaavn320 = TrackEntity(
            uriString = "https://aac.saavncdn.com/kangen_320.mp4",
            title = "Kangen",
            artist = "Dewa 19",
            album = "Dewa 19",
            folderName = "ONLINE:JIOSAAVN",
            formatLabel = "AAC",
            bitrateKbps = 320
        )

        val sortedOriginalSearch = OnlineStreamRepository.sortBySearchRelevanceThenQuality(
            tracks = listOf(losslessRemix, slowedReverb, karaokeCover, officialYtLowBitrate, officialJioSaavn320),
            query = "Dewa 19 Kangen"
        )

        // Originals must outrank high-bitrate remixes/covers, ordered by bitrate among originals
        assertEquals(officialJioSaavn320, sortedOriginalSearch[0])
        assertEquals(officialYtLowBitrate, sortedOriginalSearch[1])
        assertTrue(sortedOriginalSearch.indexOf(officialYtLowBitrate) < sortedOriginalSearch.indexOf(losslessRemix))
        assertTrue(sortedOriginalSearch.indexOf(officialYtLowBitrate) < sortedOriginalSearch.indexOf(slowedReverb))
        assertTrue(sortedOriginalSearch.indexOf(officialYtLowBitrate) < sortedOriginalSearch.indexOf(karaokeCover))

        // When user explicitly searches "remix", remixes matching that tag must NOT be penalized
        val clubRemix = TrackEntity(
            uriString = "https://soundcloud.com/kangen_club_remix",
            title = "Kangen (Club Remix)",
            artist = "Club Mixers",
            album = "SoundCloud",
            folderName = "ONLINE:SOUNDCLOUD",
            formatLabel = "MP3",
            bitrateKbps = 320
        )
        assertTrue(OnlineStreamRepository.isNonOriginalVariant(losslessRemix, "Dewa 19 Kangen"))
        assertTrue(OnlineStreamRepository.isNonOriginalVariant(clubRemix, "Dewa 19 Kangen"))
        assertFalse(OnlineStreamRepository.isNonOriginalVariant(clubRemix, "Kangen remix"))
        assertTrue(
            OnlineStreamRepository.computeOriginalityScore(officialYtLowBitrate, "Dewa 19 Kangen") >
                OnlineStreamRepository.computeOriginalityScore(losslessRemix, "Dewa 19 Kangen")
        )
    }

    @Test
    fun metadataParser_extractsTrueArtistAndStripsNoiseTagsAndGenericUploaders() {
        val ytReupload = com.example.repository.MetadataParser.parse(
            rawTitle = "Dewa 19 - Kangen (Official Video) [Lirik] HD 4K Video Klip",
            rawArtist = "Lirik Lagu Hits Indo Channel"
        )
        assertEquals("Dewa 19", ytReupload.trueArtist)
        assertEquals("Kangen", ytReupload.trueTitle)

        val topicChannel = com.example.repository.MetadataParser.parse(
            rawTitle = "Hati-Hati di Jalan (Official Audio)",
            rawArtist = "Tulus - Topic"
        )
        assertEquals("Tulus", topicChannel.trueArtist)
        assertEquals("Hati-Hati di Jalan", topicChannel.trueTitle)

        val genericNoSeparator = com.example.repository.MetadataParser.parse(
            rawTitle = "Pupus Full Album HQ [Lyrics]",
            rawArtist = "Musik Indo Archive Collection"
        )
        assertEquals("", genericNoSeparator.trueArtist)
        assertEquals("Pupus", genericNoSeparator.trueTitle)
        assertTrue(com.example.repository.MetadataParser.isGenericUploader("Musik Indo Archive Collection"))
        assertTrue(com.example.repository.MetadataParser.isTopicChannel("Tulus - Topic"))
    }

    @Test
    fun crossPlatformDedup_detectsSameTrueIdentityAcrossYoutubeAudiusArchive() {
        val yt = TrackEntity(
            uriString = "enbees://youtube/yt_kangen_1",
            title = "Dewa 19 - Kangen (Official Video) [Lirik]",
            artist = "Lirik Lagu Channel",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            bitrateKbps = 128,
            durationMs = 265_000L
        )
        val audius = TrackEntity(
            uriString = "https://audius.co/tracks/kangen_dewa19",
            title = "Kangen (4K Audio)",
            artist = "Dewa 19 - Topic",
            album = "Audius",
            folderName = "ONLINE:AUDIUS",
            bitrateKbps = 320,
            durationMs = 266_000L
        )
        val archive = TrackEntity(
            uriString = "https://archive.org/download/dewa19/kangen.flac",
            title = "Dewa 19 – Kangen [Full Album]",
            artist = "Archive Collection Studio",
            album = "Internet Archive",
            folderName = "ONLINE:ARCHIVE",
            isLossless = true,
            bitrateKbps = 980,
            durationMs = 264_000L
        )
        val distinctSong = TrackEntity(
            uriString = "enbees://youtube/yt_pupus_2",
            title = "Dewa 19 - Pupus (Official Audio)",
            artist = "Aquarius Musikindo",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            bitrateKbps = 128,
            durationMs = 280_000L
        )

        val keyYt = OnlineStreamRepository.trueIdentityKey(yt)
        val keyAudius = OnlineStreamRepository.trueIdentityKey(audius)
        val keyArchive = OnlineStreamRepository.trueIdentityKey(archive)
        assertEquals("dewa 19_kangen", keyYt)
        assertEquals(keyYt, keyAudius)
        assertEquals(keyYt, keyArchive)
        assertTrue(OnlineStreamRepository.isSameCoreSong(yt, audius))
        assertTrue(OnlineStreamRepository.isSameCoreSong(yt, archive))
        assertFalse(OnlineStreamRepository.isSameCoreSong(yt, distinctSong))

        val deduped = OnlineStreamRepository.deduplicateCrossPlatformForQueue(listOf(yt, audius, archive, distinctSong))
        assertEquals(2, deduped.size)
        assertEquals(yt.uriString, deduped[0].uriString)
        assertEquals(distinctSong.uriString, deduped[1].uriString)
    }

    @Test
    fun smartShuffleQueueBuilder_interleaves3to1AndStripsUnsavedOnDisable() {
        val originals = (1..6).map { i ->
            TrackEntity(
                uriString = "content://media/external/audio/$i",
                title = "Original Song $i",
                artist = "Artist $i",
                album = "Album $i",
                folderName = "Local"
            )
        }
        val recs = (1..3).map { i ->
            TrackEntity(
                uriString = "enbees://youtube/rec_$i",
                title = "Recommended Song $i",
                artist = "Rec Artist $i",
                album = "YouTube",
                folderName = "ONLINE:YOUTUBE"
            )
        }

        val result = com.example.repository.SmartShuffleQueueBuilder.interleaveRecommendations3to1(
            originalQueue = originals,
            currentTrackStableId = originals.first().stableId,
            recommendations = recs,
            originalsPerRecommendation = 3
        )

        // 6 originals + 2 interleaved recommendations (after track 3 and
        // after track 6) + the remaining recommendation as radio tail, so
        // Next keeps walking through same-genre songs = 9 items
        assertEquals(9, result.queue.size)
        assertEquals(3, result.smartRecommendedIds.size)
        assertEquals("enbees://youtube/rec_1", result.queue[3].stableId)
        assertEquals("enbees://youtube/rec_2", result.queue[7].stableId)
        assertEquals("enbees://youtube/rec_3", result.queue[8].stableId)

        // User saves rec_1 via '+', leaving only rec_2 in smartRecommendedIds
        val remainingSmartIds = result.smartRecommendedIds - "enbees://youtube/rec_1"
        val stripped = com.example.repository.SmartShuffleQueueBuilder.stripUnsavedRecommendations(
            currentQueue = result.queue,
            smartRecommendedIds = remainingSmartIds,
            originalBaseline = originals
        )
        assertEquals(7, stripped.size)
        assertTrue(stripped.any { it.stableId == "enbees://youtube/rec_1" })
        assertFalse(stripped.any { it.stableId == "enbees://youtube/rec_2" })
    }

    @Test
    fun audioPlayerManager_sliceQueueWindow_boundsLargeOfflineLibraryAroundTarget() {
        val largeLibrary = (0 until 500).map { i ->
            TrackEntity(
                uriString = "content://media/external/audio/$i",
                title = "Offline Track $i",
                artist = "Local Artist",
                album = "Local Album",
                folderName = "Music"
            )
        }

        // Start of large library
        val (headWindow, headLocalIdx) = AudioPlayerManager.sliceQueueWindow(largeLibrary, targetIndex = 5)
        assertEquals(AudioPlayerManager.MAX_CONTROLLER_QUEUE_ITEMS, headWindow.size)
        assertEquals(5, headLocalIdx)
        assertEquals(largeLibrary[5].stableId, headWindow[headLocalIdx].stableId)

        // Middle of large library keeps prior context + upcoming tracks within window
        val (midWindow, midLocalIdx) = AudioPlayerManager.sliceQueueWindow(largeLibrary, targetIndex = 250)
        assertEquals(AudioPlayerManager.MAX_CONTROLLER_QUEUE_ITEMS, midWindow.size)
        assertEquals(24, midLocalIdx)
        assertEquals(largeLibrary[250].stableId, midWindow[midLocalIdx].stableId)

        // Near end of large library shifts window left so full capacity is used
        val (tailWindow, tailLocalIdx) = AudioPlayerManager.sliceQueueWindow(largeLibrary, targetIndex = 490)
        assertEquals(AudioPlayerManager.MAX_CONTROLLER_QUEUE_ITEMS, tailWindow.size)
        assertEquals(largeLibrary[490].stableId, tailWindow[tailLocalIdx].stableId)
        assertEquals(largeLibrary.last().stableId, tailWindow.last().stableId)

        // Small library stays untouched
        val smallLibrary = largeLibrary.take(25)
        val (smallWindow, smallLocalIdx) = AudioPlayerManager.sliceQueueWindow(smallLibrary, targetIndex = 10)
        assertEquals(25, smallWindow.size)
        assertEquals(10, smallLocalIdx)
    }

    @Test
    fun lrcParser_enhancedLrcRoundTripAndLocalTransformPreservesWordTiming() {
        val elrc = "[00:10.00]<00:10.00>Don't <00:10.50>cry <00:11.00>snowman<00:12.00>"
        val parsed = LrcParser.parseSyncedLrc(elrc)
        assertEquals(1, parsed.size)
        val line = parsed[0]
        assertEquals("Don't cry snowman", line.text)
        assertEquals(10_000L, line.timeMs)
        assertEquals(12_000L, line.endTimeMs)
        assertEquals(3, line.words.size)

        val shifted = LocalLyricsSyncEngine.transformLines(
            parsed,
            LocalLyricsCalibration(trackUri = "track", shiftMs = 500L)
        )
        assertEquals(10_500L, shifted[0].timeMs)
        assertEquals(10_500L, shifted[0].words[0].startMs)
        assertEquals(11_000L, shifted[0].words[1].startMs)
        assertEquals(12_500L, shifted[0].endTimeMs)
    }

    @Test
    fun lrcParser_computeLineSweepProgress_supportsWordAndLineModes() {
        val elrc = "[00:10.00]<00:10.00>Hello <00:11.00>world<00:12.00>"
        val wordLine = LrcParser.parseSyncedLrc(elrc).first()
        assertEquals(0f, LrcParser.computeLineSweepProgress(wordLine, 14_000L, 9_500L), 0.001f)
        val midFirstWord = LrcParser.computeLineSweepProgress(wordLine, 14_000L, 10_500L)
        assertTrue(midFirstWord in 0.2f..0.4f)
        assertEquals(1f, LrcParser.computeLineSweepProgress(wordLine, 14_000L, 12_200L), 0.001f)

        val plainLrcLine = LrcParser.parseSyncedLrc("[00:20.00] Softly singing along").first()
        assertEquals(0f, LrcParser.computeLineSweepProgress(plainLrcLine, 24_000L, 19_000L), 0.001f)
        val midPlain = LrcParser.computeLineSweepProgress(plainLrcLine, 24_000L, 21_760L)
        assertTrue(midPlain in 0.4f..0.6f)
        assertEquals(1f, LrcParser.computeLineSweepProgress(plainLrcLine, 24_000L, 24_000L), 0.001f)
    }

    @Test
    fun lyricsTranslatorService_parsesJsonAndResolvesTargetLanguage() {
        val rawJson = """{"translations":[{"index":0,"text":"Jangan menangis"},{"index":1,"text":"Manusia salju"}]}"""
        val parsed = LyricsTranslatorService.parseTranslationJson(rawJson)
        assertEquals(2, parsed.size)
        assertEquals("Jangan menangis", parsed[0])
        assertEquals("Manusia salju", parsed[1])

        assertEquals(
            "en",
            LyricsTranslatorService.resolveTargetLanguage("id", listOf("Aku rindu kamu yang tidak ada di hati ini"))
        )
        assertEquals(
            "id",
            LyricsTranslatorService.resolveTargetLanguage("id", listOf("Don't cry snowman not in front of me"))
        )
        assertEquals(
            "id",
            LyricsTranslatorService.resolveTargetLanguage("en", listOf("Don't cry snowman not in front of me"))
        )
    }

    @Test
    fun playerLayoutStyle_hasElevenOptionsAndResolvesKeysSafely() {
        assertEquals(11, PlayerLayoutStyle.entries.size)
        assertEquals(PlayerLayoutStyle.ENBEES_SIGNATURE, PlayerLayoutStyle.fromKey(null))
        assertEquals(PlayerLayoutStyle.ENBEES_SIGNATURE, PlayerLayoutStyle.fromKey("UNKNOWN"))
        assertEquals(PlayerLayoutStyle.ENBEES_SIGNATURE, PlayerLayoutStyle.fromKey("enbees_signature"))
        assertEquals(PlayerLayoutStyle.TURNTABLE, PlayerLayoutStyle.fromKey("TURNTABLE"))
        assertEquals(PlayerLayoutStyle.CASSETTE, PlayerLayoutStyle.fromKey("cassette"))
        assertEquals(PlayerLayoutStyle.VINTAGE_RADIO, PlayerLayoutStyle.fromKey("VINTAGE_RADIO"))
        assertEquals(PlayerLayoutStyle.MINIDISC, PlayerLayoutStyle.fromKey("minidisc"))
        assertEquals(PlayerLayoutStyle.FULL_POSTER, PlayerLayoutStyle.fromKey("FULL_POSTER"))
    }

    @Test
    fun audioOutputHelper_classifiesBluetoothAndHardwareCategoriesAccurately() {
        assertEquals(
            com.example.player.AudioOutputCategory.CAR,
            com.example.player.AudioOutputHelper.classifyBluetoothDevice("Toyota Car Multimedia", android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        )
        assertEquals(
            com.example.player.AudioOutputCategory.TWS,
            com.example.player.AudioOutputHelper.classifyBluetoothDevice("Redmi Buds 5 Pro", android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        )
        assertEquals(
            com.example.player.AudioOutputCategory.SPEAKER,
            com.example.player.AudioOutputHelper.classifyBluetoothDevice("JBL Charge 5", android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        )
        assertEquals(
            com.example.player.AudioOutputCategory.USB_DAC,
            com.example.player.AudioOutputHelper.classifyBluetoothDevice("FiiO KA13", android.media.AudioDeviceInfo.TYPE_USB_DEVICE)
        )
        assertEquals(
            com.example.player.AudioOutputCategory.HEADPHONES,
            com.example.player.AudioOutputHelper.classifyBluetoothDevice("Sony WH-1000XM5", android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        )
    }

    @Test
    fun computeFidelityScore_rewardsHiResLosslessUsbDacAndBitPerfect() {
        val hiResTrack = TrackEntity(
            uriString = "content://media/external/audio/hi",
            title = "Masterpiece",
            artist = "Artist",
            album = "Album",
            formatLabel = "FLAC",
            isLossless = true,
            bitDepth = 24,
            sampleRateHz = 96_000,
            bitrateKbps = 2500
        )
        val usbState = com.example.player.AudioOutputState(
            category = com.example.player.AudioOutputCategory.USB_DAC,
            isUsb = true,
            deviceLabel = "USB DAC - DC04U"
        )
        val eqBitPerfect = com.example.viewmodel.EqUiState(bitPerfectMode = true)
        val (hiResScore, hiResLabel) = com.example.ui.screens.computeFidelityScore(hiResTrack, eqBitPerfect, usbState)
        assertEquals(100, hiResScore)
        assertEquals("Original Quality", hiResLabel)

        val streamTrack = TrackEntity(
            uriString = "enbees://youtube/stream",
            title = "Pop Song",
            artist = "Singer",
            album = "YouTube",
            formatLabel = "OPUS",
            isLossless = false,
            bitrateKbps = 128
        )
        val phoneState = com.example.player.AudioOutputState(
            category = com.example.player.AudioOutputCategory.PHONE,
            deviceLabel = "Perangkat ini"
        )
        val (streamScore, _) = com.example.ui.screens.computeFidelityScore(
            streamTrack,
            com.example.viewmodel.EqUiState(bitPerfectMode = false),
            phoneState
        )
        assertTrue("Expected stream score lower than Hi-Res USB DAC, got $streamScore", streamScore < hiResScore)
    }

    @Test
    fun ipangQueueFilter_blocksPopulerJawaniAndKeepsIndonesianSlowRock() {
        val ipangSeed = TrackEntity(
            uriString = "enbees://youtube/ipang1",
            title = "SEKALI LAGI",
            artist = "IPANG LAZUARDI",
            album = "Hits Ipang Lazuardi",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 240_000L
        )
        val populerJawaniSaavn = TrackEntity(
            uriString = "https://aac.saavncdn.com/populer_jawani.mp4",
            title = "Populer Jawani",
            artist = "Golden Ravi Singh, Indu Sonali",
            album = "New Dhamaka 2022",
            folderName = "ONLINE:JIOSAAVN",
            durationMs = 215_000L
        )
        val dewa19 = TrackEntity(
            uriString = "enbees://youtube/dewa_kangen",
            title = "Dewa 19 - Kangen (Official Video)",
            artist = "Aquarius Musikindo",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 310_000L
        )
        val padi = TrackEntity(
            uriString = "enbees://youtube/padi_kasih",
            title = "Padi - Kasih Tak Sampai",
            artist = "Sony Music Indonesia",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 270_000L
        )
        val coldplayDrive = TrackEntity(
            uriString = "enbees://youtube/eng_yellow",
            title = "Yellow in the Drive Night",
            artist = "Coldplay",
            album = "Parachutes",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 266_000L
        )
        val babyShark = TrackEntity(
            uriString = "enbees://youtube/baby_shark",
            title = "Baby Shark (Official Video)",
            artist = "Mini Stars, Pinkfong",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 140_000L
        )
        val lofiBeat = TrackEntity(
            uriString = "enbees://youtube/lofi_beat",
            title = "Lofi RB Soul Hip Hop Chill Beat",
            artist = "lovesongs",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 180_000L
        )
        val modernPop = TrackEntity(
            uriString = "enbees://youtube/tulus_hati",
            title = "Hati-Hati di Jalan (Official Music Video)",
            artist = "Tulus",
            album = "Manusia",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 242_000L
        )

        assertEquals(
            OnlineStreamRepository.TrackLanguage.INDONESIAN,
            OnlineStreamRepository.detectTrackLanguageHint(ipangSeed)
        )
        val profile = OnlineStreamRepository.detectGenreAndEraProfile(ipangSeed)
        assertEquals("Indonesian Alternative Slow Rock", profile.genreLabel)
        assertTrue(profile.searchKeywords.any { it.contains("2000an") })
        assertTrue(OnlineStreamRepository.isIndianOrBollywoodTrack(populerJawaniSaavn))
        assertEquals(
            OnlineStreamRepository.TrackLanguage.ENGLISH,
            OnlineStreamRepository.detectTrackLanguageHint(coldplayDrive)
        )

        assertTrue(OnlineStreamRepository.isChildrensOrNoveltyTrack(babyShark))
        assertTrue(OnlineStreamRepository.isGenericBackgroundBeatTrack(lofiBeat))
        val filtered = OnlineStreamRepository.filterSameGenreAndLanguageCandidates(
            candidates = listOf(
                populerJawaniSaavn, coldplayDrive, babyShark, lofiBeat, modernPop, dewa19, padi
            ),
            finishedTrack = ipangSeed,
            recentlyPlayedStableIds = emptySet(),
            expectedLanguage = OnlineStreamRepository.TrackLanguage.INDONESIAN
        )
        assertEquals(listOf(dewa19, padi), filtered)
    }

    @Test
    fun smartShuffleAiService_parsesMultiGenreEraMoodQueriesAndBlocksNonIndianSaavn() {
        val cityPopJson = """
            {
              "detectedGenre": "80s Japanese City Pop",
              "detectedLanguage": "Japanese",
              "detectedEra": "1980s",
              "detectedMood": "Nostalgic & Groovy",
              "searchQueries": [
                "80s japanese city pop classics",
                "tatsuro yamashita mariya takeuchi city pop",
                "tokyo night city pop playlist",
                "80s j-pop funk groove"
              ],
              "recommendations": [
                {"title": "Plastic Love", "artist": "Mariya Takeuchi", "genre": "City Pop", "language": "Japanese"},
                {"title": "Stay With Me", "artist": "Miki Matsubara", "genre": "City Pop", "language": "Japanese"},
                {"title": "Ride On Time", "artist": "Tatsuro Yamashita", "genre": "City Pop", "language": "Japanese"}
              ]
            }
        """.trimIndent()

        val plan = com.example.data.online.SmartShuffleAiService.parseSmartShuffleAiJson(cityPopJson)
        assertTrue("Expected parsed plan", plan != null)
        assertEquals("80s Japanese City Pop", plan!!.detectedGenre)
        assertEquals("Japanese", plan.detectedLanguage)
        assertEquals("1980s", plan.detectedEra)
        assertEquals("Nostalgic & Groovy", plan.detectedMood)
        assertEquals(4, plan.searchQueries.size)
        assertEquals(3, plan.recommendations.size)
        assertEquals("Plastic Love", plan.recommendations[0].title)

        val seedJp = TrackEntity(
            uriString = "enbees://youtube/jp1",
            title = "Sparkle",
            artist = "Tatsuro Yamashita",
            album = "For You",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 250_000L
        )
        val unrelatedSaavn = TrackEntity(
            uriString = "https://aac.saavncdn.com/random_song.mp4",
            title = "Night Groove",
            artist = "Unknown DJ",
            album = "JioSaavn",
            folderName = "ONLINE:JIOSAAVN",
            durationMs = 200_000L
        )
        val matchingYt = TrackEntity(
            uriString = "enbees://youtube/jp2",
            title = "Miki Matsubara - Mayonaka no Door (Stay With Me)",
            artist = "Pony Canyon",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 312_000L
        )
        val filteredJp = OnlineStreamRepository.filterSameGenreAndLanguageCandidates(
            candidates = listOf(unrelatedSaavn, matchingYt),
            finishedTrack = seedJp,
            recentlyPlayedStableIds = emptySet(),
            expectedLanguage = OnlineStreamRepository.TrackLanguage.JAPANESE
        )
        assertEquals(listOf(matchingYt), filteredJp)
    }

    @Test
    fun queueDedup_andReleaseYearParameter_workAccurately() {
        val studioAudio = TrackEntity(
            uriString = "enbees://youtube/kangen_audio",
            title = "Dewa 19 - Kangen (Official Audio)",
            artist = "Aquarius Musikindo",
            album = "Terbaik 1992",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 260_000L
        )
        val musicVideoWithIntro = TrackEntity(
            uriString = "enbees://youtube/kangen_mv",
            title = "Kangen - Dewa 19 [Official Video HD]",
            artist = "Dewa 19 - Topic",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 315_000L
        )
        val acousticVersion = TrackEntity(
            uriString = "enbees://youtube/kangen_akustik",
            title = "Dewa 19 - Kangen (Acoustic Version) [Lirik]",
            artist = "Lagu Hits Indo",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 270_000L
        )
        val differentSongSameArtist = TrackEntity(
            uriString = "enbees://youtube/dewa_pupus",
            title = "Dewa 19 - Pupus (2002)",
            artist = "Aquarius Musikindo",
            album = "Cintailah Cinta 2002",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 300_000L
        )
        val cintaRossa = TrackEntity(
            uriString = "enbees://youtube/cinta_rossa",
            title = "Rossa - Cinta",
            artist = "Trinity Optima",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 230_000L
        )
        val cintaChrisye = TrackEntity(
            uriString = "enbees://youtube/cinta_chrisye",
            title = "Chrisye - Cinta",
            artist = "Musica Studios",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 235_000L
        )

        assertTrue(OnlineStreamRepository.isSameCoreSong(studioAudio, musicVideoWithIntro))
        assertTrue(OnlineStreamRepository.isSameCoreSong(studioAudio, acousticVersion))
        assertFalse(OnlineStreamRepository.isSameCoreSong(studioAudio, differentSongSameArtist))
        assertFalse(OnlineStreamRepository.isSameCoreSong(cintaRossa, cintaChrisye))

        val deduped = OnlineStreamRepository.deduplicateCrossPlatformForQueue(
            listOf(studioAudio, musicVideoWithIntro, acousticVersion, differentSongSameArtist, cintaRossa, cintaChrisye)
        )
        assertEquals(listOf(studioAudio, differentSongSameArtist, cintaRossa, cintaChrisye), deduped)

        // Release year extraction & proximity scoring
        assertEquals(1992, OnlineStreamRepository.extractReleaseYear(studioAudio.album, studioAudio.title))
        assertEquals(2002, OnlineStreamRepository.extractReleaseYear(differentSongSameArtist.album, differentSongSameArtist.title))
        assertTrue(
            OnlineStreamRepository.releaseYearProximityScore(2008, 2006) >
                OnlineStreamRepository.releaseYearProximityScore(2008, 1982)
        )
        assertTrue(OnlineStreamRepository.releaseYearProximityScore(2008, 1982) < 0.0)

        // AI JSON parsing: parses detectedReleaseYear + recommendation releaseYear (number & string) + drops duplicate recs
        val jsonWithYearAndDupes = """
            {
              "detectedGenre": "Indonesian Alternative Slow Rock",
              "detectedLanguage": "Indonesian",
              "detectedEra": "2000s",
              "detectedReleaseYear": "2008",
              "detectedMood": "Melancholic & Nostalgic",
              "searchQueries": ["lagu slow rock indonesia 2005 2010"],
              "recommendations": [
                {"title": "Ada Yang Hilang", "artist": "Ipang", "genre": "Slow Rock", "language": "Indonesian", "releaseYear": 2008},
                {"title": "Ada Yang Hilang (Acoustic Version)", "artist": "Ipang", "genre": "Slow Rock", "language": "Indonesian", "releaseYear": "2008"},
                {"title": "Ipang", "artist": "Ada Yang Hilang", "genre": "Slow Rock", "language": "Indonesian", "releaseYear": "2008"},
                {"title": "Menghapus Jejakmu", "artist": "Peterpan", "genre": "Pop Rock", "language": "Indonesian", "releaseYear": "2007"}
              ]
            }
        """.trimIndent()
        val parsed = com.example.data.online.SmartShuffleAiService.parseSmartShuffleAiJson(jsonWithYearAndDupes)
        assertTrue(parsed != null)
        assertEquals(2008, parsed!!.detectedReleaseYear)
        assertEquals(2, parsed.recommendations.size)
        assertEquals(2008, parsed.recommendations[0].releaseYear)
        assertEquals(2007, parsed.recommendations[1].releaseYear)
    }

    @Test
    fun dieWithASmile_collapsesAllCoverAndReuploadDuplicatesToSingleTrack() {
        val ebdagoat = TrackEntity(
            uriString = "enbees://youtube/dwas_1",
            title = "Die with a Smile",
            artist = "EBDAGOAT",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 180_000L
        )
        val arif = TrackEntity(
            uriString = "enbees://youtube/dwas_2",
            title = "Die With A Smile",
            artist = "Arif Project",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 240_000L
        )
        val eric = TrackEntity(
            uriString = "enbees://youtube/dwas_3",
            title = "Die With A Smile",
            artist = "Eric Brownson",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 250_000L
        )
        val san = TrackEntity(
            uriString = "enbees://soundcloud/dwas_4",
            title = "DIE WITH A SMILE",
            artist = "San Turruido",
            album = "SoundCloud",
            folderName = "ONLINE:SOUNDCLOUD",
            durationMs = 251_000L
        )
        val official = TrackEntity(
            uriString = "enbees://youtube/dwas_official",
            title = "Die With A Smile",
            artist = "Lady Gaga, Bruno Mars",
            album = "Die With A Smile",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 252_000L
        )
        val insane = TrackEntity(
            uriString = "enbees://youtube/dwas_6",
            title = "Die With A Smile",
            artist = "Insane Moony",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 210_000L
        )
        val otherSong = TrackEntity(
            uriString = "enbees://youtube/apt",
            title = "APT.",
            artist = "ROSÉ, Bruno Mars",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            durationMs = 170_000L
        )

        val dedupedPreferred = OnlineStreamRepository.deduplicateCrossPlatformForQueue(
            tracks = listOf(ebdagoat, arif, eric, san, official, insane, otherSong),
            preferredTrack = official
        )
        assertEquals(listOf(official, otherSong), dedupedPreferred)

        val dedupedFirst = OnlineStreamRepository.deduplicateCrossPlatformForQueue(
            tracks = listOf(ebdagoat, arif, eric, san, official, insane),
            preferredTrack = ebdagoat
        )
        assertEquals(listOf(ebdagoat), dedupedFirst)
    }

    @Test
    fun themeGradients_allThemesHaveDistinctClassicThreeStopPalettes() {
        val seenTriples = mutableSetOf<Triple<Long, Long, Long>>()
        AppThemeOption.entries.forEach { theme ->
            val (top, mid, bottom) = backgroundGradientColorsFor(theme)
            assertFalse("Theme $theme gradient stops must have subtle depth", top == mid && mid == bottom)
            val key = Triple(top.value.toLong(), mid.value.toLong(), bottom.value.toLong())
            assertTrue("Theme $theme must have a distinct background gradient", seenTriples.add(key))
        }
        assertEquals(AppThemeOption.entries.size, seenTriples.size)
    }

    @Test
    fun onlineTrending_sortTrendingPopularHiResFirst_ranksHiResAndLosslessAboveMp3AndCovers() {
        val mp3Track = TrackEntity(
            uriString = "enbees://youtube/trending_mp3",
            title = "Trending Hit",
            artist = "Artist A",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            mimeType = "audio/opus",
            bitrateKbps = 160,
            sampleRateHz = 48_000,
            bitDepth = 16,
            isLossless = false,
            isHiRes = false
        )
        val aac320Track = TrackEntity(
            uriString = "enbees://jiosaavn/trending_aac",
            title = "Trending Pop",
            artist = "Artist B",
            album = "Top Hits",
            folderName = "ONLINE:JIOSAAVN",
            mimeType = "audio/mp4",
            bitrateKbps = 320,
            sampleRateHz = 44_100,
            bitDepth = 16,
            isLossless = false,
            isHiRes = false
        )
        val cdFlacTrack = TrackEntity(
            uriString = "https://archive.org/download/cdflac/song.flac",
            title = "Classic Ballad",
            artist = "Artist C",
            album = "Studio Master",
            folderName = "ONLINE:ARCHIVE",
            mimeType = "audio/flac",
            bitrateKbps = 960,
            sampleRateHz = 44_100,
            bitDepth = 16,
            isLossless = true,
            isHiRes = false
        )
        val hiResTrack = TrackEntity(
            uriString = "https://archive.org/download/hires24/song_24_96.flac",
            title = "Hi-Res Masterpiece",
            artist = "Artist D",
            album = "24-bit Master",
            folderName = "ONLINE:ARCHIVE",
            mimeType = "audio/flac",
            bitrateKbps = 2900,
            sampleRateHz = 96_000,
            bitDepth = 24,
            isLossless = true,
            isHiRes = true
        )
        val slowedRemix = TrackEntity(
            uriString = "enbees://youtube/trending_slowed",
            title = "Trending Hit (Slowed + Reverb) 1 Hour",
            artist = "Nightcore Channel",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            mimeType = "audio/mp4",
            bitrateKbps = 320,
            sampleRateHz = 48_000,
            bitDepth = 16,
            isLossless = false,
            isHiRes = false
        )

        val babyShark = TrackEntity(
            uriString = "enbees://youtube/baby_shark_trending",
            title = "Baby Shark (Official Video)",
            artist = "Mini Stars, Pinkfong",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE",
            mimeType = "audio/flac",
            bitrateKbps = 2900,
            sampleRateHz = 96_000,
            bitDepth = 24,
            isLossless = true,
            isHiRes = true
        )
        val sorted = OnlineStreamRepository.sortTrendingPopularHiResFirst(
            listOf(mp3Track, slowedRemix, babyShark, aac320Track, cdFlacTrack, hiResTrack)
        )
        assertEquals(
            listOf(aac320Track, hiResTrack, cdFlacTrack, mp3Track).map { it.uriString },
            sorted.take(4).map { it.uriString }
        )
        // Non-originals and kids songs stay at the bottom, whatever their bitrate.
        assertEquals(
            setOf(slowedRemix.uriString, babyShark.uriString),
            sorted.drop(4).map { it.uriString }.toSet()
        )
    }

    @Test
    fun audioPlayerManager_sliceQueueWindow_capsControllerQueueSizeForHugeLocalLibraries() {
        assertEquals(48, AudioPlayerManager.MAX_CONTROLLER_QUEUE_ITEMS)
        val hugeLibrary = (0 until 1_500).map { i ->
            TrackEntity(
                uriString = "content://media/external/audio/media/$i",
                title = "Local Song $i",
                artist = "Artist ${i % 40}",
                album = "Album ${i % 80}",
                folderName = "HiRes"
            )
        }
        val (window, localIdx) = AudioPlayerManager.sliceQueueWindow(hugeLibrary, targetIndex = 900)
        assertEquals(48, window.size)
        assertEquals(hugeLibrary[900].stableId, window[localIdx].stableId)
    }

    @Test
    fun enbeesDedication_allLanguagesHighlightBitPerfectAndDetailOptions() {
        val locales = listOf(
            com.example.ui.i18n.AppLanguage.INDONESIAN,
            com.example.ui.i18n.AppLanguage.ENGLISH,
            com.example.ui.i18n.AppLanguage.JAPANESE,
            com.example.ui.i18n.AppLanguage.KOREAN,
            com.example.ui.i18n.AppLanguage.SPANISH,
            com.example.ui.i18n.AppLanguage.GERMAN
        )
        locales.forEach { lang ->
            val s = com.example.ui.i18n.stringsFor(lang)
            assertTrue("Missing headline for $lang", s.enbeesTributeHeadline.isNotBlank())
            assertTrue("Missing paragraph1 for $lang", s.enbeesTributeParagraph1.isNotBlank())
            assertTrue("Missing paragraph2 for $lang", s.enbeesTributeParagraph2.isNotBlank())
            assertTrue("Missing closing for $lang", s.enbeesTributeClosing.isNotBlank())
            assertTrue(
                "Missing pledge badge for $lang",
                s.enbeesPledgeBadge.contains("Enbees")
            )
        }
    }

    @Test
    fun playerClientMatcher_resolvesProfilesHeadersAndRangeChunkLimits() {
        val ios = com.example.player.youtube.PlayerClientMatcher.forStreamUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?c=IOS&cver=21.26.4&itag=140"
        )
        assertEquals("IOS", ios.clientName)
        assertEquals("21.26.4", ios.clientVersion)
        assertNull(ios.origin)
        assertNull(ios.referer)
        val iosHeaders = ios.mediaHeaders()
        assertTrue(iosHeaders.containsKey("User-Agent"))
        assertFalse(iosHeaders.containsKey("Origin"))
        assertFalse(iosHeaders.containsKey("Referer"))

        val iosRecent = com.example.player.youtube.PlayerClientMatcher.forStreamUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?c=IOS&cver=21.29.1"
        )
        assertEquals("21.29.1", iosRecent.clientVersion)

        val android = com.example.player.youtube.PlayerClientMatcher.forStreamUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?c=ANDROID&cver=21.26.364"
        )
        assertEquals("ANDROID", android.clientName)
        assertEquals("21.26.364", android.clientVersion)
        assertNull(android.origin)

        val androidMusic = com.example.player.youtube.PlayerClientMatcher.forStreamUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?c=ANDROID_MUSIC&cver=8.39.42"
        )
        assertEquals("ANDROID_MUSIC", androidMusic.clientName)
        assertEquals("8.39.42", androidMusic.clientVersion)
        assertNull(androidMusic.origin)

        val androidVr = com.example.player.youtube.PlayerClientMatcher.forStreamUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?c=ANDROID_VR&cver=1.65.10"
        )
        assertEquals("ANDROID_VR", androidVr.clientName)
        assertEquals("1.65.10", androidVr.clientVersion)
        assertEquals(512L * 1024L, com.example.player.youtube.PlayerClientMatcher.rangeBytesFor(
            "https://rr1---sn.googlevideo.com/videoplayback?c=ANDROID_VR&cver=1.65.10"
        ))

        val androidVrLegacy = com.example.player.youtube.PlayerClientMatcher.forStreamUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?c=ANDROID_VR&cver=1.43.32"
        )
        assertEquals("1.43.32", androidVrLegacy.clientVersion)

        val visionOs = com.example.player.youtube.PlayerClientMatcher.forStreamUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?c=VISIONOS"
        )
        assertEquals("VISIONOS", visionOs.clientName)
        assertEquals(
            org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper.getVisionOsUserAgent(
                org.schabi.newpipe.extractor.NewPipe.getPreferredLocalization()
            ),
            visionOs.userAgent
        )
        assertNull(visionOs.origin)

        val webRemix = com.example.player.youtube.PlayerClientMatcher.forStreamUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?c=WEB_REMIX&cver=1.20260707.12.00"
        )
        assertEquals("WEB_REMIX", webRemix.clientName)
        assertEquals("https://music.youtube.com", webRemix.origin)
        assertEquals("https://music.youtube.com/", webRemix.referer)
        assertEquals("https://music.youtube.com", webRemix.mediaHeaders()["Origin"])
        assertEquals("https://music.youtube.com/", webRemix.mediaHeaders()["Referer"])

        val web = com.example.player.youtube.PlayerClientMatcher.forStreamUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?c=WEB&cver=2.20260708.00.00"
        )
        assertEquals("https://www.youtube.com", web.origin)

        val tvHtml5 = com.example.player.youtube.PlayerClientMatcher.forStreamUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?c=TVHTML5&cver=7.20260707.07.00"
        )
        assertEquals("TVHTML5", tvHtml5.clientName)
        assertTrue(tvHtml5.userAgent.contains("SamsungBrowser"))
        assertTrue(tvHtml5.userAgent.contains("Tizen"))
        assertEquals("https://www.youtube.com", tvHtml5.origin)

        val fallback = com.example.player.youtube.PlayerClientMatcher.forStreamUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?c=UNKNOWN_CLIENT"
        )
        assertEquals("IOS", fallback.clientName)

        assertEquals(
            512L * 1024L,
            com.example.player.youtube.PlayerClientMatcher.rangeBytesFor(
                "https://rr2.googlevideo.com/videoplayback?c=TVHTML5_SIMPLY_EMBEDDED_PLAYER"
            )
        )
        assertEquals(
            1024L * 1024L,
            com.example.player.youtube.PlayerClientMatcher.rangeBytesFor(
                "https://rr2.googlevideo.com/videoplayback?c=IOS"
            )
        )
        assertEquals(
            Long.MAX_VALUE,
            com.example.player.youtube.PlayerClientMatcher.rangeBytesFor(
                "https://api.audius.co/v1/tracks/123/stream"
            )
        )
    }

    @Test
    fun visitorDataProvider_parsesSwJsDataAndRespectsSessionBoundUnlessRefreshTrue() {
        val fakeTokenA = "Cgt" + "a".repeat(44)
        val fakeTokenB = "Cgt" + "b".repeat(44)
        var swPayload = ")]}'\n[[\"sw\",{\"visitor\":\"$fakeTokenA\"}]]"
        var requests = 0

        val interceptor = okhttp3.Interceptor { chain ->
            requests += 1
            okhttp3.Response.Builder()
                .request(chain.request())
                .protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(
                    with(okhttp3.ResponseBody.Companion) {
                        swPayload.toResponseBody(null)
                    }
                )
                .build()
        }
        val testClient = okhttp3.OkHttpClient.Builder().addInterceptor(interceptor).build()
        val provider = com.example.player.youtube.VisitorDataProvider(
            httpClient = testClient,
            swJsDataUrl = "https://www.youtube.com/sw.js_data"
        )

        val fetchedA = kotlinx.coroutines.runBlocking { provider.ensureVisitorData(refresh = false) }
        assertEquals(fakeTokenA, fetchedA)
        assertEquals(1, requests)

        // Cached without refresh -> does not re-fetch
        val cached = kotlinx.coroutines.runBlocking { provider.ensureVisitorData(refresh = false) }
        assertEquals(fakeTokenA, cached)
        assertEquals(1, requests)

        // Session bound -> ensureVisitorData(refresh = false) must NOT overwrite bound token
        val sessionToken = "Cgt" + "s".repeat(44)
        provider.bindSessionVisitorData(sessionToken)
        assertTrue(provider.isSessionBound)
        swPayload = ")]}'\n{\"nested\":[\"$fakeTokenB\"]}"
        assertEquals(sessionToken, kotlinx.coroutines.runBlocking { provider.ensureVisitorData(refresh = false) })
        assertEquals(1, requests)

        // Explicit refresh = true refreshes visitorData
        val refreshed = kotlinx.coroutines.runBlocking { provider.ensureVisitorData(refresh = true) }
        assertEquals(fakeTokenB, refreshed)
        assertFalse(provider.isSessionBound)
        assertEquals(2, requests)
    }

    @Test
    fun sharedYouTubeHttpClient_retriesTransientIoExceptionButNeverRetriesTimeout() {
        var transientAttempts = 0
        val result = com.example.player.youtube.SharedYouTubeHttpClient.executeWithRetry(
            maxRetries = 2,
            initialBackoffMs = 0L,
            sleeper = {}
        ) {
            transientAttempts++
            if (transientAttempts < 3) throw IOException("Connection reset")
            "ok"
        }
        assertEquals("ok", result)
        assertEquals(3, transientAttempts)

        var timeoutAttempts = 0
        var threwTimeout = false
        try {
            com.example.player.youtube.SharedYouTubeHttpClient.executeWithRetry(
                maxRetries = 3,
                initialBackoffMs = 0L,
                sleeper = {}
            ) {
                timeoutAttempts++
                throw java.net.SocketTimeoutException("read timed out")
            }
        } catch (_: java.net.SocketTimeoutException) {
            threwTimeout = true
        }
        assertTrue(threwTimeout)
        assertEquals(1, timeoutAttempts)
    }

    @Test
    fun selfHealingEngine_temporary10MinuteClientExcludeExpiresAndFiltersRankedClients() {
        var nowMs = 1_000_000L
        val engine = YouTubeSelfHealingEngine(clockMs = { nowMs })
        engine.excludeClientTemporarily("vidXYZ", "ANDROID_VR")

        assertTrue(engine.isClientExcluded("vidXYZ", "android_vr"))
        val excludedNow = engine.getExcludedClients("vidXYZ")
        assertTrue("ANDROID_VR" in excludedNow)

        val rankedWhileExcluded = engine.rankedInnerTubeClientNames(excludedClientNames = excludedNow)
        assertFalse(YouTubeResolutionStrategy.INNERTUBE_ANDROID_VR in rankedWhileExcluded)
        assertTrue(YouTubeResolutionStrategy.INNERTUBE_IOS in rankedWhileExcluded)

        // Advance clock by 9m59s -> still excluded
        nowMs += (10L * 60_000L) - 1_000L
        assertTrue(engine.isClientExcluded("vidXYZ", "ANDROID_VR"))

        // Advance past 10 minutes -> expired
        nowMs += 2_000L
        assertFalse(engine.isClientExcluded("vidXYZ", "ANDROID_VR"))
        assertTrue(engine.getExcludedClients("vidXYZ").isEmpty())

        // Also verify BackupStreamRegistry removes only backups matching the failed client
        com.example.player.BackupStreamRegistry.clearAll()
        val primary = "https://rr1.googlevideo.com/videoplayback?c=ANDROID_VR&itag=140"
        val sameClientBackup = "https://rr2.googlevideo.com/videoplayback?c=ANDROID_VR&itag=251"
        val otherClientBackup = "https://rr3.googlevideo.com/videoplayback?c=IOS&itag=140"
        com.example.player.BackupStreamRegistry.registerBackupStreams(
            primary,
            listOf(sameClientBackup, otherClientBackup)
        )
        com.example.player.BackupStreamRegistry.removeBackupsForClient(primary, "ANDROID_VR")
        assertEquals(otherClientBackup, com.example.player.BackupStreamRegistry.popNextBackupStream(primary))
        assertFalse(com.example.player.BackupStreamRegistry.hasBackup(primary))
    }

    @Test
    fun discovery_nonOriginalVariants_neverEnterHome() {
        fun track(title: String, artist: String, album: String) = TrackEntity(
            uriString = "enbees://youtube/${title.hashCode()}",
            title = title,
            artist = artist,
            album = album,
            folderName = "ONLINE:YOUTUBE"
        )
        // Remix marker only in the album name, clean title and artist.
        assertTrue(
            OnlineStreamRepository.isNonOriginalDiscoveryTrack(
                track(
                    "The Fate of Ophelia",
                    "Taylor Swift",
                    "The Fate of Ophelia (The Chainsmokers Remix)"
                )
            )
        )
        assertTrue(
            OnlineStreamRepository.isNonOriginalDiscoveryTrack(
                track("Song (Cover)", "Someone", "Album")
            )
        )
        assertFalse(
            OnlineStreamRepository.isNonOriginalDiscoveryTrack(
                track("The Fate of Ophelia", "Taylor Swift", "The Life of a Showgirl")
            )
        )
        assertFalse(
            OnlineStreamRepository.isNonOriginalDiscoveryTrack(
                track("Live Forever", "Oasis", "(What's the Story) Morning Glory?")
            )
        )
        // Non-song album filler never enters home/Featured, even
        // when YT Music returns it as a regular album track.
        assertTrue(
            OnlineStreamRepository.isNonOriginalDiscoveryTrack(
                track(
                    "Skit : Billboard Music Awards Speech",
                    "BTS",
                    "Love Yourself 承 'Her'"
                )
            )
        )
        assertTrue(
            OnlineStreamRepository.isNonOriginalDiscoveryTrack(
                track("Intro", "Someone", "Album")
            )
        )
        assertTrue(
            OnlineStreamRepository.isNonOriginalDiscoveryTrack(
                track("Song (Outro)", "Someone", "Album")
            )
        )
        // Word boundaries: real songs that merely start with the
        // same letters stay.
        assertFalse(
            OnlineStreamRepository.isNonOriginalDiscoveryTrack(
                track("Speechless", "Dan + Shay", "Dan + Shay")
            )
        )
        assertFalse(
            OnlineStreamRepository.isNonOriginalDiscoveryTrack(
                track("All of Me", "John Legend", "Love in the Future")
            )
        )
    }

    @Test
    fun tasteHomeQueries_popAloneIsGlobalEnglishOnly() {
        val pop = OnlineStreamHelpers.buildTasteHomeQueries(
            listOf("Pop"), emptyList()
        )
        assertEquals(1, pop.size)
        assertEquals("top pop hits official audio", pop[0].query)
        assertTrue(pop[0].globalLocale)

        val indonesian = OnlineStreamHelpers.buildTasteHomeQueries(
            listOf("Indonesian Pop", "Dangdut"), emptyList()
        )
        assertEquals(2, indonesian.size)
        assertTrue(indonesian.none { it.globalLocale })

        val artists = OnlineStreamHelpers.buildTasteHomeQueries(
            emptyList(), listOf("Taylor Swift", "Tulus")
        )
        assertEquals(2, artists.size)
        assertTrue(artists[0].globalLocale)
        assertFalse(artists[1].globalLocale)

        val noTaste = OnlineStreamHelpers.buildTasteHomeQueries(
            emptyList(), emptyList()
        )
        // No Taste: official Charts, global then Indonesia, each
        // carrying the previous search queries as fallback.
        assertEquals(2, noTaste.size)
        assertEquals("ZZ", noTaste[0].chartCountry)
        assertEquals("ID", noTaste[1].chartCountry)
        assertTrue(noTaste[0].globalLocale)
        assertFalse(noTaste[1].globalLocale)
        assertEquals(2, noTaste[0].fallbackQueries.size)
        assertEquals(2, noTaste[1].fallbackQueries.size)
        assertTrue(pop.all { it.chartCountry == null })
    }

    @Test
    fun tasteHomeQueries_everyCuratedGenreHasOwnLocale() {
        // All 24 dialog genres, one at a time: Indonesian genres
        // query in Indonesian with the ID locale, every other genre
        // in English with the global locale, and no genre falls
        // through to a generic template.
        val indonesian = setOf(
            "Indonesian Pop", "Dangdut", "Koplo", "Malay Pop", "Slow Rock"
        )
        val genres = listOf(
            "Pop", "Indonesian Pop", "Alternative R&B", "R&B / Soul",
            "Indie / Alt", "Rock", "Metal", "Hip-Hop / Rap",
            "J-Pop / City Pop", "K-Pop", "Jazz / Acoustic", "Blues",
            "Electronic / EDM", "Lo-Fi Chill", "Dangdut", "Koplo",
            "Malay Pop", "Slow Rock", "Folk", "Country",
            "Classical", "Reggae", "Latin", "Anime / OST"
        )
        for (genre in genres) {
            val plan = OnlineStreamHelpers.buildTasteHomeQueries(
                listOf(genre), emptyList()
            )
            assertEquals(genre, 1, plan.size)
            assertEquals(genre, genre !in indonesian, plan[0].globalLocale)
            if (genre in indonesian) {
                assertTrue(genre, plan[0].query.startsWith("lagu "))
            } else {
                assertTrue(genre, plan[0].query.contains("official audio"))
            }
        }
        // Genre names must survive into the query: Jazz / Acoustic
        // is not jazz only, Malay Pop is pop, Anime / OST is not
        // openings only.
        assertTrue(
            OnlineStreamHelpers.buildTasteHomeQueries(
                listOf("Jazz / Acoustic"), emptyList()
            )[0].query.contains("acoustic")
        )
        assertTrue(
            OnlineStreamHelpers.buildTasteHomeQueries(
                listOf("Malay Pop"), emptyList()
            )[0].query.contains("pop melayu")
        )
        assertFalse(
            OnlineStreamHelpers.buildTasteHomeQueries(
                listOf("Anime / OST"), emptyList()
            )[0].query.contains("opening")
        )
    }

    @Test
    fun discovery_bareTrailingCoverAndLive_neverEnterHome() {
        fun track(title: String) = TrackEntity(
            uriString = "enbees://youtube/${title.hashCode()}",
            title = title,
            artist = "Someone",
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE"
        )
        assertTrue(
            OnlineStreamRepository.isNonOriginalDiscoveryTrack(
                track("Anime Opening Cover")
            )
        )
        assertTrue(
            OnlineStreamRepository.isNonOriginalDiscoveryTrack(
                track("Song - Live")
            )
        )
        assertTrue(
            OnlineStreamRepository.isNonOriginalDiscoveryTrack(
                track("Song (Official Lyric Video)")
            )
        )
        assertTrue(
            OnlineStreamRepository.isNonOriginalDiscoveryTrack(
                track("Song (Demo)")
            )
        )
        // Real songs whose names merely contain the words stay.
        assertFalse(
            OnlineStreamRepository.isNonOriginalDiscoveryTrack(
                track("Live and Let Die")
            )
        )
        assertFalse(
            OnlineStreamRepository.isNonOriginalDiscoveryTrack(
                track("Undercover")
            )
        )
    }

    @Test
    fun discovery_compilationsOut_koploGenreStays() {
        fun track(title: String) = TrackEntity(
            uriString = "enbees://youtube/${title.hashCode()}",
            title = title,
            artist = "Someone",
            album = "Album",
            folderName = "ONLINE:YOUTUBE"
        )
        assertTrue(
            OnlineStreamRepository.isNonOriginalDiscoveryTrack(
                track("Top Hits 2026 Compilation")
            )
        )
        // Koplo is a Taste genre, not a variant marker: an original
        // koplo song must survive the home filter.
        assertFalse(
            OnlineStreamRepository.isNonOriginalDiscoveryTrack(
                track("Sakit Gigi Koplo")
            )
        )
    }

    @Test
    fun chartsParser_picksSongChartPlaylistNotArtistsOrAlbums() {
        fun candidate(title: String, browseId: String) =
            com.example.repository.ChartPlaylistCandidate(
                title, browseId,
                OnlineStreamChartsParser.scoreTitle(title.lowercase())
            )
        // Video/trending charts are rejected outright: on device
        // they filled the home with Indian trending videos and
        // dangdut/koplo covers. No song chart means the caller
        // falls back to YouTube Music Songs search.
        val best = OnlineStreamChartsParser.bestCandidates(
            listOf(
                candidate("Top Artists Indonesia", "UCabc123"),
                candidate("Top Albums Indonesia", "VLPLalbum"),
                candidate("Top 50 Pop Music Videos Indonesia", "VLPLgenre"),
                candidate("Weekly Top Music Videos - Indonesia", "VLPLweekly"),
                candidate("Daily Top Music Videos - Indonesia", "VLPLdaily"),
                candidate("Trending Indonesia", "VLPLtrending")
            )
        )
        assertTrue(best.isEmpty())
        // A song chart outranks every video chart, and no
        // candidate at all yields nothing (caller falls back
        // to search).
        val songs = OnlineStreamChartsParser.bestCandidates(
            listOf(
                candidate("Daily Top Music Videos - Indonesia", "VLPLdaily"),
                candidate("Top Songs Indonesia", "VLPLsongs")
            )
        )
        assertEquals("VLPLsongs", songs.firstOrNull()?.browseId)
        assertTrue(
            OnlineStreamChartsParser.bestCandidates(emptyList()).isEmpty()
        )
    }

    @Test
    fun discovery_indianChartTracksFromDevice_neverEnterHome() {
        fun track(title: String, artist: String) = TrackEntity(
            uriString = "enbees://youtube/${title.hashCode()}",
            title = title,
            artist = artist,
            album = "YouTube",
            folderName = "ONLINE:YOUTUBE"
        )
        // Exact home entries from the 2026-12-28 screenshots:
        // romanized Punjabi/Hindi/Tamil chart songs with no script
        // marker in their metadata.
        for ((title, artist) in listOf(
            "Guzarish" to "Satinder Sartaaj",
            "FA FA FA" to "Sai Abhyankkar",
            "Barsaat" to "Banjaare",
            "Aeroplane" to "Paal Dabba",
            "Ashke" to "Karan Aujla",
            "Veezha Veera" to "Tippu"
        )) {
            assertTrue(
                "$title / $artist",
                OnlineStreamRepository.isBannedIndianDiscoveryTrack(
                    track(title, artist)
                )
            )
        }
        // Indonesian and western originals stay.
        assertFalse(
            OnlineStreamRepository.isBannedIndianDiscoveryTrack(
                track("Pulung", "Denny Caknan")
            )
        )
        assertFalse(
            OnlineStreamRepository.isBannedIndianDiscoveryTrack(
                track("Last Christmas", "Wham!")
            )
        )
        // No-Taste fallback must not invite viral covers back in.
        val noTaste = OnlineStreamHelpers.buildTasteHomeQueries(
            emptyList(), emptyList()
        )
        assertEquals("Global Top Hits", noTaste[0].label)
        assertEquals("Indonesian Hits", noTaste[1].label)
        assertTrue(
            noTaste.flatMap { it.fallbackQueries }
                .none { it.query.contains("viral") }
        )
    }

}
