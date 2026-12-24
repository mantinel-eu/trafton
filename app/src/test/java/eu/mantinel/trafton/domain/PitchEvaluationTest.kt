package eu.mantinel.trafton.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

class PitchEvaluationTest {

    private fun sineWave(freqHz: Float, sampleRate: Int = 44100, size: Int = 2048, amp: Float = 0.5f): FloatArray {
        return FloatArray(size) { i ->
            (amp * sin(2.0 * PI * freqHz * i / sampleRate)).toFloat()
        }
    }

    @Test
    fun `YIN detects 440 Hz A4 accurately and filters silence`() {
        val detector = YinPitchDetector(sampleRate = 44100, bufferSize = 2048)

        val silence = sineWave(440f, amp = 0.0005f) // ~ -66 dBFS
        assertNull(detector.detect(silence))

        val a4 = detector.detect(sineWave(440f))
        assertNotNull(a4)
        assertEquals(440f, a4!!.frequencyHz, 1.5f)
        assertEquals(69, a4.nearestMidi)
        assertEquals(0f, a4.centOffset, 5f)
    }

    @Test
    fun `PitchComparator handles octave shift and cent tolerances`() {
        val comparator = PitchComparator()
        val refA4 = PitchNote.fromFrequency(440f, -12f)!!     // MIDI 69 (female register)
        val vocalA3 = PitchNote.fromFrequency(220f, -12f)!!   // MIDI 57 (male 1 octave below)

        val frameExactOctave = comparator.compare(100L, refA4, vocalA3)
        assertEquals(PitchQuality.IN_TUNE, frameExactOctave.quality)
        assertEquals(0f, frameExactOctave.centError!!, 0.5f)
        assertEquals(100, comparator.runningScorePercent)

        // +75 cents sharp above A3 -> SLIGHTLY_OFF
        val sharpFreq = (220.0 * 2.0.pow(75.0 / 1200.0)).toFloat()
        val vocalSharp = PitchNote.fromFrequency(sharpFreq, -12f)!!
        val frameSlightlyOff = comparator.compare(200L, refA4, vocalSharp)
        assertEquals(PitchQuality.SLIGHTLY_OFF, frameSlightlyOff.quality)
        assertTrue(frameSlightlyOff.frameScore!! in 80f..85f)

        // +250 cents off -> OUT_OF_TUNE (0% frame score)
        val flatFreq = (220.0 * 2.0.pow(250.0 / 1200.0)).toFloat()
        val vocalOut = PitchNote.fromFrequency(flatFreq, -12f)!!
        val frameOut = comparator.compare(300L, refA4, vocalOut)
        assertEquals(PitchQuality.OUT_OF_TUNE, frameOut.quality)
        assertEquals(0f, frameOut.frameScore!!, 0.01f)
    }

    @Test
    fun `DspVocalBandIsolator recovers 440 Hz center vocal over loud 75 Hz bass guitar`() {
        val sampleRate = 44100
        val frames = 4096 // 2048 warm-up + 2048 measurement frame
        val stereoShorts = ShortArray(frames * 2)

        // Loud 75 Hz bass (amp 0.65) + quieter 440 Hz center vocal (amp 0.25) + out-of-phase 220 Hz side guitar
        for (i in 0 until frames) {
            val bass = 0.65 * sin(2.0 * PI * 75.0 * i / sampleRate)
            val vocal = 0.25 * sin(2.0 * PI * 440.0 * i / sampleRate)
            val sideGuitar = 0.30 * sin(2.0 * PI * 220.0 * i / sampleRate)
            val left = (bass + vocal + sideGuitar).coerceIn(-0.99, 0.99)
            val right = (bass + vocal - sideGuitar).coerceIn(-0.99, 0.99)
            stereoShorts[i * 2] = (left * 32767).toInt().toShort()
            stereoShorts[i * 2 + 1] = (right * 32767).toInt().toShort()
        }

        val isolator = DspVocalBandIsolator(sampleRate = sampleRate)
        val detector = YinPitchDetector(sampleRate = sampleRate, bufferSize = 2048)

        // Warm up biquad state on first 2048 frames, detect on second 2048 frames
        val monoWarmup = FloatArray(2048)
        val monoEval = FloatArray(2048)
        isolator.isolateToMono(stereoShorts.copyOfRange(0, 4096), 2048, monoWarmup)
        isolator.isolateToMono(stereoShorts.copyOfRange(4096, 8192), 2048, monoEval)

        val detected = detector.detect(monoEval)
        assertNotNull(detected)
        assertEquals(440f, detected!!.frequencyHz, 3.0f)
        assertEquals(69, detected.nearestMidi)
    }

    @Test
    fun `StaffNotation maps treble and bass clef lines accurately and selects clef independently`() {
        // Treble clef bottom line E4 (MIDI 64) = step 37, top line F5 (MIDI 77) = step 45, Middle C4 (MIDI 60) = ledger 35
        assertEquals(35f, StaffNotation.midiToDiatonicStep(60f), 0.001f)
        assertEquals(37f, StaffNotation.midiToDiatonicStep(64f), 0.001f)
        assertEquals(45f, StaffNotation.midiToDiatonicStep(77f), 0.001f)
        // F#4 (MIDI 66) sits halfway (+0.5) between F4 (38) and G4 (39)
        assertEquals(38.5f, StaffNotation.midiToDiatonicStep(66f), 0.001f)

        // Bass clef bottom line G2 (MIDI 43) = step 25, top line A3 (MIDI 57) = step 33
        assertEquals(25f, StaffNotation.midiToDiatonicStep(43f), 0.001f)
        assertEquals(33f, StaffNotation.midiToDiatonicStep(57f), 0.001f)

        assertEquals(StaffClef.BASS, StaffNotation.selectClef(listOf(48f, 52f, 55f)))
        assertEquals(StaffClef.TREBLE, StaffNotation.selectClef(listOf(64f, 67f, 72f)))
        assertEquals("F♯4", StaffNotation.formatNoteName(66))
    }
}
