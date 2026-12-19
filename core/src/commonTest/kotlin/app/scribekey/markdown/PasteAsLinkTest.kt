package app.scribekey.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PasteAsLinkTest {
    private val url = "https://scribekey.app/docs"

    @Test
    fun `a web address over a word writes a link and leaves the cursor after it`() {
        val source = "read the docs now"
        val edit = pasteAsLink(source, SourceRange(9, 13), url)!!
        assertEquals("read the [docs]($url) now", edit.applyTo(source))
        assertEquals(SourceRange(9 + "[docs]($url)".length), edit.selection)
    }

    @Test
    fun `a backwards selection and surrounding whitespace on the paste still link`() {
        val source = "read the docs"
        val edit = pasteAsLink(source, SourceRange(13, 9), "  http://a.b\n")!!
        assertEquals("read the [docs](http://a.b)", edit.applyTo(source))
    }

    @Test
    fun `everything else stays a plain paste`() {
        val source = "read the docs\nnext line"
        assertNull(pasteAsLink(source, SourceRange(9), url), "no selection")
        assertNull(pasteAsLink(source, SourceRange(9, 13), "some words"), "not an address")
        assertNull(pasteAsLink(source, SourceRange(9, 13), "scribekey.app"), "bare domain")
        assertNull(pasteAsLink(source, SourceRange(9, 13), "https://"), "scheme alone")
        assertNull(pasteAsLink(source, SourceRange(9, 13), "$url and more"), "address with words")
        assertNull(pasteAsLink(source, SourceRange(9, 18), url), "selection over a line break")
        assertNull(pasteAsLink("a   b", SourceRange(1, 4), url), "blank selection")
    }

    @Test
    fun `a selection in or overlapping a link or code stays plain`() {
        val linked = "see [the docs](https://x.y) here"
        assertNull(pasteAsLink(linked, SourceRange(9, 13), url), "inside the label")
        assertNull(pasteAsLink(linked, SourceRange(0, 8), url), "overlapping the link")
        assertEquals(
            "see [the docs](https://x.y) [here]($url)",
            pasteAsLink(linked, SourceRange(28, 32), url)!!.applyTo(linked),
            "beside a link",
        )
        assertNull(pasteAsLink("run `the code` now", SourceRange(5, 8), url), "inside a code span")
        assertNull(pasteAsLink("```\nthe code\n```", SourceRange(4, 7), url), "inside a code block")
    }

    @Test
    fun `linkAt finds the enclosing link across its label address and boundaries`() {
        val source = "see [the docs]($url) and [more](https://example.com)"
        val expected = LinkSpan(start = 4, end = 4 + "[the docs]($url)".length, text = "the docs", url = url)
        assertEquals(expected, linkAt(source, SourceRange(4)), "at opening bracket")
        assertEquals(expected, linkAt(source, SourceRange(8)), "inside label")
        assertEquals(expected, linkAt(source, SourceRange(20)), "inside url")
        assertEquals(expected, linkAt(source, SourceRange(expected.end)), "at closing paren")
        assertEquals(expected, linkAt(source, SourceRange(5, 13)), "selection inside label")
        assertNull(linkAt(source, SourceRange(3)), "before link")
        assertNull(linkAt(source, SourceRange(expected.end + 1)), "between links")
        assertNull(linkAt(source, SourceRange(0, 10)), "selection crossing outside link")
        val second = linkAt(source, SourceRange(source.indexOf("more") + 1))
        assertEquals("more", second?.text)
        assertEquals("https://example.com", second?.url)
    }

    @Test
    fun `linkAt ignores links in code spans code blocks frontmatter and multi-line selections`() {
        val inCodeSpan = "run `[label]($url)` now"
        assertNull(linkAt(inCodeSpan, SourceRange(inCodeSpan.indexOf("label") + 1)), "inside inline code")

        val afterCodeSpan = "`[fake](https://a.b)` and [real]($url)"
        assertNull(linkAt(afterCodeSpan, SourceRange(3)), "fake link in inline code")
        assertEquals("real", linkAt(afterCodeSpan, SourceRange(afterCodeSpan.indexOf("real") + 1))?.text)

        val codeInLabel = "see [`code`]($url) now"
        assertEquals("`code`", linkAt(codeInLabel, SourceRange(codeInLabel.indexOf("code") + 1))?.text)

        val inCodeBlock = "```\n[label]($url)\n```"
        assertNull(linkAt(inCodeBlock, SourceRange(inCodeBlock.indexOf("label") + 1)), "inside fenced code block")

        val inFrontmatter = "---\ntitle: [label]($url)\n---\n[body]($url)"
        assertNull(linkAt(inFrontmatter, SourceRange(inFrontmatter.indexOf("label") + 1)), "inside frontmatter")
        assertEquals("body", linkAt(inFrontmatter, SourceRange(inFrontmatter.indexOf("body") + 1))?.text)

        val multiLine = "[one]($url)\n[two]($url)"
        assertNull(linkAt(multiLine, SourceRange(2, multiLine.length - 2)), "multi-line selection")

        val nestedOpen = "note [draft [label]($url)"
        assertEquals("label", linkAt(nestedOpen, SourceRange(nestedOpen.indexOf("label") + 1))?.text)
    }
}
