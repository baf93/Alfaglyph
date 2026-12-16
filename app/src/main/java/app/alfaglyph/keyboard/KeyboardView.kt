package app.alfaglyph.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import app.alfaglyph.keyboard.Icons.Enter
import app.alfaglyph.keyboard.Icons.ShiftState
import app.alfaglyph.dict.Decoder
import app.alfaglyph.dict.Dictionary
import app.alfaglyph.layout.Key
import app.alfaglyph.layout.KeyType
import app.alfaglyph.layout.Layout
import app.alfaglyph.layout.Page
import app.alfaglyph.theme.Theme
import app.alfaglyph.theme.KeyShape
import app.alfaglyph.theme.ThemeImages
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * The whole keyboard in one view, drawn by hand: a strip on top (suggestions,
 * later) and the keys. Sizes are computed in real millimetres, so a key is
 * comfortable on a small phone and on a tablet alike.
 *
 * Nothing is allocated while drawing or touching: geometry is computed when
 * the page or the size changes.
 */
@SuppressLint("ViewConstructor")
class KeyboardView(context: Context, private val listener: Listener) : View(context) {

    interface Listener {
        fun onText(text: String)
        fun onSpace()
        fun onDelete()
        fun onEnter()
        /** Move the cursor by [steps] characters; with [select], stretch the selection instead. */
        fun onCursor(steps: Int, select: Boolean)
        /** Move the cursor [lines] lines up (negative) or down. */
        fun onCursorLine(lines: Int, select: Boolean)
        /** Dragging from delete: select the last [words] words before the cursor (0: none). */
        fun onDeleteSelect(words: Int)
        /** The finger left delete after dragging: delete what is selected. */
        fun onDeleteSelectEnd()
        fun onNextKeyboard()
        fun onKeyboardPicker()
        /**
         * For keys that grow where a letter is likely: ln P of each next letter after what
         * is being typed, and the keys as this user taps them; null when no word is under way.
         */
        fun letterOdds(): Pair<Map<Char, Float>, app.alfaglyph.dict.Decoder.Keys>? = null
        fun onLanguage(index: Int)
        fun onSuggestion(word: String)
        fun onSettings()
        /** An emoji was chosen on the emoji page. */
        fun onEmoji(emoji: String)
        /** A clip chosen on the clipboard page: paste it. */
        fun onClip(text: String)
        /** Forget one clip, or all of them (null). */
        fun onClipForget(text: String?)
        /** Private mode on for a while, or off again; minutes left (0: off). */
        fun onPrivate()
        fun privateMinutes(): Int
        /** Undo and redo the last changes in the text (the editor's own history). */
        fun onUndo()
        fun onRedo()
        /** The clipboard page opens: time to refresh the list. */
        fun onClipboardOpen()
        /** One-handed mode changed from the keyboard: -1 left, 1 right, 0 off, 2 on the side used last. */
        fun onOneHand(side: Int)
        /**
         * A word swiped over the letters: the finger's path in key coordinates; [caps] 0 as it
         * is, 1 first letter capital (shift once), 2 all capitals (shift locked).
         */
        fun onSwipe(path: List<app.alfaglyph.dict.SwipeDecoder.Point>, caps: Int)
    }

    class Options(
        val heightPercent: Int = 100,
        /** Size of the letters, in percent of the default: its own setting, not the system font size. */
        val textPercent: Int = 100,
        val vibration: Boolean = true,
        /** 1 to 100. */
        val vibrationStrength: Int = 60,
        val sound: Boolean = false,
        val hints: Boolean = true,
        /** Keys narrowed to one side for one hand: -1 left, 1 right, 0 off. Portrait only. */
        val oneHand: Int = 0,
        /** Words written by sliding over the letters. */
        val swipe: Boolean = true,
    )

    private class Box(val key: Key, val rect: RectF)

    private enum class Mode { NORMAL, POPUP, CURSOR, SWIPE, SYMBOL, DELETE_SELECT, SLIDE, DONE }

    private class Touch {
        var id = -1
        var box: Box? = null
        var downX = 0f
        var downY = 0f
        var lastCursorX = 0f
        var lastCursorY = 0f
        var lastMoveX = 0f
        var words = 0
        var mode = Mode.NORMAL
        var popupIndex = 0
        /** The finger's path while swiping a word. */
        val path = ArrayList<app.alfaglyph.dict.SwipeDecoder.Point>()
    }

    // --- configuration ---
    private var layout: Layout? = null
    private var pageName = Layout.LETTERS
    private var page: Page? = null
    private var theme: Theme = Theme.parse(context, "default", { null }, "")
    private var options = Options()
    private var locale: Locale = Locale.getDefault()
    private var spaceLabel = ""
    var enter = Enter.NEWLINE
        set(v) { field = v; invalidate() }
    var showGlobe = false
        set(v) { if (field != v) { field = v; relayout() } }

    // --- state ---
    private var shift = ShiftState.OFF
    private var lastShiftTap = 0L
    private var shiftHeld: Touch? = null
    private var shiftUsedWhileHeld = false

    // --- geometry ---
    private val dm = resources.displayMetrics
    private val mm: Float = run {
        val dpi = if (dm.ydpi > 0 && abs(dm.ydpi - dm.densityDpi) / dm.densityDpi < 0.3f) dm.ydpi else dm.densityDpi.toFloat()
        dpi / 25.4f
    }
    private val dp = dm.density
    private val boxes = ArrayList<Box>()
    private var rowHeight = 0f
    /** Height of the strip above the keys, in pixels. */
    var stripHeight = 0f
        private set
    private var navInset = 0
    private val menuRect = RectF()
    /** In one-handed mode, the free column beside the keys: move to the other side, and back to full width. */
    private val swapRect = RectF()
    private val fullRect = RectF()
    private var side = 0
    /** The strip button that turns one-handed mode on and off. */
    private val clipRect = RectF()

    // --- touches, preview, popup ---
    private val touches = ArrayList<Touch>()
    private var preview: Box? = null
    private val popupRect = RectF()
    private var popupOptions: List<String> = emptyList()
    private var popupTouch: Touch? = null
    private var popupCell = 0f
    /** The popup's grid: long-press alternatives are one row; the language list is columns of rows. */
    private var popupCols = 1
    private var popupRowH = 0f
    private val handler = Handler(Looper.getMainLooper())
    private var longPressTouch: Touch? = null
    private val longPress = Runnable { longPressTouch?.let { onLongPress(it) } }
    private var deleteTouch: Touch? = null
    private var deleteDelay = 0L
    private var deleteRepeated = false
    private val deleteRepeat = object : Runnable {
        override fun run() {
            if (deleteTouch == null) return
            deleteRepeated = true
            listener.onDelete()
            deleteDelay = max(30L, deleteDelay - 6)
            handler.postDelayed(this, deleteDelay)
        }
    }
    private val hidePreview = Runnable { preview = null; invalidate() }

    // --- drawing ---
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val tmp = RectF()
    private val audio = context.getSystemService(AudioManager::class.java)

