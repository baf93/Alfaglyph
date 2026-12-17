package app.alfaglyph.settings

import android.content.Context
import android.content.SharedPreferences
import app.alfaglyph.layout.Layout
import app.alfaglyph.theme.Theme

/**
 * Settings, kept in device-protected storage so that the keyboard works with
 * the same settings before the first unlock after a reboot (Direct Boot).
 * They hold no personal data.
 */
class Prefs(context: Context) {
    val raw: SharedPreferences = context.createDeviceProtectedStorageContext()
        .getSharedPreferences("settings", Context.MODE_PRIVATE)

    var theme: String
        get() = raw.getString(THEME, Theme.AUTO) ?: Theme.AUTO
        set(v) = raw.edit().putString(THEME, v).apply()

    /** Accent colour of the default themes: an id from [app.alfaglyph.theme.Accent]. */
    var accent: String
        get() = raw.getString(ACCENT, app.alfaglyph.theme.Accent.DEFAULT) ?: app.alfaglyph.theme.Accent.DEFAULT
        set(v) = raw.edit().putString(ACCENT, v).apply()

    /** Keyboard height, in percent of the automatic height. */
    var heightPercent: Int
        get() = raw.getInt(HEIGHT, 100)
        set(v) = raw.edit().putInt(HEIGHT, v).apply()

    var vibration: Boolean
        get() = raw.getBoolean(VIBRATION, true)
        set(v) = raw.edit().putBoolean(VIBRATION, v).apply()

    var sound: Boolean
        get() = raw.getBoolean(SOUND, false)
        set(v) = raw.edit().putBoolean(SOUND, v).apply()

    /** Learn from what the user writes (kept only on the phone, see [app.alfaglyph.dict.UserModel]). */
    var learn: Boolean
        get() = raw.getBoolean(LEARN, true)
        set(v) = raw.edit().putBoolean(LEARN, v).apply()

    /** Learned words not written for this many days are forgotten; 0 keeps them all. */
    var learnExpiry: Int
        get() = raw.getInt(LEARN_EXPIRY, 365)
        set(v) = raw.edit().putInt(LEARN_EXPIRY, v).apply()

    /** Until when (System.currentTimeMillis) the keyboard learns nothing: private mode; 0 off. */
    var pauseUntil: Long
        get() = raw.getLong(PAUSE_UNTIL, 0L)
        set(v) = raw.edit().putLong(PAUSE_UNTIL, v).apply()

    /** Include settings and what was learned in Android's encrypted backup (see [app.alfaglyph.backup.Backup]). */
    var backup: Boolean
        get() = raw.getBoolean(BACKUP, false)
        set(v) = raw.edit().putBoolean(BACKUP, v).apply()

    /** Show passwords copied from a password manager in clear on the clipboard page (else as dots). */
    /** Size of the keyboard's letters, in percent: on its own, not following the system font size. */
    var textPercent: Int
        get() = raw.getInt(TEXT_SIZE, 90)
        set(v) = raw.edit().putInt(TEXT_SIZE, v).apply()

    var clipPasswords: Boolean
        get() = raw.getBoolean(CLIP_PASSWORDS, false)
        set(v) = raw.edit().putBoolean(CLIP_PASSWORDS, v).apply()

    /** Bumped when the user deletes what was learned: the keyboard drops its copy. */
    fun forgetLearned() = raw.edit().putLong(FORGOTTEN, System.currentTimeMillis()).apply()

    /** Bumped when the text shortcuts change in the settings: the keyboard reads them again. */
    fun shortcutsChanged() = raw.edit().putLong(SHORTCUTS, System.currentTimeMillis()).apply()

    /** Bumped when a file of what was learned is imported: the keyboard reads it again. */
    fun reloadLearned() = raw.edit().putLong(RELOAD_LEARNED, System.currentTimeMillis()).apply()

    var doubleSpacePeriod: Boolean
        get() = raw.getBoolean(DOUBLE_SPACE, true)
        set(v) = raw.edit().putBoolean(DOUBLE_SPACE, v).apply()

    var autoCaps: Boolean
        get() = raw.getBoolean(AUTO_CAPS, true)
        set(v) = raw.edit().putBoolean(AUTO_CAPS, v).apply()

    private val assets = context.assets
    private val appContext: Context = context.applicationContext ?: context

    /** Layouts that exist in this version of the app (a saved one may have been renamed). */
    private val known: Set<String> by lazy { Layout.available(assets).map { it.id }.toSet() }

