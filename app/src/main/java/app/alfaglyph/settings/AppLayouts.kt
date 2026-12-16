package app.alfaglyph.settings

import android.content.Context
import android.os.UserManager

/**
 * The layout last used in each app ("com.whatsapp" → "qwerty-en"), so the keyboard comes
 * back with it there. Which apps are used is personal: kept in credential-protected storage
 * (unreadable before the first unlock, when the keyboard just uses the current layout), out
 * of the backup and the export, and wiped with what was learned.
 */
class AppLayouts(private val context: Context) {
    private fun store() = context.getSharedPreferences("app_layouts", Context.MODE_PRIVATE)
    private fun unlocked() = context.getSystemService(UserManager::class.java)?.isUserUnlocked != false

    fun get(app: String?): String? = if (app.isNullOrEmpty() || !unlocked()) null else store().getString(app, null)

    fun put(app: String?, layout: String) {
        if (app.isNullOrEmpty() || !unlocked()) return
        val s = store()
        if (s.getString(app, null) == layout) return
        val e = s.edit().putString(app, layout)
        // Keep it small: drop arbitrary old entries past the limit.
        if (s.all.size >= MAX) s.all.keys.filter { it != app }.take(s.all.size - MAX + 1).forEach { e.remove(it) }
        e.apply()
    }

    fun clear() { if (unlocked()) store().edit().clear().apply() }

    private companion object { const val MAX = 200 }
}
