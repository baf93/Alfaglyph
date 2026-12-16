package app.alfaglyph.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import app.alfaglyph.theme.Theme
import app.alfaglyph.theme.ThemeImages

/** A small drawing of a keyboard in a theme's colours, for the theme picker. */
@SuppressLint("ViewConstructor")
class ThemeSwatch(context: Context, private val themes: List<Theme>) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val dp = resources.displayMetrics.density

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (w * 0.62f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        // One theme fills the swatch; two (automatic) share it: light on the left, dark on the right.
        if (themes.size == 1) draw(canvas, themes[0])
        else {
            canvas.save(); canvas.clipRect(0f, 0f, width / 2f, height.toFloat()); draw(canvas, themes[0]); canvas.restore()
            canvas.save(); canvas.clipRect(width / 2f, 0f, width.toFloat(), height.toFloat()); draw(canvas, themes[1]); canvas.restore()
        }
    }

    private fun draw(c: Canvas, t: Theme) {
        val w = width.toFloat(); val h = height.toFloat()
        paint.style = Paint.Style.FILL
        paint.color = t.background
        c.drawRect(0f, 0f, w, h, paint)
        t.images.background?.let { ThemeImages.drawBackground(c, it, t.images.backgroundMode, w, h, dp * 0.35f, t.images.smooth) }
        val pad = w * 0.05f
        val rowH = (h - 2 * pad) / 4f
        val unit = (w - 2 * pad) / 10f
        val gap = unit * 0.12f
        val radius = (t.radiusDp * dp * 0.35f).coerceAtMost(unit / 3)
        val rows = listOf(
            List(10) { 1f to false },
            List(9) { 1f to false },
            listOf(1.5f to true) + List(7) { 1f to false } + listOf(1.5f to true),
        )
        for ((i, row) in rows.withIndex()) {
            var x = pad + (10f - row.sumOf { it.first.toDouble() }.toFloat()) / 2f * unit
            val y = pad + i * rowH
            for ((width, special) in row) {
                key(c, t, x + gap, y + gap, x + width * unit - gap, y + rowH - gap, if (special) t.special else t.key, radius, if (special) t.images.special ?: t.images.key else t.images.key)
                x += width * unit
            }
        }
        val y = pad + 3 * rowH
        val img = t.images
        key(c, t, pad + gap, y + gap, pad + 1.5f * unit - gap, y + rowH - gap, t.special, radius, img.special ?: img.key)
        key(c, t, pad + 2.5f * unit + gap, y + gap, pad + 7.5f * unit - gap, y + rowH - gap, t.key, radius, img.key)
        key(c, t, pad + 8.5f * unit + gap, y + gap, w - pad - gap, y + rowH - gap, t.action, radius, img.action ?: img.special ?: img.key)
    }

    private fun key(c: Canvas, t: Theme, l: Float, top: Float, rt: Float, b: Float, color: Int, radius: Float, image: ThemeImages.Slice?) {
        r.set(l, top, rt, b)
        if (image != null) { ThemeImages.drawSlice(c, image, r, dp * 0.35f, smooth = t.images.smooth); return }
        paint.style = Paint.Style.FILL
        paint.color = color
        t.shape.draw(c, r, radius, paint, dp * 0.35f)
        if (t.border != 0) {
            paint.style = Paint.Style.STROKE; paint.strokeWidth = t.borderWidthDp * dp * 0.6f; paint.color = t.border
            t.shape.draw(c, r, radius, paint, dp * 0.35f)
        }
    }
}
