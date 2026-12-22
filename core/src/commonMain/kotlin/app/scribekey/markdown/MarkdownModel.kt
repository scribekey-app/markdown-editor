package app.scribekey.markdown

import kotlin.concurrent.Volatile

/**
 * Markdown source, described as offsets into the string it came from.
 *
 * Pure Kotlin on purpose: no Compose imports, so the renderer and the toolbar share one classifier
 * and both can be tested without a composition. `editedText` is markdown source in one plain String
 * (ADR-0007), and nothing here copies or rewrites it — every field is an index into the original.
 *
 * **Recognise more than the toolbar writes.** The rewriting prompts already emit `###` headings and
 * `-` bullets today, so the parser accepts headings 1..6, `-`/`*`/`+` bullets and `N.` numbers,
 * while the toolbar writes a fixed set of markers. Anything unrecognised — a quote, a table, a stray
 * asterisk — parses as [BlockKind.Body] and renders as the literal characters it already renders as
 * today, so unfamiliar input degrades instead of breaking.
 */
enum class BlockKind {
    Body,
    Heading,
    Bullet,
    Numbered,

    /** A checklist item: `- [ ] ` or `- [x] `. A bullet that carries a box. */
    Task,

    /** A fence line, and every line between a pair of them. Nothing inside is parsed further. */
    Code,

    /**
     * A block quote line: `>` after its indent, and `> >` or `>>` nested, its level the depth. The
     * rest of the line is body text: a heading or list item inside a quote is not read as one.
     */
    Quote,
}

/**
 * One inline format, and the delimiter that writes it.
 *
 * The marker lives on the value rather than in a `when` at each call site, so adding a sixth is a
 * line here plus a regex rather than a branch in the toolbar, the toggler and the renderer.
 */
enum class Emphasis(val marker: String) {
    Bold("**"),
    Italic("_"),
    Highlight("=="),
    Strikethrough("~~"),
    Code("`"),
}

/**
 * One line of the source.
 *
 * @param end index past the last character, excluding the terminating newline.
 * @param level heading level for [BlockKind.Heading], the written number for [BlockKind.Numbered],
 *   the delimiter length on a [BlockKind.Code] fence line, and 0 otherwise.
 * @param markerEnd index past the indentation, the block marker and the space after it. Equal to
 *   the end of the indentation for [BlockKind.Body], which is what makes "replace start..markerEnd
 *   with indent plus marker" a uniform way to swap or remove a marker without a special case for
 *   unmarked lines, and without disturbing indentation either way.
 * @param indent how many leading space or tab characters the line opens with. The marker follows
 *   them, so indent and marker are independent: outdenting a bullet keeps it a bullet.
 * @param checked whether a [BlockKind.Task] box is ticked.
 */
data class MarkdownLine(
    val start: Int,
    val end: Int,
    val kind: BlockKind,
    val level: Int,
    val markerEnd: Int,
    val indent: Int = 0,
    val checked: Boolean = false,
)

/**
 * One emphasis run, including its delimiters.
 *
 * @param start index of the opening delimiter's first character.
 * @param end index past the closing delimiter's last character.
 */
data class InlineSpan(
    val start: Int,
    val end: Int,
    val markerLength: Int,
    val emphasis: Emphasis,
)

data class MarkdownDocument(
    val lines: List<MarkdownLine>,
    val inline: List<InlineSpan>,
    /** The text's YAML frontmatter block. Its lines are [BlockKind.Body] and hold no inline runs. */
    val frontmatter: Frontmatter? = null,
    /** Single-line Markdown links `[label](url)`, outside code fences, frontmatter, and inline code. */
    val links: List<LinkSpan> = emptyList(),
) {
    /** The line containing [offset]. The source always has at least one line, so this never fails. */
    fun lineAt(offset: Int): MarkdownLine =
        lines.lastOrNull { offset >= it.start } ?: lines.first()

    /** Every line the range touches, which is what a block toggle operates on. */
    fun linesIn(startOffset: Int, endOffset: Int): List<MarkdownLine> =
        lines.filter { it.start <= endOffset && it.end >= startOffset }
            .ifEmpty { listOf(lineAt(startOffset)) }
}

/**
 * Every block construct is a line prefix, so one regex matched at the line start classifies a line
 * without substringing it. The task alternative is ahead of the bullet one because `- [ ] x` also
 * matches a plain bullet, and the first alternative to match is the one that wins. A number is
 * read in code ([numberedMarkerEnd]): the phone's `\d` is any decimal digit, the JDK's and
 * Kotlin/Native's only ASCII (#2082).
 */
