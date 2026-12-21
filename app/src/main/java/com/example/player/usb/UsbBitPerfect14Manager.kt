package com.example.player.usb

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import java.util.concurrent.Executor

/**
 * Path 1 — Android 14+ (API 34+) Native HAL bit-perfect mixer negotiation.
 * Safely guards all API 34 calls so minSdk 24–33 devices never crash.
 */
class UsbBitPerfect14Manager(
    context: Context,
    private val onStatusVerified: (active: Boolean, sampleRateHz: Int, bitDepth: Int, encodingLabel: String?, deviceName: String?) -> Unit = { _, _, _, _, _ -> }
) {
    private val appContext = context.applicationContext
    private val audioManager: AudioManager? =
        appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val mainExecutor: Executor = Executor { command ->
        command.run()
    }

    @Volatile
    private var lastAppliedAttributes: AudioAttributes? = null

    @Volatile
    private var lastAppliedDevice: AudioDeviceInfo? = null

    private var listenerRegistered = false
    private var mixerListener: Any? = null

    data class NegotiationResult(
        val applied: Boolean,
        val activeDeviceName: String? = null,
        val sampleRateHz: Int = 0,
        val bitDepth: Int = 0,
        val encodingLabel: String? = null,
        val reason: String? = null
    )

    fun isApiSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    fun findActiveUsbAudioDevice(): AudioDeviceInfo? {
        val am = audioManager ?: return null
        return runCatching {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { info ->
                info.isSink && (info.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && info.type == AudioDeviceInfo.TYPE_USB_HEADSET))
            }
        }.getOrNull()
    }

    fun tryEnableBitPerfect(
        trackSampleRateHz: Int,
        trackChannelCount: Int,
        trackPcmEncoding: Int,
        frameworkAudioAttributes: AudioAttributes
    ): NegotiationResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return NegotiationResult(applied = false, reason = "API < 34")
        }
        return tryEnableBitPerfectApi34(
            trackSampleRateHz = trackSampleRateHz,
            trackChannelCount = trackChannelCount,
            trackPcmEncoding = trackPcmEncoding,
            frameworkAudioAttributes = frameworkAudioAttributes
        )
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun tryEnableBitPerfectApi34(
        trackSampleRateHz: Int,
        trackChannelCount: Int,
        trackPcmEncoding: Int,
        frameworkAudioAttributes: AudioAttributes
    ): NegotiationResult {
        val am = audioManager ?: return NegotiationResult(false, reason = "AudioManager unavailable")
        val usbDevice = findActiveUsbAudioDevice()
            ?: return NegotiationResult(false, reason = "No USB AudioDeviceInfo active")
        val devName = usbDevice.productName?.toString()?.takeIf { it.isNotBlank() } ?: "USB Audio DAC"

        ensureListenerRegisteredApi34(am)

        val supported = try {
            am.getSupportedMixerAttributes(usbDevice)
        } catch (se: SecurityException) {
            Log.w(TAG, "getSupportedMixerAttributes SecurityException: ${se.message}")
            return NegotiationResult(false, devName, reason = "SecurityException")
        } catch (iae: IllegalArgumentException) {
            Log.w(TAG, "getSupportedMixerAttributes IllegalArgumentException: ${iae.message}")
            return NegotiationResult(false, devName, reason = "IllegalArgumentException")
        }

        val bitPerfectList = supported.filter {
            it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
        }
        if (bitPerfectList.isEmpty()) {
            return NegotiationResult(false, devName, reason = "HAL exposes no MIXER_BEHAVIOR_BIT_PERFECT")
        }

        val targetRate = if (trackSampleRateHz > 0) trackSampleRateHz else 44_100
        val targetChannelMask = channelCountToMask(trackChannelCount)
        val nativeEncoding = exoEncodingToFrameworkEncoding(trackPcmEncoding)

        val matchingRateAndMask = bitPerfectList.filter { attrs ->
            val fmt = attrs.format
            fmt.sampleRate == targetRate && fmt.channelMask == targetChannelMask
        }
        if (matchingRateAndMask.isEmpty()) {
            return NegotiationResult(
                applied = false,
                activeDeviceName = devName,
                reason = "DAC has no bit-perfect profile for ${targetRate}Hz"
            )
        }

        val chosen = chooseBestEncodingMatch(matchingRateAndMask, nativeEncoding)
            ?: return NegotiationResult(false, devName, reason = "No compatible PCM encoding")

        return try {
            val accepted = am.setPreferredMixerAttributes(frameworkAudioAttributes, usbDevice, chosen)
            if (accepted) {
                lastAppliedAttributes = frameworkAudioAttributes
                lastAppliedDevice = usbDevice
                val chosenFmt = chosen.format
                val verifiedNow = am.getPreferredMixerAttributes(frameworkAudioAttributes, usbDevice)
                val actuallyBitPerfect =
                    verifiedNow?.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
                if (actuallyBitPerfect) {
                    NegotiationResult(
                        applied = true,
                        activeDeviceName = devName,
                        sampleRateHz = chosenFmt.sampleRate,
                        bitDepth = frameworkEncodingToBitDepth(chosenFmt.encoding),
                        encodingLabel = frameworkEncodingToLabel(chosenFmt.encoding)
                    )
                } else {
                    NegotiationResult(
                        applied = false,
                        activeDeviceName = devName,
                        reason = "OS overrode preferred bit-perfect mixer"
                    )
                }
            } else {
                NegotiationResult(false, devName, reason = "setPreferredMixerAttributes returned false")
            }
        } catch (se: SecurityException) {
            Log.w(TAG, "setPreferredMixerAttributes SecurityException: ${se.message}")
            NegotiationResult(false, devName, reason = "SecurityException")
        } catch (iae: IllegalArgumentException) {
            Log.w(TAG, "setPreferredMixerAttributes IllegalArgumentException: ${iae.message}")
            NegotiationResult(false, devName, reason = "IllegalArgumentException")
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun ensureListenerRegisteredApi34(am: AudioManager) {
        if (listenerRegistered) return
        val listener = AudioManager.OnPreferredMixerAttributesChangedListener { _, device, mixerAttrs ->
            val isBp = mixerAttrs?.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
            val fmt = mixerAttrs?.format
            val devName = device.productName?.toString()?.takeIf { it.isNotBlank() } ?: "USB Audio DAC"
            if (isBp && fmt != null) {
                onStatusVerified(
                    true,
                    fmt.sampleRate,
                    frameworkEncodingToBitDepth(fmt.encoding),
                    frameworkEncodingToLabel(fmt.encoding),
                    devName
                )
            } else {
                onStatusVerified(false, 0, 0, null, devName)
            }
        }
        runCatching {
            am.addOnPreferredMixerAttributesChangedListener(mainExecutor, listener)
            mixerListener = listener
            listenerRegistered = true
        }.onFailure { t ->
            Log.w(TAG, "Failed to register mixer attributes listener: ${t.message}")
        }
    }

    fun clear() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        clearApi34()
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun clearApi34() {
        val am = audioManager ?: return
        val attrs = lastAppliedAttributes
        val device = lastAppliedDevice ?: findActiveUsbAudioDevice()
        if (attrs != null && device != null) {
            runCatching { am.clearPreferredMixerAttributes(attrs, device) }
        }
        lastAppliedAttributes = null
        lastAppliedDevice = null
    }

    fun release() {
        clear()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && listenerRegistered) {
            val am = audioManager
            val listener = mixerListener as? AudioManager.OnPreferredMixerAttributesChangedListener
            if (am != null && listener != null) {
                runCatching { am.removeOnPreferredMixerAttributesChangedListener(listener) }
            }
            mixerListener = null
            listenerRegistered = false
        }
    }

    companion object {
        private const val TAG = "UsbBitPerfect14"

        fun createMusicFrameworkAudioAttributes(): AudioAttributes =
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()

        private fun channelCountToMask(channelCount: Int): Int = when (channelCount) {
            1 -> AudioFormat.CHANNEL_OUT_MONO
            4 -> AudioFormat.CHANNEL_OUT_QUAD
            6 -> AudioFormat.CHANNEL_OUT_5POINT1
            8 -> AudioFormat.CHANNEL_OUT_7POINT1_SURROUND
            else -> AudioFormat.CHANNEL_OUT_STEREO
        }

        @OptIn(UnstableApi::class)
        @RequiresApi(Build.VERSION_CODES.S)
        private fun exoEncodingToFrameworkEncoding(encoding: Int): Int = when (encoding) {
            C.ENCODING_PCM_8BIT -> AudioFormat.ENCODING_PCM_8BIT
            C.ENCODING_PCM_16BIT -> AudioFormat.ENCODING_PCM_16BIT
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> AudioFormat.ENCODING_PCM_24BIT_PACKED
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN -> AudioFormat.ENCODING_PCM_32BIT
            C.ENCODING_PCM_FLOAT -> AudioFormat.ENCODING_PCM_FLOAT
            else -> AudioFormat.ENCODING_PCM_16BIT
        }

        @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        private fun chooseBestEncodingMatch(
            candidates: List<AudioMixerAttributes>,
            nativeEncoding: Int
        ): AudioMixerAttributes? {
            // Prioritize exact native format, then 24-bit packed, then Float32, then 32-bit, then any remaining.
            val priority = listOf(
                nativeEncoding,
                AudioFormat.ENCODING_PCM_24BIT_PACKED,
                AudioFormat.ENCODING_PCM_FLOAT,
                AudioFormat.ENCODING_PCM_32BIT,
                AudioFormat.ENCODING_PCM_16BIT
            )
            for (enc in priority) {
                candidates.firstOrNull { it.format.encoding == enc }?.let { return it }
            }
            return candidates.firstOrNull()
        }

        fun frameworkEncodingToBitDepth(encoding: Int): Int = when (encoding) {
            AudioFormat.ENCODING_PCM_8BIT -> 8
            AudioFormat.ENCODING_PCM_16BIT -> 16
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
            AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 32
            else -> 16
        }

        fun frameworkEncodingToLabel(encoding: Int): String = when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> "PCM 16-bit"
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> "PCM 24-bit"
            AudioFormat.ENCODING_PCM_32BIT -> "PCM 32-bit"
            AudioFormat.ENCODING_PCM_FLOAT -> "PCM Float32"
            else -> "PCM"
        }
    }
}
