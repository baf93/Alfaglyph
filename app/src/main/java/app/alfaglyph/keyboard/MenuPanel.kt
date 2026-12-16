package app.alfaglyph.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import app.alfaglyph.theme.Theme

/**
 * The ⋯ page, in place of the keys: tools that do not need to sit in the strip all the
 * time (settings, one-handed keyboard, the phone's keyboard list, and more to come), as
 * tiles with an icon and a name. ABC goes back to the keys.
 */
class MenuPanel(private val view: KeyboardView) {

    class Item(val label: String, val icon: (Canvas, Paint, Float, Float, Float, Int) -> Unit, val action: () -> Unit)

    var items: List<Item> = emptyList()
    var onClose: () -> Unit = {}

    private val shape = Paint(Paint.ANTI_ALIAS_FLAG)
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val area = RectF()
    private val bar = RectF()
    private var tileW = 0f
    private var tileH = 0f
    private var gap = 0f
    private var pressed = -1
    private val r = RectF()

    fun layout(left: Float, top: Float, right: Float, bottom: Float, rowHeight: Float) {
        val barH = rowHeight * 0.85f
        area.set(left, top, right, bottom - barH)
        bar.set(left, bottom - barH, right, bottom)
        gap = rowHeight * 0.12f
        tileW = (area.width() - gap * (COLUMNS + 1)) / COLUMNS
        tileH = rowHeight * 1.05f
    }

    private fun tile(i: Int, out: RectF) {
        val l = area.left + gap + (i % COLUMNS) * (tileW + gap)
        val t = area.top + gap + (i / COLUMNS) * (tileH + gap)
        out.set(l, t, l + tileW, t + tileH)
    }

    fun draw(canvas: Canvas, t: Theme, dp: Float) {
        label.color = t.keyText
        label.typeface = t.typeface
        label.textSize = tileH * 0.15f * t.textScale
        for ((i, item) in items.withIndex()) {
            tile(i, r)
            shape.color = if (i == pressed) t.keyPressed else t.key
            canvas.drawRoundRect(r, t.radiusDp * dp, t.radiusDp * dp, shape)
            item.icon(canvas, icon, r.centerX(), r.top + tileH * 0.38f, tileH * 0.34f, t.keyText)
            icon.reset(); icon.isAntiAlias = true
            label.textSize = tileH * 0.14f * t.textScale
            val room = tileW * 0.88f
            val w = label.measureText(item.label)
            if (w > room) label.textSize *= room / w
            canvas.drawText(item.label, r.centerX(), r.top + tileH * 0.84f, label)
        }
        label.color = t.specialText
        label.textSize = bar.height() * 0.3f
        canvas.drawText("ABC", bar.left + bar.width() / 8, bar.centerY() - (label.ascent() + label.descent()) / 2, label)
    }

    /** What is under (x, y), in words, for TalkBack. */
    fun describe(x: Float, y: Float): String? {
        if (bar.contains(x, y)) return if (x < bar.left + bar.width() / 4) view.context.getString(app.alfaglyph.R.string.a11y_letters) else null
        return items.indices.firstOrNull { tile(it, r); r.contains(x, y) }?.let { items[it].label }
    }

    fun onTouch(e: MotionEvent, x: Float, y: Float) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (bar.contains(x, y)) { if (x < bar.left + bar.width() / 4) onClose(); return }
                pressed = items.indices.firstOrNull { tile(it, r); r.contains(x, y) } ?: -1
                view.invalidate()
            }
            MotionEvent.ACTION_UP -> {
                val i = pressed
                pressed = -1
                view.invalidate()
                if (i >= 0) { tile(i, r); if (r.contains(x, y)) items[i].action() }
            }
            MotionEvent.ACTION_CANCEL -> { pressed = -1; view.invalidate() }
        }
    }

    companion object {
        private const val COLUMNS = 5
    }
}
