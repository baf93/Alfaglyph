package app.alfaglyph.dict

import java.util.PriorityQueue
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Finds the words for a swipe: the finger's path over the keys.
 *
 * For each word whose keys the path passes near, in order, it compares the path with the
 * word's ideal path through the key centres, after resampling both to the same number of
 * points (the scheme in the literature: SHARK2, Kristensson and Zhai, 2004). Words are
 * found by a best-first walk of the dictionary's trie, so only words the path could
 * spell are looked at. Tuned with tools/dict/swipe.py, which follows the same rules:
 * change both together.
 */
class SwipeDecoder(private val keys: Decoder.Keys) {

    class Point(val x: Float, val y: Float)

    private class State(
        val bound: Float,
        val tick: Int,
        val node: Int,
        val folded: String,
        val last: Char,
        val align: FloatArray,
        /** An elided word before this one ("l'"), or "". */
        val prefix: String,
    )

    /**
     * The best words for [path] in [dict], best first. A word's score: how far the path is
     * from the word's ideal path, plus how far its letters are from the path, minus how
     * common it is (lower is better, in the same units as the tap decoder's).
     */
    /**
     * [elision], for Italian, French and Catalan: for an elided word ("c'"), the words that
     * follow it with ln P (the next-word data), or null if it only looks elided ("po'").
     * Then a swipe may write "c'è" in one go; pairs the data lacks cost more.
     */
    fun decode(dict: Dictionary, path: List<Point>, limit: Int, elision: ((String) -> Map<String, Float>?)? = null): List<Decoder.Candidate> {
        if (path.size < 2) return emptyList()
        val g = resample(path.map { floatArrayOf(it.x, it.y) }, POINTS)
        val n = g.size
        val corner = corners(g)
        val near = HashMap<Char, FloatArray?>()
        fun distances(ch: Char): FloatArray? = near.getOrPut(ch) {
            val c = keys.center(ch) ?: return@getOrPut null
            FloatArray(n) { dist2(g[it], c) }
        }

        var tick = 0
        val queue = PriorityQueue<State>(256) { a, b -> if (a.bound != b.bound) a.bound.compareTo(b.bound) else a.tick - b.tick }
        fun push(node: Int, folded: String, last: Char, align: FloatArray, best: Int, prefix: String = "") {
            var low = Float.POSITIVE_INFINITY
            for (v in align) if (v < low) low = v
            queue.add(State(PASS * low - best * NATS_PER_STEP, tick++, node, folded, last, align, prefix))
        }

        /** The alignment after one more letter whose distances to the points are [d]; null if it cannot sit anywhere. */
        fun step(align: FloatArray, d: FloatArray): FloatArray? {
            var next: FloatArray? = null
            var run = Float.POSITIVE_INFINITY
            for (j in 1 until n) {
                // A sharp turn of the path is a letter: the next letter cannot skip past one.
                run = if (corner[j - 1]) align[j - 1] else min(run, align[j - 1])
                if (run < Float.POSITIVE_INFINITY && d[j] <= NEAR * NEAR) {
                    val a = next ?: FloatArray(n) { Float.POSITIVE_INFINITY }.also { next = it }
                    a[j] = run + d[j]
                }
            }
            return next
        }
        val elide = elision != null && dict.language.substringBefore('-') in ELISION_LANGS

        dict.children(dict.rootNode) { ch, best, child ->
            val d = distances(ch)
            if (d != null && d[0] <= NEAR_ENDS * NEAR_ENDS) {
                val align = FloatArray(n) { Float.POSITIVE_INFINITY }
                align[0] = d[0]
                push(child, ch.toString(), ch, align, best)
            }
        }

        val found = HashMap<String, Decoder.Candidate>()
        val top = ArrayList<Decoder.Candidate>() // best few, sorted
        val keep = maxOf(limit, 8)
        var expanded = 0
        while (expanded < MAX_EXPANDED) {
            val s = queue.poll() ?: break
            if (top.size >= limit && s.bound >= top[limit - 1].score) break
            expanded++
            if (s.align[n - 1] < Float.POSITIVE_INFINITY) {
                var shapeScore = Float.NaN
                val allowed = if (s.prefix.isEmpty() || elision == null) null else elision(s.prefix)
                dict.words(s.node) { w, q ->
                    val word = s.prefix + w
                    if (shapeScore.isNaN()) shapeScore = LOCATION * location(g, s.folded) + PASS * s.align[n - 1] +
                        if (s.prefix.isEmpty()) 0f else ELISION
                    val extra = if (allowed == null) 0f else allowed[w.lowercase()]?.let { -ELISION_CONTEXT * maxOf(0f, it + 7f) } ?: ELISION_UNSEEN
                    val score = shapeScore + extra - q * NATS_PER_STEP
                    val old = found[word]
                    if (old == null || old.score > score) {
                        val c = Decoder.Candidate(word, score, q)
                        found[word] = c
                        top.removeAll { it.word == word }
                        val at = top.indexOfFirst { it.score > score }.let { if (it < 0) top.size else it }
                        top.add(at, c)
                        if (top.size > keep) top.removeAt(top.size - 1)
                    }
                }
            }
            if (elide && s.prefix.isEmpty()) {
                // An elided word here ("l'", "dell'"): the path may go on with a word that
                // starts with a vowel or h, from the top of the trie ("l'amico" in one go).
                var elided: String? = null
                dict.words(s.node) { w, _ -> if (elided == null && w.endsWith('\'') && elision!!(w) != null) elided = w }
                elided?.let { prefix ->
                    dict.children(dict.rootNode) { ch, best, child ->
                        if (ch in ELISION_START) {
                            val d = distances(ch)
                            if (d != null) {
                                val next = if (ch == s.last) s.align else step(s.align, d)
                                if (next != null) push(child, s.folded + ch, ch, next, best, prefix)
                            }
                        }
                    }
                }
            }
            dict.children(s.node) { ch, best, child ->
                if (ch == s.last) {
                    // A double letter: the same key, the same place on the path.
                    push(child, s.folded + ch, ch, s.align, best, s.prefix)
                } else {
                    val d = distances(ch)
                    if (d != null) step(s.align, d)?.let { push(child, s.folded + ch, ch, it, best, s.prefix) }
                }
            }
        }
        return top.take(limit)
    }

