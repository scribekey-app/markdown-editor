// Which lines of the transcript are laid out as one paragraph, and which newlines are drawn as
// nothing because a paragraph boundary already breaks the line there. Pure apart from the
// ParagraphStyle it hands back, so the grouping is testable without a composition.

package app.scribekey.markdown.editor

import app.scribekey.markdown.headingScale
import app.scribekey.markdown.MarkdownLine
import app.scribekey.markdown.BlockKind
import app.scribekey.markdown.parseMarkdown
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em

/** Where a wrapped list line resumes, so continuation text aligns under the first word. */
// Wrapped lines of a list item start under its text, not under its marker, so each kind indents
// by roughly the width of what it draws: "• ", "☐ " and "12. " are not the same width. A single
// 1.4 em for all three pushed a bullet's second line well past its first.
private val BULLET_INDENT = 0.62.em
private val NUMBERED_INDENT = 1.15.em
// The box at 1.5× and its gap; change it with TASK_BOX_SCALE and TASK_BOX_GAP in MarkdownStyler.
private val TASK_INDENT = 1.75.em

/** A space's width in body ems, near enough for the face the transcript is set in. */
private const val SPACE_EM = 0.25f

/**
 * Where a drawn quote line's text starts, in ems: its indent, then one em per level, each level
 * drawn as an em space (`QUOTE_LEVEL_GLYPH`).
 */
internal fun quoteIndent(line: MarkdownLine): Float = line.indent * SPACE_EM + line.level

/**
 * Drawn in place of a newline that falls on a paragraph boundary.
 *
 * Compose breaks the line at every `ParagraphStyle` boundary, "as if a line feed character was
 * inserted", and a paragraph whose text ends in a newline then lays out one more, empty, line after
 * it. A newline on a boundary therefore draws two breaks. A zero-width space is the same length, so
 * no offset moves and the cursor keeps its place on that line; see [quietNewlines] for which ones.
 */
internal const val QUIET_NEWLINE = "\u200B"

/**
 * Large type needs less leading than body text: Material's headline and title roles run near 1.3×
 * their size, where body runs at 1.5×. Scaling the body line height instead set a heading, and the
 * blank line under it, further from its own paragraph than paragraphs sit from each other.
 */
private const val HEADING_LEADING = 1.3f

/**
 * What a paragraph's [ParagraphStyle] depends on. Two neighbouring runs with the same key are one
 * paragraph.
 */
internal data class ParagraphKey(val headingLevel: Int = 0, val listIndent: TextUnit? = null) {

    fun style(bodySize: TextUnit, bodyLineHeight: TextUnit): ParagraphStyle = when {
        // The field pins a body lineHeight on its own textStyle, which would clip an enlarged
        // heading without this.
        headingLevel > 0 -> ParagraphStyle(lineHeight = headingLineHeight(headingLevel, bodySize, bodyLineHeight))
        listIndent != null -> ParagraphStyle(textIndent = TextIndent(restLine = listIndent))
        else -> ParagraphStyle()
    }
}

private fun headingLineHeight(level: Int, bodySize: TextUnit, bodyLineHeight: TextUnit): TextUnit {
    val fitted = bodySize * (headingScale(level) * HEADING_LEADING)
    return if (fitted > bodyLineHeight) fitted else bodyLineHeight
}

/** Whole lines laid out as one paragraph, from the start of [first] to past the end of [last]. */
internal data class ParagraphRun(val first: MarkdownLine, val last: MarkdownLine, val key: ParagraphKey)

/** A line of nothing but indentation, which is what markdown separates its blocks with. */
private val MarkdownLine.isBlank: Boolean get() = indent == end - start

/**
 * The paragraphs the transcript is laid out in: as few as the styling allows.
 *
 * Every paragraph boundary is a line break in its own right, so one paragraph per line — what the
 * styler used to emit — drew each list item with an empty line under it and every blank line twice.
 * Lines now share a paragraph unless their [ParagraphStyle] differs:
 *
 * - A heading is a paragraph of its own, because its line height is.
 * - Lines between headings share one, taking the widest list indent among them. Text directly above
 *   a list is where a wrapped line picks up a small indent; that is the price of drawing the list
 *   tight to it, and a blank line in the source avoids it. A drawn quote indents the same way, by
 *   its depth.
 * - Blank lines join the paragraph above them, so a boundary falls after them wherever the source
 *   has one, and [quietNewlines] can spend that blank line's newline on the break.
 *
 * Ranges still tile the source, and must: a gap is filled by a paragraph of Compose's own.
 */
internal fun paragraphRuns(
    lines: List<MarkdownLine>,
    /** Whether quotes are drawn, so a quote's wrapped lines resume after its bars. */
    quotes: Boolean = false,
): List<ParagraphRun> {
    if (lines.isEmpty()) return emptyList()
    val runs = mutableListOf<ParagraphRun>()
    var first = lines.first()
    var last = first
    var maxIndent = listIndent(first, quotes)

    fun flush() {
        val key = if (first.kind == BlockKind.Heading) {
            ParagraphKey(headingLevel = first.level)
        } else {
            ParagraphKey(listIndent = maxIndent)
        }
        val previous = runs.lastOrNull()
        if (previous?.key == key) {
            runs[runs.lastIndex] = previous.copy(last = last)
        } else {
            runs += ParagraphRun(first, last, key)
        }
    }

    for (index in 1 until lines.size) {
        val line = lines[index]
        if (continuesBlock(first, last, line)) {
            last = line
            val indent = listIndent(line, quotes)
            if (indent != null && (maxIndent == null || indent.value > maxIndent.value)) {
                maxIndent = indent
            }
        } else {
            flush()
            first = line
            last = line
            maxIndent = listIndent(line, quotes)
        }
    }
    flush()
    return runs
}

/** Blank lines always continue a block; text continues one only if neither side is a heading. */
private fun continuesBlock(first: MarkdownLine, last: MarkdownLine, line: MarkdownLine): Boolean =
    line.isBlank ||
        (line.kind != BlockKind.Heading && first.kind != BlockKind.Heading && !last.isBlank)

private fun listIndent(line: MarkdownLine, quotes: Boolean): TextUnit? = when (line.kind) {
    BlockKind.Bullet -> BULLET_INDENT
    BlockKind.Numbered -> NUMBERED_INDENT
    BlockKind.Task -> TASK_INDENT
    BlockKind.Quote -> quoteIndent(line).em.takeIf { quotes }
    BlockKind.Body, BlockKind.Heading, BlockKind.Code -> null
}

/**
 * The source offsets of the newlines drawn as [QUIET_NEWLINE]: the one ending each paragraph whose
 * last line is blank, since the boundary after it already breaks the line.
 *
 * A paragraph that ends on text keeps its real newline. That only happens next to a heading with no
 * blank line to spend, and the empty line it draws is the space a heading would have anyway.
 * Keeping it also keeps the text line tappable to its end: on a paragraph's last line, a tap past
 * the text resolves to the paragraph's end, which is where the next paragraph begins.
 */
internal fun quietNewlines(runs: List<ParagraphRun>): List<Int> =
    runs.dropLast(1)
        .filter { it.last.isBlank }
        .map { it.last.end }

internal fun quietNewlines(source: CharSequence, quotes: Boolean = false): List<Int> =
    quietNewlines(paragraphRuns(parseMarkdown(source).lines, quotes))
