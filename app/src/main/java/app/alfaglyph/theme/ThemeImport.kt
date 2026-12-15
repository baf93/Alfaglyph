package app.alfaglyph.theme

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Copies a theme the user picked into the app's own storage: a single theme
 * file, or a .zip with the theme file and its pictures. Only the file's
 * contents are read, through the system file picker: no permission is needed.
 */
object ThemeImport {

    class Result(val id: String?, val name: String?, val problems: List<String>)

    private const val MAX_ZIP_FILES = 150
    private const val MAX_TOTAL_BYTES = 16 * 1024 * 1024
    private val PICTURE = Regex(".*\\.(png|jpe?g|webp)$", RegexOption.IGNORE_CASE)

    fun import(context: Context, uri: Uri): Result {
        val files = LinkedHashMap<String, ByteArray>()
        val problems = ArrayList<String>()
        val head = context.contentResolver.openInputStream(uri)?.use { input ->
            val buffered = input.buffered()
            buffered.mark(4)
            val magic = ByteArray(4).also { buffered.read(it) }
            buffered.reset()
            if (magic[0] == 'P'.code.toByte() && magic[1] == 'K'.code.toByte()) {
                readZip(buffered, files, problems)
                "zip"
            } else {
                files[Theme.THEME_FILE] = readLimited(buffered, ThemeImages.MAX_FILE_BYTES) ?: return fail("the file is too large")
                "text"
            }
        } ?: return fail("the file could not be opened")

        // The theme file: theme.txt, or else the only .txt in the archive.
        if (head == "zip" && Theme.THEME_FILE !in files) {
            val texts = files.keys.filter { it.endsWith(".txt", ignoreCase = true) }
            if (texts.size != 1) return fail("the archive needs a file named theme.txt")
            files[Theme.THEME_FILE] = files.remove(texts[0])!!
        }
        val text = files[Theme.THEME_FILE]!!.toString(Charsets.UTF_8)
        if ('\u0000' in text) return fail("this is not a theme file")

        val theme = Theme.parse(context, "import", { files[it] }, text)
        problems += theme.problems
        val name = theme.name.takeIf { it != "import" } ?: "Theme"

        val dir = newFolder(context, name)
        dir.mkdirs()
        for ((file, bytes) in files) File(dir, file).writeBytes(bytes)
        return Result(Theme.USER_PREFIX + dir.name, name, problems)
    }

    fun delete(context: Context, id: String) {
        if (!Theme.isUser(id)) return
        val name = id.removePrefix(Theme.USER_PREFIX)
        if (!Theme.safeName(name)) return
        File(Theme.userDir(context), name).deleteRecursively()
    }

    private fun fail(why: String) = Result(null, null, listOf(why))

    private fun readZip(input: InputStream, files: MutableMap<String, ByteArray>, problems: MutableList<String>) {
        var total = 0
        ZipInputStream(input).use { zip ->
            var count = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                if (++count > MAX_ZIP_FILES) { problems += "too many files in the archive"; break }
                // Only the file's own name counts: folders inside the archive are flattened,
                // so nothing can be written outside the theme's folder.
                val name = entry.name.substringAfterLast('/').substringAfterLast('\\')
                if (entry.name.contains("__MACOSX") || name.startsWith(".") || !Theme.safeName(name)) continue
                if (!name.endsWith(".txt", ignoreCase = true) && !PICTURE.matches(name)) {
                    problems += "\"$name\" skipped: only .txt and pictures are kept"
                    continue
                }
                val bytes = readLimited(zip, ThemeImages.MAX_FILE_BYTES)
                if (bytes == null) { problems += "\"$name\" is larger than 2 MB"; continue }
                total += bytes.size
                if (total > MAX_TOTAL_BYTES) { problems += "the archive is larger than 16 MB"; break }
                files[name] = bytes
            }
        }
    }

    /** Reads at most [limit] bytes; null when there is more. */
    private fun readLimited(input: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > limit) return null
        }
        return out.toByteArray()
    }

    private fun newFolder(context: Context, name: String): File {
        val base = name.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-').take(40).ifEmpty { "theme" }
        val root = Theme.userDir(context)
        var dir = File(root, base)
        var n = 2
        while (dir.exists()) dir = File(root, "$base-${n++}")
        return dir
    }
}
