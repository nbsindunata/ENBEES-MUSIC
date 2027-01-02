package com.example.ui.i18n

import androidx.compose.runtime.staticCompositionLocalOf

enum class AppLanguage(
    val code: String,
    val nativeName: String,
    val regionLabel: String,
    val flagBadge: String
) {
    ENGLISH("en", "English", "Global • Default", "EN"),
    INDONESIAN("id", "Bahasa Indonesia", "Indonesia", "ID"),
    JAPANESE("ja", "日本語", "Japan • Audiophile Edition", "JP"),
    KOREAN("ko", "한국어", "South Korea", "KR"),
    SPANISH("es", "Español", "España / Latinoamérica", "ES"),
    GERMAN("de", "Deutsch", "Deutschland • Hi-Fi", "DE");

    companion object {
        fun fromCode(code: String?): AppLanguage {
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: ENGLISH
        }
    }
}

/**
 * UI strings for one language.
 *
 * Deliberately a plain class with mutable properties and English defaults,
 * NOT a data class: with 246 fields the generated mega-constructor (plus
 * the synthetic defaults mask) overflowed the DEX invoke-direct/range
 * argument limit and the Android verifier rejected StringsIdEnKt at
 * startup with VerifyError (v1.1.53-v1.1.55 force-close on splash).
 * Language factories below assign properties inside apply { } instead of
 * passing hundreds of constructor arguments. Do not convert back to a
 * data class or a giant primary constructor.
 */
