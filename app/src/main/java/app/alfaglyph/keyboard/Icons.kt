package app.alfaglyph.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/** Icons drawn with paths, so they follow the theme colours and scale with the key. */
object Icons {
    private val path = Path()

    private fun stroke(paint: Paint, color: Int, s: Float) {
        paint.reset(); paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE; paint.strokeWidth = s * 0.09f
        paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND
        paint.color = color
    }

    enum class ShiftState { OFF, ONCE, LOCKED }

    fun shift(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int, state: ShiftState) {
        stroke(p, color, s)
        val top = y - s * 0.45f
        path.reset()
        path.moveTo(x, top)
        path.lineTo(x + s * 0.45f, y)
        path.lineTo(x + s * 0.22f, y)
        path.lineTo(x + s * 0.22f, y + s * 0.3f)
        path.lineTo(x - s * 0.22f, y + s * 0.3f)
        path.lineTo(x - s * 0.22f, y)
        path.lineTo(x - s * 0.45f, y)
        path.close()
        if (state != ShiftState.OFF) p.style = Paint.Style.FILL_AND_STROKE
        c.drawPath(path, p)
        if (state == ShiftState.LOCKED) {
            p.style = Paint.Style.STROKE
            c.drawLine(x - s * 0.22f, y + s * 0.48f, x + s * 0.22f, y + s * 0.48f, p)
        }
    }

    fun delete(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int) {
        stroke(p, color, s)
        path.reset()
        path.moveTo(x - s * 0.5f, y)
        path.lineTo(x - s * 0.22f, y - s * 0.32f)
        path.lineTo(x + s * 0.5f, y - s * 0.32f)
        path.lineTo(x + s * 0.5f, y + s * 0.32f)
        path.lineTo(x - s * 0.22f, y + s * 0.32f)
        path.close()
        c.drawPath(path, p)
        val cx = x + s * 0.13f; val d = s * 0.13f
        c.drawLine(cx - d, y - d, cx + d, y + d, p)
        c.drawLine(cx - d, y + d, cx + d, y - d, p)
    }

    enum class Enter { NEWLINE, GO, SEARCH, SEND, NEXT, PREVIOUS, DONE }

    fun enter(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int, kind: Enter) {
        stroke(p, color, s)
        when (kind) {
            Enter.NEWLINE -> {
                path.reset()
                path.moveTo(x + s * 0.4f, y - s * 0.35f)
                path.lineTo(x + s * 0.4f, y + s * 0.1f)
                path.lineTo(x - s * 0.4f, y + s * 0.1f)
                c.drawPath(path, p)
                c.drawLine(x - s * 0.4f, y + s * 0.1f, x - s * 0.18f, y - s * 0.12f, p)
                c.drawLine(x - s * 0.4f, y + s * 0.1f, x - s * 0.18f, y + s * 0.32f, p)
            }
            Enter.GO, Enter.NEXT -> arrow(c, p, x, y, s, 1f)
            Enter.PREVIOUS -> arrow(c, p, x, y, s, -1f)
            Enter.SEARCH -> {
                c.drawCircle(x - s * 0.1f, y - s * 0.1f, s * 0.27f, p)
                c.drawLine(x + s * 0.1f, y + s * 0.1f, x + s * 0.4f, y + s * 0.4f, p)
            }
            Enter.SEND -> {
                path.reset()
                path.moveTo(x - s * 0.4f, y - s * 0.4f)
                path.lineTo(x + s * 0.45f, y)
                path.lineTo(x - s * 0.4f, y + s * 0.4f)
                path.lineTo(x - s * 0.25f, y)
                path.close()
                p.style = Paint.Style.FILL_AND_STROKE
                c.drawPath(path, p)
            }
            Enter.DONE -> {
                path.reset()
                path.moveTo(x - s * 0.4f, y)
                path.lineTo(x - s * 0.1f, y + s * 0.3f)
                path.lineTo(x + s * 0.45f, y - s * 0.35f)
                c.drawPath(path, p)
            }
        }
    }

    private fun arrow(c: Canvas, p: Paint, x: Float, y: Float, s: Float, dir: Float) {
        c.drawLine(x - s * 0.4f * dir, y, x + s * 0.4f * dir, y, p)
        c.drawLine(x + s * 0.4f * dir, y, x + s * 0.12f * dir, y - s * 0.28f, p)
        c.drawLine(x + s * 0.4f * dir, y, x + s * 0.12f * dir, y + s * 0.28f, p)
    }

    fun globe(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int) {
        stroke(p, color, s)
        p.strokeWidth = s * 0.07f
        val r = s * 0.42f
        c.drawCircle(x, y, r, p)
        c.drawOval(x - r * 0.45f, y - r, x + r * 0.45f, y + r, p)
        c.drawLine(x - r, y, x + r, y, p)
        c.drawLine(x - r * 0.85f, y - r * 0.5f, x + r * 0.85f, y - r * 0.5f, p)
        c.drawLine(x - r * 0.85f, y + r * 0.5f, x + r * 0.85f, y + r * 0.5f, p)
    }

    fun settings(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int) {
        stroke(p, color, s)
        p.strokeWidth = s * 0.08f
        c.drawCircle(x, y, s * 0.14f, p)
        c.drawCircle(x, y, s * 0.3f, p)
        for (i in 0 until 8) {
            val a = Math.PI * i / 4
            val cos = Math.cos(a).toFloat(); val sin = Math.sin(a).toFloat()
            c.drawLine(x + cos * s * 0.3f, y + sin * s * 0.3f, x + cos * s * 0.44f, y + sin * s * 0.44f, p)
        }
    }
}
