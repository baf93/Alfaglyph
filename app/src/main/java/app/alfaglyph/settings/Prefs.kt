package app.alfaglyph.settings

import android.content.Context
import android.content.SharedPreferences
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

    var doubleSpacePeriod: Boolean
        get() = raw.getBoolean(DOUBLE_SPACE, true)
        set(v) = raw.edit().putBoolean(DOUBLE_SPACE, v).apply()

    var autoCaps: Boolean
        get() = raw.getBoolean(AUTO_CAPS, true)
        set(v) = raw.edit().putBoolean(AUTO_CAPS, v).apply()

    var hints: Boolean
        get() = raw.getBoolean(HINTS, true)
        set(v) = raw.edit().putBoolean(HINTS, v).apply()

    companion object {
        const val THEME = "theme"
        const val HEIGHT = "height"
        const val VIBRATION = "vibration"
        const val SOUND = "sound"
        const val DOUBLE_SPACE = "double_space"
        const val AUTO_CAPS = "auto_caps"
        const val HINTS = "hints"
    }
}
