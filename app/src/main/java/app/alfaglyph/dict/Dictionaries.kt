package app.alfaglyph.dict

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.net.Uri
import android.provider.OpenableColumns
import app.alfaglyph.R
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.Locale

/**
 * Where each language's dictionary (`.dict`, the words) and next-word table (`.next`) come from.
 *
 * - **Resources of the language**: `res/raw-b+<lang>/words.dict` and `next_words.next`, made by
 *   the build from app/dictionaries. Play splits an app bundle's resources by language and
 *   installs only those of the phone's languages, adding the others when a language is added
 *   to the phone: each person downloads only their dictionaries, with no Play library.
 *   English, a default language for everyone, is in the base instead (`res/raw/en_words.dict`).
 * - **Imported files**, chosen in the settings: the same files from the GitHub releases, for
 *   the F-Droid version and for languages one doesn't want among the phone's. They come first.
 *
 * The files are memory-mapped, never read whole.
 */
object Dictionaries {
    private const val DIR = "dict"
    private const val MAX_BYTES = 64L shl 20
    private const val NONE = 4L
    private val CODE = Regex("[a-z]{2,3}")

    /** Changes when a dictionary is imported or removed: whoever keeps one open reads it again. */
    @Volatile var generation = 0
        private set

    private var availableMemo: Pair<Int, Set<String>>? = null

    /** The imported files; in storage readable before the phone is unlocked, like the settings. */
    private fun dir(context: Context) = File(context.createDeviceProtectedStorageContext().filesDir, DIR)

    fun dictionary(context: Context, language: String): Dictionary? =
        map(context, language, "dict", if (language == "en") R.raw.en_words else R.raw.words)?.let { runCatching { Dictionary.of(language, it) }.getOrNull() }

    /** The neural model of the next word ([LanguageModel]), for the languages that have one. */
    fun languageModel(context: Context, language: String): LanguageModel? =
        map(context, language, "lm", if (language == "en") R.raw.en_language_model else R.raw.language_model)?.let { LanguageModel.of(it) }

    fun nextWords(context: Context, language: String): NextWords? =
        map(context, language, "next", if (language == "en") R.raw.en_next_words else R.raw.next_words)?.let { runCatching { NextWords.of(it) }.getOrNull() }

    /** The languages among [candidates] (and the imported ones) that have a dictionary. */
    @Synchronized
    fun available(context: Context, candidates: Collection<String>): Set<String> {
        availableMemo?.let { (gen, set) -> if (gen == generation) return set }
        val set = (candidates.toSet() + imported(context)).filter { has(context, it) }.toSet()
        availableMemo = generation to set
        return set
    }

    /** The languages with an imported dictionary. */
    fun imported(context: Context): List<String> =
        dir(context).listFiles().orEmpty().filter { it.extension == "dict" }.map { it.nameWithoutExtension }.sorted()

    private fun has(context: Context, language: String): Boolean =
        File(dir(context), "$language.dict").isFile ||
            runCatching {
                resources(context, language).openRawResourceFd(if (language == "en") R.raw.en_words else R.raw.words).use { it.length > NONE }
            }.getOrDefault(false)

    /**
     * The app's resources as seen in [language] alone. A language without a dictionary of its
     * own gets the default, a 4-byte "NONE" (aapt2 needs a default), never another language's.
     */
    private fun resources(context: Context, language: String): Resources {
        val config = Configuration(context.resources.configuration)
        config.setLocale(Locale.forLanguageTag(language))
        return context.createConfigurationContext(config).resources
    }

    private fun map(context: Context, language: String, ext: String, id: Int): ByteBuffer? {
        val file = File(dir(context), "$language.$ext")
        if (file.isFile) {
            runCatching { RandomAccessFile(file, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) } }
                .getOrNull()?.let { return it }
        }
        return runCatching {
            resources(context, language).openRawResourceFd(id).use { fd ->
                if (fd.length <= NONE) return null
                FileInputStream(fd.fileDescriptor).channel.use { ch ->
                    ch.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length)
                }
            }
        }.getOrNull()
    }

    /** What an import did with one file. */
    class Imported(val name: String, val language: String?, val problem: String?)

    /**
     * Imports `.dict`, `.next` and `.lm` files. A `.dict` or `.lm` names its language inside; a `.next`
     * takes it from its file name ("lv.next", also "lv (1).next" as browsers save a second
     * copy). Each file is checked (kind, language, size, that the app can read it) before
     * it replaces the one of its language.
     */
    fun import(context: Context, uris: List<Uri>): List<Imported> {
        val out = ArrayList<Imported>()
        val dir = dir(context).apply { mkdirs() }
        for (uri in uris) {
            val name = displayName(context, uri) ?: uri.lastPathSegment ?: "?"
            val result = runCatching {
                val tmp = File(dir, "import.tmp")
                val size = context.contentResolver.openInputStream(uri)!!.use { input ->
                    tmp.outputStream().use { copyAtMost(input, it, MAX_BYTES) }
                }
                try {
                    if (size < 0) return@runCatching Imported(name, null, "too big")
                    val buf = RandomAccessFile(tmp, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) }
                    val magic = if (size >= 4) String(ByteArray(4).also { buf.duplicate().get(it) }, Charsets.US_ASCII) else ""
                    val (language, ext) = when (magic) {
                        "AGD1" -> headerLanguage(buf) to "dict"
                        "AGL1" -> headerLanguage(buf) to "lm"
                        "AGN1" -> Regex("^([a-z]{2,3})\\b").find(name.lowercase(Locale.ROOT))?.groupValues?.get(1) to "next"
                        else -> return@runCatching Imported(name, null, "not a dictionary of this keyboard")
                    }
                    if (language == null || !CODE.matches(language)) return@runCatching Imported(name, null, "no language")
                    val ok = when (ext) {
                        "dict" -> runCatching { Dictionary.of(language, buf).size > 0 }.getOrDefault(false)
                        "lm" -> LanguageModel.of(buf) != null
                        else -> NextWords.of(buf) != null
                    }
                    if (!ok) return@runCatching Imported(name, language, "damaged")
                    val target = File(dir, "$language.$ext")
                    check(tmp.renameTo(target)) { "cannot save" }
                    Imported(name, language, null)
                } finally {
                    tmp.delete()
                }
            }.getOrElse { Imported(name, null, it.message ?: it.javaClass.simpleName) }
            out += result
        }
        generation++
        return out
    }

    /** Removes the imported files; the languages go back to their resources, if any. */
    fun removeImported(context: Context) {
        dir(context).listFiles().orEmpty().forEach { it.delete() }
        generation++
    }

    /** The language written in a `.dict` header: "AGD1", u16 version, u8 length, ASCII. */
    private fun headerLanguage(b: ByteBuffer): String? {
        val buf = b.duplicate().order(ByteOrder.BIG_ENDIAN)
        if (buf.limit() < 8) return null
        val len = buf.get(6).toInt() and 0xFF
        if (len == 0 || buf.limit() < 7 + len) return null
        return String(ByteArray(len) { buf.get(7 + it) }, Charsets.US_ASCII)
    }

    /** Copies at most [max] bytes; -1 if there were more. */
    private fun copyAtMost(input: java.io.InputStream, output: java.io.OutputStream, max: Long): Long {
        val b = ByteArray(1 shl 16)
        var total = 0L
        while (true) {
            val n = input.read(b)
            if (n < 0) return total
            total += n
            if (total > max) return -1
            output.write(b, 0, n)
        }
    }

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
