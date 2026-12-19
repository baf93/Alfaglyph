package app.alfaglyph.ime

import android.content.Context
import app.alfaglyph.dict.Decoder
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Test builds only: what happens to each word typed, to tune the correction on real typing
 * instead of simulations (tools/dict/typing-log.py reads it). One JSON object per line in the
 * app's private storage (typing-log.txt), read with adb run-as; never written in fields
 * that ask not to learn (passwords, incognito) nor in private mode: the caller checks.
 *
 * Events ("e"):
 * - "keys": the key centres and sizes, when they change;
 * - "w": a word ended (space, mark, enter): letters typed, taps, the words before, the
 *   strip shown, what was written;
 * - "pick": a word chosen in the strip, with its place;
 * - "undo", "change": a correction taken back, or swapped for another candidate;
 * - "del": delete pressed, with the word being typed then.
 */
class TypingLog(context: Context) {
    private val file = File(context.filesDir, FILE)
    private var lastKeys = ""

    /**
     * The keys as drawn ([keys], not moved by the touch model: that is kept in touch.txt), when
     * they changed since the last line: new layout, height, number row, one-handed mode.
     */
    fun keys(keys: Decoder.Keys, mode: String) {
        val centers = JSONObject()
        for (ch in 'a'..'z') keys.center(ch)?.let { centers.put(ch.toString(), JSONArray(listOf(it[0].toInt(), it[1].toInt()))) }
        val o = JSONObject().put("mode", mode).put("kw", keys.keyWidth.toInt()).put("kh", keys.keyHeight.toInt()).put("c", centers)
        val sign = o.toString()
        if (sign == lastKeys) return
        lastKeys = sign
        write(event("keys").put("mode", mode).put("kw", keys.keyWidth.toDouble()).put("kh", keys.keyHeight.toDouble()).put("c", centers))
    }

    fun event(kind: String): JSONObject = JSONObject().put("t", System.currentTimeMillis()).put("e", kind)

    fun taps(taps: List<Decoder.Tap?>): JSONArray =
        JSONArray(taps.map { if (it == null) JSONObject.NULL else JSONArray(listOf(it.x.toInt(), it.y.toInt())) })

    fun write(o: JSONObject) {
        val line = o.toString() + "\n"
        io.execute {
            runCatching {
                // The newest few megabytes are enough; the older half goes.
                if (file.length() > MAX) file.readLines().let { l -> file.writeText(l.drop(l.size / 2).joinToString("\n", postfix = "\n")) }
                file.appendText(line)
            }
        }
    }

    companion object {
        const val FILE = "typing-log.txt"
        private const val MAX = 8_000_000L
        private val io = Executors.newSingleThreadExecutor()
    }
}
