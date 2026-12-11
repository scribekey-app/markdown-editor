// What the transcript shows instead of its own markdown characters, and where every offset lands
// once it does. Pure Kotlin; each platform's presentation applies its own styles over these same
// drawn coordinates.

package app.scribekey.markdown

/** One region of the source drawn as something else, or as nothing at all. */
data class MarkerRewrite(val start: Int, val end: Int, val replacement: String)

/** A bullet is drawn, not spelled. `- `, `* ` and `+ ` all come out as the same dot. */
const val BULLET_GLYPH = "• "

const val UNCHECKED_GLYPH = "☐ "

const val CHECKED_GLYPH = "☑ "

/**
 * Which markers the transcript draws as symbols, given where the cursor is.
 *
 * **The line the cursor is on keeps its raw characters**, except a bullet or a box, which keep
 * their symbol until the cursor moves into the marker itself ([staysDrawn]). Markdown source is
 * what is stored (ADR-0007) and what every export ships, so the characters have to stay reachable —
 * and they are reachable at exactly the moment anyone wants them. Everywhere else a checklist looks
 * like a checklist and a bullet looks like a bullet.
 *
 * Numbers are left alone: `3.` is already the symbol it stands for, and replacing it with anything
 * loses the number. Read-only fences hide their whole line; editing keeps them reachable.
 */
fun markerRewrites(
    source: CharSequence,
    selection: SourceRange,
    editing: Boolean = true,
    /** What the platform draws in place of a region (a drawn ```mermaid fence); markers inside it go. */
    diagrams: List<MarkerRewrite> = emptyList(),
    /** False for a piece of a note that does not start it: no frontmatter, as [parseMarkdown] takes it. */
    startsNote: Boolean = true,
): List<MarkerRewrite> {
    val markers = markdownMarkerRewrites(source, selection, editing, startsNote)
    if (diagrams.isEmpty()) return markers
    val outside = markers.filter { marker -> diagrams.none { marker.start < it.end && marker.end > it.start } }
    return (outside + diagrams).sortedBy { it.start }
}

private fun markdownMarkerRewrites(
    source: CharSequence,
    selection: SourceRange,
    editing: Boolean,
    startsNote: Boolean,
): List<MarkerRewrite> {
    val document = parseMarkdown(source, startsNote)
    val editingLines = if (editing) document.linesIn(selection.min, selection.max).toSet() else emptySet()
    val blocks = document.lines.filterNot { it in editingLines && !staysDrawn(it, selection) }.mapNotNull { line ->
        val indent = source.subSequence(line.start, line.start + line.indent).toString()
        val glyph = when (line.kind) {
            BlockKind.Heading -> ""
            BlockKind.Bullet -> BULLET_GLYPH
            BlockKind.Task -> if (line.checked) CHECKED_GLYPH else UNCHECKED_GLYPH
            BlockKind.Code -> return@mapNotNull if (!editing && line.level > 0) {
                MarkerRewrite(line.start, minOf(line.end + 1, source.length), "")
            } else {
                null
            }
            BlockKind.Body, BlockKind.Numbered -> return@mapNotNull null
        }
        MarkerRewrite(line.start, line.markerEnd, indent + glyph)
    }
    val delimiters = document.inline
        .filterNot { span -> editingLines.any { span.start >= it.start && span.start <= it.end } }
        .flatMap {
            listOf(
                MarkerRewrite(it.start, it.start + it.markerLength, ""),
                MarkerRewrite(it.end - it.markerLength, it.end, ""),
            )
        }
    return (blocks + delimiters).sortedBy { it.start }
}

/**
 * A bullet or a box stays a symbol on the cursor's own line, so writing a list never shows its
 * syntax. The characters come back once either end of the selection is inside the marker.
 */
private fun staysDrawn(line: MarkdownLine, selection: SourceRange): Boolean {
    val marker = line.start until line.markerEnd
    return (line.kind == BlockKind.Bullet || line.kind == BlockKind.Task) &&
        selection.min !in marker && selection.max !in marker
}

/** A tap on a drawn task glyph mapped back to the one source character that stores its state. */
fun taskToggleAtDrawnOffset(
    source: String,
    selection: SourceRange,
    drawnOffset: Int,
    editing: Boolean = true,
    /** The diagrams the field drew, so offsets below one land where they were drawn. */
    diagrams: List<MarkerRewrite> = emptyList(),
    /** False for a piece of a note that does not start it: no frontmatter, as [parseMarkdown] takes it. */
    startsNote: Boolean = true,
): TextEdit? {
    var shift = 0
    val taskRewrite = markerRewrites(source, selection, editing, diagrams, startsNote).firstOrNull { rewrite ->
        val drawnStart = rewrite.start + shift
        val drawnEnd = drawnStart + rewrite.replacement.length
        val glyph = when {
            rewrite.replacement.endsWith(UNCHECKED_GLYPH) -> UNCHECKED_GLYPH
            rewrite.replacement.endsWith(CHECKED_GLYPH) -> CHECKED_GLYPH
            else -> ""
        }
        val hit = glyph.isNotEmpty() && drawnOffset in (drawnEnd - glyph.length) until drawnEnd
        shift += rewrite.replacement.length - (rewrite.end - rewrite.start)
        hit
    }
    val line = taskRewrite?.let { parseMarkdown(source, startsNote).lineAt(it.start) }
    val box = line?.let { taskBoxIndex(source, it) }
    return if (line == null || box == null) {
        null
    } else {
        TextEdit(
            start = box + 1,
            end = box + 2,
            replacement = if (line.checked) " " else "x",
            selection = selection,
        )
    }
}

/** Read on every caret move, so only the cursor's line is parsed, in place. */
fun taskToggleAtSourceOffset(source: CharSequence, offset: Int, selection: SourceRange): TextEdit? {
    val line = parseMarkdownLines(source, offset, offset).lineAt(offset)
    val box = taskBoxIndex(source, line) ?: return null
    return TextEdit(box + 1, box + 2, if (line.checked) " " else "x", selection)
}

private fun taskBoxIndex(source: CharSequence, line: MarkdownLine): Int? =
    source.indexOf('[', startIndex = line.start)
        .takeIf { line.kind == BlockKind.Task && it in line.start until line.markerEnd }

/**
 * Source offsets to drawn offsets, once every rewrite has been applied.
 *
 * [rewrites] must be sorted and must not overlap, which is what [markerRewrites] produces: a block
 * marker ends where the line's text begins, and inline delimiters live inside that text.
 *
 * An offset *inside* a region being replaced has nowhere of its own to go and lands at the end of
 * whatever replaced it. That is what collapses a hidden delimiter's own dim style to zero length so
 * it can be dropped, rather than leaving a style claiming characters that are no longer drawn.
 */
class MarkerOffsets(private val rewrites: List<MarkerRewrite>) {

    /** How much longer or shorter the drawn text is than the source. */
    val delta: Int = rewrites.sumOf { it.replacement.length - (it.end - it.start) }

    fun map(offset: Int): Int {
        var shift = 0
        val landed = rewrites.firstNotNullOfOrNull { rewrite ->
            when {
                offset >= rewrite.end -> {
                    shift += rewrite.replacement.length - (rewrite.end - rewrite.start)
                    null
                }
                offset > rewrite.start -> rewrite.start + shift + rewrite.replacement.length
                else -> offset + shift
            }
        }
        return landed ?: (offset + shift)
    }
}
