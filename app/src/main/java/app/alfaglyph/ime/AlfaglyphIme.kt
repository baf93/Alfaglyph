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
import app.alfaglyph.dict.LanguageModel
import app.alfaglyph.dict.SwipeDecoder
import app.alfaglyph.dict.TouchModel
import app.alfaglyph.dict.UserModel
import app.alfaglyph.dict.Dictionaries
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
    /** Words may be corrected by themselves here (on space), not only offered in the strip. */
    private var correct = false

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

    /**
     * The word being typed, as last read from the editor plus the letters typed since: for
     * the keys that grow ([letterOdds]), asked at every touch, where reading the editor
     * (another app) would slow the key down.
     */
    private var typing = ""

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
        if (key == Prefs.FORGOTTEN || key == Prefs.LEARN) {
            learned?.save(); learned = null; learnedOpened = false
            if (key == Prefs.LEARN) touch?.save()
            touch = null; touchOpened = false
        }
        // A file was imported in its place: read it again, without writing the old copy over it.
        if (key == Prefs.RELOAD_LEARNED) { learned = null; learnedOpened = false; shortcutCache = null }
        if (key == Prefs.SHORTCUTS) shortcutCache = null
        // Recent emoji change at every emoji: nothing to re-apply for them.
        // Recent emoji change at every emoji, the floating keys' place when they are moved.
        if (key != Prefs.RECENT_EMOJI && key != Prefs.FLOAT_X && key != Prefs.FLOAT_Y && key != Prefs.FLOAT_SCALE && isInputViewShown && !starting) applySettings()
    }

    /** True inside onStartInputView, which applies the settings itself once at its end. */
    private var starting = false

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
        if (!suggest || !mayLearn(currentInputEditorInfo)) return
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

    /** Test builds only: what happens to each word typed ([TypingLog]), where the keyboard may learn. */
    private val typingLog by lazy { if (logSwipes) TypingLog(this) else null }
    private fun logging(): TypingLog? = typingLog?.takeIf { mayLearn(currentInputEditorInfo) }

    /** The word before the cursor as it ends with [end], before any correction; written by [logWordDone]. */
    private fun logWordStart(end: String): org.json.JSONObject? {
        val log = logging() ?: return null
        val v = view ?: return null
        val word = currentWord()
        if (word.isEmpty()) return null
        log.keys(v.keyMap, touchMode())
        val (before2, previous) = previousTwo(word)
        return log.event("w").put("end", end).put("typed", word).put("taps", log.taps(taps.toList()))
            .put("prev", org.json.JSONArray(listOfNotNull(before2, previous)))
            .put("strip", org.json.JSONArray(v.suggestions)).put("auto", v.autoPick)
            .put("swiped", word == swiped).put("pkg", currentInputEditorInfo?.packageName ?: "")
    }

    /** Writes [r] with what was written in the end: [out], or the correction just made. */
    private fun logWordDone(r: org.json.JSONObject?, out: String? = null) {
        r ?: return
        r.put("out", out ?: corrected?.second ?: r.getString("typed"))
        typingLog?.write(r)
    }
    private var swipeRecord: org.json.JSONObject? = null

    private fun endSwipeRecord(outcome: String, word: String?) {
        val r = swipeRecord ?: return
        swipeRecord = null
        r.put("out", outcome); if (word != null) r.put("word", word)
        val line = r.toString() + "\n"
        val file = java.io.File(filesDir, "swipe-log.txt")
        swipeLogIo.execute {
            runCatching {
                // Test builds only: the newest few megabytes are enough; the older half goes.
                if (file.length() > SWIPE_LOG_MAX) file.readLines().let { l -> file.writeText(l.drop(l.size / 2).joinToString("\n", postfix = "\n")) }
                file.appendText(line)
            }
        }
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
    /** Names of the layouts for the language popup: reading a layout file for its name only once. */
    private val layoutNames = HashMap<String, String>()
    private var layoutWestern = false

    private fun applySettings() {
        val v = view ?: return
        val layoutId = prefs.layout
        val western = prefs.westernDigits
        val l = layout?.takeIf { it.id == layoutId && layoutWestern == western }
            ?: Layout.load(assets, layoutId).let { if (western && it.hasOwnDigits) it.westernDigits() else it }.also { layout = it; layoutWestern = western }
        if (l.composer != composerName) { finishComposing(); composer = Composer.of(l.composer, ::keyedWords); composerName = l.composer }
        val t = currentTheme()
        v.configure(
            l, t,
            KeyboardView.Options(
                heightPercent = prefs.heightPercent,
                textPercent = prefs.textPercent,
                vibration = prefs.vibration,
                vibrationStrength = prefs.vibrationStrength,
                sound = prefs.sound,
                // With the number row the digits are there already: no small ones on the letters.
                hints = prefs.hints && !prefs.numberRow,
                numberRow = prefs.numberRow,
                oneHand = prefs.oneHand,
                floating = prefs.floating,
                // Not in password and number fields: there are no words to find there.
                swipe = prefs.swipe && suggest,
                cursorSlide = prefs.gestureOn(Prefs.G_CURSOR),
                deleteSlide = prefs.gestureOn(Prefs.G_DELETE),
                symbolSlide = prefs.gestureOn(Prefs.G_SYMBOL),
                capsLock = prefs.gestureOn(Prefs.G_CAPS),
                selectSlide = prefs.gestureOn(Prefs.G_SELECT),
                layoutsPopup = prefs.gestureOn(Prefs.G_LAYOUTS),
            ),
        )
        frame?.floating = prefs.floating
        v.floatScale = prefs.floatScale
        val ids = prefs.layouts
        v.recentEmoji = prefs.recentEmoji
        v.emojiLanguages = prefs.languages
        v.layoutNames = ids.map { id -> layoutNames.getOrPut(id) { if (id == l.id) l.name else Layout.load(assets, id).name } }
        v.currentLayout = ids.indexOf(l.id)
        // Capitals follow the written language the keys are made for (Turkish keys: Turkish rules).
        val writing = prefs.languages
        val rules = writing.firstOrNull { it in l.languages } ?: l.languages.firstOrNull() ?: writing.first()
        v.writing = writing.joinToString(" · ") { it.uppercase(java.util.Locale.ROOT) } to java.util.Locale.forLanguageTag(rules)
    }

    override fun onCreateInputView(): View {
        val v = KeyboardView(this, this).also { view = it }
        // The chips were maybe asked for already, at a height they must be drawn at.
        val bar = AutofillBar(this).also { it.asked = autofill?.asked ?: 0; autofill = it }
        return FloatingFrame(this, v, bar.view).also { f ->
            frame = f
            f.placement = object : FloatingFrame.Placement {
                override var floatX: Float
                    get() = prefs.floatX
                    set(x) { prefs.floatX = x }
                override var floatY: Float
                    get() = prefs.floatY
                    set(y) { prefs.floatY = y }
                override var floatScale: Float
                    get() = prefs.floatScale
                    set(s) { prefs.floatScale = s }
            }
        }
    }

    private var frame: FloatingFrame? = null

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
        endStep(); beginStep(EditHistory.Kind.WRITE)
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

    private var autofill: AutofillBar? = null

    override fun onCreateInlineSuggestionsRequest(uiExtras: android.os.Bundle): android.view.inputmethod.InlineSuggestionsRequest? {
        if (android.os.Build.VERSION.SDK_INT < 30) return null
        // Asked also before the keyboard is first drawn: without an answer the password
        // manager falls back to its own menu under the field, which some apps hide.
        val bar = autofill ?: AutofillBar(this).also { autofill = it }
        return bar.request(view, currentTheme())
    }

    /** The theme the keyboard is drawn with, or will be. */
    private fun currentTheme(): Theme {
        val themeId = prefs.theme.let { if (it == Theme.AUTO) Theme.autoId(this) else it }
        val accent = prefs.accent
        return theme?.takeIf { it.id == themeId && themeAccent == accent }
            ?: Theme.load(this, themeId, accent).also { theme = it; themeAccent = accent }
    }

    override fun onInlineSuggestionsResponse(response: android.view.inputmethod.InlineSuggestionsResponse): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 30) return false
        return autofill?.show(view ?: return false, response) ?: false
    }

    /**
     * The keyboard view starts with a clear band where the key bubbles of the top row
     * can rise: the app keeps that space and its touches, as if the band were not there.
     */
    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val f = frame
        if (f != null && f.floating && f.isShown) {
            // Floating: the app keeps the whole screen and every touch outside the keys.
            outInsets.contentTopInsets = f.height
            outInsets.visibleTopInsets = f.height
            outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
            f.touchable(outInsets.touchableRegion)
            return
        }
        val band = view?.takeIf { it.isShown }?.overlay?.toInt() ?: return
        outInsets.contentTopInsets += band
        outInsets.visibleTopInsets += band
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_CONTENT
    }

    /** The phone's own text box in landscape takes half the screen: we never want it. */
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        flushSwipe()
        // Where the cursor is in this field: Android tells it here and then only when it moves.
        // Without it a slide from delete right away would use the last field's place.
        selStart = info.initialSelStart; selEnd = info.initialSelEnd
        deleteAnchor = -1
        // Our own settings ask to show a gesture on the keys, in their practice fields only.
        view?.demo = info.privateImeOptions?.takeIf { info.packageName == packageName }
            ?.split(',')?.firstOrNull { it.startsWith(DEMO) }?.removePrefix(DEMO)
        view?.editArrows = false
        showPrivate()
        if (!restarting) history.clear() // another field
        view?.showEmoji(false)
        view?.endEmojiSearch(toPanel = false)
        view?.showClipboard(false)
        view?.showMenu(false)
        super.onStartInputView(info, restarting)
        val v = view ?: return
        suggest = wantsSuggestions(info) // before the settings: swipe depends on it
        correct = suggest && wantsCorrections(info)
        // Another app: the layout last used there ("per app" in the settings).
        if (!restarting && prefs.layoutPerApp) appLayouts.get(info.packageName)?.takeIf { it in prefs.layouts && it != prefs.layout }?.let {
            starting = true; prefs.layout = it; starting = false
        }
        applySettings()
        v.setPage(
            when (info.inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_DATETIME -> Layout.NUMBERS
                InputType.TYPE_CLASS_PHONE -> Layout.PHONE
                else -> if (restarting) v.currentPage else Layout.LETTERS
            },
        )
        v.enter = enterKind(info)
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
        // After a word chosen without a space: the first update is that word written, any other
        // a move of the cursor, and then the word there is the one being typed again.
        if (pickedJoined) { if (joinedAt < 0) joinedAt = newSelStart else if (newSelStart != joinedAt || newSelEnd != joinedAt) pickedJoined = false }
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

    /**
     * The strip of words: in text fields, not in passwords or e-mail addresses. Browsers mark
     * their address bar as a web address and many page fields as "no suggestions" (any
     * autocomplete="off"), yet people write words there: the strip shows, without corrections.
     */
    private fun wantsSuggestions(info: EditorInfo): Boolean {
        if (info.inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        if (info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0 &&
            variation != InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT && variation != InputType.TYPE_TEXT_VARIATION_URI) return false
        return when (variation) {
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> false
            else -> true
        }
    }

    /**
     * Words changed on space: not in web addresses or search filters, nor in fields that ask
     * for no suggestions. Except web pages: Chromium (Chrome, Brave…) marks nearly every field
     * "no suggestions" and says with "auto correct" whether the page wants corrections.
     */
    private fun wantsCorrections(info: EditorInfo): Boolean {
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        if (info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0) return variation == InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT &&
            info.inputType and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT != 0
        return when (variation) {
            InputType.TYPE_TEXT_VARIATION_URI, InputType.TYPE_TEXT_VARIATION_FILTER -> false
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

    private fun dictionary(language: String): Dictionary? {
        fresh()
        return dictionaries.getOrPut(language) { Dictionaries.dictionary(this, language) }
    }

    private val nextWords = HashMap<String, NextWords?>()

    /**
     * The neural models ([LanguageModel]) by language: loaded on the decode thread (a few MB
     * to read), [NO_MODEL] for a language without one; until loaded, the table works alone.
     */
    private val languageModels = java.util.concurrent.ConcurrentHashMap<String, Any>()

    private fun languageModel(language: String): LanguageModel? {
        fresh()
        when (val m = languageModels[language]) {
            is LanguageModel -> return m
            null -> if (languageModels.putIfAbsent(language, NO_MODEL) == null) {
                languageModels[language] = LOADING_MODEL
                decodeThread.execute {
                    languageModels[language] = Dictionaries.languageModel(this, language) ?: NO_MODEL
                    handler.post { updateSuggestions() }
                }
            }
        }
        return null
    }

    /** Works out the model's next words for [words] on the decode thread, then shows them. */
    private fun guessLater(model: LanguageModel, words: List<String>) {
        if (guessing == words) return
        guessing = words
        decodeThread.execute {
            model.next(words)
            guessing = null
            handler.post { updateSuggestions() }
        }
    }
    @Volatile private var guessing: List<String>? = null

    /**
     * The words of the sentence before the one being typed, from its start (or as far as
     * read), as the neural model learned them: no marks, elisions apart ("l'", "amico").
     */
    private fun sentenceWords(current: String, language: String): List<String>? {
        val before = currentInputConnection?.getTextBeforeCursor(SENTENCE_CHARS, 0)?.toString() ?: return null
        val rest = if (before.endsWith(current)) before.dropLast(current.length) else before
        val start = rest.indexOfLast { it in ".!?\n" } + 1
        val out = ArrayList<String>()
        for (m in SENTENCE_WORD.findAll(rest.substring(start))) {
            val w = m.value.replace('’', '\'')
            val apostrophe = w.indexOf('\'')
            if (language in ELIDING && apostrophe in 0 until w.length - 1) {
                out += w.substring(0, apostrophe + 1)
                out += w.substring(apostrophe + 1)
            } else out += w
        }
        return out
    }
    private fun nextWords(language: String): NextWords? {
        fresh()
        return nextWords.getOrPut(language) { Dictionaries.nextWords(this, language) }
    }

    /** After a dictionary is imported or removed in the settings, open them again. */
    private var dictionaryGeneration = 0
    private fun fresh() {
        val g = Dictionaries.generation
        if (g == dictionaryGeneration) return
        dictionaryGeneration = g
        dictionaries.clear()
        nextWords.clear()
        languageModels.clear()
    }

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
        WORD_END.find(rest)?.value?.takeIf { Spaceless.endsSpaceless(it) }?.let { run ->
            // A phrase without spaces: the words before are its last pieces.
            val (b, p) = Spaceless.lastTwo(run)
            val earlier = if (b != null) b else wordBefore(rest.dropLast(run.length))?.takeIf { it != NextWords.START }
            return earlier?.lowercase() to p.lowercase()
        }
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
        val penalty = languagePenalty(current)
        for (language in prefs.languages) {
            val next = nextWords(language) ?: continue
            val pen = penalty[language] ?: 0f
            val pair = if (before2 != null) next.after("$before2 $previous") else emptyList()
            // With the pair known, a word it does not list is less likely than after the
            // last word alone: the pair's own list already holds what usually follows it.
            val backoff = if (pair.isEmpty()) 0f else Scores.BACKOFF
            val table = HashMap<String, Float>()
            for ((w, p) in pair) table[w] = p
            for ((w, p) in next.after(previous)) if (w !in table) table[w] = p - backoff
            val model = languageModel(language)
            val words = if (model != null) sentenceWords(current, language) else null
            if (model == null || words == null) {
                for ((w, p) in table) put(w, p - pen)
                continue
            }
            // The neural model and the table together (LanguageModel.MIX). The model works
            // on the decode thread; until it is done (once a word), the table alone.
            val ready = model.ready(words)
            if (ready == null) {
                guessLater(model, words)
                for ((w, p) in table) put(w, p - pen)
                continue
            }
            val guessed = HashMap<String, Float>()
            for ((w, p) in ready) guessed[w] = p
            for (w in table.keys + guessed.keys) put(w, LanguageModel.mix(guessed[w], table[w]) - pen)
        }
        learned()?.after(previous)?.forEach { (w, p) -> put(w, p) }
        return out
    }

    private var sentenceKey: String? = null
    private var sentencePenalty: Map<String, Float> = emptyMap()

    /**
     * Per writing language, how much less likely its words are in the sentence being written
     * (see SentenceLanguage); empty with one language. [current] is the word being typed.
     */
    private fun languagePenalty(current: String): Map<String, Float> {
        val languages = prefs.languages
        if (languages.size < 2) return emptyMap()
        val before = currentInputConnection?.getTextBeforeCursor(MAX_WORD * 12, 0)?.toString() ?: return emptyMap()
        val text = if (current.isNotEmpty() && before.endsWith(current)) before.dropLast(current.length) else before
        val words = SentenceLanguage.words(text)
        val history = SentenceLanguage.history(text)
        val key = languages.joinToString(",") + "|" + words.joinToString(" ") + "|" + history.joinToString(" ")
        if (key != sentenceKey) {
            sentencePenalty = SentenceLanguage.penalties(words, languages, { l, w -> dictionary(l)?.frequency(w) }, history)
            sentenceKey = key
        }
        return sentencePenalty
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
    private fun predictions(context: Map<String, Float> = context("")): List<String> {
        val previous = previousWord("")
        val next = context.entries.sortedByDescending { it.value }.map { it.key }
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
    private fun phrase(first: String, context: Map<String, Float>): String? {
        val previous = previousWord("") ?: return null
        var lp = context[first] ?: context[first.lowercase()] ?: return null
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
        if (Spaceless.endsSpaceless(word)) {
            // No spaces between words: the word is the end of the phrase, as far as it is one word.
            if (pickedJoined) return ""
            return Spaceless.current(word) { w -> prefs.languages.any { (dictionary(it)?.complete(w, 1)?.isNotEmpty()) == true } }
        }
        // Right after an elided word ("l'") the next word has not started yet.
        if ((word.endsWith("'") || word.endsWith("’")) &&
            prefs.languages.any { it in Elision.LANGUAGES && (dictionary(it)?.frequency(word.replace('’', '\'')) ?: 0) > 0 }) return ""
        val cut = word.dropLast(1).indexOfLast { it == '\'' || it == '’' }
        if (cut > 0) {
            val head = word.substring(0, cut) + "'"
            if (prefs.languages.any { it in Elision.LANGUAGES && (dictionary(it)?.frequency(head) ?: 0) > 0 }) return word.substring(cut + 1)
        }
        return word
    }

    private fun updateSuggestions() {
        val v = view ?: return
        v.phrase = null
        (composer as? T9Composer)?.takeIf { it.isComposing }?.let { t9 ->
            // T9: the words the keys can spell; a tap writes the one chosen.
            v.autoPick = false; v.undoPick = false
            v.suggestions = if (suggest) t9.candidates.take(3) else emptyList()
            return
        }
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
        typing = word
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
            if (!suggest) { v.suggestions = emptyList(); return }
            val next = context("")
            v.suggestions = predictions(next).take(3)
            if (v.suggestions.isNotEmpty()) v.phrase = phrase(v.suggestions[0], next)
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
        // With a composer the keys are not the letters of the word (Telex: "vieetj" for việt):
        // completions only, no reading of the taps.
        val points = if (composer == null) points(folded, keys) else emptyList()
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
            val s = score - Scores.context(p) + (user?.bonus(text) ?: 0f)
            if ((found[k]?.second ?: Float.MAX_VALUE) > s) found[k] = text to s
        }
        var known = false
        val undecoded = ArrayList<Dictionary>()
        // The language of the sentence so far counts: its words come first.
        val penalty = languagePenalty(word)
        for (language in prefs.languages) {
            val dict = dictionary(language) ?: continue
            val pen = penalty[language] ?: 0f
            if (dict.frequency(word) > 0) known = true
            for (w in dict.complete(word, 6)) {
                val longer = Dictionary.fold(w.text).length > folded.length
                offer(w.text, pen + typedCost - w.frequency * Decoder.NATS_PER_STEP + if (longer) COMPLETION else 0f)
            }
            // Korean: the last final may be the next syllable's first letter (한 → 하나), a
            // little less likely than as typed.
            if (composer is HangulComposer) HangulComposer.openEnding(word)?.let { open ->
                for (w in dict.complete(open, 4)) offer(w.text, pen + OPEN_ENDING - w.frequency * Decoder.NATS_PER_STEP + COMPLETION)
            }
            if (points.size == folded.length) {
                // One letter: decoded only for what the space will write, the strip keeps the completions.
                val got = decodedNow(dict.language, points)
                if (got == null) undecoded += dict else if (folded.length >= 2) for (c in got) offer(c.word, c.score + pen)
            }
        }
        // The taps are read on their own thread, so the keys never wait: the strip shows the
        // completions now and is shown again with the close words when they are ready.
        if (undecoded.isNotEmpty()) decodeLater(keys, undecoded, points)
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
        // Shown only once the taps are decoded (on the decoding thread); the space waits for it.
        val fix = correction(word, wait = false)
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
            // Typed in lower case and one of the languages has the word in lower case: that
            // form, not the capital another language writes it with ("restaurant", not the
            // Italian "Restaurant" of restaurant names).
            w[0].isUpperCase() && w.drop(1).none { it.isUpperCase() } && lowerKnown(w) -> w.lowercase(locale)
            else -> w
        }
    }

    private fun lowerKnown(w: String): Boolean {
        val lower = w.lowercase()
        return prefs.languages.any { l -> dictionary(l)?.variants(w)?.any { it.first == lower } == true }
    }

    /**
     * The decoder's best words for these taps in [dict]: the strip and the correction both
     * ask at every key, so the last answer per language is kept (same taps, same answer).
     */
    private val decodedLast = java.util.concurrent.ConcurrentHashMap<String, Pair<List<Decoder.Tap>, List<Decoder.Candidate>>>()

    /** The decoder's words for these taps in this language if already found, else null. */
    private fun decodedNow(language: String, points: List<Decoder.Tap>): List<Decoder.Candidate>? =
        decodedLast[language]?.takeIf { it.first == points }?.second

    /** The decoder's words for these taps, found now if not yet (waiting for the decoding thread if it is at it). */
    private fun decoded(decoder: Decoder, dict: Dictionary, points: List<Decoder.Tap>): List<Decoder.Candidate> {
        decodedNow(dict.language, points)?.let { return it }
        decoding?.takeIf { it.first == points }?.let { runCatching { it.second.get() } }
        decodedNow(dict.language, points)?.let { return it }
        return decoder.decode(dict, points, DECODED).also { decodedLast[dict.language] = points.toList() to it }
    }

    /** Taps being decoded on [decodeThread], and the job. Main thread only. */
    private var decoding: Pair<List<Decoder.Tap>, java.util.concurrent.Future<*>>? = null
    /** The latest taps the strip asked for: an older job still waiting is skipped. */
    @Volatile private var decodeLatest: List<Decoder.Tap>? = null
    private val decodeThread = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** Decodes [points] in [dicts] on [decodeThread], then shows the strip again. */
    private fun decodeLater(keys: Decoder.Keys, dicts: List<Dictionary>, points: List<Decoder.Tap>) {
        if (decoding?.first == points) return
        val snapshot = points.toList()
        decodeLatest = snapshot
        val job = decodeThread.submit {
            if (decodeLatest != snapshot) return@submit
            val decoder = Decoder(keys)
            for (d in dicts) {
                if (decodeLatest != snapshot) return@submit
                if (decodedNow(d.language, snapshot) == null)
                    decodedLast[d.language] = snapshot to decoder.decode(d, snapshot, DECODED)
            }
            handler.post {
                if (decoding?.first == snapshot) decoding = null
                // No newer taps asked for: the strip and what the space will write, now with the close words.
                if (decodeLatest == snapshot) updateSuggestions()
            }
        }
        decoding = snapshot to job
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
    private fun correction(word: String, wait: Boolean = true): String? {
        val level = prefs.autocorrect
        if (level == 0 || !correct || composer != null) return null
        if (word.isEmpty() || word.lowercase() in rejected) return null
        if (Spaceless.endsSpaceless(word)) return null // where a word ends is only a guess there
        if (word.lowercase() in shortcuts()) return null // a shortcut's short word is meant as typed
        val user = learned()
        if (user != null && user.isRejected(word)) return null // put back by the user before
        if (word == swiped) return null // chosen by the swipe decoder already
        if (word.length > 1 && word.all { !it.isLetter() || it.isUpperCase() }) return null // acronyms
        val v = view ?: return null
        val dicts = prefs.languages.mapNotNull { dictionary(it) }
        if (dicts.isEmpty()) return null
        // The sentence's language (the least penalized) has a neural model: trust the words before more.
        val penalty = languagePenalty(word)
        val modelled = prefs.languages.minByOrNull { penalty[it] ?: 0f }?.let { languageModel(it) } != null
        val contextWeight = if (modelled) MODEL_CORRECTION_CONTEXT else CORRECTION_CONTEXT
        // Missing accents: "perche" → "perché", "questo e" → "questo è", when the accented
        // word is far more likely than what was typed, by how common it is and the words
        // before ("meta" stays: it is a word too, and "metà" not likely enough).
        val variants = dicts.flatMap { it.variants(word) }
        val asTypedAnywhere = variants.filter { it.first.equals(word, ignoreCase = true) }.maxOfOrNull { it.second } ?: 0
        // How common the word as typed is here: each language's frequency less its penalty for
        // this sentence, so that "son" or "cos" in an Italian sentence count as rare English
        // words, not common ones; still at least 1, a word. 19/12/2026, tools/dict/sentences.py
        // --also (Italian typed with English on too): right after the space 91.0 → 91.7 in
        // 100, as with Italian alone; English sentences with Italian first unchanged.
        val asTyped = if (asTypedAnywhere == 0 || penalty.isEmpty()) asTypedAnywhere else dicts.maxOf { d ->
            val q = d.variants(word).filter { it.first.equals(word, ignoreCase = true) }.maxOfOrNull { it.second } ?: 0
            if (q == 0) 0 else maxOf(1, q - ((penalty[d.language] ?: 0f) / Decoder.NATS_PER_STEP).toInt())
        }
        // The user's own word no dictionary has (a name, slang). A dictionary word written often
        // is not left alone for that: it scores better (below), but "son" can still become
        // "sono" when the words before say so, or every short word would soon be out of reach.
        if (asTyped == 0 && user != null && user.isKnown(word)) return null
        val before = context(word) // also decides between close candidates below
        fun accentScore(w: String, q: Int): Float =
            q * Decoder.NATS_PER_STEP + Scores.context(before[w] ?: before[w.lowercase()])
        val accented = variants.filter { !it.first.equals(word, ignoreCase = true) && it.first[0].isLowerCase() }
            .maxByOrNull { accentScore(it.first, it.second) }
        val ownScore = if (asTypedAnywhere > 0) accentScore(word.lowercase(), asTypedAnywhere) else Float.NEGATIVE_INFINITY
        if (accented != null && accentScore(accented.first, accented.second) >= ownScore + ACCENT_MARGIN) return matchCase(accented.first, word)
        // An apostrophe left out: "lamico" → "l'amico".
        elision.joined(prefs.languages, word, variants)?.let { return matchCase(it, word) }
        // Names and "I": typed in lower case, known only with a capital ("london" → "London").
        // The dictionary keeps the lower-case form of any word written so at least a fifth of
        // the time. But a rare name loses to a common word one slip away ("cisa": cosa, not Cisa).
        val name = if (asTyped > 0 && word.none { it.isUpperCase() } && variants.none { it.first == word })
            variants.filter { it.first.equals(word, ignoreCase = true) }.maxByOrNull { it.second } else null
        // A real word may still be a slip for one far more likely here ("teh": the, "io son": sono).
        // Words of one letter too ("grazie r tu": e), by the same rules (tools/dict/sentences.py,
        // 19/12/2026: half a word in 100 more right after the space, none spoilt).
        val realWord = name == null && asTyped > 0
        if (name != null && word.length < 2) return name.first
        val keys = tapKeys(v)
        val folded = Dictionary.fold(word)
        val points = points(folded, keys)
        if (points.size != folded.length) return null
        val decoder = Decoder(keys)
        val all = (dicts.flatMap { d ->
            val pen = penalty[d.language] ?: 0f
            val got = if (wait) decoded(decoder, d, points) else decodedNow(d.language, points) ?: return null
            got.map { if (pen == 0f) it else Decoder.Candidate(it.word, it.score + pen, it.frequency) }
        } +
            learnedCandidates(points, folded, decoder, decoder.cost(points, folded)))
            .map { c -> user?.bonus(c.word)?.takeIf { it != 0f }?.let { Decoder.Candidate(c.word, c.score + it, c.frequency) } ?: c }
            .sortedBy { it.score }.distinctBy { it.word.lowercase() }
        if (name != null) {
            // The name as typed against the best other word: the more likely one wins.
            val other = all.firstOrNull { !it.word.equals(word, ignoreCase = true) }
            val nameScore = decoder.cost(points, folded) - name.second * Decoder.NATS_PER_STEP
            return if (other != null && other.score < nameScore) matchCase(other.word, word) else name.first
        }
        // The word before decides between close candidates ("io vengi": vengo, not venti), at
        // half weight; whether to correct a word no dictionary knows still depends on the letters alone.
        fun ranked(c: Decoder.Candidate): Float {
            val p = before[c.word] ?: before[c.word.lowercase()] ?: return c.score
            return c.score - contextWeight * Scores.context(p)
        }
        if (realWord) {
            // The word as typed against the best other one, both with the words before.
            val other = all.filter { Dictionary.fold(it.word) != folded }.minByOrNull { ranked(it) } ?: return null
            val own = decoder.cost(points, folded) - asTyped * Decoder.NATS_PER_STEP + (user?.bonus(word) ?: 0f) -
                contextWeight * Scores.context(before[word] ?: before[word.lowercase()])
            val common = asTyped >= COMMON_WORD
            val real = if (modelled) MODEL_PRUDENT_REAL else PRUDENT_REAL
            val ahead = if (level >= 2) (if (common) DECISIVE_COMMON else minOf(DECISIVE_REAL, real)) else (if (common) PRUDENT_COMMON else real)
            return if (ranked(other) + ahead <= own) matchCase(other.word, word) else null
        }
        val order = all.sortedBy { ranked(it) }
        val best = order.firstOrNull() ?: return null
        val gap = (order.getOrNull(1)?.let { ranked(it) } ?: Float.MAX_VALUE) - ranked(best)
        val margin = best.score - decoder.cost(points, folded)
        val decisive = level >= 2
        val limit = if (decisive) DECISIVE else PRUDENT
        if (margin <= limit && gap >= (if (decisive) DECISIVE_AHEAD else PRUDENT_AHEAD)) return matchCase(best.word, word)
        // A long word with several slips: the letters typed are far from any word, so the
        // best one is trusted more for each letter beyond four, if clearly ahead of the second.
        val long = (if (decisive) DECISIVE_LONG else PRUDENT_LONG) * (folded.length - 4).coerceAtLeast(0)
        if (margin - long <= limit && gap >= (if (decisive) DECISIVE_LONG_AHEAD else PRUDENT_LONG_AHEAD)) return matchCase(best.word, word)
        return null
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
        logging()?.let { it.write(it.event("undo").put("typed", typed).put("written", written).put("by", if (space) "strip" else "delete")) }
        // Two words put back ("un altra") are no word to learn.
        if (mayLearn(currentInputEditorInfo) && ' ' !in typed) learned()?.reject(typed, sure = space)
        taps.clear()
        updateSuggestions()
        return true
    }

    // ------------------------------------------------------------ apostrophes

    private val elision = Elision(::dictionary, ::nextWords)

    private fun spacedElision(ic: android.view.inputmethod.InputConnection, word: String): Pair<String, String>? {
        if (word.isEmpty() || prefs.autocorrect == 0 || !correct || composer != null) return null
        val before = ic.getTextBeforeCursor(MAX_WORD * 2, 0)?.toString() ?: return null
        return elision.spaced(prefs.languages, before, word)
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
        logging()?.let { it.write(it.event("change").put("typed", typed).put("written", written).put("word", word)) }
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

    /** T9: the words of the user's languages the keys can spell, most frequent first. */
    private fun keyedWords(keys: List<String>): List<String> =
        prefs.languages.flatMap { l -> dictionary(l)?.keyed(keys, T9Composer.MAX).orEmpty() }
            .sortedByDescending { it.frequency }
            .map { it.text }
            .distinctBy { it.lowercase() }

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
        beginStep(EditHistory.Kind.WRITE)
        textInner(text)
        if (text.any { it in ".,;:!?\n " }) endStep()
    }

    private fun textInner(text: String) {
        val ic = currentInputConnection ?: return
        wrote()
        val c = composer
        val whole = c?.key(text)
        if (whole != null) {
            ic.beginBatchEdit()
            if (whole.commit.isNotEmpty()) ic.commitText(whole.commit, 1)
            ic.setComposingText(whole.composing, 1)
            ic.endBatchEdit()
            pickedSpace = false; lastSpace = 0L
            return
        }
        if (c != null && text.isNotEmpty() && text.all(c::accepts)) {
            // A key of several letters (க்ஷ) goes in letter by letter.
            var commit = ""
            var composing = ""
            for (ch in text) { val step = c.input(ch); commit += step.commit; composing = step.composing }
            val r = Composer.Result(commit, composing)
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
            ic.beginBatchEdit()
            val record = logWordStart(text)
            autocorrect(ic); logWordDone(record)
            learnCurrent(); ic.commitText(text, 1); ic.endBatchEdit()
            corrected = corrected?.let { (typed, fix) -> typed to fix + text }
            taps.clear(); pickedSpace = false; lastSpace = 0L
            return
        }
        ic.commitText(text, 1)
        typing = if (text.length == 1 && text[0].isLetter()) typing + text else ""
        val v = view
        if (text.length == 1 && text[0].isLetter() && v != null) {
            taps += if (v.lastTapX.isNaN()) null else Decoder.Tap(v.lastTapX, v.lastTapY)
        } else if (text != "'" && text != "’") taps.clear()
        pickedSpace = false
        lastSpace = 0L
    }

    override fun onOneHand(side: Int) { prefs.oneHand = side }

    override fun onFloating(on: Boolean) { prefs.floating = on }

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
        endStep(); beginStep(EditHistory.Kind.WRITE)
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
            val found = dicts.flatMap { d -> decoder.decode(d, path, 8) { elided -> elision.after(nexts[d.language], d.language, elided) } }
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
                val byEnds = user.knownByEnds()
                val firsts = byEnds.keys.mapTo(HashSet()) { it[0] }.filter { near(it, start) }
                val lasts = byEnds.keys.mapTo(HashSet()) { it[1] }.filter { near(it, end) }
                for (a in firsts) for (b in lasts) for ((form, folded) in byEnds["$a$b"].orEmpty()) {
                    if (form.lowercase() in have) continue
                    decoder.shape(path, folded)?.let { found += form to it - LEARNED_SWIPE_Q * SwipeDecoder.NATS_PER_STEP }
                }
            }
            found.map { (w, sc) ->
                val p = context[w] ?: context[w.lowercase()]
                w to sc - Scores.context(p) + (user?.bonus(w) ?: 0f)
            }.sortedBy { it.second }.distinctBy { it.first.lowercase() }
        }.also { f -> swipeThread.execute { runCatching { f.get() }; handler.post(swipeDone) } }
        pendingSwipeApply = { scored -> swipeCommit(v, path, caps, scored, space); endStep() }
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
        endStep(); beginStep(EditHistory.Kind.WRITE)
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
        beginStep(EditHistory.Kind.WRITE)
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
        logging()?.let { log ->
            val typed = currentWord()
            val (before2, previous) = previousTwo(typed)
            view?.let { v -> log.keys(v.keyMap, touchMode()) }
            log.write(log.event("pick").put("typed", typed).put("word", word).put("taps", log.taps(taps.toList()))
                .put("at", view?.suggestions?.indexOf(word) ?: -1).put("strip", org.json.JSONArray(view?.suggestions.orEmpty()))
                .put("prev", org.json.JSONArray(listOfNotNull(before2, previous))).put("pkg", currentInputEditorInfo?.packageName ?: ""))
        }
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
        if (Spaceless.endsSpaceless(word)) {
            // Thai, Lao, Khmer, Burmese: no space after a word; the strip goes on to the next one.
            ic.endBatchEdit()
            taps.clear()
            pickedJoined = true
            joinedAt = -1
            return
        }
        ic.commitText(" ", 1)
        ic.endBatchEdit()
        taps.clear()
        pickedSpace = true
        lastSpace = 0L
    }

    override fun onSpace() {
        flushSwipe()
        beginStep(EditHistory.Kind.WRITE)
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
        val record = logWordStart("space")
        autocorrect(ic)
        logWordDone(record)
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
        beginStep(EditHistory.Kind.DELETE)
        logging()?.let { it.write(it.event("del").put("word", currentWord())) }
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
            if (prefs.gestureOn(Prefs.G_UNDO) && undoCorrection(typed, written, space = false)) return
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
        beginStep(EditHistory.Kind.WRITE)
        enterInner()
        endStep()
    }

    private fun enterInner() {
        wrote()
        logWordStart("enter")?.let { r -> logWordDone(r, r.getString("typed")) }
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
        // Android 14 and later: the editor says where its letters are on screen, so the cursor
        // can go to the line drawn above or below, also where a long line wraps.
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            val ic = currentInputConnection ?: return
            // An editor that never answers must not keep the lines waiting.
            if (pendingLines != 0 && SystemClock.uptimeMillis() - pendingSince > 400) pendingLines = 0
            if (pendingLines == 0) {
                pendingSince = SystemClock.uptimeMillis()
                pendingSelect = select
                pendingLines = lines
                if (ic.requestCursorUpdates(android.view.inputmethod.InputConnection.CURSOR_UPDATE_IMMEDIATE)) return
                pendingLines = 0
            } else { pendingLines += lines; return }
        }
        moveByTextLines(lines, select)
    }

    /** Lines asked for while the editor tells where the cursor is (see [onUpdateCursorAnchorInfo]). */
    private var pendingLines = 0
    private var pendingSelect = false
    private var pendingSince = 0L

    override fun onUpdateCursorAnchorInfo(info: android.view.inputmethod.CursorAnchorInfo) {
        val lines = pendingLines
        if (lines == 0 || android.os.Build.VERSION.SDK_INT < 34) return
        pendingLines = 0
        val select = pendingSelect
        val ic = currentInputConnection ?: return
        val x = info.insertionMarkerHorizontal
        val top = info.insertionMarkerTop
        val bottom = info.insertionMarkerBottom
        if (x.isNaN() || top.isNaN() || bottom.isNaN() || bottom <= top) { moveByTextLines(lines, select); return }
        // Where the cursor would be, in the editor's coordinates, then on screen.
        val y = (top + bottom) / 2 + lines * (bottom - top)
        val area = android.graphics.RectF(x - 4000f, y - (bottom - top) * 0.3f, x + 4000f, y + (bottom - top) * 0.3f)
        info.matrix.mapRect(area)
        ic.requestTextBoundsInfo(area, mainExecutor) { result ->
            val bounds = result.textBoundsInfo
            if (result.resultCode != android.view.inputmethod.TextBoundsInfoResult.CODE_SUCCESS || bounds == null) {
                moveByTextLines(lines, select); return@requestTextBoundsInfo
            }
            // The letter on that line nearest to the cursor's place across; before or after it.
            val r = android.graphics.RectF()
            var best = -1
            var bestDistance = Float.MAX_VALUE
            for (i in bounds.startIndex until bounds.endIndex) {
                bounds.getCharacterBounds(i, r)
                if (y < r.top || y > r.bottom) continue
                val d = kotlin.math.abs(r.centerX() - x)
                if (d < bestDistance) { bestDistance = d; best = if (x > r.centerX()) i + 1 else i }
            }
            // No line there: the first or last line, where the cursor stays put.
            if (best < 0) return@requestTextBoundsInfo
            currentInputConnection?.setSelection(if (select) selStart else best, best)
        }
    }

    /** Up or down between the lines of the text as written (its line breaks): before Android 14. */
    private fun moveByTextLines(lines: Int, select: Boolean) {
        // Not with the arrow keys: in a field of one line, or on its first or last line, they
        // move the focus to another field and the app scrolls the whole page. The cursor moves
        // between the lines of the text instead, and stays put where there is none.
        val ic = currentInputConnection ?: return
        val end = selEnd.takeIf { it >= 0 } ?: return
        val before = ic.getTextBeforeCursor(LINE_CONTEXT, 0)?.toString() ?: return
        val after = ic.getTextAfterCursor(LINE_CONTEXT, 0)?.toString() ?: ""
        // The text we have around the cursor, which is the end of any selection.
        val selected = if (selEnd > selStart) ic.getSelectedText(0)?.toString().orEmpty() else ""
        val text = before + selected + after
        val start = before.length + selected.length
        var pos = start
        val column = pos - (text.lastIndexOf('\n', pos - 1) + 1)
        repeat(kotlin.math.abs(lines)) {
            if (lines < 0) {
                val lineStart = text.lastIndexOf('\n', pos - 1) + 1
                if (lineStart == 0) return@repeat
                val prevStart = text.lastIndexOf('\n', lineStart - 2) + 1
                pos = prevStart + minOf(column, lineStart - 1 - prevStart)
            } else {
                val lineEnd = text.indexOf('\n', pos).takeIf { it >= 0 } ?: return@repeat
                val nextEnd = text.indexOf('\n', lineEnd + 1).takeIf { it >= 0 } ?: text.length
                pos = lineEnd + 1 + minOf(column, nextEnd - lineEnd - 1)
            }
        }
        val target = end + (pos - start)
        if (target == end) return
        ic.setSelection(if (select) selStart else target, target)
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
    private val DEMO = "app.alfaglyph.demo="
    /** How much text around the cursor moving up and down a line looks at. */
    private val LINE_CONTEXT = 4000
    private var selEnd = -1
    private var deleteAnchor = -1

    override fun onDeleteSelect(words: Int) {
        flushSwipe()
        val ic = currentInputConnection ?: return
        finishComposing()
        corrected = null; swiped = null
        if (deleteAnchor < 0) {
            if (selStart != selEnd || selEnd < 0) return // already a selection: the plain delete handles it
            beginStep(EditHistory.Kind.DELETE)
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

    private val history = EditHistory({ currentInputConnection }, { fieldMayLearn(currentInputEditorInfo) })
    private fun beginStep(kind: EditHistory.Kind) = history.begin(kind)
    private fun endStep() = history.end()

    override fun onUndo() {
        flushSwipe()
        finishComposing()
        corrected = null; swiped = null; taps.clear()
        if (!history.undo()) { editShortcut(KeyEvent.KEYCODE_Z, shift = false); return } // nothing of ours: ask the app
        view?.editArrows = true
    }

    override fun onRedo() {
        flushSwipe()
        finishComposing()
        corrected = null; swiped = null; taps.clear()
        if (!history.redo()) { editShortcut(KeyEvent.KEYCODE_Z, shift = true); return }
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
    private fun wrote() { view?.editArrows = false; pickedJoined = false }

    /** A word without a space after it was just chosen (Thai…): the next one has not started. */
    private var pickedJoined = false
    private var joinedAt = -1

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
        val word = typing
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

    /**
     * A voice keyboard turned on in the phone's settings (Google's, Samsung's...): the one of
     * its kind Android calls "voice". Alfaglyph has no network, so it cannot listen itself.
     */
    private fun voiceInput(): Pair<String, android.view.inputmethod.InputMethodSubtype>? {
        val imm = getSystemService(InputMethodManager::class.java) ?: return null
        for (info in imm.enabledInputMethodList) {
            if (info.packageName == packageName) continue
            val sub = imm.getEnabledInputMethodSubtypeList(info, true).firstOrNull { it.mode == "voice" } ?: continue
            return info.id to sub
        }
        return null
    }

    override fun hasVoice() = voiceInput() != null

    override fun onVoice() {
        val (id, sub) = voiceInput() ?: return
        switchInputMethod(id, sub)
    }

    override fun onSettings() {
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    companion object {
        private const val DOUBLE_SPACE_MS = 700L
        private const val MAX_WORD = 48
        /** How much less likely a Korean word is when the typed final starts its next syllable. */
        private const val OPEN_ENDING = 0.7f
        /** What a completion costs against a word of the length typed, in nats. */
        private const val COMPLETION = 0.5f
        private const val RECENT_EMOJI = 32
        /** A learned word is offered for taps at most this many nats further than the letters typed. */
        private const val LEARNED_REACH = 4f
        private const val CLIPS = 20
        /** Delete by sliding reaches back at most this many characters. */
        private const val MAX_SLIDE = 2000
        /** A learned word the dictionaries lack counts, for swipe, like a word of this frequency step (tools/dict/sentences.py). */
        private const val LEARNED_SWIPE_Q = 120
        /** How long private mode lasts. */
        private const val PRIVATE_MS = 10 * 60_000L
        private const val MAX_CLIP = 20_000
        private const val CLIP_LIFE_MS = 60 * 60 * 1000L
        private const val SENSITIVE_LIFE_MS = 2 * 60 * 1000L
        private val swipeLogIo = java.util.concurrent.Executors.newSingleThreadExecutor()
        private const val SWIPE_LOG_MAX = 3_000_000L
        /** Autocorrect: how much more likely than the letters typed the fix must be (nats, lower is stricter). */
        // 17/12/2026: the user would rather have one correction too many than one too few:
        // "prudent" (the default) now takes what "decisive" was, and decisive goes further.
        private const val PRUDENT = 1f
        private const val DECISIVE = 1.5f
        /** Nats an accented form must be ahead of the word as typed (tools/dict/sentences.py ACCENT_MARGIN). */
        private const val ACCENT_MARGIN = 1.0f
        /**
         * Autocorrect: how far ahead of the second candidate the fix must be, the word before
         * counted. Measured on real sentences (tools/dict/sentences.py, Tatoeba) typed with
         * imprecise taps and 15 slips in 100 letters: prudent gets 85-86 words in 100 right
         * after the space (it was 82-84 with 0.7), decisive 86; correct words spoilt 0.1-0.4 in 100.
         */
        private const val PRUDENT_AHEAD = 0f
        /**
         * A real word typed is changed when another word a slip away is this many nats more
         * likely, the words before counted at CORRECTION_CONTEXT; more for words of frequency
         * COMMON_WORD or above. 19/12/2026, tools/dict/sentences.py on Tatoeba (it, en, es,
         * also --hard), prudent: right after the space 89.5-90.7 → 91.3-92.6 in 100, correct
         * words spoilt no more than before (0-1.7 in 1000). Before, only words under frequency
         * 120 were ever changed, and the word before did not count for the word as typed.
         */
        private const val COMMON_WORD = 180
        private const val PRUDENT_REAL = 2f
        private const val PRUDENT_COMMON = 3.5f
        private const val DECISIVE_REAL = 1.5f
        private const val DECISIVE_COMMON = 3f
        /** Weight of the words before when correcting (Scores.context counts them in full in the strip). */
        private const val CORRECTION_CONTEXT = 0.5f
        /**
         * The same two when the sentence's language has a neural model ([LanguageModel]): the
         * words before are then a better guide. 19/12/2026, sentences.py --lm, Italian: right
         * after the space 92.4 → 92.8 in 100, words with one slip 63.3 → 66.7, correct words
         * left alone 96.1 → 96.2; --hard 92.7 → 93.7. Without the model they spoil more correct
         * words in English (97.1 → 96.7 left alone), hence only with it.
         */
        private const val MODEL_CORRECTION_CONTEXT = 0.75f
        private const val MODEL_PRUDENT_REAL = 1.5f
        /** Candidates the tap decoder gives the strip and the correction. */
        private const val DECODED = 10
        private const val DECISIVE_AHEAD = 0f
        /**
         * Long words (tools/dict/sentences.py --hard: up to one slip in three letters): nats of
         * trust per letter beyond four, and how far ahead of the second the fix must then be.
         * Prudent (with PRUDENT 1, PRUDENT_AHEAD 0): words with two slips right after the space
         * 28 → 56 in 100, three or more 15 → 50, all words 78.5 → 82; words typed right stay
         * right. Rare words typed on purpose are changed more often: one tap undoes it, and
         * the word is then kept.
         */
        private const val PRUDENT_LONG = 1f
        private const val PRUDENT_LONG_AHEAD = 1f
        private const val DECISIVE_LONG = 1.5f
        private const val DECISIVE_LONG_AHEAD = 0.7f
        /** Corrections remembered, to be changed later from the strip. */
        private const val MAX_FIXES = 20
        /** Phrases in the strip: at most this many words, together at least this likely. */
        private const val PHRASE_WORDS = 3
        private const val PHRASE_P = 0.3f
        private val NO_MODEL = Any()
        private val LOADING_MODEL = Any()
        /** Text read back for the sentence the neural model reads. */
        private const val SENTENCE_CHARS = 400
        private val SENTENCE_WORD = Regex("[\\p{L}\\p{M}]+(?:['’][\\p{L}\\p{M}]+)*['’]?")
        /** Languages whose elisions are words apart (tools/dict/count.py tokens). */
        private val ELIDING = setOf("it", "fr", "ca")
        private val WORD_END = Regex("[\\p{L}\\p{M}'’]+$")
    }
}
