package com.example.ui.components

import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import coil.request.ImageRequest
import com.example.R
import com.example.data.local.PlaylistEntity
import com.example.data.local.TrackEntity
import com.example.ui.displayArtist
import com.example.ui.displayTitle
import com.example.ui.formatDurationClock
import com.example.ui.formatListeningDurationReadable
import com.example.ui.formatSampleRateKhz
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.technicalSummary
import com.example.ui.theme.LocalAppThemeOption
import com.example.ui.theme.LocalEnbeesAccents
import com.example.ui.theme.enbeesCardTexture
import com.example.ui.theme.materialForTheme

interface TrackArtworkLoader {
    fun peekMemory(uriString: String?): ByteArray?
    suspend fun loadArtworkBytes(context: Context, track: TrackEntity): ByteArray?
}

val LocalTrackArtworkLoader = staticCompositionLocalOf<TrackArtworkLoader?> { null }

private val EnbeesEmblemBackdrop = Color(0xFF050506)


/**
 * Pixel-style loading: a morphing rounded shape that rotates and
 * breathes between circle and soft polygon, Material 3 Expressive
 * style, in Enbees gold by default.
 */
@Composable
fun EnbeesLoadingIndicator(
    modifier: Modifier = Modifier,
    color: Color = Color(0xFFC08A52),
    strokeWidth: Dp = 3.dp
) {
    val transition = rememberInfiniteTransition(label = "enbeesLoading")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)),
        label = "rotation"
    )
    val morph by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(700, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "morph"
    )
    Canvas(modifier = modifier.size(40.dp)) {
        val center = this.center
        val baseRadius = size.minDimension / 2f * 0.78f
        val lobes = 5
        val amplitude = 0.16f * morph
        val path = Path()
        val steps = 90
        for (i in 0..steps) {
            val angle = (i.toFloat() / steps) * 2f * PI.toFloat()
            val r = baseRadius * (1f + amplitude * sin(lobes * angle + rotation * PI.toFloat() / 180f))
            val x = center.x + r * cos(angle + rotation * PI.toFloat() / 180f)
            val y = center.y + r * sin(angle + rotation * PI.toFloat() / 180f)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, color = color, style = Stroke(width = strokeWidth.toPx()))
    }
}

@Composable
fun EnbeesBrandLogo(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp,
    borderAlpha: Float = 0.55f
) {
    val accents = LocalEnbeesAccents.current
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(EnbeesEmblemBackdrop)
            .border(0.75.dp, accents.goldAccent.copy(alpha = borderAlpha), shape),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.enbees_logo),
            contentDescription = "Enbees Music",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .padding(2.dp)
        )
    }
}

