package com.example

import androidx.media3.common.C
import androidx.media3.common.Format
import com.example.player.usb.ActiveTrackAudioFormat
import com.example.player.usb.UsbBitPerfectStatus
import com.example.player.usb.UsbDescriptorParser
import com.example.player.usb.formatUsbBitPerfectStatusLabel
import com.example.ui.components.AudioQualityTier
import com.example.ui.components.classifyAudioQuality
import com.example.ui.components.resolveLossyShortLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbBitPerfectAndBadgeTest {

    @Test
    fun classifyAudioQuality_flac24Bit96Khz_isHiRes() {
        val result = classifyAudioQuality(
            mimeType = "audio/flac",
            sampleRateHz = 96_000,
            pcmEncoding = C.ENCODING_PCM_24BIT,
            containerExtension = "flac"
        )
        assertEquals(AudioQualityTier.HI_RES, result.tier)
        assertEquals("FLAC", result.formatLabel)
        assertEquals(24, result.bitDepth)
    }

    @Test
    fun classifyAudioQuality_flac16Bit44Khz_isLosslessNotHiRes() {
        val result = classifyAudioQuality(
            mimeType = "audio/flac",
            sampleRateHz = 44_100,
            pcmEncoding = C.ENCODING_PCM_16BIT,
            containerExtension = "flac"
        )
        assertEquals(AudioQualityTier.LOSSLESS, result.tier)
        assertEquals("FLAC", result.formatLabel)
        assertEquals(16, result.bitDepth)
    }

    @Test
    fun classifyAudioQuality_wav24Bit48Khz_isHiRes() {
        val result = classifyAudioQuality(
            mimeType = "audio/raw",
            sampleRateHz = 48_000,
            pcmEncoding = C.ENCODING_PCM_24BIT_BIG_ENDIAN,
            containerExtension = "wav"
        )
        assertEquals(AudioQualityTier.HI_RES, result.tier)
        assertEquals("WAV", result.formatLabel)
    }

    @Test
    fun classifyAudioQuality_opusAndAac48Khz_neverPromotedToHiRes() {
        val opus = classifyAudioQuality(
            mimeType = "audio/opus",
            sampleRateHz = 48_000,
            pcmEncoding = C.ENCODING_PCM_FLOAT,
            containerExtension = "webm",
            fallbackIsLossless = true // Even if mis-flagged, real MIME wins
        )
        assertEquals(AudioQualityTier.HQ_LOSSY, opus.tier)
        assertEquals("OPUS", opus.formatLabel)

        val aac = classifyAudioQuality(
            mimeType = "audio/mp4a-latm",
            sampleRateHz = 48_000,
            pcmEncoding = Format.NO_VALUE,
            containerExtension = "m4a",
            bitrateBps = 256_000
        )
        assertEquals(AudioQualityTier.HQ_LOSSY, aac.tier)
        assertEquals("AAC", aac.formatLabel)
    }

    @Test
    fun classifyAudioQuality_handlesFormatNoValueSafely() {
        val unknown = classifyAudioQuality(
            mimeType = null,
            sampleRateHz = Format.NO_VALUE,
            pcmEncoding = Format.NO_VALUE,
            bitrateBps = Format.NO_VALUE
        )
        assertEquals(AudioQualityTier.STANDARD, unknown.tier)
        assertFalse(unknown.formatLabel.isBlank())
    }

    @Test
    fun activeTrackAudioFormat_actualLabelFollowsDecodedMimeAndTrackIdentity() {
        // Backup switch landed on AAC while the track label still
        // says OPUS: the decoded MIME type is the truth.
        val aacBackup = ActiveTrackAudioFormat(
            mediaId = "enbees://youtube/abc",
            sampleMimeType = "audio/mp4a-latm",
            sampleRateHz = 44_100
        )
        assertEquals("AAC", aacBackup.actualFormatLabel())
        assertTrue(aacBackup.matchesTrack("enbees://youtube/abc", "https://example.invalid/stream"))
        // A snapshot from another song must never label this one.
        assertFalse(aacBackup.matchesTrack("enbees://youtube/xyz", "https://example.invalid/stream"))

        val opus = ActiveTrackAudioFormat(mediaId = "enbees://youtube/abc", sampleMimeType = "audio/opus")
        assertEquals("OPUS", opus.actualFormatLabel())

        // Raw PCM (WAV/AIFF container) names no codec: keep track label.
        val raw = ActiveTrackAudioFormat(mediaId = "file:///song.wav", sampleMimeType = "audio/raw")
        assertEquals(null, raw.actualFormatLabel())
        // No identity recorded: never trusted for display.
        assertFalse(ActiveTrackAudioFormat(sampleMimeType = "audio/opus")
            .matchesTrack("enbees://youtube/abc", "https://example.invalid/stream"))

        // Device case (Physical, Dua Lipa): opus decoder and OPUS
        // badge, predicted label AAC. Container MIME types with a
        // codecs parameter must still resolve to the decoded codec.
        assertEquals("OPUS", ActiveTrackAudioFormat(
            mediaId = "enbees://youtube/abc",
            sampleMimeType = "audio/webm; codecs=\"opus\"",
            decoderName = "c2.android.opus.decoder"
        ).actualFormatLabel())
        assertEquals("AAC", ActiveTrackAudioFormat(
            mediaId = "enbees://youtube/abc",
            sampleMimeType = "audio/mp4; codecs=\"mp4a.40.2\""
        ).actualFormatLabel())
        // Generic MIME type: the decoder name is the fallback truth.
        assertEquals("OPUS", ActiveTrackAudioFormat(
            mediaId = "enbees://youtube/abc",
            sampleMimeType = null,
            decoderName = "c2.android.opus.decoder"
        ).actualFormatLabel())
        // The badge resolver must not let a predicted AAC label or
        // an m4a extension outvote a decoded Opus MIME type.
        assertEquals("OPUS", resolveLossyShortLabel("audio/opus", "m4a", "AAC"))
        assertEquals("AAC", resolveLossyShortLabel("audio/mp4a-latm", "webm", "OPUS"))
    }

    @Test
    fun formatUsbBitPerfectStatusLabel_matchesHonestIndonesianStrings() {
        assertEquals(
            "Bit-Perfect Aktif (Android 14+ Native HAL)",
            formatUsbBitPerfectStatusLabel(UsbBitPerfectStatus.ACTIVE_ANDROID_14_HAL, "AAudio", true)
        )
        assertEquals(
            "Bit-Perfect Aktif (Driver Eksklusif USB User-Space)",
            formatUsbBitPerfectStatusLabel(UsbBitPerfectStatus.ACTIVE_USB_USERSPACE, "AAudio", true)
        )
        assertEquals(
            "Menunggu Izin Perangkat USB...",
            formatUsbBitPerfectStatusLabel(UsbBitPerfectStatus.WAITING_USB_PERMISSION, "AAudio", true)
        )
        assertEquals(
            "Diproses DSP (matikan Car Audio Boost / normalisasi)",
            formatUsbBitPerfectStatusLabel(UsbBitPerfectStatus.BLOCKED_BY_DSP, "AAudio", true)
        )
        assertEquals(
            "AudioFlinger Standar (HP/DAC belum mendukung bit-perfect)",
            formatUsbBitPerfectStatusLabel(UsbBitPerfectStatus.FALLBACK_AUDIOFLINGER, "AAudio", true)
        )
        assertEquals(
            "AAudio",
            formatUsbBitPerfectStatusLabel(UsbBitPerfectStatus.INACTIVE, "AAudio", true)
        )
    }

    @Test
    fun usbDescriptorParser_parsesUac1AltSettingsAndSelectsExact96k24Bit() {
        // Synthetic UAC 1.0 Audio Streaming interface with Alt 1 (16-bit 44.1kHz) & Alt 2 (24-bit 96kHz + feedback EP)
        val raw = byteArrayOf(
            // Alt 0 (zero-bandwidth)
            9, 0x04, 1, 0, 0, 0x01, 0x02, 0x00, 0,
            // Alt 1: 2ch, 2-byte subslot, 16-bit, 1 discrete rate = 44100 Hz
            9, 0x04, 1, 1, 1, 0x01, 0x02, 0x00, 0,
            11, 0x24, 0x02, 0x01, 2, 2, 16, 1, 0x44, 0xAC.toByte(), 0x00,
            9, 0x05, 0x01, 0x09, 0xC0.toByte(), 0x00, 1, 0, 0, // ISO OUT EP 0x01, maxPacket=192
            // Alt 2: 2ch, 3-byte subslot, 24-bit, 2 discrete rates = 48000 Hz, 96000 Hz
            9, 0x04, 1, 2, 2, 0x01, 0x02, 0x00, 0,
            14, 0x24, 0x02, 0x01, 2, 3, 24, 2,
            0x80.toByte(), 0xBB.toByte(), 0x00, // 48000
            0x00, 0x77, 0x01, // 96000
            9, 0x05, 0x01, 0x05, 0x46, 0x02, 1, 0, 0, // ISO OUT EP 0x01, maxPacket=582
            9, 0x05, 0x81.toByte(), 0x11, 0x03, 0x00, 1, 0, 0 // ISO IN Feedback EP 0x81
        )
        val profiles = UsbDescriptorParser.parseAudioStreamingProfiles(raw)
        assertEquals(2, profiles.size)
        val selected = UsbDescriptorParser.selectBestProfile(
            profiles = profiles,
            desiredSampleRateHz = 96_000,
            desiredBitDepth = 24,
            desiredChannels = 2
        )
        assertNotNull(selected)
        assertEquals(2, selected!!.alternateSetting)
        assertEquals(24, selected.bitDepth)
        assertEquals(3, selected.subSlotBytes)
        assertEquals(0x01, selected.outEndpointAddress)
        assertEquals(0x81, selected.feedbackEndpointAddress)
        assertTrue(selected.supportedSampleRates.contains(96_000))
    }

    @Test
    fun usbDescriptorParser_uac2_readsClockIdAndIntervalFromDescriptor() {
        // AC interface with clock source ID 0x2A, output terminal 2 fed by
        // clock 0x2A; AS alt 1 links terminal 2, 24-bit in 4-byte slot,
        // OUT endpoint bInterval 4 (high-speed, 1 ms packets).
        val raw = byteArrayOf(
            9, 0x04, 0, 0, 1, 0x01, 0x01, 0x20, 0, // AC interface
            8, 0x24, 0x0A, 0x2A, 0x03, 0x03, 0, 0, // clock source ID 0x2A
            9, 0x24, 0x03, 2, 0x01, 0x01, 0, 1, 0x2A, // output terminal, clock 0x2A
            9, 0x04, 1, 1, 1, 0x01, 0x02, 0x20, 0, // AS alt 1 UAC2
            16, 0x24, 0x01, 2, 0, 0x01, 1, 0, 0, 0, 2, 0x03, 0, 0, 0, 0, // AS_GENERAL link=2, 2ch
            6, 0x24, 0x02, 0x01, 4, 24, // FORMAT_TYPE_I: 4-byte slot, 24-bit
            7, 0x05, 0x01, 0x05, 0x00, 0x02, 4 // ISO OUT mps=512 bInterval=4
        )
        val profiles = UsbDescriptorParser.parseAudioStreamingProfiles(raw)
        assertEquals(1, profiles.size)
        val p = profiles[0]
        assertEquals(0x2A, p.clockSourceId)
        assertEquals(4, p.subSlotBytes)
        assertEquals(24, p.bitDepth)
        assertEquals(4, p.endpointInterval)
        assertEquals(1000, p.packetIntervalUs(48_000))
        assertEquals(1000, p.packetIntervalUs(192_000))
    }
}
