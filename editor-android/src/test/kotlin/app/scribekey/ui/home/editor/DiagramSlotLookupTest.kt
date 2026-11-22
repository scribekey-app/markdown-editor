package app.scribekey.ui.home.editor

import app.scribekey.markdown.editor.BlockSlot
import app.scribekey.markdown.editor.asRewrites
import app.scribekey.markdown.SourceRange
import app.scribekey.markdown.UNCHECKED_GLYPH
import app.scribekey.markdown.listGlyphLineAt
import app.scribekey.markdown.markerRewrites
import app.scribekey.markdown.taskToggleAtDrawnOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class DiagramSlotLookupTest {

    @Test
    fun `a box below a drawn diagram is found where it was drawn`() {
        val source = "```mermaid\ngraph TD\nA-->B\n```\n- [ ] a"
        val fenceEnd = source.indexOf("- [ ]")
        val diagrams = listOf(BlockSlot(0, fenceEnd, 0f))
        var drawn = source
        markerRewrites(source, SourceRange(0), editing = false, diagrams = diagrams.asRewrites()).asReversed()
            .forEach { drawn = drawn.replaceRange(it.start, it.end, it.replacement) }
        val box = drawn.indexOf(UNCHECKED_GLYPH.first())

        val edit = taskToggleAtDrawnOffset(
            source,
            SourceRange(0),
            box,
            editing = false,
            diagrams = diagrams.asRewrites(),
        )
        assertEquals("```mermaid\ngraph TD\nA-->B\n```\n- [x] a", edit?.applyTo(source))
        assertEquals(fenceEnd, listGlyphLineAt(source, box, editing = false, diagrams = diagrams.asRewrites())?.start)
    }
}
