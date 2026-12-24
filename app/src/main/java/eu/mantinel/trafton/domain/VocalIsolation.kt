package eu.mantinel.trafton.domain

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Abstraction for isolating lead vocals from stereo accompaniment before YIN pitch detection.
 * Default MVP implementation uses zero-latency DSP (Mid-channel extraction + 160 Hz..3400 Hz vocal band-pass).
 * Future iteration can swap in an ONNX Runtime / TFLite (Demucs / MDX-Net / RMVPE) implementation.
 */
fun interface ReferenceVocalIsolator {
    fun isolateToMono(stereoInterleaved: ShortArray, frameCount: Int, monoOut: FloatArray)
}

/**
 * Zero-latency DSP vocal isolator for stereo mixes:
 * 1. Mid-channel extraction (L + R) / 2 attenuates hard-panned guitars/synths while preserving center-panned lead vocals.
 * 2. Cascaded 2nd-order Butterworth High-Pass (160 Hz) + Low-Pass (3400 Hz) strips bass guitar, kick drum, and hi-hat transients.
 * shortcut: DSP Mid+BandPass attenuates bass/kick & side guitars; replace with ONNX Runtime vocal model for dense center-panned mixes.
 */
class DspVocalBandIsolator(
    sampleRate: Int = 44100,
    highPassHz: Float = 160f,
    lowPassHz: Float = 3400f
) : ReferenceVocalIsolator {

    private val highPass1 = BiquadFilter.highPass(sampleRate, highPassHz)
    private val highPass2 = BiquadFilter.highPass(sampleRate, highPassHz) // 24 dB/oct roll-off against bass guitar
    private val lowPass = BiquadFilter.lowPass(sampleRate, lowPassHz)

    override fun isolateToMono(stereoInterleaved: ShortArray, frameCount: Int, monoOut: FloatArray) {
        for (i in 0 until frameCount) {
            val left = stereoInterleaved[i * 2] / 32768f
            val right = stereoInterleaved[i * 2 + 1] / 32768f
            val mid = (left + right) * 0.5f
            monoOut[i] = lowPass.process(highPass2.process(highPass1.process(mid)))
        }
    }

    fun isolateMonoFloatInPlace(monoBuffer: FloatArray, length: Int = monoBuffer.size) {
        for (i in 0 until length) {
            monoBuffer[i] = lowPass.process(highPass2.process(highPass1.process(monoBuffer[i])))
        }
    }
}

class PassthroughIsolator : ReferenceVocalIsolator {
    override fun isolateToMono(stereoInterleaved: ShortArray, frameCount: Int, monoOut: FloatArray) {
        for (i in 0 until frameCount) {
            val left = stereoInterleaved[i * 2] / 32768f
            val right = stereoInterleaved[i * 2 + 1] / 32768f
            monoOut[i] = (left + right) * 0.5f
        }
    }
}

private class BiquadFilter(
    private val b0: Double,
    private val b1: Double,
    private val b2: Double,
    private val a1: Double,
    private val a2: Double
) {
    private var z1 = 0.0
    private var z2 = 0.0

    fun process(x: Float): Float {
        val inVal = x.toDouble()
        val out = b0 * inVal + z1
        z1 = b1 * inVal - a1 * out + z2
        z2 = b2 * inVal - a2 * out
        return out.toFloat()
    }

    companion object {
        private val INV_SQRT2 = 1.0 / sqrt(2.0)

        fun highPass(sampleRate: Int, cutoffHz: Float): BiquadFilter {
            val w0 = 2.0 * PI * cutoffHz / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) * 0.5 / INV_SQRT2
            val a0 = 1.0 + alpha
            return BiquadFilter(
                b0 = ((1.0 + cosW0) * 0.5) / a0,
                b1 = -(1.0 + cosW0) / a0,
                b2 = ((1.0 + cosW0) * 0.5) / a0,
                a1 = (-2.0 * cosW0) / a0,
                a2 = (1.0 - alpha) / a0
            )
        }

        fun lowPass(sampleRate: Int, cutoffHz: Float): BiquadFilter {
            val w0 = 2.0 * PI * cutoffHz / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) * 0.5 / INV_SQRT2
            val a0 = 1.0 + alpha
            return BiquadFilter(
                b0 = ((1.0 - cosW0) * 0.5) / a0,
                b1 = (1.0 - cosW0) / a0,
                b2 = ((1.0 - cosW0) * 0.5) / a0,
                a1 = (-2.0 * cosW0) / a0,
                a2 = (1.0 - alpha) / a0
            )
        }
    }
}
