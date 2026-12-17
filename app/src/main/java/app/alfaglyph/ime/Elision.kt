package app.alfaglyph.ime

import app.alfaglyph.dict.Decoder
import app.alfaglyph.dict.Dictionary
import app.alfaglyph.dict.NextWords
import app.alfaglyph.dict.SwipeDecoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Apostrophes of elision (Italian, French, Catalan): "lamico" → "l'amico", "un altra" →
 * "un'altra", "qual'è" → "qual è", and which elided words really are elided for swipe.
 * Measured with tools/dict/sentences.py, which does the same.
 */
class Elision(
    private val dictionary: (String) -> Dictionary?,
    private val nextWords: (String) -> NextWords?,
) {
    /**
     * "lamico" → "l'amico": letters typed without the apostrophe, when they are no word
     * themselves, or only a rare slip or name ("luomo"), and the word after the apostrophe
     * is common. [variants]: the dictionaries' forms of [word]. sentences.py joined().
     */
    fun joined(languages: List<String>, word: String, variants: List<Pair<String, Int>>): String? {
        val folded = Dictionary.fold(word)
        val own = variants.filter { it.first[0].isLowerCase() }.maxOfOrNull { it.second } ?: 0
        if (own >= JOINED_MAX_Q || folded.length < 3 || folded.length != word.length) return null
        var best: Pair<Float, String>? = null
        for (language in languages) {
            if (language !in LANGUAGES) continue
            val dict = dictionary(language) ?: continue
            val next = nextWords(language)
            for (k in 1 until minOf(6, folded.length - 1)) {
                val head = folded.substring(0, k); val tail = folded.substring(k)
                if (tail[0] !in SwipeDecoder.ELISION_START_LETTERS) continue
                val el = dict.variants(head).firstOrNull { it.first.endsWith('\'') && it.first[0].isLowerCase() }?.first ?: continue
                val after = after(next, language, el) ?: continue
                val (form, q) = dict.variants(tail).filter { it.first[0].isLowerCase() }.maxByOrNull { it.second } ?: continue
                if (q < MIN_Q || q < own + JOINED_AHEAD) continue
                // A pronoun goes before a verb: only pairs the texts have ("t'amo", "c'è"; not
                // "t'el" for "tel"). Articles and prepositions go before any word ("l'amico").
                val seen = after[form.lowercase()]
                if (seen == null && el.lowercase() in PRONOUNS) continue
                val score = q * Decoder.NATS_PER_STEP + Scores.context(seen)
                if (best == null || score > best.first) best = score to el + form
            }
        }
        return best?.second
    }

    /**
     * "un altra" → "un'altra" and "qual'è" → "qual è": the pair the texts have far more often
     * wins (the next-word data). [before]: the text before the cursor, ending with [word].
     * Returns the end of it to replace and its replacement, or null. sentences.py spaced().
     */
    fun spaced(languages: List<String>, before: String, word: String): Pair<String, String>? {
        if (word.isEmpty() || !before.endsWith(word)) return null
        if (Dictionary.fold(word).firstOrNull()?.let { it in SwipeDecoder.ELISION_START_LETTERS } != true) return null
        val rest = before.dropLast(word.length)
        val glued = rest.endsWith("'") || rest.endsWith("’")
        val spaced = rest.endsWith(" ") && !rest.endsWith("  ")
        if (!glued && !spaced) return null
        val headText = rest.dropLast(1).takeLastWhile { it.isLetter() }
        if (headText.isEmpty()) return null
        val head = headText.lowercase()
        val w = word.lowercase()
        for (language in languages) {
            if (language !in LANGUAGES) continue
            val dict = dictionary(language) ?: continue
            val next = nextWords(language) ?: continue
            val plain = next.after(head).firstOrNull { it.first.lowercase() == w }?.second
            val elided = next.after("$head'").firstOrNull { it.first.lowercase() == w }?.second
            if (glued) {
                // "qual'è": the words apart are far more common.
                if (dict.variants(head).none { !it.first.endsWith('\'') }) continue
                if (plain != null && (elided == null || plain > elided + GAP)) return rest.takeLast(headText.length + 1) + word to "$headText $word"
            } else {
                // "un altra": the elided pair is far more common.
                if (dict.variants(head).none { it.first == "$head'" }) continue
                if (after(next, language, "$head'") == null) continue
                if (elided != null && (plain == null || elided > plain + GAP)) return "$headText $word" to "$headText'$word"
            }
        }
        return null
    }

    private val cache = ConcurrentHashMap<String, Map<String, Float>>()

    /**
     * The words the next-word data has after an elided word ("c'" → è...), with ln P; null
     * if it only looks elided, like "po'" (most words after it do not start with a vowel or
     * h). Read from the swipe thread too. sentences.py Model.elision().
     */
    fun after(next: NextWords?, language: String, elided: String): Map<String, Float>? {
        val key = "$language $elided"
        cache[key]?.let { return it.takeIf { m -> m.isNotEmpty() } }
        val after = next?.after(elided.lowercase()).orEmpty()
        val vowel = after.take(10).count { Dictionary.fold(it.first).firstOrNull()?.let { c -> c in SwipeDecoder.ELISION_START_LETTERS } == true }
        val out = if (after.isNotEmpty() && vowel * 2 > minOf(10, after.size)) after.associate { it.first.lowercase() to it.second } else emptyMap()
        cache[key] = out
        return out.takeIf { it.isNotEmpty() }
    }

    companion object {
        /** Languages where "l'" + word is written together but suggested apart. */
        val LANGUAGES = setOf("it", "fr", "ca")
        /** Elided pronouns, joined to the next word only in pairs the texts have. */
        val PRONOUNS = setOf("t'", "m'", "s'", "c'", "v'", "n'", "j'")
        /** "lamico" → "l'amico" when the letters are no word or one this rare... */
        private const val JOINED_MAX_Q = 80
        /** ...the word after the apostrophe at least this common, and this many steps more than the letters... */
        private const val MIN_Q = 100
        private const val JOINED_AHEAD = 50
        /** ..."un altra" ↔ "un'altra", "qual'è" ↔ "qual è" when one pair is this many nats ahead. */
        private const val GAP = 2f
    }
}
