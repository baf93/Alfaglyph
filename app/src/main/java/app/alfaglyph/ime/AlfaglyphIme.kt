package app.alfaglyph.ime

import android.content.Intent
import android.content.SharedPreferences
import android.inputmethodservice.InputMethodService
import android.inputmethodservice.InputMethodService.Insets
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import app.alfaglyph.keyboard.Icons.Enter
import app.alfaglyph.keyboard.KeyboardView
import app.alfaglyph.layout.Layout
import app.alfaglyph.settings.Prefs
import app.alfaglyph.settings.SettingsActivity
import app.alfaglyph.theme.Theme

/**
 * The input method service: connects the keyboard view to the app being typed in.
 * No network, no storage of what is typed.
 */
class AlfaglyphIme : InputMethodService(), KeyboardView.Listener {

    private lateinit var prefs: Prefs
    private var view: KeyboardView? = null
    private var layout: Layout? = null
    private var theme: Theme? = null
    private var lastSpace = 0L

    /** Settings changed while the keyboard is open (height, theme...): show them at once. */
    private val settingsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        if (isInputViewShown) applySettings()
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        prefs.raw.registerOnSharedPreferenceChangeListener(settingsListener)
    }

    override fun onDestroy() {
        prefs.raw.unregisterOnSharedPreferenceChangeListener(settingsListener)
        super.onDestroy()
    }

    private fun applySettings() {
        val v = view ?: return
        val l = layout ?: Layout.load(assets, DEFAULT_LAYOUT).also { layout = it }
        val themeId = prefs.theme.let { if (it == Theme.AUTO) Theme.autoId(this) else it }
        val t = theme?.takeIf { it.id == themeId } ?: Theme.load(this, themeId).also { theme = it }
        v.configure(
            l, t,
            KeyboardView.Options(
                heightPercent = prefs.heightPercent,
                vibration = prefs.vibration,
                sound = prefs.sound,
                hints = prefs.hints,
            ),
        )
    }

    override fun onCreateInputView(): View = KeyboardView(this, this).also { view = it }

    /**
     * The keyboard view starts with a clear band where the key bubbles of the top row
     * can rise: the app keeps that space and its touches, as if the band were not there.
     */
    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val band = view?.takeIf { it.isShown }?.overlay?.toInt() ?: return
        outInsets.contentTopInsets += band
        outInsets.visibleTopInsets += band
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_CONTENT
    }

    /** The phone's own text box in landscape takes half the screen: we never want it. */
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val v = view ?: return
        applySettings()
        v.setPage(
            when (info.inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_DATETIME -> Layout.NUMBERS
                InputType.TYPE_CLASS_PHONE -> Layout.PHONE
                else -> if (restarting) v.currentPage else Layout.LETTERS
            },
        )
        v.enter = enterKind(info)
        v.showGlobe = shouldOfferSwitchingToNextInputMethod()
        updateShift()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        updateShift()
    }

    private fun updateShift() {
        val ic = currentInputConnection
        val info = currentInputEditorInfo
        val caps = prefs.autoCaps && ic != null && info != null && info.inputType != 0 &&
            ic.getCursorCapsMode(info.inputType) != 0
        view?.setAutoShift(caps)
    }

    private fun enterKind(info: EditorInfo): Enter {
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return Enter.NEWLINE
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_GO -> Enter.GO
            EditorInfo.IME_ACTION_SEARCH -> Enter.SEARCH
            EditorInfo.IME_ACTION_SEND -> Enter.SEND
            EditorInfo.IME_ACTION_NEXT -> Enter.NEXT
            EditorInfo.IME_ACTION_PREVIOUS -> Enter.PREVIOUS
            EditorInfo.IME_ACTION_DONE -> Enter.DONE
            else -> Enter.NEWLINE
        }
    }

    // ------------------------------------------------------------- listener

    override fun onText(text: String) {
        currentInputConnection?.commitText(text, 1)
        lastSpace = 0L
    }

    override fun onSpace() {
        val ic = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        if (prefs.doubleSpacePeriod && now - lastSpace < DOUBLE_SPACE_MS) {
            val before = ic.getTextBeforeCursor(2, 0)
            if (before != null && before.length == 2 && before[1] == ' ' && Character.isLetterOrDigit(before[0])) {
                ic.beginBatchEdit()
                ic.deleteSurroundingText(1, 0)
                ic.commitText(". ", 1)
                ic.endBatchEdit()
                lastSpace = 0L
                return
            }
        }
        ic.commitText(" ", 1)
        lastSpace = now
    }

    override fun onDelete() {
        val ic = currentInputConnection ?: return
        lastSpace = 0L
        if (!ic.getSelectedText(0).isNullOrEmpty()) ic.commitText("", 1)
        // The editor deletes a whole character as the user sees it (emoji, accents, syllables).
        else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    override fun onEnter() {
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo
        lastSpace = 0L
        val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
        val noAction = info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        val multiline = info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
        when {
            !noAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED ->
                ic.performEditorAction(action)
            multiline -> ic.commitText("\n", 1)
            else -> sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    override fun onCursor(steps: Int) {
        val code = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(kotlin.math.abs(steps)) { sendDownUpKeyEvents(code) }
    }

    override fun onNextKeyboard() {
        switchToNextInputMethod(false)
    }

    override fun onKeyboardPicker() {
        getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
    }

    override fun onSettings() {
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    companion object {
        private const val DEFAULT_LAYOUT = "qwerty"
        private const val DOUBLE_SPACE_MS = 700L
    }
}
