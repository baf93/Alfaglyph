package app.alfaglyph.layout

import android.content.res.AssetManager

/** What a key does. Only [CHAR] keys type their text. */
enum class KeyType { CHAR, SHIFT, DELETE, ENTER, SPACE, GLOBE, SYMBOLS, SYMBOLS2, LETTERS, EMOJI }

class Key(
    val type: KeyType,
    val text: String,
    val width: Float,
    var longPress: List<String> = emptyList(),
    /** What the key types with Shift, when it is not simply the capital letter (Korean ㅂ → ㅃ). */
    var shifted: String? = null,
    /**
     * What sliding from the key types, in eight directions: up-left, up, up-right, left,
     * right, down-left, down, down-right; null where nothing (see the [slide] section).
     */
    var slides: List<String?> = emptyList(),
)

/** A page of keys; [heights] gives each row's height in normal rows (1 when not said). */
class Page(val rows: List<List<Key>>, val heights: List<Float> = emptyList()) {
    val maxUnits: Float = rows.maxOfOrNull { row -> row.sumOf { it.width.toDouble() }.toFloat() } ?: 0f
    fun height(row: Int): Float = heights.getOrNull(row) ?: 1f
    val totalHeight: Float get() = rows.indices.sumOf { height(it).toDouble() }.toFloat()
    /** Keys that type by sliding: no swipe typing here, and tap positions mean nothing to the decoder. */
    val slides: Boolean get() = rows.any { row -> row.any { it.slides.isNotEmpty() } }
}

/**
 * A keyboard layout read from a text file in assets/layouts (format in
 * assets/layouts/README.md). Parsing never throws: wrong lines are reported in
 * [problems] and skipped, so a broken file still gives a usable keyboard.
 */
