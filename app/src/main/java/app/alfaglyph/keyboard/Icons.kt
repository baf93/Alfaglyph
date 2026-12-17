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

    /** A finger's trail: a curve that ends in a dot (gestures). */
    fun gesture(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int) {
        stroke(p, color, s)
        p.strokeWidth = s * 0.1f
        path.reset()
        path.moveTo(x - s * 0.42f, y + s * 0.28f)
        path.cubicTo(x - s * 0.2f, y - s * 0.5f, x + s * 0.02f, y + s * 0.5f, x + s * 0.28f, y - s * 0.18f)
        c.drawPath(path, p)
        p.style = Paint.Style.FILL
        c.drawCircle(x + s * 0.3f, y - s * 0.22f, s * 0.12f, p)
    }

    /** A chevron towards [dir] (-1 left, 1 right): move the keys to that side. */
    fun chevron(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int, dir: Int) {
        stroke(p, color, s)
        p.strokeWidth = s * 0.11f
        val w = s * 0.16f * dir
        path.reset()
        path.moveTo(x - w, y - s * 0.3f); path.lineTo(x + w, y); path.lineTo(x - w, y + s * 0.3f)
        c.drawPath(path, p)
    }

    /**
     * A small keyboard: a frame with rows of keys. With [side] -1 or 1 the keys sit on
     * that side of the frame (one-handed); with 0 they fill it (full width).
     */
    /**
     * A small keyboard: a rounded frame with dots for keys and a space bar; [side] -1 or 1
     * draws the keys squeezed to one side (one-handed), 0 across the whole frame.
     */
    fun keyboard(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int, side: Int) {
        stroke(p, color, s)
        p.strokeWidth = s * 0.07f
        val hw = s * 0.5f; val hh = s * 0.34f
        c.drawRoundRect(x - hw, y - hh, x + hw, y + hh, s * 0.12f, s * 0.12f, p)
        val inner = hw * 2 - s * 0.32f
        val keysW = if (side == 0) inner else inner * 0.6f
        val left = when (side) { -1 -> x - hw + s * 0.16f; 1 -> x + hw - s * 0.16f - keysW; else -> x - inner / 2 }
        val n = if (side == 0) 4 else 3
        val step = keysW / n
        p.style = Paint.Style.FILL
        for (row in 0 until 2) {
            val cy = y - hh * 0.42f + row * hh * 0.4f
            for (i in 0 until n) c.drawCircle(left + step * (i + 0.5f), cy, s * 0.045f, p)
        }
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.07f
        c.drawLine(left + step * 0.6f, y + hh * 0.45f, left + keysW - step * 0.6f, y + hh * 0.45f, p)
    }

    fun smiley(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int) {
        stroke(p, color, s)
        p.strokeWidth = s * 0.07f
        val r = s * 0.42f
        c.drawCircle(x, y, r, p)
        c.drawArc(x - r * 0.55f, y - r * 0.45f, x + r * 0.55f, y + r * 0.6f, 20f, 140f, false, p)
        p.style = Paint.Style.FILL
        c.drawCircle(x - r * 0.35f, y - r * 0.25f, s * 0.05f, p)
        c.drawCircle(x + r * 0.35f, y - r * 0.25f, s * 0.05f, p)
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

    /** A cog: eight rounded teeth and a hole, drawn as one thin outline. */
    fun settings(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int) {
        stroke(p, color, s)
        p.strokeWidth = s * 0.075f
        p.strokeJoin = Paint.Join.ROUND
        val path = android.graphics.Path()
        val teeth = 8
        val outer = s * 0.46f; val inner = s * 0.35f
        for (i in 0 until teeth * 4) {
            // Per tooth: rise, top, fall, valley.
            val a = Math.PI * 2 * (i - 0.5) / (teeth * 4)
            val r = if (i % 4 == 1 || i % 4 == 2) outer else inner
            val px = x + Math.cos(a).toFloat() * r; val py = y + Math.sin(a).toFloat() * r
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        c.drawPath(path, p)
        c.drawCircle(x, y, s * 0.14f, p)
        p.strokeJoin = Paint.Join.MITER
    }

    /** A clipboard: a board with a clip at the top, drawn as a thin outline. */
    fun clipboard(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int) {
        stroke(p, color, s)
        p.strokeWidth = s * 0.075f
        val w = s * 0.62f; val h = s * 0.8f
        c.drawRoundRect(x - w / 2, y - h / 2 + s * 0.06f, x + w / 2, y + h / 2, s * 0.08f, s * 0.08f, p)
        c.drawRoundRect(x - w * 0.26f, y - h / 2 - s * 0.04f, x + w * 0.26f, y - h / 2 + s * 0.12f, s * 0.04f, s * 0.04f, p)
        c.drawLine(x - w * 0.25f, y + s * 0.02f, x + w * 0.25f, y + s * 0.02f, p)
        c.drawLine(x - w * 0.25f, y + s * 0.18f, x + w * 0.12f, y + s * 0.18f, p)
    }

    /** Three dots in a row: more tools. */
    fun dots(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int) {
        p.reset(); p.isAntiAlias = true; p.style = Paint.Style.FILL; p.color = color
        for (k in -1..1) c.drawCircle(x + k * s * 0.32f, y, s * 0.085f, p)
    }

    /** A curved arrow turning back (undo) or forward (redo, mirrored). */
    fun undo(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int, redo: Boolean) {
        stroke(p, color, s)
        p.strokeWidth = s * 0.08f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        c.save()
        if (redo) c.scale(-1f, 1f, x, y)
        val path = android.graphics.Path()
        // From the arrow's tip on the left, a line to the right, then a half turn down and back.
        path.moveTo(x - s * 0.34f, y - s * 0.12f)
        path.lineTo(x + s * 0.08f, y - s * 0.12f)
        path.arcTo(x - s * 0.1f, y - s * 0.12f, x + s * 0.36f, y + s * 0.3f, -90f, 180f, false)
        path.lineTo(x - s * 0.12f, y + s * 0.3f)
        c.drawPath(path, p)
        val head = android.graphics.Path()
        head.moveTo(x - s * 0.18f, y - s * 0.28f)
        head.lineTo(x - s * 0.34f, y - s * 0.12f)
        head.lineTo(x - s * 0.18f, y + s * 0.04f)
        c.drawPath(head, p)
        c.restore()
        p.strokeCap = Paint.Cap.BUTT
        p.strokeJoin = Paint.Join.MITER
    }

    /** An eye crossed out: private mode, nothing learned. */
    fun privateEye(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int) {
        stroke(p, color, s)
        p.strokeWidth = s * 0.08f
        val path = android.graphics.Path()
        path.moveTo(x - s * 0.45f, y)
        path.quadTo(x, y - s * 0.42f, x + s * 0.45f, y)
        path.quadTo(x, y + s * 0.42f, x - s * 0.45f, y)
        c.drawPath(path, p)
        c.drawCircle(x, y, s * 0.12f, p)
        c.drawLine(x - s * 0.36f, y + s * 0.36f, x + s * 0.36f, y - s * 0.36f, p)
    }

    /** A microphone: a rounded capsule in a cup, on a stand. */
    fun mic(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int) {
        stroke(p, color, s)
        p.strokeWidth = s * 0.075f
        val w = s * 0.13f
        c.drawRoundRect(x - w, y - s * 0.42f, x + w, y + s * 0.08f, w, w, p)
        c.drawArc(x - s * 0.26f, y - s * 0.22f, x + s * 0.26f, y + s * 0.26f, 0f, 180f, false, p)
        c.drawLine(x, y + s * 0.26f, x, y + s * 0.42f, p)
        c.drawLine(x - s * 0.14f, y + s * 0.42f, x + s * 0.14f, y + s * 0.42f, p)
    }

    /** A magnifying glass: a ring and its handle down to the right. */
    fun search(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int) {
        stroke(p, color, s)
        p.strokeWidth = s * 0.09f
        val r = s * 0.26f
        c.drawCircle(x - s * 0.07f, y - s * 0.07f, r, p)
        c.drawLine(x + s * 0.12f, y + s * 0.12f, x + s * 0.36f, y + s * 0.36f, p)
    }

    /** A phone shaking: an upright rounded body with two short waves on each side. */
    fun vibrate(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int) {
        stroke(p, color, s)
        p.strokeWidth = s * 0.075f
        val hw = s * 0.2f; val hh = s * 0.36f
        c.drawRoundRect(x - hw, y - hh, x + hw, y + hh, s * 0.08f, s * 0.08f, p)
        for (side in listOf(-1f, 1f)) {
            c.drawLine(x + side * s * 0.33f, y - s * 0.16f, x + side * s * 0.33f, y + s * 0.16f, p)
            c.drawLine(x + side * s * 0.46f, y - s * 0.09f, x + side * s * 0.46f, y + s * 0.09f, p)
        }
    }

    /** A painter's palette: a round board with a thumb hole and three dots of colour. */
    fun palette(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int) {
        stroke(p, color, s)
        p.strokeWidth = s * 0.075f
        val r = s * 0.42f
        c.drawArc(x - r, y - r, x + r, y + r, 60f, 300f, false, p)
        val path = Path()
        path.moveTo(x + r * 0.5f, y + r * 0.866f)
        path.quadTo(x + r * 0.1f, y + r * 0.35f, x + r * 0.55f, y + r * 0.2f)
        path.quadTo(x + r, y + r * 0.1f, x + r * 0.866f, y + r * 0.5f)
        c.drawPath(path, p)
        p.style = Paint.Style.FILL
        c.drawCircle(x - r * 0.45f, y + r * 0.05f, s * 0.06f, p)
        c.drawCircle(x - r * 0.15f, y - r * 0.45f, s * 0.06f, p)
        c.drawCircle(x + r * 0.38f, y - r * 0.35f, s * 0.06f, p)
    }

    /** A pencil, slanted: writing and correcting. */
    fun pencil(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int) {
        stroke(p, color, s)
        p.strokeWidth = s * 0.075f
        c.save()
        c.rotate(45f, x, y)
        val w = s * 0.13f
        val path = Path()
        path.moveTo(x - w, y - s * 0.42f)
        path.lineTo(x + w, y - s * 0.42f)
        path.lineTo(x + w, y + s * 0.2f)
        path.lineTo(x, y + s * 0.44f)
        path.lineTo(x - w, y + s * 0.2f)
        path.close()
        c.drawPath(path, p)
        c.drawLine(x - w, y - s * 0.26f, x + w, y - s * 0.26f, p)
        c.restore()
    }

    /** A shield with a tick: privacy. */
    fun shield(c: Canvas, p: Paint, x: Float, y: Float, s: Float, color: Int) {
        stroke(p, color, s)
        p.strokeWidth = s * 0.075f
        val path = Path()
        path.moveTo(x, y - s * 0.44f)
        path.lineTo(x + s * 0.36f, y - s * 0.3f)
        path.quadTo(x + s * 0.36f, y + s * 0.25f, x, y + s * 0.46f)
        path.quadTo(x - s * 0.36f, y + s * 0.25f, x - s * 0.36f, y - s * 0.3f)
        path.close()
        c.drawPath(path, p)
        path.reset()
        path.moveTo(x - s * 0.15f, y + s * 0.01f)
        path.lineTo(x - s * 0.03f, y + s * 0.13f)
        path.lineTo(x + s * 0.17f, y - s * 0.1f)
        c.drawPath(path, p)
    }
}
