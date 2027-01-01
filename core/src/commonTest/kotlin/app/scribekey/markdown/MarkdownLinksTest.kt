package app.scribekey.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarkdownLinksTest {

    private fun applyRewrites(source: String, rewrites: List<MarkerRewrite>): String {
        var text = source
        rewrites.asReversed().forEach { text = text.replaceRange(it.start, it.end, it.replacement) }
        return text
    }

    private fun assertSortedNonOverlapping(rewrites: List<MarkerRewrite>, sourceLength: Int) {
        rewrites.forEach { rewrite ->
            assertTrue(rewrite.start >= 0, "start < 0: $rewrite")
            assertTrue(rewrite.end <= sourceLength, "end > $sourceLength: $rewrite")
            assertTrue(rewrite.end >= rewrite.start, "end < start: $rewrite")
        }
        rewrites.zipWithNext().forEach { (a, b) ->
            assertTrue(a.end <= b.start, "overlapping rewrites: $a and $b")
        }
    }

    @Test
    fun `parses single-line markdown links into document links`() {
        val source = "Read [the docs](https://scribekey.app/docs) and [email us](mailto:hi@scribekey.app)."
        val doc = parseMarkdown(source)
        assertEquals(2, doc.links.size)
        assertEquals("the docs", doc.links[0].text)
        assertEquals("https://scribekey.app/docs", doc.links[0].url)
        assertEquals("[the docs](https://scribekey.app/docs)", source.substring(doc.links[0].start, doc.links[0].end))
        assertEquals("the docs", source.substring(doc.links[0].labelStart, doc.links[0].labelEnd))
        assertEquals("email us", doc.links[1].text)
        assertEquals("mailto:hi@scribekey.app", doc.links[1].url)
    }

    @Test
    fun `parseMarkdownLines includes links with whole-document offsets`() {
        val source = "first line\nsee [guide](https://scribekey.app)\nlast"
        val start = source.indexOf("see")
        val partial = parseMarkdownLines(source, start, start + 5)
        assertEquals(1, partial.links.size)
        val link = partial.links.single()
        assertEquals("[guide](https://scribekey.app)", source.substring(link.start, link.end))
        assertEquals("guide", source.substring(link.labelStart, link.labelEnd))
    }

    @Test
    fun `skips links inside fenced code blocks frontmatter and inline code spans`() {
        val source = """
            ---
            ref: [fm](https://frontmatter.example)
            ---
            Inline `[code](https://code.example)` and [real](https://real.example).
            ```
            [fence](https://fence.example)
            ```
        """.trimIndent()
        val doc = parseMarkdown(source)
        assertEquals(listOf("real" to "https://real.example"), doc.links.map { it.text to it.url })
    }

    @Test
    fun `emphasis inside link label works while emphasis markers inside URL stay literal`() {
        val source = "[**bold** link](https://example.com/_api_guide_/~~v1~~/==new==)"
        val doc = parseMarkdown(source)
        assertEquals(1, doc.links.size)
        assertEquals(
            listOf(Emphasis.Bold to "**bold**"),
            doc.inline.map { it.emphasis to source.substring(it.start, it.end) },
        )
        val rewrites = markerRewrites(source, SourceRange(0), editing = false)
        assertSortedNonOverlapping(rewrites, source.length)
        assertEquals("bold link", applyRewrites(source, rewrites))
    }

    @Test
    fun `markerRewrites hides link syntax in read mode and off cursor line in edit mode`() {
        val source = "Line [one](https://one.example)\nLine [two](https://two.example)"
        val readRewrites = markerRewrites(source, SourceRange(0), editing = false)
        assertSortedNonOverlapping(readRewrites, source.length)
        assertEquals("Line one\nLine two", applyRewrites(source, readRewrites))

        // Cursor on first line: first link reveals syntax, second collapses.
        val editFirst = markerRewrites(source, SourceRange(5), editing = true)
        assertSortedNonOverlapping(editFirst, source.length)
        assertEquals("Line [one](https://one.example)\nLine two", applyRewrites(source, editFirst))

        // Cursor on second line: first collapses, second reveals syntax.
        val editSecond = markerRewrites(source, SourceRange(source.length), editing = true)
        assertSortedNonOverlapping(editSecond, source.length)
        assertEquals("Line one\nLine [two](https://two.example)", applyRewrites(source, editSecond))
    }

    @Test
    fun `markerRewrites stays sorted and non-overlapping with inline code inside URL and block markers`() {
        val cases = listOf(
            "- [ ] Check [docs](https://example.com/`x`) now",
            "## **[heading link](https://example.com)**",
            "- [x] ~~[struck](https://example.com)~~",
            "[](https://empty-label.example)",
            "[a](https://a.example)[b](https://b.example)",
        )
        cases.forEach { source ->
            val rewrites = markerRewrites(source, SourceRange(0), editing = false)
            assertSortedNonOverlapping(rewrites, source.length)
        }
    }

    @Test
    fun `safeLinkUrl allows only http https and mailto schemes`() {
        assertEquals("https://scribekey.app/docs", safeLinkUrl("https://scribekey.app/docs"))
        assertEquals("http://example.com", safeLinkUrl("  http://example.com  "))
        assertEquals("HTTPS://EXAMPLE.COM/Path", safeLinkUrl("HTTPS://EXAMPLE.COM/Path"))
        assertEquals("mailto:hello@scribekey.app", safeLinkUrl("mailto:hello@scribekey.app"))

        assertNull(safeLinkUrl("javascript:alert(1)"))
        assertNull(safeLinkUrl("JAVASCRIPT:alert(1)"))
        assertNull(safeLinkUrl("file:///etc/passwd"))
        assertNull(safeLinkUrl("data:text/html,<script>alert(1)</script>"))
        assertNull(safeLinkUrl("ftp://example.com/file"))
        assertNull(safeLinkUrl("https://"))
        assertNull(safeLinkUrl("https:///missing-host"))
        assertNull(safeLinkUrl("mailto:"))
        assertNull(safeLinkUrl("https://example.com/has space"))
        assertNull(safeLinkUrl("not-a-url"))
        assertNull(safeLinkUrl(""))
    }

    @Test
    fun `collapsedLinkUrlAtDrawnOffset resolves only collapsed safe links`() {
        val source = "See [docs](https://scribekey.app)\nBad [xss](javascript:alert(1))\nCursor line"
        val cursorOnLast = SourceRange(source.length)
        // Drawn text: "See docs\nBad xss\nCursor line"
        // "docs" is at drawn indices 4..8.
        assertEquals(
            "https://scribekey.app",
            collapsedLinkUrlAtDrawnOffset(source, cursorOnLast, drawnOffset = 5, editing = true),
        )
        // Outside label ("See ") -> null
        assertNull(collapsedLinkUrlAtDrawnOffset(source, cursorOnLast, drawnOffset = 2, editing = true))
        // Unsafe scheme ("xss" is at drawn 13..16) -> null
        assertNull(collapsedLinkUrlAtDrawnOffset(source, cursorOnLast, drawnOffset = 14, editing = true))
        // When cursor is on line 0, link is expanded -> null in edit mode, resolved in read mode.
        assertNull(collapsedLinkUrlAtDrawnOffset(source, SourceRange(0), drawnOffset = 5, editing = true))
        assertEquals(
            "https://scribekey.app",
            collapsedLinkUrlAtDrawnOffset(source, SourceRange(0), drawnOffset = 5, editing = false),
        )
    }

    private fun assertCollapsedLinksMatch(
        source: String,
        document: MarkdownDocument,
        selection: SourceRange,
        editing: Boolean,
        diagrams: List<MarkerRewrite>,
        startsNote: Boolean,
        quotes: Boolean,
    ) {
        val rewrites = markerRewrites(source, document, selection, editing, diagrams, quotes)
        val offsets = MarkerOffsets(rewrites)
        val drawnLength = source.length + offsets.delta
        for (drawnOffset in 0..drawnLength) {
            val expected = collapsedLinkUrlAtDrawnOffset(
                source, selection, drawnOffset, editing, diagrams, startsNote, quotes,
            )
            assertEquals(
                expected,
                collapsedLinkUrlAtDrawnOffset(document, rewrites, selection, drawnOffset, editing),
            )
            assertEquals(
                expected,
                collapsedLinkUrlAtDrawnOffset(document, rewrites, selection, drawnOffset, editing, offsets),
            )
        }
    }

    @Test
    fun `precomputed collapsedLinkUrlAtDrawnOffset matches source overload with and without offsets`() {
        val source = """
            ---
            ref: [fm](https://frontmatter.example)
            ---
            - [ ] See [docs](https://scribekey.app) and [bad](javascript:alert(1))
            > Quoted [guide](https://scribekey.app/guide)
            ```mermaid
            graph TD
            A-->B
            ```
            Tail [mail](mailto:hi@scribekey.app)
        """.trimIndent()
        val fenceStart = source.indexOf("```mermaid")
        val fenceEnd = source.indexOf("```", fenceStart + 3) + 3
        val diagram = listOf(MarkerRewrite(fenceStart, fenceEnd, " "))
        val firstLinkLine = source.indexOf("- [ ] See")
        val selections = listOf(
            SourceRange(0),
            SourceRange(firstLinkLine + 10),
            SourceRange(source.length),
        )
        val modes = listOf(false to false, false to true, true to false, true to true)
        for (startsNote in listOf(true, false)) {
            val document = parseMarkdown(source, startsNote)
            for ((editing, quotes) in modes) {
                for (diagrams in listOf(emptyList(), diagram)) {
                    selections.forEach { selection ->
                        assertCollapsedLinksMatch(source, document, selection, editing, diagrams, startsNote, quotes)
                    }
                }
            }
        }
    }

    @Test
    fun `parseMarkdown stays linear in character reads with a trailing bracket on a 5000-line note`() {
        val note = List(5_000) { i -> "Line $i with ordinary prose text" }.joinToString("\n") + "\n["
        var reads = 0L
        val counting = CountingCharSequence(note) { reads++ }

        val doc = parseMarkdown(counting)

        assertTrue(doc.links.isEmpty())
        val limit = 20L * note.length
        assertTrue(reads < limit, "Expected linear reads < $limit for length ${note.length}, got $reads")
    }

    @Test
    fun `bounded link scanning preserves empty labels nested brackets and inline code exclusions`() {
        val source = "[]() and [a [b](https://nested.example) and [c `[` d](https://code.example) and [unclosed"
        val doc = parseMarkdown(source)
        assertEquals(
            listOf(
                "" to "",
                "b" to "https://nested.example",
                "c `[` d" to "https://code.example",
            ),
            doc.links.map { it.text to it.url },
        )
    }

    private class CountingCharSequence(
        private val delegate: CharSequence,
        private val offset: Int = 0,
        override val length: Int = delegate.length,
        private val onRead: () -> Unit,
    ) : CharSequence {
        override fun get(index: Int): Char {
            onRead()
            return delegate[offset + index]
        }

        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
            CountingCharSequence(delegate, offset + startIndex, endIndex - startIndex, onRead)

        override fun toString(): String {
            repeat(length) { onRead() }
            return delegate.subSequence(offset, offset + length).toString()
        }
    }
}
