package com.example.player

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import com.example.data.local.EqPresetEntity
import com.example.data.local.EqualizerDao
import com.example.data.local.PreferencesRepository
import com.example.data.local.UserAudioPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

data class EqBandUi(
    val index: Int,
    val centerFreqHz: Int,
    val label: String,
    val gainDb: Float
)

data class EqualizerUiState(
    val isEnabled: Boolean = true,
    val bitPerfectMode: Boolean = false,
    val isAttachedToSession: Boolean = false,
    val minDb: Float = -15f,
    val maxDb: Float = 15f,
    val bands: List<EqBandUi> = defaultBands(),
    val bassBoostStrength: Int = 250,
    val virtualizerStrength: Int = 180,
    val preAmpDb: Float = 0f,
    val activePresetName: String = "Warm Walnut",
    val carAudioBoostEnabled: Boolean = false
) {
    companion object {
        fun defaultBands(): List<EqBandUi> = listOf(
            EqBandUi(0, 60, "60 Hz", 1.5f),
            EqBandUi(1, 230, "230 Hz", 0.8f),
            EqBandUi(2, 910, "910 Hz", 0.0f),
            EqBandUi(3, 3600, "3.6 kHz", 1.2f),
            EqBandUi(4, 14000, "14 kHz", 2.0f)
        )
    }
}