@Composable
fun RemoteArtworkBox(
    imageUrl: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp,
    artSizePx: Int = 240
) {
    val context = LocalContext.current
    // Same rule as AlbumArtImage: logo only on blank/error, never
    // under a loading artwork, and the Coil request is remembered.
    var showLogoFallback by remember(imageUrl) { mutableStateOf(imageUrl.isBlank()) }
    val imageRequest = remember(context, imageUrl, artSizePx) {
        if (imageUrl.isBlank()) null else ImageRequest.Builder(context)
            .data(imageUrl)
            .size(artSizePx)
            .crossfade(true)
            .build()
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(if (showLogoFallback) EnbeesEmblemBackdrop else MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center
    ) {
        if (showLogoFallback) {
            Image(
                painter = painterResource(id = R.drawable.enbees_logo),
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(3.dp)
            )
        }
        if (imageRequest != null) {
            AsyncImage(
                model = imageRequest,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                onError = { showLogoFallback = true },
                onSuccess = { showLogoFallback = false },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun EnbeesSurfaceCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp? = null,
    containerColor: Color? = null,
    borderColor: Color? = null,
    borderWidth: Dp = 0.75.dp,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val material = materialForTheme(LocalAppThemeOption.current)
    val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.45f
    val defaultFrostedBg = MaterialTheme.colorScheme.surfaceContainerLow.copy(
        alpha = if (isDarkSurface) 0.72f else 0.82f
    )
    val defaultGlassBorder = if (material.doubleBorder) {
        accents.goldAccent.copy(alpha = 0.75f)
    } else if (isDarkSurface) {
        Color.White.copy(alpha = 0.11f)
    } else {
        accents.cardBorder.copy(alpha = 0.75f)
    }
    val resolvedRadius = cornerRadius ?: material.cardRadius
    val shape = RoundedCornerShape(resolvedRadius)
    val baseModifier = modifier
        .fillMaxWidth()
        .padding(horizontal = 20.dp)
        .let { if (onClick != null) it.clip(shape).clickable(onClick = onClick) else it }
    Surface(
        modifier = baseModifier,
        shape = shape,
        color = containerColor ?: defaultFrostedBg,
        border = BorderStroke(
            if (material.doubleBorder) material.borderWidth else borderWidth,
            borderColor ?: defaultGlassBorder
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .enbeesCardTexture(material, accents.goldAccent)
        ) {
            Column(
                modifier = Modifier.padding(contentPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content
            )
            if (material.doubleBorder) {
                // Inner gilded rule, like the double frame on a manuscript page.
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .padding(4.dp)
                        .border(
                            width = 0.75.dp,
                            color = accents.goldAccent.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(
                                (resolvedRadius.value - 4f).coerceAtLeast(2f).dp
                            )
                        )
                )
            }
        }
    }
}

@Composable
fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    switchModifier: Modifier = Modifier,
    icon: ImageVector? = null,
    titleColor: Color? = null,
    iconTint: Color? = null
) {
    val accents = LocalEnbeesAccents.current
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (icon != null) {
            val material = materialForTheme(LocalAppThemeOption.current)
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
                    tint = iconTint ?: accents.goldAccent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = titleColor ?: MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            // Stage-2 minimalist settings: descriptive subtitles are not
            // rendered; the icon + short title carries the row.
            if (subtitle.length in 1..28) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = accents.goldAccent
            ),
            modifier = switchModifier
        )
    }
}


/**
 * Artwork URL safe to show on a player surface right now.
 *
 * Online tracks often start with a platform thumbnail (YouTube fan-upload
 * frame, waveform placeholder) that identity revision/enrichment replaces
 * with the official cover a few hundred ms later. Showing the thumbnail
 * first makes the player flash the wrong artwork, so suspicious artwork
 * is held back behind the Enbees placeholder while revision runs. If no
 * official cover arrives within the revision budget, the thumbnail is
 * revealed rather than leaving the player blank forever.
 */
@Composable
fun rememberPlayerArtworkUrl(track: TrackEntity?): String? {
    val raw = track?.filePath?.takeIf { it.startsWith("http", ignoreCase = true) }
    val suspicious = raw != null && track.isOnlineStream &&
        (raw.contains("ytimg.com", ignoreCase = true) ||
            raw.contains("waveform", ignoreCase = true))
    var revealSuspicious by remember(track?.uriString) { mutableStateOf(false) }
    LaunchedEffect(track?.uriString) {
        if (suspicious) {
            delay(3000L)
            revealSuspicious = true
        }
    }
    return if (suspicious && !revealSuspicious) null else raw
}

@Composable
fun AlbumArtImage(
    track: TrackEntity?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp,
    artSizePx: Int = 180,
    hideUnrevisedArtwork: Boolean = false
) {
    val accents = LocalEnbeesAccents.current
    val context = LocalContext.current
    val artworkLoader = LocalTrackArtworkLoader.current
    val playerArtUrl = rememberPlayerArtworkUrl(track)
    val rawRemoteArtUrl = remember(track?.filePath) {
        track?.filePath?.takeIf { it.startsWith("http", ignoreCase = true) }
    }
    val remoteArtUrl = if (hideUnrevisedArtwork) playerArtUrl else rawRemoteArtUrl
    val artBytes by produceState<ByteArray?>(
        initialValue = artworkLoader?.peekMemory(track?.uriString),
        key1 = track?.uriString,
        key2 = remoteArtUrl
    ) {
        value = if (track != null && remoteArtUrl == null) {
            artworkLoader?.loadArtworkBytes(context, track)
        } else null
    }

    val imageModel: Any? = remoteArtUrl ?: artBytes
    // Logo fallback only when there is no artwork or it failed.
    // Showing it while loading composed (and decoded) the logo
    // PNG underneath every card on the online home, which froze
    // scrolling shelves while dozens of artworks streamed in.
    var showLogoFallback by remember(imageModel) { mutableStateOf(imageModel == null) }
    // Remembered request: rebuilding it on every recomposition
    // restarted Coil work for cards that had not changed.
    val imageRequest = remember(context, imageModel, artSizePx) {
        imageModel?.let {
            ImageRequest.Builder(context)
                .data(it)
                .size(artSizePx)
                .crossfade(true)
                .build()
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .border(1.dp, accents.cardBorder, RoundedCornerShape(cornerRadius))
            .background(if (showLogoFallback) EnbeesEmblemBackdrop else MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center
    ) {
        if (showLogoFallback) {
            Image(
                painter = painterResource(id = R.drawable.enbees_logo),
                contentDescription = track?.title ?: "Enbees Music",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(3.dp)
            )
        }
        if (imageRequest != null) {
            AsyncImage(
                model = imageRequest,
                contentDescription = track?.album ?: "Album Art",
                contentScale = ContentScale.Crop,
                onError = { showLogoFallback = true },
                onSuccess = { showLogoFallback = false },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun FormatSpecBadge(
    track: TrackEntity,
    modifier: Modifier = Modifier
) {
    val accents = LocalEnbeesAccents.current
    val material = materialForTheme(LocalAppThemeOption.current)
    val isHighTier = track.isHiRes || track.isLossless
    val label = when {
        track.isHiRes -> "HI-RES ${track.formatLabel}"
        track.isLossless -> "LOSSLESS ${track.formatLabel}"
        else -> track.formatLabel
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(material.badgeRadius),
        color = if (isHighTier) accents.hiResGoldBg else MaterialTheme.colorScheme.surfaceContainerHighest,
        border = if (isHighTier) BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.6f)) else null
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (isHighTier) accents.hiResGoldText else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun TrackRowItem(
    track: TrackEntity,
    isCurrentTrack: Boolean,
    onPlayClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onShowDetails: () -> Unit,
    modifier: Modifier = Modifier,
    subtitleOverride: String? = null,
    onEditTags: (() -> Unit)? = null,
    onRemoveFromList: (() -> Unit)? = null,
    isOnlineStream: Boolean = track.isOnlineStream,
    isResolvingStream: Boolean = false,
    downloadProgress: Int? = null,
    isDownloaded: Boolean = false,
    onDownloadClick: (() -> Unit)? = null,
    onNotInterested: (() -> Unit)? = null,
    showPlatformBadge: Boolean = true
) {
    val accents = LocalEnbeesAccents.current
    val material = materialForTheme(LocalAppThemeOption.current)
    val strings = LocalAppStrings.current
    val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.45f
    var menuExpanded by remember { mutableStateOf(false) }
    // Small screens / large system font: title must stay readable, so
    // inline actions move into the three-dot menu and text shrinks.
    val fontScale = LocalDensity.current.fontScale
    val compactRow = fontScale > 1.12f || LocalConfiguration.current.screenWidthDp < 380
    val onlinePlatform = remember(track.folderName) {
        if (isOnlineStream) OnlineSourceBrand.fromFolderName(track.folderName) else null
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(material.cardRadius))
            .clickable(onClick = onPlayClick)
            .testTag("track_item_${track.stableId.hashCode()}"),
        shape = RoundedCornerShape(material.cardRadius),
        color = if (isCurrentTrack) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = if (isDarkSurface) 0.72f else 0.82f)
        },
        border = BorderStroke(
            width = if (isCurrentTrack) 1.2.dp else material.borderWidth,
            color = if (isCurrentTrack) {
                accents.goldAccent.copy(alpha = 0.85f)
            } else if (material.doubleBorder) {
                accents.goldAccent.copy(alpha = 0.65f)
            } else if (isDarkSurface) {
                Color.White.copy(alpha = 0.09f)
            } else {
                accents.cardBorder.copy(alpha = 0.7f)
            }
        )
    ) {
      Box(
        modifier = Modifier
            .fillMaxWidth()
            .enbeesCardTexture(material, accents.goldAccent)
      ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(if (compactRow) 44.dp else 52.dp), contentAlignment = Alignment.Center) {
                AlbumArtImage(
                    track = track,
                    modifier = Modifier.size(if (compactRow) 44.dp else 52.dp),
                    cornerRadius = material.artworkRadius
                )
                if (isResolvingStream) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(material.artworkRadius))
                            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.65f)),
                        contentAlignment = Alignment.Center
                    ) {
                        EnbeesLoadingIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                            color = accents.goldAccent
                        )
                    }
                } else if (isCurrentTrack) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(material.artworkRadius))
                            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.GraphicEq,
                            contentDescription = "Playing",
                            tint = accents.goldAccent,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                if (showPlatformBadge && onlinePlatform != null && !isResolvingStream) {
                    PlatformAppIconBadge(
                        platform = onlinePlatform,
                        size = 20.dp,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(2.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.displayTitle(),
                    style = if (compactRow) {
                        MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, lineHeight = 19.sp)
                    } else {
                        MaterialTheme.typography.titleMedium
                    },
                    color = if (isCurrentTrack) accents.goldSoft else MaterialTheme.colorScheme.onSurface,
                    maxLines = if (compactRow) 2 else 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                val shownArtist = track.displayArtist()
                val trackSubtitle = subtitleOverride ?: if (track.durationMs > 0L) {
                    "$shownArtist • ${formatDurationClock(track.durationMs)}"
                } else {
                    shownArtist
                }
                Text(
                    text = trackSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(5.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FormatSpecBadge(track = track)
                    val specText = buildString {
                        if (track.isLossless && track.bitDepth > 0) {
                            append("${track.bitDepth}bit/${formatSampleRateKhz(track.sampleRateHz)}")
                            if (track.bitrateKbps > 0) {
                                append(" • ${track.bitrateKbps} kbps")
                            }
                        } else if (track.bitrateKbps > 0) {
                            append("${track.bitrateKbps} kbps")
                            if (track.sampleRateHz > 0) {
                                append(" • ${formatSampleRateKhz(track.sampleRateHz)}")
                            }
                        } else if (track.sampleRateHz > 0) {
                            append(formatSampleRateKhz(track.sampleRateHz))
                        }
                    }
                    if (specText.isNotEmpty()) {
                        Text(
                            text = specText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (!isOnlineStream && !compactRow) {
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("fav_button_${track.stableId.hashCode()}")
                ) {
                    Icon(
                        imageVector = if (track.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = if (track.isFavorite) "Remove from Favorites" else "Add to Favorites",
                        tint = if (track.isFavorite) accents.goldAccent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = onAddToPlaylist,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("add_to_playlist_${track.stableId.hashCode()}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PlaylistAdd,
                        contentDescription = strings.addToPlaylist,
                        tint = accents.goldSoft
                    )
                }
            } else if (downloadProgress != null) {
                EnbeesLoadingIndicator(
                    modifier = Modifier
                        .padding(horizontal = 6.dp)
                        .size(16.dp),
                    strokeWidth = 2.dp,
                    color = accents.goldAccent
                )
            } else if (isDownloaded) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = strings.downloadedOffline,
                    tint = accents.goldAccent,
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .size(16.dp)
                )
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("track_more_menu_${track.stableId.hashCode()}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = "Track options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    if (isOnlineStream || compactRow) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (track.isFavorite) "${strings.smartFavoritesTitle} ✓" else strings.smartFavoritesTitle
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (track.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                    contentDescription = if (track.isFavorite) "Remove from Favorites" else "Add to Favorites",
                                    tint = if (track.isFavorite) accents.goldAccent else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onToggleFavorite()
                            },
                            modifier = Modifier.testTag("fav_button_${track.stableId.hashCode()}")
                        )
                    }
                    if (isOnlineStream && onDownloadClick != null) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    when {
                                        downloadProgress != null && downloadProgress >= 0 ->
                                            String.format(strings.downloadingProgressFormat, downloadProgress)
                                        downloadProgress != null -> strings.downloadOffline
                                        isDownloaded -> strings.downloadedOffline
                                        else -> strings.downloadOffline
                                    }
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    if (isDownloaded) Icons.Outlined.CheckCircle else Icons.Outlined.Download,
                                    contentDescription = null,
                                    tint = if (isDownloaded) accents.goldAccent else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                if (downloadProgress == null) onDownloadClick()
                            },
                            modifier = Modifier.testTag("download_track_${track.stableId.hashCode()}")
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(strings.addToPlaylist) },
                        leadingIcon = { Icon(Icons.Outlined.PlaylistAdd, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onAddToPlaylist()
                        },
                        modifier = if (isOnlineStream) Modifier.testTag("add_to_playlist_${track.stableId.hashCode()}") else Modifier
                    )
                    DropdownMenuItem(
                        text = { Text(strings.audioTechDetails) },
                        leadingIcon = { Icon(Icons.Outlined.Headphones, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onShowDetails()
                        }
                    )
                    if (onNotInterested != null) {
                        DropdownMenuItem(
                            text = { Text(strings.notInterestedAction) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Block,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onNotInterested()
                            },
                            modifier = Modifier.testTag("not_interested_button_${track.stableId.hashCode()}")
                        )
                    }
                    if (onEditTags != null && !isOnlineStream) {
                        DropdownMenuItem(
                            text = { Text(strings.editTrackInfo) },
                            leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onEditTags()
                            }
                        )
                    }
                    if (onRemoveFromList != null) {
                        DropdownMenuItem(
                            text = { Text(strings.removeFromList) },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onRemoveFromList()
                            },
                            modifier = Modifier.testTag("remove_button_${track.stableId.hashCode()}")
                        )
                    }
                }
            }
        }
        if (material.doubleBorder) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .padding(3.5.dp)
                    .border(
                        width = 0.75.dp,
                        color = accents.goldAccent.copy(alpha = 0.40f),
                        shape = RoundedCornerShape(
                            (material.cardRadius.value - 3.5f).coerceAtLeast(2f).dp
                        )
                    )
            )
        }
      }
    }
}

