package com.example.ui.screens

import com.example.ui.components.EnbeesLoadingIndicator

import androidx.compose.animation.AnimatedVisibility
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.UserAudioPreferences
import com.example.ui.components.EnbeesBrandLogo
import com.example.ui.components.EnbeesIcons
import com.example.ui.components.EnbeesSurfaceCard
import com.example.ui.components.SettingsToggleRow
import com.example.ui.i18n.AppLanguage
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.i18n.themeDisplayInfo
import com.example.ui.theme.AppThemeOption
import com.example.ui.theme.CustomWallpaperSlot
import com.example.ui.theme.rememberCustomWallpaperBitmap
import com.example.ui.theme.EnbeesThemeOrnamentDivider
import com.example.ui.theme.LocalAppThemeOption
import com.example.ui.theme.materialForTheme
import com.example.ui.theme.LocalEnbeesAccents
import com.example.ui.theme.backgroundGradientColorsFor
import com.example.ui.theme.bodyFontForTheme
import com.example.ui.theme.displayFontForTheme
import com.example.ui.theme.shapesForTheme
import com.example.viewmodel.GoogleAccountUiState
import com.example.viewmodel.UpdateCheckStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    preferences: UserAudioPreferences,
    activeTheme: AppThemeOption,
    updateCheckStatus: UpdateCheckStatus,
    onSelectTheme: (AppThemeOption) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onTogglePrioritizeHiRes: (Boolean) -> Unit,
    onToggleAutoFetchLyrics: (Boolean) -> Unit,
    onSelectUpdateChannel: (String) -> Unit,
    onToggleAutoCheckUpdates: (Boolean) -> Unit,
    onCheckForUpdates: () -> Unit,
    onDownloadUpdate: () -> Unit = {},
    onInstallUpdate: () -> Unit = {},
    appVersionName: String = "1.1",
    appVersionCode: Int = 2,
    accountState: GoogleAccountUiState = GoogleAccountUiState(),
    onSignInWithGoogle: () -> Unit = {},
    onSignOutGoogle: () -> Unit = {},
    isOptimizingPowerAi: Boolean = false,
    onTogglePowerDataSaver: (Boolean) -> Unit = {},
    onOptimizeBatteryAndDataWithAi: () -> Unit = {},
    carAudioBoostEnabled: Boolean = false,
    onToggleCarAudioBoost: (Boolean) -> Unit = {},
    onImportBackupFile: () -> Unit = {},
    onSelectAudioOutputDriver: (String) -> Unit = {},
    onSelectOutputSampleRateMode: (String) -> Unit = {},
    onToggleFloat32Pcm: (Boolean) -> Unit = {},
    onToggleAod: (Boolean) -> Unit = {},
    onSelectAodStyle: (String) -> Unit = {},
    onPreviewAod: () -> Unit = {},
    onOpenTasteEditor: () -> Unit = {},
    onPickCustomThemeWallpaper: (Uri) -> Unit = {},
    onClearCustomThemeWallpaper: () -> Unit = {},
    onPickCustomPlayerWallpaper: (Uri) -> Unit = {},
    onClearCustomPlayerWallpaper: () -> Unit = {},
    onSelectWidgetBackgroundMode: (String) -> Unit = {}
) {
    val accents = LocalEnbeesAccents.current
    val material = materialForTheme(LocalAppThemeOption.current)
    val strings = LocalAppStrings.current
    val currentLang = AppLanguage.fromCode(preferences.appLanguageCode)
    val activeThemeInfo = remember(activeTheme, currentLang) {
        themeDisplayInfo(activeTheme, currentLang)
    }

    var showThemePickerDialog by remember { mutableStateOf(false) }
    var showLanguagePickerDialog by remember { mutableStateOf(false) }
    var showFullDedicationDialog by remember { mutableStateOf(false) }
    var showChangelogDialog by remember { mutableStateOf(false) }
    var versionTapCount by remember { mutableStateOf(0) }
    var showUpdateNotes by remember { mutableStateOf(false) }
    val devChannelVisible = preferences.updateChannel == "dev" || versionTapCount >= 5

    LaunchedEffect(preferences.autoCheckUpdates) {
        if (preferences.autoCheckUpdates && updateCheckStatus is UpdateCheckStatus.Idle) {
            onCheckForUpdates()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        EnbeesBrandLogo(
                            modifier = Modifier.size(40.dp),
                            cornerRadius = 11.dp
                        )
                        Text(
                            text = strings.settingsTitle,
                            style = MaterialTheme.typography.displaySmall,
                            color = accents.goldSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    AboutVersionBadge(versionName = appVersionName)
                }
            }
            EnbeesThemeOrnamentDivider(modifier = Modifier.padding(top = 10.dp))
        }

        item {
            EnbeesSurfaceCard {
                SettingsSectionHeader(
                    icon = EnbeesIcons.Palette,
                    title = if (currentLang == AppLanguage.INDONESIAN) {
                        "Tampilan"
                    } else {
                        "Appearance"
                    }
                )

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(material.cardRadius))
                        .clickable { showThemePickerDialog = true }
                        .testTag("settings_theme_selector"),
                    shape = RoundedCornerShape(material.cardRadius),
                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.78f),
                    border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = EnbeesIcons.Palette,
                            contentDescription = null,
                            tint = accents.goldAccent
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.darkThemeTitle,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${activeThemeInfo.title} • ${activeThemeInfo.isDarkLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = accents.goldSoft,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        ThemeSwatchDots(theme = activeTheme)
                        Icon(
                            imageVector = EnbeesIcons.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                CustomWallpaperRow(
                    title = if (currentLang == AppLanguage.INDONESIAN) {
                        "Tema Custom"
                    } else {
                        "Custom Theme"
                    },
                    subtitle = if (currentLang == AppLanguage.INDONESIAN) {
                        "Wallpaper semua layar"
                    } else {
                        "Wallpaper on every screen"
                    },
                    slot = CustomWallpaperSlot.THEME,
                    version = preferences.customThemeWallpaperVersion,
                    isIndonesian = currentLang == AppLanguage.INDONESIAN,
                    onPick = onPickCustomThemeWallpaper,
                    onClear = onClearCustomThemeWallpaper,
                    testTagPrefix = "custom_theme_wallpaper"
                )

                CustomWallpaperRow(
                    title = if (currentLang == AppLanguage.INDONESIAN) {
                        "Player Custom"
                    } else {
                        "Custom Player"
                    },
                    subtitle = if (currentLang == AppLanguage.INDONESIAN) {
                        "Wallpaper player saja"
                    } else {
                        "Player wallpaper only"
                    },
                    slot = CustomWallpaperSlot.PLAYER,
                    version = preferences.customPlayerWallpaperVersion,
                    isIndonesian = currentLang == AppLanguage.INDONESIAN,
                    onPick = onPickCustomPlayerWallpaper,
                    onClear = onClearCustomPlayerWallpaper,
                    testTagPrefix = "custom_player_wallpaper"
                )

                // Home-screen widget background: follow the app theme or
                // use the playing track artwork, blurred.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Widgets,
                        contentDescription = null,
                        tint = accents.goldAccent,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (currentLang == AppLanguage.INDONESIAN) {
                                "Background Widget"
                            } else {
                                "Widget Background"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (currentLang == AppLanguage.INDONESIAN) {
                                "Widget player di layar utama"
                            } else {
                                "Player widget on the home screen"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "THEME" to if (currentLang == AppLanguage.INDONESIAN) "Tema" else "Theme",
                            "ARTWORK" to "Artwork"
                        ).forEach { (mode, label) ->
                            val selected = preferences.widgetBackgroundMode == mode
                            Surface(
                                shape = RoundedCornerShape(50.dp),
                                color = if (selected) {
                                    accents.goldAccent
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                border = BorderStroke(
                                    width = 0.75.dp,
                                    color = if (selected) accents.goldAccent else accents.cardBorder
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50.dp))
                                    .clickable { onSelectWidgetBackgroundMode(mode) }
                                    .testTag("settings_widget_bg_$mode")
                            ) {
                                Text(
                                    text = sampleRateOptionLabel(key, strings),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }

                SettingsToggleRow(
                    title = if (currentLang == AppLanguage.INDONESIAN) "Always on Display (AOD)" else "Always on Display (AOD)",
                    subtitle = if (currentLang == AppLanguage.INDONESIAN) {
                        "Vinyl berputar di layar OLED"
                    } else {
                        "Spinning vinyl on OLED"
                    },
                    checked = preferences.aodEnabled,
                    onCheckedChange = onToggleAod,
                    icon = EnbeesIcons.VinylDisc,
                    switchModifier = Modifier.testTag("settings_aod_switch")
                )

                AnimatedVisibility(visible = preferences.aodEnabled) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 6.dp)
                    ) {
                        Text(
                            text = if (currentLang == AppLanguage.INDONESIAN) "Gaya Vinyl" else "Vinyl Style",
                            style = MaterialTheme.typography.labelLarge,
                            color = accents.goldSoft
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AodVinylStyle.entries.forEach { style ->
                                val selected = style.key.equals(preferences.aodStyle, ignoreCase = true)
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (selected) Color(0xFF0B0A0C) else MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(
                                        width = if (selected) 1.5.dp else 0.75.dp,
                                        color = if (selected) accents.goldAccent else accents.cardBorder
                                    ),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { onSelectAodStyle(style.key) }
                                        .testTag("settings_aod_style_${style.key}")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            AodVinylIconVisual(
                                                style = style,
                                                spinAngle = 24f,
                                                modifier = Modifier.size(34.dp)
                                            )
                                        }
                                        Text(
                                            text = if (currentLang == AppLanguage.INDONESIAN) style.labelId else style.labelEn,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) accents.goldSoft else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = onPreviewAod,
                            border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_aod_preview_button")
                        ) {
                            Icon(
                                imageVector = EnbeesIcons.VinylDisc,
                                contentDescription = null,
                                tint = accents.goldAccent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (currentLang == AppLanguage.INDONESIAN) "Lihat AOD" else "Preview AOD",
                                color = accents.goldSoft
                            )
                        }
                    }
                }
            }
        }

        // Library and lyrics live in their own card; appearance above is
        // only theme, custom wallpaper and AOD.
        item {
            EnbeesSurfaceCard {
                SettingsSectionHeader(
                    icon = EnbeesIcons.MusicNote,
                    title = if (currentLang == AppLanguage.INDONESIAN) {
                        "Koleksi & Lirik"
                    } else {
                        "Library & Lyrics"
                    }
                )

                SettingsToggleRow(
                    title = strings.hiResSortTitle,
                    subtitle = strings.hiResSortDesc,
                    checked = preferences.prioritizeHiResSort,
                    onCheckedChange = onTogglePrioritizeHiRes,
                    icon = EnbeesIcons.HiRes,
                    switchModifier = Modifier.testTag("settings_hires_sort_switch")
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                SettingsToggleRow(
                    title = strings.autoFetchLyricsTitle,
                    subtitle = strings.autoFetchLyricsDesc,
                    checked = preferences.autoFetchLyrics,
                    onCheckedChange = onToggleAutoFetchLyrics,
                    icon = EnbeesIcons.Lyrics,
                    switchModifier = Modifier.testTag("settings_auto_lyrics_switch")
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = EnbeesIcons.RestoreArrow,
                        contentDescription = null,
                        tint = accents.goldAccent
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = strings.backupSectionTitle,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = strings.backupSectionDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = onImportBackupFile,
                        border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.65f)),
                        modifier = Modifier.testTag("settings_restore_backup_button")
                    ) {
                        Text(
                            text = strings.backupRestoreAction,
                            style = MaterialTheme.typography.labelMedium,
                            color = accents.goldSoft
                        )
                    }
                }
            }
        }

        item {
            EnbeesSurfaceCard(modifier = Modifier.testTag("settings_audio_section_card")) {
                SettingsSectionHeader(
                    icon = EnbeesIcons.Pipeline,
                    title = "Audio"
                )

                SettingsToggleRow(
                    title = strings.carAudioBoostTitle,
                    subtitle = strings.carAudioBoostDesc,
                    checked = carAudioBoostEnabled,
                    onCheckedChange = onToggleCarAudioBoost,
                    icon = EnbeesIcons.OutputCar,
                    switchModifier = Modifier.testTag("settings_car_audio_boost_switch")
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                SettingsToggleRow(
                    title = "Float32 PCM Internal DSP",
                    subtitle = if (currentLang == AppLanguage.INDONESIAN) {
                        "Pemrosesan internal 32-bit"
                    } else {
                        "32-bit internal processing"
                    },
                    checked = preferences.float32PcmEnabled,
                    onCheckedChange = onToggleFloat32Pcm,
                    icon = EnbeesIcons.Pipeline
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (currentLang == AppLanguage.INDONESIAN) "Driver Output & USB DAC" else "Output Driver & USB DAC",
                        style = MaterialTheme.typography.labelLarge,
                        color = accents.goldSoft
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AudioDriverOption.entries.forEach { driver ->
                            val selected = driver.key.equals(preferences.audioOutputDriver, ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (selected) accents.goldAccent else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(0.75.dp, if (selected) accents.goldAccent else accents.cardBorder),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { onSelectAudioOutputDriver(driver.key) }
                            ) {
                                Text(
                                    text = driver.label(strings),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = if (currentLang == AppLanguage.INDONESIAN) "Nilai Sampel Output" else "Output Sample Rate",
                        style = MaterialTheme.typography.labelLarge,
                        color = accents.goldSoft
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OUTPUT_SAMPLE_RATE_OPTIONS.forEach { (key, label) ->
                            val selected = key.equals(preferences.outputSampleRateMode, ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (selected) accents.goldAccent else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(0.75.dp, if (selected) accents.goldAccent else accents.cardBorder),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { onSelectOutputSampleRateMode(key) }
                            ) {
                                Text(
                                    text = sampleRateOptionLabel(key, strings),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }

            }
        }

        item {
            EnbeesSurfaceCard(
                modifier = Modifier
                    .clickable { showLanguagePickerDialog = true }
                    .testTag("settings_language_selector")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = EnbeesIcons.Globe,
                        contentDescription = null,
                        tint = accents.goldAccent
                    )
                    Text(
                        text = strings.languageSectionTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = accents.goldSoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = accents.hiResGoldBg,
                        border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = currentLang.flagBadge,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = accents.goldAccent
                            )
                            Text(
                                text = currentLang.nativeName,
                                style = MaterialTheme.typography.labelSmall,
                                color = accents.goldSoft,
                                maxLines = 1
                            )
                        }
                    }
                    Icon(
                        imageVector = EnbeesIcons.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Music Taste & Discovery Card
        item {
            val savedGenres = remember(preferences.favoriteGenresCsv) {
                preferences.favoriteGenresCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
            }
            val savedArtists = remember(preferences.favoriteArtistsCsv) {
                preferences.favoriteArtistsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
            }
            EnbeesSurfaceCard(
                modifier = Modifier
                    .clickable { onOpenTasteEditor() }
                    .testTag("settings_taste_selector")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = EnbeesIcons.MusicNote,
                        contentDescription = null,
                        tint = accents.goldAccent
                    )
                    Text(
                        text = strings.tasteSettingsTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = accents.goldSoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = EnbeesIcons.ChevronRight,
                        contentDescription = strings.tasteEditAction,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("settings_taste_edit_button")
                    )
                }

                if (savedGenres.isNotEmpty() || savedArtists.isNotEmpty()) {
                    val summaryParts = buildList {
                        if (savedGenres.isNotEmpty()) {
                            add("${strings.tasteGenresLabel}: ${savedGenres.take(4).joinToString(", ")}")
                        }
                        if (savedArtists.isNotEmpty()) {
                            add("${strings.tasteArtistsLabel}: ${savedArtists.take(4).joinToString(", ")}")
                        }
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = accents.hiResGoldBg,
                        border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = summaryParts.joinToString("\n"),
                            style = MaterialTheme.typography.bodySmall,
                            color = accents.goldSoft,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }
        item {
            EnbeesSurfaceCard(modifier = Modifier.testTag("settings_power_data_card")) {
                SettingsSectionHeader(
                    icon = EnbeesIcons.Sparkles,
                    title = if (currentLang == AppLanguage.INDONESIAN) {
                        "Hemat Daya & Data"
                    } else {
                        "Power & Data Saver"
                    }
                )

                SettingsToggleRow(
                    title = strings.powerDataSaverTitle,
                    subtitle = strings.powerDataSaverDesc,
                    checked = preferences.powerDataSaverEnabled,
                    onCheckedChange = onTogglePowerDataSaver,
                    switchModifier = Modifier.testTag("settings_power_data_saver_switch")
                )

                AnimatedVisibility(visible = preferences.aiOptimizationSummary.isNotBlank()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = accents.hiResGoldBg,
                        border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.55f))
                    ) {
                        Text(
                            text = preferences.aiOptimizationSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Button(
                    onClick = onOptimizeBatteryAndDataWithAi,
                    enabled = !isOptimizingPowerAi,
                    colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_ai_optimize_power_button")
                ) {
                    if (isOptimizingPowerAi) {
                        EnbeesLoadingIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = strings.optimizingWithAiLabel,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = EnbeesIcons.Sparkles,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = strings.optimizeWithAiButton,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }
        }

        item {
            EnbeesSurfaceCard {
                SettingsSectionHeader(
                    icon = EnbeesIcons.UpdateArrow,
                    title = if (currentLang == AppLanguage.INDONESIAN) {
                        "Pembaruan"
                    } else {
                        "Updates"
                    }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.currentVersionLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "v$appVersionName",
                        style = MaterialTheme.typography.labelLarge,
                        color = accents.goldSoft,
                        modifier = Modifier.clickable { versionTapCount += 1 }
                    )
                }

                if (devChannelVisible) SettingsToggleRow(
                    title = strings.settingsDevChannelTitle,
                    subtitle = strings.settingsDevChannelSub,
                    checked = preferences.updateChannel == "dev",
                    onCheckedChange = { onSelectUpdateChannel(if (it) "dev" else "stable") }
                )

                SettingsToggleRow(
                    title = strings.autoCheckUpdatesTitle,
                    subtitle = strings.autoCheckUpdatesDesc,
                    checked = preferences.autoCheckUpdates,
                    onCheckedChange = onToggleAutoCheckUpdates
                )

                val lastCheckedFormatted = remember(preferences.lastUpdateCheckMs) {
                    if (preferences.lastUpdateCheckMs <= 0L) {
                        strings.neverChecked
                    } else {
                        SimpleDateFormat("dd MMM yyyy • HH:mm", Locale.getDefault())
                            .format(Date(preferences.lastUpdateCheckMs))
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = strings.lastCheckedLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = lastCheckedFormatted,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                AnimatedVisibility(visible = updateCheckStatus is UpdateCheckStatus.UpToDate) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = accents.hiResGoldBg,
                        border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.6f))
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = EnbeesIcons.BadgeCheck,
                                contentDescription = null,
                                tint = accents.goldAccent
                            )
                            Column {
                                Text(
                                    text = strings.upToDateTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = accents.goldSoft
                                )
                                Text(
                                    text = strings.upToDateDesc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                when (val status = updateCheckStatus) {
                    is UpdateCheckStatus.Available -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = accents.hiResGoldBg,
                            border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.6f))
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = EnbeesIcons.UpdateArrow,
                                        contentDescription = null,
                                        tint = accents.goldAccent
                                    )
                                    Column {
                                        Text(
                                            text = strings.updateAvailableTitle,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = accents.goldSoft
                                        )
                                        Text(
                                            text = "v${status.versionName}" +
                                                if (status.apkSizeBytes > 0L) {
                                                    " • " + String.format(
                                                        Locale.US,
                                                        "%.1f MB",
                                                        status.apkSizeBytes / 1024.0 / 1024.0
                                                    )
                                                } else {
                                                    ""
                                                },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Button(
                                    onClick = onDownloadUpdate,
                                    colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("download_update_button")
                                ) {
                                    Icon(
                                        imageVector = EnbeesIcons.UpdateArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = strings.updateDownloadInstallButton,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    is UpdateCheckStatus.Downloading -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = accents.hiResGoldBg,
                            border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.6f))
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "${strings.updateDownloadingLabel} v${status.versionName} • ${status.progressPercent}%",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = accents.goldSoft
                                )
                                LinearProgressIndicator(
                                    progress = { status.progressPercent.coerceIn(0, 100) / 100f },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = accents.goldAccent,
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                                )
                                if (status.totalBytes > 0L) {
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "%.1f / %.1f MB",
                                            status.downloadedBytes / 1024.0 / 1024.0,
                                            status.totalBytes / 1024.0 / 1024.0
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    is UpdateCheckStatus.ReadyToInstall -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = accents.hiResGoldBg,
                            border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.6f))
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "${strings.updateReadyTitle} (v${status.versionName})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = accents.goldSoft
                                )
                                Button(
                                    onClick = onInstallUpdate,
                                    colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("install_update_button")
                                ) {
                                    Text(
                                        text = strings.updateInstallButton,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    is UpdateCheckStatus.Error -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(
                                0.75.dp,
                                MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = strings.updateErrorTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = status.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    else -> Unit
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onCheckForUpdates,
                        enabled = updateCheckStatus !is UpdateCheckStatus.Checking &&
                            updateCheckStatus !is UpdateCheckStatus.Downloading,
                        colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("check_updates_button")
                    ) {
                        if (updateCheckStatus is UpdateCheckStatus.Checking) {
                            EnbeesLoadingIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = strings.checkingUpdatesLabel,
                                color = MaterialTheme.colorScheme.onPrimary,
                                maxLines = 1
                            )
                        } else {
                            Text(
                                text = strings.checkUpdatesButton,
                                color = MaterialTheme.colorScheme.onPrimary,
                                maxLines = 1
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { showChangelogDialog = true },
                        border = BorderStroke(1.dp, accents.goldAccent.copy(alpha = 0.6f)),
                        modifier = Modifier.testTag("changelog_button")
                    ) {
                        Icon(
                            imageVector = EnbeesIcons.Sparkles,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = accents.goldAccent
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.changelogButton, color = accents.goldSoft)
                    }
                }
            }
        }

        item {
            val uriHandler = LocalUriHandler.current
            val supportMaterial = materialForTheme(LocalAppThemeOption.current)
            EnbeesSurfaceCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = supportMaterial.cardRadius,
                borderColor = accents.goldAccent.copy(alpha = 0.55f),
                borderWidth = supportMaterial.borderWidth,
                contentPadding = 16.dp
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = EnbeesIcons.Coffee,
                        contentDescription = null,
                        modifier = Modifier.size(30.dp),
                        tint = accents.goldAccent
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = strings.supportTrakteerTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        color = accents.goldSoft
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = strings.supportTrakteerDesc,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = { uriHandler.openUri("https://teer.id/enbees_music") },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accents.goldAccent,
                            contentColor = Color(0xFF241708)
                        ),
                        modifier = Modifier.testTag("trakteer_support_button")
                    ) {
                        Text(
                            text = strings.supportTrakteerButton,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        item {
            EnbeesDramaticTributeCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                onOpenFullScreen = { showFullDedicationDialog = true }
            )
        }

        item { Spacer(modifier = Modifier.height(88.dp)) }
    }

    if (showThemePickerDialog) {
        AlertDialog(
            onDismissRequest = { showThemePickerDialog = false },
            icon = {
                Icon(
                    imageVector = EnbeesIcons.Palette,
                    contentDescription = null,
                    tint = accents.goldAccent
                )
            },
            title = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = strings.darkThemeTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(AppThemeOption.entries, key = { it.name }) { option ->
                        val info = remember(option, currentLang) { themeDisplayInfo(option, currentLang) }
                        val isSelected = option == activeTheme
                        val optionShape = shapesForTheme(option).medium
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(optionShape)
                                .clickable {
                                    onSelectTheme(option)
                                    showThemePickerDialog = false
                                }
                                .testTag("theme_option_${option.name.lowercase()}"),
                            shape = optionShape,
                            color = if (isSelected) accents.hiResGoldBg else MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(
                                width = if (isSelected) 1.dp else 0.5.dp,
                                color = if (isSelected) accents.goldAccent else MaterialTheme.colorScheme.outlineVariant
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ThemeSwatchDots(theme = option)
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = info.title,
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontFamily = displayFontForTheme(option)
                                            ),
                                            color = if (isSelected) accents.goldSoft else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                                        ) {
                                            Text(
                                                text = info.isDarkLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = info.subtitle,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = bodyFontForTheme(option)
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = EnbeesIcons.BadgeCheck,
                                        contentDescription = null,
                                        tint = accents.goldAccent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemePickerDialog = false }) {
                    Text(strings.close)
                }
            }
        )
    }

    if (showLanguagePickerDialog) {
        AlertDialog(
            onDismissRequest = { showLanguagePickerDialog = false },
            icon = {
                Icon(
                    imageVector = EnbeesIcons.Globe,
                    contentDescription = null,
                    tint = accents.goldAccent
                )
            },
            title = {
                Text(
                    text = strings.languageSectionTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(AppLanguage.entries, key = { it.code }) { lang ->
                        val isSelected = lang == currentLang
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onSelectLanguage(lang)
                                    showLanguagePickerDialog = false
                                }
                                .testTag("language_option_${lang.code}"),
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) accents.hiResGoldBg else MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(
                                width = if (isSelected) 1.dp else 0.5.dp,
                                color = if (isSelected) accents.goldAccent else MaterialTheme.colorScheme.outlineVariant
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isSelected) accents.goldAccent else MaterialTheme.colorScheme.surfaceContainerHighest
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = lang.flagBadge,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = lang.nativeName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (isSelected) accents.goldSoft else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = lang.regionLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = EnbeesIcons.BadgeCheck,
                                        contentDescription = null,
                                        tint = accents.goldAccent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguagePickerDialog = false }) {
                    Text(strings.close)
                }
            }
        )
    }

    if (showFullDedicationDialog) {
        DedicationFullScreenDialog(onDismiss = { showFullDedicationDialog = false })
    }

    if (showChangelogDialog) {
        AboutChangelogDialog(onDismiss = { showChangelogDialog = false })
    }
}

/**
 * One section header for every settings card: gold icon badge first,
 * then a short title. Keeps the page icon-first with minimal text.
 */
@Composable
private fun SettingsSectionHeader(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String
) {
    val accents = LocalEnbeesAccents.current
    val material = materialForTheme(LocalAppThemeOption.current)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(material.badgeRadius))
                .background(accents.hiResGoldBg)
                .border(
                    width = 0.75.dp,
                    color = accents.goldAccent.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(material.badgeRadius)
                )
                .padding(8.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accents.goldAccent,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = accents.goldSoft
        )
    }
}

/**
 * One custom-photo slot row: thumbnail when a photo is set, pick/change
 * opens the system photo picker (no storage permission needed), delete
 * removes the copied photo and restores the normal backdrop.
 */
@Composable
private fun CustomWallpaperRow(
    title: String,
    subtitle: String,
    slot: CustomWallpaperSlot,
    version: Long,
    isIndonesian: Boolean,
    onPick: (Uri) -> Unit,
    onClear: () -> Unit,
    testTagPrefix: String
) {
    val accents = LocalEnbeesAccents.current
    val bitmap = rememberCustomWallpaperBitmap(slot, version)
    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) onPick(uri) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = EnbeesIcons.Palette,
                    contentDescription = null,
                    tint = accents.goldAccent
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TextButton(
            onClick = { picker.launch("image/*") },
            modifier = Modifier.testTag(testTagPrefix + "_pick")
        ) {
            Text(
                text = when {
                    bitmap != null && isIndonesian -> "Ganti"
                    bitmap != null -> "Change"
                    isIndonesian -> "Pilih Foto"
                    else -> "Pick Photo"
                },
                color = accents.goldAccent
            )
        }
        if (bitmap != null) {
            TextButton(
                onClick = onClear,
                modifier = Modifier.testTag(testTagPrefix + "_clear")
            ) {
                Text(
                    text = if (isIndonesian) "Hapus" else "Remove",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ThemeSwatchDots(theme: AppThemeOption) {
    val (gradTop, gradMid, gradBottom) = remember(theme) { backgroundGradientColorsFor(theme) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((-5).dp)
    ) {
        Box(
            modifier = Modifier
                .width(26.dp)
                .height(18.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(gradTop, gradMid, gradBottom)
                    )
                )
        )
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(CircleShape)
                .background(theme.previewPrimary)
        )
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(CircleShape)
                .background(theme.previewSecondary)
        )
    }
}

@Composable
private fun GoogleGLogoBadge(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = Color.White,
        border = BorderStroke(0.75.dp, Color(0xFFE0E0E0))
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            GoogleGLogoIcon(modifier = Modifier.fillMaxSize(0.58f))
        }
    }
}

@Composable
private fun GoogleGLogoIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val strokeWidth = size.minDimension * 0.22f
        val inset = strokeWidth / 2f
        val arcTopLeft = Offset(inset, inset)
        val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)

        drawArc(
            color = Color(0xFFEA4335),
            startAngle = -150f,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        drawArc(
            color = Color(0xFFFBBC05),
            startAngle = 145f,
            sweepAngle = 65f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        drawArc(
            color = Color(0xFF34A853),
            startAngle = 40f,
            sweepAngle = 105f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        drawArc(
            color = Color(0xFF4285F4),
            startAngle = -5f,
            sweepAngle = 50f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        val centerY = size.height / 2f
        drawLine(
            color = Color(0xFF4285F4),
            start = Offset(size.width * 0.50f, centerY),
            end = Offset(size.width - inset * 0.35f, centerY),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Butt
        )
    }
}
