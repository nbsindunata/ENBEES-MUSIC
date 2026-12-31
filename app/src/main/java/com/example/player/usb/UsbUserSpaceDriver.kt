package com.example.player.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.util.Log
import com.example.player.AudioEngineBridge

/**
 * Describes a single USB Audio Class (UAC 1.0 / 2.0) streaming alternate setting
 * parsed directly from the DAC's raw USB configuration descriptor.
 */
data class UsbAudioStreamingProfile(
    val interfaceNumber: Int,
    val alternateSetting: Int,
    val channels: Int,
    val subSlotBytes: Int,
    val bitDepth: Int,
    val supportedSampleRates: List<Int>,
    val outEndpointAddress: Int,
    val maxPacketSize: Int,
    val feedbackEndpointAddress: Int = -1,
    val isUac2: Boolean = false,
    // UAC2 clock source entity ID read from the AudioControl descriptors;
    // -1 when the descriptor carries none (never guess a fixed ID).
    val clockSourceId: Int = -1,
    // Isochronous OUT endpoint bInterval from the endpoint descriptor.
    val endpointInterval: Int = 1,
    // Effective wMaxPacketSize including HS additional-transaction bits.
    val endpointTransactions: Int = 1
) {
    /**
     * Packet interval in microseconds. Speed is NOT inferred from the UAC
     * version: a full-speed isoc endpoint always has bInterval 1 (1 ms),
     * so bInterval above 1, extra HS transactions, a packet size above the
     * full-speed limit, or a per-millisecond byte rate that cannot fit in
     * one full-speed packet all prove high-speed (125 us microframes).
     */
    fun packetIntervalUs(sampleRateHz: Int): Int {
        val interval = endpointInterval.coerceIn(1, 16)
        val bytesPerMs = sampleRateHz.toLong() * subSlotBytes * channels / 1000L
        val highSpeed = interval > 1 || endpointTransactions > 1 ||
            maxPacketSize > 1023 || bytesPerMs > maxPacketSize
        val baseUs = if (highSpeed) 125 else 1000
        return baseUs shl (interval - 1)
    }
}

/**
 * Pure Kotlin USB Audio Class descriptor parser (unit-testable without hardware).
 */
object UsbDescriptorParser {
    private const val DESC_INTERFACE = 0x04
    private const val DESC_ENDPOINT = 0x05
    private const val DESC_CS_INTERFACE = 0x24
    private const val CS_AS_FORMAT_TYPE = 0x02
    private const val USB_CLASS_AUDIO = 0x01
    private const val USB_SUBCLASS_AUDIO_STREAMING = 0x02
    private const val USB_PROTOCOL_UAC2 = 0x20
    private const val ENDPOINT_DIR_IN = 0x80
    private const val ENDPOINT_TYPE_MASK = 0x03
    private const val ENDPOINT_XFER_ISOC = 0x01
    private const val ENDPOINT_USAGE_MASK = 0x30
    private const val ENDPOINT_USAGE_FEEDBACK = 0x10
    private const val USB_SUBCLASS_AUDIO_CONTROL = 0x01
    private const val CS_AC_INPUT_TERMINAL = 0x02
    private const val CS_AC_OUTPUT_TERMINAL = 0x03
    private const val CS_AC_CLOCK_SOURCE = 0x0A

