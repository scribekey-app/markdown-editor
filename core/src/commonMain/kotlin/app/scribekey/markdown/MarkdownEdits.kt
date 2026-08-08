package app.scribekey.ui.home.editor

import androidx.compose.ui.text.TextRange

/**
 * One splice, described in source coordinates.
 *
 * Every toolbar control produces exactly one of these and the caller applies it in exactly one
 * `TextFieldState.edit {}`. That is what keeps a wrap to a single undo entry, and it is why
 * autosave can never see a half-written `**Kubernetes` — there is no intermediate state to see.
 */
internal data class TextEdit(
    val start: Int,
    val end: Int,
    val replacement: String,
    val selection: TextRange,
) {
    /** The whole source as it will read once this is applied. */
    fun applyTo(source: String): String = source.replaceRange(start, end, replacement)
}

/**
 * Heading on the paragraph holding the cursor. Pressing it on a heading returns the line to body
 * text — there is no separate "remove formatting" command.
 *
 * Replacing `start..markerEnd` rather than inserting at `start` is what makes heading, bullets and
 * numbers mutually exclusive without a case per pair: whatever marker the line had goes with it.
 */
internal fun toggleHeading(
    source: String,
    selection: TextRange,
    level: Int = DEFAULT_HEADING_LEVEL,
): TextEdit {
    val line = parseMarkdown(source).lineAt(selection.min)
    val marker = if (line.kind == BlockKind.Heading) "" else blockMarker(BlockKind.Heading, level)
    return TextEdit(
        start = line.start,
        end = line.markerEnd,
        replacement = marker,
        selection = remapped(selection, listOf(MarkerSwap(line, marker.length))),
    )
}

/**
 * Bullets or numbers over every line the selection touches, or the one line under a collapsed
 * cursor. Applying the kind a block already has removes it.
 */
internal fun toggleBlock(source: String, selection: TextRange, kind: BlockKind): TextEdit {
    val lines = parseMarkdown(source).linesIn(selection.min, selection.max)
    val removing = lines.all { it.kind == kind }
    var ordinal = 1
    val swaps = lines.map { line ->
        val marker = if (removing) "" else blockMarker(kind, ordinal++)
        MarkerSwap(line, marker.length, marker)
    }
    return TextEdit(
        start = lines.first().start,
        end = lines.last().end,
        replacement = swaps.joinToString("\n") { it.marker + source.substring(it.line.markerEnd, it.line.end) },
        selection = remapped(selection, swaps),
    )
}

/**
 * Bold or italic over the selection, or over the word under a collapsed cursor.
 *
 * Unwrapping is decided by the parser rather than by looking for delimiters around the range, so
 * "is this already bold" has one answer shared with what the renderer draws. A cursor sitting in
 * empty space with nothing to wrap writes the delimiters and parks the cursor between them, which
 * is the insertion style the milestone asks for without needing a pending-style mechanism.
 */
internal fun toggleEmphasis(source: String, selection: TextRange, emphasis: Emphasis): TextEdit {
    val marker = if (emphasis == Emphasis.Bold) BOLD_MARKER else ITALIC_MARKER
    val target = if (selection.collapsed) wordAt(source, selection.min) else selection
    val existing = parseMarkdown(source).inline.firstOrNull {
        it.emphasis == emphasis && target.min >= it.start && target.max <= it.end
    }
    if (existing != null) {
        val inner = source.substring(existing.start + existing.markerLength, existing.end - existing.markerLength)
        return TextEdit(
            start = existing.start,
            end = existing.end,
            replacement = inner,
            selection = TextRange(existing.start, existing.start + inner.length),
        )
    }
    val inner = source.substring(target.min, target.max)
    val wrapped = marker + inner + marker
    // An empty target is a cursor with no word under it: land between the delimiters so the next
    // keystroke is emphasised, rather than leaving the cursor outside them where it would not be.
    val caret = if (inner.isEmpty()) {
        TextRange(target.min + marker.length)
    } else {
        TextRange(target.min, target.min + wrapped.length)
    }
    return TextEdit(start = target.min, end = target.max, replacement = wrapped, selection = caret)
}

/** Which controls read as on for the cursor's current position. */
internal data class ActiveFormats(
    val heading: Boolean = false,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val bullet: Boolean = false,
    val numbered: Boolean = false,
)

/**
 * What the toolbar shows as active.
 *
 * Block state comes from the line under the cursor and emphasis from the run containing it, so the
 * same parse decides what is drawn, what a tap toggles, and what the renderer styles. A control
 * cannot claim to be off and then remove formatting when pressed.
 */
internal fun activeFormats(source: String, selection: TextRange): ActiveFormats {
    val document = parseMarkdown(source)
    val lines = document.linesIn(selection.min, selection.max)
    val emphasis = document.inline.filter { selection.min >= it.start && selection.max <= it.end }
    return ActiveFormats(
        heading = lines.all { it.kind == BlockKind.Heading },
        bold = emphasis.any { it.emphasis == Emphasis.Bold },
        italic = emphasis.any { it.emphasis == Emphasis.Italic },
        bullet = lines.all { it.kind == BlockKind.Bullet },
        numbered = lines.all { it.kind == BlockKind.Numbered },
    )
}

/** A line whose marker is being replaced by one of [markerLength] characters. */
private data class MarkerSwap(val line: MarkdownLine, val markerLength: Int, val marker: String = "")

/**
 * Where the selection ends up once every marker in [swaps] has been replaced.
 *
 * An offset inside a marker that is being removed has nowhere of its own to go, so it lands at the
 * start of the line's text — the alternative is a cursor that jumps backwards past the line break.
 */
private fun remapped(selection: TextRange, swaps: List<MarkerSwap>): TextRange {
    fun map(offset: Int): Int {
        var shift = 0
        for (swap in swaps) {
            val removed = swap.line.markerEnd - swap.line.start
            when {
                offset >= swap.line.markerEnd -> shift += swap.markerLength - removed
                offset >= swap.line.start -> return swap.line.start + shift + swap.markerLength
            }
        }
        return offset + shift
    }
    return TextRange(map(selection.min), map(selection.max))
}

/** The word under [offset]. Collapsed when the cursor is not touching one. */
private fun wordAt(source: String, offset: Int): TextRange {
    var start = offset
    while (start > 0 && source[start - 1].isEmphasisWordChar()) start--
    var end = offset
    while (end < source.length && source[end].isEmphasisWordChar()) end++
    return TextRange(start, end)
}

private fun Char.isEmphasisWordChar(): Boolean = isLetterOrDigit() || this == '\'' || this == '’' || this == '-'
