package com.example.ui.screens

import com.example.ui.components.EnbeesLoadingIndicator

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import com.example.ui.components.EnbeesIcons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.LyricsEntity
import com.example.data.local.TrackEntity
import com.example.data.lyrics.LrcLibTrackDto
import com.example.data.lyrics.LrcParser
import com.example.data.lyrics.LocalLyricsCalibration
import com.example.data.lyrics.LocalLyricsSyncEngine
import com.example.player.AudioOutputState
import com.example.ui.components.AlbumArtImage
import com.example.ui.displayArtist
import com.example.ui.displayTitle
import com.example.ui.formatDurationClock
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.CustomWallpaperSlot
import com.example.ui.theme.rememberCustomWallpaperBitmap
import com.example.ui.technicalSummary
import com.example.ui.withActualDecodedFormat
import com.example.viewmodel.EqUiState
import com.example.viewmodel.LyricsUiStatus
import com.example.viewmodel.PlaybackRepeatMode
import com.example.viewmodel.PlaybackShuffleMode
import com.example.viewmodel.PlayerUiState
import kotlinx.coroutines.flow.StateFlow

internal val LocalPlayerQualityBadgeInfo = androidx.compose.runtime.compositionLocalOf<com.example.ui.components.AudioQualityBadgeInfo?> { null }
internal val LocalPlayerBitPerfectActive = androidx.compose.runtime.compositionLocalOf { false }

