package app.scribekey.ui.home.editor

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
internal enum class BlockKind {
    Body,
    Heading,
    Bullet,
    Numbered,

    /** A checklist item: `- [ ] ` or `- [x] `. A bullet that carries a box. */
    Task,

    /** A fence line, and every line between a pair of them. Nothing inside is parsed further. */
    Code,
}

/**
 * One inline format, and the delimiter that writes it.
 *
 * The marker lives on the value rather than in a `when` at each call site, so adding a sixth is a
 * line here plus a regex rather than a branch in the toolbar, the toggler and the renderer.
 */
internal enum class Emphasis(val marker: String) {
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
internal data class MarkdownLine(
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
internal data class InlineSpan(
    val start: Int,
    val end: Int,
    val markerLength: Int,
    val emphasis: Emphasis,
)

internal data class MarkdownDocument(
    val lines: List<MarkdownLine>,
    val inline: List<InlineSpan>,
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
 * matches a plain bullet, and the first alternative to match is the one that wins.
 */
private val BLOCK = Regex(
    """[ \t]*(?:(?<hashes>#{1,6})[ \t]+|[-*+][ \t]+\[(?<box>[ xX])][ \t]+|""" +
        """(?<bullet>[-*+])[ \t]+|(?<number>\d{1,9})\.[ \t]+)""",
)

/** Backtick fences may carry an info string when opening, but only whitespace when closing. */
private val OPENING_FENCE = Regex("""[ \t]*(?<ticks>`{3,})[^`]*""")
private val CLOSING_FENCE = Regex("""[ \t]*(?<ticks>`{3,})[ \t]*""")

/**
 * Italic is `_`, not `*`.
 *
 * `*` shares its character with `**`, so unwrapping italic inside a bold run can strip one asterisk
 * per side and silently demote bold to italic. The lookarounds are load-bearing for a different
 * reason: without them `snake_case` and `file_name_here` — both ordinary dictated content — render
 * as italic.
 */
private val ITALIC = Regex("""(?<![\w_])_([^_\n]+)_(?![\w_])""")

/**
 * Every inline pattern, in the order a conflict is settled.
 *
 * Code leads: everything inside a code span is literal, so a `**` in there is two asterisks and not
 * a bold run. Bold precedes italic for the reason on [ITALIC], and italic trails the lot because it
 * is the one delimiter that appears inside ordinary words.
 */
private val INLINE_PATTERNS: List<Pair<Emphasis, Regex>> = listOf(
    Emphasis.Code to Regex("""`([^`\n]+)`"""),
    Emphasis.Bold to Regex("""\*\*([^*\n]+)\*\*"""),
    Emphasis.Highlight to Regex("""==([^=\n]+)=="""),
    Emphasis.Strikethrough to Regex("""~~([^~\n]+)~~"""),
    Emphasis.Italic to ITALIC,
)

/** The heading the toolbar writes when nothing more specific is asked for. */
internal const val DEFAULT_HEADING_LEVEL = 2

/** Every level the picker offers, largest first. */
internal val HEADING_LEVELS = (1..MAX_HEADING_LEVEL).toList()

internal const val MAX_HEADING_LEVEL = 6

/** One step of indentation. Two spaces, which is what a nested markdown list is written with. */
internal const val INDENT = "  "

internal const val CODE_FENCE = "```"

internal fun parseMarkdown(source: CharSequence): MarkdownDocument {
    val last = lastParse
    if (source is String && last != null && last.first == source) return last.second
    val lines = parseLines(source)
    val document = MarkdownDocument(lines = lines, inline = parseInline(source, lines))
    if (source is String) lastParse = source to document
    return document
}

/**
 * The last string parsed and its result. Drawing one keystroke asks for the same string's parse
 * three times (markers, styles, quiet newlines); compared by content, so it can never be stale.
 */
@Volatile
private var lastParse: Pair<String, MarkdownDocument>? = null

/**
 * Only the lines from [startOffset] to [endOffset], and the inline runs on them, with offsets into
 * the whole of [source]: the same lines and runs [parseMarkdown] gives for that range.
 *
 * This is what the cursor's neighbourhood needs on every keystroke, without parsing a long document
 * to read one line of it. It can stop at the range because no inline pattern crosses a line break,
 * so a line's runs depend on that line alone. Fences are the exception, so the lines above are
 * scanned for fence markers only, which is a character search rather than a parse.
 */
internal fun parseMarkdownLines(source: CharSequence, startOffset: Int, endOffset: Int): MarkdownDocument {
    val windowStart = source.lastIndexOf('\n', startOffset.coerceIn(0, source.length) - 1) + 1
    val newline = source.indexOf('\n', endOffset.coerceIn(windowStart, source.length))
    val windowEnd = if (newline == -1) source.length else newline
    val window = source.subSequence(windowStart, windowEnd)
    val lines = parseLines(window, openFenceLengthBefore(source, windowStart))
    val inline = parseInline(window, lines)
    return MarkdownDocument(
        lines = lines.map {
            it.copy(start = it.start + windowStart, end = it.end + windowStart, markerEnd = it.markerEnd + windowStart)
        },
        inline = inline.map { it.copy(start = it.start + windowStart, end = it.end + windowStart) },
    )
}

/**
 * The length of the fence still open where the line at [lineStart] begins, or 0 outside one.
 *
 * Only a line holding three backticks can open or close a fence, so every other line is skipped
 * without being looked at.
 */
private fun openFenceLengthBefore(source: CharSequence, lineStart: Int): Int {
    var openFenceLength = 0
    var searchFrom = 0
    while (searchFrom < lineStart) {
        val ticks = source.indexOf(CODE_FENCE, searchFrom)
        if (ticks == -1 || ticks >= lineStart) break
        val start = source.lastIndexOf('\n', ticks - 1) + 1
        val newline = source.indexOf('\n', ticks)
        val end = if (newline == -1) source.length else newline
        openFenceLength = advanceFence(source.subSequence(start, end), openFenceLength).nextOpenLength
        searchFrom = end + 1
    }
    return openFenceLength
}

// Fences are the one construct a line cannot be classified without its neighbours: the same
// ordinary sentence is body text above the opening fence and code below it. [initialFenceLength]
// is the fence already open where [source] starts.
private fun parseLines(source: CharSequence, initialFenceLength: Int = 0): List<MarkdownLine> {
    val lines = mutableListOf<MarkdownLine>()
    var lineStart = 0
    var openFenceLength = initialFenceLength
    while (true) {
        val newline = source.indexOf('\n', lineStart)
        val lineEnd = if (newline == -1) source.length else newline
        val text = source.subSequence(lineStart, lineEnd)
        val fence = advanceFence(text, openFenceLength)
        lines += when {
            fence.boundaryLength > 0 || openFenceLength > 0 ->
                codeLine(source, lineStart, lineEnd, fence.boundaryLength)
            else -> classifyLine(source, lineStart, lineEnd)
        }
        openFenceLength = fence.nextOpenLength
        if (newline == -1) break
        lineStart = newline + 1
    }
    return lines
}

private fun fenceLength(pattern: Regex, text: CharSequence): Int =
    pattern.matchEntire(text)?.groups?.get("ticks")?.value?.length ?: 0

private data class FenceAdvance(val boundaryLength: Int, val nextOpenLength: Int)

private fun advanceFence(text: CharSequence, openFenceLength: Int): FenceAdvance {
    if (openFenceLength == 0) {
        val openingLength = fenceLength(OPENING_FENCE, text)
        return FenceAdvance(openingLength, openingLength)
    }
    val closingLength = fenceLength(CLOSING_FENCE, text)
    return if (closingLength >= openFenceLength) {
        FenceAdvance(closingLength, 0)
    } else {
        FenceAdvance(0, openFenceLength)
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
    if (match == null || markerEnd == null || markerEnd > end) return body
    val hashes = match.groups["hashes"]?.value
    val box = match.groups["box"]?.value
    return when {
        hashes != null ->
            body.copy(kind = BlockKind.Heading, level = hashes.length, markerEnd = markerEnd)
        box != null ->
            body.copy(kind = BlockKind.Task, markerEnd = markerEnd, checked = box.isNotBlank())
        match.groups["bullet"] != null ->
            body.copy(kind = BlockKind.Bullet, markerEnd = markerEnd)
        else -> body.copy(
            kind = BlockKind.Numbered,
            level = match.groups["number"]?.value?.toIntOrNull() ?: 1,
            markerEnd = markerEnd,
        )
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
 * That one rule covers what used to be a special case for italic inside bold, and it is what keeps
 * `` `**not bold**` `` literal. Overlap rather than containment, so a crossed pair like
 * `**a _b** c_` also yields one run instead of two that style the same characters twice.
 */
private fun parseInline(source: CharSequence, lines: List<MarkdownLine>): List<InlineSpan> {
    val codeLines = lines.filter { it.kind == BlockKind.Code }
    val accepted = mutableListOf<InlineSpan>()
    INLINE_PATTERNS.forEach { (emphasis, pattern) ->
        pattern.findAll(source).forEach { match ->
            val span = InlineSpan(
                start = match.range.first,
                end = match.range.last + 1,
                markerLength = emphasis.marker.length,
                emphasis = emphasis,
            )
            val insideFence = codeLines.any { span.start >= it.start && span.start <= it.end }
            val overlaps = accepted.any { span.start < it.end && it.start < span.end }
            if (!insideFence && !overlaps) accepted += span
        }
    }
    return accepted.sortedBy { it.start }
}

/** The marker text a block kind is written with. */
internal fun blockMarker(kind: BlockKind, level: Int): String = when (kind) {
    BlockKind.Body, BlockKind.Code -> ""
    BlockKind.Heading -> "#".repeat(level.coerceIn(1, MAX_HEADING_LEVEL)) + " "
    BlockKind.Bullet -> "- "
    BlockKind.Numbered -> "$level. "
    BlockKind.Task -> "- [ ] "
}
