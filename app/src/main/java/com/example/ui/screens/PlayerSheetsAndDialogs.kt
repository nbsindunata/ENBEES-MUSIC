package com.example.ui.screens


import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.BluetoothAudio
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Speaker
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.LyricsEntity
import com.example.data.local.TrackEntity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.ui.platform.LocalContext
import com.example.data.lyrics.EnbeesLyricsCommunity
import com.example.data.lyrics.LrcParser
import com.example.data.lyrics.LrcLibTrackDto
import com.example.data.lyrics.LocalLyricsCalibration
import com.example.data.lyrics.LocalLyricsSyncPhase
import com.example.player.AudioOutputState
import com.example.ui.components.AlbumArtImage
import com.example.ui.components.EnbeesIcons
import com.example.ui.displayArtist
import com.example.ui.displayTitle
import com.example.ui.formatDurationClock
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.technicalSummary
import com.example.ui.theme.LocalEnbeesAccents
import com.example.viewmodel.EqUiState
import com.example.viewmodel.LyricsUiStatus
import com.example.viewmodel.PlaybackRepeatMode
import com.example.viewmodel.PlaybackShuffleMode
import com.example.viewmodel.PlayerUiState
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsToolsBottomSheet(
    track: TrackEntity,
    lyrics: LyricsEntity?,
    hasSyncedLyrics: Boolean,
    localLyricsCalibration: LocalLyricsCalibration?,
    onShiftManualLyricsOffset: (Long) -> Unit = {},
    onFetchOnline: () -> Unit,
    onOpenSearchDialog: () -> Unit,
    onImportLrc: () -> Unit,
    onOpenManualEdit: () -> Unit,
    onDismiss: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = lyrics?.source?.let { String.format(Locale.US, strings.lyricsSourceFormat, it) }
                    ?: "Lyrics Source & Tools",
                style = MaterialTheme.typography.titleMedium,
                color = accents.goldSoft,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${track.displayTitle()} • ${track.displayArtist()}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))

            SheetActionRow(
                icon = Icons.Outlined.CloudDownload,
                title = strings.fetchOnlineLyrics,
                subtitle = "Revisi Enbees Music • YouLyPlus • LRCLIB • Lyrics.ovh",
                onClick = {
                    onDismiss()
                    onFetchOnline()
                },
                modifier = Modifier.testTag("lyrics_header_fetch_online")
            )
            SheetActionRow(
                icon = Icons.Outlined.Search,
                title = "Cari Lirik Online",
                subtitle = "Pilih kandidat lirik dari database LRCLIB",
                onClick = {
                    onDismiss()
                    onOpenSearchDialog()
                }
            )
            SheetActionRow(
                icon = Icons.Outlined.FileOpen,
                title = "Impor file .lrc",
                subtitle = "Gunakan file lirik tersinkron lokal",
                onClick = {
                    onDismiss()
                    onImportLrc()
                }
            )
            SheetActionRow(
                icon = Icons.Outlined.EditNote,
                title = "Edit / Tempel Lirik",
                subtitle = "Format LRC maupun teks biasa",
                onClick = {
                    onDismiss()
                    onOpenManualEdit()
                }
            )

            if (hasSyncedLyrics) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    text = strings.localLyricsSyncTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = accents.goldAccent
                )
                Text(
                    text = when (localLyricsCalibration?.phase) {
                        LocalLyricsSyncPhase.CALIBRATED -> strings.localLyricsSyncCalibrated
                        LocalLyricsSyncPhase.UNAVAILABLE -> strings.localLyricsSyncUnavailable
                        else -> strings.localLyricsSyncListening
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("lyrics_local_sync_status")
                )
                val manualOffsetMs = localLyricsCalibration?.manualOffsetMs ?: 0L
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = strings.manualLyricsOffsetTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = accents.goldAccent
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "%+.1fs",
                            manualOffsetMs / 1000f
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("lyrics_manual_offset_value")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(
                        onClick = { onShiftManualLyricsOffset(-500L) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("lyrics_manual_offset_earlier")
                    ) {
                        Icon(Icons.Filled.Remove, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.manualLyricsOffsetEarlier)
                    }
                    TextButton(
                        onClick = { onShiftManualLyricsOffset(500L) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("lyrics_manual_offset_later")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.manualLyricsOffsetLater)
                    }
                    if (manualOffsetMs != 0L) {
                        TextButton(
                            onClick = { onShiftManualLyricsOffset(-manualOffsetMs) },
                            modifier = Modifier.testTag("lyrics_manual_offset_reset")
                        ) {
                            Text(strings.manualLyricsOffsetReset)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioOutputAndOptionsSheet(
    track: TrackEntity,
    playbackState: PlayerUiState,
    equalizerState: EqUiState,
    audioOutputState: AudioOutputState,
    selectedLayout: PlayerLayoutStyle,
    downloadProgress: Int?,
    isDownloaded: Boolean,
    onOpenLayoutPicker: () -> Unit,
    onOpenAudioPipeline: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onOpenEqualizer: () -> Unit,
    onCycleRepeat: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownloadTrack: (() -> Unit)?,
    onOpenLyricsTools: () -> Unit,
    onDismiss: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    val isIndonesian = strings.close.equals("Tutup", ignoreCase = true)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val outputIcon = outputCategoryIcon(audioOutputState.category)
    val signalBadge = if (equalizerState.bitPerfectMode) {
        "BIT-PERFECT • ${track.technicalSummary()}"
    } else {
        "DSP ${equalizerState.activePresetName.uppercase(Locale.US)} • ${track.technicalSummary()}"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.94f),
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            accents.goldAccent.copy(alpha = 0.10f),
                            Color.Transparent
                        )
                    )
                )
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.45f))
                    .border(
                        0.75.dp,
                        accents.goldAccent.copy(alpha = 0.22f),
                        RoundedCornerShape(20.dp)
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(outputIcon, contentDescription = null, tint = accents.goldAccent)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = audioOutputState.deviceLabel,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = signalBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = accents.goldSoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Slider(
                    value = audioOutputState.volumeFraction,
                    onValueChange = onVolumeChange,
                    colors = SliderDefaults.colors(
                        thumbColor = accents.goldAccent,
                        activeTrackColor = accents.goldAccent
                    ),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${(audioOutputState.volumeFraction * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider(color = accents.goldAccent.copy(alpha = 0.16f), modifier = Modifier.padding(vertical = 2.dp))

            SheetActionRow(
                icon = EnbeesIcons.LayoutGrid,
                title = if (isIndonesian) "Layout Pemutar (${PlayerLayoutStyle.entries.size} Pratinjau)" else "Player Layout (${PlayerLayoutStyle.entries.size} Previews)",
                subtitle = "${selectedLayout.title(isIndonesian)} • ${selectedLayout.subtitle(isIndonesian)}",
                onClick = {
                    onDismiss()
                    onOpenLayoutPicker()
                },
                modifier = Modifier.testTag("open_player_layout_picker_button")
            )
            SheetActionRow(
                icon = EnbeesIcons.Pipeline,
                title = "Audio Pipeline & USB DAC",
                subtitle = if (isIndonesian) "Skor fidelity, decoder, driver & sample rate" else "Fidelity score, decoder, driver & sample rate",
                onClick = {
                    onDismiss()
                    onOpenAudioPipeline()
                },
                modifier = Modifier.testTag("open_audio_pipeline_button")
            )
            SheetActionRow(
                icon = EnbeesIcons.Equalizer,
                title = "Equalizer & DSP",
                subtitle = equalizerState.activePresetName,
                onClick = {
                    onDismiss()
                    onOpenEqualizer()
                }
            )
            SheetActionRow(
                icon = if (playbackState.repeatMode == PlaybackRepeatMode.ONE) Icons.Outlined.RepeatOne else Icons.Outlined.Repeat,
                title = "Mode Ulang",
                subtitle = when (playbackState.repeatMode) {
                    PlaybackRepeatMode.OFF -> "Mati"
                    PlaybackRepeatMode.ALL -> "Ulang Semua"
                    PlaybackRepeatMode.ONE -> "Ulang Satu Lagu"
                },
                onClick = onCycleRepeat
            )
            SheetActionRow(
                icon = Icons.Outlined.Bedtime,
                title = strings.sleepTimer,
                subtitle = playbackState.sleepTimerRemainingMs?.let { formatDurationClock(it) } ?: "Nonaktif",
                onClick = {
                    onDismiss()
                    onOpenSleepTimer()
                }
            )
            SheetActionRow(
                icon = Icons.AutoMirrored.Outlined.PlaylistAdd,
                title = "Tambah ke Playlist",
                subtitle = track.displayTitle(),
                onClick = {
                    onDismiss()
                    onAddToPlaylist()
                },
                modifier = Modifier.testTag("now_playing_add_to_playlist")
            )
            if (track.isOnlineStream && onDownloadTrack != null) {
                SheetActionRow(
                    icon = if (isDownloaded) Icons.Outlined.CheckCircle else Icons.Outlined.Download,
                    title = when {
                        isDownloaded -> "Tersimpan Offline"
                        downloadProgress != null -> "Mengunduh... $downloadProgress%"
                        else -> "Unduh untuk Offline"
                    },
                    subtitle = if (isDownloaded) "Siap diputar tanpa kuota" else "Simpan file audio ke perangkat",
                    enabled = !isDownloaded && downloadProgress == null,
                    onClick = {
                        onDismiss()
                        onDownloadTrack()
                    },
                    modifier = Modifier.testTag("now_playing_download_button")
                )
            }
            SheetActionRow(
                icon = Icons.Outlined.CloudDownload,
                title = "Alat & Sumber Lirik",
                subtitle = "YouLyPlus • LRCLIB • Sinkronisasi AI • Edit",
                onClick = {
                    onDismiss()
                    onOpenLyricsTools()
                }
            )
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val accents = LocalEnbeesAccents.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(20.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.45f),
        border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.16f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(accents.goldAccent.copy(alpha = 0.12f))
                    .border(0.75.dp, accents.goldAccent.copy(alpha = 0.22f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) accents.goldAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveQueueBottomSheet(
    queue: List<TrackEntity>,
    currentIndex: Int,
    smartRecommendedIds: Set<String>,
    shuffleMode: PlaybackShuffleMode,
    onSelectIndex: (Int) -> Unit,
    onAcceptRecommendation: (TrackEntity) -> Unit,
    onRejectRecommendation: (TrackEntity) -> Unit,
    onMarkNotInterested: (TrackEntity) -> Unit = {},
    activeRadioGenreLabel: String = "",
    radioFillDiagnostic: String = "",
    onDismiss: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.queueSheetTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val modeLabel = when (shuffleMode) {
                        PlaybackShuffleMode.NORMAL -> strings.shuffleModeNormal
                        PlaybackShuffleMode.REGULAR_SHUFFLE -> strings.shuffleModeRegular
                        PlaybackShuffleMode.SMART_SHUFFLE -> "${strings.shuffleModeSmart} ✨"
                    }
                    if (radioFillDiagnostic.isNotBlank() &&
                        shuffleMode == PlaybackShuffleMode.SMART_SHUFFLE
                    ) {
                        Text(
                            text = radioFillDiagnostic,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "${queue.size} • $modeLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (shuffleMode == PlaybackShuffleMode.SMART_SHUFFLE) accents.goldAccent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text(strings.close, color = accents.goldAccent)
                }
            }

            if (activeRadioGenreLabel.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = accents.hiResGoldBg.copy(alpha = 0.72f),
                    border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.55f)),
                    modifier = Modifier.testTag("ai_radio_genre_badge")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = accents.goldAccent,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "AI Radio • $activeRadioGenreLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = accents.goldSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(queue, key = { idx, item -> "${item.stableId}_$idx" }) { index, item ->
                    val isCurrent = index == currentIndex
                    val isSmartRec = item.stableId in smartRecommendedIds
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectIndex(index) }
                            .testTag("queue_item_$index"),
                        shape = RoundedCornerShape(14.dp),
                        color = when {
                            isCurrent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                            isSmartRec -> accents.hiResGoldBg.copy(alpha = 0.55f)
                            else -> MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        border = BorderStroke(
                            width = if (isCurrent || isSmartRec) 0.9.dp else 0.5.dp,
                            color = when {
                                isCurrent -> accents.goldAccent
                                isSmartRec -> accents.goldAccent.copy(alpha = 0.55f)
                                else -> accents.cardBorder
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                AlbumArtImage(
                                    track = item,
                                    modifier = Modifier.size(44.dp),
                                    cornerRadius = 10.dp
                                )
                                if (isCurrent) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.6f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.GraphicEq,
                                            contentDescription = null,
                                            tint = accents.goldAccent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (isSmartRec) {
                                        Icon(
                                            imageVector = Icons.Filled.AutoAwesome,
                                            contentDescription = strings.smartShuffleRecBadge,
                                            tint = accents.goldAccent,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    Text(
                                        text = item.displayTitle(),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (isCurrent) accents.goldSoft else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = if (isSmartRec) {
                                        "${item.displayArtist()} • ${strings.smartShuffleRecBadge}"
                                    } else {
                                        item.displayArtist()
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isSmartRec) accents.goldSoft else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (isSmartRec) {
                                IconButton(
                                    onClick = { onAcceptRecommendation(item) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("queue_accept_rec_$index")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Add,
                                        contentDescription = strings.smartShuffleSaveAction,
                                        tint = accents.goldAccent
                                    )
                                }
                                IconButton(
                                    onClick = { onRejectRecommendation(item) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("queue_reject_rec_$index")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Remove,
                                        contentDescription = strings.smartShuffleRejectAction,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else {
                                IconButton(
                                    onClick = { onMarkNotInterested(item) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("queue_not_interested_$index")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Block,
                                        contentDescription = strings.notInterestedAction,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LyricsCandidatesDialog(
    track: TrackEntity,
    results: List<LrcLibTrackDto>,
    onApply: (String, LrcLibTrackDto) -> Unit,
    onDismiss: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pilih Lirik Online", style = MaterialTheme.typography.headlineSmall) },
        text = {
            LazyColumn(modifier = Modifier.height(280.dp)) {
                itemsIndexed(results) { _, item ->
                    val isSynced = !item.syncedLyrics.isNullOrBlank()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onApply(track.uriString, item) }
                            .padding(vertical = 10.dp)
                    ) {
                        Text(
                            text = item.trackName ?: track.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${item.sourceLabel ?: "LRCLIB"} • ${item.artistName ?: "Artis"} • " +
                                if (isSynced) "Tersinkron (.lrc)" else "Teks Biasa",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isSynced) accents.goldAccent else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
    )
}

@Composable
fun OnlineLyricsSearchDialog(
    track: TrackEntity,
    onSuggestQuery: (TrackEntity) -> String,
    onSearch: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val initialQuery = remember(track.uriString, track.title, track.artist) { onSuggestQuery(track) }
    var query by remember(track.uriString, initialQuery) { mutableStateOf(initialQuery) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cari Lirik Online", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Masukkan judul lagu dan nama artis untuk mencari lirik dari database LRCLIB online.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Judul / Artis") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    onSearch(query)
                },
                colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent)
            ) {
                Text("Cari", color = MaterialTheme.colorScheme.onPrimary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
    )
}

@Composable
fun ManualLyricsEditDialog(
    trackUri: String,
    trackTitle: String = "",
    trackArtist: String = "",
    trackAlbum: String = "",
    trackDurationMs: Long = 0L,
    lyrics: LyricsEntity?,
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val context = LocalContext.current
    var text by remember(trackUri, lyrics) {
        mutableStateOf(lyrics?.syncedLyrics?.ifBlank { lyrics.plainLyrics } ?: "")
    }
    var showUploadConfirm by remember { mutableStateOf(false) }
    var uploadError by remember { mutableStateOf<String?>(null) }
    var totalShiftMs by remember(trackUri, lyrics) { mutableStateOf(0L) }
    // Unshifted text the current total is computed from. Recomputing
    // from the base (instead of shifting the already-shifted text)
    // keeps Reset exact even after a big negative shift clamped early
    // lines at 00:00, and makes the +/-60 second cap a cap on the
    // total, not on each tap.
    var shiftBaseText by remember(trackUri, lyrics) { mutableStateOf<String?>(null) }
    var shiftInput by remember(trackUri, lyrics) { mutableStateOf("") }
    val durationSec = trackDurationMs / 1000.0

    fun applyShift(deltaMs: Long) {
        val newTotalMs = (totalShiftMs + deltaMs).coerceIn(-60_000L, 60_000L)
        if (newTotalMs == totalShiftMs) {
            uploadError = "Geser waktu maksimal ±60 detik."
            return
        }
        val base = shiftBaseText ?: text
        shiftBaseText = base
        text = LrcParser.shiftAllTimestamps(base, newTotalMs)
        totalShiftMs = newTotalMs
        uploadError = null
    }

    fun applyInputShift(sign: Long) {
        val seconds = shiftInput.trim().replace(',', '.').toDoubleOrNull()
        if (seconds == null || seconds <= 0.0 || seconds > 60.0) {
            uploadError = "Isi jumlah detik antara 0,1 sampai 60, lalu tekan − Geser atau + Geser."
            return
        }
        applyShift(sign * (seconds * 1000.0 + 0.5).toLong())
    }

    fun submitRevision() {
        // Save locally first so the revision is never lost, then open
        // the prefilled GitHub issue directly in the browser. Never a
        // share sheet: enhanced word timestamps are compacted to
        // line-level LRC inside the submission, so real songs fit the
        // URL. The app holds no GitHub credential: a token inside the
        // APK could be extracted by anyone and used to vandalise the
        // public lyrics repository, so upload is a moderated
        // submission and only appears for other users after the
        // maintainer merges it. That is why it cannot be one-tap
        // direct upload from inside the app.
        onSave(trackUri, text)
        val issueUrl = EnbeesLyricsCommunity.submissionIssueUrl(
            title = trackTitle,
            artist = trackArtist,
            album = trackAlbum,
            durationSec = durationSec,
            rawLyrics = text
        )
        val targetUrl: String
        if (issueUrl != null) {
            targetUrl = issueUrl
        } else {
            // Rare: even compacted lyrics exceed the URL limit. Copy
            // the full body and open the issue page for pasting.
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                as? ClipboardManager
            clipboard?.setPrimaryClip(
                ClipData.newPlainText(
                    "Revisi Lirik Enbees Music",
                    EnbeesLyricsCommunity.submissionBody(
                        title = trackTitle,
                        artist = trackArtist,
                        album = trackAlbum,
                        durationSec = durationSec,
                        rawLyrics = text
                    )
                )
            )
            Toast.makeText(
                context,
                "Lirik terlalu panjang, sudah disalin. Tempel di halaman GitHub.",
                Toast.LENGTH_LONG
            ).show()
            targetUrl = EnbeesLyricsCommunity.fallbackIssueUrl(trackTitle, trackArtist)
        }
        val opened = runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)))
        }.isSuccess
        if (opened) {
            showUploadConfirm = false
            onDismiss()
        } else {
            uploadError = "Browser tidak bisa dibuka. Revisi tetap tersimpan lokal."
            showUploadConfirm = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit / Tempel Lirik", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Cukup geser semua waktu sekali sampai vokal pertama pas " +
                        "(maksimal ±60 detik); seluruh lirik ikut bergeser sama, " +
                        "tidak perlu mengubah satu per satu. " +
                        "Upload Revisi membuka pengajuan langsung di browser GitHub; tampil " +
                        "untuk pengguna lain setelah disetujui pengelola.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        // Keep the shift base in step with manual edits so
                        // the displayed total and Reset stay truthful.
                        if (totalShiftMs != 0L) {
                            shiftBaseText = LrcParser.shiftAllTimestamps(it, -totalShiftMs)
                        }
                        uploadError = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    placeholder = { Text("[00:12.00] Masukkan lirik lagu...") }
                )
                val hasSyncedTimestamps = remember(text) {
                    EnbeesLyricsCommunity.isUploadableRevision(text)
                }
                if (hasSyncedTimestamps) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Geser semua waktu lirik (maks ±60 dtk)" +
                                if (totalShiftMs != 0L) {
                                    " — total ${if (totalShiftMs > 0) "+" else ""}" +
                                        String.format(Locale.US, "%.1f", totalShiftMs / 1000.0) + " dtk"
                                } else {
                                    ""
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        if (totalShiftMs != 0L) {
                            TextButton(
                                onClick = {
                                    shiftBaseText?.let { text = it }
                                    shiftBaseText = null
                                    totalShiftMs = 0L
                                    uploadError = null
                                },
                                modifier = Modifier.testTag("lyrics_shift_all_reset")
                            ) { Text("Reset") }
                        }
                    }
                    // Big steps first: some lyrics start up to a minute
                    // off, so -10/-5/+5/+10 plus a typed amount reach
                    // the whole +/-60 second range without many taps.
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        listOf(-10_000L to "−10 dtk", -5_000L to "−5 dtk", 5_000L to "+5 dtk", 10_000L to "+10 dtk")
                            .forEach { (delta, label) ->
                                OutlinedButton(
                                    onClick = { applyShift(delta) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("lyrics_shift_all_$delta")
                                ) { Text(label) }
                            }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        listOf(-1000L to "−1 dtk", -100L to "−0,1", 100L to "+0,1", 1000L to "+1 dtk")
                            .forEach { (delta, label) ->
                                TextButton(
                                    onClick = { applyShift(delta) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("lyrics_shift_all_$delta")
                                ) { Text(label) }
                            }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = shiftInput,
                            onValueChange = {
                                shiftInput = it
                                uploadError = null
                            },
                            label = { Text("Detik") },
                            placeholder = { Text("mis. 45") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("lyrics_shift_input")
                        )
                        OutlinedButton(
                            onClick = { applyInputShift(-1L) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("lyrics_shift_input_minus")
                        ) { Text("− Geser") }
                        Button(
                            onClick = { applyInputShift(1L) },
                            colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("lyrics_shift_input_plus")
                        ) { Text("+ Geser", color = MaterialTheme.colorScheme.onPrimary) }
                    }
                }
                uploadError?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = {
                        if (EnbeesLyricsCommunity.isUploadableRevision(text)) {
                            showUploadConfirm = true
                        } else {
                            uploadError = "Upload butuh lirik tersinkron format LRC " +
                                "([01:23.45] Baris lirik), teks biasa hanya tersimpan lokal."
                        }
                    },
                    modifier = Modifier.testTag("lyrics_upload_revision")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudUpload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Upload Revisi")
                }
                Button(
                    onClick = {
                        onSave(trackUri, text)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent)
                ) {
                    Text("Simpan Lirik", color = MaterialTheme.colorScheme.onPrimary)
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
    )

    if (showUploadConfirm) {
        AlertDialog(
            onDismissRequest = { showUploadConfirm = false },
            title = { Text("Upload Revisi Lirik?", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Text(
                    text = "Browser langsung membuka halaman pengajuan GitHub yang sudah " +
                        "terisi judul, artis, durasi, dan lirik ini; tinggal tekan " +
                        "\"Submit new issue\". Tidak bisa upload langsung dari aplikasi " +
                        "karena itu butuh token GitHub di dalam APK, dan token di APK bisa " +
                        "diambil siapa saja untuk merusak repo lirik. Revisi tampil sebagai " +
                        "pilihan \"Revisi Enbees Music\" setelah disetujui pengelola.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = { submitRevision() },
                    colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent),
                    modifier = Modifier.testTag("lyrics_upload_revision_confirm")
                ) {
                    Text("Upload", color = MaterialTheme.colorScheme.onPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showUploadConfirm = false }) { Text("Batal") }
            }
        )
    }
}

@Composable
fun SleepTimerSelectionDialog(
    onSetSleepTimer: (Int?) -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf(null to "Matikan Timer", 15 to "15 Menit", 30 to "30 Menit", 45 to "45 Menit", 60 to "60 Menit")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Timer Tidur", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column {
                options.forEach { (mins, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSetSleepTimer(mins)
                                onDismiss()
                            }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
    )
}
