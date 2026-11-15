// What the transcript shows instead of its own markdown characters, and where every offset lands
// once it does. The parser and offset mapping remain pure Kotlin; only the read-only presentation
// applies Compose styles, using those same drawn coordinates.

package app.scribekey.ui.home.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString

/** One region of the source drawn as something else, or as nothing at all. */
internal data class MarkerRewrite(val start: Int, val end: Int, val replacement: String)

/** A bullet is drawn, not spelled. `- `, `* ` and `+ ` all come out as the same dot. */
internal const val BULLET_GLYPH = "• "

internal const val UNCHECKED_GLYPH = "☐ "

internal const val CHECKED_GLYPH = "☑ "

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
internal fun markerRewrites(
    source: CharSequence,
    selection: TextRange,
    editing: Boolean = true,
    /** Drawn ```mermaid fences, each shown as one [DIAGRAM_SLOT] with nothing of its own text. */
    diagrams: List<DiagramSlot> = emptyList(),
): List<MarkerRewrite> {
    val markers = markdownMarkerRewrites(source, selection, editing)
    if (diagrams.isEmpty()) return markers
    val slots = diagrams.map { MarkerRewrite(it.start, it.end, DIAGRAM_SLOT) }
    val outside = markers.filter { marker -> slots.none { marker.start < it.end && marker.end > it.start } }
    return (outside + slots).sortedBy { it.start }
}

private fun markdownMarkerRewrites(source: CharSequence, selection: TextRange, editing: Boolean): List<MarkerRewrite> {
    val document = parseMarkdown(source)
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
private fun staysDrawn(line: MarkdownLine, selection: TextRange): Boolean {
    val marker = line.start until line.markerEnd
    return (line.kind == BlockKind.Bullet || line.kind == BlockKind.Task) &&
        selection.min !in marker && selection.max !in marker
}

/** Read-only presentation using the editor's parser; source text and search ranges stay intact. */
internal fun markdownPresentation(source: AnnotatedString): AnnotatedString = markdownPresentation(
    source,
    MarkdownColors(Color.Unspecified, Color.Unspecified, Color.Unspecified, Color.Unspecified, Color.Unspecified),
)

@Composable
internal fun markdownPresentationThemed(source: AnnotatedString): AnnotatedString {
    return markdownPresentation(source, rememberMarkdownPreviewColors())
}

@Composable
internal fun rememberMarkdownPreviewColors(): MarkdownColors {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme) {
        MarkdownColors(
            syntax = Color.Unspecified,
            heading = scheme.primary,
            highlight = scheme.tertiaryContainer.copy(alpha = 0.42f),
            onHighlight = scheme.onSurface,
            code = scheme.onSurfaceVariant.copy(alpha = 0.18f),
            done = scheme.onSurfaceVariant,
            tag = scheme.tertiary,
        )
    }
}

internal fun markdownPresentation(source: AnnotatedString, colors: MarkdownColors): AnnotatedString {
    val rewrites = markerRewrites(source, TextRange.Zero, editing = false)
    val offsets = MarkerOffsets(rewrites)
    val styles = drawnStyles(source.text, rewrites, colors)
    var text = source.text
    rewrites.asReversed().forEach { text = text.replaceRange(it.start, it.end, it.replacement) }
    return buildAnnotatedString {
        append(text)
        styles.forEach { style ->
            when (style) {
                is MarkdownStyle.Span -> addStyle(style.style, style.start, style.end)
                is MarkdownStyle.Paragraph -> addStyle(style.style, style.start, style.end)
            }
        }
        source.spanStyles.forEach { span ->
            val start = offsets.map(span.start)
            val end = offsets.map(span.end)
            if (end > start) addStyle(span.item, start, end)
        }
    }
}

/** A tap on a drawn task glyph mapped back to the one source character that stores its state. */
internal fun taskToggleAtDrawnOffset(
    source: String,
    selection: TextRange,
    drawnOffset: Int,
    editing: Boolean = true,
    /** The diagrams the field drew, so offsets below one land where they were drawn. */
    diagrams: List<DiagramSlot> = emptyList(),
): TextEdit? {
    var shift = 0
    val taskRewrite = markerRewrites(source, selection, editing, diagrams).firstOrNull { rewrite ->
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
    val line = taskRewrite?.let { parseMarkdown(source).lineAt(it.start) }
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
internal fun taskToggleAtSourceOffset(source: CharSequence, offset: Int, selection: TextRange): TextEdit? {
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
internal class MarkerOffsets(private val rewrites: List<MarkerRewrite>) {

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
