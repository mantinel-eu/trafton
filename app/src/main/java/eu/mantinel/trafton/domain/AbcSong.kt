package eu.mantinel.trafton.domain

import java.text.Normalizer

/** One note (or rest when [midi] is null). Beats are quarter notes. */
data class SongNote(
    val startBeat: Float,
    var beats: Float,
    val midi: Int?,
    val accidental: String = "",
    var chord: String? = null,
    var lyric: String? = null
)

data class AbcSong(
    val title: String,
    val meter: String,
    val notes: List<SongNote>,
    val bars: List<Float>,
    val totalBeats: Float,
    val lyricLines: List<String>,
    val rawAbc: String = "",
    val isCustom: Boolean = false,
    val storageFileName: String? = null
) {
    fun noteAt(beat: Float): SongNote? =
        notes.firstOrNull { beat >= it.startBeat && beat < it.startBeat + it.beats }

    fun suggestedFileName(): String {
        val ascii = Normalizer.normalize(title.ifBlank { "piesen" }, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifBlank { "piesen" }
        return "$ascii.abc"
    }
}

/** Minimal ABC parser: single voice, major keys, chords "G7", w: lyrics, ties, rests, accidentals. */
object AbcParser {
    private const val SHARPS = "FCGDAEB"
    private const val FLATS = "BEADGCF"
    private val KEY_FIFTHS = mapOf(
        "C" to 0, "G" to 1, "D" to 2, "A" to 3, "E" to 4, "B" to 5, "F#" to 6,
        "F" to -1, "Bb" to -2, "Eb" to -3, "Ab" to -4, "Db" to -5
    )
    private val SEMI = mapOf('C' to 0, 'D' to 2, 'E' to 4, 'F' to 5, 'G' to 7, 'A' to 9, 'B' to 11)

    fun parse(
        text: String,
        fallbackTitle: String = "Pieseň",
        isCustom: Boolean = false,
        storageFileName: String? = null
    ): AbcSong {
        var title = ""
        var meter = "4/4"
        var unitBeats = 0.5f // L:1/8
        val keyAcc = mutableMapOf<Char, Int>()
        val notes = mutableListOf<SongNote>()
        val bars = mutableListOf<Float>()
        val lyricLines = mutableListOf<String>()
        var pos = 0f
        var lineStart = 0
        var chord: String? = null
        var tie = false

        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("%")) continue
            if (line.length > 1 && line[1] == ':' && line[0].isLetter()) {
                val v = line.substring(2).trim()
                when (line[0]) {
                    'T' -> if (title.isEmpty()) title = v
                    'M' -> meter = v
                    'L' -> v.split("/").let { if (it.size == 2) unitBeats = 4f * it[0].trim().toFloat() / it[1].trim().toFloat() }
                    'K' -> {
                        keyAcc.clear()
                        val fifths = KEY_FIFTHS[v.split(" ")[0]] ?: 0
                        if (fifths > 0) SHARPS.take(fifths).forEach { keyAcc[it] = 1 }
                        if (fifths < 0) FLATS.take(-fifths).forEach { keyAcc[it] = -1 }
                    }
                    'w' -> {
                        lyricLines += v
                        assignLyrics(notes.subList(lineStart, notes.size), v)
                    }
                }
                continue
            }
            lineStart = notes.size
            val barAcc = mutableMapOf<String, Int>()
            var i = 0
            while (i < line.length) {
                val c = line[i]
                when {
                    c == '"' -> {
                        val end = line.indexOf('"', i + 1).let { if (it < 0) line.length else it }
                        chord = line.substring(i + 1, end)
                        i = end + 1
                    }
                    c == '|' || c == ']' || c == ':' -> {
                        if (bars.lastOrNull() != pos && pos > 0f) bars += pos
                        barAcc.clear(); i++
                    }
                    c in "^_=" || c in 'A'..'G' || c in 'a'..'g' || c == 'z' || c == 'x' -> {
                        var acc: Int? = null
                        var accText = ""
                        while (i < line.length && line[i] in "^_=") {
                            when (line[i]) {
                                '^' -> { acc = (acc ?: 0) + 1; accText += "♯" }
                                '_' -> { acc = (acc ?: 0) - 1; accText += "♭" }
                                else -> { acc = 0; accText = "♮" }
                            }
                            i++
                        }
                        val letter = line.getOrNull(i) ?: break
                        i++
                        var octave = 0
                        while (i < line.length && (line[i] == '\'' || line[i] == ',')) {
                            octave += if (line[i] == '\'') 1 else -1; i++
                        }
                        var num = 0
                        while (i < line.length && line[i].isDigit()) { num = num * 10 + (line[i] - '0'); i++ }
                        var den = 1
                        if (i < line.length && line[i] == '/') {
                            i++
                            var d = 0
                            while (i < line.length && line[i].isDigit()) { d = d * 10 + (line[i] - '0'); i++ }
                            den = if (d == 0) 2 else d
                        }
                        val beats = unitBeats * (if (num == 0) 1 else num) / den
                        val isRest = letter == 'z' || letter == 'x'
                        val up = letter.uppercaseChar()
                        val midi = if (isRest) null else {
                            val key = "$up$octave${letter.isLowerCase()}"
                            val a = acc?.also { barAcc[key] = it } ?: barAcc[key] ?: keyAcc[up] ?: 0
                            (if (letter.isLowerCase()) 72 else 60) + SEMI.getValue(up) + a + 12 * octave
                        }
                        val prev = notes.lastOrNull()
                        if (tie && prev != null && prev.midi == midi && midi != null) {
                            prev.beats += beats
                        } else {
                            notes += SongNote(pos, beats, midi, if (acc != null) accText else "", chord)
                        }
                        chord = null
                        pos += beats
                        tie = i < line.length && line[i] == '-'
                        if (tie) i++
                    }
                    else -> i++
                }
            }
        }
        val resolvedTitle = title.ifBlank { fallbackTitle.removeSuffix(".abc").ifBlank { "Pieseň" } }
        return AbcSong(
            title = resolvedTitle,
            meter = meter,
            notes = notes,
            bars = bars.filter { it < pos },
            totalBeats = pos,
            lyricLines = lyricLines,
            rawAbc = text,
            isCustom = isCustom,
            storageFileName = storageFileName
        )
    }

    private fun assignLyrics(lineNotes: List<SongNote>, lyric: String) {
        val targets = lineNotes.filter { it.midi != null }.iterator()
        val syllables = lyric.split(Regex("\\s+")).flatMap { it.split(Regex("(?<=-)")) }
        for (s in syllables) {
            if (s.isEmpty() || s == "|") continue
            if (!targets.hasNext()) return
            val n = targets.next()
            if (s != "*" && s != "_") n.lyric = s
        }
    }
}
