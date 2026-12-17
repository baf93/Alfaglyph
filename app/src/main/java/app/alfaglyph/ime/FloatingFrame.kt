package app.alfaglyph.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import app.alfaglyph.keyboard.KeyboardView
import kotlin.math.max
import kotlin.math.min

/**
 * What the keyboard window holds: the keys, and above them the password managers' bar.
 * Docked, the keys fill the width at the bottom, as always. Floating (tablets, open
 * foldables, or by choice on a phone), the window covers the screen but only the keys and
 * a handle above them take touches: the rest goes to the app, which is not pushed up.
 * The handle moves the keys; the grips at its two ends make them bigger or smaller, width
 * and height together. Where they are and how big is kept in [Placement].
 */
class FloatingFrame(context: Context, private val keys: KeyboardView, private val bar: View) : FrameLayout(context) {

    /** Where the floating keys are: each 0 to 1 of the free room, from the left and from the bottom. */
    interface Placement {
        var floatX: Float
        var floatY: Float
        /** Size: 1 is the usual floating keys, [MIN_SCALE] the smallest. */
        var floatScale: Float
    }

    var placement: Placement? = null

    var floating = false
        set(v) {
            if (field == v) return
            field = v
            setWillNotDraw(!v)
            keys.clipToOutline = v
            requestLayout()
        }

    private val mm = resources.displayMetrics.xdpi / 25.4f
    private val handle = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val corner = android.graphics.Path()
    private var dragX = 0f
    private var dragY = 0f
    private var dragging = false
    /** Resizing from a grip: -1 the left one, 1 the right one, 0 not resizing. */
    private var resizing = 0

