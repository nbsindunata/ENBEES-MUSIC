package com.example.ui.screens

import com.example.ui.components.EnbeesLoadingIndicator

import android.os.Build
import com.example.player.PowerDataSaverConfig
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Translate
import com.example.ui.components.EnbeesIcons
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.LyricsEntity
import com.example.data.lyrics.LrcLine
import com.example.data.lyrics.LrcParser
import com.example.ui.i18n.LocalAppStrings
import com.example.viewmodel.LyricsUiStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Multi-line wrapped karaoke sweep text.
 * Renders a soft dimmed base text layer and clips the glowing highlighted layer
 * horizontally line-by-line according to [sweepProgress] (0f..1f).
 */
@Composable
fun KaraokeSweepText(
    text: String,
    sweepProgress: Float,
    style: TextStyle,
    dimColor: Color,
    activeColor: Color,
    glowColor: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    baseShadow: Shadow? = null
) {
    var layoutResult by remember(text, style) { mutableStateOf<TextLayoutResult?>(null) }
    val clampedProgress = sweepProgress.coerceIn(0f, 1f)

    val highlightShape = remember(layoutResult, clampedProgress, text) {
        val layout = layoutResult
        GenericShape { size, _ ->
            if (clampedProgress <= 0.001f) {
                return@GenericShape
            }
            if (clampedProgress >= 0.999f || layout == null || layout.lineCount == 0) {
                addRect(Rect(0f, 0f, size.width, size.height))
                return@GenericShape
            }
            val totalChars = text.length.coerceAtLeast(1)
            val targetChar = (clampedProgress * totalChars).coerceIn(0f, totalChars.toFloat())
            for (lineIdx in 0 until layout.lineCount) {
                val lineStart = layout.getLineStart(lineIdx)
                val lineEnd = layout.getLineEnd(lineIdx, visibleEnd = true).coerceAtLeast(lineStart + 1)
                val lineLeft = layout.getLineLeft(lineIdx)
                val lineRight = layout.getLineRight(lineIdx)
                val lineTop = layout.getLineTop(lineIdx) - 4f
                val lineBottom = layout.getLineBottom(lineIdx) + 4f

                when {
                    targetChar >= lineEnd -> {
                        addRect(Rect(lineLeft - 2f, lineTop, lineRight + 4f, lineBottom))
                    }
                    targetChar > lineStart -> {
                        val charFloor = targetChar.toInt().coerceIn(lineStart, (lineEnd - 1).coerceAtLeast(lineStart))
                        val charFrac = (targetChar - charFloor).coerceIn(0f, 1f)
                        val box = layout.getBoundingBox(charFloor)
                        val sweepX = (box.left + (box.right - box.left) * charFrac).coerceIn(lineLeft, lineRight + 4f)
                        addRect(Rect(lineLeft - 2f, lineTop, sweepX, lineBottom))
                        break
                    }
                    else -> break
                }
            }
        }
    }

    Box(modifier = modifier) {
        Text(
            text = text,
            style = if (baseShadow != null) style.copy(shadow = baseShadow) else style,
            color = dimColor,
            maxLines = maxLines,
            overflow = overflow,
            onTextLayout = { layoutResult = it }
        )
        if (clampedProgress > 0.001f) {
            Text(
                text = text,
                style = style.copy(
                    shadow = Shadow(
                        color = glowColor.copy(alpha = 0.65f),
                        offset = Offset(0f, 1f),
                        blurRadius = 14f
                    )
                ),
                color = activeColor,
                maxLines = maxLines,
                overflow = overflow,
                modifier = Modifier.clip(highlightShape)
            )
        }
    }
}

/**
 * Compact single-line karaoke preview displayed beneath the track artist in Turntable Player mode.
 */