class AppStrings {
    var appName: String = "Enbees Music"
    // Navigation
    var navLibrary: String = "Library"
    var navPlaylists: String = "Playlists"
    var navEqualizer: String = "Equalizer"
    var navInsights: String = "Insights"
    var navSettings: String = "Settings"
    // Common
    var save: String = "Save"
    var cancel: String = "Cancel"
    var close: String = "Close"
    var play: String = "Play"
    var pause: String = "Pause"
    var next: String = "Next"
    var previous: String = "Previous"
    var back: String = "Back"
    var undo: String = "Undo"
    var songsCountFormat: String = "%d tracks"
    // Library
    var librarySubtitleFormat: String = "%d Tracks • %d Hi-Res Lossless"
    var libraryStatTracks: String = "Tracks"
    var libraryStatHiRes: String = "Hi-Res"
    var libraryStatFavorites: String = "Favorites"
    var libraryPlayAll: String = "Play All"
    var libraryShuffle: String = "Shuffle"
    var searchPlaceholder: String = "Search tracks, artists, FLAC, WAV..."
    var importAction: String = "Import"
    var prioritizeHiRes: String = "Hi-Res Priority"
    var tabAll: String = "All"
    var tabHiRes: String = "Hi-Res"
    var tabAlbums: String = "Albums"
    var tabArtists: String = "Artists"
    var tabFolders: String = "Folders"
    var permissionTitle: String = "Automatic Music Library Sync"
    var permissionDesc: String = "Allow Enbees Music to scan FLAC, WAV, ALAC, MP3 files and music folders on your device automatically."
    var grantAudioAccess: String = "Grant Audio Access"
    var chooseFileManually: String = "Pick Files Manually"
    var emptyLibraryTitle: String = "Music Library is Empty"
    var emptyLibraryDesc: String = "Store FLAC, WAV, or MP3 files on your device and tap Sync, or use Import to pick audio files directly."
    var importFlacWav: String = "Import FLAC / WAV"
    var rescan: String = "Rescan"
    var addToPlaylist: String = "Add to Playlist"
    var audioTechDetails: String = "Audio Technical Specs"
    var editTrackInfo: String = "Edit Track Info (Artist/Title)"
    var removeFromList: String = "Remove from List"
    var confirmRemoveTitle: String = "Remove from List?"
    var confirmRemoveBodyFormat: String = "\"%s\" will be removed from your Enbees Music library and playlists. The original audio file on your device remains untouched."
    var sortLabel: String = "Sort"
    var sortQualityDesc: String = "Hi-Res Quality"
    var sortTitleAsc: String = "Title (A–Z)"
    var sortTitleDesc: String = "Title (Z–A)"
    var sortArtistAsc: String = "Artist (A–Z)"
    var sortAlbumAsc: String = "Album (A–Z)"
    var sortRecentDesc: String = "Recently Added"
    var sortDurationDesc: String = "Longest Duration"
    var sortMostPlayedDesc: String = "Most Played"
    // Online Stream
    var modeLocalLibrary: String = "Local Library"
    var modeOnlineStream: String = "Online Home"
    var onlineSearchPlaceholder: String = "Search songs, artists, genres online..."
    var onlineSearchAction: String = "Search"
    var onlineEmptyHint: String = "Tap the search pill to find a song or artist, or load popular tracks to start exploring."
    var onlineTrendingLabel: String = "Popular Tracks • Highest Hi-Res Quality"
    var onlineTracksResultsLabel: String = "Cross-Platform Results"
    var onlinePlaylistSuggestions: String = "Suggested Online Playlists"
    var onlinePlayAll: String = "Play All"
    var onlinePlaylistEmpty: String = "No playable tracks found in this playlist."
    var onlineRetry: String = "Retry"
    var savePlaylistAction: String = "Save to Playlists"
    var playlistSavedFormat: String = "Playlist \"%s\" saved to Your Playlists"
    var autoPlaySimilarHint: String = "Smart Shuffle • %s"
    var selfHealingStreamHint: String = "Self-healing audio stream route..."
    var smartShuffleLabel: String = "Smart Shuffle"
    var downloadOffline: String = "Download"
    var downloadedOffline: String = "Saved Offline"
    var downloadingProgressFormat: String = "Downloading %d%%"
    var downloadCompleteFormat: String = "Saved to Music/Enbees Music: %s"
    var downloadFailedFormat: String = "Download failed: %s"
    // Playlists
    var playlistsTitle: String = "Playlists"
    var playlistsSubtitle: String = "Smart and your own playlists, one place"
    var customPlaylistsHeading: String = "My Playlists"
    var createAction: String = "Create"
    var noCustomPlaylistTitle: String = "No Custom Playlists Yet"
    var noCustomPlaylistDesc: String = "Tap Create to build your own mood playlist, or add any track via the three-dot menu."
    var newPlaylistTitle: String = "New Playlist"
    var playlistNameLabel: String = "Playlist name"
    var emptyPlaylistTitle: String = "Playlist is Empty"
    var emptyPlaylistDesc: String = "Play tracks in your Library to populate smart playlists or add tracks manually."
    var smartLongestTitle: String = "Longest Played"
    var smartLongestSub: String = "Favorites ranked by total listening time"
    var smartHiResTitle: String = "Hi-Res & Lossless"
    var smartHiResSub: String = "Studio-grade FLAC, WAV, ALAC"
    var smartFavoritesTitle: String = "Favorites"
    var smartFavoritesSub: String = "Tracks you marked as favorite"
    var smartMostPlayedTitle: String = "Most Played"
    var smartMostPlayedSub: String = "Ranked by total play count"
    var smartRecentTitle: String = "Recently Synced"
    var smartRecentSub: String = "Latest additions to your library"
    var smartHistory100Title: String = "History Play"
    var smartHistory100Sub: String = "Your recently played local & online tracks"
    var smartLikedOnlineTitle: String = "Liked Online Songs"
    var smartLikedOnlineSub: String = "Your favorite online streaming tracks"
    // Equalizer
    var eqTitle: String = "Audiophile DSP"
    var eqBitPerfectActive: String = "Bit-Perfect Bypass Mode Active"
    var eqConnectedFormat: String = "Connected to Audio Engine (%s)"
    var eqReadyHint: String = "Ready • Play music to engage real-time DSP"
    var bitPerfectTitle: String = "Bit-Perfect Direct Bypass"
    var bitPerfectDesc: String = "Bypass DSP processing to preserve pure FLAC/WAV signal"
    var eqCurveTitle: String = "Frequency Response Curve"
    var eqCustomSlotsTitle: String = "Custom Slots (Auto-Save)"
    var eqCustomSlotsDesc: String = "Select Custom 1 or Custom 2 to tailor your own curve"
    var eqAddPreset: String = "Add"
    var eqGeneralPresetsTitle: String = "General & Audiophile Presets"
    var eqAnalogEffectsTitle: String = "Analog Drive & Spatial Stage"
    var eqSaveDialogTitle: String = "Save Equalizer Preset"
    var eqSaveDialogLabel: String = "Custom preset name"
    // Insights
    var insightsTitle: String = "Duration & Favorites"
    var insightsSubtitle: String = "Listening break reminders & longest-played track rankings"
    var activeSessionNow: String = "Active Session Now"
    var todayLabel: String = "Today"
    var totalLibraryLabel: String = "Library Total"
    var reminderTitle: String = "Listening Duration Reminder"
    var reminderActiveFormat: String = "Remind me to rest my ears every %d minutes of continuous playback."
    var reminderOff: String = "Listening break reminder is turned off."
    var reminderOffOption: String = "Off"
    var dailyActivityTitle: String = "Daily Listening Activity"
    var longestPlayedHeading: String = "Longest-Played Favorite Tracks"
    var longestPlayedEmpty: String = "Start playing your music — your automatic longest-played favorites will appear here."
    var playsCountFormat: String = "%dx plays"
    // Now Playing & Lyrics
    var lyricsAvailable: String = "LYRICS READY"
    var sleepTimer: String = "Sleep Timer"
    var lyricsNone: String = "No lyrics yet"
    var lyricsSourceFormat: String = "Source: %s"
    var lyricsEmptyTitle: String = "Add Song Lyrics"
    var lyricsEmptyDesc: String = "Fetch synced lyrics online from LRCLIB or import a local .lrc file."
    var fetchOnlineLyrics: String = "Fetch Online Lyrics"
    var manualLyricsButton: String = "Paste / Write Manual Lyrics"
    var autoFetchingLyricsHint: String = "Auto-fetching lyrics..."
    // Settings & Native Google Sign-In
    var settingsTitle: String = "Settings"
    var settingsSubtitle: String = "Theme, language, audio preferences & Enbees Music updates"
    var appearanceSectionTitle: String = "Appearance & Library"
    var darkThemeTitle: String = "App Theme"
    var darkThemeDesc: String = "Choose from 20 frosted-glass palettes & custom fonts"
    var hiResSortTitle: String = "Prioritize Hi-Res Tracks"
    var hiResSortDesc: String = "Pin high-resolution FLAC & WAV tracks at the top"
    var autoFetchLyricsTitle: String = "Auto-Fetch Lyrics"
    var autoFetchLyricsDesc: String = "Automatically search online lyrics when playing tracks without saved lyrics"
    var languageSectionTitle: String = "App Language"
    var languageSectionDesc: String = "Tap to choose your preferred language"
    var firstLaunchLangTitle: String = "Welcome to Enbees Music"
    var firstLaunchLangSubtitle: String = "Choose your preferred starting language. More languages can be changed anytime in Settings."
    var googleSignInTitle: String = "Google Account"
    var googleSignInSubtitle: String = "Tap to choose a Google account on your device with one touch."
    var googleSignInButton: String = "Continue with Google"
    var googleSignedInActive: String = "Signed In"
    var googleSignOutButton: String = "Sign Out"
    var updateSectionTitle: String = "Updates & Key Features"
    var updateSectionDesc: String = "View Hi-Res engine version and highlight features of Enbees Music"
    var currentVersionLabel: String = "Installed Version"
    var updateChannelLabel: String = "Update Channel"
    var channelStable: String = "Stable (Official)"
    var channelBeta: String = "Audiophile Preview"
    var autoCheckUpdatesTitle: String = "Automatic Update Check"
    var autoCheckUpdatesDesc: String = "Verify latest release integrity when opening Settings"
    var lastCheckedLabel: String = "Last checked"
    var neverChecked: String = "Not checked yet"
    var checkUpdatesButton: String = "Check for Updates"
    var checkingUpdatesLabel: String = "Verifying release integrity..."
    var upToDateTitle: String = "Enbees Music is Up to Date"
    var upToDateDesc: String = "Hi-Res Audio engine, FLAC/WAV decoders, and lyric sync are running the latest stable build."
    var changelogButton: String = "Key Features"
    var supportTrakteerTitle: String = "Support Enbees Music"
    var supportTrakteerDesc: String = "Enbees Music is free and built independently — a small coffee helps it keep growing, never an obligation."
    var supportTrakteerButton: String = "☕ Buy a Coffee on Trakteer"
    var changelogTitle: String = "Enbees Music Key Features"
    var changelogBody: String = """## Play From Anywhere
Local: FLAC, WAV, ALAC, AIFF, DSD, MP3, AAC, Opus. The library groups by Songs, Hi-Res, Albums, Artists, Genres, and Folders.
Online ({platforms} platform): YouTube, JioSaavn, SoundCloud, Bandcamp, Audius, Hearthis, ccMixter, Internet Archive. Quality depends on each source.
Song search shows one best copy per platform, with official metadata and artwork when found.
Smart Shuffle builds a same-genre queue from online sources and refills it automatically as it runs low.

## Hi-Res & Bit-Perfect
Format, bit depth, and sample rate are read from the actual file. Hi-Res/Lossless labels only appear when the file really is.
Float32 PCM internal processing.
Bit-Perfect mode disables DSP and locks gain at unity. With an exclusive USB DAC, audio goes straight to the DAC and the sample rate follows the track.

## DSP & Equalizer
5-band EQ, ±15 dB, with built-in and custom presets.
Bass Boost, Virtualizer, Loudness Enhancer, Pre-amp, and Car Audio Boost.
Surround 5.1/7.1 and the Binaural, Dolby Atmos, and Sony 360 RA spatial modes are EQ-curve + virtualizer tunings that imitate that sense of space. They are not licensed Dolby/Sony decoders and claim no certification.

## Look & Lyrics
{themes} themes and {layouts} player layouts: Enbees Signature, Turntable Vinyl, Retro Cassette, Vintage Radio, MiniDisc Y2K, Full Poster, Woofer Speaker, Reel-to-Reel Studio, Gunungan, Hi-Res Oscilloscope, Roda Klasik.
Custom Theme and Custom Player: your own photo as wallpaper on every screen and as the player background, song artwork stays original.
One-row Library — Track, Hi-Res, Album, Artist, Folder — with a Local / Online Home selector. Home follows your Taste, original songs only.
Synced karaoke lyrics with automatic adjustment to the duration of the version playing.
Vinyl AOD for OLED screens. Interface in {languages} languages.""".trimIndent()// Dramatic Tribute from Enbees
    var enbeesTributeEyebrow: String = "FROM ENBEES, TO THE TRUE LISTENER"
    var enbeesTributeHeadline: String = "Every Bit Is a Promise."
    var enbeesTributeParagraph1: String = "Music is born of breath, vibrating strings, and the room that held them. Our task is simple, yet sacred: to carry it to your ears without surrendering a shred of its honesty — no hidden resampling, no compromise, no lies."
    var enbeesTributeParagraph2: String = "From the Hi-Res files in your library to a USB DAC pulsing bit-perfect, Enbees keeps the path pure. And when you wish to dive deeper, every nuance is placed in your hands — because your ears are the final maestro."
    var enbeesTributeClosing: String = "Hear it as it was born: whole, honest, and alive."
    var enbeesSignature: String = "Enbees"
    var enbeesPledgeBadge: String = "— Enbees | Faithful to Every Bit"
    // Online Search Filters
    var filterAll: String = "All"
    var filterTracksOnly: String = "Tracks"
    var filterPlaylistsOnly: String = "Playlists"
    var filterHiResLossless: String = "Hi-Res / Lossless"
    var filterDownloaded: String = "Downloaded"
    var resetFilterAction: String = "Reset Filter"
    var noFilteredResultsHint: String = "No results match the selected filter."
    var loadTrendingOnlineAction: String = "Load Trending Songs"
    // Online home (discovery) merged with search
    var onlineHomeTitle: String = "Online Home"
    var onlineHomeSubtitle: String = "Featured, trending and playlists — tap search to find anything"
    var onlineFeaturedLabel: String = "Featured"
    var onlineExpertHint: String = "Hunting Hi-Res quality? Search a song to compare the best copy on every platform."
    var onlineQuickPicksLabel: String = "Quick picks"
    // Power & Data Saver + AI Optimizer
    var powerDataSectionTitle: String = "Battery & Data Optimization"
    var powerDataSaverTitle: String = "Power & Data Saver"
    var powerDataSaverDesc: String = "Only use mobile data during search, streaming & downloads. Stop idle background work."
    var optimizeWithAiButton: String = "Auto Optimize"
    var optimizingWithAiLabel: String = "Analyzing battery & data usage..."
    var aiOptimizationDoneBanner: String = "AI power & data profile applied"
    // Automatic local lyric sync (PCM tap) plus manual offset
    var localLyricsSyncTitle: String = "Automatic Local Sync"
    var localLyricsSyncListening: String = "Listening for the first vocal locally to align the lyrics."
    var localLyricsSyncCalibrated: String = "Lyrics aligned locally from the first vocal. Manual offset still applies on top."
    var localLyricsSyncUnavailable: String = "Local sync is unavailable while Power & Data Saver is on or the audio path bypasses the PCM tap."
    var manualLyricsOffsetTitle: String = "Manual Offset"
    var manualLyricsOffsetEarlier: String = "0.5s earlier"
    var manualLyricsOffsetLater: String = "0.5s later"
    var manualLyricsOffsetReset: String = "Reset"
    // Bluetooth / Car Audio Boost
    var audioSettingsSectionTitle: String = "Audio & Bluetooth"
    var carAudioBoostLabel: String = "Car / BT Boost"
    var carAudioBoostTitle: String = "Bluetooth / Car Audio Boost"
    var carAudioBoostDesc: String = "Add clean +5 dB LoudnessEnhancer preamp boost for Bluetooth & car head units"
    // Public Backup & Permanently Deleted Songs
    var permanentDeleteNoticeFormat: String = "Permanently deleted \"%s\""
    var backupSectionTitle: String = "Backup & Deleted History"
    var backupSectionDesc: String = "Playlists and deleted song history auto-sync to Documents/EnbeesMusic/enbees_backup.json"
    var backupRestoreAction: String = "Import Backup JSON"
    var backupRestoreSuccessFormat: String = "Restored %d playlists & %d deleted-song rules"
    // Spotify-Style Smart Shuffle & Queue
    var shuffleModeNormal: String = "Normal"
    var shuffleModeRegular: String = "Shuffle"
    var shuffleModeSmart: String = "Smart Shuffle"
    var queueSheetTitle: String = "Playing Queue"
    var smartShuffleRecBadge: String = "Smart Pick"
    var smartShuffleSaveAction: String = "Save recommendation"
    var smartShuffleRejectAction: String = "Remove recommendation"
    var smartShuffleSavedBannerFormat: String = "Saved \"%s\" to your library & playlist"
    var smartShuffleRejectedBannerFormat: String = "Removed \"%s\" and tuned away from similar picks"
    // Not Interested
    var notInterestedAction: String = "Not Interested"
    var notInterestedBannerFormat: String = "Marked \"%s\" as not interested"
    // Taste Onboarding & Settings
    var tasteOnboardingTitle: String = "Tailor Your Music Taste"
    var tasteOnboardingSubtitle: String = "Pick favorite genres & artists to personalize your Online Discovery home and radio."
    var tasteGenresLabel: String = "Favorite Genres"
    var tasteArtistsLabel: String = "Favorite Artists"
    var tasteAddArtistPlaceholder: String = "Add an artist name..."
    var tasteSkipAction: String = "Skip for Now"
    var tasteSaveAction: String = "Save Preferences"
    var tasteSettingsTitle: String = "Music Taste & Discovery"
    var tasteSettingsDesc: String = "Choose favorite genres & artists for personalized discovery"
    var tasteEditAction: String = "Edit Taste"
    // 1-Tap Spotify & Discord
    var connectedAccountsSectionTitle: String = "Connected Accounts"
    var spotifyConnectTitle: String = "Spotify"
    var spotifyConnectDesc: String = "1-tap link to sync your top tracks & listen ad-free via Enbees"
    var spotifyConnectButton: String = "Connect Spotify"
    var spotifySyncNowButton: String = "Sync History"
    var spotifyDisconnectButton: String = "Disconnect"
    var spotifyConnectedFormat: String = "Connected as %s"
    var discordConnectTitle: String = "Discord"
    var discordConnectDesc: String = "1-tap link Discord & share live listening updates"
    var discordConnectButton: String = "Connect Discord"
    var discordAutoShareTitle: String = "Share Listening Status"
    var discordAutoShareDesc: String = "Automatically share what you play via Discord"
    var discordDisconnectButton: String = "Disconnect"
    // In-app update (download + install from Settings)
    var updateAvailableTitle: String = "Update available"
    var updateDownloadInstallButton: String = "Download & Install"
    var updateDownloadingLabel: String = "Downloading update"
    var updateReadyTitle: String = "Update ready to install"
    var updateInstallButton: String = "Install Now"
    var updateErrorTitle: String = "Update failed"
    // Artwork embed consent
    var artworkEmbedTitle: String = "Save artwork into the song file?"
    var artworkEmbedBodyFormat: String =
        "Artwork for \u201C%s\u201D was found. Android needs your " +
            "permission to embed it into the song file, so the cover " +
            "travels with the file and never needs searching again. " +
            "If you prefer not to, the artwork stays saved in Enbees " +
            "and shows every time this song opens."
    var artworkEmbedAllow: String = "Allow"
    var artworkEmbedKeepInApp: String = "Keep in Enbees only"
    var whatsNewTitle: String = "What\u2019s New..?"
    var whatsNewDone: String = "Got it"
    var lyricsNotInSyncTitle: String = "Lyrics not in sync?"
    var lyricsShiftHint: String =
        "Shift by 0.5 seconds until it matches the vocal, " +
            "then upload so everyone else benefits too."
    var lyricsUploadRevision: String = "Upload Revision"
    var lyricsSending: String = "Sending..."
    var lyricsSearchOnline: String = "Search Lyrics Online"
    var lyricsSearchOnlineSub: String = "Pick a lyrics candidate from the LRCLIB database"
    var lyricsImportLrc: String = "Import .lrc file"
    var lyricsImportLrcSub: String = "Use a local synced lyrics file"
    var lyricsEditPaste: String = "Edit / Paste Lyrics"
    var lyricsEditPasteSub: String = "LRC format or plain text"
    var lyricsUploadConfirmTitle: String = "Upload Lyrics Revision?"
    var lyricsUploadConfirmBody: String =
        "This song\u2019s lyrics with your timing shift are sent to the " +
            "Enbees lyrics server and immediately available to other " +
            "users as the \u201CRevisi Enbees Music\u201D option."
    var lyricsPublished: String =
        "Revision published. Other users can use it right away."
    var lyricsUploadFailedQueued: String =
        "Upload failed. Your revision stays on this phone and will " +
            "be uploaded again automatically."
    var lyricsUploadFailedLocal: String =
        "Upload failed. Your revision is saved locally, please try again."
    var lyricsUpload: String = "Upload"
    var done: String = "Done"
    var hideAction: String = "Hide"
    var showAllAction: String = "Show all"
    var useAction: String = "Use"
    var noAction: String = "No"
    var offLabel: String = "Off"
    var inactiveLabel: String = "Inactive"
    var variousArtists: String = "Various artists"
    var albumsCountFormat: String = "%d albums"
    var otherGenre: String = "Other"
    var resetSessionTimerDesc: String = "Reset session timer"
    var manageLibraryFoldersDesc: String = "Manage library folders"
    var clearSearchDesc: String = "Clear search"
    var importFlacWavDesc: String = "Import FLAC or WAV"
    var libraryFoldersTitle: String = "Library Folders"
    var libraryFoldersHint: String = "Tap the eye to show or hide. Hidden folders disappear from the library; files and playlists are untouched."
    var libraryFoldersEmpty: String = "No folders scanned yet."
    var folderHiddenSuffix: String = "hidden"
    var showFolderFormat: String = "Show folder %s"
    var hideFolderFormat: String = "Hide folder %s"
    var syncingLabel: String = "Syncing…"
    var resyncAction: String = "Resync"
    var powerSaverLyricsHint: String = "Power Saver is on — lyrics are not fetched automatically. Turn it off in Settings to show lyrics."
    var searchingLyricsForFormat: String = "Searching online lyrics for %s..."
    var preparingHiResStream: String = "Preparing high-quality audio stream..."
    var preparingOnlineHome: String = "Preparing online home..."
    var searchingAcrossPlatforms: String = "Searching songs across platforms..."
    var powerSaverHomeHint: String = "Power Saver is on — home is not loaded automatically. Tap the button below to load it, or turn it off in Settings."
    var preparingAudioStream: String = "Preparing audio stream..."
    var smartPlaylistsTitle: String = "Smart Playlists"
    var smartFilterLabel: String = "Smart"
    var playNamedFormat: String = "Play %s"
    var removeFromPlaylistDesc: String = "Remove from playlist"
    var settingsDevChannelTitle: String = "Development Channel"
    var settingsDevChannelSub: String = "Kitchen builds for testers"
    var widgetTapToOpen: String = "Tap to open"
    var deckLyricsLabel: String = "LYRICS"
    var deckNextTrackLabel: String = "NEXT TRACK"
    var deckQueueEndLabel: String = "End of queue"
    var deckVolumeLabel: String = "VOLUME"
    var deckMotto: String = "ENBEES · EVERY BIT IS A PROMISE"
    var repeatModeTitle: String = "Repeat Mode"
    var repeatAll: String = "Repeat All"
    var repeatOne: String = "Repeat One Song"
    var downloadForOffline: String = "Download for Offline"
    var downloadedReadyOffline: String = "Ready to play without data"
    var downloadSaveToDevice: String = "Save the audio file to your device"
    var lyricsToolsTitle: String = "Lyrics Tools & Sources"
    var lyricsToolsSubtitle: String = "YouLyPlus • LRCLIB • AI Sync • Edit"
    var lyricsShiftEarlierLabel: String = "−0.5s"
    var lyricsShiftLaterLabel: String = "+0.5s"
    var lyricsChooseOnline: String = "Choose Online Lyrics"
    var lyricsArtistFallback: String = "Artist"
    var lyricsSyncedLabel: String = "Synced (.lrc)"
    var lyricsPlainLabel: String = "Plain text"
    var lyricsSearchOnlineHint: String = "Enter a song title and artist name to search lyrics in the online LRCLIB database."
    var lyricsTitleArtistLabel: String = "Title / Artist"
    var lyricsShiftMaxError: String = "Maximum time shift is ±60 seconds."
    var lyricsShiftInputError: String = "Enter a number of seconds between 0.1 and 60, then tap − Shift or + Shift."
    var lyricsPublishedIssueFormat: String = "Revision published (submission #%d). Other users can use it right away."
    var lyricsEditorHint: String = "Shift all times once until the first vocal fits (maximum ±60 seconds); every line moves together, no need to edit one by one. Upload Revision sends it straight from the app to the Enbees lyrics server, no browser and no GitHub login; it appears for other users as soon as it is sent."
    var lyricsEditorPlaceholder: String = "[00:12.00] Enter song lyrics..."
    var lyricsShiftAllTitle: String = "Shift all lyric times (max ±60s)"
    var lyricsShiftTotalFormat: String = " — total %+.1fs"
    var lyricsSecondUnit: String = "s"
    var lyricsSecondsLabel: String = "Seconds"
    var lyricsSecondsPlaceholder: String = "e.g. 45"
    var lyricsShiftMinusAction: String = "− Shift"
    var lyricsShiftPlusAction: String = "+ Shift"
    var lyricsUploadNeedsSyncedError: String = "Upload needs synced LRC lyrics ([01:23.45] Lyric line); plain text is only saved locally."
    var lyricsSaveAction: String = "Save Lyrics"
    var lyricsUploadConfirmBodyFull: String = "The title, artist, duration, and these lyrics are sent straight from the app to the Enbees lyrics server, finished here with no browser and no GitHub login. The revision appears as the “Revisi Enbees Music” option and other users can use it right away."
    var sleepTimerOff: String = "Turn Off Timer"
    var sleepMinutesFormat: String = "%d Minutes"
    var eqHeadphoneProfileTitle: String = "Headphone Correction Profile"
    var eqBitPerfectCorrectionBypass: String = "Bit-Perfect active, correction bypassed"
    var eqSearchHeadphoneHint: String = "Search your headphone/TWS model"
    var eqHeadphoneActiveFormat: String = "Active: %s"
    var eqHeadphoneInactiveFormat: String = "Inactive: %s"
    var eqSearchHeadphoneDesc: String = "Search headphone / TWS model"
    var eqHeadphoneModelLabel: String = "Headphone / TWS model"
    var eqCloseModelSearchDesc: String = "Close model search"
    var eqDetectedFormat: String = "Detected: %s (%s)"
    var eqDetectedLabelFormat: String = "Detected: %s"
    var eqAutoEqExactFormat: String = "Matching AutoEq profile: %s"
    var eqAutoEqNearestFormat: String = "This model is not in the AutoEq database. Nearest: %s (an estimate, not an exact correction for your model)"
    var eqSearchingModel: String = "Searching models…"
    var eqNoAutoEqResults: String = "No results. Models that are not in the AutoEq database will not appear."
    var eqBitPerfectCrossfeedBypass: String = "Bit-Perfect active, crossfeed bypassed"
    var eqCrossfeedDesc: String = "Left and right blend like speakers"
    var eqCrossfeedStrength: String = "Crossfeed Strength"
    var eqPresetsTitle: String = "Presets"
    var eqDeletePresetDesc: String = "Delete preset"
    var eqMorePresetsFormat: String = "+%d more presets"
    var headphoneCorrectionFailedFormat: String = "Correction profile %s could not be loaded, try again"
    var headphoneCorrectionActiveFormat: String = "Headphone correction active: %s"
    var lyricsRevisionApplied: String = "Lyrics revision applied to this song"
    var driverUsbExclusive: String = "USB Exclusive"
    var driverHiResOutput: String = "Hi-Res Output"
    var sampleFollowTrack: String = "Follow Track"
    var sampleAutomatic: String = "Automatic"
    var activeBitDepthLabel: String = "Active Bit Depth"
    var editTagsHint: String = "Update title, artist, or album tags for better library organization and accurate online lyrics matching."
    var trackTitleLabel: String = "Title"
    var trackArtistLabel: String = "Artist"
    var trackAlbumLabel: String = "Album"
    var unknownArtistLabel: String = "Unknown Artist"
    var unablePlayTrackFormat: String = "Unable to play track: %s"
    var unexpectedError: String = "Unexpected error"
    var listeningDurationFormat: String = "Listening duration: %s (%d min limit)."
    var earRestHint: String = "Resting your ears helps preserve sensitivity for subtle Hi-Res audio details."
}

