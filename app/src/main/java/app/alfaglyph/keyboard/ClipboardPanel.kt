package app.alfaglyph.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.widget.OverScroller
import app.alfaglyph.theme.Theme
import kotlin.math.abs
import kotlin.math.max

/**
 * The clipboard page, in place of the keys: the last things copied, newest first, two to a
 * row. A tap pastes one and goes back to the keys; a long press forgets it. The bar below
 * has ABC (back to the keys) and "clear all". The IME keeps the list, in memory only.
 */
class ClipboardPanel(private val view: KeyboardView) {

    /** A copied text; a sensitive one (a password) is shown as dots. */
    class Item(val text: String, val sensitive: Boolean)

    interface Host {
        fun onClip(text: String)
        fun onClipForget(text: String)
        fun onClipForgetAll()
        fun onClipClose()
        /** What was copied, newest first. */
        val clips: List<Item>
    }

    var host: Host? = null

    private val shape = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    private val area = RectF()
    private val bar = RectF()
    private var cardW = 0f
    private var cardH = 0f
    private var gap = 0f
    private var items: List<Item> = emptyList()
    private val layouts = HashMap<String, StaticLayout>()
    private var scroll = 0f
    private var maxScroll = 0f
    private val scroller = OverScroller(view.context)

    private var downY = 0f
    private var lastY = 0f
    private var dragging = false
    private var pressed = -1
    private var velocity: android.view.VelocityTracker? = null

    private val longPress = Runnable {
        val i = pressed
        if (i >= 0 && !dragging) { items.getOrNull(i)?.let { host?.onClipForget(it.text) }; pressed = -1; refresh(); view.invalidate() }
    }

    fun layout(left: Float, top: Float, right: Float, bottom: Float, rowHeight: Float) {
        val barH = rowHeight * 0.85f
        area.set(left, top, right, bottom - barH)
        bar.set(left, bottom - barH, right, bottom)
        gap = rowHeight * 0.1f
        cardW = (area.width() - gap * 3) / 2
        cardH = rowHeight * 1.15f
        layouts.clear()
        refresh()
    }

    fun toTop() { scroller.forceFinished(true); scroll = 0f }

    fun refresh() {
        items = host?.clips ?: emptyList()
        val rows = (items.size + 1) / 2
        maxScroll = max(0f, rows * (cardH + gap) + gap - area.height())
        scroll = scroll.coerceIn(0f, maxScroll)
    }

    private fun cardRect(i: Int, out: RectF) {
        val col = i % 2
        val row = i / 2
        val l = area.left + gap + col * (cardW + gap)
        val t = area.top + gap + row * (cardH + gap) - scroll
        out.set(l, t, l + cardW, t + cardH)
    }

    private val r = RectF()

    fun draw(canvas: Canvas, t: Theme, dp: Float) {
        if (scroller.computeScrollOffset()) {
            scroll = scroller.currY.toFloat().coerceIn(0f, maxScroll)
            view.postInvalidateOnAnimation()
        }
        canvas.save()
        canvas.clipRect(area)
        text.color = t.keyText
        text.textSize = cardH * 0.2f * t.textScale
        text.typeface = t.typeface
        if (items.isEmpty()) {
            label.color = t.keyHint
            label.textSize = cardH * 0.22f
            label.typeface = t.typeface
            canvas.drawText(view.context.getString(app.alfaglyph.R.string.clipboard_empty), area.centerX(), area.centerY(), label)
        }
        for ((i, item) in items.withIndex()) {
            val s = if (item.sensitive) "•••••••• " + view.context.getString(app.alfaglyph.R.string.clipboard_password) else item.text
            cardRect(i, r)
            if (r.bottom < area.top || r.top > area.bottom) continue
            shape.color = if (i == pressed && !dragging) t.keyPressed else t.key
            canvas.drawRoundRect(r, t.radiusDp * dp, t.radiusDp * dp, shape)
            val pad = cardH * 0.12f
            val w = (r.width() - pad * 2).toInt().coerceAtLeast(1)
            val l = layouts.getOrPut(s) {
                val flat = s.trim().replace(Regex("\\s+"), " ")
                StaticLayout.Builder.obtain(flat, 0, flat.length, text, w)
                    .setMaxLines(3).setEllipsize(TextUtils.TruncateAt.END)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
            }
            canvas.save()
            canvas.translate(r.left + pad, r.centerY() - l.height / 2f)
            l.draw(canvas)
            canvas.restore()
        }
        canvas.restore()

        // The bar: ABC on the left, clear all on the right.
        label.color = t.specialText
        label.typeface = t.typeface
        label.textSize = bar.height() * 0.3f
        val cy = bar.centerY() - (label.ascent() + label.descent()) / 2
        canvas.drawText("ABC", bar.left + bar.width() / 8, cy, label)
        if (items.isNotEmpty()) {
            label.textSize = bar.height() * 0.28f
            canvas.drawText(view.context.getString(app.alfaglyph.R.string.clipboard_clear), bar.right - bar.width() / 6, cy, label)
        }
    }

    private fun itemAt(x: Float, y: Float): Int {
        for (i in items.indices) { cardRect(i, r); if (r.contains(x, y)) return i }
        return -1
    }

    /** What is under (x, y), in words, for TalkBack. A covered password stays covered. */
    fun describe(x: Float, y: Float): String? {
        val c = view.context
        if (bar.contains(x, y)) return when {
            x < bar.left + bar.width() / 4 -> c.getString(app.alfaglyph.R.string.a11y_letters)
            x > bar.right - bar.width() / 3 && items.isNotEmpty() -> c.getString(app.alfaglyph.R.string.clipboard_clear)
            else -> null
        }
        val i = itemAt(x, y)
        if (i < 0) return null
        val item = items[i]
        return if (item.sensitive) c.getString(app.alfaglyph.R.string.clipboard_password) else item.text.take(200)
    }

    fun onTouch(e: MotionEvent, x: Float, y: Float) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.forceFinished(true)
                downY = y; lastY = y; dragging = false
                velocity?.recycle(); velocity = android.view.VelocityTracker.obtain().also { it.addMovement(e) }
                if (bar.contains(x, y)) {
                    when {
                        x < bar.left + bar.width() / 4 -> host?.onClipClose()
                        x > bar.right - bar.width() / 3 && items.isNotEmpty() -> { host?.onClipForgetAll(); refresh(); view.invalidate() }
                    }
                    return
                }
                pressed = itemAt(x, y)
                if (pressed >= 0) view.postDelayed(longPress, 500)
                view.invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(e)
                if (!dragging && abs(y - downY) > cardH * 0.15f) { dragging = true; view.removeCallbacks(longPress) }
                if (dragging) { scroll = (scroll - (y - lastY)).coerceIn(0f, maxScroll); view.invalidate() }
                lastY = y
            }
            MotionEvent.ACTION_UP -> {
                view.removeCallbacks(longPress)
                if (dragging) {
                    velocity?.let {
                        it.addMovement(e); it.computeCurrentVelocity(1000)
                        scroller.fling(0, scroll.toInt(), 0, -it.yVelocity.toInt(), 0, 0, 0, maxScroll.toInt())
                    }
                } else if (pressed >= 0) {
                    items.getOrNull(pressed)?.let { host?.onClip(it.text) }
                }
                pressed = -1; dragging = false
                view.invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { view.removeCallbacks(longPress); pressed = -1; dragging = false; view.invalidate() }
        }
    }
}
