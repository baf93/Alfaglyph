package app.alfaglyph.dict

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.tanh

/**
 * A small neural model of the next word (an LSTM over the words of the sentence so far), from
 * a `.lm` file made by tools/dict/neural.py (format described there), run with plain
 * arithmetic: no library. About 4 million weights of one byte each; one word costs some 4
 * million multiplications, a few milliseconds, and is done once per word ([next] keeps
 * the last sentences).
 *
 * Its guesses are mixed with the next-word table's ([mix]): the table knows the frequent
 * pairs and triples from far more text, the model the whole sentence and every word.
 * 19/12/2026, Tatoeba's held-out sentences (tools/dict/sentences.py --lm): next word among
 * the three predicted in Italian 33.7% with the table alone, 36.9% mixed; the model alone
 * (neural.py measure) 35.2%.
 */
class LanguageModel private constructor(b: ByteBuffer) {
    private val words: Array<String>
    private val index = HashMap<String, Int>()
    private val e: Int
    private val h: Int
    private val emb: Matrix
    private val wIh: Matrix
    private val wHh: Matrix
    private val proj: Matrix
    private val bias: FloatArray
    private val projBias: FloatArray
    private val outBias: FloatArray

    private class Matrix(val rows: Int, val cols: Int, val scale: FloatArray, val q: ByteArray) {
        /** out[r] = row r . x, for each row. */
        fun times(x: FloatArray, out: FloatArray, add: FloatArray? = null) {
            val q = q
            for (r in 0 until rows) {
                // Four sums side by side: the phone's processor runs them together.
                var a0 = 0f; var a1 = 0f; var a2 = 0f; var a3 = 0f
                var at = r * cols
                var k = 0
                while (k + 3 < cols) {
                    a0 += q[at] * x[k]; a1 += q[at + 1] * x[k + 1]
                    a2 += q[at + 2] * x[k + 2]; a3 += q[at + 3] * x[k + 3]
                    at += 4; k += 4
                }
                while (k < cols) { a0 += q[at] * x[k]; at++; k++ }
                out[r] = (a0 + a1 + a2 + a3) * scale[r] + (add?.get(r) ?: 0f)
            }
        }
    }

    init {
        val buf = b.duplicate().order(ByteOrder.BIG_ENDIAN)
        buf.position(6)
        val langLen = buf.get().toInt() and 0xFF
        buf.position(7 + langLen)
        val v = buf.int
        e = buf.short.toInt() and 0xFFFF
        h = buf.short.toInt() and 0xFFFF
        words = Array(v) {
            val len = buf.get().toInt() and 0xFF
            val bytes = ByteArray(len).also { buf.get(it) }
            String(bytes, Charsets.UTF_8)
        }
        for (i in words.indices.reversed()) if (i > UNK) index[words[i].lowercase()] = i
        fun matrix(): Matrix {
            val rows = buf.int
            val cols = buf.int
            val scale = FloatArray(rows) { buf.float }
            return Matrix(rows, cols, scale, ByteArray(rows * cols).also { buf.get(it) })
        }
        fun vector() = FloatArray(buf.int) { buf.float }
        emb = matrix(); wIh = matrix(); wHh = matrix(); proj = matrix()
        bias = vector(); projBias = vector(); outBias = vector()
        require(emb.rows == v && emb.cols == e && wIh.rows == 4 * h && wHh.cols == h && proj.rows == e) { "bad shapes" }
        require(bias.size == 4 * h && projBias.size == e && outBias.size == v) { "bad vectors" }
    }

    /** The model's memory after some words: the LSTM's output and cell. */
    private class State(val out: FloatArray, val cell: FloatArray)

    private fun step(s: State, id: Int): State {
        val x = FloatArray(e)
        val base = id * e
        val sc = emb.scale[id]
        for (k in 0 until e) x[k] = emb.q[base + k] * sc
        val g = FloatArray(4 * h)
        val g2 = FloatArray(4 * h)
        wIh.times(x, g, bias)
        wHh.times(s.out, g2)
        val out = FloatArray(h)
        val cell = FloatArray(h)
        for (i in 0 until h) {
            val ig = sigmoid(g[i] + g2[i])
            val fg = sigmoid(g[h + i] + g2[h + i])
            val cg = tanh(g[2 * h + i] + g2[2 * h + i])
            val og = sigmoid(g[3 * h + i] + g2[3 * h + i])
            cell[i] = fg * s.cell[i] + ig * cg
            out[i] = og * tanh(cell[i])
        }
        return State(out, cell)
    }

