package app.scribekey.ui.home.editor

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `addStyle` ends in `requireValidStyleRange`, so an out-of-range or reversed range does not render
 * wrong — it throws and takes the transcript field with it. These pin the ranges, not the colours.
 */
class MarkdownStylerTest {

    private val syntax = Color.Gray
    private val heading = Color.Blue
    private val colors = MarkdownColors(
        syntax = syntax,
        heading = heading,
        highlight = Color.Yellow,
        onHighlight = Color.Black,
        code = Color.DarkGray,
    )

    private fun styles(source: String) = markdownStyles(source, colors)

    @Test
    fun `every emitted range is valid for the source`() {
        val source = "## Heading\n\n- **one**\n2. _two_\nplain text"
        styles(source).forEach {
            assertTrue("start ${it.start} < 0", it.start >= 0)
            assertTrue("end ${it.end} past ${source.length}", it.end <= source.length)
            assertTrue("reversed ${it.start}..${it.end}", it.end > it.start)
        }
    }

    /**
     * Paragraph ranges tile the source with no gap and no overlap. A gap leaves a newline in a
     * paragraph of its own, which draws a blank line between adjacent list items; an overlap is
     * rejected outright. Both are invisible to everything except a rendered frame.
     */
    @Test
    fun `paragraph ranges tile the whole source`() {
        val source = "## One\n\n- two\n3. three\nplain"
        val ranges = styles(source).filterIsInstance<MarkdownStyle.Paragraph>().sortedBy { it.start }
        assertEquals(0, ranges.first().start)
        assertEquals(source.length, ranges.last().end)
        ranges.zipWithNext().forEach { (first, second) ->
            assertEquals("gap or overlap at ${first.end}", first.end, second.start)
        }
    }

    @Test
    fun `a paragraph range covers its line plus the terminator`() {
        val source = "## Heading\nbody"
        val paragraph = styles(source).filterIsInstance<MarkdownStyle.Paragraph>().first()
        assertEquals(0, paragraph.start)
        assertEquals("## Heading\n".length, paragraph.end)
    }

    @Test
    fun `the last line has no terminator to include`() {
        val source = "## Heading"
        val paragraph = styles(source).filterIsInstance<MarkdownStyle.Paragraph>().single()
        assertEquals(source.length, paragraph.end)
    }

    @Test
    fun `body text is styled only by the paragraph that holds its place in the tiling`() {
        val styles = styles("just a plain transcript")
        assertTrue(styles.filterIsInstance<MarkdownStyle.Span>().isEmpty())
        assertEquals(1, styles.filterIsInstance<MarkdownStyle.Paragraph>().size)
    }

    @Test
    fun `a heading dims its marker, sizes its text and colours it`() {
        val source = "## Heading"
        val spans = styles(source).filterIsInstance<MarkdownStyle.Span>()
        assertTrue(
            spans.any {
                it.start == 0 && it.end == source.length &&
                    it.style.fontSize.value > 0f && it.style.color == heading
            },
        )
        assertTrue(spans.any { it.start == 0 && it.end == 3 && it.style.color == syntax })
    }

    @Test
    fun `every heading level the picker offers renders at a size of its own`() {
        HEADING_LEVELS.forEach { level ->
            val source = "#".repeat(level) + " Heading"
            val sized = styles(source).filterIsInstance<MarkdownStyle.Span>()
                .single { it.start == 0 && it.end == source.length }
            assertTrue("level $level", sized.style.fontSize.value > 0f)
        }
    }

    @Test
    fun `a fenced block is monospaced and its paragraphs still tile`() {
        val source = "before\n```\nval x = 1\n```\nafter"
        val spans = styles(source).filterIsInstance<MarkdownStyle.Span>()
        assertTrue(spans.any { it.style.fontFamily != null })
        val ranges = styles(source).filterIsInstance<MarkdownStyle.Paragraph>().sortedBy { it.start }
        assertEquals(0, ranges.first().start)
        assertEquals(source.length, ranges.last().end)
    }

    @Test
    fun `emphasis dims both delimiters`() {
        val spans = styles("**bold**").filterIsInstance<MarkdownStyle.Span>()
        assertTrue(spans.any { it.start == 0 && it.end == 2 && it.style.color == syntax })
        assertTrue(spans.any { it.start == 6 && it.end == 8 && it.style.color == syntax })
    }

    @Test
    fun `the dim goes on last so a marker inside bold keeps its weight`() {
        val spans = styles("**bold**").filterIsInstance<MarkdownStyle.Span>()
        val weight = spans.indexOfFirst { it.style.fontWeight != null }
        val dim = spans.indexOfFirst { it.style.color == syntax }
        assertTrue(weight < dim)
    }

    @Test
    fun `an empty source emits nothing rather than a zero-length range`() {
        assertTrue(styles("").isEmpty())
    }

    @Test
    fun `a blank line between blocks contributes no range of its own`() {
        // It has no characters, so a range for it would be zero-length — which addStyle rejects.
        val ranges = styles("- one\n\n- two").filterIsInstance<MarkdownStyle.Paragraph>()
        assertTrue(ranges.none { it.end == it.start })
    }
}
