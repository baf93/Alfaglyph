package app.alfaglyph.ime

/**
 * Builds Korean syllables from the letters (jamo) of the two-set keyboard while you
 * type: ㅎ ㅏ ㄴ gives 한, and a vowel after a final consonant moves that consonant to
 * the next syllable (한 + ㅏ → 하나). The syllable being built is "composing" text in
 * the editor; [input] says what is finished and what is still being built.
 *
 * Unicode: syllable = 0xAC00 + (initial * 21 + vowel) * 28 + final.
 */
class HangulComposer : Composer {

    private var cho = -1   // initial consonant, index in CHO
    private var jung = -1  // vowel, index in JUNG
    private var jong = 0   // final consonant, index in JONG (0: none)

    /** The letters of the syllable being built, to undo them one by one. */
    private val strokes = ArrayList<Char>()

    override val isComposing get() = strokes.isNotEmpty()

    override fun reset() { cho = -1; jung = -1; jong = 0; strokes.clear() }

    /** True for the letters this composer handles. */
    override fun accepts(c: Char) = c != ' ' && (c in CHO_C || c in JUNG_C || c in JONG_C)

    override fun input(c: Char): Composer.Result {
        val done = apply(c)
        strokes += c
        return Composer.Result(done, current())
    }

    /** Takes back the last letter; false when there was nothing to take back. */
    override fun delete(): Composer.Result? {
        if (strokes.isEmpty()) return null
        strokes.removeAt(strokes.size - 1)
        val again = ArrayList(strokes)
        cho = -1; jung = -1; jong = 0; strokes.clear()
        for (s in again) { apply(s); strokes += s }
        return Composer.Result("", current())
    }

    /** Ends the syllable: returns it as finished text. */
    fun finish(): String { val s = current(); reset(); return s }

    /** Applies one letter; returns the text finished by it ("" if none). */
    private fun apply(c: Char): String {
        val vowel = JUNG_C.indexOf(c)
        if (vowel >= 0) {
            when {
                jung < 0 -> { jung = vowel; return "" } // after an initial, or alone
                jong == 0 -> {
                    val both = VOWEL_PAIRS["${JUNG_C[jung]}$c"]
                    if (both != null) { jung = JUNG_C.indexOf(both); return "" }
                    val done = current(); start(); jung = vowel; return done
                }
                else -> {
                    // The final consonant (or the second half of a double one) starts the next syllable.
                    val final = JONG_C[jong]
                    val split = FINAL_SPLIT[final]
                    val moved = split?.second ?: final
                    jong = if (split != null) JONG_C.indexOf(split.first) else 0
                    val done = current()
                    start()
                    cho = CHO_C.indexOf(moved); jung = vowel
                    strokes += moved
                    return done
                }
            }
        }
        // A consonant.
        when {
            cho < 0 && jung < 0 -> { cho = CHO_C.indexOf(c); return "" }
            jung < 0 -> { val done = current(); start(); cho = CHO_C.indexOf(c); return done }
            cho < 0 -> { val done = current(); start(); cho = CHO_C.indexOf(c); return done }
            jong == 0 -> {
                val f = JONG_C.indexOf(c)
                if (f > 0) { jong = f; return "" }
                val done = current(); start(); cho = CHO_C.indexOf(c); return done
            }
            else -> {
                val both = FINAL_PAIRS["${JONG_C[jong]}$c"]
                if (both != null) { jong = JONG_C.indexOf(both); return "" }
                val done = current(); start(); cho = CHO_C.indexOf(c); return done
            }
        }
    }

    private fun start() { cho = -1; jung = -1; jong = 0; strokes.clear() }

    private fun current(): String = when {
        cho >= 0 && jung >= 0 -> (0xAC00 + (cho * 21 + jung) * 28 + jong).toChar().toString()
        cho >= 0 -> CHO_C[cho].toString()
        jung >= 0 -> JUNG_C[jung].toString()
        else -> ""
    }

    companion object {
        private const val CHO_C = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
        private const val JUNG_C = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
        private const val JONG_C = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"

        /**
         * The other way to read the end of a word being typed: its last final consonant may
         * still become the first of the next syllable (한 → 하ㄴ, the start of 하나; 닭 → 달ㄱ).
         * Null when the word does not end in a syllable with a final.
         */
        fun openEnding(word: String): String? {
            val s = word.lastOrNull() ?: return null
            val code = s.code - 0xAC00
            if (code !in 0 until 11172) return null
            val jong = code % 28
            if (jong == 0) return null
            val f = JONG_C[jong]
            val split = DOUBLE_FINALS[f]
            val keep = if (split != null) JONG_C.indexOf(split[0]) else 0
            val moved = split?.get(1) ?: f
            return word.dropLast(1) + (s.code - jong + keep).toChar() + moved
        }

        private val DOUBLE_FINALS = mapOf(
            'ㄳ' to "ㄱㅅ", 'ㄵ' to "ㄴㅈ", 'ㄶ' to "ㄴㅎ", 'ㄺ' to "ㄹㄱ", 'ㄻ' to "ㄹㅁ", 'ㄼ' to "ㄹㅂ",
            'ㄽ' to "ㄹㅅ", 'ㄾ' to "ㄹㅌ", 'ㄿ' to "ㄹㅍ", 'ㅀ' to "ㄹㅎ", 'ㅄ' to "ㅂㅅ",
        )

        private val VOWEL_PAIRS = mapOf(
            "ㅗㅏ" to 'ㅘ', "ㅗㅐ" to 'ㅙ', "ㅗㅣ" to 'ㅚ',
            "ㅜㅓ" to 'ㅝ', "ㅜㅔ" to 'ㅞ', "ㅜㅣ" to 'ㅟ', "ㅡㅣ" to 'ㅢ',
        )
        private val FINAL_PAIRS = mapOf(
            "ㄱㅅ" to 'ㄳ', "ㄴㅈ" to 'ㄵ', "ㄴㅎ" to 'ㄶ', "ㄹㄱ" to 'ㄺ', "ㄹㅁ" to 'ㄻ', "ㄹㅂ" to 'ㄼ',
            "ㄹㅅ" to 'ㄽ', "ㄹㅌ" to 'ㄾ', "ㄹㅍ" to 'ㄿ', "ㄹㅎ" to 'ㅀ', "ㅂㅅ" to 'ㅄ',
        )
        private val FINAL_SPLIT = FINAL_PAIRS.entries.associate { (k, v) -> v to (k[0] to k[1]) }
    }
}
