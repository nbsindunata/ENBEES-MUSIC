package com.example.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.SpatialAudio
import androidx.compose.material.icons.outlined.SurroundSound
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.data.local.EqPresetEntity
import com.example.player.AutoEqModel
import com.example.player.AutoEqSuggestion
import com.example.player.SpatialAudioMode
import com.example.player.SurroundMode
import com.example.ui.components.EnbeesIcons
import com.example.ui.components.EnbeesSurfaceCard
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalEnbeesAccents
import com.example.viewmodel.EqBandState
import com.example.viewmodel.EqUiState
import kotlin.math.roundToInt

@Composable
fun EqualizerScreen(
    eqState: EqUiState,
    presets: List<EqPresetEntity>,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleBitPerfect: (Boolean) -> Unit,
    onUpdateBandGain: (Int, Float) -> Unit,
    onSetBassBoost: (Int) -> Unit,
    onSetVirtualizer: (Int) -> Unit,
    onSetPreAmp: (Float) -> Unit,
    onApplyPreset: (EqPresetEntity) -> Unit,
    onSaveCustomPreset: (String) -> Unit,
    onDeleteCustomPreset: (Long) -> Unit,
    onSelectSurroundMode: (SurroundMode) -> Unit = {},
    onSelectSpatialAudioMode: (SpatialAudioMode) -> Unit = {},
    autoEqResults: List<AutoEqModel> = emptyList(),
    autoEqSearching: Boolean = false,
    onSearchAutoEq: (String) -> Unit = {},
    onClearAutoEqResults: () -> Unit = {},
    onApplyAutoEq: (AutoEqModel) -> Unit = {},
    onToggleHeadphoneCorrection: (Boolean) -> Unit = {},
    headphoneSuggestion: AutoEqSuggestion? = null,
    detectedHeadphoneLabel: String = "",
    onDetectHeadphone: () -> Unit = {},
    onApplyHeadphoneSuggestion: () -> Unit = {},
    onDismissHeadphoneSuggestion: () -> Unit = {},
    onToggleCrossfeed: (Boolean) -> Unit = {},
    onSetCrossfeedStrength: (Float) -> Unit = {}
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var presetsExpanded by remember { mutableStateOf(true) }
    var headphoneQuery by rememberSaveable { mutableStateOf("") }
    // Query the visible AutoEq results belong to. Editing the text away
    // from it (including deleting it) hides and clears those results, so
    // stale rows never linger under a different or empty search box.
    var headphoneSearchedQuery by rememberSaveable { mutableStateOf("") }
    // The search slot stays hidden behind a magnifier button until tapped,
    // keeping the card icon-first; tapping it reveals the writable field.
    var headphoneSearchExpanded by rememberSaveable { mutableStateOf(false) }
    val headphoneSearchFocus = remember { FocusRequester() }
    LaunchedEffect(headphoneSearchExpanded) {
        if (headphoneSearchExpanded) {
            runCatching { headphoneSearchFocus.requestFocus() }
        }
    }

    // Re-detect the connected headphone/TWS whenever this screen opens,
    // so plugging one in and coming here offers its profile right away.
    LaunchedEffect(Unit) { onDetectHeadphone() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header + Master Toggle
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.eqTitle,
                        style = MaterialTheme.typography.headlineMedium,
                        color = accents.goldSoft
                    )
                    Text(
                        text = if (eqState.bitPerfectMode) {
                            strings.eqBitPerfectActive
                        } else if (eqState.isAttachedToSession) {
                            String.format(strings.eqConnectedFormat, eqState.activePresetName)
                        } else {
                            strings.eqReadyHint
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Switch(
                    checked = eqState.isEnabled && !eqState.bitPerfectMode,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = accents.goldAccent
                    ),
                    modifier = Modifier.testTag("eq_master_switch")
                )
            }
        }

        // Bit-Perfect Direct Bypass Card
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .clickable { onToggleBitPerfect(!eqState.bitPerfectMode) }
                    .testTag("bit_perfect_card"),
                shape = RoundedCornerShape(18.dp),
                color = if (eqState.bitPerfectMode) accents.hiResGoldBg else MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    width = if (eqState.bitPerfectMode) 1.dp else 0.5.dp,
                    color = if (eqState.bitPerfectMode) accents.goldAccent else accents.cardBorder
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Verified,
                        contentDescription = null,
                        tint = if (eqState.bitPerfectMode) accents.goldAccent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = strings.bitPerfectTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (eqState.bitPerfectMode) accents.goldSoft else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = eqState.bitPerfectMode,
                        onCheckedChange = onToggleBitPerfect,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = accents.goldAccent
                        )
                    )
                }
            }
        }

        // Hero: active preset + response curve + band faders in one card
        item {
            EnbeesSurfaceCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                borderWidth = 1.dp,
                contentPadding = 16.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (eqState.bitPerfectMode) strings.bitPerfectTitle
                        else eqState.activePresetName,
                        style = MaterialTheme.typography.titleMedium,
                        color = accents.goldSoft
                    )
                    Text(
                        text = "${eqState.minDb.toInt()} dB s/d +${eqState.maxDb.toInt()} dB",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                EqResponseCurveCanvas(
                    bands = eqState.bands,
                    minDb = eqState.minDb,
                    maxDb = eqState.maxDb,
                    isActive = eqState.isEnabled && !eqState.bitPerfectMode,
                    goldColor = accents.goldAccent,
                    gridColor = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(92.dp)
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(vertical = 10.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    eqState.bands.forEach { band ->
                        VerticalEqFader(
                            band = band,
                            minDb = eqState.minDb,
                            maxDb = eqState.maxDb,
                            enabled = !eqState.bitPerfectMode,
                            onGainChange = { newGain -> onUpdateBandGain(band.index, newGain) }
                        )
                    }
                }
            }
        }

        // Headphone correction (AutoEq) + crossfeed controls, above presets.
        item {
            val trimmedHeadphoneQuery = headphoneQuery.trim()
            val isCurrentHeadphoneSearch = headphoneSearchExpanded &&
                headphoneSearchedQuery.isNotEmpty() &&
                trimmedHeadphoneQuery == headphoneSearchedQuery
            val visibleAutoEqResults =
                if (isCurrentHeadphoneSearch) autoEqResults else emptyList()
            EnbeesSurfaceCard(contentPadding = 16.dp) {
                // Animate the card height when results arrive or are
                // cleared instead of snapping the whole page in one frame.
                Column(
                    modifier = Modifier.animateContentSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Profil Koreksi Headphone",
                                style = MaterialTheme.typography.titleMedium,
                                color = accents.goldSoft
                            )
                            Text(
                                text = when {
                                    eqState.bitPerfectMode -> "Bit-Perfect aktif, koreksi bypass"
                                    eqState.headphoneModel.isBlank() ->
                                        "Cari model headphone/TWS kamu"
                                    eqState.headphoneCorrectionEnabled ->
                                        "Aktif: ${eqState.headphoneModel}"
                                    else -> "Nonaktif: ${eqState.headphoneModel}"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        // Magnifier sits in the title row, so the collapsed
                        // card has no empty row under the header. Tapping
                        // it reveals the writable search slot below.
                        if (!headphoneSearchExpanded) {
                            IconButton(
                                onClick = { headphoneSearchExpanded = true },
                                enabled = !eqState.bitPerfectMode,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(
                                        MaterialTheme.colorScheme
                                            .surfaceContainerLow
                                    )
                                    .testTag("headphone_search_toggle")
                            ) {
                                Icon(
                                    imageVector = EnbeesIcons.SearchLens,
                                    contentDescription =
                                        "Cari model headphone / TWS",
                                    tint = if (eqState.bitPerfectMode) {
                                        MaterialTheme.colorScheme
                                            .onSurfaceVariant
                                            .copy(alpha = 0.38f)
                                    } else {
                                        accents.goldAccent
                                    }
                                )
                            }
                        }
                        Switch(
                            checked = eqState.headphoneCorrectionEnabled &&
                                eqState.headphoneModel.isNotBlank() &&
                                !eqState.bitPerfectMode,
                            onCheckedChange = onToggleHeadphoneCorrection,
                            enabled = eqState.headphoneModel.isNotBlank() &&
                                !eqState.bitPerfectMode,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = accents.goldAccent
                            ),
                            modifier = Modifier.testTag("headphone_correction_switch")
                        )
                    }
                    if (headphoneSearchExpanded) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = headphoneQuery,
                                onValueChange = { newQuery ->
                                    headphoneQuery = newQuery
                                    // Results belong to the searched text only.
                                    // Changing or deleting that text clears them
                                    // (and cancels any search still running), so
                                    // they cannot stay on screen or reappear.
                                    if (newQuery.trim() != headphoneSearchedQuery &&
                                        (headphoneSearchedQuery.isNotEmpty() ||
                                            autoEqResults.isNotEmpty() || autoEqSearching)
                                    ) {
                                        headphoneSearchedQuery = ""
                                        onClearAutoEqResults()
                                    }
                                },
                                label = { Text("Model headphone / TWS") },
                                singleLine = true,
                                enabled = !eqState.bitPerfectMode,
                                trailingIcon = {
                                    IconButton(
                                        onClick = {
                                            // Closing the slot also clears the
                                            // text and its results, so nothing
                                            // stale is left behind hidden.
                                            headphoneSearchExpanded = false
                                            headphoneQuery = ""
                                            headphoneSearchedQuery = ""
                                            onClearAutoEqResults()
                                        },
                                        modifier = Modifier.testTag(
                                            "headphone_search_close"
                                        )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription =
                                                "Tutup pencarian model"
                                        )
                                    }
                                },
                                keyboardOptions = KeyboardOptions(
                                    imeAction = ImeAction.Search
                                ),
                                keyboardActions = KeyboardActions(
                                    onSearch = {
                                        if (!autoEqSearching &&
                                            trimmedHeadphoneQuery.length >= 2 &&
                                            !eqState.bitPerfectMode
                                        ) {
                                            headphoneSearchedQuery =
                                                trimmedHeadphoneQuery
                                            onSearchAutoEq(trimmedHeadphoneQuery)
                                        }
                                    }
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(headphoneSearchFocus)
                                    .testTag("headphone_search_field")
                            )
                            Button(
                                onClick = {
                                    // Keep the button label, width and colour
                                    // identical while searching; swapping them
                                    // for a wider disabled state flickered the
                                    // whole row. Progress shows in the status
                                    // line below instead, extra taps are ignored.
                                    if (!autoEqSearching) {
                                        headphoneSearchedQuery = trimmedHeadphoneQuery
                                        onSearchAutoEq(trimmedHeadphoneQuery)
                                    }
                                },
                                enabled = trimmedHeadphoneQuery.length >= 2 &&
                                    !eqState.bitPerfectMode,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = accents.goldAccent
                                ),
                                modifier = Modifier
                                    .width(88.dp)
                                    .testTag("headphone_search_button")
                            ) {
                                Text(
                                    "Cari",
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }
                    // Detected device offer: the app finds the profile,
                    // the user only chooses pakai or tidak. A nearest
                    // profile is labelled an estimate, never exact.
                    val suggestion = headphoneSuggestion
                    if (suggestion != null && !eqState.bitPerfectMode) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(0.5.dp, accents.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("headphone_suggestion_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Terdeteksi: ${suggestion.deviceName} " +
                                        "(${suggestion.deviceKindLabel})",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (suggestion.exactMatch) {
                                        "Profil AutoEq cocok: " +
                                            suggestion.model.name
                                    } else {
                                        "Model ini tidak ada di database " +
                                            "AutoEq. Terdekat: " +
                                            "${suggestion.model.name} " +
                                            "(perkiraan, bukan koreksi " +
                                            "persis model kamu)"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant
                                )
                                Row(
                                    horizontalArrangement =
                                        Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = onApplyHeadphoneSuggestion,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = accents.goldAccent
                                        ),
                                        modifier = Modifier.testTag(
                                            "headphone_suggestion_apply"
                                        )
                                    ) {
                                        Text(
                                            "Pakai",
                                            color = MaterialTheme.colorScheme
                                                .onPrimary
                                        )
                                    }
                                    TextButton(
                                        onClick = onDismissHeadphoneSuggestion,
                                        modifier = Modifier.testTag(
                                            "headphone_suggestion_dismiss"
                                        )
                                    ) {
                                        Text("Tidak")
                                    }
                                }
                            }
                        }
                    } else if (detectedHeadphoneLabel.isNotBlank() &&
                        !eqState.bitPerfectMode
                    ) {
                        Text(
                            text = "Terdeteksi: $detectedHeadphoneLabel",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("headphone_detected_label")
                        )
                    }
                    // One stable status line for the current search only.
                    // It never appears before searching or after the text is
                    // edited, and searching/empty share a minimum height so
                    // the card does not shrink and grow between the two.
                    if (isCurrentHeadphoneSearch && visibleAutoEqResults.isEmpty()) {
                        Text(
                            text = if (autoEqSearching) {
                                "Mencari model…"
                            } else {
                                "Tidak ada hasil. Model yang tidak ada di " +
                                    "database AutoEq tidak akan muncul."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.heightIn(min = 32.dp)
                        )
                    }
                    visibleAutoEqResults.forEach { model ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onApplyAutoEq(model) }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("autoeq_result_${model.name}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = model.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = model.source,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item {
            EnbeesSurfaceCard(contentPadding = 16.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Crossfeed",
                                style = MaterialTheme.typography.titleMedium,
                                color = accents.goldSoft
                            )
                            Text(
                                text = if (eqState.bitPerfectMode) {
                                    "Bit-Perfect aktif, crossfeed bypass"
                                } else {
                                    "Suara kiri-kanan menyatu seperti speaker"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = eqState.crossfeedEnabled && !eqState.bitPerfectMode,
                            onCheckedChange = onToggleCrossfeed,
                            enabled = !eqState.bitPerfectMode,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = accents.goldAccent
                            ),
                            modifier = Modifier.testTag("crossfeed_switch")
                        )
                    }
                    DspEffectSlider(
                        title = "Kekuatan Crossfeed",
                        valueLabel = "${(eqState.crossfeedStrength / 0.6f * 100f).roundToInt()}%",
                        value = eqState.crossfeedStrength,
                        valueRange = 0f..0.6f,
                        enabled = eqState.crossfeedEnabled && !eqState.bitPerfectMode,
                        onValueChange = onSetCrossfeedStrength
                    )
                }
            }
        }

        // Presets: wrapping chips, all visible at once; the whole section
        // can be folded away to keep the page simple while scrolling.
        item {
            val customSlots = presets.filter { it.name == "Custom 1" || it.name == "Custom 2" || !it.isBuiltIn }
            val generalPresets = presets.filter { it.isBuiltIn && it.name != "Custom 1" && it.name != "Custom 2" }
            val allPresets = customSlots + generalPresets
            val visiblePresets = if (presetsExpanded) allPresets else allPresets.take(4)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Preset",
                        style = MaterialTheme.typography.titleMedium,
                        color = accents.goldSoft
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { showSavePresetDialog = true }) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(strings.eqAddPreset)
                        }
                        TextButton(onClick = { presetsExpanded = !presetsExpanded }) {
                            Text(if (presetsExpanded) "Sembunyikan" else "Lihat Semua")
                        }
                    }
                }
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    visiblePresets.forEach { preset ->
                        val isSelected = eqState.activePresetName == preset.name && !eqState.bitPerfectMode
                        FilterChip(
                            selected = isSelected,
                            onClick = { onApplyPreset(preset) },
                            label = {
                                Text(
                                    text = preset.name,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            trailingIcon = if (!preset.isBuiltIn) {
                                {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Hapus preset",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable { onDeleteCustomPreset(preset.id) }
                                    )
                                }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = accents.goldAccent,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                labelColor = MaterialTheme.colorScheme.onSurface
                            ),
                            modifier = Modifier.testTag("eq_preset_${preset.name}")
                        )
                    }
                }
                if (!presetsExpanded && allPresets.size > visiblePresets.size) {
                    Text(
                        text = "+${allPresets.size - visiblePresets.size} preset lainnya",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }
        }

        // Dedicated Surround (5.1 / 7.1) & Binaural / Spatial Audio Engine — separate from EQ presets
        item {
            val spatialEnabled = !eqState.bitPerfectMode
            EnbeesSurfaceCard(
                contentPadding = 14.dp,
                borderWidth = if (spatialEnabled && (eqState.surroundMode != SurroundMode.OFF || eqState.spatialAudioMode != SpatialAudioMode.OFF)) 1.dp else 0.75.dp,
                borderColor = if (spatialEnabled && (eqState.surroundMode != SurroundMode.OFF || eqState.spatialAudioMode != SpatialAudioMode.OFF)) {
                    accents.goldAccent.copy(alpha = 0.75f)
                } else {
                    accents.cardBorder
                },
                modifier = Modifier.testTag("eq_surround_spatial_card")
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SpatialAudio,
                            contentDescription = "Surround and Spatial Audio",
                            tint = accents.goldAccent
                        )
                        Text(
                            text = "Surround & Spatial",
                            style = MaterialTheme.typography.titleMedium,
                            color = accents.goldSoft,
                            modifier = Modifier.weight(1f)
                        )
                        if (eqState.bitPerfectMode) {
                            Text(
                                text = "Bit-Perfect",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SurroundSound,
                                contentDescription = null,
                                tint = accents.goldSoft,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Surround",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(SurroundMode.entries, key = { it.key }) { mode ->
                                val selected = eqState.surroundMode == mode && spatialEnabled
                                FilterChip(
                                    selected = selected,
                                    enabled = spatialEnabled,
                                    onClick = { onSelectSurroundMode(mode) },
                                    label = {
                                        Text(
                                            text = mode.label,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = accents.goldAccent,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                        labelColor = MaterialTheme.colorScheme.onSurface,
                                        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                        disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("eq_surround_${mode.key}")
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Binaural & Spatial Audio",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(SpatialAudioMode.entries, key = { it.key }) { mode ->
                                val selected = eqState.spatialAudioMode == mode && spatialEnabled
                                FilterChip(
                                    selected = selected,
                                    enabled = spatialEnabled,
                                    onClick = { onSelectSpatialAudioMode(mode) },
                                    label = {
                                        Text(
                                            text = mode.label,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = accents.goldAccent,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                        labelColor = MaterialTheme.colorScheme.onSurface,
                                        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                        disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("eq_spatial_${mode.key}")
                                )
                            }
                        }
                    }

                }
            }
        }

        // Analog & Spatial Effects (Bass Boost, Virtualizer, Pre-Amp)
        item {
            EnbeesSurfaceCard(contentPadding = 16.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = strings.eqAnalogEffectsTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = accents.goldSoft
                    )

                    DspEffectSlider(
                        title = "Bass Boost",
                        valueLabel = "${(eqState.bassBoostStrength / 10)}%",
                        value = eqState.bassBoostStrength.toFloat(),
                        valueRange = 0f..1000f,
                        enabled = !eqState.bitPerfectMode,
                        onValueChange = { onSetBassBoost(it.roundToInt()) }
                    )

                    DspEffectSlider(
                        title = "Soundstage 3D",
                        valueLabel = "${(eqState.virtualizerStrength / 10)}%",
                        value = eqState.virtualizerStrength.toFloat(),
                        valueRange = 0f..1000f,
                        enabled = !eqState.bitPerfectMode,
                        onValueChange = { onSetVirtualizer(it.roundToInt()) }
                    )

                    DspEffectSlider(
                        title = "Pre-Amp",
                        valueLabel = "+${String.format("%.1f", eqState.preAmpDb)} dB",
                        value = eqState.preAmpDb,
                        valueRange = 0f..12f,
                        enabled = !eqState.bitPerfectMode,
                        onValueChange = onSetPreAmp
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(84.dp)) }
    }

    if (showSavePresetDialog) {
        var presetName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            title = { Text("Simpan Preset Equalizer", style = MaterialTheme.typography.headlineSmall) },
            text = {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    label = { Text("Nama preset kustom") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (presetName.isNotBlank()) {
                            onSaveCustomPreset(presetName)
                            showSavePresetDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent)
                ) {
                    Text("Simpan", color = MaterialTheme.colorScheme.onPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSavePresetDialog = false }) { Text("Batal") }
            }
        )
    }
}

