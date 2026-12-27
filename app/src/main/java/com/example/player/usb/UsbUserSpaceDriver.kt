package com.example.player.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.util.Log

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
    val isUac2: Boolean = false
)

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
                        isUac2 = isUac2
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
                        currentIfaceNum = raw[offset + 2].toInt() and 0xFF
                        currentAlt = raw[offset + 3].toInt() and 0xFF
                        isUac2 = ifaceProtocol == USB_PROTOCOL_UAC2
                    } else {
                        inAudioStreaming = false
                    }
                }
                DESC_CS_INTERFACE -> {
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
                            // UAC2 AS_GENERAL: bNrChannels is byte index 10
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
                                outMaxPacketSize = maxPkt and 0x07FF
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
            isUac2 = chosen.isUac2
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
                isHighSpeed = chosen.isUac2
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
        activeDeviceName = UsbDacDetector.buildDisplayName(device)
        return true
    }

    fun writePcm(data: ByteArray, offset: Int, length: Int): Int {
        val h = nativeHandle
        if (h == 0L) return -1
        return nativeWrite(h, data, offset, length)
    }

    fun flush() {
        val h = nativeHandle
        if (h != 0L) nativeFlush(h)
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
        isUac2: Boolean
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
            val rc = runCatching {
                connection.controlTransfer(
                    0x21, // Host-to-device | Class | Interface
                    0x01, // CUR
                    0x0100, // CS_SAM_FREQ_CONTROL
                    0x0100, // Default clock source entity fallback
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
        isHighSpeed: Boolean
    ): Long

    private external fun nativeWrite(handle: Long, data: ByteArray, offset: Int, length: Int): Int

    private external fun nativeFlush(handle: Long)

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