private val BLOCK = Regex(
    """[ \t]*(?:(?<hashes>#{1,6})[ \t]+|[-*+][ \t]+\[(?<box>[ xX])][ \t]+|(?<bullet>[-*+])[ \t]+)""",
)

/** Backtick fences may carry an info string when opening, but only whitespace when closing. */
private val OPENING_FENCE = Regex("""[ \t]*(?<ticks>`{3,})[^`]*""")
private val CLOSING_FENCE = Regex("""[ \t]*(?<ticks>`{3,})[ \t]*""")

private val CODE_SPAN = Regex("""`([^`\n]+)`""")
private val BOLD = Regex("""\*\*([^*\n]+)\*\*""")
private val HIGHLIGHT = Regex("""==([^=\n]+)==""")
private val STRIKETHROUGH = Regex("""~~([^~\n]+)~~""")

/**
 * Every inline pattern, in the order a conflict is settled.
 *
 * Code leads: everything inside a code span is literal, so a `**` in there is two asterisks and not
 * a bold run. Bold precedes italic for the reason on [findItalic], and italic trails the lot because it
 * is the one delimiter that appears inside ordinary words.
 */
private val INLINE_PATTERNS: List<Pair<Emphasis, (CharSequence) -> List<IntRange>>> = listOf(
    Emphasis.Code to { source -> CODE_SPAN.findAll(source).map { it.range }.toList() },
    Emphasis.Bold to { source -> BOLD.findAll(source).map { it.range }.toList() },
    Emphasis.Highlight to { source -> HIGHLIGHT.findAll(source).map { it.range }.toList() },
    Emphasis.Strikethrough to { source -> STRIKETHROUGH.findAll(source).map { it.range }.toList() },
    Emphasis.Italic to ::findItalic,
)


/** The heading the toolbar writes when nothing more specific is asked for. */
const val DEFAULT_HEADING_LEVEL = 2

/** Every level the picker offers, largest first. */
val HEADING_LEVELS = (1..MAX_HEADING_LEVEL).toList()

const val MAX_HEADING_LEVEL = 6

/** One step of indentation. Two spaces, which is what a nested markdown list is written with. */
const val INDENT = "  "

const val CODE_FENCE = "```"

/**
 * [source] read as Markdown. [startsNote] says it is a note from its first character, so it may open
 * with frontmatter; a piece cut from further into a note, such as the text after a drawn diagram,
 * passes false, so a `---` line there stays what it is everywhere but a note's start.
 */
fun parseMarkdown(source: CharSequence, startsNote: Boolean = true): MarkdownDocument {
    val last = lastParse?.takeIf { it.startsNote == startsNote && it.source == source }
    if (source is String && last != null) return last.document
    val frontmatter = if (startsNote) frontmatterOf(source) else null
    val frontmatterEnd = frontmatter?.end ?: 0
    val lines = parseLines(source, frontmatterEnd = frontmatterEnd)
    val parsed = parseInlineAndLinks(source, lines, frontmatterEnd)
    val document = MarkdownDocument(lines, parsed.inline, frontmatter, parsed.links)
    if (source is String) lastParse = LastParse(source, startsNote, document)
    return document
}

/**
 * The last string parsed and its result. Drawing one keystroke asks for the same string's parse
 * three times (markers, styles, quiet newlines); compared by content, so it can never be stale.
 */
@Volatile
private var lastParse: LastParse? = null

private class LastParse(val source: String, val startsNote: Boolean, val document: MarkdownDocument)

/**
 * Only the lines from [startOffset] to [endOffset], and the inline runs on them, with offsets into
 * the whole of [source]: the same lines and runs [parseMarkdown] gives for that range.
 *
 * This is what the cursor's neighbourhood needs on every keystroke, without parsing a long document
 * to read one line of it. It can stop at the range because no inline pattern crosses a line break,
 * so a line's runs depend on that line alone. Fences are the exception, so the lines above are
 * scanned for fence markers only, which is a character search rather than a parse.
 */