@Composable
private fun EqResponseCurveCanvas(
    bands: List<EqBandState>,
    minDb: Float,
    maxDb: Float,
    isActive: Boolean,
    goldColor: Color,
    gridColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val range = (maxDb - minDb).coerceAtLeast(1f)

        // Horizontal grid lines (-max, 0dB, +max)
        listOf(0.15f, 0.5f, 0.85f).forEach { ratio ->
            val y = h * ratio
            drawLine(
                color = gridColor.copy(alpha = if (ratio == 0.5f) 0.7f else 0.35f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = if (ratio == 0.5f) 1.5f else 1f
            )
        }

        if (bands.isEmpty()) return@Canvas

        val points = bands.mapIndexed { idx, band ->
            val x = if (bands.size == 1) w / 2f else (idx.toFloat() / (bands.size - 1)) * w
            val normalized = ((band.gainDb - minDb) / range).coerceIn(0f, 1f)
            val y = h * 0.85f - (normalized * h * 0.7f)
            Offset(x, y)
        }

        val strokePath = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 0 until points.lastIndex) {
                val p0 = points[i]
                val p1 = points[i + 1]
                val midX = (p0.x + p1.x) / 2f
                cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
            }
        }

        val fillPath = Path().apply {
            addPath(strokePath)
            lineTo(points.last().x, h)
            lineTo(points.first().x, h)
            close()
        }

        val curveColor = if (isActive) goldColor else goldColor.copy(alpha = 0.35f)
        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                listOf(curveColor.copy(alpha = 0.32f), Color.Transparent)
            )
        )
        drawPath(
            path = strokePath,
            color = curveColor,
            style = Stroke(width = 4.dp.toPx().coerceAtLeast(4f), cap = StrokeCap.Round)
        )

        points.forEach { pt ->
            drawCircle(color = curveColor, radius = 6f, center = pt)
        }
    }
}

