package com.example.player.usb

import android.media.AudioDeviceInfo
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.AuxEffectInfo
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.floor

/**
 * Media3 AudioSink decorator that transparently delegates to [DefaultAudioSink] during
 * normal/Bluetooth/AAudio/Android-14-HAL playback, and redirects raw decoded PCM into
 * [UsbUserSpaceDriver] only when Path 2 (USB User-Space) is explicitly engaged.
 */
@OptIn(UnstableApi::class)
class UsbDirectAudioSink(
    private val delegate: AudioSink,
    private val userSpaceDriver: UsbUserSpaceDriver,
    private val onFormatConfigured: (Format) -> Unit,
    private val tryEngageUserSpace: (Format) -> Boolean,
    private val onUserSpaceEnded: () -> Unit,
    private val onFallbackEngaged: (Format, String) -> Unit = { _, _ -> }
) : AudioSink {

    @Volatile
    private var usingUserSpace: Boolean = false
    private var sinkListener: AudioSink.Listener? = null
    private var configuredSampleRateHz: Int = 44_100
    private var configuredChannelCount: Int = 2
    private var configuredEncoding: Int = C.ENCODING_PCM_16BIT
    private var anchorPositionUs: Long = 0L
    private var ended: Boolean = false
    private var scratchBytes: ByteArray = ByteArray(16_384)
    private var userSpaceAudioAttributes: AudioAttributes = AudioAttributes.DEFAULT
    private var playbackParameters: PlaybackParameters = PlaybackParameters.DEFAULT
    private var skipSilenceEnabled: Boolean = false
    // Downgraded-quality fallback: when the DAC or HAL refuses the native
    // format, PCM is converted here to 16-bit stereo at a supported rate
    // and handed to the delegate sink, so the track keeps playing instead
    // of stopping at 0:00 (Samsung A54 + CX31993, FLAC 24-bit/48kHz).
    private var fallbackActive: Boolean = false
    private var fallbackInputFormat: Format? = null
    private var fallbackRateHz: Int = 48_000
    private var fallbackPhase: Double = 0.0
    private var fallbackPrevLeft: Float = 0f
    private var fallbackPrevRight: Float = 0f
    private var fallbackHasPrev: Boolean = false
    private var pendingFallbackBuffer: ByteBuffer? = null
    private var pendingPresentationTimeUs: Long = 0L
    // Pause state for the user-space path: while paused handleBuffer must
    // not consume or send audio, and buffered PCM must not be discarded.
    private var userSpacePaused: Boolean = false
    // Repacked (subslot-converted) bytes not yet accepted by the ring,
    // keyed to the source buffer they came from so a retry of that same
    // buffer drains them instead of converting the audio twice.
    private var pendingUserSpaceBytes: ByteArray? = null
    private var pendingUserSpaceOffset: Int = 0
    private var pendingSourceTimeUs: Long = Long.MIN_VALUE
    private var pendingSourceRemaining: Int = -1

    override fun setListener(listener: AudioSink.Listener) {
        sinkListener = listener
        delegate.setListener(listener)
    }

    override fun setPlayerId(playerId: PlayerId?) {
        delegate.setPlayerId(playerId)
    }

    override fun setClock(clock: Clock) {
        delegate.setClock(clock)
    }

    override fun supportsFormat(format: Format): Boolean {
        return delegate.supportsFormat(format)
    }

    override fun getFormatSupport(format: Format): Int {
        return delegate.getFormatSupport(format)
    }

    override fun getFormatOffloadSupport(format: Format): AudioOffloadSupport {
        return delegate.getFormatOffloadSupport(format)
    }

    override fun getAudioTrackBufferSizeUs(): Long {
        return delegate.audioTrackBufferSizeUs
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        if (!usingUserSpace || !userSpaceDriver.isOpen) {
            return delegate.getCurrentPositionUs(sourceEnded)
        }
        val frames = userSpaceDriver.getFramesSubmitted().coerceAtLeast(0L)
        val rate = configuredSampleRateHz.coerceAtLeast(1).toLong()
        return anchorPositionUs + (frames * C.MICROS_PER_SECOND) / rate
    }

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        onFormatConfigured(inputFormat)
        ended = false
        anchorPositionUs = 0L
        configuredSampleRateHz = if (inputFormat.sampleRate > 0) inputFormat.sampleRate else 44_100
        configuredChannelCount = if (inputFormat.channelCount > 0) inputFormat.channelCount else 2
        configuredEncoding = inputFormat.pcmEncoding

        fallbackActive = false
        userSpacePaused = false
        pendingUserSpaceBytes = null
        fallbackInputFormat = inputFormat
        pendingFallbackBuffer = null
        fallbackPhase = 0.0
        fallbackHasPrev = false
        val engageUserSpace = inputFormat.sampleMimeType == "audio/raw" && tryEngageUserSpace(inputFormat)
        if (engageUserSpace && userSpaceDriver.isOpen) {
            usingUserSpace = true
            delegate.reset()
        } else {
            if (usingUserSpace) {
                userSpaceDriver.close()
                usingUserSpace = false
                onUserSpaceEnded()
            }
            try {
                delegate.configure(inputFormat, specifiedBufferSize, outputChannels)
            } catch (e: Exception) {
                if (!engageFallback(inputFormat, specifiedBufferSize, "native format refused: " + e.message)) {
                    throw e
                }
            }
        }
    }

    override fun play() {
        if (usingUserSpace && userSpaceDriver.isOpen) {
            userSpacePaused = false
            userSpaceDriver.setPaused(false)
            return
        }
        delegate.play()
    }

    override fun handleDiscontinuity() {
        if (usingUserSpace && userSpaceDriver.isOpen) {
            userSpaceDriver.flush()
            anchorPositionUs = 0L
            pendingUserSpaceBytes = null
            return
        }
        delegate.handleDiscontinuity()
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (fallbackActive) {
            return handleFallbackBuffer(buffer, presentationTimeUs)
        }
        if (!usingUserSpace || !userSpaceDriver.isOpen) {
            return try {
                delegate.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
            } catch (e: Exception) {
                val fmt = fallbackInputFormat
                if (fmt != null && engageFallback(fmt, 0, "write refused: " + e.message)) {
                    handleFallbackBuffer(buffer, presentationTimeUs)
                } else {
                    throw e
                }
            }
        }
        if (userSpacePaused) return false
        if (anchorPositionUs == 0L && presentationTimeUs > 0L) {
            anchorPositionUs = presentationTimeUs
        }
        val remaining = buffer.remaining()
        if (remaining <= 0) return true
        val origPos = buffer.position()
        // Drain repacked bytes from an earlier partial write of this buffer.
        val pending = pendingUserSpaceBytes
        if (pending != null) {
            if (presentationTimeUs != pendingSourceTimeUs || remaining != pendingSourceRemaining) {
                return false
            }
            val drained = userSpaceDriver.writePcm(
                pending, pendingUserSpaceOffset, pending.size - pendingUserSpaceOffset
            )
            if (drained < 0) return userSpaceStreamStopped(buffer, origPos, presentationTimeUs)
            pendingUserSpaceOffset += drained
            if (pendingUserSpaceOffset < pending.size) return false
            pendingUserSpaceBytes = null
            buffer.position(buffer.limit())
            return true
        }
        val slotBytes = userSpaceDriver.activeSubSlotBytes
        val inputBytes = bytesPerSample(configuredEncoding)
        val needsRepack = slotBytes in 1..4 &&
            (slotBytes != inputBytes || configuredEncoding == C.ENCODING_PCM_FLOAT)
        if (needsRepack) {
            val repacked = repackToSubSlot(buffer, slotBytes)
            if (repacked.isEmpty()) {
                buffer.position(buffer.limit())
                return true
            }
            val written = userSpaceDriver.writePcm(repacked, 0, repacked.size)
            return when {
                written == repacked.size -> {
                    buffer.position(buffer.limit())
                    true
                }
                written in 0 until repacked.size -> {
                    pendingUserSpaceBytes = repacked
                    pendingUserSpaceOffset = written
                    pendingSourceTimeUs = presentationTimeUs
                    pendingSourceRemaining = remaining
                    false
                }
                else -> userSpaceStreamStopped(buffer, origPos, presentationTimeUs)
            }
        }
        if (scratchBytes.size < remaining) {
            scratchBytes = ByteArray(remaining)
        }
        buffer.get(scratchBytes, 0, remaining)
        val written = userSpaceDriver.writePcm(scratchBytes, 0, remaining)
        return when {
            written == remaining -> true
            written in 0 until remaining -> {
                buffer.position(origPos + written)
                false
            }
            else -> {
                // Device disconnected or native stream stopped. Do not
                // return false forever (position stuck at 0:00): switch
                // to the downgraded delegate path and play this buffer.
                userSpaceDriver.close()
                usingUserSpace = false
                onUserSpaceEnded()
                buffer.position(origPos)
                val fmt = fallbackInputFormat
                if (fmt != null && engageFallback(fmt, 0, "USB user-space stream stopped")) {
                    handleFallbackBuffer(buffer, presentationTimeUs)
                } else {
                    false
                }
            }
        }
    }

    override fun playToEndOfStream() {
        if (usingUserSpace && userSpaceDriver.isOpen) {
            ended = true
            return
        }
        delegate.playToEndOfStream()
    }

    override fun isEnded(): Boolean {
        if (usingUserSpace && userSpaceDriver.isOpen) {
            return ended && userSpaceDriver.getBufferedBytes() == 0L
        }
        return delegate.isEnded()
    }

    override fun hasPendingData(): Boolean {
        if (usingUserSpace && userSpaceDriver.isOpen) {
            return userSpaceDriver.getBufferedBytes() > 0L
        }
        return delegate.hasPendingData()
    }

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        this.playbackParameters = playbackParameters
        if (usingUserSpace && userSpaceDriver.isOpen) return
        delegate.setPlaybackParameters(playbackParameters)
    }

    override fun getPlaybackParameters(): PlaybackParameters {
        return if (usingUserSpace) PlaybackParameters.DEFAULT else delegate.getPlaybackParameters()
    }

    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) {
        this.skipSilenceEnabled = skipSilenceEnabled
        if (usingUserSpace && userSpaceDriver.isOpen) return
        delegate.setSkipSilenceEnabled(skipSilenceEnabled)
    }

    override fun getSkipSilenceEnabled(): Boolean {
        return if (usingUserSpace) false else delegate.getSkipSilenceEnabled()
    }

    override fun setAudioAttributes(audioAttributes: AudioAttributes) {
        userSpaceAudioAttributes = audioAttributes
        delegate.setAudioAttributes(audioAttributes)
    }

    override fun getAudioAttributes(): AudioAttributes? {
        return if (usingUserSpace) userSpaceAudioAttributes else delegate.getAudioAttributes()
    }

    override fun setAudioSessionId(audioSessionId: Int) {
        delegate.setAudioSessionId(audioSessionId)
    }

    override fun setAuxEffectInfo(auxEffectInfo: AuxEffectInfo) {
        delegate.setAuxEffectInfo(auxEffectInfo)
    }

    override fun setPreferredDevice(audioDeviceInfo: AudioDeviceInfo?) {
        delegate.setPreferredDevice(audioDeviceInfo)
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        delegate.setOutputStreamOffsetUs(outputStreamOffsetUs)
    }

    override fun enableTunnelingV21() {
        delegate.enableTunnelingV21()
    }

    override fun disableTunneling() {
        delegate.disableTunneling()
    }

    override fun setOffloadMode(offloadMode: Int) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            delegate.setOffloadMode(offloadMode)
        }
    }

    override fun setOffloadDelayPadding(delayInFrames: Int, paddingInFrames: Int) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            delegate.setOffloadDelayPadding(delayInFrames, paddingInFrames)
        }
    }

    override fun setVolume(volume: Float) {
        if (usingUserSpace && userSpaceDriver.isOpen) return // Hardware/bit-perfect lock keeps gain untouched
        delegate.setVolume(volume)
    }

    override fun pause() {
        if (usingUserSpace && userSpaceDriver.isOpen) {
            // Real pause: stop consuming and sending audio, keep every
            // buffered sample so resume continues where it left off.
            // The native engine emits silence meanwhile to hold the DAC
            // clock without advancing the reported position.
            userSpacePaused = true
            userSpaceDriver.setPaused(true)
            return
        }
        delegate.pause()
    }

    override fun flush() {
        pendingFallbackBuffer = null
        fallbackPhase = 0.0
        fallbackHasPrev = false
        if (usingUserSpace && userSpaceDriver.isOpen) {
            userSpaceDriver.flush()
            anchorPositionUs = 0L
            pendingUserSpaceBytes = null
            ended = false
            return
        }
        delegate.flush()
    }

    override fun reset() {
        fallbackActive = false
        pendingFallbackBuffer = null
        if (usingUserSpace) {
            userSpaceDriver.close()
            usingUserSpace = false
            onUserSpaceEnded()
        }
        ended = false
        anchorPositionUs = 0L
        delegate.reset()
    }

    override fun release() {
        if (usingUserSpace) {
            userSpaceDriver.close()
            usingUserSpace = false
            onUserSpaceEnded()
        }
        delegate.release()
    }

    private fun userSpaceStreamStopped(
        buffer: ByteBuffer,
        origPos: Int,
        presentationTimeUs: Long
    ): Boolean {
        userSpaceDriver.close()
        usingUserSpace = false
        userSpacePaused = false
        pendingUserSpaceBytes = null
        onUserSpaceEnded()
        buffer.position(origPos)
        val fmt = fallbackInputFormat
        return if (fmt != null && engageFallback(fmt, 0, "USB user-space stream stopped")) {
            handleFallbackBuffer(buffer, presentationTimeUs)
        } else {
            false
        }
    }

    /**
     * Re-justifies decoded PCM into the DAC subslot, MSB-aligned per UAC
     * Type I: 24-bit packed samples in a 4-byte slot become 00 b0 b1 b2
     * little-endian. Sending the packed 3 bytes raw into a 4-byte slot
     * shifts every sample and produces noise. Float is converted to
     * signed integer at the slot width.
     */
    private fun repackToSubSlot(buffer: ByteBuffer, slotBytes: Int): ByteArray {
        val channels = configuredChannelCount.coerceAtLeast(1)
        val inputBytes = bytesPerSample(configuredEncoding)
        val frameBytes = inputBytes * channels
        if (frameBytes <= 0) return ByteArray(0)
        val src = buffer.duplicate()
        src.order(
            if (configuredEncoding == C.ENCODING_PCM_24BIT_BIG_ENDIAN ||
                configuredEncoding == C.ENCODING_PCM_32BIT_BIG_ENDIAN
            ) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
        )
        val frames = src.remaining() / frameBytes
        val out = ByteArray(frames * channels * slotBytes)
        var o = 0
        repeat(frames * channels) {
            val top: Int = when (configuredEncoding) {
                C.ENCODING_PCM_8BIT -> ((src.get().toInt() and 0xFF) - 128) shl 24
                C.ENCODING_PCM_16BIT -> src.short.toInt() shl 16
                C.ENCODING_PCM_24BIT -> {
                    val b0 = src.get().toInt() and 0xFF
                    val b1 = src.get().toInt() and 0xFF
                    val b2 = src.get().toInt()
                    ((b2 shl 16) or (b1 shl 8) or b0) shl 8
                }
                C.ENCODING_PCM_24BIT_BIG_ENDIAN -> {
                    val b2 = src.get().toInt()
                    val b1 = src.get().toInt() and 0xFF
                    val b0 = src.get().toInt() and 0xFF
                    ((b2 shl 16) or (b1 shl 8) or b0) shl 8
                }
                C.ENCODING_PCM_FLOAT ->
                    (src.float.coerceIn(-1f, 1f) * 2147483647f).toInt()
                else -> src.int
            }
            // Write the top slotBytes bytes, little-endian.
            for (i in 0 until slotBytes) {
                out[o++] = (top shr (8 * (4 - slotBytes + i))).toByte()
            }
        }
        return out
    }

    private fun engageFallback(inputFormat: Format, specifiedBufferSize: Int, reason: String): Boolean {
        if (inputFormat.sampleMimeType != "audio/raw") return false
        val inputRate = if (inputFormat.sampleRate > 0) inputFormat.sampleRate else 48_000
        val ladder = listOf(minOf(inputRate, 48_000), 48_000, 44_100).distinct()
        for (rate in ladder) {
            val downgraded = inputFormat.buildUpon()
                .setSampleRate(rate)
                .setChannelCount(2)
                .setPcmEncoding(C.ENCODING_PCM_16BIT)
                .build()
            val ok = runCatching {
                delegate.reset()
                delegate.configure(downgraded, specifiedBufferSize, intArrayOf(0, 1))
            }.isSuccess
            if (ok) {
                fallbackActive = true
                fallbackRateHz = rate
                fallbackPhase = 0.0
                fallbackHasPrev = false
                pendingFallbackBuffer = null
                onFallbackEngaged(inputFormat, reason)
                return true
            }
        }
        return false
    }

    private fun handleFallbackBuffer(buffer: ByteBuffer, presentationTimeUs: Long): Boolean {
        val pending = pendingFallbackBuffer
        if (pending != null) {
            val accepted = delegate.handleBuffer(pending, pendingPresentationTimeUs, 1)
            if (!accepted) return false
            pendingFallbackBuffer = null
            return true
        }
        val fmt = fallbackInputFormat ?: return false
        val converted = convertToFallbackPcm(buffer, fmt)
        buffer.position(buffer.limit())
        if (!converted.hasRemaining()) return true
        val accepted = delegate.handleBuffer(converted, presentationTimeUs, 1)
        if (!accepted) {
            pendingFallbackBuffer = converted
            pendingPresentationTimeUs = presentationTimeUs
            return false
        }
        return true
    }

    private fun bytesPerSample(encoding: Int): Int = when (encoding) {
        C.ENCODING_PCM_8BIT -> 1
        C.ENCODING_PCM_16BIT -> 2
        C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 3
        else -> 4
    }

    private fun readSample(src: ByteBuffer, encoding: Int): Float {
        return when (encoding) {
            C.ENCODING_PCM_8BIT -> ((src.get().toInt() and 0xFF) - 128) / 128f
            C.ENCODING_PCM_16BIT -> src.short / 32768f
            C.ENCODING_PCM_24BIT -> {
                val b0 = src.get().toInt() and 0xFF
                val b1 = src.get().toInt() and 0xFF
                val b2 = src.get().toInt()
                ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
            }
            C.ENCODING_PCM_24BIT_BIG_ENDIAN -> {
                val b2 = src.get().toInt()
                val b1 = src.get().toInt() and 0xFF
                val b0 = src.get().toInt() and 0xFF
                ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
            }
            C.ENCODING_PCM_32BIT -> src.int / 2147483648f
            C.ENCODING_PCM_32BIT_BIG_ENDIAN -> src.int / 2147483648f
            C.ENCODING_PCM_FLOAT -> src.float.coerceIn(-1f, 1f)
            else -> src.short / 32768f
        }
    }

    private fun convertToFallbackPcm(buffer: ByteBuffer, fmt: Format): ByteBuffer {
        val channels = if (fmt.channelCount > 0) fmt.channelCount else 2
        val encoding = fmt.pcmEncoding
        val frameBytes = bytesPerSample(encoding) * channels
        if (frameBytes <= 0) return ByteBuffer.allocate(0)
        val src = buffer.duplicate()
        src.order(
            if (encoding == C.ENCODING_PCM_24BIT_BIG_ENDIAN ||
                encoding == C.ENCODING_PCM_32BIT_BIG_ENDIAN
            ) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
        )
        val frameCount = src.remaining() / frameBytes
        val left = FloatArray(frameCount)
        val right = FloatArray(frameCount)
        for (i in 0 until frameCount) {
            var l = 0f
            var r = 0f
            for (ch in 0 until channels) {
                val v = readSample(src, encoding)
                when {
                    channels == 1 -> { l = v; r = v }
                    ch == 0 -> l = v
                    ch == 1 -> r = v
                    else -> { l += v * 0.5f; r += v * 0.5f }
                }
            }
            left[i] = l.coerceIn(-1f, 1f)
            right[i] = r.coerceIn(-1f, 1f)
        }
        val inputRate = if (fmt.sampleRate > 0) fmt.sampleRate else fallbackRateHz
        val step = inputRate.toDouble() / fallbackRateHz.toDouble()
        val outFrames = if (frameCount == 0) 0 else
            ((frameCount - fallbackPhase) / step).toInt().coerceAtLeast(0)
        val out = ByteBuffer.allocate(outFrames * 4).order(ByteOrder.LITTLE_ENDIAN)
        var pos = fallbackPhase
        for (o in 0 until outFrames) {
            val idx = floor(pos).toInt()
            val frac = (pos - idx).toFloat()
            val l0: Float
            val r0: Float
            val l1: Float
            val r1: Float
            if (idx < 0) {
                l0 = fallbackPrevLeft; r0 = fallbackPrevRight
                l1 = left[0]; r1 = right[0]
            } else {
                l0 = left[idx]; r0 = right[idx]
                val next = minOf(idx + 1, frameCount - 1)
                l1 = left[next]; r1 = right[next]
            }
            val l = (l0 + (l1 - l0) * frac).coerceIn(-1f, 1f)
            val r = (r0 + (r1 - r0) * frac).coerceIn(-1f, 1f)
            out.putShort((l * 32767f).toInt().toShort())
            out.putShort((r * 32767f).toInt().toShort())
            pos += step
        }
        fallbackPhase = pos - frameCount
        if (frameCount > 0) {
            fallbackPrevLeft = left[frameCount - 1]
            fallbackPrevRight = right[frameCount - 1]
            fallbackHasPrev = true
        }
        out.flip()
        return out
    }
}
