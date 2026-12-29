package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext

private val Context.enbeesDataStore: DataStore<Preferences> by preferencesDataStore(name = "enbees_settings")

// Secrets only (Spotify/Discord access + refresh tokens, Discord webhook URL).
// This file (files/datastore/enbees_tokens.preferences_pb) is excluded from
// cloud backup and device transfer in backup_rules.xml /
// data_extraction_rules.xml, while enbees_settings stays backed up.
private val Context.enbeesTokensDataStore: DataStore<Preferences> by preferencesDataStore(name = "enbees_tokens")

data class UserAudioPreferences(
    val darkTheme: Boolean = true,
    val selectedThemeId: String = "ENBEES_SIGNATURE",
    // Custom photo wallpaper slots: 0 = none, otherwise the copy-time
    // version stamp of the photo in internal storage (see CustomWallpaper).
    val customThemeWallpaperVersion: Long = 0L,
    val customPlayerWallpaperVersion: Long = 0L,
    // Library folders hidden by the user (folder keys, see
    // libraryFolderKeyForTrack). Hidden only from library lists;
    // files, playlists and favorites are untouched.
    val hiddenLibraryFolders: Set<String> = emptySet(),
    // Home-screen widget background: "THEME" follows the app theme,
    // "ARTWORK" uses the playing track artwork, blurred.
    val widgetBackgroundMode: String = "THEME",
    val eqEnabled: Boolean = true,
    val bitPerfectMode: Boolean = false,
    val activePresetName: String = "Warm Walnut",
    val customBandGainsCsv: String = "1.5,0.8,0.0,1.2,2.0",
    val bassBoostStrength: Int = 250,
    val virtualizerStrength: Int = 180,
    val preAmpDb: Float = 0f,
    val reminderMinutes: Int = 60,
    val autoSyncOnLaunch: Boolean = true,
    val prioritizeHiResSort: Boolean = true,
    val librarySortOption: String = "QUALITY_DESC",
    val autoFetchLyrics: Boolean = true,
    val appLanguageCode: String = "en",
    val hasSelectedInitialLanguage: Boolean = false,
    val smartShuffleEnabled: Boolean = true,
    val updateChannel: String = "stable",
    val autoCheckUpdates: Boolean = true,
    val lastUpdateCheckMs: Long = 0L,
    val powerDataSaverEnabled: Boolean = false,
    val aiOptimizationSummary: String = "",
    val carAudioBoostEnabled: Boolean = false,
    val hasRestoredBackupOnInstall: Boolean = false,
    val playerLayoutStyle: String = "ENBEES_SIGNATURE",
    val audioOutputDriver: String = "AAUDIO",
    val outputSampleRateMode: String = "AUTO",
    val float32PcmEnabled: Boolean = true,
    val aodEnabled: Boolean = false,
    val aodStyle: String = "VINYL_SILHOUETTE",
    val surroundMode: String = "OFF",
    val spatialAudioMode: String = "OFF",
    val crossfeedEnabled: Boolean = true,
    val crossfeedStrength: Float = 0.22f,
    val headphoneModel: String = "",
    val headphoneCorrectionEnabled: Boolean = false,
    val headphoneGainsCsv: String = "",
    val headphoneSourcePath: String = "",
    val headphoneSuggestionDismissedFor: String = "",
    // Music Taste & Dislikes
    val hasCompletedTasteOnboarding: Boolean = false,
    val favoriteGenresCsv: String = "",
    val favoriteArtistsCsv: String = "",
    val dislikedTrackIdsCsv: String = "",
    val dislikedIdentityKeysCsv: String = "",
    // Spotify 1-Tap OAuth & Taste Sync
    val spotifyAccessToken: String = "",
    val spotifyRefreshToken: String = "",
    val spotifyExpiresAtMs: Long = 0L,
    val spotifyDisplayName: String = "",
    val spotifyTopArtistsCsv: String = "",
    val spotifyTopTracksJson: String = "",
    // Discord 1-Tap OAuth + Webhook
    val discordAccessToken: String = "",
    val discordRefreshToken: String = "",
    val discordUsername: String = "",
    val discordWebhookUrl: String = "",
    val discordAutoShareEnabled: Boolean = true,
    val discordListeningStatsJson: String = "",
    val isLoaded: Boolean = false
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val SELECTED_THEME_ID = stringPreferencesKey("selected_theme_id")
        val CUSTOM_THEME_WALLPAPER_VERSION = longPreferencesKey("custom_theme_wallpaper_version")
        val CUSTOM_PLAYER_WALLPAPER_VERSION = longPreferencesKey("custom_player_wallpaper_version")
        val HIDDEN_LIBRARY_FOLDERS = stringSetPreferencesKey("hidden_library_folders")
        val WIDGET_BACKGROUND_MODE = stringPreferencesKey("widget_background_mode")
        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val BIT_PERFECT_MODE = booleanPreferencesKey("bit_perfect_mode")
        val ACTIVE_PRESET_NAME = stringPreferencesKey("active_preset_name")
        val CUSTOM_BAND_GAINS_CSV = stringPreferencesKey("custom_band_gains_csv")
        val BASS_BOOST_STRENGTH = intPreferencesKey("bass_boost_strength")
        val VIRTUALIZER_STRENGTH = intPreferencesKey("virtualizer_strength")
        val PRE_AMP_DB = floatPreferencesKey("pre_amp_db")
        val REMINDER_MINUTES = intPreferencesKey("reminder_minutes")
        val AUTO_SYNC_ON_LAUNCH = booleanPreferencesKey("auto_sync_on_launch")
        val PRIORITIZE_HIRES_SORT = booleanPreferencesKey("prioritize_hires_sort")
        val LIBRARY_SORT_OPTION = stringPreferencesKey("library_sort_option")
        val AUTO_FETCH_LYRICS = booleanPreferencesKey("auto_fetch_lyrics")
        val APP_LANGUAGE_CODE = stringPreferencesKey("app_language_code")
        val HAS_SELECTED_INITIAL_LANGUAGE = booleanPreferencesKey("has_selected_initial_language")
        val SMART_SHUFFLE_ENABLED = booleanPreferencesKey("smart_shuffle_enabled")
        val UPDATE_CHANNEL = stringPreferencesKey("update_channel")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_ms")
        val POWER_DATA_SAVER_ENABLED = booleanPreferencesKey("power_data_saver_enabled")
        val AI_OPTIMIZATION_SUMMARY = stringPreferencesKey("ai_optimization_summary")
        val CAR_AUDIO_BOOST_ENABLED = booleanPreferencesKey("car_audio_boost_enabled")
        val HAS_RESTORED_BACKUP_ON_INSTALL = booleanPreferencesKey("has_restored_backup_on_install")
        val PLAYER_LAYOUT_STYLE = stringPreferencesKey("player_layout_style")
        val AUDIO_OUTPUT_DRIVER = stringPreferencesKey("audio_output_driver")
        val OUTPUT_SAMPLE_RATE_MODE = stringPreferencesKey("output_sample_rate_mode")
        val FLOAT32_PCM_ENABLED = booleanPreferencesKey("float32_pcm_enabled")
        val AOD_ENABLED = booleanPreferencesKey("aod_enabled")
        val AOD_STYLE = stringPreferencesKey("aod_style")
        val SURROUND_MODE = stringPreferencesKey("surround_mode")
        val SPATIAL_AUDIO_MODE = stringPreferencesKey("spatial_audio_mode")
        val CROSSFEED_ENABLED = booleanPreferencesKey("crossfeed_enabled")
        val CROSSFEED_STRENGTH = floatPreferencesKey("crossfeed_strength")
        val HEADPHONE_MODEL = stringPreferencesKey("headphone_model")
        val HEADPHONE_CORRECTION_ENABLED = booleanPreferencesKey("headphone_correction_enabled")
        val HEADPHONE_GAINS_CSV = stringPreferencesKey("headphone_gains_csv")
        val HEADPHONE_SOURCE_PATH = stringPreferencesKey("headphone_source_path")
        val HEADPHONE_SUGGESTION_DISMISSED_FOR =
            stringPreferencesKey("headphone_suggestion_dismissed_for")
        val HAS_COMPLETED_TASTE_ONBOARDING = booleanPreferencesKey("has_completed_taste_onboarding")
        val FAVORITE_GENRES_CSV = stringPreferencesKey("favorite_genres_csv")
        val FAVORITE_ARTISTS_CSV = stringPreferencesKey("favorite_artists_csv")
        val DISLIKED_TRACK_IDS_CSV = stringPreferencesKey("disliked_track_ids_csv")
        val DISLIKED_IDENTITY_KEYS_CSV = stringPreferencesKey("disliked_identity_keys_csv")
        val SPOTIFY_ACCESS_TOKEN = stringPreferencesKey("spotify_access_token")
        val SPOTIFY_REFRESH_TOKEN = stringPreferencesKey("spotify_refresh_token")
        val SPOTIFY_EXPIRES_AT_MS = longPreferencesKey("spotify_expires_at_ms")
        val SPOTIFY_DISPLAY_NAME = stringPreferencesKey("spotify_display_name")
        val SPOTIFY_TOP_ARTISTS_CSV = stringPreferencesKey("spotify_top_artists_csv")
        val SPOTIFY_TOP_TRACKS_JSON = stringPreferencesKey("spotify_top_tracks_json")
        val DISCORD_ACCESS_TOKEN = stringPreferencesKey("discord_access_token")
        val DISCORD_REFRESH_TOKEN = stringPreferencesKey("discord_refresh_token")
        val DISCORD_USERNAME = stringPreferencesKey("discord_username")
        val DISCORD_WEBHOOK_URL = stringPreferencesKey("discord_webhook_url")
        val DISCORD_AUTO_SHARE_ENABLED = booleanPreferencesKey("discord_auto_share_enabled")
        val DISCORD_LISTENING_STATS_JSON = stringPreferencesKey("discord_listening_stats_json")
        // Token-store only: set once legacy secrets have been moved out of
        // enbees_settings, so a later restore/clear can never resurrect them.
        val TOKENS_MIGRATED_FROM_SETTINGS = booleanPreferencesKey("tokens_migrated_from_settings_v1")
    }

    private val startupPrefs by lazy {
        context.applicationContext.getSharedPreferences(STARTUP_CACHE_PREFS, Context.MODE_PRIVATE)
    }

    fun readCachedStartupPreferences(): UserAudioPreferences {
        val hasTheme = startupPrefs.contains(CACHE_KEY_SELECTED_THEME_ID)
        val cachedDark = startupPrefs.getBoolean(CACHE_KEY_DARK_THEME, true)
        val cachedThemeId = startupPrefs.getString(CACHE_KEY_SELECTED_THEME_ID, null)
            ?: if (cachedDark) "ENBEES_SIGNATURE" else "ROYAL_MANUSCRIPT"
        val resolvedTheme = com.example.ui.theme.AppThemeOption.fromKey(cachedThemeId, cachedDark)
        val cachedLang = startupPrefs.getString(CACHE_KEY_APP_LANGUAGE_CODE, null) ?: "en"
        val cachedHasSelectedLang = startupPrefs.getBoolean(CACHE_KEY_HAS_SELECTED_LANG, false)
        val cachedHasTaste = startupPrefs.getBoolean(CACHE_KEY_HAS_TASTE_ONBOARDING, false)
        val cachedLayout = startupPrefs.getString(CACHE_KEY_PLAYER_LAYOUT, null) ?: "ENBEES_SIGNATURE"
        return UserAudioPreferences(
            darkTheme = resolvedTheme.isDark,
            selectedThemeId = resolvedTheme.name,
            appLanguageCode = cachedLang,
            hasSelectedInitialLanguage = if (hasTheme || startupPrefs.contains(CACHE_KEY_HAS_SELECTED_LANG)) {
                cachedHasSelectedLang
            } else {
                false
            },
            hasCompletedTasteOnboarding = cachedHasTaste,
            playerLayoutStyle = cachedLayout,
            isLoaded = false
        )
    }

    private fun mirrorStartupTheme(theme: com.example.ui.theme.AppThemeOption) {
        startupPrefs.edit()
            .putString(CACHE_KEY_SELECTED_THEME_ID, theme.name)
            .putBoolean(CACHE_KEY_DARK_THEME, theme.isDark)
            .apply()
    }

    private fun mirrorStartupLanguage(code: String, hasSelected: Boolean) {
        startupPrefs.edit()
            .putString(CACHE_KEY_APP_LANGUAGE_CODE, code)
            .putBoolean(CACHE_KEY_HAS_SELECTED_LANG, hasSelected)
            .apply()
    }

    private fun mirrorStartupLayout(layoutKey: String) {
        startupPrefs.edit()
            .putString(CACHE_KEY_PLAYER_LAYOUT, layoutKey)
            .apply()
    }

    private fun mirrorStartupTasteCompleted(completed: Boolean) {
        startupPrefs.edit()
            .putBoolean(CACHE_KEY_HAS_TASTE_ONBOARDING, completed)
            .apply()
    }

    // One-time move of secrets that older builds kept in enbees_settings
    // (which is backed up) into enbees_tokens (which is not). Runs before the
    // first preferencesFlow emission. Idempotent and crash-safe: tokens are
    // written (only into blank slots, so a fresh login always wins) and the
    // migrated flag is set in the same edit, then the legacy keys are
    // scrubbed from enbees_settings. If a previous run died between the two
    // edits, the flag is already set, so the next run only scrubs and never
    // re-imports (a cleared session cannot come back).
    private suspend fun migrateLegacyTokensIfNeeded() {
        val tokenPrefs = context.enbeesTokensDataStore.data.first()
        val legacyPrefs = context.enbeesDataStore.data.first()
        val hasLegacySecrets = legacyPrefs[Keys.SPOTIFY_ACCESS_TOKEN] != null ||
            legacyPrefs[Keys.SPOTIFY_REFRESH_TOKEN] != null ||
            legacyPrefs[Keys.DISCORD_ACCESS_TOKEN] != null ||
            legacyPrefs[Keys.DISCORD_REFRESH_TOKEN] != null ||
            legacyPrefs[Keys.DISCORD_WEBHOOK_URL] != null
        if (!hasLegacySecrets && tokenPrefs[Keys.TOKENS_MIGRATED_FROM_SETTINGS] == true) return
        if (tokenPrefs[Keys.TOKENS_MIGRATED_FROM_SETTINGS] != true) {
            context.enbeesTokensDataStore.edit { tokens ->
                if (tokens[Keys.SPOTIFY_ACCESS_TOKEN].isNullOrBlank()) {
                    legacyPrefs[Keys.SPOTIFY_ACCESS_TOKEN]?.takeIf { it.isNotBlank() }
                        ?.let { tokens[Keys.SPOTIFY_ACCESS_TOKEN] = it }
                }
                if (tokens[Keys.SPOTIFY_REFRESH_TOKEN].isNullOrBlank()) {
                    legacyPrefs[Keys.SPOTIFY_REFRESH_TOKEN]?.takeIf { it.isNotBlank() }
                        ?.let { tokens[Keys.SPOTIFY_REFRESH_TOKEN] = it }
                }
                if (tokens[Keys.DISCORD_ACCESS_TOKEN].isNullOrBlank()) {
                    legacyPrefs[Keys.DISCORD_ACCESS_TOKEN]?.takeIf { it.isNotBlank() }
                        ?.let { tokens[Keys.DISCORD_ACCESS_TOKEN] = it }
                }
                if (tokens[Keys.DISCORD_REFRESH_TOKEN].isNullOrBlank()) {
                    legacyPrefs[Keys.DISCORD_REFRESH_TOKEN]?.takeIf { it.isNotBlank() }
                        ?.let { tokens[Keys.DISCORD_REFRESH_TOKEN] = it }
                }
                if (tokens[Keys.DISCORD_WEBHOOK_URL].isNullOrBlank()) {
                    legacyPrefs[Keys.DISCORD_WEBHOOK_URL]?.takeIf { it.isNotBlank() }
                        ?.let { tokens[Keys.DISCORD_WEBHOOK_URL] = it }
                }
                tokens[Keys.TOKENS_MIGRATED_FROM_SETTINGS] = true
            }
        }
        if (hasLegacySecrets) {
            context.enbeesDataStore.edit { prefs ->
                prefs.remove(Keys.SPOTIFY_ACCESS_TOKEN)
                prefs.remove(Keys.SPOTIFY_REFRESH_TOKEN)
                prefs.remove(Keys.DISCORD_ACCESS_TOKEN)
                prefs.remove(Keys.DISCORD_REFRESH_TOKEN)
                prefs.remove(Keys.DISCORD_WEBHOOK_URL)
            }
        }
    }

    val preferencesFlow: Flow<UserAudioPreferences> = flow {
        migrateLegacyTokensIfNeeded()
        emitAll(combinedPreferencesFlow())
    }

    private fun combinedPreferencesFlow(): Flow<UserAudioPreferences> =
        combine(context.enbeesDataStore.data, context.enbeesTokensDataStore.data) { prefs, tokens ->
            val prioritizeHiRes = prefs[Keys.PRIORITIZE_HIRES_SORT] ?: true
            val savedSort = prefs[Keys.LIBRARY_SORT_OPTION]
                ?: if (prioritizeHiRes) "QUALITY_DESC" else "TITLE_ASC"
            val isDarkFallback = prefs[Keys.DARK_THEME] ?: true
            val savedTheme = prefs[Keys.SELECTED_THEME_ID]
                ?: if (isDarkFallback) "ENBEES_SIGNATURE" else "ROYAL_MANUSCRIPT"
            val savedLanguageCode = prefs[Keys.APP_LANGUAGE_CODE]
            val hasSelectedInitialLang = prefs[Keys.HAS_SELECTED_INITIAL_LANGUAGE]
                ?: (savedLanguageCode != null)
            UserAudioPreferences(
                darkTheme = com.example.ui.theme.AppThemeOption.fromKey(savedTheme, isDarkFallback).isDark,
                selectedThemeId = savedTheme,
                customThemeWallpaperVersion = prefs[Keys.CUSTOM_THEME_WALLPAPER_VERSION] ?: 0L,
                customPlayerWallpaperVersion = prefs[Keys.CUSTOM_PLAYER_WALLPAPER_VERSION] ?: 0L,
                hiddenLibraryFolders = prefs[Keys.HIDDEN_LIBRARY_FOLDERS] ?: emptySet(),
                widgetBackgroundMode = prefs[Keys.WIDGET_BACKGROUND_MODE] ?: "THEME",
                eqEnabled = prefs[Keys.EQ_ENABLED] ?: true,
                bitPerfectMode = prefs[Keys.BIT_PERFECT_MODE] ?: false,
                activePresetName = prefs[Keys.ACTIVE_PRESET_NAME] ?: "Warm Walnut",
                customBandGainsCsv = prefs[Keys.CUSTOM_BAND_GAINS_CSV] ?: "1.5,0.8,0.0,1.2,2.0",
                bassBoostStrength = prefs[Keys.BASS_BOOST_STRENGTH] ?: 250,
                virtualizerStrength = prefs[Keys.VIRTUALIZER_STRENGTH] ?: 180,
                preAmpDb = prefs[Keys.PRE_AMP_DB] ?: 0f,
                reminderMinutes = prefs[Keys.REMINDER_MINUTES] ?: 60,
                autoSyncOnLaunch = prefs[Keys.AUTO_SYNC_ON_LAUNCH] ?: true,
                prioritizeHiResSort = prioritizeHiRes,
                librarySortOption = savedSort,
                autoFetchLyrics = prefs[Keys.AUTO_FETCH_LYRICS] ?: true,
                appLanguageCode = savedLanguageCode ?: "en",
                hasSelectedInitialLanguage = hasSelectedInitialLang,
                smartShuffleEnabled = prefs[Keys.SMART_SHUFFLE_ENABLED] ?: true,
                updateChannel = prefs[Keys.UPDATE_CHANNEL] ?: "stable",
                autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
                lastUpdateCheckMs = prefs[Keys.LAST_UPDATE_CHECK_MS] ?: 0L,
                powerDataSaverEnabled = prefs[Keys.POWER_DATA_SAVER_ENABLED] ?: false,
                aiOptimizationSummary = prefs[Keys.AI_OPTIMIZATION_SUMMARY] ?: "",
                carAudioBoostEnabled = prefs[Keys.CAR_AUDIO_BOOST_ENABLED] ?: false,
                hasRestoredBackupOnInstall = prefs[Keys.HAS_RESTORED_BACKUP_ON_INSTALL] ?: false,
                playerLayoutStyle = prefs[Keys.PLAYER_LAYOUT_STYLE] ?: "ENBEES_SIGNATURE",
                audioOutputDriver = prefs[Keys.AUDIO_OUTPUT_DRIVER] ?: "AAUDIO",
                outputSampleRateMode = prefs[Keys.OUTPUT_SAMPLE_RATE_MODE] ?: "AUTO",
                float32PcmEnabled = prefs[Keys.FLOAT32_PCM_ENABLED] ?: true,
                aodEnabled = prefs[Keys.AOD_ENABLED] ?: false,
                aodStyle = prefs[Keys.AOD_STYLE] ?: "VINYL_SILHOUETTE",
                surroundMode = prefs[Keys.SURROUND_MODE] ?: "OFF",
                spatialAudioMode = prefs[Keys.SPATIAL_AUDIO_MODE] ?: "OFF",
                crossfeedEnabled = prefs[Keys.CROSSFEED_ENABLED] ?: true,
                crossfeedStrength = prefs[Keys.CROSSFEED_STRENGTH] ?: 0.22f,
                headphoneModel = prefs[Keys.HEADPHONE_MODEL] ?: "",
                headphoneCorrectionEnabled = prefs[Keys.HEADPHONE_CORRECTION_ENABLED] ?: false,
                headphoneGainsCsv = prefs[Keys.HEADPHONE_GAINS_CSV] ?: "",
                headphoneSourcePath = prefs[Keys.HEADPHONE_SOURCE_PATH] ?: "",
                headphoneSuggestionDismissedFor =
                    prefs[Keys.HEADPHONE_SUGGESTION_DISMISSED_FOR] ?: "",
                hasCompletedTasteOnboarding = prefs[Keys.HAS_COMPLETED_TASTE_ONBOARDING] ?: false,
                favoriteGenresCsv = prefs[Keys.FAVORITE_GENRES_CSV] ?: "",
                favoriteArtistsCsv = prefs[Keys.FAVORITE_ARTISTS_CSV] ?: "",
                dislikedTrackIdsCsv = prefs[Keys.DISLIKED_TRACK_IDS_CSV] ?: "",
                dislikedIdentityKeysCsv = prefs[Keys.DISLIKED_IDENTITY_KEYS_CSV] ?: "",
                spotifyAccessToken = tokens[Keys.SPOTIFY_ACCESS_TOKEN] ?: "",
                spotifyRefreshToken = tokens[Keys.SPOTIFY_REFRESH_TOKEN] ?: "",
                spotifyExpiresAtMs = prefs[Keys.SPOTIFY_EXPIRES_AT_MS] ?: 0L,
                spotifyDisplayName = prefs[Keys.SPOTIFY_DISPLAY_NAME] ?: "",
                spotifyTopArtistsCsv = prefs[Keys.SPOTIFY_TOP_ARTISTS_CSV] ?: "",
                spotifyTopTracksJson = prefs[Keys.SPOTIFY_TOP_TRACKS_JSON] ?: "",
                discordAccessToken = tokens[Keys.DISCORD_ACCESS_TOKEN] ?: "",
                discordRefreshToken = tokens[Keys.DISCORD_REFRESH_TOKEN] ?: "",
                discordUsername = prefs[Keys.DISCORD_USERNAME] ?: "",
                discordWebhookUrl = tokens[Keys.DISCORD_WEBHOOK_URL] ?: "",
                discordAutoShareEnabled = prefs[Keys.DISCORD_AUTO_SHARE_ENABLED] ?: true,
                discordListeningStatsJson = prefs[Keys.DISCORD_LISTENING_STATS_JSON] ?: "",
                isLoaded = true
            )
        }.onEach { loaded ->
            val resolved = com.example.ui.theme.AppThemeOption.fromKey(loaded.selectedThemeId, loaded.darkTheme)
            startupPrefs.edit()
                .putString(CACHE_KEY_SELECTED_THEME_ID, resolved.name)
                .putBoolean(CACHE_KEY_DARK_THEME, resolved.isDark)
                .putString(CACHE_KEY_APP_LANGUAGE_CODE, loaded.appLanguageCode)
                .putBoolean(CACHE_KEY_HAS_SELECTED_LANG, loaded.hasSelectedInitialLanguage)
                .putBoolean(CACHE_KEY_HAS_TASTE_ONBOARDING, loaded.hasCompletedTasteOnboarding)
                .putString(CACHE_KEY_PLAYER_LAYOUT, loaded.playerLayoutStyle)
                .apply()
        }

    suspend fun setDarkTheme(dark: Boolean) {
        var resolvedNext: com.example.ui.theme.AppThemeOption? = null
        context.enbeesDataStore.edit { prefs ->
            val current = com.example.ui.theme.AppThemeOption.fromKey(
                prefs[Keys.SELECTED_THEME_ID],
                prefs[Keys.DARK_THEME] ?: true
            )
            val next = if (current.isDark == dark) current else current.toggledCounterpart()
            resolvedNext = next
            prefs[Keys.SELECTED_THEME_ID] = next.name
            prefs[Keys.DARK_THEME] = next.isDark
        }
        resolvedNext?.let(::mirrorStartupTheme)
    }

    suspend fun setSelectedTheme(theme: com.example.ui.theme.AppThemeOption) {
        mirrorStartupTheme(theme)
        context.enbeesDataStore.edit { prefs ->
            prefs[Keys.SELECTED_THEME_ID] = theme.name
            prefs[Keys.DARK_THEME] = theme.isDark
        }
    }

    suspend fun setCustomThemeWallpaperVersion(version: Long) {
        context.enbeesDataStore.edit { it[Keys.CUSTOM_THEME_WALLPAPER_VERSION] = version }
    }

    suspend fun setCustomPlayerWallpaperVersion(version: Long) {
        context.enbeesDataStore.edit { it[Keys.CUSTOM_PLAYER_WALLPAPER_VERSION] = version }
    }

    suspend fun setHiddenLibraryFolders(folders: Set<String>) {
        context.enbeesDataStore.edit { it[Keys.HIDDEN_LIBRARY_FOLDERS] = folders }
    }

    suspend fun setWidgetBackgroundMode(mode: String) {
        context.enbeesDataStore.edit {
            it[Keys.WIDGET_BACKGROUND_MODE] = if (mode == "ARTWORK") "ARTWORK" else "THEME"
        }
    }

    suspend fun setEqEnabled(enabled: Boolean) {
        context.enbeesDataStore.edit { it[Keys.EQ_ENABLED] = enabled }
    }

    suspend fun setBitPerfectMode(enabled: Boolean) {
        context.enbeesDataStore.edit {
            it[Keys.BIT_PERFECT_MODE] = enabled
            if (enabled) it[Keys.EQ_ENABLED] = false
        }
    }

    suspend fun setCarAudioBoostEnabled(enabled: Boolean) {
        context.enbeesDataStore.edit {
            it[Keys.CAR_AUDIO_BOOST_ENABLED] = enabled
        }
    }

    suspend fun setHasRestoredBackupOnInstall(restored: Boolean) {
        context.enbeesDataStore.edit {
            it[Keys.HAS_RESTORED_BACKUP_ON_INSTALL] = restored
        }
    }

    suspend fun setPlayerLayoutStyle(layoutKey: String) {
        mirrorStartupLayout(layoutKey)
        context.enbeesDataStore.edit {
            it[Keys.PLAYER_LAYOUT_STYLE] = layoutKey
        }
    }

    suspend fun setAudioOutputDriver(driverKey: String) {
        context.enbeesDataStore.edit {
            it[Keys.AUDIO_OUTPUT_DRIVER] = driverKey
        }
    }

    suspend fun setOutputSampleRateMode(modeKey: String) {
        context.enbeesDataStore.edit {
            it[Keys.OUTPUT_SAMPLE_RATE_MODE] = modeKey
        }
    }

    suspend fun setFloat32PcmEnabled(enabled: Boolean) {
        context.enbeesDataStore.edit {
            it[Keys.FLOAT32_PCM_ENABLED] = enabled
        }
    }

    suspend fun setAodEnabled(enabled: Boolean) {
        context.enbeesDataStore.edit {
            it[Keys.AOD_ENABLED] = enabled
        }
    }

    suspend fun setAodStyle(styleKey: String) {
        context.enbeesDataStore.edit {
            it[Keys.AOD_STYLE] = styleKey
        }
    }

    suspend fun setSurroundMode(modeKey: String) {
        context.enbeesDataStore.edit {
            it[Keys.SURROUND_MODE] = modeKey
        }
    }

    suspend fun setSpatialAudioMode(modeKey: String) {
        context.enbeesDataStore.edit {
            it[Keys.SPATIAL_AUDIO_MODE] = modeKey
        }
    }

    suspend fun setCrossfeed(enabled: Boolean, strength: Float) {
        context.enbeesDataStore.edit {
            it[Keys.CROSSFEED_ENABLED] = enabled
            it[Keys.CROSSFEED_STRENGTH] = strength
        }
    }

    suspend fun setHeadphoneSuggestionDismissedFor(key: String) {
        context.enbeesDataStore.edit {
            it[Keys.HEADPHONE_SUGGESTION_DISMISSED_FOR] = key
        }
    }

    suspend fun saveHeadphoneCorrection(
        model: String,
        enabled: Boolean,
        gainsCsv: String,
        sourcePath: String
    ) {
        context.enbeesDataStore.edit {
            it[Keys.HEADPHONE_MODEL] = model
            it[Keys.HEADPHONE_CORRECTION_ENABLED] = enabled
            it[Keys.HEADPHONE_GAINS_CSV] = gainsCsv
            it[Keys.HEADPHONE_SOURCE_PATH] = sourcePath
        }
    }

    suspend fun saveTastePreferences(
        genres: List<String>,
        artists: List<String>,
        markOnboardingCompleted: Boolean = true
    ) {
        if (markOnboardingCompleted) {
            mirrorStartupTasteCompleted(true)
        }
        val cleanGenres = genres.map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }
        val cleanArtists = artists.map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }
        context.enbeesDataStore.edit {
            it[Keys.FAVORITE_GENRES_CSV] = cleanGenres.joinToString(",")
            it[Keys.FAVORITE_ARTISTS_CSV] = cleanArtists.joinToString(",")
            if (markOnboardingCompleted) {
                it[Keys.HAS_COMPLETED_TASTE_ONBOARDING] = true
            }
        }
    }

    suspend fun addDislikedTrack(stableId: String, identityKey: String?) {
        context.enbeesDataStore.edit { prefs ->
            val currentIds = prefs[Keys.DISLIKED_TRACK_IDS_CSV]
                .orEmpty()
                .split('|')
                .filter { it.isNotBlank() }
                .toMutableSet()
            if (stableId.isNotBlank()) currentIds.add(stableId)
            // Keep bounded size (most recent 400 entries)
            val trimmedIds = currentIds.toList().takeLast(400)
            prefs[Keys.DISLIKED_TRACK_IDS_CSV] = trimmedIds.joinToString("|")

            if (!identityKey.isNullOrBlank()) {
                val currentKeys = prefs[Keys.DISLIKED_IDENTITY_KEYS_CSV]
                    .orEmpty()
                    .split('|')
                    .filter { it.isNotBlank() }
                    .toMutableSet()
                currentKeys.add(identityKey)
                prefs[Keys.DISLIKED_IDENTITY_KEYS_CSV] = currentKeys.toList().takeLast(400).joinToString("|")
            }
        }
    }

    suspend fun saveSpotifySession(
        accessToken: String,
        refreshToken: String,
        expiresAtMs: Long,
        displayName: String,
        topArtistsCsv: String,
        topTracksJson: String
    ) {
        context.enbeesTokensDataStore.edit {
            it[Keys.SPOTIFY_ACCESS_TOKEN] = accessToken
            it[Keys.SPOTIFY_REFRESH_TOKEN] = refreshToken
            it[Keys.TOKENS_MIGRATED_FROM_SETTINGS] = true
        }
        context.enbeesDataStore.edit {
            // Scrub any legacy copies so secrets never sit in the backed-up file.
            it.remove(Keys.SPOTIFY_ACCESS_TOKEN)
            it.remove(Keys.SPOTIFY_REFRESH_TOKEN)
            it[Keys.SPOTIFY_EXPIRES_AT_MS] = expiresAtMs
            it[Keys.SPOTIFY_DISPLAY_NAME] = displayName
            it[Keys.SPOTIFY_TOP_ARTISTS_CSV] = topArtistsCsv
            it[Keys.SPOTIFY_TOP_TRACKS_JSON] = topTracksJson
        }
    }

    suspend fun clearSpotifySession() {
        context.enbeesTokensDataStore.edit {
            it.remove(Keys.SPOTIFY_ACCESS_TOKEN)
            it.remove(Keys.SPOTIFY_REFRESH_TOKEN)
            it[Keys.TOKENS_MIGRATED_FROM_SETTINGS] = true
        }
        context.enbeesDataStore.edit {
            it.remove(Keys.SPOTIFY_ACCESS_TOKEN)
            it.remove(Keys.SPOTIFY_REFRESH_TOKEN)
            it[Keys.SPOTIFY_EXPIRES_AT_MS] = 0L
            it[Keys.SPOTIFY_DISPLAY_NAME] = ""
            it[Keys.SPOTIFY_TOP_ARTISTS_CSV] = ""
            it[Keys.SPOTIFY_TOP_TRACKS_JSON] = ""
        }
    }

    suspend fun saveDiscordSession(
        accessToken: String,
        refreshToken: String,
        username: String,
        webhookUrl: String
    ) {
        context.enbeesTokensDataStore.edit {
            it[Keys.DISCORD_ACCESS_TOKEN] = accessToken
            it[Keys.DISCORD_REFRESH_TOKEN] = refreshToken
            it[Keys.DISCORD_WEBHOOK_URL] = webhookUrl
            it[Keys.TOKENS_MIGRATED_FROM_SETTINGS] = true
        }
        context.enbeesDataStore.edit {
            // Scrub any legacy copies so secrets never sit in the backed-up file.
            it.remove(Keys.DISCORD_ACCESS_TOKEN)
            it.remove(Keys.DISCORD_REFRESH_TOKEN)
            it.remove(Keys.DISCORD_WEBHOOK_URL)
            it[Keys.DISCORD_USERNAME] = username
        }
    }

    suspend fun clearDiscordSession() {
        context.enbeesTokensDataStore.edit {
            it.remove(Keys.DISCORD_ACCESS_TOKEN)
            it.remove(Keys.DISCORD_REFRESH_TOKEN)
            it.remove(Keys.DISCORD_WEBHOOK_URL)
            it[Keys.TOKENS_MIGRATED_FROM_SETTINGS] = true
        }
        context.enbeesDataStore.edit {
            it.remove(Keys.DISCORD_ACCESS_TOKEN)
            it.remove(Keys.DISCORD_REFRESH_TOKEN)
            it.remove(Keys.DISCORD_WEBHOOK_URL)
            it[Keys.DISCORD_USERNAME] = ""
            it[Keys.DISCORD_LISTENING_STATS_JSON] = ""
        }
    }

    suspend fun setDiscordAutoShareEnabled(enabled: Boolean) {
        context.enbeesDataStore.edit {
            it[Keys.DISCORD_AUTO_SHARE_ENABLED] = enabled
        }
    }

    suspend fun setDiscordListeningStatsJson(json: String) {
        context.enbeesDataStore.edit {
            it[Keys.DISCORD_LISTENING_STATS_JSON] = json
        }
    }

    suspend fun saveEqState(
        presetName: String,
        bandGainsCsv: String,
        bassBoost: Int,
        virtualizer: Int,
        preAmpDb: Float
    ) {
        context.enbeesDataStore.edit {
            it[Keys.ACTIVE_PRESET_NAME] = presetName
            it[Keys.CUSTOM_BAND_GAINS_CSV] = bandGainsCsv
            it[Keys.BASS_BOOST_STRENGTH] = bassBoost
            it[Keys.VIRTUALIZER_STRENGTH] = virtualizer
            it[Keys.PRE_AMP_DB] = preAmpDb
        }
    }

    suspend fun setReminderMinutes(minutes: Int) {
        context.enbeesDataStore.edit { it[Keys.REMINDER_MINUTES] = minutes }
    }

    suspend fun setPrioritizeHiResSort(prioritize: Boolean) {
        context.enbeesDataStore.edit {
            it[Keys.PRIORITIZE_HIRES_SORT] = prioritize
            if (prioritize) {
                it[Keys.LIBRARY_SORT_OPTION] = "QUALITY_DESC"
            } else if (it[Keys.LIBRARY_SORT_OPTION] == null || it[Keys.LIBRARY_SORT_OPTION] == "QUALITY_DESC") {
                it[Keys.LIBRARY_SORT_OPTION] = "TITLE_ASC"
            }
        }
    }

    suspend fun setLibrarySortOption(optionKey: String) {
        context.enbeesDataStore.edit {
            it[Keys.LIBRARY_SORT_OPTION] = optionKey
            it[Keys.PRIORITIZE_HIRES_SORT] = (optionKey == "QUALITY_DESC")
        }
    }

    suspend fun setAutoFetchLyrics(enabled: Boolean) {
        context.enbeesDataStore.edit { it[Keys.AUTO_FETCH_LYRICS] = enabled }
    }

    suspend fun setSmartShuffleEnabled(enabled: Boolean) {
        context.enbeesDataStore.edit { it[Keys.SMART_SHUFFLE_ENABLED] = enabled }
    }

    suspend fun setAppLanguageCode(code: String) {
        mirrorStartupLanguage(code, true)
        withContext(NonCancellable) {
            context.enbeesDataStore.edit {
                it[Keys.APP_LANGUAGE_CODE] = code
                it[Keys.HAS_SELECTED_INITIAL_LANGUAGE] = true
            }
        }
    }

    suspend fun setInitialLanguageSelected(code: String) {
        mirrorStartupLanguage(code, true)
        withContext(NonCancellable) {
            context.enbeesDataStore.edit {
                it[Keys.APP_LANGUAGE_CODE] = code
                it[Keys.HAS_SELECTED_INITIAL_LANGUAGE] = true
            }
        }
    }

    suspend fun setUpdateChannel(channel: String) {
        context.enbeesDataStore.edit { it[Keys.UPDATE_CHANNEL] = channel }
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        context.enbeesDataStore.edit { it[Keys.AUTO_CHECK_UPDATES] = enabled }
    }

    suspend fun setLastUpdateCheckMs(timestampMs: Long) {
        context.enbeesDataStore.edit { it[Keys.LAST_UPDATE_CHECK_MS] = timestampMs }
    }

    suspend fun setPowerDataSaverEnabled(enabled: Boolean) {
        context.enbeesDataStore.edit { it[Keys.POWER_DATA_SAVER_ENABLED] = enabled }
    }

    suspend fun setAiOptimizationResult(
        powerSaver: Boolean,
        autoLyrics: Boolean,
        autoUpdates: Boolean,
        summary: String
    ) {
        context.enbeesDataStore.edit {
            it[Keys.POWER_DATA_SAVER_ENABLED] = powerSaver
            it[Keys.AUTO_FETCH_LYRICS] = autoLyrics
            it[Keys.AUTO_CHECK_UPDATES] = autoUpdates
            it[Keys.AI_OPTIMIZATION_SUMMARY] = summary
        }
    }

    companion object {
        private const val STARTUP_CACHE_PREFS = "enbees_startup_cache"
        private const val CACHE_KEY_SELECTED_THEME_ID = "selected_theme_id"
        private const val CACHE_KEY_DARK_THEME = "dark_theme"
        private const val CACHE_KEY_APP_LANGUAGE_CODE = "app_language_code"
        private const val CACHE_KEY_HAS_SELECTED_LANG = "has_selected_initial_language"
        private const val CACHE_KEY_HAS_TASTE_ONBOARDING = "has_completed_taste_onboarding"
        private const val CACHE_KEY_PLAYER_LAYOUT = "player_layout_style"

        fun readCachedThemeOption(context: Context): com.example.ui.theme.AppThemeOption {
            val prefs = context.applicationContext.getSharedPreferences(STARTUP_CACHE_PREFS, Context.MODE_PRIVATE)
            val isDark = prefs.getBoolean(CACHE_KEY_DARK_THEME, true)
            val id = prefs.getString(CACHE_KEY_SELECTED_THEME_ID, null)
            return com.example.ui.theme.AppThemeOption.fromKey(id, isDark)
        }
    }
}
