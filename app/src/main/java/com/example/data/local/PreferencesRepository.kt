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
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.enbeesDataStore: DataStore<Preferences> by preferencesDataStore(name = "enbees_settings")

data class UserAudioPreferences(
    val darkTheme: Boolean = true,
    val selectedThemeId: String = "ESPRESSO_GOLD",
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
    val playerLayoutStyle: String = "TURNTABLE",
    val audioOutputDriver: String = "AAUDIO",
    val outputSampleRateMode: String = "AUTO",
    val float32PcmEnabled: Boolean = true,
    val isLoaded: Boolean = false
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val SELECTED_THEME_ID = stringPreferencesKey("selected_theme_id")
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
    }

    val preferencesFlow: Flow<UserAudioPreferences> = context.enbeesDataStore.data.map { prefs ->
        val prioritizeHiRes = prefs[Keys.PRIORITIZE_HIRES_SORT] ?: true
        val savedSort = prefs[Keys.LIBRARY_SORT_OPTION]
            ?: if (prioritizeHiRes) "QUALITY_DESC" else "TITLE_ASC"
        val isDarkFallback = prefs[Keys.DARK_THEME] ?: true
        val savedTheme = prefs[Keys.SELECTED_THEME_ID]
            ?: if (isDarkFallback) "ESPRESSO_GOLD" else "IVORY_CHAMPAGNE"
        val savedLanguageCode = prefs[Keys.APP_LANGUAGE_CODE]
        val hasSelectedInitialLang = prefs[Keys.HAS_SELECTED_INITIAL_LANGUAGE]
            ?: (savedLanguageCode != null)
        UserAudioPreferences(
            darkTheme = com.example.ui.theme.AppThemeOption.fromKey(savedTheme, isDarkFallback).isDark,
            selectedThemeId = savedTheme,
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
            playerLayoutStyle = prefs[Keys.PLAYER_LAYOUT_STYLE] ?: "TURNTABLE",
            audioOutputDriver = prefs[Keys.AUDIO_OUTPUT_DRIVER] ?: "AAUDIO",
            outputSampleRateMode = prefs[Keys.OUTPUT_SAMPLE_RATE_MODE] ?: "AUTO",
            float32PcmEnabled = prefs[Keys.FLOAT32_PCM_ENABLED] ?: true,
            isLoaded = true
        )
    }

    suspend fun setDarkTheme(dark: Boolean) {
        context.enbeesDataStore.edit { prefs ->
            val current = com.example.ui.theme.AppThemeOption.fromKey(
                prefs[Keys.SELECTED_THEME_ID],
                prefs[Keys.DARK_THEME] ?: true
            )
            val next = if (current.isDark == dark) current else current.toggledCounterpart()
            prefs[Keys.SELECTED_THEME_ID] = next.name
            prefs[Keys.DARK_THEME] = next.isDark
        }
    }

    suspend fun setSelectedTheme(theme: com.example.ui.theme.AppThemeOption) {
        context.enbeesDataStore.edit { prefs ->
            prefs[Keys.SELECTED_THEME_ID] = theme.name
            prefs[Keys.DARK_THEME] = theme.isDark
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
        withContext(NonCancellable) {
            context.enbeesDataStore.edit {
                it[Keys.APP_LANGUAGE_CODE] = code
                it[Keys.HAS_SELECTED_INITIAL_LANGUAGE] = true
            }
        }
    }

    suspend fun setInitialLanguageSelected(code: String) {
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
}
