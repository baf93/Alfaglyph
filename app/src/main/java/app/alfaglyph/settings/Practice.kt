package app.alfaglyph.settings

import app.alfaglyph.R

/**
 * The keyboard's gestures, listed on the Gestures page. Those with [practice] can be tried in
 * a field that starts with the text [start] (0: empty), the cursor at its end; [Practice.done]
 * tells when the gesture was done in it; [goal] is what to do there, when the field alone does not say.
 */
enum class Gesture(
    val title: Int, val how: Int, val start: Int = 0, val practice: Boolean = true, val goal: Int = 0,
    /** The name it is turned off by ([Prefs.gestureOn]); null: it cannot be turned off, or has its own setting. */
    val key: String? = null,
) {
    CURSOR(R.string.g_cursor, R.string.g_cursor_how, R.string.g_cursor_text, goal = R.string.g_cursor_goal, key = Prefs.G_CURSOR),
    DELETE_WORDS(R.string.g_delete, R.string.g_delete_how, R.string.g_delete_text, key = Prefs.G_DELETE),
    ACCENTS(R.string.g_accent, R.string.g_accent_how),
    QUICK_SYMBOL(R.string.g_symbol, R.string.g_symbol_how, key = Prefs.G_SYMBOL),
    CAPS_LOCK(R.string.g_caps, R.string.g_caps_how, goal = R.string.g_caps_goal, key = Prefs.G_CAPS),
    SWIPE(R.string.g_swipe, R.string.g_swipe_how),
    SELECT(R.string.g_select, R.string.g_select_how, practice = false, key = Prefs.G_SELECT),
    LAYOUTS(R.string.g_layouts, R.string.g_layouts_how, practice = false, key = Prefs.G_LAYOUTS),
    UNDO(R.string.g_undo, R.string.g_undo_how, practice = false, key = Prefs.G_UNDO),
    PERIOD(R.string.g_period, R.string.g_period_how, practice = false),
    MENU(R.string.g_menu, R.string.g_menu_how, practice = false),
    EMOJI_TONES(R.string.g_tones, R.string.g_tones_how, practice = false),
    CLIPBOARD(R.string.g_clip, R.string.g_clip_how, practice = false),
}

/** Whether [g] is on: SWIPE and PERIOD have settings of their own, a few cannot be turned off. */
fun Prefs.isOn(g: Gesture): Boolean = when (g) {
    Gesture.SWIPE -> swipe
    Gesture.PERIOD -> doubleSpacePeriod
    else -> g.key == null || gestureOn(g.key)
}

fun Prefs.set(g: Gesture, on: Boolean) = when (g) {
    Gesture.SWIPE -> swipe = on
    Gesture.PERIOD -> doubleSpacePeriod = on
    else -> g.key?.let { setGesture(it, on) } ?: Unit
}

/** Whether [g] has a switch. */
val Gesture.switchable get() = key != null || this == Gesture.SWIPE || this == Gesture.PERIOD

object Practice {
    /**
     * Whether [g] was just done in the practice field: it changed from [before] to [text],
     * the cursor is at [cursor], and it started as [start] with the cursor at its end.
     * Each check looks for what only the gesture does in one step: a held delete removes one
     * letter at a time, a word slid over the letters arrives whole.
     */
    fun done(g: Gesture, start: String, before: String, text: String, cursor: Int): Boolean = when (g) {
        Gesture.CURSOR -> text == start && start.length - cursor >= 4
        Gesture.DELETE_WORDS -> before.length - text.length >= 3
        Gesture.ACCENTS -> text.any { it.isLetter() && it.code > 0x7F }
        Gesture.QUICK_SYMBOL -> text.any { !it.isLetter() && !it.isWhitespace() && it != '.' && it != ',' }
        Gesture.CAPS_LOCK -> CAPITALS.containsMatchIn(text)
        Gesture.SWIPE -> text.count { it.isLetter() } - before.count { it.isLetter() } >= 3
        else -> false
    }

    private val CAPITALS = Regex("\\p{Lu}{3}")
}
