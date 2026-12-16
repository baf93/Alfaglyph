package app.alfaglyph.ime

/**
 * Joins keys into text while typing, for scripts that need it: Korean syllables
 * ([HangulComposer]), Vietnamese Telex ([TelexComposer]). What is being built is
 * "composing" text in the editor; [input] says what is finished and what is still open.
 */
interface Composer {
    class Result(val commit: String, val composing: String)

    val isComposing: Boolean
    fun reset()
    /** True for the keys this composer handles; any other key finishes what is open. */
    fun accepts(c: Char): Boolean
    fun input(c: Char): Result
    /** Takes back the last key; null when there was nothing to take back. */
    fun delete(): Result?

    companion object {
        /** The composer a layout asks for (`composer = ...` in its file), or null. */
        fun of(name: String?): Composer? = when (name) {
            "hangul" -> HangulComposer()
            "telex" -> TelexComposer()
            else -> null
        }
    }
}
