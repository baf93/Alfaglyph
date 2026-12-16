package app.alfaglyph.theme

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.min

/** The shape of a key drawn with colours (keys with pictures take the picture's shape). */
enum class KeyShape {
    /** Corners rounded by key.radius. */
    ROUNDED,
    SQUARE,
    /** Fully round ends, like a capsule. */
    PILL,
    /** A circle; wide keys (space, shift...) become capsules. */
    CIRCLE,
    /** Only a short line under the letter; the whole key shows when pressed. */
    UNDERLINE;

    private val tmp = RectF()

    /**
     * Draws the shape in [r] with [paint] (fill or stroke). [full] asks for the whole key even
     * when the shape is a line: a pressed key shows where the finger is.
     */
    fun draw(c: Canvas, r: RectF, radius: Float, paint: Paint, dp: Float, full: Boolean = false) {
        when (this) {
            ROUNDED -> c.drawRoundRect(r, radius, radius, paint)
            SQUARE -> c.drawRect(r, paint)
            PILL -> { val h = min(r.width(), r.height()) / 2; c.drawRoundRect(r, h, h, paint) }
            CIRCLE -> {
                val d = min(r.width(), r.height())
                if (r.width() <= r.height() * 1.3f) c.drawCircle(r.centerX(), r.centerY(), d / 2, paint)
                else c.drawRoundRect(r, d / 2, d / 2, paint)
            }
            UNDERLINE -> {
                if (full) { c.drawRoundRect(r, radius, radius, paint); return }
                if (paint.style == Paint.Style.STROKE) return
                val inset = r.width() * 0.22f
                tmp.set(r.left + inset, r.bottom - 2.5f * dp, r.right - inset, r.bottom - 1f * dp)
                c.drawRoundRect(tmp, dp, dp, paint)
            }
        }
    }

    companion object {
        fun parse(value: String): KeyShape? = when (value.lowercase()) {
            "rounded" -> ROUNDED
            "square" -> SQUARE
            "pill" -> PILL
            "circle", "round" -> CIRCLE
            "underline", "line" -> UNDERLINE
            else -> null
        }
    }
}
