package app.scribekey.markdown.editor

import app.scribekey.markdown.inlineHashtags
import app.scribekey.markdown.headingScale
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity

/** One style to apply, kept separate from the buffer so the mapping can be tested without one. */
sealed interface MarkdownStyle {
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
data class MarkdownColors(
    val syntax: Color,
    val heading: Color,
    val highlight: Color,
    val onHighlight: Color,
    val code: Color,
    /** A ticked item's text where it is only read; unspecified takes [syntax]. */
    val done: Color = Color.Unspecified,
    /** An inline `#tag`, `#` included; unspecified draws none. */
    val tag: Color = Color.Unspecified,
    /** A quote's bars; unspecified draws none, and its `>` markers stay as typed. */
    val quote: Color = Color.Unspecified,
    /** A Markdown link's label; unspecified falls back to [heading]. */
    val link: Color = Color.Unspecified,
)

/** Whether these colours draw quotes, which decides their markers, indents and bars together. */
internal val MarkdownColors.drawsQuotes: Boolean get() = quote.isSpecified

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
class MarkdownOutputTransformation(
    private val colors: MarkdownColors,
    private val bodySize: TextUnit = DefaultBodySize,
    private val bodyLineHeight: TextUnit = DefaultLineHeight,
    private val trailingBlankLines: Int = 0,
    private val editing: Boolean = true,
    /** The host's highlighted ranges and the marks it draws over their slots; never stored. */
    private val marks: InlineMarkLayer? = null,
    /** The width an inline mark reserves in its line. */
    private val markSlotWidth: TextUnit = DefaultBodySize,
    /** Drawn blocks, each shown as a line as tall as its drawing, which the host draws over it. */
    private val diagrams: (String) -> List<BlockSlot> = { emptyList() },
    /** Find-in-document highlights overlaid independently of [marks]; never stored. */
    private val findHighlights: FindHighlightLayer? = null,
) : OutputTransformation {

    private val flagStyle = marks?.let { SpanStyle(color = Color(it.onHighlight), background = Color(it.highlight)) }
        ?: SpanStyle()
    private val place: (String) -> InlineMarks = marks?.place ?: { InlineMarks.None }

    override fun TextFieldBuffer.transformOutput() {
        val source = originalText.toString()
        val document = parseMarkdown(source)
        val drawnDiagrams = diagrams(source)
        val rewrites = markerRewrites(
            source,
            document,
            selection.toSourceRange(),
            editing,
            drawnDiagrams.asRewrites(),
            quotes = colors.drawsQuotes,
        )
        val offsets = MarkerOffsets(rewrites)
        val placed = place(source)
        // Mark slots, placed in drawn coordinates. Each is an insertion, so a style starting at its
        // offset takes it in and one ending there leaves it out.
        val inserts = markInserts(placed.marks, offsets)
        val insertOffsets = MarkInsertOffsets(inserts)
        val shifted = { offset: Int -> offset + insertOffsets.insertedBefore(offset) }
        val runs = paragraphRuns(document.lines, colors.drawsQuotes)
        val styles = drawnStyles(
            source.length,
            document.markdownStyles(source, runs, colors, bodySize, bodyLineHeight),
            rewrites,
            offsets,
            colors,
        ).map { style ->
            when (style) {
                is MarkdownStyle.Span -> style.copy(start = shifted(style.start), end = shifted(style.end))
                is MarkdownStyle.Paragraph -> style.copy(start = shifted(style.start), end = shifted(style.end))
            }
        }
        // Same length as the newline each one replaces, so the marker rewrites below still run in
        // the source's own coordinates. A card's slot is a paragraph of its own, so a newline just
        // before one falls on a paragraph boundary too.
        val quiet = quietNewlines(runs)
        (quiet + markNewlines(source, placed.marks) + blockNewlines(source, drawnDiagrams))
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
        placed.highlights.forEach { flag ->
            val start = shifted(offsets.map(flag.start))
            val end = shifted(offsets.map(flag.end))
            if (end > start) addStyle(flagStyle, start, end)
        }
        applyFindHighlights(source.length, offsets, insertOffsets)
        addMomentSlotStyles(inserts)
        drawnDiagrams.forEach { diagram ->
            val at = offsets.map(diagram.start).let { it + insertOffsets.insertedBefore(it, atOffset = true) }
            addStyle(cardSlotParagraph(diagram.heightEm.em), at, at + BLOCK_SLOT.length)
            addStyle(MOMENT_SLOT_STYLE, at, at + BLOCK_SLOT.length)
        }
        // Output-only lines extend the field's own scroll range without changing the transcript.
        if (trailingBlankLines > 0) append("\n".repeat(trailingBlankLines))
    }

    private fun TextFieldBuffer.applyFindHighlights(
        sourceLength: Int,
        offsets: MarkerOffsets,
        insertOffsets: MarkInsertOffsets,
    ) {
        findHighlightSpans(sourceLength, findHighlights, offsets, insertOffsets, length).forEach { span ->
            addStyle(span.style, span.start, span.end)
        }
    }

    /** Each mark's slot: an inline mark's widened space, or a line mark's line as tall as the mark. */
    private fun TextFieldBuffer.addMomentSlotStyles(inserts: List<Pair<Int, InlineMark>>) {
        markSlotStarts(inserts).forEach { (at, mark) ->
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
                val height = marks?.heightEm?.invoke(mark.key) ?: DEFAULT_MARK_HEIGHT_EM
                addStyle(cardSlotParagraph(height.em), at, at + mark.glyph.length)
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

/** A line mark's height, in body ems, until the host says otherwise. */
private const val DEFAULT_MARK_HEIGHT_EM = 5f

// Not a design token: the slot holds a zero-width space, whose own size should never set the line.
@Suppress("HardcodedDpLiteral")
private val MOMENT_SLOT_STYLE = SpanStyle(fontSize = 1.sp)

@Composable
fun rememberMarkdownTransformation(
    style: EditorStyle,
    trailingBlankLines: Int = 0,
    marks: InlineMarkLayer? = null,
    editing: Boolean = true,
    diagrams: (String) -> List<BlockSlot> = { emptyList() },
    findHighlights: FindHighlightLayer? = null,
): OutputTransformation {
    val markSlotWidth = with(LocalDensity.current) { marks?.widthDp?.dp?.toSp() } ?: DefaultBodySize
    val transformation = rememberUpdatedState(
        remember(style, trailingBlankLines, marks, editing, markSlotWidth, diagrams, findHighlights) {
            MarkdownOutputTransformation(
                style.markdownColors(),
                bodySize = style.bodySp.sp,
                bodyLineHeight = style.lineHeightSp.sp,
                trailingBlankLines = trailingBlankLines,
                editing = editing,
                marks = marks,
                markSlotWidth = markSlotWidth,
                diagrams = diagrams,
                findHighlights = findHighlights,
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
fun markdownStyles(
    source: CharSequence,
    colors: MarkdownColors,
    bodySize: TextUnit = DefaultBodySize,
    bodyLineHeight: TextUnit = DefaultLineHeight,
    /** False for a piece of a note that does not start it, as [parseMarkdown] takes it. */
    startsNote: Boolean = true,
): List<MarkdownStyle> {
    val document = parseMarkdown(source, startsNote)
    val runs = paragraphRuns(document.lines, colors.drawsQuotes)
    return document.markdownStyles(source, runs, colors, bodySize, bodyLineHeight, startsNote)
}

internal fun MarkdownDocument.markdownStyles(
    source: CharSequence,
    runs: List<ParagraphRun>,
    colors: MarkdownColors,
    bodySize: TextUnit = DefaultBodySize,
    bodyLineHeight: TextUnit = DefaultLineHeight,
    startsNote: Boolean = true,
): List<MarkdownStyle> {
    val styles = mutableListOf<MarkdownStyle>()
    runs.forEach { run ->
        styles += MarkdownStyle.Paragraph(
            run.key.style(bodySize, bodyLineHeight),
            run.first.start,
            minOf(run.last.end + 1, source.length),
        )
    }
    lines.forEach { line -> styles += lineStyles(line, colors, bodySize) }
    inline.forEach { span -> styles += emphasisStyle(span, colors) }
    if (colors.tag.isSpecified) {
        inlineHashtags(source, startsNote).forEach {
            styles += MarkdownStyle.Span(SpanStyle(color = colors.tag), it.start, it.end)
        }
    }
    links.forEach { link ->
        if (link.labelEnd > link.labelStart) {
            styles += MarkdownStyle.Span(
                SpanStyle(
                    color = colors.link.takeOrElse { colors.heading },
                    textDecoration = TextDecoration.Underline,
                ),
                link.labelStart,
                link.labelEnd,
            )
        }
    }
    styles += syntaxStyles(this, colors.syntax)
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
fun drawnStyles(
    source: CharSequence,
    rewrites: List<MarkerRewrite>,
    colors: MarkdownColors,
    bodySize: TextUnit = DefaultBodySize,
    bodyLineHeight: TextUnit = DefaultLineHeight,
    /** False for a piece of a note that does not start it, as [parseMarkdown] takes it. */
    startsNote: Boolean = true,
): List<MarkdownStyle> {
    val offsets = MarkerOffsets(rewrites)
    val styles = markdownStyles(source, colors, bodySize, bodyLineHeight, startsNote)
    return drawnStyles(source.length, styles, rewrites, offsets, colors)
}

internal fun drawnStyles(
    sourceLength: Int,
    styles: List<MarkdownStyle>,
    rewrites: List<MarkerRewrite>,
    offsets: MarkerOffsets,
    colors: MarkdownColors,
): List<MarkdownStyle> {
    val drawnLength = sourceLength + offsets.delta
    return styles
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
        BlockKind.Body, BlockKind.Bullet, BlockKind.Numbered, BlockKind.Quote -> emptyList()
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
    val linkDelimiters = document.links.flatMap {
        listOf(
            MarkdownStyle.Span(dim, it.start, it.labelStart),
            MarkdownStyle.Span(dim, it.labelEnd, it.end),
        )
    }
    return markers + delimiters + linkDelimiters
}
