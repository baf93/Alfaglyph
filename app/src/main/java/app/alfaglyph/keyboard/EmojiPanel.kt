package app.alfaglyph.keyboard

import android.content.res.AssetManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.widget.OverScroller
import app.alfaglyph.theme.Theme
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * The emoji page, drawn in place of the keys: a grid that scrolls through every category,
 * a bar below with the categories, ABC and delete. Long press an emoji with skin tones
 * to choose one. Recently used emoji come first.
 */
class EmojiPanel(private val view: KeyboardView, assets: AssetManager) {

    interface Host {
        fun onEmoji(emoji: String)
        fun onEmojiDelete()
        fun onEmojiClose()
        /** The magnifier: search emoji by typing a word on the letters. */
        fun onEmojiSearch()
        /** Recently used emoji, most recent first. */
        val recentEmoji: List<String>
    }

    private class Group(val name: String, val icon: String, val items: List<List<String>>)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val shape = Paint(Paint.ANTI_ALIAS_FLAG)

    /** All the groups the phone can draw; the first one, recent, is filled when shown. */
    private val groups: List<Group> = load(assets)
    private var recent = Group(RECENT, "🕘", emptyList())

    /** Each emoji with skin tones (base and five tones), by any of its forms. */
    private val toned: Map<String, List<String>> by lazy {
        HashMap<String, List<String>>().also { m -> for (g in groups) for (i in g.items) if (i.size == 6) for (e in i) m[e] = i }
    }

    /** Which skin tone [emoji] has: 1 to 5, or 0 for none. */
    fun toneOf(emoji: String): Int = toned[emoji]?.indexOf(emoji)?.coerceAtLeast(0) ?: 0

    /** [emoji] with skin [tone] (1 to 5), if it has tones; else as it is. */
    fun withTone(emoji: String, tone: Int): String = toned[emoji]?.getOrNull(tone) ?: emoji
    private val all get() = listOf(recent) + groups

    // Geometry, set by layout().
    private val area = RectF()
    private val bar = RectF()
    private var cell = 1f
    private var columns = 8
    /** The first row of each group, and the row count, in the scrolling list. */
    private var starts = IntArray(0)
    private var totalRows = 0
    private var scroll = 0f
    private var maxScroll = 0f
    private val scroller = OverScroller(view.context)

    // Touch.
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var dragging = false
    private var pressed: List<String>? = null
    private var variants: List<String>? = null
    private var variantRect = RectF()
    private var variantIndex = 0
    private var velocity: android.view.VelocityTracker? = null
    private var deleting = false

    private val longPress = Runnable {
        val p = pressed ?: return@Runnable
        if (p.size > 1 && !dragging) { variants = p; variantIndex = 0; placeVariants(); view.invalidate() }
    }
    private val repeatDelete = object : Runnable {
        override fun run() {
            if (!deleting) return
            host?.onEmojiDelete()
            view.postDelayed(this, 60)
        }
    }

    var host: Host? = null

    fun layout(left: Float, top: Float, right: Float, bottom: Float, rowHeight: Float) {
        val barH = rowHeight * 0.85f
        area.set(left, top, right, bottom - barH)
        bar.set(left, bottom - barH, right, bottom)
        columns = max(7, ((right - left) / (rowHeight * 0.75f)).toInt())
        cell = (right - left) / columns
        refresh()
    }

    /** Back to the top: the recent emoji, or the first group. */
    fun toTop() { scroller.forceFinished(true); scroll = 0f }

    /** Re-reads the recent emoji and recomputes where each group starts. */
    fun refresh() {
        recent = Group(RECENT, "🕘", (host?.recentEmoji ?: emptyList()).map { listOf(it) })
        val list = all
        starts = IntArray(list.size)
        var row = 0
        for ((i, g) in list.withIndex()) {
            starts[i] = row
            row += ceil(g.items.size / columns.toFloat()).toInt()
        }
        totalRows = row
        maxScroll = max(0f, totalRows * cell - area.height())
        scroll = scroll.coerceIn(0f, maxScroll)
    }

