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
 * while the toolbar only ever writes `## `, `- `, `N. `, `**` and `_`. Anything unrecognised — a
 * quote, a table, a stray asterisk — parses as [BlockKind.Body] and renders as the literal
 * characters it already renders as today, so unfamiliar input degrades instead of breaking.
 */
internal enum class BlockKind { Body, Heading, Bullet, Numbered }

internal enum class Emphasis { Bold, Italic }

/**
 * One line of the source.
 *
 * @param end index past the last character, excluding the terminating newline.
 * @param level heading level for [BlockKind.Heading], the written number for [BlockKind.Numbered],
 *   and 0 otherwise.
 * @param markerEnd index past the block marker and the space after it. Equal to [start] for
 *   [BlockKind.Body], which is what makes "replace start..markerEnd" a uniform way to swap or
 *   remove a marker without a special case for unmarked lines.
 */
internal data class MarkdownLine(
    val start: Int,
    val end: Int,
    val kind: BlockKind,
    val level: Int,
    val markerEnd: Int,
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
 * without substringing it.
 */
private val BLOCK = Regex("""[ \t]*(?:(#{1,6})[ \t]+|([-*+])[ \t]+|(\d{1,9})\.[ \t]+)""")

private val BOLD = Regex("""\*\*([^*\n]+)\*\*""")

/**
 * Italic is `_`, not `*`.
 *
 * `*` shares its character with `**`, so unwrapping italic inside a bold run can strip one asterisk
 * per side and silently demote bold to italic. The lookarounds are load-bearing for a different
 * reason: without them `snake_case` and `file_name_here` — both ordinary dictated content — render
 * as italic.
 */
private val ITALIC = Regex("""(?<![\w_])_([^_\n]+)_(?![\w_])""")

internal const val BOLD_MARKER = "**"
internal const val ITALIC_MARKER = "_"

/** The heading the toolbar writes first. H1 is usually the document title, so the control starts at H2. */
internal const val DEFAULT_HEADING_LEVEL = 2

/**
 * What repeated presses of the heading control walk through: H2, then H3, then body text.
 *
 * H1 is offered by the level picker and not by the cycle. A session already has a title above the
 * transcript, so a document-title heading is a deliberate choice rather than the next step in a
 * walk — and keeping the cycle at two sizes means body text is always two presses away.
 */
internal val HEADING_CYCLE = listOf(DEFAULT_HEADING_LEVEL, SMALL_HEADING_LEVEL)

/** Every level the picker offers, largest first. The styler renders three tiers; these are them. */
internal val HEADING_LEVELS = listOf(TITLE_HEADING_LEVEL, DEFAULT_HEADING_LEVEL, SMALL_HEADING_LEVEL)

/** The document-title size. Offered by the picker, kept out of the cycle. */
private const val TITLE_HEADING_LEVEL = 1

private const val SMALL_HEADING_LEVEL = 3

private const val MAX_HEADING_LEVEL = 6

internal fun parseMarkdown(source: CharSequence): MarkdownDocument =
    MarkdownDocument(lines = parseLines(source), inline = parseInline(source))

private fun parseLines(source: CharSequence): List<MarkdownLine> {
    val lines = mutableListOf<MarkdownLine>()
    var lineStart = 0
    while (true) {
        val newline = source.indexOf('\n', lineStart)
        val lineEnd = if (newline == -1) source.length else newline
        lines += classifyLine(source, lineStart, lineEnd)
        if (newline == -1) break
        lineStart = newline + 1
    }
    return lines
}

private fun classifyLine(source: CharSequence, start: Int, end: Int): MarkdownLine {
    val body = MarkdownLine(start = start, end = end, kind = BlockKind.Body, level = 0, markerEnd = start)
    val match = BLOCK.matchAt(source, start)
    // A marker that runs past the end of its own line belongs to the next line, not this one.
    val markerEnd = match?.let { it.range.last + 1 }
    if (match == null || markerEnd == null || markerEnd > end) return body
    val (hashes, bullet, number) = match.destructured
    return when {
        hashes.isNotEmpty() ->
            body.copy(kind = BlockKind.Heading, level = hashes.length, markerEnd = markerEnd)
        bullet.isNotEmpty() ->
            body.copy(kind = BlockKind.Bullet, markerEnd = markerEnd)
        else ->
            body.copy(kind = BlockKind.Numbered, level = number.toIntOrNull() ?: 1, markerEnd = markerEnd)
    }
}

private fun parseInline(source: CharSequence): List<InlineSpan> {
    val bold = BOLD.findAll(source).map {
        InlineSpan(it.range.first, it.range.last + 1, BOLD_MARKER.length, Emphasis.Bold)
    }
    // Italic inside a bold run would style the same characters twice with the same intent; the
    // delimiters differ, so this only skips genuine nesting like `**a _b_ c**`, which still reads
    // as bold. Dropping it keeps the emitted ranges non-overlapping per emphasis kind.
    val boldRanges = bold.toList()
    val italic = ITALIC.findAll(source)
        .map { InlineSpan(it.range.first, it.range.last + 1, ITALIC_MARKER.length, Emphasis.Italic) }
        .filterNot { span -> boldRanges.any { span.start >= it.start && span.end <= it.end } }
    return (boldRanges + italic).sortedBy { it.start }
}

/** The marker text a block kind is written with. */
internal fun blockMarker(kind: BlockKind, level: Int): String = when (kind) {
    BlockKind.Body -> ""
    BlockKind.Heading -> "#".repeat(level.coerceIn(1, MAX_HEADING_LEVEL)) + " "
    BlockKind.Bullet -> "- "
    BlockKind.Numbered -> "$level. "
}