@Composable
fun MiniPlayerBar(
    track: TrackEntity,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalEnbeesAccents.current
    val material = materialForTheme(LocalAppThemeOption.current)
    val strings = LocalAppStrings.current
    val rawProgress = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val progress by animateFloatAsState(targetValue = rawProgress, label = "mini_progress")

    val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.45f
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(material.cardRadius))
            .clickable(onClick = onOpenNowPlaying)
            .testTag("mini_player_bar"),
        shape = RoundedCornerShape(material.cardRadius),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDarkSurface) 0.80f else 0.88f),
        border = BorderStroke(
            width = 0.85.dp,
            color = if (isDarkSurface) accents.goldAccent.copy(alpha = 0.36f) else accents.goldAccent.copy(alpha = 0.45f)
        ),
        tonalElevation = 4.dp
    ) {
        Column(modifier = Modifier.enbeesCardTexture(material, accents.goldAccent)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AlbumArtImage(
                    track = track,
                    modifier = Modifier.size(44.dp),
                    cornerRadius = material.artworkRadius
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.displayTitle(),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${track.displayArtist()} • ${track.technicalSummary()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = accents.goldAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(accents.goldAccent, MaterialTheme.colorScheme.secondary)
                            )
                        )
                        .testTag("mini_play_pause_button")
                ) {
                    Icon(
                        imageVector = if (isPlaying) EnbeesIcons.Pause else EnbeesIcons.Play,
                        contentDescription = if (isPlaying) strings.pause else strings.play,
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                IconButton(
                    onClick = onSkipNext,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("mini_next_button")
                ) {
                    Icon(
                        imageVector = EnbeesIcons.SkipNext,
                        contentDescription = strings.next,
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp),
                color = accents.goldAccent,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            )
        }
    }
}

