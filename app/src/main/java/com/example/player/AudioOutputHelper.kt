package com.example.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaCodecList
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

enum class AudioOutputCategory {
    PHONE,
    TWS,
    HEADPHONES,
    CAR,
    USB_DAC,
    SPEAKER
}

data class AudioOutputState(
    val deviceLabel: String = "Perangkat ini",
    val category: AudioOutputCategory = AudioOutputCategory.PHONE,
    val isBluetooth: Boolean = false,
    val isWired: Boolean = false,
    val isUsb: Boolean = false,
    val volumeFraction: Float = 0.7f,
    val currentVolumeStep: Int = 7,
    val maxVolumeStep: Int = 15,
    val supportedSampleRatesHz: List<Int> = emptyList(),
    val supportedEncodings: List<String> = emptyList(),
    val supportedChannels: List<Int> = emptyList()
)

class AudioOutputHelper(private val context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val refreshExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    @Volatile
    private var defaultPhoneLabel: String = "This phone"
    private var monitoring = false

    private val _state = MutableStateFlow(AudioOutputState())
    val state: StateFlow<AudioOutputState> = _state.asStateFlow()

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refresh()
            val usbAdded = addedDevices?.any { device ->
                device.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    device.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    device.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
            } == true
            if (usbAdded) {
                AudioEngineBridge.notifyUsbDeviceReattached()
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refresh()
        }
    }

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == VOLUME_CHANGED_ACTION) {
                val streamType = intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, AudioManager.STREAM_MUSIC)
                if (streamType == AudioManager.STREAM_MUSIC) {
                    refresh()
                }
            }
        }
    }

    fun startMonitoring(phoneFallbackLabel: String = defaultPhoneLabel) {
        defaultPhoneLabel = phoneFallbackLabel.ifBlank { "This phone" }
        refresh()
        if (monitoring) return
        monitoring = true
        runCatching {
            audioManager?.registerAudioDeviceCallback(deviceCallback, mainHandler)
        }
        runCatching {
            val filter = IntentFilter(VOLUME_CHANGED_ACTION)
            ContextCompat.registerReceiver(
                context,
                volumeReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
    }

    fun stopMonitoring() {
        if (!monitoring) return
        monitoring = false
        runCatching {
            audioManager?.unregisterAudioDeviceCallback(deviceCallback)
        }
        runCatching {
            context.unregisterReceiver(volumeReceiver)
        }
    }

    fun refresh(phoneFallbackLabel: String? = null) {
        if (!phoneFallbackLabel.isNullOrBlank()) {
            defaultPhoneLabel = phoneFallbackLabel
        }
        val am = audioManager ?: return
        val fallbackLabel = defaultPhoneLabel
        refreshExecutor.execute {
            runCatching {
                val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVol)
                val frac = (curVol.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f)
                // Hardware keys land here too: keep exclusive gain
                // in sync so they lower the DAC as well.
                AudioEngineBridge.exclusiveVolumeGain = frac

                val outputs = runCatching {
                    am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
                }.getOrDefault(emptyList())

                val usbDevice = outputs.firstOrNull { d ->
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                        (d.type == AudioDeviceInfo.TYPE_USB_HEADSET || d.type == AudioDeviceInfo.TYPE_USB_DEVICE)
                }
                val bluetoothDevice = outputs.firstOrNull { d ->
                    d.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && d.type == AudioDeviceInfo.TYPE_BLE_HEADSET) ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && d.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
                }
                val wiredDevice = outputs.firstOrNull { d ->
                    d.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        d.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        d.type == AudioDeviceInfo.TYPE_LINE_ANALOG
                }
                val internalSpeaker = outputs.firstOrNull { d ->
                    d.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }

                val activeDevice = usbDevice ?: bluetoothDevice ?: wiredDevice ?: internalSpeaker
                val rawName = activeDevice?.productName?.toString()?.trim().orEmpty()

                val route = when {
                    usbDevice != null -> RouteInfo(
                        label = rawName.ifBlank { "USB DAC" },
                        category = AudioOutputCategory.USB_DAC,
                        isBt = false,
                        isWired = false,
                        isUsb = true
                    )
                    bluetoothDevice != null -> {
                        val cat = classifyBluetoothDevice(rawName, bluetoothDevice.type)
                        RouteInfo(
                            label = rawName.ifBlank {
                                when (cat) {
                                    AudioOutputCategory.CAR -> "Car Audio"
                                    AudioOutputCategory.TWS -> "TWS Earbuds"
                                    AudioOutputCategory.SPEAKER -> "Bluetooth Speaker"
                                    AudioOutputCategory.USB_DAC -> "USB DAC"
                                    else -> "Bluetooth Audio"
                                }
                            },
                            category = cat,
                            isBt = true,
                            isWired = false,
                            isUsb = false
                        )
                    }
                    wiredDevice != null -> RouteInfo(
                        label = if (rawName.isNotBlank() && !rawName.equals("headset", ignoreCase = true)) {
                            rawName
                        } else {
                            "Wired Headphones"
                        },
                        category = AudioOutputCategory.HEADPHONES,
                        isBt = false,
                        isWired = true,
                        isUsb = false
                    )
                    else -> RouteInfo(
                        label = fallbackLabel,
                        category = AudioOutputCategory.PHONE,
                        isBt = false,
                        isWired = false,
                        isUsb = false
                    )
                }

                val sampleRates = runCatching { activeDevice?.sampleRates?.toList().orEmpty().sorted() }.getOrDefault(emptyList())
                val encodings = runCatching {
                    activeDevice?.encodings?.toList()?.mapNotNull { enc -> encodingLabel(enc) }?.distinct().orEmpty()
                }.getOrDefault(emptyList())
                val channels = runCatching { activeDevice?.channelCounts?.toList().orEmpty().sorted() }.getOrDefault(emptyList())

                _state.value = AudioOutputState(
                    deviceLabel = route.label,
                    category = route.category,
                    isBluetooth = route.isBt,
                    isWired = route.isWired,
                    isUsb = route.isUsb,
                    volumeFraction = frac,
                    currentVolumeStep = curVol,
                    maxVolumeStep = maxVol,
                    supportedSampleRatesHz = sampleRates,
                    supportedEncodings = encodings,
                    supportedChannels = channels
                )
            }
        }
    }

    fun setMediaVolumeFraction(fraction: Float) {
        val am = audioManager ?: return
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val clamped = fraction.coerceIn(0f, 1f)
        val targetStep = (clamped * maxVol).roundToInt().coerceIn(0, maxVol)
        runCatching {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0)
        }
        AudioEngineBridge.exclusiveVolumeGain =
            (targetStep.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f)
        _state.value = _state.value.copy(
            volumeFraction = (targetStep.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f),
            currentVolumeStep = targetStep,
            maxVolumeStep = maxVol
        )
    }

    private fun encodingLabel(encoding: Int): String? = when (encoding) {
        AudioFormat.ENCODING_PCM_16BIT -> "PCM 16-bit"
        AudioFormat.ENCODING_PCM_FLOAT -> "PCM 32-bit Float"
        AudioFormat.ENCODING_PCM_8BIT -> "PCM 8-bit"
        else -> when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED -> "PCM 24-bit"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && encoding == AudioFormat.ENCODING_PCM_32BIT -> "PCM 32-bit"
            else -> null
        }
    }

    private data class RouteInfo(
        val label: String,
        val category: AudioOutputCategory,
        val isBt: Boolean,
        val isWired: Boolean,
        val isUsb: Boolean
    )

    companion object {
        private const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"
        private const val EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"

        fun classifyBluetoothDevice(productName: String, deviceType: Int = 0): AudioOutputCategory {
            val n = productName.lowercase(Locale.US)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && deviceType == AudioDeviceInfo.TYPE_BLE_SPEAKER) {
                return AudioOutputCategory.SPEAKER
            }
            val carKeywords = listOf(
                "car", "auto", "sync", "carplay", "head unit", "multimedia", "uconnect",
                "toyota", "honda", "suzuki", "mitsubishi", "daihatsu", "hyundai", "kia",
                "mazda", "nissan", "bmw", "benz", "mercedes", "ford", "wuling",
                "avanza", "innova", "xpander", "pajero", "brio", "jazz", "civic", "yaris",
                "myaudio", "bt car", "carkit", "handsfree", "koda", "volkswagen"
            )
            if (carKeywords.any { n.contains(it) }) return AudioOutputCategory.CAR

            val dacKeywords = listOf(
                "dac", "dc04", "fiio", "dongle", "realtek", "ibasso", "shanling",
                "topping", "questyle", "cayin", "hiby", "qudelix", "btr"
            )
            if (dacKeywords.any { n.contains(it) }) return AudioOutputCategory.USB_DAC

            val twsKeywords = listOf(
                "tws", "buds", "airpods", "earbud", "pod", "freebuds", "soundcore",
                "enco", "baseus", "edifier", "qcy", "moondrop", "space travel",
                "earfun", "wf-", "in-ear", "iem", "earpods", "beats fit", "jbl tune",
                "xiaomi", "redmi", "realme", "galaxy buds"
            )
            if (twsKeywords.any { n.contains(it) }) return AudioOutputCategory.TWS

            val speakerKeywords = listOf(
                "speaker", "boom", "soundbar", "jbl go", "jbl clip", "jbl flip",
                "charge", "partybox", "marshall", "srs-", "echo", "nest", "homepod",
                "harman", "polytron", "subwoofer"
            )
            if (speakerKeywords.any { n.contains(it) }) return AudioOutputCategory.SPEAKER

            return AudioOutputCategory.HEADPHONES
        }

        private val decoderNameCache = ConcurrentHashMap<String, String>()

        private fun normalizeToAudioMime(formatOrMime: String): String {
            val trimmed = formatOrMime.trim()
            val lower = trimmed.lowercase(Locale.US)
            if (lower.startsWith("audio/")) {
                return when (lower) {
                    "audio/mp4", "audio/m4a", "audio/aac" -> "audio/mp4a-latm"
                    "audio/x-flac" -> "audio/flac"
                    "audio/x-wav", "audio/wav" -> "audio/raw"
                    "audio/ogg" -> "audio/vorbis"
                    "audio/webm" -> "audio/opus"
                    else -> lower
                }
            }
            return when (trimmed.uppercase(Locale.US)) {
                "FLAC" -> "audio/flac"
                "OPUS" -> "audio/opus"
                "MP3" -> "audio/mpeg"
                "AAC", "M4A", "MP4" -> "audio/mp4a-latm"
                "OGG", "VORBIS" -> "audio/vorbis"
                "WAV", "PCM" -> "audio/raw"
                "ALAC" -> "audio/alac"
                "DSD", "DSF" -> "audio/dsd"
                else -> "audio/mpeg"
            }
        }

        fun peekCachedDecoderName(formatOrMime: String): String? {
            if (formatOrMime.isBlank()) return null
            return decoderNameCache[normalizeToAudioMime(formatOrMime)]
        }

        fun resolveDecoderName(formatLabel: String): String {
            val mime = normalizeToAudioMime(formatLabel)
            decoderNameCache[mime]?.let { return it }
            val fallbackLabel = formatLabel.substringAfterLast('/').lowercase(Locale.US).ifBlank { "audio" }
            val resolved = runCatching {
                val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                val match = codecs.firstOrNull { info ->
                    !info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
                }
                match?.name ?: "c2.android.$fallbackLabel.decoder"
            }.getOrDefault("c2.android.$fallbackLabel.decoder")
            decoderNameCache[mime] = resolved
            return resolved
        }
    }
}
