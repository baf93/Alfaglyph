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
import app.alfaglyph.keyboard.Icons
import app.alfaglyph.layout.Layout
import app.alfaglyph.theme.Accent
import app.alfaglyph.theme.Theme
import app.alfaglyph.theme.ThemeImport
import java.util.Locale

/**
 * First run (turn the keyboard on, choose it) and the settings. Built in code,
 * without libraries: cards on a soft background, the wallpaper's accent colour
 * on Android 12+, and a field to try the keyboard in.
 */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var pal: Palette
    private var setupCard: LinearLayout? = null
    private var readyRow: View? = null
    private lateinit var scroll: ScrollView
    /** The page shown: [MAIN], or one of the sections. */
    private var page = MAIN
    private var backCallback: Any? = null
    private val tiles = ArrayList<Pair<String, View>>()
    private lateinit var grid: LinearLayout

    private val dp get() = resources.displayMetrics.density
    private fun px(v: Float) = (v * dp).toInt()

    /** Colours of the settings screen, light or dark like the phone. */
    private class Palette(
        val background: Int, val card: Int, val text: Int, val secondary: Int,
        val accent: Int, val onAccent: Int, val accentSoft: Int, val divider: Int, val field: Int,
    )

    // Before Android 13 there is no per-app language in the system: the settings keep it.
    override fun attachBaseContext(base: android.content.Context) {
        val tag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ""
            else base.getSharedPreferences(UI_LOCALE, MODE_PRIVATE).getString(UI_LOCALE, "").orEmpty()
        if (tag.isEmpty()) return super.attachBaseContext(base)
        val config = android.content.res.Configuration(base.resources.configuration)
        config.setLocale(Locale.forLanguageTag(tag))
        super.attachBaseContext(base.createConfigurationContext(config))
    }

    // A new language or dark mode: the page is built again under a picture of the old one,
    // which fades (recolour), instead of the system's restart, which flashes.
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        retext()
    }

    /**
     * New words in place: the text fades out, the page is built again and fades in, over a
     * background that stays put. A crossfade (as for colours) would show both languages at once.
     */
    private fun retext() {
        val y = scroll.scrollY
        pal = palette()
        window.decorView.setBackgroundColor(pal.background)
        scroll.animate().cancel()
        scroll.animate().alpha(0f).setDuration(110).withEndAction {
            show(page)
            scroll.getChildAt(0)?.apply { animate().cancel(); alpha = 1f; translationX = 0f }
            scroll.post { scroll.scrollTo(0, y) }
            scroll.animate().alpha(1f).setDuration(200).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }.start()
    }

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

        // The page stays where it is when the keyboard changes size (height, theme):
        // without this it jumps back to the test field at every change.
        scroll = object : ScrollView(this) {
            override fun computeScrollDeltaToGetChildRectOnScreen(rect: android.graphics.Rect) = 0
        }.apply {
            isFillViewport = true
            // The page holds the focus, not the first field: no keyboard pops up on opening.
            isFocusableInTouchMode = true
            descendantFocusability = android.view.ViewGroup.FOCUS_BEFORE_DESCENDANTS
        }
        // The page scrolls under a band of the background colour, not under the clock.
        val scrim = View(this).apply { setBackgroundColor(pal.background) }
        setContentView(FrameLayout(this).apply {
            addView(scroll, MATCH_PARENT, MATCH_PARENT)
            addView(scrim, FrameLayout.LayoutParams(MATCH_PARENT, 0, Gravity.TOP))
        })
        // The system bars: remembered, because Android sends them once, not at every page.
        scroll.setOnApplyWindowInsetsListener { _, insets ->
            @Suppress("DEPRECATION")
            barTop = insets.systemWindowInsetTop
            @Suppress("DEPRECATION")
            barBottom = insets.systemWindowInsetBottom
            @Suppress("DEPRECATION")
            barLeft = insets.systemWindowInsetLeft
            @Suppress("DEPRECATION")
            barRight = insets.systemWindowInsetRight
            scrim.layoutParams = scrim.layoutParams.apply { height = barTop }
            padColumn()
            insets
        }
        welcomeStep = savedInstanceState?.getInt(WELCOME_STEP, 0) ?: 0
        practiceOnly = savedInstanceState?.getBoolean(PRACTICE_ONLY, false) ?: false
        // The first start opens on the welcome.
        show(savedInstanceState?.getInt(PAGE, MAIN) ?: if (prefs.welcomed) MAIN else WELCOME)
    }

    private var barTop = 0
    private var barBottom = 0
    /** In landscape the navigation bar is on a side. */
    private var barLeft = 0
    private var barRight = 0

    /** Room around the page, below the status bar and above the navigation bar. */
    private fun padColumn() {
        val column = scroll.getChildAt(0) ?: return
        val pad = px(16f)
        column.setPadding(pad + barLeft, pad + barTop, pad + barRight, pad + barBottom)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(PAGE, page)
        outState.putInt(WELCOME_STEP, welcomeStep)
        outState.putBoolean(PRACTICE_ONLY, practiceOnly)
    }

    /**
     * Shows the main page (setup, a field to try the keyboard, the list of sections) or one
     * section on its own page, with a back arrow; back returns to the main page.
     */
    private fun show(which: Int) {
        // Deeper pages and later welcome steps come in from the right, the way back from the left.
        val direction = when {
            scroll.childCount == 0 -> 0
            which == WELCOME && page == WELCOME -> Integer.signum(welcomeStep - shownStep)
            else -> Integer.signum(depth(which) - depth(page))
        }
        shownStep = welcomeStep
        if (which == WELCOME || which == MAIN) openedFrom = -1
        page = which
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        setupCard = null
        readyRow = null
        practiceWarning = null
        demoTheme = null
        demoLayout = null
        if (which == WELCOME) {
            welcomePage(column)
        } else if (which == MAIN) {
            column.addView(header())
            column.addView(setupCard().also { setupCard = it })
            column.addView(tryCard())
            column.addView(sectionsCard())
            column.addView(footer())
        } else if (which == LEARNED) {
            column.addView(pageHeader(R.string.learned_title))
            column.addView(learnedCard())
        } else if (which == LICENCES) {
            column.addView(pageHeader(R.string.licences))
            column.addView(licencesCard())
        } else if (which == APP_LANGUAGE) {
            column.addView(pageHeader(R.string.app_language))
            column.addView(appLanguageCard())
        } else if (which == GESTURES) {
            column.addView(pageHeader(R.string.gestures))
            column.addView(gesturesCard())
        } else {
            column.addView(pageHeader(SECTIONS.first { it.id == which }.title))
            when (which) {
                LANGUAGES -> column.addView(languagesCard())
                LAYOUTS -> column.addView(layoutsCard())
                APPEARANCE -> { column.addView(tryCard()); column.addView(heightCard()); column.addView(themeCard()) }
                CORRECTION -> { column.addView(correctionCard()); column.addView(learningCard()); column.addView(shortcutsCard()) }
                KEYS -> { column.addView(feedbackCard()); column.addView(keysCard()) }
                ABOUT -> { column.addView(privacyCard()); column.addView(backupCard()); column.addView(projectCard()); column.addView(footer()) }
            }
        }
        scroll.removeAllViews()
        scroll.addView(column, MATCH_PARENT, WRAP_CONTENT)
        scroll.requestFocus() // a practice step gives it to its field right after
        if (direction != 0) {
            column.alpha = 0f
            column.translationX = direction * px(48f).toFloat()
            column.animate().alpha(1f).translationX(0f).setDuration(240)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
        }
        scroll.scrollTo(0, 0)
        padColumn()
        setBackHandling(which != MAIN)
        updateStatus()
    }

    /** Back on a section returns to the main page; on the main page it leaves as usual. */
    private fun setBackHandling(onSection: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val dispatcher = onBackInvokedDispatcher
        (backCallback as? android.window.OnBackInvokedCallback)?.let { dispatcher.unregisterOnBackInvokedCallback(it) }
        backCallback = null
        if (onSection) {
            val cb = android.window.OnBackInvokedCallback { goBack() }
            dispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
            backCallback = cb
        }
    }

    // Android 13 and later use the callback of setBackHandling; this is for the older ones.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Activity API, for Android 12 and older")
    override fun onBackPressed() {
        if (page != MAIN) goBack() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    /** Back: to the page above, or in the welcome to the step before. */
    private fun goBack() = when {
        page == WELCOME && welcomeStep > 0 -> { welcomeStep--; show(WELCOME) }
        page == WELCOME -> endWelcome()
        else -> show(parentOf(page))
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

    private fun setupCard() = card().apply { addSetupSteps(this, title = true) }

    private fun addSetupSteps(into: LinearLayout, title: Boolean) = into.run {
        if (title) addView(sectionTitle(R.string.setup))
        addView(step(1, R.string.step_enable, R.string.enable) {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        addView(step(2, R.string.step_choose, R.string.choose) {
            getSystemService(InputMethodManager::class.java).showInputMethodPicker()
        })
    }

    /** A field to try the keyboard in, once it is chosen. */
    private fun tryCard() = card().apply {
        readyRow = this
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
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /** Every section, one row each: a tap opens it on its own page. */
    private fun sectionsCard() = card().apply {
        setPadding(px(8f), px(6f), px(8f), px(6f))
        SECTIONS.forEachIndexed { i, sec ->
            if (i > 0) addView(divider())
            val summary = summaryOf(sec)
            addView(navRow(sec.icon, getString(sec.title), summary, external = false) { show(sec.id) })
        }
        addView(divider())
        addView(navRow(Icons::settings, getString(R.string.app_language), appLanguageName(appLanguage()), external = false) { show(APP_LANGUAGE) })
    }

    /** The language of the settings and menus, not of the dictionaries: "" follows the phone. */
    private fun appLanguage(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            getSystemService(android.app.LocaleManager::class.java).applicationLocales.takeIf { !it.isEmpty }?.get(0)?.language.orEmpty()
        else getSharedPreferences(UI_LOCALE, MODE_PRIVATE).getString(UI_LOCALE, "").orEmpty()

    private fun appLanguageName(tag: String): String = if (tag.isEmpty()) getString(R.string.app_language_system)
        else Locale.forLanguageTag(tag).let { it.getDisplayName(it).replaceFirstChar { c -> c.titlecase(it) } }

    /** One row per language of the settings, the chosen one ticked; a tap switches at once. */
    private fun appLanguageCard() = card().apply {
        setPadding(px(8f), px(6f), px(8f), px(6f))
        val tags = listOf("") + UI_LANGUAGES
        val current = appLanguage()
        tags.forEachIndexed { i, tag ->
            if (i > 0) addView(divider())
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(12f), px(16f), px(12f), px(16f))
                addView(label(appLanguageName(tag), 16f, pal.text, bold = tag == current), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                if (tag == current) addView(label("✓", 18f, pal.accent, bold = true))
                background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(pal.accentSoft), null, rounded(Color.WHITE, px(16f).toFloat()))
                isSelected = tag == current
                setOnClickListener { if (tag != current) setAppLanguage(tag) }
            })
        }
    }

    private fun setAppLanguage(tag: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // The system restarts the settings in the new language, on this same page.
            getSystemService(android.app.LocaleManager::class.java).applicationLocales =
                if (tag.isEmpty()) android.os.LocaleList.getEmptyLocaleList() else android.os.LocaleList.forLanguageTags(tag)
        } else {
            getSharedPreferences(UI_LOCALE, MODE_PRIVATE).edit().putString(UI_LOCALE, tag).apply()
            val config = android.content.res.Configuration(resources.configuration)
            config.setLocale(if (tag.isEmpty()) android.content.res.Resources.getSystem().configuration.locales[0] else Locale.forLanguageTag(tag))
            @Suppress("DEPRECATION") resources.updateConfiguration(config, resources.displayMetrics)
            retext()
        }
    }

    /** A section's own title, with an arrow back to the main page. */
    private fun pageHeader(title: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, px(8f), 0, px(16f))
        // A round button like the section icons, with the keyboard's own chevron.
        addView(IconView({ c, p, x, y, sz, col -> Icons.chevron(c, p, x - sz * 0.04f, y, sz * 0.9f, col, -1) }).apply {
            contentDescription = getString(R.string.back)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            foreground = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(pal.accent and 0x40FFFFFF), null,
                GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) })
            setOnClickListener { goBack() }
        }, LinearLayout.LayoutParams(px(44f), px(44f)).apply { marginEnd = px(10f) })
        addView(label(getString(title), 22f, pal.text, bold = true).apply { setPadding(px(4f), 0, 0, 0) },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }

    private fun themeCard() = card().apply {
        addView(sectionTitle(R.string.theme))
        grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(grid)
        fillGrid()
        addView(accentRow())
        addView(button(R.string.import_theme) { pickTheme() },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(6f); bottomMargin = px(4f) })
        addView(label(getString(R.string.import_theme_sub), 12f, pal.secondary).apply {
            gravity = Gravity.CENTER
            setPadding(0, px(2f), 0, px(8f))
        })

    }

    private fun heightCard() = card().apply {
        addView(sectionTitle(R.string.height))
        addView(slider(R.string.lower, R.string.higher, MIN_HEIGHT, MAX_HEIGHT, prefs.heightPercent) { prefs.heightPercent = it })
        addView(sectionTitle(R.string.text_size).apply { setPadding(0, px(14f), 0, px(8f)) })
        addView(slider(R.string.smaller, R.string.bigger, MIN_TEXT, MAX_TEXT, prefs.textPercent) { prefs.textPercent = it })
    }

    private fun slider(low: Int, high: Int, min: Int, maxValue: Int, value: Int, onChange: (Int) -> Unit) =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(label(getString(low), 13f, pal.secondary))
            addView(SeekBar(context).apply {
                max = maxValue - min
                progress = value - min
                progressTintList = ColorStateList.valueOf(pal.accent)
                thumbTintList = ColorStateList.valueOf(pal.accent)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, value: Int, fromUser: Boolean) {
                        if (fromUser) onChange(min + value)
                    }
                    override fun onStartTrackingTouch(s: SeekBar) {}
                    override fun onStopTrackingTouch(s: SeekBar) {}
                })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(label(getString(high), 13f, pal.secondary))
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
        if (requestCode == PICK_DICTIONARIES && resultCode == RESULT_OK && data != null) {
            val clip = data.clipData
            val uris = if (clip != null) (0 until clip.itemCount).map { clip.getItemAt(it).uri } else listOfNotNull(data.data)
            if (uris.isNotEmpty()) importDictionaries(uris)
            return
        }
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        if (requestCode == EXPORT_LEARNED) {
            askPassword(export = true) { pw ->
                runCatching { app.alfaglyph.backup.BackupFile.export(this, uri, pw); R.string.exported }
                    .getOrDefault(R.string.export_failed)
            }
            return
        }
        if (requestCode == IMPORT_LEARNED) {
            askPassword(export = false) { pw ->
                try {
                    val inWelcome = !prefs.welcomed
                    app.alfaglyph.backup.BackupFile.import(this, uri, pw)
                    // In the welcome it goes on where it was, now saying the backup is back.
                    if (inWelcome) { prefs.welcomed = false; prefs.restored = true }
                    runOnUiThread { recreate() } // the settings shown change too
                    R.string.imported
                } catch (_: app.alfaglyph.backup.BackupFile.WrongPassword) { R.string.wrong_password
                } catch (_: Exception) { R.string.not_learned_file }
            }
            return
        }
        if (requestCode != PICK_THEME) return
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
        val accent = prefs.accent
        val themes = if (id == Theme.AUTO) listOf(Theme.load(this, "alfa-light", accent), Theme.load(this, "alfa-dark", accent))
        else listOf(Theme.load(this, id, accent))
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
                maxLines = 2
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

    private fun languageName(code: String): String {
        val shown = Locale.getDefault()
        return Locale.forLanguageTag(code).getDisplayName(shown).replaceFirstChar { it.titlecase(shown) }
    }

    /** Adds [id] to [list] or takes it away; refuses to leave the list empty. */
    private fun switchIn(list: List<String>, id: String, on: Boolean, save: (List<String>) -> Unit): Boolean = when {
        on -> { if (id !in list) save(list + id); true }
        list.size <= 1 -> false
        else -> { save(list - id); true }
    }

    /** The languages the keyboard recognises while you write: not the same thing as the keys. */
    private fun languagesCard() = card().apply {
        addView(label(getString(R.string.languages_sub), 13f, pal.secondary).apply { setPadding(0, 0, 0, px(4f)) })
        // Only the languages with a dictionary (more come as dictionaries are made): the
        // chosen first, the others by name.
        val chosen = prefs.languages
        val codes = prefs.choosableLanguages
            .sortedWith(compareBy<String> { it !in chosen }.thenBy { languageName(it) })
        for ((i, code) in codes.withIndex()) {
            if (i > 0) addView(divider())
            addView(toggle(languageName(code), null, code in chosen) { on ->
                switchIn(prefs.languages, code, on) { prefs.languages = it }
            })
        }
        // Play installs only the dictionaries of the phone's languages; the others come by
        // adding the language to the phone, or as files from the GitHub releases.
        addView(divider())
        addView(label(getString(R.string.more_languages_sub), 13f, pal.secondary).apply { setPadding(0, px(10f), 0, px(10f)) })
        addView(button(R.string.phone_languages) {
            runCatching { startActivity(Intent(android.provider.Settings.ACTION_LOCALE_SETTINGS)) }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(8f) })
        addView(button(R.string.import_dictionary) { pickDictionaries() }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val imported = app.alfaglyph.dict.Dictionaries.imported(this@SettingsActivity)
        if (imported.isNotEmpty()) {
            addView(label(getString(R.string.imported_dictionaries, imported.joinToString(", ") { languageName(it) }), 13f, pal.secondary)
                .apply { setPadding(0, px(10f), 0, px(6f)) })
            addView(button(R.string.remove_imported) {
                app.alfaglyph.dict.Dictionaries.removeImported(this@SettingsActivity)
                recreate()
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    private fun pickDictionaries() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        @Suppress("DEPRECATION")
        runCatching { startActivityForResult(intent, PICK_DICTIONARIES) }
    }

    /** Imports the chosen files off the main thread, then says what came in. */
    private fun importDictionaries(uris: List<android.net.Uri>) = Thread {
        val results = app.alfaglyph.dict.Dictionaries.import(this, uris)
        runOnUiThread {
            val lines = results.joinToString("\n") { r ->
                if (r.problem == null) "✓ ${r.name}: ${languageName(r.language!!)}" else "✗ ${r.name}: ${r.problem}"
            }
            AlertDialog.Builder(this)
                .setTitle(R.string.import_dictionary)
                .setMessage(lines)
                .setPositiveButton(android.R.string.ok) { _, _ -> recreate() }
                .setOnCancelListener { recreate() }
                .show()
        }
    }.start()

    /** The layouts of keys to switch between with a long press on the space bar. */
    private fun layoutsCard() = card().apply {
        addView(label(getString(R.string.layouts_sub), 13f, pal.secondary).apply { setPadding(0, 0, 0, px(4f)) })
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(rows)
        fillLayouts(rows)
        addView(divider())
        addView(toggle(R.string.western_digits, R.string.western_digits_sub, prefs.westernDigits) { prefs.westernDigits = it })
    }

    /**
     * The chosen layouts first, in their order (the first is the one the keyboard opens with,
     * the order of the list on the space bar), each with an arrow to move it up; then the others.
     */
    private fun fillLayouts(rows: LinearLayout) {
        rows.removeAllViews()
        val chosen = prefs.layouts
        val all = Layout.available(assets)
        val ordered = chosen.mapNotNull { id -> all.firstOrNull { it.id == id } } + all.filter { it.id !in chosen }
        for ((i, info) in ordered.withIndex()) {
            if (i > 0) rows.addView(divider())
            val suits = getString(R.string.layout_suits, info.languages.take(4).joinToString(", ") { languageName(it) } +
                if (info.languages.size > 4) ", …" else "")
            val row = toggle(info.name, suits, info.id in chosen) { on ->
                switchIn(prefs.layouts, info.id, on) { prefs.layouts = it }.also { ok -> if (ok) rows.post { fillLayouts(rows) } }
            } as LinearLayout
            val place = chosen.indexOf(info.id)
            if (place > 0) row.addView(IconView({ c, p, x, y, sz, col ->
                c.save(); c.rotate(-90f, x, y); Icons.chevron(c, p, x, y, sz * 0.9f, col, 1); c.restore()
            }).apply {
                contentDescription = getString(R.string.move_up, info.name)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                setOnClickListener {
                    prefs.layouts = chosen.toMutableList().apply { add(place - 1, removeAt(place)) }
                    fillLayouts(rows)
                }
            }, 1, LinearLayout.LayoutParams(px(36f), px(36f)).apply { marginEnd = px(10f) })
            rows.addView(row)
        }
    }

    /** What a key does under the finger: vibration and sound. */
    private fun feedbackCard() = card().apply {
        addView(sectionTitle(R.string.feedback))
        addView(toggle(R.string.vibration, R.string.vibration_sub, prefs.vibration) { prefs.vibration = it })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, px(8f))
            addView(label(getString(R.string.softer), 13f, pal.secondary))
            addView(SeekBar(context).apply {
                max = 99
                progress = prefs.vibrationStrength - 1
                progressTintList = ColorStateList.valueOf(pal.accent)
                thumbTintList = ColorStateList.valueOf(pal.accent)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, value: Int, fromUser: Boolean) {
                        if (fromUser) { prefs.vibrationStrength = value + 1; buzz(value + 1) }
                    }
                    override fun onStartTrackingTouch(s: SeekBar) {}
                    override fun onStopTrackingTouch(s: SeekBar) {}
                })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(label(getString(R.string.stronger), 13f, pal.secondary))
        })
        addView(divider())
        addView(toggle(R.string.sound, R.string.sound_sub, prefs.sound) { prefs.sound = it })
    }

    /** The keys themselves: the digits on the top row, one-handed mode. */
    private fun keysCard() = card().apply {
        addView(sectionTitle(R.string.keys))
        addView(toggle(R.string.number_row, R.string.number_row_sub, prefs.numberRow) { prefs.numberRow = it })
        addView(divider())
        addView(toggle(R.string.hints, R.string.hints_sub, prefs.hints) { prefs.hints = it })
        addView(divider())
        addView(toggle(R.string.layout_per_app, R.string.layout_per_app_sub, prefs.layoutPerApp) {
            prefs.layoutPerApp = it
            if (!it) AppLayouts(this@SettingsActivity).clear()
        })
        addView(divider())
        addView(toggle(R.string.one_hand, R.string.one_hand_sub, prefs.oneHand != 0) { prefs.oneHand = if (it) 2 else 0 })
        addView(divider())
        addView(toggle(R.string.clip_passwords, R.string.clip_passwords_sub, prefs.clipPasswords) { prefs.clipPasswords = it })
    }

    /** What the keyboard changes in what you write. */
    private fun correctionCard() = card().apply {
        addView(sectionTitle(R.string.writing))
        addView(toggle(R.string.swipe, R.string.swipe_sub, prefs.swipe) { prefs.swipe = it })
        addView(divider())
        addView(choice(R.string.autocorrect, R.string.autocorrect_sub,
            listOf(R.string.autocorrect_off, R.string.autocorrect_prudent, R.string.autocorrect_decisive), prefs.autocorrect) { prefs.autocorrect = it })
        addView(divider())
        addView(toggle(R.string.auto_caps, R.string.auto_caps_sub, prefs.autoCaps) { prefs.autoCaps = it })
        addView(divider())
        addView(toggle(R.string.double_space, R.string.double_space_sub, prefs.doubleSpacePeriod) { prefs.doubleSpacePeriod = it })
    }

    /** Learning from what you write: on or off, see it, forget it. */
    private fun learningCard() = card().apply {
        addView(sectionTitle(R.string.learning))
        addView(toggle(R.string.learn, R.string.learn_sub, prefs.learn) { prefs.learn = it })
        addView(LinearLayout(context).apply {
            addView(button(R.string.learned_open, filled = true) { show(LEARNED) },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = px(4f) })
            addView(button(R.string.forget_short) { confirmForget() },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = px(4f) })
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(6f); bottomMargin = px(8f) })
    }

    // ------------------------------------------------------------ welcome and gestures

    private var welcomeStep = 0
    /** The welcome opened from the Gestures page: only the gestures, then back there. */
    private var practiceOnly = false
    /** Asks to choose Alfaglyph before trying a gesture; hidden once it is the keyboard. */
    private var practiceWarning: View? = null

    /**
     * The steps of the welcome: what it is and the setup, languages and look, one gesture at
     * a time to try, the end. Every step can be skipped, and all of it at once.
     */
    private fun welcomeSteps(): List<Int> = stepList ?: run {
        // Fixed when the welcome starts: a gesture turned off on its step keeps its place.
        val gestures = Gesture.values().filter { it.practice && (!practiceOnly || prefs.isOn(it)) }.map { it.ordinal }
        (if (practiceOnly) gestures else listOf(STEP_INTRO, STEP_LOOK) + gestures + STEP_END).also { stepList = it }
    }
    private var stepList: List<Int>? = null

    private fun welcomePage(column: LinearLayout) {
        val steps = welcomeSteps()
        welcomeStep = welcomeStep.coerceIn(0, steps.size - 1)
        val step = steps[welcomeStep]
        val last = welcomeStep == steps.size - 1
        // On top: how far along, and a way out of all of it.
        column.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(4f), px(4f), 0, px(12f))
            addView(progressDots(steps.size, welcomeStep), LinearLayout.LayoutParams(0, px(44f), 1f))
            if (!last) addView(label(getString(if (practiceOnly) R.string.close else R.string.skip_all), 15f, pal.accent, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(px(14f), px(10f), px(14f), px(10f))
                background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(pal.accentSoft), null, rounded(Color.WHITE, px(20f).toFloat()))
                setOnClickListener { endWelcome() }
            })
        })
        // At the bottom: go on; a gesture's button says Skip until it is done.
        val next = button(if (last) R.string.finish else R.string.next, filled = true) { if (last) endWelcome() else nextStep() }
            .apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(4f); bottomMargin = px(14f) } }
        when (step) {
            STEP_INTRO -> {
                column.addView(header())
                // What it is, and straight after it the two steps that make it work.
                column.addView(card().apply {
                    addView(sectionTitle(R.string.welcome_title))
                    addView(label(getString(R.string.welcome_text), 15f, pal.text).apply { setPadding(0, 0, 0, px(10f)) })
                    addSetupSteps(this, title = false)
                    setupCard = this
                })
                // What sets it apart, one line each, with the icons of the settings.
                column.addView(card().apply {
                    addView(sectionTitle(R.string.feat_title))
                    addView(featureRow(Icons::shield, R.string.feat_private, R.string.feat_private_sub).apply { setPadding(0, 0, 0, 0) })
                    addView(featureRow(Icons::globe, R.string.feat_languages, R.string.feat_languages_sub))
                    addView(featureRow(Icons::gesture, R.string.feat_gestures, R.string.feat_gestures_sub))
                    addView(featureRow(Icons::palette, R.string.feat_look, R.string.feat_look_sub))
                })
                column.addView(next)
            }
            STEP_LOOK -> {
                // A short title for the step; languages and keys each open their page, the themes are right here.
                column.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(px(4f), px(4f), px(4f), px(16f))
                    addView(label(getString(R.string.welcome_look), 22f, pal.text, bold = true))
                    addView(label(getString(R.string.welcome_look_text), 14f, pal.secondary).apply { setPadding(0, px(4f), 0, 0) })
                })
                column.addView(backupWelcomeCard())
                column.addView(pageCard(LANGUAGES, languagesSummary()))
                column.addView(pageCard(LAYOUTS, layoutsSummary()))
                column.addView(themeCard())
                column.addView(next)
            }
            STEP_END -> {
                column.addView(card().apply {
                    addView(sectionTitle(R.string.welcome_end))
                    addView(label(getString(R.string.welcome_end_text), 15f, pal.text).apply { setPadding(0, 0, 0, px(6f)) })
                    // What was chosen, each a way into its page of the settings.
                    val theme = prefs.theme.let { if (it == Theme.AUTO) getString(R.string.theme_auto_short) else Theme.displayName(this@SettingsActivity, it) }
                    val on = Gesture.values().filter { it.switchable }
                    val endRows = listOf(
                        Triple(SECTIONS.first { it.id == LANGUAGES }, getString(R.string.languages), languagesSummary()),
                        Triple(SECTIONS.first { it.id == LAYOUTS }, getString(R.string.layouts), layoutsSummary()),
                        Triple(SECTIONS.first { it.id == APPEARANCE }, getString(R.string.theme), theme),
                        Triple(SECTIONS.first { it.id == GESTURES }, getString(R.string.gestures),
                            getString(R.string.gestures_on, on.count { prefs.isOn(it) }, on.size)),
                    )
                    endRows.forEach { (sec, title, summary) ->
                        addView(navRow(sec.icon, title, summary, external = false, inset = false) { prefs.welcomed = true; practiceOnly = false; welcomeStep = 0; show(sec.id) })
                    }
                })
                column.addView(tryCard().apply { getChildAt(0)?.visibility = View.GONE })
                column.addView(next)
            }
            else -> column.addView(practiceCard(Gesture.values()[step], next, last))
        }
    }

    /**
     * Coming from another phone: Android's backup comes back by itself at install, a file
     * can be imported here. Once a backup is back, the card says so instead.
     */
    private fun backupWelcomeCard() = card().apply {
        if (prefs.restored) {
            addView(featureRow(Icons::shield, R.string.welcome_restored, R.string.welcome_restored_text).apply { setPadding(0, 0, 0, 0) })
            return@apply
        }
        addView(sectionTitle(R.string.welcome_backup))
        addView(label(getString(R.string.welcome_backup_text), 14f, pal.secondary).apply { setPadding(0, 0, 0, px(12f)) })
        addView(button(R.string.import_backup) { importLearned() }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /** A line of the welcome: an icon, a title and a sentence. */
    private fun featureRow(
        icon: (android.graphics.Canvas, android.graphics.Paint, Float, Float, Float, Int) -> Unit, title: Int, text: Int,
    ) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, px(12f), 0, 0)
        addView(IconView(icon), LinearLayout.LayoutParams(px(40f), px(40f)).apply { marginEnd = px(14f) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(getString(title), 15f, pal.text, bold = true))
            addView(label(getString(text), 13f, pal.secondary).apply { setPadding(0, px(2f), 0, 0) })
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }

    private fun languagesSummary() = prefs.languages.joinToString(", ") { languageName(it) }

    private fun layoutsSummary(): String {
        val all = Layout.available(assets)
        return prefs.layouts.joinToString(", ") { id -> all.firstOrNull { it.id == id }?.name ?: id }
    }

    private fun summaryOf(sec: Section) = when (sec.id) {
        LANGUAGES -> languagesSummary()
        LAYOUTS -> layoutsSummary()
        else -> getString(sec.summary)
    }

    /** A card holding one row that opens a page of the settings; back from it returns here. */
    private fun pageCard(id: Int, summary: String) = card().apply {
        setPadding(px(8f), px(6f), px(8f), px(6f))
        val sec = SECTIONS.first { it.id == id }
        addView(navRow(sec.icon, getString(sec.title), summary, external = false) { openedFrom = page; show(id) })
    }

    private fun nextStep() {
        welcomeStep++
        if (welcomeStep >= welcomeSteps().size) endWelcome() else show(WELCOME)
    }

    private fun endWelcome() {
        prefs.welcomed = true
        prefs.restored = false
        val back = if (practiceOnly) GESTURES else MAIN
        practiceOnly = false
        welcomeStep = 0
        stepList = null
        currentFocus?.let { getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0) }
        show(back)
    }

    /** A dot per step, the current one long, the ones before it in the accent colour. */
    private fun progressDots(count: Int, current: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        contentDescription = getString(R.string.step_of, current + 1, count)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        for (i in 0 until count) addView(View(context).apply {
            background = rounded(if (i <= current) pal.accent else pal.divider, px(4f).toFloat())
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(px(if (i == current) 22f else 8f), px(8f)).apply { marginEnd = px(6f) })
    }

    /**
     * One gesture to try: what to do, a field to do it in with the keyboard open, a tick when
     * it is done. [next] says Skip until then, and Next after.
     */
    private fun practiceCard(g: Gesture, next: TextView, last: Boolean) = card().apply {
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, px(12f))
            addView(IconView(Icons::gesture), LinearLayout.LayoutParams(px(40f), px(40f)).apply { marginEnd = px(14f) })
            addView(label(getString(g.title), 18f, pal.text, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        })
        val how = getString(g.how) + if (g.goal != 0) " " + getString(g.goal) else ""
        addView(label(how, 15f, pal.text).apply { setPadding(0, 0, 0, px(14f)) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            practiceWarning = this
            addView(label(getString(R.string.practice_keyboard), 14f, pal.secondary).apply { setPadding(0, 0, 0, px(8f)) })
            addView(button(R.string.choose) { getSystemService(InputMethodManager::class.java).showInputMethodPicker() },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(12f) })
        })
        val start = if (g.start != 0) getString(g.start) else ""
        val status = label("", 15f, pal.accent, bold = true).apply {
            setPadding(px(4f), px(10f), 0, px(10f))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        next.text = getString(R.string.skip)
        next.fill(false)
        var ready = false
        var done = false
        var before = start
        var touched = 0L
        fun check(text: String, cursor: Int) {
            if (!ready || done) return
            // A tap in the field moves the cursor too: only the keyboard's moves count.
            if (g == Gesture.CURSOR && android.os.SystemClock.uptimeMillis() - touched < 700) return
            if (!Practice.done(g, start, before, text, cursor)) return
            done = true
            status.text = getString(R.string.practice_done)
            next.text = getString(if (last) R.string.finish_practice else R.string.next)
            next.fill(true)
        }
        val field = object : EditText(context) {
            override fun onSelectionChanged(selStart: Int, selEnd: Int) {
                super.onSelectionChanged(selStart, selEnd)
                text?.let { check(it.toString(), selStart) }
            }

            @SuppressLint("ClickableViewAccessibility")
            override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
                touched = android.os.SystemClock.uptimeMillis()
                return super.onTouchEvent(event)
            }
        }.apply {
            textSize = 17f
            setTextColor(pal.text)
            setHintTextColor(pal.secondary)
            setHint(R.string.try_here)
            background = rounded(pal.field, px(14f).toFloat())
            setPadding(px(16f), px(14f), px(16f), px(14f))
            setText(start)
            setSelection(start.length)
            // The keyboard draws the gesture on its keys until the user touches them.
            privateImeOptions = "app.alfaglyph.demo=${g.name}"
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence, a: Int, b: Int, c: Int) { before = s.toString() }
                override fun onTextChanged(s: CharSequence, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable) = check(s.toString(), selectionStart)
            })
        }
        ready = true
        addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(status)
        // On by default; off here and it is off on the keyboard at once, and the step needs no try.
        if (g.switchable) {
            fun use(on: Boolean) {
                field.isEnabled = on
                field.alpha = if (on) 1f else 0.4f
                if (!done) {
                    next.text = getString(if (on) R.string.skip else if (last) R.string.finish_practice else R.string.next)
                    next.fill(!on)
                }
                val imm = getSystemService(InputMethodManager::class.java)
                if (on) { field.requestFocus(); imm.restartInput(field); imm.showSoftInput(field, 0) }
                else imm.hideSoftInputFromWindow(field.windowToken, 0)
            }
            addView(toggle(getString(R.string.gesture_use), null, prefs.isOn(g)) { on ->
                prefs.set(g, on); use(on); true
            }, indexOfChild(field))
            if (!prefs.isOn(g)) field.post { use(false) }
        }
        addView(next.apply { (layoutParams as LinearLayout.LayoutParams).bottomMargin = 0 })
        // The keyboard opens on the field, and the page keeps the button in sight above it.
        field.post {
            field.requestFocus()
            getSystemService(InputMethodManager::class.java).showSoftInput(field, 0)
        }
        addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> scroll.post { scroll.smoothScrollTo(0, max0(v.bottom - scroll.height + px(16f))) } }
    }

    private fun max0(v: Int) = if (v > 0) v else 0

    /** Every gesture, with a way to try the ones that can be tried. */
    private fun gesturesCard() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(card().apply {
            addView(label(getString(R.string.try_gestures_sub), 15f, pal.text).apply { setPadding(0, 0, 0, px(14f)) })
            addView(button(R.string.try_gestures, filled = true) { practiceOnly = true; welcomeStep = 0; stepList = null; show(WELCOME) })
        })
        // A switch on each gesture that can be turned off, so everyone keeps the ones they like.
        addView(card().apply {
            addView(sectionTitle(R.string.gestures_choose))
            Gesture.values().filter { it.switchable }.forEachIndexed { i, g ->
                if (i > 0) addView(divider())
                addView(toggle(getString(g.title), getString(g.how), prefs.isOn(g)) { prefs.set(g, it); true })
                addView(gestureDemo(g))
            }
        })
        addView(card().apply {
            addView(sectionTitle(R.string.gestures_always))
            Gesture.values().filter { !it.switchable }.forEachIndexed { i, g ->
                if (i > 0) addView(divider())
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, px(12f), 0, px(12f))
                    addView(label(getString(g.title), 16f, pal.text, bold = true))
                    addView(label(getString(g.how), 14f, pal.secondary).apply { setPadding(0, px(3f), 0, 0) })
                })
                if (g == Gesture.ACCENTS) addView(gestureDemo(g))
            }
        })
    }

    /** A small keyboard in the user's theme where a drawn finger does [g] again and again. */
    private fun gestureDemo(g: Gesture): View {
        val theme = demoTheme ?: Theme.load(this, prefs.theme, prefs.accent).also { demoTheme = it }
        return FrameLayout(this).apply {
            clipToOutline = true
            background = rounded(theme.background, px(14f).toFloat())
            // The keyboard the user has now: their layout, so any script and any keys.
            val names = prefs.layouts.map { id -> Layout.available(assets).firstOrNull { it.id == id }?.name ?: id }
            addView(GestureDemo(context, theme, demoLayout ?: Layout.load(assets, prefs.layout).also { demoLayout = it }, names, g), MATCH_PARENT, WRAP_CONTENT)
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(14f) }
        }
    }

    private var demoTheme: Theme? = null
    private var demoLayout: Layout? = null
    /** The welcome, when a page was opened from it, so that back returns there. */
    private var openedFrom = -1

    private var shownStep = 0

    /** How deep a page is: the main page, a section, a page inside a section; the welcome is apart. */
    private fun depth(which: Int) = when (which) {
        MAIN -> 0
        LEARNED, LICENCES -> 2
        WELCOME -> if (practiceOnly) 2 else -1
        else -> if (openedFrom == WELCOME) 0 else 1
    }

    private fun parentOf(which: Int) = when {
        openedFrom == WELCOME -> WELCOME
        else -> when (which) {
            LEARNED -> CORRECTION
            LICENCES -> ABOUT
            else -> MAIN
        }
    }

    // ------------------------------------------------------------ what was learned

    private var learnedModel: app.alfaglyph.dict.UserModel? = null
    private var learnedList: LinearLayout? = null
    private var learnedCount: TextView? = null
    private var learnedQuery = ""

    /**
     * The words the keyboard learned: search, forget one, and how long unused words stay.
     * Read from the file the keyboard writes (it saves when it hides); each change is written
     * at once and the keyboard reads the file again.
     */
    private fun learnedCard() = card().apply {
        val model = app.alfaglyph.dict.UserModel.open(this@SettingsActivity, prefs.learnExpiry)
        learnedModel = model
        learnedQuery = ""
        val days = listOf(0, 90, 180, 365)
        addView(choice(R.string.learn_expiry, R.string.learn_expiry_sub,
            listOf(R.string.expiry_never, R.string.expiry_3m, R.string.expiry_6m, R.string.expiry_1y),
            days.indexOf(prefs.learnExpiry).coerceAtLeast(0)) { i ->
            prefs.learnExpiry = days[i]
            learnedModel?.let { m -> m.expire(days[i]); m.saveNow(); prefs.reloadLearned(); fillLearned() }
        })
        addView(divider())
        if (model == null) {
            addView(label(getString(R.string.learned_locked), 14f, pal.secondary).apply { setPadding(0, px(12f), 0, px(12f)) })
            return@apply
        }
        addView(android.widget.EditText(context).apply {
            setHint(R.string.learned_search); setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { learnedQuery = s?.toString().orEmpty(); fillLearned() }
            })
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(8f) })
        learnedCount = label("", 13f, pal.secondary).apply { setPadding(0, px(8f), 0, px(4f)) }
        addView(learnedCount)
        learnedList = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(learnedList)
        fillLearned()
    }

    private fun fillLearned() {
        val box = learnedList ?: return
        val model = learnedModel ?: return
        box.removeAllViews()
        val all = model.entries()
        val q = app.alfaglyph.dict.Dictionary.fold(learnedQuery.trim())
        val found = all.filter { q.isEmpty() || app.alfaglyph.dict.Dictionary.fold(it.word).contains(q) }
            .sortedWith(compareByDescending<app.alfaglyph.dict.UserModel.Entry> { it.count }.thenBy { it.word })
        learnedCount?.text = if (q.isEmpty()) resources.getQuantityString(R.plurals.learned_count, all.size, all.size)
            else resources.getQuantityString(R.plurals.learned_found, found.size, found.size)
        val today = app.alfaglyph.dict.UserModel.today()
        for (e in found.take(LEARNED_SHOWN)) {
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, px(6f), 0, px(6f))
                val ago = today - e.day
                val whenText = when {
                    ago <= 0 -> getString(R.string.learned_today)
                    ago < 60 -> resources.getQuantityString(R.plurals.learned_days, ago, ago)
                    else -> resources.getQuantityString(R.plurals.learned_months, ago / 30, ago / 30)
                }
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label(e.word, 16f, pal.text, bold = true))
                    addView(label(resources.getQuantityString(R.plurals.learned_times, e.count, e.count) + " · " + whenText, 12f, pal.secondary))
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(label("✕", 18f, pal.secondary).apply {
                    gravity = Gravity.CENTER
                    contentDescription = getString(R.string.learned_remove, e.word)
                    setOnClickListener {
                        model.remove(e.word)
                        model.saveNow()
                        prefs.reloadLearned()
                        fillLearned()
                    }
                }, LinearLayout.LayoutParams(px(48f), px(48f)))
            })
        }
        if (found.size > LEARNED_SHOWN) box.addView(label(getString(R.string.learned_more), 13f, pal.secondary).apply { setPadding(0, px(8f), 0, px(8f)) })
    }

    private fun exportLearned() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_TITLE, "alfaglyph-backup.agb")
        }
        @Suppress("DEPRECATION")
        runCatching { startActivityForResult(intent, EXPORT_LEARNED) }
    }

    private fun importLearned() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        runCatching { startActivityForResult(intent, IMPORT_LEARNED) }
    }

    /** Asks for the file's password (twice when exporting), then runs [then] off the main thread. */
    private fun askPassword(export: Boolean, then: (CharArray) -> Int) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(24f), px(8f), px(24f), 0) }
        fun field(hint: Int) = android.widget.EditText(this).apply {
            setHint(hint)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }.also { box.addView(it) }
        val first = field(R.string.password)
        val again = if (export) field(R.string.password_again) else null
        AlertDialog.Builder(this)
            .setTitle(if (export) R.string.export_learned else R.string.import_learned)
            .setMessage(if (export) R.string.export_sub else R.string.import_sub)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val p = first.text.toString()
                val message = when {
                    p.length < 6 -> R.string.password_short
                    again != null && again.text.toString() != p -> R.string.password_mismatch
                    else -> null
                }
                if (message != null) { toast(message); return@setPositiveButton }
                Thread {
                    val result = then(p.toCharArray())
                    runOnUiThread { toast(result) }
                }.start()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun toast(text: Int) = android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show()

    /** Text shortcuts: each short word and the start of its text; a tap edits, + adds. */
    private var shortcutsBox: LinearLayout? = null

    private fun shortcutsCard() = card().apply {
        addView(sectionTitle(R.string.shortcuts))
        addView(label(getString(R.string.shortcuts_sub), 13f, pal.secondary).apply {
            setLineSpacing(0f, 1.15f); setPadding(0, 0, 0, px(6f))
        })
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        shortcutsBox = box
        addView(box)
        fillShortcuts()
        addView(button(R.string.shortcut_add) { editShortcut(null) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(6f); bottomMargin = px(8f) })
    }

    private fun fillShortcuts() {
        val box = shortcutsBox ?: return
        box.removeAllViews()
        for ((k, v) in app.alfaglyph.dict.Shortcuts.load(this)) {
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, px(10f), 0, px(10f))
                addView(label(k, 15f, pal.text, bold = true), LinearLayout.LayoutParams(px(96f), WRAP_CONTENT))
                addView(label(v.replace('\n', ' '), 14f, pal.secondary).apply {
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                setOnClickListener { editShortcut(k) }
            })
        }
    }

    /** Adds a shortcut (null) or changes or deletes the one for [key]. */
    private fun editShortcut(key: String?) {
        val all = app.alfaglyph.dict.Shortcuts.load(this)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(24f), px(8f), px(24f), 0) }
        val short = android.widget.EditText(this).apply {
            setHint(R.string.shortcut_key); setSingleLine(); setText(key.orEmpty())
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val text = android.widget.EditText(this).apply {
            setHint(R.string.shortcut_text); setText(key?.let { all[it] }.orEmpty())
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 2; maxLines = 6
        }
        box.addView(short); box.addView(text)
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (key == null) R.string.shortcut_add else R.string.shortcut_edit)
            .setView(box)
            .setPositiveButton(R.string.save) { _, _ ->
                val k = app.alfaglyph.dict.Shortcuts.key(short.text.toString())
                val v = text.text.toString().trimEnd()
                if (k == null || v.isEmpty()) {
                    android.widget.Toast.makeText(this, R.string.shortcut_invalid, android.widget.Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val next = LinkedHashMap<String, String>()
                for ((a, b) in all) if (a != key) next[a] = b
                next[k] = v
                app.alfaglyph.dict.Shortcuts.save(this, next)
                prefs.shortcutsChanged()
                fillShortcuts()
            }
            .setNegativeButton(android.R.string.cancel, null)
        if (key != null) dialog.setNeutralButton(R.string.delete) { _, _ ->
            app.alfaglyph.dict.Shortcuts.save(this, all.filterKeys { it != key })
            prefs.shortcutsChanged()
            fillShortcuts()
        }
        dialog.show()
    }

    private fun confirmForget() {
        AlertDialog.Builder(this)
            .setTitle(R.string.forget)
            .setMessage(R.string.forget_sub)
            .setPositiveButton(R.string.delete) { _, _ ->
                app.alfaglyph.dict.UserModel.forget(this)
                app.alfaglyph.dict.TouchModel.forget(this)
                // The logs of test builds go too (what was typed, gestures).
                java.io.File(filesDir, app.alfaglyph.ime.TypingLog.FILE).delete()
                java.io.File(filesDir, "swipe-log.txt").delete()
                prefs.forgetLearned()
                AppLayouts(this).clear()
                android.widget.Toast.makeText(this, R.string.forgotten, android.widget.Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Android's encrypted backup, and a file of everything to carry by hand. */
    private fun backupCard() = card().apply {
        addView(sectionTitle(R.string.backup_title))
        addView(toggle(R.string.backup, R.string.backup_sub, prefs.backup) { prefs.backup = it })
        addView(divider())
        addView(label(getString(R.string.backup_file_sub), 13f, pal.secondary).apply {
            setLineSpacing(0f, 1.15f); setPadding(0, px(10f), 0, px(8f))
        })
        addView(LinearLayout(context).apply {
            addView(button(R.string.export_learned, filled = true) { exportLearned() },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = px(4f) })
            addView(button(R.string.import_learned) { importLearned() },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = px(4f) })
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(8f) })
    }


    /** What the keyboard promises, point by point, and the full privacy policy. */
    private fun privacyCard() = card().apply {
        addView(sectionTitle(R.string.privacy))
        for ((title, text) in listOf(
            R.string.privacy_net to R.string.privacy_net_sub,
            R.string.privacy_local to R.string.privacy_local_sub,
            R.string.privacy_nothing to R.string.privacy_nothing_sub,
        )) addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, px(6f), 0, px(8f))
            addView(IconView(Icons::shield, small = true), LinearLayout.LayoutParams(px(28f), px(28f)).apply { marginEnd = px(14f); topMargin = px(2f) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(getString(title), 15f, pal.text, bold = true))
                addView(label(getString(text), 13f, pal.secondary).apply { setLineSpacing(0f, 1.15f); setPadding(0, px(2f), 0, 0) })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        })
        addView(divider())
        addView(navRow(null, getString(R.string.privacy_policy), getString(R.string.privacy_policy_sub), external = true, inset = false) { open(PRIVACY_URL) })
    }

    /** The project: its code, where to report a problem, and the licences. */
    private fun projectCard() = card().apply {
        setPadding(px(8f), px(10f), px(8f), px(6f))
        addView(sectionTitle(R.string.project).apply { setPadding(px(12f), px(8f), 0, px(4f)) })
        addView(navRow(null, getString(R.string.source_code), SOURCE_URL.removePrefix("https://"), external = true) { open(SOURCE_URL) })
        addView(divider())
        addView(navRow(null, getString(R.string.report_problem), getString(R.string.report_problem_sub), external = true) { open("$SOURCE_URL/issues") })
        addView(divider())
        addView(navRow(null, getString(R.string.licences), getString(R.string.licences_sum), external = false) { show(LICENCES) })
    }

    /** Where the words come from: the licences ask to say so. Web addresses open in the browser. */
    private fun licencesCard() = card().apply {
        addView(label(getString(R.string.licences_text), 14f, pal.secondary).apply {
            setLineSpacing(0f, 1.25f)
            setTextIsSelectable(true)
            android.text.util.Linkify.addLinks(this, android.text.util.Linkify.WEB_URLS)
            setLinkTextColor(pal.accent)
        })
    }

    /** Opens a web page in the browser: the keyboard itself never goes online. */
    private fun open(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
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
        if (page != WELCOME) setupCard?.visibility = if (chosen) View.GONE else View.VISIBLE
        readyRow?.visibility = if (chosen) View.VISIBLE else View.GONE
        val steps = setupCard?.let { c -> (0 until c.childCount).mapNotNull { c.getChildAt(it) as? StepRow } }.orEmpty()
        steps.getOrNull(0)?.set(done = enabled, active = !enabled)
        steps.getOrNull(1)?.set(done = chosen, active = enabled && !chosen)
        practiceWarning?.visibility = if (chosen) View.GONE else View.VISIBLE
    }


    // ------------------------------------------------------------ widgets

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(pal.card, px(24f).toFloat())
        setPadding(px(20f), px(18f), px(20f), px(18f))
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = px(14f) }
    }

    /** A rounded button: filled with the accent for the main action, outlined for the others. */
    private fun button(text: Int, filled: Boolean = false, onClick: () -> Unit) =
        label(getString(text), 15f, pal.accent, bold = true).apply {
            gravity = Gravity.CENTER
            fill(filled)
            setPadding(px(12f), px(13f), px(12f), px(13f))
            setOnClickListener { onClick() }
        }

    private fun TextView.fill(filled: Boolean) {
        val r = px(22f).toFloat()
        val shape = if (filled) rounded(pal.accent, r) else GradientDrawable().apply { cornerRadius = r; setStroke(px(1f), pal.divider) }
        background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(pal.accentSoft), shape, rounded(Color.WHITE, r))
        setTextColor(if (filled) pal.onAccent else pal.accent)
    }

    /**
     * A row that leads somewhere: an icon (or none), a title and a line under it, and an arrow:
     * › for a page of the settings, ↗ for a web page.
     */
    private fun navRow(
        icon: ((android.graphics.Canvas, android.graphics.Paint, Float, Float, Float, Int) -> Unit)?,
        title: String, summary: String, external: Boolean, inset: Boolean = true, onClick: () -> Unit,
    ) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        // Rows that fill a card on their own (the sections) keep room on the left; a row
        // under other content starts where that content starts.
        setPadding(if (inset) px(12f) else 0, px(14f), if (inset) px(8f) else 0, px(14f))
        if (icon != null) addView(IconView(icon), LinearLayout.LayoutParams(px(40f), px(40f)).apply { marginEnd = px(14f) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(title, 16f, pal.text, bold = true))
            addView(label(summary, 13f, pal.secondary).apply {
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, px(2f), 0, 0)
            })
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(label(if (external) "↗" else "›", if (external) 18f else 26f, pal.secondary).apply { setPadding(px(12f), 0, 0, px(if (external) 0f else 4f)) })
        background = android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(pal.accentSoft), null, rounded(Color.WHITE, px(16f).toFloat()))
        if (external) contentDescription = "$title, ${getString(R.string.opens_browser)}"
        setOnClickListener { onClick() }
    }

    /** An icon of the keyboard's own set, in the accent colour on a soft round background. */
    @SuppressLint("ViewConstructor")
    private inner class IconView(
        private val icon: (android.graphics.Canvas, android.graphics.Paint, Float, Float, Float, Int) -> Unit,
        private val small: Boolean = false,
    ) : View(this@SettingsActivity) {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)

        init {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(pal.accentSoft) }
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: android.graphics.Canvas) =
            icon(canvas, paint, width / 2f, height / 2f, width * (if (small) 0.6f else 0.55f), pal.accent)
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
    private fun toggle(title: Int, subtitle: Int, value: Boolean, onChange: (Boolean) -> Unit): View =
        toggle(getString(title), getString(subtitle), value) { onChange(it); true }

    /** A row with a switch; [onChange] returns false to refuse the change. */
    private fun toggle(title: String, subtitle: String?, value: Boolean, onChange: (Boolean) -> Boolean): View {
        val switch = Switch(this).apply {
            // The settings are the truth: Android must not restore an old state here, which
            // would also run the listener and write it back.
            isSaveEnabled = false
            isChecked = value
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(pal.accent, pal.secondary),
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(pal.accentSoft, pal.divider),
            )
            setOnCheckedChangeListener { button, checked -> if (!onChange(checked)) button.isChecked = !checked }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(12f), 0, px(12f))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                // Names in right-to-left scripts (עברית) start on the left like the others.
                addView(label(title, 16f, pal.text).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
                if (subtitle != null) addView(label(subtitle, 13f, pal.secondary).apply { setPadding(0, px(2f), px(8f), 0) })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(switch)
            setOnClickListener { switch.toggle() }
        }
    }

    /** A setting with a few values: title, explanation, and a row of buttons, one chosen. */
    private val accentDots = ArrayList<Pair<String, View>>()
    private var showAccents: () -> Unit = {}

    /**
     * The accent colour: a row of colour dots, the chosen one ringed, and a last rainbow dot
     * that opens a picker for any colour. It colours themes that have no accent of their own.
     */
    private fun accentRow(): View {
        val names = mapOf(
            "vermilion" to R.string.accent_vermilion, "amber" to R.string.accent_amber, "lime" to R.string.accent_lime,
            "teal" to R.string.accent_teal, "blue" to R.string.accent_blue, "violet" to R.string.accent_violet,
            "pink" to R.string.accent_pink, "graphite" to R.string.accent_graphite,
        )
        val dark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(10f), 0, 0) }
        val custom = View(this).apply {
            contentDescription = getString(R.string.accent_custom)
            setOnClickListener { pickAccent() }
        }
        fun ring(id: String) = if (id == prefs.accent) pal.text else Color.TRANSPARENT
        showAccents = {
            val chosen = prefs.accent
            accentDots.forEach { (id, dot) ->
                val a = Accent.of(id)
                dot.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (dark) a.dark else a.light)
                    setStroke(px(3f), ring(id))
                }
            }
            custom.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (Accent.isCustom(chosen)) setColor(Accent.of(chosen).dark)
                else {
                    gradientType = GradientDrawable.SWEEP_GRADIENT
                    colors = intArrayOf(0xFFFF5A5A.toInt(), 0xFFFFD84A.toInt(), 0xFF5BE37D.toInt(), 0xFF4AC8FF.toInt(), 0xFF9D7BFF.toInt(), 0xFFFF5A5A.toInt())
                }
                setStroke(px(3f), if (Accent.isCustom(chosen)) pal.text else Color.TRANSPARENT)
            }
        }
        accentDots.clear()
        fun cell(v: View) = row.addView(FrameLayout(this).apply {
            addView(v, FrameLayout.LayoutParams(px(32f), px(32f), Gravity.CENTER))
        }, LinearLayout.LayoutParams(0, px(42f), 1f))
        Accent.ALL.forEach { a ->
            val dot = View(this).apply {
                contentDescription = getString(names.getValue(a.id))
                setOnClickListener { prefs.accent = a.id; recolour() }
            }
            accentDots += a.id to dot
            cell(dot)
        }
        cell(custom)
        showAccents()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, px(8f), 0, px(14f))
            addView(label(getString(R.string.accent), 16f, pal.text))
            addView(label(getString(R.string.accent_sub), 13f, pal.secondary).apply { setPadding(0, px(2f), px(8f), 0) })
            addView(row)
        }
    }

    /** Any accent colour: hue, saturation and brightness sliders, or a hex code, with a preview. */
    private fun pickAccent() {
        val start = Accent.of(prefs.accent).dark
        val hsv = FloatArray(3).also { Color.colorToHSV(start, it) }
        val preview = label("↵  " + getString(R.string.accent_preview), 16f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, px(12f), 0, px(12f))
        }
        val hex = android.widget.EditText(this).apply {
            setSingleLine()
            textSize = 15f
            setTextColor(pal.text)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        var updating = false
        fun color() = Color.HSVToColor(hsv)
        fun refresh(fromHex: Boolean = false) {
            val c = color()
            preview.background = rounded(c, px(22f).toFloat())
            preview.setTextColor(Accent.textOn(c))
            if (!fromHex) { updating = true; hex.setText("#%06X".format(c and 0xFFFFFF)); updating = false }
        }
        val bars = ArrayList<SeekBar>()
        fun bar(title: Int, max: Int, value: Float, set: (Float) -> Unit): View {
            val sb = SeekBar(this).apply {
                this.max = max
                progress = value.toInt()
                progressTintList = ColorStateList.valueOf(pal.accent)
                thumbTintList = ColorStateList.valueOf(pal.accent)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, v: Int, fromUser: Boolean) { if (fromUser) { set(v.toFloat()); refresh() } }
                    override fun onStartTrackingTouch(s: SeekBar) {}
                    override fun onStopTrackingTouch(s: SeekBar) {}
                })
            }
            bars += sb
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, px(10f), 0, 0)
                addView(label(getString(title), 13f, pal.secondary))
                addView(sb)
            }
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(22f), px(12f), px(22f), 0)
            addView(preview)
            addView(bar(R.string.hue, 360, hsv[0]) { hsv[0] = it })
            addView(bar(R.string.saturation, 100, hsv[1] * 100) { hsv[1] = it / 100f })
            addView(bar(R.string.brightness, 100, hsv[2] * 100) { hsv[2] = it / 100f })
            addView(hex)
        }
        hex.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(e: android.text.Editable) {
                if (updating) return
                val c = runCatching { Color.parseColor(e.toString().trim().let { if (it.startsWith("#")) it else "#$it" }) }.getOrNull() ?: return
                if (e.length !in 6..7) return
                Color.colorToHSV(c, hsv)
                bars[0].progress = hsv[0].toInt(); bars[1].progress = (hsv[1] * 100).toInt(); bars[2].progress = (hsv[2] * 100).toInt()
                refresh(fromHex = true)
            }
            override fun beforeTextChanged(s: CharSequence, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence, a: Int, b: Int, c: Int) {}
        })
        refresh()
        AlertDialog.Builder(this)
            .setTitle(R.string.accent_custom)
            .setView(body)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                prefs.accent = "#%06X".format(color() and 0xFFFFFF)
                recolour()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun choice(title: Int, subtitle: Int, options: List<Int>, value: Int, onPick: (Int) -> Unit): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(10f), 0, 0) }
        val buttons = options.map { label(getString(it), 14f, pal.text).apply { gravity = Gravity.CENTER; setPadding(px(8f), px(9f), px(8f), px(9f)) } }
        fun show(chosen: Int) = buttons.forEachIndexed { i, b ->
            b.background = rounded(if (i == chosen) pal.accent else pal.divider, px(18f).toFloat())
            b.setTextColor(if (i == chosen) pal.onAccent else pal.text)
        }
        buttons.forEachIndexed { i, b ->
            b.setOnClickListener { show(i); onPick(i) }
            row.addView(b, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = px(8f) })
        }
        show(value)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, px(12f), 0, px(12f))
            addView(label(getString(title), 16f, pal.text))
            addView(label(getString(subtitle), 13f, pal.secondary).apply { setPadding(0, px(2f), px(8f), 0) })
            addView(row)
        }
    }

    private var lastBuzz = 0L

    /** Lets the user feel the strength while moving the slider. */
    private fun buzz(strength: Int) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastBuzz < 80) return
        lastBuzz = now
        val v = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S)
            (getSystemService(VIBRATOR_MANAGER_SERVICE) as? android.os.VibratorManager)?.defaultVibrator
        else @Suppress("DEPRECATION") getSystemService(VIBRATOR_SERVICE) as? android.os.Vibrator
        if (v == null || !v.hasVibrator() || android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return
        // The same pulse as the keys (KeyboardView.vibrateNow).
        val s = strength / 100f
        val amplitude = v.hasAmplitudeControl()
        val amp = if (amplitude) (40 + 215 * s).toInt().coerceIn(1, 255) else android.os.VibrationEffect.DEFAULT_AMPLITUDE
        v.vibrate(android.os.VibrationEffect.createOneShot(if (amplitude) (8 + 22 * s).toLong() else (20 + 40 * s).toLong(), amp))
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

    /**
     * The colours of these pages: the phone's neutral tones for the background and cards, and
     * the accent colour chosen for the keyboard, so the settings look like the keys.
     */
    private fun palette(): Palette {
        val night = isNight()
        val background = if (night) systemColor("system_neutral1_900", 0xFF111316.toInt()) else systemColor("system_neutral1_50", 0xFFF2F3F7.toInt())
        val card = if (night) systemColor("system_neutral1_800", 0xFF1E2024.toInt()) else Color.WHITE
        val (accent, onAccent) = app.alfaglyph.theme.Accent.of(prefs.accent).forBackground(background)
        return Palette(
            background = background,
            card = card,
            text = if (night) 0xFFE8EAED.toInt() else 0xFF1B1C1F.toInt(),
            secondary = if (night) 0xFFA8ADB4.toInt() else 0xFF5F6368.toInt(),
            accent = accent,
            onAccent = onAccent,
            // The accent faded into the card: the round backgrounds of icons, the ripples.
            accentSoft = blend(card, accent, if (night) 0.28f else 0.18f),
            divider = if (night) 0x22FFFFFF else 0x1F000000,
            field = if (night) 0x14FFFFFF else 0x0D000000,
        )
    }

    private fun blend(a: Int, b: Int, f: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt(),
    )

    /** A new accent colour: these pages take it too, where they are. */
    private fun recolour() {
        val y = scroll.scrollY
        // The page is built again in the new colours under a picture of the old one, which
        // then fades: no flash, no jump to the top.
        val root = scroll.parent as FrameLayout
        val cover = runCatching {
            android.graphics.Bitmap.createBitmap(root.width, root.height, android.graphics.Bitmap.Config.ARGB_8888)
                .also { root.draw(android.graphics.Canvas(it)) }
        }.getOrNull()?.let { shot -> ImageView(this).apply { setImageBitmap(shot) } }
        cover?.let { root.addView(it, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) }
        pal = palette()
        window.decorView.setBackgroundColor(pal.background)
        show(page)
        // Back to the same place once the new page is laid out, then the old picture fades.
        val column = scroll.getChildAt(0)
        column.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                v.removeOnLayoutChangeListener(this)
                scroll.scrollTo(0, y)
                cover?.animate()?.alpha(0f)?.setStartDelay(30)?.setDuration(260)?.withEndAction { root.removeView(cover) }
            }
        })
    }

    private fun versionName(): String =
        runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty()

    private companion object {
        const val PAGE = "page"
        const val MAIN = 0
        const val LANGUAGES = 1
        const val APPEARANCE = 2
        const val CORRECTION = 3
        const val KEYS = 4
        const val ABOUT = 5
        const val LEARNED = 6
        const val LEARNED_SHOWN = 200

        const val LICENCES = 7
        const val GESTURES = 8
        const val WELCOME = 9
        const val LAYOUTS = 10
        const val APP_LANGUAGE = 11
        const val WELCOME_STEP = "welcome_step"
        const val UI_LOCALE = "ui_locale"
        /** The languages the settings are translated into (res/values-*, xml/locales_config). */
        val UI_LANGUAGES = listOf("en", "it", "es", "fr", "de", "pt")
        const val PRACTICE_ONLY = "practice_only"
        const val STEP_INTRO = -1
        const val STEP_LOOK = -2
        const val STEP_END = -3
        const val SOURCE_URL = "https://github.com/baf93/Alfaglyph"
        const val PRIVACY_URL = "$SOURCE_URL/blob/main/PRIVACY.md"

        class Section(
            val id: Int, val title: Int, val summary: Int,
            val icon: (android.graphics.Canvas, android.graphics.Paint, Float, Float, Float, Int) -> Unit,
        )

        val SECTIONS = listOf(
            Section(LANGUAGES, R.string.languages, 0, Icons::globe),
            Section(LAYOUTS, R.string.layouts, 0) { c, p, x, y, sz, col -> Icons.keyboard(c, p, x, y, sz, col, 0) },
            Section(APPEARANCE, R.string.appearance, R.string.appearance_sum, Icons::palette),
            Section(CORRECTION, R.string.section_correction, R.string.correction_sum, Icons::pencil),
            Section(KEYS, R.string.section_keys, R.string.keys_sum, Icons::vibrate),
            Section(GESTURES, R.string.gestures, R.string.gestures_sum, Icons::gesture),
            Section(ABOUT, R.string.section_about, R.string.about_sum, Icons::shield),
        )
        const val PICK_THEME = 1
        const val EXPORT_LEARNED = 2
        const val IMPORT_LEARNED = 3
        const val PICK_DICTIONARIES = 4
        const val MIN_HEIGHT = 70
        const val MIN_TEXT = 70
        const val MAX_TEXT = 130
        const val MAX_HEIGHT = 160
    }

}
