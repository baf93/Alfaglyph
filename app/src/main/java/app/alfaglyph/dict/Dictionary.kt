package app.alfaglyph.dict

import android.content.res.AssetManager
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.text.Normalizer
import java.util.PriorityQueue

/**
 * A language's words with their frequency, read straight from the APK
 * (assets/dict/<language>.dict, built by tools/dict/build.py, format there).
 * Nothing is loaded up front: the file is memory-mapped.
 */
class Dictionary private constructor(val language: String, private val b: ByteBuffer) {

    class Word(val text: String, val frequency: Int)

    private val root: Int
    val size: Int

    init {
        require(b.getInt(0) == MAGIC) { "not a dictionary" }
        val len = b.get(6).toInt() and 0xFF
        root = b.getInt(7 + len)
        size = b.getInt(11 + len)
    }

    /** The node reached by [key] (already folded), or -1. */
    private fun find(key: String): Int {
        var node = root
        for (ch in key) {
            var at = node
            val words = u8(at); at += 1 + 4 * words
            val kids = u8(at); at += 1
            var next = -1
            for (i in 0 until kids) {
                if (b.getChar(at) == ch) { next = b.getInt(at + 3); break }
                at += 7
            }
            if (next < 0) return -1
            node = next
        }
        return node
    }

    /**
     * The [limit] most frequent words starting with [prefix] (accents, capitals and
     * apostrophes don't matter: "perch" finds "perché"), most frequent first.
     */
    fun complete(prefix: String, limit: Int): List<Word> {
        val start = find(fold(prefix))
        if (start < 0) return emptyList()
        return best(listOf(start), limit)
    }

    /**
     * T9: the words whose letters are, one by one, among [groups] (each the folded letters
     * of a key: "abc", "def"), most frequent first; words of just that length, or when there
     * are none the most frequent longer ones starting that way.
     */
    fun keyed(groups: List<String>, limit: Int): List<Word> {
        var level = listOf(root to 255)
        for (g in groups) {
            val next = ArrayList<Pair<Int, Int>>()
            for ((node, _) in level) children(node) { ch, best, child -> if (ch in g) next += child to best }
            // The branches with the most frequent words below them are enough.
            level = if (next.size > MAX_KEYED) next.sortedByDescending { it.second }.take(MAX_KEYED) else next
            if (level.isEmpty()) return emptyList()
        }
        val exact = ArrayList<Word>()
        for ((node, _) in level) words(node) { w, q -> exact += Word(w, q) }
        if (exact.isNotEmpty()) return exact.sortedByDescending { it.frequency }.take(limit)
        return best(level.map { it.first }, limit)
    }

    /** The [limit] most frequent words at or below the nodes [starts]. */
    private fun best(starts: List<Int>, limit: Int): List<Word> {
        // Best first: each branch knows the highest frequency below it.
        val queue = PriorityQueue<Long>(64, reverseOrder())
        for (start in starts) queue.add(entry(255, start, isNode = true))
        val out = ArrayList<Word>(limit)
        while (queue.isNotEmpty() && out.size < limit) {
            val e = queue.poll()!!
            val at = (e and 0x7FFFFFFF).toInt()
            if (e and NODE_BIT == 0L) { out += Word(string(at), (e ushr 40).toInt() and 0xFF); continue }
            var p = at
            val words = u8(p); p += 1
            for (i in 0 until words) {
                val q = u8(p)
                val pool = (u8(p + 1) shl 16) or (u8(p + 2) shl 8) or u8(p + 3)
                queue.add(entry(q, pool, isNode = false))
                p += 4
            }
            val kids = u8(p); p += 1
            for (i in 0 until kids) {
                queue.add(entry(u8(p + 2), b.getInt(p + 3), isNode = true))
                p += 7
            }
        }
        return out
    }

    /** The frequency of this exact word (as written, or with other capitals), 0 if unknown. */
    fun frequency(word: String): Int {
        val node = find(fold(word))
        if (node < 0) return 0
        var p = node
        val words = u8(p); p += 1
        var best = 0
        for (i in 0 until words) {
            val pool = (u8(p + 1) shl 16) or (u8(p + 2) shl 8) or u8(p + 3)
            val s = string(pool)
            if (s == word || s.equals(word, ignoreCase = true)) best = maxOf(best, u8(p))
            p += 4
        }
        return best
    }

