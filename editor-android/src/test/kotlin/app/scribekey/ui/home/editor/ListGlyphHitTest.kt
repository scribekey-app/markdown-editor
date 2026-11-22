package app.scribekey.ui.home.editor

import app.scribekey.markdown.editor.markdownPresentation
import app.scribekey.markdown.BULLET_GLYPH
import app.scribekey.markdown.SourceRange
import app.scribekey.markdown.UNCHECKED_GLYPH
import app.scribekey.markdown.listGlyphLineAt
import app.scribekey.markdown.markerRewrites
import app.scribekey.markdown.sourceOffsetAtDrawn
import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The glyph hits read against what Android draws, so they stay beside [markdownPresentation]. */
class ListGlyphHitTest {

    @Test
    fun `a bullet's, a box's and a number's glyphs are found, the words are not`() {
        val source = "- milk\n- [ ] eggs\n1. one"
        val drawn = markdownPresentation(AnnotatedString(source)).text

        assertEquals(0, listGlyphLineAt(source, drawn.indexOf(BULLET_GLYPH.trim()))?.start)
        assertEquals(source.indexOf("- [ ]"), listGlyphLineAt(source, drawn.indexOf(UNCHECKED_GLYPH.trim()))?.start)
        assertNull(listGlyphLineAt(source, drawn.indexOf("milk")))
        assertEquals(source.indexOf("1."), listGlyphLineAt(source, drawn.indexOf("1."))?.start)
        assertNull(listGlyphLineAt(source, drawn.indexOf("one")))
        assertEquals(0, listGlyphLineAt("2) two", 1)?.start)
    }

    @Test
    fun `a drawn offset maps back to its source, a glyph to its line's start`() {
        val source = "Intro\n  - [ ] eggs\nend"
        val rewrites = markerRewrites(source, SourceRange(0), editing = false)
        val drawn = markdownPresentation(AnnotatedString(source)).text

        assertEquals(source.indexOf("  - [ ]"), sourceOffsetAtDrawn(rewrites, drawn.indexOf(UNCHECKED_GLYPH.trim())))
        assertEquals(source.indexOf("eggs"), sourceOffsetAtDrawn(rewrites, drawn.indexOf("eggs")))
        assertEquals(source.indexOf("end"), sourceOffsetAtDrawn(rewrites, drawn.indexOf("end")))
        assertEquals(2, sourceOffsetAtDrawn(rewrites, 2))
    }
}