    fun draw(canvas: Canvas, t: Theme) {
        if (scroller.computeScrollOffset()) {
            scroll = scroller.currY.toFloat().coerceIn(0f, maxScroll)
            view.postInvalidateOnAnimation()
        }
        val list = all
        canvas.save()
        canvas.clipRect(area)
        paint.textSize = cell * 0.62f
        paint.color = 0xFF000000.toInt() // emoji draw in their own colours; only the alpha counts
        val firstRow = (scroll / cell).toInt()
        val lastRow = ((scroll + area.height()) / cell).toInt()
        for ((gi, g) in list.withIndex()) {
            val start = starts[gi]
            val rows = ceil(g.items.size / columns.toFloat()).toInt()
            if (start > lastRow || start + rows < firstRow) continue
            for ((i, item) in g.items.withIndex()) {
                val r = start + i / columns
                if (r < firstRow || r > lastRow) continue
                val cx = area.left + (i % columns + 0.5f) * cell
                val cy = area.top + r * cell - scroll + cell / 2
                if (item === pressed && variants == null && !dragging) {
                    shape.color = t.keyPressed
                    canvas.drawRoundRect(cx - cell * 0.46f, cy - cell * 0.46f, cx + cell * 0.46f, cy + cell * 0.46f, cell * 0.2f, cell * 0.2f, shape)
                }
                canvas.drawText(item[0], cx, cy - (paint.ascent() + paint.descent()) / 2, paint)
                if (item.size > 1) { // a small corner mark: this one has skin tones
                    shape.color = t.keyHint
                    canvas.drawCircle(cx + cell * 0.36f, cy + cell * 0.36f, cell * 0.035f, shape)
                }
            }
        }
        canvas.restore()

        // The bar: ABC, search, the groups, delete.
        val slots = list.size + 3
        val w = bar.width() / slots
        val current = currentGroup()
        paint.textSize = bar.height() * 0.42f
        paint.color = t.specialText
        for (i in 0 until slots) {
            val cx = bar.left + (i + 0.5f) * w
            val cy = bar.centerY()
            when (i) {
                0 -> {
                    paint.textSize = bar.height() * 0.3f
                    // Narrow slots (many groups): small enough to leave room before the lens.
                    val tw = paint.measureText("ABC")
                    if (tw > w * 0.7f) paint.textSize *= w * 0.7f / tw
                    canvas.drawText("ABC", cx, cy - (paint.ascent() + paint.descent()) / 2, paint)
                    paint.textSize = bar.height() * 0.42f
                }
                1 -> Icons.search(canvas, shape, cx, cy, bar.height() * 0.5f, t.specialText)
                slots - 1 -> Icons.delete(canvas, shape, cx, cy, bar.height() * 0.5f, t.specialText)
                else -> {
                    if (i - 2 == current) {
                        shape.reset(); shape.isAntiAlias = true; shape.color = t.keyPressed
                        canvas.drawRoundRect(cx - w * 0.42f, bar.top + bar.height() * 0.12f, cx + w * 0.42f, bar.bottom - bar.height() * 0.12f, w * 0.25f, w * 0.25f, shape)
                    }
                    paint.alpha = if (i - 2 == current) 255 else 150
                    canvas.drawText(list[i - 2].icon, cx, cy - (paint.ascent() + paint.descent()) / 2, paint)
                    paint.alpha = 255
                }
            }
        }
        shape.reset(); shape.isAntiAlias = true

        variants?.let { v ->
            shape.color = t.popup
            canvas.drawRoundRect(variantRect, cell * 0.25f, cell * 0.25f, shape)
            paint.textSize = cell * 0.62f
            paint.color = 0xFF000000.toInt()
            for ((i, e) in v.withIndex()) {
                val cx = variantRect.left + (i + 0.5f) * cell
                if (i == variantIndex) {
                    shape.color = t.popupSelected
                    canvas.drawRoundRect(cx - cell * 0.46f, variantRect.top + cell * 0.04f, cx + cell * 0.46f, variantRect.bottom - cell * 0.04f, cell * 0.2f, cell * 0.2f, shape)
                }
                canvas.drawText(e, cx, variantRect.centerY() - (paint.ascent() + paint.descent()) / 2, paint)
            }
        }
    }

    private fun currentGroup(): Int {
        val row = (scroll / cell + 0.5f).toInt()
        var g = 0
        for (i in starts.indices) if (starts[i] <= row && all[i].items.isNotEmpty()) g = i
        // At the very bottom the last group is the one in view.
        if (scroll >= maxScroll - 1 && maxScroll > 0) g = starts.size - 1
        return g
    }

    private fun itemAt(x: Float, y: Float): List<String>? {
        if (!area.contains(x, y)) return null
        val r = ((y - area.top + scroll) / cell).toInt()
        val c = ((x - area.left) / cell).toInt().coerceIn(0, columns - 1)
        val list = all
        for (gi in list.indices.reversed()) {
            if (starts[gi] <= r) {
                val i = (r - starts[gi]) * columns + c
                return list[gi].items.getOrNull(i)
            }
        }
        return null
    }

