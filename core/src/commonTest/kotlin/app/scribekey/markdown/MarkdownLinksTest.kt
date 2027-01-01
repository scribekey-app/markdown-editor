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

    @Test
    fun `normalizeLinkUrl prepends https to bare domains and mailto to bare emails`() {
        assertEquals(LinkUrlResult("https://example.com", null), normalizeLinkUrl("example.com"))
        assertEquals(LinkUrlResult("https://example.com", null), normalizeLinkUrl("  example.com  "))
        assertEquals(
            LinkUrlResult("https://docs.scribekey.app/path?q=1#top", null),
            normalizeLinkUrl("docs.scribekey.app/path?q=1#top"),
        )
        assertEquals(
            LinkUrlResult("https://example.com:8080/api", null),
            normalizeLinkUrl("example.com:8080/api"),
        )
        assertEquals(
            LinkUrlResult("mailto:user@example.com", null),
            normalizeLinkUrl("user@example.com"),
        )
        assertEquals(
            LinkUrlResult("mailto:first.last+tag@sub.example.co.uk", null),
            normalizeLinkUrl("first.last+tag@sub.example.co.uk"),
        )
        assertEquals(
            LinkUrlResult("https://scribekey.app/docs", null),
            normalizeLinkUrl("https://scribekey.app/docs"),
        )
        assertEquals(
            LinkUrlResult("http://localhost:3000", null),
            normalizeLinkUrl("http://localhost:3000"),
        )
        assertEquals(
            LinkUrlResult("mailto:hi@scribekey.app", null),
            normalizeLinkUrl("mailto:hi@scribekey.app"),
        )
    }

    @Test
    fun `normalizeLinkUrl returns structured errors for blank whitespace bad schemes and missing hosts`() {
        assertEquals(LinkUrlResult(null, LinkUrlError.Empty), normalizeLinkUrl(""))
        assertEquals(LinkUrlResult(null, LinkUrlError.Empty), normalizeLinkUrl("   "))

        assertEquals(LinkUrlResult(null, LinkUrlError.Whitespace), normalizeLinkUrl("not a url"))
        assertEquals(
            LinkUrlResult(null, LinkUrlError.Whitespace),
            normalizeLinkUrl("https://example.com/has space"),
        )

        assertEquals(LinkUrlResult(null, LinkUrlError.Scheme), normalizeLinkUrl("javascript:alert(1)"))
        assertEquals(LinkUrlResult(null, LinkUrlError.Scheme), normalizeLinkUrl("JAVASCRIPT:alert(1)"))
        assertEquals(LinkUrlResult(null, LinkUrlError.Scheme), normalizeLinkUrl("ftp://example.com/file"))
        assertEquals(LinkUrlResult(null, LinkUrlError.Scheme), normalizeLinkUrl("file:///etc/passwd"))
        assertEquals(LinkUrlResult(null, LinkUrlError.Scheme), normalizeLinkUrl("data:text/html,hi"))

        assertEquals(LinkUrlResult(null, LinkUrlError.Host), normalizeLinkUrl("https://"))
        assertEquals(LinkUrlResult(null, LinkUrlError.Host), normalizeLinkUrl("https:///missing-host"))
        assertEquals(LinkUrlResult(null, LinkUrlError.Host), normalizeLinkUrl("https://?query"))
        assertEquals(LinkUrlResult(null, LinkUrlError.Host), normalizeLinkUrl("mailto:"))
        assertEquals(LinkUrlResult(null, LinkUrlError.Host), normalizeLinkUrl("not-a-url"))
        assertEquals(LinkUrlResult(null, LinkUrlError.Host), normalizeLinkUrl(".example.com"))
        assertEquals(LinkUrlResult(null, LinkUrlError.Host), normalizeLinkUrl("example."))
        assertEquals(LinkUrlResult(null, LinkUrlError.Host), normalizeLinkUrl("user@localhost"))
    }

    @Test
    fun `parses links whose URLs contain balanced parentheses without truncation`() {
        val url = "https://en.wikipedia.org/wiki/Markdown_(markup)"
        val source = "See [Markdown]($url) for details."
        val doc = parseMarkdown(source)
        assertEquals(1, doc.links.size)
        val link = doc.links.single()
        assertEquals("Markdown", link.text)
        assertEquals(url, link.url)
        assertEquals("[Markdown]($url)", source.substring(link.start, link.end))

        val rewrites = markerRewrites(source, SourceRange(0), editing = false)
        assertSortedNonOverlapping(rewrites, source.length)
        assertEquals("See Markdown for details.", applyRewrites(source, rewrites))

        val nested = "Read [nested](https://example.com/a_(b_(c))) now"
        val nestedLink = parseMarkdown(nested).links.single()
        assertEquals("https://example.com/a_(b_(c))", nestedLink.url)
        assertEquals("[nested](https://example.com/a_(b_(c)))", nested.substring(nestedLink.start, nestedLink.end))

        val unclosed = "Broken [link](https://example.com/(unclosed)"
        assertTrue(parseMarkdown(unclosed).links.isEmpty())
    }

    @Test
    fun `markerRewrites does not collapse links that fail safeLinkUrl`() {
        val source = "Keep [note](not a url) and [xss](javascript:alert(1)) and [bare](example.com)\n" +
            "Safe [ok](https://example.com)"
        val readRewrites = markerRewrites(source, SourceRange(0), editing = false)
        assertSortedNonOverlapping(readRewrites, source.length)
        assertEquals(
            "Keep [note](not a url) and [xss](javascript:alert(1)) and [bare](example.com)\nSafe ok",
            applyRewrites(source, readRewrites),
        )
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
