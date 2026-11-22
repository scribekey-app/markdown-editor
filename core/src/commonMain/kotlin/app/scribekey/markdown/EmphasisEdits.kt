// Bold, italic, highlight, strikethrough, inline code and links — all ranges rather than lines.
// Split from the block edits in MarkdownEdits.kt because the two have nothing to say to each other:
// a heading or a bullet is a line prefix the whole line agrees on, while emphasis is a pair of
// delimiters around whatever the cursor happens to be touching.

package app.scribekey.markdown

import app.scribekey.enhancement.PhoneUnicode

/**
 * One inline format over the selection, or over the word under a collapsed cursor.
 *
 * Unwrapping is decided by the parser rather than by looking for delimiters around the range, so
 * "is this already bold" has one answer shared with what the renderer draws. A cursor sitting in
 * empty space with nothing to wrap writes the delimiters and parks the cursor between them, which
 * is the insertion style the milestone asks for without needing a pending-style mechanism.
 */
fun toggleEmphasis(source: String, selection: SourceRange, emphasis: Emphasis): TextEdit {
    val marker = emphasis.marker
    val target = if (selection.collapsed) wordAt(source, selection.min) else selection
    val existing = parseMarkdown(source).inline.firstOrNull {
        it.emphasis == emphasis && target.min >= it.start && target.max <= it.end
    }
    if (existing != null) return unwrapEmphasis(source, existing)
    // A cursor parked between delimiters with nothing between them yet. The parser cannot see that
    // as a run — `**` needs a character inside to be bold — so without this case the second press
    // writes a second empty pair and the third writes a third. Pressing again takes the pair back.
    // It is checked after the parser, not before, so a cursor resting between two adjacent runs
    // still unwraps the run it is touching rather than fusing the two.
    val emptyPair = emptyEmphasisAt(source, selection, marker)
    return when (emptyPair) {
        null -> wrapEmphasis(source, target, marker)
        else -> TextEdit(
            start = emptyPair.min,
            end = emptyPair.max,
            replacement = "",
            selection = SourceRange(emptyPair.min),
        )
    }
}

/**
 * A markdown link over the selection.
 *
 * Unlike every other inline control this needs something the transcript does not contain, so it is
 * the one that opens a dialog first and arrives here with both halves already answered. Empty text
 * falls back to the address, because `[](https://…)` renders as nothing at all to click.
 */
fun insertLink(selection: SourceRange, text: String, url: String): TextEdit {
    val label = text.ifBlank { url }
    val written = "[$label]($url)"
    return TextEdit(
        start = selection.min,
        end = selection.max,
        replacement = written,
        selection = SourceRange(selection.min + written.length),
    )
}

private fun unwrapEmphasis(source: String, span: InlineSpan): TextEdit {
    val inner = source.substring(span.start + span.markerLength, span.end - span.markerLength)
    return TextEdit(
        start = span.start,
        end = span.end,
        replacement = inner,
        selection = SourceRange(span.start, span.start + inner.length),
    )
}

private fun wrapEmphasis(source: String, target: SourceRange, marker: String): TextEdit {
    val inner = source.substring(target.min, target.max)
    val wrapped = marker + inner + marker
    // An empty target is a cursor with no word under it: land between the delimiters so the next
    // keystroke is emphasised, rather than leaving the cursor outside them where it would not be.
    val caret = if (inner.isEmpty()) {
        SourceRange(target.min + marker.length)
    } else {
        SourceRange(target.min, target.min + wrapped.length)
    }
    return TextEdit(start = target.min, end = target.max, replacement = wrapped, selection = caret)
}

/** The word under [offset]. Collapsed when the cursor is not touching one. */
private fun wordAt(source: String, offset: Int): SourceRange {
    var start = offset
    while (start > 0 && source[start - 1].isEmphasisWordChar()) start--
    var end = offset
    while (end < source.length && source[end].isEmphasisWordChar()) end++
    return SourceRange(start, end)
}

// The phone's letters and digits, so every engine finds the same word (#2086).
private fun Char.isEmphasisWordChar(): Boolean =
    PhoneUnicode.isLetter(code) || PhoneUnicode.isDecimalDigit(code) || this == '\'' || this == '’' || this == '-'