@Composable
fun PlayerScreen(
    playbackState: PlayerUiState,
    equalizerState: EqUiState,
    lyrics: LyricsEntity?,
    lyricsStatus: LyricsUiStatus,
    isAutoFetchingLyrics: Boolean,
    onClose: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onAddToPlaylist: (TrackEntity) -> Unit,
    onOpenEqualizer: () -> Unit,
    onFetchOnlineLyrics: (TrackEntity) -> Unit,
    onSearchOnlineLyrics: (String) -> Unit,
    onApplyLyricCandidate: (String, LrcLibTrackDto) -> Unit,
    onSaveManualLyrics: (String, String) -> Unit,
    onSaveRevisedLyrics: (String, String) -> Unit = onSaveManualLyrics,
    onImportLrcFile: () -> Unit,
    onDismissLyricsStatus: () -> Unit,
    onSetSleepTimer: (Int?) -> Unit,
    smartShuffleEnabled: Boolean = true,
    onToggleSmartShuffle: () -> Unit = {},
    downloadProgress: Int? = null,
    isDownloaded: Boolean = false,
    onDownloadTrack: ((TrackEntity) -> Unit)? = null,
    localLyricsCalibration: LocalLyricsCalibration? = null,
    onShiftManualLyricsOffset: (Long) -> Unit = {},
    onSuggestLyricsQuery: (TrackEntity) -> String = { it.title },
    onSelectQueueIndex: (Int) -> Unit = {},
    onAcceptSmartRecommendation: (TrackEntity) -> Unit = {},
    onRejectSmartRecommendation: (TrackEntity) -> Unit = {},
    translatedLyricsLines: Map<Int, String> = emptyMap(),
    showTranslatedLyrics: Boolean = false,
    isTranslatingLyrics: Boolean = false,
    onToggleLyricsTranslation: (TrackEntity, List<String>) -> Unit = { _, _ -> },
    audioOutputState: AudioOutputState = AudioOutputState(),
    onStartAudioOutputMonitoring: () -> Unit = {},
    onStopAudioOutputMonitoring: () -> Unit = {},
    onSetMediaVolumeFraction: (Float) -> Unit = {},
    playerLayoutStyle: String = "ENBEES_SIGNATURE",
    // Custom player background photo version (0 = none). Background only:
    // the track artwork in every layout stays the original artwork.
    customPlayerWallpaperVersion: Long = 0L,
    onSelectPlayerLayoutStyle: (String) -> Unit = {},
    audioOutputDriver: String = "AAUDIO",
    outputSampleRateMode: String = "AUTO",
    float32PcmEnabled: Boolean = true,
    onSelectAudioOutputDriver: (String) -> Unit = {},
    onSelectOutputSampleRateMode: (String) -> Unit = {},
    onToggleFloat32Pcm: (Boolean) -> Unit = {},
    activeRadioGenreLabel: String = "",
    radioFillDiagnostic: String = "",
    usbBitPerfectState: com.example.player.usb.UsbBitPerfectState = com.example.player.usb.UsbBitPerfectState(),
    activeTrackAudioFormat: com.example.player.usb.ActiveTrackAudioFormat = com.example.player.usb.ActiveTrackAudioFormat(),
    aodEnabled: Boolean = false,
    // Live position stream. playbackState.positionMs is pinned to 0 by
    // the root-recomposition isolation in MusicViewModel, so the player
    // collects the real position here, inside its own subtree only.
    positionFlow: StateFlow<PlayerUiState>? = null,
    onOpenAod: () -> Unit = {},
    onMarkNotInterested: (TrackEntity) -> Unit = {}
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        keyboardController?.hide()
        focusManager.clearFocus()
    }

    DisposableEffect(Unit) {
        onStartAudioOutputMonitoring()
        onDispose { onStopAudioOutputMonitoring() }
    }

    val track = playbackState.currentTrack ?: return
    // The track entity carries the format predicted at resolve time.
    // That prediction goes stale whenever playback lands on another
    // codec: a backup-stream switch, a cached URL from an earlier
    // resolve, or a fallback source. Seen on device: Physical by
    // Dua Lipa decoded by c2.android.opus.decoder with an OPUS
    // badge, while the spec line and pipeline still said AAC
    // 128 kbps 44.1 kHz from the predicted label. The decoded
    // MIME type is the one truth: when the snapshot belongs to
    // this track, its codec, MIME type, lossless flag, sample
    // rate and bitrate win for every display surface (spec line,
    // badge, all layouts, pipeline sheet); identity fields and
    // the stored track stay untouched.
    val displayTrack = remember(track, activeTrackAudioFormat) {
        track.withActualDecodedFormat(activeTrackAudioFormat)
    }
    val isOnlineTrack = track.isOnlineStream
    val strings = LocalAppStrings.current
    val palette = rememberPlayerAtmospherePalette(track)
    val selectedLayout = remember(playerLayoutStyle) { PlayerLayoutStyle.fromKey(playerLayoutStyle) }
    val qualityBadgeInfo = remember(displayTrack.uriString, displayTrack.formatLabel, displayTrack.bitDepth, displayTrack.sampleRateHz, displayTrack.isLossless, activeTrackAudioFormat) {
        com.example.ui.components.classifyTrackAudioQuality(displayTrack, activeTrackAudioFormat)
    }

    var showLyricsMode by remember { mutableStateOf(false) }
    var showManualLyricsDialog by remember { mutableStateOf(false) }
    var showOnlineSearchDialog by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showLyricsToolsSheet by remember { mutableStateOf(false) }
    var showOutputOptionsSheet by remember { mutableStateOf(false) }
    var showLayoutPickerSheet by remember { mutableStateOf(false) }
    var showAudioPipelineSheet by remember { mutableStateOf(false) }

    BackHandler {
        if (showLyricsMode) showLyricsMode = false else onClose()
    }

    val livePlaybackState = positionFlow?.collectAsStateWithLifecycle()?.value
    val livePositionMs = livePlaybackState?.positionMs ?: playbackState.positionMs
    val duration = playbackState.durationMs.coerceAtLeast(1L)
    var isDraggingSeek by remember { mutableStateOf(false) }
    var dragSeekFraction by remember { mutableFloatStateOf(0f) }

    // Smooth interpolated clock throttled for silky sweeps without 120Hz full-tree recomposition storms.
    // The clock free-runs by real elapsed time between the 500ms
    // position samples, and each sample only nudges it a quarter of
    // the error (max 50ms). The old design interpolated up to 650ms
    // ahead of the last sample and refused every backward correction
    // under 2s, so the clock ratcheted ahead of the vocal and stayed
    // there: lyrics ran early, worst in the fullscreen karaoke sweep.
    // Snapping to every sample instead made lyrics oscillate, because
    // samples are taken earlier and delivered late. A bounded nudge
    // converges on the true position without either failure. Real
    // seeks (>2s either way) and pause still snap immediately.
    var smoothPositionMs by remember(track.uriString) { mutableLongStateOf(livePositionMs) }
    // Rate correction instead of position nudges: the old nudge moved
    // the clock backward up to 50 ms on every late sample, so near a
    // line boundary the active lyric flipped back and forth and the
    // list scrolled up and down (seen on Ghost while screen
    // recording made samples arrive late). The clock now never moves
    // backward while playing; it only runs a little faster or slower
    // until it converges on the sampled position. Real seeks and
    // pause still snap immediately.
    var clockRate by remember(track.uriString) { mutableFloatStateOf(1f) }
    LaunchedEffect(livePositionMs, track.uriString) {
        // No position bias: lyric timing is adjusted only by the
        // local first-vocal lock and the manual offset, never by
        // aiming the clock past the sampled position.
        val errorMs = livePositionMs - smoothPositionMs
        when {
            !playbackState.isPlaying || errorMs > 2_000L || errorMs < -2_000L -> {
                smoothPositionMs = livePositionMs
                clockRate = 1f
            }
            // Far behind (frame loop stalled): jump forward only,
            // landing a little behind the sample so the rate
            // correction below finishes the convergence.
            errorMs > 600L -> {
                smoothPositionMs = livePositionMs - 300L
                clockRate = 1.1f
            }
            // Far ahead: crawl until the sample catches up, never
            // step backward across a line boundary.
            errorMs < -600L -> clockRate = 0.2f
            errorMs > 300L -> clockRate = 1.35f
            errorMs > 120L -> clockRate = 1.18f
            errorMs > 30L -> clockRate = 1.08f
            errorMs < -300L -> clockRate = 0.65f
            errorMs < -120L -> clockRate = 0.82f
            errorMs < -30L -> clockRate = 0.92f
            else -> clockRate = 1f
        }
    }
    val clockIntervalNanos = if (showLyricsMode) 33_000_000L else 50_000_000L
    LaunchedEffect(playbackState.isPlaying, playbackState.isBuffering, track.uriString, clockIntervalNanos) {
        if (!playbackState.isPlaying || playbackState.isBuffering) return@LaunchedEffect
        var lastEmitNanos = withFrameNanos { it }
        while (true) {
            withFrameNanos { nowNanos ->
                if (nowNanos - lastEmitNanos >= clockIntervalNanos) {
                    // Cap one step so a stalled frame loop (buffering,
                    // background) cannot jump the clock ahead on resume.
                    val stepMs = ((nowNanos - lastEmitNanos) / 1_000_000L).coerceIn(0L, 120L)
                    lastEmitNanos = nowNanos
                    val ratedStepMs = (stepMs * clockRate).toLong().coerceAtLeast(0L)
                    smoothPositionMs = (smoothPositionMs + ratedStepMs).coerceAtMost(duration)
                }
            }
        }
    }

    val effectivePositionMs = if (isDraggingSeek) {
        (dragSeekFraction * duration).toLong().coerceIn(0L, duration)
    } else {
        smoothPositionMs
    }
    val seekSliderValue = (effectivePositionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)

    // During a track transition the lyrics flow can still hold the
    // previous track's entity for a beat; never show it against the
    // new song.
    val activeLyrics = lyrics?.takeIf { it.trackUri == track.uriString }
    // Local PCM lyric sync plus the user's manual offset layered on
    // top. The stored LRC is untouched;
    // calibration is only a display transform for this track. It
    // aligns to decoded audio, so it cannot know the extra delay a
    // particular Bluetooth earbud adds after the PCM tap.
    val calibrationForTrack = localLyricsCalibration?.takeIf { it.trackUri == track.uriString }
    val parsedSynced = remember(
        activeLyrics?.syncedLyrics,
        calibrationForTrack?.shiftMs,
        calibrationForTrack?.manualOffsetMs,
        calibrationForTrack?.scale
    ) {
        // Raw LRC timing only: no display-time resync pre-stretches
        // the lines. The local first-vocal lock (plus the manual
        // offset) is the only timing adjustment.
        val baseLines = LrcParser.parseSyncedLrc(activeLyrics?.syncedLyrics.orEmpty())
        LocalLyricsSyncEngine.transformLines(baseLines, calibrationForTrack)
    }
    val audioSpecLine = remember(displayTrack.uriString, displayTrack.formatLabel, displayTrack.sampleRateHz, displayTrack.bitrateKbps, displayTrack.bitDepth, displayTrack.isLossless) {
        "${displayTrack.technicalSummary()} • Stereo"
    }
    val contextSubtitle = remember(track.album, isOnlineTrack) {
        val cleanAlbum = track.album.trim()
        when {
            cleanAlbum.isNotBlank() && !cleanAlbum.equals("Unknown Album", ignoreCase = true) -> "Playing from $cleanAlbum"
            isOnlineTrack -> "Playing from Online Stream"
            else -> "Playing from Enbees Library"
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            // Consume taps on empty player areas. The player overlays the
            // library/home list; without this, a tap on a blank spot fell
            // through to a track row behind it and opened that row's
            // options menu (Koleksi Favorit / Unduh / Tidak Tertarik).
            // Child controls still win their own taps.
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to palette.topBg,
                        0.55f to palette.midBg,
                        1.0f to palette.bottomBg
                    )
                )
            )
            .then(
                if (selectedLayout == PlayerLayoutStyle.FULL_POSTER && !showLyricsMode) {
                    Modifier
                } else {
                    Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                }
            )
    ) {
        // Custom player wallpaper: the user's photo full-bleed behind
        // everything, centre-cropped to the screen, with a palette scrim
        // for readability. It replaces the blurred-artwork backdrop; the
        // artwork shown by the layout itself is untouched.
        val customPlayerBitmap = rememberCustomWallpaperBitmap(
            CustomWallpaperSlot.PLAYER,
            customPlayerWallpaperVersion
        )
        if (customPlayerBitmap != null) {
            Image(
                bitmap = customPlayerBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to palette.topBg.copy(alpha = 0.52f),
                                0.55f to palette.midBg.copy(alpha = 0.66f),
                                1.0f to palette.bottomBg.copy(alpha = 0.86f)
                            )
                        )
                    )
            )
        }
        // Blurred artwork colour spreading to the edges, in every theme
        // and layout (Poster already is the artwork full-bleed). The
        // palette gradient stays underneath; a scrim keeps text readable.
        if (customPlayerBitmap == null &&
            ((selectedLayout != PlayerLayoutStyle.FULL_POSTER &&
                selectedLayout != PlayerLayoutStyle.SPEAKER_CONE) || showLyricsMode)
        ) {
            val darkAtmosphere = palette.bottomBg.luminance() < 0.45f
            AlbumArtImage(
                track = displayTrack,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.35f
                        scaleY = 1.35f
                        alpha = if (darkAtmosphere) 0.46f else 0.34f
                    }
                    .blur(90.dp),
                cornerRadius = 0.dp,
                artSizePx = 240,
                hideUnrevisedArtwork = true
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to palette.topBg.copy(alpha = 0.42f),
                                0.55f to palette.midBg.copy(alpha = 0.58f),
                                1.0f to palette.bottomBg.copy(alpha = 0.86f)
                            )
                        )
                    )
            )
        }
        androidx.compose.runtime.CompositionLocalProvider(
            LocalPlayerQualityBadgeInfo provides qualityBadgeInfo,
            LocalPlayerBitPerfectActive provides usbBitPerfectState.isBitPerfectActive
        ) {
        AnimatedContent(
            targetState = showLyricsMode to selectedLayout,
            transitionSpec = {
                fadeIn(tween(240)) togetherWith fadeOut(tween(200))
            },
            label = "player_mode_transition",
            modifier = Modifier.fillMaxSize()
        ) { (lyricsActive, activeLayout) ->
            if (lyricsActive) {
                LyricsPlayerLayout(
                    track = displayTrack,
                    playbackState = playbackState,
                    lyrics = activeLyrics,
                    parsedSynced = parsedSynced,
                    lyricsStatus = lyricsStatus,
                    isAutoFetchingLyrics = isAutoFetchingLyrics,
                    positionMs = effectivePositionMs,
                    durationMs = duration,
                    seekSliderValue = seekSliderValue,
                    audioSpecLine = audioSpecLine,
                    palette = palette,
                    translatedLyricsLines = translatedLyricsLines,
                    showTranslatedLyrics = showTranslatedLyrics,
                    isTranslatingLyrics = isTranslatingLyrics,
                    audioOutputState = audioOutputState,
                    onClose = onClose,
                    onExitLyrics = { showLyricsMode = false },
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipPrevious = onSkipPrevious,
                    onSkipNext = onSkipNext,
                    onToggleFavorite = { onToggleFavorite(track) },
                    onSeekDrag = { frac ->
                        isDraggingSeek = true
                        dragSeekFraction = frac
                    },
                    onSeekFinish = {
                        val target = (dragSeekFraction * duration).toLong()
                        isDraggingSeek = false
                        onSeekTo(target)
                    },
                    onVolumeChange = onSetMediaVolumeFraction,
                    onFetchOnlineLyrics = { onFetchOnlineLyrics(track) },
                    onOpenManualEdit = { showManualLyricsDialog = true },
                    onOpenLyricsTools = { showLyricsToolsSheet = true },
                    onOpenPipeline = { showAudioPipelineSheet = true },
                    onOpenOutputOptions = { showOutputOptionsSheet = true },
                    onOpenQueue = { showQueueSheet = true },
                    onToggleTranslate = { lines -> onToggleLyricsTranslation(track, lines) },
                    onSeekToLine = onSeekTo
                )
            } else {
                val topAction: () -> Unit = {
                    if (isOnlineTrack) onCycleRepeat() else onToggleShuffle()
                }
                val seekDragHandler: (Float) -> Unit = { frac ->
                    isDraggingSeek = true
                    dragSeekFraction = frac
                }
                val seekFinishHandler: () -> Unit = {
                    val target = (dragSeekFraction * duration).toLong()
                    isDraggingSeek = false
                    onSeekTo(target)
                }
                val openPipelineHandler: () -> Unit = { showAudioPipelineSheet = true }
                when (activeLayout) {
                    PlayerLayoutStyle.ENBEES_SIGNATURE -> EnbeesSignaturePlayerLayout(
                        track = displayTrack,
                        playbackState = playbackState,
                        isOnlineTrack = isOnlineTrack,
                        parsedSynced = parsedSynced,
                        positionMs = effectivePositionMs,
                        durationMs = duration,
                        seekSliderValue = seekSliderValue,
                        contextSubtitle = contextSubtitle,
                        audioSpecLine = audioSpecLine,
                        palette = palette,
                        audioOutputState = audioOutputState,
                        fallbackLyricHint = strings.lyricsEmptyTitle,
                        onClose = onClose,
                        onOpenLyrics = { showLyricsMode = true },
                        onOpenPipeline = openPipelineHandler,
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipPrevious = onSkipPrevious,
                        onSkipNext = onSkipNext,
                        onToggleFavorite = { onToggleFavorite(track) },
                        onTopActionClick = topAction,
                        onCycleRepeat = onCycleRepeat,
                        onSeekDrag = seekDragHandler,
                        onSeekFinish = seekFinishHandler,
                        onVolumeChange = onSetMediaVolumeFraction,
                        onOpenOutputOptions = { showOutputOptionsSheet = true },
                        onOpenQueue = { showQueueSheet = true }
                    )
                    PlayerLayoutStyle.TURNTABLE -> TurntablePlayerLayout(
                        track = displayTrack,
                        playbackState = playbackState,
                        isOnlineTrack = isOnlineTrack,
                        parsedSynced = parsedSynced,
                        positionMs = effectivePositionMs,
                        durationMs = duration,
                        seekSliderValue = seekSliderValue,
                        contextSubtitle = contextSubtitle,
                        audioSpecLine = audioSpecLine,
                        palette = palette,
                        audioOutputState = audioOutputState,
                        fallbackLyricHint = strings.lyricsEmptyTitle,
                        onClose = onClose,
                        onOpenLyrics = { showLyricsMode = true },
                        onOpenPipeline = openPipelineHandler,
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipPrevious = onSkipPrevious,
                        onSkipNext = onSkipNext,
                        onToggleFavorite = { onToggleFavorite(track) },
                        onTopActionClick = topAction,
                        onCycleRepeat = onCycleRepeat,
                        onSeekDrag = seekDragHandler,
                        onSeekFinish = seekFinishHandler,
                        onVolumeChange = onSetMediaVolumeFraction,
                        onOpenOutputOptions = { showOutputOptionsSheet = true },
                        onOpenQueue = { showQueueSheet = true }
                    )
                    PlayerLayoutStyle.CASSETTE -> CassetteTapePlayerLayout(
                        track = displayTrack,
                        playbackState = playbackState,
                        isOnlineTrack = isOnlineTrack,
                        parsedSynced = parsedSynced,
                        positionMs = effectivePositionMs,
                        durationMs = duration,
                        seekSliderValue = seekSliderValue,
                        audioSpecLine = audioSpecLine,
                        palette = palette,
                        audioOutputState = audioOutputState,
                        fallbackLyricHint = strings.lyricsEmptyTitle,
                        onClose = onClose,
                        onOpenLyrics = { showLyricsMode = true },
                        onOpenPipeline = openPipelineHandler,
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipPrevious = onSkipPrevious,
                        onSkipNext = onSkipNext,
                        onToggleFavorite = { onToggleFavorite(track) },
                        onTopActionClick = topAction,
                        onCycleRepeat = onCycleRepeat,
                        onSeekDrag = seekDragHandler,
                        onSeekFinish = seekFinishHandler,
                        onVolumeChange = onSetMediaVolumeFraction,
                        onOpenOutputOptions = { showOutputOptionsSheet = true },
                        onOpenQueue = { showQueueSheet = true }
                    )
                    PlayerLayoutStyle.VINTAGE_RADIO -> VintageRadioPlayerLayout(
                        track = displayTrack,
                        playbackState = playbackState,
                        isOnlineTrack = isOnlineTrack,
                        parsedSynced = parsedSynced,
                        positionMs = effectivePositionMs,
                        durationMs = duration,
                        seekSliderValue = seekSliderValue,
                        audioSpecLine = audioSpecLine,
                        palette = palette,
                        audioOutputState = audioOutputState,
                        fallbackLyricHint = strings.lyricsEmptyTitle,
                        onClose = onClose,
                        onOpenLyrics = { showLyricsMode = true },
                        onOpenPipeline = openPipelineHandler,
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipPrevious = onSkipPrevious,
                        onSkipNext = onSkipNext,
                        onToggleFavorite = { onToggleFavorite(track) },
                        onTopActionClick = topAction,
                        onCycleRepeat = onCycleRepeat,
                        onSeekDrag = seekDragHandler,
                        onSeekFinish = seekFinishHandler,
                        onVolumeChange = onSetMediaVolumeFraction,
                        onOpenOutputOptions = { showOutputOptionsSheet = true },
                        onOpenQueue = { showQueueSheet = true }
                    )
                    PlayerLayoutStyle.MINIDISC -> MiniDiscPlayerLayout(
                        track = displayTrack,
                        playbackState = playbackState,
                        isOnlineTrack = isOnlineTrack,
                        parsedSynced = parsedSynced,
                        positionMs = effectivePositionMs,
                        durationMs = duration,
                        seekSliderValue = seekSliderValue,
                        audioSpecLine = audioSpecLine,
                        palette = palette,
                        audioOutputState = audioOutputState,
                        fallbackLyricHint = strings.lyricsEmptyTitle,
                        onClose = onClose,
                        onOpenLyrics = { showLyricsMode = true },
                        onOpenPipeline = openPipelineHandler,
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipPrevious = onSkipPrevious,
                        onSkipNext = onSkipNext,
                        onToggleFavorite = { onToggleFavorite(track) },
                        onTopActionClick = topAction,
                        onCycleRepeat = onCycleRepeat,
                        onSeekDrag = seekDragHandler,
                        onSeekFinish = seekFinishHandler,
                        onVolumeChange = onSetMediaVolumeFraction,
                        onOpenOutputOptions = { showOutputOptionsSheet = true },
                        onOpenQueue = { showQueueSheet = true }
                    )
                    PlayerLayoutStyle.SPEAKER_CONE -> SpeakerConePlayerLayout(
                        track = displayTrack,
                        playbackState = playbackState,
                        isOnlineTrack = isOnlineTrack,
                        parsedSynced = parsedSynced,
                        positionMs = effectivePositionMs,
                        durationMs = duration,
                        seekSliderValue = seekSliderValue,
                        contextSubtitle = contextSubtitle,
                        audioSpecLine = audioSpecLine,
                        palette = palette,
                        audioOutputState = audioOutputState,
                        fallbackLyricHint = strings.lyricsEmptyTitle,
                        onClose = onClose,
                        onOpenLyrics = { showLyricsMode = true },
                        onOpenPipeline = openPipelineHandler,
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipPrevious = onSkipPrevious,
                        onSkipNext = onSkipNext,
                        onToggleFavorite = { onToggleFavorite(track) },
                        onCycleRepeat = onCycleRepeat,
                        onToggleShuffle = onToggleShuffle,
                        onSeekDrag = seekDragHandler,
                        onSeekFinish = seekFinishHandler,
                        onVolumeChange = onSetMediaVolumeFraction,
                        onOpenOutputOptions = { showOutputOptionsSheet = true },
                        onOpenQueue = { showQueueSheet = true }
                    )
                    PlayerLayoutStyle.REEL_TO_REEL -> ReelToReelPlayerLayout(
                        track = displayTrack,
                        playbackState = playbackState,
                        isOnlineTrack = isOnlineTrack,
                        parsedSynced = parsedSynced,
                        positionMs = effectivePositionMs,
                        durationMs = duration,
                        seekSliderValue = seekSliderValue,
                        audioSpecLine = audioSpecLine,
                        palette = palette,
                        audioOutputState = audioOutputState,
                        fallbackLyricHint = strings.lyricsEmptyTitle,
                        onClose = onClose,
                        onOpenLyrics = { showLyricsMode = true },
                        onOpenPipeline = openPipelineHandler,
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipPrevious = onSkipPrevious,
                        onSkipNext = onSkipNext,
                        onToggleFavorite = { onToggleFavorite(track) },
                        onTopActionClick = topAction,
                        onCycleRepeat = onCycleRepeat,
                        onSeekDrag = seekDragHandler,
                        onSeekFinish = seekFinishHandler,
                        onVolumeChange = onSetMediaVolumeFraction,
                        onOpenOutputOptions = { showOutputOptionsSheet = true },
                        onOpenQueue = { showQueueSheet = true }
                    )
                    PlayerLayoutStyle.GUNUNGAN -> GununganPlayerLayout(
                        track = displayTrack,
                        playbackState = playbackState,
                        isOnlineTrack = isOnlineTrack,
                        parsedSynced = parsedSynced,
                        positionMs = effectivePositionMs,
                        durationMs = duration,
                        seekSliderValue = seekSliderValue,
                        audioSpecLine = audioSpecLine,
                        palette = palette,
                        audioOutputState = audioOutputState,
                        fallbackLyricHint = strings.lyricsEmptyTitle,
                        onClose = onClose,
                        onOpenLyrics = { showLyricsMode = true },
                        onOpenPipeline = openPipelineHandler,
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipPrevious = onSkipPrevious,
                        onSkipNext = onSkipNext,
                        onToggleFavorite = { onToggleFavorite(track) },
                        onTopActionClick = topAction,
                        onCycleRepeat = onCycleRepeat,
                        onSeekDrag = seekDragHandler,
                        onSeekFinish = seekFinishHandler,
                        onVolumeChange = onSetMediaVolumeFraction,
                        onOpenOutputOptions = { showOutputOptionsSheet = true },
                        onOpenQueue = { showQueueSheet = true }
                    )
                    PlayerLayoutStyle.OSCILLOSCOPE -> OscilloscopePlayerLayout(
                        track = displayTrack,
                        playbackState = playbackState,
                        isOnlineTrack = isOnlineTrack,
                        parsedSynced = parsedSynced,
                        positionMs = effectivePositionMs,
                        durationMs = duration,
                        seekSliderValue = seekSliderValue,
                        audioSpecLine = audioSpecLine,
                        palette = palette,
                        audioOutputState = audioOutputState,
                        fallbackLyricHint = strings.lyricsEmptyTitle,
                        onClose = onClose,
                        onOpenLyrics = { showLyricsMode = true },
                        onOpenPipeline = openPipelineHandler,
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipPrevious = onSkipPrevious,
                        onSkipNext = onSkipNext,
                        onToggleFavorite = { onToggleFavorite(track) },
                        onTopActionClick = topAction,
                        onCycleRepeat = onCycleRepeat,
                        onSeekDrag = seekDragHandler,
                        onSeekFinish = seekFinishHandler,
                        onVolumeChange = onSetMediaVolumeFraction,
                        onOpenOutputOptions = { showOutputOptionsSheet = true },
                        onOpenQueue = { showQueueSheet = true }
                    )
                    PlayerLayoutStyle.RODA_KLASIK -> RodaKlasikPlayerLayout(
                        track = displayTrack,
                        playbackState = playbackState,
                        isOnlineTrack = isOnlineTrack,
                        parsedSynced = parsedSynced,
                        positionMs = effectivePositionMs,
                        durationMs = duration,
                        seekSliderValue = seekSliderValue,
                        audioSpecLine = audioSpecLine,
                        palette = palette,
                        audioOutputState = audioOutputState,
                        fallbackLyricHint = strings.lyricsEmptyTitle,
                        onClose = onClose,
                        onOpenLyrics = { showLyricsMode = true },
                        onOpenPipeline = openPipelineHandler,
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipPrevious = onSkipPrevious,
                        onSkipNext = onSkipNext,
                        onToggleFavorite = { onToggleFavorite(track) },
                        onTopActionClick = topAction,
                        onCycleRepeat = onCycleRepeat,
                        onSeekDrag = seekDragHandler,
                        onSeekFinish = seekFinishHandler,
                        onVolumeChange = onSetMediaVolumeFraction,
                        onOpenOutputOptions = { showOutputOptionsSheet = true },
                        onOpenQueue = { showQueueSheet = true },
                        onOpenLayoutPicker = { showLayoutPickerSheet = true },
                        aodEnabled = aodEnabled,
                        onOpenAod = onOpenAod
                    )
                    PlayerLayoutStyle.FULL_POSTER -> FullPosterPlayerLayout(
                        track = displayTrack,
                        playbackState = playbackState,
                        isOnlineTrack = isOnlineTrack,
                        lyrics = activeLyrics,
                        parsedSynced = parsedSynced,
                        translatedLyricsLines = translatedLyricsLines,
                        showTranslatedLyrics = showTranslatedLyrics,
                        positionMs = effectivePositionMs,
                        durationMs = duration,
                        seekSliderValue = seekSliderValue,
                        contextSubtitle = contextSubtitle,
                        audioSpecLine = audioSpecLine,
                        palette = palette,
                        audioOutputState = audioOutputState,
                        fallbackLyricHint = strings.lyricsEmptyTitle,
                        onClose = onClose,
                        onOpenLyrics = { showLyricsMode = true },
                        onOpenPipeline = openPipelineHandler,
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipPrevious = onSkipPrevious,
                        onSkipNext = onSkipNext,
                        onToggleFavorite = { onToggleFavorite(track) },
                        onTopActionClick = topAction,
                        onSeekDrag = seekDragHandler,
                        onSeekFinish = seekFinishHandler,
                        onSeekToMs = onSeekTo,
                        onVolumeChange = onSetMediaVolumeFraction,
                        onOpenOutputOptions = { showOutputOptionsSheet = true },
                        onOpenQueue = { showQueueSheet = true },
                        onOpenLayoutPicker = { showLayoutPickerSheet = true },
                        onCycleRepeat = onCycleRepeat,
                        onSwapLyrics = { onToggleLyricsTranslation(track, parsedSynced.map { it.text }) }
                    )
                }
            }
        }
        }

        // Roda Klasik renders its own AOD button inside the white body;
        // the corner overlay would be clipped by its rounded corner.
        if (aodEnabled && selectedLayout != PlayerLayoutStyle.RODA_KLASIK) {
            IconButton(
                onClick = onOpenAod,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 6.dp, end = 8.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("player_open_aod_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Album,
                    contentDescription = "Always on Display",
                    tint = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }

    if (showLyricsToolsSheet) {
        LyricsToolsBottomSheet(
            track = displayTrack,
            lyrics = activeLyrics,
            hasSyncedLyrics = parsedSynced.isNotEmpty(),
            localLyricsCalibration = calibrationForTrack,
            onShiftManualLyricsOffset = onShiftManualLyricsOffset,
            onSaveRevisedLyrics = onSaveRevisedLyrics,
            onFetchOnline = { onFetchOnlineLyrics(track) },
            onOpenSearchDialog = { showOnlineSearchDialog = true },
            onImportLrc = onImportLrcFile,
            onOpenManualEdit = { showManualLyricsDialog = true },
            onDismiss = { showLyricsToolsSheet = false }
        )
    }

    if (showOutputOptionsSheet) {
        AudioOutputAndOptionsSheet(
            track = displayTrack,
            playbackState = playbackState,
            equalizerState = equalizerState,
            audioOutputState = audioOutputState,
            selectedLayout = selectedLayout,
            downloadProgress = downloadProgress,
            isDownloaded = isDownloaded,
            onOpenLayoutPicker = { showLayoutPickerSheet = true },
            onOpenAudioPipeline = { showAudioPipelineSheet = true },
            onVolumeChange = onSetMediaVolumeFraction,
            onOpenEqualizer = onOpenEqualizer,
            onCycleRepeat = onCycleRepeat,
            onOpenSleepTimer = { showSleepTimerDialog = true },
            onAddToPlaylist = { onAddToPlaylist(track) },
            onDownloadTrack = onDownloadTrack?.let { cb -> { cb(track) } },
            onOpenLyricsTools = { showLyricsToolsSheet = true },
            onDismiss = { showOutputOptionsSheet = false }
        )
    }

    if (showLayoutPickerSheet) {
        PlayerLayoutPickerSheet(
            selectedLayout = selectedLayout,
            onSelectLayout = { style -> onSelectPlayerLayoutStyle(style.key) },
            onDismiss = { showLayoutPickerSheet = false }
        )
    }

    if (showAudioPipelineSheet) {
        AudioPipelineInspectorSheet(
            track = displayTrack,
            equalizerState = equalizerState,
            audioOutputState = audioOutputState,
            selectedDriverKey = audioOutputDriver,
            selectedSampleRateMode = outputSampleRateMode,
            float32PcmEnabled = float32PcmEnabled,
            onSelectDriver = onSelectAudioOutputDriver,
            onSelectSampleRateMode = onSelectOutputSampleRateMode,
            onToggleFloat32Pcm = onToggleFloat32Pcm,
            onDismiss = { showAudioPipelineSheet = false },
            usbBitPerfectState = usbBitPerfectState,
            activeTrackAudioFormat = activeTrackAudioFormat
        )
    }

    if (showQueueSheet) {
        ActiveQueueBottomSheet(
            queue = playbackState.queue,
            currentIndex = playbackState.currentIndex,
            smartRecommendedIds = playbackState.smartRecommendedIds,
            shuffleMode = playbackState.shuffleMode,
            onSelectIndex = { idx ->
                onSelectQueueIndex(idx)
                showQueueSheet = false
            },
            onAcceptRecommendation = onAcceptSmartRecommendation,
            onRejectRecommendation = onRejectSmartRecommendation,
            onMarkNotInterested = onMarkNotInterested,
            activeRadioGenreLabel = activeRadioGenreLabel,
            radioFillDiagnostic = radioFillDiagnostic,
            onDismiss = { showQueueSheet = false }
        )
    }

    if (lyricsStatus is LyricsUiStatus.Candidates) {
        LyricsCandidatesDialog(
            track = displayTrack,
            results = lyricsStatus.results,
            onApply = onApplyLyricCandidate,
            onDismiss = onDismissLyricsStatus
        )
    }

    if (showOnlineSearchDialog) {
        OnlineLyricsSearchDialog(
            track = displayTrack,
            onSuggestQuery = onSuggestLyricsQuery,
            onSearch = onSearchOnlineLyrics,
            onDismiss = { showOnlineSearchDialog = false }
        )
    }

    if (showManualLyricsDialog) {
        ManualLyricsEditDialog(
            trackUri = track.uriString,
            trackTitle = track.title,
            trackArtist = track.artist,
            trackAlbum = track.album,
            trackDurationMs = track.durationMs,
            lyrics = activeLyrics,
            onSave = onSaveManualLyrics,
            onDismiss = { showManualLyricsDialog = false }
        )
    }

    if (showSleepTimerDialog) {
        SleepTimerSelectionDialog(
            onSetSleepTimer = onSetSleepTimer,
            onDismiss = { showSleepTimerDialog = false }
        )
    }
}

@Composable
private fun TurntablePlayerLayout(
    track: TrackEntity,
    playbackState: PlayerUiState,
    isOnlineTrack: Boolean,
    parsedSynced: List<com.example.data.lyrics.LrcLine>,
    positionMs: Long,
    durationMs: Long,
    seekSliderValue: Float,
    contextSubtitle: String,
    audioSpecLine: String,
    palette: PlayerAtmospherePalette,
    audioOutputState: AudioOutputState,
    fallbackLyricHint: String,
    onClose: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenPipeline: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleFavorite: () -> Unit,
    onTopActionClick: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSeekDrag: (Float) -> Unit,
    onSeekFinish: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onOpenOutputOptions: () -> Unit,
    onOpenQueue: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Upper visual stage: Spinning Vinyl + Tonearm + Right Rail + Bottom-Left Track Info
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            TurntableVinylArtwork(
                track = track,
                isPlaying = playbackState.isPlaying,
                isBuffering = playbackState.isBuffering,
                progressFraction = seekSliderValue,
                accentGlow = palette.accentGlow,
                onTogglePlayPause = onTogglePlayPause,
                // Lift the disc so its lower edge clears the title block.
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 30.dp)
            )

            // Centered subtle drag handle pill (swipe down or tap to dismiss)
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        var dragTotal = 0f
                        detectVerticalDragGestures(
                            onDragStart = { dragTotal = 0f },
                            onVerticalDrag = { _, dragAmount ->
                                dragTotal += dragAmount
                                if (dragTotal > 100f) {
                                    dragTotal = 0f
                                    onClose()
                                }
                            }
                        )
                    }
                    .clickable(onClick = onClose)
                    .testTag("now_playing_close")
                    .padding(top = 10.dp, bottom = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(palette.onSurface.copy(alpha = 0.28f))
                )
            }

            // Right-side vertical floating circular control rail
            val topIcon = if (isOnlineTrack) {
                when (playbackState.repeatMode) {
                    PlaybackRepeatMode.ONE -> EnbeesIcons.RepeatOne
                    else -> EnbeesIcons.Repeat
                }
            } else {
                when (playbackState.shuffleMode) {
                    PlaybackShuffleMode.SMART_SHUFFLE -> EnbeesIcons.SmartShuffle
                    else -> EnbeesIcons.Shuffle
                }
            }
            val topActive = if (isOnlineTrack) {
                playbackState.repeatMode != PlaybackRepeatMode.OFF
            } else {
                playbackState.shuffleMode != PlaybackShuffleMode.NORMAL
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                RailCircleButton(
                    icon = topIcon,
                    contentDescription = if (isOnlineTrack) "Repeat mode" else "Shuffle mode",
                    palette = palette,
                    highlighted = topActive,
                    onClick = onTopActionClick
                )
                // Offline the top button is shuffle, so repeat gets its
                // own rail button; online the top button already is repeat.
                if (!isOnlineTrack) {
                    RailCircleButton(
                        icon = if (playbackState.repeatMode == PlaybackRepeatMode.ONE) {
                            EnbeesIcons.RepeatOne
                        } else {
                            EnbeesIcons.Repeat
                        },
                        contentDescription = "Repeat mode",
                        palette = palette,
                        highlighted = playbackState.repeatMode != PlaybackRepeatMode.OFF,
                        onClick = onCycleRepeat,
                        modifier = Modifier.testTag("player_repeat_button")
                    )
                }
                RailCircleButton(
                    icon = EnbeesIcons.MoreDots,
                    contentDescription = "More options",
                    palette = palette,
                    onClick = onOpenOutputOptions
                )
                RailCircleButton(
                    icon = if (track.isFavorite) EnbeesIcons.HeartFilled else EnbeesIcons.HeartOutline,
                    contentDescription = "Favorite",
                    palette = palette,
                    iconTint = if (track.isFavorite) palette.accentSoft else palette.onSurface.copy(alpha = 0.85f),
                    onClick = onToggleFavorite,
                    modifier = Modifier.testTag("now_playing_favorite_button")
                )
                RailCircleButton(
                    icon = EnbeesIcons.SkipPrevious,
                    contentDescription = "Previous track",
                    palette = palette,
                    onClick = onSkipPrevious
                )
                RailPlayPauseButton(
                    isPlaying = playbackState.isPlaying,
                    isBuffering = playbackState.isBuffering,
                    palette = palette,
                    onClick = onTogglePlayPause,
                    modifier = Modifier.testTag("now_playing_play_pause")
                )
                RailCircleButton(
                    icon = EnbeesIcons.SkipNext,
                    contentDescription = "Next track",
                    palette = palette,
                    onClick = onSkipNext
                )
            }

            // Bottom-left track metadata & single-line live karaoke preview.
            // Anchored low (bottom = 4dp) so a two-line title clears the
            // vinyl disc above instead of riding over its lower edge.
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 82.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = track.displayTitle(),
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = palette.accentSoft,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                // Quality badge lives once, in the bottom deck spec row.
                Text(
                    text = track.displayArtist(),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                    color = palette.onSurfaceMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = contextSubtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                    color = palette.onSurfaceMuted.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                SingleLineKaraokePreview(
                    parsedSynced = parsedSynced,
                    positionMs = positionMs,
                    palette = palette,
                    fallbackHint = fallbackLyricHint,
                    onClick = onOpenLyrics
                )
            }
        }

        // Bottom control deck (spec line + seek + volume + 3-icon bar + output label)
        PlayerBottomDeck(
            audioSpecLine = audioSpecLine,
            positionMs = positionMs,
            durationMs = durationMs,
            seekSliderValue = seekSliderValue,
            volumeFraction = audioOutputState.volumeFraction,
            audioOutputState = audioOutputState,
            lyricsActive = false,
            palette = palette,
            onSeekDrag = onSeekDrag,
            onSeekFinish = onSeekFinish,
            onVolumeChange = onVolumeChange,
            onToggleLyrics = onOpenLyrics,
            onOpenPipeline = onOpenPipeline,
            onOpenOutputOptions = onOpenOutputOptions,
            onOpenQueue = onOpenQueue
        )
    }
}