    fun parseAudioStreamingProfiles(raw: ByteArray): List<UsbAudioStreamingProfile> {
        if (raw.isEmpty()) return emptyList()
        val results = mutableListOf<UsbAudioStreamingProfile>()

        var offset = 0
        var inAudioStreaming = false
        var currentIfaceNum = -1
        var currentAlt = 0
        var isUac2 = false
        var channels = 0
        var subSlotBytes = 0
        var bitDepth = 0
        var sampleRates = mutableListOf<Int>()
        var outEpAddr = -1
        var outMaxPacketSize = 0
        var feedbackEpAddr = -1
        var outInterval = 1
        var outTransactions = 1
        var terminalLink = -1
        var inAudioControl = false
        // AudioControl entity graph: entity ID to (source ID, clock ID).
        val entitySource = mutableMapOf<Int, Int>()
        val entityClock = mutableMapOf<Int, Int>()
        val clockSourceIds = mutableListOf<Int>()

        fun resolveClockId(): Int {
            var entity = terminalLink
            val seen = mutableSetOf<Int>()
            while (entity > 0 && seen.add(entity)) {
                entityClock[entity]?.let { if (it > 0) return it }
                entity = entitySource[entity] ?: -1
            }
            return if (clockSourceIds.size == 1) clockSourceIds[0] else -1
        }

        fun flushCurrentAlt() {
            if (inAudioStreaming && currentAlt > 0 && outEpAddr >= 0 && outMaxPacketSize > 0 && subSlotBytes > 0) {
                results.add(
                    UsbAudioStreamingProfile(
                        interfaceNumber = currentIfaceNum,
                        alternateSetting = currentAlt,
                        channels = if (channels > 0) channels else 2,
                        subSlotBytes = subSlotBytes,
                        bitDepth = if (bitDepth > 0) bitDepth else subSlotBytes * 8,
                        supportedSampleRates = sampleRates.toList(),
                        outEndpointAddress = outEpAddr,
                        maxPacketSize = outMaxPacketSize,
                        feedbackEndpointAddress = feedbackEpAddr,
                        isUac2 = isUac2,
                        clockSourceId = resolveClockId(),
                        endpointInterval = outInterval,
                        endpointTransactions = outTransactions
                    )
                )
            }
            channels = 0
            subSlotBytes = 0
            bitDepth = 0
            sampleRates = mutableListOf()
            outEpAddr = -1
            outMaxPacketSize = 0
            feedbackEpAddr = -1
            outInterval = 1
            outTransactions = 1
            terminalLink = -1
        }

        while (offset + 2 <= raw.size) {
            val len = raw[offset].toInt() and 0xFF
            if (len < 2 || offset + len > raw.size) break
            val type = raw[offset + 1].toInt() and 0xFF

            when (type) {
                DESC_INTERFACE -> {
                    flushCurrentAlt()
                    if (len >= 9) {
                        val ifaceClass = raw[offset + 5].toInt() and 0xFF
                        val ifaceSubclass = raw[offset + 6].toInt() and 0xFF
                        val ifaceProtocol = raw[offset + 7].toInt() and 0xFF
                        inAudioStreaming = ifaceClass == USB_CLASS_AUDIO &&
                            ifaceSubclass == USB_SUBCLASS_AUDIO_STREAMING
                        inAudioControl = ifaceClass == USB_CLASS_AUDIO &&
                            ifaceSubclass == USB_SUBCLASS_AUDIO_CONTROL
                        currentIfaceNum = raw[offset + 2].toInt() and 0xFF
                        currentAlt = raw[offset + 3].toInt() and 0xFF
                        isUac2 = ifaceProtocol == USB_PROTOCOL_UAC2
                    } else {
                        inAudioStreaming = false
                        inAudioControl = false
                    }
                }
                DESC_CS_INTERFACE -> {
                    if (inAudioControl && len >= 4) {
                        val subtype = raw[offset + 2].toInt() and 0xFF
                        val entityId = raw[offset + 3].toInt() and 0xFF
                        when (subtype) {
                            CS_AC_CLOCK_SOURCE -> if (entityId > 0) clockSourceIds.add(entityId)
                            CS_AC_INPUT_TERMINAL -> if (len >= 8) {
                                entityClock[entityId] = raw[offset + 7].toInt() and 0xFF
                            }
                            CS_AC_OUTPUT_TERMINAL -> if (len >= 9) {
                                entitySource[entityId] = raw[offset + 7].toInt() and 0xFF
                                entityClock[entityId] = raw[offset + 8].toInt() and 0xFF
                            }
                        }
                    }
                    if (inAudioStreaming && len >= 4) {
                        val subtype = raw[offset + 2].toInt() and 0xFF
                        if (subtype == CS_AS_FORMAT_TYPE) {
                            val formatType = raw[offset + 3].toInt() and 0xFF
                            if (formatType == 1) { // FORMAT_TYPE_I (PCM)
                                if (isUac2 && len >= 6) {
                                    subSlotBytes = raw[offset + 4].toInt() and 0xFF
                                    bitDepth = raw[offset + 5].toInt() and 0xFF
                                    if (channels == 0) channels = 2
                                } else if (!isUac2 && len >= 8) {
                                    channels = raw[offset + 4].toInt() and 0xFF
                                    subSlotBytes = raw[offset + 5].toInt() and 0xFF
                                    bitDepth = raw[offset + 6].toInt() and 0xFF
                                    val freqType = raw[offset + 7].toInt() and 0xFF
                                    if (freqType == 0 && len >= 14) {
                                        val minHz = readU24LE(raw, offset + 8)
                                        val maxHz = readU24LE(raw, offset + 11)
                                        listOf(44_100, 48_000, 88_200, 96_000, 176_400, 192_000)
                                            .filter { it in minHz..maxHz }
                                            .forEach { sampleRates.add(it) }
                                    } else if (freqType > 0) {
                                        var rOff = offset + 8
                                        repeat(freqType) {
                                            if (rOff + 3 <= offset + len) {
                                                sampleRates.add(readU24LE(raw, rOff))
                                            }
                                            rOff += 3
                                        }
                                    }
                                }
                            }
                        } else if (isUac2 && subtype == 0x01 && len >= 11) {
                            // UAC2 AS_GENERAL: bTerminalLink index 3, bNrChannels index 10
                            terminalLink = raw[offset + 3].toInt() and 0xFF
                            channels = raw[offset + 10].toInt() and 0xFF
                        }
                    }
                }
                DESC_ENDPOINT -> {
                    if (inAudioStreaming && len >= 7) {
                        val epAddr = raw[offset + 2].toInt() and 0xFF
                        val bmAttr = raw[offset + 3].toInt() and 0xFF
                        val xferType = bmAttr and ENDPOINT_TYPE_MASK
                        val maxPkt = (raw[offset + 4].toInt() and 0xFF) or
                            ((raw[offset + 5].toInt() and 0xFF) shl 8)
                        val isIn = (epAddr and ENDPOINT_DIR_IN) != 0
                        if (xferType == ENDPOINT_XFER_ISOC) {
                            if (!isIn) {
                                outEpAddr = epAddr
                                outTransactions = 1 + ((maxPkt shr 11) and 0x03)
                                outMaxPacketSize = (maxPkt and 0x07FF) * outTransactions
                                outInterval = raw[offset + 6].toInt() and 0xFF
                            } else if ((bmAttr and ENDPOINT_USAGE_MASK) == ENDPOINT_USAGE_FEEDBACK ||
                                feedbackEpAddr < 0
                            ) {
                                feedbackEpAddr = epAddr
                            }
                        }
                    }
                }
            }
            offset += len
        }
        flushCurrentAlt()
        return results
    }

