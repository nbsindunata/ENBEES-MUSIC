package com.example.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.TrackEntity
import com.example.player.AudioOutputCategory
import com.example.player.AudioOutputHelper
import com.example.player.AudioOutputState
import com.example.player.usb.ActiveTrackAudioFormat
import com.example.player.usb.UsbBitPerfectState
import com.example.player.usb.UsbBitPerfectStatus
import com.example.player.usb.formatUsbBitPerfectStatusLabel
import com.example.ui.components.EnbeesIcons
import com.example.ui.formatSampleRateKhz
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalEnbeesAccents
import com.example.viewmodel.EqUiState
import java.util.Locale

enum class AudioDriverOption(val key: String, val label: String) {
    AAUDIO("AAUDIO", "AAudio"),
    AUDIOTRACK("AUDIOTRACK", "AudioTrack"),
    USB_EXCLUSIVE("USB_EXCLUSIVE", "USB Exclusive"),
    HIRES_OUTPUT("HIRES_OUTPUT", "Hi-Res Output"),
    OPENSL_ES("OPENSL_ES", "OpenSL ES");

    fun label(strings: com.example.ui.i18n.AppStrings): String = when (this) {
        USB_EXCLUSIVE -> strings.driverUsbExclusive
        HIRES_OUTPUT -> strings.driverHiResOutput
        else -> label
    }

    companion object {
        fun fromKey(key: String?): AudioDriverOption =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: AAUDIO
    }
}

val OUTPUT_SAMPLE_RATE_OPTIONS: List<Pair<String, String>> = listOf(
    "FOLLOW_TRACK" to "Follow Track",
    "AUTO" to "Automatic",
    "44100" to "44.1 kHz",
    "48000" to "48 kHz",
    "88200" to "88.2 kHz",
    "96000" to "96 kHz",
    "176400" to "176.4 kHz",
    "192000" to "192 kHz",
    "352800" to "352.8 kHz"
)

fun sampleRateOptionLabel(key: String, strings: com.example.ui.i18n.AppStrings): String =
    when (key) {
        "FOLLOW_TRACK" -> strings.sampleFollowTrack
        "AUTO" -> strings.sampleAutomatic
        else -> OUTPUT_SAMPLE_RATE_OPTIONS.firstOrNull { it.first == key }?.second ?: key
    }

fun outputCategoryIcon(category: AudioOutputCategory): ImageVector = when (category) {
    AudioOutputCategory.PHONE -> EnbeesIcons.OutputPhone
    AudioOutputCategory.TWS -> EnbeesIcons.OutputTws
    AudioOutputCategory.HEADPHONES -> EnbeesIcons.OutputHeadphones
    AudioOutputCategory.CAR -> EnbeesIcons.OutputCar
    AudioOutputCategory.USB_DAC -> EnbeesIcons.OutputUsbDac
    AudioOutputCategory.SPEAKER -> EnbeesIcons.OutputSpeaker
}

fun outputCategoryBadgeLabel(category: AudioOutputCategory, isIndonesian: Boolean): String = when (category) {
    AudioOutputCategory.PHONE -> if (isIndonesian) "Speaker HP" else "Phone Speaker"
    AudioOutputCategory.TWS -> "TWS Audio"
    AudioOutputCategory.HEADPHONES -> if (isIndonesian) "Headphone" else "Headphones"
    AudioOutputCategory.CAR -> if (isIndonesian) "Audio Mobil" else "Car Audio"
    AudioOutputCategory.USB_DAC -> "USB Audio"
    AudioOutputCategory.SPEAKER -> "Speaker"
}

/**
 * Computes an honest audiophile fidelity score (0..100) from actual track format,
 * lossless status, bit depth, sample rate, bit-perfect flag, and output route.
 */
