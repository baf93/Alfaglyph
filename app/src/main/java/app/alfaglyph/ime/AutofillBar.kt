package app.alfaglyph.ime

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.inline.InlinePresentationSpec
import android.annotation.TargetApi
import app.alfaglyph.keyboard.KeyboardView
import app.alfaglyph.theme.Theme

/**
 * Suggestions of the user's password manager (1Password, Bitwarden, Google...) for login
 * fields, shown as chips over the strip (Android 11+). The keyboard never sees the
 * passwords: each chip is drawn by the password manager in its own view, and a tap fills
 * the field through Android's autofill.
 */
class AutofillBar(private val context: Context) {
    private val chips = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    /** Laid over the keyboard view, as tall as its strip. */
    val view = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        visibility = View.GONE
        addView(chips, android.view.ViewGroup.LayoutParams(WRAP_CONTENT, MATCH_PARENT))
    }

    private var round = 0
    /** The chip height asked for in the last request: the chips must be inflated at it. */
    var asked = 0

    private fun px(dp: Float) = (dp * context.resources.displayMetrics.density).toInt()
    private fun chipHeight(v: KeyboardView) = (v.stripHeight * 0.74f).toInt().coerceAtLeast(px(32f))

    /**
     * What the keyboard asks the password manager for, in [theme]. [v] is null when Android
     * asks before the keyboard is first drawn: the chips then get the usual strip height.
     */
    @TargetApi(30)
    fun request(v: KeyboardView?, theme: Theme): InlineSuggestionsRequest {
        val h = if (v != null && v.stripHeight > 0f) chipHeight(v) else px(36f)
        asked = h
        val spec = InlinePresentationSpec.Builder(
            Size(px(48f), h), Size(context.resources.displayMetrics.widthPixels * 2 / 3, h),
        ).setStyle(style(theme)).build()
        return InlineSuggestionsRequest.Builder(listOf(spec)).setMaxSuggestionCount(6).build()
    }

    @TargetApi(30)
    fun show(v: KeyboardView, response: InlineSuggestionsResponse): Boolean {
        val list = response.inlineSuggestions
        val now = ++round
        chips.removeAllViews()
        if (list.isEmpty()) { view.visibility = View.GONE; v.stripCovered = false; return true }
        val h = asked.takeIf { it > 0 } ?: chipHeight(v)
        val views = arrayOfNulls<View>(list.size)
        var left = list.size
        // Pinned ones (the manager's own button) go last; each inflates on its own: show them when all are ready.
        val order = list.indices.sortedBy { if (list[it].info.isPinned) 1 else 0 }
        for (i in order) {
            // A chip the manager cannot draw at this size is left out, never a crash of the keyboard.
            val ok = runCatching { list[i].inflate(context, Size(WRAP_CONTENT, h), context.mainExecutor) { chip ->
                views[i] = chip
                if (--left == 0 && now == round) {
                    for (j in order) views[j]?.let { c ->
                        // The chip comes sized by the password manager: keep that size, add the margins.
                        val size = c.layoutParams ?: android.view.ViewGroup.LayoutParams(WRAP_CONTENT, h)
                        chips.addView(c, LinearLayout.LayoutParams(size).apply { marginStart = px(4f); marginEnd = px(4f) })
                    }
                    view.setBackgroundColor(v.currentTheme.strip.takeIf { Color.alpha(it) == 255 } ?: v.currentTheme.background)
                    (view.layoutParams as FrameLayout.LayoutParams).apply {
                        topMargin = v.overlay.toInt(); height = v.stripHeight.toInt()
                    }
                    view.requestLayout()
                    view.visibility = if (chips.childCount > 0) View.VISIBLE else View.GONE
                    v.stripCovered = chips.childCount > 0
                }
            } }.isSuccess
            if (!ok && --left == 0 && now == round) view.visibility = View.GONE
        }
        return true
    }

    /**
     * The look asked of the password manager's chips, in the format of AndroidX's
     * autofill.inline v1 (the format the managers read; built by hand, no library).
     */
    private fun style(t: Theme): Bundle {
        fun view(marker: String) = Bundle().apply { putBoolean(marker, true) }
        val chip = view("view_style").apply {
            putInt("background_color", t.key)
            putIntArray("padding", intArrayOf(px(12f), 0, px(12f), 0))
        }
        val title = view("text_view_style").apply {
            putInt("text_color", t.keyText); putFloat("text_size", 15f)
        }
        val subtitle = view("text_view_style").apply {
            putInt("text_color", t.keyHint); putFloat("text_size", 12f)
            putIntArray("layout_margin", intArrayOf(px(6f), 0, 0, 0))
        }
        val icon = view("image_view_style").apply {
            putInt("image_max_width", px(20f)); putInt("image_max_height", px(20f))
            putIntArray("layout_margin", intArrayOf(0, 0, px(6f), 0))
        }
        val v1 = view("style_v1").apply {
            putBundle("chip_style", chip)
            putBundle("title_style", title)
            putBundle("subtitle_style", subtitle)
            putBundle("start_icon_style", icon)
            putBundle("end_icon_style", icon)
            putBundle("single_icon_chip_style", chip)
            putBundle("single_icon_chip_icon_style", icon)
        }
        return Bundle().apply {
            putStringArrayList("androidx.autofill.inline.ui.version:key", arrayListOf("androidx.autofill.inline.ui.version:v1"))
            putBundle("androidx.autofill.inline.ui.version:v1", v1)
        }
    }
}
