package app.alfaglyph.dict

import android.content.Context
import android.os.UserManager
import java.io.File

/**
 * Text shortcuts the user writes down: a short word ("indir") and the text it stands for
 * (a whole address). Typing the short word offers the text in the strip. Kept only on the
 * phone, in credential-encrypted storage (they may hold an address or a phone number).
 *
 * File shortcuts.txt, one per line: short word, TAB, text with "\n" for new lines and "\\"
 * for a backslash.
 */
object Shortcuts {
    private const val FILE = "shortcuts.txt"

    fun file(context: Context) = File(context.filesDir, FILE)

    /** Short word (lower case) to text, in the order written; empty while the phone is locked. */
    fun load(context: Context): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        val um = context.getSystemService(UserManager::class.java)
        if (um != null && !um.isUserUnlocked) return out
        val f = file(context)
        if (!f.isFile) return out
        runCatching {
            f.forEachLine { line ->
                val tab = line.indexOf('\t')
                if (tab > 0) out[line.substring(0, tab)] = unescape(line.substring(tab + 1))
            }
        }
        return out
    }

    fun save(context: Context, all: Map<String, String>) {
        val text = all.entries.joinToString("") { (k, v) -> "$k\t${escape(v)}\n" }
        val f = file(context)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(f)
    }

    /** A short word is one word: letters, digits, no spaces, lower case. */
    fun key(raw: String): String? = raw.trim().lowercase().takeIf { it.isNotEmpty() && it.all { c -> c.isLetterOrDigit() } }

    private fun escape(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", " ")
    private fun unescape(s: String): String {
        val b = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) { b.append(if (s[i + 1] == 'n') '\n' else s[i + 1]); i += 2 } else { b.append(c); i++ }
        }
        return b.toString()
    }
}
