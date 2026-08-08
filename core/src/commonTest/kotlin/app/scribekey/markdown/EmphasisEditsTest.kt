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
        val edit = toggleHeading(source, TextRange(4))
        assertEquals("## Standup notes", apply(source, edit))
    }

    @Test
    fun `heading toggles back to body text`() {
        val source = "## Standup notes"
        assertEquals("Standup notes", apply(source, toggleHeading(source, TextRange(6))))
    }

    @Test
    fun `heading replaces a bullet marker rather than stacking on it`() {
        val source = "- Standup notes"
        assertEquals("## Standup notes", apply(source, toggleHeading(source, TextRange(5))))
    }

    @Test
    fun `heading only touches the cursor's own line`() {
        val source = "one\ntwo\nthree"
        assertEquals("one\n## two\nthree", apply(source, toggleHeading(source, TextRange(5))))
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
    fun `the cursor keeps its place in the text when a marker is added`() {
        val source = "alpha"
        val edit = toggleHeading(source, TextRange(3))
        assertEquals(TextRange(6), edit.selection)
    }

    @Test
    fun `a cursor inside a marker being removed lands at the start of the text`() {
        val source = "## alpha"
        val edit = toggleHeading(source, TextRange(1))
        assertEquals(TextRange(0), edit.selection)
    }

    @Test
    fun `active formats read the line and the run under the cursor`() {
        val source = "## Standup\n- **bold** item"
        assertTrue(activeFormats(source, TextRange(4)).heading)
        assertTrue(activeFormats(source, TextRange(16)).bullet)
        assertTrue(activeFormats(source, TextRange(16)).bold)
        assertTrue(!activeFormats(source, TextRange(16)).heading)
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
