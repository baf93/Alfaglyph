package app.alfaglyph.dict

import android.content.Context
import android.os.UserManager
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.ln

/**
 * What the keyboard learns from the user's own writing, kept only on the phone:
 * the words they write, the word that follows each word, and the corrections they took
 * back. Never sent anywhere (the app has no network permission), never learned from
 * password fields or fields that ask not to learn (the caller checks).
 *
 * Kept in credential-encrypted storage: before the first unlock after a reboot nothing is
 * read or learned. The file is plain text, one entry a line:
 *   w <TAB> word <TAB> count <TAB> day   a word as written ("Tom", "ciao"), and the day
 *                                   (days since 1970) it was last written
 *   p <TAB> previous <TAB> word <TAB> count   word after a word (both lower case; "<s>" starts a sentence)
 *   r <TAB> typed <TAB> count       a correction of this word was taken back
 */
class UserModel private constructor(private val file: File) {

    private val words = HashMap<String, Int>()         // as written -> count
    private val days = HashMap<String, Int>()          // as written -> day last written
    private val byFolded = HashMap<String, MutableSet<String>>() // folded -> forms
    private val pairs = HashMap<String, HashMap<String, Int>>() // previous -> next -> count
    private val rejected = HashMap<String, Int>()
    private var changes = 0

    /** Learns [word] as written, after [previous] (lower case, [NextWords.START], or null). */
    @Synchronized
    fun learn(word: String, previous: String?, weight: Int = 1) {
        if (word.isEmpty() || word.length > MAX_LENGTH || word.none { it.isLetter() }) return
        addWord(word, weight)
        if (previous != null) {
            val next = pairs.getOrPut(previous) { HashMap() }
            val k = word.lowercase()
            next[k] = (next[k] ?: 0) + weight
        }
        changes++
        if (words.size > MAX_WORDS || pairs.size > MAX_PREVIOUS) shrink()
        // Also written every few words: an update of the app or a crash must not lose much.
        if (changes >= SAVE_EVERY) save()
    }

    /**
     * The user took back a correction of [typed]: on purpose ([sure], the word chosen in the
     * strip) it is kept as written from now on; with delete, only the second time, since
     * delete right after a correction is also pressed by mistake or to change what follows.
     */
    @Synchronized
    fun reject(typed: String, sure: Boolean = true) {
        val k = typed.lowercase()
        val n = (rejected[k] ?: 0) + if (sure) REJECTS else 1
        rejected[k] = n
        if (n >= REJECTS) addWord(typed, KNOWN) // known: no later correction
        changes++
    }

    @Synchronized
    fun isRejected(typed: String) = (rejected[typed.lowercase()] ?: 0) >= REJECTS

    /** How often [word] was written, any capitals. */
    @Synchronized
    fun count(word: String): Int {
        // Asked for every candidate at every key: no list made on the way.
        val forms = byFolded[Dictionary.fold(word)] ?: return 0
        var c = 0
        for (f in forms) if (f.equals(word, ignoreCase = true)) c += words[f] ?: 0
        return c
    }

    /** Written often enough to count as a real word even if no dictionary knows it. */
    fun isKnown(word: String) = count(word) >= KNOWN

    /**
     * How much more likely the user makes [word], in nats, to add to its score (so lower is
     * better: the result is 0 or negative). Grows with the log of the count.
     */
    fun bonus(word: String): Float {
        val c = count(word)
        return if (c <= 0) 0f else -WORD_NATS * minOf(ln(1f + c), CAP)
    }

    /**
     * Learned words whose folded form starts with [foldedPrefix], most written first, at
     * most [limit]: the ones the dictionaries may not know (names, slang) reach the strip.
     */
    @Synchronized
    fun complete(foldedPrefix: String, limit: Int): List<Pair<String, Int>> {
        if (foldedPrefix.isEmpty()) return emptyList()
        val out = ArrayList<Pair<String, Int>>()
        for ((f, forms) in byFolded) {
            if (!f.startsWith(foldedPrefix)) continue
            val form = forms.maxByOrNull { words[it] ?: 0 } ?: continue
            val c = forms.sumOf { words[it] ?: 0 }
            if (c >= KNOWN) out += form to c
        }
        return out.sortedByDescending { it.second }.take(limit)
    }

