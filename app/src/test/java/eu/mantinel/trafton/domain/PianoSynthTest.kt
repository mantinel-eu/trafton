package eu.mantinel.trafton.domain

import eu.mantinel.trafton.audio.PianoSynth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PianoSynthTest {
    @Test
    fun midiA4Is440Hz() {
        assertEquals(440.0, PianoSynth.midiToHz(69), 0.01)
        assertEquals(261.63, PianoSynth.midiToHz(60), 0.05)
    }

    @Test
    fun renderProducesAudibleNonClippingPcm() {
        val song = AbcParser.parse("T:Test\nM:4/4\nL:1/4\nK:C\nC D E F|\n")
        val pcm = PianoSynth.renderSongPcm(song, bpm = 120f, sampleRate = 8000)
        // 4 beats at 120 BPM = 2.0s + 0.8s tail = ~22400 samples
        assertTrue(pcm.size in 21000..24000)
        val peak = pcm.maxOf { abs(it.toInt()) }
        assertTrue("Expected audible output, got peak=$peak", peak > 3000)
        assertTrue("Expected no clipping, got peak=$peak", peak <= Short.MAX_VALUE)
    }
}
