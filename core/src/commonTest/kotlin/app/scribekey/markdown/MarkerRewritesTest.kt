package app.scribekey.markdown

import kotlin.test.assertEquals
import kotlin.test.Test

/**
 * The drawn text and the styles on it are computed from two different passes over the same source,
 * and they have to agree to the character. A mapping that is off by one is not a cosmetic bug: the
 * styles go on through `addStyle`, which ends in `requireValidStyleRange` and throws.
 *
 * [drawn] is what the buffer would read after the rewrites, worked out the same way
 * `transformOutput` does it — last first, so each replacement's indices are still the source's.
 */
class MarkerRewritesTest {
    private fun drawn(source: String, selection: SourceRange): String {
        var text = source
        markerRewrites(source, selection).asReversed().forEach {
            text = text.replaceRange(it.start, it.end, it.replacement)
        }
        return text
    }

    /**
     * The cursor is always on some line, so "nowhere near it" needs a line to be on. Every test
     * that is about the drawn form parks it on a trailing one and drops that line from the result.
     */
    private fun away(source: String): String =
        drawn("$source\nx", SourceRange(source.length + 1)).removeSuffix("\nx")

    @Test
    fun `a bullet is drawn as a dot`() {
        assertEquals("• alpha\n• beta", away("- alpha\n* beta"))
    }

    @Test
    fun `a checklist is drawn as a box ticked or empty`() {
        assertEquals("☐ todo\n☑ done", away("- [ ] todo\n- [x] done"))
    }

    @Test
    fun `only the rendered checkbox resolves to a task toggle`() {
        val source = "- [ ] todo\nplain"
        val selection = SourceRange(source.length)

        assertEquals("- [x] todo\nplain", taskToggleAtDrawnOffset(source, selection, 0)?.applyTo(source))
        assertEquals("- [x] todo\nplain", taskToggleAtDrawnOffset(source, selection, 1)?.applyTo(source))
        assertEquals(null, taskToggleAtDrawnOffset(source, selection, 2))
        assertEquals(null, taskToggleAtDrawnOffset(source, selection, 5))
    }

    @Test
    fun `the cursor's own line keeps its checkbox hit target until the cursor is in the marker`() {
        val source = "- [ ] todo"

        assertEquals("- [x] todo", taskToggleAtDrawnOffset(source, SourceRange(8), 0)?.applyTo(source))
        assertEquals(null, taskToggleAtDrawnOffset(source, SourceRange(3), 0))
    }

    @Test
    fun `indentation is not part of a rendered checkbox hit target`() {
        val source = "  * [ ] todo\nplain"
        val selection = SourceRange(source.length)

        assertEquals(null, taskToggleAtDrawnOffset(source, selection, 1))
        assertEquals("  * [x] todo\nplain", taskToggleAtDrawnOffset(source, selection, 2)?.applyTo(source))
    }

    @Test
    fun `a heading loses its hashes and keeps its words`() {
        assertEquals("Standup", away("## Standup"))
    }

    @Test
    fun `emphasis delimiters are not drawn`() {
        assertEquals("run Kubernetes now", away("run **Kubernetes** now"))
        assertEquals("run Kubernetes now", away("run ==Kubernetes== now"))
    }

    @Test
    fun `indentation survives the symbol`() {
        assertEquals("    • alpha", away("    - alpha"))
    }

    @Test
    fun `numbers are left as they are because the number is the symbol`() {
        assertEquals("1. alpha", away("1. alpha"))
    }

    @Test
    fun `a cursor inside a list marker spells that marker out`() {
        val source = "- [ ] todo\n- [x] done"
        assertEquals("- [ ] todo\n☑ done", drawn(source, SourceRange(3)))
        assertEquals("☐ todo\n- [x] done", drawn(source, SourceRange(15)))
    }

    @Test
    fun `a list marker stays a symbol while its own text is edited`() {
        val source = "- [ ] todo\n- one"
        // At the start of the item's text, in it, and on a new item with nothing typed yet.
        assertEquals("☐ todo\n• one", drawn(source, SourceRange(6)))
        assertEquals("☐ todo\n• one", drawn(source, SourceRange(14)))
        assertEquals("☐ ", drawn("- [ ] ", SourceRange(6)))
    }

    @Test
    fun `a heading under the cursor still shows its hashes`() {
        assertEquals("## Standup", drawn("## Standup", SourceRange(5)))
    }

    @Test
    fun `a selection keeps a marker drawn unless one of its ends is inside it`() {
        val source = "- one\n- two\n- three"
        assertEquals("• one\n• two\n• three", drawn(source, SourceRange(2, 9)))
        assertEquals("• one\n- two\n• three", drawn(source, SourceRange(2, 7)))
    }

    @Test
    fun `an inline run on the cursor's line keeps its delimiters`() {
        val source = "a **bold** b\nc **bold** d"
        assertEquals("a **bold** b\nc bold d", drawn(source, SourceRange(4)))
    }

    @Test
    fun `the drawn length matches what the mapping predicts`() {
        val source = "## Standup\n- [ ] todo\n- alpha\nrun **fast** now\n1. last"
        listOf(SourceRange(0), SourceRange(15), SourceRange(40), SourceRange(2, 30)).forEach { selection ->
            val rewrites = markerRewrites(source, selection)
            assertEquals(drawn(source, selection).length, source.length + MarkerOffsets(rewrites).delta)
        }
    }
}
