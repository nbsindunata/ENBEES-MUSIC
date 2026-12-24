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
    private val onUserSpaceEnded: () -> Unit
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
            delegate.configure(inputFormat, specifiedBufferSize, outputChannels)
        }
    }

    override fun play() {
        if (usingUserSpace && userSpaceDriver.isOpen) return
        delegate.play()
    }

    override fun handleDiscontinuity() {
        if (usingUserSpace && userSpaceDriver.isOpen) {
            userSpaceDriver.flush()
            return
        }
        delegate.handleDiscontinuity()
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (!usingUserSpace || !userSpaceDriver.isOpen) {
            return delegate.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        }
        if (anchorPositionUs == 0L && presentationTimeUs > 0L) {
            anchorPositionUs = presentationTimeUs
        }
        val remaining = buffer.remaining()
        if (remaining <= 0) return true
        if (scratchBytes.size < remaining) {
            scratchBytes = ByteArray(remaining)
        }
        val origPos = buffer.position()
        buffer.get(scratchBytes, 0, remaining)
        val written = userSpaceDriver.writePcm(scratchBytes, 0, remaining)
        return when {
            written == remaining -> true
            written in 0 until remaining -> {
                buffer.position(origPos + written)
                false
            }
            else -> {
                // Device disconnected or native stream stopped — fall back gracefully.
                userSpaceDriver.close()
                usingUserSpace = false
                onUserSpaceEnded()
                buffer.position(origPos)
                false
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
            userSpaceDriver.flush()
            return
        }
        delegate.pause()
    }

    override fun flush() {
        if (usingUserSpace && userSpaceDriver.isOpen) {
            userSpaceDriver.flush()
            anchorPositionUs = 0L
            ended = false
            return
        }
        delegate.flush()
    }

    override fun reset() {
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
}
