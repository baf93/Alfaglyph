package app.alfaglyph.ime

import app.alfaglyph.dict.Dictionary

/**
 * T9 on a phone keypad: one tap per letter, each key standing for its letters ("abc"), and
 * the dictionary says which word the keys spell. The most frequent one is composing text;
 * the strip shows the others ([candidates]). Space or punctuation keeps the word.
 * [lookup] gives the words for the keys (folded letters), most likely first.
 */
class T9Composer(private val lookup: (List<String>) -> List<String>) : Composer {
    private val keys = ArrayList<String>()
    /** The words the keys typed so far can be, most likely first. */
    var candidates: List<String> = emptyList()
        private set

    override val isComposing get() = keys.isNotEmpty()

    override fun reset() { keys.clear(); candidates = emptyList() }

    override fun accepts(c: Char) = false

    override fun input(c: Char) = Composer.Result(c.toString(), "")

    override fun key(text: String): Composer.Result? {
        if (text.codePointCount(0, text.length) < 2 || !text.any(Char::isLetter)) return null
        keys += text
        return Composer.Result("", word())
    }

    override fun delete(): Composer.Result? {
        if (keys.isEmpty()) return null
        keys.removeAt(keys.size - 1)
        return Composer.Result("", if (keys.isEmpty()) { candidates = emptyList(); "" } else word())
    }

    /** The best word for the keys, in the case of the first key; its first letters if none. */
    private fun word(): String {
        val upper = keys[0].first().isUpperCase()
        val found = lookup(keys.map { Dictionary.fold(it) })
            .filter { it.length >= keys.size }
            .map { if (upper) it.replaceFirstChar { c -> c.titlecase() } else it }
        // Longer words are only completions: the typed part is what shows.
        val exact = found.filter { Dictionary.fold(it).length == keys.size }
        candidates = (exact + found).distinct().take(MAX)
        return exact.firstOrNull() ?: found.firstOrNull()?.take(keys.size) ?: keys.joinToString("") { it.take(1) }
    }

    companion object {
        const val MAX = 6
    }
}
