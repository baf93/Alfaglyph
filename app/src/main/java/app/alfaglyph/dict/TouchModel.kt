package app.alfaglyph.dict

import android.content.Context
import android.os.UserManager
import java.io.File

/**
 * Where this user really taps each key: the mean offset of their taps from the key's
 * centre, in key sizes, for each layout and way of holding the phone. The tap decoder
 * then compares taps with the moved centres, so someone who always presses a little low
 * and right gets their words anyway (tools/dict/touch.py measures it).
 *
 * Learned only from words kept as typed, letter for letter; a tap far from its key
 * (a slip) teaches nothing. An offset counts in full only after many taps: the sum is
 * divided by taps + [PRIOR], so the first ones barely move the centre. Only numbers are
 * kept, no text; in credential-protected storage, wiped with what was learned.
 */
class TouchModel private constructor(private val file: File) {
    private class Stat(var n: Int, var sx: Float, var sy: Float)

    private val stats = HashMap<String, HashMap<Char, Stat>>()
    private var unsaved = 0

    /** Taps [taps] were meant for [letters] (folded, one tap each) on the keys [keys], under [mode]. */
    fun learn(mode: String, letters: String, taps: List<Decoder.Tap>, keys: Decoder.Keys) {
        if (letters.length != taps.size) return
        val m = stats.getOrPut(mode) { HashMap() }
        for (i in letters.indices) {
            val c = keys.center(letters[i]) ?: continue
            val dx = (taps[i].x - c[0]) / keys.keyWidth
            val dy = (taps[i].y - c[1]) / keys.keyHeight
            if (kotlin.math.abs(dx) > OUTLIER || kotlin.math.abs(dy) > OUTLIER) continue
            val s = m.getOrPut(letters[i]) { Stat(0, 0f, 0f) }
            // Old taps fade, so a new grip or case wins in time.
            if (s.n >= MAX_TAPS) { val k = (MAX_TAPS - 1f) / s.n; s.n = MAX_TAPS - 1; s.sx *= k; s.sy *= k }
            s.n++; s.sx += dx; s.sy += dy
        }
        if (++unsaved >= SAVE_EVERY) save()
    }

    /**
     * [keys] with each centre moved to where this user taps it, under [mode]. The offsets are
     * copied: the result is read on the decoding thread while more taps are learned.
     */
    fun adjust(mode: String, keys: Decoder.Keys): Decoder.Keys {
        val m = stats[mode] ?: return keys
        val offsets = HashMap<Char, FloatArray>(m.size * 2)
        for ((ch, s) in m) {
            val k = 1f / (s.n + PRIOR)
            offsets[ch] = floatArrayOf(s.sx * k * keys.keyWidth, s.sy * k * keys.keyHeight)
        }
        return object : Decoder.Keys {
            override val keyWidth = keys.keyWidth
            override val keyHeight = keys.keyHeight
            override fun center(letter: Char): FloatArray? {
                val c = keys.center(letter) ?: return null
                val o = offsets[letter] ?: return c
                return floatArrayOf(c[0] + o[0], c[1] + o[1])
            }
        }
    }

    /** Writes what changed, off the main thread (it is called while typing). */
    fun save() {
        if (unsaved == 0) return
        unsaved = 0
        val text = buildString {
            for ((mode, m) in stats) for ((ch, s) in m) append(mode).append('\t').append(ch).append('\t')
                .append(s.n).append('\t').append(s.sx).append('\t').append(s.sy).append('\n')
        }
        io.execute {
            runCatching {
                val tmp = File(file.path + ".tmp")
                tmp.writeText(text)
                tmp.renameTo(file)
            }
        }
    }

    private fun load() {
        if (!file.isFile) return
        file.forEachLine { line ->
            val p = line.split('\t')
            if (p.size != 5 || p[1].length != 1) return@forEachLine
            val n = p[2].toIntOrNull() ?: return@forEachLine
            val sx = p[3].toFloatOrNull() ?: return@forEachLine
            val sy = p[4].toFloatOrNull() ?: return@forEachLine
            stats.getOrPut(p[0]) { HashMap() }[p[1][0]] = Stat(n, sx, sy)
        }
    }

    companion object {
        private const val FILE = "touch.txt"
        /** Taps of a key before its offset counts in full (tools/dict/touch.py PRIOR). */
        private const val PRIOR = 30
        /** Taps further than this from their key, in key sizes, teach nothing. */
        private const val OUTLIER = 0.8f
        private const val MAX_TAPS = 500
        private const val SAVE_EVERY = 20
        private val io = java.util.concurrent.Executors.newSingleThreadExecutor()

        /** Null before the first unlock: the file is in credential-protected storage. */
        fun open(context: Context): TouchModel? {
            val um = context.getSystemService(UserManager::class.java)
            if (um != null && !um.isUserUnlocked) return null
            return TouchModel(File(context.filesDir, FILE)).also { it.load() }
        }

        fun forget(context: Context) {
            File(context.filesDir, FILE).delete()
        }
    }
}
