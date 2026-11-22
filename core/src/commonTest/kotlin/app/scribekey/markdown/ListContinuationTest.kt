package app.scribekey.ui.home.editor

import androidx.compose.ui.text.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Enter is the only key in the editor that does more than insert what was pressed, so these read as
 * the whole keystroke: the text before, the newline the field inserted, and the splice on top.
 */
class ListContinuationTest {

    /** What the field holds after enter is pressed at [caret] and the continuation has run. */
    private fun typeEnter(before: String, caret: Int): String {
        val withNewline = before.replaceRange(caret, caret, "\n")
        val edit = listContinuation(before, caret) ?: return withNewline
        return edit.applyTo(withNewline)
    }

    @Test
    fun `enter at the end of a bullet starts the next one`() {
        assertEquals("- alpha\n- ", typeEnter("- alpha", 7))
    }

    @Test
    fun `enter at the end of a numbered item counts on`() {
        assertEquals("1. alpha\n2. ", typeEnter("1. alpha", 8))
        assertEquals("1. alpha\n2. beta\n3. ", typeEnter("1. alpha\n2. beta", 16))
    }

    @Test
    fun `the cursor lands after the marker it just wrote`() {
        val edit = listContinuation("- alpha", 7)
        assertEquals(TextRange(10), edit?.selection?.toTextRange())
    }

    @Test
    fun `enter on an empty item ends the list instead of extending it`() {
        assertEquals("- alpha\n", typeEnter("- alpha\n- ", 10))
        assertEquals("1. alpha\n", typeEnter("1. alpha\n2. ", 12))
    }

    @Test
    fun `the cursor lands on the emptied line, not the line above it`() {
        val edit = listContinuation("- alpha\n- ", 10)
        assertEquals(TextRange(8), edit?.selection?.toTextRange())
    }

    @Test
    fun `two presses of enter leave a list and one blank line, and no marker`() {
        val afterFirst = typeEnter("- alpha", 7)
        assertEquals("- alpha\n", typeEnter(afterFirst, afterFirst.length))
    }

    @Test
    fun `enter mid-item carries the rest of the line into the next one`() {
        assertEquals("- al\n- pha", typeEnter("- alpha", 4))
    }

    @Test
    fun `body text, headings and plain lines are left alone`() {
        assertEquals("alpha\n", typeEnter("alpha", 5))
        assertEquals("## alpha\n", typeEnter("## alpha", 8))
        assertNull(listContinuation("alpha", 5))
    }

    @Test
    fun `a bullet keeps the character the document already uses`() {
        assertEquals("* alpha\n* ", typeEnter("* alpha", 7))
        assertEquals("  - alpha\n  - ", typeEnter("  - alpha", 9))
    }

    @Test
    fun `enter inside the marker only breaks the line`() {
        assertNull(listContinuation("- alpha", 1))
    }

    /** What the field holds after backspace is pressed at [caret] and the marker rule has run. */
    private fun typeBackspace(before: String, caret: Int): String {
        val deleted = before.removeRange(caret - 1, caret)
        val edit = listMarkerBackspace(before, TextRange(caret - 1, caret)) ?: return deleted
        return edit.applyTo(deleted)
    }

    @Test
    fun `backspace at the start of an item's text takes the whole marker`() {
        assertEquals("todo", typeBackspace("- [ ] todo", 6))
        assertEquals("alpha\n- beta", typeBackspace("- alpha\n- beta", 2))
        assertEquals("1. alpha\nbeta", typeBackspace("1. alpha\n2. beta", 12))
    }

    @Test
    fun `backspace on a marker keeps the indentation and leaves the cursor at the text`() {
        assertEquals("  todo", typeBackspace("  - [x] todo", 8))
        assertEquals(TextRange(2), listMarkerBackspace("  - [x] todo", TextRange(7, 8))?.selection?.toTextRange())
    }

    @Test
    fun `backspace anywhere else deletes one character`() {
        assertNull(listMarkerBackspace("- alpha", TextRange(3, 4)))
        assertNull(listMarkerBackspace("- alpha", TextRange(0, 1)))
        assertNull(listMarkerBackspace("## alpha", TextRange(2, 3)))
        assertNull(listMarkerBackspace("- alpha", TextRange(0, 2)))
    }
}
