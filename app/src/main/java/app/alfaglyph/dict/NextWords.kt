package app.alfaglyph.dict

import android.content.res.AssetManager
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * The words that most often follow a word, from `dict/<lang>.next` (made by
 * tools/dict/build.py, format described there). "<s>" is the start of a sentence.
 * The file is memory-mapped: nothing is read until asked.
 */
class NextWords private constructor(private val b: ByteBuffer) {

    private val count = b.getInt(4)

    /**
     * The last lists read: the same words before the cursor are asked for at every key
     * (predictions, correction, phrases). Read from the swipe thread too, hence the lock.
     */
    private val recent = object : LinkedHashMap<String, List<Pair<String, Float>>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Pair<String, Float>>>) = size > RECENT
    }

    /** The words after [word] (lower case, or [START]) with ln P(next | word), most likely first. */
    fun after(word: String): List<Pair<String, Float>> {
        synchronized(recent) { recent[word] }?.let { return it }
        return lookup(word).also { synchronized(recent) { recent[word] = it } }
    }

    private fun lookup(word: String): List<Pair<String, Float>> {
        val key = word.toByteArray(Charsets.UTF_8)
        var lo = 0
        var hi = count - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val at = b.getInt(8 + 4 * mid)
            val c = compare(at, key)
            when {
                c < 0 -> lo = mid + 1
                c > 0 -> hi = mid - 1
                else -> return read(at)
            }
        }
        return emptyList()
    }

    private fun compare(at: Int, key: ByteArray): Int {
        val len = u8(at)
        for (i in 0 until minOf(len, key.size)) {
            val d = u8(at + 1 + i) - (key[i].toInt() and 0xFF)
            if (d != 0) return d
        }
        return len - key.size
    }

    private fun read(at: Int): List<Pair<String, Float>> {
        var p = at + 1 + u8(at)
        val n = u8(p); p += 1
        val out = ArrayList<Pair<String, Float>>(n)
        for (i in 0 until n) {
            val q = u8(p)
            val len = u8(p + 1)
            val bytes = ByteArray(len)
            for (j in 0 until len) bytes[j] = b.get(p + 2 + j)
            out += String(bytes, Charsets.UTF_8) to (q - 255) / SCALE
            p += 2 + len
        }
        return out
    }

    private fun u8(at: Int) = b.get(at).toInt() and 0xFF

    companion object {
        const val START = "<s>"
        private const val SCALE = 25f
        private const val RECENT = 128

        /** A table from its bytes, or null if they are not one; the tests read them this way. */
        internal fun of(buf: ByteBuffer): NextWords? {
            val magic = ByteArray(4).also { buf.get(it) }
            return if (String(magic, Charsets.US_ASCII) != "AGN1") null else NextWords(buf)
        }

        /** The table for [lang], or null if there is none. */
        fun open(assets: AssetManager, lang: String): NextWords? = try {
            assets.openFd("dict/$lang.next").use { fd ->
                FileInputStream(fd.fileDescriptor).channel.use { ch ->
                    of(ch.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length))
                }
            }
        } catch (e: java.io.IOException) {
            null
        }
    }
}
