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
    // MediaItem id (the track stableId) this snapshot was decoded from.
    // Without it a snapshot from the previous song, or from before a
    // backup-stream switch, could label the current song with a codec
    // that is no longer (or not yet) the one actually playing.
    val mediaId: String? = null,
    val sampleMimeType: String? = null,
    val sampleRateHz: Int = -1,
    val channelCount: Int = -1,
    val pcmEncoding: Int = -1,
    val bitrateBps: Int = -1,
    val containerExtension: String? = null,
    val decoderName: String? = null
) {
    /** True only when this snapshot belongs to the given track. */
    fun matchesTrack(stableId: String, uriString: String): Boolean {
        val id = mediaId?.takeIf { it.isNotBlank() } ?: return false
        return id == stableId || id == uriString
    }

    /**
     * Codec label of the stream ExoPlayer is actually decoding, from
     * the same sample MIME type the audio-pipeline sheet shows. Null
     * when the MIME type does not name a codec (raw PCM from a WAV or
     * AIFF container, an unknown type): the caller then keeps the
     * track label instead of guessing.
     */
    fun actualFormatLabel(): String? {
        // Parse the whole MIME string, not just the part before the
        // parameter separator: a WebM/MP4 container can arrive as
        // audio/webm; codecs="opus" or audio/mp4; codecs="mp4a.40.2",
        // and the codecs parameter is the codec actually decoded.
        // Physical case: decoder c2.android.opus.decoder while the
        // predicted track label said AAC 128 kbps; the badge (which
        // substring-matches the MIME type) already said OPUS, so the
        // spec line and pipeline must resolve the same way.
        val mime = sampleMimeType?.lowercase().orEmpty()
        val fromMime = when {
            mime.contains("opus") -> "OPUS"
            mime.contains("alac") -> "ALAC"
            mime.contains("flac") -> "FLAC"
            mime.contains("mp4a") || mime.contains("aac") -> "AAC"
            mime.contains("vorbis") -> "VORBIS"
            mime.contains("mpeg") || mime.contains("mp3") -> "MP3"
            mime.contains("eac3") || mime.contains("ec-3") -> "EAC3"
            mime.contains("ac3") || mime.contains("ac-3") -> "AC3"
            mime.contains("dsd") || mime.contains("dsf") || mime.contains("dff") -> "DSD"
            // Bare container types with no codecs parameter: WebM
            // audio in this app is Opus, MP4 audio is AAC (ALAC in an
            // MP4 container is caught by the alac check above).
            mime.startsWith("audio/webm") -> "OPUS"
            mime.startsWith("audio/mp4") || mime.startsWith("audio/m4a") -> "AAC"
            else -> null
        }
        if (fromMime != null) return fromMime
        // MIME type missing or generic (audio/raw PCM from WAV/AIFF
        // stays null on purpose): fall back to the decoder name,
        // which is resolved from the same decoded MIME type.
        val decoder = decoderName?.lowercase().orEmpty()
        return when {
            decoder.contains("opus") -> "OPUS"
            decoder.contains("alac") -> "ALAC"
            decoder.contains("flac") -> "FLAC"
            decoder.contains("mp4a") || decoder.contains("aac") -> "AAC"
            decoder.contains("vorbis") -> "VORBIS"
            decoder.contains("mp3") || decoder.contains("mpeg") -> "MP3"
            else -> null
        }
    }
}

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
        if (isIndonesian) "Bit-Perfect Aktif (Android 14+ Native HAL)"
        else "Bit-Perfect Active (Android 14+ Native HAL)"
    UsbBitPerfectStatus.ACTIVE_USB_USERSPACE ->
        if (isIndonesian) "Bit-Perfect Aktif (Driver Eksklusif USB User-Space)"
        else "Bit-Perfect Active (USB Exclusive User-Space Driver)"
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
