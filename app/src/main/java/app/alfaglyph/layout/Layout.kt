package app.alfaglyph.layout

import android.content.res.AssetManager

/** What a key does. Only [CHAR] keys type their text. */
enum class KeyType { CHAR, SHIFT, DELETE, ENTER, SPACE, GLOBE, SYMBOLS, SYMBOLS2, LETTERS }

class Key(
    val type: KeyType,
    val text: String,
    val width: Float,
    var longPress: List<String> = emptyList(),
)

class Page(val rows: List<List<Key>>) {
    val maxUnits: Float = rows.maxOfOrNull { row -> row.sumOf { it.width.toDouble() }.toFloat() } ?: 0f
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
    val pages: Map<String, Page>,
    val problems: List<String>,
) {
    fun page(name: String): Page = pages[name] ?: pages.getValue(LETTERS)

    companion object {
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
        )

        fun load(assets: AssetManager, id: String): Layout {
            val raw = parseFile(assets.open("layouts/$id.txt").bufferedReader().readText())
            val problems = raw.problems.toMutableList()
            // Sections of the base file first, then the layout's own ones on top.
            val sections = LinkedHashMap<String, List<List<String>>>()
            raw.header["base"]?.let { base ->
                runCatching { parseFile(assets.open("layouts/$base.txt").bufferedReader().readText()) }
                    .onSuccess { sections.putAll(it.sections); problems += it.problems.map { p -> "$base: $p" } }
                    .onFailure { problems += "base \"$base\" not found" }
            }
            sections.putAll(raw.sections)

            val longPress = HashMap<String, List<String>>()
            sections.remove("long")?.forEach { line ->
                if (line.size >= 3 && line[1] == "=") longPress[line[0]] = line.drop(2)
                else problems += "long: \"${line.joinToString(" ")}\" should be \"key = alternatives\""
            }

            val pages = LinkedHashMap<String, Page>()
            for ((name, lines) in sections) {
                val rows = lines.map { tokens -> tokens.mapNotNull { parseKey(it, problems) } }
                rows.flatten().forEach { key -> if (key.type == KeyType.CHAR) key.longPress = longPress[key.text].orEmpty() }
                pages[name] = Page(rows)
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
