package app.scribekey.markdown.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import app.scribekey.markdown.MarkerOffsets
import app.scribekey.markdown.SourceRange
import app.scribekey.markdown.findMatches
import app.scribekey.markdown.markerRewrites
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FindHighlightsTest {

    private val matchBg = Color(0xFFCCE5FF)
    private val onMatch = Color(0xFF001D36)
    private val activeBg = Color(0xFF0061A4)
    private val onActive = Color(0xFFFFFFFF)

    private val testColors = MarkdownColors(
        syntax = Color.Gray,
        heading = Color.Blue,
        highlight = Color.Yellow,
        onHighlight = Color.Black,
        code = Color.LightGray,
    )

    private fun layerOf(matches: List<SourceRange>, activeIndex: Int): FindHighlightLayer =
        FindHighlightLayer(
            matches = matches,
            activeIndex = activeIndex,
            matchBackground = matchBg.toArgb(),
            onMatch = onMatch.toArgb(),
            activeBackground = activeBg.toArgb(),
            onActive = onActive.toArgb(),
        )

    private class StubMark(
        override val offset: Int,
        override val inline: Boolean = true,
        override val key: Long = 1L,
        override val glyph: String = "\u200B",
    ) : InlineMark

    @Test
    fun mapsMatchesAcrossHiddenMarkdownMarkersInPresentation() {
        val source = "## **Alpha** and _alpha_ notes"
        val matches = findMatches(source, "alpha")
        val layer = layerOf(matches, activeIndex = 1)
        val presented = markdownPresentation(AnnotatedString(source), testColors, findHighlights = layer)

        val inactiveSpans = presented.spanStyles.filter { it.item.background == matchBg }
        val activeSpans = presented.spanStyles.filter { it.item.background == activeBg }
        assertEquals(1, inactiveSpans.size)
        assertEquals(1, activeSpans.size)
        assertEquals("Alpha", presented.text.substring(inactiveSpans.first().start, inactiveSpans.first().end))
        assertEquals("alpha", presented.text.substring(activeSpans.first().start, activeSpans.first().end))
    }

    @Test
    fun mapsMatchesAcrossInlineMarkInsertSlots() {
        val source = "**Hello** world"
        val rewrites = markerRewrites(source, SourceRange(0), editing = false)
        val offsets = MarkerOffsets(rewrites)
        // Insert a 2-char mark slot right at the start of "Hello" (source offset 2 -> drawn offset 0)
        // and another 1-char mark slot right after "Hello" (source offset 7 -> drawn offset 5).
        val inserts = markInserts(
            listOf(StubMark(offset = 2, glyph = "MM"), StubMark(offset = 7, glyph = "X")),
            offsets,
        )
        val insertOffsets = MarkInsertOffsets(inserts)
        val layer = layerOf(findMatches(source, "hello"), activeIndex = 0)
        // Drawn text with marks is "MMHelloX world" (length 14)
        val spans = findHighlightSpans(source.length, layer, offsets, insertOffsets, drawnLength = 14)
        assertEquals(1, spans.size)
        assertEquals(2, spans.first().start)
        assertEquals(7, spans.first().end)
        assertEquals(activeBg, spans.first().style.background)
    }

    @Test
    fun clampsStaleOutOfBoundsRangesWithoutThrowing() {
        val source = "short"
        val offsets = MarkerOffsets(emptyList())
        val staleLayer = layerOf(
            listOf(SourceRange(0, 3), SourceRange(10, 20), SourceRange(2, 50)),
            activeIndex = 2,
        )
        val spans = findHighlightSpans(source.length, staleLayer, offsets, drawnLength = source.length)
        assertEquals(2, spans.size)
        assertEquals(0, spans[0].start)
        assertEquals(3, spans[0].end)
        assertEquals(2, spans[1].start)
        assertEquals(5, spans[1].end)
        assertEquals(activeBg, spans[1].style.background)
    }

    @Test
    fun slicesHighlightsAcrossMarkdownPartsPreservingActiveIndex() {
        val source = """
            intro target
            ```mermaid
            graph TD
            ```
            outro target end
        """.trimIndent()
        val parts = markdownParts(source, setOf("mermaid"))
        val matches = findMatches(source, "target")
        val layer = layerOf(matches, activeIndex = 1)

        val firstPart = parts[0]
        val secondPart = parts[1]
        val thirdPart = parts[2]

        val firstSlice = layer.slice(firstPart.start, firstPart.end)
        assertNotNull(firstSlice)
        assertEquals(1, firstSlice!!.matches.size)
        assertEquals(-1, firstSlice.activeIndex)
        assertEquals(SourceRange(6, 12), firstSlice.matches.first())

        assertNull(layer.slice(secondPart.start, secondPart.end))

        val thirdSlice = layer.slice(thirdPart.start, thirdPart.end)
        assertNotNull(thirdSlice)
        assertEquals(1, thirdSlice!!.matches.size)
        assertEquals(0, thirdSlice.activeIndex)
        val thirdText = source.substring(thirdPart.start, thirdPart.end)
        val active = thirdSlice.matches[thirdSlice.activeIndex]
        assertEquals("target", thirdText.substring(active.min, active.max))
    }

    @Test
    fun preservesCallerSuppliedSpansAlongsideFindHighlights() {
        val callerColor = Color(0xFFFFE082)
        val source = AnnotatedString(
            text = "Flagged target sentence",
            spanStyles = listOf(AnnotatedString.Range(SpanStyle(background = callerColor), 0, 7)),
        )
        val layer = layerOf(findMatches(source.text, "target"), activeIndex = 0)
        val presented = markdownPresentation(source, testColors, findHighlights = layer)

        assertTrue(presented.spanStyles.any { it.item.background == callerColor && it.start == 0 && it.end == 7 })
        assertTrue(presented.spanStyles.any { it.item.background == activeBg && it.start == 8 && it.end == 14 })
    }
}
