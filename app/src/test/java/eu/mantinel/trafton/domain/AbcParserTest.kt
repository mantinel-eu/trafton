package eu.mantinel.trafton.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class AbcParserTest {
    private val abc = """
        T: Test
        M: 3/4
        L: 1/8
        K: C
        "C" G3 A G2 | E6 | c'2 z2 C,2- | C,6 |]
        w: Ti-chá noc, svä
    """.trimIndent()

    @Test
    fun parsesPitchDurationChordLyricsAndTies() {
        val s = AbcParser.parse(abc)
        assertEquals("Test", s.title)
        assertEquals(listOf(67, 69, 67, 64), s.notes.take(4).mapNotNull { it.midi })
        assertEquals(1.5f, s.notes[0].beats, 0f)
        assertEquals("C", s.notes[0].chord)
        assertEquals("Ti-", s.notes[0].lyric)
        assertEquals("chá", s.notes[1].lyric)
        assertEquals(84, s.notes[4].midi)
        assertEquals(null, s.notes[5].midi) // rest
        assertEquals(48, s.notes[6].midi)
        assertEquals(1f + 3f, s.notes[6].beats, 0f) // tied C,2- C,6
        assertEquals(12f, s.totalBeats, 0f)
        assertEquals(abc, s.rawAbc)
        assertEquals("test.abc", s.suggestedFileName())
    }

    @Test
    fun fallbackTitleAndSlugHandleDiacriticsForImportExport() {
        val noTitleAbc = """
            M: 2/4
            L: 1/8
            K: C
            C D E F | G2 G2 |]
        """.trimIndent()
        val imported = AbcParser.parse(noTitleAbc, fallbackTitle = "Kohútik jarabý.abc", isCustom = true)
        assertEquals("Kohútik jarabý", imported.title)
        assertEquals("kohutik_jaraby.abc", imported.suggestedFileName())
        assertEquals(true, imported.isCustom)
        assertEquals(noTitleAbc, imported.rawAbc)
    }
}
