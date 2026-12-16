package app.alfaglyph.backup

import android.content.Context
import android.net.Uri
import app.alfaglyph.settings.Prefs
import app.alfaglyph.theme.Theme
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Exports everything the user made of the keyboard (settings, imported themes, what it
 * learned) to a file they choose, encrypted with a password they choose, and imports it
 * back on this phone or another. No cloud. Android's own crypto, no library:
 * PBKDF2-HMAC-SHA256 (200,000 rounds) makes a key from the password, AES-256-GCM encrypts
 * and checks the file.
 *
 * Format: "AGB1", 16 bytes salt, 12 bytes IV, then encrypted (with GCM's 16-byte tag) a
 * zip holding settings.json (the settings, each as {"t": type, "v": value}),
 * learned.txt (see [app.alfaglyph.dict.UserModel]), shortcuts.txt (see
 * [app.alfaglyph.dict.Shortcuts]) and themes/<folder>/<file>.
 */
object BackupFile {
    private val MAGIC = "AGB1".toByteArray()
    private const val ROUNDS = 200_000
    private const val MAX_SIZE = 64 shl 20

    class WrongPassword : Exception()
    class NotOurs : Exception()

    /** Settings that are signals between the screens, not choices: not exported. */
    private val SIGNALS = setOf(Prefs.FORGOTTEN, Prefs.RELOAD_LEARNED, Prefs.SHORTCUTS)

    private fun learned(context: Context) = File(context.filesDir, "learned.txt")

    fun export(context: Context, uri: Uri, password: CharArray) {
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use { z ->
            fun put(name: String, bytes: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() }
            put("settings.json", settingsJson(Prefs(context)).toByteArray())
            learned(context).takeIf { it.isFile }?.let { put("learned.txt", it.readBytes()) }
            app.alfaglyph.dict.Shortcuts.file(context).takeIf { it.isFile }?.let { put("shortcuts.txt", it.readBytes()) }
            val themes = Theme.userDir(context)
            themes.walkTopDown().filter { it.isFile }.forEach { put("themes/" + it.relativeTo(themes).path, it.readBytes()) }
        }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
        val out = MAGIC + salt + iv + c.doFinal(zip.toByteArray())
        context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(out) }
    }

    /**
     * Replaces settings, imported themes and what was learned with the file's content.
     * Nothing is changed unless the whole file reads well.
     */
    fun import(context: Context, uri: Uri, password: CharArray) {
        val all = context.contentResolver.openInputStream(uri)!!.use { readAtMost(it, MAX_SIZE + 64) } ?: throw NotOurs()
        if (all.size < 4 + 16 + 12 + 16 || !all.copyOfRange(0, 4).contentEquals(MAGIC)) throw NotOurs()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(password, all.copyOfRange(4, 20)), GCMParameterSpec(128, all.copyOfRange(20, 32)))
        val plain = try { c.doFinal(all, 32, all.size - 32) } catch (_: javax.crypto.AEADBadTagException) { throw WrongPassword() }

        // Read everything first.
        var settings: JSONObject? = null
        var learnedText: ByteArray? = null
        var shortcutsText: ByteArray? = null
        val themes = LinkedHashMap<String, ByteArray>()
        var total = 0
        ZipInputStream(ByteArrayInputStream(plain)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                // Never more than the limit in memory, however much an entry claims to unpack to.
                val bytes = readAtMost(z, MAX_SIZE - total) ?: throw NotOurs()
                total += bytes.size
                when {
                    e.name == "settings.json" -> settings = JSONObject(String(bytes))
                    e.name == "learned.txt" -> learnedText = bytes
                    e.name == "shortcuts.txt" -> shortcutsText = bytes
                    e.name.startsWith("themes/") -> {
                        val rel = e.name.removePrefix("themes/")
                        // Only "folder/file" inside the themes folder: nothing may climb out of it.
                        val parts = rel.split('/')
                        if (parts.size != 2 || parts.any { it.isEmpty() || it == "." || it == ".." }) throw NotOurs()
                        themes[rel] = bytes
                    }
                }
            }
        }
        val s = settings ?: throw NotOurs()

        // Then put it in place.
        val dir = Theme.userDir(context)
        dir.deleteRecursively()
        for ((rel, bytes) in themes) File(dir, rel).also { it.parentFile?.mkdirs() }.writeBytes(bytes)
        val f = learned(context)
        val text = learnedText
        if (text != null) {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeBytes(text)
            tmp.renameTo(f)
        } else f.delete()
        val sf = app.alfaglyph.dict.Shortcuts.file(context)
        val sc = shortcutsText
        if (sc != null) sf.writeBytes(sc) else sf.delete()
        val prefs = Prefs(context)
        val e = prefs.raw.edit()
        for (k in prefs.raw.all.keys) if (k !in SIGNALS) e.remove(k)
        for (k in s.keys()) {
            if (k in SIGNALS) continue
            val o = s.getJSONObject(k)
            when (o.getString("t")) {
                "s" -> e.putString(k, o.getString("v"))
                "i" -> e.putInt(k, o.getInt("v"))
                "l" -> e.putLong(k, o.getLong("v"))
                "b" -> e.putBoolean(k, o.getBoolean("v"))
                "f" -> e.putFloat(k, o.getDouble("v").toFloat())
                "set" -> e.putStringSet(k, o.getJSONArray("v").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() })
            }
        }
        e.commit()
        prefs.reloadLearned()
    }

    private fun settingsJson(prefs: Prefs): String {
        val out = JSONObject()
        for ((k, v) in prefs.raw.all) {
            if (k in SIGNALS || v == null) continue
            out.put(k, when (v) {
                is String -> JSONObject().put("t", "s").put("v", v)
                is Int -> JSONObject().put("t", "i").put("v", v)
                is Long -> JSONObject().put("t", "l").put("v", v)
                is Boolean -> JSONObject().put("t", "b").put("v", v)
                is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                is Set<*> -> JSONObject().put("t", "set").put("v", JSONArray(v.map { it.toString() }))
                else -> continue
            })
        }
        return out.toString(1)
    }

    /** All of [input], or null if it is longer than [limit] bytes. */
    private fun readAtMost(input: java.io.InputStream, limit: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(1 shl 16)
        while (true) {
            val n = input.read(buf)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > limit) return null
            out.write(buf, 0, n)
        }
    }

    private fun key(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, ROUNDS, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(bytes, "AES")
    }
}
