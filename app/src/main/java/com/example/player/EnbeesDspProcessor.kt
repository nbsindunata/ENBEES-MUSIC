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
    private var coeffs: Array<DoubleArray>? = null
    private var coeffKey: String = ""
    private val state = Array(2) { Array(10) { DoubleArray(4) } }
    private val crossLow = DoubleArray(2)
    private var mix = 0.0
    private val smoothGains = FloatArray(10)

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        inputFormat = inputAudioFormat
        coeffs = null
        return inputAudioFormat
    }

    override fun isActive(): Boolean = inputFormat != AudioProcessor.AudioFormat.NOT_SET

    private fun ensureCoeffs() {
        val gains = smoothGains
        val key = gains.joinToString(",") + "@" + inputFormat.sampleRate
        if (key == coeffKey && coeffs != null) return
        coeffKey = key
        val sr = inputFormat.sampleRate.toDouble().coerceAtLeast(8000.0)
        coeffs = Array(10) { band ->
            val f = EnbeesDspBus.frequencies[band].toDouble()
            val gainDb = gains.getOrElse(band) { 0f }.toDouble().coerceIn(-12.0, 12.0)
            val a = 10.0.pow(gainDb / 40.0)
            val w = 2.0 * PI * f / sr
            val q = 1.1
            val alpha = sin(w) / (2.0 * q)
            val cosW = cos(w)
            val b0 = 1.0 + alpha * a
            val b1 = -2.0 * cosW
            val b2 = 1.0 - alpha * a
            val a0 = 1.0 + alpha / a
            val a1 = -2.0 * cosW
            val a2 = 1.0 - alpha / a
            doubleArrayOf(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
        }
    }

    private fun processSample(channel: Int, input: Double): Double {
        // Smooth slider moves so dragging EQ does not crackle.
        var gainsMoved = false
        for (band in 0 until 10) {
            val target = EnbeesDspBus.gainsDb.getOrElse(band) { 0f }
            val delta = (target - smoothGains[band]).coerceIn(-0.02f, 0.02f)
            if (delta != 0f) { smoothGains[band] += delta; gainsMoved = true }
        }
        if (gainsMoved) ensureCoeffs()
        // Auto preamp: pull down by the largest boost so full-slider
        // EQ does not clip; limiter below catches remaining peaks.
        val maxBoost = smoothGains.maxOrNull()?.toDouble() ?: 0.0
        val preamp = if (maxBoost > 0.0) Math.pow(10.0, -maxBoost / 40.0) else 1.0
        var x = input * preamp
        val c = coeffs ?: return x
        for (band in 0 until 10) {
            if (smoothGains[band] == 0f) continue
            val s = state[channel.coerceIn(0, 1)][band]
            val y = c[band][0] * x + c[band][1] * s[0] + c[band][2] * s[1] -
                c[band][3] * s[2] - c[band][4] * s[3]
            s[1] = s[0]; s[0] = x; s[3] = s[2]; s[2] = y
            x = y
        }
        // Crossfeed: low-passed opposite channel mixed in, like
        // hearing speakers instead of isolated ear cups.
        if (EnbeesDspBus.crossfeed > 0f) {
            val other = 1 - channel.coerceIn(0, 1)
            crossLow[channel.coerceIn(0, 1)] += 0.08 * (x - crossLow[channel.coerceIn(0, 1)])
            x += EnbeesDspBus.crossfeed * crossLow[other]
            x /= (1.0 + EnbeesDspBus.crossfeed * 0.5)
        }
        // Soft limiter: tanh knee above 0.8, hard ceiling 0.98.
        val ax = kotlin.math.abs(x)
        val wet = if (ax <= 0.9) x else {
            val over = (ax - 0.9) / 0.1
            val limited = 0.9 + 0.09 * kotlin.math.tanh(over)
            if (x < 0) -limited else limited
        }
        // Smooth DSP on/off and bit-perfect transitions: ramp the
        // wet/dry mix over ~30 ms instead of switching instantly,
        // which caused a crackle.
        val target = if (EnbeesDspBus.enabled) 1.0 else 0.0
        mix += (target - mix).coerceIn(-0.0002, 0.0002)
        return input * (1.0 - mix) + wet * mix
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
            ensureCoeffs()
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
        coeffs = null
        coeffKey = ""
    }
}