    init {
        addView(keys)
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, 0))
        // Rounded corners when floating, below the clear band where key bubbles rise.
        keys.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, keys.overlay.toInt() - (3 * mm).toInt(), view.width, view.height, 3 * mm)
            }
        }
    }

    /** The keys' width when floating: about a phone's keyboard, never wider than 90% of the window. */
    private fun baseWidth(width: Int): Float = min(width * 0.9f, max(width * 0.6f, 95 * mm).coerceAtMost(120 * mm))
    private fun maxScale(width: Int): Float = (width * 0.98f / baseWidth(width)).coerceAtLeast(1f)
    private fun keysWidth(width: Int): Int =
        (baseWidth(width) * (placement?.floatScale ?: 1f).coerceIn(MIN_SCALE, maxScale(width))).toInt()

    /** The grips at the two ends of the handle. */
    private fun grip(side: Int): RectF {
        val w = handleHeight * 1.8f
        return if (side < 0) RectF(handle.left, handle.top, handle.left + w, handle.bottom)
        else RectF(handle.right - w, handle.top, handle.right, handle.bottom)
    }

    private val handleHeight get() = 6 * mm

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (!floating) { super.onMeasure(widthMeasureSpec, heightMeasureSpec); return }
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        keys.measure(MeasureSpec.makeMeasureSpec(keysWidth(w), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.AT_MOST))
        bar.measure(MeasureSpec.makeMeasureSpec(keysWidth(w), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.AT_MOST))
        // The whole height the window may take: the keys can go anywhere on it.
        setMeasuredDimension(w, if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) keys.measuredHeight * 3 else h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (!floating) { super.onLayout(changed, l, t, r, b); return }
        place()
    }

    /** Puts the keys where [placement] says, the handle above them, the bar above the handle. */
    private fun place() {
        val p = placement
        val kw = keys.measuredWidth; val kh = keys.measuredHeight
        val top = keys.overlay.toInt()
        val freeX = (width - kw).coerceAtLeast(0)
        // The handle must stay on the window: the keys go no higher than it allows.
        val floor = height - keys.bottomInset
        val freeY = (floor - kh - handleHeight.toInt() + top).coerceAtLeast(0)
        val x = (freeX * (p?.floatX ?: 0.5f).coerceIn(0f, 1f)).toInt()
        val y = floor - kh - (freeY * (p?.floatY ?: 0f).coerceIn(0f, 1f)).toInt()
        keys.layout(x, y, x + kw, y + kh)
        val keysTop = y + top
        handle.set(x.toFloat(), keysTop - handleHeight, (x + kw).toFloat(), keysTop.toFloat())
        val bh = bar.measuredHeight
        bar.layout(x, (handle.top - bh).toInt(), x + kw, handle.top.toInt())
        invalidate()
    }

    /** The parts that take touches: the keys below their clear band, the handle, the bar if shown. */
    fun touchable(out: android.graphics.Region) {
        val r = Rect(keys.left, keys.top + keys.overlay.toInt(), keys.right, keys.bottom)
        out.set(r)
        out.union(Rect(handle.left.toInt(), handle.top.toInt(), handle.right.toInt(), handle.bottom.toInt()))
        if (bar.visibility == View.VISIBLE && bar.height > 0) out.union(Rect(bar.left, bar.top, bar.right, bar.bottom))
    }

    override fun onDraw(canvas: Canvas) {
        if (!floating) return
        // A band the colour of the keys' background, going on under them, and a mark on it.
        paint.color = keys.handleColor()
        canvas.drawRoundRect(handle.left, handle.top, handle.right, handle.bottom + 8 * mm, 3 * mm, 3 * mm, paint)
        paint.color = keys.handleMarkColor()
        val cx = handle.centerX(); val cy = handle.centerY()
        canvas.drawRoundRect(cx - 6 * mm, cy - 0.6f * mm, cx + 6 * mm, cy + 0.6f * mm, 0.6f * mm, 0.6f * mm, paint)
        // The grips: a corner mark at each end, like the corner of a window that can be
        // resized, its bend rounded like the keys' corners.
        paint.style = Paint.Style.STROKE
        paint.color = keys.handleMarkColor()
        paint.strokeWidth = 0.6f * mm
        paint.strokeCap = Paint.Cap.ROUND
        val m = 2.4f * mm; val bend = 1.3f * mm; val inset = 2.2f * mm
        for (side in intArrayOf(-1, 1)) {
            val gx = if (side < 0) handle.left + inset else handle.right - inset
            val gy = handle.top + inset
            corner.reset()
            corner.moveTo(gx - side * m, gy)
            corner.lineTo(gx - side * bend, gy)
            corner.quadTo(gx, gy, gx, gy + bend)
            corner.lineTo(gx, gy + m)
            canvas.drawPath(corner, paint)
        }
        paint.style = Paint.Style.FILL
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean =
        floating && e.actionMasked == MotionEvent.ACTION_DOWN && handle.contains(e.x, e.y)

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!floating) return false
        val p = placement ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!handle.contains(e.x, e.y)) return false
                resizing = when { grip(-1).contains(e.x, e.y) -> -1; grip(1).contains(e.x, e.y) -> 1; else -> 0 }
                dragging = true; dragX = e.rawX; dragY = e.rawY
            }
            MotionEvent.ACTION_MOVE -> if (dragging && resizing != 0) {
                // Outwards bigger, inwards smaller; the other side of the keys stays where it is.
                val base = baseWidth(width)
                val left = keys.left; val right = keys.right
                p.floatScale = (p.floatScale + resizing * (e.rawX - dragX) / base).coerceIn(MIN_SCALE, maxScale(width))
                val kw = (base * p.floatScale).toInt()
                val free = (width - kw).coerceAtLeast(1)
                p.floatX = ((if (resizing > 0) left else right - kw).toFloat() / free).coerceIn(0f, 1f)
                dragX = e.rawX; dragY = e.rawY
                keys.floatScale = p.floatScale
                requestLayout()
            } else if (dragging) {
                val freeX = (width - keys.measuredWidth).coerceAtLeast(1)
                val freeY = (height - keys.bottomInset - keys.measuredHeight - handleHeight.toInt() + keys.overlay.toInt()).coerceAtLeast(1)
                p.floatX = (p.floatX + (e.rawX - dragX) / freeX).coerceIn(0f, 1f)
                p.floatY = (p.floatY - (e.rawY - dragY) / freeY).coerceIn(0f, 1f)
                dragX = e.rawX; dragY = e.rawY
                place()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragging = false; resizing = 0 }
        }
        return true
    }

    companion object {
        const val MIN_SCALE = 0.6f
    }
}