    fun selectBestProfile(
        profiles: List<UsbAudioStreamingProfile>,
        desiredSampleRateHz: Int,
        desiredBitDepth: Int,
        desiredChannels: Int
    ): UsbAudioStreamingProfile? {
        if (profiles.isEmpty()) return null
        val matchingRate = profiles.filter { p ->
            p.supportedSampleRates.isEmpty() || p.supportedSampleRates.contains(desiredSampleRateHz)
        }.ifEmpty { profiles }

        return matchingRate.sortedWith(
            compareByDescending<UsbAudioStreamingProfile> { it.channels == desiredChannels }
                .thenByDescending { it.bitDepth == desiredBitDepth }
                .thenByDescending { if (it.bitDepth >= desiredBitDepth) 1 else 0 }
                .thenBy { kotlin.math.abs(it.bitDepth - desiredBitDepth) }
                .thenByDescending { it.supportedSampleRates.contains(desiredSampleRateHz) }
                .thenByDescending { it.feedbackEndpointAddress >= 0 }
        ).firstOrNull()
    }

    private fun readU24LE(data: ByteArray, index: Int): Int {
        return (data[index].toInt() and 0xFF) or
            ((data[index + 1].toInt() and 0xFF) shl 8) or
            ((data[index + 2].toInt() and 0xFF) shl 16)
    }
}

