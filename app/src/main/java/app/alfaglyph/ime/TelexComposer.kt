package app.alfaglyph.ime

/**
 * Vietnamese Telex: plain letters typed become Vietnamese ones while the word is open.
 *   aa → â, ee → ê, oo → ô, dd → đ, aw → ă, ow → ơ, uw → ư, uow → ươ, w alone → ư
 *   tones after the letters: s sắc, f huyền, r hỏi, x ngã, j nặng, z none
 *   ("vieetj" → việt, "tieengs" → tiếng, "nguwowif" → người)
 * The same key again takes it back and types the letter ("ass" → "as"). The tone goes
 * on the vowel with a mark (ơ in ươ), else the only vowel, else the last one before a
 * final consonant, else the first of two ("hòa", "mùa") or the middle of three.
 * The word is rebuilt from the keys at every key, so delete just drops the last key.
 */
class TelexComposer : Composer {
    private val keys = StringBuilder()

    override val isComposing get() = keys.isNotEmpty()
    override fun reset() { keys.setLength(0) }
    override fun accepts(c: Char) = c.isLetter()

    override fun input(c: Char): Composer.Result {
        keys.append(c)
        return Composer.Result("", render(keys))
    }

    override fun delete(): Composer.Result? {
        if (keys.isEmpty()) return null
        keys.setLength(keys.length - 1)
        return Composer.Result("", render(keys))
    }

    companion object {
        private const val TONE_KEYS = "zsfrxj" // index = tone
        private val TONES = mapOf(
            'a' to "aáàảãạ", 'ă' to "ăắằẳẵặ", 'â' to "âấầẩẫậ", 'e' to "eéèẻẽẹ", 'ê' to "êếềểễệ",
            'i' to "iíìỉĩị", 'o' to "oóòỏõọ", 'ô' to "ôốồổỗộ", 'ơ' to "ơớờởỡợ", 'u' to "uúùủũụ",
            'ư' to "ưứừửữự", 'y' to "yýỳỷỹỵ",
        )
        private const val MARKED = "ăâêôơư"
        private val CIRCUMFLEX = mapOf('a' to 'â', 'e' to 'ê', 'o' to 'ô')
        private val BREVE_HORN = mapOf('a' to 'ă', 'o' to 'ơ', 'u' to 'ư')

        private fun isVowel(c: Char) = c in TONES

        /** The Vietnamese text for the keys typed: [keys] as typed, case kept per letter. */
        fun render(keys: CharSequence): String {
            val base = ArrayList<Char>()    // letters, lower case, without tone
            val upper = ArrayList<Boolean>()
            var tone = 0
            var undone = -1 // a tone or mark key taken back: the same key now types itself
            fun add(c: Char, up: Boolean) { base += c; upper += up }
            for (k in keys) {
                val l = k.lowercaseChar(); val up = k.isUpperCase()
                val t = TONE_KEYS.indexOf(l)
                if (t >= 0 && undone != t && base.any(::isVowel) && (t > 0 || tone > 0)) {
                    if (t == tone && t > 0) { tone = 0; undone = t; add(l, up) } else tone = t
                    continue
                }
                when {
                    l == 'w' && undone != 'w'.code -> {
                        val i = base.indexOfLast { it in "aouăơư" }
                        when {
                            i >= 0 && base[i] in "ăơư" -> {
                                // ww: back to the plain letters, and a w.
                                base[i] = when (base[i]) { 'ă' -> 'a'; 'ơ' -> 'o'; else -> 'u' }
                                if (i > 0 && base[i] == 'o' && base[i - 1] == 'ư') base[i - 1] = 'u'
                                undone = 'w'.code; add(l, up)
                            }
                            i >= 0 && base.subList(i + 1, base.size).none(::isVowel) -> {
                                base[i] = BREVE_HORN.getValue(base[i])
                                if (base[i] == 'ơ' && i > 0 && base[i - 1] == 'u') base[i - 1] = 'ư' // uow → ươ
                            }
                            else -> add('ư', up)
                        }
                    }
                    l in CIRCUMFLEX && undone != l.code -> {
                        val i = base.indexOfLast(::isVowel)
                        val mark = CIRCUMFLEX.getValue(l)
                        when {
                            i >= 0 && base[i] == mark && base.subList(i + 1, base.size).none(::isVowel) -> {
                                base[i] = l; undone = l.code; add(l, up) // aaa → aa
                            }
                            i >= 0 && base[i] == l && base.subList(i + 1, base.size).none(::isVowel) -> base[i] = mark
                            else -> add(l, up)
                        }
                    }
                    l == 'd' && base.lastOrNull() == 'd' && undone != 'd'.code -> base[base.size - 1] = 'đ'
                    l == 'd' && base.lastOrNull() == 'đ' -> { base[base.size - 1] = 'd'; undone = 'd'.code; add(l, up) }
                    else -> add(l, up)
                }
            }
            val at = if (tone == 0) -1 else tonePlace(base)
            val out = StringBuilder()
            for (i in base.indices) {
                var c = base[i]
                if (i == at) c = TONES.getValue(c)[tone]
                out.append(if (upper[i]) c.uppercaseChar() else c)
            }
            return out.toString()
        }

        private fun tonePlace(w: List<Char>): Int {
            // "qu" and "gi" before another vowel: the u and i belong to the consonant.
            val vowels = w.indices.filter { i ->
                isVowel(w[i]) && !(i > 0 && ((w[i] == 'u' && w[i - 1] == 'q') || (w[i] == 'i' && w[i - 1] == 'g')) &&
                    i + 1 < w.size && isVowel(w[i + 1]))
            }
            if (vowels.isEmpty()) return -1
            vowels.lastOrNull { w[it] in MARKED }?.let { return it }
            if (vowels.size == 1) return vowels[0]
            val last = vowels.last()
            if (last + 1 < w.size) return last          // a final consonant: hoàng, tiếng
            return if (vowels.size == 2) vowels[0] else vowels[1]
        }
    }
}
