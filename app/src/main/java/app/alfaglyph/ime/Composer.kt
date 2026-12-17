package app.alfaglyph.ime

/**
 * Joins keys into text while typing, for scripts that need it: Korean syllables
 * ([HangulComposer]), Vietnamese Telex ([TelexComposer]), Ethiopic syllables ([EthiopicComposer]), phone keypad letters ([MultiTapComposer]). What is being built is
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
    /** A whole key at once, for composers that need it ([MultiTapComposer]); null: letter by letter. */
    fun key(text: String): Result? = null

    companion object {
        /** The composer a layout asks for (`composer = ...` in its file), or null. */
        fun of(name: String?, words: (List<String>) -> List<String> = { emptyList() }): Composer? = when (name) {
            "hangul" -> HangulComposer()
            "telex" -> TelexComposer()
            "tamil99" -> AbugidaComposer.tamil99()
            "sinhala" -> AbugidaComposer.sinhala()
            "ethiopic" -> EthiopicComposer()
            "multitap" -> MultiTapComposer()
            "t9" -> T9Composer(words)
            else -> null
        }
    }
}
