package app.alfaglyph.dict

import kotlin.math.max

/**
 * Finds the words the user most likely meant from where the fingers landed, not only
 * from the letters typed: "ciap" can be "ciao" because P is next to O.
 *
 * Each tap is compared with the centre of each key: the further away, the less likely
 * (a Gaussian, so the cost is half the squared distance in key sizes). A letter too
 * many or too few costs a fixed amount. A word's score adds this cost to how rare the
 * word is; the lowest score wins. All costs are in "nats" (natural log of probability),
 * so they can be added.
 */
class Decoder(private val keys: Keys) {

    /** Where the keys are: the centre of the key for each lower-case letter, and the key size. */
    interface Keys {
        fun center(letter: Char): FloatArray?
        val keyWidth: Float
        val keyHeight: Float
    }

    data class Tap(val x: Float, val y: Float)

    class Candidate(val word: String, val score: Float, val frequency: Int)

    /** The cost of [taps] for exactly these letters (folded), as decode() would count it. */
    fun cost(taps: List<Tap>, letters: String): Float {
        val sx = keys.keyWidth * SPREAD
        val sy = keys.keyHeight * SPREAD
        var total = 0f
        for (i in taps.indices) {
            val c = keys.center(letters.getOrNull(i) ?: return total) ?: return total + FAR
            val dx = (taps[i].x - c[0]) / sx
            val dy = (taps[i].y - c[1]) / sy
            total += 0.5f * (dx * dx + dy * dy)
        }
        return total
    }

    private class State(val node: Int, val tap: Int, val cost: Float, val edits: Int, val last: Char)

    /**
     * The best words for [taps] in [dict]: words of about as many letters as taps, best
     * first. Slips allowed (a letter left out or too many, two swapped): one in a short
     * word, two from 5 taps, three from 8, so a long word typed in a hurry is still found.
     */
    fun decode(dict: Dictionary, taps: List<Tap>, limit: Int): List<Candidate> {
        val n = taps.size
        if (n == 0) return emptyList()
        val sx = keys.keyWidth * SPREAD
        val sy = keys.keyHeight * SPREAD

        fun spatial(tap: Tap, ch: Char): Float {
            val c = keys.center(ch) ?: return FAR
            val dx = (tap.x - c[0]) / sx
            val dy = (tap.y - c[1]) / sy
            return 0.5f * (dx * dx + dy * dy)
        }

        val most = maxEdits(n)
        val found = HashMap<String, Candidate>()
        var frontier = listOf(State(dict.rootNode, 0, 0f, 0, '\u0000'))
        val seen = HashMap<Long, Float>()
        for (round in 0..n + most) {
            if (frontier.isEmpty()) break
            val next = ArrayList<State>(frontier.size * 4)
            // Far behind the best path so far: no word worth offering comes that way.
            var cheapest = Float.MAX_VALUE
            for (s in frontier) if (s.cost < cheapest) cheapest = s.cost
            val limit = minOf(MAX_COST, cheapest + BEHIND)
            fun push(s: State) {
                if (s.cost > limit) return
                val k = (s.node.toLong() shl 8) or s.tap.toLong()
                val old = seen[k]
                if (old != null && old <= s.cost) return
                seen[k] = s.cost
                next += s
            }
            for (s in frontier) {
                if (s.tap == n) {
                    dict.words(s.node) { word, q ->
                        val score = s.cost - q * NATS_PER_STEP
                        val old = found[word]
                        if (old == null || old.score > score) found[word] = Candidate(word, score, q)
                    }
                }
                val tap = if (s.tap < n) taps[s.tap] else null
                val nextTap = if (s.tap + 1 < n) taps[s.tap + 1] else null
                dict.children(s.node) { ch, _, child ->
                    // This letter for this tap.
                    if (tap != null) {
                        val c = spatial(tap, ch)
                        if (c < MAX_TAP) push(State(child, s.tap + 1, s.cost + c, s.edits, ch))
                    }
                    if (s.edits < most) {
                        // A letter left out: cheaper when it doubles the one before ("helo").
                        push(State(child, s.tap, s.cost + if (ch == s.last) OMIT_DOUBLE else OMIT, s.edits + 1, ch))
                        // Two letters swapped ("teh"): this letter on the next tap, the next one on this tap.
                        if (tap != null && nextTap != null) {
                            val c1 = spatial(nextTap, ch)
                            if (c1 < SWAP_TAP) dict.children(child) { ch2, _, child2 ->
                                val c2 = spatial(tap, ch2)
                                if (c2 < SWAP_TAP) push(State(child2, s.tap + 2, s.cost + c1 + c2 + SWAP, s.edits + 1, ch2))
                            }
                        }
                    }
                }
                // A tap too many: cheaper when it repeats the letter before ("helllo").
                if (tap != null && s.edits < most) {
                    val extra = if (s.last != '\u0000' && spatial(tap, s.last) < 1f) EXTRA_DOUBLE else EXTRA
                    push(State(s.node, s.tap + 1, s.cost + extra, s.edits + 1, s.last))
                }
            }
            frontier = if (next.size > BEAM) next.sortedBy { it.cost }.subList(0, BEAM) else next
        }
        return found.values.sortedBy { it.score }.take(max(1, limit))
    }

    companion object {
        /** How widely taps for a key spread, in key sizes (one standard deviation). */
        const val SPREAD = 0.55f
        /** Weight of one step of the dictionary's frequency (1-255), tuned with tools/dict/evaluate.py. */
        const val NATS_PER_STEP = 0.03f
        /** Slips, tuned with tools/dict/evaluate.py --errors: a letter left out or a tap too many, doubled letters, swapped letters. */
        private const val OMIT = 4f
        private const val EXTRA = 4f
        private const val OMIT_DOUBLE = 2f
        private const val EXTRA_DOUBLE = 2f
        private const val SWAP = 3f
        /** Slips allowed for this many taps (tools/dict/sentences.py --hard, --edits-at 5,8). */
        fun maxEdits(taps: Int) = if (taps < 5) 1 else if (taps < 8) 2 else 3
        private const val MAX_TAP = 6f
        /**
         * Search limits that only save time (tools/dict/evaluate.py, 19/12/2026: same words found
         * in it, en, es, a quarter less work): swapped letters only on taps near their keys, and
         * no path this many nats behind the best one.
         */
        private const val SWAP_TAP = 2f
        private const val BEHIND = 8f
        private const val MAX_COST = 16f
        private const val FAR = 8f
        private const val BEAM = 600
    }
}
