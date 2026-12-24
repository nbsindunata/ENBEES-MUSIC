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

data class AppStrings(
    val appName: String,
    // Navigation
    val navLibrary: String,
    val navPlaylists: String,
    val navEqualizer: String,
    val navInsights: String,
    val navSettings: String,
    // Common
    val save: String,
    val cancel: String,
    val close: String,
    val play: String,
    val pause: String,
    val next: String,
    val previous: String,
    val back: String,
    val undo: String,
    val songsCountFormat: String,
    // Library
    val librarySubtitleFormat: String,
    val searchPlaceholder: String,
    val importAction: String,
    val prioritizeHiRes: String,
    val tabAll: String,
    val tabHiRes: String,
    val tabAlbums: String,
    val tabArtists: String,
    val tabFolders: String,
    val permissionTitle: String,
    val permissionDesc: String,
    val grantAudioAccess: String,
    val chooseFileManually: String,
    val emptyLibraryTitle: String,
    val emptyLibraryDesc: String,
    val importFlacWav: String,
    val rescan: String,
    val addToPlaylist: String,
    val audioTechDetails: String,
    val editTrackInfo: String,
    val removeFromList: String,
    val confirmRemoveTitle: String,
    val confirmRemoveBodyFormat: String,
    val sortLabel: String,
    val sortQualityDesc: String,
    val sortTitleAsc: String,
    val sortTitleDesc: String,
    val sortArtistAsc: String,
    val sortAlbumAsc: String,
    val sortRecentDesc: String,
    val sortDurationDesc: String,
    val sortMostPlayedDesc: String,
    // Online Stream
    val modeLocalLibrary: String,
    val modeOnlineStream: String,
    val onlineSearchPlaceholder: String,
    val onlineSearchAction: String,
    val onlineEmptyHint: String,
    val onlineTrendingLabel: String,
    val onlineTracksResultsLabel: String,
    val onlinePlaylistSuggestions: String,
    val onlinePlayAll: String,
    val onlinePlaylistEmpty: String,
    val onlineRetry: String,
    val savePlaylistAction: String,
    val playlistSavedFormat: String,
    val autoPlaySimilarHint: String,
    val selfHealingStreamHint: String,
    val smartShuffleLabel: String = "Smart Shuffle",
    val downloadOffline: String = "Download",
    val downloadedOffline: String = "Saved Offline",
    val downloadingProgressFormat: String = "Downloading %d%%",
    val downloadCompleteFormat: String = "Saved to Music/Enbees Music: %s",
    val downloadFailedFormat: String = "Download failed: %s",
    // Playlists
    val playlistsTitle: String,
    val playlistsSubtitle: String,
    val customPlaylistsHeading: String,
    val createAction: String,
    val noCustomPlaylistTitle: String,
    val noCustomPlaylistDesc: String,
    val newPlaylistTitle: String,
    val playlistNameLabel: String,
    val emptyPlaylistTitle: String,
    val emptyPlaylistDesc: String,
    val smartLongestTitle: String,
    val smartLongestSub: String,
    val smartHiResTitle: String,
    val smartHiResSub: String,
    val smartFavoritesTitle: String,
    val smartFavoritesSub: String,
    val smartMostPlayedTitle: String,
    val smartMostPlayedSub: String,
    val smartRecentTitle: String,
    val smartRecentSub: String,
    val smartHistory100Title: String,
    val smartHistory100Sub: String,
    val smartLikedOnlineTitle: String,
    val smartLikedOnlineSub: String,
    // Equalizer
    val eqTitle: String,
    val eqBitPerfectActive: String,
    val eqConnectedFormat: String,
    val eqReadyHint: String,
    val bitPerfectTitle: String,
    val bitPerfectDesc: String,
    val eqCurveTitle: String,
    val eqCustomSlotsTitle: String,
    val eqCustomSlotsDesc: String,
    val eqAddPreset: String,
    val eqGeneralPresetsTitle: String,
    val eqAnalogEffectsTitle: String,
    val eqSaveDialogTitle: String,
    val eqSaveDialogLabel: String,
    // Insights
    val insightsTitle: String,
    val insightsSubtitle: String,
    val activeSessionNow: String,
    val todayLabel: String,
    val totalLibraryLabel: String,
    val reminderTitle: String,
    val reminderActiveFormat: String,
    val reminderOff: String,
    val reminderOffOption: String,
    val dailyActivityTitle: String,
    val longestPlayedHeading: String,
    val longestPlayedEmpty: String,
    val playsCountFormat: String,
    // Now Playing & Lyrics
    val lyricsAvailable: String,
    val sleepTimer: String,
    val lyricsNone: String,
    val lyricsSourceFormat: String,
    val lyricsEmptyTitle: String,
    val lyricsEmptyDesc: String,
    val fetchOnlineLyrics: String,
    val manualLyricsButton: String,
    val autoFetchingLyricsHint: String,
    // Settings & Native Google Sign-In
    val settingsTitle: String,
    val settingsSubtitle: String,
    val appearanceSectionTitle: String,
    val darkThemeTitle: String,
    val darkThemeDesc: String,
    val hiResSortTitle: String,
    val hiResSortDesc: String,
    val autoFetchLyricsTitle: String,
    val autoFetchLyricsDesc: String,
    val languageSectionTitle: String,
    val languageSectionDesc: String,
    val firstLaunchLangTitle: String,
    val firstLaunchLangSubtitle: String,
    val googleSignInTitle: String,
    val googleSignInSubtitle: String,
    val googleSignInButton: String,
    val googleSignedInActive: String,
    val googleSignOutButton: String,
    val updateSectionTitle: String,
    val updateSectionDesc: String,
    val currentVersionLabel: String,
    val updateChannelLabel: String,
    val channelStable: String,
    val channelBeta: String,
    val autoCheckUpdatesTitle: String,
    val autoCheckUpdatesDesc: String,
    val lastCheckedLabel: String,
    val neverChecked: String,
    val checkUpdatesButton: String,
    val checkingUpdatesLabel: String,
    val upToDateTitle: String,
    val upToDateDesc: String,
    val changelogButton: String,
    val changelogTitle: String,
    val changelogBody: String,
    // Dramatic Tribute from Enbees
    val enbeesTributeEyebrow: String,
    val enbeesTributeHeadline: String,
    val enbeesTributeParagraph1: String,
    val enbeesTributeParagraph2: String,
    val enbeesTributeClosing: String,
    val enbeesSignature: String,
    val enbeesPledgeBadge: String,
    // Online Search Filters
    val filterAll: String = "All",
    val filterTracksOnly: String = "Tracks",
    val filterPlaylistsOnly: String = "Playlists",
    val filterHiResLossless: String = "Hi-Res / Lossless",
    val filterDownloaded: String = "Downloaded",
    val resetFilterAction: String = "Reset Filter",
    val noFilteredResultsHint: String = "No results match the selected filter.",
    val loadTrendingOnlineAction: String = "Load Trending Songs",
    // Online home (discovery) merged with search
    val onlineHomeTitle: String = "Online Home",
    val onlineHomeSubtitle: String = "Featured, trending and playlists — tap search to find anything",
    val onlineFeaturedLabel: String = "Featured",
    val onlineQuickPicksLabel: String = "Quick picks",
    // Power & Data Saver + AI Optimizer
    val powerDataSectionTitle: String = "Battery & Data Optimization",
    val powerDataSaverTitle: String = "Power & Data Saver",
    val powerDataSaverDesc: String = "Only use mobile data during search, streaming & downloads. Stop idle background work.",
    val optimizeWithAiButton: String = "Optimize with AI",
    val optimizingWithAiLabel: String = "Analyzing battery & data usage...",
    val aiOptimizationDoneBanner: String = "AI power & data profile applied",
    // AI Lyrics Timing Re-Sync
    val aiSyncLyricsAction: String = "AI Resync",
    val aiSyncingLyricsHint: String = "Syncing lyric timing with AI...",
    val aiSyncAutoCalibrate: String = "Auto Calibrate Timing",
    val aiSyncTooEarly: String = "Lyrics Appear Too Early",
    val aiSyncTooLate: String = "Lyrics Appear Too Late",
    val lyricsShiftedEarlierFormat: String = "Lyrics shifted %.1fs earlier",
    val lyricsShiftedLaterFormat: String = "Lyrics shifted +%.1fs later",
    val aiSyncCompleteMsg: String = "Lyric timing synchronized with AI",
    // Bluetooth / Car Audio Boost
    val audioSettingsSectionTitle: String = "Audio & Bluetooth",
    val carAudioBoostLabel: String = "Car / BT Boost",
    val carAudioBoostTitle: String = "Bluetooth / Car Audio Boost",
    val carAudioBoostDesc: String = "Add clean +5 dB LoudnessEnhancer preamp boost for Bluetooth & car head units",
    // Public Backup & Permanently Deleted Songs
    val permanentDeleteNoticeFormat: String = "Permanently deleted \"%s\"",
    val backupSectionTitle: String = "Backup & Deleted History",
    val backupSectionDesc: String = "Playlists and deleted song history auto-sync to Documents/EnbeesMusic/enbees_backup.json",
    val backupRestoreAction: String = "Import Backup JSON",
    val backupRestoreSuccessFormat: String = "Restored %d playlists & %d deleted-song rules",
    // Spotify-Style Smart Shuffle & Queue
    val shuffleModeNormal: String = "Normal",
    val shuffleModeRegular: String = "Shuffle",
    val shuffleModeSmart: String = "Smart Shuffle",
    val queueSheetTitle: String = "Playing Queue",
    val smartShuffleRecBadge: String = "Smart Pick",
    val smartShuffleSaveAction: String = "Save recommendation",
    val smartShuffleRejectAction: String = "Remove recommendation",
    val smartShuffleSavedBannerFormat: String = "Saved \"%s\" to your library & playlist",
    val smartShuffleRejectedBannerFormat: String = "Removed \"%s\" and tuned away from similar picks",
    // Not Interested
    val notInterestedAction: String = "Not Interested",
    val notInterestedBannerFormat: String = "Marked \"%s\" as not interested",
    // Taste Onboarding & Settings
    val tasteOnboardingTitle: String = "Tailor Your Music Taste",
    val tasteOnboardingSubtitle: String = "Pick favorite genres & artists to personalize your Online Discovery home and radio.",
    val tasteGenresLabel: String = "Favorite Genres",
    val tasteArtistsLabel: String = "Favorite Artists",
    val tasteAddArtistPlaceholder: String = "Add an artist name...",
    val tasteSkipAction: String = "Skip for Now",
    val tasteSaveAction: String = "Save Preferences",
    val tasteSettingsTitle: String = "Music Taste & Discovery",
    val tasteSettingsDesc: String = "Choose favorite genres & artists for personalized discovery",
    val tasteEditAction: String = "Edit Taste",
    // 1-Tap Spotify & Discord
    val connectedAccountsSectionTitle: String = "Connected Accounts",
    val spotifyConnectTitle: String = "Spotify",
    val spotifyConnectDesc: String = "1-tap link to sync your top tracks & listen ad-free via Enbees",
    val spotifyConnectButton: String = "Connect Spotify",
    val spotifySyncNowButton: String = "Sync History",
    val spotifyDisconnectButton: String = "Disconnect",
    val spotifyConnectedFormat: String = "Connected as %s",
    val discordConnectTitle: String = "Discord",
    val discordConnectDesc: String = "1-tap link Discord & share live listening updates",
    val discordConnectButton: String = "Connect Discord",
    val discordAutoShareTitle: String = "Share Listening Status",
    val discordAutoShareDesc: String = "Automatically share what you play via Discord",
    val discordDisconnectButton: String = "Disconnect",
    // In-app update (download + install from Settings)
    val updateAvailableTitle: String = "Update available",
    val updateDownloadInstallButton: String = "Download & Install",
    val updateDownloadingLabel: String = "Downloading update",
    val updateReadyTitle: String = "Update ready to install",
    val updateInstallButton: String = "Install Now",
    val updateErrorTitle: String = "Update failed"
)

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
        com.example.ui.theme.AppThemeOption.ESPRESSO_GOLD -> ThemeDisplayInfo(
            title = "Espresso & Champagne",
            subtitle = if (isEn) "Deep walnut with warm #D4AF37 gold accents" else "Coklat espresso pekat dengan aksen emas hangat",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.ROSEWOOD_QUARTZ -> ThemeDisplayInfo(
            title = "Rosewood Quartz",
            subtitle = if (isEn) "Airy porcelain blush with soft rose sheen" else "Porcelain cerah dengan sentuhan mawar lembut",
            isDarkLabel = lightTag
        )
        com.example.ui.theme.AppThemeOption.VELVET_BURGUNDY -> ThemeDisplayInfo(
            title = "Velvet Burgundy",
            subtitle = if (isEn) "Deep plum velvet & poised rose-gold glow" else "Beludru anggur malam berpadu kilau emas mawar",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.IVORY_CHAMPAGNE -> ThemeDisplayInfo(
            title = "Ivory Champagne",
            subtitle = if (isEn) "Warm parchment & executive antique brass" else "Kertas gading rapi dengan perunggu klasik",
            isDarkLabel = lightTag
        )
        com.example.ui.theme.AppThemeOption.OBSIDIAN_FORGE -> ThemeDisplayInfo(
            title = "Obsidian Forge",
            subtitle = if (isEn) "Raw matte carbon steel with forged copper" else "Baja karbon matte dengan bara tembaga tegas",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.MIDNIGHT_SAPPHIRE -> ThemeDisplayInfo(
            title = "Midnight Sapphire",
            subtitle = if (isEn) "Tailored deep navy & brushed champagne brass" else "Biru safir malam dengan aksen emas terukur",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.CRIMSON_ONYX -> ThemeDisplayInfo(
            title = "Crimson Onyx",
            subtitle = if (isEn) "Pure volcanic black & sharp ruby contrast" else "Oniks hitam pekat dengan kontras rubi berani",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.CHRONOGRAPH_OLIVE -> ThemeDisplayInfo(
            title = "Chronograph Olive",
            subtitle = if (isEn) "Heritage olive slate & precision brass dial" else "Zaitun klasik presisi dengan kuningan halus",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.PEARL_SAGE -> ThemeDisplayInfo(
            title = "Pearl Sage",
            subtitle = if (isEn) "Tranquil alabaster with fine botanical sage" else "Alabaster tenang berpadu hijau sage halus",
            isDarkLabel = lightTag
        )
        com.example.ui.theme.AppThemeOption.IMPERIAL_JADE -> ThemeDisplayInfo(
            title = "Imperial Jade",
            subtitle = if (isEn) "Deep emerald night & luminous jade highlight" else "Zamrud malam mendalam dengan bias emas giok",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.OBSIDIAN_GOLD -> ThemeDisplayInfo(
            title = "Studio Turntable Gold",
            subtitle = if (isEn) "Pure #050506 obsidian studio & brushed champagne gold" else "Obsidian studio #050506 murni berpadu emas sampanye",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.AMETHYST_NOIR -> ThemeDisplayInfo(
            title = "Amethyst Noir",
            subtitle = if (isEn) "Velvet midnight violet with royal amethyst sheen" else "Ungu malam pekat berpadu kilau kecubung elegan",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.OCEANIC_TEAL -> ThemeDisplayInfo(
            title = "Oceanic Teal",
            subtitle = if (isEn) "Abyssal deep sea with luminous cyan resonance" else "Laut dalam gelap berpadu resonansi pirus cerah",
            isDarkLabel = darkTag
        )
        com.example.ui.theme.AppThemeOption.SUNSET_TERRACOTTA -> ThemeDisplayInfo(
            title = "Sunset Terracotta",
            subtitle = if (isEn) "Warm sunlit travertine & artisanal burnt clay" else "Travertine hangat berpadu aksen terakota senja",
            isDarkLabel = lightTag
        )
        com.example.ui.theme.AppThemeOption.ARCTIC_PLATINUM -> ThemeDisplayInfo(
            title = "Arctic Platinum",
            subtitle = if (isEn) "Crisp Nordic porcelain & precision cobalt steel" else "Porselen bersih sejuk dengan baja kobalt presisi",
            isDarkLabel = lightTag
        )
        com.example.ui.theme.AppThemeOption.HONEY_AMBER -> ThemeDisplayInfo(
            title = "Honey Amber",
            subtitle = if (isEn) "Sunlit vellum & burnished golden amber warmth" else "Kertas hangat cerah dengan kilau madu ambar",
            isDarkLabel = lightTag
        )
    }
}
