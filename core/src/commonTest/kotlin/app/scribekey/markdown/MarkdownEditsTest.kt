package app.scribekey.markdown

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test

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
        assertEquals("## Standup notes", apply(source, setHeading(source, SourceRange(4), 2)))
    }

    @Test
    fun `every level the picker offers writes its own marker`() {
        HEADING_LEVELS.forEach { level ->
            val marker = "#".repeat(level)
            assertEquals("$marker Standup", apply("Standup", setHeading("Standup", SourceRange(2), level)))
        }
    }

    @Test
    fun `the picker writes the level it names whatever the line reads as now`() {
        assertEquals("# Standup", apply("### Standup", setHeading("### Standup", SourceRange(6), 1)))
        assertEquals("### Standup", apply("Standup", setHeading("Standup", SourceRange(2), 3)))
        assertEquals("Standup", apply("# Standup", clearBlock("# Standup", SourceRange(4))))
    }

    @Test
    fun `heading replaces a bullet marker rather than stacking on it`() {
        val source = "- Standup notes"
        assertEquals("## Standup notes", apply(source, setHeading(source, SourceRange(5), 2)))
    }

    @Test
    fun `heading only touches the cursor's own line`() {
        val source = "one\ntwo\nthree"
        assertEquals("one\n## two\nthree", apply(source, setHeading(source, SourceRange(5), 2)))
    }

    @Test
    fun `bullets number nothing and numbers count from one`() {
        val source = "alpha\nbeta\ngamma"
        val selection = SourceRange(0, source.length)
        assertEquals("- alpha\n- beta\n- gamma", apply(source, toggleBlock(source, selection, BlockKind.Bullet)))
        assertEquals(
            "1. alpha\n2. beta\n3. gamma",
            apply(source, toggleBlock(source, selection, BlockKind.Numbered)),
        )
    }

    @Test
    fun `applying a list to a list removes it`() {
        val source = "- alpha\n- beta"
        val selection = SourceRange(0, source.length)
        assertEquals("alpha\nbeta", apply(source, toggleBlock(source, selection, BlockKind.Bullet)))
    }

    @Test
    fun `a mixed selection becomes uniform rather than toggling off`() {
        val source = "- alpha\nbeta"
        val selection = SourceRange(0, source.length)
        assertEquals("- alpha\n- beta", apply(source, toggleBlock(source, selection, BlockKind.Bullet)))
    }

    @Test
    fun `numbering replaces bullets in place`() {
        val source = "- alpha\n- beta"
        val selection = SourceRange(0, source.length)
        assertEquals("1. alpha\n2. beta", apply(source, toggleBlock(source, selection, BlockKind.Numbered)))
    }

    @Test
    fun `a block toggle over three lines is one splice`() {
        val source = "alpha\nbeta\ngamma"
        val edit = toggleBlock(source, SourceRange(0, source.length), BlockKind.Bullet)
        assertEquals(0, edit.start)
        assertEquals(source.length, edit.end)
    }

    @Test
    fun `the cursor keeps its place in the text when a marker is added`() {
        val source = "alpha"
        val edit = setHeading(source, SourceRange(3), 2)
        assertEquals(SourceRange(6), edit.selection)
    }

    @Test
    fun `a cursor inside a marker being removed lands at the start of the text`() {
        val source = "## alpha"
        val edit = clearBlock(source, SourceRange(1))
        assertEquals(SourceRange(0), edit.selection)
    }

    @Test
    fun `active formats read the line and the run under the cursor`() {
        val source = "## Standup\n- **bold** item"
        assertEquals(2, activeFormats(source, SourceRange(4)).headingLevel)
        assertTrue(activeFormats(source, SourceRange(16)).bullet)
        assertTrue(Emphasis.Bold in activeFormats(source, SourceRange(16)).emphasis)
        assertEquals(null, activeFormats(source, SourceRange(16)).headingLevel)
    }

    @Test
    fun `an empty pair reads as on so the control does not claim to be off and then remove it`() {
        assertTrue(Emphasis.Bold in activeFormats("a **** b", SourceRange(4)).emphasis)
        assertTrue(Emphasis.Italic in activeFormats("a __ b", SourceRange(3)).emphasis)
        assertTrue(Emphasis.Bold !in activeFormats("a **** b", SourceRange(3)).emphasis)
    }

    @Test
    fun `active formats report link inside a markdown link and stay off outside or in code`() {
        val source = "see [label](https://example.com) and `[code](https://example.com)`"
        assertTrue(activeFormats(source, SourceRange(7)).link)
        assertTrue(FormatAction.Link.isActive(activeFormats(source, SourceRange(7))))
        assertTrue(!activeFormats(source, SourceRange(1)).link)
        assertTrue(!activeFormats(source, SourceRange(source.indexOf("code") + 1)).link)
        assertTrue(!activeFormats("```\n[label](https://example.com)\n```", SourceRange(7)).link)
    }

    @Test
    fun `applying then reversing every block control restores the source`() {
        val source = "alpha\nbeta"
        val selection = SourceRange(0, source.length)
        listOf(BlockKind.Bullet, BlockKind.Numbered, BlockKind.Task).forEach { kind ->
            val once = apply(source, toggleBlock(source, selection, kind))
            val twice = apply(once, toggleBlock(once, SourceRange(0, once.length), kind))
            assertEquals(source, twice)
        }
    }

    @Test
    fun `a checklist writes an empty box and takes it away again`() {
        val source = "buy milk"
        val once = apply(source, toggleBlock(source, SourceRange(2), BlockKind.Task))
        assertEquals("- [ ] buy milk", once)
        assertEquals(source, apply(once, toggleBlock(once, SourceRange(8), BlockKind.Task)))
    }

    @Test
    fun `a ticked box is still a checklist so pressing the control clears it`() {
        val source = "- [x] buy milk"
        assertEquals("buy milk", apply(source, toggleBlock(source, SourceRange(8), BlockKind.Task)))
    }

    @Test
    fun `indent moves the line and keeps whatever marker it had`() {
        val source = "- alpha"
        val once = apply(source, indentLines(source, SourceRange(4), increase = true))
        assertEquals("  - alpha", once)
        assertEquals(source, apply(once, indentLines(once, SourceRange(6), increase = false)))
    }

    @Test
    fun `outdent on a line with nothing to remove leaves the text alone`() {
        val source = "alpha\nbeta"
        assertEquals(source, apply(source, indentLines(source, SourceRange(0, source.length), increase = false)))
    }

    @Test
    fun `indent applies to every line the selection touches`() {
        val source = "alpha\nbeta"
        assertEquals(
            "  alpha\n  beta",
            apply(source, indentLines(source, SourceRange(0, source.length), increase = true)),
        )
    }

    @Test
    fun `a marker written on an indented line does not lose the indentation`() {
        val source = "  alpha"
        assertEquals("  ## alpha", apply(source, setHeading(source, SourceRange(4), 2)))
        assertEquals("  - alpha", apply(source, toggleBlock(source, SourceRange(4), BlockKind.Bullet)))
    }

    @Test
    fun `a code block fences the selection and unfences it again`() {
        val source = "val x = 1"
        val once = apply(source, toggleCodeBlock(source, SourceRange(0, source.length)))
        assertEquals("```\nval x = 1\n```", once)
        assertEquals(source, apply(once, toggleCodeBlock(once, SourceRange(6))))
    }

    @Test
    fun `unfencing from any line inside the block takes the whole block apart`() {
        val source = "before\n```\none\ntwo\n```\nafter"
        // The cursor sits on the second line of code, not on a fence.
        assertEquals("before\none\ntwo\nafter", apply(source, toggleCodeBlock(source, SourceRange(19))))
    }

    @Test
    fun `a fence inside a list item does not throw off the blocks after it`() {
        val source = "- ```\n  a\n  ```\n```\nb\n```"
        assertEquals("- ```\n  a\n  ```\nb", apply(source, toggleCodeBlock(source, SourceRange(source.length - 5))))
        val items = "- ```\n  a\n  ```\n- ```\n  b\n  ```"
        assertEquals(items, apply(items, toggleCodeBlock(items, SourceRange(items.length - 6))))
    }

    @Test
    fun `an unterminated fence never deletes transcript lines`() {
        val source = "```\none\ntwo"

        assertEquals(source, apply(source, toggleCodeBlock(source, SourceRange(10))))
    }

    @Test
    fun `unfencing preserves user authored trailing blank lines`() {
        val source = "```\none\n\n```"

        assertEquals("one\n", apply(source, toggleCodeBlock(source, SourceRange(5))))
    }

    @Test
    fun `adjacent fenced blocks are unfenced one pair at a time`() {
        val source = "```\none\n```\n```\ntwo\n```"

        assertEquals("one\n```\ntwo\n```", apply(source, toggleCodeBlock(source, SourceRange(5))))
        assertEquals("```\none\n```\ntwo", apply(source, toggleCodeBlock(source, SourceRange(17))))
    }

    @Test
    fun `code wrapping chooses a fence longer than backticks in the body`() {
        val source = "alpha\n```\nomega"
        val fenced = apply(source, toggleCodeBlock(source, SourceRange(0, source.length)))

        assertEquals("````\nalpha\n```\nomega\n````", fenced)
        assertEquals(source, apply(fenced, toggleCodeBlock(fenced, SourceRange(7))))
    }

    @Test
    fun `a fence below a level 3 heading unwraps`() {
        val source = "### h\n```\nx\n```"
        assertEquals("### h\nx", apply(source, toggleCodeBlock(source, SourceRange(11))))
    }

    @Test
    fun `a fence below the number 3 unwraps`() {
        val source = "3. a\n```\nx\n```"
        assertEquals("3. a\nx", apply(source, toggleCodeBlock(source, SourceRange(10))))
    }

    @Test
    fun `a heading and a number between two fenced blocks leave both unwrappable`() {
        val source = "```\none\n```\n### h\n3. a\n```\ntwo\n```"
        assertEquals("one\n### h\n3. a\n```\ntwo\n```", apply(source, toggleCodeBlock(source, SourceRange(5))))
        assertEquals(
            "```\none\n```\n### h\n3. a\ntwo",
            apply(source, toggleCodeBlock(source, SourceRange(source.length - 6))),
        )
    }
}
