package app.scribekey.ui.home.editor

import app.scribekey.markdown.editor.MarkdownColors
import app.scribekey.markdown.editor.MarkdownStyle
import app.scribekey.markdown.editor.drawnStyles
import app.scribekey.markdown.editor.markdownStyles
import app.scribekey.markdown.editor.quietNewlines
import app.scribekey.markdown.SourceRange
import app.scribekey.markdown.HEADING_LEVELS
import app.scribekey.markdown.markerRewrites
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

    private fun paragraphs(source: String) =
        styles(source).filterIsInstance<MarkdownStyle.Paragraph>().map { source.substring(it.start, it.end) }

    /**
     * Every paragraph boundary is a line break of its own, so a paragraph per line drew each list
     * item with an empty line under it.
     */
    @Test
    fun `a list is one paragraph, not one per item`() {
        assertEquals(listOf("- one\n- two\n- three"), paragraphs("- one\n- two\n- three"))
    }

    @Test
    fun `plain text separated by blank lines stays one paragraph`() {
        val source = "First thought.\n\nSecond thought.\n\n\nThird."
        assertEquals(listOf(source), paragraphs(source))
        assertTrue(quietNewlines(source).isEmpty())
    }

    @Test
    fun `text directly above a list shares its paragraph`() {
        assertEquals(listOf("Pack:\n- hats\n- sunscreen"), paragraphs("Pack:\n- hats\n- sunscreen"))
    }

    @Test
    fun `a blank line before a new kind of block ends the paragraph above it`() {
        val source = "Intro.\n\n- one\n- two\n\nAfter."
        assertEquals(listOf("Intro.\n\n", "- one\n- two\n\n", "After."), paragraphs(source))
    }

    /**
     * The boundary already breaks the line, so the blank line's own newline is drawn as nothing —
     * otherwise it would lay out an extra empty line under the one the source asked for.
     */
    @Test
    fun `the newline ending a blank line on a boundary is the one drawn quiet`() {
        val source = "Intro.\n\n- one\n- two\n\nAfter."
        assertEquals(listOf("Intro.\n".length, "Intro.\n\n- one\n- two\n".length), quietNewlines(source))
    }

    @Test
    fun `the blank line under a heading belongs to the heading`() {
        val source = "## Morning\n\nThe market opens at nine."
        assertEquals(listOf("## Morning\n\n", "The market opens at nine."), paragraphs(source))
        assertEquals(listOf("## Morning\n".length), quietNewlines(source))
    }

    /** With no blank line to spend, a heading keeps a real newline: a line of space under it. */
    @Test
    fun `a heading with text directly under it keeps its newline`() {
        val source = "## Morning\nThe market opens at nine."
        assertEquals(listOf("## Morning\n", "The market opens at nine."), paragraphs(source))
        assertTrue(quietNewlines(source).isEmpty())
    }

    @Test
    fun `a trailing blank line needs no quiet newline because nothing follows it`() {
        assertTrue(quietNewlines("- one\n\n").isEmpty())
    }

    @Test
    fun `a heading's line height follows its own size and never drops below body`() {
        fun lineHeight(level: Int) = styles("#".repeat(level) + " Heading")
            .filterIsInstance<MarkdownStyle.Paragraph>().single().style.lineHeight.value
        assertEquals(16f * 1.5f * 1.3f, lineHeight(1), 0.01f)
        assertTrue("H1 tighter than 1.5x body leading", lineHeight(1) < 24f * 1.5f)
        assertEquals(24f, lineHeight(6), 0.01f)
    }

    @Test
    fun `every quiet newline is a newline in the source`() {
        val source = "\n\n## One\n\nbody\n\n- a\n- [ ] b\n\n1. c\n\n```\nx\n```\n\nend"
        quietNewlines(source).forEach { assertEquals('\n', source[it]) }
    }

    @Test
    fun `a ticked item's text is struck through and an open one's is left alone`() {
        val source = "- [x] done\n- [ ] todo"
        val struck = styles(source).filterIsInstance<MarkdownStyle.Span>()
            .filter { it.style.textDecoration == androidx.compose.ui.text.style.TextDecoration.LineThrough }
        assertEquals(listOf(6 to 10), struck.map { it.start to it.end })
    }

    @Test
    fun `only a drawn box is enlarged, and a ticked one takes the heading colour`() {
        val source = "  - [x] done\n- [ ] todo"
        // The cursor is inside the second marker, so that one is spelled out and stays body size.
        val rewrites = markerRewrites(source, SourceRange(15))
        val boxes = drawnStyles(source, rewrites, colors).filterIsInstance<MarkdownStyle.Span>()
            .filter { it.style.fontSize.isEm }
        assertEquals(listOf(2 to 3), boxes.map { it.start to it.end })
        assertEquals(heading, boxes.single().style.color)
    }
}
