package app.alfaglyph.ime

import app.alfaglyph.dict.Decoder
import kotlin.math.min

/**
 * Which of the writing languages the sentence in progress is in, from the words already
 * written in it: each word known to a language's dictionary counts for that language, the
 * more the more common it is there. The result is a penalty, in nats, for the words of
 * each language: 0 for the likeliest, up to [MAX_PENALTY] for one the sentence plainly is
 * not in. With one language, or no words yet, nothing changes.
 */
object SentenceLanguage {
    /** How much a word a language knows counts for it, besides how common it is. */
    const val KNOWN = 1.5f
    /** Half the evidence becomes the penalty: a few words make a language clearly ahead. */
    const val SCALE = 0.5f
    const val MAX_PENALTY = 2.5f
    /** The last words of the sentence that count. */
    const val WORDS = 8
    /**
     * Weight of the sentence before ([history]): at the start of a sentence the language of the
     * message so far still says something. 19/12/2026, tools/dict/sentences.py --also (Italian
     * typed with English on too): right after the space 90.8 → 91.0 in 100, English with
     * Italian first 92.2 → 92.4.
     */
    const val HISTORY = 0.5f

    private val WORD = Regex("[\\p{L}\\p{M}’']+")
    private val END = charArrayOf('.', '!', '?', '\n', '¿', '¡', '。', '؟', '।')

    /** The words of the sentence that [before] (the text before the current word) ends. */
    fun words(before: String): List<String> = split(before.substring(before.lastIndexOfAny(END) + 1))

    /** The words of the sentence before that one, if [before] holds it. */
    fun history(before: String): List<String> {
        val end = before.lastIndexOfAny(END)
        if (end < 0) return emptyList()
        return words(before.substring(0, end))
    }

    private fun split(text: String): List<String> {
        // An elision counts whole ("don't") and for the word after it ("l'amico": amico).
        return WORD.findAll(text).flatMap { m ->
            val w = m.value.trim('\'', '’')
            val cut = w.lastIndexOfAny(charArrayOf('\'', '’'))
            if (cut > 0) sequenceOf(w, w.substring(cut + 1)) else sequenceOf(w)
        }.filter { it.isNotEmpty() }.toList().takeLast(WORDS)
    }

    /** [frequency] gives a word's frequency step in a language's dictionary (0: unknown, null: no dictionary). */
    fun penalties(
        words: List<String>, languages: List<String>, frequency: (String, String) -> Int?,
        history: List<String> = emptyList(),
    ): Map<String, Float> {
        if (languages.size < 2 || (words.isEmpty() && history.isEmpty())) return emptyMap()
        val evidence = HashMap<String, Float>()
        for (l in languages) {
            fun of(ws: List<String>): Float {
                var e = 0f
                for (w in ws) {
                    val f = frequency(l, w) ?: break
                    if (f > 0) e += KNOWN + f * Decoder.NATS_PER_STEP
                }
                return e
            }
            evidence[l] = of(words) + HISTORY * of(history)
        }
        val best = evidence.values.maxOrNull() ?: return emptyMap()
        return evidence.mapValues { min(MAX_PENALTY, (best - it.value) * SCALE) }
    }
}
