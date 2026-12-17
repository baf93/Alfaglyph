package app.alfaglyph.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import app.alfaglyph.theme.Theme
import kotlin.math.max
import kotlin.math.min

/**
 * The three words of the strip (the best in the middle), or a phrase over the left and
 * middle cells. Laid out and drawn by [KeyboardView], which owns the strip's icons.
 */
class SuggestionStrip(private val dp: Float, private val changed: () -> Unit) {

    /** Words offered, best first: the best goes in the middle. */
    var words: List<String> = emptyList()
        set(v) { if (v != field) { field = v; changed() } }

    /**
     * Several next words very likely together ("ci vediamo domani"): drawn over the left and
     * middle cells, one tap writes them all; the right cell keeps the second suggestion.
     */
    var phrase: String? = null
        set(v) { if (v != field) { field = v; changed() } }

    /** The middle suggestion will replace the word at the next space: drawn on the accent colour. */
    var autoPick = false
        set(v) { if (v != field) { field = v; changed() } }

    /** The middle suggestion is the word just corrected away: a tap puts it back. */
    var undoPick = false
        set(v) { if (v != field) { field = v; changed() } }

    /** A password manager's suggestions are shown over the strip: draw no words under them. */
    var covered = false
        set(v) { if (v != field) { field = v; changed() } }

    /** Where each suggestion sits: left, middle, right. */
    private val cells = Array(3) { RectF() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val pill = RectF()
    private val phraseRect = RectF()

    /** Three equal cells from [left] to [right], [height] tall. */
    fun layout(left: Float, right: Float, height: Float) {
        val cw = (right - left) / 3
        for (i in 0 until 3) cells[i].set(left + i * cw, 0f, left + (i + 1) * cw, height)
    }

    /** The suggestion at this point of the strip, with a phrase in place of the first two cells. */
    fun at(x: Float, y: Float): String? {
        val p = phrase
        if (p != null && words.isNotEmpty() && x >= cells[0].left && x < cells[1].right && y >= cells[0].top && y < cells[0].bottom) return p
        for (slot in 0 until 3) if (cells[slot].contains(x, y)) {
            if (p != null && slot == 2) return words.getOrNull(1)
            return words.getOrNull(CELL_ORDER[slot])
        }
        return null
    }

    fun draw(canvas: Canvas, t: Theme, height: Float, fontScale: Float) {
        if (words.isEmpty() || covered) return
        textPaint.typeface = t.typeface
        val size = height * 0.42f * t.textScale * fontScale
        val p = phrase
        if (p != null) {
            drawPhrase(canvas, t, p, height, size)
            words.getOrNull(1)?.let { drawText(canvas, fit(it, cells[2].width() * 0.88f, size), cells[2], t.stripText) }
            return
        }
        for (slot in 0 until 3) {
            val word = words.getOrNull(CELL_ORDER[slot]) ?: continue
            val r = cells[slot]
            val pick = slot == 1 && autoPick
            val undo = slot == 1 && undoPick
            textPaint.isFakeBoldText = pick
            val text = fit(if (undo) "↩ $word" else word, r.width() * 0.88f, size)
            if (pick || undo) {
                // A pill behind it: filled with the accent for the word the space will write,
                // outlined for the word a tap puts back.
                val pw = min(r.width() * 0.96f, textPaint.measureText(text) + height * 0.6f)
                val ph = height * 0.66f
                pill.set(r.centerX() - pw / 2, r.centerY() - ph / 2, r.centerX() + pw / 2, r.centerY() + ph / 2)
                paint.style = if (pick) Paint.Style.FILL else Paint.Style.STROKE
                paint.strokeWidth = 1.5f * dp
                paint.color = if (pick) t.stripSelected else t.stripText
                canvas.drawRoundRect(pill, ph / 2, ph / 2, paint)
                paint.style = Paint.Style.FILL
            }
            drawText(canvas, text, r, if (pick) t.stripSelectedText else t.stripText)
            textPaint.isFakeBoldText = false
            if (slot < 2 && words.size > 1 && !autoPick && !undoPick) separator(canvas, t, r.right, r)
        }
    }

    /** A phrase over the left and middle cells, in a light pill so it reads as one choice. */
    private fun drawPhrase(canvas: Canvas, t: Theme, phrase: String, height: Float, size: Float) {
        val r = phraseRect.apply { set(cells[0].left, cells[0].top, cells[1].right, cells[0].bottom) }
        val text = fit(phrase, r.width() * 0.9f, size)
        val pw = min(r.width() * 0.97f, textPaint.measureText(text) + height * 0.7f)
        val ph = height * 0.66f
        pill.set(r.centerX() - pw / 2, r.centerY() - ph / 2, r.centerX() + pw / 2, r.centerY() + ph / 2)
        paint.style = Paint.Style.FILL
        paint.color = (t.stripText and 0x00FFFFFF) or 0x1F000000
        canvas.drawRoundRect(pill, ph / 2, ph / 2, paint)
        drawText(canvas, text, r, t.stripText)
        separator(canvas, t, cells[2].left, r)
    }

    private fun separator(canvas: Canvas, t: Theme, x: Float, r: RectF) {
        paint.style = Paint.Style.FILL
        paint.color = (t.stripText and 0x00FFFFFF) or 0x33000000
        canvas.drawRect(x - dp / 2, r.top + r.height() * 0.28f, x + dp / 2, r.bottom - r.height() * 0.28f, paint)
    }

    private fun drawText(canvas: Canvas, text: String, r: RectF, color: Int) {
        textPaint.color = color
        canvas.drawText(text, r.centerX(), r.centerY() - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
    }

    /**
     * [text] at [size], fitted to [room]: a long word shrinks a little, then loses its
     * middle ("precipitevolissimevolmente" stays readable as "precipitev…mente").
     */
    private fun fit(text: String, room: Float, size: Float): String {
        textPaint.textSize = size
        val w = textPaint.measureText(text)
        if (w > room) textPaint.textSize *= max(0.78f, room / w)
        return if (textPaint.measureText(text) > room) shorten(textPaint, text, room) else text
    }

    companion object {
        private val CELL_ORDER = intArrayOf(1, 0, 2)

        /** [text] cut in the middle with an ellipsis so that it fits [room] with [paint]. */
        fun shorten(paint: Paint, text: String, room: Float): String {
            var keep = text.length - 1
            while (keep > 2) {
                val head = (keep + 1) / 2
                val s = text.substring(0, head) + "…" + text.substring(text.length - (keep - head))
                if (paint.measureText(s) <= room) return s
                keep--
            }
            return text.take(2) + "…"
        }
    }
}