    /** The words written like [word] but for accents and capitals ("perche": perché, Perche), with their frequency. */
    fun variants(word: String): List<Pair<String, Int>> {
        val node = find(fold(word))
        if (node < 0) return emptyList()
        val out = ArrayList<Pair<String, Int>>()
        words(node) { w, q -> out += w to q }
        return out
    }

    val rootNode: Int get() = root

    /** Calls [each] with every child of [node]: its character, highest frequency below, node. */
    inline fun children(node: Int, each: (ch: Char, best: Int, child: Int) -> Unit) {
        var p = node
        p += 1 + 4 * byte(p)
        val kids = byte(p); p += 1
        for (i in 0 until kids) { each(buffer.getChar(p), byte(p + 2), buffer.getInt(p + 3)); p += 7 }
    }

    /** Calls [each] with every word ending at [node] and its frequency. */
    inline fun words(node: Int, each: (word: String, frequency: Int) -> Unit) {
        var p = node
        val n = byte(p); p += 1
        for (i in 0 until n) {
            val pool = (byte(p + 1) shl 16) or (byte(p + 2) shl 8) or byte(p + 3)
            each(text(pool), byte(p))
            p += 4
        }
    }

    @PublishedApi internal val buffer: ByteBuffer get() = b
    @PublishedApi internal fun byte(at: Int) = b.get(at).toInt() and 0xFF
    @PublishedApi internal fun text(at: Int) = string(at)

    private fun u8(at: Int) = b.get(at).toInt() and 0xFF

    private fun string(at: Int): String {
        val len = u8(at)
        val bytes = ByteArray(len)
        for (i in 0 until len) bytes[i] = b.get(at + 1 + i)
        return String(bytes, Charsets.UTF_8)
    }

    /** Frequency on top so the queue sorts by it; a node is tried before a word of the same frequency. */
    private fun entry(freq: Int, offset: Int, isNode: Boolean): Long =
        (freq.toLong() shl 40) or (if (isNode) NODE_BIT else 0L) or offset.toLong()

    companion object {
        private const val MAGIC = 0x41474431 // "AGD1"
        private const val NODE_BIT = 1L shl 32
        /**
         * The word without capitals, apostrophes and accents, as the dictionary is keyed:
         * "Perché" → "perche". Marks are accents only outside the scripts of India and South-East
         * Asia (U+0900 to U+109F): there they are vowels ("मैं" keeps ै and ं), and each has its key.
         * Must match fold() in tools/dict/build.py.
         */
        /**
         * The Hangul compatibility letters ㄱ…ㅣ (U+3131…U+3163) as the jamo NFD gives
         * syllables: consonants as initials, vowels as vowels; the double finals (ㄳ) as is.
         */
        private val JAMO: CharArray = run {
            val initials = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
            CharArray(0x3163 - 0x3131 + 1) { i ->
                val c = (0x3131 + i).toChar()
                when {
                    c >= 'ㅏ' -> (0x1161 + (c - 'ㅏ')).toChar()
                    initials.indexOf(c) >= 0 -> (0x1100 + initials.indexOf(c)).toChar()
                    else -> c
                }
            }
        }

        /** Branches followed at once by [keyed]. */
        private const val MAX_KEYED = 3000

        fun fold(word: String): String {
            val d = Normalizer.normalize(word, Normalizer.Form.NFD)
            val out = StringBuilder(d.length)
            for (c in d) {
                if (c == '\'' || c == '’') continue
                // A Korean letter typed alone (ㄱ, ㅏ) reads as the start of a syllable (ᄀ, ᅡ).
                if (c in '\u3131'..'\u3163') { out.append(JAMO[c - '\u3131']); continue }
                if (Character.getType(c) == Character.NON_SPACING_MARK.toInt() && c !in '\u0900'..'\u109F') continue
                out.append(c)
            }
            return out.toString().lowercase(java.util.Locale.ROOT)
        }

        /** A dictionary from its bytes (a file of tools/dict/build.py); the tests read them this way. */
        internal fun of(language: String, bytes: ByteBuffer) = Dictionary(language, bytes)

        /** The dictionary of [language] in the APK, or null if there is none yet. */
        fun open(assets: AssetManager, language: String): Dictionary? = runCatching {
            assets.openFd("dict/$language.dict").use { fd ->
                FileInputStream(fd.fileDescriptor).channel.use { ch ->
                    of(language, ch.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length))
                }
            }
        }.getOrNull()
    }
}
