package app.alfaglyph.ime

/** Weights shared by taps, swipe and corrections (scores in nats: lower is better). */
object Scores {
    /** Weight of the word before: a following word with ln P above -CONTEXT_FLOOR gains CONTEXT per nat. */
    private const val CONTEXT = 1f
    private const val CONTEXT_FLOOR = 7f

    /**
     * Nats taken from the words after the last word when the two words before are known
     * and do not list them (a step down to the shorter context, as in back-off models).
     * 19/12/2026, Tatoeba (tools/dict/sentences.py): next word among the three predicted
     * 32.9 → 33.7 in 100 in Italian, 33.2 → 34.5 in English.
     */
    const val BACKOFF = 2f

    /** What the word before adds for a word it is followed by with this ln P (0 if unknown). */
    fun context(lnP: Float?): Float = if (lnP == null) 0f else CONTEXT * maxOf(0f, lnP + CONTEXT_FLOOR)
}
