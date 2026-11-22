package app.scribekey.markdown

import kotlin.test.Ignore
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Failures the seeded invariants found (#2086), reduced to the smallest case and left unfixed: a
 * fix here changes what Android does, so it is listed on #2081 first. Each is ignored, not deleted:
 * remove the `@Ignore` when it is fixed, and its skip in [MarkdownEditInvariantsTest] with it.
 */
class MarkdownKnownFailuresTest {

    /**
     * Pressed on a cursor with no word, emphasis writes an empty pair (`====`) and parks the cursor
     * inside it. When a lone marker of the same kind sits on the line (`==b` after it, or `**b`
     * before it), the parser reads it with one half of the pair as a run that holds the cursor, so
     * the second press unwraps that run instead of taking the empty pair back.
     */
    @Ignore // #2081: toggleEmphasis unwraps a later run instead of the empty pair it just wrote
    @Test
    fun `a second press takes back an empty pair before a run of its kind`() {
        val source = " ==b"
        val first = toggleEmphasis(source, SourceRange(0), Emphasis.Highlight)
        val once = first.applyTo(source)
        assertEquals("==== ==b", once)
        assertEquals(source, toggleEmphasis(once, first.selection, Emphasis.Highlight).applyTo(once))
    }

    @Ignore // #2081: same cause as above, through a lone opener before the pair
    @Test
    fun `a second press takes back an empty pair after a lone opener of its kind`() {
        val source = "**b "
        val first = toggleEmphasis(source, SourceRange(4), Emphasis.Bold)
        val once = first.applyTo(source)
        assertEquals("**b ****", once)
        assertEquals(source, toggleEmphasis(once, first.selection, Emphasis.Bold).applyTo(once))
    }

    /**
     * A wrap the parser cannot read back as a run, because it crosses a line break or holds its own
     * marker, is wrapped again by the second press instead of being taken back.
     */
    @Ignore // #2081: toggleEmphasis wraps again a selection across a line break or around its marker
    @Test
    fun `bold over a line break undoes itself`() {
        val source = "a\nb"
        val first = toggleEmphasis(source, SourceRange(0, source.length), Emphasis.Bold)
        val once = first.applyTo(source)
        assertEquals("**a\nb**", once)
        assertEquals(source, toggleEmphasis(once, first.selection, Emphasis.Bold).applyTo(once))
    }

    /**
     * Inline code reads one backtick of a longer run as its marker. In ` ``a`` ` the parser finds the
     * span `` `a` `` inside the doubled backticks, so a press unwraps one backtick from each side and
     * leaves `` `a` ``, which the second press unwraps again.
     */
    @Ignore // #2081: a code toggle takes one backtick of a longer run as its marker
    @Test
    fun `a code toggle inside doubled backticks undoes itself`() {
        val source = "``a``"
        val first = toggleEmphasis(source, SourceRange(2), Emphasis.Code)
        val once = first.applyTo(source)
        assertEquals("`a`", once)
        assertEquals(source, toggleEmphasis(once, first.selection, Emphasis.Code).applyTo(once))
    }

    /** Same cause: a cursor inside three backticks takes two of them as an empty pair and removes them. */
    @Ignore // #2081: same cause as above, through an empty pair cut from three backticks
    @Test
    fun `a code toggle inside three backticks undoes itself`() {
        val source = "```a"
        val first = toggleEmphasis(source, SourceRange(2), Emphasis.Code)
        val once = first.applyTo(source)
        assertEquals("`a", once)
        assertEquals(source, toggleEmphasis(once, first.selection, Emphasis.Code).applyTo(once))
    }
}