@Composable
fun ListeningReminderDialog(
    sessionMs: Long,
    reminderMinutes: Int,
    onPauseAndRest: () -> Unit,
    onContinueListening: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    AlertDialog(
        onDismissRequest = onContinueListening,
        icon = {
            Icon(
                imageVector = Icons.Outlined.Timer,
                contentDescription = null,
                tint = accents.goldAccent,
                modifier = Modifier.size(32.dp)
            )
        },
        title = {
            Text(
                text = strings.reminderTitle,
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Listening duration: ${formatListeningDurationReadable(sessionMs)} ($reminderMinutes min limit).",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "Resting your ears helps preserve sensitivity for subtle Hi-Res audio details.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onPauseAndRest,
                colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent),
                modifier = Modifier.testTag("reminder_pause_button")
            ) {
                Text(strings.pause, color = MaterialTheme.colorScheme.onPrimary)
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onContinueListening,
                modifier = Modifier.testTag("reminder_continue_button")
            ) {
                Text(strings.play)
            }
        }
    )
}

@Composable
fun AddToPlaylistDialog(
    track: TrackEntity,
    playlists: List<PlaylistEntity>,
    onSelectPlaylist: (PlaylistEntity) -> Unit,
    onCreateNewPlaylist: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    var creatingNew by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = strings.addToPlaylist,
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (creatingNew) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text(strings.playlistNameLabel) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else if (playlists.isEmpty()) {
                    Text(
                        text = strings.noCustomPlaylistDesc,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(modifier = Modifier.height(180.dp)) {
                        items(playlists, key = { it.id }) { pl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectPlaylist(pl) }
                                    .padding(vertical = 10.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PlaylistAdd,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = pl.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (creatingNew) {
                Button(
                    onClick = {
                        if (newName.isNotBlank()) {
                            onCreateNewPlaylist(newName)
                            creatingNew = false
                            newName = ""
                        }
                    }
                ) {
                    Text(strings.save)
                }
            } else {
                TextButton(onClick = { creatingNew = true }) {
                    Text("+ ${strings.newPlaylistTitle}")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.close)
            }
        }
    )
}

@Composable
fun AudioDetailsDialog(
    track: TrackEntity,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val sizeLabel = if (track.isOnlineStream || track.fileSizeBytes <= 0L) {
        OnlineSourceBrand.fromFolderName(track.folderName)?.displayName ?: "Online Stream"
    } else {
        String.format("%.2f MB", track.fileSizeBytes / (1024.0 * 1024.0))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = strings.audioTechDetails,
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailRow("Title", track.title)
                DetailRow("Artist", track.artist)
                DetailRow("Album", track.album)
                DetailRow("Format", track.formatLabel + if (track.isHiRes) " (Hi-Res)" else if (track.isLossless) " (Lossless)" else "")
                DetailRow("Sample Rate", formatSampleRateKhz(track.sampleRateHz))
                if (track.bitDepth > 0) DetailRow("Bit Depth", "${track.bitDepth}-bit")
                if (track.bitrateKbps > 0) DetailRow("Bitrate", "${track.bitrateKbps} kbps")
                DetailRow("Channels", if (track.channels == 1) "Mono" else "Stereo (${track.channels}ch)")
                DetailRow(if (track.isOnlineStream) "Source" else "File Size", sizeLabel)
                DetailRow("Folder / Platform", track.folderName)
                DetailRow("Total Played", formatListeningDurationReadable(track.totalPlayedMs))
                DetailRow("Play Count", "${track.playCount}x")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.close)
            }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun EditTrackTagsDialog(
    track: TrackEntity,
    onSave: (title: String, artist: String, album: String) -> Unit,
    onDismiss: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    var title by remember(track.uriString) { mutableStateOf(track.title) }
    var artist by remember(track.uriString) {
        mutableStateOf(if (track.artist == "Artis Tidak Diketahui") "" else track.artist)
    }
    var album by remember(track.uriString) { mutableStateOf(track.album) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = strings.editTrackInfo,
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Update title, artist, or album tags for better library organization and accurate online lyrics matching.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text("Artist") },
                    placeholder = { Text("e.g. Tulus, NIKI, Adele") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = album,
                    onValueChange = { album = it },
                    label = { Text("Album") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, artist, album) },
                colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent)
            ) {
                Text(strings.save, color = MaterialTheme.colorScheme.onPrimary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancel)
            }
        }
    )
}

@Composable
fun ConfirmRemoveTrackDialog(
    track: TrackEntity,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error
            )
        },
        title = {
            Text(
                text = strings.confirmRemoveTitle,
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Text(
                text = String.format(strings.confirmRemoveBodyFormat, track.title),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag("confirm_remove_track_button")
            ) {
                Text(strings.removeFromList, color = MaterialTheme.colorScheme.onError)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancel)
            }
        }
    )
}
