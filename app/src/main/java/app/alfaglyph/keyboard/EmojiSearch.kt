package app.alfaglyph.keyboard

import android.content.res.AssetManager
import java.text.Normalizer

/**
 * Finds emoji by their names and keywords (Unicode CLDR, assets/emoji/keywords/<lang>.txt,
 * made by tools/emoji/keywords.py) in the languages the user writes in. Each language is
 * read the first time it is searched. Plain Kotlin: no Android but the assets.
 */
class EmojiSearch(private val read: (String) -> List<String>?) {

    constructor(assets: AssetManager) : this({ lang ->
        kotlin.runCatching { assets.open("emoji/keywords/$lang.txt").bufferedReader().readLines() }.getOrNull()
    })

    private class Entry(val emoji: String, val order: Int, val names: List<String>)

    private val loaded = HashMap<String, List<Entry>?>()

    private fun entries(lang: String): List<Entry>? = loaded.getOrPut(lang) {
        read(lang)?.mapIndexedNotNull { i, line ->
            if (line.startsWith("#")) return@mapIndexedNotNull null
            val tab = line.indexOf('\t')
            if (tab <= 0) null else Entry(line.substring(0, tab), i, line.substring(tab + 1).split('|').map(::fold))
        }
    }

    /**
     * Up to [limit] emoji for [query], best first: a name or keyword that is the query, then
     * one that starts with it, then one with a word that starts with it. With several words
     * in the query, each must start a word of the same name or keyword.
     */
    fun search(query: String, languages: List<String>, limit: Int = 24): List<String> {
        val q = fold(query).trim()
        if (q.isEmpty()) return emptyList()
        val parts = q.split(' ').filter { it.isNotEmpty() }
        val best = LinkedHashMap<String, Pair<Int, Int>>() // emoji → (rank, order)
        for (lang in languages.distinct()) {
            for (e in entries(lang) ?: continue) {
                var rank = Int.MAX_VALUE
                for ((i, name) in e.names.withIndex()) {
                    val r = when {
                        name == q -> 0
                        name.startsWith(q) -> 2
                        parts.all { p -> name.split(' ', '-').any { it.startsWith(p) } } -> 4
                        else -> continue
                    } + if (i == 0) 0 else 1 // the emoji's own name before its keywords
                    if (r < rank) rank = r
                }
                if (rank == Int.MAX_VALUE) continue
                val old = best[e.emoji]
                if (old == null || rank < old.first) best[e.emoji] = rank to e.order
            }
        }
        return best.entries.sortedWith(compareBy({ it.value.first }, { it.value.second })).take(limit).map { it.key }
    }

    companion object {
        private val MARKS = Regex("\\p{Mn}+")

        /** Lower case, without accents: "caffè" is found by "caffe". */
        fun fold(s: String): String = MARKS.replace(Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD), "")
    }
}