class Layout(
    val id: String,
    val name: String,
    val languages: List<String>,
    val rtl: Boolean,
    /** False for scripts without capital letters (Georgian): Shift never changes a letter. */
    val cased: Boolean,
    /** Turns letters into text while typing ("hangul" for Korean), or null. */
    val composer: String?,
    val pages: Map<String, Page>,
    val problems: List<String>,
) {
    fun page(name: String): Page = pages[name] ?: pages.getValue(LETTERS)

    /** True when the keys have digits of their own script (١٢٣, ۱۲۳, १२३), not only 0–9. */
    val hasOwnDigits: Boolean get() = pages.values.any { p -> p.rows.any { row -> row.any { ownDigit(it.text) != null } } }

    /**
     * The same keys with 0–9 in place of the script's own digits (١ → 1), for those who write
     * Western digits: on the symbol pages and in the long presses.
     */
    fun westernDigits(): Layout {
        fun d(s: String) = ownDigit(s) ?: s
        fun key(k: Key): Key {
            val text = d(k.text)
            return Key(k.type, text, k.width, k.longPress.map(::d).distinct().filter { it != text }, k.shifted?.let(::d), k.slides.map { it?.let(::d) })
        }
        return Layout(id, name, languages, rtl, cased, composer,
            pages.mapValues { (_, p) -> Page(p.rows.map { row -> row.map(::key) }, p.heights) }, problems)
    }

    /** The [shift] section's text for a key, if it has one. */
    fun shiftOf(text: String): String? = pages[LETTERS]?.rows?.firstNotNullOfOrNull { row -> row.firstOrNull { it.text == text }?.shifted }

    /** What the space bar shows, like "IT · EN". */
    fun shortName(): String = languages.joinToString(" · ") { it.substringBefore('-').uppercase(java.util.Locale.ROOT) }

    companion object {
        /** "١" → "1": the Western digit for a digit of another script, else null. */
        fun ownDigit(s: String): String? =
            if (s.length == 1 && Character.isDigit(s[0]) && s[0] !in '0'..'9') Character.getNumericValue(s[0]).toString() else null

        const val LETTERS = "letters"
        const val SYMBOLS = "symbols"
        const val SYMBOLS2 = "symbols2"
        const val NUMBERS = "numbers"
        const val PHONE = "phone"

        private val SPECIAL = mapOf(
            "shift" to KeyType.SHIFT,
            "delete" to KeyType.DELETE,
            "enter" to KeyType.ENTER,
            "space" to KeyType.SPACE,
            "globe" to KeyType.GLOBE,
            "symbols" to KeyType.SYMBOLS,
            "symbols2" to KeyType.SYMBOLS2,
            "letters" to KeyType.LETTERS,
            "emoji" to KeyType.EMOJI,
        )

        /** A layout the user can pick: its file names languages. Files like "common" only lend pages. */
        class Info(val id: String, val name: String, val languages: List<String>, val suggested: Boolean = true)

        fun available(assets: AssetManager): List<Info> =
            assets.list("layouts").orEmpty()
                .filter { it.endsWith(".txt") }
                .mapNotNull { file ->
                    val id = file.removeSuffix(".txt")
                    val header = runCatching { parseFile(read(assets, id)).header }.getOrNull() ?: return@mapNotNull null
                    val languages = header["languages"]?.split(' ')?.filter { it.isNotEmpty() }.orEmpty()
                    if (languages.isEmpty()) null else Info(id, header["name"] ?: id, languages, header["suggested"] != "no")
                }
                .sortedBy { it.name.lowercase() }

        /** Used when nothing else fits. */
        const val DEFAULT = "qwerty"

        /** Every language some layout is made for: the languages the user can choose to write in. */
        fun languages(assets: AssetManager): List<String> = available(assets).flatMap { it.languages }.distinct()

        /** The first layout made for each of [languages], or QWERTY. */
        fun suited(assets: AssetManager, languages: List<String>): List<String> {
            val all = available(assets)
            return languages.mapNotNull { l -> all.firstOrNull { it.suggested && l in it.languages }?.id }.distinct().ifEmpty { listOf(DEFAULT) }
        }

        private fun read(assets: AssetManager, id: String) = assets.open("layouts/$id.txt").bufferedReader().use { it.readText() }

        fun load(assets: AssetManager, id: String): Layout {
            val raw = runCatching { parseFile(read(assets, id)) }.getOrElse { parseFile(read(assets, DEFAULT)) }
            val problems = raw.problems.toMutableList()
            // Sections of the base files first (a base may have its own base), then the layout's own on top.
            val sections = LinkedHashMap<String, List<List<String>>>()
            fun addBase(base: String?, seen: Set<String>) {
                if (base == null || base in seen) return
                runCatching { parseFile(read(assets, base)) }
                    .onSuccess { addBase(it.header["base"], seen + base); sections.putAll(it.sections); problems += it.problems.map { p -> "$base: $p" } }
                    .onFailure { problems += "base \"$base\" not found" }
            }
            addBase(raw.header["base"], setOf(id))
            sections.putAll(raw.sections)

            val longPress = HashMap<String, List<String>>()
            val shift = HashMap<String, String>()
            sections.remove("shift")?.forEach { line ->
                if (line.size == 3 && line[1] == "=") shift[unescape(line[0])] = unescape(line[2])
                else problems += "shift: \"${line.joinToString(" ")}\" should be \"key = key with shift\""
            }
            sections.remove("long")?.forEach { line ->
                if (line.size >= 3 && line[1] == "=") longPress[unescape(line[0])] = line.drop(2).map { unescape(it) }
                else problems += "long: \"${line.joinToString(" ")}\" should be \"key = alternatives\""
            }

            val slide = HashMap<String, List<String?>>()
            sections.remove("slide")?.forEach { line ->
                if (line.size == 10 && line[1] == "=") slide[unescape(line[0])] = line.drop(2).map { if (it == "-") null else unescape(it) }
                else problems += "slide: \"${line.joinToString(" ")}\" should be \"key = eight keys or -\""
            }
            val heights = raw.header["heights"]?.split(' ')?.mapNotNull { it.toFloatOrNull()?.coerceIn(0.5f, 2.5f) }.orEmpty()

            val pages = LinkedHashMap<String, Page>()
            for ((name, lines) in sections) {
                val rows = lines.map { tokens -> tokens.mapNotNull { parseKey(it, problems) } }
                rows.flatten().forEach { key ->
                    if (key.type == KeyType.CHAR) {
                        key.longPress = longPress[key.text].orEmpty(); key.shifted = shift[key.text]
                        if (name == LETTERS) key.slides = slide[key.text].orEmpty()
                    }
                }
                pages[name] = Page(rows, if (name == LETTERS) heights else emptyList())
            }
            if (LETTERS !in pages) {
                problems += "missing [letters] page"
                pages[LETTERS] = Page(listOf("q w e r t y u i o p".split(" ").map { Key(KeyType.CHAR, it, 1f) }))
            }
            return Layout(
                id = id,
                name = raw.header["name"] ?: id,
                languages = raw.header["languages"]?.split(' ')?.filter { it.isNotEmpty() }.orEmpty(),
                rtl = raw.header["direction"] == "rtl",
                cased = raw.header["case"] != "none",
                composer = raw.header["composer"],
                pages = pages,
                problems = problems,
            )
        }

        private fun parseKey(token: String, problems: MutableList<String>): Key? {
            var body = token
            var width = 1f
            val star = token.lastIndexOf('*')
            if (star > 0 && token[star - 1] != '\\') {
                val w = token.substring(star + 1).toFloatOrNull()
                if (w != null && w > 0f) { width = w; body = token.substring(0, star) }
            }
            if (body.startsWith("!")) {
                val type = SPECIAL[body.substring(1)]
                if (type == null) { problems += "unknown special key \"$body\""; return null }
                return Key(type, "", width)
            }
            return Key(KeyType.CHAR, unescape(body), width)
        }

        private fun unescape(s: String): String {
            if ('\\' !in s) return s
            val out = StringBuilder()
            var i = 0
            while (i < s.length) {
                // "\u202F": a character by its number, for those with no shape (a space would split the line).
                if (s.startsWith("\\u", i) && i + 6 <= s.length) {
                    s.substring(i + 2, i + 6).toIntOrNull(16)?.let { out.append(it.toChar()); i += 6; continue }
                }
                if (s[i] == '\\' && i + 1 < s.length) i++
                out.append(s[i]); i++
            }
            return out.toString()
        }

        private class RawFile(
            val header: Map<String, String>,
            val sections: Map<String, List<List<String>>>,
            val problems: List<String>,
        )

        private fun parseFile(text: String): RawFile {
            val header = HashMap<String, String>()
            val sections = LinkedHashMap<String, MutableList<List<String>>>()
            val problems = ArrayList<String>()
            var current: MutableList<List<String>>? = null
            text.lineSequence().forEachIndexed { index, rawLine ->
                val line = stripComment(rawLine).trim()
                if (line.isEmpty()) return@forEachIndexed
                if (line.startsWith("[") && line.endsWith("]")) {
                    current = sections.getOrPut(line.substring(1, line.length - 1).trim()) { ArrayList() }
                    return@forEachIndexed
                }
                val tokens = line.split(Regex("\\s+"))
                val section = current
                if (section == null) {
                    if (tokens.size >= 3 && tokens[1] == "=") header[tokens[0]] = tokens.drop(2).joinToString(" ")
                    else problems += "line ${index + 1}: expected \"name = value\""
                } else {
                    section += tokens
                }
            }
            return RawFile(header, sections, problems)
        }

        /** A '#' starts a comment unless escaped as "\#". */
        private fun stripComment(line: String): String {
            var i = 0
            while (i < line.length) {
                when (line[i]) {
                    '\\' -> i++
                    '#' -> return line.substring(0, i)
                }
                i++
            }
            return line
        }
    }
}