/**
 * Path 2 — Android 13 and below (or HAL-rejected Android 14+) USB User-Space driver.
 * Claims the USB Audio Streaming interface, sets sample rate via UAC SET_CUR, and feeds
 * raw PCM into the minimal JNI usbdevfs isochronous engine (`libenbees_usb_isoc.so`).
 */
class UsbUserSpaceDriver {
    private var connection: UsbDeviceConnection? = null
    private var claimedInterface: UsbInterface? = null
    private var activeProfile: UsbAudioStreamingProfile? = null
    private var nativeHandle: Long = 0L

    @Volatile
    var activeSampleRateHz: Int = 0
        private set

    @Volatile
    var activeBitDepth: Int = 0
        private set

    @Volatile
    var activeSubSlotBytes: Int = 0
        private set

    @Volatile
    var activeDeviceName: String? = null
        private set

    val isOpen: Boolean
        get() = nativeHandle != 0L && connection != null

    val isNativeLibraryLoaded: Boolean
        get() = nativeLoaded

    fun openAndStart(
        usbManager: UsbManager,
        device: UsbDevice,
        desiredSampleRateHz: Int,
        desiredBitDepth: Int,
        desiredChannels: Int
    ): Boolean {
        close()
        if (!nativeLoaded) {
            Log.i(TAG, "Native libenbees_usb_isoc.so not bundled in this build; cannot start user-space URB path.")
            return false
        }
        if (!usbManager.hasPermission(device)) {
            return false
        }

        val conn = runCatching { usbManager.openDevice(device) }.getOrNull() ?: return false
        val raw = runCatching { conn.rawDescriptors }.getOrNull()
        val profiles = if (raw != null) UsbDescriptorParser.parseAudioStreamingProfiles(raw) else emptyList()
        val chosen = UsbDescriptorParser.selectBestProfile(
            profiles = profiles,
            desiredSampleRateHz = desiredSampleRateHz,
            desiredBitDepth = desiredBitDepth,
            desiredChannels = desiredChannels
        )
        if (chosen == null) {
            Log.w(TAG, "No matching UAC Audio Streaming isochronous alt setting found")
            runCatching { conn.close() }
            return false
        }
        // Exact format only: feeding native PCM into a profile with a
        // different rate, bit depth, or channel count produces silence
        // or a stuck position. Declining lets the sink fall back to a
        // downgraded, supported format instead of stopping the track.
        val rateSupported = chosen.supportedSampleRates.isEmpty() ||
            chosen.supportedSampleRates.contains(desiredSampleRateHz)
        if (!rateSupported || chosen.bitDepth != desiredBitDepth ||
            chosen.channels != desiredChannels
        ) {
            Log.w(
                TAG,
                "No exact UAC profile for " + desiredSampleRateHz + "Hz/" +
                    desiredBitDepth + "bit/" + desiredChannels + "ch; using fallback"
            )
            runCatching { conn.close() }
            return false
        }

        val targetIface = findUsbInterface(device, chosen.interfaceNumber, chosen.alternateSetting)
        if (targetIface == null) {
            runCatching { conn.close() }
            return false
        }

        val claimed = runCatching { conn.claimInterface(targetIface, true) }.getOrDefault(false)
        if (!claimed) {
            Log.w(TAG, "claimInterface failed for iface=${chosen.interfaceNumber}")
            runCatching { conn.close() }
            return false
        }

        val altSelected = runCatching { conn.setInterface(targetIface) }.getOrDefault(false)
        if (!altSelected) {
            Log.w(TAG, "setInterface failed for iface=${chosen.interfaceNumber} alt=${chosen.alternateSetting}")
            runCatching {
                conn.releaseInterface(targetIface)
                conn.close()
            }
            return false
        }

        val sampleRateLocked = sendUacSetCurSampleRate(
            connection = conn,
            endpointAddress = chosen.outEndpointAddress,
            sampleRateHz = desiredSampleRateHz,
            isUac2 = chosen.isUac2,
            clockSourceId = chosen.clockSourceId,
            interfaceNumber = chosen.interfaceNumber
        )
        if (!sampleRateLocked) {
            // Continuing at an unknown DAC rate risks silence or wrong
            // pitch; fail open so the downgraded fallback plays instead.
            Log.w(TAG, "UAC SET_CUR sample rate rejected; using fallback")
            runCatching {
                conn.releaseInterface(targetIface)
                conn.close()
            }
            return false
        }

        val handle = runCatching {
            nativeStart(
                fd = conn.fileDescriptor,
                outEndpoint = chosen.outEndpointAddress,
                feedbackEndpoint = chosen.feedbackEndpointAddress,
                maxPacketSize = chosen.maxPacketSize,
                sampleRateHz = desiredSampleRateHz,
                bytesPerSample = chosen.subSlotBytes.coerceIn(1, 4),
                channels = chosen.channels.coerceIn(1, 2),
                packetIntervalUs = chosen.packetIntervalUs(desiredSampleRateHz)
            )
        }.getOrDefault(0L)

        if (handle == 0L) {
            runCatching {
                conn.releaseInterface(targetIface)
                conn.close()
            }
            return false
        }

        connection = conn
        claimedInterface = targetIface
        activeProfile = chosen
        nativeHandle = handle
        activeSampleRateHz = desiredSampleRateHz
        activeBitDepth = chosen.bitDepth
        activeSubSlotBytes = chosen.subSlotBytes
        activeDeviceName = UsbDacDetector.buildDisplayName(device)
        return true
    }

