package app.alfaglyph.theme

import android.graphics.Color

/**
 * The accent colour the user chooses: the enter key, the chosen long-press alternative and
 * the suggestion the space will write. It colours every theme that has no accent of its own
 * (no `action` in its file), the default Alfaglyph themes first of all; a theme that sets
 * its own, built in or imported, keeps it. Each preset has a shade for dark themes and one
 * for light themes, with a readable text colour; the user may also pick any colour ("#RRGGBB").
 */
class Accent(
    val id: String,
    val dark: Int,
    val onDark: Int,
    val light: Int,
    val onLight: Int,
) {
    /** The colour and its text colour for a theme with this background. */
    fun forBackground(background: Int): Pair<Int, Int> =
        if (luminance(background) < 0.4) dark to onDark else light to onLight

    companion object {
        const val DEFAULT = "teal"

        val ALL = listOf(
            // Matte teal, the default.
            Accent("teal", 0xFF5FB8A6.toInt(), 0xFF0A201C.toInt(), 0xFF2F8F7E.toInt(), 0xFFFFFFFF.toInt()),
            Accent("vermilion", 0xFFFF6A4D.toInt(), 0xFF1E0C07.toInt(), 0xFFE8502F.toInt(), 0xFFFFFFFF.toInt()),
            Accent("amber", 0xFFFFB547.toInt(), 0xFF2A1E00.toInt(), 0xFFE59400.toInt(), 0xFF2A1E00.toInt()),
            Accent("lime", 0xFFC8F04B.toInt(), 0xFF1A2200.toInt(), 0xFFB8E636.toInt(), 0xFF1A2200.toInt()),
            Accent("blue", 0xFF6FB4FF.toInt(), 0xFF0A1B33.toInt(), 0xFF1A73E8.toInt(), 0xFFFFFFFF.toInt()),
            Accent("violet", 0xFF9D8CFF.toInt(), 0xFF150F33.toInt(), 0xFF5B47E0.toInt(), 0xFFFFFFFF.toInt()),
            Accent("pink", 0xFFFF7FB0.toInt(), 0xFF33081A.toInt(), 0xFFD63A7A.toInt(), 0xFFFFFFFF.toInt()),
            Accent("graphite", 0xFFE8E4DE.toInt(), 0xFF1B1A1F.toInt(), 0xFF3A3740.toInt(), 0xFFFFFFFF.toInt()),
        )

        fun isCustom(id: String) = id.startsWith("#")

        /** A preset by id, or the user's own colour ("#RRGGBB"); anything else is the default. */
        fun of(id: String): Accent {
            ALL.firstOrNull { it.id == id }?.let { return it }
            if (isCustom(id)) {
                val c = runCatching { Color.parseColor(id) }.getOrNull()
                if (c != null) {
                    val on = textOn(c)
                    return Accent(id, c, on, c, on)
                }
            }
            return ALL.first()
        }

        /** Near black on light colours, white on dark ones. */
        fun textOn(color: Int): Int = if (luminance(color) > 0.45) 0xFF141414.toInt() else Color.WHITE

        fun luminance(c: Int): Double {
            fun ch(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }
            return 0.2126 * ch(Color.red(c)) + 0.7152 * ch(Color.green(c)) + 0.0722 * ch(Color.blue(c))
        }
    }
}
