package app.scribekey.ui.home.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The drawn text and the styles on it are computed from two different passes over the same source,
 * and they have to agree to the character. A mapping that is off by one is not a cosmetic bug: the
 * styles go on through `addStyle`, which ends in `requireValidStyleRange` and throws.
 *
 * [drawn] is what the buffer would read after the rewrites, worked out the same way
 * `transformOutput` does it — last first, so each replacement's indices are still the source's.
 */
class MarkdownPreviewTest {

    @Test
    fun `read only previews hide fences and preserve literal code content`() {
        val source = "Before\n```text\n**literal** * _name_\n```\nAfter"
        assertEquals(
            "Before\n**literal** * _name_\nAfter",
            markdownPresentation(androidx.compose.ui.text.AnnotatedString(source)).text,
        )
    }

    @Test
    fun `read only text hides speaker syntax even on the saved cursor line`() {
        val source = "**Trent:** Hello.\n\n**Speaker 2:** Use * literally and snake_case."
        assertEquals(
            "Trent: Hello.\n\nSpeaker 2: Use * literally and snake_case.",
            markdownPresentation(androidx.compose.ui.text.AnnotatedString(source)).text,
        )
        assertTrue(markerRewrites(source, TextRange(0), editing = false).isNotEmpty())
        assertEquals("**Trent:** Hello.", source.substringBefore('\n'))
    }

    @Test
    fun `preview keeps search emphasis on the same words after hiding syntax`() {
        val source = androidx.compose.ui.text.AnnotatedString.Builder("**Trent:** Hello")
        source.addStyle(androidx.compose.ui.text.SpanStyle(color = Color.Red), 11, 16)
        val shown = markdownPresentation(source.toAnnotatedString())
        assertEquals("Trent: Hello", shown.text)
        val searchStyle = shown.spanStyles.single { it.item.color == Color.Red }
        assertEquals(7, searchStyle.start)
        assertEquals(12, searchStyle.end)
    }

    @Test
    fun `source search style keeps priority over markdown style`() {
        val source = androidx.compose.ui.text.AnnotatedString.Builder("**bold**")
        source.addStyle(
            androidx.compose.ui.text.SpanStyle(
                color = Color.Red,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
            ),
            2,
            6,
        )

        val shown = markdownPresentation(source.toAnnotatedString(), previewColors())

        assertEquals("bold", shown.text)
        val sourceStyle = shown.spanStyles.last()
        assertEquals(Color.Red, sourceStyle.item.color)
        assertEquals(androidx.compose.ui.text.font.FontWeight.Medium, sourceStyle.item.fontWeight)
    }

    private fun previewColors() = MarkdownColors(
        syntax = Color.Gray,
        heading = Color.Blue,
        highlight = Color.Yellow,
        onHighlight = Color.Black,
        code = Color.DarkGray,
    )

    @Test
    fun `read only preview keeps markdown emphasis and block styling`() {
        val source = "~~cancel~~ **bold** _italic_ ==marked== `code`\n## Heading\n- item"
        val shown = markdownPresentation(androidx.compose.ui.text.AnnotatedString(source), previewColors())

        assertEquals("cancel bold italic marked code\nHeading\n• item", shown.text)
        val spans = shown.spanStyles
        assertTrue(spans.any { it.item.textDecoration == androidx.compose.ui.text.style.TextDecoration.LineThrough })
        assertTrue(spans.any { it.item.fontWeight == androidx.compose.ui.text.font.FontWeight.Bold })
        assertTrue(spans.any { it.item.fontStyle == androidx.compose.ui.text.font.FontStyle.Italic })
        assertTrue(spans.any { it.item.background == Color.Yellow })
        assertTrue(spans.any { it.item.fontFamily == androidx.compose.ui.text.font.FontFamily.Monospace })
        assertTrue(spans.any { it.item.fontSize != androidx.compose.ui.unit.TextUnit.Unspecified })
    }

    private fun drawn(source: String, selection: TextRange): String {
        var text = source
        markerRewrites(source, selection).asReversed().forEach {
            text = text.replaceRange(it.start, it.end, it.replacement)
        }
        return text
    }

    /**
     * The cursor is always on some line, so "nowhere near it" needs a line to be on. Every test
     * that is about the drawn form parks it on a trailing one and drops that line from the result.
     */
    private fun away(source: String): String =
        drawn("$source\nx", TextRange(source.length + 1)).removeSuffix("\nx")

    private fun rewritesAway(source: String) =
        markerRewrites("$source\nx", TextRange(source.length + 1))

    @Test
    fun `a bullet is drawn as a dot`() {
        assertEquals("• alpha\n• beta", away("- alpha\n* beta"))
    }

    @Test
    fun `a checklist is drawn as a box, ticked or empty`() {
        assertEquals("☐ todo\n☑ done", away("- [ ] todo\n- [x] done"))
    }

    @Test
    fun `only the rendered checkbox resolves to a task toggle`() {
        val source = "- [ ] todo\nplain"
        val selection = TextRange(source.length)

        assertEquals("- [x] todo\nplain", taskToggleAtDrawnOffset(source, selection, 0)?.applyTo(source))
        assertEquals("- [x] todo\nplain", taskToggleAtDrawnOffset(source, selection, 1)?.applyTo(source))
        assertEquals(null, taskToggleAtDrawnOffset(source, selection, 2))
        assertEquals(null, taskToggleAtDrawnOffset(source, selection, 5))
    }

