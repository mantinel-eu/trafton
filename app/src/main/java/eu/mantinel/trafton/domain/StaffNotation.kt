package eu.mantinel.trafton.domain

import kotlin.math.floor

enum class StaffClef(val symbol: String, val bottomLineStep: Int) {
    // Diatonic step = octave * 7 + noteIndexInOctave (C=0, D=1, E=2, F=3, G=4, A=5, B=6)
    // Middle C (C4, MIDI 60): midiOctave = 60 / 12 = 5 -> step = 5 * 7 + 0 = 35
    // Treble clef bottom line E4 (MIDI 64): 5 * 7 + 2 = 37 (lines: E4=37, G4=39, B4=41, D5=43, F5=45)
    TREBLE("𝄞", 37),
    // Bass clef bottom line G2 (MIDI 43): 3 * 7 + 4 = 25 (lines: G2=25, B2=27, D3=29, F3=31, A3=33)
    BASS("𝄢", 25)
}

object StaffNotation {

    // Maps chromatic semitone 0..11 (C..B) to continuous diatonic offset 0.0..6.0 within one octave.
    // Natural notes sit exactly on integers (lines/spaces); sharps sit halfway (+0.5) between natural steps.
    private val SEMITONE_TO_DIATONIC = floatArrayOf(
        0.0f, // C
        0.5f, // C#
        1.0f, // D
        1.5f, // D#
        2.0f, // E
        3.0f, // F
        3.5f, // F#
        4.0f, // G
        4.5f, // G#
        5.0f, // A
        5.5f, // A#
        6.0f  // B
    )

    private val NOTE_NAMES = arrayOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")

    /**
     * Automatically selects Treble (>= C4 / MIDI 60) or Bass (< C4 / MIDI 60) clef
     * independently for a pitch track based on its average MIDI pitch.
     */
    fun selectClef(midiValues: List<Float>): StaffClef {
        if (midiValues.isEmpty()) return StaffClef.TREBLE
        return if (midiValues.average() < 59.5) StaffClef.BASS else StaffClef.TREBLE
    }

    /**
     * Converts continuous MIDI float (e.g. 69.25f) to a continuous diatonic step position
     * so curves sit accurately on staff lines (even/odd steps) and spaces, with microtonal pitch smoothly interpolated.
     */
    fun midiToDiatonicStep(midiFloat: Float): Float {
        val clamped = midiFloat.coerceIn(12f, 108f)
        val baseMidi = floor(clamped).toInt()
        val frac = clamped - baseMidi

        val step0 = integerMidiToDiatonicStep(baseMidi)
        val step1 = integerMidiToDiatonicStep(baseMidi + 1)
        return step0 + (step1 - step0) * frac
    }

    fun integerMidiToDiatonicStep(midi: Int): Float {
        val octave = midi / 12
        val semitone = ((midi % 12) + 12) % 12
        return octave * 7f + SEMITONE_TO_DIATONIC[semitone]
    }

    fun formatNoteName(midi: Int): String {
        if (midi < 0) return "--"
        val note = NOTE_NAMES[midi % 12]
        val octave = (midi / 12) - 1
        return "$note$octave"
    }
}
