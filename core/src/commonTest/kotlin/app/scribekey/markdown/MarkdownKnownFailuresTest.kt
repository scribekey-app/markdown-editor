package app.scribekey.markdown

import kotlin.test.Ignore
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Failures the seeded invariants found (#2088), reduced to the smallest case and left unfixed: a
 * fix here changes what Android does, so it is listed on #2081 first. Each is ignored, not deleted:
 * remove the `@Ignore` when it is fixed, and [MarkdownEditInvariantsTest.skipsKnownFenceFailure]
 * with it.
 */
class MarkdownKnownFailuresTest {

    /**
     * `fenceRun` pairs every line whose `level` is 3 or more, but a heading's level is its hash
     * count and a number's is the number written, so `### h` or `3. a` above a fenced block steals
     * the pair and the block cannot be unwrapped: the toggle returns an empty edit.
     */
    @Ignore // #2081: toggleCodeBlock cannot unwrap a fence below a level 3 heading or a number 3 or more
    @Test
    fun `a fence below a level 3 heading unwraps`() {
        val source = "### h\n```\nx\n```"
        assertEquals("### h\nx", toggleCodeBlock(source, SourceRange(11)).applyTo(source))
    }

    @Ignore // #2081: same cause as above, through a numbered line
    @Test
    fun `a fence below the number 3 unwraps`() {
        val source = "3. a\n```\nx\n```"
        assertEquals("3. a\nx", toggleCodeBlock(source, SourceRange(10)).applyTo(source))
    }
}