    /**
     * The languages that can be chosen: those with a dictionary in the app (more come as
     * dictionaries are made). The others are written with their layouts, without suggestions.
     */
    private val layoutLanguages: List<String> by lazy { Layout.languages(assets) }
    private val knownLanguages: Set<String>
        get() {
            val dictionaries = app.alfaglyph.dict.Dictionaries.available(appContext, layoutLanguages.map { it.substringBefore('-') })
            return layoutLanguages.filter { it.substringBefore('-') in dictionaries }.toSet()
        }
    private var languagesMemo: Triple<String?, String, List<String>>? = null
    private var memoGeneration = -1
    private var layoutsMemo: Triple<String?, List<String>, List<String>>? = null

    /**
     * The languages the keyboard recognises while you write (case rules now; suggestions
     * and corrections later). Not tied to a layout. Never empty: by default the phone's
     * language plus English.
     */
    val choosableLanguages: List<String> get() = knownLanguages.toList()

    var languages: List<String>
        get() {
            // Read at every key, several times: worked out again only when the setting changes.
            val stored = raw.getString(LANGUAGES, null)
            val phone = java.util.Locale.getDefault().language
            val gen = app.alfaglyph.dict.Dictionaries.generation
            if (gen != memoGeneration) { languagesMemo = null; memoGeneration = gen }
            languagesMemo?.let { (s, ph, list) -> if (s == stored && ph == phone) return list }
            val list = stored?.split(',')?.filter { it in knownLanguages }?.ifEmpty { null }
                ?: listOf(phone, "en").filter { it in knownLanguages }.distinct().ifEmpty { listOf("en") }
            languagesMemo = Triple(stored, phone, list)
            return list
        }
        set(v) = raw.edit().putString(LANGUAGES, v.joinToString(",")).apply()

    /** The layouts the user switches between, in order; never empty. By default, those made for [languages]. */
    var layouts: List<String>
        get() {
            val stored = raw.getString(LAYOUTS, null)
            val langs = languages
            layoutsMemo?.let { (s, l, list) -> if (s == stored && l === langs) return list }
            // By default the layouts of the chosen languages and of the phone's, even without a dictionary.
            val list = stored?.split(',')?.filter { it in known }?.ifEmpty { null }
                ?: Layout.suited(assets, (langs + java.util.Locale.getDefault().language).distinct())
            layoutsMemo = Triple(stored, langs, list)
            return list
        }
        set(v) = raw.edit().putString(LAYOUTS, v.joinToString(",")).apply()

    /** The layout in use now, one of [layouts]. */
    var layout: String
        get() = raw.getString(LAYOUT, null)?.takeIf { it in layouts } ?: layouts.first()
        set(v) = raw.edit().putString(LAYOUT, v).apply()

    /** Each app gets back the layout last used in it ([AppLayouts]). */
    var layoutPerApp: Boolean
        get() = raw.getBoolean(LAYOUT_PER_APP, true)
        set(v) = raw.edit().putBoolean(LAYOUT_PER_APP, v).apply()

    /** A backup came back (from Android's backup or a file): the welcome says so, once. */
    var restored: Boolean
        get() = raw.getBoolean(RESTORED, false)
        set(v) = raw.edit().putBoolean(RESTORED, v).apply()

    /** The welcome was seen (or skipped): it shows on the first start only. */
    var welcomed: Boolean
        get() = raw.getBoolean(WELCOMED, false)
        set(v) = raw.edit().putBoolean(WELCOMED, v).apply()

    /** Gestures turned off on the Gestures page, by name ([G_CURSOR] and the others). */
    fun gestureOn(name: String) = name !in raw.getStringSet(GESTURES_OFF, emptySet())!!

    fun setGesture(name: String, on: Boolean) {
        val off = raw.getStringSet(GESTURES_OFF, emptySet())!!.toMutableSet()
        if (on) off -= name else off += name
        raw.edit().putStringSet(GESTURES_OFF, off).apply()
    }

    /** 0–9 in place of the digits of the keyboard's script (Arabic, Persian, Indian scripts…). */
    var westernDigits: Boolean
        get() = raw.getBoolean(WESTERN_DIGITS, false)
        set(v) = raw.edit().putBoolean(WESTERN_DIGITS, v).apply()

    /** A row of digits above the letters. */
    var numberRow: Boolean
        get() = raw.getBoolean(NUMBER_ROW, false)
        set(v) = raw.edit().putBoolean(NUMBER_ROW, v).apply()

    var hints: Boolean
        get() = raw.getBoolean(HINTS, true)
        set(v) = raw.edit().putBoolean(HINTS, v).apply()

