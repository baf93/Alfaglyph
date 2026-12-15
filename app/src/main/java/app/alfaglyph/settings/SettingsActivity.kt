package app.alfaglyph.settings

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import app.alfaglyph.R
import app.alfaglyph.theme.Theme

/** First run (turn the keyboard on, choose it) and the few settings. */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var status: TextView
    private lateinit var enableButton: Button
    private lateinit var chooseButton: Button

    private val dp get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * dp).toInt()
            setPadding(pad, pad, pad, pad)
        }
        column.addView(TextView(this).apply {
            setText(R.string.app_name); textSize = 28f; typeface = Typeface.DEFAULT_BOLD
        })
        column.addView(text(R.string.tagline))

        column.addView(title(R.string.setup))
        status = text(0)
        column.addView(status)
        enableButton = Button(this).apply {
            setText(R.string.enable)
            setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        }
        chooseButton = Button(this).apply {
            setText(R.string.choose)
            setOnClickListener { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
        }
        column.addView(enableButton)
        column.addView(chooseButton)
        column.addView(EditText(this).apply { setHint(R.string.try_here) })

        column.addView(title(R.string.theme))
        val group = RadioGroup(this)
        val ids = listOf(Theme.AUTO) + Theme.BUILT_IN
        ids.forEachIndexed { index, id ->
            group.addView(RadioButton(this).apply {
                this.id = View.generateViewId()
                text = if (id == Theme.AUTO) getString(R.string.theme_auto) else Theme.displayName(this@SettingsActivity, id)
                isChecked = prefs.theme == id
                setOnClickListener { prefs.theme = ids[index] }
            })
        }
        column.addView(group)

        column.addView(title(R.string.height))
        column.addView(SeekBar(this).apply {
            max = 60
            progress = prefs.heightPercent - 70
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, value: Int, fromUser: Boolean) {
                    if (fromUser) prefs.heightPercent = 70 + value
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        })

        column.addView(title(R.string.typing))
        column.addView(toggle(R.string.vibration, prefs.vibration) { prefs.vibration = it })
        column.addView(toggle(R.string.sound, prefs.sound) { prefs.sound = it })
        column.addView(toggle(R.string.auto_caps, prefs.autoCaps) { prefs.autoCaps = it })
        column.addView(toggle(R.string.double_space, prefs.doubleSpacePeriod) { prefs.doubleSpacePeriod = it })
        column.addView(toggle(R.string.hints, prefs.hints) { prefs.hints = it })

        column.addView(title(R.string.privacy))
        column.addView(text(R.string.privacy_text))

        actionBar?.hide()
        val scroll = ScrollView(this).apply { addView(column, MATCH_PARENT, WRAP_CONTENT) }
        // Android 15+ draws apps edge to edge: keep the content clear of the status and navigation bars.
        val pad = (20 * dp).toInt()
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

    private fun updateStatus() {
        val imm = getSystemService(InputMethodManager::class.java)
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        val chosen = current.startsWith("$packageName/")
        status.setText(
            when {
                chosen -> R.string.status_ready
                enabled -> R.string.status_enabled
                else -> R.string.status_off
            },
        )
        enableButton.isEnabled = !enabled
        chooseButton.isEnabled = enabled && !chosen
    }

    private fun title(res: Int) = TextView(this).apply {
        setText(res); textSize = 18f; typeface = Typeface.DEFAULT_BOLD
        setPadding(0, (24 * dp).toInt(), 0, (8 * dp).toInt())
    }

    private fun text(res: Int) = TextView(this).apply {
        if (res != 0) setText(res)
        textSize = 15f
        gravity = Gravity.START
    }

    @Suppress("DEPRECATION")
    private fun toggle(res: Int, value: Boolean, onChange: (Boolean) -> Unit) = Switch(this).apply {
        setText(res); isChecked = value; textSize = 15f
        setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt())
        setOnCheckedChangeListener { _, checked -> onChange(checked) }
    }
}