    fun writePcm(data: ByteArray, offset: Int, length: Int): Int {
        val h = nativeHandle
        if (h == 0L) return -1
        val gain = AudioEngineBridge.exclusiveVolumeGain
        if (gain >= 0.999f) return nativeWrite(h, data, offset, length)
        // Digital attenuation for user volume below max. At gain
        // 1.0 samples pass untouched (bit-perfect); below that,
        // hearing safety wins over purity.
        val slot = activeSubSlotBytes.coerceIn(2, 4)
        val scaled = data.copyOfRange(offset, offset + length)
        val perceptual = gain * gain
        var i = 0
        while (i + slot <= scaled.size) {
            var sample = 0
            for (b in slot - 1 downTo 0) {
                sample = (sample shl 8) or (scaled[i + b].toInt() and 0xFF)
            }
            val shift = 32 - slot * 8
            sample = (sample shl shift) shr shift
            val out = (sample * perceptual).toInt()
            for (b in 0 until slot) {
                scaled[i + b] = ((out shr (b * 8)) and 0xFF).toByte()
            }
            i += slot
        }
        return nativeWrite(h, scaled, 0, scaled.size)
    }

    fun flush() {
        val h = nativeHandle
        if (h != 0L) nativeFlush(h)
    }

    fun setPaused(paused: Boolean) {
        val h = nativeHandle
        if (h != 0L) nativeSetPaused(h, paused)
    }

    fun getFramesSubmitted(): Long {
        val h = nativeHandle
        return if (h != 0L) nativeGetFramesSubmitted(h) else 0L
    }

    fun getBufferedBytes(): Long {
        val h = nativeHandle
        return if (h != 0L) nativeGetBufferedBytes(h) else 0L
    }