fun parseMarkdownLines(source: CharSequence, startOffset: Int, endOffset: Int): MarkdownDocument {
    val windowStart = source.lastIndexOf('\n', startOffset.coerceIn(0, source.length) - 1) + 1
    val newline = source.indexOf('\n', endOffset.coerceIn(windowStart, source.length))
    val windowEnd = if (newline == -1) source.length else newline
    val window = source.subSequence(windowStart, windowEnd)
    // Found from the start of the text, as the whole parse finds it: a character search for `---`
    // lines, never a parse of the lines it skips.
    val frontmatter = frontmatterOf(source)
    val frontmatterEnd = (frontmatter?.end ?: 0) - windowStart
    val lines = parseLines(window, openFenceBefore(source, windowStart, frontmatter?.end ?: 0), frontmatterEnd)
    val parsed = parseInlineAndLinks(window, lines, frontmatterEnd)
    return MarkdownDocument(
        lines = lines.map {
            it.copy(start = it.start + windowStart, end = it.end + windowStart, markerEnd = it.markerEnd + windowStart)
        },
        inline = parsed.inline.map { it.copy(start = it.start + windowStart, end = it.end + windowStart) },
        frontmatter = frontmatter,
        links = parsed.links.map { it.copy(start = it.start + windowStart, end = it.end + windowStart) },
    )
}

/**
 * The fence still open where the line at [lineStart] begins: [FenceAdvance.nextOpenLength] is 0
 * outside one.
 *
 * Only a line holding three backticks can open or close a fence, so every other line is skipped
 * without being looked at.
 */
private fun openFenceBefore(source: CharSequence, lineStart: Int, from: Int): FenceAdvance {
    var open = NO_FENCE
    var searchFrom = from
    while (searchFrom < lineStart) {
        val ticks = source.indexOfBounded(CODE_FENCE, searchFrom, lineStart)
        if (ticks == -1) break
        val start = source.lastIndexOf('\n', ticks - 1) + 1
        val newline = source.indexOfChar('\n', ticks, lineStart)
        val end = if (newline == -1) lineStart else newline
        open = advanceFence(source.subSequence(start, end), open)
        searchFrom = end + 1
    }
    return open
}

// Fences are the one construct a line cannot be classified without its neighbours: the same
// ordinary sentence is body text above the opening fence and code below it. [initialFence] is the
// fence already open where [source] starts. A line starting before [frontmatterEnd] is frontmatter:
// body text, which never opens a fence.
private fun parseLines(
    source: CharSequence,
    initialFence: FenceAdvance = NO_FENCE,
    frontmatterEnd: Int = 0,
): List<MarkdownLine> {
    val lines = mutableListOf<MarkdownLine>()
    var lineStart = 0
    var open = initialFence
    while (true) {
        val newline = source.indexOf('\n', lineStart)
        val lineEnd = if (newline == -1) source.length else newline
        val inFrontmatter = lineStart < frontmatterEnd
        val fence = if (inFrontmatter) open else advanceFence(source.subSequence(lineStart, lineEnd), open)
        lines += when {
            inFrontmatter -> frontmatterLine(source, lineStart, lineEnd)
            fence.boundaryLength > 0 || open.nextOpenLength > 0 ->
                codeLine(source, lineStart, lineEnd, fence.boundaryLength)
            else -> classifyLine(source, lineStart, lineEnd)
        }
        open = fence
        if (newline == -1) break
        lineStart = newline + 1
    }
    return lines
}

private fun fenceLength(pattern: Regex, text: CharSequence): Int =
    pattern.matchEntire(text)?.groups?.get("ticks")?.value?.length ?: 0

/**
 * What one line does to the fence state. [boundaryLength] is the fence length the line records as
 * its level, 0 when it is no fence line; [nextOpenLength] is the fence open after it, 0 for none;
 * [nextInItem] says that fence was opened on a list item's line.
 */
private data class FenceAdvance(val boundaryLength: Int, val nextOpenLength: Int, val nextInItem: Boolean = false)

private val NO_FENCE = FenceAdvance(0, 0)

private val LIST_ITEM_KINDS = setOf(BlockKind.Bullet, BlockKind.Numbered, BlockKind.Task)

private fun advanceFence(text: CharSequence, open: FenceAdvance): FenceAdvance {
    val opening = open.nextOpenLength == 0
    val openingLength = if (opening) fenceLength(OPENING_FENCE, text) else 0
    val closingLength = if (opening) 0 else fenceLength(CLOSING_FENCE, text)
    return when {
        opening && (openingLength > 0 || !text.contains(CODE_FENCE)) -> FenceAdvance(openingLength, openingLength)
        opening -> {
            // `- ```` opens a fence inside its item: the line stays the item, and the lines below are code.
            val item = classifyLine(text, 0, text.length).takeIf { it.kind in LIST_ITEM_KINDS }
            val length = item?.let { fenceLength(OPENING_FENCE, text.subSequence(it.markerEnd, text.length)) } ?: 0
            FenceAdvance(0, length, nextInItem = length > 0)
        }
        closingLength < open.nextOpenLength -> open.copy(boundaryLength = 0)
        // Its opening line is the item, not a fence line, so the closing one is not counted as one
        // either: whatever pairs fence lines two by two (the code-block toggle, drawn blocks) skips it.
        open.nextInItem -> NO_FENCE
        else -> FenceAdvance(closingLength, 0)
    }
}

