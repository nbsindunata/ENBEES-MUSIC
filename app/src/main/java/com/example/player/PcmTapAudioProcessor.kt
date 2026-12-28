package com.example.player

import android.media.AudioFormat as AndroidAudioFormat
import android.os.SystemClock
import com.example.data.lyrics.PcmVocalFrame
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Read-only PCM tap inside our own audio pipeline. It copies samples
 * through untouched (bit-identical output) and publishes a mono
 * waveform + FFT spectrum for the visual layouts (Poster, Woofer,
 * Oscilloscope) and vocal-activity features for local lyric sync.
 * This replaces Android's Visualizer, which needs the
 * RECORD_AUDIO permission — the user chose no microphone permission.
 * When the USB bit-perfect path bypasses the default sink, the tap
 * simply hears nothing and the UI labels itself SIM, honestly.
 */
object PcmTapBus {
    // Visual layouts and local lyric sync are independent consumers:
    // closing Poster/Oscilloscope must not stop lyric calibration, and
    // lyric calibration must not force waveform publishing.
    @Volatile var visualEnabled: Boolean = false
    @Volatile var lyricsSyncEnabled: Boolean = false
    val enabled: Boolean
        get() = visualEnabled || lyricsSyncEnabled

    @Volatile var audible: Boolean = false
    @Volatile var lastSampleAtMs: Long = 0L
    @Volatile var vocalFrameListener: ((PcmVocalFrame) -> Unit)? = null

    private data class PlaybackAnchor(
        val trackUri: String,
        val positionMs: Long,
        val elapsedRealtimeMs: Long,
        val isPlaying: Boolean
    )

    @Volatile private var playbackAnchor: PlaybackAnchor? = null

    private val lock = Any()
    private var spectrum = FloatArray(24)
    private var waveform = FloatArray(0)
    private var leftWaveform = FloatArray(0)
    private var rightWaveform = FloatArray(0)

    fun updatePlaybackAnchor(trackUri: String?, positionMs: Long, isPlaying: Boolean) {
        playbackAnchor = if (trackUri.isNullOrBlank()) {
            null
        } else {
            PlaybackAnchor(
                trackUri = trackUri,
                positionMs = positionMs.coerceAtLeast(0L),
                elapsedRealtimeMs = SystemClock.elapsedRealtime(),
                isPlaying = isPlaying
            )
        }
    }

    /**
     * Estimated media position for PCM reaching the tap now. Decoded PCM
     * is queued a little ahead of the rendered position reported by the
     * controller, so a conservative pipeline lead is included. This is
     * an estimate, not a sample-accurate timestamp; the lyric engine
     * therefore calibrates in 100 ms bins and smooths its result.
     */
    fun estimatedPositionMs(): Pair<String, Long>? {
        val anchor = playbackAnchor ?: return null
        if (!anchor.isPlaying) return null
        val elapsed = (SystemClock.elapsedRealtime() - anchor.elapsedRealtimeMs).coerceAtLeast(0L)
        return anchor.trackUri to (anchor.positionMs + elapsed + PCM_PIPELINE_LEAD_MS)
    }

    fun publish(spec: FloatArray, mono: FloatArray, left: FloatArray, right: FloatArray, peak: Float) {
        synchronized(lock) {
            spectrum = spec
            waveform = mono
            leftWaveform = left
            rightWaveform = right
        }
        audible = peak > 0.03f
        lastSampleAtMs = System.currentTimeMillis()
    }

    fun publishVocalFrame(frame: PcmVocalFrame, peak: Float) {
        audible = peak > 0.03f
        lastSampleAtMs = System.currentTimeMillis()
        vocalFrameListener?.invoke(frame)
    }

    fun readSpectrum(binCount: Int): FloatArray {
        synchronized(lock) {
            if (spectrum.size == binCount) return spectrum.copyOf()
            val out = FloatArray(binCount)
            for (i in 0 until binCount) {
                val src = if (spectrum.isEmpty()) 0 else i * spectrum.size / binCount
                out[i] = spectrum.getOrElse(src) { 0f }
            }
            return out
        }
    }

    fun readWaveform(): FloatArray = synchronized(lock) { waveform.copyOf() }
    fun readLeftWaveform(): FloatArray = synchronized(lock) { leftWaveform.copyOf() }
    fun readRightWaveform(): FloatArray = synchronized(lock) { rightWaveform.copyOf() }

    /** True when fresh PCM arrived recently (tap is really hearing). */
    fun isHearing(): Boolean =
        enabled && System.currentTimeMillis() - lastSampleAtMs < 700L

    private const val PCM_PIPELINE_LEAD_MS = 250L
}

@UnstableApi
class PcmTapAudioProcessor : AudioProcessor {
    private var inputFormat: AudioProcessor.AudioFormat = AudioProcessor.AudioFormat.NOT_SET
    private var outputBuffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var ended = false

