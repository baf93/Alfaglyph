package app.alfaglyph.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerTest {

    /** What the editor shows after typing [keys]: the text committed and the part still composing. */
    private fun type(c: Composer, keys: String): String {
        val out = StringBuilder()
        var composing = ""
        for (k in keys) {
            val r = c.input(k)
            out.append(r.commit)
            composing = r.composing
        }
        return out.toString() + composing
    }

    @Test fun telexWords() {
        val cases = mapOf(
            "vieetj" to "việt",
            "tieengs" to "tiếng",
            "nguwowif" to "người",
            "dd" to "đ",
            "aa" to "â",
            "aw" to "ă",
            "hoaf" to "hòa",
            "ass" to "as", // the same key again takes the mark back
        )
        for ((keys, word) in cases) assertEquals(keys, word, type(TelexComposer(), keys))
    }

    @Test fun telexDeleteDropsLastKey() {
        val c = TelexComposer()
        type(c, "vieetj")
        assertEquals("viêt", c.delete()?.composing)
    }

    @Test fun hangulSyllables() {
        assertEquals("한", type(HangulComposer(), "ㅎㅏㄴ"))
        // The last consonant moves to the next syllable when a vowel follows.
        assertEquals("가가", type(HangulComposer(), "ㄱㅏㄱㅏ"))
    }

    @Test fun hangulDeleteTakesOneLetterBack() {
        val c = HangulComposer()
        type(c, "ㅎㅏㄴ")
        assertEquals("하", c.delete()?.composing)
        assertEquals("ㅎ", c.delete()?.composing)
    }
}