    @Test
    fun `the cursor's own line keeps its checkbox hit target until the cursor is in the marker`() {
        val source = "- [ ] todo"

        assertEquals("- [x] todo", taskToggleAtDrawnOffset(source, TextRange(8), 0)?.applyTo(source))
        assertEquals(null, taskToggleAtDrawnOffset(source, TextRange(3), 0))
    }

    @Test
    fun `indentation is not part of a rendered checkbox hit target`() {
        val source = "  * [ ] todo\nplain"
        val selection = TextRange(source.length)

        assertEquals(null, taskToggleAtDrawnOffset(source, selection, 1))
        assertEquals("  * [x] todo\nplain", taskToggleAtDrawnOffset(source, selection, 2)?.applyTo(source))
    }

    @Test
    fun `a heading loses its hashes and keeps its words`() {
        assertEquals("Standup", away("## Standup"))
    }

    @Test
    fun `emphasis delimiters are not drawn`() {
        assertEquals("run Kubernetes now", away("run **Kubernetes** now"))
        assertEquals("run Kubernetes now", away("run ==Kubernetes== now"))
    }

    @Test
    fun `indentation survives the symbol`() {
        assertEquals("    • alpha", away("    - alpha"))
    }

    @Test
    fun `numbers are left as they are, because the number is the symbol`() {
        assertEquals("1. alpha", away("1. alpha"))
    }

    @Test
    fun `a cursor inside a list marker spells that marker out`() {
        val source = "- [ ] todo\n- [x] done"
        assertEquals("- [ ] todo\n☑ done", drawn(source, TextRange(3)))
        assertEquals("☐ todo\n- [x] done", drawn(source, TextRange(15)))
    }

    @Test
    fun `a list marker stays a symbol while its own text is edited`() {
        val source = "- [ ] todo\n- one"
        // At the start of the item's text, in it, and on a new item with nothing typed yet.
        assertEquals("☐ todo\n• one", drawn(source, TextRange(6)))
        assertEquals("☐ todo\n• one", drawn(source, TextRange(14)))
        assertEquals("☐ ", drawn("- [ ] ", TextRange(6)))
    }

    @Test
    fun `a heading under the cursor still shows its hashes`() {
        assertEquals("## Standup", drawn("## Standup", TextRange(5)))
    }

    @Test
    fun `a selection keeps a marker drawn unless one of its ends is inside it`() {
        val source = "- one\n- two\n- three"
        assertEquals("• one\n• two\n• three", drawn(source, TextRange(2, 9)))
        assertEquals("• one\n- two\n• three", drawn(source, TextRange(2, 7)))
    }

    @Test
    fun `an inline run on the cursor's line keeps its delimiters`() {
        val source = "a **bold** b\nc **bold** d"
        assertEquals("a **bold** b\nc bold d", drawn(source, TextRange(4)))
    }

    @Test
    fun `the drawn length matches what the mapping predicts`() {
        val source = "## Standup\n- [ ] todo\n- alpha\nrun **fast** now\n1. last"
        listOf(TextRange(0), TextRange(15), TextRange(40), TextRange(2, 30)).forEach { selection ->
            val rewrites = markerRewrites(source, selection)
            assertEquals(drawn(source, selection).length, source.length + MarkerOffsets(rewrites).delta)
        }
    }

    @Test
    fun `every mapped style range is valid against the drawn text`() {
        val source = "## Standup\n\n- [ ] todo\n- [x] done\n- alpha\n" +
            "run **fast** and _slow_ and ==lit== and ~~out~~ and `code`\n" +
            "1. numbered\n```\nval x = 1\n```\n  - indented\ntrailing"
        val colors = previewColors()
        listOf(TextRange(0), TextRange(5), TextRange(25), TextRange(60), TextRange(0, source.length))
            .forEach { selection ->
                val rewrites = markerRewrites(source, selection)
                val length = drawn(source, selection).length
                drawnStyles(source, rewrites, colors).forEach {
                    assertTrue("start ${it.start} < 0", it.start >= 0)
                    assertTrue("end ${it.end} past $length", it.end <= length)
                    assertTrue("reversed ${it.start}..${it.end}", it.end > it.start)
                }
            }
    }

    @Test
    fun `paragraph ranges still tile the drawn text with no gap`() {
        val source = "## One\n\n- two\n- [ ] three\nplain"
        val padded = "$source\nx"
        val rewrites = rewritesAway(source)
        val ranges = drawnStyles(padded, rewrites, previewColors())
            .filterIsInstance<MarkdownStyle.Paragraph>()
            .sortedBy { it.start }
        assertEquals(0, ranges.first().start)
        assertEquals(away(source).length + "\nx".length, ranges.last().end)
        ranges.zipWithNext().forEach { (first, second) ->
            assertEquals("gap or overlap at ${first.end}", first.end, second.start)
        }
    }

    @Test
    fun `a hidden delimiter's own dim style is dropped rather than left on its neighbour`() {
        val source = "run **fast** now"
        val bold = drawnStyles("$source\nx", rewritesAway(source), previewColors())
            .filterIsInstance<MarkdownStyle.Span>()
            .single { it.style.fontWeight != null }
        // "run " is four characters and "fast" is four more.
        assertEquals(4, bold.start)
        assertEquals(8, bold.end)
    }
}