    private fun placeVariants() {
        val v = variants ?: return
        val w = v.size * cell
        val left = (downX - w / 2).coerceIn(area.left, max(area.left, area.right - w))
        val top = max(area.top - cell * 0.5f, downY - cell * 1.6f)
        variantRect.set(left, top, left + w, top + cell)
    }

    /** What is under (x, y), in words, for TalkBack (which says an emoji by its name). */
    fun describe(x: Float, y: Float): String? {
        val c = view.context
        if (bar.contains(x, y)) {
            val list = all
            val slots = list.size + 3
            val i = ((x - bar.left) / (bar.width() / slots)).toInt().coerceIn(0, slots - 1)
            return when (i) {
                0 -> c.getString(app.alfaglyph.R.string.a11y_letters)
                1 -> c.getString(app.alfaglyph.R.string.a11y_emoji_search)
                slots - 1 -> c.getString(app.alfaglyph.R.string.a11y_delete)
                else -> list[i - 2].icon
            }
        }
        return itemAt(x, y)?.firstOrNull()
    }

    fun onTouch(e: MotionEvent, x: Float, y: Float) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.forceFinished(true)
                downX = x; downY = y; lastY = y; dragging = false
                velocity?.recycle(); velocity = android.view.VelocityTracker.obtain().also { it.addMovement(e) }
                if (bar.contains(x, y)) { barDown(x); return }
                pressed = itemAt(x, y)
                if (pressed != null) view.postDelayed(longPress, 400)
                view.invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(e)
                if (deleting) return
                val v = variants
                if (v != null) {
                    variantIndex = ((x - variantRect.left) / cell).toInt().coerceIn(0, v.size - 1)
                    view.invalidate(); return
                }
                if (!dragging && abs(y - downY) > cell * 0.25f) { dragging = true; view.removeCallbacks(longPress) }
                if (dragging) {
                    scroll = (scroll - (y - lastY)).coerceIn(0f, maxScroll)
                    view.invalidate()
                }
                lastY = y
            }
            MotionEvent.ACTION_UP -> {
                view.removeCallbacks(longPress)
                if (deleting) { deleting = false; view.removeCallbacks(repeatDelete); return }
                val v = variants
                if (v != null) {
                    host?.onEmoji(v[variantIndex])
                } else if (dragging) {
                    velocity?.let {
                        it.addMovement(e); it.computeCurrentVelocity(1000)
                        scroller.fling(0, scroll.toInt(), 0, -it.yVelocity.toInt(), 0, 0, 0, maxScroll.toInt())
                    }
                } else {
                    pressed?.let { host?.onEmoji(it[0]) }
                }
                pressed = null; variants = null; dragging = false
                view.invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                view.removeCallbacks(longPress); deleting = false; view.removeCallbacks(repeatDelete)
                pressed = null; variants = null; dragging = false; view.invalidate()
            }
        }
    }

    private fun barDown(x: Float) {
        val list = all
        val slots = list.size + 3
        val i = ((x - bar.left) / (bar.width() / slots)).toInt().coerceIn(0, slots - 1)
        when (i) {
            0 -> host?.onEmojiClose()
            1 -> host?.onEmojiSearch()
            slots - 1 -> { deleting = true; host?.onEmojiDelete(); view.postDelayed(repeatDelete, 400) }
            else -> {
                scroller.forceFinished(true)
                scroll = (starts[i - 2] * cell).coerceIn(0f, maxScroll)
                view.invalidate()
            }
        }
    }

    companion object {
        private const val RECENT = "recent"

        private fun load(assets: AssetManager): List<Group> {
            val icons = mapOf(
                "smileys" to "😀", "people" to "👋", "nature" to "🐻", "food" to "🍔", "travel" to "🚗",
                "activities" to "⚽", "objects" to "💡", "symbols" to "🔣", "flags" to "🏳️",
            )
            val probe = Paint()
            val out = ArrayList<Group>()
            var name: String? = null
            var items = ArrayList<List<String>>()
            fun close() { name?.let { n -> if (items.isNotEmpty()) out += Group(n, icons[n] ?: "•", items) } }
            assets.open("emoji/emoji.txt").bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (line.startsWith("#") || line.isBlank()) continue
                    if (line.startsWith("[")) { close(); name = line.trim('[', ']'); items = ArrayList(); continue }
                    // Only what the phone's font can draw as one picture.
                    val all = line.split(' ').filter { probe.hasGlyph(it) }
                    if (all.isNotEmpty()) items += all
                }
            }
            close()
            return out
        }
    }
}
