package app.alfaglyph.ime

import android.view.inputmethod.ExtractedText
import android.view.inputmethod.InputConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class EditHistoryTest {

    /** An editor holding [text], with the few calls the history makes. */
    private class Editor {
        val text = StringBuilder()
        var selStart = 0
        var selEnd = 0

        fun type(s: String) { text.replace(selStart, selEnd, s); selStart += s.length; selEnd = selStart }
        fun deleteBack(n: Int) { text.delete(selStart - n, selStart); selStart -= n; selEnd = selStart }

        val connection: InputConnection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader, arrayOf(InputConnection::class.java),
        ) { _, m, args ->
            when (m.name) {
                "getExtractedText" -> ExtractedText().also {
                    it.text = text.toString(); it.startOffset = 0; it.selectionStart = selStart; it.selectionEnd = selEnd
                }
                "setSelection" -> { selStart = args[0] as Int; selEnd = args[1] as Int; true }
                "commitText" -> { type(args[0].toString()); true }
                else -> if (m.returnType == Boolean::class.javaPrimitiveType) true else null
            }
        } as InputConnection
    }

    @Test fun undoAndRedoAWord() {
        val e = Editor()
        val h = EditHistory({ e.connection }, { true })
        h.begin(EditHistory.Kind.WRITE); e.type("ciao "); h.end()
        h.begin(EditHistory.Kind.WRITE); e.type("mondo "); h.end()
        assertTrue(h.undo())
        assertEquals("ciao ", e.text.toString())
        assertTrue(h.redo())
        assertEquals("ciao mondo ", e.text.toString())
    }

    @Test fun deletionsAreOneStep() {
        val e = Editor()
        val h = EditHistory({ e.connection }, { true })
        h.begin(EditHistory.Kind.WRITE); e.type("ciao mondo"); h.end()
        h.begin(EditHistory.Kind.DELETE); e.deleteBack(1); e.deleteBack(1); e.deleteBack(1)
        assertTrue(h.undo()) // ends the open step, then undoes it
        assertEquals("ciao mondo", e.text.toString())
    }

    @Test fun nothingKeptInPasswordFields() {
        val e = Editor()
        val h = EditHistory({ e.connection }, { false })
        h.begin(EditHistory.Kind.WRITE); e.type("secret"); h.end()
        h.begin(EditHistory.Kind.DELETE); e.deleteBack(2); h.end()
        assertFalse(h.undo())
        assertEquals("secr", e.text.toString())
    }

    @Test fun writingAfterUndoDropsRedo() {
        val e = Editor()
        val h = EditHistory({ e.connection }, { true })
        h.begin(EditHistory.Kind.WRITE); e.type("uno "); h.end()
        h.undo()
        h.begin(EditHistory.Kind.WRITE); e.type("due "); h.end()
        assertFalse(h.redo())
        assertEquals("due ", e.text.toString())
    }
}