fun computeFidelityScore(
    track: TrackEntity,
    equalizerState: EqUiState,
    audioOutputState: AudioOutputState,
    usbBitPerfectState: UsbBitPerfectState = UsbBitPerfectState()
): Pair<Int, String> {
    var score = when {
        track.isLossless && track.bitDepth >= 24 && track.sampleRateHz >= 88_200 -> 96
        track.isLossless && track.bitDepth >= 16 -> 92
        track.bitrateKbps >= 300 -> 82
        track.bitrateKbps >= 192 -> 74
        track.bitrateKbps >= 128 -> 66
        else -> 58
    }
    if (usbBitPerfectState.isBitPerfectActive) score += 4
    else if (equalizerState.bitPerfectMode && !equalizerState.carAudioBoostEnabled) score += 2
    if (audioOutputState.category == AudioOutputCategory.USB_DAC) score += 4
    if (audioOutputState.category == AudioOutputCategory.HEADPHONES && audioOutputState.isWired) score += 2
    if (audioOutputState.category == AudioOutputCategory.PHONE && track.isLossless) score -= 6
    if (audioOutputState.isBluetooth && track.isLossless) score -= 8
    val clamped = score.coerceIn(45, 100)
    val label = when {
        clamped >= 94 -> "Original Quality"
        clamped >= 84 -> "Lossless / Hi-Fi"
        clamped >= 72 -> "High Quality"
        else -> "Standard Stream"
    }
    return clamped to label
}