private fun codeLine(source: CharSequence, start: Int, end: Int, fenceLength: Int): MarkdownLine = MarkdownLine(
    start = start,
    end = end,
    kind = BlockKind.Code,
    level = fenceLength,
    markerEnd = start + indentOf(source, start, end),
    indent = indentOf(source, start, end),
)

private fun classifyLine(source: CharSequence, start: Int, end: Int): MarkdownLine {
    val indent = indentOf(source, start, end)
    val body = MarkdownLine(
        start = start,
        end = end,
        kind = BlockKind.Body,
        level = 0,
        markerEnd = start + indent,
        indent = indent,
    )
    val match = BLOCK.matchAt(source, start)
    // A marker that runs past the end of its own line belongs to the next line, not this one.
    val markerEnd = match?.let { it.range.last + 1 }
    val hashes = match?.groups?.get("hashes")?.value
    val box = match?.groups?.get("box")?.value
    val quote = quoteLine(source, body)
    return when {
        quote != null -> quote
        match == null || markerEnd == null -> numberedLine(source, body)
        markerEnd > end || isThematicBreak(source.subSequence(start, end)) -> body
        hashes != null ->
            body.copy(kind = BlockKind.Heading, level = hashes.length, markerEnd = markerEnd)
        box != null ->
            body.copy(kind = BlockKind.Task, markerEnd = markerEnd, checked = box.isNotBlank())
        else -> body.copy(kind = BlockKind.Bullet, markerEnd = markerEnd)
    }
}

private fun indentOf(source: CharSequence, start: Int, end: Int): Int {
    var offset = start
    while (offset < end && (source[offset] == ' ' || source[offset] == '\t')) offset++
    return offset - start
}

/**
 * Every inline run, with conflicts settled by taking the patterns in [INLINE_PATTERNS] order and
 * rejecting anything that overlaps a run already accepted.
 *
 * That one rule covers what used to be a special case for italic inside bold. Overlap rather than
 * containment, so a crossed pair like `**a _b** c_` also yields one run instead of two that style
 * the same characters twice. Code is the exception: once its spans are found, the later patterns
 * search a copy with their insides blanked, which keeps `` `**not bold**` `` literal, and a run
 * that holds a whole code span keeps both, as `` **a `b` c** `` does.
 */
private class InlineAndLinks(val inline: List<InlineSpan>, val links: List<LinkSpan>)

private fun parseInlineAndLinks(
    source: CharSequence,
    lines: List<MarkdownLine>,
    frontmatterEnd: Int = 0,
): InlineAndLinks {
    val codeLines = lines.filter { it.kind == BlockKind.Code }
    var codeSpans: List<InlineSpan> = emptyList()
    var nonCodeSpans: List<InlineSpan> = emptyList()
    var links: List<LinkSpan> = emptyList()
    var searched = source
    INLINE_PATTERNS.forEach { (emphasis, find) ->
        val sweep = InlineSweep(codeLines, codeSpans, nonCodeSpans)
        val passAccepted = mutableListOf<InlineSpan>()
        val markerLength = emphasis.marker.length
        find(searched).forEach { range ->
            val start = range.first
            val end = range.last + 1
            val insideFence = start < frontmatterEnd || sweep.isInsideFence(start)
            val overlaps = !insideFence && emphasis != Emphasis.Code && sweep.overlapsAccepted(start, end)
            if (!insideFence && !overlaps) {
                passAccepted += InlineSpan(start = start, end = end, markerLength = markerLength, emphasis = emphasis)
            }
        }
        if (emphasis == Emphasis.Code) {
            codeSpans = passAccepted
            links = InlineSweep.parseLinks(source, lines, codeSpans, frontmatterEnd)
            searched = InlineSweep.blankCodeAndLinkDestinations(source, codeSpans, links)
        } else if (passAccepted.isNotEmpty()) {
            nonCodeSpans = InlineSweep.mergeSorted(nonCodeSpans, passAccepted)
        }
    }
    return InlineAndLinks(InlineSweep.mergeSorted(codeSpans, nonCodeSpans), links)
}

