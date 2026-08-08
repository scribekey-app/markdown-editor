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
        val edit = cycleHeading(source, TextRange(4))
        assertEquals("## Standup notes", apply(source, edit))
    }

    @Test
    fun `pressing heading walks the sizes and then returns to body text`() {
        val body = "Standup notes"
        val h2 = apply(body, cycleHeading(body, TextRange(4)))
        assertEquals("## Standup notes", h2)
        val h3 = apply(h2, cycleHeading(h2, TextRange(6)))
        assertEquals("### Standup notes", h3)
        assertEquals(body, apply(h3, cycleHeading(h3, TextRange(6))))
    }

    @Test
    fun `a size the cycle does not contain turns off in one press`() {
        // H1 comes from the picker and `####` from a rewriting prompt. Neither is a step in the
        // walk, so pressing on one ends the heading rather than demoting it.
        assertEquals("Standup", apply("# Standup", cycleHeading("# Standup", TextRange(4))))
        assertEquals("Standup", apply("#### Standup", cycleHeading("#### Standup", TextRange(7))))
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
        assertEquals("## Standup notes", apply(source, cycleHeading(source, TextRange(5))))
    }

    @Test
    fun `heading only touches the cursor's own line`() {
        val source = "one\ntwo\nthree"
        assertEquals("one\n## two\nthree", apply(source, cycleHeading(source, TextRange(5))))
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
        val edit = cycleHeading(source, TextRange(3))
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
        assertTrue(activeFormats(source, TextRange(4)).heading)
        assertEquals(2, activeFormats(source, TextRange(4)).headingLevel)
        assertTrue(activeFormats(source, TextRange(16)).bullet)
        assertTrue(activeFormats(source, TextRange(16)).bold)
        assertTrue(!activeFormats(source, TextRange(16)).heading)
        assertEquals(null, activeFormats(source, TextRange(16)).headingLevel)
    }

    @Test
    fun `an empty pair reads as on, so the control does not claim to be off and then remove it`() {
        assertTrue(activeFormats("a **** b", TextRange(4)).bold)
        assertTrue(activeFormats("a __ b", TextRange(3)).italic)
        assertTrue(!activeFormats("a **** b", TextRange(3)).bold)
    }

    @Test
    fun `applying then reversing every block control restores the source`() {
        val source = "alpha\nbeta"
        val selection = TextRange(0, source.length)
        listOf(BlockKind.Bullet, BlockKind.Numbered).forEach { kind ->
            val once = apply(source, toggleBlock(source, selection, kind))
            val twice = apply(once, toggleBlock(once, TextRange(0, once.length), kind))
            assertEquals(source, twice)
        }
    }
}