@Composable
private fun LyricsPlayerLayout(
    track: TrackEntity,
    playbackState: PlayerUiState,
    lyrics: LyricsEntity?,
    parsedSynced: List<com.example.data.lyrics.LrcLine>,
    lyricsStatus: LyricsUiStatus,
    isAutoFetchingLyrics: Boolean,
    positionMs: Long,
    durationMs: Long,
    seekSliderValue: Float,
    audioSpecLine: String,
    palette: PlayerAtmospherePalette,
    translatedLyricsLines: Map<Int, String>,
    showTranslatedLyrics: Boolean,
    isTranslatingLyrics: Boolean,
    audioOutputState: AudioOutputState,
    onClose: () -> Unit,
    onExitLyrics: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSeekDrag: (Float) -> Unit,
    onSeekFinish: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onFetchOnlineLyrics: () -> Unit,
    onOpenManualEdit: () -> Unit,
    onOpenLyricsTools: () -> Unit,
    onOpenPipeline: () -> Unit,
    onOpenOutputOptions: () -> Unit,
    onOpenQueue: () -> Unit,
    onToggleTranslate: (List<String>) -> Unit,
    onSeekToLine: (Long) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Black.copy(alpha = 0.72f),
                        0.45f to Color.Black.copy(alpha = 0.62f),
                        1.0f to Color.Black.copy(alpha = 0.78f)
                    )
                )
            )
    ) {
        // Top mini bar: album art thumbnail (return to vinyl) + centered handle pill
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    var dragTotal = 0f
                    detectVerticalDragGestures(
                        onDragStart = { dragTotal = 0f },
                        onVerticalDrag = { _, dragAmount ->
                            dragTotal += dragAmount
                            if (dragTotal > 100f) {
                                dragTotal = 0f
                                onClose()
                            }
                        }
                    )
                }
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            AlbumArtImage(
                track = track,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .minimumInteractiveComponentSize()
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onExitLyrics),
                cornerRadius = 10.dp,
                hideUnrevisedArtwork = true
            )

            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.36f))
                    .clickable(onClick = onClose)
                    .testTag("now_playing_close")
            )
        }

        // Main scrolling blurred word-by-word karaoke lyrics + source/translate bar
        KaraokeLyricsView(
            trackTitle = track.displayTitle(),
            lyrics = lyrics?.takeIf { it.trackUri == track.uriString },
            parsedSynced = parsedSynced,
            lyricsStatus = lyricsStatus,
            isAutoFetchingLyrics = isAutoFetchingLyrics,
            positionMs = positionMs,
            palette = palette,
            translatedLines = translatedLyricsLines,
            showTranslatedLyrics = showTranslatedLyrics,
            isTranslatingLyrics = isTranslatingLyrics,
            onSeekTo = onSeekToLine,
            onFetchOnline = onFetchOnlineLyrics,
            onOpenManualEdit = onOpenManualEdit,
            onOpenLyricsTools = onOpenLyricsTools,
            onToggleTranslate = onToggleTranslate,
            forceDarkBackdrop = true,
            modifier = Modifier.weight(1f)
        )

        // Expanded bottom mini deck matching reference Screenshot 3
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            Text(
                text = track.displayTitle(),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = palette.accentSoft,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.displayArtist(),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.onSurfaceMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = onSkipPrevious,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(EnbeesIcons.SkipPrevious, contentDescription = "Previous track", tint = palette.onSurface)
                    }
                    IconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("now_playing_play_pause")
                    ) {
                        if (playbackState.isBuffering) {
                            EnbeesLoadingIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.2.dp,
                                color = palette.accentSoft
                            )
                        } else {
                            Icon(
                                imageVector = if (playbackState.isPlaying) EnbeesIcons.Pause else EnbeesIcons.Play,
                                contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                                tint = palette.accentSoft,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = onSkipNext,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(EnbeesIcons.SkipNext, contentDescription = "Next track", tint = palette.onSurface)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("now_playing_favorite_button")
                    ) {
                        Icon(
                            imageVector = if (track.isFavorite) EnbeesIcons.HeartFilled else EnbeesIcons.HeartOutline,
                            contentDescription = "Favorite",
                            tint = if (track.isFavorite) palette.accentSoft else palette.onSurfaceMuted
                        )
                    }
                    IconButton(
                        onClick = onOpenOutputOptions,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = EnbeesIcons.MoreDots,
                            contentDescription = "More options",
                            tint = palette.onSurfaceMuted
                        )
                    }
                }
            }
        }

        PlayerBottomDeck(
            audioSpecLine = audioSpecLine,
            positionMs = positionMs,
            durationMs = durationMs,
            seekSliderValue = seekSliderValue,
            volumeFraction = audioOutputState.volumeFraction,
            audioOutputState = audioOutputState,
            lyricsActive = true,
            palette = palette,
            onSeekDrag = onSeekDrag,
            onSeekFinish = onSeekFinish,
            onVolumeChange = onVolumeChange,
            onToggleLyrics = onExitLyrics,
            onOpenPipeline = onOpenPipeline,
            onOpenOutputOptions = onOpenOutputOptions,
            onOpenQueue = onOpenQueue
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerBottomDeck(
    audioSpecLine: String,
    positionMs: Long,
    durationMs: Long,
    seekSliderValue: Float,
    volumeFraction: Float,
    audioOutputState: AudioOutputState,
    lyricsActive: Boolean,
    palette: PlayerAtmospherePalette,
    onSeekDrag: (Float) -> Unit,
    onSeekFinish: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onToggleLyrics: () -> Unit,
    onOpenPipeline: () -> Unit = {},
    onOpenOutputOptions: () -> Unit,
    onOpenQueue: () -> Unit,
    // Roda Klasik already shows spec + seekbar inside its screen box, so
    // its deck hides both rows and keeps volume + action icons only.
    showSpecAndSeek: Boolean = true
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(top = 4.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (showSpecAndSeek) {
        // Centered tappable audio spec line + classic Hi-Res/Lossless/format badge opening Audio Pipeline
        val bottomBadgeInfo = LocalPlayerQualityBadgeInfo.current
        val bottomUsbDirect = LocalPlayerBitPerfectActive.current
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onOpenPipeline)
                    .testTag("audio_pipeline_spec_badge")
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = EnbeesIcons.Pipeline,
                    contentDescription = "Audio Pipeline",
                    tint = palette.accentSoft.copy(alpha = 0.85f),
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = audioSpecLine,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    color = palette.onSurfaceMuted.copy(alpha = 0.84f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
            if (bottomBadgeInfo != null) {
                com.example.ui.components.AudioQualityBadge(
                    tier = bottomBadgeInfo.tier,
                    isBitPerfectActive = bottomUsbDirect,
                    formatLabel = bottomBadgeInfo.formatLabel,
                    onClick = onOpenPipeline
                )
            }
        }

        // Slim pill seekbar with elapsed / total clocks
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = formatDurationClock(positionMs),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = palette.onSurfaceMuted.copy(alpha = 0.75f)
            )
            PillProgressSlider(
                value = seekSliderValue,
                onValueChange = onSeekDrag,
                onValueChangeFinished = onSeekFinish,
                activeColor = palette.accentSoft,
                inactiveColor = palette.onSurface.copy(alpha = 0.16f),
                trackHeight = 4.dp,
                modifier = Modifier
                    .weight(1f)
                    .height(26.dp)
                    .testTag("now_playing_seekbar")
            )
            Text(
                text = formatDurationClock(durationMs),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = palette.onSurfaceMuted.copy(alpha = 0.75f)
            )
        }

        }
        // Sleek Volume slider bar flanked by bespoke speaker icons
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = EnbeesIcons.VolumeLow,
                contentDescription = "Volume down",
                tint = palette.onSurfaceMuted.copy(alpha = 0.72f),
                modifier = Modifier.size(18.dp)
            )
            PillProgressSlider(
                value = volumeFraction,
                onValueChange = onVolumeChange,
                onValueChangeFinished = {},
                activeColor = palette.accentSoft,
                inactiveColor = palette.onSurface.copy(alpha = 0.18f),
                trackHeight = 5.5.dp,
                modifier = Modifier
                    .weight(1f)
                    .height(26.dp)
                    .testTag("now_playing_volume_slider")
            )
            Icon(
                imageVector = EnbeesIcons.VolumeHigh,
                contentDescription = "Volume up",
                tint = palette.onSurfaceMuted.copy(alpha = 0.72f),
                modifier = Modifier.size(18.dp)
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Bottom 3-icon action bar: Lyrics | Dynamic Output Route Icon (Phone/TWS/Headphones/Car/USB DAC/Speaker) | Queue
        val routeIcon = outputCategoryIcon(audioOutputState.category)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(50))
                    .background(if (lyricsActive) palette.controlSurfaceActive else Color.Transparent)
                    .clickable(onClick = onToggleLyrics)
                    .testTag("toggle_lyrics_view_button")
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = EnbeesIcons.Lyrics,
                    contentDescription = "Lyrics",
                    tint = if (lyricsActive) palette.accentSoft else palette.onSurfaceMuted,
                    modifier = Modifier.size(24.dp)
                )
            }

            IconButton(
                onClick = onOpenPipeline,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("now_playing_output_button")
            ) {
                Icon(
                    imageVector = routeIcon,
                    contentDescription = "Audio pipeline",
                    tint = if (audioOutputState.category == com.example.player.AudioOutputCategory.PHONE) {
                        palette.onSurfaceMuted
                    } else {
                        palette.accentSoft
                    },
                    modifier = Modifier.size(24.dp)
                )
            }

            IconButton(
                onClick = onOpenQueue,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("now_playing_queue_button")
            ) {
                Icon(
                    imageVector = EnbeesIcons.Queue,
                    contentDescription = "Queue",
                    tint = palette.onSurfaceMuted,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // Active output device route label with matching minimalist device icon
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onOpenPipeline)
                .padding(horizontal = 10.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = routeIcon,
                contentDescription = null,
                tint = palette.accentSoft.copy(alpha = 0.88f),
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = audioOutputState.deviceLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = palette.accentSoft.copy(alpha = 0.88f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PillProgressSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    activeColor: Color,
    inactiveColor: Color,
    trackHeight: Dp,
    modifier: Modifier = Modifier
) {
    Slider(
        value = value.coerceIn(0f, 1f),
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        colors = SliderDefaults.colors(
            thumbColor = Color.Transparent,
            activeTrackColor = activeColor,
            inactiveTrackColor = inactiveColor
        ),
        thumb = { Box(modifier = Modifier.size(12.dp)) },
        track = { sliderState ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(trackHeight)
                    .clip(CircleShape)
                    .background(inactiveColor),
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(sliderState.value.coerceIn(0f, 1f))
                        .height(trackHeight)
                        .clip(CircleShape)
                        .background(activeColor)
                )
            }
        },
        modifier = modifier
    )
}

@Composable
private fun RailCircleButton(
    icon: ImageVector,
    contentDescription: String,
    palette: PlayerAtmospherePalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    iconTint: Color? = null
) {
    IconButton(
        onClick = onClick,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(48.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(if (highlighted) palette.controlSurfaceActive else palette.controlSurface),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconTint ?: if (highlighted) palette.accentSoft else palette.onSurface.copy(alpha = 0.88f),
                modifier = Modifier.size(21.dp)
            )
        }
    }
}

@Composable
private fun RailPlayPauseButton(
    isPlaying: Boolean,
    isBuffering: Boolean,
    palette: PlayerAtmospherePalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    IconButton(
        onClick = onClick,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(50.dp)
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(palette.controlSurfaceActive),
            contentAlignment = Alignment.Center
        ) {
            if (isBuffering) {
                EnbeesLoadingIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.2.dp,
                    color = palette.accentSoft
                )
            } else {
                Icon(
                    imageVector = if (isPlaying) EnbeesIcons.Pause else EnbeesIcons.Play,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = palette.accentSoft,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}