class EqualizerManager(
    private val equalizerDao: EqualizerDao,
    private val preferencesRepository: PreferencesRepository,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(EqualizerUiState())
    val state: StateFlow<EqualizerUiState> = _state.asStateFlow()

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    @Volatile
    private var currentSessionId: Int = 0
    private val fxLock = Any()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val audioFxDispatcher = Dispatchers.IO.limitedParallelism(1)

    init {
        scope.launch(Dispatchers.IO) {
            ensureDefaultPresetsPresent()
            val prefs = preferencesRepository.preferencesFlow.first()
            applyPreferencesToState(prefs)
        }
        scope.launch(audioFxDispatcher) {
            AudioEngineBridge.audioSessionId.collect { sessionId ->
                if (sessionId > 0 && sessionId != currentSessionId) {
                    attachToSession(sessionId)
                }
            }
        }
        scope.launch(audioFxDispatcher) {
            AudioEngineBridge.forceBypassDspForUsbExclusive.collect {
                synchronized(fxLock) {
                    applyHardwareEffectsLocked()
                }
            }
        }
    }

    private suspend fun ensureDefaultPresetsPresent() {
        val existingNames = equalizerDao.getAllPresetNames().toSet()
        val defaults = listOf(
            // 2 Dedicated Auto-Saving Custom Slots
            EqPresetEntity(
                name = "Custom 1",
                bandLevelsDbCsv = "0.0,0.0,0.0,0.0,0.0",
                bassBoostStrength = 0,
                virtualizerStrength = 0,
                preAmpDb = 0f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Custom 2",
                bandLevelsDbCsv = "1.5,0.5,0.0,1.0,2.0",
                bassBoostStrength = 150,
                virtualizerStrength = 120,
                preAmpDb = 0.5f,
                isBuiltIn = true
            ),
            // Common Genre Presets
            EqPresetEntity(
                name = "Pop",
                bandLevelsDbCsv = "-1.0,2.0,4.0,2.0,-0.5",
                bassBoostStrength = 160,
                virtualizerStrength = 120,
                preAmpDb = 0.5f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Rock",
                bandLevelsDbCsv = "4.0,2.5,-1.0,2.5,4.0",
                bassBoostStrength = 280,
                virtualizerStrength = 180,
                preAmpDb = 1.0f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Jazz",
                bandLevelsDbCsv = "2.5,1.0,1.5,2.0,3.0",
                bassBoostStrength = 120,
                virtualizerStrength = 240,
                preAmpDb = 0.5f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Klasik",
                bandLevelsDbCsv = "3.0,1.5,-0.5,2.0,3.5",
                bassBoostStrength = 80,
                virtualizerStrength = 280,
                preAmpDb = 0.5f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Akustik",
                bandLevelsDbCsv = "2.5,1.5,2.5,2.0,1.5",
                bassBoostStrength = 100,
                virtualizerStrength = 200,
                preAmpDb = 0.5f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "EDM / Dance",
                bandLevelsDbCsv = "4.5,3.0,0.0,2.0,3.8",
                bassBoostStrength = 480,
                virtualizerStrength = 250,
                preAmpDb = 1.5f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "R&B / Soul",
                bandLevelsDbCsv = "3.5,2.5,1.0,1.5,2.0",
                bassBoostStrength = 320,
                virtualizerStrength = 160,
                preAmpDb = 1.0f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Hip-Hop",
                bandLevelsDbCsv = "5.0,3.5,0.5,1.0,2.5",
                bassBoostStrength = 550,
                virtualizerStrength = 150,
                preAmpDb = 1.5f,
                isBuiltIn = true
            ),
            // Audiophile Presets
            EqPresetEntity(
                name = "Bit-Perfect (Flat)",
                bandLevelsDbCsv = "0.0,0.0,0.0,0.0,0.0",
                bassBoostStrength = 0,
                virtualizerStrength = 0,
                preAmpDb = 0f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Warm Walnut",
                bandLevelsDbCsv = "2.5,1.5,0.5,1.2,2.2",
                bassBoostStrength = 250,
                virtualizerStrength = 180,
                preAmpDb = 1.0f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Hi-Res Studio",
                bandLevelsDbCsv = "1.0,0.0,0.5,2.2,3.4",
                bassBoostStrength = 120,
                virtualizerStrength = 120,
                preAmpDb = 0.5f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Vocal Intimate",
                bandLevelsDbCsv = "-1.5,0.5,3.8,2.6,0.8",
                bassBoostStrength = 80,
                virtualizerStrength = 150,
                preAmpDb = 0.5f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "V-Shape Hi-Fi",
                bandLevelsDbCsv = "4.2,1.0,-1.5,2.2,4.5",
                bassBoostStrength = 380,
                virtualizerStrength = 260,
                preAmpDb = 1.5f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Deep Sub-Bass",
                bandLevelsDbCsv = "5.8,3.5,0.0,0.5,1.5",
                bassBoostStrength = 650,
                virtualizerStrength = 200,
                preAmpDb = 2.0f,
                isBuiltIn = true
            )
        )
        val missing = defaults.filterNot { it.name in existingNames }
        if (missing.isNotEmpty()) {
            equalizerDao.insertPresets(missing)
        }
    }

    private fun applyPreferencesToState(prefs: UserAudioPreferences) {
        val gains = prefs.customBandGainsCsv.split(",")
            .mapNotNull { it.trim().toFloatOrNull() }
        val updatedBands = _state.value.bands.mapIndexed { idx, band ->
            band.copy(gainDb = gains.getOrElse(idx) { band.gainDb })
        }
        _state.value = _state.value.copy(
            isEnabled = prefs.eqEnabled && !prefs.bitPerfectMode,
            bitPerfectMode = prefs.bitPerfectMode,
            bands = updatedBands,
            bassBoostStrength = prefs.bassBoostStrength,
            virtualizerStrength = prefs.virtualizerStrength,
            preAmpDb = prefs.preAmpDb,
            activePresetName = prefs.activePresetName,
            carAudioBoostEnabled = prefs.carAudioBoostEnabled
        )
        applyHardwareEffectsAsync()
    }

    private fun attachToSession(sessionId: Int) {
        synchronized(fxLock) {
            releaseHardwareEffectsLocked()
            currentSessionId = sessionId
            val eq = runCatching { Equalizer(0, sessionId) }.getOrNull()
            equalizer = eq

            var minDb = _state.value.minDb
            var maxDb = _state.value.maxDb
            var hwBands = _state.value.bands

            if (eq != null) {
                runCatching {
                    val range = eq.bandLevelRange
                    minDb = (range[0] / 100f).coerceAtLeast(-15f)
                    maxDb = (range[1] / 100f).coerceAtMost(15f)
                    val numBands = eq.numberOfBands.toInt().coerceAtLeast(1)
                    val currentGains = _state.value.bands.map { it.gainDb }

                    hwBands = (0 until numBands).map { i ->
                        val freqHz = (eq.getCenterFreq(i.toShort()) / 1000).coerceAtLeast(20)
                        val label = if (freqHz >= 1000) {
                            val khz = freqHz / 1000f
                            if (khz % 1f == 0f) "${khz.toInt()} kHz" else String.format(Locale.US, "%.1f kHz", khz)
                        } else {
                            "$freqHz Hz"
                        }
                        val gain = currentGains.getOrElse(i) { 0f }.coerceIn(minDb, maxDb)
                        EqBandUi(
                            index = i,
                            centerFreqHz = freqHz,
                            label = label,
                            gainDb = gain
                        )
                    }
                }
            }

            bassBoost = runCatching { BassBoost(0, sessionId) }.getOrNull()
            virtualizer = runCatching { Virtualizer(0, sessionId) }.getOrNull()
            loudnessEnhancer = runCatching { LoudnessEnhancer(sessionId) }.getOrNull()

            val anyAttached = eq != null || bassBoost != null || virtualizer != null || loudnessEnhancer != null
            _state.value = _state.value.copy(
                isAttachedToSession = anyAttached,
                minDb = minDb,
                maxDb = maxDb,
                bands = hwBands
            )
            if (anyAttached) {
                applyHardwareEffectsLocked()
            }
        }
    }

    private fun applyHardwareEffectsAsync() {
        scope.launch(audioFxDispatcher) {
            synchronized(fxLock) {
                applyHardwareEffectsLocked()
            }
        }
    }

    private fun applyHardwareEffectsLocked() {
        val current = _state.value
        val usbExclusiveBypass = AudioEngineBridge.forceBypassDspForUsbExclusive.value
        val active = current.isEnabled && !current.bitPerfectMode && !usbExclusiveBypass
        var bypassVerified = true

        runCatching {
            equalizer?.let { eq ->
                eq.enabled = active
                if (active) {
                    val range = eq.bandLevelRange
                    current.bands.forEach { band ->
                        if (band.index < eq.numberOfBands) {
                            val milliBels = (band.gainDb * 100f).roundToInt()
                                .coerceIn(range[0].toInt(), range[1].toInt()).toShort()
                            eq.setBandLevel(band.index.toShort(), milliBels)
                        }
                    }
                }
                if (usbExclusiveBypass && eq.enabled) bypassVerified = false
            }
        }

        runCatching {
            bassBoost?.let { bb ->
                bb.enabled = active && current.bassBoostStrength > 0
                if (bb.strengthSupported && active) {
                    bb.setStrength(current.bassBoostStrength.coerceIn(0, 1000).toShort())
                }
                if (usbExclusiveBypass && bb.enabled) bypassVerified = false
            }
        }

        runCatching {
            virtualizer?.let { virt ->
                virt.enabled = active && current.virtualizerStrength > 0
                if (virt.strengthSupported && active) {
                    virt.setStrength(current.virtualizerStrength.coerceIn(0, 1000).toShort())
                }
                if (usbExclusiveBypass && virt.enabled) bypassVerified = false
            }
        }

        runCatching {
            loudnessEnhancer?.let { le ->
                val baseMb = if (active) (current.preAmpDb * 100f).roundToInt().coerceIn(0, 900) else 0
                val carBoostMb = if (!usbExclusiveBypass && current.carAudioBoostEnabled) CAR_AUDIO_BOOST_MB else 0
                val targetMb = (baseMb + carBoostMb).coerceIn(0, 950)
                le.enabled = targetMb > 0
                if (targetMb > 0) {
                    le.setTargetGain(targetMb)
                }
                if (usbExclusiveBypass && le.enabled) bypassVerified = false
            }
        }

        AudioEngineBridge.updateDspBypassVerified(if (usbExclusiveBypass) bypassVerified else true)
    }

    fun setCarAudioBoostEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(carAudioBoostEnabled = enabled)
        applyHardwareEffectsAsync()
        scope.launch(Dispatchers.IO) {
            preferencesRepository.setCarAudioBoostEnabled(enabled)
        }
    }

    fun setEqEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(
            isEnabled = enabled,
            bitPerfectMode = if (enabled) false else _state.value.bitPerfectMode
        )
        applyHardwareEffectsAsync()
        scope.launch(Dispatchers.IO) {
            preferencesRepository.setEqEnabled(enabled)
            if (enabled) preferencesRepository.setBitPerfectMode(false)
        }
    }

    fun setBitPerfectMode(enabled: Boolean) {
        _state.value = _state.value.copy(
            bitPerfectMode = enabled,
            isEnabled = if (enabled) false else true
        )
        applyHardwareEffectsAsync()
        scope.launch(Dispatchers.IO) {
            preferencesRepository.setBitPerfectMode(enabled)
            if (!enabled) preferencesRepository.setEqEnabled(true)
        }
    }

    private fun resolvedEditablePresetName(currentName: String): String {
        return if (currentName == "Custom 1" || currentName == "Custom 2") currentName else "Custom 1"
    }

    private inline fun updateCustomEqParam(transform: (EqualizerUiState) -> EqualizerUiState) {
        val current = _state.value
        _state.value = transform(current).copy(
            activePresetName = resolvedEditablePresetName(current.activePresetName),
            bitPerfectMode = false,
            isEnabled = true
        )
        applyHardwareEffectsAsync()
        persistEqState()
    }

    fun updateBandGain(index: Int, gainDb: Float) {
        updateCustomEqParam { current ->
            val clamped = gainDb.coerceIn(current.minDb, current.maxDb)
            current.copy(
                bands = current.bands.map { if (it.index == index) it.copy(gainDb = clamped) else it }
            )
        }
    }

    fun setBassBoost(strength: Int) {
        updateCustomEqParam { it.copy(bassBoostStrength = strength.coerceIn(0, 1000)) }
    }

    fun setVirtualizer(strength: Int) {
        updateCustomEqParam { it.copy(virtualizerStrength = strength.coerceIn(0, 1000)) }
    }

    fun setPreAmp(db: Float) {
        updateCustomEqParam { it.copy(preAmpDb = db.coerceIn(0f, 12f)) }
    }

    fun applyPreset(preset: EqPresetEntity) {
        val gains = preset.bandLevelsDbCsv.split(",")
            .mapNotNull { it.trim().toFloatOrNull() }
        val current = _state.value
        val updatedBands = current.bands.mapIndexed { idx, band ->
            val g = gains.getOrElse(idx) { 0f }.coerceIn(current.minDb, current.maxDb)
            band.copy(gainDb = g)
        }
        _state.value = current.copy(
            bands = updatedBands,
            bassBoostStrength = preset.bassBoostStrength,
            virtualizerStrength = preset.virtualizerStrength,
            preAmpDb = preset.preAmpDb,
            activePresetName = preset.name,
            bitPerfectMode = false,
            isEnabled = true
        )
        applyHardwareEffectsAsync()
        persistEqState()
    }

    fun saveCurrentAsPreset(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val current = _state.value
        val csv = current.bands.joinToString(",") { String.format(Locale.US, "%.1f", it.gainDb) }
        scope.launch(Dispatchers.IO) {
            equalizerDao.insertPreset(
                EqPresetEntity(
                    name = trimmed,
                    bandLevelsDbCsv = csv,
                    bassBoostStrength = current.bassBoostStrength,
                    virtualizerStrength = current.virtualizerStrength,
                    preAmpDb = current.preAmpDb,
                    isBuiltIn = false
                )
            )
            _state.value = _state.value.copy(activePresetName = trimmed)
            persistEqState()
        }
    }

    fun deleteCustomPreset(id: Long) {
        scope.launch(Dispatchers.IO) {
            equalizerDao.deleteCustomPreset(id)
        }
    }

    private fun persistEqState() {
        val current = _state.value
        val csv = current.bands.joinToString(",") { String.format(Locale.US, "%.1f", it.gainDb) }
        scope.launch(Dispatchers.IO) {
            if (current.activePresetName == "Custom 1" || current.activePresetName == "Custom 2") {
                equalizerDao.updatePresetByName(
                    name = current.activePresetName,
                    csv = csv,
                    bass = current.bassBoostStrength,
                    virt = current.virtualizerStrength,
                    preAmp = current.preAmpDb
                )
            }
            preferencesRepository.saveEqState(
                presetName = current.activePresetName,
                bandGainsCsv = csv,
                bassBoost = current.bassBoostStrength,
                virtualizer = current.virtualizerStrength,
                preAmpDb = current.preAmpDb
            )
        }
    }

    private fun releaseHardwareEffectsLocked() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        runCatching { loudnessEnhancer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
        loudnessEnhancer = null
    }

    fun release() {
        Thread {
            synchronized(fxLock) {
                releaseHardwareEffectsLocked()
            }
        }.start()
    }

    companion object {
        const val CAR_AUDIO_BOOST_MB = 500
    }
}
