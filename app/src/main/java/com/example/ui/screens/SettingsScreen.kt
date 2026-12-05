package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.data.local.UserAudioPreferences
import com.example.data.online.GoogleAccountState
import com.example.ui.UpdateCheckStatus
import com.example.ui.i18n.AppLanguage
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.i18n.themeDisplayInfo
import com.example.ui.theme.AppThemeOption
import com.example.ui.theme.LocalEnbeesAccents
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
    accountState: GoogleAccountState = GoogleAccountState(),
    onSignInWithGoogle: () -> Unit = {},
    onSignOutGoogle: () -> Unit = {}
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    val currentLang = AppLanguage.fromCode(preferences.appLanguageCode)
    val activeThemeInfo = remember(activeTheme, currentLang) {
        themeDisplayInfo(activeTheme, currentLang)
    }

    var showThemePickerDialog by remember { mutableStateOf(false) }
    var showLanguagePickerDialog by remember { mutableStateOf(false) }
    var showFullDedicationDialog by remember { mutableStateOf(false) }
    var showChangelogDialog by remember { mutableStateOf(false) }

    LaunchedEffect(preferences.autoCheckUpdates) {
        if (preferences.autoCheckUpdates && updateCheckStatus is UpdateCheckStatus.Idle) {
            onCheckForUpdates()
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surface
                    )
                )
            ),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        item {
            Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.settingsTitle,
                        style = MaterialTheme.typography.displaySmall,
                        color = accents.goldSoft
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = accents.hiResGoldBg,
                        border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.55f))
                    ) {
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelSmall,
                            color = accents.goldSoft,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = strings.settingsSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Appearance, Theme Popup Selector & Playback Priority
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.75.dp, accents.cardBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = strings.appearanceSectionTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = accents.goldSoft
                    )

                    // Compact Theme Selector Row -> Opens 10-Theme Popup
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { showThemePickerDialog = true }
                            .testTag("settings_theme_selector"),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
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
                                imageVector = Icons.Outlined.Palette,
                                contentDescription = null,
                                tint = accents.goldAccent
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = strings.darkThemeTitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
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
                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.HighQuality,
                            contentDescription = null,
                            tint = accents.goldAccent
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(strings.hiResSortTitle, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                strings.hiResSortDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = preferences.prioritizeHiResSort,
                            onCheckedChange = onTogglePrioritizeHiRes,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = accents.goldAccent
                            ),
                            modifier = Modifier.testTag("settings_hires_sort_switch")
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lyrics,
                            contentDescription = null,
                            tint = accents.goldAccent
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(strings.autoFetchLyricsTitle, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                strings.autoFetchLyricsDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = preferences.autoFetchLyrics,
                            onCheckedChange = onToggleAutoFetchLyrics,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = accents.goldAccent
                            ),
                            modifier = Modifier.testTag("settings_auto_lyrics_switch")
                        )
                    }
                }
            }
        }

        // Compact Language Selector -> Opens Popup Dialog
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .clickable { showLanguagePickerDialog = true }
                    .testTag("settings_language_selector"),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.75.dp, accents.cardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Language,
                        contentDescription = null,
                        tint = accents.goldAccent
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = strings.languageSectionTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = accents.goldSoft
                        )
                        Text(
                            text = strings.languageSectionDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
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
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Native Google Account Sign-In Card (Login notifications & controls live only in Settings)
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .testTag("settings_google_account"),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    width = if (accountState.isSignedIn) 1.dp else 0.75.dp,
                    color = if (accountState.isSignedIn) accents.goldAccent.copy(alpha = 0.6f) else accents.cardBorder
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        GoogleGLogoBadge(modifier = Modifier.size(36.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = strings.googleSignInTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = accents.goldSoft
                                )
                                if (accountState.isSignedIn) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = accents.hiResGoldBg,
                                        border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.65f)),
                                        modifier = Modifier.testTag("google_login_active_badge")
                                    ) {
                                        Text(
                                            text = strings.googleSignedInActive,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = accents.goldSoft,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = if (accountState.isSignedIn) {
                                    listOf(accountState.displayName, accountState.email)
                                        .filter { it.isNotBlank() }
                                        .joinToString(" • ")
                                        .ifBlank { strings.googleSignedInActive }
                                } else {
                                    strings.googleSignInSubtitle
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (accountState.isSignedIn) {
                        OutlinedButton(
                            onClick = onSignOutGoogle,
                            border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_google_signout_button")
                        ) {
                            Text(strings.googleSignOutButton, color = accents.goldSoft)
                        }
                    } else {
                        OutlinedButton(
                            onClick = onSignInWithGoogle,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, accents.goldAccent.copy(alpha = 0.65f)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_google_signin_button")
                        ) {
                            GoogleGLogoIcon(modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = strings.googleSignInButton,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // Update System Card
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.75.dp, accents.cardBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SystemUpdate,
                            contentDescription = null,
                            tint = accents.goldAccent
                        )
                        Column {
                            Text(
                                text = strings.updateSectionTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = accents.goldSoft
                            )
                            Text(
                                text = strings.updateSectionDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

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
                            text = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.labelLarge,
                            color = accents.goldSoft
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = strings.updateChannelLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = preferences.updateChannel == "stable",
                                onClick = { onSelectUpdateChannel("stable") },
                                label = { Text(strings.channelStable) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = accents.goldAccent,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.testTag("update_channel_stable")
                            )
                            FilterChip(
                                selected = preferences.updateChannel == "beta",
                                onClick = { onSelectUpdateChannel("beta") },
                                label = { Text(strings.channelBeta) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = accents.goldAccent,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.testTag("update_channel_beta")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(strings.autoCheckUpdatesTitle, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                strings.autoCheckUpdatesDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = preferences.autoCheckUpdates,
                            onCheckedChange = onToggleAutoCheckUpdates,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = accents.goldAccent
                            )
                        )
                    }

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
                                    imageVector = Icons.Outlined.Verified,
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onCheckForUpdates,
                            enabled = updateCheckStatus !is UpdateCheckStatus.Checking,
                            colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("check_updates_button")
                        ) {
                            if (updateCheckStatus is UpdateCheckStatus.Checking) {
                                CircularProgressIndicator(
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
                                imageVector = Icons.Outlined.NewReleases,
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
        }

        // Dedication / Opening Tribute Card (adapts to selected theme; tap for full-screen view)
        item {
            Spacer(modifier = Modifier.height(6.dp))
            EnbeesDramaticTributeCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                onOpenFullScreen = { showFullDedicationDialog = true }
            )
        }

        item { Spacer(modifier = Modifier.height(88.dp)) }
    }

    // 10-Theme Popup Picker Dialog
    if (showThemePickerDialog) {
        AlertDialog(
            onDismissRequest = { showThemePickerDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.Palette,
                    contentDescription = null,
                    tint = accents.goldAccent
                )
            },
            title = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = strings.darkThemeTitle,
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = strings.darkThemeDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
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
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onSelectTheme(option)
                                    showThemePickerDialog = false
                                }
                                .testTag("theme_option_${option.name.lowercase()}"),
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
                                            style = MaterialTheme.typography.titleSmall,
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
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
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

    // 6-Language Popup Picker Dialog
    if (showLanguagePickerDialog) {
        AlertDialog(
            onDismissRequest = { showLanguagePickerDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.Language,
                    contentDescription = null,
                    tint = accents.goldAccent
                )
            },
            title = {
                Text(
                    text = strings.languageSectionTitle,
                    style = MaterialTheme.typography.headlineSmall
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
                                        imageVector = Icons.Filled.CheckCircle,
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

    // Full-Screen Dedication / Salam Pembuka View
    if (showFullDedicationDialog) {
        Dialog(
            onDismissRequest = { showFullDedicationDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.background,
                                MaterialTheme.colorScheme.surface,
                                MaterialTheme.colorScheme.background
                            )
                        )
                    )
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accents.goldAccent.copy(alpha = 0.20f),
                                accents.goldAccent.copy(alpha = 0.05f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.28f),
                            radius = size.width * 0.95f
                        )
                    )
                }

                IconButton(
                    onClick = { showFullDedicationDialog = false },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("dedication_fullscreen_close")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = strings.close,
                        tint = accents.goldSoft
                    )
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .widthIn(max = 520.dp)
                        .padding(horizontal = 28.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    EnbeesDedicationContent()
                }
            }
        }
    }

    if (showChangelogDialog) {
        AlertDialog(
            onDismissRequest = { showChangelogDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.NewReleases,
                    contentDescription = null,
                    tint = accents.goldAccent
                )
            },
            title = {
                Text(
                    text = strings.changelogTitle,
                    style = MaterialTheme.typography.headlineSmall
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = strings.changelogBody,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showChangelogDialog = false }) {
                    Text(strings.close)
                }
            }
        )
    }
}

