package app.alfaglyph.settings

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsetsController
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import app.alfaglyph.R
import app.alfaglyph.theme.Theme
import app.alfaglyph.theme.ThemeImport

/**
 * First run (turn the keyboard on, choose it) and the settings. Built in code,
 * without libraries: cards on a soft background, the wallpaper's accent colour
 * on Android 12+, and a field to try the keyboard in.
 */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var pal: Palette
    private lateinit var setupCard: LinearLayout
    private lateinit var readyRow: View
    private val tiles = ArrayList<Pair<String, View>>()
    private lateinit var grid: LinearLayout

    private val dp get() = resources.displayMetrics.density
    private fun px(v: Float) = (v * dp).toInt()

    /** Colours of the settings screen, light or dark like the phone. */
    private class Palette(
        val background: Int, val card: Int, val text: Int, val secondary: Int,
        val accent: Int, val onAccent: Int, val accentSoft: Int, val divider: Int, val field: Int,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        pal = palette()
        actionBar?.hide()
        window.decorView.setBackgroundColor(pal.background)
        if (!isNight() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.setSystemBarsAppearance(
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            )
        }

        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(header())
        setupCard = setupCard()
        column.addView(setupCard)
        column.addView(appearanceCard())
        column.addView(typingCard())
        column.addView(privacyCard())
        column.addView(footer())

        // The page stays where it is when the keyboard changes size (height, theme):
        // without this it jumps back to the test field at every change.
        val scroll = object : ScrollView(this) {
            override fun computeScrollDeltaToGetChildRectOnScreen(rect: android.graphics.Rect) = 0
        }.apply {
            isFillViewport = true
            addView(column, MATCH_PARENT, WRAP_CONTENT)
        }
        val pad = px(16f)
        scroll.setOnApplyWindowInsetsListener { _, insets ->
            @Suppress("DEPRECATION")
            column.setPadding(pad, pad + insets.systemWindowInsetTop, pad, pad + insets.systemWindowInsetBottom)
            insets
        }
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) updateStatus() // after the keyboard picker closes
    }

    // ------------------------------------------------------------- sections

    private fun header() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(4f), px(20f), px(4f), px(20f))
        addView(ImageView(context).apply {
            setImageResource(R.mipmap.ic_launcher)
        }, LinearLayout.LayoutParams(px(56f), px(56f)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16f), 0, 0, 0)
            addView(label(getString(R.string.app_name), 26f, pal.text, bold = true))
            addView(label(getString(R.string.tagline_short), 14f, pal.secondary))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }

    private fun setupCard() = card().apply {
        addView(sectionTitle(R.string.setup))
        addView(step(1, R.string.step_enable, R.string.enable) {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        addView(step(2, R.string.step_choose, R.string.choose) {
            getSystemService(InputMethodManager::class.java).showInputMethodPicker()
        })
    }

    private fun appearanceCard() = card().apply {
        addView(sectionTitle(R.string.appearance))
        readyRow = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(getString(R.string.status_ready), 14f, pal.secondary).apply {
                setPadding(0, 0, 0, px(8f))
            })
            addView(EditText(context).apply {
                setHint(R.string.try_here)
                textSize = 16f
                setTextColor(pal.text)
                setHintTextColor(pal.secondary)
                background = rounded(pal.field, px(14f).toFloat())
                setPadding(px(16f), px(14f), px(16f), px(14f))
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(12f) })
        }
        addView(readyRow)

        addView(subTitle(R.string.theme))
        grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(grid)
        fillGrid()
        addView(label(getString(R.string.import_theme), 15f, pal.accent, bold = true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = px(20f).toFloat(); setStroke(px(1f), pal.divider)
            }
            setPadding(px(16f), px(12f), px(16f), px(12f))
            setOnClickListener { pickTheme() }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(6f); bottomMargin = px(4f) })
        addView(label(getString(R.string.import_theme_sub), 12f, pal.secondary).apply {
            gravity = Gravity.CENTER
            setPadding(0, px(2f), 0, px(8f))
        })

        addView(subTitle(R.string.height))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(label(getString(R.string.lower), 13f, pal.secondary))
            addView(SeekBar(context).apply {
                max = MAX_HEIGHT - MIN_HEIGHT
                progress = prefs.heightPercent - MIN_HEIGHT
                progressTintList = ColorStateList.valueOf(pal.accent)
                thumbTintList = ColorStateList.valueOf(pal.accent)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, value: Int, fromUser: Boolean) {
                        if (fromUser) { prefs.heightPercent = MIN_HEIGHT + value }
                    }
                    override fun onStartTrackingTouch(s: SeekBar) {}
                    override fun onStopTrackingTouch(s: SeekBar) {}
                })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(label(getString(R.string.higher), 13f, pal.secondary))
        })
    }

    private fun fillGrid() {
        grid.removeAllViews()
        tiles.clear()
        val ids = listOf(Theme.AUTO) + Theme.BUILT_IN + Theme.userIds(this)
        val columns = 3
        ids.chunked(columns).forEach { chunk ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { id -> row.addView(themeTile(id), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
            repeat(columns - chunk.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f)) }
            grid.addView(row)
        }
        refreshTiles()
    }

    private fun pickTheme() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/x-zip-compressed", "text/plain", "application/octet-stream"))
        }
        @Suppress("DEPRECATION")
        runCatching { startActivityForResult(intent, PICK_THEME) }
    }

    @Deprecated("Activity API without AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != PICK_THEME || resultCode != RESULT_OK || uri == null) return
        val result = runCatching { ThemeImport.import(this, uri) }
            .getOrElse { ThemeImport.Result(null, null, listOf(it.message ?: it.javaClass.simpleName)) }
        if (result.id != null) {
            prefs.theme = result.id
            fillGrid()
        }
        val title = if (result.id != null) getString(R.string.import_done, result.name) else getString(R.string.import_failed)
        if (result.id == null || result.problems.isNotEmpty()) {
            AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(
                    (if (result.id != null) getString(R.string.import_problems) + "\n\n" else "") +
                        result.problems.take(12).joinToString("\n") { "• $it" },
                )
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }

    private fun confirmDelete(id: String) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.delete_theme, Theme.displayName(this, id)))
            .setMessage(R.string.delete_theme_sub)
            .setPositiveButton(R.string.delete) { _, _ ->
                ThemeImport.delete(this, id)
                if (prefs.theme == id) prefs.theme = Theme.AUTO
                fillGrid()
                }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun themeTile(id: String): View {
        val themes = if (id == Theme.AUTO) listOf(Theme.load(this, "light"), Theme.load(this, "dark"))
        else listOf(Theme.load(this, id))
        val name = if (id == Theme.AUTO) getString(R.string.theme_auto_short) else Theme.displayName(this, id)
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(5f), px(5f), px(5f), px(8f))
            val swatch = FrameLayout(context).apply {
                clipToOutline = true
                background = rounded(Color.TRANSPARENT, px(10f).toFloat())
                addView(ThemeSwatch(context, themes), MATCH_PARENT, WRAP_CONTENT)
            }
            addView(swatch, MATCH_PARENT, WRAP_CONTENT)
            addView(label(name, 12f, pal.text).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, px(6f), 0, 0)
            }, MATCH_PARENT, WRAP_CONTENT)
            setOnClickListener {
                prefs.theme = id
                refreshTiles()
                }
            if (Theme.isUser(id)) setOnLongClickListener { confirmDelete(id); true }
        }
        tiles += id to tile
        return LinearLayout(this).apply {
            setPadding(px(3f), px(3f), px(3f), px(3f))
            addView(tile, MATCH_PARENT, WRAP_CONTENT)
        }
    }

    private fun refreshTiles() {
        for ((id, tile) in tiles) {
            val selected = id == prefs.theme
            tile.background = GradientDrawable().apply {
                cornerRadius = px(14f).toFloat()
                setColor(if (selected) pal.accentSoft else Color.TRANSPARENT)
                setStroke(px(2f), if (selected) pal.accent else Color.TRANSPARENT)
            }
        }
    }

    private fun typingCard() = card().apply {
        addView(sectionTitle(R.string.typing))
        addView(toggle(R.string.vibration, R.string.vibration_sub, prefs.vibration) { prefs.vibration = it })
        addView(divider())
        addView(toggle(R.string.sound, R.string.sound_sub, prefs.sound) { prefs.sound = it })
        addView(divider())
        addView(toggle(R.string.auto_caps, R.string.auto_caps_sub, prefs.autoCaps) { prefs.autoCaps = it })
        addView(divider())
        addView(toggle(R.string.double_space, R.string.double_space_sub, prefs.doubleSpacePeriod) { prefs.doubleSpacePeriod = it })
        addView(divider())
        addView(toggle(R.string.hints, R.string.hints_sub, prefs.hints) { prefs.hints = it })
    }

    private fun privacyCard() = card().apply {
        addView(sectionTitle(R.string.privacy))
        addView(label(getString(R.string.privacy_text), 14f, pal.secondary).apply { setLineSpacing(0f, 1.2f) })
    }

    private fun footer() = label(getString(R.string.footer, versionName()), 12f, pal.secondary).apply {
        gravity = Gravity.CENTER
        setPadding(0, px(8f), 0, px(16f))
    }

    // ---------------------------------------------------------------- state

    private fun updateStatus() {
        val imm = getSystemService(InputMethodManager::class.java)
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        val chosen = current.startsWith("$packageName/")
        setupCard.visibility = if (chosen) View.GONE else View.VISIBLE
        readyRow.visibility = if (chosen) View.VISIBLE else View.GONE
        (setupCard.getChildAt(1) as? StepRow)?.set(done = enabled, active = !enabled)
        (setupCard.getChildAt(2) as? StepRow)?.set(done = chosen, active = enabled && !chosen)
    }


    // ------------------------------------------------------------ widgets

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(pal.card, px(24f).toFloat())
        setPadding(px(20f), px(18f), px(20f), px(18f))
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(14f) }
    }

    private fun sectionTitle(res: Int) = label(getString(res), 18f, pal.text, bold = true).apply {
        setPadding(0, 0, 0, px(12f))
    }

    private fun subTitle(res: Int) = label(getString(res), 14f, pal.text, bold = true).apply {
        setPadding(0, px(8f), 0, px(8f))
    }

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(pal.divider)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, px(1f))
    }

    private fun rounded(color: Int, radius: Float) = GradientDrawable().apply {
        setColor(color); cornerRadius = radius
    }

    @Suppress("DEPRECATION")
    private fun toggle(title: Int, subtitle: Int, value: Boolean, onChange: (Boolean) -> Unit): View {
        val switch = Switch(this).apply {
            isChecked = value
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(pal.accent, pal.card),
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(pal.accentSoft, pal.divider),
            )
            setOnCheckedChangeListener { _, checked -> onChange(checked) }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(12f), 0, px(12f))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(getString(title), 16f, pal.text))
                addView(label(getString(subtitle), 13f, pal.secondary).apply { setPadding(0, px(2f), px(8f), 0) })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(switch)
            setOnClickListener { switch.toggle() }
        }
    }

    private fun step(number: Int, text: Int, button: Int, action: () -> Unit) =
        StepRow(number, getString(text), getString(button), action)

    /** One setup step: a numbered circle, the explanation, a button; a tick when done. */
    @SuppressLint("ViewConstructor")
    private inner class StepRow(number: Int, text: String, button: String, action: () -> Unit) : LinearLayout(this@SettingsActivity) {
        private val badge = label(number.toString(), 15f, pal.onAccent, bold = true).apply { gravity = Gravity.CENTER }
        private val number = number
        private val action = label(button, 15f, pal.onAccent, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(px(18f), px(10f), px(18f), px(10f))
            setOnClickListener { action() }
        }

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(8f), 0, px(8f))
            addView(badge, LayoutParams(px(32f), px(32f)).apply { marginEnd = px(14f) })
            addView(label(text, 15f, pal.text), LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = px(10f) })
            addView(this.action, LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }

        fun set(done: Boolean, active: Boolean) {
            badge.text = if (done) "✓" else number.toString()
            badge.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (done || active) pal.accent else pal.divider)
            }
            action.visibility = if (done) View.INVISIBLE else View.VISIBLE
            action.isEnabled = active
            action.background = rounded(if (active) pal.accent else pal.divider, px(20f).toFloat())
            action.setTextColor(if (active) pal.onAccent else pal.secondary)
        }
    }

    // ------------------------------------------------------------- helpers

    private fun isNight() =
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private fun systemColor(name: String, fallback: Int): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return fallback
        val id = resources.getIdentifier(name, "color", "android")
        return if (id != 0) getColor(id) else fallback
    }

    private fun palette(): Palette = if (isNight()) Palette(
        background = systemColor("system_neutral1_900", 0xFF111316.toInt()),
        card = systemColor("system_neutral1_800", 0xFF1E2024.toInt()),
        text = 0xFFE8EAED.toInt(),
        secondary = 0xFFA8ADB4.toInt(),
        accent = systemColor("system_accent1_200", 0xFF8AB4F8.toInt()),
        onAccent = systemColor("system_accent1_800", 0xFF0B2A55.toInt()),
        accentSoft = systemColor("system_accent1_700", 0xFF23395B.toInt()),
        divider = 0x22FFFFFF,
        field = 0x14FFFFFF,
    ) else Palette(
        background = systemColor("system_neutral1_50", 0xFFF2F3F7.toInt()),
        card = Color.WHITE,
        text = 0xFF1B1C1F.toInt(),
        secondary = 0xFF5F6368.toInt(),
        accent = systemColor("system_accent1_600", 0xFF1A73E8.toInt()),
        onAccent = Color.WHITE,
        accentSoft = systemColor("system_accent1_100", 0xFFD7E5FC.toInt()),
        divider = 0x1F000000,
        field = 0x0D000000,
    )

    private fun versionName(): String =
        runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty()

    private companion object {
        const val PICK_THEME = 1
        const val MIN_HEIGHT = 70
        const val MAX_HEIGHT = 160
    }

}
