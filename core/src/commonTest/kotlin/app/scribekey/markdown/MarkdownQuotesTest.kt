package app.scribekey.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Block quotes (#2090): the parser reads them on every platform; drawing them is the platform's. */
class MarkdownQuotesTest {

    private fun line(source: String) = parseMarkdown(source).lines.single()

    @Test
    fun `a quote line is its depth and the text after its markers`() {
        val quote = line("> said")
        assertEquals(BlockKind.Quote, quote.kind)
        assertEquals(1, quote.level)
        assertEquals(2, quote.markerEnd)
    }

    @Test
    fun `nested quotes count every level spaced or not`() {
        listOf("> > deeper" to 4, ">> deeper" to 3, ">>deeper" to 2).forEach { (source, markerEnd) ->
            val quote = line(source)
            assertEquals(BlockKind.Quote, quote.kind, source)
            assertEquals(2, quote.level, source)
            assertEquals(markerEnd, quote.markerEnd, source)
        }
        assertEquals(3, line("> > > three").level)
    }

    @Test
    fun `a quote with no text is still a quote`() {
        val quote = line(">")
        assertEquals(BlockKind.Quote, quote.kind)
        assertEquals(1, quote.markerEnd)
    }

    @Test
    fun `a quote inside a list keeps its indent`() {
        val lines = parseMarkdown("- item\n  > quoted").lines
        assertEquals(BlockKind.Bullet, lines[0].kind)
        assertEquals(BlockKind.Quote, lines[1].kind)
        assertEquals(2, lines[1].indent)
        assertEquals(lines[1].start + 4, lines[1].markerEnd)
    }

    @Test
    fun `what follows a quote marker is its text and not another block`() {
        listOf("> # not a heading", "> - not a bullet", "> 1. not a number", "> - [ ] not a task").forEach {
            assertEquals(BlockKind.Quote, line(it).kind, it)
        }
    }

    @Test
    fun `a greater-than sign inside a line is text`() {
        assertEquals(BlockKind.Body, line("a > b").kind)
        assertEquals(BlockKind.Bullet, line("- > b").kind)
    }

    @Test
    fun `a fence and frontmatter keep a greater-than sign as written`() {
        val fenced = parseMarkdown("```\n> code\n```").lines
        assertEquals(BlockKind.Code, fenced[1].kind)
        val front = parseMarkdown("---\nquote: > no\n---\n> yes").lines
        assertFalse(front.take(3).any { it.kind == BlockKind.Quote })
        assertEquals(BlockKind.Quote, front.last().kind)
    }

    @Test
    fun `emphasis inside a quote is still read`() {
        val document = parseMarkdown("> a **bold** word")
        assertEquals(Emphasis.Bold, document.inline.single().emphasis)
    }

    @Test
    fun `quoting a line adds one level and keeps the cursor in its text`() {
        val source = "alpha\nbeta"
        val edit = toggleBlock(source, SourceRange(8), BlockKind.Quote)
        assertEquals("alpha\n> beta", edit.applyTo(source))
        assertEquals(SourceRange(10), edit.selection)
    }

    @Test
    fun `quoting a selection quotes every line it touches`() {
        val source = "alpha\nbeta"
        val edit = toggleBlock(source, SourceRange(0, source.length), BlockKind.Quote)
        assertEquals("> alpha\n> beta", edit.applyTo(source))
    }

    @Test
    fun `quoting a list item keeps it a list item`() {
        val source = "- item\n  - [x] done"
        val edit = toggleBlock(source, SourceRange(0, source.length), BlockKind.Quote)
        assertEquals("> - item\n  > - [x] done", edit.applyTo(source))
    }

    @Test
    fun `unquoting takes every level and leaves the text`() {
        val source = "> > deep\n> shallow"
        val edit = toggleBlock(source, SourceRange(0, source.length), BlockKind.Quote)
        assertEquals("deep\nshallow", edit.applyTo(source))
    }

    @Test
    fun `a part-quoted selection is quoted throughout and its quoted lines are left as they are`() {
        val source = "> > deep\nplain"
        val edit = toggleBlock(source, SourceRange(0, source.length), BlockKind.Quote)
        assertEquals("> > deep\n> plain", edit.applyTo(source))
    }

    @Test
    fun `quote then unquote returns the source`() {
        val source = "  - item one\nbody *text*"
        val all = SourceRange(0, source.length)
        val quoted = toggleBlock(source, all, BlockKind.Quote).applyTo(source)
        val back = toggleBlock(quoted, SourceRange(0, quoted.length), BlockKind.Quote).applyTo(quoted)
        assertEquals(source, back)
    }

    @Test
    fun `the toolbar shows a quote as active only when every line is one`() {
        assertTrue(activeFormats("> a\n> b", SourceRange(0, 7)).quote)
        assertFalse(activeFormats("> a\nb", SourceRange(0, 5)).quote)
    }

    @Test
    fun `quote markers are drawn only when the platform draws quotes`() {
        val source = "> > deep"
        assertTrue(markerRewrites(source, SourceRange(0), editing = false).isEmpty())
        val rewrite = markerRewrites(source, SourceRange(0), editing = false, quotes = true).single()
        assertEquals(MarkerRewrite(0, 4, "\u2003\u200B\u2003\u200B"), rewrite)
    }

    @Test
    fun `a drawn quote moves no offset`() {
        val source = "  >>a **b**\n> c"
        val rewrites = markerRewrites(source, SourceRange(0), editing = false, quotes = true)
        val quotes = rewrites.filter { it.replacement.contains(QUOTE_LEVEL_GLYPH) }
        assertEquals(listOf("  \u2003\u2003", "\u2003\u2001"), quotes.map { it.replacement })
        quotes.forEach { assertEquals(it.end - it.start, it.replacement.length) }
    }

    @Test
    fun `a shallower quote line pads to its block's deepest level and a blank line ends the block`() {
        val source = "> a\n> > > b\n> c\n\n> d"
        val drawn = markerRewrites(source, SourceRange(0), editing = false, quotes = true).map { it.replacement }
        assertEquals(
            listOf("\u2003\u2001", "\u2003\u200B\u2003\u200B\u2003\u200B", "\u2003\u2001", "\u2003\u200B"),
            drawn,
        )
        // A line with no space to spend draws only its bars.
        assertEquals("\u2003", quoteRewrite(">x", parseMarkdown(">x").lines.single(), depth = 3).replacement)
    }

    @Test
    fun `the cursor's quote line keeps its markers`() {
        val source = "> a\n> b"
        val rewrites = markerRewrites(source, SourceRange(1), editing = true, quotes = true)
        assertEquals(listOf(4), rewrites.map { it.start })
    }
}
