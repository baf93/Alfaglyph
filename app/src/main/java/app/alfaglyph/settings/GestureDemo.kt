package app.alfaglyph.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import app.alfaglyph.keyboard.Icons
import app.alfaglyph.layout.Key
import app.alfaglyph.layout.KeyType
import app.alfaglyph.layout.Layout
import app.alfaglyph.layout.Page
import app.alfaglyph.theme.Theme
import kotlin.math.hypot

/**
 * A small copy of the user's keyboard (their layout, theme and accent colour), with a line of
 * text above it, where a drawn finger does [gesture] again and again: the Gestures page shows
 * what each gesture is with it. It is drawn, not a recording, so it is always the keyboard
 * the user has, in any script. It moves only while it is on screen.
 */
@SuppressLint("ViewConstructor")
class GestureDemo(
    context: Context,
    private val theme: Theme,
    private val layout: Layout,
    /** The names of the user's layouts, for the list on the space bar. */
    private val layoutNames: List<String>,
    private val gesture: Gesture,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val dp = resources.displayMetrics.density
    private val start = SystemClock.uptimeMillis()

    private class K(val key: Key, val rect: RectF)

    private val letters = layout.page(Layout.LETTERS)
    private val symbolsPage = layout.page(Layout.SYMBOLS)
    private val units = maxOf(letters.maxUnits, symbolsPage.maxUnits, 1f)
    private val letterKeys = ArrayList<K>()
    private val symbolKeys = ArrayList<K>()
    private var keys = letterKeys
    private var textBand = 0f
    private var keyH = 0f

    /** The letters of the layout in reading order, for the examples. */
    private val chars: List<Key> = letters.rows.flatten().filter { k ->
        // Letters that stand alone: not the vowel signs of Indic scripts, which need one before.
        k.type == KeyType.CHAR && k.text.isNotEmpty() && Character.getType(k.text[0]).let {
            it != Character.NON_SPACING_MARK.toInt() && it != Character.COMBINING_SPACING_MARK.toInt()
        } && k.text[0].isLetter()
    }
    /** Latin layouts show English words; the others words made of their own letters. */
    private val latinWords = "helloworldtk".all { c -> chars.any { it.text == c.toString() } }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val unit = w * 0.95f / units
        val h = w * 0.12f + letters.totalHeight * unit * 1.2f + w * 0.025f
        setMeasuredDimension(w, h.toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        letterKeys.clear(); symbolKeys.clear()
        textBand = w * 0.12f
        val pad = w * 0.025f
        val unit = (w - 2 * pad) / units
        keyH = (h - textBand - pad) / letters.totalHeight
        fun place(page: Page, into: ArrayList<K>) {
            var y = textBand
            page.rows.forEachIndexed { i, row ->
                val rowH = keyH * page.height(i) * letters.totalHeight / page.totalHeight
                var x = pad + (units - row.sumOf { it.width.toDouble() }.toFloat()) / 2f * unit
                for (k in row) { into += K(k, RectF(x, y, x + k.width * unit, y + rowH)); x += k.width * unit }
                y += rowH
            }
        }
        place(letters, letterKeys)
        place(symbolsPage, symbolKeys)
    }

    private fun of(type: KeyType) = letterKeys.firstOrNull { it.key.type == type }
    private fun center(k: K?, dx: Float = 0f, dy: Float = 0f) = k?.rect?.let { PointF(it.centerX() + dx * keyH, it.centerY() + dy * keyH) }

    /** The key with accents to show: the e if it has some, else the first that has. */
    private val accentKey: K? get() = letterKeys.firstOrNull { it.key.text == "e" && it.key.longPress.isNotEmpty() }
        ?: letterKeys.firstOrNull { it.key.type == KeyType.CHAR && it.key.longPress.isNotEmpty() }

    /** Three letters to swipe: where t, h and e are on QWERTY, so the same shape on every layout. */
    private val swipeKeys: List<K> get() {
        val rows = letterKeys.groupBy { it.rect.top }.toSortedMap().values.map { row -> row.filter { it.key in chars } }
        val picks = listOfNotNull(rows.getOrNull(0)?.getOrNull(4), rows.getOrNull(1)?.getOrNull(5), rows.getOrNull(0)?.getOrNull(2))
        return if (picks.size == 3) picks else letterKeys.filter { it.key in chars }.take(3)
    }

    private val symbolTarget: K? get() = symbolKeys.firstOrNull { it.key.text == "!" }
        ?: symbolKeys.filter { it.key.type == KeyType.CHAR }.let { it.getOrNull(it.size / 2) }

    /** The finger's way: points, how long it holds first, taps instead of a slide, a second finger. */
    private class Script(val points: List<PointF>, val hold: Long = 0L, val taps: Int = 0, val second: PointF? = null)

    private fun script(): Script {
        val space = of(KeyType.SPACE)?.rect
        fun along(from: Float, to: Float) = space?.let { listOf(PointF(it.left + it.width() * from, it.centerY()), PointF(it.left + it.width() * to, it.centerY())) }.orEmpty()
        return when (gesture) {
            Gesture.CURSOR -> Script(along(0.88f, 0.12f))
            Gesture.DELETE_WORDS -> Script(listOfNotNull(center(of(KeyType.DELETE)), center(of(KeyType.DELETE), dx = -2.4f)))
            Gesture.ACCENTS -> Script(listOfNotNull(center(accentKey), center(accentKey, dx = 0.8f, dy = -1.05f)), hold = 650L)
            Gesture.QUICK_SYMBOL -> Script(listOfNotNull(center(of(KeyType.SYMBOLS)), center(symbolTarget)))
            Gesture.CAPS_LOCK -> Script(listOfNotNull(center(of(KeyType.SHIFT))), taps = 2)
            Gesture.SWIPE -> Script(swipeKeys.mapNotNull { center(it) })
            Gesture.SELECT -> Script(along(0.88f, 0.35f), second = center(of(KeyType.SHIFT)))
            Gesture.LAYOUTS -> Script(listOfNotNull(center(of(KeyType.SPACE)), center(of(KeyType.SPACE), dy = -1.6f)), hold = 650L)
            Gesture.UNDO -> Script(listOfNotNull(center(of(KeyType.DELETE))), taps = 1)
            Gesture.PERIOD -> Script(listOfNotNull(center(of(KeyType.SPACE))), taps = 2)
            Gesture.MENU, Gesture.EMOJI_TONES, Gesture.CLIPBOARD -> Script(emptyList())
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (letterKeys.isEmpty()) return
        val t = theme
        val now = (SystemClock.uptimeMillis() - start) % CYCLE
        val s = script()
        // Where the finger is now, and how far along the gesture (0 to 1) it has come.
        var progress = 0f
        var alpha = 0f
        var finger: PointF? = null
        val trail = ArrayList<PointF>()
        var tapsDone = 0
        if (s.taps > 0 && s.points.isNotEmpty()) {
            val k = (now / TAP).toInt()
            tapsDone = ((k + 1) / 2).coerceAtMost(s.taps)
            if (k in 1..s.taps * 2) { finger = s.points[0]; alpha = if (k % 2 == 1) 1f else 0.4f }
            progress = if (k > s.taps * 2) 1f else 0f
        } else if (s.points.isNotEmpty()) {
            val move = MOVE_END - 250L - s.hold
            progress = ((now - 250L - s.hold).toFloat() / move).coerceIn(0f, 1f)
            alpha = when {
                now < 250L -> now / 250f
                now > MOVE_END -> 0f
                else -> 1f
            }
            var total = 0f
            for (i in 1 until s.points.size) total += hypot(s.points[i].x - s.points[i - 1].x, s.points[i].y - s.points[i - 1].y)
            var left = total * progress
            var cur = s.points[0]
            trail += cur
            for (i in 1 until s.points.size) {
                val seg = hypot(s.points[i].x - s.points[i - 1].x, s.points[i].y - s.points[i - 1].y)
                if (left >= seg) { left -= seg; cur = s.points[i]; trail += cur; continue }
                val f = if (seg > 0f) left / seg else 0f
                cur = PointF(s.points[i - 1].x + (s.points[i].x - s.points[i - 1].x) * f, s.points[i - 1].y + (s.points[i].y - s.points[i - 1].y) * f)
                trail += cur
                break
            }
            finger = cur
        }
        val lifted = now > MOVE_END || (s.taps > 0 && progress >= 1f)
        val holding = s.hold > 0 && now in (250L + s.hold / 2)..MOVE_END
        val capsOn = gesture == Gesture.CAPS_LOCK && tapsDone >= 2 && now < CYCLE - 200L
        // While the finger is on ?123 the symbols show, as on the keyboard.
        keys = if (gesture == Gesture.QUICK_SYMBOL && alpha > 0f && !lifted) symbolKeys else letterKeys

        // The keyboard.
        paint.style = Paint.Style.FILL
        paint.color = t.background
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        val gap = keyH * 0.07f
        val radius = (t.radiusDp * dp * 0.45f).coerceAtMost(keyH / 3)
        paint.textAlign = Paint.Align.CENTER
        for (k in keys) {
            r.set(k.rect.left + gap, k.rect.top + gap, k.rect.right - gap, k.rect.bottom - gap)
            val type = k.key.type
            val held = type == KeyType.SHIFT && (capsOn || (s.second != null && alpha > 0f))
            val special = type != KeyType.CHAR && type != KeyType.SPACE
            paint.style = Paint.Style.FILL
            paint.color = when {
                held || type == KeyType.ENTER -> t.action
                special -> t.special
                else -> t.key
            }
            t.shape.draw(canvas, r, radius, paint, dp * 0.45f)
            if (t.border != 0) {
                paint.style = Paint.Style.STROKE; paint.strokeWidth = t.borderWidthDp * dp * 0.6f; paint.color = t.border
                t.shape.draw(canvas, r, radius, paint, dp * 0.45f)
                paint.style = Paint.Style.FILL
            }
            paint.color = when {
                held || type == KeyType.ENTER -> t.actionText
                special -> t.specialText
                else -> t.keyText
            }
            // The same icons as the keyboard, drawn with its own code.
            val ink = paint.color
            val icon = minOf(r.width(), r.height()) * 0.42f
            val cx = r.centerX(); val cy = r.centerY()
            when (type) {
                KeyType.SHIFT -> Icons.shift(canvas, paint, cx, cy, icon, ink,
                    if (capsOn) Icons.ShiftState.LOCKED else if (held) Icons.ShiftState.ONCE else Icons.ShiftState.OFF)
                KeyType.DELETE -> Icons.delete(canvas, paint, cx, cy, icon, ink)
                KeyType.ENTER -> Icons.enter(canvas, paint, cx, cy, icon, ink, Icons.Enter.NEWLINE)
                KeyType.EMOJI -> Icons.smiley(canvas, paint, cx, cy, icon, ink)
                KeyType.GLOBE -> Icons.globe(canvas, paint, cx, cy, icon, ink)
                KeyType.SPACE -> {
                    // The space bar says the language, as on the keyboard.
                    paint.style = Paint.Style.FILL
                    paint.color = t.keyHint
                    paint.typeface = t.typeface
                    paint.textSize = r.height() * 0.3f
                    val lang = layout.languages.firstOrNull()?.uppercase().orEmpty()
                    canvas.drawText(lang, cx, cy - (paint.descent() + paint.ascent()) / 2, paint)
                }
                else -> {
                    paint.style = Paint.Style.FILL
                    paint.typeface = t.typeface
                    val label = labelOf(k.key, capsOn)
                    paint.textSize = r.height() * if (label.length > 1 && type != KeyType.CHAR) 0.32f else 0.48f
                    canvas.drawText(label, cx, cy - (paint.descent() + paint.ascent()) / 2, paint)
                }
            }
            paint.reset(); paint.isAntiAlias = true
        }

        // Above the keys: what the gesture does to the text.
        drawText(canvas, progress, lifted)

        // The accents above their letter, the list of keyboards above the space bar.
        if (holding) when (gesture) {
            Gesture.ACCENTS -> accentKey?.let { drawPopup(canvas, it.rect, it.key.longPress.take(4), if (progress > 0.5f) 1 else 0) }
            Gesture.LAYOUTS -> of(KeyType.SPACE)?.let { drawPopup(canvas, it.rect, layoutChoices(), if (progress > 0.5f) 1 else 0, column = true) }
            else -> {}
        }

        // The finger: its trail, a halo and the fingertip.
        val f = finger
        if (f != null && alpha > 0f) {
            val rad = keyH * 0.32f
            val accent = t.action
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = rad * 0.5f
            paint.color = (accent and 0x00FFFFFF) or ((170 * alpha).toInt() shl 24)
            for (i in 1 until trail.size) canvas.drawLine(trail[i - 1].x, trail[i - 1].y, trail[i].x, trail[i].y, paint)
            fun tip(p: PointF) {
                paint.style = Paint.Style.FILL
                paint.color = (accent and 0x00FFFFFF) or ((70 * alpha).toInt() shl 24)
                canvas.drawCircle(p.x, p.y, rad * 1.6f, paint)
                paint.color = (accent and 0x00FFFFFF) or ((200 * alpha).toInt() shl 24)
                canvas.drawCircle(p.x, p.y, rad, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = rad * 0.18f
                paint.color = 0x00FFFFFF or ((230 * alpha).toInt() shl 24)
                canvas.drawCircle(p.x, p.y, rad, paint)
            }
            s.second?.let { tip(it) }
            tip(f)
        }
        paint.style = Paint.Style.FILL
        if (isShown) postInvalidateOnAnimation()
    }

    private fun labelOf(k: Key, caps: Boolean): String = when (k.type) {
        KeyType.CHAR -> when {
            caps -> k.shifted ?: k.text.uppercase()
            theme.upperLabels -> k.text.uppercase()
            else -> k.text
        }
        KeyType.SHIFT -> "⇧"
        KeyType.DELETE -> "⌫"
        KeyType.ENTER -> "↵"
        KeyType.SPACE -> ""
        KeyType.SYMBOLS -> "?123"
        KeyType.SYMBOLS2 -> "=\\<"
        KeyType.LETTERS -> "ABC"
        KeyType.EMOJI -> "☺"
        KeyType.GLOBE -> "⊕"
    }

    private fun layoutChoices(): List<String> =
        (layoutNames + listOf(layout.name, "QWERTY", "AZERTY")).distinct().take(2)

    /** [n] letters of the layout from [from]: examples in its own script. */
    private fun letters(from: Int, n: Int) =
        if (chars.isEmpty()) "" else (0 until n).joinToString("") { chars[(from + it) % chars.size].text }

    /** The line of text: before the gesture, while it goes, after it. */
    private fun drawText(canvas: Canvas, progress: Float, lifted: Boolean) {
        val t = theme
        paint.style = Paint.Style.FILL
        paint.color = t.strip
        canvas.drawRect(0f, 0f, width.toFloat(), textBand, paint)
        paint.typeface = android.graphics.Typeface.DEFAULT
        paint.textAlign = Paint.Align.LEFT
        paint.textSize = textBand * 0.46f
        val x0 = width * 0.05f
        val base = textBand / 2 - (paint.descent() + paint.ascent()) / 2
        val latin = latinWords
        val swipeWord = swipeKeys.joinToString("") { it.key.text }
        var text = ""
        var cursor = -1
        var selFrom = -1
        when (gesture) {
            Gesture.CURSOR, Gesture.SELECT -> {
                text = if (latin) "hello world" else letters(0, 4) + " " + letters(4, 4)
                if (gesture == Gesture.CURSOR) cursor = (text.length * (1f - progress)).toInt()
                else selFrom = (text.length * (1f - progress * 0.8f)).toInt()
            }
            Gesture.DELETE_WORDS -> {
                val words = if (latin) listOf("one", "two", "three") else listOf(letters(0, 3), letters(3, 3), letters(6, 3))
                text = words.joinToString(" ")
                val n = (progress * 3.2f).toInt().coerceAtMost(2)
                val cut = (text.length - words.takeLast(n).sumOf { it.length + 1 }).coerceAtLeast(0)
                if (lifted) text = text.substring(0, cut) else if (n > 0) selFrom = cut
            }
            Gesture.ACCENTS -> {
                val k = accentKey?.key
                val italian = latin && k?.text == "e" && "é" in k.longPress
                val before = if (italian) "perch" else letters(0, 3)
                val pick = if (italian) "é" else k?.longPress?.getOrNull(1) ?: k?.longPress?.firstOrNull().orEmpty()
                text = if (lifted) before + pick else before
            }
            Gesture.QUICK_SYMBOL -> {
                val before = if (latin) "ok" else letters(0, 2)
                text = if (lifted) before + symbolTarget?.key?.text.orEmpty() else before
            }
            Gesture.CAPS_LOCK -> text = if (lifted) (0 until 3).joinToString("") { chars.getOrNull(it)?.let { k -> k.shifted ?: k.text.uppercase() }.orEmpty() } else ""
            Gesture.SWIPE -> text = if (lifted) swipeWord else ""
            Gesture.LAYOUTS -> layoutChoices().let { text = if (lifted) it.last() else it.first() }
            Gesture.UNDO -> {
                val typed = if (swipeWord.length == 3) "" + swipeWord[0] + swipeWord[2] + swipeWord[1] else swipeWord
                text = (if (lifted) typed else swipeWord) + " "
            }
            Gesture.PERIOD -> { val w = if (latin) "ok" else letters(0, 2); text = if (lifted) "$w. " else w }
            else -> {}
        }
        if (selFrom in 0 until text.length) {
            val l = x0 + paint.measureText(text, 0, selFrom)
            paint.color = (t.action and 0x00FFFFFF) or (0x66 shl 24)
            canvas.drawRect(l, textBand * 0.18f, x0 + paint.measureText(text), textBand * 0.82f, paint)
        }
        paint.color = t.stripText
        canvas.drawText(text, x0, base, paint)
        val c = if (cursor >= 0) cursor else text.length
        val cx = x0 + paint.measureText(text, 0, c.coerceIn(0, text.length)) + dp
        paint.color = t.action
        canvas.drawRect(cx, textBand * 0.2f, cx + dp * 1.5f, textBand * 0.8f, paint)
    }

    private fun drawPopup(canvas: Canvas, over: RectF, options: List<String>, selected: Int, column: Boolean = false) {
        if (options.isEmpty()) return
        val t = theme
        val h = keyH * 0.9f
        paint.typeface = t.typeface
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = h * 0.42f
        val cell = if (column) options.maxOf { paint.measureText(it) } + h * 0.6f else over.width() * 0.9f
        val left0 = if (column) over.centerX() - cell / 2 else over.left.coerceAtMost(width - cell * options.size)
        options.forEachIndexed { i, o ->
            if (column) r.set(left0, over.top - h * (options.size - i), left0 + cell, over.top - h * (options.size - i - 1))
            else r.set(left0 + cell * i, over.top - h, left0 + cell * (i + 1), over.top)
            val pick = (if (column) options.size - 1 - i else i) == selected.coerceAtMost(options.size - 1)
            paint.style = Paint.Style.FILL
            paint.color = if (pick) t.popupSelected else t.popup
            canvas.drawRect(r, paint)
            paint.color = if (pick) t.popupSelectedText else t.popupText
            canvas.drawText(o, r.centerX(), r.centerY() - (paint.descent() + paint.ascent()) / 2, paint)
        }
    }

    private companion object {
        const val CYCLE = 3000L
        const val MOVE_END = 1900L
        const val TAP = 220L
    }
}
