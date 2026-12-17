package app.alfaglyph.ime

/**
 * Ethiopic syllables typed by sound, as on most Amharic keyboards: a consonant key types
 * the consonant alone (the sixth form, ስ), and a vowel key after it turns it into the
 * syllable (ስ + ኡ → ሱ). A vowel with no consonant before it stays the vowel (ኡ).
 * Consonant + ው + ኣ gives the "wa" form (ስ ው ኣ → ሷ).
 *
 * Each consonant has eight forms in a row of the Unicode block, in the order
 * ä u i a e ə o wa: so a syllable is the row's start plus the vowel's place.
 */
class EthiopicComposer : Composer {
    /** The keys of the syllable being built, to take them back one by one. */
    private val keys = StringBuilder()
    private var current = ""

    override val isComposing get() = current.isNotEmpty()
    override fun reset() { keys.setLength(0); current = "" }
    override fun accepts(c: Char) = c.code in 0x1200..0x137F && c.code !in 0x1361..0x137F

    override fun input(c: Char): Composer.Result {
        val next = keys.toString() + c
        val joined = render(next)
        if (joined != null) { keys.append(c); current = joined; return Composer.Result("", current) }
        // Consonant + ው and then not ኣ: the consonant is finished, ው goes on with this key (ስ ው ኡ → ስዉ).
        if (keys.length == 2 && keys[1] == W) {
            val done = keys[0].toString()
            keys.setLength(0); keys.append(W)
            return input(c).let { Composer.Result(done + it.commit, it.composing) }
        }
        // Does not join: what was open is finished, this key starts a new syllable.
        val done = current
        keys.setLength(0); keys.append(c); current = c.toString()
        return Composer.Result(done, current)
    }

    override fun delete(): Composer.Result? {
        if (keys.isEmpty()) return null
        keys.setLength(keys.length - 1)
        current = if (keys.isEmpty()) "" else render(keys.toString()) ?: ""
        return Composer.Result("", current)
    }

    companion object {
        private const val GLOTTAL = 0x12A0 // አ, the row the vowel keys type from
        private const val W = 'ው'

        /** Which form a vowel key gives: its place in the glottal row. */
        private fun vowel(c: Char): Int? = (c.code - GLOTTAL).takeIf { c.code in GLOTTAL..GLOTTAL + 6 && it != 5 }

        /** A consonant alone (sixth form) of an ordinary row, not of the vowels' own row. */
        private fun consonant(c: Char): Boolean {
            val cp = c.code
            return cp in 0x1200..0x135F && (cp - 0x1200) % 8 == 5 && cp / 8 != GLOTTAL / 8
        }

        /** The syllable [keys] make, or null if they do not make one. */
        fun render(keys: String): String? {
            if (keys.length == 1) return keys
            val c = keys[0]
            if (!consonant(c)) return null
            val row = c.code - 5
            if (keys.length == 2) {
                if (keys[1] == W && c != W) return "$c$W" // waiting: maybe the "wa" form
                val v = vowel(keys[1]) ?: return null
                return (row + v).toChar().toString()
            }
            if (keys.length == 3 && keys[1] == W && keys[2] == 'ኣ') return (row + 7).toChar().toString()
            return null
        }
    }
}
