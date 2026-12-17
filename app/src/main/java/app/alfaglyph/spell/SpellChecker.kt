package app.alfaglyph.spell

import android.service.textservice.SpellCheckerService
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import app.alfaglyph.dict.Decoder
import app.alfaglyph.dict.Dictionaries
import app.alfaglyph.dict.Dictionary
import app.alfaglyph.dict.UserModel
import app.alfaglyph.layout.Layout
import app.alfaglyph.settings.Prefs

/**
 * The system spell checker: other apps underline the words no dictionary of the user's
 * writing languages knows, and offer the keyboard's own candidates. Same dictionaries and
 * decoder as the keyboard, keys taken from the user's keyboard (a letter next to the one
 * meant is a likelier slip than one far away), words the user writes counted as known.
 * Nothing leaves the phone; the words checked are not learned.
 */
class SpellChecker : SpellCheckerService() {

    override fun createSession(): Session = Check()

    private inner class Check : Session() {
        private lateinit var dicts: List<Dictionary>
        private var user: UserModel? = null
        private lateinit var keys: Decoder.Keys
        /** The scripts the dictionaries are written in: words in any other script are not checked. */
        private lateinit var scripts: Set<Character.UnicodeScript>

        override fun onCreate() {
            val prefs = Prefs(this@SpellChecker)
            dicts = prefs.languages.mapNotNull { Dictionaries.dictionary(this@SpellChecker, it) }
            scripts = HashSet<Character.UnicodeScript>().also { set ->
                for (d in dicts) d.children(d.rootNode) { ch, _, _ -> if (ch.isLetter()) set += Character.UnicodeScript.of(ch.code) }
            }
            // Read only: the keyboard is the one that learns and saves.
            user = if (prefs.learn) UserModel.open(this@SpellChecker) else null
            keys = runCatching { gridKeys(Layout.load(assets, prefs.layout)) }.getOrElse { QWERTY }
        }

        override fun onGetSuggestions(textInfo: TextInfo, suggestionsLimit: Int): SuggestionsInfo {
            val word = textInfo.text.trim().trim('\'', '’')
            if (!checkable(word) || known(word)) return SuggestionsInfo(SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY, emptyArray())
            val folded = Dictionary.fold(word)
            val decoder = Decoder(keys)
            val taps = folded.map { ch -> keys.center(ch)?.let { Decoder.Tap(it[0], it[1]) } ?: return none() }
            val found = dicts.flatMap { decoder.decode(it, taps, suggestionsLimit.coerceIn(1, 5)) }
                .sortedBy { it.score }.map { it.word }.distinctBy { it.lowercase() }
                .take(suggestionsLimit.coerceIn(1, 5)).map { matchCase(it, word) }
            val attrs = SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO or
                if (found.isNotEmpty()) SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS else 0
            return SuggestionsInfo(attrs, found.toTypedArray())
        }

        private fun none() = SuggestionsInfo(SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO, emptyArray())

        /**
         * Words with letters only, not too short, not all capitals (acronyms), no digits, and in
         * a script one of the dictionaries is written in: an Amharic word with only Italian and
         * English dictionaries is not a mistake.
         */
        private fun checkable(w: String) =
            dicts.isNotEmpty() && w.length in 2..48 &&
                w.firstOrNull { it.isLetter() }?.let { Character.UnicodeScript.of(it.code) in scripts } == true && w.all { it.isLetter() || it in "'’-" || Character.getType(it).let { t -> t == MARK || t == SPACING_MARK.toInt() } } &&
                !w.all { !it.isLetter() || it.isUpperCase() }

        private fun known(w: String): Boolean {
            if (user?.isKnown(w) == true) return true
            // Hyphenated words part by part; "l'amico", "dell'anno": the whole or the word after the apostrophe.
            val parts = w.split('-').filter { it.isNotEmpty() }
            return parts.isNotEmpty() && parts.all { part ->
                val after = part.substringAfterLast('\'').substringAfterLast('’')
                dicts.any { d -> isWord(d, part) || (after.isNotEmpty() && isWord(d, after)) }
            }
        }

        /** Known as written, or written with a capital where the dictionary has it lower case ("Ciao"). */
        private fun isWord(d: Dictionary, w: String): Boolean {
            val forms = d.variants(w)
            return forms.any { it.first == w || it.first == w.lowercase() || (w[0].isUpperCase() && it.first.equals(w, ignoreCase = true)) }
        }

        private fun matchCase(w: String, typed: String) = when {
            typed[0].isUpperCase() && w[0].isLowerCase() -> w.replaceFirstChar { it.titlecase() }
            else -> w
        }
    }

    /** The key centres of the letters page of [layout], in key widths (rows 1.4 high). */
    private fun gridKeys(layout: Layout): Decoder.Keys {
        val centers = HashMap<Char, FloatArray>()
        val page = layout.page("letters")
        var y = 0f
        page.rows.forEachIndexed { r, row ->
            val h = page.height(r) * ROW
            val units = row.sumOf { it.width.toDouble() }.toFloat()
            var x = (page.maxUnits - units) / 2
            for (k in row) {
                val t = k.text.lowercase()
                if (k.type == app.alfaglyph.layout.KeyType.CHAR && t.length == 1) {
                    Dictionary.fold(t).firstOrNull()?.let { centers.putIfAbsent(it, floatArrayOf(x + k.width / 2, y + h / 2)) }
                }
                x += k.width
            }
            y += h
        }
        if (centers.size < 10) return QWERTY
        return object : Decoder.Keys {
            override fun center(letter: Char) = centers[letter]
            override val keyWidth = 1f
            override val keyHeight = ROW
        }
    }

    private companion object {
        const val ROW = 1.4f
        const val MARK = Character.NON_SPACING_MARK.toInt()
        const val SPACING_MARK = Character.COMBINING_SPACING_MARK
        val QWERTY = object : Decoder.Keys {
            private val centers = HashMap<Char, FloatArray>().also { m ->
                listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").forEachIndexed { row, letters ->
                    letters.forEachIndexed { i, c -> m[c] = floatArrayOf(0.5f + i + row * 0.5f, ROW * (row + 0.5f)) }
                }
            }
            override fun center(letter: Char) = centers[letter]
            override val keyWidth = 1f
            override val keyHeight = ROW
        }
    }
}
