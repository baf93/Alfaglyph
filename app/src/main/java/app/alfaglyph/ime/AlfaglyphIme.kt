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
import app.alfaglyph.dict.Decoder
import app.alfaglyph.dict.SwipeDecoder
import app.alfaglyph.dict.TouchModel
import app.alfaglyph.dict.UserModel
import app.alfaglyph.dict.Dictionary
import app.alfaglyph.dict.NextWords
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
    private var themeAccent = ""
    /** The word the last swipe wrote, right before the cursor, and the other words it could be. */
    private var swiped: String? = null
    private var swipeSpace = false
    private var swipeAlternatives: List<String> = emptyList()
    private var lastSpace = 0L

    /** Dictionaries of the languages being written, opened when first needed. */
    private val dictionaries = HashMap<String, Dictionary?>()

    /** False in fields where words must not be guessed: passwords, addresses, numbers... */
    private var suggest = false

    /** The last automatic correction (typed, written), until another key: delete undoes it. */
    private var corrected: Pair<String, String>? = null

    /**
     * An automatic correction, remembered so the user can change their mind later: back at
     * the end of the word, the strip offers the word as typed and the other candidates.
     * [start] is where it begins in the text; it counts only while the text there still matches.
     */
    private class Fix(val typed: String, val written: String, val alts: List<String>, val start: Int)
    private val fixes = ArrayDeque<Fix>()
    /** The correction whose word the cursor is back at, offered in the strip. */
    private var revisit: Fix? = null
    /** The other candidates of the last correction, offered next to the word as typed. */
    private var fixAlts: List<String> = emptyList()
    /** Words the user took back from a correction: not corrected again in this session. */
    private val rejected = HashSet<String>()

    /** Where each letter of the word being typed was tapped (null: not known, e.g. from a popup). */
    private val taps = ArrayList<Decoder.Tap?>()

    /** Joins letters into syllables for layouts that ask for it (Korean); null otherwise. */
    private var composer: Composer? = null
    private var composerName: String? = null

    /** The last thing typed was a suggestion with its space: punctuation goes before that space. */
    private var pickedSpace = false

    /** Settings changed while the keyboard is open (height, theme...): show them at once. */
    private val settingsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        // What was learned was deleted in the settings, or learning was turned off: forget the copy here.
        if (key == Prefs.FORGOTTEN) learned?.forgetAll()
        if (key == Prefs.FORGOTTEN || key == Prefs.LEARN) { learned?.save(); learned = null; learnedOpened = false }
        if (key == Prefs.FORGOTTEN || key == Prefs.LEARN) { if (key == Prefs.LEARN) touch?.save(); touch = null; touchOpened = false }
        // A file was imported in its place: read it again, without writing the old copy over it.
        if (key == Prefs.RELOAD_LEARNED) { learned = null; learnedOpened = false; shortcutCache = null }
        if (key == Prefs.SHORTCUTS) shortcutCache = null
        // Recent emoji change at every emoji: nothing to re-apply for them.
        if (key != Prefs.RECENT_EMOJI && isInputViewShown) applySettings()
    }

    /** What the keyboard learned from the user's writing; null if turned off or the phone is still locked. */
    private var learned: UserModel? = null
    private var learnedOpened = false
    private fun learned(): UserModel? {
        if (!prefs.learn) return null
        if (!learnedOpened) { learned = UserModel.open(this, prefs.learnExpiry); learnedOpened = learned != null }
        return learned
    }

    // ------------------------------------------------------------ where the fingers land

    private var touch: TouchModel? = null
    private var touchOpened = false
    private fun touchModel(): TouchModel? {
        if (!prefs.learn) return null
        if (!touchOpened) { touch = TouchModel.open(this); touchOpened = touch != null }
        return touch
    }

    /** Layout, orientation and one-hand mode: taps differ between them. */
    private fun touchMode(): String =
        "${prefs.layout} ${if (resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) "land" else "port"}" +
            if (prefs.oneHand != 0) " one${prefs.oneHand}" else ""

    /** The keys for the tap decoder: centres moved to where this user taps them ([TouchModel]). */
    private fun tapKeys(v: KeyboardView): Decoder.Keys = touchModel()?.adjust(touchMode(), v.keyMap) ?: v.keyMap

    /** A word kept as typed, one tap per letter, teaches where each key is really tapped. */
    private fun learnTouch(word: String) {
        val v = view ?: return
        if (corrected != null || swiped != null) return
        val folded = Dictionary.fold(word)
        if (folded.length != word.length || taps.size != folded.length || taps.any { it == null }) return
        touchModel()?.learn(touchMode(), folded, taps.map { it!! }, v.keyMap)
    }

    /** Learns the word right before the cursor, as it ends; [weight] more when the user chose it on purpose. */
    private fun learnCurrent(weight: Int = 1) {
        if (swiped != null) endSwipeRecord("kept", swiped)
        if (!suggest || composer != null || !mayLearn(currentInputEditorInfo)) return
        val word = currentWord().replace('’', '\'')
        if (word.length < 1 || word.length > MAX_WORD) return
        learned()?.learn(word, previousWord(word), weight)
        learnTouch(word)
    }

    /**
     * Test builds only, for tuning swipe: each gesture with its candidates and how it ended
     * (kept, swapped for an alternative, deleted), in the app's private storage
     * (swipe-log.txt), never from fields that ask not to learn. Read with adb run-as.
     */
    private val logSwipes by lazy { applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0 }
    private var swipeRecord: org.json.JSONObject? = null

    private fun endSwipeRecord(outcome: String, word: String?) {
        val r = swipeRecord ?: return
        swipeRecord = null
        r.put("out", outcome); if (word != null) r.put("word", word)
        val line = r.toString() + "\n"
        val file = java.io.File(filesDir, "swipe-log.txt")
        swipeLogIo.execute { runCatching { if (file.length() < 20_000_000) file.appendText(line) } }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        flushSwipe()
        super.onFinishInputView(finishingInput)
        learned?.save()
        touch?.save()
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        prefs.raw.registerOnSharedPreferenceChangeListener(settingsListener)
        getSystemService(android.content.ClipboardManager::class.java)?.addPrimaryClipChangedListener(clipListener)
    }

    override fun onDestroy() {
        getSystemService(android.content.ClipboardManager::class.java)?.removePrimaryClipChangedListener(clipListener)
        prefs.raw.unregisterOnSharedPreferenceChangeListener(settingsListener)
        super.onDestroy()
    }

    private val appLayouts by lazy { app.alfaglyph.settings.AppLayouts(this) }

    private fun applySettings() {
        val v = view ?: return
        val layoutId = prefs.layout
        val l = layout?.takeIf { it.id == layoutId } ?: Layout.load(assets, layoutId).also { layout = it }
        if (l.composer != composerName) { finishComposing(); composer = Composer.of(l.composer); composerName = l.composer }
        val themeId = prefs.theme.let { if (it == Theme.AUTO) Theme.autoId(this) else it }
        val accent = prefs.accent
        val t = theme?.takeIf { it.id == themeId && themeAccent == accent }
            ?: Theme.load(this, themeId, accent).also { theme = it; themeAccent = accent }
        v.configure(
            l, t,
            KeyboardView.Options(
                heightPercent = prefs.heightPercent,
                textPercent = prefs.textPercent,
                vibration = prefs.vibration,
                vibrationStrength = prefs.vibrationStrength,
                sound = prefs.sound,
                hints = prefs.hints,
                oneHand = prefs.oneHand,
                // Not in password and number fields: there are no words to find there.
                swipe = prefs.swipe && suggest,
            ),
        )
        val ids = prefs.layouts
        v.recentEmoji = prefs.recentEmoji
        v.layoutNames = ids.map { id -> if (id == l.id) l.name else Layout.load(assets, id).name }
        v.currentLayout = ids.indexOf(l.id)
        // Capitals follow the written language the keys are made for (Turkish keys: Turkish rules).
        val writing = prefs.languages
        val rules = writing.firstOrNull { it in l.languages } ?: l.languages.firstOrNull() ?: writing.first()
        v.writing = writing.joinToString(" · ") { it.uppercase(java.util.Locale.ROOT) } to java.util.Locale.forLanguageTag(rules)
    }

    override fun onCreateInputView(): View {
        val v = KeyboardView(this, this).also { view = it }
        val chips = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        autofillChips = chips
        autofillBar = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            addView(chips, android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT))
        }
        return android.widget.FrameLayout(this).apply {
            addView(v)
            addView(autofillBar, android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, 0))
        }
    }

    // ------------------------------------------------------------------ clipboard

    /**
     * What the user copied, newest first, in memory only: never written anywhere, gone when
     * the keyboard stops, each clip forgotten after an hour. Text the app that copied it
     * marks as sensitive (a password from a password manager, Android 13+) is shown as dots
     * and forgotten after two minutes. Not kept: text copied while a field that asks not to
     * learn is open, and very long text.
     */
    private class Clip(val text: String, val time: Long, val sensitive: Boolean)
    private val clipHistory = ArrayList<Clip>()

    private val clipListener = android.content.ClipboardManager.OnPrimaryClipChangedListener { readClipboard() }

    private fun readClipboard() {
        val cm = getSystemService(android.content.ClipboardManager::class.java) ?: return
        val clip = runCatching { cm.primaryClip }.getOrNull() ?: return
        val sensitive = clip.description?.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true
        if (isInputViewShown && !mayLearn(currentInputEditorInfo)) return
        val text = (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).text?.toString() }.joinToString("\n").trim()
        if (text.isEmpty() || text.length > MAX_CLIP) return
        val now = SystemClock.elapsedRealtime()
        if (clipHistory.firstOrNull()?.text == text) return
        clipHistory.removeAll { it.text == text }
        clipHistory.add(0, Clip(text, now, sensitive))
        while (clipHistory.size > CLIPS) clipHistory.removeAt(clipHistory.size - 1)
        view?.clips = currentClips()
    }

    private fun currentClips(): List<app.alfaglyph.keyboard.ClipboardPanel.Item> {
        val now = SystemClock.elapsedRealtime()
        clipHistory.removeAll { now - it.time > if (it.sensitive) SENSITIVE_LIFE_MS else CLIP_LIFE_MS }
        val masked = !prefs.clipPasswords
        return clipHistory.map { app.alfaglyph.keyboard.ClipboardPanel.Item(it.text, it.sensitive && masked) }
    }

    override fun onClipboardOpen() {
        readClipboard() // something copied while the keyboard was not running
        view?.clips = currentClips()
    }

    override fun onClip(text: String) {
        flushSwipe()
        endStep(); beginStep(Kind.WRITE)
        clipInner(text)
        endStep()
    }

    private fun clipInner(text: String) {
        val ic = currentInputConnection ?: return
        wrote()
        finishComposing()
        corrected = null; swiped = null; pickedSpace = false; lastSpace = 0L; taps.clear()
        ic.commitText(text, 1)
    }

    override fun onClipForget(text: String?) {
        if (text == null) clipHistory.clear() else clipHistory.removeAll { it.text == text }
        view?.clips = currentClips()
    }

    // ------------------------------------------------- password managers (autofill)

    /**
     * Suggestions of the user's password manager (1Password, Bitwarden, Google...) for login
     * fields, shown as chips over the strip (Android 11+). The keyboard never sees the
     * passwords: each chip is drawn by the password manager in its own view, and a tap fills
     * the field through Android's autofill.
     */
    private var autofillBar: android.widget.HorizontalScrollView? = null
    private var autofillChips: android.widget.LinearLayout? = null
    private var autofillShown = 0

    override fun onCreateInlineSuggestionsRequest(uiExtras: android.os.Bundle): android.view.inputmethod.InlineSuggestionsRequest? {
        if (android.os.Build.VERSION.SDK_INT < 30) return null
        val v = view ?: return null
        val t = v.currentTheme
        val h = (v.stripHeight * 0.74f).toInt().coerceAtLeast(px(32f))
        val spec = android.widget.inline.InlinePresentationSpec.Builder(
            android.util.Size(px(48f), h), android.util.Size(resources.displayMetrics.widthPixels * 2 / 3, h),
        ).setStyle(inlineStyle(t)).build()
        return android.view.inputmethod.InlineSuggestionsRequest.Builder(listOf(spec))
            .setMaxSuggestionCount(6)
            .build()
    }

    override fun onInlineSuggestionsResponse(response: android.view.inputmethod.InlineSuggestionsResponse): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 30) return false
        val v = view ?: return false
        val bar = autofillBar ?: return false
        val chips = autofillChips ?: return false
        val list = response.inlineSuggestions
        val round = ++autofillShown
        chips.removeAllViews()
        if (list.isEmpty()) { bar.visibility = View.GONE; v.stripCovered = false; return true }
        val h = (v.stripHeight * 0.74f).toInt().coerceAtLeast(px(32f))
        val views = arrayOfNulls<View>(list.size)
        var left = list.size
        // Pinned ones (the manager's own button) go last; each inflates on its own: show them when all are ready.
        val order = list.indices.sortedBy { if (list[it].info.isPinned) 1 else 0 }
        for (i in order) {
            list[i].inflate(this, android.util.Size(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, h), mainExecutor) { chip ->
                views[i] = chip
                if (--left == 0 && round == autofillShown) {
                    for (j in order) views[j]?.let { c ->
                        chips.addView(c, android.widget.LinearLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, h).apply { marginStart = px(4f); marginEnd = px(4f) })
                    }
                    bar.setBackgroundColor(v.currentTheme.strip.takeIf { android.graphics.Color.alpha(it) == 255 } ?: v.currentTheme.background)
                    (bar.layoutParams as android.widget.FrameLayout.LayoutParams).apply {
                        topMargin = v.overlay.toInt(); height = v.stripHeight.toInt()
                    }
                    bar.requestLayout()
                    bar.visibility = if (chips.childCount > 0) View.VISIBLE else View.GONE
                    v.stripCovered = chips.childCount > 0
                }
            }
        }
        return true
    }

    /**
     * The look asked of the password manager's chips, in the format of AndroidX's
     * autofill.inline v1 (the format the managers read; built by hand, no library).
     */
    private fun inlineStyle(t: app.alfaglyph.theme.Theme): android.os.Bundle {
        fun view(marker: String) = android.os.Bundle().apply { putBoolean(marker, true) }
        val chip = view("view_style").apply {
            putInt("background_color", t.key)
            putIntArray("padding", intArrayOf(px(12f), 0, px(12f), 0))
        }
        val title = view("text_view_style").apply {
            putInt("text_color", t.keyText); putFloat("text_size", 15f)
        }
        val subtitle = view("text_view_style").apply {
            putInt("text_color", t.keyHint); putFloat("text_size", 12f)
            putIntArray("layout_margin", intArrayOf(px(6f), 0, 0, 0))
        }
        val icon = view("image_view_style").apply {
            putInt("image_max_width", px(20f)); putInt("image_max_height", px(20f))
            putIntArray("layout_margin", intArrayOf(0, 0, px(6f), 0))
        }
        val v1 = view("style_v1").apply {
            putBundle("chip_style", chip)
            putBundle("title_style", title)
            putBundle("subtitle_style", subtitle)
            putBundle("start_icon_style", icon)
            putBundle("end_icon_style", icon)
            putBundle("single_icon_chip_style", chip)
            putBundle("single_icon_chip_icon_style", icon)
        }
        return android.os.Bundle().apply {
            putStringArrayList("androidx.autofill.inline.ui.version:key", arrayListOf("androidx.autofill.inline.ui.version:v1"))
            putBundle("androidx.autofill.inline.ui.version:v1", v1)
        }
    }

    private fun px(dp: Float) = (dp * resources.displayMetrics.density).toInt()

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
        flushSwipe()
        view?.editArrows = false
        showPrivate()
        if (!restarting) { history.clear(); historyAt = 0; openKind = null; openSnapshot = null } // another field
        view?.showEmoji(false)
        view?.showClipboard(false)
        view?.showMenu(false)
        super.onStartInputView(info, restarting)
        val v = view ?: return
        suggest = wantsSuggestions(info) // before the settings: swipe depends on it
        // Another app: the layout last used there ("per app" in the settings).
        if (!restarting && prefs.layoutPerApp) appLayouts.get(info.packageName)?.takeIf { it in prefs.layouts && it != prefs.layout }?.let { prefs.layout = it }
        applySettings()
        v.setPage(
            when (info.inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_DATETIME -> Layout.NUMBERS
                InputType.TYPE_CLASS_PHONE -> Layout.PHONE
                else -> if (restarting) v.currentPage else Layout.LETTERS
            },
        )
        v.enter = enterKind(info)
        suggest = wantsSuggestions(info)
        pickedSpace = false
        updateSuggestions()
        v.showGlobe = shouldOfferSwitchingToNextInputMethod()
        updateShift()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        selStart = newSelStart; selEnd = newSelEnd
        // The cursor moved away from the syllable being built (a tap in the text): leave it as it is.
        if (composer?.isComposing == true && (candidatesEnd < 0 || newSelStart != candidatesEnd || newSelEnd != candidatesEnd)) {
            composer?.reset(); currentInputConnection?.finishComposingText()
        }
        updateShift()
        updateSuggestions()
    }

    private fun updateShift() {
        val ic = currentInputConnection
        val info = currentInputEditorInfo
        val caps = prefs.autoCaps && ic != null && info != null && info.inputType != 0 &&
            ic.getCursorCapsMode(info.inputType) != 0
        view?.setAutoShift(caps)
    }

    private fun wantsSuggestions(info: EditorInfo): Boolean {
        if (info.inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        if (info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0) return false
        return when (info.inputType and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_FILTER -> false
            else -> true
        }
    }

    /**
     * May the keyboard remember what is typed here (recent emoji now, learned words later)?
     * Never in password fields or where the app asks not to learn (incognito tabs).
     */
    private fun mayLearn(info: EditorInfo?): Boolean = fieldMayLearn(info) && !paused()

    /** Private mode: for a while (chosen from the ⋯ page) nothing is learned or kept anywhere. */
    private fun paused() = System.currentTimeMillis() < prefs.pauseUntil

    private fun fieldMayLearn(info: EditorInfo?): Boolean {
        if (info == null) return false
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0) return false
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val v = info.inputType and InputType.TYPE_MASK_VARIATION
        if (cls == InputType.TYPE_CLASS_TEXT && v in setOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) return false
        if (cls == InputType.TYPE_CLASS_NUMBER && v == InputType.TYPE_NUMBER_VARIATION_PASSWORD) return false
        return true
    }

    private fun dictionary(language: String) = dictionaries.getOrPut(language) { Dictionary.open(assets, language) }

    private val nextWords = HashMap<String, NextWords?>()
    private fun nextWords(language: String) = nextWords.getOrPut(language) { NextWords.open(assets, language) }

    /**
     * The word before the one being typed (lower case), [NextWords.START] at the start of a
     * sentence, or null when the context says nothing (after a comma, a number...).
     */
    private fun previousWord(current: String): String? {
        val ic = currentInputConnection ?: return null
        val before = ic.getTextBeforeCursor(MAX_WORD * 2, 0)?.toString() ?: return null
        return wordBefore(before.dropLast(current.length))
    }

    /** The two words before the one being typed: (the one before that, the one before), as [previousWord]. */
    private fun previousTwo(current: String): Pair<String?, String?> {
        val ic = currentInputConnection ?: return null to null
        val before = ic.getTextBeforeCursor(MAX_WORD * 4, 0)?.toString() ?: return null to null
        val rest = before.dropLast(current.length)
        val p1 = wordBefore(rest)
        if (p1 == null || p1 == NextWords.START) return null to p1
        val t = rest.trimEnd()
        val last = WORD_END.find(t)?.value ?: return null to p1
        return wordBefore(t.dropLast(last.length)) to p1
    }

    private fun wordBefore(rest: String): String? {
        // An elided word right before: "l'" in "l'am".
        if (rest.endsWith("'") || rest.endsWith("’")) return WORD_END.find(rest)?.value?.lowercase()?.replace('’', '\'')
        val t = rest.trimEnd()
        if (t.isEmpty() || t.last() in ".!?\n") return NextWords.START
        if (t.length == rest.length && rest.isNotEmpty()) return null // no space: inside something else
        return WORD_END.find(t)?.value?.lowercase()?.replace('’', '\'')
    }

    /**
     * ln P(word | the words before) for the words that often follow them, across the writing
     * languages: after the two words before when the dictionary knows the pair, else after
     * the one before; the user's own habits count too (the higher estimate wins).
     */
    private fun context(current: String): Map<String, Float> {
        val (before2, previous) = previousTwo(current)
        if (previous == null) return emptyMap()
        val out = HashMap<String, Float>()
        fun put(w: String, p: Float) { if ((out[w] ?: Float.NEGATIVE_INFINITY) < p) out[w] = p }
        for (language in prefs.languages) {
            val next = nextWords(language) ?: continue
            val pair = if (before2 != null) next.after("$before2 $previous") else emptyList()
            for ((w, p) in pair) put(w, p)
            for ((w, p) in next.after(previous)) if (w !in out) out[w] = p
        }
        learned()?.after(previous)?.forEach { (w, p) -> put(w, p) }
        return out
    }

    /** Learned words that fit the taps letter for letter (names, slang no dictionary has). */
    private fun learnedCandidates(points: List<Decoder.Tap>, folded: String, decoder: Decoder, typedCost: Float): List<Decoder.Candidate> {
        val user = learned() ?: return emptyList()
        if (folded.length < 2 || points.size != folded.length) return emptyList()
        return user.ofLength(folded.length).mapNotNull { (form, f) ->
            val cost = decoder.cost(points, f)
            if (cost - typedCost > LEARNED_REACH) null else Decoder.Candidate(form, cost, 0)
        }
    }

    /** Words likely to come next, for the strip before anything is typed. */
    private fun predictions(): List<String> {
        val previous = previousWord("")
        val next = context("").entries.sortedByDescending { it.value }.map { it.key }
        return if (previous == NextWords.START && prefs.autoCaps) {
            val locale = java.util.Locale.forLanguageTag(prefs.languages.first())
            next.map { w -> w.replaceFirstChar { it.titlecase(locale) } }.distinct()
        } else next
    }

    /**
     * Several next words likely together, starting with [first] (the best prediction): each
     * next word the likeliest after the two before, while P of the whole stays above
     * PHRASE_P; two or three words, else null. tools/dict/phrases.py measured it: at 0.3 a
     * phrase shows after 3% of words and is right half the time.
     */
    private fun phrase(first: String): String? {
        val (before2, previous) = previousTwo("")
        if (previous == null) return null
        var lp = context("")[first] ?: context("")[first.lowercase()] ?: return null
        val minLp = kotlin.math.ln(PHRASE_P)
        if (lp < minLp) return null
        val words = arrayListOf(first)
        var a: String? = previous; var b = first.lowercase()
        while (words.size < PHRASE_WORDS) {
            val out = HashMap<String, Float>()
            for (language in prefs.languages) {
                val next = nextWords(language) ?: continue
                if (a != null) for ((w, p) in next.after("$a $b")) if ((out[w] ?: Float.NEGATIVE_INFINITY) < p) out[w] = p
                for ((w, p) in next.after(b)) if (w !in out) out[w] = p
            }
            learned()?.after(b)?.forEach { (w, p) -> if ((out[w] ?: Float.NEGATIVE_INFINITY) < p) out[w] = p }
            val (w, p) = out.maxByOrNull { it.value }?.toPair() ?: break
            if (lp + p < minLp || w == NextWords.START || !w[0].isLetter()) break
            words += w; lp += p
            a = b; b = w.lowercase()
        }
        return if (words.size >= 2) words.joinToString(" ") else null
    }

    /**
     * The part of a word just before the cursor, or "" when the cursor is not after a word.
     * After an elision ("l'am", "dell'u") it is the word after the apostrophe.
     */
    private fun currentWord(): String {
        val ic = currentInputConnection ?: return ""
        if (!ic.getSelectedText(0).isNullOrEmpty()) return ""
        val before = ic.getTextBeforeCursor(MAX_WORD, 0) ?: return ""
        val word = WORD_END.find(before)?.value?.trimStart('\'', '’').orEmpty()
        // Right after an elided word ("l'") the next word has not started yet.
        if ((word.endsWith("'") || word.endsWith("’")) &&
            prefs.languages.any { it in ELIDING && (dictionary(it)?.frequency(word.replace('’', '\'')) ?: 0) > 0 }) return ""
        val cut = word.dropLast(1).indexOfLast { it == '\'' || it == '’' }
        if (cut > 0) {
            val head = word.substring(0, cut) + "'"
            if (prefs.languages.any { it in ELIDING && (dictionary(it)?.frequency(head) ?: 0) > 0 }) return word.substring(cut + 1)
        }
        return word
    }

    private fun updateSuggestions() {
        val v = view ?: return
        v.phrase = null
        swiped?.let { w ->
            // Right after a swipe: the other words it could be; a tap swaps them.
            val before = currentInputConnection?.getTextBeforeCursor(w.length, 0)?.toString()
            if (before == w && suggest) {
                v.autoPick = false; v.undoPick = false
                v.suggestions = swipeAlternatives
                return
            }
            swiped = null
        }
        val word = if (suggest) currentWord() else ""
        if (word.isEmpty()) {
            taps.clear()
            v.autoPick = false
            // Right after a correction the word as typed is offered back, in the middle.
            val undo = corrected?.first
            v.undoPick = undo != null && suggest
            if (undo != null && suggest) {
                v.suggestions = (listOf(undo) + fixAlts + predictions()).distinctBy { it.lowercase() }.take(3)
                return
            }
            v.suggestions = if (suggest && composer == null) predictions().take(3) else emptyList()
            if (v.suggestions.isNotEmpty()) v.phrase = phrase(v.suggestions[0])
            return
        }
        // Back at the end of a word fixed earlier: the word as typed and the other candidates.
        revisit = if (taps.isEmpty() && corrected == null) fixAtCursor() else null
        revisit?.let { f ->
            v.autoPick = false; v.undoPick = true
            v.suggestions = (listOf(f.typed) + f.alts).take(3)
            return
        }
        val keys = tapKeys(v)
        val folded = Dictionary.fold(word)
        val points = points(folded, keys)
        val decoder = Decoder(keys)
        val typedCost = if (points.size == folded.length) decoder.cost(points, folded) else 0f

        // The languages together: the same word in two of them counts once, at its best.
        // Lower score is better: how far the taps are from the word's keys, plus how rare it is.
        val found = HashMap<String, Pair<String, Float>>()
        // The word before makes the words that often follow it more likely ("l'am": amico).
        val context = context(word)
        val user = learned()
        fun offer(text: String, score: Float) {
            val k = text.lowercase()
            val p = context[text] ?: context[k]
            val s = (if (p != null) score - CONTEXT * maxOf(0f, p + CONTEXT_FLOOR) else score) + (user?.bonus(text) ?: 0f)
            if ((found[k]?.second ?: Float.MAX_VALUE) > s) found[k] = text to s
        }
        var known = false
        for (language in prefs.languages) {
            val dict = dictionary(language) ?: continue
            if (dict.frequency(word) > 0) known = true
            for (w in dict.complete(word, 6)) {
                val longer = Dictionary.fold(w.text).length > folded.length
                offer(w.text, typedCost - w.frequency * Decoder.NATS_PER_STEP + if (longer) COMPLETION else 0f)
            }
            if (points.size == folded.length && folded.length >= 2) {
                for (c in decoder.decode(dict, points, 6)) offer(c.word, c.score)
            }
        }
        // Words only the user writes: completions and close matches.
        if (user != null) {
            for ((w, _) in user.complete(folded, 4)) {
                val longer = Dictionary.fold(w).length > folded.length
                offer(w, typedCost + if (longer) COMPLETION else 0f)
            }
            for (c in learnedCandidates(points, folded, decoder, typedCost)) offer(c.word, c.score)
            if (user.isKnown(word)) known = true
        }
        val best = found.values.sortedBy { it.second }.map { it.first }.toMutableList()
        // A word the dictionaries don't know stays on offer as typed, on the left.
        if (!known && word.length >= 2) { best.remove(word); best.add(minOf(1, best.size), word) }
        // What the space will write goes in the middle, in bold: the strip shows what will happen.
        val fix = correction(word)
        if (fix != null) {
            best.removeAll { it.equals(fix, ignoreCase = true) }
            best.add(0, fix)
            // What was typed, on the left: one tap keeps it.
            best.removeAll { it.equals(word, ignoreCase = true) }
            best.add(1, word)
        }
        // A text shortcut the user wrote down ("indir" → the address): offered in the middle.
        val expansion = shortcuts()[word.lowercase()]
        shortcutShown = null
        if (expansion != null) {
            val shown = expansion.lineSequence().first().let { if (expansion.contains('\n')) "$it…" else it }
            shortcutShown = shown to expansion
            best.add(0, shown)
        }
        v.autoPick = fix != null && expansion == null
        v.undoPick = false
        v.suggestions = best.take(3).map { if (it == fix || it == shortcutShown?.first) it else matchCase(it, word) }
    }

    /** The user's text shortcuts, read once and again when changed in the settings. */
    private var shortcutCache: Map<String, String>? = null
    private fun shortcuts(): Map<String, String> =
        shortcutCache ?: app.alfaglyph.dict.Shortcuts.load(this).also { if (it.isNotEmpty() || isUnlocked()) shortcutCache = it }
    private fun isUnlocked() = getSystemService(android.os.UserManager::class.java)?.isUserUnlocked != false

    /** The shortcut in the strip: what it shows, and the whole text it writes. */
    private var shortcutShown: Pair<String, String>? = null

    /** [w] with the capitals already typed in [typed]: "Ciao" for "Ci", "CIAO" for "CI". */
    private fun matchCase(w: String, typed: String): String {
        val locale = java.util.Locale.forLanguageTag(prefs.languages.first())
        return when {
            typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> w.uppercase(locale)
            typed[0].isUpperCase() -> w.replaceFirstChar { it.titlecase(locale) }
            else -> w
        }
    }

    /** Where each letter of [folded] was tapped; where it is not known, the middle of its key. */
    private fun points(folded: String, keys: Decoder.Keys): List<Decoder.Tap> {
        while (taps.size > folded.length) taps.removeAt(0)
        while (taps.size < folded.length) taps.add(0, null)
        return folded.mapIndexedNotNull { i, ch -> taps[i] ?: keys.center(ch)?.let { Decoder.Tap(it[0], it[1]) } }
    }

    /**
     * The word to write in place of [word] as it ends, or null to leave it. Only a word no
     * dictionary knows is corrected, and only when the best candidate is clearly more
     * likely than the letters as typed and clearly ahead of the second (docs/architettura.md,
     * section 8). The thresholds come from tools/dict/evaluate.py --autocorrect.
     */
    private fun correction(word: String): String? {
        val level = prefs.autocorrect
        if (level == 0 || !suggest || composer != null) return null
        if (word.isEmpty() || word.lowercase() in rejected) return null
        if (word.lowercase() in shortcuts()) return null // a shortcut's short word is meant as typed
        val user = learned()
        if (user != null && (user.isRejected(word) || user.isKnown(word))) return null // the user's own word
        if (word == swiped) return null // chosen by the swipe decoder already
        if (word.length > 1 && word.all { !it.isLetter() || it.isUpperCase() }) return null // acronyms
        val v = view ?: return null
        val dicts = prefs.languages.mapNotNull { dictionary(it) }
        if (dicts.isEmpty()) return null
        // Missing accents: "perche" → "perché", "questo e" → "questo è", when the accented
        // word is far more likely than what was typed, by how common it is and the words
        // before ("meta" stays: it is a word too, and "metà" not likely enough).
        val variants = dicts.flatMap { it.variants(word) }
        val asTyped = variants.filter { it.first.equals(word, ignoreCase = true) }.maxOfOrNull { it.second } ?: 0
        val before = context(word)
        fun accentScore(w: String, q: Int): Float =
            q * Decoder.NATS_PER_STEP + ((before[w] ?: before[w.lowercase()])?.let { CONTEXT * maxOf(0f, it + CONTEXT_FLOOR) } ?: 0f)
        val accented = variants.filter { !it.first.equals(word, ignoreCase = true) && it.first[0].isLowerCase() }
            .maxByOrNull { accentScore(it.first, it.second) }
        val ownScore = if (asTyped > 0) accentScore(word.lowercase(), asTyped) else Float.NEGATIVE_INFINITY
        if (accented != null && accentScore(accented.first, accented.second) >= ownScore + ACCENT_MARGIN) return matchCase(accented.first, word)
        // An apostrophe left out: "lamico" → "l'amico".
        joinedElision(word, variants)?.let { return matchCase(it, word) }
        // Names and "I": typed in lower case, known only with a capital ("london" → "London").
        // The dictionary keeps the lower-case form of any word written so at least a fifth of
        // the time. But a rare name loses to a common word one slip away ("cisa": cosa, not Cisa).
        val name = if (asTyped > 0 && word.none { it.isUpperCase() } && variants.none { it.first == word })
            variants.filter { it.first.equals(word, ignoreCase = true) }.maxByOrNull { it.second } else null
        // A real but rare word may still be a slip for a far more common one ("teh": the).
        val rareWord = name == null && asTyped in 1 until RARE_WORD
        if (name == null && !rareWord && (asTyped > 0 || word.length < 2)) return null
        if (word.length < 2 && name == null) return null
        if (name != null && word.length < 2) return name.first
        val keys = tapKeys(v)
        val folded = Dictionary.fold(word)
        val points = points(folded, keys)
        if (points.size != folded.length) return null
        val decoder = Decoder(keys)
        val all = (dicts.flatMap { decoder.decode(it, points, 3) } +
            learnedCandidates(points, folded, decoder, decoder.cost(points, folded)))
            .map { c -> user?.bonus(c.word)?.takeIf { it != 0f }?.let { Decoder.Candidate(c.word, c.score + it, c.frequency) } ?: c }
            .sortedBy { it.score }.distinctBy { it.word.lowercase() }
        if (name != null) {
            // The name as typed against the best other word: the more likely one wins.
            val other = all.firstOrNull { !it.word.equals(word, ignoreCase = true) }
            val nameScore = decoder.cost(points, folded) - name.second * Decoder.NATS_PER_STEP
            return if (other != null && other.score < nameScore) matchCase(other.word, word) else name.first
        }
        if (rareWord) {
            val other = all.firstOrNull { !it.word.equals(word, ignoreCase = true) } ?: return null
            val own = decoder.cost(points, folded) - asTyped * Decoder.NATS_PER_STEP
            val ahead = if (level >= 2) DECISIVE_REAL else PRUDENT_REAL
            return if (other.score + ahead <= own) matchCase(other.word, word) else null
        }
        // The word before decides between close candidates ("io vengi": vengo, not venti);
        // whether to correct at all still depends on the letters alone.
        val context = context(word)
        fun ranked(c: Decoder.Candidate): Float {
            val p = context[c.word] ?: context[c.word.lowercase()] ?: return c.score
            return c.score - CONTEXT * maxOf(0f, p + CONTEXT_FLOOR)
        }
        val order = all.sortedBy { ranked(it) }
        val best = order.firstOrNull() ?: return null
        val gap = (order.getOrNull(1)?.let { ranked(it) } ?: Float.MAX_VALUE) - ranked(best)
        val margin = best.score - decoder.cost(points, folded)
        val decisive = level >= 2
        if (margin > (if (decisive) DECISIVE else PRUDENT) || gap < (if (decisive) DECISIVE_AHEAD else PRUDENT_AHEAD)) return null
        return matchCase(best.word, word)
    }

    /**
     * Puts back [typed] where the correction wrote [written]; with [space], keeps the space
     * or mark after it (a tap on the word offered back), else not (delete). False if the
     * text around the cursor is no longer the correction.
     */
    private fun undoCorrection(typed: String, written: String, space: Boolean = true): Boolean {
        val ic = currentInputConnection ?: return false
        corrected = null
        if (ic.getTextBeforeCursor(written.length, 0)?.toString() != written || !ic.getSelectedText(0).isNullOrEmpty()) return false
        val word = written.trimEnd { !it.isLetter() && it != '\'' && it != '’' }
        val tail = if (space) written.substring(word.length) else ""
        ic.beginBatchEdit(); ic.deleteSurroundingText(written.length, 0); ic.commitText(typed + tail, 1); ic.endBatchEdit()
        rejected += typed.lowercase()
        // Two words put back ("un altra") are no word to learn.
        if (mayLearn(currentInputEditorInfo) && ' ' !in typed) learned()?.reject(typed)
        taps.clear()
        updateSuggestions()
        return true
    }

    // ------------------------------------------------------------ apostrophes

    /**
     * "lamico" → "l'amico": letters typed without the apostrophe of an elision (Italian,
     * French, Catalan), when they are no word themselves, or only a rare slip or name
     * ("luomo"), and the word after the apostrophe is common. tools/dict/sentences.py joined().
     */
    private fun joinedElision(word: String, variants: List<Pair<String, Int>>): String? {
        val folded = Dictionary.fold(word)
        val own = variants.filter { it.first[0].isLowerCase() }.maxOfOrNull { it.second } ?: 0
        if (own >= JOINED_MAX_Q || folded.length < 3 || folded.length != word.length) return null
        var best: Pair<Float, String>? = null
        for (language in prefs.languages) {
            if (language !in ELIDING) continue
            val dict = dictionary(language) ?: continue
            val next = nextWords(language)
            for (k in 1 until minOf(6, folded.length - 1)) {
                val head = folded.substring(0, k); val tail = folded.substring(k)
                if (tail[0] !in SwipeDecoder.ELISION_START_LETTERS) continue
                val el = dict.variants(head).firstOrNull { it.first.endsWith('\'') && it.first[0].isLowerCase() }?.first ?: continue
                val after = elisionNext(next, language, el) ?: continue
                val (form, q) = dict.variants(tail).filter { it.first[0].isLowerCase() }.maxByOrNull { it.second } ?: continue
                if (q < ELISION_MIN_Q || q < own + JOINED_AHEAD) continue
                val p = after[form.lowercase()]
                val score = q * Decoder.NATS_PER_STEP + (p?.let { CONTEXT * maxOf(0f, it + CONTEXT_FLOOR) } ?: 0f)
                if (best == null || score > best.first) best = score to el + form
            }
        }
        return best?.second
    }

    /**
     * "un altra" → "un'altra" and "qual'è" → "qual è": the pair the texts have far more often
     * wins (the next-word data). Returns the text before the cursor to replace and its
     * replacement, or null. tools/dict/sentences.py spaced().
     */
    private fun spacedElision(ic: android.view.inputmethod.InputConnection, word: String): Pair<String, String>? {
        if (word.isEmpty() || prefs.autocorrect == 0 || !suggest || composer != null) return null
        if (Dictionary.fold(word).firstOrNull()?.let { it in SwipeDecoder.ELISION_START_LETTERS } != true) return null
        val before = ic.getTextBeforeCursor(MAX_WORD * 2, 0)?.toString() ?: return null
        if (!before.endsWith(word)) return null
        val rest = before.dropLast(word.length)
        val glued = rest.endsWith("'") || rest.endsWith("’")
        val spaced = rest.endsWith(" ") && !rest.endsWith("  ")
        if (!glued && !spaced) return null
        val headText = rest.dropLast(1).takeLastWhile { it.isLetter() }
        if (headText.isEmpty()) return null
        val head = headText.lowercase()
        for (language in prefs.languages) {
            if (language !in ELIDING) continue
            val dict = dictionary(language) ?: continue
            val next = nextWords(language) ?: continue
            val w = word.lowercase()
            val plain = next.after(head).firstOrNull { it.first.lowercase() == w }?.second
            val elided = next.after("$head'").firstOrNull { it.first.lowercase() == w }?.second
            if (glued) {
                // "qual'è": the words apart are far more common.
                if (dict.variants(head).none { !it.first.endsWith('\'') }) continue
                if (plain != null && (elided == null || plain > elided + ELISION_GAP)) return rest.takeLast(headText.length + 1) + word to "$headText $word"
            } else {
                // "un altra": the elided pair is far more common.
                if (dict.variants(head).none { it.first == "$head'" }) continue
                if (elisionNext(next, language, "$head'") == null) continue
                if (elided != null && (plain == null || elided > plain + ELISION_GAP)) return "$headText $word" to "$headText'$word"
            }
        }
        return null
    }

    private fun remember(typed: String, written: String, alts: List<String>) {
        fixAlts = alts
        val start = selStart - typed.length
        if (selStart < 0 || start < 0) return
        fixes.removeAll { it.start == start } // a word fixed earlier at the same place is gone
        fixes.addLast(Fix(typed, written, alts, start))
        while (fixes.size > MAX_FIXES) fixes.removeFirst()
    }

    /** The correction that ends right at the cursor, if its text is still there as written. */
    private fun fixAtCursor(): Fix? {
        if (fixes.isEmpty() || selStart != selEnd || selStart < 0) return null
        val ic = currentInputConnection ?: return null
        val f = fixes.lastOrNull { it.start + it.written.length == selStart } ?: return null
        val before = ic.getTextBeforeCursor(f.written.length + 1, 0)?.toString() ?: return null
        if (!before.endsWith(f.written) || (before.length > f.written.length && before[0].isLetter())) return null
        val after = ic.getTextAfterCursor(1, 0)
        if (!after.isNullOrEmpty() && (after[0].isLetter() || after[0] == '\'')) return null
        return f
    }

    /** Puts [word] in place of corrected text ending at the cursor ([tail]: what follows it, a space): the word as typed (no fix again) or another candidate. */
    private fun changeFix(typed: String, written: String, word: String, tail: String = "") {
        val ic = currentInputConnection ?: return
        ic.beginBatchEdit(); ic.deleteSurroundingText(written.length + tail.length, 0); ic.commitText(word + tail, 1); ic.endBatchEdit()
        fixes.removeAll { it.written == written && it.typed == typed }
        revisit = null; corrected = null
        if (word == typed) {
            rejected += typed.lowercase()
            if (mayLearn(currentInputEditorInfo) && ' ' !in typed) learned()?.reject(typed)
        } else if (mayLearn(currentInputEditorInfo)) learned()?.learn(word, null, 1)
        taps.clear()
        updateSuggestions()
    }

    /** Corrects the word before the cursor, if it should be; remembers how to undo it. */
    private fun autocorrect(ic: android.view.inputmethod.InputConnection) {
        val word = currentWord()
        // Apostrophes between two words: "un altra" → "un'altra", "qual'è" → "qual è".
        spacedElision(ic, word)?.let { (old, new) ->
            ic.deleteSurroundingText(old.length, 0)
            ic.commitText(new, 1)
            corrected = old to new
            remember(old, new, emptyList())
            return
        }
        val fix = correction(word) ?: return
        // The other words the strip showed: offered too if the fix was wrong.
        val alts = view?.suggestions.orEmpty().filter { !it.equals(fix, ignoreCase = true) && !it.equals(word, ignoreCase = true) }.take(2)
        ic.deleteSurroundingText(word.length, 0)
        ic.commitText(fix, 1)
        corrected = word to fix
        remember(word, fix, alts)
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

    /** Leaves the syllable being built as finished text. */
    private fun finishComposing() {
        val c = composer ?: return
        if (!c.isComposing) return
        c.reset()
        currentInputConnection?.finishComposingText()
    }

    override fun onFinishInput() {
        flushSwipe()
        finishComposing()
        super.onFinishInput()
    }

    override fun onText(text: String) {
        flushSwipe()
        beginStep(Kind.WRITE)
        textInner(text)
        if (text.any { it in ".,;:!?\n " }) endStep()
    }

    private fun textInner(text: String) {
        val ic = currentInputConnection ?: return
        wrote()
        val c = composer
        if (c != null && text.length == 1 && c.accepts(text[0])) {
            val r = c.input(text[0])
            ic.beginBatchEdit()
            if (r.commit.isNotEmpty()) ic.commitText(r.commit, 1)
            ic.setComposingText(r.composing, 1)
            ic.endBatchEdit()
            pickedSpace = false; lastSpace = 0L
            return
        }
        finishComposing()
        if (pickedSpace && text.length == 1 && text[0] in ".,;:!?") {
            // "ciao " + "," gives "ciao, ": the space of the suggestion moves after the mark.
            val before = ic.getTextBeforeCursor(1, 0)
            if (before == " ") {
                ic.beginBatchEdit(); ic.deleteSurroundingText(1, 0); ic.commitText("$text ", 1); ic.endBatchEdit()
                pickedSpace = false; lastSpace = 0L
                return
            }
        }
        corrected = null
        if (swiped != null && !(text.length == 1 && text[0] in ".,;:!?")) endSwipeRecord("typed after", swiped)
        swiped = null
        if (text.length == 1 && text[0] in ".,;:!?") {
            ic.beginBatchEdit(); autocorrect(ic); learnCurrent(); ic.commitText(text, 1); ic.endBatchEdit()
            corrected = corrected?.let { (typed, fix) -> typed to fix + text }
            taps.clear(); pickedSpace = false; lastSpace = 0L
            return
        }
        ic.commitText(text, 1)
        val v = view
        if (text.length == 1 && text[0].isLetter() && v != null) {
            taps += if (v.lastTapX.isNaN()) null else Decoder.Tap(v.lastTapX, v.lastTapY)
        } else if (text != "'" && text != "’") taps.clear()
        pickedSpace = false
        lastSpace = 0L
    }

    override fun onOneHand(side: Int) { prefs.oneHand = side }

    override fun privateMinutes(): Int {
        val left = prefs.pauseUntil - System.currentTimeMillis()
        return if (left <= 0) 0 else ((left + 59_999) / 60_000).toInt()
    }

    override fun onPrivate() {
        if (paused()) {
            prefs.pauseUntil = 0L
        } else {
            // A word being written now is not learned either.
            learned()?.save()
            prefs.pauseUntil = System.currentTimeMillis() + PRIVATE_MS
            android.widget.Toast.makeText(this, getString(app.alfaglyph.R.string.private_started, PRIVATE_MS / 60_000), android.widget.Toast.LENGTH_SHORT).show()
        }
        showPrivate()
    }

    /** The ⋯ shows private mode while it lasts, and turns back when it ends. */
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val privateEnd = Runnable { showPrivate() }
    private fun showPrivate() {
        val on = paused()
        view?.privateMode = on
        handler.removeCallbacks(privateEnd)
        if (on) handler.postDelayed(privateEnd, prefs.pauseUntil - System.currentTimeMillis() + 500)
    }

    /**
     * A swiped word: the best word for the path in the writing languages, the word before
     * deciding between close ones, written at once (with a space before it if the cursor is
     * right after a word); the strip offers the next best.
     */
    override fun onSwipe(path: List<SwipeDecoder.Point>, caps: Int) {
        flushSwipe()
        endStep(); beginStep(Kind.WRITE)
        swipeInner(path, caps)
        // Decoding on its own thread: the step ends when the word is written.
        if (pendingSwipe == null) endStep()
    }

    private fun swipeInner(path: List<SwipeDecoder.Point>, caps: Int) {
        val v = view ?: return
        wrote()
        val ic = currentInputConnection ?: return
        finishComposing()
        corrected = null
        taps.clear()
        val dicts = prefs.languages.mapNotNull { dictionary(it) }
        if (dicts.isEmpty()) return
        if (swiped != null) learnCurrent() // the word swiped before this one was kept
        val before = ic.getTextBeforeCursor(MAX_WORD * 2, 0)?.toString().orEmpty()
        val last = before.lastOrNull()
        val space = last != null && (last.isLetterOrDigit() || last in ".,;:!?)]}\"»”") &&
            !(last == '\'' || last == '’')
        val context = context("")
        val user = learned()
        val keys = v.keyMap
        val nexts = dicts.associate { it.language to nextWords(it.language) } // opened here, read on the other thread
        // The decoding runs on its own thread, so the trail and the keys stay smooth; any
        // other input first waits for it (flushSwipe), so words keep their order.
        pendingSwipe = swipeThread.submit<List<Pair<String, Float>>> {
            val decoder = SwipeDecoder(keys)
            val found = dicts.flatMap { d -> decoder.decode(d, path, 8) { elided -> elisionNext(nexts[d.language], d.language, elided) } }
                .map { it.word to it.score }.toMutableList()
            // Words the user taught the keyboard that the dictionaries lack (names, slang).
            if (user != null) {
                val have = found.mapTo(HashSet()) { it.first.lowercase() }
                val start = path.first(); val end = path.last()
                fun near(ch: Char, p: SwipeDecoder.Point): Boolean {
                    val c = keys.center(ch) ?: return false
                    val dx = (p.x - c[0]) / keys.keyWidth; val dy = (p.y - c[1]) / keys.keyHeight
                    return dx * dx + dy * dy <= 1.7f
                }
                for ((form, folded) in user.known()) {
                    if (form.lowercase() in have || folded.length < 2) continue
                    if (!near(folded.first(), start) || !near(folded.last(), end)) continue
                    decoder.shape(path, folded)?.let { found += form to it - LEARNED_SWIPE_Q * SwipeDecoder.NATS_PER_STEP }
                }
            }
            found.map { (w, sc) ->
                val p = context[w] ?: context[w.lowercase()]
                w to (if (p != null) sc - CONTEXT * maxOf(0f, p + CONTEXT_FLOOR) else sc) + (user?.bonus(w) ?: 0f)
            }.sortedBy { it.second }.distinctBy { it.first.lowercase() }
        }.also { f -> swipeThread.execute { runCatching { f.get() }; handler.post(swipeDone) } }
        pendingSwipeApply = { scored -> swipeCommit(v, path, caps, scored, space); endStep() }
    }

    /**
     * For swipe: the words the next-word data has after an elided word ("c'" → è...), with
     * ln P; null if it only looks elided, like "po'" (most words after it do not start with a
     * vowel or h). tools/dict/sentences.py Model.elision() does the same.
     */
    private val elisionCache = java.util.concurrent.ConcurrentHashMap<String, Map<String, Float>>()
    private fun elisionNext(next: NextWords?, language: String, elided: String): Map<String, Float>? {
        val key = "$language $elided"
        elisionCache[key]?.let { return it.takeIf { m -> m.isNotEmpty() } }
        val after = next?.after(elided.lowercase()).orEmpty()
        val vowel = after.take(10).count { Dictionary.fold(it.first).firstOrNull()?.let { c -> c in SwipeDecoder.ELISION_START_LETTERS } == true }
        val out = if (after.isNotEmpty() && vowel * 2 > minOf(10, after.size)) after.associate { it.first.lowercase() to it.second } else emptyMap()
        elisionCache[key] = out
        return out.takeIf { it.isNotEmpty() }
    }

    // ------------------------------------------------------------ swipe on its own thread

    private val swipeThread = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var pendingSwipe: java.util.concurrent.Future<List<Pair<String, Float>>>? = null
    private var pendingSwipeApply: ((List<Pair<String, Float>>) -> Unit)? = null
    private val swipeDone = Runnable { flushSwipe() }

    /** Writes the swiped word if it is still being decoded (waiting for it): before any other input. */
    private fun flushSwipe() {
        val f = pendingSwipe ?: return
        val apply = pendingSwipeApply
        pendingSwipe = null; pendingSwipeApply = null
        val scored = runCatching { f.get() }.getOrNull() ?: return
        apply?.invoke(scored)
    }

    private fun swipeCommit(v: KeyboardView, path: List<SwipeDecoder.Point>, caps: Int, scored: List<Pair<String, Float>>, space: Boolean) {
        val ic = currentInputConnection ?: return
        val ranked = scored.map { it.first }
        if (ranked.isEmpty()) return
        val locale = java.util.Locale.forLanguageTag(prefs.languages.first())
        fun cased(w: String) = when (caps) {
            2 -> w.uppercase(locale)
            1 -> w.replaceFirstChar { it.titlecase(locale) }
            else -> w
        }
        val word = cased(ranked[0])
        ic.beginBatchEdit()
        ic.commitText(if (space) " $word" else word, 1)
        ic.endBatchEdit()
        pickedSpace = false
        lastSpace = 0L
        endSwipeRecord("unknown", null)
        if (logSwipes && mayLearn(currentInputEditorInfo)) {
            val keys = v.keyMap
            swipeRecord = org.json.JSONObject().apply {
                put("time", System.currentTimeMillis())
                put("layout", prefs.layout)
                put("kw", keys.keyWidth.toDouble()); put("kh", keys.keyHeight.toDouble())
                put("keys", org.json.JSONObject().also { o ->
                    for (ch in 'a'..'z') keys.center(ch)?.let { c -> o.put(ch.toString(), org.json.JSONArray(listOf(c[0].toInt(), c[1].toInt()))) }
                })
                put("path", org.json.JSONArray(path.map { org.json.JSONArray(listOf(it.x.toInt(), it.y.toInt())) }))
                put("cands", org.json.JSONArray(scored.take(8).map { org.json.JSONArray(listOf(it.first, Math.round(it.second * 100) / 100.0)) }))
            }
        }
        swiped = word
        swipeSpace = space
        swipeAlternatives = ranked.take(3).map { cased(it) }
        updateSuggestions()
    }

    override fun onEmoji(emoji: String) {
        flushSwipe()
        endStep(); beginStep(Kind.WRITE)
        emojiInner(emoji)
        endStep()
    }

    private fun emojiInner(emoji: String) {
        val ic = currentInputConnection ?: return
        finishComposing()
        corrected = null; pickedSpace = false; lastSpace = 0L; taps.clear()
        ic.commitText(emoji, 1)
        // Recent emoji are kept on the phone only, and not from fields that ask not to learn.
        if (!mayLearn(currentInputEditorInfo)) return
        val recent = (listOf(emoji) + prefs.recentEmoji.filter { it != emoji }).take(RECENT_EMOJI)
        prefs.recentEmoji = recent
        view?.recentEmoji = recent
    }

    override fun onSuggestion(word: String) {
        flushSwipe()
        beginStep(Kind.WRITE)
        suggestionInner(word)
        endStep()
    }

    private fun suggestionInner(word: String) {
        wrote()
        shortcutShown?.let { (shown, text) ->
            if (word == shown) {
                // A shortcut: the short word typed becomes the whole text; nothing to learn from it.
                shortcutShown = null
                val ic = currentInputConnection ?: return
                finishComposing()
                corrected = null; swiped = null; taps.clear()
                val typed = currentWord()
                ic.beginBatchEdit()
                if (typed.isNotEmpty()) ic.deleteSurroundingText(typed.length, 0)
                ic.commitText("$text ", 1)
                ic.endBatchEdit()
                pickedSpace = true; lastSpace = 0L
                return
            }
        }
        revisit?.let { f -> if (word == f.typed || word in f.alts) { changeFix(f.typed, f.written, word); return } }
        corrected?.let { (typed, written) ->
            if (word == typed) { undoCorrection(typed, written); fixes.removeLastOrNull(); return }
            // Another candidate in place of the fix, the space after it kept.
            val fixed = written.trimEnd()
            if (word in fixAlts && currentInputConnection?.getTextBeforeCursor(written.length, 0)?.toString() == written) {
                changeFix(typed, fixed, word, written.substring(fixed.length)); return
            }
        }
        corrected = null
        if (swiped != null) endSwipeRecord(if (word == swiped) "kept" else "picked", word)
        swiped = null
        val ic = currentInputConnection ?: return
        finishComposing()
        val typed = currentWord()
        ic.beginBatchEdit()
        if (typed.isNotEmpty()) ic.deleteSurroundingText(typed.length, 0)
        ic.commitText(word, 1)
        // Chosen on purpose: learned at once; the word as typed, kept over a fix, counts as known.
        learnCurrent(if (word == typed) UserModel.KNOWN else 1)
        ic.commitText(" ", 1)
        ic.endBatchEdit()
        taps.clear()
        pickedSpace = true
        lastSpace = 0L
    }

    override fun onSpace() {
        flushSwipe()
        beginStep(Kind.WRITE)
        spaceInner()
        endStep()
    }

    private fun spaceInner() {
        val ic = currentInputConnection ?: return
        wrote()
        finishComposing()
        pickedSpace = false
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
        ic.beginBatchEdit()
        corrected = null
        autocorrect(ic)
        learnCurrent()
        swiped = null
        ic.commitText(" ", 1)
        ic.endBatchEdit()
        corrected = corrected?.let { (typed, fix) -> typed to "$fix " }
        lastSpace = now
    }

    override fun onDelete() {
        flushSwipe()
        val ic = currentInputConnection ?: return
        beginStep(Kind.DELETE)
        if (taps.isNotEmpty()) taps.removeAt(taps.size - 1)
        composer?.takeIf { it.isComposing }?.delete()?.let { r ->
            // Take back one letter of the syllable: 한 → 하 → ㅎ → nothing.
            ic.setComposingText(r.composing, 1)
            if (r.composing.isEmpty()) ic.finishComposingText()
            return
        }
        pickedSpace = false
        lastSpace = 0L
        corrected?.let { (typed, written) ->
            // Delete right after a correction takes it back: the word as typed returns.
            if (undoCorrection(typed, written, space = false)) return
        }
        swiped?.let { w ->
            // Delete right after a swipe takes the whole word away, and the space put before it.
            swiped = null
            endSwipeRecord("deleted", w)
            val gone = if (swipeSpace) " $w" else w
            if (ic.getTextBeforeCursor(gone.length, 0)?.toString() == gone && ic.getSelectedText(0).isNullOrEmpty()) {
                ic.deleteSurroundingText(gone.length, 0)
                return
            }
        }
        if (!ic.getSelectedText(0).isNullOrEmpty()) ic.commitText("", 1)
        // The editor deletes a whole character as the user sees it (emoji, accents, syllables).
        else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        deleted()
    }

    override fun onEnter() {
        flushSwipe()
        beginStep(Kind.WRITE)
        enterInner()
        endStep()
    }

    private fun enterInner() {
        wrote()
        learnCurrent()
        corrected = null
        swiped = null
        finishComposing()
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

    override fun onCursor(steps: Int, select: Boolean) {
        flushSwipe()
        endStep()
        corrected = null
        swiped = null
        finishComposing()
        arrows(if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT, kotlin.math.abs(steps), select)
    }

    override fun onCursorLine(lines: Int, select: Boolean) {
        flushSwipe()
        endStep()
        corrected = null
        swiped = null
        finishComposing()
        arrows(if (lines < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN, kotlin.math.abs(lines), select)
    }

    /** Arrow keys, with shift held to stretch the selection. */
    private fun arrows(code: Int, times: Int, select: Boolean) {
        if (!select) { repeat(times) { sendDownUpKeyEvents(code) }; return }
        val ic = currentInputConnection ?: return
        val meta = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        val now = SystemClock.uptimeMillis()
        repeat(times) {
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta))
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta))
        }
    }

    // ------------------------------------------------------------ delete by sliding

    /** Where the cursor is (from the editor's reports), and where it was when the slide began. */
    private var selStart = -1
    private var selEnd = -1
    private var deleteAnchor = -1

    override fun onDeleteSelect(words: Int) {
        flushSwipe()
        val ic = currentInputConnection ?: return
        finishComposing()
        corrected = null; swiped = null
        if (deleteAnchor < 0) {
            if (selStart != selEnd || selEnd < 0) return // already a selection: the plain delete handles it
            beginStep(Kind.DELETE)
            deleteAnchor = selEnd
        }
        // The text before where the slide began, however much is selected now.
        val upTo = textBeforeAnchor() ?: ic.getTextBeforeCursor(MAX_SLIDE, 0)?.toString()?.takeIf { selEnd == deleteAnchor && selStart == selEnd } ?: return
        var i = upTo.length
        repeat(words) {
            while (i > 0 && !upTo[i - 1].isLetterOrDigit()) i--
            while (i > 0 && (upTo[i - 1].isLetterOrDigit() || upTo[i - 1] == '\'' || upTo[i - 1] == '’')) i--
        }
        val length = upTo.length - i
        ic.setSelection(deleteAnchor - length, deleteAnchor)
    }

    /** The text before where the slide began, however much is selected now. */
    private fun textBeforeAnchor(): String? {
        val ic = currentInputConnection ?: return null
        val et = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest().apply { hintMaxChars = MAX_SLIDE * 2 }, 0) ?: return null
        val text = et.text?.toString() ?: return null
        val end = deleteAnchor - et.startOffset
        if (end < 0 || end > text.length) return null
        return text.substring(maxOf(0, end - MAX_SLIDE), end)
    }

    // ------------------------------------------------------------ undo and redo

    /**
     * The keyboard's own history of what it changed in the text (many apps keep none, or do
     * not offer it to keyboards): the last [HISTORY] steps. A step is a word written (with
     * its correction and the space or mark after it), a run of deletions, a swiped word, a
     * suggestion, a paste. Undo goes one step back, redo one forward; writing after an undo
     * drops the steps that were undone.
     *
     * Each step is found by comparing the text before and after it (the editor's own copy,
     * read with getExtractedText), so it holds whatever the keyboard did, corrections included.
     */
    private class Step(val start: Int, val removed: String, val inserted: String)
    private class Snapshot(val text: String, val start: Int, val cursor: Int)
    private enum class Kind { WRITE, DELETE }

    private val history = ArrayList<Step>()
    private var historyAt = 0 // steps before this are done; from here on, undone
    private var openKind: Kind? = null
    private var openSnapshot: Snapshot? = null
    private var replaying = false

    private fun snapshot(): Snapshot? {
        val ic = currentInputConnection ?: return null
        val et = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest().apply { hintMaxChars = HISTORY_REACH }, 0) ?: return null
        val text = et.text?.toString() ?: return null
        return Snapshot(text, et.startOffset, et.startOffset + et.selectionEnd)
    }

    /** Starts (or continues) a step of this kind; a step of another kind ends the open one. */
    private fun beginStep(kind: Kind) {
        if (replaying || !suggest && kind == Kind.WRITE && passwordLike()) return
        if (openKind != null && openKind != kind) endStep()
        if (openKind == null) {
            openSnapshot = snapshot() ?: return
            openKind = kind
        }
    }

    /** No history in password fields: nothing typed there is kept, not even for undo. */
    private fun passwordLike() = !fieldMayLearn(currentInputEditorInfo)

    /** Ends the open step: what changed since it began becomes one step of the history. */
    private fun endStep() {
        val before = openSnapshot
        openKind = null; openSnapshot = null
        if (before == null || replaying) return
        val after = snapshot() ?: return
        if (before.start != after.start) return // a text too long to compare whole: no step
        val a = before.text; val b = after.text
        var p = 0
        while (p < a.length && p < b.length && a[p] == b[p]) p++
        var q = 0
        while (q < a.length - p && q < b.length - p && a[a.length - 1 - q] == b[b.length - 1 - q]) q++
        val removed = a.substring(p, a.length - q)
        val inserted = b.substring(p, b.length - q)
        if (removed.isEmpty() && inserted.isEmpty()) return
        while (history.size > historyAt) history.removeAt(history.size - 1) // writing drops what was undone
        history += Step(before.start + p, removed, inserted)
        if (history.size > HISTORY) history.removeAt(0)
        historyAt = history.size
    }

    /** Replaces [old] at [start] with [new]; false if the text there is no longer [old]. */
    private fun replaceAt(start: Int, old: String, new: String): Boolean {
        val ic = currentInputConnection ?: return false
        val now = snapshot() ?: return false
        val from = start - now.start
        if (from < 0 || from + old.length > now.text.length || now.text.substring(from, from + old.length) != old) return false
        replaying = true
        ic.beginBatchEdit()
        ic.setSelection(start, start + old.length)
        ic.commitText(new, 1)
        ic.endBatchEdit()
        replaying = false
        return true
    }

    override fun onUndo() {
        flushSwipe()
        finishComposing()
        corrected = null; swiped = null; taps.clear()
        endStep()
        if (historyAt == 0) { editShortcut(KeyEvent.KEYCODE_Z, shift = false); return } // nothing of ours: ask the app
        val step = history[historyAt - 1]
        if (replaceAt(step.start, step.inserted, step.removed)) historyAt--
        else { history.clear(); historyAt = 0 } // the text changed in other ways: the history no longer fits
        view?.editArrows = true
    }

    override fun onRedo() {
        flushSwipe()
        finishComposing()
        corrected = null; swiped = null; taps.clear()
        endStep()
        if (historyAt >= history.size) { editShortcut(KeyEvent.KEYCODE_Z, shift = true); return }
        val step = history[historyAt]
        if (replaceAt(step.start, step.removed, step.inserted)) historyAt++
        else { history.clear(); historyAt = 0 }
        view?.editArrows = true
    }

    /** The app's own history, as with ctrl-Z and ctrl-shift-Z on a keyboard. */
    private fun editShortcut(code: Int, shift: Boolean) {
        val ic = currentInputConnection ?: return
        corrected = null; swiped = null; taps.clear()
        var meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        if (shift) meta = meta or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        val now = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta))
    }

    /** Undo and redo show in the strip after deleting, until something is written. */
    private fun deleted() { view?.editArrows = true }
    private fun wrote() { view?.editArrows = false }

    override fun onDeleteSelectEnd() {
        flushSwipe()
        val ic = currentInputConnection ?: return
        val anchor = deleteAnchor
        deleteAnchor = -1
        if (anchor < 0) return
        if (selEnd == anchor && selStart < selEnd) { ic.commitText("", 1); deleted() }
        taps.clear()
        updateSuggestions()
    }

    override fun onNextKeyboard() {
        switchToNextInputMethod(false)
    }

    override fun onLanguage(index: Int) {
        prefs.layouts.getOrNull(index)?.let {
            prefs.layout = it // the settings listener redraws
            if (prefs.layoutPerApp && mayLearn(currentInputEditorInfo)) appLayouts.put(currentInputEditorInfo?.packageName, it)
        }
        if (!isInputViewShown) applySettings()
    }

    /** ln P of each next letter after the word being typed, from the dictionaries; null at a word's start. */
    override fun letterOdds(): Pair<Map<Char, Float>, Decoder.Keys>? {
        val v = view ?: return null
        if (!suggest || composer != null || swiped != null) return null
        val word = currentWord()
        if (word.isEmpty()) return null
        val folded = Dictionary.fold(word)
        if (folded.length != word.length) return null
        val best = HashMap<Char, Int>()
        for (d in prefs.languages.mapNotNull { dictionary(it) }) {
            var node = d.rootNode
            var found = true
            for (ch in folded) {
                var next = -1
                d.children(node) { c, _, child -> if (c == ch) next = child }
                if (next < 0) { found = false; break }
                node = next
            }
            if (!found) continue
            d.children(node) { c, q, _ -> if ((best[c] ?: -1) < q) best[c] = q }
        }
        if (best.isEmpty()) return null
        val weights = best.mapValues { kotlin.math.exp(it.value * Decoder.NATS_PER_STEP.toDouble()) }
        val total = weights.values.sum()
        return weights.mapValues { kotlin.math.ln(it.value / total).toFloat() } to tapKeys(v)
    }

    override fun onKeyboardPicker() {
        getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
    }

    override fun onSettings() {
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    companion object {
        private const val DOUBLE_SPACE_MS = 700L
        private const val MAX_WORD = 48
        /** What a completion costs against a word of the length typed, in nats. */
        private const val COMPLETION = 0.5f
        private const val RECENT_EMOJI = 32
        /** Weight of the word before: a following word with ln P above -CONTEXT_FLOOR gains CONTEXT per nat. */
        private const val CONTEXT = 1f
        private const val CONTEXT_FLOOR = 7f
        /** A learned word is offered for taps at most this many nats further than the letters typed. */
        private const val LEARNED_REACH = 4f
        private const val CLIPS = 20
        /** Delete by sliding reaches back at most this many characters. */
        private const val MAX_SLIDE = 2000
        /** Undo works on texts up to this long (read whole to compare). */
        private const val HISTORY_REACH = 20_000
        /** A learned word the dictionaries lack counts, for swipe, like a word of this frequency step (tools/dict/sentences.py). */
        private const val LEARNED_SWIPE_Q = 120
        /** How long private mode lasts. */
        private const val PRIVATE_MS = 10 * 60_000L
        /** Steps kept for undo. */
        private const val HISTORY = 30
        private const val MAX_CLIP = 20_000
        private const val CLIP_LIFE_MS = 60 * 60 * 1000L
        private const val SENSITIVE_LIFE_MS = 2 * 60 * 1000L
        private val swipeLogIo = java.util.concurrent.Executors.newSingleThreadExecutor()
        /** Autocorrect: how much more likely than the letters typed the fix must be (nats, lower is stricter). */
        private const val PRUDENT = 0f
        private const val DECISIVE = 1f
        /** Autocorrect: frequency steps an accented word must be above the word typed (45 ≈ 20 times as common). */
        /** Nats an accented form must be ahead of the word as typed (tools/dict/sentences.py ACCENT_MARGIN). */
        private const val ACCENT_MARGIN = 1.0f
        /**
         * Autocorrect: how far ahead of the second candidate the fix must be, the word before
         * counted. Measured on real sentences (tools/dict/sentences.py, Tatoeba) typed with
         * imprecise taps and 15 slips in 100 letters: prudent gets 85-86 words in 100 right
         * after the space (it was 82-84 with 0.7), decisive 86; correct words spoilt 0.1-0.4 in 100.
         */
        private const val PRUDENT_AHEAD = 0.2f
        /**
         * A real word typed is changed only if rare (frequency under RARE_WORD of 255) and a
         * word one slip away is this much more likely: 0 to 2 in 100 rare words spoilt.
         */
        private const val RARE_WORD = 120
        private const val PRUDENT_REAL = 2.3f
        private const val DECISIVE_REAL = 2f
        private const val DECISIVE_AHEAD = 0f
        /** Languages where "l'" + word is written together but suggested apart. */
        private val ELIDING = setOf("it", "fr", "ca")
        /** Corrections remembered, to be changed later from the strip. */
        private const val MAX_FIXES = 20
        /** Phrases in the strip: at most this many words, together at least this likely. */
        private const val PHRASE_WORDS = 3
        private const val PHRASE_P = 0.3f
        /** Apostrophes (tools/dict/sentences.py): "lamico" → "l'amico" when the letters are no word or one this rare... */
        private const val JOINED_MAX_Q = 80
        /** ...the word after the apostrophe at least this common, and this many steps more than the letters... */
        private const val ELISION_MIN_Q = 100
        private const val JOINED_AHEAD = 50
        /** ..."un altra" ↔ "un'altra", "qual'è" ↔ "qual è" when one pair is this many nats ahead. */
        private const val ELISION_GAP = 2f
        private val WORD_END = Regex("[\\p{L}\\p{M}'’]+$")
    }
}