    init {
        isHapticFeedbackEnabled = true
        contentDescription = context.getString(app.alfaglyph.R.string.a11y_keyboard)
        setOnApplyWindowInsetsListener { _, insets ->
            val bottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // With gesture navigation the keyboard window also holds the system's
                // "hide keyboard" and "switch keyboard" buttons: keep the keys clear of them.
                max(
                    insets.getInsets(WindowInsets.Type.navigationBars()).bottom,
                    insets.getInsets(WindowInsets.Type.tappableElement()).bottom,
                )
            } else {
                @Suppress("DEPRECATION") insets.systemWindowInsetBottom
            }
            if (bottom != navInset) { navInset = bottom; requestLayout() }
            insets
        }
    }

    /**
     * The languages being written, apart from the keys: the space bar names them and
     * capitals follow the first one's rules (Turkish i/İ).
     */
    var writing: Pair<String, Locale>? = null
        set(v) { field = v; v?.let { (label, l) -> spaceLabel = label; locale = l }; invalidate() }

    /**
     * Where the finger landed for the last key typed, for the decoder (keys coordinates).
     * Read it in Listener.onText.
     */
    var lastTapX = 0f
        private set
    var lastTapY = 0f
        private set

    /** Where the letter keys are, for the decoder; null before the first layout. */
    val keyMap: Decoder.Keys get() = object : Decoder.Keys {
        private val centers = HashMap<Char, FloatArray>().also { m ->
            if (pageName == Layout.LETTERS) for (b in boxes) {
                val k = b.key
                if (k.type != KeyType.CHAR || k.text.length != 1) continue
                val letter = Dictionary.fold(k.text).firstOrNull() ?: continue // an apostrophe key folds to nothing
                m[letter] = floatArrayOf(b.rect.centerX(), b.rect.centerY())
            }
        }
        override fun center(letter: Char) = centers[letter]
        override val keyWidth = boxes.filter { it.key.type == KeyType.CHAR }.map { it.rect.width() }.sorted().let { if (it.isEmpty()) 1f else it[it.size / 2] }
        override val keyHeight = rowHeight
    }

    /** Words offered in the strip, best first: the best goes in the middle. */
    var suggestions: List<String> = emptyList()
        set(v) { if (v != field) { field = v; invalidate() } }

    /**
     * Several next words very likely together ("ci vediamo domani"): drawn over the left and
     * middle cells, one tap writes them all; the right cell keeps the second suggestion.
     */
    var phrase: String? = null
        set(v) { if (v != field) { field = v; invalidate() } }

    /** The suggestion under the strip point x, with a phrase in place of the first two cells. */
    private fun suggestionAt(x: Float, y: Float): String? {
        val p = phrase
        if (p != null && suggestions.isNotEmpty() && x < cells[1].right && y >= cells[0].top && y < cells[0].bottom && x >= cells[0].left) return p
        for (slot in 0 until 3) if (cells[slot].contains(x, y)) {
            if (p != null && slot == 2) return suggestions.getOrNull(1)
            return suggestions.getOrNull(CELL_ORDER[slot])
        }
        return null
    }

    /** The middle suggestion will replace the word at the next space: drawn on the accent colour. */
    var autoPick = false
        set(v) { if (v != field) { field = v; invalidate() } }

    /** The middle suggestion is the word just corrected away: a tap puts it back. */
    var undoPick = false
        set(v) { if (v != field) { field = v; invalidate() } }

    /** Where each suggestion sits in the strip: left, middle, right. */
    private val cells = Array(3) { RectF() }
    private val CELL_ORDER = intArrayOf(1, 0, 2)

    /** The layouts to switch between, by name, and which one is in use. */
    var layoutNames: List<String> = emptyList()
    var currentLayout = 0

    /** The long-press choices shown now are keyboards (space bar), not characters. */
    private var popupLayouts = false

    /** Height of the clear band above the keyboard, in pixels. */
    var overlay = 0f
        private set

    fun configure(layout: Layout, theme: Theme, options: Options) {
        this.layout = layout
        this.theme = theme
        textPaint.typeface = theme.typeface
        this.options = options
        locale = layout.languages.firstOrNull()?.let { Locale.forLanguageTag(it) } ?: Locale.getDefault()
        spaceLabel = layout.shortName()
        writing?.let { (label, l) -> spaceLabel = label; locale = l }
        setPage(pageName)
        // The height may have changed in the settings: measure again, not only redraw.
        requestLayout()
    }

    fun setPage(name: String) {
        val l = layout ?: return
        pageName = if (name in l.pages) name else Layout.LETTERS
        val rowsBefore = page?.rows?.size
        page = l.page(pageName)
        cancelTouches()
        // A page with another number of rows needs another height.
        if (page?.rows?.size != rowsBefore) requestLayout()
        relayout()
    }

    val currentPage: String get() = pageName

    /** Recently used emoji, most recent first: the IME keeps them. */
    var recentEmoji: List<String> = emptyList()

    private var emojiPanel: EmojiPanel? = null
    /** True while the emoji page replaces the keys. */
    var emojiShown = false
        private set

    private var menuPanel: MenuPanel? = null
    /** True while the ⋯ page replaces the keys. */
    var menuShown = false
        private set

    fun showMenu(on: Boolean) {
        if (on == menuShown) return
        cancelTouches()
        if (on) { showEmoji(false); showClipboard(false) }
        menuShown = on
        if (on) {
            val ctx = context
            menuPanel = (menuPanel ?: MenuPanel(this)).also { p ->
                p.onClose = { feedback(KeyType.LETTERS); showMenu(false) }
                p.items = listOf(
                    MenuPanel.Item(ctx.getString(app.alfaglyph.R.string.menu_settings), { c, pt, x, y, sz, col -> Icons.settings(c, pt, x, y, sz, col) }) {
                        feedback(KeyType.SHIFT); showMenu(false); listener.onSettings()
                    },
                    listener.privateMinutes().let { m ->
                        MenuPanel.Item(if (m > 0) ctx.getString(app.alfaglyph.R.string.menu_private_on, m) else ctx.getString(app.alfaglyph.R.string.menu_private),
                            { c, pt, x, y, sz, col -> Icons.privateEye(c, pt, x, y, sz, col) }) {
                            feedback(KeyType.SHIFT); listener.onPrivate(); showMenu(false)
                        }
                    },
                    MenuPanel.Item(ctx.getString(if (side == 0) app.alfaglyph.R.string.menu_one_hand else app.alfaglyph.R.string.menu_full_width),
                        { c, pt, x, y, sz, col -> Icons.keyboard(c, pt, x, y, sz, col, if (side == 0) 1 else 0) }) {
                        feedback(KeyType.SHIFT); showMenu(false); listener.onOneHand(if (side == 0) 2 else 0)
                    },
                    MenuPanel.Item(ctx.getString(app.alfaglyph.R.string.menu_undo), { c, pt, x, y, sz, col -> Icons.undo(c, pt, x, y, sz, col, redo = false) }) {
                        feedback(KeyType.SHIFT); listener.onUndo()
                    },
                    MenuPanel.Item(ctx.getString(app.alfaglyph.R.string.menu_redo), { c, pt, x, y, sz, col -> Icons.undo(c, pt, x, y, sz, col, redo = true) }) {
                        feedback(KeyType.SHIFT); listener.onRedo()
                    },
                    MenuPanel.Item(ctx.getString(app.alfaglyph.R.string.menu_keyboards), { c, pt, x, y, sz, col -> Icons.globe(c, pt, x, y, sz, col) }) {
                        feedback(KeyType.SHIFT); showMenu(false); listener.onKeyboardPicker()
                    },
                )
            }
        }
        relayout()
    }

    private var clipPanel: ClipboardPanel? = null
    /** True while the clipboard page replaces the keys. */
    var clipShown = false
        private set

    /** What was copied, newest first: the IME keeps it. */
    var clips: List<ClipboardPanel.Item> = emptyList()
        set(v) { field = v; clipPanel?.refresh(); if (clipShown) invalidate() }

    fun showClipboard(on: Boolean) {
        if (on == clipShown) return
        cancelTouches()
        if (on) { showEmoji(false); showMenu(false) }
        clipShown = on
        if (on && clipPanel == null) clipPanel = ClipboardPanel(this).also { p ->
            p.host = object : ClipboardPanel.Host {
                override fun onClip(text: String) { feedback(KeyType.CHAR); showClipboard(false); listener.onClip(text) }
                override fun onClipForget(text: String) { feedback(KeyType.DELETE); listener.onClipForget(text) }
                override fun onClipForgetAll() { feedback(KeyType.DELETE); listener.onClipForget(null) }
                override fun onClipClose() { feedback(KeyType.LETTERS); showClipboard(false) }
                override val clips get() = this@KeyboardView.clips
            }
        }
        if (on) { listener.onClipboardOpen(); clipPanel?.toTop() }
        relayout()
    }

    fun showEmoji(on: Boolean) {
        if (on == emojiShown) return
        if (on) { showClipboard(false); showMenu(false) }
        cancelTouches()
        emojiShown = on
        if (on && emojiPanel == null) emojiPanel = EmojiPanel(this, context.assets).also { p ->
            p.host = object : EmojiPanel.Host {
                override fun onEmoji(emoji: String) { feedback(KeyType.CHAR); listener.onEmoji(emoji) }
                override fun onEmojiDelete() { feedback(KeyType.DELETE); listener.onDelete() }
                override fun onEmojiClose() { feedback(KeyType.LETTERS); showEmoji(false) }
                override val recentEmoji get() = this@KeyboardView.recentEmoji
            }
        }
        if (on) emojiPanel?.toTop()
        relayout()
    }

    /** Called after every change of the text: capital letter at the start of a sentence. */
    fun setAutoShift(on: Boolean) {
        if (shift == ShiftState.LOCKED || shiftHeld != null) return
        val next = if (on) ShiftState.ONCE else ShiftState.OFF
        if (next != shift) { shift = next; invalidate() }
    }

    // ------------------------------------------------------------------ size

    private fun computeRowHeight(): Float {
        val w = dm.widthPixels.toFloat(); val h = dm.heightPixels.toFloat()
        val base = if (h >= w) (h * 0.072f).coerceIn(8f * mm, 12f * mm)
        else (h * 0.105f).coerceIn(5.5f * mm, 8f * mm)
        return base * options.heightPercent / 100f
    }

    /**
     * Row heights of [p] in normal rows. Every page is as tall as the letters, so changing
     * page does not move the keyboard: pages without heights of their own share it evenly.
     */
    private fun rowFactors(p: Page): List<Float> {
        val letters = layout?.page(Layout.LETTERS)
        val total = max(letters?.totalHeight ?: 0f, p.rows.size.toFloat())
        if (p.heights.isNotEmpty() && p === letters) return p.rows.indices.map { p.height(it) }
        val own = p.totalHeight
        return p.rows.indices.map { p.height(it) * total / own }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        rowHeight = computeRowHeight()
        stripHeight = (rowHeight * 0.8f).coerceIn(5.5f * mm, 9f * mm)
        val rows = page?.let { rowFactors(it).sum() } ?: 4f
        // A clear band above the keyboard, so the bubble over the top row has room
        // like the others. It is not part of the keyboard: see the IME's onComputeInsets.
        overlay = (rowHeight * 0.6f).toInt().toFloat()
        val height = overlay + stripHeight + rows * rowHeight + 1.2f * mm + navInset
        setMeasuredDimension(width, height.toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = relayout()

    private fun relayout() {
        boxes.clear()
        val p = page ?: return
        if (width == 0) { requestLayout(); return }
        val landscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        side = if (landscape) 0 else options.oneHand
        // One hand: the keys take 80% of the width, on the chosen side; the rest holds two buttons.
        val column = if (side != 0) width * 0.2f else 0f
        val padX = 0.8f * mm
        val x0 = padX + if (side < 0) 0f else column
        val avail = width - 2 * padX - column
        val rows = p.rows.map { row -> row.filter { it.type != KeyType.GLOBE || showGlobe } }
        val maxUnits = rows.maxOf { row -> row.sumOf { it.width.toDouble() }.toFloat() }
        // Split keyboard on wide screens (tablets, open foldables) and phones on their side.
        val split = (resources.configuration.smallestScreenWidthDp >= 600 || landscape) && width / mm > 130f
        val unit = if (split) min(avail / maxUnits, 9.5f * mm * 1.15f) else avail / maxUnits
        val gap = avail - unit * maxUnits
        var y = stripHeight
        val factors = rowFactors(p)
        for ((ri, row) in rows.withIndex()) {
            val rh = rowHeight * (factors.getOrNull(ri) ?: 1f)
            val units = row.sumOf { it.width.toDouble() }.toFloat()
            // A row without its globe key stretches the space bar instead of shrinking.
            val missing = maxUnits - units
            val spaceBonus = if (missing > 0 && row.any { it.type == KeyType.SPACE } && p.rows.any { r -> r.any { it.type == KeyType.GLOBE } }) missing else 0f
            var u = (missing - spaceBonus) / 2f
            for (key in row) {
                val w = key.width + if (key.type == KeyType.SPACE) spaceBonus else 0f
                var left = x0 + u * unit
                var right = x0 + (u + w) * unit
                if (split && gap > 0) {
                    val mid = maxUnits / 2f
                    when {
                        w >= 3f && u < mid && u + w > mid -> right += gap
                        u + w / 2f >= mid -> { left += gap; right += gap }
                    }
                }
                boxes += Box(key, RectF(left, y, right, y + rh))
                u += w
            }
            y += rh
        }
        if (side != 0) {
            val cl = if (side < 0) width - column else 0f
            val mid = stripHeight + (y - stripHeight) / 2
            swapRect.set(cl, stripHeight, cl + column, mid)
            fullRect.set(cl, mid, cl + column, y)
        }
        emojiPanel?.let { if (emojiShown) it.layout(padX, stripHeight, width - padX, y, rowHeight) }
        clipPanel?.let { if (clipShown) it.layout(padX, stripHeight, width - padX, y, rowHeight) }
        menuPanel?.let { if (menuShown) it.layout(padX, stripHeight, width - padX, y, rowHeight) }
        stripPadX = padX
        layoutStrip()
        invalidate()
    }

    // --------------------------------------------------------------- drawing

    override fun onDraw(canvas: Canvas) {
        val t = theme
        canvas.save()
        canvas.translate(0f, overlay)
        canvas.clipRect(0f, 0f, width.toFloat(), height - overlay)
        canvas.drawColor(t.background)
        t.images.background?.let {
            ThemeImages.drawBackground(canvas, it, t.images.backgroundMode, width.toFloat(), height - overlay, dp, t.images.smooth)
        }
        paint.style = Paint.Style.FILL
        if (t.strip != t.background) { paint.color = t.strip; canvas.drawRect(0f, 0f, width.toFloat(), stripHeight, paint) }
        // Small and a little faded: tools, not words.
        val iconColor = (t.stripText and 0x00FFFFFF) or (((t.stripText ushr 24) * 0.7f).toInt() shl 24)
        // In private mode the ⋯ takes the accent colour: a reminder that nothing is learned.
        Icons.dots(canvas, paint, menuRect.centerX(), menuRect.centerY(), stripHeight * 0.42f,
            if (privateMode) t.action else if (menuShown) t.stripText else iconColor)
        Icons.clipboard(canvas, paint, clipRect.centerX(), clipRect.centerY(), stripHeight * 0.42f, if (clipShown) t.stripText else iconColor)
        if (editArrows) {
            Icons.undo(canvas, paint, undoRect.centerX(), undoRect.centerY(), stripHeight * 0.42f, iconColor, redo = false)
            Icons.undo(canvas, paint, redoRect.centerX(), redoRect.centerY(), stripHeight * 0.42f, iconColor, redo = true)
        }
        drawSuggestions(canvas)

        val gap = t.gapDp * dp
        val radius = t.radiusDp * dp
        val panel = emojiPanel
        if (emojiShown && panel != null) {
            panel.draw(canvas, t)
            canvas.restore()
            return
        }
        val clip = clipPanel
        if (clipShown && clip != null) {
            clip.draw(canvas, t, dp)
            canvas.restore()
            return
        }
        val menu = menuPanel
        if (menuShown && menu != null) {
            menu.draw(canvas, t, dp)
            canvas.restore()
            return
        }
        if (popupTouch != null) {
            // While a popup is open the keys stay as they are: drawn once, then the finger
            // only moves the highlight (redrawing every key at each move lags behind it).
            val layer = keysLayer ?: android.graphics.Bitmap.createBitmap(width, (height - overlay).toInt().coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
                .also { b -> drawKeys(Canvas(b), gap, radius); keysLayer = b }
            canvas.drawBitmap(layer, 0f, 0f, null)
        } else {
            keysLayer = null
            drawKeys(canvas, gap, radius)
        }
        canvas.restore()
        // Bubble and long-press choices may rise into the clear band.
        canvas.save()
        canvas.translate(0f, overlay)
        preview?.let { drawPreview(canvas, it, radius) }
        if (popupTouch != null) drawPopup(canvas, radius)
        swipeTouch?.let { drawTrail(canvas, it.path) }
        canvas.restore()
    }

    private val trail = android.graphics.Path()

    /**
     * The swipe's trail in the accent colour: the newest part solid, the oldest fading, so
     * it shows where the finger has been without hiding the keys.
     */
    private fun drawTrail(canvas: Canvas, path: List<app.alfaglyph.dict.SwipeDecoder.Point>) {
        if (path.size < 2) return
        paint.reset(); paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        val n = path.size
        val parts = 8
        for (part in 0 until parts) {
            val from = n * part / parts
            val to = min(n - 1, n * (part + 1) / parts)
            if (to <= from) continue
            trail.reset()
            trail.moveTo(path[from].x, path[from].y)
            for (i in from + 1..to) trail.lineTo(path[i].x, path[i].y)
            val f = (part + 1f) / parts
            paint.color = (theme.action and 0x00FFFFFF) or ((0x30 + (0xC0 * f).toInt()) shl 24)
            paint.strokeWidth = dp * (4f + 4f * f)
            canvas.drawPath(trail, paint)
        }
        paint.reset(); paint.isAntiAlias = true
    }

    /** The keys, and in one-handed mode the two round buttons beside them. */
    private fun drawKeys(canvas: Canvas, gap: Float, radius: Float) {
        val t = theme
        for (box in boxes) drawKey(canvas, box, gap, radius)
        if (side != 0) {
            // Two round buttons in the free column, coloured like the special keys.
            val r = min(swapRect.width() * 0.36f, rowHeight * 0.42f)
            for ((rect, i) in listOf(swapRect to 0, fullRect to 1)) {
                paint.reset(); paint.isAntiAlias = true; paint.style = Paint.Style.FILL
                paint.color = t.special
                canvas.drawCircle(rect.centerX(), rect.centerY(), r, paint)
                if (i == 0) Icons.chevron(canvas, paint, rect.centerX(), rect.centerY(), r * 1.3f, t.specialText, -side)
                else Icons.keyboard(canvas, paint, rect.centerX(), rect.centerY(), r * 1.25f, t.specialText, 0)
            }
        }
    }

    /** The keys as drawn when a popup opened, reused while it stays open. */
    private var keysLayer: android.graphics.Bitmap? = null

    /**
     * The languages on the space bar, as many as fit in [room]: "EN · IT · FR +3" when there
     * are more, so a long list never spills over the keys next to it.
     */
    private fun fitSpaceLabel(room: Float): String {
        if (textPaint.measureText(spaceLabel) <= room) return spaceLabel
        val parts = spaceLabel.split(" · ")
        for (k in parts.size - 1 downTo 1) {
            val s = parts.take(k).joinToString(" · ") + " +" + (parts.size - k)
            if (textPaint.measureText(s) <= room) return s
        }
        return shorten(spaceLabel, room)
    }

    /** [text] cut in the middle with an ellipsis so that it fits [room] with [textPaint]. */
    private fun shorten(text: String, room: Float): String {
        var keep = text.length - 1
        while (keep > 2) {
            val head = (keep + 1) / 2
            val s = text.substring(0, head) + "…" + text.substring(text.length - (keep - head))
            if (textPaint.measureText(s) <= room) return s
            keep--
        }
        return text.take(2) + "…"
    }

    /**
     * The text size chosen in the phone's settings moves key labels and suggestions half as
     * much, both ways, within -15% and +12%: the keys are drawn to fit, and a full follow
     * made them look too big next to the rest of the phone.
     */
    private val fontScale get() = options.textPercent / 100f

    var privateMode = false
        set(v) { if (v != field) { field = v; invalidate() } }

    /** After a deletion the strip offers undo and redo at its ends. */
    var editArrows = false
        set(v) { if (v != field) { field = v; layoutStrip(); invalidate() } }
    private val undoRect = RectF()
    private val redoRect = RectF()

    /** The strip: ⋯ at the right end, paste, undo and redo when they apply, then three words. */
    private fun layoutStrip() {
        val s = stripHeight
        val padX = stripPadX
        menuRect.set(width - padX - s * 0.95f, 0f, width - padX, s)
        clipRect.set(menuRect.left - s * 0.95f, 0f, menuRect.left, s)
        var left = clipRect.left
        if (editArrows) {
            redoRect.set(left - s * 0.8f, 0f, left, s)
            undoRect.set(redoRect.left - s * 0.8f, 0f, redoRect.left, s)
            left = undoRect.left
        }
        val cw = (left - padX) / 3
        for (i in 0 until 3) cells[i].set(padX + i * cw, 0f, padX + (i + 1) * cw, s)
    }
    private var stripPadX = 0f

    /** A password manager's suggestions are shown over the strip: draw no words under them. */
    var stripCovered = false
        set(v) { if (v != field) { field = v; invalidate() } }

    /** The theme in use, for views laid over the keyboard (the password manager's chips). */
    val currentTheme: Theme get() = theme

    private fun drawSuggestions(canvas: Canvas) {
        val words = suggestions
        if (words.isEmpty() || stripCovered) return
        val t = theme
        val p = phrase
        if (p != null) {
            drawPhrase(canvas, p)
            words.getOrNull(1)?.let { drawCellText(canvas, it, cells[2]) }
            return
        }
        for (slot in 0 until 3) {
            val word = words.getOrNull(CELL_ORDER[slot]) ?: continue
            val r = cells[slot]
            val pick = slot == 1 && autoPick
            val undo = slot == 1 && undoPick
            var text = if (undo) "↩ $word" else word
            textPaint.color = t.stripText
            textPaint.isFakeBoldText = pick
            textPaint.textSize = stripHeight * 0.42f * t.textScale * fontScale
            // A long word shrinks a little, then loses its middle: "precipitevolissimevolmente"
            // stays readable as "precipitev…mente" rather than becoming tiny.
            val room = r.width() * 0.88f
            val w = textPaint.measureText(text)
            if (w > room) textPaint.textSize *= max(0.78f, room / w)
            if (textPaint.measureText(text) > room) text = shorten(text, room)
            if (pick || undo) {
                // A pill behind it: filled with the accent for the word the space will write,
                // outlined for the word a tap puts back.
                val pw = min(r.width() * 0.96f, textPaint.measureText(text) + stripHeight * 0.6f)
                val ph = stripHeight * 0.66f
                tmp.set(r.centerX() - pw / 2, r.centerY() - ph / 2, r.centerX() + pw / 2, r.centerY() + ph / 2)
                paint.style = if (pick) Paint.Style.FILL else Paint.Style.STROKE
                paint.strokeWidth = 1.5f * dp
                paint.color = if (pick) t.action else t.stripText
                canvas.drawRoundRect(tmp, ph / 2, ph / 2, paint)
                paint.style = Paint.Style.FILL
                if (pick) textPaint.color = t.actionText
            }
            canvas.drawText(text, r.centerX(), r.centerY() - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
            textPaint.isFakeBoldText = false
            if (slot < 2 && words.size > 1 && !autoPick && !undoPick) {
                paint.style = Paint.Style.FILL
                paint.color = (t.stripText and 0x00FFFFFF) or 0x33000000
                canvas.drawRect(r.right - dp / 2, r.top + r.height() * 0.28f, r.right + dp / 2, r.bottom - r.height() * 0.28f, paint)
            }
        }
    }

    private fun fitText(text: String, room: Float): String {
        textPaint.textSize = stripHeight * 0.42f * theme.textScale * fontScale
        val w = textPaint.measureText(text)
        if (w > room) textPaint.textSize *= max(0.75f, room / w)
        return if (textPaint.measureText(text) > room) shorten(text, room) else text
    }

    private fun drawCellText(canvas: Canvas, word: String, r: RectF) {
        textPaint.color = theme.stripText
        val text = fitText(word, r.width() * 0.88f)
        canvas.drawText(text, r.centerX(), r.centerY() - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
    }

    /** A phrase over the left and middle cells, in a light pill so it reads as one choice. */
    private fun drawPhrase(canvas: Canvas, phrase: String) {
        val t = theme
        val r = RectF(cells[0].left, cells[0].top, cells[1].right, cells[0].bottom)
        val text = fitText(phrase, r.width() * 0.9f)
        val pw = min(r.width() * 0.97f, textPaint.measureText(text) + stripHeight * 0.7f)
        val ph = stripHeight * 0.66f
        tmp.set(r.centerX() - pw / 2, r.centerY() - ph / 2, r.centerX() + pw / 2, r.centerY() + ph / 2)
        paint.style = Paint.Style.FILL
        paint.color = (t.stripText and 0x00FFFFFF) or 0x1F000000
        canvas.drawRoundRect(tmp, ph / 2, ph / 2, paint)
        textPaint.color = t.stripText
        canvas.drawText(text, r.centerX(), r.centerY() - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
        paint.color = (t.stripText and 0x00FFFFFF) or 0x33000000
        val sep = cells[2].left
        canvas.drawRect(sep - dp / 2, r.top + r.height() * 0.28f, sep + dp / 2, r.bottom - r.height() * 0.28f, paint)
    }

    private fun isPressed(box: Box): Boolean {
        for (t in touches) if (t.box === box && t.mode != Mode.DONE) return true
        return false
    }

    private fun drawKey(canvas: Canvas, box: Box, gap: Float, radius: Float) {
        val t = theme
        val key = box.key
        tmp.set(box.rect.left + gap / 2, box.rect.top + gap / 2, box.rect.right - gap / 2, box.rect.bottom - gap / 2)
        val pressed = isPressed(box)
        val (fill, ink) = when (key.type) {
            KeyType.CHAR, KeyType.SPACE -> t.key to t.keyText
            KeyType.ENTER -> t.action to t.actionText
            else -> t.special to t.specialText
        }
        val img = t.images
        // A picture for this very key replaces the whole key, label included.
        val single = singleImage(key)
        if (single != null) {
            ThemeImages.drawFit(canvas, single, tmp, if (pressed) ThemeImages.pressedTint(ink) else 0, img.smooth)
            // The space bar still says which language is in use, when there is a choice.
            if (key.type == KeyType.SPACE && layoutNames.size > 1) {
                textPaint.color = t.keyHint
                textPaint.textSize = rowHeight * 0.24f * t.textScale
                canvas.drawText(fitSpaceLabel(tmp.width() * 0.85f), tmp.centerX(), tmp.centerY() - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
            }
            return
        }
        val (normal, down) = when (key.type) {
            KeyType.CHAR, KeyType.SPACE -> img.key to img.keyPressed
            KeyType.ENTER -> (img.action ?: img.special) to (img.actionPressed ?: img.specialPressed)
            else -> (img.special ?: img.key) to (img.specialPressed ?: img.keyPressed)
        }
        // Text is sized on the key as drawn: a whole picture (edge = fit) may be smaller than the key.
        var unit = rowHeight
        if (normal != null) {
            if (normal.edge == ThemeImages.FIT) {
                val full = tmp.height()
                ThemeImages.fitRect(normal.bitmap, tmp, face)
                unit = rowHeight * face.height() / full
            }
            when {
                pressed && down != null -> ThemeImages.drawSlice(canvas, down, tmp, dp, smooth = img.smooth)
                pressed -> ThemeImages.drawSlice(canvas, normal, tmp, dp, ThemeImages.pressedTint(ink), img.smooth)
                else -> ThemeImages.drawSlice(canvas, normal, tmp, dp, smooth = img.smooth)
            }
        } else {
            val shape = t.shape
            // With the underline shape only letters and space get a line; other keys show their icon alone.
            val bare = shape == KeyShape.UNDERLINE && !pressed && key.type != KeyType.CHAR && key.type != KeyType.SPACE
            if (t.shadow != 0 && !bare) {
                paint.style = Paint.Style.FILL; paint.color = t.shadow
                val sx = t.shadowX * dp; val sy = t.shadowY * dp
                tmp.offset(sx, sy); shape.draw(canvas, tmp, radius, paint, dp); tmp.offset(-sx, -sy)
            }
            if (!bare) {
                paint.style = Paint.Style.FILL
                paint.color = if (pressed) (if (key.type == KeyType.ENTER) blend(t.action, t.actionText, 0.25f) else t.keyPressed) else fill
                shape.draw(canvas, tmp, radius, paint, dp, full = pressed)
                if (t.border != 0) {
                    val bw = t.borderWidthDp * dp
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = bw; paint.color = t.border
                    // Stroke inside the key, so thick borders do not eat the gap.
                    tmp.inset(bw / 2, bw / 2); shape.draw(canvas, tmp, radius, paint, dp); tmp.inset(-bw / 2, -bw / 2)
                }
            }
        }
        if (unit != rowHeight) tmp.set(face)
        val cx = tmp.centerX(); val cy = tmp.centerY()
        val icon = min(tmp.height(), tmp.width()) * 0.42f
        when (key.type) {
            KeyType.CHAR -> {
                val label = shown(key.text)
                val hint = key.longPress.firstOrNull()
                val showHint = options.hints && hint != null && hint.length == 1 && hint[0].isDigit()
                val top = showHint && t.hintPosition == "top"
                textPaint.color = ink
                textPaint.textSize = unit * (if (label.length > 1) 0.32f else 0.42f) * t.textScale * fontScale
                val labelY = if (top) cy + unit * 0.07f else cy
                canvas.drawText(label, cx, baseline(label, labelY), textPaint)
                if (key.slides.isNotEmpty()) {
                    // The slides around the letter, where the finger goes for each.
                    textPaint.color = t.keyHint
                    textPaint.textSize = rowHeight * 0.24f * t.textScale * fontScale
                    for ((i, s) in key.slides.withIndex()) {
                        if (s == null) continue
                        val dx = intArrayOf(-1, 0, 1, -1, 1, -1, 0, 1)[i]
                        val dy = intArrayOf(-1, -1, -1, 0, 0, 1, 1, 1)[i]
                        val sx = cx + dx * tmp.width() * 0.34f
                        val sy = cy + dy * tmp.height() * 0.3f
                        val l = label(s)
                        canvas.drawText(l, sx, baseline(l, sy), textPaint)
                    }
                    textPaint.color = ink
                }
                if (showHint) {
                    textPaint.color = t.keyHint
                    textPaint.textSize = unit * (if (top) (if (unit != rowHeight) 0.2f else 0.17f) else 0.2f) * t.textScale
                    val size = textPaint.textSize
                    when (t.hintPosition) {
                        "top" -> canvas.drawText(hint!!, cx, tmp.top + tmp.height() * 0.17f + size * 0.8f, textPaint)
                        "inside" -> canvas.drawText(hint!!, tmp.right - tmp.width() * 0.3f, tmp.top + tmp.height() * 0.12f + size, textPaint)
                        else -> canvas.drawText(hint!!, tmp.right - tmp.width() * 0.2f, tmp.top + size * 1.1f, textPaint)
                    }
                }
            }
            KeyType.SPACE -> {
                textPaint.color = t.keyHint
                textPaint.textSize = rowHeight * 0.24f * t.textScale
                canvas.drawText(fitSpaceLabel(tmp.width() * 0.85f), cx, cy - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
            }
            KeyType.SHIFT -> Icons.shift(canvas, paint, cx, cy, icon, ink, shift)
            KeyType.DELETE -> Icons.delete(canvas, paint, cx, cy, icon, ink)
            KeyType.ENTER -> Icons.enter(canvas, paint, cx, cy, icon, ink, enter)
            KeyType.GLOBE -> Icons.globe(canvas, paint, cx, cy, icon, ink)
            KeyType.EMOJI -> Icons.smiley(canvas, paint, cx, cy, icon, ink)
            KeyType.SYMBOLS, KeyType.SYMBOLS2, KeyType.LETTERS -> {
                val label = when (key.type) {
                    KeyType.SYMBOLS -> "?123"
                    KeyType.SYMBOLS2 -> "=\\<"
                    else -> "ABC"
                }
                textPaint.color = ink
                textPaint.textSize = rowHeight * 0.27f * t.textScale
                canvas.drawText(label, cx, cy - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
            }
        }
    }

    private fun singleImage(key: Key): android.graphics.Bitmap? {
        val single = theme.images.single
        if (single.isEmpty()) return null
        return when (key.type) {
            KeyType.CHAR -> single[label(key.text)] ?: single[key.text]
            KeyType.SHIFT -> single["shift"]
            KeyType.DELETE -> single["delete"]
            KeyType.ENTER -> single["enter"]
            KeyType.SPACE -> single["space"]
            KeyType.GLOBE -> single["globe"]
            KeyType.EMOJI -> single["emoji"]
            KeyType.SYMBOLS -> single["symbols"]
            KeyType.SYMBOLS2 -> single["symbols2"]
            KeyType.LETTERS -> single["letters"]
        }
    }

    private val glyph = android.graphics.Rect()
    private val face = RectF()

    /**
     * Where to put the baseline so a label looks centred on [y]. Letters use the font's
     * line, so "a" and "g" sit alike; a lone mark like "," or "." is centred by its own ink,
     * or it would hang at the bottom of the key.
     */
    private fun baseline(label: String, y: Float): Float {
        if (label.length == 1 && !label[0].isLetterOrDigit()) {
            textPaint.getTextBounds(label, 0, 1, glyph)
            return y - glyph.exactCenterY()
        }
        return y - (textPaint.ascent() + textPaint.descent()) / 2
    }

    /** What a key shows: as typed, or in capitals if the theme says so. */
    private fun shown(text: String): String {
        val t = if (theme.upperLabels && layout?.cased != false) text.uppercase(locale) else label(text)
        // A mark that joins the letter before it (ि, ั, ̀) is drawn on a dotted circle, as in print.
        if (t.length == 1) when (Character.getType(t[0]).toByte()) {
            Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> return "\u25CC$t"
        }
        return t
    }

    private fun label(text: String): String =
        if (shift == ShiftState.OFF || pageName != Layout.LETTERS) text
        else layout?.shiftOf(text) ?: if (layout?.cased != false) text.uppercase(locale) else text

    private fun drawPreview(canvas: Canvas, box: Box, radius: Float) {
        val r = box.rect
        val w = max(r.width() * 1.15f, rowHeight * 0.9f)
        val h = rowHeight * 1.15f
        val left = (r.centerX() - w / 2).coerceIn(0f, width - w)
        // Well above the key, so the finger does not hide it.
        val bottom = r.top - rowHeight * 0.12f
        val top = max(-overlay, bottom - h)
        tmp.set(left, top, left + w, top + h)
        if (theme.shadow != 0) {
            paint.style = Paint.Style.FILL; paint.color = theme.shadow
            canvas.drawRoundRect(tmp.left, tmp.top + 2 * dp, tmp.right, tmp.bottom + 2 * dp, radius * 1.5f, radius * 1.5f, paint)
        }
        paint.style = Paint.Style.FILL; paint.color = theme.preview
        canvas.drawRoundRect(tmp, radius * 1.5f, radius * 1.5f, paint)
        if (theme.border != 0) {
            paint.style = Paint.Style.STROKE; paint.strokeWidth = dp; paint.color = theme.border
            canvas.drawRoundRect(tmp, radius * 1.5f, radius * 1.5f, paint)
        }
        textPaint.color = theme.previewText
        textPaint.textSize = rowHeight * 0.6f * theme.textScale
        val text = slideText?.let { label(it) } ?: shown(box.key.text)
        canvas.drawText(text, tmp.centerX(), tmp.centerY() - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
    }

    private fun drawPopup(canvas: Canvas, radius: Float) {
        val t = theme
        paint.style = Paint.Style.FILL; paint.color = if (t.shadow != 0) t.shadow else 0x33000000
        canvas.drawRoundRect(popupRect.left, popupRect.top + 2 * dp, popupRect.right, popupRect.bottom + 2 * dp, radius * 1.5f, radius * 1.5f, paint)
        paint.color = t.popup
        canvas.drawRoundRect(popupRect, radius * 1.5f, radius * 1.5f, paint)
        if (t.border != 0) {
            paint.style = Paint.Style.STROKE; paint.strokeWidth = dp; paint.color = t.border
            canvas.drawRoundRect(popupRect, radius * 1.5f, radius * 1.5f, paint)
        }
        val selected = popupTouch?.popupIndex ?: -1
        textPaint.textSize = rowHeight * 0.42f * t.textScale
        for ((i, option) in popupOptions.withIndex()) {
            val left = popupRect.left + (i % popupCols) * popupCell
            val top = popupRect.top + (i / popupCols) * popupRowH
            val cy = top + popupRowH / 2
            if (i == selected) {
                paint.style = Paint.Style.FILL; paint.color = t.popupSelected
                tmp.set(left + dp * 2, top + dp * 2, left + popupCell - dp * 2, top + popupRowH - dp * 2)
                canvas.drawRoundRect(tmp, radius, radius, paint)
            }
            val color = if (i == selected) t.popupSelectedText else t.popupText
            if (popupLayouts) {
                if (option == KEYBOARDS) { Icons.globe(canvas, paint, left + popupCell / 2, cy, popupRowH * 0.5f, color); continue }
                textPaint.textSize = rowHeight * 0.32f * t.textScale
                val fit = (popupCell * 0.88f) / textPaint.measureText(option)
                if (fit < 1f) textPaint.textSize *= fit
                textPaint.color = color
                textPaint.isFakeBoldText = i == currentLayout
                canvas.drawText(option, left + popupCell / 2, cy - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
                textPaint.isFakeBoldText = false
                continue
            }
            textPaint.textSize = rowHeight * 0.42f * t.textScale
            textPaint.color = color
            canvas.drawText(shown(option), left + popupCell / 2, cy - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
        }
    }

    // --------------------------------------------------------------- touches

    /**
     * Keys that grow where a letter is likely, without showing it: a tap close to the border
     * of two letters goes to the one that more often comes next in the words being typed
     * (never the first letter of a word). tools/dict/keybias.py measured it: letters typed
     * as meant 86.6% → 91.8%, words it does not know barely worse.
     */
    private fun grow(box: Box, x: Float, y: Float): Box {
        if (pageName != Layout.LETTERS || page?.slides == true || box.key.type != KeyType.CHAR || box.key.text.length != 1) return box
        val (odds, keys) = listener.letterOdds() ?: return box
        val sx = keys.keyWidth * app.alfaglyph.dict.Decoder.SPREAD
        val sy = keys.keyHeight * app.alfaglyph.dict.Decoder.SPREAD
        var best: Box? = null; var bestCost = Float.MAX_VALUE
        var second: Box? = null; var secondCost = Float.MAX_VALUE
        val letterOf = HashMap<Box, Char>()
        for (b in boxes) {
            if (b.key.type != KeyType.CHAR || b.key.text.length != 1) continue
            val ch = app.alfaglyph.dict.Dictionary.fold(b.key.text).firstOrNull() ?: continue
            val c = keys.center(ch) ?: continue
            val dx = (x - c[0]) / sx; val dy = (y - c[1]) / sy
            val cost = 0.5f * (dx * dx + dy * dy)
            letterOf[b] = ch
            if (cost < bestCost) { second = best; secondCost = bestCost; best = b; bestCost = cost }
            else if (cost < secondCost) { second = b; secondCost = cost }
        }
        if (best == null || second == null || secondCost - bestCost >= GROW_BAND) return box
        val pa = odds[letterOf[best]] ?: GROW_UNSEEN
        val pb = odds[letterOf[second]] ?: GROW_UNSEEN
        return if (secondCost - GROW_WEIGHT * pb < bestCost - GROW_WEIGHT * pa) second else if (bestCost <= secondCost) best else box
    }

    private fun boxAt(x: Float, y: Float): Box? {
        if (y < stripHeight) return null
        var best: Box? = null
        var bestDist = Float.MAX_VALUE
        for (b in boxes) {
            if (y < b.rect.top || y >= b.rect.bottom) continue
            val d = when {
                x < b.rect.left -> b.rect.left - x
                x > b.rect.right -> x - b.rect.right
                else -> 0f
            }
            if (d < bestDist) { bestDist = d; best = b }
        }
        if (best == null && boxes.isNotEmpty() && y >= boxes.last().rect.bottom) {
            return boxAt(x, boxes.last().rect.centerY())
        }
        return best
    }

    // ---------------------------------------------------------- accessibility

    /**
     * With TalkBack (touch exploration) the finger's moves arrive as hover events: the
     * keyboard says the key under the finger, and writes it when the finger lifts there
     * ("lift to type", as on other keyboards), on the keys and on the emoji, clipboard and
     * ⋯ pages alike. Lists scroll with two fingers, as TalkBack does everywhere.
     */
    private val a11y by lazy { context.getSystemService(android.view.accessibility.AccessibilityManager::class.java) }
    private var spoken: String? = null
    private var hoverX = 0f
    private var hoverY = 0f

    override fun dispatchHoverEvent(e: MotionEvent): Boolean {
        val am = a11y
        if (am == null || !am.isEnabled || !am.isTouchExplorationEnabled) return super.dispatchHoverEvent(e)
        val x = e.x
        val y = e.y - overlay
        when (e.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                hoverX = x; hoverY = y
                val what = describe(x, y)
                if (what != null && what != spoken) {
                    spoken = what
                    @Suppress("DEPRECATION") announceForAccessibility(what)
                    feedback(KeyType.SPACE, light = true)
                }
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                // Lifted on the keyboard: type. Slid off it (onto the app): nothing.
                val inside = e.x >= 0 && e.x <= width && e.y >= 0 && e.y <= height
                if (inside && spoken != null && describe(hoverX, hoverY) != null) tapAt(hoverX, hoverY)
                spoken = null
            }
        }
        return true
    }

    /** What is under (x, y), in words; null for nothing. */
    private fun describe(x: Float, y: Float): String? {
        if (y < 0) return null
        val r = context.resources
        if (y < stripHeight) {
            if (menuRect.contains(x, y)) return r.getString(app.alfaglyph.R.string.a11y_more)
            if (clipRect.contains(x, y)) return r.getString(app.alfaglyph.R.string.a11y_paste)
            if (editArrows && undoRect.contains(x, y)) return r.getString(app.alfaglyph.R.string.menu_undo)
            if (editArrows && redoRect.contains(x, y)) return r.getString(app.alfaglyph.R.string.menu_redo)
            return suggestionAt(x, y)
        }
        if (emojiShown) return emojiPanel?.describe(x, y)
        if (clipShown) return clipPanel?.describe(x, y)
        if (menuShown) return menuPanel?.describe(x, y)
        val box = boxAt(x, y) ?: return null
        val k = box.key
        return when (k.type) {
            KeyType.CHAR -> label(slideUnder(box, x, y) ?: k.text)
            KeyType.SPACE -> r.getString(app.alfaglyph.R.string.a11y_space)
            KeyType.DELETE -> r.getString(app.alfaglyph.R.string.a11y_delete)
            KeyType.SHIFT -> r.getString(when (shift) {
                ShiftState.LOCKED -> app.alfaglyph.R.string.a11y_shift_locked
                ShiftState.ONCE -> app.alfaglyph.R.string.a11y_shift_on
                else -> app.alfaglyph.R.string.a11y_shift
            })
            KeyType.ENTER -> r.getString(app.alfaglyph.R.string.a11y_enter)
            KeyType.SYMBOLS, KeyType.SYMBOLS2 -> r.getString(app.alfaglyph.R.string.a11y_symbols)
            KeyType.LETTERS -> r.getString(app.alfaglyph.R.string.a11y_letters)
            KeyType.EMOJI -> r.getString(app.alfaglyph.R.string.a11y_emoji)
            KeyType.GLOBE -> r.getString(app.alfaglyph.R.string.a11y_globe)
        }
    }

    /** A plain tap at (x, y), as if a finger touched and lifted there. */
    private fun tapAt(x: Float, y: Float) {
        val panel: ((MotionEvent, Float, Float) -> Unit)? = when {
            y < stripHeight -> null
            emojiShown -> emojiPanel?.let { it::onTouch }
            clipShown -> clipPanel?.let { it::onTouch }
            menuShown -> menuPanel?.let { it::onTouch }
            else -> null
        }
        if (panel != null) {
            // The page's own touch handling, as for a finger that touched and lifted.
            val now = android.os.SystemClock.uptimeMillis()
            for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val e = MotionEvent.obtain(now, now, action, x, y + overlay, 0)
                panel(e, x, y)
                e.recycle()
            }
            return
        }
        // On a key with slides, a small letter where the finger is: write that one.
        boxAt(x, y)?.let { b -> slideUnder(b, x, y)?.let { lastTapX = Float.NaN; commitText(it); invalidate(); return } }
        down(A11Y_POINTER, x, y)
        find(A11Y_POINTER)?.let { up(it, x, y) }
    }

    /**
     * For TalkBack: on a key with slides, the small letter drawn nearest the finger, when
     * the finger is off the middle of the key; null in the middle (the key's own letter).
     */
    private fun slideUnder(box: Box, x: Float, y: Float): String? {
        val k = box.key
        if (k.type != KeyType.CHAR || k.slides.isEmpty()) return null
        val r = box.rect
        val dx = (x - r.centerX()) / (r.width() * 0.34f)
        val dy = (y - r.centerY()) / (r.height() * 0.3f)
        if (hypot(dx, dy) < 0.55f) return null
        val angle = Math.toDegrees(kotlin.math.atan2(-dy.toDouble(), dx.toDouble()))
        val sector = ((angle + 360 + 22.5) % 360 / 45).toInt()
        return k.slides.getOrNull(intArrayOf(4, 2, 1, 0, 3, 5, 6, 7)[sector])
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val panel = emojiPanel
        if (emojiShown && panel != null) {
            // One finger on the emoji page; the strip above still works.
            val y = e.y - overlay
            if (e.actionMasked == MotionEvent.ACTION_DOWN && y < stripHeight) { down(e.getPointerId(0), e.x, y); return true }
            if (e.pointerCount == 1 || e.actionMasked == MotionEvent.ACTION_CANCEL) panel.onTouch(e, e.x, y)
            return true
        }
        val clip = clipPanel
        if (clipShown && clip != null) {
            val y = e.y - overlay
            if (e.actionMasked == MotionEvent.ACTION_DOWN && y < stripHeight) { down(e.getPointerId(0), e.x, y); return true }
            if (y < 0 && e.actionMasked == MotionEvent.ACTION_DOWN) return true
            if (e.pointerCount == 1 || e.actionMasked == MotionEvent.ACTION_CANCEL) clip.onTouch(e, e.x, y)
            return true
        }
        val menu = menuPanel
        if (menuShown && menu != null) {
            val y = e.y - overlay
            if (e.actionMasked == MotionEvent.ACTION_DOWN && y < stripHeight) { down(e.getPointerId(0), e.x, y); return true }
            if (y < 0 && e.actionMasked == MotionEvent.ACTION_DOWN) return true
            if (e.pointerCount == 1 || e.actionMasked == MotionEvent.ACTION_CANCEL) menu.onTouch(e, e.x, y)
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                down(e.getPointerId(i), e.getX(i), e.getY(i) - overlay)
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) {
                val t = find(e.getPointerId(i)) ?: continue
                if (t.mode == Mode.SWIPE) {
                    // Every point the screen reported, not only the last: the path's shape matters.
                    for (h in 0 until e.historySize) {
                        t.path += app.alfaglyph.dict.SwipeDecoder.Point(e.getHistoricalX(i, h), e.getHistoricalY(i, h) - overlay)
                    }
                }
                move(t, e.getX(i), e.getY(i) - overlay)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                find(e.getPointerId(i))?.let { up(it, e.getX(i), e.getY(i) - overlay) }
            }
            MotionEvent.ACTION_CANCEL -> cancelTouches()
        }
        return true
    }

    private fun find(id: Int): Touch? = touches.firstOrNull { it.id == id }

    private fun down(id: Int, x: Float, y: Float) {
        if (y < 0) return // the clear band above the keyboard
        if (y < stripHeight) {
            if (menuRect.contains(x, y)) { feedback(KeyType.SHIFT); showMenu(!menuShown); return }
            if (clipRect.contains(x, y)) { feedback(KeyType.SHIFT); showClipboard(!clipShown); return }
            if (editArrows && undoRect.contains(x, y)) { feedback(KeyType.SHIFT); listener.onUndo(); return }
            if (editArrows && redoRect.contains(x, y)) { feedback(KeyType.SHIFT); listener.onRedo(); return }
            suggestionAt(x, y)?.let { feedback(KeyType.CHAR); listener.onSuggestion(it) }
            return
        }
        if (side != 0) {
            if (swapRect.contains(x, y)) { feedback(KeyType.SHIFT); listener.onOneHand(-side); return }
            if (fullRect.contains(x, y)) { feedback(KeyType.SHIFT); listener.onOneHand(0); return }
            if (x >= swapRect.left && x <= swapRect.right) return // the rest of the free column
        }
        // Rollover: a new finger completes the keys still held by other fingers.
        for (other in touches) if (other.mode == Mode.NORMAL && other.box?.key?.type == KeyType.CHAR) {
            lastTapX = other.downX; lastTapY = other.downY
            fire(other.box!!.key); other.mode = Mode.DONE
        }
        val box = grow(boxAt(x, y) ?: return, x, y)
        val t = Touch().apply { this.id = id; this.box = box; downX = x; downY = y; lastCursorX = x; lastCursorY = y; lastMoveX = x }
        // ?123 from the letters shows the symbols at once: slide to one and let go to write it
        // and come back to the letters; a plain tap stays on the symbols as before.
        if (box.key.type == KeyType.SYMBOLS && pageName == Layout.LETTERS && touches.isEmpty()) {
            feedback(box.key.type)
            setPage(Layout.SYMBOLS) // clears the touches
            t.mode = Mode.SYMBOL
            touches += t
            return
        }
        touches += t
        feedback(box.key.type)
        handler.removeCallbacks(longPress)
        longPressTouch = t
        when (box.key.type) {
            KeyType.CHAR -> {
                handler.removeCallbacks(hidePreview)
                preview = box
                if (box.key.longPress.isNotEmpty()) handler.postDelayed(longPress, LONG_PRESS_MS)
            }
            KeyType.SPACE, KeyType.GLOBE -> handler.postDelayed(longPress, LONG_PRESS_MS * 2)
            KeyType.DELETE -> {
                // Nothing goes yet: the finger may slide to select words. A tap deletes when it
                // lifts; held, delete repeats after a moment, slowly then faster.
                deleteTouch = t
                deleteRepeated = false
                deleteDelay = 110L
                handler.postDelayed(deleteRepeat, DELETE_REPEAT_MS)
            }
            KeyType.SHIFT -> {
                val now = System.currentTimeMillis()
                shift = when {
                    shift == ShiftState.LOCKED -> ShiftState.OFF
                    shift == ShiftState.ONCE && now - lastShiftTap < DOUBLE_TAP_MS -> ShiftState.LOCKED
                    shift == ShiftState.ONCE -> ShiftState.OFF
                    else -> ShiftState.ONCE
                }
                lastShiftTap = now
                shiftHeld = t
                shiftUsedWhileHeld = false
            }
            else -> {}
        }
        invalidate()
    }

    private fun move(t: Touch, x: Float, y: Float) {
        val box = t.box ?: return
        when (t.mode) {
            Mode.POPUP -> {
                val idx = if (popupLayouts) {
                    // Below the list (still on the space bar) keeps the language in use.
                    if (y > popupRect.bottom + rowHeight * 0.3f) currentLayout
                    else {
                        val col = ((x - popupRect.left) / popupCell).toInt().coerceIn(0, popupCols - 1)
                        // The finger hides the point it touches: aim a little above it.
                        val row = ((y - popupRowH * 0.3f - popupRect.top) / popupRowH).toInt().coerceIn(0, (popupOptions.size - 1) / popupCols)
                        (row * popupCols + col).coerceAtMost(popupOptions.size - 1)
                    }
                } else ((x - popupRect.left) / popupCell).toInt().coerceIn(0, popupOptions.size - 1)
                if (idx != t.popupIndex) { t.popupIndex = idx; invalidate(); feedback(KeyType.SPACE, light = true) }
            }
            Mode.NORMAL -> if (box.key.type == KeyType.CHAR && box.key.slides.isNotEmpty() &&
                hypot(x - t.downX, y - t.downY) > min(box.rect.width(), box.rect.height()) * SLIDE_START) {
                // A key with slides: the direction picks what it types.
                t.mode = Mode.SLIDE
                handler.removeCallbacks(longPress)
                if (longPressTouch === t) longPressTouch = null
                t.popupIndex = -2
                slideTo(t, x, y)
            } else if (box.key.type == KeyType.CHAR && canSwipe(t) &&
                hypot(x - t.downX, y - t.downY) > keyMap.keyWidth * SWIPE_START) {
                // Sliding away from a letter: a word is being swiped.
                t.mode = Mode.SWIPE
                handler.removeCallbacks(longPress)
                if (longPressTouch === t) longPressTouch = null
                preview = null
                t.path.clear()
                t.path += app.alfaglyph.dict.SwipeDecoder.Point(t.downX, t.downY)
                t.path += app.alfaglyph.dict.SwipeDecoder.Point(x, y)
                swipeTouch = t
                invalidate()
            } else if (box.key.type == KeyType.SPACE && (abs(x - t.downX) > 4f * mm || abs(y - t.downY) > rowHeight * 0.35f)) {
                t.mode = Mode.CURSOR
                handler.removeCallbacks(longPress)
                t.lastCursorX = x; t.lastCursorY = y; t.lastMoveX = x
            } else if (box.key.type == KeyType.DELETE && t.downX - x > keyMap.keyWidth * 0.6f) {
                // Sliding left from delete: select words to delete when the finger lifts.
                t.mode = Mode.DELETE_SELECT
                handler.removeCallbacks(deleteRepeat); deleteTouch = null
                handler.removeCallbacks(longPress)
                t.words = 0
            }
            Mode.CURSOR -> {
                // Faster finger, longer jumps: a quick slide crosses a line, a slow one picks a letter.
                val fast = abs(x - t.lastMoveX) > 3f * mm
                t.lastMoveX = x
                val step = if (fast) 1.25f * mm else 2.5f * mm
                val steps = ((x - t.lastCursorX) / step).toInt()
                val select = shiftHeld != null
                if (steps != 0) {
                    listener.onCursor(steps, select)
                    t.lastCursorX += steps * step
                    feedback(KeyType.SPACE, light = true)
                }
                // Up and down: one line per half row of keys.
                val lineStep = rowHeight * 0.45f
                val lines = ((y - t.lastCursorY) / lineStep).toInt()
                if (lines != 0) {
                    listener.onCursorLine(lines, select)
                    t.lastCursorY += lines * lineStep
                    feedback(KeyType.SPACE, light = true)
                }
            }
            Mode.DELETE_SELECT -> {
                val words = max(0, ((t.downX - x) / (keyMap.keyWidth * 0.6f)).toInt())
                if (words != t.words) {
                    t.words = words
                    listener.onDeleteSelect(words)
                    feedback(KeyType.SPACE, light = true)
                }
            }
            Mode.SYMBOL -> {
                val over = boxAt(x, y)
                val p = if (over?.key?.type == KeyType.CHAR) over else null
                // A light tick at each new symbol: the finger feels the keys go by.
                if (p !== preview) { preview = p; invalidate(); if (p != null) feedback(KeyType.SPACE, light = true) }
            }
            Mode.SWIPE -> {
                t.path += app.alfaglyph.dict.SwipeDecoder.Point(x, y)
                invalidate()
            }
            Mode.SLIDE -> slideTo(t, x, y)
            Mode.DONE -> {}
        }
    }

    /** Which of the eight directions the finger went from where it touched the key. */
    private fun direction(t: Touch, x: Float, y: Float): Int {
        val box = t.box ?: return -1
        if (hypot(x - t.downX, y - t.downY) < min(box.rect.width(), box.rect.height()) * SLIDE_START) return -1
        // Sectors of 45° around right, counter-clockwise; screen y grows downwards.
        val angle = Math.toDegrees(kotlin.math.atan2((t.downY - y).toDouble(), (x - t.downX).toDouble()))
        val sector = ((angle + 360 + 22.5) % 360 / 45).toInt() // 0 right, 1 up-right, 2 up, ...
        // Order of Key.slides: up-left, up, up-right, left, right, down-left, down, down-right.
        return intArrayOf(4, 2, 1, 0, 3, 5, 6, 7)[sector]
    }

    /** What the slide types now; shown above the key while the finger is down. */
    private var slideText: String? = null

    private fun slideTo(t: Touch, x: Float, y: Float) {
        val box = t.box ?: return
        val dir = direction(t, x, y)
        if (dir == t.popupIndex) return
        t.popupIndex = dir
        val text = box.key.slides.getOrNull(dir)
        slideText = text
        preview = if (text != null) box else null
        if (text != null) feedback(KeyType.SPACE, light = true)
        invalidate()
    }

    /** A swipe starts only on the letters, with one finger, when swipe is on. */
    private fun canSwipe(t: Touch) = options.swipe && pageName == Layout.LETTERS && page?.slides != true && touches.size == 1 && touches[0] === t

    /** The touch drawing a swipe trail, if any. */
    private var swipeTouch: Touch? = null

    private fun up(t: Touch, x: Float, y: Float) {
        touches.remove(t)
        val box = t.box
        if (longPressTouch === t) { handler.removeCallbacks(longPress); longPressTouch = null }
        if (deleteTouch === t) { handler.removeCallbacks(deleteRepeat); deleteTouch = null }
        when (t.mode) {
            Mode.POPUP -> {
                lastTapX = Float.NaN // a choice from the popup: no tap position for the decoder
                if (popupLayouts) {
                    // The last choice is the keyboard symbol: the system's list of keyboards.
                    if (popupOptions.getOrNull(t.popupIndex) == KEYBOARDS) listener.onKeyboardPicker()
                    else if (t.popupIndex != currentLayout) listener.onLanguage(t.popupIndex)
                } else popupOptions.getOrNull(t.popupIndex)?.let { commitText(it) }
                popupTouch = null
                popupLayouts = false
            }
            Mode.NORMAL -> if (box != null) when (box.key.type) {
                KeyType.SHIFT -> {
                    if (shiftUsedWhileHeld) shift = ShiftState.OFF
                    shiftHeld = null
                }
                KeyType.DELETE -> if (!deleteRepeated) listener.onDelete()
                else -> { lastTapX = if (page?.slides == true) Float.NaN else t.downX; lastTapY = t.downY; fire(box.key) }
            }
            Mode.SWIPE -> {
                swipeTouch = null
                val caps = when (shift) { ShiftState.LOCKED -> 2; ShiftState.ONCE -> 1; else -> 0 }
                if (shift == ShiftState.ONCE) shift = ShiftState.OFF
                listener.onSwipe(ArrayList(t.path), caps)
            }
            Mode.SYMBOL -> {
                // Slid onto a symbol: write it, back to the letters. Let go near ?123: stay on the symbols.
                val over = boxAt(x, y)
                preview = null
                if (hypot(x - t.downX, y - t.downY) > keyMap.keyWidth * 0.5f && over != null) {
                    if (over.key.type == KeyType.CHAR) {
                        lastTapX = Float.NaN
                        commitText(over.key.text)
                        setPage(Layout.LETTERS)
                    } else if (over.key.type != KeyType.SYMBOLS && over.key.type != KeyType.LETTERS) {
                        fire(over.key); setPage(Layout.LETTERS)
                    }
                }
            }
            Mode.DELETE_SELECT -> listener.onDeleteSelectEnd()
            Mode.SLIDE -> {
                val text = box?.key?.slides?.getOrNull(direction(t, x, y))
                slideText = null
                preview = null
                if (text != null) { lastTapX = Float.NaN; commitText(text) }
            }
            Mode.CURSOR, Mode.DONE -> {}
        }
        if (box?.key?.type == KeyType.SHIFT) shiftHeld = null
        if (preview === box) handler.postDelayed(hidePreview, 60L)
        invalidate()
    }

    private fun onLongPress(t: Touch) {
        val box = t.box ?: return
        if (t.mode != Mode.NORMAL) return
        when (box.key.type) {
            KeyType.SPACE -> if (layoutNames.size > 1) {
                // Pick a language on the space bar; the keyboard symbol opens the system's list.
                // A list above the space bar, one keyboard per row, in columns when it is long;
                // slide up to one and let go. Letting go on the space bar changes nothing.
                popupOptions = layoutNames + KEYBOARDS
                popupLayouts = true
                textPaint.textSize = rowHeight * 0.32f * theme.textScale
                val widest = layoutNames.maxOf { textPaint.measureText(it) }
                popupRowH = rowHeight * 0.78f
                val room = box.rect.top - rowHeight * 0.1f + overlay
                val perColumn = max(1, (room / popupRowH).toInt())
                popupCols = min(4, (popupOptions.size + perColumn - 1) / perColumn)
                val rows = (popupOptions.size + popupCols - 1) / popupCols
                val cell = min(max(rowHeight * 2.4f, widest * 1.3f), width * 0.96f / popupCols)
                popupCell = cell
                val w = cell * popupCols
                val h = min(rows * popupRowH, room)
                popupRowH = h / rows
                val left = (t.downX - w / 2).coerceIn(width * 0.02f, width * 0.98f - w)
                val bottom = box.rect.top - rowHeight * 0.1f
                popupRect.set(left, bottom - h, left + w, bottom)
                t.mode = Mode.POPUP
                t.popupIndex = currentLayout
                popupTouch = t
                feedback(KeyType.SHIFT, light = true)
            } else { t.mode = Mode.DONE; listener.onKeyboardPicker() }
            KeyType.CHAR -> {
                popupLayouts = false
                popupOptions = box.key.longPress
                val cell = min(box.rect.width(), width.toFloat() / popupOptions.size)
                popupCell = cell
                popupCols = popupOptions.size
                popupRowH = rowHeight * 0.95f
                val w = cell * popupOptions.size
                val left = (box.rect.centerX() - cell / 2).coerceIn(0f, width - w)
                val h = rowHeight * 0.95f
                val top = max(-overlay, box.rect.top - h - rowHeight * 0.05f)
                popupRect.set(left, top, left + w, top + h)
                t.mode = Mode.POPUP
                t.popupIndex = 0
                popupTouch = t
                preview = null
                feedback(KeyType.SHIFT, light = true)
            }
            KeyType.GLOBE -> { t.mode = Mode.DONE; listener.onKeyboardPicker() }
            else -> {}
        }
        invalidate()
    }

    private fun fire(key: Key) {
        when (key.type) {
            KeyType.CHAR -> commitText(key.text)
            KeyType.SPACE -> listener.onSpace()
            KeyType.ENTER -> listener.onEnter()
            KeyType.GLOBE -> listener.onNextKeyboard()
            KeyType.SYMBOLS -> setPage(Layout.SYMBOLS)
            KeyType.SYMBOLS2 -> setPage(Layout.SYMBOLS2)
            KeyType.LETTERS -> setPage(Layout.LETTERS)
            KeyType.EMOJI -> showEmoji(true)
            KeyType.SHIFT, KeyType.DELETE -> {}
        }
    }

    private fun commitText(text: String) {
        listener.onText(label(text))
        if (shiftHeld != null) shiftUsedWhileHeld = true
        else if (shift == ShiftState.ONCE) { shift = ShiftState.OFF; invalidate() }
    }

    private fun cancelTouches() {
        touches.clear()
        handler.removeCallbacks(longPress)
        handler.removeCallbacks(deleteRepeat)
        longPressTouch = null; deleteTouch = null; popupTouch = null; preview = null; shiftHeld = null
        swipeTouch = null
        invalidate()
    }

    private val vibrator: android.os.Vibrator? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? android.os.VibratorManager)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
    }

    /**
     * A short tap of [strength] (1-100): stronger means both harder and a little longer,
     * so it is felt also on motors that cannot change their strength.
     */
    /** Vibration is a call to the system service: made off the drawing thread, so a finger moving fast is not held up. */
    private val buzzer by lazy { java.util.concurrent.Executors.newSingleThreadExecutor() }

    fun vibrate(strength: Float) {
        buzzer.execute { vibrateNow(strength) }
    }

    private fun vibrateNow(strength: Float) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val s = strength.coerceIn(1f, 100f) / 100f
        val ms = (6 + 24 * s).toLong()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val amp = if (v.hasAmplitudeControl()) (20 + 235 * s).toInt().coerceIn(1, 255) else android.os.VibrationEffect.DEFAULT_AMPLITUDE
            v.vibrate(android.os.VibrationEffect.createOneShot(ms, amp))
        } else @Suppress("DEPRECATION") v.vibrate(ms)
    }

    private fun feedback(type: KeyType, light: Boolean = false) {
        if (options.vibration) vibrate(options.vibrationStrength * (if (light) 0.5f else 1f))
        if (options.sound && !light) {
            val fx = when (type) {
                KeyType.DELETE -> AudioManager.FX_KEYPRESS_DELETE
                KeyType.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR
                KeyType.ENTER -> AudioManager.FX_KEYPRESS_RETURN
                else -> AudioManager.FX_KEYPRESS_STANDARD
            }
            audio?.playSoundEffect(fx, -1f)
        }
    }

    private fun blend(a: Int, b: Int, f: Float): Int {
        fun ch(x: Int, y: Int) = (x + (y - x) * f).toInt()
        return (0xFF shl 24) or
            (ch(a shr 16 and 0xFF, b shr 16 and 0xFF) shl 16) or
            (ch(a shr 8 and 0xFF, b shr 8 and 0xFF) shl 8) or
            ch(a and 0xFF, b and 0xFF)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancelTouches()
    }

    companion object {
        /** Stands for the globe cell in the language choices. */
        private const val KEYBOARDS = "\u0000keyboards"
        /** How far the finger must slide from a letter, in key widths, before it is a swipe. */
        private const val SWIPE_START = 0.6f
        /** Keys that grow: taps this close to a border (nats) are decided by the next letter's odds, with this weight. */
        private const val GROW_BAND = 1.0f
        private const val GROW_WEIGHT = 0.5f
        private const val GROW_UNSEEN = -12f
        /** Held delete starts repeating after this long. */
        /** Pointer id for taps made from TalkBack's hover events. */
        private const val A11Y_POINTER = 9999
        /** A slide on a key with slides starts this far from the touch, in key sizes. */
        private const val SLIDE_START = 0.22f
        private const val DELETE_REPEAT_MS = 550L
        private const val LONG_PRESS_MS = 300L
        private const val DOUBLE_TAP_MS = 350L
    }
}
