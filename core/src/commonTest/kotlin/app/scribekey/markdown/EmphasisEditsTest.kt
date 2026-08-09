package app.scribekey.ui.home.editor

import androidx.compose.ui.text.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every control is a toggle, so the load-bearing property is that applying one twice returns the
 * source byte-for-byte. Anything else means a user pressing a button to undo what they just did
 * gets a transcript that is subtly not what they started with.
 */
class MarkdownEditsTest {

    private fun apply(source: String, edit: TextEdit) = edit.applyTo(source)

    @Test
    fun `heading applies to the paragraph under a collapsed cursor`() {
        val source = "Standup notes"
        assertEquals("## Standup notes", apply(source, setHeading(source, TextRange(4), 2)))
    }

    @Test
    fun `every level the picker offers writes its own marker`() {
        HEADING_LEVELS.forEach { level ->
            val marker = "#".repeat(level)
            assertEquals("$marker Standup", apply("Standup", setHeading("Standup", TextRange(2), level)))
        }
    }

    @Test
    fun `the picker writes the level it names, whatever the line reads as now`() {
        assertEquals("# Standup", apply("### Standup", setHeading("### Standup", TextRange(6), 1)))
        assertEquals("### Standup", apply("Standup", setHeading("Standup", TextRange(2), 3)))
        assertEquals("Standup", apply("# Standup", clearBlock("# Standup", TextRange(4))))
    }

    @Test
    fun `heading replaces a bullet marker rather than stacking on it`() {
        val source = "- Standup notes"
        assertEquals("## Standup notes", apply(source, setHeading(source, TextRange(5), 2)))
    }

    @Test
    fun `heading only touches the cursor's own line`() {
        val source = "one\ntwo\nthree"
        assertEquals("one\n## two\nthree", apply(source, setHeading(source, TextRange(5), 2)))
    }

    @Test
    fun `bullets number nothing and numbers count from one`() {
        val source = "alpha\nbeta\ngamma"
        val selection = TextRange(0, source.length)
        assertEquals("- alpha\n- beta\n- gamma", apply(source, toggleBlock(source, selection, BlockKind.Bullet)))
        assertEquals(
            "1. alpha\n2. beta\n3. gamma",
            apply(source, toggleBlock(source, selection, BlockKind.Numbered)),
        )
    }

    @Test
    fun `applying a list to a list removes it`() {
        val source = "- alpha\n- beta"
        val selection = TextRange(0, source.length)
        assertEquals("alpha\nbeta", apply(source, toggleBlock(source, selection, BlockKind.Bullet)))
    }

    @Test
    fun `a mixed selection becomes uniform rather than toggling off`() {
        val source = "- alpha\nbeta"
        val selection = TextRange(0, source.length)
        assertEquals("- alpha\n- beta", apply(source, toggleBlock(source, selection, BlockKind.Bullet)))
    }

    @Test
    fun `numbering replaces bullets in place`() {
        val source = "- alpha\n- beta"
        val selection = TextRange(0, source.length)
        assertEquals("1. alpha\n2. beta", apply(source, toggleBlock(source, selection, BlockKind.Numbered)))
    }

    @Test
    fun `a block toggle over three lines is one splice`() {
        val source = "alpha\nbeta\ngamma"
        val edit = toggleBlock(source, TextRange(0, source.length), BlockKind.Bullet)
        assertEquals(0, edit.start)
        assertEquals(source.length, edit.end)
    }

    @Test
    fun `bold wraps the word under a collapsed cursor`() {
        val source = "run Kubernetes now"
        val edit = toggleEmphasis(source, TextRange(6), Emphasis.Bold)
        assertEquals("run **Kubernetes** now", apply(source, edit))
    }

    @Test
    fun `bold unwraps from inside the run and restores the source exactly`() {
        val source = "run **Kubernetes** now"
        assertEquals("run Kubernetes now", apply(source, toggleEmphasis(source, TextRange(9), Emphasis.Bold)))
    }

    @Test
    fun `italic wraps a selection`() {
        val source = "keep this word"
        val edit = toggleEmphasis(source, TextRange(5, 9), Emphasis.Italic)
        assertEquals("keep _this_ word", apply(source, edit))
    }