val LocalAppStrings = staticCompositionLocalOf { englishStrings() }

fun stringsFor(language: AppLanguage): AppStrings = when (language) {
    AppLanguage.ENGLISH -> englishStrings()
    AppLanguage.INDONESIAN -> indonesianStrings()
    AppLanguage.JAPANESE -> japaneseStrings()
    AppLanguage.KOREAN -> koreanStrings()
    AppLanguage.SPANISH -> spanishStrings()
    AppLanguage.GERMAN -> germanStrings()
}

data class ThemeDisplayInfo(
    val title: String,
    val subtitle: String,
    val isDarkLabel: String
)

fun themeDisplayInfo(
    theme: com.example.ui.theme.AppThemeOption,
    language: AppLanguage
): ThemeDisplayInfo {
    val isEn = language != AppLanguage.INDONESIAN
    val darkTag = if (isEn) "Dark" else "Gelap"
    val lightTag = if (isEn) "Light" else "Terang"
    return when (theme) {
        com.example.ui.theme.AppThemeOption.ENBEES_SIGNATURE -> ThemeDisplayInfo(
            title = "Enbees Signature",
            subtitle = if (isEn) "Vinyl-black glass, champagne gold rings & bold type" else "Kaca hitam vinyl, cincin emas sampanye & huruf tegas",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.ROYAL_MANUSCRIPT -> ThemeDisplayInfo(
            title = if (isEn) "Royal Manuscript" else "Naskah Kerajaan",
            subtitle = if (isEn) "Aged parchment, burgundy ink & gilded double frame" else "Perkamen tua, tinta burgundy & bingkai emas ganda",
            isDarkLabel = lightTag
        )
        com.example.ui.theme.AppThemeOption.CYBERPUNK_NEON -> ThemeDisplayInfo(
            title = "Cyberpunk Neon",
            subtitle = if (isEn) "Black violet, cyan-magenta neon grid & scanlines" else "Hitam ungu, grid neon cyan-magenta & scanline",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.PREAMP_RACK -> ThemeDisplayInfo(
            title = "Preamp Rack",
            subtitle = if (isEn) "Brushed metal panel, green LCD & VU meter" else "Panel metal gelap, LCD hijau & VU meter",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.SYNTHWAVE -> ThemeDisplayInfo(
            title = "Synthwave",
            subtitle = if (isEn) "Striped retro sun over a pink-orange horizon grid" else "Matahari retro bergaris di atas grid horizon pink-oranye",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.KASET_WALKMAN -> ThemeDisplayInfo(
            title = "Kaset Walkman",
            subtitle = if (isEn) "Cream plastic, orange stripes & cassette reels" else "Plastik krem, strip oranye & roda kaset",
            isDarkLabel = lightTag
        )
        com.example.ui.theme.AppThemeOption.PUTIH_BERSIH -> ThemeDisplayInfo(
            title = if (isEn) "Clean White" else "Putih Bersih",
            subtitle = if (isEn) "Super simple white, soft gray & one gold accent" else "Putih super simpel, abu lembut & satu aksen emas",
            isDarkLabel = lightTag
        )
        com.example.ui.theme.AppThemeOption.HITAM_OLED -> ThemeDisplayInfo(
            title = if (isEn) "OLED Black" else "Hitam OLED",
            subtitle = if (isEn) "Pure black, white text & one amber accent" else "Hitam pekat, teks putih & satu aksen amber",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.TOKYO_SIGNAL -> ThemeDisplayInfo(
            title = "Tokyo Signal",
            subtitle = if (isEn) "Japanese editorial: cream paper, black ink, signal green & mono labels" else "Editorial jejepangan: kertas krem, tinta hitam, hijau signal & label mono",
            isDarkLabel = lightTag
        )
        com.example.ui.theme.AppThemeOption.BIRU_ABU_LEMBUT -> ThemeDisplayInfo(
            title = if (isEn) "Soft Blue Gray" else "Biru Abu Lembut",
            subtitle = if (isEn) "Calm blue-gray rules, clean & quiet" else "Garis biru-abu tenang, bersih & kalem",
            isDarkLabel = lightTag
        )
        com.example.ui.theme.AppThemeOption.MONOKROM -> ThemeDisplayInfo(
            title = if (isEn) "Monochrome" else "Monokrom",
            subtitle = if (isEn) "Black and white only, bold bars & type" else "Hitam putih saja, bar tebal & huruf tegas",
            isDarkLabel = lightTag
        )
        com.example.ui.theme.AppThemeOption.NIGHT_DRIVE -> ThemeDisplayInfo(
            title = "Night Drive",
            subtitle = if (isEn) "Deep navy night, amber dashboard glow & road dashes" else "Malam navy pekat, pijar dashboard amber & marka jalan",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.SENJA_GURUN -> ThemeDisplayInfo(
            title = if (isEn) "Desert Dusk" else "Senja Gurun",
            subtitle = if (isEn) "Terracotta sand, big low sun & horizon stripes" else "Pasir terakota, matahari besar rendah & strip horizon",
            isDarkLabel = lightTag
        )
        com.example.ui.theme.AppThemeOption.SAKURA_KYOTO -> ThemeDisplayInfo(
            title = "Sakura Kyoto",
            subtitle = if (isEn) "Pale pink, falling petals & thin ink lines" else "Pink pucat, kelopak jatuh & garis tinta tipis",
            isDarkLabel = lightTag
        )
        com.example.ui.theme.AppThemeOption.DEEP_SPACE -> ThemeDisplayInfo(
            title = "Deep Space",
            subtitle = if (isEn) "Very dark indigo, stars & planet orbit rings" else "Indigo sangat gelap, bintang & cincin orbit planet",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.TAMAN_BOTANI -> ThemeDisplayInfo(
            title = if (isEn) "Botanical Garden" else "Taman Botani",
            subtitle = if (isEn) "Light sage, leaves & curving stems" else "Sage terang, daun & batang melengkung",
            isDarkLabel = lightTag
        )
        com.example.ui.theme.AppThemeOption.CHRONOGRAPH -> ThemeDisplayInfo(
            title = "Chronograph",
            subtitle = if (isEn) "Olive dial, watch ticks & subdial" else "Dial zaitun, tick jam & subdial",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.LACQUER_GIOK -> ThemeDisplayInfo(
            title = if (isEn) "Jade Lacquer" else "Lacquer Giok",
            subtitle = if (isEn) "Dark green lacquer, gold bamboo & cloud arcs" else "Lacquer hijau gelap, bambu emas & lengkung awan",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.KEDAI_KOPI -> ThemeDisplayInfo(
            title = if (isEn) "Coffee House" else "Kedai Kopi",
            subtitle = if (isEn) "Warm cafe brown, steam curls & chalk warmth" else "Cokelat kedai hangat, uap melengkung & nuansa kapur",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.TOKO_VINYL -> ThemeDisplayInfo(
            title = if (isEn) "Vinyl Store" else "Toko Vinyl",
            subtitle = if (isEn) "Warm wood shelves, record spines & a disc" else "Rak kayu hangat, punggung piringan & satu disc",
            isDarkLabel = lightTag
        )
    }
}