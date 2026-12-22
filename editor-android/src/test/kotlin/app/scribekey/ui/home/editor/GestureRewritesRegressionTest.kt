package app.scribekey.ui.home.editor

import app.scribekey.markdown.BULLET_GLYPH
import app.scribekey.markdown.ListItemLabels
import app.scribekey.markdown.MarkerOffsets
import app.scribekey.markdown.SourceRange
import app.scribekey.markdown.UNCHECKED_GLYPH
import app.scribekey.markdown.collapsedLinkUrlAtDrawnOffset
import app.scribekey.markdown.editor.EditorGestureSnapshot
import app.scribekey.markdown.editor.EditorStyle
import app.scribekey.markdown.editor.ReaderGestureSnapshot
import app.scribekey.markdown.editor.drawnQuotes
import app.scribekey.markdown.editor.markdownPresentation
import app.scribekey.markdown.editor.readerQuotes
import app.scribekey.markdown.editor.readerTaskToggle
import app.scribekey.markdown.listGlyphLineAt
import app.scribekey.markdown.markerRewrites
import app.scribekey.markdown.parseMarkdown
import app.scribekey.markdown.taskToggleAtDrawnOffset
import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GestureRewritesRegressionTest {

    private fun testStyle(quote: Int? = 0xFF888888.toInt()): EditorStyle = EditorStyle(
        syntax = 0xFF666666.toInt(),
        heading = 0xFF111111.toInt(),
        highlight = 0xFFFFFF00.toInt(),
        onHighlight = 0xFF000000.toInt(),
        code = 0xFF333333.toInt(),
        tag = 0xFF0055FF.toInt(),
        taskBoxReachDp = 48f,
        dropLineDp = 2f,
        labels = ListItemLabels(
            check = { "Check $it" },
            uncheck = { "Uncheck $it" },
            moveUp = { "Move $it up" },
            moveDown = { "Move $it down" },
            caretCheck = "Check",
            caretUncheck = "Uncheck",
            caretUp = "Move up",
            caretDown = "Move down",
        ),
        quote = quote,
        quoteBarDp = 3f,
    )

    @Test
    fun `editor gesture touch-down and release invokes parseMarkdown and markerRewrites at most once`() {
        val source = """
            - [ ] milk
            - bread
            See [docs](https://scribekey.app) here
            tail cursor line
        """.trimIndent()
        val selection = SourceRange(source.length)
        val drawn = markdownPresentation(AnnotatedString(source)).text
        val boxOffset = drawn.indexOf(UNCHECKED_GLYPH.first())
        val bulletOffset = drawn.indexOf(BULLET_GLYPH.first())
        val linkOffset = drawn.indexOf("docs")
        val plainOffset = drawn.indexOf("here")

        // Simulate 4 full touch-down + release gestures (checkbox, bullet, link, plain text).
        for (targetOffset in listOf(boxOffset, bulletOffset, linkOffset, plainOffset)) {
            var parseCalls = 0
            var rewriteCalls = 0
            val snapshot = EditorGestureSnapshot.create(
                source = source,
                selection = selection,
                editing = true,
                diagrams = emptyList(),
                parse = { text ->
                    parseCalls++
                    parseMarkdown(text)
                },
                computeRewrites = { src, doc, sel, isEditing, diagrams ->
                    rewriteCalls++
                    markerRewrites(src, doc, sel, isEditing, diagrams)
                },
            )

            // Pointer down: toggle (2 reach probes) + glyph + item + link lookup
            val downEdit = snapshot.taskToggleAt(targetOffset)
                ?: snapshot.taskToggleAt((targetOffset - 1).coerceAtLeast(0))
            val downGlyph = snapshot.listGlyphLineAt(targetOffset)
            val downItem = downGlyph ?: downEdit?.let { snapshot.lineAt(it.start) }
            val downLink = if (downItem == null) snapshot.collapsedLinkUrlAt(targetOffset) else null

            // Pointer release: revalidate toggle / link and map drawn offset to source
            val upEdit = downEdit?.takeIf { snapshot.taskToggleAt(targetOffset) == it }
            val upLink = if (downLink != null) snapshot.collapsedLinkUrlAt(targetOffset) else null
            snapshot.toSource(targetOffset, emptyList())

            assertEquals(1, parseCalls)
            assertEquals(1, rewriteCalls)
            assertEquals(taskToggleAtDrawnOffset(source, selection, targetOffset, editing = true), upEdit)
            assertEquals(listGlyphLineAt(source, targetOffset, editing = true, selection = selection), downGlyph)
            if (downItem == null) {
                assertEquals(collapsedLinkUrlAtDrawnOffset(source, selection, targetOffset, editing = true), upLink)
            }
        }
    }

    @Test
    fun `reader gestures execute zero parseMarkdown and markerRewrites calls per touch on unchanged partText`() {
        val partText = """
            - [ ] milk
            - bread
            plain line
        """.trimIndent()
        val partStart = 20
        val drawn = markdownPresentation(AnnotatedString(partText)).text
        val boxOffset = drawn.indexOf(UNCHECKED_GLYPH.first())
        val bulletOffset = drawn.indexOf(BULLET_GLYPH.first())
        val plainOffset = drawn.indexOf("plain")

        var parseCalls = 0
        var rewriteCalls = 0
        val snapshot = ReaderGestureSnapshot.create(
            partText = partText,
            partStart = partStart,
            startsNote = false,
            parse = { text, startsNote ->
                parseCalls++
                parseMarkdown(text, startsNote)
            },
            computeRewrites = { text, doc ->
                rewriteCalls++
                markerRewrites(text, doc, SourceRange(0), editing = false)
            },
        )
        assertEquals(1, parseCalls)
        assertEquals(1, rewriteCalls)

        // Reset counters to assert 0 calls during repeated touch-down and release gestures.
        parseCalls = 0
        rewriteCalls = 0
        for (targetOffset in listOf(boxOffset, bulletOffset, plainOffset, boxOffset)) {
            val downEdit = snapshot.taskToggleAt(targetOffset)
                ?: snapshot.taskToggleAt((targetOffset - 1).coerceAtLeast(0))
            val downGlyph = snapshot.listGlyphLineAt(targetOffset)
            val upEdit = downEdit?.takeIf { snapshot.taskToggleAt(targetOffset) == it }
            snapshot.toSource(targetOffset)

            assertEquals(readerTaskToggle(partText, partStart, targetOffset, startsNote = false), upEdit)
            assertEquals(listGlyphLineAt(partText, targetOffset, startsNote = false), downGlyph)
        }
        assertEquals(0, parseCalls)
        assertEquals(0, rewriteCalls)
    }

    @Test
    fun `readerQuotes computes markerRewrites once per part and matches drawnQuotes`() {
        val partText = """
            - [ ] task
            > first quote **bold**
            >> nested quote
            tail
        """.trimIndent()
        val styleWithQuotes = testStyle(quote = 0xFF888888.toInt())
        var rewriteCalls = 0
        val actual = readerQuotes(partText, startsNote = true, style = styleWithQuotes) { text, starts ->
            rewriteCalls++
            markerRewrites(text, SourceRange(0), editing = false, startsNote = starts, quotes = true)
        }
        val expectedOffsets = MarkerOffsets(
            markerRewrites(partText, SourceRange(0), editing = false, startsNote = true),
        )
        val expected = drawnQuotes(partText, SourceRange(0), editing = false, expectedOffsets::map, startsNote = true)

        assertEquals(1, rewriteCalls)
        assertEquals(expected, actual)

        // When quotes are disabled in style, markerRewrites is not called at all.
        var disabledCalls = 0
        val empty = readerQuotes(partText, startsNote = true, style = testStyle(quote = null)) { text, starts ->
            disabledCalls++
            markerRewrites(text, SourceRange(0), editing = false, startsNote = starts, quotes = true)
        }
        assertEquals(0, disabledCalls)
        assertEquals(emptyList<Any>(), empty)
        assertNull(testStyle(quote = null).quote)
    }
}
