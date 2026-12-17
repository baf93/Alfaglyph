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

    private val WORD = Regex("[\\p{L}\\p{M}’']+")
    private val END = charArrayOf('.', '!', '?', '\n', '¿', '¡', '。', '؟', '।')

    /** The words of the sentence that [before] (the text before the current word) ends. */
    fun words(before: String): List<String> {
        val start = before.lastIndexOfAny(END) + 1
        // An elision counts whole ("don't") and for the word after it ("l'amico": amico).
        return WORD.findAll(before.substring(start)).flatMap { m ->
            val w = m.value.trim('\'', '’')
            val cut = w.lastIndexOfAny(charArrayOf('\'', '’'))
            if (cut > 0) sequenceOf(w, w.substring(cut + 1)) else sequenceOf(w)
        }.filter { it.isNotEmpty() }.toList().takeLast(WORDS)
    }

    /** [frequency] gives a word's frequency step in a language's dictionary (0: unknown, null: no dictionary). */
    fun penalties(words: List<String>, languages: List<String>, frequency: (String, String) -> Int?): Map<String, Float> {
        if (languages.size < 2 || words.isEmpty()) return emptyMap()
        val evidence = HashMap<String, Float>()
        for (l in languages) {
            var e = 0f
            for (w in words) {
                val f = frequency(l, w) ?: break
                if (f > 0) e += KNOWN + f * Decoder.NATS_PER_STEP
            }
            evidence[l] = e
        }
        val best = evidence.values.maxOrNull() ?: return emptyMap()
        return evidence.mapValues { min(MAX_PENALTY, (best - it.value) * SCALE) }
    }
}
