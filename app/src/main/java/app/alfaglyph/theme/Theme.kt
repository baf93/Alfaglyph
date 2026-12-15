package app.alfaglyph.theme

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import java.util.Locale

/**
 * A keyboard theme, read from a plain "key = value" text file (format in
 * assets/themes/README.md). Missing or wrong values fall back to the
 * defaults below and are listed in [problems]: a theme never breaks the keyboard.
 */
class Theme(
    val id: String,
    val name: String,
    val background: Int,
    val strip: Int,
    val stripText: Int,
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
    val border: Int,
    val radiusDp: Float,
    val gapDp: Float,
    val textScale: Float,
    val problems: List<String>,
) {
    companion object {
        const val AUTO = "auto"

        /** Built-in themes, in the order shown in the settings. */
        val BUILT_IN = listOf("light", "dark", "black", "system", "contrast", "sand", "ocean", "forest", "rose")

        fun load(context: Context, id: String): Theme {
            val realId = if (id == AUTO) autoId(context) else id
            val text = runCatching {
                context.assets.open("themes/$realId.txt").bufferedReader().readText()
            }.getOrNull() ?: return parse(context, "light", readAsset(context, "light"))
            return parse(context, realId, text)
        }

        fun autoId(context: Context): String {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            return if (night == Configuration.UI_MODE_NIGHT_YES) "dark" else "light"
        }

        /** The theme's name in the user's language, without parsing the whole file. */
        fun displayName(context: Context, id: String): String {
            val values = readValues(readAsset(context, id))
            return localized(values, "name") ?: id
        }

        private fun readAsset(context: Context, id: String) =
            context.assets.open("themes/$id.txt").bufferedReader().readText()

        fun parse(context: Context, id: String, text: String): Theme {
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
            val theme = Theme(
                id = id,
                name = localized(values, "name").also { values.keys.filter { it.startsWith("name") }.forEach { known += it } } ?: id,
                background = background,
                strip = color("strip", background),
                stripText = color("strip.text", keyText),
                key = key,
                keyText = keyText,
                keyHint = color("key.hint", withAlpha(keyText, 0.45f)),
                keyPressed = color("key.pressed", special),
                special = special,
                specialText = specialText,
                action = action,
                actionText = color("action.text", Color.WHITE),
                preview = color("preview", key),
                previewText = color("preview.text", keyText),
                popup = popup,
                popupText = color("popup.text", keyText),
                popupSelected = color("popup.selected", action),
                popupSelectedText = color("popup.selected.text", Color.WHITE),
                shadow = color("shadow", Color.TRANSPARENT),
                border = color("border", Color.TRANSPARENT),
                radiusDp = number("key.radius", 6f, 0f..40f),
                gapDp = number("key.gap", 3f, 0f..12f),
                textScale = number("text.size", 100f, 50f..200f) / 100f,
                problems = problems,
            )
            values.keys.filter { it !in known }.forEach { problems += "unknown setting \"$it\"" }
            return theme
        }

        private fun readValues(text: String): Map<String, String> {
            val values = LinkedHashMap<String, String>()
            text.lineSequence().forEach { raw ->
                // Colours start with '#', so a comment is a '#' at the start of a line or after a space.
                val trimmed = raw.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
                val clean = trimmed.replace(Regex("\\s+#(\\s.*)?$"), "").trim()
                val eq = clean.indexOf('=')
                if (eq > 0) values[clean.substring(0, eq).trim()] = clean.substring(eq + 1).trim()
            }
            return values
        }

        private fun localized(values: Map<String, String>, key: String): String? {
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
                } else if (option.startsWith("#") && (option.length == 7 || option.length == 9)) {
                    runCatching { Color.parseColor(option) }.getOrNull()?.let { return it }
                }
            }
            return null
        }

        private fun withAlpha(color: Int, alpha: Float): Int =
            Color.argb((Color.alpha(color) * alpha).toInt(), Color.red(color), Color.green(color), Color.blue(color))
    }
}
