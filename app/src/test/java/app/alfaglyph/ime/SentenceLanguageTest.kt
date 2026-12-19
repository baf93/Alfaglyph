package app.alfaglyph.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceLanguageTest {
    private val it = mapOf("io" to 200, "sono" to 180, "a" to 220, "casa" to 150)
    private val en = mapOf("i" to 230, "am" to 200, "a" to 240, "home" to 160)
    private fun freq(l: String, w: String): Int? = (if (l == "it") it else en)[w.lowercase()] ?: 0

    @Test fun italianSentence() {
        val p = SentenceLanguage.penalties(listOf("io", "sono", "a"), listOf("it", "en"), ::freq)
        assertEquals(0f, p["it"])
        assertTrue(p["en"]!! > 1.5f)
    }

    @Test fun sharedWordsDecideLittle() {
        val p = SentenceLanguage.penalties(listOf("a"), listOf("it", "en"), ::freq)
        assertTrue(p.values.all { it < 0.5f })
    }

    @Test fun oneLanguageOrNoWords() {
        assertTrue(SentenceLanguage.penalties(listOf("io"), listOf("it"), ::freq).isEmpty())
        assertTrue(SentenceLanguage.penalties(emptyList(), listOf("it", "en"), ::freq).isEmpty())
    }

    @Test fun wordsOfTheSentenceOnly() {
        assertEquals(listOf("I", "am"), SentenceLanguage.words("Ciao a tutti. I am "))
        assertEquals(listOf("l'amico", "amico"), SentenceLanguage.words("l'amico "))
    }

    @Test fun theSentenceBeforeCountsAtTheStart() {
        assertEquals(listOf("io", "sono", "a", "casa"), SentenceLanguage.history("io sono a casa. "))
        assertTrue(SentenceLanguage.history("io sono a casa ").isEmpty())
        val p = SentenceLanguage.penalties(emptyList(), listOf("it", "en"), ::freq, listOf("io", "sono", "a", "casa"))
        assertEquals(0f, p["it"])
        assertTrue(p["en"]!! > 0.5f)
    }
}