/**
 * Advancing two-pointer cursors over sorted, disjoint fence lines, code spans, and accepted
 * non-code spans so each pattern pass in [parseInline] runs in linear time.
 */
private class InlineSweep(
    private val codeLines: List<MarkdownLine>,
    private val codeSpans: List<InlineSpan>,
    private val nonCodeSpans: List<InlineSpan>,
) {
    private var codeLineIndex = 0
    private var codeSpanIndex = 0
    private var nonCodeIndex = 0

    fun isInsideFence(start: Int): Boolean {
        while (codeLineIndex < codeLines.size && codeLines[codeLineIndex].end < start) codeLineIndex++
        return codeLineIndex < codeLines.size && start >= codeLines[codeLineIndex].start
    }

    fun overlapsAccepted(start: Int, end: Int): Boolean =
        overlapsNonCode(start, end) || partiallyOverlapsCode(start, end)

    private fun overlapsNonCode(start: Int, end: Int): Boolean {
        while (nonCodeIndex < nonCodeSpans.size && nonCodeSpans[nonCodeIndex].end <= start) nonCodeIndex++
        return nonCodeIndex < nonCodeSpans.size && nonCodeSpans[nonCodeIndex].start < end
    }

    private fun partiallyOverlapsCode(start: Int, end: Int): Boolean {
        while (codeSpanIndex < codeSpans.size && codeSpans[codeSpanIndex].end <= start) codeSpanIndex++
        if (codeSpanIndex < codeSpans.size && codeSpans[codeSpanIndex].start < start) return true
        while (codeSpanIndex < codeSpans.size && codeSpans[codeSpanIndex].end <= end) codeSpanIndex++
        return codeSpanIndex < codeSpans.size && codeSpans[codeSpanIndex].start < end
    }

    companion object {
        fun parseLinks(
            source: CharSequence,
            lines: List<MarkdownLine>,
            codeSpans: List<InlineSpan>,
            frontmatterEnd: Int,
        ): List<LinkSpan> {
            if (source.indexOf('[') == -1) return emptyList()
            val links = mutableListOf<LinkSpan>()
            var codeIndex = 0
            for (line in lines) {
                if (line.kind == BlockKind.Code || line.start < frontmatterEnd) continue
                while (codeIndex < codeSpans.size && codeSpans[codeIndex].end <= line.start) codeIndex++
                var lineCodeEnd = codeIndex
                while (lineCodeEnd < codeSpans.size && codeSpans[lineCodeEnd].start < line.end) lineCodeEnd++
                val lineCodeSpans =
                    if (lineCodeEnd > codeIndex) codeSpans.subList(codeIndex, lineCodeEnd) else emptyList()
                links += linksOn(source, line, lineCodeSpans)
            }
            return links
        }

        fun blankCodeAndLinkDestinations(
            source: CharSequence,
            codeSpans: List<InlineSpan>,
            links: List<LinkSpan>,
        ): CharSequence {
            val base = if (codeSpans.isNotEmpty()) withCodeBlanked(source, codeSpans) else source
            return if (links.isEmpty()) {
                base
            } else {
                val chars = CharArray(base.length) { base[it] }
                for (link in links) {
                    for (i in link.labelEnd until link.end) {
                        if (chars[i] != '\n') chars[i] = ' '
                    }
                }
                chars.concatToString()
            }
        }

        fun mergeSorted(first: List<InlineSpan>, second: List<InlineSpan>): List<InlineSpan> = when {
            first.isEmpty() -> second
            second.isEmpty() -> first
            else -> {
                val merged = ArrayList<InlineSpan>(first.size + second.size)
                var i = 0
                var j = 0
                while (i < first.size && j < second.size) {
                    if (first[i].start <= second[j].start) merged += first[i++] else merged += second[j++]
                }
                while (i < first.size) merged += first[i++]
                while (j < second.size) merged += second[j++]
                merged
            }
        }
    }
}

/** The marker text a block kind is written with. */
fun blockMarker(kind: BlockKind, level: Int): String = when (kind) {
    BlockKind.Body, BlockKind.Code -> ""
    BlockKind.Heading -> "#".repeat(level.coerceIn(1, MAX_HEADING_LEVEL)) + " "
    BlockKind.Bullet -> "- "
    BlockKind.Numbered -> "$level. "
    BlockKind.Task -> "- [ ] "
    BlockKind.Quote -> QUOTE_MARKER.repeat(level.coerceAtLeast(1))
}
