package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalEnbeesAccents
import java.net.URL
import java.util.Collections
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val CURATED_GENRES = listOf(
    "Pop", "Indonesian Pop", "Alternative R&B", "R&B / Soul",
    "Indie / Alt", "Rock", "Metal", "Hip-Hop / Rap",
    "J-Pop / City Pop", "K-Pop", "Jazz / Acoustic", "Blues",
    "Electronic / EDM", "Lo-Fi Chill", "Dangdut", "Koplo",
    "Malay Pop", "Slow Rock", "Folk", "Country",
    "Classical", "Reggae", "Latin", "Anime / OST"
)

private val CURATED_ARTISTS = listOf(
    "The Weeknd", "Bruno Mars", "Billie Eilish", "Coldplay",
    "Ed Sheeran", "Taylor Swift", "Ariana Grande", "Dua Lipa",
    "Justin Bieber", "Shawn Mendes", "One Direction", "Imagine Dragons",
    "Tulus", "NIKI", "Hindia", "Bernadya",
    "Sal Priadi", "Raim Laode", "Denny Caknan", "Judika",
    "YOASOBI", "Ado", "BTS", "BLACKPINK"
)

private val GENRE_GRADIENTS = listOf(
    listOf(Color(0xFF8A5A2B), Color(0xFF3E2A17)),
    listOf(Color(0xFF5B4A8A), Color(0xFF241B3E)),
    listOf(Color(0xFF2B6E6A), Color(0xFF12312E)),
    listOf(Color(0xFF8A2B4A), Color(0xFF3E1222)),
    listOf(Color(0xFF2B4A8A), Color(0xFF12203E)),
    listOf(Color(0xFF6E8A2B), Color(0xFF2E3E12))
)

// Written from parallel async fetches on IO threads (genre and artist
// grids at once): a plain HashMap is not safe for concurrent puts and
// can corrupt or spin. Synchronized wrapper, null values still allowed.
private val artistImageCache: MutableMap<String, String?> =
    Collections.synchronizedMap(mutableMapOf())

private suspend fun fetchArtistImage(name: String): String? {
    if (artistImageCache.containsKey(name)) return artistImageCache[name]
    val url = withContext(Dispatchers.IO) {
        try {
            val q = URLEncoder.encode(name, "UTF-8")
            val conn = URL(
                "https://itunes.apple.com/search?term=$q&entity=song&limit=1"
            ).openConnection().apply {
                connectTimeout = 3000
                readTimeout = 3000
            }
            val text = conn.getInputStream().bufferedReader().use { it.readText() }
            JSONObject(text).optJSONArray("results")
                ?.optJSONObject(0)?.optString("artworkUrl100")
                ?.replace("100x100", "300x300")
        } catch (ce: CancellationException) {
            // Dialog closed mid-fetch: cancellation must propagate,
            // not be swallowed as a missing image.
            throw ce
        } catch (t: Throwable) {
            null
        }
    }
    artistImageCache[name] = url
    return url
}

@Composable
private fun TasteCircle(
    label: String,
    selected: Boolean,
    imageUrl: String?,
    gradient: List<Color>,
    testTag: String,
    onClick: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick)
            .padding(vertical = 4.dp).testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape)
                .background(Brush.linearGradient(gradient))
                .border(
                    width = if (selected) 3.dp else 1.dp,
                    color = if (selected) accents.goldAccent else accents.cardBorder,
                    shape = CircleShape
                )
        ) {
            if (!imageUrl.isNullOrBlank()) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape)
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.MusicNote,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.55f),
                    modifier = Modifier.size(28.dp)
                )
            }
            if (selected) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.align(Alignment.BottomEnd).size(24.dp)
                        .clip(CircleShape).background(accents.goldAccent)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) accents.goldSoft
            else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.heightIn(min = 28.dp)
        )
    }
}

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
    val artistImages = remember { mutableStateMapOf<String, String?>() }
    val genreImages = remember { mutableStateMapOf<String, String?>() }
    LaunchedEffect(Unit) {
        for (chunk in CURATED_GENRES.chunked(6)) {
            coroutineScope {
                chunk.map { genre -> async { genre to fetchArtistImage(genre) } }
                    .awaitAll().forEach { (genre, url) -> genreImages[genre] = url }
            }
        }
    }
    val allArtistOptions = remember(selectedArtists) {
        (CURATED_ARTISTS + selectedArtists.toList()).distinctBy { it.lowercase() }
    }
    LaunchedEffect(allArtistOptions) {
        for (chunk in allArtistOptions.chunked(6)) {
            coroutineScope {
                chunk.map { artist -> async { artist to fetchArtistImage(artist) } }
                    .awaitAll().forEach { (artist, url) -> artistImages[artist] = url }
            }
        }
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
                modifier = Modifier.fillMaxWidth().heightIn(max = 540.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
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
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier = Modifier.fillMaxWidth().height(210.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(CURATED_GENRES) { genre ->
                        val isSelected = selectedGenres.any { it.equals(genre, ignoreCase = true) }
                        TasteCircle(
                            label = genre,
                            selected = isSelected,
                            imageUrl = genreImages[genre],
                            gradient = GENRE_GRADIENTS[
                                (genre.hashCode() and Int.MAX_VALUE) % GENRE_GRADIENTS.size
                            ],
                            testTag = "taste_genre_${genre.lowercase().replace(" ", "_")}",
                            onClick = {
                                selectedGenres = if (isSelected) {
                                    selectedGenres.filterNot {
                                        it.equals(genre, ignoreCase = true)
                                    }.toSet()
                                } else selectedGenres + genre
                            }
                        )
                    }
                }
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
                        modifier = Modifier.weight(1f).testTag("taste_custom_artist_input"),
                        shape = RoundedCornerShape(14.dp)
                    )
                    IconButton(
                        onClick = { addCustomArtist() },
                        enabled = customArtistInput.isNotBlank(),
                        modifier = Modifier.minimumInteractiveComponentSize()
                            .testTag("taste_add_custom_artist_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = strings.tasteArtistsLabel,
                            tint = if (customArtistInput.isNotBlank()) accents.goldAccent
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier = Modifier.fillMaxWidth().height(210.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(allArtistOptions) { artist ->
                        val isSelected = selectedArtists.any { it.equals(artist, ignoreCase = true) }
                        TasteCircle(
                            label = artist,
                            selected = isSelected,
                            imageUrl = artistImages[artist],
                            gradient = GENRE_GRADIENTS[
                                (artist.hashCode() and Int.MAX_VALUE) % GENRE_GRADIENTS.size
                            ],
                            testTag = "taste_artist_${artist.lowercase().replace(" ", "_")}",
                            onClick = {
                                selectedArtists = if (isSelected) {
                                    selectedArtists.filterNot {
                                        it.equals(artist, ignoreCase = true)
                                    }.toSet()
                                } else selectedArtists + artist
                            }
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
                    } else selectedArtists.toList()
                    onSave(selectedGenres.toList(), finalArtists)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = accents.goldAccent,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.minimumInteractiveComponentSize().testTag("taste_save_button")
            ) {
                Text(strings.tasteSaveAction, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onSkipOrDismiss,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("taste_skip_button")
            ) {
                Text(
                    text = if (isOnboarding) strings.tasteSkipAction else strings.cancel,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    )
}
