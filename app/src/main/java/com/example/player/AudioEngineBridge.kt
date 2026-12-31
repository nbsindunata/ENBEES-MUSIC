package com.example.player

import com.example.data.local.TrackEntity
import com.example.player.usb.ActiveTrackAudioFormat
import com.example.player.usb.UsbBitPerfectState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

object AudioEngineBridge {
    const val EXTRA_OPEN_NOW_PLAYING = "enbees_open_now_playing"
    const val EXTRA_WIDGET_PLAY_STABLE_ID = "enbees_widget_play_stable_id"
    const val HEADSET_AUTO_RESUME_WINDOW_MS = 30_000L
    const val IDLE_EMPTY_GRACE_MS = 30 * 60_000L

    private val _audioSessionId = MutableStateFlow(0)
    val audioSessionId: StateFlow<Int> = _audioSessionId.asStateFlow()

    private val _selectedDriverKey = MutableStateFlow("AAUDIO")
    val selectedDriverKey: StateFlow<String> = _selectedDriverKey.asStateFlow()

    private val _usbBitPerfectState = MutableStateFlow(UsbBitPerfectState())
    val usbBitPerfectState: StateFlow<UsbBitPerfectState> = _usbBitPerfectState.asStateFlow()

    private val _activeTrackAudioFormat = MutableStateFlow(ActiveTrackAudioFormat())
    val activeTrackAudioFormat: StateFlow<ActiveTrackAudioFormat> = _activeTrackAudioFormat.asStateFlow()

    private val _forceBypassDspForUsbExclusive = MutableStateFlow(false)
    val forceBypassDspForUsbExclusive: StateFlow<Boolean> = _forceBypassDspForUsbExclusive.asStateFlow()

    private val _dspBypassVerified = MutableStateFlow(true)
    val dspBypassVerified: StateFlow<Boolean> = _dspBypassVerified.asStateFlow()

    private val _onDriverOrFormatChanged = MutableStateFlow(0L)
    val onDriverOrFormatChanged: StateFlow<Long> = _onDriverOrFormatChanged.asStateFlow()

    private val _cachedLibraryTracks = MutableStateFlow<List<TrackEntity>>(emptyList())
    val cachedLibraryTracks: StateFlow<List<TrackEntity>> = _cachedLibraryTracks.asStateFlow()

    private val _pendingOpenNowPlaying = MutableStateFlow(false)
    val pendingOpenNowPlaying: StateFlow<Boolean> = _pendingOpenNowPlaying.asStateFlow()

    private val _lastWasNowPlayingVisible = MutableStateFlow(false)
    val lastWasNowPlayingVisible: StateFlow<Boolean> = _lastWasNowPlayingVisible.asStateFlow()

    private val _sleepTimerDeadlineMs = MutableStateFlow<Long?>(null)
    val sleepTimerDeadlineMs: StateFlow<Long?> = _sleepTimerDeadlineMs.asStateFlow()

    // User volume for the exclusive USB path, which bypasses the
    // system mixer: without this the DAC plays at full gain and
    // neither the slider nor hardware keys can lower it
    // (ear-hurting report, 2026-12-31). 1.0 = untouched samples.
    @Volatile
    var exclusiveVolumeGain: Float = 1f

    fun setSleepTimerDeadlineMs(deadlineMs: Long?) {
        _sleepTimerDeadlineMs.value = deadlineMs
    }

    private val skipNextCounter = AtomicLong(0L)
    private val _sessionSkipNextRequests = MutableStateFlow(0L)
    val sessionSkipNextRequests: StateFlow<Long> = _sessionSkipNextRequests.asStateFlow()

    fun updateAudioSessionId(sessionId: Int) {
        if (sessionId > 0) {
            _audioSessionId.value = sessionId
        }
    }

    fun updateSelectedDriverKey(driverKey: String) {
        val normalized = driverKey.uppercase()
        if (_selectedDriverKey.value != normalized) {
            _selectedDriverKey.value = normalized
            _onDriverOrFormatChanged.value = System.nanoTime()
        }
    }

    fun notifyUsbDeviceReattached() {
        // DAC unplug/replug left the sample rate unsynced and
        // playback turned chipmunk (2026-12-31). Reuse the
        // driver-change path: renegotiate + restart renderer.
        _onDriverOrFormatChanged.value = System.nanoTime()
    }

    fun updateUsbBitPerfectState(state: UsbBitPerfectState) {
        _usbBitPerfectState.value = state
    }

    fun updateSourceTrackFormat(format: ActiveTrackAudioFormat) {
        _activeTrackAudioFormat.value = format
    }

    fun updateForceBypassDspForUsbExclusive(bypass: Boolean) {
        if (_forceBypassDspForUsbExclusive.value != bypass) {
            _forceBypassDspForUsbExclusive.value = bypass
            _onDriverOrFormatChanged.value = System.nanoTime()
        }
    }

    fun updateDspBypassVerified(verified: Boolean) {
        if (_dspBypassVerified.value != verified) {
            _dspBypassVerified.value = verified
            _onDriverOrFormatChanged.value = System.nanoTime()
        }
    }

    fun updateCachedLibraryTracks(tracks: List<TrackEntity>) {
        _cachedLibraryTracks.value = tracks
    }

    fun requestOpenNowPlaying() {
        _pendingOpenNowPlaying.value = true
    }

    fun consumeOpenNowPlaying() {
        _pendingOpenNowPlaying.value = false
    }

    fun setLastNowPlayingVisible(visible: Boolean) {
        _lastWasNowPlayingVisible.value = visible
    }

    // Home-screen widget asked to play a specific track (queue row or
    // favorite/recent fallback). Counter + stableId so repeat taps on
    // the same song still register as new requests.
    private val widgetPlayCounter = AtomicLong(0L)
    private val _widgetPlayRequests = MutableStateFlow<Pair<Long, String>>(0L to "")
    val widgetPlayRequests: StateFlow<Pair<Long, String>> = _widgetPlayRequests.asStateFlow()

    @Volatile
    var widgetPlayRequestedAtMs: Long = 0L
        private set

    fun requestWidgetPlay(stableId: String) {
        if (stableId.isBlank()) return
        widgetPlayRequestedAtMs = System.currentTimeMillis()
        _widgetPlayRequests.value = widgetPlayCounter.incrementAndGet() to stableId
    }

    fun requestSkipNextFromSession() {
        _sessionSkipNextRequests.value = skipNextCounter.incrementAndGet()
    }

    fun shouldAutoResumeAfterDisconnect(
        pausedByNoisyAtMs: Long,
        nowElapsedMs: Long,
        windowMs: Long = HEADSET_AUTO_RESUME_WINDOW_MS
    ): Boolean {
        if (pausedByNoisyAtMs <= 0L || nowElapsedMs < pausedByNoisyAtMs) return false
        return (nowElapsedMs - pausedByNoisyAtMs) <= windowMs
    }

    fun shouldStopServiceOnTaskRemoved(mediaItemCount: Int): Boolean {
        // Keep the foreground service (and its sleep timer) alive while
        // a queue exists; only stop when there is nothing to play.
        return mediaItemCount <= 0
    }
}
