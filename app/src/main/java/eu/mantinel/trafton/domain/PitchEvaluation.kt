package eu.mantinel.trafton.domain

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class PitchQuality {
    IN_TUNE,      // <= 50 cents
    SLIGHTLY_OFF, // <= 100 cents
    OUT_OF_TUNE,  // > 100 cents
    UNVOICED      // silence or missing pitch
}

data class PitchNote(
    val frequencyHz: Float,
    val midiFloat: Float,
    val nearestMidi: Int,
    val centOffset: Float,
    val amplitudeDb: Float
) {
    companion object {
        fun fromFrequency(hz: Float, db: Float): PitchNote? {
            if (hz !in 60f..1400f) return null
            val midiFloat = (69.0 + 12.0 * log2(hz / 440.0)).toFloat()
            val nearest = midiFloat.roundToInt()
            val cents = (midiFloat - nearest) * 100f
            return PitchNote(hz, midiFloat, nearest, cents, db)
        }
    }
}

data class PitchFrame(
    val timestampMs: Long,
    val referenceNote: PitchNote?,
    val vocalNote: PitchNote?,
    val octaveAlignedVocalMidi: Float?,
    val centError: Float?,
    val quality: PitchQuality,
    val frameScore: Float?
)

enum class CaptureSourceMode {
    SYSTEM_AUDIO,
    LOCAL_FILE,
    MIC_ONLY
}

data class PitchEvaluationState(
    val isRunning: Boolean = false,
    val isFinished: Boolean = false,
    val sourceMode: CaptureSourceMode = CaptureSourceMode.SYSTEM_AUDIO,
    val usingFallbackFile: Boolean = false,
    val fallbackFileName: String? = null,
    val vocalFilterEnabled: Boolean = true,
    val referenceSilentWarning: Boolean = false,
    val currentScorePercent: Int = 0,
    val finalScorePercent: Int? = null,
    val currentVocalNote: PitchNote? = null,
    val currentRefNote: PitchNote? = null,
    val currentCentError: Float? = null,
    val history: List<PitchFrame> = emptyList()
)

/**
 * Pure Kotlin YIN fundamental frequency (F0) detector with dBFS Voice Activity Detection.
 * shortcut: Monophonic YIN extracts dominant F0 on polyphonic mixes; upgrade to CREPE/RMVPE TFLite if heavy accompaniment masks lead vocals.
 */
class YinPitchDetector(
    private val sampleRate: Int = 44100,
    private val bufferSize: Int = 2048,
    private val yinThreshold: Float = 0.15f,
    private val silenceThresholdDb: Float = -42f
) {
    private val halfSize = bufferSize / 2
    private val yinBuffer = FloatArray(halfSize)
    // Vocals typically stay within 65 Hz (C2) .. 1200 Hz (D6)
    private val minTau = (sampleRate / 1200f).toInt().coerceAtLeast(2)
    private val maxTau = (sampleRate / 65f).toInt().coerceAtMost(halfSize - 1)

    fun detect(pcmBuffer: FloatArray, validLength: Int = pcmBuffer.size): PitchNote? {
        if (validLength < bufferSize) return null

        val db = calculateRmsDb(pcmBuffer, bufferSize)
        if (db < silenceThresholdDb) return null

        // 1. Difference function
        for (tau in 0 until halfSize) {
            yinBuffer[tau] = 0f
        }
        for (tau in 1..maxTau) {
            var sum = 0f
            for (i in 0 until halfSize) {
                val delta = pcmBuffer[i] - pcmBuffer[i + tau]
                sum += delta * delta
            }
            yinBuffer[tau] = sum
        }

        // 2. Cumulative mean normalized difference function (CMNDF)
        yinBuffer[0] = 1f
        var runningSum = 0f
        for (tau in 1..maxTau) {
            runningSum += yinBuffer[tau]
            yinBuffer[tau] = if (runningSum == 0f) 1f else yinBuffer[tau] * tau / runningSum
        }

        // 3. Absolute threshold
        var tauEstimate = -1
        var tau = minTau
        while (tau <= maxTau) {
            if (yinBuffer[tau] < yinThreshold) {
                while (tau + 1 <= maxTau && yinBuffer[tau + 1] < yinBuffer[tau]) {
                    tau++
                }
                tauEstimate = tau
                break
            }
            tau++
        }

        if (tauEstimate == -1) return null

        // 4. Parabolic interpolation for sub-sample precision
        val betterTau = if (tauEstimate in 1 until maxTau) {
            val s0 = yinBuffer[tauEstimate - 1]
            val s1 = yinBuffer[tauEstimate]
            val s2 = yinBuffer[tauEstimate + 1]
            val denom = 2f * (2f * s1 - s2 - s0)
            if (abs(denom) > 1e-6f) tauEstimate + (s2 - s0) / denom else tauEstimate.toFloat()
        } else {
            tauEstimate.toFloat()
        }

        if (betterTau <= 0f) return null
        val pitchHz = sampleRate / betterTau
        return PitchNote.fromFrequency(pitchHz, db)
    }

    companion object {
        fun calculateRmsDb(buffer: FloatArray, length: Int = buffer.size): Float {
            if (length <= 0) return -120f
            var sumSq = 0.0
            for (i in 0 until length) {
                val s = buffer[i].toDouble()
                sumSq += s * s
            }
            val rms = sqrt(sumSq / length)
            return if (rms < 1e-6) -120f else (20.0 * log10(rms)).toFloat()
        }

        fun shortToFloatPcm(src: ShortArray, length: Int, dst: FloatArray) {
            for (i in 0 until length) {
                dst[i] = src[i] / 32768f
            }
        }
    }
}

