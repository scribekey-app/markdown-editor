package app.scribekey.ui.home.editor

import androidx.compose.ui.text.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A drag release is one [TextEdit], so every move here is checked as one applied splice. */
class ListItemMoveTest {

    /** Moves the item on the line that starts with [line], with the cursor at that line's start. */
    private fun move(source: String, line: String, by: Int): String? {
        val at = source.indexOf(line)
        return moveListItem(source, TextRange(at), at, by)?.applyTo(source)
    }

    @Test
    fun `an item moves up one`() {
        assertEquals("- b\n- a\n- c\n", move("- a\n- b\n- c\n", "- b", -1))
    }

    @Test
    fun `an item moves down one`() {
        assertEquals("- b\n- a\n- c\n", move("- a\n- b\n- c\n", "- a", 1))
    }

    @Test
    fun `the first item cannot move up`() {
        assertNull(move("- a\n- b\n", "- a", -1))
    }

    @Test
    fun `the last item cannot move down`() {
        assertNull(move("- a\n- b\n", "- b", 1))
    }

    @Test
    fun `a move of two positions is one edit either way`() {
        val source = "- a\n- b\n- c\n- d"
        assertEquals("- b\n- c\n- a\n- d", move(source, "- a", 2))
        assertEquals("- a\n- d\n- b\n- c", move(source, "- d", -2))
    }

    @Test
    fun `a move past the end of the run is refused`() {
        val source = "- a\n- b\n- c"
        assertNull(move(source, "- a", 3))
        assertNull(move(source, "- c", -3))
        assertNull(move(source, "- b", Int.MIN_VALUE))
        assertNull(move(source, "- b", Int.MAX_VALUE))
    }

    @Test
    fun `a move of zero is no edit`() {
        assertNull(move("- a\n- b", "- a", 0))
    }

    @Test
    fun `children move with their parent`() {
        val source = "- a\n  - a1\n  more a\n- b"
        assertEquals("- b\n- a\n  - a1\n  more a", move(source, "- a", 1))
    }

    @Test
    fun `a child cannot leave its parent`() {
        val source = "- a\n  - a1\n  - a2\n- b\n  - b1"
        assertNull(move(source, "  - a2", 1))
        assertNull(move(source, "  - a1", -1))
        assertNull(move(source, "  - b1", -1))
        assertEquals("- a\n  - a2\n  - a1\n- b\n  - b1", move(source, "  - a2", -1))
    }

    @Test
    fun `a top-level item jumps a sibling's whole block`() {
        val source = "- a\n- b\n  - b1\n  - b2\n- c"
        assertEquals("- b\n  - b1\n  - b2\n- a\n- c", move(source, "- a", 1))
        assertEquals("- a\n- c\n- b\n  - b1\n  - b2", move(source, "- c", -1))
    }

    @Test
    fun `a blank line ends the run`() {
        val source = "- a\n- b\n\n- c"
        assertNull(move(source, "- b", 1))
        assertNull(move(source, "- c", -1))
    }

    @Test
    fun `a heading ends the run`() {
        val source = "- a\n## Next\n- b"
        assertNull(move(source, "- a", 1))
        assertNull(move(source, "- b", -1))
    }

    @Test
    fun `a fenced block is not a list and is not crossed`() {
        val source = "- a\n```\n- x\n```\n- b"
        assertNull(move(source, "- x", -1))
        assertNull(move(source, "- a", 1))
        assertNull(move(source, "- b", -1))
    }

    @Test
    fun `a ticked box stays ticked`() {
        assertEquals("- [ ] b\n- [x] a", move("- [x] a\n- [ ] b", "- [x] a", 1))
    }

    @Test
    fun `numbers stay in position`() {
        assertEquals("1. c\n2. a\n3. b\n", move("1. a\n2. b\n3. c\n", "3. c", -2))
        assertEquals("1) b\n2) a\n3) c", move("1) a\n2) b\n3) c", "1) a", 1))
    }

    @Test
    fun `each position keeps its own delimiter`() {
        assertEquals("1. b\n2) a", move("1. a\n2) b", "1. a", 1))
    }

    @Test
    fun `the last line without a newline moves both ways`() {
        assertEquals("- a\n- c\n- b", move("- a\n- b\n- c", "- c", -1))
        assertEquals("- a\n- c\n- b", move("- a\n- b\n- c", "- b", 1))
    }

    @Test
    fun `the selection follows the item`() {
        val source = "- alpha\n- beta\n- gamma"
        val selection = TextRange(source.indexOf("eta"), source.indexOf("eta") + 2)
        val edit = moveListItem(source, selection, source.indexOf("- beta"), 1)!!
        val result = edit.applyTo(source)
        assertEquals("- alpha\n- gamma\n- beta", result)
        assertEquals("et", result.substring(edit.selection.min, edit.selection.max))
    }

    @Test
    fun `a selection outside the span stays put`() {
        val source = "Notes\n- a\n- b"
        val edit = moveListItem(source, TextRange(2), source.indexOf("- b"), -1)!!
        assertEquals(TextRange(2), edit.selection.toTextRange())
    }

    @Test
    fun `a line that is not a list item is not moved`() {
        assertNull(move("Notes\n- a\n- b", "Notes", 1))
        assertNull(move("- a\n  more a\n- b", "  more a", 1))
    }

    @Test
    fun `a selection across two items rests on the moved item`() {
        val source = "- a\n- b"
        val edit = moveListItem(source, TextRange(2, 6), at = 0, by = 1)!!

        assertEquals("- b\n- a", edit.applyTo(source))
        assertEquals(TextRange(4), edit.selection.toTextRange())
    }
}
