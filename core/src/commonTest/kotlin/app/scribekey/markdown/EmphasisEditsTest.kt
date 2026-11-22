package app.scribekey.ui.home.editor

import app.scribekey.markdown.Emphasis
import app.scribekey.markdown.TextEdit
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
        assertEquals(TextRange(4), edit.selection.toTextRange())
    }

    @Test
    fun `pressing bold twice on an empty cursor leaves the text as it started`() {
        // The pair the first press writes is not a run the parser can see, so without a case of its
        // own the second press writes a second pair and the third writes a third.
        val source = "a  b"
        val first = toggleEmphasis(source, TextRange(2), Emphasis.Bold)
        val once = apply(source, first)
        assertEquals("a **** b", once)
        assertEquals(source, apply(once, toggleEmphasis(once, first.selection.toTextRange(), Emphasis.Bold)))
    }

    @Test
    fun `pressing italic twice on an empty cursor leaves the text as it started`() {
        val source = "a  b"
        val first = toggleEmphasis(source, TextRange(2), Emphasis.Italic)
        val once = apply(source, first)
        assertEquals("a __ b", once)
        assertEquals(source, apply(once, toggleEmphasis(once, first.selection.toTextRange(), Emphasis.Italic)))
    }

    @Test
    fun `a cursor between two adjacent runs still unwraps the one it is touching`() {
        // Both characters either side are asterisks, which is what an empty pair looks like too.
        // The parser is asked first, so this unwraps a run rather than fusing the two.
        val source = "**one****two**"
        assertEquals("one**two**", apply(source, toggleEmphasis(source, TextRange(7), Emphasis.Bold)))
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
