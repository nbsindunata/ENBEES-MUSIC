package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.DailyListeningEntity
import com.example.data.local.TrackEntity
import com.example.ui.components.AlbumArtImage
import com.example.ui.components.EnbeesSurfaceCard
import com.example.ui.components.FormatSpecBadge
import com.example.ui.formatListeningDurationReadable
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalEnbeesAccents

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InsightsScreen(
    sessionListenedMs: Long,
    todayListenedMs: Long,
    totalAllTimeMs: Long,
    reminderMinutes: Int,
    recentDays: List<DailyListeningEntity>,
    longestPlayedTracks: List<TrackEntity>,
    onSetReminderMinutes: (Int) -> Unit,
    onResetSessionTimer: () -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        insightsStatsSection(
            sessionListenedMs = sessionListenedMs,
            todayListenedMs = todayListenedMs,
            totalAllTimeMs = totalAllTimeMs,
            reminderMinutes = reminderMinutes,
            recentDays = recentDays,
            longestPlayedTracks = longestPlayedTracks,
            onSetReminderMinutes = onSetReminderMinutes,
            onResetSessionTimer = onResetSessionTimer,
            onPlayTrack = onPlayTrack
        )
        item { Spacer(modifier = Modifier.height(84.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.insightsStatsSection(
    sessionListenedMs: Long,
    todayListenedMs: Long,
    totalAllTimeMs: Long,
    reminderMinutes: Int,
    recentDays: List<DailyListeningEntity>,
    longestPlayedTracks: List<TrackEntity>,
    onSetReminderMinutes: (Int) -> Unit,
    onResetSessionTimer: () -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit
) {
    val maxPlayedMs = (longestPlayedTracks.maxOfOrNull { it.totalPlayedMs } ?: 1L).coerceAtLeast(1L)

    item(key = "stats_section_header") {
        val accents = LocalEnbeesAccents.current
        val strings = LocalAppStrings.current
        Column(
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .testTag("stats_section_header")
        ) {
            Text(
                text = strings.insightsTitle,
                style = MaterialTheme.typography.displaySmall,
                color = accents.goldSoft
            )
            Text(
                text = strings.insightsSubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

        // Hero Banner Card with Live Listening Telemetry
        item(key = "stats_hero_card") {
            val accents = LocalEnbeesAccents.current
            val strings = LocalAppStrings.current
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.78f),
                border = BorderStroke(1.dp, accents.goldAccent.copy(alpha = 0.5f))
            ) {
                Box(modifier = Modifier.height(176.dp)) {
                    Image(
                        painter = painterResource(id = R.drawable.img_hires_hero_banner),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.background.copy(alpha = 0.90f),
                                        MaterialTheme.colorScheme.background.copy(alpha = 0.60f)
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = strings.activeSessionNow,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = accents.goldAccent
                                )
                                Text(
                                    text = formatListeningDurationReadable(sessionListenedMs),
                                    style = MaterialTheme.typography.displaySmall,
                                    color = accents.goldSoft
                                )
                            }
                            IconButton(
                                onClick = onResetSessionTimer,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.8f))
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = strings.resetSessionTimerDesc,
                                    tint = accents.goldAccent
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(24.dp)
                        ) {
                            Column {
                                Text(
                                    text = strings.todayLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = formatListeningDurationReadable(todayListenedMs),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Column {
                                Text(
                                    text = strings.totalLibraryLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = formatListeningDurationReadable(totalAllTimeMs),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        // Listening Reminder Config Card
        item(key = "stats_reminder_card") {
            val accents = LocalEnbeesAccents.current
            val strings = LocalAppStrings.current
            EnbeesSurfaceCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Timer,
                            contentDescription = null,
                            tint = accents.goldAccent
                        )
                        Text(
                            text = strings.reminderTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = accents.goldSoft
                        )
                    }
                    Text(
                        text = if (reminderMinutes > 0) {
                            String.format(strings.reminderActiveFormat, reminderMinutes)
                        } else {
                            strings.reminderOff
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (reminderMinutes > 0) {
                        val targetMs = reminderMinutes * 60_000L
                        val progress = (sessionListenedMs.toFloat() / targetMs.toFloat()).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = accents.goldAccent,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        )
                    }

                    val options = listOf(0 to strings.reminderOffOption, 30 to "30 mnt", 45 to "45 mnt", 60 to "60 mnt", 90 to "90 mnt", 120 to "120 mnt")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        options.forEach { (mins, label) ->
                            FilterChip(
                                selected = reminderMinutes == mins,
                                onClick = { onSetReminderMinutes(mins) },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = accents.goldAccent,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.testTag("reminder_chip_$mins")
                            )
                        }
                    }
                }
            }
        }

        // 7-Day Activity Chart
        if (recentDays.isNotEmpty()) {
            item(key = "stats_daily_chart") {
                val accents = LocalEnbeesAccents.current
                val strings = LocalAppStrings.current
                EnbeesSurfaceCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = strings.dailyActivityTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val ordered = recentDays.reversed()
                        val maxDayMs = (ordered.maxOfOrNull { it.totalListenedMs } ?: 1L).coerceAtLeast(1L)
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(80.dp)
                        ) {
                            val barCount = ordered.size.coerceAtLeast(1)
                            val slotW = size.width / barCount
                            val barW = (slotW * 0.45f).coerceAtMost(36f)
                            ordered.forEachIndexed { idx, day ->
                                val ratio = (day.totalListenedMs.toFloat() / maxDayMs.toFloat()).coerceIn(0.08f, 1f)
                                val barH = size.height * ratio
                                val left = idx * slotW + (slotW - barW) / 2f
                                drawRoundRect(
                                    color = accents.goldAccent,
                                    topLeft = Offset(left, size.height - barH),
                                    size = Size(barW, barH),
                                    cornerRadius = CornerRadius(10f, 10f)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceAround
                        ) {
                            ordered.forEach { day ->
                                Text(
                                    text = day.dateKey.takeLast(5),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Longest Played Favorites Leaderboard
        item(key = "stats_leaderboard_heading") {
            val accents = LocalEnbeesAccents.current
            val strings = LocalAppStrings.current
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.EmojiEvents,
                    contentDescription = null,
                    tint = accents.goldAccent
                )
                Text(
                    text = strings.longestPlayedHeading,
                    style = MaterialTheme.typography.titleLarge,
                    color = accents.goldSoft
                )
            }
        }

        if (longestPlayedTracks.isEmpty()) {
            item(key = "stats_leaderboard_empty") {
                val strings = LocalAppStrings.current
                EnbeesSurfaceCard(cornerRadius = 18.dp, contentPadding = 18.dp) {
                    Text(
                        text = strings.longestPlayedEmpty,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            itemsIndexed(longestPlayedTracks, key = { idx, t -> "stats_lb_${idx}_${t.stableId}" }) { idx, track ->
                val accents = LocalEnbeesAccents.current
                val strings = LocalAppStrings.current
                val ratio = (track.totalPlayedMs.toFloat() / maxPlayedMs.toFloat()).coerceIn(0.05f, 1f)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onPlayTrack(track, longestPlayedTracks) },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.78f),
                    border = BorderStroke(
                        width = if (idx < 3) 1.dp else 0.5.dp,
                        color = if (idx < 3) accents.goldAccent.copy(alpha = 0.55f) else accents.cardBorder
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(if (idx < 3) accents.goldAccent else MaterialTheme.colorScheme.surfaceContainerHighest),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "#${idx + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (idx < 3) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            AlbumArtImage(
                                track = track,
                                modifier = Modifier.size(44.dp),
                                cornerRadius = 10.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    FormatSpecBadge(track = track)
                                    Text(
                                        text = String.format(strings.playsCountFormat, track.playCount),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = formatListeningDurationReadable(track.totalPlayedMs),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = accents.goldSoft
                                )
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = strings.play,
                                    tint = accents.goldAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        LinearProgressIndicator(
                            progress = { ratio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = accents.goldAccent,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        )
                    }
                }
            }
        }
    }
