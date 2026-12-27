package com.example.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Enbees own DSP stage 1: 10-band parametric EQ (peaking biquads). */
object EnbeesDspBus {
    @Volatile var enabled: Boolean = false
    @Volatile var gainsDb: FloatArray = FloatArray(10)
    @Volatile var crossfeed: Float = 0.22f
    val frequencies = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
}

@UnstableApi
class EnbeesDspProcessor : AudioProcessor {
    private var inputFormat: AudioProcessor.AudioFormat = AudioProcessor.AudioFormat.NOT_SET
    private var outputBuffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var ended = false
    // Preallocated: coefficients are recomputed at most once per buffer,
    // never per sample, and no string or array is allocated on the
    // audio path while a slider is being dragged.
    private val coeffs: Array<DoubleArray> = Array(10) { DoubleArray(5) }
    private var coeffSampleRate: Int = 0
    private val coeffGains = FloatArray(10) { Float.NaN }
    private var bufferPreamp: Double = 1.0
    private var bufferMix: Double = 0.0
    private var bufferCrossfeed: Float = 0f
    private val state = Array(2) { Array(10) { DoubleArray(4) } }
    private val crossLow = DoubleArray(2)
    private var mix = 0.0
    private val smoothGains = FloatArray(10)

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        inputFormat = inputAudioFormat
        coeffSampleRate = 0
        coeffGains.fill(Float.NaN)
        return inputAudioFormat
    }

    override fun isActive(): Boolean = inputFormat != AudioProcessor.AudioFormat.NOT_SET

    /**
     * Called once per input buffer. Advances the smoothed gains by the
     * amount the old per-sample ramp would have covered over this
     * buffer, then recomputes coefficients only if they changed.
     */
    private fun prepareBuffer(frameCount: Int) {
        val maxStep = 0.02f * frameCount.coerceAtLeast(1)
        var maxBoost = 0.0
        for (band in 0 until 10) {
            val target = EnbeesDspBus.gainsDb.getOrElse(band) { 0f }
            val delta = (target - smoothGains[band]).coerceIn(-maxStep, maxStep)
            smoothGains[band] += delta
            if (smoothGains[band].toDouble() > maxBoost) maxBoost = smoothGains[band].toDouble()
        }
        // Auto preamp: pull down by half the largest boost; the limiter
        // below catches remaining peaks.
        bufferPreamp = if (maxBoost > 0.0) Math.pow(10.0, -maxBoost / 40.0) else 1.0
        bufferCrossfeed = EnbeesDspBus.crossfeed
        // Smooth DSP on/off over ~30 ms, advanced once per buffer.
        val targetMix = if (EnbeesDspBus.enabled) 1.0 else 0.0
        val mixStep = 0.0002 * frameCount.coerceAtLeast(1)
        mix += (targetMix - mix).coerceIn(-mixStep, mixStep)
        bufferMix = mix

        val sr = inputFormat.sampleRate
        var unchanged = sr == coeffSampleRate
        if (unchanged) {
            for (band in 0 until 10) {
                if (coeffGains[band] != smoothGains[band]) { unchanged = false; break }
            }
        }
        if (unchanged) return
        coeffSampleRate = sr
        val srDouble = sr.toDouble().coerceAtLeast(8000.0)
        for (band in 0 until 10) {
            coeffGains[band] = smoothGains[band]
            val f = EnbeesDspBus.frequencies[band].toDouble()
            val gainDb = smoothGains[band].toDouble().coerceIn(-12.0, 12.0)
            val a = 10.0.pow(gainDb / 40.0)
            val w = 2.0 * PI * f / srDouble
            val alpha = sin(w) / (2.0 * 1.1)
            val cosW = cos(w)
            val b0 = 1.0 + alpha * a
            val b1 = -2.0 * cosW
            val b2 = 1.0 - alpha * a
            val a0 = 1.0 + alpha / a
            val c = coeffs[band]
            c[0] = b0 / a0
            c[1] = b1 / a0
            c[2] = b2 / a0
            c[3] = b1 / a0
            c[4] = (1.0 - alpha / a) / a0
        }
    }

    private fun processSample(channel: Int, input: Double): Double {
        var x = input * bufferPreamp
        val ch = channel.coerceIn(0, 1)
        for (band in 0 until 10) {
            if (smoothGains[band] == 0f) continue
            val c = coeffs[band]
            val st = state[ch][band]
            val y = c[0] * x + c[1] * st[0] + c[2] * st[1] - c[3] * st[2] - c[4] * st[3]
            st[1] = st[0]; st[0] = x; st[3] = st[2]; st[2] = y
            x = y
        }
        // Crossfeed: low-passed opposite channel mixed in, like
        // hearing speakers instead of isolated ear cups.
        if (bufferCrossfeed > 0f) {
            crossLow[ch] += 0.08 * (x - crossLow[ch])
            x += bufferCrossfeed * crossLow[1 - ch]
            x /= (1.0 + bufferCrossfeed * 0.5)
        }
        // Soft limiter: tanh knee above 0.9, ceiling about 0.99.
        val ax = kotlin.math.abs(x)
        val wet = if (ax <= 0.9) x else {
            val over = (ax - 0.9) / 0.1
            val limited = 0.9 + 0.09 * kotlin.math.tanh(over)
            if (x < 0) -limited else limited
        }
        return input * (1.0 - bufferMix) + wet * bufferMix
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val encoding = inputFormat.encoding
        val channels = inputFormat.channelCount.coerceAtLeast(1)
        val active = (encoding == C.ENCODING_PCM_FLOAT || encoding == C.ENCODING_PCM_16BIT)
        val out = ByteBuffer.allocateDirect(inputBuffer.remaining()).order(ByteOrder.LITTLE_ENDIAN)
        if (!active) {
            out.put(inputBuffer)
        } else {
            val bytesPerSample = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
            prepareBuffer(inputBuffer.remaining() / (bytesPerSample * channels))
            inputBuffer.order(ByteOrder.LITTLE_ENDIAN)
            var channel = 0
            while (inputBuffer.hasRemaining()) {
                if (encoding == C.ENCODING_PCM_FLOAT) {
                    if (inputBuffer.remaining() < 4) break
                    out.putFloat(processSample(channel, inputBuffer.float.toDouble()).toFloat())
                } else {
                    if (inputBuffer.remaining() < 2) break
                    val v = processSample(channel, inputBuffer.short / 32768.0)
                    out.putShort((v * 32767.0).toInt().toShort())
                }
                channel = (channel + 1) % channels
            }
            while (inputBuffer.hasRemaining()) out.put(inputBuffer.get())
        }
        out.flip()
        outputBuffer = out
    }

    override fun queueEndOfStream() { ended = true }
    override fun getOutput(): ByteBuffer {
        val out = outputBuffer
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        return out
    }
    override fun isEnded(): Boolean = ended && outputBuffer === AudioProcessor.EMPTY_BUFFER
    override fun flush() {
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        ended = false
        state.forEach { ch -> ch.forEach { it.fill(0.0) } }
    }
    override fun reset() {
        flush()
        inputFormat = AudioProcessor.AudioFormat.NOT_SET
        coeffSampleRate = 0
        coeffGains.fill(Float.NaN)
    }
}
