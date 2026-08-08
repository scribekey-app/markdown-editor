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
 * The next heading state for the paragraph holding the cursor.
 *
 * Body text goes to [DEFAULT_HEADING_LEVEL], each further press walks one step down [HEADING_CYCLE],
 * and the step past its end returns the line to body text — so the control still needs no separate
 * "remove formatting" command, it just takes one more press to get there.
 *
 * A level the cycle does not contain — H1 chosen deliberately from the level picker, or an `####`
 * a rewriting prompt wrote — turns off in one press rather than being demoted into the cycle. A
 * size someone picked on purpose is not a step in a walk.
 */
internal fun cycleHeading(source: String, selection: TextRange): TextEdit {
    val line = parseMarkdown(source).lineAt(selection.min)
    val step = HEADING_CYCLE.indexOf(line.level)
    val next = when {
        line.kind != BlockKind.Heading -> DEFAULT_HEADING_LEVEL
        // Not a step in the walk, so the next press ends the heading rather than joining the walk
        // at its start — which is what an unguarded `indexOf` + 1 would do with its -1.
        step < 0 -> null
        else -> HEADING_CYCLE.getOrNull(step + 1)
    }
    return headingEdit(source, selection, next)
}

/**
 * The paragraph holding the cursor at exactly [level], whatever it reads as now. This is what the
 * level picker writes, so picking the level a line already has is a no-op rather than a toggle.
 */
internal fun setHeading(source: String, selection: TextRange, level: Int): TextEdit =
    headingEdit(source, selection, level)

/** The paragraph holding the cursor as body text, whatever marker it carries now. */
internal fun clearBlock(source: String, selection: TextRange): TextEdit =
    headingEdit(source, selection, level = null)

/**
 * Replacing `start..markerEnd` rather than inserting at `start` is what makes heading, bullets and
 * numbers mutually exclusive without a case per pair: whatever marker the line had goes with it.
 *
 * @param level the heading level to write, or null for body text.
 */
private fun headingEdit(source: String, selection: TextRange, level: Int?): TextEdit {
    val line = parseMarkdown(source).lineAt(selection.min)
    val marker = level?.let { blockMarker(BlockKind.Heading, it) }.orEmpty()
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
 * Which controls read as on for the cursor's current position.
 *
 * @param headingLevel the level under the cursor, or null when the line is not a heading. The
 *   picker marks it, so a line the cycle wrote and one the picker wrote report the same way.
 */
internal data class ActiveFormats(
    val heading: Boolean = false,
    val headingLevel: Int? = null,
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
    val heading = lines.all { it.kind == BlockKind.Heading }
    return ActiveFormats(
        heading = heading,
        headingLevel = lines.map { it.level }.distinct().singleOrNull()?.takeIf { heading },
        // An empty pair reads as on for the same reason pressing again removes it: what the cursor
        // sits in is the format the next keystroke gets, whether or not a character is there yet.
        bold = emphasis.any { it.emphasis == Emphasis.Bold } ||
            emptyEmphasisAt(source, selection, BOLD_MARKER) != null,
        italic = emphasis.any { it.emphasis == Emphasis.Italic } ||
            emptyEmphasisAt(source, selection, ITALIC_MARKER) != null,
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