    /**
     * How far [path] is from the one word [folded], scored as [decode] does without the
     * frequency; null if the path cannot spell it. For the words the user taught the
     * keyboard, which the dictionaries may lack (tools/dict/swipe.py shape()).
     */
    fun shape(path: List<Point>, folded: String): Float? {
        if (path.size < 2 || folded.isEmpty()) return null
        val g = resample(path.map { floatArrayOf(it.x, it.y) }, POINTS)
        val n = g.size
        val corner = corners(g)
        fun distances(ch: Char): FloatArray? { val c = keys.center(ch) ?: return null; return FloatArray(n) { dist2(g[it], c) } }
        val first = distances(folded[0]) ?: return null
        if (first[0] > NEAR_ENDS * NEAR_ENDS) return null
        var align = FloatArray(n) { Float.POSITIVE_INFINITY }
        align[0] = first[0]
        var last = folded[0]
        for (ch in folded.drop(1)) {
            if (ch == last) continue
            val d = distances(ch) ?: return null
            val next = FloatArray(n) { Float.POSITIVE_INFINITY }
            var run = Float.POSITIVE_INFINITY
            var any = false
            for (j in 1 until n) {
                run = if (corner[j - 1]) align[j - 1] else min(run, align[j - 1])
                if (run < Float.POSITIVE_INFINITY && d[j] <= NEAR * NEAR) { next[j] = run + d[j]; any = true }
            }
            if (!any) return null
            align = next
            last = ch
        }
        if (align[n - 1] == Float.POSITIVE_INFINITY) return null
        return LOCATION * location(g, folded) + PASS * align[n - 1]
    }