/**
 * Audiophile Audio Pipeline inspector modal (inspired by Rechord Audio Pipeline + Poweramp USB DAC settings).
 * Shows real track metadata, PCM data rate, live MediaCodec decoder lookup, honest USB Bit-Perfect status,
 * real active AudioDeviceInfo hardware capabilities, and selectable output driver / sample-rate preferences.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AudioPipelineInspectorSheet(
    track: TrackEntity,
    equalizerState: EqUiState,
    audioOutputState: AudioOutputState,
    selectedDriverKey: String,
    selectedSampleRateMode: String,
    float32PcmEnabled: Boolean,
    onSelectDriver: (String) -> Unit,
    onSelectSampleRateMode: (String) -> Unit,
    onToggleFloat32Pcm: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    usbBitPerfectState: UsbBitPerfectState = UsbBitPerfectState(),
    activeTrackAudioFormat: ActiveTrackAudioFormat = ActiveTrackAudioFormat()
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    val isIndonesian = strings.close.equals("Tutup", ignoreCase = true)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val (fidelityScore, fidelityLabel) = remember(
        track.uriString,
        track.formatLabel,
        track.bitrateKbps,
        track.isLossless,
        track.sampleRateHz,
        track.bitDepth,
        equalizerState.bitPerfectMode,
        equalizerState.carAudioBoostEnabled,
        audioOutputState.category,
        usbBitPerfectState.status
    ) {
        computeFidelityScore(track, equalizerState, audioOutputState, usbBitPerfectState)
    }
    val animatedScore by animateFloatAsState(
        targetValue = fidelityScore / 100f,
        animationSpec = tween(750),
        label = "fidelity_gauge"
    )
    // Only a snapshot decoded from this track may describe it; a
    // stale one from the previous song would print its codec,
    // decoder and sample rate over this song. The Format row
    // follows the decoded MIME type (decoder c2.android.opus
    // means OPUS, never the predicted AAC label).
    val formatSnapshot = activeTrackAudioFormat
        .takeIf { it.matchesTrack(track.stableId, track.uriString) }
    val actualFormatLabel = formatSnapshot?.actualFormatLabel()
        ?: track.formatLabel.ifBlank { "AUDIO" }
    val decoderName = remember(track.formatLabel, formatSnapshot?.decoderName, actualFormatLabel) {
        formatSnapshot?.decoderName?.takeIf { it.isNotBlank() }
            ?: AudioOutputHelper.resolveDecoderName(actualFormatLabel)
    }
    val selectedDriver = AudioDriverOption.fromKey(selectedDriverKey)
    val effectiveSampleRateHz = formatSnapshot?.sampleRateHz?.takeIf { it > 0 }
        ?: track.sampleRateHz.coerceAtLeast(44_100)
    val effectiveBitrateKbps = formatSnapshot?.bitrateBps
        ?.takeIf { it > 0 }?.div(1_000)?.takeIf { it > 0 }
        ?: track.bitrateKbps
    val effectiveBitDepth = usbBitPerfectState.lockedBitDepth.takeIf { it > 0 }
        ?: if (track.bitDepth > 0) track.bitDepth else 16
    val pcmDataRateKbps = (effectiveSampleRateHz.toLong() * effectiveBitDepth * 2L) / 1000L
    val sampleRateDisplay = formatSampleRateKhz(effectiveSampleRateHz)
    val lockedRateDisplay = usbBitPerfectState.lockedSampleRateHz.takeIf { it > 0 }?.let {
        formatSampleRateKhz(it)
    }
    val honestStatusLabel = formatUsbBitPerfectStatusLabel(
        status = usbBitPerfectState.status,
        activeDriverLabel = selectedDriver.label(strings),
        isIndonesian = isIndonesian
    )
    val processingDisplay = when (usbBitPerfectState.status) {
        UsbBitPerfectStatus.ACTIVE_ANDROID_14_HAL,
        UsbBitPerfectStatus.ACTIVE_USB_USERSPACE -> {
            val fmtSuffix = buildString {
                if (lockedRateDisplay != null) append(" • $lockedRateDisplay")
                if (usbBitPerfectState.lockedBitDepth > 0) append(" / ${usbBitPerfectState.lockedBitDepth}-bit")
            }
            "$honestStatusLabel$fmtSuffix"
        }
        UsbBitPerfectStatus.WAITING_USB_PERMISSION,
        UsbBitPerfectStatus.BLOCKED_BY_DSP,
        UsbBitPerfectStatus.FALLBACK_AUDIOFLINGER -> honestStatusLabel
        UsbBitPerfectStatus.INACTIVE -> {
            when {
                equalizerState.carAudioBoostEnabled ->
                    if (isIndonesian) "Diproses DSP (Car Audio Boost aktif)" else "Processed by DSP (Car Audio Boost on)"
                equalizerState.bitPerfectMode ->
                    if (isIndonesian) "EQ Bypass • Jalur ${selectedDriver.label(strings)}" else "EQ Bypass • ${selectedDriver.label(strings)} path"
                else -> "EQ: ${equalizerState.activePresetName}"
            }
        }
    }
    val carBoostDisplay = when {
        usbBitPerfectState.isBitPerfectActive ||
            (selectedDriver == AudioDriverOption.USB_EXCLUSIVE && audioOutputState.category == AudioOutputCategory.USB_DAC) ->
            if (isIndonesian) "Nonaktif (Dikunci oleh Eksklusif USB)" else "Disabled (Locked by USB Exclusive)"
        equalizerState.carAudioBoostEnabled -> if (isIndonesian) "Aktif (+Preamp)" else "Active (+Preamp)"
        else -> if (isIndonesian) "Nonaktif" else "Off"
    }
    val routeBadge = outputCategoryBadgeLabel(audioOutputState.category, isIndonesian)
    val routeIcon = outputCategoryIcon(audioOutputState.category)
    val targetRateLabel = sampleRateOptionLabel(selectedSampleRateMode, strings)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Audio Pipeline",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (isIndonesian) "Jalur sinyal langsung, decoder ke output" else "Live signal path, decoder to output",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Fidelity Score Ring Gauge Card
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.75.dp, accents.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        Box(modifier = Modifier.size(84.dp), contentAlignment = Alignment.Center) {
                            val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                            val ringColor = accents.goldAccent
                            Canvas(modifier = Modifier.size(84.dp)) {
                                val stroke = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
                                val inset = 5.dp.toPx()
                                val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                                val topLeft = Offset(inset, inset)
                                drawArc(
                                    color = trackColor,
                                    startAngle = 135f,
                                    sweepAngle = 270f,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = stroke
                                )
                                drawArc(
                                    color = ringColor,
                                    startAngle = 135f,
                                    sweepAngle = 270f * animatedScore,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = stroke
                                )
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "$fidelityScore",
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 24.sp
                                    ),
                                    color = accents.goldSoft
                                )
                                Text(
                                    text = "/ 100",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "FIDELITY",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = fidelityLabel,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = accents.hiResGoldBg,
                                border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.55f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(routeIcon, contentDescription = null, tint = accents.goldAccent, modifier = Modifier.size(14.dp))
                                    Text(routeBadge, style = MaterialTheme.typography.labelSmall, color = accents.goldSoft)
                                }
                            }
                        }
                    }

                    Text(
                        text = buildString {
                            append(honestStatusLabel)
                            if (lockedRateDisplay != null && usbBitPerfectState.isBitPerfectActive) {
                                append(" • $lockedRateDisplay")
                                if (usbBitPerfectState.lockedBitDepth > 0) {
                                    append(" / ${usbBitPerfectState.lockedBitDepth}-bit")
                                }
                            } else if (!usbBitPerfectState.dacName.isNullOrBlank() && selectedDriver == AudioDriverOption.USB_EXCLUSIVE) {
                                append(" • ${usbBitPerfectState.dacName}")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (usbBitPerfectState.isBitPerfectActive) accents.goldSoft else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Signal Path Vertical Timeline
            Column(modifier = Modifier.fillMaxWidth()) {
                PipelineStageNode(
                    icon = EnbeesIcons.Library,
                    title = "TRACK INFO",
                    showTopLine = false,
                    showBottomLine = true,
                    lines = listOf(
                        "Source" to if (track.isOnlineStream) "Online Stream" else "Local Storage",
                        "Format" to actualFormatLabel,
                        "Bit Depth" to "$effectiveBitDepth-bit",
                        "Sample Rate" to sampleRateDisplay,
                        "Bitrate" to if (effectiveBitrateKbps > 0) "$effectiveBitrateKbps kbps" else "VBR",
                        "PCM Data Rate" to "$pcmDataRateKbps kbps",
                        "Channels" to "Stereo"
                    )
                )
                PipelineStageNode(
                    icon = EnbeesIcons.Pipeline,
                    title = "DECODER",
                    showTopLine = true,
                    showBottomLine = true,
                    lines = listOf(
                        "Decoder" to decoderName,
                        "Internal Format" to if (float32PcmEnabled) "Float32 PCM" else "PCM 16-bit"
                    )
                )
                PipelineStageNode(
                    icon = EnbeesIcons.Equalizer,
                    title = "RESAMPLER & DSP",
                    showTopLine = true,
                    showBottomLine = true,
                    lines = listOf(
                        "Target Rate" to (lockedRateDisplay ?: targetRateLabel),
                        "Processing" to processingDisplay,
                        "Car Audio Boost" to carBoostDisplay
                    )
                )
                PipelineStageNode(
                    icon = routeIcon,
                    title = "OUTPUT HARDWARE",
                    showTopLine = true,
                    showBottomLine = false,
                    lines = buildList {
                        add("Device" to (usbBitPerfectState.dacName?.takeIf { it.isNotBlank() } ?: audioOutputState.deviceLabel))
                        add("Driver" to honestStatusLabel)
                        if (lockedRateDisplay != null && usbBitPerfectState.isBitPerfectActive) {
                            add("Locked Rate" to lockedRateDisplay)
                        }
                        if (usbBitPerfectState.lockedBitDepth > 0 && usbBitPerfectState.isBitPerfectActive) {
                            add(strings.activeBitDepthLabel to "${usbBitPerfectState.lockedBitDepth}-bit (${usbBitPerfectState.lockedEncodingLabel ?: "PCM"})")
                        }
                        if (audioOutputState.supportedSampleRatesHz.isNotEmpty()) {
                            add(
                                "Supported Rates" to audioOutputState.supportedSampleRatesHz
                                    .take(6)
                                    .joinToString(", ") { formatSampleRateKhz(it) }
                            )
                        }
                        if (audioOutputState.supportedEncodings.isNotEmpty()) {
                            add("Encodings" to audioOutputState.supportedEncodings.take(4).joinToString(", "))
                        }
                        if (audioOutputState.supportedChannels.isNotEmpty()) {
                            add("Channels Out" to audioOutputState.supportedChannels.joinToString(", "))
                        }
                    }
                )
            }

            HorizontalDivider()

            // Poweramp-style Output Driver selector
            Text(
                text = if (isIndonesian) "Driver Output" else "Output Driver",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AudioDriverOption.entries.forEach { driver ->
                    val selected = driver == selectedDriver
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (selected) accents.goldAccent else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            width = 0.85.dp,
                            color = if (selected) accents.goldAccent else accents.cardBorder
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .clickable { onSelectDriver(driver.key) }
                    ) {
                        Text(
                            text = driver.label(strings),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                        )
                    }
                }
            }

            // Sample Rate Selector
            Text(
                text = if (isIndonesian) "Nilai Sampel (Sample Rate)" else "Output Sample Rate",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OUTPUT_SAMPLE_RATE_OPTIONS.forEach { (key, label) ->
                    val selected = key.equals(selectedSampleRateMode, ignoreCase = true)
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (selected) accents.goldAccent else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            width = 0.85.dp,
                            color = if (selected) accents.goldAccent else accents.cardBorder
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .clickable { onSelectSampleRateMode(key) }
                    ) {
                        Text(
                            text = sampleRateOptionLabel(key, strings),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                        )
                    }
                }
            }

            // Float32 PCM Internal Precision toggle
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.75.dp, accents.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Float32 PCM Internal DSP",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (isIndonesian) {
                                "Presisi tinggi 32-bit float pada jalur pemrosesan audio"
                            } else {
                                "High-headroom 32-bit float internal audio processing path"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = float32PcmEnabled,
                        onCheckedChange = onToggleFloat32Pcm,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = accents.goldAccent
                        )
                    )
                }
            }

            Text(
                text = when (usbBitPerfectState.status) {
                    UsbBitPerfectStatus.ACTIVE_ANDROID_14_HAL -> if (isIndonesian) {
                        "Jalur langsung aktif melalui Android 14+ AudioMixerAttributes (MIXER_BEHAVIOR_BIT_PERFECT). Volume & DSP dikunci agar sinyal tetap murni."
                    } else {
                        "Direct path active via Android 14+ AudioMixerAttributes (MIXER_BEHAVIOR_BIT_PERFECT). Volume & DSP are locked for pure output."
                    }
                    UsbBitPerfectStatus.ACTIVE_USB_USERSPACE -> if (isIndonesian) {
                        "Jalur langsung aktif melalui driver eksklusif USB User-Space (UAC isochronous transfer). AudioFlinger dilewati sepenuhnya."
                    } else {
                        "Direct path active via exclusive USB User-Space driver (UAC isochronous transfer), bypassing AudioFlinger."
                    }
                    UsbBitPerfectStatus.WAITING_USB_PERMISSION -> if (isIndonesian) {
                        "Setujui dialog izin perangkat USB Android agar driver eksklusif dapat mengklaim antarmuka DAC Anda."
                    } else {
                        "Approve Android's USB device permission dialog so the exclusive driver can claim your DAC."
                    }
                    UsbBitPerfectStatus.FALLBACK_AUDIOFLINGER -> if (isIndonesian) {
                        "Berjalan di AudioFlinger Standar: ${usbBitPerfectState.reasonDetail ?: "HP/DAC atau build ini belum mengaktifkan bit-perfect USB"}."
                    } else {
                        "Running on standard AudioFlinger: ${usbBitPerfectState.reasonDetail ?: "this phone/DAC or build does not expose USB bit-perfect"}."
                    }
                    else -> if (isIndonesian) {
                        "Status di atas menampilkan jalur audio sebenarnya dari perangkat Anda. Aktifkan driver Eksklusif USB saat USB DAC terhubung untuk menguji jalur bit-perfect."
                    } else {
                        "Status above reflects your device's actual active audio path. Select USB Exclusive while a USB DAC is attached to engage bit-perfect negotiation."
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent),
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("audio_pipeline_done_button")
            ) {
                Text(
                    text = if (isIndonesian) "Selesai" else "Done",
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun PipelineStageNode(
    icon: ImageVector,
    title: String,
    showTopLine: Boolean,
    showBottomLine: Boolean,
    lines: List<Pair<String, String>>
) {
    val accents = LocalEnbeesAccents.current
    val lineColor = MaterialTheme.colorScheme.outlineVariant
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(30.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(1.5.dp)
                    .height(6.dp)
                    .background(if (showTopLine) lineColor else Color.Transparent)
            )
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accents.goldSoft,
                    modifier = Modifier.size(15.dp)
                )
            }
            if (showBottomLine) {
                Box(
                    modifier = Modifier
                        .width(1.5.dp)
                        .height((lines.size * 19 + 14).coerceAtLeast(36).dp)
                        .background(lineColor)
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 6.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall.copy(
                    letterSpacing = 1.1.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            lines.forEach { (key, value) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "$key:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = value,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (showBottomLine) {
                Spacer(modifier = Modifier.height(6.dp))
                HorizontalDivider(color = lineColor.copy(alpha = 0.45f))
            }
        }
    }
}
