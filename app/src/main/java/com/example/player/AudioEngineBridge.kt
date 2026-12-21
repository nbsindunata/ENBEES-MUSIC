package com.example.player

import com.example.player.usb.ActiveTrackAudioFormat
import com.example.player.usb.UsbBitPerfectState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object AudioEngineBridge {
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
}
