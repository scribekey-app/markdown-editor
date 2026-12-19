package app.scribekey.markdown

/**
 * One splice, described in source coordinates.
 *
 * Every toolbar control produces exactly one of these and the caller applies it in exactly one
 * `TextFieldState.edit {}`. That is what keeps a wrap to a single undo entry, and it is why
 * autosave can never see a half-written `**Kubernetes` — there is no intermediate state to see.
 */
data class TextEdit(
    val start: Int,
    val end: Int,
    val replacement: String,
    val selection: SourceRange,
) {
    /** The whole source as it will read once this is applied. */
    fun applyTo(source: String): String = source.replaceRange(start, end, replacement)
}

/**
 * The paragraph holding the cursor at exactly [level], whatever it reads as now.
 *
 * Heading is the one control that opens a menu rather than toggling, so this is what every press of
 * it eventually calls. Picking the level a line already has is a no-op rather than a toggle: the
 * menu says which level is set, so pressing that row again meaning "remove it" would contradict the
 * tick beside it. *No heading* is the row for that.
 */
fun setHeading(source: String, selection: SourceRange, level: Int): TextEdit =
    headingEdit(source, selection, level)

/** The paragraph holding the cursor as body text, whatever marker it carries now. */
fun clearBlock(source: String, selection: SourceRange): TextEdit =
    headingEdit(source, selection, level = null)

/**
 * Replacing `start..markerEnd` rather than inserting at `start` is what makes heading, bullets,
 * numbers and checkboxes mutually exclusive without a case per pair: whatever marker the line had
 * goes with it.
 *
 * @param level the heading level to write, or null for body text.
 */
private fun headingEdit(source: String, selection: SourceRange, level: Int?): TextEdit {
    val line = parseMarkdown(source).lineAt(selection.min)
    val indent = source.substring(line.start, line.start + line.indent)
    val marker = indent + level?.let { blockMarker(BlockKind.Heading, it) }.orEmpty()
    return TextEdit(
        start = line.start,
        end = line.markerEnd,
        replacement = marker,
        selection = remapped(selection, listOf(MarkerSwap(line, marker.length))),
    )
}

/**
 * Bullets, numbers, checkboxes or a quote over every line the selection touches, or the one line
 * under a collapsed cursor. Applying the kind a block already has removes it.
 *
 * A quote goes around what the line already is ([quotedMarker]): quoting a bullet keeps the bullet,
 * and removing a quote takes every level of it.
 */
