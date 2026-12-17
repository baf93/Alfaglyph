package app.alfaglyph.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticeTest {
    private val start = "slide on the space bar"

    @Test fun cursor() {
        assertFalse(Practice.done(Gesture.CURSOR, start, start, start, start.length - 2))
        assertTrue(Practice.done(Gesture.CURSOR, start, start, start, 0))
        assertFalse(Practice.done(Gesture.CURSOR, start, start, "slide", 0)) // text deleted, not moved
    }

    @Test fun deleteWords() {
        assertFalse(Practice.done(Gesture.DELETE_WORDS, "", "one two", "one tw", 6)) // held delete
        assertTrue(Practice.done(Gesture.DELETE_WORDS, "", "one two three", "one ", 4))
    }

    @Test fun letters() {
        assertTrue(Practice.done(Gesture.ACCENTS, "", "", "perché", 6))
        assertFalse(Practice.done(Gesture.ACCENTS, "", "", "perche", 6))
        assertTrue(Practice.done(Gesture.QUICK_SYMBOL, "", "", "ok!", 3))
        assertFalse(Practice.done(Gesture.QUICK_SYMBOL, "", "", "ok, ok.", 7))
        assertTrue(Practice.done(Gesture.CAPS_LOCK, "", "", "the ABC", 7))
        assertFalse(Practice.done(Gesture.CAPS_LOCK, "", "", "The Ab", 6))
        assertTrue(Practice.done(Gesture.SWIPE, "", "a ", "a word ", 7))
        assertFalse(Practice.done(Gesture.SWIPE, "", "a w", "a wo", 4))
    }
}