    /**
     * Every learned word written often enough to be a real word (its most written form and
     * its folded form), by its first and last folded letters ("ce" for "cane"): a swipe
     * looks only at the words that start and end near its ends. Made again only after a change.
     */
    @Synchronized
    fun knownByEnds(): Map<String, List<Pair<String, String>>> {
        byEnds?.let { return it }
        val out = HashMap<String, MutableList<Pair<String, String>>>()
        for ((f, forms) in byFolded) {
            if (f.length < 2 || forms.sumOf { words[it] ?: 0 } < KNOWN) continue
            val form = forms.maxByOrNull { words[it] ?: 0 } ?: continue
            out.getOrPut("${f.first()}${f.last()}") { ArrayList() } += form to f
        }
        return out.also { byEnds = it }
    }
    private var byEnds: Map<String, List<Pair<String, String>>>? = null

    /** Learned words of exactly this folded length, for matching taps one to one. */
    @Synchronized
    fun ofLength(n: Int): List<Pair<String, String>> =
        byFolded.filter { it.key.length == n }.mapNotNull { (f, forms) ->
            val c = forms.sumOf { words[it] ?: 0 }
            if (c >= KNOWN) (forms.maxByOrNull { words[it] ?: 0 } ?: return@mapNotNull null) to f else null
        }

    /**
     * ln P(next | previous) from the user's own writing, for the words they wrote after
     * [previous]; P is smoothed so that one time is not yet a habit.
     */
    @Synchronized
    fun after(previous: String): Map<String, Float> {
        val next = pairs[previous] ?: return emptyMap()
        val total = next.values.sum() + SMOOTHING
        return next.mapValues { ln(it.value / total.toFloat()) }
    }

    @Synchronized
    fun forgetAll() {
        words.clear(); byFolded.clear(); pairs.clear(); rejected.clear(); days.clear()
        changes = 0; byEnds = null
        file.delete()
    }

    /** Writes what changed, off the main thread. */
    fun save() {
        val text: String
        synchronized(this) {
            if (changes == 0) return
            changes = 0
            val b = StringBuilder()
            for ((w, c) in words) b.append("w\t").append(w).append('\t').append(c).append('\t').append(days[w] ?: today()).append('\n')
            for ((p, next) in pairs) for ((w, c) in next) b.append("p\t").append(p).append('\t').append(w).append('\t').append(c).append('\n')
            for ((w, c) in rejected) b.append("r\t").append(w).append('\t').append(c).append('\n')
            text = b.toString()
        }
        io.execute {
            try {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(text)
                tmp.renameTo(file)
            } catch (_: Exception) {
                // Storage full or locked: try again at the next save.
            }
        }
    }

    private fun addWord(word: String, weight: Int, day: Int = today()) {
        byEnds = null
        words[word] = (words[word] ?: 0) + weight
        days[word] = maxOf(days[word] ?: 0, day)
        byFolded.getOrPut(Dictionary.fold(word)) { HashSet() } += word
    }

    /** A learned word for the settings: as written, how often, when last. */
    class Entry(val word: String, val count: Int, val day: Int)

    @Synchronized
    fun entries(): List<Entry> = words.map { (w, c) -> Entry(w, c, days[w] ?: today()) }

    /** Forgets [word] as written: its count, the times it followed a word, a correction taken back. */
    @Synchronized
    fun remove(word: String) {
        if (words.remove(word) == null) return
        byEnds = null
        days.remove(word)
        val f = Dictionary.fold(word)
        byFolded[f]?.let { it.remove(word); if (it.isEmpty()) byFolded.remove(f) }
        val low = word.lowercase()
        if (words.keys.none { it.lowercase() == low }) {
            for (next in pairs.values) next.remove(low)
            pairs.values.removeAll { it.isEmpty() }
            pairs.remove(low)
            rejected.remove(low)
        }
        changes++
    }

