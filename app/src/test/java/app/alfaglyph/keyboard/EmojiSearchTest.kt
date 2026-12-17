package app.alfaglyph.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EmojiSearchTest {
    private val dir = File("src/main/assets/emoji/keywords")
    private val search = EmojiSearch { lang -> File(dir, "$lang.txt").takeIf { it.exists() }?.readLines() }

    @Test fun exactNameComesFirst() {
        assertEquals("🍕", search.search("pizza", listOf("it")).first())
    }

    @Test fun accentsAndCaseDoNotMatter() {
        assertTrue("☕" in search.search("CAFFE", listOf("it")))
    }

    @Test fun severalLanguagesTogether() {
        val found = search.search("gatto", listOf("en", "it"))
        assertTrue(found.isNotEmpty() && found.first() in setOf("🐈", "🐱"))
        assertTrue(search.search("cat", listOf("en", "it")).isNotEmpty())
    }

    @Test fun prefixAndWords() {
        assertTrue("❤️" in search.search("cuor", listOf("it")) || "❤" in search.search("cuor", listOf("it")))
        assertTrue(search.search("", listOf("it")).isEmpty())
        assertTrue(search.search("zzqqx", listOf("it")).isEmpty())
    }
}