@Composable
fun SingleLineKaraokePreview(
    parsedSynced: List<LrcLine>,
    positionMs: Long,
    palette: PlayerAtmospherePalette,
    fallbackHint: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeIdx = remember(parsedSynced, positionMs) {
        LrcParser.findActiveLineIndex(parsedSynced, positionMs)
    }
    val rawActiveLine = parsedSynced.getOrNull(activeIdx)
    val nextLine = if (activeIdx >= 0) {
        parsedSynced.getOrNull(activeIdx + 1)
    } else {
        parsedSynced.firstOrNull()
    }
    // In a long vocal gap, preview the upcoming line dimmed instead of
    // holding the previous line (or wrapping to the first line).
    val activeLineEndMs = rawActiveLine?.endTimeMs
        ?: nextLine?.timeMs?.let { nextStart ->
            rawActiveLine?.let { it.timeMs + ((nextStart - it.timeMs) * 0.9f).toLong() }
        }
    // No upper bound on the gap preview: with one, the previewed
    // next line flipped back to the finished line 1.5 s before it
    // started, then forward again when it became active -- the
    // list visibly scrolled down, up, down. Once previewed, the
    // next line stays until it is the active line.
    val inGap = rawActiveLine != null && nextLine != null &&
        activeLineEndMs != null && positionMs > activeLineEndMs + 650L &&
        positionMs < nextLine.timeMs
    val activeLine = when {
        inGap -> nextLine
        rawActiveLine != null -> rawActiveLine
        else -> parsedSynced.firstOrNull()
    }
    val nextLineStart = if (activeIdx >= 0) parsedSynced.getOrNull(activeIdx + 1)?.timeMs else null
    val sweep = if (activeLine != null && activeIdx >= 0 && !inGap) {
        LrcParser.computeLineSweepProgress(activeLine, nextLineStart, positionMs)
    } else 0f

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (activeLine != null) {
            KaraokeSweepText(
                text = activeLine.text,
                sweepProgress = sweep,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 20.sp
                ),
                dimColor = palette.onSurfaceMuted.copy(alpha = 0.62f),
                activeColor = palette.accentSoft,
                glowColor = palette.accentGlow,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
        } else {
            Text(
                text = fallbackHint,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.onSurfaceMuted.copy(alpha = 0.65f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
        Text(
            text = "›",
            style = MaterialTheme.typography.titleMedium,
            color = palette.onSurfaceMuted.copy(alpha = 0.72f),
            modifier = Modifier.padding(start = 2.dp)
        )
    }
}

/**
 * Full-screen synchronized word-by-word karaoke lyrics panel with depth blur,
 * inline AI translations, and the YouLyPlus-style Source & Translate bottom bar.
 */
@Composable
fun KaraokeLyricsView(
    trackTitle: String,
    lyrics: LyricsEntity?,
    parsedSynced: List<LrcLine>,
    lyricsStatus: LyricsUiStatus,
    isAutoFetchingLyrics: Boolean,
    positionMs: Long,
    palette: PlayerAtmospherePalette,
    translatedLines: Map<Int, String>,
    showTranslatedLyrics: Boolean,
    isTranslatingLyrics: Boolean,
    onSeekTo: (Long) -> Unit,
    onFetchOnline: () -> Unit,
    onOpenManualEdit: () -> Unit,
    onOpenLyricsTools: () -> Unit,
    onToggleTranslate: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    forceDarkBackdrop: Boolean = false
) {
    val strings = LocalAppStrings.current
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var userPausedAutoScroll by remember { mutableStateOf(false) }
    var lyricsDragGeneration by remember { mutableIntStateOf(0) }
    var hasInitialCentered by remember(trackTitle, parsedSynced.size, parsedSynced.firstOrNull()?.timeMs) {
        mutableStateOf(false)
    }

    val activeIndex = remember(parsedSynced, positionMs) {
        LrcParser.findActiveLineIndex(parsedSynced, positionMs)
    }
    // Long instrumental gap: preview the upcoming line dimmed and
    // centered instead of holding the finished line at full strength
    // (same rule as the single-line preview).
    val gapNextIndex = activeIndex + 1
    val inInstrumentalGap = run {
        val current = parsedSynced.getOrNull(activeIndex)
        val next = parsedSynced.getOrNull(gapNextIndex)
        if (current == null || next == null) {
            false
        } else {
            val currentEndMs = current.endTimeMs
                ?: (current.timeMs + ((next.timeMs - current.timeMs) * 0.9f).toLong())
            positionMs > currentEndMs + 650L && positionMs < next.timeMs
        }
    }
    val displayActiveIndex = if (inInstrumentalGap) gapNextIndex else activeIndex
    val effectiveCenterIndex = when {
        displayActiveIndex >= 0 -> displayActiveIndex
        parsedSynced.isNotEmpty() -> 0
        else -> -1
    }

    val isLightBackdrop = remember(palette.midBg, forceDarkBackdrop) {
        !forceDarkBackdrop && palette.midBg.luminance() > 0.48f
    }
    val activeLyricColor = if (isLightBackdrop) Color(0xFF121010) else Color.White
    val activeDimColor = if (isLightBackdrop) Color(0xFF3A3432).copy(alpha = 0.62f) else Color.White.copy(alpha = 0.58f)
    val inactiveLyricColor = if (isLightBackdrop) Color(0xFF24201F) else Color.White.copy(alpha = 0.92f)
    val activeGlowColor = if (isLightBackdrop) palette.accentGlow else Color.Black.copy(alpha = 0.72f)
    val lyricShadow = remember(isLightBackdrop) {
        if (isLightBackdrop) {
            Shadow(
                color = Color.White.copy(alpha = 0.55f),
                offset = Offset(0f, 1f),
                blurRadius = 4f
            )
        } else {
            Shadow(
                color = Color.Black.copy(alpha = 0.72f),
                offset = Offset(0f, 2f),
                blurRadius = 8f
            )
        }
    }

    // Pause auto-centering only for a real finger drag, observed in the
    // Initial pointer pass without consuming anything (LazyColumn in
    // this Compose version has no interactionSource parameter, and
    // isScrollInProgress cannot tell a drag from our own centering
    // animation -- that confusion kept pausing auto-scroll ~4s after
    // every line, so the active line sank behind the bottom panel).
    val onLyricsUserDragStart: () -> Unit = {
        lyricsDragGeneration++
        userPausedAutoScroll = true
    }
    val onLyricsUserDragEnd: () -> Unit = {
        val generation = lyricsDragGeneration
        scope.launch {
            delay(3800L)
            if (lyricsDragGeneration == generation) {
                userPausedAutoScroll = false
            }
        }
    }

    val defaultHalfLinePx = remember(density) { with(density) { 26.dp.toPx() }.toInt() }

    // Always center the active (white/highlighted) lyric line vertically in the viewport
    // Key on viewport readiness, not its exact height: a height
    // change mid-animation (status line appearing, panel resize)
    // relaunched the centering scroll and the list bounced.
    val viewportReady = viewportHeightPx > 0
    LaunchedEffect(effectiveCenterIndex, parsedSynced.size, viewportReady, userPausedAutoScroll) {
        if (userPausedAutoScroll || viewportHeightPx <= 0 || effectiveCenterIndex < 0 || effectiveCenterIndex >= parsedSynced.size) {
            return@LaunchedEffect
        }
        val measuredItemHalf = listState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.index == effectiveCenterIndex }
            ?.size
            ?.div(2)
            ?: defaultHalfLinePx
        // Negative offset places the item below the viewport top. Aim
        // at 38% of the lyrics area: active line sits in the middle
        // with the next two lines visible below it.
        val centerOffset = -(((viewportHeightPx * 0.38f).toInt()) - measuredItemHalf)
        try {
            if (!hasInitialCentered) {
                listState.scrollToItem(index = effectiveCenterIndex, scrollOffset = centerOffset)
                hasInitialCentered = true
            } else {
                // LazyListState.animateScrollToItem takes only
                // index + scrollOffset; there is no animationSpec
                // parameter in Compose Foundation, so the built-in
                // scroll animation runs as-is. Do not re-add a spec
                // argument here or at the Sync chip below.
                listState.animateScrollToItem(
                    index = effectiveCenterIndex,
                    scrollOffset = centerOffset
                )
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Layout race during track change; next line change re-centers.
        }
    }

    val hasSynced = parsedSynced.isNotEmpty()
    val plainLines = remember(lyrics?.plainLyrics) {
        lyrics?.plainLyrics.orEmpty()
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
    val hasPlain = plainLines.isNotEmpty()
    val hasContent = hasSynced || hasPlain
    val sourceLabel = lyrics?.source?.takeIf { it.isNotBlank() } ?: "YouLyPlus"

    Column(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { viewportHeightPx = it.height }
        ) {
            when {
                !hasContent && PowerDataSaverConfig.isPowerDataSaverEnabled &&
                    lyricsStatus !is LyricsUiStatus.Loading && !isAutoFetchingLyrics -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Mode Hemat Daya aktif — lirik tidak diambil otomatis. Matikan di Pengaturan untuk menampilkan lirik.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.onSurfaceMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 32.dp)
                        )
                    }
                }

                lyricsStatus is LyricsUiStatus.Loading || (isAutoFetchingLyrics && !hasContent) -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            EnbeesLoadingIndicator(color = palette.accentSoft)
                            Text(
                                text = if (isAutoFetchingLyrics && lyricsStatus !is LyricsUiStatus.Loading) {
                                    strings.autoFetchingLyricsHint
                                } else {
                                    "Mencari lirik online untuk $trackTitle..."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.onSurfaceMuted,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 32.dp)
                            )
                        }
                    }
                }

                hasSynced -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                var downPosition: Offset? = null
                                var dragging = false
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val change = event.changes.firstOrNull()
                                        if (change == null) continue
                                        if (change.pressed) {
                                            val down = downPosition
                                            if (down == null) {
                                                downPosition = change.position
                                            } else if (!dragging &&
                                                (change.position - down).getDistance() >
                                                viewConfiguration.touchSlop
                                            ) {
                                                dragging = true
                                                onLyricsUserDragStart()
                                            }
                                        } else {
                                            if (dragging) onLyricsUserDragEnd()
                                            downPosition = null
                                            dragging = false
                                        }
                                    }
                                }
                            }
                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        colorStops = arrayOf(
                                            0.0f to Color.Transparent,
                                            0.12f to Color.Black,
                                            0.88f to Color.Black,
                                            1.0f to Color.Transparent
                                        )
                                    ),
                                    blendMode = BlendMode.DstIn
                                )
                            },
                        // Small padding only: half-viewport padding here
                        // shifted scrollToItem's centering target by the
                        // same half viewport, pinning the active line to
                        // the bottom edge with next lines hidden.
                        contentPadding = PaddingValues(
                            start = 24.dp,
                            end = 24.dp,
                            top = 24.dp,
                            bottom = 24.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(26.dp)
                    ) {
                        itemsIndexed(parsedSynced, key = { idx, line -> "${line.timeMs}_$idx" }) { idx, line ->
                            val isActive = idx == displayActiveIndex
                            val distance = if (displayActiveIndex >= 0) abs(idx - displayActiveIndex) else idx.coerceAtMost(4)
                            val targetAlpha = when {
                                isActive -> 1.0f
                                distance == 1 -> 0.58f
                                distance == 2 -> 0.38f
                                distance == 3 -> 0.25f
                                else -> 0.16f
                            }
                            val lineAlpha by animateFloatAsState(targetAlpha, tween(240), label = "lyric_alpha_$idx")
                            val lineScale by animateFloatAsState(
                                targetValue = if (isActive) 1.03f else 0.95f,
                                animationSpec = tween(240),
                                label = "lyric_scale_$idx"
                            )

                            val nextStart = parsedSynced.getOrNull(idx + 1)?.timeMs
                            val sweep = if (isActive && !inInstrumentalGap) {
                                LrcParser.computeLineSweepProgress(line, nextStart, positionMs)
                            } else if (displayActiveIndex > idx) {
                                1f
                            } else {
                                0f
                            }
                            val translated = if (showTranslatedLyrics) translatedLines[idx] else null

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer {
                                        scaleX = lineScale
                                        scaleY = lineScale
                                        alpha = when {
                                            isActive && inInstrumentalGap -> 0.58f
                                            isActive -> 1f
                                            else -> lineAlpha
                                        }
                                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                                    }
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        userPausedAutoScroll = false
                                        onSeekTo(line.timeMs)
                                    }
                                    .padding(vertical = 3.dp)
                            ) {
                                // Same size active and inactive: the
                                // old 36 vs 30 sp changed the item
                                // height and wrapping the moment a
                                // line activated, shifting every
                                // line below it while the centering
                                // scroll was still running -- the
                                // list lurched back and forth. The
                                // active line is told apart by
                                // weight, colour, alpha and scale.
                                val textStyle = if (isActive) {
                                    MaterialTheme.typography.headlineMedium.copy(
                                        fontSize = 34.sp,
                                        lineHeight = 41.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                } else {
                                    MaterialTheme.typography.headlineSmall.copy(
                                        fontSize = 34.sp,
                                        lineHeight = 41.sp,
                                        fontWeight = FontWeight.Bold,
                                        shadow = lyricShadow
                                    )
                                }

                                if (isActive) {
                                    KaraokeSweepText(
                                        text = line.text,
                                        sweepProgress = sweep,
                                        style = textStyle,
                                        dimColor = activeDimColor,
                                        activeColor = activeLyricColor,
                                        glowColor = activeGlowColor,
                                        baseShadow = lyricShadow,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    Text(
                                        text = line.text,
                                        style = textStyle,
                                        color = inactiveLyricColor,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                if (!translated.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = translated,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontSize = 15.5.sp,
                                            lineHeight = 19.sp,
                                            shadow = lyricShadow
                                        ),
                                        color = if (isActive) {
                                            activeLyricColor.copy(alpha = 0.88f)
                                        } else {
                                            inactiveLyricColor.copy(alpha = 0.72f)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Snap-back chip when user manually scrolled away from active line
                    androidx.compose.animation.AnimatedVisibility(
                        visible = userPausedAutoScroll && effectiveCenterIndex >= 0,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                    ) {
                        Surface(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(50))
                                .clickable {
                                    userPausedAutoScroll = false
                                    scope.launch {
                                        val measuredHalf = listState.layoutInfo.visibleItemsInfo
                                            .firstOrNull { it.index == effectiveCenterIndex }
                                            ?.size
                                            ?.div(2)
                                            ?: defaultHalfLinePx
                                        // Same centering offset as the
                                        // auto-scroll; the positive half
                                        // alone scrolled the line to
                                        // the wrong place.
                                        val centerOffset = -(((viewportHeightPx * 0.38f).toInt()) - measuredHalf)
                                        runCatching {
                                            listState.animateScrollToItem(
                                                effectiveCenterIndex,
                                                centerOffset
                                            )
                                        }
                                    }
                                },
                            shape = RoundedCornerShape(50),
                            color = palette.controlSurfaceActive,
                            border = BorderStroke(0.75.dp, palette.accentSoft.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = "Sync",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.accentSoft,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
                            )
                        }
                    }
                }

                hasPlain -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp, vertical = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        plainLines.forEachIndexed { idx, line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = 28.sp,
                                    lineHeight = 36.sp,
                                    fontWeight = FontWeight.Bold,
                                    shadow = lyricShadow
                                ),
                                color = inactiveLyricColor
                            )
                            val translated = if (showTranslatedLyrics) translatedLines[idx] else null
                            if (!translated.isNullOrBlank()) {
                                Text(
                                    text = translated,
                                    style = MaterialTheme.typography.bodyMedium.copy(shadow = lyricShadow),
                                    color = activeLyricColor.copy(alpha = 0.78f)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(60.dp))
                    }
                }

                else -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(horizontal = 32.dp)
                        ) {
                            Text(
                                text = strings.lyricsEmptyTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.accentSoft
                            )
                            Text(
                                text = strings.lyricsEmptyDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.onSurfaceMuted,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = onFetchOnline,
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accentSoft),
                                modifier = Modifier.testTag("fetch_online_lyrics_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CloudDownload,
                                    contentDescription = null,
                                    tint = palette.bottomBg
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(strings.fetchOnlineLyrics, color = palette.bottomBg)
                            }
                            OutlinedButton(
                                onClick = onOpenManualEdit,
                                border = BorderStroke(1.dp, palette.accentSoft.copy(alpha = 0.55f))
                            ) {
                                Text(strings.manualLyricsButton, color = palette.onSurface)
                            }
                        }
                    }
                }
            }
        }

        // Source & Translation Bar (matches reference screenshot bottom lyrics chrome)
        if (lyricsStatus is LyricsUiStatus.Message) {
            Text(
                text = lyricsStatus.text,
                style = MaterialTheme.typography.labelSmall,
                color = palette.accentSoft,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 4.dp)
            )
        }

        HorizontalDivider(
            color = palette.onSurface.copy(alpha = 0.08f),
            thickness = 0.75.dp
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left circular Globe button -> opens Lyrics Source / Tools sheet
            IconButton(
                onClick = onOpenLyricsTools,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(48.dp)
                    .testTag("lyrics_tools_globe_button")
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(palette.controlSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = EnbeesIcons.Globe,
                        contentDescription = "Lyrics source & tools",
                        tint = palette.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Center underlined "Lyrics by <Source>" label
            Text(
                text = "Lyrics by $sourceLabel",
                style = MaterialTheme.typography.labelMedium.copy(
                    textDecoration = TextDecoration.Underline
                ),
                color = palette.onSurfaceMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenLyricsTools)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                textAlign = TextAlign.Center
            )

            // Right circular Translate toggle button
            val rawLinesForTranslation = remember(parsedSynced, plainLines) {
                if (parsedSynced.isNotEmpty()) parsedSynced.map { it.text } else plainLines
            }
            IconButton(
                onClick = { onToggleTranslate(rawLinesForTranslation) },
                enabled = rawLinesForTranslation.isNotEmpty(),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(48.dp)
                    .testTag("lyrics_translate_toggle_button")
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            if (showTranslatedLyrics) palette.accentSoft else palette.controlSurface
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (isTranslatingLyrics) {
                        EnbeesLoadingIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = if (showTranslatedLyrics) palette.bottomBg else palette.accentSoft
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Translate,
                            contentDescription = "Translate lyrics",
                            tint = if (showTranslatedLyrics) palette.bottomBg else palette.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}
