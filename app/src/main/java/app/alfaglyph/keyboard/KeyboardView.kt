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
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import app.alfaglyph.keyboard.Icons.Enter
import app.alfaglyph.keyboard.Icons.ShiftState
import app.alfaglyph.layout.Key
import app.alfaglyph.layout.KeyType
import app.alfaglyph.layout.Layout
import app.alfaglyph.layout.Page
import app.alfaglyph.theme.Theme
import app.alfaglyph.theme.ThemeImages
import java.util.Locale
import kotlin.math.abs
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
        fun onCursor(steps: Int)
        fun onNextKeyboard()
        fun onKeyboardPicker()
        fun onSettings()
    }

    class Options(
        val heightPercent: Int = 100,
        val vibration: Boolean = true,
        val sound: Boolean = false,
        val hints: Boolean = true,
    )

    private class Box(val key: Key, val rect: RectF)

    private enum class Mode { NORMAL, POPUP, CURSOR, DONE }

    private class Touch {
        var id = -1
        var box: Box? = null
        var downX = 0f
        var lastCursorX = 0f
        var mode = Mode.NORMAL
        var popupIndex = 0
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
    private var stripHeight = 0f
    private var navInset = 0
    private val settingsRect = RectF()

    // --- touches, preview, popup ---
    private val touches = ArrayList<Touch>()
    private var preview: Box? = null
    private val popupRect = RectF()
    private var popupOptions: List<String> = emptyList()
    private var popupTouch: Touch? = null
    private var popupCell = 0f
    private val handler = Handler(Looper.getMainLooper())
    private var longPressTouch: Touch? = null
    private val longPress = Runnable { longPressTouch?.let { onLongPress(it) } }
    private var deleteTouch: Touch? = null
    private var deleteDelay = 0L
    private val deleteRepeat = object : Runnable {
        override fun run() {
            if (deleteTouch == null) return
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

    /** Height of the clear band above the keyboard, in pixels. */
    var overlay = 0f
        private set

    fun configure(layout: Layout, theme: Theme, options: Options) {
        this.layout = layout
        this.theme = theme
        textPaint.typeface = theme.typeface
        this.options = options
        locale = layout.languages.firstOrNull()?.let { Locale.forLanguageTag(it) } ?: Locale.getDefault()
        spaceLabel = layout.languages.joinToString(" · ") { it.uppercase(Locale.ROOT) }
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

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        rowHeight = computeRowHeight()
        stripHeight = (rowHeight * 0.8f).coerceIn(5.5f * mm, 9f * mm)
        val rows = page?.rows?.size ?: 4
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
        val padX = 0.8f * mm
        val avail = width - 2 * padX
        val rows = p.rows.map { row -> row.filter { it.type != KeyType.GLOBE || showGlobe } }
        val maxUnits = rows.maxOf { row -> row.sumOf { it.width.toDouble() }.toFloat() }
        // Split keyboard on wide screens (tablets, open foldables in landscape).
        val split = resources.configuration.smallestScreenWidthDp >= 600 && width / mm > 150f
        val unit = if (split) min(avail / maxUnits, 9.5f * mm * 1.15f) else avail / maxUnits
        val gap = avail - unit * maxUnits
        var y = stripHeight
        for (row in rows) {
            val units = row.sumOf { it.width.toDouble() }.toFloat()
            // A row without its globe key stretches the space bar instead of shrinking.
            val missing = maxUnits - units
            val spaceBonus = if (missing > 0 && row.any { it.type == KeyType.SPACE } && p.rows.any { r -> r.any { it.type == KeyType.GLOBE } }) missing else 0f
            var u = (missing - spaceBonus) / 2f
            for (key in row) {
                val w = key.width + if (key.type == KeyType.SPACE) spaceBonus else 0f
                var left = padX + u * unit
                var right = padX + (u + w) * unit
                if (split && gap > 0) {
                    val mid = maxUnits / 2f
                    when {
                        w >= 3f && u < mid && u + w > mid -> right += gap
                        u + w / 2f >= mid -> { left += gap; right += gap }
                    }
                }
                boxes += Box(key, RectF(left, y, right, y + rowHeight))
                u += w
            }
            y += rowHeight
        }
        val s = stripHeight
        settingsRect.set(width - padX - s * 1.2f, 0f, width - padX, s)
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
        Icons.settings(canvas, paint, settingsRect.centerX(), settingsRect.centerY(), stripHeight * 0.55f, t.stripText)

        val gap = t.gapDp * dp
        val radius = t.radiusDp * dp
        for (box in boxes) drawKey(canvas, box, gap, radius)
        canvas.restore()
        // Bubble and long-press choices may rise into the clear band.
        canvas.save()
        canvas.translate(0f, overlay)
        preview?.let { drawPreview(canvas, it, radius) }
        if (popupTouch != null) drawPopup(canvas, radius)
        canvas.restore()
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
            return
        }
        val (normal, down) = when (key.type) {
            KeyType.CHAR, KeyType.SPACE -> img.key to img.keyPressed
            KeyType.ENTER -> (img.action ?: img.special) to (img.actionPressed ?: img.specialPressed)
            else -> (img.special ?: img.key) to (img.specialPressed ?: img.keyPressed)
        }
        if (normal != null) {
            when {
                pressed && down != null -> ThemeImages.drawSlice(canvas, down, tmp, dp, smooth = img.smooth)
                pressed -> ThemeImages.drawSlice(canvas, normal, tmp, dp, ThemeImages.pressedTint(ink), img.smooth)
                else -> ThemeImages.drawSlice(canvas, normal, tmp, dp, smooth = img.smooth)
            }
        } else {
            val shape = t.shape
            if (t.shadow != 0) {
                paint.style = Paint.Style.FILL; paint.color = t.shadow
                tmp.offset(0f, dp); shape.draw(canvas, tmp, radius, paint, dp); tmp.offset(0f, -dp)
            }
            paint.style = Paint.Style.FILL
            paint.color = if (pressed) (if (key.type == KeyType.ENTER) blend(t.action, t.actionText, 0.25f) else t.keyPressed) else fill
            shape.draw(canvas, tmp, radius, paint, dp, full = pressed)
            if (t.border != 0) {
                paint.style = Paint.Style.STROKE; paint.strokeWidth = dp; paint.color = t.border
                shape.draw(canvas, tmp, radius, paint, dp)
            }
        }
        val cx = tmp.centerX(); val cy = tmp.centerY()
        val icon = min(tmp.height(), tmp.width()) * 0.42f
        when (key.type) {
            KeyType.CHAR -> {
                val label = shown(key.text)
                textPaint.color = ink
                textPaint.textSize = rowHeight * (if (label.length > 1) 0.32f else 0.42f) * t.textScale
                canvas.drawText(label, cx, cy - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
                val hint = key.longPress.firstOrNull()
                if (options.hints && hint != null && hint.length == 1 && hint[0].isDigit()) {
                    textPaint.color = t.keyHint
                    textPaint.textSize = rowHeight * 0.2f * t.textScale
                    canvas.drawText(hint, tmp.right - tmp.width() * 0.2f, tmp.top + textPaint.textSize * 1.1f, textPaint)
                }
            }
            KeyType.SPACE -> {
                textPaint.color = t.keyHint
                textPaint.textSize = rowHeight * 0.24f * t.textScale
                canvas.drawText(spaceLabel, cx, cy - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
            }
            KeyType.SHIFT -> Icons.shift(canvas, paint, cx, cy, icon, ink, shift)
            KeyType.DELETE -> Icons.delete(canvas, paint, cx, cy, icon, ink)
            KeyType.ENTER -> Icons.enter(canvas, paint, cx, cy, icon, ink, enter)
            KeyType.GLOBE -> Icons.globe(canvas, paint, cx, cy, icon, ink)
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
            KeyType.SYMBOLS -> single["symbols"]
            KeyType.SYMBOLS2 -> single["symbols2"]
            KeyType.LETTERS -> single["letters"]
        }
    }

    /** What a key shows: as typed, or in capitals if the theme says so. */
    private fun shown(text: String): String =
        if (theme.upperLabels) text.uppercase(locale) else label(text)

    private fun label(text: String): String =
        if (shift != ShiftState.OFF && pageName == Layout.LETTERS) text.uppercase(locale) else text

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
        canvas.drawText(shown(box.key.text), tmp.centerX(), tmp.centerY() - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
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
            val left = popupRect.left + i * popupCell
            if (i == selected) {
                paint.style = Paint.Style.FILL; paint.color = t.popupSelected
                tmp.set(left + dp * 2, popupRect.top + dp * 2, left + popupCell - dp * 2, popupRect.bottom - dp * 2)
                canvas.drawRoundRect(tmp, radius, radius, paint)
            }
            textPaint.color = if (i == selected) t.popupSelectedText else t.popupText
            canvas.drawText(shown(option), left + popupCell / 2, popupRect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
        }
    }

    // --------------------------------------------------------------- touches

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

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                down(e.getPointerId(i), e.getX(i), e.getY(i) - overlay)
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) {
                val t = find(e.getPointerId(i)) ?: continue
                move(t, e.getX(i))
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
            if (settingsRect.contains(x, y)) { feedback(KeyType.SHIFT); listener.onSettings() }
            return
        }
        // Rollover: a new finger completes the keys still held by other fingers.
        for (other in touches) if (other.mode == Mode.NORMAL && other.box?.key?.type == KeyType.CHAR) {
            fire(other.box!!.key); other.mode = Mode.DONE
        }
        val box = boxAt(x, y) ?: return
        val t = Touch().apply { this.id = id; this.box = box; downX = x; lastCursorX = x }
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
                listener.onDelete()
                deleteTouch = t
                deleteDelay = 90L
                handler.postDelayed(deleteRepeat, 400L)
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

    private fun move(t: Touch, x: Float) {
        val box = t.box ?: return
        when (t.mode) {
            Mode.POPUP -> {
                val idx = ((x - popupRect.left) / popupCell).toInt().coerceIn(0, popupOptions.size - 1)
                if (idx != t.popupIndex) { t.popupIndex = idx; invalidate() }
            }
            Mode.NORMAL -> if (box.key.type == KeyType.SPACE && abs(x - t.downX) > 4f * mm) {
                t.mode = Mode.CURSOR
                handler.removeCallbacks(longPress)
                t.lastCursorX = x
            }
            Mode.CURSOR -> {
                val step = 2.5f * mm
                val steps = ((x - t.lastCursorX) / step).toInt()
                if (steps != 0) {
                    listener.onCursor(steps)
                    t.lastCursorX += steps * step
                    feedback(KeyType.SPACE, light = true)
                }
            }
            Mode.DONE -> {}
        }
    }

    private fun up(t: Touch, x: Float, y: Float) {
        touches.remove(t)
        val box = t.box
        if (longPressTouch === t) { handler.removeCallbacks(longPress); longPressTouch = null }
        if (deleteTouch === t) { handler.removeCallbacks(deleteRepeat); deleteTouch = null }
        when (t.mode) {
            Mode.POPUP -> {
                popupOptions.getOrNull(t.popupIndex)?.let { commitText(it) }
                popupTouch = null
            }
            Mode.NORMAL -> if (box != null) when (box.key.type) {
                KeyType.SHIFT -> {
                    if (shiftUsedWhileHeld) shift = ShiftState.OFF
                    shiftHeld = null
                }
                KeyType.DELETE -> {}
                else -> fire(box.key)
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
            KeyType.CHAR -> {
                popupOptions = box.key.longPress
                val cell = min(box.rect.width(), width.toFloat() / popupOptions.size)
                popupCell = cell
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
            KeyType.SPACE, KeyType.GLOBE -> { t.mode = Mode.DONE; listener.onKeyboardPicker() }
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
        invalidate()
    }

    private fun feedback(type: KeyType, light: Boolean = false) {
        if (options.vibration) {
            val constant = if (light && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1)
                HapticFeedbackConstants.TEXT_HANDLE_MOVE else HapticFeedbackConstants.KEYBOARD_TAP
            @Suppress("DEPRECATION")
            performHapticFeedback(constant, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING)
        }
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
        private const val LONG_PRESS_MS = 300L
        private const val DOUBLE_TAP_MS = 350L
    }
}
