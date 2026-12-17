package app.alfaglyph.theme

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import java.io.File
import java.util.Locale

/**
 * A keyboard theme, read from a plain "key = value" text file (format in
 * assets/themes/README.md), optionally with pictures next to it. Missing or
 * wrong values fall back to the defaults below and are listed in [problems]:
 * a theme never breaks the keyboard.
 *
 * Where themes live:
 * - built in, colours only: assets/themes/<id>.txt
 * - built in, with pictures: assets/themes/<id>/theme.txt and the pictures
 * - imported by the user: <device protected files>/themes/<name>/theme.txt and the pictures,
 *   with the id "user.<name>"
 */
class Theme(
    val id: String,
    val name: String,
    val background: Int,
    val strip: Int,
    val stripText: Int,
    /** The suggestion the space bar will write, in a pill. */
    val stripSelected: Int,
    val stripSelectedText: Int,
    /** The bar to move the floating keyboard, and the marks on it. */
    val handle: Int,
    val handleMark: Int,
    val key: Int,
    val keyText: Int,
    val keyHint: Int,
    val keyPressed: Int,
    val special: Int,
    val specialText: Int,
    val action: Int,
    val actionText: Int,
    val preview: Int,
    val previewText: Int,
    val popup: Int,
    val popupText: Int,
    val popupSelected: Int,
    val popupSelectedText: Int,
    val shadow: Int,
    /** Where the shadow falls, in dp: a soft 1 dp below by default, a hard offset for bold themes. */
    val shadowX: Float,
    val shadowY: Float,
    val border: Int,
    val borderWidthDp: Float,
    /** Where the small digit sits on a key: corner, inside (further from the edge) or top (centred). */
    val hintPosition: String,
    val radiusDp: Float,
    val gapDp: Float,
    val textScale: Float,
    /** The font of the labels: one of the phone's own fonts, chosen by family. */
    val typeface: Typeface,
    /** Letters shown in capitals on the keys (what is typed does not change). */
    val upperLabels: Boolean,
    val shape: KeyShape,
    val images: ThemeImages,
    val problems: List<String>,
) {
    companion object {
        const val AUTO = "auto"
        const val USER_PREFIX = "user."
        const val THEME_FILE = "theme.txt"

        /** Built-in themes, in the order shown in the settings. */
        val BUILT_IN = listOf(
            "alfa-dark", "alfa-light", "light", "dark", "black", "system", "contrast", "sand", "ocean", "forest", "rose",
            "minimal", "line", "bubbles", "capsule", "brutal",
            "typewriter", "retro", "mechanical", "neon", "glass", "paper", "pixel",
        )

        /** The theme [id]; if it has no accent of its own, the user's [accent] (see [Accent]). */
        fun load(context: Context, id: String, accent: String = Accent.DEFAULT): Theme {
            val realId = if (id == AUTO) autoId(context) else id
            val files = files(context, realId)
            val text = files?.invoke(THEME_FILE)?.toString(Charsets.UTF_8)
                ?: return parse(context, "light", files(context, "light")!!)
            val values = readValues(text)
            if ("action" in values) return parse(context, realId, files, text)
            val background = values["background"]?.let { parseColor(context, it) } ?: 0xFFE8EAED.toInt()
            val (color, on) = Accent.of(accent).forBackground(background)
            fun hex(c: Int) = "#%08X".format(c)
            val accented = buildString {
                append(text).append("\naction = ").append(hex(color))
                if ("action.text" !in values) append("\naction.text = ").append(hex(on))
                if ("popup.selected" !in values) append("\npopup.selected = ").append(hex(color))
                if ("popup.selected.text" !in values) append("\npopup.selected.text = ").append(hex(on))
                if ("strip.selected" !in values) append("\nstrip.selected = ").append(hex(color))
                if ("strip.selected.text" !in values) append("\nstrip.selected.text = ").append(hex(on))
                append("\n")
            }
            return parse(context, realId, files, accented)
        }

        /** Themes the user imported, oldest first. */
        fun userIds(context: Context): List<String> =
            userDir(context).listFiles { f -> File(f, THEME_FILE).isFile }.orEmpty()
                .sortedBy { it.lastModified() }
                .map { USER_PREFIX + it.name }

        /** Where imported themes are kept: readable before the first unlock, like the keyboard. */
        fun userDir(context: Context): File =
            File(context.createDeviceProtectedStorageContext().filesDir, "themes")

        fun isUser(id: String) = id.startsWith(USER_PREFIX)

        /**
         * A theme's files by name, or null when there is no such theme. Names are plain file
         * names: anything with a path in it is refused, so a theme cannot read outside its folder.
         */
        fun files(context: Context, id: String): ((String) -> ByteArray?)? {
            if (isUser(id)) {
                val dir = File(userDir(context), id.removePrefix(USER_PREFIX))
                if (!File(dir, THEME_FILE).isFile) return null
                return { name -> if (safeName(name)) File(dir, name).takeIf { it.isFile }?.readBytes() else null }
            }
            val assets = context.assets
            if (!safeName(id)) return null
            if (!assets.list("themes/$id").isNullOrEmpty()) {
                return { name -> if (safeName(name)) runCatching { assets.open("themes/$id/$name").use { it.readBytes() } }.getOrNull() else null }
            }
            if (runCatching { assets.open("themes/$id.txt").close() }.isFailure) return null
            return { name -> if (name == THEME_FILE) assets.open("themes/$id.txt").use { it.readBytes() } else null }
        }

        fun safeName(name: String) =
            name.isNotEmpty() && name.length <= 100 && '/' !in name && '\\' !in name && name != "." && name != ".."

        fun autoId(context: Context): String {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            return if (night == Configuration.UI_MODE_NIGHT_YES) "alfa-dark" else "alfa-light"
        }

        /** The theme's name in the user's language, without parsing the whole file. */
        fun displayName(context: Context, id: String): String {
            val text = files(context, id)?.invoke(THEME_FILE)?.toString(Charsets.UTF_8) ?: return id
            return localized(readValues(text), "name") ?: id
        }

        fun parse(
            context: Context,
            id: String,
            files: (String) -> ByteArray?,
            text: String = files(THEME_FILE)?.toString(Charsets.UTF_8).orEmpty(),
        ): Theme {
            val values = readValues(text)
            val problems = ArrayList<String>()
            val known = HashSet<String>()

            fun color(name: String, fallback: Int): Int {
                known += name
                val v = values[name] ?: return fallback
                return parseColor(context, v) ?: fallback.also { problems += "$name: \"$v\" is not a colour" }
            }

            fun number(name: String, fallback: Float, range: ClosedFloatingPointRange<Float>): Float {
                known += name
                val v = values[name] ?: return fallback
                val n = v.removeSuffix("dp").removeSuffix("%").trim().toFloatOrNull()
                return if (n != null && n in range) n else fallback.also { problems += "$name: \"$v\" is not valid" }
            }

            val background = color("background", 0xFFE8EAED.toInt())
            val key = color("key", Color.WHITE)
            val keyText = color("key.text", 0xFF202124.toInt())
            val special = color("special", 0xFFD2D5DA.toInt())
            val specialText = color("special.text", keyText)
            val action = color("action", 0xFF1A73E8.toInt())
            val popup = color("popup", key)
            val actionText = color("action.text", Color.WHITE)
            val stripText = color("strip.text", keyText)
            val theme = Theme(
                id = id,
                name = localized(values, "name").also { values.keys.filter { it.startsWith("name") }.forEach { known += it } } ?: id,
                background = background,
                strip = color("strip", background),
                stripText = stripText,
                stripSelected = color("strip.selected", action),
                stripSelectedText = color("strip.selected.text", actionText),
                handle = color("handle", background),
                handleMark = color("handle.mark", withAlpha(specialText, 0.6f)),
                key = key,
                keyText = keyText,
                keyHint = color("key.hint", withAlpha(keyText, 0.45f)),
                keyPressed = color("key.pressed", special),
                special = special,
                specialText = specialText,
                action = action,
                actionText = actionText,
                preview = color("preview", key),
                previewText = color("preview.text", keyText),
                popup = popup,
                popupText = color("popup.text", keyText),
                popupSelected = color("popup.selected", action),
                popupSelectedText = color("popup.selected.text", Color.WHITE),
                shadow = color("shadow", Color.TRANSPARENT),
                shadowX = number("shadow.x", 0f, -8f..8f),
                shadowY = number("shadow.y", 1f, -8f..8f),
                border = color("border", Color.TRANSPARENT),
                borderWidthDp = number("border.width", 1f, 0.5f..8f),
                hintPosition = choice(values, known, problems, "key.hint.position", listOf("corner", "inside", "top"), "corner"),
                radiusDp = number("key.radius", 6f, 0f..40f),
                gapDp = number("key.gap", 3f, 0f..12f),
                textScale = number("text.size", 100f, 50f..200f) / 100f,
                typeface = font(values, known, problems),
                upperLabels = choice(values, known, problems, "label.case", listOf("lower", "upper"), "lower") == "upper",
                shape = KeyShape.parse(
                    choice(values, known, problems, "key.shape", listOf("rounded", "square", "pill", "circle", "round", "underline", "line"), "rounded"),
                )!!,
                images = ThemeImages.read(values, files, known, problems),
                problems = problems,
            )
            values.keys.filter { it !in known }.forEach { problems += "unknown setting \"$it\"" }
            return theme
        }

        /** Families every Android phone has; anything else would depend on the phone. */
        private val FONTS = mapOf(
            "sans" to "sans-serif",
            "serif" to "serif",
            "mono" to "monospace",
            "condensed" to "sans-serif-condensed",
            "light" to "sans-serif-light",
            "medium" to "sans-serif-medium",
            "casual" to "casual",
            "cursive" to "cursive",
            "serif-mono" to "serif-monospace",
            "smallcaps" to "sans-serif-smallcaps",
        )

        private fun font(values: Map<String, String>, known: MutableSet<String>, problems: MutableList<String>): Typeface {
            val family = choice(values, known, problems, "font", FONTS.keys.toList(), "sans")
            val bold = choice(values, known, problems, "font.bold", listOf("no", "yes"), "no") == "yes"
            return Typeface.create(FONTS[family], if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

        internal fun choice(
            values: Map<String, String>, known: MutableSet<String>, problems: MutableList<String>,
            name: String, options: List<String>, fallback: String,
        ): String {
            known += name
            val v = values[name]?.lowercase() ?: return fallback
            return if (v in options) v else fallback.also { problems += "$name: use ${options.joinToString(", ")}" }
        }

        internal fun readValues(text: String): Map<String, String> {
            val values = LinkedHashMap<String, String>()
            text.lineSequence().forEach { raw ->
                // Colours start with '#', so a comment is a '#' at the start of a line or after a space.
                val trimmed = raw.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
                val clean = trimmed.replace(Regex("\\s+#(\\s.*)?$"), "").trim()
                // "key[=] = equals.png": the name may hold an '=' between brackets.
                val from = if (clean.startsWith("key[")) clean.indexOf(']').coerceAtLeast(0) else 0
                val eq = clean.indexOf('=', from)
                if (eq > 0) values[clean.substring(0, eq).trim()] = clean.substring(eq + 1).trim()
            }
            return values
        }

        internal fun localized(values: Map<String, String>, key: String): String? {
            val lang = Locale.getDefault().language
            return values["$key.$lang"] ?: values[key]
        }

        /**
         * "#RRGGBB", "#AARRGGBB", or a system colour "@system:accent1_600" (Android 12+,
         * the colours of the user's wallpaper) with an optional fallback: "@system:accent1_600 | #1A73E8".
         */
        private fun parseColor(context: Context, value: String): Int? {
            for (option in value.split('|').map { it.trim() }) {
                if (option.startsWith("@system:")) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) continue
                    val name = "system_" + option.removePrefix("@system:")
                    val res = context.resources.getIdentifier(name, "color", "android")
                    if (res != 0) return context.getColor(res)
                } else if (option.startsWith("#") && option.length in setOf(4, 5, 7, 9)) {
                    // "#RGB" and "#ARGB" are short for "#RRGGBB" and "#AARRGGBB", as in CSS.
                    val long = if (option.length <= 5) "#" + option.drop(1).map { "$it$it" }.joinToString("") else option
                    runCatching { Color.parseColor(long) }.getOrNull()?.let { return it }
                }
            }
            return null
        }

        private fun withAlpha(color: Int, alpha: Float): Int =
            Color.argb((Color.alpha(color) * alpha).toInt(), Color.red(color), Color.green(color), Color.blue(color))
    }
}