fun toggleBlock(source: String, selection: SourceRange, kind: BlockKind): TextEdit {
    val lines = parseMarkdown(source).linesIn(selection.min, selection.max)
    val removing = lines.all { it.kind == kind }
    var ordinal = 1
    val swaps = lines.map { line ->
        val indent = source.substring(line.start, line.start + line.indent)
        val marker = when {
            removing -> indent
            kind == BlockKind.Quote -> quotedMarker(source, line)
            else -> indent + blockMarker(kind, ordinal++)
        }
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
 * One step of indentation on or off every line the selection touches.
 *
 * Indentation is separate from the block marker, so this moves a bullet without turning it into
 * something else, and it works on body text — which is what makes it usable for a hanging paragraph
 * as well as for a nested list. Outdenting a line with nothing to remove leaves it alone rather
 * than eating the first characters of its text.
 */
fun indentLines(source: String, selection: SourceRange, increase: Boolean): TextEdit {
    val lines = parseMarkdown(source).linesIn(selection.min, selection.max)
    val deltas = lines.map { line ->
        if (increase) INDENT.length else -minOf(line.indent, INDENT.length)
    }
    val replacement = lines.mapIndexed { index, line ->
        val text = source.substring(line.start, line.end)
        if (increase) INDENT + text else text.drop(-deltas[index])
    }
    return TextEdit(
        start = lines.first().start,
        end = lines.last().end,
        replacement = replacement.joinToString("\n"),
        selection = SourceRange(
            shifted(selection.min, lines, deltas),
            shifted(selection.max, lines, deltas),
        ),
    )
}

/**
 * Fences around every line the selection touches, or the fences taken back off when it is already
 * inside a pair.
 *
 * A fenced block is the one construct here that is not a line prefix, so it cannot ride on the
 * marker-swap machinery above: it adds and removes whole lines. Unwrapping uses the parser's paired
 * fence boundaries, so adjacent blocks and shorter literal backtick runs stay independent.
 */
fun toggleCodeBlock(source: String, selection: SourceRange): TextEdit {
    val document = parseMarkdown(source)
    val lines = document.linesIn(selection.min, selection.max)
    val fenced = fenceRun(document.lines, lines.first())
    if (fenced != null) {
        val inner = source.substring(fenced.first().end + 1, fenced.last().start).removeSuffix("\n")
        return TextEdit(
            start = fenced.first().start,
            end = fenced.last().end,
            replacement = inner,
            selection = SourceRange(fenced.first().start, fenced.first().start + inner.length),
        )
    }
    // Inside frontmatter a fence would be YAML, never code, so there is nothing to wrap.
    val inFrontmatter = lines.first().start < (document.frontmatter?.end ?: 0)
    return if (lines.first().kind == BlockKind.Code || inFrontmatter) {
        TextEdit(
            start = selection.min,
            end = selection.min,
            replacement = "",
            selection = selection,
        )
    } else {
        val body = source.substring(lines.first().start, lines.last().end)
        val fence = codeFenceFor(body)
        val wrapped = "$fence\n$body\n$fence"
        TextEdit(
            start = lines.first().start,
            end = lines.last().end,
            replacement = wrapped,
            // Inside the fence, where the next keystroke belongs — the fences themselves are not text
            // anybody wants the cursor parked in.
            selection = SourceRange(lines.first().start + fence.length + 1),
        )
    }
}

/**
 * The whole fenced block [line] sits in, opening and closing fence included, or null when it is not
 * in one. An unterminated fence has no closing line and is left alone: removing half a pair would
 * turn the rest of the transcript into code.
 */
private fun fenceRun(lines: List<MarkdownLine>, line: MarkdownLine): List<MarkdownLine>? {
    val selected = lines.indexOf(line)
    val pair = if (line.kind == BlockKind.Code) {
        lines.indices
            .filter { index -> lines[index].kind == BlockKind.Code && lines[index].level >= CODE_FENCE.length }
            .chunked(2)
            .firstOrNull { bounds ->
                bounds.size == 2 &&
                    selected in bounds.first()..bounds.last() &&
                    bounds.last() - bounds.first() + 1 >= MINIMUM_FENCED_LINES
            }
    } else {
        null
    }
    return pair?.let { lines.subList(it.first(), it.last() + 1) }
}

private fun codeFenceFor(body: String): String {
    return "`".repeat(maxOf(CODE_FENCE.length, longestFenceRun(body) + 1))
}

/** An opening fence, a closing fence, and at least one line between them. */
private const val MINIMUM_FENCED_LINES = 3

/**
 * Which controls read as on for the cursor's current position.
 *
 * @param headingLevel the level under the cursor, or null when the line is not a heading. The
 *   picker marks it, so the control can show which size is set rather than only that one is.
 * @param emphasis every inline format the cursor is inside.
 */
data class ActiveFormats(
    val headingLevel: Int? = null,
    val emphasis: Set<Emphasis> = emptySet(),
    val bullet: Boolean = false,
    val numbered: Boolean = false,
    val task: Boolean = false,
    val codeBlock: Boolean = false,
    val quote: Boolean = false,
    val link: Boolean = false,
)

/**
 * What the toolbar shows as active.
 *
 * Block state comes from the line under the cursor and emphasis from the run containing it, so the
 * same parse decides what is drawn, what a tap toggles, and what the renderer styles. A control
 * cannot claim to be off and then remove formatting when pressed.
 *
 * The toolbar reads this on every keystroke and caret move, so only the lines the selection touches
 * are parsed ([parseMarkdownLines]), and [source] is read in place rather than copied.
 */
fun activeFormats(source: CharSequence, selection: SourceRange): ActiveFormats {
    val document = parseMarkdownLines(source, selection.min, selection.max)
    val lines = document.linesIn(selection.min, selection.max)
    val inside = document.inline.filter { selection.min >= it.start && selection.max <= it.end }
    val heading = lines.all { it.kind == BlockKind.Heading }
    return ActiveFormats(
        headingLevel = lines.map { it.level }.distinct().singleOrNull()?.takeIf { heading },
        // An empty pair reads as on for the same reason pressing again removes it: what the cursor
        // sits in is the format the next keystroke gets, whether or not a character is there yet.
        emphasis = Emphasis.entries.filterTo(mutableSetOf()) { emphasis ->
            inside.any { it.emphasis == emphasis } ||
                emptyEmphasisAt(source, selection, emphasis.marker) != null
        },
        bullet = lines.all { it.kind == BlockKind.Bullet },
        numbered = lines.all { it.kind == BlockKind.Numbered },
        task = lines.all { it.kind == BlockKind.Task },
        codeBlock = lines.all { it.kind == BlockKind.Code },
        quote = lines.all { it.kind == BlockKind.Quote },
        link = linkAt(source, selection, document) != null,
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
private fun remapped(selection: SourceRange, swaps: List<MarkerSwap>): SourceRange {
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
    return SourceRange(map(selection.min), map(selection.max))
}

/**
 * Where an offset ends up once each of [lines] has grown or shrunk at its start by [deltas].
 *
 * Only the line's own opening changes length, so an offset inside a line moves by that line's delta
 * plus everything removed above it — clamped to the line's new start, which is where a cursor
 * parked in whitespace that just went away has to land.
 */
private fun shifted(offset: Int, lines: List<MarkdownLine>, deltas: List<Int>): Int {
    var shift = 0
    lines.forEachIndexed { index, line ->
        if (offset <= line.end) {
            return (offset + shift + deltas[index]).coerceAtLeast(line.start + shift)
        }
        shift += deltas[index]
    }
    return offset + shift
}