    /** Forgets the words not written for more than [maxDays] days (0: keep them all). */
    @Synchronized
    fun expire(maxDays: Int) {
        if (maxDays <= 0) return
        val limit = today() - maxDays
        for (w in words.keys.filter { (days[it] ?: limit) < limit }) remove(w)
    }

    /** Writes now, on this thread: for the settings, before the keyboard reads the file again. */
    fun saveNow() {
        synchronized(this) { changes = maxOf(changes, 1) }
        save()
        io.submit {}.get()
    }

    /** Too much learned: halve every count and drop what reaches zero (old habits fade). */
    private fun shrink() {
        byEnds = null
        val it1 = words.entries.iterator()
        while (it1.hasNext()) {
            val e = it1.next()
            e.setValue(e.value / 2)
            if (e.value == 0) { it1.remove(); days.remove(e.key); byFolded[Dictionary.fold(e.key)]?.remove(e.key) }
        }
        byFolded.entries.removeAll { it.value.isEmpty() }
        val it2 = pairs.values.iterator()
        while (it2.hasNext()) {
            val next = it2.next()
            next.entries.removeAll { e -> e.setValue(e.value / 2); e.value == 0 }
            if (next.isEmpty()) it2.remove()
        }
    }

    private fun load() {
        if (!file.exists()) return
        try {
            file.forEachLine { line ->
                val f = line.split('\t')
                when {
                    f[0] == "w" && f.size == 3 -> addWord(f[1], f[2].toIntOrNull() ?: return@forEachLine)
                    f[0] == "w" && f.size == 4 -> addWord(f[1], f[2].toIntOrNull() ?: return@forEachLine, f[3].toIntOrNull() ?: today())
                    f[0] == "p" && f.size == 4 -> pairs.getOrPut(f[1]) { HashMap() }[f[2]] = f[3].toIntOrNull() ?: return@forEachLine
                    f[0] == "r" && f.size == 3 -> rejected[f[1]] = f[2].toIntOrNull() ?: return@forEachLine
                }
            }
        } catch (_: Exception) {
            // A damaged file: start again rather than break the keyboard.
            words.clear(); byFolded.clear(); pairs.clear(); rejected.clear(); days.clear()
        }
    }

    companion object {
        private const val FILE = "learned.txt"
        /** Times written before a word no dictionary knows stops being corrected. */
        const val KNOWN = 3
        /** Corrections taken back with delete before a word is kept as written for good. */
        private const val REJECTS = 2
        /** Nats per log of the count, and the cap of the log: 20 times ≈ the top of the dictionary scale's last third. */
        private const val WORD_NATS = 0.8f
        private const val CAP = 3f
        private const val SMOOTHING = 2
        private const val SAVE_EVERY = 20
        private const val MAX_LENGTH = 32
        private const val MAX_WORDS = 20000
        private const val MAX_PREVIOUS = 10000
        private val io = Executors.newSingleThreadExecutor()

        fun today(): Int = (System.currentTimeMillis() / 86_400_000L).toInt()

        /**
         * The model, or null while the phone is locked after a reboot (no access to private
         * storage yet). Words not written for [expireDays] days are forgotten (0: never).
         */
        fun open(context: Context, expireDays: Int = 0): UserModel? {
            val um = context.getSystemService(UserManager::class.java)
            if (um != null && !um.isUserUnlocked) return null
            return UserModel(File(context.filesDir, FILE)).also { it.load(); it.expire(expireDays) }
        }

        /** Deletes what was learned, from the settings (the keyboard reloads it empty). */
        fun forget(context: Context) {
            File(context.filesDir, FILE).delete()
        }
    }
}
