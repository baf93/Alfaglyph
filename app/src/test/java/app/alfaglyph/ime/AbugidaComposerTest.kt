package app.alfaglyph.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class AbugidaComposerTest {
    private fun type(c: Composer, keys: String): String {
        var out = ""
        for (k in keys) out = c.input(k).composing
        return out
    }

    @Test fun tamil99VowelSigns() {
        assertEquals("கா", type(AbugidaComposer.tamil99(), "கஆ"))
        assertEquals("கை", type(AbugidaComposer.tamil99(), "கஐ"))
        assertEquals("அம்மா", type(AbugidaComposer.tamil99(), "அமமஆ"))
    }

    @Test fun tamil99Pairs() {
        assertEquals("பந்து", type(AbugidaComposer.tamil99(), "பநதஉ"))
        assertEquals("தங்கம்", type(AbugidaComposer.tamil99(), "தஙகம்"))
        // Two different consonants that are no pair stay as typed.
        assertEquals("கட", type(AbugidaComposer.tamil99(), "கட"))
    }

    @Test fun tamil99Delete() {
        val c = AbugidaComposer.tamil99()
        type(c, "கக")
        assertEquals("க", c.delete()!!.composing)
    }

    @Test fun sinhalaPhonetic() {
        assertEquals("ක", type(AbugidaComposer.sinhala(), "කඅ"))
        assertEquals("කා", type(AbugidaComposer.sinhala(), "කආ"))
        assertEquals("මම", type(AbugidaComposer.sinhala(), "මඅමඅ"))
        assertEquals("ලංකා", type(AbugidaComposer.sinhala(), "ලඅංකආ"))
        assertEquals("ක්", type(AbugidaComposer.sinhala(), "ක්"))
    }
}
