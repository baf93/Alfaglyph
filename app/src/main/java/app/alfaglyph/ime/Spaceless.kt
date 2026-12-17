package app.alfaglyph.ime

import android.icu.text.BreakIterator

/**
 * Scripts written without spaces between words: Thai, Lao, Burmese, Khmer. Where a word
 * starts is found by ICU's word breaks (Android's own, with its dictionaries for these
 * scripts), so suggestions can work on the word being typed and not the whole phrase.
 */
object Spaceless {
    fun isSpaceless(c: Char) = c in '฀'..'໿' || c in 'က'..'႟' || c in 'ក'..'៿'

    /** True when [text] ends in one of these scripts. */
    fun endsSpaceless(text: CharSequence) = text.isNotEmpty() && isSpaceless(text[text.length - 1])

    /** Where each word of [run] starts, in order; [run] is letters of one of these scripts. */
    fun starts(run: String): List<Int> {
        val b = BreakIterator.getWordInstance()
        b.setText(run)
        val out = ArrayList<Int>()
        var at = b.first()
        while (at != BreakIterator.DONE && at < run.length) { out += at; at = b.next() }
        return out.ifEmpty { listOf(0) }
    }

    /**
     * The word being typed at the end of [run]: the longest of the last few pieces ICU sees
     * that [known] still takes as the start of a word (a word half typed may look like two
     * short ones to ICU), else the last piece.
     */
    fun current(run: String, known: (String) -> Boolean): String {
        val s = starts(run)
        for (i in maxOf(0, s.size - PIECES) until s.size) {
            val tail = run.substring(s[i])
            if (known(tail)) return tail
        }
        return run.substring(s.last())
    }

    /** The last two words of [run]: (the one before the last, the last). */
    fun lastTwo(run: String): Pair<String?, String> {
        val s = starts(run)
        val last = run.substring(s.last())
        val before = if (s.size >= 2) run.substring(s[s.size - 2], s.last()) else null
        return before to last
    }

    private const val PIECES = 3
}
