package app.alfaglyph.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test fun hangulOpenEnding() {
        assertEquals("하ㄴ", HangulComposer.openEnding("한"))
        assertEquals("달ㄱ", HangulComposer.openEnding("닭"))
        assertEquals(null, HangulComposer.openEnding("하"))
        assertEquals(null, HangulComposer.openEnding("abc"))
    }

    @Test fun hangulLetterAloneFoldsAsSyllableStart() {
        assertTrue(app.alfaglyph.dict.Dictionary.fold("하나").startsWith(app.alfaglyph.dict.Dictionary.fold("하ㄴ")))
        assertTrue(app.alfaglyph.dict.Dictionary.fold("한국").startsWith(app.alfaglyph.dict.Dictionary.fold("한ㄱ")))
        assertTrue(app.alfaglyph.dict.Dictionary.fold("가").startsWith(app.alfaglyph.dict.Dictionary.fold("ㄱ")))
    }

    @Test
    fun ethiopicSyllablesBySound() {
        assertEquals("ሰላም", type(EthiopicComposer(), "ስአልኣም"))   // s ä l a m
        assertEquals("ሱ", type(EthiopicComposer(), "ስኡ"))
        assertEquals("ኡ", type(EthiopicComposer(), "ኡ"))           // a vowel alone stays
        assertEquals("ሷ", type(EthiopicComposer(), "ስውኣ"))         // the "wa" form
        assertEquals("ስዉ", type(EthiopicComposer(), "ስውኡ"))
        assertEquals("ኢትዮጵያ", type(EthiopicComposer(), "ኢትይኦጵይኣ"))
    }

    @Test
    fun ethiopicDeleteTakesBackTheVowel() {
        val c = EthiopicComposer()
        c.input('ስ'); c.input('ኡ')
        assertEquals("ስ", c.delete()!!.composing)
        assertEquals("", c.delete()!!.composing)
    }

    @Test fun multiTapCyclesLetters() {
        var t = 0L
        val c = MultiTapComposer { t }
        fun tap(k: String, after: Long = 100): Pair<String, String> { t += after; val r = c.key(k)!!; return r.commit to r.composing }
        assertEquals("" to "a", tap("abc"))
        assertEquals("" to "b", tap("abc"))
        assertEquals("" to "c", tap("abc"))
        assertEquals("" to "a", tap("abc"))            // round again
        assertEquals("a" to "d", tap("def"))           // another key finishes the letter
        assertEquals("d" to "d", tap("def", 2000))     // after a pause, the same key starts anew
        assertEquals("d" to "G", tap("GHI"))           // Shift on for the first tap...
        assertEquals("" to "H", tap("ghi"))            // ...and the letter stays a capital
        assertNull(c.key("x"))                          // one letter: typed as it is
        assertEquals("" to "", c.delete()!!.let { it.commit to it.composing })
        assertNull(c.delete())
    }

    @Test fun t9SpellsTheMostFrequentWord() {
        val words = listOf("good", "home", "gone", "go", "in")
        val c = T9Composer { keys ->
            words.filter { w -> w.length >= keys.size && keys.indices.all { w[it] in keys[it] } }
        }
        fun tap(k: String) = c.key(k)!!.composing
        assertEquals("g", tap("ghi"))        // "go" starts so: the typed part shows
        assertEquals("go", tap("mno"))
        assertEquals("goo", tap("mno"))      // "good"
        assertEquals("good", tap("def"))
        assertEquals(listOf("good", "home", "gone"), c.candidates)
        assertEquals("goo", c.delete()!!.composing)
        assertNull(c.key("."))                // punctuation: typed as it is
    }
}