/**
 * Compares singer pitch against reference pitch with octave invariance (12 semitones = 1200 cents)
 * and computes running percentage match (0..100%).
 */
class PitchComparator(
    private val inTuneToleranceCents: Float = 50f,
    private val slightlyOffToleranceCents: Float = 100f,
    private val maxZeroScoreCents: Float = 200f
) {
    private var scoredFramesCount: Long = 0L
    private var cumulativeScore: Double = 0.0

    val runningScorePercent: Int
        get() = if (scoredFramesCount == 0L) 0 else (cumulativeScore / scoredFramesCount).roundToInt().coerceIn(0, 100)

    fun reset() {
        scoredFramesCount = 0L
        cumulativeScore = 0.0
    }

    fun compare(timestampMs: Long, ref: PitchNote?, vocal: PitchNote?): PitchFrame {
        if (ref == null || vocal == null) {
            return PitchFrame(
                timestampMs = timestampMs,
                referenceNote = ref,
                vocalNote = vocal,
                octaveAlignedVocalMidi = vocal?.midiFloat,
                centError = null,
                quality = PitchQuality.UNVOICED,
                frameScore = null
            )
        }

        // Octave-invariant alignment: shift singer's pitch by nearest whole octaves to match reference register
        val semitoneDiff = vocal.midiFloat - ref.midiFloat
        val octaveShift = (semitoneDiff / 12f).roundToInt() * 12f
        val alignedVocalMidi = vocal.midiFloat - octaveShift
        val centError = (alignedVocalMidi - ref.midiFloat) * 100f // always within [-600, +600]
        val absError = abs(centError)

        val quality = when {
            absError <= inTuneToleranceCents -> PitchQuality.IN_TUNE
            absError <= slightlyOffToleranceCents -> PitchQuality.SLIGHTLY_OFF
            else -> PitchQuality.OUT_OF_TUNE
        }

        // 100% within tolerance (+/- 50 cents), linearly decaying to 0% at maxZeroScoreCents (200 cents)
        val frameScore = when {
            absError <= inTuneToleranceCents -> 100f
            absError >= maxZeroScoreCents -> 0f
            else -> 100f * (1f - (absError - inTuneToleranceCents) / (maxZeroScoreCents - inTuneToleranceCents))
        }

        scoredFramesCount++
        cumulativeScore += frameScore

        return PitchFrame(
            timestampMs = timestampMs,
            referenceNote = ref,
            vocalNote = vocal,
            octaveAlignedVocalMidi = alignedVocalMidi,
            centError = centError,
            quality = quality,
            frameScore = frameScore
        )
    }
}