    /** Words written by sliding over the letters. */
    var swipe: Boolean
        get() = raw.getBoolean(SWIPE, true)
        set(v) = raw.edit().putBoolean(SWIPE, v).apply()

    /** Automatic correction: 0 off, 1 prudent (default), 2 decisive. */
    var autocorrect: Int
        get() = raw.getInt(AUTOCORRECT, 1).coerceIn(0, 2)
        set(v) = raw.edit().putInt(AUTOCORRECT, v).apply()

    /** How strong the key vibration is, 1 to 100. */
    var vibrationStrength: Int
        get() = raw.getInt(VIBRATION_STRENGTH, 70).coerceIn(1, 100)
        set(v) = raw.edit().putInt(VIBRATION_STRENGTH, v).apply()

    /** Emoji used lately, most recent first. */
    var recentEmoji: List<String>
        get() = raw.getString(RECENT_EMOJI, null)?.split(' ')?.filter { it.isNotEmpty() } ?: emptyList()
        set(v) = raw.edit().putString(RECENT_EMOJI, v.joinToString(" ")).apply()

    /** The keys float over the app instead of sitting at the bottom. */
    var floating: Boolean
        get() = raw.getBoolean(FLOATING, false)
        set(v) = raw.edit().putBoolean(FLOATING, v).apply()

    /** Where the floating keys are: 0 to 1 of the free room, from the left and from the bottom. */
    var floatX: Float
        get() = raw.getFloat(FLOAT_X, 0.5f)
        set(v) = raw.edit().putFloat(FLOAT_X, v).apply()
    var floatY: Float
        get() = raw.getFloat(FLOAT_Y, 0f)
        set(v) = raw.edit().putFloat(FLOAT_Y, v).apply()
    /** Size of the floating keys: 1 the usual, smaller or bigger with the grips. */
    var floatScale: Float
        get() = raw.getFloat(FLOAT_SCALE, 1f)
        set(v) = raw.edit().putFloat(FLOAT_SCALE, v).apply()

    /** Keys on one side for one hand: -1 left, 1 right, 0 off. */
    var oneHand: Int
        get() = raw.getInt(ONE_HAND, 0).coerceIn(-1, 1)
        set(v) {
            // Turning it on again uses the side chosen last time.
            val side = if (v == 2) raw.getInt(ONE_HAND_SIDE, 1) else v
            raw.edit().putInt(ONE_HAND, side).apply { if (side != 0) putInt(ONE_HAND_SIDE, side) }.apply()
        }

    companion object {
        const val AUTOCORRECT = "autocorrect"
        const val LEARN = "learn"
        const val LEARN_EXPIRY = "learn_expiry"
        const val PAUSE_UNTIL = "pause_until"
        const val CLIP_PASSWORDS = "clip_passwords"
        const val BACKUP = "backup"
        const val FORGOTTEN = "forgotten"
        const val RELOAD_LEARNED = "reload_learned"
        const val SHORTCUTS = "shortcuts_changed"
        const val RECENT_EMOJI = "recent_emoji"
        const val VIBRATION_STRENGTH = "vibration_strength"
        const val ONE_HAND = "one_hand"
        const val ONE_HAND_SIDE = "one_hand_side"
        const val FLOATING = "floating"
        const val FLOAT_X = "float_x"
        const val FLOAT_Y = "float_y"
        const val FLOAT_SCALE = "float_scale"
        const val THEME = "theme"
        const val ACCENT = "accent"
        const val HEIGHT = "height"
        const val TEXT_SIZE = "text_size"
        const val VIBRATION = "vibration"
        const val SOUND = "sound"
        const val DOUBLE_SPACE = "double_space"
        const val AUTO_CAPS = "auto_caps"
        const val HINTS = "hints"
        const val NUMBER_ROW = "number_row"
        const val WESTERN_DIGITS = "western_digits"
        const val WELCOMED = "welcomed"
        const val RESTORED = "restored"
        const val GESTURES_OFF = "gestures_off"
        const val G_CURSOR = "cursor"
        const val G_DELETE = "delete"
        const val G_SYMBOL = "symbol"
        const val G_CAPS = "caps"
        const val G_SELECT = "select"
        const val G_LAYOUTS = "layouts"
        const val G_UNDO = "undo"
        const val SWIPE = "swipe"
        const val LAYOUTS = "layouts"
        const val LANGUAGES = "languages"
        const val LAYOUT = "layout"
        const val LAYOUT_PER_APP = "layout_per_app"
    }
}
