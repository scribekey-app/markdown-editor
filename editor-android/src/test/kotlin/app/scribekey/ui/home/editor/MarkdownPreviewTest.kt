package app.scribekey.ui.home.editor

import app.scribekey.markdown.editor.MarkdownColors
import app.scribekey.markdown.editor.MarkdownStyle
import app.scribekey.markdown.editor.drawnStyles
import app.scribekey.markdown.editor.markdownPresentation
import app.scribekey.markdown.editor.toSourceRange
import app.scribekey.markdown.SourceRange
import app.scribekey.markdown.markerRewrites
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
        assertTrue(markerRewrites(source, SourceRange(0), editing = false).isNotEmpty())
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
        markerRewrites(source, selection.toSourceRange()).asReversed().forEach {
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
        markerRewrites("$source\nx", SourceRange(source.length + 1))

    @Test
    fun `every mapped style range is valid against the drawn text`() {
        val source = "## Standup\n\n- [ ] todo\n- [x] done\n- alpha\n" +
            "run **fast** and _slow_ and ==lit== and ~~out~~ and `code`\n" +
            "1. numbered\n```\nval x = 1\n```\n  - indented\ntrailing"
        val colors = previewColors()
        listOf(TextRange(0), TextRange(5), TextRange(25), TextRange(60), TextRange(0, source.length))
            .forEach { selection ->
                val rewrites = markerRewrites(source, selection.toSourceRange())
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

    private fun referenceReadOnlyText(source: String, colors: MarkdownColors): String {
        val rewrites = markerRewrites(
            source = source,
            selection = SourceRange(0),
            editing = false,
            quotes = colors.quote != Color.Unspecified,
        )
        var text = source
        rewrites.asReversed().forEach { text = text.replaceRange(it.start, it.end, it.replacement) }
        return text
    }

    @Test
    fun `read only presentation preserves plain text when there are no rewrites`() {
        val colors = previewColors()
        listOf("", "Plain text with no markdown syntax.", "Line one\nLine two\n1. numbered item").forEach { source ->
            assertTrue(markerRewrites(source, SourceRange(0), editing = false).isEmpty())
            val shown = markdownPresentation(androidx.compose.ui.text.AnnotatedString(source), colors)
            assertEquals(source, shown.text)
        }
    }

    @Test
    fun `read only presentation matches reference output for adjacent nested delimiters and EOF code fences`() {
        val colors = previewColors().copy(quote = Color.Gray)
        val cases = listOf(
            "## **bold heading**",
            "- _italic bullet_\n- [x] ~~done task~~",
            "**_nested bold italic_** and **a****b**",
            "> **quoted** _line_\n> second",
            "Before\n```kotlin\nval x = 1\n```",
            "```\n```",
        )
        cases.forEach { source ->
            val expected = referenceReadOnlyText(source, colors)
            val shown = markdownPresentation(androidx.compose.ui.text.AnnotatedString(source), colors)
            assertEquals("mismatch for: $source", expected, shown.text)
            shown.spanStyles.forEach { span ->
                assertTrue(span.start >= 0 && span.end <= shown.text.length && span.end > span.start)
            }
            shown.paragraphStyles.forEach { para ->
                assertTrue(para.start >= 0 && para.end <= shown.text.length && para.end >= para.start)
            }
        }
    }

    @Test
    fun `read only presentation scales cleanly and matches reference on a large multi-block note`() {
        val colors = previewColors().copy(quote = Color.Gray)
        val block = "## Standup Notes\n" +
            "- [ ] Review **bold** and _italic_ and ==highlighted== items\n" +
            "- [x] Ship ~~old~~ `code` fix\n" +
            "> **Speaker:** Keep _nested_ **delimiters** aligned\n" +
            "```kotlin\nval result = compute()\n```\n\n"
        val source = buildString {
            repeat(250) { append(block) }
        }
        val expected = referenceReadOnlyText(source, colors)
        val annotated = androidx.compose.ui.text.AnnotatedString.Builder(source).apply {
            val matchIndex = source.indexOf("compute()")
            addStyle(androidx.compose.ui.text.SpanStyle(color = Color.Red), matchIndex, matchIndex + "compute()".length)
        }.toAnnotatedString()

        val shown = markdownPresentation(annotated, colors)

        assertEquals(expected, shown.text)
        val searchSpan = shown.spanStyles.single { it.item.color == Color.Red }
        assertEquals("compute()", shown.text.substring(searchSpan.start, searchSpan.end))
    }

    @Test
    fun `read only presentation hides link syntax and attaches LinkAnnotation only for safe URLs`() {
        val clicked = mutableListOf<String>()
        val source = "Open [docs](https://scribekey.app/docs), [mail](mailto:hi@scribekey.app), " +
            "and [bad](javascript:void) or [local](file:///etc/passwd)."
        val colors = previewColors().copy(link = Color.Magenta)
        val shown = markdownPresentation(
            androidx.compose.ui.text.AnnotatedString(source),
            colors,
            onLinkClick = { clicked += it },
        )

        assertEquals("Open docs, mail, and [bad](javascript:void) or [local](file:///etc/passwd).", shown.text)
        val links = shown.getLinkAnnotations(0, shown.length)
        assertEquals(2, links.size)

        val docsLink = links[0]
        assertEquals("docs", shown.text.substring(docsLink.start, docsLink.end))
        val docsUrl = docsLink.item as androidx.compose.ui.text.LinkAnnotation.Url
        assertEquals("https://scribekey.app/docs", docsUrl.url)
        docsUrl.linkInteractionListener?.onClick(docsUrl)

        val mailLink = links[1]
        assertEquals("mail", shown.text.substring(mailLink.start, mailLink.end))
        val mailUrl = mailLink.item as androidx.compose.ui.text.LinkAnnotation.Url
        assertEquals("mailto:hi@scribekey.app", mailUrl.url)
        mailUrl.linkInteractionListener?.onClick(mailUrl)

        assertEquals(listOf("https://scribekey.app/docs", "mailto:hi@scribekey.app"), clicked)
        // Label styling uses link color and underline.
        assertTrue(
            shown.spanStyles.any {
                it.start == docsLink.start && it.end == docsLink.end &&
                    it.item.color == Color.Magenta &&
                    it.item.textDecoration == androidx.compose.ui.text.style.TextDecoration.Underline
            },
        )
    }

    @Test
    fun `read only presentation keeps task checkbox toggles working on lines with links`() {
        val source = "- [ ] Read [docs](https://scribekey.app)"
        val shown = markdownPresentation(androidx.compose.ui.text.AnnotatedString(source), previewColors())
        assertEquals("☐ Read docs", shown.text)
        val toggle = app.scribekey.markdown.taskToggleAtDrawnOffset(
            source,
            SourceRange(0),
            drawnOffset = 0,
            editing = false,
        )
        assertEquals("- [x] Read [docs](https://scribekey.app)", toggle?.applyTo(source))
    }
}
