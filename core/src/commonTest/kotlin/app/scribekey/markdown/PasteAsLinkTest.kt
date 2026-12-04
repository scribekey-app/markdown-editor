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
}
