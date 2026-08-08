package app.scribekey.ui.home.editor

import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import app.scribekey.ui.home.TranscriptLineHeight
import app.scribekey.ui.home.TranscriptTextSize

/** One style to apply, kept separate from the buffer so the mapping can be tested without one. */
internal sealed interface MarkdownStyle {
    val start: Int
    val end: Int

    data class Span(val style: SpanStyle, override val start: Int, override val end: Int) : MarkdownStyle
    data class Paragraph(val style: ParagraphStyle, override val start: Int, override val end: Int) : MarkdownStyle
}

/**
 * Heading sizes, as multiples of the transcript's own body size.
 *
 * Three tiers, with H4 to H6 rendering as H3 — the toolbar writes H2 and the rewriting prompts emit
 * at most H3, so deeper levels exist to be *readable*, not to be distinct.
 */
private const val H1_SCALE = 1.5f
private const val H2_SCALE = 1.28f
private const val H3_SCALE = 1.12f
private val HEADING_SCALE = listOf(H1_SCALE, H2_SCALE, H3_SCALE)

/** Where a wrapped list line resumes, so continuation text aligns under the first word. */
private val LIST_INDENT = 1.4.em

/**
 * Syntax characters are dimmed, never hidden.
 *
 * Hiding them needs offset mapping, and an offset-mapping bug puts the cursor somewhere the user
 * did not click — the worst class of text-editor bug there is. Dimming keeps input length equal to
 * output length, so the mapping is the identity and there is nothing to get wrong.
 */
private const val SYNTAX_ALPHA = 0.38f

/**
 * Renders markdown source live, without changing a character of it.
 *
 * `addStyle` is the only thing this calls: no `replace`, no `append`, no `setSelection`. That is
 * what keeps `TeachTarget.range` and the search highlighter — both of which hold raw character
 * offsets — correct for free.
 *
 * **The buffer is reparsed on every call, deliberately.** `addStyle` ends in `requireValidStyleRange`,
 * so a cache keyed on a stale string does not render the wrong thing, it throws and takes the field
 * with it. Parsing is one line scan over a transcript, which is cheaper than being wrong.
 *
 * There is also a silent failure mode worth knowing about: `addStyle` opens by reading
 * `ComposeFoundationFlags.isBasicTextFieldStyledTextEnabled` and returns early if it is off. It is
 * on in `1.12.0-beta01`. If a future Compose bump flips it, rendering goes flat with no exception
 * and no log — the screenshot baselines are what would catch that, which is why one of them carries
 * a heading, a list and a bold run.
 */
internal class MarkdownOutputTransformation(
    private val syntaxColor: Color,
    private val bodySize: TextUnit = TranscriptTextSize,
    private val bodyLineHeight: TextUnit = TranscriptLineHeight,
) : OutputTransformation {

    override fun TextFieldBuffer.transformOutput() {
        markdownStyles(asCharSequence(), syntaxColor, bodySize, bodyLineHeight).forEach {
            when (it) {
                is MarkdownStyle.Span -> addStyle(it.style, it.start, it.end)
                is MarkdownStyle.Paragraph -> addStyle(it.style, it.start, it.end)
            }
        }
    }
}

@Composable
internal fun rememberMarkdownTransformation(): OutputTransformation {
    val syntaxColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = SYNTAX_ALPHA)
    return remember(syntaxColor) { MarkdownOutputTransformation(syntaxColor) }
}

/**
 * Every style the source calls for, in application order: block, then emphasis, then the dimmed
 * syntax on top — so a marker inside a bold run keeps the weight and loses only the colour.
 */
internal fun markdownStyles(
    source: CharSequence,
    syntaxColor: Color,
    bodySize: TextUnit = TranscriptTextSize,
    bodyLineHeight: TextUnit = TranscriptLineHeight,
): List<MarkdownStyle> {
    val document = parseMarkdown(source)
    val styles = mutableListOf<MarkdownStyle>()
    document.lines.forEach { line -> styles += lineStyles(line, source.length, bodySize, bodyLineHeight) }
    document.inline.forEach { span -> styles += emphasisStyle(span) }
    styles += syntaxStyles(document, syntaxColor)
    return styles.filter { it.end > it.start && it.end <= source.length }
}

private fun lineStyles(
    line: MarkdownLine,
    sourceLength: Int,
    bodySize: TextUnit,
    bodyLineHeight: TextUnit,
): List<MarkdownStyle> {
    // Paragraph ranges tile the source: every line gets one, and each runs to the start of the
    // next. Neither half of that is optional. Leave a line out and its terminating newline sits in
    // a paragraph of its own, which draws a blank line between adjacent list items; stop short of
    // the newline and the same thing happens for a different reason. Only a rendered frame shows
    // either — no unit test can see a spurious line.
    val paragraphEnd = minOf(line.end + 1, sourceLength)
    return when (line.kind) {
        BlockKind.Body -> listOf(MarkdownStyle.Paragraph(ParagraphStyle(), line.start, paragraphEnd))
        BlockKind.Heading -> {
            val scale = HEADING_SCALE[(line.level - 1).coerceIn(0, HEADING_SCALE.lastIndex)]
            listOf(
                MarkdownStyle.Span(
                    SpanStyle(fontSize = bodySize * scale, fontWeight = FontWeight.SemiBold),
                    line.start,
                    line.end,
                ),
                // The field pins a body lineHeight on its own textStyle, which would clip an
                // enlarged heading without this.
                MarkdownStyle.Paragraph(
                    ParagraphStyle(lineHeight = bodyLineHeight * scale),
                    line.start,
                    paragraphEnd,
                ),
            )
        }
        BlockKind.Bullet, BlockKind.Numbered -> listOf(
            MarkdownStyle.Paragraph(
                ParagraphStyle(textIndent = TextIndent(restLine = LIST_INDENT)),
                line.start,
                paragraphEnd,
            ),
        )
    }
}

private fun emphasisStyle(span: InlineSpan): MarkdownStyle.Span = MarkdownStyle.Span(
    style = when (span.emphasis) {
        Emphasis.Bold -> SpanStyle(fontWeight = FontWeight.Bold)
        Emphasis.Italic -> SpanStyle(fontStyle = FontStyle.Italic)
    },
    start = span.start,
    end = span.end,
)

private fun syntaxStyles(document: MarkdownDocument, syntaxColor: Color): List<MarkdownStyle> {
    val dim = SpanStyle(color = syntaxColor)
    val markers = document.lines
        .filter { it.kind != BlockKind.Body }
        .map { MarkdownStyle.Span(dim, it.start, it.markerEnd) }
    val delimiters = document.inline.flatMap {
        listOf(
            MarkdownStyle.Span(dim, it.start, it.start + it.markerLength),
            MarkdownStyle.Span(dim, it.end - it.markerLength, it.end),
        )
    }
    return markers + delimiters
}