    /** ln P of every word after [s]. */
    private fun logProbs(s: State): FloatArray {
        val p = FloatArray(e)
        proj.times(s.out, p, projBias)
        val scores = FloatArray(words.size)
        emb.times(p, scores, outBias)
        var max = Float.NEGATIVE_INFINITY
        for (x in scores) if (x > max) max = x
        var sum = 0.0
        for (x in scores) sum += exp((x - max).toDouble())
        val norm = max + ln(sum).toFloat()
        for (i in scores.indices) scores[i] -= norm
        return scores
    }

    /** The last sentences asked about: their states, and their likeliest next words. */
    private val states = object : LinkedHashMap<List<String>, State>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<List<String>, State>) = size > KEEP
    }
    private val nexts = object : LinkedHashMap<List<String>, List<Pair<String, Float>>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<List<String>, List<Pair<String, Float>>>) = size > KEEP
    }

    private fun state(sentence: List<String>): State {
        states[sentence]?.let { return it }
        val s = if (sentence.isEmpty()) step(State(FloatArray(h), FloatArray(h)), START)
        else step(state(sentence.subList(0, sentence.size - 1).toList()), index[sentence.last().lowercase()] ?: UNK)
        states[sentence] = s
        return s
    }

    /**
     * The [top] likeliest words after the words of the sentence so far ([sentence], lower or
     * any case, from its start), with ln P, most likely first.
     */
    @Synchronized
    fun next(sentence: List<String>, top: Int = TOP): List<Pair<String, Float>> {
        val key = sentence.takeLast(MAX_WORDS)
        nexts[key]?.let { return it }
        val lp = logProbs(state(key))
        val best = best(lp, top)
        return best.map { words[it] to lp[it] }.also { nexts[key] = it }
    }

    /** The indexes of the [n] highest scores, highest first (one pass, no sorting of all). */
    private fun best(scores: FloatArray, n: Int): List<Int> {
        val idx = IntArray(n) { -1 }
        val v = FloatArray(n) { Float.NEGATIVE_INFINITY }
        for (i in FIRST_WORD until scores.size) {
            val x = scores[i]
            if (x <= v[n - 1]) continue
            var j = n - 1
            while (j > 0 && v[j - 1] < x) { v[j] = v[j - 1]; idx[j] = idx[j - 1]; j-- }
            v[j] = x; idx[j] = i
        }
        return idx.filter { it >= 0 }
    }

    /** [next] if already worked out, else null: never computes (for the interface thread). */
    @Synchronized
    fun ready(sentence: List<String>): List<Pair<String, Float>>? = nexts[sentence.takeLast(MAX_WORDS)]

    companion object {
        private const val START = 1
        private const val UNK = 2
        private const val FIRST_WORD = 3
        private const val KEEP = 32
        private const val TOP = 30
        /** Words of the sentence read, the last ones: as the model learned (tools/dict/neural.py MAX_WORDS). */
        private const val MAX_WORDS = 39

        /** Weight of the model against the next-word table: P = MIX P(model) + (1 - MIX) P(table). */
        const val MIX = 0.5f

        fun of(b: ByteBuffer): LanguageModel? {
            if (b.limit() < 8) return null
            val magic = ByteArray(4).also { b.duplicate().get(it) }
            if (String(magic, Charsets.US_ASCII) != "AGL1") return null
            return runCatching { LanguageModel(b) }.getOrNull()
        }

        private fun sigmoid(x: Float) = 1f / (1f + exp(-x))

        /**
         * ln of the mix of the model's and the table's P for a word ([model], [table] as ln P,
         * null if that one does not list it).
         */
        fun mix(model: Float?, table: Float?): Float {
            val pm = if (model != null) exp(model) else 0f
            val pt = if (table != null) exp(table) else 0f
            return ln(MIX * pm + (1 - MIX) * pt)
        }
    }
}