@Composable
private fun ThemeSwatchDots(theme: AppThemeOption) {
    Row(horizontalArrangement = Arrangement.spacedBy((-4).dp)) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(CircleShape)
                .background(theme.previewBg)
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
private fun EnbeesDramaticTributeCard(
    modifier: Modifier = Modifier,
    onOpenFullScreen: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val goldGlow = accents.goldAccent

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .clickable(onClick = onOpenFullScreen)
            .testTag("enbees_dramatic_tribute_card"),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(
                listOf(
                    accents.goldAccent.copy(alpha = 0.85f),
                    accents.cardBorder,
                    accents.goldSoft.copy(alpha = 0.65f)
                )
            )
        ),
        tonalElevation = 4.dp
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // Atmospheric theme-adapted luminescence behind text
            Canvas(modifier = Modifier.matchParentSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            goldGlow.copy(alpha = 0.16f),
                            goldGlow.copy(alpha = 0.04f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.18f),
                        radius = size.width * 0.85f
                    )
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                EnbeesDedicationContent()
            }
        }
    }
}

@Composable
private fun EnbeesDedicationContent() {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    val displayFamily = MaterialTheme.typography.headlineMedium.fontFamily
    val bodyFamily = MaterialTheme.typography.bodyLarge.fontFamily

    // Emblem + Hairlines
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth(0.75f)
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = accents.goldAccent.copy(alpha = 0.45f)
        )
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(accents.hiResGoldBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.GraphicEq,
                contentDescription = null,
                tint = accents.goldAccent,
                modifier = Modifier.size(24.dp)
            )
        }
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = accents.goldAccent.copy(alpha = 0.45f)
        )
    }

    // 1. Label Atas
    Text(
        text = strings.enbeesTributeEyebrow.uppercase(),
        fontFamily = bodyFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        letterSpacing = 3.sp,
        color = accents.goldAccent,
        textAlign = TextAlign.Center
    )

    // 2. Judul Utama
    Text(
        text = strings.enbeesTributeHeadline,
        fontFamily = displayFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        color = accents.goldSoft,
        textAlign = TextAlign.Center
    )

    // 3. Paragraf Utama
    Text(
        text = strings.enbeesTributeParagraph1,
        fontFamily = bodyFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 24.sp,
        color = accents.tributeBody,
        textAlign = TextAlign.Center
    )

    HorizontalDivider(
        modifier = Modifier.fillMaxWidth(0.4f),
        color = accents.goldAccent.copy(alpha = 0.35f)
    )

    // 4. Kalimat Penutup
    Text(
        text = strings.enbeesTributeClosing,
        fontFamily = displayFamily,
        fontWeight = FontWeight.Normal,
        fontStyle = FontStyle.Italic,
        fontSize = 18.sp,
        lineHeight = 26.sp,
        color = accents.tributeBody,
        textAlign = TextAlign.Center
    )

    // 5. Tanda Tangan / Badge Bawah
    Surface(
        shape = RoundedCornerShape(50),
        color = accents.hiResGoldBg,
        border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = accents.goldAccent,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = strings.enbeesPledgeBadge,
                fontFamily = bodyFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                color = accents.goldSoft,
                textAlign = TextAlign.Center
            )
        }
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

        // Top Red Arc
        drawArc(
            color = Color(0xFFEA4335),
            startAngle = -150f,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        // Left Yellow Arc
        drawArc(
            color = Color(0xFFFBBC05),
            startAngle = 145f,
            sweepAngle = 65f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        // Bottom Green Arc
        drawArc(
            color = Color(0xFF34A853),
            startAngle = 40f,
            sweepAngle = 105f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        // Right Blue Arc
        drawArc(
            color = Color(0xFF4285F4),
            startAngle = -5f,
            sweepAngle = 50f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        // Horizontal Blue Crossbar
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