    /**
     * The points where the path turns sharply (more than CORNER degrees over CORNER_SPAN
     * points on each side), only the sharpest point of each turn: a finger turns there
     * because a letter is there.
     */
    private fun corners(g: Array<FloatArray>): BooleanArray {
        val n = g.size
        val k = CORNER_SPAN
        val cos = FloatArray(n) { 1f }
        val limit = kotlin.math.cos(Math.toRadians(CORNER.toDouble())).toFloat()
        for (i in k until n - k) {
            val ax = (g[i][0] - g[i - k][0]) / keys.keyWidth; val ay = (g[i][1] - g[i - k][1]) / keys.keyHeight
            val bx = (g[i + k][0] - g[i][0]) / keys.keyWidth; val by = (g[i + k][1] - g[i][1]) / keys.keyHeight
            val la = sqrt(ax * ax + ay * ay); val lb = sqrt(bx * bx + by * by)
            if (la < 0.2f || lb < 0.2f) continue
            cos[i] = (ax * bx + ay * by) / (la * lb)
        }
        val out = BooleanArray(n)
        var i = 0
        while (i < n) {
            if (cos[i] < limit) {
                var j = i
                var sharpest = i
                while (j + 1 < n && cos[j + 1] < limit) { j++; if (cos[j] < cos[sharpest]) sharpest = j }
                out[sharpest] = true
                i = j + 1
            } else i++
        }
        return out
    }

    /** Squared distance from [p] to the key centre [c], in key widths across and key heights down. */
    private fun dist2(p: FloatArray, c: FloatArray): Float {
        val dx = (p[0] - c[0]) / keys.keyWidth
        val dy = (p[1] - c[1]) / keys.keyHeight
        return dx * dx + dy * dy
    }

    /** Mean squared distance between the path [g] and the word's ideal path, point by point. */
    private fun location(g: Array<FloatArray>, folded: String): Float {
        val centres = ArrayList<FloatArray>()
        var last = '\u0000'
        for (ch in folded) {
            if (ch == last) continue
            last = ch
            centres += keys.center(ch) ?: return Float.POSITIVE_INFINITY
        }
        val t = resample(centres, g.size)
        var sum = 0f
        for (i in g.indices) sum += dist2(g[i], t[i])
        return sum / g.size
    }

    companion object {
        /** Both paths are resampled to this many points. */
        const val POINTS = 48
        /** A letter may sit on a point of the path at most this far from its key (key sizes). */
        private const val NEAR = 1.3f
        /** How close the start and end of the path must be to the first and last letter. */
        private const val NEAR_ENDS = 1.3f
        /** Weight of the mean squared distance between the path and the word's ideal path. */
        private const val LOCATION = 6f
        /** Weight of the letters' squared distances from the path, summed. */
        private const val PASS = 1f
        /** Weight of one step of the dictionary's frequency (1-255). */
        const val NATS_PER_STEP = 0.025f
        /** At most this many trie nodes per swipe, so a long, wandering path stays fast. */
        private const val MAX_EXPANDED = 20000
        /** A turn sharper than this (degrees) must be at a letter... */
        private const val CORNER = 70f
        /** ...measured over this many points before and after. */
        private const val CORNER_SPAN = 3
        /** Languages where a swipe may write an elided word and the next together ("l'amico"). */
        private val ELISION_LANGS = setOf("it", "fr", "ca")
        private const val ELISION_START = "aeiouh"
        /** Nats: an elided pair is a little less likely than a single word. */
        private const val ELISION = 0.3f
        /** More nats for a pair the next-word data lacks, and nats per nat of ln P above -7 for the pairs it has. */
        private const val ELISION_UNSEEN = 1.5f
        private const val ELISION_CONTEXT = 0.2f
        const val ELISION_START_LETTERS = ELISION_START

        /** [n] points evenly spaced along [path] (a single point repeated if it has no length). */
        fun resample(path: List<FloatArray>, n: Int): Array<FloatArray> {
            if (path.size == 1) return Array(n) { path[0] }
            val seg = FloatArray(path.size - 1) {
                val dx = path[it + 1][0] - path[it][0]; val dy = path[it + 1][1] - path[it][1]
                sqrt(dx * dx + dy * dy)
            }
            val total = seg.sum()
            if (total == 0f) return Array(n) { path[0] }
            val step = total / (n - 1)
            var i = 0
            var acc = 0f
            return Array(n) { k ->
                val target = k * step
                while (i < seg.size - 1 && acc + seg[i] < target) { acc += seg[i]; i++ }
                val t = if (seg[i] == 0f) 0f else min(1f, (target - acc) / seg[i])
                val a = path[i]; val b = path[i + 1]
                floatArrayOf(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)
            }
        }
    }
}