@Composable
private fun VerticalEqFader(
    band: EqBandState,
    minDb: Float,
    maxDb: Float,
    enabled: Boolean,
    onGainChange: (Float) -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val range = (maxDb - minDb).coerceAtLeast(1f)
    val fraction = ((band.gainDb - minDb) / range).coerceIn(0f, 1f)
    var trackHeightPx by remember { mutableStateOf(1f) }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(32.dp)
    ) {
        Text(
            text = String.format("%+.0f", band.gainDb),
            maxLines = 1,
            softWrap = false,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) accents.goldSoft else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .width(34.dp)
                .height(132.dp)
                .onSizeChanged { trackHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                .pointerInput(enabled, minDb, maxDb) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        val frac = (1f - (offset.y / trackHeightPx)).coerceIn(0f, 1f)
                        onGainChange(minDb + frac * range)
                    }
                }
                .pointerInput(enabled, minDb, maxDb) {
                    if (!enabled) return@pointerInput
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        val frac = (1f - (change.position.y / trackHeightPx)).coerceIn(0f, 1f)
                        onGainChange(minDb + frac * range)
                    }
                },
            contentAlignment = Alignment.BottomCenter
        ) {
            // Track background
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            )
            // Active fill from bottom
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .fillMaxHeight(fraction.coerceAtLeast(0.03f))
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (enabled) accents.goldAccent else MaterialTheme.colorScheme.outline)
            )
            // Thumb
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = ((114f * fraction).coerceIn(0f, 114f)).dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(if (enabled) accents.goldSoft else MaterialTheme.colorScheme.outline)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = band.label,
            maxLines = 1,
            softWrap = false,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DspEffectSlider(
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onValueChange: (Float) -> Unit
) {
    val accents = LocalEnbeesAccents.current
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelMedium,
                color = if (enabled) accents.goldAccent else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = accents.goldAccent,
                activeTrackColor = accents.goldAccent,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                disabledThumbColor = accents.goldSoft.copy(alpha = 0.65f),
                disabledActiveTrackColor = accents.goldAccent.copy(alpha = 0.45f),
                disabledInactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            )
        )
    }
}
