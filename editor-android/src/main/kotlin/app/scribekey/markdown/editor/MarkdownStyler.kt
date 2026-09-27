package app.scribekey.ui.home.editor

import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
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
 * Every colour the renderer needs, taken off the theme once at the call site.
 *
 * A heading is the app's own colour rather than body text at a larger size: the transcript is a
 * wall of one weight and one colour, and size alone is a weak signal halfway down a long note.
 */
internal data class MarkdownColors(
    val syntax: Color,
    val heading: Color,
    val highlight: Color,
    val onHighlight: Color,
    val code: Color,
)

/**
 * Heading sizes, as multiples of the transcript's own body size.
 *
 * Six tiers because the picker offers six. The bottom two land under body size, which is what an
 * H5 and an H6 are for — a labelled sub-point, still bolder and still in the heading colour.
 */
private const val H1_SCALE = 1.5f
private const val H2_SCALE = 1.28f
private const val H3_SCALE = 1.12f
private const val H4_SCALE = 1.0f
private const val H5_SCALE = 0.94f
private const val H6_SCALE = 0.88f
private val HEADING_SCALE = listOf(H1_SCALE, H2_SCALE, H3_SCALE, H4_SCALE, H5_SCALE, H6_SCALE)

/** Where a wrapped list line resumes, so continuation text aligns under the first word. */
// Wrapped lines of a list item start under its text, not under its marker, so each kind indents
// by roughly the width of what it draws: "• ", "☐ " and "12. " are not the same width. A single
// 1.4 em for all three pushed a bullet's second line well past its first.
private val BULLET_INDENT = 0.62.em
private val NUMBERED_INDENT = 1.15.em
private val TASK_INDENT = 1.3.em

/**
 * How far the syntax characters still on screen sit behind the text.
 *
 * Dimmed rather than hidden is now only the fallback: a marker on the line the cursor is in stays
 * visible so it can be edited, and dimming is what keeps it from competing with the words. Every
 * other line draws the symbol instead — see [markerRewrites].
 */
private const val SYNTAX_ALPHA = 0.38f

/** How far a highlight and a code background sit off the surface they are drawn on. */
private const val HIGHLIGHT_ALPHA = 0.42f
private const val CODE_BACKGROUND_ALPHA = 0.18f

/**
 * Renders markdown source live, without changing a character of what is stored.
 *
 * Two things happen here and the order is load-bearing. Markers the cursor is not in are `replace`d
 * by the symbol they stand for — a dot, a checkbox, or nothing — and then the styles are applied in
 * the coordinates that leaves behind. The replacements run last-first so each one's indices are
 * still the source's; the styles are mapped through [MarkerOffsets] rather than recomputed.
 *
 * **`replace` on this buffer does not touch the field's own text.** The buffer is a drawn view of
 * it, and Compose builds the offset mapping from these very calls — which is what keeps a tap
 * landing on the character it looks like it landed on. `TeachTarget.range` and the search
 * highlighter hold offsets into the stored string and are unaffected for the same reason: nothing
 * here writes to `TextFieldState`.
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
    private val colors: MarkdownColors,
    private val bodySize: TextUnit = TranscriptTextSize,
    private val bodyLineHeight: TextUnit = TranscriptLineHeight,
    private val trailingBlankLines: Int = 0,
) : OutputTransformation {

    override fun TextFieldBuffer.transformOutput() {
        val source = originalText.toString()
        val rewrites = markerRewrites(source, selection)
        val styles = drawnStyles(source, rewrites, colors, bodySize, bodyLineHeight)
        // Descending, so each replacement's own indices are still the source's — everything before
        // it is untouched, and everything after it has already been dealt with.
        rewrites.asReversed().forEach { replace(it.start, it.end, it.replacement) }
        styles.forEach {
            when (it) {
                is MarkdownStyle.Span -> addStyle(it.style, it.start, it.end)
                is MarkdownStyle.Paragraph -> addStyle(it.style, it.start, it.end)
            }
        }
        // Output-only lines extend the field's own scroll range without changing the transcript.
        if (trailingBlankLines > 0) append("\n".repeat(trailingBlankLines))
    }
}

@Composable
internal fun rememberMarkdownTransformation(trailingBlankLines: Int = 0): OutputTransformation {
    val scheme = MaterialTheme.colorScheme
    val colors = MarkdownColors(
        syntax = scheme.onSurfaceVariant.copy(alpha = SYNTAX_ALPHA),
        heading = scheme.primary,
        highlight = scheme.tertiaryContainer.copy(alpha = HIGHLIGHT_ALPHA),
        onHighlight = scheme.onSurface,
        code = scheme.onSurfaceVariant.copy(alpha = CODE_BACKGROUND_ALPHA),
    )
    val transformation = rememberUpdatedState(
        remember(colors, trailingBlankLines) {
            MarkdownOutputTransformation(colors, trailingBlankLines = trailingBlankLines)
        },
    )
    // IME insets change the scroll clearance. Keep the field's transformation identity stable so
    // that change does not restart text input, hide the keyboard, and reverse the insets again.
    return remember {
        OutputTransformation { with(transformation.value) { transformOutput() } }
    }
}

/**
 * Every style the source calls for, in application order: block, then emphasis, then the dimmed
 * syntax on top — so a marker inside a bold run keeps the weight and loses only the colour.
 *
 * Offsets are the source's own. [drawnStyles] is what a caller that hides markers wants.
 */
