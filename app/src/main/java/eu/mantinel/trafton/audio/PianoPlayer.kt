package eu.mantinel.trafton.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import eu.mantinel.trafton.domain.AbcSong
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Pure-Kotlin piano-like synthesizer + AudioTrack player for [AbcSong] melodies.
 */
object PianoSynth {
    const val DEFAULT_SAMPLE_RATE = 22050

    fun midiToHz(midi: Int): Double = 440.0 * 2.0.pow((midi - 69) / 12.0)

    /** Renders [song] melody as 16-bit mono PCM with harmonic piano decay. */
    fun renderSongPcm(
        song: AbcSong,
        bpm: Float,
        sampleRate: Int = DEFAULT_SAMPLE_RATE
    ): ShortArray {
        if (song.notes.isEmpty() || song.totalBeats <= 0f || bpm <= 0f) return ShortArray(0)
        val secPerBeat = 60.0 / bpm
        val tailSec = 0.8
        val totalSamples = ((song.totalBeats * secPerBeat + tailSec) * sampleRate).toInt().coerceAtLeast(1)
        val mix = FloatArray(totalSamples)

        // Piano harmonic weights + per-harmonic decay multipliers
        val harmonics = doubleArrayOf(1.0, 0.48, 0.24, 0.12, 0.06, 0.03)
        val harmonicDecay = doubleArrayOf(1.0, 1.55, 2.2, 3.0, 4.0, 5.2)
        val inharmonicity = 0.0004

        for (note in song.notes) {
            val midi = note.midi ?: continue
            val freq = midiToHz(midi)
            val startIdx = (note.startBeat * secPerBeat * sampleRate).toInt().coerceIn(0, totalSamples - 1)
            val durSec = (note.beats * secPerBeat).coerceAtLeast(0.05)
            // Let note ring slightly past its nominal end like a damped piano string
            val renderSec = durSec + 0.35
            val noteSamples = min((renderSec * sampleRate).toInt(), totalSamples - startIdx)
            val attackSec = 0.008
            val baseDecay = (1.6 + (60 - midi) * 0.025).coerceIn(0.9, 2.6)

            for (i in 0 until noteSamples) {
                val t = i.toDouble() / sampleRate
                val attack = if (t < attackSec) t / attackSec else 1.0
                val release = if (t > durSec) exp(-(t - durSec) * 9.0) else 1.0
                var sample = 0.0
                for (h in harmonics.indices) {
                    val n = h + 1
                    val fh = freq * n * kotlin.math.sqrt(1.0 + inharmonicity * n * n)
                    if (fh >= sampleRate * 0.45) break
                    val env = exp(-t * (harmonicDecay[h] / baseDecay) * 2.2)
                    sample += harmonics[h] * env * sin(2.0 * PI * fh * t)
                }
                // Subtle hammer transient on the first ~15ms
                val hammer = if (t < 0.015) sin(2.0 * PI * (freq * 4.5) * t) * exp(-t * 280.0) * 0.12 else 0.0
                mix[startIdx + i] += ((sample * 0.32 + hammer) * attack * release).toFloat()
            }
        }

        return ShortArray(totalSamples) { idx ->
            val shaped = tanh(mix[idx].toDouble() * 1.15)
            (shaped * 30000.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }
}

class PianoPlayer {
    private var track: AudioTrack? = null

    fun playPcm(pcm: ShortArray) {
        stop()
        if (pcm.isEmpty()) return
        val byteLen = pcm.size * 2
        val audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(PianoSynth.DEFAULT_SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(byteLen)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        audioTrack.write(pcm, 0, pcm.size)
        audioTrack.play()
        track = audioTrack
    }

    fun stop() {
        track?.let { t ->
            runCatching {
                if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop()
                t.release()
            }
        }
        track = null
    }
}
