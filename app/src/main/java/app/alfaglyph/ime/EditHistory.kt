package app.alfaglyph.ime

import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

/**
 * The keyboard's own history of what it changed in the text (many apps keep none, or do
 * not offer it to keyboards): the last [MAX_STEPS] steps. A step is a word written (with
 * its correction and the space or mark after it), a run of deletions, a swiped word, a
 * suggestion, a paste. Undo goes one step back, redo one forward; writing after an undo
 * drops the steps that were undone.
 *
 * Each step is found by comparing the text before and after it (the editor's own copy,
 * read with getExtractedText), so it holds whatever the keyboard did, corrections included.
 *
 * [connection] gives the editor now; [allowed] is false where nothing may be kept (password
 * fields: not even for undo).
 */
class EditHistory(
    private val connection: () -> InputConnection?,
    private val allowed: () -> Boolean,
) {
    enum class Kind { WRITE, DELETE }

    private class Step(val start: Int, val removed: String, val inserted: String)
    private class Snapshot(val text: String, val start: Int)

    private val steps = ArrayList<Step>()
    private var at = 0 // steps before this are done; from here on, undone
    private var openKind: Kind? = null
    private var openSnapshot: Snapshot? = null
    private var replaying = false

    /** Another field: nothing of the last one applies. */
    fun clear() {
        steps.clear(); at = 0; openKind = null; openSnapshot = null
    }

    /** Starts (or continues) a step of this kind; a step of another kind ends the open one. */
    fun begin(kind: Kind) {
        if (replaying || !allowed()) return
        if (openKind != null && openKind != kind) end()
        if (openKind == null) {
            openSnapshot = snapshot() ?: return
            openKind = kind
        }
    }

    /** Ends the open step: what changed since it began becomes one step of the history. */
    fun end() {
        val before = openSnapshot
        openKind = null; openSnapshot = null
        if (before == null || replaying) return
        val after = snapshot() ?: return
        if (before.start != after.start) return // a text too long to compare whole: no step
        val a = before.text; val b = after.text
        var p = 0
        while (p < a.length && p < b.length && a[p] == b[p]) p++
        var q = 0
        while (q < a.length - p && q < b.length - p && a[a.length - 1 - q] == b[b.length - 1 - q]) q++
        val removed = a.substring(p, a.length - q)
        val inserted = b.substring(p, b.length - q)
        if (removed.isEmpty() && inserted.isEmpty()) return
        while (steps.size > at) steps.removeAt(steps.size - 1) // writing drops what was undone
        steps += Step(before.start + p, removed, inserted)
        if (steps.size > MAX_STEPS) steps.removeAt(0)
        at = steps.size
    }

    /** One step back; false if there is none of ours (the app may have its own). */
    fun undo(): Boolean {
        end()
        if (at == 0) return false
        val step = steps[at - 1]
        if (replaceAt(step.start, step.inserted, step.removed)) at--
        else clear() // the text changed in other ways: the history no longer fits
        return true
    }

    /** One step forward again; false if nothing was undone. */
    fun redo(): Boolean {
        end()
        if (at >= steps.size) return false
        val step = steps[at]
        if (replaceAt(step.start, step.removed, step.inserted)) at++
        else clear()
        return true
    }

    private fun snapshot(): Snapshot? {
        val ic = connection() ?: return null
        val et = ic.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = REACH }, 0) ?: return null
        val text = et.text?.toString() ?: return null
        return Snapshot(text, et.startOffset)
    }

    /** Replaces [old] at [start] with [new]; false if the text there is no longer [old]. */
    private fun replaceAt(start: Int, old: String, new: String): Boolean {
        val ic = connection() ?: return false
        val now = snapshot() ?: return false
        val from = start - now.start
        if (from < 0 || from + old.length > now.text.length || now.text.substring(from, from + old.length) != old) return false
        replaying = true
        ic.beginBatchEdit()
        ic.setSelection(start, start + old.length)
        ic.commitText(new, 1)
        ic.endBatchEdit()
        replaying = false
        return true
    }

    companion object {
        /** Steps kept for undo. */
        private const val MAX_STEPS = 30
        /** Undo works on texts up to this long (read whole to compare). */
        private const val REACH = 20_000
    }
}