    @Test
    fun `italic does not unwrap a bold run`() {
        val source = "a **word** b"
        // The cursor sits inside bold; italic has no run here, so it wraps rather than stripping
        // one asterisk per side and silently demoting the bold.
        val result = apply(source, toggleEmphasis(source, TextRange(5), Emphasis.Italic))
        assertTrue(result.contains("**"))
    }

    @Test
    fun `bold on a cursor with no word writes the delimiters and lands between them`() {
        val source = "a  b"
        val edit = toggleEmphasis(source, TextRange(2), Emphasis.Bold)
        assertEquals("a **** b", apply(source, edit))
        assertEquals(TextRange(4), edit.selection)
    }

    @Test
    fun `pressing bold twice on an empty cursor leaves the text as it started`() {
        // The pair the first press writes is not a run the parser can see, so without a case of its
        // own the second press writes a second pair and the third writes a third.
        val source = "a  b"
        val first = toggleEmphasis(source, TextRange(2), Emphasis.Bold)
        val once = apply(source, first)
        assertEquals("a **** b", once)
        assertEquals(source, apply(once, toggleEmphasis(once, first.selection, Emphasis.Bold)))
    }

    @Test
    fun `pressing italic twice on an empty cursor leaves the text as it started`() {
        val source = "a  b"
        val first = toggleEmphasis(source, TextRange(2), Emphasis.Italic)
        val once = apply(source, first)
        assertEquals("a __ b", once)
        assertEquals(source, apply(once, toggleEmphasis(once, first.selection, Emphasis.Italic)))
    }

    @Test
    fun `a cursor between two adjacent runs still unwraps the one it is touching`() {
        // Both characters either side are asterisks, which is what an empty pair looks like too.
        // The parser is asked first, so this unwraps a run rather than fusing the two.
        val source = "**one****two**"
        assertEquals("one**two**", apply(source, toggleEmphasis(source, TextRange(7), Emphasis.Bold)))
    }

    @Test
    fun `the cursor keeps its place in the text when a marker is added`() {
        val source = "alpha"
        val edit = setHeading(source, TextRange(3), 2)
        assertEquals(TextRange(6), edit.selection)
    }

    @Test
    fun `a cursor inside a marker being removed lands at the start of the text`() {
        val source = "## alpha"
        val edit = clearBlock(source, TextRange(1))
        assertEquals(TextRange(0), edit.selection)
    }

    @Test
    fun `active formats read the line and the run under the cursor`() {
        val source = "## Standup\n- **bold** item"
        assertEquals(2, activeFormats(source, TextRange(4)).headingLevel)
        assertTrue(activeFormats(source, TextRange(16)).bullet)
        assertTrue(Emphasis.Bold in activeFormats(source, TextRange(16)).emphasis)
        assertEquals(null, activeFormats(source, TextRange(16)).headingLevel)
    }

    @Test
    fun `an empty pair reads as on, so the control does not claim to be off and then remove it`() {
        assertTrue(Emphasis.Bold in activeFormats("a **** b", TextRange(4)).emphasis)
        assertTrue(Emphasis.Italic in activeFormats("a __ b", TextRange(3)).emphasis)
        assertTrue(Emphasis.Bold !in activeFormats("a **** b", TextRange(3)).emphasis)
    }

    @Test
    fun `applying then reversing every block control restores the source`() {
        val source = "alpha\nbeta"
        val selection = TextRange(0, source.length)
        listOf(BlockKind.Bullet, BlockKind.Numbered, BlockKind.Task).forEach { kind ->
            val once = apply(source, toggleBlock(source, selection, kind))
            val twice = apply(once, toggleBlock(once, TextRange(0, once.length), kind))
            assertEquals(source, twice)
        }
    }

    @Test
    fun `a checklist writes an empty box and takes it away again`() {
        val source = "buy milk"
        val once = apply(source, toggleBlock(source, TextRange(2), BlockKind.Task))
        assertEquals("- [ ] buy milk", once)
        assertEquals(source, apply(once, toggleBlock(once, TextRange(8), BlockKind.Task)))
    }

