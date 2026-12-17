package app.alfaglyph.dict

import app.alfaglyph.ime.Elision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * The real Italian dictionary and next-word table (downloaded by the build into
 * src/main/assets/dict), read as the app reads them.
 */
class DictionaryTest {

    private fun map(name: String): ByteBuffer = RandomAccessFile(File("src/main/assets/dict/$name"), "r").use {
        it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length())
    }

    private val it = Dictionary.of("it", map("it.dict"))
    private val itNext = NextWords.of(map("it.next"))

    /** A QWERTY grid, keys 100 × 150, for the decoder. */
    private val keys = object : Decoder.Keys {
        private val centers = HashMap<Char, FloatArray>().also { m ->
            listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").forEachIndexed { row, letters ->
                letters.forEachIndexed { i, c -> m[c] = floatArrayOf(50f + i * 100 + row * 50, 75f + row * 150) }
            }
        }
        override fun center(letter: Char) = centers[letter]
        override val keyWidth = 100f
        override val keyHeight = 150f
    }

    private fun taps(word: String, dx: Float = 0f) = word.map { c -> keys.center(c)!!.let { Decoder.Tap(it[0] + dx, it[1]) } }

    @Test fun fold() {
        assertEquals("perche", Dictionary.fold("Perché"))
        assertEquals("lamico", Dictionary.fold("l'amico"))
        // Greek and Cyrillic accents go like Latin ones.
        assertEquals("αλλα", Dictionary.fold("Αλλά"))
        assertEquals("еще", Dictionary.fold("ещё"))
        // In the scripts of India the marks are vowels, typed with keys of their own: they stay.
        assertEquals("मैं", Dictionary.fold("मैं"))
        assertEquals("ক্ষমা", Dictionary.fold("ক্ষমা"))
    }

    @Test fun exactTapsGiveTheWord() {
        // Forms come as the dictionary has them most ("Ciao"); the keyboard matches the case typed.
        assertEquals("ciao", Decoder(keys).decode(it, taps("ciao"), 3).first().word.lowercase())
    }

    @Test fun aSlipIsCorrected() {
        // "cuao": u for its neighbour i; "ciao" must be among the first three.
        val found = Decoder(keys).decode(it, taps("cuao"), 3).map { c -> c.word.lowercase() }
        assertTrue(found.toString(), "ciao" in found)
    }

    @Test fun twoSlipsInALongWordAreCorrected() {
        // "aprtamnto": a and r swapped, the second e left out; one slip only would miss it.
        val found = Decoder(keys).decode(it, taps("aprtamnto"), 3).map { c -> c.word.lowercase() }
        assertTrue(found.toString(), "appartamento" in found)
        assertTrue("soprattutto" in Decoder(keys).decode(it, taps("sopratutot"), 3).map { c -> c.word.lowercase() })
    }

    @Test fun slipsGrowWithLength() {
        assertEquals(1, Decoder.maxEdits(4))
        assertEquals(2, Decoder.maxEdits(5))
        assertEquals(3, Decoder.maxEdits(8))
    }

    @Test fun nextWords() {
        assertNotNull(itNext)
        val after = itNext!!.after("buona").map { w -> w.first }
        assertTrue(after.toString(), "sera" in after || "notte" in after || "giornata" in after)
        // Asked again: the same answer, from memory.
        assertEquals(after, itNext.after("buona").map { w -> w.first })
    }

    @Test fun apostrophes() {
        val e = Elision({ l -> if (l == "it") it else null }, { l -> if (l == "it") itNext else null })
        assertEquals("l'amico", e.joined(listOf("it"), "lamico", it.variants("lamico")))
        // A pronoun only before the words the texts put after it: "tel" is not "t'el".
        assertNull(e.joined(listOf("it"), "tel", it.variants("tel")))
        assertEquals("un altra" to "un'altra", e.spaced(listOf("it"), "ho visto un altra", "altra"))
        assertEquals("qual'è" to "qual è", e.spaced(listOf("it"), "qual'è", "è"))
        // "po'" only looks elided: most words after it start with a consonant.
        assertNull(e.after(itNext, "it", "po'"))
        assertNotNull(e.after(itNext, "it", "l'"))
    }
}
