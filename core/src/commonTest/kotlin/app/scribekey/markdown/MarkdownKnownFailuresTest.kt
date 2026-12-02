package app.scribekey.markdown

import kotlin.test.Ignore
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The cases the seeded invariants found (#2086), reduced to the smallest repro.
 *
 * A fixed case keeps its test, without the `@Ignore`, as the regression it now guards; the ones
 * still open stay ignored with the reason they are open, and are tracked with their skip in
 * [MarkdownEditInvariantsTest]. Listed on #2121, parent #2081.
 */
class MarkdownKnownFailuresTest {

    /**
     * Pressed on a cursor with no word, emphasis writes an empty pair (`====`) and parks the cursor
     * inside it. When a lone marker of the same kind sits on the line (`==b` after it, or `**b`
     * before it), the parser reads it with one half of the pair as a run that holds the cursor, so
     * the second press has to take the empty pair back rather than unwrap that run.
     */
    @Test
    fun `a second press takes back an empty pair before a run of its kind`() {
        val source = " ==b"
        val first = toggleEmphasis(source, SourceRange(0), Emphasis.Highlight)
        val once = first.applyTo(source)
        assertEquals("==== ==b", once)
        assertEquals(source, toggleEmphasis(once, first.selection, Emphasis.Highlight).applyTo(once))
    }

    @Test
    fun `a second press takes back an empty pair after a lone opener of its kind`() {
        val source = "**b "
        val first = toggleEmphasis(source, SourceRange(4), Emphasis.Bold)
        val once = first.applyTo(source)
        assertEquals("**b ****", once)
        assertEquals(source, toggleEmphasis(once, first.selection, Emphasis.Bold).applyTo(once))
    }

    /**
     * A run cannot cross a line break, so a selection spanning one is wrapped line by line: the
     * second press then unwraps every run it covers.
     */
    @Test
    fun `bold over a line break undoes itself`() {
        val source = "a\nb"
        val first = toggleEmphasis(source, SourceRange(0, source.length), Emphasis.Bold)
        val once = first.applyTo(source)
        assertEquals("**a**\n**b**", once)
        assertEquals(source, toggleEmphasis(once, first.selection, Emphasis.Bold).applyTo(once))
    }

    /**
     * A selection whose text holds the marker's own character cannot be wrapped in a way the parser
     * reads back — `**a*b**` is not bold — so the second press wraps the first one again. Fixing it
     * means escaping the inner marker, which changes the note's text, so it stays open (#2121).
     */
    @Ignore // #2121: a wrap around text holding its own marker needs escaping, not a second pair
    @Test
    fun `bold over text holding the marker undoes itself`() {
        val source = "a*b"
        val first = toggleEmphasis(source, SourceRange(0, source.length), Emphasis.Bold)
        val once = first.applyTo(source)
        assertEquals("**a*b**", once)
        assertEquals(source, toggleEmphasis(once, first.selection, Emphasis.Bold).applyTo(once))
    }

    /**
     * Inline code reads one backtick of a longer run as its marker. In ` ``a`` ` the parser finds the
     * span `` `a` `` inside the doubled backticks, so a press unwraps one backtick from each side and
     * leaves `` `a` ``, which the second press unwraps again.
     */
    @Ignore // #2121: a code toggle takes one backtick of a longer run as its marker
    @Test
    fun `a code toggle inside doubled backticks undoes itself`() {
        val source = "``a``"
        val first = toggleEmphasis(source, SourceRange(2), Emphasis.Code)
        val once = first.applyTo(source)
        assertEquals("`a`", once)
        assertEquals(source, toggleEmphasis(once, first.selection, Emphasis.Code).applyTo(once))
    }

    /** Same cause: a cursor inside three backticks takes two of them as an empty pair and removes them. */
    @Ignore // #2121: same cause as above, through an empty pair cut from three backticks
    @Test
    fun `a code toggle inside three backticks undoes itself`() {
        val source = "```a"
        val first = toggleEmphasis(source, SourceRange(2), Emphasis.Code)
        val once = first.applyTo(source)
        assertEquals("`a", once)
        assertEquals(source, toggleEmphasis(once, first.selection, Emphasis.Code).applyTo(once))
    }
}
