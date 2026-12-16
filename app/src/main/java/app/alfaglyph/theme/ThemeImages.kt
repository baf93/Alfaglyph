package app.alfaglyph.theme

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.max
import kotlin.math.min

/**
 * The pictures of a theme: one behind the whole keyboard, one per kind of key,
 * and one for any single key. All optional; a picture that cannot be read is
 * skipped and named in the theme's problems.
 */
class ThemeImages(
    val background: Bitmap?,
    val backgroundMode: Mode,
    val key: Slice?,
    val keyPressed: Slice?,
    val special: Slice?,
    val specialPressed: Slice?,
    val action: Slice?,
    val actionPressed: Slice?,
    /** Single keys by name: a character ("a", "è", ".") or a key's role ("shift", "enter", ...). */
    val single: Map<String, Bitmap>,
    /** False for pixel art: pictures are enlarged without blurring. */
    val smooth: Boolean = true,
) {
    enum class Mode { COVER, STRETCH, TILE }

    /** A picture stretched like a frame: its [edge] pixels at each side keep their shape; [FIT]: not stretched. */
    class Slice(val bitmap: Bitmap, val edge: Int)

    val isEmpty get() = background == null && key == null && special == null && action == null && single.isEmpty()

    companion object {
        val NONE = ThemeImages(null, Mode.COVER, null, null, null, null, null, null, emptyMap())

        /** Pictures are drawn as made for a 3× screen: 3 pixels of picture are 1 dp. */
        const val PICTURE_DENSITY = 3f
        const val FIT = -1

        /** Files larger than this are refused, so a theme cannot fill the memory. */
        const val MAX_FILE_BYTES = 2 * 1024 * 1024
        private const val MAX_BACKGROUND_SIDE = 2048
        private const val MAX_KEY_SIDE = 512
        private const val MAX_SINGLE_KEYS = 120

        val ROLES = listOf("shift", "delete", "enter", "space", "globe", "symbols", "symbols2", "letters")

        fun read(
            values: Map<String, String>,
            files: (String) -> ByteArray?,
            known: MutableSet<String>,
            problems: MutableList<String>,
        ): ThemeImages {
            fun bitmap(setting: String, maxSide: Int): Bitmap? {
                known += setting
                val name = values[setting] ?: return null
                return decode(name, files, maxSide) { problems += "$setting: $it" }
            }

            fun slice(setting: String): Slice? {
                val b = bitmap(setting, MAX_KEY_SIDE) ?: return null
                known += "$setting.edge"
                val raw = values["$setting.edge"]
                // "fit": the picture is shown whole, not stretched (round keys stay round).
                if (raw?.trim()?.lowercase() == "fit") return Slice(b, FIT)
                val edge = raw?.removeSuffix("px")?.trim()?.toIntOrNull()
                if (raw != null && (edge == null || edge < 0)) problems += "$setting.edge: \"$raw\" is not valid"
                // Keep at least one pixel in the middle to stretch.
                return Slice(b, (edge ?: 0).coerceIn(0, (min(b.width, b.height) - 1) / 2))
            }

            known += "background.image.mode"
            val mode = when (values["background.image.mode"]?.lowercase()) {
                null, "cover" -> Mode.COVER
                "stretch" -> Mode.STRETCH
                "tile" -> Mode.TILE
                else -> Mode.COVER.also { problems += "background.image.mode: use cover, stretch or tile" }
            }
            val single = LinkedHashMap<String, Bitmap>()
            for ((setting, _) in values) {
                if (!setting.startsWith("key[") || !setting.endsWith("]")) continue
                val name = setting.substring(4, setting.length - 1)
                if (name.isEmpty()) continue
                if (single.size >= MAX_SINGLE_KEYS) { problems += "too many single key pictures"; break }
                bitmap(setting, MAX_KEY_SIDE)?.let { single[name] = it }
            }
            return ThemeImages(
                background = bitmap("background.image", MAX_BACKGROUND_SIDE),
                backgroundMode = mode,
                key = slice("key.image"),
                keyPressed = slice("key.pressed.image"),
                special = slice("special.image"),
                specialPressed = slice("special.pressed.image"),
                action = slice("action.image"),
                actionPressed = slice("action.pressed.image"),
                single = single,
                smooth = Theme.choice(values, known, problems, "images.smooth", listOf("yes", "no"), "yes") == "yes",
            )
        }

        private fun decode(name: String, files: (String) -> ByteArray?, maxSide: Int, problem: (String) -> Unit): Bitmap? {
            if (!Theme.safeName(name)) { problem("\"$name\" must be a file next to the theme"); return null }
            val bytes = files(name) ?: run { problem("file \"$name\" not found"); return null }
            if (bytes.size > MAX_FILE_BYTES) { problem("\"$name\" is larger than 2 MB"); return null }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) { problem("\"$name\" is not a PNG, JPEG or WebP picture"); return null }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                ?: run { problem("\"$name\" could not be read"); null }
        }

        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        private fun FloatArray.roundAll() = FloatArray(size) { Math.round(this[it]).toFloat() }
        private val src = Rect()
        private val dst = RectF()

        /** A key's picture with its frame kept: [dp] is the screen's density, [tint] darkens a pressed key. */
        fun drawSlice(canvas: Canvas, slice: Slice, r: RectF, dp: Float, tint: Int = 0, smooth: Boolean = true) {
            paint.isFilterBitmap = smooth
            val b = slice.bitmap
            if (slice.edge == FIT) { drawFit(canvas, slice.bitmap, r, tint, smooth); return }
            paint.colorFilter = if (tint != 0) PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_ATOP) else null
            val e = slice.edge
            if (e == 0) {
                src.set(0, 0, b.width, b.height)
                canvas.drawBitmap(b, src, r, paint)
                paint.colorFilter = null
                return
            }
            // Size of the frame on screen, never more than half the key.
            val d = min(e * dp / PICTURE_DENSITY, min(r.width(), r.height()) / 2)
            val xs = intArrayOf(0, e, b.width - e, b.width)
            val ys = intArrayOf(0, e, b.height - e, b.height)
            // Whole pixels, so neighbouring pieces meet without a hairline between them.
            val xd = floatArrayOf(r.left, r.left + d, r.right - d, r.right).roundAll()
            val yd = floatArrayOf(r.top, r.top + d, r.bottom - d, r.bottom).roundAll()
            for (i in 0..2) for (j in 0..2) {
                if (xs[i + 1] <= xs[i] || ys[j + 1] <= ys[j]) continue
                src.set(xs[i], ys[j], xs[i + 1], ys[j + 1])
                dst.set(xd[i], yd[j], xd[i + 1], yd[j + 1])
                canvas.drawBitmap(b, src, dst, paint)
            }
            paint.colorFilter = null
        }

        /** A single key's picture, whole and centred in the key. */
        /** Where a whole picture lands inside [r], centred and not stretched. */
        fun fitRect(b: Bitmap, r: RectF, out: RectF) {
            val scale = min(r.width() / b.width, r.height() / b.height)
            val w = b.width * scale; val h = b.height * scale
            out.set(r.centerX() - w / 2, r.centerY() - h / 2, r.centerX() + w / 2, r.centerY() + h / 2)
        }

        fun drawFit(canvas: Canvas, b: Bitmap, r: RectF, tint: Int = 0, smooth: Boolean = true) {
            paint.isFilterBitmap = smooth
            paint.colorFilter = if (tint != 0) PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_ATOP) else null
            fitRect(b, r, dst)
            src.set(0, 0, b.width, b.height)
            canvas.drawBitmap(b, src, dst, paint)
            paint.colorFilter = null
        }

        fun drawBackground(canvas: Canvas, b: Bitmap, mode: Mode, width: Float, height: Float, dp: Float, smooth: Boolean = true) {
            paint.isFilterBitmap = smooth
            src.set(0, 0, b.width, b.height)
            when (mode) {
                Mode.STRETCH -> { dst.set(0f, 0f, width, height); canvas.drawBitmap(b, src, dst, paint) }
                Mode.COVER -> {
                    val scale = max(width / b.width, height / b.height)
                    val w = b.width * scale; val h = b.height * scale
                    dst.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
                    canvas.save(); canvas.clipRect(0f, 0f, width, height)
                    canvas.drawBitmap(b, src, dst, paint)
                    canvas.restore()
                }
                Mode.TILE -> {
                    val tile = Paint().apply { isFilterBitmap = smooth }
                    tile.shader = BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
                        setLocalMatrix(android.graphics.Matrix().apply { val s = dp / PICTURE_DENSITY; setScale(s, s) })
                    }
                    canvas.drawRect(0f, 0f, width, height, tile)
                }
            }
        }

        /** The colour laid over a pressed key that has no picture of its own for that state. */
        fun pressedTint(ink: Int): Int = Color.argb(
            0x40, Color.red(ink), Color.green(ink), Color.blue(ink),
        ).let { if (Color.luminance(ink) > 0.5f) it else Color.argb(0x40, 0, 0, 0) }
    }
}
