package app.scribekey.ui.home.editor

import app.scribekey.markdown.inlineHashtags
import app.scribekey.markdown.BlockKind
import app.scribekey.markdown.Emphasis
import app.scribekey.markdown.MarkdownLine
import app.scribekey.markdown.InlineSpan
import app.scribekey.markdown.MarkdownDocument
import app.scribekey.markdown.parseMarkdown
import app.scribekey.markdown.MarkerRewrite
import app.scribekey.markdown.UNCHECKED_GLYPH
import app.scribekey.markdown.CHECKED_GLYPH
import app.scribekey.markdown.markerRewrites
import app.scribekey.markdown.MarkerOffsets
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import app.scribekey.ui.theme.resolveMutedContentColor
import app.scribekey.ui.designsystem.LocalScribeSurfacePalette
import app.scribekey.ui.designsystem.ScribeComponentSize
import app.scribekey.data.SessionMoment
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
    /** A ticked item's text where it is only read; unspecified takes [syntax]. */
    val done: Color = Color.Unspecified,
    /** An inline `#tag`, `#` included; unspecified draws none. */
    val tag: Color = Color.Unspecified,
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

/**
 * How far the syntax characters still on screen sit behind the text.
 *
 * Dimmed rather than hidden is now only the fallback: a marker on the line the cursor is in stays
 * visible so it can be edited, and dimming is what keeps it from competing with the words. Every
 * other line draws the symbol instead — see [markerRewrites].
 */
internal const val SYNTAX_ALPHA = 0.65f

/** How far a highlight and a code background sit off the surface they are drawn on. */
private const val HIGHLIGHT_ALPHA = 0.42f
private const val CODE_BACKGROUND_ALPHA = 0.18f

/**
 * Renders markdown source live, without changing a character of what is stored.
 *
 * Two things happen here and the order is load-bearing. Markers the cursor is not in are `replace`d
 * by the symbol they stand for — a dot, a checkbox, or nothing — and then the styles are applied in
 * the coordinates that leaves behind. The replacements run last-first so each one's indices are
 * still the source's; the styles are mapped through [MarkerOffsets] rather than recomputed. Newlines
 * that fall on a paragraph boundary are drawn as [QUIET_NEWLINE] first, which moves no offset.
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
    private val editing: Boolean = true,
    /** Flagged sentences and the slots thought cards are drawn over; never stored. */
    private val moments: (String) -> NoteMoments = { NoteMoments.None },
    /** Each thought card's measured height, which its slot's line takes. */
    private val cardHeight: (SessionMoment) -> TextUnit = { DefaultMomentCardHeight },
    private val flagStyle: SpanStyle = SpanStyle(),
    /** The width an inline moment mark reserves in its line. */
    private val markSlotWidth: TextUnit = TranscriptTextSize,
    /** Drawn ```mermaid fences, each shown as a line as tall as its diagram, which is drawn over it. */
    private val diagrams: (String) -> List<DiagramSlot> = { emptyList() },
) : OutputTransformation {

    override fun TextFieldBuffer.transformOutput() {
        val source = originalText.toString()
        val drawnDiagrams = diagrams(source)
        val rewrites = markerRewrites(source, selection.toSourceRange(), editing, drawnDiagrams.asRewrites())
        val offsets = MarkerOffsets(rewrites)
        val placed = moments(source)
        // Card slots, placed in drawn coordinates. Each is an insertion, so a style starting at its
        // offset takes it in and one ending there leaves it out.
        val inserts = momentInserts(placed.cards, offsets)
        val shifted = { offset: Int -> offset + inserts.insertedBefore(offset) }
        val styles = drawnStyles(source, rewrites, colors, bodySize, bodyLineHeight).map { style ->
            when (style) {
                is MarkdownStyle.Span -> style.copy(start = shifted(style.start), end = shifted(style.end))
                is MarkdownStyle.Paragraph -> style.copy(start = shifted(style.start), end = shifted(style.end))
            }
        }
        // Same length as the newline each one replaces, so the marker rewrites below still run in
        // the source's own coordinates. A card's slot is a paragraph of its own, so a newline just
        // before one falls on a paragraph boundary too.
        (quietNewlines(source) + cardNewlines(source, placed.cards) + diagramNewlines(source, drawnDiagrams))
            .distinct()
            .forEach { replace(it, it + 1, QUIET_NEWLINE) }
        // Descending, so each replacement's own indices are still the source's — everything before
        // it is untouched, and everything after it has already been dealt with.
        rewrites.asReversed().forEach { replace(it.start, it.end, it.replacement) }
        inserts.asReversed().forEach { (at, mark) -> replace(at, at, mark.glyph) }
        styles.forEach {
            when (it) {
                is MarkdownStyle.Span -> addStyle(it.style, it.start, it.end)
                is MarkdownStyle.Paragraph -> addStyle(it.style, it.start, it.end)
            }
        }
        placed.flags.forEach { flag ->
            val start = shifted(offsets.map(flag.start))
            val end = shifted(offsets.map(flag.end))
            if (end > start) addStyle(flagStyle, start, end)
        }
        addMomentSlotStyles(inserts)
        drawnDiagrams.forEach { diagram ->
            val at = offsets.map(diagram.start).let { it + inserts.insertedBefore(it, atOffset = true) }
            addStyle(cardSlotParagraph(diagram.height), at, at + DIAGRAM_SLOT.length)
            addStyle(MOMENT_SLOT_STYLE, at, at + DIAGRAM_SLOT.length)
        }
        // Output-only lines extend the field's own scroll range without changing the transcript.
        if (trailingBlankLines > 0) append("\n".repeat(trailingBlankLines))
    }

    /** Each moment's slot: an inline mark's widened space, or a card's line as tall as the card. */
    private fun TextFieldBuffer.addMomentSlotStyles(inserts: List<Pair<Int, MomentMark>>) {
        momentSlotStarts(inserts).forEach { (at, mark) ->
            if (mark.inline) {
                // Widened, never enlarged: a bigger font would stretch the line, lift its flag
                // highlight off the words and float the mark above them.
                val widen = TextGeometricTransform(scaleX = markSlotWidth.value / bodySize.value)
                addStyle(
                    SpanStyle(fontSize = bodySize, letterSpacing = 0.sp, textGeometricTransform = widen),
                    at,
                    at + mark.glyph.length,
                )
            } else {
                addStyle(cardSlotParagraph(cardHeight(mark.moment)), at, at + mark.glyph.length)
                addStyle(MOMENT_SLOT_STYLE, at, at + mark.glyph.length)
            }
        }
    }
}

