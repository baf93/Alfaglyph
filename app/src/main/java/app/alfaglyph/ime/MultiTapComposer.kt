package app.alfaglyph.ime

import android.os.SystemClock

/**
 * A phone keypad: a key holds several letters ("abc") and tapping it again within
 * [PAUSE_MS] goes to the next one (a, b, c, a...). The letter being chosen is composing
 * text; another key, a pause followed by the same key, space or punctuation finishes it.
 */
class MultiTapComposer(private val now: () -> Long = SystemClock::uptimeMillis) : Composer {
    private var group: String? = null
    private var index = 0
    private var last = 0L

    override val isComposing get() = group != null

    override fun reset() { group = null }

    /** Single characters are typed as they are, and finish the letter being chosen. */
    override fun accepts(c: Char) = false

    override fun input(c: Char) = Composer.Result(c.toString(), "")

    override fun key(text: String): Composer.Result? {
        if (text.codePointCount(0, text.length) < 2) return null
        val t = now()
        val open = group
        if (open != null && open.equals(text, ignoreCase = true) && t - last < PAUSE_MS) {
            // The case of the first tap stays: a capital at the start of a sentence goes on
            // being a capital, though Shift went off after it.
            index++; last = t
            return Composer.Result("", current(open))
        }
        val finished = open?.let { current(it) }.orEmpty()
        group = text; index = 0; last = t
        return Composer.Result(finished, current(text))
    }

    private fun current(g: String): String {
        val letters = g.codePoints().toArray()
        return String(Character.toChars(letters[index % letters.size]))
    }

    /** Delete takes away the letter being chosen. */
    override fun delete(): Composer.Result? {
        if (group == null) return null
        group = null
        return Composer.Result("", "")
    }

    companion object {
        const val PAUSE_MS = 900L
    }
}