    // Rolling mono/L/R sample rings for waveform + FFT.
    private val windowSize = 1024
    private val monoRing = FloatArray(windowSize)
    private val leftRing = FloatArray(windowSize)
    private val rightRing = FloatArray(windowSize)
    private var ringPos = 0
    private var samplesSincePublish = 0
    private var previousVocalSpectrum: FloatArray? = null
    private var previousCenterRms = 0f

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        inputFormat = inputAudioFormat
        return inputAudioFormat
    }

    override fun isActive(): Boolean = inputFormat != AudioProcessor.AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        if (PcmTapBus.enabled) {
            runCatching { analyze(inputBuffer.duplicate()) }
        }
        val out = ByteBuffer.allocateDirect(inputBuffer.remaining()).order(ByteOrder.nativeOrder())
        out.put(inputBuffer)
        out.flip()
        outputBuffer = out
    }

    override fun queueEndOfStream() {
        ended = true
    }

    override fun getOutput(): ByteBuffer {
        val out = outputBuffer
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        return out
    }

    override fun isEnded(): Boolean = ended && outputBuffer === AudioProcessor.EMPTY_BUFFER

    override fun flush() {
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        ended = false
        previousVocalSpectrum = null
        previousCenterRms = 0f
    }

    override fun reset() {
        flush()
        inputFormat = AudioProcessor.AudioFormat.NOT_SET
        ringPos = 0
        samplesSincePublish = 0
        previousVocalSpectrum = null
        previousCenterRms = 0f
    }

    private fun analyze(buffer: ByteBuffer) {
        val channels = inputFormat.channelCount.coerceAtLeast(1)
        val encoding = inputFormat.encoding
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        val bytesPerSample = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            AndroidAudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
            AndroidAudioFormat.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            C.ENCODING_PCM_8BIT -> 1
            else -> return
        }
        val frameSize = bytesPerSample * channels
        if (frameSize <= 0) return
        val frames = buffer.remaining() / frameSize
        if (frames <= 0) return
        var peak = 0f
        for (f in 0 until frames) {
            var left = 0f
            var right = 0f
            for (ch in 0 until channels) {
                val v = when (encoding) {
                    C.ENCODING_PCM_16BIT -> buffer.short / 32768f
                    AndroidAudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                        val b0 = buffer.get().toInt() and 0xFF
                        val b1 = buffer.get().toInt() and 0xFF
                        val b2 = buffer.get().toInt()
                        ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
                    }
                    AndroidAudioFormat.ENCODING_PCM_32BIT -> buffer.int / 2147483648f
                    C.ENCODING_PCM_FLOAT -> buffer.float
                    C.ENCODING_PCM_8BIT -> ((buffer.get().toInt() and 0xFF) - 128) / 128f
                    else -> 0f
                }
                if (ch == 0) left = v
                if (ch == 1) right = v
            }
            if (channels == 1) right = left
            monoRing[ringPos] = (left + right) * 0.5f
            leftRing[ringPos] = left
            rightRing[ringPos] = right
            ringPos = (ringPos + 1) % windowSize
            val a = abs(monoRing[(ringPos + windowSize - 1) % windowSize])
            if (a > peak) peak = a
        }
        samplesSincePublish += frames
        // Visuals publish roughly every 1024 frames (~23 ms at
        // 44.1 kHz). Lyric sync only needs a feature frame about every
        // 2048 frames, so it does not force waveform work when no
        // visual layout is observing.
        val publishEvery = if (PcmTapBus.visualEnabled) windowSize else windowSize * 2
        if (samplesSincePublish < publishEvery) return
        samplesSincePublish = 0
        val mono = ordered(monoRing)
        val left = ordered(leftRing)
        val right = ordered(rightRing)
        val spec = spectrum(mono)
        if (PcmTapBus.visualEnabled) {
            PcmTapBus.publish(
                spec = spec,
                mono = mono,
                left = left,
                right = right,
                peak = peak
            )
        }
        if (PcmTapBus.lyricsSyncEnabled) {
            publishVocalFeature(spec, mono, left, right, peak)
        } else {
            previousVocalSpectrum = null
            previousCenterRms = 0f
        }
    }

    /**
     * Local vocal-activity features. Lead vocals are usually centred,
     * concentrated in the vocal band and arrive as fresh spectral
     * attacks; wide accompaniment puts more energy in the side channel.
     * This cannot identify words or separate a centred lead instrument
     * from a singer, so the lyric engine only trusts the pattern over
     * many lines, never a single frame.
     */
    private fun publishVocalFeature(
        spec: FloatArray,
        mono: FloatArray,
        left: FloatArray,
        right: FloatArray,
        peak: Float
    ) {
        val anchor = PcmTapBus.estimatedPositionMs() ?: return
        var centerSquares = 0.0
        var sideSquares = 0.0
        var crossings = 0
        for (i in mono.indices) {
            val center = mono[i].toDouble()
            val side = (left[i] - right[i]) * 0.5
            centerSquares += center * center
            sideSquares += side * side
            if (i > 0 && (mono[i - 1] < 0f) != (mono[i] < 0f)) crossings++
        }
        val centerRms = sqrt(centerSquares / mono.size).toFloat()
        val sideRms = sqrt(sideSquares / mono.size).toFloat()
        val zeroCrossingRate = crossings.toFloat() / mono.size.coerceAtLeast(1)

        // The 24 spectrum bins are log-spaced. At common sample rates
        // bins 7..17 cover roughly the main vocal range; the exact
        // edges move a little with sample rate, which is acceptable
        // for a likelihood score.
        var vocalBand = 0f
        var totalBand = 0f
        for (i in spec.indices) {
            totalBand += spec[i]
            if (i in 7..17) vocalBand += spec[i]
        }
        val vocalBandRatio = if (totalBand > 0f) vocalBand / totalBand else 0f
        val centerDominance = centerRms / (centerRms + sideRms + 0.0001f)

        fun smoothstep(value: Float, low: Float, high: Float): Float {
            val x = ((value - low) / (high - low)).coerceIn(0f, 1f)
            return x * x * (3f - 2f * x)
        }

        val energyScore = smoothstep(centerRms, 0.008f, 0.075f)
        val centerScore = smoothstep(centerDominance, 0.46f, 0.74f)
        val bandScore = smoothstep(vocalBandRatio, 0.24f, 0.62f)
        val crossingScore = when {
            zeroCrossingRate < 0.015f -> zeroCrossingRate / 0.015f * 0.55f
            zeroCrossingRate <= 0.20f -> 1f
            else -> (1f - (zeroCrossingRate - 0.20f) / 0.25f).coerceIn(0f, 1f)
        }
        val vocalScore = (
            energyScore * 0.34f +
                centerScore * 0.26f +
                bandScore * 0.28f +
                crossingScore * 0.12f
            ).coerceIn(0f, 1f) * energyScore

        val previous = previousVocalSpectrum
        var positiveFlux = 0f
        if (previous != null && previous.size == spec.size) {
            for (i in 7..17) {
                val delta = spec[i] - previous[i]
                if (delta > 0f) positiveFlux += delta
            }
        }
        val energyRise = (centerRms - previousCenterRms).coerceAtLeast(0f)
        val onsetScore = (
            smoothstep(positiveFlux, 0.08f, 0.85f) * 0.72f +
                smoothstep(energyRise, 0.004f, 0.045f) * 0.28f
            ).coerceIn(0f, 1f) * vocalScore
        previousVocalSpectrum = spec.copyOf()
        previousCenterRms = centerRms

        val frameDurationMs = if (inputFormat.sampleRate > 0) {
            windowSize * 1000L / inputFormat.sampleRate
        } else {
            23L
        }
        PcmTapBus.publishVocalFrame(
            frame = PcmVocalFrame(
                trackUri = anchor.first,
                positionMs = (anchor.second - frameDurationMs / 2L).coerceAtLeast(0L),
                vocalScore = vocalScore,
                onsetScore = onsetScore,
                energy = centerRms
            ),
            peak = peak
        )
    }

    private fun ordered(ring: FloatArray): FloatArray {
        val out = FloatArray(windowSize)
        for (i in 0 until windowSize) out[i] = ring[(ringPos + i) % windowSize]
        return out
    }

    /** 24 log-spaced magnitude bins from a Hann-windowed 1024 FFT. */
    private fun spectrum(samples: FloatArray): FloatArray {
        val n = windowSize
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        for (i in 0 until n) {
            val hann = 0.5 - 0.5 * cos(2.0 * PI * i / (n - 1))
            re[i] = samples[i] * hann
        }
        fft(re, im)
        val bins = 24
        val out = FloatArray(bins)
        val half = n / 2
        for (b in 0 until bins) {
            // Log spacing from bin 1 to half, like a music visualizer.
            val start = Math.pow(half.toDouble(), b.toDouble() / bins).toInt().coerceIn(1, half - 1)
            val end = Math.pow(half.toDouble(), (b + 1).toDouble() / bins).toInt()
                .coerceIn(start + 1, half)
            var mag = 0.0
            for (k in start until end) {
                val m = sqrt(re[k] * re[k] + im[k] * im[k])
                if (m > mag) mag = m
            }
            // Normalize: full-scale sine peaks near n/4 after Hann.
            out[b] = (mag / (n / 4.0)).toFloat().coerceIn(0f, 1f)
        }
        return out
    }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wr = cos(ang)
            val wi = sin(ang)
            var i = 0
            while (i < n) {
                var cwr = 1.0
                var cwi = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]
                    val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cwr - im[i + k + len / 2] * cwi
                    val vi = re[i + k + len / 2] * cwi + im[i + k + len / 2] * cwr
                    re[i + k] = ur + vr
                    im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr
                    im[i + k + len / 2] = ui - vi
                    val nwr = cwr * wr - cwi * wi
                    cwi = cwr * wi + cwi * wr
                    cwr = nwr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
