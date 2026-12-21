package com.example.player.usb

enum class UsbBitPerfectStatus {
    ACTIVE_ANDROID_14_HAL,
    ACTIVE_USB_USERSPACE,
    WAITING_USB_PERMISSION,
    BLOCKED_BY_DSP,
    FALLBACK_AUDIOFLINGER,
    INACTIVE
}

data class ActiveTrackAudioFormat(
    val sampleMimeType: String? = null,
    val sampleRateHz: Int = -1,
    val channelCount: Int = -1,
    val pcmEncoding: Int = -1,
    val bitrateBps: Int = -1,
    val containerExtension: String? = null,
    val decoderName: String? = null
)

data class UsbDacInfo(
    val deviceId: Int,
    val deviceName: String,
    val displayName: String,
    val manufacturerName: String?,
    val productName: String?,
    val vendorId: Int,
    val productId: Int,
    val hasPermission: Boolean,
    val isUac2Likely: Boolean = false
)

data class UsbBitPerfectState(
    val status: UsbBitPerfectStatus = UsbBitPerfectStatus.INACTIVE,
    val dacName: String? = null,
    val lockedSampleRateHz: Int = 0,
    val lockedBitDepth: Int = 0,
    val lockedEncodingLabel: String? = null,
    val reasonDetail: String? = null,
    val nativeUserSpaceAvailable: Boolean = false
) {
    val isBitPerfectActive: Boolean
        get() = status == UsbBitPerfectStatus.ACTIVE_ANDROID_14_HAL ||
            status == UsbBitPerfectStatus.ACTIVE_USB_USERSPACE
}

fun formatUsbBitPerfectStatusLabel(
    status: UsbBitPerfectStatus,
    activeDriverLabel: String,
    isIndonesian: Boolean = true
): String = when (status) {
    UsbBitPerfectStatus.ACTIVE_ANDROID_14_HAL ->
        "Bit-Perfect Aktif (Android 14+ Native HAL)"
    UsbBitPerfectStatus.ACTIVE_USB_USERSPACE ->
        "Bit-Perfect Aktif (Driver Eksklusif USB User-Space)"
    UsbBitPerfectStatus.WAITING_USB_PERMISSION ->
        if (isIndonesian) "Menunggu Izin Perangkat USB..." else "Waiting for USB Device Permission..."
    UsbBitPerfectStatus.BLOCKED_BY_DSP ->
        if (isIndonesian) {
            "Diproses DSP (matikan Car Audio Boost / normalisasi)"
        } else {
            "Processed by DSP (disable Car Audio Boost / normalization)"
        }
    UsbBitPerfectStatus.FALLBACK_AUDIOFLINGER ->
        if (isIndonesian) {
            "AudioFlinger Standar (HP/DAC belum mendukung bit-perfect)"
        } else {
            "Standard AudioFlinger (phone/DAC does not support bit-perfect)"
        }
    UsbBitPerfectStatus.INACTIVE -> activeDriverLabel
}
