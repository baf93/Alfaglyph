package app.alfaglyph.ime

/** Weights shared by taps, swipe and corrections (scores in nats: lower is better). */
object Scores {
    /** Weight of the word before: a following word with ln P above -CONTEXT_FLOOR gains CONTEXT per nat. */
    private const val CONTEXT = 1f
    private const val CONTEXT_FLOOR = 7f

    /** What the word before adds for a word it is followed by with this ln P (0 if unknown). */
    fun context(lnP: Float?): Float = if (lnP == null) 0f else CONTEXT * maxOf(0f, lnP + CONTEXT_FLOOR)
}