internal fun markdownStyles(
    source: CharSequence,
    colors: MarkdownColors,
    bodySize: TextUnit = TranscriptTextSize,
    bodyLineHeight: TextUnit = TranscriptLineHeight,
): List<MarkdownStyle> {
    val document = parseMarkdown(source)
    val styles = mutableListOf<MarkdownStyle>()
    document.lines.forEach { line -> styles += lineStyles(line, source.length, colors, bodySize, bodyLineHeight) }
    document.inline.forEach { span -> styles += emphasisStyle(span, colors) }
    styles += syntaxStyles(document, colors.syntax)
    return styles.filter { it.end > it.start && it.end <= source.length }
}

/**
 * The same styles, in the coordinates of the text as it is drawn once [rewrites] have replaced the
 * markers.
 *
 * A style whose whole range was a marker that is no longer drawn collapses to nothing and is
 * dropped — which is how the dim on a hidden `**` stops existing rather than staying behind on the
 * character next to it. Ranges are re-checked against the drawn length rather than the source's,
 * because `addStyle` ends in `requireValidStyleRange` and one offset past the end throws.
 */
internal fun drawnStyles(
    source: CharSequence,
    rewrites: List<MarkerRewrite>,
    colors: MarkdownColors,
    bodySize: TextUnit = TranscriptTextSize,
    bodyLineHeight: TextUnit = TranscriptLineHeight,
): List<MarkdownStyle> {
    val offsets = MarkerOffsets(rewrites)
    val drawnLength = source.length + offsets.delta
    return markdownStyles(source, colors, bodySize, bodyLineHeight)
        .map { style ->
            val start = offsets.map(style.start)
            val end = offsets.map(style.end)
            when (style) {
                is MarkdownStyle.Span -> style.copy(start = start, end = end)
                is MarkdownStyle.Paragraph -> style.copy(start = start, end = end)
            }
        }
        .filter { it.end > it.start && it.end <= drawnLength }
}

private fun lineStyles(
    line: MarkdownLine,
    sourceLength: Int,
    colors: MarkdownColors,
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
                    SpanStyle(
                        color = colors.heading,
                        fontSize = bodySize * scale,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    line.start,
                    line.end,
                ),
                // The field pins a body lineHeight on its own textStyle, which would clip an
                // enlarged heading without this.
                MarkdownStyle.Paragraph(
                    ParagraphStyle(lineHeight = bodyLineHeight * maxOf(scale, 1f)),
                    line.start,
                    paragraphEnd,
                ),
            )
        }
        BlockKind.Code -> listOf(
            MarkdownStyle.Span(
                SpanStyle(fontFamily = FontFamily.Monospace, background = colors.code),
                line.start,
                line.end,
            ),
            MarkdownStyle.Paragraph(ParagraphStyle(), line.start, paragraphEnd),
        )
        BlockKind.Bullet, BlockKind.Numbered, BlockKind.Task -> listOf(
            MarkdownStyle.Paragraph(
                ParagraphStyle(
                    textIndent = TextIndent(
                        restLine = when (line.kind) {
                            BlockKind.Numbered -> NUMBERED_INDENT
                            BlockKind.Task -> TASK_INDENT
                            else -> BULLET_INDENT
                        },
                    ),
                ),
                line.start,
                paragraphEnd,
            ),
        )
    }
}

private fun emphasisStyle(span: InlineSpan, colors: MarkdownColors): MarkdownStyle.Span = MarkdownStyle.Span(
    style = when (span.emphasis) {
        Emphasis.Bold -> SpanStyle(fontWeight = FontWeight.Bold)
        Emphasis.Italic -> SpanStyle(fontStyle = FontStyle.Italic)
        Emphasis.Highlight -> SpanStyle(background = colors.highlight, color = colors.onHighlight)
        Emphasis.Strikethrough -> SpanStyle(textDecoration = TextDecoration.LineThrough)
        Emphasis.Code -> SpanStyle(fontFamily = FontFamily.Monospace, background = colors.code)
    },
    start = span.start,
    end = span.end,
)

private fun syntaxStyles(document: MarkdownDocument, syntaxColor: Color): List<MarkdownStyle> {
    val dim = SpanStyle(color = syntaxColor)
    val markers = document.lines
        .filter { it.kind != BlockKind.Body && it.markerEnd > it.start }
        .map { MarkdownStyle.Span(dim, it.start, it.markerEnd) }
    val delimiters = document.inline.flatMap {
        listOf(
            MarkdownStyle.Span(dim, it.start, it.start + it.markerLength),
            MarkdownStyle.Span(dim, it.end - it.markerLength, it.end),
        )
    }
    return markers + delimiters
}
