package app.alfaglyph.ime

/**
 * Scripts where a consonant carries a vowel (an abugida), typed with keys for whole
 * consonants and whole vowels: the word is put together as it is typed.
 *   a vowel after a consonant becomes its sign (க + ஆ → கா, ක + ආ → කා);
 *   [inherent], the vowel a consonant already has, is taken in (ක + අ → ක);
 *   [doubled]: the same consonant twice takes a virama on the first (க + க → க்க),
 *   and so do the [pairs] (ங்க ஞ்ச ண்ட ந்த ம்ப ன்ற).
 * The word is rebuilt from the keys at every key, so delete just drops the last key.
 */
class AbugidaComposer(
    private val block: CharRange,
    private val consonants: CharRange,
    private val signs: Map<Char, Char>,
    private val virama: Char,
    private val inherent: Char? = null,
    private val doubled: Boolean = false,
    private val pairs: Set<String> = emptySet(),
) : Composer {
    private val keys = StringBuilder()

    override val isComposing get() = keys.isNotEmpty()
    override fun reset() { keys.setLength(0) }
    override fun accepts(c: Char) = c in block

    override fun input(c: Char): Composer.Result {
        keys.append(c)
        return Composer.Result("", render(keys))
    }

    override fun delete(): Composer.Result? {
        if (keys.isEmpty()) return null
        keys.setLength(keys.length - 1)
        return Composer.Result("", render(keys))
    }

    private fun isConsonant(c: Char) = c in consonants && c !in signs.keys && c != inherent

    fun render(keys: CharSequence): String {
        val out = StringBuilder()
        var lastKey = ' '
        for (k in keys) {
            // A consonant still open: nothing after it yet (no sign, no virama), and typed as one.
            val last = out.lastOrNull()
            val open = last != null && isConsonant(last) && lastKey == last
            when {
                open && k == inherent -> {}
                open && k in signs -> out.append(signs.getValue(k))
                open && doubled && isConsonant(k) && (k == last || "$last$k" in pairs) -> out.append(virama).append(k)
                else -> out.append(k)
            }
            lastKey = k
        }
        return out.toString()
    }

    companion object {
        /**
         * Tamil99, the Tamil Nadu standard: vowel signs, the same consonant twice and the
         * nasal + stop pairs take a pulli by themselves.
         */
        fun tamil99() = AbugidaComposer(
            block = '஀'..'௿', consonants = 'க'..'ஹ', virama = '்', doubled = true,
            signs = mapOf(
                'ஆ' to 'ா', 'இ' to 'ி', 'ஈ' to 'ீ', 'உ' to 'ு', 'ஊ' to 'ூ', 'எ' to 'ெ',
                'ஏ' to 'ே', 'ஐ' to 'ை', 'ஒ' to 'ொ', 'ஓ' to 'ோ', 'ஔ' to 'ௌ',
            ),
            pairs = setOf("ஙக", "ஞச", "ணட", "நத", "மப", "னற"),
        )

        /** Sinhala phonetic keys: k a → ක, k A → කා, k i → කි; the hal key (්) is typed. */
        fun sinhala() = AbugidaComposer(
            block = '඀'..'෿', consonants = 'ක'..'ෆ', virama = '්', inherent = 'අ',
            signs = mapOf(
                'ආ' to 'ා', 'ඇ' to 'ැ', 'ඈ' to 'ෑ', 'ඉ' to 'ි', 'ඊ' to 'ී', 'උ' to 'ු', 'ඌ' to 'ූ',
                'ඍ' to 'ෘ', 'ඎ' to 'ෲ', 'එ' to 'ෙ', 'ඒ' to 'ේ', 'ඓ' to 'ෛ', 'ඔ' to 'ො', 'ඕ' to 'ෝ', 'ඖ' to 'ෞ',
            ),
        )
    }
}