    fun close() {
        val h = nativeHandle
        nativeHandle = 0L
        if (h != 0L) {
            runCatching { nativeStop(h) }
        }
        val iface = claimedInterface
        val conn = connection
        claimedInterface = null
        connection = null
        activeProfile = null
        activeSampleRateHz = 0
        activeBitDepth = 0
        activeSubSlotBytes = 0
        activeDeviceName = null

        if (conn != null) {
            if (iface != null) {
                runCatching { conn.releaseInterface(iface) }
            }
            runCatching { conn.close() }
        }
    }

    private fun findUsbInterface(device: UsbDevice, ifaceNum: Int, altSetting: Int): UsbInterface? {
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.id == ifaceNum &&
                iface.alternateSetting == altSetting &&
                iface.interfaceClass == UsbConstants.USB_CLASS_AUDIO
            ) {
                return iface
            }
        }
        return null
    }

    private fun sendUacSetCurSampleRate(
        connection: UsbDeviceConnection,
        endpointAddress: Int,
        sampleRateHz: Int,
        isUac2: Boolean,
        clockSourceId: Int,
        interfaceNumber: Int
    ): Boolean {
        val rate = sampleRateHz.coerceAtLeast(8_000)
        return if (!isUac2) {
            // UAC 1.0 SET_CUR Sampling Frequency Control on ISO OUT endpoint (3-byte LE)
            val payload = byteArrayOf(
                (rate and 0xFF).toByte(),
                ((rate shr 8) and 0xFF).toByte(),
                ((rate shr 16) and 0xFF).toByte()
            )
            val rc = runCatching {
                connection.controlTransfer(
                    0x22, // Host-to-device | Class | Endpoint
                    0x01, // SET_CUR
                    0x0100, // SAMPLING_FREQ_CONTROL
                    endpointAddress,
                    payload,
                    payload.size,
                    500
                )
            }.getOrDefault(-1)
            rc == payload.size
        } else {
            // UAC 2.0 CS_SAM_FREQ_CONTROL CUR (4-byte LE) to clock source entity
            val payload = byteArrayOf(
                (rate and 0xFF).toByte(),
                ((rate shr 8) and 0xFF).toByte(),
                ((rate shr 16) and 0xFF).toByte(),
                ((rate shr 24) and 0xFF).toByte()
            )
            if (clockSourceId <= 0) {
                // No clock entity in the descriptor: guessing an ID makes
                // many UAC2 DACs stall the request. Fail open to fallback.
                Log.w(TAG, "UAC2 clock source ID not found in descriptor")
                return false
            }
            val rc = runCatching {
                connection.controlTransfer(
                    0x21, // Host-to-device | Class | Interface
                    0x01, // CUR
                    0x0100, // CS_SAM_FREQ_CONTROL
                    (clockSourceId shl 8) or (interfaceNumber and 0xFF),
                    payload,
                    payload.size,
                    500
                )
            }.getOrDefault(-1)
            rc == payload.size
        }
    }

    private external fun nativeStart(
        fd: Int,
        outEndpoint: Int,
        feedbackEndpoint: Int,
        maxPacketSize: Int,
        sampleRateHz: Int,
        bytesPerSample: Int,
        channels: Int,
        packetIntervalUs: Int
    ): Long

    private external fun nativeWrite(handle: Long, data: ByteArray, offset: Int, length: Int): Int

    private external fun nativeFlush(handle: Long)

    private external fun nativeSetPaused(handle: Long, paused: Boolean)

    private external fun nativeGetFramesSubmitted(handle: Long): Long

    private external fun nativeGetBufferedBytes(handle: Long): Long

    private external fun nativeStop(handle: Long)

    companion object {
        private const val TAG = "UsbUserSpaceDriver"

        val nativeLoaded: Boolean = runCatching {
            System.loadLibrary("enbees_usb_isoc")
            true
        }.getOrElse {
            Log.i(TAG, "libenbees_usb_isoc not present in APK; Path 2 falls back honestly to AudioFlinger.")
            false
        }
    }
}