/**
 * The slot's line is exactly the card's height. Untrimmed, because Compose trims a lone line's
 * leading by default, which would leave the card hanging over the text below.
 */
private fun cardSlotParagraph(height: TextUnit) = ParagraphStyle(
    lineHeight = height,
    textIndent = TextIndent.None,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

// Not a design token: the slot holds a zero-width space, whose own size should never set the line.
@Suppress("HardcodedDpLiteral")
private val MOMENT_SLOT_STYLE = SpanStyle(fontSize = 1.sp)

@Composable
internal fun rememberMarkdownTransformation(
    trailingBlankLines: Int = 0,
    moments: (String) -> NoteMoments = { NoteMoments.None },
    cardHeight: (SessionMoment) -> TextUnit = { DefaultMomentCardHeight },
    editing: Boolean = true,
    diagrams: (String) -> List<DiagramSlot> = { emptyList() },
): OutputTransformation {
    val scheme = MaterialTheme.colorScheme
    val markSlotWidth = with(LocalDensity.current) { ScribeComponentSize.inlineMomentMarkSlot.toSp() }
    val colors = MarkdownColors(
        // Muted, but held at text contrast on the sheet: markers are text a writer reads while editing.
        syntax = resolveMutedContentColor(
            content = scheme.onSurfaceVariant,
            container = LocalScribeSurfacePalette.current.sessionSheet,
            preferredAlpha = SYNTAX_ALPHA,
        ),
        heading = scheme.primary,
        highlight = scheme.tertiaryContainer.copy(alpha = HIGHLIGHT_ALPHA),
        onHighlight = scheme.onSurface,
        code = scheme.onSurfaceVariant.copy(alpha = CODE_BACKGROUND_ALPHA),
        tag = scheme.tertiary,
    )
    // The Transcript view's flag fill, so a flagged sentence reads the same in both views.
    val flagStyle = SpanStyle(color = scheme.onTertiaryContainer, background = scheme.tertiaryContainer)
    val transformation = rememberUpdatedState(
        remember(colors, flagStyle, trailingBlankLines, moments, cardHeight, editing, markSlotWidth, diagrams) {
            MarkdownOutputTransformation(
                colors,
                trailingBlankLines = trailingBlankLines,
                editing = editing,
                moments = moments,
                cardHeight = cardHeight,
                flagStyle = flagStyle,
                markSlotWidth = markSlotWidth,
                diagrams = diagrams,
            )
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
    paragraphRuns(document.lines).forEach { run ->
        styles += MarkdownStyle.Paragraph(
            run.key.style(bodySize, bodyLineHeight),
            run.first.start,
            minOf(run.last.end + 1, source.length),
        )
    }
    document.lines.forEach { line -> styles += lineStyles(line, colors, bodySize) }
    document.inline.forEach { span -> styles += emphasisStyle(span, colors) }
    if (colors.tag.isSpecified) {
        inlineHashtags(source).forEach { styles += MarkdownStyle.Span(SpanStyle(color = colors.tag), it.start, it.end) }
    }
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
        .plus(taskBoxStyles(rewrites, offsets, colors))
        .filter { it.end > it.start && it.end <= drawnLength }
}

/**
 * Each drawn box at [TASK_BOX_SCALE], a ticked one in the heading colour. In drawn coordinates,
 * because only a box that is drawn is enlarged: the raw `- [ ]` stays body size.
 */
private fun taskBoxStyles(
    rewrites: List<MarkerRewrite>,
    offsets: MarkerOffsets,
    colors: MarkdownColors,
): List<MarkdownStyle> = rewrites.mapNotNull { rewrite ->
    val checked = rewrite.replacement.endsWith(CHECKED_GLYPH)
    if (!checked && !rewrite.replacement.endsWith(UNCHECKED_GLYPH)) return@mapNotNull null
    val box = offsets.map(rewrite.start) + rewrite.replacement.length - UNCHECKED_GLYPH.length
    val color = if (checked) colors.heading else Color.Unspecified
    listOf(
        MarkdownStyle.Span(SpanStyle(fontSize = TASK_BOX_SCALE.em, color = color), box, box + 1),
        // The space after the box carries the gap, so the text does not crowd the box it sits beside.
        MarkdownStyle.Span(SpanStyle(letterSpacing = TASK_BOX_GAP.em), box + 1, box + 2),
    )
}.flatten()

/** The box against its text: at 1.25× it still read as a glyph, not a control to tap. */
private const val TASK_BOX_SCALE = 1.5f

/** Extra space after the box, in body ems. A wrapped line's indent (`TASK_INDENT`) includes it. */
private const val TASK_BOX_GAP = 0.25f

private fun lineStyles(line: MarkdownLine, colors: MarkdownColors, bodySize: TextUnit): List<MarkdownStyle> =
    when (line.kind) {
        BlockKind.Heading -> listOf(
            MarkdownStyle.Span(
                SpanStyle(
                    color = colors.heading,
                    fontSize = bodySize * headingScale(line.level),
                    fontWeight = FontWeight.SemiBold,
                ),
                line.start,
                line.end,
            ),
        )
        BlockKind.Code -> listOf(
            MarkdownStyle.Span(
                SpanStyle(fontFamily = FontFamily.Monospace, background = colors.code),
                line.start,
                line.end,
            ),
        )
        // Done reads as done: struck through and stepped back, as a ticked item is everywhere else.
        BlockKind.Task -> if (line.checked) {
            listOf(
                MarkdownStyle.Span(
                    SpanStyle(
                        color = colors.done.takeOrElse { colors.syntax },
                        textDecoration = TextDecoration.LineThrough,
                    ),
                    line.markerEnd,
                    line.end,
                ),
            )
        } else {
            emptyList()
        }
        BlockKind.Body, BlockKind.Bullet, BlockKind.Numbered -> emptyList()
    }

internal fun headingScale(level: Int): Float = HEADING_SCALE[(level - 1).coerceIn(0, HEADING_SCALE.lastIndex)]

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
