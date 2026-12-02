// The inline toggle over a selection that touches more than one line. Split from EmphasisEdits.kt
// because the two write different things: one pair around a range, or one pair per line's share of
// it, which is the only shape the parser can read back.

package app.scribekey.markdown

/** One line's share of a selection, block marker and indentation left outside it. */
private data class LinePortion(val line: MarkdownLine, val range: SourceRange)

/**
 * An inline toggle over a selection that touches more than one line.
 *
 * Each line's share of the selection becomes its own run, because no inline pattern crosses a line
 * break; one pair around the lot would be unreadable and the next press would wrap it again
 * (#2121). A selection whose every non-blank line is already emphasised takes the runs back
 * instead, which is what makes the second press the first one's undo.
 */
internal fun togglePerLine(
    source: String,
    target: SourceRange,
    document: MarkdownDocument,
    lines: List<MarkdownLine>,
    emphasis: Emphasis,
): TextEdit {
    val portions = lines.mapNotNull { portionOf(target, it) }
    val writable = portions.filter { it.line.kind != BlockKind.Code && !it.range.isBlankIn(source) }
    val runs = document.inline.filter {
        it.emphasis == emphasis && it.start >= target.min && it.end <= target.max
    }
    val written = writable.isNotEmpty() &&
        writable.all { portion -> runs.any { portion.range.min >= it.start && portion.range.max <= it.end } }
    return if (written) {
        unwrapRuns(source, target, runs)
    } else {
        wrapPortions(source, target, portions, emphasis, runs)
    }
}

private fun portionOf(target: SourceRange, line: MarkdownLine): LinePortion? {
    val start = maxOf(target.min, line.markerEnd)
    val end = minOf(target.max, line.end)
    return if (end > start) LinePortion(line, SourceRange(start, end)) else null
}

/** [target] rewritten with each line's share of it that is not a code line or already a run wrapped. */
private fun wrapPortions(
    source: String,
    target: SourceRange,
    portions: List<LinePortion>,
    emphasis: Emphasis,
    runs: List<InlineSpan>,
): TextEdit {
    val builder = StringBuilder()
    var cursor = target.min
    portions.forEach { portion ->
        val range = portion.range
        builder.append(source, cursor, range.min)
        val wrap = portion.line.kind != BlockKind.Code && !range.isBlankIn(source) &&
            runs.none { range.min >= it.start && range.max <= it.end }
        if (wrap) builder.append(emphasis.marker)
        builder.append(source, range.min, range.max)
        if (wrap) builder.append(emphasis.marker)
        cursor = range.max
    }
    builder.append(source, cursor, target.max)
    return splice(target, builder.toString())
}

/** [target] rewritten with every run's delimiters gone and the text between them kept. */
private fun unwrapRuns(source: String, target: SourceRange, runs: List<InlineSpan>): TextEdit {
    val builder = StringBuilder()
    var cursor = target.min
    runs.forEach { run ->
        builder.append(source, cursor, run.start)
        builder.append(source, run.start + run.markerLength, run.end - run.markerLength)
        cursor = run.end
    }
    builder.append(source, cursor, target.max)
    return splice(target, builder.toString())
}

private fun splice(target: SourceRange, written: String): TextEdit = TextEdit(
    start = target.min,
    end = target.max,
    replacement = written,
    selection = SourceRange(target.min, target.min + written.length),
)

private fun SourceRange.isBlankIn(source: String): Boolean = source.substring(min, max).isBlank()
