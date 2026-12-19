package app.scribekey.ui.home.editor

import app.scribekey.markdown.editor.InlineMark
import app.scribekey.markdown.editor.MarkInsertOffsets
import app.scribekey.markdown.editor.MarkdownColors
import app.scribekey.markdown.editor.MarkdownStyle
import app.scribekey.markdown.editor.drawnStyles
import app.scribekey.markdown.editor.drawsQuotes
import app.scribekey.markdown.editor.insertedBefore
import app.scribekey.markdown.editor.markInserts
import app.scribekey.markdown.editor.markdownStyles
import app.scribekey.markdown.editor.paragraphRuns
import app.scribekey.markdown.editor.quietNewlines
import app.scribekey.markdown.MarkerOffsets
import app.scribekey.markdown.SourceRange
import app.scribekey.markdown.HEADING_LEVELS
import app.scribekey.markdown.markerRewrites
import app.scribekey.markdown.parseMarkdown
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

    @Test
    fun `quietNewlines from precomputed runs matches quietNewlines from source`() {
        val samples = listOf(
            "",
            "\n\n## One\n\nbody\n\n- a\n- [ ] b\n\n1. c\n\n> quote\n\n```\nx\n```\n\nend",
            "Intro.\n\n> quote one\n  >> nested\n\nAfter.",
            "- one\n\n",
        )
        samples.forEach { source ->
            for (quotes in listOf(false, true)) {
                val runs = paragraphRuns(parseMarkdown(source).lines, quotes)
                assertEquals(quietNewlines(source, quotes), quietNewlines(runs))
            }
        }
    }

    @Test
    fun `precomputed document and runs produce identical markdownStyles and drawnStyles`() {
        val source = "\n## Heading\n\n- **bold** #tag\n- [x] done\n\n> quoted"
        val richColors = colors.copy(tag = Color.Magenta, quote = Color.Green)
        val document = parseMarkdown(source)
        val runs = paragraphRuns(document.lines, richColors.drawsQuotes)
        val precomputedStyles = document.markdownStyles(source, runs, richColors)
        assertEquals(markdownStyles(source, richColors), precomputedStyles)

        val rewrites = markerRewrites(source, SourceRange(0), quotes = richColors.drawsQuotes)
        val offsets = MarkerOffsets(rewrites)
        assertEquals(
            drawnStyles(source, rewrites, richColors),
            drawnStyles(source.length, precomputedStyles, rewrites, offsets, richColors),
        )
    }

    private data class TestMark(
        override val offset: Int,
        override val glyph: String = " ",
        override val inline: Boolean = true,
        override val key: Long = 0L,
    ) : InlineMark

    @Test
    fun `MarkInsertOffsets handles empty inserts, duplicate offsets, and atOffset boundaries`() {
        val empty = emptyList<Pair<Int, InlineMark>>()
        val emptyIndex = MarkInsertOffsets(empty)
        listOf(-1, 0, 5, 100).forEach { offset ->
            assertEquals(0, emptyIndex.insertedBefore(offset, atOffset = false))
            assertEquals(0, emptyIndex.insertedBefore(offset, atOffset = true))
            assertEquals(empty.insertedBefore(offset, atOffset = false), emptyIndex.insertedBefore(offset, false))
            assertEquals(empty.insertedBefore(offset, atOffset = true), emptyIndex.insertedBefore(offset, true))
        }

        val inserts: List<Pair<Int, InlineMark>> = listOf(
            3 to TestMark(3, " "),
            10 to TestMark(10, "ab"),
            10 to TestMark(10, "cde"),
            10 to TestMark(10, ""),
            18 to TestMark(18, "\n\u200B\n", inline = false),
        )
        val index = MarkInsertOffsets(inserts)

        assertEquals(0, index.insertedBefore(3, atOffset = false))
        assertEquals(1, index.insertedBefore(3, atOffset = true))
        assertEquals(1, index.insertedBefore(10, atOffset = false))
        assertEquals(6, index.insertedBefore(10, atOffset = true))
        assertEquals(6, index.insertedBefore(11, atOffset = false))
        assertEquals(6, index.insertedBefore(18, atOffset = false))
        assertEquals(9, index.insertedBefore(18, atOffset = true))
        assertEquals(9, index.insertedBefore(25, atOffset = false))

        for (offset in -2..25) {
            for (atOffset in listOf(false, true)) {
                assertEquals(
                    "mismatch at offset=$offset atOffset=$atOffset",
                    inserts.insertedBefore(offset, atOffset),
                    index.insertedBefore(offset, atOffset),
                )
            }
        }
    }

    @Test
    fun `single-parse binary-search pipeline matches legacy pipeline with zero style diffs on 3000-marker note`() {
        // 1,000 lines * 3 marker rewrites/line (block marker + opening/closing emphasis) = 3,000 markers.
        val source = buildString {
            for (i in 0 until 1000) {
                if (i > 0) append('\n')
                when (i % 4) {
                    0 -> append("- [ ] task **item $i** details")
                    1 -> append("- [x] done _item ${i}_ details")
                    2 -> append("- bullet ==item $i== details")
                    else -> append("## Heading `item $i`")
                }
            }
        }
        val selection = SourceRange(source.length)
        val marks = (0 until 200).map { i -> TestMark(offset = (i * source.length) / 200) }

        fun runLegacy(): Pair<List<MarkdownStyle>, List<Int>> {
            val rewrites = markerRewrites(source, selection, editing = true, quotes = colors.drawsQuotes)
            val offsets = MarkerOffsets(rewrites)
            val inserts = markInserts(marks, offsets)
            val styles = drawnStyles(source, rewrites, colors).map { style ->
                val start = style.start + inserts.insertedBefore(style.start)
                val end = style.end + inserts.insertedBefore(style.end)
                when (style) {
                    is MarkdownStyle.Span -> style.copy(start = start, end = end)
                    is MarkdownStyle.Paragraph -> style.copy(start = start, end = end)
                }
            }
            return styles to quietNewlines(source, colors.drawsQuotes)
        }

        fun runOptimized(): Pair<List<MarkdownStyle>, List<Int>> {
            val document = parseMarkdown(source)
            val rewrites = markerRewrites(source, document, selection, editing = true, quotes = colors.drawsQuotes)
            val offsets = MarkerOffsets(rewrites)
            val inserts = markInserts(marks, offsets)
            val insertOffsets = MarkInsertOffsets(inserts)
            val runs = paragraphRuns(document.lines, colors.drawsQuotes)
            val styles = drawnStyles(
                source.length,
                document.markdownStyles(source, runs, colors),
                rewrites,
                offsets,
                colors,
            ).map { style ->
                val start = style.start + insertOffsets.insertedBefore(style.start)
                val end = style.end + insertOffsets.insertedBefore(style.end)
                when (style) {
                    is MarkdownStyle.Span -> style.copy(start = start, end = end)
                    is MarkdownStyle.Paragraph -> style.copy(start = start, end = end)
                }
            }
            return styles to quietNewlines(runs)
        }

        val (legacyStyles, legacyQuiet) = runLegacy()
        val (optStyles, optQuiet) = runOptimized()
        assertEquals(legacyStyles, optStyles)
        assertEquals(legacyQuiet, optQuiet)

        // Warmup
        repeat(3) {
            runLegacy()
            runOptimized()
        }
        val iterations = 10
        val legacyStart = System.nanoTime()
        repeat(iterations) { runLegacy() }
        val legacyMs = (System.nanoTime() - legacyStart) / 1_000_000.0 / iterations

        val optStart = System.nanoTime()
        repeat(iterations) { runOptimized() }
        val optMs = (System.nanoTime() - optStart) / 1_000_000.0 / iterations

        assertTrue("Expected optimized ($optMs ms) to be faster than legacy ($legacyMs ms)", optMs < legacyMs)
    }
}
