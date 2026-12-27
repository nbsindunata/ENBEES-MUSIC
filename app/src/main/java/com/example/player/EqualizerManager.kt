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

enum class SurroundMode(val key: String, val label: String) {
    OFF("OFF", "Off"),
    SURROUND_5_1("SURROUND_5_1", "5.1"),
    SURROUND_7_1("SURROUND_7_1", "7.1");

    companion object {
        fun fromKey(key: String?): SurroundMode =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: OFF
    }
}

enum class SpatialAudioMode(val key: String, val label: String) {
    OFF("OFF", "Off"),
    BINAURAL("BINAURAL", "Binaural"),
    DOLBY_ATMOS("DOLBY_ATMOS", "Dolby Atmos"),
    SONY_360_RA("SONY_360_RA", "Sony 360 RA");

    companion object {
        fun fromKey(key: String?): SpatialAudioMode =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: OFF
    }
}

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
    val carAudioBoostEnabled: Boolean = false,
    val surroundMode: SurroundMode = SurroundMode.OFF,
    val spatialAudioMode: SpatialAudioMode = SpatialAudioMode.OFF,
    val crossfeedEnabled: Boolean = true,
    val crossfeedStrength: Float = 0.22f,
    val headphoneModel: String = "",
    val headphoneCorrectionEnabled: Boolean = false,
    val headphoneGainsCsv: String = "",
    val headphoneSourcePath: String = ""
) {
    companion object {
        fun defaultBands(): List<EqBandUi> = listOf(
            EqBandUi(0, 31, "31", 1.5f),
            EqBandUi(1, 62, "62", 1.2f),
            EqBandUi(2, 125, "125", 0.8f),
            EqBandUi(3, 250, "250", 0.4f),
            EqBandUi(4, 500, "500", 0.0f),
            EqBandUi(5, 1000, "1K", 0.0f),
            EqBandUi(6, 2000, "2K", 0.4f),
            EqBandUi(7, 4000, "4K", 0.8f),
            EqBandUi(8, 8000, "8K", 1.4f),
            EqBandUi(9, 16000, "16K", 2.0f)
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
                bandLevelsDbCsv = "0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0",
                bassBoostStrength = 0,
                virtualizerStrength = 0,
                preAmpDb = 0f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Custom 2",
                bandLevelsDbCsv = "1.5,1.1,0.6,0.3,0.1,0.2,0.7,1.1,1.6,2.0",
                bassBoostStrength = 150,
                virtualizerStrength = 120,
                preAmpDb = 0.5f,
                isBuiltIn = true
            ),
            // Common Genre Presets
            EqPresetEntity(
                name = "Pop",
                bandLevelsDbCsv = "-1.0,0.3,1.7,2.7,3.6,3.6,2.7,1.7,0.6,-0.5",
                bassBoostStrength = 160,
                virtualizerStrength = 120,
                preAmpDb = 0.5f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Rock",
                bandLevelsDbCsv = "4.0,3.3,2.7,1.3,-0.2,-0.2,1.3,2.7,3.3,4.0",
                bassBoostStrength = 280,
                virtualizerStrength = 180,
                preAmpDb = 1.0f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Jazz",
                bandLevelsDbCsv = "2.5,1.8,1.2,1.2,1.4,1.6,1.8,2.1,2.6,3.0",
                bassBoostStrength = 120,
                virtualizerStrength = 240,
                preAmpDb = 0.5f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Klasik",
                bandLevelsDbCsv = "3.0,2.3,1.7,0.8,-0.1,0.1,1.2,2.2,2.8,3.5",
                bassBoostStrength = 80,
                virtualizerStrength = 280,
                preAmpDb = 0.5f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Akustik",
                bandLevelsDbCsv = "2.5,2.1,1.6,1.8,2.3,2.4,2.2,1.9,1.7,1.5",
                bassBoostStrength = 100,
                virtualizerStrength = 200,
                preAmpDb = 0.5f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "EDM / Dance",
                bandLevelsDbCsv = "4.5,3.8,3.2,2.0,0.7,0.4,1.3,2.2,3.0,3.8",
                bassBoostStrength = 480,
                virtualizerStrength = 250,
                preAmpDb = 1.5f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "R&B / Soul",
                bandLevelsDbCsv = "3.5,3.1,2.6,2.0,1.3,1.1,1.3,1.6,1.8,2.0",
                bassBoostStrength = 320,
                virtualizerStrength = 160,
                preAmpDb = 1.0f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Hip-Hop",
                bandLevelsDbCsv = "5.0,4.3,3.7,2.5,1.2,0.6,0.8,1.2,1.8,2.5",
                bassBoostStrength = 550,
                virtualizerStrength = 150,
                preAmpDb = 1.5f,
                isBuiltIn = true
            ),
            // Audiophile Presets
            EqPresetEntity(
                name = "Bit-Perfect (Flat)",
                bandLevelsDbCsv = "0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0",
                bassBoostStrength = 0,
                virtualizerStrength = 0,
                preAmpDb = 0f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Warm Walnut",
                bandLevelsDbCsv = "2.5,2.1,1.6,1.2,0.7,0.7,1.0,1.3,1.8,2.2",
                bassBoostStrength = 250,
                virtualizerStrength = 180,
                preAmpDb = 1.0f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Hi-Res Studio",
                bandLevelsDbCsv = "1.0,0.6,0.1,0.2,0.4,0.9,1.6,2.3,2.9,3.4",
                bassBoostStrength = 120,
                virtualizerStrength = 120,
                preAmpDb = 0.5f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Vocal Intimate",
                bandLevelsDbCsv = "-1.5,-0.6,0.3,1.6,3.1,3.5,3.0,2.4,1.6,0.8",
                bassBoostStrength = 80,
                virtualizerStrength = 150,
                preAmpDb = 0.5f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "V-Shape Hi-Fi",
                bandLevelsDbCsv = "4.2,2.8,1.4,0.2,-0.9,-0.7,1.0,2.5,3.5,4.5",
                bassBoostStrength = 380,
                virtualizerStrength = 260,
                preAmpDb = 1.5f,
                isBuiltIn = true
            ),
            EqPresetEntity(
                name = "Deep Sub-Bass",
                bandLevelsDbCsv = "5.8,4.8,3.8,2.3,0.8,0.1,0.3,0.6,1.1,1.5",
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
            carAudioBoostEnabled = prefs.carAudioBoostEnabled,
            surroundMode = SurroundMode.fromKey(prefs.surroundMode),
            spatialAudioMode = SpatialAudioMode.fromKey(prefs.spatialAudioMode),
            crossfeedEnabled = prefs.crossfeedEnabled,
            crossfeedStrength = prefs.crossfeedStrength.coerceIn(0f, 0.6f),
            headphoneModel = prefs.headphoneModel,
            headphoneCorrectionEnabled = prefs.headphoneCorrectionEnabled,
            headphoneGainsCsv = prefs.headphoneGainsCsv,
            headphoneSourcePath = prefs.headphoneSourcePath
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
                    // Enbees own 10-band EQ: hardware band count no longer defines UI bands.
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
        val bypassAll = current.bitPerfectMode || usbExclusiveBypass
        val eqActive = current.isEnabled && !bypassAll
        val spatialActive = !bypassAll &&
            (current.surroundMode != SurroundMode.OFF || current.spatialAudioMode != SpatialAudioMode.OFF)
        var bypassVerified = true

        // Enbees own DSP stage 1: 10-band parametric EQ in PCM path.
        // Headphone correction (AutoEq) stacks on the user bands; both it
        // and crossfeed ride eqActive, so bit-perfect/USB bypass stays total.
        EnbeesDspBus.enabled = eqActive
        EnbeesDspBus.crossfeed =
            if (eqActive && current.crossfeedEnabled) {
                current.crossfeedStrength.coerceIn(0f, 0.6f)
            } else {
                0f
            }
        val correctionGains = if (current.headphoneCorrectionEnabled) {
            current.headphoneGainsCsv.split(",")
                .mapNotNull { it.trim().toFloatOrNull() }
        } else {
            emptyList()
        }
        EnbeesDspBus.gainsDb = FloatArray(10) { band ->
            if (!eqActive) 0f else {
                val src = current.bands
                val userGain = if (src.isEmpty()) 0f else {
                    val pos = band * (src.size - 1) / 9f
                    val lo = pos.toInt().coerceIn(0, src.size - 1)
                    val hi = (lo + 1).coerceAtMost(src.size - 1)
                    val frac = pos - lo
                    src[lo].gainDb * (1f - frac) + src[hi].gainDb * frac
                }
                (userGain + correctionGains.getOrElse(band) { 0f })
                    .coerceIn(-12f, 12f)
            }
        }

        runCatching {
            equalizer?.let { eq ->
                val shouldEnableEq = eqActive || spatialActive
                eq.enabled = shouldEnableEq
                if (shouldEnableEq) {
                    val range = eq.bandLevelRange
                    // Surround/spatial offset is a function of frequency,
                    // so it must be evaluated at each HARDWARE band's own
                    // centre frequency, never mapped by ordinal position
                    // from the 10 UI bands (31 Hz..16 kHz). Hardware EQ
                    // band counts/centres differ per device (commonly
                    // 5 bands near 60/230/910/3600/14000 Hz): index
                    // mapping wrote the 31..500 Hz offsets onto those
                    // bands and never touched hardware bands past the
                    // UI count, leaving stale levels behind. Iterating
                    // every hardware band also zeroes leftovers when
                    // spatial is switched off. User EQ gain stays in the
                    // Enbees PCM DSP, so the hardware base gain is 0.
                    val hardwareBandCount = eq.numberOfBands.toInt()
                    for (hardwareBand in 0 until hardwareBandCount) {
                        // getCenterFreq returns milliHz.
                        val centerFreqHz = (eq.getCenterFreq(hardwareBand.toShort()) / 1000)
                            .coerceAtLeast(1)
                        val spatialOffset = if (spatialActive) {
                            computeSpatialEqOffsetDb(centerFreqHz, current.surroundMode, current.spatialAudioMode)
                        } else {
                            0f
                        }
                        val milliBels = (spatialOffset * 100f).roundToInt()
                            .coerceIn(range[0].toInt(), range[1].toInt()).toShort()
                        eq.setBandLevel(hardwareBand.toShort(), milliBels)
                    }
                }
                if (usbExclusiveBypass && eq.enabled) bypassVerified = false
            }
        }

        runCatching {
            bassBoost?.let { bb ->
                val targetBass = if (eqActive) current.bassBoostStrength else 0
                bb.enabled = !bypassAll && targetBass > 0
                if (bb.strengthSupported && !bypassAll && targetBass > 0) {
                    bb.setStrength(targetBass.coerceIn(0, 1000).toShort())
                }
                if (usbExclusiveBypass && bb.enabled) bypassVerified = false
            }
        }

        runCatching {
            virtualizer?.let { virt ->
                val baseVirt = if (eqActive) current.virtualizerStrength else 0
                val targetVirt = if (bypassAll) 0 else computeEffectiveVirtualizerStrength(
                    baseStrength = baseVirt,
                    surroundMode = current.surroundMode,
                    spatialMode = current.spatialAudioMode
                )
                virt.enabled = !bypassAll && targetVirt > 0
                if (virt.strengthSupported && !bypassAll && targetVirt > 0) {
                    virt.setStrength(targetVirt.coerceIn(0, 1000).toShort())
                }
                if (usbExclusiveBypass && virt.enabled) bypassVerified = false
            }
        }

        runCatching {
            loudnessEnhancer?.let { le ->
                // DSP makeup gain: reviewers report DSP mode quieter than
                // bit-perfect and other apps (80% vs 50% volume). +4 dB
                // loudness compensation while DSP is active, never in
                // bit-perfect/USB exclusive bypass.
                val baseMb = if (eqActive) ((current.preAmpDb + 4f) * 100f).roundToInt().coerceIn(0, 900) else 0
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

    fun setSurroundMode(mode: SurroundMode) {
        _state.value = _state.value.copy(surroundMode = mode)
        applyHardwareEffectsAsync()
        scope.launch(Dispatchers.IO) {
            preferencesRepository.setSurroundMode(mode.key)
        }
    }

    fun setSpatialAudioMode(mode: SpatialAudioMode) {
        _state.value = _state.value.copy(spatialAudioMode = mode)
        applyHardwareEffectsAsync()
        scope.launch(Dispatchers.IO) {
            preferencesRepository.setSpatialAudioMode(mode.key)
        }
    }

    fun setCrossfeedEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(crossfeedEnabled = enabled)
        applyHardwareEffectsAsync()
        persistCrossfeed()
    }

    fun setCrossfeedStrength(strength: Float) {
        _state.value = _state.value.copy(
            crossfeedStrength = strength.coerceIn(0f, 0.6f)
        )
        applyHardwareEffectsAsync()
        persistCrossfeed()
    }

    private fun persistCrossfeed() {
        val current = _state.value
        scope.launch(Dispatchers.IO) {
            preferencesRepository.setCrossfeed(
                current.crossfeedEnabled,
                current.crossfeedStrength
            )
        }
    }

    /** Applies a fetched AutoEq profile and turns correction on. */
    fun applyHeadphoneCorrection(model: String, gainsDb: FloatArray, sourcePath: String) {
        val csv = gainsDb.joinToString(",") { String.format(Locale.US, "%.1f", it) }
        _state.value = _state.value.copy(
            headphoneModel = model,
            headphoneCorrectionEnabled = true,
            headphoneGainsCsv = csv,
            headphoneSourcePath = sourcePath
        )
        applyHardwareEffectsAsync()
        persistHeadphoneCorrection()
    }

    fun setHeadphoneCorrectionEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(headphoneCorrectionEnabled = enabled)
        applyHardwareEffectsAsync()
        persistHeadphoneCorrection()
    }

    private fun persistHeadphoneCorrection() {
        val current = _state.value
        scope.launch(Dispatchers.IO) {
            preferencesRepository.saveHeadphoneCorrection(
                model = current.headphoneModel,
                enabled = current.headphoneCorrectionEnabled,
                gainsCsv = current.headphoneGainsCsv,
                sourcePath = current.headphoneSourcePath
            )
        }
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
        val expanded = if (gains.size in 1..9) (0 until 10).map { i ->
            val pos = i * (gains.size - 1) / 9f
            val lo = pos.toInt(); val hi = minOf(lo + 1, gains.size - 1); val f = pos - lo
            gains[lo] * (1 - f) + gains[hi] * f
        } else gains
        val updatedBands = current.bands.mapIndexed { idx, band ->
            val g = expanded.getOrElse(idx) { 0f }.coerceIn(current.minDb, current.maxDb)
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

        internal fun computeEffectiveVirtualizerStrength(
            baseStrength: Int,
            surroundMode: SurroundMode,
            spatialMode: SpatialAudioMode
        ): Int {
            val surroundFloor = when (surroundMode) {
                SurroundMode.OFF -> 0
                SurroundMode.SURROUND_5_1 -> 650
                SurroundMode.SURROUND_7_1 -> 950
            }
            val spatialFloor = when (spatialMode) {
                SpatialAudioMode.OFF -> 0
                SpatialAudioMode.BINAURAL -> 720
                SpatialAudioMode.DOLBY_ATMOS -> 920
                SpatialAudioMode.SONY_360_RA -> 880
            }
            return maxOf(baseStrength, surroundFloor, spatialFloor).coerceIn(0, 1000)
        }

        internal fun computeSpatialEqOffsetDb(
            centerFreqHz: Int,
            surroundMode: SurroundMode,
            spatialMode: SpatialAudioMode
        ): Float {
            val surroundOffset = when (surroundMode) {
                SurroundMode.OFF -> 0f
                SurroundMode.SURROUND_5_1 -> when {
                    centerFreqHz <= 100 -> 1.2f
                    centerFreqHz in 2500..6000 -> 0.8f
                    centerFreqHz > 6000 -> 1.0f
                    else -> 0f
                }
                SurroundMode.SURROUND_7_1 -> when {
                    centerFreqHz <= 100 -> 1.6f
                    centerFreqHz in 2500..6000 -> 1.1f
                    centerFreqHz > 6000 -> 1.8f
                    else -> 0f
                }
            }
            val spatialOffset = when (spatialMode) {
                SpatialAudioMode.OFF -> 0f
                SpatialAudioMode.BINAURAL -> when {
                    centerFreqHz in 500..2000 -> 0.7f
                    centerFreqHz > 6000 -> 1.0f
                    else -> 0f
                }
                SpatialAudioMode.DOLBY_ATMOS -> when {
                    centerFreqHz <= 100 -> 2.0f
                    centerFreqHz in 2500..6000 -> 1.2f
                    centerFreqHz > 6000 -> 2.2f
                    else -> 0f
                }
                SpatialAudioMode.SONY_360_RA -> when {
                    centerFreqHz in 1000..4000 -> 1.3f
                    centerFreqHz > 6000 -> 2.0f
                    else -> 0f
                }
            }
            return (surroundOffset + spatialOffset).coerceIn(-3f, 4f)
        }
    }
}