    @Test
    fun `a ticked box is still a checklist, so pressing the control clears it`() {
        val source = "- [x] buy milk"
        assertEquals("buy milk", apply(source, toggleBlock(source, TextRange(8), BlockKind.Task)))
    }

    @Test
    fun `indent moves the line and keeps whatever marker it had`() {
        val source = "- alpha"
        val once = apply(source, indentLines(source, TextRange(4), increase = true))
        assertEquals("  - alpha", once)
        assertEquals(source, apply(once, indentLines(once, TextRange(6), increase = false)))
    }

    @Test
    fun `outdent on a line with nothing to remove leaves the text alone`() {
        val source = "alpha\nbeta"
        assertEquals(source, apply(source, indentLines(source, TextRange(0, source.length), increase = false)))
    }

    @Test
    fun `indent applies to every line the selection touches`() {
        val source = "alpha\nbeta"
        assertEquals(
            "  alpha\n  beta",
            apply(source, indentLines(source, TextRange(0, source.length), increase = true)),
        )
    }

    @Test
    fun `a marker written on an indented line does not lose the indentation`() {
        val source = "  alpha"
        assertEquals("  ## alpha", apply(source, setHeading(source, TextRange(4), 2)))
        assertEquals("  - alpha", apply(source, toggleBlock(source, TextRange(4), BlockKind.Bullet)))
    }

    @Test
    fun `a code block fences the selection and unfences it again`() {
        val source = "val x = 1"
        val once = apply(source, toggleCodeBlock(source, TextRange(0, source.length)))
        assertEquals("```\nval x = 1\n```", once)
        assertEquals(source, apply(once, toggleCodeBlock(once, TextRange(6))))
    }

    @Test
    fun `unfencing from any line inside the block takes the whole block apart`() {
        val source = "before\n```\none\ntwo\n```\nafter"
        // The cursor sits on the second line of code, not on a fence.
        assertEquals("before\none\ntwo\nafter", apply(source, toggleCodeBlock(source, TextRange(19))))
    }

    @Test
    fun `an unterminated fence never deletes transcript lines`() {
        val source = "```\none\ntwo"

        assertEquals(source, apply(source, toggleCodeBlock(source, TextRange(10))))
    }

    @Test
    fun `unfencing preserves user authored trailing blank lines`() {
        val source = "```\none\n\n```"

        assertEquals("one\n", apply(source, toggleCodeBlock(source, TextRange(5))))
    }

    @Test
    fun `adjacent fenced blocks are unfenced one pair at a time`() {
        val source = "```\none\n```\n```\ntwo\n```"

        assertEquals("one\n```\ntwo\n```", apply(source, toggleCodeBlock(source, TextRange(5))))
        assertEquals("```\none\n```\ntwo", apply(source, toggleCodeBlock(source, TextRange(17))))
    }

    @Test
    fun `code wrapping chooses a fence longer than backticks in the body`() {
        val source = "alpha\n```\nomega"
        val fenced = apply(source, toggleCodeBlock(source, TextRange(0, source.length)))

        assertEquals("````\nalpha\n```\nomega\n````", fenced)
        assertEquals(source, apply(fenced, toggleCodeBlock(fenced, TextRange(7))))
    }

    @Test
    fun `every inline control round-trips`() {
        val source = "run Kubernetes now"
        listOf(Emphasis.Highlight, Emphasis.Strikethrough, Emphasis.Code).forEach { emphasis ->
            val once = apply(source, toggleEmphasis(source, TextRange(6), emphasis))
            val marker = emphasis.marker
            assertEquals("run ${marker}Kubernetes$marker now", once)
            assertEquals(source, apply(once, toggleEmphasis(once, TextRange(9), emphasis)))
        }
    }

    @Test
    fun `a link wraps the selection and puts the address beside it`() {
        val source = "see the docs"
        val edit = insertLink(TextRange(8, 12), "the docs", "https://scribekey.app")
        assertEquals("see the [the docs](https://scribekey.app)", apply(source, edit))
    }

    @Test
    fun `a link with no text falls back to the address, which is at least clickable`() {
        assertEquals(
            "[https://scribekey.app](https://scribekey.app)",
            apply("", insertLink(TextRange(0), "", "https://scribekey.app")),
        )
    }
}
