package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalEnbeesAccents

private val CURATED_GENRES = listOf(
    "Pop",
    "Alternative R&B",
    "R&B / Soul",
    "Indie / Alt",
    "Rock",
    "Hip-Hop / Rap",
    "Indonesian Pop",
    "J-Pop / City Pop",
    "K-Pop",
    "Jazz / Acoustic",
    "Electronic / EDM",
    "Lo-Fi Chill"
)

private val CURATED_ARTISTS = listOf(
    "The Weeknd",
    "Frank Ocean",
    "SZA",
    "Bruno Mars",
    "Tulus",
    "NIKI",
    "Hindia",
    "Bernadya",
    "Lana Del Rey",
    "Billie Eilish",
    "Coldplay",
    "YOASOBI"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TasteSelectionDialog(
    initialGenres: List<String>,
    initialArtists: List<String>,
    isOnboarding: Boolean,
    onSave: (genres: List<String>, artists: List<String>) -> Unit,
    onSkipOrDismiss: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current

    var selectedGenres by remember(initialGenres) {
        mutableStateOf(initialGenres.map { it.trim() }.filter { it.isNotBlank() }.toSet())
    }
    var selectedArtists by remember(initialArtists) {
        mutableStateOf(initialArtists.map { it.trim() }.filter { it.isNotBlank() }.toSet())
    }
    var customArtistInput by remember { mutableStateOf("") }

    val allArtistOptions = remember(selectedArtists) {
        (CURATED_ARTISTS + selectedArtists.toList()).distinctBy { it.lowercase() }
    }

    fun addCustomArtist() {
        val clean = customArtistInput.trim()
        if (clean.isNotBlank()) {
            selectedArtists = selectedArtists + clean
            customArtistInput = ""
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isOnboarding) onSkipOrDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !isOnboarding,
            dismissOnClickOutside = !isOnboarding
        ),
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        shape = RoundedCornerShape(26.dp),
        icon = {
            Icon(
                imageVector = Icons.Outlined.MusicNote,
                contentDescription = null,
                tint = accents.goldAccent
            )
        },
        title = {
            Text(
                text = strings.tasteOnboardingTitle,
                style = MaterialTheme.typography.headlineSmall,
                color = accents.goldSoft
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = strings.tasteOnboardingSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = strings.tasteGenresLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = accents.goldAccent
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CURATED_GENRES.forEach { genre ->
                        val isSelected = selectedGenres.any { it.equals(genre, ignoreCase = true) }
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                selectedGenres = if (isSelected) {
                                    selectedGenres.filterNot { it.equals(genre, ignoreCase = true) }.toSet()
                                } else {
                                    selectedGenres + genre
                                }
                            },
                            label = { Text(genre) },
                            leadingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = accents.hiResGoldBg,
                                selectedLabelColor = accents.goldSoft,
                                selectedLeadingIconColor = accents.goldAccent
                            ),
                            border = BorderStroke(
                                0.8.dp,
                                if (isSelected) accents.goldAccent else accents.cardBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("taste_genre_${genre.lowercase().replace(" ", "_")}")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = strings.tasteArtistsLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = accents.goldAccent
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = customArtistInput,
                        onValueChange = { customArtistInput = it },
                        placeholder = { Text(strings.tasteAddArtistPlaceholder) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { addCustomArtist() }),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("taste_custom_artist_input"),
                        shape = RoundedCornerShape(14.dp)
                    )
                    IconButton(
                        onClick = { addCustomArtist() },
                        enabled = customArtistInput.isNotBlank(),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("taste_add_custom_artist_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = strings.tasteArtistsLabel,
                            tint = if (customArtistInput.isNotBlank()) accents.goldAccent else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    allArtistOptions.forEach { artist ->
                        val isSelected = selectedArtists.any { it.equals(artist, ignoreCase = true) }
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                selectedArtists = if (isSelected) {
                                    selectedArtists.filterNot { it.equals(artist, ignoreCase = true) }.toSet()
                                } else {
                                    selectedArtists + artist
                                }
                            },
                            label = { Text(artist) },
                            leadingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = accents.hiResGoldBg,
                                selectedLabelColor = accents.goldSoft,
                                selectedLeadingIconColor = accents.goldAccent
                            ),
                            border = BorderStroke(
                                0.8.dp,
                                if (isSelected) accents.goldAccent else accents.cardBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("taste_artist_${artist.lowercase().replace(" ", "_")}")
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalArtists = if (customArtistInput.isNotBlank()) {
                        (selectedArtists + customArtistInput.trim()).toList()
                    } else {
                        selectedArtists.toList()
                    }
                    onSave(selectedGenres.toList(), finalArtists)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = accents.goldAccent,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("taste_save_button")
            ) {
                Text(strings.tasteSaveAction, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onSkipOrDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("taste_skip_button")
            ) {
                Text(
                    text = if (isOnboarding) strings.tasteSkipAction else strings.cancel,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    )
}
