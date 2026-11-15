package app.scribekey.ui.home.editor

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.TextUnit
import org.junit.Assert.assertEquals
import org.junit.Test

class DiagramSlotLookupTest {

    @Test
    fun `a box below a drawn diagram is found where it was drawn`() {
        val source = "```mermaid\ngraph TD\nA-->B\n```\n- [ ] a"
        val fenceEnd = source.indexOf("- [ ]")
        val diagrams = listOf(DiagramSlot(0, fenceEnd, TextUnit.Unspecified))
        var drawn = source
        markerRewrites(source, TextRange.Zero, editing = false, diagrams = diagrams).asReversed()
            .forEach { drawn = drawn.replaceRange(it.start, it.end, it.replacement) }
        val box = drawn.indexOf(UNCHECKED_GLYPH.first())

        val edit = taskToggleAtDrawnOffset(source, TextRange.Zero, box, editing = false, diagrams = diagrams)
        assertEquals("```mermaid\ngraph TD\nA-->B\n```\n- [x] a", edit?.applyTo(source))
        assertEquals(fenceEnd, listGlyphLineAt(source, box, editing = false, diagrams = diagrams)?.start)
    }
}
